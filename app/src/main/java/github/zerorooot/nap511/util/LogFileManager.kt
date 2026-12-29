package github.zerorooot.nap511.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.elvishew.xlog.XLog
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ============================================================================
// 四、通用底层数据与文件管理 (LogFileManager)
// ============================================================================

/**
 * 日志文件管理与 I/O 门面对象
 *
 * 封装日志文件读取、变动检测、清空以及外部存储导出逻辑，与 UI 层解耦。
 * 导出结果以 [LogExportResult] 返回，UI 反馈（如 Toast）由调用方决定。
 */
class LogFileManager(context: Context) {
    // 统一使用 applicationContext，防止外部误传 Activity Context 导致内存泄漏
    private val appContext: Context = context.applicationContext ?: context

    /** 获取本地日志文件对象 */
    fun getLogFile(): File = File(appContext.cacheDir, "log")

    /** 读取本地日志全量文本 */
    fun readLogText(): String {
        val file = getLogFile()
        if (!file.exists() || file.length() == 0L) return ""
        return try {
            readInputStreamAsString(FileInputStream(file))
        } catch (_: Exception) {
            ""
        }
    }

    /** 清空日志文件 */
    fun clearLogFile(): Boolean {
        return try {
            getLogFile().delete()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 将日志文本导出至系统 Downloads 目录
     *
     * 挂起函数，内部切换至 IO 调度器；成功或失败均以 [LogExportResult] 显式返回，
     * 不再直接弹出 Toast，由调用方（ViewModel）决定 UI 反馈。
     *
     * @param fileName 导出文件名
     * @param content 日志全量文本
     * @return [LogExportResult.Success] 携带最终写入位置，[LogExportResult.Failure] 携带异常原因
     */
    suspend fun exportLogFile(fileName: String, content: String): LogExportResult =
        withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = appContext.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext LogExportResult.Failure(
                            IOException("MediaStore insert returned null uri")
                        )
                    resolver.openOutputStream(uri)?.use { outputStream ->
                        outputStream.write(content.toByteArray())
                    } ?: return@withContext LogExportResult.Failure(
                        IOException("Cannot open output stream for $uri")
                    )
                    XLog.i("FileWrite File written to Downloads: $uri")
                    LogExportResult.Success(uri.toString())
                } else {
                    val file = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        fileName
                    )
                    file.writeText(content)
                    XLog.i("FileWrite File written to: ${file.absolutePath}")
                    LogExportResult.Success(file.absolutePath)
                }
            } catch (e: Exception) {
                XLog.e("FileWrite Error writing file: $e")
                LogExportResult.Failure(e)
            }
        }

    /** 聚合输入流为文本 */
    fun readInputStreamAsString(`in`: InputStream): String {
        val bis = BufferedInputStream(`in`)
        val buf = ByteArrayOutputStream()
        var result = bis.read()
        while (result != -1) {
            val b = result.toByte()
            buf.write(b.toInt())
            result = bis.read()
        }
        return buf.toString()
    }
}

/**
 * 日志导出结果
 *
 * 成功时携带最终写入位置（MediaStore URI 字符串或文件绝对路径），失败时携带异常原因。
 */
sealed interface LogExportResult {
    data class Success(val destination: String) : LogExportResult
    data class Failure(val cause: Throwable) : LogExportResult
}
