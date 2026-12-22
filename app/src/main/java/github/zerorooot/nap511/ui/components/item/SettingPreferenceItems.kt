package github.zerorooot.nap511.ui.components.item

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.ui.screen.setting.SettingActions
import github.zerorooot.nap511.util.ConfigKeyUtil

/**
 * 账号与安全 设置项分组
 */
fun LazyListScope.accountSecurityPreferenceItems(
    uiState: SettingUiState,
    onSaveConfig: (String, Any) -> Unit,
    onActionClick: (String) -> Unit
) {
    item { PreferenceCategoryHeader("账号与凭据") }
//    item {
//        EditTextPreferenceItem(
//            title = "用户 ID",
//            summary = uiState.uid,
//            value = uiState.uid,
//            enabled = false,
//            onValueSave = {}
//        )
//    }
    item {
        EditTextPreferenceItem(
            title = "账号 Cookie",
            summary = "点击修改登录凭证",
            value = uiState.cookie,
            onValueSave = {
                UserSessionManager.updateCookie(it)
                onSaveConfig(ConfigKeyUtil.COOKIE, it)
            }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "安全操作密钥",
            summary = "清空回收站时输入的数字密码",
            value = uiState.password,
            isNumber = true,
            onValueSave = { onSaveConfig(ConfigKeyUtil.PASSWORD, it) }
        )
    }
    item {
        PreferenceItem(
            title = "应用登录页面",
            summary = "进入应用登录页面，重新登录",
            onClick = { onActionClick("Login") }
        )
    }
    item {
        PreferenceItem(
            title = "网页Web页面",
            summary = "进入网页版115客户端",
            onClick = { onActionClick("Web") }
        )
    }
    item {
        PreferenceItem(
            title = "生成同步口令",
            summary = "生成局域网同步二维码与口令",
            onClick = { onActionClick("GenerateSyncQr") }
        )
    }
    item {
        PreferenceItem(
            title = "扫码同步导入",
            summary = "扫描另一台 nap511 客户端的同步码",
            onClick = { onActionClick("ScanSyncQr") }
        )
    }
}

/**
 * 下载与 Aria2 设置项分组
 */
