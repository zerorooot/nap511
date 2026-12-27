package github.zerorooot.nap511.ui.screen.video

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ChipShapes
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.R
import kotlin.math.roundToInt
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState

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
private val SPEED_PRESETS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
private const val SPEED_MIN = 0.5f
private const val SPEED_MAX = 3f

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
    aspectIndex: Int
) {
    // 首次打开字幕 Sheet 触发搜索（旧抽屉同语义，VideoDrawerController:160-166）
    LaunchedEffect(sheet) {
        if (sheet == VideoSheet.SUBTITLE) callbacks.onSubtitleSearch("")
    }
    when (sheet) {
        null -> Unit
        // 倍速 Sheet 参考 Mpv-infinity PlaybackSpeedSheet：大字当前值 + 滑杆 + 预设 chips
        VideoSheet.SPEED -> VideoSheetScaffold(onDismiss) {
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
                // 滑杆量化 0.05 步长（照抄 Mpv-infinity：拖动中预览量化值，杜绝 1.23234353x）
                // 新版 Slider 以 SliderState 承载滑块位置（同 MusicPlayerComponents.PlaybackProgress 模式）：
                // 拖动时先写回 state 再回调 onSpeed；预设 chips/± 按钮等外部变更单向同步滑块位置。
                val speedSliderState = rememberSliderState(value = speed, trackRange = SPEED_MIN..SPEED_MAX)
                LaunchedEffect(speed) { speedSliderState.value = speed }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        callbacks.onSpeed(((speed - 0.05f).coerceAtLeast(SPEED_MIN) * 20)
                            .roundToInt() / 20f)
                    }) {
                        Icon(Icons.Rounded.Remove, "减速")
                    }
                    Slider(
                        state = speedSliderState,
                        onValueChange = { v ->
                            val quantized = (v.coerceIn(SPEED_MIN, SPEED_MAX) * 20)
                                .roundToInt() / 20f
                            speedSliderState.value = quantized
                            callbacks.onSpeed(quantized)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        callbacks.onSpeed(((speed + 0.05f).coerceAtMost(SPEED_MAX) * 20)
                            .roundToInt() / 20f)
                    }) {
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
                            onClick = { callbacks.onSpeed(v) },
                            shapes = chipShapes,
                            label = { Text(formatSpeed(v)) },
                        )
                    }
                }
            }
        }

        // 画面比例：FilterChip 流式排布，选中态高亮（aspectIndex 与页面徽标同源）
        VideoSheet.SCALE -> VideoSheetScaffold(onDismiss) {
            SheetColumn {
                SheetTitle("画面比例")
                val chipShapes = rememberChipShapes()
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ASPECT_NAMES.forEachIndexed { i, name ->
                        FilterChip(
                            selected = aspectIndex == i,
                            onClick = { callbacks.onAspect(i) },
                            shapes = chipShapes,
                            label = { Text(name) },
                        )
                    }
                }
            }
        }

        // 循环模式：单选语义 → RadioButton 列表
        VideoSheet.REPEAT -> VideoSheetScaffold(onDismiss) {
            SheetColumn {
                SheetTitle("循环模式")
                val modes = stringArrayResource(R.array.videoRepeatMode).toList()
                modes.forEach { mode ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable { callbacks.onRepeat(mode) }
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            mode,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (mode == repeatMode) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        RadioButton(
                            selected = mode == repeatMode,
                            onClick = { callbacks.onRepeat(mode) },
                        )
                    }
                }
            }
        }

        VideoSheet.SUBTITLE -> VideoSheetScaffold(onDismiss) {
            SubtitleSheetBody(state, callbacks)
        }

        // 更多面板只留选集（循环/倍速/比例快捷键与页面按钮重复，已删）
        VideoSheet.MORE -> VideoSheetScaffold(onDismiss) {
            Column(Modifier.fillMaxWidth()) {
                // 头部：标题 + 总集数，与列表拉开层级
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "选集",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "共 ${episodes.size} 集",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                EpisodeList(episodes, state.fileBeanIndex, episodeListVersion, callbacks.onPickEpisode)
            }
        }
    }
}

