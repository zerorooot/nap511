package github.zerorooot.nap511.ui.screen.video

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import github.zerorooot.nap511.ui.player.seekpreview.VideoPreviewController
import github.zerorooot.nap511.ui.screen.video.overlay.SeekFeedback
import java.io.File

/** seek scrub 会话的组合侧快照：协议对象 + 预览浮层两状态。 */
class SeekScrubSession(
    val scrub: SeekScrubController,
    val previewFrame: Bitmap?,
    val previewRatio: Float,
)

/**
 * seek scrub 的 Compose 侧宿主：把 [SeekScrubController]（纯协议逻辑）的
 * 构造、回调接线、预览资源释放、中断看门狗收口为一处，宿主一行调用。
 *
 * 构造键：controller 身份恒定、[seekPreview] 为 Intent 快照常量，remember
 * 实际单次构造；[urlProvider]/[headerProvider] 由调用方捕获实时值（切集
 * 自动跟随），必须在调用方相关声明之后求值。
 *
 * [onFeedback]/[onInteract] 为宿主状态写入接缝（写稳定 State 对象，
 * LaunchedEffect 重接线无过期闭包风险）。
 *
 * [interrupted] 收口一切「进行中的拖动失去 end 回调」的中断路径——
 * 锁定/PiP 卸载控制层（Slider 离开组合、手势层换 videoUnlockTap 取消协程）、
 * Sheet（Dialog 窗口）抢走窗口焦点，end 均不可达。cancel 对非活跃会话是
 * no-op，控制层常态显隐（3.5s 自动隐藏等）触发时无副作用。
 */
@Composable
fun rememberSeekScrub(
    controller: GSYPlayerController,
    cacheDir: File,
    seekPreview: Boolean,
    interrupted: Boolean,
    urlProvider: () -> String,
    headerProvider: () -> HashMap<String, String>,
    onFeedback: (SeekFeedback) -> Unit,
    onInteract: () -> Unit,
): SeekScrubSession {
    var previewFrame by remember { mutableStateOf<Bitmap?>(null) }
    var previewRatio by remember { mutableFloatStateOf(-1f) }
    val scrub = remember(controller, seekPreview) {
        SeekScrubController(
            controller,
            VideoPreviewController(
                urlProvider = urlProvider,
                durationProvider = { controller.stateFlow.value.duration },
                cacheDir = cacheDir,
                headerProvider = headerProvider,
                enabled = seekPreview,
            ),
        )
    }
    LaunchedEffect(scrub) {
        scrub.preview.onFrame = { previewFrame = it }
        // 新目标帧登记抽取即清旧帧：浮层切 loading 占位，杜绝旧图冒充新位置
        scrub.preview.onFrameLoading = { previewFrame = null }
        scrub.preview.onDragRatio = { previewRatio = it ?: -1f }
        scrub.onFeedback = onFeedback
        scrub.onInteract = onInteract
    }
    DisposableEffect(scrub) { onDispose { scrub.preview.release() } }
    LaunchedEffect(scrub, interrupted) {
        if (interrupted) {
            scrub.cancel()
            previewFrame = null
            previewRatio = -1f
        }
    }
    return SeekScrubSession(scrub, previewFrame, previewRatio)
}