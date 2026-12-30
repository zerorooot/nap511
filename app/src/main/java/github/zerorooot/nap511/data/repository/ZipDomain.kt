package github.zerorooot.nap511.data.repository

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.ZipBean
import github.zerorooot.nap511.data.model.ZipBeanList
import github.zerorooot.nap511.data.model.ZipStatus
import github.zerorooot.nap511.data.network.api.FileApi
import github.zerorooot.nap511.util.formatFileSize
import github.zerorooot.nap511.util.sharedGson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.StringJoiner
import kotlin.time.Duration.Companion.milliseconds

/** 解压/解密轮询退避：1s 起倍增至 5s 封顶 */
private const val POLL_BASE_DELAY_MS = 1000L
private const val POLL_MAX_DELAY_MS = 5000L

/**
 * 压缩包域：云端解压/解密/状态轮询与压缩包文件列表（自 [DefaultFileRepository] 委托拆出）。
 * 轮询工具 pollUntil 随域迁移（仅本域使用）。
 */
internal class ZipDomain(
    private val fileApi: FileApi,
) {

    suspend fun unzipFile(
        pickCode: String,
        zipFileCid: String,
        files: List<String>?,
        dirs: List<String>?,
        unzipFolderName: String
    ): Pair<Boolean, String> {
        var state: Boolean
        val unzipFile = fileApi.unzipFile(pickCode, zipFileCid, files, dirs)
        XLog.v("unzipFile JsonElement $unzipFile")
        //解压失败时处理 unzipFile {"state":false,"message":"压缩包已损坏，无法解压","code":51005,"data":[]}
        //{"state":false,"message":"参数错误。","code":990002,"data":[]}
        state = unzipFile.state
        var message = if (state) {
            "后台解压中～"
        } else {
//            "解压失败～${jsonObject.get("message").asString}"
            unzipFile.message
        }
        //当解压失败时，返回
        if (!state) {
            return Pair(false, message)
        }
        //解压
        val extractId = unzipFile.data?.extractId?.toLongOrNull() ?: return Pair(
            false,
            message.ifEmpty { "获取解压任务ID失败" }
        )

        // {"state":true,"message":"","code":"","data":{"extract_id":"id","to_pid":"pid","percent":100}}

        // 解压进度轮询：指数退避（1s→5s 封顶，~50s 窗与原 50×1s 等价），请求数大幅下降
        val processJson = pollUntil(
            initial = fileApi.unzipFileProcess(extractId),
            maxAttempts = 12,
            isDone = { it.state && (it.data?.percent ?: 0) == 100 },
            isError = { !it.state },
            fetch = { fileApi.unzipFileProcess(extractId) }
        )
        XLog.v("unzipFile process final $processJson")
        state = processJson.state
        if (!state) {
            message = processJson.message
        } else if ((processJson.data?.percent ?: 0) == 100) {
            message = "${unzipFolderName}后台解压完成～"
        }
        // 窗口耗尽未完成：state/message 保持末次轮询值（与原实现行为一致）
        return Pair(state, message)
    }

    /**
     * {"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":4,"progress":100}}}
     */
    suspend fun tryToExtract(pickCode: String): Boolean {
        //{"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":4,"progress":100}}}
        val checkDecryptZip = fileApi.getDecryptZipProcess(pickCode)
        val asInt = checkDecryptZip.data?.extractStatus?.unzipStatus
        XLog.v("Get files/push_extract tryToExtract.checkDecryptZip $checkDecryptZip")
        //之前解压过，密码在115缓存中
        if (asInt == 1) {
            return true
        }
        //6为加密文件
        if (asInt == 6) {
            return false
        }

        //等待解压中：指数退避（1s→5s 封顶，~100s 窗与原 100×1s 等价），首查结果复用不重请求
        val finalStatus = pollUntil(
            initial = checkDecryptZip,
            maxAttempts = 22,
            isDone = { it.data?.extractStatus?.progress == 100 },
            fetch = { fileApi.getDecryptZipProcess(pickCode) }
        )
        return finalStatus.data?.extractStatus?.progress == 100
    }

    private fun formatZipBean(bean: ZipBean): ZipBean {
        if (bean.fileCategory == 0) {
            return bean.copy(fileIco = R.drawable.folder)
        }
        val timeStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(
            bean.time.toLong() * 1000
        )
        val sizeStr = bean.size.formatFileSize()
        val ico = when (bean.icoString) {
            "apk" -> R.drawable.apk
            "iso" -> R.drawable.iso
            "zip", "7z", "rar" -> R.drawable.zip
            "png", "jpg" -> R.drawable.png
            "mp3" -> R.drawable.mp3
            "txt" -> R.drawable.txt
            "torrent" -> R.drawable.torrent
            else -> R.drawable.other
        }
        return bean.copy(fileIco = ico, timeString = timeStr, sizeString = sizeStr)
    }

    suspend fun getZipListFile(
        pickCode: String,
        fileName: String,
        paths: String
    ): ZipBeanList {
        val zipListFile = fileApi.getZipListFile(pickCode, fileName, paths)
        val data = zipListFile.getAsJsonObject("data")
        XLog.d("FileRepository.getZipListFile $zipListFile")

        val rawZipBeanList = sharedGson.fromJson(data, ZipBeanList::class.java) ?: ZipBeanList()
        val sj = StringJoiner("/")
        data.getAsJsonArray("paths")?.forEach { sj.add(it.asJsonObject.get("file_name").asString) }
        val pathStr = sj.toString()
        val formattedItems = rawZipBeanList.list.map { formatZipBean(it) }
        return rawZipBeanList.copy(pathString = pathStr, list = formattedItems)
    }

    suspend fun decryptZip(pickCode: String, secret: String): Boolean {
        //{"state":true,"message":"","code":"","data":{"unzip_status":4}}
        val json = fileApi.decryptZip(pickCode, secret)
        XLog.v("Post files/push_extract decryptZip $json")
        val asInt = json.data?.unzipStatus ?: -1
        //4 is success,6 is decrypt error,1 is having been done
        return json.state && asInt != 6 && asInt != -1
    }

    suspend fun checkZipStatus(pickCode: String): ZipStatus {
        return try {
            val response = fileApi.getDecryptZipProcess(pickCode)
            //加密压缩包 {"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":6,"progress":88}}}
            //正常无加密压缩包 {"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":4,"progress":100}}}
            //官网显示正在服务器解压 {"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":1,"progress":5}}}
            //官网显示正在服务器解压,意味着加密或者非加密文件{"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":0,"progress":0}}}
            //官网显示正在服务器解压,意味着加密或者非加密文件{"state":true,"message":"","code":"","data":{"extract_status":{"unzip_status":2,"progress":30}}}
            XLog.v("Get files/push_extract checkZipStatus $response")
            if (!response.state) {
                ZipStatus.UnsupportedOrError(response.message)
            } else {
                val status = response.data?.extractStatus ?: return ZipStatus.UnsupportedOrError(
                    response.message.ifEmpty { "获取压缩包状态失败" })
                var unzipStatus = status.unzipStatus

                // 2. 特殊状态码二次校验
                if (unzipStatus == 0 || unzipStatus == 2) {
                    val encryptResponse = fileApi.checkEncryptionStatus(pickCode)
                    XLog.v("checkEncryptionStatus: $encryptResponse")

                    if (!encryptResponse.state) {
                        return ZipStatus.UnsupportedOrError(encryptResponse.message)
                    }
                    unzipStatus = encryptResponse.data?.unzipStatus ?: -1
                }

                // 3. 映射到密封类
                when (unzipStatus) {
                    1 -> ZipStatus.Loading(status.progress)
                    4 -> ZipStatus.Normal
                    6 -> ZipStatus.Encrypted
                    else -> ZipStatus.UnsupportedOrError("未知状态: $response")
                }
            }
        } catch (e: CancellationException) {
            // 取消必须冒泡：协程取消不是业务失败。转 UnsupportedOrError 会绕开
            // FileMediaModule 模块层守卫（只处理 runCatching 内的 CE），致取消后
            // 误弹「任务被取消」失败 Toast。
            XLog.w("checkZipStatus 任务被取消 $e")
            throw e
        } catch (e: Exception) {
            // 4. 捕获网络异常、Json语法解析异常等，确保不崩溃
            XLog.e("checkZipStatus 发生异常", e)
            ZipStatus.UnsupportedOrError("网络或系统异常: ${e.localizedMessage}")
        }
    }

    /**
     * 轮询工具：首查结果不满足条件时按指数退避（1s 起、5s 封顶）重取，
     * 直至满足/出错/耗尽尝试次数。解压/解密等长任务相对固定 1s 轮询大幅降低
     * 云端请求压力；尝试次数按「与原固定轮询等时的时间窗」折算。
     */
    private suspend fun <T> pollUntil(
        initial: T,
        maxAttempts: Int,
        isDone: (T) -> Boolean,
        fetch: suspend () -> T,
        isError: (T) -> Boolean = { false }
    ): T {
        var current = initial
        var attempts = 0
        var delayMs = POLL_BASE_DELAY_MS
        while (!isDone(current) && !isError(current) && attempts < maxAttempts) {
            delay(delayMs.milliseconds)
            current = fetch()
            attempts++
            delayMs = (delayMs * 2).coerceAtMost(POLL_MAX_DELAY_MS)
        }
        return current
    }
}