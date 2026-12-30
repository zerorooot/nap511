package github.zerorooot.nap511.ui.model

import github.zerorooot.nap511.util.ByteCacheHolder
import androidx.collection.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.platform.ExternalUrlResult

/**
 * 音频播放控制器抽象接口
 * 解耦文件打开业务逻辑与具体的 AudioViewModel 实现
 *
 * 三个成员均**不给默认实现**：由编译器强制每个宿主显式表态，
 * 避免「哪些成员有默认哪些没有」的认知负担。
 */
interface AudioPlayerController {
    /** 播放指定音频文件并关联伴随字幕 */
    fun playAudio(fileBean: FileBean, localSubtitles: List<SubtitleItem>)

    /** 暂停音频播放 */
    fun pauseAudio()

    /**
     * 内置音频是否处于「取链 / 缓冲在途」态（从 playAudio 起，到 onPrepared 或失败分支止）。
     *
     * 为真时**不要**把文件改道给第三方播放器：内置 track 的 onPrepared 是无条件 start()，
     * 会抢在外部播放器之后把内置音频拉起来造成**持续**双声道（并重建前台通知），
     * pause / 让位钩子拦不住——详见 FileScreen.onExternalPlay 的同款守卫注释。
     */
    val isInternalAudioPreparing: Boolean

    /**
     * 外部播放器调起前让位内置音频（暂停 + 停前台通知）；幂等，未在播时零副作用。
     *
     * **只 pause，不取消在途 prepare**：GSY 的 prepare 是 Handler 投递（非挂起），
     * 协程取消撤不回已投递的 prepare，onPrepared 仍会 start()。故本钩子只能收敛
     * 「已在播」的情形，收敛不了「在途」的情形——后者由 [isInternalAudioPreparing] 守卫兜住。
     */
    fun yieldForExternalPlay()

    /** 取外部播放用音频直链；失败（含空白直链）返回 Failure(0, "")——Toast 由
     *  ExternalPlayerLauncher 收拢，message 恒空（音频口径：失败 Toast 与现状逐字一致，
     *  诊断留 XLog） */
    suspend fun fetchExternalAudioUrl(fileBean: FileBean): ExternalUrlResult
}

/**
 * 业务对话框调度抽象接口
 * 解耦非查看器类型文件（压缩包、种子）的弹窗触发逻辑
 */
interface FileDialogController {
    /** 打开/提交种子解析任务对话框 */
    fun openTorrent(fileBean: FileBean)

    /** 打开压缩包内容预览/解压对话框 */
    fun openZip(fileBean: FileBean)
}

/**
 * 查看器独立状态仓
 * 集中管理文本阅读、网页展示、图片全屏预览的瞬时数据源以及小文本文件的内存字节缓存 * 实现 Compose 单向数据流，使文件打开操作彻底脱离对 FileViewModel 的直接依赖。
 */
class MediaViewerStateHolder : ByteCacheHolder {
    /** 文本阅读器当前展示的字节数据 */
    var textBodyByteArray by mutableStateOf<ByteArray?>(null)

    /** 网页查看器当前展示的字节数据 */
    var webBodyByteArray by mutableStateOf<ByteArray?>(null)

    /** 全屏图片浏览器的图片序列列表 */
    var photoFileBeanList by mutableStateOf<List<FileBean>>(emptyList())

    /** 全屏图片浏览器当前聚焦的图片索引 */
    var photoIndexOf by mutableIntStateOf(0)

    /** 当前图片序列所属的目录 ID */
    var photoCid by mutableStateOf("0")

    /**
     * 小文件（文本/HTML）下载结果的内存字节缓存，避免重复网络 I/O。
     * 按字节计费的 LruCache（8MB 预算）——原无上限 hashMap 为只增不减的内存曲线
     */
    private val textFileCache = object : LruCache<FileBean, ByteArray>(TEXT_FILE_CACHE_MAX_BYTES) {
        override fun sizeOf(key: FileBean, value: ByteArray): Int = value.size
    }

    /** 设置文本阅读数据 */
    fun setTextContent(bytes: ByteArray) {
        textBodyByteArray = bytes
    }

    /** 设置网页预览数据 */
    fun setWebContent(bytes: ByteArray) {
        webBodyByteArray = bytes
    }

    /** 设置图片浏览器数据集与索引 */
    fun setPhotoList(list: List<FileBean>, index: Int, cid: String = "0") {
        photoFileBeanList = list
        photoIndexOf = if (index in list.indices) index else 0
        photoCid = cid
    }

    /** 从内存缓存获取小文件字节 */
    @Synchronized
    override fun getCachedBytes(file: FileBean): ByteArray? {
        return textFileCache[file]
    }

    /** 将小文件字节放入内存缓存 */
    @Synchronized
    override fun putCachedBytes(file: FileBean, bytes: ByteArray) {
        textFileCache.put(file, bytes)
    }

    /** 清空所有瞬态预览数据 */
    fun clear() {
        textBodyByteArray = null
        webBodyByteArray = null
        photoFileBeanList = emptyList()
        photoIndexOf = 0
        photoCid = "0"
    }
}

/** 小文件字节缓存预算：与全局文本缓存（TextFileHelper）同档 8MB */
private const val TEXT_FILE_CACHE_MAX_BYTES = 8 * 1024 * 1024
