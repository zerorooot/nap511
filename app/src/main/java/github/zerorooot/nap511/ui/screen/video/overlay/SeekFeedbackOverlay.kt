package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.screen.video.foundation.formatSeekDelta
import github.zerorooot.nap511.ui.screen.video.foundation.formatTimeMs

/**
 * seek 反馈载荷：拖动目标时刻 + 总时长 + 相对拖动起点的增量。
 * 横滑手势与底部 Slider 共用（两路反馈单一出口）。
 */
data class SeekFeedback(val targetMs: Long, val durationMs: Long, val deltaMs: Long)

/** 进度条固定宽度：不随文字伸缩而跳动，拖动时几何稳定 */
private const val SeekBarWidthDp = 168

/**
 * seek 反馈胶囊：目标时刻大字 + 增量 + 下方 Wavy 进度条。
 *
 * 设计依据（M3 Expressive，material3 1.5.0 已核实的 API）：
 *
 * 1. **容器**：视频浮层需要 scrim 保证任意画面下可读，但纯黑平面会显脏。
 *    用双层：外层 gestureContainer 负责可读性，内层极淡白 8% 负责「玻璃」层次
 *    —— 这是「表面叠加」而非「装饰性渐变」（视频画面对比度不可控是这里的理由）。
 * 2. **形状**：`CircleShape` 裁圆角矩形 —— 圆角自动取高度一半，随内容伸缩而轮廓稳定。
 *    不用 `MaterialShapes.Pill`：那是 Expressive 的装饰性变形形状系统
 *    （同族含 Heart/Flower/Burst），Pill 是固定顶点数的 RoundedPolygon，
 *    文字长度或高度变化时轮廓会歪，不适合内容自适应的胶囊。
 * 3. **进度**：`LinearWavyProgressIndicator` 替代 LinearProgressIndicator ——
 *    波形填充在拖动中自带「流动」质感，是组件本身传递「正在定位」的状态。
 * 4. **排版**：时刻用 titleLarge SemiBold 建立唯一视觉焦点，
 *    增量降一档 + contentMuted，形成可扫读的层级对比。
 *
 * 宽度随内容伸缩封顶 240dp；进度条定宽居中，几何不随文字跳动。
 * 居中由 [SeekFeedbackHost] 的外层 Box 负责（AnimatedVisibility 内容不在 BoxScope 内）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeekFeedbackCapsule(feedback: SeekFeedback) {
    val colors = videoOverlayColors
    Box(
        Modifier
            .widthIn(max = 240.dp)
            .clip(CircleShape)
            .background(colors.gestureContainer)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatTimeMs(feedback.targetMs),
                    color = colors.content,
                    // 唯一焦点：titleLarge SemiBold + 等宽数字（拖动中不抖）
                    style = MaterialTheme.typography.titleLarge.merge(
                        TextStyle(fontFeatureSettings = "tnum")
                    ),
                    fontWeight = FontWeight.SemiBold,
                )
                val deltaMs = feedback.deltaMs
                if (deltaMs != 0L) {
                    Text(
                        formatSeekDelta(deltaMs),
                        // 次级信息：降一档字号 + contentMuted，与时刻形成层级
                        color = colors.contentMuted,
                        style = MaterialTheme.typography.labelLarge.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            // 目标位置：Wavy 进度条，波形流动本身即「正在定位」的状态反馈
            if (feedback.durationMs > 0) {
                LinearWavyProgressIndicator(
                    progress = {
                        (feedback.targetMs.toDouble() / feedback.durationMs).toFloat()
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .width(SeekBarWidthDp.dp)
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.trackActive,
                    trackColor = colors.track,
                )
            }
        }
    }
}

/**
 * seek 反馈的进出场容器：外部唯一入口。
 *
 * 动效走官方 MotionScheme token，不用手写 spring 常数：
 * - 出现 defaultSpatialSpec（空间感，胶囊弹入）+ fastEffectsSpec（淡入更快）；
 * - 消失 fastSpatialSpec + fastEffectsSpec（瞬时反馈要干脆，不拖尾）。
 * reduced-motion 由系统动画开关统一处理（Compose 全局动画缩放）。
 *
 * 外层 Box 负责居中——AnimatedVisibility 的内容不在 BoxScope 内，align 会失效。
 */
@Composable
fun BoxScope.SeekFeedbackHost(visible: Boolean, feedback: SeekFeedback?) {
    val motion = MaterialTheme.motionScheme
    Box(
        Modifier
            .align(Alignment.Center)
            .fillMaxWidth()
            .wrapContentWidth(Alignment.CenterHorizontally),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible && feedback != null,
            enter = scaleIn(
                animationSpec = motion.defaultSpatialSpec(),
                initialScale = 0.9f,
            ) + fadeIn(animationSpec = motion.fastEffectsSpec()),
            exit = scaleOut(
                animationSpec = motion.fastSpatialSpec(),
                targetScale = 0.95f,
            ) + fadeOut(animationSpec = motion.fastEffectsSpec()),
        ) {
            feedback?.let { SeekFeedbackCapsule(it) }
        }
    }
}