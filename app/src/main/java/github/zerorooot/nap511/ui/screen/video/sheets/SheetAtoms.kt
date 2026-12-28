package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ChipShapes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Sheet 共享 UI 原子：容器、标题、分组标签、选择卡、徽标、形状与动效。
 *
 * 从 VideoSheets.kt 抽出的理由：这些原子被全部 5 个 Sheet 共用，
 * 与各 Sheet 的业务内容混在一个 900 行文件里，导致「共享基础」与
 * 「具体业务」无法分别演进。原子层稳定，业务层频繁改动，分开后改动面收窄。
 *
 * 与视频浮层（overlay 包）的区别：Sheet 是标准 M3 页面，走主题
 * colorScheme/shapes/typography；浮层压在画面上，走反相的
 * [github.zerorooot.nap511.ui.screen.video.overlay.VideoOverlayTheme]。
 */

// ============================ 容器与文本层级 ============================

/** Sheet 内容列：限宽 + 可滚动 + 统一 8dp 间距节奏 */
@Composable
internal fun SheetColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .widthIn(max = 800.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Sheet 标题：可选右侧尾注（如选集计数），与内容区拉开层级 */
@Composable
internal fun SheetTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = if (trailing != null) Modifier.weight(1f) else Modifier,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 分组小标签：可选前置图标 + labelMedium 弱化色，作为组间留白 */
@Composable
internal fun SheetSectionLabel(text: String, icon: ImageVector? = null) {
    Row(
        Modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ============================ 选择卡与徽标 ============================

/** 选择卡内容配色：由 [SelectableCard] 按选中态下发，内容区免写三元 */
internal data class SheetCardTheme(
    val selected: Boolean,
    /** 主文字/主图标色 */
    val onPrimary: Color,
    /** 次要文字/次要图标色 */
    val onMuted: Color,
)

/**
 * 选择卡壳：Expressive 形状变形 + secondaryContainer 高亮 + semantics 选中上报 + 尾部选择指示，
 * 画面比例/字幕/选集三类卡片共用；内容区经 [SheetCardTheme] 取色。
 */
@Composable
internal fun SelectableCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    indicatorIcon: ImageVector = Icons.Rounded.Check,
    indicatorDescription: String? = null,
    /** RowScope 接收者：内容区可直接用 Modifier.weight 分配宽度 */
    content: @Composable RowScope.(SheetCardTheme) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val shape = morphingShape(selected)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .background(
                if (selected) colorScheme.secondaryContainer else Color.Transparent,
                shape,
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content(
            SheetCardTheme(
                selected = selected,
                onPrimary = if (selected) colorScheme.onSecondaryContainer else colorScheme.onSurface,
                onMuted = if (selected) colorScheme.onSecondaryContainer else colorScheme.onSurfaceVariant,
            )
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                indicatorIcon,
                contentDescription = indicatorDescription,
                modifier = Modifier.size(20.dp),
                tint = colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** tonal 徽标底座：未选中 surfaceContainerHighest / 选中 primaryContainer（选集徽标与循环模式图标共用） */
@Composable
internal fun TonalBadge(
    selected: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** tonal 徽标前景色：随选中态在 primaryContainer 对色间切换 */
@Composable
internal fun tonalBadgeContentColor(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

/** 字幕颜色圆点：细描边保证白色/浅色点在浅色 chip 上仍可辨 */
@Composable
internal fun ColorDot(androidColor: Int) {
    Box(
        Modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(Color(androidColor))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

// ============================ Expressive 形状与动效 ============================

/** MD3 Expressive 形状变形：选中态圆角以 spring 从圆角矩形 morph 到胶囊（Expressive 标志性 motion） */
@Composable
internal fun morphingShape(selected: Boolean): Shape {
    val corner by animateDpAsState(
        targetValue = if (selected) 999.dp else 12.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "morphingShape",
    )
    return RoundedCornerShape(corner)
}

/** M3 1.5 的 FilterChip 要求显式 ChipShapes（选中/未按下的形状变形），对齐组件库默认 token 值 */
@Composable
internal fun rememberChipShapes(): ChipShapes {
    val shapes = MaterialTheme.shapes
    return remember(shapes) {
        ChipShapes(
            shape = shapes.medium,
            selectedShape = RoundedCornerShape(percent = 50),
            pressedShape = shapes.extraSmall,
        )
    }
}