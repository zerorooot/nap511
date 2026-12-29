package github.zerorooot.nap511.ui.viewmodel

import android.app.Activity
import github.zerorooot.nap511.util.sharedGson
import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.google.gson.JsonObject
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.data.model.VideoInfoBean
import github.zerorooot.nap511.data.model.VideoStarAction
import github.zerorooot.nap511.data.model.getVisualDimensions
import github.zerorooot.nap511.data.model.isNeedCaptcha
import github.zerorooot.nap511.data.network.client.parseOssErrorWithDom
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SubtitleRepository
import github.zerorooot.nap511.platform.ExternalUrlResult
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.navigation.findMatchingSubtitle
import github.zerorooot.nap511.ui.navigation.inDirectory
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.keyWord
import github.zerorooot.nap511.util.subtitle.SubtitleDelegate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import java.io.File
import javax.inject.Inject

// 单行扩展：平滑适配原有 12 处 _uiEvent.emit(...) 调用，保证兼容性
private suspend fun SendChannel<VideoUiEvent>.emit(event: VideoUiEvent) = send(event)

/**
 * 移除操作的历史记录单元（用于 LIFO 撤回栈）
 * @param video 被标记移除的视频对象（保留原 fileId、pickCode、name 等完整元数据）
 * @param originalIndex 被移除时在原动态播放列表中的下标索引
 */
data class DiscardRecord(
    val video: VideoBean,
    val originalIndex: Int
)

/**
 * 视频播放页面的一次性 UI 事件定义
 */
sealed class VideoUiEvent {
    /** 播放下一个视频事件，包含视频链接和标题，isEpisodeSwitch 区分是否为切集操作 */
    data class PlayNext(
        val videoUrl: String,
        val title: String,
        val isEpisodeSwitch: Boolean = true
    ) : VideoUiEvent()

    /** 显示 Toast 提示消息事件 */
    data class Toast(val message: String) : VideoUiEvent()

    /**
     * 请求调整屏幕朝向
     * @param targetIsLandscape true 表示目标为横屏，false 表示目标为竖屏
     */
    data class RequestOrientation(val targetIsLandscape: Boolean) : VideoUiEvent()

    /** 触发屏幕旋转事件 */
    object RotateScreen : VideoUiEvent()

    /** 结束当前页面并带回结果事件 */
    data class FinishWithResult(
        val resultCode: Int,
        val videoHistoryJson: String,
        val toast: String = "",
        //当前文件所在目录的cid，用于更新ui显示时间
        val cid: String = "",
        /**
         * 最后一个视频的pickCode，方便selectIndex定位到视频
         */
        val pickCode: String,
        val discardJson: String = "[]",
        val starJson: String = "[]"
    ) : VideoUiEvent()

    /** 触发 115 视频账号验证码弹窗事件 */
    object ShowCaptchaDialog : VideoUiEvent()

    /** 通知选集列表发生变化，刷新抽屉 */
    data object EpisodeListUpdated : VideoUiEvent()

    /** 单个视频移出列表事件，弹出撤回提示 Snackbar */
    data object SingleVideoDiscarded : VideoUiEvent()

    /** 列表中所有视频均已被移除，进入延时退出流程 */
    data class AllVideosDiscarded(val autoExitDelayMs: Long = 5000L) : VideoUiEvent()
}

/**
 * 播完之后的动作决策三态
 * 用 enum 而非 Boolean/Int，避免调用方无法从类型上区分「不动作」与「重播」
 */
internal enum class RepeatAction {
    /** 不动作：停末帧。含「播完暂停」与「自动连播已到末尾」两种情形 */
    NONE,

    /** 顺序进入下一集；仅在列表还有下一集时产生 */
    NEXT,

    /** 回绕到列表首集（列表循环末集播完）；列表只有 1 个视频时等价于重播当前集 */
    WRAP,

    /** 重播当前集（同索引重新解析 URL，画面从头） */
    REPLAY
}

/**
 * 播完动作的纯决策函数（无 Android 依赖，可直接 JVM 单测）
 *
 * 四档语义：
 * - 播完暂停：恒为 [RepeatAction.NONE]，行为与旧版 100% 一致（停末帧）
 * - 自动连播：有下一集则 [RepeatAction.NEXT]，末集则 [RepeatAction.NONE]（播完即停）
 * - 列表循环：有下一集则 [RepeatAction.NEXT]，末集则 [RepeatAction.WRAP]（回绕首集，无限循环）
 * - 单集循环：恒为 [RepeatAction.REPLAY]，与是否末集无关
 * - 未知值/空串/旧配置缺 key：按「播完暂停」处理，保证异常兜底安全
 *
 * @param mode 设置项存储的循环模式字符串（ConfigKeyUtil.REPEAT_MODE_*）
 * @param hasNext 当前集之后列表中是否还有视频（false 即已处于末集）
 */
internal fun decideRepeatAction(mode: String, hasNext: Boolean): RepeatAction =
    when (mode) {
        // 自动连播：顺序往下，末尾收手
        ConfigKeyUtil.REPEAT_MODE_AUTO_NEXT ->
            if (hasNext) RepeatAction.NEXT else RepeatAction.NONE

        // 列表循环：顺序往下，末尾回绕到首集
        ConfigKeyUtil.REPEAT_MODE_LIST ->
            if (hasNext) RepeatAction.NEXT else RepeatAction.WRAP

        ConfigKeyUtil.REPEAT_MODE_SINGLE -> RepeatAction.REPLAY
        else -> RepeatAction.NONE
    }

/**
 * 视频播放页面的 ViewModel
 *
 * 负责管理视频播放状态、切换视频、同步播放历史、处理请求拦截异常以及通过代理 [SubtitleDelegate] 管理字幕业务。
 */
