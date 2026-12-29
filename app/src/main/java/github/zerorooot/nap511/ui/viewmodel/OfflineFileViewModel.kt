package github.zerorooot.nap511.ui.viewmodel

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.data.model.LocationBean
import github.zerorooot.nap511.data.model.OfflineInfo
import github.zerorooot.nap511.data.model.OfflineListCount
import github.zerorooot.nap511.data.model.OfflineTask
import github.zerorooot.nap511.data.model.OfflineTaskType
import github.zerorooot.nap511.data.model.QuotaBean
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.formatFileSize
import github.zerorooot.nap511.util.onFailureToastAndLog
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

/**
 * 离线文件页面的纯 UI 状态封装
 */
data class OfflineFileUiState(
    val offlineInfo: OfflineListCount = OfflineListCount(),
    val isRefreshing: Boolean = false,
    val downloadingList: List<OfflineTask> = emptyList(),
    val failedList: List<OfflineTask> = emptyList(),
    val completedList: List<OfflineTask> = emptyList(),
)

@HiltViewModel
class OfflineFileViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    private val toastProvider: ToastProvider,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _isRefreshing = MutableStateFlow(false)
    private var downloadingTask by mutableStateOf(OfflineInfo())
    private val _downloadingList = MutableStateFlow<List<OfflineTask>>(emptyList())

    private var failedTask by mutableStateOf(OfflineInfo())
    private val _failedList = MutableStateFlow<List<OfflineTask>>(emptyList())

    private var completedTask by mutableStateOf(OfflineInfo())
    private val _completedList = MutableStateFlow<List<OfflineTask>>(emptyList())

    private val _offlineInfo = MutableStateFlow(OfflineListCount())

    private val _quotaBean = MutableStateFlow(QuotaBean(1500, 1500))
    var quotaBean = _quotaBean.asStateFlow()

    val urlText = mutableStateOf("")
    var selectedTask = mutableStateOf<OfflineTask?>(null)
    var selectedPage = mutableIntStateOf(0)

    private var currentLocation = hashMapOf<Int, LocationBean>()

    fun setListLocation(page: Int, state: Any) {
        val [index, offset] = when (state) {
            is LazyListState -> state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
            is LazyGridState -> state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
            else -> return
        }
        currentLocation[page] = LocationBean(index, offset)
    }

    fun getListLocation(page: Int): LocationBean {
        return currentLocation[page] ?: LocationBean(0, 0)
    }

    val uiState: StateFlow<OfflineFileUiState> = combine(
        _offlineInfo,
        _isRefreshing,
        _downloadingList,
        _failedList,
        _completedList,
    ) { values: Array<Any?> ->
        val offlineInfo = values[0] as OfflineListCount
        val refreshing = values[1] as Boolean

        @Suppress("UNCHECKED_CAST")
        val downloadingList = values[2] as List<OfflineTask>

        @Suppress("UNCHECKED_CAST")
        val failedList = values[3] as List<OfflineTask>

        @Suppress("UNCHECKED_CAST")
        val completedList = values[4] as List<OfflineTask>

        OfflineFileUiState(
            offlineInfo = offlineInfo,
            isRefreshing = refreshing,
            downloadingList = downloadingList,
            failedList = failedList,
            completedList = completedList,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = OfflineFileUiState()
    )


    /**
     * 按 infoHash 跨三列表查找任务（NavKey 轻量化配套：路由仅携带 hash，
     * 详情页经此单点读取）。读源 MutableStateFlow 而非 uiState——后者
     * WhileSubscribed 无订阅时回退 initialValue，弹窗路由下不可靠。
     */
    fun findTaskByInfoHash(infoHash: String): OfflineTask? =
        _downloadingList.value.firstOrNull { it.infoHash == infoHash }
            ?: _failedList.value.firstOrNull { it.infoHash == infoHash }
            ?: _completedList.value.firstOrNull { it.infoHash == infoHash }

    /**
     * 首次进入页面时加载（若三项均为空则触发请求）
     */
    fun getOfflineFileList() {
        if (_downloadingList.value.isNotEmpty() ||
            _failedList.value.isNotEmpty() ||
            _completedList.value.isNotEmpty()
        ) {
            return
        }
        refresh()
    }

    /**
     * 并行请求获取三类列表数据
     */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            runCatching {
                coroutineScope {
                    val uid = UserSessionManager.uid
                    val sign = fileRepository.getOfflineSign().sign

                    // 1. 并行发起网络请求并直接在内部处理格式化，减少 refresh 函数内的重置逻辑
                    val infoDeferred = async { fileRepository.getOfflineTaskCount() }
                    val downloadingDeferred =
                        async {
                            fetchTaskListAndProcess(
                                uid,
                                sign,
                                OfflineTaskType.DownloadingList
                            )
                        }
                    val failedDeferred =
                        async { fetchTaskListAndProcess(uid, sign, OfflineTaskType.FailedList) }
                    val completedDeferred =
                        async { fetchTaskListAndProcess(uid, sign, OfflineTaskType.CompletedList) }

                    // 2. 集中等待结果
                    val downloadingRes = downloadingDeferred.await()
                    val failedRes = failedDeferred.await()
                    val completedRes = completedDeferred.await()
                    val infoRes = infoDeferred.await()

                    // 3. 分离并统一更新 UI 状态
                    updateTasksState(downloadingRes, failedRes, completedRes)

                    _offlineInfo.value = infoRes
                }
            }.onFailureToastAndLog(toastProvider, customMsg = "刷新离线任务列表失败")
            _isRefreshing.value = false
        }
    }

    /**
     * 拆分提取：拉取指定类型任务列表并格式化数据
     */
    private suspend fun fetchTaskListAndProcess(
        uid: String,
        sign: String,
        type: OfflineTaskType
    ): OfflineInfo {
        val result = fileRepository.getOfflineTaskList(uid, sign, 1, type)
        val formattedTasks = result.tasks.map { formatOfflineTask(it) }
        return result.copy(tasks = formattedTasks)
    }

    /**
     * 拆分提取：更新各项列表的状态
     */
    private fun updateTasksState(
        downloading: OfflineInfo,
        failed: OfflineInfo,
        completed: OfflineInfo
    ) {
        downloadingTask = downloading
        _downloadingList.value = downloading.tasks

        failedTask = failed
        _failedList.value = failed.tasks

        completedTask = completed
        _completedList.value = completed.tasks
    }

    /**
     * 分页加载更多任务列表（通用函数）
     */
    fun getMoreTaskList(offlineInfo: OfflineInfo, type: OfflineTaskType) {
        if (offlineInfo.isLoadedComplete) return
        // 1. 读取对应类型的分页状态
        val [currentPage, maxPage] = Pair(
            offlineInfo.page,
            offlineInfo.pageCount
        )
        if (maxPage == 1 || _isRefreshing.value) {
            return
        }
        if (currentPage == maxPage) {
            toastProvider.showToast("加载完毕")
            when (type) {
                OfflineTaskType.DownloadingList -> downloadingTask =
                    downloadingTask.copy(isLoadedComplete = true)

                OfflineTaskType.FailedList -> failedTask = failedTask.copy(isLoadedComplete = true)
                OfflineTaskType.CompletedList -> completedTask =
                    completedTask.copy(isLoadedComplete = true)
            }
            return
        }

        _isRefreshing.value = true
        viewModelScope.launch {
            runCatching {
                val uid = UserSessionManager.uid
                val sign = fileRepository.getOfflineSign().sign
                val nextPage = currentPage + 1
                val res = fileRepository.getOfflineTaskList(uid, sign, nextPage, type)
                if (res.state) {
                    val formattedTasks = res.tasks.map { formatOfflineTask(it) }
                    // 5. 追加新数据并更新页码
                    applyTaskResult(type, res.copy(tasks = formattedTasks))
                }
            }.onFailureToastAndLog(toastProvider, customMsg = "加载下一页失败")
            _isRefreshing.value = false
        }
    }

    // 辅助方法：更新对应的 List StateFlow 与页数状态
    private fun applyTaskResult(
        type: OfflineTaskType,
        offlineInfo: OfflineInfo
    ) {
        val newTasks = offlineInfo.tasks
        when (type) {
            OfflineTaskType.DownloadingList -> {
                downloadingTask = offlineInfo
                _downloadingList.update { it + newTasks }
            }

            OfflineTaskType.FailedList -> {
                failedTask = offlineInfo
                _failedList.update { it + newTasks }
            }

            OfflineTaskType.CompletedList -> {
                completedTask = offlineInfo
                _completedList.update { it + newTasks }
            }
        }
    }

    // 供外部快捷调用的 3 个方法
    fun loadMoreDownloadingTasks() =
        getMoreTaskList(downloadingTask, OfflineTaskType.DownloadingList)

    fun loadMoreFailedTasks() = getMoreTaskList(failedTask, OfflineTaskType.FailedList)
    fun loadMoreCompletedTasks() = getMoreTaskList(completedTask, OfflineTaskType.CompletedList)

    private fun formatOfflineTask(task: OfflineTask): OfflineTask {
        val timeString = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(
            task.addTime * 1000
        )
        val sizeString = task.size.formatFileSize()
        val percentString = when (task.status) {
            2 -> "✅下载成功"
            -1 -> "❎下载失败"
            else -> "⬇${task.percentDone.toInt()}%"
        }
        return task.copy(
            timeString = timeString,
            sizeString = sizeString,
            percentString = percentString
        )
    }

    fun clearFinish() {
        viewModelScope.launch {
            runCatching {
                val clearFinish = fileRepository.clearOfflineFinish()
                if (clearFinish.state) {
                    refresh()
                    "清除成功"
                } else {
                    "清除失败，${clearFinish.errorMsg}"
                }
            }.onSuccess { message ->
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun clearError() {
        viewModelScope.launch {
            runCatching {
                val clearError = fileRepository.clearOfflineError()
                if (clearError.state) {
                    refresh()
                    "清除成功"
                } else {
                    "清除失败，${clearError.errorMsg}"
                }
            }.onSuccess { message ->
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun quota() {
        viewModelScope.launch {
            runCatching {
                fileRepository.quota()
            }.onSuccess { quotaData ->
                _quotaBean.value = quotaData
            }.onFailureToastAndLog(toastProvider)
        }
    }

    /** 被"请验证账号"打断、待重提的任务（含目标目录）；仅存内存：验证完成后自动重提，成功即清 */
    private data class PendingRetry(
        val list: List<String>,
        val cid: String,
        val path: String,
    )

    private var pendingRetry: PendingRetry? = null

    fun addTask(list: List<String>, currentCid: String, path: String, handle: (Boolean) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val addOfflineTask =
                    fileRepository.addOfflineTask(list, currentCid, path) { needVerify ->
                        // 需验证时暂存任务与目标目录，验证完成后由 retryPendingTask 自动重提
                        if (needVerify) {
                            pendingRetry = PendingRetry(list, currentCid, path)
                        }
                        handle(needVerify)
                    }
                toastProvider.showToast(addOfflineTask.second)
                if (addOfflineTask.first) {
                    //清空缓存
                    settingsRepository.saveData(
                        ConfigKeyUtil.CURRENT_OFFLINE_TASK,
                        ""
                    )
                }
            }.onFailureToastAndLog(toastProvider)
        }
    }

    /**
     * 验证完成后自动重提被"请验证账号"打断的任务。
     * 重提成功即清 pending；非验证类失败保留 pending（下次验证成功仍可重提）；
     * 仍需验证时回调 true，由调用方导航到验证页。
     */
    fun retryPendingTask(onNeedVerify: (Boolean) -> Unit) {
        val pending = pendingRetry ?: return
        viewModelScope.launch {
            runCatching {
                val result = fileRepository.addOfflineTask(
                    pending.list,
                    pending.cid,
                    pending.path
                ) { needVerify ->
                    if (needVerify) {
                        onNeedVerify(true)
                    }
                }
                toastProvider.showToast(result.second)
                if (result.first) {
                    pendingRetry = null
                }
            }.onFailureToastAndLog(toastProvider)
        }
    }


    fun delete(offlineTask: OfflineTask) {
        viewModelScope.launch {
            runCatching {
                val map = hashMapOf("hash[0]" to offlineTask.infoHash)
                map["uid"] = settingsRepository.getDataSuspend(ConfigKeyUtil.UID, "")
                map["sign"] = fileRepository.getOfflineSign().sign
                map["time"] = (System.currentTimeMillis() / 1000).toString()
                val deleteTask = fileRepository.deleteOfflineTask(map)
                if (deleteTask.state) {
                    refresh()
                    "删除成功"
                } else {
                    "删除失败，${deleteTask.errorMsg}"
                }
            }.onSuccess { message ->
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }
}
