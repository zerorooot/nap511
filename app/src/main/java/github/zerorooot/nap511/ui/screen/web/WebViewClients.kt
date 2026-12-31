package github.zerorooot.nap511.ui.screen.web

import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import com.acsbendi.requestinspectorwebview.RequestInspectorWebViewClient
import com.acsbendi.requestinspectorwebview.WebViewRequest
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.data.network.client.NetworkClient
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.util.ConfigKeyUtil
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val webAssetScriptCache = mutableMapOf<String, String>()

/**
 * 读取 assets 脚本文本并进程内缓存（WebView 注入接收脚本文本而非 URL）。
 * 主线程调用；脚本为小型静态文本，一次性读取后常驻。
 */
internal fun loadWebAssetScript(context: Context, relativePath: String): String =
    webAssetScriptCache.getOrPut(relativePath) {
        context.assets.open(relativePath).bufferedReader().readText()
    }

fun setRawCookieString(rawCookieString: String, isReady: () -> Unit) {
    XLog.d("setRawCookieString start, length: ${rawCookieString.length}")
    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)

    // 只取 key=value 核心部分，彻底移除多余属性
    val cookiePairs = rawCookieString.split(";").map { it.trim() }.filter { it.contains("=") }
    val domains = arrayOf(".115.com", "115.com", "webapi.115.com", "cdnassets.115.com", "anxia.com")

    cookieManager.removeAllCookies {
        cookiePairs.forEach { pair ->
            domains.forEach { domain ->
                // Domain 按目标域匹配：115 系共用 .115.com 覆盖子域；anxia 等异域
                // 传 .115.com 会被浏览器静默拒绝，导致该域登录态从未注入成功
                val cookieDomain =
                    if (domain.endsWith("115.com")) ".115.com" else domain
                cookieManager.setCookie("https://$domain", "$pair; Domain=$cookieDomain; Path=/")
            }
        }
        // 强制注入旧版模式标记，规避 Next.js 兼容性黑洞
        cookieManager.setCookie("https://115.com", "OO_V=2014; Domain=.115.com; Path=/")

        cookieManager.flush()
        XLog.d("setRawCookieString finished with OO_V=2014")
        isReady.invoke()
    }
}

private val logKeywords = listOf(
    ".js", ".css", "/api/", "upload", "offline",
    "files", "task", "ajax", "dialog"
)

fun webViewClient(toastProvider: ToastProvider, onUrl: (String) -> Unit): WebViewClient {
    return object : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView, request: WebResourceRequest
        ): WebResourceResponse? {
            val url = request.url.toString()
            val method = request.method
            val headers = request.requestHeaders

            // 追踪关键资源加载与 API 请求（特别是上传、离线、任务、配置接口）
            if ((url.contains("115.com") || url.contains("anxia.com")) &&
                logKeywords.any { url.contains(it) }
            ) {
                XLog.d("WebView Request [$method]: $url")
            }

            if (headers.containsKey("X-Requested-With")) {
                val newHeaders = HashMap(headers)
                newHeaders.remove("X-Requested-With")
                // 注意：如果只是返回 null，WebView 仍会发送原请求。
                // 这里我们仅做日志记录，具体修改 headers 可能需要拦截并重新发起（略复杂）
                XLog.v("WebView stripped X-Requested-With for $url")
            }
            return null
        }

        // 页面开始加载时获取 URL
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            url?.let { onUrl.invoke(it) }
            XLog.d("WebView Page Started: $url")
        }

        // 页面加载完成时确认 URL（处理重定向后的最终地址）
        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            view?.url?.let { onUrl.invoke(it) }
            XLog.d("WebView Page Finished: $url")

            // 核心 UI 修复逻辑（跨版本兼容与样式重置）：脚本迁 assets/webview/115-core-fix.js，
            // 高度等动态值由 JS 运行时取 window.innerHeight 插值
            view?.let {
                it.evaluateJavascript(
                    loadWebAssetScript(it.context, "webview/115-core-fix.js"),
                    null
                )
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: android.webkit.SslErrorHandler?,
            error: android.net.http.SslError?
        ) {
            // SSL 错误无条件放行 = 会话 Cookie 可被 MITM 窃取；改 cancel（合法证书链不受影响，仅异常证书切断）
            XLog.w("AllWebView: SSL error rejected (handler.cancel)")
            handler?.cancel()
        }

        override fun onReceivedError(
            view: WebView?, request: WebResourceRequest?, error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            XLog.e("WebView Error: ${error?.description} (code: ${error?.errorCode}) for URL: ${request?.url}")
            if (request?.isForMainFrame == true) {
                toastProvider.showToast("网页加载错误: ${error?.description}")
            }
        }

        override fun onReceivedHttpError(
            view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            if (request?.url.toString().contains("115.com")) {
                XLog.e("WebView HTTP Error: ${errorResponse?.statusCode} for URL: ${request?.url}")
            }
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            // 应对单页应用（SPA）无刷新路由切换时的 URL 变化
            view?.url?.let { onUrl.invoke(it) }
        }
    }
}

