@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package github.zerorooot.nap511.ui.components.subtitle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ChipShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.SubtitleUiState
import java.util.Locale

/**
 * 统一字幕选择 Sheet:视频页与音频页共用同一实现(合并自 video/sheets/SubtitleSheet
 * 与 viewer/music/SubtitleSelectionSheet 两份旧实现)。
 *
 * **设计要点**:
 * - 数据形状直接复用 [SubtitleUiState](两侧 ViewModel 本就共享同一模型),不新建状态类;
 * - 显隐门控单一来源:[onStyle] 可空参即「样式区是否显示」——视频传回调,
 *   音频省略(默认 null),不再另设 showStyle 布尔;
 * - 单滚动区:根 Column 带 verticalScroll,候选行直接铺开(无 LazyColumn/内滚/限高),
 *   避免与根滚动叠加成双滚动区;横屏下样式区因此可完整滚动到达;
 * - 堆叠统一骨架:四组(偏移/字号/颜色/效果)同构——组名行(灰色组名左,
 *   右槽仅在有状态/动作时占用)+ 整宽左对齐控件行;「组名左+控件右」单行装不下
 *   偏移组 7 个控件(M3 按钮/chip 48dp 最小宽锁死),故反向统一为堆叠;
 * - 控件家族按语义保留:字号=分段按钮(单选)、颜色/效果=FilterChip(独立开关)、
 *   偏移=AssistChip(动作 chip,无 selected 态,不误报 selectable);
 *   全 sheet chip 统一 4dp 紧凑内边距,消除同屏厚薄不一;
 * - 容器形态:视频侧现状(surfaceContainerHigh + 支持 Partial 的默认 sheetState);
 *   视频场景经 [expandOnOpen] 默认全展打开(音频保持默认条件档位:Hidden 初值、
 *   内容高度决定首落 Partial 或 Expanded);
 * - 依赖方向硬规则:本包只 import ui.model/data.model/Compose,不引用任何 feature 包
 *   (含 video/sheets 的 internal 原子件),故组名/ColorDot/chip shapes/
 *   时长格式化均为本文件私有副本。
 */
@Composable
internal fun SubtitleSheet(
    state: SubtitleUiState,
    /** 关键字搜索;组件内已做 isNotBlank 守卫 + trim,回调侧无需再守卫 */
    onSearch: (String) -> Unit,
    /** 偏移微调增量:±1000/±500/±100 六档 */
    onOffsetDelta: (Long) -> Unit,
    /** 偏移重置(两侧均映射 setSubtitleOffset(0)) */
    onOffsetReset: () -> Unit,
    onSelectSubtitle: (SubtitleItem) -> Unit,
    /** 清除字幕;视频侧接 subtitleCore.remove()(同时关 GSY 渲染) */
    onRemoveSubtitle: () -> Unit,
    /** 保存当前字幕并转存 115 */
    onSaveAndUpload: () -> Unit,
    /** 非 null 即显示样式区(视频专用);音频省略 */
    onStyle: ((SubtitleStyleBean) -> Unit)? = null,
    /** 打开时是否直接全展(视频页=true,免每次手动上拖;音频=false 保持条件档位) */
    expandOnOpen: Boolean = false,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 容器形态取视频侧现状;sheetState 显式构造:初值决定首落档位,
        // enabledValues 默认含 Partial 档(下拖半展仍可用)
        sheetState = rememberBottomSheetState(
            initialValue = if (expandOnOpen) SheetValue.Expanded else SheetValue.Hidden,
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        SubtitleSheetContent(
            state = state,
            onSearch = onSearch,
            onOffsetDelta = onOffsetDelta,
            onOffsetReset = onOffsetReset,
            onSelectSubtitle = onSelectSubtitle,
            onRemoveSubtitle = onRemoveSubtitle,
            onSaveAndUpload = onSaveAndUpload,
            onStyle = onStyle,
        )
    }
}

/**
 * Sheet 内容(不含 ModalBottomSheet 壳):弹窗容器壳与可渲染内容分离,
 * 布局回归测试(SubtitleSheetLayoutRegressionTest)直接渲染本组合。
 */
