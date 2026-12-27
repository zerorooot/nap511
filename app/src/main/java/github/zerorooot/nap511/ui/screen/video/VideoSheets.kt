package github.zerorooot.nap511.ui.screen.video

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayDisabled
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ChipShapes
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.SubtitleSourceType
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState
import java.util.Locale
import kotlin.math.roundToInt

/** 面板单状态机（一次仅开一个） */
enum class VideoSheet { SPEED, SCALE, SUBTITLE, REPEAT, MORE }

class SheetCallbacks(
    val onPickEpisode: (Int) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onAspect: (Int) -> Unit,
    val onRepeat: (String) -> Unit,
    val onSubtitleSearch: (String) -> Unit,
    val onPickSubtitle: (SubtitleItem) -> Unit,
    val onOffsetDelta: (Long) -> Unit,
    val onOffsetReset: () -> Unit,
    val onSubtitleStyle: (SubtitleStyleBean) -> Unit,
)

internal val ASPECT_NAMES = listOf("默认", "16:9", "4:3", "全屏", "拉伸")
private val SPEED_PRESETS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 5f)
private val SPEED_MIN = SPEED_PRESETS[0]
private val SPEED_MAX = SPEED_PRESETS.last()

/** 循环模式图标：与 R.array.videoRepeatMode 逐项对应（播完暂停/自动连播/列表循环/单集循环） */
private val REPEAT_MODE_ICONS = listOf(
    Icons.Rounded.PlayDisabled,
    Icons.Rounded.SkipNext,
    Icons.Rounded.Repeat,
    Icons.Rounded.RepeatOne,
)

// Expressive 主题化：Sheet 跟随 app 主题 token（colorScheme/shapes/typography），
// 亮/暗模式自适应，容器与文字对比度由 token 保证（不再硬编码深底白字）

@Composable
private fun VideoSheetScaffold(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = { content() },
    )
}

/** 面板分发器：只负责路由，各 Sheet 内容收拢在对应 *SheetBody */
@Composable
fun VideoSheetsHost(
    sheet: VideoSheet?,
    onDismiss: () -> Unit,
    callbacks: SheetCallbacks,
    state: VideoUiState,
    episodes: List<VideoBean>,
    episodeListVersion: Int,
    repeatMode: String,
    speed: Float,
    aspectIndex: Int,
) {
    // 首次打开字幕 Sheet 触发搜索（旧抽屉同语义，VideoDrawerController:160-166）
    LaunchedEffect(sheet) {
        if (sheet == VideoSheet.SUBTITLE) callbacks.onSubtitleSearch("")
    }
    when (sheet) {
        null -> Unit
        VideoSheet.SPEED -> VideoSheetScaffold(onDismiss) {
            SpeedSheetBody(speed = speed, onSpeed = callbacks.onSpeed)
        }

        VideoSheet.SCALE -> VideoSheetScaffold(onDismiss) {
            ScaleSheetBody(aspectIndex = aspectIndex, onAspect = callbacks.onAspect)
        }

        VideoSheet.REPEAT -> VideoSheetScaffold(onDismiss) {
            RepeatSheetBody(repeatMode = repeatMode, onRepeat = callbacks.onRepeat)
        }

        VideoSheet.SUBTITLE -> VideoSheetScaffold(onDismiss) {
            SubtitleSheetBody(state = state, callbacks = callbacks)
        }

        // 更多面板只留选集（循环/倍速/比例快捷键与页面按钮重复，已删）
        VideoSheet.MORE -> VideoSheetScaffold(onDismiss) {
            EpisodeSheetBody(
                episodes = episodes,
                selectedIndex = state.fileBeanIndex,
                listVersion = episodeListVersion,
                onPick = callbacks.onPickEpisode,
            )
        }
    }
}

// ============================ 各 Sheet 内容 ============================

/** 倍速：大字当前值 + 滑杆（± 微调）+ 预设 chips（参考 Mpv-infinity PlaybackSpeedSheet） */
@Composable
private fun SpeedSheetBody(speed: Float, onSpeed: (Float) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SheetTitle("播放速度")
        Text(
            formatSpeed(speed),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        // 新版 Slider 以 SliderState 承载滑块位置（同 MusicPlayerComponents.PlaybackProgress 模式）：
        // 拖动时先写回 state 再回调；预设 chips/± 按钮等外部变更经 LaunchedEffect 单向同步滑块位置。
        val sliderState = rememberSliderState(value = speed, trackRange = SPEED_MIN..SPEED_MAX)
        LaunchedEffect(speed) { sliderState.value = speed }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = { onSpeed(quantizeSpeed(speed - 0.05f)) }) {
                Icon(Icons.Rounded.Remove, "减速")
            }
            Slider(
                state = sliderState,
                onValueChange = { v ->
                    val quantized = quantizeSpeed(v)
                    sliderState.value = quantized
                    onSpeed(quantized)
                },
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(onClick = { onSpeed(quantizeSpeed(speed + 0.05f)) }) {
                Icon(Icons.Rounded.Add, "加速")
            }
        }
        // 预设倍速：FilterChip 自带按压/选中态与无障碍语义
        val chipShapes = rememberChipShapes()
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SPEED_PRESETS.forEach { v ->
                FilterChip(
                    selected = speed == v,
                    onClick = { onSpeed(v) },
                    shapes = chipShapes,
                    label = { Text(formatSpeed(v)) },
                )
            }
        }
    }
}

