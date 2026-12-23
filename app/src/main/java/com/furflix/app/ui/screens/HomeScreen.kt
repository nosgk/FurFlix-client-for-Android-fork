package com.furflix.app.ui.screens

import androidx.compose.material3.MaterialTheme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.furflix.app.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import com.furflix.app.ui.components.AutoAppendNextPageEffect
import com.furflix.app.ui.components.BrowseRecommendationHeader
import com.furflix.app.ui.components.GalleryPageDivider
import com.furflix.app.ui.components.SubmissionCard
import com.furflix.app.ui.components.TwitterSubmissionCard
import com.furflix.app.ui.components.VisiblePageTrackerEffect
import com.furflix.app.ui.components.galleryGridCells
import com.furflix.app.ui.components.masonryGridCells
import com.furflix.app.ui.components.EmptyState
import com.furflix.app.ui.components.ImageLoaderFactory
import com.furflix.app.ui.components.LocalEstimatedCardWidthPx
import com.furflix.app.ui.components.LocalHideBottomBarLabels
import com.furflix.app.ui.components.LocalThumbnailQuality
import com.furflix.app.ui.components.applyFidelity
import com.furflix.app.ui.components.GlassmorphicBottomBar
import com.furflix.app.ui.components.rememberBarsVisibility
import com.furflix.app.ui.components.rememberEstimatedCardWidthPx
import com.furflix.app.ui.components.LiveScrollSourceEffect
import com.furflix.app.ui.components.GalleryScrollMemory
import com.furflix.app.ui.components.ViewportStatsWarmEffect
import com.furflix.app.ui.components.buildTimelineNodes
import com.furflix.app.ui.components.lazyGridHandle
import com.furflix.app.ui.components.lazyListHandle
import com.furflix.app.ui.components.lazyStaggeredHandle
import com.furflix.app.data.selection.SelectionStore
import com.furflix.app.data.download.DownloadManager
import com.furflix.app.ui.components.GlassBarTab
import com.furflix.app.ui.components.FurryTabIcons
import dev.chrisbanes.haze.HazeState
import com.furflix.app.ui.components.GalleryPageFooter
import com.furflix.app.ui.components.GalleryPaginationOverlay
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.PawPullIndicator
import com.furflix.app.ui.components.rememberThumbnailWarmingSpec
import com.furflix.app.ui.glass.LiquidGlassAmbientBackground
import com.furflix.app.ui.glass.LiquidGlassTopEdgeScrim
import com.furflix.app.ui.glass.LocalGlassBackdrop
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.glass.liquidGlass
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalView

