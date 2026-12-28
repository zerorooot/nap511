package github.zerorooot.nap511.ui.screen.video.overlay

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 视频页可执行动作：图标与无障碍标签的唯一事实源。
 *
 * 从 VideoControlsOverlay 抽出：动作定义属于「是什么」，
 * 排布与渲染属于「怎么显示」，两者分离后控制层只负责排布。
 */
enum class VideoAction(val icon: ImageVector, val label: String) {
    ROTATE_SCREEN(Icons.Rounded.ScreenRotation, "旋转屏幕"),
    SPEED(Icons.Rounded.Speed, "倍速"),
    REPEAT(Icons.Rounded.Repeat, "循环模式"),
    ASPECT(Icons.Rounded.AspectRatio, "画面比例"),
    PIP(Icons.Rounded.PictureInPictureAlt, "画中画");

    companion object {
        /** 横屏底栏左组 */
        val BOTTOM_LEFT = listOf(ROTATE_SCREEN, SPEED, REPEAT)

        /** 横屏底栏右组 */
        val BOTTOM_RIGHT = listOf(ASPECT, PIP)

        /** 竖屏底栏顺序：高频动作在前，实用组（加星/删除等）由控制层追加在后 */
        val PORTRAIT_ORDER = listOf(
            ROTATE_SCREEN, SPEED, REPEAT, ASPECT, PIP,
        )
    }
}

/** 控制层回调集合（VideoScreen 装配，Overlay 内 when 直分发） */
class VideoControlCallbacks(
    val onBack: () -> Unit,
    val onStar: () -> Unit,
    val onDiscard: () -> Unit,
    val onExternal: () -> Unit,
    val onSubtitle: () -> Unit,
    val onMore: () -> Unit,
    val onLock: () -> Unit,
    val onAction: (VideoAction) -> Unit,
)