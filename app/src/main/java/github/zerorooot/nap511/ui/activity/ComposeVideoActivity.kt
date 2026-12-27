package github.zerorooot.nap511.ui.activity

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.player.PlayerFactory
import dagger.hilt.android.AndroidEntryPoint
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.activity.helper.OrientationCoordinator
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.awaitVerification
import github.zerorooot.nap511.ui.viewmodel.VideoUiEvent
import github.zerorooot.nap511.ui.player.PlayerPickerHolder
import github.zerorooot.nap511.ui.screen.video.PipControlHolder
import github.zerorooot.nap511.ui.screen.video.VideoScreen
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import kotlinx.coroutines.launch
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import javax.inject.Inject

/**
 * 纯 Compose 视频页薄宿主：
 * 边到边沉浸、方向出口、back/finishWithResult、onDestroy 释放；外跳/911 桥接。
 * 播放/事件/控制全部下沉 [VideoScreen]；旧 [VideoActivity] 零改动并存。
 */
@AndroidEntryPoint
class ComposeVideoActivity : ComponentActivity() {

    @Inject
    lateinit var toastProvider: ToastProvider

    @Inject
    lateinit var externalPlayerLauncher: ExternalPlayerLauncher

    private val viewModel: VideoViewModel by viewModels()

    private val playerPicker = PlayerPickerHolder()

    /** 外跳 911 桥接用；播放中风控在 VideoScreen 内，两道闸互斥（CaptchaVideoDialog.kt:128-139） */
    private val captchaHolder = CaptchaHolder()

    private val orientation = OrientationCoordinator(onApply = ::applyOrientation)

    private lateinit var launchVideoParams: LaunchVideoParams

    // ---- 画中画（仅本页面；系统 API 实现，GSY 16.0.0 无自带能力）----
    /** 退到桌面自动进 PIP 开关：随 launchVideoParams 快照下发（onUserLeaveHint 同步判定用） */
    private var pipAutoEnabled = false
    private val pipActive = mutableStateOf(false)
    private val pipHolder = PipControlHolder()

