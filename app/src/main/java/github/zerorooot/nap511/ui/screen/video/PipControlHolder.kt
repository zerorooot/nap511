package github.zerorooot.nap511.ui.screen.video

/**
 * PIP 悬浮窗控制桥：悬浮窗 RemoteAction 广播 → Activity 接收器 → 本 holder → VideoScreen 的 controller。
 * 与 CaptchaHolder/PlayerPickerHolder 同模式（宿主注入、组合层装配回调）。
 */
class PipControlHolder {
    /** -15s */
    var onRewind: (() -> Unit)? = null

    /** 播放/暂停切换 */
    var onToggle: (() -> Unit)? = null

    /** +15s */
    var onForward: (() -> Unit)? = null

    /** 当前是否播放中（构建 RemoteAction 图标用） */
    var isPlaying: (() -> Boolean)? = null

    /** X 关闭悬浮窗且未回前台时暂停（按非播放意图处理） */
    var onPauseRequested: (() -> Unit)? = null
}