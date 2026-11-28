package com.furflix.app.data.local

import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Submission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GalleryPageStoreTest {

    private fun sub(id: String) = Submission(
        id = id,
        title = "Work $id",
        thumbnailUrl = "https://t.furaffinity.net/${id}@600-1.jpg"
    )

    @Test
    fun `cached works count deduplicates across visited and preloaded warmed pages`() {
        val store = GalleryPageStore()
        val ctx = "search:fox"

        // Page 1 visited: 3 unique works
        store.putVisitedPage(
            ctx,
            GalleryPagePayload(
                page = 1,
                submissions = listOf(sub("101"), sub("102"), sub("103")),
                totalPages = 5,
                hasNext = true,
                hasPrev = false
            )
        )
        assertEquals(3, store.getCachedWorksCount(ctx))
        assertEquals(listOf(1), store.getCachedPageNumbers(ctx))

        // Page 2 preloaded, shares id "103" with page 1 and introduces "104", "105"
        store.putPreloadedPage(
            ctx,
            GalleryPagePayload(
                page = 2,
                submissions = listOf(sub("103"), sub("104"), sub("105")),
                totalPages = 5,
                hasNext = true,
                hasPrev = true
            )
        )
        // Before any thumbnail finishes warming, count stays 3 and cached pages stay [1]
        assertEquals(3, store.getCachedWorksCount(ctx))
        assertEquals(listOf(1), store.getCachedPageNumbers(ctx))

        // Warm duplicate "103" and new "104"
        store.markThumbWarmed(ctx, 2, "103")
        store.markThumbWarmed(ctx, 2, "104")
        assertEquals(4, store.getCachedWorksCount(ctx))

        // Warm remaining "105" and complete preheat
        store.markThumbWarmed(ctx, 2, "105")
        store.markPagePreheatCompleted(ctx, 2)
        assertEquals(5, store.getCachedWorksCount(ctx))
        assertEquals(listOf(1, 2), store.getCachedPageNumbers(ctx))

        // Flipping to page 2 does not zero out page 1's cached count
        store.setActivePage(ctx, 2)
        assertEquals(5, store.getCachedWorksCount(ctx))
        assertEquals(listOf(1, 2), store.getCachedPageNumbers(ctx))
    }

    @Test
    fun `context isolation resets count and preserves separate contexts`() {
        val store = GalleryPageStore()
        val ctxA = "search:fox|order=date"
        val ctxB = "search:fox|order=popularity"

        store.putVisitedPage(
            ctxA,
            GalleryPagePayload(page = 1, submissions = listOf(sub("1"), sub("2")))
        )
        store.putVisitedPage(
            ctxB,
            GalleryPagePayload(page = 1, submissions = listOf(sub("9")))
        )

        assertEquals(2, store.getCachedWorksCount(ctxA))
        assertEquals(1, store.getCachedWorksCount(ctxB))

        store.clearContext(ctxA)
        assertEquals(0, store.getCachedWorksCount(ctxA))
        assertNull(store.getPage(ctxA, 1))
        assertEquals(1, store.getCachedWorksCount(ctxB))
    }

    @Test
    fun `updateKnownTotalPages and highestCachedPageBefore support cursor jump and disk snapshot`() {
        val store = GalleryPageStore()
        val ctx = "user:exter512|favorites|nsfw=true"

        store.putVisitedPage(ctx, GalleryPagePayload(page = 1, submissions = listOf(sub("1")), hasNext = true, nextUrl = "https://www.furaffinity.net/favorites/exter512/100/next"))
        store.putPreloadedPage(ctx, GalleryPagePayload(page = 2, submissions = listOf(sub("2")), hasNext = true, nextUrl = "https://www.furaffinity.net/favorites/exter512/90/next"))
        store.markThumbWarmed(ctx, 2, "2")
        store.markPagePreheatCompleted(ctx, 2)
        store.updateKnownTotalPages(ctx, 203)

        assertEquals(203, store.getKnownTotalPages(ctx))
        assertEquals(2, store.getHighestCachedPageBefore(ctx, 5)?.page)

        val snap = store.snapshotForDisk()
        val restored = GalleryPageStore()
        restored.restoreFromDiskSnapshot(snap)
        assertEquals(203, restored.getKnownTotalPages(ctx))
        assertEquals(2, restored.getCachedWorksCount(ctx))
        assertEquals(listOf(1, 2), restored.getCachedPageNumbers(ctx))
    }
}
