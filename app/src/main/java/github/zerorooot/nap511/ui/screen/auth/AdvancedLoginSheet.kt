package github.zerorooot.nap511.ui.screen.auth

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.nativeClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.platform.LocalToastProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ==========================================
// 4. 高级模式：Cookie 粘贴与文件导入 Sheet
// ==========================================
@Composable
internal fun AdvancedLoginSheetContent(
    onCookieSubmit: (String) -> Unit,
    onConfigImported: (String) -> Unit,
    onScanSyncClick: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0: 导入文件 , 1: Cookie , 2: 扫码同步
    var cookieInput by remember { mutableStateOf("") }
    val clipboardManager = LocalClipboard.current
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current

    // 系统 SAF 文件选择器（支持 .json 或所有文件）
    val filePickerScope = rememberCoroutineScope()
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { picked ->
            // 全量读取移入 IO：原回调在主线程 readText，任意大小配置文件即卡顿；
            // UI 回调切回主线程执行
            filePickerScope.launch(Dispatchers.IO) {
                val result = runCatching {
                    context.contentResolver.openInputStream(picked)
                        ?.bufferedReader()?.use { it.readText() }
                }
                withContext(Dispatchers.Main) {
                    val content = result.getOrNull()
                    when {
                        !content.isNullOrBlank() -> onConfigImported(content)
                        result.isFailure ->
                            toastProvider.showToast("读取文件失败: ${result.exceptionOrNull()?.message}")

                        else -> toastProvider.showToast("文件内容为空")
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp)
            // ModalBottomSheet 为独立弹窗窗口（独立语义树），
            // 页面根的属性不会传导至此，须单独声明
            .semantics { testTagsAsResourceId = true }
    ) {
        Text("其他登录方式", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(16.dp))

        // 二级切换选项：严格按照 1.导入配置文件, 2.手动 Cookie, 3.扫码同步登录
        PrimaryTabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }) {
                Text("导入配置", modifier = Modifier.padding(vertical = 12.dp))
            }
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                modifier = Modifier.testTag("login_tab_cookie")
            ) {
                Text("手动 Cookie", modifier = Modifier.padding(vertical = 12.dp))
            }
            Tab(selected = subTab == 2, onClick = { subTab = 2 }) {
                Text("扫码同步", modifier = Modifier.padding(vertical = 12.dp))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        when (subTab) {
            0 -> {
                // 配置文件导入区域
                OutlinedCard(
                    onClick = { filePickerLauncher.launch("*/*") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "点击选择 \".json\" 文件",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "支持选择导出的配置文件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            1 -> {
                // Cookie 粘贴区域
                OutlinedTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    label = { Text("粘贴 Cookie 字符串") },
                    placeholder = { Text("session=xxxx; token=yyyy") },
                    trailingIcon = {
                        IconButton(onClick = {
                            clipboardManager.nativeClipboardManager.primaryClip?.getItemAt(0)?.text?.toString()
                                ?.let {
                                    cookieInput = it
                                }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "粘贴剪贴板")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("login_cookie_input"),
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { onCookieSubmit(cookieInput) },
                    enabled = cookieInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("login_cookie_submit"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text("使用 Cookie 登录")
                }
            }

            2 -> {
                // 局域网扫码同步登录区域
                OutlinedCard(
                    onClick = onScanSyncClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "点击启动扫码同步",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "扫描另一台已登录 nap511 客户端展示的同步码",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
