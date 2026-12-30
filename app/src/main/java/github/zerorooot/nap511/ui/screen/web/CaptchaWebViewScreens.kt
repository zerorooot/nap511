package github.zerorooot.nap511.ui.screen.web

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import android.webkit.CookieManager
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.LocalToastProvider

@Composable
fun LoginWebViewScreen(
    onCookieCaptured: ((String) -> Unit)? = null,
    onClick: () -> Unit
) {
    BaseWebViewScreen(
        topAppBarActionButtonOnClick = onClick,
        webViewClient = { loginWebViewClient(onCookieCaptured) },
        loadUrl = "https://115.com/"
    )
}

@Composable
fun CaptchaWebViewScreen(
    handleOfflineTask: () -> Unit, onNav: (String) -> Unit
) {
    val toastProvider = LocalToastProvider.current
    LaunchedEffect(Unit) {
        val cookieManager = CookieManager.getInstance()
        UserSessionManager.cookie.split(";").forEach { a ->
            cookieManager.setCookie("https://captchaapi.115.com", a)
            cookieManager.setCookie("https://webapi.115.com", a)
            cookieManager.setCookie("https://webapi.115.com/user/captcha", a)
        }
        cookieManager.flush()
    }
    BaseWebViewScreen(
        topAppBarActionButtonOnClick = {
            onNav.invoke("topAppBarActionButtonOnClick")
        },
        webViewClient = {
            captchaWebViewClient(it, toastProvider, handleOfflineTask) { select ->
                if (select) {
                    onNav.invoke("select")
                }
            }
        },
        loadUrl = "https://captchaapi.115.com/?ac=security_code&type=web&cb=Close911_" + System.currentTimeMillis()
    )

}

@Composable
fun CaptchaVideoWebViewScreen(
    showTopBarButton: Boolean = true,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    onNav: (String) -> Unit
) {
    val toastProvider = LocalToastProvider.current
    LaunchedEffect(Unit) {
        val cookieManager = CookieManager.getInstance()
        UserSessionManager.cookie.split(";").forEach { a ->
            cookieManager.setCookie("https://115vod.com/captchaapi/", a)
            cookieManager.setCookie("https://115vod.com/webapi/user/captcha", a)
        }
        cookieManager.flush()
    }

    BaseWebViewScreen(
        showTopBarButton = showTopBarButton,
        contentWindowInsets = contentWindowInsets,
        topAppBarActionButtonOnClick = {
            onNav.invoke("topAppBarActionButtonOnClick")
        },
        webViewClient = {
            captchaWebViewClient(it, toastProvider) { select ->
                if (select) {
                    onNav.invoke("select")
                }
            }
        },
        loadUrl = "https://115vod.com/captchaapi/?ac=security_code&client=web&type=web&ctype=web&cb=Close911_" + System.currentTimeMillis()
    )

}