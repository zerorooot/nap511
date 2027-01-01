package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 视频页浮层语义 token。
 *
 * 视频控制层叠在画面上，与常规页面相反：背景明暗不可控、且需要「压暗内容」
 * 而非「呈现内容」。因此这里不套 surface/onSurface（浅色主题下会得到浅灰底浅灰字，
 * 在视频上完全不可读），而是以 scrim 为基的**反相浮层**语言。
 *
 * token 按**角色**命名而非按透明度命名（不用 WHITE_40/BLACK_60 这类「色值袋」）：
 * 调用点只表达意图（控件底/禁用底/浮层底），取值由主题统一定义。
 */
class VideoOverlayColors internal constructor(
    /** 常规控件底：按钮/胶囊的半透明底 */
    val controlContainer: Color,
    /**
     * 控件底描边（深色）：给圆钮一个**不依赖自身亮度**的轮廓。
     *
     * [controlContainer] 是白色半透明，打在亮画面（雪景/白墙）上几乎不可见；
     * 而整个浮层的前景是白色，亮画面上白字白图必然弱对比。加深色描边后，
     * 圆面至少有个可辨边界；而暗画面上深色描边自身不可见，不引入额外噪声。
     */
    val controlBorder: Color,
    /** 禁用控件底：比常规再淡一档，与常规底保持可辨层级差 */
    val controlContainerDisabled: Color,
    /** 手势浮层底：音量/亮度竖 pill 等更大的浮层，比控件底更实以脱离画面 */
    val gestureContainer: Color,
    /**
     * 小标签底（徽标/角标）：比 [gestureContainer] 再淡一档。
     *
     * 徽标是「贴在控件上的附加信息」，底色只需脱离画面即可，不必像手势 pill 那么实。
     * **不得**改成与 [controlContainer] 同色系的浅色：雪景/白墙这类亮画面上
     * 浅底 + 浅字会直接消失（已渲染验证），而深底在亮画面上反而最清晰。
     */
    val badgeContainer: Color,
    /**
     * 徽标描边：把徽标与控件底缝合。
     *
     * 徽标的「贴纸感」根源不是深/浅对立，而是它与圆钮底之间**没有过渡**——
     * 一块纯深直接浮在浅灰圆上像贴了张纸。一圈极淡前景色描边即可消除，
     * 且不牺牲深底的可读性底线。
     */
    val badgeBorder: Color,
    /** 前景主色：图标/主文字 */
    val content: Color,
    /** 前景次色：增量值、时间码等次级信息 */
    val contentMuted: Color,
    /** 前景禁用色：禁用态图标 */
    val contentDisabled: Color,
    /** 进度轨底：缓冲条/进度条未填充部分 */
    val track: Color,
    /** 进度填充：已播放/当前值 */
    val trackActive: Color,
) {
    companion object {
        val Local = staticCompositionLocalOf<VideoOverlayColors> {
            error("VideoOverlayColors 未提供：请在 VideoOverlayTheme 内使用视频页浮层组件")
        }
    }
}

/** 当前浮层 token（Composable 与 @Composable 辅助函数共用入口） */
val videoOverlayColors: VideoOverlayColors
    @Composable @ReadOnlyComposable get() = VideoOverlayColors.Local.current

/**
 * 视频浮层主题：注入 [VideoOverlayColors]。
 *
 * 取值随明暗主题微调（暗画面下浮层底更实以保证可读），但主体一致——
 * 视频控制层始终压在画面上，不跟随 app 的 surface 明暗翻转。
 * accent 沿用 app 主题的 primary，充电指示与操作强调同源。
 */
object VideoOverlayTheme {
    @Composable
    fun Colors(content: @Composable () -> Unit) {
        val token = VideoOverlayColors(
            // 控件底：30% 白。原 24% 在**亮画面**（雪景/白墙/访谈浅色棚景）上几乎不可见，
            // 整排圆钮只剩图标悬在画面上（已渲染验证）。提到 30% 后亮画面上仍有可辨的圆面，
            // 同时暗画面上不会显得发灰。备选做法是给圆底也加一圈描边（同 badgeBorder 思路），
            // 但那要改 VideoControlButton 的绘制，收益不及调 token，暂不取。
            controlContainer = Color.White.copy(alpha = 0.30f),
            controlBorder = Color.Black.copy(alpha = 0.18f),
            // 禁用底/禁用前景：原 12% + 30% 叠在黑底上有效亮度极低，禁用钮看着像渲染坏了。
            // 提到 18% + 45%，与 M3「禁用态 = 38% 不透明度」的量级对齐。
            controlContainerDisabled = Color.White.copy(alpha = 0.18f),
            // 手势浮层：更实，脱离画面
            gestureContainer = Color.Black.copy(alpha = 0.6f),
            // 徽标底：比手势浮层再淡一档（用户选定 50%），配 [badgeBorder] 消贴纸感
            badgeContainer = Color.Black.copy(alpha = 0.5f),
            badgeBorder = Color.White.copy(alpha = 0.55f),
            content = Color.White,
            contentMuted = Color.White.copy(alpha = 0.6f),
            contentDisabled = Color.White.copy(alpha = 0.45f),
            track = Color.White.copy(alpha = 0.2f),
            trackActive = Color.White,
        )
        CompositionLocalProvider(VideoOverlayColors.Local provides token, content = content)
    }
}