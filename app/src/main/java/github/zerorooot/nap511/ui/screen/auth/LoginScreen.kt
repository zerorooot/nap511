@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package github.zerorooot.nap511.ui.screen.auth

import android.net.Uri
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.nativeClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.zerorooot.nap511.data.model.sync.SyncPayload
import github.zerorooot.nap511.data.network.client.LoginResult
import github.zerorooot.nap511.data.network.client.OneOneFiveAuthManager
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.dialog.CaptchaPromptDialog
import github.zerorooot.nap511.ui.dialog.sync.LanSyncReceiverDialog
import github.zerorooot.nap511.ui.screen.web.LoginWebViewScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

sealed interface LoginCredential {
    // 2. Cookie 登录 (无论是网页捕获还是手动粘贴)
    data class Cookie(
        val cookieString: String
    ) : LoginCredential

    // 3. 配置文件导入登录
    data class ConfigFile(
        val rawJson: String
    ) : LoginCredential
}

// ==========================================
// 1. 主登录界面 (LoginScreen)
// ==========================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoginSuccess: (credential: LoginCredential) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: 账号密码, 1: 网页登录
    var showAdvancedSheet by remember { mutableStateOf(false) }
    val toastProvider = LocalToastProvider.current
    val session by UserSessionManager.session.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                // 将本 subtree 的 testTag 映射为无障碍 resource-id（供 UiAutomator 锚定），
                // 属性向后代继承，页面根设一次即可
                .semantics { testTagsAsResourceId = true },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 头部 Logo & 欢迎语
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 40.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (session.uid == "") {
                                Icons.Default.Lock
                            } else {
                                Icons.Default.LockOpen
                            },
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                // M3E：登录品牌区 Hero 标题使用 emphasized 角色，建立排版层级锚点
                Text("欢迎使用nap511", style = MaterialTheme.typography.headlineMediumEmphasized)
            }

            // 中部核心登录卡片
            ElevatedCard(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth(),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    // 登录方式切换（M3E：ToggleButton 互斥切换，selected 态自带 shape morph）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToggleButton(
                            checked = selectedTab == 0,
                            onCheckedChange = { selectedTab = 0 },
                            modifier = Modifier.weight(1f)
                        ) { Text("账号登录") }
                        ToggleButton(
                            checked = selectedTab == 1,
                            onCheckedChange = { selectedTab = 1 },
                            modifier = Modifier.weight(1f)
                        ) { Text("网页登录") }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // 平滑切换表单内容
                    val formMotion = MaterialTheme.motionScheme
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = { fadeIn(animationSpec = formMotion.fastEffectsSpec()) togetherWith fadeOut(animationSpec = formMotion.fastEffectsSpec()) },
                        label = "form_switch"
                    ) { tab ->
                        when (tab) {
                            0 -> AccountPasswordForm(onLoginSuccess = onLoginSuccess)

                            1 -> {
                                WebLoginCardSection(
                                    onLoginSuccess = onLoginSuccess,
                                    onClick = {
                                        selectedTab = 0
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 底部高级登录入口
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 24.dp)
            ) {
                TextButton(
                    onClick = { showAdvancedSheet = true },
                    modifier = Modifier.testTag("login_advanced_entry")
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("配置导入 / Cookie登录 / 扫码同步")
                }
            }
        }
    }

    var showSyncReceiverDialog by remember { mutableStateOf(false) }

    // 局域网同步接收端弹窗
    if (showSyncReceiverDialog) {
        LanSyncReceiverDialog(
            onDismissRequest = { showSyncReceiverDialog = false },
            onPayloadReceived = { payload ->
                handleLoginSyncPayload(
                    payload = payload,
                    toastProvider = toastProvider,
                    onSuccessLogin = { credential ->
                        showAdvancedSheet = false
                        onLoginSuccess(credential)
                    }
                )
            }
        )
    }

    // 底部展开框：高级登录
    if (showAdvancedSheet) {
        ModalBottomSheet(onDismissRequest = { showAdvancedSheet = false }) {
            AdvancedLoginSheetContent(
                onCookieSubmit = { cookie ->
                    showAdvancedSheet = false
                    onLoginSuccess(LoginCredential.Cookie(cookie))
                },
                onConfigImported = { configJson ->
                    showAdvancedSheet = false
                    onLoginSuccess(LoginCredential.ConfigFile(configJson))
                },
                onScanSyncClick = {
                    showSyncReceiverDialog = true
                }
            )
        }
    }
}

