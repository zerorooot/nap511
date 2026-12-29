package github.zerorooot.nap511.util

import android.content.Intent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 视频启动参数 Intent extra 的传输契约：LaunchVideoParams 整包 JSON 经 GZip 压缩后
 * 以 ByteArray extra 传递。Binder 事务体积上限（约 1MB）为单次事务全部 extra 共享，
 * 5000 视频目录的整包 JSON 约 0.6-1MB 贴红线，8k+ 目录点播放会抛
 * TransactionTooLargeException；路径/名称类 JSON 压缩比 5-10x，压缩后体积回落到红线内。
 * 生产方 FileOpener.openVideo，消费方 ComposeVideoActivity / VideoActivity，读写均须走本契约。
 */
object VideoLaunchExtras {

    private const val KEY = "bean"

    fun putParams(intent: Intent, json: String) {
        val raw = json.toByteArray(Charsets.UTF_8)
        val compressed = ByteArrayOutputStream(raw.size)
        GZIPOutputStream(compressed).use { it.write(raw) }
        intent.putExtra(KEY, compressed.toByteArray())
    }

    fun readParams(intent: Intent): String? {
        val compressed = intent.getByteArrayExtra(KEY) ?: return null
        return GZIPInputStream(ByteArrayInputStream(compressed)).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }
}
