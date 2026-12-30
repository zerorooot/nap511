package github.zerorooot.nap511.ui.screen.setting

import androidx.activity.compose.BackHandler
// import kotlinx.coroutines.delay // 防抖已停用，见 filterQuery 处说明
// import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.LocationBean
import github.zerorooot.nap511.ui.components.bar.TopAppBarActionButton
import github.zerorooot.nap511.ui.components.bar.TopAppBarSearch
import github.zerorooot.nap511.ui.components.item.accountSecurityPreferenceItems
import github.zerorooot.nap511.ui.components.item.downloadAria2PreferenceItems
import github.zerorooot.nap511.ui.components.item.expandedScreenPreferenceItems
import github.zerorooot.nap511.ui.components.item.fileCachePreferenceItems
import github.zerorooot.nap511.ui.components.item.maintenanceBackupPreferenceItems
import github.zerorooot.nap511.ui.components.item.mediaPlaybackPreferenceItems
import github.zerorooot.nap511.ui.components.item.uiExperiencePreferenceItems
import github.zerorooot.nap511.ui.model.SettingUiState
import my.nanihadesuka.compose.LazyColumnScrollbar
import my.nanihadesuka.compose.ScrollbarSettings

@Composable
fun SettingContent(
    uiState: SettingUiState,
    currentLocation: LocationBean,
    onSaveScrollPosition: (Int, Int) -> Unit,
    actions: SettingActions,
) {
    // ---- 搜索状态（纯 UI，本地保存）----
    var isSearchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 过滤查询：输入框直显 searchQuery，过滤消费 filterQuery。
    // 已取消防抖（中文 IME 组合期无需等待），filterQuery 实时跟随 trim 后的 searchQuery。
    // 以 trim 后的 searchQuery 初始化：旋转/进程恢复后无「先显示全量再过滤」的
    // 闪烁窗口，且恢复态首帧即为 trim 后过滤
    var filterQuery by remember { mutableStateOf(searchQuery.trim()) }
    // 进入过滤态前的滚动位置，过滤结束时恢复。
    // 用 rememberSavable Int（-1 哨兵）：跨旋转/进程恢复不丢失，
    // 搜索中旋转后清空也能真正恢复搜索前位置
    var preFilterIndex by rememberSaveable { mutableIntStateOf(-1) }
    var preFilterOffset by rememberSaveable { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    // 返回键：搜索展开时先收起搜索栏（与 HtmlWebViewScreen 页内搜索行为一致）
    BackHandler(enabled = isSearchOpen) {
        isSearchOpen = false
        searchQuery = ""
    }

    // 实时过滤：清空立即生效，非空时直接以 trim 后的 query 过滤。
    // 原 250ms 防抖（用于缓解中文 IME 组合期闪现空态）经评估无必要，
    // 已注释停用，避免中文输入组合期的额外过滤延迟
    LaunchedEffect(searchQuery) {
        filterQuery = if (searchQuery.isBlank()) {
            ""
        } else {
            // delay(250L.milliseconds) // 防抖停用：中文 IME 组合期无需防抖
            searchQuery.trim()
        }
    }

    val listState = rememberLazyListState(
        // 防御性守卫：无 saveable 存档的新组合首帧，搜索态下避免恢复到深位；
        // Nav3/旋转恢复路径下该实参会被 rememberLazyListState 内部存档覆盖，
        // 越界由框架 clamp + 过滤开始 scrollToItem(0) 兜底
        initialFirstVisibleItemIndex =
            if (searchQuery.isBlank()) currentLocation.firstVisibleItemIndex else 0,
        initialFirstVisibleItemScrollOffset =
            if (searchQuery.isBlank()) currentLocation.firstVisibleItemScrollOffset else 0
    )

    // 滚动控制：过滤开始 → 记住位置并回顶；过滤结束 → 恢复位置。
    // 首次组合时 filterQuery 为空（正常进入，-1 哨兵使分支无副作用），
    // 或位置本为 0 且记忆位置已随 saveable 恢复（搜索态恢复，跳过重复保存），
    // 两个分支均无副作用，不破坏既有「滚动位置记忆」
    LaunchedEffect(filterQuery) {
        if (filterQuery.isNotEmpty()) {
            if (preFilterIndex == -1) {
                preFilterIndex = listState.firstVisibleItemIndex
                preFilterOffset = listState.firstVisibleItemScrollOffset
            }
            listState.scrollToItem(0)
        } else if (preFilterIndex != -1) {
            listState.scrollToItem(preFilterIndex, preFilterOffset)
            preFilterIndex = -1
            preFilterOffset = 0
        }
    }

    DisposableEffect(listState) {
        onDispose {
            // 搜索栏打开期间（含 query 为空）一律不保存滚动位置：
            // 既避免以过滤后/零位覆盖正常位置的记录，也堵住
            // 清空后再离开的污染路径（防抖已停用，守卫保留）
            if (searchQuery.isBlank() && !isSearchOpen) {
                onSaveScrollPosition(
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset
                )
            }
        }
    }

    val fabArray = stringArrayResource(R.array.floatingActionButtonPosition)
    val themeArray = stringArrayResource(R.array.themeMode)
    val repeatModeArray = stringArrayResource(R.array.videoRepeatMode)

    Column {
        if (isSearchOpen) {
            TopAppBarSearch(
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onCloseSearch = {
                    isSearchOpen = false
                    searchQuery = ""
                },
                placeholderText = "搜索设置项...",
                focusRequester = focusRequester
            )
            // 展开后自动聚焦；requestFocus 未 attach 时返回 false、不抛异常，无需 runCatching 兜底。
            // 搜索态下旋转会重新聚焦并弹键盘，与日志页既有行为一致
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        } else {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets.only(WindowInsetsSides.Top),
                title = { Text(text = "高级设置") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                navigationIcon = {
                    TopAppBarActionButton(
                        imageVector = Icons.Rounded.Menu,
                        description = "navigationIcon",
                        onClick = {
                            actions.onDrawerClick()
                        }
                    )
                },
                actions = {
                    IconButton(onClick = { isSearchOpen = true }) {
                        Icon(Icons.Rounded.Search, contentDescription = "搜索")
                    }
                }
            )
        }

        LazyColumnScrollbar(
            state = listState,
            settings = ScrollbarSettings.Default.copy(
                thumbUnselectedColor = MaterialTheme.colorScheme.inversePrimary
            )
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 800.dp)
                    .align(Alignment.CenterHorizontally),
                state = listState
            ) {
                // ---- 搜索过滤聚合：任一分组命中即非空 ----
                val anyVisible = arrayOf(
                    accountSecurityPreferenceItems(uiState, actions, filterQuery),
                    downloadAria2PreferenceItems(uiState, actions, filterQuery),
                    mediaPlaybackPreferenceItems(
                        uiState = uiState,
                        actions = actions,
                        repeatModeArray = repeatModeArray,
                        query = filterQuery
                    ),
                    expandedScreenPreferenceItems(uiState, actions, filterQuery),
                    fileCachePreferenceItems(uiState, actions, filterQuery),
                    uiExperiencePreferenceItems(
                        uiState = uiState,
                        actions = actions,
                        fabArray = fabArray,
                        themeArray = themeArray,
                        query = filterQuery
                    ),
                    maintenanceBackupPreferenceItems(actions, filterQuery),
                ).any { it }

                // ---- 全部无命中时的空态提示----
                if (!anyVisible && filterQuery.isNotEmpty()) {
                    item {
                        Text(
                            text = "未找到相关设置",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp)
                        )
                    }
                }
            }
        }
    }
}