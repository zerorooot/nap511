package github.zerorooot.nap511.ui.navigation

import android.content.Context
import android.content.Intent
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.LaunchVideoParams
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.SubtitleSourceType
import github.zerorooot.nap511.data.model.VideoAttributeBean
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.data.model.VideoInfoBean
import github.zerorooot.nap511.data.model.isPlayableVideo
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.platform.AndroidToastProvider
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.activity.VideoActivity
import github.zerorooot.nap511.ui.model.AudioPlayerController
import github.zerorooot.nap511.ui.model.FileDialogController
import github.zerorooot.nap511.ui.model.MediaViewerStateHolder
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.util.TextFileHelper
import github.zerorooot.nap511.util.TextValidationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 文件打开结果状态
 */
sealed interface FileOpenResult {
    data class Success(val mediaType: String, val message: String) : FileOpenResult
    data class Failure(val message: String) : FileOpenResult
    data class Unsupported(val fileName: String) : FileOpenResult
}

/**
 * 伴随字幕辅助方法
 */
fun isSubtitleFile(fileName: String): Boolean {
    val supportedSubtitleExts = setOf("srt", "vtt", "ass", "ssa", "sub", "lrc")
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    return supportedSubtitleExts.contains(ext)
}

fun extractSubtitles(files: List<FileBean>): List<SubtitleItem> {
    return files.filter { !it.isFolder && isSubtitleFile(it.name) }.map { fileBean ->
        val ext = fileBean.name.substringAfterLast('.', "srt").lowercase(Locale.US)
        val durationMs = (fileBean.playLong * 1000).toLong()

        SubtitleItem(
            id = "115_${fileBean.pickCode}",
            name = fileBean.name,
            simpleName = fileBean.name,
            sourceType = SubtitleSourceType.ONE_ONE_FIVE,
            pickCode = fileBean.pickCode,
            fileId = fileBean.fileId,
            ext = ext,
            durationMs = durationMs,
            categoryId = fileBean.categoryId
        )
    }
}

/** 仅保留归属于指定目录的字幕；cid 空白返回空，非空按相等过滤（天然排除空 categoryId 项）。 */
fun List<SubtitleItem>.inDirectory(cid: String): List<SubtitleItem> =
    if (cid.isBlank()) emptyList() else filter { it.categoryId == cid }

/**
 * 生成随机播放的连播队列：抽中项固定在首位，其余项随机排列。
 *
 * 只负责「队列顺序」这一件事：可播过滤、VideoBean 映射、字幕提取仍由 [FileOpener.openVideo]
 * 统一完成；调用方需保证 [picked] 来自 [pool]（正常链路由 openRandomVideo 的 candidates 保证）。
 */
internal fun shuffledPlayQueue(pool: List<FileBean>, picked: FileBean): List<FileBean> {
    val rest = pool.toMutableList()
    // 按 equals 只移除首个匹配项：同 pickCode 但其它字段不同的实例必须留在队列里
    rest.remove(picked)
    // picked 置顶，其余项由 stdlib 洗牌；长度与 pool 一致，不丢不重
    return listOf(picked) + rest.shuffled()
}

/**
 * 根据媒体文件名自动寻找同级目录中匹配的本地字幕/歌词文件
 *
 * 匹配规则（音视频统一）：
 * 1. 完全同名（如 audio.mp3 <-> audio.srt 或 audio.lrc）
 * 2. 字幕名的前面是媒体名字（如 audio.mp3 <-> audio.zh.srt 或 audio.chs.lrc）
 *
 * @param mediaFileName 媒体文件名（含后缀，如 "song.mp3"）
 * @param subtitles 同目录下的候选字幕列表
 * @return 匹配到的首个字幕项，若无匹配则返回 null
 */
fun findMatchingSubtitle(mediaFileName: String, subtitles: List<SubtitleItem>): SubtitleItem? {
    if (subtitles.isEmpty()) return null
    val mediaBaseName = mediaFileName.substringBeforeLast('.').trim()
    if (mediaBaseName.isEmpty()) return null
    return subtitles.find { item ->
        val subtitleBaseName = item.name.substringBeforeLast('.').trim()
        //可能造成误匹配，如播放 Track 1.mp3（baseName 为 Track 1），
        //如果同目录下有 Track 10.lrc 或 Track 11.lrc，"Track 10".startsWith("Track 1") 为 true，导致第 1 首曲目被错误挂载了第 10 首的歌词
        //或者播放 S01E01.mkv 时，会把 S01E010.srt、S01E01 Extra.srt 误判为完全匹配并自动挂载
        //又或者Love.mp3 会错误匹配到同目录的 Lover.lrc、Lovely.lrc
        subtitleBaseName.equals(mediaBaseName, ignoreCase = true) ||
                subtitleBaseName.startsWith(mediaBaseName, ignoreCase = true)
    }
}