@Composable
private fun SheetColumn(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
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

/** Sheet 标题：与内容区拉开层级（ModalBottomSheet 自带拖柄，此处补文字标题） */
@Composable
private fun SheetTitle(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** 分组小标签：labelMedium + 弱化色，作为组间留白 */
@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 纵排列表项（选集/字幕列表共用）：选中态 secondaryContainer 底 + 尾部对勾，语义上报 selected */
@Composable
private fun SheetOption(
    text: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else Color.Transparent,
                MaterialTheme.shapes.extraSmall,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                selected -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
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

private fun formatOffset(ms: Long): String =
    if (ms >= 0) "+${ms}ms" else "${ms}ms"

/** 选集列表：自适应网格（手机单列、横屏/平板/折叠屏双列），episodeListVersion 驱动重组合 */
@Composable
private fun EpisodeList(
    episodes: List<VideoBean>,
    selectedIndex: Int,
    version: Int,
    onPick: (Int) -> Unit,
) {
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)
    )
    LaunchedEffect(version, selectedIndex) {
        if (selectedIndex >= 0) gridState.scrollToItem((selectedIndex - 3).coerceAtLeast(0))
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 300.dp),
        modifier = Modifier.fillMaxWidth().height(360.dp),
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

/**
 * 选集卡片：集数徽标 + 名称/时长两行 + 星标，选中项高亮并带播放指示。
 * 替代旧 buildEpisodeTitles 的拼接串（"P1 12:30 名称"），信息分层更清晰。
 */
@Composable
private fun EpisodeItem(
    index: Int,
    episode: VideoBean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val onContainerColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .background(containerColor, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 集数徽标：P1/P2…，选中态换成 primaryContainer 强调
        Box(
            Modifier
                .defaultMinSize(minWidth = 44.dp, minHeight = 30.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHighest
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "P${index + 1}",
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    episode.name.ifEmpty { "第 ${index + 1} 集" },
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyLarge,
                    color = onContainerColor,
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
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "正在播放",
                modifier = Modifier.size(20.dp),
                tint = onContainerColor,
            )
        }
    }
}

/** 字幕 Sheet：搜索 + 列表 + 偏移 + 样式（自写 Compose 列表项） */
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
            trailingIcon = {
                IconButton(onClick = { if (keyword.isNotBlank()) callbacks.onSubtitleSearch(keyword.trim()) }) {
                    Icon(Icons.Rounded.Search, "搜索")
                }
            },
        )
        when {
            state.isSubtitleLoading -> Row(
                Modifier.fillMaxWidth().padding(vertical = 20.dp),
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
                Modifier.fillMaxWidth().padding(vertical = 28.dp),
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
                modifier = Modifier.fillMaxWidth().height(220.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(state.subtitles.size) { i ->
                    val item = state.subtitles[i]
                    SheetOption(
                        item.simpleName,
                        selected = state.selectedSubtitle?.id == item.id,
                        onClick = { callbacks.onPickSubtitle(item) },
                    )
                }
            }
        }
        SheetSectionLabel("字幕偏移")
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
        SheetSectionLabel("字号")
        val chipShapes = rememberChipShapes()
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(22f to "小", 24f to "中", 26f to "大").forEach { [size, label] ->
                FilterChip(
                    selected = state.subtitleStyle.textSizeSp == size,
                    onClick = {
                        callbacks.onSubtitleStyle(state.subtitleStyle.copy(textSizeSp = size))
                    },
                    shapes = chipShapes,
                    label = { Text(label) },
                )
            }
        }
        SheetSectionLabel("颜色")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                android.graphics.Color.WHITE to "白",
                android.graphics.Color.YELLOW to "黄",
                android.graphics.Color.GREEN to "绿",
                android.graphics.Color.CYAN to "青",
            )
                .forEach { [color, label] ->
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
                            backgroundColor = if (state.subtitleStyle.backgroundColor == android.graphics.Color.TRANSPARENT)
                                0x80000000.toInt() else android.graphics.Color.TRANSPARENT
                        )
                    )
                },
                shapes = chipShapes,
                label = { Text("字幕背景") },
            )
        }
    }
}