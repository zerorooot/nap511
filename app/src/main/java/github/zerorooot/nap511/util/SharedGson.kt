package github.zerorooot.nap511.util

import com.google.gson.Gson

/**
 * 进程级共享 Gson 实例。
 *
 * Gson 构造较重（TypeAdapter 缓存初始化），仓内散落新建的实例各自重建缓存、
 * 热路径（日志拼接/缓存序列化）重复付出构造成本；统一为单一共享实例。
 * Gson 配置完成后无状态、线程安全，可并发使用。
 */
val sharedGson: Gson = Gson()