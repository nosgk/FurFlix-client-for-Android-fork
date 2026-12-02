package com.furflix.app.viewmodel

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.furflix.app.R
import com.furflix.app.data.download.DownloadManager
import com.furflix.app.data.local.GalleryPageCache
import com.furflix.app.data.local.GalleryThumbnailPreheater
import com.furflix.app.data.local.ListCacheStore
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.model.GalleryPaginationMode
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = FurRepository.getInstance(application)
    private val listCache = com.furflix.app.data.local.ListCacheStore.getInstance(application)

    private val _browseSubmissions = MutableStateFlow<List<Submission>>(emptyList())
    val browseSubmissions: StateFlow<List<Submission>> = _browseSubmissions.asStateFlow()

    private val _latestSubmissions = MutableStateFlow<List<Submission>>(emptyList())
    val latestSubmissions: StateFlow<List<Submission>> = _latestSubmissions.asStateFlow()

    /** 缓存优先指示：当前列表整页来自本地缓存（下拉刷新后熄灭），供页面提示条展示 */
    private val _browseRestoredFromCache = MutableStateFlow(false)
    val browseRestoredFromCache: StateFlow<Boolean> = _browseRestoredFromCache.asStateFlow()
    private val _latestRestoredFromCache = MutableStateFlow(false)
    val latestRestoredFromCache: StateFlow<Boolean> = _latestRestoredFromCache.asStateFlow()

    private val _searchSubmissions = MutableStateFlow<List<Submission>>(emptyList())
    val searchSubmissions: StateFlow<List<Submission>> = _searchSubmissions.asStateFlow()

    private val _submissionDetails = MutableStateFlow<Map<String, Submission>>(emptyMap())
    val submissionDetails: StateFlow<Map<String, Submission>> = _submissionDetails.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _hasSearched = MutableStateFlow(false)
    val hasSearched: StateFlow<Boolean> = _hasSearched.asStateFlow()

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _searchPresets = MutableStateFlow<List<com.furflix.app.data.model.SearchPreset>>(emptyList())
    val searchPresets: StateFlow<List<com.furflix.app.data.model.SearchPreset>> = _searchPresets.asStateFlow()

    private val _searchFilters = MutableStateFlow(com.furflix.app.data.model.SearchFilters())
    val searchFilters: StateFlow<com.furflix.app.data.model.SearchFilters> = _searchFilters.asStateFlow()

    private val _tagSuggestions = MutableStateFlow<List<String>>(emptyList())
    val tagSuggestions: StateFlow<List<String>> = _tagSuggestions.asStateFlow()

    // 已看帖子的统计缓存（列表卡片浮层的数据源），随详情页加载与收藏动作保持新鲜
    private val cardStatsCache by lazy { com.furflix.app.data.local.CardStatsCache.getInstance(getApplication()) }
    private val _cardStats = MutableStateFlow<Map<String, com.furflix.app.data.model.CardStats>>(emptyMap())
    val cardStats: StateFlow<Map<String, com.furflix.app.data.model.CardStats>> = _cardStats.asStateFlow()

    /**
     * 统计浮层与浏览历史共用一份快照；收藏动作只覆盖计数与标记，展示字段沿用详情解析结果。
     * 字段映射收敛在 CardStats.of（与共享预热器同源），visited 仅由真实到访置 true。
     */
    private fun cardStatsOf(
        sub: Submission,
        favorited: Boolean = sub.isFavorited,
        favorites: Int = sub.favorites,
        visited: Boolean = false
    ): com.furflix.app.data.model.CardStats = com.furflix.app.data.model.CardStats.of(
        sub,
        visited = visited,
        favorited = favorited,
        favorites = favorites
    )

    private var searchTagsJob: kotlinx.coroutines.Job? = null

    fun fetchTagSuggestions(prefix: String) {
        searchTagsJob?.cancel()
        if (prefix.isBlank()) {
            _tagSuggestions.value = emptyList()
            return
        }
        searchTagsJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300) // Debounce 300ms
            _tagSuggestions.value = repository.searchTags(prefix)
        }
    }

    private val _nsfwEnabled = MutableStateFlow(true)
    val nsfwEnabled: StateFlow<Boolean> = _nsfwEnabled.asStateFlow()

    private val _downloadFolder = MutableStateFlow("")
    val downloadFolder: StateFlow<String> = _downloadFolder.asStateFlow()

    // ── 搜索请求生命周期 ──
    // 每次搜索持有唯一 Job 与递增代次号：旧请求被 cancel，迟到的回包按代次
    // 丢弃——杜绝网络异步延迟/回包乱序/状态残留导致的历史搜索词与当前结果
    // 交叉混淆；筛选连续调整走防抖合并，只发最后一次查询。
    private var searchJob: kotlinx.coroutines.Job? = null
    private var loadMoreJob: kotlinx.coroutines.Job? = null
    private var searchGeneration = 0

    /** 重置代次号：仅显式刷新 / 新搜索 / NSFW 翻转 / 深链切换才自增，详情页返回绝不动 */
    private val _browseResetEpoch = MutableStateFlow(0)
    val browseResetEpoch: StateFlow<Int> = _browseResetEpoch.asStateFlow()
    private val _latestResetEpoch = MutableStateFlow(0)
    val latestResetEpoch: StateFlow<Int> = _latestResetEpoch.asStateFlow()
    private val _searchResetEpoch = MutableStateFlow(0)
    val searchResetEpoch: StateFlow<Int> = _searchResetEpoch.asStateFlow()

    /** 浏览/最新/搜索三画廊各自独立的分页、跳页与缩略图预加载控制器（零列表追加侵入）。 */
    private val browsePager by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _browseSubmissions.value = payload.submissions
                _errorMessage.value = null
            },
            onLoadingChanged = { loading ->
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_browseSubmissions.value.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(
                        R.string.error_generic, e.message ?: ""
                    )
                }
            },
            onFirstPageFetchedFromNetwork = { payload ->
                _browseRestoredFromCache.value = false
                viewModelScope.launch {
                    listCache.save(
                        ListCacheStore.KEY_BROWSE,
                        payload.submissions,
                        _nsfwEnabled.value,
                        nextUrl = payload.nextUrl,
                        hasNext = payload.hasNext
                    )
                }
            }
        )
    }

    private val latestPager by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _latestSubmissions.value = payload.submissions
                _errorMessage.value = null
            },
            onLoadingChanged = { loading ->
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_latestSubmissions.value.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(
                        R.string.error_generic, e.message ?: ""
                    )
                }
            },
            onFirstPageFetchedFromNetwork = { payload ->
                _latestRestoredFromCache.value = false
                viewModelScope.launch {
                    listCache.save(
                        ListCacheStore.KEY_LATEST,
                        payload.submissions,
                        _nsfwEnabled.value,
                        nextUrl = payload.nextUrl,
                        hasNext = payload.hasNext
                    )
                }
            }
        )
    }

    private val searchPager by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _searchSubmissions.value = payload.submissions
                if (payload.searchStats != null || payload.page == 1) {
                    _searchQueryStats.value = payload.searchStats
                }
                _errorMessage.value = null
            },
            onLoadingChanged = { loading ->
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_searchSubmissions.value.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(
                        R.string.error_generic, e.message ?: ""
                    )
                }
            }
        )
    }

    val browsePagination: StateFlow<GalleryPaginationState> get() = browsePager.state
    val latestPagination: StateFlow<GalleryPaginationState> get() = latestPager.state
    val searchPagination: StateFlow<GalleryPaginationState> get() = searchPager.state

    fun updateWarmingSpec(tab: Int, spec: ThumbnailWarmingSpec) {
        when (tab) {
            TAB_BROWSE -> browsePager.updateWarmingSpec(spec)
            TAB_LATEST -> latestPager.updateWarmingSpec(spec)
            TAB_SEARCH -> searchPager.updateWarmingSpec(spec)
        }
    }

    fun nextPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.nextPage()
            TAB_LATEST -> latestPager.nextPage()
            TAB_SEARCH -> searchPager.nextPage()
        }
    }

    fun prevPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.prevPage()
            TAB_LATEST -> latestPager.prevPage()
            TAB_SEARCH -> searchPager.prevPage()
        }
    }

    fun jumpToPageForTab(tab: Int, page: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.jumpToPage(page)
            TAB_LATEST -> latestPager.jumpToPage(page)
            TAB_SEARCH -> searchPager.jumpToPage(page)
        }
    }

    fun preloadNextPagesForTab(tab: Int, count: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.preloadNextPages(count)
            TAB_LATEST -> latestPager.preloadNextPages(count)
            TAB_SEARCH -> searchPager.preloadNextPages(count)
        }
    }

    /** 「预热本页」：补齐当前页尚未进缓存的缩略图（不换页、不抓后续页） */
    fun preloadCurrentPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.preloadCurrentPage()
            TAB_LATEST -> latestPager.preloadCurrentPage()
            TAB_SEARCH -> searchPager.preloadCurrentPage()
        }
    }

    fun cancelPreloadForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.cancelPreload()
            TAB_LATEST -> latestPager.cancelPreload()
            TAB_SEARCH -> searchPager.cancelPreload()
        }
    }

    fun clearPreloadErrorForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.clearPreloadError()
            TAB_LATEST -> latestPager.clearPreloadError()
            TAB_SEARCH -> searchPager.clearPreloadError()
        }
    }

    fun retryTabFailure(tab: Int) {
        when (tab) {
            TAB_BROWSE -> browsePager.retryLastFailure()
            TAB_LATEST -> latestPager.retryLastFailure()
            TAB_SEARCH -> searchPager.retryLastFailure()
        }
    }

    fun cancelAllGalleryPreloads() {
        browsePager.cancelPreload()
        latestPager.cancelPreload()
        searchPager.cancelPreload()
    }

    fun updateSearchFilters(filters: com.furflix.app.data.model.SearchFilters) {
        // UI 是最后一个入口：面板里的越界组合（如手动日期只填一半）也在这里
        // 收敛成站点合法入参，请求与持久化读到的都是同一份规范值
        _searchFilters.value = filters.normalized()
        if (_searchQuery.value.isNotEmpty() || filters.hasKeywords || _selectedTab.value == 2) {
            scheduleSearchReload()
        }
    }

    /** 筛选变更触发的重搜：防抖合并，仅最后一次调整真正发起请求。 */
    fun scheduleSearchReload() {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        searchPager.cancelPreload()
        val gen = ++searchGeneration
        searchJob = viewModelScope.launch {
            delay(SEARCH_RELOAD_DEBOUNCE_MS)
            searchOnce(_searchQuery.value, _searchFilters.value, gen)
        }
    }

    private suspend fun searchOnce(
        query: String,
        filters: com.furflix.app.data.model.SearchFilters,
        gen: Int,
        initialPage: Int = 1
    ) {
        if (gen != searchGeneration) return
        val norm = filters.normalized()
        val safePage = initialPage.coerceAtLeast(1)
        val ctxKey = GalleryPaginationController.searchContextKey(query, norm, _nsfwEnabled.value)
        searchPager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.PAGE_NUMBERED
        ) { page, _ ->
            repository.searchWithPagination(query, page, norm)
        }
        _searchSubmissions.value = emptyList()
        _searchQueryStats.value = null
        _searchResetEpoch.update { it + 1 }
        searchPager.invalidateCurrentContext()
        searchPager.loadPage(safePage, forceNetwork = true)
    }

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    // 收藏切换进行中的作品集合：只合并"同一作品"的重复点击（避免 fav/unfav 竞态），
    // 不再用全局闸门静默丢弃——旧实现下任意一件作品在切换，其它作品的爱心点击
    // 都会被吞掉，用户侧表现就是"偶发断触"。
    private val favoritesInFlight = mutableSetOf<String>()
    private val favoritesLock = Any()

    /** 详情同步时间戳：同一作品进入详情页后的远端对齐有节流，避免翻页时刷屏请求。 */
    private val detailSyncedAt = mutableMapOf<String, Long>()
    private val detailSyncLock = Any()

    fun toggleFavorite(postId: String) {
        if (postId.isBlank()) return
        if (!beginFavoriteToggle(postId)) return
        val cached = _submissionDetails.value[postId]
        if (cached != null) {
            if (cached.favUrl.isEmpty()) {
                // 自己的作品/受限帖子没有 fav 按钮：如实无操作，但仍要释放闸门
                endFavoriteToggle(postId)
                return
            }
            applyFavoriteToggle(postId, cached)
            return
        }
        // 详情尚未到手（用户抢在加载完成前点了爱心）：先取回再切换，而不是静默无响应。
        // 底栏收藏按钮本就不依赖详情已加载，这里补齐这一条路径。
        viewModelScope.launch {
            val fetched = try {
                repository.getSubmission(postId)
            } catch (_: Exception) {
                null
            }
            if (fetched != null) {
                _submissionDetails.update { it + (postId to fetched) }
                if (fetched.favUrl.isNotEmpty()) {
                    applyFavoriteToggle(postId, fetched)
                    return@launch
                }
            }
            endFavoriteToggle(postId)
        }
    }

    private fun beginFavoriteToggle(postId: String): Boolean =
        synchronized(favoritesLock) { favoritesInFlight.add(postId) }

    private fun endFavoriteToggle(postId: String) {
        synchronized(favoritesLock) { favoritesInFlight.remove(postId) }
    }

    private fun applyFavoriteToggle(postId: String, details: Submission) {
        val addToFavorites = !details.isFavorited
        val currentFavUrl = details.favUrl
        // 收藏动作不改变“是否到访”的语义：真实浏览过的仍是历史，批量收藏不产生历史
        val wasVisited = _cardStats.value[postId]?.visited ?: false
        // Optimistic update — toggle state + swap the fav/unfav URL
        _submissionDetails.update { current ->
            val newMap = current.toMutableMap()
            newMap[postId] = details.copy(
                isFavorited = addToFavorites,
                favUrl = currentFavUrl.replace(
                    if (addToFavorites) "/unfav/" else "/fav/",
                    if (addToFavorites) "/fav/" else "/unfav/"
                ),
                favorites = details.favorites + (if (addToFavorites) 1 else -1)
            )
            newMap
        }
        viewModelScope.launch {
            // 卡片浮层的数据源与详情页同步更新：乐观写新值，失败回滚后写回原值
            cardStatsCache.put(
                postId,
                cardStatsOf(details, favorited = addToFavorites, favorites = details.favorites + if (addToFavorites) 1 else -1, visited = wasVisited)
            )
            // 「收藏下载全都要」：收藏动作成功提交时自动附带下载（取消收藏不回滚文件）。
            // 下载入队是幂等的（已入队/已下载的作品会被登记表与去重逻辑拦下），不会重复落盘。
            if (addToFavorites) {
                try {
                    val favDownloadAll = repository.favoriteDownloadAllFlow.first()
                    if (favDownloadAll) {
                        com.furflix.app.data.download.DownloadManager.enqueueDownload(
                            getApplication(), postId
                        )
                    }
                } catch (_: Exception) {
                    // 开关读取失败不阻断收藏本身
                }
            }
            try {
                val success = repository.toggleFavorite(currentFavUrl)
                if (!success) {
                    // Revert on failure
                    _submissionDetails.update { current ->
                        val newMap = current.toMutableMap()
                        newMap[postId] = details
                        newMap
                    }
                    cardStatsCache.put(postId, cardStatsOf(details, visited = wasVisited))
                }
            } catch (_: Exception) {
                _submissionDetails.update { current ->
                    val newMap = current.toMutableMap()
                    newMap[postId] = details
                    newMap
                }
                cardStatsCache.put(postId, cardStatsOf(details, visited = wasVisited))
            }
            endFavoriteToggle(postId)
        }
    }

    /**
     * 进入作品详情页时与网页端对齐收藏状态：后台重抓一次详情，只把收藏相关字段
     * （isFavorited / favUrl / favorites）并回内存，不动正文与其它字段——避免把
     * 用户正在切换的乐观状态或已取到的正文覆盖掉。
     *
     * 按作品节流 [DETAIL_SYNC_TTL_MS]：翻页浏览时相邻页会被反复进入，不节流会刷屏请求。
     */
    fun syncSubmissionFromRemote(postId: String) {
        if (postId.isBlank()) return
        val now = System.currentTimeMillis()
        synchronized(detailSyncLock) {
            val last = detailSyncedAt[postId] ?: 0L
            if (now - last < DETAIL_SYNC_TTL_MS) return
            detailSyncedAt[postId] = now
        }
        viewModelScope.launch {
            val fresh = try {
                repository.getSubmission(postId, loadStoryText = false)
            } catch (_: Exception) {
                null
            } ?: return@launch
            // 正在切换收藏时不回写，避免把乐观状态顶回旧值
            if (synchronized(favoritesLock) { postId in favoritesInFlight }) return@launch
            _submissionDetails.update { current ->
                val existing = current[postId] ?: return@update current + (postId to fresh)
                current + (postId to existing.copy(
                    isFavorited = fresh.isFavorited,
                    favUrl = fresh.favUrl,
                    favorites = fresh.favorites
                ))
            }
        }
    }

    fun setSelectedTab(tab: Int) {
        if (_selectedTab.value != tab) {
            cancelAllGalleryPreloads()
        }
        _selectedTab.value = tab
    }

    fun resetSearch() {
        searchPager.cancelPreload()
        _hasSearched.value = false
        _searchQuery.value = ""
        _searchSubmissions.value = emptyList()
        _searchQueryStats.value = null
        _searchFilters.value = com.furflix.app.data.model.SearchFilters()
    }

    fun clearRecentSearches() {
        viewModelScope.launch { repository.saveRecentSearches(emptyList()) }
    }

    fun clearCardStats() {
        viewModelScope.launch { cardStatsCache.clear() }
    }

    /**
     * 视口优先统计预热（随 UI 作用域取消）：仅在停滚稳态后为可视卡片回填统计与详情缓存，
     * 滑走或离开页面即刻中止排队请求。
     */
    suspend fun warmVisibleStats(ids: List<String>) {
        if (ids.isEmpty()) return
        com.furflix.app.data.local.CardStatsPrefetcher.prefetch(
            getApplication(),
            ids
        ) { batch ->
            _submissionDetails.update { current -> current + batch }
        }
    }

    /** 手动触发的有限批统计预热（例如“浏览历史”显式下拉刷新首屏）。 */
    fun prefetchSubmissionStats(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { warmVisibleStats(ids) }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch {
            val currentList = repository.loadRecentSearches().toMutableList()
            currentList.remove(query)
            repository.saveRecentSearches(currentList)
        }
    }

    /** 完整检索预设（名称+查询词+筛选快照）：新的在前，按内容去重，上限 20。 */
    fun addSearchPreset(name: String, query: String, filters: com.furflix.app.data.model.SearchFilters) {
        val trimmedQuery = query.trim()
        val resolvedName = name.trim().ifEmpty { trimmedQuery }
        if (resolvedName.isEmpty()) return
        viewModelScope.launch {
            repository.saveSearchPresets(
                (listOf(com.furflix.app.data.model.SearchPreset(resolvedName, trimmedQuery, filters)) + _searchPresets.value)
                    .distinctBy { it.query to it.filters }
                    .take(20)
            )
        }
    }

    fun removeSearchPreset(preset: com.furflix.app.data.model.SearchPreset) {
        viewModelScope.launch {
            repository.saveSearchPresets(_searchPresets.value - preset)
        }
    }

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _username = MutableStateFlow("")
    val username: StateFlow<String> = _username.asStateFlow()

    private var browsePage = 1
    private var latestPage = 1
    private var searchPage = 1
    private var watchlistPage = 1

    private var browseHasMore = true
    private var latestHasMore = true
    private var searchHasMore = true
    private var watchlistHasMore = true

    /** 浏览 tab 进行中会话的筛选快照（loadBrowse 时取值，翻页沿用同一份）。 */
    private var browseActiveFilters = com.furflix.app.data.model.SearchFilters()

    companion object {
        const val TAB_BROWSE = 0
        const val TAB_LATEST = 1
        const val TAB_SEARCH = 2
        const val TAB_WATCHLIST = 3
        const val TAB_PROFILE = TAB_WATCHLIST

        /** 筛选连续调整的防抖窗口：最后一次调整后 450ms 才真正发请求。 */
        private const val SEARCH_RELOAD_DEBOUNCE_MS = 450L

        /** 同一作品进入详情页后的收藏状态远端对齐节流窗口：窗口内不重复抓取。 */
        private const val DETAIL_SYNC_TTL_MS = 30_000L

        /**
         * 详情页作者画廊：定位当前作品最多下探的页数（FA 主画廊 48 件/页）。
         * 命中目标即提前结束；上限只兜底超大画廊，避免入页触发无界批量抓取。
         */
        const val AUTHOR_GALLERY_LOCATE_MAX_PAGES = 12
    }

    init {
        com.furflix.app.data.local.TagsDatabase.getInstance(application).prefetch()
        viewModelScope.launch {
            val initialNsfw = repository.nsfwEnabledFlow.first()
            _nsfwEnabled.value = initialNsfw
            // Restore last-used search filters (order/range/types/keywords survive
            // restarts), then re-apply the NSFW gate — the sfw cookie outranks
            // remembered rating checkboxes.
            val restoredFilters = repository.loadLastSearchFilters()
                ?: com.furflix.app.data.model.SearchFilters()
            _searchFilters.value = restoredFilters.copy(
                ratingMature = initialNsfw,
                ratingAdult = initialNsfw
            )

            val defaultTab = repository.defaultTabFlow.first()
            _selectedTab.value = defaultTab
            // Trigger load based on default tab（缓存优先：本地有就先出，不自动联网）
            when (defaultTab) {
                0 -> loadBrowse(allowCacheRestore = true)
                1 -> loadLatest(allowCacheRestore = true)
            }
        }
        _isLoggedIn.value = FurAffinityScraper.isLoggedIn()
        viewModelScope.launch {
            cardStatsCache.flow.collect { _cardStats.value = it }
        }
        viewModelScope.launch {
            repository.recentSearchesFlow.collect {
                _recentSearches.value = it
            }
        }
        viewModelScope.launch {
            repository.searchPresetsFlow.collect {
                _searchPresets.value = it
            }
        }
        viewModelScope.launch {
            repository.downloadFolderFlow.collect {
                _downloadFolder.value = it
            }
        }
        viewModelScope.launch {
            repository.nsfwEnabledFlow.collect { nsfw ->
                val changed = _nsfwEnabled.value != nsfw
                _nsfwEnabled.value = nsfw
                if (changed) {
                    _searchFilters.value = _searchFilters.value.copy(
                        ratingMature = nsfw,
                        ratingAdult = nsfw
                    )
                }
                if (changed && hasInitialized) {
                    when (_selectedTab.value) {
                        TAB_BROWSE -> loadBrowse()
                        TAB_LATEST -> loadLatest()
                        TAB_SEARCH -> loadSearch(_searchQuery.value)
                        TAB_WATCHLIST -> { /* Profile handles its own refresh */ }
                    }
                }
            }
        }
    }

    fun toggleNsfw() {
        val target = !_nsfwEnabled.value
        com.furflix.app.data.log.AppLog.info("Session", "NSFW preference toggled -> $target")
        viewModelScope.launch {
            repository.saveNsfwEnabled(target)
        }
    }

    private var hasInitialized = false

    /** 会话 cookie 恢复是否已完成（深链导航在它完成前挂起，防首屏访客态误判） */
    private val _authRestored = MutableStateFlow(false)
    val authRestored: StateFlow<Boolean> = _authRestored.asStateFlow()

    fun tryAutoLogin() {
        if (hasInitialized) return
        hasInitialized = true
        viewModelScope.launch {
            try {
                val success = repository.loadSavedCookies()
                if (success) {
                    _isLoggedIn.value = true
                    _username.value = repository.getUsername()
                    com.furflix.app.data.log.AppLog.info(
                        "Session",
                        "Restored saved session for user=${_username.value}"
                    )
                    if (_browseSubmissions.value.isEmpty()) {
                        loadBrowse()
                    }
                } else {
                    com.furflix.app.data.log.AppLog.info("Session", "No active saved session; browsing as guest")
                    if (_browseSubmissions.value.isEmpty()) {
                        loadBrowse()
                    }
                }
            } finally {
                // 无论成功/失败都释放深链导航：冷启动深链的用户页 VM 构造时
                // cookie 已就位，不再出现"需手动刷新一次才显示"的竞态
                _authRestored.value = true
            }
        }
    }

    fun loginWithCookies(cookies: String, webViewUsername: String = "") {
        com.furflix.app.data.log.AppLog.info(
            "Session",
            "Updating session cookies from WebView (hintUser=$webViewUsername)"
        )
        FurAffinityScraper.setCookiesFromWebView(cookies)
        com.furflix.app.data.remote.FurSession.onCloudflareClearanceIssued(getApplication())
        FurAffinityScraper.evictConnectionPool()
        com.furflix.app.ui.components.ImageLoaderFactory.evictConnectionPool()
        viewModelScope.launch {
            var name = webViewUsername
            if (name.isEmpty() || name == "Logged in") {
                val fetchedName = FurAffinityScraper.verifyLoginAndGetUsername()
                if (!fetchedName.isNullOrEmpty()) {
                    name = fetchedName
                } else {
                    name = "Logged in"
                }
            }
            repository.saveCookiesFromWebView(cookies, name)
            _isLoggedIn.value = true
            _username.value = name
            com.furflix.app.data.log.AppLog.info("Session", "WebView login active for user=$name")
            
            when (_selectedTab.value) {
                TAB_BROWSE -> loadBrowse()
                TAB_LATEST -> loadLatest()
                TAB_SEARCH -> loadSearch(_searchQuery.value)
                TAB_WATCHLIST -> { /* Profile handles its own refresh */ }
                else -> loadBrowse()
            }
        }
    }

    /**
     * 浏览 tab 加载：[allowCacheRestore]（首次进入/冷启动）时先吃本地缓存，
     * 命中即零流量出列表、不发网络请求；下拉刷新/NSFW 翻转/登录态变化走网络
     * 并整页回写缓存——缓存优先，刷新即校验。
     */
    fun loadBrowse(allowCacheRestore: Boolean = false) {
        browsePage = 1
        browseHasMore = true
        _errorMessage.value = null
        // 浏览 tab 的筛选快照：一次会话内用同一份，搜索 tab 的筛选调整不再静默改写进行中的浏览会话
        browseActiveFilters = _searchFilters.value
        val activeFilters = browseActiveFilters
        val nsfw = _nsfwEnabled.value
        val ctxKey = GalleryPaginationController.browseContextKey(activeFilters, nsfw)
        browsePager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.PAGE_NUMBERED
        ) { page, _ ->
            repository.getBrowseWithPagination(page, activeFilters)
        }
        viewModelScope.launch {
            if (allowCacheRestore) {
                val snapshot = listCache.loadSnapshot(ListCacheStore.KEY_BROWSE, nsfw)
                if (snapshot != null && _browseSubmissions.value.isEmpty()) {
                    browsePager.seedFromCacheStore(ctxKey, snapshot)
                    _browseRestoredFromCache.value = true
                    return@launch
                }
            } else {
                _browseResetEpoch.update { it + 1 }
            }
            _isLoading.value = true
            browsePager.invalidateCurrentContext()
            browsePager.loadPage(1, forceNetwork = true)
        }
    }

    /** 深链 /browse/ 直达：应用白名单校验过的筛选与页码并重置滚动位置。 */
    fun applyBrowseDeepLink(filters: com.furflix.app.data.model.SearchFilters, page: Int = 1) {
        val norm = filters.normalized()
        _searchFilters.value = norm
        browseActiveFilters = norm
        browsePage = page.coerceAtLeast(1)
        _errorMessage.value = null
        _browseResetEpoch.update { it + 1 }
        val nsfw = _nsfwEnabled.value
        val ctxKey = GalleryPaginationController.browseContextKey(norm, nsfw)
        browsePager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.PAGE_NUMBERED
        ) { p, _ ->
            repository.getBrowseWithPagination(p, norm)
        }
        _isLoading.value = true
        browsePager.invalidateCurrentContext()
        browsePager.loadPage(browsePage, forceNetwork = true)
    }

    /** 最新 tab 加载：缓存优先语义同 [loadBrowse]（Latest 为站点 SID 游标翻页制）。 */
    fun loadLatest(allowCacheRestore: Boolean = false) {
        latestPage = 1
        latestHasMore = true
        _errorMessage.value = null
        val nsfw = _nsfwEnabled.value
        val ctxKey = GalleryPaginationController.latestContextKey(nsfw)
        latestPager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.CURSOR
        ) { page, cursorUrl ->
            repository.getLatestWithPagination(page, cursorUrl)
        }
        viewModelScope.launch {
            if (allowCacheRestore) {
                val snapshot = listCache.loadSnapshot(ListCacheStore.KEY_LATEST, nsfw)
                if (snapshot != null && _latestSubmissions.value.isEmpty()) {
                    latestPager.seedFromCacheStore(ctxKey, snapshot)
                    _latestRestoredFromCache.value = true
                    return@launch
                }
            } else {
                _latestResetEpoch.update { it + 1 }
            }
            _isLoading.value = true
            latestPager.invalidateCurrentContext()
            latestPager.loadPage(1, forceNetwork = true)
        }
    }

    private val _batchFavoriteRunning = MutableStateFlow(false)

    /**
     * 批量收藏/取消收藏：逐帖确保详情已解析（favUrl 必须来自详情页的 +Fav/-Fav 按钮），
     * 已达目标状态的帖子跳过（绝不反向操作），网络结果逐项计数。
     * 不再复用单帖 toggleFavorite 的全局互斥——旧实现里批量循环 300ms 间隔小于一次
     * 抓详情+收藏的耗时，后续项会被互斥锁静默丢弃却照常计入"已收藏"，正是
     * "部分作品没收藏上"的根因。串行 + 每次真实网络动作后 300ms 间隔容错 FA 速率。
     */
    private fun runBatchFavorite(postIds: List<String>, targetFavorited: Boolean) {
        if (_batchFavoriteRunning.value || postIds.isEmpty()) return
        viewModelScope.launch {
            _batchFavoriteRunning.value = true
            var succeeded = 0
            var already = 0
            var failed = 0
            for (id in postIds) {
                try {
                    var details = _submissionDetails.value[id]
                    if (details == null) {
                        repository.getSubmission(id)?.let { fetched ->
                            details = fetched
                            _submissionDetails.update { it + (id to fetched) }
                        }
                    }
                    val current = details
                    if (current == null || current.favUrl.isEmpty()) {
                        // 自己的作品/受限帖子没有 fav 按钮，只能如实计为失败
                        failed++
                    } else if (current.isFavorited == targetFavorited) {
                        already++
                    } else {
                        // fav/unfav 共用同一 CSRF key，方向由 URL 段互换表达
                        val targetUrl = if (targetFavorited) {
                            current.favUrl.replace("/unfav/", "/fav/")
                        } else {
                            current.favUrl.replace("/fav/", "/unfav/")
                        }
                        if (repository.toggleFavorite(targetUrl)) {
                            succeeded++
                            // 「收藏下载全都要」批量链路：真正收藏成功的逐件入队下载
                            // （enqueueDownload 幂等，重复调用不重复落盘）
                            if (targetFavorited) {
                                try {
                                    if (repository.favoriteDownloadAllFlow.first()) {
                                        com.furflix.app.data.download.DownloadManager.enqueueDownload(
                                            getApplication(), id
                                        )
                                    }
                                } catch (_: Exception) { }
                            }
                            // 收藏动作不改变"是否到访"的语义：预热/历史归属原样保留
                            val wasVisited = _cardStats.value[id]?.visited ?: false
                            val updated = current.copy(
                                isFavorited = targetFavorited,
                                favUrl = targetUrl,
                                favorites = current.favorites + if (targetFavorited) 1 else -1
                            )
                            _submissionDetails.update { it + (id to updated) }
                            cardStatsCache.put(id, cardStatsOf(updated, visited = wasVisited))
                        } else {
                            failed++
                        }
                        delay(300)
                    }
                } catch (_: Exception) {
                    failed++
                }
            }
            _batchFavoriteRunning.value = false
            val app = getApplication<Application>()
            val message = when {
                succeeded > 0 && already > 0 -> app.getString(
                    if (targetFavorited) R.string.toast_batch_favorite_done_with_already
                    else R.string.toast_batch_unfavorite_done_with_already,
                    succeeded, already
                )
                succeeded > 0 -> app.getString(
                    if (targetFavorited) R.string.toast_batch_favorite_done
                    else R.string.toast_batch_unfavorite_done,
                    succeeded
                )
                already > 0 && failed == 0 -> app.getString(R.string.toast_batch_favorite_already_only, already)
                failed > 0 -> app.getString(R.string.toast_batch_favorite_failed, failed)
                else -> null
            }
            if (message != null) {
                Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 批量收藏：只对未收藏的帖子发 +fav，已收藏的跳过不反操作 */
    fun batchFavorite(postIds: List<String>) = runBatchFavorite(postIds, targetFavorited = true)

    /** 批量取消收藏（"我的-收藏"栏多选用）：只对已收藏的帖子发 -fav */
    fun batchUnfavorite(postIds: List<String>) = runBatchFavorite(postIds, targetFavorited = false)

    /** 批量移除浏览历史：visited 置 false（统计浮层保留，仅退出历史栏），供"我的-历史"多选使用 */
    fun removeHistoryEntries(postIds: List<String>) {
        if (postIds.isEmpty()) return
        viewModelScope.launch {
            val snapshot = _cardStats.value
            for (id in postIds) {
                snapshot[id]?.let { cardStatsCache.put(id, it.copy(visited = false)) }
            }
        }
    }

    /**
     * 相邻页预取（可在 UI LaunchedEffect 内随翻页/退出取消）：解析详情并预热原图。
     */
    suspend fun prefetchSubmissionSuspend(postId: String) {
        if (postId.isBlank()) return
        if (_submissionDetails.value[postId] == null) {
            try {
                val sub = repository.getSubmission(postId)
                if (sub != null) {
                    _submissionDetails.update { it + (postId to sub) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 相邻预取失败不影响当前作品展示
                com.furflix.app.data.log.AppLog.debug(
                    "MainViewModel",
                    "adjacent prefetch skipped: ${e.javaClass.simpleName}"
                )
            }
        }
        val sub = _submissionDetails.value[postId]
        if (sub?.fullImageUrl?.isNotEmpty() == true) {
            val request = coil3.request.ImageRequest.Builder(getApplication())
                .data(sub.fullImageUrl)
                .build()
            com.furflix.app.ui.components.ImageLoaderFactory
                .getInstance(getApplication())
                .enqueue(request)
        }
    }

    /** 点按卡片立即预热详情（不阻塞跳转动画）。 */
    fun prefetchSubmission(postId: String) {
        if (postId.isBlank()) return
        viewModelScope.launch { prefetchSubmissionSuspend(postId) }
    }

    // ── 详情页「作者画廊」共享队列 ────────────────────────────────────────────
    // 条带与「从条带点进去的详情页 Pager」共用同一份有序列表：条带据此把当前作品定位到
    // 作者画廊真实分页位置；Pager 据此拿到相邻作品（左右滑动切换上/下一件）。抓取严格按
    // 站点分页顺序推进（第 1 页起，48 件/页），命中目标即停，未命中则继续下探到上限。

    private val _authorGalleryFeeds =
        MutableStateFlow<Map<String, com.furflix.app.data.model.AuthorGalleryFeed>>(emptyMap())
    val authorGalleryFeeds: StateFlow<Map<String, com.furflix.app.data.model.AuthorGalleryFeed>> =
        _authorGalleryFeeds.asStateFlow()

    // 每个作者同时只跑一条抓取链：条带与 Pager 会重复请求同一份 feed，串成单飞避免翻倍流量
    private val authorGalleryJobs =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    private fun updateAuthorGalleryFeed(
        key: String,
        transform: (com.furflix.app.data.model.AuthorGalleryFeed) -> com.furflix.app.data.model.AuthorGalleryFeed
    ) {
        _authorGalleryFeeds.update { current ->
            val feed = current[key] ?: com.furflix.app.data.model.AuthorGalleryFeed()
            current + (key to transform(feed))
        }
    }

    /**
     * 定位当前作品：从 feed 尚未抓过的页继续，直到命中 [targetPostId]、到末页或达到上限。
     * 队列里已有该作品时零请求返回。
     */
    fun locateAuthorGallery(username: String, targetPostId: String) {
        val key = com.furflix.app.data.model.authorGalleryFeedKey(username)
        if (key.isEmpty() || targetPostId.isBlank()) return
        val feed = _authorGalleryFeeds.value[key]
        if (feed?.items?.any { it.id == targetPostId } == true) return
        if (feed?.hasMore == false) return
        if (authorGalleryJobs[key]?.isActive == true) return
        val startPage = feed?.nextPage ?: 1
        authorGalleryJobs[key] = viewModelScope.launch {
            runAuthorGalleryFetch(key, username, startPage, targetPostId)
        }
    }

    /** 条带滚到尾端 / Pager 接近队列尾部时，按需再抓一页。 */
    fun extendAuthorGallery(username: String) {
        val key = com.furflix.app.data.model.authorGalleryFeedKey(username)
        if (key.isEmpty()) return
        val feed = _authorGalleryFeeds.value[key] ?: return
        if (!feed.hasMore || feed.loading) return
        if (authorGalleryJobs[key]?.isActive == true) return
        authorGalleryJobs[key] = viewModelScope.launch {
            runAuthorGalleryFetch(key, username, feed.nextPage, targetPostId = null, maxPages = 1)
        }
    }

    private suspend fun runAuthorGalleryFetch(
        key: String,
        username: String,
        startPage: Int,
        targetPostId: String?,
        maxPages: Int = AUTHOR_GALLERY_LOCATE_MAX_PAGES
    ) {
        updateAuthorGalleryFeed(key) { it.copy(loading = true) }
        var page = startPage.coerceAtLeast(1)
        var hasMore = _authorGalleryFeeds.value[key]?.hasMore ?: true
        var fetched = 0
        var located: String? = null
        try {
            while (hasMore && fetched < maxPages) {
                val payload = try {
                    repository.getUserGalleryWithPagination(username, page)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                // 网络/CF 失败：保留 hasMore，等下次滚动或重新进页再试
                if (payload == null) break
                val batch = payload.submissions
                fetched++
                if (batch.isEmpty()) {
                    hasMore = false
                    break
                }
                page++
                hasMore = payload.hasNext
                if (targetPostId != null && batch.any { it.id == targetPostId }) {
                    located = targetPostId
                }
                updateAuthorGalleryFeed(key) { feed ->
                    feed.copy(
                        items = (feed.items + batch).distinctBy { it.id },
                        nextPage = page,
                        hasMore = hasMore,
                        locatedPostId = located ?: feed.locatedPostId
                    )
                }
                if (located != null) break
            }
        } finally {
            updateAuthorGalleryFeed(key) { it.copy(loading = false, hasMore = hasMore) }
        }
    }

    /**
     * 服务端检索统计（#query-stats：逐词命中 + 结果区间 + 耗时）。
     * 随一次搜索原子更新；null = 尚无/已失效。取代旧的逐词全量搜索假计数。
     */
    private val _searchQueryStats = MutableStateFlow<com.furflix.app.data.model.SearchQueryStats?>(null)
    val searchQueryStats: StateFlow<com.furflix.app.data.model.SearchQueryStats?> =
        _searchQueryStats.asStateFlow()

    /**
     * 发起一次全新搜索：原子替换 (查询词, 筛选)，取消旧请求，
     * 旧回包按代次号丢弃——单次查询逻辑独立闭环。
     */
    fun loadSearch(
        query: String,
        filters: com.furflix.app.data.model.SearchFilters? = null,
        initialPage: Int = 1
    ) {
        if (filters != null) _searchFilters.value = filters.normalized()
        val currentFilters = _searchFilters.value.normalized()
        if (query.isBlank() && !currentFilters.hasKeywords) return
        val safePage = initialPage.coerceAtLeast(1)
        _searchQuery.value = query
        _hasSearched.value = true
        searchPage = safePage
        searchHasMore = true

        val trimmed = query.trim()
        val itemsToAdd = mutableListOf<String>()
        if (trimmed.isNotEmpty()) itemsToAdd.add(trimmed)
        itemsToAdd.addAll(currentFilters.keywords)
        itemsToAdd.addAll(currentFilters.genders)

        // Remember the filter set for the next launch (prefills the panels only;
        // nothing is auto-researched on startup).
        viewModelScope.launch { repository.saveSearchFilters(currentFilters) }

        if (itemsToAdd.isNotEmpty()) {
            viewModelScope.launch {
                itemsToAdd.reversed().forEach { item ->
                    repository.addRecentSearch(item)
                }
            }
        }

        searchJob?.cancel()
        loadMoreJob?.cancel()
        val gen = ++searchGeneration
        searchJob = viewModelScope.launch {
            searchOnce(query, currentFilters, gen, safePage)
        }
    }

    /**
     * 错误卡「重试」专用：用当前查询/筛选快照直接重跑一次搜索管线。
     * 不走 loadSearch 的空查询守卫（重试时查询词可能为空、但上次是带筛选发起的，
     * 被守卫吞掉就变成"点了没反应、也没有加载动画"），也不重复写最近搜索记录。
     * searchOnce 自身会置 _isLoading=true 并清 errorMessage，UI 骨架随即出现。
     */
    fun retrySearch() {
        val f = _searchFilters.value
        if (_searchQuery.value.isBlank() && !f.hasKeywords && !f.hasBrowseFilters && !_hasSearched.value) return
        _hasSearched.value = true
        _errorMessage.value = null
        _isLoading.value = true
        searchPage = 1
        searchHasMore = true
        searchJob?.cancel()
        loadMoreJob?.cancel()
        val gen = ++searchGeneration
        searchJob = viewModelScope.launch {
            searchOnce(_searchQuery.value, f, gen)
        }
    }

    fun loadWatchlist() {
        watchlistPage = 1
        watchlistHasMore = true
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val result = repository.getWatchlist(1)
                _browseSubmissions.value = result // shared with Profile tab
                if (result.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.error_watchlist_empty)
                }
            } catch (e: Exception) {
                _errorMessage.value = getApplication<Application>().getString(
                    R.string.error_login_required, e.message ?: ""
                )
            }
            _isLoading.value = false
        }
    }

    fun loadMore() {
        nextPageForTab(_selectedTab.value)
    }

    fun loadSubmission(postId: String) {
        _submissionDetails.value[postId]?.let { cached ->
            // 已在内存：不重复抓取，但仍把浏览历史/统计顶到最新；真实到访 → visited
            viewModelScope.launch { cardStatsCache.put(postId, cardStatsOf(cached, visited = true)) }
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val result = repository.getSubmission(postId)
                if (result != null) {
                    _submissionDetails.update { currentMap ->
                        val newMap = currentMap.toMutableMap()
                        newMap[postId] = result
                        newMap
                    }
                    cardStatsCache.put(postId, cardStatsOf(result, visited = true))
                } else {
                    _errorMessage.value = getApplication<Application>().getString(R.string.error_load_details)
                }
            } catch (e: Exception) {
                _errorMessage.value = when (e) {
                    // CF 封禁/限流错误页：本地化文案，别把技术性异常消息直接甩给用户
                    is com.furflix.app.data.remote.CloudflareBlockedException ->
                        getApplication<Application>().getString(R.string.error_cloudflare_blocked, e.status)
                    else -> e.message
                        ?: getApplication<Application>().getString(R.string.error_unknown)
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    /**
     * 下载一件作品：仅入队 DownloadManager（进度/速度/状态由任务流承载）。
     * 下载方式分流：original = 下载原件（d.furaffinity.net，无下载锚点回落展示
     * 文件）；copy（默认）= 复制详情页正式载入的展示文件。
     */
    fun downloadImage(sub: Submission) {
        viewModelScope.launch {
            val method = repository.downloadMethodFlow.first()
            val url = if (method == FurRepository.DOWNLOAD_METHOD_ORIGINAL) {
                sub.fileUrl.ifEmpty { sub.fullImageUrl }
            } else {
                sub.fullImageUrl
            }
            if (url.isEmpty()) return@launch
            DownloadManager.enqueue(
                context = getApplication(),
                submissionId = sub.id,
                url = url,
                author = sub.author,
                title = sub.title
            )
        }
    }

    fun logout() {
        viewModelScope.launch {
            cancelAllGalleryPreloads()
            GalleryPageCache.clearAll(getApplication())
            repository.logout()
            _isLoggedIn.value = false
            _username.value = ""
            _browseSubmissions.value = emptyList()
            _latestSubmissions.value = emptyList()
            _searchSubmissions.value = emptyList()
            _browseRestoredFromCache.value = false
            _latestRestoredFromCache.value = false
        }
    }

    // --- Cache management ---
    private val _cacheSize = MutableStateFlow("Calculating...")
    val cacheSize: StateFlow<String> = _cacheSize.asStateFlow()

    private val _isClearingCache = MutableStateFlow(false)
    val isClearingCache: StateFlow<Boolean> = _isClearingCache.asStateFlow()

    fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val cacheDir = getApplication<Application>().cacheDir.resolve("image_cache")
            val sizeBytes = cacheDir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
            val formatted = when {
                sizeBytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.1f GB", sizeBytes / 1_073_741_824.0)
                sizeBytes >= 1_048_576L     -> String.format(java.util.Locale.US, "%.1f MB", sizeBytes / 1_048_576.0)
                sizeBytes >= 1_024L         -> String.format(java.util.Locale.US, "%.1f KB", sizeBytes / 1_024.0)
                else                        -> "$sizeBytes B"
            }
            _cacheSize.value = formatted
        }
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    fun clearImageCache() {
        viewModelScope.launch(Dispatchers.IO) {
            _isClearingCache.value = true
            try {
                // Clear memory + disk cache via factory reset
                com.furflix.app.ui.components.ImageLoaderFactory.reset()
                GalleryPageCache.clearAll(getApplication())
                GalleryThumbnailPreheater.clear()

                // Delete the cache directory entirely
                val cacheDir = getApplication<Application>().cacheDir.resolve("image_cache")
                cacheDir.deleteRecursively()
                cacheDir.mkdirs()

                // Rebuild global Coil loader with fresh caches
                val ctx = getApplication<Application>()
                val newLoader = com.furflix.app.ui.components.ImageLoaderFactory.getInstance(ctx)
                    .newBuilder()
                    .build()
                coil3.SingletonImageLoader.setUnsafe(newLoader)

                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, ctx.getString(R.string.toast_cache_cleared), Toast.LENGTH_SHORT).show()
                }
            } finally {
                _isClearingCache.value = false
                refreshCacheSize()
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun setDownloadFolder(folder: String) {
        viewModelScope.launch {
            repository.saveDownloadFolder(folder)
        }
    }
}
