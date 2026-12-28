package github.zerorooot.nap511.ui.screen.video.gesture

import android.graphics.Color
import android.widget.ProgressBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerEvent
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.network.client.VideoErrorMapper
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.activity.helper.OrientationCoordinator
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.viewmodel.VideoUiEvent
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel

/**
 * 事件编排收纳：uiEvent 收集 + events 边沿事件收集 + 晚到尺寸兜底。
 * 不按值接收快照：事件时刻读 controller.stateFlow.value，避免值冻结。
 */
/** 事件编排回调集合：与 VideoUiEvent 分支一一对应，由 VideoScreen 装配 */
class VideoEventCallbacks(
    val onPlayNext: (String, String, Boolean) -> Unit,
    val onSheetClosed: () -> Unit,
    val onEpisodeListChanged: () -> Unit,
    val onShowCaptcha: () -> Unit,
    val onSingleDiscarded: () -> Unit,
    val onAllDiscarded: (Long) -> Unit,
    val onDismissSnackbars: () -> Unit,
    val onFinishWithResult: (VideoUiEvent.FinishWithResult) -> Unit,
    val onUserRotate: () -> Unit,
)

@Composable
internal fun VideoPlayerEventEffects(
    controller: GSYPlayerController,
    viewModel: VideoViewModel,
    orientation: OrientationCoordinator,
    captchaHolder: CaptchaHolder,
    toastProvider: ToastProvider,
    callbacks: VideoEventCallbacks,
) {
    val snap by controller.snapshot   // 委托实时读，仅供尺寸兜底键
    // uiEvent 收集（Channel 单消费者；键稳定，严禁切集期间重建）
    LaunchedEffect(controller, viewModel) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                is VideoUiEvent.RequestOrientation -> orientation.onRequest(event.targetIsLandscape)
                is VideoUiEvent.PlayNext -> {
                    if (event.isEpisodeSwitch) {
                        orientation.onEpisodeSwitch()   // 切集复位
                        callbacks.onSheetClosed()                 // 同旧 hideAllDrawers
                    }
                    if (event.videoUrl.isEmpty()) {
                        // 不再 setUp 空 URL
                        toastProvider.showToast("获取视频链接失败，视频可能被删除，请刷新重试！")
                        viewModel.onEpisodeLoadError()
                    } else {
                        callbacks.onPlayNext(event.videoUrl, event.title, event.isEpisodeSwitch)
                    }
                }

                is VideoUiEvent.Toast -> toastProvider.showToast(event.message)
                is VideoUiEvent.RotateScreen -> callbacks.onUserRotate()
                is VideoUiEvent.ShowCaptchaDialog -> callbacks.onShowCaptcha()
                is VideoUiEvent.EpisodeListUpdated -> callbacks.onEpisodeListChanged()
                is VideoUiEvent.SingleVideoDiscarded -> callbacks.onSingleDiscarded()
                is VideoUiEvent.AllVideosDiscarded -> callbacks.onAllDiscarded(event.autoExitDelayMs)
                is VideoUiEvent.FinishWithResult -> {
                    callbacks.onDismissSnackbars(); callbacks.onFinishWithResult(event)
                }
            }
        }
    }
    // events 边沿事件（replay=0，单一收集点）
    LaunchedEffect(controller, viewModel) {
        controller.events.collect { event ->
            when {
                event is GSYPlayerEvent.AutoComplete && !captchaHolder.show.value ->
                    viewModel.onPlaybackCompleted(controller.stateFlow.value.duration)

                event is GSYPlayerEvent.Prepared -> {
                    viewModel.onEpisodeLoaded()
                    controller.withHost { p ->
                        viewModel.onRealVideoDimensionsLoaded(
                            p.currentVideoWidth, p.currentVideoHeight, 0
                        )
                        // GSY 自带底部进度条（默认蓝色、贴底全宽）与 Compose VideoSeekBarRow
                        // 及其缓冲指示重复，新纯 Compose 页隐藏之（旧 View 页保留原样）。
                        // 注意：hideAllWidget() 会在控制视图每次自动隐藏时把它翻回 VISIBLE，
                        // 单次 GONE 会输掉竞争；故同时换透明 drawable——库只翻 visibility、
                        // 从不重置 drawable，翻回 VISIBLE 也画不出任何东西
                        p.findViewById<ProgressBar>(R.id.bottom_progressbar)?.apply {
                            isVisible = false
                            progressDrawable = Color.TRANSPARENT.toDrawable()
                        }
                    }
                }

                event is GSYPlayerEvent.Error -> {
                    viewModel.onEpisodeLoadError()
                    if (captchaHolder.show.value) return@collect
                    val errorStatus = if (event.hasBackendCodes)
                        VideoErrorMapper.getErrorMessage(event.what) else "UNKNOWN_ERROR"
                    viewModel.back(controller.stateFlow.value.currentPosition, errorStatus)
                }
            }
        }
    }
    // 晚到尺寸兜底（snapshot 500ms tick 携带 videoWidth/Height）
    LaunchedEffect(snap.videoWidth, snap.videoHeight) {
        if (snap.videoWidth > 0 && snap.videoHeight > 0)
            viewModel.onRealVideoDimensionsLoaded(snap.videoWidth, snap.videoHeight, 0)
    }
}
