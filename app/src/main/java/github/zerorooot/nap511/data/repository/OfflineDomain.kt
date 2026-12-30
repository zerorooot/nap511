package github.zerorooot.nap511.data.repository

import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.model.BaseReturnMessage
import github.zerorooot.nap511.data.model.OfflineInfo
import github.zerorooot.nap511.data.model.OfflineListCount
import github.zerorooot.nap511.data.model.OfflineTaskType
import github.zerorooot.nap511.data.model.QuotaBean
import github.zerorooot.nap511.data.model.SignBean
import github.zerorooot.nap511.data.model.TorrentFileBean
import github.zerorooot.nap511.data.network.api.FileApi
import github.zerorooot.nap511.data.network.api.OfflineApi
import github.zerorooot.nap511.data.network.client.UserSessionManager
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * 离线下载域：任务增删查、配额与签名（自 [DefaultFileRepository] 委托拆出）。
 * addOfflineTask 的下载路径设置直接走 fileApi（仓储层 setDownloadPath 为同调用薄包装）。
 */
internal class OfflineDomain(
    private val fileApi: FileApi,
    private val offlineApi: OfflineApi,
) {

    suspend fun getOfflineSign(): SignBean {
        return offlineApi.getSign()
    }

    suspend fun getOfflineTaskCount(): OfflineListCount {
        return offlineApi.taskCount()
    }

    suspend fun getOfflineTaskList(
        uid: String, sign: String, page: Int, offlineTaskType: OfflineTaskType
    ): OfflineInfo {
        return offlineApi.taskList(uid, sign, page, offlineTaskType.stat)
    }

    suspend fun getTorrentTaskList(
        sha1: String,
        sign: String,
        uid: String,
    ): TorrentFileBean {
        return offlineApi.getTorrentTaskList(sha1, sign, uid)
    }

    suspend fun addTorrentTask(
        infoHash: String,
        wanted: String,
        savePath: String,
        uid: String,
        sign: String,
    ): BaseReturnMessage {
        return offlineApi.addTorrentTask(infoHash, wanted, savePath, uid, sign)
    }

    suspend fun quota(): QuotaBean {
        return offlineApi.quota()
    }

    suspend fun addOfflineTask(
        list: List<String>, currentCid: String, offlinePath: String, handle: (Boolean) -> Unit
    ): Pair<Boolean, String> {
        val downloadPath = fileApi.setDownloadPath(currentCid)
        XLog.i("add task downloadPath $downloadPath")
        if (!downloadPath.state) {
            return Pair(false, downloadPath.error)
        }
        // quota 与 sign 无依赖：并行拉取省一次 RTT
        val (quota, signBean) = coroutineScope {
            val quotaDeferred = async { offlineApi.quota() }
            val signDeferred = async { getOfflineSign() }
            quotaDeferred.await() to signDeferred.await()
        }
        val surplus = quota.surplus - list.size

        val map = HashMap<String, String>()
        map["savepath"] = ""
        map["wp_path_id"] = currentCid
        map["uid"] = UserSessionManager.uid
        map["sign"] = signBean.sign
        map["time"] = (System.currentTimeMillis() / 1000).toString()
        list.forEachIndexed { index, s ->
            map["url[$index]"] = s
        }
        val addTask = offlineApi.addTask(map)
        XLog.d("add task addTask $addTask")
        val message = if (addTask.state) {
            "成功将任务添加到‘${offlinePath}’目录，剩余配额${surplus}个"
        } else {
            if (addTask.errorMsg.contains("请验证账号")) {
                handle.invoke(true)
            }
            "任务添加失败，${addTask.errorMsg}"
        }

        return Pair(addTask.state, message)
    }

    suspend fun deleteOfflineTask(body: HashMap<String, String>): BaseReturnMessage {
        return offlineApi.deleteTask(body)
    }

    suspend fun clearOfflineError(): BaseReturnMessage {
        return offlineApi.clearError()
    }

    suspend fun clearOfflineFinish(): BaseReturnMessage {
        return offlineApi.clearFinish()
    }
}