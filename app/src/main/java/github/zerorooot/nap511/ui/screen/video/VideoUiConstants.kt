package github.zerorooot.nap511.ui.screen.video

import androidx.compose.ui.graphics.Color

/**
 * 视频页 UI 常量：色值与时长收口，避免魔法值散落各文件。
 * 色值按透明度语义命名（与旧硬编码值一一对应，等价重构）。
 */
object VideoUiColors {
    /** 40% 白：胶囊底/缓冲条/禁用前景 */
    val WHITE_40 = Color(0x66FFFFFF)

    /** 20% 白：禁用底/进度轨 */
    val WHITE_20 = Color(0x33FFFFFF)

    /** 60% 黑：手势反馈 toast 底 */
    val BLACK_60 = Color(0x99000000)

    /** 青 accent：充电指示/撤回等操作强调 */
    val ACCENT = Color(0xFF80CBC4)

    /** 80% 白：电量胶囊文字 */
    val WHITE_80 = Color(0xCCFFFFFF)

    /** 40% 黑：电量胶囊底 */
    val BLACK_40 = Color(0x66000000)
}

object VideoTiming {
    /** 控制层自动隐藏窗口 */
    const val CONTROLS_AUTO_HIDE_MS = 3500L

    /** 手势反馈（toast/细条）保持时长 */
    const val FEEDBACK_HOLD_MS = 1000L

    /** X 关闭悬浮窗后延迟复查前台的宽限 */
    const val PIP_DISMISS_GRACE_MS = 400L
}
