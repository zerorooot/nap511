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
 * 生成命令（GMD 模拟器方案，配置见 baselineprofile/build.gradle.kts）：
 * ```
 * ./gradlew :app:generateBaselineProfile
 * ```
 * 产出物自动打包进 :app 的 release 构建。
 *
 * ⚠️ 关键约束（benchmark 1.5.0 源码核实）：BaselineProfileRule **不会**自动启动被测应用，
 * profileBlock 必须自己通过 startActivityAndWait() 启动——否则 kill 时检测不到存活进程，
 * ART profile 无法落盘，报 "never flushed profiles in any process"。
 *
 * ⚠️ 已知局限：GMD 模拟器为全新安装（无登录态），两条旅程采集的是「未登录 → 登录页」路径，
 * 不含登录后文件列表的合成/滚动规则。冷启动框架路径（Application/MainActivity/Hilt/
 * Compose 框架）仍占冷启动成本大头，profile 依然有效。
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
     * 旅程二：列表滚动。
     * GMD 模拟器无登录态时实际滑动的是登录页；若将来在已登录环境生成
     * （真机手动登录一次后运行），则覆盖「我的文件」列表的 Lazy 滚动、
     * Coil 缩略图预取与解码路径。
     */
    @Test
    fun fileListScrollProfile() = baselineProfileRule.collect(
        packageName = "github.zerorooot.nap511",
    ) {
        startActivityAndWait()

        // 等待首屏组合与列表数据渲染稳定
        Thread.sleep(3_000L)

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
    }
}