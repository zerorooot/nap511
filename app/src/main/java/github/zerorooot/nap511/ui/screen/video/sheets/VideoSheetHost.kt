package github.zerorooot.nap511.ui.screen.video.sheets

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.ui.components.subtitle.SubtitleSheet
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState
import kotlin.math.roundToInt

/**
 * Sheet 状态机与分发：枚举、回调契约、容器壳、路由，以及各面板共用的
 * 选项常量与量化纯函数。
 *
 * 只负责「开哪个、怎么开」；各面板的具体内容由同包的 *SheetBody 负责。
 */

/** 面板单状态机（一次仅开一个） */
enum class VideoSheet { SPEED, SCALE, SUBTITLE, REPEAT, MORE }

/** 面板回调契约：由 VideoScreen 装配，各面板只调需要的分项 */
class SheetCallbacks(
    val onPickEpisode: (Int) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onAspect: (Int) -> Unit,
    val onRepeat: (String) -> Unit,
    val onSubtitleSearch: (String) -> Unit,
    val onPickSubtitle: (SubtitleItem) -> Unit,
    val onOffsetDelta: (Long) -> Unit,
    val onOffsetReset: () -> Unit,
    val onSubtitleStyle: (SubtitleStyleBean) -> Unit,
    /** 清除字幕：VideoScreen 接 subtitleCore.remove()（同时关 GSY 渲染，不能只清 VM 状态） */
    val onRemoveSubtitle: () -> Unit,
    /** 保存当前字幕并转存 115：VideoScreen 接 saveAndUploadSubtitle(cacheDir, 视频文件名) */
    val onSaveAndUpload: () -> Unit,
)

/** 画面比例选项名（index 与 GSYVideoType showType 同源） */
internal val ASPECT_NAMES = listOf("默认", "16:9", "4:3", "全屏", "拉伸")

/**
 * 倍速预设 chip 档位（用户确认由 11 档精简到 7 档）。
 *
 * 11 档时 3.5x/4x/5x 占满第二行、实际几乎不用，chip 区成了面板的主体。
 * 极慢/极快的细调仍可达：滑杆按 0.05 连续量化，± 钮逐步微调，不受本表限制。
 * MIN/MAX 由首尾派生，改本表即同步滑杆量程。
 */
internal val SPEED_PRESETS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
internal val SPEED_MIN = SPEED_PRESETS[0]
internal val SPEED_MAX = SPEED_PRESETS.last()

/** 倍速量化到 0.05 步长（杜绝 1.23234353x 之类怪值） */
internal fun quantizeSpeed(value: Float): Float =
    (value.coerceIn(SPEED_MIN, SPEED_MAX) * 20).roundToInt() / 20f

// Expressive 主题化：Sheet 跟随 app 主题 token（colorScheme/shapes/typography），
// 亮/暗模式自适应，容器与文字对比度由 token 保证（不再硬编码深底白字）

/** 面板容器壳：所有 Sheet 统一 surfaceContainerHigh，避免各面板自选底色 */
@Composable
internal fun VideoSheetScaffold(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = { content() },
    )
}

/** 面板分发器：只负责路由，各 Sheet 内容收拢在对应 *SheetBody */
@Composable
fun VideoSheetsHost(
    sheet: VideoSheet?,
    onDismiss: () -> Unit,
    callbacks: SheetCallbacks,
    state: VideoUiState,
    episodes: List<VideoBean>,
    episodeListVersion: Int,
    repeatMode: String,
    speed: Float,
    aspectIndex: Int,
) {
    // 首次打开字幕 Sheet 触发搜索（旧抽屉同语义）
    LaunchedEffect(sheet) {
        if (sheet == VideoSheet.SUBTITLE) callbacks.onSubtitleSearch("")
    }
    when (sheet) {
        null -> Unit
        VideoSheet.SPEED -> VideoSheetScaffold(onDismiss) {
            SpeedSheetBody(speed = speed, onSpeed = callbacks.onSpeed)
        }

        VideoSheet.SCALE -> VideoSheetScaffold(onDismiss) {
            ScaleSheetBody(aspectIndex = aspectIndex, onAspect = callbacks.onAspect)
        }

        VideoSheet.REPEAT -> VideoSheetScaffold(onDismiss) {
            RepeatSheetBody(repeatMode = repeatMode, onRepeat = callbacks.onRepeat)
        }

        // 字幕 Sheet 已合并至统一共享组件（ui.components.subtitle）：容器与内容自持，
        // 不再套 VideoSheetScaffold；样式区经 onStyle 非 null 仅在视频场景显示
        VideoSheet.SUBTITLE -> SubtitleSheet(
            state = state.subtitle,
            onSearch = callbacks.onSubtitleSearch,
            onOffsetDelta = callbacks.onOffsetDelta,
            onOffsetReset = callbacks.onOffsetReset,
            onSelectSubtitle = callbacks.onPickSubtitle,
            onRemoveSubtitle = callbacks.onRemoveSubtitle,
            onSaveAndUpload = callbacks.onSaveAndUpload,
            onStyle = callbacks.onSubtitleStyle,
            // 视频页默认全展打开,免每次手动上拖半展档
            expandOnOpen = true,
            onDismiss = onDismiss,
        )

        // 更多面板只留选集（循环/倍速/比例快捷键与页面按钮重复，已删）
        VideoSheet.MORE -> VideoSheetScaffold(onDismiss) {
            EpisodeSheetBody(
                episodes = episodes,
                selectedIndex = state.fileBeanIndex,
                listVersion = episodeListVersion,
                onPick = callbacks.onPickEpisode,
            )
        }
    }
}
