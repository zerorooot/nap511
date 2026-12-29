package github.zerorooot.nap511.platform

import android.content.ContentValues
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Parcelable
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.elvishew.xlog.XLog
import dagger.hilt.android.qualifiers.ApplicationContext
import github.zerorooot.nap511.data.model.CODE_NEED_CAPTCHA
import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.network.client.UserSessionManager
import github.zerorooot.nap511.data.repository.SettingsRepository
import github.zerorooot.nap511.data.repository.SubtitleRepository
import github.zerorooot.nap511.util.ConfigKeyUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放器选择器条目（scanPlayers 返回值）。
 * installed=false = 我们已适配但用户未安装：展示系名+包名、🚫 置灰、不可点。
 * icon 为 null 时选择器兜底显示应用名首字母（未安装条目显示 🚫）。
 */
data class InstalledPlayer(
    val packageName: String,
    val appName: String,
    val icon: Drawable?,
    val installed: Boolean = true
)

/**
 * 选择器条目能力差异附注（PlayerPickerSheet 第二行渲染）。
 * 知识源在 [ExternalPlayerLauncher.pickerNoteFor] 同处，UI 仅渲染、不持包名判定。
 * warning=true 表示可能导致播放失败的能力缺口（醒目色渲染，且选择器该行禁用不可点
 * ——红色警示 = 播不了）。
 */
data class PickerNote(val text: String, val warning: Boolean)

/**
 * 外部播放取链结果：失败原因成为契约的一部分（code 供 911 判定，message 供 Toast 透出）。
 * 放本文件顶层：分派层是契约的定义方与主要演化地；消费者（FileOpener/ViewModel 等）
 * 经 import 引用，不构成分布式定义。
 */
sealed interface ExternalUrlResult {
    data class Success(val url: String) : ExternalUrlResult
    data class Failure(val code: Int, val message: String) : ExternalUrlResult
}

/** 扫描缓存 TTL：60s 兜底（包增删广播即时失效，TTL 仅防漏广播） */
private const val SCAN_CACHE_TTL_MS = 60_000L

/**
 * 第三方播放器调起器：扫描、分派、调起、字幕导出收拢一处（高内聚单点）。
 *
 * - 入口层（VideoActivity / FileScreen）与设置页均只调用本类的公开能力，分派逻辑仅实现一次；
 * - 对第三方播放器的私有约定（headers extra 与字幕 key）收拢在 [conventionFor] 单一知识源；
 * - Launcher 不持播放器实例知识：入口层播放器状态重设经 [dispatchAndLaunch] 的 preLaunch 钩子传入。
 *
 * 已知技术债（如实记录）：直读 [UserSessionManager.cookie] 是本类单测的唯一障碍 * 将来若需测试，加默认参数 lambda 即可，不阻塞当前实现。
 */
