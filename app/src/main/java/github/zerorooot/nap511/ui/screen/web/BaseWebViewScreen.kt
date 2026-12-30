package github.zerorooot.nap511.ui.screen.web

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.BuildConfig
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.util.ConfigKeyUtil

@SuppressLint("SetJavaScriptEnabled")
fun WebView.applyDefaultSettings() {
    settings.apply {
        javaScriptEnabled = true
        loadWithOverviewMode = true
        useWideViewPort = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        domStorageEnabled = true
        textZoom = 100
        // LOAD_DEFAULT——115 网页端为 Next.js 应用，LOAD_NO_CACHE 使每次进入全量重下载数 MB 资源
        cacheMode = WebSettings.LOAD_DEFAULT
        // 混合内容/文件访问收敛（115 为 https、子资源 https；本地 HTML 预览走 data URL 不依赖 file 访问）
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        mediaPlaybackRequiresUserGesture = false
        allowFileAccess = false
        allowContentAccess = false
    }
    settings.userAgentString = ConfigKeyUtil.USER_AGENT
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaseWebViewScreen(
    topAppBarActionButtonOnClick: () -> Unit,
    showTopBarButton: Boolean = true,
    //全局默认窗口边距，能避开系统状态栏、手势操作条、横屏时的屏幕刘海/挖孔避让区（Display Cutout）或侧边导航栏宽度
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    webViewClient: (WebView) -> WebViewClient,
    loadUrl: String
) {
    // WebView 引用持有器（非 state，不触发重组）：供 debug 诊断手动注入取实例
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    var progress by remember { mutableFloatStateOf(0f) }

    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = contentWindowInsets,
        topBar = {
            if (progress < 1f && progress > 0f) {
                // M3E：页面加载进度使用 Wavy 波浪进度条（容器高度 10dp，取代原 2dp 平直条）
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }) { paddingValues ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box {
                AndroidView(
                    modifier = Modifier.fillMaxSize(), factory = { context ->
                        // UA 指纹注入一次性守卫：原实现每次 >10% 进度回调都注入一次
                        // （数十次冗余桥调用；JS 侧 _hook_fixed 幂等但桥开销仍在）
                        var uaHookInjected = false
                        WebView(context).apply {
                            webViewHolder[0] = this
                            this.webViewClient = webViewClient.invoke(this)
                            applyDefaultSettings()
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress / 100f
                                    if (newProgress > 10 && !uaHookInjected) {
                                        uaHookInjected = true
                                        // 1. 环境指纹伪装
                                        view?.evaluateJavascript(
                                            """
                                        (function() {
                                            if (window._hook_fixed) return;
                                            var UA = '${ConfigKeyUtil.USER_AGENT}';
                                            Object.defineProperty(navigator, 'userAgent', { get: function(){ return UA; } });
                                            Object.defineProperty(navigator, 'platform', { get: function(){ return 'Win32'; } });
                                            Object.defineProperty(navigator, 'vendor', { get: function(){ return 'Google Inc.'; } });
                                            window.is115Browser = true;
                                            if(!window.external) window.external = {};
                                            window._hook_fixed = true;
                                        })();
                                        """.trimIndent(), null
                                        )
                                    }
                                }

                                // 2. 网页 Console 日志捕获（拦截 JS 报错，方便 Logcat 过滤排查）
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    val msg = consoleMessage?.message() ?: ""
                                    val source = consoleMessage?.sourceId() ?: ""
                                    val line = consoleMessage?.lineNumber() ?: 0
                                    if (msg.contains("failed") || msg.contains("error") || msg.contains(
                                            "403"
                                        ) || msg.contains("401")
                                    ) {
                                        XLog.e("WebView CRITICAL ERROR: $msg -- From line $line of $source")
                                    } else {
                                        XLog.d("WebView Console [${consoleMessage?.messageLevel()}]: $msg -- From line $line of $source")
                                    }
                                    return true
                                }

                                // 3. 页面 Title 监测（监听 SPA 无刷新路由切换）
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    super.onReceivedTitle(view, title)
                                    XLog.d("WebView Title: $title")
                                }
                            }
                            val headers = HashMap<String, String>()
                            headers["X-Requested-With"] = ""
                            loadUrl(loadUrl, headers)
                        }
                    },
                    onRelease = { webView ->
                        // 离开 Composition 时显式释放 WebView
                        webView.stopLoading()
                        webView.loadUrl("about:blank")
                        webView.clearHistory()
                        webView.removeAllViews()
                        webView.destroy()
                    })

                if (showTopBarButton) {
                    IconButton(
                        onClick = {
                            topAppBarActionButtonOnClick.invoke()
                        },
                        modifier = Modifier
                            .padding(start = 12.dp, top = 8.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "打开侧边栏菜单",
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // debug 诊断手动注入：诊断脚本含点击触发的全 DOM 扫描/观察器/轮询，
                    // 不再随页面加载自动注入，改由此按钮按需开启（Logcat Tag 见脚本头部注释）
                    if (BuildConfig.DEBUG) {
                        IconButton(
                            onClick = {
                                webViewHolder[0]?.let { web ->
                                    web.evaluateJavascript(
                                        loadWebAssetScript(web.context, "webview/web-diag.js"),
                                        null
                                    )
                                    XLog.i("WebView 诊断已手动注入: web-diag.js")
                                }
                            },
                            modifier = Modifier
                                .padding(start = 64.dp, top = 8.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)),
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "注入网页调试诊断（debug）",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WebViewScreen(
    isLogEnabled: Boolean = false,
    onClick: () -> Unit
) {
    var isReady by remember { mutableStateOf(false) }
    val toastProvider = LocalToastProvider.current
    val initialUrl = "https://115.com/storage/allfiles?cid=0&mode=wangpan"
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    // 用于驱动 Compose UI 实时响应当前 URL 的状态
    var currentUrl by remember { mutableStateOf(initialUrl) }
    val rootUrls = remember {
        setOf(
            "https://115.com/?cid=0&offset=0&mode=wangpan",
            "https://115.com/storage/allfiles?cid=0&mode=wangpan",
            "https://115.com/?cid=0&offset=0&tab=&mode=wangpan",
            "https://115.com/storage/allfiles"
        )
    }

    BackHandler(currentUrl !in rootUrls) {
        webViewRef?.let {
            if (it.canGoBack()) {
                it.goBack()
            }
        }
    }
    LaunchedEffect(isLogEnabled) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        WebView.setWebContentsDebuggingEnabled(isLogEnabled)
        setRawCookieString(UserSessionManager.cookie) {
            isReady = true
        }
    }

    if (isReady) {
        BaseWebViewScreen(
            topAppBarActionButtonOnClick = onClick, webViewClient = {
                webViewRef = it
                webViewClient(toastProvider) { u ->
                    currentUrl = u
                }
            }, loadUrl = initialUrl
        )
    }
}