package com.furay.app.ui.components

import org.junit.Assert.assertEquals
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
}
