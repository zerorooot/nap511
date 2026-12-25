package github.zerorooot.nap511.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import github.zerorooot.nap511.platform.ExternalPlayerLauncher
import github.zerorooot.nap511.platform.InstalledPlayer

/**
 * 播放器选择器状态持有者：show + 候选列表收进一处，三宿主（VideoActivity / FileScreen /
 * SettingScreen）各一行承载。内部为 snapshot state，脱离组合亦可用 * 供 VideoActivity 非 Compose 宿主直接 new 持有。
 */
class PlayerPickerHolder {
    val show = mutableStateOf(false)
    val players = mutableStateOf<List<InstalledPlayer>>(emptyList())

    /** 入口回调（Launcher 的 onShowSheet）：置 show=true + list，主线程调用 */
    fun onShowSheet(list: List<InstalledPlayer>) {
        players.value = list
        show.value = true
    }

    fun dismiss() {
        show.value = false
    }
}

/** Compose 宿主（FileScreen / SettingScreen）经此持 picker */
@Composable
fun rememberPlayerPicker(): PlayerPickerHolder = remember { PlayerPickerHolder() }

/**
 * 播放器选择器宿主：ModalBottomSheet（material3 1.4+ 自带内部 edge-to-edge Dialog 窗口 * 自动继承宿主组合的 ViewTreeOwner，返回键由其内部 Dialog 处理并经 onDismissRequest 回传） * 宿主仅一行调用、零清理代码。
 *
 * 勿再套手工 Dialog（旧版 Theme_Translucent_NoTitleBar 壳）：该老式窗口未配置
 * edge-to-edge/系统栏，会在状态栏区域露出黑带并与 Sheet 自身 scrim 双层压暗。
 */
@Composable
fun PlayerPickerHost(picker: PlayerPickerHolder, onPick: (String) -> Unit) {
    if (!picker.show.value) return
    PlayerPickerSheet(
        players = picker.players.value,
        onSelect = { pkg ->
            picker.dismiss()
            onPick(pkg)
        },
        onDismiss = { picker.dismiss() }
    )
}

/**
 * 无状态播放器选择器底部弹窗（复用 SubtitleSelectionSheet 的
 * ModalBottomSheet + LazyColumn + LazyColumnScrollbar 模式；
 * 后者含搜索框/偏移调节/上传等无关 UI，此处仅需列表+空态）。
 *
 * 扫描空时显示空态文案——空态在 Sheet 内部，宿主零空态代码。
 *
 * warning=true 附注的行禁用不可点：红色警示 = 播不了
 * （115 需 Cookie/UA 鉴权），图标/名称置灰防误点；警示文字保持原色（它是「为什么不能点」的解释）。
 * 知识源仍在注册表（pickerNoteFor），UI 只认 warning 标志、零包名判定。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerPickerSheet(
    players: List<InstalledPlayer>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        //sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(
                SheetValue.Hidden,
                SheetValue.Expanded
            ), // skipPartiallyExpanded = true 的等价形式
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = "选择播放器",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 4.dp)
            )
            // 隐私告知分散在三处：本选择器副标题、SettingPreferenceItems「默认播放软件」summary、
            // AboutConstants 免责声明 02 条——改措辞须三处同步
            Text(
                text = "外链播放需适配 Cookie/UA 请求头，仅列出已适配的播放器\n注：调起时会将 115 登录 Cookie" +
                        "（账号登录凭证）传给所选应用，该应用可读取/保存并可能以你的账号身份访问 115，" +
                        "本应用无法约束其行为，请谨慎选择播放器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            if (players.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("未找到可用播放器", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                ) {
                    items(players, key = { it.packageName }, contentType = { "player" }) { player ->
                        // 能力差异附注：知识源在 Launcher（pickerNoteFor），UI 仅渲染；
                        // warning=true = 红色警示 = 播不了（115 需 Cookie/UA 鉴权）→ 行禁用防误点
                        val note = ExternalPlayerLauncher.pickerNoteFor(player.packageName)
                        // 未安装与 warning=true（播不了）均不可点
                        val disabled = !player.installed || note?.warning == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (disabled) Modifier
                                    else Modifier.clickable { onSelect(player.packageName) }
                                )
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 禁用时图标+应用名置灰；警示文字保持原色——整行调暗会糊掉解释文案
                            Box(modifier = Modifier.alpha(if (disabled) 0.4f else 1f)) {
                                PlayerIcon(player)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = player.appName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (disabled) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        Color.Unspecified
                                    }
                                )
                                note?.let {
                                    Text(
                                        text = it.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (it.warning) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 应用图标；未安装显示 应用名首字；icon 为 null 或位图转换失败时兜底显示应用名首字母圆形占位 */
@Composable
private fun PlayerIcon(player: InstalledPlayer) {
    if (!player.installed) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.errorContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(text = player.appName.take(1), style = MaterialTheme.typography.titleMedium)
        }
        return
    }
    val icon = player.icon
    val bitmap = remember(icon) {
        icon?.let { runCatching { it.toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = player.appName,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = player.appName.take(1).ifEmpty { "?" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
