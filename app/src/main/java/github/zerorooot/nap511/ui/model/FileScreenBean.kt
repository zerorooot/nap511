package github.zerorooot.nap511.ui.model

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.FabPosition
import androidx.compose.runtime.Immutable
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.unit.Dp
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.FileInfo
import github.zerorooot.nap511.data.model.ImageBean
import github.zerorooot.nap511.data.model.OrderBean
import github.zerorooot.nap511.data.model.OrderEnum
import github.zerorooot.nap511.data.model.PathBean
import github.zerorooot.nap511.data.model.TorrentFileBean
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.data.model.ZipBeanList
import github.zerorooot.nap511.data.model.uniqueId
import github.zerorooot.nap511.platform.AppStringProvider
import github.zerorooot.nap511.ui.components.common.AppBarAction

/**
 * 列表数据源模型：定义当前文件列表展示的数据来源及上下文
 */
sealed interface FileListSource {
    /** 当前关联的目录 CID */
    val cid: String

    /** 用于分页状态、锁隔离及 Compose 滚动状态 Key 的唯一复合键 */
    val paginationKey: String

    /**
     * 对应状态的名字提供
     */
    val stringProvider: AppStringProvider

    val appName: String

    /** 普通目录浏览 */
    data class Folder(override val cid: String, override val stringProvider: AppStringProvider) :
        FileListSource {
        override val paginationKey: String get() = folderKey(cid)
        override val appName = stringProvider.defaultAppName
    }

    /** 关键词搜索 */
    data class Search(
        override val cid: String,
        val keyword: String,
        override val stringProvider: AppStringProvider
    ) : FileListSource {
        override val paginationKey: String get() = searchKey(cid, keyword)
        override val appName = stringProvider.getSearchTitle(keyword)
    }

    /**
     * 分类文件过滤
     *
     * @param cid 当前过滤所属的目录 ID
     * @param filterType 分类过滤类型（1文档、2图片、3音频、4视频、5压缩、6软件）
     * @param name 分类显示名称
     * @param order 过滤模式专用的排序规则（独立内聚，不污染普通目录配置）
     */
    data class Filter(
        override val cid: String,
        val filterType: Int,
        val name: String,
        val order: OrderBean,
        val fcMix: Int,
        override val stringProvider: AppStringProvider
    ) : FileListSource {
        override val paginationKey: String get() = filterKey(cid, filterType, order, fcMix)
        override val appName = stringProvider.getFilterTitle(name)
    }

    /**
     * 星标文件过滤
     *
     * @param cid 当前过滤所属的目录 ID
     * @param filterType 分类过滤类型（1文档、2图片、3音频、4视频、5压缩、6软件）
     * @param name 分类显示名称
     * @param order 过滤模式专用的排序规则（独立内聚，不污染普通目录配置）
     */
    data class Star(
        override val cid: String,
        val order: OrderBean,
        val fcMix: Int,
        override val stringProvider: AppStringProvider
    ) : FileListSource {
        override val paginationKey: String get() = starKey(cid, order, fcMix)
        override val appName = stringProvider.getStarTitle()
    }

    companion object {
        fun folderKey(cid: String): String = "folder:$cid"
        fun searchKey(cid: String, keyword: String): String = "search:$cid:$keyword"
        fun filterKey(
            cid: String,
            filterType: Int,
            order: OrderBean,
            fcMix: Int
        ): String = "filter:$cid:$filterType:${order.type}:${order.asc}:$fcMix"

        fun starKey(cid: String, order: OrderBean, fcMix: Int): String =
            "star:${order.type}:${order.asc}:$fcMix"
    }
}

/**
 * 文件列表核心浏览与模式状态（低频大对象变更，严格遵循不可变 UDF）
 */
@Immutable
data class FileContentUiState(
    val currentCid: String = "0",
    val pathList: List<PathBean> = emptyList(),
    val fileBeanList: List<FileBean> = emptyList(),
    val selectedFileIds: Set<String> = emptySet(),
    val isRefreshing: Boolean = false,
    /** 分页加载在途标记（底部「加载更多」指示与分页门禁专用）；
     *  isRefreshing 只保留下拉刷新语义，不再一字段三用 */
    val isLoadingMore: Boolean = false,
    /** 文件夹乐观进场加载中标记（驱动全屏骨架屏展示） */
    val isLoadingFolder: Boolean = false,
    val appBarTitle: String,
    val orderBean: OrderBean = OrderBean(OrderEnum.name, 1),
    /**
     *  0 置顶，1 混排
     */
    val fcMix: Int = 0,

    /**
     * 当前这批列表的本地展示序；`null` = 跟随服务端序。
     *
     * 由 FileUiStateHolder.updateContentState 在列表顺序或数据源变化时自动清空     * 保证「本地序」与「列表内容」同生共死。
     * 只承载排序标识，不承载 fcMix（后者是布局偏好，见 `fcMix` 字段）。
     *
     * 隐含前提：非 null ⇒ fileBeanList 非空。applyLocalOrder 在空列表时 early return     * 因此不会出现「空列表却挂着本地序」的状态；守卫依赖这一前提。
     */
    val localOrder: OrderBean? = null,

    // 交互模式状态
    val isLongClickState: Boolean = false,
    val isCutState: Boolean = false,
    val cutFileList: List<FileBean> = emptyList(),

    // 核心数据源与分页总数
    val source: FileListSource,
    val totalCount: Int = 0,
) {
    // 兼容现有引用点
    val isQueryState: Boolean
        get() = source !is FileListSource.Folder

    val selectedCount: Int
        get() = selectedFileIds.size

    val isAllSelected: Boolean
        get() = fileBeanList.isNotEmpty() && fileBeanList.all { it.uniqueId in selectedFileIds }
}

