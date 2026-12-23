package com.furflix.app.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import com.furflix.app.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import com.furflix.app.data.selection.SelectionStore
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.ui.components.AutoAppendNextPageEffect
import com.furflix.app.ui.components.CustomTabRow
import com.furflix.app.ui.components.EmptyState
import com.furflix.app.ui.components.ErrorState
import com.furflix.app.ui.components.GalleryPageDivider
import com.furflix.app.ui.components.GalleryPageFooter
import com.furflix.app.ui.components.LiveScrollSourceEffect
import com.furflix.app.ui.components.LoadingMoreFooter
import com.furflix.app.ui.components.PawPullRefreshBox
import com.furflix.app.ui.components.SubmissionCard
import com.furflix.app.ui.components.SubmissionFilterBar
import com.furflix.app.ui.components.SubmissionFilterState
import com.furflix.app.ui.components.TwitterSubmissionCard
import com.furflix.app.ui.components.VisiblePageTrackerEffect
import com.furflix.app.ui.components.applySubmissionFilter
import com.furflix.app.ui.components.galleryGridCells
import com.furflix.app.ui.components.masonryGridCells
import com.furflix.app.ui.components.UserNoteDialog
import com.furflix.app.ui.components.WatchlistGridItem
import com.furflix.app.ui.components.WatchlistItem
import com.furflix.app.ui.components.GalleryScrollMemory
import com.furflix.app.ui.components.LocalEstimatedCardWidthPx
import com.furflix.app.ui.components.ViewportStatsWarmEffect
import com.furflix.app.ui.components.buildTimelineNodes
import com.furflix.app.ui.components.lazyGridHandle
import com.furflix.app.ui.components.lazyListHandle
import com.furflix.app.ui.components.lazyStaggeredHandle
import com.furflix.app.ui.components.rememberEstimatedCardWidthPx
import com.furflix.app.ui.components.rememberThumbnailWarmingSpec
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidFrostedSurface
import com.furflix.app.ui.theme.*
import com.furflix.app.data.local.UserBannerStore
import com.furflix.app.data.model.GalleryFeedEntry
import com.furflix.app.data.model.GalleryLayoutIndexMap
import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.GalleryStyleTarget
import com.furflix.app.data.model.GalleryViewMode
import com.furflix.app.data.model.WatchlistSortLogic
import com.furflix.app.data.model.WatchlistSortMode
import com.furflix.app.data.model.WatchlistUser
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.viewmodel.WatchlistViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "我的"页多选 source：与首页 browse/latest/search 及 user_/tag_ 前缀同级隔离 */
private const val SELECTION_SOURCE_FAVORITES = "profile_fav"
private const val SELECTION_SOURCE_HISTORY = "profile_hist"