@Composable
internal fun SubtitleSheetContent(
    state: SubtitleUiState,
    onSearch: (String) -> Unit,
    onOffsetDelta: (Long) -> Unit,
    onOffsetReset: () -> Unit,
    onSelectSubtitle: (SubtitleItem) -> Unit,
    onRemoveSubtitle: () -> Unit,
    onSaveAndUpload: () -> Unit,
    onStyle: ((SubtitleStyleBean) -> Unit)?,
) {
    // 局部副本:可空回调判空,避免智能转换限制
    val onStyleLocal = onStyle
    // 搜索词以默认词为 key:切集/切歌后 delegate 更新默认词,输入框下一帧自动重同步
    var keyword by rememberSaveable(state.defaultSearchKeyword) {
        mutableStateOf(state.defaultSearchKeyword)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 单滚动区硬前提:样式区在横屏/窄高屏下的可达性靠它
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        // ---- 标题 ----
        Text(
            text = "字幕",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(bottom = 12.dp),
        )

        // ---- 搜索框(音频 label 形态;空词不触发,触发时 trim) ----
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("搜索字幕关键字") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = {
                    if (keyword.isNotBlank()) onSearch(keyword.trim())
                }) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            },
        )

        Spacer(Modifier.height(12.dp))

        // ---- 偏移组:组名行(数值+重置在右) + 整宽 AssistChip 微调行 ----
        GroupHeader("偏移") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = formatOffset(state.offsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(
                    onClick = onOffsetReset,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("重置", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DeltaChip("-1s") { onOffsetDelta(-1000L) }
            DeltaChip("-0.5s") { onOffsetDelta(-500L) }
            DeltaChip("-0.1s") { onOffsetDelta(-100L) }
            DeltaChip("+0.1s") { onOffsetDelta(100L) }
            DeltaChip("+0.5s") { onOffsetDelta(500L) }
            DeltaChip("+1s") { onOffsetDelta(1000L) }
        }

        // ---- 样式区(仅视频场景;onStyle 可空参门控,音频隐藏) ----
        // 前置间隔在门外:音频无样式区时偏移组与列表头仍保留 12dp
        Spacer(Modifier.height(12.dp))
        if (onStyleLocal != null) {
            SubtitleStyleSection(
                style = state.subtitleStyle,
                onStyle = onStyleLocal,
            )
        }

        // ---- 列表头:计数 + (有选中时)保存/清除 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "候选字幕列表 (${state.subtitles.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            if (state.selectedSubtitle != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onSaveAndUpload) {
                        Text("保存当前字幕", color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick = onRemoveSubtitle) {
                        Text("清除字幕", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // ---- 列表三态:搜索加载 / 空态(视频版) / 候选行(根滚动区直接铺开) ----
        when {
            state.isSearchLoading -> Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator()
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
                // 默认词为空(首帧/delegate 未写入)时退化为无关键字文案,避免空引号
                val emptyKeyword = state.defaultSearchKeyword.isBlank()
                Text(
                    text = if (emptyKeyword) {
                        "未找到相关字幕，\n试试换个关键字搜索"
                    } else {
                        "'${state.defaultSearchKeyword}'未找到相关字幕，\n试试换个关键字搜索"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.subtitles.forEach { item ->
                    SubtitleOptionRow(
                        item = item,
                        selected = item.id == state.selectedSubtitle?.id,
                        isLoading = state.isLoading,
                        onClick = { onSelectSubtitle(item) },
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 样式区(视频专用,堆叠骨架):字号=组名行+整宽分段;颜色=组名行+左对齐色点 chip;
 * 效果=组名行+左对齐 chip。全 sheet chip 统一 4dp 紧凑内边距。
 */
@Composable
private fun SubtitleStyleSection(
    style: SubtitleStyleBean,
    onStyle: (SubtitleStyleBean) -> Unit,
) {
    // ---- 字号组:组名行 + 整宽分段按钮 ----
    GroupHeader("字号")
    Spacer(Modifier.height(4.dp))
    val textSizeOptions = listOf(22f to "小", 24f to "中", 26f to "大")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        textSizeOptions.forEachIndexed { i, (size, label) ->
            SegmentedButton(
                selected = style.textSizeSp == size,
                onClick = { onStyle(style.copy(textSizeSp = size)) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = textSizeOptions.size),
            ) { Text(label) }
        }
    }
    Spacer(Modifier.height(12.dp))
    val chipShapes = rememberChipShapes()
    // ---- 颜色组:组名行 + 整宽左对齐色点 chip ----
    GroupHeader("颜色")
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            android.graphics.Color.WHITE to "白",
            android.graphics.Color.YELLOW to "黄",
            android.graphics.Color.GREEN to "绿",
            android.graphics.Color.CYAN to "青",
        ).forEach { (color, label) ->
            FilterChip(
                selected = style.textColor == color,
                onClick = { onStyle(style.copy(textColor = color)) },
                shapes = chipShapes,
                contentPadding = PaddingValues(horizontal = 4.dp),
                leadingIcon = { ColorDot(color) },
                label = { Text(label) },
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    // ---- 效果组:组名行 + 整宽左对齐 chip ----
    GroupHeader("效果")
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = style.isBold,
            onClick = { onStyle(style.copy(isBold = !style.isBold)) },
            shapes = chipShapes,
            contentPadding = PaddingValues(horizontal = 4.dp),
            label = { Text("加粗") },
        )
        FilterChip(
            selected = style.backgroundColor != android.graphics.Color.TRANSPARENT,
            onClick = {
                val transparent = android.graphics.Color.TRANSPARENT
                val next = if (style.backgroundColor == transparent) {
                    0x80000000.toInt()
                } else {
                    transparent
                }
                onStyle(style.copy(backgroundColor = next))
            },
            shapes = chipShapes,
            contentPadding = PaddingValues(horizontal = 4.dp),
            label = { Text("字幕背景") },
        )
    }
    Spacer(Modifier.height(12.dp))
}

/** 统一组名行:灰色组名在左;右槽仅在有状态/动作时占用(偏移=数值+重置) */
@Composable
private fun GroupHeader(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
        }
    }
}

/** 偏移微调 chip:AssistChip 动作语义(无 selected 态),4dp 内边距保证 6 枚单行放下 */
@Composable
private fun DeltaChip(label: String, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 4.dp),
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
    )
}

/** 候选字幕行(音频 Card 形态):名称 + 来源/格式/时长 + 选中且加载中时行内指示器 */
@Composable
private fun SubtitleOptionRow(
    item: SubtitleItem,
    selected: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    val durationStr =
        if (item.durationMs > 0) formatDurationMs(item.durationMs) else "未知"
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                // simpleName 兜底 name:防 simpleName 为空时行标题空白(视频侧旧行为)
                Text(
                    text = item.simpleName.ifEmpty { item.name },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "来源: ${item.sourceType.label} | 格式: ${item.ext.uppercase(Locale.US)} | 时长: $durationStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected && isLoading) {
                LoadingIndicator(modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** 字幕颜色圆点:细描边保证白色/浅色点在浅色 chip 上仍可辨(自 SheetAtoms.ColorDot 移入) */
@Composable
private fun ColorDot(androidColor: Int) {
    Box(
        Modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(Color(androidColor))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

/** FilterChip 显式形状(M3 1.5 要求;自 SheetAtoms.rememberChipShapes 复制,该处 SpeedSheet 仍消费) */
@Composable
private fun rememberChipShapes(): ChipShapes {
    val shapes = MaterialTheme.shapes
    return remember(shapes) {
        ChipShapes(
            shape = shapes.medium,
            selectedShape = RoundedCornerShape(percent = 50),
            pressedShape = shapes.extraSmall,
        )
    }
}

/** 偏移格式化(自 VideoSheetHost.formatOffset 移入):显式带符号,与 ± 微调 chip 语义对齐 */
private fun formatOffset(ms: Long): String =
    if (ms >= 0) "+${ms}ms" else "${ms}ms"

/**
 * 时长格式化:输出与视频页 formatTimeMs 完全一致(小时位不补零)。
 * 依赖方向硬规则禁止共享包引用 video/foundation 的 formatTimeMs,故保留私有副本。
 */
private fun formatDurationMs(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
