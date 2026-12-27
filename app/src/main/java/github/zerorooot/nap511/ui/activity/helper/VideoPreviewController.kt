package github.zerorooot.nap511.ui.activity.helper

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import androidx.core.view.isVisible
import github.zerorooot.nap511.R
import github.zerorooot.nap511.ui.player.MyGSYVideoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Seek 进度预览悬浮控制器（单一职责：拖动进度条时展示目标位置的画面缩略图）
 *
 * 与 [SubtitlePanelController] 同模式的 Activity 侧 helper：宿主（VideoActivity）仅负责
 * 构造装配与 [release]，播放器视图（MyGSYVideoPlayer）仅转发 3 个 seekbar 回调。
 *
 * ## 职责分层：本类只管「调度」，帧来源走 [FrameSource] 接缝
 * - 本类：拖动防抖、合并 worker、速度自适应预取、2 秒粒度内存缓存、悬浮层定位与生命周期；
 * - [FrameSource]：帧从哪来——当前默认双管线 [HlsFrameSource]（HLS）/ [DirectFrameSource]
 *   （普通直连），按 URL 类型由 [FrameSource.supports] 自动选用。
 *   功能要长时（VTT 缩略图条、磁盘缓存、其他播放器）只需实现 [FrameSource] 并经主构造器
 *   注入 [frameSources]，本类零改动，详见其 KDoc。
 *
 * 播放地址经 [MyGSYVideoPlayer.getPlayingUrl] 动态读取，切集后自动跟随。
 *
 * 性能策略（低延迟套件）：
 * - 拖动防抖：[DEBOUNCE_MS] 内的连续回调只取最后一次目标位置抽帧；
 * - 按下预热：onStartTracking 即预热各 [FrameSource]（预拉 Playlist 等），首帧免网络往返；
 * - 滚动预取：沿拖动方向预取前方桶（距离随滑块速度自适应），滑块滑到时缓存直出即时显示；
 * - 内存缓存：按「URL + 2 秒粒度」键控 [LruCache]，同区间往复拖动即时命中；
 * - 合并调度：worker 只消费最新目标，抽帧期间新目标自动覆盖旧目标，杜绝取消抖动；
 * - 静默降级：抽帧失败仅不显示预览，绝不影响播放。
 */
