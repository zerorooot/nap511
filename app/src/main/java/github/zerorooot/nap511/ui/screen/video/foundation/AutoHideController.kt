package github.zerorooot.nap511.ui.screen.video.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * 瞬态 UI 自动隐藏收口器：超时窗口内无任何 [touch] 即回调 [AutoHide] 的 onTimeout 隐藏；
 * 任何用户交互调一次 [touch] 复位全部倒计时。
 *
 * 控制层与锁定态解锁按钮共享同一交互源、同一超时语义，
 * 故单实例（remember 一次）可挂多个并行 [AutoHide] effect。
 */
class AutoHideController {
    // 交互计数器：仅作 Effect 重启键用，数值本身无业务含义
    private var tick by mutableIntStateOf(0)

    /** 任何用户交互：调一次即复位所有自动隐藏倒计时 */
    fun touch() {
        tick++
    }

    /**
     * 自动隐藏 effect：[enabled] 为真时，[timeoutMs] 内无 [touch] 则回调 [onTimeout]；
     * [enabled] 变化（如控制层被点显/点隐）同样重启倒计时。
     */
    @Composable
    fun AutoHide(
        enabled: Boolean,
        timeoutMs: Long = VideoTiming.CONTROLS_AUTO_HIDE_MS,
        onTimeout: () -> Unit,
    ) {
        LaunchedEffect(enabled, tick) {
            if (enabled) {
                delay(timeoutMs.milliseconds)
                onTimeout()
            }
        }
    }
}