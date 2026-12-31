package github.zerorooot.nap511.ui.activity

import android.annotation.SuppressLint
import github.zerorooot.nap511.util.sharedGson
import android.graphics.Rect
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.elvishew.xlog.XLog
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import com.shuyu.gsyvideoplayer.GSYVideoManager
import com.shuyu.gsyvideoplayer.listener.GSYSampleCallBack
import okhttp3.MediaType
import github.zerorooot.nap511.R
import github.zerorooot.nap511.ui.activity.helper.SubtitlePanelController
import github.zerorooot.nap511.ui.activity.helper.VideoDrawerController
import github.zerorooot.nap511.ui.player.ExoPlayerInitializer
import github.zerorooot.nap511.ui.player.seekpreview.VideoPreviewController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.dialog.CaptchaHolder
import github.zerorooot.nap511.ui.dialog.CaptchaVideoDialogHost
import github.zerorooot.nap511.ui.dialog.awaitVerification
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.ui.player.PlayerPickerHost
import github.zerorooot.nap511.ui.player.PlayerPickerHolder
import github.zerorooot.nap511.ui.player.MyGSYVideoPlayer
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.data.network.client.VideoErrorMapper
import github.zerorooot.nap511.ui.viewmodel.VideoUiEvent
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.util.VideoLaunchExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tv.danmaku.ijk.media.exo2.Exo2PlayerManager
import androidx.core.view.isVisible

/**
 * 视频播放界面 Activity
 * 
 * 核心功能包括：
 * 1. 沉浸式全屏视频播放与系统状态栏/刘海屏适配；
 * 2. 结合 GSYVideoPlayer 与 ExoPlayer 进行网络/本地视频播放控制；
 * 3. 关联 VideoViewModel 进行状态监听（集数切换、返回保存历史记录、UI 事件提示等）；
 * 4. 结合 SubtitlePanelController 与 VideoDrawerController 实现字幕设置与侧边抽屉菜单；
 * 5. 处理横竖屏旋转与返回按键逻辑。
 */
@AndroidEntryPoint
class VideoActivity : AppCompatActivity() {

    @Inject
    lateinit var toastProvider: ToastProvider

    /** 第三方播放器调起器（扫描/分派/调起/字幕导出单点） */
    @Inject
    lateinit var externalPlayerLauncher: ExternalPlayerLauncher

    /** 视频播放业务逻辑与状态管理 ViewModel */
    private val viewModel: VideoViewModel by viewModels()

    /** 播放器选择器状态持有者（非 Compose 宿主直接持有；Dialog 承载由 PlayerPickerHost 内部封装） */
    private val playerPicker = PlayerPickerHolder()

    /** 自定义 GSY 视频播放器控件 */
    private lateinit var videoPlayer: MyGSYVideoPlayer

    /** 字幕面板控制器（负责字幕下载、选择与样式绑定） */
    private lateinit var subtitlePanelController: SubtitlePanelController

    /** 侧边抽屉面板控制器（负责选集列表、画面设置、字幕面板等抽屉交互） */
    private lateinit var videoDrawerController: VideoDrawerController

    /** Seek 进度预览悬浮控制器（播放 URL 实时抽帧，请求头与播放请求同源） */
    private lateinit var videoPreviewController: VideoPreviewController

    /** 拦截器错误委托：经 ExoPlayerInitializer.init 注册的全局拦截器回调本页处理逻辑 */
    private val interceptorErrorHandler: (String, MediaType, String) -> Boolean =
        { url, contentType, errorBody ->
            viewModel.handleInterceptorError(
                currentPositionMs = videoPlayer.currentPositionWhenPlaying,
                url = url,
                contentType = contentType,
                errorBody = errorBody
            )
        }

    /** 115 账号安全验证码弹窗状态持有者（Dialog 承载由 CaptchaVideoDialogHost 内部封装，镜像播放器选择器宿主模式） */
    private val captchaHolder = CaptchaHolder()

    private lateinit var launchVideoParams: LaunchVideoParams

    /** 移除 Snackbar 引用（用于复用原生生命周期与及时清理） */
    private var activeSnackbar: Snackbar? = null

    private enum class OrientationState {
        PENDING,        // 等待自适应决策（首播或切集初始态）
        AUTO_APPLIED,   // 系统自适应已成功执行
        USER_LOCKED     // 用户已手动介入（永久锁定当前集，杜绝异步回调覆写）
    }

