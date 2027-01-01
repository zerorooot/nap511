package github.zerorooot.nap511.ui.screen.file

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.zerorooot.nap511.data.model.RecycleBean
import github.zerorooot.nap511.ui.components.common.AppBarAction
import github.zerorooot.nap511.ui.components.bar.AppTopBarRecycle
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.components.common.MiddleEllipsisText
import github.zerorooot.nap511.ui.components.bar.TopBarAction
import github.zerorooot.nap511.ui.dialog.RecyclePasswordDialog
import github.zerorooot.nap511.ui.components.item.RecycleCellItem
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.ui.viewmodel.RecycleViewModel
import kotlinx.coroutines.launch
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.LazyVerticalGridScrollbar
import my.nanihadesuka.compose.ScrollbarSettings
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed

/**
 * 回收站页面的纯 UI 状态封装
 */
data class RecycleUiState(
    val recycleFileList: List<RecycleBean> = emptyList(),
    val isRefreshing: Boolean = false,
    val isOpenRecyclePasswordDialog: Boolean = false
)

/**
 * 有状态组件：连接 RecycleViewModel 与无状态 UI Component
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecycleScreen(
    recycleViewModel: RecycleViewModel,
    isGridScreen: Boolean,
    gridCellMinSize: Dp,
    onClick: () -> Unit
) {
    LaunchedEffect(Unit) {
        recycleViewModel.getRecycleFileList()
    }

    var deleteIndex by remember {
        mutableIntStateOf(-1)
    }

    val uiState by recycleViewModel.uiState.collectAsStateWithLifecycle()

    RecycleContent(
        uiState = uiState,
        gridCellMinSize = gridCellMinSize,
        isGridScreen = isGridScreen,
        onRefresh = { recycleViewModel.refresh() },
        onRevert = { index -> recycleViewModel.revert(index) },
        onDelete = { index ->
            deleteIndex = index
            recycleViewModel.delete(index)
        },
        onDeleteAll = { recycleViewModel.deleteAll() },
        onPasswordEntered = { password ->
            if (!password.isNullOrEmpty()) {
                recycleViewModel.savePassword(password)

                if (deleteIndex == -1) {
                    // 密码直接透传给 deleteAll：避免 ViewModel 内部「saveData 写后即 getDataSuspend 读」
                    // 的协程竞态（写入未提交时读到空串，导致弹窗重开、清空无响应的假失败）
                    recycleViewModel.deleteAll(password)
                } else {
                    // take(6) 取代 subSequence(0, 6)：不足 6 位时不抛 StringIndexOutOfBoundsException
                    recycleViewModel.delete(
                        deleteIndex,
                        password.take(6),
                        true
                    )
                    deleteIndex = -1
                }
            }
            recycleViewModel.closeDialog()
        },
        onClick = onClick
    )
}

/**
 * 无状态（Stateless）UI 组件：不依赖任何 ViewModel
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RecycleContent(
    uiState: RecycleUiState,
    gridCellMinSize: Dp,
    isGridScreen: Boolean,
    onRefresh: () -> Unit,
    onRevert: (index: Int) -> Unit,
    onDelete: (index: Int) -> Unit,
    onDeleteAll: () -> Unit,
    onPasswordEntered: (String?) -> Unit,
    onClick: () -> Unit
) {
    val menuOnClick = { action: MenuItemAction, index: Int ->
        when (action) {
            MenuItemAction.RESTORE_FILE -> onRevert(index)
            MenuItemAction.DELETE_FILE -> onDelete(index)
            else -> {}
        }
    }

    val appBarOnClick = { action: AppBarAction ->
        when (action) {
            TopBarAction.CLEAR_ALL_RECYCLE -> onDeleteAll()
            TopBarAction.DRAWER_MENU -> onClick()
            else -> {}
        }
    }

    RecyclePasswordDialog(
        isOpen = uiState.isOpenRecyclePasswordDialog,
        enter = onPasswordEntered
    )

    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Column(modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)) {
        AppTopBarRecycle(ConfigKeyUtil.RECYCLE_BIN+" ${uiState.recycleFileList.size} 个文件", appBarOnClick, scrollBehavior = scrollBehavior)
        // M3E：下拉刷新使用形态变换加载指示器（Expressive 重载，取代默认圆形旋转指示器）
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = uiState.isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        ) {
            if (uiState.recycleFileList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    Text("暂无文件")
                }
            } else if (isGridScreen) {
                val gridState = rememberLazyGridState()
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
                            items = uiState.recycleFileList,
                            key = { _, item -> item.id.ifEmpty { item.fileName } },
                            contentType = { _, _ -> "recycle" },
                        ) { index, item ->
                            RecycleCellItem(
                                recycleBean = item,
                                modifier = Modifier.animateItem(),
                                index = index,
                                menuOnClick = menuOnClick
                            )
                        }
                    }
                }
            } else {
                val listState = rememberLazyListState()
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
                            items = uiState.recycleFileList,
                            key = { _, item -> item.id.ifEmpty { item.fileName } },
                            contentType = { _, _ -> "recycle" },
                        ) { index, item ->
                            RecycleCellItem(
                                recycleBean = item,
                                modifier = Modifier.animateItem(),
                                index = index,
                                menuOnClick = menuOnClick
                            )
                        }
                    }
                }
            }
        }
    }
}
