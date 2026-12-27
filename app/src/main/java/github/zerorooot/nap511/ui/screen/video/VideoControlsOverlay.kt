package github.zerorooot.nap511.ui.screen.video

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayState
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSnapshot
import github.zerorooot.nap511.ui.activity.helper.repeatModeAbbrev
import github.zerorooot.nap511.ui.model.VideoUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/** 时间格式化（H:mm:ss / mm:ss），底栏、预览浮层与字幕时长共用 */
internal fun formatTimeMs(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

/** 按钮动作枚举：可用动作唯一事实源（置灰/未实现项已按需求删除） */
enum class VideoAction(val icon: ImageVector, val label: String) {
    ROTATE_SCREEN(Icons.Rounded.ScreenRotation, "旋转屏幕"),
    SPEED(Icons.Rounded.Speed, "倍速"),
    REPEAT(Icons.Rounded.Repeat, "循环模式"),
    ASPECT(Icons.Rounded.AspectRatio, "画面比例"),
    PIP(Icons.Rounded.PictureInPictureAlt, "画中画");

    companion object {
        val BOTTOM_LEFT = listOf(ROTATE_SCREEN, SPEED, REPEAT)
        val BOTTOM_RIGHT = listOf(ASPECT, PIP)
    }
}

/** 控制层回调集合（VideoScreen 装配，Overlay 内 when 直分发） */
class VideoControlCallbacks(
    val onBack: () -> Unit,
    val onStar: () -> Unit,
    val onDiscard: () -> Unit,
    val onExternal: () -> Unit,
    val onSubtitle: () -> Unit,
    val onMore: () -> Unit,
    val onLock: () -> Unit,
    val onAction: (VideoAction) -> Unit,
)

/** 倍速格式化：整数去 .0（1x/2x），小数原样（1.25x/0.75x），图标旁徽标与 Sheet 共用 */
internal fun formatSpeed(v: Float): String =
    if (v % 1f == 0f) "${v.toInt()}x" else "${v}x"

@Composable
fun ControlButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 45.dp,
    badge: String? = null,
) {
    // 固定尺寸 Box + clip：IconButton 默认最小触控 48dp 会溢出槽位
    // 造成相邻圆交叉，clip 后溢出内容被裁掉，圆面恒等于 size
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) VideoUiColors.WHITE_40 else VideoUiColors.WHITE_20),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.matchParentSize(),
        ) {
            val tint = if (enabled) Color.White else VideoUiColors.WHITE_40
            if (badge == null) {
                Icon(icon, contentDescription = label, tint = tint)
            } else {
                // 图标下方徽标小字（倍速等当前值，参考 Mpv-infinity 图标旁显值）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    // lineHeight 显式钉死：不依赖主题默认文本样式的行高，避免图标与小字被撑开
                    Text(badge, color = tint, fontSize = 9.sp, lineHeight = 10.sp)
                }
            }
        }
    }
}

/** 时间/电量胶囊文本：统一一档字号字重，两段信息读作一个整体标签而非零碎小字 */
private val PillTextSize = 12.sp
private val PillTextWeight = FontWeight.Medium

/**
 * 时间+电量胶囊（顶栏右侧）：与标题胶囊/圆形按钮同一套磨砂白语言（WHITE_40 底），
 * 作为「状态标签」与旁边「操作按钮」分工；时间/电量统一一档字号字重与纯白前景，
 * 读起来是一个不可分割的整体；充电态青色、低电量（<20% 且未充电）柔红
 * （数据源同旧 MyGSYVideoPlayer:286-306）。
 */
