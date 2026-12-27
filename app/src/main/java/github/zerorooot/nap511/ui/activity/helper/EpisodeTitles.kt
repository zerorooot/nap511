package github.zerorooot.nap511.ui.activity.helper

import github.zerorooot.nap511.data.model.VideoBean
import github.zerorooot.nap511.util.ConfigKeyUtil

/**
 * 选集标题与循环模式缩写：新旧两页共用的纯函数（自 VideoDrawerController 抽出）。
 */
fun buildEpisodeTitles(videoList: List<VideoBean>): List<String> =
    videoList.mapIndexed { index, item ->
        val displayIndex = index + 1
        val starPrefix = if (item.isStar) "🌟 " else ""
        if (item.name.isNotEmpty()) {
            "${starPrefix}P$displayIndex ${item.time} ${item.name}"
        } else {
            "${starPrefix}第 $displayIndex 集"
        }
    }

/**
 * 循环模式全称 → 胶囊/标签两字缩写（按 ConfigKeyUtil 常量值匹配，不依赖数组顺序）。
 * 缩写无法从全称机械推导，故保留独立映射（同原 VideoDrawerController.repeatAbbrev 注释）。
 */
fun repeatModeAbbrev(mode: String): String = when (mode) {
    ConfigKeyUtil.REPEAT_MODE_AUTO_NEXT -> "连播"
    ConfigKeyUtil.REPEAT_MODE_LIST -> "列表"
    ConfigKeyUtil.REPEAT_MODE_SINGLE -> "单集"
    else -> "暂停"
}