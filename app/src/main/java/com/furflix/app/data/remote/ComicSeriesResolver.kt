package com.furflix.app.data.remote

import com.furflix.app.data.local.ComicSeriesCache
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
    val resolvedFromCache: Boolean = false,
    val isStorySeries: Boolean = false,
    val autoCorrectedLinks: Int = 0,
    val matchedFolderName: String? = null,
    val errorMessage: String? = null
)

/**
 * Progressive, FurAffinity-polite comic & story series assembler with persistent link caching
 * and automatic link-typo recovery.
 *
 * Resolution pipeline:
 * 0. **Link Cache** ([ComicSeriesCache]): instant hit from Room + LRU whenever `!forceRefresh`;
 *    in-page Refresh invalidates the cached series and re-crawls live.
 * 1. **Description Link Chain + Auto-Correction**: walks `PREV` backward and `NEXT` forward across
 *    `/view/{id}` and `/full/{id}` anchors while catching author copy-paste mistakes (duplicate
 *    `PREV == NEXT`, self-links, swapped `PREV`/`NEXT`, cycles). If one side breaks mid-series,
 *    automatically bridges from `LAST`/`FIRST` anchors in the opposite direction.
 * 2. **Automatic Recovery & Title/Folder Discovery**: runs when description links are absent,
 *    sparse, contain duplicate/broken anomalies, or come up shorter than the matching FA folder
 *    or `N/Total` title fraction. Combines author feed, matching FA folder, FA Sphinx search,
 *    and minigallery `olderPostId`/`newerPostId` neighbors to patch missing chapters seamlessly.
 * 3. **Story ("store") Detection**: flags serialized document/story works so the reader downloads
 *    and splices them inside the self-developed document reader with chapter dividers & TOC.
 */
