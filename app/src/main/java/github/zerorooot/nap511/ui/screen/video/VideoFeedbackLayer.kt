package github.zerorooot.nap511.ui.screen.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate

/**
 * 手势反馈层：中心 toast + 底部非交互细进度条；
 * 独立于控制层显隐（控制层隐藏时横滑/双击也有反馈）。
 */
@Composable
internal fun BoxScope.VideoFeedbackLayer(
    gestureToast: GSYGestureUpdate?,
    currentPositionMs: Long,
    durationMs: Long,
) {
    val g = gestureToast ?: return
    if (g.type == GSYGestureType.None) return
    Box(
        Modifier
            .align(Alignment.Center)
            .background(VideoUiColors.BLACK_60)
            .padding(12.dp)
    ) {
        Text(gestureToastText(g), color = Color.White)
    }
    // 细进度条：仅反馈期显示，非交互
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