/** 画面比例：比例预览卡片流式排布（aspectIndex 与页面徽标同源） */
@Composable
private fun ScaleSheetBody(aspectIndex: Int, onAspect: (Int) -> Unit) {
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

/** 循环模式：单选语义 → 图标底座 + RadioButton 列表 */
@Composable
private fun RepeatSheetBody(repeatMode: String, onRepeat: (String) -> Unit) {
    SheetColumn {
        SheetTitle("循环模式")
        val modes = stringArrayResource(R.array.videoRepeatMode).toList()
        modes.forEachIndexed { i, mode ->
            val selected = mode == repeatMode
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onRepeat(mode) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TonalBadge(selected = selected) {
                    Icon(
                        REPEAT_MODE_ICONS.getOrElse(i) { Icons.Rounded.Repeat },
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
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                RadioButton(selected = selected, onClick = { onRepeat(mode) })
            }
        }
    }
}

/** 选集：标题 + 总集数头部，自适应网格列表 */
@Composable
private fun EpisodeSheetBody(
    episodes: List<VideoBean>,
    selectedIndex: Int,
    listVersion: Int,
    onPick: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        // 与下方网格 contentPadding 同距，标题不再贴边
        SheetTitle(
            "选集",
            trailing = "共 ${episodes.size} 集",
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        EpisodeList(episodes, selectedIndex, listVersion, onPick)
    }
}

/** 字幕：搜索 + 列表 + 偏移 + 样式 */
@Composable
private fun SubtitleSheetBody(state: VideoUiState, callbacks: SheetCallbacks) {
    var keyword by rememberSaveable { mutableStateOf(state.defaultSearchKeyword) }
    SheetColumn {
        SheetTitle("字幕")
        // 搜索：字段自带尾部搜索按钮，视觉上更整体
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("搜索字幕...") },
            singleLine = true,
            // 胶囊形搜索栏，与 M3 搜索组件视觉语言一致
            shape = RoundedCornerShape(percent = 50),
            trailingIcon = {
                IconButton(onClick = { if (keyword.isNotBlank()) callbacks.onSubtitleSearch(keyword.trim()) }) {
                    Icon(Icons.Rounded.Search, "搜索")
                }
            },
        )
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
                        onClick = { callbacks.onPickSubtitle(item) },
                    )
                }
            }
        }
        SheetSectionLabel("字幕偏移", Icons.Rounded.Tune)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatOffset(state.subtitleOffsetMs),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = callbacks.onOffsetReset) { Text("重置") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { callbacks.onOffsetDelta(-1000L) }, label = { Text("-1s") })
            AssistChip(onClick = { callbacks.onOffsetDelta(-100L) }, label = { Text("-100ms") })
            AssistChip(onClick = { callbacks.onOffsetDelta(100L) }, label = { Text("+100ms") })
            AssistChip(onClick = { callbacks.onOffsetDelta(1000L) }, label = { Text("+1s") })
        }
        SheetSectionLabel("字号", Icons.Rounded.FormatSize)
        // MD3 Expressive 分段按钮：小/中/大 三档单选，首尾段自动圆角收口
        val textSizeOptions = listOf(22f to "小", 24f to "中", 26f to "大")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            textSizeOptions.forEachIndexed { i, [size, label] ->
                SegmentedButton(
                    selected = state.subtitleStyle.textSizeSp == size,
                    onClick = {
                        callbacks.onSubtitleStyle(state.subtitleStyle.copy(textSizeSp = size))
                    },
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
            ).forEach { [color, label] ->
                FilterChip(
                    selected = state.subtitleStyle.textColor == color,
                    onClick = {
                        callbacks.onSubtitleStyle(state.subtitleStyle.copy(textColor = color))
                    },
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
                onClick = {
                    callbacks.onSubtitleStyle(state.subtitleStyle.copy(isBold = !state.subtitleStyle.isBold))
                },
                shapes = chipShapes,
                label = { Text("加粗") },
            )
            FilterChip(
                selected = state.subtitleStyle.backgroundColor != android.graphics.Color.TRANSPARENT,
                onClick = {
                    callbacks.onSubtitleStyle(
                        state.subtitleStyle.copy(
                            backgroundColor = if (state.subtitleStyle.backgroundColor == android.graphics.Color.TRANSPARENT) 0x80000000.toInt() else android.graphics.Color.TRANSPARENT
                        )
                    )
                },
                shapes = chipShapes,
                label = { Text("字幕背景") },
            )
        }
    }
}

