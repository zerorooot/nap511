package github.zerorooot.nap511.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elvishew.xlog.XLog
import com.shuyu.gsyvideoplayer.listener.GSYMediaPlayerListener
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SubtitleRepository
import github.zerorooot.nap511.platform.AudioEvent
import github.zerorooot.nap511.platform.AudioEventBus
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.platform.ExternalUrlResult
import github.zerorooot.nap511.platform.InstalledPlayer
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.service.AudioService
import github.zerorooot.nap511.ui.model.SubtitleUiState
import github.zerorooot.nap511.ui.navigation.findMatchingSubtitle
import github.zerorooot.nap511.ui.navigation.inDirectory
import github.zerorooot.nap511.ui.player.AudioGSYManager
import github.zerorooot.nap511.ui.player.ExoPlayerInitializer
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.runSwallowingErrors
import github.zerorooot.nap511.util.subtitle.SubtitleDelegate
import github.zerorooot.nap511.util.subtitle.SubtitleEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

data class AudioPlaybackUiState(
    val currentMusic: FileBean? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Float = 0f,
    val currentPositionText: String = "00:00",
    val playbackSpeed: Float = 1.0f,
    val volume: Float = 1.0f,
    val isUserSeeking: Boolean = false,
    val userSeekProgress: Float = 0f
) {
    val displayProgress: Float
        get() = if (isUserSeeking) userSeekProgress else progress
}

data class AudioUiState(
    val playback: AudioPlaybackUiState = AudioPlaybackUiState(),
    val subtitle: SubtitleUiState = SubtitleUiState()
)

