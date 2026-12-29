package github.zerorooot.nap511.ui.screen.log

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.ui.components.bar.AppTopBarLogScreen
import github.zerorooot.nap511.ui.components.bar.TopAppBarSearch
import github.zerorooot.nap511.ui.components.bar.TopBarAction
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.viewmodel.LogViewModel
import github.zerorooot.nap511.util.ConfigKeyUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ============================================================================
// 九、无状态 UI 组件 (LogScreenContent) 与页面主入口 (LogScreen)
// ============================================================================

/**
 * 纯无状态日志中心内容组件 (LogScreenContent)
 *
 * 100% 剥离 ViewModel 与本地文件 I/O 依赖，支持 Android Studio @Preview 与纯 UI 自动化测试。
 *
 * @param uiState 当前日志展示与过滤状态
 * @param actions 界面交互与事件回调集合
 * @param isDualPane 是否处于大屏双栏展示模式
 * @param lazyListState 日志列表滚动状态，默认自动记忆
 * @param modifier 外部修饰符
 */
@Composable
fun LogScreenContent(
    uiState: LogUiState,
    actions: LogScreenActions,
    modifier: Modifier = Modifier,
    isDualPane: Boolean = false,
    lazyListState: LazyListState = rememberLazyListState(),
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(uiState.isSearchOpen) {
        if (uiState.isSearchOpen) {
            focusRequester.requestFocus()
        }
    }

    LaunchedEffect(uiState.currentMatchIndex, uiState.searchMatches) {
        if (uiState.searchMatches.isNotEmpty() && uiState.currentMatchIndex in uiState.searchMatches.indices) {
            val targetMatch = uiState.searchMatches[uiState.currentMatchIndex]
            lazyListState.animateScrollToItem(targetMatch.itemIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (uiState.isSearchOpen) {
            TopAppBarSearch(
                searchQuery = uiState.searchQuery,
                onSearchQueryChange = actions.onSearchQueryChange,
                onCloseSearch = { actions.onSearchToggle(false) },
                matchCount = uiState.searchMatches.size,
                currentMatchIndex = uiState.currentMatchIndex,
                onPrevMatch = actions.onPrevMatch,
                onNextMatch = actions.onNextMatch,
                placeholderText = "搜索日志...",
                focusRequester = focusRequester
            )
        } else {
            AppTopBarLogScreen(
                title = ConfigKeyUtil.LOG_SCREEN,
                onClick = { name ->
                    when (name) {
                        TopBarAction.SEARCH -> actions.onSearchToggle(true)
                        MenuItemAction.SCROLL_TOP -> actions.onScrollToTop()
                        MenuItemAction.SCROLL_BOTTOM -> actions.onScrollToBottom()
                        MenuItemAction.CLEAR_LOG -> actions.onClearLog()
                        MenuItemAction.EXPORT_LOG -> actions.onExportLog()
                        MenuItemAction.REFRESH_LOG -> actions.onRefreshLog()
                        TopBarAction.DRAWER_MENU -> actions.onDrawerClick()
                        else -> {}
                    }
                }
            )
        }

        if (uiState.logs.isNotEmpty()) {
            LogFilterChipBar(
                totalCount = uiState.logs.size,
                levelCounts = uiState.levelCounts,
                selectedLevel = uiState.selectedLevelFilter,
                onSelectLevel = actions.onSelectLevel
            )
        }

        // 统一的高内聚列表内容闭包，避免在双栏/单栏分支中重复编写
        val listContent: @Composable (Modifier) -> Unit = { listModifier ->
            Box(modifier = listModifier) {
                LogListView(
                    filteredLogs = uiState.filteredLogs,
                    selectedLevelFilter = uiState.selectedLevelFilter,
                    onClearFilter = actions.onClearFilter,
                    lazyListState = lazyListState,
                    searchQuery = uiState.searchQuery,
                    searchMatches = uiState.searchMatches,
                    currentMatchIndex = uiState.currentMatchIndex,
                    selectedLogId = uiState.selectedLogForDetail?.uuid,
                    isAutoScrollEnabled = uiState.isAutoScrollEnabled,
                    isSearchOpen = uiState.isSearchOpen,
                    onAutoScrollChange = actions.onAutoScrollChange,
                    onRowClick = actions.onSelectLog,
                    onLongClick = actions.onCopyLog,
                    onScrollToBottom = actions.onScrollToBottom
                )
            }
        }

        if (isDualPane) {
            // ==================== 大屏双栏模式 (List-Detail) ====================
            Row(modifier = Modifier.fillMaxSize()) {
                // 左侧栏：日志列表
                listContent(
                    Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                )

                VerticalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    thickness = 1.dp
                )

                // 右侧栏：常驻详情面板
                LogDetailPane(
                    selectedLog = uiState.selectedLogForDetail,
                    modifier = Modifier
                        .weight(1.3f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface)
                )
            }
        } else {
            // ==================== 手机竖屏单栏模式 ====================
            listContent(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            uiState.selectedLogForDetail?.let { detail ->
                LogDetailDialog(
                    selectedLog = detail,
                    onDismiss = actions.onDismissDetail
                )
            }
        }
    }
}

/**
 * 日志查看页面主入口 (Stateful Container)
 *
 * 绑定 [LogViewModel]，负责日志文件监听轮询、后台解析、导出等生命周期与业务状态调度。
 *
 * @param isDualPane 是否处于大屏双栏展示模式
 * @param viewModel 日志业务 ViewModel，默认自动从 Compose 上下文获取
 * @param onClick 抽屉菜单开启等外部点击回调
 */
@Composable
fun LogScreen(
    isDualPane: Boolean = false,
    viewModel: LogViewModel,
    onClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboard.current
    val toastProvider = LocalToastProvider.current
    // 不参与 Nav3 的保存/恢复：每次进入日志页都从干净滚动位置起步，避免还原上次离开时的位置
    val lazyListState = remember { LazyListState() }
    val coroutine = rememberCoroutineScope()

    // 每次进入日志页：重置搜索态与自动跟随，并等待首次数据就位后一次性吸底
    LaunchedEffect(Unit) {
        viewModel.toggleSearch(false)
        viewModel.setAutoScrollEnabled(true)
        snapshotFlow { uiState.filteredLogs.lastIndex }
            .first { it >= 0 }
            .let { lazyListState.scrollToItem(it) }
    }

    // actions 被 remember 缓存，直接捕获 uiState 会拿到过期快照（stale capture）；
    // 经 rememberUpdatedState 中转，回调内始终读到最新列表
    val currentUiState by rememberUpdatedState(uiState)

    val actions = remember(viewModel, onClick, toastProvider) {
        LogScreenActions(
            onSelectLevel = { viewModel.selectLevel(it) },
            onSelectLog = { viewModel.selectLogForDetail(it) },
            onCopyLog = { copyLogToClipboard(coroutine, clipboardManager, it, toastProvider) },
            onClearFilter = { viewModel.selectLevel(null) },
            onSearchToggle = { viewModel.toggleSearch(it) },
            onSearchQueryChange = { viewModel.setSearchQuery(it) },
            onPrevMatch = { viewModel.prevMatch() },
            onNextMatch = { viewModel.nextMatch() },
            onNavigateMatch = { viewModel.navigateMatch(it) },
            onAutoScrollChange = { viewModel.setAutoScrollEnabled(it) },
            onScrollToTop = {
                coroutine.launch {
                    if (currentUiState.filteredLogs.isNotEmpty()) lazyListState.animateScrollToItem(
                        0
                    )
                }
            },
            onScrollToBottom = {
                viewModel.setAutoScrollEnabled(true)
                coroutine.launch {
                    val logs = currentUiState.filteredLogs
                    if (logs.isNotEmpty()) {
                        lazyListState.animateScrollToItem(logs.lastIndex)
                    }
                }
            },
            onExportLog = { viewModel.exportLog() },
            onClearLog = { viewModel.clearLog() },
            onRefreshLog = {
                viewModel.refreshLogs()
                viewModel.setAutoScrollEnabled(true)
                coroutine.launch {
                    val logs = currentUiState.filteredLogs
                    if (logs.isNotEmpty()) {
                        lazyListState.animateScrollToItem(logs.lastIndex)
                    }
                }
            },
            onDismissDetail = { viewModel.selectLogForDetail(null) },
            onDrawerClick = onClick
        )
    }

    LogScreenContent(
        uiState = uiState,
        actions = actions,
        isDualPane = isDualPane,
        lazyListState = lazyListState
    )
}
