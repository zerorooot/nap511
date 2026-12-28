import java.util.Properties

plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baseline.profile)
}

// AGP 9 内置 Kotlin 支持，无需 org.jetbrains.kotlin.android 插件

// 本地登录凭据（profile-cookie.properties，已 gitignore）：
// 生成器经 UiAutomator 在登录界面填入该 Cookie，使旅程采集
// 「已登录 → 我的文件」真实路径；文件不存在或 cookie 为空时
// 优雅降级为未登录旅程（采集登录页路径）。
val profileCookieProps = Properties().apply {
    val file = rootProject.file("profile-cookie.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
// 防御性去除用户可能包裹的最外层引号/单引号：115 Cookie 本身不含首尾引号，
// 若带引号写入，Cookie 头首段会失真（曾导致 115 校验失败、profile 生成超时）
val profileCookie = profileCookieProps.getProperty("cookie", "").trim().trim('\"', '\'')

// Java 字符串字面量转义（BuildConfig 字段值）
fun String.asJavaStringLiteral(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "github.zerorooot.nap511.baselineprofile"

    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    // 指向被测应用模块：generateBaselineProfile 任务产出的 baseline-prof.txt
    // 由 androidx.baselineprofile 插件自动打包进 :app 的 release APK
    targetProjectPath = ":app"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        buildConfigField("String", "PROFILE_COOKIE", profileCookie.asJavaStringLiteral())
    }

    // Gradle Managed Device：用 AOSP 模拟器跑 profile 生成，
    // 绕开真机 ROM 的后台管控/广播限制与 root/API 门槛（需宿主机 /dev/kvm 可用）。
    // AGP 9 DSL 变更：旧版 managedDevices.devices {} 容器已移除，改用 localDevices
    testOptions.managedDevices.localDevices.create("pixel6Api34") {
        device = "Pixel 6"
        apiLevel = 34
        // AOSP 源没有 API 34 镜像，改用 google 源（sdk_gphone64 镜像）
        systemImageSource = "google"
        // 显式声明 ABI：AGP 10 起默认值将变为 arm64-v8a，
        // 而该镜像不支持 NDK translation，提前固定为 x86_64 保持行为一致
        testedAbi = "x86_64"
    }
}

dependencies {
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro)
    // ⚠️ 不要加 implementation(project(":app"))：com.android.test 插件已通过
    // targetProjectPath 将目标应用接入（运行期类由 instrumentation 类加载器提供），
    // 显式依赖会把整个 app dex 进测试 APK 突破 64K 方法数上限（已验证）
}

// 配置期检测物理设备：adb devices 中状态为 device 且序列号不以 emulator- 开头的
// 即物理设备（unauthorized/offline 状态会被排除）。用 providers.exec 包装，
// 兼容配置缓存（命令与输出会被 Gradle 记录，条件不变时不重复执行）。
fun hasConnectedPhysicalDevice(): Boolean {
    // SDK 目录：com.android.test 的 DSL 不暴露 sdkDirectory，
    // 改从 local.properties 的 sdk.dir / ANDROID_HOME 环境变量解析
    val sdkDir = sequenceOf(
        rootProject.file("local.properties").takeIf { it.exists() }?.let { f ->
            Properties().apply { f.inputStream().use { load(it) } }.getProperty("sdk.dir")
        },
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
    ).filterNotNull().first()
    val adbPath = File(sdkDir, "platform-tools/adb").absolutePath
    // ignoreExitValue：adb 在 server 未启动/USB 瞬时异常等情况下会以非零码退出，
    // 但 stdout 仍可能带有效设备列表；默认 exec 遇非零码直接抛异常，
    // 会让整个构建在配置期失败（连普通编译都被连坐）。设备检测只是优化项，
    // 探测失败应降级为「无真机」走 GMD 模拟器，而非阻断构建。
    val devicesText = providers.exec {
        commandLine(adbPath, "devices")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it }.get()
    return devicesText.lineSequence()
        .drop(1) // 跳过 "List of devices attached" 头行
        .any { line ->
            val parts = line.trim().split(Regex("\\s+"))
            parts.size >= 2 && parts[1] == "device" && !parts[0].startsWith("emulator-")
        }
}

// Baseline Profile 插件配置：真机优先——配置期若检测到已连接的物理设备，
// 则在真机上生成；否则回退到 GMD 模拟器（pixel6Api34）。
// ⚠️ 该判定在配置期完成：检测后插拔设备需重新触发 Gradle 配置才会生效；
// 且真机生成失败时不会自动回退模拟器（AGP 不会跨设备重试）。
baselineProfile {
    if (hasConnectedPhysicalDevice()) {
        useConnectedDevices = true
    } else {
        managedDevices += "pixel6Api34"
        useConnectedDevices = false
    }
}