/**
 * 局域网同步载荷分发到登录界面 (LoginScreen)
 * 若接收到的是应用配置（包含凭据与全部配置），以 ConfigFile 方式导入登录；
 * 若接收到的是纯账号凭据，以 Cookie 方式发起鉴权登录。
 */
fun handleLoginSyncPayload(
    payload: SyncPayload,
    toastProvider: ToastProvider? = null,
    onSuccessLogin: (LoginCredential) -> Unit
) {
    val cookie = payload.cookie
    val configJson = payload.configJson

    when {
        // 模式 2（应用设置）：完整包含凭证与全部配置，以 ConfigFile 方式导入，一次性完成配置更新与登录鉴权
        !configJson.isNullOrBlank() -> {
            if (cookie.isNullOrBlank()) {
                toastProvider?.showToast("同步的配置中未包含登录凭据，请重新发起包含有效账号的同步")
            } else {
                onSuccessLogin(LoginCredential.ConfigFile(configJson))
            }
        }
        // 模式 1（仅账号凭据）：以单 Cookie 凭据发起登录鉴权
        !cookie.isNullOrBlank() -> {
            onSuccessLogin(LoginCredential.Cookie(cookie))
        }

        else -> {
            toastProvider?.showToast("同步数据为空")
        }
    }
}


// ==========================================
// 2. 方式一：账号密码表单 (使用 OneOneFiveAuthManager)
// ==========================================
@Composable
private fun AccountPasswordForm(
    onLoginSuccess: (credential: LoginCredential) -> Unit,
    authManager: OneOneFiveAuthManager = remember { OneOneFiveAuthManager() }
) {
    val context = LocalContext.current
    val toastProvider = LocalToastProvider.current
    val autofillManager = remember { context.getSystemService(AutofillManager::class.java) }
    val coroutineScope = rememberCoroutineScope()

    var username by remember { mutableStateOf("") }
    // 密码改用 state-based 的 TextFieldState 承载：SecureTextField 系列不再接受 value/onValueChange，
    // 也不再使用已过期的 VisualTransformation / PasswordVisualTransformation，
    // 而是通过 textObfuscationMode 控制遮蔽。状态可跨越重组、配置变更与进程死亡存活。
    val passwordState = rememberTextFieldState()

    var passwordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    // 2FA 弹窗状态
    var showTwoFactorDialog by remember { mutableStateOf(false) }
    var currentUserId by remember { mutableLongStateOf(0L) }
    var maskedMobile by remember { mutableStateOf("") }

    // 图形验证码状态
    var showCaptchaDialog by remember { mutableStateOf(false) }

    fun handleLoginResult(res: LoginResult) {
        when (res) {
            is LoginResult.Success -> {
                // 登录成功提交 Autofill，触发系统保存密码弹窗
                autofillManager?.commit()
                onLoginSuccess(LoginCredential.Cookie(res.cookies))
            }

            is LoginResult.NeedTwoFactor -> {
                currentUserId = res.userId
                maskedMobile = res.maskedMobile
                showTwoFactorDialog = true
            }

            is LoginResult.NeedCaptcha -> {
                toastProvider.showToast(res.message)
                showCaptchaDialog = true
            }

            is LoginResult.Failure -> {
                toastProvider.showToast(res.message)
            }
        }
    }

    Column {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("账号 / 邮箱") },
            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentType = ContentType.Username // 标记为用户名/账号自动填充类型
                },
            shape = MaterialTheme.shapes.medium
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 密码输入迁移到 state-based 的 OutlinedSecureTextField：
        // VisualTransformation / PasswordVisualTransformation 连同 value-based 的
        // OutlinedTextField 一同被废弃，遮蔽行为改由 textObfuscationMode 声明。
        OutlinedSecureTextField(
            state = passwordState,
            label = { Text("密码") },
            leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = null
                    )
                }
            },
            textObfuscationMode =
            if (passwordVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentType = ContentType.Password // 标记为密码自动填充类型
                },
            shape = MaterialTheme.shapes.medium
        )

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = {
                // 从 TextFieldState 取当前文本快照，下游业务分支仍按 String 消费
                val password = passwordState.text.toString()
                if (username.isBlank() || password.isBlank()) {
                    Toast.makeText(context, "请输入账号和密码", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                isLoading = true
                coroutineScope.launch {
                    val res = authManager.login(username, password)
                    isLoading = false
                    handleLoginResult(res)
                }
            },
            enabled = username.isNotBlank() &&
                    passwordState.text.isNotEmpty() && !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = MaterialTheme.shapes.medium
        ) {
            if (isLoading) {
                LoadingIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Text("登录")
            }
        }
    }

    // 2FA / 短信核验弹窗
    if (showTwoFactorDialog) {
        TwoFactorVerifyDialog(
            userId = currentUserId,
            maskedMobile = maskedMobile,
            onDismiss = { showTwoFactorDialog = false },
            onSendSms = {
                authManager.sendSms(currentUserId)
            },
            onSubmitCode = { code ->
                val result = authManager.submitTwoFactorCode(currentUserId, code)
                handleLoginResult(result)
            }
        )
    }

    // 行为式/图形验证码提示弹窗
    if (showCaptchaDialog) {
        CaptchaPromptDialog(
            authManager = authManager,
            onDismiss = { showCaptchaDialog = false },
            onVerifySuccess = { codeString, sign ->
                showCaptchaDialog = false
                isLoading = true
                coroutineScope.launch {
                    val res = authManager.login(
                        account = username,
                        password = passwordState.text.toString(),
                        captchaCode = codeString,
                        captchaSign = sign
                    )
                    isLoading = false
                    handleLoginResult(res)
                }
            }
        )
    }
}

