package github.zerorooot.nap511.terminal.context

import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.model.PathBean
import github.zerorooot.nap511.data.model.OrderBean
import github.zerorooot.nap511.data.model.OrderEnum
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.paging.DirectoryPagingCoordinator
import github.zerorooot.nap511.data.repository.paging.DirectoryPagingCoordinatorImpl
import github.zerorooot.nap511.data.repository.paging.PagingOptions
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.network.client.SessionProvider
import github.zerorooot.nap511.data.network.client.SessionProviderImpl
import github.zerorooot.nap511.ui.navigation.FileOpener
import github.zerorooot.nap511.util.TextFileHelper
import github.zerorooot.nap511.worker.UnzipQueueManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 目标路径解析结果类型
 */
sealed class ResolvedTarget {
    /**
     * 目标是目录
     *
     * @param cid 目录自身的分类 ID（Category ID）
     * @param path 规范化后的绝对路径（如 "/根目录/t1/sub"）
     * @param parentCid 父级目录的分类 ID（用于 delete、move 等需要指定父目录的 API 操作）
     * @param name 目录名称（如 "sub"）
     * @param folderBean 该目录对应的 FileBean 元数据对象（若有）
     * @param pathList 该目录对应的完整 PathBean 面包屑层级链表
     */
    data class Directory(
        val cid: String,
        val path: String,
        val parentCid: String? = null,
        val name: String = "",
        val folderBean: FileBean? = null,
        val pathList: List<PathBean>
    ) : ResolvedTarget()

    /**
     * 目标是普通文件
     *
     * @param file 文件元数据对象
     * @param parentCid 文件所在父级目录的分类 ID
     * @param fullPath 规范化后的完整路径
     * @param parentPathList 文件所在父级目录的 PathBean 面包屑层级链表
     */
    data class File(
        val file: FileBean,
        val parentCid: String,
        val fullPath: String,
        val parentPathList: List<PathBean>
    ) : ResolvedTarget()
}

/**
 * 终端执行会话上下文
 * 维护当前终端的工作目录、统一分页协同器、115网盘仓库层接口、缓存管理器、路径解析及交互回调
 */
