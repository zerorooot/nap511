package github.zerorooot.nap511.ui.screen.log

import androidx.compose.runtime.Immutable
import github.zerorooot.nap511.util.LogSearchMatch
import java.util.UUID

// ============================================================================
// 二、日志数据模型与搜索匹配模型
// ============================================================================

/**
 * 结构化日志实体类
 *
 * @property raw 原始单行日志完整文本
 * @property timestamp 完整时间戳
 * @property tag 日志标签/模块名（已过滤内部 -XLOG 后缀）
 * @property level 日志级别枚举
 * @property message 日志消息主体或异常堆栈内容
 * @property uuid 唯一标识符，用作 LazyColumn 的稳定渲染 key
 */
data class LogEntry(
    val raw: String,
    val timestamp: String = "",
    val tag: String = "",
    val level: LogLevel = LogLevel.UNKNOWN,
    val message: String = raw,
    val uuid: String = UUID.randomUUID().toString()
)

/**
 * 日志模块不可变 UI 状态载体 (LogUiState)
 *
 * @property logs 全量解析后的结构化日志条目
 * @property filteredLogs 经过级别过滤后的展示日志条目
 * @property levelCounts 各级别的统计数量映射
 * @property selectedLevelFilter 当前选中的日志级别过滤条件，为 null 表示全部
 * @property selectedLogForDetail 详情面板或弹窗当前选中的日志条目
 * @property isAutoScrollEnabled 是否开启自动滚动到底部
 * @property isSearchOpen 是否展开搜索顶栏
 * @property searchQuery 当前搜索关键字
 * @property searchMatches 搜索匹配项集合
 * @property currentMatchIndex 当前选中的匹配项索引
 * @property isLoading 是否正在异步加载/刷新
 */
@Immutable
data class LogUiState(
    val logs: List<LogEntry> = emptyList(),
    val filteredLogs: List<LogEntry> = emptyList(),
    val levelCounts: Map<LogLevel, Int> = emptyMap(),
    val selectedLevelFilter: LogLevel? = null,
    val selectedLogForDetail: LogEntry? = null,
    val isAutoScrollEnabled: Boolean = true,
    val isSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val searchMatches: List<LogSearchMatch> = emptyList(),
    val currentMatchIndex: Int = 0,
    val isLoading: Boolean = false
)

/**
 * 日志页面纯 UI 交互动作集合 (LogScreenActions)
 *
 * 聚合所有用户操作事件，避免 Composable 函数参数过度膨胀。
 */
@Immutable
data class LogScreenActions(
    val onSelectLevel: (LogLevel?) -> Unit,
    val onSelectLog: (LogEntry) -> Unit,
    val onCopyLog: (LogEntry) -> Unit,
    val onClearFilter: () -> Unit,
    val onSearchToggle: (Boolean) -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onPrevMatch: () -> Unit,
    val onNextMatch: () -> Unit,
    val onNavigateMatch: (Int) -> Unit = {},
    val onAutoScrollChange: (Boolean) -> Unit,
    val onScrollToTop: () -> Unit,
    val onScrollToBottom: () -> Unit,
    val onExportLog: () -> Unit,
    val onClearLog: () -> Unit,
    val onRefreshLog: () -> Unit,
    val onDismissDetail: () -> Unit,
    val onDrawerClick: () -> Unit
)
