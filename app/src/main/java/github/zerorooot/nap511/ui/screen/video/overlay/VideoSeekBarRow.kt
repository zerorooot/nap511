package github.zerorooot.nap511.ui.screen.video.overlay

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerController
import github.zerorooot.nap511.ui.player.seekpreview.VideoPreviewController
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.screen.video.foundation.formatTimeMs
import java.io.File

/**
 * 缓冲尺相对轨道中线的纵向偏移：轨道半高 + 一点呼吸间隙，让细线读作轨道的「下划线」
 * 而不是另一根独立的线。M3 的轨道高度是内部 token（改不了），此处只钉相对位置。
 */
private val BufferRulerOffsetY = 10.dp

/** 缓冲尺填充不透明度：比主轨道未填色（track = 20% 白）更实一档，但远于已播的纯白 */
private const val BufferRulerAlpha = 0.35f

/** 缓冲尺底轨不透明度：比主轨道未填色再淡一档，保证「贯穿的一根尺」而非断线 */
private const val BufferRulerTrackAlpha = 0.12f

/** 底栏行回调集合：交互复位与切集，由 VideoScreen 装配 */
class VideoSeekBarCallbacks(
    val onInteract: () -> Unit,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    /** 拖动中：目标时刻 + 相对拖起点的增量 + 总时长（与横滑共用 SeekFeedbackOverlay） */
    val onSeekPreview: (targetMs: Long, deltaMs: Long, durationMs: Long) -> Unit,
    /** 拖动结束：清除 seek 反馈 */
    val onSeekPreviewEnd: () -> Unit,
)

/**
 * 底栏行：播控三连 [PREV][PLAY_PAUSE][NEXT] + 时间 + Slider + 总时长；
 * 持有 preview controller 与 Slider 拖拽状态。
 */
