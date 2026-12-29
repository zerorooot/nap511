package github.zerorooot.nap511.ui.screen.log

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.theme.expressive.ExpressiveSemantic

// ============================================================================
// 一、日志级别枚举与视觉样式扩展
// ============================================================================

/**
 * 日志级别枚举
 *
 * @property code 级别简写单字符（如 V, D, I, W, E）
 * @property label 级别完整名称（如 Verbose, Debug, Info, Warn, Error）
 * @property color 级别主题前景色（用于药丸徽章文字、左侧 Accent 指示条等）
 * @property bgColor 级别药丸徽章的半透明背景色
 */
enum class LogLevel(
    val code: String,
    val label: String,
    val color: Color,
    val bgColor: Color
) {
    VERBOSE("V", "Verbose", ExpressiveSemantic.logVerbose, ExpressiveSemantic.logVerboseBg),
    DEBUG("D", "Debug", ExpressiveSemantic.logDebug, ExpressiveSemantic.logDebugBg),
    INFO("I", "Info", ExpressiveSemantic.logInfo, ExpressiveSemantic.logInfoBg),
    WARN("W", "Warn", ExpressiveSemantic.logWarn, ExpressiveSemantic.logWarnBg),
    ERROR("E", "Error", ExpressiveSemantic.logError, ExpressiveSemantic.logErrorBg),
    UNKNOWN("?", "其他", ExpressiveSemantic.logUnknown, ExpressiveSemantic.logUnknownBg);

    companion object {
        /** 根据单字符代码安全解析为对应的 [LogLevel]，未匹配时回退为 [UNKNOWN] */
        fun fromCode(code: String): LogLevel {
            return entries.find { it.code.equals(code, ignoreCase = true) } ?: UNKNOWN
        }
    }
}

/** 对应级别的左边缘 Accent 强调指示条颜色 */
val LogLevel.accentColor: Color
    get() = when (this) {
        LogLevel.ERROR -> ExpressiveSemantic.logAccentError
        LogLevel.WARN -> ExpressiveSemantic.logAccentWarn
        LogLevel.INFO -> ExpressiveSemantic.logAccentInfo
        LogLevel.DEBUG -> ExpressiveSemantic.logAccentDebug
        LogLevel.VERBOSE -> ExpressiveSemantic.logAccentVerbose
        LogLevel.UNKNOWN -> ExpressiveSemantic.logAccentUnknown
    }

/** 根据深浅色模式与选中状态，获取日志卡片背景容器颜色 */
@Composable
fun LogLevel.getCardContainerColor(isSearchActive: Boolean, isPaneSelected: Boolean): Color {
    val isDark = isSystemInDarkTheme()
    return when {
        isSearchActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.45f else 0.35f)
        isPaneSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.25f)
        this == LogLevel.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isDark) 0.22f else 0.15f)
        this == LogLevel.WARN -> (if (isDark) ExpressiveSemantic.logWarnContainerDark else ExpressiveSemantic.logWarnContainerLight).copy(
            alpha = if (isDark) 0.3f else 0.5f
        )

        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.35f else 0.3f)
    }
}

/** 根据状态获取日志卡片边框样式 */
@Composable
fun LogLevel.getCardBorder(isSearchActive: Boolean, isPaneSelected: Boolean): BorderStroke {
    return when {
        isSearchActive -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        isPaneSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
        this == LogLevel.ERROR -> BorderStroke(
            0.8.dp,
            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
        )

        this == LogLevel.WARN -> BorderStroke(
            0.8.dp,
            ExpressiveSemantic.logAccentWarn.copy(alpha = 0.4f)
        )

        else -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    }
}
