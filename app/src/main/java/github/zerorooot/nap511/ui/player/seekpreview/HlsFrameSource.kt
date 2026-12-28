package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.elvishew.xlog.XLog
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import androidx.core.net.toUri
import androidx.core.graphics.scale

/**
 * HLS（.m3u8）抽帧管线：OkHttp 拉取 Playlist → 定位目标分片 → 下载 → MMS 本地抽帧。
 *
 * [FrameSource] 实现 B：适用于 HLS URL（115 默认 m3u8 模式）。
 * 为何不能 MMS 直连：115 的 m3u8 端点是动态 Playlist（无 Content-Length），
 * 且 MMS 内部 HTTP 栈对子请求不可靠透传自定义头（Cookie/UA），直连 setDataSource
 * 必现 0x80000000。改走 OkHttp（播放同源请求头）拉取 Playlist 并下载分片，
 * 彻底绕开 MMS 网络层限制；master Playlist 自动下钻最低带宽变体。
 *
 * 内建低延迟设施（均为 HLS 管线自身关注点，故内聚于本类）：
 * - 时间轴 TTL 缓存：拖动期间只拉一次 Playlist，避免重复请求触发 115 风控；
 * - 最低带宽变体优先：预览仅需小图，低码率分片下载与解码更快；
 * - 分片持有复用：连续目标点落在同一分片时免下载，仅付解码成本；
 * - 分片磁盘缓存：跨拖动会话复用已下载分片（token 无关键），二次拖同一集零网络；
 * - 预览帧降采样：抽出的位图立即缩到预览宽度，LruCache 内存降约 90%；
 * - 双重检查持有 + 延时删除：并发双下载安全，临时文件无竞态。
 *
 * 扩展接缝说明与契约见 [FrameSource] KDoc。
 */