class TerminalContext(
    initialPathList: List<PathBean> = emptyList(),
    val fileRepository: FileRepository,
    val fileCacheManager: FileCacheManager = FileCacheManager,
    sessionProvider: SessionProvider = SessionProviderImpl(),
    pagingCoordinator: DirectoryPagingCoordinator? = null,
    val onConfirmRequest: (suspend (prompt: String) -> Boolean)? = null,
    val onDirectoryChanged: ((cid: String, path: String) -> Unit)? = null,
    var fileOpener: FileOpener? = null,
    val getKeepFoldersOnTop: () -> Boolean = { true },
    val getCurrentOrder: () -> OrderBean = {
        OrderBean(type = OrderEnum.create, asc = 0)
    },
    val getMoveFailFile: suspend () -> String = { "" },
    val getTextSizeLimitKb: () -> Int = { TextFileHelper.DEFAULT_TXT_SIZE_KB },
    val unzipQueueManager: UnzipQueueManager? = null,
    /**
     * IO 调度器（目录列表与路径解析的挂起点）。
     * 生产默认 [Dispatchers.IO]；单元测试注入测试调度器，杜绝协程逃逸到
     * 真实线程池后在 resetMain 之后访问 Dispatchers.Main 造成跨测试类污染。
     */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val pagingCoordinator: DirectoryPagingCoordinator =
        pagingCoordinator ?: DirectoryPagingCoordinatorImpl(
            fileRepository, fileCacheManager, sessionProvider, ioDispatcher
        )
    val pathList: MutableList<PathBean> = initialPathList.toMutableList()

    @Volatile
    var currentCid: String = initialPathList.currentCid()
        private set

    @Volatile
    var currentPath: String = initialPathList.toDisplayPath()
        private set

    /**
     * 当前工作目录的面包屑路径链表（保证非空且包含根节点）
     */
    val currentPathList: List<PathBean>
        get() = if (pathList.isEmpty()) {
            listOf(TerminalPathConstants.ROOT_PATH_BEAN)
        } else {
            pathList.toList()
        }

    /**
     * 更新当前工作目录（由 List<PathBean> 提供路径与层级结构）
     */
    fun updateDirectory(newPathList: List<PathBean>) {
        pathList.clear()
        pathList.addAll(newPathList)
        currentCid = pathList.currentCid()
        currentPath = pathList.toDisplayPath()
        onDirectoryChanged?.invoke(currentCid, currentPath)
    }

    /**
     * 根据解析所得目录目标直接更新工作目录（保持 PathBean 面包屑链完整，无缝同步）
     */
    fun updateDirectory(target: ResolvedTarget.Directory) {
        updateDirectory(target.pathList)
    }

    /**
     * 获取指定目录下的文件列表（遵循 统一分页规范）
     * 1. 自动执行三位一体缓存门禁（完整性 + 排序 + 混排匹配）
     * 2. 缓存未命中时委托 DirectoryPagingCoordinator 执行全量分页拉取与消峰
     *
     * @param cid 目标目录 ID
     * @param forceRefresh 是否强制跳过缓存从网络全量刷新
     * @param fetchAllPages 是否全量拉取所有分页（默认为 true；路径解析与补全可传 false 仅拉第 1 页快速短路）
     * @param onProgress 分页拉取进度回调函数
     */
    suspend fun listDirectory(
        cid: String = currentCid,
        forceRefresh: Boolean = false,
        fetchAllPages: Boolean = true,
        onProgress: ((loaded: Int, total: Int) -> Unit)? = null
    ): List<FileBean> = withContext(ioDispatcher) {
        val keepFoldersOnTop = getKeepFoldersOnTop()
        val fcMix = if (keepFoldersOnTop) 0 else 1
        val order = getCurrentOrder()
        val maxPages = if (fetchAllPages) PagingOptions.MAX_PAGES_LIMIT else PagingOptions.FAST_MODE_PAGES

        val options = PagingOptions(
            cid = cid,
            order = order,
            fcMix = fcMix,
            forceRefresh = forceRefresh,
            maxPages = maxPages,
            onProgress = onProgress
        )
        pagingCoordinator.fetchDirectory(options)
    }

    /**
     * 智能解析目标路径（支持识别普通文件与目录）
     * - 中间路径段必须全部为有效目录；
     * - 若路径末尾带 '/' 则仅匹配目录；
     * - 若路径末尾不带 '/'，优先匹配同名目录，其次匹配同名普通文件。
     *
     * @param target 目标路径（支持绝对路径、相对路径、~、..、. 等）
     * @return 匹配成功返回 ResolvedTarget，不存在则返回 null
     */
    suspend fun resolveTarget(target: String): ResolvedTarget? = withContext(ioDispatcher) {
        val parsed = TerminalPath.parse(target)
        val res = resolveTargetInternal(parsed)
        if (res != null) return@withContext res

        // 回退机制：若在非根目录下相对解析未命中，尝试从网盘根目录解析（支持如跨目录寻址）
        if (!parsed.isAbsolute && currentCid != TerminalPathConstants.ROOT_CID) {
            val absParsed = TerminalPath.parse("/${target.trim()}")
            return@withContext resolveTargetInternal(absParsed)
        }
        null
    }

    private suspend fun resolveTargetInternal(parsedPath: TerminalPath): ResolvedTarget? {
        // 空路径或 "." 表示当前工作目录
        if (parsedPath.isCurrentDirectory) {
            val name = if (currentPath == "/" || currentPath == "/根目录") {
                TerminalPathConstants.ROOT_NAME
            } else {
                currentPath.substringAfterLast('/')
            }
            return ResolvedTarget.Directory(
                cid = currentCid,
                path = currentPath,
                parentCid = currentPathList.parentCid(),
                name = name,
                folderBean = null,
                pathList = currentPathList
            )
        }

        // 根目录快捷表示
        if (parsedPath.isRoot) {
            val rootList = listOf(TerminalPathConstants.ROOT_PATH_BEAN)
            return ResolvedTarget.Directory(
                cid = TerminalPathConstants.ROOT_CID,
                path = TerminalPathConstants.ROOT_DISPLAY_PATH,
                parentCid = null,
                name = TerminalPathConstants.ROOT_NAME,
                folderBean = null,
                pathList = rootList
            )
        }

        // 初始化工作路径链：绝对路径以 root 开始，相对路径以当前目录副本开始
        val workingPathList = if (parsedPath.isAbsolute) {
            mutableListOf(TerminalPathConstants.ROOT_PATH_BEAN)
        } else {
            currentPathList.toMutableList()
        }

        val segments = parsedPath.segments
        var lastFolderBean: FileBean? = null

        for (i in segments.indices) {
            val segment = segments[i]
            val isLast = (i == segments.size - 1)

            if (segment == "..") {
                // 返回上一级目录
                if (workingPathList.size > 1) {
                    workingPathList.removeAt(workingPathList.size - 1)
                }
                lastFolderBean = null
                if (isLast) {
                    return ResolvedTarget.Directory(
                        cid = workingPathList.currentCid(),
                        path = workingPathList.toDisplayPath(),
                        parentCid = workingPathList.parentCid(),
                        name = workingPathList.currentName(),
                        folderBean = null,
                        pathList = workingPathList.toList()
                    )
                }
            } else {
                val curCid = workingPathList.currentCid()
                // 路径解析短路机制：仅拉取第 1 页快速寻址，杜绝多级父目录全部触发全量扫描
                val files = listDirectory(curCid, fetchAllPages = false)
                if (isLast && !parsedPath.hasTrailingSlash) {
                    // 最后一级且未以 '/' 结尾：先匹配同名目录，若无则匹配同名文件
                    val folder = files.firstOrNull { it.isFolder && it.name == segment }
                    if (folder != null) {
                        workingPathList.add(PathBean(cid = folder.categoryId, name = folder.name, pid = curCid))
                        return ResolvedTarget.Directory(
                            cid = folder.categoryId,
                            path = workingPathList.toDisplayPath(),
                            parentCid = curCid,
                            name = folder.name,
                            folderBean = folder,
                            pathList = workingPathList.toList()
                        )
                    }
                    val file = files.firstOrNull { !it.isFolder && it.name == segment }
                    if (file != null) {
                        val fullPath = workingPathList.toDisplayPath() + "/" + file.name
                        return ResolvedTarget.File(
                            file = file,
                            parentCid = curCid,
                            fullPath = fullPath,
                            parentPathList = workingPathList.toList()
                        )
                    }
                    return null
                } else {
                    // 中间层级或末尾带 '/'：必须严格匹配为目录
                    val folder = files.firstOrNull { it.isFolder && it.name == segment }
                        ?: return null
                    lastFolderBean = folder
                    workingPathList.add(PathBean(cid = folder.categoryId, name = folder.name, pid = curCid))
                }
            }
        }

        return ResolvedTarget.Directory(
            cid = workingPathList.currentCid(),
            path = workingPathList.toDisplayPath(),
            parentCid = workingPathList.parentCid(),
            name = lastFolderBean?.name ?: workingPathList.currentName(),
            folderBean = lastFolderBean,
            pathList = workingPathList.toList()
        )
    }

    /**
     * 解析目标目录路径（支持 "/", "..", ".", 绝对路径与相对路径）
     * 仅当目标为有效目录时匹配成功；若目标为普通文件则返回 null
     *
     * @return 匹配成功返回 Pair(目标CID, 规范化后的绝对路径)，若不存在或非目录则返回 null
     */
    suspend fun resolvePath(target: String): Pair<String, String>? = withContext(ioDispatcher) {
        val resolved = resolveTarget(target) ?: return@withContext null
        when (resolved) {
            is ResolvedTarget.Directory -> Pair(resolved.cid, resolved.path)
            is ResolvedTarget.File -> null
        }
    }

    /**
     * 解析目标目录并返回强类型 [ResolvedTarget.Directory]
     * 若目标不存在或为普通文件，则返回 null
     */
    suspend fun resolveDirectory(target: String): ResolvedTarget.Directory? = withContext(ioDispatcher) {
        when (val resolved = resolveTarget(target)) {
            is ResolvedTarget.Directory -> resolved
            else -> null
        }
    }

    /**
     * 当执行了文件增删改（mkdir/rm/mv）时，使对应目录的缓存失效（备用降级）
     */
    suspend fun invalidateCache(cid: String = currentCid) {
        fileCacheManager.remove(cid)
    }

    /**
     * 交互式确认（例如 rm 未带 -y 时调用）
     */
    suspend fun confirm(prompt: String): Boolean {
        return onConfirmRequest?.invoke(prompt) ?: true
    }
}
