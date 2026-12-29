package github.zerorooot.nap511.data.repository

import javax.inject.Inject
import github.zerorooot.nap511.util.sharedGson
import javax.inject.Singleton
import com.elvishew.xlog.XLog
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import github.zerorooot.nap511.data.model.AvatarBean
import github.zerorooot.nap511.data.model.Base115Response
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.data.network.client.NetworkClient
import github.zerorooot.nap511.data.network.client.UserSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 账号鉴权与远程 RPC 服务仓储契约
 */
interface AuthRepository {
    /**
     * 校验 115 登录凭证（Cookie）并同步 UserSession 与 Avatar 信息
     */
    suspend fun checkLogin(cookie: String): Result<AvatarBean>

    /**
     * 校验 Aria2 连通性并保存配置
     */
    suspend fun checkAndSaveAria2(
        aria2Url: String,
        aria2Token: String
    ): Result<String>
}

/**
 * 默认生产环境鉴权与 RPC 服务仓储实现
 */
@Singleton
class DefaultAuthRepository(
    private val settingsRepository: SettingsRepository,
    private val okHttpClient: OkHttpClient = NetworkClient.sharedOkHttpClient
) : AuthRepository {

    @Inject
    constructor(settingsRepository: SettingsRepository) : this(
        settingsRepository = settingsRepository,
        okHttpClient = NetworkClient.sharedOkHttpClient
    )
    private val gson = sharedGson
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * 校验 115 登录凭证（Cookie）并同步 UserSession 与 Avatar 信息
     */
    override suspend fun checkLogin(cookie: String): Result<AvatarBean> = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis() / 1000
        val avatarUrl = "https://my.115.com/?ct=ajax&ac=nav&_$timestamp"
        val ua = ConfigKeyUtil.USER_AGENT

        val request = Request.Builder()
            .url(avatarUrl)
            .addHeader("Cookie", cookie)
            .addHeader("User-Agent", ua)
            .get()
            .build()

        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("网络请求失败: HTTP ${response.code}")
                }

                val bodyStr = response.body.string()
                XLog.v("checkLogin avatarResp: $bodyStr")

                val type = object : TypeToken<Base115Response<AvatarBean>>() {}.type
                val result = gson.fromJson<Base115Response<AvatarBean>>(bodyStr, type)

                val rawAvatarBean = result?.data ?: error("验证失败，请重试")

                val expireString = Instant.ofEpochSecond(rawAvatarBean.expire)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                val avatarBean = rawAvatarBean.copy(expireString = expireString)

                // 纯内存态更新 UserSession
                UserSessionManager.updateSession(cookie, avatarBean.userId)
                // 批量持久化：三项配置合并为单 DataStore 事务（原链式 3 次 saveData = 3 次 IO 3 次发射）
                settingsRepository.saveDataBatch(
                    mapOf(
                        ConfigKeyUtil.COOKIE to cookie,
                        ConfigKeyUtil.UID to avatarBean.userId,
                        ConfigKeyUtil.AVATAR_BEAN to gson.toJson(avatarBean)
                    )
                )
                XLog.d("DefaultAuthRepository: checkLogin successful for userId ${avatarBean.userId}")

                avatarBean
            }
        }
    }

    /**
     * 校验 Aria2 连通性并保存配置
     */
    override suspend fun checkAndSaveAria2(
        aria2Url: String,
        aria2Token: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val requestJson = JsonObject().apply {
            addProperty("jsonrpc", "2.0")
            addProperty("id", "nap511")
            addProperty("method", "aria2.getVersion")
            add("params", JsonArray().apply {
                if (aria2Token.isNotEmpty()) add("token:$aria2Token")
            })
        }

        val request = Request.Builder()
            .url(aria2Url)
            .post(requestJson.toString().toRequestBody(jsonMediaType))
            .build()

        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("aria2配置失败, HTTP ${response.code}")
                }

                val bodyStr = response.body.string()
                val bodyJson = JsonParser.parseString(bodyStr).asJsonObject

                if (bodyJson.has("error")) {
                    val errorMsg = bodyJson.getAsJsonObject("error")?.get("message")?.asString
                    error("aria2配置失败, ${errorMsg ?: "未知错误"}")
                } else {
                    settingsRepository.saveData(ConfigKeyUtil.ARIA2_URL, aria2Url)
                    settingsRepository.saveData(ConfigKeyUtil.ARIA2_TOKEN, aria2Token)
                    XLog.d("DefaultAuthRepository: aria2 configured successfully for $aria2Url")
                    "aria2配置成功，请重新下载文件"
                }
            }
        }
    }
}
