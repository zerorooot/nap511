package github.zerorooot.nap511.ui.screen.video

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.ViewConfiguration
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import kotlin.math.abs

/**
 * 视频区「横滑 seek + tap/双击」：与库 Modifier.gsyGestureControl（纵向）互补的**单层**手势。
 *
 * 调用方须传 `enableSeek = false` 关掉库横向，否则双 seek。
 * **横滑与 tap 必须同层**：detectTapGestures 的双击等待窗口会读到本层第一个 down 并判为
 * 第二次点击，分两层必现「横滑误触双击」（TapGestureDetector 源码可证）。
 *
 * 行为对齐改造前：不新增长按分支（原本只传 onTap/onDoubleTap，长按松手也判为 tap 候选）。
 *
 * 与库纵向手势的互斥：down 后位移先纵向过 slop 且大于横向 → 判定为音量/亮度手势，
 * 整段让位（不消费、不做 tap 判定），根治「竖滑调音量被误判为 tap」；
 * 横滑建立后吞掉多指，防止第二指竖滑穿透库层同时调音量。
 *
 * 阈值取自 Compose 的 [ViewConfiguration]（PointerInputScope 成员，已 dp→px 换算），
 * **不要**误用 `android.view.ViewConfiguration.get(ctx).scaledTouchSlop` —— 那是 framework API，
 * 需自行乘 density，与 Compose 内部判定不同源。
 *
 * @param scaleFactor 灵敏度倍率，0.5f = 两屏宽拖完全片时长（库原生为一屏宽 = 全时长）
 */
internal fun Modifier.videoSeekAndTapGestures(
    controller: GSYPlayerController,
    scaleFactor: Float,
    onSeekUpdate: (targetMs: Long, deltaMs: Long, durationMs: Long) -> Unit,
    onSeekEnd: (targetMs: Long) -> Unit,
    onTap: () -> Unit,
    onDoubleTap: (Offset) -> Unit,
): Modifier = pointerInput(controller, scaleFactor) {
    val slop = viewConfiguration.touchSlop
    val tapTimeout = viewConfiguration.doubleTapTimeoutMillis

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var dragStarted = false
        var yieldedToVertical = false   // 让位给库纵向层后整段透传，不做 tap 判定
        var baseMs = 0L
        var targetMs = 0L

        // ---- 阶段一：方向判定 + 横滑拖拽 ----
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            // 多指：横滑已建立才吞掉非主 pointer，避免第二指竖滑穿透到库纵向层
            // 同时调音量；未建立（可能是双指竖滑）则透传
            if (dragStarted && event.changes.size > 1) event.changes.forEach { it.consume() }
            if (!change.pressed) break
            if (!dragStarted) {
                // 方向判定：位移先纵向过 slop 且大于横向 → 本手势属于库纵向层
                //（音量/亮度），整段让位，本层不做 seek 也不做 tap 判定，
                // 根治「竖滑调音量被误判为 tap 切控制层」
                val dx0 = abs(change.position.x - down.position.x)
                val dy0 = abs(change.position.y - down.position.y)
                if (dy0 > slop && dy0 > dx0) {
                    yieldedToVertical = true
                    break
                }
                if (dx0 < slop) continue
                dragStarted = true
                baseMs = controller.snapshot.value.currentPosition
                targetMs = baseMs
            }
            val dx = change.positionChange().x
            if (dx == 0f) continue
            change.consume()
            val dur = controller.snapshot.value.duration.coerceAtLeast(0L)
            if (dur <= 0L || size.width <= 0) continue
            targetMs = seekTargetMs(targetMs, dx, size.width.toFloat(), dur, scaleFactor)
            onSeekUpdate(targetMs, targetMs - baseMs, dur)
        }

        if (yieldedToVertical) return@awaitEachGesture
        if (dragStarted) {
            if (controller.snapshot.value.duration > 0L) onSeekEnd(targetMs)
            return@awaitEachGesture
        }

        // ---- 阶段二：tap / 双击 ----
        // 三种情况都回落单击：① 双击窗口超时；② 第二次 down 位移超 slop；③ 其 up 被消费/越界。
        // withTimeoutOrNull 对这三者都返回 null（内部提前 return@withTimeoutOrNull 同样是 null），
        // 与「超时走单击」语义一致，故统一在 null 分支触发 onTap —— 此巧合是有意的，勿改。
        val isDouble = withTimeoutOrNull(tapTimeout) {
            val second = awaitFirstDown(requireUnconsumed = false)
            if ((second.position - down.position).getDistance() >= slop) null
            else {
                onDoubleTap(second.position)
                true
            }
        }
        if (isDouble != true) onTap()
    }
}

/**
 * 横滑位移 → seek 目标毫秒（纯函数，供单测覆盖灵敏度语义）。
 *
 * 映射口径与库原生一致（线性、以拖动起点为基准累加），只多一个 [scaleFactor] 缩放：
 * 0.5f 表示两屏宽拖完全片时长。结果夹在 `[0, durationMs]`。
 */
internal fun seekTargetMs(
    targetMs: Long,
    dxPx: Float,
    widthPx: Float,
    durationMs: Long,
    scaleFactor: Float,
): Long {
    if (widthPx <= 0f || durationMs <= 0L) return targetMs
    val deltaMs = (dxPx / widthPx * durationMs * scaleFactor).toLong()
    return (targetMs + deltaMs).coerceIn(0L, durationMs)
}