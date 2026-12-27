package github.zerorooot.nap511.ui.activity.helper

import android.net.Uri
import com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleMime
import com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleSource
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.platform.ToastProvider
import github.zerorooot.nap511.ui.model.SubtitleStyleBean
import github.zerorooot.nap511.ui.model.VideoUiState
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import java.io.File

/**
 * 播放器侧字幕能力接缝：新旧两页各自实现（View 页包 MyGSYVideoPlayer；Compose 页经 controller.withHost）。
 * 时长等上下文不入接口——调用方显式传参。
 */
interface SubtitlePlayerBridge {
    fun applySource(source: GSYSubtitleSource)
    fun setEnabled(enabled: Boolean)
    fun setOffsetMs(ms: Long)
    fun applyStyle(style: SubtitleStyleBean)
}

/**
 * 字幕业务核心层（View 无关，收缩版）：仅保留跨页共享的业务动作。
 * search/addOffset/setOffset/save 等纯转发由两页直调 [VideoViewModel]（旧页现状本就直调）。
 */
class SubtitleCore(
    private val viewModel: VideoViewModel,
    private val bridge: SubtitlePlayerBridge,
    private val toastProvider: ToastProvider,
    private val cacheDir: File,
) {
    fun applySubtitle(item: SubtitleItem, showToast: Boolean = true) {
        viewModel.selectSubtitle(cacheDir, item) { srtFile ->
            if (srtFile == null) return@selectSubtitle
            val source = GSYSubtitleSource.Builder(Uri.fromFile(srtFile).toString())
                .setLabel(item.simpleName)
                .setId(item.id)
                .setMimeType(GSYSubtitleMime.APPLICATION_SUBRIP)
                .setLanguage("zh")
                .setCharsetName("UTF-8")
                .setOffsetMs(viewModel.uiState.value.subtitleOffsetMs)
                .setDefault(true)
                .build()
            bridge.applySource(source)
            bridge.setEnabled(true)
            toastProvider.showToast(
                if (showToast) "字幕切换成功" else "自动加载字幕: ${item.simpleName}")
        }
    }

    /** 字幕 Sheet 打开时首次加载（旧抽屉同语义，VideoDrawerController:160-166） */
    fun ensureInitialLoaded(searched: Boolean, durationMs: Long) {
        if (!searched) viewModel.loadSubtitles(durationMs)
    }

    fun remove() {
        bridge.setEnabled(false)
        viewModel.removeSubtitle()
    }

    /** 偏移/样式随状态同步到内核（两页共用） */
    fun sync(state: VideoUiState) {
        bridge.setOffsetMs(state.subtitleOffsetMs)
        bridge.applyStyle(state.subtitleStyle)
    }
}