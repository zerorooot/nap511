package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.SubtitleSourceType
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.screen.video.foundation.formatTimeMs
import java.util.Locale

/** 字幕：搜索 + 列表 + 偏移 + 样式 */
@Composable
internal fun SubtitleSheetBody(state: VideoUiState, callbacks: SheetCallbacks) {
    var keyword by rememberSaveable { mutableStateOf(state.defaultSearchKeyword) }
    SheetColumn {
        SheetTitle("字幕")
        SubtitleSearchField(
            keyword = keyword,
            onKeywordChange = { keyword = it },
            onSearch = { if (keyword.isNotBlank()) callbacks.onSubtitleSearch(keyword.trim()) },
        )
        SubtitleResultList(state = state, onPickSubtitle = callbacks.onPickSubtitle)
        SubtitleOffsetSection(
            offsetMs = state.subtitleOffsetMs,
            onOffsetDelta = callbacks.onOffsetDelta,
            onOffsetReset = callbacks.onOffsetReset,
        )
        SubtitleStyleSection(state = state, onStyle = callbacks.onSubtitleStyle)
    }
}

/** 搜索栏：胶囊形，尾部内嵌搜索按钮（视觉更整体，免另起一行） */
@Composable
private fun SubtitleSearchField(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    OutlinedTextField(
        value = keyword,
        onValueChange = onKeywordChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("搜索字幕...") },
        singleLine = true,
        shape = RoundedCornerShape(percent = 50),
        trailingIcon = { IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "搜索") } },
    )
}

/** 结果区三态：加载中 / 空结果引导 / 结果列表 */
@Composable
private fun SubtitleResultList(state: VideoUiState, onPickSubtitle: (SubtitleItem) -> Unit) {
    when {
        state.isSubtitleLoading -> Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                "正在搜索获取字幕...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.subtitles.isEmpty() -> Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Rounded.SubtitlesOff,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "'${state.defaultSearchKeyword}'未找到相关字幕，\n试试换个关键字搜索",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> LazyColumn(
            // 双行项（名称+徽标行）略高，264dp 约展示 4 项
            modifier = Modifier
                .fillMaxWidth()
                .height(264.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(state.subtitles.size) { i ->
                val item = state.subtitles[i]
                SubtitleOptionRow(
                    item = item,
                    selected = state.selectedSubtitle?.id == item.id,
                    onClick = { onPickSubtitle(item) },
                )
            }
        }
    }
}

/** 字幕列表项：名称 + 来源徽标 + 格式 + 时长 */
@Composable
private fun SubtitleOptionRow(item: SubtitleItem, selected: Boolean, onClick: () -> Unit) {
    SelectableCard(
        selected = selected,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) { theme ->
        Icon(
            Icons.Rounded.Subtitles,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = theme.onMuted,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.simpleName.ifEmpty { item.name },
                style = MaterialTheme.typography.bodyLarge,
                color = theme.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SourceBadge(item.sourceType)
                Text(
                    item.ext.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall,
                    color = theme.onMuted,
                )
                if (item.durationMs > 0) {
                    Text(
                        formatTimeMs(item.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.onMuted,
                    )
                }
            }
        }
    }
}

/** 来源徽标：115网盘=橙 / 迅雷=蓝，与旧 SubtitleAdapter 配色一致 */
@Composable
private fun SourceBadge(sourceType: SubtitleSourceType) {
    val badgeColor = if (sourceType == SubtitleSourceType.ONE_ONE_FIVE) {
        Color(0xFFFF9800)
    } else {
        Color(0xFF42A5F5)
    }
    Text(
        sourceType.label,
        style = MaterialTheme.typography.labelSmall,
        color = badgeColor,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(badgeColor.copy(alpha = 0.2f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** 偏移区：当前值读数 + 重置 + 四档微调 */
@Composable
private fun SubtitleOffsetSection(
    offsetMs: Long,
    onOffsetDelta: (Long) -> Unit,
    onOffsetReset: () -> Unit,
) {
    SheetSectionLabel("字幕偏移", Icons.Rounded.Tune)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            formatOffset(offsetMs),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOffsetReset) { Text("重置") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(onClick = { onOffsetDelta(-1000L) }, label = { Text("-1s") })
        AssistChip(onClick = { onOffsetDelta(-100L) }, label = { Text("-100ms") })
        AssistChip(onClick = { onOffsetDelta(100L) }, label = { Text("+100ms") })
        AssistChip(onClick = { onOffsetDelta(1000L) }, label = { Text("+1s") })
    }
}

/** 样式区：字号分段 + 颜色圆点 chip + 加粗/背景开关 */
@Composable
private fun SubtitleStyleSection(
    state: VideoUiState,
    onStyle: (github.zerorooot.nap511.ui.model.SubtitleStyleBean) -> Unit,
) {
    SheetSectionLabel("字号", Icons.Rounded.FormatSize)
    // MD3 Expressive 分段按钮：小/中/大 三档单选，首尾段自动圆角收口
    val textSizeOptions = listOf(22f to "小", 24f to "中", 26f to "大")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        textSizeOptions.forEachIndexed { i, (size, label) ->
            SegmentedButton(
                selected = state.subtitleStyle.textSizeSp == size,
                onClick = { onStyle(state.subtitleStyle.copy(textSizeSp = size)) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = i,
                    count = textSizeOptions.size,
                ),
            ) { Text(label) }
        }
    }
    SheetSectionLabel("颜色", Icons.Rounded.Palette)
    val chipShapes = rememberChipShapes()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            android.graphics.Color.WHITE to "白",
            android.graphics.Color.YELLOW to "黄",
            android.graphics.Color.GREEN to "绿",
            android.graphics.Color.CYAN to "青",
        ).forEach { (color, label) ->
            FilterChip(
                selected = state.subtitleStyle.textColor == color,
                onClick = { onStyle(state.subtitleStyle.copy(textColor = color)) },
                shapes = chipShapes,
                leadingIcon = { ColorDot(color) },
                label = { Text(label) },
            )
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = state.subtitleStyle.isBold,
            onClick = { onStyle(state.subtitleStyle.copy(isBold = !state.subtitleStyle.isBold)) },
            shapes = chipShapes,
            label = { Text("加粗") },
        )
        FilterChip(
            selected = state.subtitleStyle.backgroundColor != android.graphics.Color.TRANSPARENT,
            onClick = {
                val transparent = android.graphics.Color.TRANSPARENT
                val next = if (state.subtitleStyle.backgroundColor == transparent) {
                    0x80000000.toInt()
                } else {
                    transparent
                }
                onStyle(state.subtitleStyle.copy(backgroundColor = next))
            },
            shapes = chipShapes,
            label = { Text("字幕背景") },
        )
    }
}