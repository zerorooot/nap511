package github.zerorooot.nap511.ui.theme.expressive

import androidx.compose.material3.MotionScheme

/**
 * 全局动效 token：显式传入 MaterialExpressiveTheme，意图更显式。
 * minSdk 26 下 MotionScheme API 可用，无需降级判断。
 */
object ExpressiveMotion {
    val scheme: MotionScheme = MotionScheme.expressive()
}