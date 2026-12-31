package github.zerorooot.nap511.ui.screen.file

import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material3.FabPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.ui.model.ForceOpenType
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.ui.components.bar.TopBarAction
import github.zerorooot.nap511.ui.components.common.AppBarAction
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.CaptchaVideoDialogHost
import github.zerorooot.nap511.ui.dialog.ForceOpenDialog
import github.zerorooot.nap511.ui.dialog.awaitVerification
import github.zerorooot.nap511.ui.model.FileBannerActions
import github.zerorooot.nap511.ui.model.FileBannerState
import github.zerorooot.nap511.ui.model.FileContentActions
import github.zerorooot.nap511.ui.model.FileDisplayConfig
import github.zerorooot.nap511.ui.model.FileItemActions
import github.zerorooot.nap511.ui.model.FileItemUiModel
import github.zerorooot.nap511.ui.model.LocalHighlightedFileId
import github.zerorooot.nap511.ui.model.FileListDataState
import github.zerorooot.nap511.ui.model.FileListScrollState
import github.zerorooot.nap511.ui.model.FileListSource
import github.zerorooot.nap511.ui.model.FilePathActions
import github.zerorooot.nap511.ui.model.FileScaffoldActions
import github.zerorooot.nap511.ui.model.FileScaffoldState
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.ui.navigation.FileOpener
import github.zerorooot.nap511.ui.navigation.Route
import github.zerorooot.nap511.ui.navigation.extractSubtitles
import github.zerorooot.nap511.ui.player.PlayerPickerHost
import github.zerorooot.nap511.ui.player.rememberPlayerPicker
import github.zerorooot.nap511.ui.system.SystemBarsVisibility
import github.zerorooot.nap511.ui.viewmodel.AudioViewModel
import github.zerorooot.nap511.ui.viewmodel.FileViewModel
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.asScrollState
import github.zerorooot.nap511.util.copy
import github.zerorooot.nap511.util.isNotificationEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@Composable
fun FileScreen(
    fileViewModel: FileViewModel,
    settingUiState: SettingUiState,
    audioViewModel: AudioViewModel,
    isGridScreen: Boolean,
    gridCellMinSize: Dp,
    onNav: (Route) -> Unit,
    openDrawer: () -> Unit,
    drawerState: () -> Boolean,
    fileOpener: FileOpener
) {
    val fabPosition = when (settingUiState.fabPosition) {
        "Start" -> FabPosition.Start
        "Center" -> FabPosition.Center
        "End" -> FabPosition.End
        "EndOverlay" -> FabPosition.EndOverlay
        else -> FabPosition.End
    }
    var pendingStateScrollToIndex by remember { mutableIntStateOf(-1) }
    val contentState by fileViewModel.contentState.collectAsStateWithLifecycle()
    // 高亮窄状态以 State 形态下发条目层（此处不读 .value）——单次点击不触发屏级重组；
    // 高亮也不进 fileItemList 的 remember key，避免点击时全表 FileItemUiModel 重建
    val highlightedFileIdState = fileViewModel.highlightState.collectAsStateWithLifecycle()
    val fileBeanList = contentState.fileBeanList
    val refreshing = contentState.isRefreshing
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current
    var showForceOpenDialogBean by remember { mutableStateOf<FileBean?>(null) }

    // 外部播放器选择器：状态收进 picker holder，三宿主各一行承载
    val playerPicker = rememberPlayerPicker()
    // 911 验证码：宿主 holder + 一行桥接（分派层 suspend 等待，弹窗结果经
    // continuation 回传）；外跳分派 / 内置 openVideo / 随机播放三路共用
    val captchaHolder = remember { CaptchaHolder() }
    val onNeedCaptcha: suspend () -> Boolean = { captchaHolder.awaitVerification() }
    // 选择器重入所需的待定调起参数（文件+字幕；不再持有 URL——取链延迟到选定播放器后，
    // 直链不陈旧）：选中播放器后以 setPackage 重入分派
    var pendingExternalPlay by remember {
        mutableStateOf<Pair<FileBean, SubtitleItem?>?>(null)
    }

    /**
     * 是否开启图片瀑布流模式
     * null: 使用自动判断逻辑(isAutoImagePreview)
     * true: 手动强制开启
     * false: 手动强制关闭
     */
    var isImagePreviewMode by rememberSaveable { mutableStateOf<Boolean?>(null) }

    // 用 derivedStateOf 解决翻页闪烁问题
    // 在翻页追加数据（Load More）的过程中，fileBeanList 包含的是“第一页 + 新加载页”的总列表，其中的图片数量是单调递增的（例如 15 张 -> 30 张）。
    // 只要初始第一页满足阈值（> threshold），在下滑翻页期间 isAutoImagePreview 的计算结果就会持续保持为 true，绝不会中途临时变为 false，
    // 从而彻底杜绝了退出重入的问题。
    val isAutoImagePreview by remember(
        contentState.source,
        fileBeanList,
        settingUiState.autoImagePreviewCount
    ) {
        derivedStateOf {
            val threshold = settingUiState.autoImagePreviewCount.toIntOrNull() ?: 0
            threshold > 0 && fileBeanList.count { it.photoThumb.isNotEmpty() } > threshold
        }
    }

    LaunchedEffect(contentState.source) {
        isImagePreviewMode = null
    }

    val isPreviewActive by rememberUpdatedState(isImagePreviewMode ?: isAutoImagePreview)

    // 优化：异步获取通知开关状态，首帧默认置为 true，避免主线程初次组合时执行 Binder IPC 跨进程查询
    var isNotificationEnabled by remember {
        mutableStateOf(true)
    }
    LaunchedEffect(Unit) {
        isNotificationEnabled = withContext(Dispatchers.IO) {
            context.isNotificationEnabled()
        }
    }

    var isNotificationBannerDismissed by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    val notificationSettingLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        // AppOps 权限查询移入 IO：与首帧 LaunchedEffect 同口径，回调不在主线程阻塞
        scope.launch(Dispatchers.IO) {
            isNotificationEnabled = context.isNotificationEnabled()
        }
    }

    val isIgnoringBatteryOptimizations by fileViewModel.isIgnoringBatteryOptimizations.collectAsStateWithLifecycle()
    val isBatteryBannerDismissed = settingUiState.hideBatteryBanner

    val batterySettingLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        fileViewModel.refreshBatteryOptimizations()
    }

    val listLocation = fileViewModel.getListLocation(contentState.source.paginationKey)
    val listState = key(contentState.source.paginationKey) {
        rememberLazyListState(
            listLocation.firstVisibleItemIndex, listLocation.firstVisibleItemScrollOffset
        )
    }
    val gridState = key(contentState.source.paginationKey) {
        rememberLazyGridState(
            listLocation.firstVisibleItemIndex, listLocation.firstVisibleItemScrollOffset
        )
    }
    val staggeredGrid = key(contentState.source.paginationKey) {
        rememberLazyStaggeredGridState(
            listLocation.firstVisibleItemIndex, listLocation.firstVisibleItemScrollOffset
        )
    }

    val density = LocalDensity.current
    // 1. 设置 35dp 的防抖阈值
    val thresholdPx = rememberSaveable(density) { with(density) { 35.dp.toPx() } }
    var isBottomBarShow by rememberSaveable { mutableStateOf(true) }
    var isTopBarShow by rememberSaveable { mutableStateOf(true) }

    // 声明式绑定当前页面系统状态栏与控制栏的沉浸可见性（全局由 ProvideSystemBars 统一仲裁，返回时无缝恢复）
    SystemBarsVisibility(visible = isTopBarShow)

    // 嵌套滚动监听
    val nestedScrollConnection = rememberFileNestedScrollConnection(
        thresholdPx = thresholdPx,
        isPreviewActive = isPreviewActive,
        isBottomBarShow = isBottomBarShow,
        onTopBarShowChange = { isTopBarShow = it },
        onBottomBarShowChange = { isBottomBarShow = it })


    val currentScrollState =
        remember(isPreviewActive, isGridScreen, staggeredGrid, gridState, listState) {
            when {
                isPreviewActive -> staggeredGrid.asScrollState
                isGridScreen -> gridState.asScrollState
                else -> listState.asScrollState
            }
        }

    // —— actions 冻结捕获桥接层（rememberUpdatedState holder）——
    // contentActions 被长期 remember，其 lambda 内只允许捕获「终身引用」
    // （ViewModel、MutableState、holder）；随重组变化的值一律经 holder
    // 在点击时现取 .value。contentActions 的 remember 由此归零 key，
    // 根治漏 key 导致的陈旧捕获。
    val scrollStateHolder = rememberUpdatedState(currentScrollState)
    val settingUiStateHolder = rememberUpdatedState(settingUiState)
    val fileOpenerHolder = rememberUpdatedState(fileOpener)

    // 采用标准 Compose snapshotFlow 惯用法监听当前视图滚动触底状态并触发加载更多
    LaunchedEffect(currentScrollState) {
        snapshotFlow { currentScrollState.isNearBottom }
            .distinctUntilChanged()
            .collect { isNearBottom ->
                if (isNearBottom && !contentState.isLongClickState) {
                    fileViewModel.loadMoreFiles()
                }
            }
    }

    LaunchedEffect(fileViewModel) {
        fileViewModel.videoResultEvent.collect { index ->
            // 根据当前页面视图模式滚动，使位置接近中央
            val visibleCount = currentScrollState.visibleItemsCount
            val halfCount = if (visibleCount > 0) visibleCount / 2 else 4
            val targetTopIndex = (index - halfCount).coerceAtLeast(0)
            pendingStateScrollToIndex = targetTopIndex
        }
    }

    LaunchedEffect(fileViewModel) {
        fileViewModel.scrollToTopEvent.collect {
            pendingStateScrollToIndex = 0
        }
    }
    // 此时 composition 已 apply、列表已用排序后的数据 measure
    LaunchedEffect(pendingStateScrollToIndex) {
        if (pendingStateScrollToIndex != -1) {
            currentScrollState.requestScrollToItem(pendingStateScrollToIndex, 0)
            pendingStateScrollToIndex = -1
        }
    }

    // 记录上次点击时间，使用 longArrayOf 避免无意义的重组
    val lastClickTime = remember { longArrayOf(0L) }


    val clickHandler = FileClickHandler(
        fileViewModel = fileViewModel,
        fileOpener = fileOpener,
        settingUiState = settingUiState,
        coroutineScope = scope,
        isPreviewActive = isPreviewActive,
        isAutoImagePreview = isAutoImagePreview,
        isExpandedScreen = isGridScreen,
        staggeredGrid = staggeredGrid,
        gridState = gridState,
        listState = listState,
        onTopBarShowChange = { isTopBarShow = it },
        onBottomBarShowChange = { isBottomBarShow = it },
        lastClickTime = lastClickTime,
        // handler 每次重组新建且无状态：易变数据点击时实时读 viewModel/state。
        // 约定：将来若给 handler 加内部可变状态，必须恢复 remember，否则 holder 换代丢状态
        onNeedCaptcha = onNeedCaptcha
    )
    // 点击入口经 holder 转发：contentActions 冻结后仍触达当轮最新 handler
    // 选择规则：组合体内直接消费 → 用 clickHandler（本轮实例，holder 的 .value
    // 在组合内可能仍是上一轮）；喂给被 remember 冻结的 lambda → 用 holder
    val clickHandlerHolder = rememberUpdatedState(clickHandler)

    showForceOpenDialogBean?.let { bean ->
        if (bean.isFolder) {
            toastProvider.showToast("此功能仅支持文件，不支持文件夹")
            showForceOpenDialogBean = null
        } else {
            ForceOpenDialog(
                bean.name,
                onDismissRequest = { showForceOpenDialogBean = null },
            ) {
                fileViewModel.setRefreshingStatus(true)
                when (it) {
                    ForceOpenType.VIDEO -> clickHandler.handleVideoClick(bean, isForceOpen = true)
                    // 「强行打开」语义为「用内置播放器硬解」，必须显式传 isForceOpen，
                    // 否则形参恒取默认 false → 该音频仍会被默认第三方播放器接管
                    ForceOpenType.AUDIO -> clickHandler.handleAudioClick(bean, isForceOpen = true)
                    ForceOpenType.IMAGE -> clickHandler.handlePhotoClick(bean, isForceOpen = true)
                    ForceOpenType.TEXT -> clickHandler.handleTextClick(bean, isForceOpen = true)
                    ForceOpenType.WEB -> clickHandler.handleWebClick(bean)
                    ForceOpenType.ARCHIVE -> clickHandler.handleZipClick(bean)
                    ForceOpenType.TORRENT -> clickHandler.handleTorrentClick(bean)
                }
            }
        }
    }

    // 外部播放分派（文件菜单「外部播放」与播放器选择器重入共用）。
    // 落位约束（勿移动）：Kotlin 本地函数不提升——下方 PlayerPickerHost 的 onPick
    // 委托引用本函数，声明点之前引用会 unresolved reference；而函数体引用 scope，
    // 又不能早于 scope。故必须置于 scope 之后、PlayerPickerHost 之前。
    // 同名符号说明：本函数为 FileScreen 文件菜单入口（视频+音频）；
    // AudioViewModel.launchExternalPlayer 为音频入口（MusicDetailScreen）、
    // VideoActivity.launchExternalVideo 为视频播放页入口。三者媒体范围交叉，
    // 勿望文生义。
    fun launchExternal(fileBean: FileBean, subtitle: SubtitleItem?, setPackage: String?) {
        val isVideo = fileBean.isVideo == 1
        scope.launch {
            fileViewModel.setRefreshingStatus(true)
            fileViewModel.externalPlayerLauncher.dispatchAndLaunch(
                // 视频强制解析 API 取 CDN 直链（既有口径）；音频走 music API（AudioViewModel 单点）
                urlProvider = {
                    if (isVideo) fileOpenerHolder.value.fetchExternalVideoUrl(fileBean)
                    else audioViewModel.fetchExternalAudioUrl(fileBean)
                },
                mimeType = if (isVideo) "video/*" else "audio/*",
                mediaName = fileBean.name,
                subtitle = subtitle,
                setPackage = setPackage,
                // 让位钩子无条件传入（幂等：未在播时零副作用）：
                // ① 音频外部播放——内置音频可能经底部迷你条在播；
                // ② 视频外部播放 vs 内置音频——堵既有双声道并发缺口。
                // 视频自身播放器重设仍在 VideoActivity preLaunch，不受影响
                onBeforeStart = { audioViewModel.yieldForExternalPlay() },
                // 911 验证码钩子：视频/音频统一传（音频永不产生 911，零影响，
                // 且为后续音乐 API 接入留位）
                onNeedCaptcha = onNeedCaptcha,
            ) { list ->
                // 选择器先弹零请求：清刷新态 + 弹 Sheet（默认播放器路径无此回调，
                // 由 dispatch 返回后清理）
                fileViewModel.setRefreshingStatus(false)
                playerPicker.onShowSheet(list)
            }
            // 默认播放器路径：dispatch 内部阻塞取链，调起完成后清理
            fileViewModel.setRefreshingStatus(false)
        }
    }

    // 911 验证码弹窗宿主：与选择器宿主同模式，本层仅一行调用
    CaptchaVideoDialogHost(captchaHolder)

    // 播放器选择器宿主：Dialog 承载收进 Host 内部，本层仅一行调用；
    // onPick 以 setPackage 重入 dispatchAndLaunch（绕过默认值判定，防死循环）；
    // 取链发生在分派内部、选定播放器之后（urlProvider），刷新态覆盖该取链区间
    PlayerPickerHost(playerPicker) { pkg ->
        pendingExternalPlay?.let { [fileBean, subtitle] ->
            // 消费即清空：避免长期持有引用
            pendingExternalPlay = null
            launchExternal(fileBean, subtitle, pkg)
        }
    }

    fun onMenuAria2Download(fileBean: FileBean) {
        val setting = settingUiStateHolder.value
        if (setting.aria2Url.ifEmpty { ConfigKeyUtil.ARIA2_URL_DEFAULT_VALUE } == ConfigKeyUtil.ARIA2_URL_DEFAULT_VALUE) {
            fileViewModel.openAria2Dialog()
        } else {
            fileViewModel.startSendAria2Service(fileBean)
        }
    }

    // ============================================================
    // Extract onBackClick
    // ============================================================
    fun onBack() {
        if (drawerState.invoke()) {
            return
        }
        // 仅当处于普通目录浏览时才保存滚动偏移。若当前为搜索或过滤模式，严禁将搜索结果视口覆盖写入当前父目录的 listLocation！
        if (contentState.currentCid != "0" && !contentState.isLongClickState && !contentState.isQueryState) {
            fileViewModel.setListLocation(contentState.source.paginationKey, currentScrollState)
        }
        isBottomBarShow = true
        isTopBarShow = true
        //触发路径和数据源的改变，重组后交由上方滚动
        fileViewModel.back()
    }

    BackHandler(
        contentState.currentCid != "0" || contentState.isLongClickState || contentState.isQueryState,
        ::onBack
    )

    fun refresh(forceCache: Boolean = false) {
        // Coil 内存与磁盘清理已全部收拢至 FileViewModel 的 IO 协程中执行，此处纯粹发起刷新
        fileViewModel.refresh(forceCache)
    }

    fun myAppBarOnClick(action: AppBarAction) {
        when (action) {
            TopBarAction.BACK -> {
                if (contentState.currentCid == "0" && !contentState.isLongClickState && !contentState.isQueryState) {
                    openDrawer()
                    return
                }
                onBack()
            }

            TopBarAction.SEARCH -> {
                if (!contentState.isQueryState) {
                    fileViewModel.setListLocation(
                        contentState.source.paginationKey,
                        currentScrollState
                    )
                }
                fileViewModel.openSearchDialog()
            }

            TopBarAction.TOP -> {
                fileViewModel.topMultiple()
            }

            TopBarAction.STAR -> {
                fileViewModel.starMultiple()
            }

            MenuItemAction.STAR_FILE_SCREEN -> {
                if (!contentState.isQueryState) {
                    fileViewModel.setListLocation(
                        contentState.source.paginationKey,
                        currentScrollState
                    )
                }
                fileViewModel.starFileScreen()
            }

            TopBarAction.SELECT_UP -> fileViewModel.selectToUp()
            TopBarAction.SELECT_DOWN -> fileViewModel.selectToDown()
            TopBarAction.CUT -> fileViewModel.cut()
            TopBarAction.DELETE -> fileViewModel.deleteMultiple()
            TopBarAction.SELECT_REVERSE -> fileViewModel.selectReverse()
            TopBarAction.TOGGLE_SELECT_ALL -> fileViewModel.toggleSelectAll()
            TopBarAction.UNZIP_ALL -> {
                fileViewModel.openUnzipAllFileDialog()
            }

            TopBarAction.BATCH_RENAME -> {
                fileViewModel.onMultiSelectRename()
            }

            MenuItemAction.GALLERY_MODE -> {
                isImagePreviewMode = !isPreviewActive
            }

            TopBarAction.FILE_SORT -> {
                if (contentState.source is FileListSource.Search) {
                    toastProvider.showToast("搜索模式暂不支持排序")
                } else {
                    fileViewModel.openFileOrderDialog()
                }
            }

            MenuItemAction.RANDOM_PLAY -> {
                // 必须实时取值：本 lambda 被下方 remember(gridState, listState, staggeredGrid,
                // contentState.source.paginationKey, fileOpener, settingUiState) 缓存，捕获组合层的 local val `fileBeanList`
                // 会拿到「新目录骨架屏那一刻」的空列表快照（paginationKey 变化时重建，
                // 之后数据到达只改 fileBeanList、不改 key，lambda 永不重建）。
                val pool = fileViewModel.fileBeanList
                // 加载态按 source 异构：isLoadingFolder 只在 Folder 乐观进场时置位，
                // 分页加载在途走独立窄状态 isLoadingMore（各 source 统一），故必须取或
                val isLoading = contentState.isLoadingFolder || contentState.isLoadingMore
                XLog.d("FileScreen RANDOM_PLAY: source=${contentState.source.paginationKey}, poolSize=${pool.size}, isLoading=$isLoading, shuffle=${settingUiState.shuffleRandomQueue}")
                scope.launch {
                    // 不碰 setRefreshingStatus：该字段驱动下拉转圈，随机播放没有普通点播那样的
                    // 成对置位，单方面复位会掐掉用户正在进行的刷新指示器
                    // （分页在途指示已迁独立窄状态 isLoadingMore，与此无涉）
                    // 开关值显式传参：FileOpener 不再读 settingUiState，避免缓存旧实例导致开关失效
                    fileOpener.openRandomVideo(
                        pool,
                        isLoading = isLoading,
                        shuffle = settingUiState.shuffleRandomQueue,
                        // 911 验证码：与同屏普通点播同口径弹窗（宿主就在原地，近零成本）
                        onNeedCaptcha = onNeedCaptcha
                    )
                }
            }

            MenuItemAction.REFRESH_FILES -> {
                refresh(true)
            }

            else -> {}
        }
    }

    fun itemOnLongClick(fileBean: FileBean) {
        if (!fileViewModel.isLongClickState) {
            fileViewModel.startMultiSelect(fileBean)
            if (!isTopBarShow) {
                isTopBarShow = true
            }
            if (!isBottomBarShow) {
                isBottomBarShow = true
            }
        } else {
            fileViewModel.clearSelection()
        }
    }


    fun fileContentActions(): FileContentActions {
        val bannerActions = FileBannerActions(
            onOpenNotificationSettings = {
                val intent = Intent("android.settings.APP_NOTIFICATION_SETTINGS").apply {
                    putExtra("android.provider.extra.APP_PACKAGE", context.packageName)
                }
                notificationSettingLauncher.launch(intent)
            },
            onDismissNotificationBanner = { isNotificationBannerDismissed = true },
            onOpenBatterySettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:${context.packageName}".toUri()
                }
                batterySettingLauncher.launch(intent)
            },
            onDismissBatteryBanner = {
                fileViewModel.hideBatteryBanner()
            }
        )

        val pathActions = FilePathActions(
            onPathClick = {
                val state = fileViewModel.contentState.value
                val pathString = state.pathList.joinToString("/") { it.name }
                pathString.copy(context)
                toastProvider.showToast("$pathString 已复制到剪切板")
            },
            onPathDoubleClick = {
                scope.launch {
                    scrollStateHolder.value.animateScrollToItem(0, 0)
                }
            },
            onPathLongClick = { name, cid ->
                val state = fileViewModel.contentState.value
                val index = state.pathList.indexOfFirst { it.cid == cid }
                val pathString = state.pathList.take(index + 1)
                    .joinToString(separator = "/") { it.name }
                fileViewModel.setDefaultOfflinePath(name, cid, pathString)
            },
            onPathItemClick = { targetCid ->
                val state = fileViewModel.contentState.value
                if (targetCid != state.currentCid) {
                    if (state.currentCid != "0" && !state.isLongClickState && !state.isQueryState) {
                        fileViewModel.setListLocation(
                            state.source.paginationKey,
                            scrollStateHolder.value
                        )
                    }
                    val targetName = state.pathList.firstOrNull { it.cid == targetCid }?.name ?: ""
                    fileViewModel.navigateTo(cid = targetCid, targetName = targetName)
                }
            }
        )

        val itemActions = FileItemActions(
            onRefresh = {
                refresh()
            },
            onItemClick = { fileBean ->
                if (fileBean.isFolder) {
                    isTopBarShow = true
                    isBottomBarShow = true
                }
                // 经 holder 转发：contentActions 冻结期间仍触达当轮最新 handler
                clickHandlerHolder.value.myItemOnClick(fileBean)
            },
            onItemLongClick = ::itemOnLongClick,
            onCut = { fileViewModel.cut(it) },
            onDelete = { fileViewModel.delete(it) },
            onRename = { fileBean ->
                fileViewModel.openRenameFileDialog(fileBean)
            },
            onFileInfo = { fileBean ->
                fileViewModel.getFileInfo(fileBean)
            },
            onTop = { fileBean ->
                fileViewModel.topFile(fileBean)
            },
            onStar = { fileBean ->
                fileViewModel.starFile(fileBean)
            },
            onUnzip = { fileBean ->
                if (fileBean.isFolder) {
                    toastProvider.showToast("不能解压文件夹！")
                    return@FileItemActions
                }
                if (fileBean.fileIco != R.drawable.zip) {
                    toastProvider.showToast("非压缩文件！")
                    return@FileItemActions
                }
                fileViewModel.unzipFile(fileBean)
            },
            onSetOfflineCid = { fileBean ->
                fileViewModel.setDefaultOfflinePath(fileBean)
            },
            onAria2Download = ::onMenuAria2Download,
            onForceOpen = { showForceOpenDialogBean = it },
            onExternalPlay = { fileBean ->
                // 守卫放宽为视频或音频（菜单项已按 isVideo||isAudio 渲染，此处双保险）
                val isAudio =
                    fileBean.fileIco == R.drawable.mp3   // 与 FileCellItem/FileOpener 音频判定同源
                if (fileBean.isFolder || (fileBean.isVideo != 1 && !isAudio)) {
                    toastProvider.showToast("仅支持视频/音频外部播放")
                    return@FileItemActions
                }
                // 加载守卫（不限文件类型）：内置轨道加载中（onPrepared 将抢跑 start，
                // 让位钩子/pause 拦不住）时任何外部调起都会双声道并发——含「音频加载中
                // 点视频外部播放」。MusicDetail 同款场景由按钮禁用承载，FileScreen 菜单
                // 无禁用态，点击时拦截
                if (audioViewModel.isLoading) {
                    toastProvider.showToast("音频正在加载，请稍候再试外部播放")
                    return@FileItemActions
                }
                // 字幕：规则单一事实源 audioViewModel.externalSubtitleFor（当前曲目 →
                // 手动选择优先 → 留存匹配回退；非当前曲目 → 当前列表文件名匹配）；纯内存
                // 过滤代价近零，点击时前置完成；取链延迟到分派内部（目标播放器确定后）
                // 实时取值口径与 RANDOM_PLAY 分支一致：actions 冻结期间列表已在变
                val subtitle =
                    audioViewModel.externalSubtitleFor(fileBean, extractSubtitles(fileViewModel.fileBeanList))
                pendingExternalPlay = fileBean to subtitle
                launchExternal(fileBean, subtitle, setPackage = null)
            },
            onLoadImage = { fileBean ->
                fileViewModel.getImage(fileBean)
            })

        return FileContentActions(
            bannerActions = bannerActions, pathActions = pathActions, itemActions = itemActions
        )
    }

    // 零 key：所有 lambda 仅捕获终身引用（ViewModel、MutableState、桥接层 holder），
    // 随重组变化的值在点击时经 holder 现取——无需维护 key，天然免疫漏 key 陈旧。
    val contentActions = remember { fileContentActions() }

    val scaffoldState = FileScaffoldState(
        isLongClickState = contentState.isLongClickState,
//        appBarTitle = contentState.appBarTitle,
        appBarTitle = when (val s = contentState.source) {
            is FileListSource.Folder -> contentState.pathList.lastOrNull()?.name ?: s.appName
            else -> s.appName
        },
        isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE,
        isGridScreen = isGridScreen,
        isBottomBarShow = isBottomBarShow,
        isTopBarShow = isTopBarShow,
        hasCurrentMusic = audioViewModel.uiState.playback.currentMusic != null,
        isCutState = contentState.isCutState,
        fabPosition = fabPosition,
        nestedScrollConnection = nestedScrollConnection,
        currentCid = contentState.currentCid,
        isQueryState = contentState.isQueryState,
        isAllSelected = contentState.isAllSelected,
        selectedCount = contentState.selectedCount
    )

    val scaffoldActions = FileScaffoldActions(
        onAppBarClick = { myAppBarOnClick(it) },
        onMusicDetailNav = { onNav(Route.MusicDetail) },
        onCancelCut = { fileViewModel.cancelCut() },
        onCutPaste = { fileViewModel.removeFile() },
        onAddFolder = { fileViewModel.openCreateFolderDialog() })

    val fileItemList = remember(
        contentState.fileBeanList,
        contentState.selectedFileIds
    ) {
        contentState.fileBeanList.map { bean ->
            FileItemUiModel(
                fileBean = bean,
                isSelected = bean.uniqueId in contentState.selectedFileIds
            )
        }
    }

    val contentDataState = FileListDataState(
        currentCid = contentState.currentCid,
        pathList = contentState.pathList,
        fileItemList = fileItemList,
        refreshing = refreshing,
        isLoadingFolder = contentState.isLoadingFolder,
        imageCache = fileViewModel.imageBeanCache[contentState.currentCid],
        // 取只读快照而非活 SnapshotStateMap：FileListDataState 标注 @Immutable，
        // 不应携带原地可变容器（账本写入频率低，快照代价可忽略）
        localThumbPaths = fileViewModel.thumbLocalPathStore.snapshot(),
        paginationKey = contentState.source.paginationKey
    )

    val bannerState = FileBannerState(
        isNotificationEnabled = isNotificationEnabled,
        isNotificationBannerDismissed = isNotificationBannerDismissed,
        isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
        isBatteryBannerDismissed = isBatteryBannerDismissed
    )

    val displayConfig = FileDisplayConfig(
        isExpandedScreen = isGridScreen,
        isPreviewActive = isPreviewActive,
        isImageHdPreview = settingUiState.imageHdPreview,
        gridCellMinSize = gridCellMinSize
    )

    val listScrollState = FileListScrollState(
        listState = listState, gridState = gridState, staggeredGridState = staggeredGrid
    )


    // 外层 Box 承载 testTagsAsResourceId（将子树 testTag 暴露为无障碍 resource-id
    // 供 UiAutomator 锚定），FileScaffold 根节点承载「我的文件」屏锚点；
    // Baseline Profile 滚动旅程借此确认登录后到达列表页
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
    ) {
        FileScaffold(
            state = scaffoldState, actions = scaffoldActions,
            audioViewModel = audioViewModel,
            modifier = Modifier.testTag("screen_myfile")
        ) { innerPadding ->
            CompositionLocalProvider(LocalHighlightedFileId provides highlightedFileIdState) {
                FileScreenContent(
                    innerPadding = innerPadding,
                    dataState = contentDataState,
                    bannerState = bannerState,
                    displayConfig = displayConfig,
                    scrollState = listScrollState,
                    actions = contentActions,
                    isTopBarShow = isTopBarShow
                )
            }
        }
    }
}
