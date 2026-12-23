package com.furflix.app.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import com.furflix.app.data.download.DownloadManager
import com.furflix.app.data.download.DownloadStatus
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import android.content.ClipData
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.model.Comment
import com.furflix.app.data.model.GalleryFolder
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.ui.components.CustomTabRow
import com.furflix.app.ui.components.CommentsSection
import com.furflix.app.ui.components.copyOnLongClick
import com.furflix.app.ui.components.copyTextToClipboard
import com.furflix.app.ui.components.DefaultHazeStyle
import com.furflix.app.ui.components.HtmlTextView
import com.furflix.app.ui.components.LocalHideBottomBarLabels
import com.furflix.app.ui.components.LocalThumbnailQuality
import com.furflix.app.ui.screens.GlassActionBar
import com.furflix.app.ui.screens.GlassActionItem
import com.furflix.app.ui.components.Particle
import com.furflix.app.ui.components.ProgressiveImageContent
import com.furflix.app.ui.components.PdfViewerScreen
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.ImageLoaderFactory
import com.furflix.app.data.local.DownloadHelper
import com.furflix.app.data.repository.FurRepository
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.furflix.app.ui.components.ZoomableImageViewer
import com.furflix.app.ui.components.StoryReader
import com.furflix.app.ui.components.FlashPlayerViewer
import com.furflix.app.ui.components.GifFrameViewer
import com.furflix.app.ui.components.VideoEmbedFullscreenViewer
import com.furflix.app.ui.components.VideoEmbedHeroContent
import com.furflix.app.ui.components.isVideoEmbedSubmission
import com.furflix.app.ui.components.openExternalVideoUrl
import com.furflix.app.ui.components.AudioHeroContent
import com.furflix.app.player.AudioTrack
import com.furflix.app.player.isAudioWork
import com.furflix.app.player.toAudioTrack
import com.furflix.app.ui.components.DocumentHeroContent
import com.furflix.app.ui.components.DocumentViewerScreen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalView
import com.furflix.app.ui.glass.LiquidGlassAmbientBackground
import com.furflix.app.ui.glass.LiquidGlassIconButton
import com.furflix.app.ui.glass.LiquidGlassStatItem
import com.furflix.app.ui.glass.LiquidGlassStatsBar
import com.furflix.app.ui.glass.LocalGlassBackdrop
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import com.furflix.app.ui.theme.*
import com.furflix.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationDisplayMode
import com.furflix.app.translate.data.TranslationPriority
import com.furflix.app.translate.ui.LocalTagTranslationEnabled
import com.furflix.app.translate.ui.LocalTranslationActive
import com.furflix.app.translate.ui.LocalTranslationScrolling
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.TranslatableAutoEffect
import com.furflix.app.translate.ui.TranslatableText
import com.furflix.app.translate.ui.TranslationCaption
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationIconButton
import com.furflix.app.translate.ui.rememberTranslationEntry
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.translate.ui.rememberViewportVisibility
import com.furflix.app.translate.ui.trackViewportVisibility
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.furflix.app.translate.ui.translationErrorBase
import com.furflix.app.translate.ui.translationErrorText