class VideoPreviewController(
    private val player: MyGSYVideoPlayer,
    /** 抽帧数据源（按优先级排列，取第一个 [FrameSource.supports] 匹配者） */
    private val frameSources: List<FrameSource>,
    /** 是否启用预览（宿主经视频属性快照注入；关闭时拖动不展示悬浮层、不产生任何抽帧流量） */
    val enabled: Boolean = true
) {

    /** 便捷构造器：默认双管线（HLS + 直连），请求头由宿主注入（与播放请求同源） */
    constructor(
        player: MyGSYVideoPlayer,
        headerProvider: () -> Map<String, String>,
        enabled: Boolean = true
    ) : this(
        player,
        listOf(
            HlsFrameSource(player.context.cacheDir, headerProvider),
            DirectFrameSource(headerProvider)
        ),
        enabled
    )

    private val overlay: FrameLayout? = player.findViewById(R.id.preview_layout)
    private val previewImage: ImageView? = player.findViewById(R.id.preview_image)

    /** 秒级粒度缩略图内存缓存（12 张 ≈ 12 秒窗口，往返拖动零抽帧） */
    private val frameCache = LruCache<String, Bitmap>(CACHE_SIZE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tracking = false
    private var workerJob: Job? = null
    private var prefetchJob: Job? = null
    private var warmJob: Job? = null
    private var pendingRequest: Runnable? = null
    private val seekRect = Rect()

    /** 待处理最新目标位置：worker 合并消费，抽帧期间新目标自动覆盖旧目标 */
    private var latestTargetMs = -1L

    /** 待预取目标队列：预取 worker 按序消费，天然去抖且支持多桶领先 */
    private val prefetchQueue = ConcurrentLinkedQueue<Long>()

    /** 滑块速度估计（视频毫秒/真实毫秒，指数平滑）与上一 tick 时刻：驱动自适应预取距离 */
    private var lastTickAtMs = 0L
    private var thumbVelocity = 0f

    /** 上一次目标位置与拖动方向（+1 正向 / -1 反向），驱动相邻桶滚动预取 */
    private var lastTargetMs = -1L
    private var dragDirection = 0

    // ================================================================
    // 由 MyGSYVideoPlayer 转发的 seekbar 回调
    // ================================================================

    /** 开始拖动：具备抽帧条件（URL 与时长就绪）才展示悬浮层 */
    fun onStartTracking() {
        if (!enabled) return
        if (overlay == null || previewImage == null) return
        if (player.playingUrl.isEmpty() || player.duration <= 0) return
        tracking = true
        lastTargetMs = -1
        dragDirection = 0
        lastTickAtMs = 0
        thumbVelocity = 0f
        prefetchQueue.clear()
        overlay.isVisible = true
        // 按下即预热数据源（如 HLS 预拉 Playlist 时间轴）：首个防抖 tick 免网络往返
        warmJob?.cancel()
        warmJob = scope.launch(Dispatchers.IO) {
            val url = player.playingUrl
            frameSources.firstOrNull { it.supports(url) }?.warm(url)
        }
    }

    /** 拖动中：悬浮层跟随滑块定位，并防抖请求目标位置帧 */
    fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        if (!tracking || !fromUser || overlay == null) return
        val ratio = progress.toFloat() / seekBar.max.coerceAtLeast(1)
        positionOverlay(seekBar, ratio.toDouble())
        val targetMs = (ratio * player.duration).toLong()
        pendingRequest?.let(mainHandler::removeCallbacks)
        val request = Runnable { requestFrame(targetMs) }
        pendingRequest = request
        mainHandler.postDelayed(request, DEBOUNCE_MS)
    }

    /** 结束拖动：收起悬浮层并取消在途请求（提交 seek 由播放器基类完成） */
    fun onStopTracking() {
        tracking = false
        pendingRequest?.let(mainHandler::removeCallbacks)
        workerJob?.cancel()
        prefetchJob?.cancel()
        latestTargetMs = -1L
        prefetchQueue.clear()
        overlay?.isVisible = false
    }

    /** Activity onDestroy 调用：取消协程作用域、清空缓存并释放各数据源 */
    fun release() {
        onStopTracking()
        frameCache.evictAll()
        frameSources.forEach { it.release() }
        scope.cancel()
    }

    // ================================================================
    // 内部实现：调度与缓存
    // ================================================================

    /** 缓存命中即时显示并预取相邻桶；未命中则交给合并 worker 后台抽帧 */
    private fun requestFrame(positionMs: Long) {
        val url = player.playingUrl
        if (url.isEmpty()) return
        // 拖动方向与速度估计：速度（视频毫秒/真实毫秒）决定预取领先距离，
        // 快拖时预取落到滑块前方而非身后，消除「预取追不上滑块」的空窗
        val now = SystemClock.uptimeMillis()
        if (lastTargetMs >= 0 && positionMs != lastTargetMs) {
            dragDirection = if (positionMs > lastTargetMs) 1 else -1
            if (lastTickAtMs > 0) {
                val dtMs = now - lastTickAtMs
                if (dtMs > 0) {
                    val instant = (positionMs - lastTargetMs).toFloat() / dtMs
                    thumbVelocity =
                        if (thumbVelocity == 0f) instant else 0.7f * thumbVelocity + 0.3f * instant
                }
            }
        }
        lastTickAtMs = now
        lastTargetMs = positionMs
        val key = "$url@${positionMs / FRAME_GRANULARITY_MS}"
        frameCache.get(key)?.let {
            showFrame(it)
            prefetchAdjacent(url, positionMs)
            return
        }
        // 合并调度：只登记最新目标并唤醒 worker，抽帧期间新目标覆盖旧目标。
        // 彻底杜绝「每 tick 取消重开」抖动——旧方案下单帧永远跑不完被反复取消，
        // 上屏帧恒落后一个完整管线周期，预取也因从未成功而形同虚设
        latestTargetMs = positionMs
        if (workerJob?.isActive != true) {
            workerJob = scope.launch(Dispatchers.IO) {
                // 拖动结束即停：onStopTracking/release 取消协程，挂起点抛 CancellationException 兼底
                while (tracking) {
                    val target = latestTargetMs
                    if (target < 0L) break
                    latestTargetMs = -1L
                    val bitmap = extractFrame(url, target) ?: continue
                    frameCache.put("$url@${target / FRAME_GRANULARITY_MS}", bitmap)
                    // 抽帧期间拖动可能已结束：仅在仍追踪时上屏，杜绝过期帧闪现
                    withContext(Dispatchers.Main) { if (tracking) showFrame(bitmap) }
                }
            }
        }
        // 预取与 worker 并行：沿拖动方向领先滑块
        prefetchAdjacent(url, positionMs)
    }

    /** 沿拖动方向投机预取前方 [PREFETCH_BUCKETS] 个桶（距离随滑块速度自适应）：
     * 预取命中后滑块到达即零延迟显示；队列化投递天然去抖，不重启协程 */
    private fun prefetchAdjacent(url: String, positionMs: Long) {
        if (!tracking || dragDirection == 0) return
        // 自适应领先距离 ≈ 速度 × 预估管线延迟，夹在 [1 桶, 上限] 区间
        val leadMs = (thumbVelocity * PREFETCH_LATENCY_MS)
            .toLong().coerceIn(FRAME_GRANULARITY_MS, MAX_PREFETCH_LEAD_MS)
        for (bucket in 0 until PREFETCH_BUCKETS) {
            val targetMs = positionMs + dragDirection * (leadMs + bucket * FRAME_GRANULARITY_MS)
            if (targetMs < 0 || targetMs >= player.duration) continue
            if (frameCache.get("$url@${targetMs / FRAME_GRANULARITY_MS}") != null) continue
            if (prefetchQueue.size >= PREFETCH_QUEUE_MAX) break
            prefetchQueue.offer(targetMs)
        }
        if (prefetchQueue.isEmpty()) return
        if (prefetchJob?.isActive != true) {
            prefetchJob = scope.launch(Dispatchers.IO) {
                while (tracking) {
                    val target = prefetchQueue.poll() ?: break
                    val key = "$url@${target / FRAME_GRANULARITY_MS}"
                    if (frameCache.get(key) == null) {
                        extractFrame(url, target)?.let { frameCache.put(key, it) }
                    }
                }
            }
        }
    }

    /** 经 [FrameSource] 接缝抽帧：按 URL 类型取第一个匹配数据源，无匹配或失败返回 null */
    private suspend fun extractFrame(url: String, positionMs: Long): Bitmap? =
        frameSources.firstOrNull { it.supports(url) }?.frameAt(url, positionMs)

    // ================================================================
    // 悬浮层 UI
    // ================================================================

    private fun showFrame(bitmap: Bitmap) {
        previewImage?.setImageBitmap(bitmap)
    }

    /**
     * 悬浮层水平跟随滑块：把 seekbar 轨道矩形映射进播放器坐标系，
     * 仅平移已布局好的悬浮层（translationX），拖动全程零 measure/layout。
     */
    private fun positionOverlay(seekBar: SeekBar, ratio: Double) {
        val parent = overlay?.parent as? ViewGroup ?: return
        val overlayWidth = overlay.width
        seekBar.getDrawingRect(seekRect)
        parent.offsetDescendantRectToMyCoords(seekBar, seekRect)
        val trackWidth =
            (seekRect.width() - seekBar.paddingLeft - seekBar.paddingRight).coerceAtLeast(0)
        val thumbX = seekRect.left + seekBar.paddingLeft + (trackWidth * ratio).toInt()
        val travel = (parent.width - overlayWidth).coerceAtLeast(0)
        // 悬浮层默认水平居中（静止位 = travel/2），translationX 相对静止位偏移
        val left = (thumbX - overlayWidth / 2).coerceIn(0, travel)
        overlay.translationX = (left - travel / 2).toFloat()
    }

    companion object {
        /** 拖动防抖窗口：连续拖动时每 60ms 最多发起一次抽帧请求 */
        private const val DEBOUNCE_MS = 60L

        /** 预取距离估计用的管线延迟假设（毫秒）：领先距离 = 滑块速度 × 该值 */
        private const val PREFETCH_LATENCY_MS = 800L

        /** 自适应预取领先距离上限：8 秒 */
        private const val MAX_PREFETCH_LEAD_MS = 8000L

        /** 每次 tick 预取的桶数：覆盖转向后的连续落点 */
        private const val PREFETCH_BUCKETS = 2

        /** 预取队列容量上限：限制后台流量，防长时间拖动无限堆积 */
        private const val PREFETCH_QUEUE_MAX = 4

        /** 缓存粒度：同一 2 秒区间内复用同一帧，提高往返拖动命中率 */
        private const val FRAME_GRANULARITY_MS = 2000L

        private const val CACHE_SIZE = 12
    }
}