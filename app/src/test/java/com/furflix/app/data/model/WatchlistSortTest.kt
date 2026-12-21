package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchlistSortTest {

    private val users = listOf(
        WatchlistUser(username = "alpha", displayName = "Alpha"),
        WatchlistUser(username = "Beta", displayName = "Beta"),
        WatchlistUser(username = "gamma", displayName = "Gamma"),
        WatchlistUser(username = "delta", displayName = "Delta")
    )

    @Test
    fun `default sort preserves original site order`() {
        val lastViewed = mapOf("delta" to 3000L, "beta" to 5000L)
        val sorted = WatchlistSortLogic.sort(users, WatchlistSortMode.DEFAULT, lastViewed)
        assertEquals(listOf("alpha", "Beta", "gamma", "delta"), sorted.map { it.username })
    }

    @Test
    fun `recently viewed sort orders visited users descending and preserves order for unvisited`() {
        val lastViewed = mapOf("delta" to 3000L, "beta" to 5000L)
        val sorted = WatchlistSortLogic.sort(users, WatchlistSortMode.RECENTLY_VIEWED, lastViewed)
        assertEquals(listOf("Beta", "delta", "alpha", "gamma"), sorted.map { it.username })
    }

    @Test
    fun `exact profile count prevents misleading 1000 plus badge`() {
        assertEquals("1342", WatchlistSortLogic.formatCountBadge(loadedCount = 1000, hasMore = true, exactProfileCount = 1342))
        assertEquals("1250", WatchlistSortLogic.formatCountBadge(loadedCount = 1250, hasMore = false, exactProfileCount = 1200))
        assertEquals("200+", WatchlistSortLogic.formatCountBadge(loadedCount = 200, hasMore = true, exactProfileCount = null))
        assertEquals("48", WatchlistSortLogic.formatCountBadge(loadedCount = 48, hasMore = false, exactProfileCount = null))
    }
}
