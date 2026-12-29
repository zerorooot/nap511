package github.zerorooot.nap511.baselineprofile

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.util.Log
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：覆盖三条关键用户旅程（冷启动 / 列表滚动 / 视频播放），
 * 使 ART 在应用安装/更新后提前 AOT 编译 Compose 合成路径、Coil、Retrofit 等关键类。
 *
 * 生成命令（真机优先：配置期检测到已连接物理设备时在其上生成，
 * 否则回退 GMD 模拟器，检测逻辑见 baselineprofile/build.gradle.kts）：
 * ```
 * ./gradlew :app:generateBaselineProfile
 * ```
 * 产出物自动打包进 :app 的 release 构建。
 *
 * 生成 SOP：
 * 1. 根目录配置 profile-cookie.properties（115 Cookie，已 gitignore）——
 *    未配置时各旅程采集未登录路径并打 BASELINE_PROFILE_DEGRADED 显式标记；
 * 2. 连接物理设备（或回退 GMD 模拟器，检测逻辑见 baselineprofile/build.gradle.kts）；
 * 3. ./gradlew :app:generateBaselineProfile；
 * 4. 核对 logcat：无 BASELINE_PROFILE_DEGRADED 标记与旅程警告即为完整采集；
 *    视频旅程要求账号目录含视频项，未命中时跳过播放覆盖（显式标记不静默）。
 *
 * ⚠️ 关键约束（benchmark 1.5.0 源码核实）：BaselineProfileRule **不会**自动启动被测应用，
 * profileBlock 必须自己通过 startActivityAndWait() 启动——否则 kill 时检测不到存活进程，
 * ART profile 无法落盘，报 "never flushed profiles in any process"。
 *
 * 🔑 登录旅程（官方黑盒 UI 方案）：MacrobenchmarkScope 本身继承 UiAutomatorTestScope，
 * profileBlock 内可直接使用 onElement/onElementOrNull DSL。滚动旅程先幂等检查登录态，
 * 未登录时经高级登录 Sheet 的 Cookie 输入完成登录（凭据来自根目录
 * profile-cookie.properties，已 gitignore；checkLogin 真实网络校验，Cookie 失效时
 * 生成会明确失败而非静默降级）。登录成功后 Cookie 落盘 DataStore，后续迭代天然已登录。
 * 未配置 cookie 时降级为未登录旅程（采集登录页路径）。
 *
 * 元素锚点依赖 app 侧声明的 testTagsAsResourceId=true（LoginScreen 根 Column、
 * AdvancedLoginSheetContent 根 Column、FileScreen 根 Box——ModalBottomSheet 为独立
 * 弹窗窗口、独立语义树，须单独声明），将 testTag 暴露为无障碍节点
 * resource-id（即 viewIdResourceName）。
 *
 * 🩺 失败诊断：GMD 报告不含 logcat，"Target package ... is not running" 类失败
 * （启动竞态 / 应用崩溃 / 模拟器低内存杀进程）无法直接归因。故：
 * 1. 启动带重试，吸收 am start 与迭代间进程清理的瞬时竞态；
 * 2. 旅程任何一步失败时，附加两路尽力而为的现场信息到异常 message（进测试报告）：
 *    - ApplicationExitInfo：应用/自身进程最近退出原因（CRASH/ANR/LOW_MEMORY…），
 *      可精确区分「真崩溃」与「无崩溃证据的瞬时竞态」；
 *    - Runtime.exec("logcat")：受 UID/SELinux 限制可能为空，纯 best-effort。
 *    ⚠️ 不用 UiAutomation.executeShellCommand 抓 logcat：android-37.1 SDK stub 中
 *    ParcelFileDescriptor 的 getInputStream/detachFd 签名异常（detached 返回 int），
 *    编译期不可用；ApplicationExitInfo 与 Runtime.exec 均为普通签名 API。
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    /**
     * 旅程一：冷启动。
     * 启动主 Activity 并等待首帧渲染完成（startActivityAndWait 内部经 gfxinfo 确认）。
     * includeInStartupProfile = true 使产出同时作为启动 profile 参与 dex 布局优化。
     *
     * 按官方指引，startup profile 只应包含纯冷启动路径、不掺登录/滚动等业务旅程，
     * 故本旅程不做登录注入；登录态与否取决于测试执行顺序
     * （滚动旅程的登录结果经 DataStore 在同一次生成运行内持久）。
     */
    @Test
    fun startupProfile() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        includeInStartupProfile = true,
        // stableIterations/maxIterations 用库默认值（3/15）：
        // 老设备上每轮迭代是「冷启动+旅程+trace」，调高稳定判定轮数会把总时长拖到 20 分钟级
    ) {
        try {
            startActivityWithRetry()
        } catch (t: Throwable) {
            throw enrichWithDiagnostics(t, "startupProfile")
        }
    }

    /**
     * 旅程二：「我的文件」列表滚动（项目最高频交互路径）。
     * 先经 [ensureLoggedIn] 幂等完成登录，再反复中段滑动，
     * 覆盖 Lazy 列表滚动、Coil 缩略图预取与解码路径。
     */
    @Test
    fun fileListScrollProfile() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
    ) {
        try {
            startActivityWithRetry()
            ensureLoggedIn()

            // 等待首屏列表的网络数据渲染稳定（全新安装模拟器需真实请求根目录）
            Thread.sleep(5_000L)

            // 反复中段滑动，覆盖 Lazy 列表滚动与缩略图解码路径
            // （MacrobenchmarkScope.context 为 internal，屏幕尺寸改从 targetContext 取）
            val metrics = InstrumentationRegistry.getInstrumentation()
                .targetContext.resources.displayMetrics
            repeat(6) {
                device.swipe(
                    metrics.widthPixels / 2,
                    metrics.heightPixels * 3 / 4,
                    metrics.widthPixels / 2,
                    metrics.heightPixels / 4,
                    50
                )
                Thread.sleep(500L)
            }
        } catch (t: Throwable) {
            throw enrichWithDiagnostics(t, "fileListScrollProfile")
        }
    }

    /**
     * 旅程三：视频播放（覆盖 GSY/Exo 播放路径与视频页组合渲染）。
     * 打开视频 → 播放 3 秒 → 返回。列表项无视频锚点可辨（文件类型混排），
     * 按不同高度依次点击列表项并经 dumpsys 判定前台是否为视频页；
     * 5 次未命中视频时打显式标记跳过播放覆盖。
     */
    @Test
    fun videoPlaybackProfile() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
    ) {
        try {
            startActivityWithRetry()
            ensureLoggedIn()
            Thread.sleep(5_000L)

            val metrics = InstrumentationRegistry.getInstrumentation()
                .targetContext.resources.displayMetrics
            var reachedVideo = false
            repeat(5) { attempt ->
                device.click(metrics.widthPixels / 2, metrics.heightPixels * (3 + attempt) / 6)
                Thread.sleep(2_500L)
                if (isVideoPlayerForeground()) {
                    reachedVideo = true
                    return@repeat
                }
                device.pressBack()
                Thread.sleep(1_000L)
            }

            if (reachedVideo) {
                Log.i(TAG, "[视频旅程] 已进入播放页，播放 3 秒后返回")
                Thread.sleep(3_000L)
                device.pressBack()
            } else {
                Log.w(
                    TAG,
                    "BASELINE_PROFILE_DEGRADED: [视频旅程] 5 次点击未命中视频项（目录可能无视频），跳过播放覆盖"
                )
            }
        } catch (t: Throwable) {
            throw enrichWithDiagnostics(t, "videoPlaybackProfile")
        }
    }

    /**
     * 前台判定：dumpsys activity activities 的 topResumedActivity/mResumedActivity 行
     * （纯 Runtime.exec 直读 + Kotlin 侧过滤，与 logcat 同 best-effort 模式；
     * 判定失败按未进入处理，旅程安全跳过播放覆盖）。
     */
    private fun MacrobenchmarkScope.isVideoPlayerForeground(): Boolean = runCatching {
        val process = Runtime.getRuntime().exec(arrayOf("dumpsys", "activity", "activities"))
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        text.lineSequence()
            .filter { it.contains("topResumedActivity") || it.contains("mResumedActivity") }
            .any { it.contains("VideoActivity") }
    }.getOrDefault(false)

    /**
     * 幂等登录态保障：
     * - 已登录（「我的文件」锚点可见）→ 直接返回；
     * - 未登录且未配置 cookie → 记警告，降级为登录页旅程；
     * - 未登录且已配置 cookie → 经高级登录 Sheet 填入 Cookie 提交，
     *   等待 checkLogin 网络往返并导航至「我的文件」。
     *
     * 每一步的页面状态均以 Log.i 记录（logcat 与失败诊断 dump 中可见），
     * 可直接回答「当前在哪个页面、cookie 是否起效」。
     */
    private fun MacrobenchmarkScope.ensureLoggedIn() {
        // 页面状态判定：「我的文件」锚点可见 = 登录态有效
        if (onElementOrNull(timeoutMs = 10_000) { viewIdResourceName == TAG_MYFILE } != null) {
            Log.i(TAG, "[页面状态] 当前在「我的文件」页——登录态有效（cookie 起效），跳过登录流程")
            return
        }
        Log.i(TAG, "[页面状态] 10s 内未见「我的文件」锚点——当前在登录页")

        if (BuildConfig.PROFILE_COOKIE.isBlank()) {
            Log.w(
                TAG,
                "BASELINE_PROFILE_DEGRADED: profile-cookie.properties 未配置 cookie，" +
                    "旅程停留在登录页（采集未登录路径；滚动/视频旅程同降级的登录页采集）"
            )
            return
        }
        // 只记长度不记内容（cookie 为敏感凭据；注意 UiObject2.setText 自身
        // 会把全文打进 logcat，导出日志文件时留意保管）
        Log.i(TAG, "[登录] 走 Cookie 登录流程，cookie 长度=${BuildConfig.PROFILE_COOKIE.length}")

        onElement(timeoutMs = 10_000) { viewIdResourceName == TAG_LOGIN_ENTRY }.click()
        Log.i(TAG, "[登录] 已点击「高级登录」入口")
        onElement { viewIdResourceName == TAG_LOGIN_TAB_COOKIE }.click()
        Log.i(TAG, "[登录] 已切换到「手动 Cookie」Tab")
        onElement { viewIdResourceName == TAG_COOKIE_INPUT }.setText(BuildConfig.PROFILE_COOKIE)
        // 提交按钮仅在输入非空后可点；isEnabled 谓词使查找轮询等待其就绪
        onElement { viewIdResourceName == TAG_COOKIE_SUBMIT && isEnabled }.click()
        Log.i(TAG, "[登录] 已提交，等待 checkLogin 网络校验并跳转「我的文件」…")

        // 等待 checkLogin 网络往返 + 导航至「我的文件」；超时（cookie 失效/被拒）
        // 抛出明确原因的异常，让生成失败以暴露问题，
        // 避免提交「看似成功实为未登录」的 profile
        if (onElementOrNull(timeoutMs = 60_000) { viewIdResourceName == TAG_MYFILE } == null) {
            Log.e(
                TAG,
                "[页面状态] 提交后 60s 仍停留在登录页——cookie 被 115 拒绝（失效/格式错误/风控）"
            )
            error(
                "登录后 60s 未到达「我的文件」页：cookie 可能被拒" +
                    "（失效/带非法字符/触发风控），请检查 profile-cookie.properties"
            )
        }
        Log.i(TAG, "[页面状态] 登录成功——已到达「我的文件」页（cookie 起效）")
    }

    /**
     * 启动重试：GMD 模拟器上 am start 与上一迭代进程清理存在竞态，
     * 偶发 "Target package ... is not running" 属瞬时失败（同一 APK 的 startup
     * 旅程可正常启动十余次即为佐证），重试可吸收；若应用真崩在启动路径，
     * 重试耗尽后照常抛出并由 [enrichWithDiagnostics] 附加现场信息。
     */
    private fun MacrobenchmarkScope.startActivityWithRetry(attempts: Int = 3) {
        repeat(attempts) { i ->
            val result = runCatching { startActivityAndWait() }
            if (result.isSuccess) return
            val e = result.exceptionOrNull()!!
            Log.w(TAG, "startActivityAndWait 第 ${i + 1}/$attempts 次失败：${e.message}")
            if (i == attempts - 1) throw e
            Thread.sleep(3_000)
        }
    }

    /** 将原始异常包装为附带诊断信息（进程退出原因 + 尽力而为的 logcat）的异常 */
    private fun MacrobenchmarkScope.enrichWithDiagnostics(t: Throwable, journey: String): Throwable {
        val exitInfos = fetchExitInfos()
        val logcat = fetchLogcatBestEffort()
        Log.e(TAG, "[$journey] 旅程失败，诊断信息已附加到异常 message")
        return IllegalStateException(
            "[$journey] 旅程失败：${t.message}\n\n" +
                "===== 进程退出信息（ApplicationExitInfo）=====\n$exitInfos\n\n" +
                "===== logcat（best-effort，最多 $LOGCAT_MAX_LINES 行）=====\n$logcat",
            t
        )
    }

    /**
     * 查询最近进程退出原因（区分崩溃 / ANR / 低内存杀 / 无崩溃证据的瞬时竞态）。
     * null 包名 = 调用进程自身；被测应用包名单独再查一次（跨包查询可能因权限
     * 抛 SecurityException，runCatching 优雅降级）。
     */
    private fun MacrobenchmarkScope.fetchExitInfos(): String = runCatching {
        val am = instrumentation.targetContext.getSystemService(ActivityManager::class.java)
        val own = am.getHistoricalProcessExitReasons(null, 0, 5)
        val app = runCatching {
            am.getHistoricalProcessExitReasons(PACKAGE_NAME, 0, 5)
        }.getOrDefault(emptyList())

        buildString {
            val ownText = if (own.isEmpty()) "(无记录)" else own.joinToString("; ") { formatExit(it) }
            val appText = if (app.isEmpty()) "(无记录或无权限查询)" else app.joinToString("; ") { formatExit(it) }
            appendLine("[调用进程] $ownText")
            append("[被测应用] $appText")
        }
    }.getOrDefault("(ApplicationExitInfo 查询失败)")

    private fun formatExit(e: ApplicationExitInfo): String =
        "reason=${exitReasonName(e.reason)}, desc=${e.description ?: "-"}"

    private fun exitReasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_UNKNOWN -> "UNKNOWN"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
        else -> "CODE_$reason"
    }

    /**
     * Runtime.exec 直读 logcat（纯 JDK Process API，规避 SDK 37.1 stub 中
     * ParcelFileDescriptor 的异常签名）。受调用进程 UID 的日志可见性限制，
     * 可能只含本进程日志或为空——纯 best-effort，失败不影响主流程。
     */
    private fun MacrobenchmarkScope.fetchLogcatBestEffort(): String = runCatching {
        val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime"))
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        // 取尾部而非头部：失败现场的日志在缓冲区末尾，头部多为启动噪音
        // （Sequence 无 takeLast，先物化为 List）
        text.lineSequence()
            .filter { line -> LOGCAT_MARKERS.any { line.contains(it) } }
            .toList()
            .takeLast(LOGCAT_MAX_LINES)
            .joinToString("\n")
            .ifEmpty { "(无匹配行——可能受 UID/SELinux 日志可见性限制)" }
    }.getOrDefault("(logcat 读取失败)")

    companion object {
        private const val TAG = "BaselineProfile"
        private const val PACKAGE_NAME = "github.zerorooot.nap511"

        // 与 app 侧 testTag 一一对应（LoginScreen / FileScreen，
        // 经 testTagsAsResourceId 暴露为无障碍 resource-id）
        private const val TAG_MYFILE = "screen_myfile"
        private const val TAG_LOGIN_ENTRY = "login_advanced_entry"
        private const val TAG_LOGIN_TAB_COOKIE = "login_tab_cookie"
        private const val TAG_COOKIE_INPUT = "login_cookie_input"
        private const val TAG_COOKIE_SUBMIT = "login_cookie_submit"

        private const val LOGCAT_MAX_LINES = 200

        // 崩溃/ANR/低内存/native 信号/应用进程相关日志行标记
        private val LOGCAT_MARKERS = listOf(
            "FATAL", "Fatal signal", "AndroidRuntime", "am_crash", "am_anr",
            "ANR in", "has died", "Killing", "lowmemory", "lmk", "libc",
            "DEBUG", "tombstone", "Abort message", "SIGSEGV", "SIGABRT", "SIGBUS",
            "github.zerorooot.nap511", "BaselineProfile"
        )
    }
}
