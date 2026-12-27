package github.zerorooot.nap511.ui.activity.helper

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

    override fun release() {
        timelineCache = null
        synchronized(heldLock) {
            heldSegment?.file?.delete()
            heldSegment = null
        }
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
//            XLog.d(
//                "HlsFrameSource: playlist code=${resp.code} " +
//                        "type=${resp.body.contentType()} host=${Uri.parse(url).host}"
//            )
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
                        segments.add(HlsSegment(accumulatedMs, durationMs, resolved.toString()))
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

    /** 分片时间轴 → 下载覆盖目标时刻的分片 → MMS 本地按片内偏移抽帧 */
    private fun extractFromSegment(segments: List<HlsSegment>, positionMs: Long): Bitmap? {
        val segment = segments.firstOrNull {
            positionMs in it.startMs until it.startMs + it.durationMs
        } ?: segments.last()

        // 分片复用：拖动中连续目标点多落在同一分片，命中即免下载仅付解码成本
        val held = synchronized(heldLock) { heldSegment }
        val segmentFile = if (held != null && held.segment.url == segment.url) {
            held.file
        } else {
            // 独立临时文件：被取消的旧任务其同步下载不立即终止，
            // 共享文件名会被旧任务的 delete 竞态删除（does not exist）
            val fresh = File.createTempFile(SEGMENT_FILE_PREFIX, ".ts", cacheDir)
            if (!runCatching { downloadSegment(segment.url, fresh) }.getOrDefault(false)) {
                fresh.delete()
                return null
            }
            // 双重检查接管持有：并发双下载时后到者复用先到者的文件并丢弃自己的，
            // 被替换的旧分片延时释放（给在途 MMS 打开留安全窗口）
            val replaced = synchronized(heldLock) {
                val existing = heldSegment
                if (existing != null && existing.segment.url == segment.url) {
                    fresh.delete()
                    existing
                } else {
                    heldSegment = HeldSegment(fresh, segment)
                    existing?.also { deleteLater(it.file) }
                    heldSegment!!
                }
            }
            replaced.file
        }

        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(segmentFile.absolutePath)
                // 片内偏移 = 目标时刻 - 分片起始时刻
                val offsetUs = (positionMs - segment.startMs) * 1000
                // TS 分片以关键帧开头；CLOSEST_SYNC 未命中时逐级降级
                retriever.getFrameAtTime(offsetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(
                        offsetUs,
                        MediaMetadataRetriever.OPTION_PREVIOUS_SYNC
                    )
                    ?: retriever.getFrameAtTime()
            } finally {
                runCatching { retriever.release() }
                // 注意：不在此删除 segmentFile——它是当前持有分片，供后续目标点复用
            }
        }.onFailure {
            XLog.w("HlsFrameSource: HLS 本地抽帧失败 ${it.message}")
        }.getOrNull()
    }

    /** 下载分片至临时文件（携带播放同源请求头） */
    private fun downloadSegment(url: String, target: File): Boolean {
        httpClient.newCall(newRequest(url)).execute().use { resp ->
            if (!resp.isSuccessful) {
                XLog.w(
                    "HlsFrameSource: 分片响应 code=${resp.code} " +
                            "host=${Uri.parse(url).host}"
                )
                return false
            }
            resp.body.byteStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return true
        }
    }

    /** 延时删除被替换的旧分片文件：在途 MMS 按路径打开需安全窗口（POSIX unlink 对已打开 fd 安全） */
    private fun deleteLater(file: File) {
        deleteHandler.postDelayed({ file.delete() }, SEGMENT_DELETE_DELAY_MS)
    }

    // ================================================================
    // 内部数据结构与常量
    // ================================================================

    private class HlsSegment(val startMs: Long, val durationMs: Long, val url: String)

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
    }
}