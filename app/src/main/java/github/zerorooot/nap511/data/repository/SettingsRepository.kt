package github.zerorooot.nap511.data.repository

import com.elvishew.xlog.XLog
import javax.inject.Inject
import javax.inject.Singleton
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.JsonObject
import github.zerorooot.nap511.ui.model.SettingUiState
import github.zerorooot.nap511.util.ConfigKeyUtil
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.util.crypto.KeystoreCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// 数据源扩展声明：定义在文件顶层，专供 AppContainer 或 getInstance 生产构建使用
val Context.settingDataStore: DataStore<Preferences> by preferencesDataStore(name = "Setting")

/**
 * 设置仓储契约接口
 */
interface SettingsRepository {

    /**
     * 获取指定 Key 的 Flow 数据流（轻量读取单个 Key）
     */
    fun <T : Any> getDataFlow(key: String, defaultValue: T): Flow<T>

    /**
     * 挂起函数获取指定 Key 的当前值（轻量读取单个 Key）
     */
    suspend fun <T : Any> getDataSuspend(key: String, defaultValue: T): T

    /**
     * 统一暴露设置状态的 StateFlow (支持预热与状态复用)
     * 【冷启动性能优化】：对 DataStore 磁盘流进行单次映射     * 避免了原先 31 个独立 Flow 及多层 combine 产生的协同与微任务调度开销，显著加速冷启动首帧就绪速度。
     */
    val settingUiStateFlow: StateFlow<SettingUiState>

    /**
     * 保存单个配置项
     */
    suspend fun <T : Any> saveData(key: String, newValue: T)

    /**
     * 批量保存配置项：多次写入合并为单事务（一次 IO、一次发射），
     * 替代 N 次连续 saveData
     */
    suspend fun saveDataBatch(entries: Map<String, Any>)

    /**
     * 导入并解析 JsonObject 配置信息，存储至 DataStore
     */
    suspend fun importConfig(jsonObject: JsonObject)

    /**
     * 重置除登录凭证外的所有配置
     */
    suspend fun resetConfig()
}

/**
 * 基于 Jetpack DataStore 的设置仓储默认生产实现
 */