/**
 * 弹窗交互独立状态（高频局部交互，彻底与列表数据流物理隔离）
 */
@Immutable
data class FileDialogUiState(
    val activeDialog: FileDialogState = FileDialogState.None,
    val targetFileBean: FileBean? = null,
    val fileInfo: FileInfo = FileInfo(),
    val torrentBean: TorrentFileBean = TorrentFileBean(),
    val unzipBeanList: ZipBeanList = ZipBeanList(),
    val discardVideoList: List<VideoBean> = emptyList(),
    val targetCid: String = ""
)


/**
 * Scaffold 页面状态封装
 */
@Immutable
data class FileScaffoldState(
    val isLongClickState: Boolean,
    val appBarTitle: String,
    val isLandscape: Boolean,
    val isGridScreen: Boolean,
    val isBottomBarShow: Boolean,
    val isTopBarShow: Boolean,
    val hasCurrentMusic: Boolean,
    val isCutState: Boolean,
    val fabPosition: FabPosition,
    val currentCid: String,
    val nestedScrollConnection: NestedScrollConnection,
    val isQueryState: Boolean = false,
    val isAllSelected: Boolean = false,
    val selectedCount: Int = 0
)

/**
 * Scaffold 页面交互事件封装
 */
@Immutable
data class FileScaffoldActions(
    val onAppBarClick: (AppBarAction) -> Unit,
    val onMusicDetailNav: () -> Unit,
    val onCancelCut: () -> Unit,
    val onCutPaste: () -> Unit,
    val onAddFolder: () -> Unit
)

/**
 * 文件列表/网格数据状态封装
 */
@Immutable
data class FileListDataState(
    val currentCid: String,
    val pathList: List<PathBean>,
    val fileItemList: List<FileItemUiModel>,
    val refreshing: Boolean,
    /** 驱动骨架屏与下拉刷新手势分流 */
    val isLoadingFolder: Boolean = false,
    val imageCache: Map<String, ImageBean>? = null,
    /**
     * 缩略图本地缓存路径表（fileId → 本地绝对路径）：由 FileViewModel 在 IO 协程批量预解析，
     * 组合期只读表零磁盘 I/O。空串表示已解析但无缓存，调用方需将空串视同无命中。
     */
    val localThumbPaths: Map<String, String> = emptyMap(),
    /**
     * 当前列表对应的数据源唯一分页键（如 folder:0, search:0:keyword, filter:0:1）
     * 明确由上层 contentState.source 提供，不设默认值以杜绝传参疏漏     * 用于驱动视图树感知模式切换，安全重置快速滚动条与列表容器
     */
    val paginationKey: String,
)

/**
 * 权限与系统提示 Banner 状态封装
 */
@Immutable
data class FileBannerState(
    val isNotificationEnabled: Boolean,
    val isNotificationBannerDismissed: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val isBatteryBannerDismissed: Boolean
)

/**
 * 文件列表布局与显示配置封装
 */
@Immutable
data class FileDisplayConfig(
    val isExpandedScreen: Boolean,
    val isPreviewActive: Boolean,
    val isImageHdPreview: Boolean = false,
    val gridCellMinSize: Dp
)

/**
 * 列表/网格滚动状态封装
 */
@Immutable
data class FileListScrollState(
    val listState: LazyListState,
    val gridState: LazyGridState,
    val staggeredGridState: LazyStaggeredGridState
)

/**
 * Banner 交互事件封装
 */
@Immutable
data class FileBannerActions(
    val onOpenNotificationSettings: () -> Unit,
    val onDismissNotificationBanner: () -> Unit,
    val onOpenBatterySettings: () -> Unit,
    val onDismissBatteryBanner: () -> Unit
)

/**
 * 路径栏交互事件封装
 */
@Immutable
data class FilePathActions(
    val onPathClick: () -> Unit,
    val onPathDoubleClick: () -> Unit,
    val onPathLongClick: (name: String, cid: String) -> Unit,
    val onPathItemClick: (cid: String) -> Unit
)

/**
 * 文件列表项交互事件封装
 */
@Immutable
data class FileItemActions(
    val onRefresh: () -> Unit,
    val onItemClick: (FileBean) -> Unit,
    val onItemLongClick: (FileBean) -> Unit,
    val onCut: (FileBean) -> Unit,
    val onUnzip: (FileBean) -> Unit,
    val onDelete: (FileBean) -> Unit,
    val onStar: (FileBean) -> Unit,
    val onTop: (FileBean) -> Unit = {},
    val onRename: (FileBean) -> Unit,
    val onFileInfo: (FileBean) -> Unit,
    val onSetOfflineCid: (FileBean) -> Unit,
    val onAria2Download: (FileBean) -> Unit,
    val onForceOpen: (FileBean) -> Unit,
    val onExternalPlay: (FileBean) -> Unit = {},
    val onLoadImage: ((FileBean) -> Unit)? = null
)

/**
 * 文件内容区域 UI 交互事件总封装
 */
@Immutable
data class FileContentActions(
    val bannerActions: FileBannerActions,
    val pathActions: FilePathActions,
    val itemActions: FileItemActions
)
