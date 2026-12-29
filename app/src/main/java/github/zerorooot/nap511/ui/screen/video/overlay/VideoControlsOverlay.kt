package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.spatial.RelativeLayoutBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayState
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSnapshot
import github.zerorooot.nap511.ui.screen.video.foundation.repeatModeAbbrev
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.screen.video.foundation.formatSpeed


/**
 * 控制层：顶栏 + 中央状态图标 + 功能按钮排。
 *
 * 本文件只负责**排布**（谁在哪、横竖屏怎么分），具体组件各自成文件：
 * - [VideoControlButton]：通用圆钮
 * - [BatteryTimePill]：时间电量胶囊
 * - [VideoAction]：动作定义与回调契约
 *
 * 竖屏顶栏仅保留返回+标题（防窄屏截断），其余按钮全部下移到底部（效仿 Mpv-infinity）。
 * 空白区域不消费触摸（仅按钮子项可点），手势层在其下 sibling 生效。
 *
 * @param hideCenterIcon 强制隐藏中央状态图标：seek 反馈胶囊也占屏幕正中，
 *   暂停态下拖动 seek 两者会直接叠在一起（反馈消失后播放按钮又冒出来，一闪）。
 *   由宿主按 seek 反馈可见性传入。
 * @param onAnchorTopChanged ActionRow 顶边（根坐标 px）上报钩子，供宿主把 Snackbar
 *   锚定在按钮排上方（Compose 等价于 View 系统 Snackbar.anchorView）。控制层卸载时
 *   不会回调 null，由宿主按控制层可见性自行判活。
 */
@Composable
fun VideoControlsOverlay(
    controller: GSYPlayerController,
    snap: GSYPlayerSnapshot,
    state: VideoUiState,
    episodeCount: Int,
    repeatMode: String,
    speed: Float,
    aspectName: String,
    hideLoading: Boolean,
    hideCenterIcon: Boolean = false,
    callbacks: VideoControlCallbacks,
    modifier: Modifier = Modifier,
    onAnchorTopChanged: ((Float) -> Unit)? = null,
) {
    val isLandscape =
        LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val title = state.videoInfo?.fileName.orEmpty()
    val starEnabled = !state.isLoadingEpisode && state.fileBeanIndex in 0 until episodeCount
    val externalEnabled = !state.isLoadingEpisode

    Box(modifier) {
        TopBar(
            title = title,
            isLandscape = isLandscape,
            starEnabled = starEnabled,
            externalEnabled = externalEnabled,
            isStarred = state.isCurrentVideoStar,
            callbacks = callbacks,
        )

        // 中央状态图标：暂停/完成/缓冲可见且可点=toggle；播放中隐藏留白
        // seek 反馈胶囊与它同占正中，反馈在场时让位（见 hideCenterIcon KDoc）
        if (!hideCenterIcon) {
            CenterStateIcon(snap.state, hideLoading, controller::togglePlayPause)
        }

        // 功能按钮排：横屏两端对齐；竖屏全部按钮横滚一排，
        // 置于进度条行上方（bottom 64dp 让位给同层的底栏）
        ActionRow(
            isLandscape = isLandscape,
            starEnabled = starEnabled,
            externalEnabled = externalEnabled,
            isStarred = state.isCurrentVideoStar,
            speed = speed,
            repeatMode = repeatMode,
            aspectName = aspectName,
            callbacks = callbacks,
            onAnchorTopChanged = onAnchorTopChanged,
        )
    }
}

/** 顶栏：返回 + 标题胶囊 + 时间电量胶囊；横屏追加右上按钮组 */
@Composable
private fun BoxScope.TopBar(
    title: String,
    isLandscape: Boolean,
    starEnabled: Boolean,
    externalEnabled: Boolean,
    isStarred: Boolean,
    callbacks: VideoControlCallbacks,
) {
    Row(
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoControlButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = callbacks.onBack)
        Spacer(Modifier.width(8.dp))
        // 横屏标题定宽胶囊；竖屏标题随剩余宽度收缩（防截断）
        Box(
            if (isLandscape) Modifier.widthIn(max = 360.dp)
            else Modifier.weight(1f),
        ) {
            TitleCapsule(title)
        }
        if (isLandscape) {
            Spacer(Modifier.weight(1f))
            BatteryTimePill()
            Spacer(Modifier.width(8.dp))
            // 间距由本层容器负责：UtilityButtons 自身不带 Spacer
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UtilityButtons(
                    starEnabled = starEnabled,
                    externalEnabled = externalEnabled,
                    isStarred = isStarred,
                    callbacks = callbacks,
                )
            }
        } else {
            BatteryTimePill(Modifier.padding(start = 8.dp))
            Spacer(Modifier.width(8.dp))
            VideoControlButton(Icons.Rounded.Lock, "锁定", onClick = callbacks.onLock)
        }
    }
}

