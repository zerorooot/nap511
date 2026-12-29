package github.zerorooot.nap511.ui.screen.file

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import github.zerorooot.nap511.data.model.LocationBean
import github.zerorooot.nap511.data.model.OfflineTask
import github.zerorooot.nap511.ui.navigation.Route
import github.zerorooot.nap511.ui.components.common.AppBarAction
import github.zerorooot.nap511.ui.components.bar.AppTopBarOfflineFile
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.components.bar.TopBarAction
import github.zerorooot.nap511.ui.components.item.OfflineCellItem
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.copy
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.util.rememberListDetailDirective
import github.zerorooot.nap511.ui.viewmodel.OfflineFileUiState
import github.zerorooot.nap511.ui.viewmodel.OfflineFileViewModel
import kotlinx.coroutines.launch
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.LazyVerticalGridScrollbar
import my.nanihadesuka.compose.ScrollbarSettings
import java.util.StringJoiner
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed


/**
 * 离线下载页面的公共交互事件集合
 */
@Immutable
data class OfflineFileActions(
    val getListLocation: (Int) -> LocationBean,
    val onSaveScrollPosition: (page: Int, state: Any) -> Unit,
    val onRefresh: () -> Unit,
    val onClearFinish: () -> Unit,
    val onClearError: () -> Unit,
    val onDeleteTask: (OfflineTask) -> Unit,
    val onOpenTaskDialog: (OfflineTask) -> Unit,
    val onLoadMoreCompleted: () -> Unit,
    val onLoadMoreDownloading: () -> Unit,
    val onLoadMoreFailed: () -> Unit,
    val getFiles: (String) -> Unit,
    val onClick: () -> Unit,
    val onNavigate: (Route) -> Unit,
    val selectedPage: MutableIntState,
)


@Composable
fun OfflineFileScreen(
    offlineFileViewModel: OfflineFileViewModel,
    isExpandedScreen: Boolean,
    isGridScreen: Boolean,
    gridCellMinSize: Dp,
    getFiles: (String) -> Unit,
    onClick: () -> Unit,
    onNavigate: (Route) -> Unit,
) {
    val uiState by offlineFileViewModel.uiState.collectAsStateWithLifecycle()
    val actions = remember(
        offlineFileViewModel,
        getFiles,
        onClick,
        onNavigate
    ) {
        OfflineFileActions(
            getListLocation = offlineFileViewModel::getListLocation,
            onSaveScrollPosition = offlineFileViewModel::setListLocation,
            onRefresh = offlineFileViewModel::refresh,
            onClearFinish = offlineFileViewModel::clearFinish,
            onClearError = offlineFileViewModel::clearError,
            onDeleteTask = offlineFileViewModel::delete,
            onOpenTaskDialog = {
                onNavigate.invoke(Route.OfflineFileInfoDialog(it.infoHash))
            },
            onLoadMoreCompleted = offlineFileViewModel::loadMoreCompletedTasks,
            onLoadMoreDownloading = offlineFileViewModel::loadMoreDownloadingTasks,
            onLoadMoreFailed = offlineFileViewModel::loadMoreFailedTasks,
            getFiles = getFiles,
            onClick = onClick,
            onNavigate = { onNavigate.invoke(Route.OfflineDownload) },
            selectedPage = offlineFileViewModel.selectedPage
        )
    }

    if (isExpandedScreen) {
        AdaptiveOfflineScreen(
            uiState = uiState,
            selectedTaskState = offlineFileViewModel.selectedTask,
            isGridScreen = isGridScreen,
            gridCellMinSize = gridCellMinSize,
            actions = actions
        )
    } else {
        OfflineFileContent(
            uiState = uiState,
            gridCellMinSize = gridCellMinSize,
            isGridScreen = isGridScreen,
            actions = actions,
            onItemClick = { item ->
                getFiles(item.fileId.ifEmpty { item.wpPathId })
            }
        )
    }

}

