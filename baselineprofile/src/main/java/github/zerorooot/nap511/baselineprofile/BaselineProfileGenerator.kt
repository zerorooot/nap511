package github.zerorooot.nap511.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：覆盖两条关键用户旅程，
 * 使 ART 在应用安装/更新后提前 AOT 编译 Compose 合成路径、Coil、Retrofit 等关键类。
 *
 * 生成命令（需连接 Android 13+ 设备，或已 root 的 Android 9+ 设备）：
 * ```
 * ./gradlew :app:generateBaselineProfile
 * ```
 * 产出物自动打包进 :app 的 release 构建。
 *
 * ⚠️ 关键约束（benchmark 1.5.0 源码核实）：BaselineProfileRule **不会**自动启动被测应用，
 * profileBlock 必须自己通过 startActivityAndWait() 启动——否则 kill 时检测不到存活进程，
 * ART profile 无法落盘，报 "never flushed profiles in any process"。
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
     */
    @Test
    fun startupProfile() = baselineProfileRule.collect(
        packageName = "github.zerorooot.nap511",
        includeInStartupProfile = true,
        // stableIterations/maxIterations 用库默认值（3/15）：
        // 老设备上每轮迭代是「冷启动+旅程+trace」，调高稳定判定轮数会把总时长拖到 20 分钟级
    ) {
        startActivityAndWait()
    }

    /**
     * 旅程二：文件列表滚动（项目最高频交互路径）。
     *
     * ⚠️ 若设备上的应用未登录（Cookie 为空），启动后停留在登录页，
     * 采集到的将是登录页旅程。生成期间可手动登录一次（数据跨迭代保留），
     * 后续迭代即按已登录的文件列表旅程采集。
     */
    @Test
    fun fileListScrollProfile() = baselineProfileRule.collect(
        packageName = "github.zerorooot.nap511",
    ) {
        startActivityAndWait()

        // 等待首屏组合与列表数据渲染稳定
        Thread.sleep(3_000L)

        // 反复中段滑动，覆盖 Lazy 列表滚动、Coil 缩略图预取与解码路径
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
    }
}