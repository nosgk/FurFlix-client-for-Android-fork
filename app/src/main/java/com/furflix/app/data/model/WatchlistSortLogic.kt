package com.furflix.app.data.model

/**
 * Sorting options for the user's Following / Followers watchlist views.
 */
enum class WatchlistSortMode(val id: String) {
    /** Default FurAffinity watchlist order (chronological / site order). */
    DEFAULT("default"),
    /** Recently viewed artists first (descending by last visit timestamp), unvisited follow in default order. */
    RECENTLY_VIEWED("recently_viewed");

    companion object {
        fun fromId(raw: String?): WatchlistSortMode = when (raw?.trim()?.lowercase()) {
            "recently_viewed", "recent" -> RECENTLY_VIEWED
            else -> DEFAULT
        }
    }
}

object WatchlistSortLogic {

    /**
     * Sorts [users] according to [mode] using [lastViewedMap] (lowercase username -> epochMs).
     * Pure Kotlin so it is directly covered by JVM unit tests.
     */
    fun sort(
        users: List<WatchlistUser>,
        mode: WatchlistSortMode,
        lastViewedMap: Map<String, Long>
    ): List<WatchlistUser> {
        if (mode == WatchlistSortMode.DEFAULT || users.size <= 1 || lastViewedMap.isEmpty()) {
            return users
        }
        val indexed = users.mapIndexed { idx, user ->
            val key = user.username.trim().lowercase()
            val visitedAt = lastViewedMap[key] ?: 0L
            Triple(user, visitedAt, idx)
        }
        return indexed
            .sortedWith(
                compareByDescending<Triple<WatchlistUser, Long, Int>> { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }
    }

    /**
     * Formats an exact watchlist count using the profile total when available, never collapsing
     * to a vague `"1000+"` when the exact total is known.
     */
    fun formatCountBadge(
        loadedCount: Int,
        hasMore: Boolean,
        exactProfileCount: Int?
    ): String {
        val exact = exactProfileCount?.takeIf { it >= 0 }
        if (exact != null) {
            return maxOf(exact, loadedCount).toString()
        }
        return if (hasMore) "$loadedCount+" else loadedCount.toString()
    }
}
