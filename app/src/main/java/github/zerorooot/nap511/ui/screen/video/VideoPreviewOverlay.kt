package github.zerorooot.nap511.ui.screen.video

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap

/**
 * seek 预览浮层：按拖拽比例水平跟随（夹取宽度内），显目标帧 + 目标时间。
 * 拖动开始即显示（抽帧未完成时以占位块+时间码反馈，帧到达后替换），
 * 避免快拖/短暂停场景下「预览不出现」的无反馈体验。
 */
@Composable
fun VideoPreviewOverlay(
    bitmap: Bitmap?,
    ratio: Float,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    if (ratio < 0f) return
    val thumbWidth = 160.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val travel = (maxWidth - thumbWidth).coerceAtLeast(0.dp)
        val left = (maxWidth * ratio - thumbWidth / 2).coerceIn(0.dp, travel)
        // modifier 只作用于外层约束盒；Column 仅偏移/定宽，避免二次垫边挤变形布局
        Column(
            modifier = Modifier
                .offset(x = left)
                .width(thumbWidth)
                .background(Color(0xCC000000), RoundedCornerShape(8.dp))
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
                // 抽帧中占位：固定高度暗块 + 加载指示，保持浮层尺寸稳定不跳动
                Box(
                    Modifier.fillMaxWidth().height(90.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            Text(
                text = formatTimeMs((ratio * durationMs).toLong()),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}