@Composable
private fun BatteryTimePill(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var timeText by remember { mutableStateOf("") }
    var batteryText by remember { mutableStateOf("") }
    var charging by remember { mutableStateOf(false) }
    var lowBattery by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (status != null) {
                val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                charging = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                        BatteryManager.BATTERY_STATUS_CHARGING
                val pct = if (scale > 0) level * 100 / scale else 100
                batteryText = "$pct%"
                lowBattery = pct < 20
            }
            timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            kotlinx.coroutines.delay(1000.milliseconds)
        }
    }
    val batteryTint = when {
        charging -> VideoUiColors.ACCENT
        lowBattery -> Color(0xFFEF9A9A)
        else -> Color.White
    }
    Row(
        modifier
            .background(VideoUiColors.WHITE_40, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 时间/电量同档字号字重 + 同色前景，两者读作一个整体标签
        Text(
            timeText,
            color = Color.White,
            fontSize = PillTextSize,
            fontWeight = PillTextWeight,
        )
        // 时间/电量分组间的细弱分隔线（白底上微亮，不抢视觉）
        Box(
            Modifier
                .width(1.dp)
                .height(12.dp)
                .background(Color.White.copy(alpha = 0.5f), CircleShape),
        )
        Icon(
            if (charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
            contentDescription = "电量",
            tint = batteryTint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            batteryText,
            color = Color.White,
            fontSize = PillTextSize,
            fontWeight = PillTextWeight,
        )
    }
}

/**
 * 控制层：顶栏 + 中央状态图标 + 功能按钮排（一套组件，横/竖直摆）。
 * 竖屏顶栏仅保留返回+标题（防窄屏截断），其余按钮全部下移到底部（效仿 Mpv-infinity）。
 * 空白区域不消费触摸（仅按钮子项可点），手势层在其下 sibling 生效。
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
    callbacks: VideoControlCallbacks,
    modifier: Modifier = Modifier,
) {
    val isLandscape =
        LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val title = state.videoInfo?.fileName.orEmpty()
    val starEnabled = !state.isLoadingEpisode && state.fileBeanIndex in 0 until episodeCount
    val externalEnabled = !state.isLoadingEpisode

    Box(modifier) {
        // 顶栏：返回 + 标题胶囊 + 时间电量胶囊；横屏追加右上按钮组（竖屏按钮全部下移）
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = callbacks.onBack)
            Spacer(Modifier.width(8.dp))
            // 横屏标题定宽胶囊；竖屏标题随剩余宽度收缩（防截断）
            Box(
                if (isLandscape) Modifier.widthIn(max = 360.dp)
                else Modifier.weight(1f),
            ) {
                Box(
                    Modifier
                        .widthIn(max = 360.dp)
                        .background(VideoUiColors.WHITE_40, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (isLandscape) {
                Spacer(Modifier.weight(1f))
                BatteryTimePill()
                Spacer(Modifier.width(8.dp))
                ControlButton(
                    if (state.isCurrentVideoStar) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    "加星", enabled = starEnabled,
                    onClick = callbacks.onStar,
                )
                Spacer(Modifier.width(8.dp))
                ControlButton(
                    Icons.Rounded.Delete,
                    "删除",
                    enabled = starEnabled,
                    onClick = callbacks.onDiscard
                )
                Spacer(Modifier.width(8.dp))
                ControlButton(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    "外部播放",
                    enabled = externalEnabled,
                    onClick = callbacks.onExternal
                )
                Spacer(Modifier.width(8.dp))
                ControlButton(Icons.Rounded.Subtitles, "字幕", onClick = callbacks.onSubtitle)
                Spacer(Modifier.width(8.dp))
                ControlButton(
                    Icons.AutoMirrored.Rounded.ViewList,
                    "选集",
                    onClick = callbacks.onMore
                )
                Spacer(Modifier.width(8.dp))
                ControlButton(Icons.Rounded.Lock, "锁定", onClick = callbacks.onLock)
            } else {
                BatteryTimePill(Modifier.padding(start = 8.dp))
                Spacer(Modifier.width(8.dp))
                ControlButton(Icons.Rounded.Lock, "锁定", onClick = callbacks.onLock)
            }
        }

        // 中央状态图标：暂停/完成/缓冲可见且可点=toggle；播放中隐藏留白
        Box(Modifier.align(Alignment.Center)) {
            when (snap.state) {
                GSYPlayState.Paused, GSYPlayState.Error -> ControlButton(
                    Icons.Rounded.PlayArrow, "播放", onClick = controller::togglePlayPause
                )

                GSYPlayState.Completed -> ControlButton(
                    Icons.Rounded.Replay, "重播", onClick = controller::togglePlayPause
                )

                GSYPlayState.Preparing, GSYPlayState.Buffering ->
                    if (!hideLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                else -> Unit
            }
        }

        // 功能按钮排：横屏两端对齐；竖屏全部按钮（实用组+动作组）横滚一排，
        // 置于进度条行上方（bottom 64dp 让位给同层的 VideoSeekBarRow）
        val bottomModifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 64.dp)
        if (isLandscape) {
            Row(bottomModifier, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoAction.BOTTOM_LEFT.forEach { action ->
                        ControlButton(
                            action.icon, action.label,
                            badge = when (action) {
                                VideoAction.SPEED if speed != 1f -> formatSpeed(speed)
                                VideoAction.REPEAT -> repeatModeAbbrev(repeatMode)
                                else -> null
                            },
                            onClick = { callbacks.onAction(action) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoAction.BOTTOM_RIGHT.forEach { action ->
                        ControlButton(
                            action.icon, action.label,
                            badge = if (action == VideoAction.ASPECT) aspectName else null,
                            onClick = { callbacks.onAction(action) })
                    }
                }
            }
        } else {
            Row(
                bottomModifier
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 高频动作在前（倍速/循环/比例/旋转），实用组在后
                listOf(
                    VideoAction.ROTATE_SCREEN, VideoAction.SPEED, VideoAction.REPEAT,
                    VideoAction.ASPECT, VideoAction.PIP,
                ).forEach { action ->
                    ControlButton(
                        action.icon, action.label,
                        badge = when (action) {
                            VideoAction.SPEED if speed != 1f -> formatSpeed(speed)
                            VideoAction.REPEAT -> repeatModeAbbrev(repeatMode)
                            VideoAction.ASPECT -> aspectName
                            else -> null
                        },
                        onClick = { callbacks.onAction(action) })
                }
                // 实用组（竖屏自顶栏下移）
                ControlButton(
                    if (state.isCurrentVideoStar) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    "加星", enabled = starEnabled, onClick = callbacks.onStar,
                )
                ControlButton(
                    Icons.Rounded.Delete,
                    "删除",
                    enabled = starEnabled,
                    onClick = callbacks.onDiscard
                )
                ControlButton(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    "外部播放",
                    enabled = externalEnabled,
                    onClick = callbacks.onExternal
                )
                ControlButton(Icons.Rounded.Subtitles, "字幕", onClick = callbacks.onSubtitle)
                ControlButton(
                    Icons.AutoMirrored.Rounded.ViewList,
                    "选集",
                    onClick = callbacks.onMore
                )
            }
        }
    }
}

internal fun gestureToastText(g: GSYGestureUpdate): String = when (g.type) {
    GSYGestureType.Volume -> "音量 ${(g.progress * 100).toInt()}%"
    GSYGestureType.Brightness -> "亮度 ${(g.progress * 100).toInt()}%"
    GSYGestureType.Progress -> "拖动至 ${formatTimeMs(g.seekTimeMs)} / ${formatTimeMs(g.durationMs)}"
    GSYGestureType.None -> ""
}
