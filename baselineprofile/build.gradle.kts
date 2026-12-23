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

// Baseline Profile 插件配置：只在 GMD 模拟器上生成，忽略连接的物理设备，
// 避免真机 ROM 差异导致采集中断（将来想换真机生成时改回 useConnectedDevices = true）
baselineProfile {
    managedDevices += "pixel6Api34"
    useConnectedDevices = false
}