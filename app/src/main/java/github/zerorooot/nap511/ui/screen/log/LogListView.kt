package github.zerorooot.nap511.ui.screen.log

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.util.LogSearchMatch
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.ScrollbarSettings

// ============================================================================
// 日志列表视图 (LogListView) 与悬浮回到底部按钮 (ScrollToBottomFab)
// ============================================================================

/**
 * 封装日志列表、滚动条、空状态与回到底部 FAB 的统一视图
 */
@Composable
internal fun LogListView(
    filteredLogs: List<LogEntry>,
    selectedLevelFilter: LogLevel?,
    onClearFilter: () -> Unit,
    lazyListState: LazyListState,
    searchQuery: String,
    searchMatches: List<LogSearchMatch>,
    currentMatchIndex: Int,
    selectedLogId: String?,
    isAutoScrollEnabled: Boolean,
    isSearchOpen: Boolean,
    onAutoScrollChange: (Boolean) -> Unit,
    onRowClick: (LogEntry) -> Unit,
    onLongClick: (LogEntry) -> Unit,
    onScrollToBottom: () -> Unit
) {
    if (filteredLogs.isEmpty()) {
        LogEmptyState(
            hasFilter = selectedLevelFilter != null,
            onClearFilter = onClearFilter
        )
    } else {
        LazyColumnScrollbar(
            state = lazyListState,
            settings = ScrollbarSettings.Default.copy(
                thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
            )
        ) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 6.dp,
                    bottom = 72.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = filteredLogs,
                    key = { _, item -> item.uuid },
                    contentType = { _, _ -> "log" },
                ) { index, item ->
                    LogItemRow(
                        logEntry = item,
                        logIndex = index,
                        searchQuery = searchQuery,
                        searchMatches = searchMatches,
                        currentMatchIndex = currentMatchIndex,
                        isSelectedInDualPane = (item.uuid == selectedLogId),
                        onRowClick = onRowClick,
                        onLongClick = onLongClick
                    )
                }
            }
        }
    }

    // 检测当前视口是否已位于列表底部。
    // 改用 layoutInfo.totalItemsCount 判底，派生块不再依赖 filteredLogs 参数，
    // 日志流式追加时不必以 size 为 key 重建 DerivedState（totalItemsCount 与列表项数恒等）
    val isAtBottom by remember(lazyListState) {
        derivedStateOf {
            val layoutInfo = lazyListState.layoutInfo
            val lastVisibleItem = layoutInfo.visibleItemsInfo.lastOrNull()
            lastVisibleItem != null && lastVisibleItem.index == layoutInfo.totalItemsCount - 1
        }
    }

    // 用户滚动时动态同步自动滚动状态：离底设为 false，回底恢复为 true
    LaunchedEffect(isAtBottom, lazyListState.isScrollInProgress) {
        if (lazyListState.isScrollInProgress) {
            onAutoScrollChange(isAtBottom)
        }
    }

    // 列表尺寸更新且处于自动追随状态时滚动至末尾（非搜索模式下）
    LaunchedEffect(filteredLogs.size, isAutoScrollEnabled) {
        if (isAutoScrollEnabled && filteredLogs.isNotEmpty() && !isSearchOpen) {
            lazyListState.scrollToItem(filteredLogs.lastIndex)
        }
    }

    // 悬浮“回到底部”小按钮
    AnimatedVisibility(
        visible = !isAtBottom && filteredLogs.isNotEmpty(),
        enter = fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            initialOffsetY = { it / 2 }),
        exit = fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            targetOffsetY = { it / 2 }),
        modifier = Modifier
            .fillMaxSize()
            .padding(end = 16.dp, bottom = 16.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
            ScrollToBottomFab(onClick = onScrollToBottom)
        }
    }
}


/**
 * 悬浮“回到底部”小按钮
 */
@Composable
private fun ScrollToBottomFab(onClick: () -> Unit) {
    SmallFloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "回到底部",
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "回到底部",
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
