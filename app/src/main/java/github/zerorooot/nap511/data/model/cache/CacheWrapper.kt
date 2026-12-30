package github.zerorooot.nap511.data.model.cache

import com.google.gson.annotations.SerializedName
import github.zerorooot.nap511.data.model.FilesBean

/**
 * 文件目录磁盘与内存缓存封装对象
 *
 * 显式添加 @SerializedName 注解以确保落盘到本地 JSON 缓存文件时，字段名不受 R8 代码混淆影响 * 保障应用版本迭代与构建类型切换时的持久化兼容性。
 *
 * @param data 目录下的文件集合实体
 * @param timestamp 缓存创建或更新时的毫秒时间戳（用于 TTL 有效期检查）
 */
data class CacheWrapper(
    @SerializedName("data")
    val data: FilesBean,

    @SerializedName("timestamp")
    val timestamp: Long = System.currentTimeMillis(),

    /**
     * 格式化版本位：标记 data.fileIco 是否已经过 formatFileBeanList 计算。
     * 读侧（FileCacheManager.peekMemoryFormatted）见 FORMATTED 即跳过 formatFileBeanList 直出（主线程 O(N)→O(1)）。
     *
     * @Transient 不参与 Gson 磁盘持久化。根源是本位与 fileIco 的持久化不一致：
     * fileIco 自身为 @Transient（见 FileBean，不落盘），若版本位随缓存落盘，磁盘读回的条目
     * 会带「已格式化」标签（fv=1）而 fileIco 回落默认值 other——读侧见版本位跳过 format
     * 直出 other 图标（症状：重进目录时文件图标全变 other）。
     * 不持久化后：磁盘读回条目恒落 LEGACY(0)（Gson 对缺失字段经 Unsafe 实例化置 0；
     * 旧缓存磁盘上虽写有 fv，亦因 transient 被跳过），一律走 format 路径重算；
     * 内存条目（put 写入 FORMATTED）不受影响，快路径优化保留。
     */
    @Transient
    val formatVersion: Int = FORMAT_VERSION_LEGACY
) {
    companion object {
        /** 旧版/未标记缓存（之前写入或原始数据）：读侧需 formatFileBeanList 后再展示 */
        const val FORMAT_VERSION_LEGACY = 0

        /** 已格式化缓存：读侧可跳过 formatFileBeanList 直接展示（主线程 O(N)→O(1)） */
        const val FORMAT_VERSION_FORMATTED = 1
    }
}
