package github.zerorooot.nap511.ui.screen.log

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.zerorooot.nap511.ui.theme.expressive.ExpressiveSemantic
import github.zerorooot.nap511.util.LogSearchMatch
import github.zerorooot.nap511.util.buildSearchHighlightedText

/**
 * 统一日志级别药丸徽标组件
 *
 * @param level 级别枚举
 * @param useFullName 是否展示全拼（如 "Debug"），默认为 false 仅展示单字符（如 "D"）
 */
@Composable
fun LogLevelBadge(
    level: LogLevel,
    modifier: Modifier = Modifier,
    useFullName: Boolean = false
) {
    Box(
        modifier = modifier
            .background(
                color = level.bgColor,
                shape = MaterialTheme.shapes.extraSmall
            )
            .padding(
                horizontal = if (useFullName) 6.dp else 5.dp,
                vertical = if (useFullName) 2.dp else 1.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (useFullName) level.label else level.code,
            fontSize = if (useFullName) 11.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = level.color
        )
    }
}

// ============================================================================
// 六、单条日志卡片渲染 (LogItemRow)
// ============================================================================

/**
 * 单条日志卡片渲染组件
 */
@Composable
fun LogItemRow(
    logEntry: LogEntry,
    logIndex: Int = 0,
    searchQuery: String = "",
    searchMatches: List<LogSearchMatch> = emptyList(),
    currentMatchIndex: Int = 0,
    isSelectedInDualPane: Boolean = false,
    onRowClick: (LogEntry) -> Unit = {},
    onLongClick: (LogEntry) -> Unit
) {
    val matchesForThisLog = remember(searchMatches, logIndex) {
        if (searchQuery.isBlank()) emptyList() else searchMatches.filter { it.itemIndex == logIndex }
    }

    val isActiveLogEntry = remember(searchMatches, currentMatchIndex, logIndex) {
        searchQuery.isNotBlank() && searchMatches.getOrNull(currentMatchIndex)?.itemIndex == logIndex
    }

    // 精炼时间戳计算：搜索匹配了日期时展示完整日期，日常查看时默认展示紧凑时间 (HH:mm:ss.SSS)
    val displayTimestamp = remember(logEntry.timestamp, searchQuery) {
        val datePart =
            if (logEntry.timestamp.contains(" ")) logEntry.timestamp.substringBefore(" ") else ""
        if (searchQuery.isNotBlank() && datePart.contains(searchQuery, ignoreCase = true)) {
            logEntry.timestamp
        } else if (logEntry.timestamp.contains(" ")) {
            logEntry.timestamp.substringAfter(" ")
        } else {
            logEntry.timestamp
        }
    }

    // 搜索高亮：时间戳
    val annotatedTimestamp = remember(
        displayTimestamp,
        logEntry.raw,
        searchQuery,
        matchesForThisLog,
        currentMatchIndex
    ) {
        val tsStartInRaw = logEntry.raw.indexOf(displayTimestamp)
        buildSearchHighlightedText(
            text = displayTimestamp,
            searchQuery = searchQuery,
            matches = matchesForThisLog,
            textStartInRaw = tsStartInRaw,
            currentMatchIndex = currentMatchIndex
        )
    }

    // 搜索高亮：消息主体
    val annotatedMessage = remember(
        logEntry.message,
        logEntry.raw,
        searchQuery,
        matchesForThisLog,
        currentMatchIndex
    ) {
        val msgStartInRaw =
            if (logEntry.timestamp.isEmpty()) 0 else logEntry.raw.lastIndexOf(logEntry.message)
                .coerceAtLeast(0)
        buildSearchHighlightedText(
            text = logEntry.message,
            searchQuery = searchQuery,
            matches = matchesForThisLog,
            textStartInRaw = msgStartInRaw,
            currentMatchIndex = currentMatchIndex
        )
    }

    val cardBg = logEntry.level.getCardContainerColor(isActiveLogEntry, isSelectedInDualPane)
    val border = logEntry.level.getCardBorder(isActiveLogEntry, isSelectedInDualPane)
    val accentColor = logEntry.level.accentColor

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cardBg,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onRowClick(logEntry) },
                onLongClick = { onLongClick(logEntry) }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val barWidth = 3.5.dp.toPx()
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset.Zero,
                        size = Size(barWidth, size.height),
                        cornerRadius = CornerRadius(barWidth / 2, barWidth / 2)
                    )
                }
                .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header 行：Badge + Tag + Timestamp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LogLevelBadge(level = logEntry.level)

                    if (logEntry.tag.isNotBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = logEntry.tag,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    if (displayTimestamp.isNotBlank()) {
                        Text(
                            text = annotatedTimestamp,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(5.dp))

                // 日志消息正文（列表项最多展示 4 行，超长时显示省略号以保持卡片紧凑整洁；点击卡片可查看完整堆栈与调用详情）
                Text(
                    text = annotatedMessage,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 17.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    color = if (logEntry.level == LogLevel.ERROR) logEntry.level.color
                    else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

// ============================================================================
// 七、空状态与过滤条组件
// ============================================================================

/**
 * 顶部水平可滚动的日志级别筛选 Chip 条
 */
@Composable
fun LogFilterChipBar(
    totalCount: Int,
    levelCounts: Map<LogLevel, Int>,
    selectedLevel: LogLevel?,
    onSelectLevel: (LogLevel?) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val levels = listOf(
        null,
        LogLevel.ERROR,
        LogLevel.WARN,
        LogLevel.INFO,
        LogLevel.DEBUG,
        LogLevel.VERBOSE
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        levels.forEach { level ->
            val isSelected = (selectedLevel == level)
            val count = if (level == null) totalCount else (levelCounts[level] ?: 0)
            val label = level?.label ?: "全部"

            FilterChip(
                selected = isSelected,
                onClick = {
                    if (isSelected && level != null) {
                        onSelectLevel(null)
                    } else {
                        onSelectLevel(level)
                    }
                },
                label = {
                    Text(
                        text = "$label $count",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                },
                leadingIcon = if (level != null && !isSelected) {
                    {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(level.color, CircleShape)
                        )
                    }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = when (level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.errorContainer
                        LogLevel.WARN -> if (isDark) ExpressiveSemantic.logWarnChipContainerDark else ExpressiveSemantic.logWarnChipContainerLight
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    },
                    selectedLabelColor = when (level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                        LogLevel.WARN -> if (isDark) ExpressiveSemantic.logWarnChipLabelDark else ExpressiveSemantic.logWarnChipLabelLight
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                ),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.height(32.dp)
            )
        }
    }
}

/**
 * 质感空状态引导视图
 */
@Composable
fun LogEmptyState(
    hasFilter: Boolean,
    onClearFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Article,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (hasFilter) "该级别下暂无日志" else "暂无日志记录",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (hasFilter) "可点击下方按钮或上方筛选条查看全部日志" else "应用运行产生的系统与网络日志将在此实时显示",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                textAlign = TextAlign.Center
            )
            if (hasFilter) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onClearFilter) {
                    Text("查看全部日志")
                }
            }
        }
    }
}
