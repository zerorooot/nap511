package github.zerorooot.nap511.ui.screen.video

import android.app.Activity
import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.elvishew.xlog.XLog
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSurface
import com.shuyu.gsyvideoplayer.compose.native_.rememberGSYPlayerController
import com.shuyu.gsyvideoplayer.utils.GSYVideoType
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import github.zerorooot.nap511.data.model.LaunchVideoParams
import okhttp3.MediaType
import github.zerorooot.nap511.data.model.VideoInfoBean
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.player.ExoPlayerInitializer
import github.zerorooot.nap511.ui.player.applySubtitleStyleCompat
import github.zerorooot.nap511.ui.screen.video.foundation.OrientationCoordinator
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.CaptchaVideoDialogHost
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.player.PlayerPickerHolder
import github.zerorooot.nap511.ui.player.PlayerPickerHost
import github.zerorooot.nap511.ui.screen.video.foundation.VideoGesture
import github.zerorooot.nap511.ui.screen.video.foundation.VideoTiming
import github.zerorooot.nap511.ui.screen.video.gesture.VideoEventCallbacks
import github.zerorooot.nap511.ui.screen.video.gesture.VideoPlayerEventEffects
import github.zerorooot.nap511.ui.screen.video.gesture.videoGestures
import github.zerorooot.nap511.ui.screen.video.gesture.videoUnlockTap
import github.zerorooot.nap511.ui.screen.video.overlay.SeekFeedback
import github.zerorooot.nap511.ui.screen.video.overlay.SeekFeedbackHost
import github.zerorooot.nap511.ui.screen.video.overlay.VideoAction
import github.zerorooot.nap511.ui.screen.video.overlay.VideoControlButton
import github.zerorooot.nap511.ui.screen.video.overlay.VideoControlCallbacks
import github.zerorooot.nap511.ui.screen.video.overlay.VideoControlsOverlay
import github.zerorooot.nap511.ui.screen.video.overlay.VideoFeedbackLayer
import github.zerorooot.nap511.ui.screen.video.overlay.VideoOverlayTheme
import github.zerorooot.nap511.ui.screen.video.overlay.VideoSeekBarCallbacks
import github.zerorooot.nap511.ui.screen.video.overlay.VideoSeekBarRow
import github.zerorooot.nap511.ui.screen.video.overlay.videoOverlayColors
import github.zerorooot.nap511.ui.screen.video.sheets.ASPECT_NAMES
import github.zerorooot.nap511.ui.screen.video.sheets.SheetCallbacks
import github.zerorooot.nap511.ui.screen.video.sheets.VideoSheet
import github.zerorooot.nap511.ui.screen.video.sheets.VideoSheetsHost
import github.zerorooot.nap511.ui.viewmodel.VideoUiEvent
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import github.zerorooot.nap511.util.ConfigKeyUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

/** 语义同旧 VideoActivity.kt:223-224 */
private fun currentAddress(info: VideoInfoBean) = info.videoUrl.ifEmpty { info.downloadUrl }

private fun titleOf(info: VideoInfoBean) = info.fileName
private const val forwardRewindIncrementMs: Long = 15000L

/**
 * 根组合：controller 生命周期、setUp/切集、事件编排、控制层/Sheet/验证码/Snackbar 编排。
 */
