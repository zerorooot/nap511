package github.zerorooot.nap511.ui.screen.auth



sealed interface LoginCredential {
    // 2. Cookie 登录 (无论是网页捕获还是手动粘贴)
    data class Cookie(
        val cookieString: String
    ) : LoginCredential

    // 3. 配置文件导入登录
    data class ConfigFile(
        val rawJson: String
    ) : LoginCredential
}
