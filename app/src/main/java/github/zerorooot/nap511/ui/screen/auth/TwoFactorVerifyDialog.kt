package github.zerorooot.nap511.ui.screen.auth

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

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
