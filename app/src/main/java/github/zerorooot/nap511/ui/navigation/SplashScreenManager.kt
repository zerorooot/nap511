package github.zerorooot.nap511.ui.navigation

import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import github.zerorooot.nap511.data.local.cache.FileCacheManager
import github.zerorooot.nap511.util.runSwallowingErrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

object SplashScreenManager {

    @Volatile
    var isDataReady: Boolean = false
        private set

    /**
     * 为指定的 Activity 配置启动屏生命周期与平滑退出逻辑
     *
     * @param activity 目标宿主 Activity（必须在 super.onCreate() 之前调用）
     * @param scope 在 SplashScreen 展示期间执行异步预加载：
     *      1. 将耗时的磁盘缓存加载（loadAllCache）放在后台异步进行；
     *      2. 等待会话凭证首次初始化完成（[sessionReady]）；
     *      3. 标记 isDataReady = true，促使 SplashScreen 平滑淡出。
     * @param sessionReady 会话凭证就绪信号（由 Application 持有）。传 null 则不门控。
     *      必须门控：会话初始化是异步的，若不等待，MainScreen 首次组合可能读到空凭证
     *      而误以 Route.Login 起步，表现为“偶尔启动先进登录页”。
     * @return 官方的 [SplashScreen] 实例，便于有额外定制需求时继续扩展
     */
    fun setup(
        activity: ComponentActivity,
        scope: CoroutineScope,
        sessionReady: StateFlow<Boolean>? = null,
    ): SplashScreen {
        val splashScreen = activity.installSplashScreen()
        isDataReady = false

        var timeoutJob: Job? = null
        scope.launch(Dispatchers.IO) {
            runSwallowingErrors {
                FileCacheManager.loadAllCache()
            }
            // 等待会话凭证首次初始化完成；runCatching 保证异常时仍能退场（下方另有超时熔断兜底）
            runSwallowingErrors {
                sessionReady?.first { it }
            }
            isDataReady = true
            timeoutJob?.cancel()
        }

        // 超时熔断保护：至多保持 2000ms，防止极端 IO 异常导致长时间卡屏
        timeoutJob = scope.launch(Dispatchers.Default) {
            delay(2000L.milliseconds)
            if (!isDataReady) {
                isDataReady = true
            }
        }

        // 官方标准门控：底层由 Jetpack 自带的 OnPreDrawListener 挂起与放行首帧绘制
        splashScreen.setKeepOnScreenCondition {
            !isDataReady
        }

        return splashScreen
    }
}