/**
 * 公共文件打开器（纯领域类，无 ViewModel 依赖）
 *
 * 遵循高内聚、低耦合原则：
 * 1. 查看器瞬态数据与缓存依赖 [MediaViewerStateHolder]；
 * 2. 音频控制依赖 [AudioPlayerController] 抽象接口；
 * 3. 弹窗交互依赖 [FileDialogController] 抽象接口；
 * 4. 统一处理各类文件（视频、音频、图片、文本、网页、压缩包、种子、文件夹）的校验、下载、参数装配与路由导航。
 */
class FileOpener(
    private val context: Context,
    private val fileRepository: FileRepository,
    private val mediaViewerStateHolder: MediaViewerStateHolder,
    private val audioPlayerController: AudioPlayerController,
    private val fileDialogController: FileDialogController? = null,
    private val settingUiState: () -> SettingUiState,
    private val onOpenFolder: ((String) -> Unit)? = null,
    private val onNavigate: (Route) -> Unit,
    private val onLaunchVideoIntent: ((Intent) -> Unit),
    private val toastProvider: ToastProvider = AndroidToastProvider(context),
) {

    /**
     * 统一打开入口
     *
     * @param fileBean 要打开的文件对象
     * @param siblingFiles 同级目录下的文件列表（用于装配连播视频列表、图片轮播列表或匹配伴随字幕）
     * @param fromTerminal 是否来自命令行终端环境（为 true 时打开音频会自动跳转音乐详情）
     */
    suspend fun open(
        fileBean: FileBean,
        siblingFiles: List<FileBean> = emptyList(),
        fromTerminal: Boolean = false
    ): FileOpenResult {
        return when {
            fileBean.isVideo == 1 -> {
                val ok = openVideo(fileBean, siblingFiles)
                if (ok) FileOpenResult.Success("video", "已启动视频播放器: ${fileBean.name}")
                else FileOpenResult.Failure("获取视频播放信息失败")
            }

            fileBean.photoThumb.isNotEmpty() || fileBean.fileIco == R.drawable.png -> {
                openPhoto(fileBean, siblingFiles)
                FileOpenResult.Success("photo", "已打开图片预览: ${fileBean.name}")
            }

            fileBean.fileIco == R.drawable.mp3 -> {
                openAudio(fileBean, siblingFiles, navigateToDetail = fromTerminal)
                FileOpenResult.Success("audio", "已开始播放音频: ${fileBean.name}")
            }

            fileBean.fileIco == R.drawable.txt -> {
                val ok = openText(fileBean)
                if (ok) FileOpenResult.Success("text", "已打开文本阅读器: ${fileBean.name}")
                else FileOpenResult.Failure("文本打开失败或超出大小限制")
            }

            fileBean.fileIco == R.drawable.web -> {
                val ok = openWeb(fileBean)
                if (ok) FileOpenResult.Success("web", "已打开网页预览: ${fileBean.name}")
                else FileOpenResult.Failure("网页打开失败或超出大小限制")
            }

            fileBean.fileIco == R.drawable.torrent -> {
                val ok = openTorrent(fileBean)
                if (ok) FileOpenResult.Success("torrent", "已提交种子解析任务: ${fileBean.name}")
                else FileOpenResult.Failure("当前环境不支持打开种子解析弹窗")
            }

            fileBean.fileIco == R.drawable.zip -> {
                val ok = openZip(fileBean)
                if (ok) FileOpenResult.Success("zip", "已打开压缩包预览: ${fileBean.name}")
                else FileOpenResult.Failure("当前环境不支持打开压缩包弹窗，请使用 'unzip -l' 预览")
            }

            else -> {
                FileOpenResult.Unsupported(fileBean.name)
            }
        }
    }

    /**
     * 打开文件夹并跳转至 [Route.MyFile] (FileScreen)
     */
    fun openFolder(targetCid: String) {
        onOpenFolder?.invoke(targetCid)
        onNavigate(Route.MyFile)
    }

    /**
     * 打开视频文件并启动 [VideoActivity]
     */
    suspend fun openVideo(
        fileBean: FileBean,
        siblingFiles: List<FileBean> = emptyList(),
        isForceOpen: Boolean = false,
        // 队列来源与字幕来源解耦：默认同源，普通点播 / open() / 终端零改动；
        // 随机播放洗牌时只替换队列，字幕候选仍按 siblingFiles 的目录序提取。
        queueSource: List<FileBean> = siblingFiles
    ): Boolean {
        audioPlayerController.pauseAudio()
        val videoList = queueSource.filter {
            // 口径统一：与随机播放池共用 isPlayableVideo（playLong<=0 或 pickCode 为空的项留在队列里只会点到坏视频）
            // 强行打开（isForceOpen）时例外保留被点项本身，保证它在队列中就地保序、下标可定位
            it.isPlayableVideo || (isForceOpen && it.pickCode == fileBean.pickCode)
        }.map {
            VideoBean(
                name = it.name,
                pickCode = it.pickCode,
                fileId = it.fileId,
                time = it.playLongString,
                isStar = it.isStar,
                categoryId = it.categoryId
            )
        }.ifEmpty {
            listOf(
                VideoBean(
                    name = fileBean.name,
                    pickCode = fileBean.pickCode,
                    fileId = fileBean.fileId,
                    time = fileBean.playLongString,
                    isStar = fileBean.isStar,
                    categoryId = fileBean.categoryId
                )
            )
        }
        val fileBeanIndex =
            videoList.indexOfFirst { it.pickCode == fileBean.pickCode }.coerceAtLeast(0)
        val localSubtitleList = extractSubtitles(siblingFiles)
        XLog.d(
            "FileOpener.openVideo start: pickCode=${fileBean.pickCode}, name=${fileBean.name}, " +
                    "queueSize=${videoList.size}, index=$fileBeanIndex, isForceOpen=$isForceOpen"
        )

        val settings = settingUiState()
        // 取链逻辑仅一份（与 fetchExternalVideoUrl 共用），videoLinkMode 分叉收拢在 resolveVideoUrl 内
        val video = resolveVideoUrl(fileBean, fileBeanIndex)

        if (video == null) {
            toastProvider.showToast("获取视频播放信息失败")
            return false
        }

        val videoAttributeBean = VideoAttributeBean(
            isAutoRotate = settings.autoRotateEnabled,
            videoLinkMode = settings.videoLinkMode,
            autoJumpRetry = settings.autoJumpRetry,
            hideLoading = settings.hideLoadingView,
            positionAfterAt = settings.positionAfterAt,
            automaticSubtitle = settings.automaticSubtitle,
            // 循环模式随快照下发：播放中改设置不影响当前播放，下次打开生效
            videoRepeatMode = settings.videoRepeatMode
        )
        val launchVideoParams = LaunchVideoParams(
            videoInfo = video,
            videoAttribute = videoAttributeBean,
            localSubtitleItem = localSubtitleList,
            videoList = videoList,
            categoryId = fileBean.categoryId
        )
        val launchVideoParamsJson = Gson().toJson(launchVideoParams, LaunchVideoParams::class.java)
        val intent = Intent(context, VideoActivity::class.java).apply {
            putExtra("bean", launchVideoParamsJson)
        }
        onLaunchVideoIntent.invoke(intent)
        return true
    }

    /**
     * 解析视频播放地址（videoLinkMode 分叉：true 走 API 实时取链，false 用占位 m3u8 串）。
     * openVideo 与 fetchExternalVideoUrl 共用，取链逻辑仅一份。
     *
     * 直链模式初始宽高统一置 0，由底层解码器解析真实物理尺寸与旋转角度后精准自适应。
     * 取链失败返回 null；页面离开导致的协程取消原样上抛，避免被误判为业务失败。
     */
    /**
     * @param forceApi true 时绕开 videoLinkMode 设置强制走解析 API 取 CDN 直链
     *                 （外部播放专用：m3u8 占位串走 115 主域敏感端点易触发风控）
     */
    private suspend fun resolveVideoUrl(
        fileBean: FileBean,
        index: Int,
        forceApi: Boolean = false
    ): VideoInfoBean? =
        withContext(Dispatchers.IO) {
            try {
                if (forceApi || settingUiState().videoLinkMode) {
                    fileRepository.video(fileBean.pickCode).copy(index = index)
                } else {
                    VideoInfoBean(
                        width = 0,
                        height = 0,
                        index = index,
                        fileName = fileBean.name,
                        pickCode = fileBean.pickCode,
                        videoUrl = "http://115.com/api/video/m3u8/${fileBean.pickCode}.m3u8"
                    )
                }
            } catch (e: CancellationException) {
                // 页面离开导致的协程取消不是业务失败：原样抛出，交给协程层收尾，
                // 否则会被下面的 Exception 分支吞成 null，误弹「获取视频播放信息失败」
                throw e
            } catch (e: Exception) {
                XLog.w("FileOpener.resolveVideoUrl failed: pickCode=${fileBean.pickCode}, error=${e.message}")
                e.printStackTrace()
                null
            }
        }

    /**
     * 外部播放取链前置：强制走解析 API 现取 CDN 直链（绕开 videoLinkMode 与 m3u8 占位串     * 降 115 风控触发）。供 dispatchAndLaunch 的 urlProvider 延迟回调：
     * 取链紧贴调起、直链不陈旧；
     * 失败返回 null——Toast 收拢进 Launcher，不在此重复；CancellationException 由
     * resolveVideoUrl 原样上抛（页面离开的协程取消不是业务失败）。
     *
     * 字幕匹配不再在此做：入口经 extractSubtitles + findMatchingSubtitle 前置匹配
     * （纯内存过滤、代价近零），作为 dispatchAndLaunch 的 subtitle 参数传入。
     */
    suspend fun fetchExternalVideoUrl(fileBean: FileBean): String? {
        val video = resolveVideoUrl(fileBean, index = 0, forceApi = true) ?: return null
        return video.downloadUrl.ifEmpty { video.originFileUrl.ifEmpty { video.videoUrl } }.ifBlank { null }
    }

    /**
     * 从已加载的同级列表随机挑一个可播放视频并启动播放器。
     *
     * - 池 = 传入列表（不补拉分页），纯随机不避重复；
     * - 连播队列保持传入顺序（交给 [openVideo] 的 filter，shuffle=false 时不洗牌）；
     * - [isLoading] 只作为事实入参：是否加载中由调用方判定（Query 源不置 isLoadingFolder     *   故调用方需传 `isLoadingFolder || isRefreshing`），文案所有权留在本类。
     * - [shuffle] 由 UI 层显式传入设置值；本类不读 settingUiState，避免 remember 缓存旧实例。
     *
     * @return 是否成功启动播放器
     */
    suspend fun openRandomVideo(
        pool: List<FileBean>,
        isLoading: Boolean = false,
        shuffle: Boolean = false
    ): Boolean {
        val candidates = pool.filter { it.isPlayableVideo }
        XLog.d("FileOpener.openRandomVideo: poolSize=${pool.size}, candidateSize=${candidates.size}, isLoading=$isLoading")

        val picked = candidates.randomOrNull()
        if (picked == null) {
            // 空池才是真正无候选；加载中则提示稍候，避免骨架屏期误报「没有可播放的视频」
            if (isLoading) {
                XLog.w("FileOpener.openRandomVideo: candidate pool empty while loading, poolSize=${pool.size}")
                toastProvider.showToast("列表加载中，请稍候")
            } else {
                XLog.w("FileOpener.openRandomVideo: no playable video in current list, poolSize=${pool.size}")
                toastProvider.showToast("当前列表没有可播放的视频")
            }
            return false
        }

        XLog.d("FileOpener.openRandomVideo: picked pickCode=${picked.pickCode}, name=${picked.name}")
        // 洗牌只替换 queueSource；siblingFiles 仍传 pool，保证字幕候选顺序不被打乱
        val queue = if (shuffle) shuffledPlayQueue(pool, picked) else pool
        // 只有播放器确实启动后才弹成功提示，失败提示由 openVideo 自己负责
        val launched = openVideo(picked, pool, queueSource = queue)
        if (launched) {
            toastProvider.showToast(
                if (shuffle) "随机播放（队列已打乱）：${picked.name}" else "随机播放：${picked.name}"
            )
        }
        return launched
    }

    /**
     * 打开图片并导航至图片全屏浏览器
     */
    fun openPhoto(
        fileBean: FileBean,
        photoList: List<FileBean> = emptyList(),
        isForceOpen: Boolean = false
    ): Boolean {
        audioPlayerController.pauseAudio()
        val validPhotoList = photoList.filter {
            it.photoThumb.isNotEmpty() || it.fileIco == R.drawable.png ||
                    //只把用户明确要求强制打开的那一个文件精准加进图片列表
                    // 而不要把同目录下的所有 .zip、.mp4 等杂七杂八的文件都强行加进图片画廊里。
                    (isForceOpen && (it.pickCode == fileBean.pickCode || it.fileId == fileBean.fileId))
        }.ifEmpty { listOf(fileBean) }

        val targetIndex =
            validPhotoList.indexOfFirst { it.pickCode == fileBean.pickCode || it.fileId == fileBean.fileId }
        val finalIndex = if (targetIndex >= 0) targetIndex else 0
        val targetCid = fileBean.categoryId.ifEmpty { fileBean.parentId }

        mediaViewerStateHolder.setPhotoList(
            list = validPhotoList,
            index = finalIndex,
            cid = targetCid
        )
        onNavigate(Route.Photo)
        return true
    }

    /**
     * 播放音频并关联字幕，支持可选跳转至 [Route.MusicDetail]
     */
    fun openAudio(
        fileBean: FileBean,
        siblingFiles: List<FileBean> = emptyList(),
        navigateToDetail: Boolean = false
    ): Boolean {
        val localSubtitles = extractSubtitles(siblingFiles)
        audioPlayerController.playAudio(fileBean, localSubtitles)
        if (navigateToDetail) {
            onNavigate(Route.MusicDetail)
        }
        return true
    }

    /**
     * 校验大小、拉取/读取缓存字节流并导航至文本阅读器
     */
    suspend fun openText(fileBean: FileBean, isForceOpen: Boolean = false): Boolean {
        val settings = settingUiState()
        val txtSize = settings.txtSize.toIntOrNull() ?: TextFileHelper.DEFAULT_TXT_SIZE_KB
        when (val validation =
            TextFileHelper.validate(fileBean, txtSize, checkType = !isForceOpen)) {
            is TextValidationResult.ExceedsSizeLimit -> {
                toastProvider.showToast("仅支持打开${validation.limitKb}kb以下的文件")
                return false
            }

            is TextValidationResult.NotTextFile -> {
                toastProvider.showToast("非文本类型文件")
                return false
            }

            is TextValidationResult.Valid -> {
                // 校验通过，继续执行
            }
        }

        val fetchResult =
            TextFileHelper.fetchBytes(fileRepository, fileBean, mediaViewerStateHolder)
        val bytes = fetchResult.getOrNull()

        if (bytes != null) {
            withContext(Dispatchers.Main) {
                mediaViewerStateHolder.setTextContent(bytes)
                onNavigate(Route.TxtReader(title = fileBean.name))
            }
            return true
        } else {
            toastProvider.showToast("文件加载失败！")
            return false
        }
    }

    /**
     * 校验大小、拉取/读取缓存字节流并导航至网页预览器
     */
    suspend fun openWeb(fileBean: FileBean): Boolean {
        val settings = settingUiState()
        val txtSize = settings.txtSize.toIntOrNull() ?: 200
        if (fileBean.size.toLong() >= txtSize * 1024) {
            toastProvider.showToast("仅支持打开${txtSize}kb以下的文件")
            return false
        }

        val bytes = withContext(Dispatchers.IO) {
            var cached = mediaViewerStateHolder.getCachedBytes(fileBean)
            if (cached == null) {
                runCatching {
                    val inputStream =
                        fileRepository.getDownloadInputStream(fileBean.pickCode, fileBean.fileId)
                    if (inputStream != null) {
                        cached = inputStream.readBytes()
                        mediaViewerStateHolder.putCachedBytes(fileBean, cached)
                    }
                }
            }
            cached
        }

        if (bytes != null) {
            withContext(Dispatchers.Main) {
                mediaViewerStateHolder.setWebContent(bytes)
                onNavigate(Route.HtmlWebViewScreen(title = fileBean.name))
            }
            return true
        } else {
            toastProvider.showToast("文件加载失败！")
            return false
        }
    }

    /**
     * 提交/打开种子任务弹窗
     */
    fun openTorrent(fileBean: FileBean): Boolean {
        return fileDialogController?.let {
            it.openTorrent(fileBean)
            true
        } ?: false
    }

    /**
     * 打开压缩包预览弹窗
     */
    fun openZip(fileBean: FileBean): Boolean {
        return fileDialogController?.let {
            it.openZip(fileBean)
            true
        } ?: false
    }
}
