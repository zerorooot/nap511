package github.zerorooot.nap511.ui.screen.log

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.platform.ToastProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 日志详情核心内容展示组件 (LogDetailContent)
 *
 * 大屏独立详情面板 (LogDetailPane) 与手机端弹窗 (LogDetailDialog) 100% 复用的视图模板。
 */
@Composable
fun LogDetailContent(
    logEntry: LogEntry,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()

    Column(modifier = modifier.fillMaxWidth()) {
        // 头部行：级别徽标 + Tag + 快捷复制按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogLevelBadge(level = logEntry.level, useFullName = true)

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = logEntry.tag.ifBlank { "系统日志" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
//            IconButton(onClick = onCopy) {
//                Icon(
//                    imageVector = Icons.Default.ContentCopy,
//                    contentDescription = "复制日志",
//                    tint = MaterialTheme.colorScheme.onSurfaceVariant
//                )
//            }
        }

        // 完整时间戳展示
        if (logEntry.timestamp.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "记录时间: ${logEntry.timestamp}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Spacer(modifier = Modifier.height(10.dp))

        // 日志正文与堆栈代码块（支持手势长按拖动自由划选局部文本）
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (isDark) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            border = BorderStroke(
                0.5.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
        ) {
            SelectionContainer {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = logEntry.message,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = if (logEntry.level == LogLevel.ERROR) logEntry.level.color
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/**
 * 手机竖屏模式下的日志详情弹窗
 */
@Composable
fun LogDetailDialog(
    selectedLog: LogEntry,
    onDismiss: () -> Unit
) {
    val clipboardManager = LocalClipboard.current
    val toastProvider = LocalToastProvider.current
    val copyScope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            LogDetailContent(
                logEntry = selectedLog
            )
        },
        confirmButton = {
            TextButton(
                onClick = { copyLogToClipboard(copyScope, clipboardManager, selectedLog, toastProvider) }
            ) {
                Text("复制全部")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

/**
 * 大屏双栏常驻详情面板
 */
@Composable
fun LogDetailPane(
    selectedLog: LogEntry?,
    modifier: Modifier = Modifier
) {
    if (selectedLog == null) {
        // 未选中任何条目时的友好引导视图
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Article,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Text(
                    text = "未选中日志条目",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "点击左侧列表中的条目，在此查看完整堆栈与调用详情",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            LogDetailContent(
                logEntry = selectedLog,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ============================================================================
// 十、通用辅助工具函数（向后兼容导出）
// ============================================================================

/** 将单条结构化日志格式化并复制到系统剪切板 */
internal fun copyLogToClipboard(
    scope: CoroutineScope,
    clipboardManager: Clipboard,
    logEntry: LogEntry,
    toastProvider: ToastProvider
) {
    val text = listOf(logEntry.tag, logEntry.timestamp, logEntry.message)
        .filter { it.isNotBlank() }
        .joinToString("\n")
    // Compose Clipboard 的 setClipEntry 是挂起函数，需在协程作用域内调用
    scope.launch {
        clipboardManager.setClipEntry(ClipData.newPlainText("logs", text).toClipEntry())
    }
    toastProvider.showToast("日志已复制到剪切板")
}
