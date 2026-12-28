package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 视频浮层通用圆钮：所有压在画面上的圆形操作按钮的统一外观。
 *
 * 从 public 收窄为 internal：它是 overlay 层的内部实现细节，
 * 只服务本层组件（控制层、底栏、解锁按钮），不对外暴露。
 *
 * 依赖 [videoOverlayColors]，须在 [VideoOverlayTheme.Colors] 内使用。
 */
@Composable
internal fun VideoControlButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 45.dp,
    badge: String? = null,
) {
    val colors = videoOverlayColors
    // 固定尺寸 Box + clip：IconButton 默认最小触控 48dp 会溢出槽位
    // 造成相邻圆交叉，clip 后溢出内容被裁掉，圆面恒等于 size
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (enabled) colors.controlContainer else colors.controlContainerDisabled
            ),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.matchParentSize(),
        ) {
            val tint = if (enabled) colors.content else colors.contentDisabled
            if (badge == null) {
                Icon(icon, contentDescription = label, tint = tint)
            } else {
                // 图标下方徽标小字（倍速等当前值，参考 Mpv-infinity 图标旁显值）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    // lineHeight 显式钉死：不依赖主题默认文本样式的行高，避免图标与小字被撑开
                    Text(badge, color = tint, fontSize = 9.sp, lineHeight = 10.sp)
                }
            }
        }
    }
}