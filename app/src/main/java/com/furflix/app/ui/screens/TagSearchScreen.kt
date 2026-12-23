package com.furflix.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.stringResource
import com.furflix.app.R
import com.furflix.app.data.model.GalleryFeedEntry
import com.furflix.app.data.model.GalleryLayoutIndexMap
import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.GalleryStyleTarget
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.AutoAppendNextPageEffect
import com.furflix.app.ui.components.GalleryPageDivider
import com.furflix.app.ui.components.GalleryPageFooter
import com.furflix.app.ui.components.GalleryPaginationOverlay
import com.furflix.app.ui.components.LiveScrollSourceEffect
import com.furflix.app.ui.components.PawPullRefreshBox
import com.furflix.app.ui.components.TwitterSubmissionCard
import com.furflix.app.ui.components.VisiblePageTrackerEffect
import com.furflix.app.ui.components.rememberBarsVisibility
import com.furflix.app.ui.components.rememberThumbnailWarmingSpec
import com.furflix.app.ui.screens.InlineFiltersRow
import com.furflix.app.ui.screens.InlineSearchFilters
import com.furflix.app.ui.screens.SearchBar
import com.furflix.app.ui.components.SubmissionCard
import com.furflix.app.ui.components.ViewportStatsWarmEffect
import com.furflix.app.ui.components.LocalEstimatedCardWidthPx
import com.furflix.app.ui.components.rememberEstimatedCardWidthPx
import com.furflix.app.ui.components.galleryGridCells
import com.furflix.app.ui.components.masonryGridCells
import com.furflix.app.ui.components.GalleryScrollMemory
import com.furflix.app.ui.components.buildTimelineNodes
import com.furflix.app.ui.components.lazyGridHandle
import com.furflix.app.ui.components.lazyListHandle
import com.furflix.app.ui.components.lazyStaggeredHandle
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.viewmodel.MainViewModel
import com.furflix.app.viewmodel.TagSearchViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSearchScreen(
    tag: String,
    viewModel: TagSearchViewModel,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    /** 带页内 tab 的用户直达（如粘贴 /favorites/{user}/ 时直接落收藏 tab）。 */
    onOpenUserTab: (String, String) -> Unit = { username, _ -> onNavigateToUser(username) },
    cardStats: Map<String, com.furflix.app.data.model.CardStats> = emptyMap()
) {
    val submissions by viewModel.submissions.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val paginationState by viewModel.galleryPagination.collectAsState()

    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    val preloadPageCount by repository.preloadPageCountFlow.collectAsState(
        initial = GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES
    )
    val pagerCollapsed by repository.galleryPagerCollapsedFlow.collectAsState(initial = false)
    val pagerOffsetDp by repository.galleryPagerOffsetFlow.collectAsState(initial = -12f to 68f)
    val autoAppendNextPage by repository.autoAppendNextPageState.collectAsState()
    // 搜索结果视图与列数读预热热流 StateFlow，详情页返回首帧零闪烁
    val searchView by repository.searchViewModeState.collectAsState()
    val galleryStyleConfig by repository.galleryStyleConfigState.collectAsState()
    val useTwitterSearch = galleryStyleConfig.isTwitterFor(GalleryStyleTarget.SEARCH)
    var pendingSearchView by remember { mutableStateOf<com.furflix.app.data.model.SearchResultView?>(null) }
    val effectiveSearchView = pendingSearchView ?: searchView
    val gridColumnsPref by repository.gridColumnsState.collectAsState()
    val scrollResetEpoch by viewModel.scrollResetEpoch.collectAsState()
    val warmingSpec = rememberThumbnailWarmingSpec(
        columnsPref = when (effectiveSearchView) {
            com.furflix.app.data.model.SearchResultView.COMPACT -> 0
            com.furflix.app.data.model.SearchResultView.LARGE -> 2
            else -> gridColumnsPref
        },
        compact = effectiveSearchView != com.furflix.app.data.model.SearchResultView.LIST,
        useAspectRatio = effectiveSearchView == com.furflix.app.data.model.SearchResultView.MASONRY,
        isList = effectiveSearchView == com.furflix.app.data.model.SearchResultView.LIST
    )
    LaunchedEffect(warmingSpec) { viewModel.updateWarmingSpec(warmingSpec) }
    DisposableEffect(Unit) { onDispose { viewModel.cancelPreload() } }

    // 搜索页顶栏（返回 + 搜索框 + 过滤行）随滚动显隐：遵守全局"滚动自动隐藏顶底栏"设置
    val autoHideBars by repository.hideBarsOnScrollFlow.collectAsState(initial = true)
    val tagScrollSource = remember { mutableStateOf<(() -> Pair<Int, Int>?)?>(null) }
    val tagBars = rememberBarsVisibility(effectiveSearchView) { tagScrollSource.value?.invoke() }

    // 多选批量（与首页/用户页同一 SelectionStore；source 与详情页导航的 tag_ 前缀对齐）
    val selection by com.furflix.app.data.selection.SelectionStore.state.collectAsState()
    val pageSource = "tag_$tag"
    val selectionActive = selection.active && selection.source == pageSource
    androidx.activity.compose.BackHandler(enabled = selectionActive) {
        com.furflix.app.data.selection.SelectionStore.exit()
    }
    DisposableEffect(tag) {
        onDispose {
            if (com.furflix.app.data.selection.SelectionStore.state.value.source == pageSource) {
                com.furflix.app.data.selection.SelectionStore.exit()
            }
        }
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    LiquidGlassScreenHost(
        showTopEdgeScrim = false,
        overlay = { pageBackdrop ->
            if (paginationState.contextKey.isNotEmpty() && !(isLoading && submissions.isEmpty())) {
                GalleryPaginationOverlay(
                    state = paginationState,
                    preloadCount = preloadPageCount,
                    collapsed = pagerCollapsed,
                    offsetDp = pagerOffsetDp,
                    onOffsetChange = { xDp, yDp ->
                        coroutineScope.launch { repository.saveGalleryPagerOffset(xDp, yDp) }
                    },
                    onToggleCollapse = {
                        coroutineScope.launch { repository.saveGalleryPagerCollapsed(!pagerCollapsed) }
                    },
                    onPrevPage = { viewModel.prevPage() },
                    onNextPage = { viewModel.nextPage() },
                    onJumpToPage = { page -> viewModel.jumpToPage(page) },
                    onPreloadCountChange = { count ->
                        coroutineScope.launch { repository.savePreloadPageCount(count) }
                    },
                    onPreloadClick = {
                        if (paginationState.isPreloading) {
                            viewModel.cancelPreload()
                        } else {
                            viewModel.preloadNextPages(preloadPageCount)
                        }
                    },
                    onPreloadCurrentPage = { viewModel.preloadCurrentPage() },
                    onRetryError = { viewModel.retryFailure() },
                    onDismissError = { viewModel.clearPreloadError() },
                    backdrop = if (glassEnabled) pageBackdrop else null,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .zIndex(10f)
                )
            }
        }
    ) {
    Scaffold(
        containerColor = com.furflix.app.ui.theme.appScreenContainerColor()
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            var showFilters by remember { mutableStateOf(false) }
            val searchFilters by viewModel.searchFilters.collectAsState()
            var draftFilters by remember(searchFilters) { mutableStateOf(searchFilters) }
            val searchQuery by viewModel.searchQuery.collectAsState()
            val tagSuggestions by viewModel.tagSuggestions.collectAsState()
            // 搜索框草稿托管在 TagSearchViewModel 中：入页自动带入当前标签，重搜/返回不丢失
            val searchBarDraft = viewModel.searchBarDraft

            Column(modifier = Modifier.fillMaxSize()) {
                // 搜索页顶栏：遵循 hideBarsOnScrollFlow，筛选面板展开期间保持可见
                AnimatedVisibility(
                    visible = !autoHideBars || tagBars.visible || showFilters,
                    enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it },
                    exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it }
                ) {
                Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SearchBar(
                            query = searchQuery,
                            tagSuggestions = tagSuggestions,
                            draft = searchBarDraft,
                            onTypingWordChanged = { viewModel.fetchTagSuggestions(it) },
                            onSearch = { query ->
                                // 支持完整 FA 链接、纯数字作品 ID（如 66212428）、@作者ID（如 @zyyphelze）直达
                                when (val link = com.furflix.app.data.remote.parseSearchDirectTarget(query)) {
                                    is com.furflix.app.data.remote.FaLink.Submission -> onNavigateToPost(link.id)
                                    is com.furflix.app.data.remote.FaLink.User -> {
                                        val tab = link.tab
                                        if (tab != null) onOpenUserTab(link.username, tab)
                                        else onNavigateToUser(link.username)
                                    }
                                    is com.furflix.app.data.remote.FaLink.Browse -> {
                                        mainViewModel.setSelectedTab(MainViewModel.TAB_BROWSE)
                                        mainViewModel.applyBrowseDeepLink(link.filters, link.page)
                                        onBack()
                                    }
                                    is com.furflix.app.data.remote.FaLink.Search -> {
                                        viewModel.loadSearch(link.query, link.filters, link.page)
                                        showFilters = false
                                    }
                                    null -> {
                                        viewModel.updateSearchFilters(draftFilters)
                                        viewModel.loadSearch(query)
                                        showFilters = false
                                    }
                                }
                            },
                            onFilterClick = { 
                                if (showFilters) {
                                    viewModel.updateSearchFilters(draftFilters)
                                    showFilters = false
                                    if (searchQuery.isNotEmpty()) {
                                        viewModel.loadSearch(searchQuery)
                                    }
                                } else {
                                    showFilters = true 
                                }
                            },
                            activeFilterCount = draftFilters.advancedFilterCount,
                            isFilterOpen = showFilters
                        )
                    }
                }

                InlineFiltersRow(
                    filters = draftFilters,
                    onFilterChange = { newFilters ->
                        draftFilters = newFilters
                        viewModel.updateSearchFilters(newFilters)
                    },
                    searchView = effectiveSearchView,
                    onToggleSearchView = {
                        val next = effectiveSearchView.next()
                        pendingSearchView = next
                        coroutineScope.launch { repository.saveSearchViewMode(next) }
                    }
                )
                }
                }

                // 服务端检索统计（#query-stats）：逐词命中 + 结果区间 + 耗时，恒显
                val queryStats by viewModel.queryStats.collectAsState()
                QueryStatsBar(
                    stats = queryStats,
                    visible = true,
                    onTermClick = { viewModel.loadSearch(it) }
                )

                // 多选动作条：与首页/用户页同一套批量操作
                if (selectionActive) {
                    val batchQueuedText = stringResource(R.string.toast_batch_download_queued, selection.ids.size)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            com.furflix.app.data.selection.SelectionStore.selectAll(pageSource, submissions.map { it.id })
                        }) {
                            Text(stringResource(R.string.action_select_all), color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { mainViewModel.batchFavorite(selection.ids.toList()) }) {
                            Icon(Icons.Default.Favorite, contentDescription = stringResource(R.string.action_batch_favorite), tint = Color(0xFFFF007F))
                        }
                        IconButton(onClick = {
                            selection.ids.forEach { com.furflix.app.data.download.DownloadManager.enqueueDownload(context, it) }
                            android.widget.Toast.makeText(context, batchQueuedText, android.widget.Toast.LENGTH_SHORT).show()
                            com.furflix.app.data.selection.SelectionStore.exit()
                        }) {
                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.action_batch_download), tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { com.furflix.app.data.selection.SelectionStore.exit() }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showFilters,
                    enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
                ) {
                    InlineSearchFilters(
                        filters = draftFilters,
                        onFiltersChanged = { draftFilters = it },
                        onClear = { draftFilters = com.furflix.app.data.model.SearchFilters() },
                        query = searchQuery,
                        onRunQuery = { q -> viewModel.loadSearch(q) },
                        onSavePreset = { name ->
                            mainViewModel.addSearchPreset(name, searchQuery, draftFilters)
                        }
                    )
                }

                PawPullRefreshBox(
                    isRefreshing = isLoading,
                    enabled = !(autoAppendNextPage && paginationState.loadedStartPage > 1),
                    onRefresh = { viewModel.refresh() },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                Box(modifier = Modifier.fillMaxSize()) {
            if (isLoading && submissions.isEmpty()) {
                // 首屏骨架：按搜索结果四视图同构占位
                com.furflix.app.ui.components.SearchSkeletonPlaceholder(
                    view = effectiveSearchView,
                    gridColumnsPref = gridColumnsPref,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (errorMessage != null && submissions.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = errorMessage ?: "",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                viewModel.clearError()
                                viewModel.refresh()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            } else {
                // 三视图共用同一张卡片与同一套多选回调（与首页/用户页一致）
                val submissionCard: @Composable (com.furflix.app.data.model.Submission, Modifier) -> Unit = { submission, itemModifier ->
                    SubmissionCard(
                        modifier = itemModifier,
                        submission = submission,
                        onClick = {
                            if (selectionActive) {
                                com.furflix.app.data.selection.SelectionStore.toggle(pageSource, submission.id)
                            } else {
                                onNavigateToPost(submission.id)
                            }
                        },
                        selectionActive = selectionActive,
                        isSelected = selectionActive && selection.ids.contains(submission.id),
                        onLongClick = { com.furflix.app.data.selection.SelectionStore.toggle(pageSource, submission.id) },
                        showTitle = when (effectiveSearchView) {
                            com.furflix.app.data.model.SearchResultView.COMPACT -> false
                            else -> true
                        },
                        compact = effectiveSearchView != com.furflix.app.data.model.SearchResultView.LIST,
                        ratio = if (effectiveSearchView == com.furflix.app.data.model.SearchResultView.MASONRY) {
                            submission.thumbnailWidthOnHeightRatio
                        } else 0f,
                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                        onAuthorClick = { onNavigateToUser(it) }
                    )
                }

                val tagIndexMap = remember(
                    submissions,
                    paginationState.pageRanges,
                    paginationState.currentPage
                ) {
                    GalleryLayoutIndexMap.build(
                        submissions = submissions,
                        pageRanges = paginationState.pageRanges,
                        defaultPage = paginationState.currentPage,
                        headerOffset = 0
                    )
                }
                val tagCardWidthPx = rememberEstimatedCardWidthPx(
                    columnsPref = if (useTwitterSearch) 1 else when (effectiveSearchView) {
                        com.furflix.app.data.model.SearchResultView.COMPACT -> 0
                        com.furflix.app.data.model.SearchResultView.LARGE -> 2
                        else -> gridColumnsPref
                    },
                    isList = useTwitterSearch || effectiveSearchView == com.furflix.app.data.model.SearchResultView.LIST
                )
                val tagThumbCtx = remember(paginationState.contextKey, paginationState.currentPage) {
                    paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                        com.furflix.app.ui.components.GalleryThumbContext(it, paginationState.currentPage)
                    }
                }
                CompositionLocalProvider(
                    LocalEstimatedCardWidthPx provides tagCardWidthPx,
                    com.furflix.app.ui.components.LocalGalleryThumbContext provides tagThumbCtx
                ) {
                if (useTwitterSearch) {
                    val listState = rememberLazyListState()
                    LiveScrollSourceEffect(register = { source -> tagScrollSource.value = source }) {
                        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                    }
                    var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                    LaunchedEffect(paginationState.replaceEpoch) {
                        if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                            lastReplaceEpochInBranch = paginationState.replaceEpoch
                            listState.scrollToItem(0)
                        }
                    }
                    val timelineHandle = remember(listState) { lazyListHandle(listState) }
                    val timelineNodes = remember(submissions, tagIndexMap) {
                        buildTimelineNodes(submissions, indexMap = tagIndexMap)
                    }
                    ViewportStatsWarmEffect(
                        submissions = submissions,
                        handle = timelineHandle,
                        indexMap = tagIndexMap,
                        active = true,
                        onWarmVisibleIds = mainViewModel::warmVisibleStats
                    )
                    AutoAppendNextPageEffect(
                        enabled = autoAppendNextPage,
                        active = true,
                        state = paginationState,
                        handle = timelineHandle,
                        itemCount = submissions.size,
                        indexMap = tagIndexMap,
                        onAppendNextPage = { viewModel.appendNextPage() },
                        onPrependPrevPage = { viewModel.prependPrevPage() }
                    )
                    VisiblePageTrackerEffect(
                        handle = timelineHandle,
                        indexMap = tagIndexMap,
                        active = true,
                        onVisiblePageChanged = { viewModel.reportVisiblePage(it) }
                    )
                    GalleryScrollMemory(
                        galleryKey = "tag_$tag",
                        handle = timelineHandle,
                        nodes = timelineNodes,
                        page = paginationState.loadedStartPage,
                        submissions = submissions,
                        indexMap = tagIndexMap,
                        resetEpoch = scrollResetEpoch,
                        detailSourceKey = pageSource,
                        modifier = Modifier.fillMaxSize()
                    ) {
                    CompositionLocalProvider(
                        com.furflix.app.translate.ui.LocalTranslationScrolling provides listState.isScrollInProgress
                    ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp)
                    ) {
                        listItems(
                            items = tagIndexMap.entries,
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
                                                    com.furflix.app.data.selection.SelectionStore.toggle(pageSource, submission.id)
                                                } else {
                                                    onNavigateToPost(submission.id)
                                                }
                                            },
                                            stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                            selectionActive = selectionActive,
                                            isSelected = selectionActive && selection.ids.contains(submission.id),
                                            onLongClick = { com.furflix.app.data.selection.SelectionStore.toggle(pageSource, submission.id) },
                                            onAuthorClick = { onNavigateToUser(it) }
                                        )
                                    }
                                }
                            }
                        }
                        item(key = "page_footer", contentType = "footer") {
                            GalleryPageFooter(
                                state = paginationState,
                                onPrevPage = { viewModel.prevPage() },
                                onNextPage = { viewModel.nextPage() },
                                autoAppendEnabled = autoAppendNextPage,
                                onRetryAppend = { viewModel.appendNextPage() }
                            )
                        }
                    }
                    }
                    }
                } else {
                Crossfade(targetState = effectiveSearchView, animationSpec = tween(300), label = "tagViewMode") { mode ->
                    when (mode) {
                        com.furflix.app.data.model.SearchResultView.MASONRY -> {
                            val staggeredState = rememberLazyStaggeredGridState()
                            LiveScrollSourceEffect(register = { source -> tagScrollSource.value = source }) {
                                staggeredState.firstVisibleItemIndex to staggeredState.firstVisibleItemScrollOffset
                            }
                            var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                            LaunchedEffect(paginationState.replaceEpoch) {
                                if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                                    lastReplaceEpochInBranch = paginationState.replaceEpoch
                                    staggeredState.scrollToItem(0)
                                }
                            }
                            val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                            val timelineNodes = remember(submissions, tagIndexMap) {
                                buildTimelineNodes(submissions, indexMap = tagIndexMap)
                            }
                            ViewportStatsWarmEffect(
                                submissions = submissions,
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onWarmVisibleIds = mainViewModel::warmVisibleStats
                            )
                            AutoAppendNextPageEffect(
                                enabled = autoAppendNextPage,
                                active = true,
                                state = paginationState,
                                handle = timelineHandle,
                                itemCount = submissions.size,
                                indexMap = tagIndexMap,
                                onAppendNextPage = { viewModel.appendNextPage() },
                                onPrependPrevPage = { viewModel.prependPrevPage() }
                            )
                            VisiblePageTrackerEffect(
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onVisiblePageChanged = { viewModel.reportVisiblePage(it) }
                            )
                            GalleryScrollMemory(
                                galleryKey = "tag_$tag",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                page = paginationState.loadedStartPage,
                                submissions = submissions,
                                indexMap = tagIndexMap,
                                resetEpoch = scrollResetEpoch,
                                detailSourceKey = pageSource,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            CompositionLocalProvider(
                                com.furflix.app.translate.ui.LocalTranslationScrolling provides staggeredState.isScrollInProgress
                            ) {
                            LazyVerticalStaggeredGrid(
                                columns = masonryGridCells(gridColumnsPref),
                                state = staggeredState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 86.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalItemSpacing = 4.dp
                            ) {
                                staggeredItems(
                                    items = tagIndexMap.entries,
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
                                            val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                                paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                    com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                }
                                            }
                                            CompositionLocalProvider(
                                                com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                            ) {
                                                submissionCard(entry.submission, Modifier.animateItem())
                                            }
                                        }
                                    }
                                }
                                item(
                                    span = StaggeredGridItemSpan.FullLine,
                                    key = "page_footer",
                                    contentType = "footer"
                                ) {
                                    GalleryPageFooter(
                                        state = paginationState,
                                        onPrevPage = { viewModel.prevPage() },
                                        onNextPage = { viewModel.nextPage() },
                                        autoAppendEnabled = autoAppendNextPage,
                                        onRetryAppend = { viewModel.appendNextPage() }
                                    )
                                }
                            }
                            }
                            }
                        }
                        com.furflix.app.data.model.SearchResultView.LIST -> {
                            val listState = rememberLazyListState()
                            LiveScrollSourceEffect(register = { source -> tagScrollSource.value = source }) {
                                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                            }
                            var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                            LaunchedEffect(paginationState.replaceEpoch) {
                                if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                                    lastReplaceEpochInBranch = paginationState.replaceEpoch
                                    listState.scrollToItem(0)
                                }
                            }
                            val timelineHandle = remember(listState) { lazyListHandle(listState) }
                            val timelineNodes = remember(submissions, tagIndexMap) {
                                buildTimelineNodes(submissions, indexMap = tagIndexMap)
                            }
                            ViewportStatsWarmEffect(
                                submissions = submissions,
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onWarmVisibleIds = mainViewModel::warmVisibleStats
                            )
                            AutoAppendNextPageEffect(
                                enabled = autoAppendNextPage,
                                active = true,
                                state = paginationState,
                                handle = timelineHandle,
                                itemCount = submissions.size,
                                indexMap = tagIndexMap,
                                onAppendNextPage = { viewModel.appendNextPage() },
                                onPrependPrevPage = { viewModel.prependPrevPage() }
                            )
                            VisiblePageTrackerEffect(
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onVisiblePageChanged = { viewModel.reportVisiblePage(it) }
                            )
                            GalleryScrollMemory(
                                galleryKey = "tag_$tag",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                page = paginationState.loadedStartPage,
                                submissions = submissions,
                                indexMap = tagIndexMap,
                                resetEpoch = scrollResetEpoch,
                                detailSourceKey = pageSource,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            CompositionLocalProvider(
                                com.furflix.app.translate.ui.LocalTranslationScrolling provides listState.isScrollInProgress
                            ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 92.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                listItems(
                                    items = tagIndexMap.entries,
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
                                            val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                                paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                    com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                }
                                            }
                                            CompositionLocalProvider(
                                                com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                            ) {
                                                submissionCard(entry.submission, Modifier.animateItem())
                                            }
                                        }
                                    }
                                }
                                item(key = "page_footer", contentType = "footer") {
                                    GalleryPageFooter(
                                        state = paginationState,
                                        onPrevPage = { viewModel.prevPage() },
                                        onNextPage = { viewModel.nextPage() },
                                        autoAppendEnabled = autoAppendNextPage,
                                        onRetryAppend = { viewModel.appendNextPage() }
                                    )
                                }
                            }
                            }
                            }
                        }
                        else -> {
                            val gridState = rememberLazyGridState()
                            LiveScrollSourceEffect(register = { source -> tagScrollSource.value = source }) {
                                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                            }
                            var lastReplaceEpochInBranch by remember { mutableIntStateOf(paginationState.replaceEpoch) }
                            LaunchedEffect(paginationState.replaceEpoch) {
                                if (lastReplaceEpochInBranch != paginationState.replaceEpoch) {
                                    lastReplaceEpochInBranch = paginationState.replaceEpoch
                                    gridState.scrollToItem(0)
                                }
                            }
                            val timelineHandle = remember(gridState) { lazyGridHandle(gridState) }
                            val timelineNodes = remember(submissions, tagIndexMap) {
                                buildTimelineNodes(submissions, indexMap = tagIndexMap)
                            }
                            ViewportStatsWarmEffect(
                                submissions = submissions,
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onWarmVisibleIds = mainViewModel::warmVisibleStats
                            )
                            AutoAppendNextPageEffect(
                                enabled = autoAppendNextPage,
                                active = true,
                                state = paginationState,
                                handle = timelineHandle,
                                itemCount = submissions.size,
                                indexMap = tagIndexMap,
                                onAppendNextPage = { viewModel.appendNextPage() },
                                onPrependPrevPage = { viewModel.prependPrevPage() }
                            )
                            VisiblePageTrackerEffect(
                                handle = timelineHandle,
                                indexMap = tagIndexMap,
                                active = true,
                                onVisiblePageChanged = { viewModel.reportVisiblePage(it) }
                            )
                            GalleryScrollMemory(
                                galleryKey = "tag_$tag",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                page = paginationState.loadedStartPage,
                                submissions = submissions,
                                indexMap = tagIndexMap,
                                resetEpoch = scrollResetEpoch,
                                detailSourceKey = pageSource,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            CompositionLocalProvider(
                                com.furflix.app.translate.ui.LocalTranslationScrolling provides gridState.isScrollInProgress
                            ) {
                            LazyVerticalGrid(
                                modifier = Modifier.fillMaxSize(),
                                // 紧凑 = 自适应多列（160dp 下限），大图 = 固定 2 列
                                columns = if (mode == com.furflix.app.data.model.SearchResultView.LARGE) {
                                    GridCells.Fixed(2)
                                } else {
                                    galleryGridCells(0)
                                },
                                state = gridState,
                                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 86.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(
                                    items = tagIndexMap.entries,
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
                                            val itemThumbCtx = remember(paginationState.contextKey, entry.page) {
                                                paginationState.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                    com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                }
                                            }
                                            CompositionLocalProvider(
                                                com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                            ) {
                                                submissionCard(entry.submission, Modifier.animateItem())
                                            }
                                        }
                                    }
                                }
                                item(
                                    span = { GridItemSpan(maxLineSpan) },
                                    key = "page_footer",
                                    contentType = "footer"
                                ) {
                                    GalleryPageFooter(
                                        state = paginationState,
                                        onPrevPage = { viewModel.prevPage() },
                                        onNextPage = { viewModel.nextPage() },
                                        autoAppendEnabled = autoAppendNextPage,
                                        onRetryAppend = { viewModel.appendNextPage() }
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
}
}
