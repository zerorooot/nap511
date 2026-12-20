package github.zerorooot.nap511.ui.screen.file

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import coil.annotation.ExperimentalCoilApi
import github.zerorooot.nap511.ui.model.FileBannerState
import github.zerorooot.nap511.ui.model.FileContentActions
import github.zerorooot.nap511.ui.model.FileDisplayConfig
import github.zerorooot.nap511.ui.model.FileListDataState
import github.zerorooot.nap511.ui.model.FileListScrollState
import github.zerorooot.nap511.ui.model.FileScaffoldActions
import github.zerorooot.nap511.ui.model.FileScaffoldState
import github.zerorooot.nap511.ui.components.bar.AppTopBarMultiple
import github.zerorooot.nap511.ui.components.bar.AppTopBarNormal
import github.zerorooot.nap511.ui.components.bar.FileMultiSelectBottomBar
import github.zerorooot.nap511.ui.components.bar.MiniPlayerBar
import github.zerorooot.nap511.ui.components.item.FileListContent
import github.zerorooot.nap511.ui.components.item.FilePathBar
import github.zerorooot.nap511.ui.components.item.FileScreenFab
import github.zerorooot.nap511.ui.components.item.NotificationPermissionBanner
import github.zerorooot.nap511.ui.viewmodel.AudioViewModel

private enum class BottomBarMode { Multiple, MiniPlayer, None }
private enum class TopBarMode { Multiple, Root, Back }

@Composable
fun FileScaffold(
    state: FileScaffoldState,
    actions: FileScaffoldActions,
    audioViewModel: AudioViewModel,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit
) {
    val topBarMode = when {
        state.isLongClickState -> TopBarMode.Multiple
        state.isQueryState -> TopBarMode.Back
        state.currentCid == "0" -> TopBarMode.Root
        else -> TopBarMode.Back
    }
    val bottomBarMode = when {
        !state.isBottomBarShow -> BottomBarMode.None
        state.isLongClickState && !state.isLandscape -> BottomBarMode.Multiple
        state.hasCurrentMusic -> BottomBarMode.MiniPlayer
        else -> BottomBarMode.None
    }
    Scaffold(
        //直接设置
        // contentWindowInsets = WindowInsets(0, 0, 0, 0) ,
        // 会彻底清空 所有方向（上、下、左、右） 的系统安全边距（System Insets）
        //造成：1、底部导航栏/手势条重叠（Bottom Insets 丢失）；2、横屏及左右安全边距丢失（Horizontal Insets 丢失）；3、软键盘自动弹起避让失效（IME Insets 丢失）
        contentWindowInsets = if (state.isTopBarShow) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            // 仅在隐藏控制栏时排除 Top 边距，保留 Bottom（底部导航栏/手势）和 Horizontal（左右）
            ScaffoldDefaults.contentWindowInsets.only(
                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
            )
        },
        topBar = {
            AnimatedVisibility(
                visible = state.isTopBarShow,
                enter = fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
                label = "topBarVisibility"
            ) {
                val topBarMotion = MaterialTheme.motionScheme
                AnimatedContent(
                    targetState = topBarMode,
                    transitionSpec = { fadeIn(animationSpec = topBarMotion.fastEffectsSpec()) togetherWith fadeOut(animationSpec = topBarMotion.fastEffectsSpec()) },
                    label = "topBarMode"
                ) { m ->
                    when (m) {
                        TopBarMode.Multiple -> AppTopBarMultiple(
                            isLandscape = state.isLandscape,
                            isAllSelected = state.isAllSelected,
                            selectedCount = state.selectedCount,
                            onClick = actions.onAppBarClick
                        )

                        TopBarMode.Root -> AppTopBarNormal(
                            title = state.appBarTitle,
                            imageVector = Icons.Rounded.Menu,
                            onClick = actions.onAppBarClick
                        )

                        TopBarMode.Back -> AppTopBarNormal(
                            title = state.appBarTitle,
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            onClick = actions.onAppBarClick
                        )
                    }
                }
            }

        },
        modifier = modifier.nestedScroll(state.nestedScrollConnection),
        bottomBar = {
            AnimatedVisibility(
                visible = bottomBarMode != BottomBarMode.None,
                enter = slideInVertically(initialOffsetY = { it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = slideOutVertically(targetOffsetY = { it }, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
                label = "bottomBarVisibility"
            ) {
                val bottomBarMotion = MaterialTheme.motionScheme
                AnimatedContent(
                    targetState = bottomBarMode,
                    transitionSpec = { fadeIn(animationSpec = bottomBarMotion.fastEffectsSpec()) togetherWith fadeOut(animationSpec = bottomBarMotion.fastEffectsSpec()) },
                    label = "bottomBarMode"
                ) { mode ->
                    when (mode) {
                        BottomBarMode.Multiple -> FileMultiSelectBottomBar(
                            selectedCount = state.selectedCount,
                            onActionClick = { actions.onAppBarClick(it) }
                        )

                        BottomBarMode.MiniPlayer -> MiniPlayerBar(audioViewModel = audioViewModel) {
                            actions.onMusicDetailNav()
                        }

                        BottomBarMode.None -> {}
                    }
                }
            }
        },
        floatingActionButton = {
            FileScreenFab(
                isCutState = state.isCutState,
                visible = state.isBottomBarShow && !state.isLongClickState,
                onCancelCut = actions.onCancelCut,
                onCutPaste = actions.onCutPaste,
                onAddFolder = actions.onAddFolder
            )
        },
        floatingActionButtonPosition = state.fabPosition,
        content = content
    )
}

@OptIn(ExperimentalCoilApi::class)
@Composable
fun FileScreenContent(
    innerPadding: PaddingValues,
    dataState: FileListDataState,
    bannerState: FileBannerState,
    displayConfig: FileDisplayConfig,
    scrollState: FileListScrollState,
    actions: FileContentActions,
    modifier: Modifier = Modifier,
    isTopBarShow: Boolean = true
) {
    val showNotificationBanner =
        !bannerState.isNotificationEnabled && !bannerState.isNotificationBannerDismissed
    val showBatteryBanner =
        !showNotificationBanner && !bannerState.isIgnoringBatteryOptimizations && !bannerState.isBatteryBannerDismissed

    Column(
        modifier = modifier
            .padding(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding()
            )
            .consumeWindowInsets(innerPadding)
    ) {
        AnimatedVisibility(
            visible = showNotificationBanner || showBatteryBanner,
            enter = fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec())
        ) {
            if (showNotificationBanner) {
                NotificationPermissionBanner(
                    text = "未开启通知权限，可能无法及时收到离线下载提醒",
                    icon = Icons.Default.Notifications,
                    onOpenSettings = actions.bannerActions.onOpenNotificationSettings,
                    onDismiss = actions.bannerActions.onDismissNotificationBanner
                )
            } else if (showBatteryBanner) {
                NotificationPermissionBanner(
                    text = "未允许无限制后台运行，后台解压可能会暂停",
                    icon = Icons.Default.BatteryAlert,
                    onOpenSettings = actions.bannerActions.onOpenBatterySettings,
                    onDismiss = actions.bannerActions.onDismissBatteryBanner
                )
            }
        }

        AnimatedVisibility(
            visible = isTopBarShow,
            enter = fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec())
        ) {
            FilePathBar(
                pathList = dataState.pathList,
                actions = actions.pathActions
            )
        }

        FileListContent(
            dataState = dataState,
            displayConfig = displayConfig,
            scrollState = scrollState,
            itemActions = actions.itemActions
        )
    }
}
