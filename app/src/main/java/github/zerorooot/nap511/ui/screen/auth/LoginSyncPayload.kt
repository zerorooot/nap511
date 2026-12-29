package github.zerorooot.nap511.ui.screen.auth

import github.zerorooot.nap511.data.model.sync.SyncPayload
import github.zerorooot.nap511.platform.ToastProvider

/**
 * 局域网同步载荷分发到登录界面 (LoginScreen)
 * 若接收到的是应用配置（包含凭据与全部配置），以 ConfigFile 方式导入登录；
 * 若接收到的是纯账号凭据，以 Cookie 方式发起鉴权登录。
 */
fun handleLoginSyncPayload(
    payload: SyncPayload,
    toastProvider: ToastProvider? = null,
    onSuccessLogin: (LoginCredential) -> Unit
) {
    val cookie = payload.cookie
    val configJson = payload.configJson

    when {
        // 模式 2（应用设置）：完整包含凭证与全部配置，以 ConfigFile 方式导入，一次性完成配置更新与登录鉴权
        !configJson.isNullOrBlank() -> {
            if (cookie.isNullOrBlank()) {
                toastProvider?.showToast("同步的配置中未包含登录凭据，请重新发起包含有效账号的同步")
            } else {
                onSuccessLogin(LoginCredential.ConfigFile(configJson))
            }
        }
        // 模式 1（仅账号凭据）：以单 Cookie 凭据发起登录鉴权
        !cookie.isNullOrBlank() -> {
            onSuccessLogin(LoginCredential.Cookie(cookie))
        }

        else -> {
            toastProvider?.showToast("同步数据为空")
        }
    }
}
