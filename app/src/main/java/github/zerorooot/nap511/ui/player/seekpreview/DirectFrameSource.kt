package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.elvishew.xlog.XLog

/**
 * 普通直链（mp4 等）抽帧管线：MMS 远程直连 + 播放同源请求头。
 *
 * [FrameSource] 实现 A：适用于非 HLS URL；HLS 场景见 [HlsFrameSource]。
 * 扩展接缝说明与契约见 [FrameSource] KDoc。
 *
 * MMS 网络层不可控（无法限流、取消粒度差），故本管线不做流量收敛；
 * HLS 是主流场景，流量收敛全部在 [HlsFrameSource] 侧完成。
 */
class DirectFrameSource(
    /** 抽帧请求头（与播放请求同源：Cookie + User-Agent，115 防盗链必需） */
    private val headerProvider: () -> Map<String, String>
) : FrameSource {

    override fun supports(url: String): Boolean = !FrameSource.isHlsUrl(url)

    override suspend fun frameAt(url: String, positionMs: Long): Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            // 本地文件 URI 上 MMS 不接受 headers 参数（setDataSource failed），
            // 失败时回落无 headers 重载（headers 仅对 http 防盗链有意义）
            try {
                retriever.setDataSource(url, headerProvider())
            } catch (e: Exception) {
                retriever.setDataSource(url)
            }
            // CLOSEST_SYNC：对齐最近关键帧，牺牲少量精度换取远程抽帧速度
            retriever.getFrameAtTime(
                positionMs * 1000,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
        } finally {
            runCatching { retriever.release() }
        }
    }.onFailure {
        XLog.w("DirectFrameSource: 直连抽帧失败 host=${Uri.parse(url).host} ${it.message}")
    }.getOrNull()
}
