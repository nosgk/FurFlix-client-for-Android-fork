package com.furflix.app.data.local

import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Submission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryPageStoreShiftTest {

    private fun sub(id: String) = Submission(
        id = id,
        title = "Item $id",
        thumbnailUrl = "https://t.furaffinity.net/${id}@600-1.jpg"
    )

    @Test
    fun `prependFreshPageAndShift moves existing page n to n+1 and inserts new page 1`() {
        val store = GalleryPageStore()
        val ctx = "browse:for_you|nsfw=true"

        store.putVisitedPage(
            ctx,
            GalleryPagePayload(
                page = 1,
                submissions = listOf(sub("101"), sub("102")),
                hasNext = true,
                hasPrev = false
            )
        )
        store.putVisitedPage(
            ctx,
            GalleryPagePayload(
                page = 2,
                submissions = listOf(sub("201"), sub("202")),
                hasNext = false,
                hasPrev = true
            )
        )

        val fresh = store.prependFreshPageAndShift(
            ctx,
            GalleryPagePayload(
                page = 1,
                submissions = listOf(sub("301"), sub("302")),
                hasNext = false,
                hasPrev = false
            )
        )

        assertEquals(1, fresh.page)
        assertTrue(fresh.hasNext)
        assertEquals(listOf("301", "302"), store.getPage(ctx, 1)?.submissions?.map { it.id })
        assertEquals(listOf("101", "102"), store.getPage(ctx, 2)?.submissions?.map { it.id })
        assertEquals(listOf("201", "202"), store.getPage(ctx, 3)?.submissions?.map { it.id })
        assertEquals(true, store.getPage(ctx, 2)?.hasPrev)
        assertEquals(true, store.getPage(ctx, 2)?.hasNext)
        assertEquals(true, store.getPage(ctx, 3)?.hasPrev)
        assertEquals(setOf("101", "102", "201", "202", "301", "302"), store.getAllSubmissionIds(ctx))
    }
}
