@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package github.zerorooot.nap511.ui.dialog.sync

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.nativeClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import github.zerorooot.nap511.data.model.sync.SyncPayload
import github.zerorooot.nap511.data.network.sync.LanSyncClient
import github.zerorooot.nap511.data.network.sync.LanSyncCrypto
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.util.qr.QrCodeAnalyzer
import github.zerorooot.nap511.util.qr.QrCodeUtil
import github.zerorooot.nap511.util.runSwallowingErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 局域网同步接收端弹窗 (LanSyncReceiverDialog)
 * 包含相机扫码、相册选码、剪贴板导入、非 nap511 官方码拦截提示以及局域网数据拉取
 */
@Composable
fun LanSyncReceiverDialog(
    onDismissRequest: () -> Unit,
    onPayloadReceived: (SyncPayload) -> Unit
) {
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboard.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            toastProvider.showToast("需要相机权限以进行扫码，您也可以使用相册选码或口令导入")
        }
    }

    var isLoading by remember { mutableStateOf(false) }
    var loadingMessage by remember { mutableStateOf("正在连接发送端获取数据...") }
    var hasProcessed by remember { mutableStateOf(false) }

    // CameraX 状态与线程管理（状态上提至容器 Dialog）
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    // 相机连续扫码防抖状态（避免镜头停留在同一错误码上时高频重复弹窗导致看不清提示）
    val lastInvalidQr = remember { AtomicReference<String?>(null) }
    val lastDetectedTimestamp = remember { AtomicLong(0L) }

    /**
     * 处理扫描、相册选择或剪贴板导入得到的 URI 字符串
     *
     * @param rawUri 原始扫描或导入的 URI 文本
     * @param isFromCamera 是否来自相机连续帧识别（若为 true 则应用移开视野前只弹一次的防抖策略）
     */
    fun handleRawUri(rawUri: String, isFromCamera: Boolean = false) {
        if (hasProcessed || isLoading) return

        val trimmed = rawUri.trim()
        val uriInfo = LanSyncCrypto.parseSyncUri(trimmed)

        if (uriInfo == null) {
            val now = System.currentTimeMillis()
            if (isFromCamera) {
                // 若连续 0.5 秒未检测到该码，视为已移开视野并重新对准，重置防抖缓存
                if (now - lastDetectedTimestamp.get() > 500L) {
                    lastInvalidQr.set(null)
                }

                // 镜头持续停留在同一个非官方二维码上时，仅更新活跃时间戳，静默忽略避免重复弹 Toast
                if (lastInvalidQr.get() == trimmed) {
                    lastDetectedTimestamp.set(now)
                    return
                }

                // 首次对准该错误码或切换到了新的错误码，记录并更新活跃时间
                lastInvalidQr.set(trimmed)
                lastDetectedTimestamp.set(now)
            }

            // 误扫 115 官方登录码或其他非 nap511 码时的明确拦截引导
            toastProvider.showToast("检测到非 nap511 同步码。如需官方扫码登录，请使用 115 官方 App 扫码，或在登录页选择【网页登录】")
            return
        }

        // 识别到合法的 nap511 同步码，清除错误码防抖缓存
        lastInvalidQr.set(null)
        hasProcessed = true
        isLoading = true
        loadingMessage = "正在通过局域网拉取加密载荷..."

        coroutineScope.launch(Dispatchers.IO) {
            val result = LanSyncClient.fetchPayload(uriInfo)
            withContext(Dispatchers.Main) {
                isLoading = false
                result.onSuccess { payload ->
                    onPayloadReceived(payload)
                    onDismissRequest()
                }.onFailure { err ->
                    hasProcessed = false
                    toastProvider.showToast("同步失败: ${err.localizedMessage ?: err.message}")
                }
            }
        }
    }

    // 释放 CameraProvider 绑定与后台分析线程池
    DisposableEffect(lifecycleOwner) {
        onDispose {
            // 释放路径异步化：原 .get() 在主线程阻塞等待 CameraProvider Future；
            // addListener 回调内 Future 已完成，get() 即时返回（与绑定侧同 executor）
            try {
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                cameraProviderFuture.addListener({
                    runSwallowingErrors { cameraProviderFuture.get().unbindAll() }
                }, ContextCompat.getMainExecutor(context))
            } catch (_: Exception) {
            }
            cameraExecutor.shutdown()
        }
    }

    // 获得相机权限时，绑定 Preview 和 ImageAnalysis 两个用例到生命周期
    LaunchedEffect(hasCameraPermission) {
        if (!hasCameraPermission) return@LaunchedEffect

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider { request ->
                        surfaceRequest = request
                    }
                }
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(cameraExecutor, QrCodeAnalyzer { text ->
                            handleRawUri(text, isFromCamera = true)
                        })
                    }
                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis
                )
            } catch (e: Exception) {
                toastProvider.showToast("启动相机失败: ${e.localizedMessage}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // 系统相册选择图片解析器
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(it)
                    val bitmap = BitmapFactory.decodeStream(inputStream)
                    inputStream?.close()

                    if (bitmap != null) {
                        val qrText = QrCodeUtil.decodeQrCodeFromBitmap(bitmap)
                        if (!qrText.isNullOrBlank()) {
                            handleRawUri(qrText)
                        } else {
                            toastProvider.showToast("未能从选取的图片中识别到二维码")
                        }
                    } else {
                        toastProvider.showToast("无法解码图片文件")
                    }
                } catch (e: Exception) {
                    toastProvider.showToast("读取图片失败: ${e.localizedMessage}")
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 1. 相机扫描取景区域
                if (hasCameraPermission) {
                    CameraScanView(
                        surfaceRequest = surfaceRequest,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Text(
                                text = "需要相机权限进行扫码",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("授予相机权限")
                            }
                        }
                    }
                }

                // 2. 顶部关闭按钮与醒目标题说明
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(top = 40.dp, start = 16.dp, end = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "扫码同步",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = onDismissRequest,
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "关闭",
                                tint = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 醒目的防混淆警示横幅
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f))
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "注意：仅支持扫描另一台 nap511 客户端生成的同步码！请勿扫描 115 官方网页端或电视端展示的登录码。",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                // 3. 底部备用操作栏（相册选码 & 剪贴板口令导入）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 48.dp, start = 24.dp, end = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OutlinedButton(
                        onClick = { photoPickerLauncher.launch("image/*") },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.6f),
                            contentColor = Color.White
                        ),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("相册选码", color = Color.White)
                    }

                    OutlinedButton(
                        onClick = {
                            val clipText = clipboardManager.nativeClipboardManager.primaryClip
                                ?.getItemAt(0)?.text?.toString()
                            if (!clipText.isNullOrBlank()) {
                                handleRawUri(clipText)
                            } else {
                                toastProvider.showToast("剪贴板内容为空")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.6f),
                            contentColor = Color.White
                        ),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                    ) {
                        Icon(
                            Icons.Default.ContentPaste,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("粘贴口令", color = Color.White)
                    }
                }

                // 4. 数据拉取中的加载遮罩
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            LoadingIndicator(color = Color.White)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = loadingMessage,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}
