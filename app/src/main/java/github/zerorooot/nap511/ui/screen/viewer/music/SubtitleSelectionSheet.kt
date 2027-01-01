package github.zerorooot.nap511.ui.screen.viewer.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.ui.components.subtitle.SubtitleSheet
import github.zerorooot.nap511.ui.viewmodel.AudioViewModel

/**
 * 音频侧字幕/歌词设置 Sheet 的有状态 wrapper（合并后版本）。
 *
 * 字幕 Sheet 的 UI 已全部收拢至共享组件 [SubtitleSheet]（ui.components.subtitle），
 * 本文件只做两件事：把 [AudioViewModel] 映射为组件回调、取 cacheDir，无任何 UI 逻辑。
 * 样式区为视频专用：音频侧省略 onStyle（默认 null），样式区自动隐藏。
 */
@Composable
fun SubtitleSelectionSheet(
    audioViewModel: AudioViewModel,
    categoryId: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    SubtitleSheet(
        state = audioViewModel.uiState.subtitle,
        onSearch = { keyword ->
            XLog.d("SubtitleSheet", "音频搜索字幕 keyword=$keyword")
            audioViewModel.loadSubtitles(searchKeyword = keyword)
        },
        onOffsetDelta = { delta -> audioViewModel.addSubtitleOffset(delta) },
        onOffsetReset = { audioViewModel.setSubtitleOffset(0L) },
        onSelectSubtitle = { item ->
            XLog.d("SubtitleSheet", "音频选择字幕 ${item.simpleName}")
            audioViewModel.selectSubtitle(context.cacheDir, item)
        },
        onRemoveSubtitle = {
            XLog.d("SubtitleSheet", "音频清除字幕")
            audioViewModel.removeSubtitle()
        },
        onSaveAndUpload = {
            XLog.d("SubtitleSheet", "音频保存并转存字幕 cid=$categoryId")
            audioViewModel.saveAndUploadCurrentSubtitle(context.cacheDir, categoryId)
        },
        onDismiss = onDismiss,
    )
}