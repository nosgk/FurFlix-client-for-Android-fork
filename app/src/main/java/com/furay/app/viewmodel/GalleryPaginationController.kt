package com.furay.app.viewmodel

import android.content.Context
import com.furay.app.R
import com.furay.app.data.AppError
import com.furay.app.data.lifecycle.AppLifecycleTracker
import com.furay.app.data.local.GalleryPageCache
import com.furay.app.data.local.GalleryPageStore
import com.furay.app.data.local.GalleryThumbnailPreheater
import com.furay.app.data.local.ListCacheStore
import com.furay.app.data.local.ThumbnailWarmingSpec
import com.furay.app.data.log.AppLog
import com.furay.app.data.model.CachedGalleryPage
import com.furay.app.data.model.GalleryPagePayload
import com.furay.app.data.model.GalleryPageRange
import com.furay.app.data.model.GalleryPaginationLogic
import com.furay.app.data.model.GalleryPaginationMode
import com.furay.app.data.model.GalleryPaginationState
import com.furay.app.data.model.GalleryPrependShift
import com.furay.app.data.model.GalleryScrollToPageRequest
import com.furay.app.data.model.SearchFilters
import com.furay.app.data.remote.CloudflareGate
import com.furay.app.data.remote.ScrapeThrottle
import com.furay.app.data.remote.withScrapePriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * 全画廊复用的分页、页码跳转与后台缩略图预加载控制器：
 * - 统一驱动 Browse / Latest / Search / TagSearch / UserGallery / Scraps / Folder / Favorites；
 * - 预加载完全在后台写入 [GalleryPageStore] 与 Coil 缩略图缓存，绝不向当前 UI 列表追加卡片；
 * - 翻页、切换上下文或离开页面时自动取消旧预加载任务并保持已成功缓存进度。
 */
