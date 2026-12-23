package com.furflix.app.data.model

/**
 * Entry rendered in a gallery Lazy container when continuous paging ("连页") may
 * stitch multiple pages separated by stylish full-span page dividers.
 */
sealed interface GalleryFeedEntry {
    val key: String

    data class PageDivider(val fromPage: Int, val toPage: Int) : GalleryFeedEntry {
        override val key: String get() = "page_divider_${fromPage}_$toPage"
    }

    data class Work(
        val submission: Submission,
        val page: Int,
        val submissionIndex: Int
    ) : GalleryFeedEntry {
        override val key: String get() = submission.id
    }
}

/**
 * Bidirectional index map between Lazy container item indices (including optional header items
 * and inter-page dividers) and logical submission indices + real-time page numbers.
 *
 * Pure Kotlin (no Android/Compose dependencies) for deterministic JVM unit testing.
 */
class GalleryLayoutIndexMap private constructor(
    val headerOffset: Int,
    val entries: List<GalleryFeedEntry>,
    private val entryToSubIdx: IntArray,
    private val entryToPage: IntArray,
    private val subToLazyIdx: IntArray
) {
    val totalFeedEntries: Int get() = entries.size
    val hasDividers: Boolean get() = entries.size > subToLazyIdx.size

    /** Maps a Lazy container item index to its logical submission index, or null for headers/dividers/footer. */
    fun lazyIndexToSubmissionIndex(lazyIndex: Int): Int? {
        val entryIdx = lazyIndex - headerOffset
        if (entryIdx !in entryToSubIdx.indices) return null
        val sub = entryToSubIdx[entryIdx]
        return if (sub >= 0) sub else null
    }

    /** Maps a logical submission index to its Lazy container item index. */
    fun submissionIndexToLazyIndex(submissionIndex: Int): Int {
        if (subToLazyIdx.isEmpty()) return headerOffset + submissionIndex.coerceAtLeast(0)
        if (submissionIndex in subToLazyIdx.indices) return subToLazyIdx[submissionIndex]
        return headerOffset + entries.size
    }

    /** Returns the page number owning the given Lazy container item index, or null for headers/footer. */
    fun pageForLazyIndex(lazyIndex: Int): Int? {
        val entryIdx = lazyIndex - headerOffset
        if (entryIdx !in entryToPage.indices) return null
        val p = entryToPage[entryIdx]
        return if (p > 0) p else null
    }

    /**
     * Returns the first Lazy container index belonging to [targetPage] (including its leading
     * [GalleryFeedEntry.PageDivider] when present), or null if [targetPage] is not in this feed.
     */
    fun firstLazyIndexForPage(targetPage: Int): Int? {
        if (targetPage <= 0 || entryToPage.isEmpty()) return null
        for (i in entryToPage.indices) {
            if (entryToPage[i] == targetPage) {
                return headerOffset + i
            }
        }
        return null
    }

    /**
     * Resolves the real-time page number currently in focus from visible Lazy container indices.
     * Uses the upper-third anchor item among visible page-owned entries so the indicator flips
     * naturally both when scrolling down across a divider and when scrolling back up.
     */
    fun resolveVisiblePage(visibleLazyIndices: List<Int>): Int? {
        if (visibleLazyIndices.isEmpty() || entryToPage.isEmpty()) return null
        val sorted = if (visibleLazyIndices.size <= 1) visibleLazyIndices else visibleLazyIndices.sorted()
        val visiblePages = ArrayList<Int>(sorted.size)
        for (lazyIdx in sorted) {
            val page = pageForLazyIndex(lazyIdx)
            if (page != null) visiblePages.add(page)
        }
        if (visiblePages.isEmpty()) {
            // Only header or footer visible: clamp to first or last page respectively
            val firstIdx = sorted.first()
            return if (firstIdx < headerOffset) {
                entryToPage.firstOrNull { it > 0 }
            } else {
                entryToPage.lastOrNull { it > 0 }
            }
        }
        val anchorPos = (visiblePages.size / 3).coerceIn(0, visiblePages.lastIndex)
        return visiblePages[anchorPos]
    }

    companion object {
        fun build(
            submissions: List<Submission>,
            pageRanges: List<GalleryPageRange>,
            defaultPage: Int = 1,
            headerOffset: Int = 0
        ): GalleryLayoutIndexMap {
            val safeHeader = headerOffset.coerceAtLeast(0)
            val safeDefaultPage = defaultPage.coerceAtLeast(1)
            val subCount = submissions.size
            if (subCount == 0) {
                return GalleryLayoutIndexMap(
                    headerOffset = safeHeader,
                    entries = emptyList(),
                    entryToSubIdx = IntArray(0),
                    entryToPage = IntArray(0),
                    subToLazyIdx = IntArray(0)
                )
            }

            // Normalize valid non-empty sequential ranges within submissions bounds
            val normalizedRanges = buildList {
                var cursor = 0
                for (r in pageRanges) {
                    if (r.count <= 0 || cursor >= subCount) continue
                    val start = r.startIndex.coerceIn(cursor, subCount)
                    val end = (start + r.count).coerceIn(start, subCount)
                    if (end > start) {
                        add(GalleryPageRange(r.page.coerceAtLeast(1), start, end - start))
                        cursor = end
                    }
                }
                if (isEmpty()) {
                    add(GalleryPageRange(safeDefaultPage, 0, subCount))
                } else if (cursor < subCount) {
                    val last = removeAt(lastIndex)
                    add(last.copy(count = subCount - last.startIndex))
                }
            }

            val entries = ArrayList<GalleryFeedEntry>(subCount + (normalizedRanges.size - 1).coerceAtLeast(0))
            val subToLazy = IntArray(subCount)

            var prevPage: Int? = null
            for (range in normalizedRanges) {
                if (prevPage != null && range.page != prevPage) {
                    entries.add(GalleryFeedEntry.PageDivider(fromPage = prevPage, toPage = range.page))
                }
                for (subIdx in range.startIndex until range.endExclusive) {
                    val lazyIdx = safeHeader + entries.size
                    subToLazy[subIdx] = lazyIdx
                    entries.add(
                        GalleryFeedEntry.Work(
                            submission = submissions[subIdx],
                            page = range.page,
                            submissionIndex = subIdx
                        )
                    )
                }
                prevPage = range.page
            }

            val entryToSub = IntArray(entries.size) { i ->
                when (val e = entries[i]) {
                    is GalleryFeedEntry.Work -> e.submissionIndex
                    is GalleryFeedEntry.PageDivider -> -1
                }
            }
            val entryToPage = IntArray(entries.size) { i ->
                when (val e = entries[i]) {
                    is GalleryFeedEntry.Work -> e.page
                    is GalleryFeedEntry.PageDivider -> e.toPage
                }
            }

            return GalleryLayoutIndexMap(
                headerOffset = safeHeader,
                entries = entries,
                entryToSubIdx = entryToSub,
                entryToPage = entryToPage,
                subToLazyIdx = subToLazy
            )
        }
    }
}
