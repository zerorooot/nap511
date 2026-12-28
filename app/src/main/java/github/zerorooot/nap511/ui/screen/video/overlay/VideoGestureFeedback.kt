package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate

/** 手势竖 pill 尺寸：宽度收窄到贴合内容，高度维持可拖动的纵向行程 */
private val PillWidth = 44.dp
private val PillHeight = 180.dp

/**
 * 手势反馈层：音量/亮度竖向 pill + 底部非交互细进度条；
 * 独立于控制层显隐（控制层隐藏时也有反馈）。
 *
 * Progress 类型不在此渲染：seek 反馈由 [SeekFeedbackHost] 承载，
 * 避免同屏出现两套 seek 反馈。
 */
@Composable
fun BoxScope.VideoFeedbackLayer(
    gestureToast: GSYGestureUpdate?,
    currentPositionMs: Long,
    durationMs: Long,
) {
    val colors = videoOverlayColors
    val g = gestureToast ?: return
    when (g.type) {
        GSYGestureType.Volume -> GestureLevelPill(
            progress = g.progress,
            // 静音态换图标：避免「音量+ 却 0%」的困惑（成本一行）
            icon = if (g.progress <= 0f) Icons.AutoMirrored.Rounded.VolumeOff
            else Icons.AutoMirrored.Rounded.VolumeUp,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
        )

        GSYGestureType.Brightness -> GestureLevelPill(
            progress = g.progress,
            icon = Icons.Rounded.Brightness6,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
        )

        // Progress 见 SeekFeedbackHost；None 无反馈
        GSYGestureType.Progress, GSYGestureType.None -> Unit
    }
    // 底部细进度条（实际播放位置）：仅音量/亮度反馈期显示；
    // seek 反馈的位置指示在胶囊内部，不用这条
    if (g.type == GSYGestureType.Volume || g.type == GSYGestureType.Brightness) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                )
        ) {
            val liveRatio = if (durationMs > 0)
                (currentPositionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { liveRatio },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = colors.trackActive,
                trackColor = colors.track,
            )
        }
    }
}

/**
 * 手势竖向 pill：图标 + 百分比 + 竖向填充。
 *
 * 布局语言参考 Mpv-infinity LevelPill（自绘，不复制其 PolyForm 许可代码）。
 *
 * M3 Expressive 要点：
 * - **成组**：图标与百分比相邻置于顶部，读作一个整体标签，
 *   而非散在容器两端留出大片空白。
 * - **填充**：trackActive 半透明填充，顶边即「当前值」的视觉锚点。
 * - **动效**：填充动画走 MotionScheme.defaultSpatialSpec 官方 token。
 *
 * 颜色全部走 [videoOverlayColors] 语义 token。
 */
@Composable
private fun GestureLevelPill(
    progress: Float,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val colors = videoOverlayColors
    val motion = MaterialTheme.motionScheme
    val fill by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = motion.defaultSpatialSpec(),
        label = "pill_fill",
    )
    Box(
        modifier
            .width(PillWidth)
            .height(PillHeight)
            .clip(CircleShape)
            .background(colors.gestureContainer),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // 竖向填充：顶边即当前值锚点，圆角随填充高度收口
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(fill)
                .background(colors.trackActive.copy(alpha = 0.32f), CircleShape),
        )
        // 图标 + 百分比成组置顶：读作一个整体标签而非两端零碎信息
        Column(
            Modifier.align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(20.dp),
            )
            Text(
                "${(progress * 100).toInt()}%",
                color = colors.content,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}