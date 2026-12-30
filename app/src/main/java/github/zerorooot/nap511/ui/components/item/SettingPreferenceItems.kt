package github.zerorooot.nap511.ui.components.item

import android.os.Environment
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.ui.screen.setting.SettingActions
import github.zerorooot.nap511.util.ConfigKeyUtil

/**
 * 单条设置项定义：
 * - title/summary 用于搜索匹配（所见即所搜：动态 summary 按当前展示文本参与匹配）；
 * - content 为渲染 lambda，回传 title/summary，避免文案双写。
 */
class SettingEntry(
    val title: String,
    val summary: String = "",
    val content: @Composable (title: String, summary: String) -> Unit
)

/**
 * 匹配规则唯一实现：忽略大小写子串匹配；空 query 恒命中。
 * 契约：query 由调用方（SettingContent 防抖块）预先 trim，此处不再重复处理。
 * internal 便于单元测试（构造 SettingEntry 不执行 composable lambda，纯 JVM 可测）。
 */
internal fun SettingEntry.matches(query: String): Boolean =
    query.isBlank() ||
            title.contains(query, ignoreCase = true) ||
            summary.contains(query, ignoreCase = true)

/**
 * 设置分组统一渲染入口（过滤逻辑唯一收敛点）：
 * - query 非空时按 title/summary 过滤；整组无命中则连分组标题一起隐藏；
 * - item 以 entry.title 为 key（7 组共 49 个条目 title 全部唯一）：
 *   过滤导致条目位移时，条目内部 remember 状态（如 EditTextPreferenceItem.showDialog）
 *   跟随条目本身，不会串位到相邻条目；
 * - @return 本组是否发射了设置项，供调用方聚合「全部无命中」空态。
 */
fun LazyListScope.settingCategory(
    query: String,
    header: String,
    entries: List<SettingEntry>
): Boolean {
    val visible = entries.filter { it.matches(query) }
    if (visible.isEmpty()) return false
    item { PreferenceCategoryHeader(header) }
    visible.forEach { entry ->
        item(key = entry.title) { entry.content(entry.title, entry.summary) }
    }
    return true
}

/**
 * 账号与安全 设置项分组
 */
fun LazyListScope.accountSecurityPreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "账号与凭据",
    entries = listOf(
        SettingEntry("账号 Cookie", "点击修改登录凭证") { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.cookie,
                onValueSave = {
                    UserSessionManager.updateCookie(it)
                    actions.onSaveConfig(ConfigKeyUtil.COOKIE, it)
                }
            )
        },
        SettingEntry("安全操作密钥", "清空回收站时输入的数字密码") { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.password,
                isNumber = true,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.PASSWORD, it) }
            )
        },
        SettingEntry("应用登录页面", "进入应用登录页面，重新登录") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("Login") }
            )
        },
        SettingEntry("网页版本页面", "进入网页版115客户端") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("Web") }
            )
        },
        SettingEntry("生成同步口令", "生成局域网同步二维码与口令") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("GenerateSyncQr") }
            )
        },
        SettingEntry("扫码同步导入", "扫描另一台 nap511 客户端的同步码") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("ScanSyncQr") }
            )
        }
    )
)

/**
 * 下载与 Aria2 设置项分组
 */
fun LazyListScope.downloadAria2PreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "Aria2 与离线配置",
    entries = listOf(
        SettingEntry("Aria2 RPC 地址", uiState.aria2Url) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.aria2Url,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.ARIA2_URL, it) }
            )
        },
        SettingEntry("Aria2 授权密钥", "若无密码请留空") { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.aria2Token,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.ARIA2_TOKEN, it) }
            )
        },
        SettingEntry(
            "默认离线保存位置",
            if (uiState.defaultOfflinePath.isEmpty()) "长按目录或点击菜单「设为离线」可设置离线路径，即可将其作为外部链接的默认保存位置" else "默认离线保存位置为: ${uiState.defaultOfflinePath}"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                enabled = false,
                summary = summary,
                value = uiState.defaultOfflineCid,
                label = "文件夹CID",
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.DEFAULT_OFFLINE_CID, it) }
            )
        },
        SettingEntry(
            "离线任务延迟时间",
            "延迟 ${uiState.defaultOfflineTime} 分钟后统一提交离线下载"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.defaultOfflineTime,
                isNumber = true,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.DEFAULT_OFFLINE_TIME, it) }
            )
        },
        SettingEntry(
            "暂存未下任务链接",
            if (uiState.currentOfflineTask.isEmpty()) {
                "当前无暂存的离线任务"
            } else {
                "其他 App 分享来的链接暂存于此（共 ${uiState.currentOfflineTask.split("\n").size} 个），到点自动提交到默认离线保存位置"
            }
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.currentOfflineTask,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.CURRENT_OFFLINE_TASK, it) }
            )
        },
        SettingEntry("立即处理离线任务", "立即提交并下载当前暂存的离线任务") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("handleOfflineTask") }
            )
        }
    )
)