fun LazyListScope.downloadAria2PreferenceItems(
    uiState: SettingUiState,
    onSaveConfig: (String, Any) -> Unit,
    onActionClick: (String) -> Unit
) {
    item { PreferenceCategoryHeader("Aria2 与离线配置") }
    item {
        EditTextPreferenceItem(
            title = "Aria2 RPC 地址",
            summary = uiState.aria2Url,
            value = uiState.aria2Url,
            onValueSave = { onSaveConfig(ConfigKeyUtil.ARIA2_URL, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "Aria2 授权密钥",
            summary = "若无密码请留空",
            value = uiState.aria2Token,
            onValueSave = { onSaveConfig(ConfigKeyUtil.ARIA2_TOKEN, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "默认离线保存目录",
            summary = if (uiState.defaultOfflinePath.isEmpty()) "长按目录可设置为默认位置" else "默认离线位置为: ${uiState.defaultOfflinePath}",
            value = uiState.defaultOfflineCid,
            label = "文件夹CID",
            onValueSave = { onSaveConfig(ConfigKeyUtil.DEFAULT_OFFLINE_CID, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "离线任务延迟时间",
            summary = "延迟 ${uiState.defaultOfflineTime} 分钟后统一提交离线下载",
            value = uiState.defaultOfflineTime,
            isNumber = true,
            onValueSave = { onSaveConfig(ConfigKeyUtil.DEFAULT_OFFLINE_TIME, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "暂存未下任务链接",
            summary = if (uiState.currentOfflineTask.isEmpty()) {
                "当前无暂存的离线任务"
            } else {
                "共有 ${uiState.currentOfflineTask.split("\n").size} 个任务等待提交"
            },
            value = uiState.currentOfflineTask,
            onValueSave = { onSaveConfig(ConfigKeyUtil.CURRENT_OFFLINE_TASK, it) }
        )
    }
    item {
        PreferenceItem(
            title = "立即处理离线任务",
            summary = "立即提交并下载当前暂存的离线任务",
            onClick = { onActionClick("handleOfflineTask") }
        )
    }
}

/**
 * 播放与媒体 设置项分组
 *
 * @param repeatModeArray 循环模式候选值（R.array.videoRepeatMode） *   条目文本与存储值逐字一致，与 themeMode 的双数组写法同构
 */
fun LazyListScope.mediaPlaybackPreferenceItems(
    uiState: SettingUiState,
    onSaveConfig: (String, Any) -> Unit,
    repeatModeArray: Array<String>,
    onActionClick: (String) -> Unit = {},
    // 「字幕存内存卡」开关的存储权限门控：启用需外部存储写权限
    //（通道 A 写共享存储 /Subtitles/），未授权阻止启用并引导授权。默认 { true } / {} = 无门控（预览/旧行为），SettingScreen 注入真实实现
    hasStoragePermission: () -> Boolean = { true },
    onRequestStoragePermission: () -> Unit = {}
) {
    item { PreferenceCategoryHeader("视频与音频") }
    item {
        // 全局控制「播完之后」的自动动作；手动上/下一集按钮不受此设置影响
        ListPreferenceItem(
            title = "视频播放模式",
            value = uiState.videoRepeatMode,
            entries = repeatModeArray,
            entryValues = repeatModeArray,
            onValueSave = { onSaveConfig(ConfigKeyUtil.VIDEO_REPEAT_MODE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "屏幕自动旋转",
            summary = "根据视频画面的宽高比自动切换横竖屏",
            checked = uiState.autoRotateEnabled,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.AUTO_ROTATE, it) }
        )
    }
    item {
        // 只影响「随机播放」菜单；普通点播/强行打开/终端 open 仍按目录序
        SwitchPreferenceItem(
            title = "随机播放顺序",
            summary = "开启后「随机播放」会打乱整个连播队列，选中视频排第一，下一集按随机顺序播放",
            checked = uiState.shuffleRandomQueue,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.SHUFFLE_RANDOM_QUEUE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "视频解析模式",
            summary = "开启：通过 API 获取播放链接（稳定但稍慢）；关闭：直接请求视频链接（更快但可能失效）",
            checked = uiState.videoLinkMode,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.VIDEO_LINK_MODE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "隐藏电池提醒",
            summary = "关闭首页弹出的后台电池优化提醒 Banner",
            checked = uiState.hideBatteryBanner,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.HIDE_BATTERY_BANNER, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "字幕自动加载",
            summary = "播放视频或音频时自动加载同目录下的同名字幕（如果字幕存在）；调起第三方播放器时下载字幕并经 Intent 传递（content URI）",
            checked = uiState.automaticSubtitle,
            // 通道 B（Intent content URI）无需存储权限，不再门控；
            // SD 卡导出（通道 A）的权限门控移至下方「字幕存内存卡」开关
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.AUTOMATIC_SUBTITLE, it) }
        )
    }
    // 通道 A 子开关：仅「字幕自动加载」打开时有意义（字幕先经该开关下载、再导出），
    // 关闭时隐藏，避免无效开关与无谓的权限引导；通道 A 默认关
    if (uiState.automaticSubtitle) {
        item {
            SwitchPreferenceItem(
                title = "字幕存内存卡",
                summary = "调起第三方播放器时，将字幕额外导出到共享目录 /Subtitles/ 供播放器手动加载（需「所有文件访问」权限）；供无法经 Intent 读取字幕的播放器使用",
                checked = uiState.exportSubtitleToSd,
                // 启用需外部存储写权限（通道 A 写共享存储 /Subtitles/）：未授权阻止启用
                // 并引导授权；关闭无权限要求，照常保存
                onCheckedChange = { enabled ->
                    if (enabled && !hasStoragePermission()) {
                        onRequestStoragePermission()
                    } else {
                        onSaveConfig(ConfigKeyUtil.EXPORT_SUBTITLE_TO_SD, enabled)
                    }
                }
            )
        }
    }
    item {
        // 默认第三方播放器：未设置显示「未设置，点击选择」，点击经 "PickDefaultPlayer" 分支扫描弹选择器
        PreferenceItem(
            title = "默认播放软件",
            summary = if (uiState.defaultPlayerPackage.isEmpty()) {
                "未设置，点击选择"
            } else {
                "当前：${uiState.defaultPlayerPackage}"
            },
            onClick = { onActionClick("PickDefaultPlayer") },
            trailing = if (uiState.defaultPlayerPackage.isNotEmpty()) {
                {
                    IconButton(onClick = { onActionClick("ClearDefaultPlayer") }) {
                        Icon(
                            Icons.Outlined.HighlightOff,
                            contentDescription = "清除默认播放器"
                        )
                    }
                }
            } else null
        )
    }
    item {
        SwitchPreferenceItem(
            title = "自动跳转重试",
            summary = "未开启“视频解析模式”时生效。若播放提示“视频地址错误”，自动重新解析并获取正确链接",
            checked = uiState.autoJumpRetry,
            enabled = !uiState.videoLinkMode,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.AUTO_JUMP_RETRY, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "隐藏加载提示",
            summary = "视频缓冲加载时隐藏居中的加载动画",
            checked = uiState.hideLoadingView,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.HIDE_LOADING_VIEW, it) }
        )
    }
}

/**
 * 大屏与扩展 设置项分组
 */
fun LazyListScope.expandedScreenPreferenceItems(
    uiState: SettingUiState,
    onSaveConfig: (String, Any) -> Unit
) {
    item { PreferenceCategoryHeader("自适应与大屏布局") }
    item {
        EditTextPreferenceItem(
            title = "网格最小宽度",
            summary = "自适应网格排布时，单列最小单元目标宽度为 ${uiState.gridCellMinSize} dp",
            value = uiState.gridCellMinSize,
            isNumber = true,
            enabled = uiState.gridScreenEnabled,
            onValueSave = { onSaveConfig(ConfigKeyUtil.GRID_CELL_MIN_SIZE, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "切换瀑布视图",
            summary = "当图片文件数量大于 ${uiState.autoImagePreviewCount} 个时，自动切换到瀑布流视图",
            value = uiState.autoImagePreviewCount,
            isNumber = true,
            onValueSave = { onSaveConfig(ConfigKeyUtil.AUTO_IMAGE_PREVIEW_COUNT, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "高清瀑布视图",
            summary = "开启后，瀑布流视图下将自动请求高清原图",
            checked = uiState.imageHdPreview,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.IMAGE_HD_PREVIEW, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "多列网格模式",
            summary = "开启时由系统根据屏幕宽度原生自适应排布为多列网格；关闭时无论屏幕多宽强制保持经典单列",
            checked = uiState.gridScreenEnabled,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.GRID_SCREEN, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "大屏扩展模式",
            summary = "开启后，根据窗口大小来决定是否将部分页面变为自适应 (Adaptive)页面",
            checked = uiState.expandedScreenEnabled,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.EXPANDED_SCREEN, it) }
        )
    }
}

/**
 * 文件与缓存 设置项分组
 */
fun LazyListScope.fileCachePreferenceItems(
    uiState: SettingUiState,
    onSaveConfig: (String, Any) -> Unit,
    onClearFileCache: () -> Unit = {}
) {
    item { PreferenceCategoryHeader("缓存与检索") }
    item {
        EditTextPreferenceItem(
            title = "单次请求文件数量",
            summary = "每次请求加载 ${uiState.requestLimitCount} 个文件",
            value = uiState.requestLimitCount,
            isNumber = true,
            onValueSave = {
                UserSessionManager.updateRequestLimitCount(it)
                onSaveConfig(ConfigKeyUtil.REQUEST_LIMIT_COUNT, it)
            }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "解压失败转移目录",
            summary = if (uiState.moveFailFile.isEmpty()) {
                "解压失败时不移动压缩包；填写名称后将移至“解压目录\\指定名称”下"
            } else {
                "解压失败的压缩包将移至：解压目录\\${uiState.moveFailFile}"
            },
            value = uiState.moveFailFile,
            onValueSave = { onSaveConfig(ConfigKeyUtil.MOVE_FAIL_FILE, it) }
        )
    }
    item {
        EditTextPreferenceItem(
            title = "文本预览最大限制",
            summary = "支持直接打开并预览 ${uiState.txtSize} KB 以内的文本文件",
            value = uiState.txtSize,
            isNumber = true,
            onValueSave = { onSaveConfig(ConfigKeyUtil.MAX_TXT_SIZE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "下拉刷新缓存清空",
            summary = "下拉刷新时，强制清除当前目录下所有已缓存的文件数据",
            checked = uiState.forceLoadCache,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.FORCE_LOAD_CACHE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "删除跳过置顶星标",
            summary = "多选批量删除时，自动跳过被置顶或星标的文件/文件夹\n注：若所选文件夹内部包含置顶或星标文件，仍会随文件夹一并删除",
            checked = uiState.skipPinnedOrStarredDelete,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.SKIP_PINNED_OR_STARRED_DELETE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "文件夹置顶开关项",
            summary = "开启时文件夹始终显示在文件上方；关闭时文件夹与文件按当前排序规则混合排列\n注：切换后因为有缓存，需要手动刷新文件才生效",
            checked = uiState.keepFoldersOnTop,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.KEEP_FOLDERS_ON_TOP, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "开启请求磁盘缓存",
            summary = "将请求的文件列表缓存至本地存储，提升再次加载速度",
            checked = uiState.saveRequestCache,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.SAVE_REQUEST_CACHE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "前后文件夹预加载",
            summary = "进入子目录时，自动预加载前后相邻文件夹的文件数据",
            checked = uiState.earlyLoading,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.EARLY_LOADING, it) }
        )
    }
    item {
        PreferenceItem(
            title = "立即清空所有缓存",
            summary = "清空内存与磁盘中的全部目录缓存文件",
            onClick = onClearFileCache
        )
    }
}

/**
 * 界面与体验 设置项分组
 */
fun LazyListScope.uiExperiencePreferenceItems(
    uiState: SettingUiState,
    fabArray: Array<String>,
    themeArray: Array<String>,
    onSaveConfig: (String, Any) -> Unit
) {
    item { PreferenceCategoryHeader("主题与手势") }
    item {
        ListPreferenceItem(
            title = "悬浮按钮位置",
            value = uiState.fabPosition,
            entries = fabArray,
            entryValues = fabArray,
            onValueSave = { onSaveConfig(ConfigKeyUtil.FLOATING_ACTION_BUTTON_POSITION, it) }
        )
    }
    item {
        ListPreferenceItem(
            title = "主题颜色模式",
            value = uiState.themeMode,
            entries = themeArray,
            entryValues = themeArray,
            onValueSave = { onSaveConfig(ConfigKeyUtil.THEME_MODE, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "应用动态配色",
            summary = "根据系统壁纸自动衍生应用配色（仅支持 Android 12+）",
            checked = uiState.dynamicColorEnabled,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.DYNAMIC_COLOR, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "改名光标定位",
            summary = "重命名文件时，输入光标自动定位至 '@' 或 '空格' 字符后",
            checked = uiState.positionAfterAt,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.POSITION_AFTER_AT, it) }
        )
    }
    item {
        SwitchPreferenceItem(
            title = "启用调试日志",
            summary = "记录并输出应用核心运行日志，以便排查异常",
            checked = uiState.logEnabled,
            onCheckedChange = { onSaveConfig(ConfigKeyUtil.LOG, it) }
        )
    }
}

/**
 * 维护与备份 设置项分组
 */
fun LazyListScope.maintenanceBackupPreferenceItems(
    onExportConfig: () -> Unit,
    onImportConfig: () -> Unit,
    onActionClick: (String) -> Unit,
    onResetConfig: () -> Unit,
    onRestartApp: () -> Unit
) {
    item { PreferenceCategoryHeader("系统维护与高级诊断") }
    item {
        PreferenceItem(
            title = "终端命令页面",
            summary = "打开内置 Linux 风格网盘终端工具 (Terminal)",
            onClick = { onActionClick("Terminal") }
        )
    }
    item {
        PreferenceItem(
            title = "导出配置文件",
            summary = "将当前所有应用设置导出为 JSON 配置文件",
            onClick = onExportConfig
        )
    }
    item {
        PreferenceItem(
            title = "导入配置文件",
            summary = "从 JSON 配置文件恢复应用设置并重启应用",
            onClick = onImportConfig
        )
    }
    item {
        PreferenceItem(
            title = "重复文件排查",
            summary = "扫描并清理网盘中的重复文件",
            onClick = { onActionClick("RepeatFile") }
        )
    }
    item {
        PreferenceItem(
            title = "视频播放验证",
            summary = "打开视频播放异常问题诊断页面",
            onClick = { onActionClick("VerifyVideoAccount") }
        )
    }
    item {
        PreferenceItem(
            title = "磁力链接验证",
            summary = "打开磁力添加失败问题诊断页面",
            onClick = { onActionClick("VerifyMagnetLinkAccount") }
        )
    }
    item {
        PreferenceItem(
            title = "恢复默认设置",
            summary = "将所有应用设置恢复为默认状态",
            onClick = onResetConfig
        )
    }
    item {
        PreferenceItem(
            title = "强制重启应用",
            summary = "强制重新启动应用程序",
            onClick = onRestartApp
        )
    }
}

fun LazyListScope.accountSecurityPreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions
) = accountSecurityPreferenceItems(
    uiState = uiState,
    onSaveConfig = actions.onSaveConfig,
    onActionClick = actions.onActionClick
)

fun LazyListScope.downloadAria2PreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions
) = downloadAria2PreferenceItems(
    uiState = uiState,
    onSaveConfig = actions.onSaveConfig,
    onActionClick = actions.onActionClick
)

fun LazyListScope.mediaPlaybackPreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions,
    repeatModeArray: Array<String>
) = mediaPlaybackPreferenceItems(
    uiState = uiState,
    onSaveConfig = actions.onSaveConfig,
    repeatModeArray = repeatModeArray,
    onActionClick = actions.onActionClick,
    hasStoragePermission = actions.hasStoragePermission,
    onRequestStoragePermission = actions.onRequestStoragePermission
)

fun LazyListScope.expandedScreenPreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions
) = expandedScreenPreferenceItems(
    uiState = uiState,
    onSaveConfig = actions.onSaveConfig
)

fun LazyListScope.fileCachePreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions
) = fileCachePreferenceItems(
    uiState = uiState,
    onSaveConfig = actions.onSaveConfig,
    onClearFileCache = actions.onClearFileCache
)

fun LazyListScope.uiExperiencePreferenceItems(
    uiState: SettingUiState,
    fabArray: Array<String>,
    themeArray: Array<String>,
    actions: SettingActions
) = uiExperiencePreferenceItems(
    uiState = uiState,
    fabArray = fabArray,
    themeArray = themeArray,
    onSaveConfig = actions.onSaveConfig
)

fun LazyListScope.maintenanceBackupPreferenceItems(
    actions: SettingActions
) = maintenanceBackupPreferenceItems(
    onExportConfig = actions.onExportConfig,
    onImportConfig = actions.onImportConfig,
    onActionClick = actions.onActionClick,
    onResetConfig = actions.onResetConfig,
    onRestartApp = actions.onRestartApp
)
