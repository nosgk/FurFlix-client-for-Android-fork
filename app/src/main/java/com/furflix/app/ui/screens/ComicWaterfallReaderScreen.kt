package com.furflix.app.ui.screens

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.furflix.app.data.model.GalleryScrollAnchor
import com.furflix.app.ui.components.GalleryScrollMemory
import com.furflix.app.ui.components.SessionScrollMemory
import com.furflix.app.ui.components.buildTimelineNodes
import com.furflix.app.ui.components.lazyListHandle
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
import com.furflix.app.data.local.DownloadedMediaRegistry
import com.furflix.app.data.model.ComicSeriesParser
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.ComicSeriesResolveState
import com.furflix.app.data.remote.ComicSeriesResolver
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.translate.data.HtmlEntities
import com.furflix.app.ui.components.DocumentChapterItem
import com.furflix.app.ui.components.DocumentViewerScreen
import com.furflix.app.ui.components.HtmlTextView
import com.furflix.app.ui.components.PdfViewerScreen
import com.furflix.app.ui.components.ProgressiveImageContent
import com.furflix.app.ui.components.ZoomableImageViewer
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.utils.DocumentTextExtractor
import com.furflix.app.viewmodel.MainViewModel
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
 * Immersive vertical waterfall comic & Story ("store") series reader.
 *
 * - Caches resolved series link tables in [ComicSeriesCache] for instant re-opening, with an
 *   in-page Refresh button to invalidate and re-crawl live;
 * - Automatically detects & repairs duplicate/self/swapped/broken description links;
 * - Automatically routes Story/Document ("store") series into the self-developed ReadEra-style
 *   [DocumentViewerScreen] with paged/scroll reading, chapter TOC, inline images, and v3 progress;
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

    var refreshEpoch by rememberSaveable(startPostId) { mutableIntStateOf(0) }

    var resolveState by remember(startPostId) {
        val memHit = seriesCache.peekByPostId(startPostId)
        if (memHit != null && memHit.pages.size >= 2) {
            val enriched = memHit.pages.map { stub ->
                viewModel.peekSubmission(stub.id) ?: stub
            }
            mutableStateOf(memHit.copy(pages = enriched))
        } else {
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
    }

    LaunchedEffect(startPostId, refreshEpoch) {
        val forceRefresh = refreshEpoch > 0
        // If we already restored the full resolved series synchronously from memory cache (e.g.
        // returning from PostDetailScreen), do not re-emit a 1-page intermediate state.
        if (!forceRefresh && !resolveState.isResolving && resolveState.pages.size >= 2) {
            return@LaunchedEffect
        }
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
            if (!forceRefresh && next.pages.size < resolveState.pages.size && next.isResolving) {
                return@collect
            }
            resolveState = next
            if (next.pages.size >= 2) {
                seriesCache.putMemorySnapshot(startPostId, next)
            }
        }
    }

    val pages = resolveState.pages

    // ── Story ("store") Series Mode: Self-Developed ReadEra-style DocumentViewerScreen ──
    var activeStoryPostId by remember(startPostId) { mutableStateOf(startPostId) }
    var loadingChapterPostId by remember(startPostId) { mutableStateOf<String?>(null) }
    var pdfFallbackTarget by remember(startPostId) { mutableStateOf<Pair<String, String>?>(null) }

    val activeStoryIndex = remember(pages, activeStoryPostId) {
        val byActive = pages.indexOfFirst { it.id == activeStoryPostId }
        if (byActive >= 0) byActive
        else pages.indexOfFirst { it.id == startPostId }.coerceAtLeast(0)
    }
    val activeStoryStub = pages.getOrNull(activeStoryIndex)
    val activeStoryResolved = activeStoryStub?.let { submissionDetails[it.id] ?: it }

    LaunchedEffect(resolveState.isStorySeries, activeStoryStub?.id, refreshEpoch) {
        if (!resolveState.isStorySeries) return@LaunchedEffect
        val stub = activeStoryStub ?: return@LaunchedEffect
        val existing = if (refreshEpoch > 0) null else viewModel.peekSubmission(stub.id)
        val needsFetch = existing == null ||
            (existing.fileUrl.isBlank() && existing.storyText.isBlank() && existing.description.isBlank())
        if (needsFetch) {
            loadingChapterPostId = stub.id
            val fetched = withContext(Dispatchers.IO) {
                runCatching { repository.getSubmission(stub.id, loadStoryText = true) }.getOrNull()
            }
            if (fetched != null) {
                viewModel.cacheResolvedSubmission(fetched)
            }
            if (loadingChapterPostId == stub.id) {
                loadingChapterPostId = null
            }
        }
        // Politely warm metadata for the next chapter so chapter-to-chapter turning is instant
        val nextStub = pages.getOrNull(activeStoryIndex + 1)
        if (nextStub != null) {
            val nextExisting = viewModel.peekSubmission(nextStub.id)
            if (nextExisting == null || (nextExisting.fileUrl.isBlank() && nextExisting.storyText.isBlank())) {
                withContext(Dispatchers.IO) {
                    runCatching { repository.getSubmission(nextStub.id, loadStoryText = true) }
                        .getOrNull()
                        ?.let { viewModel.cacheResolvedSubmission(it) }
                }
            }
        }
    }

    if (resolveState.isStorySeries && pages.isNotEmpty() && activeStoryResolved != null) {
        val pdfTarget = pdfFallbackTarget
        if (pdfTarget != null) {
            PdfViewerScreen(
                pdfUrl = pdfTarget.first,
                title = pdfTarget.second,
                onClose = { pdfFallbackTarget = null }
            )
            return
        }

        val chapterItems = remember(pages, submissionDetails) {
            pages.map { p ->
                val rich = submissionDetails[p.id] ?: p
                DocumentChapterItem(
                    postId = p.id,
                    title = HtmlEntities.decodeDisplayText(rich.title.ifBlank { "#${p.id}" }),
                    fileUrl = rich.fileUrl,
                    initialText = rich.storyText,
                    coverUrl = rich.fullImageUrl.ifBlank { rich.thumbnailUrl }.ifBlank { null }
                )
            }
        }

        val activeTitle = HtmlEntities.decodeDisplayText(
            activeStoryResolved.title.ifBlank { resolveState.seriesTitle.ifBlank { "#${activeStoryResolved.id}" } }
        )
        val activeFileUrl = activeStoryResolved.fileUrl
        val activeExt = activeStoryResolved.fileExt.trim().lowercase(Locale.ROOT).ifEmpty {
            activeFileUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
        val activeInitialText = remember(activeStoryResolved.id, activeStoryResolved.storyText, activeFileUrl, activeStoryResolved.description) {
            when {
                activeStoryResolved.storyText.isNotBlank() -> activeStoryResolved.storyText
                activeFileUrl.isBlank() && activeStoryResolved.description.isNotBlank() ->
                    DocumentTextExtractor.htmlToParagraphs(activeStoryResolved.description).joinToString("\n\n")
                else -> ""
            }
        }
        val activeCoverUrl = activeStoryResolved.fullImageUrl
            .ifBlank { activeStoryResolved.thumbnailUrl }
            .ifBlank { null }
        val isFetchingActiveDetail = loadingChapterPostId == activeStoryResolved.id &&
            activeFileUrl.isBlank() && activeInitialText.isBlank()

        if (isFetchingActiveDetail) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0A0D)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = activeTitle,
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        } else {
            DocumentViewerScreen(
                title = activeTitle,
                fileUrl = activeFileUrl,
                initialText = activeInitialText,
                onClose = onBack,
                sourceLabel = activeExt.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
                    ?: HtmlEntities.decodeDisplayText(resolveState.seriesTitle).takeIf { it.isNotBlank() },
                coverUrl = activeCoverUrl,
                chapters = chapterItems,
                currentChapterIndex = activeStoryIndex,
                onSelectChapter = { idx ->
                    pages.getOrNull(idx)?.let { picked ->
                        activeStoryPostId = picked.id
                    }
                },
                onSwitchToPdfPages = if (activeExt == "pdf" && activeFileUrl.isNotBlank()) {
                    { pdfFallbackTarget = activeFileUrl to activeTitle }
                } else {
                    null
                },
                onRefreshSeries = { refreshEpoch++ },
                isResolvingSeries = resolveState.isResolving
            )
        }
        return
    }

    // ── Image Comic Waterfall Reader Mode ────────────────────────────────────────────────
    val listState = rememberLazyListState()
    val comicGalleryKey = remember(startPostId) { "comic_series_$startPostId" }
    val comicDetailSourceKey = remember(startPostId) { "comic_$startPostId" }
    val rememberTimelinePosition by repository.rememberTimelinePositionState.collectAsState()
    val savedPositions by repository.scrollPositionsState.collectAsState()
    val positionsLoaded by repository.scrollPositionsLoaded.collectAsState()
    var hasAlignedStart by rememberSaveable(startPostId, refreshEpoch) { mutableStateOf(false) }

    val openComicPostDetail: (String) -> Unit = { targetId ->
        hasAlignedStart = true
        if (pages.isNotEmpty()) {
            seriesCache.putMemorySnapshot(startPostId, resolveState)
            val idx = listState.firstVisibleItemIndex.coerceAtLeast(0)
            val offset = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
            val anchor = GalleryScrollAnchor(idx, offset, pages.getOrNull(idx)?.id)
            SessionScrollMemory.put(comicGalleryKey, anchor)
            if (rememberTimelinePosition) {
                scope.launch { repository.saveScrollAnchor(comicGalleryKey, anchor) }
            }
        }
        onOpenPostDetail(targetId)
    }

    // Scroll to the page the user came from once on initial entry (never override restored/remembered position)
    LaunchedEffect(pages.size, resolveState.isResolving, rememberTimelinePosition, positionsLoaded) {
        if (hasAlignedStart || pages.size <= 1) return@LaunchedEffect
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            hasAlignedStart = true
            return@LaunchedEffect
        }
        if (rememberTimelinePosition) {
            if (!positionsLoaded) return@LaunchedEffect
            val savedAnchor = SessionScrollMemory.get(comicGalleryKey)
                ?: GalleryScrollAnchor.decode(savedPositions[comicGalleryKey])
            if (savedAnchor != null && (savedAnchor.index > 0 || savedAnchor.offsetPx > 0 || savedAnchor.anchorId != null)) {
                hasAlignedStart = true
                return@LaunchedEffect
            }
        }
        val startIdx = pages.indexOfFirst { it.id == startPostId }
        if (startIdx > 0) {
            listState.scrollToItem(startIdx)
            if (!resolveState.isResolving) hasAlignedStart = true
        } else if (!resolveState.isResolving) {
            hasAlignedStart = true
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
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
            val comicTimelineHandle = remember(listState) { lazyListHandle(listState) }
            val comicTimelineNodes = remember(pages) { buildTimelineNodes(pages) }
            GalleryScrollMemory(
                galleryKey = comicGalleryKey,
                handle = comicTimelineHandle,
                nodes = comicTimelineNodes,
                submissions = pages,
                resetEpoch = refreshEpoch,
                detailSourceKey = comicDetailSourceKey,
                modifier = Modifier.fillMaxSize()
            ) {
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
                        onOpenDetail = { openComicPostDetail(resolved.id) }
                    )
                }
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
                                text = HtmlEntities.decodeDisplayText(resolveState.seriesTitle)
                                    .ifBlank { stringResource(R.string.comic_reader_title_fallback) },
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
                                        color = MaterialTheme.colorScheme.primary,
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
                                        color = MaterialTheme.colorScheme.primary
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
                                    color = MaterialTheme.colorScheme.primary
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
                            IconButton(onClick = { openComicPostDetail(activePage.id) }) {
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
                        color = MaterialTheme.colorScheme.primary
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
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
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
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                                .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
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
                                color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.width(26.dp)
                            )
                            Text(
                                text = HtmlEntities.decodeDisplayText(item.title).ifBlank { "#${item.id}" },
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
                color = if (isStartPage) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)
            ) {
                Text(
                    text = "$pageNumber / $totalPages",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isStartPage) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(
                text = HtmlEntities.decodeDisplayText(submission.title).ifBlank { "#${submission.id}" },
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
                    text = HtmlEntities.decodeDisplayText(submission.title),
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
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