@Composable
fun VideoScreen(
    params: LaunchVideoParams,
    viewModel: VideoViewModel,
    orientation: OrientationCoordinator,
    toastProvider: ToastProvider,
    captchaHolder: CaptchaHolder,
    playerPicker: PlayerPickerHolder,
    launchExternalVideo: (String?) -> Unit,
    finishWithResult: (VideoUiEvent.FinishWithResult) -> Unit,
    enterPip: () -> Unit,
    pipActive: Boolean,
    pipHolder: PipControlHolder,
) {
    // PiP 期间不桥接宿主 onPause（GSY KDoc：悬浮窗/PiP 需保持后台播放）；
    // 退出 PiP 恢复桥接，普通退后台照旧暂停
    val controller = rememberGSYPlayerController(autoPauseResume = !pipActive)
    val snap by controller.snapshot
    val state by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // configuration-aware：配置变化驱动重组，组合内读到的始终是当前窗口朝向
    val configuration = LocalConfiguration.current
    fun isCurrentlyLandscape() =
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // 窗口宽度（px）：仅供 Snackbar 宽度上限用。
    // **不得**拿它做手势判定：它会随重组刷新，但手势协程持有的是首次组合的闭包
    // （曾导致横屏双击三区错位），分区宽度一律由 videoGestures 回调回传。
    val windowWidthPx = LocalWindowInfo.current.containerSize.width

    // Snackbar 宽度上限：随窗口宽度按比例（60%）缩放并以 320dp 兜底，
    // 长文案在宽屏获得成比例空间（composition-aware，分屏/折叠随窗口刷新）
    val snackMaxWidth = with(LocalDensity.current) { windowWidthPx.toDp() * 0.6f }
        .coerceAtLeast(320.dp)

    var currentUrl by remember { mutableStateOf(currentAddress(params.videoInfo)) }
    var controlsVisible by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<VideoSheet?>(null) }
    var episodeListVersion by remember { mutableIntStateOf(0) }
    var repeatMode by remember { mutableStateOf(viewModel.videoRepeatMode) }
    var speed by remember { mutableFloatStateOf(1f) }
    var locked by remember { mutableStateOf(false) }
    var aspectIndex by remember { mutableIntStateOf(0) }
    // 锁定态下解锁按钮的瞬显态：点击任意处唤出，3.5s 无交互再隐（与控制层同语义）
    var unlockVisible by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var gestureToast by remember { mutableStateOf<GSYGestureUpdate?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    // 诊断：视频糊因排查——打印解码器实际分辨率 + 当前生效 URL + 窗口宽(px)。
    // 判读：decoded 低于片源 → 源/轨道太低；decoded 等于片源却仍糊、且 decoded < windowWidthPx → TextureView 放大软化。
    LaunchedEffect(snap.videoWidth, snap.videoHeight, currentUrl) {
        if (snap.videoWidth > 0 && snap.videoHeight > 0) {
            XLog.d("VideoBlurDiag: decoded=${snap.videoWidth}x${snap.videoHeight} windowWidthPx=$windowWidthPx url=$currentUrl")
        }
    }
    // ActionRow 顶边（根坐标 px）：由控制层 onLayoutRectChanged（节流）上报，
    // 作为 Snackbar 的锚点（Compose 等价于旧 VideoActivity 的 snackbar.anchorView）；
    // 控制层卸载时不会回调 null，由消费处按控制层可见性自行判活
    var anchorTopPx by remember { mutableStateOf<Float?>(null) }

    /**
     * 全部移出的自退凭据：null = 无待退；非 null 时 [autoExitEffect] 倒计时，
     * 撤回/退页置 null 即取消。**退页语句只存在于该 Effect 一处**。
     */
    var autoExit by remember { mutableStateOf<Long?>(null) }

    /** seek 反馈（横滑/Slider/双击共用单一出口渲染，见 SeekFeedbackOverlay） */
    var seekFeedback by remember { mutableStateOf<SeekFeedback?>(null) }

    // 横滑拖动的反馈与交互复位信号按 100ms 粒度节流：原实现每 move（~60Hz）写
    // seekFeedback 与 interactionTick，两个自动隐藏 Effect 随之 60Hz 重启、整个
    // VideoScreen 主体逐 move 重组；终值在手势结束处补写一次，反馈胶囊不停留旧值
    val seekDragThrottleMs = remember { longArrayOf(0L) }

    /** seek 反馈自动清除：与手势 toast 同窗口（连续更新重置计时） */
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(VideoTiming.FEEDBACK_HOLD_MS.milliseconds)
            seekFeedback = null
        }
    }

    /** 双击跳变：先 seek 再写反馈（不触发预览抽帧） */
    fun seekFeedbackMs(deltaMs: Long) {
        controller.seekRelative(deltaMs)
        val st = controller.stateFlow.value
        val dur = st.duration.coerceAtLeast(0L)
        val target = (st.currentPosition + deltaMs).coerceIn(0L, dur)
        seekFeedback = SeekFeedback(target, dur, deltaMs)
    }

    fun playbackHeaders(): HashMap<String, String> = hashMapOf(
        "cookie" to UserSessionManager.cookie,
        "User-Agent" to ConfigKeyUtil.USER_AGENT,
    )

    fun setUpUrl(url: String, title: String) {
        controller.setHeaders(playbackHeaders())   // 仅下一次 setUp 消费
        controller.setReleaseWhenLossAudio(false)  // 焦点契约：丢失仅暂停不释放
        controller.setUp(url, false, title, autoPlay = true)
    }

    // 字幕 bridge + core（新页 bridge 经 withHost 转发；反射桥字体/加粗见 applySubtitleStyleCompat）
    val subtitleBridge = remember(controller) {
        object : SubtitlePlayerBridge {
            override fun applySource(source: com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleSource) {
                controller.withHost { it.setSubtitleSource(source) }
            }

            override fun setEnabled(enabled: Boolean) {
                controller.withHost { it.setSubtitleEnabled(enabled) }
            }

            override fun setOffsetMs(ms: Long) {
                controller.withHost { it.setSubtitleOffsetMs(ms) }
            }

            override fun applyStyle(style: SubtitleStyleBean) {
                controller.withHost { applySubtitleStyleCompat(it, style) }
            }
        }
    }
    val subtitleCore = remember(viewModel, subtitleBridge) {
        SubtitleCore(viewModel, subtitleBridge, toastProvider, context.cacheDir)
    }

    // 字幕联动：先无条件关字幕，automaticSubtitle 门控下匹配挂载（旧 :499-512 同语义）
    fun loadMatchingSubtitle(fileName: String) {
        controller.withHost { it.setSubtitleEnabled(false) }
        if (!params.videoAttribute.automaticSubtitle) return
        viewModel.matchingSubtitle(fileName)
            ?.let { subtitleCore.applySubtitle(it, showToast = false) }
    }

    // 全局拦截器初始化已上收 NapApplication；本页仅装载/清除错误委托（按身份清除），
    // 回调读 stateFlow 避免快照值冻结
    val interceptorErrorHandler: (String, MediaType, String) -> Boolean = remember(viewModel) {
        { url, ct, body ->
            viewModel.handleInterceptorError(
                controller.stateFlow.value.currentPosition,
                url,
                ct,
                body
            )
        }
    }
    DisposableEffect(viewModel) {
        ExoPlayerInitializer.setErrorHandler(interceptorErrorHandler)
        onDispose { ExoPlayerInitializer.clearErrorHandler(interceptorErrorHandler) }
    }
    // 首播：setUp 先于 Surface attach 安全（排队+attachHost 补执行）；首播挂载字幕
    LaunchedEffect(controller) {
        setUpUrl(currentUrl, titleOf(params.videoInfo))
        loadMatchingSubtitle(titleOf(params.videoInfo))
    }

    // 验证码全流程归本层（外层守卫一行不删）
    fun showCaptchaDialog() {
        if (captchaHolder.show.value) return
        GSYVideoManager.releaseAllVideos()
        captchaHolder.showCaptcha { success ->
            scope.launch(Dispatchers.Main) {
                if (success) {
                    val info = viewModel.uiState.value.videoInfo
                    val address = info?.let { it.videoUrl.ifEmpty { it.downloadUrl } } ?: ""
                    if (address.isNotEmpty()) setUpUrl(address, info?.fileName.orEmpty())
                    else viewModel.rePlayNewVideo()
                } else {
                    viewModel.back(
                        controller.stateFlow.value.currentPosition,
                        "验证取消", Activity.RESULT_CANCELED
                    )
                }
            }
        }
    }

    /**
     * 弹出移出提示。**绝不触发退页**（退页只在 [autoExit] 的 LaunchedEffect 一处）——
     * 这条不变量靠函数边界保证，内联到调用处就无法一眼确认。
     *
     * duration 用 Indefinite：库枚举无法表达业务的 3000ms，真实时长由 autoExit 的 Effect 控。
     * onUndo 非空即带「撤回」按钮，其副作用在 ActionPerformed 时执行。
     */
    fun showDiscardSnack(message: String, onUndo: (() -> Unit)? = null) {
        scope.launch {
            // 顶替旧提示：showSnackbar 内部是 mutex，不先 dismiss 则第二条会排队迟到
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (onUndo == null) null else "撤回",
                duration = SnackbarDuration.Indefinite,
            )
            if (result == SnackbarResult.ActionPerformed) onUndo?.invoke()
        }
    }

    VideoPlayerEventEffects(
        controller = controller, viewModel = viewModel, orientation = orientation,
        captchaHolder = captchaHolder, toastProvider = toastProvider,
        callbacks = VideoEventCallbacks(
            onPlayNext = { url, title, isSwitch ->
                currentUrl = url
                setUpUrl(url, title)
                if (isSwitch) loadMatchingSubtitle(title)
            },
            onSheetClosed = { sheet = null },
            onEpisodeListChanged = { episodeListVersion++ },
            onShowCaptcha = { showCaptchaDialog() },
            onSingleDiscarded = {
                showDiscardSnack("已移出列表") { viewModel.undoDiscard() }
            },
            onAllDiscarded = { delayMs ->
                controller.pause()
                showDiscardSnack("已全部移出列表，${delayMs / 1000}秒后自动退出") {
                    viewModel.undoDiscard()
                    autoExit = null   // 撤回即取消倒计时
                }
                autoExit = delayMs
            },
            onDismissSnackbars = {
                snackbarHostState.currentSnackbarData?.dismiss()
                autoExit = null   // 退页前取消倒计时，杜绝二次 back
            },
            onFinishWithResult = finishWithResult,
            onUserRotate = { orientation.onUserRotate(isCurrentlyLandscape()) },
        ),
    )

    // 自动隐藏：播放中 3.5s 无交互隐藏；任何交互复位
    LaunchedEffect(controlsVisible, snap.isPlaying, sheet, interactionTick) {
        if (controlsVisible && snap.isPlaying && sheet == null) {
            delay(VideoTiming.CONTROLS_AUTO_HIDE_MS.milliseconds); controlsVisible = false
        }
    }

    // 手势 toast（音量/亮度/快进快退）随手势结束自动消失：
    // 连续手势期间更新流重置计时，停止 1s 后清除
    LaunchedEffect(gestureToast) {
        if (gestureToast != null) {
            delay(VideoTiming.FEEDBACK_HOLD_MS.milliseconds)
            gestureToast = null
        }
    }

    // 播放意图守卫：非 PIP 期快照即真相；PIP 内仅悬浮窗控制条可改意图。
    // 进窗过渡期若仍被旧桥接暂停（onPause 早于回调），此处按意图补播，不与用户暂停打架
    var desiredPlaying by remember { mutableStateOf(true) }
    LaunchedEffect(snap.isPlaying, pipActive) {
        if (!pipActive) desiredPlaying = snap.isPlaying
    }
    LaunchedEffect(pipActive, snap.isPlaying, desiredPlaying) {
        // resume() 走 onVideoResume 保位路径；play() 是冷启动路径会从 0 重播
        if (pipActive && desiredPlaying && !snap.isPlaying) controller.resume()
    }

    // 锁定态解锁按钮自动隐藏（同控制层 3.5s 语义）
    LaunchedEffect(locked, unlockVisible, interactionTick) {
        if (locked && unlockVisible) {
            delay(VideoTiming.CONTROLS_AUTO_HIDE_MS.milliseconds)
            unlockVisible = false
        }
    }

    // PIP 控制桥装配：悬浮窗 RemoteAction 广播 → Activity 接收器 → 此处 controller
    LaunchedEffect(controller, pipHolder) {
        // PIP 悬浮窗快退/快进步进 15s（与双击三区步进一致）
        pipHolder.onRewind = { controller.seekRelative(-forwardRewindIncrementMs) }
        pipHolder.onToggle = {
            desiredPlaying = !controller.stateFlow.value.isPlaying
            controller.togglePlayPause()
        }
        // X 关闭悬浮窗且未回前台：按非播放意图暂停（部分 ROM 不立即销毁 Activity）
        pipHolder.onPauseRequested = {
            desiredPlaying = false
            controller.pause()
        }
        pipHolder.onForward = { controller.seekRelative(forwardRewindIncrementMs) }
        // 实时读宿主 currentState（快照有 500ms tick 延迟，PIP 图标刷新要求即时值）
        pipHolder.isPlaying = {
            controller.withHost { host ->
                host.currentState == GSYVideoView.CURRENT_STATE_PLAYING ||
                        host.currentState == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START
            } ?: false
        }
    }

    // 全部移出自退：唯一退页出口。滑除只收起胶囊、不动 autoExit，故倒计时继续、到点仍退页
    //（与旧页 VideoActivity 的 SWIPE/TIMEOUT 都 performBack 语义一致）
    LaunchedEffect(autoExit) {
        val delayMs = autoExit ?: return@LaunchedEffect
        delay(delayMs.milliseconds)
        viewModel.back(controller.stateFlow.value.currentPosition)
    }

    // back：Sheet 优先关闭；否则存历史退出
    BackHandler {
        if (sheet != null) sheet = null
        else viewModel.back(controller.stateFlow.value.currentPosition)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 浮层语义 token 注入：视频控制层叠在画面上，需要与常规页面相反的
        // 「压暗内容」语言（见 VideoOverlayColors KDoc）；子树内统一取 token，
        // 不再散落 WHITE_40/BLACK_60 之类按透明度命名的色值
        VideoOverlayTheme.Colors {
            // 手势+tap 为 Surface 之上 sibling 叠加层（顶层 Compose 节点先收触摸）
            Box(Modifier.matchParentSize()) {
                GSYPlayerSurface(controller, Modifier.matchParentSize())
                Box(
                    Modifier
                        .matchParentSize()
                        // 三向手势（横滑 seek / 纵滑音量亮度 / tap）全归本仓单层：
                        // 库 gsyGestureControl 纵向灵敏度写死（音量一屏 300%）不可调，
                        // 已整体弃用；分两层必现「横滑误触双击」，见 videoGestures KDoc
                        // 锁定态换成 tap-only 层（与 videoGestures 互斥，绝不同时在场）：
                        // seek/音量/亮度全禁，但「点任意处唤出解锁按钮」这个入口必须留着，
                        // 否则锁定即死屏（点不出解锁按钮，也解不开锁）
                        .then(
                            if (locked) {
                                Modifier.videoUnlockTap {
                                    unlockVisible = true
                                    interactionTick++
                                }
                            } else {
                                Modifier.videoGestures(
                                    controller = controller,
                                    scaleFactor = VideoGesture.SEEK_SCALE_FACTOR,
                                    volumeScaleFactor = VideoGesture.VOLUME_SCALE_FACTOR,
                                    brightnessScaleFactor = VideoGesture.BRIGHTNESS_SCALE_FACTOR,
                                    onSeekUpdate = { target, delta, dur ->
                                        val now = SystemClock.uptimeMillis()
                                        if (now - seekDragThrottleMs[0] >= 100L) {
                                            seekDragThrottleMs[0] = now
                                            seekFeedback = SeekFeedback(target, dur, delta)
                                            interactionTick++
                                        }
                                    },
                                    onSeekEnd = { target ->
                                        // 拖动结束前不 seek：当前位置即拖起点的近似，用于终值 delta
                                        val st = controller.stateFlow.value
                                        val dur = st.duration.coerceAtLeast(0L)
                                        val fromMs = st.currentPosition
                                        controller.seekTo(target)
                                        if (dur > 0L) {
                                            seekFeedback = SeekFeedback(
                                                target.coerceIn(0L, dur), dur, target - fromMs
                                            )
                                        }
                                        interactionTick++
                                    },
                                    onLevelUpdate = { g ->
                                        gestureToast = g
                                        interactionTick++
                                    },
                                    // locked 分支不可达（锁定态整层已换成 videoUnlockTap），
                                    // 保留作为防御：万一 tap 迟到，语义也该是唤出解锁而非掀控制层
                                    onTap = {
                                        if (locked) {
                                            unlockVisible = true
                                            interactionTick++
                                        } else {
                                            sheet?.let { sheet = null }
                                                ?: run { controlsVisible = !controlsVisible }
                                            interactionTick++
                                        }
                                    },
                                    // 分区宽度用回调回传的手势层当前宽度，不用 windowWidthPx：
                                    // 后者是组合期快照，旋转/分屏后手势协程里拿到的还是旧值
                                    onDoubleTap = { off, widthPx ->
                                        when {
                                            off.x < widthPx * 0.3f ->
                                                seekFeedbackMs(-forwardRewindIncrementMs)

                                            off.x < widthPx * 0.6f ->
                                                controller.togglePlayPause()

                                            else -> seekFeedbackMs(forwardRewindIncrementMs)
                                        }
                                        interactionTick++
                                    },
                                )
                            }
                        )
                )
            }

            // 控制层与进度条同层级、随控显隐（不再常驻）；视频画面保持全屏不垫边。
            // 顶栏避让对齐旧 VideoActivity 语义且用「常量」insets：竖屏按忽略可见性的
            // statusBars/cutout 高度避让刘海，横屏 top 恒 0（仅避底部导航栏）——
            // safeDrawing 对系统栏可见性敏感，sheet 的 Popup 子窗口唤出状态栏时
            // top inset 会从 0 跳变为状态栏高度，导致顶栏下移。
            // 显隐无动画（即时响应点击）；PIP 窗内与锁定态不渲染控制层
            if (controlsVisible && !locked && !pipActive) {
                val controlsInsets = if (isCurrentlyLandscape()) {
                    WindowInsets.navigationBars
                } else {
                    WindowInsets.statusBarsIgnoringVisibility
                        .union(WindowInsets.displayCutout)
                        .union(WindowInsets.navigationBars)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(
                            controlsInsets.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Bottom
                            )
                        )
                ) {
                    VideoControlsOverlay(
                        controller = controller,
                        snap = snap,
                        state = state,
                        episodeCount = viewModel.videoList.size,
                        repeatMode = repeatMode,
                        speed = speed,
                        aspectName = ASPECT_NAMES[aspectIndex],
                        hideLoading = viewModel.hideLoading,
                        // seek 反馈胶囊与本层中央播放/重播按钮同占正中：反馈在场时让位
                        hideCenterIcon = seekFeedback != null,
                        callbacks = VideoControlCallbacks(
                            onBack = { viewModel.back(controller.stateFlow.value.currentPosition) },
                            onStar = { viewModel.toggleCurrentVideoStar() },
                            onDiscard = {
                                sheet = null
                                controller.withHost { it.setSubtitleEnabled(false) }
                                viewModel.discardCurrentVideo(controller.stateFlow.value.currentPosition)
                            },
                            onExternal = { launchExternalVideo(null) },
                            onSubtitle = { sheet = VideoSheet.SUBTITLE },
                            onMore = { sheet = VideoSheet.MORE },
                            onLock = {
                                locked = true
                                controlsVisible = false
                                unlockVisible = false
                            },
                            onAction = { action ->
                                when (action) {
                                    VideoAction.ROTATE_SCREEN -> orientation.onUserRotate(
                                        isCurrentlyLandscape()
                                    )

                                    VideoAction.SPEED -> sheet = VideoSheet.SPEED
                                    VideoAction.REPEAT -> sheet = VideoSheet.REPEAT
                                    VideoAction.ASPECT -> sheet = VideoSheet.SCALE
                                    VideoAction.PIP -> enterPip()
                                }
                            },
                        ),
                        modifier = Modifier.fillMaxSize(),
                        onAnchorTopChanged = { anchorTopPx = it },
                    )

                    VideoSeekBarRow(
                        controller = controller,
                        urlProvider = { currentUrl },
                        cacheDir = context.cacheDir,
                        headersProvider = ::playbackHeaders,
                        seekPreviewEnabled = params.videoAttribute.seekPreview,
                        state = state,
                        snap = snap,
                        callbacks = VideoSeekBarCallbacks(
                            onInteract = {
                                // 底部 Slider 路径与横滑手势共用 100ms 节流：onValueChange 每 move（~60Hz）
                                // 直写 interactionTick 会使自动隐藏 Effect 60Hz 重启，节流后 ≤10 次/秒
                                val now = SystemClock.uptimeMillis()
                                if (now - seekDragThrottleMs[0] >= 100L) {
                                    seekDragThrottleMs[0] = now
                                    interactionTick++
                                }
                            },
                            onPrev = {
                                viewModel.playNextVideo(
                                    false,
                                    controller.stateFlow.value.currentPosition
                                )
                            },
                            onNext = {
                                viewModel.playNextVideo(
                                    true,
                                    controller.stateFlow.value.currentPosition
                                )
                            },
                            onSeekPreview = { target, delta, dur ->
                                val now = SystemClock.uptimeMillis()
                                if (now - seekDragThrottleMs[0] >= 100L) {
                                    seekDragThrottleMs[0] = now
                                    seekFeedback = SeekFeedback(target, dur, delta)
                                    interactionTick++
                                }
                            },
                            onSeekPreviewEnd = { seekFeedback = null },
                        ),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }

            // 锁定态：全层隐藏，仅留右上角解锁按钮（与锁定入口同角）
            if (locked && unlockVisible) {
                VideoControlButton(
                    Icons.Rounded.LockOpen, "解锁",
                    // 解锁同时把控制层请回来：否则解完锁画面仍是空屏，
                    // 用户得再盲点一下才知道解锁生效了（自动隐藏 Effect 照旧 3.5s 后收起）
                    onClick = {
                        locked = false
                        unlockVisible = false
                        controlsVisible = true
                        interactionTick++
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                )
            }

            VideoFeedbackLayer(gestureToast)
            SeekFeedbackHost(seekFeedback != null, seekFeedback)

            VideoSheetsHost(
                sheet = sheet,
                onDismiss = { sheet = null },
                callbacks = SheetCallbacks(
                    onPickEpisode = { i ->
                        sheet = null
                        controller.withHost { it.setSubtitleEnabled(false) }
                        viewModel.playVideoAtIndex(i, controller.stateFlow.value.currentPosition)
                    },
                    // 倍速实时生效、Sheet 保持打开（可拖拽/scrim 关闭）
                    onSpeed = { v -> controller.setSpeed(v); speed = v },
                    onAspect = { i ->
                        aspectIndex = i
                        val types = intArrayOf(0, 1, 2, 3, 4)
                        controller.withHost {
                            GSYVideoType.setShowType(types[i])
                        }
                        controller.changeTextureViewShowType()
                        sheet = null
                    },
                    onRepeat = { mode ->
                        viewModel.setVideoRepeatMode(mode); repeatMode = mode; sheet = null
                    },
                    onSubtitleSearch = { keyword ->
                        subtitleCore.ensureInitialLoaded(state.searchedSubtitle, snap.duration)
                        if (keyword.isNotBlank()) viewModel.searchSubtitlesByName(
                            keyword,
                            snap.duration
                        )
                    },
                    onPickSubtitle = { item -> subtitleCore.applySubtitle(item) },
                    onOffsetDelta = { d -> viewModel.addSubtitleOffset(d) },
                    onOffsetReset = { viewModel.setSubtitleOffset(0L) },
                    onSubtitleStyle = { st ->
                        viewModel.updateSubtitleStyle(st)
                        subtitleCore.sync(viewModel.uiState.value)
                    },
                ),
                state = state,
                episodes = viewModel.videoList,
                episodeListVersion = episodeListVersion,
                repeatMode = repeatMode,
                speed = speed,
                aspectIndex = aspectIndex
            )

            CaptchaVideoDialogHost(captchaHolder)
            PlayerPickerHost(playerPicker) { pkg -> launchExternalVideo(pkg) }

            // 自制胶囊 Snackbar：底部靠右、锚在控制栏上方（本页无 Scaffold，故手动置入根 Box）；
            // 宽度内容驱动 + maxWidth 兜底，横屏不再出现文案与「撤回」间的大片空白（见 CapsuleSnackbar）
            // 锚定（Compose 等价于旧 VideoActivity 的 snackbar.anchorView = layout_bottom）：
            // 胶囊底边贴 ActionRow 顶边留 8dp 间隙，由实测锚点反推 bottom padding，
            // 不再手调定值；控制层隐藏/锁定/PIP 时锚点卸载，回落默认底部边距
            //（胶囊跳回底部，与旧页「仅控制栏可见时才锚定」语义一致）
            val anchor = anchorTopPx?.takeIf { controlsVisible && !locked && !pipActive }
            val snackbarBottomPadding = with(LocalDensity.current) {
                if (anchor == null) {
                    16.dp
                } else {
                    // 胶囊底边目标 = 根底边 - 锚点顶边 + 间隙；再扣除 navigationBarsPadding 已避的导航栏
                    val targetPx =
                        LocalWindowInfo.current.containerSize.height - anchor + 8.dp.toPx()
                    // 1.13 起 getBottom 直接返回 px（Int），无需再 toPx()
                    val navPx = WindowInsets.navigationBars.getBottom(this)
                    (targetPx - navPx).coerceAtLeast(0f).toDp()
                }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(bottom = snackbarBottomPadding),
                snackbar = { data ->
                    CapsuleSnackbar(
                        data = data,
                        maxWidth = snackMaxWidth,
                        containerColor = videoOverlayColors.gestureContainer,
                        contentColor = videoOverlayColors.content,
                        actionColor = MaterialTheme.colorScheme.primary,
                    )
                },
            )
        }
    }
}

/**
 * 自制胶囊 Snackbar（替代 M3 Snackbar）：底部靠右、内容驱动的圆角胶囊。
 *
 * M3 Snackbar 的容器宽度是「约束驱动」的：内部 Layout 取 `min(约束最大宽, 640dp)`，
 * 且「撤回」按钮恒贴右缘放置，导致横屏短文案时文字与按钮之间空出一大截，
 * 且无法通过 min/max 修饰符修正（min 会压缩文本测量区，竖屏长文案时文字与按钮挤在一起）。
 *
 * 此处自建胶囊：Row 无 weight，宽度天然内容驱动——短文案胶囊窄、无空白；
 * 长文案到 [maxWidth] 上限才换行并省略（至多 2 行）；横竖屏、分屏、折叠屏均自适应。
 *
 * 交互语义与原实现一致：action 点击 = performAction + dismiss；横滑超 40px = 滑除收起。
 * 配色取本页浮层 token（[VideoOverlayTheme] 同源），不再单点硬编码 BLACK_60/ACCENT。
 */
@Composable
private fun CapsuleSnackbar(
    data: SnackbarData,
    maxWidth: Dp,
    containerColor: Color,
    contentColor: Color,
    actionColor: Color,
) {
    Row(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .heightIn(min = 48.dp)
            .background(containerColor, RoundedCornerShape(999.dp))
            .pointerInput(data) {
                // M3 Snackbar 本身无滑除能力，滑除是本仓自造交互；
                // 沿用原手写实现的 40px 阈值与「滑除即收起」语义
                detectHorizontalDragGestures { change, drag ->
                    change.consume()
                    if (abs(drag) > 40f) data.dismiss()
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = data.visuals.message,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        data.visuals.actionLabel?.let { label ->
            TextButton(
                onClick = {
                    data.performAction()
                    data.dismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = actionColor),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(text = label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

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
