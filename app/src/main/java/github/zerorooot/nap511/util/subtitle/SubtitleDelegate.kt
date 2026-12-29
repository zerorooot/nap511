package github.zerorooot.nap511.util.subtitle

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.SubtitleSourceType
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.SubtitleUiState
import github.zerorooot.nap511.data.repository.SubtitleRepository
import github.zerorooot.nap511.util.keyWord
import github.zerorooot.nap511.platform.ToastProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 核心字幕管理代理类
 *
 * 托管 AudioViewModel 与 VideoViewModel 中的字幕与歌词业务逻辑，包括：
 * - 检索/搜索字幕（迅雷 API + 115 同目录字幕）
 * - 下载并解析/准备字幕文件
 * - 调整时间偏移量 (ms)
 * - 清除/移除字幕
 * - 上传字幕文件至 115 网盘
 * - 根据实时播放时刻定位字幕/歌词行
 */
class SubtitleDelegate(
    private val subtitleRepository: SubtitleRepository,
    private val toastProvider: ToastProvider,
    private val onStateChanged: ((SubtitleUiState) -> Unit)? = null
) {
    private val _uiState = MutableStateFlow(SubtitleUiState())
    val uiState: StateFlow<SubtitleUiState> = _uiState.asStateFlow()

    val state: SubtitleUiState get() = _uiState.value

    private fun updateState(update: SubtitleUiState.() -> SubtitleUiState) {
        val old = _uiState.value
        _uiState.update(update)
        val new = _uiState.value
        // distinct 门：状态实际变化才外发回调，播放期高频调用不产生冗余下游拷贝
        if (new != old) onStateChanged?.invoke(new)
    }

    private var loadSubtitlesJob: Job? = null
    private var selectSubtitleJob: Job? = null

    /**
     * 搜集/检索字幕（结合迅雷 API 与 115 同目录字幕）
     */
    fun loadSubtitles(
        scope: CoroutineScope,
        mediaName: String,
        searchKeyword: String = "",
        localSubtitles: List<SubtitleItem>,
        mediaDurationMs: Long = 0L,
        searchedSubtitle: Boolean = true,
        positionAfterAt: Boolean
    ) {
        updateState { copy(currentLocalSubtitles = localSubtitles) }
        loadSubtitlesJob?.cancel()
        loadSubtitlesJob = scope.launch {
            val keyword = searchKeyword.ifBlank {
                mediaName.keyWord(positionAfterAt)
            }

            updateState {
                copy(
                    isSearchLoading = true,
                    isLoading = true,
                    defaultSearchKeyword = keyword
                )
            }
            runCatching {
                val result = subtitleRepository.getSubtitles(
                    searchKeyword = keyword,
                    oneOneFiveSubtitles = localSubtitles,
                    videoDurationMs = if (mediaDurationMs > 0) mediaDurationMs else 0L
                )
                updateState {
                    copy(
                        subtitles = result,
                        searchedSubtitle = searchedSubtitle,
                        isSearchLoading = false,
                        isLoading = false
                    )
                }
            }.onFailure { e ->
                XLog.e("SubtitleDelegate: 检索字幕失败", e)
                updateState { copy(isSearchLoading = false, isLoading = false) }
            }
        }
    }

    /**
     * 选择并下载准备字幕
     *
     * @param scope CoroutineScope
     * @param cacheDirFile 缓存目录
     * @param item 选中的字幕数据项
     * @param currentPositionMs 当前播放时刻（毫秒），用于下载解析后立即重新计算歌词位置
     * @param onSuccess 成功回调，传递解析好的本地 SRT 文件
     */
    fun selectSubtitle(
        scope: CoroutineScope,
        cacheDirFile: File,
        item: SubtitleItem,
        currentPositionMs: Long? = null,
        onSuccess: ((File?) -> Unit)? = null
    ) {
//        updateState { copy(isLoading = true) }
        selectSubtitleJob?.cancel()
        selectSubtitleJob = scope.launch {
            XLog.d("SubtitleDelegate: 开始下载并准备字幕: ${item.simpleName}")
            val srtFile = subtitleRepository.downloadAndPrepareSubtitle(cacheDirFile, item)
            if (srtFile != null) {
                // （解析路径回退）：SrtParser.parse 移出主线程需可注入 parse dispatcher 才能同时
                // 保持「快速切歌取消在途 job」的确定性语义（withContext(Dispatchers.Default) 为真实
                // 线程不可中断运行，破坏取消测试）——列为后续精修，此处保持原调度。
                val parsedEntries = SrtParser.parse(srtFile)
                XLog.i("SubtitleDelegate: 字幕解析完成: ${item.simpleName}, 解析到 ${parsedEntries.size} 条字幕")
                updateState {
                    copy(
                        selectedSubtitle = item,
                        entries = parsedEntries,
//                        isLoading = false
                    )
                }
                if (currentPositionMs != null) {
                    updateSubtitleForPosition(currentPositionMs)
                }
                onSuccess?.invoke(srtFile)
            } else {
                if (!isActive) return@launch
//                updateState { copy(isLoading = false) }
                XLog.w("SubtitleDelegate: 下载字幕失败: ${item.simpleName}")
                toastProvider.showToast("加载字幕失败: ${item.simpleName}")
                onSuccess?.invoke(null)
            }
        }
    }

    /**
     * 移除/清除当前绑定的字幕
     */
    fun removeSubtitle() {
        selectSubtitleJob?.cancel()
        selectSubtitleJob = null
        updateState {
            copy(
                selectedSubtitle = null,
                entries = emptyList(),
                currentText = "",
                currentIndex = -1,
                offsetMs = 0L
            )
        }
    }

    /**
     * 为新切换的媒体重置字幕状态（清空候选与选中项、重置偏移量与任务，保留字幕样式）
     *
     * @param newKeyword 新媒体的默认搜索关键字
     */
    fun resetForNewMedia(newKeyword: String) {
        XLog.d("SubtitleDelegate: 为新媒体重置字幕状态，新关键字: $newKeyword")
        loadSubtitlesJob?.cancel()
        loadSubtitlesJob = null
        selectSubtitleJob?.cancel()
        selectSubtitleJob = null
        updateState {
            copy(
                subtitles = emptyList(),
                selectedSubtitle = null,
                currentLocalSubtitles = emptyList(),
                entries = emptyList(),
                currentText = "",
                currentIndex = -1,
                offsetMs = 0L,
                searchedSubtitle = false,
                isLoading = false,
                isSearchLoading = false,
                defaultSearchKeyword = newKeyword
                // subtitleStyle 保持原样不重置
            )
        }
    }

    /**
     * 更新同目录/本地候选字幕列表，并清除上一首歌曲的候选字幕搜索结果
     */
    fun updateLocalSubtitles(localSubtitles: List<SubtitleItem>) {
        updateState {
            copy(
                currentLocalSubtitles = localSubtitles,
                subtitles = localSubtitles
            )
        }
    }

    /**
     * 设置时间偏移量 (ms)
     */
    fun setSubtitleOffset(offsetMs: Long, currentPositionMs: Long? = null) {
        updateState { copy(offsetMs = offsetMs) }
        if (currentPositionMs != null) {
            updateSubtitleForPosition(currentPositionMs)
        }
    }

    /**
     * 微调时间偏移量 (ms)
     */
    fun addSubtitleOffset(deltaMs: Long, currentPositionMs: Long? = null) {
        val newOffset = state.offsetMs + deltaMs
        updateState { copy(offsetMs = newOffset) }
        if (currentPositionMs != null) {
            updateSubtitleForPosition(currentPositionMs)
        }
    }

    /**
     * 更新字幕外观样式 (适用于视频播放器)
     */
    fun updateSubtitleStyle(styleBean: SubtitleStyleBean) {
        updateState { copy(subtitleStyle = styleBean) }
    }


    /**
     * 保存当前字幕至 115 目录（自动将本地设置的时间偏移量应用并修正到字幕文件中）
     */
    fun saveAndUploadCurrentSubtitle(
        scope: CoroutineScope,
        cacheDirFile: File,
        videoFileName: String,
        targetCid: String,
        onSuccess: (() -> Unit)? = null
    ) {
        val selectedItem = state.selectedSubtitle
        val entries = state.entries
        if (selectedItem == null || entries.isEmpty()) {
            toastProvider.showToast("当前未加载或选择任何字幕，无法保存")
            return
        }
        if (targetCid.isBlank()) {
            toastProvider.showToast("无法获取当前视频所在目录 ID")
            return
        }

        val offsetMs = state.offsetMs
        val baseName = videoFileName.substringBeforeLast('.').trim()
        // 构造上传至 115 的同名字幕文件名（例如 VideoName.srt）
        val subtitleCount = state.currentLocalSubtitles.filter {
            it.name.startsWith(baseName)
        }.size
        val numberName = baseName + if (subtitleCount > 0) "($subtitleCount)" else ""

        val uploadFileName = "$numberName.srt"

        scope.launch {
            toastProvider.showToast("正在处理并保存字幕至 115 网盘...")
            runCatching {
                // 1. 根据当前 entries 和 offsetMs 生成已修改偏移量的 SRT 文本内容
                // generateSrtText（数千条）+ writeText 移出主线程（保存字幕时主线程 50-300ms 阻塞）
                val srtContent = withContext(Dispatchers.Default) {
                    SrtParser.generateSrtText(entries, offsetMs)
                }
                if (srtContent.isBlank()) {
                    toastProvider.showToast("字幕导出内容为空")
                    return@launch
                }

                // 2. 将内容写入本地临时文件
                val subDir = File(cacheDirFile, "subtitles").apply { if (!exists()) mkdirs() }
                val tempSrtFile = File(subDir, "save_${selectedItem.id}.srt")
                withContext(Dispatchers.Default) {
                    tempSrtFile.writeText(srtContent, Charsets.UTF_8)
                }


                // 4. 上传至 115 网盘
                subtitleRepository.uploadCustomSrtFileTo115(tempSrtFile, uploadFileName, targetCid)
            }.onSuccess { result ->
                if (result.state) {
                    // 5. 上传成功后，重置本地 offsetMs 归 0（因为偏移量已被应用并固化在上传的文件中）
                    //updateState { copy(offsetMs = 0L) }
                    toastProvider.showToast("字幕已成功保存并上传至 115 网盘")
                    if (result.data != null) {
                        val subtitleItem = SubtitleItem(
                            id = "115_${result.data.pickCode}",
                            name = uploadFileName,
                            simpleName = uploadFileName,
                            sourceType = SubtitleSourceType.ONE_ONE_FIVE,
                            pickCode = result.data.pickCode,
                            fileId = result.data.fileId,
                            categoryId = targetCid
                        )
                        updateState { copy(currentLocalSubtitles = currentLocalSubtitles + subtitleItem) }
                    }
                    onSuccess?.invoke()
                } else {
                    toastProvider.showToast("保存字幕失败: ${result.message}")
                }
            }.onFailure { e ->
                XLog.e("SubtitleDelegate: 保存并上传字幕发生异常", e)
                toastProvider.showToast("保存字幕发生异常: ${e.localizedMessage}")
            }
        }
    }

    /**
     * 根据当前播放时刻与偏移量，定位当前显示的字幕文本与行号
     */
    fun updateSubtitleForPosition(currentMs: Long) {
        val entries = state.entries
        if (entries.isEmpty()) {
            if (state.currentText.isNotEmpty() || state.currentIndex != -1) {
                updateState { copy(currentText = "", currentIndex = -1) }
            }
            return
        }

        val adjustedMs = currentMs + state.offsetMs

        // 二分查找最后一条 startMs <= adjustedMs 的条目（entries 已按 startMs 升序），
        // 全部条目晚于当前时刻时回落首条，与原线性扫描语义一致
        var lo = 0
        var hi = entries.size - 1
        var matched = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (entries[mid].startMs <= adjustedMs) {
                matched = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }

        // 仍定位在同一条目且文案未变则跳过——播放期每秒多次调用，
        // 仅歌词行边界产生状态变化
        if (matched == state.currentIndex && state.currentText == entries[matched].text) return
        updateState { copy(currentText = entries[matched].text, currentIndex = matched) }
    }
}