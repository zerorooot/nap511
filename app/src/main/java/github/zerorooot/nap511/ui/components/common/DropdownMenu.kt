package github.zerorooot.nap511.ui.components.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.ui.components.bar.TopBarAction

interface AppBarAction {
    val label: String
    val icon: ImageVector
    val isDestructive: Boolean
}

enum class MenuItemAction(
    override val label: String,
    override val icon: ImageVector,
    override val isDestructive: Boolean = false
) : AppBarAction {
    // 文件列表菜单项
    CUT_FILE("剪切文件", Icons.Outlined.ContentCut),
    RENAME_FILE("重新命名", Icons.Outlined.Edit),
    FILE_INFO("文件信息", Icons.Outlined.Info),
    OFFLINE_CID("设为离线", Icons.Outlined.DownloadForOffline),
    UNZIP_FILE("解压文件", Icons.Outlined.FolderZip),
    FORCE_OPEN("强行打开", Icons.AutoMirrored.Outlined.OpenInNew),
    ARIA2_DOWNLOAD("Aria2下载", Icons.Outlined.Download),
    DELETE_FILE("删除文件", Icons.Outlined.Delete, isDestructive = true),
    // 仅视频/音频文件渲染：调起已安装的第三方播放器播放
    EXTERNAL_PLAY("外部播放", Icons.Outlined.PlayCircle),

    // 回收站菜单项
    RESTORE_FILE("还原文件", Icons.Outlined.Restore),

    // 离线任务菜单项
    COPY_LINK("复制链接", Icons.Outlined.ContentCopy),

    // 文件页顶栏菜单项
    GALLERY_MODE("瀑布视图", Icons.Outlined.Image),
    STAR_FILE_SCREEN("星标文件", Icons.Outlined.StarOutline),
    // 随机点开当前列表中任意一个可播放视频，连播队列仍保持列表原始顺序
    RANDOM_PLAY("随机播放", Icons.Outlined.Shuffle),
    REFRESH_FILES("强制刷新", Icons.Outlined.Refresh),
    TOP_FILE("文件置顶", Icons.Outlined.PushPin),
    UN_TOP_FILE("取消置顶", Icons.Filled.PushPin),

    STAR_FILE("文件标星", Icons.Outlined.StarOutline),
    UN_STAR_FILE("取消标星", Icons.Filled.Star),

    // 离线页顶栏菜单项
    COPY_PAGE_LINK("复制本页链接", Icons.Outlined.ContentCopy),
    CLEAR_COMPLETED("清空完成链接", Icons.Outlined.DoneAll),
    CLEAR_FAILED("清空失败链接", Icons.Outlined.Cancel, isDestructive = true),
    REFRESH_OFFLINE_FILES("强制刷新页面", Icons.Outlined.Refresh),

    // 日志页顶栏菜单项
    SCROLL_TOP("滚动顶部", Icons.Outlined.VerticalAlignTop),
    SCROLL_BOTTOM("滚动底部", Icons.Outlined.VerticalAlignBottom),
    EXPORT_LOG("导出日志", Icons.Outlined.Share),
    REFRESH_LOG("刷新日志", Icons.Outlined.Refresh),
    CLEAR_LOG("清空日志", Icons.Outlined.DeleteSweep, isDestructive = true),

    // 查重页顶栏菜单项
    START_DEDUP("开始查重", Icons.Outlined.FindInPage),
    ONE_KEY_DEDUP("一键去重", Icons.Outlined.AutoFixHigh),
    DELETE_EMPTY_FILES("删空文件", Icons.Outlined.Delete, isDestructive = true),

    // WebView 顶栏菜单项
    REFRESH_PAGE("页面刷新", Icons.Outlined.Refresh),
    SEARCH_IN_PAGE("页内查找", Icons.Outlined.FindInPage),
    SHARE_LINK("分享链接", Icons.Outlined.Share),
    CHANGE_ENCODING("修改编码", Icons.Outlined.Translate)
}

