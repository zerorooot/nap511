package github.zerorooot.nap511.ui.screen.video.gesture

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewConfiguration
import com.elvishew.xlog.XLog
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureType
import com.shuyu.gsyvideoplayer.compose.native_.GSYGestureUpdate
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import github.zerorooot.nap511.ui.screen.video.foundation.seekTargetMs
import kotlin.math.abs

/** 亮度 WM 写入节流间隔：60Hz 拖拽逐帧写 window.attributes 即 ~60 次 WM 提交/秒 */
private const val BRIGHTNESS_WRITE_INTERVAL_MS = 80L

/** 双击位移容差下限（dp）：大平板上手指标称漂移常越过 touchSlop，双击被判「过远」而失效；
 *  双击的距离判定单独放宽到「touchSlop 与此值取大」。单击 / 音量 / 亮度拖拽仍用原 slop，不受影响。 */
private const val DOUBLE_TAP_MIN_DIST_DP = 32f

/**
 * 视频区「横滑 seek + 纵滑音量/亮度 + tap/双击」**单层**手势。
 *
 * 库 Modifier.gsyGestureControl 整体不再挂载：其纵向灵敏度写死在库内
 * （音量 = 一屏高 300%、亮度 = 一屏高 100%），没有外部调节入口。
 * 纵向逻辑自库 GSYGestureModifier 移植，乘各自倍率（[volumeScaleFactor] / [brightnessScaleFactor]）后再实时生效，
 * [onLevelUpdate] 只负责把生效结果广播给 UI（pill 浮层），与库的契约一致。
 *
 * **三向必须同层**：detectTapGestures 的双击等待窗口会读到本层第一个 down 并判为
 * 第二次点击，分两层必现「横滑误触双击」（TapGestureDetector 源码可证）；
 * 纵向若另起一层，又会重新引入「竖滑误判 tap」「第二指穿透」问题。
 *
 * 行为对齐改造前：不新增长按分支（原本只传 onTap/onDoubleTap，长按松手也判为 tap 候选）。
 *
 * 阈值取自 Compose 的 [ViewConfiguration]（PointerInputScope 成员，已 dp→px 换算），
 * **不要**误用 `android.view.ViewConfiguration.get(ctx).scaledTouchSlop` —— 那是 framework API，
 * 需自行乘 density，与 Compose 内部判定不同源。
 *
 * **回调不是 [pointerInput] 的 key**：协程只在 key 变化时重启，直接引用入参回调会让协程
 * 永久持有「首次组合」那一份闭包。宿主若在其中按值捕获组合期数据（窗口宽度、配置等），
 * 旋转/分屏后就会拿旧值做判定——本函数曾因 `onDoubleTap` 捕获 `windowWidthPx` 导致
 * **横屏双击三区错位**（竖屏宽度算出的分区边界沿用到横屏）。
 *
 * 因此两条约束：
 * 1. 本函数内全部回调一律经 `rememberUpdatedState` 读取，绝不用入参原值；
 * 2. 宿主需要宽/高时，从 [onDoubleTap] 的宽度参数或 `PointerInputScope.size` 取，
 *    **不要**捕获 `LocalWindowInfo` 之类的组合期快照。
 *
 * @param scaleFactor 横滑灵敏度倍率，0.5f = 两屏宽拖完全片时长（库原生为一屏宽 = 全时长）
 * @param volumeScaleFactor 纵滑音量倍率，乘在 drag 位移上（库原生：一屏 = 300% 音量）
 * @param brightnessScaleFactor 纵滑亮度倍率，乘在 drag 位移上（库原生：一屏 = 100% 亮度）；
 *   音量/亮度库内基准档速本就不同，倍率分开传
 * @param onDoubleTap 双击回调；**第二参为手势层当前宽度（px）**，供宿主就地划分区，
 *   使分区计算不依赖任何组合期快照（旋转/分屏/折叠自动正确）
 */