/**
 * 播放与媒体 设置项分组
 *
 * @param repeatModeArray 循环模式候选值（R.array.videoRepeatMode） 条目文本与存储值逐字一致，与 themeMode 的双数组写法同构
 */
fun LazyListScope.mediaPlaybackPreferenceItems(
    uiState: SettingUiState,
    repeatModeArray: Array<String>,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "视频与音频",
    entries = listOf(
        // ListPreferenceItem 的 supportingContent 展示的是当前值，故 summary = value（所见即所搜）
        SettingEntry("视频播放模式", uiState.videoRepeatMode) { title, _ ->
            ListPreferenceItem(
                title = title,
                value = uiState.videoRepeatMode,
                entries = repeatModeArray,
                entryValues = repeatModeArray,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.VIDEO_REPEAT_MODE, it) }
            )
        },
        // 默认第三方播放器：未设置显示「未设置，点击选择」，点击经 "PickDefaultPlayer" 分支扫描弹选择器
        // 默认第三方播放器：设置后从文件列表点开视频/音频将**直接**用它打开（不再进内置播放器）。
        // summary 里写明接管范围与能力损失，让用户在设置时即可见（接管路径看不到选择器的红色警示）
        SettingEntry(
            "默认播放软件",
            if (uiState.defaultPlayerPackage.isEmpty()) {
                "默认的第三方播放器，设置后从文件列表点开视频/音频将直接用它打开，且用户 Cookie 会传给该应用"
            } else {
                "当前：${uiState.defaultPlayerPackage}。点开视频/音频将直接用它打开，且用户 Cookie 会传给该应用；" +
                        "注：连播、播放进度记录等在第三方播放器内均不可用。"
            }
        ) { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("PickDefaultPlayer") },
                trailing = if (uiState.defaultPlayerPackage.isNotEmpty()) {
                    {
                        IconButton(onClick = { actions.onActionClick("ClearDefaultPlayer") }) {
                            Icon(
                                Icons.Outlined.HighlightOff,
                                contentDescription = "清除默认播放器"
                            )
                        }
                    }
                } else null
            )
        },
        SettingEntry("屏幕自动旋转", "根据视频画面的宽高比自动切换横竖屏") { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.autoRotateEnabled,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.AUTO_ROTATE, it) }
            )
        },
        // 只影响「随机播放」菜单；普通点播/强行打开/终端 open 仍按目录序
        SettingEntry(
            "随机播放顺序",
            "开启后「随机播放」会打乱整个连播队列，选中视频排第一，下一集按随机顺序播放"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.shuffleRandomQueue,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.SHUFFLE_RANDOM_QUEUE, it) }
            )
        },
        SettingEntry(
            "视频解析模式",
            "开启：通过 API 获取播放链接（稳定但稍慢）；关闭：直接请求视频链接（更快但可能失效）"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.videoLinkMode,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.VIDEO_LINK_MODE, it) }
            )
        },
        SettingEntry("隐藏电池提醒", "关闭首页弹出的后台电池优化提醒 Banner") { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.hideBatteryBanner,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.HIDE_BATTERY_BANNER, it) }
            )
        },
        SettingEntry(
            "字幕自动加载",
            "播放视频或音频时自动加载同目录下的同名字幕（如果字幕存在）；调起第三方播放器时下载字幕并经 Intent 传递（content URI）"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.automaticSubtitle,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.AUTOMATIC_SUBTITLE, it) }
            )
        },
        // 字幕下载保存子开关：仅「字幕自动加载」打开时有意义（字幕先经该开关下载、再导出），
        // 关闭时隐藏，避免无效开关；默认关
        SettingEntry(
            "字幕下载保存",
            "调起第三方播放器时，将字幕额外导出到 ${Environment.DIRECTORY_DOWNLOADS}/Subtitles 目录，供无法经 Intent 读取字幕的播放器使用"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.exportSubtitleToSd,
                enabled = uiState.automaticSubtitle,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.EXPORT_SUBTITLE_TO_SD, it) }
            )
        },
        SettingEntry(
            "自动跳转重试",
            "未开启“视频解析模式”时生效。若播放提示“视频地址错误”，自动重新解析并获取正确链接"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.autoJumpRetry,
                enabled = !uiState.videoLinkMode,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.AUTO_JUMP_RETRY, it) }
            )
        },
        SettingEntry("隐藏加载提示", "视频缓冲加载时隐藏居中的加载动画") { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.hideLoadingView,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.HIDE_LOADING_VIEW, it) }
            )
        },
        SettingEntry(
            "视频进度预览",
            "拖动进度条时从播放地址实时抽帧，悬浮显示目标位置的画面缩略图；会额外消耗少量流量。频繁拖动可能触发 115 安全验证（验证码），建议按需开启"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.videoSeekPreview,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.VIDEO_SEEK_PREVIEW, it) }
            )
        },
        SettingEntry(
            "新版视频页面",
            "开启后使用新版 Compose 播放器，关闭则回退至经典 XML 页面（下次播放生效，XML 页面将于下版本移除）"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.videoUseCompose,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.VIDEO_USE_COMPOSE, it) }
            )
        },
        SettingEntry(
            "桌面自动小窗",
            "开启后按 Home/手势退到桌面时自动进入画中画继续播放（仅新版 Compose 视频页生效）；关闭时仅通过画中画按钮手动触发"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.videoPipAuto,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.VIDEO_PIP_AUTO, it) }
            )
        }
    )
)

