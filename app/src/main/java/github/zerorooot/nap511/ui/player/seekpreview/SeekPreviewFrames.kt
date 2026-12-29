package github.zerorooot.nap511.ui.player.seekpreview

import android.graphics.Bitmap
import androidx.core.graphics.scale

/**
 * seek 预览帧降采样共享件。
 *
 * 预览浮层仅 160dp，全分辨率源帧是纯浪费：4K 直连抽帧单帧 ≈33MB，12 帧缓存 ≈400MB 常驻堆内。
 * 降采样到 [PREVIEW_WIDTH] 宽后单帧 ≈230KB，内存峰值 -90%+。纯函数跨文件共享（HlsFrameSource
 * 与直连抽帧收口点复用）。
 */
internal object SeekPreviewFrames {

    /** 预览帧降采样目标宽度：160dp 浮层 @2x 屏刚好 */
    const val PREVIEW_WIDTH = 320

    /** 降采样到 [PREVIEW_WIDTH] 宽并回收原图（已不超目标宽则原样返回） */
    fun downsample(bitmap: Bitmap): Bitmap {
        if (bitmap.width <= PREVIEW_WIDTH) return bitmap
        val scaled = bitmap.scale(PREVIEW_WIDTH, bitmap.height * PREVIEW_WIDTH / bitmap.width, false)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }
}