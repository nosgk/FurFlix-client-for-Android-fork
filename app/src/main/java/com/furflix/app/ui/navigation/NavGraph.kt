package com.furflix.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.furflix.app.data.local.KnownFavoritesStore
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.remote.FaLink
import com.furflix.app.data.remote.parseFaLink
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.player.PlaybackController
import com.furflix.app.ui.components.LocalDetailImageQuality
import com.furflix.app.ui.components.LocalHideBottomBarLabels
import com.furflix.app.ui.components.LocalImageFidelity
import com.furflix.app.ui.components.LocalImageFidelityThumbnails
import com.furflix.app.ui.components.LocalImageInterpolation
import com.furflix.app.ui.components.LocalKnownFavoriteIds
import com.furflix.app.ui.components.LocalThumbnailQuality
import com.furflix.app.ui.components.MiniPlayerOverlay
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.screens.*
import com.furflix.app.ui.theme.LocalPredictiveBackEnabled
import com.furflix.app.viewmodel.MainViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

object Routes {
    const val HOME = "home"
    const val POST_DETAIL = "post/{postId}/{source}"
    const val SETTINGS = "settings"
    const val STORAGE_SETTINGS = "storage_settings"
    const val DOWNLOADS = "downloads"
    const val APPEARANCE_SETTINGS = "appearance_settings"
    const val LIQUID_GLASS_SETTINGS = "liquid_glass_settings"
    const val FILTERS_SETTINGS = "filters_settings"
    const val RECOMMENDATION_PROFILE = "recommendation_profile"
    const val TRANSLATION_SETTINGS = "translation_settings"
    const val PLAYLISTS = "playlists"
    const val LOG_VIEWER = "log_viewer"
    const val LOGIN = "login"
    // 可选 folder* 参数：作品详情页 Folders 区块直达“用户页内文件夹浏览”；
    // 可选 tab 参数：别人的收藏夹等入口直达“用户页收藏 tab”（值 favorites）
    const val USER_PROFILE =
        "user/{username}?folderId={folderId}&folderName={folderName}&folderGroup={folderGroup}&folderHref={folderHref}&folderCount={folderCount}&tab={tab}"
    const val TAG_SEARCH = "tag_search/{tag}"
    const val JOURNAL = "journal/{journalId}"
    const val COMIC_READER = "comic_reader/{postId}"
    const val ABOUT_DEVELOPER = "about_developer"

    fun postDetail(postId: String, source: String = "main") = "post/$postId/$source"
    fun comicReader(postId: String) = "comic_reader/$postId"
    fun userProfile(
        username: String,
        folder: com.furflix.app.data.model.GalleryFolder? = null,
        tab: String? = null
    ): String {
        val base = "user/${android.net.Uri.encode(username)}"
        if (folder == null && tab == null) return base
        val params = buildList {
            if (folder != null) {
                add("folderId=" + android.net.Uri.encode(folder.id))
                add("folderName=" + android.net.Uri.encode(folder.name))
                add("folderGroup=" + android.net.Uri.encode(folder.group))
                add("folderHref=" + android.net.Uri.encode(folder.href))
                add("folderCount=" + android.net.Uri.encode(folder.count.toString()))
            }
            if (tab != null) add("tab=" + android.net.Uri.encode(tab))
        }
        return base + params.joinToString("&", "?")
    }
    fun tagSearch(tag: String) = "tag_search/${tag.replace("#", "%23")}"
    fun journal(journalId: String) = "journal/$journalId"
}