/**
 * 2FA 验证码输入与短信重发组件
 */
@Composable
fun TwoFactorVerifyDialog(
    userId: Long,
    maskedMobile: String,
    onDismiss: () -> Unit,
    onSendSms: suspend () -> Pair<Boolean, String>,
    onSubmitCode: suspend (String) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var verifyCode by remember { mutableStateOf("") }
    var countdown by remember { mutableIntStateOf(0) }
    var isSubmitting by remember { mutableStateOf(false) }

    // 倒计时协程
    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000L.milliseconds)
            countdown--
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false, // 点击弹窗外部（旁边遮罩）不关闭
            dismissOnBackPress = false      // 按系统返回键/侧滑手势不关闭，确保只能点击确认或取消
        ),
    ) {
        Card(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .padding(16.dp),
            shape = MaterialTheme.shapes.medium
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = "两步安全验证", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (maskedMobile.isNotBlank()) "点击获取验证码。用户 $userId 验证码将发送至: $maskedMobile " else "请输入 6 位短信验证码或 115 动态安全令",
                    fontSize = 13.sp,
                    color = Color.Gray
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = verifyCode,
                        onValueChange = { if (it.length <= 6) verifyCode = it },
                        label = { Text("6位验证码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = {
                            coroutineScope.launch {
                                val [ok, msg] = onSendSms()
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                if (ok) countdown = 60
                            }
                        },
                        enabled = countdown == 0,
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text(if (countdown > 0) "${countdown}s" else "获取验证码", fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (verifyCode.length != 6) {
                                Toast.makeText(
                                    context,
                                    "请输入完整的 6 位验证码",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@Button
                            }
                            isSubmitting = true
                            coroutineScope.launch {
                                onSubmitCode(verifyCode)
                                isSubmitting = false
                            }
                        },
                        enabled = !isSubmitting
                    ) {
                        Text("确认验证")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebLoginCardSection(
    onLoginSuccess: (LoginCredential) -> Unit = {},
    onClick: () -> Unit
) {
    Dialog(
        onDismissRequest = { onClick.invoke() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, // 关键：禁用默认宽度限制，实现全屏
        )
    ) {
        val view = LocalView.current
        // 配置 Dialog 独立 Window 的系统栏属性
        DisposableEffect(view) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            //清除 Dialog 默认的变暗蒙层（解决状态栏和全屏内容整体发灰）
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            onDispose {}
        }

        LoginWebViewScreen(
            onCookieCaptured = { cookie ->
                onLoginSuccess(LoginCredential.Cookie(cookie))
            }
        ) {
            onClick.invoke()
        }
    }

}

// ==========================================
// 4. 高级模式：Cookie 粘贴与文件导入 Sheet
// ==========================================
@Composable
private fun AdvancedLoginSheetContent(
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
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val content =
                    context.contentResolver.openInputStream(it)?.bufferedReader()?.use { reader ->
                        reader.readText()
                    }
                if (!content.isNullOrBlank()) {
                    onConfigImported(content)
                } else {
                    toastProvider.showToast("文件内容为空")
                }
            } catch (e: Exception) {
                toastProvider.showToast("读取文件失败: ${e.message}")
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
