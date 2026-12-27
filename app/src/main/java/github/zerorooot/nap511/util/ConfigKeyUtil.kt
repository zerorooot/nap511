package github.zerorooot.nap511.util


/**
 * DataStoreUtil中的key
 */
class ConfigKeyUtil {
    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/83.0.4103.61 Safari/537.36 115Browser/23.9.3.6"

        /**
         * aria2秘钥
         */
        const val ARIA2_TOKEN = "aria2Token"

        /**
         * aria2 url地址
         */
        const val ARIA2_URL = "aria2Url"

        /**
         * aria2默认地址
         */
        const val ARIA2_URL_DEFAULT_VALUE = "http://0.0.0.0:6800/jsonrpc"

        /**
         * cookie
         */
        const val COOKIE = "cookie"

        /**
         * user id
         */
        const val UID = "uid"

        /**
         * 回收站密码
         */
        const val PASSWORD = "password"

        /**
         * sha1 service中使用，原本有发送到aria2和获取文件sha1两种，但现sha1废了，仅有发送到aria2
         */
        const val COMMAND = "command"

        /**
         * 发送到aria2
         */
        const val SENT_TO_ARIA2 = "sentToAria2"

        /**
         * 在设置中，视频是否自动旋转
         */
        const val AUTO_ROTATE = "autoRotate"

        /**
         * 开启后，每次播放将实时请求 API 接口获取最新有效的视频链接，确保高可用性，但会引入额外加载等待时间。
         * 关闭后，将使用本地预置规则快速生成播放链接，响应极快，但链接存在一定失效风险，可能偶尔无法播放。
         */
        const val VIDEO_LINK_MODE = "videoLinkMode"

        /**
         * 当未开启“视频解析模式”且播放视频提示“视频地址错误”时，自动重新解析获取正确链接
         */
        const val AUTO_JUMP_RETRY = "autoJumpRetry"

        /**
         * 播放页是否开启 Seek 进度预览（拖动进度条时从播放地址实时抽帧悬浮显示目标画面）。
         * 默认开启：抽帧流量受防抖/缓存/预取队列上限约束，且与播放本身的连续分片下载同源同域；
         * 移动数据敏感用户可在设置中关闭
         */
        const val VIDEO_SEEK_PREVIEW = "videoSeekPreview"

        /**
         * 视频页是否使用 Compose 新版控制页（默认开；下次打开视频页生效；关→经典播放器页）
         */
        const val VIDEO_USE_COMPOSE = "videoUseCompose"

        /**
         * 退到桌面自动进入画中画（默认关；仅 Compose 视频页生效；关时仅手动按钮触发）
         */
        const val VIDEO_PIP_AUTO = "videoPipAuto"

        /**
         * 头像信息bean的json信息,包含头像url、过期时间、用户名、过期时间等
         * @see github.zerorooot.nap511.data.model.AvatarBean
         */
        const val AVATAR_BEAN = "AVATAR_BEAN"

        /**
         * 默认离线保存位置
         */
        const val DEFAULT_OFFLINE_CID = "defaultOfflineCid"

        /**
         * 默认离线保存位置，仅在setting中展示使用
         */
        const val DEFAULT_OFFLINE_PATH = "defaultOfflinePath"

        /**
         * 单次请求文件数量的默认值。
         * 全应用唯一真源：SettingUiState 默认值、NapApplication 兜底值、SessionCredentials 初始值均引用此常量，
         * 新增消费方请勿再写字面量，避免默认值漂移。
         */
        const val DEFAULT_REQUEST_LIMIT_COUNT = 200

        /**
         * 单次请求文件数量的配置键，默认值见 [DEFAULT_REQUEST_LIMIT_COUNT]，具体数值可在设置中修改
         */
        const val REQUEST_LIMIT_COUNT = "requestLimitCount"

        /**
         * 当前缓存的离线任务
         */
        const val CURRENT_OFFLINE_TASK = "currentOfflineTask"

        /**
         * 当视频正在加载时，隐藏loadingView
         */
        const val HIDE_LOADING_VIEW = "hideLoadingView"

        const val DEFAULT_OFFLINE_TIME = "defaultOfflineTime"

        /**
         * 提前加载上下两个文件夹，具体在设置中设置
         */
        const val EARLY_LOADING = "EarlyLoading"

        /**
         *重命名时，光标定位在@后
         */
        const val POSITION_AFTER_AT = "PositionAfterAt"

        /**
         *forceLoadCache
         */
        const val FORCE_LOAD_CACHE = "ForceLoadCache"

        /**
         * 保存请求缓存
         */
        const val SAVE_REQUEST_CACHE = "SaveRequestCache"

        /**
         * 图片预览高清模式
         */
        const val IMAGE_HD_PREVIEW = "imageHdPreview"

