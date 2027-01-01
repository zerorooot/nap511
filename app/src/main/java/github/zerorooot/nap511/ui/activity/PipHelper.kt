package github.zerorooot.nap511.ui.activity

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import github.zerorooot.nap511.R
import github.zerorooot.nap511.ui.screen.video.PipControlHolder
import github.zerorooot.nap511.ui.screen.video.foundation.VideoTiming
import github.zerorooot.nap511.util.runSwallowingErrors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * 画中画助手（系统 API 实现，GSY 无自带能力）：悬浮窗 params/控制条、进窗、
 * 状态回调、X 关闭未回前台的暂停兜底收口于此；Activity 仅转发生命周期回调。
 *
 * 播暂按钮按状态使用不同 action：intent 身份变化系统才重绘图标（同 Mpv-infinity 机制），
 * 故 toggle 后重发 params。
 */
class PipHelper(
    private val activity: ComponentActivity,
    private val holder: PipControlHolder,
    private val aspectProvider: () -> Pair<Int, Int>,
    private val onActiveChanged: (Boolean) -> Unit,
) {
    /** 退到桌面自动进 PIP：随 launchVideoParams 快照下发（默认关） */
    var autoEnabled = false

    // lazy 延迟到运行期求值——构造期 packageName 尚不可用（attachBaseContext 未跑）
    private val actPipRewind by lazy { "${activity.packageName}.action.PIP_REWIND" }
    private val actPipPause by lazy { "${activity.packageName}.action.PIP_PAUSE" }
    private val actPipPlay by lazy { "${activity.packageName}.action.PIP_PLAY" }
    private val actPipForward by lazy { "${activity.packageName}.action.PIP_FORWARD" }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                actPipRewind -> holder.onRewind?.invoke()
                actPipPause, actPipPlay -> {
                    holder.onToggle?.invoke()
                    refreshParams()
                }
                actPipForward -> holder.onForward?.invoke()
            }
        }
    }

    fun register() {
        ContextCompat.registerReceiver(
            activity, pipReceiver,
            IntentFilter().apply {
                addAction(actPipRewind); addAction(actPipPause)
                addAction(actPipPlay); addAction(actPipForward)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun unregister() {
        runSwallowingErrors { activity.unregisterReceiver(pipReceiver) }
    }

    /** 个别设备/ROM 可能拒绝或抛异常进 PIP：静默吞掉，不影响播放 */
    fun enterPip() {
        runCatching {
            activity.enterPictureInPictureMode(params(holder.isPlaying?.invoke() ?: false))
        }.onSuccess { if (it) onActiveChanged(true) }
    }

    /** Activity.onPictureInPictureModeChanged 转发入口 */
    fun onPipModeChanged(isIn: Boolean) {
        onActiveChanged(isIn)
        if (!isIn && activity.lifecycle.currentState != Lifecycle.State.RESUMED) {
            // X 关闭悬浮窗：点窗回前台则不动；部分 ROM 不立即销毁 Activity，
            // 短暂延迟后仍未回前台即按非播放意图暂停，杜绝声音后台续播
            activity.lifecycleScope.launch {
                delay(VideoTiming.PIP_DISMISS_GRACE_MS.milliseconds)
                if (activity.lifecycle.currentState != Lifecycle.State.RESUMED) {
                    holder.onPauseRequested?.invoke()
                }
            }
        }
    }

    private fun refreshParams() {
        runSwallowingErrors {
            activity.setPictureInPictureParams(params(holder.isPlaying?.invoke() ?: true))
        }
    }

    /** 悬浮窗 params：源比例跟随视频真实宽高比；播暂图标按当前播放态选取 */
    private fun params(playing: Boolean): PictureInPictureParams {
        val [w, h] = aspectProvider()
        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(activity, R.drawable.ic_pip_rewind),
                "快退 15 秒", "快退 15 秒", broadcast(actPipRewind)),
            RemoteAction(
                Icon.createWithResource(
                    activity, if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play),
                "播放/暂停", "播放/暂停",
                broadcast(if (playing) actPipPause else actPipPlay)),
            RemoteAction(
                Icon.createWithResource(activity, R.drawable.ic_pip_forward),
                "快进 15 秒", "快进 15 秒", broadcast(actPipForward)),
        )
        return PictureInPictureParams.Builder()
            .setAspectRatio(if (w > 0 && h > 0) Rational(w, h) else Rational(16, 9))
            .setActions(actions)
            .build()
    }

    private fun broadcast(action: String): PendingIntent =
        PendingIntent.getBroadcast(
            activity, action.hashCode(),
            Intent(action).setPackage(activity.packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
}
