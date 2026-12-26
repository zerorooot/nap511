package github.zerorooot.nap511.ui.components.item

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 文件屏悬浮操作区（M3E 混合模式）。
 *
 * - 常态：普通 [FloatingActionButton]（新建文件夹，56dp baseline 尺寸，与迁移前一致）。
 * - 剪切态：无 FAB 的 [VerticalFloatingToolbar] 药丸容器（SurfaceContainer tonal 底色），
 *   显示「取消剪切 / 粘贴」两个动作，Add 消失——完整保留迁移前的模式切换语义。
 * - 不采用「带 FAB 的 FloatingToolbar」契约：其 FAB 为主操作锚点恒在场（且收起态为 80dp
 *   medium 尺寸），与剪切模式语义不符，经用户审核否决。
 * - 整体仍承载于 Scaffold 的 floatingActionButton slot，
 *   用户设置 fabPosition（Start/Center/End/EndOverlay）的位置映射保持不变。
 */
@Composable
fun FileScreenFab(
    isCutState: Boolean,
    visible: Boolean,
    onCancelCut: () -> Unit,
    onCutPaste: () -> Unit,
    onAddFolder: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = motion.fastSpatialSpec()
        ) +
                scaleIn(animationSpec = motion.fastSpatialSpec()) +
                fadeIn(animationSpec = motion.fastEffectsSpec()),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = motion.fastSpatialSpec()
        ) +
                scaleOut(animationSpec = motion.fastSpatialSpec()) +
                fadeOut(animationSpec = motion.fastEffectsSpec())
    ) {
        AnimatedContent(
            targetState = isCutState,
            transitionSpec = {
                fadeIn(animationSpec = motion.fastEffectsSpec()) togetherWith
                        fadeOut(animationSpec = motion.fastEffectsSpec())
            },
            label = "FabAnimation",
        ) { isCut ->
            if (isCut) {
                Column {
                    FloatingActionButton(onClick = onCancelCut) {
                        Icon(Icons.Filled.Close, contentDescription = "取消剪切")
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    FloatingActionButton(onClick = onCutPaste) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "粘贴")
                    }
                }
            } else {
                FloatingActionButton(onClick = onAddFolder) {
                    Icon(Icons.Filled.Add, contentDescription = "新建文件夹")
                }
            }
        }
    }
}