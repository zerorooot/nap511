package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.model.VideoBean

/** 选集：标题 + 总集数头部，自适应网格列表 */
@Composable
internal fun EpisodeSheetBody(
    episodes: List<VideoBean>,
    selectedIndex: Int,
    listVersion: Int,
    onPick: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        // 与 SheetColumn 的 vertical = 8dp 同节奏：旧版标题贴顶，与其它四个 Sheet 不一致
        SheetTitle(
            "选集",
            trailing = "共 ${episodes.size} 集",
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
        )
        EpisodeList(episodes, selectedIndex, listVersion, onPick)
    }
}

/** 选集网格：恒单列（用户要求；平板下变长需滚动），listVersion 驱动重组合 */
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
    Box(Modifier.fillMaxWidth()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(1),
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
        // 顶部渐隐：只在**已向下滚动**时出现。无条件加会把停在顶部时的第一行也洗淡，
        // 所以拿 canScrollBackward 做门控（读它会随滚动重组，代价是一个小 Box 的增删）
        if (gridState.canScrollBackward) {
            val container = MaterialTheme.colorScheme.surfaceContainerHigh
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(container, container.copy(alpha = 0f)),
                        ),
                    ),
            )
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