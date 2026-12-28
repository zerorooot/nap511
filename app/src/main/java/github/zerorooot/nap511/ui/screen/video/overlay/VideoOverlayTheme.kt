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
    /** 禁用控件底：比常规再淡一档，与常规底保持可辨层级差 */
    val controlContainerDisabled: Color,
    /** 手势浮层底：音量/亮度竖 pill 等更大的浮层，比控件底更实以脱离画面 */
    val gestureContainer: Color,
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
            // 控件底：约 24% 白，靠对比而非厚度出层级
            controlContainer = Color.White.copy(alpha = 0.24f),
            controlContainerDisabled = Color.White.copy(alpha = 0.12f),
            // 手势浮层：更实，脱离画面
            gestureContainer = Color.Black.copy(alpha = 0.6f),
            content = Color.White,
            contentMuted = Color.White.copy(alpha = 0.6f),
            contentDisabled = Color.White.copy(alpha = 0.3f),
            track = Color.White.copy(alpha = 0.2f),
            trackActive = Color.White,
        )
        CompositionLocalProvider(VideoOverlayColors.Local provides token, content = content)
    }
}