package github.zerorooot.nap511.ui.activity

import android.content.Intent
import github.zerorooot.nap511.util.sharedGson
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.shuyu.gsyvideoplayer.GSYVideoManager
import dagger.hilt.android.AndroidEntryPoint
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.screen.video.foundation.OrientationCoordinator
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.awaitVerification
import github.zerorooot.nap511.ui.player.ExoPlayerInitializer
import github.zerorooot.nap511.ui.player.PlayerPickerHolder
import github.zerorooot.nap511.ui.screen.video.PipControlHolder
import github.zerorooot.nap511.ui.screen.video.VideoScreen
import github.zerorooot.nap511.ui.theme.Nap511Theme
import github.zerorooot.nap511.ui.viewmodel.VideoUiEvent
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import github.zerorooot.nap511.util.VideoLaunchExtras
import kotlinx.coroutines.launch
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

    // ---- 画中画：职责收口 [PipHelper]，本类仅转发生命周期 ----
    private val pipActive = mutableStateOf(false)
    private val pipHolder = PipControlHolder()
    private val pip by lazy {
        PipHelper(
            activity = this,
            holder = pipHolder,
            aspectProvider = {
                viewModel.uiState.value.videoInfo?.let { it.width to it.height } ?: (0 to 0)
            },
            onActiveChanged = { pipActive.value = it },
        )
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.onPipModeChanged(isInPictureInPictureMode)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 设置开启时退到桌面自动进 PIP 继续播（默认关）
        if (pip.autoEnabled) pip.enterPip()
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

        val paramsJson = try {
            VideoLaunchExtras.readParams(intent)
        } catch (e: Exception) {
            XLog.e("ComposeVideoActivity: 启动参数解析失败", e)
            null
        }
        if (paramsJson == null) {
            // 启动参数缺失/损坏兜底：提示并退出，避免 fromJson(null) 裸崩溃（契约两端对称靠代码而非仅约定）
            XLog.e("ComposeVideoActivity: 启动参数缺失，无法播放")
            toastProvider.showToast("视频启动参数解析失败")
            finish()
            return
        }
        launchVideoParams = sharedGson.fromJson(paramsJson, LaunchVideoParams::class.java)
        XLog.w("ComposeVideoActivity: Compose 栈启动，categoryId=${launchVideoParams.categoryId}，视频数=${launchVideoParams.videoList.size}，直链模式=${launchVideoParams.videoAttribute.videoLinkMode}")
        viewModel.initParams(launchVideoParams)
        // GSY Exo 内核与全局拦截监听单点延迟初始化（幂等，本页为播放路径之一）
        ExoPlayerInitializer.init()
        pip.autoEnabled = launchVideoParams.videoAttribute.pipAuto
        pip.register()

        setContent {
            // 主题配色走启动快照（FileOpener 分派时读取，与 MainActivity 同口径），
            // 使本页弹窗（VideoSheets 五个面板）背景色跟随全局主题 token
            val themeAttribute = launchVideoParams.videoAttribute
            val darkTheme = when (themeAttribute.themeMode) {
                "亮色模式" -> false
                "暗色模式" -> true
                else -> isSystemInDarkTheme()
            }
            Nap511Theme(dynamicColor = themeAttribute.themeDynamicColor, darkTheme = darkTheme) {
                VideoScreen(
                    params = launchVideoParams,
                    viewModel = viewModel,
                    orientation = orientation,
                    toastProvider = toastProvider,
                    captchaHolder = captchaHolder,
                    playerPicker = playerPicker,
                    launchExternalVideo = ::launchExternalVideo,
                    finishWithResult = ::finishWithResult,
                    enterPip = { pip.enterPip() },
                    pipActive = pipActive.value,
                    pipHolder = pipHolder,
                )
            }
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
        pip.unregister()
        GSYVideoManager.releaseAllVideos()
        super.onDestroy()
    }
}