/**
 * 大屏与扩展 设置项分组
 */
fun LazyListScope.expandedScreenPreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "自适应与大屏布局",
    entries = listOf(
        SettingEntry(
            "网格最小宽度",
            "自适应网格排布时，单列最小单元目标宽度为 ${uiState.gridCellMinSize} dp"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.gridCellMinSize,
                isNumber = true,
                enabled = uiState.gridScreenEnabled,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.GRID_CELL_MIN_SIZE, it) }
            )
        },
        SettingEntry(
            "切换瀑布视图",
            "当图片文件数量大于 ${uiState.autoImagePreviewCount} 个时，自动切换到瀑布流视图"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.autoImagePreviewCount,
                isNumber = true,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.AUTO_IMAGE_PREVIEW_COUNT, it) }
            )
        },
        SettingEntry("高清瀑布视图", "开启后，瀑布流视图下将自动请求高清原图") { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.imageHdPreview,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.IMAGE_HD_PREVIEW, it) }
            )
        },
        SettingEntry(
            "多列网格模式",
            "开启时由系统根据屏幕宽度原生自适应排布为多列网格；关闭时无论屏幕多宽强制保持经典单列"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.gridScreenEnabled,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.GRID_SCREEN, it) }
            )
        },
        SettingEntry(
            "大屏扩展模式",
            "开启后，根据窗口大小来决定是否将部分页面变为自适应 (Adaptive)页面"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.expandedScreenEnabled,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.EXPANDED_SCREEN, it) }
            )
        }
    )
)

/**
 * 文件与缓存 设置项分组
 */
fun LazyListScope.fileCachePreferenceItems(
    uiState: SettingUiState,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "缓存与检索",
    entries = listOf(
        SettingEntry(
            "单次请求文件数量",
            "每次请求加载 ${uiState.requestLimitCount} 个文件"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.requestLimitCount,
                isNumber = true,
                onValueSave = {
                    UserSessionManager.updateRequestLimitCount(it)
                    actions.onSaveConfig(ConfigKeyUtil.REQUEST_LIMIT_COUNT, it)
                }
            )
        },
        SettingEntry(
            "解压失败转移目录",
            if (uiState.moveFailFile.isEmpty()) {
                "解压失败时不移动压缩包；填写名称后将移至“解压目录\\指定名称”下"
            } else {
                "解压失败的压缩包将移至：解压目录\\${uiState.moveFailFile}"
            }
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.moveFailFile,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.MOVE_FAIL_FILE, it) }
            )
        },
        SettingEntry(
            "文本预览最大限制",
            "支持直接打开并预览 ${uiState.txtSize} KB 以内的文本文件"
        ) { title, summary ->
            EditTextPreferenceItem(
                title = title,
                summary = summary,
                value = uiState.txtSize,
                isNumber = true,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.MAX_TXT_SIZE, it) }
            )
        },
        SettingEntry(
            "下拉刷新缓存清空",
            "下拉刷新时，强制清除当前目录下所有已缓存的文件数据"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.forceLoadCache,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.FORCE_LOAD_CACHE, it) }
            )
        },
        SettingEntry(
            "删除跳过置顶星标",
            "多选批量删除时，自动跳过被置顶或星标的文件/文件夹\n注：若所选文件夹内部包含置顶或星标文件，仍会随文件夹一并删除"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.skipPinnedOrStarredDelete,
                onCheckedChange = {
                    actions.onSaveConfig(
                        ConfigKeyUtil.SKIP_PINNED_OR_STARRED_DELETE,
                        it
                    )
                }
            )
        },
        SettingEntry(
            "文件夹置顶开关项",
            "开启时文件夹始终显示在文件上方；关闭时文件夹与文件按当前排序规则混合排列\n注：切换后因为有缓存，需要手动刷新文件才生效"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.keepFoldersOnTop,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.KEEP_FOLDERS_ON_TOP, it) }
            )
        },
        SettingEntry(
            "开启请求磁盘缓存",
            "将请求的文件列表缓存至本地存储，提升再次加载速度"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.saveRequestCache,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.SAVE_REQUEST_CACHE, it) }
            )
        },
        SettingEntry(
            "前后文件夹预加载",
            "进入子目录时，自动预加载前后相邻文件夹的文件数据"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.earlyLoading,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.EARLY_LOADING, it) }
            )
        },
        SettingEntry("立即清空所有缓存", "清空内存与磁盘中的全部目录缓存文件") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = actions.onClearFileCache
            )
        }
    )
)

