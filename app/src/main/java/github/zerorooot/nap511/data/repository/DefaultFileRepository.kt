package github.zerorooot.nap511.data.repository

import androidx.core.net.toUri
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.google.gson.JsonObject
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.Base115Response
import github.zerorooot.nap511.data.model.BaseReturnMessage
import github.zerorooot.nap511.data.model.CreateFolderMessage
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.FileInfo
import github.zerorooot.nap511.data.model.FilesBean
import github.zerorooot.nap511.data.model.ImageDate
import github.zerorooot.nap511.data.model.OfflineInfo
import github.zerorooot.nap511.data.model.OfflineListCount
import github.zerorooot.nap511.data.model.OfflineTaskType
import github.zerorooot.nap511.data.model.OrderBean
import github.zerorooot.nap511.data.model.OrderType
import github.zerorooot.nap511.data.model.QuotaBean
import github.zerorooot.nap511.data.model.RecycleInfo
import github.zerorooot.nap511.data.model.SignBean
import github.zerorooot.nap511.data.model.TorrentFileBean
import github.zerorooot.nap511.data.model.UploadBean
import github.zerorooot.nap511.data.model.VideoInfoBean
import github.zerorooot.nap511.data.model.ZipBean
import github.zerorooot.nap511.data.model.ZipBeanList
import github.zerorooot.nap511.data.model.ZipStatus
import github.zerorooot.nap511.data.network.api.FileApi
import github.zerorooot.nap511.data.network.api.OfflineApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 生产环境默认的文件数据仓库实现
 * 依赖显式注入的 [FileApi] 与 [OfflineApi]，内部杜绝任何静态单例调用。
 */
@Singleton
/** 写操作重试基础退避：1s 起倍增至 4s 封顶（3 次重试，最坏阻塞 7s） */
private const val RETRY_BASE_DELAY_MS = 1000L