@Composable
fun ProfileScreen(
    viewMode: GalleryViewMode,
    columnsPref: Int = 2,
    showTitles: Boolean = true,
    cardStats: Map<String, com.furflix.app.data.model.CardStats> = emptyMap(),
    onClearHistory: () -> Unit = {},
    onWarmStats: (List<String>) -> Unit = {},
    onWarmVisibleStats: suspend (List<String>) -> Unit = {},
    onBatchUnfavorite: (List<String>) -> Unit = {},
    onRemoveHistory: (List<String>) -> Unit = {},
    onNavigateToUser: (String) -> Unit,
    onNavigateToPost: (String) -> Unit,
    onNavigateToFavoritesPost: (String) -> Unit = onNavigateToPost,
    onOpenCollectedFavorites: (String) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    /** 顶底栏是否可见（由外层随滚动显隐状态驱动）；本页自有的页签行跟随它一起收起 */
    barsVisible: Boolean = true,
    topClearance: Dp = 0.dp,
    onMyFavoritesActiveChanged: (Boolean) -> Unit = {},
    viewModel: WatchlistViewModel = viewModel()
) {
    val followingList by viewModel.followingList.collectAsState()
    val followersList by viewModel.followersList.collectAsState()
    val favoritesList by viewModel.favoritesList.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val currentTab by viewModel.currentTab.collectAsState()
    val followingHasMore by viewModel.followingHasMore.collectAsState()
    val followersHasMore by viewModel.followersHasMore.collectAsState()
    val watchingTotalCount by viewModel.watchingTotalCount.collectAsState()
    val watchersTotalCount by viewModel.watchersTotalCount.collectAsState()
    val watchlistSortMode by viewModel.sortMode.collectAsState()
    val favoritesPagination by viewModel.favoritesPagination.collectAsState()
    val favoritesFilter by viewModel.favoritesFilter.collectAsState()
    val favoritesSearchState by viewModel.favoritesSearchState.collectAsState()

    // 关注卡片的横幅走共享仓库：“我的-关注列表”与用户页关注/粉丝 tab 同源同缓存
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val galleryStyleConfig by repository.galleryStyleConfigState.collectAsState()
    val preloadPageCount by repository.preloadPageCountFlow.collectAsState(
        initial = GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES
    )
    val pagerCollapsed by repository.galleryPagerCollapsedFlow.collectAsState(initial = false)
    val autoAppendNextPage by repository.autoAppendNextPageState.collectAsState()
    val warmingSpec = rememberThumbnailWarmingSpec(
        columnsPref = columnsPref,
        compact = viewMode != GalleryViewMode.LIST,
        useAspectRatio = viewMode == GalleryViewMode.MASONRY,
        isList = viewMode == GalleryViewMode.LIST
    )
    LaunchedEffect(warmingSpec) {
        viewModel.updateWarmingSpec(warmingSpec)
    }
    val bannerStore = remember { UserBannerStore.getInstance(repository) }
    DisposableEffect(bannerStore) {
        onDispose {
            viewModel.cancelFavoritesPreload()
            bannerStore.cancelPending()
        }
    }
    val userBanners by bannerStore.banners.collectAsState()
    val watchlistBlur by repository.watchlistBannerBlurFlow.collectAsState(initial = 0f)
    val bannerSource by repository.watchlistBannerSourceFlow.collectAsState(
        initial = FurRepository.WATCHLIST_BANNER_SOURCE_BANNER
    )
    val userNotes by repository.userNotesFlow.collectAsState(initial = emptyMap())
    // 浏览历史“用户”栏：真实到访的用户页记录（数据层与帖子历史分开，长按可删单条）
    val userVisitCache = remember { com.furflix.app.data.local.UserVisitCache.getInstance(context) }
    val userVisits by userVisitCache.flow.collectAsState(initial = emptyList())
    // “别人的收藏夹”：收藏过的其他用户收藏夹入口（本地存储；长按移除）
    val collectedFavStore = remember { com.furflix.app.data.local.CollectedFavoritesStore.getInstance(context) }
    val collectedFavorites by collectedFavStore.flow.collectAsState(initial = emptyList())
    var noteEditingUser by remember { mutableStateOf<WatchlistUser?>(null) }

    // 多选批量（"我的"页）：收藏栏批量取消收藏，历史栏批量删除历史；
    // source 独立成键，与首页 browse/latest/search 互不串扰
    val selection by SelectionStore.state.collectAsState()
    val favSelectionActive = selection.active && selection.source == SELECTION_SOURCE_FAVORITES
    val histSelectionActive = selection.active && selection.source == SELECTION_SOURCE_HISTORY
    androidx.activity.compose.BackHandler(enabled = favSelectionActive || histSelectionActive) {
        SelectionStore.exit()
    }
    DisposableEffect(Unit) {
        onDispose {
            val current = SelectionStore.state.value
            if (current.source == SELECTION_SOURCE_FAVORITES || current.source == SELECTION_SOURCE_HISTORY) {
                SelectionStore.exit()
            }
        }
    }

    // 浏览历史（作品栏）= 统计缓存中“真实到访”的条目；缓存按最旧在前排序，倒序即最新在前。
    // ratio 必须带回：丢了它瀑布流每块都按 1:1 预设，视觉上退化成等高网格。
    // visited 由详情页真实加载写入；统计预热条目不算历史
    val historyEntries = remember(cardStats) {
        cardStats.mapNotNull { (id, stats) ->
            if (!stats.visited || stats.title.isEmpty()) return@mapNotNull null
            com.furflix.app.data.model.Submission(
                id = id,
                title = stats.title,
                author = stats.author,
                authorUsername = stats.authorUsername,
                thumbnailUrl = stats.thumbnailUrl,
                thumbnailWidthOnHeightRatio = stats.ratio,
                rating = stats.rating,
                views = stats.views,
                favorites = stats.favorites,
                comments = stats.comments,
                isFavorited = stats.favorited,
                // 类型筛选要用：历史条目同样只能靠统计快照里的类型/扩展名判断
                fileType = stats.fileType,
                fileExt = stats.fileExt
            )
        }.asReversed()
    }

    // 收藏栏统计预热已收敛为 MyFavoritesContent 内的 ViewportStatsWarmEffect（仅视口可见+停滚稳态才抓取）


    val topTabs = listOf(
        stringResource(R.string.profile_favorites),
        stringResource(R.string.profile_watchlist),
        stringResource(R.string.profile_view_history)
    )
    val savedTopTab by viewModel.profileTopTab.collectAsState()
    val pagerState = rememberPagerState(initialPage = savedTopTab, pageCount = { topTabs.size })
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        viewModel.setProfileTopTab(pagerState.currentPage)
        if (pagerState.currentPage != 0) {
            onMyFavoritesActiveChanged(false)
        }
        when (pagerState.currentPage) {
            0 -> viewModel.setTab(WatchlistViewModel.TAB_FAVORITES)
            1 -> {
                viewModel.cancelFavoritesPreload()
                viewModel.setTab(WatchlistViewModel.TAB_FOLLOWING)
            }
            else -> viewModel.cancelFavoritesPreload()
        }
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val animatedTopClearance by animateDpAsState(
        targetValue = if (topClearance <= 0.dp) {
            0.dp
        } else if (barsVisible || favSelectionActive || histSelectionActive) {
            topClearance
        } else {
            statusBarTop
        },
        animationSpec = tween(200),
        label = "profileTopClearance"
    )

    val hasCustomBackdrop = glassEnabled || com.furflix.app.ui.theme.LocalThemeWallpaperState.current.hasActiveWallpaper
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (hasCustomBackdrop) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
    ) {
        if (animatedTopClearance > 0.dp) {
            Spacer(modifier = Modifier.height(animatedTopClearance))
        }
        // 多选操作条：收藏栏=批量取消收藏，历史栏=批量删除历史（与首页多选同一套交互）
        if (favSelectionActive || histSelectionActive) {
            val selectAllSource = if (favSelectionActive) SELECTION_SOURCE_FAVORITES else SELECTION_SOURCE_HISTORY
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidFrostedSurface(
                                shape = RoundedCornerShape(glassStyle.scaledCorner(16.dp)),
                                accentTint = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                        }
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.selection_mode_n, selection.ids.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        val ids = if (favSelectionActive) {
                            val activeFavs = if (favoritesSearchState.active) {
                                favoritesSearchState.matches
                            } else {
                                applySubmissionFilter(favoritesList, favoritesFilter)
                            }
                            activeFavs.map { it.id }
                        } else {
                            historyEntries.map { it.id }
                        }
                        SelectionStore.selectAll(selectAllSource, ids)
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.DoneAll, contentDescription = stringResource(R.string.action_select_all), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        val ids = selection.ids.toList()
                        if (favSelectionActive) onBatchUnfavorite(ids) else onRemoveHistory(ids)
                        SelectionStore.exit()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (favSelectionActive) Icons.Default.HeartBroken else Icons.Default.Delete,
                            contentDescription = if (favSelectionActive) {
                                stringResource(R.string.action_batch_unfavorite)
                            } else {
                                stringResource(R.string.action_batch_delete_history)
                            },
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = { SelectionStore.exit() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // 「我的」页的页签行是页面自有的头部（不是共享 HazeTopAppBar），必须自己跟随
        // 滚动显隐，否则共享顶栏收起了、这行还杵在那儿，看起来就是"顶栏没隐藏"。
        AnimatedVisibility(
            visible = barsVisible,
            enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { -it },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it }
        ) {
            CustomTabRow(
                tabs = topTabs,
                selectedTab = pagerState.currentPage,
                onTabSelected = { index ->
                    coroutineScope.launch { pagerState.animateScrollToPage(index) }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        val parentTranslationActive = com.furflix.app.translate.ui.LocalTranslationActive.current
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier.weight(1f)
        ) { page ->
            val subTabActive = parentTranslationActive && pagerState.currentPage == page
            CompositionLocalProvider(
                com.furflix.app.translate.ui.LocalTranslationActive provides subTabActive
            ) {
            when (page) {
                0 -> FavoritesContent(
                    submissions = favoritesList,
                    favFilter = favoritesFilter,
                    favSearchState = favoritesSearchState,
                    onFavFilterChange = { viewModel.updateFavoritesFilter(it) },
                    onFavSearchSubmit = { viewModel.submitFavoritesSearch() },
                    onStopFavSearch = { viewModel.stopFavoritesSearch() },
                    onContinueFavSearch = { viewModel.continueFavoritesSearch() },
                    onRetryFavSearch = { viewModel.retryFavoritesSearch() },
                    isLoading = isLoading,
                    isLoadingMore = isLoadingMore,
                    errorMessage = errorMessage,
                    viewMode = viewMode,
                    columnsPref = columnsPref,
                    showTitles = showTitles,
                    cardStats = cardStats,
                    selectionActive = favSelectionActive,
                    selectedIds = selection.ids,
                    collectedFavorites = collectedFavorites,
                    paginationState = favoritesPagination,
                    barsVisible = barsVisible,
                    preloadCount = preloadPageCount,
                    pagerCollapsed = pagerCollapsed,
                    onTogglePagerCollapse = {
                        coroutineScope.launch { repository.saveGalleryPagerCollapsed(!pagerCollapsed) }
                    },
                    onPrevPage = { viewModel.prevFavoritesPage() },
                    onNextPage = { viewModel.nextFavoritesPage() },
                    autoAppendEnabled = autoAppendNextPage && pagerState.currentPage == 0,
                    onAppendNextPage = { viewModel.appendNextFavoritesPage() },
                    onPrependPrevPage = { viewModel.prependPrevFavoritesPage() },
                    onVisiblePageChanged = { viewModel.reportVisibleFavoritesPage(it) },
                    useTwitterStyle = galleryStyleConfig.isTwitterFor(GalleryStyleTarget.FAVORITES),
                    onJumpToPage = { targetPage -> viewModel.jumpToFavoritesPage(targetPage) },
                    onPreloadCountChange = { count ->
                        coroutineScope.launch { repository.savePreloadPageCount(count) }
                    },
                    onPreloadClick = {
                        if (favoritesPagination.isPreloading) {
                            viewModel.cancelFavoritesPreload()
                        } else {
                            viewModel.preloadNextFavoritesPages(preloadPageCount)
                        }
                    },
                    onCancelPreload = { viewModel.cancelFavoritesPreload() },
                    onMyFavoritesSubTabChanged = { active ->
                        onMyFavoritesActiveChanged(pagerState.currentPage == 0 && active)
                    },
                    onOpenCollectedFavorites = onOpenCollectedFavorites,
                    onRemoveCollectedFavorites = { username ->
                        coroutineScope.launch { collectedFavStore.remove(username) }
                    },
                    onNavigateToPost = onNavigateToFavoritesPost,
                    onNavigateToUser = onNavigateToUser,
                    onRefresh = { viewModel.refresh() },
                    onRegisterScrollSource = onRegisterScrollSource,
                    scrollToTopTrigger = scrollToTopTrigger,
                    onWarmVisibleStats = onWarmVisibleStats
                )
                1 -> {
                    val lastViewedUsersMap by userVisitCache.lastViewedMapFlow.collectAsState()
                    WatchlistContent(
                        followingList = followingList,
                        followersList = followersList,
                        followingHasMore = followingHasMore,
                        followersHasMore = followersHasMore,
                        watchingTotalCount = watchingTotalCount,
                        watchersTotalCount = watchersTotalCount,
                        sortMode = watchlistSortMode,
                        lastViewedMap = lastViewedUsersMap,
                        onSetSortMode = { viewModel.setSortMode(it) },
                        barsVisible = barsVisible,
                        isLoading = isLoading,
                        isLoadingMore = isLoadingMore,
                        errorMessage = errorMessage,
                        currentTab = currentTab,
                        isGrid = viewMode != GalleryViewMode.LIST,
                        banners = userBanners,
                        bannerSource = bannerSource,
                        blurDp = watchlistBlur,
                        notes = userNotes,
                        onRefresh = { viewModel.refresh() },
                        onWarmBanners = { bannerStore.prefetch(it) },
                        onSetTab = { viewModel.setTab(it) },
                        onLoadMore = { viewModel.loadMore() },
                        onNavigateToUser = onNavigateToUser,
                        onEditNote = { noteEditingUser = it },
                        onRegisterScrollSource = onRegisterScrollSource,
                        scrollToTopTrigger = scrollToTopTrigger
                    )
                }
                2 -> HistoryContent(
                    entries = historyEntries,
                    userVisits = userVisits,
                    userNotes = userNotes,
                    viewMode = viewMode,
                    useTwitterStyle = galleryStyleConfig.isTwitterFor(GalleryStyleTarget.HISTORY),
                    barsVisible = barsVisible,
                    columnsPref = columnsPref,
                    showTitles = showTitles,
                    cardStats = cardStats,
                    selectionActive = histSelectionActive,
                    selectedIds = selection.ids,
                    onWarmStats = onWarmStats,
                    onNavigateToPost = onNavigateToPost,
                    onNavigateToUser = onNavigateToUser,
                    onClear = onClearHistory,
                    onClearUsers = { coroutineScope.launch { userVisitCache.clear() } },
                    onRemoveVisit = { coroutineScope.launch { userVisitCache.remove(it) } },
                    onRegisterScrollSource = onRegisterScrollSource,
                    scrollToTopTrigger = scrollToTopTrigger,
                    onWarmVisibleStats = onWarmVisibleStats
                )
            }
            }
        }
    }

    noteEditingUser?.let { noteUser ->
        UserNoteDialog(
            user = noteUser,
            currentNote = userNotes[noteUser.username.lowercase()] ?: "",
            onSave = { note ->
                noteEditingUser = null
                coroutineScope.launch { repository.saveUserNote(noteUser.username, note) }
            },
            onDismiss = { noteEditingUser = null }
        )
    }
}

/** 收藏夹顶层：小栏目 0 = 我的收藏(站点收藏流)，1 = 别人的收藏夹(本地收藏的用户收藏夹入口)；与浏览历史的 作品/用户 子栏同款交互。 */
@Composable
private fun FavoritesContent(
    submissions: List<com.furflix.app.data.model.Submission>,
    favFilter: SubmissionFilterState,
    favSearchState: com.furflix.app.data.remote.FavoritesSearchState,
    onFavFilterChange: (SubmissionFilterState) -> Unit,
    onFavSearchSubmit: () -> Unit,
    onStopFavSearch: () -> Unit,
    onContinueFavSearch: () -> Unit,
    onRetryFavSearch: () -> Unit,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    errorMessage: String?,
    viewMode: GalleryViewMode,
    columnsPref: Int,
    showTitles: Boolean,
    cardStats: Map<String, com.furflix.app.data.model.CardStats>,
    selectionActive: Boolean,
    selectedIds: Set<String>,
    collectedFavorites: List<com.furflix.app.data.local.CollectedFavoritesRecord>,
    paginationState: GalleryPaginationState,
    /** 顶底栏是否可见（外层随滚动显隐状态）：子栏目行与筛选栏跟随一起收起 */
    barsVisible: Boolean = true,
    preloadCount: Int,
    pagerCollapsed: Boolean,
    onTogglePagerCollapse: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    autoAppendEnabled: Boolean = false,
    onAppendNextPage: () -> Unit = onNextPage,
    onPrependPrevPage: () -> Unit = {},
    onVisiblePageChanged: (Int) -> Unit = {},
    useTwitterStyle: Boolean = false,
    onJumpToPage: (Int) -> Unit,
    onPreloadCountChange: (Int) -> Unit,
    onPreloadClick: () -> Unit,
    onCancelPreload: () -> Unit,
    onMyFavoritesSubTabChanged: (Boolean) -> Unit = {},
    onOpenCollectedFavorites: (String) -> Unit,
    onRemoveCollectedFavorites: (String) -> Unit,
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onRefresh: () -> Unit = {},
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onWarmVisibleStats: suspend (List<String>) -> Unit = {}
) {
    var favSubTab by remember { mutableIntStateOf(0) }
    LaunchedEffect(favSubTab, favSearchState.active) {
        onMyFavoritesSubTabChanged(favSubTab == 0 && !favSearchState.active)
        if (favSubTab != 0) onCancelPreload()
    }
    // 全页遍历搜索激活时直接展示跨页命中列表；未激活时仅对本页做排序/展示
    val favVisible = remember(submissions, favFilter, favSearchState) {
        if (favSearchState.active) {
            favSearchState.matches
        } else {
            applySubmissionFilter(submissions, favFilter)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        // 子栏目行 + 筛选栏属于"收藏页顶栏"：与共享顶栏/底栏同一套滚动显隐，
        // 下滑沉浸浏览时一起收起（切换冷却锁见 BarsVisibility）。
        AnimatedVisibility(
            visible = barsVisible || favSearchState.active,
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it }
        ) {
            Column {
                CustomTabRow(
                    tabs = listOf(
                        stringResource(R.string.profile_my_favorites),
                        stringResource(R.string.profile_others_favorites)
                    ),
                    selectedTab = favSubTab,
                    onTabSelected = { favSubTab = it },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                if (favSubTab == 0 && (submissions.isNotEmpty() || favSearchState.active)) {
                    SubmissionFilterBar(
                        state = favFilter,
                        onStateChange = onFavFilterChange,
                        resultCount = favVisible.size,
                        placeholderText = stringResource(R.string.fav_search_hint),
                        traversalState = favSearchState,
                        onSearchSubmit = onFavSearchSubmit,
                        onStopScan = onStopFavSearch,
                        onContinueScan = onContinueFavSearch,
                        onRetryScan = onRetryFavSearch
                    )
                }
            }
        }
        Crossfade(targetState = favSubTab, animationSpec = tween(300), label = "favSubTab") { subTab ->
            when (subTab) {
                1 -> OthersFavoritesContent(
                    records = collectedFavorites,
                    onOpen = onOpenCollectedFavorites,
                    onRemove = onRemoveCollectedFavorites,
                    onRegisterScrollSource = onRegisterScrollSource,
                    scrollToTopTrigger = scrollToTopTrigger
                )
                else -> if ((submissions.isNotEmpty() || favSearchState.active) &&
                    favVisible.isEmpty() && !isLoadingMore && !favSearchState.isScanning
                ) {
                    EmptyState(
                        message = stringResource(R.string.list_filter_empty),
                        icon = Icons.Default.Search
                    )
                } else MyFavoritesContent(
                    submissions = if (favSearchState.active) favVisible else submissions,
                    displaySubmissions = favVisible,
                    showPageFooter = !favSearchState.active,
                    isLoading = isLoading || (favSearchState.isScanning && favVisible.isEmpty()),
                    isLoadingMore = isLoadingMore,
                    errorMessage = errorMessage,
                    viewMode = viewMode,
                    columnsPref = columnsPref,
                    showTitles = showTitles,
                    cardStats = cardStats,
                    selectionActive = selectionActive,
                    selectedIds = selectedIds,
                    paginationState = paginationState,
                    onPrevPage = onPrevPage,
                    onNextPage = onNextPage,
                    autoAppendEnabled = autoAppendEnabled,
                    onAppendNextPage = onAppendNextPage,
                    onPrependPrevPage = onPrependPrevPage,
                    onVisiblePageChanged = onVisiblePageChanged,
                    useTwitterStyle = useTwitterStyle,
                    onNavigateToPost = onNavigateToPost,
                    onNavigateToUser = onNavigateToUser,
                    onRefresh = onRefresh,
                    onRegisterScrollSource = onRegisterScrollSource,
                    scrollToTopTrigger = scrollToTopTrigger,
                    onWarmVisibleStats = onWarmVisibleStats
                )
            }
        }
    }
}

/** 我的收藏：站点收藏流，沿用全局网格/瀑布流/列表三视图。 */
@Composable
private fun MyFavoritesContent(
    submissions: List<com.furflix.app.data.model.Submission>,
    displaySubmissions: List<com.furflix.app.data.model.Submission> = submissions,
    showPageFooter: Boolean = true,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    errorMessage: String?,
    viewMode: GalleryViewMode,
    columnsPref: Int,
    showTitles: Boolean,
    cardStats: Map<String, com.furflix.app.data.model.CardStats>,
    selectionActive: Boolean,
    selectedIds: Set<String>,
    paginationState: GalleryPaginationState,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    autoAppendEnabled: Boolean = false,
    onAppendNextPage: () -> Unit = onNextPage,
    onPrependPrevPage: () -> Unit = {},
    onVisiblePageChanged: (Int) -> Unit = {},
    useTwitterStyle: Boolean = false,
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onRefresh: () -> Unit = {},
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onWarmVisibleStats: suspend (List<String>) -> Unit = {}
) {
    PawPullRefreshBox(
        isRefreshing = isLoading,
        enabled = !(autoAppendEnabled && paginationState.loadedStartPage > 1),
        onRefresh = onRefresh
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
    when {
        isLoading && submissions.isEmpty() -> {
            // 首屏骨架：与目标视图同构占位
            com.furflix.app.ui.components.GallerySkeletonPlaceholder(
                viewMode = viewMode,
                gridColumnsPref = columnsPref,
                modifier = Modifier.fillMaxSize()
            )
        }
        errorMessage != null && submissions.isEmpty() -> {
            ErrorState(
                message = errorMessage,
                retryLabel = stringResource(R.string.action_retry),
                onRetry = onRefresh,
                modifier = Modifier.fillMaxSize()
            )
        }
        submissions.isEmpty() && !isLoadingMore -> {
            EmptyState(message = stringResource(R.string.profile_no_favorites), icon = Icons.Default.FavoriteBorder)
        }
        else -> {
            val favCardWidthPx = rememberEstimatedCardWidthPx(
                columnsPref = columnsPref,
                isList = viewMode == GalleryViewMode.LIST
            )
            val favThumbCtx = remember(paginationState.contextKey, paginationState.currentPage) {
                paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                    com.furflix.app.ui.components.GalleryThumbContext(it, paginationState.currentPage)
                }
            }
            val favIndexMap = remember(
                displaySubmissions,
                paginationState.pageRanges,
                paginationState.currentPage,
                showPageFooter
            ) {
                GalleryLayoutIndexMap.build(
                    submissions = displaySubmissions,
                    pageRanges = if (showPageFooter) paginationState.pageRanges else emptyList(),
                    defaultPage = paginationState.currentPage,
                    headerOffset = 0
                )
            }
            CompositionLocalProvider(
                LocalEstimatedCardWidthPx provides favCardWidthPx,
                com.furflix.app.ui.components.LocalGalleryThumbContext provides favThumbCtx
            ) {
            if (useTwitterStyle) {
                val twitterState = rememberLazyListState()
                var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                LaunchedEffect(paginationState.replaceEpoch) {
                    if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                        lastReplaceEpochInBranch = paginationState.replaceEpoch
                        twitterState.scrollToItem(0)
                    }
                }
                LiveScrollSourceEffect(register = onRegisterScrollSource) {
                    twitterState.firstVisibleItemIndex to twitterState.firstVisibleItemScrollOffset
                }
                LaunchedEffect(scrollToTopTrigger) {
                    if (scrollToTopTrigger > 0) twitterState.animateScrollToItem(0)
                }
                val timelineHandle = remember(twitterState) { lazyListHandle(twitterState) }
                val timelineNodes = remember(displaySubmissions, favIndexMap) {
                    buildTimelineNodes(displaySubmissions, indexMap = favIndexMap)
                }
                ViewportStatsWarmEffect(
                    submissions = displaySubmissions,
                    handle = timelineHandle,
                    indexMap = favIndexMap,
                    active = true,
                    onWarmVisibleIds = onWarmVisibleStats
                )
                AutoAppendNextPageEffect(
                    enabled = autoAppendEnabled,
                    active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                    state = paginationState,
                    handle = timelineHandle,
                    itemCount = displaySubmissions.size,
                    indexMap = favIndexMap,
                    onAppendNextPage = onAppendNextPage,
                    onPrependPrevPage = onPrependPrevPage
                )
                VisiblePageTrackerEffect(
                    handle = timelineHandle,
                    indexMap = favIndexMap,
                    active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                    onVisiblePageChanged = onVisiblePageChanged
                )
                GalleryScrollMemory(
                    galleryKey = "profile_favorites",
                    handle = timelineHandle,
                    nodes = timelineNodes,
                    page = paginationState.loadedStartPage,
                    submissions = displaySubmissions,
                    indexMap = favIndexMap,
                    detailSourceKey = "favorites",
                    modifier = Modifier.fillMaxSize()
                ) {
                CompositionLocalProvider(
                    com.furflix.app.translate.ui.LocalTranslationScrolling provides twitterState.isScrollInProgress
                ) {
                LazyColumn(
                    state = twitterState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
                ) {
                    items(
                        items = favIndexMap.entries,
                        key = { it.key },
                        contentType = {
                            when (it) {
                                is GalleryFeedEntry.PageDivider -> "page_divider"
                                is GalleryFeedEntry.Work -> "twitter_submission"
                            }
                        }
                    ) { entry ->
                        when (entry) {
                            is GalleryFeedEntry.PageDivider -> GalleryPageDivider(nextPage = entry.toPage)
                            is GalleryFeedEntry.Work -> {
                                val submission = entry.submission
                                val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                    paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                    }
                                }
                                CompositionLocalProvider(
                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                ) {
                                    TwitterSubmissionCard(
                                        submission = submission,
                                        onClick = {
                                            if (selectionActive) {
                                                SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id)
                                            } else {
                                                onNavigateToPost(submission.id)
                                            }
                                        },
                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                        forceFavorited = true,
                                        selectionActive = selectionActive,
                                        isSelected = selectionActive && selectedIds.contains(submission.id),
                                        onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id) },
                                        onAuthorClick = { onNavigateToUser(it) }
                                    )
                                }
                            }
                        }
                    }
                    if (showPageFooter) {
                        item(key = "page_footer", contentType = "footer") {
                            GalleryPageFooter(
                                state = paginationState,
                                onPrevPage = onPrevPage,
                                onNextPage = onNextPage,
                                autoAppendEnabled = autoAppendEnabled,
                                onRetryAppend = onAppendNextPage
                            )
                        }
                    }
                }
                }
                }
            } else {
            Crossfade(targetState = viewMode, animationSpec = tween(300), label = "favViewMode") { mode ->
                when (mode) {
                    GalleryViewMode.MASONRY -> {
                        val staggeredState = rememberLazyStaggeredGridState()
                        var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                        LaunchedEffect(paginationState.replaceEpoch) {
                            if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                                lastReplaceEpochInBranch = paginationState.replaceEpoch
                                staggeredState.scrollToItem(0)
                            }
                        }
                        LiveScrollSourceEffect(register = onRegisterScrollSource) {
                            staggeredState.firstVisibleItemIndex to staggeredState.firstVisibleItemScrollOffset
                        }
                        LaunchedEffect(scrollToTopTrigger) {
                            if (scrollToTopTrigger > 0) staggeredState.animateScrollToItem(0)
                        }
                        val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                        val timelineNodes = remember(displaySubmissions, favIndexMap) {
                            buildTimelineNodes(displaySubmissions, indexMap = favIndexMap)
                        }
                        ViewportStatsWarmEffect(
                            submissions = displaySubmissions,
                            handle = timelineHandle,
                            indexMap = favIndexMap,
                            active = true,
                            onWarmVisibleIds = onWarmVisibleStats
                        )
                        AutoAppendNextPageEffect(
                            enabled = autoAppendEnabled,
                            active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                            state = paginationState,
                            handle = timelineHandle,
                            itemCount = displaySubmissions.size,
                            indexMap = favIndexMap,
                            onAppendNextPage = onAppendNextPage,
                            onPrependPrevPage = onPrependPrevPage
                        )
                        VisiblePageTrackerEffect(
                            handle = timelineHandle,
                            indexMap = favIndexMap,
                            active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                            onVisiblePageChanged = onVisiblePageChanged
                        )
                        GalleryScrollMemory(
                            galleryKey = "profile_favorites",
                            handle = timelineHandle,
                            nodes = timelineNodes,
                            page = paginationState.loadedStartPage,
                            submissions = displaySubmissions,
                            indexMap = favIndexMap,
                            detailSourceKey = "favorites",
                            modifier = Modifier.fillMaxSize()
                        ) {
                        CompositionLocalProvider(
                            com.furflix.app.translate.ui.LocalTranslationScrolling provides staggeredState.isScrollInProgress
                        ) {
                        LazyVerticalStaggeredGrid(
                            state = staggeredState,
                            modifier = Modifier.fillMaxSize(),
                            columns = masonryGridCells(columnsPref),
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalItemSpacing = 4.dp
                        ) {
                            staggeredItems(
                                items = favIndexMap.entries,
                                key = { it.key },
                                span = { entry ->
                                    when (entry) {
                                        is GalleryFeedEntry.PageDivider -> StaggeredGridItemSpan.FullLine
                                        is GalleryFeedEntry.Work -> StaggeredGridItemSpan.SingleLane
                                    }
                                },
                                contentType = { entry ->
                                    when (entry) {
                                        is GalleryFeedEntry.PageDivider -> "page_divider"
                                        is GalleryFeedEntry.Work -> "submission"
                                    }
                                }
                            ) { entry ->
                                when (entry) {
                                    is GalleryFeedEntry.PageDivider -> GalleryPageDivider(nextPage = entry.toPage)
                                    is GalleryFeedEntry.Work -> {
                                        val submission = entry.submission
                                        val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                            paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                            }
                                        }
                                        CompositionLocalProvider(
                                            com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                        ) {
                                            SubmissionCard(
                                                modifier = Modifier.animateItem(),
                                                submission = submission,
                                                onClick = {
                                                    if (selectionActive) {
                                                        SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id)
                                                    } else {
                                                        onNavigateToPost(submission.id)
                                                    }
                                                },
                                                showTitle = showTitles,
                                                compact = true,
                                                ratio = submission.thumbnailWidthOnHeightRatio,
                                                stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                forceFavorited = true,
                                                selectionActive = selectionActive,
                                                isSelected = selectionActive && selectedIds.contains(submission.id),
                                                onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id) },
                                                onAuthorClick = { onNavigateToUser(it) }
                                            )
                                        }
                                    }
                                }
                            }
                            if (showPageFooter) {
                                item(
                                    span = StaggeredGridItemSpan.FullLine,
                                    key = "page_footer",
                                    contentType = "footer"
                                ) {
                                    GalleryPageFooter(
                                        state = paginationState,
                                        onPrevPage = onPrevPage,
                                        onNextPage = onNextPage,
                                        autoAppendEnabled = autoAppendEnabled,
                                        onRetryAppend = onAppendNextPage
                                    )
                                }
                            }
                        }
                        }
                        }
                    }
                    GalleryViewMode.GRID -> {
                    val gridState = rememberLazyGridState()
                    var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                    LaunchedEffect(paginationState.replaceEpoch) {
                        if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                            lastReplaceEpochInBranch = paginationState.replaceEpoch
                            gridState.scrollToItem(0)
                        }
                    }
                    LiveScrollSourceEffect(register = onRegisterScrollSource) {
                        gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                    }
                    LaunchedEffect(scrollToTopTrigger) {
                        if (scrollToTopTrigger > 0) gridState.animateScrollToItem(0)
                    }
                    val timelineHandle = remember(gridState) { lazyGridHandle(gridState) }
                    val timelineNodes = remember(displaySubmissions, favIndexMap) {
                        buildTimelineNodes(displaySubmissions, indexMap = favIndexMap)
                    }
                    ViewportStatsWarmEffect(
                        submissions = displaySubmissions,
                        handle = timelineHandle,
                        indexMap = favIndexMap,
                        active = true,
                        onWarmVisibleIds = onWarmVisibleStats
                    )
                    AutoAppendNextPageEffect(
                        enabled = autoAppendEnabled,
                        active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                        state = paginationState,
                        handle = timelineHandle,
                        itemCount = displaySubmissions.size,
                        indexMap = favIndexMap,
                        onAppendNextPage = onAppendNextPage
                    )
                    VisiblePageTrackerEffect(
                        handle = timelineHandle,
                        indexMap = favIndexMap,
                        active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                        onVisiblePageChanged = onVisiblePageChanged
                    )
                    GalleryScrollMemory(
                        galleryKey = "profile_favorites",
                        handle = timelineHandle,
                        nodes = timelineNodes,
                        page = paginationState.loadedStartPage,
                        submissions = displaySubmissions,
                        indexMap = favIndexMap,
                        detailSourceKey = "favorites",
                        modifier = Modifier.fillMaxSize()
                    ) {
                    CompositionLocalProvider(
                        com.furflix.app.translate.ui.LocalTranslationScrolling provides gridState.isScrollInProgress
                    ) {
                    LazyVerticalGrid(
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        columns = galleryGridCells(columnsPref, isList = false),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(
                            items = favIndexMap.entries,
                            key = { it.key },
                            span = { entry ->
                                when (entry) {
                                    is GalleryFeedEntry.PageDivider -> GridItemSpan(maxLineSpan)
                                    is GalleryFeedEntry.Work -> GridItemSpan(1)
                                }
                            },
                            contentType = { entry ->
                                when (entry) {
                                    is GalleryFeedEntry.PageDivider -> "page_divider"
                                    is GalleryFeedEntry.Work -> "submission"
                                }
                            }
                        ) { entry ->
                            when (entry) {
                                is GalleryFeedEntry.PageDivider -> GalleryPageDivider(nextPage = entry.toPage)
                                is GalleryFeedEntry.Work -> {
                                    val submission = entry.submission
                                    val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                        paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                            com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                        }
                                    }
                                    CompositionLocalProvider(
                                        com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                    ) {
                                        SubmissionCard(
                                            modifier = Modifier.animateItem(),
                                            submission = submission,
                                            onClick = {
                                                if (selectionActive) {
                                                    SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id)
                                                } else {
                                                    onNavigateToPost(submission.id)
                                                }
                                            },
                                            showTitle = showTitles,
                                            compact = true,
                                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                            forceFavorited = true,
                                            selectionActive = selectionActive,
                                            isSelected = selectionActive && selectedIds.contains(submission.id),
                                            onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id) },
                                            onAuthorClick = { onNavigateToUser(it) }
                                        )
                                    }
                                }
                            }
                        }
                        if (showPageFooter) {
                            item(
                                span = { GridItemSpan(maxLineSpan) },
                                key = "page_footer",
                                contentType = "footer"
                            ) {
                                GalleryPageFooter(
                                    state = paginationState,
                                    onPrevPage = onPrevPage,
                                    onNextPage = onNextPage,
                                    autoAppendEnabled = autoAppendEnabled,
                                    onRetryAppend = onAppendNextPage
                                )
                            }
                        }
                    }
                    }
                    }
                    }
                    GalleryViewMode.LIST -> {
                    val listState = rememberLazyListState()
                    var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                    LaunchedEffect(paginationState.replaceEpoch) {
                        if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                            lastReplaceEpochInBranch = paginationState.replaceEpoch
                            listState.scrollToItem(0)
                        }
                    }
                    LiveScrollSourceEffect(register = onRegisterScrollSource) {
                        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                    }
                    LaunchedEffect(scrollToTopTrigger) {
                        if (scrollToTopTrigger > 0) listState.animateScrollToItem(0)
                    }
                    val timelineHandle = remember(listState) { lazyListHandle(listState) }
                    val timelineNodes = remember(displaySubmissions, favIndexMap) {
                        buildTimelineNodes(displaySubmissions, indexMap = favIndexMap)
                    }
                    ViewportStatsWarmEffect(
                        submissions = displaySubmissions,
                        handle = timelineHandle,
                        indexMap = favIndexMap,
                        active = true,
                        onWarmVisibleIds = onWarmVisibleStats
                    )
                    AutoAppendNextPageEffect(
                        enabled = autoAppendEnabled,
                        active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                        state = paginationState,
                        handle = timelineHandle,
                        itemCount = displaySubmissions.size,
                        indexMap = favIndexMap,
                        onAppendNextPage = onAppendNextPage
                    )
                    VisiblePageTrackerEffect(
                        handle = timelineHandle,
                        indexMap = favIndexMap,
                        active = showPageFooter && com.furflix.app.translate.ui.LocalTranslationActive.current,
                        onVisiblePageChanged = onVisiblePageChanged
                    )
                    GalleryScrollMemory(
                        galleryKey = "profile_favorites",
                        handle = timelineHandle,
                        nodes = timelineNodes,
                        page = paginationState.loadedStartPage,
                        submissions = displaySubmissions,
                        indexMap = favIndexMap,
                        detailSourceKey = "favorites",
                        modifier = Modifier.fillMaxSize()
                    ) {
                    CompositionLocalProvider(
                        com.furflix.app.translate.ui.LocalTranslationScrolling provides listState.isScrollInProgress
                    ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = favIndexMap.entries,
                            key = { it.key },
                            contentType = {
                                when (it) {
                                    is GalleryFeedEntry.PageDivider -> "page_divider"
                                    is GalleryFeedEntry.Work -> "submission"
                                }
                            }
                        ) { entry ->
                            when (entry) {
                                is GalleryFeedEntry.PageDivider -> GalleryPageDivider(nextPage = entry.toPage)
                                is GalleryFeedEntry.Work -> {
                                    val submission = entry.submission
                                    val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                        paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                            com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                        }
                                    }
                                    CompositionLocalProvider(
                                        com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                    ) {
                                        SubmissionCard(
                                            modifier = Modifier.animateItem(),
                                            submission = submission,
                                            onClick = {
                                                if (selectionActive) {
                                                    SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id)
                                                } else {
                                                    onNavigateToPost(submission.id)
                                                }
                                            },
                                            showTitle = showTitles,
                                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                            forceFavorited = true,
                                            selectionActive = selectionActive,
                                            isSelected = selectionActive && selectedIds.contains(submission.id),
                                            onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_FAVORITES, submission.id) },
                                            onAuthorClick = { onNavigateToUser(it) }
                                        )
                                    }
                                }
                            }
                        }
                        if (showPageFooter) {
                            item(key = "page_footer", contentType = "footer") {
                                GalleryPageFooter(
                                    state = paginationState,
                                    onPrevPage = onPrevPage,
                                    onNextPage = onNextPage,
                                    autoAppendEnabled = autoAppendEnabled,
                                    onRetryAppend = onAppendNextPage
                                )
                            }
                        }
                    }
                    }
                    }
                    }
                }
            }
            }
            }
        }
    }
    }
    }
}

