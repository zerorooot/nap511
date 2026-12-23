package github.zerorooot.nap511.ui.components.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.model.FileDisplayConfig
import github.zerorooot.nap511.ui.model.FileItemActions
import github.zerorooot.nap511.ui.model.FileListDataState
import github.zerorooot.nap511.ui.model.FileListScrollState
import github.zerorooot.nap511.data.model.uniqueId
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.LazyVerticalGridScrollbar
import my.nanihadesuka.compose.LazyVerticalStaggeredGridScrollbar
import my.nanihadesuka.compose.ScrollbarSettings

@Composable
fun FileEmptyContent(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Text("暂无文件")
    }
}

@Composable
fun FileStaggeredGridList(
    dataState: FileListDataState,
    displayConfig: FileDisplayConfig,
    staggeredGridState: LazyStaggeredGridState,
    itemActions: FileItemActions,
    modifier: Modifier = Modifier
) {
    LazyVerticalStaggeredGridScrollbar(
        state = staggeredGridState,
        settings = ScrollbarSettings.Default.copy(
            thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
        ),
        modifier = modifier
    ) {
        LazyVerticalStaggeredGrid(
            state = staggeredGridState,
            columns = StaggeredGridCells.Adaptive(minSize = displayConfig.gridCellMinSize),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 8.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            staggeredItems(
                items = dataState.fileItemList,
                key = { it.fileBean.uniqueId },
                contentType = { "image" },
            ) { item ->
                val imageBean = dataState.imageCache?.get(item.fileBean.pickCode)
                ImageCellItem(
                    uiModel = item,
                    imageBean = imageBean,
                    isImageHdPreview = displayConfig.isImageHdPreview,
                    modifier = Modifier, // 瀑布流快速滑动时不施加 animateItem 动画，防止布局重新计算时元素跳动
                    itemActions = itemActions,
                )
            }
        }
    }
}

@Composable
fun FileGridList(
    dataState: FileListDataState,
    displayConfig: FileDisplayConfig,
    gridState: LazyGridState,
    itemActions: FileItemActions,
    modifier: Modifier = Modifier
) {
    LazyVerticalGridScrollbar(
        state = gridState,
        settings = ScrollbarSettings.Default.copy(
            thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
        ),
        modifier = modifier
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = displayConfig.gridCellMinSize),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            gridItems(
                items = dataState.fileItemList,
                key = { it.fileBean.uniqueId },
                contentType = { "file" },
            ) { item ->
                FileCellItem(
                    uiModel = item,
                    modifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = null
                    ),
                    itemActions = itemActions,
                    localThumbPath = dataState.localThumbPaths[item.fileBean.fileId],
                )
            }
        }
    }
}

@Composable
fun FileColumnList(
    dataState: FileListDataState,
    listState: LazyListState,
    itemActions: FileItemActions,
    modifier: Modifier = Modifier
) {
    LazyColumnScrollbar(
        state = listState,
        settings = ScrollbarSettings.Default.copy(
            thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
        ),
        modifier = modifier
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(
                items = dataState.fileItemList,
                key = { it.fileBean.uniqueId },
                contentType = { "file" },
            ) { item ->
                FileCellItem(
                    uiModel = item,
                    modifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = null
                    ),
                    itemActions = itemActions,
                    localThumbPath = dataState.localThumbPaths[item.fileBean.fileId],
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileListContent(
    dataState: FileListDataState,
    displayConfig: FileDisplayConfig,
    scrollState: FileListScrollState,
    itemActions: FileItemActions,
    modifier: Modifier = Modifier
) {
    // 关键对齐：结构性解耦分流。
    // 骨架屏态直接独立挂载，完全不包裹 PullToRefreshBox，杜绝手势竞争与下拉转圈
    if (dataState.isLoadingFolder) {
        FileSkeletonContent(
            displayConfig = displayConfig,
            modifier = modifier
        )
    } else {
        // M3E：下拉刷新使用形态变换加载指示器（Expressive 重载，取代默认圆形旋转指示器）
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = dataState.refreshing,
            onRefresh = itemActions.onRefresh,
            modifier = modifier,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = dataState.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        ) {
            if (dataState.fileItemList.isEmpty()) {
                FileEmptyContent()
            } else {
                // 当从普通目录切换至搜索/过滤（或退出恢复）时，强制重新初始化 LazyColumnScrollbar，
                // 确保其内部的 LazyListStateController 紧密绑定当前活跃的 LazyListState 实例。
                key(dataState.paginationKey, displayConfig.isPreviewActive) {
                    if (displayConfig.isPreviewActive) {
                        FileStaggeredGridList(
                            dataState = dataState,
                            displayConfig = displayConfig,
                            staggeredGridState = scrollState.staggeredGridState,
                            itemActions = itemActions
                        )
                    } else if (displayConfig.isExpandedScreen) {
                        FileGridList(
                            dataState = dataState,
                            displayConfig = displayConfig,
                            gridState = scrollState.gridState,
                            itemActions = itemActions
                        )
                    } else {
                        FileColumnList(
                            dataState = dataState,
                            listState = scrollState.listState,
                            itemActions = itemActions
                        )
                    }
                }
            }
        }
    }
}
