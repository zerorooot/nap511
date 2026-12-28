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
import androidx.compose.foundation.layout.defaultMinSize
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
 *
 * @param unselectedContainer 未选中底色，默认透明。画面比例这类**纯选项网格**需要传入
 *   tonal 底：全透明时未选中行读起来像「浮在空中的孤立文本行」，与选中行的整块高亮
 *   权重差得太远。列表类（字幕/选集）保持默认透明，行与行靠留白分组即可。
 */
@Composable
internal fun SelectableCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    indicatorIcon: ImageVector = Icons.Rounded.Check,
    indicatorDescription: String? = null,
    unselectedContainer: Color = Color.Transparent,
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
                if (selected) colorScheme.secondaryContainer else unselectedContainer,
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

/**
 * 徽标最小边长：给内容留出四周呼吸。
 *
 * 旧版 TonalBadge 不带任何尺寸/内边距，徽标恰好等于内容尺寸——循环模式里
 * `TonalBadge { Icon(20.dp) }` 就渲染成一个 20dp 的圆、图标贴满圆边；而选集那边
 * 显式传了 `defaultMinSize(44×30)` 就有留白。同一个原子组件两种用法、一挤一松。
 * 现在内置最小边长，调用方的 `defaultMinSize` 在外层，取两者较大值，故选集布局不变。
 */
private val TonalBadgeMinSize = 28.dp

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
            .defaultMinSize(minWidth = TonalBadgeMinSize, minHeight = TonalBadgeMinSize)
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