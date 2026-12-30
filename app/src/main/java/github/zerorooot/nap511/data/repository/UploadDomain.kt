package github.zerorooot.nap511.data.repository

import com.elvishew.xlog.XLog
import com.google.gson.reflect.TypeToken
import github.zerorooot.nap511.data.model.Base115Response
import github.zerorooot.nap511.data.model.InitUploadBean
import github.zerorooot.nap511.data.model.UploadBean
import github.zerorooot.nap511.data.network.client.NetworkClient
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.util.sharedGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * 上传域：本地文件两段式上传（sampleinitupload → OSS）
 * （自 [DefaultFileRepository] 委托拆出）。
 */
internal class UploadDomain {

    /**
     * 上传本地文件到 115 目录
     * @param file 要上传的本地文件
     * @param targetCid 115 目标目录 CID
     * @param uploadFileName 自定义上传文件名（默认使用 file.name）
     * @param mimeType 文件的 MIME 类型
     */
    suspend fun uploadFile(
        file: File,
        targetCid: String,
        uploadFileName: String,
        mimeType: String
    ): Base115Response<UploadBean> = withContext(Dispatchers.IO) {
        // 先取一次会话快照，保证 uid 与 cookie 来自同一次会话，避免跨字段撕裂
        val session = UserSessionManager.session.value
        val uid = session.uid
        val cookie = session.cookie
        val gson = sharedGson

        val initUrl = "https://uplb.115.com/3.0/sampleinitupload.php"
        val postBody =
            "userid=$uid&filename=$uploadFileName&filesize=${file.length()}&target=U_1_$targetCid"
                .toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType())

        val initRequest = Request.Builder()
            .url(initUrl)
            .addHeader("cookie", cookie)
            .addHeader("User-Agent", ConfigKeyUtil.USER_AGENT)
            .post(postBody)
            .build()

        val response = NetworkClient.sharedOkHttpClient.newCall(initRequest).execute()
        if (!response.isSuccessful) {
            XLog.e("FileRepository.uploadFile: 初始化上传失败, Code: ${response.code}")
            return@withContext Base115Response(
                state = false,
                message = "初始化上传失败 (HTTP ${response.code})"
            )
        }

        val bodyString = response.body.string()
        val initUploadBean = runCatching {
            gson.fromJson(bodyString, InitUploadBean::class.java)
        }.getOrNull()

        if (initUploadBean == null || initUploadBean.host.isBlank()) {
            XLog.e("FileRepository.uploadFile: 解析初始化上传响应失败: $bodyString")
            return@withContext Base115Response(state = false, message = "解析初始化上传结果失败")
        }

        val requestBody: RequestBody = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("name", uploadFileName)
            .addFormDataPart("key", initUploadBean.key)
            .addFormDataPart("policy", initUploadBean.policy)
            .addFormDataPart("OSSAccessKeyId", initUploadBean.oSSAccessKeyId)
            .addFormDataPart("success_action_status", "200")
            .addFormDataPart("callback", initUploadBean.callback)
            .addFormDataPart("signature", initUploadBean.signature)
            .addFormDataPart(
                "file",
                uploadFileName,
                file.asRequestBody(mimeType.toMediaType())
            )
            .build()

        val uploadRequest = Request.Builder()
            .url(initUploadBean.host)
            .addHeader("origin", "https://115.com")
            .addHeader("referer", "https://115.com")
            .addHeader("cookie", cookie)
            .addHeader("User-Agent", ConfigKeyUtil.USER_AGENT)
            .post(requestBody)
            .build()

        val uploadResponse = NetworkClient.sharedOkHttpClient.newCall(uploadRequest).execute()
        if (!uploadResponse.isSuccessful) {
            XLog.e("FileRepository.uploadFile: 上传文件至 OSS 失败, Code: ${uploadResponse.code}")
            return@withContext Base115Response(
                state = false,
                message = "上传文件失败 (HTTP ${uploadResponse.code})"
            )
        }

        val uploadBody = uploadResponse.body.string()

        val type = object : TypeToken<Base115Response<UploadBean>>() {}.type
        val result = gson.fromJson<Base115Response<UploadBean>>(uploadBody, type)

        runCatching {
            result
        }.getOrElse {
            Base115Response(state = false, message = "解析上传响应失败")
        }
    }
}