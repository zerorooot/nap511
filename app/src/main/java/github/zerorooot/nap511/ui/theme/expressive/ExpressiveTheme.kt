package github.zerorooot.nap511.ui.theme.expressive

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Expressive 主题组装：MaterialExpressiveTheme + dynamicColor 分支 + 深浅 fallback。
 *
 * - 动态色（Android 12+）：仅替换 colorScheme，Motion/Shapes/Typography 仍由 Expressive 接管。
 * - 浅色：expressiveLightColorScheme()；深色：标准 darkColorScheme()（1.5.0 无 expressiveDarkColorScheme，有意不对称）。
 */
@Composable
fun ExpressiveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = ExpressiveMotion.scheme,
        content = content,
    )
}