@Composable
private fun <T : AppBarAction> MyDropdownMenu(
    listItems: List<T>,
    modifier: Modifier,
    icon: @Composable () -> Unit,
    onClick: (T, Int) -> Unit
) {
    var expanded by remember {
        mutableStateOf(false)
    }

    Box(
        modifier = modifier
    ) {
        IconButton(
            content = icon,
            onClick = {
                expanded = true
            }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
            },
            shape = MaterialTheme.shapes.medium
        ) {
            listItems.forEachIndexed { itemIndex, item ->
                val isDelete = item.isDestructive || item.label.contains("删除")
                if (isDelete && itemIndex > 0) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                }
                DropdownMenuItem(
                    onClick = {
                        onClick.invoke(item, itemIndex)
                        expanded = false
                    },
                    text = {
                        Text(
                            text = item.label,
                            color = if (isDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (isDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun FileMoreMenu(
    isPinned: Boolean = false,
    isStar: Boolean = false,
    isZip: Boolean = false,
    isVideo: Boolean = false,
    isAudio: Boolean = false,
    onClick: (MenuItemAction, Int) -> Unit
) {
    val listOf = listOfNotNull(
        MenuItemAction.CUT_FILE,
        MenuItemAction.RENAME_FILE,
        MenuItemAction.FILE_INFO,
        MenuItemAction.FORCE_OPEN,
        if (isVideo || isAudio) MenuItemAction.EXTERNAL_PLAY else null,
        if (isZip) MenuItemAction.UNZIP_FILE else null,
        if (isPinned) MenuItemAction.UN_TOP_FILE else MenuItemAction.TOP_FILE,
        if (isStar) MenuItemAction.UN_STAR_FILE else MenuItemAction.STAR_FILE,
        MenuItemAction.ARIA2_DOWNLOAD,
        MenuItemAction.DELETE_FILE
    )
    BaseMoreMenu(listOf, onClick)
}

@Composable
fun FolderMoreMenu(
    isPinned: Boolean = false,
    isStar: Boolean = false,
    onClick: (MenuItemAction, Int) -> Unit
) {
    val listOf = listOf(
        MenuItemAction.CUT_FILE,
        MenuItemAction.RENAME_FILE,
        MenuItemAction.OFFLINE_CID,
        MenuItemAction.FILE_INFO,
        if (isPinned) MenuItemAction.UN_TOP_FILE else MenuItemAction.TOP_FILE,
        if (isStar) MenuItemAction.UN_STAR_FILE else MenuItemAction.STAR_FILE,
        MenuItemAction.DELETE_FILE
    )
    BaseMoreMenu(listOf, onClick)
}

@Composable
fun RecycleMoreMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.RESTORE_FILE,
        MenuItemAction.DELETE_FILE
    )
    BaseMoreMenu(listOf, onClick)
}

@Composable
fun OfflineFileMoreMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.COPY_LINK,
        MenuItemAction.FILE_INFO,
        MenuItemAction.DELETE_FILE
    )
    BaseMoreMenu(listOf, onClick)
}

@Composable
fun <T : AppBarAction> BaseMoreMenu(listOf: List<T>, onClick: (T, Int) -> Unit) {
    MyDropdownMenu(
        listOf,
        Modifier
            .fillMaxHeight()
            .wrapContentSize(Alignment.Center),
        {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Open Options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }, onClick
    )
}

@Composable
fun FileAppTopBarDropdownMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.GALLERY_MODE,
//        MenuItemAction.FILE_SORT,
        MenuItemAction.STAR_FILE_SCREEN,
        // 位次约定：文件排序之后、强制刷新之前
        MenuItemAction.RANDOM_PLAY,
        MenuItemAction.REFRESH_FILES
    )
    BaseAppTorBarMenu(listOf = listOf, onClick = onClick)
}

@Composable
fun OfflineFileAppTopBarDropdownMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.REFRESH_OFFLINE_FILES,
        MenuItemAction.COPY_PAGE_LINK,
        MenuItemAction.CLEAR_COMPLETED,
        MenuItemAction.CLEAR_FAILED
    )
    BaseAppTorBarMenu(listOf = listOf, onClick = onClick)
}

@Composable
fun LogScreenTopBarDropdownMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.SCROLL_TOP,
        MenuItemAction.SCROLL_BOTTOM,
        MenuItemAction.EXPORT_LOG,
        MenuItemAction.REFRESH_LOG,
        MenuItemAction.CLEAR_LOG
    )
    BaseAppTorBarMenu(listOf = listOf, onClick = onClick)
}

@Composable
fun RepeatFileTopBarDropdownMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.START_DEDUP,
        MenuItemAction.ONE_KEY_DEDUP,
        MenuItemAction.DELETE_EMPTY_FILES
    )
    BaseAppTorBarMenu(listOf = listOf, onClick = onClick)
}

@Composable
fun HtmlWebViewTopBarDropdownMenu(onClick: (MenuItemAction, Int) -> Unit) {
    val listOf = listOf(
        MenuItemAction.REFRESH_PAGE,
        MenuItemAction.SEARCH_IN_PAGE,
        MenuItemAction.SHARE_LINK,
        MenuItemAction.CHANGE_ENCODING
    )
    BaseAppTorBarMenu(listOf = listOf, onClick = onClick)
}


@Composable
private fun <T : AppBarAction> BaseAppTorBarMenu(
    listOf: List<T>,
    onClick: (T, Int) -> Unit
) {
    MyDropdownMenu(
        listOf,
        Modifier.wrapContentSize(Alignment.TopEnd),
        {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Open Options"
            )
        }, onClick
    )
}
