package github.zerorooot.nap511.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * Material3 Expressive 视觉回归截图测试（阶段3）。
 *
 * 渲染 ScreenPreviews.kt 的 10 个预览场景为 PNG，输出到 build/screenshots/。
 * 改造前跑一轮生成基线，改造后同参数再跑一轮做像素级对比。
 * Robolectric 环境，无需模拟器。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExpressiveScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, content: @Composable () -> Unit) {
        composeRule.setContent { content() }
        composeRule.waitForIdle()
        val imageBitmap = composeRule.onRoot().captureToImage()
        val w = imageBitmap.width
        val h = imageBitmap.height
        val pixels = IntArray(w * h)
        imageBitmap.readPixels(pixels)
        val buf = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        buf.setRGB(0, 0, w, h, pixels, 0, w)
        val dir = File("build/screenshots").apply { mkdirs() }
        ImageIO.write(buf, "png", File(dir, "$name.png"))
    }

    @Test fun preview01MultiSelectPortrait() = capture("01_MultiSelect_Portrait") { Preview01MultiSelectPortrait() }
    @Test fun preview02OfflineDownloadPortrait() = capture("02_OfflineDownload_Portrait") { Preview02OfflineDownloadPortrait() }
    @Test fun preview03MusicDetailPortrait() = capture("03_MusicDetail_Portrait") { Preview03MusicDetailPortrait() }
    @Test fun preview04RepeatFilePortrait() = capture("04_RepeatFile_Portrait") { Preview04RepeatFilePortrait() }
    @Test fun preview05SettingsPortrait() = capture("05_Settings_Portrait") { Preview05SettingsPortrait() }
    @Test fun preview06LogScreenPortrait() = capture("06_LogScreen_Portrait") { Preview06LogScreenPortrait() }
    @Test fun preview07WaterfallLandscape() = capture("07_Waterfall_Landscape") { Preview07WaterfallLandscape() }
    @Test fun preview08MusicDetailLandscape() = capture("08_MusicDetail_Landscape") { Preview08MusicDetailLandscape() }
    @Test fun preview09SettingsLandscape() = capture("09_Settings_Landscape") { Preview09SettingsLandscape() }
    @Test fun preview10LogScreenLandscape() = capture("10_LogScreen_Landscape") { Preview10LogScreenLandscape() }
}