package github.zerorooot.nap511.util

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat.getSystemService
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.memory.MemoryCache
import com.elvishew.xlog.XLog
import github.zerorooot.nap511.platform.ToastProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.log10
import kotlin.math.pow

/**
 * 平台通用常量定义
 *
 * 集中管理系统级 Notification ID、Channel 等跨层常量 * 消除 Worker、Service 与 Activity/UI 之间的双向逆向依赖。
 */
object PlatformConstants {
    /** 离线下载待处理通知通道/通知 ID (解耦 UI Activity 与 Worker) */
    const val NOTIFICATION_ID_OFFLINE_PENDING = 1000
}

/**
 * 执行 block 并有意丢弃其结果与异常。纯吞错，不记日志，保持既有语义。
 * 把"有意吞错"这一决策收敛到唯一一处，调用点不再各自丢弃 Result。
 * 泛型 R 吸收 block 返回值，调用点不会因"强制转 Unit"再触发 checker。
 */
@Suppress("RETURN_VALUE_NOT_USED")
inline fun <R> runSwallowingErrors(block: () -> R) {
    runCatching(block)
}

/**
 * 将 Throwable 转换为对用户友好的提示文案
 */
fun Throwable.toUserFriendlyMessage(): String {
    return when (this) {
        is SocketTimeoutException -> "网络连接超时，请重试"
        is UnknownHostException -> "无法连接到服务器，请检查网络"
        is HttpException -> "服务器响应异常(${code()})，请稍后重试"
        is IOException -> "网络请求失败: ${localizedMessage ?: "未知网络错误"}"
        else -> localizedMessage ?: message ?: "系统发生未知错误"
    }
}

/**
 * 从当前线程调用栈自动推断调用方的 ClassName.methodName
 *
 * @param defaultTag 无法匹配调用方时的默认 Tag
 * @param ignoredPackages 过滤器中额外要忽略的包路径或类名标识
 */
fun resolveCallerTag(
    defaultTag: String = "AppError",
    ignoredPackages: List<String> = emptyList()
): String {
    val stackTrace = Throwable().stackTrace
    val caller = stackTrace.firstOrNull { element ->
        val cls = element.className
        !cls.startsWith("java.lang.") &&
                !cls.startsWith("kotlin.") &&
                !cls.startsWith("dalvik.system.") &&
                !cls.contains("ExtensionsKt") &&
                !cls.contains("Thread") &&
                ignoredPackages.none { cls.contains(it) }
    } ?: return defaultTag

    val fullClassName = caller.className.substringAfterLast('.')
    // 处理协程/扩展函数/匿名内部类（如 OfflineFileViewModel$refresh$1 -> OfflineFileViewModel）
    val simpleClassName = fullClassName.substringBefore('$').removeSuffix("Kt")
    val methodName = caller.methodName.substringBefore('$')

    return "$simpleClassName.$methodName-$defaultTag"
}

/**
 * 清理 Coil 磁盘缓存中超过 7 天未更新的文件
 */
suspend fun cleanExpiredCoilDiskCache(
    context: Context,
    maxAgeMillis: Long = 7 * 24 * 60 * 60 * 1000L
) = withContext(Dispatchers.IO) {
    val cacheDir = context.cacheDir.resolve("thumbnail_cache")
    if (!cacheDir.exists() || !cacheDir.isDirectory) return@withContext

    val now = System.currentTimeMillis()
    cacheDir.listFiles()?.forEach { file ->
        if (file.isFile && (now - file.lastModified() > maxAgeMillis)) {
            file.delete()
        }
    }
}

/**
 * 检查 Coil 的本地缓存状态（MemoryCache 与 DiskCache）
 *
 * @param imageLoader ImageLoader
 * @param key 缓存 Key（如 pickCode）
 * @return 若内存命中或磁盘命中，均返回本地物理缓存文件的绝对路径（如 /data/.../cache/...）；若无缓存则返回 null
 */