    private var currentOrientationState = OrientationState.PENDING

    /**
     * 规范屏幕方向策略：
     * - 横屏：SENSOR_LANDSCAPE (双向重力感应横屏)
     * - 竖屏：PORTRAIT (严格正向竖屏，绝不颠倒)
     */
    private fun applyOrientation(targetIsLandscape: Boolean) {
        XLog.d("VideoActivity applyOrientation: targetIsLandscape=$targetIsLandscape")
        requestedOrientation = if (targetIsLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /**
     * 统一更新控制栏按钮（上一集、下一集、移除按钮）的启用状态与视觉透明度
     * 完全依赖响应式 state.isLoadingEpisode 与列表边界，彻底消除分散变量带来的竞态
     */
    private fun updateControlButtonsState(state: VideoUiState = viewModel.uiState.value) {
        val prevEnabled = state.hasPrev && !state.isLoadingEpisode
        videoPlayer.findViewById<View>(R.id.prev_episode)?.apply {
            isEnabled = prevEnabled
            alpha = if (prevEnabled) 1.0f else 0.3f
        }

        val nextEnabled = state.hasNext && !state.isLoadingEpisode
        videoPlayer.findViewById<View>(R.id.next_episode)?.apply {
            isEnabled = nextEnabled
            alpha = if (nextEnabled) 1.0f else 0.3f
        }

        val discardEnabled =
            !state.isLoadingEpisode && state.fileBeanIndex in viewModel.videoList.indices
        videoPlayer.findViewById<View>(R.id.btn_discard)?.apply {
            isEnabled = discardEnabled
            alpha = if (discardEnabled) 1.0f else 0.4f
        }

        val starEnabled =
            !state.isLoadingEpisode && state.fileBeanIndex in viewModel.videoList.indices
        videoPlayer.findViewById<TextView>(R.id.btn_star)?.apply {
            isEnabled = starEnabled
            alpha = if (starEnabled) 1.0f else 0.4f
            if (state.isCurrentVideoStar) {
                text = "⭐"
                setTextColor(0xFFFFD700.toInt())
                setBackgroundResource(R.drawable.bg_star_inner_capsule_active)
            } else {
                text = "☆"
                setTextColor(0xFFE0E0E0.toInt())
                setBackgroundResource(R.drawable.bg_star_inner_capsule)
            }
        }

        // 外部播放按钮：切集加载中置灰（沿用现有 isEnabled+alpha 模式）
        val externalEnabled = !state.isLoadingEpisode
        videoPlayer.findViewById<View>(R.id.btn_external_play)?.apply {
            isEnabled = externalEnabled
            alpha = if (externalEnabled) 1.0f else 0.3f
        }
    }

    /**
     * 播放请求头单一来源：播放器 setUp 与预览抽帧（[VideoPreviewController]）共用，
     * 115 防盗链必需 Cookie + User-Agent；调用时现取，cookie 刷新自动跟随
     */
    private fun playbackHeaders(): HashMap<String, String> = hashMapOf(
        "cookie" to UserSessionManager.cookie,
        "User-Agent" to ConfigKeyUtil.USER_AGENT
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        // 启用 Edge-to-Edge 边缘到边缘全面屏设计
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_video)

        // ----------------------------------------------------
        // 1. 沉浸式全屏与刘海屏适配
        // ----------------------------------------------------
        // 隐藏系统状态栏，设置顶部边缘下滑可临时呼出状态栏（沉浸模式）
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.hide(WindowInsetsCompat.Type.statusBars())
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        // 允许全屏画面延伸到屏幕刘海/打孔区域（适配 Android 9+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        // ----------------------------------------------------
        // 2. 解析启动参数并初始化 ViewModel
        // ----------------------------------------------------
        val paramsJson = try {
            VideoLaunchExtras.readParams(intent)
        } catch (e: Exception) {
            XLog.e("VideoActivity: 启动参数解析失败", e)
            null
        }
        if (paramsJson == null) {
            // 启动参数缺失/损坏兜底：提示并退出，避免 fromJson(null) 裸崩溃
            XLog.e("VideoActivity: 启动参数缺失，无法播放")
            toastProvider.showToast("视频启动参数解析失败")
            finish()
            return
        }
        launchVideoParams = sharedGson.fromJson(paramsJson, LaunchVideoParams::class.java)
        XLog.w("VideoActivity: View 栈启动，categoryId=${launchVideoParams.categoryId}，视频数=${launchVideoParams.videoList.size}，直链模式=${launchVideoParams.videoAttribute.videoLinkMode}")

        // 初始化状态机为 PENDING
        currentOrientationState = OrientationState.PENDING
        viewModel.initParams(launchVideoParams)

        val videoInfo = launchVideoParams.videoInfo
        // 构建视频请求的网络 Http Header（单一来源 playbackHeaders，与预览抽帧共用）
        val headerMap = playbackHeaders()
        // 播放地址优先选择在线播放链接，若为空则退而使用下载链接
        val address = videoInfo.videoUrl.ifEmpty { videoInfo.downloadUrl }
        val title = videoInfo.fileName

        // ----------------------------------------------------
        // 3. 播放器控件绑定与底层内核 (ExoPlayer) 初始化
        // ----------------------------------------------------
        videoPlayer = findViewById(R.id.pre_video_player)
        // 根据 ViewModel 配置设置是否隐藏加载中的等待视图
        videoPlayer.setHideLoadingView(viewModel.hideLoading)

        // 绑定播放器真实尺寸监听 (包含 onVideoSizeChanged 与 onInfo 旋转角更新)
        videoPlayer.setOnVideoDimensionResolvedListener { width, height, rotation ->
            // 诊断：视频糊因排查——解码器实际分辨率 + 窗口宽 + 播放地址（与 VideoScreen 同口径）
            XLog.d("VideoBlurDiag: [View栈] decoded=${width}x$height rotation=$rotation windowWidthPx=${resources.displayMetrics.widthPixels} url=$address")
            viewModel.onRealVideoDimensionsLoaded(width, height, rotation)
        }

        // GSY Exo 内核与全局拦截监听单点延迟初始化（幂等，本页为播放路径之一）；
        // 错误委托装载（销毁时按身份清除）
        ExoPlayerInitializer.init()
        ExoPlayerInitializer.setErrorHandler(interceptorErrorHandler)

        // ----------------------------------------------------
        // 4. 动态为顶部控制栏 (layout_top) 设置系统边距避让 (WindowInsets)
        // ----------------------------------------------------
        val layoutTop = videoPlayer.findViewById<View>(R.id.layout_top)
        val baseTopHeight = (56 * resources.displayMetrics.density).toInt() // 56dp 标准原始高度
        ViewCompat.setOnApplyWindowInsetsListener(videoPlayer) { _, insets ->
            val isPortrait =
                resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val topInset = if (isPortrait) {
                // 即使状态栏已隐藏，getInsetsIgnoringVisibility 依然能准确获取状态栏高度
                val statusBars =
                    insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())
                val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                maxOf(statusBars.top, cutout.top)
            } else {
                0 // 横屏下顶部不需要状态栏避让
            }
            // 增加顶部内边距，并将控件总高度增加 topInset，防止标题和按钮被刘海遮挡
            layoutTop?.updatePadding(top = topInset)
            layoutTop?.updateLayoutParams {
                height = baseTopHeight + topInset
            }
            insets
        }

        // ----------------------------------------------------
        // 5. 播放器属性设置与按钮点击监听绑定
        // ----------------------------------------------------
        videoPlayer.apply {
            setUp(address, false, null, headerMap, title)
            // 音频焦点契约点 1：GSY 每实例字段默认 true，显式置 false，
            // 外部播放器抢焦点时内置播放器仅暂停不释放；切集 setUp 与外部调起前另有两处重设
            isReleaseWhenLossAudio = false
            titleTextView.visibility = View.VISIBLE
            titleTextView.isSelected = true // 开启文本跑马灯滚动效果
            seekRatio = 10f // 设置滑动手势快进/快退的灵敏比例
            backButton.visibility = View.VISIBLE
            isShowFullAnimation = false // 关闭全屏切换默认动画
            // 切集补头：playNext 现取 Cookie + UA（115 防盗链），provider 单点复用 playbackHeaders
            setHeadDataProvider { playbackHeaders() }

            // 全屏/旋转屏幕按钮
            fullscreenButton.setOnClickListener {
                rotateScreen()
            }
            // 顶部返回按钮
            backButton.setOnClickListener {
                performBack()
            }
            // 外部播放按钮：现算地址走 ExternalPlayerLauncher 单点分派
            findViewById<View>(R.id.btn_external_play)?.setOnClickListener {
                launchExternalVideo()
            }
            // 加星按钮 (微胶囊按钮)
            findViewById<View>(R.id.btn_star)?.setOnClickListener {
                viewModel.toggleCurrentVideoStar()
            }
            // 移除按钮 (胶囊按钮)
            findViewById<View>(R.id.btn_discard)?.setOnClickListener {
                videoPlayer.hideAllDrawers()
                videoPlayer.setSubtitleEnabled(false)
                viewModel.discardCurrentVideo(videoPlayer.currentPositionWhenPlaying)
            }
            // 上一集按钮
            findViewById<View>(R.id.prev_episode)?.setOnClickListener {
                playNextVideo(false)
            }
            // 下一集按钮
            findViewById<View>(R.id.next_episode)?.setOnClickListener {
                playNextVideo(true)
            }
        }

        // 绑定 GSY 播放回调并开始播放
        videoPlayer.setVideoAllCallBack(gSYErrorCallBack)
        videoPlayer.startPlayLogic()

        // Seek 进度预览：数据源为当前播放 URL（切集自动跟随），请求头与播放请求同源；
        // 开关经视频属性快照下发（播放中改设置不影响当前播放，下次打开生效）
        // 泛化接线：provider 接缝 + 浮层回调（行为等价，fromUser 过滤在转发层）
        videoPreviewController = VideoPreviewController(
            { videoPlayer.playingUrl },
            { videoPlayer.duration },
            videoPlayer.context.cacheDir,
            ::playbackHeaders,
            launchVideoParams.videoAttribute.seekPreview
        ).apply {
            onTrackingStarted = { previewLayoutView()?.isVisible = true }
            onFrame = { bitmap ->
                previewLayoutView()?.findViewById<ImageView>(R.id.preview_image)
                    ?.setImageBitmap(bitmap)
            }
            onDragRatio = ::positionPreviewByRatio
        }
        videoPlayer.setVideoPreviewController(videoPreviewController)

        // ----------------------------------------------------
        // 6. 控制器初始化（字幕与侧边抽屉）
        // ----------------------------------------------------
        subtitlePanelController = SubtitlePanelController(this, videoPlayer, viewModel, toastProvider)
        videoDrawerController =
            VideoDrawerController(this, videoPlayer, viewModel, subtitlePanelController)

        // 若传入了本地字幕列表，默认加载并应用首条本地字幕
        if (launchVideoParams.localSubtitleItem.isNotEmpty()) {
            // 为初次播放的视频匹配字幕（不显示 Toast）
            loadMatchingSubtitleForVideo(title)
        }

        // ----------------------------------------------------
        // 7. 系统返回键按压处理
        // ----------------------------------------------------
        onBackPressedDispatcher.addCallback(this) {
            // 如果侧边抽屉面板正处于显示状态，优先关闭抽屉；否则执行标准返回操作
            if (videoPlayer.isAnyDrawerShowing) {
                videoPlayer.hideAllDrawers()
            } else {
                performBack()
            }
        }

        // ----------------------------------------------------
        // 8. 观察 ViewModel 状态与 UI 事件
        // ----------------------------------------------------
        observeViewModel()

        // ----------------------------------------------------
        // 9. 播放器选择器宿主（非 Compose 宿主：零尺寸 ComposeView 承载组合，
        //    Sheet 窗口承载与清理由 PlayerPickerHost/ModalBottomSheet 内部封装，宿主仅一行调用）
        // ----------------------------------------------------
        findViewById<ComposeView>(R.id.player_picker_host).setContent {
            PlayerPickerHost(playerPicker) { pkg ->
                // 选择器选中 → 以 setPackage 重入分派（绕过默认值判定，防死循环）
                launchExternalVideo(setPackage = pkg)
            }
        }

        // ----------------------------------------------------
        // 10. 视频验证码弹窗宿主（镜像播放器选择器宿主：零尺寸 ComposeView 承载组合，
        //     Dialog 窗口由 CaptchaVideoDialogHost 内部封装，Activity 销毁时组合自动
        //     dispose、弹窗随之关闭，宿主零清理代码）
        // ----------------------------------------------------
        findViewById<ComposeView>(R.id.captcha_host).setContent {
            // 结果驱动重构：验证结果经 holder 一次性回调槽回传，
            // 回调体在 showCaptchaDialog() 处装配（含主线程切换）
            CaptchaVideoDialogHost(captchaHolder)
        }
    }

