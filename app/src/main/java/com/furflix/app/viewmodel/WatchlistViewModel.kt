package com.furflix.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.furflix.app.R
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.model.GalleryPaginationMode
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.WatchlistUser
import com.furflix.app.data.remote.FavoritesSearchEngine
import com.furflix.app.data.remote.FavoritesSearchState
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.SubmissionFilterState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class WatchlistViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = FurRepository.getInstance(application)

    private val _followingList = MutableStateFlow<List<WatchlistUser>>(emptyList())
    val followingList: StateFlow<List<WatchlistUser>> = _followingList.asStateFlow()

    private val _followersList = MutableStateFlow<List<WatchlistUser>>(emptyList())
    val followersList: StateFlow<List<WatchlistUser>> = _followersList.asStateFlow()

    private val _favoritesList = MutableStateFlow<List<Submission>>(emptyList())
    val favoritesList: StateFlow<List<Submission>> = _favoritesList.asStateFlow()

    private val _followingHasMoreState = MutableStateFlow(false)
    val followingHasMore: StateFlow<Boolean> = _followingHasMoreState.asStateFlow()

    private val _followersHasMoreState = MutableStateFlow(false)
    val followersHasMore: StateFlow<Boolean> = _followersHasMoreState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _loggedInUsername = MutableStateFlow("")
    val loggedInUsername: StateFlow<String> = _loggedInUsername.asStateFlow()

    companion object {
        const val TAB_FAVORITES = 0
        const val TAB_FOLLOWING = 1
        const val TAB_FOLLOWERS = 2
    }

    private val _currentTab = MutableStateFlow(TAB_FAVORITES)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    private var followingPage = 1
    private var followersPage = 1
    private var favoritesPage = 1
    private var followingMore = true
    private var followersMore = true
    private var favoritesMore = true

    private var _lastNsfwEnabled: Boolean? = null

    /** 我的收藏全页遍历搜索引擎与筛选状态（托管在 VM 中，进详情页返回不丢结果）。 */
    private val favoritesSearchEngine = FavoritesSearchEngine(viewModelScope)
    val favoritesSearchState: StateFlow<FavoritesSearchState> = favoritesSearchEngine.state
    private val _favoritesFilter = MutableStateFlow(SubmissionFilterState())
    val favoritesFilter: StateFlow<SubmissionFilterState> = _favoritesFilter.asStateFlow()

    /** 个人收藏画廊（FA 游标分页）的分页与后台缩略图预加载控制器。 */
    private val favoritesPager: GalleryPaginationController by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _favoritesList.value = payload.submissions
                favoritesMore = payload.hasNext
                if (payload.submissions.isNotEmpty()) {
                    com.furflix.app.data.local.KnownFavoritesStore.getInstance(getApplication())
                        .markAll(payload.submissions.map { it.id }, markSynced = payload.page == 1)
                }
                if (payload.page == 1 && payload.submissions.isNotEmpty()) {
                    val key = favoritesPager.state.value.contextKey
                    if (key.isNotEmpty()) {
                        favoritesSearchEngine.seedFirstPage(key, payload)
                    }
                }
                if (payload.submissions.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.profile_no_favorites)
                } else {
                    _errorMessage.value = null
                }
            },
            onPageAppended = { payload ->
                _favoritesList.value = (_favoritesList.value + payload.submissions).distinctBy { it.id }
                favoritesMore = payload.hasNext
                if (payload.submissions.isNotEmpty()) {
                    com.furflix.app.data.local.KnownFavoritesStore.getInstance(getApplication())
                        .markAll(payload.submissions.map { it.id })
                }
            },
            onLoadingChanged = { loading ->
                if (loading || _isLoading.value) _isLoading.value = loading
            },
            onPageLoadError = { e ->
                if (_favoritesList.value.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
                }
            }
        )
    }

    val favoritesPagination: StateFlow<GalleryPaginationState> get() = favoritesPager.state

    fun updateWarmingSpec(spec: ThumbnailWarmingSpec) = favoritesPager.updateWarmingSpec(spec)
    fun nextFavoritesPage() = favoritesPager.nextPage()
    fun appendNextFavoritesPage() = favoritesPager.appendNextPage()
    fun prevFavoritesPage() = favoritesPager.prevPage()
    fun jumpToFavoritesPage(page: Int) = favoritesPager.jumpToPage(page)
    fun preloadNextFavoritesPages(count: Int) = favoritesPager.preloadNextPages(count)
    fun preloadCurrentFavoritesPage() = favoritesPager.preloadCurrentPage()
    fun cancelFavoritesPreload() = favoritesPager.cancelPreload()
    fun clearFavoritesPreloadError() = favoritesPager.clearPreloadError()
    fun retryFavoritesFailure() = favoritesPager.retryLastFailure()

    fun updateFavoritesFilter(filter: SubmissionFilterState, immediate: Boolean = false) {
        _favoritesFilter.value = filter
        viewModelScope.launch {
            val username = repository.getUsername()
            if (username.isEmpty()) return@launch
            val nsfw = repository.nsfwEnabledFlow.first()
            val ctxKey = GalleryPaginationController.myFavoritesContextKey(username, nsfw)
            favoritesSearchEngine.updateFilter(
                contextKey = ctxKey,
                filter = filter,
                debounceMs = if (immediate) 0L else 450L
            ) { page, cursorUrl ->
                repository.getUserFavoritesWithPagination(username, page, cursorUrl)
            }
        }
    }

    fun submitFavoritesSearch() = updateFavoritesFilter(_favoritesFilter.value, immediate = true)
    fun stopFavoritesSearch() = favoritesSearchEngine.stopScan()
    fun continueFavoritesSearch() = favoritesSearchEngine.continueScan()
    fun retryFavoritesSearch() = favoritesSearchEngine.retryScan()

    init {
        _loggedInUsername.value = repository.getUsername()
        loadData()
        viewModelScope.launch {
            repository.nsfwEnabledFlow.collect { nsfw ->
                if (_lastNsfwEnabled != null && _lastNsfwEnabled != nsfw) {
                    favoritesSearchEngine.invalidate()
                    _favoritesFilter.value = SubmissionFilterState()
                    _favoritesList.value = emptyList()
                    if (_currentTab.value == TAB_FAVORITES) {
                        loadData(force = true)
                    }
                }
                _lastNsfwEnabled = nsfw
            }
        }
    }

    fun setTab(tab: Int) {
        if (_currentTab.value != tab) {
            if (tab != TAB_FAVORITES) {
                favoritesPager.cancelPreload()
            }
            _currentTab.value = tab
            loadData()
        }
    }

    fun refreshIfNeeded() {
        val currentUsername = repository.getUsername()
        if (currentUsername != _loggedInUsername.value) {
            favoritesPager.cancelPreload()
            favoritesSearchEngine.invalidate()
            _favoritesFilter.value = SubmissionFilterState()
            _loggedInUsername.value = currentUsername
            _favoritesList.value = emptyList()
            _followingList.value = emptyList()
            _followersList.value = emptyList()
            if (currentUsername.isNotEmpty()) {
                loadData(force = true)
            }
        } else if (currentUsername.isNotEmpty() && _errorMessage.value?.contains("log in", ignoreCase = true) == true) {
            _errorMessage.value = null
            loadData(force = true)
        }
    }

    /**
     * Pull-to-refresh entry: reload page 1 of the current tab in place.
     * Clears nothing up front so [loadData]'s skip-if-cached guard is bypassed
     * explicitly instead of blanking the list into the full-screen spinner —
     * the pull overlay is the only visible feedback.
     */
    fun refresh() {
        when (_currentTab.value) {
            TAB_FAVORITES -> {
                favoritesPage = 1
                favoritesMore = true
                favoritesSearchEngine.invalidate()
                val activeFilter = _favoritesFilter.value
                if (activeFilter.query.isNotBlank() || activeFilter.type != com.furflix.app.ui.components.SubmissionTypeGroup.ALL) {
                    updateFavoritesFilter(activeFilter, immediate = true)
                }
            }
            TAB_FOLLOWING -> { followingPage = 1; followingMore = true }
            TAB_FOLLOWERS -> { followersPage = 1; followersMore = true }
        }
        loadData(force = true)
    }

    private fun loadData(force: Boolean = false) {
        val tab = _currentTab.value
        val currentList = when (tab) {
            TAB_FAVORITES -> _favoritesList.value
            TAB_FOLLOWING -> _followingList.value
            TAB_FOLLOWERS -> _followersList.value
            else -> emptyList()
        }
        if (currentList.isNotEmpty() && !force) return

        when (tab) {
            TAB_FAVORITES -> {
                favoritesPage = 1
                favoritesMore = true
                _errorMessage.value = null
                _isLoading.value = true
                viewModelScope.launch {
                    val username = repository.getUsername()
                    if (username.isEmpty()) {
                        _errorMessage.value = getApplication<Application>().getString(R.string.profile_login_required)
                        favoritesMore = false
                        _isLoading.value = false
                        return@launch
                    }
                    val nsfw = repository.nsfwEnabledFlow.first()
                    val ctxKey = GalleryPaginationController.myFavoritesContextKey(username, nsfw)
                    favoritesPager.configureContext(
                        contextKey = ctxKey,
                        mode = GalleryPaginationMode.CURSOR
                    ) { page, cursorUrl ->
                        repository.getUserFavoritesWithPagination(username, page, cursorUrl)
                    }
                    favoritesPager.invalidateCurrentContext()
                    favoritesPager.loadPage(1, forceNetwork = true)
                }
                return
            }
            TAB_FOLLOWING -> { followingPage = 1; followingMore = true }
            TAB_FOLLOWERS -> { followersPage = 1; followersMore = true }
        }

        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val username = repository.getUsername()
                if (username.isEmpty()) {
                    _errorMessage.value = getApplication<Application>().getString(R.string.profile_login_required)
                    when (tab) {
                        TAB_FOLLOWING -> followingMore = false
                        TAB_FOLLOWERS -> followersMore = false
                    }
                } else when (tab) {
                    TAB_FOLLOWING -> {
                        val (users, hasNext) = repository.getWatchlistBy(username, followingPage)
                        _followingList.value = users
                        followingMore = hasNext
                        _followingHasMoreState.value = hasNext
                        if (users.isEmpty()) _errorMessage.value = getApplication<Application>().getString(R.string.empty_watching)
                    }
                    TAB_FOLLOWERS -> {
                        val (users, hasNext) = repository.getWatchlistTo(username, followersPage)
                        _followersList.value = users
                        followersMore = hasNext
                        _followersHasMoreState.value = hasNext
                        if (users.isEmpty()) _errorMessage.value = getApplication<Application>().getString(R.string.empty_watchers)
                    }
                }
            } catch (e: Exception) {
                Log.e("WatchlistVM", "loadData: exception", e)
                _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
            }
            _isLoading.value = false
        }
    }

    fun loadMore() {
        val tab = _currentTab.value
        if (tab == TAB_FAVORITES) {
            nextFavoritesPage()
            return
        }
        val hasMore = when (tab) {
            TAB_FAVORITES -> favoritesMore
            TAB_FOLLOWING -> followingMore
            TAB_FOLLOWERS -> followersMore
            else -> false
        }
        if (_isLoadingMore.value || !hasMore) return

        viewModelScope.launch {
            _isLoadingMore.value = true
            when (tab) {
                TAB_FAVORITES -> favoritesPage++
                TAB_FOLLOWING -> followingPage++
                TAB_FOLLOWERS -> followersPage++
            }

            try {
                val username = repository.getUsername()
                when (tab) {
                    TAB_FAVORITES -> {
                        val more = repository.getUserFavorites(username, favoritesPage)
                        if (more.isEmpty()) {
                            // Truly no more results from FA
                            favoritesMore = false
                            favoritesPage--
                        } else {
                            val uniqueMore = more.filter { newSub -> _favoritesList.value.none { it.id == newSub.id } }
                            if (uniqueMore.isNotEmpty()) {
                                _favoritesList.value = _favoritesList.value + uniqueMore
                                favoritesMore = true
                            } else {
                                // All items were dupes (e.g. fallback fetched same page) — stop
                                favoritesMore = false
                                favoritesPage--
                            }
                        }
                    }
                    TAB_FOLLOWING -> {
                        val (more, hasNext) = repository.getWatchlistBy(username, followingPage)
                        followingMore = hasNext
                        _followingHasMoreState.value = hasNext
                        if (more.isNotEmpty()) {
                            _followingList.value = (_followingList.value + more)
                                .distinctBy { it.username.lowercase() }
                        }
                    }
                    TAB_FOLLOWERS -> {
                        val (more, hasNext) = repository.getWatchlistTo(username, followersPage)
                        followersMore = hasNext
                        _followersHasMoreState.value = hasNext
                        if (more.isNotEmpty()) {
                            _followersList.value = (_followersList.value + more)
                                .distinctBy { it.username.lowercase() }
                        }
                    }
                }
            } catch (e: Exception) {
                when (tab) {
                    TAB_FAVORITES -> favoritesPage--
                    TAB_FOLLOWING -> followingPage--
                    TAB_FOLLOWERS -> followersPage--
                }
            }
            _isLoadingMore.value = false
        }
    }
}
