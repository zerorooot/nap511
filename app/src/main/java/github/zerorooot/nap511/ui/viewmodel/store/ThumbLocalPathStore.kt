package github.zerorooot.nap511.ui.viewmodel.store

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot

/**
 * 缩略图本地缓存路径账本（fileId → Coil 本地缓存绝对路径）。
 *
 * 由 ViewModel 在 Dispatchers.IO 上批量解析 [github.zerorooot.nap511.util.getCoilCacheUrl]
 * 后写入，UI 组合期只读表零磁盘 I/O（P0-1 性能优化，替代 FileThumbnail 组合期同步查盘）。
 *
 * 值语义：非空 = 本地物理缓存路径；空字符串 = 已解析但确认无缓存。
 *
 * 快照语义澄清（runtime 1.13 源码核实）：SnapshotStateMap 的读写记录挂在 map 级
 * StateMapStateRecord 上，**任何写入使该 map 的所有读取方一起失效**，并非按 key 精准失效。
 * 因此 [putAll] 必须包裹单次快照事务批量提交，将失效收敛为一轮重组；
 * UI 侧应通过 [snapshot] 传入只读副本而非活 map，避免 @Immutable 容器携带原地可变状态。
 */
class ThumbLocalPathStore {

    val localPaths = mutableStateMapOf<String, String>()

    /** 该 key 是否已完成过解析（命中与否均算） */
    fun isResolved(key: String): Boolean = localPaths.containsKey(key)

    /** 批量写入：单次快照事务提交，避免逐条写入引发的多次重组 */
    fun putAll(entries: Map<String, String>) {
        if (entries.isEmpty()) return
        Snapshot.withMutableSnapshot {
            entries.forEach { entry -> localPaths[entry.key] = entry.value }
        }
    }

    /** Coil 磁盘/内存缓存被全量清理时调用：已解析路径全部失效，等待列表刷新后重新解析 */
    fun clear() {
        if (localPaths.isEmpty()) return
        Snapshot.withMutableSnapshot { localPaths.clear() }
    }

    /**
     * 当前账本的只读快照，供 UI 层传入 @Immutable 容器（如 FileListDataState）。
     *
     * 返回普通 Map 副本：避免 @Immutable 容器携带原地可变的 SnapshotStateMap（实例不变
     * 但内容被改、依赖跳过逻辑会漏更新的陷阱）。账本写入频率低（仅列表加载后一轮），
     * 每次容器重建时取快照的代价可忽略。
     */
    fun snapshot(): Map<String, String> = localPaths.toMap()
}