/** 标题胶囊：labelLarge 与旁边圆形控件同属「控制层标签」层级 */
@Composable
private fun TitleCapsule(title: String) {
    Box(
        Modifier
            .widthIn(max = 360.dp)
            .clip(CircleShape)
            .background(videoOverlayColors.controlContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            title,
            color = videoOverlayColors.content,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 实用按钮组（加星/删除/外部播放/字幕/选集）：横屏在顶栏，竖屏移到底部排。
 *  注意：不含按钮间 Spacer——间距由调用方 Row 的 Arrangement.spacedBy 统一负责 */
@Composable
private fun UtilityButtons(
    starEnabled: Boolean,
    externalEnabled: Boolean,
    isStarred: Boolean,
    callbacks: VideoControlCallbacks,
) {
    VideoControlButton(
        if (isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
        "加星", enabled = starEnabled, onClick = callbacks.onStar,
    )
    VideoControlButton(Icons.Rounded.Delete, "删除", enabled = starEnabled, onClick = callbacks.onDiscard)
    VideoControlButton(
        Icons.AutoMirrored.Rounded.OpenInNew,
        "外部播放", enabled = externalEnabled, onClick = callbacks.onExternal,
    )
    VideoControlButton(Icons.Rounded.Subtitles, "字幕", onClick = callbacks.onSubtitle)
    VideoControlButton(Icons.AutoMirrored.Rounded.ViewList, "选集", onClick = callbacks.onMore)
    VideoControlButton(Icons.Rounded.Lock, "锁定", onClick = callbacks.onLock)
}

/** 中央状态图标：按播放状态显示可点按钮或缓冲指示 */
@Composable
private fun BoxScope.CenterStateIcon(
    state: GSYPlayState,
    hideLoading: Boolean,
    onToggle: () -> Unit,
) {
    Box(Modifier.align(Alignment.Center)) {
        when (state) {
            GSYPlayState.Paused, GSYPlayState.Error ->
                VideoControlButton(Icons.Rounded.PlayArrow, "播放", onClick = onToggle)

            GSYPlayState.Completed ->
                VideoControlButton(Icons.Rounded.Replay, "重播", onClick = onToggle)

            GSYPlayState.Preparing, GSYPlayState.Buffering ->
                if (!hideLoading) {
                    CircularProgressIndicator(
                        color = videoOverlayColors.content,
                        modifier = Modifier.size(42.dp)
                    )
                }

            else -> Unit
        }
    }
}

/**
 * 功能按钮排：横屏两端对齐（[VideoAction.BOTTOM_LEFT] / [VideoAction.BOTTOM_RIGHT]）；
 * 竖屏全部按钮横滚一排，实用组追加在后。
 */
@Composable
private fun BoxScope.ActionRow(
    isLandscape: Boolean,
    starEnabled: Boolean,
    externalEnabled: Boolean,
    isStarred: Boolean,
    speed: Float,
    repeatMode: String,
    aspectName: String,
    callbacks: VideoControlCallbacks,
    onAnchorTopChanged: ((Float) -> Unit)?,
) {
    // 这里要同时满足「实例恒定」和「内容最新」，故拆成两步：
    // - rememberUpdatedState：调用方可能每次重组都传入新的内联 lambda，
    //   显式 holder 让回调触发时读到最新实例，避免无键 remember 捕获到过期的首组合 lambda；
    // - 无键 remember：rectChangedCallback 实例恒定，重组时 Modifier 不被判为变化而重建，
    //   onLayoutRectChanged 的节流状态（100ms 计时）得以跨重组保留。
    val currentAnchorTopChanged = rememberUpdatedState(onAnchorTopChanged)
    val rectChangedCallback: (RelativeLayoutBounds) -> Unit = remember {
        { bounds -> currentAnchorTopChanged.value?.invoke(bounds.boundsInRoot.top.toFloat()) }
    }
    val bottomModifier = Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .padding(start = 12.dp, end = 12.dp, bottom = 64.dp)
        // 节流+去抖（debounce=0 时框架以 throttle 值代用）限制高频布局期间的 State 写入
        .onLayoutRectChanged(throttleMillis = 100L, debounceMillis = 0L, callback = rectChangedCallback)

    if (isLandscape) {
        Row(bottomModifier, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoAction.BOTTOM_LEFT.forEach { action ->
                    ActionButton(action, speed, repeatMode, aspectName, callbacks)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoAction.BOTTOM_RIGHT.forEach { action ->
                    ActionButton(action, speed, repeatMode, aspectName, callbacks)
                }
            }
        }
    } else {
        Row(
            bottomModifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 高频动作在前（[VideoAction.PORTRAIT_ORDER]），实用组在后
            VideoAction.PORTRAIT_ORDER.forEach { action ->
                ActionButton(action, speed, repeatMode, aspectName, callbacks)
            }
            UtilityButtons(
                starEnabled = starEnabled,
                externalEnabled = externalEnabled,
                isStarred = isStarred,
                callbacks = callbacks,
            )
        }
    }
}

/** 单个动作按钮：徽标取当前值（倍速/循环/比例），无值则不显徽标 */
@Composable
private fun ActionButton(
    action: VideoAction,
    speed: Float,
    repeatMode: String,
    aspectName: String,
    callbacks: VideoControlCallbacks,
) {
    VideoControlButton(
        action.icon, action.label,
        badge = when (action) {
            VideoAction.SPEED -> if (speed != 1f) formatSpeed(speed) else null
            VideoAction.REPEAT -> repeatModeAbbrev(repeatMode)
            VideoAction.ASPECT -> aspectName
            else -> null
        },
        onClick = { callbacks.onAction(action) },
    )
}