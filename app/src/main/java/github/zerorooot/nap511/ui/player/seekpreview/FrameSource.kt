package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap

/**
 * Seek 预览抽帧接缝：给定播放 URL 与目标时刻，产出预览帧 [Bitmap]。
 *
 * ## 为什么存在这个接缝
 * [VideoPreviewController] 只负责「调度」（防抖/合并 worker/预取/缓存/悬浮层），
 * 「帧从哪来」全部委派给本接口。当前两个实现按 [supports] 依 URL 类型自动选用，
 * 控制器不感知任何管线内部细节：
 * - [HlsFrameSource]：HLS（.m3u8）管线——Playlist 解析 → 分片下载 → 本地抽帧；
 * - [DirectFrameSource]：普通直链（mp4 等）——MMS 带请求头远程直连抽帧。
 *
 * ## 功能要长时如何扩展
 * 实现本接口并通过 [VideoPreviewController] 主构造器的 `frameSources` 注入即可，
 * 控制器自动让其参与调度、预取与缓存，零改动。典型扩展方向：
 * - VTT 缩略图条：实现 gsyvideoplayer-java 的 `GSYVideoPreviewProvider` + 图片加载，免网络抽帧；
 * - 磁盘缓存层：装饰器包装现有实现，冷启动先查磁盘、零重复抽帧；
 * - 其他播放器/缩略图条场景：直接复用现有实现，仅需提供 URL 与请求头。
 *
 * ## 契约
 * - [frameAt]/[warm] 由调用方置于协程 IO 调度器上执行，实现内可做阻塞 IO；
 * - [frameAt] 返回 null 表示抽帧失败，调用方静默降级（仅不显示预览）；
 *   实现须自行捕获异常，不得向调用方抛出；
 * - [supports] 命中判定应互斥（控制器按列表顺序取第一个匹配者）；
 * - [release] 在宿主销毁时调用，释放持有的资源（临时文件、连接等）。
 */
interface FrameSource {

    /** 该数据源能否处理给定播放 URL */
    fun supports(url: String): Boolean

    /** 抽取目标时刻的帧；失败返回 null（实现须捕获全部异常） */
    suspend fun frameAt(url: String, positionMs: Long): Bitmap?

    /** 拖动按下时预热：预先拉取后续抽帧必然用到的资源（如 Playlist 时间轴）；默认无操作 */
    fun warm(url: String) {}

    /** 释放持有的资源；默认无操作 */
    fun release() {}

    companion object {
        /** HLS Playlist URL 后缀 */
        const val M3U8_SUFFIX = ".m3u8"

        /** 是否 HLS 地址（忽略 query 参数做后缀判定） */
        fun isHlsUrl(url: String): Boolean = url.substringBefore('?').endsWith(M3U8_SUFFIX)
    }
}