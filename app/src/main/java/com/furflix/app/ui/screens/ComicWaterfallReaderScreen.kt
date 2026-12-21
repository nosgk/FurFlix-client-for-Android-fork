package com.furflix.app.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.local.ComicSeriesCache
import com.furflix.app.data.local.DocFileCache
import com.furflix.app.data.local.DownloadedMediaRegistry
import com.furflix.app.data.model.ComicSeriesParser
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.ComicSeriesResolveState
import com.furflix.app.data.remote.ComicSeriesResolver
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.HtmlTextView
import com.furflix.app.ui.components.ProgressiveImageContent
import com.furflix.app.ui.components.SplicedStoryChapter
import com.furflix.app.ui.components.SplicedStoryReaderScreen
import com.furflix.app.ui.components.ZoomableImageViewer
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.FA_Accent
import com.furflix.app.utils.DocumentTextExtractor
import com.furflix.app.utils.PdfTextExtractor
import com.furflix.app.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Immersive vertical waterfall comic & spliced Story ("store") series reader.
 *
 * - Caches resolved series link tables in [ComicSeriesCache] for instant re-opening, with an
 *   in-page Refresh button to invalidate and re-crawl live;
 * - Automatically detects & repairs duplicate/self/swapped/broken description links;
 * - Automatically switches to [SplicedStoryReaderScreen] for Story/Document ("store") series,
 *   downloading & splicing all chapters with ornamental "下面是 xxx" dividers and TOC;
 * - Provides responsive bottom scrubber navigation and fullscreen pinch-to-zoom for image comics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComicWaterfallReaderScreen(
    startPostId: String,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenPostDetail: (String) -> Unit,
    onNavigateToUser: (String) -> Unit
) {
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val resolver = remember(repository) { ComicSeriesResolver(repository) }
    val seriesCache = remember(context) { ComicSeriesCache.getInstance(context) }
    val scope = rememberCoroutineScope()

    val submissionDetails by viewModel.submissionDetails.collectAsState()
    val authorFeeds by viewModel.authorGalleryFeeds.collectAsState()

    var refreshEpoch by remember(startPostId) { mutableIntStateOf(0) }

    var resolveState by remember(startPostId) {
        val initial = viewModel.peekSubmission(startPostId)
        mutableStateOf(
            ComicSeriesResolveState(
                seriesTitle = initial?.title.orEmpty(),
                author = initial?.author.orEmpty(),
                pages = listOfNotNull(initial),
                isResolving = true,
                isStorySeries = initial?.let { ComicSeriesParser.isStorySubmission(it) } ?: false
            )
        )
    }

    LaunchedEffect(startPostId, refreshEpoch) {
        val forceRefresh = refreshEpoch > 0
        val seedSub = viewModel.peekSubmission(startPostId)
        val authorSlug = seedSub?.authorUsername.orEmpty()
        val matchingFeedItems = if (authorSlug.isNotBlank()) {
            authorFeeds.entries
                .filter { it.key.contains(authorSlug, ignoreCase = true) }
                .flatMap { it.value.items }
                .distinctBy { it.id }
        } else {
            emptyList()
        }
        resolver.resolveSeries(
            startPostId = startPostId,
            cachedLookup = { id -> viewModel.peekSubmission(id) },
            onSubmissionFetched = { sub -> viewModel.cacheResolvedSubmission(sub) },
            authorFeedSeed = matchingFeedItems,
            seriesCache = seriesCache,
            forceRefresh = forceRefresh
        ).collect { next ->
            resolveState = next
        }
    }

    val pages = resolveState.pages

    // ── Story ("store") Series Mode: Download & Splice in Self-Developed Document Reader ──
    val storyChaptersById = remember(startPostId, refreshEpoch) { mutableStateMapOf<String, SplicedStoryChapter>() }

    LaunchedEffect(resolveState.isStorySeries, pages.map { it.id }, refreshEpoch) {
        if (!resolveState.isStorySeries || pages.isEmpty()) return@LaunchedEffect
        val forceRefresh = refreshEpoch > 0

        // Download current starting chapter first so reading begins immediately, then the rest in order
        val startIdx = pages.indexOfFirst { it.id == startPostId }.coerceAtLeast(0)
        val downloadOrder = buildList {
            add(startIdx)
            for (i in pages.indices) if (i != startIdx) add(i)
        }

        for (idx in downloadOrder) {
            val stub = pages.getOrNull(idx) ?: continue
            val existing = storyChaptersById[stub.id]
            if (existing != null && !existing.isLoading && !existing.failed) continue
            storyChaptersById[stub.id] = SplicedStoryChapter(
                postId = stub.id,
                chapterIndex = idx,
                title = stub.title,
                isLoading = true
            )
            val loaded = loadSplicedStoryChapter(
                context = context,
                repository = repository,
                viewModel = viewModel,
                stub = stub,
                chapterIndex = idx,
                forceRefresh = forceRefresh
            )
            storyChaptersById[stub.id] = loaded
            delay(90L)
        }
    }

    if (resolveState.isStorySeries && pages.isNotEmpty()) {
        val orderedChapters = pages.mapIndexed { idx, stub ->
            val cached = storyChaptersById[stub.id]
            cached?.copy(chapterIndex = idx) ?: SplicedStoryChapter(
                postId = stub.id,
                chapterIndex = idx,
                title = stub.title,
                isLoading = true
            )
        }
        val downloadedCount = orderedChapters.count { !it.isLoading }
        val initialChapterIdx = pages.indexOfFirst { it.id == startPostId }.coerceAtLeast(0)

        SplicedStoryReaderScreen(
            seriesTitle = resolveState.seriesTitle,
            author = resolveState.author,
            chapters = orderedChapters,
            initialChapterIndex = initialChapterIdx,
            isResolvingSeries = resolveState.isResolving,
            downloadedCount = downloadedCount,
            totalToDownload = orderedChapters.size,
            resolvedFromCache = resolveState.resolvedFromCache,
            autoCorrectedLinks = resolveState.autoCorrectedLinks,
            onBack = onBack,
            onRefresh = {
                storyChaptersById.clear()
                refreshEpoch++
            },
            onRetryChapter = { postId ->
                val idx = pages.indexOfFirst { it.id == postId }
                val stub = pages.getOrNull(idx) ?: return@SplicedStoryReaderScreen
                scope.launch {
                    storyChaptersById[postId] = SplicedStoryChapter(
                        postId = postId,
                        chapterIndex = idx,
                        title = stub.title,
                        isLoading = true
                    )
                    storyChaptersById[postId] = loadSplicedStoryChapter(
                        context = context,
                        repository = repository,
                        viewModel = viewModel,
                        stub = stub,
                        chapterIndex = idx,
                        forceRefresh = true
                    )
                }
            },
            onOpenPostDetail = onOpenPostDetail,
            onNavigateToUser = {
                val slug = pages.firstOrNull()?.authorUsername?.ifBlank { resolveState.author } ?: resolveState.author
                if (slug.isNotBlank()) onNavigateToUser(slug)
            }
        )
        return
    }

    // ── Image Comic Waterfall Reader Mode ────────────────────────────────────────────────
    val listState = rememberLazyListState()
    var hasAlignedStart by remember(startPostId, refreshEpoch) { mutableStateOf(false) }

    // Scroll to the page the user came from once the series list settles
    LaunchedEffect(pages.size, resolveState.isResolving) {
        if (!hasAlignedStart && pages.size > 1) {
            val startIdx = pages.indexOfFirst { it.id == startPostId }
            if (startIdx > 0) {
                listState.scrollToItem(startIdx)
                if (!resolveState.isResolving) hasAlignedStart = true
            } else if (!resolveState.isResolving) {
                hasAlignedStart = true
            }
        }
    }

    // Viewport-driven polite full-detail & hero prefetch (current + next 2 pages only)
    LaunchedEffect(listState, pages) {
        if (pages.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.map { it.index }
        }.distinctUntilChanged().collectLatest { visibleIndices ->
            if (visibleIndices.isEmpty()) return@collectLatest
            delay(150L)
            val first = visibleIndices.first()
            val last = visibleIndices.last()
            val targetRange = (first..(last + 2).coerceAtMost(pages.lastIndex))
            for (idx in targetRange) {
                val pageItem = pages.getOrNull(idx) ?: continue
                val existing = viewModel.peekSubmission(pageItem.id)
                if (existing == null || existing.fullImageUrl.isBlank()) {
                    viewModel.prefetchSubmissionSuspend(pageItem.id)
                }
            }
        }
    }

    // Read reactive `resolveState.pages.size` inside derivedStateOf (fixing bug where stale size 1 pinned UI to Page 1!)
    val currentPageIndex by remember {
        derivedStateOf {
            val total = resolveState.pages.size
            if (total <= 1) return@derivedStateOf 0
            val layout = listState.layoutInfo
            val visible = layout.visibleItemsInfo
            if (visible.isEmpty()) {
                return@derivedStateOf listState.firstVisibleItemIndex.coerceIn(0, total - 1)
            }
            if (!listState.canScrollForward && visible.last().index >= total - 1) {
                return@derivedStateOf total - 1
            }
            val viewportMid = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            val centered = visible.minByOrNull { abs((it.offset + it.size / 2) - viewportMid) }?.index
                ?: listState.firstVisibleItemIndex
            centered.coerceIn(0, total - 1)
        }
    }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragValue by remember { mutableFloatStateOf(0f) }
    var sliderScrollJob by remember { mutableStateOf<Job?>(null) }

    val activeDisplayPageIndex = if (isDraggingSlider) {
        sliderDragValue.roundToInt().coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    } else {
        currentPageIndex
    }

    var chromeVisible by remember { mutableStateOf(true) }
    var showTocSheet by remember { mutableStateOf(false) }
    var zoomedPage by remember { mutableStateOf<Submission?>(null) }

    BackHandler(enabled = zoomedPage != null) { zoomedPage = null }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (pages.isEmpty() && resolveState.isResolving) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = FA_Accent)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.comic_reader_resolving),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            val topHudPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 68.dp
            val bottomHudPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { chromeVisible = !chromeVisible })
                    },
                contentPadding = PaddingValues(top = topHudPad, bottom = bottomHudPad),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(
                    items = pages,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "comic_page" }
                ) { index, pageStub ->
                    val resolved = submissionDetails[pageStub.id] ?: pageStub
                    ComicWaterfallPageItem(
                        pageNumber = index + 1,
                        totalPages = pages.size,
                        submission = resolved,
                        isStartPage = resolved.id == startPostId,
                        onRequestZoom = { zoomedPage = resolved },
                        onOpenDetail = { onOpenPostDetail(resolved.id) }
                    )
                }
            }
        }

        // Top collapsible floating HUD
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xFA0A0D14),
                            0.85f to Color(0xF00A0D14),
                            1.0f to Color.Transparent
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = resolveState.seriesTitle.ifBlank { stringResource(R.string.comic_reader_title_fallback) },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (resolveState.author.isNotBlank()) {
                                    Text(
                                        text = resolveState.author,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FA_Accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable {
                                            val slug = pages.firstOrNull()?.authorUsername?.ifBlank { resolveState.author }
                                                ?: resolveState.author
                                            if (slug.isNotBlank()) onNavigateToUser(slug)
                                        }
                                    )
                                }
                                if (resolveState.isResolving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.6.dp,
                                        color = FA_Accent
                                    )
                                    Text(
                                        text = stringResource(R.string.comic_reader_resolving_count, pages.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        text = stringResource(
                                            R.string.comic_reader_page_counter,
                                            (activeDisplayPageIndex + 1).coerceAtMost(pages.size.coerceAtLeast(1)),
                                            pages.size.coerceAtLeast(1)
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        // In-page Refresh button (invalidates cached links and re-resolves live)
                        IconButton(
                            onClick = { refreshEpoch++ },
                            enabled = !resolveState.isResolving
                        ) {
                            if (resolveState.isResolving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = FA_Accent
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.comic_reader_refresh),
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(onClick = { showTocSheet = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = stringResource(R.string.comic_reader_toc),
                                tint = Color.White
                            )
                        }
                        pages.getOrNull(activeDisplayPageIndex)?.let { activePage ->
                            IconButton(onClick = { onOpenPostDetail(activePage.id) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.comic_reader_open_detail),
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    // Compact status pills for cache hit or auto-corrected broken/duplicate links
                    if (resolveState.resolvedFromCache || resolveState.autoCorrectedLinks > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 52.dp, end = 12.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (resolveState.resolvedFromCache) {
                                ComicStatusChip(
                                    text = stringResource(R.string.comic_reader_cached_badge),
                                    color = Color(0xFF4FC3F7)
                                )
                            }
                            if (resolveState.autoCorrectedLinks > 0) {
                                ComicStatusChip(
                                    text = stringResource(R.string.comic_reader_autocorrected_badge, resolveState.autoCorrectedLinks),
                                    color = Color(0xFF81C784)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom collapsible scrubber bar (smooth interactive scrubbing with live page tracking)
        AnimatedVisibility(
            visible = chromeVisible && pages.size > 1,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xEE0B0F18),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${activeDisplayPageIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = FA_Accent
                    )
                    Slider(
                        value = activeDisplayPageIndex.toFloat(),
                        onValueChange = { value ->
                            hasAlignedStart = true
                            isDraggingSlider = true
                            sliderDragValue = value
                            val target = value.roundToInt().coerceIn(0, pages.lastIndex)
                            sliderScrollJob?.cancel()
                            sliderScrollJob = scope.launch { listState.scrollToItem(target) }
                        },
                        onValueChangeFinished = {
                            val target = sliderDragValue.roundToInt().coerceIn(0, pages.lastIndex)
                            sliderScrollJob?.cancel()
                            sliderScrollJob = scope.launch { listState.scrollToItem(target) }
                            isDraggingSlider = false
                        },
                        valueRange = 0f..(pages.lastIndex.coerceAtLeast(1)).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = FA_Accent,
                            activeTrackColor = FA_Accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${pages.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }

        // Fullscreen pinch-to-zoom viewer for any tapped page
        zoomedPage?.let { sub ->
            val url = sub.fullImageUrl.ifBlank { sub.thumbnailUrl }
            if (url.isNotBlank()) {
                ZoomableImageViewer(
                    imageUrl = url,
                    localSource = DownloadedMediaRegistry.lookup(sub.id),
                    heroKey = sub.id,
                    onClose = { zoomedPage = null }
                )
            }
        }
    }

    if (showTocSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTocSheet = false },
            containerColor = Color(0xFF141822),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = FA_Accent)
                    Text(
                        text = stringResource(R.string.comic_reader_toc_header, pages.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(pages, key = { _, item -> "toc_${item.id}" }) { idx, item ->
                        val active = idx == activeDisplayPageIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) FA_Accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable {
                                    showTocSheet = false
                                    hasAlignedStart = true
                                    sliderScrollJob?.cancel()
                                    sliderScrollJob = scope.launch { listState.animateScrollToItem(idx) }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (active) FA_Accent else Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.width(26.dp)
                            )
                            Text(
                                text = item.title.ifBlank { "#${item.id}" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (active) Color.White else Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Downloads and parses a single Story ("store") submission into paragraphs & optional embedded media
 * so [SplicedStoryReaderScreen] can stitch all works seamlessly inside the self-developed reader.
 */
private suspend fun loadSplicedStoryChapter(
    context: Context,
    repository: FurRepository,
    viewModel: MainViewModel,
    stub: Submission,
    chapterIndex: Int,
    forceRefresh: Boolean
): SplicedStoryChapter = withContext(Dispatchers.IO) {
    try {
        val existing = if (forceRefresh) null else viewModel.peekSubmission(stub.id)
        val needsFetch = existing == null ||
            (existing.storyText.isBlank() && existing.fileUrl.isBlank() && existing.description.isBlank())
        val sub = if (needsFetch) {
            repository.getSubmission(stub.id, loadStoryText = true)?.also {
                viewModel.cacheResolvedSubmission(it)
            } ?: existing ?: stub
        } else {
            existing
        }

        val resolvedTitle = sub.title.ifBlank { stub.title }

        // 1. Direct .txt story text already fetched with submission details
        if (sub.storyText.isNotBlank()) {
            val paras = DocumentTextExtractor.textToParagraphs(sub.storyText)
            if (paras.isNotEmpty()) {
                return@withContext SplicedStoryChapter(
                    postId = sub.id,
                    chapterIndex = chapterIndex,
                    title = resolvedTitle,
                    paragraphs = paras,
                    isLoading = false,
                    failed = false,
                    sourceLabel = "TXT"
                )
            }
        }

        // 2. Downloadable document file (txt / docx / odt / rtf / pdf) via DocFileCache
        val fileUrl = sub.fileUrl
        val ext = sub.fileExt.trim().lowercase(Locale.ROOT).ifEmpty {
            fileUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
        if (fileUrl.isNotBlank() && (ext == "pdf" || DocumentTextExtractor.isSupported(ext))) {
            val file = DocFileCache.obtain(context, fileUrl, ext.ifBlank { "bin" }) {
                repository.fetchSubmissionFile(fileUrl)
            }
            if (file != null) {
                if (ext == "pdf") {
                    val extracted = PdfTextExtractor.extract(context, file)
                    if (extracted != null && !extracted.isEmpty) {
                        val paras = PdfTextExtractor.toParagraphs(extracted.pages)
                        if (paras.isNotEmpty()) {
                            return@withContext SplicedStoryChapter(
                                postId = sub.id,
                                chapterIndex = chapterIndex,
                                title = resolvedTitle,
                                paragraphs = paras,
                                isLoading = false,
                                failed = false,
                                sourceLabel = "PDF"
                            )
                        }
                    }
                } else {
                    val parsed = runCatching { DocumentTextExtractor.parse(ext, file.readBytes()) }.getOrNull()
                    if (parsed != null && (parsed.paragraphs.isNotEmpty() || parsed.media.isNotEmpty())) {
                        return@withContext SplicedStoryChapter(
                            postId = sub.id,
                            chapterIndex = chapterIndex,
                            title = resolvedTitle,
                            paragraphs = parsed.paragraphs,
                            media = parsed.media,
                            isLoading = false,
                            failed = false,
                            sourceLabel = ext.uppercase(Locale.ROOT)
                        )
                    }
                }
            }
        }

        // 3. Fallback: story prose written directly inside the submission description HTML
        if (sub.description.isNotBlank()) {
            val paras = DocumentTextExtractor.htmlToParagraphs(sub.description)
            if (paras.isNotEmpty()) {
                return@withContext SplicedStoryChapter(
                    postId = sub.id,
                    chapterIndex = chapterIndex,
                    title = resolvedTitle,
                    paragraphs = paras,
                    isLoading = false,
                    failed = false,
                    sourceLabel = "DESC"
                )
            }
        }

        SplicedStoryChapter(
            postId = sub.id,
            chapterIndex = chapterIndex,
            title = resolvedTitle,
            isLoading = false,
            failed = true
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SplicedStoryChapter(
            postId = stub.id,
            chapterIndex = chapterIndex,
            title = stub.title,
            isLoading = false,
            failed = true
        )
    }
}

@Composable
private fun ComicStatusChip(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(0.6.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ComicWaterfallPageItem(
    pageNumber: Int,
    totalPages: Int,
    submission: Submission,
    isStartPage: Boolean,
    onRequestZoom: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val isTextStory = submission.fileType.equals("Story", ignoreCase = true) ||
        (submission.fullImageUrl.isBlank() && submission.description.length > 600)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black)
    ) {
        // Subtle slim page strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1117))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (isStartPage) FA_Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)
            ) {
                Text(
                    text = "$pageNumber / $totalPages",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isStartPage) FA_Accent else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(
                text = submission.title.ifBlank { "#${submission.id}" },
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!isTextStory && submission.fullImageUrl.isNotBlank()) {
                Icon(
                    imageVector = Icons.Default.ZoomIn,
                    contentDescription = stringResource(R.string.cd_zoom_artwork),
                    tint = Color.White.copy(alpha = 0.70f),
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onRequestZoom)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = stringResource(R.string.comic_reader_open_detail),
                tint = Color.White.copy(alpha = 0.60f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onOpenDetail)
            )
        }

        if (isTextStory) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121620))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = submission.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                HtmlTextView(
                    html = submission.description,
                    onNavigateToPost = { onOpenDetail() }
                )
            }
            HorizontalDivider(thickness = 1.dp, color = Color.White.copy(alpha = 0.12f))
        } else {
            val heroUrl = submission.fullImageUrl.ifBlank { submission.thumbnailUrl }
            val ratio = submission.thumbnailWidthOnHeightRatio.takeIf { it > 0f }?.coerceIn(0.35f, 2.5f)
            if (heroUrl.isNotBlank()) {
                val imageModifier = if (ratio != null) {
                    Modifier.fillMaxWidth().aspectRatio(ratio)
                } else {
                    Modifier.fillMaxWidth().heightIn(min = 240.dp)
                }
                ProgressiveImageContent(
                    fullUrl = heroUrl,
                    listThumbnailUrl = submission.thumbnailUrl.takeIf { it.isNotBlank() && it != heroUrl },
                    modifier = imageModifier.background(DarkSurfaceVariant),
                    contentDescription = submission.title,
                    contentScale = ContentScale.FillWidth,
                    ratio = ratio ?: 0f,
                    fixedSized = ratio != null,
                    heroKey = submission.id
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(DarkSurfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = FA_Accent
                    )
                }
            }
        }
    }
}
