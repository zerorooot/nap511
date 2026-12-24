package github.zerorooot.nap511.data.network.client

import github.zerorooot.nap511.util.ConfigKeyUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 会话凭证的不可变快照。
 *
 * 之所以把 cookie / uid / requestLimitCount 打包成一个整体，而不是拆成三个独立字段，
 * 是为了让"读一组凭证"成为**单次原子读取**：`val s = UserSessionManager.session.value`
 * 之后的 `s.cookie` 与 `s.uid` 必然来自同一次会话，不会出现 A 的 cookie 拼上 B 的 uid。
 *
 * @param cookie 当前登录凭证 Cookie
 * @param uid 当前登录用户 UID
 * @param requestLimitCount 单次列表请求的文件数量上限（属用户偏好，非凭证，寄居于此仅为集中管理）
 */
data class SessionCredentials(
    val cookie: String = "",
    val uid: String = "",
    val requestLimitCount: Int = ConfigKeyUtil.DEFAULT_REQUEST_LIMIT_COUNT,
)

/**
 * 全局用户会话内存状态管理器 (UserSessionManager)
 *
 * 遵循职责单一与纯内存状态原则：
 * 仅负责应用运行期间会话凭证（Cookie、UID、请求阈值等）的快速存取与状态观察。
 * 磁盘持久化完全解耦，由上层领域仓储（如 SettingsRepository / AuthRepository）统一负责。
 *
 * 【为什么不用 Compose 的 mutableStateOf】
 * 本类会被 OkHttp 拦截器、Repository、ViewModel 等大量后台线程直接读写。Compose 快照状态是
 * UI 线程范畴的产物：在全局单例中创建后，其"出生快照"会绑定到首次触碰它的线程，一旦主线程在
 * 组合期读到尚未 apply 的快照，就会抛出
 * `IllegalStateException: Reading a state that was created after the snapshot was taken or in
 * a snapshot that has not yet been applied`。
 * 因此底层统一使用 [MutableStateFlow]：线程安全、无快照语义，任意线程读取到的都是不可变快照值。
 *
 * 【读取契约】
 * - 便捷 getter（[cookie] / [uid] / [requestLimitCount]）是**一次性读取**，
 *   在组合期调用**不会订阅重组**。仅适用于事件回调、网络请求组装等一次性取值场景。
 * - 需要驱动重组时，必须订阅 [session] 流：
 *   `val session by UserSessionManager.session.collectAsStateWithLifecycle()`，
 *   或按需窄化：`UserSessionManager.session.map { it.uid }.distinctUntilChanged()`。
 * - 需要同时使用多个字段时，**必须先取一次快照再取字段**，避免跨字段撕裂：
 *   `val s = UserSessionManager.session.value; use(s.cookie, s.uid)`。
 */
object UserSessionManager {

    private val _session = MutableStateFlow(SessionCredentials())

    /** 会话凭证快照流：需要响应式或需要多字段一致性时订阅此流 */
    val session: StateFlow<SessionCredentials> = _session.asStateFlow()

    /** 当前登录凭证 Cookie。一次性读取，不订阅重组 */
    val cookie: String get() = _session.value.cookie

    /** 当前登录用户 UID。一次性读取，不订阅重组 */
    val uid: String get() = _session.value.uid

    /** 单次列表请求的文件数量上限。一次性读取，不订阅重组 */
    val requestLimitCount: Int get() = _session.value.requestLimitCount

    /** 用持久化层读出的凭证整体重置会话（应用启动时调用一次） */
    fun init(cookie: String, uid: String, requestLimitCount: Int) {
        _session.value = SessionCredentials(cookie, uid, requestLimitCount)
    }

    /** 原子替换 cookie 与 uid，保证两者始终来自同一次会话 */
    fun updateSession(newCookie: String, newUid: String) {
        _session.update { it.copy(cookie = newCookie, uid = newUid) }
    }

    fun clearSession() {
        updateSession("", "")
    }

    fun updateCookie(newCookie: String) {
        _session.update { it.copy(cookie = newCookie) }
    }

    fun updateRequestLimitCount(count: String) {
        // 先解析再进入 update：保持既有语义（非法输入抛 NumberFormatException），且不在 update 块内抛异常
        val parsed = count.toInt()
        _session.update { it.copy(requestLimitCount = parsed) }
    }
}