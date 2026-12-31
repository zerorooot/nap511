package github.zerorooot.nap511.ui.activity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.platform.ToastProvider
import com.elvishew.xlog.XLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@AndroidEntryPoint
class TorrentTaskActivity : androidx.activity.ComponentActivity() {

    @Inject
    lateinit var fileRepository: FileRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var toastProvider: ToastProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            val contentUri = intent.data!!
            lifecycleScope.launch {
                // 种子文件拷贝移入 IO：原 onCreate 主线程逐块 copy，大种子文件卡顿
                val torrentFile = withContext(Dispatchers.IO) {
                    fileFromContentUri(this@TorrentTaskActivity, contentUri)
                }
                if (torrentFile == null) {
                    toastProvider.showToast("读取种子文件失败")
                    moveTaskToBack(true)
                    finishAndRemoveTask()
                    return@launch
                }
                val defaultOfflineCid =
                    settingsRepository.getDataSuspend(ConfigKeyUtil.DEFAULT_OFFLINE_CID, "")
                try {
                    val result = fileRepository.uploadFile(
                        file = torrentFile,
                        targetCid = defaultOfflineCid,
                        mimeType = "application/x-bittorrent"
                    )
                    val message = if (result.state) {
                        "上传种子文件成功,种子文件保存到默认离线保存位置中"
                    } else {
                        "上传种子文件失败,${result.message}"
                    }
                    toastProvider.showToast(message)
                } finally {
                    // 产物清理：临时种子文件上传完毕即删，不在 cacheDir 残留。
                    // NonCancellable 保证协程取消路径（上传中 Activity 销毁）下清理仍执行——
                    // 否则 withContext 在 lifecycleScope 已取消时立即抛 CancellationException 跳过删除，残留临时种子
                    withContext(NonCancellable + Dispatchers.IO) { torrentFile.delete() }
                }
                moveTaskToBack(true)
                finishAndRemoveTask()
            }
        } else {
            moveTaskToBack(true)
            finishAndRemoveTask()
        }
    }

    private fun fileFromContentUri(context: Context, contentUri: Uri): File? {
        val fileName = File(contentUri.path!!).name
        val tempFile = File(context.cacheDir, fileName)
        if (tempFile.exists()) {
            tempFile.delete()
        }
        return runCatching {
            context.contentResolver.openInputStream(contentUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("contentResolver 返回 null 输入流")
            tempFile
        }.getOrElse {
            XLog.e("TorrentTaskActivity: 种子文件拷贝失败", it)
            tempFile.delete()
            null
        }
    }
}