    /**
     * 订阅并监听 [VideoViewModel] 的状态 ([VideoViewModel.uiState]) 与单次 UI 事件 ([VideoViewModel.uiEvent])
     */
    private fun observeViewModel() {
        lifecycleScope.launch {
            // 在生命周期处于 STARTED 状态时收集数据，处于 STOPPED 时自动暂停
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 1. 监听 UI 状态变化
                launch {
                    viewModel.uiState.collect { state ->
                        // 更新抽屉菜单中选中的剧集索引
                        videoDrawerController.updateEpisodeSelectedIndex(state.fileBeanIndex)

                        // 统一更新控制栏按钮（上一集、下一集、移除按钮）的启用状态与透明度
                        updateControlButtonsState(state)

                        // 将最新的状态同步更新给字幕面板控制器
                        subtitlePanelController.bindState(state)
                    }
                }
                // 2. 监听单次 UI 事件
                launch {
                    viewModel.uiEvent.collect { event ->
                        when (event) {
                            // 屏幕自适应旋转请求
                            is VideoUiEvent.RequestOrientation -> {
                                XLog.d("VideoActivity receive RequestOrientation: targetIsLandscape=${event.targetIsLandscape}, currentState=$currentOrientationState")
                                // 核心门禁：只要用户未手动介入锁定，允许自适应执行与毫秒级纠偏
                                if (currentOrientationState != OrientationState.USER_LOCKED) {
                                    applyOrientation(event.targetIsLandscape)
                                    currentOrientationState = OrientationState.AUTO_APPLIED
                                }
                            }

                            // 切换播放下一集/上一集视频
                            is VideoUiEvent.PlayNext -> {
                                if (event.isEpisodeSwitch) {
                                    // 核心切集收拢点：新剧集统一复位为 PENDING，覆盖所有切集途径
                                    currentOrientationState = OrientationState.PENDING
                                    videoPlayer.hideAllDrawers()
                                }
                                videoPlayer.playNext(event.videoUrl, event.title)
                                // 音频焦点契约点 3：切集经 playNext 内部 setUp 后重设
                                // （幂等，重入再调无害）
                                videoPlayer.isReleaseWhenLossAudio = false
                                if (event.videoUrl.isEmpty()) {
                                    toastProvider.showToast("获取视频链接失败，视频可能被删除，请刷新重试！")
                                    viewModel.onEpisodeLoadError()
                                } else if (event.isEpisodeSwitch) {
                                    // 切换集数时的字幕联动：为新集数匹配并自动加载对应字幕
                                    loadMatchingSubtitleForVideo(event.title)
                                }
                            }

                            // 弹出 Toast 消息
                            is VideoUiEvent.Toast -> {
                                toastProvider.showToast(event.message)
                            }

                            // 旋转屏幕
                            is VideoUiEvent.RotateScreen -> {
                                rotateScreen()
                            }

                            // 弹出 115 账号安全验证码弹窗
                            is VideoUiEvent.ShowCaptchaDialog -> {
                                XLog.i("Video Activity ShowCaptchaDialog")
                                showCaptchaDialog()
                            }

                            // 选集列表变动，刷新选集抽屉
                            is VideoUiEvent.EpisodeListUpdated -> {
                                videoDrawerController.refreshEpisodeDrawer()
                            }

                            // 单个视频被移出列表，弹出撤回提示 Snackbar
                            is VideoUiEvent.SingleVideoDiscarded -> {
                                showDiscardSnackbar()
                            }

                            // 列表全部移除，暂停并进入延时自退流程
                            is VideoUiEvent.AllVideosDiscarded -> {
                                videoPlayer.onVideoPause()
                                showAllDiscardedSnackbar(event.autoExitDelayMs)
                            }

                            // 携带播放历史及结果返回上个界面
                            is VideoUiEvent.FinishWithResult -> {
                                activeSnackbar?.dismiss()
                                activeSnackbar = null
                                val returnIntent = Intent().apply {
                                    putExtra("videoHistory", event.videoHistoryJson)
                                    putExtra("toast", event.toast)
                                    putExtra("pickCode", event.pickCode)
                                    putExtra("cid", event.cid)
                                    putExtra("discard", event.discardJson)
                                    putExtra("star", event.starJson)
                                }
                                setResult(event.resultCode, returnIntent)
                                videoPlayer.setVideoAllCallBack(null)
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * 根据视频文件名自动寻找并联动本地对应的字幕文件
     *
     * @param videoFileName 当前/新集数的视频文件名（含后缀，如 "b.mp4"）
     */
    private fun loadMatchingSubtitleForVideo(
        videoFileName: String
    ) {
        // 先无条件关停播放器字幕，避免残留上一集字幕
        videoPlayer.setSubtitleEnabled(false)

        if (!launchVideoParams.videoAttribute.automaticSubtitle) return

        val matchedSubtitle = viewModel.matchingSubtitle(videoFileName)
        if (matchedSubtitle != null) {
            // 匹配到新集数对应的本地字幕：自动挂载应用
            subtitlePanelController.applySubtitle(matchedSubtitle, showToast = false)
        }
    }

    /**
     * 弹出 115 视频验证码弹窗（uiEvent ShowCaptchaDialog 触发）。
     *
     * 弹窗本身由 [CaptchaVideoDialogHost] 承载（零尺寸 ComposeView 宿主 + 内部 Dialog 窗口
     * 镜像播放器选择器宿主模式）；验证结果经 holder 一次性回调槽回传。
     *
     * 外层守卫「已显即忽略」**一行不删**：播放中弹窗展示期间 handleInterceptorError
     * （发射 ShowCaptchaDialog 前无任何守卫）的二次风控错误仍被此处忽略、零副作用；
     * 若删守卫，二次错误会落入 showCaptcha 的「已显回 false」→ performBack 误退页。
     * 「已显回 false」语义只服务外跳 911 桥接（awaitVerification），两道闸不可互替。
     *
     * 回调源自 WebView shouldInterceptRequest 的后台线程（非 Compose UI 事件），
     * 触碰播放器/退出前必须切回主线程，否则 CalledFromWrongThreadException。
     */
    private fun showCaptchaDialog() {
        if (captchaHolder.show.value) return
        // 释放视频播放器，停止 ExoPlayer 在后台重复重试请求
        GSYVideoManager.releaseAllVideos()
        captchaHolder.showCaptcha { success ->
            if (success) {
                lifecycleScope.launch(Dispatchers.Main) {
                    val currentInfo = viewModel.uiState.value.videoInfo
                    val address = currentInfo?.videoUrl?.ifEmpty { currentInfo.downloadUrl } ?: ""
                    val title = currentInfo?.fileName ?: ""
                    if (address.isNotEmpty()) {
                        videoPlayer.playNext(address, title)
                    } else {
                        viewModel.rePlayNewVideo()
                    }
                }
            } else {
                lifecycleScope.launch(Dispatchers.Main) {
                    performBack(toast = "验证取消", resultCode = RESULT_CANCELED)
                }
            }
        }
    }

    /** Seek 预览悬浮层根视图（视图仅转发，抽帧与调度逻辑内聚于 VideoPreviewController） */
    private fun previewLayoutView(): View? = videoPlayer.findViewById(R.id.preview_layout)

    /** 浮层水平跟随滑块：seekbar 轨道矩形映射进播放器坐标系，仅平移已布局好的悬浮层 */
    private fun positionPreviewByRatio(ratio: Float?) {
        val overlay = previewLayoutView() ?: return
        if (ratio == null) {
            overlay.isVisible = false
            return
        }
        val seekBar = videoPlayer.findViewById<SeekBar>(R.id.progress) ?: return
        val parent = overlay.parent as? ViewGroup ?: return
        val rect = Rect().also { seekBar.getDrawingRect(it) }
        parent.offsetDescendantRectToMyCoords(seekBar, rect)
        val trackWidth =
            (rect.width() - seekBar.paddingLeft - seekBar.paddingRight).coerceAtLeast(0)
        val thumbX = rect.left + seekBar.paddingLeft + (trackWidth * ratio).toInt()
        val travel = (parent.width - overlay.width).coerceAtLeast(0)
        // 悬浮层默认水平居中（静止位 = travel/2），translationX 相对静止位偏移
        val left = (thumbX - overlay.width / 2).coerceIn(0, travel)
        overlay.translationX = (left - travel / 2).toFloat()
    }

    /**
     * 旋转切换屏幕方向：
     * 用户点击全屏/旋转按钮，立即进入 USER_LOCKED 锁定态，并取反当前朝向
     */
    @SuppressLint("SourceLockedOrientationActivity")
    fun rotateScreen() {
        currentOrientationState = OrientationState.USER_LOCKED
        val isCurrentlyLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        XLog.d("VideoActivity rotateScreen: user manual rotate, isCurrentlyLandscape=$isCurrentlyLandscape -> target=${!isCurrentlyLandscape}")
        applyOrientation(targetIsLandscape = !isCurrentlyLandscape)
    }

    /**
     * 播放上一集或下一集
     *
     * @param isNext true 表示下一集，false 表示上一集
     */
    private fun playNextVideo(isNext: Boolean) {
        videoPlayer.hideAllDrawers()
        videoPlayer.setSubtitleEnabled(false)
        viewModel.playNextVideo(isNext, videoPlayer.currentPositionWhenPlaying)
    }

    /**
     * 「外部播放」统一入口：走 ExternalPlayerLauncher 单点分派；取链延迟到目标播放器
     * 确定后（选择器先弹零请求、取消 = 什么都不发生，见 dispatchAndLaunch 的 urlProvider）。
     *
     * @param setPackage 选择器重入选中的包名；null 走默认播放器分派
     */
    private fun launchExternalVideo(setPackage: String? = null) {
        val fileName = viewModel.uiState.value.videoInfo?.fileName.orEmpty()
        lifecycleScope.launch {
            externalPlayerLauncher.dispatchAndLaunch(
                // 延迟取链：仍强制走解析 API 现取 CDN 直链（绕开
                // videoLinkMode 与 m3u8 占位串：占位串走 115 主域敏感 API 端点，第三方
                // 播放器请求模式易触发 115 风控）；失败 Toast 收拢进 Launcher；
                // 重入路径取链一份（原初始+重入双份）
                urlProvider = { viewModel.fetchExternalVideoUrl() },
                mimeType = "video/*",
                mediaName = fileName,
                subtitle = viewModel.externalSubtitle(fileName),
                setPackage = setPackage,
                // 音频焦点契约点 2：外部调起前重设，焦点丢失仅暂停不释放
                preLaunch = { videoPlayer.isReleaseWhenLossAudio = false },
                // 911 验证码：复用播放中同一弹窗实例（互斥由两道闸保证，见
                // showCaptchaDialog / CaptchaHolder.showCaptcha 注释）；弹窗已被
                // 播放中风控占用时得 false → 本次外跳静默中止
                onNeedCaptcha = { captchaHolder.awaitVerification() },
                onShowSheet = { list -> playerPicker.onShowSheet(list) }
            )
        }
    }

    /**
     * 执行退出/返回操作，将当前播放进度保存至历史记录，并关闭当前 Activity
     */
    private fun performBack(toast: String = "", resultCode: Int = RESULT_OK) {
        viewModel.back(videoPlayer.currentPositionWhenPlaying, toast, resultCode)
    }

    /**
     * GSYVideoPlayer 播放器全局异常错误监听回调
     */
    private val gSYErrorCallBack = object : GSYSampleCallBack() {
        /**
         * 播放完成回调（GSY 在 AUTO_COMPLETE 态回调，仅当前 media listener 会收到）
         *
         * 注意：完成态 currentPositionWhenPlaying 恒为 0，不能用于历史上报；
         * 此时 manager 尚未 release，getDuration() 仍返回真实时长，故取 videoPlayer.duration。
         */
        override fun onAutoComplete(url: String?, vararg objects: Any?) {
            super.onAutoComplete(url, *objects)
            // 验证码弹窗期间播完不触发循环动作，避免与验证流程互相干扰
            if (captchaHolder.show.value) {
                XLog.i("VideoActivity onAutoComplete: 验证码弹窗显示中，忽略循环动作")
                return
            }
            XLog.i(
                "VideoActivity onAutoComplete: url=$url, duration=${videoPlayer.duration}, " +
                        "currentPosition=${videoPlayer.currentPositionWhenPlaying}"
            )
            viewModel.onPlaybackCompleted(videoPlayer.duration)
        }

        override fun onPrepared(url: String?, vararg objects: Any?) {
            super.onPrepared(url, *objects)
            viewModel.onEpisodeLoaded()
            val rawW = videoPlayer.currentVideoWidth
            val rawH = videoPlayer.currentVideoHeight
            if (rawW > 0 && rawH > 0) {
                viewModel.onRealVideoDimensionsLoaded(rawW, rawH, videoPlayer.effectiveRotation)
            }
        }

        override fun onPlayError(url: String?, vararg objects: Any?) {
            viewModel.onEpisodeLoadError()
            // 如果验证码弹窗正在显示，忽略播放错误回调，避免在验证码处理过程中退出 Activity
            if (captchaHolder.show.value) {
                return
            }

            // 原 as? ExoPlayer 探测恒为 null（GSY Exo2 的 mediaPlayer 是 IjkExo2MediaPlayer，
            // 真 ExoPlayer 在 protected 字段无 getter），isHandledException 永不命中，属死分支已删；
            // 拦截器已处理异常的重复提示由 interceptorErrorHandler 按身份委托把关
            super.onPlayError(url, objects)
            // 解析错误码获取对应中文或可读性强的错误描述
            val errorStatus =
                if (objects[2] != null && videoPlayer.gsyVideoManager.player is Exo2PlayerManager) {
                    val code = (objects[2] as Int)
                    VideoErrorMapper.getErrorMessage(code)
                } else {
                    "UNKNOWN_ERROR"
                }
            val title = viewModel.uiState.value.videoInfo?.fileName ?: ""
            XLog.e("$title 播放失败 $errorStatus")
            viewModel.back(videoPlayer.currentPositionWhenPlaying, errorStatus)
        }
    }

    override fun onPause() {
        videoPlayer.onVideoPause()
        super.onPause()
    }

    override fun onResume() {
        videoPlayer.onVideoResume()
        super.onResume()
    }

    /**
     * 将 Snackbar 样式美化为右下角轻量半透明微胶囊，避免遮挡主要画面与台词字幕
     */
    private fun applyCapsuleStyle(snackbar: Snackbar) {
        val snackbarView = snackbar.view
        snackbarView.setBackgroundResource(R.drawable.bg_discard_capsule)
        snackbarView.elevation = 0f
        val params = snackbarView.layoutParams as? ViewGroup.MarginLayoutParams
        if (params != null) {
            params.width = ViewGroup.LayoutParams.WRAP_CONTENT
            if (params is android.widget.FrameLayout.LayoutParams) {
                params.gravity = Gravity.BOTTOM or Gravity.END
            }
            params.rightMargin = (24 * resources.displayMetrics.density).toInt()
            params.bottomMargin = (16 * resources.displayMetrics.density).toInt()
            snackbarView.layoutParams = params
        }
    }

    /**
     * 显示已移出列表提示 Snackbar（支持点击撤回），锚定在底部控制栏上方，避免遮挡上一集/下一集与进度条
     */
    private fun showDiscardSnackbar() {
        activeSnackbar?.dismiss()
        val snackbar = Snackbar.make(videoPlayer, "已移出列表", Snackbar.LENGTH_LONG)
            .setAction("撤回") {
                viewModel.undoDiscard()
            }
        // 锚定在底部控制栏 layout_bottom 之上（仅在可见时），避免遮挡播放按钮与进度条
        videoPlayer.findViewById<View>(R.id.layout_bottom)?.let { bottomView ->
            if (bottomView.isVisible) {
                snackbar.anchorView = bottomView
            }
        }
        applyCapsuleStyle(snackbar)
        activeSnackbar = snackbar
        snackbar.show()
    }

    /**
     * 弹出全部已移出列表提示 Snackbar，通过原生 onDismissed 回调在超时或滑动消除时自动退出 Activity；
     * 若用户点击"撤回"则忽略退出
     *
     * @param delayMs 延时退出时间（毫秒）
     */
    private fun showAllDiscardedSnackbar(delayMs: Long) {
        activeSnackbar?.dismiss()
        val snackbar = Snackbar.make(
            videoPlayer,
            "已全部移出列表，${delayMs / 1000}秒后自动退出",
            delayMs.toInt()
        ).setAction("撤回") {
            viewModel.undoDiscard()
        }
        // 锚定在底部控制栏 layout_bottom 之上，避免遮挡播放按钮与进度条
        videoPlayer.findViewById<View>(R.id.layout_bottom)?.let { bottomView ->
            snackbar.anchorView = bottomView
        }
        applyCapsuleStyle(snackbar)
        snackbar.addCallback(object : Snackbar.Callback() {
            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                if (event == DISMISS_EVENT_TIMEOUT || event == DISMISS_EVENT_SWIPE) {
                    performBack()
                }
            }
        })
        activeSnackbar = snackbar
        snackbar.show()
    }

    override fun onDestroy() {
        activeSnackbar?.dismiss()
        activeSnackbar = null
        ExoPlayerInitializer.clearErrorHandler(interceptorErrorHandler)
        videoPreviewController.release()
        GSYVideoManager.releaseAllVideos()
        super.onDestroy()
    }
}
