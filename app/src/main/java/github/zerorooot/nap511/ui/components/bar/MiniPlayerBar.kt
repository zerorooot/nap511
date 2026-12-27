@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package github.zerorooot.nap511.ui.components.bar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.ui.viewmodel.AudioViewModel

/**
 * 有状态版本：直接绑定 MusicViewModel，供 Scaffold bottomBar 使用
 */
@Composable
fun MiniPlayerBar(
    audioViewModel: AudioViewModel, modifier: Modifier = Modifier, musicOnClick: () -> Unit
) {
    val playbackState = audioViewModel.uiState.playback
    val fileBean = playbackState.currentMusic ?: return

    val onClickEvent: ((String) -> Unit) = {
        when (it) {
            "onSeekStart" -> audioViewModel.onSeekStart()
            "onSeekEnd" -> audioViewModel.onSeekEnd()
            "onTogglePlay" -> audioViewModel.togglePlayPause()
            "onClose" -> audioViewModel.stopAudioAndService()
            "onRewind" -> audioViewModel.onRewind()
            "onFastForward" -> audioViewModel.onFastForward()
        }
    }

    MiniPlayerBarContent(
        fileBean = fileBean,
        isPlaying = playbackState.isPlaying,
        isLoading = playbackState.isLoading,
        progress = playbackState.displayProgress,
        isUserSeeking = playbackState.isUserSeeking,
        positionText = playbackState.currentPositionText,
        onSeekChange = { audioViewModel.onSeekChange(it) },
        modifier = modifier,
        musicOnClick = musicOnClick,
        onClickEvent = onClickEvent
    )
}

/**
 * 纯 UI 渲染版本（无状态），方便 Preview 预览和单元测试
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayerBarContent(
    fileBean: FileBean,
    isPlaying: Boolean,
    isLoading: Boolean,
    progress: Float,
    isUserSeeking: Boolean,
    positionText: String,
    onSeekChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    musicOnClick: () -> Unit,
    onClickEvent: (String) -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(), tonalElevation = 6.dp, shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. 顶部进度条 / 拖动快进快退条
            // 新版 Slider 以 SliderState 承载滑块位置（同 MusicPlayerComponents.PlaybackProgress 模式）：
            // 用户拖拽时先写回 state 再回调 onSeekChange；非拖拽状态下由播放器进度单向同步滑块位置。
            val seekSliderState = rememberSliderState(value = progress.coerceIn(0f, 1f))
            LaunchedEffect(progress, isUserSeeking) {
                if (!isUserSeeking) seekSliderState.value = progress.coerceIn(0f, 1f)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!isUserSeeking) {
                    // M3E 迁移豁免：3dp 微进度条作为 Slider 拖动条的视觉层，Wavy 需要 10dp 容器高度
                    // （WaveHeight token），会裁切波形且与 Slider 滑块/轨道视觉冲突，保持平直条。
                    // 见 docs/m3-expressive-migration-plan.md
                    if (isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }

                Slider(
                    state = seekSliderState,
                    onValueChange = {
                        if (!isUserSeeking) {
                            onClickEvent.invoke("onSeekStart")
                        }
                        seekSliderState.value = it
                        onSeekChange(it)
                    },
                    onValueChangeFinished = {
                        onClickEvent.invoke("onSeekEnd")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                    colors = if (isUserSeeking) {
                        SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        SliderDefaults.colors(
                            thumbColor = androidx.compose.ui.graphics.Color.Transparent,
                            activeTrackColor = androidx.compose.ui.graphics.Color.Transparent,
                            inactiveTrackColor = androidx.compose.ui.graphics.Color.Transparent
                        )
                    }
                )
            }

            // 2. 播放器主体控制区域
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = {
                            musicOnClick.invoke()
                        }), verticalAlignment = Alignment.CenterVertically
                ) {
                    // 音频图标
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = "Music",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    // 曲目名称与时间点
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = fileBean.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isLoading) "正在加载音频..." else positionText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // 快退
                IconButton(onClick = { onClickEvent.invoke("onRewind") }) {
                    Icon(
                        Icons.Default.FastRewind,
                        contentDescription = "onRewind",
                        modifier = Modifier.size(24.dp)
                    )
                }
                // 播放 / 暂停 / Loading 状态切换
                if (isLoading) {
                    LoadingIndicator(
                        modifier = Modifier
                            .padding(12.dp)
                            .size(24.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    IconButton(onClick = { onClickEvent.invoke("onTogglePlay") }) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                // 快进
                IconButton(onClick = { onClickEvent.invoke("onFastForward") }) {
                    Icon(
                        Icons.Default.FastForward,
                        contentDescription = "onFastForward",
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                // 关闭播放器
                IconButton(onClick = { onClickEvent.invoke("onClose") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}