private val DetailTilePlaceholder = ColorPainter(DarkSurfaceVariant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostDetailScreen(
    initialPostId: String,
    submissions: List<Submission>,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
    onNavigateToMyPage: (() -> Unit)? = null,
    sourceKey: String = "main",
    onAuthorClick: (String) -> Unit = {},
    onNavigateToPost: (String) -> Unit = {},
    // 从作者画廊条带点入相邻作品：以作者画廊队列（feedKey）作为 Pager 数据源，
    // 否则新详情页只有单件作品，左右滑动无法切到相邻作品
    onOpenInAuthorGallery: (postId: String, feedKey: String) -> Unit = { id, _ -> onNavigateToPost(id) },
    onTagClick: (String) -> Unit = {},
    onTagAppend: (String) -> Unit = {},
    onOpenFolder: (GalleryFolder) -> Unit = {},
    onOpenComicReader: (String) -> Unit = {},
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    // 双栏决策：偏好优先；auto 时屏宽 ≥600dp（平板/横屏）启用左图右文
    val detailRepository = remember { FurRepository.getInstance(context) }
    val detailLayoutPref by detailRepository.detailLayoutFlow.collectAsState(initial = FurRepository.DETAIL_LAYOUT_AUTO)
    val detailSplit by detailRepository.detailSplitFlow.collectAsState(initial = FurRepository.DETAIL_SPLIT_DEFAULT)
    val twoPane = when (detailLayoutPref) {
        FurRepository.DETAIL_LAYOUT_DUAL -> true
        FurRepository.DETAIL_LAYOUT_SINGLE -> false
        else -> LocalConfiguration.current.screenWidthDp >= 600
    }

    // 翻译功能：页面级标签开关（初始值来自全局设置；存在即完全接管本页）
    val translationPrefs = rememberTranslationPrefs()
    val tagTranslateToggle = remember(translationPrefs.tagsAuto) { mutableStateOf(translationPrefs.tagsAuto) }

    val foundInList = submissions.any { it.id == initialPostId }
    val effectiveSubmissions = remember(submissions, initialPostId) {
        if (foundInList) submissions.distinctBy { it.id } else {
            listOf(Submission(id = initialPostId, title = "", author = "", thumbnailUrl = "", fullImageUrl = "", description = "", tags = emptyList()))
        }
    }

    val initialIndex = remember(effectiveSubmissions) {
        effectiveSubmissions.indexOfFirst { it.id == initialPostId }.takeIf { it >= 0 } ?: 0
    }

    // 可播放队列：当前分页列表里的全部音频作品。播放器的上一首/下一首按此顺序走，
    // 于是"在画师作品流里连着听"成为默认行为，无需额外建歌单。
    val audioQueue = remember(effectiveSubmissions) {
        effectiveSubmissions.filter { it.isAudioWork() }.map { it.toAudioTrack() }
    }

    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { effectiveSubmissions.size.coerceAtLeast(1) }
    )

    // 离开本页再返回时（去用户页/设置/点别的作品）Pager 可能被重建，且列表可能短暂为空
    // —— pageCount 一旦塌到 1，Pager 会把当前页钳成 0，数据回来后也回不去，表现就是
    // "返回后回到第一张图"。这里按 **postId** 记住离开前看的那一件（不按 index：列表
    // 内容变化时 index 会指错作品），数据到位后恢复一次；恢复完成前不跟随 currentPage
    // 记录，否则异步补齐的列表会用 0 号条目覆盖目标 id（作者画廊队列就是这条路径）。
    var lastViewedPostId by rememberSaveable { mutableStateOf(initialPostId) }
    var restorePending by remember { mutableStateOf(true) }
    LaunchedEffect(effectiveSubmissions, foundInList) {
        if (!restorePending || !foundInList) return@LaunchedEffect
        val target = effectiveSubmissions.indexOfFirst { it.id == lastViewedPostId }
        if (target < 0) return@LaunchedEffect
        if (target != pagerState.currentPage) pagerState.scrollToPage(target)
        restorePending = false
    }
    LaunchedEffect(pagerState.currentPage, effectiveSubmissions, restorePending, foundInList) {
        if (restorePending || !foundInList) return@LaunchedEffect
        effectiveSubmissions.getOrNull(pagerState.currentPage)?.id?.let { lastViewedPostId = it }
    }

    val selectedMainTab by viewModel.selectedTab.collectAsState()
    val browseFeedMode by viewModel.browseFeedMode.collectAsState()
    val preferredTags by viewModel.preferredTags.collectAsState()
    val avoidedTags by viewModel.avoidedTags.collectAsState()
    val effectiveReturnSource = if (sourceKey == "main") {
        if (selectedMainTab == MainViewModel.TAB_BROWSE) {
            if (browseFeedMode == com.furflix.app.data.model.BrowseFeedMode.FOLLOWING) "main_tab_following"
            else "main_tab_browse"
        } else {
            "main_tab_$selectedMainTab"
        }
    } else sourceKey

    LaunchedEffect(pagerState.settledPage, effectiveSubmissions, effectiveReturnSource) {
        val settledId = effectiveSubmissions.getOrNull(pagerState.settledPage)?.id ?: return@LaunchedEffect
        com.furflix.app.ui.components.DetailReturnSync.record(
            sourceKey = effectiveReturnSource,
            initialPostId = initialPostId,
            lastPostId = settledId
        )
    }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage >= effectiveSubmissions.size - 3) {
            onLoadMore()
        }
    }

    // 相邻全图预取延迟到停稳后 900ms 且受 pagerState.settledPage 生命周期约束：
    // 当前主图与作者画廊缩略图先吃满连接池，快速滑动或返回列表即刻取消
    LaunchedEffect(pagerState.settledPage, effectiveSubmissions) {
        delay(900L)
        for (p in intArrayOf(pagerState.settledPage - 1, pagerState.settledPage + 1)) {
            effectiveSubmissions.getOrNull(p)?.id?.let { viewModel.prefetchSubmissionSuspend(it) }
        }
    }

    BackHandler(enabled = !com.furflix.app.ui.theme.LocalPredictiveBackEnabled.current) { onBack() }

    var audioScrubbing by remember { mutableStateOf(false) }
    var fullscreenOverlayCount by remember { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
    HorizontalPager(
        state = pagerState,
        key = { index ->
            effectiveSubmissions.getOrNull(index)?.id?.takeIf { it.isNotBlank() } ?: "idx_$index"
        },
        userScrollEnabled = !audioScrubbing && fullscreenOverlayCount == 0
    ) { page ->
        val currentPostId = effectiveSubmissions.getOrNull(page)?.id ?: initialPostId

        LaunchedEffect(currentPostId) {
            val hadCachedDetail = viewModel.submissionDetails.value.containsKey(currentPostId)
            viewModel.loadSubmission(currentPostId)
            // 仅当进入时命中预取/内存缓存，才在后台复核收藏状态；冷加载已抓取最新远端 HTML，避免双发 /view/ 请求
            if (hadCachedDetail) {
                viewModel.syncSubmissionFromRemote(currentPostId)
            }
        }

        // 按页隔离订阅：只响应当前作品 ID 的详情/加载/错误/下载变化，避免其他页面或卡片统计预取触发整页重组
        val initialSubmission = remember(currentPostId) { viewModel.peekSubmission(currentPostId) }
        val submission by remember(currentPostId) {
            viewModel.submissionDetails.map { it[currentPostId] }.distinctUntilChanged()
        }.collectAsState(initial = initialSubmission)
        val initialPostError = remember(currentPostId) { viewModel.peekSubmissionError(currentPostId) }
        val postError by remember(currentPostId) {
            viewModel.submissionErrors.map { it[currentPostId] }.distinctUntilChanged()
        }.collectAsState(initial = initialPostError)
        val clearanceEpoch by com.furflix.app.data.remote.CloudflareGate.clearanceEpoch.collectAsState()
        LaunchedEffect(clearanceEpoch) {
            if (clearanceEpoch > 0 && submission == null && postError != null) {
                viewModel.loadSubmission(currentPostId, forceRetry = true)
            }
        }
        // 列表条目携带的真实缩略图 URL（卡片已加载，可作详情页占位）
        val listThumbnailUrl = effectiveSubmissions.getOrNull(page)
            ?.thumbnailUrl?.takeIf { it.isNotEmpty() }
        val hazeState = remember { HazeState() }
        val scrollState = rememberScrollState()
        // 评论图标跳转评论区：采集滚动视口与 Tab 行的 LayoutCoordinates，
        // 点击时以视口相对坐标换算内容偏移再滚动（单栏/双栏各自成立，不重复累加 scrollState.value）
        var scrollViewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var tabsCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        // 评论跳转请求计数：点击评论图标自增，驱动两帧重排后的滚动（见 StatsRow）
        var commentJumpRequest by remember { mutableIntStateOf(0) }
        var showZoom by remember { mutableStateOf(false) }
        var showVideoEmbed by remember { mutableStateOf(false) }
        var showDocumentViewer by remember { mutableStateOf(false) }
        var showPdfViewer by remember { mutableStateOf(false) }
        // 「从作品描述查看故事」：把作品描述（HTML）当正文送进文档查看器
        var showDescriptionStory by remember { mutableStateOf(false) }
        val hasFullscreenOverlay = showZoom || showVideoEmbed || showDocumentViewer || showPdfViewer || showDescriptionStory
        DisposableEffect(hasFullscreenOverlay) {
            if (hasFullscreenOverlay) {
                fullscreenOverlayCount++
                onDispose { fullscreenOverlayCount = (fullscreenOverlayCount - 1).coerceAtLeast(0) }
            } else {
                onDispose { }
            }
        }
        val initialDownloadTask = remember(currentPostId) { DownloadManager.peekTaskForSubmission(currentPostId) }
        val myDownloadTask by remember(currentPostId) {
            DownloadManager.tasks.map { list -> list.lastOrNull { it.submissionId == currentPostId } }.distinctUntilChanged()
        }.collectAsState(initial = initialDownloadTask)
        var downloadCompletedRecently by remember { mutableStateOf(false) }

        // 纯本地前台停留时长与秒退采集：仅在详情已加载且 Pager 停稳在本页、应用处于前台时计时，
        // 排除网络加载等待与横滑路过；收藏/下载/放大/阅读/播放音频/点作者标签等任一互动均通过
        // engagedSync 同步标记（避免点完收藏立刻按返回时 LaunchedEffect 尚未执行导致误判秒退）。
        var initialFavorited by remember(currentPostId) { mutableStateOf<Boolean?>(null) }
        var hasEngaged by remember(currentPostId) { mutableStateOf(false) }
        val engagedSync = remember(currentPostId) { booleanArrayOf(false) }
        val markEngaged: () -> Unit = {
            engagedSync[0] = true
            hasEngaged = true
        }
        LaunchedEffect(submission?.id, submission?.isFavorited, myDownloadTask != null, showZoom, showVideoEmbed, showDocumentViewer, showPdfViewer, showDescriptionStory) {
            val loaded = submission ?: return@LaunchedEffect
            if (initialFavorited == null) initialFavorited = loaded.isFavorited
            if (loaded.isFavorited && initialFavorited == false) markEngaged()
            if (myDownloadTask != null || showZoom || showVideoEmbed || showDocumentViewer || showPdfViewer || showDescriptionStory) {
                markEngaged()
            }
        }
        LaunchedEffect(currentPostId) {
            com.furflix.app.player.PlaybackController.state
                .collect { ps ->
                    if (ps.isPlaying && ps.track?.postId == currentPostId) {
                        markEngaged()
                    }
                }
        }
        val latestSub by rememberUpdatedState(submission)
        val latestEngaged by rememberUpdatedState(hasEngaged)
        val isSettledHere = pagerState.settledPage == page
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(currentPostId, submission != null, isSettledHere, lifecycleOwner) {
            if (submission == null || !isSettledHere) {
                onDispose { }
            } else {
                var accumulatedMs = 0L
                var resumedAtMs = if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    android.os.SystemClock.elapsedRealtime()
                } else {
                    0L
                }
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            if (resumedAtMs == 0L) resumedAtMs = android.os.SystemClock.elapsedRealtime()
                        }
                        Lifecycle.Event.ON_PAUSE -> {
                            if (resumedAtMs > 0L) {
                                accumulatedMs += (android.os.SystemClock.elapsedRealtime() - resumedAtMs).coerceAtLeast(0L)
                                resumedAtMs = 0L
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    if (resumedAtMs > 0L) {
                        accumulatedMs += (android.os.SystemClock.elapsedRealtime() - resumedAtMs).coerceAtLeast(0L)
                    }
                    latestSub?.let { loaded ->
                        val engagedNow = engagedSync[0] || latestEngaged || scrollState.value > 260
                        viewModel.recordSubmissionDwell(loaded, accumulatedMs, engagedNow)
                    }
                }
            }
        }

        // 勾选反馈与真实结果挂钩：任务完成亮 4 秒，失败显示可重试的错误态
        LaunchedEffect(myDownloadTask?.id, myDownloadTask?.status) {
            if (myDownloadTask?.status == DownloadStatus.COMPLETED) {
                downloadCompletedRecently = true
                kotlinx.coroutines.delay(4000)
                downloadCompletedRecently = false
            }
        }
        val downloadRegistryVersion by com.furflix.app.data.local.DownloadedMediaRegistry.version.collectAsState()
        val alreadyDownloaded = remember(currentPostId, downloadRegistryVersion, downloadCompletedRecently) {
            downloadCompletedRecently || com.furflix.app.data.local.DownloadedMediaRegistry.lookup(currentPostId) != null
        }
        val downloadFailed = myDownloadTask?.status == DownloadStatus.FAILED
        val downloadBusy = myDownloadTask?.status == DownloadStatus.QUEUED ||
            myDownloadTask?.status == DownloadStatus.RUNNING
        val downloadProgressPercent = myDownloadTask?.takeIf { downloadBusy && it.totalBytes > 0L }?.let { task ->
            ((task.bytes * 100L) / task.totalBytes).toInt().coerceIn(0, 99)
        }
        val downloadIcon = when {
            downloadCompletedRecently -> Icons.Default.Check
            downloadFailed -> Icons.Default.ErrorOutline
            alreadyDownloaded && !downloadBusy -> Icons.Default.DownloadDone
            else -> Icons.Default.Download
        }
        val triggerDownload: (Submission) -> Unit = { sub ->
            markEngaged()
            if (isVideoEmbedSubmission(sub)) {
                openExternalVideoUrl(
                    context,
                    sub.externalUrl.ifBlank { "https://www.furaffinity.net/view/$currentPostId/" }
                )
            } else if (sub.fullImageUrl.isNotEmpty() || sub.fileUrl.isNotEmpty()) {
                val failed = myDownloadTask?.takeIf { it.status == DownloadStatus.FAILED }
                when {
                    failed != null -> DownloadManager.retry(failed.id)
                    !downloadBusy -> viewModel.downloadImage(sub)
                    else -> Unit
                }
            }
        }

        // 点空白处切换底栏显隐：tap 不被子级 clickable 消费时冒泡到这里
        // （图片/按钮/卡片等可点元素不受影响），沉浸式看图再点一下唤回。
        // 默认隐藏：进入详情页先给满屏画面，点一下才唤出操作栏。
        var bottomBarVisible by remember { mutableStateOf(false) }
        val isActiveDetailPage = pagerState.currentPage == page && !pagerState.isScrollInProgress
        CompositionLocalProvider(
            LocalTranslationActive provides isActiveDetailPage,
            LocalTranslationScrolling provides scrollState.isScrollInProgress
        ) {
        val glassConfig = LocalLiquidGlassConfig.current
        val glassEnabled = glassConfig.enabled
        val themeAccent = MaterialTheme.colorScheme.primary
        val wallpaperState = com.furflix.app.ui.theme.LocalThemeWallpaperState.current
        val hasCustomBackdrop = glassEnabled || wallpaperState.hasActiveWallpaper
        val wallpaperRenderKey = wallpaperState.renderKey
        val ambientBackdrop = rememberLayerBackdrop(
            staticKey = listOf(glassConfig.ambientBackdrop, glassConfig.tint, themeAccent, wallpaperRenderKey)
        )
        val effectiveInnerBackdrop = if (glassEnabled) ambientBackdrop else LocalGlassBackdrop.current
        val pageBackdrop = rememberLayerBackdrop()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hasCustomBackdrop) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                .pointerInput(Unit) {
                    detectTapGestures { bottomBarVisible = !bottomBarVisible }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .conditionalHazeSource(hazeState, glassEnabled)
                    .then(if (glassEnabled) Modifier.layerBackdrop(pageBackdrop) else Modifier)
            ) {
                if (glassEnabled) {
                    LiquidGlassAmbientBackground(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(ambientBackdrop)
                    )
                }
                CompositionLocalProvider(LocalGlassBackdrop provides effectiveInnerBackdrop) {
                Column(modifier = Modifier.fillMaxSize()) {

                val sub = submission
                if (sub == null && postError != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        com.furflix.app.ui.components.ErrorState(
                            message = postError.orEmpty(),
                            retryLabel = stringResource(R.string.action_retry),
                            onRetry = { viewModel.loadSubmission(currentPostId, forceRetry = true) }
                        )
                    }
                } else if (sub == null) {
                    // 首屏骨架（含首帧尚在 LaunchedEffect 触发前与加载中全阶段，彻底杜绝黑屏空白）
                    if (twoPane) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .weight(detailSplit.toFloat())
                                    .fillMaxHeight()
                                    .padding(16.dp)
                            ) {
                                com.furflix.app.ui.components.SkeletonCard(ratio = 4f / 3f)
                            }
                            Column(
                                modifier = Modifier
                                    .weight((100 - detailSplit).toFloat())
                                    .padding(horizontal = 20.dp, vertical = 20.dp)
                            ) {
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.65f, height = 24.dp)
                                Spacer(modifier = Modifier.height(14.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.45f, height = 18.dp)
                                Spacer(modifier = Modifier.height(18.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.9f, height = 14.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.78f, height = 14.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.55f, height = 14.dp)
                            }
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            com.furflix.app.ui.components.SkeletonCard(ratio = 4f / 3f)
                            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.6f, height = 24.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.9f, height = 14.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                com.furflix.app.ui.components.SkeletonLine(widthFraction = 0.75f, height = 14.dp)
                            }
                        }
                    }
                } else {
                    // 「从作品描述查看故事」入口：仅当描述非空、本作品是文档/store 类，
                    // 且正文尚未随作品一起取到时提供（正文写进描述的多见于 store）。
                    // 小说类（.txt）的正文在文件里、描述只是一句简介，此时该入口点开
                    // 只会显示那一行简介（用户反馈"故事内显示不全只有一行"），正文请走
                    // 「阅读文档」/「正文」标签——故 storyText 已到手时不再提供本入口。
                    val descriptionStoryAction: (() -> Unit)? =
                        if (sub.description.isNotBlank() && sub.storyText.isBlank() &&
                            (isStoreDocumentSubmission(sub) || isPdfSubmission(sub))
                        ) {
                            {
                                markEngaged()
                                showDescriptionStory = true
                            }
                        } else null
                    // 信息栏提为局部 Composable lambda，单栏/双栏共用同一份内容；
                    // 编译器会包成 rememberComposableLambda，内部 remember 状态稳定。
                    val detailBody: @Composable (Modifier) -> Unit = { bodyModifier ->
                        Column(modifier = bodyModifier) {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp)
                            ) {
                            // Tab state lives up here so the stats bar can jump
                            // straight to the Comments tab.
                            var selectedTab by remember { mutableIntStateOf(0) }
                            // 右栏「简介/详细信息/评论」整栏折叠态（K-005）。
                            // 默认展开:该栏是详情页主内容,收起会让首屏只剩图片;
                            // 折叠按钮供想专注看图的用户收起。
                            var detailsExpanded by remember { mutableStateOf(true) }

                            Spacer(modifier = Modifier.height(16.dp))

                            // ── Title（双语翻译：原文恒显，译文按类别显示方式跟进）──
                            if (sub.title.isNotBlank()) {
                                val titleEntry = rememberTranslationEntry(
                                    key = sub.id,
                                    text = sub.title,
                                    category = TranslationCategory.TITLE,
                                    singleRequest = true
                                )
                                TranslatableAutoEffect(
                                    entry = titleEntry,
                                    prefs = translationPrefs,
                                    priority = TranslationPriority.VIEWPORT_PRIMARY
                                )
                                val titleState by titleEntry.state.collectAsStateWithLifecycle()
                                val titleSuccess = titleState as? TranslationUiState.Success
                                val titleMode = translationPrefs.displayMode(TranslationCategory.TITLE)
                                val titleTranslationVisible = titleSuccess != null && titleSuccess.showing
                                Row(verticalAlignment = Alignment.Top) {
                                    SelectionContainer(modifier = Modifier.weight(1f)) {
                                        Column {
                                            Text(
                                                text = if (titleTranslationVisible &&
                                                    titleMode == TranslationDisplayMode.TRANSLATION_ONLY
                                                ) {
                                                    titleSuccess.translated
                                                } else {
                                                    sub.title
                                                },
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                            if (titleTranslationVisible &&
                                                titleMode == TranslationDisplayMode.BILINGUAL &&
                                                titleSuccess.translated.isNotBlank() &&
                                                titleSuccess.translated != sub.title
                                            ) {
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = titleSuccess.translated,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = Color.White.copy(alpha = 0.72f)
                                                )
                                            }
                                        }
                                    }
                                    if (translationPrefs.enabled) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        TranslationIconButton(entry = titleEntry, enabled = true)
                                    }
                                }
                            }

                            // Accent underline
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Cyan, Pink)
                                        )
                                    )
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            // ── Author card ─────────────────────────────────
                            if (sub.author.isNotEmpty()) {
                                AuthorCard(
                                    sub = sub,
                                    onAuthorClick = { username ->
                                        markEngaged()
                                        onAuthorClick(username)
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            // ── Author gallery：列表来源/总数/相邻作品全部取自详情页
                            //    minigallery（主画廊 / Scraps / 文件夹），与「从条带点进去的
                            //    详情页 Pager」共用同一份窗口队列：条带据真实页码定位，
                            //    Pager 据同队列拿到相邻作品 ──
                            val galleryAuthorKey = sub.authorUsername.ifEmpty { sub.author }
                            val localSeed = remember(effectiveSubmissions, galleryAuthorKey) {
                                effectiveSubmissions.filter {
                                    it.authorUsername.equals(galleryAuthorKey, ignoreCase = true)
                                }
                            }
                            if (galleryAuthorKey.isNotEmpty()) {
                                val gallerySource = remember(galleryAuthorKey, sub.galleryHref) {
                                    com.furflix.app.data.model.authorGallerySource(
                                        galleryAuthorKey,
                                        sub.galleryHref
                                    )
                                }
                                val initialAuthorFeed = remember(gallerySource.feedKey) {
                                    viewModel.peekAuthorGalleryFeed(gallerySource.feedKey)
                                }
                                val authorFeed by remember(gallerySource.feedKey) {
                                    viewModel.authorGalleryFeeds.map { it[gallerySource.feedKey] }.distinctUntilChanged()
                                }.collectAsState(initial = initialAuthorFeed)
                                val galleryCardStats by viewModel.cardStats.collectAsState()
                                AuthorGallerySection(
                                    feedKey = gallerySource.feedKey,
                                    currentPostId = currentPostId,
                                    feed = authorFeed,
                                    fallbackItems = localSeed,
                                    cardStats = galleryCardStats,
                                    onEnsureLoaded = {
                                        viewModel.locateAuthorGallery(
                                            gallerySource,
                                            currentPostId,
                                            sub.galleryTotal,
                                            listOf(sub.olderPostId, sub.newerPostId)
                                                .filter { it.isNotBlank() }
                                        )
                                    },
                                    onExtend = { viewModel.extendAuthorGallery(gallerySource.feedKey) },
                                    onOpenItem = { item ->
                                        onOpenInAuthorGallery(item.id, gallerySource.feedKey)
                                    }
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                            }

                            // ── Smart Comic / Series Waterfall Reader Banner (above the fold!) ─
                            val seriesAuthorFeedItems by remember(sub.authorUsername) {
                                val slug = sub.authorUsername
                                viewModel.authorGalleryFeeds.map { feeds ->
                                    if (slug.isBlank()) emptyList()
                                    else feeds.entries
                                        .filter { it.key.contains(slug, ignoreCase = true) }
                                        .flatMap { it.value.items }
                                }.distinctUntilChanged()
                            }.collectAsState(initial = emptyList())
                            val seriesHint = remember(sub.id, sub.title, sub.description, sub.folders, seriesAuthorFeedItems.size) {
                                com.furflix.app.data.model.ComicSeriesParser.detectSeriesHint(sub, seriesAuthorFeedItems)
                            }
                            if (seriesHint != null) {
                                ComicSeriesWaterfallBanner(
                                    hint = seriesHint,
                                    onClick = {
                                        markEngaged()
                                        onOpenComicReader(currentPostId)
                                    }
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            // ── Tabs index plan（小说正文存在时插入为首 tab）──
                            // 评论恒为末位：统计栏跳评论区用 lastIndex，勿再硬编码下标
                            val hasStory = sub.storyText.isNotBlank()
                            val tabs = buildList {
                                if (hasStory) add(stringResource(R.string.post_story))
                                add(stringResource(R.string.post_description))
                                add(stringResource(R.string.post_meta_info))
                                add("${stringResource(R.string.post_comments)} (${sub.commentList.size})")
                            }
                            val tabIndexDescription = if (hasStory) 1 else 0
                            val tabIndexMeta = if (hasStory) 2 else 1
                            val tabIndexComments = tabs.lastIndex

                            // ── 作品详情分段（正文/简介/详细信息/评论，可优雅收起与展开）──
                            val detailsGlass = LocalLiquidGlassConfig.current.enabled
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { tabsCoords = it }
                            ) {
                                AnimatedContent(
                                    targetState = detailsExpanded,
                                    transitionSpec = {
                                        (fadeIn(tween(200)) togetherWith fadeOut(tween(140)))
                                            .using(SizeTransform(clip = false))
                                    },
                                    label = "detailSectionHeader"
                                ) { expanded ->
                                    if (expanded) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            CustomTabRow(
                                                tabs = tabs,
                                                selectedTab = selectedTab,
                                                onTabSelected = { selectedTab = it },
                                                compactText = hasStory,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .then(
                                                        if (detailsGlass) {
                                                            Modifier.liquidGlassChip(shape = CircleShape)
                                                        } else {
                                                            Modifier
                                                                .clip(RoundedCornerShape(12.dp))
                                                                .background(ChipBackground)
                                                                .border(1.dp, ChipBorder, RoundedCornerShape(12.dp))
                                                        }
                                                    )
                                                    .clickable { detailsExpanded = false }
                                            ) {
                                                Icon(
                                                    Icons.Default.KeyboardArrowUp,
                                                    contentDescription = stringResource(R.string.post_details_collapse),
                                                    tint = SubtleGray,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (detailsGlass) {
                                                        Modifier.liquidGlassCard(baseCorner = 15.dp)
                                                    } else {
                                                        Modifier
                                                            .clip(RoundedCornerShape(14.dp))
                                                            .background(ChipBackground)
                                                            .border(1.dp, ChipBorder, RoundedCornerShape(14.dp))
                                                    }
                                                )
                                                .clickable { detailsExpanded = true }
                                                .padding(horizontal = 14.dp, vertical = 11.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Description,
                                                contentDescription = null,
                                                tint = SubtleGray,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.post_details_section_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = DarkOnSurface,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (sub.commentList.isNotEmpty()) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.post_details_comments_count,
                                                        sub.commentList.size
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SubtleGray
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Icon(
                                                Icons.Default.KeyboardArrowDown,
                                                contentDescription = stringResource(R.string.post_details_expand),
                                                tint = SubtleGray,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                AnimatedVisibility(
                                    visible = detailsExpanded,
                                    enter = fadeIn(tween(220)) + expandVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    ),
                                    exit = fadeOut(tween(150)) + shrinkVertically(
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Spacer(modifier = Modifier.height(16.dp))
                                        AnimatedContent(
                                            targetState = selectedTab,
                                            transitionSpec = {
                                                (fadeIn(tween(190)) togetherWith fadeOut(tween(120)))
                                                    .using(SizeTransform(clip = false))
                                            },
                                            label = "detailTabBody"
                                        ) { tab ->
                                            when {
                                                hasStory && tab == 0 -> StoryReader(sub = sub)
                                                tab == tabIndexDescription -> DescriptionContent(
                                                    sub = sub,
                                                    onAuthorClick = onAuthorClick,
                                                    onNavigateToPost = onNavigateToPost
                                                )
                                                tab == tabIndexMeta -> MetaInfoContent(sub)
                                                else -> CommentsContent(
                                                    comments = sub.commentList,
                                                    onAuthorClick = onAuthorClick
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            // ── Info chips ──────────────────────────────────
                            InfoChipsRow(sub)

                            Spacer(modifier = Modifier.height(16.dp))

                            // ── Stats bar ───────────────────────────────────
                            val jumpDensity = LocalDensity.current
                            val statusBarTopPx = WindowInsets.statusBars.getTop(jumpDensity)
                            val commentJumpMarginPx = statusBarTopPx + with(jumpDensity) { 12.dp.toPx() }
                            StatsRow(
                                sub = sub,
                                onToggleFavorite = {
                                    if (!sub.isFavorited) markEngaged()
                                    viewModel.toggleFavorite(currentPostId)
                                },
                                downloadIcon = if (isVideoEmbedSubmission(sub)) Icons.Default.OpenInNew else downloadIcon,
                                downloadActive = !isVideoEmbedSubmission(sub) && (alreadyDownloaded || downloadBusy),
                                downloadFailed = !isVideoEmbedSubmission(sub) && downloadFailed,
                                downloadLabel = when {
                                    isVideoEmbedSubmission(sub) -> stringResource(R.string.link_open)
                                    downloadFailed -> stringResource(R.string.action_retry)
                                    downloadBusy -> downloadProgressPercent?.let { "$it%" } ?: "…"
                                    alreadyDownloaded -> stringResource(R.string.post_downloaded_short)
                                    else -> stringResource(R.string.cd_download)
                                },
                                onDownloadClick = { triggerDownload(sub) },
                                onCommentsClick = {
                                    markEngaged()
                                    detailsExpanded = true
                                    selectedTab = tabIndexComments
                                    commentJumpRequest++
                                }
                            )

                            // 评论跳转的滚动落点：使用视口与 Tab 锚点的相对坐标计算内容偏移，
                            // 并在折叠区展开或 Tab 切换动画引起 maxValue 变化后补正（不打断用户手势）。
                            LaunchedEffect(commentJumpRequest) {
                                if (commentJumpRequest == 0) return@LaunchedEffect
                                fun computeTarget(): Int? {
                                    val vp = scrollViewportCoords ?: return null
                                    val tc = tabsCoords ?: return null
                                    if (!vp.isAttached || !tc.isAttached) return null
                                    val relY = vp.localPositionOf(tc, Offset.Zero).y
                                    return (scrollState.value + relY - commentJumpMarginPx)
                                        .roundToInt()
                                        .coerceAtLeast(0)
                                }
                                withFrameNanos { }
                                withFrameNanos { }
                                var target = computeTarget() ?: return@LaunchedEffect
                                scrollState.animateScrollTo(target)
                                if (target > scrollState.maxValue && abs(scrollState.value - scrollState.maxValue) <= 6) {
                                    val expanded = withTimeoutOrNull(450L) {
                                        snapshotFlow { scrollState.maxValue }.first { it >= target }
                                    }
                                    if (expanded != null && !scrollState.isScrollInProgress) {
                                        withFrameNanos { }
                                        target = computeTarget() ?: target
                                        scrollState.animateScrollTo(target)
                                    }
                                }
                                val settledAt = scrollState.value
                                delay(220L)
                                if (!scrollState.isScrollInProgress && abs(scrollState.value - settledAt) <= 4) {
                                    val refreshed = computeTarget()
                                    if (refreshed != null && abs(refreshed - scrollState.value) > 12) {
                                        scrollState.animateScrollTo(refreshed)
                                    }
                                }
                            }

                            // ── Date ────────────────────────────────────────
                            if (sub.date.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = MutedText,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    SelectionContainer {
                                        Text(
                                            text = sub.date,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MutedText
                                        )
                                    }
                                }
                            }

                            // ── Tags ────────────────────────────────────────
                            if (sub.tags.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(24.dp))
                                val preferAddedTmpl = stringResource(R.string.toast_tag_prefer_added)
                                val preferRemovedTmpl = stringResource(R.string.toast_tag_prefer_removed)
                                val avoidAddedTmpl = stringResource(R.string.toast_tag_avoid_added)
                                val avoidRemovedTmpl = stringResource(R.string.toast_tag_avoid_removed)
                                CompositionLocalProvider(
                                    LocalTagTranslationEnabled provides
                                        tagTranslateToggle.takeIf { translationPrefs.enabled }
                                ) {
                                    TagsSection(
                                        tags = sub.tags,
                                        preferredTags = preferredTags,
                                        avoidedTags = avoidedTags,
                                        onTagClick = { tag ->
                                            markEngaged()
                                            onTagClick(tag)
                                        },
                                        onTagAppend = onTagAppend,
                                        onTagSavePreset = {
                                            // 标签长按保存：查询词固定为该标签组，沿用当前筛选快照
                                            viewModel.addSearchPreset(
                                                "", "@keywords $it", viewModel.searchFilters.value
                                            )
                                        },
                                        onTogglePreferTag = { tag, currentlyPreferred ->
                                            if (currentlyPreferred) {
                                                viewModel.removeCustomPreferenceTag(tag)
                                                Toast.makeText(context, preferRemovedTmpl.format(tag), Toast.LENGTH_SHORT).show()
                                            } else {
                                                viewModel.upsertCustomPreferenceTag(tag, 2.5f)
                                                Toast.makeText(context, preferAddedTmpl.format(tag), Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onToggleAvoidTag = { tag, currentlyAvoided ->
                                            viewModel.setRecommendationTagSuppressed(tag, !currentlyAvoided)
                                            val msg = if (currentlyAvoided) avoidRemovedTmpl else avoidAddedTmpl
                                            Toast.makeText(context, msg.format(tag), Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))

                            // ── Folders（作品所属画廊文件夹，可直达文件夹浏览）──
                            // 位于标签下方：标签与文件夹同属"作品归类"信息，挨在一起
                            // 更符合扫读顺序（此前夹在信息 chips 与统计栏之间）。
                            if (sub.folders.isNotEmpty()) {
                                FoldersSection(folders = sub.folders, onOpenFolder = { folder ->
                                    markEngaged()
                                    onOpenFolder(folder)
                                })
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            Spacer(modifier = Modifier.height(150.dp))
                            }
                        }
                    }
                    val openExternalVideo: () -> Unit = {
                        openExternalVideoUrl(
                            context,
                            sub.externalUrl.ifBlank { "https://www.furaffinity.net/view/$currentPostId/" }
                        )
                    }
                    if (twoPane) {
                        // 宽屏：左侧大图占比可在设置里调（默认 65%），右侧信息栏独立滚动
                        Row(modifier = Modifier.weight(1f)) {
                            TwoPaneHeroImage(
                                sub = sub,
                                placeholderUrl = listThumbnailUrl,
                                audioQueue = audioQueue,
                                modifier = Modifier
                                    .weight(detailSplit.toFloat())
                                    // 左栏必须 fillMaxHeight：wrapContentHeight 会让
                                    // BoxWithConstraints 拿到无限高约束，fixedSized 的
                                    // matchParentSize 循环解析为 0 高——左栏整栏塌黑、
                                    // 主图只能靠放大镜全屏层看到（装机实测回归）。
                                    // 上下黑边观感本不存在：Fit + 深底即全屏查看器同款。
                                    .fillMaxHeight(),
                                onImageClick = { markEngaged(); showZoom = true },
                                onOpenVideoEmbed = { markEngaged(); showVideoEmbed = true },
                                onOpenExternalVideo = { markEngaged(); openExternalVideo() },
                                onOpenDocumentViewer = { markEngaged(); showDocumentViewer = true },
                                onOpenPdfViewer = { markEngaged(); showPdfViewer = true },
                                onReadDescription = descriptionStoryAction,
                                onAudioScrubbingChanged = { audioScrubbing = it }
                            )
                            detailBody(
                                Modifier
                                    .weight((100 - detailSplit).toFloat())
                                    .onGloballyPositioned { scrollViewportCoords = it }
                                    .verticalScroll(scrollState)
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .onGloballyPositioned { scrollViewportCoords = it }
                                .verticalScroll(scrollState)
                        ) {
                            // ── Hero image ──────────────────────────────────────
                            HeroImage(
                                sub,
                                placeholderUrl = listThumbnailUrl,
                                audioQueue = audioQueue,
                                onImageClick = { markEngaged(); showZoom = true },
                                onOpenVideoEmbed = { markEngaged(); showVideoEmbed = true },
                                onOpenExternalVideo = { markEngaged(); openExternalVideo() },
                                onOpenDocumentViewer = { markEngaged(); showDocumentViewer = true },
                                onOpenPdfViewer = { markEngaged(); showPdfViewer = true },
                                onReadDescription = descriptionStoryAction,
                                onAudioScrubbingChanged = { audioScrubbing = it }
                            )
                            detailBody(Modifier)
                        }
                    }
                }
            }
            }
            }

            // Back arrow & optional My Page ("小房子") shortcut top-left
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 48.dp, start = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (glassEnabled) {
                    LiquidGlassIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        onClick = onBack,
                        backdrop = pageBackdrop,
                        size = 42.dp
                    )
                    if (onNavigateToMyPage != null) {
                        LiquidGlassIconButton(
                            icon = Icons.Default.Home,
                            contentDescription = stringResource(R.string.action_go_my_page),
                            onClick = onNavigateToMyPage,
                            backdrop = pageBackdrop,
                            size = 42.dp
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f))
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = Color.White
                        )
                    }
                    if (onNavigateToMyPage != null) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f))
                                .clickable { onNavigateToMyPage() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = stringResource(R.string.action_go_my_page),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // 详情页右上角此处原有一个悬浮的标题翻译开关，已按要求移除：标题旁的
            // 内联翻译按钮与标签区同款开关已覆盖该用途，悬浮件属冗余入口。

            // 底部黑色渐变遮罩已按用户要求移除（装机反馈"底部的黑色半透明遮栏"）：
            // 玻璃操作条自带半透明底与模糊,可读性不依赖遮罩;遮罩在双栏模式下
            // 会横贯左栏图片底部,反而形成一条突兀的暗带。

            // Glass action bar
            val shareViaText = stringResource(R.string.share_via)
            val isVideoEmbed = submission?.let { isVideoEmbedSubmission(it) } == true
            val bottomBarItems = listOf(
                GlassActionItem(androidx.compose.ui.res.stringResource(id = R.string.action_back), Icons.AutoMirrored.Filled.ArrowBack, Color(0xFF00E5FF)),
                GlassActionItem(androidx.compose.ui.res.stringResource(id = R.string.cd_share), Icons.Default.Share, Color(0xFFFFD700)),
                GlassActionItem(
                    title = androidx.compose.ui.res.stringResource(id = R.string.action_favorite),
                    icon = if (submission?.isFavorited == true) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    color = Color(0xFFFF007F),
                    isActive = submission?.isFavorited == true
                ),
                if (isVideoEmbed) {
                    GlassActionItem(
                        title = androidx.compose.ui.res.stringResource(id = R.string.link_open),
                        icon = Icons.Default.OpenInNew,
                        color = Color(0xFF4CD964),
                        isActive = false
                    )
                } else {
                    GlassActionItem(
                        title = androidx.compose.ui.res.stringResource(id = R.string.cd_download),
                        icon = downloadIcon,
                        color = if (downloadFailed) Color(0xFFFF5252) else Color(0xFF4CD964),
                        isActive = downloadCompletedRecently || downloadBusy
                    )
                }
            )

            val hideBottomBarLabels = LocalHideBottomBarLabels.current
            val detailBottomBarHeight by animateDpAsState(
                targetValue = if (hideBottomBarLabels) 56.dp else 64.dp,
                label = "detailBottomBarHeight"
            )
            val detailBottomBarOffset by animateDpAsState(
                targetValue = if (bottomBarVisible) 0.dp else 120.dp,
                animationSpec = tween(220),
                label = "detailBottomBarOffset"
            )
            val detailBottomBarAlpha by animateFloatAsState(
                targetValue = if (bottomBarVisible) 1f else 0f,
                animationSpec = tween(180),
                label = "detailBottomBarAlpha"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        translationY = detailBottomBarOffset.toPx()
                        alpha = detailBottomBarAlpha
                    }
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .fillMaxWidth()
                    .height(detailBottomBarHeight)
            ) {
                GlassActionBar(
                        items = bottomBarItems,
                        hazeState = hazeState,
                        backdrop = if (glassEnabled) pageBackdrop else null,
                        onItemClick = { index ->
                            when (index) {
                                0 -> onBack()
                                1 -> {
                                    val sub = submission ?: return@GlassActionBar
                                    markEngaged()
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "https://www.furaffinity.net/view/${currentPostId}/")
                                        putExtra(Intent.EXTRA_SUBJECT, sub.title)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, shareViaText))
                                }
                                // 收藏不依赖详情已加载：详情还没到手时 ViewModel 会先取回再切换，
                                // 这里不能因为 submission == null 就把点击吞掉（旧实现的断触来源之一）
                                2 -> {
                                    if (submission?.isFavorited != true) markEngaged()
                                    viewModel.toggleFavorite(currentPostId)
                                }
                                3 -> {
                                    val sub = submission ?: return@GlassActionBar
                                    triggerDownload(sub)
                                }
                            }
                        }
                    )
            }

            // Full-screen viewers: Flash → Ruffle WebView；GIF → 逐帧播放器；其余 → 缩放查看器；
            // 音频/PDF/文档类在主媒体区内处理，无全屏图片查看器
            val zoomSubmission = submission
            if (showVideoEmbed && zoomSubmission != null && isVideoEmbedSubmission(zoomSubmission)) {
                VideoEmbedFullscreenViewer(
                    embedUrl = zoomSubmission.embedUrl,
                    externalUrl = zoomSubmission.externalUrl,
                    pageUrl = "https://www.furaffinity.net/view/$currentPostId/",
                    platform = zoomSubmission.embedPlatform,
                    onClose = { showVideoEmbed = false }
                )
            }
            if (showZoom && zoomSubmission?.fullImageUrl?.isNotEmpty() == true &&
                !isAudioSubmission(zoomSubmission) && !isPdfSubmission(zoomSubmission) &&
                !isStoreDocumentSubmission(zoomSubmission) && !isVideoEmbedSubmission(zoomSubmission)
            ) {
                when {
                    zoomSubmission.fileExt == "swf" || zoomSubmission.fileType.equals("Flash", true) -> {
                        FlashPlayerViewer(
                            swfUrl = zoomSubmission.fileUrl.ifEmpty { zoomSubmission.fullImageUrl },
                            pageUrl = "https://www.furaffinity.net/view/$currentPostId/",
                            onClose = { showZoom = false },
                            title = zoomSubmission.title,
                            author = zoomSubmission.author,
                            postId = currentPostId,
                            coverUrl = docCoverUrl(zoomSubmission, listThumbnailUrl).orEmpty()
                        )
                    }
                    zoomSubmission.fileExt == "gif" ||
                        zoomSubmission.fullImageUrl.endsWith(".gif", ignoreCase = true) -> {
                        // 逐帧播放需要真正的 GIF 字节：内联图不是 .gif 时退回下载链接
                        val gifUrl = when {
                            zoomSubmission.fullImageUrl.endsWith(".gif", ignoreCase = true) ->
                                zoomSubmission.fullImageUrl
                            zoomSubmission.fileUrl.endsWith(".gif", ignoreCase = true) ->
                                zoomSubmission.fileUrl
                            else -> zoomSubmission.fullImageUrl
                        }
                        GifFrameViewer(
                            imageUrl = gifUrl,
                            submissionId = currentPostId,
                            onClose = { showZoom = false }
                        )
                    }
                    else -> {
                        ZoomableImageViewer(
                            imageUrl = zoomSubmission.fullImageUrl,
                            // 已下载作品：查看器直接读本地文件，不再重新下载
                            localSource = com.furflix.app.data.local.DownloadedMediaRegistry
                                .lookup(currentPostId),
                            heroKey = currentPostId,
                            onClose = { showZoom = false }
                        )
                    }
                }
            }

            // 全屏文档查看器（txt/docx/odt/rtf/pdf）：覆盖详情页一切层级。
            // PDF 也走这里——文本层由 PdfBox 抽取，可复制/翻译/导出 txt；
            // 无文本层的扫描件在查看器内如实提示，并可切到"查看页面"渲染版。
            val docSubmission = submission
            if (showDocumentViewer && docSubmission != null &&
                (isStoreDocumentSubmission(docSubmission) || isPdfSubmission(docSubmission))
            ) {
                DocumentViewerScreen(
                    title = docSubmission.title,
                    fileUrl = docSubmission.fileUrl.ifEmpty { docSubmission.fullImageUrl },
                    initialText = docSubmission.storyText,
                    coverUrl = docCoverUrl(docSubmission, listThumbnailUrl),
                    postId = docSubmission.id,
                    author = docSubmission.author,
                    onSwitchToPdfPages = if (isPdfSubmission(docSubmission)) {
                        {
                            showDocumentViewer = false
                            showPdfViewer = true
                        }
                    } else null,
                    onClose = { showDocumentViewer = false }
                )
            }

            // 全屏 PDF 页面查看器（缩放/跳页/持久缓存）：覆盖详情页一切层级
            val pdfSubmission = submission
            if (showPdfViewer && pdfSubmission != null && isPdfSubmission(pdfSubmission)) {
                PdfViewerScreen(
                    pdfUrl = pdfSubmission.fileUrl.ifEmpty { pdfSubmission.fullImageUrl },
                    title = pdfSubmission.title,
                    postId = pdfSubmission.id,
                    author = pdfSubmission.author,
                    onClose = { showPdfViewer = false }
                )
            }

            // 「从作品描述查看故事」：描述（HTML）转段落当正文，走文档查看器全链路
            // （复制/查找/翻译/导出 txt），与文件正文同一套体验
            val descSubmission = submission
            if (showDescriptionStory && descSubmission != null &&
                descSubmission.description.isNotBlank()
            ) {
                val descParagraphs = remember(descSubmission.id, descSubmission.description) {
                    com.furflix.app.utils.DocumentTextExtractor
                        .htmlToParagraphs(descSubmission.description)
                }
                DocumentViewerScreen(
                    title = descSubmission.title,
                    fileUrl = "",
                    initialText = descParagraphs.joinToString("\n\n"),
                    sourceLabel = stringResource(R.string.doc_read_description),
                    onClose = { showDescriptionStory = false }
                )
            }
        }
        }
    }
    }
}

// -----------------------------------------------------------------------------------------
// Two-pane hero: fills the left pane's full height, scales to fit (no unbounded height)
// -----------------------------------------------------------------------------------------

@Composable
private fun TwoPaneHeroImage(
    sub: Submission,
    placeholderUrl: String?,
    audioQueue: List<AudioTrack> = emptyList(),
    modifier: Modifier = Modifier,
    onImageClick: () -> Unit = {},
    onOpenVideoEmbed: () -> Unit = {},
    onOpenExternalVideo: () -> Unit = {},
    onOpenDocumentViewer: () -> Unit = {},
    onOpenPdfViewer: () -> Unit = {},
    onReadDescription: (() -> Unit)? = null,
    onAudioScrubbingChanged: (Boolean) -> Unit = {}
) {
    // 外链嵌入视频（YouTube / Vimeo / Google Drive / Backblaze）：海报 + 播放入口
    if (isVideoEmbedSubmission(sub)) {
        VideoEmbedHeroContent(
            sub = sub,
            posterUrl = placeholderUrl,
            modifier = modifier,
            fillContainer = true,
            onPlayClick = onOpenVideoEmbed,
            onOpenExternal = onOpenExternalVideo
        )
        return
    }
    // Flash：海报 + 播放按钮，点击进 Ruffle 全屏层
    if (sub.fileExt == "swf" || sub.fileType.equals("Flash", true)) {
        FlashHeroContent(
            posterUrl = sub.fullImageUrl.ifEmpty { placeholderUrl ?: "" },
            flashWidth = sub.flashWidth,
            flashHeight = sub.flashHeight,
            modifier = modifier,
            onPlayClick = onImageClick
        )
        return
    }
    // Music/音频：主媒体区内嵌播放器（fullImageUrl 的兜底值是音频直链，不能当图渲染）
    if (isAudioSubmission(sub)) {
        AudioHeroContent(
            track = sub.toAudioTrack(),
            queue = audioQueue,
            coverUrl = placeholderUrl,
            modifier = modifier,
            onScrubbingChanged = onAudioScrubbingChanged
        )
        return
    }
    // PDF：封面 + 「阅读文档」（文本层，可复制/翻译/导出 txt）+「查看页面」
    // （渲染版查看器，扫描件也能翻页）
    if (isPdfSubmission(sub)) {
        DocumentHeroContent(
            fileName = sub.fileName.ifEmpty { sub.title },
            fileSize = sub.fileSize,
            coverUrl = docCoverUrl(sub, placeholderUrl),
            onOpenViewer = onOpenDocumentViewer,
            onOpenPageViewer = onOpenPdfViewer,
            onReadDescription = onReadDescription,
            badgeLabel = "PDF",
            badgeIcon = Icons.Default.PictureAsPdf,
            modifier = modifier
        )
        return
    }
    // 文档类（doc/docx/rtf/odt/txt）：元信息卡 + 全屏文档查看器入口
    if (isStoreDocumentSubmission(sub)) {
        DocumentHeroContent(
            fileName = sub.fileName.ifEmpty { sub.title },
            fileSize = sub.fileSize,
            coverUrl = docCoverUrl(sub, placeholderUrl),
            onOpenViewer = onOpenDocumentViewer,
            onReadDescription = onReadDescription,
            modifier = modifier
        )
        return
    }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Box(modifier = modifier.background(if (glassEnabled) Color(0xFF05070C) else DarkBackground)) {
        if (sub.fullImageUrl.isNotEmpty()) {
            ProgressiveImageContent(
                fullUrl = sub.fullImageUrl,
                listThumbnailUrl = placeholderUrl,
                modifier = Modifier.fillMaxSize(),
                contentDescription = sub.title,
                // fillMaxHeight 容器 + Fit：完整显示原图不裁剪,余量是深底
                // (与全屏查看器同款观感),修 wrapContentHeight 塌栏回归
                contentScale = ContentScale.Fit,
                ratio = sub.thumbnailWidthOnHeightRatio,
                fixedSized = true,
                heroKey = sub.id,
                onImageClick = onImageClick
            )

            // Rating badge overlaid on image
            if (sub.rating.isNotEmpty()) {
                val badgeColor = when {
                    sub.rating.contains("General", true) -> Rating_General
                    sub.rating.contains("Mature", true) -> Rating_Mature
                    sub.rating.contains("Adult", true) -> Rating_Adult
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 10.dp, end = 16.dp),
                    shape = if (glassEnabled) CircleShape else RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = if (glassEnabled) 0.82f else 0.9f),
                    border = if (glassEnabled) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.35f)) else null
                ) {
                    Text(
                        text = sub.rating,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Zoom hint — same affordance as the single-pane hero
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip(shape = CircleShape)
                        } else {
                            Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                        }
                    )
                    .clickable(onClick = onImageClick)
                    .padding(8.dp)
            ) {
                Icon(
                    Icons.Default.ZoomIn,
                    contentDescription = stringResource(R.string.cd_zoom_artwork),
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.BrokenImage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                    modifier = Modifier.size(48.dp)
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// Hero image with gradient fade + rating badge
// -----------------------------------------------------------------------------------------

/** 音频作品（FA Music/Podcast 类）：详情页以 <audio> 直链渲染，必须走播放器而非图片渲染。 */
private fun isAudioSubmission(sub: Submission): Boolean = sub.isAudioWork()

/** PDF 文档（FA Story/Poetry 类可上传 pdf 原件）：与其它文档类同待遇，不自动载入。 */
private fun isPdfSubmission(sub: Submission): Boolean =
    sub.fileExt.equals("pdf", ignoreCase = true)

/** 支持在自研文档阅读器内解析的文档格式集合。 */
private val DOCUMENT_EXTS = setOf("doc", "docx", "rtf", "odt", "md", "markdown", "html", "htm", "epub", "fb2")

private fun isDocumentSubmission(sub: Submission): Boolean =
    sub.fileExt.lowercase() in DOCUMENT_EXTS

/** 文档/store 类全集：文档类型 + 纯文本（.txt 正文走阅读器，绝不能进图片解码器）。 */
private val TEXT_DOC_EXTS = setOf("txt")

private fun isStoreDocumentSubmission(sub: Submission): Boolean =
    sub.fileExt.lowercase() in TEXT_DOC_EXTS || isDocumentSubmission(sub)

/**
 * 文档类封面：列表携带的缩略图优先；直链打开时用详情解析出的文档封面
 * 缩略图（FA 把 .submission-writing 里的封面配给 thumbnailUrl）。
 * thumbnailUrl 的兜底值可能是原件直链（PDF/RTF 字节，不能当图渲染），需排除。
 */
private fun docCoverUrl(sub: Submission, listThumbnailUrl: String?): String? =
    listThumbnailUrl?.takeIf { it.isNotEmpty() }
        ?: sub.thumbnailUrl.takeIf {
            it.isNotEmpty() && !it.equals(sub.fileUrl, ignoreCase = true)
        }

@Composable
private fun HeroImage(
    sub: Submission,
    placeholderUrl: String?,
    audioQueue: List<AudioTrack> = emptyList(),
    onImageClick: () -> Unit = {},
    onOpenVideoEmbed: () -> Unit = {},
    onOpenExternalVideo: () -> Unit = {},
    onOpenDocumentViewer: () -> Unit = {},
    onOpenPdfViewer: () -> Unit = {},
    onReadDescription: (() -> Unit)? = null,
    onAudioScrubbingChanged: (Boolean) -> Unit = {}
) {
    // 外链嵌入视频（YouTube / Vimeo / Google Drive / Backblaze）：海报 + 播放入口
    if (isVideoEmbedSubmission(sub)) {
        VideoEmbedHeroContent(
            sub = sub,
            posterUrl = placeholderUrl,
            modifier = Modifier.fillMaxWidth(),
            fillContainer = false,
            onPlayClick = onOpenVideoEmbed,
            onOpenExternal = onOpenExternalVideo
        )
        return
    }
    // Flash：海报 + 播放按钮，点击进 Ruffle 全屏层
    if (sub.fileExt == "swf" || sub.fileType.equals("Flash", true)) {
        FlashHeroContent(
            posterUrl = sub.fullImageUrl.ifEmpty { placeholderUrl ?: "" },
            flashWidth = sub.flashWidth,
            flashHeight = sub.flashHeight,
            modifier = Modifier.fillMaxWidth(),
            onPlayClick = onImageClick
        )
        return
    }
    // Music/音频：主媒体区内嵌播放器（fullImageUrl 的兜底值是音频直链，不能当图渲染）
    if (isAudioSubmission(sub)) {
        AudioHeroContent(
            track = sub.toAudioTrack(),
            queue = audioQueue,
            coverUrl = placeholderUrl,
            modifier = Modifier.fillMaxWidth(),
            onScrubbingChanged = onAudioScrubbingChanged
        )
        return
    }
    // PDF：封面 + 「阅读文档」（文本层，可复制/翻译/导出 txt）+「查看页面」
    if (isPdfSubmission(sub)) {
        DocumentHeroContent(
            fileName = sub.fileName.ifEmpty { sub.title },
            fileSize = sub.fileSize,
            coverUrl = docCoverUrl(sub, placeholderUrl),
            onOpenViewer = onOpenDocumentViewer,
            onOpenPageViewer = onOpenPdfViewer,
            onReadDescription = onReadDescription,
            badgeLabel = "PDF",
            badgeIcon = Icons.Default.PictureAsPdf,
            modifier = Modifier.fillMaxWidth()
        )
        return
    }
    // 文档类（doc/docx/rtf/odt/txt）：元信息卡 + 全屏文档查看器入口
    if (isStoreDocumentSubmission(sub)) {
        DocumentHeroContent(
            fileName = sub.fileName.ifEmpty { sub.title },
            fileSize = sub.fileSize,
            coverUrl = docCoverUrl(sub, placeholderUrl),
            onOpenViewer = onOpenDocumentViewer,
            onReadDescription = onReadDescription,
            modifier = Modifier.fillMaxWidth()
        )
        return
    }
    if (sub.fullImageUrl.isNotEmpty()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val knownRatio = sub.thumbnailWidthOnHeightRatio > 0f
            // ratio 已知时容器预设真实比例，加载前后高度零跳变
            val ratioModifier = if (knownRatio) {
                Modifier.aspectRatio(sub.thumbnailWidthOnHeightRatio.coerceIn(0.45f, 2.2f))
            } else {
                Modifier
            }
            // 原图就位前不压渐变遮罩：占位缩略图保持干净（用户明确要求移除加载期阴影）
            var fullImageLoaded by remember { mutableStateOf(false) }
            ProgressiveImageContent(
                fullUrl = sub.fullImageUrl,
                listThumbnailUrl = placeholderUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(ratioModifier)
                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)),
                contentDescription = sub.title,
                contentScale = if (knownRatio) ContentScale.Crop else ContentScale.FillWidth,
                ratio = sub.thumbnailWidthOnHeightRatio,
                fixedSized = knownRatio,
                heroKey = sub.id,
                onImageClick = onImageClick,
                onImageSuccess = { fullImageLoaded = true }
            )

            // Gradient fade into background at the bottom
            val heroGlass = LocalLiquidGlassConfig.current.enabled
            val fadeEnd = if (heroGlass) Color(0xFF05070C) else DarkBackground
            if (fullImageLoaded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    fadeEnd.copy(alpha = 0.4f),
                                    fadeEnd
                                )
                            )
                        )
                )
            }

            // Rating badge overlaid on image
            if (sub.rating.isNotEmpty()) {
                val badgeColor = when {
                    sub.rating.contains("General", true) -> Rating_General
                    sub.rating.contains("Mature", true) -> Rating_Mature
                    sub.rating.contains("Adult", true) -> Rating_Adult
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 10.dp, end = 16.dp),
                    shape = if (heroGlass) CircleShape else RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = if (heroGlass) 0.82f else 0.9f),
                    border = if (heroGlass) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.35f)) else null
                ) {
                    Text(
                        text = sub.rating,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Zoom hint — translucent chip bottom-end, signals the image opens fullscreen
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .then(
                        if (heroGlass) {
                            Modifier.liquidGlassChip(shape = CircleShape)
                        } else {
                            Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                        }
                    )
                    .clickable(onClick = onImageClick)
                    .padding(8.dp)
            ) {
                Icon(
                    Icons.Default.ZoomIn,
                    contentDescription = stringResource(R.string.cd_zoom_artwork),
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// Flash hero: static poster + play affordance — tapping opens the Ruffle fullscreen layer
// -----------------------------------------------------------------------------------------

@Composable
private fun FlashHeroContent(
    posterUrl: String,
    flashWidth: Int,
    flashHeight: Int,
    modifier: Modifier = Modifier,
    onPlayClick: () -> Unit
) {
    // 画布比例来自 FA object#flash_embed 的 data-width/height；缺省 550×400（SWF 常见）
    val ratio = if (flashWidth > 0 && flashHeight > 0) {
        flashWidth.toFloat() / flashHeight.toFloat()
    } else {
        550f / 400f
    }
    Box(
        modifier = modifier
            .aspectRatio(ratio.coerceIn(0.45f, 2.2f))
            .clickable(onClick = onPlayClick),
        contentAlignment = Alignment.Center
    ) {
        if (posterUrl.isNotEmpty()) {
            val posterContext = LocalContext.current
            val posterRequest = remember(posterContext, posterUrl) {
                ImageRequest.Builder(posterContext)
                    .data(posterUrl)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = posterRequest,
                contentDescription = null,
                imageLoader = ImageLoaderFactory.getInstance(posterContext),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize().background(DarkSurfaceVariant))
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.flash_play),
                tint = Color.White,
                modifier = Modifier.size(36.dp)
            )
        }
        Text(
            // 格式名为内容数据（同卡片徽标），不进 i18n 资源体系
            text = "Flash" + if (flashWidth > 0 && flashHeight > 0) " · ${flashWidth}×${flashHeight}" else "",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
        )
    }
}

// -----------------------------------------------------------------------------------------
// Author card with neon ring avatar
// -----------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AuthorCard(
    sub: Submission,
    onAuthorClick: (String) -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val interactionSource = remember { MutableInteractionSource() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val copiedToast = stringResource(R.string.toast_copied)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier
                        .liquidPressFeedback(interactionSource)
                        .liquidGlassCard(baseCorner = 20.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(AuthorCardBackground)
                        .border(1.dp, AuthorCardBorder, RoundedCornerShape(18.dp))
                }
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = { onAuthorClick(sub.authorUsername.ifEmpty { sub.author }) },
                onLongClick = {
                    val copyValue = sub.author.ifEmpty { sub.authorUsername }
                    if (copyValue.isNotBlank()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        copyTextToClipboard(context, copyValue, "furflix_author", copiedToast)
                    }
                }
            )
            .padding(14.dp)
    ) {
        // Avatar with gradient ring
        Box(
            modifier = Modifier.size(56.dp),
            contentAlignment = Alignment.Center
        ) {
            // Neon gradient ring
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(listOf(Cyan, Pink)),
                        shape = CircleShape
                    )
            )
            if (sub.authorAvatar.isNotEmpty()) {
                val avatarContext = LocalContext.current
                val avatarRequest = remember(avatarContext, sub.authorAvatar) {
                    ImageRequest.Builder(avatarContext)
                        .data(sub.authorAvatar)
                        .crossfade(true)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = avatarRequest,
                    imageLoader = ImageLoaderFactory.getInstance(avatarContext),
                    contentDescription = sub.author,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkSurfaceVariant),
                    error = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(DarkSurfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Person,
                                contentDescription = null,
                                tint = SubtleGray,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DarkSurfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = null,
                        tint = SubtleGray,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sub.author,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.post_view_profile),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            )
        }

        Icon(
            Icons.Default.ChevronRight,
            contentDescription = stringResource(R.string.post_view_profile),
            tint = SubtleGray,
            modifier = Modifier.size(22.dp)
        )
    }
}

