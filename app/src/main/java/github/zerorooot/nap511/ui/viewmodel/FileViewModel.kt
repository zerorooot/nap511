package github.zerorooot.nap511.ui.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.data.local.cache.CacheEvent
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.LocationBean
import github.zerorooot.nap511.data.model.OrderBean
import github.zerorooot.nap511.data.model.PagingCache
import github.zerorooot.nap511.data.model.PathBean
import github.zerorooot.nap511.data.model.RemainingSpaceBean
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.data.model.VideoStarAction
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.data.repository.AuthRepository
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.data.repository.paging.DirectoryPagingCoordinator
import github.zerorooot.nap511.platform.AndroidBackgroundScheduler
import github.zerorooot.nap511.platform.AndroidCoilCacheCleaner
import github.zerorooot.nap511.platform.AndroidServiceBridge
import github.zerorooot.nap511.platform.AppStringProvider
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.platform.FileNavigator
import github.zerorooot.nap511.platform.ThumbnailPathResolver
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.platform.parseDeepLink
import github.zerorooot.nap511.ui.model.FileContentUiState
import github.zerorooot.nap511.ui.model.FileDialogUiState
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.ui.navigation.NavEvent
import github.zerorooot.nap511.ui.viewmodel.module.BackResult
import github.zerorooot.nap511.ui.viewmodel.module.FileBrowserModule
import github.zerorooot.nap511.ui.viewmodel.module.FileCacheSyncModule
import github.zerorooot.nap511.ui.viewmodel.module.FileIntegrationModule
import github.zerorooot.nap511.ui.viewmodel.module.FileMediaModule
import github.zerorooot.nap511.ui.viewmodel.module.FileMutatorModule
import github.zerorooot.nap511.ui.viewmodel.store.FileUiStateHolder
import github.zerorooot.nap511.ui.viewmodel.store.ImageCacheStore
import github.zerorooot.nap511.ui.viewmodel.store.PagingStateStore
import github.zerorooot.nap511.ui.viewmodel.store.ScrollPositionStore
import github.zerorooot.nap511.ui.viewmodel.store.ThumbLocalPathStore
import github.zerorooot.nap511.ui.viewmodel.store.TorrentCacheStore
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.LazyScrollState
import github.zerorooot.nap511.util.copy
import github.zerorooot.nap511.worker.UnzipQueueManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 文件管理门面 ViewModel (Facade)
 * 采用高内聚、低耦合的模块化设计：
 * - 核心状态与缓存由 4 大纯 JVM Store 及 FileUiStateHolder 独立托管；
 * - 业务逻辑由 5 大领域模块（浏览/变更/媒体/缓存同步/外部集成）协同承载；
 * - 门面负责协程作用域调度、Job 竞态取消以及向后兼容的公开方法透传。
 */
