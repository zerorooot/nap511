package github.zerorooot.nap511.ui.activity.helper

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.R
import github.zerorooot.nap511.ui.adapter.VideoOptionAdapter
import github.zerorooot.nap511.ui.player.MyGSYVideoPlayer
import github.zerorooot.nap511.ui.viewmodel.VideoViewModel
import github.zerorooot.nap511.util.ConfigKeyUtil

class VideoDrawerController(
    private val context: Context,
    private val videoPlayer: MyGSYVideoPlayer,
    private val viewModel: VideoViewModel,
    private val subtitlePanelController: SubtitlePanelController
) {
    private val episodeAdapter: VideoOptionAdapter
    private val speedAdapter: VideoOptionAdapter
    private val scaleAdapter: VideoOptionAdapter
    // 循环模式适配器（播放页内临时切换，不回写设置）
    private val repeatAdapter: VideoOptionAdapter

    init {
        val rvDrawer = videoPlayer.findViewById<RecyclerView>(R.id.rv_drawer)
        if (rvDrawer != null) {
            rvDrawer.layoutManager = LinearLayoutManager(context)
        }

        // 1. 选集适配器
        val episodeTitles = setEpisodeTitles()
        episodeAdapter = VideoOptionAdapter(
            options = episodeTitles,
            selectedIndex = viewModel.uiState.value.fileBeanIndex
        ) { index, _ ->
            if (index != viewModel.uiState.value.fileBeanIndex) {
                videoPlayer.setSubtitleEnabled(false)
            }
            viewModel.playVideoAtIndex(
                index,
                videoPlayer.currentPositionWhenPlaying
            )
            videoPlayer.hideAllDrawers()
        }

        // 2. 倍速适配器
        val speedValues =
            floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.25f, 2.5f, 3.0f)
        val speedTitles = listOf(
            "0.5X", "0.75X", "1.0X", "1.25X", "1.5X", "1.75X", "2.0X", "2.25X", "2.5X", "3.0X"
        )
        val defaultSpeedIndex = 2
        speedAdapter = VideoOptionAdapter(speedTitles, defaultSpeedIndex) { index, _ ->
            val speedVal = speedValues[index]
            videoPlayer.currentPlayer.setSpeed(speedVal, true)
            videoPlayer.setSpeedText(if (speedVal == 1.0f) "倍速" else "${speedVal}X")
            videoPlayer.hideAllDrawers()
        }

        // 3. 画面比例与画面旋转适配器
        val scaleTypes = intArrayOf(0, 1, 2, 3, 4)
        val scaleTitles = listOf(
            "默认", "16:9", "4:3", "全屏", "拉伸",
            "顺时针旋转 90°", "逆时针旋转 90°", "恢复默认角度"
        )
        val defaultScaleIndex = 0
        scaleAdapter = VideoOptionAdapter(
            options = scaleTitles,
            selectedIndex = defaultScaleIndex,
            isOptionSelectable = { it < 5 }
        ) { index, title ->
            when (index) {
                in 0..4 -> {
                    XLog.d("VideoDrawerController: 切换画面比例: $title (type=${scaleTypes[index]})")
                    videoPlayer.setAspectScale(scaleTypes[index])
                }

                5 -> {
                    XLog.d("VideoDrawerController: 顺时针旋转 90°")
                    videoPlayer.rotateVideo(90)
                }

                6 -> {
                    XLog.d("VideoDrawerController: 逆时针旋转 90°")
                    videoPlayer.rotateVideo(-90)
                }

                7 -> {
                    XLog.d("VideoDrawerController: 恢复默认画面角度")
                    videoPlayer.resetVideoRotation()
                }
            }
            videoPlayer.hideAllDrawers()
        }

        // 4. 循环模式适配器（播放页内临时切换，不回写设置）
        //    条目直接来自 R.array.videoRepeatMode，与设置页文案完全一致
        val repeatModes = context.resources.getStringArray(R.array.videoRepeatMode).toList()
        repeatAdapter = VideoOptionAdapter(
            // 初始高亮按当前模式在数组中的位置；非法值回落 0（播完暂停）
            options = repeatModes,
            selectedIndex = repeatModes.indexOf(viewModel.videoRepeatMode).coerceAtLeast(0)
        ) { _, title ->
            // 缩写只算一次：既用于胶囊文案，也用于日志
            val abbrev = repeatAbbrev(title)
            viewModel.setVideoRepeatMode(title)
            videoPlayer.setRepeatModeText(abbrev)
            XLog.d("VideoDrawerController: 切换循环模式: $title -> $abbrev")
            videoPlayer.hideAllDrawers()
        }

        // 监听抽屉打开事件
        if (rvDrawer != null) {
            val layoutSubtitlePanel = videoPlayer.findViewById<View>(R.id.layout_subtitle_panel)
            videoPlayer.setOnDrawerOpenListener { type ->
                val rvParams = rvDrawer.layoutParams as? FrameLayout.LayoutParams
                if (type == MyGSYVideoPlayer.DrawerType.SUBTITLE) {
                    rvParams?.gravity = Gravity.TOP
                } else {
                    rvParams?.gravity = Gravity.CENTER
                }
                rvDrawer.layoutParams = rvParams
                layoutSubtitlePanel?.visibility = View.GONE

                // 切换抽屉时统一更新/重置空状态与列表控件显隐
                subtitlePanelController.updateSubtitleEmptyState()

                when (type) {
                    MyGSYVideoPlayer.DrawerType.EPISODE -> {
                        rvDrawer.adapter = episodeAdapter
                        val currentIndex = viewModel.uiState.value.fileBeanIndex
                        if (currentIndex >= 0) {
                            // 将当前行提前 3 行显示，使播放行接近中央
                            rvDrawer.scrollToPosition((currentIndex - 3).coerceAtLeast(0))
                        }
                    }

                    MyGSYVideoPlayer.DrawerType.SPEED -> {
                        rvDrawer.adapter = speedAdapter
                    }

                    MyGSYVideoPlayer.DrawerType.SCALE -> {
                        rvDrawer.adapter = scaleAdapter
                    }

                    // 循环模式抽屉：必须显式写，否则会静默落进下列 else，
                    // 导致抽屉里挂着上一次的 adapter
                    MyGSYVideoPlayer.DrawerType.REPEAT -> {
                        rvDrawer.adapter = repeatAdapter
                    }

                    MyGSYVideoPlayer.DrawerType.SUBTITLE -> {
                        layoutSubtitlePanel?.visibility = View.VISIBLE
                        rvDrawer.adapter = subtitlePanelController.subtitleAdapter
                        if (!viewModel.uiState.value.searchedSubtitle) {
                            viewModel.loadSubtitles(videoPlayer.duration)
                        }
                        val etSearch = videoPlayer.findViewById<EditText>(R.id.et_subtitle_search)
                        if (etSearch != null && etSearch.text.isNullOrEmpty()) {
                            etSearch.setText(viewModel.uiState.value.defaultSearchKeyword)
                        }
                    }

                    else -> {}
                }
            }
        }

        // 打开播放器时按当前模式填入胶囊缩写（XML 里的静态「暂停」仅为兜底）
        // 此处位于 init 内、控制器构造时执行，晚于 viewModel.initParams，读取安全
        videoPlayer.setRepeatModeText(repeatAbbrev(viewModel.videoRepeatMode))
    }

    // 更新选中的视频集数时
    fun updateEpisodeSelectedIndex(fileBeanIndex: Int) {
        episodeAdapter.updateSelectedIndex(fileBeanIndex)
        if (fileBeanIndex >= 0 && videoPlayer.currentDrawerType == MyGSYVideoPlayer.DrawerType.EPISODE) {
            // 将当前行提前 3 行显示，使播放行接近中央
            videoPlayer.findViewById<RecyclerView>(R.id.rv_drawer)
                ?.scrollToPosition((fileBeanIndex - 3).coerceAtLeast(0))
        }
    }

    /**
     * 动态刷新选集抽屉的数据源（当发生移除或撤回导致列表变动时）
     */
    fun refreshEpisodeDrawer() {
        val episodeTitles = setEpisodeTitles()
        episodeAdapter.updateData(episodeTitles, viewModel.uiState.value.fileBeanIndex)
    }

    private fun setEpisodeTitles(): List<String> {
        return viewModel.videoList.mapIndexed { index, item ->
            val displayIndex = index + 1
            val starPrefix = if (item.isStar) "🌟 " else ""
            if (item.name.isNotEmpty()) {
                "${starPrefix}P$displayIndex ${item.time} ${item.name}"
            } else {
                "${starPrefix}第 $displayIndex 集"
            }
        }
    }

    /**
     * 循环模式全称 → 胶囊上行两字缩写
     *
     * 按 ConfigKeyUtil 常量值匹配（不依赖数组顺序，调整 strings.xml 顺序不会错位）；
     * 未知值/空串回落「暂停」，与 decideRepeatAction 的 else -> NONE 保持一致。
     *
     * 说明：缩写无法从全称机械推导（「播完暂停」取 3-4 字、「列表循环」取 1-2 字，
     * 取字规则不一致，任何 substring 都错），故保留独立映射。
     */
    private fun repeatAbbrev(mode: String): String = when (mode) {
        ConfigKeyUtil.REPEAT_MODE_AUTO_NEXT -> "连播"
        ConfigKeyUtil.REPEAT_MODE_LIST -> "列表"
        ConfigKeyUtil.REPEAT_MODE_SINGLE -> "单集"
        else -> "暂停"
    }
}
