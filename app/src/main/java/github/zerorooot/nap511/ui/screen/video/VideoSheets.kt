package github.zerorooot.nap511.ui.screen.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.zerorooot.nap511.R
import kotlin.math.roundToInt
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState

/** 面板单状态机（一次仅开一个） */
enum class VideoSheet { EPISODE, SPEED, SCALE, SUBTITLE, REPEAT, MORE }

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
    val onOpenSheet: (VideoSheet) -> Unit,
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
    episodeTitles: List<String>,
    episodeListVersion: Int,
    repeatMode: String,
    speed: Float,
    durationMs: Long,
) {
    // 首次打开字幕 Sheet 触发搜索（旧抽屉同语义，VideoDrawerController:160-166）
    LaunchedEffect(sheet) {
        if (sheet == VideoSheet.SUBTITLE) callbacks.onSubtitleSearch("")
    }
    when (sheet) {
        null -> Unit
        VideoSheet.EPISODE -> VideoSheetScaffold(onDismiss) {
            EpisodeList(episodeTitles, state.fileBeanIndex, episodeListVersion, callbacks.onPickEpisode)
        }

        // 倍速 Sheet 参考 Mpv-infinity PlaybackSpeedSheet：大字当前值 + 滑杆 + 预设 chips
        VideoSheet.SPEED -> VideoSheetScaffold(onDismiss) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "播放速度",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    formatSpeed(speed),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                // 滑杆量化 0.05 步长（照抄 Mpv-infinity：拖动中预览量化值，杜绝 1.23234353x）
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
                        value = speed,
                        onValueChange = { v ->
                            callbacks.onSpeed((v.coerceIn(SPEED_MIN, SPEED_MAX) * 20)
                                .roundToInt() / 20f)
                        },
                        valueRange = SPEED_MIN..SPEED_MAX,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        callbacks.onSpeed(((speed + 0.05f).coerceAtMost(SPEED_MAX) * 20)
                            .roundToInt() / 20f)
                    }) {
                        Icon(Icons.Rounded.Add, "加速")
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SPEED_PRESETS.forEach { v ->
                        SheetOption(formatSpeed(v), fill = false, selected = speed == v) {
                            callbacks.onSpeed(v)
                        }
                    }
                }
            }
        }

        VideoSheet.SCALE -> VideoSheetScaffold(onDismiss) {
            SheetColumn {
                ASPECT_NAMES.forEachIndexed { i, name ->
                    SheetOption(name) { callbacks.onAspect(i) }
                }
            }
        }

        VideoSheet.REPEAT -> VideoSheetScaffold(onDismiss) {
            val modes = stringArrayResource(R.array.videoRepeatMode).toList()
            SheetColumn {
                modes.forEach { mode ->
                    SheetOption(mode, selected = mode == repeatMode) { callbacks.onRepeat(mode) }
                }
            }
        }

        VideoSheet.SUBTITLE -> VideoSheetScaffold(onDismiss) {
            SubtitleSheetBody(state, callbacks)
        }

        // 更多面板只留选集（循环/倍速/比例快捷键与页面按钮重复，已删）
        VideoSheet.MORE -> VideoSheetScaffold(onDismiss) {
            EpisodeList(episodeTitles, state.fileBeanIndex, episodeListVersion, callbacks.onPickEpisode)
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
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/** 分组小标签（参考旧抽屉「字号:」等分区语义） */
@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
    )
}

@Composable
private fun SheetOption(
    text: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    /** 纵排列表项撑满整行；横排 chips 传 false 包内容宽度（fillMaxWidth 在 Row 里会互挤溢出） */
    fill: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else Color.Transparent,
                MaterialTheme.shapes.small,
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                selected -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(end = 8.dp),
        )
    }
}

/** 选集列表：episodeListVersion 驱动重组合（videoList 非快照状态） */
@Composable
private fun EpisodeList(
    titles: List<String>,
    selectedIndex: Int,
    version: Int,
    onPick: (Int) -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)
    )
    LaunchedEffect(version, selectedIndex) {
        if (selectedIndex >= 0) listState.scrollToItem((selectedIndex - 3).coerceAtLeast(0))
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().height(360.dp)) {
        items(titles.size) { i ->
            SheetOption(
                titles[i],
                selected = i == selectedIndex,
                onClick = { onPick(i) },
            )
        }
    }
}

/** 字幕 Sheet：搜索 + 列表 + 偏移 + 样式（自写 Compose 列表项） */
@Composable
private fun SubtitleSheetBody(state: VideoUiState, callbacks: SheetCallbacks) {
    var keyword by rememberSaveable { mutableStateOf(state.defaultSearchKeyword) }
    SheetColumn {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("搜索字幕...") },
            )
            Button(onClick = { if (keyword.isNotBlank()) callbacks.onSubtitleSearch(keyword.trim()) }) {
                Text("搜索")
            }
        }
        if (state.isSubtitleLoading) {
            Text("正在搜索获取字幕...", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (state.subtitles.isEmpty()) {
            Text(
                "'${state.defaultSearchKeyword}'未找到相关字幕，请尝试换别的关键字重新搜索",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().height(220.dp)) {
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "偏移: ${state.subtitleOffsetMs}ms",
                color = MaterialTheme.colorScheme.onSurface,
            )
            Button(onClick = { callbacks.onOffsetDelta(-1000L) }) { Text("-1s") }
            Button(onClick = { callbacks.onOffsetDelta(-100L) }) { Text("-100ms") }
            Button(onClick = { callbacks.onOffsetDelta(100L) }) { Text("+100ms") }
            Button(onClick = { callbacks.onOffsetDelta(1000L) }) { Text("+1s") }
            Button(onClick = callbacks.onOffsetReset) { Text("重置") }
        }
        SheetSectionLabel("字号")
        val style = state.subtitleStyle
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(22f to "小", 24f to "中", 26f to "大").forEach { (size, label) ->
                SheetOption(label, fill = false, selected = style.textSizeSp == size) {
                    callbacks.onSubtitleStyle(style.copy(textSizeSp = size))
                }
            }
        }
        SheetSectionLabel("颜色")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                android.graphics.Color.WHITE to "白",
                android.graphics.Color.YELLOW to "黄",
                android.graphics.Color.GREEN to "绿",
                android.graphics.Color.CYAN to "青",
            )
                .forEach { (color, label) ->
                    SheetOption(label, fill = false, selected = style.textColor == color) {
                        callbacks.onSubtitleStyle(style.copy(textColor = color))
                    }
                }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetOption(
                "加粗", fill = false, selected = style.isBold,
            ) {
                callbacks.onSubtitleStyle(style.copy(isBold = !style.isBold))
            }
            SheetOption(
                if (style.backgroundColor == android.graphics.Color.TRANSPARENT) "背景" else "背景·开",
                fill = false,
                selected = style.backgroundColor != android.graphics.Color.TRANSPARENT,
            ) {
                callbacks.onSubtitleStyle(
                    style.copy(
                        backgroundColor = if (style.backgroundColor == android.graphics.Color.TRANSPARENT)
                            0x80000000.toInt() else android.graphics.Color.TRANSPARENT
                    )
                )
            }
        }
    }
}
