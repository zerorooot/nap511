package github.zerorooot.nap511.ui.screen.video

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate
import kotlin.math.abs

/**
 * seek 反馈载荷：拖动目标时刻 + 总时长 + 相对拖动起点的增量。
 * 横滑手势与底部 Slider 共用（两路反馈单一出口）。
 */
internal data class SeekFeedback(val targetMs: Long, val durationMs: Long, val deltaMs: Long)

/**
 * 手势反馈层：音量/亮度竖向 pill + 底部非交互细进度条；
 * 独立于控制层显隐（控制层隐藏时也有反馈）。
 *
 * Progress 类型不在此渲染：seek 反馈（文字 + 文字下目标位置细条）
 * 由 [SeekFeedbackOverlay] 整体承载，避免同屏出现两套 seek 反馈。
 */
@Composable
internal fun BoxScope.VideoFeedbackLayer(
    gestureToast: GSYGestureUpdate?,
    currentPositionMs: Long,
    durationMs: Long,
) {
    val g = gestureToast ?: return
    when (g.type) {
        GSYGestureType.Volume -> GestureLevelPill(
            progress = g.progress,
            // 静音态换图标：避免「音量+ 却 0%」的困惑（成本一行）
            icon = if (g.progress <= 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
        )

        GSYGestureType.Brightness -> GestureLevelPill(
            progress = g.progress,
            icon = Icons.Rounded.Brightness6,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
        )

        // Progress 见 SeekFeedbackOverlay；None 无反馈
        GSYGestureType.Progress, GSYGestureType.None -> Unit
    }
    // 底部细进度条（实际播放位置）：仅音量/亮度反馈期显示；
    // seek 反馈的位置指示在胶囊内部（SeekFeedbackOverlay），不用这条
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
                color = Color.White,
                trackColor = VideoUiColors.WHITE_20,
            )
        }
    }
}

/**
 * seek 中央反馈胶囊：文字行「01:23:45 [+2 分 30 秒]」+ **文字下方目标位置细条**。
 * 借鉴 Mpv-infinity 的 SeekPlayerUpdate 单行布局（目标时刻粗体 + 增量淡化同排），
 * 宽度随内容伸缩但封顶 240dp，绝不撑满屏幕。
 * 等宽数字（tnum）防数字跳动；增量超 60 秒折算分秒。
 */
@Composable
internal fun BoxScope.SeekFeedbackOverlay(feedback: SeekFeedback) {
    Column(
        Modifier
            .align(Alignment.Center)
            .widthIn(max = 240.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xB3141414))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatTimeMs(feedback.targetMs),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),   // 等宽数字：拖动中不抖
            )
            val deltaMs = feedback.deltaMs
            if (deltaMs != 0L) {
                Text(
                    " [${formatSeekDelta(deltaMs)}]",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 16.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
        // 文字下方：目标位置细条（拖到全片的百分之几），宽度跟随胶囊内容宽
        if (feedback.durationMs > 0) {
            LinearProgressIndicator(
                progress = {
                    (feedback.targetMs.toDouble() / feedback.durationMs).toFloat()
                        .coerceIn(0f, 1f)
                },
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(3.dp),
                color = Color.White,
                trackColor = VideoUiColors.WHITE_20,
            )
        }
    }
}

/** 增量格式化：≤60 秒显「+N 秒」，否则折算「+N 分 M 秒」（负值同构） */
private fun formatSeekDelta(deltaMs: Long): String {
    val sign = if (deltaMs >= 0) "+" else "−"
    val absSec = abs(deltaMs) / 1000
    return if (absSec < 60) "$sign${absSec} 秒"
    else "$sign${absSec / 60} 分 ${absSec % 60} 秒"
}

/**
 * 手势竖向 pill：顶部百分比、底部图标、中间竖向填充。
 * 布局语言参考 Mpv-infinity LevelPill（自绘，不复制其 PolyForm 许可代码）。
 */
@Composable
private fun GestureLevelPill(
    progress: Float,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val fill by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f),
        label = "pill_fill",
    )
    Box(
        modifier
            .width(44.dp)
            .height(200.dp)
            .clip(CircleShape)
            .background(VideoUiColors.BLACK_60),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(fill)
                .background(VideoUiColors.WHITE_40, CircleShape)
        )
        Text(
            "${(progress * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
        )
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White,
            // 先 padding 后 size：避免 padding 被算进 22dp 之内
            modifier = Modifier.padding(bottom = 14.dp).size(22.dp),
        )
    }
}