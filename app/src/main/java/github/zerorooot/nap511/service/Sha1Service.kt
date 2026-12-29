package github.zerorooot.nap511.service


import android.app.Service
import github.zerorooot.nap511.util.sharedGson
import android.content.Intent
import android.os.IBinder
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.google.gson.JsonArray
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import github.zerorooot.nap511.data.model.FileBean
import github.zerorooot.nap511.data.repository.FileRepository
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.data.network.client.NetworkClient
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.ToastProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@AndroidEntryPoint
class Sha1Service : Service() {
    private val okHttpClient = NetworkClient.sharedOkHttpClient

    @Inject
    lateinit var fileRepository: FileRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var toastProvider: ToastProvider

    // 本服务仅经 startService 启动（无绑定场景）；返回 null 而非 TODO()——
    // 原实现一旦被绑定即抛 NotImplementedError 硬崩溃
    override fun onBind(intent: Intent?): IBinder? = null


    private val serviceScope =
        CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent?.getStringExtra(ConfigKeyUtil.COMMAND)
        serviceScope.launch {
            when (command) {
                ConfigKeyUtil.SENT_TO_ARIA2 -> {
                    val fileBeanList =
                        arrayListOf(
                            sharedGson.fromJson(
                                intent.getStringExtra("list"),
                                FileBean::class.java
                            )
                        )
                    val downloadUrl = getDownloadUrl(fileBeanList)
                    sendToAria2(downloadUrl)
                }
            }
        }

        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }


    private fun getDownloadUrl(
        fileBeanList: ArrayList<FileBean>,
    ): ArrayList<String> {
        val list = arrayListOf<String>()
        fileBeanList.forEach { fileBean ->
            val response = fileRepository.getDownloadUrl(fileBean.pickCode, fileBean.fileId)
            response?.let {
                list.add(it)
            }
        }
        return list
    }

    /**
     *
    {
    "jsonrpc": "2.0",
    "method": "aria2.addUri",
    "id": 1,
    "params": [
    "token:xxx",
    [
    "xxx"
    ],
    {
    "header": "User-Agent:Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/83.0.4103.61 Safari/537.36 115Browser/23.9.3.6"
    }
    ]
    }
     */
    private suspend fun sendToAria2(fileBeanDownloadList: ArrayList<String>) {
        val aria2Token = settingsRepository.getDataSuspend(ConfigKeyUtil.ARIA2_TOKEN, "")
        val aria2Url = settingsRepository.getDataSuspend(
            ConfigKeyUtil.ARIA2_URL,
            ""
        ) + "?tm=${System.currentTimeMillis()}"

        val paramsJsonArray = JsonArray()
        if (aria2Token != "") {
            paramsJsonArray.add("token:$aria2Token")
        }

        val urlJsonArray = JsonArray()
        fileBeanDownloadList.forEach { i -> urlJsonArray.add(i) }
        paramsJsonArray.add(urlJsonArray)


        val headerArray = JsonArray()
        headerArray.add("User-Agent: ${ConfigKeyUtil.USER_AGENT}")
//        headerArray.add("Referer: https://115.com/")
//        headerArray.add("Cookie: ${UserSessionManager.cookie}")
        val headersJsonObject = JsonObject()
        headersJsonObject.add(
            "header",
            headerArray
        )

        paramsJsonArray.add(headersJsonObject)

        val jsonObject = JsonObject()
        jsonObject.addProperty("jsonrpc", "2.0")
        jsonObject.addProperty("method", "aria2.addUri")
        jsonObject.addProperty("id", "nap511")

        jsonObject.add("params", paramsJsonArray)


        val request: Request = Request
            .Builder()
            .url(aria2Url)
            .post(
                jsonObject.toString()
                    .toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            )
            .build()


        val message = try {
            val response = okHttpClient.newCall(request).execute()
            val bodyJson = JsonParser.parseString(response.body.string()).getAsJsonObject()
            XLog.v("aria2 json $bodyJson")
            if (bodyJson.has("error")) {
                "下载失败，${
                    bodyJson.getAsJsonObject("error").get("message").asString
                }"
            } else {
                "发送成功!"
            }
        } catch (e: Exception) {
            e.printStackTrace()
            "下载失败！${e.message}"
        }

        toastProvider.showToast(message)

    }

}