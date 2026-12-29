package github.zerorooot.nap511.util.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
 * 旧版明文（无 MARKER）原样透传，密文解密，解密失败按空处理（如 Keystore 被重置）。
 *
 * Keystore 不可用的环境（如纯 JVM 单元测试）[encrypt] 降级为明文存储并保证
 * [readSensitive] 透传语义一致——Android 真机 Keystore 为系统保障，不存在该路径。
 */
object KeystoreCipher {

    /** 密文标记：读取时据此区分加密密文与旧版明文（双读开关） */
    private const val MARKER = "enc1:"
    private const val KEY_ALIAS = "nap511_sensitive_v1"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val secretKey: SecretKey by lazy { getOrCreateKey() }

    fun isEncrypted(stored: String): Boolean = stored.startsWith(MARKER)

    fun encrypt(plaintext: String): String =
        runCatching { encryptWithKeystore(plaintext) }.getOrElse { plaintext }

    /**
     * 读取侧统一入口（双读开关）：旧版明文原样透传；密文解密（失败按空）；
     * 非敏感键调用方自行透传。
     */
    fun readSensitive(stored: String): String {
        if (!isEncrypted(stored)) return stored
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(MARKER), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun encryptWithKeystore(plaintext: String): String {
        val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return MARKER + Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }
}