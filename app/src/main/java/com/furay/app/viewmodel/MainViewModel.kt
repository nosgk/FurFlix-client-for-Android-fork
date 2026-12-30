package com.furay.app.viewmodel

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.furay.app.R
import com.furay.app.data.download.DownloadManager
import com.furay.app.data.local.GalleryPageCache
import com.furay.app.data.local.GalleryThumbnailPreheater
import com.furay.app.data.local.ListCacheStore
import com.furay.app.data.local.RecommendationSignalStore
import com.furay.app.data.local.ThumbnailWarmingSpec
import com.furay.app.data.model.BrowseFeedMode
import com.furay.app.data.model.ExplorationLevel
import com.furay.app.data.model.GalleryPaginationMode
import com.furay.app.data.model.GalleryPaginationState
import com.furay.app.data.model.LocalRecommendationEngine
import com.furay.app.data.model.LocalTagProfile
import com.furay.app.data.model.RecommendationFeedStatus
import com.furay.app.data.model.RecommendationProfileInsight
import com.furay.app.data.model.RecommendationSignalSource
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.FurAffinityScraper
import com.furay.app.data.repository.FurRepository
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
    private val listCache = com.furay.app.data.local.ListCacheStore.getInstance(application)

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

    /** 按作品 ID 隔离的详情加载与错误态：防止首页/搜索等共享 isLoading 误把详情页打回黑屏。 */
    private val _loadingSubmissionIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingSubmissionIds: StateFlow<Set<String>> = _loadingSubmissionIds.asStateFlow()

    private val _submissionErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val submissionErrors: StateFlow<Map<String, String>> = _submissionErrors.asStateFlow()

    /** 非组合期首帧快照读取：用于 scoped `.collectAsState(initial = ...)`，避开 StateFlowValueCalledInComposition 告警。 */
    fun peekSubmission(postId: String): Submission? = _submissionDetails.value[postId]
    fun peekSubmissionError(postId: String): String? = _submissionErrors.value[postId]
    fun peekAuthorGalleryFeed(feedKey: String): com.furay.app.data.model.AuthorGalleryFeed? =
        _authorGalleryFeeds.value[feedKey]

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** 分页签独立加载与错误态：防止最新/搜索/详情页的加载或报错串台覆盖「浏览」页。 */
    private val _browseLoading = MutableStateFlow(false)
    val browseLoading: StateFlow<Boolean> = _browseLoading.asStateFlow()
    private val _latestLoading = MutableStateFlow(false)
    val latestLoading: StateFlow<Boolean> = _latestLoading.asStateFlow()
    private val _searchLoading = MutableStateFlow(false)
    val searchLoading: StateFlow<Boolean> = _searchLoading.asStateFlow()

    private val _browseErrorMessage = MutableStateFlow<String?>(null)
    val browseErrorMessage: StateFlow<String?> = _browseErrorMessage.asStateFlow()
    private val _latestErrorMessage = MutableStateFlow<String?>(null)
    val latestErrorMessage: StateFlow<String?> = _latestErrorMessage.asStateFlow()
    private val _searchErrorMessage = MutableStateFlow<String?>(null)
    val searchErrorMessage: StateFlow<String?> = _searchErrorMessage.asStateFlow()

    private val recommendationStore by lazy { RecommendationSignalStore.getInstance(getApplication()) }
    private val _personalizedRecommendationsEnabled = MutableStateFlow(true)
    val personalizedRecommendationsEnabled: StateFlow<Boolean> =
        _personalizedRecommendationsEnabled.asStateFlow()

    private val _browseFeedMode = MutableStateFlow(BrowseFeedMode.FOR_YOU)
    val browseFeedMode: StateFlow<BrowseFeedMode> = _browseFeedMode.asStateFlow()

    private val _recommendationStatus = MutableStateFlow(RecommendationFeedStatus())
    val recommendationStatus: StateFlow<RecommendationFeedStatus> = _recommendationStatus.asStateFlow()

    private val _profileInsight = MutableStateFlow<RecommendationProfileInsight?>(null)
    val profileInsight: StateFlow<RecommendationProfileInsight?> = _profileInsight.asStateFlow()
    private var profileRefreshJob: kotlinx.coroutines.Job? = null

    data class FavoritesImportProgress(
        val isRunning: Boolean = false,
        val pagesScanned: Int = 0,
        val maxPages: Int = 3,
        val itemsFound: Int = 0,
        val detailsFetched: Int = 0,
        val detailsTotal: Int = 0,
        val importedCount: Int = 0,
        val completed: Boolean = false,
        val errorMessage: String? = null
    )

    private val _favoritesImportProgress = MutableStateFlow(FavoritesImportProgress())
    val favoritesImportProgress: StateFlow<FavoritesImportProgress> = _favoritesImportProgress.asStateFlow()
    private var favoritesImportJob: kotlinx.coroutines.Job? = null

    private var browseContextIsForYou = false
    private var browseRefreshSalt = 0
    private var forYouShiftOffset = 0
    private var browseLoadJob: kotlinx.coroutines.Job? = null

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _hasSearched = MutableStateFlow(false)
    val hasSearched: StateFlow<Boolean> = _hasSearched.asStateFlow()

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _searchPresets = MutableStateFlow<List<com.furay.app.data.model.SearchPreset>>(emptyList())
    val searchPresets: StateFlow<List<com.furay.app.data.model.SearchPreset>> = _searchPresets.asStateFlow()

    private val _searchFilters = MutableStateFlow(com.furay.app.data.model.SearchFilters())
    val searchFilters: StateFlow<com.furay.app.data.model.SearchFilters> = _searchFilters.asStateFlow()

    /** 浏览页（「最新发布」/ `/browse/`）独立筛选状态，与搜索页解耦并独立持久化。 */
    private val _browseFilters = MutableStateFlow(com.furay.app.data.model.SearchFilters())
    val browseFilters: StateFlow<com.furay.app.data.model.SearchFilters> = _browseFilters.asStateFlow()

    private val _tagSuggestions = MutableStateFlow<List<String>>(emptyList())
    val tagSuggestions: StateFlow<List<String>> = _tagSuggestions.asStateFlow()

    // 已看帖子的统计缓存（列表卡片浮层的数据源），随详情页加载与收藏动作保持新鲜
    private val cardStatsCache by lazy { com.furay.app.data.local.CardStatsCache.getInstance(getApplication()) }
    private val knownFavoritesStore by lazy { com.furay.app.data.local.KnownFavoritesStore.getInstance(getApplication()) }
    private val _cardStats = MutableStateFlow<Map<String, com.furay.app.data.model.CardStats>>(emptyMap())
    val cardStats: StateFlow<Map<String, com.furay.app.data.model.CardStats>> = _cardStats.asStateFlow()

    /**
     * 统计浮层与浏览历史共用一份快照；收藏动作只覆盖计数与标记，展示字段沿用详情解析结果。
     * 字段映射收敛在 CardStats.of（与共享预热器同源），visited 仅由真实到访置 true。
     */
    private fun cardStatsOf(
        sub: Submission,
        favorited: Boolean = sub.isFavorited,
        favorites: Int = sub.favorites,
        visited: Boolean = false
    ): com.furay.app.data.model.CardStats = com.furay.app.data.model.CardStats.of(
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

    /** 「猜你喜欢 → 本地推荐」多选作品类型筛选；空集合表示全部类型均推荐。 */
    private val _recommendationTypeFilters =
        MutableStateFlow<Set<com.furay.app.data.model.RecommendationTypeFilter>>(emptySet())
    val recommendationTypeFilters: StateFlow<Set<com.furay.app.data.model.RecommendationTypeFilter>> =
        _recommendationTypeFilters.asStateFlow()

    fun setRecommendationTypeFilters(types: Set<com.furay.app.data.model.RecommendationTypeFilter>) {
        val normalized = if (types.size == com.furay.app.data.model.RecommendationTypeFilter.entries.size) {
            emptySet()
        } else {
            types
        }
        if (_recommendationTypeFilters.value == normalized) return
        _recommendationTypeFilters.value = normalized
        if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU) {
            loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
        }
    }

    /** 「猜你喜欢 → 本地推荐」日期范围筛选；默认为无限制（全时段）。 */
    private val _recommendationDateRange =
        MutableStateFlow(com.furay.app.data.model.RecommendationDateRange.ALL)
    val recommendationDateRange: StateFlow<com.furay.app.data.model.RecommendationDateRange> =
        _recommendationDateRange.asStateFlow()

    fun setRecommendationDateRange(range: com.furay.app.data.model.RecommendationDateRange) {
        val normalized = range.normalized()
        if (_recommendationDateRange.value == normalized) return
        _recommendationDateRange.value = normalized
        if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU) {
            loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
        }
    }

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
                _browseErrorMessage.value = null
                _errorMessage.value = null
            },
            onPageAppended = { payload ->
                _browseSubmissions.update { existing -> (existing + payload.submissions).distinctBy { it.id } }
            },
            onPagePrepended = { payload ->
                _browseSubmissions.update { existing -> (payload.submissions + existing).distinctBy { it.id } }
            },
            onLoadingChanged = { loading ->
                _browseLoading.value = loading
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_browseSubmissions.value.isEmpty()) {
                    val msg = formatFetchError(e)
                    _browseErrorMessage.value = msg
                    _errorMessage.value = msg
                }
            },
            onFirstPageFetchedFromNetwork = { payload ->
                _browseRestoredFromCache.value = false
                val activeMode = if (browseContextIsForYou) BrowseFeedMode.FOR_YOU else BrowseFeedMode.ALL
                val shouldPersistFlatCache = browseActiveFilters.browseFilterCount(_nsfwEnabled.value, activeMode) == 0
                if (shouldPersistFlatCache) {
                    val cacheKey = if (browseContextIsForYou) {
                        ListCacheStore.KEY_BROWSE_FOR_YOU
                    } else {
                        ListCacheStore.KEY_BROWSE
                    }
                    viewModelScope.launch {
                        listCache.save(
                            cacheKey,
                            payload.submissions,
                            _nsfwEnabled.value,
                            nextUrl = payload.nextUrl,
                            hasNext = payload.hasNext
                        )
                    }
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
                _latestErrorMessage.value = null
                _errorMessage.value = null
            },
            onPageAppended = { payload ->
                _latestSubmissions.update { existing -> (existing + payload.submissions).distinctBy { it.id } }
            },
            onPagePrepended = { payload ->
                _latestSubmissions.update { existing -> (payload.submissions + existing).distinctBy { it.id } }
            },
            onLoadingChanged = { loading ->
                _latestLoading.value = loading
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_latestSubmissions.value.isEmpty()) {
                    val msg = formatFetchError(e)
                    _latestErrorMessage.value = msg
                    _errorMessage.value = msg
                }
            },
            onFirstPageFetchedFromNetwork = { payload ->
                _latestRestoredFromCache.value = false
                if (_browseFilters.value.browseFilterCount(_nsfwEnabled.value, BrowseFeedMode.FOLLOWING) == 0) {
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
                _searchErrorMessage.value = null
                _errorMessage.value = null
            },
            onPageAppended = { payload ->
                _searchSubmissions.update { existing -> (existing + payload.submissions).distinctBy { it.id } }
            },
            onPagePrepended = { payload ->
                _searchSubmissions.update { existing -> (payload.submissions + existing).distinctBy { it.id } }
            },
            onLoadingChanged = { loading ->
                _searchLoading.value = loading
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_searchSubmissions.value.isEmpty()) {
                    val msg = formatFetchError(e)
                    _searchErrorMessage.value = msg
                    _errorMessage.value = msg
                }
            }
        )
    }

    val browsePagination: StateFlow<GalleryPaginationState> get() = browsePager.state
    val latestPagination: StateFlow<GalleryPaginationState> get() = latestPager.state
    val searchPagination: StateFlow<GalleryPaginationState> get() = searchPager.state

    private fun activeBrowsePager(): GalleryPaginationController =
        if (_browseFeedMode.value == BrowseFeedMode.FOLLOWING) latestPager else browsePager

    fun updateWarmingSpec(tab: Int, spec: ThumbnailWarmingSpec) {
        when (tab) {
            TAB_BROWSE -> {
                browsePager.updateWarmingSpec(spec)
                latestPager.updateWarmingSpec(spec)
            }
            TAB_SEARCH -> searchPager.updateWarmingSpec(spec)
        }
    }

    fun nextPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().nextPage()
            TAB_SEARCH -> searchPager.nextPage()
        }
    }

    fun appendNextPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().appendNextPage()
            TAB_SEARCH -> searchPager.appendNextPage()
        }
    }

    fun prependPrevPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().prependPrevPage()
            TAB_SEARCH -> searchPager.prependPrevPage()
        }
    }

    fun reportVisiblePageForTab(tab: Int, page: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().reportVisiblePage(page)
            TAB_SEARCH -> searchPager.reportVisiblePage(page)
        }
    }

    fun prevPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().prevPage()
            TAB_SEARCH -> searchPager.prevPage()
        }
    }

    fun jumpToPageForTab(tab: Int, page: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().jumpToPage(page)
            TAB_SEARCH -> searchPager.jumpToPage(page)
        }
    }

    fun preloadNextPagesForTab(tab: Int, count: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().preloadNextPages(count)
            TAB_SEARCH -> searchPager.preloadNextPages(count)
        }
    }

    /** 「预热本页」：补齐当前页尚未进缓存的缩略图（不换页、不抓后续页） */
    fun preloadCurrentPageForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().preloadCurrentPage()
            TAB_SEARCH -> searchPager.preloadCurrentPage()
        }
    }

    fun cancelPreloadForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> {
                browsePager.cancelPreload()
                latestPager.cancelPreload()
            }
            TAB_SEARCH -> searchPager.cancelPreload()
        }
    }

    fun clearPreloadErrorForTab(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().clearPreloadError()
            TAB_SEARCH -> searchPager.clearPreloadError()
        }
    }

    fun retryTabFailure(tab: Int) {
        when (tab) {
            TAB_BROWSE -> activeBrowsePager().retryLastFailure()
            TAB_SEARCH -> searchPager.retryLastFailure()
        }
    }

    fun cancelAllGalleryPreloads() {
        browsePager.cancelPreload()
        latestPager.cancelPreload()
        searchPager.cancelPreload()
    }

    fun updateSearchFilters(filters: com.furay.app.data.model.SearchFilters) {
        // UI 是最后一个入口：面板里的越界组合（如手动日期只填一半）也在这里
        // 收敛成站点合法入参，请求与持久化读到的都是同一份规范值
        _searchFilters.value = filters.normalized()
        if (_searchQuery.value.isNotEmpty() || filters.hasKeywords || _selectedTab.value == TAB_SEARCH) {
            scheduleSearchReload()
        }
    }

    /** 更新浏览页三栏目（「猜你喜欢」/「关注」/「最新发布」）共用的高级筛选条件并立即刷新当前栏目。 */
    fun updateBrowseFilters(filters: com.furay.app.data.model.SearchFilters) {
        val nsfw = _nsfwEnabled.value
        val normalized = filters.toBrowseFilters(nsfw)
        if (_browseFilters.value == normalized) return
        _browseFilters.value = normalized
        viewModelScope.launch { repository.saveBrowseFilters(normalized) }
        when (_browseFeedMode.value) {
            BrowseFeedMode.FOLLOWING -> {
                if (_isLoggedIn.value) {
                    _latestSubmissions.value = emptyList()
                    _latestRestoredFromCache.value = false
                    _latestErrorMessage.value = null
                    _latestLoading.value = true
                    loadLatest(allowCacheRestore = false)
                }
            }
            BrowseFeedMode.FOR_YOU -> {
                _browseSubmissions.value = emptyList()
                _browseRestoredFromCache.value = false
                _browseErrorMessage.value = null
                _browseLoading.value = true
                loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
            }
            BrowseFeedMode.ALL -> {
                _browseSubmissions.value = emptyList()
                _browseRestoredFromCache.value = false
                _browseErrorMessage.value = null
                _browseLoading.value = true
                loadBrowse(allowCacheRestore = false)
            }
        }
    }

    /** 清空浏览页筛选条件并回到与当前 NSFW 开关一致的默认态。 */
    fun resetBrowseFilters() {
        updateBrowseFilters(com.furay.app.data.model.SearchFilters.defaultBrowseFilters(_nsfwEnabled.value))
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
        filters: com.furay.app.data.model.SearchFilters,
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
        _searchErrorMessage.value = null
        _searchLoading.value = true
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
    private val detailSyncedAt = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_IN_MEMORY_SUBMISSION_DETAILS
    }
    private val detailSyncLock = Any()

    private fun upsertSubmissionDetail(
        current: Map<String, Submission>,
        postId: String,
        submission: Submission
    ): Map<String, Submission> {
        val merged = LinkedHashMap<String, Submission>(current.size + 1)
        for ((k, v) in current) {
            if (k != postId) merged[k] = v
        }
        merged[postId] = submission
        val iter = merged.entries.iterator()
        while (merged.size > MAX_IN_MEMORY_SUBMISSION_DETAILS && iter.hasNext()) {
            iter.next()
            iter.remove()
        }
        return merged
    }

    private fun putSubmissionDetail(postId: String, submission: Submission) {
        _submissionDetails.update { current -> upsertSubmissionDetail(current, postId, submission) }
    }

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
                putSubmissionDetail(postId, fetched)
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
        putSubmissionDetail(
            postId,
            details.copy(
                isFavorited = addToFavorites,
                favUrl = currentFavUrl.replace(
                    if (addToFavorites) "/unfav/" else "/fav/",
                    if (addToFavorites) "/fav/" else "/unfav/"
                ),
                favorites = details.favorites + (if (addToFavorites) 1 else -1)
            )
        )
        knownFavoritesStore.setFavorited(postId, addToFavorites)
        viewModelScope.launch {
            // 卡片浮层的数据源与详情页同步更新：乐观写新值，失败回滚后写回原值
            cardStatsCache.put(
                postId,
                cardStatsOf(details, favorited = addToFavorites, favorites = details.favorites + if (addToFavorites) 1 else -1, visited = wasVisited)
            )
            // 乐观写入推荐收藏信号，防止用户点收藏后立刻秒退时 dwell 先于网络响应落盘
            if (addToFavorites) {
                recommendationStore.recordSubmission(
                    details.copy(isFavorited = true),
                    RecommendationSignalSource.FAVORITED
                )
            }
            // 「收藏下载全都要」：收藏动作成功提交时自动附带下载（取消收藏不回滚文件）。
            // 下载入队是幂等的（已入队/已下载的作品会被登记表与去重逻辑拦下），不会重复落盘。
            if (addToFavorites) {
                try {
                    val favDownloadAll = repository.favoriteDownloadAllFlow.first()
                    if (favDownloadAll) {
                        com.furay.app.data.download.DownloadManager.enqueueDownload(
                            getApplication(), postId
                        )
                    }
                } catch (_: Exception) {
                    // 开关读取失败不阻断收藏本身
                }
            }
            try {
                val success = repository.toggleFavorite(currentFavUrl)
                if (success) {
                    if (!addToFavorites) {
                        recommendationStore.recordUnfavorite(postId)
                    }
                } else {
                    if (addToFavorites) {
                        recommendationStore.recordUnfavorite(postId)
                    }
                    // Revert on failure
                    knownFavoritesStore.setFavorited(postId, details.isFavorited)
                    putSubmissionDetail(postId, details)
                    cardStatsCache.put(postId, cardStatsOf(details, visited = wasVisited))
                }
            } catch (_: Exception) {
                if (addToFavorites) {
                    recommendationStore.recordUnfavorite(postId)
                }
                knownFavoritesStore.setFavorited(postId, details.isFavorited)
                putSubmissionDetail(postId, details)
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
            if (repository.isLoggedIn()) {
                knownFavoritesStore.setFavorited(postId, fresh.isFavorited)
            }
            _submissionDetails.update { current ->
                val existing = current[postId]
                val next = if (existing == null) {
                    fresh
                } else {
                    existing.copy(
                        isFavorited = fresh.isFavorited,
                        favUrl = fresh.favUrl,
                        favorites = fresh.favorites
                    )
                }
                upsertSubmissionDetail(current, postId, next)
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
        _searchErrorMessage.value = null
        _searchFilters.value = com.furay.app.data.model.SearchFilters()
    }

    fun clearRecentSearches() {
        viewModelScope.launch { repository.saveRecentSearches(emptyList()) }
    }

    fun clearCardStats() {
        viewModelScope.launch {
            cardStatsCache.clear()
            recommendationStore.clear()
            _recommendationStatus.value = RecommendationFeedStatus()
        }
    }

    /**
     * 视口优先统计预热（随 UI 作用域取消）：仅在停滚稳态后为可视卡片回填统计与详情缓存，
     * 滑走或离开页面即刻中止排队请求。
     */
    suspend fun warmVisibleStats(ids: List<String>) {
        if (ids.isEmpty()) return
        com.furay.app.data.local.CardStatsPrefetcher.prefetch(
            getApplication(),
            ids
        ) { batch ->
            val incoming = LinkedHashMap<String, Submission>().apply { putAll(batch) }
            _submissionDetails.update { current ->
                val merged = LinkedHashMap<String, Submission>(current.size + incoming.size)
                for ((k, v) in current) {
                    if (k !in incoming) merged[k] = v
                }
                merged.putAll(incoming)
                val iter = merged.entries.iterator()
                while (merged.size > MAX_IN_MEMORY_SUBMISSION_DETAILS && iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
                merged
            }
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
    fun addSearchPreset(name: String, query: String, filters: com.furay.app.data.model.SearchFilters) {
        val trimmedQuery = query.trim()
        val resolvedName = name.trim().ifEmpty { trimmedQuery }
        if (resolvedName.isEmpty()) return
        viewModelScope.launch {
            repository.saveSearchPresets(
                (listOf(com.furay.app.data.model.SearchPreset(resolvedName, trimmedQuery, filters)) + _searchPresets.value)
                    .distinctBy { it.query to it.filters }
                    .take(20)
            )
        }
    }

    fun removeSearchPreset(preset: com.furay.app.data.model.SearchPreset) {
        viewModelScope.launch {
            repository.saveSearchPresets(_searchPresets.value - preset)
        }
    }

    private val _preferredTags = MutableStateFlow<Set<String>>(emptySet())
    /** 当前用户自定义偏爱的标签集合（规范小写，供详情页标签长按菜单与视觉角标实时联动）。 */
    val preferredTags: StateFlow<Set<String>> = _preferredTags.asStateFlow()

    private val _avoidedTags = MutableStateFlow<Set<String>>(emptySet())
    /** 当前用户设置为避免的标签集合（规范小写，供详情页标签长按菜单与视觉角标实时联动）。 */
    val avoidedTags: StateFlow<Set<String>> = _avoidedTags.asStateFlow()

    private suspend fun syncTagPreferenceSets() {
        val state = runCatching { recommendationStore.snapshotState() }.getOrNull() ?: return
        _preferredTags.value = state.customTags
            .map { com.furay.app.data.model.LocalRecommendationEngine.normalizeTag(it.tag) }
            .filter { it.isNotEmpty() }
            .toSet()
        _avoidedTags.value = state.suppressedTags
            .map { com.furay.app.data.model.LocalRecommendationEngine.normalizeTag(it) }
            .filter { it.isNotEmpty() }
            .toSet()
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
    private var browseActiveFilters = com.furay.app.data.model.SearchFilters()

    companion object {
        const val TAB_BROWSE = 0
        const val TAB_SEARCH = 1
        const val TAB_WATCHLIST = 2
        const val TAB_PROFILE = TAB_WATCHLIST
        /** Following feed (`/msg/submissions/`) is now integrated inside Browse (`BrowseFeedMode.FOLLOWING`). */
        const val TAB_LATEST = -1

        /** 筛选连续调整的防抖窗口：最后一次调整后 450ms 才真正发请求。 */
        private const val SEARCH_RELOAD_DEBOUNCE_MS = 450L

        /** 单次从收藏夹导入画像时，礼貌补全详情标签的最大作品数上限。 */
        private const val MAX_FAV_IMPORT_TAG_ENRICH = 48

        /** 同一作品进入详情页后的收藏状态远端对齐节流窗口：窗口内不重复抓取。 */
        private const val DETAIL_SYNC_TTL_MS = 30_000L

        /**
         * 详情页作者画廊：无总数可二分时，从第 1 页顺序下探的最大页数。
         * 命中目标即提前结束；上限只兜底超大画廊，避免入页触发无界批量抓取。
         */
        const val AUTHOR_GALLERY_LOCATE_MAX_PAGES = 12

        /** FA 用户画廊 / Scraps / 文件夹列表每页 48 件（2026-12-02 实测）。 */
        private const val AUTHOR_GALLERY_PAGE_SIZE = 48

        /** 页数不超过该值的列表直接顺序抓完，免去二分开销。 */
        private const val AUTHOR_GALLERY_SMALL_PAGES = 3

        /** 二分探测次数上限（千页级画廊 log2≈10，留余量）。 */
        private const val AUTHOR_GALLERY_MAX_PROBES = 14

        /** 抓取链在一次运行内最多续跑的目标数（定位中连续点进别处作品的极端情况）。 */
        private const val AUTHOR_GALLERY_LOCATE_MAX_ROUNDS = 3

        /** 内存中保留的完整作品详情最大条数（超出按 LRU 裁剪，防止长刷画廊占满 RAM）。 */
        private const val MAX_IN_MEMORY_SUBMISSION_DETAILS = 250

        /** 内存中最多缓存的作者画廊上下文条数，防止频繁浏览不同画师造成列表累积。 */
        private const val MAX_AUTHOR_GALLERY_FEEDS = 16

        /** 作品详情错误提示映射上限，防止长会话错误键无限增长。 */
        private const val MAX_SUBMISSION_ERRORS = 64
    }

    init {
        com.furay.app.data.local.TagsDatabase.getInstance(application).prefetch()
        viewModelScope.launch {
            val initialNsfw = repository.nsfwEnabledFlow.first()
            _nsfwEnabled.value = initialNsfw
            _browseFeedMode.value = BrowseFeedMode.FOR_YOU
            // Restore last-used search filters (order/range/types/keywords survive
            // restarts), then re-apply the NSFW gate — the sfw cookie outranks
            // remembered rating checkboxes.
            val restoredFilters = repository.loadLastSearchFilters()
                ?: com.furay.app.data.model.SearchFilters()
            _searchFilters.value = restoredFilters.copy(
                ratingMature = initialNsfw,
                ratingAdult = initialNsfw
            )
            val restoredBrowseFilters = repository.loadLastBrowseFilters()
                ?: com.furay.app.data.model.SearchFilters.defaultBrowseFilters(initialNsfw)
            _browseFilters.value = restoredBrowseFilters.toBrowseFilters(initialNsfw).let { gated ->
                if (!gated.ratingGeneral && !gated.ratingMature && !gated.ratingAdult) {
                    gated.copy(ratingGeneral = true, ratingMature = initialNsfw, ratingAdult = initialNsfw)
                } else {
                    gated
                }
            }

            val defaultTab = repository.defaultTabFlow.first().coerceIn(0, 2)
            _selectedTab.value = defaultTab
            // Trigger load based on default tab（缓存优先：本地有就先出，不自动联网）
            if (defaultTab == TAB_BROWSE) {
                loadBrowse(allowCacheRestore = true)
            }
        }
        _isLoggedIn.value = FurAffinityScraper.isLoggedIn()
        viewModelScope.launch {
            cardStatsCache.flow.collect { _cardStats.value = it }
        }
        // 画像与推荐实时联动：任一页面写入信号、自定义标签、模式切换、收藏/关注/屏蔽词变动后立即同步刷新画像快照与偏爱/避免标签集
        viewModelScope.launch {
            syncTagPreferenceSets()
            var lastRev = recommendationStore.stateRevision.value
            recommendationStore.stateRevision.collect { rev ->
                if (rev != lastRev) {
                    lastRev = rev
                    syncTagPreferenceSets()
                    if (_profileInsight.value != null) {
                        refreshProfileInsight()
                    }
                    if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU && _personalizedRecommendationsEnabled.value) {
                        refreshRecommendationStatusAsync(_nsfwEnabled.value)
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.mutedWordsFlow.collect {
                if (_profileInsight.value != null) refreshProfileInsight()
            }
        }
        viewModelScope.launch {
            repository.blockedArtistsFlow.collect {
                if (_profileInsight.value != null) refreshProfileInsight()
            }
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
                    _browseFilters.value = _browseFilters.value.copy(
                        ratingMature = nsfw,
                        ratingAdult = nsfw
                    )
                    viewModelScope.launch { repository.saveBrowseFilters(_browseFilters.value) }
                }
                if (changed && hasInitialized) {
                    when (_selectedTab.value) {
                        TAB_BROWSE -> {
                            if (_browseFeedMode.value == BrowseFeedMode.FOLLOWING) loadLatest()
                            else loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
                        }
                        TAB_SEARCH -> loadSearch(_searchQuery.value)
                        TAB_WATCHLIST -> { /* Profile handles its own refresh */ }
                    }
                }
            }
        }
    }

    fun toggleNsfw() {
        val target = !_nsfwEnabled.value
        com.furay.app.data.log.AppLog.info("Session", "NSFW preference toggled -> $target")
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
                    com.furay.app.data.log.AppLog.info(
                        "Session",
                        "Restored saved session for user=${_username.value}"
                    )
                    when (_selectedTab.value) {
                        TAB_BROWSE -> {
                            if (_browseFeedMode.value == BrowseFeedMode.FOLLOWING) {
                                if (_latestSubmissions.value.isEmpty()) loadLatest(allowCacheRestore = true)
                            } else {
                                if (_browseSubmissions.value.isEmpty()) loadBrowse(allowCacheRestore = true)
                            }
                        }
                        else -> if (_browseSubmissions.value.isEmpty()) loadBrowse(allowCacheRestore = true)
                    }
                    warmKnownFavoritesIfStale(_username.value)
                } else {
                    com.furay.app.data.log.AppLog.info("Session", "No active saved session; browsing as guest")
                    if (_selectedTab.value == TAB_BROWSE && _browseSubmissions.value.isEmpty()) {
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
        com.furay.app.data.log.AppLog.info(
            "Session",
            "Updating session cookies from WebView (hintUser=$webViewUsername)"
        )
        FurAffinityScraper.setCookiesFromWebView(cookies)
        com.furay.app.data.remote.FurSession.onCloudflareClearanceIssued(getApplication())
        FurAffinityScraper.evictConnectionPool()
        com.furay.app.ui.components.ImageLoaderFactory.evictConnectionPool()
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
            com.furay.app.data.log.AppLog.info("Session", "WebView login active for user=$name")
            
            when (_selectedTab.value) {
                TAB_BROWSE -> {
                    if (_browseFeedMode.value == BrowseFeedMode.FOLLOWING) loadLatest()
                    else loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
                }
                TAB_SEARCH -> loadSearch(_searchQuery.value)
                TAB_WATCHLIST -> { /* Profile handles its own refresh */ }
                else -> loadBrowse(allowCacheRestore = false, shiftOnForYouRefresh = false)
            }
            warmKnownFavoritesIfStale(name, force = true)
        }
    }

    /** 登录后静默预热一次个人收藏第 1 页（仅 1 次请求），让画廊卡片立即可见最近收藏状态。 */
    private fun warmKnownFavoritesIfStale(user: String, force: Boolean = false) {
        if (user.isBlank() || user == "Logged in") return
        if (!force && !knownFavoritesStore.isStale()) return
        viewModelScope.launch {
            try {
                com.furay.app.data.lifecycle.AppLifecycleTracker.suspendUntilForeground()
                delay(400L)
                repository.getUserFavoritesWithPagination(user, page = 1)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.furay.app.data.log.AppLog.debug(
                    "KnownFavorites",
                    "warm skipped: ${e.javaClass.simpleName}"
                )
            }
        }
    }

    /** 切换「浏览」页子模式（猜你喜欢 / 关注 / 最新发布）。 */
    fun setBrowseFeedMode(mode: BrowseFeedMode) {
        if (_browseFeedMode.value == mode) return
        _browseFeedMode.value = mode
        if (mode == BrowseFeedMode.FOLLOWING) {
            val expectedKey = GalleryPaginationController.latestContextKey(
                _nsfwEnabled.value,
                _browseFilters.value
            )
            if (_latestSubmissions.value.isEmpty() || latestPager.state.value.contextKey != expectedKey) {
                loadLatest(allowCacheRestore = true)
            }
            return
        }
        _browseSubmissions.value = emptyList()
        _browseRestoredFromCache.value = false
        _browseErrorMessage.value = null
        _browseLoading.value = true
        _browseResetEpoch.update { it + 1 }
        loadBrowse(allowCacheRestore = true)
    }

    private suspend fun buildRecommendationSnapshot(
        nsfw: Boolean,
        salt: Int = browseRefreshSalt
    ): Pair<FurRepository.RecommendationContext, RecommendationFeedStatus> {
        val ctx = repository.buildRecommendationContext(nsfw, salt)
        val status = RecommendationFeedStatus(
            isActive = true,
            isColdStart = ctx.profile.isColdStart,
            signalCount = ctx.profile.signalCount,
            coldStartThreshold = LocalTagProfile.DEFAULT_COLD_START_THRESHOLD,
            topTags = ctx.profile.topSeedTags(limit = 3, preferSpecific = true),
            usingFallbackBrowse = false,
            explorationRatio = ctx.recallPlan.explorationRatio
        )
        return ctx to status
    }

    private fun refreshRecommendationStatusAsync(nsfw: Boolean) {
        viewModelScope.launch {
            val (_, status) = runCatching { buildRecommendationSnapshot(nsfw, browseRefreshSalt) }.getOrNull()
                ?: return@launch
            if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU && _personalizedRecommendationsEnabled.value) {
                _recommendationStatus.value = status
            }
        }
    }

    fun recordSubmissionDwell(submission: Submission, dwellMs: Long, engaged: Boolean) {
        if (submission.id.isBlank() || dwellMs < LocalRecommendationEngine.MIN_VALID_DWELL_MS) return
        val id = submission.id
        val cachedFav = _submissionDetails.value[id]?.isFavorited
        val inFlight = synchronized(favoritesLock) { id in favoritesInFlight }
        val isFavoritedOrPending = submission.isFavorited ||
            cachedFav == true ||
            (id in knownFavoritesStore.flow.value) ||
            (inFlight && cachedFav != false)
        val effectiveEngaged = engaged || isFavoritedOrPending
        val effectiveSub = if (isFavoritedOrPending && !submission.isFavorited) {
            submission.copy(isFavorited = true)
        } else {
            submission
        }
        viewModelScope.launch {
            recommendationStore.recordDwell(effectiveSub, dwellMs, effectiveEngaged)
        }
    }

    fun recordBrowseImpressions(submissions: List<Submission>) {
        if (submissions.isEmpty()) return
        viewModelScope.launch {
            recommendationStore.recordImpressions(submissions)
        }
    }

    fun refreshProfileInsight() {
        profileRefreshJob?.cancel()
        profileRefreshJob = viewModelScope.launch {
            val result = runCatching {
                repository.getRecommendationProfileInsight(_nsfwEnabled.value, browseRefreshSalt)
            }
            val insight = result.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                com.furay.app.data.log.AppLog.warning(
                    "Recommendation",
                    "refreshProfileInsight failed: ${err.javaClass.simpleName}: ${err.message}"
                )
                _profileInsight.value ?: com.furay.app.data.model.RecommendationProfileInsight()
            }
            _profileInsight.value = insight
        }
    }

    /** 切换精液统计模式（储量 / 自律 / 射爆）：先乐观重算当前画像实现零延迟切换，再落盘同步。 */
    fun setReserveStatsMode(mode: com.furay.app.data.model.ReserveStatsMode) {
        _profileInsight.update { current ->
            current?.copy(
                reserveStatsMode = mode,
                reserve = com.furay.app.data.model.ReserveModeCalculator.computeForMode(
                    events = current.allEvents,
                    mode = mode
                )
            )
        }
        viewModelScope.launch {
            recommendationStore.setReserveStatsMode(mode)
        }
    }

    /** 新增或精细调整自定义偏好标签权重（0.1 .. 5.0），同步影响本地画像与推荐召回。 */
    fun upsertCustomPreferenceTag(rawTag: String, weight: Float) {
        viewModelScope.launch {
            val added = recommendationStore.upsertCustomTag(rawTag, weight)
            if (added) {
                invalidateForYouAfterPreferenceEdit()
                refreshProfileInsight()
            }
        }
    }

    /** 删除一条自定义偏好标签。 */
    fun removeCustomPreferenceTag(tag: String) {
        viewModelScope.launch {
            recommendationStore.removeCustomTag(tag)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    /** 清空全部自定义偏好标签。 */
    fun clearCustomPreferenceTags() {
        viewModelScope.launch {
            recommendationStore.clearCustomTags()
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    /** 基于本地离线标签库实时联想 FA 标签候选词（供自定义偏好标签输入框使用）。 */
    suspend fun searchLocalTagSuggestions(query: String, limit: Int = 8): List<String> {
        val cleaned = query.trim().trimStart('#')
        if (cleaned.length < 2) return emptyList()
        return runCatching {
            com.furay.app.data.local.TagsDatabase.getInstance(getApplication()).searchTags(cleaned, limit)
        }.getOrDefault(emptyList())
    }

    private fun invalidateForYouAfterPreferenceEdit() {
        viewModelScope.launch {
            listCache.remove(ListCacheStore.KEY_BROWSE_FOR_YOU)
            if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU && _personalizedRecommendationsEnabled.value) {
                refreshRecommendationStatusAsync(_nsfwEnabled.value)
            }
        }
    }

    fun setRecommendationExploration(level: ExplorationLevel) {
        // 乐观更新探索档位，确保点击「精准/均衡/发现」立即有选中与文案反馈
        _profileInsight.update { current ->
            current?.copy(
                explorationLevel = level,
                recallPlan = current.recallPlan.copy(explorationRatio = level.ratio)
            )
        }
        viewModelScope.launch {
            recommendationStore.setExplorationLevel(level)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun setRecommendationTagSuppressed(tag: String, suppressed: Boolean) {
        viewModelScope.launch {
            recommendationStore.setTagSuppressed(tag, suppressed)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun setRecommendationArtistSuppressed(artist: String, suppressed: Boolean) {
        viewModelScope.launch {
            recommendationStore.setArtistSuppressed(artist, suppressed)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun restoreBouncedTag(tag: String) {
        viewModelScope.launch {
            recommendationStore.ignoreBounceTag(tag)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun restoreBouncedArtist(artist: String) {
        viewModelScope.launch {
            recommendationStore.ignoreBounceArtist(artist)
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun restoreAllBounced() {
        viewModelScope.launch {
            recommendationStore.clearAllBounces()
            invalidateForYouAfterPreferenceEdit()
            refreshProfileInsight()
        }
    }

    fun clearRecommendationProfile() {
        viewModelScope.launch {
            recommendationStore.clear()
            listCache.remove(ListCacheStore.KEY_BROWSE_FOR_YOU)
            _recommendationStatus.value = RecommendationFeedStatus()
            browseRefreshSalt = 0
            refreshProfileInsight()
            if (_browseFeedMode.value == BrowseFeedMode.FOR_YOU && _personalizedRecommendationsEnabled.value) {
                loadBrowse(allowCacheRestore = false)
            }
        }
    }

    fun startImportFavoritesToProfile(maxPages: Int = 3, enrichTags: Boolean = true) {
        val clampedPages = maxPages.coerceIn(1, 10)
        val username = repository.getUsername().trim()
        if (username.isEmpty()) {
            _favoritesImportProgress.value = FavoritesImportProgress(
                isRunning = false,
                maxPages = clampedPages,
                errorMessage = getApplication<Application>().getString(R.string.user_profile_import_favs_login_required)
            )
            return
        }
        favoritesImportJob?.cancel()
        favoritesImportJob = viewModelScope.launch {
            _favoritesImportProgress.value = FavoritesImportProgress(
                isRunning = true,
                pagesScanned = 0,
                maxPages = clampedPages
            )
            try {
                val collected = LinkedHashMap<String, Submission>()
                var cursorUrl: String? = null
                var scannedPages = 0
                for (page in 1..clampedPages) {
                    val payload = withContext(Dispatchers.IO) {
                        repository.getUserFavoritesWithPagination(username, page, cursorUrl)
                    }
                    scannedPages = page
                    payload.submissions.forEach { sub ->
                        if (sub.id.isNotBlank()) {
                            val cachedRich = peekSubmission(sub.id)
                            collected[sub.id.trim()] = if (cachedRich != null && cachedRich.tags.isNotEmpty()) {
                                cachedRich
                            } else {
                                sub
                            }
                        }
                    }
                    _favoritesImportProgress.update {
                        it.copy(
                            pagesScanned = scannedPages,
                            itemsFound = collected.size
                        )
                    }
                    if (!payload.hasNext || payload.nextUrl.isNullOrBlank() || payload.submissions.isEmpty()) {
                        break
                    }
                    cursorUrl = payload.nextUrl
                    delay(220L)
                }

                if (collected.isEmpty()) {
                    _favoritesImportProgress.value = FavoritesImportProgress(
                        isRunning = false,
                        pagesScanned = scannedPages,
                        maxPages = clampedPages,
                        errorMessage = getApplication<Application>().getString(R.string.user_profile_import_favs_empty)
                    )
                    return@launch
                }

                // First persist all discovered favorites immediately so artists/titles/ratings take effect right away
                var totalTouched = recommendationStore.importFavoritesBatch(collected.values.toList())
                _favoritesImportProgress.update { it.copy(importedCount = collected.size) }

                // Optionally enrich missing tags/species/themes for a polite cap of items
                if (enrichTags) {
                    val existingSeedsById = recommendationStore.snapshot()
                        .mapNotNull { s -> s.submissionId?.trim()?.let { id -> id to s } }
                        .toMap()
                    val needsDetail = collected.values
                        .filter { sub ->
                            sub.tags.isEmpty() && existingSeedsById[sub.id.trim()]?.tags.isNullOrEmpty()
                        }
                        .take(MAX_FAV_IMPORT_TAG_ENRICH)
                    if (needsDetail.isNotEmpty()) {
                        _favoritesImportProgress.update {
                            it.copy(detailsFetched = 0, detailsTotal = needsDetail.size)
                        }
                        val enrichedBuffer = ArrayList<Submission>(10)
                        for ((idx, item) in needsDetail.withIndex()) {
                            val detail = withContext(Dispatchers.IO) {
                                runCatching { repository.getSubmission(item.id, loadStoryText = false) }.getOrNull()
                            }
                            if (detail != null) {
                                cacheResolvedSubmission(detail)
                                enrichedBuffer.add(detail)
                            }
                            if (enrichedBuffer.size >= 8 || idx == needsDetail.lastIndex) {
                                if (enrichedBuffer.isNotEmpty()) {
                                    totalTouched += recommendationStore.importFavoritesBatch(enrichedBuffer)
                                    enrichedBuffer.clear()
                                }
                            }
                            _favoritesImportProgress.update {
                                it.copy(detailsFetched = idx + 1)
                            }
                            if (idx < needsDetail.lastIndex) delay(180L)
                        }
                    }
                }

                invalidateForYouAfterPreferenceEdit()
                refreshProfileInsight()
                _favoritesImportProgress.update {
                    it.copy(
                        isRunning = false,
                        importedCount = maxOf(collected.size, totalTouched),
                        completed = true,
                        errorMessage = null
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _favoritesImportProgress.update { it.copy(isRunning = false) }
                throw e
            } catch (e: Exception) {
                _favoritesImportProgress.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = formatFetchError(e)
                    )
                }
            }
        }
    }

    fun cancelFavoritesImport() {
        favoritesImportJob?.cancel()
        favoritesImportJob = null
        _favoritesImportProgress.update { it.copy(isRunning = false) }
        refreshProfileInsight()
    }

    fun resetFavoritesImportState() {
        if (!_favoritesImportProgress.value.isRunning) {
            _favoritesImportProgress.value = FavoritesImportProgress()
        }
    }

    private fun formatFetchError(e: Throwable): String = when (e) {
        is com.furay.app.data.remote.CloudflareBlockedException ->
            getApplication<Application>().getString(R.string.error_cloudflare_blocked, e.status)
        else -> getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
    }

    /**
     * 浏览 tab 加载：[allowCacheRestore]（首次进入/冷启动）时先吃本地缓存，
     * 命中即零流量出列表、不发网络请求；下拉刷新时：
     * - 「猜你喜欢」模式下且已有内容时（[shiftOnForYouRefresh] = true）：直接抓取一整页全新内容
     *   作为第 1 页，原先第 n 页顺延为第 n+1 页（无缝保留旧页，无需重抓）；
     * - 「关注」模式委托 [loadLatest]；
     * - 「最新发布」模式走标准 `/browse/` 刷新。
     */
    fun loadBrowse(
        allowCacheRestore: Boolean = false,
        shiftOnForYouRefresh: Boolean = true
    ) {
        if (_browseFeedMode.value == BrowseFeedMode.FOLLOWING) {
            loadLatest(allowCacheRestore = allowCacheRestore)
            return
        }
        browseLoadJob?.cancel()
        browsePage = 1
        browseHasMore = true
        _browseErrorMessage.value = null
        _errorMessage.value = null
        val nsfw = _nsfwEnabled.value
        val isForYou = _browseFeedMode.value == BrowseFeedMode.FOR_YOU
        val activeMode = if (isForYou) BrowseFeedMode.FOR_YOU else BrowseFeedMode.ALL
        // 浏览页三栏目共用同一套规范化筛选快照（与搜索页解耦，切栏目无缝承接）
        val activeFilters = _browseFilters.value.toBrowseFilters(nsfw)
        browseActiveFilters = activeFilters
        browseContextIsForYou = isForYou
        val ctxKey = GalleryPaginationController.browseContextKey(
            filters = activeFilters,
            nsfw = nsfw,
            forYou = isForYou
        )
        val cacheKey = if (isForYou) ListCacheStore.KEY_BROWSE_FOR_YOU else ListCacheStore.KEY_BROWSE

        if (isForYou) {
            val shouldShiftExisting = !allowCacheRestore &&
                shiftOnForYouRefresh &&
                _browseSubmissions.value.isNotEmpty() &&
                browsePager.state.value.contextKey == ctxKey

            val sessionSalt = if (!allowCacheRestore) ++browseRefreshSalt else browseRefreshSalt
            if (!shouldShiftExisting && !allowCacheRestore) {
                forYouShiftOffset = 0
            }
            var sessionCtx: FurRepository.RecommendationContext? = null
            var sessionRange: String? = null
            var sessionFallback = false
            browsePager.configureContext(
                contextKey = ctxKey,
                mode = GalleryPaginationMode.PAGE_NUMBERED
            ) { page, _ ->
                val activeCtx = sessionCtx ?: buildRecommendationSnapshot(nsfw, sessionSalt).let { (built, status) ->
                    sessionCtx = built
                    _recommendationStatus.value = status
                    built
                }
                val remotePage = (page - forYouShiftOffset).coerceAtLeast(1)
                val result = repository.getRecommendedBrowseWithPagination(
                    page = page,
                    filters = activeFilters,
                    profile = activeCtx.profile,
                    preferredRange = sessionRange,
                    forceFallbackBrowse = sessionFallback,
                    extraDetails = _submissionDetails.value,
                    cardStatsSnapshot = _cardStats.value,
                    storedSeedsById = activeCtx.seedsById,
                    storeState = activeCtx.storeState,
                    sessionSalt = sessionSalt,
                    remotePageOverride = remotePage
                )
                if (page == 1) {
                    sessionRange = result.effectiveRange
                    sessionFallback = result.usedFallbackBrowse
                    if (!activeCtx.profile.isColdStart) {
                        _recommendationStatus.update {
                            it.copy(usingFallbackBrowse = result.usedFallbackBrowse)
                        }
                    }
                }
                result.payload
            }

            if (shouldShiftExisting) {
                // 猜你喜欢刷新：直接抓取全新一整页排到第 1 页，原先第 n 页顺延至第 n+1 页
                val alreadyServedIds = HashSet<String>().apply {
                    addAll(browsePager.getAllCachedSubmissionIds())
                    _browseSubmissions.value.forEach { if (it.id.isNotBlank()) add(it.id) }
                }
                browseLoadJob = viewModelScope.launch {
                    _browseLoading.value = true
                    _isLoading.value = true
                    try {
                        val (builtCtx, status) = buildRecommendationSnapshot(nsfw, sessionSalt)
                        sessionCtx = builtCtx
                        _recommendationStatus.value = status
                        val nextShift = forYouShiftOffset + 1
                        val freshRemotePage = ((nextShift) % 8) + 1
                        val result = repository.getRecommendedBrowseWithPagination(
                            page = 1,
                            filters = activeFilters,
                            profile = builtCtx.profile,
                            preferredRange = sessionRange,
                            forceFallbackBrowse = sessionFallback,
                            extraDetails = _submissionDetails.value,
                            cardStatsSnapshot = _cardStats.value,
                            storedSeedsById = builtCtx.seedsById,
                            storeState = builtCtx.storeState,
                            sessionSalt = sessionSalt,
                            excludeIds = alreadyServedIds,
                            remotePageOverride = freshRemotePage
                        )
                        sessionRange = result.effectiveRange
                        sessionFallback = result.usedFallbackBrowse
                        if (!builtCtx.profile.isColdStart) {
                            _recommendationStatus.update {
                                it.copy(usingFallbackBrowse = result.usedFallbackBrowse)
                            }
                        }
                        if (result.payload.submissions.isNotEmpty()) {
                            forYouShiftOffset = nextShift
                            _browseResetEpoch.update { it + 1 }
                            browsePager.prependRefreshedFirstPage(result.payload)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = formatFetchError(e)
                        if (_browseSubmissions.value.isEmpty()) {
                            _browseErrorMessage.value = msg
                            _errorMessage.value = msg
                        }
                    } finally {
                        _browseLoading.value = false
                        _isLoading.value = _latestLoading.value || _searchLoading.value
                    }
                }
                return
            }
        } else {
            _recommendationStatus.value = RecommendationFeedStatus()
            browsePager.configureContext(
                contextKey = ctxKey,
                mode = GalleryPaginationMode.PAGE_NUMBERED
            ) { page, _ ->
                repository.getBrowseWithPagination(page, activeFilters, _cardStats.value)
            }
        }

        browseLoadJob = viewModelScope.launch {
            if (allowCacheRestore) {
                if (browsePager.hasCachedPage(ctxKey, 1)) {
                    _browseRestoredFromCache.value = false
                    browsePager.loadPage(1, forceNetwork = false)
                    if (isForYou) {
                        refreshRecommendationStatusAsync(nsfw)
                    }
                    return@launch
                }
                val canUseFlatCache = activeFilters.browseFilterCount(nsfw, activeMode) == 0
                if (canUseFlatCache) {
                    val snapshot = listCache.loadSnapshot(cacheKey, nsfw)
                    if (snapshot != null && _browseSubmissions.value.isEmpty()) {
                        browsePager.seedFromCacheStore(ctxKey, snapshot)
                        _browseRestoredFromCache.value = true
                        _browseLoading.value = false
                        _isLoading.value = _latestLoading.value || _searchLoading.value
                        if (isForYou) {
                            refreshRecommendationStatusAsync(nsfw)
                        }
                        return@launch
                    }
                }
            } else {
                _browseResetEpoch.update { it + 1 }
            }
            _browseLoading.value = true
            _isLoading.value = true
            browsePager.invalidateCurrentContext()
            browsePager.loadPage(1, forceNetwork = true)
        }
    }

    /** 深链 /browse/ 直达：应用白名单校验过的筛选与页码并重置滚动位置。 */
    fun applyBrowseDeepLink(filters: com.furay.app.data.model.SearchFilters, page: Int = 1) {
        browseLoadJob?.cancel()
        val nsfw = _nsfwEnabled.value
        val norm = filters.toBrowseFilters(nsfw)
        _browseFilters.value = norm
        browseActiveFilters = norm
        viewModelScope.launch { repository.saveBrowseFilters(norm) }
        _browseFeedMode.value = BrowseFeedMode.ALL
        browseContextIsForYou = false
        _recommendationStatus.value = RecommendationFeedStatus()
        browsePage = page.coerceAtLeast(1)
        _browseErrorMessage.value = null
        _errorMessage.value = null
        _browseResetEpoch.update { it + 1 }
        val ctxKey = GalleryPaginationController.browseContextKey(norm, nsfw, forYou = false)
        browsePager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.PAGE_NUMBERED
        ) { p, _ ->
            repository.getBrowseWithPagination(p, norm, _cardStats.value)
        }
        _browseLoading.value = true
        _isLoading.value = true
        browsePager.invalidateCurrentContext()
        browsePager.loadPage(browsePage, forceNetwork = true)
    }

    /** 关注动态加载：应用与浏览页统一的筛选条件（分级 / 内容类型 / 时间范围 / 排序 / 每页数量），并保持缓存隔离。 */
    fun loadLatest(allowCacheRestore: Boolean = false) {
        latestPage = 1
        latestHasMore = true
        _latestErrorMessage.value = null
        _errorMessage.value = null
        val nsfw = _nsfwEnabled.value
        val activeFilters = _browseFilters.value.toBrowseFilters(nsfw)
        val ctxKey = GalleryPaginationController.latestContextKey(nsfw, activeFilters)
        latestPager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.CURSOR
        ) { page, cursorUrl ->
            repository.getLatestWithPagination(page, cursorUrl, activeFilters, _cardStats.value)
        }
        viewModelScope.launch {
            if (allowCacheRestore) {
                if (latestPager.hasCachedPage(ctxKey, 1)) {
                    _latestRestoredFromCache.value = false
                    latestPager.loadPage(1, forceNetwork = false)
                    return@launch
                }
                val canUseFlatCache = activeFilters.browseFilterCount(nsfw, BrowseFeedMode.FOLLOWING) == 0
                if (canUseFlatCache) {
                    val snapshot = listCache.loadSnapshot(ListCacheStore.KEY_LATEST, nsfw)
                    if (snapshot != null && _latestSubmissions.value.isEmpty()) {
                        latestPager.seedFromCacheStore(ctxKey, snapshot)
                        _latestRestoredFromCache.value = true
                        _latestLoading.value = false
                        return@launch
                    }
                }
            } else {
                _latestResetEpoch.update { it + 1 }
            }
            _latestLoading.value = true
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
                            putSubmissionDetail(id, fetched)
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
                            if (targetFavorited) {
                                recommendationStore.recordSubmission(current, RecommendationSignalSource.FAVORITED)
                            } else {
                                recommendationStore.recordUnfavorite(id)
                            }
                            // 「收藏下载全都要」批量链路：真正收藏成功的逐件入队下载
                            // （enqueueDownload 幂等，重复调用不重复落盘）
                            if (targetFavorited) {
                                try {
                                    if (repository.favoriteDownloadAllFlow.first()) {
                                        com.furay.app.data.download.DownloadManager.enqueueDownload(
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
                            putSubmissionDetail(id, updated)
                            knownFavoritesStore.setFavorited(id, targetFavorited)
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
            recommendationStore.removeSubmissions(postIds)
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
                    putSubmissionDetail(postId, sub)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 相邻预取失败不影响当前作品展示
                com.furay.app.data.log.AppLog.debug(
                    "MainViewModel",
                    "adjacent prefetch skipped: ${e.javaClass.simpleName}"
                )
            }
        }
        val sub = _submissionDetails.value[postId]
        val fullUrl = sub?.fullImageUrl?.substringBefore('#')?.trim().orEmpty()
        if (fullUrl.isNotEmpty() && !fullUrl.substringBefore('?').endsWith(".gif", ignoreCase = true)) {
            val app = getApplication<Application>()
            // 仅预热到磁盘缓存（禁用 RAM 写入，避免全分辨率 Bitmap 冲垮 30% 内存缓存并把其他原图挤出），
            // 成功后登记到 HeroUpgradeRegistry，画廊卡片即可零网络升级高清图。
            val request = coil3.request.ImageRequest.Builder(app)
                .data(fullUrl)
                .diskCacheKey(fullUrl)
                .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
                .listener(
                    onSuccess = { _, _ ->
                        com.furay.app.data.local.HeroUpgradeRegistry.record(postId, fullUrl, app)
                    }
                )
                .build()
            com.furay.app.ui.components.ImageLoaderFactory
                .getInstance(app)
                .enqueue(request)
        }
    }

    /** 点按卡片立即预热详情（不阻塞跳转动画）。 */
    fun prefetchSubmission(postId: String) {
        if (postId.isBlank()) return
        viewModelScope.launch { prefetchSubmissionSuspend(postId) }
    }

    /** 漫画/系列解析器拉取到章节详情后并入共享缓存，避免瀑布流阅读器重复请求。 */
    fun cacheResolvedSubmission(submission: Submission) {
        if (submission.id.isBlank()) return
        putSubmissionDetail(submission.id, submission)
    }

    // ── 详情页「作者画廊」共享队列（minigallery 辅助索引定位）─────────────────
    // 数据源取自详情页 minigallery：所属列表（主画廊 / Scraps / 文件夹）+ 作品总数 +
    // 相邻作品 id。定位不再从第 1 页盲扫：
    //   1) 第 1 页命中是常见快路径（详情页多来自最新作品）；
    //   2) 有总数时用「总页数 = ceil(总数 / 48)」定上界，提交 id 在分页中单调递减，
    //      二分出目标所在页，再取「目标页 ±1」作为队列窗口——条带索引即站点真实位置；
    //   3) 无总数（旧缓存 / 无 minigallery）才回退到从第 1 页顺序下探（有上限）。
    // 条带与「从条带点进去的详情页 Pager」共用同一份窗口，Pager 天然拿到相邻作品。

    private val _authorGalleryFeeds =
        MutableStateFlow<Map<String, com.furay.app.data.model.AuthorGalleryFeed>>(emptyMap())
    val authorGalleryFeeds: StateFlow<Map<String, com.furay.app.data.model.AuthorGalleryFeed>> =
        _authorGalleryFeeds.asStateFlow()

    // 每个列表同时只跑一条抓取链：条带与 Pager 会重复请求同一份 feed，串成单飞避免翻倍流量
    private val authorGalleryJobs =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    // 抓取链运行期间新提交的定位目标：链尾续跑，避免"定位中点到另一件作品"时目标被丢弃
    private val authorGalleryPendingTargets =
        java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun updateAuthorGalleryFeed(
        key: String,
        transform: (com.furay.app.data.model.AuthorGalleryFeed) -> com.furay.app.data.model.AuthorGalleryFeed
    ) {
        _authorGalleryFeeds.update { current ->
            val feed = current[key] ?: com.furay.app.data.model.AuthorGalleryFeed()
            val updated = transform(feed)
            val merged = LinkedHashMap<String, com.furay.app.data.model.AuthorGalleryFeed>(current.size + 1)
            for ((k, v) in current) {
                if (k != key) merged[k] = v
            }
            merged[key] = updated
            val iter = merged.entries.iterator()
            while (merged.size > MAX_AUTHOR_GALLERY_FEEDS && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
            merged
        }
    }

    /** 抓取一页作者画廊（列表种类由 minigallery 链接决定）；网络/CF 失败返回 null。 */
    private suspend fun fetchAuthorGalleryPage(
        source: com.furay.app.data.model.AuthorGallerySource,
        page: Int
    ): com.furay.app.data.model.GalleryPagePayload? = try {
        when (source.kind) {
            com.furay.app.data.model.AuthorGalleryKind.GALLERY ->
                repository.getUserGalleryWithPagination(source.username, page)
            com.furay.app.data.model.AuthorGalleryKind.SCRAPS ->
                repository.getUserScrapsWithPagination(source.username, page)
            com.furay.app.data.model.AuthorGalleryKind.FOLDER ->
                repository.getUserGalleryFolderWithPagination(
                    source.username,
                    com.furay.app.data.model.GalleryFolder(
                        id = source.folderId,
                        name = "",
                        href = source.folderHref
                    ),
                    page
                )
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private data class AuthorGalleryWindow(
        val items: List<Submission>,
        val nextPage: Int,
        val hasMore: Boolean
    )

    /**
     * 用 minigallery 总数二分出目标所在页，取「目标页 ±1」作窗口。
     * [neighbourIds] 是 minigallery 的 Older/Newer 相邻作品 id：窗口里至少应出现其一，
     * 否则说明二分命中的页区间不是当前作品的真实邻域（id 跨越过滤断档的巧合），
     * 交给顺序下探兜底。返回 null = 一个字节都没抓到（网络失败），调用方保留旧列表。
     */
    private suspend fun locateAuthorGalleryWindow(
        source: com.furay.app.data.model.AuthorGallerySource,
        targetPostId: String,
        totalHint: Int,
        neighbourIds: List<String> = emptyList()
    ): AuthorGalleryWindow? {
        val totalPages = if (totalHint > 0) {
            (totalHint + AUTHOR_GALLERY_PAGE_SIZE - 1) / AUTHOR_GALLERY_PAGE_SIZE
        } else 0

        // 1) 第 1 页：常见快路径（当前作品是最新作品之一）
        val first = fetchAuthorGalleryPage(source, 1) ?: return null
        if (first.submissions.any { it.id == targetPostId }) {
            val second = if (first.hasNext) fetchAuthorGalleryPage(source, 2) else null
            return AuthorGalleryWindow(
                items = (first.submissions + second?.submissions.orEmpty()).distinctBy { it.id },
                nextPage = if (second != null) 3 else 2,
                hasMore = if (second != null) second.hasNext else first.hasNext
            )
        }
        // 总数明确只有 1 页：第 1 页即全量（totalPages = 0 表示未知，继续按顺序下探）
        if (totalPages == 1) {
            return AuthorGalleryWindow(
                items = first.submissions,
                nextPage = 2,
                hasMore = first.hasNext && first.submissions.isNotEmpty()
            )
        }
        // 2) 小列表：直接从第 2 页顺序抓完（+1 页容错总数偏低），省掉二分开销
        if (totalPages in 2..AUTHOR_GALLERY_SMALL_PAGES) {
            val seq = sequentialAuthorGalleryWindow(source, 2, totalPages + 1, targetPostId)
            return if (seq == null) {
                AuthorGalleryWindow(first.submissions, 2, first.hasNext && first.submissions.isNotEmpty())
            } else {
                AuthorGalleryWindow(
                    items = (first.submissions + seq.items).distinctBy { it.id },
                    nextPage = seq.nextPage,
                    hasMore = seq.hasMore
                )
            }
        }
        // 3) 二分定位目标页（探测页不进入队列，避免窗口出现断档）
        val targetPage = binarySearchAuthorGalleryPage(source, targetPostId, lo0 = 2, hi0 = totalPages)
        if (targetPage != null) {
            val window = pagesAuthorGalleryWindow(
                source = source,
                from = (targetPage - 1).coerceAtLeast(1),
                to = minOf(targetPage + 1, totalPages)
            )
            // 命中的页区间由首尾 id 界定：目标被 NSFW/屏蔽词过滤掉时窗口仍是它的真实
            // 邻域；用 minigallery 的相邻作品 id 复核一次，防止 id 断档造成的巧合命中
            if (window != null) {
                val hasTarget = window.items.any { it.id == targetPostId }
                val hasNeighbour = neighbourIds.isEmpty() ||
                    neighbourIds.any { id -> window.items.any { it.id == id } }
                if (hasTarget || hasNeighbour) return window
            }
        }
        // 4) 二分无解（总数偏低/无该页）：从第 2 页顺序下探（第 1 页已抓，拼回队首）；
        //    下探范围至少覆盖 12 页
        val maxPage = maxOf(totalPages, 1 + AUTHOR_GALLERY_LOCATE_MAX_PAGES)
        val seq = sequentialAuthorGalleryWindow(source, 2, maxPage, targetPostId)
        return if (seq == null) {
            AuthorGalleryWindow(first.submissions, 2, first.hasNext && first.submissions.isNotEmpty())
        } else {
            AuthorGalleryWindow(
                items = (first.submissions + seq.items).distinctBy { it.id },
                nextPage = seq.nextPage,
                hasMore = seq.hasMore
            )
        }
    }

    /** 连续抓取 [from, to] 页（不写队列），用于「目标页 ±1」窗口。 */
    private suspend fun pagesAuthorGalleryWindow(
        source: com.furay.app.data.model.AuthorGallerySource,
        from: Int,
        to: Int
    ): AuthorGalleryWindow? {
        var items = emptyList<Submission>()
        var lastPage = from - 1
        var hasMore = false
        var page = from
        while (page <= to) {
            val payload = fetchAuthorGalleryPage(source, page) ?: break
            // 越过真实末页（站点仍返回 200，但无条目且无下一页）
            if (payload.submissions.isEmpty() && !payload.hasNext) break
            items = (items + payload.submissions).distinctBy { it.id }
            lastPage = page
            hasMore = payload.hasNext
            page++
        }
        if (lastPage < from) return null
        return AuthorGalleryWindow(items, nextPage = lastPage + 1, hasMore = hasMore)
    }

    /** 从 [from] 起顺序抓页直到命中 [stopAtId] / [to] / 页数上限。 */
    private suspend fun sequentialAuthorGalleryWindow(
        source: com.furay.app.data.model.AuthorGallerySource,
        from: Int,
        to: Int,
        stopAtId: String?
    ): AuthorGalleryWindow? {
        val items = mutableListOf<Submission>()
        var page = from
        var hasMore = true
        var fetched = 0
        val hardCap = to.coerceAtMost(from + AUTHOR_GALLERY_LOCATE_MAX_PAGES - 1)
        while (page <= hardCap && fetched < AUTHOR_GALLERY_LOCATE_MAX_PAGES) {
            val payload = fetchAuthorGalleryPage(source, page) ?: break
            fetched++
            val batch = payload.submissions
            if (batch.isEmpty()) {
                hasMore = payload.hasNext
                if (!hasMore) break
                page++
                continue
            }
            items.addAll(batch)
            hasMore = payload.hasNext
            page++
            if (stopAtId != null && batch.any { it.id == stopAtId }) break
        }
        if (items.isEmpty()) return null
        return AuthorGalleryWindow(items.distinctBy { it.id }, nextPage = page, hasMore = hasMore)
    }

    /**
     * 按提交 id 单调递减的事实二分目标页。探测页即使被 NSFW/屏蔽词过滤掉部分条目，
     * 首尾 id 仍能界定该页覆盖的 id 区间；整页为空且无下一页 = 越过真实末页，收紧上界。
     */
    private suspend fun binarySearchAuthorGalleryPage(
        source: com.furay.app.data.model.AuthorGallerySource,
        targetPostId: String,
        lo0: Int,
        hi0: Int
    ): Int? {
        val target = targetPostId.toLongOrNull() ?: return null
        var lo = lo0
        var hi = hi0
        var probes = 0
        while (lo <= hi && probes < AUTHOR_GALLERY_MAX_PROBES) {
            probes++
            val mid = (lo + hi) / 2
            val payload = fetchAuthorGalleryPage(source, mid) ?: return null
            val ids = payload.submissions.mapNotNull { it.id.toLongOrNull() }
            if (ids.isEmpty()) {
                // 空页 + 无下一页：总数虚高，真实末页在这之前
                if (!payload.hasNext) hi = mid - 1 else return null
                continue
            }
            val first = ids.first()
            val last = ids.last()
            when {
                target in last..first -> return mid
                target > first -> hi = mid - 1
                else -> lo = mid + 1
            }
        }
        return null
    }

    /**
     * 定位当前作品：命中即零请求；否则按 minigallery 总数二分定位，队列替换为
     * 「目标页 ±1」窗口。列表里已有该作品时只补记总数，不再发请求。
     * [neighbourIds] 来自 minigallery 的 Older/Newer，仅用于复核窗口是否贴合（可空）。
     */
    fun locateAuthorGallery(
        source: com.furay.app.data.model.AuthorGallerySource,
        targetPostId: String,
        galleryTotal: Int = 0,
        neighbourIds: List<String> = emptyList()
    ) {
        val key = source.feedKey
        if (key.isEmpty() || targetPostId.isBlank()) return
        val feed = _authorGalleryFeeds.value[key]
        if (feed?.items?.any { it.id == targetPostId } == true) {
            if (galleryTotal > feed.knownTotal) {
                updateAuthorGalleryFeed(key) { it.copy(knownTotal = galleryTotal) }
            }
            return
        }
        // 已有一条抓取链在跑：记下新目标，链尾会自动续跑（条带定位中时点进另一件作品的竞态）
        if (authorGalleryJobs[key]?.isActive == true) {
            authorGalleryPendingTargets[key] = targetPostId
            return
        }
        val total = if (galleryTotal > 0) galleryTotal else feed?.knownTotal ?: 0
        authorGalleryJobs[key] = viewModelScope.launch {
            try {
                var target: String? = targetPostId
                var rounds = 0
                while (rounds < AUTHOR_GALLERY_LOCATE_MAX_ROUNDS) {
                    rounds++
                    val roundTarget = target ?: break
                    // 相邻作品 id 只对首个目标有效（后续目标是别处点进来的）
                    val roundNeighbours = if (rounds == 1) neighbourIds else emptyList()
                    updateAuthorGalleryFeed(key) {
                        it.copy(source = source, loading = true, knownTotal = maxOf(it.knownTotal, total))
                    }
                    val window = try {
                        com.furay.app.data.remote.withScrapePriority(
                            com.furay.app.data.remote.ScrapeThrottle.Priority.BACKGROUND
                        ) {
                            locateAuthorGalleryWindow(source, roundTarget, total, roundNeighbours)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        updateAuthorGalleryFeed(key) { it.copy(loading = false) }
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    updateAuthorGalleryFeed(key) { current ->
                        if (window == null) {
                            current.copy(loading = false)
                        } else {
                            current.copy(
                                source = source,
                                items = window.items,
                                nextPage = window.nextPage,
                                hasMore = window.hasMore,
                                loading = false,
                                locatedPostId =
                                    if (window.items.any { it.id == roundTarget }) roundTarget else current.locatedPostId,
                                knownTotal = maxOf(current.knownTotal, total)
                            )
                        }
                    }
                    val pending = authorGalleryPendingTargets.remove(key)
                    val pendingMissing = pending != null && pending != roundTarget &&
                        _authorGalleryFeeds.value[key]?.items.orEmpty().none { it.id == pending }
                    target = if (pendingMissing) pending else null
                }
            } finally {
                authorGalleryPendingTargets.remove(key)
                authorGalleryJobs.remove(key)
            }
        }
    }

    /** 路由 source（`author_<feedKey>`）定位：进程重启后没有内存来源时由键还原。 */
    fun locateAuthorGalleryByKey(feedKey: String, targetPostId: String) {
        val feed = _authorGalleryFeeds.value[feedKey]
        val source = feed?.source
            ?: com.furay.app.data.model.parseAuthorGalleryFeedKey(feedKey)
            ?: return
        locateAuthorGallery(source, targetPostId, feed?.knownTotal ?: 0)
    }

    /** 条带滚到尾端 / Pager 接近队列尾部时，按需再抓一页。 */
    fun extendAuthorGallery(feedKey: String) {
        val feed = _authorGalleryFeeds.value[feedKey] ?: return
        val source = feed.source
            ?: com.furay.app.data.model.parseAuthorGalleryFeedKey(feedKey)
            ?: return
        if (!feed.hasMore || feed.loading) return
        if (authorGalleryJobs[feedKey]?.isActive == true) return
        val page = feed.nextPage
        authorGalleryJobs[feedKey] = viewModelScope.launch {
            try {
                val payload = fetchAuthorGalleryPage(source, page) ?: return@launch
                updateAuthorGalleryFeed(feedKey) { current ->
                    current.copy(
                        source = current.source ?: source,
                        items = (current.items + payload.submissions).distinctBy { it.id },
                        nextPage = page + 1,
                        // 整页被过滤时保持可续抓，直到站点明确没有下一页
                        hasMore = payload.hasNext
                    )
                }
            } finally {
                authorGalleryJobs.remove(feedKey)
            }
        }
    }

    /** 持久化搜索框草稿（托管在 VM 中，切 tab / 滚动收起 / 进详情返回不再清空搜索词）。 */
    val searchBarDraft = com.furay.app.ui.screens.SearchBarDraftState()

    /**
     * 服务端检索统计（#query-stats：逐词命中 + 结果区间 + 耗时）。
     * 随一次搜索原子更新；null = 尚无/已失效。取代旧的逐词全量搜索假计数。
     */
    private val _searchQueryStats = MutableStateFlow<com.furay.app.data.model.SearchQueryStats?>(null)
    val searchQueryStats: StateFlow<com.furay.app.data.model.SearchQueryStats?> =
        _searchQueryStats.asStateFlow()

    /**
     * 发起一次全新搜索：原子替换 (查询词, 筛选)，取消旧请求，
     * 旧回包按代次号丢弃——单次查询逻辑独立闭环。
     */
    fun loadSearch(
        query: String,
        filters: com.furay.app.data.model.SearchFilters? = null,
        initialPage: Int = 1
    ) {
        if (filters != null) _searchFilters.value = filters.normalized()
        val currentFilters = _searchFilters.value.normalized()
        if (query.isBlank() && !currentFilters.hasKeywords) return
        val safePage = initialPage.coerceAtLeast(1)
        _searchQuery.value = query
        searchBarDraft.syncFromQuery(query)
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
        _searchErrorMessage.value = null
        _errorMessage.value = null
        _searchLoading.value = true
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

    fun loadSubmission(postId: String, forceRetry: Boolean = false) {
        if (!forceRetry) {
            _submissionDetails.value[postId]?.let { cached ->
                _submissionErrors.update { it - postId }
                // 已在内存：不重复抓取，但仍把浏览历史/统计顶到最新；真实到访 → visited
                viewModelScope.launch {
                    cardStatsCache.put(postId, cardStatsOf(cached, visited = true))
                    val signalSource = if (cached.isFavorited) {
                        RecommendationSignalSource.FAVORITED
                    } else {
                        RecommendationSignalSource.HISTORY
                    }
                    recommendationStore.recordSubmission(cached, signalSource)
                }
                return
            }
        }
        if (postId in _loadingSubmissionIds.value) return

        viewModelScope.launch {
            _loadingSubmissionIds.update { it + postId }
            _submissionErrors.update { it - postId }
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val result = repository.getSubmission(postId)
                if (result != null) {
                    putSubmissionDetail(postId, result)
                    if (repository.isLoggedIn()) {
                        knownFavoritesStore.setFavorited(postId, result.isFavorited)
                    }
                    cardStatsCache.put(postId, cardStatsOf(result, visited = true))
                    val signalSource = if (result.isFavorited) {
                        RecommendationSignalSource.FAVORITED
                    } else {
                        RecommendationSignalSource.HISTORY
                    }
                    recommendationStore.recordSubmission(result, signalSource)
                } else {
                    val errText = getApplication<Application>().getString(R.string.error_load_details)
                    _errorMessage.value = errText
                    putSubmissionError(postId, errText)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val errText = when (e) {
                    // CF 封禁/限流错误页：本地化文案，别把技术性异常消息直接甩给用户
                    is com.furay.app.data.remote.CloudflareBlockedException ->
                        getApplication<Application>().getString(R.string.error_cloudflare_blocked, e.status)
                    is com.furay.app.data.remote.GuestBlockedException ->
                        getApplication<Application>().getString(R.string.error_login_required_view)
                    else -> e.message
                        ?: getApplication<Application>().getString(R.string.error_unknown)
                }
                _errorMessage.value = errText
                putSubmissionError(postId, errText)
            } finally {
                _loadingSubmissionIds.update { it - postId }
                _isLoading.value = _loadingSubmissionIds.value.isNotEmpty() ||
                    _browseLoading.value || _latestLoading.value || _searchLoading.value
            }
        }
    }

    private fun putSubmissionError(postId: String, message: String) {
        _submissionErrors.update { current ->
            val merged = LinkedHashMap<String, String>(current.size + 1)
            for ((k, v) in current) {
                if (k != postId) merged[k] = v
            }
            merged[postId] = message
            val iter = merged.entries.iterator()
            while (merged.size > MAX_SUBMISSION_ERRORS && iter.hasNext()) {
                iter.next()
                iter.remove()
            }
            merged
        }
    }

    /**
     * 下载一件作品：直接传入完整 [Submission] 给 [DownloadManager]，确保非图片媒体取到原件、
     * 自定义命名模板/媒体元数据/音乐封面嵌入/同名缩略图全链路可用。
     */
    fun downloadImage(sub: Submission) {
        if (sub.id.isNotBlank()) {
            viewModelScope.launch {
                recommendationStore.recordSubmission(sub, RecommendationSignalSource.DOWNLOADED)
            }
        }
        DownloadManager.enqueue(
            context = getApplication(),
            sub = sub
        )
    }

    fun logout() {
        viewModelScope.launch {
            browseLoadJob?.cancel()
            cancelAllGalleryPreloads()
            authorGalleryJobs.values.forEach { it.cancel() }
            authorGalleryJobs.clear()
            authorGalleryPendingTargets.clear()
            _authorGalleryFeeds.value = emptyMap()
            _submissionDetails.value = emptyMap()
            _submissionErrors.value = emptyMap()
            synchronized(detailSyncLock) { detailSyncedAt.clear() }
            GalleryPageCache.clearAll(getApplication())
            repository.logout()
            _isLoggedIn.value = false
            _username.value = ""
            _browseSubmissions.value = emptyList()
            _latestSubmissions.value = emptyList()
            _searchSubmissions.value = emptyList()
            _browseRestoredFromCache.value = false
            _latestRestoredFromCache.value = false
            _browseErrorMessage.value = null
            _latestErrorMessage.value = null
            _searchErrorMessage.value = null
            _recommendationStatus.value = RecommendationFeedStatus()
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
                val ctx = getApplication<Application>()
                // 先关闭旧 ImageLoader 与 OkHttpClient、删除磁盘缓存目录，再重建并注册单例，
                // 避免旧连接池/线程池泄漏以及删除与重建竞态
                com.furay.app.ui.components.ImageLoaderFactory.reset(ctx, deleteDiskCacheDir = true)
                GalleryPageCache.clearAll(ctx)
                GalleryThumbnailPreheater.clear()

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
        _browseErrorMessage.value = null
        _latestErrorMessage.value = null
        _searchErrorMessage.value = null
    }

    fun setDownloadFolder(folder: String) {
        viewModelScope.launch {
            repository.saveDownloadFolder(folder)
        }
    }
}
