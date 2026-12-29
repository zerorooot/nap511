package github.zerorooot.nap511.ui.screen.auth

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

        // 一次性门闩——115 登录页生命周期内多次请求监控 URL，原每次命中都触发完整登录校验
        //（N 次 checkLogin 往返 + N 次 Toast + 路由重置竞态）；Cookie 捕获只放行首次
        var cookieCaptured by remember { mutableStateOf(false) }
        LoginWebViewScreen(
            onCookieCaptured = { cookie ->
                if (!cookieCaptured) {
                    cookieCaptured = true
                    onLoginSuccess(LoginCredential.Cookie(cookie))
                }
            }
        ) {
            onClick.invoke()
        }
    }

}
