package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.screen.video.foundation.formatSpeed

/** 倍速：大字当前值 + 滑杆（± 微调）+ 预设 chips */
@Composable
internal fun SpeedSheetBody(speed: Float, onSpeed: (Float) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SheetTitle("播放速度")
        // 读数降一档：旧版 displaySmall(57sp)+Bold 比标题「播放速度」大三倍，
        // 一个 Sheet 的焦点不该大到压过容器。颜色仍走 primary（Sheet 是标准 M3
        // 页面，彩色合规，与视频浮层的反相单色语言是两套语境）。
        Text(
            formatSpeed(speed),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.headlineMedium,
        )
        // 新版 Slider 以 SliderState 承载滑块位置：拖动时先写回 state 再回调；
        // 预设 chips/± 按钮等外部变更经 LaunchedEffect 单向同步滑块位置。
        val sliderState = rememberSliderState(value = speed, trackRange = SPEED_MIN..SPEED_MAX)
        LaunchedEffect(speed) { sliderState.value = speed }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 微调钮用素 IconButton：旧版 FilledTonalIconButton 是 56dp 实心大圆，
            // 两个大灰圆夹一条细滑杆，比例倒挂——按钮比滑杆还抢眼
            IconButton(onClick = { onSpeed(quantizeSpeed(speed - 0.05f)) }) {
                Icon(Icons.Rounded.Remove, "减速")
            }
            Slider(
                state = sliderState,
                onValueChange = { v ->
                    val quantized = quantizeSpeed(v)
                    sliderState.value = quantized
                    onSpeed(quantized)
                },
                modifier = Modifier.weight(1f),
                // 配色沿用主题（Sheet 是标准 M3 页面，primary 合规），只关掉轨道末端
                // 那颗 M3 强制画的 stop indicator：轨道与 surfaceContainerHigh 对比度低时
                // 它会冒出来，在滑杆右端像个渲染瑕疵
                track = { st ->
                    SliderDefaults.Track(sliderState = st, drawStopIndicator = null)
                },
            )
            IconButton(onClick = { onSpeed(quantizeSpeed(speed + 0.05f)) }) {
                Icon(Icons.Rounded.Add, "加速")
            }
        }
        // 预设倍速：FilterChip 自带按压/选中态与无障碍语义
        val chipShapes = rememberChipShapes()
        FlowRow(
            Modifier.fillMaxWidth(),
            // chip 群居中（与字幕 Sheet 的三处 chip 群同一规则：**chip 群居中、
            // 文字标签左对齐**）。本面板主轴本就居中（读数居中、滑杆满宽），
            // chip 群跟着居中才不打架。必须 fillMaxWidth，否则 wrap 内容宽时居中无效果。
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SPEED_PRESETS.forEach { v ->
                FilterChip(
                    selected = speed == v,
                    onClick = { onSpeed(v) },
                    shapes = chipShapes,
                    label = { Text(formatSpeed(v)) },
                )
            }
        }
    }
}