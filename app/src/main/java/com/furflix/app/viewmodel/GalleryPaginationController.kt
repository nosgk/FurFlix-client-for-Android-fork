package com.furflix.app.viewmodel

import android.content.Context
import com.furflix.app.R
import com.furflix.app.data.AppError
import com.furflix.app.data.lifecycle.AppLifecycleTracker
import com.furflix.app.data.local.GalleryPageCache
import com.furflix.app.data.local.GalleryPageStore
import com.furflix.app.data.local.GalleryThumbnailPreheater
import com.furflix.app.data.local.ListCacheStore
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.model.CachedGalleryPage
import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.GalleryPaginationMode
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.SearchFilters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private var warmingSpec: ThumbnailWarmingSpec = ThumbnailWarmingSpec()

    private var activePage = 1
    private var isPageLoading = false
    private var isPreloading = false
    private var preloadCompleted = 0
    private var preloadTotal = 0
    private var reachedEndByPreload = false
    private var preloadError: String? = null

    init {
        scope.launch {
            cache.revision.collect {
                if (currentContextKey.isNotEmpty()) {
                    emitState()
                }
            }
        }
    }

    fun updateWarmingSpec(spec: ThumbnailWarmingSpec) {
        warmingSpec = spec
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
        pageJob?.cancel()
        currentContextKey = contextKey
        currentMode = mode
        activePage = 1
        isPageLoading = false
        reachedEndByPreload = false
        preloadError = null
        emitState()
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
                totalPages = if (!snapshot.hasNext) 1 else null,
                hasNext = snapshot.hasNext,
                hasPrev = false,
                nextUrl = snapshot.nextUrl
            )
            cache.putVisitedPage(contextKey, seeded)
            seeded
        }
        if (contextKey == currentContextKey) {
            activePage = 1
            onPageApplied(payload)
            emitState()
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
        pageJob?.cancel()
        preloadError = null

        val knownTotal = cache.getKnownTotalPages(ctxKey)
        val targetPage = GalleryPaginationLogic.clampJumpPage(page, knownTotal)

        if (!forceNetwork) {
            val cached = cache.getPage(ctxKey, targetPage)
            if (cached != null) {
                activePage = targetPage
                cache.setActivePage(ctxKey, targetPage)
                isPageLoading = false
                onLoadingChanged(false)
                onPageApplied(cached.toPayload())
                emitState()
                return
            }
        } else if (targetPage == 1) {
            reachedEndByPreload = false
        }

        pageJob = scope.launch {
            isPageLoading = true
            onLoadingChanged(true)
            emitState()
            try {
                val cursorUrl = if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1) {
                    resolveCursorForPage(ctxKey, targetPage, fetcher)
                } else {
                    null
                }
                if (currentMode == GalleryPaginationMode.CURSOR && targetPage > 1 && cursorUrl == null) {
                    reachedEndByPreload = true
                    emitState()
                    return@launch
                }

                val payload = fetcher.invoke(targetPage, cursorUrl)
                if (ctxKey != currentContextKey) return@launch

                if (targetPage > 1 && payload.submissions.isEmpty() && preserveCurrentOnEmptyJump) {
                    preloadError = context.getString(R.string.gallery_pager_page_empty, targetPage)
                    emitState()
                    return@launch
                }

                activePage = targetPage
                cache.putVisitedPage(ctxKey, payload)
                if (targetPage == 1) {
                    onFirstPageFetchedFromNetwork?.invoke(payload)
                }
                onPageApplied(payload)
                if (!payload.hasNext && cache.getCachedPageNumbersSet(ctxKey).containsAll((1..targetPage).toList())) {
                    reachedEndByPreload = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    onPageLoadError(e)
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPageLoading = false
                    onLoadingChanged(false)
                    emitState()
                }
            }
        }
    }

    fun nextPage() {
        val st = _state.value
        if (st.isPageLoading) return
        if (st.totalPages != null && st.currentPage >= st.totalPages) return
        if (!st.hasNext && cache.getPage(currentContextKey, st.currentPage + 1) == null) return
        loadPage(st.currentPage + 1, forceNetwork = false, preserveCurrentOnEmptyJump = true)
    }

    fun prevPage() {
        val st = _state.value
        if (st.isPageLoading || st.currentPage <= 1) return
        loadPage(st.currentPage - 1, forceNetwork = false)
    }

    fun jumpToPage(requestedPage: Int) {
        if (currentMode == GalleryPaginationMode.CURSOR) return
        val st = _state.value
        val target = GalleryPaginationLogic.clampJumpPage(requestedPage, st.totalPages)
        loadPage(target, forceNetwork = false, preserveCurrentOnEmptyJump = true)
    }

    fun preloadNextPages(requestedCount: Int) {
        if (isPreloading) {
            cancelPreload()
            return
        }
        val ctxKey = currentContextKey
        val fetcher = currentFetcher ?: return
        if (ctxKey.isEmpty()) return

        val clampedCount = GalleryPaginationLogic.clampPreloadPageCount(requestedCount)
        val cachedSet = cache.getCachedPageNumbersSet(ctxKey)
        val knownTotal = cache.getKnownTotalPages(ctxKey)
        val targetPages = GalleryPaginationLogic.computeNextPreloadPages(
            currentPage = activePage,
            count = clampedCount,
            cachedPages = cachedSet,
            totalPages = knownTotal
        )

        if (targetPages.isEmpty()) {
            reachedEndByPreload = true
            preloadError = null
            emitState()
            return
        }

        preloadJob = scope.launch {
            isPreloading = true
            preloadCompleted = 0
            preloadTotal = targetPages.size
            preloadError = null
            reachedEndByPreload = false
            emitState()

            try {
                for ((index, targetPage) in targetPages.withIndex()) {
                    if (!isActive || ctxKey != currentContextKey) break
                    AppLifecycleTracker.suspendUntilForeground()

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

                    val payload = fetcher.invoke(targetPage, cursorUrl)
                    if (ctxKey != currentContextKey) break

                    if (payload.submissions.isEmpty() && !payload.hasNext) {
                        reachedEndByPreload = true
                        break
                    }

                    cache.putPreloadedPage(ctxKey, payload)
                    GalleryThumbnailPreheater.warmPageThumbnails(
                        context = context,
                        submissions = payload.submissions,
                        spec = warmingSpec
                    ) { subId ->
                        cache.markThumbWarmed(ctxKey, targetPage, subId)
                    }
                    if (ctxKey != currentContextKey) break
                    cache.markPagePreheatCompleted(ctxKey, targetPage)
                    preloadCompleted = index + 1
                    if (!payload.hasNext) {
                        reachedEndByPreload = true
                        emitState()
                        break
                    }
                    emitState()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ctxKey == currentContextKey) {
                    preloadError = formatError(e)
                }
            } finally {
                if (ctxKey == currentContextKey) {
                    isPreloading = false
                    emitState()
                }
            }
        }
    }

    fun cancelPreload() {
        cancelPreloadInternal()
        emitState()
    }

    fun clearPreloadError() {
        preloadError = null
        emitState()
    }

    fun invalidateCurrentContext() {
        cancelPreloadInternal()
        pageJob?.cancel()
        if (currentContextKey.isNotEmpty()) {
            cache.clearContext(currentContextKey)
        }
        activePage = 1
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
                val refreshed = fetcher.invoke(1, null)
                cache.putVisitedPage(ctxKey, refreshed)
                return refreshed.nextUrl
            }
        }
        // 回退翻上一页时，下一页条目可能已缓存了 prevUrl
        return cache.getPage(ctxKey, targetPage + 1)?.prevUrl
    }

    private fun emitState() {
        val ctxKey = currentContextKey
        val currentEntry = if (ctxKey.isNotEmpty()) cache.getPage(ctxKey, activePage) else null
        val cachedPages = if (ctxKey.isNotEmpty()) cache.getCachedPageNumbers(ctxKey) else emptyList()
        val cachedCount = if (ctxKey.isNotEmpty()) cache.getCachedWorksCount(ctxKey) else 0
        val totalPages = if (ctxKey.isNotEmpty()) cache.getKnownTotalPages(ctxKey) else null
        val hasNext = when {
            currentEntry != null -> currentEntry.hasNext
            totalPages != null -> activePage < totalPages
            else -> false
        }
        val hasPrev = activePage > 1

        _state.value = GalleryPaginationState(
            contextKey = ctxKey,
            paginationMode = currentMode,
            currentPage = activePage,
            totalPages = totalPages,
            hasNext = hasNext,
            hasPrev = hasPrev,
            isPageLoading = isPageLoading,
            cachedWorksCount = cachedCount,
            cachedPageNumbers = cachedPages,
            isPreloading = isPreloading,
            preloadCompletedPages = preloadCompleted,
            preloadTotalPages = preloadTotal,
            reachedEndByPreload = reachedEndByPreload,
            preloadError = preloadError
        )
    }

    private fun CachedGalleryPage.toPayload(): GalleryPagePayload = GalleryPagePayload(
        page = page,
        submissions = submissions,
        rawCount = rawCount,
        totalPages = totalPages,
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
        private const val PRELOAD_PAGE_THROTTLE_MS = 400L

        fun browseContextKey(filters: SearchFilters, nsfw: Boolean): String {
            val mapStr = filters.toBrowseQueryMap().toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
            return "browse|$mapStr|nsfw=$nsfw"
        }

        fun latestContextKey(nsfw: Boolean): String = "latest|nsfw=$nsfw"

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
