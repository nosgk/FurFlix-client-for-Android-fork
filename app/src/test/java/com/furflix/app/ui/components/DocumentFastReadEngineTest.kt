package com.furflix.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFastReadEngineTest {

    @Test
    fun `tokenizes mixed English and Chinese paragraphs with natural chunks and pauses`() {
        val tokens = DocumentFastReadEngine.tokenizeParagraphs(
            listOf(
                "Hello world, speed reading works!",
                "落霞与孤鹜齐飞，秋水共长天一色。"
            )
        )
        assertTrue(tokens.isNotEmpty())
        val firstPara = tokens.filter { it.paragraphIndex == 0 }
        val secondPara = tokens.filter { it.paragraphIndex == 1 }

        assertEquals(listOf("Hello", "world,", "speed", "reading", "works!"), firstPara.map { it.text })
        assertTrue(firstPara[1].pauseMultiplier > firstPara[0].pauseMultiplier)
        assertTrue(firstPara.last().isParagraphEnd)

        assertTrue(secondPara.size >= 4)
        assertEquals("落霞与孤鹜齐飞，秋水共长天一色。", secondPara.joinToString("") { it.text })
        assertTrue(secondPara.last().isParagraphEnd)
        assertTrue(secondPara.any { it.text.endsWith("，") && it.pauseMultiplier >= 1.4f })
    }

    @Test
    fun `orp index stays within token bounds and targets visual core`() {
        assertEquals(0, DocumentFastReadEngine.computeOrpIndex("a"))
        assertEquals(1, DocumentFastReadEngine.computeOrpIndex("cat"))
        assertEquals(2, DocumentFastReadEngine.computeOrpIndex("reading"))
        assertEquals(2, DocumentFastReadEngine.computeOrpIndex("\"cat\""))
        assertEquals(1, DocumentFastReadEngine.computeOrpIndex("霞鹜文楷"))
    }

    @Test
    fun `delay scales inversely with wpm and respects sentence jump boundaries`() {
        val tokens = DocumentFastReadEngine.tokenizeParagraphs(
            listOf("First sentence here. Second sentence follows! Third one.")
        )
        val slow = DocumentFastReadEngine.delayMsForToken(tokens[0], 200)
        val fast = DocumentFastReadEngine.delayMsForToken(tokens[0], 600)
        assertTrue("Faster WPM must yield shorter delay ($fast < $slow)", fast < slow)

        val nextIdx = DocumentFastReadEngine.findSentenceJumpIndex(tokens, 0, forward = true)
        assertEquals("Second", tokens[nextIdx].text)
        val prevIdx = DocumentFastReadEngine.findSentenceJumpIndex(tokens, nextIdx, forward = false)
        assertEquals("First", tokens[prevIdx].text)
    }
}