// -----------------------------------------------------------------------------------------
// Info chips: rating, category, species, gender — icon-based with colored accents
// -----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoChipsRow(sub: Submission) {
    val hasInfo = sub.rating.isNotEmpty() || sub.category.isNotEmpty() ||
            sub.species.isNotEmpty() || sub.gender.isNotEmpty()
    if (!hasInfo) return

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (sub.rating.isNotEmpty()) {
            val ratingColor = when {
                sub.rating.contains("General", true) -> Rating_General
                sub.rating.contains("Mature", true) -> Rating_Mature
                sub.rating.contains("Adult", true) -> Rating_Adult
                else -> MaterialTheme.colorScheme.primary
            }
            InfoChipCard(Icons.Default.Shield, stringResource(R.string.filter_rating), sub.rating, ratingColor)
        }
        if (sub.category.isNotEmpty()) InfoChipCard(Icons.Default.Folder, stringResource(R.string.meta_category), sub.category, Cyan)
        if (sub.species.isNotEmpty()) InfoChipCard(Icons.Default.Pets, stringResource(R.string.meta_species), sub.species, Green)
        if (sub.gender.isNotEmpty()) InfoChipCard(Icons.Default.Person, stringResource(R.string.meta_gender), sub.gender, Gold)
    }
}

@Composable
private fun InfoChipCard(
    icon: ImageVector,
    label: String,
    value: String,
    accentColor: Color
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 15.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ChipBackground)
                        .border(1.dp, ChipBorder, RoundedCornerShape(14.dp))
                }
            )
            .copyOnLongClick(text = value, label = label)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accentColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                fontSize = 10.sp,
                color = SubtleGray
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// -----------------------------------------------------------------------------------------
// Folders section（作品所属画廊文件夹）：FA sidebar-lower 同构呈现，点击直达文件夹浏览
// -----------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun FoldersSection(
    folders: List<GalleryFolder>,
    onOpenFolder: (GalleryFolder) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val copiedToast = stringResource(R.string.toast_copied)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Folder,
                contentDescription = null,
                tint = Cyan,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.post_folders),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val glassEnabled = LocalLiquidGlassConfig.current.enabled
            folders.forEach { folder ->
                val label = if (folder.group.isEmpty()) folder.name
                else "${folder.group} - ${folder.name}"
                val folderInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .then(
                            if (glassEnabled) {
                                Modifier
                                    .liquidPressFeedback(folderInteraction, pressedScale = 0.96f)
                                    .liquidGlassChip()
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ChipBackground)
                                    .border(1.dp, ChipBorder, RoundedCornerShape(14.dp))
                            }
                        )
                        .combinedClickable(
                            interactionSource = folderInteraction,
                            indication = null,
                            onClick = { onOpenFolder(folder) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                copyTextToClipboard(context, label, "furflix_folder", copiedToast)
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = Cyan,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (folder.count > 0) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = formatCount(folder.count),
                            fontSize = 11.sp,
                            color = SubtleGray
                        )
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// Stats bar: views / favorites / comments — colored, tappable favorite
// -----------------------------------------------------------------------------------------

@Composable
private fun StatsRow(
    sub: Submission,
    onToggleFavorite: () -> Unit,
    downloadIcon: ImageVector = Icons.Default.Download,
    downloadActive: Boolean = false,
    downloadFailed: Boolean = false,
    downloadLabel: String = stringResource(R.string.cd_download),
    onDownloadClick: () -> Unit = {},
    onCommentsClick: () -> Unit = {}
) {
    val downloadColor = if (downloadFailed) Color(0xFFFF5252) else Color(0xFF4CD964)
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    if (glassEnabled) {
        LiquidGlassStatsBar(
            items = listOf(
                LiquidGlassStatItem(
                    icon = Icons.Default.Visibility,
                    value = formatCount(sub.views),
                    contentDescription = stringResource(R.string.cd_views),
                    color = Cyan
                ),
                LiquidGlassStatItem(
                    icon = if (sub.isFavorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    value = formatCount(sub.favorites),
                    contentDescription = stringResource(R.string.action_favorite),
                    color = Pink,
                    isActive = sub.isFavorited,
                    onClick = onToggleFavorite
                ),
                LiquidGlassStatItem(
                    icon = downloadIcon,
                    value = downloadLabel,
                    contentDescription = stringResource(R.string.cd_download),
                    color = downloadColor,
                    isActive = downloadActive,
                    onClick = onDownloadClick
                ),
                LiquidGlassStatItem(
                    icon = Icons.Default.ChatBubbleOutline,
                    value = formatCount(sub.comments),
                    contentDescription = stringResource(R.string.post_comments),
                    color = Gold,
                    onClick = onCommentsClick
                )
            )
        )
        return
    }
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardBackground)
            .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
            .padding(horizontal = 4.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatBarItem(
            icon = Icons.Default.Visibility,
            value = formatCount(sub.views),
            color = Cyan
        )
        StatDivider()
        StatBarItem(
            icon = if (sub.isFavorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            value = formatCount(sub.favorites),
            color = if (sub.isFavorited) Pink else SubtleGray,
            onClick = {
                onToggleFavorite()
            }
        )
        StatDivider()
        StatBarItem(
            icon = downloadIcon,
            value = downloadLabel,
            color = if (downloadActive || downloadFailed) downloadColor else SubtleGray,
            onClick = onDownloadClick
        )
        StatDivider()
        StatBarItem(
            icon = Icons.Default.ChatBubbleOutline,
            value = formatCount(sub.comments),
            color = Gold,
            onClick = onCommentsClick
        )
    }
}

@Composable
private fun StatBarItem(
    icon: ImageVector,
    value: String,
    color: Color,
    onClick: (() -> Unit)? = null
) {
    val modifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else Modifier

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = color
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = value,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(24.dp)
            .background(StatsDivider)
    )
}

// -----------------------------------------------------------------------------------------
// Tags section
// -----------------------------------------------------------------------------------------

@Composable
private fun ComicSeriesWaterfallBanner(
    hint: com.furflix.app.data.model.ComicSeriesParser.SeriesHint,
    onClick: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val accent = MaterialTheme.colorScheme.primary
    val subtitle = when {
        hint.hasDescriptionLinks -> stringResource(R.string.comic_series_banner_desc_links)
        hint.matchingFolder != null -> stringResource(R.string.comic_series_banner_desc_folder, hint.matchingFolder.name)
        else -> stringResource(R.string.comic_series_banner_desc_search)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.comic_series_banner_title, hint.displayTitle),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SubtleGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = CircleShape,
            color = accent
        ) {
            Text(
                text = stringResource(R.string.comic_series_banner_cta),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TagsSection(
    tags: List<String>,
    preferredTags: Set<String> = emptySet(),
    avoidedTags: Set<String> = emptySet(),
    onTagClick: (String) -> Unit,
    onTagAppend: (String) -> Unit,
    onTagSavePreset: (String) -> Unit,
    onTogglePreferTag: (tag: String, currentlyPreferred: Boolean) -> Unit = { _, _ -> },
    onToggleAvoidTag: (tag: String, currentlyAvoided: Boolean) -> Unit = { _, _ -> }
) {
    val prefs = rememberTranslationPrefs()
    val tagToggle = LocalTagTranslationEnabled.current
    val translationActive = LocalTranslationActive.current
    val scrolling = LocalTranslationScrolling.current
    val tagsVisible = rememberViewportVisibility()
    // 页面开关存在时完全接管；否则读全局 translateTagsAuto（蓝本两层开关）
    val auto = tagToggle?.value ?: prefs.tagsAuto
    val entries = remember(tags) {
        tags.map { TranslationEntry(it, TranslationCategory.TAG, singleRequest = true) }
    }
    DisposableEffect(entries) {
        onDispose { entries.forEach { it.cancel() } }
    }

    // 视口优先 + 受限并发：标签区进入可视窗口且非滑动/切页状态才发起（并发封顶 4 路），滑走或关开关立即中止自动请求
    LaunchedEffect(entries, prefs.enabled, auto, translationActive, scrolling, tagsVisible.value) {
        if (!prefs.enabled || !auto || !translationActive || scrolling || !tagsVisible.value) {
            entries.forEach { it.cancelAutoIfRunning() }
            return@LaunchedEffect
        }
        delay(250L)
        val semaphore = Semaphore(4)
        coroutineScope {
            for (entry in entries) {
                val s = entry.state.value
                if ((s is TranslationUiState.Idle && !s.autoAttempted) || s is TranslationUiState.Failed) {
                    launch {
                        semaphore.withPermit {
                            val latest = entry.state.value
                            if ((latest is TranslationUiState.Idle && !latest.autoAttempted) ||
                                latest is TranslationUiState.Failed
                            ) {
                                entry.translateAndWait(
                                    auto = true,
                                    priority = TranslationPriority.VIEWPORT_ITEM
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            Icons.Default.LocalOffer,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.post_tags),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
        Spacer(modifier = Modifier.weight(1f))
        if (tagToggle != null) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable { tagToggle.value = !tagToggle.value },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Translate,
                    contentDescription = stringResource(R.string.settings_translation),
                    tint = if (tagToggle.value) MaterialTheme.colorScheme.primary else SubtleGray,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    FlowRow(
        modifier = Modifier.trackViewportVisibility(tagsVisible),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val mode = prefs.displayMode(TranslationCategory.TAG)
        val context = LocalContext.current
        val clipboard = LocalClipboard.current
        val copyScope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val copiedToast = stringResource(R.string.toast_tag_copied)
        val savedToast = stringResource(R.string.toast_preset_saved)
        val tagGlass = LocalLiquidGlassConfig.current.enabled
        tags.forEachIndexed { index, tag ->
            val entry = entries[index]
            val chipState by entry.state.collectAsStateWithLifecycle()
            var menuOpen by remember { mutableStateOf(false) }
            val tagInteraction = remember { MutableInteractionSource() }
            val normTag = remember(tag) { com.furflix.app.data.model.LocalRecommendationEngine.normalizeTag(tag) }
            val isPreferred = normTag.isNotEmpty() && normTag in preferredTags
            val isAvoided = normTag.isNotEmpty() && normTag in avoidedTags
            val chipTint = when {
                isPreferred -> Pink
                isAvoided -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
            Box {
                Box(
                    modifier = Modifier
                        .then(
                            if (tagGlass) {
                                Modifier
                                    .liquidPressFeedback(tagInteraction, pressedScale = 0.95f)
                                    .liquidGlassChip(
                                        selected = isPreferred || isAvoided,
                                        accentColor = chipTint,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                            } else {
                                val bg = when {
                                    isPreferred -> Pink.copy(alpha = 0.16f)
                                    isAvoided -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                    else -> ChipBackground
                                }
                                val border = when {
                                    isPreferred -> Pink.copy(alpha = 0.55f)
                                    isAvoided -> MaterialTheme.colorScheme.error.copy(alpha = 0.50f)
                                    else -> ChipBorder
                                }
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .border(1.dp, border, RoundedCornerShape(10.dp))
                            }
                        )
                        .combinedClickable(
                            interactionSource = tagInteraction,
                            indication = null,
                            onClick = { onTagClick(tag) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuOpen = true
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                if (isPreferred || isAvoided) {
                    Icon(
                        imageVector = if (isPreferred) Icons.Default.Favorite else Icons.Default.Block,
                        contentDescription = null,
                        tint = chipTint,
                        modifier = Modifier.size(12.dp)
                    )
                }
                // loading 用静态 "…" 而非 spinner（几十个 chip 同时转圈会卡列表）
                // auto 关闭时即使已有 Success 缓存也回落原文——开关要能收起双语展示
                when (val s = chipState) {
                    is TranslationUiState.Success -> when {
                        !auto -> Text(text = "#$tag", fontSize = 12.sp, color = DarkOnSurface)
                        mode == TranslationDisplayMode.BILINGUAL -> Column {
                            Text(text = "#$tag", fontSize = 12.sp, color = DarkOnSurface)
                            Text(text = s.translated, fontSize = 10.sp, color = MutedText)
                        }
                        else ->
                            Text(text = s.translated, fontSize = 12.sp, color = DarkOnSurface)
                    }
                    is TranslationUiState.Loading ->
                        Text(text = "#$tag…", fontSize = 12.sp, color = DarkOnSurface)
                    is TranslationUiState.Failed -> if (!auto) {
                        Text(text = "#$tag", fontSize = 12.sp, color = DarkOnSurface)
                    } else {
                        Column {
                            Text(text = "#$tag", fontSize = 12.sp, color = DarkOnSurface)
                            Text(
                                text = translationErrorBase(s.message, s.code),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.75f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    else -> Text(text = "#$tag", fontSize = 12.sp, color = DarkOnSurface)
                }
                }
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(if (tagGlass) 14.dp else 4.dp),
                    containerColor = if (tagGlass) Color(0xEE141924) else DarkSurfaceVariant,
                    border = BorderStroke(1.dp, if (tagGlass) Color.White.copy(alpha = 0.16f) else BorderDark)
                ) {
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = if (isPreferred) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null,
                                tint = Pink,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        text = {
                            Text(
                                stringResource(
                                    if (isPreferred) R.string.tag_action_prefer_remove
                                    else R.string.tag_action_prefer_add
                                )
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onTogglePreferTag(tag, isPreferred)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        text = {
                            Text(
                                stringResource(
                                    if (isAvoided) R.string.tag_action_avoid_remove
                                    else R.string.tag_action_avoid_add
                                )
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onToggleAvoidTag(tag, isAvoided)
                        }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tag_action_search)) },
                        onClick = {
                            menuOpen = false
                            onTagClick(tag)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tag_action_append)) },
                        onClick = {
                            menuOpen = false
                            onTagAppend(tag)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tag_action_save_preset)) },
                        onClick = {
                            menuOpen = false
                            onTagSavePreset(tag)
                            Toast.makeText(context, savedToast, Toast.LENGTH_SHORT).show()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.tag_action_copy)) },
                        onClick = {
                            menuOpen = false
                            copyScope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("furflix_tag", tag)))
                            }
                            Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------------------
// Author gallery (two-pane info column): a strip of the author's works in their real
// gallery order. The queue lives in MainViewModel and is shared with the detail Pager that
// opens when a tile is tapped, so swiping there moves to the adjacent older/newer work.
// Positioning is driven by the detail page's minigallery (listing link + total + neighbours):
// the total bounds the page number, submit ids decrease monotonically across pages, so the
// containing page is binary-searched and its ±1 pages become the window.
// -----------------------------------------------------------------------------------------

@Composable
private fun AuthorGallerySection(
    feedKey: String,
    currentPostId: String,
    feed: com.furflix.app.data.model.AuthorGalleryFeed?,
    fallbackItems: List<Submission>,
    cardStats: Map<String, com.furflix.app.data.model.CardStats>,
    onEnsureLoaded: () -> Unit,
    onExtend: () -> Unit,
    onOpenItem: (Submission) -> Unit
) {
    val quality = LocalThumbnailQuality.current
    val listState = rememberLazyListState()

    // feed 是共享事实；抓取失败/尚未返回时用来源列表里的同作者作品兜底，不隐藏整块
    val usingFeed = feed?.items?.isNotEmpty() == true
    val galleryItems = if (usingFeed) feed!!.items else fallbackItems.distinctBy { it.id }
    val hasMore = usingFeed && feed?.hasMore == true
    val loading = !usingFeed && (feed == null || feed.loading) && fallbackItems.isEmpty()

    // 进入本页（或 Pager 切到另一件作品）都确保队列向目标作品定位；已在窗口内则零请求
    LaunchedEffect(feedKey, currentPostId) { onEnsureLoaded() }

    // 命中当前作品后按真实分页索引对齐（左侧留 2 件上下文）。只在目标索引变化时滚动：
    // 后续按需翻页 / 用户手动横滑不会被拽回原位
    val currentIndex = galleryItems.indexOfFirst { it.id == currentPostId }
    LaunchedEffect(feedKey, currentIndex) {
        if (currentIndex >= 0) {
            listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
    }

    // 滚到接近尾端才按需翻页；MainViewModel 侧对同一列表单飞去重，
    // 列表增长后本 effect 重启，失败时下次滚动会再次尝试
    LaunchedEffect(feedKey, galleryItems.size) {
        if (!hasMore || galleryItems.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (last >= galleryItems.size - 4) onExtend()
            }
    }

    if (loading || galleryItems.isNotEmpty()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    Icons.Default.Collections,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.post_author_gallery),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (galleryItems.isEmpty()) {
                    items(6) { AuthorGalleryTilePlaceholder() }
                } else {
                    items(
                        items = galleryItems,
                        key = { it.id },
                        contentType = { "author_gallery" }
                    ) { galleryItem ->
                        AuthorGalleryTile(
                            submission = galleryItem,
                            isCurrent = galleryItem.id == currentPostId,
                            stats = cardStats[galleryItem.id],
                            quality = quality,
                            onClick = { onOpenItem(galleryItem) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorGalleryTile(
    submission: Submission,
    isCurrent: Boolean,
    stats: com.furflix.app.data.model.CardStats?,
    quality: Int,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val tilePx = with(LocalDensity.current) { 104.dp.toPx() }
    val thumbFidelity = com.furflix.app.ui.components.thumbnailFidelity()
    val interpolation = com.furflix.app.ui.components.LocalImageInterpolation.current
    // 104dp 卡片在高分屏上 ≈ 312px，自动档默认封顶 300px；开启缩略图高保真后放开协商抬档
    val autoCapPx = if (quality == DynamicThumbnail.TIER_AUTO && !thumbFidelity) minOf(tilePx, 300f) else tilePx
    val thumbUrl = remember(submission.thumbnailUrl, autoCapPx, quality, thumbFidelity) {
        com.furflix.app.ui.components.negotiateThumbnailUrl(
            thumbnailUrl = submission.thumbnailUrl,
            displayWidthPx = autoCapPx,
            displayHeightPx = autoCapPx,
            quality = quality,
            thumbFidelity = thumbFidelity
        )
    }
    Box(
        modifier = Modifier
            .size(104.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceVariant)
            .border(
                width = if (isCurrent) 2.dp else 1.dp,
                color = if (isCurrent) Pink else ChipBorder,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
    ) {
        val tilePxInt = tilePx.toInt().coerceAtLeast(100)
        val tileImage = com.furflix.app.ui.components.rememberResolvedCardImage(
            context = context,
            submissionId = submission.id,
            nativeThumbnailUrl = submission.thumbnailUrl,
            displayUrl = thumbUrl,
            requestWidth = tilePxInt,
            requestHeight = tilePxInt,
            thumbFidelity = thumbFidelity,
            interpolation = interpolation
        )
        AsyncImage(
            model = tileImage.request,
            imageLoader = ImageLoaderFactory.getInstance(context),
            contentDescription = submission.title,
            placeholder = DetailTilePlaceholder,
            error = DetailTilePlaceholder,
            filterQuality = com.furflix.app.ui.components.imageFilterQuality(interpolation),
            onError = { tileImage.onDecodeError() },
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        if (submission.rating.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .padding(4.dp)
                    .align(Alignment.TopStart),
                shape = RoundedCornerShape(4.dp),
                color = when {
                    submission.rating.contains("General", true) -> Rating_General
                    submission.rating.contains("Mature", true) -> Rating_Mature
                    submission.rating.contains("Adult", true) -> Rating_Adult
                    else -> MaterialTheme.colorScheme.primary
                }
            ) {
                Text(
                    text = submission.rating.take(1),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }

        // 统计浮层：仅展示本地已知（详情页回填）的帖子；104dp 小块放不下
        // 三项一行，收成两行：心形+收藏在上，浏览/评论在下。已收藏心形标红。
        if (stats != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.55f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
            val statStyle = MaterialTheme.typography.labelSmall.copy(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.8f),
                    offset = Offset(0f, 1f),
                    blurRadius = 4f
                )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = if (stats.favorited) Pink else Color.White.copy(alpha = 0.9f)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(formatCount(stats.favorites), style = statStyle, color = Color.White)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(formatCount(stats.views), style = statStyle, color = Color.White)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.ChatBubble,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(formatCount(stats.comments), style = statStyle, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorGalleryTilePlaceholder() {
    Box(
        modifier = Modifier
            .size(104.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceVariant)
    )
}

// -----------------------------------------------------------------------------------------
// Tab content: Description
// -----------------------------------------------------------------------------------------

@Composable
private fun DescriptionContent(
    sub: Submission,
    onAuthorClick: (String) -> Unit,
    onNavigateToPost: (String) -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    if (sub.description.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glassEnabled) {
                        Modifier.liquidGlassCard(baseCorner = 18.dp)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBackground)
                            .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                    }
                )
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(stringResource(R.string.post_no_description), color = MutedText, fontSize = 14.sp)
        }
        return
    }

    val prefs = rememberTranslationPrefs()
    val entry = rememberTranslationEntry(
        key = sub.id,
        text = sub.description,
        category = TranslationCategory.DESCRIPTION,
        contentIsHtml = true
    )
    val state by entry.state.collectAsStateWithLifecycle()
    val mode = prefs.displayMode(TranslationCategory.DESCRIPTION)
    val descVisible = rememberViewportVisibility()
    TranslatableAutoEffect(
        entry = entry,
        prefs = prefs,
        isVisible = descVisible.value,
        priority = TranslationPriority.VIEWPORT_PRIMARY,
        delayMs = 200L
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .trackViewportVisibility(descVisible)
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardBackground)
                        .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                }
            )
            .padding(16.dp)
            .animateContentSize()
    ) {
        if (prefs.enabled) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TranslationIconButton(entry = entry, enabled = true)
            }
        }

        val success = state as? TranslationUiState.Success
        // 仅译文模式：原地替换原文（htmlIn 服务商保留链接与排版，见 translation-plan）
        HtmlTextView(
            html = if (success != null && success.showing && mode == TranslationDisplayMode.TRANSLATION_ONLY) {
                success.translated
            } else {
                sub.description
            },
            onAuthorClick = onAuthorClick,
            onNavigateToPost = onNavigateToPost
        )

        if (success != null && success.showing && mode == TranslationDisplayMode.BILINGUAL) {
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(BorderDark)
            )
            Spacer(modifier = Modifier.height(12.dp))
            HtmlTextView(
                html = success.translated,
                onAuthorClick = onAuthorClick,
                onNavigateToPost = onNavigateToPost
            )
        }

        if (success != null && success.showing) {
            TranslationCaption(entry, success, mode)
        }

        val failure = state as? TranslationUiState.Failed
        if (failure != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = translationErrorText(failure),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

// HTML 渲染已抽至 ui/components/HtmlTextView.kt（详情页描述与日志正文共用）

// -----------------------------------------------------------------------------------------
// Tab content: Meta Info
// -----------------------------------------------------------------------------------------

@Composable
private fun MetaInfoContent(sub: Submission) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MetaInfoCard(stringResource(R.string.meta_category), sub.category)
        MetaInfoCard(stringResource(R.string.meta_theme), sub.theme)
        MetaInfoCard(stringResource(R.string.meta_species), sub.species)
        MetaInfoCard(stringResource(R.string.meta_gender), sub.gender)
        MetaInfoCard(stringResource(R.string.filter_rating), sub.rating)
        MetaInfoCard(stringResource(R.string.meta_resolution), sub.resolution)
        MetaInfoCard(stringResource(R.string.meta_file_size), sub.fileSize)
        MetaInfoCard(stringResource(R.string.meta_file_type), sub.fileType)
        MetaInfoCard(stringResource(R.string.meta_platform), sub.embedPlatform)
        // 文件实际后缀名（如 PNG/GIF/SWF），从下载链接/原图 URL 截取
        MetaInfoCard(stringResource(R.string.meta_file_format), sub.fileExt.uppercase())
        MetaInfoCard(stringResource(R.string.meta_date), sub.date)
    }
}

@Composable
private fun MetaInfoCard(label: String, value: String) {
    if (value.isEmpty()) return
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 15.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBackground)
                        .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
                }
            )
            .copyOnLongClick(text = value, label = label)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 13.sp, color = SubtleGray)
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// -----------------------------------------------------------------------------------------
// Tab content: Comments
// -----------------------------------------------------------------------------------------

@Composable
private fun CommentsContent(
    comments: List<Comment>,
    onAuthorClick: (String) -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    if (comments.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (glassEnabled) {
                        Modifier.liquidGlassCard(baseCorner = 18.dp)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(CardBackground)
                            .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                    }
                )
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Default.ChatBubbleOutline,
                    contentDescription = null,
                    tint = MutedText,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(stringResource(R.string.post_no_comments), color = MutedText, fontSize = 14.sp)
            }
        }
    } else {
        CommentsSection(comments = comments, onAuthorClick = onAuthorClick)
    }
}

// -----------------------------------------------------------------------------------------
// Helpers
// -----------------------------------------------------------------------------------------