fun loginWebViewClient(
    onCookieCaptured: ((String) -> Unit)? = null
): WebViewClient {
    // 登录路径直继 WebViewClient：仅做 cookie 捕获，不经请求录制基类——
    // 登录页不再被注入 JS 录制脚本，消除登录态请求被 dump 的隐私面与每请求拦截开销
    return object : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView, webViewRequest: WebResourceRequest
        ): WebResourceResponse? {
            var cookie: String? = null
            val urlList = setOf(
                "https://115.com/storage/netdisk",
                "https://115.com/storage/allfiles",
                "https://115.com/storage/netdisk?cid=0&mode=wangpan",
                "https://115.com/?cid=0&offset=0&mode=wangpan",
                "https://my.115.com/?ct=guide&ac=status"
            )

            val url = webViewRequest.url.toString()
            if (url in urlList) {
                cookie = CookieManager.getInstance().getCookie(url)
                XLog.v("WebView captured cookie for ${runCatching { url.toUri().host }.getOrNull()}, len=${cookie?.length}")
            }

            if (cookie != null) {
                onCookieCaptured?.invoke(cookie)
            }
            // 不做请求拦截替换，透传（WebViewClient 默认语义）
            return null
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            url?.let {
                val cookie = CookieManager.getInstance().getCookie(it)
                if (!cookie.isNullOrBlank()) {
                    XLog.d("loginWebViewClient onPageFinished cookie length: ${cookie.length}")
                }
            }
            // 登录页面也注入诊断，防止登录也白屏
            view?.evaluateJavascript(
                "(function() { return {url: window.location.href, title: document.title, elements: document.getElementsByTagName('*').length}; })();"
            ) { result -> XLog.v("LOGIN_DIAG_DATA: $result") }
        }
    }

}

fun captchaWebViewClient(
    webView: WebView,
    toastProvider: ToastProvider,
    handleOfflineTask: (() -> Unit)? = null,
    nav: (Boolean) -> Unit,
): WebViewClient {
    return object : RequestInspectorWebViewClient(webView) {
        override fun shouldInterceptRequest(
            view: WebView, webViewRequest: WebViewRequest
        ): WebResourceResponse? {
            //磁力链接验证
            if ("https://webapi.115.com/user/captcha" == webViewRequest.url) {
                if (check("https://webapi.115.com/user/captcha", webViewRequest, nav)) {
                    handleOfflineTask?.invoke()
                    toastProvider.showToast("验证账号成功，重新添加链接中")
                }
            }
            //视频验证
            if ("https://115vod.com/webapi/user/captcha" == webViewRequest.url) {
                if (check("https://115vod.com/webapi/user/captcha", webViewRequest, nav)) {
                    toastProvider.showToast("视频验证成功~")
                }
            }
            return super.shouldInterceptRequest(view, webViewRequest)
        }
    }
}

/** 验证码接口响应大小守卫上限：响应仅数百字节 JSON，超限视为异常不全量读取 */
private const val MAX_CHECK_RESPONSE_BYTES = 64 * 1024

private fun check(
    url: String, webViewRequest: WebViewRequest, nav: (Boolean) -> Unit
): Boolean {
    val httpClient = NetworkClient.sharedOkHttpClient
    val a = Request.Builder().url(url).method("POST", webViewRequest.body.toRequestBody())
    webViewRequest.headers.forEach { (t, u) -> a.addHeader(t, u) }
    //移除web添加的cookie
    a.removeHeader("cookie")
    a.addHeader("cookie", UserSessionManager.cookie)

    val verified = httpClient.newCall(a.build()).execute().use { response ->
        val body = response.body
        // chunked 响应 contentLength() == -1（长度未知），原实现把 -1 判为异常恒返 false——
        // 若 115 验证码接口以 chunked 响应则验证永远失败；改 byteStream 限读：
        // 至多读 上限+1 字节，超限即视为过大按未验证处理，长度已知与 chunked 两种响应皆兼容
        val input = body.byteStream()
        val buffer = ByteArray(MAX_CHECK_RESPONSE_BYTES + 1)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read == -1) break
            total += read
        }
        if (total > MAX_CHECK_RESPONSE_BYTES) {
            XLog.w("captchaWebViewClient 响应过大: 读取 $total 字节 > 上限 $MAX_CHECK_RESPONSE_BYTES，按未验证处理")
            return@use false
        }
        val string = String(buffer, 0, total, Charsets.UTF_8)
        XLog.d("captchaWebViewClient $string")
        string.contains("{\"state\":true}")
    }
    // 终态单发：原实现 false→true 连发两次导航回调
    nav.invoke(verified)
    return verified
}
