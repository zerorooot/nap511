package github.zerorooot.nap511.ui.screen.video.foundation

import github.zerorooot.nap511.util.ConfigKeyUtil
import java.util.Locale
import kotlin.math.abs

/**
 * 视频页共享纯函数：时间码、倍速、seek 增量、循环模式缩写、横滑 seek 数学。
 *
 * 从 VideoControlsOverlay 抽出的理由：这些函数被控制层、底栏、seek 反馈、
 * 预览浮层、Sheet 五处共用，定义在控制层文件里会让其它文件「向下依赖」一个
 * 具体 UI 组件所在文件，层级方向是反的。格式化是纯函数，属于最底层。
 */

/** 时间格式化（H:mm:ss / mm:ss），底栏、预览浮层与字幕时长共用 */
internal fun formatTimeMs(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

/** 倍速格式化：整数去 .0（1x/2x），小数原样（1.25x/0.75x），图标旁徽标与 Sheet 共用 */
internal fun formatSpeed(v: Float): String =
    if (v % 1f == 0f) "${v.toInt()}x" else "${v}x"

/** seek 增量格式化：≤60 秒显「+N 秒」，否则折算「+N 分 M 秒」（负值同构） */
internal fun formatSeekDelta(deltaMs: Long): String {
    val sign = if (deltaMs >= 0) "+" else "−"
    val absSec = abs(deltaMs) / 1000
    return if (absSec < 60) "$sign${absSec} 秒"
    else "$sign${absSec / 60} 分 ${absSec % 60} 秒"
}

/**
 * 循环模式全称 → 胶囊/标签两字缩写（按 ConfigKeyUtil 常量值匹配，不依赖数组顺序）。
 * 缩写无法从全称机械推导，故保留独立映射。Compose 控制层与旧页抽屉共用。
 */
internal fun repeatModeAbbrev(mode: String): String = when (mode) {
    ConfigKeyUtil.REPEAT_MODE_AUTO_NEXT -> "连播"
    ConfigKeyUtil.REPEAT_MODE_LIST -> "列表"
    ConfigKeyUtil.REPEAT_MODE_SINGLE -> "单集"
    else -> "暂停"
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