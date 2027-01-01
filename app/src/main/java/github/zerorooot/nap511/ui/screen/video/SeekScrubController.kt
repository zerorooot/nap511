package github.zerorooot.nap511.ui.screen.video

import android.os.SystemClock
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import github.zerorooot.nap511.ui.player.seekpreview.VideoPreviewController
import github.zerorooot.nap511.ui.screen.video.foundation.VideoTiming
import github.zerorooot.nap511.ui.screen.video.overlay.SeekFeedback

/**
 * seek scrub 会话收口（横滑手势与底部 Slider 共用）：
 * update=首次 duration 就绪时自动建立会话（记意图+条件暂停+启动预览），
 * 此后防抖预览+节流反馈；end=停预览+seek+按意图续播；cancel=中断收口。
 * 协议单点维护，两路拖动永不漂移。
 *
 * **会话互斥**（active 标志）：多指可交错发起两个会话（一指按 Slider、
 * 另一指落视频区——控制层位于手势层之上，其按钮/轨道不受手势层消费拦截），
 * 无互斥时后到者会把 wasPlaying 覆盖成 false（前一会话已暂停），
 * 松手即失去续播。规则（与下方代码逐条对应，勿过度解读）：
 * - 建立独占：active 时后到的 update 跳过建立（不重复暂停/覆盖意图）；
 *   建立折入 update（无独立 begin API）——两路会话恒与首次有效 update
 *   同步建立，手势层因此无需任何新回调；
 * - update 透传：不区分来源手指，两指的预览/反馈 last-writer-wins
 *   （退化场景下的轻微抖动，无害；不引入手指身份标识——那需要把
 *   pointer id 穿进两路回调，违反最少代码原则）；
 * - end 先到生效：第一个到达的 end 结算会话（seek+按意图续播）并清 active，
 *   后到的 end/update 随之 no-op。
 *
 * 回调为接缝（宿主写自己的状态），与 VideoPreviewController 同模式。
 */
class SeekScrubController(
    private val controller: GSYPlayerController,
    val preview: VideoPreviewController,
) {
    /** 反馈胶囊写入接缝（update/end 内已节流） */
    var onFeedback: ((SeekFeedback) -> Unit)? = null

    /** 控制层自动隐藏复位接缝（与反馈同节流窗口） */
    var onInteract: (() -> Unit)? = null

    /** 会话建立时的播放意图：仅其为 true 时松手续播 */
    private var wasPlaying = false

    /** 会话互斥标志：active 时 update 跳过建立；非 active 时 end/cancel no-op */
    private var active = false
    private var lastFeedbackMs = 0L

    /**
     * 拖动中：首次 duration 就绪的调用自动建立会话（记意图+条件暂停+启动
     * 预览），此后防抖预览（内部 800ms）+ 节流反馈胶囊。
     */
    fun update(targetMs: Long, deltaMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        if (!active) {
            active = true
            wasPlaying = controller.stateFlow.value.isPlaying
            // 仅在播才 pause：未在播（显式暂停/起播排队未就绪）时无画面可冻结，
            // 且 pause() 会置 request?.play=false 取消自动起播意图（GSYPlayerController.pause）——
            // 起播/切集加载窗口内拖动若 pause 而 end 不 resume（wasPlaying=false），
            // 新集加载完成后将停在暂停态等用户点播。条件暂停一并修复快照 tick
            // 延迟的误暂停：快照误报暂停时不 pause、end 也不 resume，净行为
            // 退化为现状（播放贯穿拖动、松手 seek），500ms 内自愈。
            if (wasPlaying) controller.pause()
            preview.onStartTracking()
        }
        // 注意 VideoPreviewController.onProgressChanged 形参是 Float（ratio），勿传 Double
        preview.onProgressChanged(targetMs.toFloat() / durationMs)
        val now = SystemClock.uptimeMillis()
        if (now - lastFeedbackMs >= VideoTiming.SCRUB_FEEDBACK_THROTTLE_MS) {
            lastFeedbackMs = now
            onFeedback?.invoke(SeekFeedback(targetMs, durationMs, deltaMs))
            onInteract?.invoke()
        }
    }

    /** 松手：停预览 → 仅 duration 就绪才 seek → 仅拖动前在播才续播 → 补写终值反馈 */
    fun end(targetMs: Long) {
        if (!active) return
        active = false
        val st = controller.stateFlow.value
        val dur = st.duration.coerceAtLeast(0L)
        // 暂停期间 currentPosition 冻结 ≈ 拖动起点，delta 近似精确（快照有 ≤500ms tick 延迟）
        val deltaMs = targetMs - st.currentPosition
        preview.onStopTracking()
        if (dur > 0L) {
            // 守卫双保险：Slider 路径 v>=0 由调用方保证，此处再夹取；duration 未就绪不 seek
            val target = targetMs.coerceIn(0L, dur)
            controller.seekTo(target)
            onFeedback?.invoke(SeekFeedback(target, dur, deltaMs))
        }
        if (wasPlaying) controller.resume()
        wasPlaying = false
    }

    /** 会话中断收口（锁定/PiP/控制层卸载/Sheet 抢焦致 end 不可达）：
     *  停预览 + 按拖动前意图恢复播放，**不 seek**（中断后会话目标已无意义）。 */
    fun cancel() {
        if (!active) return
        active = false
        preview.onStopTracking()
        if (wasPlaying) controller.resume()
        wasPlaying = false
    }
}