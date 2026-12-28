package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 比例 glyph 的画布尺寸：比屏幕框各边多出 4dp，留给「拉伸」模式溢出屏幕框 */
private val GlyphSlot = 56.dp to 36.dp

/** 屏幕参照框尺寸：五个模式共用，提供统一的比例参照系 */
private val ScreenFrame = 48.dp to 30.dp

/** 画面矩形描边粗细 */
private val PictureStroke = 1.5.dp

/**
 * 画面比例：比例预览卡片流式排布（aspectIndex 与页面徽标同源）。
 *
 * 未选中行给一层极淡 tonal 底：旧版未选中完全透明，四行读起来像「浮在空中的孤立文本行」，
 * 与选中行（整块 secondaryContainer）的权重差得太远。
 */
@Composable
internal fun ScaleSheetBody(aspectIndex: Int, onAspect: (Int) -> Unit) {
    SheetColumn {
        SheetTitle("画面比例")
        val unselected = MaterialTheme.colorScheme.surfaceContainerHighest
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ASPECT_NAMES.forEachIndexed { i, _ ->
                AspectCard(
                    index = i,
                    selected = aspectIndex == i,
                    unselectedContainer = unselected,
                    onClick = { onAspect(i) },
                )
            }
        }
    }
}

/** 画面比例卡片：迷你形状预览 + 名称（index 与 ASPECT_NAMES 同源，免按名反查） */
@Composable
private fun AspectCard(
    index: Int,
    selected: Boolean,
    unselectedContainer: Color,
    onClick: () -> Unit,
) {
    SelectableCard(
        selected = selected,
        onClick = onClick,
        unselectedContainer = unselectedContainer,
    ) { theme ->
        // 预览区固定尺寸，保证各卡片名称左边缘对齐
        Box(
            Modifier.size(width = GlyphSlot.first, height = GlyphSlot.second),
            contentAlignment = Alignment.Center,
        ) {
            AspectGlyph(index = index, tint = theme.onMuted)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            ASPECT_NAMES[index],
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = theme.onPrimary,
        )
    }
}

/**
 * 比例示意：**五个模式共用一套语言**——同一个「屏幕框」里画「画面」矩形，
 * 用画面矩形相对屏幕框的大小与线型表达占屏方式。
 *
 * | 模式 | 画面矩形 | 表意 |
 * |---|---|---|
 * | 默认 | 34×19 **虚线** | 比例由片源决定，不确定 |
 * | 16:9 | 40×22.5 实线 | 上下留边 |
 * | 4:3 | 30×22.5 实线 | 左右留边更多 |
 * | 全屏 | 48×30，**正好铺满**屏幕框 | 等比放大、超出裁剪 |
 * | 拉伸 | 54×33，**溢出**屏幕框 | 非等比强行撑大 |
 *
 * 旧版混用两套语言（默认/全屏用 Material 图标，其余用描边矩形），且「拉伸」(40×30)
 * 与「4:3」(30×22.5) 长宽比几乎相同、只靠整体大小区分——用大小区分「拉伸」是错误表意
 * （拉伸的本质是非等比变形，不是更大）。现在五个模式同族，且两两可辨。
 */
@Composable
private fun AspectGlyph(index: Int, tint: Color) {
    val frameShape = RoundedCornerShape(4.dp)
    Box(contentAlignment = Alignment.Center) {
        // 屏幕参照框：极淡，只作参照，不与画面矩形抢视觉
        Box(
            Modifier
                .size(width = ScreenFrame.first, height = ScreenFrame.second)
                .clip(frameShape)
                .border(BorderStroke(1.dp, tint.copy(alpha = 0.28f)), frameShape),
        )
        when (index) {
            // 16:9：上下留边
            1 -> PictureRect(40.dp, 22.5.dp, tint)
            // 4:3：左右留边更多
            2 -> PictureRect(30.dp, 22.5.dp, tint)
            // 全屏：正好铺满屏幕框
            3 -> PictureRect(ScreenFrame.first, ScreenFrame.second, tint)
            // 拉伸：溢出屏幕框（非等比撑大）
            4 -> PictureRect(54.dp, 33.dp, tint)
            // 默认：虚线 = 比例由片源决定（走 Canvas，Modifier.border 无虚线入口）
            else -> DashedPictureRect(34.dp, 19.dp, tint)
        }
    }
}

/** 实线画面矩形 */
@Composable
private fun PictureRect(width: Dp, height: Dp, tint: Color) {
    val shape = RoundedCornerShape(3.dp)
    Box(
        Modifier
            .size(width = width, height = height)
            .clip(shape)
            .border(BorderStroke(PictureStroke, tint), shape),
    )
}

/**
 * 虚线画面矩形（默认模式）。
 *
 * 走 Canvas 而非 `Modifier.border`：Foundation 的公开 `BorderStroke` 工厂只收
 * `(width, brush)` / `(width, color)`，**没有** pathEffect 入口，虚线只能自绘。
 */
@Composable
private fun DashedPictureRect(width: Dp, height: Dp, tint: Color) {
    Canvas(Modifier.size(width = width, height = height)) {
        val s = PictureStroke.toPx()
        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
        drawRoundRect(
            color = tint,
            topLeft = Offset(s / 2, s / 2),
            size = Size(size.width - s, size.height - s),
            cornerRadius = radius,
            style = Stroke(width = s, pathEffect = dash),
        )
    }
}