@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>, // 核心：构造注入 DataStore 实例
    private val keystoreCipher: KeystoreCipher, // 敏感键加解密（Hilt 注入；JVM 测试注入明文实现）
) : SettingsRepository {

    // 独立的作用域，用于后台预热 DataStore
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 敏感键：值以 Keystore 密文落盘，读取透明解密；旧版明文原样透传（双读开关） */
    private val ENCRYPTED_KEYS = setOf(
        ConfigKeyUtil.COOKIE,
        ConfigKeyUtil.PASSWORD,
        ConfigKeyUtil.ARIA2_TOKEN
    )

    init {
        // 一次性搬运迁移：旧版明文敏感值重写为 Keystore 密文。
        // 直读原始 Preferences（绕开 getDataFlow 的 readSensitive 解密路径）并在同一事务内判密文标记——
        // 原实现经 getDataSuspend 读取，该路径对 ENCRYPTED_KEYS 已经 readSensitive 解密，读回恒为明文、
        // isEncrypted 恒 false，「迁移后密文命中即跳过」不成立，致每次冷启动对三个敏感键重复加密写回；
        // 现已加密（带 enc1: 标记）者跳过，恢复真幂等。读-判-写在单事务内原子完成，消除与 checkLogin
        // 写新密文的竞态回滚窗口。
        // best-effort：Keystore 异常时记录并跳过（双读开关保证明文透传仍可用），
        // 后台协程无异常处理器，不加守卫则任何加解密失败都会崩进程
        repositoryScope.launch {
            runCatching {
                dataStore.edit { preferences ->
                    ENCRYPTED_KEYS.forEach { key ->
                        val prefKey = getValueKey(key, "")
                        val stored = preferences[prefKey]
                        if (!stored.isNullOrEmpty() && !keystoreCipher.isEncrypted(stored)) {
                            preferences[prefKey] = keystoreCipher.encrypt(stored)
                        }
                    }
                }
            }.onFailure {
                XLog.e("SettingsRepository: 敏感值迁移失败（明文透传不受影响）", it)
            }
        }
    }

    /**
     * 获取指定 Key 的 Flow 数据流（轻量读取单个 Key）
     */
    override fun <T : Any> getDataFlow(key: String, defaultValue: T): Flow<T> {
        val prefKey = getValueKey(key, defaultValue)
        return dataStore.data.map { preferences ->
            val stored = preferences[prefKey] ?: return@map defaultValue
            @Suppress("UNCHECKED_CAST")
            if (stored is String && key in ENCRYPTED_KEYS) {
                keystoreCipher.readSensitive(stored) as T
            } else {
                stored as T
            }
        }
    }

    /**
     * 挂起函数获取指定 Key 的当前值（轻量读取单个 Key）
     */
    override suspend fun <T : Any> getDataSuspend(key: String, defaultValue: T): T {
        return getDataFlow(key, defaultValue).first()
    }

    private val defaultSettingUiState = SettingUiState()

    /**
     * 统一暴露设置状态的 StateFlow (支持预热与状态复用)
     * 【冷启动性能优化】：对 DataStore 磁盘流进行单次映射     * 避免了原先 31 个独立 Flow 及多层 combine 产生的协同与微任务调度开销，显著加速冷启动首帧就绪速度。
     */
    override val settingUiStateFlow: StateFlow<SettingUiState> = dataStore.data
        .map { pref ->
            val default = defaultSettingUiState
            SettingUiState(
                isLoaded = true, // 核心：磁盘 DataStore 产生第一组真实数据后标记为就绪
                uid = pref[stringPreferencesKey(ConfigKeyUtil.UID)] ?: default.uid,
                // 敏感键透明解密（双读开关：旧版明文原样）
                cookie = pref[stringPreferencesKey(ConfigKeyUtil.COOKIE)]
                    ?.let { keystoreCipher.readSensitive(it) } ?: default.cookie,
                password = pref[stringPreferencesKey(ConfigKeyUtil.PASSWORD)]
                    ?.let { keystoreCipher.readSensitive(it) } ?: default.password,
                aria2Url = pref[stringPreferencesKey(ConfigKeyUtil.ARIA2_URL)]
                    ?: ConfigKeyUtil.ARIA2_URL_DEFAULT_VALUE,
                aria2Token = pref[stringPreferencesKey(ConfigKeyUtil.ARIA2_TOKEN)]
                    ?.let { keystoreCipher.readSensitive(it) }
                    ?: default.aria2Token,
                autoRotateEnabled = pref[booleanPreferencesKey(ConfigKeyUtil.AUTO_ROTATE)]
                    ?: default.autoRotateEnabled,
                hideLoadingView = pref[booleanPreferencesKey(ConfigKeyUtil.HIDE_LOADING_VIEW)]
                    ?: default.hideLoadingView,
                earlyLoading = pref[booleanPreferencesKey(ConfigKeyUtil.EARLY_LOADING)]
                    ?: default.earlyLoading,
                saveRequestCache = pref[booleanPreferencesKey(ConfigKeyUtil.SAVE_REQUEST_CACHE)]
                    ?: default.saveRequestCache,
                imageHdPreview = pref[booleanPreferencesKey(ConfigKeyUtil.IMAGE_HD_PREVIEW)]
                    ?: default.imageHdPreview,
                positionAfterAt = pref[booleanPreferencesKey(ConfigKeyUtil.POSITION_AFTER_AT)]
                    ?: default.positionAfterAt,
                forceLoadCache = pref[booleanPreferencesKey(ConfigKeyUtil.FORCE_LOAD_CACHE)]
                    ?: default.forceLoadCache,
                videoLinkMode = pref[booleanPreferencesKey(ConfigKeyUtil.VIDEO_LINK_MODE)]
                    ?: default.videoLinkMode,
                autoJumpRetry = pref[booleanPreferencesKey(ConfigKeyUtil.AUTO_JUMP_RETRY)]
                    ?: default.autoJumpRetry,
                videoSeekPreview = pref[booleanPreferencesKey(ConfigKeyUtil.VIDEO_SEEK_PREVIEW)]
                    ?: default.videoSeekPreview,
                videoUseCompose = pref[booleanPreferencesKey(ConfigKeyUtil.VIDEO_USE_COMPOSE)]
                    ?: default.videoUseCompose,
                videoPipAuto = pref[booleanPreferencesKey(ConfigKeyUtil.VIDEO_PIP_AUTO)]
                    ?: default.videoPipAuto,
                dynamicColorEnabled = pref[booleanPreferencesKey(ConfigKeyUtil.DYNAMIC_COLOR)]
                    ?: default.dynamicColorEnabled,
                themeMode = pref[stringPreferencesKey(ConfigKeyUtil.THEME_MODE)]
                    ?: default.themeMode,
                logEnabled = pref[booleanPreferencesKey(ConfigKeyUtil.LOG)] ?: default.logEnabled,
                currentOfflineTask = pref[stringPreferencesKey(ConfigKeyUtil.CURRENT_OFFLINE_TASK)]
                    ?: default.currentOfflineTask,
                requestLimitCount = pref[stringPreferencesKey(ConfigKeyUtil.REQUEST_LIMIT_COUNT)]
                    ?: default.requestLimitCount,
                defaultOfflineCid = pref[stringPreferencesKey(ConfigKeyUtil.DEFAULT_OFFLINE_CID)]
                    ?: default.defaultOfflineCid,
                defaultOfflinePath = pref[stringPreferencesKey(ConfigKeyUtil.DEFAULT_OFFLINE_PATH)]
                    ?: default.defaultOfflinePath,
                fabPosition = pref[stringPreferencesKey(ConfigKeyUtil.FLOATING_ACTION_BUTTON_POSITION)]
                    ?: default.fabPosition,
                moveFailFile = pref[stringPreferencesKey(ConfigKeyUtil.MOVE_FAIL_FILE)]
                    ?: default.moveFailFile,
                defaultOfflineTime = pref[stringPreferencesKey(ConfigKeyUtil.DEFAULT_OFFLINE_TIME)]
                    ?: default.defaultOfflineTime,
                txtSize = pref[stringPreferencesKey(ConfigKeyUtil.MAX_TXT_SIZE)] ?: default.txtSize,
                expandedScreenEnabled = pref[booleanPreferencesKey(ConfigKeyUtil.EXPANDED_SCREEN)]
                    ?: default.expandedScreenEnabled,
                gridScreenEnabled = pref[booleanPreferencesKey(ConfigKeyUtil.GRID_SCREEN)]
                    ?: default.gridScreenEnabled,
                gridCellMinSize = pref[stringPreferencesKey(ConfigKeyUtil.GRID_CELL_MIN_SIZE)]
                    ?: default.gridCellMinSize,
                autoImagePreviewCount = pref[stringPreferencesKey(ConfigKeyUtil.AUTO_IMAGE_PREVIEW_COUNT)]
                    ?: default.autoImagePreviewCount,
                hideBatteryBanner = pref[booleanPreferencesKey(ConfigKeyUtil.HIDE_BATTERY_BANNER)]
                    ?: default.hideBatteryBanner,
                automaticSubtitle = pref[booleanPreferencesKey(ConfigKeyUtil.AUTOMATIC_SUBTITLE)]
                    ?: default.automaticSubtitle,
                exportSubtitleToSd = pref[booleanPreferencesKey(ConfigKeyUtil.EXPORT_SUBTITLE_TO_SD)]
                    ?: default.exportSubtitleToSd,
                // 循环模式同为 String 存储，沿用 themeMode 的映射写法；缺 key 时回落「不循环」
                videoRepeatMode = pref[stringPreferencesKey(ConfigKeyUtil.VIDEO_REPEAT_MODE)]
                    ?: default.videoRepeatMode,
                // 新开关随 DataStore 磁盘流映射，导入/局域网同步/重置均复用既有链路
                shuffleRandomQueue = pref[booleanPreferencesKey(ConfigKeyUtil.SHUFFLE_RANDOM_QUEUE)]
                    ?: default.shuffleRandomQueue,
                keepFoldersOnTop = pref[booleanPreferencesKey(ConfigKeyUtil.KEEP_FOLDERS_ON_TOP)]
                    ?: default.keepFoldersOnTop,
                skipPinnedOrStarredDelete = pref[booleanPreferencesKey(ConfigKeyUtil.SKIP_PINNED_OR_STARRED_DELETE)]
                    ?: default.skipPinnedOrStarredDelete,
                // 默认播放器包名对照 videoRepeatMode String 写法
                defaultPlayerPackage = pref[stringPreferencesKey(ConfigKeyUtil.DEFAULT_PLAYER_PACKAGE)]
                    ?: default.defaultPlayerPackage
            )
        }.stateIn(
            scope = repositoryScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingUiState(isLoaded = false)
        )

    /**
     * 保存单个配置项
     */
    override suspend fun <T : Any> saveData(key: String, newValue: T) {
        val prefKey = getValueKey(key, newValue)
        dataStore.edit { preferences ->
            // 敏感键以 Keystore 密文落盘
            @Suppress("UNCHECKED_CAST")
            preferences[prefKey] = (
                if (key in ENCRYPTED_KEYS && newValue is String) {
                    keystoreCipher.encrypt(newValue)
                } else newValue
                ) as T
        }
    }

    /**
     * 批量保存配置项：多次写入合并为单 DataStore 事务（一次 IO、一次发射）
     */
    override suspend fun saveDataBatch(entries: Map<String, Any>) {
        dataStore.edit { preferences ->
            entries.forEach { (key, value) ->
                val transformed =
                    if (key in ENCRYPTED_KEYS && value is String) {
                        keystoreCipher.encrypt(value)
                    } else value
                preferences[getValueKey(key, value)] = transformed
            }
        }
    }

    /**
     * 导入并解析 JsonObject 配置信息，存储至 DataStore
     */
    override suspend fun importConfig(jsonObject: JsonObject) {
        // 批量导入：全部键合并为单 DataStore 事务（原逐键连续 saveData，N 次 IO N 次发射）
        val entries = HashMap<String, Any>()
        jsonObject.entrySet().forEach { (key, element) ->
            if (element.isJsonPrimitive) {
                val primitive = element.asJsonPrimitive
                when {
                    primitive.isBoolean -> entries[key] = primitive.asBoolean
                    primitive.isString -> entries[key] = primitive.asString
                    primitive.isNumber -> {
                        val num = primitive.asNumber
                        try {
                            if (num.toDouble() == num.toLong().toDouble()) {
                                if (num.toLong() in Int.MIN_VALUE..Int.MAX_VALUE) {
                                    entries[key] = primitive.asInt
                                } else {
                                    entries[key] = primitive.asLong
                                }
                            } else {
                                entries[key] = primitive.asDouble
                            }
                        } catch (_: Throwable) {
                            entries[key] = primitive.asString
                        }
                    }
                }
            }
        }
        if (entries.isNotEmpty()) {
            saveDataBatch(entries)
        }

        // 如果导入配置包含 Cookie / UID，同步更新 UserSessionManager
        val newCookie =
            if (jsonObject.has(ConfigKeyUtil.COOKIE)) jsonObject.get(ConfigKeyUtil.COOKIE).asString else null
        val newUid =
            if (jsonObject.has(ConfigKeyUtil.UID)) jsonObject.get(ConfigKeyUtil.UID).asString else null
        if (!newCookie.isNullOrEmpty()) {
            // 先取一次会话快照，保证回退用的 uid 与新 cookie 来自同一次会话，避免跨字段撕裂
            val currentUid = UserSessionManager.session.value.uid
            UserSessionManager.updateSession(newCookie, newUid ?: currentUid)
        }
    }

    /**
     * 重置除登录凭证外的所有配置
     */
    override suspend fun resetConfig() {
        val currentUid = getDataSuspend(ConfigKeyUtil.UID, "")
        val currentCookie = getDataSuspend(ConfigKeyUtil.COOKIE, "")
        val currentAvatar = getDataSuspend(ConfigKeyUtil.AVATAR_BEAN, "")
        val password = getDataSuspend(ConfigKeyUtil.PASSWORD, "")

        // 清空与凭证恢复合并为单事务（原 1+N 次事务）
        dataStore.edit { preferences ->
            preferences.clear()
            if (currentUid.isNotEmpty()) {
                preferences[getValueKey(ConfigKeyUtil.UID, currentUid)] = currentUid
            }
            if (currentCookie.isNotEmpty()) {
                preferences[getValueKey(ConfigKeyUtil.COOKIE, currentCookie)] =
                    keystoreCipher.encrypt(currentCookie)
            }
            if (currentAvatar.isNotEmpty()) {
                preferences[getValueKey(ConfigKeyUtil.AVATAR_BEAN, currentAvatar)] = currentAvatar
            }
            if (password.isNotEmpty()) {
                preferences[getValueKey(ConfigKeyUtil.PASSWORD, password)] =
                    keystoreCipher.encrypt(password)
            }
        }
    }

    // =========================================================================
    //  原本 DataStoreUtil 的私有转译辅助方法，现收归为 Class 的私有方法
    // =========================================================================
    @Suppress("UNCHECKED_CAST")
    private fun <T> getValueKey(key: String, defaultValue: T): Preferences.Key<T> {
        return when (defaultValue) {
            is Int -> intPreferencesKey(key)
            is Long -> longPreferencesKey(key)
            is String -> stringPreferencesKey(key)
            is Boolean -> booleanPreferencesKey(key)
            is Float -> floatPreferencesKey(key)
            is Double -> doublePreferencesKey(key)
            is Set<*> -> stringSetPreferencesKey(key)
            else -> throw IllegalArgumentException("Unsupported DataStore type for key: $key")
        } as Preferences.Key<T>
    }
}
