package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `page fetch is extended only while CF flight is still active`() {
        val pageMs = 15_000L
        val overhead = 75_000L
        // 2026-12 模拟器实测：15s 超时时 CF 飞行仍在跑（过盾 16s）→ 必须续期
        assertTrue(
            GalleryPaginationLogic.shouldExtendFetchForCf(
                cfInProgress = true,
                elapsedMs = pageMs,
                pageTimeoutMs = pageMs,
                overheadWindowMs = overhead
            )
        )
        // 过盾结束后超时：正常超时，不再续期（否则慢网络会无限挂起）
        assertFalse(
            GalleryPaginationLogic.shouldExtendFetchForCf(
                cfInProgress = false,
                elapsedMs = pageMs,
                pageTimeoutMs = pageMs,
                overheadWindowMs = overhead
            )
        )
        // 超出总预算（15s + 75s = 90s）→ 不续期，让错误卡可达
        assertFalse(
            GalleryPaginationLogic.shouldExtendFetchForCf(
                cfInProgress = true,
                elapsedMs = pageMs + overhead,
                pageTimeoutMs = pageMs,
                overheadWindowMs = overhead
            )
        )
        assertTrue(
            GalleryPaginationLogic.shouldExtendFetchForCf(
                cfInProgress = true,
                elapsedMs = pageMs + overhead - 1,
                pageTimeoutMs = pageMs,
                overheadWindowMs = overhead
            )
        )
    }
}
