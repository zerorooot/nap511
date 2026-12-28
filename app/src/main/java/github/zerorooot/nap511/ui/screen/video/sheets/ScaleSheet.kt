package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 画面比例：比例预览卡片流式排布（aspectIndex 与页面徽标同源） */
@Composable
internal fun ScaleSheetBody(aspectIndex: Int, onAspect: (Int) -> Unit) {
    SheetColumn {
        SheetTitle("画面比例")
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ASPECT_NAMES.forEachIndexed { i, _ ->
                AspectCard(index = i, selected = aspectIndex == i, onClick = { onAspect(i) })
            }
        }
    }
}

/** 画面比例卡片：迷你形状预览 + 名称（index 与 ASPECT_NAMES 同源，免按名反查） */
@Composable
private fun AspectCard(index: Int, selected: Boolean, onClick: () -> Unit) {
    SelectableCard(selected = selected, onClick = onClick) { theme ->
        // 预览区固定宽度，保证各卡片名称左边缘对齐
        Box(
            Modifier.size(width = 48.dp, height = 30.dp),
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

/** 比例示意：有固定比例的画描边矩形（16:9/4:3/拉伸满框），其余用图标（默认/全屏） */
@Composable
private fun AspectGlyph(index: Int, tint: Color) {
    val border = BorderStroke(1.5.dp, tint)
    val shape = RoundedCornerShape(3.dp)
    when (index) {
        // 16:9
        1 -> Box(
            Modifier
                .size(width = 40.dp, height = 22.5.dp)
                .clip(shape)
                .border(border, shape),
        )

        // 4:3
        2 -> Box(
            Modifier
                .size(width = 30.dp, height = 22.5.dp)
                .clip(shape)
                .border(border, shape),
        )

        // 全屏
        3 -> Icon(
            Icons.Rounded.Fullscreen,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = tint,
        )

        // 拉伸：铺满预览区
        4 -> Box(
            Modifier
                .size(width = 40.dp, height = 30.dp)
                .clip(shape)
                .border(border, shape),
        )

        // 默认：跟随视频源
        else -> Icon(
            Icons.Rounded.AspectRatio,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = tint,
        )
    }
}