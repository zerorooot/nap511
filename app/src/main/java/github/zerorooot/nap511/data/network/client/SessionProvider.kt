package github.zerorooot.nap511.data.network.client

import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 会话凭证提供器抽象——UserSessionManager object 单例的可注入接口（服务定位器 DI 化）。
 * repository 层等 DI 消费方依赖本接口而非直接引用 object；object 保留为 facade 供调用点渐进迁移。
 */
interface SessionProvider {

    /** 凭证原子读取：cookie/uid/requestLimitCount 来自同一次会话快照 */
    val session: StateFlow<SessionCredentials>
    val cookie: String
    val uid: String
    val requestLimitCount: Int

    fun init(cookie: String, uid: String, requestLimitCount: Int)
    fun updateSession(newCookie: String, newUid: String)
    fun clearSession()
    fun updateCookie(newCookie: String)
    fun updateRequestLimitCount(count: String)
}

/**
 * [SessionProvider] 默认实现：无状态委托 [UserSessionManager]（不复制状态，object 仍是唯一事实源）。
 * 经 Hilt @Binds 绑定为 @Singleton 可注入。
 */
@Singleton
class SessionProviderImpl @Inject constructor() : SessionProvider {
    override val session: StateFlow<SessionCredentials> get() = UserSessionManager.session
    override val cookie: String get() = UserSessionManager.cookie
    override val uid: String get() = UserSessionManager.uid
    override val requestLimitCount: Int get() = UserSessionManager.requestLimitCount

    override fun init(cookie: String, uid: String, requestLimitCount: Int) =
        UserSessionManager.init(cookie, uid, requestLimitCount)

    override fun updateSession(newCookie: String, newUid: String) =
        UserSessionManager.updateSession(newCookie, newUid)

    override fun clearSession() = UserSessionManager.clearSession()

    override fun updateCookie(newCookie: String) = UserSessionManager.updateCookie(newCookie)

    override fun updateRequestLimitCount(count: String) =
        UserSessionManager.updateRequestLimitCount(count)
}