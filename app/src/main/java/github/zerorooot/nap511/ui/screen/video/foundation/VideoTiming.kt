package github.zerorooot.nap511.ui.screen.video.foundation

/**
 * 视频页时长常量：控制层/反馈浮层/PIP 的自动隐藏与保持窗口收口，
 * 避免魔法时长散落各文件。
 *
 * 注：色值 token 不在此处——视频浮层的配色是 UI 层概念，见
 * [github.zerorooot.nap511.ui.screen.video.overlay.VideoOverlayTheme]。
 */
object VideoTiming {
    /** 控制层自动隐藏窗口 */
    const val CONTROLS_AUTO_HIDE_MS = 3500L

    /** 「已移出列表」撤回提示的自动消失时长（对齐旧 View 页 LENGTH_LONG 的 ~3s 体验） */
    const val DISCARD_SNACK_HOLD_MS = 3000L

    /** 手势反馈（toast/细条）保持时长 */
    const val FEEDBACK_HOLD_MS = 1000L

    /** scrub 拖动反馈/交互复位节流窗口：拖动中高频回调收敛为 ≤10 次/秒 */
    const val SCRUB_FEEDBACK_THROTTLE_MS = 100L

    /** X 关闭悬浮窗后延迟复查前台的宽限 */
    const val PIP_DISMISS_GRACE_MS = 400L
}

/** 手势参数收口（与时长同理，避免魔法值散落各文件） */
object VideoGesture {
    /** 横滑灵敏度倍率：0.5f = 两屏宽拖完全片时长（库原生为一屏宽 = 全时长） */
    const val SEEK_SCALE_FACTOR = 0.5f

    /**
     * 纵滑音量灵敏度倍率，乘在 drag 位移上（库原生写死不可调：一屏高 = 300% 音量，
     * 0.5f = 一屏 150%）。音量与亮度基准档速不同，倍率分开调。
     */
    const val VOLUME_SCALE_FACTOR = 0.3f

    /**
     * 纵滑亮度灵敏度倍率，乘在 drag 位移上（库原生：一屏高 = 100% 亮度，
     * 0.8f = 一屏 80%）。
     */
    const val BRIGHTNESS_SCALE_FACTOR = 0.8f
}