/** 别人的收藏夹：收藏过的其他用户收藏夹入口（本地存储）；点按进其用户页收藏 tab，长按移除。 */
@Composable
private fun OthersFavoritesContent(
    records: List<com.furflix.app.data.local.CollectedFavoritesRecord>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    scrollToTopTrigger: Int = 0
) {
    if (records.isEmpty()) {
        EmptyState(
            message = stringResource(R.string.empty_others_favorites),
            icon = Icons.Default.CollectionsBookmark
        )
        return
    }
    val listState = rememberLazyListState()
    LiveScrollSourceEffect(register = onRegisterScrollSource) {
        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header", contentType = "header") {
            Text(
                stringResource(R.string.storage_entries_count, records.size),
                style = MaterialTheme.typography.labelLarge,
                color = SubtleGray,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
        items(
            records,
            key = { it.username.lowercase() },
            contentType = { "collected_fav_user" }
        ) { record ->
            WatchlistItem(
                user = com.furflix.app.data.model.WatchlistUser(
                    username = record.username,
                    displayName = record.displayName.ifEmpty { record.username },
                    avatarUrl = record.avatarUrl
                ),
                onClick = { onOpen(record.username) },
                onLongClick = { onRemove(record.username) }
            )
        }
    }
}

@Composable
private fun HistoryContent(
    entries: List<com.furflix.app.data.model.Submission>,
    userVisits: List<com.furflix.app.data.local.UserVisitRecord>,
    userNotes: Map<String, String>,
    viewMode: GalleryViewMode,
    useTwitterStyle: Boolean = false,
    barsVisible: Boolean = true,
    columnsPref: Int,
    showTitles: Boolean,
    cardStats: Map<String, com.furflix.app.data.model.CardStats>,
    selectionActive: Boolean,
    selectedIds: Set<String>,
    onWarmStats: (List<String>) -> Unit,
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onClear: () -> Unit,
    onClearUsers: () -> Unit,
    onRemoveVisit: (String) -> Unit,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onWarmVisibleStats: suspend (List<String>) -> Unit = {}
) {
    if (entries.isEmpty() && userVisits.isEmpty()) {
        EmptyState(message = stringResource(R.string.history_empty), icon = Icons.Default.History)
        return
    }
    // 小栏目：0 = 作品（沿用全局视图模式），1 = 用户（到访过的用户页，列表呈现）
    var historyTab by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    // 检索筛选只作用于"作品"子栏目（浏览记录本就是纯本地数据，客户端筛选是唯一做法）
    var histFilter by remember { mutableStateOf(SubmissionFilterState()) }
    val histVisible = remember(entries, histFilter) {
        applySubmissionFilter(entries, histFilter)
    }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            // 本地列表本身即时回流；刷新动作顺带把作品栏第一屏的统计重新预热，
            // 指示器按固定节奏收起，统计在后台就位后浮层自行更新
            onWarmStats(entries.take(24).map { it.id })
            delay(800)
            isRefreshing = false
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        val histFilterActive = histFilter.query.isNotEmpty() ||
            histFilter.type != com.furflix.app.ui.components.SubmissionTypeGroup.ALL
        AnimatedVisibility(
            visible = barsVisible || histFilterActive,
            enter = fadeIn(tween(180)) + expandVertically(tween(180)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(150))
        ) {
            Column {
                CustomTabRow(
                    tabs = listOf(
                        stringResource(R.string.history_tab_submissions),
                        stringResource(R.string.history_tab_users)
                    ),
                    selectedTab = historyTab,
                    onTabSelected = { historyTab = it },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                if (historyTab == 0 && entries.isNotEmpty()) {
                    SubmissionFilterBar(
                        state = histFilter,
                        onStateChange = { histFilter = it },
                        resultCount = histVisible.size
                    )
                }
            }
        }
        PawPullRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { isRefreshing = true }
        ) {
            Crossfade(targetState = historyTab, animationSpec = tween(300), label = "historySubTab") { tab ->
                when (tab) {
                    1 -> HistoryUsersContent(
                        visits = userVisits,
                        notes = userNotes,
                        onNavigateToUser = onNavigateToUser,
                        onClearUsers = onClearUsers,
                        onRemoveVisit = onRemoveVisit,
                        onRegisterScrollSource = onRegisterScrollSource,
                        scrollToTopTrigger = scrollToTopTrigger
                    )
                    else -> if (entries.isEmpty()) {
                        EmptyState(message = stringResource(R.string.history_empty), icon = Icons.Default.History)
                    } else if (histVisible.isEmpty()) {
                        EmptyState(message = stringResource(R.string.list_filter_empty), icon = Icons.Default.Search)
                    } else {
                        HistorySubmissionsContent(
                            entries = entries,
                            displaySubmissions = histVisible,
                            viewMode = viewMode,
                            useTwitterStyle = useTwitterStyle,
                            columnsPref = columnsPref,
                            showTitles = showTitles,
                            cardStats = cardStats,
                            selectionActive = selectionActive,
                            selectedIds = selectedIds,
                            onNavigateToPost = onNavigateToPost,
                            onNavigateToUser = onNavigateToUser,
                            onClear = onClear,
                            onRegisterScrollSource = onRegisterScrollSource,
                            scrollToTopTrigger = scrollToTopTrigger,
                            onWarmVisibleStats = onWarmVisibleStats
                        )
                    }
                }
            }
        }
    }
}