class DefaultFileRepository @Inject constructor(
    private val fileApi: FileApi,
    private val offlineApi: OfflineApi
) : FileRepository {

    // 域委托：离线/压缩包/媒体下载/上传自本类拆出（改动隔离）；本类保留浏览/回收站域
    // 与 executeWithRetry 重试工具（pollUntil 随 zip 域迁移）
    private val offlineDomain = OfflineDomain(fileApi, offlineApi)
    private val zipDomain = ZipDomain(fileApi)
    private val mediaDomain = MediaDomain(fileApi)
    private val uploadDomain = UploadDomain()

    //-----------------离线下载相关（委托 OfflineDomain）--------------------------------
    override suspend fun getOfflineSign(): SignBean = offlineDomain.getOfflineSign()

    override suspend fun getOfflineTaskCount(): OfflineListCount = offlineDomain.getOfflineTaskCount()

    override suspend fun getOfflineTaskList(
        uid: String, sign: String, page: Int, offlineTaskType: OfflineTaskType
    ): OfflineInfo = offlineDomain.getOfflineTaskList(uid, sign, page, offlineTaskType)

    override suspend fun getOfflineTorrentTaskList(
        sha1: String, sign: String, uid: String
    ): TorrentFileBean = offlineDomain.getTorrentTaskList(sha1, sign, uid)

    override suspend fun addOfflineTorrentTask(
        infoHash: String, wanted: String, savePath: String, uid: String, sign: String
    ): BaseReturnMessage = offlineDomain.addTorrentTask(infoHash, wanted, savePath, uid, sign)

    override suspend fun quota(): QuotaBean = offlineDomain.quota()

    override suspend fun addOfflineTask(
        list: List<String>, currentCid: String, offlinePath: String, handle: (Boolean) -> Unit
    ): Pair<Boolean, String> = offlineDomain.addOfflineTask(list, currentCid, offlinePath, handle)

    override suspend fun deleteOfflineTask(body: HashMap<String, String>): BaseReturnMessage =
        offlineDomain.deleteOfflineTask(body)

    override suspend fun clearOfflineError(): BaseReturnMessage = offlineDomain.clearOfflineError()

    override suspend fun clearOfflineFinish(): BaseReturnMessage = offlineDomain.clearOfflineFinish()
    //-----------------离线下载结束--------------------------------

    override suspend fun getFiles(
        cid: String,
        showDir: Int,
        aid: Int,
        asc: Int,
        naturalSort: Int,
        order: String,
        limit: Int,
        format: String,
        offset: Int,
        fcMix: Int,
    ): FilesBean {
        return fileApi.getFiles(
            cid,
            showDir,
            aid,
            asc,
            order,
            limit,
            naturalSort,
            format,
            offset,
            fcMix
        )
    }

    override suspend fun remainingSpace(countSpaceNum: Int): JsonObject {
        return fileApi.remainingSpace(countSpaceNum)
    }

    override suspend fun order(body: Map<String, String>): BaseReturnMessage {
        return fileApi.order(body)
    }

    override suspend fun deleteMultiple(data: Map<String, String>): BaseReturnMessage {
        return executeWithRetry { fileApi.deleteMultiple(data) }
    }

    override suspend fun search(
        cid: String,
        searchValue: String,
        aid: Int,
        offset: Int,
        limit: Int
    ): FilesBean {
        return fileApi.search(
            cid = cid,
            searchValue = searchValue,
            aid = aid,
            offset = offset,
            limit = limit
        )
    }

    override suspend fun filterFile(
        cid: String,
        type: Int,
        order: String,
        asc: Int,
        offset: Int,
        limit: Int,
        fcMix: Int
    ): FilesBean {
        return fileApi.filterFile(
            cid = cid,
            type = type,
            order = order,
            asc = asc,
            offset = offset,
            limit = limit,
            fcMix = fcMix
        )
    }

    override suspend fun starFile(
        offset: Int,
        order: OrderBean,
        fcMix: Int,
        limit: Int,
    ): FilesBean {
        return if (order.orderType == OrderType.STAR) {
            fileApi.starFile(
                asc = order.asc,
                offset = 0,
                limit = limit,
            )
        } else {
            fileApi.starFile(
                asc = order.asc,
                offset = 0,
                limit = limit,
                order = order.type,
                fcMix = fcMix,
                //加了这个，文件夹置顶就无效了
//                customOrder = 2
            )
        }
    }

    /**
     * 文件加⭐，true 表示加上，false 表示取消
     */
    override suspend fun star(fid: String, star: Boolean): BaseReturnMessage {
        val starString = if (star) "1" else "0"
        return fileApi.star(fid, starString)
    }

    /**
     * 文件置顶，true 表示置顶，false 表示取消
     */
    override suspend fun top(fid: String, top: Boolean): BaseReturnMessage {
        val topString = if (top) "1" else "0"
        return fileApi.top(fid, topString)
    }

    override suspend fun image(pickCode: String, current: Long): ImageDate {
        return fileApi.image(pickCode, current)
    }


    /**
     * 更新并提交视频播放进度至 115 云端历史记录
     *
     * 具备以下特性：
     * 1. 线程切换至 Dispatchers.IO；
     * 2. 包裹在 NonCancellable 中，确保即使外部协程取消，网络请求依然坚持完成；
     * 3. 基础参数与 0 秒过滤保护；
     * 4. 统一日志打印与异常捕获。
     *
     * @param pickCode 视频文件的唯一提取码
     * @param currentDuration 播放进度（秒）
     * @param name 视频文件名（用于调试日志）
     * @return 是否同步成功
     */
    override suspend fun updateVideoHistory(
        pickCode: String,
        currentDuration: Int,
        name: String
    ): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        if (pickCode.isEmpty() || currentDuration <= 5) return@withContext false
        val map = mapOf(
            "op" to "update",
            "pick_code" to pickCode,
            "time" to currentDuration.toString(),
            "category" to "1",
            "format" to "json"
        )
        runCatching {
            val videoHistory = fileApi.videoHistory(map)
            if (!videoHistory.state) {
                XLog.e("更新视频时间失败！ name: $name, time: $currentDuration, pickCode: $pickCode, result: $videoHistory")
                false
            } else {
                XLog.d("更新视频时间成功 name: $name, time: $currentDuration, pickCode: $pickCode, result: $videoHistory")
                true
            }
        }.onFailure { e ->
            XLog.e("更新视频时间异常 name: $name, time: $currentDuration, pickCode: $pickCode", e)
        }.getOrDefault(false)
    }

    override suspend fun video(pickCode: String): VideoInfoBean {
        return fileApi.video(pickCode)
    }

    override suspend fun getFileInfo(cid: String): FileInfo {
        return fileApi.getFileInfo(cid)
    }

    override suspend fun createFolder(
        pid: String, folderName: String
    ): CreateFolderMessage {
        return fileApi.createFolder(pid, folderName)
    }

    private suspend fun executeWithRetry(
        maxRetries: Int = 3,
        block: suspend () -> BaseReturnMessage
    ): BaseReturnMessage {
        var retries = 0
        var delayMs = RETRY_BASE_DELAY_MS
        while (true) {
            val res = block()
            if (res.state) {
                return res
            }
            val err = res.error + res.errorMsg + res.message
            if ((err.contains("尚未执行完成") || err.contains("请稍后再试") || err.contains("尚未完成") || err.contains(
                    "操作尚未完成"
                )) && retries < maxRetries
            ) {
                retries++
                delay(delayMs.milliseconds)
                delayMs *= 2 // 指数退避 1s→2s→4s，最坏阻塞 20s→7s
                continue
            }
            return res
        }
    }

    /**
     *  @param currentCid 要移动到的目录
     *  @param removeAllFile 要移动的文件
     */
    override suspend fun removeAllFile(
        currentCid: String,
        removeAllFile: List<FileBean>
    ): BaseReturnMessage {
        val hashMapOf = hashMapOf<String, String>()
        hashMapOf["pid"] = currentCid
        removeAllFile.forEachIndexed { index, fileBean ->
            hashMapOf["fid[$index]"] = fileBean.fileId
        }
        return move(hashMapOf)
    }

    override suspend fun setDownloadPath(cid: String): BaseReturnMessage {
        return fileApi.setDownloadPath(cid)
    }

    override suspend fun move(body: Map<String, String>): BaseReturnMessage {
        return executeWithRetry { fileApi.move(body) }
    }

    override suspend fun recycleList(
        aid: String,
        cid: String,
        offset: String,
        limit: String
    ): RecycleInfo {
        return fileApi.recycleList(aid, cid, offset, limit)
    }

    override suspend fun revert(rid: String): BaseReturnMessage {
        return fileApi.revert(rid)
    }

    override suspend fun recycleCleanAll(password: String): BaseReturnMessage {
        return fileApi.recycleCleanAll(password)
    }

    /**
     * 根据文件名，创建一个去除后缀的文件夹，如果文件夹存在则返回当前cid,不存在则返回文件夹cid
     */
    override suspend fun createFolderAndReturnCid(cid: String, fileName: String): String {
        val unzipFolderName = fileName.substringBeforeLast(".")
        val createFolderMessage = createFolder(
            cid, unzipFolderName
        )
        val returnCid = createFolderMessage.let { if (it.cid == "") cid else it.cid }
        XLog.i("createFolderAndReturnCid $createFolderMessage  inputCid:$cid returnCid:$returnCid ")
        return returnCid
    }

    override suspend fun delete(pid: String, fid: String): BaseReturnMessage {
        return executeWithRetry { fileApi.delete(pid, fid) }
    }

    override suspend fun rename(renameBean: RequestBody): BaseReturnMessage {
        return executeWithRetry { fileApi.rename(renameBean) }
    }

    //-----------------压缩包/媒体下载/上传（委托域类）--------------------------------
    override suspend fun unzipFile(
        pickCode: String,
        zipFileCid: String,
        files: List<String>?,
        dirs: List<String>?,
        unzipFolderName: String
    ): Pair<Boolean, String> =
        zipDomain.unzipFile(pickCode, zipFileCid, files, dirs, unzipFolderName)

    override suspend fun tryToExtract(pickCode: String): Boolean = zipDomain.tryToExtract(pickCode)

    override suspend fun getZipListFile(
        pickCode: String, fileName: String, paths: String
    ): ZipBeanList = zipDomain.getZipListFile(pickCode, fileName, paths)

    override suspend fun decryptZip(pickCode: String, secret: String): Boolean =
        zipDomain.decryptZip(pickCode, secret)

    override suspend fun checkZipStatus(pickCode: String): ZipStatus =
        zipDomain.checkZipStatus(pickCode)

    override fun getDownloadUrl(pickCode: String, fileId: String): String? =
        mediaDomain.getDownloadUrl(pickCode, fileId)

    override suspend fun getDownloadBytes(pickCode: String, fileId: String): ByteArray? =
        mediaDomain.getDownloadBytes(pickCode, fileId)

    override suspend fun music(pickCode: String): String = mediaDomain.music(pickCode)

    override suspend fun uploadFile(
        file: File,
        targetCid: String,
        uploadFileName: String,
        mimeType: String
    ): Base115Response<UploadBean> =
        uploadDomain.uploadFile(file, targetCid, uploadFileName, mimeType)
}