    /** 悬浮窗 RemoteAction 广播动作（内部私有）；lazy 延迟到运行期求值——
     *  构造期 packageName 尚不可用（attachBaseContext 未跑），直接初始化必 NPE */
    private val actPipRewind by lazy { "${packageName}.action.PIP_REWIND" }
    // 播暂按钮按状态用不同 action（intent 身份变化系统才会重绘图标，同 Mpv-infinity 机制）
    private val actPipPause by lazy { "${packageName}.action.PIP_PAUSE" }
    private val actPipPlay by lazy { "${packageName}.action.PIP_PLAY" }
    private val actPipForward by lazy { "${packageName}.action.PIP_FORWARD" }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                actPipRewind -> pipHolder.onRewind?.invoke()
                actPipPause, actPipPlay -> {
                    pipHolder.onToggle?.invoke()
                    // 状态变 → action 身份变 → 重发 params 后系统重绘按钮图标
                    runCatching {
                        setPictureInPictureParams(
                            pipParams(pipHolder.isPlaying?.invoke() ?: true))
                    }
                }
                actPipForward -> pipHolder.onForward?.invoke()
            }
        }
    }

    private fun pipBroadcast(action: String): PendingIntent =
        PendingIntent.getBroadcast(
            this, action.hashCode(),
            Intent(action).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** 悬浮窗 params：源比例跟随视频真实宽高比；控制条播暂图标按当前播放态选取 */
    private fun pipParams(playing: Boolean): PictureInPictureParams {
        val info = viewModel.uiState.value.videoInfo
        val w = info?.width ?: 0
        val h = info?.height ?: 0
        // 悬浮窗控制条：快退/播暂/快进 15s（别家播放器标配）
        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_rewind),
                "快退 10 秒", "快退 10 秒", pipBroadcast(actPipRewind)),
            RemoteAction(
                Icon.createWithResource(
                    this, if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play),
                "播放/暂停", "播放/暂停",
                pipBroadcast(if (playing) actPipPause else actPipPlay)),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_forward),
                "快进 10 秒", "快进 10 秒", pipBroadcast(actPipForward)),
        )
        return PictureInPictureParams.Builder()
            .setAspectRatio(if (w > 0 && h > 0) Rational(w, h) else Rational(16, 9))
            .setActions(actions)
            .build()
    }

    private fun enterPip() {
        // 个别设备/ROM 可能拒绝或抛异常进 PIP：静默吞掉，不影响播放
        runCatching { enterPictureInPictureMode(pipParams(pipHolder.isPlaying?.invoke() ?: false)) }
            .onSuccess { if (it) pipActive.value = true }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipActive.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            // X 关闭悬浮窗：点窗回前台则不动；部分 ROM 不立即销毁 Activity，
            // 短暂延迟后仍未回前台即按非播放意图暂停，杜绝声音后台续播
            if (lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED) {
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(400)
                    if (lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED) {
                        pipHolder.onPauseRequested?.invoke()
                    }
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 设置开启时退到桌面自动进 PIP 继续播（默认关）
        if (pipAutoEnabled) enterPip()
    }

    private fun applyOrientation(targetIsLandscape: Boolean) {
        XLog.d("ComposeVideoActivity applyOrientation: targetIsLandscape=$targetIsLandscape")
        requestedOrientation = if (targetIsLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // 沉浸式全屏与刘海屏适配（同旧 :194-207）
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        launchVideoParams =
            Gson().fromJson(intent.getStringExtra("bean"), LaunchVideoParams::class.java)
        viewModel.initParams(launchVideoParams)
        PlayerFactory.setPlayManager(Exo2PlayerManager::class.java)
        pipAutoEnabled = launchVideoParams.videoAttribute.pipAuto
        ContextCompat.registerReceiver(
            this, pipReceiver,
            IntentFilter().apply {
                addAction(actPipRewind); addAction(actPipPause)
                addAction(actPipPlay); addAction(actPipForward)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            VideoScreen(
                params = launchVideoParams,
                viewModel = viewModel,
                orientation = orientation,
                toastProvider = toastProvider,
                captchaHolder = captchaHolder,
                playerPicker = playerPicker,
                launchExternalVideo = ::launchExternalVideo,
                finishWithResult = ::finishWithResult,
                enterPip = ::enterPip,
                pipActive = pipActive.value,
                pipHolder = pipHolder,
            )
        }
    }

    /** 同构移植旧 :581-603：单点分派、延迟取链、选择器重入、911 验证码桥。
     *  焦点契约由 VideoScreen 的 setReleaseWhenLossAudio(false) 常态保证，preLaunch 无操作 */
    private fun launchExternalVideo(setPackage: String? = null) {
        val fileName = viewModel.uiState.value.videoInfo?.fileName.orEmpty()
        lifecycleScope.launch {
            externalPlayerLauncher.dispatchAndLaunch(
                urlProvider = { viewModel.fetchExternalVideoUrl() },
                mimeType = "video/*",
                mediaName = fileName,
                subtitle = viewModel.externalSubtitle(fileName),
                setPackage = setPackage,
                preLaunch = { },
                onNeedCaptcha = { captchaHolder.awaitVerification() },
                onShowSheet = { list -> playerPicker.onShowSheet(list) },
            )
        }
    }

    /** 组装 setResult 并 finish；幂等守卫（重复事件只 finish 一次） */
    private var finished = false

    private fun finishWithResult(event: VideoUiEvent.FinishWithResult) {
        if (finished) return
        finished = true
        setResult(
            event.resultCode,
            Intent().apply {
                putExtra("videoHistory", event.videoHistoryJson)
                putExtra("toast", event.toast)
                putExtra("pickCode", event.pickCode)
                putExtra("cid", event.cid)
                putExtra("discard", event.discardJson)
                putExtra("star", event.starJson)
            }
        )
        finish()
    }

    override fun onDestroy() {
        // 与 controller.dispose 双保险；controller 内部 try/catch 幂等
        runCatching { unregisterReceiver(pipReceiver) }
        GSYVideoManager.releaseAllVideos()
        super.onDestroy()
    }
}