class HlsFrameSource(
    private val cacheDir: File,
    /** 抽帧请求头（与播放请求同源：Cookie + User-Agent，115 防盗链必需） */
    private val headerProvider: () -> Map<String, String>
) : FrameSource {

    /** Playlist/分片下载专用客户端（携带播放同源请求头） */
    private val httpClient by lazy {
        OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    /** 时间轴缓存条目（切集后 Playlist 地址变化自动失效） */
    private var timelineCache: TimelineCacheEntry? = null

    /** 分片磁盘缓存目录：与 held 临时文件（cacheDir 根下）分开，故 release 需两条删除路径 */
    private val segmentCacheDir by lazy {
        File(cacheDir, SEGMENT_CACHE_DIR_NAME).apply { if (!exists()) mkdirs() }
    }

    /** 当前持有的已下载分片：连续目标点多落在同一分片，复用时免下载仅付解码成本 */
    private var heldSegment: HeldSegment? = null
    private val heldLock = Any()

    /** 被替换旧分片文件的延时删除调度 */
    private val deleteHandler = Handler(Looper.getMainLooper())

    override fun supports(url: String): Boolean = FrameSource.isHlsUrl(url)

    override suspend fun frameAt(url: String, positionMs: Long): Bitmap? {
        val timeline = resolveTimeline(url) ?: return null
        return extractFromSegment(timeline, positionMs)
    }

    /** 预热：预拉 Playlist 时间轴，首个抽帧 tick 免两次 Playlist 网络往返（调用方保证在 IO 线程） */
    override fun warm(url: String) {
        resolveTimeline(url)
    }

    /**
     * 释放：清空时间轴、held 分片与整个磁盘缓存目录。
     *
     * 先由调用方 stopTracking 取消 worker，但已在 [getFrameAtTime] 阻塞的调用不受协程取消影响，
     * 删正被打开的文件只会让该次抽帧静默失败，无崩溃。
     * 两条删除路径各有其址（held 临时文件在 cacheDir 根、缓存在子目录），并非重复。
     */
    override fun release() {
        timelineCache = null
        synchronized(heldLock) {
            heldSegment?.file?.delete()
            heldSegment = null
        }
        segmentCacheDir.deleteRecursively()
    }

    // ================================================================
    // Playlist 时间轴：TTL 缓存 + master 下钻
    // ================================================================

    /**
     * 解析 media Playlist 时间轴（master 自动下钻，最多 [MAX_PLAYLIST_DEPTH] 层），
     * 带 TTL 缓存：拖动期间每个防抖 tick 只拉一次 Playlist，避免重复请求触发 115 风控。
     */
    private fun resolveTimeline(playlistUrl: String): List<HlsSegment>? {
        var currentUrl = playlistUrl
        repeat(MAX_PLAYLIST_DEPTH) {
            val cached = timelineCache
            if (cached != null && cached.playlistUrl == currentUrl &&
                SystemClock.uptimeMillis() - cached.fetchedAtMs < TIMELINE_TTL_MS
            ) {
                return cached.segments
            }
            val body = fetchText(currentUrl) ?: return null
            if (!body.contains("#EXT-X-STREAM-INF")) {
                if (body.contains("#EXT-X-KEY")) {
                    XLog.w("HlsFrameSource: 分片疑似 AES 加密（EXT-X-KEY），抽帧可能失败")
                }
                val segments = parseSegments(body, currentUrl)
                if (segments.isEmpty()) {
                    XLog.w("HlsFrameSource: 未解析到任何分片")
                    return null
                }
                timelineCache = TimelineCacheEntry(currentUrl, SystemClock.uptimeMillis(), segments)
                return segments
            }
            // master Playlist：选带宽最低的变体——预览仅需小图，
            // 低码率分片体积更小，下载与解码更快（相对路径按 Playlist 基址解析）
            val best = parseVariants(body, currentUrl)
                .minByOrNull { it.first.takeIf { b -> b >= 0 } ?: Long.MAX_VALUE }
                ?: return null
            currentUrl = best.second
        }
        XLog.w("HlsFrameSource: Playlist 下钻超过 $MAX_PLAYLIST_DEPTH 层，放弃抽帧")
        return null
    }

    /** 构造携带播放同源请求头（Cookie/UA）的请求：115 防盗链对无头请求直接 403 */
    private fun newRequest(url: String): Request =
        Request.Builder().url(url).apply {
            headerProvider().forEach { (key, value) -> header(key, value) }
        }.build()

    private fun fetchText(url: String): String? = runCatching {
        httpClient.newCall(newRequest(url)).execute().use { resp ->
            if (resp.isSuccessful) resp.body.string() else null
        }
    }.onFailure {
        XLog.w("HlsFrameSource: playlist 拉取失败 ${it.message}")
    }.getOrNull()

    /** 解析 media Playlist 的 #EXTINF 时间轴为「起始毫秒 + 时长 + 绝对分片地址」列表 */
    private fun parseSegments(playlistText: String, playlistUrl: String): List<HlsSegment> {
        val segments = ArrayList<HlsSegment>()
        var accumulatedMs = 0L
        var pendingDurationSec = -1.0
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF:") ->
                    pendingDurationSec =
                        line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: -1.0
                line.isNotEmpty() && !line.startsWith("#") && pendingDurationSec >= 0 -> {
                    val durationMs = (pendingDurationSec * 1000).toLong()
                    // 相对分片地址必须按 Playlist 基址解析为绝对地址
                    val resolved = playlistUrl.toHttpUrlOrNull()?.resolve(line)
                    if (resolved != null) {
                        // 下标即天然分片序号（add 前的 size）
                        val cacheKey = segmentCacheKey(playlistUrl, segments.size)
                        segments.add(
                            HlsSegment(accumulatedMs, durationMs, resolved.toString(), cacheKey)
                        )
                        accumulatedMs += durationMs
                    }
                    pendingDurationSec = -1.0
                }
            }
        }
        return segments
    }

    /** 解析 master Playlist 变体清单：(BANDWIDTH, 绝对子 Playlist 地址)，带宽未知记 -1 */
    private fun parseVariants(
        playlistText: String,
        playlistUrl: String
    ): List<Pair<Long, String>> {
        val variants = ArrayList<Pair<Long, String>>()
        var bandwidth = -1L
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF") ->
                    bandwidth = line.substringAfter("BANDWIDTH=", "")
                        .substringBefore(',').toLongOrNull() ?: -1L
                line.isNotEmpty() && !line.startsWith("#") && bandwidth != Long.MIN_VALUE -> {
                    playlistUrl.toHttpUrlOrNull()?.resolve(line)?.let {
                        variants.add(bandwidth to it.toString())
                    }
                    bandwidth = -1L
                }
            }
        }
        return variants
    }

    // ================================================================
    // 分片下载与本地抽帧
    // ================================================================

    /** 分片时间轴 → 取/下载覆盖目标时刻的分片 → MMS 本地按片内偏移抽帧 */
    private fun extractFromSegment(segments: List<HlsSegment>, positionMs: Long): Bitmap? {
        val segment = segments.firstOrNull {
            positionMs in it.startMs until it.startMs + it.durationMs
        } ?: segments.last()

        // 取文件顺序：held（同 cacheKey 命中，免磁盘 I/O）→ 磁盘缓存（跨会话复用）→ 下载
        val held = synchronized(heldLock) { heldSegment }
        val cachedFile = segmentCacheFile(segment)
        val segmentFile = when {
            held != null && held.segment.cacheKey == segment.cacheKey -> held.file
            cachedFile.exists() -> {
                // 缓存文件不登记 held：它归 segmentCacheDir 生命周期管，
                // 卷进 deleteLater/release 会误删跨会话共享的缓存
                XLog.d("HlsFrameSource: 分片磁盘命中 ${segment.cacheKey}")
                cachedFile
            }

            else -> downloadNewSegment(segment) ?: return null
        }

        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(segmentFile.absolutePath)
                // 片内偏移 = 目标时刻 - 分片起始时刻
                val offsetUs = (positionMs - segment.startMs) * 1000
                // TS 分片以关键帧开头；CLOSEST_SYNC 未命中时逐级降级
                val frame = retriever.getFrameAtTime(
                    offsetUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                    ?: retriever.getFrameAtTime(
                        offsetUs,
                        MediaMetadataRetriever.OPTION_PREVIOUS_SYNC
                    )
                    ?: retriever.frameAtTime
                // 降采样：预览仅 160dp 宽，320px 已足够 @2x 屏
                frame?.let { downsample(it) }
            } finally {
                runCatching { retriever.release() }
                // 注意：不在此删除 segmentFile——它是当前持有分片，供后续目标点复用
            }
        }.onFailure {
            XLog.w("HlsFrameSource: HLS 本地抽帧失败 ${it.message}")
        }.getOrNull()
    }

    /**
     * 下载新分片：先落磁盘缓存（跨会话复用），再登记为 held。
     * 返回 held 文件路径；下载失败返回 null。
     */
    private fun downloadNewSegment(segment: HlsSegment): File? {
        // 独立临时文件：被取消的旧任务其同步下载不立即终止，
        // 共享文件名会被旧任务的 delete 竞态删除（does not exist）
        val fresh = File.createTempFile(SEGMENT_FILE_PREFIX, ".ts", cacheDir)
        if (!downloadSegment(segment.url, fresh)) {
            fresh.delete()
            return null
        }
        // 落盘缓存：复制一份而非改名——held 临时文件必须留在 cacheDir 根下，
        // 与缓存子目录分址，release() 的两条删除路径才各管其址
        val cacheFile = segmentCacheFile(segment)
        runCatching { fresh.copyTo(cacheFile, overwrite = true) }.onFailure {
            XLog.w("HlsFrameSource: 分片缓存落盘失败，本次仅用临时文件")
        }
        // 双重检查接管持有：并发双下载时后到者复用先到者的文件并丢弃自己的，
        // 被替换的旧分片延时释放（给在途 MMS 打开留安全窗口）
        val replaced = synchronized(heldLock) {
            val existing = heldSegment
            if (existing != null && existing.segment.cacheKey == segment.cacheKey) {
                fresh.delete()
                existing
            } else {
                heldSegment = HeldSegment(fresh, segment)
                existing?.also { deleteLater(it.file) }
                heldSegment!!
            }
        }
        return replaced.file
    }

    /**
     * 下载分片至临时文件（携带播放同源请求头）。
     *
     * 403 双重自愈：① token 过期 → 清空时间轴强制重拉 Playlist；
     * ② 已缓存分片可能指向过期资源 → 一并清掉，下次重下。
     * 失效模式从「串图」降级为「偶尔不命中」。
     */
    private fun downloadSegment(url: String, target: File): Boolean {
        httpClient.newCall(newRequest(url)).execute().use { resp ->
            if (!resp.isSuccessful) {
                XLog.w(
                    "HlsFrameSource: 分片响应 code=${resp.code} " +
                            "host=${url.toUri().host}"
                )
                if (resp.code == 403) {
                    timelineCache = null
                    segmentCacheDir.listFiles()?.forEach { it.delete() }
                    XLog.w("HlsFrameSource: 403 已清空时间轴与分片缓存")
                }
                return false
            }
            resp.body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return true
        }
    }

    /** 分片缓存文件名：`seg_{cacheKey}.ts`（cacheKey 本身可读，可直接看出哪视频哪一段） */
    private fun segmentCacheFile(segment: HlsSegment): File =
        File(segmentCacheDir, "seg_${segment.cacheKey}.ts")

    /** 抽出的帧降采样到 [PREVIEW_WIDTH] 宽并回收原图：预览仅 160dp，1080p 原图是纯浪费 */
    private fun downsample(bitmap: Bitmap): Bitmap {
        if (bitmap.width <= PREVIEW_WIDTH) return bitmap
        val scaled =
            bitmap.scale(PREVIEW_WIDTH, bitmap.height * PREVIEW_WIDTH / bitmap.width, false)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }

    /** 延时删除被替换的旧分片文件：在途 MMS 按路径打开需安全窗口（POSIX unlink 对已打开 fd 安全） */
    private fun deleteLater(file: File) {
        deleteHandler.postDelayed({ file.delete() }, SEGMENT_DELETE_DELAY_MS)
    }

    // ================================================================
    // 内部数据结构与常量
    // ================================================================

    /**
     * 分片时间轴条目。
     *
     * [cacheKey] 是「Playlist 文件名 + 分片下标」：115 分片地址带短效 token，
     * 用整串 URL 作缓存键则 Playlist 重拉后全部失配、命中率恒为 0。
     * 这两个成分都不含 token，跨重拉稳定，且零哈希、零碰撞、文件名可读。
     */
    private class HlsSegment(
        val startMs: Long,
        val durationMs: Long,
        val url: String,
        val cacheKey: String,
    )

    /** 时间轴缓存条目：media Playlist 地址 + 解析时刻 + 分片时间轴 */
    private class TimelineCacheEntry(
        val playlistUrl: String,
        val fetchedAtMs: Long,
        val segments: List<HlsSegment>
    )

    /** 已下载并持有的分片（文件 + 时间轴条目） */
    private class HeldSegment(val file: File, val segment: HlsSegment)

    companion object {
        /** master → media Playlist 最大下钻层数 */
        private const val MAX_PLAYLIST_DEPTH = 3

        /** 分片下载临时文件前缀（每次抽帧独立文件，避免取消竞态） */
        private const val SEGMENT_FILE_PREFIX = "seek_preview_"

        /** 分片时间轴缓存有效期：115 分片地址带短效 token，超时重拉 */
        private const val TIMELINE_TTL_MS = 3 * 60 * 1000L

        /** 被替换旧分片文件的延时释放窗口 */
        private const val SEGMENT_DELETE_DELAY_MS = 5_000L

        /** 分片磁盘缓存目录名（cacheDir 子目录，与 held 临时文件分址） */
        private const val SEGMENT_CACHE_DIR_NAME = "hls_frame"

        /** 预览帧降采样目标宽度：160dp 浮层 @2x 屏刚好 */
        private const val PREVIEW_WIDTH = 320
    }
}

/**
 * 分片磁盘缓存键：`{Playlist 文件名}_{分片下标}`。
 *
 * 为何不用分片 URL 作键：115 分片地址带短效 token（在 query 或 path 皆有可能），
 * Playlist 重拉后 URL 变 → 以 URL 为键的持久缓存命中率恒为 0。
 * 这两个成分都与 token 无关，且天然按视频（pickCode 唯一）与分片（下标单调）隔离。
 *
 * 独立成纯函数以便单测覆盖；实现处只负责拼文件名。
 */
internal fun segmentCacheKey(playlistUrl: String, index: Int): String {
    // 取 path 末段作文件名成分：走 OkHttp 解析（query/fragment 天然不入 pathSegments），
    // 手剥 '?' 再截 path 会被 "https://" 的斜杠骗过，取到目录名而非文件名
    val fileName = playlistUrl.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty()
    return "${fileName}_$index"
}
