package github.zerorooot.nap511.ui.model

import com.google.gson.annotations.SerializedName
import github.zerorooot.nap511.util.ConfigKeyUtil

/**
 * 设置界面的 UI 状态数据类
 */
data class SettingUiState(
    /** 是否已完成从 DataStore 磁盘的首次读取 */
    val isLoaded: Boolean = false,
    /** 用户 ID */
    @SerializedName(ConfigKeyUtil.UID) val uid: String = "",

    /** 账号 Cookie（登录凭证） */
    @SerializedName(ConfigKeyUtil.COOKIE) val cookie: String = "",

    /** 安全操作密钥（清空回收站时输入的数字密码） */
    @SerializedName(ConfigKeyUtil.PASSWORD) val password: String = "",

    /** Aria2 RPC 地址 */
    @SerializedName(ConfigKeyUtil.ARIA2_URL) val aria2Url: String = "",

    /** Aria2 授权密钥 */
    @SerializedName(ConfigKeyUtil.ARIA2_TOKEN) val aria2Token: String = "",

    /** 是否开启屏幕自动旋转（根据视频画面的宽高比自动切换横竖屏） */
    @SerializedName(ConfigKeyUtil.AUTO_ROTATE) val autoRotateEnabled: Boolean = false,

    /** 是否隐藏加载提示（视频缓冲加载时隐藏居中的加载动画） */
    @SerializedName(ConfigKeyUtil.HIDE_LOADING_VIEW) val hideLoadingView: Boolean = false,

    /** 是否开启前后文件夹预加载（进入子目录时，自动预加载前后相邻文件夹的文件数据） */
    @SerializedName(ConfigKeyUtil.EARLY_LOADING) val earlyLoading: Boolean = false,

    /** 是否开启请求磁盘缓存（将请求的文件列表缓存至本地存储，提升再次加载速度） */
    @SerializedName(ConfigKeyUtil.SAVE_REQUEST_CACHE) val saveRequestCache: Boolean = true,

    /** 是否开启高清瀑布视图（开启后，瀑布流视图下将自动请求高清原图） */
    @SerializedName(ConfigKeyUtil.IMAGE_HD_PREVIEW) val imageHdPreview: Boolean = false,

    /** 是否开启改名光标定位（重命名文件时，输入光标自动定位至 '@' 或 '空格' 字符后） */
    @SerializedName(ConfigKeyUtil.POSITION_AFTER_AT) val positionAfterAt: Boolean = false,

    /** 是否开启下拉刷新缓存清空（下拉刷新时，强制清除当前目录下所有已缓存的文件数据） */
    @SerializedName(ConfigKeyUtil.FORCE_LOAD_CACHE) val forceLoadCache: Boolean = false,

    /** 视频解析模式（开启：通过 API 获取播放链接；关闭：直接请求视频链接） */
    @SerializedName(ConfigKeyUtil.VIDEO_LINK_MODE) val videoLinkMode: Boolean = false,

    /** 是否开启自动跳转重试（未开启“视频解析模式”时生效。若播放提示“视频地址错误”，自动重新解析并获取正确链接） */
    @SerializedName(ConfigKeyUtil.AUTO_JUMP_RETRY) val autoJumpRetry: Boolean = true,

    /** 是否开启视频进度预览（拖动进度条时从播放地址实时抽帧悬浮显示目标画面；消耗少量流量，可按需关闭） */
    @SerializedName(ConfigKeyUtil.VIDEO_SEEK_PREVIEW) val videoSeekPreview: Boolean = false, // 默认关闭：seek 预览逐帧拉取易触发 115 风控，改为按需开启

    /** 视频页是否使用 Compose 新版控制页（默认开；下次打开视频页生效） */
    @SerializedName(ConfigKeyUtil.VIDEO_USE_COMPOSE) val videoUseCompose: Boolean = true,

    /** 退到桌面自动进入画中画（默认关；仅 Compose 视频页生效） */
    @SerializedName(ConfigKeyUtil.VIDEO_PIP_AUTO) val videoPipAuto: Boolean = false,

    /** 是否启用应用动态配色（根据系统壁纸自动衍生应用配色，仅支持 Android 12+） */
    @SerializedName(ConfigKeyUtil.DYNAMIC_COLOR) val dynamicColorEnabled: Boolean = true,

    /** 主题颜色模式（如跟随系统、浅色模式、深色模式） */
    @SerializedName(ConfigKeyUtil.THEME_MODE) val themeMode: String = "跟随系统",


    /** 是否启用调试日志（记录并输出应用核心运行日志，以便排查异常） */
    @SerializedName(ConfigKeyUtil.LOG) val logEnabled: Boolean = false,

    /** 暂存未下的离线任务链接 */
    @SerializedName(ConfigKeyUtil.CURRENT_OFFLINE_TASK) val currentOfflineTask: String = "",

    /** 单次请求加载的文件数量 */
    @SerializedName(ConfigKeyUtil.REQUEST_LIMIT_COUNT)
    val requestLimitCount: String = ConfigKeyUtil.DEFAULT_REQUEST_LIMIT_COUNT.toString(),

    /** 默认离线保存位置的文件夹 CID */
    @SerializedName(ConfigKeyUtil.DEFAULT_OFFLINE_CID) val defaultOfflineCid: String = "",

    /** 默认离线保存位置路径 */
    @SerializedName(ConfigKeyUtil.DEFAULT_OFFLINE_PATH) val defaultOfflinePath: String = "",

    /** 悬浮按钮位置 */
    @SerializedName(ConfigKeyUtil.FLOATING_ACTION_BUTTON_POSITION) val fabPosition: String = "End",

    /** 解压失败转移目录名称（解压失败的压缩包将移至：解压目录\指定名称） */
    @SerializedName(ConfigKeyUtil.MOVE_FAIL_FILE) val moveFailFile: String = "",

    /** 离线任务延迟时间（单位：分钟） */
    @SerializedName(ConfigKeyUtil.DEFAULT_OFFLINE_TIME) val defaultOfflineTime: String = "5",

    /** 文本预览最大限制（单位：KB） */
    @SerializedName(ConfigKeyUtil.MAX_TXT_SIZE) val txtSize: String = "200",

    /** 是否启用大屏扩展模式（在平板或大屏设备上启用大屏展开布局） */
    @SerializedName(ConfigKeyUtil.EXPANDED_SCREEN) val expandedScreenEnabled: Boolean = true,

    /** 是否启用多列网格模式（在平板或大屏设备上列表多行排列） */
    @SerializedName(ConfigKeyUtil.GRID_SCREEN) val gridScreenEnabled: Boolean = true,

    /** 文件夹优先置顶（开启时文件夹始终显示在文件最上方） */
    @SerializedName(ConfigKeyUtil.KEEP_FOLDERS_ON_TOP) val keepFoldersOnTop: Boolean = true,


    /** 网格布局单列最小宽度（单位：dp） */
    @SerializedName(ConfigKeyUtil.GRID_CELL_MIN_SIZE) val gridCellMinSize: String = "340",

    /** 自动切换到瀑布流视图的图片数量阈值 */
    @SerializedName(ConfigKeyUtil.AUTO_IMAGE_PREVIEW_COUNT) val autoImagePreviewCount: String = "1150",

    /** 是否隐藏电池提醒（关闭首页弹出的后台电池优化提醒 Banner） */
    @SerializedName(ConfigKeyUtil.HIDE_BATTERY_BANNER) val hideBatteryBanner: Boolean = false,

    /** 自动加载字幕 Automatic subtitle */
    @SerializedName(ConfigKeyUtil.AUTOMATIC_SUBTITLE) val automaticSubtitle: Boolean = false,
    /** 字幕下载保存（默认关）：调起第三方播放器时把字幕导出到公共 Download/Subtitles 目录，无需存储权限 */
    @SerializedName(ConfigKeyUtil.EXPORT_SUBTITLE_TO_SD) val exportSubtitleToSd: Boolean = false,
    /**
     * 视频循环模式：播完暂停 / 自动连播 / 列表循环 / 单集循环
     * 随 LaunchVideoParams 快照下发给播放器，下次打开播放器生效；旧配置缺 key 时回落「播完暂停」
     */
    @SerializedName(ConfigKeyUtil.VIDEO_REPEAT_MODE) val videoRepeatMode: String = ConfigKeyUtil.REPEAT_MODE_NONE,
    /** 随机播放时是否打乱整个连播队列（默认关闭，关闭时行为与旧版一致） */
    @SerializedName(ConfigKeyUtil.SHUFFLE_RANDOM_QUEUE) val shuffleRandomQueue: Boolean = false,
    /** 是否在多选删除时跳过置顶或星标文件/文件夹 */
    @SerializedName(ConfigKeyUtil.SKIP_PINNED_OR_STARRED_DELETE) val skipPinnedOrStarredDelete: Boolean = false,
    /** 默认第三方播放器包名（外部播放快捷路径；空表示未设置） */
    @SerializedName(ConfigKeyUtil.DEFAULT_PLAYER_PACKAGE) val defaultPlayerPackage: String = "",
)
