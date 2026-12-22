package github.zerorooot.nap511.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.elvishew.xlog.XLog
import dagger.hilt.android.lifecycle.HiltViewModel
import github.zerorooot.nap511.R
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.data.model.RecycleBean
import github.zerorooot.nap511.data.model.RecycleInfo
import github.zerorooot.nap511.data.network.api.FileApi
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.screen.file.RecycleUiState
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.formatFileSize
import github.zerorooot.nap511.util.onFailureToastAndLog
import github.zerorooot.nap511.util.resolveCoilCacheUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class RecycleViewModel @Inject constructor(
    application: Application,
    private val fileApi: FileApi,
    private val toastProvider: ToastProvider,
    private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

    private val _isRefreshing = MutableStateFlow(false)
    private val _recycleInfo = MutableStateFlow(RecycleInfo())
    private val _recycleFileList = MutableStateFlow<List<RecycleBean>>(emptyList())
    private val _isOpenRecyclePasswordDialog = MutableStateFlow(false)

    val uiState: StateFlow<RecycleUiState> = combine(
        _recycleFileList,
        _isRefreshing,
        _isOpenRecyclePasswordDialog
    ) { recycleFileList, isRefreshing, isOpenPasswordDialog ->
        RecycleUiState(
            recycleFileList = recycleFileList,
            isRefreshing = isRefreshing,
            isOpenRecyclePasswordDialog = isOpenPasswordDialog
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecycleUiState()
    )

    fun getRecycleFileList() {
        if (_recycleFileList.value.isNotEmpty()) {
            return
        }
        viewModelScope.launch {
            try {
                _isRefreshing.value = true
                _recycleInfo.value = fileApi.recycleList()
                val recycleBeanList = _recycleInfo.value.recycleBeanList
                if (recycleBeanList.isNotEmpty()) {
                    // P0-1：本地缩略图缓存路径在 IO 协程批量预解析，组合期零磁盘 I/O
                    val imageLoader = getApplication<Application>().imageLoader
                    _recycleFileList.value = withContext(Dispatchers.IO) {
                        recycleBeanList.map { bean ->
                            val localThumbPath =
                                if (bean.photoThumb.isNotEmpty() && bean.id.isNotEmpty()) {
                                    imageLoader.resolveCoilCacheUrl(bean.id) ?: ""
                                } else {
                                    ""
                                }
                            formatRecycleBean(bean).copy(localThumbPath = localThumbPath)
                        }
                    }
                }

            } catch (e: NullPointerException) {
                toastProvider.showToast("获取文件列表失败，建议更新您的Cookie")
            } catch (e: Exception) {
                e.printStackTrace()
                toastProvider.showToast("${e.message}，请重试～")
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun delete(index: Int) {
        viewModelScope.launch {
            val password = settingsRepository.getDataSuspend(ConfigKeyUtil.PASSWORD, "")
            if (password == "") {
                _isOpenRecyclePasswordDialog.value = true
                return@launch
            }
            delete(index, password)
        }
    }

    fun delete(index: Int, password: String, save: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                val currentList = _recycleFileList.value
                if (index !in currentList.indices) return@launch
                val item = currentList[index]
                val revert = fileApi.recycleClean(item.id, password)
                XLog.i("RecycleViewModel delete $revert")
                val message = if (revert.state) {
                    _recycleFileList.update { list -> list.filterIndexed { i, _ -> i != index } }
                    if (save) {
                        settingsRepository.saveData(ConfigKeyUtil.PASSWORD, password)
                    }
                    "删除成功"
                } else {
                    settingsRepository.saveData(ConfigKeyUtil.PASSWORD, "")
                    "删除失败，${revert.errorMsg}"
                }
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun deleteAll() {
        viewModelScope.launch {
            runCatching {
                val password = settingsRepository.getDataSuspend(ConfigKeyUtil.PASSWORD, "")
                if (password == "") {
                    _isOpenRecyclePasswordDialog.value = true
                    return@launch
                }
                val recycleCleanAll = fileApi.recycleCleanAll(password)
                XLog.i("RecycleViewModel deleteAll $recycleCleanAll")
                val message = if (recycleCleanAll.state) {
                    _recycleFileList.value = emptyList()
                    "清除成功"
                } else {
                    "清除失败，${recycleCleanAll.error}"
                }
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun savePassword(password: String) {
        viewModelScope.launch {
            settingsRepository.saveData(ConfigKeyUtil.PASSWORD, password)
        }
    }

    fun revert(index: Int) {
        viewModelScope.launch {
            runCatching {
                val currentList = _recycleFileList.value
                if (index !in currentList.indices) return@launch
                val item = currentList[index]
                val revert = fileApi.revert(item.id)
                val message = if (revert.state) {
                    XLog.i("RecycleViewModel revert $revert")
                    FileCacheManager.notifyRemoteRefresh(item.cid)
                    _recycleFileList.update { list -> list.filterIndexed { i, _ -> i != index } }
                    "恢复成功"
                } else {
                    "恢复失败，${revert.error}"
                }
                toastProvider.showToast(message)
            }.onFailureToastAndLog(toastProvider)
        }
    }

    fun closeDialog() {
        _isOpenRecyclePasswordDialog.value = false
    }

    fun refresh() {
        _recycleFileList.value = emptyList()
        getRecycleFileList()
    }


    private fun formatRecycleBean(bean: RecycleBean): RecycleBean {
        val modifiedTimeString = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(
            bean.modifiedTime.toLong() * 1000
        )
        val fileSizeString = (bean.fileSize.toLongOrNull() ?: 0L).formatFileSize()
        val ico = computeRecycleIcon(bean)
        return bean.copy(
            modifiedTimeString = modifiedTimeString,
            fileSizeString = fileSizeString,
            fileIco = ico
        )
    }

    private fun computeRecycleIcon(recycleBean: RecycleBean): Int {
        if (recycleBean.type == "2") {
            return R.drawable.folder
        }
        if (recycleBean.iv == 1) {
            return R.drawable.mp4
        }
        return when (recycleBean.ico) {
            "apk" -> R.drawable.apk
            "iso" -> R.drawable.iso
            "torrent" -> R.drawable.torrent
            "rar", "tar", "gz", "7z", "zip", "part", "jar" -> R.drawable.zip
            "gif", "jpg", "png", "jpeg", "bmp", "tif", "svg", "pic", "heic", "dng", "webp" -> R.drawable.png
            "doc", "docx", "xls", "pdf", "ppt", "wps", "dps", "et", "mdb", "reg", "txt", "wri", "rtf", "lrc", "vob", "sub", "srt", "ass", "ssa", "idx", "umd", "xlsx", "xlsm", "xltx", "xltm", "xlam", "xlsb", "odt", "pptx", "ods", "odp", "chm", "pot", "pps", "ppsx", "smi", "vtt", "stl", "sbv", "ttml", "ksc", "snc", "krc", "c", "cpp", "h", "asm", "s", "java", "o", "asp", "aspx", "bat", "bas", "prg", "cmd", "log", "php", "js", "go", "sh", "css", "scss", "sass", "less", "class", "hpp", "cc", "hex", "hxx", "cxx", "c++", "cs", "py", "pl", "pm", "md", "cue", "utf", "dpt", "ofd", "eto", "ets", "mhtml", "mht", "uof", "dot", "wpt", "dotx", "docm", "dotm", "ett", "xlt", "pptm", "ppsm", "potx", "potm", "csv", "xml", "html", "htm" -> R.drawable.txt
            "mp3", "wma", "wav", "midi", "flac", "ram", "ra", "mid", "aac", "m4a", "ape", "au", "ogg", "aif", "aiff", "snd", "voc", "mpa", "cda", "vqf", "wvx", "wmx", "m3u", "m3u8", "ttbl", "ttpl", "tta", "tak", "mpc", "mp+", "mp3pro", "mp1", "mp2", "mac", "xm", "umx", "stm", "s3m", "mtm", "mod", "it", "far", "rmi", "fla", "dts", "dtswav", "awb" -> R.drawable.mp3
            else -> R.drawable.other
        }
    }
}