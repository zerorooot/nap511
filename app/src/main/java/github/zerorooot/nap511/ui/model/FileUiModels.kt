package github.zerorooot.nap511.ui.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarOutline
import github.zerorooot.nap511.data.model.OrderType

/**
 * 文件类型相关 UI 模型——自 data.model.FileBean.kt 迁出：图标/可组合内容属 UI 语义，
 * data 层模型不再依赖 compose（ForceOpenType 与 InfoItem/InfoSection 原仅 UI 层消费）。
 */

/** 强制打开方式（图标与文案属 UI 语义） */
enum class ForceOpenType(
    val label: String,
    val icon: ImageVector
) {
    VIDEO("视频", Icons.Default.VideoFile),
    AUDIO("音频", Icons.Default.AudioFile),
    IMAGE("图像", Icons.Default.Image),
    TEXT("文本", Icons.Default.Description),
    WEB("网页", Icons.Default.Language),
    ARCHIVE("压缩", Icons.Default.FolderZip),
    TORRENT("种子", Icons.AutoMirrored.Filled.InsertDriveFile)
}

data class InfoSection(
    val title: String,
    val items: List<InfoItem>
)

data class InfoItem(
    val label: String,
    val value: String,
    val customContent: (@Composable () -> Unit)? = null
)
/**
 * OrderType 图标解析——自 data.model.FileBean.kt 的计算属性迁出（data 层不再依赖 Icons）。
 * OrderType 本体留 data.model（DefaultFileRepository 等数据层在用），仅图标解析归 UI。
 */
val OrderType.icon: ImageVector
    get() = when (this) {
        OrderType.NAME -> Icons.Default.SortByAlpha
        OrderType.SIZE -> Icons.Default.Storage
        OrderType.TYPE -> Icons.Default.Category
        OrderType.UPDATE -> Icons.Default.AccessTime
        OrderType.CREATE -> Icons.Default.CalendarToday
        OrderType.OPEN -> Icons.Default.History
        OrderType.STAR -> Icons.Default.StarOutline
        OrderType.VIDEO_DURATION -> Icons.Outlined.Schedule
        OrderType.STAR_FILE -> Icons.Outlined.StarOutline
    }