// ============================ 列表 ============================

/** 选集网格：自适应列数（手机单列、横屏/平板/折叠屏双列），listVersion 驱动重组合（videoList 非快照状态） */
@Composable
private fun EpisodeList(
    episodes: List<VideoBean>,
    selectedIndex: Int,
    listVersion: Int,
    onPick: (Int) -> Unit,
) {
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)
    )
    LaunchedEffect(listVersion, selectedIndex) {
        if (selectedIndex >= 0) gridState.scrollToItem((selectedIndex - 3).coerceAtLeast(0))
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 300.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        items(episodes.size) { i ->
            EpisodeItem(
                index = i,
                episode = episodes[i],
                selected = i == selectedIndex,
                onClick = { onPick(i) },
            )
        }
    }
}

/** 字幕列表项：名称 + 来源徽标（115网盘橙/迅雷蓝，与旧 VideoActivity SubtitleAdapter 同配色语义）+ 格式 + 时长 */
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
                        formatSubtitleDuration(item.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = theme.onMuted,
                    )
                }
            }
        }
    }
}

/** 选集卡片：集数徽标 + 名称/时长两行 + 星标，尾部播放指示 */
@Composable
private fun EpisodeItem(
    index: Int,
    episode: VideoBean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    SelectableCard(
        selected = selected,
        onClick = onClick,
        indicatorIcon = Icons.Rounded.PlayArrow,
        indicatorDescription = "正在播放",
    ) { theme ->
        TonalBadge(
            selected = selected,
            modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 30.dp),
            shape = RoundedCornerShape(percent = 50),
        ) {
            Text(
                "P${index + 1}",
                style = MaterialTheme.typography.labelLarge,
                color = tonalBadgeContentColor(selected),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    episode.name.ifEmpty { "第 ${index + 1} 集" },
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyLarge,
                    color = theme.onPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episode.isStar) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.Star,
                        contentDescription = "已星标",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            if (episode.time.isNotEmpty()) {
                Text(
                    episode.time,
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.onMuted,
                )
            }
        }
    }
}

// ============================ 共享 UI 原子 ============================

@Composable
private fun SheetColumn(content: @Composable ColumnScope.() -> Unit) {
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
private fun SheetTitle(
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
private fun SheetSectionLabel(text: String, icon: ImageVector? = null) {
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

/** 选择卡内容配色：由 [SelectableCard] 按选中态下发，内容区免写三元 */
private data class SheetCardTheme(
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
private fun SelectableCard(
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
private fun TonalBadge(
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
private fun tonalBadgeContentColor(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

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

/** 来源徽标：115网盘=橙 / 迅雷=蓝，与旧 SubtitleAdapter（item_subtitle_option）配色一致 */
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

/** 字幕颜色圆点：细描边保证白色/浅色点在浅色 chip 上仍可辨 */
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

// ============================ Expressive motion / chip 形状 ============================

/** MD3 Expressive 形状变形：选中态圆角以 spring 从圆角矩形 morph 到胶囊（Expressive 标志性 motion） */
@Composable
private fun morphingShape(selected: Boolean): Shape {
    val corner by animateDpAsState(
        targetValue = if (selected) 999.dp else 12.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "morphingShape",
    )
    return RoundedCornerShape(corner)
}

/** M3 1.5 的 FilterChip 要求显式 ChipShapes（选中/未按下的形状变形），对齐组件库默认 token 值 */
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

// ============================ 纯函数 ============================

/** 倍速量化到 0.05 步长（照抄 Mpv-infinity：杜绝 1.23234353x 之类怪值） */
private fun quantizeSpeed(value: Float): Float =
    (value.coerceIn(SPEED_MIN, SPEED_MAX) * 20).roundToInt() / 20f

private fun formatOffset(ms: Long): String = if (ms >= 0) "+${ms}ms" else "${ms}ms"

/** 字幕时长格式化：同旧 SubtitleAdapter 的 HH:MM:SS / MM:SS 口径 */
private fun formatSubtitleDuration(durationMs: Long): String {
    val totalSec = durationMs / 1000
    val sec = totalSec % 60
    val min = (totalSec / 60) % 60
    val hour = totalSec / 3600
    return if (hour > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hour, min, sec)
    } else {
        String.format(Locale.US, "%02d:%02d", min, sec)
    }
}