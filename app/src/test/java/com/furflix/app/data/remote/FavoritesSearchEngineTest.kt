package com.furflix.app.data.remote

import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Submission
import com.furflix.app.ui.components.SubmissionFilterState
import com.furflix.app.ui.components.SubmissionTypeGroup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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

    @Test
    fun `empty page with a next cursor continues scanning`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 10)
            val fetchedCursors = mutableListOf<String?>()
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, cursor ->
                fetchedCursors.add(cursor)
                when (cursor) {
                    null -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("1", "Wolf One", "A")),
                        hasNext = true,
                        nextUrl = "/favorites/me/1/next"
                    )
                    "/favorites/me/1/next" -> GalleryPagePayload(
                        page = page,
                        submissions = emptyList(), // e.g. all filtered out by local filters
                        hasNext = true,
                        nextUrl = "/favorites/me/2/next"
                    )
                    "/favorites/me/2/next" -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("3", "Wolf Three", "C")),
                        hasNext = false,
                        nextUrl = null
                    )
                    else -> error("unexpected cursor $cursor")
                }
            }

            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            awaitIdle(engine)

            assertEquals(listOf(null, "/favorites/me/1/next", "/favorites/me/2/next"), fetchedCursors)
            assertEquals(3, engine.state.value.scannedPages)
            assertEquals(listOf("1", "3"), engine.state.value.matches.map { it.id })
            assertFalse(engine.state.value.hasMorePages)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `repeated cursor on empty page stops without refetch`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 10)
            var fetches = 0
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, _ ->
                fetches++
                GalleryPagePayload(
                    page = page,
                    submissions = emptyList(),
                    hasNext = true,
                    nextUrl = "/favorites/me/loop"
                )
            }

            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            awaitIdle(engine)

            // Page 1 points at a cursor; page 2 serves it and points back to it.
            // Since it is already visited, page 3 must not be fetched.
            assertEquals(2, fetches)
            assertFalse(engine.state.value.hasMorePages)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `cancelling during page pacing leaves the cursor available for resume`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            var paceCalls = 0
            val paceEntered = CompletableDeferred<Unit>()
            val engine = FavoritesSearchEngine(
                scope = scope,
                delayBetweenPagesMs = 1L,
                pagesPerBatch = 10,
                paceBetweenPages = {
                    paceCalls++
                    if (paceCalls == 1) {
                        paceEntered.complete(Unit)
                        awaitCancellation()
                    }
                }
            )
            val cursors = mutableListOf<String?>()
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, cursor ->
                cursors.add(cursor)
                when (cursor) {
                    null -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("1", "Wolf One", "A")),
                        hasNext = true,
                        nextUrl = "/favorites/me/1/next"
                    )
                    "/favorites/me/1/next" -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("2", "Wolf Two", "B")),
                        hasNext = false,
                        nextUrl = null
                    )
                    else -> error("unexpected cursor $cursor")
                }
            }

            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            withTimeout(5_000) { paceEntered.await() }
            engine.stopScan()

            assertFalse(engine.state.value.isScanning)
            assertTrue(engine.state.value.hasMorePages)
            assertEquals(listOf("1"), engine.state.value.matches.map { it.id })

            engine.continueScan()
            awaitIdle(engine)

            assertEquals(listOf(null, "/favorites/me/1/next"), cursors)
            assertEquals(listOf("1", "2"), engine.state.value.matches.map { it.id })
            assertFalse(engine.state.value.hasMorePages)
            assertNull(engine.state.value.error)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `fetcher internal cancellation stops scanning and allows retry`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 5)
            var failOnce = true
            val cursors = mutableListOf<String?>()
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, cursor ->
                cursors.add(cursor)
                when (cursor) {
                    null -> GalleryPagePayload(
                        page = page,
                        submissions = listOf(sub("1", "Wolf One", "A")),
                        hasNext = true,
                        nextUrl = "/favorites/me/1/next"
                    )
                    "/favorites/me/1/next" -> {
                        if (failOnce) {
                            failOnce = false
                            withTimeout(1L) { delay(10_000L) }
                        }
                        GalleryPagePayload(
                            page = page,
                            submissions = listOf(sub("2", "Wolf Two", "B")),
                            hasNext = false,
                            nextUrl = null
                        )
                    }
                    else -> error("unexpected cursor $cursor")
                }
            }

            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            awaitIdle(engine)

            assertFalse("internal CancellationException must not leave isScanning stuck", engine.state.value.isScanning)
            assertNotNull(engine.state.value.error)
            assertEquals(listOf("1"), engine.state.value.matches.map { it.id })
            assertTrue(engine.state.value.hasMorePages)

            engine.retryScan()
            awaitIdle(engine)
            assertEquals(listOf(null, "/favorites/me/1/next", "/favorites/me/1/next"), cursors)
            assertEquals(listOf("1", "2"), engine.state.value.matches.map { it.id })
            assertNull(engine.state.value.error)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `stale page returned after context switch is not appended to new context`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val releaseA = CompletableDeferred<Unit>()
            val startedA = CompletableDeferred<Unit>()
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 5)
            val fetcherA: suspend (Int, String?) -> GalleryPagePayload = { page, _ ->
                startedA.complete(Unit)
                withContext(NonCancellable) { releaseA.await() } // non-cooperative fetch
                GalleryPagePayload(
                    page = page,
                    submissions = listOf(sub("A1", "Wolf A", "A")),
                    hasNext = true,
                    nextUrl = "/favorites/a/next"
                )
            }
            engine.updateFilter("fav:a", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcherA)
            withTimeout(5_000) { startedA.await() }

            engine.seedFirstPage(
                "fav:b",
                GalleryPagePayload(
                    page = 1,
                    submissions = listOf(sub("B1", "Wolf B", "B")),
                    hasNext = false,
                    nextUrl = null
                )
            )
            releaseA.complete(Unit)
            awaitIdle(engine)

            assertFalse(engine.state.value.isScanning)
            assertEquals(1, engine.state.value.scannedPages)
            assertEquals(listOf("B1"), engine.state.value.matches.map { it.id })
            assertFalse("stale A page cursor must not leak into B", engine.state.value.hasMorePages)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `clearing filter while a page is in flight keeps search inactive`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val release = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 5)
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, _ ->
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                GalleryPagePayload(page = page, submissions = listOf(sub("1", "Wolf", "A")), hasNext = false)
            }
            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            withTimeout(5_000) { started.await() }
            engine.updateFilter("fav:me", SubmissionFilterState(query = ""), debounceMs = 0L, fetcher = fetcher)
            release.complete(Unit)
            awaitIdle(engine)

            assertFalse("empty filter must keep search inactive", engine.state.value.active)
            assertFalse(engine.state.value.isScanning)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `seedFirstPage arriving while first-page scan is in flight does not merge snapshots`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val engine = FavoritesSearchEngine(scope, delayBetweenPagesMs = 0L, pagesPerBatch = 5)
            val fetcher: suspend (Int, String?) -> GalleryPagePayload = { page, _ ->
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                GalleryPagePayload(
                    page = page,
                    submissions = listOf(sub("S1", "Scan Wolf", "A")),
                    hasNext = true,
                    nextUrl = "/favorites/me/scan-next"
                )
            }
            engine.updateFilter("fav:me", SubmissionFilterState(query = "wolf"), debounceMs = 0L, fetcher = fetcher)
            withTimeout(5_000) { started.await() }

            // A different first-page snapshot arrives (e.g. from the normal gallery loader)
            // while the scan's page 1 is still suspended.
            engine.seedFirstPage(
                "fav:me",
                GalleryPagePayload(
                    page = 1,
                    submissions = listOf(sub("G1", "Gallery Wolf", "B")),
                    hasNext = true,
                    nextUrl = "/favorites/me/gallery-next"
                )
            )
            release.complete(Unit)
            awaitIdle(engine)

            // Exactly one page-1 snapshot must win; IDs from the other must not be merged in.
            val ids = engine.state.value.matches.map { it.id }
            assertEquals("first-page snapshots must not be merged", 1, ids.size)
            assertTrue("winner must be one of the two snapshots", ids.single() in setOf("S1", "G1"))
            assertEquals(1, engine.state.value.scannedPages)
        } finally {
            scope.cancel()
        }
    }
}
