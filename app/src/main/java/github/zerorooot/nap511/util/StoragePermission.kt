package github.zerorooot.nap511.util

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import com.elvishew.xlog.XLog
import androidx.core.net.toUri
import github.zerorooot.nap511.platform.ToastProvider

/**
 * 外部存储写权限（字幕导出到共享存储 /Subtitles/ 用，通道 A）。
 *
 * 参考通知权限「检测 → 引导授权」模式（[github.zerorooot.nap511.util.isNotificationEnabled]）：
 * - 检测：[Context.hasExternalStorageWriteAccess]，各检测点实时读取、不缓存状态；
 * - 引导：API 30+ 跳系统「所有文件访问」设置页（特殊权限无系统弹窗，只能引导）；
 *   API 26-29 经 [Context.requestExternalStoragePermission] 弹 WRITE_EXTERNAL_STORAGE 运行时权限框。
 *
 * 检测点：① 启用「字幕自动加载」开关时检测（SettingScreen 门控：
 * 未授权阻止启用并引导授权，见 SettingPreferenceItems.mediaPlaybackPreferenceItems）；
 * ② 「字幕自动加载」打开时 ExternalPlayerLauncher.dispatchAndLaunch 选择播放器前置检测
 * （缺失中止分派、经 onNeedStoragePermission 回调引导——兼作权限被撤销/历史遗留状态的兜底）。
 *
 * 独立成文件而不并入 Extensions.kt：后者为多人并行编辑热点，独立文件避免合并冲突。
 */

/**
 * 判断外部存储写权限是否已授权。返回值为 true 时，已授权；false 未授权。
 *
 * - API 30+：需「所有文件访问」特殊权限（MANAGE_EXTERNAL_STORAGE），只能在设置页授予 *   [Environment.isExternalStorageManager] 为唯一权威判定（未授予时 File API 直写共享目录抛 EPERM）；
 * - API 26-29：WRITE_EXTERNAL_STORAGE 运行时权限（API 29 manifest 已开 requestLegacyExternalStorage *   授权后 File API 可直写共享目录）。
 */
fun Context.hasExternalStorageWriteAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            this, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * 跳转系统「所有文件访问」授权页（API 30+ MANAGE_EXTERNAL_STORAGE 的唯一授权入口——
 * 该特殊权限无系统弹窗，只能引导用户到设置页）。优先应用专属页；设备不解析该 action
 * （个别定制 ROM）时回落通用列表页。两者均不可用返回 false，由调用方决定兜底提示。
 */
fun Context.openAllFilesAccessSettings(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val candidates = listOf(
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            "package:$packageName".toUri()
        ),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    )
    return candidates.any { intent ->
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            XLog.w("openAllFilesAccessSettings: action not resolved, action=${intent.action}")
            false
        }
    }
}

/**
 * 引导授权外部存储权限：API 30+ 跳「所有文件访问」设置页；API 26-29 经 runtimeLauncher
 * 弹 WRITE_EXTERNAL_STORAGE 运行时权限对话框（宿主须提前注册结果回调；结果本身不消费——
 * 各检测点均读实时授权状态，不依赖回调结果）。
 *
 * @return 是否成功发起引导；false 表示设备无法解析设置页 action，由调用方决定兜底提示
 */
fun Context.requestExternalStoragePermission(
    runtimeLauncher: ActivityResultLauncher<String>
): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        openAllFilesAccessSettings()
    } else {
        runtimeLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        true
    }
}

/**
 * 引导授权外部存储权限的统一入口（FileScreen / VideoActivity / SettingScreen 三宿主共用）：
 * 成功发起引导后 API 30+ 追加「建议重启」提示；失败（设备无法解析设置页 action）回落 Toast。
 *
 * 重启提示依据：部分机型（尤其国产 ROM）授予「所有文件访问」后 * 运行中进程不会立即获得实际写权限——isExternalStorageManager() 已为 true，但 File API
 * 直写仍抛 EPERM，需杀进程重开才生效。该机制仅影响 API 30+ MANAGE_EXTERNAL_STORAGE
 * （FUSE 挂载配置在进程启动时确定）；API 26-29 WRITE_EXTERNAL_STORAGE 为逐次校验的运行时
 * 权限，授权即生效，无需重启，故不加提示。
 */
fun Context.guideStoragePermission(
    toastProvider: ToastProvider,
    runtimeLauncher: ActivityResultLauncher<String>
) {
    if (requestExternalStoragePermission(runtimeLauncher)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            toastProvider.showToast("授权后建议重启应用以生效")
        }
    } else {
        toastProvider.showToast("请在系统设置中开启「所有文件访问」权限")
    }
}
