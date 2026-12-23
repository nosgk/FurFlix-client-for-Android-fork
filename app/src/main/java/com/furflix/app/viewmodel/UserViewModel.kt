package com.furflix.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.furflix.app.R
import com.furflix.app.data.local.ListCacheStore
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.GalleryFolder
import com.furflix.app.data.model.GalleryPaginationMode
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.UserProfile
import com.furflix.app.data.model.WatchlistUser
import com.furflix.app.data.remote.CloudflareBlockedException
import com.furflix.app.data.remote.FavoritesSearchEngine
import com.furflix.app.data.remote.FavoritesSearchState
import com.furflix.app.data.remote.GuestBlockedException
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.SubmissionFilterState
import com.furflix.app.ui.components.SubmissionTypeGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class UserViewModel(
    application: Application,
    private val username: String,
    /** 进入用户页时选中的 tab：深链/“别人的收藏夹”可直达收藏，默认画廊。 */
    initialTab: Int = TAB_GALLERY,
    /**
     * 是否自动加载首屏。文件夹直达传 false：由 [openFolder] 接管加载，
     * 避免先发出的画廊请求晚到后覆盖文件夹列表。
     */
    autoLoadInitial: Boolean = true
) : AndroidViewModel(application) {

    private val repository = FurRepository.getInstance(application)
    private val listCache = com.furflix.app.data.local.ListCacheStore.getInstance(application)

    private suspend fun currentNsfw(): Boolean = repository.nsfwEnabledFlow.first()

    private val _submissions = MutableStateFlow<List<Submission>>(emptyList())
    val submissions: StateFlow<List<Submission>> = _submissions.asStateFlow()

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _isTogglingWatch = MutableStateFlow(false)
    val isTogglingWatch: StateFlow<Boolean> = _isTogglingWatch.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _watchingList = MutableStateFlow<List<WatchlistUser>>(emptyList())
    val watchingList: StateFlow<List<WatchlistUser>> = _watchingList.asStateFlow()

    private val _watchersList = MutableStateFlow<List<WatchlistUser>>(emptyList())
    val watchersList: StateFlow<List<WatchlistUser>> = _watchersList.asStateFlow()

    private val _watchingHasMore = MutableStateFlow(false)
    val watchingHasMore: StateFlow<Boolean> = _watchingHasMore.asStateFlow()

    private val _watchersHasMore = MutableStateFlow(false)
    val watchersHasMore: StateFlow<Boolean> = _watchersHasMore.asStateFlow()

    private val _journals = MutableStateFlow<List<com.furflix.app.data.model.Journal>>(emptyList())
    val journals: StateFlow<List<com.furflix.app.data.model.Journal>> = _journals.asStateFlow()
    private var journalsPage = 1
    private var journalsMore = true

    private var currentPage = 1
    private var watchingPage = 1
    private var watchersPage = 1
    private var watchingMore = true
    private var watchersMore = true
    private var contentMore = true

    private val _currentTab = MutableStateFlow(initialTab)
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    /** 画廊文件夹浏览模式：非空 = 正在该文件夹内浏览。 */
    private val _activeFolder = MutableStateFlow<GalleryFolder?>(null)
    val activeFolder: StateFlow<GalleryFolder?> = _activeFolder.asStateFlow()
    private var folderPage = 1
    private var folderMore = true

    companion object {
        const val TAB_GALLERY = 0
        const val TAB_FAVORITES = 1
        const val TAB_WATCHING = 2
        const val TAB_WATCHERS = 3
        const val TAB_JOURNALS = 4

        /** 画廊 tab 内的两个顶级分区，与 FA 侧栏 default-folders 对应（Main Gallery / Scraps）。 */
        const val GALLERY_SECTION_MAIN = 0
        const val GALLERY_SECTION_SCRAPS = 1
    }

    /** 仅在刷新 / 分区 / 文件夹切换时自增，详情页返回绝不触发回顶 */
    private val _scrollResetEpoch = MutableStateFlow(0)
    val scrollResetEpoch: StateFlow<Int> = _scrollResetEpoch.asStateFlow()

    /** 画廊 tab 当前分区：主画廊或 Scraps。文件夹浏览只存在于主画廊分区。 */
    private val _gallerySection = MutableStateFlow(GALLERY_SECTION_MAIN)
    val gallerySection: StateFlow<Int> = _gallerySection.asStateFlow()

    private var _lastNsfwEnabled: Boolean? = null

    /** 该用户收藏夹的全页遍历搜索引擎与筛选状态。 */
    private val favoritesSearchEngine = FavoritesSearchEngine(viewModelScope)
    val favoritesSearchState: StateFlow<FavoritesSearchState> = favoritesSearchEngine.state
    private val _favoritesFilter = MutableStateFlow(SubmissionFilterState())
    val favoritesFilter: StateFlow<SubmissionFilterState> = _favoritesFilter.asStateFlow()

    /** 画廊（主画廊 / Scraps / 文件夹 / 收藏）共享的分页与后台缩略图预加载控制器。 */
    private val galleryPager: GalleryPaginationController by lazy {
        GalleryPaginationController(
            context = getApplication(),
            scope = viewModelScope,
            onPageApplied = { payload ->
                _submissions.value = payload.submissions
                if (_currentTab.value == TAB_FAVORITES && payload.page == 1 && payload.submissions.isNotEmpty()) {
                    val key = galleryPager.state.value.contextKey
                    if (key.isNotEmpty()) {
                        favoritesSearchEngine.seedFirstPage(key, payload)
                    }
                }
                if (payload.submissions.isEmpty()) {
                    _errorMessage.value = when {
                        _currentTab.value == TAB_FAVORITES ->
                            getApplication<Application>().getString(R.string.profile_no_favorites)
                        _activeFolder.value != null ->
                            getApplication<Application>().getString(R.string.empty_folder)
                        _gallerySection.value == GALLERY_SECTION_SCRAPS ->
                            getApplication<Application>().getString(R.string.empty_scraps)
                        else ->
                            getApplication<Application>().getString(R.string.empty_gallery)
                    }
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
                    _errorMessage.value = if (e is GuestBlockedException) {
                        getApplication<Application>().getString(R.string.error_login_required_view)
                    } else {
                        getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
                    }
                }
            },
            onFirstPageFetchedFromNetwork = { payload ->
                val tab = _currentTab.value
                val folder = _activeFolder.value
                if (tab == TAB_GALLERY && folder == null) {
                    val key = ListCacheStore.userGallery(username, _gallerySection.value == GALLERY_SECTION_SCRAPS)
                    viewModelScope.launch {
                        listCache.save(key, payload.submissions, currentNsfw(), payload.nextUrl, payload.hasNext)
                    }
                } else if (tab == TAB_FAVORITES) {
                    val key = ListCacheStore.userFavorites(username)
                    viewModelScope.launch {
                        listCache.save(key, payload.submissions, currentNsfw(), payload.nextUrl, payload.hasNext)
                    }
                }
            }
        )
    }

    val galleryPagination: StateFlow<GalleryPaginationState> get() = galleryPager.state

    fun updateWarmingSpec(spec: ThumbnailWarmingSpec) {
        galleryPager.updateWarmingSpec(spec)
    }

    fun nextGalleryPage() = galleryPager.nextPage()
    fun appendNextGalleryPage() = galleryPager.appendNextPage()
    fun prependPrevGalleryPage() = galleryPager.prependPrevPage()
    fun reportVisibleGalleryPage(page: Int) = galleryPager.reportVisiblePage(page)
    fun prevGalleryPage() = galleryPager.prevPage()
    fun jumpToGalleryPage(page: Int) = galleryPager.jumpToPage(page)
    fun preloadNextGalleryPages(count: Int) = galleryPager.preloadNextPages(count)
    fun preloadCurrentGalleryPage() = galleryPager.preloadCurrentPage()
    fun cancelGalleryPreload() = galleryPager.cancelPreload()
    fun clearGalleryPreloadError() = galleryPager.clearPreloadError()
    fun retryGalleryFailure() = galleryPager.retryLastFailure()

    fun updateFavoritesFilter(filter: SubmissionFilterState, immediate: Boolean = false) {
        _favoritesFilter.value = filter
        viewModelScope.launch {
            val nsfw = currentNsfw()
            val ctxKey = GalleryPaginationController.userFavoritesContextKey(username, nsfw)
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
        loadProfile()
        // 首屏按构造时指定的 tab 加载，不再等 NSFW 首帧后无条件 loadGallery：
        // 旧路径会与 NavGraph 的“收藏 tab 直达”竞争，把收藏页覆盖回画廊
        // （表现为“别人的收藏夹”点进去停在用户主页默认 tab）。
        // 列表内部 currentNsfw() 自己会 first() 等开关就绪，无需延后加载。
        if (autoLoadInitial) loadInitialTab()
        // CF 验证通过后若用户页首屏曾失败为空，自动静默重拉，避免用户不得不退出重进
        viewModelScope.launch {
            var seenEpoch = com.furflix.app.data.remote.CloudflareGate.clearanceEpoch.value
            com.furflix.app.data.remote.CloudflareGate.clearanceEpoch.collect { epoch ->
                if (epoch > seenEpoch) {
                    seenEpoch = epoch
                    if (_userProfile.value == null) {
                        loadProfileInternal()
                    }
                    if (_submissions.value.isEmpty() && _errorMessage.value != null &&
                        (_currentTab.value == TAB_GALLERY || _currentTab.value == TAB_FAVORITES)
                    ) {
                        if (_currentTab.value == TAB_FAVORITES) loadFavorites(force = true)
                        else loadGallery(force = true)
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.nsfwEnabledFlow.collect { nsfw ->
                if (_lastNsfwEnabled != null && _lastNsfwEnabled != nsfw) {
                    _submissions.value = emptyList()
                    if (_currentTab.value == TAB_GALLERY) {
                        if (_activeFolder.value != null) {
                            // 文件夹浏览态下切 NSFW:留在原文件夹重载,而不是回落分区列表
                            folderPage = 1
                            folderMore = true
                            loadFolderContent()
                        } else {
                            loadGallery(force = true)
                        }
                    } else if (_currentTab.value == TAB_FAVORITES) {
                        favoritesSearchEngine.invalidate()
                        _favoritesFilter.value = SubmissionFilterState()
                        loadFavorites(force = true)
                    }
                }
                _lastNsfwEnabled = nsfw
            }
        }
    }

    /** 按进入时选中的 tab 加载首屏内容（收藏/关注等直达入口用）。 */
    private fun loadInitialTab() {
        when (_currentTab.value) {
            TAB_FAVORITES -> loadFavorites()
            TAB_WATCHING -> loadWatching()
            TAB_WATCHERS -> loadWatchers()
            TAB_JOURNALS -> loadJournals()
            else -> loadGallery()
        }
    }

    private fun loadProfile() {
        viewModelScope.launch { loadProfileInternal() }
    }

    private suspend fun loadProfileInternal() {
        try {
            val profile = repository.getUserProfile(username)
            _userProfile.value = profile
            // 用户页真实到访才记入浏览历史的“用户”栏；自己的主页不计
            if (profile.username.isNotBlank() &&
                !profile.username.equals(repository.getUsername(), ignoreCase = true)
            ) {
                com.furflix.app.data.local.UserVisitCache.getInstance(getApplication())
                    .put(profile.username, profile.displayName, profile.avatarUrl)
            }
            // Gallery Folders：/gallery/{user}/ 页侧栏的树是权威来源，取不到才回落 profile 自带值
            runCatching { repository.getUserGalleryFolders(username) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { folders ->
                    if (folders != profile.folders) {
                        _userProfile.value = profile.copy(folders = folders)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.warning("UserProfile", "Profile load failed: ${e.javaClass.simpleName}")
            if (_userProfile.value == null && _submissions.value.isEmpty() && _errorMessage.value == null) {
                _errorMessage.value = when (e) {
                    is GuestBlockedException ->
                        getApplication<Application>().getString(R.string.error_login_required_view)
                    is CloudflareBlockedException ->
                        getApplication<Application>().getString(R.string.error_cloudflare_blocked, e.status)
                    else ->
                        getApplication<Application>().getString(R.string.error_generic, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    fun toggleWatch() {
        if (_isTogglingWatch.value) return
        val profile = _userProfile.value ?: return
        if (profile.watchUrl.isEmpty()) return

        _isTogglingWatch.value = true
        val isCurrentlyWatching = profile.isWatching
        val actionUrl = profile.watchUrl

        _userProfile.value = profile.copy(
            isWatching = !isCurrentlyWatching,
            watchUrl = actionUrl.replace(
                if (isCurrentlyWatching) "/unwatch/" else "/watch/",
                if (isCurrentlyWatching) "/watch/" else "/unwatch/"
            )
        )

        viewModelScope.launch {
            try {
                val success = repository.toggleWatch(actionUrl)
                if (!success) {
                    _userProfile.value = profile
                    _errorMessage.value = getApplication<Application>().getString(R.string.error_watch_toggle_failed)
                } else {
                    com.furflix.app.data.local.RecommendationSignalStore
                        .getInstance(getApplication())
                        .recordWatchedArtist(profile.username, watched = !isCurrentlyWatching)
                    loadProfileInternal()
                }
            } catch (e: Exception) {
                _userProfile.value = profile
                _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
            } finally {
                _isTogglingWatch.value = false
            }
        }
    }

    /**
     * 画廊/Scraps 加载：非强制（首次进入）时缓存优先——命中即零流量出列表；
     * force（下拉刷新/分区切换/NSFW 翻转）走网络并整页回写缓存。
     */
    fun loadGallery(force: Boolean = false) {
        if (!force && _currentTab.value == TAB_GALLERY && _submissions.value.isNotEmpty()) {
            configureCurrentGalleryContext()
            return
        }
        _currentTab.value = TAB_GALLERY
        currentPage = 1
        contentMore = true
        if (force || _submissions.value.isEmpty()) {
            _errorMessage.value = null
            _isLoading.value = true
        }
        viewModelScope.launch {
            val nsfw = currentNsfw()
            val scraps = _gallerySection.value == GALLERY_SECTION_SCRAPS
            val ctxKey = GalleryPaginationController.userGalleryContextKey(username, scraps, null, nsfw)
            galleryPager.configureContext(
                contextKey = ctxKey,
                mode = GalleryPaginationMode.PAGE_NUMBERED
            ) { page, _ ->
                if (scraps) repository.getUserScrapsWithPagination(username, page)
                else repository.getUserGalleryWithPagination(username, page)
            }
            if (!force) {
                val cacheKey = ListCacheStore.userGallery(username, scraps)
                val snapshot = listCache.loadSnapshot(cacheKey, nsfw)
                if (snapshot != null) {
                    galleryPager.seedFromCacheStore(ctxKey, snapshot)
                    _isLoading.value = false
                    return@launch
                }
            } else {
                galleryPager.invalidateCurrentContext()
            }
            galleryPager.loadPage(1, forceNetwork = true)
        }
    }

    /** 切换画廊 tab 的分区（主画廊/Scraps）：退出文件夹浏览、回到画廊 tab 并按新分区重载列表。 */
    fun selectGallerySection(section: Int) {
        if (_gallerySection.value == section && _activeFolder.value == null &&
            _currentTab.value == TAB_GALLERY
        ) return
        galleryPager.cancelPreload()
        _gallerySection.value = section
        _activeFolder.value = null
        _submissions.value = emptyList()
        _scrollResetEpoch.update { it + 1 }
        loadGallery(force = true)
    }

    /** 收藏加载（游标分页）：缓存优先语义同 [loadGallery]。 */
    fun loadFavorites(force: Boolean = false) {
        if (!force && _currentTab.value == TAB_FAVORITES && _submissions.value.isNotEmpty()) {
            configureCurrentGalleryContext()
            return
        }
        _currentTab.value = TAB_FAVORITES
        currentPage = 1
        contentMore = true
        if (force || _submissions.value.isEmpty()) {
            _errorMessage.value = null
            _isLoading.value = true
        }
        viewModelScope.launch {
            val nsfw = currentNsfw()
            val ctxKey = GalleryPaginationController.userFavoritesContextKey(username, nsfw)
            galleryPager.configureContext(
                contextKey = ctxKey,
                mode = GalleryPaginationMode.CURSOR
            ) { page, cursorUrl ->
                repository.getUserFavoritesWithPagination(username, page, cursorUrl)
            }
            if (!force) {
                val cacheKey = ListCacheStore.userFavorites(username)
                val snapshot = listCache.loadSnapshot(cacheKey, nsfw)
                if (snapshot != null) {
                    galleryPager.seedFromCacheStore(ctxKey, snapshot)
                    _isLoading.value = false
                    return@launch
                }
            } else {
                galleryPager.invalidateCurrentContext()
            }
            galleryPager.loadPage(1, forceNetwork = true)
        }
    }

    fun loadWatching(force: Boolean = false) {
        galleryPager.cancelPreload()
        if (!force && _currentTab.value == TAB_WATCHING && _watchingList.value.isNotEmpty()) return
        _currentTab.value = TAB_WATCHING
        watchingPage = 1
        watchingMore = true
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val (users, hasNext) = repository.getWatchlistBy(username, watchingPage)
                _watchingList.value = users
                watchingMore = hasNext
                _watchingHasMore.value = hasNext
                if (users.isEmpty()) _errorMessage.value = getApplication<Application>().getString(R.string.empty_watching)
            } catch (e: Exception) {
                _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
            }
            _isLoading.value = false
        }
    }

    fun loadWatchers(force: Boolean = false) {
        galleryPager.cancelPreload()
        if (!force && _currentTab.value == TAB_WATCHERS && _watchersList.value.isNotEmpty()) return
        _currentTab.value = TAB_WATCHERS
        watchersPage = 1
        watchersMore = true
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val (users, hasNext) = repository.getWatchlistTo(username, watchersPage)
                _watchersList.value = users
                watchersMore = hasNext
                _watchersHasMore.value = hasNext
                if (users.isEmpty()) _errorMessage.value = getApplication<Application>().getString(R.string.empty_watchers)
            } catch (e: Exception) {
                _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
            }
            _isLoading.value = false
        }
    }

    fun loadJournals(force: Boolean = false) {
        galleryPager.cancelPreload()
        if (!force && _currentTab.value == TAB_JOURNALS && _journals.value.isNotEmpty()) return
        _currentTab.value = TAB_JOURNALS
        journalsPage = 1
        journalsMore = true
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val result = repository.getUserJournals(username, journalsPage)
                _journals.value = result
                if (result.isEmpty()) _errorMessage.value = getApplication<Application>().getString(R.string.empty_journals)
            } catch (e: Exception) {
                _errorMessage.value = getApplication<Application>().getString(R.string.error_generic, e.message ?: "")
            }
            _isLoading.value = false
        }
    }

    fun openFolder(folder: GalleryFolder) {
        galleryPager.cancelPreload()
        _activeFolder.value = folder
        _submissions.value = emptyList()
        _scrollResetEpoch.update { it + 1 }
        // 文件夹只挂主画廊：从 Scraps 分区点文件夹时切回主画廊（FA 行为一致）
        _gallerySection.value = GALLERY_SECTION_MAIN
        _currentTab.value = TAB_GALLERY
        folderPage = 1
        folderMore = true
        loadFolderContent()
    }

    fun closeFolder() {
        galleryPager.cancelPreload()
        _activeFolder.value = null
        _submissions.value = emptyList()
        _scrollResetEpoch.update { it + 1 }
        loadGallery(force = true)
    }

    private fun loadFolderContent() {
        val folder = _activeFolder.value ?: return
        _errorMessage.value = null
        _isLoading.value = true
        viewModelScope.launch {
            val nsfw = currentNsfw()
            val ctxKey = GalleryPaginationController.userGalleryContextKey(username, false, folder.id, nsfw)
            galleryPager.configureContext(
                contextKey = ctxKey,
                mode = GalleryPaginationMode.PAGE_NUMBERED
            ) { page, _ ->
                repository.getUserGalleryFolderWithPagination(username, folder, page)
            }
            galleryPager.invalidateCurrentContext()
            galleryPager.loadPage(1, forceNetwork = true)
        }
    }

    private fun configureCurrentGalleryContext() {
        viewModelScope.launch {
            val nsfw = currentNsfw()
            if (_currentTab.value == TAB_FAVORITES) {
                val ctxKey = GalleryPaginationController.userFavoritesContextKey(username, nsfw)
                galleryPager.configureContext(ctxKey, GalleryPaginationMode.CURSOR) { page, cursor ->
                    repository.getUserFavoritesWithPagination(username, page, cursor)
                }
            } else if (_currentTab.value == TAB_GALLERY) {
                val folder = _activeFolder.value
                val scraps = _gallerySection.value == GALLERY_SECTION_SCRAPS
                val ctxKey = GalleryPaginationController.userGalleryContextKey(username, scraps, folder?.id, nsfw)
                galleryPager.configureContext(ctxKey, GalleryPaginationMode.PAGE_NUMBERED) { page, _ ->
                    when {
                        folder != null -> repository.getUserGalleryFolderWithPagination(username, folder, page)
                        scraps -> repository.getUserScrapsWithPagination(username, page)
                        else -> repository.getUserGalleryWithPagination(username, page)
                    }
                }
            }
        }
    }

    fun loadMore() {
        when (_currentTab.value) {
            TAB_GALLERY, TAB_FAVORITES -> {
                galleryPager.nextPage()
                return
            }
        }
        if (_isLoadingMore.value) return
        viewModelScope.launch {
            _isLoadingMore.value = true
            try {
                when (_currentTab.value) {
                    TAB_WATCHING -> {
                        if (!watchingMore) { _isLoadingMore.value = false; return@launch }
                        watchingPage++
                        val (more, hasNext) = repository.getWatchlistBy(username, watchingPage)
                        watchingMore = hasNext
                        _watchingHasMore.value = hasNext
                        if (more.isNotEmpty()) {
                            _watchingList.value = (_watchingList.value + more)
                                .distinctBy { it.username.lowercase() }
                        } else watchingPage--
                    }
                    TAB_WATCHERS -> {
                        if (!watchersMore) { _isLoadingMore.value = false; return@launch }
                        watchersPage++
                        val (more, hasNext) = repository.getWatchlistTo(username, watchersPage)
                        watchersMore = hasNext
                        _watchersHasMore.value = hasNext
                        if (more.isNotEmpty()) {
                            _watchersList.value = (_watchersList.value + more)
                                .distinctBy { it.username.lowercase() }
                        } else watchersPage--
                    }
                    TAB_JOURNALS -> {
                        if (!journalsMore) { _isLoadingMore.value = false; return@launch }
                        journalsPage++
                        val more = repository.getUserJournals(username, journalsPage)
                        val uniqueMore = more.filter { newJournal -> _journals.value.none { it.id == newJournal.id } }
                        journalsMore = uniqueMore.isNotEmpty()
                        if (uniqueMore.isEmpty()) journalsPage--
                        else _journals.value = _journals.value + uniqueMore
                    }
                }
            } catch (e: Exception) {
                when (_currentTab.value) {
                    TAB_WATCHING -> watchingPage--
                    TAB_WATCHERS -> watchersPage--
                    TAB_JOURNALS -> journalsPage--
                }
            }
            _isLoadingMore.value = false
        }
    }

    /**
     * 下拉刷新：清分页缓存后重载当前 tab 与个人资料。
     * force 绕过"已有数据即 return"守卫；列表先清空让刷新态可见。
     */
    fun refresh() {
        _scrollResetEpoch.update { it + 1 }
        val folder = _activeFolder.value
        viewModelScope.launch {
            repository.clearUserPagination(username)
            loadProfileInternal()
        }
        if (folder != null) {
            _submissions.value = emptyList()
            folderPage = 1
            folderMore = true
            loadFolderContent()
            return
        }
        when (_currentTab.value) {
            TAB_GALLERY -> { _submissions.value = emptyList(); loadGallery(force = true) }
            TAB_FAVORITES -> {
                favoritesSearchEngine.invalidate()
                _submissions.value = emptyList()
                loadFavorites(force = true)
                val activeFilter = _favoritesFilter.value
                if (activeFilter.query.isNotBlank() || activeFilter.type != SubmissionTypeGroup.ALL) {
                    updateFavoritesFilter(activeFilter, immediate = true)
                }
            }
            TAB_WATCHING -> { _watchingList.value = emptyList(); loadWatching(force = true) }
            TAB_WATCHERS -> { _watchersList.value = emptyList(); loadWatchers(force = true) }
            TAB_JOURNALS -> { _journals.value = emptyList(); loadJournals(force = true) }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    class Factory(
        private val application: Application,
        private val username: String,
        private val initialTab: Int = UserViewModel.TAB_GALLERY,
        private val autoLoadInitial: Boolean = true
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return UserViewModel(application, username, initialTab, autoLoadInitial) as T
        }
    }
}
