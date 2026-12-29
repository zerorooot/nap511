@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package github.zerorooot.nap511.ui.screen.auth

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import github.zerorooot.nap511.data.network.client.LoginResult
import github.zerorooot.nap511.data.network.client.OneOneFiveAuthManager
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.ui.dialog.CaptchaPromptDialog
import kotlinx.coroutines.launch

// ==========================================
// 2. 方式一：账号密码表单 (使用 OneOneFiveAuthManager)
// ==========================================
@Composable
internal fun AccountPasswordForm(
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
