package github.zerorooot.nap511.ui.viewmodel.module

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.ui.model.FileDialogState
import github.zerorooot.nap511.ui.model.FileListSource
import github.zerorooot.nap511.data.model.ImageBean
import github.zerorooot.nap511.data.model.LocationBean
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.data.model.TorrentFileBean
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.data.model.VideoStarAction
import github.zerorooot.nap511.data.model.ZipStatus
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.local.cache.CacheRollback
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.util.formatFileSize
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.util.onFailureToastAndLog
import github.zerorooot.nap511.util.rethrowIfCancelled
import github.zerorooot.nap511.util.resolveCallerTag
import github.zerorooot.nap511.util.toUserFriendlyMessage
import github.zerorooot.nap511.platform.CoilCacheCleaner
import github.zerorooot.nap511.platform.FileNavigator
import github.zerorooot.nap511.platform.ServiceBridge
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.viewmodel.store.FileUiStateHolder
import github.zerorooot.nap511.ui.viewmodel.store.ImageCacheStore
import github.zerorooot.nap511.ui.viewmodel.store.ScrollPositionStore
import github.zerorooot.nap511.ui.viewmodel.store.TorrentCacheStore
import github.zerorooot.nap511.worker.UnzipTaskItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext

/**
 * 媒体与文件查看、离线任务与解压领域模块
 * 负责大图缓存与异步加载、视频播放历史同步与滚动定位、种子任务解析与添加、在线解压及 Aria2 推送。
 */