        /**
         * 当图片文件数量大于此阈值时，自动切换大图预览模式
         */
        const val AUTO_IMAGE_PREVIEW_COUNT = "autoImagePreviewCount"

        /**
         * 支持打开xx kb以下的文件
         */
        const val MAX_TXT_SIZE = "MaxTxtSize"

        /**
         * 是否开启日志
         */
        const val LOG = "log"


        /**
         * 解压失败存放文件夹
         */
        const val MOVE_FAIL_FILE = "moveFailFile"

        /**
         * 浮动按钮位置
         */
        const val FLOATING_ACTION_BUTTON_POSITION = "floatingActionButtonPosition"

        /**
         * 文件夹优先置顶（开启时文件夹始终显示在文件最上方）
         */
        const val KEEP_FOLDERS_ON_TOP = "KeepFoldersOnTop"

        /**
         * 多选删除时，跳过置顶或星标文件/文件夹
         */
        const val SKIP_PINNED_OR_STARRED_DELETE = "skipPinnedOrStarredDelete"

        /**
         * 动态配色
         */
        const val DYNAMIC_COLOR = "dynamicColor"

        /**
         * 是否启用大屏/宽屏模式 (ExpandedScreen)
         */
        const val EXPANDED_SCREEN = "expandedScreen"
        /**
         * 是否启用多列网格模式
         */
        const val GRID_SCREEN = "gridScreen"

        /**
         * 网格布局最小单元格宽度（dp）
         */
        const val GRID_CELL_MIN_SIZE = "gridCellMinSize"

        /**
         * 主题色模式：跟随系统、亮色模式、暗色模式
         */
        const val THEME_MODE = "themeMode"

        /**
         * 隐藏后台电池优化提醒 Banner
         */
        const val HIDE_BATTERY_BANNER = "hideBatteryBanner"

        /**
         * 自动加载字幕
         */
        const val AUTOMATIC_SUBTITLE = "automaticSubtitle"

        /**
         * 字幕下载保存：导出字幕到 Download/Subtitles（MediaStore，无需权限）。
         * 默认关闭——字幕经 Intent 直传播放器（content URI），无需任何权限
         */
        const val EXPORT_SUBTITLE_TO_SD = "exportSubtitleToSd"

        /** 随机播放时是否打乱连播队列 */
        const val SHUFFLE_RANDOM_QUEUE = "shuffleRandomQueue"

        /**
         * 视频循环模式（四档）：
         * 播完暂停（默认，播完停末帧）/ 自动连播（顺序播到末尾即停）/
         * 列表循环（顺序播放，末集播完回绕到首集）/ 单集循环（重播当前集）
         */
        const val VIDEO_REPEAT_MODE = "videoRepeatMode"

        /** 循环模式取值：播完暂停（默认，与旧版行为 100% 一致） */
        const val REPEAT_MODE_NONE = "播完暂停"

        /** 循环模式取值：自动连播（播完进下一集，播到最后一集停止，不首尾回绕） */
        const val REPEAT_MODE_AUTO_NEXT = "自动连播"

        /** 循环模式取值：列表循环（播完进下一集，末集播完回绕到首集，无限循环） */
        const val REPEAT_MODE_LIST = "列表循环"

        /** 循环模式取值：单集循环（播完重新解析并重播当前集） */
        const val REPEAT_MODE_SINGLE = "单集循环"

        /**
         * 默认第三方播放器包名（外部播放快捷路径；空表示未设置，调起时弹选择器）
         */
        const val DEFAULT_PLAYER_PACKAGE = "defaultPlayerPackage"

        /**
         * 登录
         */
        const val LOGIN = "应用登录"

        /**
         * 我的文件
         */
        const val MY_FILE = "我的文件"

        /**
         * 离线下载
         */
        const val OFFLINE_DOWNLOAD = "离线下载"

        /**
         * 离线列表
         */
        const val OFFLINE_LIST = "离线列表"

        /**
         * 网页版
         */
        const val WEB = "网页版本"

        /**
         * 最近删除
         */
        const val RECYCLE_BIN = "最近删除"

        /**
         * 高级设置
         */
        const val ADVANCED_SETTINGS = "高级设置"

        /**
         * 终端命令行
         */
        const val TERMINAL = "终端页面"

        /**
         * 退出应用
         */
        const val EXIT_APPLICATION = "退出应用"


        /**
         * 日志页面
         */
        const val LOG_SCREEN = "日志页面"

        /**
         * 离线task的标签
         */
        const val OFFLINE_TASK_WORKER = "OfflineTaskWorker"

        /**
         * 关于应用
         */
        const val ABOUT_APP = "关于应用"
    }
}
