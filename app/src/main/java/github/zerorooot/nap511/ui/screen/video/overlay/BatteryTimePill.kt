package github.zerorooot.nap511.ui.screen.video.overlay

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.milliseconds

/** 分钟级时间格式化（DateTimeFormatter 线程安全可复用，替代每秒新建 SimpleDateFormat） */
private val HH_MM_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")

/** 时间/电量胶囊文本：统一一档字号字重，两段信息读作一个整体标签而非零碎小字 */
private val PillTextSize = 12.sp
private val PillTextWeight = FontWeight.Medium

/**
 * 胶囊纵向内边距：9dp 让胶囊高约 34dp，向旁边 45dp 圆钮靠近一档。
 * 旧版 7dp（≈ 30dp）与圆钮高度差得太多，同一行里胶囊显得「缺了一块」。
 * **不**拉到 45dp：胶囊是「状态标签」而不是「操作按钮」，与圆钮同高反而抹掉分工。
 */
private val PillVerticalPadding = 9.dp

/** 时间/电量之间的分隔线：高度跟随文本档，透明度压到 0.3 不抢视觉 */
private val PillDividerHeight = 10.dp
private const val PillDividerAlpha = 0.3f

/**
 * 时间+电量胶囊（顶栏右侧）：与标题胶囊/圆形按钮同一套浮层语言，
 * 作为「状态标签」与旁边「操作按钮」分工；时间/电量统一一档字号字重与前景色，
 * 读起来是一个不可分割的整体；充电态用主题 primary、低电量（<20% 且未充电）柔红
 * （数据源同旧 MyGSYVideoPlayer:286-306）。
 *
 * 从 VideoControlsOverlay 抽出：它是自成一体的状态显示组件，
 * 与控制层排布无关，独立成文件后控制层只负责把它摆到该摆的位置。
 */
@Composable
internal fun BatteryTimePill(modifier: Modifier = Modifier) {
    val colors = videoOverlayColors
    val context = LocalContext.current
    var timeText by remember { mutableStateOf("") }
    var batteryText by remember { mutableStateOf("") }
    var charging by remember { mutableStateOf(false) }
    var lowBattery by remember { mutableStateOf(false) }
    // 时间实际每分钟才变：对齐分钟边界 tick（原每秒 sticky 广播读取 + 新建
    // SimpleDateFormat + 每秒重组，分钟级信息不配秒级刷新）
    LaunchedEffect(Unit) {
        while (true) {
            timeText = LocalTime.now().format(HH_MM_FORMATTER)
            val now = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000 - now % 60_000)
        }
    }
    // 电量 30s 轮询即可（充电状态与百分比变化远慢于分钟）
    LaunchedEffect(Unit) {
        while (true) {
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (status != null) {
                val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                charging = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                        BatteryManager.BATTERY_STATUS_CHARGING
                val pct = if (scale > 0) level * 100 / scale else 100
                batteryText = "$pct%"
                lowBattery = pct < 20
            }
            kotlinx.coroutines.delay(30_000.milliseconds)
        }
    }
    val batteryTint = when {
        charging -> MaterialTheme.colorScheme.primary
        lowBattery -> Color(0xFFEF9A9A)
        else -> colors.content
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(colors.controlContainer)
            .padding(horizontal = 12.dp, vertical = PillVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 时间/电量同档字号字重 + 同色前景，两者读作一个整体标签
        Text(
            timeText,
            color = colors.content,
            fontSize = PillTextSize,
            fontWeight = PillTextWeight,
        )
        // 时间/电量分组间的细弱分隔线（底上微亮，不抢视觉）
        Box(
            Modifier
                .width(1.dp)
                .height(PillDividerHeight)
                .background(colors.content.copy(alpha = PillDividerAlpha), CircleShape),
        )
        Icon(
            if (charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
            contentDescription = "电量",
            tint = batteryTint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            batteryText,
            color = colors.content,
            fontSize = PillTextSize,
            fontWeight = PillTextWeight,
        )
    }
}