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

    /** 格式化版本位。Gson 对缺失字段经 Unsafe 实例化置 0（LEGACY），天然兼容旧缓存。 */
    @SerializedName("fv")
    val formatVersion: Int = FORMAT_VERSION_LEGACY
) {
    companion object {
        /** 旧版/未标记缓存（之前写入或原始数据）：读侧需 formatFileBeanList 后再展示 */
        const val FORMAT_VERSION_LEGACY = 0

        /** 已格式化缓存：读侧可跳过 formatFileBeanList 直接展示（主线程 O(N)→O(1)） */
        const val FORMAT_VERSION_FORMATTED = 1
    }
}
