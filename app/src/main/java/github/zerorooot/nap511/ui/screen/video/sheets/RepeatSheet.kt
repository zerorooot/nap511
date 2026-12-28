package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayDisabled
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.R

/** 循环模式图标：与 R.array.videoRepeatMode 逐项对应（播完暂停/自动连播/列表循环/单集循环） */
private val REPEAT_MODE_ICONS = listOf(
    Icons.Rounded.PlayDisabled,
    Icons.Rounded.SkipNext,
    Icons.Rounded.Repeat,
    Icons.Rounded.RepeatOne,
)

/**
 * 循环模式：单选语义 → tonal 图标底座 + 名称，整行可点。
 *
 * **选中态只有一套指示**：旧版同时有「左侧 tonal 徽标变色」和「右侧 RadioButton」，
 * 视线要从最左扫到最右才能确认状态。现在靠徽标 + 整行 `secondaryContainer` 高亮，
 * 形状走 [morphingShape]（与 SelectableCard / ScaleSheet 同一套 Expressive 变形），
 * 三个面板的选中语言终于一致。
 */
@Composable
internal fun RepeatSheetBody(repeatMode: String, onRepeat: (String) -> Unit) {
    SheetColumn {
        SheetTitle("循环模式")
        val modes = stringArrayResource(R.array.videoRepeatMode).toList()
        modes.forEachIndexed { i, mode ->
            RepeatModeRow(
                mode = mode,
                icon = REPEAT_MODE_ICONS.getOrElse(i) { Icons.Rounded.Repeat },
                selected = mode == repeatMode,
                onRepeat = onRepeat,
            )
        }
    }
}

/** 循环模式行：整行可点，无第二套点击语义 */
@Composable
private fun RepeatModeRow(
    mode: String,
    icon: ImageVector,
    selected: Boolean,
    onRepeat: (String) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(morphingShape(selected))
            .clickable { onRepeat(mode) }
            .background(
                if (selected) colorScheme.secondaryContainer else Color.Transparent,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TonalBadge(selected = selected) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = tonalBadgeContentColor(selected),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            mode,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) {
                colorScheme.onSecondaryContainer
            } else {
                colorScheme.onSurfaceVariant
            },
        )
    }
}