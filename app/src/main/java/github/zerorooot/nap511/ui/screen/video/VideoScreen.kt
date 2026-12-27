package github.zerorooot.nap511.ui.screen.video

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerEvent
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSurface
import com.shuyu.gsyvideoplayer.compose.native_.gsyGestureControl
import com.shuyu.gsyvideoplayer.compose.native_.rememberGSYPlayerController
import com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleStyle
import com.shuyu.gsyvideoplayer.video.StandardGSYVideoPlayer
import com.shuyu.gsyvideoplayer.video.base.GSYVideoControlView
import com.shuyu.gsyvideoplayer.video.base.GSYVideoView
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.data.model.VideoInfoBean
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.data.network.client.VideoErrorMapper
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.activity.helper.ExoPlayerInitializer
import github.zerorooot.nap511.ui.activity.helper.OrientationCoordinator
import github.zerorooot.nap511.ui.activity.helper.SubtitleCore
import github.zerorooot.nap511.ui.activity.helper.SubtitlePlayerBridge
import github.zerorooot.nap511.ui.activity.helper.VideoPreviewController
import github.zerorooot.nap511.ui.activity.helper.buildEpisodeTitles
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.CaptchaVideoDialogHost
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.player.PlayerPickerHolder
import github.zerorooot.nap511.ui.player.PlayerPickerHost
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

    // 调用时刻实时读朝向（Resources 实例可变，不冻结首次组合）
    fun isCurrentlyLandscape() =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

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
    var snack by remember { mutableStateOf<SnackMsg?>(null) }

    /** 双击跳变后构造合成 Progress 反馈（toast+细条；不触发预览） */
    fun seekFeedback(deltaMs: Long) {
        controller.seekRelative(deltaMs)
        val st = controller.stateFlow.value
        val dur = st.duration.coerceAtLeast(0L)
        gestureToast = GSYGestureUpdate(
            GSYGestureType.Progress, 0f,
            (st.currentPosition + deltaMs).coerceIn(0L, dur), dur)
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
            override fun applySource(s: com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleSource) {
                controller.withHost { it.setSubtitleSource(s) }
            }

            override fun setEnabled(e: Boolean) {
                controller.withHost { it.setSubtitleEnabled(e) }
            }

            override fun setOffsetMs(ms: Long) {
                controller.withHost { it.setSubtitleOffsetMs(ms) }
            }

            override fun applyStyle(st: SubtitleStyleBean) {
                controller.withHost { applySubtitleStyleCompat(it, st) }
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

    // 拦截器初始化先于 setUp Effect（回调读 stateFlow）
    LaunchedEffect(viewModel) {
        ExoPlayerInitializer.initGSYExoPlayerWithOkHttp { url, ct, body ->
            viewModel.handleInterceptorError(
                controller.stateFlow.value.currentPosition,
                url,
                ct,
                body
            )
        }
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

    VideoPlayerEventEffects(
        controller = controller, viewModel = viewModel, orientation = orientation,
        captchaHolder = captchaHolder, toastProvider = toastProvider,
        onPlayNext = { url, title, isSwitch ->
            currentUrl = url
            setUpUrl(url, title)
            if (isSwitch) loadMatchingSubtitle(title)
        },
        onSheetClosed = { sheet = null },
        onEpisodeListChanged = { episodeListVersion++ },
        onShowCaptcha = { showCaptchaDialog() },
        onSingleDiscarded = { snack = SnackMsg("已移出列表", undo = true) },
        onAllDiscarded = { delayMs ->
            controller.pause()
            snack = SnackMsg(
                "已全部移出列表，${delayMs / 1000}秒后自动退出",
                undo = true,
                autoExitMs = delayMs
            )
        },
        onDismissSnackbars = { snack = null },
        onFinishWithResult = finishWithResult,
        onUserRotate = { orientation.onUserRotate(isCurrentlyLandscape()) },
    )

    // 自动隐藏：播放中 3.5s 无交互隐藏；任何交互复位
    LaunchedEffect(controlsVisible, snap.isPlaying, sheet, interactionTick) {
        if (controlsVisible && snap.isPlaying && sheet == null) {
            delay(3500.milliseconds); controlsVisible = false
        }
    }

    // 手势 toast（音量/亮度/快进快退）随手势结束自动消失：
    // 连续手势期间更新流重置计时，停止 1s 后清除
    LaunchedEffect(gestureToast) {
        if (gestureToast != null) {
            delay(1000.milliseconds)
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
            delay(3500.milliseconds)
            unlockVisible = false
        }
    }

    // PIP 控制桥装配：悬浮窗 RemoteAction 广播 → Activity 接收器 → 此处 controller
    LaunchedEffect(controller, pipHolder) {
        // PIP 悬浮窗快退/快进步进 10s（同 Mpv-infinity）；双击三区步进保持 15s
        pipHolder.onRewind = { controller.seekRelative(-10000) }
        pipHolder.onToggle = {
            desiredPlaying = !controller.stateFlow.value.isPlaying
            controller.togglePlayPause()
        }
        // X 关闭悬浮窗且未回前台：按非播放意图暂停（部分 ROM 不立即销毁 Activity）
        pipHolder.onPauseRequested = {
            desiredPlaying = false
            controller.pause()
        }
        pipHolder.onForward = { controller.seekRelative(10000) }
        // 实时读宿主 currentState（快照有 500ms tick 延迟，PIP 图标刷新要求即时值）
        pipHolder.isPlaying = {
            controller.withHost { host ->
                host.currentState == GSYVideoView.CURRENT_STATE_PLAYING ||
                    host.currentState == GSYVideoView.CURRENT_STATE_PLAYING_BUFFERING_START
            } ?: false
        }
    }

    // 全部移出自退：仅超时→back（协程语义）；撤回/滑除不退
    LaunchedEffect(snack) {
        val s = snack ?: return@LaunchedEffect
        if (s.autoExitMs != null) {
            delay(s.autoExitMs.milliseconds)
            viewModel.back(controller.stateFlow.value.currentPosition)
        }
    }

    // back：Sheet 优先关闭；否则存历史退出
    BackHandler {
        if (sheet != null) sheet = null
        else viewModel.back(controller.stateFlow.value.currentPosition)
    }

    val episodeTitles = remember(episodeListVersion, viewModel.videoList.size) {
        buildEpisodeTitles(viewModel.videoList)
    }

    Box(Modifier
        .fillMaxSize()
        .background(Color.Black)) {
        // 手势+tap 为 Surface 之上 sibling 叠加层（顶层 Compose 节点先收触摸）
        Box(Modifier.matchParentSize()) {
            GSYPlayerSurface(controller, Modifier.matchParentSize())
            Box(
                Modifier
                    .matchParentSize()
                    // 锁定后摘除手势层；tap 层保留但改为「唤出解锁按钮」语义
                    .then(
                        if (locked) Modifier
                        else Modifier.gsyGestureControl(
                            controller,
                            onGestureUpdate = { g ->
                                gestureToast = g
                                interactionTick++
                            })
                    )
                    .pointerInput(controller) {
                        detectTapGestures(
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
                            onDoubleTap = { off ->
                                if (!locked) {
                                    val w = context.resources.displayMetrics.widthPixels
                                    when {
                                        off.x < w * 0.3f -> seekFeedback(-15000L)
                                        off.x < w * 0.6f -> controller.togglePlayPause()
                                        else -> seekFeedback(15000L)
                                    }
                                    interactionTick++
                                }
                            },
                        )
                    }
            )
            }

        // 控制层与进度条同层级、随控显隐（不再常驻）；safeDrawing 上/下 insets
        // 避让刘海/状态栏与导航栏（同旧 VideoActivity 顶栏避让语义），视频画面保持全屏不垫边
        // 显隐无动画（即时响应点击）；PIP 窗内与锁定态不渲染控制层
        if (controlsVisible && !locked && !pipActive) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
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
                    callbacks = VideoControlCallbacks(
                        onBack = { viewModel.back(controller.stateFlow.value.currentPosition) },
                        onTitle = { sheet = VideoSheet.EPISODE },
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
                    onRotate = { orientation.onUserRotate(isCurrentlyLandscape()) },
                        onSpeed = { sheet = VideoSheet.SPEED },
                        onRepeat = { sheet = VideoSheet.REPEAT },
                        onAspect = { sheet = VideoSheet.SCALE },
                        onAction = { action ->
                            when (action) {
                                VideoAction.ROTATE_SCREEN -> orientation.onUserRotate(
                                    isCurrentlyLandscape()
                                )

                                VideoAction.SPEED -> sheet = VideoSheet.SPEED
                                VideoAction.REPEAT -> sheet = VideoSheet.REPEAT
                                VideoAction.ASPECT -> sheet = VideoSheet.SCALE
                                VideoAction.PIP -> enterPip()
                                else -> Unit
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )

                VideoSeekBarRow(
                    controller = controller,
                    urlProvider = { currentUrl },
                    cacheDir = context.cacheDir,
                    headersProvider = ::playbackHeaders,
                    seekPreviewEnabled = params.videoAttribute.seekPreview,
                    state = state,
                    snap = snap,
                    onInteract = { interactionTick++ },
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
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        // 锁定态：全层隐藏，仅留右上角解锁按钮（与锁定入口同角）
        if (locked && unlockVisible) {
            ControlButton(
                Icons.Rounded.LockOpen, "解锁",
                onClick = { locked = false; unlockVisible = false; interactionTick++ },
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            )
        }

        // 手势反馈层：中心 toast + 底部非交互细进度条 + 拖动缩略图预览；
        // 独立于控制层显隐（控制层隐藏时横滑/双击也有反馈）
        gestureToast?.let { g ->
            if (g.type != GSYGestureType.None) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .background(Color(0x99000000))
                        .padding(12.dp)
                ) {
                    Text(gestureToastText(g), color = Color.White)
                }
                // 细进度条：仅反馈期显示，非交互
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                        )
                ) {
                    val liveRatio = if (snap.duration > 0)
                        (snap.currentPosition.toDouble() / snap.duration)
                            .toFloat().coerceIn(0f, 1f) else 0f
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { liveRatio },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = Color.White,
                        trackColor = Color(0x33FFFFFF),
                    )
                }
            }
        }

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
                    controller.withHost { p ->
                        com.shuyu.gsyvideoplayer.utils.GSYVideoType.setShowType(types[i])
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
                onOpenSheet = { sheet = it },
            ),
            state = state,
            episodeTitles = episodeTitles,
            episodeListVersion = episodeListVersion,
            repeatMode = repeatMode,
            speed = speed,
            durationMs = snap.duration,
        )

        CaptchaVideoDialogHost(captchaHolder)
        PlayerPickerHost(playerPicker) { pkg -> launchExternalVideo(pkg) }

        // Snackbar：右下角半透明胶囊（bg_discard_capsule 视觉等价）；滑除仅收起不退
        snack?.let { s ->
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 120.dp)
                    .background(Color(0xCC424242), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .pointerInput(s) {
                        detectHorizontalDragGestures { change, drag ->
                            change.consume()
                            if (abs(drag) > 40f) snack = null
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(s.message, color = Color.White)
                if (s.undo) {
                    TextButton(onClick = { snack = null; viewModel.undoDiscard() }) {
                        Text("撤回", color = Color(0xFF80CBC4))
                    }
                }
            }
        }
    }
}

