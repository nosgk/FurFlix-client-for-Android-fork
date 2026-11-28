package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryPaginationLogicTest {

    @Test
    fun `clampJumpPage enforces positive lower bound`() {
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(null))
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(0))
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(-7))
        assertEquals(5, GalleryPaginationLogic.clampJumpPage(5))
        assertEquals(42, GalleryPaginationLogic.clampJumpPage(42))
    }

    @Test
    fun `clampPreloadPageCount keeps user choice within 1 to 20`() {
        assertEquals(1, GalleryPaginationLogic.clampPreloadPageCount(0))
        assertEquals(1, GalleryPaginationLogic.clampPreloadPageCount(-3))
        assertEquals(3, GalleryPaginationLogic.clampPreloadPageCount(3))
        assertEquals(20, GalleryPaginationLogic.clampPreloadPageCount(99))
    }

    @Test
    fun `computeNextPreloadPages skips contiguous cached pages and non contiguous cached pages`() {
        assertEquals(
            listOf(4, 5, 6),
            GalleryPaginationLogic.computeNextPreloadPages(
                currentPage = 1,
                count = 3,
                cachedPages = setOf(1, 2, 3)
            )
        )

        assertEquals(
            listOf(4, 6, 7),
            GalleryPaginationLogic.computeNextPreloadPages(
                currentPage = 1,
                count = 3,
                cachedPages = setOf(1, 2, 3, 5)
            )
        )
    }

    @Test
    fun `formatCachedPageRanges collapses contiguous runs`() {
        assertEquals("", GalleryPaginationLogic.formatCachedPageRanges(emptyList()))
        assertEquals("1", GalleryPaginationLogic.formatCachedPageRanges(listOf(1)))
        assertEquals("1–4", GalleryPaginationLogic.formatCachedPageRanges(listOf(4, 2, 1, 3, 2)))
        assertEquals("1–3, 5, 7–8", GalleryPaginationLogic.formatCachedPageRanges(listOf(1, 2, 3, 5, 7, 8)))
    }
}
