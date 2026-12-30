package com.furay.app.ui.components

import com.furay.app.data.local.ReaderFontManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentReaderPaginationAnchorTest {

    private fun textBlock(
        text: String,
        paragraphIndex: Int,
        sliceStartOffset: Int = 0,
        precomputedTranslation: String? = null
    ) = RenderBlock.TextBlock(
        text = text,
        isHeading = false,
        headingLevel = 0,
        entries = emptyList(),
        paragraphIndex = paragraphIndex,
        sliceStartOffset = sliceStartOffset,
        precomputedTranslation = precomputedTranslation
    )

    @Test
    fun `findAnchorPageIndex matches exact slice of split paragraph across spreads`() {
        val pages = listOf(
            ReaderPage(listOf(textBlock("Intro", paragraphIndex = 0)), firstParagraphIndex = 0),
            ReaderPage(listOf(textBlock("Long para part 1", paragraphIndex = 1, sliceStartOffset = 0)), firstParagraphIndex = 1),
            ReaderPage(listOf(textBlock("Long para part 2", paragraphIndex = 1, sliceStartOffset = 120)), firstParagraphIndex = 1),
            ReaderPage(listOf(textBlock("Long para part 3", paragraphIndex = 1, sliceStartOffset = 260)), firstParagraphIndex = 1),
            ReaderPage(listOf(textBlock("Outro", paragraphIndex = 2)), firstParagraphIndex = 2)
        )

        assertEquals(0, findAnchorPageIndex(pages, anchorParagraphIndex = 0, anchorCharOffset = 0))
        assertEquals(1, findAnchorPageIndex(pages, anchorParagraphIndex = 1, anchorCharOffset = 50))
        assertEquals(2, findAnchorPageIndex(pages, anchorParagraphIndex = 1, anchorCharOffset = 150))
        assertEquals(3, findAnchorPageIndex(pages, anchorParagraphIndex = 1, anchorCharOffset = 300))
        assertEquals(4, findAnchorPageIndex(pages, anchorParagraphIndex = 2, anchorCharOffset = 0))
    }

    @Test
    fun `findAnchorPageIndex handles empty list and out-of-range paragraph gracefully`() {
        assertEquals(0, findAnchorPageIndex(emptyList(), anchorParagraphIndex = 3, anchorCharOffset = 0))

        val pages = listOf(
            ReaderPage(listOf(textBlock("P0", paragraphIndex = 0)), firstParagraphIndex = 0),
            ReaderPage(listOf(textBlock("P3", paragraphIndex = 3)), firstParagraphIndex = 3)
        )
        assertEquals(0, findAnchorPageIndex(pages, anchorParagraphIndex = 2, anchorCharOffset = 0))
        assertEquals(1, findAnchorPageIndex(pages, anchorParagraphIndex = 9, anchorCharOffset = 0))
    }

    @Test
    fun `resolveEffectiveParagraphText handles precomputed split bilingual and translation-only slices`() {
        val originalOnlySlice = textBlock(
            text = "First half of original.",
            paragraphIndex = 1,
            sliceStartOffset = 0,
            precomputedTranslation = ""
        )
        val translationSlice = textBlock(
            text = "",
            paragraphIndex = 1,
            sliceStartOffset = 23,
            precomputedTranslation = "译文前半段。"
        )
        val combinedSlice = textBlock(
            text = "Hello",
            paragraphIndex = 2,
            precomputedTranslation = "你好"
        )

        assertEquals(
            "First half of original.",
            resolveEffectiveParagraphText(originalOnlySlice, ReaderTranslationViewMode.BILINGUAL)
        )
        assertEquals(
            "First half of original.",
            resolveEffectiveParagraphText(originalOnlySlice, ReaderTranslationViewMode.ORIGINAL)
        )
        assertEquals(
            "译文前半段。",
            resolveEffectiveParagraphText(translationSlice, ReaderTranslationViewMode.BILINGUAL)
        )
        assertEquals(
            "译文前半段。",
            resolveEffectiveParagraphText(translationSlice, ReaderTranslationViewMode.TRANSLATION_ONLY)
        )
        assertEquals(
            "Hello\n你好",
            resolveEffectiveParagraphText(combinedSlice, ReaderTranslationViewMode.BILINGUAL)
        )
        assertEquals(
            "你好",
            resolveEffectiveParagraphText(combinedSlice, ReaderTranslationViewMode.TRANSLATION_ONLY)
        )
        assertEquals(
            "Hello",
            resolveEffectiveParagraphText(combinedSlice, ReaderTranslationViewMode.ORIGINAL)
        )
    }

    @Test
    fun `findAnchorPageIndex preserves anchor on image-only pages without jumping back to page 1`() {
        val img1 = RenderBlock.ImageBlock(bytes = byteArrayOf(1, 2), mediaIndex = 0)
        val img2 = RenderBlock.ImageBlock(bytes = byteArrayOf(3, 4), mediaIndex = 1)
        val pages = listOf(
            ReaderPage(listOf(textBlock("Intro", paragraphIndex = 0)), firstParagraphIndex = 0, firstBlockIndex = 0),
            ReaderPage(listOf(textBlock("Mid", paragraphIndex = 1)), firstParagraphIndex = 1, firstBlockIndex = 1),
            ReaderPage(listOf(img1), firstParagraphIndex = 1, firstBlockIndex = 2),
            ReaderPage(listOf(img2), firstParagraphIndex = 1, firstBlockIndex = 3),
            ReaderPage(listOf(textBlock("After", paragraphIndex = 2)), firstParagraphIndex = 2, firstBlockIndex = 4)
        )

        // When anchoring by paragraph + block index for an image-only page where no text block matches paragraph 99
        assertEquals(
            2,
            findAnchorPageIndex(pages, anchorParagraphIndex = 99, anchorCharOffset = 0, anchorBlockIndex = 2)
        )
        assertEquals(
            3,
            findAnchorPageIndex(pages, anchorParagraphIndex = 99, anchorCharOffset = 0, anchorBlockIndex = 3)
        )
        // Normal text anchor after image pages still maps precisely to page 4
        assertEquals(
            4,
            findAnchorPageIndex(pages, anchorParagraphIndex = 2, anchorCharOffset = 0, anchorBlockIndex = 4)
        )
    }

    @Test
    fun `static font weight stroke and alpha curves scale monotonically across 100 to 900`() {
        // Bundled LXGW WenKai Medium has native weight 500
        assertEquals(0f, ReaderFontManager.computeStaticFontStrokeRatio(400, 500), 0.0001f)
        assertEquals(0f, ReaderFontManager.computeStaticFontStrokeRatio(500, 500), 0.0001f)
        val s600 = ReaderFontManager.computeStaticFontStrokeRatio(600, 500)
        val s700 = ReaderFontManager.computeStaticFontStrokeRatio(700, 500)
        val s900 = ReaderFontManager.computeStaticFontStrokeRatio(900, 500)
        assertTrue(s600 > 0f && s700 > s600 && s900 > s700)

        assertEquals(1f, ReaderFontManager.computeStaticFontInkAlpha(500, 500), 0.0001f)
        assertEquals(1f, ReaderFontManager.computeStaticFontInkAlpha(700, 500), 0.0001f)
        val a300 = ReaderFontManager.computeStaticFontInkAlpha(300, 500)
        val a100 = ReaderFontManager.computeStaticFontInkAlpha(100, 500)
        assertTrue(a300 < 1f && a100 < a300 && a100 >= 0.75f)
    }

    @Test
    fun `detectImageExtAndMime recognizes png, jpeg, gif, webp, bmp and url fallbacks`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val gif = "GIF89a000000".toByteArray(Charsets.US_ASCII)
        val webp = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII)
        val bmp = byteArrayOf(0x42, 0x4D, 0, 0)

        assertEquals("png" to "image/png", detectImageExtAndMime(png))
        assertEquals("jpg" to "image/jpeg", detectImageExtAndMime(jpg))
        assertEquals("gif" to "image/gif", detectImageExtAndMime(gif))
        assertEquals("webp" to "image/webp", detectImageExtAndMime(webp))
        assertEquals("bmp" to "image/bmp", detectImageExtAndMime(bmp))
        assertEquals("webp" to "image/webp", detectImageExtAndMime(byteArrayOf(1, 2, 3), "https://cdn.test/a.webp?v=1"))
    }
}
