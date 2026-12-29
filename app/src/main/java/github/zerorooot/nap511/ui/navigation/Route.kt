package github.zerorooot.nap511.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

// 导航配置项辅助类
data class DrawerMenuItem(val iconVector: ImageVector, val label: String, val route: Route)

sealed interface Route : NavKey {
    /** 路由固有默认系统栏可见性，默认 true；大图/沉浸等特定页面可按需重写为 false */
    val defaultSystemBarsVisible: Boolean get() = true

    // 抽屉导航页面
    @Serializable
    data object Login : Route

    @Serializable
    data object MyFile : Route

    @Serializable
    data object OfflineDownload : Route

    @Serializable
    data object OfflineList : Route

    @Serializable
    /** NavKey 轻量化：仅携带 infoHash，任务详情从 VM 按 hash 读取（整对象入栈会随序列化膨胀且易陈旧） */
    data class OfflineFileInfoDialog(val infoHash: String) : Route


    @Serializable
    data object RecycleBin : Route

    @Serializable
    data object AdvancedSettings : Route

    @Serializable
    data object Terminal : Route

    @Serializable
    data object LogScreen : Route

    @Serializable
    data object Photo : Route {
        override val defaultSystemBarsVisible: Boolean get() = false
    }

    @Serializable
    data object WebScreen : Route

    @Serializable
    data object ExitApp : Route

    @Serializable
    data object VerifyMagnetLinkAccount : Route

    @Serializable
    data object VerifyVideoAccount : Route


    @Serializable
    data object RepeatFile : Route

    @Serializable
    data class TxtReader(val title: String = "文本阅读") : Route

    @Serializable
    data object MusicDetail : Route

    @Serializable
    data class HtmlWebViewScreen(val title: String = "网页") : Route

    @Serializable
    data object AboutApp : Route

    @Serializable
    data object OpenSourceLicense : Route

    @Serializable
    data object Disclaimer : Route
}

// 定义导航事件
sealed interface NavEvent {
    data class NavigateToScreen(val route: Route) : NavEvent
}
