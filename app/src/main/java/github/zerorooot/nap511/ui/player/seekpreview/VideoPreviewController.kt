package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Seek 进度预览悬浮控制器（单一职责：拖动进度条时展示目标位置的画面缩略图）
 *
 * 泛化设计：对宿主的依赖收敛为 url/duration 提供者 + 三个主线程回调接缝，
 * View 页与 Compose 页共用同一抽帧管线；浮层定位由宿主自行实现。
 *
 * ## 职责分层：本类只管「调度」，帧来源走 [FrameSource] 接缝
 * - 本类：拖动防抖、合并 worker（抽帧并发恒为 1）、帧粒度内存缓存、追踪生命周期；
 * - [FrameSource]：帧从哪来——默认双管线 [HlsFrameSource]（HLS）/ [DirectFrameSource]
 *   （普通直连），按 URL 类型由 [FrameSource.supports] 自动选用。
 *
 * 播放地址经 [urlProvider] 动态读取，切集后自动跟随（Compose 页传 `{ currentUrl }` 委托实时读）。
 *
 * 性能策略（请求量优先：预览曾触发 115 风控，故只做「不多下一次」的优化，
 * 不做「提前多下几片」的投机预取）：
 * - 拖动防抖：[DEBOUNCE_MS] 内的连续回调只取最后一次目标位置抽帧；
 * - 按下预热：onStartTracking 即预热各 [FrameSource]（预拉 Playlist 等），首帧免网络往返；
 * - 内存缓存：按「URL + 帧粒度」键控 [LruCache]，同区间往复拖动即时命中；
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

    /** 帧缩略图内存缓存（字节计费 LruCache，sizeOf=byteCount、预算≈堆上限 4%——降采样后单帧 ~230KB，
     *  字节预算杜绝全分辨率帧常驻，4K 直连原 ~400MB；往返拖动零抽帧窗口不变） */
    private val frameCache = object : LruCache<String, Bitmap>(previewFrameByteBudget()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tracking = false
    private var workerJob: Job? = null
    private var warmJob: Job? = null
    private var pendingRequest: Runnable? = null

    /** 待处理最新目标位置：worker 合并消费，抽帧期间新目标自动覆盖旧目标 */
    private var latestTargetMs = -1L

    // ================================================================
    // 由宿主转发的追踪回调（fromUser 过滤留在调用方）
    // ================================================================

    /** 开始拖动：具备抽帧条件（URL 与时长就绪）才展示悬浮层 */
    fun onStartTracking() {
        if (!enabled) return
        val url = urlProvider()
        if (url.isEmpty() || durationProvider() <= 0) return
        tracking = true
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
        latestTargetMs = -1L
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
    // 内部实现：调度与缓存（单一 worker 串行消费，抽帧并发恒为 1）
    // ================================================================

    /** 缓存命中即时显示；未命中则交给合并 worker 后台抽帧 */
    private fun requestFrame(positionMs: Long) {
        val url = urlProvider()
        if (url.isEmpty()) return
        val key = "$url@${positionMs / FRAME_GRANULARITY_MS}"
        frameCache.get(key)?.let {
            showFrame(it)
            return
        }
        // 缓存未命中：通知宿主清除旧帧（浮层切 loading），杜绝旧图冒充新位置
        onFrameLoading?.invoke()
        // 合并调度：只登记最新目标并唤醒 worker，抽帧期间新目标覆盖旧目标。
        // 彻底杜绝「每 tick 取消重开」抖动——旧实现下单帧永远跑不完被反复取消，
        // 上屏帧恒落后一个完整管线周期。
        // 单一 worker 天然串行 = 抽帧并发恒为 1，无需额外信号量限流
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
    }

    /** 经 [FrameSource] 接缝抽帧：按 URL 类型取第一个匹配数据源，无匹配或失败返回 null */
    private suspend fun extractFrame(url: String, positionMs: Long): Bitmap? =
        frameSources.firstOrNull { it.supports(url) }?.frameAt(url, positionMs)
            // 唯一收口点统一降采样——直连源抽帧原为全分辨率（4K≈33MB/帧），HLS 源内部已降采样则此处 no-op
            ?.let { SeekPreviewFrames.downsample(it) }

    private fun showFrame(bitmap: Bitmap) {
        onFrame?.invoke(bitmap)
    }

    companion object {
        /** 拖动防抖窗口：连续拖动需停顿 ≥800ms 才发起抽帧——大幅压低拖动期请求量以规避 115 风控（验证码），停顿处仍保留稀疏实时预览 */
        private const val DEBOUNCE_MS = 800L

        /** 缓存粒度：同一 8 秒区间复用同一帧。预览图仅 160dp 宽，放宽粒度提高缓存命中、减少唯一抽帧位置（降请求量规避风控） */
        private const val FRAME_GRANULARITY_MS = 8000L

        /** seek 预览帧字节预算≈堆上限 4%（降采样后单帧 ~230KB，256MB 堆下预算 ~10MB） */
        private fun previewFrameByteBudget(): Int =
            (Runtime.getRuntime().maxMemory() * 4 / 100).toInt().coerceAtLeast(1 shl 20)
    }
}