class ComicSeriesResolver(
    private val repository: FurRepository
) {
    fun resolveSeries(
        startPostId: String,
        cachedLookup: (String) -> Submission? = { null },
        onSubmissionFetched: (Submission) -> Unit = {},
        authorFeedSeed: List<Submission> = emptyList(),
        seriesCache: ComicSeriesCache? = null,
        forceRefresh: Boolean = false
    ): Flow<ComicSeriesResolveState> = flow {
        if (forceRefresh && seriesCache != null) {
            seriesCache.invalidateByPostId(startPostId)
        } else if (!forceRefresh && seriesCache != null) {
            val cached = seriesCache.lookupByPostId(startPostId)
            if (cached != null && cached.pages.size >= 2) {
                val enrichedPages = cached.pages.map { stub ->
                    val rich = cachedLookup(stub.id)
                    if (rich != null) mergeSubmissionMetadata(stub, rich) else stub
                }
                val seedRich = cachedLookup(startPostId)
                val storyFlag = cached.isStorySeries || ComicSeriesParser.isStorySeries(enrichedPages, seedRich)
                emit(
                    cached.copy(
                        pages = enrichedPages,
                        isResolving = false,
                        resolvedFromCache = true,
                        isStorySeries = storyFlag
                    )
                )
                return@flow
            }
        }

        val effectiveLookup: (String) -> Submission? = if (forceRefresh) {
            { null }
        } else {
            cachedLookup
        }

        val seedSub = effectiveLookup(startPostId) ?: runCatching {
            repository.getSubmission(startPostId, loadStoryText = false)
        }.getOrNull()?.also(onSubmissionFetched)

        if (seedSub == null) {
            emit(ComicSeriesResolveState(isResolving = false, errorMessage = "Unable to load submission"))
            return@flow
        }

        val hint = ComicSeriesParser.detectSeriesHint(seedSub, authorFeedSeed)
        val seriesTitle = hint?.displayTitle?.ifBlank { seedSub.title } ?: seedSub.title
        val authorName = seedSub.author.ifBlank { seedSub.authorUsername }
        val authorSlug = seedSub.authorUsername.ifBlank { seedSub.author }
        val matchingFolder = hint?.matchingFolder
        val seedIsStory = ComicSeriesParser.isStorySubmission(seedSub)

        emit(
            ComicSeriesResolveState(
                seriesTitle = seriesTitle,
                author = authorName,
                pages = listOf(seedSub),
                isResolving = true,
                isStorySeries = seedIsStory,
                matchedFolderName = matchingFolder?.name
            )
        )

        val chainPages = ArrayList<Submission>()
        var usedLinks = false
        var usedSearch = false
        var autoCorrectedCount = 0
        var anomaliesDetected = false

        // ── Strategy 1: Bidirectional description link chain walk + anomaly detection ──
        val initialLinks = ComicSeriesParser.extractDescriptionNavLinks(seedSub.description, seedSub.id)
        autoCorrectedCount += initialLinks.autoCorrectedCount
        if (initialLinks.hasAnomalies) anomaliesDetected = true

        if (initialLinks.hasChainLinks) {
            usedLinks = true
            val visited = HashSet<String>().apply { add(seedSub.id) }
            val allKnownFirstIds = LinkedHashSet<String>()
            val allKnownLastIds = LinkedHashSet<String>()
            initialLinks.firstId?.let { allKnownFirstIds.add(it) }
            initialLinks.lastId?.let { allKnownLastIds.add(it) }

            // Walk backward via PREV
            val backward = ArrayDeque<Submission>()
            var prevTarget = initialLinks.prevId
            var stepsBack = 0
            while (prevTarget != null && stepsBack < MAX_CHAIN_HALF_STEPS) {
                if (!visited.add(prevTarget)) {
                    // Author accidentally linked PREV to an already-visited page (duplicate/cycle typo)
                    anomaliesDetected = true
                    break
                }
                val sub = fetchSubPolite(prevTarget, effectiveLookup, onSubmissionFetched)
                if (sub == null) {
                    anomaliesDetected = true
                    break
                }
                backward.addFirst(sub)
                stepsBack++
                val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                autoCorrectedCount += links.autoCorrectedCount
                if (links.hasAnomalies) anomaliesDetected = true
                links.firstId?.let { allKnownFirstIds.add(it) }
                links.lastId?.let { allKnownLastIds.add(it) }

                val currentOrdered = backward.toList() + seedSub
                emit(
                    ComicSeriesResolveState(
                        seriesTitle = seriesTitle,
                        author = authorName,
                        pages = currentOrdered,
                        isResolving = true,
                        resolvedFromLinks = true,
                        isStorySeries = ComicSeriesParser.isStorySeries(currentOrdered, seedSub),
                        autoCorrectedLinks = autoCorrectedCount,
                        matchedFolderName = matchingFolder?.name
                    )
                )
                if (initialLinks.firstId != null && sub.id == initialLinks.firstId) break
                prevTarget = links.prevId
            }

            // Walk forward via NEXT
            val forward = ArrayList<Submission>()
            var nextTarget = initialLinks.nextId
            var stepsFwd = 0
            while (nextTarget != null && stepsFwd < MAX_CHAIN_HALF_STEPS) {
                if (!visited.add(nextTarget)) {
                    // Author accidentally pasted a duplicate/already-visited link into NEXT!
                    anomaliesDetected = true
                    break
                }
                val sub = fetchSubPolite(nextTarget, effectiveLookup, onSubmissionFetched)
                if (sub == null) {
                    anomaliesDetected = true
                    break
                }
                forward.add(sub)
                stepsFwd++
                val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                autoCorrectedCount += links.autoCorrectedCount
                if (links.hasAnomalies) anomaliesDetected = true
                links.firstId?.let { allKnownFirstIds.add(it) }
                links.lastId?.let { allKnownLastIds.add(it) }

                val currentOrdered = backward.toList() + seedSub + forward
                emit(
                    ComicSeriesResolveState(
                        seriesTitle = seriesTitle,
                        author = authorName,
                        pages = currentOrdered,
                        isResolving = true,
                        resolvedFromLinks = true,
                        isStorySeries = ComicSeriesParser.isStorySeries(currentOrdered, seedSub),
                        autoCorrectedLinks = autoCorrectedCount,
                        matchedFolderName = matchingFolder?.name
                    )
                )
                nextTarget = links.nextId
            }

            // Auto-correction bridge 1: if FIRST was declared and never reached, walk FORWARD from FIRST
            val unvisitedFirst = allKnownFirstIds.firstOrNull { it !in visited }
            val frontBridge = ArrayList<Submission>()
            if (unvisitedFirst != null) {
                var curId: String? = unvisitedFirst
                var bridgeSteps = 0
                while (curId != null && bridgeSteps < 15 && visited.add(curId)) {
                    val sub = fetchSubPolite(curId, effectiveLookup, onSubmissionFetched) ?: break
                    frontBridge.add(sub)
                    bridgeSteps++
                    val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                    autoCorrectedCount += links.autoCorrectedCount
                    curId = links.nextId
                }
                if (frontBridge.isNotEmpty()) {
                    autoCorrectedCount++
                    anomaliesDetected = true
                }
            }

            // Auto-correction bridge 2: if LAST was declared and never reached, walk BACKWARD from LAST
            val unvisitedLast = allKnownLastIds.firstOrNull { it !in visited }
            val tailBridge = ArrayDeque<Submission>()
            if (unvisitedLast != null) {
                var curId: String? = unvisitedLast
                var bridgeSteps = 0
                while (curId != null && bridgeSteps < 15 && visited.add(curId)) {
                    val sub = fetchSubPolite(curId, effectiveLookup, onSubmissionFetched) ?: break
                    tailBridge.addFirst(sub)
                    bridgeSteps++
                    val links = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                    autoCorrectedCount += links.autoCorrectedCount
                    curId = links.prevId
                }
                if (tailBridge.isNotEmpty()) {
                    autoCorrectedCount++
                    anomaliesDetected = true
                }
            }

            chainPages.addAll(frontBridge)
            chainPages.addAll(backward)
            chainPages.add(seedSub)
            chainPages.addAll(forward)
            chainPages.addAll(tailBridge)

            // Also include any unvisited numbered TOC/Part links if present on the seed (supports 2-part series too!)
            if (initialLinks.numberedLinks.isNotEmpty()) {
                var addedFromToc = 0
                for (link in initialLinks.numberedLinks) {
                    if (chainPages.size >= MAX_SERIES_PAGES) break
                    if (visited.add(link.postId)) {
                        fetchSubPolite(link.postId, effectiveLookup, onSubmissionFetched)?.let { tocSub ->
                            chainPages.add(tocSub)
                            addedFromToc++
                        }
                    }
                }
                if (addedFromToc > 0) {
                    val sorted = ComicSeriesParser.sortSeriesSubmissions(chainPages)
                    chainPages.clear()
                    chainPages.addAll(sorted)
                }
            }
        } else if (initialLinks.numberedLinks.isNotEmpty()) {
            // Explicit numbered TOC / Part links in description (including 2-part `Part 1 <-> Part 2` series)
            usedLinks = true
            val visitedToc = LinkedHashSet<String>().apply { add(seedSub.id) }
            val queue = ArrayDeque<String>()
            initialLinks.numberedLinks.forEach { if (visitedToc.add(it.postId)) queue.addLast(it.postId) }

            val loaded = ArrayList<Submission>().apply { add(seedSub) }
            while (queue.isNotEmpty() && loaded.size < MAX_SERIES_PAGES) {
                val id = queue.removeFirst()
                val sub = fetchSubPolite(id, effectiveLookup, onSubmissionFetched) ?: continue
                loaded.add(sub)
                val subLinks = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                subLinks.numberedLinks.forEach { nl ->
                    if (visitedToc.add(nl.postId)) queue.addLast(nl.postId)
                }
                subLinks.prevId?.let { if (visitedToc.add(it)) queue.addLast(it) }
                subLinks.nextId?.let { if (visitedToc.add(it)) queue.addLast(it) }

                val sorted = ComicSeriesParser.sortSeriesSubmissions(loaded)
                emit(
                    ComicSeriesResolveState(
                        seriesTitle = seriesTitle,
                        author = authorName,
                        pages = sorted,
                        isResolving = true,
                        resolvedFromLinks = true,
                        isStorySeries = ComicSeriesParser.isStorySeries(sorted, seedSub),
                        autoCorrectedLinks = autoCorrectedCount,
                        matchedFolderName = matchingFolder?.name
                    )
                )
            }
            chainPages.addAll(ComicSeriesParser.sortSeriesSubmissions(loaded))
        }

        // ── Strategy 2: Automatic Recovery + Folder + FA Title Search ──────────────────
        val titleSeries = hint?.titleSeries ?: ComicSeriesParser.parseTitleSeries(seedSub.title)
        val seriesKey = titleSeries?.seriesKey ?: hint?.seriesKey.orEmpty()
        val expectedByTitle = titleSeries?.totalExpected ?: 0
        val expectedByFolder = if (matchingFolder != null && seriesKey.isNotEmpty()) {
            val fk = ComicSeriesParser.normalizeSeriesKey(matchingFolder.name)
            if (fk == seriesKey || fk.contains(seriesKey) || seriesKey.contains(fk)) matchingFolder.count else 0
        } else 0
        val chainLooksIncomplete = anomaliesDetected ||
            (expectedByTitle > chainPages.size && expectedByTitle <= MAX_SERIES_PAGES) ||
            (expectedByFolder > chainPages.size && chainPages.size < MAX_SERIES_PAGES)

        val shouldRunDiscovery = !usedLinks || chainPages.size <= 1 || chainLooksIncomplete
        val finalPages: List<Submission>

        if (shouldRunDiscovery) {
            val candidateMap = LinkedHashMap<String, Submission>()
            candidateMap[seedSub.id] = seedSub
            chainPages.forEach { candidateMap[it.id] = it }
            val beforeRecoveryCount = candidateMap.size

            // 2a. Zero-network seed from already-loaded author gallery feed
            if (seriesKey.isNotEmpty()) {
                authorFeedSeed.forEach { item ->
                    if (ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug)) {
                        candidateMap.putIfAbsent(item.id, item)
                    }
                }
            }

            // 2b. Minigallery adjacent post recovery when a link chain broke at head/tail
            if (anomaliesDetected && seriesKey.isNotEmpty()) {
                val edgeSubs = listOfNotNull(chainPages.firstOrNull(), seedSub, chainPages.lastOrNull()).distinctBy { it.id }
                val neighborIds = LinkedHashSet<String>()
                for (edge in edgeSubs) {
                    if (edge.olderPostId.isNotBlank() && edge.olderPostId !in candidateMap) neighborIds.add(edge.olderPostId)
                    if (edge.newerPostId.isNotBlank() && edge.newerPostId !in candidateMap) neighborIds.add(edge.newerPostId)
                }
                for (nid in neighborIds.take(4)) {
                    val sub = fetchSubPolite(nid, effectiveLookup, onSubmissionFetched) ?: continue
                    if (ComicSeriesParser.matchesSeriesCandidate(sub, seriesKey, authorSlug)) {
                        candidateMap.putIfAbsent(sub.id, sub)
                        // If this recovered neighbor has valid outgoing links, continue walking from it!
                        val nLinks = ComicSeriesParser.extractDescriptionNavLinks(sub.description, sub.id)
                        var walkNext = nLinks.nextId
                        var walkSteps = 0
                        while (walkNext != null && walkNext !in candidateMap && walkSteps < 10) {
                            val nextSub = fetchSubPolite(walkNext, effectiveLookup, onSubmissionFetched) ?: break
                            candidateMap[nextSub.id] = nextSub
                            walkSteps++
                            walkNext = ComicSeriesParser.extractDescriptionNavLinks(nextSub.description, nextSub.id).nextId
                        }
                    }
                }
            }

            // 2c. Series-matching FA gallery folder (or strictly title-filtered fallback scan of a
            //     generic category folder like "Sequences / Comics" without ever pulling unrelated items)
            val folderToScan = matchingFolder ?: if (seriesKey.isNotEmpty()) {
                seedSub.folders.firstOrNull { it.href.isNotBlank() && it.count >= 2 }
            } else {
                null
            }
            if (folderToScan != null && folderToScan.href.isNotBlank()) {
                val isGenericFolder = ComicSeriesParser.isGenericCategoryFolder(folderToScan.name)
                val folderKey = ComicSeriesParser.normalizeSeriesKey(folderToScan.name)
                val folderMatchesTitle = !isGenericFolder && seriesKey.isNotEmpty() &&
                    (folderKey == seriesKey || folderKey.contains(seriesKey) || seriesKey.contains(folderKey))
                try {
                    var folderPage = 1
                    val maxPagesForFolder = if (isGenericFolder) 2 else MAX_FOLDER_PAGES
                    while (folderPage <= maxPagesForFolder) {
                        val payload = repository.getUserGalleryFolderWithPagination(authorSlug, folderToScan, folderPage)
                        val matching = payload.submissions.filter { item ->
                            when {
                                isGenericFolder -> seriesKey.isNotEmpty() &&
                                    ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug)
                                seriesKey.isEmpty() -> true
                                else -> ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug) ||
                                    (folderMatchesTitle && item.authorUsername.equals(authorSlug, ignoreCase = true))
                            }
                        }
                        matching.forEach { candidateMap.putIfAbsent(it.id, it) }
                        if (matching.isNotEmpty()) {
                            usedSearch = true
                            val sortedNow = ComicSeriesParser.sortSeriesSubmissions(candidateMap.values.toList())
                                .take(MAX_SERIES_PAGES)
                            emit(
                                ComicSeriesResolveState(
                                    seriesTitle = seriesTitle,
                                    author = authorName,
                                    pages = sortedNow,
                                    isResolving = true,
                                    resolvedFromLinks = usedLinks,
                                    resolvedFromSearch = true,
                                    isStorySeries = ComicSeriesParser.isStorySeries(sortedNow, seedSub),
                                    autoCorrectedLinks = autoCorrectedCount,
                                    matchedFolderName = matchingFolder?.name
                                )
                            )
                        }
                        if (!payload.hasNext || payload.submissions.isEmpty()) break
                        folderPage++
                        delay(160L)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.debug("ComicSeries", "Folder scan skipped: ${e.javaClass.simpleName}")
                }
            }

            // 2d. FA Search using normalized title + author
            val searchTitle = titleSeries?.seriesTitle ?: seriesTitle.takeIf { it.length >= 4 }
            val needMoreAfterFolder = candidateMap.size <= beforeRecoveryCount ||
                (expectedByTitle > candidateMap.size) ||
                (!usedLinks && candidateMap.size <= 1)
            if (needMoreAfterFolder && searchTitle != null && seriesKey.isNotEmpty()) {
                val primaryQuery = ComicSeriesParser.buildAuthorTitleSearchQuery(authorSlug, searchTitle)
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
                        val fallbackQuery = ComicSeriesParser.buildAuthorTitleSearchQuery("", searchTitle)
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

            // 2e. Author gallery page-1 catch-up strictly filtered by seriesKey (bridges FA Sphinx indexing lag
            //     for newly uploaded pages like "Day 8" that haven't entered FA Search yet)
            if (seriesKey.isNotEmpty() && authorSlug.isNotBlank()) {
                try {
                    val recentGallery = repository.getUserGalleryWithPagination(authorSlug, 1)
                    val matchedRecent = recentGallery.submissions.filter { item ->
                        ComicSeriesParser.matchesSeriesCandidate(item, seriesKey, authorSlug)
                    }
                    matchedRecent.forEach { candidateMap.putIfAbsent(it.id, it) }
                    if (matchedRecent.isNotEmpty()) usedSearch = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.debug("ComicSeries", "Author gallery catch-up skipped: ${e.javaClass.simpleName}")
                }
            }

            val recoveredNewPages = (candidateMap.size - beforeRecoveryCount).coerceAtLeast(0)
            if (usedLinks && anomaliesDetected && recoveredNewPages > 0) {
                autoCorrectedCount += recoveredNewPages
                AppLog.info(
                    "ComicSeries",
                    "Auto-corrected broken/duplicate series links for '$seriesTitle': recovered $recoveredNewPages pages"
                )
            }

            finalPages = if (usedLinks && recoveredNewPages == 0 && !anomaliesDetected) {
                chainPages.distinctBy { it.id }.take(MAX_SERIES_PAGES)
            } else {
                ComicSeriesParser.sortSeriesSubmissions(candidateMap.values.toList())
                    .take(MAX_SERIES_PAGES)
            }
        } else {
            finalPages = chainPages.distinctBy { it.id }.take(MAX_SERIES_PAGES)
        }

        val finalState = ComicSeriesResolveState(
            seriesTitle = seriesTitle,
            author = authorName,
            pages = finalPages,
            isResolving = false,
            resolvedFromLinks = usedLinks,
            resolvedFromSearch = usedSearch,
            resolvedFromCache = false,
            isStorySeries = ComicSeriesParser.isStorySeries(finalPages, seedSub),
            autoCorrectedLinks = autoCorrectedCount,
            matchedFolderName = matchingFolder?.name
        )

        if (finalPages.size >= 2 && seriesCache != null) {
            seriesCache.save(finalState)
        }

        emit(finalState)
    }

    private fun mergeSubmissionMetadata(stub: Submission, rich: Submission): Submission =
        rich.copy(
            title = rich.title.ifBlank { stub.title },
            author = rich.author.ifBlank { stub.author },
            authorUsername = rich.authorUsername.ifBlank { stub.authorUsername },
            thumbnailUrl = rich.thumbnailUrl.ifBlank { stub.thumbnailUrl },
            fullImageUrl = rich.fullImageUrl.ifBlank { stub.fullImageUrl },
            fileType = rich.fileType.ifBlank { stub.fileType },
            fileExt = rich.fileExt.ifBlank { stub.fileExt },
            fileUrl = rich.fileUrl.ifBlank { stub.fileUrl }
        )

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
            delay(130L)
            repository.getSubmission(postId, loadStoryText = false)?.also(onFetched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.debug("ComicSeries", "Chain fetch skipped id=$postId: ${e.javaClass.simpleName}")
            null
        }
    }

    companion object {
        private const val MAX_SERIES_PAGES = 80
        private const val MAX_CHAIN_HALF_STEPS = 40
        private const val MAX_FOLDER_PAGES = 3
        private const val MAX_SEARCH_PAGES = 2
    }
}
