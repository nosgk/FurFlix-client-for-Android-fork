package com.furflix.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.furflix.app.R
import com.furflix.app.translate.data.StoryGranularity
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationSettings
import com.furflix.app.translate.ui.DocumentTranslationSettingsDialog
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.ui.theme.BorderDark
import com.furflix.app.ui.theme.CardBackground
import com.furflix.app.ui.theme.FA_Accent
import com.furflix.app.ui.theme.MutedText
import com.furflix.app.ui.theme.SubtleGray
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Single downloaded/parsed Story ("store") work inside a spliced multi-chapter book.
 */
data class SplicedStoryChapter(
    val postId: String,
    val chapterIndex: Int,
    val title: String,
    val paragraphs: List<String> = emptyList(),
    val media: List<ByteArray> = emptyList(),
    val isLoading: Boolean = true,
    val failed: Boolean = false,
    val sourceLabel: String = ""
)

private sealed interface SplicedRowItem {
    val key: String
    val chapterIndex: Int

    data class ChapterDivider(
        override val key: String,
        override val chapterIndex: Int,
        val chapter: SplicedStoryChapter,
        val isFirstChapter: Boolean
    ) : SplicedRowItem

    data class ChapterStatus(
        override val key: String,
        override val chapterIndex: Int,
        val chapter: SplicedStoryChapter
    ) : SplicedRowItem

    data class ParagraphRow(
        override val key: String,
        override val chapterIndex: Int,
        val paragraphIndex: Int,
        val text: String,
        val entries: List<TranslationEntry>
    ) : SplicedRowItem

    data class MediaRow(
        override val key: String,
        override val chapterIndex: Int,
        val bytes: ByteArray
    ) : SplicedRowItem
}

