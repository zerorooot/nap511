package github.zerorooot.nap511.ui.screen.video

import android.graphics.Typeface
import android.view.ViewGroup
import com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleStyle
import com.shuyu.gsyvideoplayer.subtitle.GSYSubtitleView
import com.shuyu.gsyvideoplayer.video.StandardGSYVideoPlayer
import github.zerorooot.nap511.ui.model.SubtitleStyleBean

/**
 * GSY 字幕样式兼容层：公开 API 覆盖不到的字体/加粗在此补齐。
 *
 * 单独成文件的理由：这是 View 树操作 + 播放器 SDK 细节，与 Compose
 * 组合层（VideoScreen）的关注点无关；混在组合层里会让「UI 装配」被
 * View 遍历细节淹没。
 */

/**
 * 字幕样式应用：字号/颜色/背景走公开 [StandardGSYVideoPlayer.setSubtitleStyle]；
 * 字体/加粗 GSY 公开 API 不支持，渲染视图 [GSYSubtitleView] 是 public 类且由
 * initSubtitleView 直接 addView 到播放器上，遍历子 View 找到它后用公开
 * setTypeface 设置（免字段反射，找不到时静默降级，与 setSubtitleStyle 行为一致）。
 */
internal fun applySubtitleStyleCompat(player: StandardGSYVideoPlayer, style: SubtitleStyleBean) {
    player.setSubtitleStyle(
        GSYSubtitleStyle.Builder()
            .setTextSizeSp(style.textSizeSp)
            .setTextColor(style.textColor)
            .setBackgroundColor(style.backgroundColor)
            .build()
    )
    (player as? ViewGroup)?.let { root ->
        val subtitleView = collectSubtitleView(root)
        subtitleView?.setTypeface(
            style.fontFamily.typeface,
            if (style.isBold) Typeface.BOLD else Typeface.NORMAL,
        )
    }
}

/** 深度优先找播放器子树里的 GSYSubtitleView（层级浅，仅样式变更时触发一次） */
private fun collectSubtitleView(root: ViewGroup): GSYSubtitleView? {
    for (i in 0 until root.childCount) {
        val child = root.getChildAt(i)
        if (child is GSYSubtitleView) return child
        if (child is ViewGroup) collectSubtitleView(child)?.let { return it }
    }
    return null
}