import com.furflix.app.ui.theme.*
import com.furflix.app.viewmodel.MainViewModel
import com.furflix.app.data.FA_CATEGORIES
import com.furflix.app.data.FA_ART_TYPES
import com.furflix.app.data.FA_GENDER_OPTIONS
import com.furflix.app.data.model.BrowseFeedMode
import com.furflix.app.data.model.GalleryFeedEntry
import com.furflix.app.data.model.GalleryLayoutIndexMap
import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.GalleryStyleTarget
import com.furflix.app.data.model.GalleryViewMode
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.addTagToken
import com.furflix.app.data.model.toggleTagExclusion
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.repository.FurRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToPost: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    /** 带页内 tab 的用户直达（如粘贴 /favorites/{user}/ 时直接落收藏 tab）。 */
    onOpenUserTab: (String, String) -> Unit = { username, _ -> onNavigateToUser(username) },
    onNavigateToSettings: () -> Unit,
    onNavigateToDownloads: () -> Unit,
    onNavigateToFavoritesPost: (String) -> Unit = onNavigateToPost,
    onOpenCollectedFavorites: (String) -> Unit = {},
    viewModel: MainViewModel = viewModel(),
    watchlistViewModel: com.furflix.app.viewmodel.WatchlistViewModel = viewModel()
) {
    val browseSubmissions by viewModel.browseSubmissions.collectAsState()
    val latestSubmissions by viewModel.latestSubmissions.collectAsState()
    val searchSubmissions by viewModel.searchSubmissions.collectAsState()
    val cardStats by viewModel.cardStats.collectAsState()
    val currentSearchQuery by viewModel.searchQuery.collectAsState()
    val browseLoading by viewModel.browseLoading.collectAsState()
    val latestLoading by viewModel.latestLoading.collectAsState()
    val searchLoading by viewModel.searchLoading.collectAsState()
    val isLoadingMore by viewModel.isLoadingMore.collectAsState()
    val browseErrorMessage by viewModel.browseErrorMessage.collectAsState()
    val latestErrorMessage by viewModel.latestErrorMessage.collectAsState()
    val searchErrorMessage by viewModel.searchErrorMessage.collectAsState()
    val personalizedRecEnabled by viewModel.personalizedRecommendationsEnabled.collectAsState()
    val browseFeedMode by viewModel.browseFeedMode.collectAsState()
    val recommendationStatus by viewModel.recommendationStatus.collectAsState()
    val isLoggedIn by viewModel.isLoggedIn.collectAsState()
    val nsfwEnabled by viewModel.nsfwEnabled.collectAsState()

    val selectedTab by viewModel.selectedTab.collectAsState()
    val hasSearched by viewModel.hasSearched.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val searchPresets by viewModel.searchPresets.collectAsState()
    val browsePagination by viewModel.browsePagination.collectAsState()
    val latestPagination by viewModel.latestPagination.collectAsState()
    val searchPagination by viewModel.searchPagination.collectAsState()
    val favoritesPagination by watchlistViewModel.favoritesPagination.collectAsState()
    val favoritesList by watchlistViewModel.favoritesList.collectAsState()
    // 收藏夹页(page 3)的下拉刷新走 WatchlistViewModel,复位条件要一并看它的加载态
    val watchlistIsLoading by watchlistViewModel.isLoading.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    // Resolve tab labels as plain strings first — stringResource() is @Composable,
    // so it must not be called inside `remember { ... }`.
    val tabBrowse = stringResource(R.string.nav_tab_browse)
    val tabSearch = stringResource(R.string.nav_tab_search)
    val tabProfile = stringResource(R.string.nav_tab_profile)

    val hazeState = remember { HazeState() }
    val bottomBarItems = remember(tabBrowse, tabSearch, tabProfile) {
        listOf(
            GlassBarTab(tabBrowse, FurryTabIcons.PawOutline, TabBrowseAccent),
            GlassBarTab(tabSearch, FurryTabIcons.SharkSearch, TabSearchAccent),
            GlassBarTab(tabProfile, FurryTabIcons.MuzzleProfile, TabProfileAccent)
        )
    }

    // View options：读冷启动已预热的热流 StateFlow，避免详情页返回首帧落回 GRID 重建列表状态
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val persistedViewMode by repository.viewModeState.collectAsState()
    val galleryStyleConfig by repository.galleryStyleConfigState.collectAsState()
    val gridColumnsPref by repository.gridColumnsState.collectAsState()
    val browseResetEpoch by viewModel.browseResetEpoch.collectAsState()
    val latestResetEpoch by viewModel.latestResetEpoch.collectAsState()
    val searchResetEpoch by viewModel.searchResetEpoch.collectAsState()
    val recommendationTypeFilters by viewModel.recommendationTypeFilters.collectAsState()
    val recommendationDateRange by viewModel.recommendationDateRange.collectAsState()
    // 预取用的自适应列数估算；卡片自己还会按实测宽度协商，这里只是把该暖的档位暖对
    val estimatedMasonryLanes = if (gridColumnsPref <= 0) {
        (LocalConfiguration.current.screenWidthDp / 160).coerceIn(2, 5)
    } else gridColumnsPref
    // 乐观覆盖：DataStore 落盘→回流的延迟会让切换晚一拍才重绘；先本地生效，
    // 持久化值回流后对齐（与 Downloads 页 isGrid 开关的本地先行做法一致）
    var pendingViewMode by remember { mutableStateOf<GalleryViewMode?>(null) }
    val viewMode = pendingViewMode ?: persistedViewMode
    LaunchedEffect(persistedViewMode) {
        if (pendingViewMode == persistedViewMode) pendingViewMode = null
    }

    // 搜索结果视图（紧凑/瀑布流/大图/列表）：搜索页独立偏好，乐观覆盖同 viewMode
    val persistedSearchView by repository.searchViewModeState.collectAsState()
    var pendingSearchView by remember { mutableStateOf<com.furflix.app.data.model.SearchResultView?>(null) }
    val searchView = pendingSearchView ?: persistedSearchView
    LaunchedEffect(persistedSearchView) {
        if (pendingSearchView == persistedSearchView) pendingSearchView = null
    }

    // 缩略图标题开关（'T' 图标）为全局偏好：“我的”页收藏/历史栏目同源生效；
    // 乐观覆盖先行生效，DataStore 回流后对齐（与 viewMode 开关同一做法）
    val persistedShowTitles by repository.cardTitlesState.collectAsState()
    var pendingShowTitles by remember { mutableStateOf<Boolean?>(null) }
    val showTitles = pendingShowTitles ?: persistedShowTitles
    LaunchedEffect(persistedShowTitles) {
        if (pendingShowTitles == persistedShowTitles) pendingShowTitles = null
    }
    // 画廊自动衔接下一页开关（顶栏标题旁按钮，乐观覆盖避免闪烁）
    val persistedAutoAppend by repository.autoAppendNextPageState.collectAsState()
    var pendingAutoAppend by remember { mutableStateOf<Boolean?>(null) }
    val autoAppendNextPage = pendingAutoAppend ?: persistedAutoAppend
    LaunchedEffect(persistedAutoAppend) {
        if (pendingAutoAppend == persistedAutoAppend) pendingAutoAppend = null
    }
    val preloadPageCount by repository.preloadPageCountFlow.collectAsState(
        initial = GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES
    )
    val pagerCollapsed by repository.galleryPagerCollapsedFlow.collectAsState(initial = false)
    val pagerOffsetDp by repository.galleryPagerOffsetFlow.collectAsState(initial = -12f to 68f)
    var profileFavoritesActive by remember { mutableStateOf(true) }
    val homeWarmingSpec = rememberThumbnailWarmingSpec(
        columnsPref = gridColumnsPref,
        compact = viewMode != GalleryViewMode.LIST,
        useAspectRatio = viewMode == GalleryViewMode.MASONRY,
        isList = viewMode == GalleryViewMode.LIST
    )
    LaunchedEffect(homeWarmingSpec) {
        viewModel.updateWarmingSpec(MainViewModel.TAB_BROWSE, homeWarmingSpec)
    }
    val searchWarmingSpec = rememberThumbnailWarmingSpec(
        columnsPref = when (searchView) {
            com.furflix.app.data.model.SearchResultView.COMPACT -> 0
            com.furflix.app.data.model.SearchResultView.LARGE -> 2
            else -> gridColumnsPref
        },
        compact = searchView != com.furflix.app.data.model.SearchResultView.LIST,
        useAspectRatio = searchView == com.furflix.app.data.model.SearchResultView.MASONRY,
        isList = searchView == com.furflix.app.data.model.SearchResultView.LIST
    )
    LaunchedEffect(searchWarmingSpec) {
        viewModel.updateWarmingSpec(MainViewModel.TAB_SEARCH, searchWarmingSpec)
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.cancelAllGalleryPreloads() }
    }

    LaunchedEffect(Unit) {
        viewModel.tryAutoLogin()
    }

    var backPressedTime by remember { mutableLongStateOf(0L) }
    val activity = context as? android.app.Activity
    val exitToastText = stringResource(R.string.exit_press_back_again)
    // lint LocalContextGetResourceValueCall：资源值在组合层先解析成值，回调只捕获结果
    val historyRemovedTemplate = stringResource(R.string.toast_history_removed)
    val predictiveBackEnabled = com.furflix.app.ui.theme.LocalPredictiveBackEnabled.current
    // 开启预测性返回时放行根页面返回给系统，以便触发 Android 14+ 预测性返回桌面动画；
    // 关闭预测性返回时恢复传统的“再按一次退出”防误触拦截。
    androidx.activity.compose.BackHandler(enabled = !predictiveBackEnabled) {
        if (System.currentTimeMillis() - backPressedTime < 2000) {
            activity?.finish()
        } else {
            backPressedTime = System.currentTimeMillis()
            android.widget.Toast.makeText(context, exitToastText, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // Page index → scroll-to-top action; re-registered by whichever list
    // container (grid or staggered grid) currently owns the page.
    val scrollers = remember { mutableMapOf<Int, suspend () -> Unit>() }
    // 各 tab 当前列表的滚动位置源，供顶底栏显隐判定；值可为 null = 当前 tab 无存活列表
    //
    // 必须是**快照状态表**：rememberBarsVisibility 内部用 snapshotFlow { provider() }
    // 求值，provider 读的就是这张表。普通 MutableMap 不是可观察状态——首访时列表
    // 还没组合（先出骨架屏），首次求值为 null 后 flow 永不再算，顶底栏于是永不隐藏，
    // 只有"开一个作品再退回来"（此时数据已在内存、列表首帧即组合）才正常。
    // 换成 SnapshotStateMap 后，列表容器注册的那一刻 flow 就会重估。
    val scrollSources = remember { mutableStateMapOf<Int, (() -> Pair<Int, Int>?)?>() }

        fun registerScrollSource(tab: Int, source: (() -> Pair<Int, Int>?)?) {
            if (source == null) scrollSources.remove(tab) else scrollSources[tab] = source
        }

    val autoHideBars by repository.hideBarsOnScrollFlow.collectAsState(initial = true)
    val barsVisibility = rememberBarsVisibility(Triple(selectedTab, viewMode, browseFeedMode)) {
        scrollSources[selectedTab]?.invoke()
    }
    val barsVisible = !autoHideBars || barsVisibility.visible

    // 多选批量（浏览[猜你喜欢/关注/最新发布]/搜索）
    val selection by com.furflix.app.data.selection.SelectionStore.state.collectAsState()
    val currentSource = when (selectedTab) {
        MainViewModel.TAB_BROWSE -> if (browseFeedMode == BrowseFeedMode.FOLLOWING) "latest" else "browse"
        MainViewModel.TAB_SEARCH -> "search"
        else -> "profile"
    }
    val selectionActive = selection.active && selection.source == currentSource
    var profileScrollToTopTrigger by remember { mutableIntStateOf(0) }

    val focusManager = LocalFocusManager.current
    val glassConfig = LocalLiquidGlassConfig.current
    val glassEnabled = glassConfig.enabled
    val themeAccent = MaterialTheme.colorScheme.primary
    val wallpaperRenderKey = com.furflix.app.ui.theme.LocalThemeWallpaperState.current.renderKey
    val ambientBackdrop = rememberLayerBackdrop(
        staticKey = listOf(glassConfig.ambientBackdrop, glassConfig.tint, themeAccent, wallpaperRenderKey)
    )
    val pageBackdrop = rememberLayerBackdrop()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topBarClearance = if (glassEnabled) statusBarTop + 68.dp else 0.dp

    val topBarContent: @Composable (Backdrop?) -> Unit = { barBackdrop ->
        val topBarShown = barsVisible || selectionActive
        val renderTopBar: @Composable () -> Unit = {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (glassEnabled) {
                    LiquidGlassTopEdgeScrim()
                }
                HazeTopAppBar(
                    title = {
                        if (selectionActive) {
                            Text(
                                text = stringResource(R.string.selection_mode_n, selection.ids.size),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            val screenWidthDp = LocalConfiguration.current.screenWidthDp
                            val autoAppendOnToast = stringResource(R.string.toast_auto_append_on)
                            val autoAppendOffToast = stringResource(R.string.toast_auto_append_off)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "FurFlix",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                AutoAppendToggleChip(
                                    enabled = autoAppendNextPage,
                                    showLabel = screenWidthDp >= 400,
                                    onToggle = {
                                        val next = !autoAppendNextPage
                                        pendingAutoAppend = next
                                        coroutineScope.launch { repository.saveAutoAppendNextPage(next) }
                                        android.widget.Toast.makeText(
                                            context,
                                            if (next) autoAppendOnToast else autoAppendOffToast,
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        }
                    },
                    hazeState = hazeState,
                    backdrop = barBackdrop,
                    actions = {
                        if (selectionActive) {
                            val batchQueuedText = stringResource(R.string.toast_batch_download_queued, selection.ids.size)
                            IconButton(onClick = {
                                val ids = when (selectedTab) {
                                    MainViewModel.TAB_BROWSE -> if (browseFeedMode == BrowseFeedMode.FOLLOWING) {
                                        viewModel.latestSubmissions.value
                                    } else {
                                        viewModel.browseSubmissions.value
                                    }
                                    else -> viewModel.searchSubmissions.value
                                }.map { it.id }
                                SelectionStore.selectAll(currentSource, ids)
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.DoneAll, contentDescription = stringResource(R.string.action_select_all), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { viewModel.batchFavorite(selection.ids.toList()) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Favorite, contentDescription = stringResource(R.string.action_batch_favorite), tint = Color(0xFFFF007F), modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = {
                                selection.ids.forEach { DownloadManager.enqueueDownload(context, it) }
                                android.widget.Toast.makeText(context, batchQueuedText, android.widget.Toast.LENGTH_SHORT).show()
                                SelectionStore.exit()
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.action_batch_download), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { SelectionStore.exit() }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                        } else {
                            IconButton(onClick = onNavigateToDownloads, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.nav_tab_downloads), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            // NSFW toggle pill
                            NsfwTogglePill(
                                nsfwEnabled = nsfwEnabled,
                                onToggle = {
                                    viewModel.toggleNsfw()
                                    coroutineScope.launch {
                                        try {
                                            scrollers[selectedTab]?.invoke()
                                        } catch (_: Exception) {
                                            // S-003:滚动/布局类取消异常,无用户可见后果,
                                            // 按 ADR-0006 归为可忽略场景(不做静默吞掉的黑箱)。
                                        }
                                    }
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            )

                            // Gallery layout: grid → masonry → list
                            // 搜索 tab 不显示：搜索页自有的 InlineFiltersRow 视图切换与其重复，
                            // 双顶栏同现"两套画廊视图选项"即由此而来
                            if (selectedTab != MainViewModel.TAB_SEARCH) {
                                IconButton(
                                    onClick = {
                                        val next = when (viewMode) {
                                            GalleryViewMode.GRID -> GalleryViewMode.MASONRY
                                            GalleryViewMode.MASONRY -> GalleryViewMode.LIST
                                            GalleryViewMode.LIST -> GalleryViewMode.GRID
                                        }
                                        pendingViewMode = next
                                        coroutineScope.launch {
                                            repository.saveViewMode(next)
                                        }
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = when (viewMode) {
                                            GalleryViewMode.GRID -> Icons.Default.GridView
                                            GalleryViewMode.MASONRY -> Icons.Default.Dashboard
                                            GalleryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                        },
                                        contentDescription = stringResource(R.string.cd_toggle_view_mode),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Show titles toggle
                            // 刻意放在"非搜索 tab"判断之外：搜索结果页同样要能切卡片标题
                            // （此前被包在视图切换的 if 里，搜索 tab 顶栏因此没有 'T'）
                            IconButton(onClick = {
                                pendingShowTitles = !showTitles
                                coroutineScope.launch { repository.saveCardTitles(!showTitles) }
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Title,
                                    contentDescription = stringResource(R.string.cd_toggle_titles),
                                    tint = if (showTitles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            // Settings
                            IconButton(onClick = onNavigateToSettings, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.cd_settings),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                )
            }
        }
        if (glassEnabled) {
            val topBarProgress by animateFloatAsState(
                targetValue = if (topBarShown) 1f else 0f,
                animationSpec = tween(220),
                label = "glassTopBarProgress"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = topBarProgress
                        translationY = -size.height * (1f - topBarProgress)
                    }
            ) {
                renderTopBar()
            }
        } else {
            AnimatedVisibility(
                visible = topBarShown,
                enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { -it },
                exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it }
            ) {
                renderTopBar()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = com.furflix.app.ui.theme.appScreenContainerColor(),
        contentWindowInsets = if (glassEnabled) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        modifier = Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = {
                focusManager.clearFocus()
            })
        },
        topBar = {
            if (!glassEnabled) {
                topBarContent(null)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val pagerState = rememberPagerState(
                initialPage = selectedTab.coerceIn(0, 2),
                pageCount = { 3 }
            )

            val loadedTabs = remember { mutableSetOf<Int>() }

            // Sync: user swipe → update selectedTab（已有数据则不重刷，详情页返回绝不重载）
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { page ->
                        if (page != selectedTab) {
                            viewModel.setSelectedTab(page)
                            if (page !in loadedTabs) {
                                if (page == MainViewModel.TAB_BROWSE) {
                                    if (browseFeedMode == BrowseFeedMode.FOLLOWING) {
                                        if (viewModel.latestSubmissions.value.isEmpty()) {
                                            viewModel.loadLatest(allowCacheRestore = true)
                                        }
                                    } else if (viewModel.browseSubmissions.value.isEmpty()) {
                                        viewModel.loadBrowse(allowCacheRestore = true)
                                    }
                                }
                                loadedTabs.add(page)
                            }
                        }
                    }
            }

            // Sync: selectedTab change → scroll pager
            LaunchedEffect(selectedTab) {
                val safeTarget = selectedTab.coerceIn(0, 2)
                if (safeTarget != pagerState.currentPage) {
                    pagerState.scrollToPage(safeTarget)
                }
            }

            // Silky jelly-elastic pull-to-refresh (shared physics with PawPullRefreshBox)
            var isRefreshing by remember { mutableStateOf(false) }
            val activeTabLoading = when (pagerState.currentPage) {
                MainViewModel.TAB_BROWSE -> if (browseFeedMode == BrowseFeedMode.FOLLOWING) latestLoading else browseLoading
                MainViewModel.TAB_SEARCH -> searchLoading
                else -> watchlistIsLoading
            }
            LaunchedEffect(activeTabLoading, isRefreshing) {
                if (!activeTabLoading && isRefreshing) {
                    isRefreshing = false
                }
            }
            val activeContinuousHasPrevPages = autoAppendNextPage && when (pagerState.currentPage) {
                MainViewModel.TAB_BROWSE -> {
                    val activePag = if (browseFeedMode == BrowseFeedMode.FOLLOWING) latestPagination else browsePagination
                    activePag.loadedStartPage > 1
                }
                MainViewModel.TAB_SEARCH -> searchPagination.loadedStartPage > 1
                else -> false
            }
            val homePullState = com.furflix.app.ui.components.rememberJellyPullRefreshState(
                isRefreshing = isRefreshing,
                // 「我的」页(page 2)有自己的 PawPullRefreshBox：外层不再参与，避免双重爪印；
                // 连页模式下若前面仍有更早页未补齐到第 1 页，关闭下拉刷新以便向上连续回翻。
                enabled = pagerState.currentPage != MainViewModel.TAB_PROFILE && !activeContinuousHasPrevPages,
                onRefresh = {
                    isRefreshing = true
                    when (pagerState.currentPage) {
                        MainViewModel.TAB_BROWSE -> viewModel.loadBrowse()
                        MainViewModel.TAB_SEARCH -> viewModel.loadSearch(currentSearchQuery)
                    }
                }
            )
            val contentTranslationY = homePullState.contentOffsetPx
            val nestedScrollConnection = homePullState.nestedScrollConnection

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (glassEnabled) Modifier.layerBackdrop(pageBackdrop) else Modifier)
                    .nestedScroll(nestedScrollConnection)
            ) {
                if (glassEnabled) {
                    LiquidGlassAmbientBackground(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(ambientBackdrop)
                    )
                }
                CompositionLocalProvider(LocalGlassBackdrop provides (if (glassEnabled) ambientBackdrop else LocalGlassBackdrop.current)) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .conditionalHazeSource(hazeState, glassEnabled)
                        // 下拉时内容整体下移(橡皮筋),松手 spring 回弹;
                        // graphicsLayer 只改绘制位置,不影响命中测试与 Pager 滑动
                        .graphicsLayer { translationY = contentTranslationY },
                    beyondViewportPageCount = 0
            ) { page ->
                val pageSource = when (page) {
                    MainViewModel.TAB_BROWSE -> if (browseFeedMode == BrowseFeedMode.FOLLOWING) "latest" else "browse"
                    MainViewModel.TAB_SEARCH -> "search"
                    else -> "profile"
                }
                val pageSelectionActive = selectionActive && selection.source == pageSource
                when (page) {
                    MainViewModel.TAB_BROWSE -> {
                        val isFollowingMode = browseFeedMode == BrowseFeedMode.FOLLOWING
                        val isList = viewMode == GalleryViewMode.LIST
                        val gridPadding = if (isList) 12.dp else 6.dp
                        val itemSpacing = if (isList) 12.dp else 4.dp
                        val compact = !isList
                        val bottomBarClearance = 120.dp + if (glassEnabled) navBarBottom else 0.dp
                        val submissions = if (isFollowingMode) latestSubmissions else browseSubmissions
                        val pagePagination = if (isFollowingMode) latestPagination else browsePagination
                        val tabIsLoading = if (isFollowingMode) latestLoading else browseLoading
                        val tabErrorMessage = if (isFollowingMode) latestErrorMessage else browseErrorMessage
                        val browseRestored by viewModel.browseRestoredFromCache.collectAsState()
                        val latestRestored by viewModel.latestRestoredFromCache.collectAsState()
                        val tabRestoredFromCache = if (isFollowingMode) latestRestored else browseRestored
                        val showBrowseRecHeader = true
                        val isForYouMode = browseFeedMode == BrowseFeedMode.FOR_YOU
                        val headerOffset = 1
                        val headerClearance = if (isForYouMode) 94.dp else 54.dp
                        val galleryKey = when (browseFeedMode) {
                            BrowseFeedMode.FOR_YOU -> "home_browse_for_you"
                            BrowseFeedMode.FOLLOWING -> "home_latest"
                            BrowseFeedMode.ALL -> "home_browse"
                        }
                        val tabResetEpoch = if (isFollowingMode) latestResetEpoch else browseResetEpoch

                        Box(modifier = Modifier.fillMaxSize()) {
                        if (isFollowingMode && !isLoggedIn) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                BrowseRecommendationHeader(
                                    mode = browseFeedMode,
                                    status = recommendationStatus,
                                    isLoading = tabIsLoading,
                                    restoredFromCache = false,
                                    onModeChange = viewModel::setBrowseFeedMode,
                                    onRefresh = { viewModel.loadBrowse() },
                                    selectedTypes = recommendationTypeFilters,
                                    onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                    dateRange = recommendationDateRange,
                                    onDateRangeChange = viewModel::setRecommendationDateRange,
                                    modifier = Modifier.padding(
                                        start = gridPadding,
                                        end = gridPadding,
                                        top = gridPadding + topBarClearance
                                    )
                                )
                                LoginContent(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding = PaddingValues(bottom = bottomBarClearance),
                                    onLoginSuccess = { viewModel.loadLatest() },
                                    viewModel = viewModel
                                )
                            }
                        } else if (tabIsLoading && submissions.isEmpty()) {
                            // 首屏骨架：与目标网格同构占位，加载完成零跳动
                            Box(modifier = Modifier.fillMaxSize()) {
                                com.furflix.app.ui.components.GallerySkeletonPlaceholder(
                                    viewMode = viewMode,
                                    gridColumnsPref = gridColumnsPref,
                                    modifier = Modifier.fillMaxSize(),
                                    extraPadding = PaddingValues(
                                        top = topBarClearance + headerClearance,
                                        bottom = bottomBarClearance
                                    )
                                )
                                if (showBrowseRecHeader) {
                                    BrowseRecommendationHeader(
                                        mode = browseFeedMode,
                                        status = recommendationStatus,
                                        isLoading = tabIsLoading,
                                        restoredFromCache = false,
                                        onModeChange = viewModel::setBrowseFeedMode,
                                        onRefresh = { viewModel.loadBrowse() },
                                        selectedTypes = recommendationTypeFilters,
                                        onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                        dateRange = recommendationDateRange,
                                        onDateRangeChange = viewModel::setRecommendationDateRange,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(
                                                start = gridPadding,
                                                end = gridPadding,
                                                top = gridPadding + topBarClearance
                                            )
                                    )
                                }
                                if (!isLoggedIn) {
                                    Text(
                                        text = stringResource(R.string.home_not_logged_in),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = bottomBarClearance + 12.dp)
                                    )
                                }
                            }
                        } else if (tabErrorMessage != null && submissions.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (showBrowseRecHeader) {
                                    BrowseRecommendationHeader(
                                        mode = browseFeedMode,
                                        status = recommendationStatus,
                                        isLoading = tabIsLoading,
                                        restoredFromCache = false,
                                        onModeChange = viewModel::setBrowseFeedMode,
                                        onRefresh = { viewModel.loadBrowse() },
                                        selectedTypes = recommendationTypeFilters,
                                        onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                        dateRange = recommendationDateRange,
                                        onDateRangeChange = viewModel::setRecommendationDateRange,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(
                                                start = gridPadding,
                                                end = gridPadding,
                                                top = gridPadding + topBarClearance
                                            )
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(
                                        top = topBarClearance + headerClearance,
                                        bottom = bottomBarClearance
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(64.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = tabErrorMessage,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 32.dp)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Button(
                                        onClick = {
                                            viewModel.clearError()
                                            viewModel.loadBrowse()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text(stringResource(R.string.action_retry))
                                    }
                                }
                            }
                        } else if (submissions.isEmpty() && !tabIsLoading) {
                            // 空数据且非加载中:给显式的空态与重试入口。此前这里直接
                            // 渲染空网格,抓取层失败被吞成空列表后用户只看到白屏,
                            // 找不到任何可点的恢复手段(上游 1.7beta 点子,适配我方结构)。
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (showBrowseRecHeader) {
                                    BrowseRecommendationHeader(
                                        mode = browseFeedMode,
                                        status = recommendationStatus,
                                        isLoading = tabIsLoading,
                                        restoredFromCache = false,
                                        onModeChange = viewModel::setBrowseFeedMode,
                                        onRefresh = { viewModel.loadBrowse() },
                                        selectedTypes = recommendationTypeFilters,
                                        onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                        dateRange = recommendationDateRange,
                                        onDateRangeChange = viewModel::setRecommendationDateRange,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(
                                                start = gridPadding,
                                                end = gridPadding,
                                                top = gridPadding + topBarClearance
                                            )
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(
                                        top = topBarClearance + headerClearance,
                                        bottom = bottomBarClearance
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.CloudOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(56.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = stringResource(R.string.home_empty_feed),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 32.dp)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Button(
                                        onClick = {
                                            viewModel.loadBrowse()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text(stringResource(R.string.action_retry))
                                    }
                                }
                            }
                        } else {
                            val browseStyleTarget = when (browseFeedMode) {
                                BrowseFeedMode.FOR_YOU -> GalleryStyleTarget.BROWSE_FOR_YOU
                                BrowseFeedMode.FOLLOWING -> GalleryStyleTarget.BROWSE_FOLLOWING
                                BrowseFeedMode.ALL -> GalleryStyleTarget.BROWSE_LATEST
                            }
                            val useTwitterBrowse = galleryStyleConfig.isTwitterFor(browseStyleTarget)
                            val browseIndexMap = remember(
                                submissions,
                                pagePagination.pageRanges,
                                pagePagination.currentPage,
                                headerOffset
                            ) {
                                GalleryLayoutIndexMap.build(
                                    submissions = submissions,
                                    pageRanges = pagePagination.pageRanges,
                                    defaultPage = pagePagination.currentPage,
                                    headerOffset = headerOffset
                                )
                            }
                            if (useTwitterBrowse) {
                                val twitterListState = rememberLazyListState()
                                var lastReplaceEpochInBranch by remember(page) { mutableIntStateOf(pagePagination.replaceEpoch) }
                                LaunchedEffect(pagePagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != pagePagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = pagePagination.replaceEpoch
                                        twitterListState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                                    scrollers[page] = { twitterListState.animateScrollToItem(0) }
                                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(page, source) }) {
                                    twitterListState.firstVisibleItemIndex to twitterListState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(page) } }
                                val timelineHandle = remember(twitterListState) { lazyListHandle(twitterListState) }
                                val timelineNodes = remember(submissions, browseIndexMap) {
                                    buildTimelineNodes(submissions, indexOffset = headerOffset, indexMap = browseIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = 1, isList = true)
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == page),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides twitterListState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = galleryKey,
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = pagePagination.loadedStartPage,
                                    submissions = submissions,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    resetEpoch = tabResetEpoch,
                                    detailSourceKey = if (isFollowingMode) "main_tab_following" else "main_tab_browse",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyColumn(
                                    state = twitterListState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        top = gridPadding + topBarClearance,
                                        bottom = gridPadding + bottomBarClearance
                                    )
                                ) {
                                    if (showBrowseRecHeader) {
                                        item(
                                            key = "browse_rec_header",
                                            contentType = "header"
                                        ) {
                                            BrowseRecommendationHeader(
                                                mode = browseFeedMode,
                                                status = recommendationStatus,
                                                isLoading = tabIsLoading,
                                                restoredFromCache = tabRestoredFromCache,
                                                onModeChange = viewModel::setBrowseFeedMode,
                                                onRefresh = { viewModel.loadBrowse() },
                                                selectedTypes = recommendationTypeFilters,
                                                onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                                dateRange = recommendationDateRange,
                                                onDateRangeChange = viewModel::setRecommendationDateRange,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    lazyItems(
                                        items = browseIndexMap.entries,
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
                                                val itemThumbCtx = remember(pagePagination.contextKey, entry.page) {
                                                    pagePagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    TwitterSubmissionCard(
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        onAuthorClick = { onNavigateToUser(it) },
                                                        onFavoriteClick = { viewModel.toggleFavorite(submission.id) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    item(
                                        key = "page_footer",
                                        contentType = "footer"
                                    ) {
                                        GalleryPageFooter(
                                            state = pagePagination,
                                            onPrevPage = { viewModel.prevPageForTab(page) },
                                            onNextPage = { viewModel.nextPageForTab(page) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(page) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == page),
                                    state = pagePagination,
                                    handle = timelineHandle,
                                    itemCount = submissions.size,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(page) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(page) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(page, it) }
                                )
                                BrowseImpressionEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    sessionKey = browseResetEpoch,
                                    active = (selectedTab == 0 && isForYouMode),
                                    onImpressions = viewModel::recordBrowseImpressions
                                )
                            } else if (viewMode == GalleryViewMode.MASONRY) {
                                val staggeredState = rememberLazyStaggeredGridState()
                                var lastReplaceEpochInBranch by remember(page) { mutableIntStateOf(pagePagination.replaceEpoch) }
                                LaunchedEffect(pagePagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != pagePagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = pagePagination.replaceEpoch
                                        staggeredState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                    scrollers[page] = { staggeredState.animateScrollToItem(0) }
                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(page, source) }) {
                                    staggeredState.firstVisibleItemIndex to staggeredState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(page) } }
                                val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                                val timelineNodes = remember(submissions, browseIndexMap) {
                                    buildTimelineNodes(submissions, indexOffset = headerOffset, indexMap = browseIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = gridColumnsPref, isList = isList)
                                val pageThumbCtx = remember(pagePagination.contextKey, pagePagination.currentPage) {
                                    pagePagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                        com.furflix.app.ui.components.GalleryThumbContext(it, pagePagination.currentPage)
                                    }
                                }
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides pageThumbCtx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == page),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides staggeredState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = galleryKey,
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = pagePagination.loadedStartPage,
                                    submissions = submissions,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    resetEpoch = tabResetEpoch,
                                    detailSourceKey = if (isFollowingMode) "main_tab_following" else "main_tab_browse",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyVerticalStaggeredGrid(
                                    columns = masonryGridCells(gridColumnsPref),
                                    state = staggeredState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = gridPadding,
                                        end = gridPadding,
                                        top = gridPadding + topBarClearance,
                                        bottom = gridPadding + bottomBarClearance
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                                    verticalItemSpacing = itemSpacing
                                ) {
                                    if (showBrowseRecHeader) {
                                        item(
                                            span = StaggeredGridItemSpan.FullLine,
                                            key = "browse_rec_header",
                                            contentType = "header"
                                        ) {
                                            BrowseRecommendationHeader(
                                                mode = browseFeedMode,
                                                status = recommendationStatus,
                                                isLoading = tabIsLoading,
                                                restoredFromCache = tabRestoredFromCache,
                                                onModeChange = viewModel::setBrowseFeedMode,
                                                onRefresh = { viewModel.loadBrowse() },
                                                selectedTypes = recommendationTypeFilters,
                                                onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                                dateRange = recommendationDateRange,
                                                onDateRangeChange = viewModel::setRecommendationDateRange
                                            )
                                        }
                                    }
                                    staggeredItems(
                                        items = browseIndexMap.entries,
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
                                                val itemThumbCtx = remember(pagePagination.contextKey, entry.page) {
                                                    pagePagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    SubmissionCard(
                                                        // 刷新整表替换时不做位移动画:key=id 稳定,animateItem 会把
                                                        // 新列表插入头部造成的全体位移放大成"缩略图乱动"
                                                        modifier = Modifier,
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        showTitle = showTitles,
                                                        compact = compact,
                                                        ratio = submission.thumbnailWidthOnHeightRatio,
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        onAuthorClick = { onNavigateToUser(it) }
                                                    )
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
                                            state = pagePagination,
                                            onPrevPage = { viewModel.prevPageForTab(page) },
                                            onNextPage = { viewModel.nextPageForTab(page) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(page) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == page),
                                    state = pagePagination,
                                    handle = timelineHandle,
                                    itemCount = submissions.size,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(page) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(page) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(page, it) }
                                )
                                BrowseImpressionEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    sessionKey = browseResetEpoch,
                                    active = (selectedTab == 0 && isForYouMode),
                                    onImpressions = viewModel::recordBrowseImpressions
                                )
                                MasonryPrefetchEffect(
                                    submissions = submissions,
                                    gridState = staggeredState,
                                    active = selectedTab == page,
                                    laneCount = estimatedMasonryLanes,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap
                                )
                            } else {
                                val gridState = rememberLazyGridState()
                                var lastReplaceEpochInBranch by remember(page) { mutableIntStateOf(pagePagination.replaceEpoch) }
                                LaunchedEffect(pagePagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != pagePagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = pagePagination.replaceEpoch
                                        gridState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                                    scrollers[page] = { gridState.animateScrollToItem(0) }
                                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(page, source) }) {
                                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(page) } }
                                val timelineHandle = remember(gridState) { lazyGridHandle(gridState) }
                                val timelineNodes = remember(submissions, browseIndexMap) {
                                    buildTimelineNodes(submissions, indexOffset = headerOffset, indexMap = browseIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = gridColumnsPref, isList = isList)
                                val pageThumbCtx = remember(pagePagination.contextKey, pagePagination.currentPage) {
                                    pagePagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                        com.furflix.app.ui.components.GalleryThumbContext(it, pagePagination.currentPage)
                                    }
                                }
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides pageThumbCtx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == page),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides gridState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = galleryKey,
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = pagePagination.loadedStartPage,
                                    submissions = submissions,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    resetEpoch = tabResetEpoch,
                                    detailSourceKey = if (isFollowingMode) "main_tab_following" else "main_tab_browse",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyVerticalGrid(
                                    modifier = Modifier.fillMaxSize(),
                                    columns = galleryGridCells(gridColumnsPref, isList),
                                    state = gridState,
                                    contentPadding = PaddingValues(
                                        start = gridPadding,
                                        end = gridPadding,
                                        top = gridPadding + topBarClearance,
                                        bottom = gridPadding + bottomBarClearance
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                                ) {
                                    if (showBrowseRecHeader) {
                                        item(
                                            span = { GridItemSpan(maxLineSpan) },
                                            key = "browse_rec_header",
                                            contentType = "header"
                                        ) {
                                            BrowseRecommendationHeader(
                                                mode = browseFeedMode,
                                                status = recommendationStatus,
                                                isLoading = tabIsLoading,
                                                restoredFromCache = tabRestoredFromCache,
                                                onModeChange = viewModel::setBrowseFeedMode,
                                                onRefresh = { viewModel.loadBrowse() },
                                                selectedTypes = recommendationTypeFilters,
                                                onSelectedTypesChange = viewModel::setRecommendationTypeFilters,
                                                dateRange = recommendationDateRange,
                                                onDateRangeChange = viewModel::setRecommendationDateRange
                                            )
                                        }
                                    }
                                    items(
                                        items = browseIndexMap.entries,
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
                                                val itemThumbCtx = remember(pagePagination.contextKey, entry.page) {
                                                    pagePagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    SubmissionCard(
                                                        // 刷新整表替换时不做位移动画:key=id 稳定,animateItem 会把
                                                        // 新列表插入头部造成的全体位移放大成"缩略图乱动"
                                                        modifier = Modifier,
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        showTitle = showTitles,
                                                        compact = compact,
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        onAuthorClick = { onNavigateToUser(it) }
                                                    )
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
                                            state = pagePagination,
                                            onPrevPage = { viewModel.prevPageForTab(page) },
                                            onNextPage = { viewModel.nextPageForTab(page) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(page) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == page),
                                    state = pagePagination,
                                    handle = timelineHandle,
                                    itemCount = submissions.size,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(page) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(page) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = browseIndexMap,
                                    active = (selectedTab == page),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(page, it) }
                                )
                                BrowseImpressionEffect(
                                    submissions = submissions,
                                    handle = timelineHandle,
                                    indexOffset = headerOffset,
                                    indexMap = browseIndexMap,
                                    sessionKey = browseResetEpoch,
                                    active = (selectedTab == 0 && isForYouMode),
                                    onImpressions = viewModel::recordBrowseImpressions
                                )
                            }
                        }

                        // 缓存优先提示条：当浏览页显示推荐头时改为内联在头下方，避免与分段控件重叠
                        val showCachedHint = !showBrowseRecHeader && tabRestoredFromCache
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showCachedHint,
                            enter = fadeIn() + slideInVertically { -it / 2 },
                            exit = fadeOut() + slideOutVertically { -it / 2 },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 12.dp, top = 8.dp + topBarClearance)
                        ) {
                            Box(
                                modifier = if (glassEnabled) {
                                    Modifier.liquidGlassChip()
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.CloudOff,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.list_restored_from_cache),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.90f)
                                    )
                                }
                            }
                        }
                        }
                    }
                    MainViewModel.TAB_SEARCH -> {
                        // 搜索结果视图参数：紧凑=自适应多列无标题 / 瀑布流=跟随全局 / 大图=2 列带标题 / 列表
                        val isList = searchView == com.furflix.app.data.model.SearchResultView.LIST
                        val isMasonry = searchView == com.furflix.app.data.model.SearchResultView.MASONRY
                        val searchColumnsPref = when (searchView) {
                            com.furflix.app.data.model.SearchResultView.COMPACT -> 0
                            com.furflix.app.data.model.SearchResultView.LARGE -> 2
                            else -> gridColumnsPref
                        }
                        val searchShowTitles = when (searchView) {
                            com.furflix.app.data.model.SearchResultView.COMPACT -> false
                            com.furflix.app.data.model.SearchResultView.LARGE -> true
                            else -> showTitles
                        }
                        val gridPadding = if (isList) 12.dp else 6.dp
                        val itemSpacing = if (isList) 12.dp else 4.dp
                        val searchBottomClearance = 120.dp + if (glassEnabled) navBarBottom else 0.dp
                        val searchGridState = rememberLazyGridState()
                        val searchStaggeredState = rememberLazyStaggeredGridState()

                        // 搜索页头随全局顶底栏显隐状态收起/唤出（与首页/我的同一套
                        // 阈值 + 切换冷却锁，见 BarsVisibility）；旧实现自建 15px 判定
                        // 且无冷却，滑到列表底部时会被视口回流带着反复抽搐。

                        var showFilters by remember { mutableStateOf(false) }
                        val searchFilters by viewModel.searchFilters.collectAsState()
                        var draftFilters by remember(searchFilters) { mutableStateOf(searchFilters) }
                        val searchQuery = viewModel.searchQuery.collectAsState().value
                        // 搜索框草稿托管在 MainViewModel 中：切 tab / 顶栏收起 / 进详情返回 / 按返回键退出结果均不清空搜索词
                        val searchBarDraft = viewModel.searchBarDraft
                        // 新搜索 / 筛选重搜回顶由 GalleryScrollMemory(resetEpoch = searchResetEpoch)
                        // 精确驱动；此处不再监听 searchQuery 盲目 scrollToItem(0)，彻底消除详情页返回重置。
                        
                        androidx.activity.compose.BackHandler(enabled = (pagerState.currentPage == MainViewModel.TAB_SEARCH && hasSearched)) {
                            if (showFilters) {
                                showFilters = false
                            } else {
                                // 返回键回到搜索引导页，但保留搜索框内容便于微调重搜（需要清空可点输入框右侧 ×）
                                viewModel.resetSearch()
                            }
                        }

                        
                        val searchTopSpacer by androidx.compose.animation.core.animateDpAsState(
                            targetValue = if (!glassEnabled) {
                                0.dp
                            } else if (barsVisible || !hasSearched || showFilters || selectionActive) {
                                topBarClearance
                            } else {
                                statusBarTop
                            },
                            animationSpec = tween(200),
                            label = "searchTopClearance"
                        )
                        Column(modifier = Modifier.fillMaxSize()) {
                        if (searchTopSpacer > 0.dp) {
                            Spacer(modifier = Modifier.height(searchTopSpacer))
                        }
                        
                        val tagSuggestions by viewModel.tagSuggestions.collectAsState()
                        // 服务端检索统计（#query-stats）：逐词命中 + 结果区间 + 耗时
                        val queryStats by viewModel.searchQueryStats.collectAsState()

                        androidx.compose.animation.AnimatedVisibility(
                            // 未搜索时的引导区恒显；筛选面板展开时也保持可见。其余随滚动显隐。
                            visible = !hasSearched || showFilters || barsVisible,
                            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it },
                            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it }
                        ) {
                            Column {
                                SearchBar(
                                    query = searchQuery,
                                    tagSuggestions = tagSuggestions,
                                    onTypingWordChanged = { viewModel.fetchTagSuggestions(it) },
                                    draft = searchBarDraft,
                                    onSearch = { query ->
                                        // 支持完整 FA 链接、纯数字作品 ID（如 66212428）、@作者ID（如 @zyyphelze）直达
                                        when (val link = com.furflix.app.data.remote.parseSearchDirectTarget(query)) {
                                            is com.furflix.app.data.remote.FaLink.Submission -> {
                                                focusManager.clearFocus()
                                                onNavigateToPost(link.id)
                                            }
                                            is com.furflix.app.data.remote.FaLink.User -> {
                                                focusManager.clearFocus()
                                                val tab = link.tab
                                                if (tab != null) onOpenUserTab(link.username, tab)
                                                else onNavigateToUser(link.username)
                                            }
                                            is com.furflix.app.data.remote.FaLink.Browse -> {
                                                focusManager.clearFocus()
                                                showFilters = false
                                                viewModel.setSelectedTab(MainViewModel.TAB_BROWSE)
                                                viewModel.applyBrowseDeepLink(link.filters, link.page)
                                            }
                                            is com.furflix.app.data.remote.FaLink.Search -> {
                                                focusManager.clearFocus()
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
                                
                                InlineFiltersRow(
                                    filters = draftFilters,
                                    onFilterChange = { newFilters ->
                                        draftFilters = newFilters
                                        viewModel.updateSearchFilters(newFilters)
                                    },
                                    searchView = searchView,
                                    onToggleSearchView = {
                                        val next = searchView.next()
                                        pendingSearchView = next
                                        coroutineScope.launch { repository.saveSearchViewMode(next) }
                                    }
                                )
                            }
                        }

                        // 服务端统计条常驻（不随搜索栏收起）：搜索后始终可见
                        QueryStatsBar(
                            stats = queryStats,
                            visible = hasSearched,
                            onTermClick = { viewModel.loadSearch(it) }
                        )
                        
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showFilters,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            InlineSearchFilters(
                                filters = draftFilters,
                                onFiltersChanged = { draftFilters = it },
                                onClear = { draftFilters = com.furflix.app.data.model.SearchFilters() },
                                query = currentSearchQuery,
                                onRunQuery = { q ->
                                    focusManager.clearFocus()
                                    viewModel.loadSearch(q)
                                },
                                onSavePreset = { name ->
                                    viewModel.addSearchPreset(name, currentSearchQuery, draftFilters)
                                }
                            )
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (!hasSearched) {
                            Column(modifier = Modifier.fillMaxSize()) {
                            // Search presets — full (query + filters) snapshots, one tap replays
                            if (searchPresets.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 20.dp, top = 12.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.search_presets),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SubtleGray
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        searchPresets.forEach { preset ->
                                            val presetInteraction = remember { MutableInteractionSource() }
                                            Box(
                                                modifier = Modifier
                                                    .then(
                                                        if (glassEnabled) {
                                                            Modifier
                                                                .liquidPressFeedback(presetInteraction)
                                                                .liquidGlassChip(selected = true)
                                                        } else {
                                                            Modifier
                                                                .clip(RoundedCornerShape(16.dp))
                                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                                                        }
                                                    )
                                                    .clickable(
                                                        interactionSource = presetInteraction,
                                                        indication = null,
                                                        onClick = { viewModel.loadSearch(preset.query, preset.filters) }
                                                    )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        Icons.Default.Bookmark,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = preset.name,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = DarkOnSurface
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    IconButton(
                                                        onClick = { viewModel.removeSearchPreset(preset) },
                                                        modifier = Modifier.size(16.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Close,
                                                            contentDescription = stringResource(R.string.cd_remove),
                                                            modifier = Modifier.size(14.dp),
                                                            tint = SubtleGray
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (recentSearches.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f, fill = false)
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 20.dp, vertical = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.search_recent),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = SubtleGray
                                        )
                                        TextButton(onClick = { viewModel.clearRecentSearches() }) {
                                            Text(stringResource(R.string.search_clear_recent), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    @OptIn(ExperimentalLayoutApi::class)
                                    androidx.compose.foundation.layout.FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        recentSearches.forEach { query ->
                                            val displayQuery = query.replace("@keywords ", "#")
                                            val recentInteraction = remember { MutableInteractionSource() }

                                            Box(
                                                modifier = Modifier
                                                    .then(
                                                        if (glassEnabled) {
                                                            Modifier
                                                                .liquidPressFeedback(recentInteraction)
                                                                .liquidGlassChip()
                                                        } else {
                                                            Modifier
                                                                .clip(RoundedCornerShape(16.dp))
                                                                .background(DarkSurfaceVariant)
                                                        }
                                                    )
                                                    .clickable(
                                                        interactionSource = recentInteraction,
                                                        indication = null,
                                                        onClick = { viewModel.loadSearch(query) }
                                                    )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = displayQuery,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = DarkOnSurface
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    IconButton(
                                                        onClick = { viewModel.removeRecentSearch(query) },
                                                        modifier = Modifier.size(16.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Close,
                                                            contentDescription = stringResource(R.string.cd_remove),
                                                            modifier = Modifier.size(14.dp),
                                                            tint = SubtleGray
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            Icons.Default.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(64.dp),
                                            tint = DividerDark
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = stringResource(R.string.search_furaffinity),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = SubtleGray
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = stringResource(R.string.search_direct_tip),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SubtleGray.copy(alpha = 0.78f),
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 32.dp)
                                        )
                                    }
                                }
                            }
                            }
                        } else if (searchLoading && searchSubmissions.isEmpty()) {
                            // 首屏骨架：按搜索结果四视图同构占位
                            com.furflix.app.ui.components.SearchSkeletonPlaceholder(
                                view = searchView,
                                gridColumnsPref = gridColumnsPref,
                                modifier = Modifier.fillMaxSize(),
                                extraPadding = PaddingValues(bottom = searchBottomClearance)
                            )
                        } else if (searchErrorMessage != null && searchSubmissions.isEmpty()) {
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
                                        text = searchErrorMessage ?: "",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 32.dp)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Button(
                                        onClick = {
                                            // 用专用重试入口:searchOnce 会置 loading 并清错误,
                                            // 加载骨架随即出现(旧路径先 clearError 再被 loadSearch
                                            // 空查询守卫吞掉,表现就是"点了没反应")
                                            viewModel.retrySearch()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text(stringResource(R.string.action_retry))
                                    }
                                }
                            }
                        } else if (searchSubmissions.isEmpty()) {
                            EmptyState(
                                message = stringResource(R.string.search_no_results),
                                icon = Icons.Default.SearchOff
                            )
                        } else {
                            val useTwitterSearch = galleryStyleConfig.isTwitterFor(GalleryStyleTarget.SEARCH)
                            val searchIndexMap = remember(
                                searchSubmissions,
                                searchPagination.pageRanges,
                                searchPagination.currentPage
                            ) {
                                GalleryLayoutIndexMap.build(
                                    submissions = searchSubmissions,
                                    pageRanges = searchPagination.pageRanges,
                                    defaultPage = searchPagination.currentPage,
                                    headerOffset = 0
                                )
                            }
                            if (useTwitterSearch) {
                                val searchTwitterState = rememberLazyListState()
                                var lastReplaceEpochInBranch by remember { mutableIntStateOf(searchPagination.replaceEpoch) }
                                LaunchedEffect(searchPagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != searchPagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = searchPagination.replaceEpoch
                                        searchTwitterState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                                    scrollers[MainViewModel.TAB_SEARCH] = { searchTwitterState.animateScrollToItem(0) }
                                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(MainViewModel.TAB_SEARCH, source) }) {
                                    searchTwitterState.firstVisibleItemIndex to searchTwitterState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(MainViewModel.TAB_SEARCH) } }
                                val timelineHandle = remember(searchTwitterState) { lazyListHandle(searchTwitterState) }
                                val timelineNodes = remember(searchSubmissions, searchIndexMap) {
                                    buildTimelineNodes(searchSubmissions, indexMap = searchIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = 1, isList = true)
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == MainViewModel.TAB_SEARCH),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides searchTwitterState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = "home_search",
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = searchPagination.loadedStartPage,
                                    submissions = searchSubmissions,
                                    indexMap = searchIndexMap,
                                    resetEpoch = searchResetEpoch,
                                    detailSourceKey = "main_tab_${MainViewModel.TAB_SEARCH}",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyColumn(
                                    state = searchTwitterState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = gridPadding + searchBottomClearance)
                                ) {
                                    lazyItems(
                                        items = searchIndexMap.entries,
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
                                                val itemThumbCtx = remember(searchPagination.contextKey, entry.page) {
                                                    searchPagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    TwitterSubmissionCard(
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        onAuthorClick = { onNavigateToUser(it) },
                                                        onFavoriteClick = { viewModel.toggleFavorite(submission.id) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    item(key = "page_footer", contentType = "footer") {
                                        GalleryPageFooter(
                                            state = searchPagination,
                                            onPrevPage = { viewModel.prevPageForTab(MainViewModel.TAB_SEARCH) },
                                            onNextPage = { viewModel.nextPageForTab(MainViewModel.TAB_SEARCH) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = searchSubmissions,
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    state = searchPagination,
                                    handle = timelineHandle,
                                    itemCount = searchSubmissions.size,
                                    indexMap = searchIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(MainViewModel.TAB_SEARCH) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(MainViewModel.TAB_SEARCH, it) }
                                )
                            } else if (isMasonry) {
                                var lastReplaceEpochInBranch by remember { mutableIntStateOf(searchPagination.replaceEpoch) }
                                LaunchedEffect(searchPagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != searchPagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = searchPagination.replaceEpoch
                                        searchStaggeredState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                                    scrollers[MainViewModel.TAB_SEARCH] = { searchStaggeredState.animateScrollToItem(0) }
                                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(MainViewModel.TAB_SEARCH, source) }) {
                                    searchStaggeredState.firstVisibleItemIndex to searchStaggeredState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(MainViewModel.TAB_SEARCH) } }
                                val timelineHandle = remember(searchStaggeredState) { lazyStaggeredHandle(searchStaggeredState) }
                                val timelineNodes = remember(searchSubmissions, searchIndexMap) {
                                    buildTimelineNodes(searchSubmissions, indexMap = searchIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = searchColumnsPref, isList = isList)
                                val searchThumbCtx = remember(searchPagination.contextKey, searchPagination.currentPage) {
                                    searchPagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                        com.furflix.app.ui.components.GalleryThumbContext(it, searchPagination.currentPage)
                                    }
                                }
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides searchThumbCtx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == MainViewModel.TAB_SEARCH),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides searchStaggeredState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = "home_search",
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = searchPagination.loadedStartPage,
                                    submissions = searchSubmissions,
                                    indexMap = searchIndexMap,
                                    resetEpoch = searchResetEpoch,
                                    detailSourceKey = "main_tab_${MainViewModel.TAB_SEARCH}",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyVerticalStaggeredGrid(
                                    columns = masonryGridCells(gridColumnsPref),
                                    state = searchStaggeredState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = gridPadding,
                                        end = gridPadding,
                                        top = gridPadding,
                                        bottom = gridPadding + searchBottomClearance
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                                    verticalItemSpacing = itemSpacing
                                ) {
                                    staggeredItems(
                                        items = searchIndexMap.entries,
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
                                                val itemThumbCtx = remember(searchPagination.contextKey, entry.page) {
                                                    searchPagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    SubmissionCard(
                                                        modifier = Modifier,
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        showTitle = searchShowTitles,
                                                        compact = true,
                                                        ratio = submission.thumbnailWidthOnHeightRatio,
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        onAuthorClick = { onNavigateToUser(it) }
                                                    )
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
                                            state = searchPagination,
                                            onPrevPage = { viewModel.prevPageForTab(MainViewModel.TAB_SEARCH) },
                                            onNextPage = { viewModel.nextPageForTab(MainViewModel.TAB_SEARCH) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = searchSubmissions,
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    state = searchPagination,
                                    handle = timelineHandle,
                                    itemCount = searchSubmissions.size,
                                    indexMap = searchIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(MainViewModel.TAB_SEARCH) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(MainViewModel.TAB_SEARCH, it) }
                                )
                                MasonryPrefetchEffect(
                                    submissions = searchSubmissions,
                                    gridState = searchStaggeredState,
                                    active = selectedTab == MainViewModel.TAB_SEARCH,
                                    laneCount = estimatedMasonryLanes,
                                    indexMap = searchIndexMap
                                )
                            } else {
                                var lastReplaceEpochInBranch by remember { mutableIntStateOf(searchPagination.replaceEpoch) }
                                LaunchedEffect(searchPagination.replaceEpoch) {
                                    if (lastReplaceEpochInBranch != searchPagination.replaceEpoch) {
                                        lastReplaceEpochInBranch = searchPagination.replaceEpoch
                                        searchGridState.scrollToItem(0)
                                    }
                                }
                                SideEffect {
                                    scrollers[MainViewModel.TAB_SEARCH] = { searchGridState.animateScrollToItem(0) }
                                }
                                LiveScrollSourceEffect(register = { source -> registerScrollSource(MainViewModel.TAB_SEARCH, source) }) {
                                    searchGridState.firstVisibleItemIndex to searchGridState.firstVisibleItemScrollOffset
                                }
                                DisposableEffect(Unit) { onDispose { scrollers.keys.remove(MainViewModel.TAB_SEARCH) } }
                                val timelineHandle = remember(searchGridState) { lazyGridHandle(searchGridState) }
                                val timelineNodes = remember(searchSubmissions, searchIndexMap) {
                                    buildTimelineNodes(searchSubmissions, indexMap = searchIndexMap)
                                }
                                val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = searchColumnsPref, isList = isList)
                                val searchThumbCtx = remember(searchPagination.contextKey, searchPagination.currentPage) {
                                    searchPagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                        com.furflix.app.ui.components.GalleryThumbContext(it, searchPagination.currentPage)
                                    }
                                }
                                CompositionLocalProvider(
                                    LocalEstimatedCardWidthPx provides cardWidthPx,
                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides searchThumbCtx,
                                    com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == MainViewModel.TAB_SEARCH),
                                    com.furflix.app.translate.ui.LocalTranslationScrolling provides searchGridState.isScrollInProgress
                                ) {
                                GalleryScrollMemory(
                                    galleryKey = "home_search",
                                    handle = timelineHandle,
                                    nodes = timelineNodes,
                                    page = searchPagination.loadedStartPage,
                                    submissions = searchSubmissions,
                                    indexMap = searchIndexMap,
                                    resetEpoch = searchResetEpoch,
                                    detailSourceKey = "main_tab_${MainViewModel.TAB_SEARCH}",
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                LazyVerticalGrid(
                                    modifier = Modifier.fillMaxSize(),
                                    columns = galleryGridCells(searchColumnsPref, isList),
                                    state = searchGridState,
                                    contentPadding = PaddingValues(
                                        start = gridPadding,
                                        end = gridPadding,
                                        top = gridPadding,
                                        bottom = gridPadding + searchBottomClearance
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                                ) {
                                    items(
                                        items = searchIndexMap.entries,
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
                                                val itemThumbCtx = remember(searchPagination.contextKey, entry.page) {
                                                    searchPagination.contextKey.takeIf { it.isNotEmpty() }?.let {
                                                        com.furflix.app.ui.components.GalleryThumbContext(it, entry.page)
                                                    }
                                                }
                                                CompositionLocalProvider(
                                                    com.furflix.app.ui.components.LocalGalleryThumbContext provides itemThumbCtx
                                                ) {
                                                    SubmissionCard(
                                                        modifier = Modifier,
                                                        submission = submission,
                                                        onClick = {
                                                            if (pageSelectionActive) {
                                                                SelectionStore.toggle(pageSource, submission.id)
                                                            } else {
                                                                viewModel.prefetchSubmission(submission.id)
                                                                onNavigateToPost(submission.id)
                                                            }
                                                        },
                                                        selectionActive = pageSelectionActive,
                                                        isSelected = pageSelectionActive && selection.ids.contains(submission.id),
                                                        onLongClick = { SelectionStore.toggle(pageSource, submission.id) },
                                                        showTitle = searchShowTitles,
                                                        compact = !isList,
                                                        stats = com.furflix.app.ui.components.rememberCardStats(cardStats, submission.id),
                                                        onAuthorClick = { onNavigateToUser(it) }
                                                    )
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
                                            state = searchPagination,
                                            onPrevPage = { viewModel.prevPageForTab(MainViewModel.TAB_SEARCH) },
                                            onNextPage = { viewModel.nextPageForTab(MainViewModel.TAB_SEARCH) },
                                            autoAppendEnabled = autoAppendNextPage,
                                            onRetryAppend = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) }
                                        )
                                    }
                                }
                                }
                                }
                                ViewportStatsWarmEffect(
                                    submissions = searchSubmissions,
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onWarmVisibleIds = viewModel::warmVisibleStats
                                )
                                AutoAppendNextPageEffect(
                                    enabled = autoAppendNextPage,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    state = searchPagination,
                                    handle = timelineHandle,
                                    itemCount = searchSubmissions.size,
                                    indexMap = searchIndexMap,
                                    onAppendNextPage = { viewModel.appendNextPageForTab(MainViewModel.TAB_SEARCH) },
                                    onPrependPrevPage = { viewModel.prependPrevPageForTab(MainViewModel.TAB_SEARCH) }
                                )
                                VisiblePageTrackerEffect(
                                    handle = timelineHandle,
                                    indexMap = searchIndexMap,
                                    active = (selectedTab == MainViewModel.TAB_SEARCH),
                                    onVisiblePageChanged = { viewModel.reportVisiblePageForTab(MainViewModel.TAB_SEARCH, it) }
                                )
                            }
                        }
                        }
                        }
                    }
                    MainViewModel.TAB_PROFILE -> {
                        LaunchedEffect(isLoggedIn) {
                            watchlistViewModel.refreshIfNeeded()
                        }
                        CompositionLocalProvider(
                            com.furflix.app.translate.ui.LocalTranslationActive provides (selectedTab == MainViewModel.TAB_PROFILE)
                        ) {
                        ProfileScreen(
                            viewMode = viewMode,
                            columnsPref = gridColumnsPref,
                            showTitles = showTitles,
                            cardStats = cardStats,
                            onClearHistory = { viewModel.clearCardStats() },
                            onWarmStats = { viewModel.prefetchSubmissionStats(it) },
                            onWarmVisibleStats = viewModel::warmVisibleStats,
                            onBatchUnfavorite = { ids -> viewModel.batchUnfavorite(ids) },
                            onRemoveHistory = { ids ->
                                viewModel.removeHistoryEntries(ids)
                                android.widget.Toast.makeText(
                                    context,
                                    historyRemovedTemplate.format(ids.size),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            },
                            onNavigateToUser = onNavigateToUser,
                            onNavigateToPost = onNavigateToPost,
                            onNavigateToFavoritesPost = onNavigateToFavoritesPost,
                            onOpenCollectedFavorites = onOpenCollectedFavorites,
                            scrollToTopTrigger = profileScrollToTopTrigger,
                            onRegisterScrollSource = { source -> registerScrollSource(MainViewModel.TAB_PROFILE, source) },
                            barsVisible = barsVisible,
                            topClearance = topBarClearance,
                            onMyFavoritesActiveChanged = { profileFavoritesActive = it },
                            viewModel = watchlistViewModel
                        )
                        }
                    }
                }
                }
            }
            } // close Box(nestedScroll)

            // Floating Liquid Glass Top Bar (edge-to-edge overlay refracting scrolling artwork)
            if (glassEnabled) {
                Box(modifier = Modifier.align(Alignment.TopCenter)) {
                    topBarContent(pageBackdrop)
                }
            }

            // Pull indicator overlay — drawn on top of everything with silky jelly physics
            if (homePullState.isIndicatorVisible) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp + topBarClearance)
                        .graphicsLayer {
                            translationY = homePullState.indicatorTranslationYPx
                            scaleX = homePullState.jellyScaleX
                            scaleY = homePullState.jellyScaleY
                            alpha = homePullState.indicatorAlpha
                        }
                        .size(54.dp)
                        .then(
                            if (glassEnabled) {
                                Modifier.liquidGlass(
                                    backdrop = pageBackdrop,
                                    shape = { CircleShape },
                                    blurRadius = 6.dp,
                                    refractionHeight = 10.dp,
                                    refractionAmount = 18.dp
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(27.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    PawPullIndicator(
                        isRefreshing = isRefreshing,
                        pullProgress = homePullState.progress
                    )
                }
            }

            // Floating panel sits on top of the content (true overlay, not a Scaffold slot).
            // 滚动隐藏只平移浮层，内容底部预留不变，避免重排跳动
            val bottomBarOffset by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (barsVisible && !selectionActive) 0.dp else 112.dp,
                animationSpec = tween(250),
                label = "bottomBarOffset"
            )
            val bottomBarHeight by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (LocalHideBottomBarLabels.current) 56.dp else 64.dp,
                label = "homeBottomBarHeight"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (glassEnabled) Modifier.navigationBarsPadding() else Modifier)
                    .offset { androidx.compose.ui.unit.IntOffset(0, bottomBarOffset.roundToPx()) }
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .fillMaxWidth()
                    .height(bottomBarHeight)
            ) {
                GlassmorphicBottomBar(
                    tabs = bottomBarItems,
                    selectedIndex = selectedTab,
                    hazeState = hazeState,
                    backdrop = if (glassEnabled) pageBackdrop else null,
                    onTabSelected = { index ->
                        if (selectedTab == index) {
                            if (index == MainViewModel.TAB_PROFILE) {
                                profileScrollToTopTrigger++
                            } else {
                                coroutineScope.launch {
                                    try { scrollers[index]?.invoke() } catch (_: Exception) {
                                        // S-003:同上,滚动源已失效时的取消异常。
                                    }
                                }
                            }
                        } else {
                            viewModel.setSelectedTab(index)
                            if (index !in loadedTabs) {
                                when (index) {
                                    MainViewModel.TAB_BROWSE -> {
                                        val isEmpty = if (browseFeedMode == BrowseFeedMode.FOLLOWING) {
                                            viewModel.latestSubmissions.value.isEmpty()
                                        } else {
                                            viewModel.browseSubmissions.value.isEmpty()
                                        }
                                        if (isEmpty) viewModel.loadBrowse(allowCacheRestore = true)
                                    }
                                    else -> Unit
                                }
                                loadedTabs.add(index)
                            }
                        }
                    }
                )
            }
        }
    }

    val activeTab = selectedTab
    val activePaginationState = when (activeTab) {
        MainViewModel.TAB_BROWSE -> if (browseFeedMode == BrowseFeedMode.FOLLOWING) {
            if (isLoggedIn && latestPagination.contextKey.isNotEmpty() && !(latestLoading && latestSubmissions.isEmpty())) latestPagination else null
        } else {
            if (browsePagination.contextKey.isNotEmpty() && !(browseLoading && browseSubmissions.isEmpty())) browsePagination else null
        }
        MainViewModel.TAB_SEARCH -> if (hasSearched && searchPagination.contextKey.isNotEmpty() && !(searchLoading && searchSubmissions.isEmpty())) searchPagination else null
        MainViewModel.TAB_PROFILE -> if (profileFavoritesActive && favoritesPagination.contextKey.isNotEmpty() && !(watchlistIsLoading && favoritesList.isEmpty())) favoritesPagination else null
        else -> null
    }
    if (activePaginationState != null) {
        GalleryPaginationOverlay(
            state = activePaginationState,
            preloadCount = preloadPageCount,
            collapsed = pagerCollapsed,
            offsetDp = pagerOffsetDp,
            onOffsetChange = { xDp, yDp ->
                coroutineScope.launch { repository.saveGalleryPagerOffset(xDp, yDp) }
            },
            onToggleCollapse = {
                coroutineScope.launch { repository.saveGalleryPagerCollapsed(!pagerCollapsed) }
            },
            onPrevPage = {
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.prevFavoritesPage()
                else viewModel.prevPageForTab(activeTab)
            },
            onNextPage = {
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.nextFavoritesPage()
                else viewModel.nextPageForTab(activeTab)
            },
            onJumpToPage = { targetPage ->
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.jumpToFavoritesPage(targetPage)
                else viewModel.jumpToPageForTab(activeTab, targetPage)
            },
            onPreloadCountChange = { count ->
                coroutineScope.launch { repository.savePreloadPageCount(count) }
            },
            onPreloadClick = {
                if (activeTab == MainViewModel.TAB_PROFILE) {
                    if (activePaginationState.isPreloading) watchlistViewModel.cancelFavoritesPreload()
                    else watchlistViewModel.preloadNextFavoritesPages(preloadPageCount)
                } else {
                    if (activePaginationState.isPreloading) viewModel.cancelPreloadForTab(activeTab)
                    else viewModel.preloadNextPagesForTab(activeTab, preloadPageCount)
                }
            },
            onPreloadCurrentPage = {
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.preloadCurrentFavoritesPage()
                else viewModel.preloadCurrentPageForTab(activeTab)
            },
            onRetryError = {
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.retryFavoritesFailure()
                else viewModel.retryTabFailure(activeTab)
            },
            onDismissError = {
                if (activeTab == MainViewModel.TAB_PROFILE) watchlistViewModel.clearFavoritesPreloadError()
                else viewModel.clearPreloadErrorForTab(activeTab)
            },
            backdrop = if (glassEnabled) pageBackdrop else null,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .zIndex(10f)
        )
    }
    }
}

@Composable
private fun AutoAppendToggleChip(
    enabled: Boolean,
    showLabel: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val accent = MaterialTheme.colorScheme.primary
    val inactiveColor = if (glassEnabled) Color.White.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurfaceVariant
    val contentColor by animateColorAsState(
        targetValue = if (enabled) accent else inactiveColor,
        label = "autoAppendContentColor"
    )
    val bgColor by animateColorAsState(
        targetValue = if (enabled) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        label = "autoAppendBgColor"
    )
    val borderColor by animateColorAsState(
        targetValue = if (enabled) accent.copy(alpha = 0.48f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
        label = "autoAppendBorderColor"
    )

    Box(
        modifier = modifier
            .height(28.dp)
            .then(
                if (glassEnabled) {
                    Modifier
                        .liquidPressFeedback(interactionSource, pressedScale = 0.94f)
                        .liquidGlassChip(
                            selected = enabled,
                            accentColor = accent,
                            shape = CircleShape
                        )
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(bgColor)
                        .border(0.9.dp, borderColor, CircleShape)
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (glassEnabled) performGlassClick(view)
                    onToggle()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = if (showLabel) 8.dp else 7.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AllInclusive,
                contentDescription = stringResource(R.string.cd_toggle_auto_append),
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            if (showLabel) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.gallery_auto_append_short),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun NsfwTogglePill(
    nsfwEnabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val backgroundColor by animateColorAsState(
        targetValue = if (nsfwEnabled) Color(0xFFFF007F).copy(alpha = 0.15f) else Rating_General.copy(alpha = 0.15f),
        label = "bg_color"
    )
    val contentColor by animateColorAsState(
        targetValue = if (nsfwEnabled) Color(0xFFFF007F) else Rating_General,
        label = "content_color"
    )
    val text = if (nsfwEnabled) "NSFW" else "SFW"
    val icon = if (nsfwEnabled) Icons.Default.LocalFireDepartment else Icons.Default.Shield

    Box(
        modifier = modifier
            .height(32.dp)
            .then(
                if (glassEnabled) {
                    Modifier
                        .liquidPressFeedback(interactionSource, pressedScale = 0.94f)
                        .liquidGlassChip(selected = true, accentColor = contentColor, shape = CircleShape)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(backgroundColor)
                        .border(1.dp, contentColor.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (glassEnabled) performGlassClick(view)
                    onToggle()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            AnimatedContent(
                targetState = text,
                transitionSpec = {
                    fadeIn(animationSpec = tween(150)) togetherWith fadeOut(animationSpec = tween(150))
                },
                label = "text_anim"
            ) { targetText ->
                Text(
                    text = targetText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }
        }
    }
}


/**
 * 「猜你喜欢」视口曝光采集：停滚稳态 1.2s 后上报当前可见作品（单次会话按 ID 去重），
 * 用于驱动推荐引擎的曝光未点击疲劳衰减；绝不触发任何网络请求。
 */
@Composable
private fun BrowseImpressionEffect(
    submissions: List<Submission>,
    handle: com.furflix.app.ui.components.GalleryScrollHandle,
    indexOffset: Int,
    indexMap: GalleryLayoutIndexMap? = null,
    sessionKey: Int,
    active: Boolean,
    onImpressions: (List<Submission>) -> Unit
) {
    val reported = remember(sessionKey) { mutableSetOf<String>() }
    val latestSubmissions by rememberUpdatedState(submissions)
    val latestOffset by rememberUpdatedState(indexOffset)
    val latestIndexMap by rememberUpdatedState(indexMap)
    val latestCallback by rememberUpdatedState(onImpressions)
    LaunchedEffect(active, handle, sessionKey) {
        if (!active) return@LaunchedEffect
        snapshotFlow {
            handle.isScrollInProgress to handle.visibleItemIndices()
        }.collectLatest { (scrolling, indices) ->
            if (scrolling || indices.isEmpty()) return@collectLatest
            if (!com.furflix.app.data.lifecycle.AppLifecycleTracker.isForeground.value) return@collectLatest
            delay(1_200L)
            val list = latestSubmissions
            if (list.isEmpty()) return@collectLatest
            val offset = latestOffset
            val map = latestIndexMap
            val fresh = buildList {
                for (idx in indices) {
                    val subIdx = map?.lazyIndexToSubmissionIndex(idx) ?: (idx - offset)
                    val sub = list.getOrNull(subIdx) ?: continue
                    if (sub.id.isNotBlank() && reported.add(sub.id)) add(sub)
                }
            }
            if (fresh.isNotEmpty()) latestCallback(fresh)
        }
    }
}

/**
 * 邻近视口边界预热（Module 2 收紧）：
 *  - 绝不与首屏可视卡片同时抢并发（取消了开屏 0..11 重复 enqueue）；
 *  - 停滚稳态 550ms 后，仅预热视口末尾紧邻的**至多 4 张**瀑布流卡片，
 *    快滑、切 tab 或跳入详情页时由 collectLatest 立即中止。
 */
@Composable
private fun MasonryPrefetchEffect(
    submissions: List<Submission>,
    gridState: LazyStaggeredGridState,
    active: Boolean,
    laneCount: Int,
    indexOffset: Int = 0,
    indexMap: GalleryLayoutIndexMap? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val quality = LocalThumbnailQuality.current
    val thumbFidelity = com.furflix.app.ui.components.thumbnailFidelity()
    val latestSubmissions by rememberUpdatedState(submissions)
    val latestIndexOffset by rememberUpdatedState(indexOffset)
    val latestIndexMap by rememberUpdatedState(indexMap)
    LaunchedEffect(active, gridState, laneCount, quality, thumbFidelity) {
        if (!active) return@LaunchedEffect
        val lanes = laneCount.coerceAtLeast(1)
        val dm = context.resources.displayMetrics
        val laneWidthPx = (
            dm.widthPixels - with(density) { 12.dp.toPx() } -
                with(density) { 4.dp.toPx() } * (lanes - 1)
            ).coerceAtLeast(320f) / lanes
        val loader = ImageLoaderFactory.getInstance(context)
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo.map { it.index }
            gridState.isScrollInProgress to visible
        }.collectLatest { (scrolling, visibleIndices) ->
            if (scrolling || visibleIndices.isEmpty()) return@collectLatest
            if (!com.furflix.app.data.lifecycle.AppLifecycleTracker.isForeground.value) return@collectLatest
            delay(550L)
            val list = latestSubmissions
            if (list.isEmpty()) return@collectLatest
            val map = latestIndexMap
            val lastSubIdx = if (map != null) {
                visibleIndices.mapNotNull { map.lazyIndexToSubmissionIndex(it) }.maxOrNull() ?: -1
            } else {
                (visibleIndices.lastOrNull() ?: -1) - latestIndexOffset
            }
            val from = (lastSubIdx + 1).coerceIn(0, list.size)
            val to = (from + 4).coerceAtMost(list.size)
            for (i in from until to) {
                val sub = list[i]
                val ratio = sub.thumbnailWidthOnHeightRatio
                if (ratio <= 0f || sub.thumbnailUrl.isEmpty()) continue
                val heightPx = (laneWidthPx / ratio.coerceIn(0.45f, 2.2f)).coerceAtLeast(100f)
                val negotiated = DynamicThumbnail(sub.thumbnailUrl).bestThumbnailUrl(laneWidthPx, heightPx, quality)
                val request = ImageRequest.Builder(context)
                    .data(negotiated)
                    .size(laneWidthPx.toInt(), heightPx.toInt())
                    .diskCacheKey(negotiated)
                    .apply {
                        if (!thumbFidelity) memoryCacheKey(negotiated)
                        if (sub.thumbnailUrl.isNotBlank()) {
                            httpHeaders(
                                coil3.network.NetworkHeaders.Builder()
                                    .set(DynamicThumbnail.NATIVE_THUMB_HEADER, sub.thumbnailUrl)
                                    .build()
                            )
                        }
                    }
                    .applyFidelity(thumbFidelity)
                    .build()
                runCatching { loader.execute(request) }
            }
        }
    }
}
