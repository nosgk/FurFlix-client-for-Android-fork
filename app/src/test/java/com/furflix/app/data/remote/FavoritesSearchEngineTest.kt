package com.furflix.app.data.remote

import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Submission
import com.furflix.app.ui.components.SubmissionFilterState
import com.furflix.app.ui.components.SubmissionTypeGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesSearchEngineTest {

    private fun sub(id: String, title: String, author: String, username: String = author.lowercase(), type: String = "Image") =
        Submission(
            id = id,
            title = title,
            author = author,
            authorUsername = username,
            fileType = type
        )

    private suspend fun awaitIdle(engine: FavoritesSearchEngine) {
        repeat(100) {
            if (!engine.state.value.isScanning) return
            delay(10)
        }
    }

    @Test
    fun `traverses across cursor pages and reuses cached pages on subsequent query`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 10)
            var fetchCount = 0
            val pages = mapOf(
                null to GalleryPagePayload(
                    page = 1,
                    submissions = listOf(sub("1", "Red Fox", "Alice")),
                    hasNext = true,
                    nextUrl = "https://www.furaffinity.net/favorites/me/100/next"
                ),
                "https://www.furaffinity.net/favorites/me/100/next" to GalleryPagePayload(
                    page = 2,
                    submissions = listOf(sub("2", "Blue Wolf", "Bob")),
                    hasNext = true,
                    nextUrl = "https://www.furaffinity.net/favorites/me/200/next"
                ),
                "https://www.furaffinity.net/favorites/me/200/next" to GalleryPagePayload(
                    page = 3,
                    submissions = listOf(sub("3", "Starry Dragon", "Zyyphelze", type = "Music")),
                    hasNext = false,
                    nextUrl = null
                )
            )
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { _, cursor ->
                fetchCount++
                pages[cursor] ?: GalleryPagePayload(page = 1, submissions = emptyList(), hasNext = false)
            }

            engine.updateFilter(
                contextKey = "fav:me:nsfw=1",
                filter = SubmissionFilterState(query = "zyyphelze dragon"),
                debounceMs = 0L,
                fetcher = fetcher
            )
            awaitIdle(engine)

            val s1 = engine.state.value
            assertTrue(s1.active)
            assertFalse(s1.isScanning)
            assertFalse(s1.hasMorePages)
            assertEquals(3, s1.scannedPages)
            assertEquals(3, s1.scannedItems)
            assertEquals(listOf("3"), s1.matches.map { it.id })
            assertEquals(3, fetchCount)

            // 二次改词直接命中内存缓存，零额外网络请求
            engine.updateFilter(
                contextKey = "fav:me:nsfw=1",
                filter = SubmissionFilterState(query = "wolf"),
                debounceMs = 0L,
                fetcher = fetcher
            )
            val s2 = engine.state.value
            assertEquals(listOf("2"), s2.matches.map { it.id })
            assertEquals(3, fetchCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `seedFirstPage avoids refetching page 1 and batch cap supports continueScan`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 1)
            engine.seedFirstPage(
                contextKey = "fav:me",
                payload = GalleryPagePayload(
                    page = 1,
                    submissions = listOf(sub("1", "Page 1 Art", "A")),
                    hasNext = true,
                    nextUrl = "/favorites/me/1/next"
                )
            )
            val fetchedCursors = mutableListOf<String?>()
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, cursor ->
                fetchedCursors.add(cursor)
                when (cursor) {
                    "/favorites/me/1/next" -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("2", "Page 2 Song", "B", type = "Music")),
                        hasNext = true,
                        nextUrl = "/favorites/me/2/next"
                    )
                    "/favorites/me/2/next" -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("3", "Page 3 Song", "C", type = "Music")),
                        hasNext = false,
                        nextUrl = null
                    )
                    else -> GalleryPagePayload(page = page, submissions = emptyList(), hasNext = false)
                }
            }

            engine.updateFilter(
                contextKey = "fav:me",
                filter = SubmissionFilterState(type = SubmissionTypeGroup.MUSIC),
                debounceMs = 0L,
                fetcher = fetcher
            )
            awaitIdle(engine)

            assertEquals(listOf("/favorites/me/1/next"), fetchedCursors)
            assertEquals(2, engine.state.value.scannedPages)
            assertTrue(engine.state.value.hasMorePages)
            assertEquals(listOf("2"), engine.state.value.matches.map { it.id })

            engine.continueScan()
            awaitIdle(engine)

            assertEquals(3, engine.state.value.scannedPages)
            assertFalse(engine.state.value.hasMorePages)
            assertEquals(listOf("2", "3"), engine.state.value.matches.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `error mid-scan preserves matches and retryScan resumes exact cursor`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 5)
            var failOnce = true
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, cursor ->
                when (cursor) {
                    null -> GalleryPagePayload(
                        page = 1,
                        submissions = listOf(sub("1", "Wolf One", "A")),
                        hasNext = true,
                        nextUrl = "/favorites/me/1/next"
                    )
                    "/favorites/me/1/next" -> {
                        if (failOnce) {
                            failOnce = false
                            throw RuntimeException("Temporary network error")
                        }
                        GalleryPagePayload(
                            page = page,
                            submissions = listOf(sub("2", "Wolf Two", "B")),
                            hasNext = false,
                            nextUrl = null
                        )
                    }
                    else -> GalleryPagePayload(page = page, submissions = emptyList(), hasNext = false)
                }
            }

            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            awaitIdle(engine)

            assertNotNull(engine.state.value.error)
            assertEquals(listOf("1"), engine.state.value.matches.map { it.id })
            assertTrue(engine.state.value.hasMorePages)

            engine.retryScan()
            awaitIdle(engine)

            assertNull(engine.state.value.error)
            assertEquals(listOf("1", "2"), engine.state.value.matches.map { it.id })
            assertFalse(engine.state.value.hasMorePages)
        } finally {
            scope.cancel()
        }
    }
}
