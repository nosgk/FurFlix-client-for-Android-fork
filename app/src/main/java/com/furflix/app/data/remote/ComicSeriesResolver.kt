package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.ComicSeriesParser
import com.furflix.app.data.model.SearchFilters
import com.furflix.app.data.model.Submission
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class ComicSeriesResolveState(
    val seriesTitle: String = "",
    val author: String = "",
    val pages: List<Submission> = emptyList(),
    val isResolving: Boolean = true,
    val resolvedFromLinks: Boolean = false,
    val resolvedFromSearch: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Progressive, FurAffinity-polite series/comic assembler powering [ComicWaterfallReaderScreen].
 *
 * Resolution pipeline:
 * 1. Immediately emits the starting submission so the reader renders without waiting.
 * 2. **Description Link Chain** (e.g. `<<< PREV | FIRST | NEXT >>>` as in #57724812 & #67130181):
 *    walks `PREV` backward (to `FIRST`) and `NEXT` forward with cycle detection & cache reuse.
 * 3. **Folder + FA Title Search** (crucial when the author omits prev/next links in the description,
 *    e.g. `What A Birthday Boy Wants- | Part 24` #67370075):
 *    - Checks any series-matching FA gallery folder (up to 48 pages per single request);
 *    - Calls FA search with `@lower <author> <seriesTitle>` (date ascending, 72/page), with
 *      title-only fallback filtered by author;
 *    - Merges any already-loaded author gallery items, filters strictly by author + normalized
 *      series title, and sorts in ascending reading order (`Chapter -> Part -> Page -> postId`).
 */
class ComicSeriesResolver(
    private val repository: FurRepository
) {
    fun resolveSeries(
        startPostId: String,
        cachedLookup: (String) -> Submission? = { null },
        onSubmissionFetched: (Submission) -> Unit = {},
        authorFeedSeed: List<Submission> = emptyList()
    ): Flow<ComicSeriesResolveState> = flow {
        val seedSub = cachedLookup(startPostId) ?: runCatching {
            repository.getSubmission(startPostId)
        }.getOrNull()?.also(onSubmissionFetched)

        if (seedSub == null) {
            emit(ComicSeriesResolveState(isResolving = false, errorMessage = "Unable to load submission"))
            return@flow
        }

        val hint = ComicSeriesParser.detectSeriesHint(seedSub, authorFeedSeed)
        val seriesTitle = hint?.displayTitle?.ifBlank { seedSub.title } ?: seedSub.title
        val authorName = seedSub.author.ifBlank { seedSub.authorUsername }
        val authorSlug = seedSub.authorUsername.ifBlank { seedSub.author }

        emit(
            ComicSeriesResolveState(
                seriesTitle = seriesTitle,
                author = authorName,
                pages = listOf(seedSub),
                isResolving = true
            )
        )

        val chainPages = ArrayList<Submission>()
        var usedLinks = false
        var usedSearch = false

        // ── Strategy 1: Description link chain walk (PREV ← current → NEXT) ────────────
        val initialLinks = ComicSeriesParser.extractDescriptionNavLinks(seedSub.description, seedSub.id)
        if (initialLinks.hasChainLinks) {
            usedLinks = true
            val visited = HashSet<String>().apply { add(seedSub.id) }

            // Walk backward via PREV
            val backward = ArrayDeque<Submission>()
            var prevTarget = initialLinks.prevId
            var stepsBack = 0
            while (prevTarget != null && stepsBack < MAX_CHAIN_HALF_STEPS && visited.add(prevTarget)) {
                val sub = fetchSubPolite(prevTarget, cachedLookup, onSubmissionFetched) ?: break
                backward.addFirst(sub)
                stepsBack++
                val currentOrdered = backward.toList() + seedSub
                emit(
                    ComicSeriesResolveState(
                        seriesTitle = seriesTitle,
                        author = authorName,
                        pages = currentOrdered,
                        isResolving = true,
                        resolvedFromLinks = true
                    )
                )
                val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                if (initialLinks.firstId != null && sub.id == initialLinks.firstId) break
                prevTarget = links.prevId
            }

            // If FIRST was declared and we hit step cap before reaching it, prepend FIRST
            val firstId = initialLinks.firstId
            if (firstId != null && visited.add(firstId)) {
                fetchSubPolite(firstId, cachedLookup, onSubmissionFetched)?.let { firstSub ->
                    backward.addFirst(firstSub)
                }
            }

            // Walk forward via NEXT
            val forward = ArrayList<Submission>()
            var nextTarget = initialLinks.nextId
            var stepsFwd = 0
            while (nextTarget != null && stepsFwd < MAX_CHAIN_HALF_STEPS && visited.add(nextTarget)) {
                val sub = fetchSubPolite(nextTarget, cachedLookup, onSubmissionFetched) ?: break
                forward.add(sub)
                stepsFwd++
                val currentOrdered = backward.toList() + seedSub + forward
                emit(
                    ComicSeriesResolveState(
                        seriesTitle = seriesTitle,
                        author = authorName,
                        pages = currentOrdered,
                        isResolving = true,
                        resolvedFromLinks = true
                    )
                )
                val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                nextTarget = links.nextId
            }

            chainPages.addAll(backward)
            chainPages.add(seedSub)
            chainPages.addAll(forward)
        } else if (initialLinks.numberedLinks.size >= 2) {
            // Explicit numbered TOC links in description
            usedLinks = true
            val tocIds = buildList {
                initialLinks.numberedLinks.forEach { add(it.postId) }
                if (seedSub.id !in this) add(seedSub.id)
            }.distinct().take(MAX_SERIES_PAGES)

            val loaded = ArrayList<Submission>()
            for (id in tocIds) {
                val sub = if (id == seedSub.id) seedSub else fetchSubPolite(id, cachedLookup, onSubmissionFetched)
                if (sub != null) {
                    loaded.add(sub)
                    emit(
                        ComicSeriesResolveState(
                            seriesTitle = seriesTitle,
                            author = authorName,
                            pages = ComicSeriesParser.sortSeriesSubmissions(loaded),
                            isResolving = true,
                            resolvedFromLinks = true
                        )
                    )
                }
            }
            chainPages.addAll(ComicSeriesParser.sortSeriesSubmissions(loaded))
        }

        // ── Strategy 2: Folder + FA Title Search (when no description chain OR sparse chain) ──
        val titleSeries = hint?.titleSeries ?: ComicSeriesParser.parseTitleSeries(seedSub.title)
        val seriesKey = titleSeries?.seriesKey ?: hint?.seriesKey.orEmpty()
        val matchingFolder = hint?.matchingFolder

        if (!usedLinks || chainPages.size <= 1) {
            val candidateMap = LinkedHashMap<String, Submission>()
            candidateMap[seedSub.id] = seedSub
            chainPages.forEach { candidateMap[it.id] = it }

            // Seed from already-loaded author gallery feed (zero network!)
            if (seriesKey.isNotEmpty()) {
                authorFeedSeed.forEach { item ->
                    if (ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug)) {
                        candidateMap.putIfAbsent(item.id, item)
                    }
                }
            }

            // 2a. If submission belongs to a matching FA folder (e.g. #67370075 -> folder "What A Birthday Boy Wants-"),
            // load up to 2 pages of that folder (up to 96 items with at most 2 lightweight requests!)
            if (matchingFolder != null && matchingFolder.href.isNotBlank()) {
                val folderKey = ComicSeriesParser.normalizeSeriesKey(matchingFolder.name)
                val folderMatchesTitle = seriesKey.isNotEmpty() &&
                    (folderKey == seriesKey || folderKey.contains(seriesKey) || seriesKey.contains(folderKey))
                try {
                    var folderPage = 1
                    while (folderPage <= 2) {
                        val payload = repository.getUserGalleryFolderWithPagination(authorSlug, matchingFolder, folderPage)
                        val matching = payload.submissions.filter { item ->
                            if (seriesKey.isEmpty()) folderMatchesTitle
                            else ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug) ||
                                (folderMatchesTitle && item.authorUsername.equals(authorSlug, ignoreCase = true))
                        }
                        matching.forEach { candidateMap.putIfAbsent(it.id, it) }
                        if (matching.isNotEmpty()) {
                            usedSearch = true
                            emit(
                                ComicSeriesResolveState(
                                    seriesTitle = seriesTitle,
                                    author = authorName,
                                    pages = ComicSeriesParser.sortSeriesSubmissions(candidateMap.values.toList())
                                        .take(MAX_SERIES_PAGES),
                                    isResolving = true,
                                    resolvedFromLinks = usedLinks,
                                    resolvedFromSearch = true
                                )
                            )
                        }
                        if (!payload.hasNext || payload.submissions.isEmpty()) break
                        folderPage++
                        delay(180L)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.debug("ComicSeries", "Folder scan skipped: ${e.javaClass.simpleName}")
                }
            }

            // 2b. Call FA Search directly using title features (e.g. `@lower lizardlars What A Birthday Boy Wants`)
            if (titleSeries != null && seriesKey.isNotEmpty()) {
                val primaryQuery = ComicSeriesParser.buildAuthorTitleSearchQuery(authorSlug, titleSeries.seriesTitle)
                val searchFilters = SearchFilters(
                    orderBy = "date",
                    orderDirection = "asc",
                    perpage = 72,
                    ratingGeneral = true,
                    ratingMature = true,
                    ratingAdult = true
                )
                try {
                    val found = searchAndFilterCandidates(primaryQuery, searchFilters, seriesKey, authorSlug)
                    found.forEach { candidateMap.putIfAbsent(it.id, it) }
                    if (found.size <= 1 && authorSlug.isNotBlank()) {
                        // Fallback: pure title search filtered by author (handles displayName != username or special chars)
                        val fallbackQuery = ComicSeriesParser.buildAuthorTitleSearchQuery("", titleSeries.seriesTitle)
                        if (fallbackQuery != primaryQuery && fallbackQuery.isNotBlank()) {
                            delay(200L)
                            val fallbackFound = searchAndFilterCandidates(fallbackQuery, searchFilters, seriesKey, authorSlug)
                            fallbackFound.forEach { candidateMap.putIfAbsent(it.id, it) }
                        }
                    }
                    if (candidateMap.size > 1) usedSearch = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.warning("ComicSeries", "Title search failed: ${e.javaClass.simpleName}")
                }
            }

            val finalPages = ComicSeriesParser.sortSeriesSubmissions(candidateMap.values.toList())
                .take(MAX_SERIES_PAGES)
            emit(
                ComicSeriesResolveState(
                    seriesTitle = seriesTitle,
                    author = authorName,
                    pages = finalPages,
                    isResolving = false,
                    resolvedFromLinks = usedLinks,
                    resolvedFromSearch = usedSearch
                )
            )
            return@flow
        }

        emit(
            ComicSeriesResolveState(
                seriesTitle = seriesTitle,
                author = authorName,
                pages = chainPages.distinctBy { it.id }.take(MAX_SERIES_PAGES),
                isResolving = false,
                resolvedFromLinks = usedLinks,
                resolvedFromSearch = usedSearch
            )
        )
    }

    private suspend fun searchAndFilterCandidates(
        query: String,
        filters: SearchFilters,
        seriesKey: String,
        authorSlug: String
    ): List<Submission> {
        if (query.isBlank()) return emptyList()
        val results = ArrayList<Submission>()
        var page = 1
        while (page <= MAX_SEARCH_PAGES) {
            val payload = repository.searchWithPagination(query, page, filters)
            val matched = payload.submissions.filter { cand ->
                ComicSeriesParser.matchesSeriesCandidate(cand, seriesKey, authorSlug)
            }
            results.addAll(matched)
            if (!payload.hasNext || payload.submissions.size < 40 || results.size >= MAX_SERIES_PAGES) break
            page++
            delay(200L)
        }
        return results
    }

    private suspend fun fetchSubPolite(
        postId: String,
        cachedLookup: (String) -> Submission?,
        onFetched: (Submission) -> Unit
    ): Submission? {
        cachedLookup(postId)?.let { return it }
        return try {
            delay(140L)
            repository.getSubmission(postId)?.also(onFetched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.debug("ComicSeries", "Chain fetch skipped id=$postId: ${e.javaClass.simpleName}")
            null
        }
    }

    companion object {
        private const val MAX_SERIES_PAGES = 60
        private const val MAX_CHAIN_HALF_STEPS = 30
        private const val MAX_SEARCH_PAGES = 2
    }
}
