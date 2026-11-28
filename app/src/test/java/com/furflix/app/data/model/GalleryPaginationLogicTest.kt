package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalleryPaginationLogicTest {

    @Test
    fun `clampJumpPage enforces bounds and handles unknown total`() {
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(null, 10))
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(0, 10))
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(-7, 10))
        assertEquals(10, GalleryPaginationLogic.clampJumpPage(99, 10))
        assertEquals(5, GalleryPaginationLogic.clampJumpPage(5, 10))
        assertEquals(42, GalleryPaginationLogic.clampJumpPage(42, null))
        assertEquals(1, GalleryPaginationLogic.clampJumpPage(0, null))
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
                cachedPages = setOf(1, 2, 3),
                totalPages = null
            )
        )

        assertEquals(
            listOf(4, 6, 7),
            GalleryPaginationLogic.computeNextPreloadPages(
                currentPage = 1,
                count = 3,
                cachedPages = setOf(1, 2, 3, 5),
                totalPages = null
            )
        )
    }

    @Test
    fun `computeNextPreloadPages stops at totalPages and returns empty when already cached to end`() {
        assertEquals(
            listOf(70),
            GalleryPaginationLogic.computeNextPreloadPages(
                currentPage = 68,
                count = 3,
                cachedPages = setOf(68, 69),
                totalPages = 70
            )
        )

        assertEquals(
            emptyList<Int>(),
            GalleryPaginationLogic.computeNextPreloadPages(
                currentPage = 69,
                count = 3,
                cachedPages = setOf(69, 70),
                totalPages = 70
            )
        )
    }

    @Test
    fun `computeCappedTotalPages obeys FA search 5000 match ceiling`() {
        assertEquals(
            70,
            GalleryPaginationLogic.computeCappedTotalPages(totalResults = 12_346L, perPage = 72)
        )
        assertEquals(
            5,
            GalleryPaginationLogic.computeCappedTotalPages(totalResults = 100L, perPage = 24)
        )
        assertEquals(
            1,
            GalleryPaginationLogic.computeCappedTotalPages(totalResults = 0L, perPage = 72)
        )
        assertNull(
            GalleryPaginationLogic.computeCappedTotalPages(totalResults = null, perPage = 72)
        )
    }

    @Test
    fun `formatCachedPageRanges collapses contiguous runs`() {
        assertEquals("", GalleryPaginationLogic.formatCachedPageRanges(emptyList()))
        assertEquals("1", GalleryPaginationLogic.formatCachedPageRanges(listOf(1)))
        assertEquals("1–4", GalleryPaginationLogic.formatCachedPageRanges(listOf(4, 2, 1, 3, 2)))
        assertEquals("1–3, 5, 7–8", GalleryPaginationLogic.formatCachedPageRanges(listOf(1, 2, 3, 5, 7, 8)))
    }

    @Test
    fun `computePageCount derives exact pages from submission counts`() {
        assertNull(GalleryPaginationLogic.computePageCount(null, 72))
        assertNull(GalleryPaginationLogic.computePageCount(0, 72))
        assertEquals(1, GalleryPaginationLogic.computePageCount(72, 72))
        assertEquals(2, GalleryPaginationLogic.computePageCount(73, 72))
        assertEquals(203, GalleryPaginationLogic.computePageCount(14555, 72))
    }
}