@OptIn(ExperimentalCoilApi::class)
fun getCoilCacheUrl(imageLoader: ImageLoader, key: String): String? {
    if (key.isEmpty()) return null

    val isInMemory = try {
        imageLoader.memoryCache?.get(MemoryCache.Key(key)) != null
    } catch (_: Throwable) {
        false
    }
    val localFile = try {
        imageLoader.diskCache?.openSnapshot(key)?.use { it.data.toFile() }
    } catch (_: Throwable) {
        null
    }
    val isOnDisk = localFile != null && localFile.exists()

    // 无论是内存命中还是磁盘命中，只要本地存在物理文件，均返回该文件的绝对路径
    if (isInMemory || isOnDisk) {
        if (localFile != null && localFile.exists()) {
            /**每次访问磁盘缓存时，更新文件的 lastModified 为当前时间，防止被
             *  @see cleanExpiredCoilDiskCache
             *  删除
             */
            localFile.setLastModified(System.currentTimeMillis())
            return localFile.absolutePath
        }
    }

    return null
}

/**
 *
 */
@OptIn(ExperimentalCoilApi::class)
fun ImageLoader.deleteCoilCache(key: String) {
    try {
        this.memoryCache?.remove(MemoryCache.Key(key))
    } catch (_: Throwable) {
    }
    try {
        this.diskCache?.remove(key)
    } catch (_: Throwable) {
    }
    getCoilCacheUrl(
        this,
        key
    )?.let { File(it).delete() }
}

/**
 * Result<T> 扩展：统一在 onFailure 时进行 Log 打印与轻提示分发
 *
 * @param toastProvider 抽象轻提示提供者（强制非空，杜绝静默单例回退）
 * @param tag 日志 Tag 标识（为 null 时自动推断调用方 ClassName.methodName）
 * @param customMsg 自定义提示文案（若为空则自动解析异常信息）
 */
fun <T> Result<T>.onFailureToastAndLog(
    toastProvider: ToastProvider,
    tag: String? = null,
    customMsg: String? = null
): Result<T> = onFailure { e ->
    val logTag = tag ?: resolveCallerTag()
    val userMsg = customMsg ?: e.toUserFriendlyMessage()
    XLog.e("[$logTag] $userMsg", e)
    toastProvider.showToast(userMsg)
}

/**
 * Result 取消守卫：[CancellationException] 原样重抛，其余异常放行。
 * 口径：协程取消不是业务失败——不得落入失败 Toast / 弹窗态写入 /isRefreshing 复位分支
 * （取消提醒「加载已取消」由 FileViewModel 发出，与本守卫无关）
 * 仅覆盖 runCatching 链形态；try/catch 形态站点需先转换或另设伴生形态。
 * 用法：runCatching { ... }.rethrowIfCancelled().onSuccess { ... }.onFailure { ... }
 */
fun <T> Result<T>.rethrowIfCancelled(): Result<T> =
    onFailure { if (it is CancellationException) throw it }

/**
 * 包装函数：执行 Block 并通过注入的 ToastProvider 进行错误提示
 */
inline fun <T> runCatchingWithToast(
    toastProvider: ToastProvider,
    tag: String? = null,
    customMsg: String? = null,
    block: () -> T
): Result<T> {
    return runCatching(block).onFailureToastAndLog(toastProvider, tag, customMsg)
}

fun String.keyWord(positionAfterAt: Boolean): String {
    return if (this.contains(".")) {
        this.substringBeforeLast(".").let {
            if (positionAfterAt) {
                it.substringAfterLast(" ").substringAfterLast("@")
            } else {
                it
            }
        }
    } else {
        this
    }
}

