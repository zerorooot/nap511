package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** 徽标字号/行高：显式钉死，不依赖主题默认文本样式的行高 */
private val BadgeTextSize = 9.sp
private val BadgeLineHeight = 10.sp

/**
 * 徽标相对圆钮右上沿的**水平**外溢量。
 *
 * 只外溢水平方向、**不得**给负的 y：竖屏那排按钮挂在 `horizontalScroll` 容器里，
 * 容器高度等于按钮高度，向上溢出会被容器边界直接裁掉（横屏那排同理）。
 * 正值也只在 12dp 的容器内边距范围内安全。
 */
private val BadgeOverhangX = 3.dp

/**
 * 视频浮层通用圆钮：所有压在画面上的圆形操作按钮的统一外观。
 *
 * 从 public 收窄为 internal：它是 overlay 层的内部实现细节，
 * 只服务本层组件（控制层、底栏、解锁按钮），不对外暴露。
 *
 * 依赖 [videoOverlayColors]，须在 [VideoOverlayTheme.Colors] 内使用。
 *
 * **徽标走右上角外挂，不塞进圆内**：旧版把「图标 + 徽标小字」放进同一个 Column
 * 再整体居中，加了徽标就把图标往上顶（实测有徽标的按钮图标比无徽标的低 13px），
 * 一排按钮的图标不在同一条水平线上；中文两字徽标（「单集」「填充」）还会贴到圆边。
 * 现在圆内只放图标且恒定居中，徽标浮在右上沿——图标基线齐平，徽标也不挤压。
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
    Box(modifier) {
        // 固定尺寸 Box + clip：IconButton 默认最小触控 48dp 会溢出槽位
        // 造成相邻圆交叉，clip 后溢出内容被裁掉，圆面恒等于 size。
        // 深色描边（controlBorder）给圆一个不依赖自身亮度的轮廓：亮画面上
        // 白色半透明底几乎不可见，描边保住可辨边界；暗画面上描边自身不可见。
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    if (enabled) colors.controlContainer else colors.controlContainerDisabled
                )
                .border(1.dp, colors.controlBorder, CircleShape),
        ) {
            IconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.matchParentSize(),
            ) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = if (enabled) colors.content else colors.contentDisabled,
                )
            }
        }
        // 徽标：深底保证亮画面（雪景/白墙）上仍可读，**不可**换成与圆底同色系的浅色；
        // 再加一圈极淡描边把它与圆钮底缝合，消掉「深色块浮在浅灰圆上」的贴纸感
        //（两个色值走 badgeContainer / badgeBorder token，见 VideoOverlayColors KDoc）
        if (badge != null) {
            val badgeShape = RoundedCornerShape(percent = 50)
            Text(
                badge,
                color = colors.content,
                fontSize = BadgeTextSize,
                lineHeight = BadgeLineHeight,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = BadgeOverhangX)
                    .clip(badgeShape)
                    .background(colors.badgeContainer)
                    .border(1.dp, colors.badgeBorder, badgeShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}