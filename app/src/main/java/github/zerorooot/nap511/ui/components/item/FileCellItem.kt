package github.zerorooot.nap511.ui.components.item

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.ui.components.common.FileMoreMenu
import github.zerorooot.nap511.ui.components.common.FolderMoreMenu
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.model.FileItemActions
import github.zerorooot.nap511.ui.model.FileItemUiModel
import github.zerorooot.nap511.ui.model.LocalHighlightedFileId

/**
 * 统一管理文件条目展示名称的响应式状态：
 * Key 只用稳定的 fileBean.uniqueId。缩略图 URL 每次刷新都会重签名 * 一旦纳入 Key，加载失败写入的提示就会被同一次刷新重建的状态静默覆盖。
 * 真实文件名变化（重命名/同步）时，由 LaunchedEffect 显式重置。
 */
@Composable
internal fun rememberFileDisplayName(fileBean: FileBean): MutableState<String> {
    val state = remember(fileBean.uniqueId) { mutableStateOf(fileBean.name) }
    LaunchedEffect(fileBean.name) {
        state.value = fileBean.name
    }
    return state
}

@Composable
fun FileCellItem(
    uiModel: FileItemUiModel,
    //删除会有动画
    modifier: Modifier,
    itemActions: FileItemActions,
    // ViewModel 预解析的 Coil 本地缓存路径（null/空 = 无命中，回退远端 URL），组合期零磁盘 I/O
    localThumbPath: String? = null,
) {
    val fileBean = uiModel.fileBean
    val image = fileBean.fileIco
    var name by rememberFileDisplayName(fileBean)
    val size = fileBean.sizeString
    val time = fileBean.createTimeString
    val isStar = fileBean.isStar
    val pinned = fileBean.isPinned
    val isVideo = fileBean.isVideo == 1
    val isAudio = fileBean.fileIco == R.drawable.mp3
    val playLong = fileBean.playLongString
    val playProgress = if (fileBean.playLong > 0 && fileBean.currentPlayTime > 0) {
        (fileBean.currentPlayTime.toFloat() / fileBean.playLong.toFloat()).coerceIn(0f, 1f)
    } else 0f

    // 高亮由条目层订阅共享高亮状态计算——高亮变更仅重组可见条目，不触发全表重建
    val highlightedFileId = LocalHighlightedFileId.current.value
    val isHighlighted = fileBean.uniqueId == highlightedFileId && !uiModel.isSelected

    BaseCellCard(
        modifier = modifier,
        isSelected = uiModel.isSelected,
        isHighlighted = isHighlighted,
        onClick = {
            XLog.d("FileCellItem [点击] name=${fileBean.name}, isSelect=${uiModel.isSelected}")
            itemActions.onItemClick.invoke(fileBean)
        },
        onLongClick = {
            XLog.d("FileCellItem [长按] name=${fileBean.name}")
            itemActions.onItemLongClick.invoke(fileBean)
        },
        leadingContent = {
            FileThumbnail(
                iconRes = image,
                thumbUrl = fileBean.photoThumb,
                cacheKey = fileBean.fileId,
                localThumbPath = localThumbPath,
                isTop = pinned,
                isStar = isStar,
                isVideo = isVideo,
                videoDuration = playLong,
                playProgress = playProgress,
                contentDescription = "File Thumbnail",
                onLoadSuccess = {
                    if (name != fileBean.name) {
                        name = fileBean.name
                    }
                    XLog.d("FileCellItem [图片加载成功] name=${fileBean.name}")
                },
                onLoadErrorWithInfo = { url, showName ->
                    name = showName
                    XLog.w("FileCellItem [图片加载失败/过期] name=${fileBean.name} url=${url}")
                }
            )
        },
        titleContent = {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        metadataContent = {
            val metaList = buildList {
                if (isAudio && playLong.isNotEmpty()) {
                    add(playLong.trim())
                } else if (isVideo && fileBean.playLongRatio.isNotEmpty()) {
                    val ratioText = fileBean.playLongRatio.trim()
                    if (ratioText.isNotEmpty()) {
                        add(ratioText)
                    }
                }
                if (size.isNotEmpty()) {
                    add(size)
                }
                if (time.isNotEmpty()) {
                    add(time)
                }
            }
            BaseCellMetadata(
                metaList = metaList
            )
        },
        trailingContent = {
            val dispatchMenuClick: (MenuItemAction, Int) -> Unit = { action, _ ->
                XLog.d("FileCellItem [菜单点击] action=$action, name=${fileBean.name}")
                when (action) {
                    MenuItemAction.CUT_FILE -> itemActions.onCut.invoke(fileBean)
                    MenuItemAction.DELETE_FILE -> itemActions.onDelete.invoke(fileBean)
                    MenuItemAction.UNZIP_FILE -> itemActions.onUnzip.invoke(fileBean)
                    MenuItemAction.RENAME_FILE -> itemActions.onRename.invoke(fileBean)
                    MenuItemAction.OFFLINE_CID -> itemActions.onSetOfflineCid.invoke(fileBean)
                    MenuItemAction.FILE_INFO -> itemActions.onFileInfo.invoke(fileBean)
                    MenuItemAction.ARIA2_DOWNLOAD -> itemActions.onAria2Download.invoke(fileBean)
                    MenuItemAction.TOP_FILE, MenuItemAction.UN_TOP_FILE -> itemActions.onTop.invoke(
                        fileBean
                    )

                    MenuItemAction.STAR_FILE, MenuItemAction.UN_STAR_FILE -> itemActions.onStar.invoke(
                        fileBean
                    )

                    MenuItemAction.FORCE_OPEN -> itemActions.onForceOpen.invoke(fileBean)
                    MenuItemAction.EXTERNAL_PLAY -> itemActions.onExternalPlay.invoke(fileBean)
                    else -> {}
                }
            }

            if (fileBean.isFolder) {
                FolderMoreMenu(
                    isPinned = pinned,
                    isStar = isStar,
                    dispatchMenuClick
                )
            } else {
                FileMoreMenu(
                    isPinned = pinned,
                    isStar = isStar,
                    isZip = (fileBean.fileIco == R.drawable.zip),
                    isVideo = isVideo,
                    isAudio = isAudio,
                    dispatchMenuClick
                )
            }
        }
    )
}