private data class SnackMsg(
    val message: String,
    val undo: Boolean = false,
    val autoExitMs: Long? = null,
)

/** 字幕样式应用 + 字体/加粗反射桥（cast 放宽 TextView；失败降级仅 XLog） */
private fun applySubtitleStyleCompat(player: StandardGSYVideoPlayer, style: SubtitleStyleBean) {
    player.setSubtitleStyle(
        GSYSubtitleStyle.Builder()
            .setTextSizeSp(style.textSizeSp)
            .setTextColor(style.textColor)
            .setBackgroundColor(style.backgroundColor)
            .build()
    )
    runCatching {
        val field = GSYVideoControlView::class.java.getDeclaredField("mSubtitleView")
        field.isAccessible = true
        (field.get(player) as? android.widget.TextView)?.setTypeface(
            style.fontFamily.typeface,
            if (style.isBold) Typeface.BOLD else Typeface.NORMAL,
        )
    }
}

/**
 * 事件编排收纳：uiEvent 收集 + events 收集 + 尺寸兜底。
 * 不按值接收快照，事件时刻读 controller.stateFlow.value。
 */
@Composable
private fun VideoPlayerEventEffects(
    controller: GSYPlayerController,
    viewModel: VideoViewModel,
    orientation: OrientationCoordinator,
    captchaHolder: CaptchaHolder,
    toastProvider: ToastProvider,
    onPlayNext: (String, String, Boolean) -> Unit,
    onSheetClosed: () -> Unit,
    onEpisodeListChanged: () -> Unit,
    onShowCaptcha: () -> Unit,
    onSingleDiscarded: () -> Unit,
    onAllDiscarded: (Long) -> Unit,
    onDismissSnackbars: () -> Unit,
    onFinishWithResult: (VideoUiEvent.FinishWithResult) -> Unit,
    onUserRotate: () -> Unit,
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
                        onSheetClosed()                 // 同旧 hideAllDrawers
                    }
                    if (event.videoUrl.isEmpty()) {
                        // 不再 setUp("")
                        toastProvider.showToast("获取视频链接失败，视频可能被删除，请刷新重试！")
                        viewModel.onEpisodeLoadError()
                    } else {
                        onPlayNext(event.videoUrl, event.title, event.isEpisodeSwitch)
                    }
                }

                is VideoUiEvent.Toast -> toastProvider.showToast(event.message)
                is VideoUiEvent.RotateScreen -> onUserRotate()
                is VideoUiEvent.ShowCaptchaDialog -> onShowCaptcha()
                is VideoUiEvent.EpisodeListUpdated -> onEpisodeListChanged()
                is VideoUiEvent.SingleVideoDiscarded -> onSingleDiscarded()
                is VideoUiEvent.AllVideosDiscarded -> onAllDiscarded(event.autoExitDelayMs)
                is VideoUiEvent.FinishWithResult -> {
                    onDismissSnackbars(); onFinishWithResult(event)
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

/**
 * 底栏行：播控三连 [PREV][PLAY_PAUSE][NEXT] + 时间 + Slider + 总时长（复议）；
 * 持有 preview controller 与 Slider 状态。
 */
@Composable
private fun VideoSeekBarRow(
    controller: GSYPlayerController,
    urlProvider: () -> String,
    cacheDir: java.io.File,
    headersProvider: () -> Map<String, String>,
    seekPreviewEnabled: Boolean,
    state: VideoUiState,
    snap: com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSnapshot,
    onInteract: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    var previewFrame by remember { mutableStateOf<Bitmap?>(null) }
    var previewRatio by remember { mutableFloatStateOf(-1f) }
    var draggingRatio by remember { mutableFloatStateOf(-1f) }

    // provider 不捕获入参值——durationProvider 读 stateFlow，
    // urlProvider 为 VideoScreen 委托 lambda（实时读，切集跟随）
    val preview = remember(controller, seekPreviewEnabled) {
        VideoPreviewController(
            urlProvider = urlProvider,
            durationProvider = { controller.stateFlow.value.duration },
            cacheDir = cacheDir,
            headerProvider = headersProvider,
            enabled = seekPreviewEnabled,
        )
    }
    LaunchedEffect(preview) {
        preview.onFrame = { previewFrame = it }
        // 新目标帧登记抽取即清旧帧：浮层切 loading 占位，杜绝旧图冒充新位置
        preview.onFrameLoading = { previewFrame = null }
        preview.onDragRatio = { previewRatio = it ?: -1f }
    }
    androidx.compose.runtime.DisposableEffect(preview) { onDispose { preview.release() } }

    val durationMs = snap.duration.coerceAtLeast(0L)
    val livedProgress = if (durationMs > 0)
        (snap.currentPosition.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else 0f
    // 无上一集/下一集时直接隐藏按钮（不保留置灰态）
    val prevVisible = state.hasPrev && !state.isLoadingEpisode
    val nextVisible = state.hasNext && !state.isLoadingEpisode

    Box(modifier) {
        VideoPreviewOverlay(
            bitmap = previewFrame, ratio = previewRatio, durationMs = durationMs,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 56.dp),
        )
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (prevVisible) {
                ControlButton(
                    Icons.Rounded.SkipPrevious, "上一集",
                    onClick = { onPrev(); onInteract() },
                    size = 40.dp,
                )
            }
            ControlButton(
                if (snap.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                "播放/暂停",
                onClick = { controller.togglePlayPause(); onInteract() },
                size = 40.dp,
            )
            if (nextVisible) {
                ControlButton(
                    Icons.Rounded.SkipNext, "下一集",
                    onClick = { onNext(); onInteract() },
                    size = 40.dp,
                )
            }
            Text(
                formatTimeMs(snap.currentPosition), color = Color.White,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Box(Modifier.weight(1f)) {
                val buffer = (snap.bufferPercent / 100f).coerceIn(0f, 1f)
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { buffer },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(2.dp),
                    color = Color(0x66FFFFFF),
                    trackColor = Color.Transparent,
                )
                Slider(
                    value = if (draggingRatio >= 0f) draggingRatio else livedProgress,
                    onValueChange = { v ->
                        if (draggingRatio < 0f) preview.onStartTracking()   // 首帧激活
                        draggingRatio = v
                        preview.onProgressChanged(v)
                        onInteract()
                    },
                    onValueChangeFinished = {
                        val v = draggingRatio; draggingRatio = -1f
                        preview.onStopTracking()
                        if (v >= 0f) controller.seekTo((v * durationMs).toLong())
                    },
                    valueRange = 0f..1f,
                )
            }
            Text(
                formatTimeMs(durationMs), color = Color.White,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}
