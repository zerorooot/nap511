package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.util.runSwallowingErrors

/**
 * 普通直链（mp4 等）抽帧管线：MMS 远程直连 + 播放同源请求头。
 *
 * [FrameSource] 实现 A：适用于非 HLS URL；HLS 场景见 [HlsFrameSource]。
 * 扩展接缝说明与契约见 [FrameSource] KDoc。
 *
 * MMS 网络层不可控（无法限流、取消粒度差），故本管线不做流量收敛；
 * HLS 是主流场景，流量收敛全部在 [HlsFrameSource] 侧完成。
 * 直连侧以复用 [MediaMetadataRetriever] 实例降低逐帧新建/释放开销（同 URL 利于 MMS 连接复用）。
 */
class DirectFrameSource(
    /** 抽帧请求头（与播放请求同源：Cookie + User-Agent，115 防盗链必需） */
    private val headerProvider: () -> Map<String, String>
) : FrameSource {

    // 连接复用：缓存 MMS 实例，避免逐帧新建/释放 MediaMetadataRetriever 的开销；
    // setDataSource 每帧重置数据源（异常无需重建），串行 worker 保证单线程访问
    private val retriever = MediaMetadataRetriever()

    override fun supports(url: String): Boolean = !FrameSource.isHlsUrl(url)

    override suspend fun frameAt(url: String, positionMs: Long): Bitmap? = runCatching {
        // 本地文件 URI 上 MMS 不接受 headers 参数（setDataSource failed），
        // 失败时回落无 headers 重载（headers 仅对 http 防盗链有意义）
        try {
            retriever.setDataSource(url, headerProvider())
        } catch (e: Exception) {
            retriever.setDataSource(url)
        }
        // CLOSEST_SYNC：对齐最近关键帧，牺牲少量精度换取远程抽帧速度
        retriever.getFrameAtTime(positionMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }.onFailure {
        XLog.w("DirectFrameSource: 直连抽帧失败 host=${url.toUri().host} ${it.message}")
    }.getOrNull()

    override fun release() {
        runSwallowingErrors { retriever.release() }
    }
}
