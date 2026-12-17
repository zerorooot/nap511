package github.zerorooot.nap511.util

import github.zerorooot.nap511.data.model.SubtitleItem
import github.zerorooot.nap511.data.model.SubtitleSourceType
import github.zerorooot.nap511.ui.navigation.inDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [inDirectory] 目录收敛单测：空白 cid、跨目录过滤、空 categoryId 项、目标目录可取
 */
class SubtitleInDirectoryTest {

    private fun item(name: String, categoryId: String) = SubtitleItem(
        id = "115_$name",
        name = name,
        simpleName = name,
        sourceType = SubtitleSourceType.ONE_ONE_FIVE,
        categoryId = categoryId
    )

    @Test
    fun `blank cid returns empty`() {
        val list = listOf(item("a.srt", "A"), item("b.srt", "B"))
        assertTrue(list.inDirectory("").isEmpty())
        assertTrue(list.inDirectory("   ").isEmpty())
    }

    @Test
    fun `filters across directories keeping only equal cid`() {
        val list = listOf(item("a.srt", "A"), item("b.srt", "B"), item("c.srt", "A"))
        val inA = list.inDirectory("A")
        assertEquals(listOf("a.srt", "c.srt"), inA.map { it.name })
        assertEquals(listOf("b.srt"), list.inDirectory("B").map { it.name })
    }

    @Test
    fun `items with empty categoryId are excluded`() {
        val list = listOf(item("xunlei.srt", ""), item("b.srt", "B"))
        assertEquals(listOf("b.srt"), list.inDirectory("B").map { it.name })
    }

    @Test
    fun `target directory items are retrievable`() {
        val list = listOf(item("a.srt", "A"), item("b.srt", "B"))
        assertEquals(listOf("b.srt"), list.inDirectory("B").map { it.name })
    }
}