class FileMediaModule(
    private val stateHolder: FileUiStateHolder,
    private val fileRepository: FileRepository,
    private val imageCacheStore: ImageCacheStore,
    private val torrentCacheStore: TorrentCacheStore,
    private val scrollPositionStore: ScrollPositionStore,
    private val coilCacheCleaner: CoilCacheCleaner,
    private val serviceBridge: ServiceBridge,
    private val navigator: FileNavigator,
    private val onEnqueueUnzip: (List<UnzipTaskItem>) -> Unit,
    private val toastProvider: ToastProvider
) {

    private val _videoResultEvent = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val videoResultEvent: SharedFlow<Int> = _videoResultEvent.asSharedFlow()

    // ==================== 高清图片缓存与异步加载 ====================

    /**
     * 加载高清原图与二级缓存查询
     */
    suspend fun getImage(fileBean: FileBean) {
        val pickCode = fileBean.pickCode
        val cid = stateHolder.currentContentState.currentCid

        if (pickCode.isEmpty()) {
            XLog.w("FileMediaModule.getImage pickCode is empty: fileBean=${fileBean.name}")
            return
        }

        if (imageCacheStore.get(cid, pickCode) != null) {
            XLog.d(
                "FileMediaModule.getImage hit imageBeanCache: fileBean=${fileBean.name}, cid=$cid, cache=${
                    imageCacheStore.get(
                        cid,
                        pickCode
                    )
                }"
            )
            return
        }

        // 优先匹配 Coil 缓存（按 MemoryCache -> DiskCache 顺序短路判断，在内存时无需磁盘 I/O）
        val cachedUrl = coilCacheCleaner.getCachedUrl(pickCode)
        if (cachedUrl != null) {
            XLog.d("FileMediaModule.getImage hit Coil cache: fileBean=${fileBean.name}, cachedUrl=$cachedUrl")
            val cachedImageBean = ImageBean(
                url = cachedUrl, fileName = fileBean.name, pickCode = pickCode
            )
            withContext(Dispatchers.Main) {
                imageCacheStore.put(cid, pickCode, cachedImageBean)
            }
            return
        }

        val loadingKey = "$cid-$pickCode"
        if (!imageCacheStore.tryMarkLoading(loadingKey)) {
            XLog.d("FileMediaModule.getImage already loading: fileBean=${fileBean.name}, loadingKey=$loadingKey")
            return
        }

        try {
            runCatching {
                val imageBean = fileRepository.image(
                    pickCode, System.currentTimeMillis() / 1000
                ).imageBean

                withContext(Dispatchers.Main) {
                    imageCacheStore.put(cid, pickCode, imageBean)
                }
                XLog.d("FileMediaModule.getImage request success: fileBean=${fileBean.name}, imageBean=$imageBean")
            }.onFailureToastAndLog(toastProvider)
        } finally {
            imageCacheStore.removeLoading(loadingKey)
        }
    }

    // ==================== 文件属性详情查询 ====================

    suspend fun getFileInfo(fileBean: FileBean) {
        stateHolder.setRefreshing(true)
        runCatching {
            val info = if (fileBean.isFolder) {
                fileRepository.getFileInfo(fileBean.categoryId)
            } else {
                fileRepository.getFileInfo(fileBean.fileId)
            }
            XLog.d("file ${fileBean.name} fileInfo $info ; file bean $fileBean")
            stateHolder.updateDialogState {
                copy(
                    fileInfo = info,
                    targetFileBean = fileBean,
                    activeDialog = FileDialogState.FileInfo
                )
            }
        }.rethrowIfCancelled().onFailureToastAndLog(toastProvider)
        stateHolder.setRefreshing(false)
    }

    // ==================== 视频播放回调与历史同步 ====================

    /**
     * 处理 VideoActivity 返回的播放历史、星标状态与定位结果
     */
    suspend fun onVideoActivityResult(
        pickCode: String,
        cid: String,
        videoHistoryMap: Map<String, VideoBean>,
        starList: List<VideoStarAction> = emptyList()
    ) {
        if (videoHistoryMap.isNotEmpty()) {
            // 委托 FileCacheManager 进行播放进度更新与落盘，通过全局事件流自动驱动 UI 刷新
            FileCacheManager.updateVideoProgress(cid, videoHistoryMap)
        }
        if (starList.isNotEmpty()) {
            handleVideoStarActions(cid, starList)
        }
        if (pickCode.isNotEmpty()) {
            val state = stateHolder.currentContentState
            // 定位账本按「列表身份」分流，而不是硬编码 Folder：
            // - Folder 源：目标可能不在当前目录（例如在 Filter/Star 里跨目录播放），
            //   索引取自该 cid 的目录缓存，key 写 folderKey(cid)，交由下次进场恢复；
            // - 其余源（Search / Filter / Star）：目标就是当前展示的列表，
            //   索引取自 state.fileBeanList，key 用该源自己的 paginationKey
            //   （原实现恒用 folderKey(cid)，导致搜索态索引来自 folder 缓存、顺序不同 → 定位错位）。
            val isFolderSource = state.source is FileListSource.Folder
            val list = if (isFolderSource) FileCacheManager.getDate(cid)?.fileBeanList else state.fileBeanList
            val key = if (isFolderSource) FileListSource.folderKey(cid) else state.source.paginationKey
            val index = list?.indexOfFirst { it.pickCode == pickCode } ?: -1
            XLog.d(
                "FileMediaModule.onVideoActivityResult locate: pickCode=$pickCode, cid=$cid, " +
                        "source=${state.source.paginationKey}, isFolderSource=$isFolderSource, key=$key, " +
                        "listSize=${list?.size ?: -1}, index=$index"
            )
            if (index >= 0 && list != null) {
                val bean = list[index]
                // 账本始终落盘：即便目标列表现并不在屏，也要保证之后回到它时能高亮
                scrollPositionStore.setHighlight(key, bean.uniqueId)
                scrollPositionStore.setLocation(key, LocationBean(index, 0))
                // 非 Folder 源额外补写一份 folderKey(cid) 账本（只写账本、不动 UI）：
                // 列表项携带的是真实父目录 cid，用户在 Filter/Star/Search 里播完后往往会退回该目录的
                // Folder 列表，此时 FileBrowserModule 进场恢复读的是 getHighlight(folderKey(cid))，
                // 若这里不补写，Folder 回屏高亮与定位就会丢。
                if (!isFolderSource) {
                    val folderKey = FileListSource.folderKey(cid)
                    val folderList = FileCacheManager.getDate(cid)?.fileBeanList
                    val folderIndex = folderList?.indexOfFirst { it.pickCode == pickCode } ?: -1
                    if (folderIndex >= 0) {
                        val folderBean = folderList!![folderIndex]
                        scrollPositionStore.setHighlight(folderKey, folderBean.uniqueId)
                        scrollPositionStore.setLocation(folderKey, LocationBean(folderIndex, 0))
                        XLog.d(
                            "FileMediaModule.onVideoActivityResult: mirror ledger to folderKey=$folderKey, " +
                                    "folderIndex=$folderIndex"
                        )
                    } else {
                        XLog.w(
                            "FileMediaModule.onVideoActivityResult: folder cache miss for mirror ledger, " +
                                    "cid=$cid, pickCode=$pickCode, folderSize=${folderList?.size ?: -1}"
                        )
                    }
                }
                // 可能被终端页面影响。所以只有正在展示的列表（key 相等）才滚动并动 UI。
                // 无法更新非当前页的位置，未被布局，不知道非当前页面的 firstVisibleItemIndex 和 firstVisibleItemScrollOffset
                // （原判定是 cid == 当前 cid，会漏掉 Filter/Star 这类「cid 是父目录、但列表身份不同」的态）
                if (key == state.source.paginationKey) {
                    stateHolder.updateContentState { copy(highlightedFileId = bean.uniqueId) }
                    val emitted = _videoResultEvent.tryEmit(index)
                    if (!emitted) {
                        // extraBufferCapacity = 1 且无 replay：上次值未消费时会被静默丢弃
                        XLog.w("FileMediaModule.onVideoActivityResult: videoResultEvent dropped, index=$index")
                    }
                }
            } else {
                XLog.w(
                    "FileMediaModule.onVideoActivityResult: pickCode not found in list, " +
                            "pickCode=$pickCode, key=$key, listSize=${list?.size ?: -1}"
                )
            }
        }
    }

    /**
     * 处理视频播放返回的星标批量变更：
     * 1. 瞬时乐观更新缓存与 UI 状态，并收集回滚闭包；
     * 2. 异步请求 115 服务端落盘，网络失败时自动回滚缓存与 UI 状态并弹窗提示。
     */
    private suspend fun handleVideoStarActions(cid: String, starList: List<VideoStarAction>) {
        val toStarFids = starList.filter { it.star }.map { it.fid }.filter { it.isNotEmpty() }
        val toUnstarFids = starList.filter { !it.star }.map { it.fid }.filter { it.isNotEmpty() }
        XLog.d("handleVideoStarActions: cid=$cid, toStar=${toStarFids.size}, toUnstar=${toUnstarFids.size}")

        val rollbacks = mutableListOf<CacheRollback>()
        if (toStarFids.isNotEmpty()) {
            FileCacheManager.starItems(cid, toStarFids, true)?.let { rollbacks.add(it) }
        }
        if (toUnstarFids.isNotEmpty()) {
            FileCacheManager.starItems(cid, toUnstarFids, false)?.let { rollbacks.add(it) }
        }

        val isCurrentFolder = cid == stateHolder.currentContentState.currentCid
        val beforeList = stateHolder.currentContentState.fileBeanList
        if (isCurrentFolder) {
            val starSet = toStarFids.toSet()
            val unstarSet = toUnstarFids.toSet()
            stateHolder.updateContentState {
                copy(
                    fileBeanList = fileBeanList.map { item ->
                        when (item.fileId) {
                            in starSet -> item.copy(isStar = true, star = 1)
                            in unstarSet -> item.copy(isStar = false, star = 0)
                            else -> item
                        }
                    }
                )
            }
        }

        runCatching {
            if (toStarFids.isNotEmpty()) {
                val res = fileRepository.star(toStarFids.joinToString(","), true)
                check(res.state) { res.errorMsg.ifEmpty { "同步加星失败" } }
            }
            if (toUnstarFids.isNotEmpty()) {
                val res = fileRepository.star(toUnstarFids.joinToString(","), false)
                check(res.state) { res.errorMsg.ifEmpty { "同步取消星失败" } }
            }
        }.onSuccess {
            XLog.d("handleVideoStarActions: star sync success")
        }.onFailure { ex ->
            XLog.e("handleVideoStarActions failed: ${ex.message}", ex)
            rollbacks.forEach { it.rollback() }
            if (isCurrentFolder) {
                stateHolder.updateContentState { copy(fileBeanList = beforeList) }
            }
            toastProvider.showToast("星标同步失败: ${ex.message}")
        }
    }

    fun startSendAria2Service(fileBean: FileBean) {
        if (fileBean.isFolder) {
            toastProvider.showToast("暂时无法下载文件夹")
            return
        }
        serviceBridge.startSendAria2Service(fileBean)
    }

    fun startSendAria2Service(index: Int) {
        val fileBean = stateHolder.currentContentState.fileBeanList.getOrNull(index) ?: return
        startSendAria2Service(fileBean)
    }

    // ==================== 离线种子任务 ====================

    suspend fun getTorrentTask(sha1: String) {
        stateHolder.updateDialogState { copy(torrentBean = TorrentFileBean()) }
        // 命中缓存的情况
        val cached = torrentCacheStore[sha1]
        if (cached != null) {
            stateHolder.updateDialogState {
                copy(
                    torrentBean = cached,
                    activeDialog = FileDialogState.CreateSelectTorrentFile
                )
            }
            stateHolder.setRefreshing(false)
            return
        }

        // 网络请求的情况
        runCatching {
            val sign = fileRepository.getOfflineSign().sign
            fileRepository.getOfflineTorrentTaskList(sha1, sign, UserSessionManager.uid)
        }.rethrowIfCancelled().onSuccess { torrentTask ->
            if (!torrentTask.state) {
                toastProvider.showToast(torrentTask.errorMessage)
                stateHolder.setRefreshing(false)
                return@onSuccess
            }
            val formattedList = torrentTask.torrentFileListWeb.map { b ->
                b.copy(sizeString = b.size.formatFileSize())
            }
            val formattedTask = torrentTask.copy(
                fileSizeString = torrentTask.fileSize.formatFileSize(),
                torrentFileListWeb = formattedList
            )
            torrentCacheStore[sha1] = formattedTask
            stateHolder.updateDialogState {
                copy(
                    torrentBean = formattedTask,
                    activeDialog = FileDialogState.CreateSelectTorrentFile
                )
            }

            XLog.d("getTorrentTask torrentTask fileSize=${formattedTask.fileSize}, fileSizeString=${formattedTask.fileSizeString}, torrentName=${formattedTask.torrentName}, fileCount=${formattedTask.fileCount}, infoHash=${formattedTask.infoHash}")
            stateHolder.setRefreshing(false)
        }.onFailure {
            stateHolder.setRefreshing(false)
        }
    }

    suspend fun addTorrentTask(
        infoHash: String, savePath: String, wanted: String, handle: (Boolean) -> Unit
    ) {
        runCatching {
            val offlineSign = fileRepository.getOfflineSign()
            val sign = offlineSign.sign
            val addTorrentTask = fileRepository.addOfflineTorrentTask(
                infoHash, wanted, savePath, UserSessionManager.uid, sign
            )
            XLog.d("FileMediaModule addTorrentTask infoHash=$infoHash, wanted=$wanted, savePath=$savePath ,addTorrentTask=$addTorrentTask")
            if (addTorrentTask.state) {
                navigator.refresh()
                "任务添加成功，文件已保存至 /云下载/${savePath}"
            } else {
                if (addTorrentTask.errorMsg.contains("请验证账号")) {
                    handle.invoke(true)
                }
                "任务添加失败，${addTorrentTask.errorMsg}"
            }
        }.onSuccess { message ->
            toastProvider.showToast(message)
        }.onFailureToastAndLog(toastProvider)
    }

    // ==================== 在线解压相关 ====================

    /**
     * 解压相关：获取压缩包列表（淘汰全局 selectIndex，全面显式接收 FileBean 参数）
     */
    suspend fun getZipListFile(
        fileBean: FileBean? = stateHolder.currentDialogState.targetFileBean,
        fileName: String = "",
        paths: String = "文件",
        isCheck: Boolean = true
    ) {
        val targetBean = fileBean ?: stateHolder.currentDialogState.targetFileBean ?: return
        if (isCheck && paths == "文件") {
            var isInterrupted = false
            runCatching {
                fileRepository.checkZipStatus(targetBean.pickCode)
            }.rethrowIfCancelled().onSuccess { status ->
                when (status) {
                    is ZipStatus.Encrypted -> {
                        XLog.i("${targetBean.name} 是加密压缩包，拦截流程并弹窗")
                        openUnzipPasswordDialog(targetBean)
                        stateHolder.setRefreshing(false)
                        isInterrupted = true
                    }

                    is ZipStatus.UnsupportedOrError -> {
                        XLog.w("业务不支持或发生错误: ${status.message}")
                        toastProvider.showToast(status.message)
                        stateHolder.setRefreshing(false)
                        isInterrupted = true
                    }

                    is ZipStatus.Normal -> {
                        XLog.d("${targetBean.name} 为普通压缩包，准备直接打开")
                    }

                    is ZipStatus.Loading -> {
                        val message = "正在进行云解压，请稍等...(${status.progress}%)"
                        XLog.i("${targetBean.name} 要云解压，$message")
                        toastProvider.showToast(message)
                        stateHolder.setRefreshing(false)
                        isInterrupted = true
                    }
                }
            }.onFailureToastAndLog(toastProvider)

            if (isInterrupted) return
        }

        runCatching {
            fileRepository.getZipListFile(targetBean.pickCode, fileName, paths)
        }.rethrowIfCancelled().onSuccess { zipList ->
            stateHolder.updateDialogState {
                copy(
                    unzipBeanList = zipList,
                    activeDialog = FileDialogState.Unzip,
                    targetFileBean = targetBean
                )
            }
        }.onFailure { e ->
            stateHolder.setRefreshing(false) // 失败时也确保关闭
            val logTag = resolveCallerTag()
            val userMsg = e.toUserFriendlyMessage()
            XLog.e("[$logTag] $userMsg", e)
            toastProvider.showToast(userMsg)
        }
    }

    fun unzipFile(fileBean: FileBean, moveFailFile: String) {
        val cid = stateHolder.currentContentState.currentCid
        val arrayListOf = arrayListOf(fileBean)
        unzipFile(arrayListOf, cid, moveFailFile)
    }

    fun unzipFile(
        fileBeansList: List<FileBean>,
        cid: String,
        moveFailFile: String,
        pwd: String = ""
    ) {
        val errorCid = moveFailFile.takeIf { it.isNotEmpty() }?.let { data ->
            stateHolder.currentContentState.fileBeanList.firstOrNull { it.isFolder && it.name == data }?.categoryId
        }

        val taskItems = fileBeansList.map { file ->
            UnzipTaskItem(
                fileBean = file,
                targetCid = cid,
                password = pwd.takeIf { it.isNotEmpty() },
                errorCid = errorCid
            )
        }

        // 统一通过门面回调入队并触发 Worker（KEEP 策略保证单 Worker 循环消费动态队列）
        onEnqueueUnzip(taskItems)

        val toastMsg = if (fileBeansList.size == 1) {
            "已提交解压任务：${fileBeansList.first().name}"
        } else {
            "已提交 ${fileBeansList.size} 个解压任务"
        }
        toastProvider.showToast(toastMsg)
    }

    suspend fun decryptZip(
        fileBean: FileBean? = stateHolder.currentDialogState.targetFileBean,
        secret: String
    ) {
        val targetBean = fileBean ?: stateHolder.currentDialogState.targetFileBean ?: return
        val pickCode = targetBean.pickCode
        closeUnzipPasswordDialog()
        runCatching {
            val decryptZip = fileRepository.decryptZip(pickCode, secret)
            if (!decryptZip) {
                toastProvider.showToast("密码错误～")
                return
            }

            if (fileRepository.tryToExtract(pickCode)) {
                getZipListFile(targetBean, isCheck = true)
            } else {
                toastProvider.showToast("服务器解压中～")
            }
        }.rethrowIfCancelled().onFailureToastAndLog(toastProvider)
    }

    // ==================== 弹窗快捷开启入口 ====================

    fun openAria2Dialog() {
        stateHolder.updateDialogState { copy(activeDialog = FileDialogState.Aria2) }
    }

    fun openUnzipAllFileDialog() {
        stateHolder.updateDialogState { copy(activeDialog = FileDialogState.UnzipAllFile) }
    }

    fun openUnzipPasswordDialog(fileBean: FileBean) {
        stateHolder.updateDialogState {
            copy(activeDialog = FileDialogState.UnzipPassword, targetFileBean = fileBean)
        }
    }

    fun closeUnzipPasswordDialog() {
        stateHolder.closeDialog()
    }
}
