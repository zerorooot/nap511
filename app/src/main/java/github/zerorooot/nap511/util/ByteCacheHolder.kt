package github.zerorooot.nap511.util

import github.zerorooot.nap511.data.model.FileBean

/**
 * 查看器状态仓的瞬态字节缓存契约：TextFileHelper.fetchBytes 仅依赖本契约——
 * util 层不再依赖 ui.model.MediaViewerStateHolder（分层违规方向反转：
 * UI 侧 holder 实现本契约，依赖指向 util）。
 */
interface ByteCacheHolder {
    fun getCachedBytes(file: FileBean): ByteArray?
    fun putCachedBytes(file: FileBean, bytes: ByteArray)
}