/** 浏览历史·作品：沿用全局网格/瀑布流/列表三视图，与画廊各页共用同一套卡片；长按多选批量删除。 */
@Composable
private fun HistorySubmissionsContent(
    entries: List<com.furflix.app.data.model.Submission>,
    displaySubmissions: List<com.furflix.app.data.model.Submission> = entries,
    viewMode: GalleryViewMode,
    useTwitterStyle: Boolean = false,
    columnsPref: Int,
    showTitles: Boolean,
    cardStats: Map<String, com.furflix.app.data.model.CardStats>,
    selectionActive: Boolean,
    selectedIds: Set<String>,
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onClear: () -> Unit,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit,
    scrollToTopTrigger: Int = 0,
    onWarmVisibleStats: suspend (List<String>) -> Unit = {}
) {
    val histCardWidthPx = rememberEstimatedCardWidthPx(
        columnsPref = columnsPref,
        isList = viewMode == GalleryViewMode.LIST
    )
    CompositionLocalProvider(LocalEstimatedCardWidthPx provides histCardWidthPx) {
    if (useTwitterStyle) {
        val listState = rememberLazyListState()
        LiveScrollSourceEffect(register = onRegisterScrollSource) {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
        LaunchedEffect(scrollToTopTrigger) {
            if (scrollToTopTrigger > 0) listState.animateScrollToItem(0)
        }
        val timelineHandle = remember(listState) { lazyListHandle(listState) }
        val timelineNodes = remember(displaySubmissions) {
            buildTimelineNodes(displaySubmissions, indexOffset = 1)
        }
        ViewportStatsWarmEffect(
            submissions = displaySubmissions,
            handle = timelineHandle,
            indexOffset = 1,
            active = true,
            onWarmVisibleIds = onWarmVisibleStats
        )
        GalleryScrollMemory(
            galleryKey = "profile_history",
            handle = timelineHandle,
            nodes = timelineNodes,
            submissions = displaySubmissions,
            indexOffset = 1,
            modifier = Modifier.fillMaxSize()
        ) {
        CompositionLocalProvider(
            com.furflix.app.translate.ui.LocalTranslationScrolling provides listState.isScrollInProgress
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
        ) {
            item(key = "header", contentType = "header") { HistoryHeader(entries.size, onClear) }
            items(displaySubmissions, key = { it.id }, contentType = { "twitter_submission" }) { submission ->
                TwitterSubmissionCard(
                    submission = submission,
                    onClick = {
                        if (selectionActive) {
                            SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id)
                        } else {
                            onNavigateToPost(submission.id)
                        }
                    },
                    stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                    forceFavorited = submission.isFavorited,
                    selectionActive = selectionActive,
                    isSelected = selectionActive && selectedIds.contains(submission.id),
                    onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id) },
                    onAuthorClick = { onNavigateToUser(it) }
                )
            }
        }
        }
        }
    } else {
    Crossfade(targetState = viewMode, animationSpec = tween(300), label = "historyViewMode") { mode ->
        when (mode) {
            GalleryViewMode.MASONRY -> {
                val staggeredState = rememberLazyStaggeredGridState()
                LiveScrollSourceEffect(register = onRegisterScrollSource) {
                    staggeredState.firstVisibleItemIndex to staggeredState.firstVisibleItemScrollOffset
                }
                LaunchedEffect(scrollToTopTrigger) {
                    if (scrollToTopTrigger > 0) staggeredState.animateScrollToItem(0)
                }
                val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                // 历史列表的首个 lazy 项是 HistoryHeader（非作品），故时间轴刻度整体 +1，
                // 否则拖滚动条会错位一件；位置记忆存的是原始 index，不受影响。
                val timelineNodes = remember(displaySubmissions) {
                    buildTimelineNodes(displaySubmissions, indexOffset = 1)
                }
                ViewportStatsWarmEffect(
                    submissions = displaySubmissions,
                    handle = timelineHandle,
                    indexOffset = 1,
                    active = true,
                    onWarmVisibleIds = onWarmVisibleStats
                )
                GalleryScrollMemory(
                    galleryKey = "profile_history",
                    handle = timelineHandle,
                    nodes = timelineNodes,
                    submissions = displaySubmissions,
                    indexOffset = 1,
                    modifier = Modifier.fillMaxSize()
                ) {
                CompositionLocalProvider(
                    com.furflix.app.translate.ui.LocalTranslationScrolling provides staggeredState.isScrollInProgress
                ) {
                LazyVerticalStaggeredGrid(
                    state = staggeredState,
                    modifier = Modifier.fillMaxSize(),
                    columns = masonryGridCells(columnsPref),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalItemSpacing = 4.dp
                ) {
                    item(
                        span = StaggeredGridItemSpan.FullLine,
                        key = "header",
                        contentType = "header"
                    ) { HistoryHeader(entries.size, onClear) }
                    staggeredItems(
                        items = displaySubmissions,
                        key = { it.id },
                        contentType = { "submission" }
                    ) { submission ->
                        SubmissionCard(
                            modifier = Modifier.animateItem(),
                            submission = submission,
                            onClick = {
                                if (selectionActive) {
                                    SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id)
                                } else {
                                    onNavigateToPost(submission.id)
                                }
                            },
                            showTitle = showTitles,
                            compact = true,
                            ratio = submission.thumbnailWidthOnHeightRatio,
                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                            forceFavorited = submission.isFavorited,
                            selectionActive = selectionActive,
                            isSelected = selectionActive && selectedIds.contains(submission.id),
                            onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id) },
                            onAuthorClick = { onNavigateToUser(it) }
                        )
                    }
                }
                }
                }
            }
            GalleryViewMode.GRID -> {
                val gridState = rememberLazyGridState()
                LiveScrollSourceEffect(register = onRegisterScrollSource) {
                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                }
                LaunchedEffect(scrollToTopTrigger) {
                    if (scrollToTopTrigger > 0) gridState.animateScrollToItem(0)
                }
                val timelineHandle = remember(gridState) { lazyGridHandle(gridState) }
                val timelineNodes = remember(displaySubmissions) {
                    buildTimelineNodes(displaySubmissions, indexOffset = 1)
                }
                ViewportStatsWarmEffect(
                    submissions = displaySubmissions,
                    handle = timelineHandle,
                    indexOffset = 1,
                    active = true,
                    onWarmVisibleIds = onWarmVisibleStats
                )
                GalleryScrollMemory(
                    galleryKey = "profile_history",
                    handle = timelineHandle,
                    nodes = timelineNodes,
                    submissions = displaySubmissions,
                    indexOffset = 1,
                    modifier = Modifier.fillMaxSize()
                ) {
                CompositionLocalProvider(
                    com.furflix.app.translate.ui.LocalTranslationScrolling provides gridState.isScrollInProgress
                ) {
                LazyVerticalGrid(
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    columns = galleryGridCells(columnsPref, isList = false),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item(
                        span = { GridItemSpan(maxLineSpan) },
                        key = "header",
                        contentType = "header"
                    ) { HistoryHeader(entries.size, onClear) }
                    items(displaySubmissions, key = { it.id }, contentType = { "submission" }) { submission ->
                        SubmissionCard(
                            modifier = Modifier.animateItem(),
                            submission = submission,
                            onClick = {
                                if (selectionActive) {
                                    SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id)
                                } else {
                                    onNavigateToPost(submission.id)
                                }
                            },
                            showTitle = showTitles,
                            compact = true,
                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                            forceFavorited = submission.isFavorited,
                            selectionActive = selectionActive,
                            isSelected = selectionActive && selectedIds.contains(submission.id),
                            onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id) },
                            onAuthorClick = { onNavigateToUser(it) }
                        )
                    }
                }
                }
                }
            }
            GalleryViewMode.LIST -> {
                val listState = rememberLazyListState()
                LiveScrollSourceEffect(register = onRegisterScrollSource) {
                    listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                }
                LaunchedEffect(scrollToTopTrigger) {
                    if (scrollToTopTrigger > 0) listState.animateScrollToItem(0)
                }
                val timelineHandle = remember(listState) { lazyListHandle(listState) }
                val timelineNodes = remember(displaySubmissions) {
                    buildTimelineNodes(displaySubmissions, indexOffset = 1)
                }
                ViewportStatsWarmEffect(
                    submissions = displaySubmissions,
                    handle = timelineHandle,
                    indexOffset = 1,
                    active = true,
                    onWarmVisibleIds = onWarmVisibleStats
                )
                GalleryScrollMemory(
                    galleryKey = "profile_history",
                    handle = timelineHandle,
                    nodes = timelineNodes,
                    submissions = displaySubmissions,
                    indexOffset = 1,
                    modifier = Modifier.fillMaxSize()
                ) {
                CompositionLocalProvider(
                    com.furflix.app.translate.ui.LocalTranslationScrolling provides listState.isScrollInProgress
                ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(
                        key = "header",
                        contentType = "header"
                    ) { HistoryHeader(entries.size, onClear) }
                    items(displaySubmissions, key = { it.id }, contentType = { "submission" }) { submission ->
                        SubmissionCard(
                            modifier = Modifier.animateItem(),
                            submission = submission,
                            onClick = {
                                if (selectionActive) {
                                    SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id)
                                } else {
                                    onNavigateToPost(submission.id)
                                }
                            },
                            showTitle = showTitles,
                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                            forceFavorited = submission.isFavorited,
                            selectionActive = selectionActive,
                            isSelected = selectionActive && selectedIds.contains(submission.id),
                            onLongClick = { SelectionStore.toggle(SELECTION_SOURCE_HISTORY, submission.id) },
                            onAuthorClick = { onNavigateToUser(it) }
                        )
                    }
                }
                }
                }
            }
        }
    }
    }
    }
}