fun String.handleText(): Set<String> {
    // 40位十六进制哈希正则 (BTih 标准)
    val HEX_40_PATTERN = Pattern.compile("^[0-9a-fA-F]{40}$")
    // 32位Base32哈希正则 (早期或简短版磁力链标准)
    val BASE32_32_PATTERN = Pattern.compile("^[a-zA-Z2-7]{32}$")
    return this.split("\n").map { i ->
        //支持复制无头磁力链接
        val a =
            i.replace(Regex("&dn=.*"), "")
                .replace(";", "")
                .replace("；", "").trim()
        if (HEX_40_PATTERN.matcher(a).matches() || BASE32_32_PATTERN.matcher(a).matches()) {
            "magnet:?xt=urn:btih:$a"
        } else {
            a
        }
    }.filter { i ->
        i.startsWith("http", true) || i.startsWith(
            "ftp", true
        ) || i.startsWith("magnet", true) || i.startsWith("ed2k", true)
    }.toSet()
}

fun String.copy(context: Context, label: String = "") {
    val clipboard = getSystemService(context, ClipboardManager::class.java)
    val clip = ClipData.newPlainText(label, this)
    clipboard?.setPrimaryClip(clip)
}

/**
 * 判断允许通知，是否已经授权
 * 返回值为true时，通知栏打开，false未打开。
 */
fun Context.isNotificationEnabled(): Boolean {
    return NotificationManagerCompat.from(this).areNotificationsEnabled()
}

enum class BatteryRestrictionLevel {
    UNRESTRICTED, // 无限制：已忽略电池优化
    OPTIMIZED,    // 优化：默认状态，由系统智能调度
    RESTRICTED    // 受限制：被系统或用户显式限制后台活动
}

/**
 * 判断电池优化，是否已允许后台无限制行为（忽略电池优化）
 * 返回值为true时，已忽略电池优化（允许后台无限制运行），false为未忽略。
 */
fun Context.isIgnoringBatteryOptimizations(): Boolean {
    val batteryRestrictionLevel = getBatteryRestrictionLevel()
    XLog.d("batteryRestrictionLevel $batteryRestrictionLevel")
    return batteryRestrictionLevel == BatteryRestrictionLevel.UNRESTRICTED
}

private fun Context.getBatteryRestrictionLevel(): BatteryRestrictionLevel {
    val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
    val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    // 1. 判断是否处于“无限制”状态（在忽略电池优化白名单中）
    val isIgnoringOptimizations = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
    if (isIgnoringOptimizations) {
        return BatteryRestrictionLevel.UNRESTRICTED
    }

    // 2. 判断是否被显式置于“受限制”状态（Android 9 / API 28+ 支持）
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val isRestricted = activityManager?.isBackgroundRestricted == true
        if (isRestricted) {
            return BatteryRestrictionLevel.RESTRICTED
        }
    }

    // 3. 既未加入白名单，也未被显式受限，即处于默认的“优化”档位
    return BatteryRestrictionLevel.OPTIMIZED
}

/**
 * 记住并计算列表-详情布局的分栏脚手架指令（PaneScaffoldDirective）。
 *
 * @param horizontalSpacer 分栏之间的水平间距，默认为 0.dp（根据设计需求紧凑排列）
 * @return 响应窗口宽度规格变化的 PaneScaffoldDirective
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun rememberListDetailDirective(horizontalSpacer: Dp = 0.dp): PaneScaffoldDirective {
    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    return remember(windowAdaptiveInfo, horizontalSpacer) {
        calculatePaneScaffoldDirective(windowAdaptiveInfo)
            .copy(horizontalPartitionSpacerSize = horizontalSpacer)
    }
}


fun Long.formatFileSize(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
    val digitGroups = (log10(this.toDouble()) / log10(1024.0)).toInt()
    return String.format(
        Locale.US,
        "%.2f %s",
        this / 1024.0.pow(digitGroups.toDouble()),
        units[digitGroups]
    )
}


interface LazyScrollState {
    val firstVisibleItemIndex: Int
    val firstVisibleItemScrollOffset: Int
    val visibleItemsCount: Int get() = 0
    val totalItemsCount: Int get() = 0

    /** 最后一个可见 item 的 index + 1；无可见项时为 0。 */
    val lastVisibleItemIndex: Int get() = 0

    val isNearBottom: Boolean
        get() = totalItemsCount > 0 &&
                visibleItemsCount > 0 &&
                lastVisibleItemIndex >= totalItemsCount - NEAR_BOTTOM_THRESHOLD

    suspend fun animateScrollToItem(index: Int, scrollOffset: Int = 0)
    suspend fun scrollToItem(index: Int, scrollOffset: Int = 0)
    fun requestScrollToItem(index: Int, scrollOffset: Int = 0)

    companion object {
        const val NEAR_BOTTOM_THRESHOLD = 5
    }
}