class GalleryPaginationController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val cache: GalleryPageStore = GalleryPageCache.store,
    private val onPageApplied: (GalleryPagePayload) -> Unit,
    private val onPageAppended: ((GalleryPagePayload) -> Unit)? = null,
    private val onPagePrepended: ((GalleryPagePayload) -> Unit)? = null,
    private val isContinuousMode: () -> Boolean = {
        com.furay.app.data.repository.FurRepository.getInstance(context).autoAppendNextPageState.value
    },
    private val onLoadingChanged: (Boolean) -> Unit = {},
    private val onPageLoadError: (Throwable) -> Unit = {},
    private val onFirstPageFetchedFromNetwork: ((GalleryPagePayload) -> Unit)? = null
) {
    private val _state = MutableStateFlow(GalleryPaginationState())
    val state: StateFlow<GalleryPaginationState> = _state.asStateFlow()

    private var currentContextKey: String = ""
    private var currentMode: GalleryPaginationMode = GalleryPaginationMode.PAGE_NUMBERED
    private var currentFetcher: (suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload)? = null

    private var pageJob: Job? = null
    private var preloadJob: Job? = null
    private var currentPageWarmJob: Job? = null
    private var warmingSpec: ThumbnailWarmingSpec = ThumbnailWarmingSpec()

    private sealed interface FailedAction {
        data class LoadPage(
            val page: Int,
            val forceNetwork: Boolean,
            val preserveCurrentOnEmptyJump: Boolean
        ) : FailedAction

        data class Preload(val count: Int) : FailedAction

        /** 「预热本页」失败（网络/限流，保留已完成进度，可直接重试） */
        data object WarmCurrentPage : FailedAction

        /** 自动衔接下一页失败（保留当前已加载列表，可直接重试追加） */
        data object AppendNextPage : FailedAction

        /** 连页模式下向前跳页拼接失败（保留已拼接进度，可直接重试继续补齐至目标页） */
        data class StitchForward(val targetPage: Int) : FailedAction

        /** 连页模式下向上补齐上一页失败 */
        data object PrependPrevPage : FailedAction
    }

    private var activePage = 1
    private var visiblePage = 1
    private var loadedStartPage = 1
    private val stitchedRanges = ArrayList<GalleryPageRange>()
    private val seenSubmissionIds = LinkedHashSet<String>()
    private var isPageLoading = false
    private var isAppendingNextPage = false
    private var isPrependingPrevPage = false
    private var replaceEpoch = 0
    private var scrollToPageSeq = 0
    private var scrollToPageRequest: GalleryScrollToPageRequest? = null
    private var prependShiftSeq = 0
    private var prependShift: GalleryPrependShift? = null
    private var reachedEndAtPage: Int? = null
    private var isJumping = false
    private var jumpCurrentStep = 0
    private var jumpTotalSteps = 0
    private var isPreloading = false
    private var isPreloadingCurrentPage = false
    private var preloadCompleted = 0
    private var preloadTotal = 0
    private var preloadFailedPages = 0
    private var preloadFailedThumbs = 0
    private var reachedEndByPreload = false
    private var preloadError: String? = null
    private var lastFailedAction: FailedAction? = null
    private var thumbSyncJob: Job? = null

    init {
        GalleryPageCache.ensureLoaded(context)
        scope.launch {
            cache.revision.collect {
                if (currentContextKey.isNotEmpty()) {
                    emitState()
                }
            }
        }
    }

    fun updateWarmingSpec(spec: ThumbnailWarmingSpec) {
        val changed = warmingSpec != spec
        warmingSpec = spec
        if (changed && currentContextKey.isNotEmpty()) {
            cache.getPage(currentContextKey, activePage)?.let { current ->
                syncExistingCachedThumbsAsync(currentContextKey, activePage, current.submissions)
            }
        }
    }

    fun configureContext(
        contextKey: String,
        mode: GalleryPaginationMode,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload
    ) {
        val contextChanged = contextKey != currentContextKey || mode != currentMode
        currentFetcher = fetcher
        if (!contextChanged) return

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        thumbSyncJob?.cancel()
        currentContextKey = contextKey
        currentMode = mode
        activePage = 1
        visiblePage = 1
        loadedStartPage = 1
        stitchedRanges.clear()
        seenSubmissionIds.clear()
        isPageLoading = false
        isAppendingNextPage = false
        isPrependingPrevPage = false
        replaceEpoch++
        scrollToPageRequest = null
        prependShift = null
        reachedEndAtPage = null
        isJumping = false
        jumpCurrentStep = 0
        jumpTotalSteps = 0
        preloadFailedPages = 0
        preloadFailedThumbs = 0
        reachedEndByPreload = false
        preloadError = null
        lastFailedAction = null
        emitState()
    }

    /**
     * Updates the real-time visible page reported by the viewport tracker when continuous
     * paging ("连页") spans multiple pages, without altering [activePage] (the loaded tail page).
     */
    fun reportVisiblePage(page: Int) {
        val clamped = page.coerceIn(loadedStartPage.coerceAtMost(activePage), activePage.coerceAtLeast(1))
        if (clamped == visiblePage) return
        visiblePage = clamped
        val current = _state.value
        if (current.contextKey == currentContextKey) {
            _state.value = current.copy(visiblePage = clamped)
        }
    }

    private fun resetStitchedRanges(payload: GalleryPagePayload) {
        seenSubmissionIds.clear()
        stitchedRanges.clear()
        val dedupedCount = payload.submissions.count { seenSubmissionIds.add(it.id) }
        if (dedupedCount > 0) {
            stitchedRanges.add(GalleryPageRange(payload.page, 0, dedupedCount))
        }
        visiblePage = payload.page
    }

    private fun appendStitchedRange(payload: GalleryPagePayload) {
        val startIndex = seenSubmissionIds.size
        val addedCount = payload.submissions.count { seenSubmissionIds.add(it.id) }
        if (addedCount > 0) {
            stitchedRanges.add(GalleryPageRange(payload.page, startIndex, addedCount))
        }
    }

    private fun prependStitchedRange(payload: GalleryPagePayload): Pair<GalleryPagePayload, Int> {
        val localSeen = HashSet<String>()
        val newSubs = payload.submissions.filter { it.id !in seenSubmissionIds && localSeen.add(it.id) }
        if (newSubs.isEmpty()) return payload.copy(submissions = emptyList()) to 0
        val hadExisting = stitchedRanges.isNotEmpty()
        val prevIds = seenSubmissionIds.toList()
        seenSubmissionIds.clear()
        newSubs.forEach { seenSubmissionIds.add(it.id) }
        prevIds.forEach { seenSubmissionIds.add(it) }
        val delta = newSubs.size
        for (i in stitchedRanges.indices) {
            val r = stitchedRanges[i]
            stitchedRanges[i] = r.copy(startIndex = r.startIndex + delta)
        }
        stitchedRanges.add(0, GalleryPageRange(payload.page, 0, delta))
        loadedStartPage = payload.page.coerceAtMost(loadedStartPage)
        val addedLazyEntries = delta + if (hadExisting) 1 else 0
        return payload.copy(submissions = newSubs) to addedLazyEntries
    }

    private fun isPageStitched(page: Int): Boolean = stitchedRanges.any { it.page == page }

    private fun requestScrollToPage(page: Int) {
        visiblePage = page.coerceIn(loadedStartPage.coerceAtMost(activePage), activePage.coerceAtLeast(1))
        scrollToPageRequest = GalleryScrollToPageRequest(++scrollToPageSeq, page)
        emitState()
    }

    fun hasCachedPage(contextKey: String, page: Int): Boolean =
        contextKey.isNotEmpty() && cache.getPage(contextKey, page) != null

    fun getAllCachedSubmissionIds(): Set<String> =
        if (currentContextKey.isEmpty()) emptySet() else cache.getAllSubmissionIds(currentContextKey)

    /**
     * Prepends a freshly refreshed full Page 1 into the current context, shifting all
     * previously cached pages `n -> n + 1` (used by "For You" refresh so old Page 1 moves
     * immediately to Page 2 without refetching).
     */
    fun prependRefreshedFirstPage(freshPayload: GalleryPagePayload) {
        val ctxKey = currentContextKey
        if (ctxKey.isEmpty()) return
        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        isAppendingNextPage = false
        isPrependingPrevPage = false
        isPageLoading = false
        scrollToPageRequest = null
        prependShift = null
        preloadError = null
        reachedEndByPreload = false
        val inserted = cache.prependFreshPageAndShift(ctxKey, freshPayload.copy(page = 1))
        if (reachedEndAtPage != null) {
            reachedEndAtPage = reachedEndAtPage!! + 1
        }
        activePage = 1
        loadedStartPage = 1
        replaceEpoch++
        GalleryPageCache.persistAsync(context)
        val appliedPayload = inserted.toPayload()
        resetStitchedRanges(appliedPayload)
        onFirstPageFetchedFromNetwork?.invoke(appliedPayload)
        onPageApplied(appliedPayload)
        onLoadingChanged(false)
        emitState()
        syncExistingCachedThumbsAsync(ctxKey, 1, appliedPayload.submissions)
    }

    fun seedFromCacheStore(contextKey: String, snapshot: ListCacheStore.CachedListSnapshot) {
        if (contextKey.isEmpty() || snapshot.items.isEmpty()) return
        val existing = cache.getPage(contextKey, 1)
        val payload = if (existing != null) {
            existing.toPayload()
        } else {
            val seeded = GalleryPagePayload(
                page = 1,
                submissions = snapshot.items,
                rawCount = snapshot.items.size,
                hasNext = snapshot.hasNext,
                hasPrev = false,
                nextUrl = snapshot.nextUrl
            )
            cache.putVisitedPage(contextKey, seeded)
            seeded
        }
        if (contextKey == currentContextKey) {
            activePage = 1
            loadedStartPage = 1
            isAppendingNextPage = false
            resetStitchedRanges(payload)
            onPageApplied(payload)
            emitState()
            syncExistingCachedThumbsAsync(contextKey, payload.page, payload.submissions)
        }
    }

    fun loadPage(
        page: Int,
        forceNetwork: Boolean = false,
        preserveCurrentOnEmptyJump: Boolean = false
    ) {
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty()) return

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        isAppendingNextPage = false
        isPrependingPrevPage = false
        scrollToPageRequest = null
        prependShift = null
        preloadError = null

        val targetPage = GalleryPaginationLogic.clampJumpPage(page)

        if (!forceNetwork) {
            val cached = cache.getPage(ctxKey, targetPage)
            if (cached != null) {
                AppLog.debug("GalleryPager", "Cache hit page=$targetPage ctx=${ctxKey.take(64)} items=${cached.submissions.size}")
                val shouldResetScroll = targetPage != activePage || loadedStartPage != targetPage
                activePage = targetPage
                loadedStartPage = targetPage
                if (shouldResetScroll) replaceEpoch++
                cache.setActivePage(ctxKey, targetPage)
                isPageLoading = false
                onLoadingChanged(false)
                val cachedPayload = cached.toPayload()
                resetStitchedRanges(cachedPayload)
                onPageApplied(cachedPayload)
                emitState()
                syncExistingCachedThumbsAsync(ctxKey, targetPage, cachedPayload.submissions)
                return
            }
        } else if (targetPage == 1) {
            reachedEndByPreload = false
            reachedEndAtPage = null
        }

        AppLog.info(
            "GalleryPager",
            "Fetching page=$targetPage mode=$currentMode forceNetwork=$forceNetwork ctx=${ctxKey.take(64)}"
        )
        pageJob = scope.launch {
            isPageLoading = true
            isJumping = currentMode == GalleryPaginationMode.CURSOR && targetPage > 1
            jumpCurrentStep = 0
            jumpTotalSteps = 0
            lastFailedAction = null
            onLoadingChanged(true)
            emitState()
            try {
                val payload = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
                    walkCursorToTargetPage(ctxKey, targetPage, fetcher)
                } else {
                    awaitPageFetch(targetPage, null, fetcher)
                }
                if (ctxKey != currentContextKey) return@launch

                if (payload.page > 1 && payload.submissions.isEmpty() && preserveCurrentOnEmptyJump) {
                    AppLog.warning("GalleryPager", "Empty jump landed at page=${payload.page}; preserving current page=$activePage")
                    preloadError = context.getString(R.string.gallery_pager_page_empty, payload.page)
                    emitState()
                    return@launch
                }

                val shouldResetScroll = payload.page != activePage || loadedStartPage != payload.page
                activePage = payload.page
                loadedStartPage = payload.page
                if (shouldResetScroll) replaceEpoch++
                if (payload.hasNext) {
                    val end = reachedEndAtPage
                    if (end != null && end <= payload.page) reachedEndAtPage = null
                } else {
                    reachedEndAtPage = payload.page
                }
                AppLog.info(
                    "GalleryPager",
                    "Page loaded page=${payload.page} items=${payload.submissions.size} hasNext=${payload.hasNext}"
                )
                cache.putVisitedPage(ctxKey, payload)
                GalleryPageCache.persistAsync(context)
                if (payload.page == 1) {
                    onFirstPageFetchedFromNetwork?.invoke(payload)
                }
                resetStitchedRanges(payload)
                onPageApplied(payload)
                syncExistingCachedThumbsAsync(ctxKey, payload.page, payload.submissions)
                if (!payload.hasNext && cache.getCachedPageNumbersSet(ctxKey).containsAll((1..payload.page).toList())) {
                    reachedEndByPreload = true
                }
                if (currentMode == GalleryPaginationMode.CURSOR && payload.page < targetPage && !payload.hasNext) {
                    preloadError = context.getString(R.string.gallery_pager_end_reached_at, payload.page)
                }
            } catch (e: TimeoutCancellationException) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Page fetch timed out page=$targetPage ctx=${ctxKey.take(64)}")
                    lastFailedAction = FailedAction.LoadPage(targetPage, forceNetwork, preserveCurrentOnEmptyJump)
                    onPageLoadError(e)
                    preloadError = context.getString(R.string.gallery_preload_error_timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning(
                        "GalleryPager",
                        "Page fetch failed page=$targetPage: ${e.javaClass.simpleName}: ${e.message}"
                    )
                    lastFailedAction = FailedAction.LoadPage(targetPage, forceNetwork, preserveCurrentOnEmptyJump)
                    onPageLoadError(e)
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPageLoading = false
                    isJumping = false
                    jumpCurrentStep = 0
                    jumpTotalSteps = 0
                    onLoadingChanged(false)
                    emitState()
                }
            }
        }
    }

    fun nextPage() {
        val st = _state.value
        if (st.isPageLoading || st.isAppendingNextPage || st.isPrependingPrevPage) return
        val basePage = st.displayPage
        val targetPage = basePage + 1
        if (targetPage > st.currentPage && !st.hasNext && cache.getPage(currentContextKey, targetPage) == null) return
        if (isContinuousMode() && onPageAppended != null && stitchedRanges.isNotEmpty()) {
            navigateContinuousToPage(targetPage)
        } else {
            loadPage(targetPage, forceNetwork = false, preserveCurrentOnEmptyJump = true)
        }
    }

    /**
     * 无缝衔接下一页：保留当前已加载列表，将 `activePage + 1` 追加到末尾（不递增 [replaceEpoch]）。
     * 若未提供 [onPageAppended] 回调，则退化为标准 [nextPage]。
     */
    fun appendNextPage() {
        val appendHandler = onPageAppended
        if (appendHandler == null) {
            nextPage()
            return
        }
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty() || isPageLoading || isAppendingNextPage) return
        val st = _state.value
        val targetPage = activePage + 1
        val cached = cache.getPage(ctxKey, targetPage)
        if (!st.hasNext && cached == null) return

        preloadError = null
        if (cached != null) {
            AppLog.debug("GalleryPager", "Append cache hit page=$targetPage ctx=${ctxKey.take(64)} items=${cached.submissions.size}")
            activePage = targetPage
            cache.setActivePage(ctxKey, targetPage)
            lastFailedAction = null
            if (!cached.hasNext) reachedEndAtPage = targetPage
            val cachedPayload = cached.toPayload()
            appendStitchedRange(cachedPayload)
            appendHandler(cachedPayload)
            emitState()
            syncExistingCachedThumbsAsync(ctxKey, targetPage, cachedPayload.submissions)
            return
        }

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        AppLog.info("GalleryPager", "Appending page=$targetPage mode=$currentMode ctx=${ctxKey.take(64)}")
        pageJob = scope.launch {
            isAppendingNextPage = true
            lastFailedAction = null
            emitState()
            try {
                val cursorUrl = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
                    resolveCursorForPage(ctxKey, targetPage, fetcher)
                } else {
                    null
                }
                if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1 && cursorUrl == null) {
                    if (ctxKey == currentContextKey) {
                        reachedEndAtPage = activePage
                        reachedEndByPreload = true
                    }
                    return@launch
                }
                val payload = awaitPageFetch(targetPage, cursorUrl, fetcher)
                if (ctxKey != currentContextKey) return@launch

                if (payload.submissions.isEmpty() && !payload.hasNext) {
                    reachedEndAtPage = activePage
                    reachedEndByPreload = true
                    return@launch
                }

                activePage = payload.page
                cache.putVisitedPage(ctxKey, payload)
                GalleryPageCache.persistAsync(context)
                if (!payload.hasNext) {
                    reachedEndAtPage = payload.page
                    reachedEndByPreload = true
                }
                appendStitchedRange(payload)
                appendHandler(payload)
                syncExistingCachedThumbsAsync(ctxKey, payload.page, payload.submissions)
            } catch (e: TimeoutCancellationException) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Append timed out page=$targetPage ctx=${ctxKey.take(64)}")
                    lastFailedAction = FailedAction.AppendNextPage
                    preloadError = context.getString(R.string.gallery_preload_error_timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning(
                        "GalleryPager",
                        "Append failed page=$targetPage: ${e.javaClass.simpleName}: ${e.message}"
                    )
                    lastFailedAction = FailedAction.AppendNextPage
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isAppendingNextPage = false
                    emitState()
                }
            }
        }
    }

    fun prevPage() {
        val st = _state.value
        val basePage = st.displayPage
        if (st.isPageLoading || st.isAppendingNextPage || st.isPrependingPrevPage || basePage <= 1) return
        val targetPage = basePage - 1
        if (isContinuousMode() && onPageAppended != null && stitchedRanges.isNotEmpty()) {
            navigateContinuousToPage(targetPage)
        } else {
            loadPage(targetPage, forceNetwork = false)
        }
    }

    fun jumpToPage(requestedPage: Int) {
        val target = GalleryPaginationLogic.clampJumpPage(requestedPage)
        val st = _state.value
        if (st.isPageLoading || st.isAppendingNextPage || st.isPrependingPrevPage) return
        if (isContinuousMode() && onPageAppended != null && stitchedRanges.isNotEmpty()) {
            navigateContinuousToPage(target)
        } else {
            loadPage(target, forceNetwork = false, preserveCurrentOnEmptyJump = true)
        }
    }

    /**
     * 连页模式下的页码管理器导航：
     * - 目标页已在当前拼接区间内：直接定位滚动到该页，绝不销毁前/后已拼接页；
     * - 目标页在尾部之后且跨度合理（或游标链本就须顺次步进）：保留前序所有页，逐页补齐拼接到目标页并滚至目标页；
     * - 目标页在头部之前且提供 [onPagePrepended]：向前补齐拼接并滚至目标页，保留后序页；
     * - 极大跨度跳跃（> [MAX_CONTINUOUS_STITCH_JUMP]）：落地目标页后由向上滚顶自动补齐旧页承接连页体验。
     */
    private fun navigateContinuousToPage(targetPage: Int) {
        if (isPageStitched(targetPage)) {
            preloadError = null
            requestScrollToPage(targetPage)
            return
        }
        when {
            targetPage > activePage -> {
                val gap = targetPage - activePage
                val maxGap = if (currentMode == GalleryPaginationMode.CURSOR) {
                    MAX_CURSOR_CONTINUOUS_STITCH_JUMP
                } else {
                    MAX_CONTINUOUS_STITCH_JUMP
                }
                if (gap <= maxGap) {
                    stitchForwardToPage(targetPage)
                } else {
                    loadPage(targetPage, forceNetwork = false, preserveCurrentOnEmptyJump = true)
                }
            }
            targetPage < loadedStartPage -> {
                val gap = loadedStartPage - targetPage
                if (onPagePrepended != null && gap <= MAX_CONTINUOUS_STITCH_JUMP) {
                    stitchBackwardToPage(targetPage)
                } else {
                    loadPage(targetPage, forceNetwork = false, preserveCurrentOnEmptyJump = true)
                }
            }
            else -> {
                // 目标页介于 loadedStartPage 与 activePage 之间但本页恰巧为空/无新条目，定位至最近已拼接页
                val nearest = stitchedRanges.minByOrNull { kotlin.math.abs(it.page - targetPage) }?.page ?: activePage
                requestScrollToPage(nearest)
            }
        }
    }

    private fun stitchForwardToPage(targetPage: Int) {
        val appendHandler = onPageAppended ?: run {
            loadPage(targetPage, forceNetwork = false, preserveCurrentOnEmptyJump = true)
            return
        }
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty() || isPageLoading || isAppendingNextPage || isPrependingPrevPage) return

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        preloadError = null
        lastFailedAction = null

        val steps = (targetPage - activePage).coerceAtLeast(1)
        AppLog.info("GalleryPager", "Continuous stitch forward from=$activePage to=$targetPage ctx=${ctxKey.take(64)}")
        pageJob = scope.launch {
            isAppendingNextPage = true
            isJumping = steps > 1
            jumpTotalSteps = steps
            jumpCurrentStep = 0
            emitState()
            var networkFetchedAny = false
            try {
                while (activePage < targetPage) {
                    if (ctxKey != currentContextKey) return@launch
                    val nextPageNum = activePage + 1
                    val cached = cache.getPage(ctxKey, nextPageNum)
                    val payload = if (cached != null) {
                        cached.toPayload()
                    } else {
                        if (networkFetchedAny) delay(CURSOR_STEP_THROTTLE_MS)
                        val cursorUrl = if (currentMode == GalleryPaginationMode.CURSOR && nextPageNum > 1) {
                            resolveCursorForPage(ctxKey, nextPageNum, fetcher)
                        } else {
                            null
                        }
                        if (currentMode == GalleryPaginationMode.CURSOR && nextPageNum > 1 && cursorUrl == null) {
                            reachedEndAtPage = activePage
                            reachedEndByPreload = true
                            preloadError = context.getString(R.string.gallery_pager_end_reached_at, activePage)
                            break
                        }
                        val fetched = awaitPageFetch(nextPageNum, cursorUrl, fetcher)
                        networkFetchedAny = true
                        if (ctxKey != currentContextKey) return@launch
                        if (fetched.submissions.isEmpty() && !fetched.hasNext) {
                            reachedEndAtPage = activePage
                            reachedEndByPreload = true
                            preloadError = context.getString(R.string.gallery_pager_page_empty, nextPageNum)
                            break
                        }
                        cache.putVisitedPage(ctxKey, fetched)
                        GalleryPageCache.persistAsync(context)
                        fetched
                    }

                    activePage = payload.page
                    cache.setActivePage(ctxKey, payload.page)
                    if (!payload.hasNext) {
                        reachedEndAtPage = payload.page
                        reachedEndByPreload = true
                    } else {
                        val end = reachedEndAtPage
                        if (end != null && end <= payload.page) reachedEndAtPage = null
                    }
                    appendStitchedRange(payload)
                    appendHandler(payload)
                    syncExistingCachedThumbsAsync(ctxKey, payload.page, payload.submissions)
                    jumpCurrentStep++
                    emitState()
                    if (!payload.hasNext && activePage < targetPage) {
                        preloadError = context.getString(R.string.gallery_pager_end_reached_at, payload.page)
                        break
                    }
                }
                if (ctxKey == currentContextKey) {
                    val landedPage = targetPage.coerceAtMost(activePage)
                    requestScrollToPage(landedPage)
                }
            } catch (e: TimeoutCancellationException) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Continuous stitch timed out target=$targetPage at=$activePage")
                    lastFailedAction = FailedAction.StitchForward(targetPage)
                    preloadError = context.getString(R.string.gallery_preload_error_timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Continuous stitch failed target=$targetPage: ${e.javaClass.simpleName}: ${e.message}")
                    lastFailedAction = FailedAction.StitchForward(targetPage)
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isAppendingNextPage = false
                    isJumping = false
                    jumpCurrentStep = 0
                    jumpTotalSteps = 0
                    emitState()
                }
            }
        }
    }

    private fun stitchBackwardToPage(targetPage: Int) {
        val prependHandler = onPagePrepended ?: run {
            loadPage(targetPage, forceNetwork = false)
            return
        }
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty() || isPageLoading || isAppendingNextPage || isPrependingPrevPage) return

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        preloadError = null
        lastFailedAction = null

        val steps = (loadedStartPage - targetPage).coerceAtLeast(1)
        pageJob = scope.launch {
            isPrependingPrevPage = true
            isJumping = steps > 1
            jumpTotalSteps = steps
            jumpCurrentStep = 0
            emitState()
            var networkFetchedAny = false
            try {
                while (loadedStartPage > targetPage && loadedStartPage > 1) {
                    if (ctxKey != currentContextKey) return@launch
                    val prevPageNum = loadedStartPage - 1
                    val payload = fetchOrGetPageForPrepend(ctxKey, prevPageNum, fetcher, networkFetchedAny)
                    if (payload == null) break
                    if (cache.getPage(ctxKey, prevPageNum) == null) networkFetchedAny = true
                    if (ctxKey != currentContextKey) return@launch
                    val (dedupedPayload, _) = prependStitchedRange(payload)
                    if (dedupedPayload.submissions.isNotEmpty()) {
                        prependHandler(dedupedPayload)
                    } else {
                        loadedStartPage = prevPageNum.coerceAtMost(loadedStartPage)
                    }
                    syncExistingCachedThumbsAsync(ctxKey, payload.page, payload.submissions)
                    jumpCurrentStep++
                    emitState()
                }
                if (ctxKey == currentContextKey) {
                    requestScrollToPage(targetPage.coerceAtLeast(loadedStartPage))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    lastFailedAction = FailedAction.PrependPrevPage
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPrependingPrevPage = false
                    isJumping = false
                    jumpCurrentStep = 0
                    jumpTotalSteps = 0
                    emitState()
                }
            }
        }
    }

    /**
     * 连页模式下向上滚近顶部时自动无缝补齐 `loadedStartPage - 1` 到列表前端，并下发位移补偿避免视口跳动。
     */
    fun prependPrevPage() {
        val prependHandler = onPagePrepended ?: return
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty() || loadedStartPage <= 1 || isPageLoading || isAppendingNextPage || isPrependingPrevPage) return

        val targetPage = loadedStartPage - 1
        preloadError = null
        val cached = cache.getPage(ctxKey, targetPage)
        if (cached != null) {
            val payload = cached.toPayload()
            val (dedupedPayload, addedEntries) = prependStitchedRange(payload)
            if (dedupedPayload.submissions.isNotEmpty()) {
                prependHandler(dedupedPayload)
                if (addedEntries > 0) {
                    prependShift = GalleryPrependShift(++prependShiftSeq, addedEntries)
                }
            } else {
                loadedStartPage = targetPage
            }
            emitState()
            syncExistingCachedThumbsAsync(ctxKey, targetPage, payload.submissions)
            return
        }

        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob = scope.launch {
            isPrependingPrevPage = true
            lastFailedAction = null
            emitState()
            try {
                val payload = fetchOrGetPageForPrepend(ctxKey, targetPage, fetcher, throttle = false)
                if (ctxKey != currentContextKey || payload == null) return@launch
                val (dedupedPayload, addedEntries) = prependStitchedRange(payload)
                if (dedupedPayload.submissions.isNotEmpty()) {
                    prependHandler(dedupedPayload)
                    if (addedEntries > 0) {
                        prependShift = GalleryPrependShift(++prependShiftSeq, addedEntries)
                    }
                } else {
                    loadedStartPage = targetPage
                }
                syncExistingCachedThumbsAsync(ctxKey, payload.page, payload.submissions)
            } catch (e: TimeoutCancellationException) {
                if (ctxKey == currentContextKey) {
                    lastFailedAction = FailedAction.PrependPrevPage
                    preloadError = context.getString(R.string.gallery_preload_error_timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    lastFailedAction = FailedAction.PrependPrevPage
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPrependingPrevPage = false
                    emitState()
                }
            }
        }
    }

    private suspend fun fetchOrGetPageForPrepend(
        ctxKey: String,
        targetPage: Int,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload,
        throttle: Boolean
    ): GalleryPagePayload? {
        cache.getPage(ctxKey, targetPage)?.let { return it.toPayload() }
        if (throttle) delay(CURSOR_STEP_THROTTLE_MS)
        val cursorUrl = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
            resolveCursorForPage(ctxKey, targetPage, fetcher)
        } else {
            null
        }
        val fetched = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1 && cursorUrl == null) {
            walkCursorToTargetPage(ctxKey, targetPage, fetcher)
        } else {
            awaitPageFetch(targetPage, cursorUrl, fetcher)
        }
        cache.putVisitedPage(ctxKey, fetched)
        GalleryPageCache.persistAsync(context)
        return fetched
    }

    fun retryLastFailure() {
        when (val action = lastFailedAction) {
            is FailedAction.LoadPage -> loadPage(
                action.page,
                forceNetwork = action.forceNetwork,
                preserveCurrentOnEmptyJump = action.preserveCurrentOnEmptyJump
            )
            is FailedAction.Preload -> preloadNextPages(action.count)
            FailedAction.WarmCurrentPage -> preloadCurrentPage()
            FailedAction.AppendNextPage -> appendNextPage()
            is FailedAction.StitchForward -> stitchForwardToPage(action.targetPage)
            FailedAction.PrependPrevPage -> prependPrevPage()
            null -> loadPage(activePage, forceNetwork = true)
        }
    }

    fun preloadNextPages(requestedCount: Int) {
        if (isPreloading) {
            cancelPreload()
            return
        }
        // 两条预加载链路共用有限的网络/解码带宽：本页预热先让路
        cancelCurrentPageWarmInternal()
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty()) return

        val clampedCount = GalleryPaginationLogic.clampPreloadPageCount(requestedCount)
        val cachedSet = cache.getCachedPageNumbersSet(ctxKey)
        val targetPages = GalleryPaginationLogic.computeNextPreloadPages(
            currentPage = activePage,
            count = clampedCount,
            cachedPages = cachedSet
        )

        if (targetPages.isEmpty()) {
            reachedEndByPreload = true
            preloadError = null
            emitState()
            return
        }

        AppLog.info(
            "GalleryPager",
            "Starting background preload pages=${targetPages.joinToString(",")} ctx=${ctxKey.take(64)}"
        )
        preloadJob = scope.launch {
            isPreloading = true
            preloadCompleted = 0
            preloadTotal = targetPages.size
            preloadFailedPages = 0
            preloadFailedThumbs = 0
            preloadError = null
            lastFailedAction = null
            reachedEndByPreload = false
            emitState()

            var lastFetchFailure: String? = null
            // 流水线预取槽：预热第 k 页缩略图（t.furaffinity.net）的同时，后台并发拉取第 k+1 页 HTML
            // （www.furaffinity.net），两个主机与两条限速车道（ASSET/DOCUMENT）完全重叠消除串行空等
            var prefetchedPageNum: Int? = null
            var prefetchedDeferred: Deferred<Result<GalleryPagePayload>>? = null
            try {
                withScrapePriority(ScrapeThrottle.Priority.BACKGROUND) {
                    for ((index, targetPage) in targetPages.withIndex()) {
                        if (!isActive || ctxKey != currentContextKey) break
                        AppLifecycleTracker.suspendUntilForeground()

                        val pendingDeferred = if (prefetchedPageNum == targetPage) {
                            val d = prefetchedDeferred
                            prefetchedPageNum = null
                            prefetchedDeferred = null
                            d
                        } else {
                            prefetchedDeferred?.cancel()
                            prefetchedPageNum = null
                            prefetchedDeferred = null
                            null
                        }

                        val payload = if (pendingDeferred != null) {
                            val outcome = pendingDeferred.await()
                            outcome.getOrElse { e ->
                                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                                preloadFailedPages++
                                preloadCompleted = index + 1
                                lastFetchFailure = if (e is TimeoutCancellationException) {
                                    context.getString(R.string.gallery_preload_error_timeout)
                                } else {
                                    formatError(e)
                                }
                                if (currentMode == GalleryPaginationMode.CURSOR) break
                                emitState()
                                continue
                            }
                        } else {
                            if (index > 0) {
                                delay(PRELOAD_PAGE_THROTTLE_MS)
                            }
                            val cursorUrl = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
                                resolveCursorForPage(ctxKey, targetPage, fetcher)
                            } else {
                                null
                            }
                            if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1 && cursorUrl == null) {
                                reachedEndByPreload = true
                                break
                            }
                            try {
                                awaitPageFetch(targetPage, cursorUrl, fetcher)
                            } catch (e: TimeoutCancellationException) {
                                preloadFailedPages++
                                preloadCompleted = index + 1
                                lastFetchFailure = context.getString(R.string.gallery_preload_error_timeout)
                                if (currentMode == GalleryPaginationMode.CURSOR) break
                                emitState()
                                continue
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                preloadFailedPages++
                                preloadCompleted = index + 1
                                lastFetchFailure = formatError(e)
                                if (currentMode == GalleryPaginationMode.CURSOR) break
                                emitState()
                                continue
                            }
                        }
                        if (ctxKey != currentContextKey) break

                        if (payload.submissions.isEmpty() && !payload.hasNext) {
                            reachedEndByPreload = true
                            break
                        }

                        cache.putPreloadedPage(ctxKey, payload)

                        // 若仍有后续目标页且服务端报告 hasNext：立即异步启动下一页 HTML 预取，
                        // 与当前页 72 张缩略图预热并行执行（游标模式直接复用本页刚返回的 payload.nextUrl）
                        val nextTargetPage = targetPages.getOrNull(index + 1)
                        val nextCursor = if (currentMode == GalleryPaginationMode.CURSOR) payload.nextUrl else null
                        val canPipelineNext = nextTargetPage != null &&
                            payload.hasNext &&
                            (currentMode != GalleryPaginationMode.CURSOR || nextCursor != null)
                        if (canPipelineNext) {
                            prefetchedPageNum = nextTargetPage
                            prefetchedDeferred = async {
                                delay(PRELOAD_PAGE_THROTTLE_MS)
                                AppLifecycleTracker.suspendUntilForeground()
                                try {
                                    Result.success(awaitPageFetch(nextTargetPage, nextCursor, fetcher))
                                } catch (e: CancellationException) {
                                    if (e is TimeoutCancellationException) Result.failure(e) else throw e
                                } catch (e: Exception) {
                                    Result.failure(e)
                                }
                            }
                        }

                        val warmResult = GalleryThumbnailPreheater.warmPageThumbnails(
                            context = context,
                            submissions = payload.submissions,
                            spec = warmingSpec
                        ) { subId ->
                            cache.markThumbWarmed(ctxKey, targetPage, subId)
                        }
                        preloadFailedThumbs += warmResult.failedCount
                        if (ctxKey != currentContextKey) break
                        cache.markPagePreheatCompleted(ctxKey, targetPage)
                        GalleryPageCache.persistAsync(context)
                        preloadCompleted = index + 1
                        if (!payload.hasNext) {
                            reachedEndByPreload = true
                            emitState()
                            break
                        }
                        emitState()
                    }
                }
                if (ctxKey == currentContextKey) {
                    AppLog.info(
                        "GalleryPager",
                        "Preload finished completed=$preloadCompleted/$preloadTotal failedPages=$preloadFailedPages failedThumbs=$preloadFailedThumbs"
                    )
                    if (preloadFailedPages > 0 || preloadFailedThumbs > 0) {
                        lastFailedAction = FailedAction.Preload(requestedCount)
                        preloadError = when {
                            preloadFailedPages > 0 && preloadFailedThumbs > 0 -> context.getString(
                                R.string.gallery_preload_skipped_summary,
                                preloadFailedPages,
                                preloadFailedThumbs
                            )
                            preloadFailedPages > 0 -> lastFetchFailure ?: context.getString(
                                R.string.gallery_preload_skipped_pages,
                                preloadFailedPages
                            )
                            else -> context.getString(
                                R.string.gallery_preload_skipped_thumbs,
                                preloadFailedThumbs
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                AppLog.debug("GalleryPager", "Preload cancelled ($preloadCompleted/$preloadTotal completed)")
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Preload aborted: ${e.javaClass.simpleName}: ${e.message}")
                    lastFailedAction = FailedAction.Preload(requestedCount)
                    preloadError = formatError(e)
                }
            } finally {
                prefetchedDeferred?.cancel()
                if (ctxKey == currentContextKey) {
                    isPreloading = false
                    emitState()
                }
            }
        }
    }

    /**
     * 「预热本页」：把**当前页**里仍未进 Coil 缓存的缩略图补齐，不换页、不抓下一页。
     *
     * 与「预加载下 X 页」的分工：网格只按视口懒加载缩略图，屏幕上没露出的卡片
     * 要等滚动时才请求；弱网下这一路请求容易失败/排队。本动作让用户主动把
     * 当前页整页预热好（滚动到页底不再等图），也用于页内部分缩略图失败后的补齐。
     * 已命中 Coil 内存/磁盘缓存的缩略图走零网络快速命中，不会重复下载。
     */
    fun preloadCurrentPage() {
        if (isPreloadingCurrentPage) {
            cancelCurrentPageWarm()
            return
        }
        if (isPreloading) return
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty()) return

        cancelCurrentPageWarmInternal()
        preloadError = null
        lastFailedAction = null
        val targetPage = activePage
        val spec = warmingSpec
        currentPageWarmJob = scope.launch {
            isPreloadingCurrentPage = true
            emitState()
            AppLog.info("GalleryPager", "Warming current page=$targetPage ctx=${ctxKey.take(64)}")
            try {
                AppLifecycleTracker.suspendUntilForeground()

                val cachedEntry = cache.getPage(ctxKey, targetPage)
                var submissions = cachedEntry?.submissions.orEmpty()
                if (cachedEntry == null) {
                    // 缓存被淘汰/上下文刚恢复：先补抓当前页再预热。
                    // 游标模式不允许按页码直跳，沿游标链走到目标页。
                    val payload = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
                        walkCursorToTargetPage(ctxKey, targetPage, fetcher)
                    } else {
                        awaitPageFetch(targetPage, null, fetcher)
                    }
                    if (ctxKey != currentContextKey) return@launch
                    cache.putVisitedPage(ctxKey, payload)
                    GalleryPageCache.persistAsync(context)
                    submissions = if (payload.page == targetPage) {
                        payload.submissions
                    } else {
                        cache.getPage(ctxKey, targetPage)?.submissions.orEmpty()
                    }
                }
                if (submissions.isEmpty()) {
                    AppLog.warning("GalleryPager", "Current page warm skipped: page=$targetPage empty")
                    preloadError = context.getString(R.string.gallery_pager_page_empty, targetPage)
                    return@launch
                }

                // 不按 warmedThumbIds 过滤：那份标记可能早于磁盘缓存淘汰（冷启动/清缓存后
                // 会变成"假命中"）。预热器自身按进程内已预热键去重，Coil 命中缓存时
                // 也只是一次零网络的快速返回，因此全量交给它最稳。
                val result = GalleryThumbnailPreheater.warmPageThumbnails(
                    context = context,
                    submissions = submissions,
                    spec = spec
                ) { subId ->
                    cache.markThumbWarmed(ctxKey, targetPage, subId)
                }
                if (ctxKey != currentContextKey) return@launch

                cache.markPagePreheatCompleted(ctxKey, targetPage)
                GalleryPageCache.persistAsync(context)
                AppLog.info(
                    "GalleryPager",
                    "Current page warm finished page=$targetPage items=${submissions.size} failed=${result.failedCount}"
                )
                if (result.failedCount > 0) {
                    lastFailedAction = FailedAction.WarmCurrentPage
                    preloadError = context.getString(
                        R.string.gallery_preload_skipped_thumbs,
                        result.failedCount
                    )
                }
            } catch (e: TimeoutCancellationException) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning("GalleryPager", "Current page warm timed out page=$targetPage")
                    lastFailedAction = FailedAction.WarmCurrentPage
                    preloadError = context.getString(R.string.gallery_preload_error_timeout)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    AppLog.warning(
                        "GalleryPager",
                        "Current page warm failed page=$targetPage: ${e.javaClass.simpleName}: ${e.message}"
                    )
                    lastFailedAction = FailedAction.WarmCurrentPage
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPreloadingCurrentPage = false
                    emitState()
                }
            }
        }
    }

    fun cancelCurrentPageWarm() {
        cancelCurrentPageWarmInternal()
        emitState()
    }

    fun cancelPreload() {
        cancelPreloadInternal()
        // 离开页面/切 tab 等广义取消同样收掉本页预热（两条链路共用网络预算）
        cancelCurrentPageWarmInternal()
        emitState()
    }

    fun clearPreloadError() {
        preloadError = null
        emitState()
    }

    fun invalidateCurrentContext() {
        cancelPreloadInternal()
        cancelCurrentPageWarmInternal()
        pageJob?.cancel()
        if (currentContextKey.isNotEmpty()) {
            cache.clearContext(currentContextKey)
        }
        activePage = 1
        loadedStartPage = 1
        isAppendingNextPage = false
        isPrependingPrevPage = false
        replaceEpoch++
        scrollToPageRequest = null
        prependShift = null
        reachedEndAtPage = null
        reachedEndByPreload = false
        preloadError = null
        emitState()
    }

    private fun cancelPreloadInternal() {
        preloadJob?.cancel()
        preloadJob = null
        isPreloading = false
        preloadCompleted = 0
        preloadTotal = 0
    }

    private fun cancelCurrentPageWarmInternal() {
        currentPageWarmJob?.cancel()
        currentPageWarmJob = null
        isPreloadingCurrentPage = false
    }

    /**
     * 单页抓取（CF 过盾期间自动续期等待）。
     *
     * 2026-12 模拟器端到端实测（推翻"15s 够用"的旧结论）：
     *   - 19:03:56 `Fetching page=1` 开始的请求命中 CF 挑战；
     *   - 19:04:06 `cf_clearance observed at tick=11`（零点击签发），
     *     19:04:08 `reloading (2)` 换内容，19:04:10 `challenge PASSED`（tick=16）；
     *   - 19:04:11.297 `Page fetch timed out page=1` —— **就在过盾成功之后 0.9s**。
     * 15s 的旧 `withTimeout(PAGE_FETCH_TIMEOUT_MS)` 把已经成功的过盾连同结果一起判死。
     *
     * 因此这里把"过盾等待"从单页 15s 预算里剥离：若超时那一刻 CF 飞行仍在进行
     * （或本次抓取期间刚签发过 clearance —— epoch 变化），把等待延长并重新计时，
     * 总预算上限 `PAGE_FETCH_TIMEOUT_MS + CF_OVERHEAD_WINDOW_MS`（90s）。
     */
    private suspend fun awaitPageFetch(
        page: Int,
        cursorUrl: String?,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload
    ): GalleryPagePayload {
        val startedAt = System.currentTimeMillis()
        val epochBefore = CloudflareGate.clearanceEpoch.value
        var extensions = 0
        while (true) {
            // 每次重试都重新起 15s 窗口：过盾本身花多久（实测 ~16s）不应计入单页预算。
            // 总耗时上限由 shouldExtendFetchForCf 的 overheadWindow 兜住（避免无限循环）。
            try {
                return withTimeout(PAGE_FETCH_TIMEOUT_MS) { fetcher.invoke(page, cursorUrl) }
            } catch (e: TimeoutCancellationException) {
                val elapsed = System.currentTimeMillis() - startedAt
                val clearanceIssued = CloudflareGate.clearanceEpoch.value != epochBefore
                val cfInProgress = CloudflareGate.isFlightActive() || clearanceIssued
                val extend = GalleryPaginationLogic.shouldExtendFetchForCf(
                    cfInProgress = cfInProgress,
                    elapsedMs = elapsed,
                    pageTimeoutMs = PAGE_FETCH_TIMEOUT_MS,
                    overheadWindowMs = CF_OVERHEAD_WINDOW_MS
                )
                if (!extend) throw e
                extensions++
                AppLog.info(
                    "GalleryPager",
                    "Page fetch timed out at ${elapsed}ms while CF flight active " +
                        "(flight=${CloudflareGate.isFlightActive()}, clearanceEpoch=${CloudflareGate.clearanceEpoch.value}/$epochBefore, " +
                        "extension=$extensions); waiting for CF to finish page=$page"
                )
            }
        }
    }

    private suspend fun walkCursorToTargetPage(
        ctxKey: String,
        targetPage: Int,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload
    ): GalleryPagePayload {
        var anchor = cache.getHighestCachedPageBefore(ctxKey, targetPage)
        var startPayload: GalleryPagePayload? = null
        if (anchor == null) {
            val first = awaitPageFetch(1, null, fetcher)
            cache.putVisitedPage(ctxKey, first)
            anchor = cache.getPage(ctxKey, 1)
            startPayload = first
        } else if (anchor.page == 1 && anchor.nextUrl == null && anchor.hasNext) {
            val refreshed = awaitPageFetch(1, null, fetcher)
            cache.putVisitedPage(ctxKey, refreshed)
            anchor = cache.getPage(ctxKey, 1)
            startPayload = refreshed
        }

        var current = anchor ?: return startPayload ?: GalleryPagePayload(1, emptyList())
        if (!current.hasNext || current.nextUrl == null || current.page >= targetPage) {
            return current.toPayload()
        }

        val steps = (targetPage - current.page).coerceAtLeast(1)
        jumpTotalSteps = steps
        jumpCurrentStep = 0
        emitState()

        while (current.page < targetPage && current.hasNext && current.nextUrl != null) {
            val nextPageNum = current.page + 1
            delay(CURSOR_STEP_THROTTLE_MS)
            val fetched = awaitPageFetch(nextPageNum, current.nextUrl, fetcher)
            if (ctxKey != currentContextKey) return fetched
            jumpCurrentStep++
            if (nextPageNum < targetPage) {
                cache.putPreloadedPage(ctxKey, fetched)
            }
            emitState()
            current = CachedGalleryPage(
                page = fetched.page,
                submissions = fetched.submissions,
                rawCount = fetched.rawCount,
                hasNext = fetched.hasNext,
                hasPrev = fetched.hasPrev,
                nextUrl = fetched.nextUrl,
                prevUrl = fetched.prevUrl,
                searchStats = fetched.searchStats
            )
            if (!fetched.hasNext) break
        }
        return current.toPayload()
    }

    private suspend fun resolveCursorForPage(
        ctxKey: String,
        targetPage: Int,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload
    ): String? {
        if (targetPage <= 1) return null
        val prev = cache.getPage(ctxKey, targetPage - 1)
        if (prev != null) {
            if (prev.nextUrl != null) return prev.nextUrl
            if (!prev.hasNext) return null
            // 冷启动 ListCacheStore 恢复的旧第 1 页快照可能未带 nextUrl：静默补取一次第 1 页拿游标
            if (prev.page == 1) {
                val refreshed = awaitPageFetch(1, null, fetcher)
                cache.putVisitedPage(ctxKey, refreshed)
                return refreshed.nextUrl
            }
        }
        // 回退翻上一页时，下一页条目可能已缓存了 prevUrl
        return cache.getPage(ctxKey, targetPage + 1)?.prevUrl
    }

    private fun syncExistingCachedThumbsAsync(
        ctxKey: String,
        page: Int,
        submissions: List<com.furay.app.data.model.Submission>
    ) {
        if (ctxKey.isEmpty() || submissions.isEmpty()) return
        val specSnapshot = warmingSpec
        thumbSyncJob?.cancel()
        thumbSyncJob = scope.launch(Dispatchers.IO) {
            val cachedIds = GalleryThumbnailPreheater.filterAlreadyCachedIds(
                context = context,
                submissions = submissions,
                spec = specSnapshot
            )
            if (cachedIds.isNotEmpty() && ctxKey == currentContextKey) {
                cache.markThumbsWarmed(ctxKey, page, cachedIds)
                GalleryPageCache.persistDebounced(context)
            }
        }
    }

    private fun emitState() {
        val ctxKey = currentContextKey
        val currentEntry = if (ctxKey.isNotEmpty()) cache.getPage(ctxKey, activePage) else null
        val cachedPages = if (ctxKey.isNotEmpty()) cache.getCachedPageNumbers(ctxKey) else emptyList()
        val cachedCount = if (ctxKey.isNotEmpty()) cache.getCachedWorksCount(ctxKey) else 0
        val endPage = reachedEndAtPage
        val hasNext = (currentEntry?.hasNext ?: false) && (endPage == null || activePage < endPage)
        val hasPrev = activePage > 1 || visiblePage > 1

        _state.value = GalleryPaginationState(
            contextKey = ctxKey,
            paginationMode = currentMode,
            currentPage = activePage,
            visiblePage = visiblePage.coerceIn(loadedStartPage.coerceAtMost(activePage), activePage.coerceAtLeast(1)),
            loadedStartPage = loadedStartPage.coerceAtMost(activePage),
            pageRanges = stitchedRanges.toList(),
            hasNext = hasNext,
            hasPrev = hasPrev,
            isPageLoading = isPageLoading,
            isAppendingNextPage = isAppendingNextPage,
            isPrependingPrevPage = isPrependingPrevPage,
            replaceEpoch = replaceEpoch,
            scrollToPageRequest = scrollToPageRequest,
            prependShift = prependShift,
            isJumping = isJumping,
            jumpCurrentStep = jumpCurrentStep,
            jumpTotalSteps = jumpTotalSteps,
            cachedWorksCount = cachedCount,
            cachedPageNumbers = cachedPages,
            isPreloading = isPreloading,
            isPreloadingCurrentPage = isPreloadingCurrentPage,
            preloadCompletedPages = preloadCompleted,
            preloadTotalPages = preloadTotal,
            preloadFailedPages = preloadFailedPages,
            preloadFailedThumbs = preloadFailedThumbs,
            reachedEndByPreload = reachedEndByPreload,
            preloadError = preloadError
        )
    }

    private fun CachedGalleryPage.toPayload(): GalleryPagePayload = GalleryPagePayload(
        page = page,
        submissions = submissions,
        rawCount = rawCount,
        hasNext = hasNext,
        hasPrev = hasPrev,
        nextUrl = nextUrl,
        prevUrl = prevUrl,
        searchStats = searchStats
    )

    private fun formatError(t: Throwable): String = when (val err = AppError.from(t)) {
        is AppError.Http -> if (err.code == 429) {
            context.getString(R.string.gallery_preload_error_rate_limit)
        } else {
            context.getString(R.string.gallery_preload_error_http, err.code)
        }
        is AppError.Network -> context.getString(R.string.gallery_preload_error_timeout)
        is AppError.Cloudflare -> context.getString(R.string.gallery_preload_error_cf)
        is AppError.GuestBlocked -> context.getString(R.string.gallery_preload_error_guest)
        is AppError.Blocked -> context.getString(R.string.gallery_preload_error_http, err.status)
        else -> context.getString(
            R.string.gallery_preload_error_generic,
            t.message?.take(60).orEmpty().ifEmpty { t.javaClass.simpleName }
        )
    }

    companion object {
        private const val PRELOAD_PAGE_THROTTLE_MS = 220L
        private const val CURSOR_STEP_THROTTLE_MS = 140L
        internal const val MAX_CONTINUOUS_STITCH_JUMP = 12
        internal const val MAX_CURSOR_CONTINUOUS_STITCH_JUMP = 20

        /**
         * 单页抓取上限（2026-11-30 由 18s 收紧）。
         *
         * 2026-12 端到端实测发现该值只够"正常网络"：命中 CF 挑战时，整条抓取链是
         * 15s 超时 **包住** 了 16s 的静默过盾（clearance 在 tick=16 签发），
         * 日志 `Page fetch timed out page=1` 就正好在 clearance 签发后 0.9s 触发
         * —— 过盾本身已经成功，是被外层超时判死的。因此超过 CF 预算的等待
         * 必须由 [CF_OVERHEAD_WINDOW_MS] 额外放行：第一次 `withTimeout` 到点前
         * 若 CF 飞行仍在进行（gate 未 Idle），延长等待到过盾结束并重新计时一次
         * （[CF_OVERHEAD_WINDOW_MS] 内不重复续期），过盾通过后正常抓取立即返回。
         */
        private const val PAGE_FETCH_TIMEOUT_MS = 15_000L

        /** 过盾期间为同一次页面抓取额外放行的预算（覆盖单次静默过盾 45s + 余量）。 */
        internal const val CF_OVERHEAD_WINDOW_MS = 75_000L

        fun browseContextKey(
            filters: SearchFilters,
            nsfw: Boolean,
            forYou: Boolean = false,
            extraForYouKey: String = ""
        ): String {
            val norm = filters.toBrowseFilters(nsfw)
            val searchMapStr = norm.toSearchQueryMap().toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
            val genderSuffix = if (norm.genders.isNotEmpty()) {
                "|genders=${norm.genders.joinToString(",")}"
            } else {
                ""
            }
            val forYouSuffix = if (forYou) {
                if (extraForYouKey.isNotEmpty()) "|mode=for_you|$extraForYouKey" else "|mode=for_you"
            } else {
                ""
            }
            return "browse|$searchMapStr|perpage=${norm.perpage}$genderSuffix|nsfw=$nsfw$forYouSuffix"
        }

        fun latestContextKey(
            nsfw: Boolean,
            filters: SearchFilters = SearchFilters.defaultBrowseFilters(nsfw)
        ): String {
            val norm = filters.toBrowseFilters(nsfw)
            if (norm.browseFilterCount(nsfw, com.furay.app.data.model.BrowseFeedMode.FOLLOWING) == 0) {
                return "latest|nsfw=$nsfw"
            }
            val types = buildString {
                if (norm.typeArt) append('a')
                if (norm.typeFlash) append('f')
                if (norm.typePhoto) append('p')
                if (norm.typeMusic) append('m')
                if (norm.typeStory) append('s')
                if (norm.typePoetry) append('o')
                if (norm.typeVideo) append('v')
            }
            val ratings = "${if (norm.ratingGeneral) 1 else 0}${if (norm.ratingMature) 1 else 0}${if (norm.ratingAdult) 1 else 0}"
            return "latest|nsfw=$nsfw|r=$ratings|t=$types|range=${norm.range}:${norm.rangeFrom}:${norm.rangeTo}|sort=${norm.orderBy}:${norm.orderDirection}|pp=${norm.perpage}"
        }

        fun searchContextKey(query: String, filters: SearchFilters, nsfw: Boolean): String {
            val norm = filters.normalized()
            val mapStr = norm.toSearchQueryMap().toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
            return "search|${query.trim()}|$mapStr|perpage=${norm.perpage}|nsfw=$nsfw"
        }

        fun userGalleryContextKey(username: String, scraps: Boolean, folderId: String?, nsfw: Boolean): String = when {
            folderId != null -> "user:${username.lowercase()}|folder:$folderId|nsfw=$nsfw"
            scraps -> "user:${username.lowercase()}|scraps|nsfw=$nsfw"
            else -> "user:${username.lowercase()}|gallery|nsfw=$nsfw"
        }

        fun userFavoritesContextKey(username: String, nsfw: Boolean): String =
            "user:${username.lowercase()}|favorites|nsfw=$nsfw"

        fun myFavoritesContextKey(username: String, nsfw: Boolean): String =
            "my_favorites:${username.lowercase()}|nsfw=$nsfw"
    }
}
