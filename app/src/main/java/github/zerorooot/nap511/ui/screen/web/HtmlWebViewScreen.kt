package github.zerorooot.nap511.ui.screen.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import github.zerorooot.nap511.ui.components.bar.BaseTopAppBar
import github.zerorooot.nap511.ui.components.common.HtmlWebViewTopBarDropdownMenu
import github.zerorooot.nap511.ui.components.common.MenuItemAction
import github.zerorooot.nap511.ui.components.bar.TopAppBarSearch
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.util.runSwallowingErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.Charset

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlWebViewScreen(
    byteArray: ByteArray,
    title: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }

    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var matchCount by remember { mutableIntStateOf(0) }
    var currentMatchIndex by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }

    var currentEncoding by remember { mutableStateOf("UTF-8") }
    var showEncodingDialog by remember { mutableStateOf(false) }

    // 全量解码移出主线程：大 HTML 文件的 String(byteArray, charset) 原在组合期
    // 主线程全量解码致秒级卡顿；null = 未解码完成，加载等待解码结果
    var htmlContent by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(byteArray, currentEncoding) {
        htmlContent = withContext(Dispatchers.Default) {
            runCatching { String(byteArray, Charset.forName(currentEncoding)) }.getOrDefault("")
        }
    }

    LaunchedEffect(webViewInstance) {
        webViewInstance?.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
            if (isDoneCounting) {
                currentMatchIndex = activeMatchOrdinal
                matchCount = numberOfMatches
            }
        }
    }

    LaunchedEffect(htmlContent, webViewInstance) {
        val content = htmlContent ?: return@LaunchedEffect
        webViewInstance?.loadDataWithBaseURL(null, content, "text/html", currentEncoding, null)
    }

    BackHandler {
        if (isSearchOpen) {
            isSearchOpen = false
            searchQuery = ""
            webViewInstance?.clearMatches()
        } else {
            val backList = webViewInstance?.copyBackForwardList()
            val currentIndex = backList?.currentIndex ?: 0
            if (currentIndex > 0 && webViewInstance?.canGoBack() == true) {
                webViewInstance?.goBack()
            } else {
                onBack()
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                if (isSearchOpen) {
                    TopAppBarSearch(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { query ->
                            searchQuery = query
                            if (query.isNotEmpty()) {
                                webViewInstance?.findAllAsync(query)
                            } else {
                                webViewInstance?.clearMatches()
                                matchCount = 0
                                currentMatchIndex = 0
                            }
                        },
                        onCloseSearch = {
                            isSearchOpen = false
                            searchQuery = ""
                            webViewInstance?.clearMatches()
                        },
                        matchCount = matchCount,
                        currentMatchIndex = currentMatchIndex,
                        onPrevMatch = { webViewInstance?.findNext(false) },
                        onNextMatch = { webViewInstance?.findNext(true) },
                        placeholderText = "页内查找...",
                        focusRequester = focusRequester
                    )
                } else {
                    BaseTopAppBar(
                        title = {
                            Text(
                                text = title,
                                maxLines = 1,
                                style = MaterialTheme.typography.titleMedium,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回"
                                )
                            }
                        },
                        actions = {
                            HtmlWebViewTopBarDropdownMenu(onClick = { action, _ ->
                                when (action) {
                                    MenuItemAction.REFRESH_PAGE -> webViewInstance?.reload()
                                    MenuItemAction.SEARCH_IN_PAGE -> isSearchOpen = true
                                    MenuItemAction.SHARE_LINK -> shareLink(
                                        context,
                                        toastProvider,
                                        // 优先解码正文而非 webView 的 url——loadDataWithBaseURL 加载后 getUrl() 返回
                                        // base64 data: URL（膨胀 ~1.33x），会让 380KB-1MB 的 HTML 被 512k 字符守卫误拦；
                                        // 正文为原始尺寸无膨胀，远程页（htmlContent 为 null）仍回退分享真实 URL
                                        htmlContent ?: webViewInstance?.url ?: "",
                                        title
                                    )

                                    MenuItemAction.CHANGE_ENCODING -> showEncodingDialog = true
                                    else -> {}
                                }
                            })
                        }
                    )
                }
                if (progress < 1f && progress > 0f) {
                    // M3E：页面加载进度使用 Wavy 波浪进度条（容器高度 10dp，取代原 2dp 平直条）
                    LinearWavyProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
    ) { paddingValues ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            color = MaterialTheme.colorScheme.background,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewInstance = this
                        applyDefaultSettings()
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress / 100f
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            @SuppressLint("WebViewClientOnReceivedSslError")
                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: android.webkit.SslErrorHandler?,
                                error: android.net.http.SslError?
                            ) {
                                // SSL 错误放行改 cancel（与 AllWebViewScreen 同口径，消除凭据 MITM 面）
                                handler?.cancel()
                            }
                        }
                    }
                },
                update = { webView ->
                    webViewInstance = webView
                },
                // 离开组合显式释放 WebView（原无 onRelease，每次开关 HTML 预览泄漏一个完整 WebView 实例）
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.clearHistory()
                    webView.removeAllViews()
                    webView.destroy()
                }
            )
        }
    }

    if (showEncodingDialog) {
        val encodings = listOf("UTF-8", "GBK", "GB2312", "BIG5", "ISO-8859-1")
        AlertDialog(
            onDismissRequest = { showEncodingDialog = false },
            title = { Text("修改编码") },
            text = {
                Column {
                    encodings.forEach { encoding ->
                        TextButton(
                            onClick = {
                                currentEncoding = encoding
                                showEncodingDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (encoding == currentEncoding) "$encoding (当前)" else encoding,
                                color = if (encoding == currentEncoding) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEncodingDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}


/** 全文分享字符上限：512k 字符 ≈ 1MB UTF-16 载荷，超此经 Binder 事务有溢出风险 */
private const val MAX_SHARE_TEXT_CHARS = 512 * 1024

private fun shareLink(context: Context, toastProvider: ToastProvider, content: String, title: String) {
    // 分享限长：MB 级文本整份放入 EXTRA_TEXT 走 Binder 事务有 TransactionTooLargeException
    // 风险，超限时不分享全文，提示后中止
    if (content.length > MAX_SHARE_TEXT_CHARS) {
        toastProvider.showToast("内容超过 1MB，不支持全文分享")
        return
    }
    runSwallowingErrors {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, content)
        }
        context.startActivity(Intent.createChooser(intent, "分享链接"))
    }
}
