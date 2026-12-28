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
import github.zerorooot.nap511.ui.screen.video.foundation.OrientationCoordinator
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.player.MyGSYVideoPlayer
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
                        // 旋转角必须传真值：ViewModel 靠它判定视觉宽高是否互换
                        //（isSwapped = rotation % 180 != 0）。旧传 0 等于永远按未旋转处理，
                        // 竖拍片源（元数据 90°）会拿到错的视觉宽高 → 朝向核验与自纠正全失效。
                        // 与旧页 VideoActivity 的 onPrepared 传 videoPlayer.effectiveRotation 同语义。
                        viewModel.onRealVideoDimensionsLoaded(
                            p.currentVideoWidth,
                            p.currentVideoHeight,
                            (p as? MyGSYVideoPlayer)?.effectiveRotation ?: 0,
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
    // 注意：snapshot 的 videoWidth/Height 取的是 player.currentVideoWidth/Height，是**解码器原始值**，
    // 不含旋转修正。故这里同样必须传真旋转角，否则兜底会用未互换的宽高**盖掉**上面 Prepared
    // 已经算对的视觉宽高（两处口径必须一致，兜底才会真的只是兜底）。
    LaunchedEffect(snap.videoWidth, snap.videoHeight) {
        if (snap.videoWidth > 0 && snap.videoHeight > 0) {
            // 旋转角现读宿主（不缓存）：它随片源元数据与手动旋转变化，缓存会在切集/旋转后过期
            viewModel.onRealVideoDimensionsLoaded(
                snap.videoWidth,
                snap.videoHeight,
                controller.effectiveRotationOrZero(),
            )
        }
    }
}

/**
 * 宿主当前生效旋转角（原生元数据 + 用户手动偏移）。
 *
 * [GSYPlayerController.withHost] 下发的是库的 `StandardGSYVideoPlayer`，而旋转角状态
 *（`mIntrinsicRotation` / `mCustomRotation`）在项目的 [MyGSYVideoPlayer] 上，故需向下转型；
 * host 未 attach / 已 released 时 [GSYPlayerController.withHost] 返回 null，同样回落 0。
 */
private fun GSYPlayerController.effectiveRotationOrZero(): Int =
    withHost { (it as? MyGSYVideoPlayer)?.effectiveRotation ?: 0 } ?: 0
