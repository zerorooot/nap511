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
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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
        Text(
            formatSpeed(speed),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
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
            FilledTonalIconButton(onClick = { onSpeed(quantizeSpeed(speed - 0.05f)) }) {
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
            )
            FilledTonalIconButton(onClick = { onSpeed(quantizeSpeed(speed + 0.05f)) }) {
                Icon(Icons.Rounded.Add, "加速")
            }
        }
        // 预设倍速：FilterChip 自带按压/选中态与无障碍语义
        val chipShapes = rememberChipShapes()
        FlowRow(
            Modifier.fillMaxWidth(),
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