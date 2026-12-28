package github.zerorooot.nap511.ui.screen.video.foundation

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