internal fun Modifier.videoGestures(
    controller: GSYPlayerController,
    scaleFactor: Float,
    volumeScaleFactor: Float,
    brightnessScaleFactor: Float,
    onSeekUpdate: (targetMs: Long, deltaMs: Long, durationMs: Long) -> Unit,
    onSeekEnd: (targetMs: Long) -> Unit,
    onLevelUpdate: (GSYGestureUpdate) -> Unit,
    onTap: () -> Unit,
    onDoubleTap: (Offset, Float) -> Unit,
): Modifier = composed {
    val context = LocalContext.current
    // 亮度要改 Activity window；音量走 AudioManager。与库同套路在 composed 里取。
    val activity = remember(context) { context.findActivityOrNull() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    // 回调一律经 updatedState 读取：它们不是 pointerInput 的 key，直接用会永远持有
    // 首次组合的闭包（见 KDoc「回调不是 pointerInput 的 key」）
    val currentOnSeekUpdate by rememberUpdatedState(onSeekUpdate)
    val currentOnSeekEnd by rememberUpdatedState(onSeekEnd)
    val currentOnLevelUpdate by rememberUpdatedState(onLevelUpdate)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    // 屏幕密度：双击位移容差 dp→px 用。密度不随旋转/分屏变化，捕获安全（区别于窗口宽等组合期快照）。
    val density = LocalDensity.current.density

    pointerInput(controller, scaleFactor, volumeScaleFactor, brightnessScaleFactor) {
        val slop = viewConfiguration.touchSlop
        val tapTimeout = viewConfiguration.doubleTapTimeoutMillis
        // 双击位移容差：touchSlop 与 32dp 取大。仅放宽双击的距离判定；单击/音量/亮度拖拽的 slop 不变。
        val doubleTapTolerance = maxOf(slop, DOUBLE_TAP_MIN_DIST_DP * density)

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // 诊断：手势起点时间戳，供第二下到达耗时 / 超时判定计算 elapsed
            val gestureStartMs = SystemClock.uptimeMillis()
            var dragStarted = false
            var baseMs = 0L
            var targetMs = 0L

            // ---- 阶段一：方向判定 + 拖拽 ----
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                // 多指：拖拽已建立才吞掉非主 pointer，防第二指动作造成误判
                if (dragStarted && event.changes.size > 1) event.changes.forEach { it.consume() }
                if (!change.pressed) break
                if (!dragStarted) {
                    // 方向判定：位移先纵向过 slop 且大于横向 → 本手势属于纵向会话，
                    // 整段不做 seek 也不做 tap 判定
                    val dx0 = abs(change.position.x - down.position.x)
                    val dy0 = abs(change.position.y - down.position.y)
                    if (dy0 > slop && dy0 > dx0) {
                        XLog.d("VideoGestures: tap 被误判为纵向(亮度/音量) dy0=$dy0 dx0=$dx0 slop=$slop elapsed=${SystemClock.uptimeMillis() - gestureStartMs}ms")
                        // ---- 纵向会话：左半屏 = 亮度、右半屏 = 音量（与库分区语义一致）----
                        // 算法移植自库 GSYGestureModifier（volumeAfterDrag /
                        // GSYVideoControlView.onBrightnessSlide），差异仅在 drag 位移先乘系数。
                        val isLeftHalf = down.position.x < size.width / 2f
                        var volumeDelta = 0f
                        var startVolume = 0
                        var appliedVolume = 0
                        var maxVolume = 0
                        var minVolume = 0
                        // 亮度 WM 写入节流状态：距上次写入 ≥80ms 或变化 ≥1% 才提交，
                        // 终值在手势结束处补写一次
                        var lastBrightnessWriteMs = 0L
                        var lastBrightnessWritten = -1f
                        var lastBrightnessTarget = -1f
                        if (!isLeftHalf) {
                            startVolume =
                                audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                            appliedVolume = startVolume
                            maxVolume =
                                audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                            minVolume = if (Build.VERSION.SDK_INT >= 28) {
                                audioManager?.getStreamMinVolume(AudioManager.STREAM_MUSIC) ?: 0
                            } else 0
                            if (maxVolume <= 0) return@awaitEachGesture
                        }
                        while (true) {
                            val vEvent = awaitPointerEvent(PointerEventPass.Main)
                            val vChange = vEvent.changes.firstOrNull { it.id == down.id } ?: break
                            if (!vChange.pressed) break
                            val dy = vChange.positionChange().y
                            if (dy == 0f) continue
                            vChange.consume()
                            val height = size.height.coerceAtLeast(1)
                            if (isLeftHalf) {
                                val act = activity ?: break
                                // 亮度：percent = -drag / height；cur < 0 表示跟随系统，fallback 0.5f
                                val percent = -dy * brightnessScaleFactor / height
                                val cur = act.window.attributes.screenBrightness
                                    .takeIf { it >= 0f } ?: 0.5f
                                val target = (cur + percent).coerceIn(0.01f, 1f)
                                lastBrightnessTarget = target
                                val nowMs = SystemClock.uptimeMillis()
                                if (nowMs - lastBrightnessWriteMs >= BRIGHTNESS_WRITE_INTERVAL_MS ||
                                    abs(target - lastBrightnessWritten) >= 0.01f
                                ) {
                                    lastBrightnessWriteMs = nowMs
                                    lastBrightnessWritten = target
                                    act.window.attributes = act.window.attributes.apply {
                                        screenBrightness = target
                                    }
                                    currentOnLevelUpdate(
                                        GSYGestureUpdate(GSYGestureType.Brightness, target)
                                    )
                                }
                            } else {
                                val am = audioManager ?: break
                                volumeDelta += dy * volumeScaleFactor
                                // 库原生 3 倍速（一屏 = 300% 音量），系数已在累加时乘入
                                val steps = (-volumeDelta * 3f * maxVolume / height).toInt()
                                val newVol =
                                    (startVolume + steps).coerceIn(minVolume, maxVolume)
                                if (newVol == appliedVolume) continue
                                try {
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                } catch (_: SecurityException) {
                                    // 设备策略可能拒绝改音量：终止会话（库同款兜底）
                                    break
                                }
                                appliedVolume = newVol
                                currentOnLevelUpdate(
                                    GSYGestureUpdate(
                                        GSYGestureType.Volume,
                                        newVol.toFloat() / maxVolume,
                                    )
                                )
                            }
                        }
                        // 终值补写一次：节流可能吞掉最后几帧变化
                        if (isLeftHalf && lastBrightnessTarget >= 0f &&
                            lastBrightnessTarget != lastBrightnessWritten
                        ) {
                            val act = activity
                            if (act != null) {
                                act.window.attributes = act.window.attributes.apply {
                                    screenBrightness = lastBrightnessTarget
                                }
                                currentOnLevelUpdate(
                                    GSYGestureUpdate(GSYGestureType.Brightness, lastBrightnessTarget)
                                )
                            }
                        }
                        return@awaitEachGesture
                    }
                    if (dx0 < slop) continue
                    XLog.d("VideoGestures: tap 被误判为横向 seek 拖拽 dx0=$dx0 slop=$slop elapsed=${SystemClock.uptimeMillis() - gestureStartMs}ms")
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
                currentOnSeekUpdate(targetMs, targetMs - baseMs, dur)
            }

            if (dragStarted) {
                // 无条件调用：是否结算会话由宿主回调实现自行守卫
                // （未建立 no-op、duration 未就绪跳过 seek）
                currentOnSeekEnd(targetMs)
                return@awaitEachGesture
            }

            // ---- 阶段二：tap / 双击 ----
            // 三种情况都回落单击：① 双击窗口超时；② 第二次 down 位移超双击容差；③ 其 up 被消费/越界。
            // withTimeoutOrNull 对这三者都返回 null（内部提前 return@withTimeoutOrNull 同样是 null），
            // 与「超时走单击」语义一致，故统一在 null 分支触发 onTap —— 此巧合是有意的，勿改。
            // 诊断：secondDownSeen 区分「第二下根本没来（超时）」与「来了但位移超阈（过远）」
            var secondDownSeen = false
            XLog.d("VideoGestures: 进入双击窗口，等待第二下 (timeout=${tapTimeout}ms)")
            val isDouble = withTimeoutOrNull(tapTimeout) {
                val second = awaitFirstDown(requireUnconsumed = false)
                secondDownSeen = true
                val dist = (second.position - down.position).getDistance()
                val elapsed = SystemClock.uptimeMillis() - gestureStartMs
                if (dist >= doubleTapTolerance) {
                    XLog.d("VideoGestures: 第二下已到达但过远 dist=$dist>=$doubleTapTolerance elapsed=${elapsed}ms → 单击")
                    null
                } else {
                    XLog.d("VideoGestures: 双击确认 off.x=${second.position.x} width=${size.width} elapsed=${elapsed}ms")
                    // 宽度取本层当前值（PointerInputScope.size）：分区不得依赖组合期快照
                    currentOnDoubleTap(second.position, size.width.toFloat())
                    true
                }
            }
            if (isDouble != true) {
                if (!secondDownSeen) XLog.d("VideoGestures: 双击超时(${tapTimeout}ms)——第二下始终未到 → 单击(onTap)")
                currentOnTap()
            }
        }
    }
}

