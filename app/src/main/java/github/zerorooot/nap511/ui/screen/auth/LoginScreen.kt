package github.zerorooot.nap511.ui.screen.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.platform.LocalToastProvider
import github.zerorooot.nap511.ui.dialog.sync.LanSyncReceiverDialog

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
