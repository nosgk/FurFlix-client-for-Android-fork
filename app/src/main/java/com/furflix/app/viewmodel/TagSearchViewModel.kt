package com.furflix.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.furflix.app.R
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.model.GalleryPaginationMode
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.Submission
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TagSearchViewModel(
    application: Application,
    initialQuery: String
) : AndroidViewModel(application) {

    private val repository = FurRepository.getInstance(application)

    private val _submissions = MutableStateFlow<List<Submission>>(emptyList())
    val submissions: StateFlow<List<Submission>> = _submissions.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _searchFilters = MutableStateFlow(com.furflix.app.data.model.SearchFilters())
    val searchFilters: StateFlow<com.furflix.app.data.model.SearchFilters> = _searchFilters.asStateFlow()

    private val _searchQuery = MutableStateFlow(initialQuery)
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** 持久化搜索框草稿：进入标签搜索页即显示当前查询词，并在重搜/返回时保留。 */
    val searchBarDraft = com.furflix.app.ui.screens.SearchBarDraftState().apply {
        syncFromQuery(initialQuery)
    }

    /** 服务端检索统计（#query-stats：逐词命中 + 结果区间 + 耗时）。 */
    private val _queryStats = MutableStateFlow<com.furflix.app.data.model.SearchQueryStats?>(null)
    val queryStats: StateFlow<com.furflix.app.data.model.SearchQueryStats?> = _queryStats.asStateFlow()

    private val _tagSuggestions = MutableStateFlow<List<String>>(emptyList())
    val tagSuggestions: StateFlow<List<String>> = _tagSuggestions.asStateFlow()

    private var tagSearchJob: kotlinx.coroutines.Job? = null

    // ── 搜索请求生命周期：唯一 Job + 递增代次号，旧请求取消、过期回包丢弃 ──
    private var searchJob: kotlinx.coroutines.Job? = null
    private var loadMoreJob: kotlinx.coroutines.Job? = null
    private var searchGeneration = 0

    private var currentPage = 1
    private var hasMore = true

    /** 仅在新搜索 / 筛选重搜 / 下拉刷新时自增，详情页返回不回顶 */
    private val _scrollResetEpoch = MutableStateFlow(0)
    val scrollResetEpoch: StateFlow<Int> = _scrollResetEpoch.asStateFlow()

    private val galleryPager by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _submissions.value = payload.submissions
                if (payload.searchStats != null || payload.page == 1) {
                    _queryStats.value = payload.searchStats
                }
                if (payload.submissions.isEmpty() && payload.page == 1) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.empty_search_results)
                } else {
                    _errorMessage.value = null
                }
            },
            onPageAppended = { payload ->
                _submissions.value = (_submissions.value + payload.submissions).distinctBy { it.id }
            },
            onPagePrepended = { payload ->
                _submissions.value = (payload.submissions + _submissions.value).distinctBy { it.id }
            },
            onLoadingChanged = { loading ->
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_submissions.value.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
                }
            }
        )
    }

    val galleryPagination: StateFlow<GalleryPaginationState> get() = galleryPager.state

    fun updateWarmingSpec(spec: ThumbnailWarmingSpec) = galleryPager.updateWarmingSpec(spec)
    fun nextPage() = galleryPager.nextPage()
    fun appendNextPage() = galleryPager.appendNextPage()
    fun prependPrevPage() = galleryPager.prependPrevPage()
    fun reportVisiblePage(page: Int) = galleryPager.reportVisiblePage(page)
    fun prevPage() = galleryPager.prevPage()
    fun jumpToPage(page: Int) = galleryPager.jumpToPage(page)
    fun preloadNextPages(count: Int) = galleryPager.preloadNextPages(count)
    fun preloadCurrentPage() = galleryPager.preloadCurrentPage()
    fun cancelPreload() = galleryPager.cancelPreload()
    fun clearPreloadError() = galleryPager.clearPreloadError()
    fun retryFailure() = galleryPager.retryLastFailure()

    init {
        loadSearch()
    }

    fun loadSearch(
        newQuery: String = _searchQuery.value,
        filters: com.furflix.app.data.model.SearchFilters? = null,
        initialPage: Int = 1
    ) {
        if (filters != null) _searchFilters.value = filters.normalized()
        if (newQuery != _searchQuery.value) _searchQuery.value = newQuery
        searchBarDraft.syncFromQuery(newQuery)
        val safePage = initialPage.coerceAtLeast(1)
        _errorMessage.value = null
        _isLoading.value = true
        val trimmed = newQuery.trim()
        if (trimmed.isNotEmpty()) {
            viewModelScope.launch {
                repository.addRecentSearch(trimmed)
            }
        }
        currentPage = safePage
        hasMore = true

        searchJob?.cancel()
        loadMoreJob?.cancel()
        galleryPager.cancelPreload()
        val gen = ++searchGeneration
        searchJob = viewModelScope.launch {
            executeSearch(newQuery, _searchFilters.value, gen, safePage)
        }
    }

    /** 下拉刷新：重放当前关键词与筛选（分页从第 1 页重来）。 */
    fun refresh() {
        loadSearch(_searchQuery.value)
    }

    /** 筛选变更触发的重搜：防抖合并连续调整。 */
    fun updateSearchFilters(filters: com.furflix.app.data.model.SearchFilters) {
        val norm = filters.normalized()
        _searchFilters.value = norm
        searchJob?.cancel()
        loadMoreJob?.cancel()
        galleryPager.cancelPreload()
        val gen = ++searchGeneration
        searchJob = viewModelScope.launch {
            delay(SEARCH_RELOAD_DEBOUNCE_MS)
            executeSearch(_searchQuery.value, norm, gen)
        }
    }

    private suspend fun executeSearch(
        query: String,
        filters: com.furflix.app.data.model.SearchFilters,
        gen: Int,
        initialPage: Int = 1
    ) {
        val nsfw = repository.nsfwEnabledFlow.first()
        if (gen != searchGeneration) return
        val norm = filters.normalized()
        val safePage = initialPage.coerceAtLeast(1)
        val ctxKey = GalleryPaginationController.searchContextKey(query, norm, nsfw)
        galleryPager.configureContext(
            contextKey = ctxKey,
            mode = GalleryPaginationMode.PAGE_NUMBERED
        ) { page, _ ->
            repository.searchWithPagination(query, page, norm)
        }
        _submissions.value = emptyList()
        _queryStats.value = null
        _scrollResetEpoch.update { it + 1 }
        galleryPager.invalidateCurrentContext()
        galleryPager.loadPage(safePage, forceNetwork = true)
    }

    fun loadMore() {
        nextPage()
    }

    fun fetchTagSuggestions(prefix: String) {
        tagSearchJob?.cancel()
        if (prefix.isBlank()) {
            _tagSuggestions.value = emptyList()
            return
        }
        tagSearchJob = viewModelScope.launch {
            delay(300) // Debounce 300ms
            _tagSuggestions.value = repository.searchTags(prefix)
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    companion object {
        private const val SEARCH_RELOAD_DEBOUNCE_MS = 450L
    }

    class Factory(
        private val application: Application,
        private val query: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(TagSearchViewModel::class.java)) {
                return TagSearchViewModel(application, query) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
