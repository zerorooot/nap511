package github.zerorooot.nap511.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import github.zerorooot.nap511.ui.theme.expressive.ExpressiveTheme

/**
 * 主题入口：委托 ExpressiveTheme，保留参数转换层。
 * 入口签名不变（含默认参数），MainActivity 及各 Preview 调用点零改动。
 */
@Composable
fun Nap511Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    ExpressiveTheme(
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        content = content,
    )
}