/**
 * 界面与体验 设置项分组
 */
fun LazyListScope.uiExperiencePreferenceItems(
    uiState: SettingUiState,
    fabArray: Array<String>,
    themeArray: Array<String>,
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "主题与手势",
    entries = listOf(
        SettingEntry("悬浮按钮位置", uiState.fabPosition) { title, _ ->
            ListPreferenceItem(
                title = title,
                value = uiState.fabPosition,
                entries = fabArray,
                entryValues = fabArray,
                onValueSave = {
                    actions.onSaveConfig(
                        ConfigKeyUtil.FLOATING_ACTION_BUTTON_POSITION,
                        it
                    )
                }
            )
        },
        SettingEntry("主题颜色模式", uiState.themeMode) { title, _ ->
            ListPreferenceItem(
                title = title,
                value = uiState.themeMode,
                entries = themeArray,
                entryValues = themeArray,
                onValueSave = { actions.onSaveConfig(ConfigKeyUtil.THEME_MODE, it) }
            )
        },
        SettingEntry(
            "应用动态配色",
            "根据系统壁纸自动衍生应用配色（仅支持 Android 12+）"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.dynamicColorEnabled,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.DYNAMIC_COLOR, it) }
            )
        },
        SettingEntry(
            "改名光标定位",
            "重命名文件时，输入光标自动定位至 '@' 或 '空格' 字符后"
        ) { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.positionAfterAt,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.POSITION_AFTER_AT, it) }
            )
        },
        SettingEntry("启用调试日志", "记录并输出应用核心运行日志，以便排查异常") { title, summary ->
            SwitchPreferenceItem(
                title = title,
                summary = summary,
                checked = uiState.logEnabled,
                onCheckedChange = { actions.onSaveConfig(ConfigKeyUtil.LOG, it) }
            )
        }
    )
)

/**
 * 维护与备份 设置项分组
 */
fun LazyListScope.maintenanceBackupPreferenceItems(
    actions: SettingActions,
    query: String = ""
) = settingCategory(
    query = query,
    header = "系统维护与高级诊断",
    entries = listOf(
        SettingEntry(
            "终端命令页面",
            "打开内置 Linux 风格网盘终端工具 (Terminal)"
        ) { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("Terminal") }
            )
        },
        SettingEntry("导出配置文件", "将当前所有应用设置导出为 JSON 配置文件") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = actions.onExportConfig
            )
        },
        SettingEntry("导入配置文件", "从 JSON 配置文件恢复应用设置并重启应用") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = actions.onImportConfig
            )
        },
        SettingEntry("重复文件排查", "扫描并清理网盘中的重复文件") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("RepeatFile") }
            )
        },
        SettingEntry("视频播放验证", "打开视频播放异常问题诊断页面") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("VerifyVideoAccount") }
            )
        },
        SettingEntry("磁力链接验证", "打开磁力添加失败问题诊断页面") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = { actions.onActionClick("VerifyMagnetLinkAccount") }
            )
        },
        SettingEntry("恢复默认设置", "将所有应用设置恢复为默认状态") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = actions.onResetConfig
            )
        },
        SettingEntry("强制重启应用", "强制重新启动应用程序") { title, summary ->
            PreferenceItem(
                title = title,
                summary = summary,
                onClick = actions.onRestartApp
            )
        }
    )
)