/**
 * Self-developed spliced Story ("store") series reader built on top of [DocumentViewerScreen]'s
 * typography, native text selection, bilingual translation pipeline, search, and .txt export.
 *
 * Features:
 * - Seamless continuous vertical reading across all downloaded chapters in a series;
 * - Prominent ornamental inter-work dividers clearly displaying "下面是 xxx" / "Next up: xxx";
 * - Interactive Table of Contents (目录) sheet with live chapter tracking and instant jump;
 * - Working bottom chapter slider, in-page Refresh button, Find-in-book, Copy All, and Export .txt.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SplicedStoryReaderScreen(
    seriesTitle: String,
    author: String,
    chapters: List<SplicedStoryChapter>,
    initialChapterIndex: Int,
    isResolvingSeries: Boolean,
    downloadedCount: Int,
    totalToDownload: Int,
    resolvedFromCache: Boolean,
    autoCorrectedLinks: Int,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetryChapter: (String) -> Unit,
    onOpenPostDetail: (String) -> Unit,
    onNavigateToUser: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = rememberTranslationPrefs()
    val settings = remember { TranslationSettings.getInstance(context) }
    val documentConfig by settings.documentConfig
        .collectAsState(initial = com.furflix.app.translate.data.TranslationConfig())
    val docOverride by settings.docOverrideFlow.collectAsState(initial = false)

    // Flatten all chapters into a single virtualized LazyColumn feed with chapter dividers
    val flattened = remember(chapters, prefs.storyGranularity, documentConfig) {
        val rows = ArrayList<SplicedRowItem>(chapters.size * 16)
        val chapterStartRowIndex = HashMap<Int, Int>(chapters.size)
        val allEntries = ArrayList<TranslationEntry>()
        val blockEntriesByRow = ArrayList<List<TranslationEntry>>()

        chapters.forEachIndexed { idx, ch ->
            chapterStartRowIndex[idx] = rows.size
            rows.add(
                SplicedRowItem.ChapterDivider(
                    key = "div_${ch.postId}",
                    chapterIndex = idx,
                    chapter = ch,
                    isFirstChapter = idx == 0
                )
            )
            blockEntriesByRow.add(emptyList())

            if (ch.isLoading || ch.failed || (ch.paragraphs.isEmpty() && ch.media.isEmpty())) {
                rows.add(
                    SplicedRowItem.ChapterStatus(
                        key = "status_${ch.postId}",
                        chapterIndex = idx,
                        chapter = ch
                    )
                )
                blockEntriesByRow.add(emptyList())
            } else {
                ch.paragraphs.forEachIndexed { pIdx, paragraph ->
                    val units = if (prefs.storyGranularity == StoryGranularity.SENTENCE) {
                        splitSentences(paragraph)
                    } else {
                        listOf(paragraph)
                    }
                    val entries = units.map {
                        TranslationEntry(
                            text = it,
                            category = TranslationCategory.DESCRIPTION,
                            configOverride = settings.documentConfig
                        )
                    }
                    allEntries.addAll(entries)
                    rows.add(
                        SplicedRowItem.ParagraphRow(
                            key = "p_${ch.postId}_$pIdx",
                            chapterIndex = idx,
                            paragraphIndex = pIdx,
                            text = paragraph,
                            entries = entries
                        )
                    )
                    blockEntriesByRow.add(entries)
                }
                ch.media.forEachIndexed { mIdx, bytes ->
                    rows.add(
                        SplicedRowItem.MediaRow(
                            key = "m_${ch.postId}_$mIdx",
                            chapterIndex = idx,
                            bytes = bytes
                        )
                    )
                    blockEntriesByRow.add(emptyList())
                }
            }
        }
        Triple(rows, chapterStartRowIndex, allEntries to blockEntriesByRow)
    }

    val rows = flattened.first
    val chapterStartRowIndex = flattened.second
    val allEntries = flattened.third.first
    val blockEntriesByRow = flattened.third.second

    DisposableEffect(allEntries) {
        onDispose { allEntries.forEach { it.cancel() } }
    }

    val listState = rememberLazyListState()
    var hasAlignedInitial by remember(seriesTitle, initialChapterIndex) { mutableStateOf(false) }

    // Align to the chapter the user opened from once its divider exists
    LaunchedEffect(chapterStartRowIndex, initialChapterIndex, chapters.size) {
        if (!hasAlignedInitial && initialChapterIndex > 0) {
            val targetRow = chapterStartRowIndex[initialChapterIndex]
            if (targetRow != null && targetRow < rows.size) {
                listState.scrollToItem(targetRow)
                hasAlignedInitial = true
            }
        } else if (!hasAlignedInitial && chapters.isNotEmpty() && !isResolvingSeries) {
            hasAlignedInitial = true
        }
    }

    // Track active chapter reactively from visible LazyColumn rows (never stale!)
    val currentChapterIndex by remember(rows) {
        derivedStateOf {
            if (rows.isEmpty()) return@derivedStateOf 0
            val visible = listState.layoutInfo.visibleItemsInfo
            val anchorIdx = if (visible.isNotEmpty()) {
                val viewportMid = (listState.layoutInfo.viewportStartOffset + listState.layoutInfo.viewportEndOffset) / 2
                visible.minByOrNull { kotlin.math.abs((it.offset + it.size / 2) - viewportMid) }?.index
                    ?: listState.firstVisibleItemIndex
            } else {
                listState.firstVisibleItemIndex
            }
            rows.getOrNull(anchorIdx.coerceIn(0, rows.lastIndex))?.chapterIndex ?: 0
        }
    }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(0f) }
    var sliderScrollJob by remember { mutableStateOf<Job?>(null) }
    val displayChapterIndex = if (isDraggingSlider) {
        sliderValue.roundToInt().coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    } else {
        currentChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
    }

    // Find-in-book across all spliced chapters
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var matchCursor by remember { mutableIntStateOf(0) }
    val matchRowIndices = remember(rows, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else rows.withIndex().mapNotNull { (idx, item) ->
            when (item) {
                is SplicedRowItem.ParagraphRow -> if (item.text.contains(q, ignoreCase = true)) idx else null
                is SplicedRowItem.ChapterDivider -> if (item.chapter.title.contains(q, ignoreCase = true)) idx else null
                else -> null
            }
        }
    }

    fun jumpToChapter(chapterIdx: Int, animate: Boolean = false) {
        hasAlignedInitial = true
        val targetRow = chapterStartRowIndex[chapterIdx] ?: return
        sliderScrollJob?.cancel()
        sliderScrollJob = scope.launch {
            runCatching {
                if (animate) listState.animateScrollToItem(targetRow)
                else listState.scrollToItem(targetRow)
            }
        }
    }

    fun scrollToMatch(index: Int) {
        if (matchRowIndices.isEmpty()) return
        matchCursor = ((index % matchRowIndices.size) + matchRowIndices.size) % matchRowIndices.size
        scope.launch { runCatching { listState.animateScrollToItem(matchRowIndices[matchCursor]) } }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showTranslationSettings by remember { mutableStateOf(false) }

    BackHandler(enabled = showTocSheet) { showTocSheet = false }

    val totalParagraphCount = remember(chapters) { chapters.sumOf { it.paragraphs.size } }
    val allCopiedToast = stringResource(R.string.toast_document_full_copied)
    val txtSavedTemplate = stringResource(R.string.toast_document_txt_saved)
    val txtFailedText = stringResource(R.string.toast_document_txt_failed)
    val dividerExportTemplate = stringResource(R.string.comic_story_divider_below)

    fun buildCombinedExportParagraphs(): List<String> = buildList {
        chapters.forEachIndexed { idx, ch ->
            if (idx > 0) {
                add("──────────────────────────────")
                add(String.format(dividerExportTemplate, ch.title.ifBlank { "#${ch.postId}" }))
                add("──────────────────────────────")
            } else {
                add("【${ch.title.ifBlank { "#${ch.postId}" }}】")
            }
            addAll(ch.paragraphs)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A0A0C)) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ── Top Collapsible Header + Find Bar + Translation Bar ──
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF50C0F16))
                            .statusBarsPadding()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = Color.White
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = seriesTitle.ifBlank { stringResource(R.string.comic_reader_title_fallback) },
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
                                    if (author.isNotBlank()) {
                                        Text(
                                            text = author,
                                            fontSize = 11.sp,
                                            color = FA_Accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.clickable(onClick = onNavigateToUser)
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.comic_story_spliced_subtitle,
                                            (displayChapterIndex + 1).coerceAtMost(chapters.size.coerceAtLeast(1)),
                                            chapters.size.coerceAtLeast(1)
                                        ),
                                        fontSize = 11.sp,
                                        color = SubtleGray,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = onRefresh,
                                enabled = !isResolvingSeries
                            ) {
                                if (isResolvingSeries) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = FA_Accent
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.comic_reader_refresh),
                                        tint = Color.White
                                    )
                                }
                            }
                            IconButton(onClick = { showTocSheet = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.FormatListBulleted,
                                    contentDescription = stringResource(R.string.comic_reader_toc),
                                    tint = FA_Accent
                                )
                            }
                            IconButton(onClick = { findOpen = !findOpen }) {
                                Icon(
                                    Icons.Default.FindInPage,
                                    contentDescription = stringResource(R.string.cd_document_find),
                                    tint = if (findOpen) FA_Accent else Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    val combined = buildCombinedExportParagraphs()
                                    clipboard.setText(AnnotatedString(combined.joinToString("\n\n")))
                                    android.widget.Toast.makeText(context, allCopiedToast, android.widget.Toast.LENGTH_SHORT).show()
                                },
                                enabled = totalParagraphCount > 0
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_document_copy_all),
                                    tint = if (totalParagraphCount == 0) MutedText else Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        val saved = exportTextToDownloads(context, seriesTitle.ifBlank { "story_series" }, buildCombinedExportParagraphs())
                                        android.widget.Toast.makeText(
                                            context,
                                            if (saved != null) String.format(txtSavedTemplate, saved) else txtFailedText,
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = totalParagraphCount > 0
                            ) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = stringResource(R.string.cd_document_save_txt),
                                    tint = if (totalParagraphCount == 0) MutedText else Color.White
                                )
                            }
                            IconButton(onClick = { showTranslationSettings = true }) {
                                Icon(
                                    Icons.Default.Translate,
                                    contentDescription = stringResource(R.string.document_translation_service),
                                    tint = if (docOverride) FA_Accent else Color.White
                                )
                            }
                        }

                        // Status badges (downloading progress / cache hit / auto-corrected links)
                        val isDownloading = totalToDownload > 0 && downloadedCount < totalToDownload
                        if (isDownloading || resolvedFromCache || autoCorrectedLinks > 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isDownloading) {
                                    Text(
                                        text = stringResource(R.string.comic_story_downloading, downloadedCount, totalToDownload),
                                        fontSize = 11.sp,
                                        color = FA_Accent,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (resolvedFromCache) {
                                    StatusPill(
                                        text = stringResource(R.string.comic_reader_cached_badge),
                                        color = Color(0xFF4FC3F7)
                                    )
                                }
                                if (autoCorrectedLinks > 0) {
                                    StatusPill(
                                        text = stringResource(R.string.comic_reader_autocorrected_badge, autoCorrectedLinks),
                                        color = Color(0xFF81C784)
                                    )
                                }
                            }
                            if (isDownloading) {
                                LinearProgressIndicator(
                                    progress = { (downloadedCount.toFloat() / totalToDownload.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(2.dp),
                                    color = FA_Accent,
                                    trackColor = Color.White.copy(alpha = 0.1f)
                                )
                            }
                        }

                        // Find bar
                        AnimatedVisibility(
                            visible = findOpen,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 8.dp)
                            ) {
                                OutlinedTextField(
                                    value = findQuery,
                                    onValueChange = {
                                        findQuery = it
                                        matchCursor = 0
                                    },
                                    singleLine = true,
                                    placeholder = {
                                        Text(stringResource(R.string.document_find_hint), fontSize = 13.sp, color = MutedText)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (findQuery.isBlank()) "" else "${if (matchRowIndices.isEmpty()) 0 else matchCursor + 1}/${matchRowIndices.size}",
                                    fontSize = 12.sp,
                                    color = SubtleGray,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                IconButton(onClick = { scrollToMatch(matchCursor - 1) }, enabled = matchRowIndices.isNotEmpty()) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.document_find_prev), tint = Color.White)
                                }
                                IconButton(onClick = { scrollToMatch(matchCursor + 1) }, enabled = matchRowIndices.isNotEmpty()) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.document_find_next), tint = Color.White)
                                }
                            }
                        }

                        if (totalParagraphCount > 0) {
                            StoryReaderHeader(
                                entries = allEntries,
                                paragraphCount = totalParagraphCount,
                                prefs = prefs,
                                settings = settings,
                                scope = scope,
                                blockEntries = blockEntriesByRow,
                                visibleRangeProvider = {
                                    val vis = listState.layoutInfo.visibleItemsInfo
                                    if (vis.isEmpty()) 0..0 else vis.first().index..vis.last().index
                                }
                            )
                        }
                        HorizontalDivider(color = BorderDark, thickness = 1.dp)
                    }
                }

                // ── Main Spliced Story Feed ──
                val bottomNavPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 86.dp
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = 18.dp,
                        end = 18.dp,
                        top = 14.dp,
                        bottom = bottomNavPad
                    )
                ) {
                    items(count = rows.size, key = { idx -> rows[idx].key }) { idx ->
                        when (val item = rows.getOrNull(idx) ?: return@items) {
                            is SplicedRowItem.ChapterDivider -> {
                                StoryChapterDividerCard(
                                    chapterNumber = item.chapterIndex + 1,
                                    totalChapters = chapters.size.coerceAtLeast(1),
                                    title = item.chapter.title.ifBlank { "#${item.chapter.postId}" },
                                    sourceLabel = item.chapter.sourceLabel,
                                    isFirstChapter = item.isFirstChapter,
                                    onOpenDetail = { onOpenPostDetail(item.chapter.postId) },
                                    onTap = { controlsVisible = !controlsVisible }
                                )
                                Spacer(Modifier.height(14.dp))
                            }
                            is SplicedRowItem.ChapterStatus -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = CardBackground,
                                    border = BorderStroke(1.dp, BorderDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        if (item.chapter.isLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = FA_Accent
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = stringResource(R.string.comic_story_chapter_loading),
                                                fontSize = 13.sp,
                                                color = SubtleGray
                                            )
                                        } else {
                                            Text(
                                                text = stringResource(R.string.comic_story_chapter_failed),
                                                fontSize = 13.sp,
                                                color = SubtleGray,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { onRetryChapter(item.chapter.postId) }) {
                                                Icon(
                                                    Icons.Default.Refresh,
                                                    contentDescription = stringResource(R.string.downloads_retry),
                                                    tint = FA_Accent
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            is SplicedRowItem.ParagraphRow -> {
                                DocumentParagraph(
                                    paragraph = item.text,
                                    highlightQuery = findQuery.trim(),
                                    entries = item.entries,
                                    prefs = prefs,
                                    onTap = { controlsVisible = !controlsVisible }
                                )
                                Spacer(Modifier.height(14.dp))
                            }
                            is SplicedRowItem.MediaRow -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CardBackground,
                                    border = BorderStroke(1.dp, BorderDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 12.dp)
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context).data(item.bytes).build(),
                                        imageLoader = ImageLoaderFactory.getInstance(context),
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── Bottom Collapsible Chapter Scrubber ──
            AnimatedVisibility(
                visible = controlsVisible && chapters.size > 1,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xF00B0F18),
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
                            text = "${displayChapterIndex + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = FA_Accent
                        )
                        Slider(
                            value = displayChapterIndex.toFloat(),
                            onValueChange = { value ->
                                isDraggingSlider = true
                                sliderValue = value
                                val target = value.roundToInt().coerceIn(0, chapters.lastIndex)
                                jumpToChapter(target, animate = false)
                            },
                            onValueChangeFinished = {
                                val target = sliderValue.roundToInt().coerceIn(0, chapters.lastIndex)
                                jumpToChapter(target, animate = false)
                                isDraggingSlider = false
                            },
                            valueRange = 0f..(chapters.lastIndex.coerceAtLeast(1)).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = FA_Accent,
                                activeTrackColor = FA_Accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${chapters.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }

    // ── Table of Contents (目录) Bottom Sheet ──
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
                        text = stringResource(R.string.comic_reader_toc_header, chapters.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(chapters, key = { _, ch -> "story_toc_${ch.postId}" }) { idx, ch ->
                        val active = idx == currentChapterIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) FA_Accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable {
                                    showTocSheet = false
                                    jumpToChapter(idx, animate = true)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (active) FA_Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) FA_Accent else Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ch.title.ifBlank { "#${ch.postId}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) Color.White else Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = when {
                                    ch.isLoading -> stringResource(R.string.comic_story_chapter_loading)
                                    ch.failed -> stringResource(R.string.comic_story_chapter_failed)
                                    else -> stringResource(R.string.comic_story_chapter_paragraphs, ch.paragraphs.size)
                                }
                                Text(
                                    text = meta,
                                    fontSize = 11.sp,
                                    color = if (ch.failed) Color(0xFFFF8A80) else SubtleGray,
                                    maxLines = 1
                                )
                            }
                            if (ch.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.6.dp,
                                    color = FA_Accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTranslationSettings) {
        DocumentTranslationSettingsDialog(onDismiss = { showTranslationSettings = false })
    }
}

/**
 * Beautiful ornamental inter-work divider separating spliced Story works, clearly announcing
 * "下面是 xxx" / "Next up: xxx" so the reader always knows which work follows below.
 */
