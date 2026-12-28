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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.zerorooot.nap511.ui.screen.video.foundation.formatSeekDelta
import github.zerorooot.nap511.ui.screen.video.foundation.formatTimeMs

/**
 * seek 反馈载荷：拖动目标时刻 + 总时长 + 相对拖动起点的增量。
 * 横滑手势与底部 Slider 共用（两路反馈单一出口）。
 */
data class SeekFeedback(val targetMs: Long, val durationMs: Long, val deltaMs: Long)

/**
 * 胶囊**定宽**：轨道恒等于内容区宽度，留白恒对称。
 *
 * 曾经一半定宽一半浮动（条 168dp 定宽、容器随内容伸缩），两种内容宽度打架：
 * 短时刻时条比文字宽出一大截、长时刻时文字又顶穿条，同一组件呈现两种比例关系，
 * 是「时好时坏」观感的来源。几何要么全定死、要么全跟随，这里选全定死——
 * 拖动中时刻从 09 跳到 10、增量从有到无，胶囊轮廓都不抖。
 */
private const val CapsuleWidthDp = 200

/** 增量小字字号：比 titleMedium 低两档，但仍保持同基线（见 [seekFeedbackLabel]） */
private const val DeltaFontSizeSp = 13

/**
 * seek 反馈胶囊：方向图标 + 时刻/增量（同一行盒）+ 下方 Wavy 进度条。
 *
 * 设计依据（M3 Expressive，material3 1.5.0 已核实的 API）：
 *
 * 1. **容器**：单层 [VideoOverlayColors.gestureContainer] scrim。
 *    曾经叠过第二层 `White 8%` 想造「玻璃层次」，但在不透明纯色 pill 上叠淡白
 *    只会得到一个稍浅的黑块，层次为零（还多一次等价 clip），已删。
 * 2. **形状**：`CircleShape` 裁圆角矩形 —— 圆角自动取高度一半，轮廓稳定。
 *    不用 `MaterialShapes.Pill`：那是 Expressive 的装饰性变形形状系统
 *    （同族含 Heart/Flower/Burst），Pill 是固定顶点数的 RoundedPolygon，
 *    内容变化时轮廓会歪。
 * 3. **排版**：时刻与增量合成**单条 AnnotatedString**，理由见 [seekFeedbackLabel]。
 *    字号整体降一档（titleMedium），与同屏 45dp 圆钮、labelLarge 控制层文字同档——
 *    这是个半秒就消失的瞬时提示，不该比常驻控件更重。
 * 4. **方向图标**：Forward10 / Replay10 让「往前跳还是往后跳」一眼可辨，
 *    比读「+15 秒」的正负号快一档。
 * 5. **进度**：`LinearWavyProgressIndicator`，波形填充在拖动中自带「流动」质感，
 *    是组件本身传递「正在定位」的状态。**高度必须给到 8dp**：4dp 会被
 *    `clipToBounds()` 把波峰削平，渲染出来只剩一根直线，波形质感全丢。
 * 6. **`stopSize = 0`**：M3 在轨道对比度 < 3:1 时会在轨道末端强制画一个
 *    「stop indicator」白点保可达性（见 material3 源码 `stopSize` KDoc）。我们的
 *    轨道是 20% 白，正好触发；但对瞬时提示而言右端顶个白点更像渲染瑕疵，
 *    且位置信息已由大字时刻与底栏进度条承载，故去掉。进度语义
 *    （`progressBarRangeInfo`）不受影响。
 *
 * 居中由 [SeekFeedbackHost] 的外层 Box 负责（AnimatedVisibility 内容不在 BoxScope 内）。
 */
@Composable
private fun SeekFeedbackCapsule(feedback: SeekFeedback) {
    val colors = videoOverlayColors
    Column(
        Modifier
            .width(CapsuleWidthDp.dp)
            .clip(CircleShape)
            .background(colors.gestureContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Icon(
                // 增量符号决定方向：0 增量（拖 Slider）按「前跳」显图标，不显空位
                if (feedback.deltaMs >= 0) Icons.Rounded.FastForward
                else Icons.Rounded.FastRewind,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier
                    .padding(end = 6.dp, bottom = 1.dp)
                    .size(18.dp),
            )
            Text(
                seekFeedbackLabel(feedback, colors),
                color = colors.content,
                // 等宽数字：拖动中逐帧刷新不抖
                style = MaterialTheme.typography.titleMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                maxLines = 1,
            )
        }
        // 目标位置：Wavy 进度条，波形流动本身即「正在定位」的状态反馈
        if (feedback.durationMs > 0) {
            LinearWavyProgressIndicator(
                progress = {
                    (feedback.targetMs.toDouble() / feedback.durationMs).toFloat()
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .height(8.dp),
                color = colors.trackActive,
                trackColor = colors.track,
                stopSize = 0.dp,
            )
        }
    }
}

/**
 * 时刻 + 增量合成**单条** [androidx.compose.ui.text.AnnotatedString]。
 *
 * **为什么不用两个 Text 摆 Row**：两个不同字号的 Text，无论 `CenterVertically`
 * 还是 `Bottom` 对齐，对齐的都是各自的 layout box —— 盒底到基线之间隔着
 * `descent + 半行距`，而这段距离随字号缩放。字号大的盒子底部留白更多，
 * 「盒底对齐」反而把小字的字形顶得比大字低 1~2dp，肉眼可察地「没站在一条线上」。
 * Compose 的 Row/Column 没有基线对齐 API（`alignByBaseline` 并不存在），
 * 同基线只能靠**同一行盒**：单个 Text + [SpanStyle] 分段。
 *
 * 附带收益：可访问性上合成一个语义节点，读屏一次念完「12:34 +15 秒」。
 */
private fun seekFeedbackLabel(
    feedback: SeekFeedback,
    colors: VideoOverlayColors,
): androidx.compose.ui.text.AnnotatedString = buildAnnotatedString {
    // 时刻：唯一视觉焦点（SemiBold + 全白）
    withStyle(SpanStyle(color = colors.content, fontWeight = FontWeight.SemiBold)) {
        append(formatTimeMs(feedback.targetMs))
    }
    val deltaMs = feedback.deltaMs
    if (deltaMs != 0L) {
        // 两个空格作间隔：AnnotatedString 内没有 padding，空格是唯一手段
        append("  ")
        // 增量：降字号 + contentMuted，与时刻形成层级但共享基线
        withStyle(SpanStyle(color = colors.contentMuted, fontSize = DeltaFontSizeSp.sp)) {
            append(formatSeekDelta(deltaMs))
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