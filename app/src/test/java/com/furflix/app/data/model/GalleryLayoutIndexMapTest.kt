package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryLayoutIndexMapTest {

    private fun subs(count: Int) = (1..count).map { i ->
        Submission(id = i.toString(), title = "Work $i")
    }

    @Test
    fun `single page builds no dividers and maps indices 1-to-1 with header offset`() {
        val map = GalleryLayoutIndexMap.build(
            submissions = subs(6),
            pageRanges = listOf(GalleryPageRange(page = 1, startIndex = 0, count = 6)),
            defaultPage = 1,
            headerOffset = 2
        )
        assertFalse(map.hasDividers)
        assertEquals(6, map.totalFeedEntries)
        assertNull(map.lazyIndexToSubmissionIndex(0))
        assertNull(map.lazyIndexToSubmissionIndex(1))
        assertEquals(0, map.lazyIndexToSubmissionIndex(2))
        assertEquals(5, map.lazyIndexToSubmissionIndex(7))
        assertEquals(2, map.submissionIndexToLazyIndex(0))
        assertEquals(7, map.submissionIndexToLazyIndex(5))
        assertEquals(1, map.resolveVisiblePage(listOf(2, 3, 4)))
    }

    @Test
    fun `multi-page stitched feed inserts dividers between pages and tracks visible page scrolling down and up`() {
        // Page 1: indices 0..3 (4 items), Page 2: indices 4..7 (4 items), Page 3: indices 8..11 (4 items)
        // With headerOffset = 1:
        // Lazy 0 = header
        // Lazy 1..4 = Page 1 (subs 0..3)
        // Lazy 5 = PageDivider(1 -> 2)
        // Lazy 6..9 = Page 2 (subs 4..7)
        // Lazy 10 = PageDivider(2 -> 3)
        // Lazy 11..14 = Page 3 (subs 8..11)
        val map = GalleryLayoutIndexMap.build(
            submissions = subs(12),
            pageRanges = listOf(
                GalleryPageRange(page = 1, startIndex = 0, count = 4),
                GalleryPageRange(page = 2, startIndex = 4, count = 4),
                GalleryPageRange(page = 3, startIndex = 8, count = 4)
            ),
            defaultPage = 1,
            headerOffset = 1
        )

        assertTrue(map.hasDividers)
        assertEquals(14, map.totalFeedEntries)
        assertTrue(map.entries[4] is GalleryFeedEntry.PageDivider)
        assertEquals(GalleryFeedEntry.PageDivider(1, 2), map.entries[4])
        assertEquals(GalleryFeedEntry.PageDivider(2, 3), map.entries[9])

        // Divider returns null submissionIndex, and bidirectional lookup skips dividers properly
        assertNull(map.lazyIndexToSubmissionIndex(5))
        assertEquals(4, map.lazyIndexToSubmissionIndex(6))
        assertEquals(6, map.submissionIndexToLazyIndex(4))
        assertEquals(11, map.submissionIndexToLazyIndex(8))

        // Scrolling down across Page 1 -> Page 2 -> Page 3
        assertEquals(1, map.resolveVisiblePage(listOf(0, 1, 2, 3)))
        assertEquals(2, map.resolveVisiblePage(listOf(4, 5, 6, 7, 8)))
        assertEquals(3, map.resolveVisiblePage(listOf(9, 10, 11, 12, 13)))

        // Scrolling back up across Page 3 -> Page 2 -> Page 1
        assertEquals(2, map.resolveVisiblePage(listOf(6, 7, 8, 9)))
        assertEquals(1, map.resolveVisiblePage(listOf(1, 2, 3, 4)))

        // Only header visible -> clamps to first page; only footer visible -> clamps to last page
        assertEquals(1, map.resolveVisiblePage(listOf(0)))
        assertEquals(3, map.resolveVisiblePage(listOf(15)))

        // Continuous page jump locates divider / first work of each stitched page
        assertEquals(1, map.firstLazyIndexForPage(1))
        assertEquals(5, map.firstLazyIndexForPage(2))
        assertEquals(10, map.firstLazyIndexForPage(3))
        assertNull(map.firstLazyIndexForPage(4))
    }
}
