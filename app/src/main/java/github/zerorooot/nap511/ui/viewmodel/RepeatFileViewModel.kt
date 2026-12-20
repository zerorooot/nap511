package github.zerorooot.nap511.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.elvishew.xlog.XLog
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.model.CategoryDetailResponse
import github.zerorooot.nap511.data.model.RepeatFileItem
import github.zerorooot.nap511.data.model.RepeatListResponse
import github.zerorooot.nap511.data.model.RepeatStatusData
import github.zerorooot.nap511.data.repository.RepeatRepository
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.screen.file.formatBytes
import github.zerorooot.nap511.util.onFailureToastAndLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

data class RepeatUiState(
    val hasStartedDedup: Boolean = false,
    val statusData: RepeatStatusData? = null,
    val fileList: List<RepeatFileItem> = emptyList(),
    val totalCount: Int = 0,
    val offset: Int = 0,
    val isLoadingList: Boolean = false,
    val isRefreshing: Boolean = false,
    val isListEndReached: Boolean = false,
    val categoryDetail: CategoryDetailResponse? = null
)

@HiltViewModel
class RepeatFileViewModel @Inject constructor(
    private val repeatRepository: RepeatRepository,
    private val toastProvider: ToastProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RepeatUiState())

    /**
     * 「删除空文件」后的延迟刷新任务句柄。
     *
     * 用户连续点击时只保留最后一次：每次先 cancel 旧 Job 再 launch 新 Job，
     * 保证 3 秒倒计时始终从最新一次点击起算，且只发一次刷新请求。
     */
    private var clearEmptyRefreshJob: Job? = null

    // 存储当前选中的文件分类详情（控制弹窗显示）
    private val _categoryDetail = MutableStateFlow<CategoryDetailResponse?>(null)

    val uiState: StateFlow<RepeatUiState> = combine(
        _uiState, _categoryDetail
    ) { state, categoryDetail ->
        state.copy(
            categoryDetail = categoryDetail
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RepeatUiState()
    )

    // 2. 加载状态
    //{"state":false,"msg":"","msg_code":0,"data":{"group_count":0,"file_count":0,"file_size":0}}
    private suspend fun loadStatus() {
        val repeatStatus = repeatRepository.getRepeatStatus()
        XLog.d("repeatStatus: $repeatStatus")
        _uiState.update { it.copy(statusData = repeatStatus.data) }

    }

    private suspend fun refreshListInternal() {
        _uiState.update {
            it.copy(
                isLoadingList = true, offset = 0, isListEndReached = false, isRefreshing = true
            )
        }
        loadStatus()
        val repeatList = getRepeatList(offset = 0)
        //清空list,防止日志里的内容过多
        val copy = repeatList.copy(data = emptyList())
        XLog.v("repeatList: $copy")

        val list = repeatList.data
        val total = repeatList.count.toIntOrNull() ?: 0
        _uiState.update {
            it.copy(
                fileList = list,
                totalCount = total,
                offset = list.size,
                isLoadingList = false,
                isRefreshing = false,
                isListEndReached = list.size >= total || list.isEmpty()
            )
        }
    }

    // 3. 刷新列表（重置 offset 并拉取首页）
    fun refreshList() {
        if (!_uiState.value.hasStartedDedup) {
            _uiState.update { it.copy(isRefreshing = false) }
            toastProvider.showToast("请查重后再刷新页面")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            runCatching {
                refreshListInternal()
            }.onFailureToastAndLog(toastProvider)
            _uiState.update { it.copy(isLoadingList = false, isRefreshing = false) }
        }
    }


    // 4. 触底加载下一页（分页）
    fun loadNextPage() {
        val currentState = _uiState.value
        if (!currentState.hasStartedDedup || currentState.isLoadingList || currentState.isListEndReached) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingList = true, isRefreshing = true) }
            runCatching {
                val repeatList = getRepeatList(offset = currentState.offset)
                val newList = repeatList.data
                val total = repeatList.count.toIntOrNull() ?: 0
                _uiState.update { state ->
                    val updatedList = state.fileList + newList
                    state.copy(
                        fileList = updatedList,
                        totalCount = total,
                        offset = updatedList.size,
                        isLoadingList = false,
                        isRefreshing = false,
                        isListEndReached = updatedList.size >= total || newList.isEmpty()
                    )
                }
            }.onFailureToastAndLog(toastProvider)
            _uiState.update { it.copy(isLoadingList = false, isRefreshing = false) }
        }
    }


    // 5. 触发强制全盘排重
    fun triggerForceRefresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            runCatching {
                val result = repeatRepository.forceRefresh()
                XLog.i("forceRefresh: ${result.state}, message: ${result.message}")

                val success = result.state
                toastProvider.showToast(if (success) "排重任务已提交，请刷新页面查看进度" else result.message)

                if (success) {
                    _uiState.update { it.copy(hasStartedDedup = true) }
                    delay(300.milliseconds)
                    refreshListInternal()
                }
            }.onFailureToastAndLog(toastProvider)
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun dismissCategoryDetail() {
        _categoryDetail.value = null
    }


    // 执行一键去重删除
    fun executeDelete(field: String, order: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            runCatching {
                XLog.i("executeDelete: $field $order")
                val deleteRepeatFiles = repeatRepository.deleteRepeatFiles(field, order)
                XLog.d("deleteRepeatFiles: $deleteRepeatFiles")

                toastProvider.showToast(
                    if (deleteRepeatFiles.state) {
                        "去重指令执行成功"
                    } else {
                        deleteRepeatFiles.message
                    }
                )

                delay(300.milliseconds)
                // 有意与 clearEmptyFile 不对称：一键去重后用户留在查重页看列表，
                // 此处 clearEmpty 只是顺带清目录，不需要「3 秒后刷新文件页」；勿照抄。
                val clearEmpty = repeatRepository.clearEmpty()
                XLog.i("clearEmpty: $clearEmpty")
            }.onFailureToastAndLog(toastProvider)
            _uiState.update { RepeatUiState() }
        }
    }

    fun clearEmptyFile(currentCid: String) {
        // 取消上一次未触发的延迟刷新：连点时只保留最后一次的 3 秒倒计时
        clearEmptyRefreshJob?.cancel()
        clearEmptyRefreshJob = viewModelScope.launch {
            runCatching {
                val clearEmpty = repeatRepository.clearEmpty()
                XLog.i("clearEmpty: $clearEmpty")
                toastProvider.showToast(clearEmpty.message)
                // 删除指令下发后等 3 秒再刷新当前 cid 目录缓存，给服务端留出清理时间
                delay(3_000.milliseconds)
                FileCacheManager.notifyRemoteRefresh(currentCid)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun fetchCategoryDetail(cid: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            runCatching {
                val categoryDetail1 = repeatRepository.getCategoryDetail(cid)
                _categoryDetail.value = categoryDetail1
            }.onFailureToastAndLog(toastProvider)
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    private fun formatRepeatItem(item: RepeatFileItem): RepeatFileItem {
        val ico = when (item.ico) {
            "mp3" -> R.drawable.mp3
            "mp4" -> R.drawable.mp4
            "apk" -> R.drawable.apk
            "iso" -> R.drawable.iso
            "zip", "7z", "rar" -> R.drawable.zip
            "png", "gif", "jpg" -> R.drawable.png
            "txt" -> R.drawable.txt
            "torrent" -> R.drawable.torrent
            else -> R.drawable.other
        }
        val sizeStr = formatBytes(item.fileSize.toLongOrNull() ?: 0L) + " "
        return item.copy(fileIco = ico, fileSizeString = sizeStr)
    }

    private suspend fun getRepeatList(offset: Int): RepeatListResponse {
        val repeatList = repeatRepository.getRepeatList(offset)
        val formattedData = repeatList.data.map { formatRepeatItem(it) }
        return repeatList.copy(data = formattedData)
    }
}