@Singleton
class ExternalPlayerLauncher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val toastProvider: ToastProvider,
    private val settingsRepository: SettingsRepository,
    private val subtitleRepository: SubtitleRepository,
) {

    /** 通道 A 异步导出专用：进程级 scope，无 shutdown（@Singleton 生命周期即进程生命周期） */
    private val exportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // 包广播观察器进程级单次注册（companion 缓存共享，见 registerPackageObserverOnce）
        registerPackageObserverOnce(context)
    }

    private fun registerPackageObserverOnce(context: Context) {
        if (packageObserverRegistered) return
        // 包增删即时失效扫描缓存（TTL 仅兜底）：安装播放器后选择器立即可见
        ContextCompat.registerReceiver(
            context,
            packageObserver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        packageObserverRegistered = true
    }

    /**
     * 扫描可调起播放器（公开能力：dispatchAndLaunch 内部分派与设置页选择器共用）。
     * queryIntentActivities 是 Binder IPC，固定在 IO 线程调用；过滤自身包名并按 packageName 去重。
     * **查询 Intent 必须与真实调起 Intent 同构（setDataAndType，带假想 https URI）**：按官方
     * data test 规则，只带 type 的 Intent 仅命中「声明 mimeType 且不含任何 URI 格式」的 filter；
     * rex（xyz.mpv.rex）等 filter 混合声明 scheme+mimeType 的播放器会被 type-only 查询漏掉
     * （实测坐实：type-only 查询不见 rex，带 https data 即命中，且纯 mimeType filter 的播放器
     * 如 Mpv∞ 对 URI+type Intent 依然命中——带 data 查询是超集，不丢现有播放器）。
     * **仅返回已适配应用**（注册表 ADAPTED_PLAYERS，判定见 [isAdapted]）：未适配播放器只有
     * 通用键、绝大多数不读取，列出只会造成「能选中却播不了」的误导，故不普遍列出。
     *
     * 返回两部分：① 已安装的已适配应用（可点）；② 已适配但用户未安装的代表条目（installed=false     * 展示「系名 (包名)」、🚫 置灰不可点），让用户一眼看清「我们只支持这些、哪些还没装」。
     * 已安装条目在前，未安装代表按注册表顺序追加；某系已装任一包
     * 则不再追加该系未安装代表（避免「装了 MX 又显示未装 MX」的矛盾）。
     */
    suspend fun scanPlayers(mimeType: String): List<InstalledPlayer> {
        val now = SystemClock.uptimeMillis()
        val cached = synchronized(scanCache) {
            scanCache[mimeType]
                ?.takeIf { now - it.first < SCAN_CACHE_TTL_MS }
                ?.second
        }
        if (cached != null) return cached
        val fresh = scanPlayersUncached(mimeType)
        synchronized(scanCache) { scanCache[mimeType] = SystemClock.uptimeMillis() to fresh }
        return fresh
    }

    /** 无缓存扫描本体：Binder 查询 + 逐结果 loadLabel/loadIcon，仅缓存未命中时执行 */
    private suspend fun scanPlayersUncached(mimeType: String): List<InstalledPlayer> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            // 查询构造与 canHandle 共用同一点（buildQueryIntent）：两者必须严格同构，
            // 否则 Android 11+ 包可见性与运行时 data test 会给出不同的可见集合
            val queryIntent = buildQueryIntent(mimeType)
            val installed = pm.queryIntentActivities(queryIntent, 0)
                .asSequence()
                .filter { it.activityInfo.packageName != context.packageName }
                // 仅保留已适配应用（与 conventionFor 同源）：未适配的不进选择器/默认分派
                .filter { isAdapted(it.activityInfo.packageName) }
                .distinctBy { it.activityInfo.packageName }
                .map { info ->
                    InstalledPlayer(
                        packageName = info.activityInfo.packageName,
                        appName = info.loadLabel(pm).toString(),
                        icon = runCatching { info.loadIcon(pm) }.getOrNull()
                    )
                }
                .toList()
            // 未安装代表：某系已装则跳过（用 conventionFor 判断已装包是否属于该系）
            val installedPackages = installed.map { it.packageName }.toSet()
            val missing = ADAPTED_PLAYERS
                .filterNot { convention -> installedPackages.any { packageName -> convention.matches(packageName) } }
                .map { convention ->
                    InstalledPlayer(
                        packageName = convention.representativePackage,
                        appName = "${convention.displayName} (${convention.representativePackage})",
                        icon = null,
                        installed = false
                    )
                }
            installed + missing
        }

    // ================================================================
    //  默认播放器接管：查询构造 / 路由决策 / 能力探测（接管路径与菜单路径共用同一判定源）
    // ================================================================

    /**
     * 构造播放器**查询** Intent。
     *
     * [scanPlayers] 与 [canHandle] 唯一的查询构造点：两者必须严格同构（假想 https URI +
     * mimeType + CATEGORY_DEFAULT），否则 Android 11+ `<queries>` 包可见性与运行时 data test
     * 会给出不同的可见集合——详见 [scanPlayers] 的 KDoc。查询形态变更只改这一处。
     *
     * 注意与 dispatchAndLaunch 里的**调起** Intent 区分：后者带真实直链 URI、setPackage、
     * flags、headers 与 extras，职责完全不同，不可合并。
     */
    private fun buildQueryIntent(mimeType: String): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(SCAN_SAMPLE_URI.toUri(), mimeType)
            addCategory(Intent.CATEGORY_DEFAULT)
        }

    /**
     * 默认播放器路由决策（接管路径与菜单路径共用的单一判定源）。
     *
     * 四重校验，任一不满足返回 null：包名非空 → 非自身 → 已适配（[ADAPTED_PLAYERS] 命中）
     * → 能处理该 mimeType。**不做 loadLabel/loadIcon 等重活**，只有一次轻量 queryIntentActivities。
     *
     * 与 [dispatchAndLaunch] 的「回落选择器」语义严格区分：返回 null 表示「用户没有接管意图」，
     * 调用方**不得**弹选择器——「未设默认播放器」不是「让用户选」。
     */
    private suspend fun resolveDefaultPlayer(mimeType: String): String? {
        val pkg = settingsRepository.settingUiStateFlow.value.defaultPlayerPackage
        XLog.d("ExternalPlayerLauncher: resolveDefaultPlayer raw pkg='$pkg', mimeType=$mimeType")
        // ① 未设置 / ② 误设为自身包名（与 scanPlayers 的自身过滤对齐）
        if (pkg.isBlank() || pkg == context.packageName) return null
        // ③ 未适配：注册表未命中（新增播放器只需加注册表项，此处自动跟随）
        if (conventionFor(pkg) == null) {
            XLog.d("ExternalPlayerLauncher: default pkg '$pkg' not adapted, skip takeover")
            return null
        }
        // ④ 未安装 / 不能处理该媒体类型
        val usable = canHandle(pkg, mimeType)
        XLog.i("ExternalPlayerLauncher: resolveDefaultPlayer -> ${if (usable) pkg else "null (cannot handle $mimeType)"}")
        return if (usable) pkg else null
    }

    /** 单包单类型能力探测：与 [scanPlayers] 共用 [buildQueryIntent]，无 UI 相关开销 */
    private suspend fun canHandle(pkg: String, mimeType: String): Boolean =
        withContext(Dispatchers.IO) {
            context.packageManager
                .queryIntentActivities(buildQueryIntent(mimeType), 0)
                .any { it.activityInfo.packageName == pkg }
        }

    /**
     * 默认播放器接管入口：供 FileOpener 的「从文件列表打开文件」链路调用。
     *
     * @return **true = 接管已成立**——默认播放器已确定并已进入调起流程，调用方必须立即返回，
     *         **不得**回落内置播放器（回落会二次取链；且 videoLinkMode=false 时内置路径拿到的是
     *         m3u8 占位串，用户会连吃两次失败）。
     *         **false = 无可用默认播放器**——未设/是自身/未适配/未安装，
     *         零扫描、零取链、零 Sheet、零 Toast、零副作用，调用方按原逻辑继续。
     *
     * 取链失败 / 调起失败的口径与菜单路径完全一致：由 [dispatchAndLaunch] 内部 Toast 收拢，不回落。
     *
     * **本方法不返回「暂时不行」这一态。**「内置音频正在准备中，本次暂不改道」属播放器实例
     * 状态知识，按本类「不持播放器实例知识」的约定，由调用方 FileOpener 在调用本方法
     * **之前**自行判定（见 FileOpener.takeOverWithDefaultPlayer 的守卫）。切勿把该守卫挪进本类。
     */
    suspend fun launchWithDefaultPlayer(
        urlProvider: suspend () -> ExternalUrlResult,
        mimeType: String,
        mediaName: String = "",
        subtitle: SubtitleItem? = null,
        onBeforeStart: (() -> Unit)? = null,
        onNeedCaptcha: (suspend () -> Boolean)? = null
    ): Boolean {
        val pkg = resolveDefaultPlayer(mimeType) ?: return false
        XLog.i("ExternalPlayerLauncher: launchWithDefaultPlayer take over => pkg=$pkg, media=$mediaName")
        dispatchAndLaunch(
            urlProvider = urlProvider,
            mimeType = mimeType,
            mediaName = mediaName,
            subtitle = subtitle,
            // 显式传 setPackage：① elvis 短路，dispatchAndLaunch 不再二次解析默认值；
            // ② targetPackage 必非 null → onShowSheet 分支理论不可达
            setPackage = pkg,
            onBeforeStart = onBeforeStart,
            onNeedCaptcha = onNeedCaptcha,
            // 留作「elvis 短路被将来改动破坏」时的运行期探针，而非静默吞掉
            onShowSheet = { XLog.w("ExternalPlayerLauncher: launchWithDefaultPlayer hit onShowSheet unexpectedly, pkg=$pkg") }
        )
        return true
    }

    /**
     * 单点分派：preLaunch 钩子 → 扫描 → 默认值/重入判定 → 延迟取链 → 字幕共用前置 → startActivity。
     *
     * @param urlProvider 播放地址延迟供给：本方法仅在目标播放器确定后（默认值命中或 Sheet 重入）
     *                    才调用——选择器先弹时零网络请求、取消（scrim/返回）= 什么都不发生；
     *                    取链紧贴调起，115 签名直链不陈旧；
     *                    返回 Failure → Toast + 中止（失败提示收拢在本方法）；
     *                    911 风控由 [onNeedCaptcha] 钩子承接
     * @param mimeType 媒体 MIME 类型（扫描与分派共用；视频传 video 通配类型，音乐传音频通配类型）
     * @param mediaName 媒体文件名（通道 A 字幕落盘命名用，仅 subtitle != null 时消费）
     * @param subtitle 开关打开时需导出的字幕项（两入口各自匹配后传入）；null 静默跳过
     * @param setPackage 选择器选中的包名：非 null 时直接 launch 该包、**绕过默认值判定**
     *                   （Sheet 重入路径，防 defaultPlayerPackage 未安装时再次弹 Sheet 死循环）；
     *                   null 时走默认播放器分派
     * @param preLaunch 入口层播放器实例状态重设钩子；有 GSY 实例在播的入口必须传入。
     *                  Launcher 不持播放器实例知识；钩子幂等，重入再调无害
     * @param onBeforeStart 调起前一刻钩子：目标播放器已确定、取链成功、字幕前置下载
     *                      完成之后、Intent 组装/startActivity 之前回调。音频入口经它
     *                      让位内置播放器（暂停 + 停通知）——放在此刻保证「取消
     *                      选择器/取链失败」路径零副作用（用户取消 = 音乐继续播）。
     *                      与 preLaunch 的分工：preLaunch 在分派最前执行（视频重设 GSY
     *                      标志位，需尽早生效）；onBeforeStart 在调起前执行（有状态变更
     *                      的让位动作）。Launcher 不持播放器实例知识，钩子幂等语义由
     *                      入口自保。视频路径不传（默认 null），零影响
     * @param onShowSheet 主线程回调（内部已切 Main），调用方无需切线程
     * @param onNeedCaptcha 911 验证码钩子：suspend 直到验证有结论，true=验证通过（本方法
     *                      重新调用 urlProvider 完成重取链）；null=宿主无弹窗能力（如终端
     *                      路径），911 回落通用 Toast。编排语义与 FileOpener.openVideo 内置
     *                      路径的 911 分支互为镜像，改一处须同步另一处
     */
    suspend fun dispatchAndLaunch(
        urlProvider: suspend () -> ExternalUrlResult,
        mimeType: String,
        mediaName: String = "",
        subtitle: SubtitleItem? = null,
        setPackage: String? = null,
        preLaunch: (() -> Unit)? = null,
        onBeforeStart: (() -> Unit)? = null,
        onNeedCaptcha: (suspend () -> Boolean)? = null,
        onShowSheet: (List<InstalledPlayer>) -> Unit
    ) {
        preLaunch?.invoke()
        val settings = settingsRepository.settingUiStateFlow.value
        // setPackage 非 null 直走该包（绕过默认值判定），玩家列表仅余日志用途：跳过重扫描
        val players = if (setPackage == null) scanPlayers(mimeType) else emptyList()
        XLog.i(
            "ExternalPlayerLauncher: dispatch start, mimeType=$mimeType, " +
                    "setPackage=$setPackage, mediaName=$mediaName, subtitle=${subtitle?.name}"
        )
        XLog.i(
            "ExternalPlayerLauncher: scan found ${players.size} players: " +
                    players.joinToString { it.packageName }
        )
        // setPackage（选择器重入 / 默认播放器接管路径）经 elvis 短路绕过默认值判定，
        // 不触发二次查询；默认值为空/自身/未适配/未安装时回落选择器。
        // 判定源与接管路径共用 resolveDefaultPlayer，不再有两处表达
        val targetPackage = setPackage ?: resolveDefaultPlayer(mimeType)
        if (targetPackage == null) {
            // 扫描为空时回调空列表，由选择器内部渲染空态（权威口径，不 Toast 报错）
            XLog.w(
                "ExternalPlayerLauncher: no target player (default=${settings.defaultPlayerPackage}), " +
                        "show sheet with ${players.size} candidates"
            )
            withContext(Dispatchers.Main) { onShowSheet(players) }
            return
        }
        XLog.i(
            "ExternalPlayerLauncher: target=$targetPackage, " +
                    "automaticSubtitle=${settings.automaticSubtitle}, exportToSd=${settings.exportSubtitleToSd}"
        )

        // 延迟取链：目标播放器确定后才取链——选择器先弹时零网络
        // 请求、取消 = 什么都不发生；取链紧贴调起，签名直链不陈旧。失败 Toast 收拢在此
        // （两入口不再各自 Toast）；provider 契约「失败返 Failure 不抛」，CancellationException
        // 由 provider 内部原样上抛、协程层收尾，不误报业务失败
        var result = urlProvider()
        if (result is ExternalUrlResult.Failure && result.code == CODE_NEED_CAPTCHA
            && onNeedCaptcha != null
        ) {
            // 911 风控：交 UI 层弹窗验证；取消 → 静默中止（与取消选择器同口径）。
            // 编排语义与 FileOpener.openVideo 内置路径 911 分支互为镜像，改一处须同步另一处
            if (!onNeedCaptcha()) {
                toastProvider.showToast("验证取消")
                XLog.w("ExternalPlayerLauncher: captcha cancelled, abort launch, pkg=$targetPackage")
                return
            }
            toastProvider.showToast("验证成功")
            // 重取链只一次：二次仍失败即中止，防「弹窗→验证→又弹窗」死循环
            result = urlProvider()
        }
        val success = result as? ExternalUrlResult.Success
        if (success == null || success.url.isBlank()) {
            XLog.w("ExternalPlayerLauncher: url fetch failed, pkg=$targetPackage, result=$result")
            // message 非空追加原因（视频侧）；音频侧 Failure(0, "") message 恒空，
            // 追加逻辑零触发，文案与现状逐字一致
            toastProvider.showToast(
                (if (mimeType.startsWith("audio")) "获取音频播放信息失败" else "获取视频播放信息失败")
                    .let { base ->
                        val msg = (result as? ExternalUrlResult.Failure)?.message.orEmpty()
                        if (msg.isNotBlank()) "$base：$msg" else base
                    }
            )
            return
        }
        val url = success.url
        XLog.i("ExternalPlayerLauncher: url resolved, pkg=$targetPackage, url=$url")

        // 共用前置（有字幕即执行一次，两通道消费同一返回值）：
        // 是否传字幕由入口层决定——手动选择的字幕恒传（不受「字幕自动加载」开关约束）；
        // 文件名匹配的字幕由入口层按开关把关（关时入口传 null）。
        // 下载/转码失败时仓库层已 catch 兜底返回 null（CancellationException 照抛）；
        // **失败仅跳过字幕，绝不中止调起**——不可写 ?: return，那会拦下 startActivity。
        val srtFile = if (subtitle != null) {
            subtitleRepository.downloadAndPrepareSubtitle(context.cacheDir, subtitle)
        } else null
        XLog.i("ExternalPlayerLauncher: srtFile=${srtFile?.absolutePath ?: "null (skip subtitle)"}")

        // 调起前钩子：目标已确定、取链成功、字幕前置完成（音频入口在此让位内置播放器）
        onBeforeStart?.invoke()

        val convention = conventionFor(targetPackage)
        try {
            // 组装含 URI 授权副作用且 getUriForFile 可能抛（file_paths.xml 配置错误等）：
            // 必须留在 try 内走「调起失败」Toast 收口，不得挪出致崩溃
            val intent = buildLaunchIntent(targetPackage, url, mimeType, mediaName, convention, srtFile)
            XLog.i(
                "ExternalPlayerLauncher: launching => data=${intent.data}, type=${intent.type}, " +
                        "pkg=${intent.`package`}, flags=0x${intent.flags.toString(16)}, " +
                        "extras=${intent.extras?.keySet()}"
            )
            context.startActivity(intent)
            XLog.i("ExternalPlayerLauncher: startActivity OK, pkg=$targetPackage")
        } catch (e: CancellationException) {
            // 协程取消不是业务失败：原样上抛
            throw e
        } catch (e: Exception) {
            // 调起失败（含 ActivityNotFoundException/SecurityException）：仅 Toast 不二次弹 Sheet，避免循环
            XLog.w("ExternalPlayerLauncher: launch failed, pkg=$targetPackage, err=${e.message}")
            toastProvider.showToast("调起失败")
            return
        }

        // 字幕导出（默认关，「字幕下载保存」开关 opt-in）：调起成功后异步写入公共 Download/Subtitles；
        // 成功/失败均 Toast 告知用户，导出失败不影响调起。
        if (srtFile != null && settings.exportSubtitleToSd) {
            exportScope.launch {
                val exported = exportSubtitle(srtFile, mediaName)
                if (exported) {
                    XLog.i("ExternalPlayerLauncher: subtitle exported to $subtitleDownloadDir, media=$mediaName")
                    toastProvider.showToast("字幕已保存到 $subtitleDownloadDir ")
                } else {
                    XLog.w("ExternalPlayerLauncher: subtitle export failed, media=$mediaName")
                    toastProvider.showToast("字幕保存失败")
                }
            }
        }
    }

    /**
     * 调起 Intent 组装（[dispatchAndLaunch] 流水线的知识块：data/type、headers、title、通道 B 字幕）。
     *
     * **名为 build，实含副作用**：[FileProvider.getUriForFile] + 显式 [Context.grantUriPermission]
     * ——两者必须原子配对（分开传就会出现「有 URI 没授权」的缺口，重演 Mpv∞ 字幕打不开），
     * 不得再拆。且 [FileProvider.getUriForFile] 可抛 IllegalArgumentException（file_paths.xml
     * 未覆盖文件位置）：**调用方必须把本方法保持在 catch Exception 的 try 块内**，走
     * 「调起失败」Toast 口径，不得泄漏成崩溃。
     *
     * 坑位备忘（全部实测坐实，改动前必读）：
     * - setDataAndType 必须一次设置：setType() 清空 data、setData() 清空 type，
     *   分步设置会使目标播放器收到无 URI 的 VIEW Intent 直接闪退；
     * - title extra：不传时 MX 等以 URL 末段作标题（115 直链尾段为 pickCode 串，显示异常）；
     * - 通道 B 仅在 convention.subtitleKey 注册时执行（MX 2.5.1 不认 content://，key=null 整块跳过）；
     * - mpv 官方规范 subs 为 ParcelableArray of Uri，其余为单 Uri；subs.enable 须随同发送，
     *   否则字幕只挂轨不激活（Mpv∞ 缺此 key 不显示）；
     * - provider 为 exported=false、全靠 URI 授权开门，而 FLAG_GRANT_READ_URI_PERMISSION
     *   只覆盖 data URI 与顶层 Uri extra——ParcelableArray 内嵌套的 Uri 必须显式 grant 授读。
     */
    private fun buildLaunchIntent(
        targetPackage: String,
        url: String,
        mimeType: String,
        mediaName: String,
        convention: PlayerConvention?,
        srtFile: File?
    ): Intent = Intent(Intent.ACTION_VIEW).apply {
        // 必须用 setDataAndType 一次设置：Intent.setType() 会清空已设置的 data URI
        // （对称地 setData() 会清空 type），先构造带 URI 再 setType 会使 data 丢失，
        // 目标播放器收到无 URI 的 VIEW Intent 直接闪退
        setDataAndType(url.toUri(), mimeType)
        setPackage(targetPackage)
        addCategory(Intent.CATEGORY_DEFAULT)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        attachAuthHeaders(convention)
        // 播放器标题：不传时 MX 等播放器以 URL 末段作标题（115 直链尾段为 pickCode 串，
        // 显示异常）；MX 官方 API 与社区均认 "title" extra
        if (mediaName.isNotEmpty()) {
            putExtra("title", mediaName)
        }
        // 通道 B：仅播放器注册了字幕 key 时执行（MX 2.5.1 不认 content://，key=null 整块跳过）
        val subtitleKey = convention?.subtitleKey
        if (srtFile != null && subtitleKey != null) {
            // 直接对 cacheDir 文件取 content:// URI 入 Intent（同步，调起前）。
            // file_paths.xml 的 <cache-path> 已覆盖 cacheDir，零配置改动；
            // 严禁传通道 A copyTo 外部目录的产物，会抛 IllegalArgumentException。
            val contentUri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", srtFile
            )
            // 显式授读权限给目标包：provider 为 exported=false、
            // 全靠 URI 授权开门，而 Intent 的 FLAG_GRANT_READ_URI_PERMISSION 只覆盖 data URI
            // 与顶层 Uri extra，不给 ParcelableArray 内嵌套的 Uri 授权——不显式 grant 则播放器
            // acquireProvider 失败（Mpv∞ 日志「Failed to find provider info」→ 字幕打不开）
            context.grantUriPermission(targetPackage, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // mpv 官方规范 subs 为 ParcelableArray of Uri，其余为单 Uri
            if (convention.subtitleAsArray) {
                putExtra(subtitleKey, arrayOf<Parcelable>(contentUri))
            } else {
                putExtra(subtitleKey, contentUri)
            }
            // 字幕激活 key：随字幕 key 同发，播放器默认选中显示（mpv 系 subs.enable；
            // Mpv∞ 缺此 key 时字幕只挂轨不激活、不显示）
            convention.subtitleEnableKey?.let { putExtra(it, arrayOf<Parcelable>(contentUri)) }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            XLog.i(
                "ExternalPlayerLauncher: channel B subtitle key=$subtitleKey, " +
                        "uri=$contentUri"
            )
        }
    }

    /** 字幕导出目标：公共下载目录下的 Subtitles 子目录，用户可在文件管理器直接找到 */
    private val subtitleDownloadDir = "${Environment.DIRECTORY_DOWNLOADS}/Subtitles"

    /**
     * 字幕落盘：下载/转码在共用前置已完成，此处仅写入公共 Download/Subtitles。
     * API 29+ 用 MediaStore.Downloads（免权限）；API 26-28 用 File API 直写。
     *
     * @return 是否成功
     *
     * 私有实现细节，非公开能力：导出仅由 launch 流程调用。
     */
    private fun exportSubtitle(srtFile: File, mediaName: String): Boolean {
        // 共用前置返回的是转码后 SRT，扩展名一律 .srt——不用 item.ext，ASS 源会误标 .ass
        val fileName = "$mediaName.srt"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                    put(MediaStore.Downloads.RELATIVE_PATH, subtitleDownloadDir)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                try {
                    context.contentResolver.openOutputStream(uri).use { out ->
                        if (out == null) return false
                        srtFile.inputStream().use { it.copyTo(out) }
                    }
                } finally {
                    // 写完必须清除 IS_PENDING，否则文件在文件管理器中不可见
                    val pending = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    context.contentResolver.update(uri, pending, null, null)
                }
            } else {
                val target = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Subtitles/$fileName")
                target.parentFile?.mkdirs()
                srtFile.copyTo(target, overwrite = true)
            }
            true
        } catch (e: Exception) {
            XLog.w("ExternalPlayerLauncher: export subtitle failed: ${e.message}")
            false
        }
    }

    // ================================================================
    //  PlayerConventions：播放器特例单一知识源（注册表式）
    //  每个播放器系的全部适配知识（包名匹配 + headers 附加 + 字幕 key + 选择器附注）
    //  收进 ADAPTED_PLAYERS 注册表的一条定义：**新增播放器 = 加一条注册表项**，
    //  conventionFor / isAdapted / pickerNoteFor / attachAuthHeaders 全部自动跟随，
    //  其余位置零改动。
    // ================================================================

    /** 单个播放器系的适配约定（注册表一条） */
    private data class PlayerConvention(
        /** 包名匹配：命中即适用本约定（按注册表顺序取首个命中） */
        val matches: (String) -> Boolean,
        /** 系名（未安装时展示，如「MX Player」） */
        val displayName: String,
        /** 代表包名（未安装时展示「系名 (包名)」；mpv 系取 Mpv∞ 作代表） */
        val representativePackage: String,
        /** 向 Intent 附加 Cookie/UA（各播放器协议不同，以 lambda 封装） */
        val attachHeaders: (Intent, String, String) -> Unit,
        /** 字幕 extra key（通道 B）；null = 该播放器不经 Intent 传字幕（如 MX 2.5.1 不认 content://） */
        val subtitleKey: String? = null,
        /** 字幕 URI 是否按 ParcelableArray 传递（mpv 官方规范 subs 为数组；其余为单 Uri） */
        val subtitleAsArray: Boolean = false,
        /** 字幕激活 extra key（随通道 B 同发，播放器默认选中显示，如 MX/mpv 系 subs.enable）；null=不发 */
        val subtitleEnableKey: String? = null,
        /** 选择器条目能力差异附注（包名的函数，兼容 mpv 官方/衍生版差异）；缺省无附注 */
        val note: (String) -> PickerNote? = { null }
    )

    companion object {
        /**
         * 扫描结果缓存：mimeType -> (缓存时刻, 玩家列表)——外跳首响免重扫描。
         * companion 级共享：本类经 @ApplicationContext 注入但实例随 Activity/ViewModel
         * 作用域反复构造，实例级缓存命中率近零且每实例注册观察器会泄漏接收器并钉住实例图。
         */
        private val scanCache = mutableMapOf<String, Pair<Long, List<InstalledPlayer>>>()

        /** 包增删即时失效扫描缓存（TTL 仅兜底）：安装播放器后选择器立即可见。
         *  仅引用 companion 缓存，不捕获任何实例——进程级单次注册无泄漏。 */
        private val packageObserver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                synchronized(scanCache) { scanCache.clear() }
            }
        }

        private var packageObserverRegistered = false

        /** 可测性 seam：companion 缓存跨实例共享，JVM 测试逐例清空防状态残留 */
        internal fun clearScanCacheForTest() {
            synchronized(scanCache) { scanCache.clear() }
        }

        /**
         * 扫描查询用假想 URI：仅用于让查询 Intent 与真实调起 Intent 同构（data+type），
         * 使「scheme+mimeType 混合声明」filter 的播放器（如 rex）可被 queryIntentActivities 命中；
         * 不发起任何网络请求。host 用 example.com（RFC 2606 保留文档域），路径 .mp4 后缀
         * 顺带兼容带 *.mp4 路径通配的 filter。改动需与 manifest <queries> 的 scheme 声明联动。
         */
        private const val SCAN_SAMPLE_URI = "https://example.com/media.mp4"

        /**
         * 已适配播放器约定注册表：**新增播放器只在这里加一条**。
         * 顺序敏感：取首个命中（更具体的规则排前面）。新增播放器时匹配/headers/字幕/附注
         * 四块知识在此一处填齐，选择器列表、默认分派、headers 附加、附注全部自动跟随。
         */
        private val ADAPTED_PLAYERS = listOf(
            PlayerConvention(
                matches = { it.startsWith("com.mxtech.") },
                displayName = "MX Player",
                representativePackage = "com.mxtech.videoplayer.ad",
                attachHeaders = { intent, cookie, ua -> attachMxHeaders(intent, cookie, ua) },
                // MX 2.5.1 字幕加载器 scheme 硬白名单（null/file/http/https/smb），content:// 静默丢弃：
                // 不配字幕 key → 通道 B 对 MX 完全跳过（不发 subs、不取 content URI、
                // 不 grantUriPermission），字幕只能走通道 A 同名匹配
                note = { _ ->
                    PickerNote("如需字幕，请在设置中开启「字幕下载保存」", warning = false)
                }
            ),
            PlayerConvention(
                matches = { it == "org.videolan.vlc" },
                displayName = "VLC",
                representativePackage = "org.videolan.vlc",
                attachHeaders = { intent, cookie, ua -> attachVlcHeaders(intent, cookie, ua) },
                subtitleKey = "org.videolan.vlc.extra.SUBTITLE",
                // VLC 不读取任何 headers extra（见 attachVlcHeaders），无 Cookie 的 GET 被
                // 115 CDN（AliyunOSS）403 拒绝 → Intent 调起无法播放 115 直链。
                // 保留条目，选择器红色警示
                note = { _ ->
                    PickerNote(
                        "VLC 不支持经 Intent 传请求头，115 直链需 Cookie 鉴权故无法播放",
                        warning = true
                    )
                }
            ),
            // mpv 系（官方 is.xyz.mpv 与 mpvKt/mpvEx/Mpv∞ 等衍生版，包名均含 "mpv"）：
            // 衍生版名义上兼容 MX "headers" 扁平数组协议，实测部分（如 Mpv∞）并不读取
            // headers；115 直链需 Cookie/UA 才能播，不读 headers 的衍生版过不了鉴权；
            // 官方版 Intent 规范无 headers extra（该 extra 被忽略，见本条 note）；
            // 字幕按 mpv-android 官方 Intent 规范 "subs"（ParcelableArray of Uri）+ "subs.enable"
            //（默认选中的字幕；Mpv∞ 缺此 key 时字幕只挂轨不激活，须同发），全系一致
            PlayerConvention(
                matches = { it.contains("mpv") },
                displayName = "mpv 系播放器",
                representativePackage = "app.infinity.mpvz",
                attachHeaders = { intent, cookie, ua -> attachMxHeaders(intent, cookie, ua) },
                subtitleKey = "subs",
                subtitleAsArray = true,
                subtitleEnableKey = "subs.enable",
                note = { pkg ->
                    when (pkg) {
                        "is.xyz.mpv" -> PickerNote(
                            "官方版不支持经 Intent 传请求头，115 直链需 Cookie 鉴权故无法播放；建议改用 mpvKt/mpvEx 等修改版",
                            warning = true
                        )
                        "app.infinity.mpvz" -> PickerNote(
                            "rmvb 等老容器可能不支持；音频模式不渲染字幕",
                            warning = false
                        )

                        else -> PickerNote(
                            "",
                            warning = false
                        )
                    }
                }
            ),
        )

        /** 包名 → 约定；未适配返回 null（scanPlayers 过滤与 pickerNoteFor 共用） */
        private fun conventionFor(pkg: String): PlayerConvention? =
            ADAPTED_PLAYERS.firstOrNull { it.matches(pkg) }

        /** 是否已适配：选择器仅列出已适配应用；新增特例只加注册表项即自动生效 */
        private fun isAdapted(pkg: String): Boolean = conventionFor(pkg) != null

        /** 选择器条目能力差异附注（UI 仅渲染，知识源在注册表） */
        fun pickerNoteFor(pkg: String): PickerNote? = conventionFor(pkg)?.note?.invoke(pkg)

        /** MX 系扁平数组 headers 约定（MX 与兼容的 mpv 衍生版共用） */
        private fun attachMxHeaders(intent: Intent, cookie: String, userAgent: String) {
            // MX Player "headers" 约定：**扁平数组键值交替**
            // (name, value, name, value)。绝非 "Name: Value" 拼接串——后者会被 MX 当作
            // 整体头名，含空格/冒号的非法头名使 MX HTTP 层抛异常闪退。
            val headers = arrayOf("Cookie", cookie, "User-Agent", userAgent)
            XLog.i(
                    "ExternalPlayerLauncher: MX协议 headers keys=${headers.filterIndexed { i, _ -> i % 2 == 0 }}, " +
                            "cookieLen=${cookie.length}, ua=$userAgent"
            )
            intent.putExtra("headers", headers)
        }

        /**
         * VLC headers 附加——
         * ① VLC 3.x 最新 tag 与 master 源码检索：无任何读取 HTTP headers extra 的代码
         * （社区文章所称 "org.videolan.vlc.extra.HEADERS" Bundle / "extra_headers" HashMap 均为杜撰且互相矛盾）；
         * ② VLC 3.0.22-rc1 日志：GET 仅带 VLC 自身 UA、无 Cookie → AliyunOSS 403 → VLC 自动退出。
         * 保留附加仅为假想修改版兜底；选择器已向用户红色警示。
         */
        private fun attachVlcHeaders(intent: Intent, cookie: String, userAgent: String) {
            intent.putExtra(
                "org.videolan.vlc.extra.HEADERS",
                Bundle().apply {
                    putString("Cookie", cookie)
                    putString("User-Agent", userAgent)
                }
            )
        }
    }

    /**
     * 按约定附加 Cookie/UA：115 直链需 Cookie 鉴权。
     * MX 系与 MX 标准系 key 为社区反馈/非官方文档；VLC key 从未存在
     * （attachVlcHeaders 仅防御性保留）。固定格式不做运行时探测。
     * convention 为 null（未适配播放器，选择器已过滤、正常不经 UI 到达）时附加通用键
     * （其唯一携带通道），不识别的播放器会忽略 extra，由用户在播放器内手动配置。
     */
    private fun Intent.attachAuthHeaders(convention: PlayerConvention?) {
        val cookie = UserSessionManager.cookie
        val userAgent = ConfigKeyUtil.USER_AGENT
        // 头值合法性自检：空值或含控制字符（\r\n 等）会让目标播放器 HTTP 层抛异常甚至闪退
        validateHeaderValue("Cookie", cookie)
        validateHeaderValue("User-Agent", userAgent)
        if (convention == null) {
            putExtra("cookie", cookie)
            putExtra("user_agent", userAgent)
        } else {
            convention.attachHeaders(this, cookie, userAgent)
        }
    }

    /** 头值合法性自检：仅记日志不拦截（115 Cookie 正常不含控制字符；异常时辅助定位闪退） */
    private fun validateHeaderValue(name: String, value: String) {
        if (value.isEmpty()) {
            XLog.w("ExternalPlayerLauncher: header '$name' is EMPTY——115 直链需 Cookie 鉴权，大概率无法播放")
        }
        val badCount = value.count { it.code < 0x20 || it.code == 0x7f }
        if (badCount > 0) {
            XLog.w("ExternalPlayerLauncher: header '$name' contains $badCount control chars——可能引发目标播放器闪退")
        }
    }
}