/** 浏览历史·用户：到访过的用户页，复用关注列表的行卡片（头像 + 名字 + 备注）；长按删除该条。 */
@Composable
private fun HistoryUsersContent(
    visits: List<com.furflix.app.data.local.UserVisitRecord>,
    notes: Map<String, String>,
    onNavigateToUser: (String) -> Unit,
    onClearUsers: () -> Unit,
    onRemoveVisit: (String) -> Unit,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit,
    scrollToTopTrigger: Int = 0
) {
    val listState = rememberLazyListState()
    LiveScrollSourceEffect(register = onRegisterScrollSource) {
        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header", contentType = "header") { HistoryHeader(visits.size, onClearUsers) }
        items(
            visits,
            key = { it.username.lowercase() },
            contentType = { "user_visit" }
        ) { visit ->
            WatchlistItem(
                user = com.furflix.app.data.model.WatchlistUser(
                    username = visit.username,
                    displayName = visit.displayName.ifEmpty { visit.username },
                    avatarUrl = visit.avatarUrl
                ),
                note = notes[visit.username.lowercase()],
                onClick = { onNavigateToUser(visit.username) },
                onLongClick = { onRemoveVisit(visit.username) }
            )
        }
    }
}

@Composable
private fun HistoryHeader(count: Int, onClear: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.storage_entries_count, count),
            style = MaterialTheme.typography.labelLarge,
            color = SubtleGray
        )
        TextButton(onClick = onClear) {
            Text(
                stringResource(R.string.search_clear_recent),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun WatchlistContent(
    followingList: List<com.furflix.app.data.model.WatchlistUser>,
    followersList: List<com.furflix.app.data.model.WatchlistUser>,
    followingHasMore: Boolean,
    followersHasMore: Boolean,
    watchingTotalCount: Int?,
    watchersTotalCount: Int?,
    sortMode: WatchlistSortMode,
    lastViewedMap: Map<String, Long>,
    onSetSortMode: (WatchlistSortMode) -> Unit,
    barsVisible: Boolean,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    errorMessage: String?,
    currentTab: Int,
    isGrid: Boolean,
    banners: Map<String, String>,
    bannerSource: String,
    blurDp: Float,
    notes: Map<String, String>,
    onRefresh: () -> Unit,
    onWarmBanners: (List<String>) -> Unit,
    onSetTab: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onNavigateToUser: (String) -> Unit,
    onEditNote: (WatchlistUser) -> Unit,
    onRegisterScrollSource: (((() -> Pair<Int, Int>?)?)) -> Unit = {},
    scrollToTopTrigger: Int = 0
) {
    val currentData = if (currentTab == WatchlistViewModel.TAB_FOLLOWING) followingList else followersList
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()

    // 本地搜索 + 排序（默认 / 最近查看）
    var searchQuery by remember { mutableStateOf("") }
    var searchFocused by remember { mutableStateOf(false) }
    val sortedData = remember(currentData, sortMode, lastViewedMap) {
        WatchlistSortLogic.sort(currentData, sortMode, lastViewedMap)
    }
    val displayData = remember(sortedData, searchQuery, notes) {
        if (searchQuery.isBlank()) sortedData else sortedData.filter { user ->
            user.username.contains(searchQuery, ignoreCase = true) ||
                user.displayName.contains(searchQuery, ignoreCase = true) ||
                (notes[user.username.lowercase()] ?: "").contains(searchQuery, ignoreCase = true)
        }
    }

    // 仅网格模式显示卡片背景横幅，列表模式跳过无谓的横幅抓取，降低 FA 请求负担
    val warmedUsers = remember(bannerSource) { mutableSetOf<String>() }
    LaunchedEffect(displayData, isGrid, bannerSource) {
        if (!isGrid || displayData.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            gridState.layoutInfo.visibleItemsInfo
                .mapNotNull { displayData.getOrNull(it.index)?.username }
        }.collect { visible ->
            val fresh = visible.filter { warmedUsers.add(it) }
            if (fresh.isNotEmpty()) onWarmBanners(fresh)
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            try { gridState.animateScrollToItem(0) } catch (_: Exception) {
                // S-003:animateScrollToItem 在并发重组下会被取消并抛出,
                // 属可忽略场景(ADR-0006),不影响数据与状态一致性。
            }
            try { listState.animateScrollToItem(0) } catch (_: Exception) {
                // S-003:同上(列表态)。
            }
        }
    }

    val followingCount = WatchlistSortLogic.formatCountBadge(
        loadedCount = followingList.size,
        hasMore = followingHasMore,
        exactProfileCount = watchingTotalCount
    )
    val followersCount = WatchlistSortLogic.formatCountBadge(
        loadedCount = followersList.size,
        hasMore = followersHasMore,
        exactProfileCount = watchersTotalCount
    )

    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = barsVisible || searchQuery.isNotEmpty() || searchFocused,
            enter = fadeIn(tween(180)) + expandVertically(tween(180)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(150))
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isFollowing = currentTab == WatchlistViewModel.TAB_FOLLOWING

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSetTab(WatchlistViewModel.TAB_FOLLOWING) }
                            .background(if (isFollowing) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.profile_following_list).uppercase(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 0.6.sp,
                            color = if (isFollowing) MaterialTheme.colorScheme.primary else SubtleGray
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isFollowing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                followingCount,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isFollowing) MaterialTheme.colorScheme.onPrimary else SubtleGray
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSetTab(WatchlistViewModel.TAB_FOLLOWERS) }
                            .background(if (!isFollowing) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.profile_followers_list).uppercase(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 0.6.sp,
                            color = if (!isFollowing) MaterialTheme.colorScheme.primary else SubtleGray
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (!isFollowing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                followersCount,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (!isFollowing) MaterialTheme.colorScheme.onPrimary else SubtleGray
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // 排序切换芯片：默认 / 最近查看
                    val isRecentSort = sortMode == WatchlistSortMode.RECENTLY_VIEWED
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isRecentSort) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)
                            )
                            .clickable {
                                onSetSortMode(
                                    if (isRecentSort) WatchlistSortMode.DEFAULT else WatchlistSortMode.RECENTLY_VIEWED
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapVert,
                            contentDescription = stringResource(R.string.watchlist_sort_label),
                            tint = if (isRecentSort) MaterialTheme.colorScheme.primary else SubtleGray,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(
                                if (isRecentSort) R.string.watchlist_sort_recently_viewed
                                else R.string.watchlist_sort_default
                            ),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isRecentSort) MaterialTheme.colorScheme.primary else SubtleGray,
                            maxLines = 1
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.watchlist_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SubtleGray
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = SubtleGray) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.search_clear_recent),
                                    tint = SubtleGray
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .onFocusChanged { searchFocused = it.isFocused }
                )
            }
        }

        PawPullRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh) {
        when {
            isLoading && currentData.isEmpty() -> {
                // 首屏骨架（与当前列表/双列卡片视图同构）：避免列表模式显示三列方块的版式跳变
                com.furflix.app.ui.components.WatchlistSkeleton(
                    isGrid = isGrid,
                    modifier = Modifier.fillMaxSize()
                )
            }
            errorMessage != null && currentData.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ErrorOutline, null, Modifier.size(64.dp), tint = SubtleGray)
                        Spacer(Modifier.height(16.dp))
                        Text(errorMessage, style = MaterialTheme.typography.bodyLarge, color = SubtleGray, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                    }
                }
            }
            else -> {
                if (displayData.isEmpty() && currentData.isNotEmpty()) {
                    // 本地列表非空但搜索无命中
                    EmptyState(
                        message = stringResource(R.string.watchlist_search_empty),
                        icon = Icons.Default.PersonSearch
                    )
                } else {
                Crossfade(targetState = isGrid, animationSpec = tween(300), label = "watchlistGridList") { grid ->
                    if (grid) {
                        LiveScrollSourceEffect(register = onRegisterScrollSource) {
                            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(displayData, key = { it.username }, contentType = { "watch_user" }) { user ->
                                WatchlistGridItem(
                                    user = user,
                                    bannerUrl = banners[user.username.lowercase()],
                                    blurDp = blurDp,
                                    note = notes[user.username.lowercase()],
                                    onClick = { onNavigateToUser(user.username) },
                                    onLongClick = { onEditNote(user) }
                                )
                            }
                            if (isLoadingMore) {
                                item(
                                    span = { GridItemSpan(maxLineSpan) },
                                    key = "loading_more",
                                    contentType = "footer"
                                ) { LoadingMoreFooter() }
                            }
                        }
                    } else {
                        LiveScrollSourceEffect(register = onRegisterScrollSource) {
                            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(displayData, key = { it.username }, contentType = { "watch_user" }) { user ->
                                WatchlistItem(
                                    user = user,
                                    note = notes[user.username.lowercase()],
                                    onClick = { onNavigateToUser(user.username) },
                                    onLongClick = { onEditNote(user) }
                                )
                            }
                            if (isLoadingMore) {
                                item(
                                    key = "loading_more",
                                    contentType = "footer"
                                ) { LoadingMoreFooter() }
                            }
                        }
                    }
                }

                LaunchedEffect(gridState, listState, currentTab) {
                    snapshotFlow {
                        if (isGrid) {
                            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            val total = gridState.layoutInfo.totalItemsCount
                            lastVisible >= total - 5
                        } else {
                            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            val total = listState.layoutInfo.totalItemsCount
                            lastVisible >= total - 5
                        }
                    }.collect { shouldLoadMore ->
                        if (shouldLoadMore && !isLoadingMore && currentData.isNotEmpty()) {
                            onLoadMore()
                        }
                    }
                }
                }
            }
        }
        }
    }
}