@Composable
fun FurFlixNavGraph(
    /** 外部链接事件通道：MainActivity 的 VIEW intent 与剪贴板弹窗写入，此处消费 */
    deepLinkUri: MutableStateFlow<android.net.Uri?> = remember { MutableStateFlow<android.net.Uri?>(null) }
) {
    val navController = rememberNavController()
    val mainViewModel: MainViewModel = viewModel()
    val watchlistViewModel: com.furflix.app.viewmodel.WatchlistViewModel = viewModel()

    // 外部链接分发：作品/用户页/搜索页直达（parseFaLink 与剪贴板、搜索框共用）
    val pendingDeepLink by deepLinkUri.collectAsState()
    LaunchedEffect(pendingDeepLink) {
        val uri = pendingDeepLink ?: return@LaunchedEffect
        // 冷启动深链:先等会话 cookie 恢复完成(HomeScreen 的 tryAutoLogin 负责置位),
        // 否则用户页 VM 构造即发请求、发生在 cookie 就位之前 → 访客态被 FA 门页
        // 挡住 → 空白需手刷。超时兜底,避免 HomeScreen 未组合时导航永久卡住。
        kotlinx.coroutines.withTimeoutOrNull(3_000L) {
            while (!mainViewModel.authRestored.value) {
                kotlinx.coroutines.delay(50)
            }
        }
        when (val link = parseFaLink(uri.toString())) {
            is FaLink.Submission -> navController.navigate(Routes.postDetail(link.id, "main"))
            is FaLink.User -> navController.navigate(Routes.userProfile(link.username, tab = link.tab))
            is FaLink.Browse -> {
                if (navController.currentDestination?.route != Routes.HOME) {
                    navController.navigate(Routes.HOME) { popUpTo(Routes.HOME) { inclusive = true } }
                }
                mainViewModel.setSelectedTab(MainViewModel.TAB_BROWSE)
                mainViewModel.applyBrowseDeepLink(link.filters, link.page)
            }
            is FaLink.Search -> {
                // URL→状态双向同步的一半：深链筛选参数已白名单钳制，
                // 原子替换 (查询词, 筛选) 并切到搜索 tab 执行
                if (navController.currentDestination?.route != Routes.HOME) {
                    navController.navigate(Routes.HOME) { popUpTo(Routes.HOME) { inclusive = true } }
                }
                mainViewModel.setSelectedTab(MainViewModel.TAB_SEARCH)
                mainViewModel.loadSearch(link.query, link.filters, link.page)
            }
            null -> Unit
        }
        deepLinkUri.value = null
    }

    // 缩略图清晰度偏好全树注入一次，卡片与预取经 LocalThumbnailQuality 读取；
    // 详情页画质档位同理注入（详情主图与全屏缩放查看器消费）
    val appContext = LocalContext.current.applicationContext
    val repository = remember(appContext) { FurRepository.getInstance(appContext) }
    val thumbnailQuality by repository.thumbnailQualityFlow.collectAsState(initial = DynamicThumbnail.TIER_AUTO)
    val detailImageQuality by repository.detailImageQualityFlow.collectAsState(initial = FurRepository.DETAIL_QUALITY_AUTO)
    // 图像引擎：重采样插值档位与高保真解码，同在全树注入一次
    val imageInterpolation by repository.imageInterpolationFlow.collectAsState(
        initial = FurRepository.IMAGE_INTERPOLATION_AUTO
    )
    val imageFidelity by repository.imageFidelityFlow.collectAsState(initial = false)
    val imageFidelityThumbnails by repository.imageFidelityThumbnailsFlow.collectAsState(initial = false)
    val hideBottomBarLabels by repository.hideBottomBarLabelsState.collectAsState()
    val knownFavoritesFlow = remember(appContext) {
        KnownFavoritesStore.getInstance(appContext).flow
    }
    val knownFavoriteIds by knownFavoritesFlow.collectAsState()
    val predictiveBackEnabled by repository.predictiveBackEnabledState.collectAsState()
    val galleryStyleConfig by repository.galleryStyleConfigState.collectAsState()

    CompositionLocalProvider(
        LocalThumbnailQuality provides thumbnailQuality,
        LocalDetailImageQuality provides detailImageQuality,
        LocalImageInterpolation provides imageInterpolation,
        LocalImageFidelity provides imageFidelity,
        LocalImageFidelityThumbnails provides imageFidelityThumbnails,
        LocalHideBottomBarLabels provides hideBottomBarLabels,
        LocalKnownFavoriteIds provides knownFavoriteIds,
        LocalPredictiveBackEnabled provides predictiveBackEnabled,
        com.furflix.app.ui.components.LocalGalleryStyleConfig provides galleryStyleConfig
    ) {
        // CF 验证处理：抓取链路命中拦截时全局处理。相位机分两段——挑战先走
        // 无 UI 的静默验证（CloudflareSilentVerifier，用户只看到顶部小横幅），
        // 失败或点横幅"人工过验证"才升级交互式对话框
        val cfPhase by com.furflix.app.data.remote.CloudflareGate.phase.collectAsState()
        (cfPhase as? com.furflix.app.data.remote.CloudflareGatePhase.Interactive)?.let { interactive ->
            com.furflix.app.ui.components.CloudflareGateDialog(
                url = interactive.url,
                onDismiss = { com.furflix.app.data.remote.CloudflareGate.cancel() }
            )
        }
        // Box 让全局迷你播放器能悬浮在 NavHost 之上、跨所有路由存活
        Box(modifier = Modifier.fillMaxSize()) {
        // CF 静默验证横幅悬浮在所有页面顶部(与迷你播放器同层),不拦截触摸
        com.furflix.app.ui.components.CloudflareSilentBanner(
            visible = cfPhase is com.furflix.app.data.remote.CloudflareGatePhase.Silent,
            onManualVerify = { com.furflix.app.data.remote.CloudflareGate.promoteToInteractive() },
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                .zIndex(2f)
        )
        val glassEnabled = LocalLiquidGlassConfig.current.enabled
        val activeTrackPostId by remember {
            PlaybackController.state.map { it.track?.postId }.distinctUntilChanged()
        }.collectAsState(initial = null)
        val currentEntry by navController.currentBackStackEntryAsState()
        val onOwnDetailPage = currentEntry?.destination?.route == Routes.POST_DETAIL &&
            currentEntry?.arguments?.getString("postId") == activeTrackPostId
        val showMiniPlayer = activeTrackPostId != null && !onOwnDetailPage
        val rootBackdrop = rememberLayerBackdrop()

        val navigateToMyPage: () -> Unit = {
            com.furflix.app.data.selection.SelectionStore.exit()
            mainViewModel.setSelectedTab(com.furflix.app.viewmodel.MainViewModel.TAB_PROFILE)
            navController.popBackStack(Routes.HOME, inclusive = false)
        }
        val emphasizedEasing = remember { androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f) }
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = if (glassEnabled && showMiniPlayer) Modifier.layerBackdrop(rootBackdrop) else Modifier,
            // 全局页面转场：Emphasized 缓动曲线 + 轻位移与微幅缩放；开启预测性返回时
            // pop 转场加大缩放幅度，便于 Android 14+ 预测性返回手势实时跟手预览
            enterTransition = {
                androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(300, easing = emphasizedEasing)
                ) + androidx.compose.animation.slideInHorizontally(
                    androidx.compose.animation.core.tween(300, easing = emphasizedEasing)
                ) { it / 12 } + androidx.compose.animation.scaleIn(
                    animationSpec = androidx.compose.animation.core.tween(300, easing = emphasizedEasing),
                    initialScale = 0.985f
                )
            },
            exitTransition = {
                androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(210, easing = emphasizedEasing)
                ) + androidx.compose.animation.slideOutHorizontally(
                    androidx.compose.animation.core.tween(210, easing = emphasizedEasing)
                ) { -it / 24 }
            },
            popEnterTransition = {
                androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(300, easing = emphasizedEasing)
                ) + androidx.compose.animation.slideInHorizontally(
                    androidx.compose.animation.core.tween(300, easing = emphasizedEasing)
                ) { if (predictiveBackEnabled) -it / 16 else -it / 24 } + androidx.compose.animation.scaleIn(
                    animationSpec = androidx.compose.animation.core.tween(300, easing = emphasizedEasing),
                    initialScale = if (predictiveBackEnabled) 0.96f else 0.985f
                )
            },
            popExitTransition = {
                androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(210, easing = emphasizedEasing)
                ) + androidx.compose.animation.slideOutHorizontally(
                    androidx.compose.animation.core.tween(210, easing = emphasizedEasing)
                ) { if (predictiveBackEnabled) it / 8 else it / 12 } + androidx.compose.animation.scaleOut(
                    animationSpec = androidx.compose.animation.core.tween(210, easing = emphasizedEasing),
                    targetScale = if (predictiveBackEnabled) 0.92f else 0.985f
                )
            }
        ) {
        composable(Routes.HOME) {
            HomeScreen(
                onNavigateToPost = { postId -> navController.navigate(Routes.postDetail(postId, "main")) },
                onNavigateToUser = { username -> navController.navigate(Routes.userProfile(username)) },
                onOpenUserTab = { username, tab ->
                    navController.navigate(Routes.userProfile(username, tab = tab))
                },
                onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                onNavigateToDownloads = { navController.navigate(Routes.DOWNLOADS) },
                onNavigateToFavoritesPost = { postId -> navController.navigate(Routes.postDetail(postId, "favorites")) },
                onOpenCollectedFavorites = { username ->
                    navController.navigate(Routes.userProfile(username, tab = "favorites"))
                },
                viewModel = mainViewModel,
                watchlistViewModel = watchlistViewModel
            )
        }

        composable(
            route = Routes.POST_DETAIL,
            arguments = listOf(
                navArgument("postId") { type = NavType.StringType },
                navArgument("source") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            val postId = backStackEntry.arguments?.getString("postId") ?: return@composable
            val source = backStackEntry.arguments?.getString("source") ?: "main"
            
            val submissions: List<com.furflix.app.data.model.Submission>
            val onLoadMore: () -> Unit
            // user_ 来源时持有共享 VM：文件夹直达“返回来源用户页并就地打开文件夹”复用它
            var sharedUserViewModel: com.furflix.app.viewmodel.UserViewModel? = null

            if (source.startsWith("user_")) {
                val username = source.removePrefix("user_")
                // 跨页面复用来源用户页的 VM（延续列表与分页）。getBackStackEntry 按
                // destination 匹配并返回栈顶 entry；文件夹直达等场景会为同一用户叠出
                // 多个 entry，被捕获的 entry 一旦弹出销毁，后续重组再访问其 ViewModel
                // 会抛 IllegalStateException——解析失败/已销毁时回落到详情自身 entry，
                // 销毁态翻转本身会驱动重组重新解析，访问窗口由此闭合
                val userProfileEntry = androidx.compose.runtime.remember(backStackEntry) {
                    runCatching { navController.getBackStackEntry(Routes.userProfile(username)) }.getOrNull()
                }
                // currentState 不可在组合内直读(Lint: LifecycleCurrentStateInComposition)，
                // 用 currentStateFlow 订阅销毁态，翻转即驱动重组重解析 owner
                val capturedEntryDestroyed = userProfileEntry?.lifecycle?.currentStateFlow
                    ?.collectAsState()?.value == androidx.lifecycle.Lifecycle.State.DESTROYED
                val vmOwner = androidx.compose.runtime.remember(userProfileEntry, capturedEntryDestroyed) {
                    userProfileEntry?.takeIf { !capturedEntryDestroyed } ?: backStackEntry
                }
                val userViewModel: com.furflix.app.viewmodel.UserViewModel = viewModel(
                    viewModelStoreOwner = vmOwner,
                    factory = com.furflix.app.viewmodel.UserViewModel.Factory(
                        androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application,
                        username
                    )
                )
                sharedUserViewModel = userViewModel
                val userTab = userViewModel.currentTab.collectAsState().value
                val userFavSearch = userViewModel.favoritesSearchState.collectAsState().value
                submissions = if (userTab == com.furflix.app.viewmodel.UserViewModel.TAB_FAVORITES && userFavSearch.active) {
                    userFavSearch.matches
                } else {
                    userViewModel.submissions.collectAsState().value
                }
                onLoadMore = {}
            } else if (source.startsWith("author_")) {
                // 从详情页「作者画廊」条带点入：source 后段是队列键（gallery~user 等），
                // Pager 数据源 = 共享作者画廊窗口（站点真实顺序），左右滑动即相邻上/下一件
                val feedKey = source.removePrefix("author_")
                val authorFeeds = mainViewModel.authorGalleryFeeds.collectAsState().value
                val authorFeed = authorFeeds[feedKey]
                submissions = authorFeed?.items.orEmpty()
                onLoadMore = { mainViewModel.extendAuthorGallery(feedKey) }
                LaunchedEffect(feedKey, postId) {
                    mainViewModel.locateAuthorGalleryByKey(feedKey, postId)
                }
            } else if (source == "favorites") {
                val favSearch = watchlistViewModel.favoritesSearchState.collectAsState().value
                submissions = if (favSearch.active) {
                    favSearch.matches
                } else {
                    watchlistViewModel.favoritesList.collectAsState().value
                }
                onLoadMore = {}
            } else if (source.startsWith("comic_")) {
                val comicStartId = source.removePrefix("comic_")
                val comicCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
                submissions = androidx.compose.runtime.remember(comicStartId) {
                    com.furflix.app.data.local.ComicSeriesCache.getInstance(comicCtx)
                        .peekByPostId(comicStartId)
                        ?.pages
                        .orEmpty()
                }
                onLoadMore = {}
            } else if (source.startsWith("tag_")) {
                val tag = source.removePrefix("tag_")
                val searchRoute = Routes.tagSearch("@keywords $tag")
                // 同 user_ 分支：解析失败/已销毁回落详情自身 entry，防跨页面 entry 竞态
                val tagSearchEntry = androidx.compose.runtime.remember(backStackEntry) {
                    runCatching { navController.getBackStackEntry(searchRoute) }.getOrNull()
                }
                val capturedTagEntryDestroyed = tagSearchEntry?.lifecycle?.currentStateFlow
                    ?.collectAsState()?.value == androidx.lifecycle.Lifecycle.State.DESTROYED
                val tagOwner = androidx.compose.runtime.remember(tagSearchEntry, capturedTagEntryDestroyed) {
                    tagSearchEntry?.takeIf { !capturedTagEntryDestroyed } ?: backStackEntry
                }
                val tagViewModel: com.furflix.app.viewmodel.TagSearchViewModel = viewModel(
                    viewModelStoreOwner = tagOwner,
                    factory = com.furflix.app.viewmodel.TagSearchViewModel.Factory(
                        androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application,
                        "@keywords $tag"
                    )
                )
                submissions = tagViewModel.submissions.collectAsState().value
                onLoadMore = {}
            } else {
                val selTab = mainViewModel.selectedTab.collectAsState().value
                val feedMode = mainViewModel.browseFeedMode.collectAsState().value
                submissions = when (selTab) {
                    MainViewModel.TAB_SEARCH -> mainViewModel.searchSubmissions.collectAsState().value
                    MainViewModel.TAB_BROWSE -> if (feedMode == com.furflix.app.data.model.BrowseFeedMode.FOLLOWING) {
                        mainViewModel.latestSubmissions.collectAsState().value
                    } else {
                        mainViewModel.browseSubmissions.collectAsState().value
                    }
                    else -> mainViewModel.browseSubmissions.collectAsState().value
                }
                onLoadMore = {}
            }

            PostDetailScreen(
                initialPostId = postId,
                submissions = submissions,
                sourceKey = source,
                onLoadMore = onLoadMore,
                onBack = { navController.popBackStack() },
                onNavigateToMyPage = navigateToMyPage,
                onAuthorClick = { username -> navController.navigate(Routes.userProfile(username)) },
                onNavigateToPost = { id -> navController.navigate(Routes.postDetail(id, source)) },
                onOpenInAuthorGallery = { id, feedKey ->
                    // 作者画廊内部跳转统一换成 author_ 源：Pager 才能拿到同一份相邻作品窗口
                    navController.navigate(Routes.postDetail(id, "author_$feedKey"))
                },
                onOpenFolder = { folder ->
                    // 文件夹链接自带所属用户：/gallery/{user}/folder/{id}/{slug}
                    val folderUsername = folder.href.substringAfter("/gallery/").substringBefore("/")
                        .ifEmpty { submissions.firstOrNull { it.id == postId }?.authorUsername.orEmpty() }
                    // 来源用户页就是该文件夹所属用户时：直接复用栈下用户页的 VM 打开
                    // 文件夹并返回——不在栈上再叠一个同目标 entry（叠出的同 destination
                    // entry 会让 getBackStackEntry 的栈顶匹配与已捕获 entry 弹压错位，
                    // 是 NavBackStackEntry ViewModel 跨页访问崩溃的根源）
                    val sameUserVm = if (source.startsWith("user_") &&
                        source.removePrefix("user_").equals(folderUsername, ignoreCase = true)
                    ) sharedUserViewModel else null
                    when {
                        folderUsername.isEmpty() -> Unit
                        sameUserVm != null -> {
                            sameUserVm.openFolder(folder)
                            navController.popBackStack()
                        }
                        else -> navController.navigate(Routes.userProfile(folderUsername, folder))
                    }
                },
                onTagClick = { tag ->
                    navController.navigate(Routes.tagSearch("@keywords $tag"))
                },
                onTagAppend = { tag ->
                    // 追加搜索：以来源列表的标签集为基础并入新标签，重开标签搜索；
                    // 来源是主搜索且无 @keywords 组时，退化为单标签搜索
                    val currentQuery = if (source.startsWith("tag_")) {
                        "@keywords ${source.removePrefix("tag_")}"
                    } else {
                        mainViewModel.searchQuery.value
                    }
                    val tokens = Regex("@keywords\\s+(.+)$").find(currentQuery)
                        ?.groupValues?.get(1)?.split(" ")
                        ?.filter { it.isNotEmpty() }?.toMutableList()
                        ?: mutableListOf()
                    if (tokens.none { it.removePrefix("!") == tag }) tokens.add(tag)
                    navController.navigate(Routes.tagSearch("@keywords ${tokens.joinToString(" ")}"))
                },
                onOpenComicReader = { id ->
                    navController.navigate(Routes.comicReader(id))
                },
                viewModel = mainViewModel
            )
        }

        composable(
            route = Routes.COMIC_READER,
            arguments = listOf(navArgument("postId") { type = NavType.StringType })
        ) { backStackEntry ->
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            val postId = backStackEntry.arguments?.getString("postId") ?: return@composable
            ComicWaterfallReaderScreen(
                startPostId = postId,
                viewModel = mainViewModel,
                onBack = { navController.popBackStack() },
                onOpenPostDetail = { id -> navController.navigate(Routes.postDetail(id, "comic_$postId")) },
                onNavigateToUser = { username -> navController.navigate(Routes.userProfile(username)) }
            )
        }

        composable(Routes.SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLogin = { navController.navigate(Routes.LOGIN) },
                onNavigateToAppearance = { navController.navigate(Routes.APPEARANCE_SETTINGS) },
                onNavigateToFilters = { navController.navigate(Routes.FILTERS_SETTINGS) },
                onNavigateToRecommendationProfile = { navController.navigate(Routes.RECOMMENDATION_PROFILE) },
                onNavigateToTranslation = { navController.navigate(Routes.TRANSLATION_SETTINGS) },
                onNavigateToPlaylists = { navController.navigate(Routes.PLAYLISTS) },
                onNavigateToAbout = { navController.navigate(Routes.ABOUT_DEVELOPER) },
                onNavigateToStorage = { navController.navigate(Routes.STORAGE_SETTINGS) },
                onNavigateToLogs = { navController.navigate(Routes.LOG_VIEWER) },
                viewModel = mainViewModel
            )
        }

        composable(Routes.STORAGE_SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            StorageScreen(
                onBack = { navController.popBackStack() },
                onNavigateToDownloads = {
                    if (!navController.popBackStack(Routes.DOWNLOADS, inclusive = false)) {
                        navController.navigate(Routes.DOWNLOADS) { launchSingleTop = true }
                    }
                },
                viewModel = mainViewModel
            )
        }

        composable(Routes.TRANSLATION_SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            com.furflix.app.translate.ui.TranslationSettingsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.PLAYLISTS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            PlaylistsScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LOG_VIEWER) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            com.furflix.app.ui.screens.LogViewerScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.ABOUT_DEVELOPER) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            AboutDeveloperScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.DOWNLOADS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            com.furflix.app.ui.screens.DownloadsScreen(
                onBack = { navController.popBackStack() },
                onNavigateToPost = { postId -> navController.navigate(Routes.postDetail(postId, "main")) },
                onNavigateToUser = { username -> navController.navigate(Routes.userProfile(username)) },
                onNavigateToStorage = {
                    if (!navController.popBackStack(Routes.STORAGE_SETTINGS, inclusive = false)) {
                        navController.navigate(Routes.STORAGE_SETTINGS) { launchSingleTop = true }
                    }
                }
            )
        }

        composable(Routes.APPEARANCE_SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            AppearanceSettingsScreen(
                onBack = { navController.popBackStack() },
                onNavigateToLiquidGlass = { navController.navigate(Routes.LIQUID_GLASS_SETTINGS) },
                initialFavoritesProvider = { watchlistViewModel.favoritesList.value }
            )
        }

        composable(Routes.LIQUID_GLASS_SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            LiquidGlassSettingsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.FILTERS_SETTINGS) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            FiltersScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.RECOMMENDATION_PROFILE) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            RecommendationProfileScreen(
                onBack = { navController.popBackStack() },
                onNavigateToTag = { tag -> navController.navigate(Routes.tagSearch("@keywords $tag")) },
                onNavigateToUser = { username -> navController.navigate(Routes.userProfile(username)) },
                onNavigateToFilters = { navController.navigate(Routes.FILTERS_SETTINGS) },
                onNavigateToPost = { id -> navController.navigate(Routes.postDetail(id, "main")) },
                viewModel = mainViewModel
            )
        }

        composable(Routes.LOGIN) {
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            LoginScreen(
                onBack = { navController.popBackStack() },
                onLoginSuccess = {
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                viewModel = mainViewModel
            )
        }

        composable(
            route = Routes.USER_PROFILE,
            arguments = listOf(
                navArgument("username") { type = NavType.StringType },
                navArgument("folderId") { type = NavType.StringType; defaultValue = "" },
                navArgument("folderName") { type = NavType.StringType; defaultValue = "" },
                navArgument("folderGroup") { type = NavType.StringType; defaultValue = "" },
                navArgument("folderHref") { type = NavType.StringType; defaultValue = "" },
                navArgument("folderCount") { type = NavType.StringType; defaultValue = "0" },
                navArgument("tab") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            val username = backStackEntry.arguments?.getString("username") ?: return@composable
            // 详情页 Folders 直达：带参进入时直接在该用户的文件夹内浏览
            val folderId = backStackEntry.arguments?.getString("folderId") ?: ""
            // tab 参数在 VM 构造时定死首屏 tab：不能再靠进页后的 LaunchedEffect
            // 补调 loadFavorites——VM init 的 NSFW 首帧会无条件 loadGallery，
            // 两个协程竞争后收藏 tab 会被覆盖回画廊。
            val initialTab = if (folderId.isNotEmpty()) {
                com.furflix.app.viewmodel.UserViewModel.TAB_GALLERY
            } else {
                when (backStackEntry.arguments?.getString("tab")) {
                    "favorites" -> com.furflix.app.viewmodel.UserViewModel.TAB_FAVORITES
                    "watching" -> com.furflix.app.viewmodel.UserViewModel.TAB_WATCHING
                    "watchers" -> com.furflix.app.viewmodel.UserViewModel.TAB_WATCHERS
                    "journals" -> com.furflix.app.viewmodel.UserViewModel.TAB_JOURNALS
                    else -> com.furflix.app.viewmodel.UserViewModel.TAB_GALLERY
                }
            }
            val userViewModel: com.furflix.app.viewmodel.UserViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                factory = com.furflix.app.viewmodel.UserViewModel.Factory(
                    androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application,
                    username,
                    initialTab,
                    // 文件夹直达由 openFolder 加载，避免画廊请求晚到覆盖文件夹
                    autoLoadInitial = folderId.isEmpty()
                )
            )
            if (folderId.isNotEmpty()) {
                val initialFolder = remember(folderId, backStackEntry) {
                    com.furflix.app.data.model.GalleryFolder(
                        id = folderId,
                        name = backStackEntry.arguments?.getString("folderName").orEmpty(),
                        group = backStackEntry.arguments?.getString("folderGroup").orEmpty(),
                        href = backStackEntry.arguments?.getString("folderHref").orEmpty(),
                        count = backStackEntry.arguments?.getString("folderCount")?.toIntOrNull() ?: 0
                    )
                }
                androidx.compose.runtime.LaunchedEffect(initialFolder) {
                    userViewModel.openFolder(initialFolder)
                }
            }
            UserProfileScreen(
                username = username,
                viewModel = userViewModel,
                mainViewModel = mainViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPost = { postId -> navController.navigate(Routes.postDetail(postId, "user_$username")) },
                onNavigateToUser = { user -> navController.navigate(Routes.userProfile(user)) },
                onNavigateToJournal = { id -> navController.navigate(Routes.journal(id)) }
            )
        }

        composable(
            route = Routes.JOURNAL,
            arguments = listOf(navArgument("journalId") { type = NavType.StringType })
        ) { backStackEntry ->
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            val journalId = backStackEntry.arguments?.getString("journalId") ?: return@composable
            val journalViewModel: com.furflix.app.viewmodel.JournalDetailViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                factory = com.furflix.app.viewmodel.JournalDetailViewModel.Factory(
                    androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application,
                    journalId
                )
            )
            JournalDetailScreen(
                journalId = journalId,
                viewModel = journalViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToMyPage = navigateToMyPage,
                onAuthorClick = { username -> navController.navigate(Routes.userProfile(username)) }
            )
        }

        composable(
            route = Routes.TAG_SEARCH,
            arguments = listOf(navArgument("tag") { type = NavType.StringType })
        ) { backStackEntry ->
            NonPredictiveBackFallback(enabled = !predictiveBackEnabled) { navController.popBackStack() }
            val tag = backStackEntry.arguments?.getString("tag") ?: return@composable
            val tagViewModel: com.furflix.app.viewmodel.TagSearchViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                factory = com.furflix.app.viewmodel.TagSearchViewModel.Factory(
                    androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application,
                    tag
                )
            )
            TagSearchScreen(
                tag = tag.replace("@keywords ", "").replace("%23", "#"),
                viewModel = tagViewModel,
                mainViewModel = mainViewModel,
                onBack = { navController.popBackStack() },
                onNavigateToPost = { postId -> navController.navigate(Routes.postDetail(postId, "tag_${tag.replace("@keywords ", "")}")) },
                onNavigateToUser = { user -> navController.navigate(Routes.userProfile(user)) },
                onOpenUserTab = { user, tab ->
                    navController.navigate(Routes.userProfile(user, tab = tab))
                },
                cardStats = mainViewModel.cardStats.collectAsState().value
            )
        }
        }

        // 全局迷你播放器：有当前曲目即悬浮显示。停在"本曲自己的详情页"时隐藏——
        // 那里已有完整播放面板，重复入口只会挡内容。
        if (showMiniPlayer) {
            MiniPlayerOverlay(
                backdrop = if (glassEnabled) rootBackdrop else null,
                onOpenTrack = { track ->
                    navController.navigate(Routes.postDetail(track.postId, "main"))
                }
            )
        }
        }
    }
}

/**
 * Registers a classic non-predictive [BackHandler] *before* destination content so that:
 * 1. When predictive back is OFF, this intercepts back before [NavHost]'s seekable
 *    `PredictiveBackHandler` and pops immediately without seekable preview animations.
 * 2. When predictive back is ON, this is disabled so [NavHost] drives native predictive back.
 * 3. Any in-page modal/overlay [BackHandler] composed inside the screen registers later
 *    (LIFO) and therefore always takes priority over this fallback.
 */
@Composable
private fun NonPredictiveBackFallback(
    enabled: Boolean,
    onBack: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onBack)
}
