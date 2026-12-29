package github.zerorooot.nap511.ui.screen.auth

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import github.zerorooot.nap511.ui.screen.web.LoginWebViewScreen


@Composable
fun WebLoginCardSection(
    onLoginSuccess: (LoginCredential) -> Unit = {},
    onClick: () -> Unit
) {
    Dialog(
        onDismissRequest = { onClick.invoke() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, // 关键：禁用默认宽度限制，实现全屏
        )
    ) {
        val view = LocalView.current
        // 配置 Dialog 独立 Window 的系统栏属性
        DisposableEffect(view) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            //清除 Dialog 默认的变暗蒙层（解决状态栏和全屏内容整体发灰）
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            onDispose {}
        }

        LoginWebViewScreen(
            onCookieCaptured = { cookie ->
                onLoginSuccess(LoginCredential.Cookie(cookie))
            }
        ) {
            onClick.invoke()
        }
    }

}