/** 统一实现，三种 Lazy 状态共用，避免三份重复代码。 */
private class DefaultLazyScrollState(
    private val firstIndex: () -> Int,
    private val firstOffset: () -> Int,
    private val visibleCount: () -> Int,
    private val totalCount: () -> Int,
    private val lastIndex: () -> Int,
    private val animateTo: suspend (Int, Int) -> Unit,
    private val scrollTo: suspend (Int, Int) -> Unit,
    private val requestScrollTo: (Int, Int) -> Unit,
) : LazyScrollState {
    override val firstVisibleItemIndex get() = firstIndex()
    override val firstVisibleItemScrollOffset get() = firstOffset()
    override val visibleItemsCount get() = visibleCount()
    override val totalItemsCount get() = totalCount()
    override val lastVisibleItemIndex get() = lastIndex()

    override suspend fun animateScrollToItem(index: Int, scrollOffset: Int) =
        animateTo(index, scrollOffset)

    override suspend fun scrollToItem(index: Int, scrollOffset: Int) =
        scrollTo(index, scrollOffset)

    override fun requestScrollToItem(index: Int, scrollOffset: Int) =
        requestScrollTo(index, scrollOffset)
}

val LazyListState.asScrollState: LazyScrollState
    get() = DefaultLazyScrollState(
        firstIndex = { firstVisibleItemIndex },
        firstOffset = { firstVisibleItemScrollOffset },
        visibleCount = { layoutInfo.visibleItemsInfo.size },
        totalCount = { layoutInfo.totalItemsCount },
        lastIndex = { layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }?.plus(1) ?: 0 },
        animateTo = { i, o -> animateScrollToItem(i, o) },
        scrollTo = { i, o -> scrollToItem(i, o) },
        requestScrollTo = { i, o -> requestScrollToItem(i, o) },
    )

val LazyGridState.asScrollState: LazyScrollState
    get() = DefaultLazyScrollState(
        firstIndex = { firstVisibleItemIndex },
        firstOffset = { firstVisibleItemScrollOffset },
        visibleCount = { layoutInfo.visibleItemsInfo.size },
        totalCount = { layoutInfo.totalItemsCount },
        lastIndex = { layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }?.plus(1) ?: 0 },
        animateTo = { i, o -> animateScrollToItem(i, o) },
        scrollTo = { i, o -> scrollToItem(i, o) },
        requestScrollTo = { i, o -> requestScrollToItem(i, o) },
    )

val LazyStaggeredGridState.asScrollState: LazyScrollState
    get() = DefaultLazyScrollState(
        firstIndex = { firstVisibleItemIndex },
        firstOffset = { firstVisibleItemScrollOffset },
        visibleCount = { layoutInfo.visibleItemsInfo.size },
        totalCount = { layoutInfo.totalItemsCount },
        lastIndex = { layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }?.plus(1) ?: 0 },
        animateTo = { i, o -> animateScrollToItem(i, o) },
        scrollTo = { i, o -> scrollToItem(i, o) },
        requestScrollTo = { i, o -> requestScrollToItem(i, o) },
    )