@HiltViewModel
class AudioViewModel @Inject constructor(
    application: Application,
    val fileRepository: FileRepository,
    val subtitleRepository: SubtitleRepository,
    private val toastProvider: ToastProvider,
    private val externalPlayerLauncher: ExternalPlayerLauncher,
) : AndroidViewModel(application) {

    var positionAfterAt: Boolean = false
    var automaticSubtitle: Boolean = false


    private val SEEK_STEP_MS = 15000L
    private val context = getApplication<Application>()

    private val subtitleDelegate =
        SubtitleDelegate(subtitleRepository, toastProvider) { newSubtitleState ->
            uiState = uiState.copy(subtitle = newSubtitleState)
        }

    var uiState by mutableStateOf(AudioUiState())
        private set

    // 常用属性重定向（兼容与内部便捷访问）
    val currentMusic: FileBean? get() = uiState.playback.currentMusic
    val isPlaying: Boolean get() = uiState.playback.isPlaying
    val isLoading: Boolean get() = uiState.playback.isLoading
    val progress: Float get() = uiState.playback.progress
    val currentPositionText: String get() = uiState.playback.currentPositionText
    val playbackSpeed: Float get() = uiState.playback.playbackSpeed
    val isUserSeeking: Boolean get() = uiState.playback.isUserSeeking
    val userSeekProgress: Float get() = uiState.playback.userSeekProgress

    val subtitleOffsetMs: Long get() = uiState.subtitle.offsetMs
    val currentLocalSubtitles: List<SubtitleItem> get() = uiState.subtitle.currentLocalSubtitles

    private var progressJob: Job? = null
    private var playJob: Job? = null

    /** 当前曲目文件名匹配的字幕/歌词（playAudio 切歌时计算；外部播放导出用；stop 清空）。
     *  读写全在 AudioViewModel 内部（playAudio/stop/launchExternalPlayer），完全私有——
     *  外部播放经 launchExternalPlayer 封装，字段无需对外暴露。
     *  不用 currentLocalSubtitles.firstOrNull() 替代：该列表会被 loadSubtitles 覆写
     *  （SubtitleDelegate.kt:62），firstOrNull 不再保证是文件名匹配项。 */
    private var matchedSubtitle: SubtitleItem? = null

    private val videoManger: AudioGSYManager = AudioGSYManager.instance()

    val durationMs: Long
        get() = videoManger.duration.coerceAtLeast(0L)

    private fun updatePlayback(update: AudioPlaybackUiState.() -> AudioPlaybackUiState) {
        uiState = uiState.copy(playback = uiState.playback.update())
    }

    private val listener = object : GSYMediaPlayerListener {
        override fun onPrepared() {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                XLog.i("AudioViewModel: onPrepared 触发，启动播放并同步服务，name=${currentMusic?.name}")
                updatePlayback { copy(isLoading = false, isPlaying = true) }
                videoManger.start() // 真正的启动播放
                startProgressTracker()
                startAudioService(currentMusic?.name ?: "")
            }
        }

        override fun onAutoCompletion() {
            viewModelScope.launch {
                updatePlayback { copy(isPlaying = false, progress = 1f) }
                stopProgressTracker()
                syncPlaybackState()
            }
        }

        override fun onError(what: Int, extra: Int) {
            viewModelScope.launch {
                stopAudioAndService()
                toastProvider.showToast("播放失败 ($what)")
            }
        }

        override fun onCompletion() {}
        override fun onBufferingUpdate(percent: Int) {}
        override fun onSeekComplete() {}
        override fun onInfo(what: Int, extra: Int) {}
        override fun onVideoSizeChanged() {}
        override fun onBackFullscreen() {}
        override fun onVideoPause() {}
        override fun onVideoResume() {}
        override fun onVideoResume(seek: Boolean) {}
    }

    // 1. 开始拖动
    fun onSeekStart() {
        updatePlayback { copy(isUserSeeking = true) }
        pause()
    }

    // 2. 拖动中改变数值
    fun onSeekChange(newProgress: Float) {
        val duration = videoManger.duration
        val posText = if (duration > 0) {
            val targetMs = (newProgress * duration).toLong()
            updateSubtitleForPosition(targetMs)
            "${formatTime(targetMs)}/${formatTime(duration)}"
        } else {
            currentPositionText
        }
        updatePlayback { copy(userSeekProgress = newProgress, currentPositionText = posText) }
    }

    // 3. 松开手指，执行 Seek 操作
    fun onSeekEnd() {
        val duration = videoManger.duration
        var targetProgress = progress
        var posText = currentPositionText
        if (duration > 0) {
            val targetMs = (userSeekProgress * duration).toLong()
            videoManger.seekTo(targetMs)
            targetProgress = userSeekProgress
            posText = "${formatTime(targetMs)}/${formatTime(duration)}"
            updateSubtitleForPosition(targetMs)
        }
        updatePlayback {
            copy(
                isUserSeeking = false,
                progress = targetProgress,
                currentPositionText = posText
            )
        }
        togglePlayPause()
    }

    init {
        videoManger.initContext(context)
        // GSY Exo 内核与全局拦截监听单点延迟初始化（幂等，首个播放路径触发）
        ExoPlayerInitializer.init()
        videoManger.setListener(listener)
        // 监听来自 Service 的状态同步事件
        viewModelScope.launch {
            AudioEventBus.events.collect { event ->
                when (event) {
                    is AudioEvent.SyncState -> syncFromManager()
                    is AudioEvent.Stop -> {
                        stop()
                    }
                }
            }
        }
    }

    /**
     * 从单例播放器拉取最新状态，更新 ViewModel Compose State
     */
    private fun syncFromManager() {
        val playing = videoManger.isPlaying
        updatePlayback { copy(isPlaying = playing) }
        if (playing) {
            startProgressTracker()
        } else {
            stopProgressTracker()
        }
    }

    fun playAudio(fileBean: FileBean, localSubtitles: List<SubtitleItem>) {
        val targetUniqueId = fileBean.uniqueId
        val currentUniqueId = currentMusic?.uniqueId

        XLog.i("AudioViewModel.playAudio: name=${fileBean.name}, uniqueId=$targetUniqueId, currentUniqueId=$currentUniqueId, isPlaying=$isPlaying, isLoading=$isLoading")

        // 1. 同音频点击处理
        if (targetUniqueId.isNotEmpty() && targetUniqueId == currentUniqueId) {
            if (isLoading) return
            if (isPlaying) {
                videoManger.seekTo(0)
                updateAudioTime()
            } else {
                if (progress >= 0.99f) {
                    videoManger.seekTo(0)
                }
                videoManger.start()
                updatePlayback { copy(isPlaying = true) }
                startProgressTracker()
                startAudioService(currentMusic?.name ?: "")
            }
            return
        }

        // 2. 切换新音频
        playJob?.cancel()
        videoManger.pause()
        stopProgressTracker()
        removeSubtitle()
        videoManger.setListener(listener)

        updatePlayback {
            copy(
                currentMusic = fileBean,
                isLoading = true,
                isPlaying = false,
                progress = 0f,
                currentPositionText = "00:00"
            )
        }
        // 自动加载字幕候选（目录收敛：仅当前歌曲所在目录的字幕参与匹配与编号）
        val localInDir = localSubtitles.inDirectory(fileBean.categoryId)
        val matched = findMatchingSubtitle(fileBean.name, localInDir)
        matchedSubtitle = matched
        subtitleDelegate.updateLocalSubtitles(listOfNotNull(matched))

        playJob = viewModelScope.launch {
            try {
                val playUrl = fileRepository.music(fileBean.pickCode)
                if (playUrl.isNotEmpty()) {
                    val headers = mapOf(
                        "Cookie" to UserSessionManager.cookie,
                        "User-Agent" to ConfigKeyUtil.USER_AGENT
                    )
                    videoManger.prepare(
                        playUrl,        // url
                        headers,        // headers (Map<String, String>?)
                        false,          // loop (是否循环播放)
                        playbackSpeed,  // speed (播放速度)
                        false,          // cache (是否开启缓存)
                        null,           // cachePath (缓存路径，传 null 为默认)
                        null            // overrideExtension (传 null 走自动媒体推断，切勿传 fileBean.name)
                    )

                    // 自动匹配并加载同名本地字幕（与视频播放逻辑完全对齐；matched 为切歌分支留存的同名匹配字幕）
                    if (automaticSubtitle && matched != null) {
                        val targetFileId = fileBean.fileId
                        XLog.i("AudioViewModel: 自动匹配到同名字幕: ${matched.name}，开始自动下载挂载")
                        selectSubtitle(context.cacheDir, matched) { srtFile ->
                            if (srtFile != null && currentMusic?.fileId == targetFileId) {
                                XLog.i("AudioViewModel: 自动加载字幕成功: ${matched.simpleName}")
                                toastProvider.showToast("自动加载字幕: ${matched.simpleName}")
                            }
                        }
                    }
                } else {
                    toastProvider.showToast("无法获取音频播放地址")
                    updatePlayback { copy(currentMusic = null, isLoading = false) }
                    syncPlaybackState()
                }
            } catch (e: CancellationException) {
                // 协程被取消时正常向外抛出，不弹 Toast，不破坏当前已启动的新音频状态
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                toastProvider.showToast("加载失败: ${e.message}")
                updatePlayback { copy(currentMusic = null, isLoading = false) }
                syncPlaybackState()
            }
        }
    }

    // --- 外部播放（第三方播放器）：取链 / 让位 / 分派封装 / 字幕规则 ---

    /**
     * 外部播放取链：115 音乐 API 直链（与内置 playAudio 的 fileRepository.music 同源）。
     * 失败（含空白直链）返回 Failure(0, "")——message 恒空：统一失败分支的追加逻辑
     * 零触发，音频 Toast 与现状逐字一致；禁返 Success("")（空串漏进 Intent 是埋给
     * 未来的雷，归类层收口）；诊断留 XLog。
     * music API 无 code 字段，永不产生 911；后续 API 升级时在此一行映射
     * CODE_NEED_CAPTCHA 即接入，调用方零改动。
     * CancellationException 原样上抛（页面离开的协程取消不是业务失败）。
     */
    suspend fun fetchExternalAudioUrl(fileBean: FileBean): ExternalUrlResult = try {
        val url = fileRepository.music(fileBean.pickCode)
        if (url.isBlank()) ExternalUrlResult.Failure(0, "") else ExternalUrlResult.Success(url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        XLog.w("AudioViewModel: fetchExternalAudioUrl failed, pickCode=${fileBean.pickCode}, err=${e.message}")
        ExternalUrlResult.Failure(0, "")
    }

    /**
     * 外部播放让位钩子（两入口 onBeforeStart 共用）：暂停内置播放器并停掉前台
     * 服务通知（外部播放期间通知栏无 nap511 通知）。幂等，重入安全。
     * 只停服务不动播放器：发 ACTION_STOP（AudioService 仅 stopForeground+stopSelf，
     * 播放器状态与进度保留；不用会清播放状态丢进度的 stop()）。返回后点播放经
     * togglePlayPause/onPrepared 的 startAudioService 自动重建服务。
     * 无条件停：不以「有曲目」代理「服务可能在跑」——切歌取链失败路径
     * currentMusic 置 null 但服务未停（见 playAudio 失败分支），带条件门会致
     * 外部播放期间通知滞留；服务未跑时 ACTION_STOP 瞬时拉起即停（该分支先于
     * startForeground 即 stopSelf，不闪现通知），无害。
     * 无条件 pause：不以 UI 态 isPlaying 代理「manager 实际在播」——
     * isPlaying 经 AudioEventBus.SyncState 异步收敛，存在「manager 在播但
     * isPlaying=false」的毫秒级窗口，带守卫会漏 pause 致双声道；
     * GSYVideoBaseManager.pause() 有 null 守卫（GSYVideoBaseManager.java:694-698），
     * VM 层 pause() 非播放态无副作用。
     * stopAudioService 经 runCatching 包裹：targetSdk=37，用户在取链窗口（1–3s）
     * 内切后台时本钩子延迟在后台触发，startService 可能受后台策略限制抛异常——
     * 而 onBeforeStart 位于 dispatchAndLaunch 的 try 块外，未捕获异常会直接崩溃。
     * pause 是防双声道的功能关键，停通知尽力而为：失败仅通知栏滞留旧态。
     * 只 pause 不 cancel playJob：加载中被调起的抢跑由入口 isLoading 守卫拦截。
     */
    fun yieldForExternalPlay() {
        // 无条件 pause + 停服务：理由见 KDoc「无条件停」/「无条件 pause」段
        pause()
        runSwallowingErrors { stopAudioService() }
    }

    /**
     * 「外部播放」统一入口（MusicDetailScreen 顶栏按钮 / 选择器重入共用）：
     * 走 ExternalPlayerLauncher 单点分派。取链延迟到目标播放器确定后；
     * 字幕 = 手动选择优先、无选择回退文件名匹配。
     * 分派挂 viewModelScope（activity 级 VM）：用户在分派窗口内导航离开
     * MusicDetail，分派仍会完成并调起外部播放器（内置音频已让位暂停）。
     *
     * 同名符号说明：VideoActivity.launchExternalVideo 为视频播放页入口
     * （既有，仅视频）；本函数为音频外部播放入口（MusicDetailScreen）；
     * FileScreen 的 launchExternal 为文件菜单入口（视频+音频）。
     * 三者媒体范围交叉，勿望文生义。
     */
    fun launchExternalPlayer(
        setPackage: String? = null,
        onShowSheet: (List<InstalledPlayer>) -> Unit
    ) {
        // 点击时固化曲目与字幕：若留到协程内读取，点击与协程体执行之间切歌会
        // 造成旧曲链接配新曲字幕的错配
        val music = currentMusic ?: return
        val subtitle = externalSubtitleFor(music)
        viewModelScope.launch {
            externalPlayerLauncher.dispatchAndLaunch(
                urlProvider = { fetchExternalAudioUrl(music) },
                mimeType = "audio/*",
                mediaName = music.name,
                subtitle = subtitle,
                setPackage = setPackage,
                onBeforeStart = { yieldForExternalPlay() },
                onShowSheet = onShowSheet
            )
        }
    }

    // 字幕优先级规则单一事实源：当前曲目 →
    // 手动选择优先（selected = 字幕面板手动选择或自动挂载，恒对应当前曲目，
    // 切歌经 removeSubtitle 清空），无选择回退切歌留存匹配；非当前曲目 →
    // candidates 内文件名匹配。MusicDetail 入口只传当前曲目（candidates 缺省空）；
    // FileScreen 入口传当前列表作 candidates。
    // 开关语义：手动选择的字幕恒传（不受「字幕自动加载」开关约束）；文件名匹配的
    // 字幕受开关（automaticSubtitle，MainScreen 同步）把关——关时匹配返 null 不传
    fun externalSubtitleFor(
        fileBean: FileBean,
        candidates: List<SubtitleItem> = emptyList()
    ): SubtitleItem? =
        if (currentMusic?.uniqueId == fileBean.uniqueId)
            uiState.subtitle.selectedSubtitle ?: matchedSubtitle.takeIf { automaticSubtitle }
        else
            findMatchingSubtitle(fileBean.name, candidates).takeIf { automaticSubtitle }

    fun pause() {
        videoManger.pause()
        updatePlayback { copy(isPlaying = false) }
        stopProgressTracker()
        syncPlaybackState()
    }

    fun togglePlayPause() {
        if (isLoading) return
        if (isPlaying) {
            pause()
        } else {
            videoManger.start()
            updatePlayback { copy(isPlaying = true) }
            startProgressTracker()
        }
        startAudioService(currentMusic?.name ?: "")
    }

    private fun startAudioService(title: String) {
        val intent = Intent(context, AudioService::class.java).apply {
            putExtra("title", title)
        }
        context.startForegroundService(intent)
    }

    private fun stopAudioService() {
        val intent = Intent(context, AudioService::class.java).apply {
            action = AudioService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun stopAudioAndService() {
        stop()
        stopAudioService()
        videoManger.playbackSpeed = 1.0f
        updatePlayback { copy(playbackSpeed = 1.0f, volume = 1.0f) }
    }

    private fun stop() {
        playJob?.cancel()
        stopProgressTracker()
        removeSubtitle()
        matchedSubtitle = null
        updatePlayback {
            copy(
                currentMusic = null,
                isPlaying = false,
                isLoading = false,
                progress = 0f,
                currentPositionText = "00:00"
            )
        }
        videoManger.releaseMediaPlayer()
    }

    fun updateAudioTime() {
        val duration = videoManger.duration
        val current = videoManger.currentPosition
        if (duration > 0 && !isUserSeeking) {
            val newProgress = current.toFloat() / duration.toFloat()
            val newPosText = "${formatTime(current)}/${formatTime(duration)}"
            updatePlayback { copy(progress = newProgress, currentPositionText = newPosText) }
            updateSubtitleForPosition(current)
        }
    }

    fun onRewind() {
        videoManger.seekRelative(-SEEK_STEP_MS)
        updateAudioTime()
        syncPlaybackState()
    }

    // 响应快进 15 秒
    fun onFastForward() {
        videoManger.seekRelative(SEEK_STEP_MS)
        updateAudioTime()
        syncPlaybackState()
    }

    fun changeSpeed(speed: Float) {
        updatePlayback { copy(playbackSpeed = speed) }
        videoManger.setSpeed(speed, true)
        videoManger.playbackSpeed = speed
        syncPlaybackState()
    }

    fun changeVolume(v: Float) {
        updatePlayback { copy(volume = v) }
        videoManger.setVolume(v)
    }

    // --- 字幕业务代理函数 ---

    /**
     * 搜集/检索字幕（结合迅雷 API 与 115 同目录字幕）
     */
    fun loadSubtitles(
        searchKeyword: String = "",
        localSubtitles: List<SubtitleItem> = currentLocalSubtitles
    ) {
        subtitleDelegate.loadSubtitles(
            scope = viewModelScope,
            mediaName = currentMusic?.name ?: "",
            searchKeyword = searchKeyword,
            localSubtitles = localSubtitles,
            mediaDurationMs = videoManger.duration,
            positionAfterAt = positionAfterAt
        )
    }

    /**
     * 选择并下载准备字幕
     */
    fun selectSubtitle(
        cacheDirFile: File,
        item: SubtitleItem,
        onSuccess: ((File?) -> Unit)? = null
    ) {
        subtitleDelegate.selectSubtitle(
            scope = viewModelScope,
            cacheDirFile = cacheDirFile,
            item = item,
            currentPositionMs = videoManger.currentPosition,
            onSuccess = onSuccess
        )
    }

    /**
     * 移除当前选中的字幕
     */
    fun removeSubtitle() {
        subtitleDelegate.removeSubtitle()
    }

    /**
     * 设置时间偏移量 (ms)
     */
    fun setSubtitleOffset(offsetMs: Long) {
        subtitleDelegate.setSubtitleOffset(offsetMs, videoManger.currentPosition)
    }

    /**
     * 微调时间偏移量 (ms)
     */
    fun addSubtitleOffset(deltaMs: Long) {
        subtitleDelegate.addSubtitleOffset(deltaMs, videoManger.currentPosition)
    }

    /**
     * 保存并上传当前字幕（连同本地时间偏移修正）至当前音乐所在的 115 目录
     */
    fun saveAndUploadCurrentSubtitle(cacheDirFile: File, targetCid: String) {
        val musicName = currentMusic?.name ?: ""
        subtitleDelegate.saveAndUploadCurrentSubtitle(
            scope = viewModelScope,
            cacheDirFile = cacheDirFile,
            videoFileName = musicName,
            targetCid = targetCid,
            onSuccess = {
                viewModelScope.launch {
                    FileCacheManager.notifyRemoteRefresh(targetCid)
                }
            }
        )
    }

    /**
     * 点击某一字幕行跳转播放
     */
    fun seekToSubtitleEntry(entry: SubtitleEntry) {
        val targetMs = (entry.startMs - subtitleOffsetMs).coerceAtLeast(0L)
        videoManger.seekTo(targetMs)
        updateAudioTime()
        syncPlaybackState()
    }

    /**
     * 根据当前播放时刻与偏移量，匹配当前显示的字幕文本与行号
     */
    fun updateSubtitleForPosition(currentMs: Long = videoManger.currentPosition) {
        subtitleDelegate.updateSubtitleForPosition(currentMs)
    }

    /**
     * 播放进度轮询：1s 一次驱动进度条与字幕定位。通知栏进度不依赖本循环——
     * MediaSession 按 PlaybackState 的位置与速率连续插值，状态变更经
     * [syncPlaybackState] 显式刷新即可。
     */
    private fun startProgressTracker() {
        stopProgressTracker()
        progressJob = viewModelScope.launch {
            while (isPlaying) {
                updateAudioTime()
                delay(1000.milliseconds)
            }
        }
    }

    /**
     * 播放状态同步的唯一漏斗：每次播放状态变更（播放/暂停/seek/快进快退/切歌/播完）
     * 必须经此刷新通知栏 MediaSession，取消周期轮询后通知栏状态不会停摆。
     * 新增播放控制路径时须调用本函数，避免漏同步。
     */
    private fun syncPlaybackState() {
        val intent = Intent(context, AudioService::class.java).apply {
            action = AudioService.ACTION_UPDATE_STATE
            putExtra("title", currentMusic?.name ?: "")
        }
        context.startService(intent)
    }

    private fun stopProgressTracker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    override fun onCleared() {
        stopAudioAndService()
    }
}