@Composable
private fun StoryChapterDividerCard(
    chapterNumber: Int,
    totalChapters: Int,
    title: String,
    sourceLabel: String,
    isFirstChapter: Boolean,
    onOpenDetail: () -> Unit,
    onTap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirstChapter) 4.dp else 24.dp, bottom = 6.dp)
            .clickable(onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!isFirstChapter) {
            // Ornamental gradient hairline with central sparkle emblem
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, FA_Accent.copy(alpha = 0.55f))
                            )
                        )
                )
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = FA_Accent.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(FA_Accent.copy(alpha = 0.55f), Color.Transparent)
                            )
                        )
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        FA_Accent.copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.14f),
                        FA_Accent.copy(alpha = 0.35f)
                    )
                )
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                FA_Accent.copy(alpha = 0.13f),
                                Color(0xFF141824)
                            )
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = FA_Accent.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = stringResource(R.string.comic_story_chapter_badge, chapterNumber, totalChapters),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = FA_Accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (sourceLabel.isNotBlank()) {
                                Text(
                                    text = sourceLabel,
                                    fontSize = 10.sp,
                                    color = SubtleGray,
                                    maxLines = 1
                                )
                            }
                            IconButton(
                                onClick = onOpenDetail,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.comic_reader_open_detail),
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = if (isFirstChapter) {
                            stringResource(R.string.comic_story_divider_first, title)
                        } else {
                            stringResource(R.string.comic_story_divider_below, title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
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
