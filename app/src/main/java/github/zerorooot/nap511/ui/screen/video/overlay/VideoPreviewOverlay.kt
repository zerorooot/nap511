package github.zerorooot.nap511.ui.screen.video.overlay

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import github.zerorooot.nap511.ui.screen.video.foundation.formatTimeMs

/**
 * 预览卡圆角：18dp。
 *
 * **不**跟随其它浮层用 `CircleShape`：`CircleShape` = `RoundedCornerShape(percent = 50)`，
 * 半径按最短边折算，seek 胶囊（200×~50）得到的是标准药丸形，但本卡近方形（160×~114）
 * 会得到 ≈28dp 的大圆角，缩略图看着像一团圆块。18dp 既比旧版 12dp 更贴合浮层的
 * 「大圆角」语言，又保住矩形的可辨识轮廓。
 */
private val PreviewCardCorner = 18.dp

/**
 * seek 预览浮层：按拖拽比例水平跟随（夹取宽度内），显目标帧 + 目标时间。
 * 拖动开始即显示（抽帧未完成时以占位块+时间码反馈，帧到达后替换），
 * 避免快拖/短暂停场景下「预览不出现」的无反馈体验。
 */
@Composable
internal fun VideoPreviewOverlay(
    bitmap: Bitmap?,
    ratio: Float,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    if (ratio < 0f) return
    val colors = videoOverlayColors
    val thumbWidth = 160.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val travel = (maxWidth - thumbWidth).coerceAtLeast(0.dp)
        val left = (maxWidth * ratio - thumbWidth / 2).coerceIn(0.dp, travel)
        // modifier 只作用于外层约束盒；Column 仅偏移/定宽，避免二次垫边挤变形布局
        Column(
            modifier = Modifier
                .offset(x = left)
                .width(thumbWidth)
                // 与手势/seek 浮层同一套 token：容器取 gestureContainer，
                // 不再单点硬编码 0xCC000000（旧值与 seek 胶囊不同底，同屏两套黑）
                .background(colors.gestureContainer, RoundedCornerShape(PreviewCardCorner))
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().height(90.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                // 抽帧中占位：固定高度暗块 + 「环里套图」指示，保持浮层尺寸稳定不跳动。
                // 旧版只有一颗 22dp 细圆环浮在纯黑块中央：既读不出「这是在加载预览图」，
                // 静态看还像一个小逗号。环套图把「加载中」与「加载什么」一次说清。
                Box(
                    Modifier.fillMaxWidth().height(90.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colors.contentMuted,
                        modifier = Modifier.size(34.dp),
                        strokeWidth = 2.dp,
                    )
                    Icon(
                        Icons.Rounded.Image,
                        contentDescription = null,
                        tint = colors.content,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = formatTimeMs((ratio * durationMs).toLong()),
                color = colors.content,
                // 时间码 labelMedium + 等宽数字：跟随手指时数字不抖
                style = MaterialTheme.typography.labelMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}
