package github.zerorooot.nap511.platform

import coil.ImageLoader
import github.zerorooot.nap511.util.getCoilCacheUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 缩略图本地缓存路径批量解析抽象。
 *
 * ViewModel 经此抽象在 IO 协程上批量解析 Coil 本地缓存路径，实现组合期零磁盘 I/O（P0-1）；
 * ViewModel 与 Coil 类型解耦，单测中以假件替换即可，无需 Android Context。
 */
interface ThumbnailPathResolver {
    /**
     * 批量解析给定文件 ID 的 Coil 本地缓存路径。
     *
     * 契约：每个 id 必有返回值——非空字符串为本地物理缓存绝对路径，
     * 空字符串表示「已解析但无缓存命中」（与 ThumbLocalPathStore 的值语义一致）。
     */
    suspend fun resolveAll(ids: List<String>): Map<String, String>
}

/**
 * 基于 Coil ImageLoader 的生产实现：内部复用
 * [github.zerorooot.nap511.util.getCoilCacheUrl]（含 lastModified 续期防缓存清理的副作用），
 * 整批解析包裹在单次 [Dispatchers.IO] 调度内，避免逐 key 跳转开销。
 */
class CoilThumbnailPathResolver @Inject constructor(
    private val imageLoader: ImageLoader,
) : ThumbnailPathResolver {
    override suspend fun resolveAll(ids: List<String>): Map<String, String> =
        withContext(Dispatchers.IO) {
            ids.distinct().associateWith { id ->
                getCoilCacheUrl(imageLoader, id) ?: ""
            }
        }
}
