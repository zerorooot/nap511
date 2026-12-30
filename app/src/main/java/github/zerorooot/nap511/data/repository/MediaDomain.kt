package github.zerorooot.nap511.data.repository

import com.elvishew.xlog.XLog
import com.google.gson.JsonParser
import github.zerorooot.nap511.data.network.api.FileApi
import github.zerorooot.nap511.data.network.client.NetworkClient
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.crypto.Sha1Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

/**
 * 媒体/下载域：115 下载链接解析（m115 加解密）、直读字节与音频取链
 * （自 [DefaultFileRepository] 委托拆出）。
 */
internal class MediaDomain(
    private val fileApi: FileApi,
) {

    fun getDownloadUrl(pickCode: String, fileId: String): String? {
        val sha1Util = Sha1Util()
        val okHttpClient = NetworkClient.sharedOkHttpClient
        val tm = System.currentTimeMillis() / 1000
        val m115Encode = sha1Util.m115_encode(pickCode, tm)
        val map = FormBody.Builder().add("data", m115Encode.data).build()

        val request: Request =
            Request.Builder().url("https://proapi.115.com/app/chrome/downurl?t=$tm")
                .addHeader("cookie", UserSessionManager.cookie)
                .addHeader("Content-Type", "application/x-www-form-urlencoded").addHeader(
                    "User-Agent",
                    ConfigKeyUtil.USER_AGENT
                ).post(map).build()

        val response = okHttpClient.newCall(request).execute()

        val returnJson = JsonParser.parseString(response.body.string()).asJsonObject
        XLog.v("FileRepository getDownloadUrl returnJson $returnJson")

        val data = returnJson.get("data").asString
        val m115Decode = sha1Util.m115_decode(data, m115Encode.key)
        XLog.v("FileRepository getDownloadUrl m115Decode $m115Decode")

        //{"fileId":{"file_name":"a","file_size":"0","pick_code":"pick_code","url":false}}
        val downloadUrl = try {
            JsonParser.parseString(m115Decode).asJsonObject.getAsJsonObject(fileId)
                .getAsJsonObject("url").get("url").asString
        } catch (e: Exception) {
            // 只记异常类名：消息可能夹带解密 JSON 片段；并避免 catch 内二次解析畸形串导致未捕获再抛
            XLog.e("FileRepository getDownloadUrl error: ${e::class.java.simpleName}")
            null
        }
        XLog.i("FileRepository getDownloadUrl downloadUrl $downloadUrl")
        return downloadUrl;
    }

    suspend fun getDownloadBytes(pickCode: String, fileId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val downloadUrl = getDownloadUrl(pickCode, fileId) ?: return@withContext null
            val okHttpClient = NetworkClient.sharedOkHttpClient
            val requestDownload: Request =
                Request.Builder().url(downloadUrl).addHeader("cookie", UserSessionManager.cookie)
                    .addHeader("Content-Type", "application/x-www-form-urlencoded").addHeader(
                        "User-Agent",
                        ConfigKeyUtil.USER_AGENT
                    ).get().build()
            // response.use 保证 body 关闭——原返回裸 byteStream 而 Response 永不 close，
            // readBytes 到 EOF 后连接不归还连接池，每次网页预览泄漏一条连接/FD
            okHttpClient.newCall(requestDownload).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                response.body.bytes()
            }
        }

    suspend fun music(pickCode: String): String {
        val musicBean = fileApi.music(pickCode, "weixin", "json")
        XLog.d("DefaultFileRepository.music pickCode=$pickCode, state=${musicBean.state}, url=${musicBean.url}, audioUrl=${musicBean.audioUrl}")
        return musicBean.url.ifBlank { musicBean.audioUrl }
    }
}