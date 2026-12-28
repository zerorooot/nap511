package github.zerorooot.nap511.ui.model

import android.graphics.Color
import android.graphics.Typeface
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.util.subtitle.SubtitleEntry

/**
 * 统一字幕/歌词 UI 状态数据类
 */
data class SubtitleUiState(
    val subtitles: List<SubtitleItem> = emptyList(),
    val selectedSubtitle: SubtitleItem? = null,
    val offsetMs: Long = 0L,
    val isLoading: Boolean = false,
    val isSearchLoading: Boolean = false,
    val searchedSubtitle: Boolean = false,
    val defaultSearchKeyword: String = "",
    val currentLocalSubtitles: List<SubtitleItem> = emptyList(),

    // 音频播放歌词/字幕逐行匹配状态
    val entries: List<SubtitleEntry> = emptyList(),
    val currentText: String = "",
    val currentIndex: Int = -1,

    // 视频字幕样式控制
    val subtitleStyle: SubtitleStyleBean = SubtitleStyleBean()
)

/**
 * 字体种类枚举
 */
enum class FontFamilyType(val label: String, val typeface: Typeface?) {
    DEFAULT("默认", Typeface.DEFAULT),
    SANS_SERIF("无衬线", Typeface.SANS_SERIF),
    SERIF("衬线", Typeface.SERIF),
    MONOSPACE("等宽", Typeface.MONOSPACE)
}

/**
 * 字幕样式自定义配置类
 */
data class SubtitleStyleBean(
    val textSizeSp: Float = 24f,
    val textColor: Int = Color.WHITE,
    val fontFamily: FontFamilyType = FontFamilyType.DEFAULT,
    val isBold: Boolean = false,
    val backgroundColor: Int = Color.TRANSPARENT
)
