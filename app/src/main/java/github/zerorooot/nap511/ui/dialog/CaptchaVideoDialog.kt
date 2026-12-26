package github.zerorooot.nap511.ui.dialog

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import github.zerorooot.nap511.ui.screen.web.CaptchaVideoWebViewScreen
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 视频 115 账号安全验证码内容视图
 *
 * 1. 顶部提供“115 账号安全验证”标题与标准关闭按钮；
 * 2. 隐藏原 Web 页面内的侧边栏抽屉菜单图标；
 * 3. 横屏（Landscape）模式下自动限制比例 (55% 宽, 85% 高) 及最大宽度 520dp，规避横屏畸变；
 * 4. 竖屏模式下使用 92% 宽度、70% 高度；
 *
 * @param onDismiss 用户点击关闭按钮时的回调（验证取消/失败）
 * @param onSuccess 验证码通过时的回调（验证成功）
 */
@Composable
fun CaptchaVideoContent(
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    Card(
        modifier = Modifier
            .fillMaxWidth(if (isLandscape) 0.55f else 0.92f)
            .fillMaxHeight(if (isLandscape) 0.85f else 0.70f)
            .widthIn(max = 520.dp)
            .clip(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部清晰标题栏：标题 + 右上角关闭按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "115 账号安全验证",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭验证弹窗",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 嵌入验证码 WebView 页面（隐藏原 TopBar 抽屉图标）
            CaptchaVideoWebViewScreen(
                showTopBarButton = false,
                //弹窗嵌入时不吸收系统 safeInsets
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { action ->
                when (action) {
                    "select" -> onSuccess()
                    else -> onDismiss()
                }
            }
        }
    }
}

/**
 * 视频验证码弹窗状态持有者（镜像 PlayerPickerHolder 模式）+ 结果驱动：
 * 弹窗显隐经此 holder 桥接；验证结果（true=通过 / false=取消）经一次性回调槽
 * 回传调用方，支撑两类消费：
 * ① 播放中风控（VideoActivity.showCaptchaDialog）：外层守卫「已显即忽略」，
 *    回调体承担重播/退页；
 * ② 外跳 911 桥接：[awaitVerification] 挂起等结论，「已显回 false」= 本次
 *    外跳请求视为取消而静默中止。
 */
class CaptchaHolder {
    val show = mutableStateOf(false)

    /** 本次弹窗的一次性结果回调：true=验证通过 / false=取消；消费后即清空。
     *  Main 线程写、WebView 后台线程读清，@Volatile 保证可见性 */
    @Volatile
    private var pendingResult: ((Boolean) -> Unit)? = null

    /** 弹窗展示。已有弹窗在显时直接回传 false（本次请求视为取消），绝不覆写结果槽。
     *  注意：播放中流程（VideoActivity.showCaptchaDialog）必须在调用本方法前自行做
     *  「已显即忽略」守卫——本方法的「回 false」语义只服务外跳桥接，
     *  播放中若走到这里会被当成「取消」而退页，勿删外层守卫 */
    fun showCaptcha(onResult: (Boolean) -> Unit) {
        if (show.value) {
            onResult(false)
            return
        }
        pendingResult = onResult
        show.value = true
    }

    /** 宿主关闭时调用：先取走并清空槽再回调，保证单次消费 */
    internal fun resolve(success: Boolean) {
        val cb = pendingResult
        pendingResult = null
        show.value = false
        cb?.invoke(success)
    }
}

/** 弹窗一次性结果桥接：挂起等待验证结论，宿主协程取消时兜底清槽关窗。
 *  FileScreen 与 VideoActivity 外跳路径共用 */
suspend fun CaptchaHolder.awaitVerification(): Boolean =
    suspendCancellableCoroutine { cont ->
        showCaptcha { success -> if (cont.isActive) cont.resumeWith(Result.success(success)) }
        cont.invokeOnCancellation { resolve(false) }
    }

/**
 * 视频验证码弹窗宿主（镜像 PlayerPickerHost 模式）：零尺寸 ComposeView 承载组合
 * （activity_video.xml 的 captcha_host），Dialog 窗口由 androidx.compose.ui.window.Dialog
 * 内部承载，宿主侧仅一行 setContent、零清理代码——Activity 销毁时组合自动 dispose * Dialog 窗口随之关闭（替代旧式手工 Dialog 的 onDestroy dismiss）。
 *
 * 相比旧式手工 Dialog 壳（Theme_Translucent_NoTitleBar + ComposeView 手工绑定
 * ViewTreeOwner ×3 + decorView 再绑 ×3）：ComposeView 位于 Activity ViewTree 内 * ViewTreeOwner 自动解析；全屏 scrim 与 LanSyncReceiverDialog 同款
 * （usePlatformDefaultWidth=false + fillMaxSize）。返回键/外部点击经 onDismissRequest
 * 回传，与旧壳 setOnCancelListener 行为一致。
 */
@Composable
fun CaptchaVideoDialogHost(holder: CaptchaHolder) {
    if (!holder.show.value) return
    Dialog(
        onDismissRequest = { holder.resolve(false) },
        properties = DialogProperties(
            // 全屏 scrim：宽度铺满，高度随 fillMaxSize 内容撑满（同 LanSyncReceiverDialog）
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            CaptchaVideoContent(
                onDismiss = { holder.resolve(false) },
                onSuccess = { holder.resolve(true) }
            )
        }
    }
}