/**
 * 锁定态的 **tap-only** 触摸层。
 *
 * 锁定只需要禁掉「滑动类」手势（seek / 音量 / 亮度），**不能**连 tap 一起禁：
 * 「点任意处唤出解锁按钮」是锁定态唯一的交互入口，整层摘掉会导致锁定即死屏
 * （既点不出解锁按钮，也解不开锁）。
 *
 * 与 [videoGestures] **互斥挂载**（宿主按 locked 二选一），二者绝不同时在场：
 * 同层互斥是为了不破坏 videoGestures KDoc 里那条不变量——tap 与滑动分两层
 * 必现「横滑误触双击」。锁定态本层不含任何滑动判定，天然不存在该问题。
 *
 * 双击不做区分：两次 tap 都只是再唤出一次解锁按钮，效果幂等。
 *
 * @param onTap 点任意处回调（宿主据此置起解锁按钮的瞬显态）
 */
@Composable
internal fun Modifier.videoUnlockTap(onTap: () -> Unit): Modifier {
    // 回调走 rememberUpdatedState + pointerInput(Unit)：键定在 lambda 上会让每次重组
    // 都重启检测协程，进行中的手势被吃掉；锁定态重组不算稀少（tick/可见态都在变）
    val currentOnTap by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        detectTapGestures { currentOnTap() }
    }
}

/**
 * 从 Context 寻找 Activity（穿过 ContextWrapper 链）。
 * findActivity 在 androidx 里没有公共版本，自己写一个。
 */
private fun Context.findActivityOrNull(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
