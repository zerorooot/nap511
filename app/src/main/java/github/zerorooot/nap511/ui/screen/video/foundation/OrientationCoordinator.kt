package github.zerorooot.nap511.ui.screen.video.foundation

/**
 * 屏幕方向自适应状态机（新 Compose 视频页专用纯逻辑）。
 * 门禁语义同旧 VideoActivity：USER_LOCKED 后异步自适应不再覆写。
 */
class OrientationCoordinator(private val onApply: (Boolean) -> Unit) {
    enum class State { PENDING, AUTO_APPLIED, USER_LOCKED }

    var state = State.PENDING
        private set

    /** 自适应朝向请求（门禁同旧 :413-416） */
    fun onRequest(targetIsLandscape: Boolean) {
        if (state != State.USER_LOCKED) {
            onApply(targetIsLandscape)
            state = State.AUTO_APPLIED
        }
    }

    /** 用户手动旋转：立即锁定并取反（旧 rotateScreen :557-562 同语义） */
    fun onUserRotate(isCurrentlyLandscape: Boolean) {
        state = State.USER_LOCKED
        onApply(!isCurrentlyLandscape)
    }

    /** 切集复位 PENDING，新集重新接受自适应（旧 :421-425） */
    fun onEpisodeSwitch() {
        state = State.PENDING
    }
}