/**
 * 自适应离线下载中心主界面
 *
 * 核心设计：
 * 1. 采用 Nav3 [ListDetailSceneStrategy] 与 [NavDisplay] 驱动；
 * 2. 多设备自适应：
 *    - 手机端：左侧任务列表独占屏幕，点击某任务进入全屏详情页，左上角提供返回箭头；
 *    - 平板/折叠屏/桌面：双栏并排，左侧为任务列表与操作栏，右侧常驻展示任务详情；
 * 3. 智能选择与占位：
 *    - 宽屏进入时，若未选中任何任务，自动选择首条任务展开；
 *    - 若当前没有任何离线任务，右侧显示视觉友好的“新建下载”引导卡片。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun AdaptiveOfflineScreen(
    uiState: OfflineFileUiState,
    selectedTaskState: MutableState<OfflineTask?>,
    isGridScreen: Boolean,
    gridCellMinSize: Dp,
    actions: OfflineFileActions,
) {
    // 1. 依据屏幕宽度规格计算分栏指令与双栏激活状态
    val directive = rememberListDetailDirective()

    // 2. 当前选中的离线任务对象与 Nav3 返回栈
    var selectedTask by selectedTaskState
    val backStack: NavBackStack<NavKey> = rememberNavBackStack(OfflineNavKey.TaskList)
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(directive = directive)

    // 宽屏布局详情选择走屏内选中：copy 生成局部 actions（val 字段），
    // 不再组合期变更 @Immutable actions 的 var 字段
    val localActions = remember(actions, selectedTaskState) {
        actions.copy(onOpenTaskDialog = { offlineTask -> selectedTask = offlineTask })
    }

    // 5. 详情面板公共渲染方法（统一复用，避免在 placeholder 与 entry 间冗余重复）
    val renderTaskDetail: @Composable (task: OfflineTask, onDeleted: () -> Unit) -> Unit =
        { targetTask, onDeleted ->
            TaskDetailPane(
                task = targetTask,
                onDeleteTask = {
                    actions.onDeleteTask(it)
                    onDeleted()
                },
                onOpenFile = { targetCid ->
                    actions.getFiles(targetCid)
                }
            )
        }

    // 6. Nav3 驱动的自适应展示容器
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        sceneStrategies = listOf(listDetailStrategy),
        entryProvider = entryProvider {
            // 左侧任务列表面板
            entry<OfflineNavKey.TaskList>(
                metadata = ListDetailSceneStrategy.listPane(
                    detailPlaceholder = {
                        if (selectedTask != null) {
                            renderTaskDetail(selectedTask!!) { selectedTask = null }
                        } else {
                            OfflineTaskEmptyPlaceholder {
                                actions.onNavigate.invoke(Route.OfflineDownload)
                            }
                        }
                    }
                )
            ) {
                OfflineFileContent(
                    uiState = uiState,
                    gridCellMinSize = gridCellMinSize,
                    isGridScreen = isGridScreen,
                    // localActions：屏内选中覆盖经 copy 注入（原 var 变更对下游不可见路径的等价替代）
                    actions = localActions,
                    onItemClick = {
                        selectedTask = it
                    }
                )
            }

            // 右侧任务详情面板
            entry<OfflineNavKey.TaskDetail>(
                metadata = ListDetailSceneStrategy.detailPane()
            ) { detailKey ->
                renderTaskDetail(detailKey.offlineTask) {
                    backStack.removeLastOrNull()
                }
            }
        }
    )
}

/**
 * 无状态（Stateless）UI 组件：不依赖任何 ViewModel
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OfflineFileContent(
    uiState: OfflineFileUiState,
    gridCellMinSize: Dp,
    isGridScreen: Boolean,
    actions: OfflineFileActions,
    onItemClick: ((OfflineTask) -> Unit),
) {
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current
    val scope = rememberCoroutineScope()

    // Tab 页标题及数量提示
    val tabs = listOf(
        "完成记录 (${uiState.offlineInfo.finishedCount})",
        "正在下载 (${uiState.offlineInfo.downloadingCount})",
        "下载失败 (${uiState.offlineInfo.failedCount})",
    )
    val pagerState = rememberPagerState(
        initialPage = actions.selectedPage.intValue,
        pageCount = { tabs.size }
    )

    // 监听滑动或点击，实时同步当前 settledPage 到 ViewModel 中
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            actions.selectedPage.intValue = page
        }
    }


    // 菜单操作逻辑：直接接收选中的 OfflineTask 对象
    val menuOnClick = { action: MenuItemAction, item: OfflineTask ->
        when (action) {
            MenuItemAction.COPY_LINK -> copyDownloadUrl(context, item.url, -1, toastProvider)
            MenuItemAction.DELETE_FILE -> actions.onDeleteTask(item)
            MenuItemAction.FILE_INFO -> actions.onOpenTaskDialog(item)
            else -> {}
        }
    }

    val appBarOnClick = { action: AppBarAction ->
        when (action) {
            MenuItemAction.REFRESH_OFFLINE_FILES -> actions.onRefresh()
            MenuItemAction.CLEAR_COMPLETED -> actions.onClearFinish()
            MenuItemAction.CLEAR_FAILED -> actions.onClearError()
            MenuItemAction.COPY_PAGE_LINK -> {
                val stringJoiner = StringJoiner("\n")
                val allTasks = when (pagerState.currentPage) {
                    0 -> uiState.completedList
                    1 -> uiState.downloadingList
                    2 -> uiState.failedList
                    else -> uiState.completedList
                }
                if (allTasks.isNotEmpty()) {
                    allTasks.forEach { i ->
                        stringJoiner.add(
                            i.url.replace(Regex("&dn=.*"), "").trim()
                        )
                    }
                    copyDownloadUrl(context, stringJoiner.toString(), allTasks.size, toastProvider)

                } else {
                    toastProvider.showToast("没有链接")
                }
            }

            TopBarAction.DRAWER_MENU -> actions.onClick()
            else -> {}
        }
    }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)) {
        AppTopBarOfflineFile(
            ConfigKeyUtil.OFFLINE_LIST,
            appBarOnClick,
            scrollBehavior = scrollBehavior
        )

        // PrimaryTabRow 顶部切换栏
        PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(index)
                        }
                    },
                    text = { Text(text = title) }
                )
            }
        }

        // HorizontalPager 滑动容器
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { page ->
            val listLocation = actions.getListLocation(page)
            val listState = key(page) {
                rememberLazyListState(
                    initialFirstVisibleItemIndex = listLocation.firstVisibleItemIndex,
                    initialFirstVisibleItemScrollOffset = listLocation.firstVisibleItemScrollOffset
                )
            }
            val gridState = key(page) {
                rememberLazyGridState(
                    initialFirstVisibleItemIndex = listLocation.firstVisibleItemIndex,
                    initialFirstVisibleItemScrollOffset = listLocation.firstVisibleItemScrollOffset
                )
            }

            DisposableEffect(page, listState, gridState, isGridScreen) {
                onDispose {
                    actions.onSaveScrollPosition(
                        page,
                        if (isGridScreen) gridState else listState
                    )
                }
            }

            val shouldLoadMore = remember(isGridScreen) {
                derivedStateOf {
                    val totalItems: Int
                    val lastVisibleIndex: Int
                    if (isGridScreen) {
                        val layoutInfo = gridState.layoutInfo
                        totalItems = layoutInfo.totalItemsCount
                        lastVisibleIndex =
                            (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1
                    } else {
                        val layoutInfo = listState.layoutInfo
                        totalItems = layoutInfo.totalItemsCount
                        lastVisibleIndex =
                            (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1
                    }
                    totalItems > 0 && lastVisibleIndex >= totalItems - 5
                }
            }

            // 监听触底状态变化并触发加载
            LaunchedEffect(shouldLoadMore) {
                snapshotFlow { shouldLoadMore.value }
                    .collect { isNearBottom ->
                        if (!isNearBottom) {
                            return@collect
                        }
                        when (page) {
                            0 -> actions.onLoadMoreCompleted()
                            1 -> actions.onLoadMoreDownloading()
                            2 -> actions.onLoadMoreFailed()
                        }
                    }
            }

            val currentSubList = when (page) {
                0 -> uiState.completedList
                1 -> uiState.downloadingList
                2 -> uiState.failedList
                else -> emptyList()
            }

            // M3E：下拉刷新使用形态变换加载指示器（Expressive 重载，取代默认圆形旋转指示器）
            val pullToRefreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = actions.onRefresh,
                modifier = Modifier.fillMaxSize(),
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            ) {
                if (currentSubList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("暂无记录")
                    }
                } else if (isGridScreen) {
                    LazyVerticalGridScrollbar(
                        state = gridState,
                        settings = ScrollbarSettings.Default.copy(
                            thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
                        )
                    ) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = gridCellMinSize),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            gridItemsIndexed(
                                items = currentSubList,
                                key = { _, item -> item.infoHash },
                                contentType = { _, _ -> "offline" },
                            ) { index, item ->
                                OfflineCellItem(
                                    offlineTask = item,
                                    itemOnClick = onItemClick,
                                    menuOnClick = { menuName -> menuOnClick(menuName, item) }
                                )
                            }
                        }
                    }
                } else {
                    LazyColumnScrollbar(
                        state = listState,
                        settings = ScrollbarSettings.Default.copy(
                            thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
                        )
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(
                                items = currentSubList,
                                key = { _, item -> item.infoHash },
                                contentType = { _, _ -> "offline" },
                            ) { index, item ->
                                OfflineCellItem(
                                    offlineTask = item,
                                    itemOnClick = onItemClick,
                                    menuOnClick = { menuName -> menuOnClick(menuName, item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun copyDownloadUrl(context: Context, text: String, count: Int, toastProvider: ToastProvider) {
    text.copy(context)
    val toast = if (count == -1) "下载链接复制成功" else "$count 个下载链接复制成功"
    toastProvider.showToast(toast)
}
