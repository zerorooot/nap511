package github.zerorooot.nap511.ui.theme.expressive

import androidx.compose.ui.graphics.Color

/**
 * 语义色 token：承载 Log 级别、星标、Captcha、开源协议等场景的语义色。
 * 取值保留改造前硬编码值，仅集中化，视觉零变化。
 */
object ExpressiveSemantic {

    // ---- Log 级别色（LogScreen LogLevel.color / bgColor / accentColor）----
    val logVerbose = Color(0xFF9E9E9E)
    val logVerboseBg = Color(0x1F9E9E9E)
    val logDebug = Color(0xFF0288D1)
    val logDebugBg = Color(0x1F0288D1)
    val logInfo = Color(0xFF388E3C)
    val logInfoBg = Color(0x1F388E3C)
    val logWarn = Color(0xFFF57C00)
    val logWarnBg = Color(0x1FF57C00)
    val logError = Color(0xFFD32F2F)
    val logErrorBg = Color(0x1FD32F2F)
    val logUnknown = Color(0xFF757575)
    val logUnknownBg = Color(0x1F757575)

    // ---- Log 级别 Accent 指示条色 ----
    val logAccentError = Color(0xFFE53935)
    val logAccentWarn = Color(0xFFFFA726)
    val logAccentInfo = Color(0xFF4CAF50)
    val logAccentDebug = Color(0xFF03A9F4)
    val logAccentVerbose = Color(0xFF9E9E9E)
    val logAccentUnknown = Color(0xFF757575)

    // ---- Log 卡片容器色（WARN 专用深浅色，LogScreen getCardContainerColor）----
    val logWarnContainerDark = Color(0xFF4E2A00)
    val logWarnContainerLight = Color(0xFFFFF3E0)

    // ---- Log FilterChip WARN 色（LogScreen:893/898；Dark 与 logWarnContainerDark 同值、Light 与 licenseWarmOrangeBg 同值，属有意分场景独立 token）----
    val logWarnChipContainerDark = Color(0xFF4E2A00)
    val logWarnChipContainerLight = Color(0xFFFFE0B2)
    val logWarnChipLabelDark = Color(0xFFFFCC80)
    val logWarnChipLabelLight = Color(0xFFE65100)

    // ---- 星标金（VideoActivity View 系统豁免色，MaterialTheme 对其无效，保留硬编码来源；预留 token）----
    val starGold = Color(0xFFFFD700)
    val starInactive = Color(0xFFE0E0E0)

    // ---- 星标徽标金（BaseCellItem/ImageCellItem 星标 tint，与 starGold 不同值，保留现值）----
    val starBadgeGold = Color(0xFFFFB300)

    // ---- Captcha 色 ----
    val captchaBackground = Color(0xFFF8F8F8)
    val captchaSelected = Color(0xFFE3F2FD)

    // ---- 开源协议暖橙 ----
    val licenseWarmOrangeBg = Color(0xFFFFE0B2)
    val licenseWarmOrangeFg = Color(0xFFE65100)

    // ---- 字幕面板激活色（SubtitlePanelController View 系统豁免色，保留硬编码来源；预留 token）----
    val subtitleActive = Color(0xFF42A5F5)
}