@HiltViewModel
@SuppressLint("MutableCollectionMutableState")
class FileViewModel @Inject constructor(
    application: Application,
    internal val fileRepository: FileRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    val pagingCoordinator: DirectoryPagingCoordinator,
    private val toastProvider: ToastProvider,
    val stringProvider: AppStringProvider,
    private val unzipQueueManager: UnzipQueueManager,
    private val thumbnailPathResolver: ThumbnailPathResolver,
    // 构造注入并暴露：FileScreen 经 fileViewModel 取用（外部播放分派）
    val externalPlayerLauncher: ExternalPlayerLauncher,
) : AndroidViewModel(application), FileNavigator {

    internal val context = getApplication<Application>()

    val settingUiStateFlow: StateFlow<SettingUiState> =
        settingsRepository.settingUiStateFlow

    val avatarJsonFlow: Flow<String> =
        settingsRepository.getDataFlow(ConfigKeyUtil.AVATAR_BEAN, "{}")

    fun hideBatteryBanner() {
        viewModelScope.launch {
            settingsRepository.saveData(ConfigKeyUtil.HIDE_BATTERY_BANNER, true)
        }
    }

    fun setDefaultOfflinePath(name: String, cid: String, path: String) {
        viewModelScope.launch {
            settingsRepository.saveData(ConfigKeyUtil.DEFAULT_OFFLINE_CID, cid)
            settingsRepository.saveData(ConfigKeyUtil.DEFAULT_OFFLINE_PATH, path)
        }
        toastProvider.showToast("默认离线保存位置已设为: $name")
    }

    fun setDefaultOfflinePath(fileBean: FileBean) {
        val currentState = contentState.value
        val pathString =
            currentState.pathList.joinToString(separator = "/") { it.name } + "/${fileBean.name}"
        setDefaultOfflinePath(fileBean.name, fileBean.categoryId, pathString)
    }

    fun checkAndSaveAria2(url: String, token: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = authRepository.checkAndSaveAria2(url, token)
            result.onSuccess { msg -> toastProvider.showToast(msg) }
                .onFailure { err -> toastProvider.showToast("aria2配置失败: ${err.localizedMessage}") }
        }
    }

    // ==================== 1. 独立状态容器与缓存 (Store 层) ====================
    val stateHolder = FileUiStateHolder(stringProvider)
    val scrollPositionStore = ScrollPositionStore()
    val pagingStateStore = PagingStateStore()
    val imageCacheStore = ImageCacheStore()
    val torrentCacheStore = TorrentCacheStore()

    /** 缩略图本地缓存路径账本：IO 批量预解析，组合期零磁盘 I/O（FileThumbnail 只读表） */
    val thumbLocalPathStore = ThumbLocalPathStore()

    // ==================== 2. 状态流与事件流向外暴露 (100% 保持 UI 观察兼容) ====================

    /** 1. 文件列表核心浏览与模式状态流 */
    val contentState: StateFlow<FileContentUiState> = stateHolder.contentState

    /** 高亮窄状态（独立于 contentState，单次点击不触发整页重组） */
    val highlightState: StateFlow<String?> = stateHolder.highlightState

    /** 2. 弹窗交互独立状态流（与列表展示彻底物理隔离） */
    val dialogState: StateFlow<FileDialogUiState> = stateHolder.dialogState

    /** 二级 Compose SnapshotStateMap：外层按目录 cid 隔离，内层按文件 pickCode 触发列表单条目精准重组 */
    val imageBeanCache get() = imageCacheStore.imageBeanCache


    // 便捷只读属性访问器（对齐原有 UI/外部组件调用）
    val fileBeanList: List<FileBean> get() = contentState.value.fileBeanList
    val selectedFiles: List<FileBean>
        get() = contentState.value.let { state ->
            state.fileBeanList.filter { it.uniqueId in state.selectedFileIds }
        }
    val currentCid: String get() = contentState.value.currentCid
    val pathList: List<PathBean> get() = contentState.value.pathList
    val isLongClickState: Boolean get() = contentState.value.isLongClickState
    val isQueryState: Boolean get() = contentState.value.isQueryState
    val isRefreshing: StateFlow<Boolean> = contentState
        .map { it.isRefreshing }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val totalCount: Int get() = contentState.value.totalCount
    val orderBean: OrderBean get() = contentState.value.orderBean
    val currentOrderBean: OrderBean get() = browserModule.currentOrderBean
    val currentFilesBeanFcMix: Int get() = browserModule.currentFilesBeanFcMix

    // ==================== 3. 构造平台适配器并装配 5 大 Module ====================

    private val coilCacheCleaner = AndroidCoilCacheCleaner(context)
    private val serviceBridge = AndroidServiceBridge(context)
    private val backgroundScheduler = AndroidBackgroundScheduler(context, toastProvider)


    val browserModule = FileBrowserModule(
        stateHolder = stateHolder,
        pagingStateStore = pagingStateStore,
        imageCacheStore = imageCacheStore,
        fileRepository = fileRepository,
        pagingCoordinator = pagingCoordinator,
        stringProvider = stringProvider,
        coilCacheCleaner = coilCacheCleaner,
        settingUiStateFlow = settingUiStateFlow,
        toastProvider = toastProvider,
        scrollPositionStore = scrollPositionStore
    )

    val mutatorModule = FileMutatorModule(
        stateHolder = stateHolder,
        navigator = this, // 统一注入门面自身，掌控 Job 生命周期
        fileRepository = fileRepository,
        scrollPositionStore = scrollPositionStore,
        imageCacheStore = imageCacheStore,
        coilCacheCleaner = coilCacheCleaner,
        toastProvider = toastProvider,
        isSkipProtectedEnabled = { settingUiStateFlow.value.skipPinnedOrStarredDelete }
    )

    val mediaModule = FileMediaModule(
        stateHolder = stateHolder,
        fileRepository = fileRepository,
        imageCacheStore = imageCacheStore,
        torrentCacheStore = torrentCacheStore,
        scrollPositionStore = scrollPositionStore,
        coilCacheCleaner = coilCacheCleaner,
        serviceBridge = serviceBridge,
        navigator = this, // 统一注入门面自身
        onEnqueueUnzip = { taskItems ->
            unzipQueueManager.enqueueAndStartWorker(taskItems, context)
        },
        toastProvider = toastProvider
    )

    val syncModule = FileCacheSyncModule(
        stateHolder = stateHolder,
        navigator = this, // 统一注入门面自身
        imageCacheStore = imageCacheStore,
        pagingStateStore = pagingStateStore,
        coilCacheCleaner = coilCacheCleaner,
        // 非当前展示目录的静默预拉：把事件携带的目标目录排序快照（order / isAsc / fcMix）
        // 透传给 browserModule，并用 force = true 穿透「已有缓存即早退」保护，
        // 防止同一 cid 并发 notify 时后到的快照被早退吞掉。
        onUpdateFileCache = { cid, sort -> browserModule.updateFileCache(cid, sort, force = true) },
        toastProvider = toastProvider
    )

    val integrationModule = FileIntegrationModule(
        stateHolder = stateHolder,
        navigator = this, // 统一注入门面自身
        fileRepository = fileRepository,
        backgroundScheduler = backgroundScheduler,
        onCopyToClipboard = { text -> text.copy(context) },
        toastProvider = toastProvider
    )

    // ==================== 4. 一次性事件 (One-shot Events) 与生命周期状态 ====================

    /** 统一页面跳转导航事件流 */
    val navigationEvent: Flow<NavEvent> = merge(
        browserModule.navigationEvent,
        integrationModule.navigationEvent
    )

    /** 视频播放结果回传定位事件流 */
    val videoResultEvent: SharedFlow<Int> = mediaModule.videoResultEvent

    /** 列表滚顶事件流（排序切换等场景触发） */
    val scrollToTopEvent: SharedFlow<Unit> = browserModule.scrollToTopEvent

    /** 存储空间状态流（供 MainScreen 抽屉独立观察） */
    val remainingSpace: StateFlow<RemainingSpaceBean> = integrationModule.remainingSpace

    /** 电池优化状态流（初始化与手动刷新时发射） */
    val isIgnoringBatteryOptimizations: StateFlow<Boolean> =
        integrationModule.isIgnoringBatteryOptimizations

    fun refreshBatteryOptimizations() {
        integrationModule.refreshBatteryOptimizations()
    }

    // ==================== 5. Job 句柄集中管控与竞态取消 ====================

    private var getFilesJob: Job? = null
    private var queryJob: Job? = null

    // refresh 在途句柄——下拉刷新在途 + 立即进目录时，迟到响应不得把新目录整体覆写
    private var refreshJob: Job? = null

    /**
     * 目录上下文弹窗拉取 Job 句柄（压缩包列表 / 密码解密 / 种子 / 文件信息四类共用）。
     *
     * 语义契约：
     * 1. 最新优先——启动新拉取前取消在途的前一个：弹窗态全局唯一，并行在途会
     *    「后完成者覆写先完成者」，与用户最后点击不一致。最新优先口径下，前序
     *    意图被静默抢占是既定设计取舍（与 queryJob/getFilesJob 既有语义一致）；
     *    200ms 点击防抖系死代码（lastClickTime 无写入点），并发安全只能由本句柄
     *    承载，勿依赖防抖；
     * 2. 集中取消——各目录导航入口（navigateTo / back / refresh / search / filter /
     *    star）与 queryJob/getFilesJob 同步取消，杜绝用户已离开当前目录上下文后
     *    「迟到弹窗」（如压缩包加载期间返回上一级）；
     *    back() 特殊——真正在途时本次返回被取消消耗（cancelDialogFetch 返 true →
     *    早退，不导航、留在原地），与多选退出「返回先退多选」先例一致；
     * 3. 弹窗关闭即取消——closeUnzipDialog / closeFileInfoDialog /
     *    closeCreateSelectTorrentFileDialog 三处 UI 关闭透传经 closeFetchDialog
     *    助手同步取消，封堵「弹窗内面包屑拉取在途 + 关闭弹窗 → 拉取成功后
     *    弹窗复活」；
     * 4. 取消仅终止在途拉取，不回退、不关闭已写入的弹窗态——已弹出的对话框
     *    结构性安全：cancel 本身不写 dialogState；四类受管弹窗的 activeDialog
     *    写入点仅为拉取成功出口（getFileInfo、getTorrentTask 缓存命中与网络成功
     *    出口、getZipListFile 成功出口、openUnzipPasswordDialog 密码拦截）与 UI
     *    关闭回调（拉取开始时的 torrentBean 重置属数据字段写入，取消后残留
     *    无害，不显示弹窗）。
     * 5. 取消有感知——所有取消统一经 cancelDialogFetch()：真正在途（isActive）
     *    的拉取被取消时弹一次「加载已取消」；已完成/空句柄的取消调用不弹。
     *    模块层守卫仍零失败 Toast——提醒职责在取消发起方（本类），与 911 方案
     *    「验证取消」先例同口径（用户主动取消应有感知）。
     */
    private var dialogFetchJob: Job? = null

    /**
     * 统一取消入口：取消在途弹窗拉取；真正在途时提醒用户不再加载。
     *
     * isActive 守卫是提醒的唯一判据——各取消入口的调用多数指向已完成或空句柄
     * （如弹窗已出后的关闭、新启动点抢占），无守卫则会对空取消骚扰性弹
     * 「加载已取消」。
     *
     * @return true = 本次真实取消了在途拉取（含提醒）；false = 句柄已完成/空，
     *      零作用。back() 依此实现「返回优先取消」（true 时消耗本次返回，不导航）。
     */
    private fun cancelDialogFetch(): Boolean {
        val job = dialogFetchJob ?: return false
        if (!job.isActive) {
            dialogFetchJob = null
            return false
        }
        job.cancel()
        toastProvider.showToast("加载已取消")
        dialogFetchJob = null
        return true
    }

    init {
        // 集中监听缓存事件（长轮询任务随 ViewModel 作用域取消）
        viewModelScope.launch {
            FileCacheManager.cacheEvents.collect { event ->
                // Coil 缓存被全量清理时，已解析的本地路径全部失效，清空账本等待列表刷新后重解析
                if (event is CacheEvent.AllCleared) {
                    thumbLocalPathStore.clear()
                }
                syncModule.handleCacheEvent(event)
            }
        }

        // 列表数据变化时在 IO 协程上批量预解析缩略图本地缓存路径（组合期零磁盘 I/O）
        viewModelScope.launch {
            contentState
                .map { it.fileBeanList }
                .distinctUntilChanged()
                .collect { resolveThumbLocalPaths(it) }
        }

        // 监听设置变化（排序、置顶变动）
        viewModelScope.launch {
            settingUiStateFlow.collect { settings ->
                browserModule.onSettingsChanged(settings.keepFoldersOnTop)
            }
        }
    }

    // ==================== 5.5 缩略图本地缓存路径批量预解析 ====================

    /** 解析协程句柄：列表快速连续变化时取消上一轮未完成的解析，避免重叠查盘 */
    private var resolveThumbJob: Job? = null

    /**
     * 在 IO 协程上批量解析列表项缩略图的 Coil 本地缓存路径，写入 [thumbLocalPathStore]。
     *
     * 解析范围 = 「有缩略图」的全部条目，分两档：
     * - 未解析过的 key：首次解析，命中写绝对路径，未命中写空串占位；
     * - 已解析过的 key：重跑解析——一方面补录浏览期间新落盘的缓存（Coil 下载后
     *   账本原先永远发现不了），另一方面借 getCoilCacheUrl 内部的 setLastModified
     *   持续续期，防止高频浏览目录的缩略图被启动时的 cleanExpiredCoilDiskCache（7 天阈值）误清。
     *
     * 同一时刻仅一个解析协程（[resolveThumbJob] 前轮取消），组合期依旧零磁盘 I/O。
     */
    private fun resolveThumbLocalPaths(list: List<FileBean>) {
        val targetKeys = list.asSequence()
            .filter { it.photoThumb.isNotEmpty() && it.fileId.isNotEmpty() }
            .map { it.fileId }
            .distinct()
            .toList()
        if (targetKeys.isEmpty()) return

        resolveThumbJob?.cancel()
        resolveThumbJob = viewModelScope.launch {
            thumbLocalPathStore.putAll(thumbnailPathResolver.resolveAll(targetKeys))
        }
    }

    // ==================== 6. 对外兼容性方法透传 (UI 层零修改) ====================

    // 滚动位置与点击
    fun setListLocation(key: String, scrollState: LazyScrollState) {
        val locationBean = LocationBean(
            scrollState.firstVisibleItemIndex,
            scrollState.firstVisibleItemScrollOffset
        )
        scrollPositionStore.setLocation(key, locationBean)
    }


    fun getListLocation(key: String): LocationBean =
        scrollPositionStore.getLocation(key)

    fun setListLocationAndClickCache(fileBean: FileBean, state: LazyScrollState) {
        val paginationKey = contentState.value.source.paginationKey
        scrollPositionStore.setHighlight(paginationKey, fileBean.uniqueId)
        stateHolder.setHighlightedFileId(fileBean.uniqueId)
        scrollPositionStore.setLocation(
            paginationKey,
            LocationBean(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        )
    }


    // 状态与弹窗控制
    fun setRefreshingStatus(status: Boolean) = stateHolder.setRefreshing(status)
    fun closeDialog() = stateHolder.closeDialog()

    // 浏览与选择操作
    // 挂起并透传返回值：false 表示未登录，由调用方（MainScreen）直接跳转登录页
    suspend fun loadCacheFile(): Boolean = browserModule.loadCacheFile()
    fun updateFileCache(cid: String) = viewModelScope.launch { browserModule.updateFileCache(cid) }

    // ==================== 统一导航调度实现 (实现 FileNavigator) ====================

    override fun navigateTo(cid: String) {
        navigateTo(cid, targetName = "")
    }

    /**
     * 统揽全场景的唯一导航调度入口（支持参数默认值向后兼容）
     */
    fun navigateTo(cid: String, targetName: String = "") {
        val current = stateHolder.currentContentState
        // 幂等守卫：若当前已处于该目录骨架屏加载中，直接忽略重复触发，杜绝任务抖动
        if (current.isLoadingFolder && current.currentCid == cid) {
            return
        }

        queryJob?.cancel() // 1. 斩断搜索 Job，防止搜索结果迟到覆盖
        getFilesJob?.cancel() // 2. 取消前序目录慢请求，彻底根除覆盖竞态
        refreshJob?.cancel() // 取消在途下拉刷新，防迟到响应覆写新目录（目录踩踏竞态）
        cancelDialogFetch() // 取消在途弹窗拉取（压缩包/种子/文件信息），防迟到弹窗；真正在途时提醒「加载已取消」

        val needsFetch = browserModule.prepareOptimisticNavigation(cid, targetName)
        if (!needsFetch) return

        getFilesJob = viewModelScope.launch {
            // 内存 miss → 先异步磁盘回源（IO，保留「磁盘命中 0ms 直出」语义，磁盘 IO 移出主线程）；
            // 磁盘 miss 或目录已过期 → 走网络。回源与网络串行，避免双写竞态。
            val diskCached = withContext(Dispatchers.IO) {
                runCatching { FileCacheManager.getDate(cid) }.getOrNull()
            }
            if (PagingCache.displayable(diskCached, cid) &&
                stateHolder.currentContentState.currentCid == cid &&
                stateHolder.currentContentState.isLoadingFolder
            ) {
                browserModule.serveFromDiskFallback(diskCached!!)
                return@launch
            }
            browserModule.getFiles(cid)
        }
    }

    /** 向后兼容现有 UI 调用的门面函数 (UI 层零修改) */
    fun getFiles(cid: String) = navigateTo(cid)

    fun back() = viewModelScope.launch {
        queryJob?.cancel()
        // 返回优先取消：弹窗拉取真正在途时，本次返回仅取消加载（含提醒）、
        // 不导航——与多选退出「返回先退多选」消耗语义一致；被取消点击点亮的
        // 转圈必须在此复位（loadMoreFiles 门禁，否则触底分页被静默禁掉）。
        // 第二按返回时句柄已空，正常导航。
        if (cancelDialogFetch()) {
            stateHolder.setRefreshing(false)
            return@launch
        }
        // 骨架屏加载中点按返回：立即取消网络请求并瞬间回滚快照
        if (stateHolder.currentContentState.isLoadingFolder) {
            getFilesJob?.cancel()
            browserModule.rollbackSnapshot()
            return@launch
        }

        when (val result = browserModule.back()) {
            is BackResult.NavigateTo -> navigateTo(result.targetCid)
            // else（Handled/NotHandled）无导航复位路径：多选退出 / 剪切退出时
            // （在途拉取已被上方早退消耗，此处为第二道防线：兜住其他置位来源，
            // 如未跟踪 refresh 协程持转圈），isRefreshing 若被某次点击置位必须
            // 在此复位——该字段同时是 loadMoreFiles 的门禁
            // （FileBrowserModule.loadMoreFiles），残留会静默禁掉触底分页。
            // query 缓存命中分支 setFiles 已复位，重复复位等值无 emit，幂等无害；
            // NotHandled 仅根目录可达且 BackHandler 禁用（FileScreen），实际不触达。
            else -> stateHolder.setRefreshing(false)
        }
    }

    override fun refresh(forceCache: Boolean) = launchRefresh {
        // refresh 纳入句柄管控（navigateTo/back 可取消），消除「刷新在途+进目录」覆写竞态
        browserModule.refresh(forceCache)
    }

    override fun refresh(cid: String, forceCache: Boolean) = launchRefresh {
        browserModule.refresh(cid, forceCache)
    }

    /** refresh 两个重载共享的取消与句柄管控：取消在途查询/弹窗拉取/旧刷新，再启动新刷新 */
    private fun launchRefresh(block: suspend () -> Unit) {
        queryJob?.cancel()
        cancelDialogFetch() // 取消在途弹窗拉取（压缩包/种子/文件信息），防迟到弹窗；真正在途时提醒「加载已取消」
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { block() }
    }

    fun loadMoreFiles() = viewModelScope.launch { browserModule.loadMoreFiles() }

    override fun updateOrder(order: OrderBean, fcMix: Int) {
        viewModelScope.launch { browserModule.updateOrder(order, fcMix) }
    }

    fun search(searchKey: String) {
        getFilesJob?.cancel()
        queryJob?.cancel()
        cancelDialogFetch() // 取消在途弹窗拉取（压缩包/种子/文件信息），防迟到弹窗；真正在途时提醒「加载已取消」
        if (stateHolder.currentContentState.isLoadingFolder) {
            stateHolder.updateContentState { copy(isLoadingFolder = false) }
        }
        queryJob = viewModelScope.launch { browserModule.search(searchKey) }
    }

    fun filterFile(type: Int, name: String, order: OrderBean = orderBean) {
        getFilesJob?.cancel()
        queryJob?.cancel()
        cancelDialogFetch() // 取消在途弹窗拉取（压缩包/种子/文件信息），防迟到弹窗；真正在途时提醒「加载已取消」
        if (stateHolder.currentContentState.isLoadingFolder) {
            stateHolder.updateContentState { copy(isLoadingFolder = false) }
        }
        queryJob = viewModelScope.launch { browserModule.filterFile(type, name, order) }
    }

    fun starFileScreen() {
        // 约束：剪切态下不允许进入星标视图；保留 cutFileList / isCutState，只中止本次进入。
        // 星标视图不携带可粘贴的目标目录语义（currentCid 仍是进入前的目录），
        // 在此继续剪切会让用户在星标页误判粘贴目标。
        // 守卫必须在 cancel Job 之前：否则拦截会把进行中的分页/搜索 Job 一并杀掉，
        // 产生「点了没反应但列表卡住」的次生故障。
        if (stateHolder.currentContentState.isCutState) {
            toastProvider.showToast("剪切状态下不能进入星标视图")
            return
        }
        getFilesJob?.cancel()
        queryJob?.cancel()
        cancelDialogFetch() // 取消在途弹窗拉取（压缩包/种子/文件信息），防迟到弹窗；真正在途时提醒「加载已取消」
        if (stateHolder.currentContentState.isLoadingFolder) {
            stateHolder.updateContentState { copy(isLoadingFolder = false) }
        }
        queryJob = viewModelScope.launch { browserModule.starFileScreen(orderBean) }
    }

    fun starFile(fileBean: FileBean) = viewModelScope.launch {
        mutatorModule.starFile(fileBean)
    }

    fun topFile(fileBean: FileBean) = viewModelScope.launch {
        mutatorModule.topFile(fileBean)
    }

    fun select(fileBean: FileBean) = browserModule.select(fileBean)
    fun selectToUp() = browserModule.selectToUp()
    fun selectToDown() = browserModule.selectToDown()
    fun selectReverse() = browserModule.selectReverse()
    fun toggleSelectAll() = browserModule.toggleSelectAll()
    fun clearSelection() = browserModule.clearSelection()
    fun startMultiSelect(fileBean: FileBean) = browserModule.startMultiSelect(fileBean)
    fun recoverFromLongPress() = browserModule.recoverFromLongPress()

    // 文件操作（增删改移）
    fun onMultiSelectRename() = mutatorModule.onMultiSelectRename()
    fun createFolder(name: String) = viewModelScope.launch { mutatorModule.createFolder(name) }
    fun rename(fileBean: FileBean? = null, name: String) =
        viewModelScope.launch { mutatorModule.rename(fileBean, name) }

    fun batchRename(renameMap: Map<String, String>) =
        viewModelScope.launch { mutatorModule.batchRename(renameMap) }

    fun delete(fileBean: FileBean) = viewModelScope.launch { mutatorModule.delete(fileBean) }
    fun deleteMultiple() = viewModelScope.launch { mutatorModule.deleteMultiple() }
    fun starMultiple() = viewModelScope.launch { mutatorModule.starMultiple() }
    fun topMultiple() = viewModelScope.launch { mutatorModule.topMultiple() }


    fun cut(targetBean: FileBean? = null) = mutatorModule.cut(targetBean)
    fun cancelCut() = mutatorModule.cancelCut()
    fun removeFile() = viewModelScope.launch { mutatorModule.removeFile() }
    fun confirmDiscardVideos(discardList: List<VideoBean>, targetCid: String) =
        viewModelScope.launch { mutatorModule.confirmDiscardVideos(discardList, targetCid) }

    fun cancelDiscardVideos(discardList: List<VideoBean>, targetCid: String) =
        viewModelScope.launch { mutatorModule.cancelDiscardVideos(discardList, targetCid) }

    // 媒体与任务操作
    fun getImage(fileBean: FileBean) = viewModelScope.launch { mediaModule.getImage(fileBean) }
    fun getFileInfo(fileBean: FileBean) {
        cancelDialogFetch()
        dialogFetchJob = viewModelScope.launch { mediaModule.getFileInfo(fileBean) }
    }

    fun onVideoActivityResult(
        pickCode: String,
        cid: String,
        map: Map<String, VideoBean>,
        starList: List<VideoStarAction>
    ) = viewModelScope.launch {
        mediaModule.onVideoActivityResult(pickCode, cid, map, starList)
    }

    fun startSendAria2Service(fileBean: FileBean) = mediaModule.startSendAria2Service(fileBean)
    fun getTorrentTask(sha1: String) {
        cancelDialogFetch()
        dialogFetchJob = viewModelScope.launch { mediaModule.getTorrentTask(sha1) }
    }
    fun addTorrentTask(
        infoHash: String,
        savePath: String,
        wanted: String,
        handle: (Boolean) -> Unit
    ) =
        viewModelScope.launch { mediaModule.addTorrentTask(infoHash, savePath, wanted, handle) }

    fun getZipListFile(
        fileBean: FileBean? = null,
        fileName: String = "",
        paths: String = "文件",
        isCheck: Boolean = true
    ) {
        cancelDialogFetch()
        dialogFetchJob = viewModelScope.launch {
            mediaModule.getZipListFile(fileBean, fileName, paths, isCheck)
        }
    }

    fun unzipFile(fileBean: FileBean) = viewModelScope.launch {
        mediaModule.unzipFile(
            fileBean,
            settingUiStateFlow.value.moveFailFile
        )
    }

    fun unzipFile(fileBeansList: List<FileBean>, cid: String, pwd: String = "") =
        viewModelScope.launch { mediaModule.unzipFile(fileBeansList, cid, pwd) }

    fun decryptZip(fileBean: FileBean? = null, secret: String) {
        cancelDialogFetch()
        dialogFetchJob = viewModelScope.launch { mediaModule.decryptZip(fileBean, secret) }
    }

    // 弹窗快捷开启与关闭方法透传
    fun openCreateFolderDialog() = mutatorModule.openCreateFolderDialog()
    fun openRenameFileDialog(fileBean: FileBean) = mutatorModule.openRenameFileDialog(fileBean)
    fun openDiscardVideosDialog(discardList: List<VideoBean>, targetCid: String) =
        mutatorModule.openDiscardVideosDialog(discardList, targetCid)

    fun openSearchDialog() = browserModule.openSearchDialog()
    fun openFileOrderDialog() = browserModule.openFileOrderDialog()
    fun openAria2Dialog() = mediaModule.openAria2Dialog()
    fun openUnzipAllFileDialog() = mediaModule.openUnzipAllFileDialog()
    fun closeUnzipPasswordDialog() = mediaModule.closeUnzipPasswordDialog()

    /**
     * 关闭拉取结果弹窗并同步取消在途拉取。
     *
     * 关闭即取消：封堵「弹窗内面包屑拉取在途 + 关闭弹窗 → 拉取成功后弹窗复活」。
     * 仅三类拉取结果弹窗（Unzip / FileInfo / Torrent）走本助手；通用 closeDialog()
     * 绝不取消（组合期空转调用），closeUnzipPasswordDialog() 不取消
     * （取消无收益 + 组合期空转风险类）。
     * 关闭若取消到真正在途的拉取（如面包屑切换在途），同样提醒「加载已取消」。
     */
    private fun closeFetchDialog() {
        cancelDialogFetch()
        closeDialog()
    }

    fun closeCreateFolderDialog() = closeDialog()
    fun closeSearchDialog() = closeDialog()
    fun closeRenameFileDialog() = closeDialog()
    fun closeBatchRenameDialog() = closeDialog()
    fun closeFileInfoDialog() = closeFetchDialog()
    fun closeFileOrderDialog() = closeDialog()
    fun closeAria2Dialog() = closeDialog()
    fun closeUnzipDialog() = closeFetchDialog()
    fun closeUnzipAllFileDialog() = closeDialog()
    fun closeCreateSelectTorrentFileDialog() = closeFetchDialog()
    fun closeDiscardVideosDialog() = closeDialog()

    // 外部集成
    fun handleDeepLink(intent: Intent?) = viewModelScope.launch {
        val action = parseDeepLink(intent) ?: return@launch
        integrationModule.handleAction(action)
    }

    fun handleOfflineTask(forceRecreate: Boolean = false) =
        viewModelScope.launch {
            integrationModule.handleOfflineTask(
                settingUiStateFlow.value.currentOfflineTask,
                forceRecreate
            )
        }

    fun getRemainingSpace() =
        viewModelScope.launch { integrationModule.getRemainingSpace() }
}
