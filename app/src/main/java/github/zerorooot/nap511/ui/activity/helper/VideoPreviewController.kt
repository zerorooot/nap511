package github.zerorooot.nap511.ui.activity.helper

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Seek 进度预览悬浮控制器（单一职责：拖动进度条时展示目标位置的画面缩略图）
 *
 * 泛化：对宿主的依赖收敛为 url/duration 提供者 + 三个主线程回调接缝，
 * View 页与 Compose 页共用同一抽帧管线；浮层定位由宿主自行实现。
 *
 * ## 职责分层：本类只管「调度」，帧来源走 [FrameSource] 接缝
 * - 本类：拖动防抖、合并 worker、速度自适应预取、2 秒粒度内存缓存、追踪生命周期；
 * - [FrameSource]：帧从哪来——默认双管线 [HlsFrameSource]（HLS）/ [DirectFrameSource]
 *   （普通直连），按 URL 类型由 [FrameSource.supports] 自动选用。
 *
 * 播放地址经 [urlProvider] 动态读取，切集后自动跟随（Compose 页传 `{ currentUrl }` 委托实时读）。
 *
 * 性能策略（低延迟套件，原样保留）：
 * - 拖动防抖：[DEBOUNCE_MS] 内的连续回调只取最后一次目标位置抽帧；
 * - 按下预热：onStartTracking 即预热各 [FrameSource]（预拉 Playlist 等），首帧免网络往返；
 * - 滚动预取：沿拖动方向预取前方桶（距离随滑块速度自适应），滑块滑到时缓存直出即时显示；
 * - 内存缓存：按「URL + 2 秒粒度」键控 [LruCache]，同区间往复拖动即时命中；
 * - 合并调度：worker 只消费最新目标，抽帧期间新目标自动覆盖旧目标，杜绝取消抖动；
 * - 静默降级：抽帧失败仅不显示预览，绝不影响播放。
 */
class VideoPreviewController(
    private val urlProvider: () -> String,
    private val durationProvider: () -> Long,
    private val frameSources: List<FrameSource>,
    val enabled: Boolean = true
) {
    /** 便捷构造器：默认双管线（HLS + 直连），请求头由宿主注入（与播放请求同源） */
    constructor(
        urlProvider: () -> String,
        durationProvider: () -> Long,
        cacheDir: File,
        headerProvider: () -> Map<String, String>,
        enabled: Boolean = true
    ) : this(
        urlProvider,
        durationProvider,
        listOf(
            HlsFrameSource(cacheDir, headerProvider),
            DirectFrameSource(headerProvider)
        ),
        enabled
    )

    /** 主线程回调：开始追踪（View 页浮层「按下即显」由此驱动） */
    var onTrackingStarted: (() -> Unit)? = null

    /** 主线程回调：帧 Bitmap（null=清除） */
    var onFrame: ((Bitmap?) -> Unit)? = null

    /** 主线程回调：新目标帧已登记抽取（缓存未命中）——宿主可清除旧帧显示 loading */
    var onFrameLoading: (() -> Unit)? = null

    /** 主线程回调：拖拽比例 0..1；null=结束（隐藏浮层） */
    var onDragRatio: ((Float?) -> Unit)? = null

    /** 秒级粒度缩略图内存缓存（12 张 ≈ 12 秒窗口，往返拖动零抽帧） */
    private val frameCache = LruCache<String, Bitmap>(CACHE_SIZE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tracking = false
    private var workerJob: Job? = null
    private var prefetchJob: Job? = null
    private var warmJob: Job? = null
    private var pendingRequest: Runnable? = null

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
    // 由宿主转发的追踪回调（fromUser 过滤留在调用方）
    // ================================================================

    /** 开始拖动：具备抽帧条件（URL 与时长就绪）才展示悬浮层 */
    fun onStartTracking() {
        if (!enabled) return
        val url = urlProvider()
        if (url.isEmpty() || durationProvider() <= 0) return
        tracking = true
        lastTargetMs = -1
        dragDirection = 0
        lastTickAtMs = 0
        thumbVelocity = 0f
        prefetchQueue.clear()
        onTrackingStarted?.invoke()
        // 按下即预热数据源（如 HLS 预拉 Playlist 时间轴）：首个防抖 tick 免网络往返
        warmJob?.cancel()
        warmJob = scope.launch(Dispatchers.IO) {
            frameSources.firstOrNull { it.supports(url) }?.warm(url)
        }
    }

    /** 拖动中：回调拖拽比例（宿主自定位浮层），并防抖请求目标位置帧 */
    fun onProgressChanged(ratio: Float) {
        if (!tracking) return
        onDragRatio?.invoke(ratio)
        val targetMs = (ratio * durationProvider()).toLong()
        pendingRequest?.let(mainHandler::removeCallbacks)
        val request = Runnable { requestFrame(targetMs) }
        pendingRequest = request
        mainHandler.postDelayed(request, DEBOUNCE_MS)
    }

    /** 结束拖动：收起悬浮层并取消在途请求（提交 seek 由调用方完成） */
    fun onStopTracking() {
        tracking = false
        pendingRequest?.let(mainHandler::removeCallbacks)
        workerJob?.cancel()
        prefetchJob?.cancel()
        latestTargetMs = -1L
        prefetchQueue.clear()
        onDragRatio?.invoke(null)
    }

    /** Activity onDestroy 调用：取消协程作用域、清空缓存并释放各数据源 */
    fun release() {
        onStopTracking()
        frameCache.evictAll()
        frameSources.forEach { it.release() }
        scope.cancel()
    }

    // ================================================================
    // 内部实现：调度与缓存（原管线原样保留）
    // ================================================================

    /** 缓存命中即时显示并预取相邻桶；未命中则交给合并 worker 后台抽帧 */
    private fun requestFrame(positionMs: Long) {
        val url = urlProvider()
        if (url.isEmpty()) return
        val duration = durationProvider()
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
            prefetchAdjacent(url, positionMs, duration)
            return
        }
        // 缓存未命中：通知宿主清除旧帧（浮层切 loading），杜绝旧图冒充新位置
        onFrameLoading?.invoke()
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
        prefetchAdjacent(url, positionMs, duration)
    }

    /** 沿拖动方向投机预取前方 [PREFETCH_BUCKETS] 个桶（距离随滑块速度自适应）：
     * 预取命中后滑块到达即零延迟显示；队列化投递天然去抖，不重启协程 */
    private fun prefetchAdjacent(url: String, positionMs: Long, duration: Long) {
        if (!tracking || dragDirection == 0) return
        // 自适应领先距离 ≈ 速度 × 预估管线延迟，夹在 [1 桶, 上限] 区间
        val leadMs = (thumbVelocity * PREFETCH_LATENCY_MS)
            .toLong().coerceIn(FRAME_GRANULARITY_MS, MAX_PREFETCH_LEAD_MS)
        for (bucket in 0 until PREFETCH_BUCKETS) {
            val targetMs = positionMs + dragDirection * (leadMs + bucket * FRAME_GRANULARITY_MS)
            if (targetMs < 0 || targetMs >= duration) continue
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

    private fun showFrame(bitmap: Bitmap) {
        onFrame?.invoke(bitmap)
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
