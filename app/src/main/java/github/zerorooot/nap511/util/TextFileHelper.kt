package github.zerorooot.nap511.util

import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.util.TextFileHelper.DEFAULT_TXT_SIZE_KB
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 文本文件规范校验结果
 */
sealed interface TextValidationResult {
    /** 校验通过，符合文本规范且大小在允许范围内 */
    object Valid : TextValidationResult

    /** 非文本文件错误 */
    data class NotTextFile(val reason: String = "非文本类型文件") : TextValidationResult

    /** 超出大小限制错误 */
    data class ExceedsSizeLimit(
        val actualBytes: Long,
        val limitBytes: Long,
        val limitKb: Int
    ) : TextValidationResult
}

/**
 * 文本文件公共处理组件 (TextFileHelper)
 *
 * 遵循高内聚、低耦合与高复用原则：
 * 1. 集中管理文本文件判定策略（图标特征与后缀白名单匹配）；
 * 2. 统一管理文本读取大小限制（支持读取全局设置与自定义阈值）；
 * 3. 封装底层字节流的安全拉取、缓存读写与行文本解码逻辑；
 * 供 [FileOpener]、命令行终端（如 `cat` 命令）及后续文本工具复用。
 */
object TextFileHelper {

    /** 默认兜底大小限制 (200 KB) */
    const val DEFAULT_TXT_SIZE_KB = 200

    /**
     * 判断指定 [FileBean] 是否为支持的文本类型文件
     *
     * 判定规则：
     * - 目录直接排除；
     * - 图标为 [R.drawable.txt] 的一律视为文本文件；
     * - 若图标未匹配，则比对扩展名是否命中预定义的 [TXT_EXTS] \ [HTML_EXTS]集合。
     */
    fun isTextFile(fileBean: FileBean): Boolean {
        if (fileBean.isFolder) return false
        if (fileBean.fileIco == R.drawable.txt) return true
        val ext = fileBean.icoString.ifEmpty {
            fileBean.name.substringAfterLast('.', "").lowercase(Locale.US)
        }
        return ext in TXT_EXTS || ext in HTML_EXTS
    }

    /**
     * 校验文件是否满足文本类型与大小限制规范
     *
     * @param fileBean 要检验的文件元数据
     * @param maxKb 允许的最大文件大小（单位：KB），默认为兜底阈值 [DEFAULT_TXT_SIZE_KB]
     * @param checkType 是否校验文件类型（默认 true）
     * @return 校验结果密封类 [TextValidationResult]
     */
    fun validate(
        fileBean: FileBean,
        maxKb: Int = DEFAULT_TXT_SIZE_KB,
        checkType: Boolean = true // 新增参数，默认为 true 保持向下兼容
    ): TextValidationResult {
        // 仅在 checkType 为 true 时进行文件类型校验
        if (checkType && !isTextFile(fileBean)) {
            return TextValidationResult.NotTextFile("仅支持打开/查看文本类型文件: ${fileBean.name}")
        }

        val fileSizeBytes = fileBean.size.toLongOrNull() ?: 0L
        val limitBytes = maxKb.toLong() * 1024L
        if (fileSizeBytes >= limitBytes) {
            return TextValidationResult.ExceedsSizeLimit(
                actualBytes = fileSizeBytes,
                limitBytes = limitBytes,
                limitKb = maxKb
            )
        }

        return TextValidationResult.Valid
    }

    /**
     * 安全拉取文件的原始字节流（支持优先读取/回写 [ByteCacheHolder] 内存缓存）
     *
     * @param repository 115 仓库层实例
     * @param fileBean 目标文件
     * @param cacheHolder 可选的查看器状态仓，用于命中内存缓存避免重复网络请求
     * @return 字节数组包装的 [Result]
     */
    /** 全局共享的小文本内容内存缓存（按 fileId/pickCode 索引），避免同一文件在终端与界面间重复发起网络 I/O
     *  androidx LruCache 字节计费（sizeOf）8MB 预算——替代无界 ConcurrentHashMap（只增内存曲线，
     *  50 文件 ≈10MB+ 只增不减）；JVM 测试安全（纯 Java 实现），clearMemoryCache 测试契约保留 */
    private val memoryTextCache = object :
        androidx.collection.LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    /** androidx LruCache 非线程安全（并发 get/put 破坏内部 LinkedHashMap）；fetchBytes 在 Dispatchers.IO
     *  上可能被终端命令与 UI 网页预览并发调用，缓存访问统一经此锁串行化 */
    private val memoryTextCacheLock = Any()

    /** 清空内存文本缓存（供单元测试重置及清理时调用） */
    fun clearMemoryCache() {
        synchronized(memoryTextCacheLock) { memoryTextCache.evictAll() }
    }

    suspend fun fetchBytes(
        repository: FileRepository,
        fileBean: FileBean,
        cacheHolder: ByteCacheHolder? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. 优先尝试从传入的状态仓瞬态缓存中复用
            cacheHolder?.getCachedBytes(fileBean)?.let { return@runCatching it }

            // 2. 检查全局共享内存缓存
            val cacheKey = fileBean.fileId.ifEmpty { fileBean.pickCode }
            if (cacheKey.isNotEmpty()) {
                val cached = synchronized(memoryTextCacheLock) { memoryTextCache.get(cacheKey) }
                if (cached != null) {
                    cacheHolder?.putCachedBytes(fileBean, cached)
                    return@runCatching cached
                }
            }

            // 3. 发起网络请求获取下载字节（getDownloadBytes 直接返回字节，内部 use 关闭 Response）
            val bytes = repository.getDownloadBytes(fileBean.pickCode, fileBean.fileId)
                ?: throw IllegalStateException("未能获取文件下载流")

            // 4. 回写双级缓存，供后续查看器与终端命令无缝复用
            if (cacheKey.isNotEmpty()) {
                synchronized(memoryTextCacheLock) { memoryTextCache.put(cacheKey, bytes) }
            }
            cacheHolder?.putCachedBytes(fileBean, bytes)
            bytes
        }
    }

    /**
     * 将原始字节数组解码为单行文本列表（按 LF / CRLF 拆分）
     * 遵循 Unix 标准：若文件尾部包含单个标准换行符，不将其视作额外的空白尾行。
     */
    fun parseLines(bytes: ByteArray): List<String> {
        if (bytes.isEmpty()) return emptyList()
        var content = String(bytes, Charsets.UTF_8)
        if (content.endsWith("\r\n")) {
            content = content.substring(0, content.length - 2)
        } else if (content.endsWith("\n")) {
            content = content.substring(0, content.length - 1)
        }
        return content.lines()
    }
}
