package github.zerorooot.nap511.data.repository.paging

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.ui.model.FileListSource
import github.zerorooot.nap511.data.model.FilesBean
import github.zerorooot.nap511.data.model.OrderBean
import github.zerorooot.nap511.data.model.PagingCache
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.util.formatFileBeanList
import github.zerorooot.nap511.data.network.client.SessionProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 统一目录分页与缓存协同器标准实现
 */
@Singleton
class DirectoryPagingCoordinatorImpl(
    private val fileRepository: FileRepository,
    private val fileCacheManager: FileCacheManager,
    private val sessionProvider: SessionProvider,
    /** IO 调度器：Hilt 走默认 Dispatchers.IO；测试注入测试调度器，杜绝分页协程逃逸到真实线程池 */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DirectoryPagingCoordinator {

    /** Hilt 注入路径（@Inject 构造器不能带 Kotlin 默认参数，显式委托） */
    @Inject
    constructor(
        fileRepository: FileRepository,
        fileCacheManager: FileCacheManager,
        sessionProvider: SessionProvider,
    ) : this(fileRepository, fileCacheManager, sessionProvider, Dispatchers.IO)

    private val flightMutex = Mutex()
    private val inFlightBatchTasks = ConcurrentHashMap<String, Deferred<List<FileBean>>>()

    override suspend fun fetchNextPage(
        source: FileListSource,
        currentList: List<FileBean>,
        currentPhysicalOffset: Int,
        currentTotalCount: Int,
        order: OrderBean,
        fcMix: Int
    ): PageAppendResult = withContext(ioDispatcher) {
        val limit = sessionProvider.requestLimitCount

        XLog.d("DirectoryPagingCoordinator.fetchNextPage start: source=$source, offset=$currentPhysicalOffset, limit=$limit, order=$order, fcMix=$fcMix")

        // 跨端消峰协同：若当前后台正在对该 Folder 进行全量批处理拉取，UI 步进直接等待其批处理完成并合并全集
        if (source is FileListSource.Folder) {
            // key 单点维护：改调 PagingOptions.batchFlightKey 既有属性（原手写等价字面量）
            val batchKey = PagingOptions(
                cid = source.cid,
                order = order,
                fcMix = fcMix
            ).batchFlightKey
            val runningBatch = inFlightBatchTasks[batchKey]
            if (runningBatch != null) {
                XLog.i("DirectoryPagingCoordinator: fetchNextPage detected in-flight batch task for cid=${source.cid}, joining...")
                val allFiles = runningBatch.await()
                // join-batch 拿到的是后台全量批处理的权威完整集：无条件写缓存，保持 UI 与缓存一致。
                // batchKey 已含 order/asc/fcMix，命中的 runningBatch 即当前流，不会污染新流缓存。
                val oldCache = fileCacheManager.getDate(source.cid)
                fileCacheManager[source.cid] = PagingCache
                    .fromHead(FilesBean(cid = source.cid), allFiles.size, allFiles)
                    .copy(
                        count = allFiles.size, order = order.type, isAsc = order.asc, fcMix = fcMix,
                        path = oldCache?.path ?: emptyList()
                    )
                XLog.d("DirectoryPagingCoordinator: join-batch cache committed for cid=${source.cid}, items=${allFiles.size}, physicalOffset=${allFiles.size}")
                return@withContext PageAppendResult(
                    rawNewItems = emptyList(),
                    combinedList = allFiles,
                    latestTotalCount = allFiles.size,
                    nextPhysicalOffset = allFiles.size,
                    isComplete = true
                )
            }
        }

        // 1. 根据数据源多态发起分页网络请求
        val res = when (source) {
            is FileListSource.Folder -> fileRepository.getFiles(
                cid = source.cid,
                order = order.type,
                asc = order.asc,
                offset = currentPhysicalOffset,
                fcMix = fcMix,
                limit = limit
            )

            is FileListSource.Search -> fileRepository.search(
                cid = source.cid,
                searchValue = source.keyword,
                offset = currentPhysicalOffset,
                limit = limit
            )

            is FileListSource.Filter -> fileRepository.filterFile(
                cid = source.cid,
                type = source.filterType,
                order = order.type,
                asc = order.asc,
                offset = currentPhysicalOffset,
                limit = limit,
                fcMix = fcMix
            )

            is FileListSource.Star ->fileRepository.starFile(
                offset = currentPhysicalOffset,
                order = order,
                limit = limit,
                fcMix = fcMix
            )
        }

        val rawNewItems = res.fileBeanList
        val formattedNewItems = formatFileBeanList(rawNewItems)
        val nextPhysicalOffset = currentPhysicalOffset + rawNewItems.size

        // 2. 规范化去重合并（保证 key 唯一，杜绝 Compose 崩溃）
        val combinedList = (currentList + formattedNewItems).distinctBy { item ->
            item.fileId.ifEmpty { item.categoryId.ifEmpty { item.pickCode } }
        }

        val latestTotalCount = if (res.count > 0) res.count else currentTotalCount

        // 3. 双重完备性校验（单批次不足 limit 或已满足总条目数）
        val isEndByBatchSize = rawNewItems.size < limit
        val isEndByCount = latestTotalCount > 0 && combinedList.size >= latestTotalCount
        val isComplete = isEndByBatchSize || isEndByCount

        // 4. 仅 Folder 模式就地更新内存与持久化缓存
        if (source is FileListSource.Folder) {
            val cachedData = fileCacheManager.getDate(source.cid)
            // 【链3 写入侧根防】基底只接受通过 resumable 的缓存：
            // 绝不用网络响应 res 或 UI 残表 combinedList 当基底，否则会把「只有本页、count 却是全量」的残卷落盘，
            // 下次进场被当首页展示，造成整段跳页/乱序。base 不合格时只更新 UI、不写缓存。
            if (cachedData != null && PagingCache.resumable(cachedData, source.cid, order, fcMix)) {
                val updatedFilesBean = PagingCache.append(
                    base = cachedData,
                    rawBatchSize = rawNewItems.size,   // 服务端原始返回条数，非去重后 combinedList.size
                    merged = combinedList,
                    count = latestTotalCount,
                    order = order,
                    fcMix = fcMix
                )
                fileCacheManager[source.cid] = updatedFilesBean
                XLog.d("DirectoryPagingCoordinator: Updated cache for cid=${source.cid}, cachedSize=${combinedList.size}, count=$latestTotalCount, physicalOffset=${updatedFilesBean.physicalOffset}, isComplete=$isComplete")
            } else {
                XLog.w("DirectoryPagingCoordinator: base cache not resumable for cid=${source.cid}, skip cache write to avoid partial residue")
            }
        }

        XLog.d("DirectoryPagingCoordinator.fetchNextPage done: rawCount=${rawNewItems.size}, combinedCount=${combinedList.size}, nextOffset=$nextPhysicalOffset, isComplete=$isComplete")

        PageAppendResult(
            rawNewItems = formattedNewItems,
            combinedList = combinedList,
            latestTotalCount = latestTotalCount,
            nextPhysicalOffset = nextPhysicalOffset,
            isComplete = isComplete
        )
    }

    override suspend fun fetchDirectory(options: PagingOptions): List<FileBean> = supervisorScope {
        val key = options.batchFlightKey
        val task = flightMutex.withLock {
            inFlightBatchTasks[key]?.let {
                XLog.i("DirectoryPagingCoordinator.fetchDirectory: Single-Flight hit for key=$key")
                return@withLock it
            }
            val deferred = async(ioDispatcher) {
                try {
                    executePagingLoop(options)
                } finally {
                    flightMutex.withLock { inFlightBatchTasks.remove(key) }
                }
            }
            inFlightBatchTasks[key] = deferred
            deferred
        }
        task.await()
    }

    private suspend fun executePagingLoop(options: PagingOptions): List<FileBean> {
        val cid = options.cid
        val oldCache = fileCacheManager[cid]

        // 1. 三位一体缓存匹配门禁（非强刷 + 缓存非空 + 满足 isFullyValid）
        if (!options.forceRefresh && oldCache != null && oldCache.isFullyValid(
                options.order,
                options.fcMix
            )
        ) {
            XLog.d("DirectoryPagingCoordinator: Cache gate hit for cid=$cid, items=${oldCache.fileBeanList.size}")
            return oldCache.fileBeanList
        }

        // 2. 零时间衰减：未命中完整缓存时，一律从 0 开始全新分页拉取
        val stagedRawList = ArrayList<FileBean>()
        val limit = sessionProvider.requestLimitCount
        var currentOffset = 0
        var pageCount = 0
        var latestTotalCount = 0
        var lastPathList = oldCache?.path ?: emptyList()

        XLog.d("DirectoryPagingCoordinator: Starting paging loop for cid=$cid, maxPages=${options.maxPages}")

        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                pageCount++

                val response = fileRepository.getFiles(
                    cid = cid,
                    offset = currentOffset,
                    limit = limit,
                    order = options.order.type,
                    asc = options.order.asc,
                    fcMix = options.fcMix
                )

                val rawBatch = response.fileBeanList
                latestTotalCount = response.count
                if (response.path.isNotEmpty()) {
                    lastPathList = response.path
                }

                stagedRawList.addAll(rawBatch)
                currentOffset += rawBatch.size // 物理游标递增

                XLog.d("DirectoryPagingCoordinator: Page $pageCount loaded ${rawBatch.size} items (total staged: ${stagedRawList.size}/$latestTotalCount)")

                if (pageCount >= options.maxPages) {
                    XLog.d("DirectoryPagingCoordinator: Reached maxPages=${options.maxPages}, terminating loop")
                    break
                }

                // 进度回调反馈
                if (pageCount >= 3) {
                    options.onProgress?.invoke(stagedRawList.size, latestTotalCount)
                }

                // 终止判断
                if (rawBatch.size < limit ||
                    (latestTotalCount > 0 && stagedRawList.size >= latestTotalCount) ||
                    rawBatch.isEmpty() ||
                    pageCount >= PagingOptions.MAX_PAGES_LIMIT
                ) {
                    break
                }

                // 防风控微延时
                delay(50L.milliseconds)
            }

            // 规范化与去重合并
            val formattedList = formatFileBeanList(stagedRawList)
            val deduplicatedList = formattedList.distinctBy { item ->
                item.fileId.ifEmpty { item.categoryId.ifEmpty { item.pickCode } }
            }

            // 全量拉取也是从头消费：physicalOffset = 原始累加条数（stagedRawList 未 distinct），
            // 去重后的展示列表与服务端游标分离，保证后续触底不因去重而漂移。
            val finalFilesBean = PagingCache
                .fromHead(FilesBean(cid = cid), stagedRawList.size, deduplicatedList)
                .copy(
                    count = if (latestTotalCount > 0) latestTotalCount else deduplicatedList.size,
                    order = options.order.type,
                    isAsc = options.order.asc,
                    fcMix = options.fcMix,
                    path = lastPathList
                )
            XLog.d("DirectoryPagingCoordinator: full paging cache built for cid=$cid, physicalOffset=${finalFilesBean.physicalOffset}, size=${finalFilesBean.fileBeanList.size}")

            // 事务性分阶段落盘提交：
            // 若为多页全量模式（大于 FAST_MODE_PAGES），落盘并广播 LocalUiUpdated，驱动 UI 统一响应刷新；
            // 若仅为快速短路单页模式（FAST_MODE_PAGES），仅写入缓存不向 UI 广播更新，避免干扰前台页面
            if (options.maxPages > PagingOptions.FAST_MODE_PAGES) {
                fileCacheManager.putAndNotify(cid, finalFilesBean)
                XLog.i("DirectoryPagingCoordinator: Full directory paging completed and committed for cid=$cid (${deduplicatedList.size} items)")
            } else {
                fileCacheManager.put(cid, finalFilesBean)
                XLog.d("DirectoryPagingCoordinator: Fast mode paging completed for cid=$cid (${deduplicatedList.size} items)")
            }

            return deduplicatedList
        } catch (e: Exception) {
            if (e is CancellationException) {
                XLog.w("DirectoryPagingCoordinator: Paging loop cancelled for cid=$cid")
                throw e
            }
            XLog.e("DirectoryPagingCoordinator: Paging loop error for cid=$cid", e)
            // 异常安全降级：若拉取中断，保留旧缓存兜底，绝不使用破损残卷冲毁旧数据
            return oldCache?.fileBeanList ?: emptyList()
        }
    }

    override fun fetchDirectoryStream(options: PagingOptions): Flow<List<FileBean>> = flow {
        // Single-Flight：流式入口登记在途任务（key 走既有 batchFlightKey 属性单点维护），
        // 同键并发 fetchDirectory/fetchNextPage 直接复用，避免重复全量拉取；
        // 任务在流完整消费时以最终去重全集完成，中断时以异常完成（join 方拿到明确失败信号而非残卷）
        val flightKey = options.batchFlightKey
        val streamTask = CompletableDeferred<List<FileBean>>()
        val joinedTask = flightMutex.withLock {
            inFlightBatchTasks[flightKey]?.also {
                XLog.i("DirectoryPagingCoordinator: fetchDirectoryStream single-flight hit for key=$flightKey")
            } ?: run {
                inFlightBatchTasks[flightKey] = streamTask
                null
            }
        }
        if (joinedTask != null) {
            // 同键批处理/流在途：等待其全集后一次性发射（与 fetchNextPage join-batch 同语义；
            // 任务产物已格式化去重，不再二次 format）
            emit(joinedTask.await())
            return@flow
        }

        var currentOffset = 0
        var pageCount = 0
        val limit = sessionProvider.requestLimitCount
        val stagedStreamList = ArrayList<FileBean>()
        var latestCount = 0
        var lastPath = emptyList<github.zerorooot.nap511.data.model.PathBean>()
        var isFullyConsumed = false

        XLog.d("DirectoryPagingCoordinator.fetchDirectoryStream start: cid=${options.cid}")

        try {
            while (pageCount < options.maxPages) {
                currentCoroutineContext().ensureActive()
                val batch = fileRepository.getFiles(
                    cid = options.cid,
                    offset = currentOffset,
                    limit = limit,
                    order = options.order.type,
                    asc = options.order.asc,
                    fcMix = options.fcMix
                )
                latestCount = batch.count
                if (batch.path.isNotEmpty()) lastPath = batch.path

                val formatted = formatFileBeanList(batch.fileBeanList)
                stagedStreamList.addAll(batch.fileBeanList)
                currentOffset += batch.fileBeanList.size

                emit(formatted)

                if (batch.fileBeanList.size < limit ||
                    (latestCount > 0 && stagedStreamList.size >= latestCount) ||
                    batch.fileBeanList.isEmpty()
                ) {
                    isFullyConsumed = true
                    break
                }
                pageCount++
                delay(50L.milliseconds)
            }
        } finally {
            flightMutex.withLock { inFlightBatchTasks.remove(flightKey) }
            // Best-Effort 旁路缓存沉淀：若流式完整消费完成且达到完备性，自动提交缓存供后续 UI 直接使用
            if (isFullyConsumed) {
                val deduplicated = formatFileBeanList(stagedStreamList).distinctBy { item ->
                    item.fileId.ifEmpty { item.categoryId.ifEmpty { item.pickCode } }
                }
                // 流式完整消费：同样从头累计，physicalOffset = stagedStreamList.size（原始，未 distinct）。
                // stagedStreamList 定义在 flow 顶层，finally 作用域可见，无需依赖循环内的 batch 变量。
                val finalBean = PagingCache
                    .fromHead(FilesBean(cid = options.cid), stagedStreamList.size, deduplicated)
                    .copy(
                        count = if (latestCount > 0) latestCount else deduplicated.size,
                        order = options.order.type,
                        isAsc = options.order.asc,
                        fcMix = options.fcMix,
                        path = lastPath
                    )
                fileCacheManager.putAndNotify(options.cid, finalBean)
                XLog.i("DirectoryPagingCoordinator: Stream fully consumed, cached ${deduplicated.size} items for cid=${options.cid}, physicalOffset=${finalBean.physicalOffset}")
                streamTask.complete(deduplicated)
            } else if (!streamTask.isCompleted) {
                streamTask.completeExceptionally(
                    CancellationException("fetchDirectoryStream aborted for key=$flightKey")
                )
            }
        }
    }
}