@HiltViewModel
class VideoViewModel @Inject constructor(
    application: Application,
    internal val fileRepository: FileRepository,
    internal val subtitleRepository: SubtitleRepository,
    private val toastProvider: ToastProvider,
) : AndroidViewModel(application) {

    /** 字幕业务逻辑代理类 */
    private val subtitleDelegate =
        SubtitleDelegate(subtitleRepository, toastProvider) { newSubtitleState ->
            _uiState.update { it.copy(subtitle = newSubtitleState) }
        }

    /** 启动视频播放页面时的配置参数 */
    lateinit var launchVideoParams: LaunchVideoParams
        private set

    private val _uiState = MutableStateFlow(VideoUiState())

    /** 视频播放页面的 UI 状态流 */
    val uiState: StateFlow<VideoUiState> = _uiState.asStateFlow()

    /** 移除撤回栈 (LIFO 结构) */
    private val discardRecords = ArrayDeque<DiscardRecord>()

    /** 当前播放列表中的所有视频（动态维护，支持移除剔除与撤回恢复） */
    /** 当前播放列表（外部只读） */
    val videoList: List<VideoBean>
        field = mutableListOf<VideoBean>()

    // 采用带缓冲的 Channel 替代 SharedFlow，确保在 Activity 未完成订阅前发射的事件零丢失
    private val _uiEvent = Channel<VideoUiEvent>(Channel.BUFFERED)

    /** 视频播放页面的一次性 UI 事件流 */
    val uiEvent: Flow<VideoUiEvent> = _uiEvent.receiveAsFlow()

    /** 视频配置属性 */
    val videoAttribute by lazy { launchVideoParams.videoAttribute }

    /** 是否根据视频宽高比自动旋转屏幕 */
    val isAutoRotate by lazy { videoAttribute.isAutoRotate }

    // 记录当前剧集已决断派发的朝向目标 (true:横屏, false:竖屏)，用于消除 90° 竞态纠偏
    private var lastEmittedTargetLandscape: Boolean? = null

    /**
     * 根据视觉宽高计算推荐屏幕朝向
     * @return true 横屏，false 竖屏，null 表示无效尺寸或 1:1 比例无需调整
     */
    private fun calculateTargetOrientation(visualWidth: Int, visualHeight: Int): Boolean? {
        if (!isAutoRotate || visualWidth <= 0 || visualHeight <= 0) return null
        // 1:1 正方形视频不强制扭转当前屏幕朝向
        if (visualWidth == visualHeight) return null
        return visualWidth > visualHeight
    }

    private fun emitOrientationRequestIfNeed(visualWidth: Int, visualHeight: Int) {
        val targetIsLandscape = calculateTargetOrientation(visualWidth, visualHeight) ?: return
        if (lastEmittedTargetLandscape != targetIsLandscape) {
            XLog.i("VideoViewModel emitOrientationRequestIfNeed: visualWidth=$visualWidth, visualHeight=$visualHeight, targetIsLandscape=$targetIsLandscape (last=$lastEmittedTargetLandscape)")
            lastEmittedTargetLandscape = targetIsLandscape
            viewModelScope.launch {
                _uiEvent.send(VideoUiEvent.RequestOrientation(targetIsLandscape))
            }
        }
    }

    /** 视频链接模式（true 为解析模式，false 为直接拼接 m3u8 模式） */
    val videoLinkMode by lazy { videoAttribute.videoLinkMode }

    /** 播放失败时是否自动重试跳转获取新链接 */
    val autoJumpRetry by lazy { videoAttribute.autoJumpRetry }

    /** 是否隐藏加载框 */
    val hideLoading by lazy { videoAttribute.hideLoading }

    /**
     * 播放页内的循环模式覆盖值
     *
     * 为 null 表示未在播放页切换过，回落到启动快照 [videoAttribute] 下发的值。
     *
     * 刻意用「可空覆盖 + getter 回落」而非「可变字段 + 初值来自 videoAttribute」：
     * videoAttribute 是 by lazy { launchVideoParams.videoAttribute }，而
     * launchVideoParams 是 lateinit 且仅在 initParams 内赋值；VM 由 Activity 的
     * by viewModels() 构造，属性初始化器早于 initParams 执行     * 直接以其为初值会在构造期触发 UninitializedPropertyAccessException。
     */
    private var repeatModeOverride: String? = null

    /**
     * 循环模式（播完暂停 / 自动连播 / 列表循环 / 单集循环）
     *
     * 默认来自启动快照（设置页下发）；播放页可通过 [setVideoRepeatMode] 临时覆盖     * 退出播放页即失效（VM 重建后回到设置页的值）。不回写 Setting/DataStore。
     */
    val videoRepeatMode: String
        get() = repeatModeOverride ?: videoAttribute.videoRepeatMode

    /**
     * 在播放页内临时切换循环模式（不回写设置页 / DataStore / 导出）
     *
     * 只改数据，不触发任何播放动作：正在播的不打断，已停末帧的继续停着     * 下次播完由 [onPlaybackCompleted] 按新值决策。与 [lastAutoRepeatAtMs] 闸门无交集。
     *
     * @param mode ConfigKeyUtil.REPEAT_MODE_* 之一（抽屉里选中的全称）
     */
    fun setVideoRepeatMode(mode: String) {
        if (mode == videoRepeatMode) return
        // 日志模板在赋值前求值，此时 getter 仍返回旧值，无需额外局部变量
        XLog.i("VideoViewModel setVideoRepeatMode: old=$videoRepeatMode, new=$mode")
        repeatModeOverride = mode
    }

    /**
     * 上一次「自动循环动作」的时间戳（SystemClock.elapsedRealtime，毫秒）
     *
     * 作用：防止极短视频或异常链接导致「播完→切集/重播→秒播完→立刻再来一次」的紧密循环
     * 打爆 URL 解析 API。
     *
     * 闸门统一在 [onPlaybackCompleted] 入口处判定，覆盖全部自动动作
     * （NEXT / WRAP / REPLAY），只有手动切集（[playVideoAtIndex] 的 autoTriggered=false）
     * 才清零，保证「用户手动切集后应可立即重播新集」，同时自动链路始终受限。
     */
    private var lastAutoRepeatAtMs = 0L

    /**
     * 播放完成回调（由 Activity 的 GSYSampleCallBack.onAutoComplete 桥接进来）
     *
     * 四档分支最终都收敛到既有切集链路（loadVideoAt → PlayNext → videoPlayer.playNext）     * 复用历史上报、字幕重置、朝向自适应的全部既有逻辑。
     *
     * @param completedDurationMs 本集完成时的总时长（毫秒）
     *   注意：完成态不能用 currentPositionWhenPlaying（GSY 在 AUTO_COMPLETE 态恒返回 0）     *   必须用完成回调时仍可靠的 getDuration()（manager 尚未 release）。
     */
    fun onPlaybackCompleted(completedDurationMs: Long) {
        val action = decideRepeatAction(videoRepeatMode, _uiState.value.hasNext)
        XLog.i(
            "VideoViewModel onPlaybackCompleted: mode=$videoRepeatMode, " +
                    "index=${_uiState.value.fileBeanIndex}, size=${videoList.size}, " +
                    "hasNext=${_uiState.value.hasNext}, durationMs=$completedDurationMs, action=$action"
        )
        // 播完暂停：不做任何动作，直接停末帧，且不消耗闸门
        if (action == RepeatAction.NONE) return

        // 自动动作统一闸门：间隔不足 REPLAY_GUARD_MS 则丢弃本次动作，视频停在末帧
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastAutoRepeatAtMs
        if (elapsed < REPLAY_GUARD_MS) {
            XLog.w(
                "VideoViewModel onPlaybackCompleted 被时间闸门拦截: action=$action, elapsed=${elapsed}ms " +
                        "< ${REPLAY_GUARD_MS}ms，index=${_uiState.value.fileBeanIndex}，视频停在末帧"
            )
            return
        }
        lastAutoRepeatAtMs = now

        when (action) {
            // 自动连播 / 列表循环：顺序跨到下一集
            RepeatAction.NEXT -> playNextVideo(true, completedDurationMs, autoTriggered = true)
            // 列表循环末集：回绕到首集；单集列表时目标与当前相同，按重播处理
            RepeatAction.WRAP -> replayOrWrapToFirst(completedDurationMs)
            // 单集循环：同索引重播当前集
            RepeatAction.REPLAY -> playVideoAtIndex(
                _uiState.value.fileBeanIndex,
                completedDurationMs,
                allowSameIndex = true,
                autoTriggered = true
            )
        }
    }

    /**
     * 列表循环回绕到首集
     *
     * 目标索引恒为 0；若列表只有 1 个视频（或当前就在首集），回绕目标与当前相同     * 走同索引重播路径持续循环（用户明确选择：「当作重播当前集」）。
     *
     * @param currentPositionMs 本集完成毫秒数，用于写入满进度历史
     */
    private fun replayOrWrapToFirst(currentPositionMs: Long) {
        val targetIndex = 0
        val isSameIndex = targetIndex == _uiState.value.fileBeanIndex
        XLog.i(
            "VideoViewModel replayOrWrapToFirst: 列表循环回绕到首集 target=$targetIndex, " +
                    "current=${_uiState.value.fileBeanIndex}, size=${videoList.size}, isSameIndex=$isSameIndex"
        )
        // 目标等于当前索引时必须放行同索引门禁，否则会被 playVideoAtIndex 直接拦截
        playVideoAtIndex(
            targetIndex = targetIndex,
            currentPositionMs = currentPositionMs,
            allowSameIndex = isSameIndex,
            autoTriggered = true
        )
    }

    /** 记录播放过的视频历史信息（pickCode -> VideoBean） */
    private val videoHistoryMap = mutableMapOf<String, VideoBean>()

    /** 标记是否正在重新加载获取新视频地址，防止重复发起 */
    @Volatile
    private var isReloadingVideo = false

    /** 进入视频播放页面时的初始星标状态快照 (fileId -> isStar)，用于状态抵消与差分计算 */
    private val initialStarMap = mutableMapOf<String, Boolean>()

    /** 记录用户针对各视频变更的星标差分结果 (fileId -> isStar) */
    private val starChanges = mutableMapOf<String, Boolean>()

    /**
     * 初始化视频播放参数及 UI 状态
     *
     * @param params 启动视频播放所需参数（包含视频信息、播放列表等）
     */
    fun initParams(params: LaunchVideoParams) {
        lastEmittedTargetLandscape = null
        launchVideoParams = params
        videoList.clear()
        videoList.addAll(params.videoList)
        discardRecords.clear()

        // 收集所有视频初始星标状态快照，用于差分抵消
        initialStarMap.clear()
        params.videoList.forEach {
            if (it.fileId.isNotEmpty()) {
                initialStarMap[it.fileId] = it.isStar
            }
        }
        starChanges.clear()

        val initialVideoInfo = params.videoInfo
        val currentIndex = initialVideoInfo.index
        val listSize = videoList.size
        val initialIsStar = videoList.getOrNull(currentIndex)?.isStar ?: false
        val initialKeyword =
            initialVideoInfo.fileName.keyWord(params.videoAttribute.positionAfterAt)
        subtitleDelegate.resetForNewMedia(initialKeyword)

        _uiState.update { currentState ->
            currentState.copy(
                videoInfo = initialVideoInfo,
                fileBeanIndex = currentIndex,
                hasPrev = currentIndex - 1 in 0 until listSize,
                hasNext = currentIndex + 1 in 0 until listSize,
                isCurrentVideoStar = initialIsStar
            )
        }

        // 首播自适应：若已有 API 先验有效尺寸，结合 userRotate 发送自适应请求
        val [visualWidth, visualHeight] = initialVideoInfo.getVisualDimensions()
        if (visualWidth > 0 && visualHeight > 0) {
            emitOrientationRequestIfNeed(visualWidth, visualHeight)
        }
    }

    /**
     * 切换播放上一个或下一个视频
     *
     * @param isNext true 表示播放下一个视频，false 表示播放上一个视频
     * @param currentPositionMs 当前视频已播放进度（毫秒），用于保存历史记录
     * @param autoTriggered 是否由「播完自动连播」触发
     *   默认 false（手动按钮/抽屉选集）；true 时不清零循环闸门，保证自动链路持续受限
     */
    fun playNextVideo(isNext: Boolean, currentPositionMs: Long, autoTriggered: Boolean = false) {
        if (_uiState.value.isLoadingEpisode) return
        val currentIndex = _uiState.value.fileBeanIndex
        val nextIndex = if (isNext) currentIndex + 1 else currentIndex - 1
        playVideoAtIndex(nextIndex, currentPositionMs, autoTriggered = autoTriggered)
    }

    /**
     * 切换播放列表中指定索引位置的视频
     *
     * @param targetIndex 目标视频在列表中的索引
     * @param currentPositionMs 当前视频已播放进度（毫秒），用于保存历史记录
     * @param allowSameIndex 是否允许目标索引等于当前索引
     *   默认 false（手动切集、自动连播均如此，行为与旧版完全一致）；
     *   单集循环重播、列表循环回绕到当前集时显式传 true 以放行同索引。
     * @param autoTriggered 是否由播完后的自动循环动作触发
     *   默认 false：手动切集时清零循环闸门（用户切集后应可立即再触发循环）；
     *   true：自动链路不清零，闸门持续生效以防紧密循环。
     */
    fun playVideoAtIndex(
        targetIndex: Int,
        currentPositionMs: Long,
        allowSameIndex: Boolean = false,
        autoTriggered: Boolean = false
    ) {
        // 防抖与重复点击拦截：正在加载中或已处于目标集，直接忽略，避免死锁假死
        // —— 拆为两条判定：单集循环重播/回绕当前集需要放行「同索引」这一条，加载中则一律拦截
        if (_uiState.value.isLoadingEpisode) return
        if (!allowSameIndex && targetIndex == _uiState.value.fileBeanIndex) return
        // 仅手动切集才清零循环闸门：自动动作自身不清零，否则防紧密循环会自我失效
        if (!autoTriggered) lastAutoRepeatAtMs = 0L

        val currentInfo = _uiState.value.videoInfo ?: VideoInfoBean()
        val pickCode = currentInfo.pickCode
        val currentDuration = (currentPositionMs / 1000).toInt()
        // 仅在真实有效播放时保存并上报 115 云端历史
        if (pickCode.isNotEmpty()) {
            val bean = VideoBean(currentDuration, pickCode, name = currentInfo.fileName)
            videoHistoryMap[pickCode] = bean
            // 异步启动：委托 FileRepository 同步云端，内部含 IO + NonCancellable
            viewModelScope.launch {
                fileRepository.updateVideoHistory(bean.pickCode, bean.currentDuration, bean.name)
            }
        }

        _uiState.update { it.copy(isLoadingEpisode = true) }
        loadVideoAt(targetIndex)
    }

    /**
     * 核心加载并播放指定索引视频的内部实现
     *
     * @param targetIndex 目标视频在 currentVideoList 中的索引
     */
    private fun loadVideoAt(targetIndex: Int) {
        lastEmittedTargetLandscape = null // 切集加载重置朝向判定快照
        val fileBean = videoList.getOrNull(targetIndex)
        if (fileBean == null) {
            toastProvider.showToast("找不到视频")
            // 防假死：索引异常时恢复 loading 状态
            _uiState.update { it.copy(isLoadingEpisode = false) }
            return
        }
        val videoName = fileBean.name
        val listSize = videoList.size
        _uiState.update { currentState ->
            currentState.copy(
                fileBeanIndex = targetIndex,
                hasPrev = targetIndex - 1 in 0 until listSize,
                hasNext = targetIndex + 1 in 0 until listSize,
                isCurrentVideoStar = fileBean.isStar
            )
        }
        // 默认将视频文件名去除后缀作为初始搜索关键字
        val keyword = videoName.keyWord(launchVideoParams.videoAttribute.positionAfterAt)
        // 切集前置：重置字幕代理状态（清空候选列表与选中项、任务取消、保留样式）
        subtitleDelegate.resetForNewMedia(keyword)

        viewModelScope.launch {
            runCatching {
                val pickCode = fileBean.pickCode
                val name = fileBean.name
                val video = if (videoLinkMode) {
                    fileRepository.video(pickCode)
                } else {
                    // 直链模式初始宽高统一置 0，由底层解码器解析真实物理尺寸与旋转角度后精准自适应
                    VideoInfoBean(
                        width = 0,
                        height = 0,
                        index = targetIndex,
                        fileName = name,
                        pickCode = pickCode,
                        videoUrl = "http://115.com/api/video/m3u8/${pickCode}.m3u8"
                    )
                }
                _uiState.update {
                    it.copy(videoInfo = video)
                }
                _uiEvent.emit(
                    VideoUiEvent.PlayNext(
                        video.videoUrl,
                        video.fileName,
                        isEpisodeSwitch = true
                    )
                )

                // 切集自适应：若通过 API 获取到了有效先验尺寸，派发自适应事件
                val [visualWidth, visualHeight] = video.getVisualDimensions()
                if (visualWidth > 0 && visualHeight > 0) {
                    emitOrientationRequestIfNeed(visualWidth, visualHeight)
                }
            }.onFailure { e ->
                XLog.e("加载视频失败 pickCode: ${fileBean.pickCode}", e)
                toastProvider.showToast("加载视频失败，请重试")
                // 防假死：网络异常时重置 loading 状态
                _uiState.update { it.copy(isLoadingEpisode = false) }
            }
        }
    }

    /**
     * 底层解码器解析出真实尺寸与旋转角后的回调
     */
    fun onRealVideoDimensionsLoaded(rawWidth: Int, rawHeight: Int, effectiveRotation: Int) {
        if (rawWidth <= 0 || rawHeight <= 0) return

        val isSwapped = (effectiveRotation % 180 != 0)
        val visualWidth = if (isSwapped) rawHeight else rawWidth
        val visualHeight = if (isSwapped) rawWidth else rawHeight

        XLog.d("VideoViewModel onRealVideoDimensionsLoaded: rawWidth=$rawWidth, rawHeight=$rawHeight, rotation=$effectiveRotation, visualWidth=$visualWidth, visualHeight=$visualHeight")

        // 同步最新的真实视觉宽高到 UIState
        _uiState.update { state ->
            state.videoInfo?.let { info ->
                if (info.width != visualWidth || info.height != visualHeight) {
                    state.copy(videoInfo = info.copy(width = visualWidth, height = visualHeight))
                } else state
            } ?: state
        }

        // 无论是直链模式无尺寸，还是 90° 旋转信息稍后到达，均触发朝向核验与自纠正
        emitOrientationRequestIfNeed(visualWidth, visualHeight)
    }

    /**
     * 「移除」核心处理：
     * 1. 防重入保护；
     * 2. 赋予 VideoBean 精确 currentDuration；
     * 3. 记录入撤回栈 (discardRecords)；
     * 4. 上层防御（0秒防冲刷）：仅当时长 > 0 时才写入 videoHistoryMap，避免撤回后退出把原有历史进度清零；
     * 5. 自动切至下一集并开启防抖 loading 状态。
     */
    fun discardCurrentVideo(currentPositionMs: Long) {
        if (_uiState.value.isLoadingEpisode) return
        if (videoList.isEmpty()) return
        val currentIndex = _uiState.value.fileBeanIndex
        if (currentIndex !in videoList.indices) return

        val currentVideo = videoList[currentIndex]
        val currentDuration = (currentPositionMs / 1000).toInt()
        val updatedVideo = currentVideo.copy(currentDuration = currentDuration)

        // 记录入撤回栈（携带精确播放时长，以便取消弹窗或撤回时使用）
        discardRecords.addLast(DiscardRecord(updatedVideo, currentIndex))

        // 关键防御：仅当播放时长 > 0 时暂存进 videoHistoryMap
        // 彻底杜绝刚打开 0 秒即移除时，把昨日已有历史进度冲刷为 0%
        if (currentDuration > 0) {
            videoHistoryMap[updatedVideo.pickCode] = updatedVideo
        }

        _uiState.update { it.copy(isLoadingEpisode = true) }
        videoList.removeAt(currentIndex)

        if (currentIndex < videoList.size) {
            // 移除当前元素后，原本的“下一集”自动前移填补到 currentIndex 处，继续播放
            loadVideoAt(currentIndex)
            viewModelScope.launch {
                _uiEvent.emit(VideoUiEvent.EpisodeListUpdated)
                _uiEvent.emit(VideoUiEvent.SingleVideoDiscarded)
            }
        } else {
            // 移除的是最后一个视频（列表已空，或没有后续可播放视频），停播并触发全部移除流程
            _uiState.update {
                it.copy(
                    fileBeanIndex = -1,
                    hasPrev = false,
                    hasNext = false,
                    isLoadingEpisode = false,
                    isCurrentVideoStar = false
                )
            }
            viewModelScope.launch {
                _uiEvent.emit(VideoUiEvent.EpisodeListUpdated)
                _uiEvent.emit(VideoUiEvent.AllVideosDiscarded(autoExitDelayMs = 3000L))
            }
        }
    }

    /**
     * 「撤回移除」处理：
     * 1. 弹出最近一次移除记录并插回原位（支持多级撤回与边界保护）；
     * 2. 关键补齐：用户明确选择撤回保留，立即向 115 补发之前被惰性跳过的云端历史同步；
     * 3. 保持当前画面正常播放不中断；
     * 4. 若之前全部被弃导致暂停，撤回后自动恢复播放刚插回的视频。
     */
    fun undoDiscard() {
        val lastRecord = discardRecords.removeLastOrNull() ?: return
        val (video, originalIndex) = lastRecord

        // 关键补齐：撤回等于确认保留该视频，立即向 115 补发云端历史同步
        viewModelScope.launch {
            fileRepository.updateVideoHistory(
                pickCode = video.pickCode,
                currentDuration = video.currentDuration,
                name = video.name
            )
        }

        val insertIndex = originalIndex.coerceIn(0, videoList.size)
        videoList.add(insertIndex, video)

        // 查找当前正在播放视频在新列表中的最新索引（若 fileBeanIndex == -1 表示出于停播状态）
        val currentPlayingPickCode =
            if (_uiState.value.fileBeanIndex == -1) null else _uiState.value.videoInfo?.pickCode
        val newPlayingIndex =
            if (currentPlayingPickCode == null) -1 else videoList.indexOfFirst { it.pickCode == currentPlayingPickCode }
        val listSize = videoList.size

        if (newPlayingIndex >= 0) {
            // 当前仍在播放某视频，保持播放不中断，仅更新索引与上下集状态
            _uiState.update {
                it.copy(
                    fileBeanIndex = newPlayingIndex,
                    hasPrev = newPlayingIndex - 1 in 0 until listSize,
                    hasNext = newPlayingIndex + 1 in 0 until listSize,
                    isCurrentVideoStar = videoList.getOrNull(newPlayingIndex)?.isStar ?: false
                )
            }
        } else {
            // 之前所有视频全被移除（停播），撤回后自动恢复播放刚插回的视频
            _uiState.update { it.copy(isLoadingEpisode = true) }
            loadVideoAt(insertIndex)
        }

        viewModelScope.launch {
            _uiEvent.emit(VideoUiEvent.EpisodeListUpdated)
        }
        toastProvider.showToast("已撤回：${video.name}")
    }

    /**
     * 当视频地址错误或失效时，重新从服务器获取新链接并重新播放
     */
    fun rePlayNewVideo() {
        if (isReloadingVideo) return
        isReloadingVideo = true
        toastProvider.showToast("视频地址错误！正在重新获取新链接")
        viewModelScope.launch {
            try {
                val currentInfo = _uiState.value.videoInfo ?: return@launch
                val video = fileRepository.video(currentInfo.pickCode)
                _uiEvent.emit(
                    VideoUiEvent.PlayNext(
                        videoUrl = video.downloadUrl,
                        title = video.fileName.ifBlank { "获取视频链接失败，视频可能被删除，请刷新重试" },
                        isEpisodeSwitch = false
                    )
                )
            } catch (_: Exception) {
            } finally {
                isReloadingVideo = false
            }
        }
    }

    /**
     * 外部播放专用：强制走视频解析 API 实时获取 CDN 直链（绕开 videoLinkMode 设置）。
     *
     * m3u8 占位串走 115 主域敏感 API 端点，第三方播放器的并发/重复请求模式
     * 易触发 115 风控；直链经 CDN 域分发     * 为播放器标准通道。
     *
     * @return CDN 直链 Success；911 风控 → Failure(code, error)；pickCode 缺失或取链异常 →
     *         Failure(0, "")（与 FileOpener 侧口径对齐，勿放 e.message：防同一错误从不同
     *         入口进入呈现不同文案，诊断留 XLog），由调用方 Toast
     */
    suspend fun fetchExternalVideoUrl(): ExternalUrlResult = withContext(Dispatchers.IO) {
        val pickCode = _uiState.value.videoInfo?.pickCode
        if (pickCode.isNullOrEmpty()) return@withContext ExternalUrlResult.Failure(0, "")
        try {
            val video = fileRepository.video(pickCode)
            if (video.isNeedCaptcha) {
                return@withContext ExternalUrlResult.Failure(video.code, video.error)
            }
            val url = video.downloadUrl.ifEmpty {
                video.originFileUrl.ifEmpty { video.videoUrl }
            }
            if (url.isBlank()) ExternalUrlResult.Failure(video.code, video.error)
            else ExternalUrlResult.Success(url)
        } catch (e: CancellationException) {
            // 协程取消不是业务失败：原样上抛
            throw e
        } catch (e: Exception) {
            XLog.w("VideoViewModel: fetchExternalVideoUrl failed, pickCode=$pickCode, err=${e.message}")
            ExternalUrlResult.Failure(0, "")
        }
    }

    /**
     * 视频完成准备回调（播放器 onPrepared），重置切集防抖状态
     */
    fun onEpisodeLoaded() {
        _uiState.update { it.copy(isLoadingEpisode = false) }
    }

    /**
     * 视频加载或播放异常回调（播放器 onPlayError），重置切集防抖状态（防御界面假死）
     */
    fun onEpisodeLoadError() {
        _uiState.update { it.copy(isLoadingEpisode = false) }
    }

    /**
     * 切换当前正在播放视频的星标状态（加星/取消星）
     *
     * 1. 动态翻转当前视频的 isStar 状态；
     * 2. 更新 starChanges 差分集合：若翻转后的状态与进入页面时的初始状态一致，则自动移除差分记录，彻底避免向服务端提交无意义网络请求；
     * 3. 同步更新 _uiState.isCurrentVideoStar，驱动顶栏按钮图标及高亮状态；
     * 4. 触发 EpisodeListUpdated 事件，同步更新侧边栏抽屉中的选集前缀标识。
     */
    fun toggleCurrentVideoStar() {
        val currentIndex = _uiState.value.fileBeanIndex
        if (currentIndex !in videoList.indices) return
        val currentVideo = videoList[currentIndex]
        val targetStar = !currentVideo.isStar
        val fid = currentVideo.fileId
        if (fid.isEmpty()) {
            XLog.w("toggleCurrentVideoStar: fileId is empty for video ${currentVideo.name}")
            return
        }

        XLog.d("toggleCurrentVideoStar: fid=$fid, name=${currentVideo.name}, targetStar=$targetStar")
        videoList[currentIndex] = currentVideo.copy(isStar = targetStar)

        val initial = initialStarMap[fid] ?: false
        if (targetStar == initial) {
            starChanges.remove(fid)
            XLog.d("toggleCurrentVideoStar: fid=$fid restored to initial=$initial, removed from starChanges")
        } else {
            starChanges[fid] = targetStar
            XLog.d("toggleCurrentVideoStar: fid=$fid changed to targetStar=$targetStar, recorded in starChanges")
        }

        _uiState.update { it.copy(isCurrentVideoStar = targetStar) }

        viewModelScope.launch {
            _uiEvent.emit(VideoUiEvent.EpisodeListUpdated)
        }
    }

    /**
     * 退出当前视频播放页，更新播放历史记录，并触发带有播放历史结果的退出事件
     *
     * @param currentPositionMs 当前播放进度（毫秒）
     * @param toast 退出时提示的信息（可选）
     * @param resultCode Activity 结果代码，默认为 [Activity.RESULT_OK]
     */
    fun back(
        currentPositionMs: Long,
        toast: String = "",
        resultCode: Int = Activity.RESULT_OK
    ) {
        val discardedPickCodes = discardRecords.map { it.video.pickCode }.toSet()
        val currentInfo = _uiState.value.videoInfo ?: VideoInfoBean()
        val pickCode = currentInfo.pickCode

        // 仅在当前视频未被移除、有效且有效播放时长 > 0 时记录播放进度并上报云端
        val currentDuration = (currentPositionMs / 1000).toInt()
        if (pickCode !in discardedPickCodes && pickCode.isNotEmpty()) {
            val bean = VideoBean(currentDuration, pickCode, name = currentInfo.fileName)
            videoHistoryMap[pickCode] = bean
            viewModelScope.launch {
                fileRepository.updateVideoHistory(bean.pickCode, bean.currentDuration, bean.name)
            }
        }

        // 过滤掉所有已移除的播放历史，避免本地缓存回写进度
        val finalHistoryMap = videoHistoryMap.filterKeys { it !in discardedPickCodes }
        val videoHistoryMapJson = sharedGson.toJson(finalHistoryMap)

        // 定位 pickCode：若当前视频已被移除，则定位到动态列表中最后剩余的视频
        val returnPickCode = if (pickCode in discardedPickCodes) {
            videoList.lastOrNull()?.pickCode ?: ""
        } else {
            pickCode
        }

        val discardedVideoList = discardRecords.map { it.video }
        val discardJson = sharedGson.toJson(discardedVideoList)

        // 计算差分星标列表，仅携带与进入播放页前状态不同的操作记录
        val starList = starChanges.map { [fid, isStar] ->
            VideoStarAction(fid = fid, star = isStar)
        }
        val starJson = sharedGson.toJson(starList)
        XLog.d("VideoViewModel.back: starList count=${starList.size}, starJson=$starJson, discardJson count=${discardedVideoList.size}, discardJson=${discardJson}")

        viewModelScope.launch {
            _uiEvent.emit(
                VideoUiEvent.FinishWithResult(
                    resultCode = resultCode,
                    videoHistoryJson = videoHistoryMapJson,
                    toast = toast,
                    cid = currentCategoryId().ifBlank { launchVideoParams.categoryId },
                    pickCode = returnPickCode,
                    discardJson = discardJson,
                    starJson = starJson
                )
            )
        }
    }

    /**
     * 处理网络拦截器捕获到的播放错误（如地址无效、账号未验证、OSS 错误等）
     *
     * @param currentPositionMs 当前播放进度（毫秒）
     * @param url 请求错误的 URL
     * @param contentType 响应体的 MediaType
     * @param errorBody 错误响应体文本
     * @return true 表示错误已成功处理（如重新加载或退出页面），false 表示未匹配到特定错误规则
     */
    fun handleInterceptorError(
        currentPositionMs: Long, url: String, contentType: MediaType, errorBody: String
    ): Boolean {
        XLog.e(
            "GSY Player 网络请求 $url 失败: [$contentType] -> Body: ${
                errorBody.replace(
                    "\n", ""
                )
            }"
        )
        if (errorBody.isEmpty()) {
            if (!videoLinkMode && autoJumpRetry) {
                rePlayNewVideo()
                return true
            }

            back(
                currentPositionMs = currentPositionMs,
                toast = "视频地址错误！请打开\"视频解析模式\"请求正确链接",
                resultCode = Activity.RESULT_CANCELED
            )
            return true
        }

        runCatching { sharedGson.fromJson(errorBody, JsonObject::class.java) }
            .onSuccess { fromJson ->
                if (fromJson.has("error")) {
                    viewModelScope.launch {
                        _uiEvent.emit(VideoUiEvent.ShowCaptchaDialog)
                    }
                    return true
                }
            }
        runCatching { parseOssErrorWithDom(errorBody).message }
            .onSuccess { message ->
                back(
                    currentPositionMs = currentPositionMs,
                    toast = message,
                    resultCode = Activity.RESULT_CANCELED
                )
                return true
            }

        return false
    }

    // --- 字幕业务函数代理 ---

    /**
     * 首次或默认初始化加载字幕列表（从迅雷 API 与 115 同目录获取）
     *
     * @param videoDurationMs 视频总时长（毫秒）
     * @param searchedSubtitle 是否标识为已搜索过字幕，默认为 true
     */
    fun loadSubtitles(videoDurationMs: Long, searchedSubtitle: Boolean = true) {
        fetchSubtitles(videoDurationMs = videoDurationMs, searchedSubtitle = searchedSubtitle)
    }

    /**
     * 根据自定义输入的关键字进行字幕搜索
     *
     * @param keyword 搜索关键字
     * @param videoDurationMs 视频总时长（毫秒）
     */
    fun searchSubtitlesByName(keyword: String, videoDurationMs: Long) {
        fetchSubtitles(videoDurationMs = videoDurationMs, searchKeyword = keyword)
    }


    /**
     * 私有通用字幕加载与检索辅助函数
     *
     * 负责统一组装视频信息、匹配同目录字幕并向 [subtitleDelegate] 发起字幕获取请求。
     *
     * @param videoDurationMs 视频总时长（毫秒）
     * @param searchedSubtitle 是否标识为已搜索过字幕
     * @param searchKeyword 搜索关键字，留空时默认取视频文件名进行模糊搜索
     */
    private fun fetchSubtitles(
        videoDurationMs: Long,
        searchedSubtitle: Boolean = true,
        searchKeyword: String = ""
    ) {
        val currentInfo = _uiState.value.videoInfo ?: return
        val localSubtitleItem = listOfNotNull(matchingSubtitle(currentInfo.fileName))
        subtitleDelegate.loadSubtitles(
            scope = viewModelScope,
            mediaName = currentInfo.fileName,
            searchKeyword = searchKeyword,
            localSubtitles = localSubtitleItem,
            mediaDurationMs = videoDurationMs,
            searchedSubtitle = searchedSubtitle,
            positionAfterAt = launchVideoParams.videoAttribute.positionAfterAt
        )
    }

    /**
     * 下载选中的字幕文件并在准备好本地 File 后进行回调
     *
     * @param cacheDirFile 字幕缓存目录文件
     * @param item 选中的字幕项
     * @param onReady 下载并处理成功后的回调函数，参数为准备好的本地字幕 File（失败时为 null）
     */
    fun selectSubtitle(cacheDirFile: File, item: SubtitleItem, onReady: (File?) -> Unit) {
        subtitleDelegate.selectSubtitle(
            scope = viewModelScope,
            cacheDirFile = cacheDirFile,
            item = item,
            onSuccess = onReady
        )
    }

    /**
     * 设置字幕的精确时间偏移量 (ms)
     *
     * @param offsetMs 时间偏移量（毫秒）
     */
    fun setSubtitleOffset(offsetMs: Long) {
        subtitleDelegate.setSubtitleOffset(offsetMs)
    }

    /**
     * 微调字幕的时间偏移量 (ms)
     *
     * @param deltaMs 偏移增量（毫秒）
     */
    fun addSubtitleOffset(deltaMs: Long) {
        subtitleDelegate.addSubtitleOffset(deltaMs)
    }

    /**
     * 更新字幕样式（字号、颜色、字体、加粗、底色等）
     *
     * @param styleBean 字幕样式配置对象
     */
    fun updateSubtitleStyle(styleBean: SubtitleStyleBean) {
        subtitleDelegate.updateSubtitleStyle(styleBean)
    }

    /**
     * 清除/移除当前加载的字幕
     */
    fun removeSubtitle() {
        subtitleDelegate.removeSubtitle()
    }

    /** 当前播放集所在目录；空白表示不可定位（fileBeanIndex==-1 停播态亦返回空） */
    private fun currentCategoryId(): String =
        videoList.getOrNull(_uiState.value.fileBeanIndex)?.categoryId.orEmpty()

    private fun localSubtitlesInCurrentDirectory(): List<SubtitleItem> =
        launchVideoParams.localSubtitleItem.inDirectory(currentCategoryId())

    /** 供 VideoActivity 自动挂载复用：当前集目录 + 文件名双重收敛 */
    fun matchingSubtitle(videoFileName: String): SubtitleItem? =
        findMatchingSubtitle(videoFileName, localSubtitlesInCurrentDirectory())

    /** 外部播放字幕：当前选中字幕优先（字幕面板手动选择或自动挂载，恒对应当前集，
     *  切集经 resetForNewMedia 清空）——手动选择的字幕恒传；文件名匹配仅在
     *  「字幕自动加载」打开时回退（与本页自动挂载门 launchVideoParams.videoAttribute.automaticSubtitle 同源） */
    fun externalSubtitle(videoFileName: String): SubtitleItem? =
        _uiState.value.selectedSubtitle
            ?: matchingSubtitle(videoFileName).takeIf { launchVideoParams.videoAttribute.automaticSubtitle }

    /**
     * 保存并上传当前字幕至当前视频所在的 115 目录
     *
     * @param cacheDirFile 字幕缓存目录文件
     * @param customFileName 可选的自定义文件名（若为空则优先使用当前搜索关键字 defaultSearchKeyword）
     */
    fun saveAndUploadSubtitle(cacheDirFile: File, customFileName: String? = null) {
        val parentCid = currentCategoryId()
        // 优先级：外部指定名称 -> 搜索关键字 -> 原始视频文件名兜底
        val finalFileName = customFileName?.trim()?.takeIf { it.isNotEmpty() }
            ?: _uiState.value.defaultSearchKeyword.ifBlank {
                _uiState.value.videoInfo?.fileName ?: launchVideoParams.videoInfo.fileName
            }
        subtitleDelegate.saveAndUploadCurrentSubtitle(
            scope = viewModelScope,
            cacheDirFile = cacheDirFile,
            videoFileName = finalFileName,
            targetCid = parentCid,
            onSuccess = {
                viewModelScope.launch {
                    FileCacheManager.notifyRemoteRefresh(parentCid)
                }
            }
        )
    }

    companion object {
        /**
         * 播完后自动循环动作的最小间隔（毫秒）
         *
         * 防紧密循环：若一次自动动作（自动连播换集 / 列表循环回绕 / 单集循环重播）
         * 从发起到再次播完不足该阈值，下一次自动动作被丢弃，视频停在末帧。
         * 闸门统一在 [onPlaybackCompleted] 入口判定，覆盖全部自动动作；
         * 手动切集不受此限制并会清零计时。不暴露为设置项（固定常量）。
         */
        private const val REPLAY_GUARD_MS = 1000L
    }
}