@Composable
internal fun VideoSeekBarRow(
    controller: GSYPlayerController,
    urlProvider: () -> String,
    cacheDir: File,
    headersProvider: () -> Map<String, String>,
    seekPreviewEnabled: Boolean,
    state: VideoUiState,
    snap: com.shuyu.gsyvideoplayer.compose.native_.GSYPlayerSnapshot,
    callbacks: VideoSeekBarCallbacks,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    var previewFrame by remember { mutableStateOf<Bitmap?>(null) }
    var previewRatio by remember { mutableFloatStateOf(-1f) }
    var draggingRatio by remember { mutableFloatStateOf(-1f) }
    /** 本次拖动的起点比例：算「快进了多少」的基准 */
    var dragStartRatio by remember { mutableFloatStateOf(0f) }

    // provider 不捕获入参值——durationProvider 读 stateFlow，
    // urlProvider 为宿主委托 lambda（实时读，切集跟随）
    val preview = remember(controller, seekPreviewEnabled) {
        VideoPreviewController(
            urlProvider = urlProvider,
            durationProvider = { controller.stateFlow.value.duration },
            cacheDir = cacheDir,
            headerProvider = headersProvider,
            enabled = seekPreviewEnabled,
        )
    }
    LaunchedEffect(preview) {
        preview.onFrame = { previewFrame = it }
        // 新目标帧登记抽取即清旧帧：浮层切 loading 占位，杜绝旧图冒充新位置
        preview.onFrameLoading = { previewFrame = null }
        preview.onDragRatio = { previewRatio = it ?: -1f }
    }
    DisposableEffect(preview) { onDispose { preview.release() } }

    val durationMs = snap.duration.coerceAtLeast(0L)
    val livedProgress = if (durationMs > 0)
        (snap.currentPosition.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else 0f
    // 无上一集/下一集时直接隐藏按钮（不保留置灰态）
    val prevVisible = state.hasPrev && !state.isLoadingEpisode
    val nextVisible = state.hasNext && !state.isLoadingEpisode

    Box(modifier) {
        VideoPreviewOverlay(
            bitmap = previewFrame, ratio = previewRatio, durationMs = durationMs,
            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 56.dp),
        )
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // 底部留白略大于顶部：与系统手势条之间多一分呼吸感
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (prevVisible) {
                VideoControlButton(
                    Icons.Rounded.SkipPrevious, "上一集",
                    onClick = { callbacks.onPrev(); callbacks.onInteract() },
                    size = 40.dp,
                )
            }
            VideoControlButton(
                if (snap.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                "播放/暂停",
                onClick = { controller.togglePlayPause(); callbacks.onInteract() },
                size = 40.dp,
            )
            if (nextVisible) {
                VideoControlButton(
                    Icons.Rounded.SkipNext, "下一集",
                    onClick = { callbacks.onNext(); callbacks.onInteract() },
                    size = 40.dp,
                )
            }
            Text(
                formatTimeMs(snap.currentPosition), color = videoOverlayColors.content,
                // 时间码走 labelMedium + 等宽数字：与控件同属标签层级，
                // 且进度推进时数字不抖（旧版用主题默认 bodyLarge，偏大且跳动）
                style = MaterialTheme.typography.labelMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Box(Modifier.weight(1f)) {
                // 单色轨道：视频浮层是「压暗画面 + 白色前景」的反相语言，Slider 不吃
                // 主题 primary（那会是整个浮层唯一的彩色块，动态色下随壁纸变紫/蓝/绿）。
                // 色值全走 videoOverlayColors token，与圆钮/时间码同一套前景语言。
                val seekSliderColors = SliderDefaults.colors(
                    thumbColor = videoOverlayColors.content,
                    activeTrackColor = videoOverlayColors.content,
                    inactiveTrackColor = videoOverlayColors.track,
                )
                // 新版 Slider 以 SliderState 承载滑块位置（同 MusicPlayerComponents.PlaybackProgress 模式）：
                // 拖拽时先写回 state 再走 preview/交互回调；非拖拽态由播放器进度（快照 500ms tick）单向同步。
                val seekSliderState = rememberSliderState(value = livedProgress)
                LaunchedEffect(livedProgress, draggingRatio) {
                    if (draggingRatio < 0f) seekSliderState.value = livedProgress
                }
                val buffer = (snap.bufferPercent / 100f).coerceIn(0f, 1f)
                // 缓冲尺：贴在轨道正下方的细线，与轨道同宽（两者都是 fillMaxWidth）。
                // 旧版 align(BottomCenter) 把它甩到 Box 底部、离轨道约 20dp，读起来像一根
                // 游离的横线；现在紧贴轨道下缘成「轨道 + 缓冲尺」一组。
                // 保留一层极淡底轨：试过 trackColor = Transparent，结果细线断在缓冲位置、
                // 左端又与主轨道对齐，读起来像「主轨道的残缺延伸」而不是另一根尺。
                // 贯穿的底轨让它明确读作与轨道平行的第二根尺（粗轨=播放、细尺=缓冲）。
                LinearProgressIndicator(
                    progress = { buffer },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = BufferRulerOffsetY)
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(CircleShape),
                    color = videoOverlayColors.content.copy(alpha = BufferRulerAlpha),
                    trackColor = videoOverlayColors.content.copy(alpha = BufferRulerTrackAlpha),
                    strokeCap = StrokeCap.Round,
                    // M3 在轨道对比度低时会在末端强制画一颗「stop indicator」白点，
                    // 压在视频浮层上像个渲染瑕疵；进度语义由主轨道承担，去掉
                    drawStopIndicator = {},
                )
                Slider(
                    state = seekSliderState,
                    onValueChange = { v ->
                        // draggingRatio < 0 是「首次进入拖动」的唯一判定点：在此记拖起比例
                        if (draggingRatio < 0f) {
                            preview.onStartTracking()
                            dragStartRatio = v
                        }
                        draggingRatio = v
                        seekSliderState.value = v
                        preview.onProgressChanged(v)
                        // Slider 与横滑共用 seek 反馈（目标时刻 + 本次增量）
                        callbacks.onSeekPreview(
                            (v * durationMs).toLong(),
                            ((v - dragStartRatio) * durationMs).toLong(),
                            durationMs,
                        )
                        callbacks.onInteract()
                    },
                    onValueChangeFinished = {
                        val v = draggingRatio; draggingRatio = -1f
                        preview.onStopTracking()
                        callbacks.onSeekPreviewEnd()
                        if (v >= 0f) controller.seekTo((v * durationMs).toLong())
                    },
                    colors = seekSliderColors,
                    track = { sliderState ->
                        // 单色轨道 + 关掉末端 stop 点（同缓冲尺的理由）
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            colors = seekSliderColors,
                            drawStopIndicator = null,
                        )
                    },
                )
            }
            Text(
                formatTimeMs(durationMs), color = videoOverlayColors.contentMuted,
                style = MaterialTheme.typography.labelMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}
