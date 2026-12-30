package github.zerorooot.nap511.util.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.elvishew.xlog.XLog
import javax.inject.Inject
import javax.inject.Singleton
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 敏感凭据 Keystore 加密工具（AES-256-GCM）。
 *
 * 密钥由系统 Keystore 生成与保管（硬件级防护，进程不可导出明文密钥）；
 * 密文格式为 [MARKER] + Base64(iv‖密文‖GCM tag)。[readSensitive] 提供双读开关：
 * 旧版明文（无 MARKER）原样透传，密文解密。
 *
 * Keystore 失败（初始化/加解密异常）如实向上传播，不做明文降级——敏感凭据的
 * 加密保证不允许静默失效。JVM 单元测试经 DI 注入明文实现（open 方法为可测性 seam）。
 */
@Singleton
open class KeystoreCipher @Inject constructor() {

    companion object {
        /** 密文标记：读取时据此区分加密密文与旧版明文（双读开关） */
        private const val MARKER = "enc1:"
        // v2：v1 key 未带 setRandomizedEncryptionRequired(false)（真机拒调用方 IV），
    // getOrCreateKey 对已存在 key 直接返回不校验参数，故 bump alias 强制按新 spec 重建。
    // 迁移从未成功完成 → 无 v1 密文存量，bump 无数据丢失；v1 key 孤儿化无害
    private const val KEY_ALIAS = "nap511_sensitive_v2"
        private const val IV_LENGTH_BYTES = 12
        private const val TAG_LENGTH_BITS = 128
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }

    private val secretKey: SecretKey by lazy { getOrCreateKey() }

    fun isEncrypted(stored: String): Boolean = stored.startsWith(MARKER)

    open fun encrypt(plaintext: String): String = encryptWithKeystore(plaintext)

    /**
     * 读取侧统一入口（双读开关）：旧版明文原样透传；密文解密（失败如实抛出）；
     * 非敏感键调用方自行透传。
     */
    open fun readSensitive(stored: String): String {
        if (!isEncrypted(stored)) {
            XLog.d("KeystoreCipher: 旧版明文透传（无 MARKER 未加密存量）")
            return stored
        }
        val raw = Base64.decode(stored.removePrefix(MARKER), Base64.NO_WRAP)
        val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
        val ciphertext = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val plain = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        XLog.d("KeystoreCipher: 解密成功（密文 ${raw.size}B）")
        return plain
    }

    private fun encryptWithKeystore(plaintext: String): String {
        val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        XLog.d("KeystoreCipher: 加密成功（明文 ${plaintext.length} 字符）")
        return MARKER + Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
            XLog.d("KeystoreCipher: 复用已有密钥 alias=$KEY_ALIAS")
            return it
        }
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // AndroidKeyStore AES 默认 randomizedEncryptionRequired=true，此时 keystore2
            // 拒绝 ENCRYPT_MODE 调用方传入的 IV（要求硬件 TRNG 自生成）——真机抛
            // "Caller-provided IV not permitted"。显式关闭以允许调用方 IV；本实现 IV 由
            // SecureRandom（CSPRNG）逐次生成，满足该 flag 对 IV 随机性的要求
            .setRandomizedEncryptionRequired(false)
            .build()
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
        XLog.d("KeystoreCipher: 新建密钥 alias=$KEY_ALIAS（AES-256-GCM，randomizedEncryptionRequired=false）")
        return key
    }
}
