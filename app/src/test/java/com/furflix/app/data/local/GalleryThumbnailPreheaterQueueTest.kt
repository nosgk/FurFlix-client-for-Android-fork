package com.furflix.app.data.local

import com.furflix.app.data.model.Submission
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class GalleryThumbnailPreheaterQueueTest {

    private fun sub(id: String, thumb: String = "https://t.furaffinity.net/${id}@600-1.jpg") = Submission(
        id = id,
        title = "Sub $id",
        thumbnailUrl = thumb,
        fullImageUrl = "https://d.furaffinity.net/art/user/123/${id}.full.png",
        thumbnailWidthOnHeightRatio = 1.5f
    )

    @Test
    fun `warmWithBoundedPool caps active concurrency at MAX_CONCURRENT_THUMBNAILS and isolates single failure`() = runBlocking {
        val items = (1..24).map { sub(it.toString()) }
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val warmedIds = ConcurrentHashMap.newKeySet<String>()
        val warmedKeys = ConcurrentHashMap.newKeySet<String>()

        val result = GalleryThumbnailPreheater.warmWithBoundedPool(
            submissions = items,
            maxConcurrent = GalleryThumbnailPreheater.MAX_CONCURRENT_THUMBNAILS,
            perItemTimeoutMs = 500L,
            warmedKeys = warmedKeys,
            keyResolver = { s ->
                GalleryThumbnailPreheater.ResolvedThumbnail(
                    dedupeKey = "${s.thumbnailUrl}|f=false",
                    url = s.thumbnailUrl,
                    widthPx = 300,
                    heightPx = 200
                )
            },
            executor = { item ->
                val cur = active.incrementAndGet()
                peak.updateAndGet { prev -> maxOf(prev, cur) }
                try {
                    delay(20)
                    if (item.url.contains("/4@")) {
                        throw IllegalStateException("simulated image failure")
                    }
                    !item.url.contains("/9@")
                } finally {
                    active.decrementAndGet()
                }
            },
            onSubmissionWarmed = { id -> warmedIds.add(id) }
        )

        val maxConc = GalleryThumbnailPreheater.MAX_CONCURRENT_THUMBNAILS
        assertTrue("Expected bounded concurrency <= $maxConc, got ${peak.get()}", peak.get() in 1..maxConc)
        assertEquals(22, warmedIds.size)
        assertEquals(2, result.failedCount)
        assertTrue("4" !in warmedIds)
        assertTrue("9" !in warmedIds)
    }

    @Test
    fun `warmWithBoundedPool skips hung thumbnails after timeout without blocking batch`() = runBlocking {
        val items = listOf(sub("1"), sub("2"), sub("3"), sub("4"))
        val warmedKeys = ConcurrentHashMap.newKeySet<String>()
        val result = GalleryThumbnailPreheater.warmWithBoundedPool(
            submissions = items,
            maxConcurrent = 2,
            perItemTimeoutMs = 60L,
            warmedKeys = warmedKeys,
            keyResolver = { s ->
                GalleryThumbnailPreheater.ResolvedThumbnail(
                    dedupeKey = "${s.thumbnailUrl}|f=false",
                    url = s.thumbnailUrl,
                    widthPx = 300,
                    heightPx = 200
                )
            },
            executor = { item ->
                if (item.url.contains("/2@")) {
                    delay(5_000L)
                }
                true
            },
            onSubmissionWarmed = {}
        )

        assertEquals(setOf("1", "3", "4"), result.warmedIds)
        assertEquals(1, result.failedCount)
    }

    @Test
    fun `warmWithBoundedPool deduplicates already warmed thumbnail keys`() = runBlocking {
        val items = listOf(sub("1"), sub("2", "https://t.furaffinity.net/1@600-1.jpg"))
        val execCount = AtomicInteger(0)
        val warmedIds = mutableListOf<String>()
        val warmedKeys = ConcurrentHashMap.newKeySet<String>().apply {
            add("https://t.furaffinity.net/1@600-1.jpg|f=false")
        }

        GalleryThumbnailPreheater.warmWithBoundedPool(
            submissions = items,
            maxConcurrent = 5,
            warmedKeys = warmedKeys,
            keyResolver = { s ->
                GalleryThumbnailPreheater.ResolvedThumbnail(
                    dedupeKey = "${s.thumbnailUrl}|f=false",
                    url = s.thumbnailUrl,
                    widthPx = 300,
                    heightPx = 200
                )
            },
            executor = {
                execCount.incrementAndGet()
                true
            },
            onSubmissionWarmed = { id -> warmedIds.add(id) }
        )

        assertEquals(0, execCount.get())
        assertEquals(listOf("1", "2"), warmedIds)
    }

    @Test
    fun `resolveThumbnailRequestSpec uses thumbnailUrl only and ignores fullImageUrl`() {
        val item = sub("555", "https://t.furaffinity.net/555@400-1.jpg")
        val spec = ThumbnailWarmingSpec(cardWidthPx = 360f, useAspectRatio = true)
        val resolved = GalleryThumbnailPreheater.resolveThumbnailRequestSpec(item, spec)
        requireNotNull(resolved)
        val (url, widthPx, heightPx) = resolved
        assertTrue(url.startsWith("https://t.furaffinity.net/"))
        assertTrue(!url.contains("d.furaffinity.net"))
        assertEquals(360, widthPx)
        assertEquals(240, heightPx)
    }
}
