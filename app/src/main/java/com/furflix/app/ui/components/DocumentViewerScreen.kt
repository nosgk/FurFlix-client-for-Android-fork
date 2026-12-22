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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.furflix.app.R
import com.furflix.app.data.local.DocFileCache
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.DocReadingProgressEntity
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import com.furflix.app.translate.data.StoryGranularity
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationDisplayMode
import com.furflix.app.translate.data.TranslationSettings
import com.furflix.app.translate.ui.DocumentTranslationSettingsDialog
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.ui.theme.BorderDark
import com.furflix.app.ui.theme.MutedText
import com.furflix.app.ui.theme.SubtleGray
import com.furflix.app.utils.DocumentTextExtractor
import com.furflix.app.utils.DocumentTextExtractor.DocumentBlock
import com.furflix.app.utils.PdfTextExtractor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 系列文档连续阅读的章节项。 */
data class DocumentChapterItem(
    val postId: String,
    val title: String,
    val fileUrl: String = "",
    val initialText: String = "",
    val coverUrl: String? = null
)

/** 对标 ReadEra 的四套护眼阅读主题。 */
private enum class ReaderTheme(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val labelRes: Int
) {
    NIGHT(
        bg = Color(0xFF0A0A0D),
        surface = Color(0xFF15161B),
        text = Color(0xFFE2E2E6),
        secondary = Color(0xFF8E919A),
        divider = Color(0xFF262830),
        labelRes = R.string.doc_theme_night
    ),
    TWILIGHT(
        bg = Color(0xFF1E2229),
        surface = Color(0xFF272C35),
        text = Color(0xFFD9DEE7),
        secondary = Color(0xFF9AA3B2),
        divider = Color(0xFF353B47),
        labelRes = R.string.doc_theme_twilight
    ),
    SEPIA(
        bg = Color(0xFFF4ECD8),
        surface = Color(0xFFE9DEC4),
        text = Color(0xFF3B2F23),
        secondary = Color(0xFF786754),
        divider = Color(0xFFD5C7A8),
        labelRes = R.string.doc_theme_sepia
    ),
    DAY(
        bg = Color(0xFFFAFAFA),
        surface = Color(0xFFEEEEEE),
        text = Color(0xFF1C1C1E),
        secondary = Color(0xFF66666B),
        divider = Color(0xFFDDDDDF),
        labelRes = R.string.doc_theme_day
    )
}

private enum class ReaderLayoutMode { PAGED, SCROLL }

/** 文档渲染单元：绑定文本块与翻译条目，或图片块。 */
private sealed class RenderBlock {
    data class TextBlock(
        val text: String,
        val isHeading: Boolean,
        val headingLevel: Int,
        val entries: List<TranslationEntry>,
        val paragraphIndex: Int
    ) : RenderBlock()

    data class ImageBlock(
        val bytes: ByteArray? = null,
        val url: String? = null,
        val caption: String = ""
    ) : RenderBlock()
}

private data class ReaderPage(
    val blocks: List<RenderBlock>,
    val firstParagraphIndex: Int
)

/**
 * 自研全屏文档阅读器（对标 ReadEra 阅读体验）：
 * - 支持翻页阅读（HorizontalPager + 左/中/右三区点击翻页与控栏 + 沉浸式页眉页脚进度）与滚动阅读一键切换；
 * - 支持更多格式：txt / md / html / docx / odt / rtf / epub / fb2 / pdf；
 * - 图文混排：docx / odt / epub / fb2 / rtf / html / pdf 内嵌图片按原文位置展示，封面图首屏呈现，点击图片全屏放大；
 * - 四套护眼阅读主题（夜间/柔和灰/羊皮纸/日间）、字号与行距实时调节；
 * - 全文查找高亮、原生拖选复制、导出 .txt、逐段/逐句双语翻译与系列章节目录连续阅读。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    title: String,
    fileUrl: String,
    initialText: String,
    onClose: () -> Unit,
    sourceLabel: String? = null,
    coverUrl: String? = null,
    chapters: List<DocumentChapterItem> = emptyList(),
    currentChapterIndex: Int = 0,
    onSelectChapter: ((Int) -> Unit)? = null,
    onSwitchToPdfPages: (() -> Unit)? = null,
    onRefreshSeries: (() -> Unit)? = null,
    isResolvingSeries: Boolean = false
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = rememberTranslationPrefs()
    val settings = remember { TranslationSettings.getInstance(context) }
    val documentConfig by settings.documentConfig
        .collectAsState(initial = com.furflix.app.translate.data.TranslationConfig())
    val docOverride by settings.docOverrideFlow.collectAsState(initial = false)

    // ReadEra 风格阅读偏好（会话内保持，切换章节不重置）
    var layoutModeName by rememberSaveable { mutableStateOf(ReaderLayoutMode.PAGED.name) }
    val layoutMode = runCatching { ReaderLayoutMode.valueOf(layoutModeName) }.getOrDefault(ReaderLayoutMode.PAGED)
    var themeName by rememberSaveable { mutableStateOf(ReaderTheme.NIGHT.name) }
    val readerTheme = runCatching { ReaderTheme.valueOf(themeName) }.getOrDefault(ReaderTheme.NIGHT)
    var useSerifFont by rememberSaveable { mutableStateOf(false) }
    val readerFontFamily = if (useSerifFont) FontFamily.Serif else FontFamily.SansSerif
    var fontSizeSp by rememberSaveable { mutableFloatStateOf(17f) }
    var lineHeightMult by rememberSaveable { mutableFloatStateOf(1.6f) }

    // v3 数据库断点续读键（按 fileUrl 或 title 确定性映射到 64-bit ROWID）
    val progressKey = remember(fileUrl, title) {
        val raw = fileUrl.ifBlank { "inline:$title" }
        CompactBinaryCodec.stableNegativeKey(raw)
    }
    var restoredProgress by remember(progressKey) { mutableStateOf<DocReadingProgressEntity?>(null) }
    var hasAppliedRestoredProgress by remember(progressKey) { mutableStateOf(false) }
    LaunchedEffect(progressKey) {
        restoredProgress = withContext(Dispatchers.IO) {
            runCatching {
                FurFlixHistoryDatabase.getInstance(context).docReadingProgressDao().getSync(progressKey)
            }.getOrNull()
        }
    }

    var attempt by remember(fileUrl, initialText) { mutableIntStateOf(0) }
    var loading by remember(fileUrl, initialText) { mutableStateOf(initialText.isBlank()) }
    var failed by remember(fileUrl, initialText) { mutableStateOf(false) }
    var docBlocks by remember(fileUrl, initialText) { mutableStateOf<List<DocumentBlock>>(emptyList()) }
    var unsupported by remember(fileUrl, initialText) { mutableStateOf(false) }
    var pdfNoTextLayer by remember(fileUrl, initialText) { mutableStateOf(false) }
    var isPdf by remember(fileUrl, initialText) { mutableStateOf(false) }

    LaunchedEffect(fileUrl, initialText, attempt) {
        if (initialText.isNotBlank()) {
            val paras = DocumentTextExtractor.textToParagraphs(initialText)
            docBlocks = paras.map { DocumentBlock.Paragraph(it) }
            loading = false
            failed = false
            unsupported = false
            pdfNoTextLayer = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        unsupported = false
        pdfNoTextLayer = false
        val ext = fileUrl.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "").lowercase()
        isPdf = ext == "pdf"
        val file = if (isPdf || DocumentTextExtractor.isSupported(ext)) {
            DocFileCache.obtain(context, fileUrl, ext.ifBlank { "bin" }) {
                FurRepository.getInstance(context).fetchSubmissionFile(fileUrl)
            }
        } else null
        if (file == null) {
            unsupported = !isPdf && !DocumentTextExtractor.isSupported(ext)
            failed = !unsupported
            loading = false
            return@LaunchedEffect
        }
        if (isPdf) {
            val pdfText = PdfTextExtractor.extract(context, file)
            when {
                pdfText == null -> failed = true
                pdfText.isEmpty -> {
                    pdfNoTextLayer = true
                    docBlocks = emptyList()
                }
                else -> docBlocks = PdfTextExtractor.toDocumentBlocks(pdfText)
            }
        } else {
            val parsed = runCatching {
                DocumentTextExtractor.parse(ext, file.readBytes())
            }.getOrNull()
            val blocks = parsed?.effectiveBlocks.orEmpty()
            docBlocks = blocks
            failed = blocks.isEmpty()
        }
        loading = false
    }

    // 构造保序图文渲染块，同时将封面图（若有且文档自身无首图）优雅置于篇首
    val renderBlocks = remember(docBlocks, coverUrl, prefs.storyGranularity, documentConfig) {
        var pIdx = 0
        val list = ArrayList<RenderBlock>(docBlocks.size + 1)
        val firstIsImage = docBlocks.firstOrNull() is DocumentBlock.Image
        if (!coverUrl.isNullOrBlank() && !firstIsImage) {
            list.add(RenderBlock.ImageBlock(url = coverUrl))
        }
        for (block in docBlocks) {
            when (block) {
                is DocumentBlock.Heading -> {
                    val units = listOf(block.text)
                    list.add(
                        RenderBlock.TextBlock(
                            text = block.text,
                            isHeading = true,
                            headingLevel = block.level,
                            entries = units.map {
                                TranslationEntry(it, TranslationCategory.DESCRIPTION, configOverride = settings.documentConfig)
                            },
                            paragraphIndex = pIdx++
                        )
                    )
                }
                is DocumentBlock.Paragraph -> {
                    val units = if (prefs.storyGranularity == StoryGranularity.SENTENCE) {
                        splitSentences(block.text)
                    } else {
                        listOf(block.text)
                    }
                    list.add(
                        RenderBlock.TextBlock(
                            text = block.text,
                            isHeading = false,
                            headingLevel = 0,
                            entries = units.map {
                                TranslationEntry(it, TranslationCategory.DESCRIPTION, configOverride = settings.documentConfig)
                            },
                            paragraphIndex = pIdx++
                        )
                    )
                }
                is DocumentBlock.Image -> {
                    list.add(RenderBlock.ImageBlock(bytes = block.bytes, caption = block.caption))
                }
            }
        }
        list
    }

    val textBlocks = remember(renderBlocks) { renderBlocks.filterIsInstance<RenderBlock.TextBlock>() }
    val paragraphs = remember(textBlocks) { textBlocks.map { it.text } }
    val allEntries = remember(textBlocks) { textBlocks.flatMap { it.entries } }
    val blockEntriesList = remember(textBlocks) { textBlocks.map { it.entries } }
    DisposableEffect(allEntries) {
        onDispose { allEntries.forEach { it.cancel() } }
    }

    // 查找状态
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    var matchCursor by remember { mutableIntStateOf(0) }
    val matchRenderIndices = remember(renderBlocks, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else renderBlocks.withIndex().mapNotNull { (idx, block) ->
            if (block is RenderBlock.TextBlock && block.text.contains(q, ignoreCase = true)) idx else null
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showTranslationSettings by remember { mutableStateOf(false) }
    var previewImageBlock by remember { mutableStateOf<RenderBlock.ImageBlock?>(null) }

    val allCopiedToast = stringResource(R.string.toast_document_full_copied)
    val txtSavedTemplate = stringResource(R.string.toast_document_txt_saved)
    val txtFailedText = stringResource(R.string.toast_document_txt_failed)

    BackHandler(enabled = previewImageBlock != null) { previewImageBlock = null }

    Surface(modifier = Modifier.fillMaxSize(), color = readerTheme.bg) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val textMeasurer = rememberTextMeasurer()
            val viewportWidthPx = with(density) { (maxWidth - 40.dp).coerceAtLeast(220.dp).roundToPx() }
            val viewportHeightPx = with(density) { (maxHeight - 148.dp).coerceAtLeast(240.dp).roundToPx() }
            // ReadEra 级真像素精确断行分页（长段跨页自动无缝切分，零溢出）
            val pages = remember(
                renderBlocks,
                viewportWidthPx,
                viewportHeightPx,
                fontSizeSp,
                lineHeightMult,
                useSerifFont
            ) {
                paginateBlocksMeasured(
                    blocks = renderBlocks,
                    textMeasurer = textMeasurer,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    fontSizeSp = fontSizeSp,
                    lineHeightMult = lineHeightMult,
                    fontFamily = readerFontFamily,
                    blockGapPx = with(density) { 12.dp.roundToPx() }
                )
            }
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size.coerceAtLeast(1) })

            // 从 v3 数据库恢复上次阅读页码/滚动位置
            LaunchedEffect(progressKey, pages.size, restoredProgress) {
                val saved = restoredProgress
                if (!hasAppliedRestoredProgress && pages.isNotEmpty()) {
                    hasAppliedRestoredProgress = true
                    if (saved != null) {
                        val targetPage = saved.pageIndex.coerceIn(0, pages.lastIndex)
                        runCatching { pagerState.scrollToPage(targetPage) }
                        if (saved.scrollIndex > 0) {
                            runCatching { listState.scrollToItem(saved.scrollIndex.coerceAtMost(renderBlocks.lastIndex.coerceAtLeast(0))) }
                        }
                    } else {
                        runCatching { pagerState.scrollToPage(0) }
                    }
                }
            }

            // 阅读进度自动防抖落库 v3 数据库
            @OptIn(FlowPreview::class)
            LaunchedEffect(progressKey, pages.size, currentChapterIndex) {
                if (pages.isEmpty()) return@LaunchedEffect
                snapshotFlow { pagerState.currentPage to listState.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .debounce(600L)
                    .collect { (pg, scrollIdx) ->
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val dao = FurFlixHistoryDatabase.getInstance(context).docReadingProgressDao()
                                dao.upsertSync(
                                    DocReadingProgressEntity(
                                        docKey = progressKey,
                                        pageIndex = pg,
                                        totalPages = pages.size,
                                        chapterIndex = currentChapterIndex,
                                        scrollIndex = scrollIdx,
                                        updatedSec = CompactBinaryCodec.msToEpochSec(System.currentTimeMillis())
                                    )
                                )
                            }
                        }
                    }
            }

            fun jumpToRenderBlock(renderIndex: Int) {
                if (layoutMode == ReaderLayoutMode.SCROLL) {
                    scope.launch { runCatching { listState.animateScrollToItem(renderIndex) } }
                } else {
                    val targetBlock = renderBlocks.getOrNull(renderIndex) as? RenderBlock.TextBlock ?: return
                    val pageIdx = pages.indexOfFirst { p ->
                        p.blocks.any { it is RenderBlock.TextBlock && it.paragraphIndex == targetBlock.paragraphIndex }
                    }
                    if (pageIdx >= 0) {
                        scope.launch { runCatching { pagerState.animateScrollToPage(pageIdx) } }
                    }
                }
            }

            fun scrollToMatch(index: Int) {
                if (matchRenderIndices.isEmpty()) return
                matchCursor = ((index % matchRenderIndices.size) + matchRenderIndices.size) % matchRenderIndices.size
                jumpToRenderBlock(matchRenderIndices[matchCursor])
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // ── 顶栏 ──
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.background(readerTheme.surface)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            IconButton(onClick = onClose) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = readerTheme.text
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = com.furflix.app.translate.data.HtmlEntities.decodeDisplayText(title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = readerTheme.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when {
                                    isResolvingSeries -> stringResource(
                                        R.string.comic_reader_resolving_count,
                                        chapters.size.coerceAtLeast(1)
                                    )
                                    chapters.size > 1 -> stringResource(
                                        R.string.doc_chapter_progress,
                                        currentChapterIndex + 1,
                                        chapters.size
                                    )
                                    sourceLabel != null -> sourceLabel
                                    else -> null
                                }
                                if (subtitle != null) {
                                    Text(
                                        text = subtitle,
                                        fontSize = 11.sp,
                                        color = readerTheme.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (onRefreshSeries != null) {
                                IconButton(
                                    onClick = onRefreshSeries,
                                    enabled = !isResolvingSeries
                                ) {
                                    if (isResolvingSeries) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.Refresh,
                                            contentDescription = stringResource(R.string.comic_reader_refresh),
                                            tint = readerTheme.text
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { findOpen = !findOpen }) {
                                Icon(
                                    Icons.Default.FindInPage,
                                    contentDescription = stringResource(R.string.cd_document_find),
                                    tint = if (findOpen) MaterialTheme.colorScheme.primary else readerTheme.text
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(paragraphs.joinToString("\n\n")))
                                    android.widget.Toast.makeText(context, allCopiedToast, android.widget.Toast.LENGTH_SHORT).show()
                                },
                                enabled = paragraphs.isNotEmpty()
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_document_copy_all),
                                    tint = if (paragraphs.isEmpty()) readerTheme.secondary.copy(alpha = 0.4f) else readerTheme.text
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        val saved = exportTextToDownloads(context, title, paragraphs)
                                        android.widget.Toast.makeText(
                                            context,
                                            if (saved != null) String.format(txtSavedTemplate, saved) else txtFailedText,
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = paragraphs.isNotEmpty()
                            ) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = stringResource(R.string.cd_document_save_txt),
                                    tint = if (paragraphs.isEmpty()) readerTheme.secondary.copy(alpha = 0.4f) else readerTheme.text
                                )
                            }
                            IconButton(onClick = { showTranslationSettings = true }) {
                                Icon(
                                    Icons.Default.Translate,
                                    contentDescription = stringResource(R.string.document_translation_service),
                                    tint = if (docOverride) MaterialTheme.colorScheme.primary else readerTheme.text
                                )
                            }
                        }

                        // 查找条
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
                                    placeholder = { Text(stringResource(R.string.document_find_hint), fontSize = 13.sp, color = MutedText) },
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (findQuery.isBlank()) "" else "${if (matchRenderIndices.isEmpty()) 0 else matchCursor + 1}/${matchRenderIndices.size}",
                                    fontSize = 12.sp,
                                    color = readerTheme.secondary,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                IconButton(onClick = { scrollToMatch(matchCursor - 1) }, enabled = matchRenderIndices.isNotEmpty()) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.document_find_prev), tint = readerTheme.text)
                                }
                                IconButton(onClick = { scrollToMatch(matchCursor + 1) }, enabled = matchRenderIndices.isNotEmpty()) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.document_find_next), tint = readerTheme.text)
                                }
                            }
                        }

                        if (!loading && !failed && !unsupported && !pdfNoTextLayer && paragraphs.isNotEmpty()) {
                            Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                                StoryReaderHeader(
                                    entries = allEntries,
                                    paragraphCount = paragraphs.size,
                                    prefs = prefs,
                                    settings = settings,
                                    scope = scope,
                                    blockEntries = blockEntriesList,
                                    visibleRangeProvider = {
                                        if (layoutMode == ReaderLayoutMode.PAGED) {
                                            val curPage = pages.getOrNull(pagerState.currentPage)
                                            val indices = curPage?.blocks?.filterIsInstance<RenderBlock.TextBlock>()?.map { it.paragraphIndex }.orEmpty()
                                            if (indices.isEmpty()) 0..0 else indices.first()..indices.last()
                                        } else {
                                            val vis = listState.layoutInfo.visibleItemsInfo
                                            if (vis.isEmpty()) 0..0 else vis.first().index..vis.last().index
                                        }
                                    }
                                )
                            }
                        }
                        HorizontalDivider(color = readerTheme.divider, thickness = 0.75.dp)
                    }
                }

                // ── 主内容区 ──
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                        failed -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    if (isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
                                    contentDescription = null,
                                    tint = readerTheme.secondary,
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.document_load_failed), fontSize = 13.sp, color = readerTheme.secondary)
                                Spacer(Modifier.height(10.dp))
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.downloads_retry),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { attempt++ }
                                        .padding(4.dp)
                                )
                            }
                        }
                        pdfNoTextLayer -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 32.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = readerTheme.secondary, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.pdf_no_text_layer), fontSize = 13.sp, color = readerTheme.secondary)
                                if (onSwitchToPdfPages != null) {
                                    Spacer(Modifier.height(14.dp))
                                    Surface(
                                        onClick = onSwitchToPdfPages,
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = stringResource(R.string.doc_open_pages),
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                        unsupported -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = readerTheme.secondary, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    stringResource(R.string.document_unsupported),
                                    fontSize = 13.sp,
                                    color = readerTheme.secondary,
                                    modifier = Modifier.padding(horizontal = 32.dp)
                                )
                            }
                        }
                        layoutMode == ReaderLayoutMode.PAGED -> {
                            // ReadEra 风格翻页阅读器：HorizontalPager + 三区点击（左上一页 / 中控栏 / 右下一页）
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(pages.size) {
                                        detectTapGestures { offset ->
                                            val ratio = if (size.width > 0) offset.x / size.width.toFloat() else 0.5f
                                            when {
                                                ratio < 0.28f -> {
                                                    if (pagerState.currentPage > 0) {
                                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                                    } else if (onSelectChapter != null && currentChapterIndex > 0) {
                                                        onSelectChapter(currentChapterIndex - 1)
                                                    }
                                                }
                                                ratio > 0.72f -> {
                                                    if (pagerState.currentPage < pages.lastIndex) {
                                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                                    } else if (onSelectChapter != null && currentChapterIndex < chapters.lastIndex) {
                                                        onSelectChapter(currentChapterIndex + 1)
                                                    }
                                                }
                                                else -> controlsVisible = !controlsVisible
                                            }
                                        }
                                    }
                            ) { pageIdx ->
                                val page = pages.getOrNull(pageIdx)
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 20.dp, vertical = 12.dp)
                                ) {
                                    // 沉浸式细页眉
                                    Text(
                                        text = title,
                                        fontSize = 11.sp,
                                        color = readerTheme.secondary.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                    // 单页内容（若译文展开超出一屏，允许页内微滚不裁切）
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        page?.blocks?.forEach { block ->
                                            RenderDocumentBlockItem(
                                                block = block,
                                                highlightQuery = findQuery.trim(),
                                                prefs = prefs,
                                                theme = readerTheme,
                                                fontSizeSp = fontSizeSp,
                                                lineHeightMult = lineHeightMult,
                                                fontFamily = readerFontFamily,
                                                onTapText = { controlsVisible = !controlsVisible },
                                                onTapImage = { previewImageBlock = it }
                                            )
                                        }
                                    }
                                    // ReadEra 沉浸式底部页码与百分比
                                    val totalPages = pages.size.coerceAtLeast(1)
                                    val pct = (((pageIdx + 1).toFloat() / totalPages.toFloat()) * 100f).roundToInt()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${pageIdx + 1} / $totalPages",
                                            fontSize = 11.sp,
                                            color = readerTheme.secondary.copy(alpha = 0.78f)
                                        )
                                        Text(
                                            text = "$pct%",
                                            fontSize = 11.sp,
                                            color = readerTheme.secondary.copy(alpha = 0.78f)
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            // 连续滚动模式（图文混排）
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(count = renderBlocks.size, key = { idx -> "rb$idx" }) { index ->
                                    val block = renderBlocks.getOrNull(index) ?: return@items
                                    RenderDocumentBlockItem(
                                        block = block,
                                        highlightQuery = findQuery.trim(),
                                        prefs = prefs,
                                        theme = readerTheme,
                                        fontSizeSp = fontSizeSp,
                                        lineHeightMult = lineHeightMult,
                                        fontFamily = readerFontFamily,
                                        onTapText = { controlsVisible = !controlsVisible },
                                        onTapImage = { previewImageBlock = it }
                                    )
                                }
                            }
                        }
                    }
                }

                // ── ReadEra 底部控制栏（进度滑块 + 翻页/滚动切换 + Aa 外观 + 目录/章节）──
                AnimatedVisibility(
                    visible = controlsVisible && !loading && !failed && !unsupported && !pdfNoTextLayer,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(readerTheme.surface)
                    ) {
                        HorizontalDivider(color = readerTheme.divider, thickness = 0.75.dp)

                        // 页码进度滑块（翻页模式）或章节切换条
                        if (layoutMode == ReaderLayoutMode.PAGED && pages.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1}",
                                    fontSize = 11.sp,
                                    color = readerTheme.secondary,
                                    modifier = Modifier.width(30.dp)
                                )
                                Slider(
                                    value = pagerState.currentPage.toFloat(),
                                    onValueChange = { v ->
                                        val target = v.roundToInt().coerceIn(0, pages.lastIndex)
                                        if (target != pagerState.currentPage) {
                                            scope.launch { pagerState.scrollToPage(target) }
                                        }
                                    },
                                    valueRange = 0f..pages.lastIndex.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary,
                                        inactiveTrackColor = readerTheme.divider
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${pages.size}",
                                    fontSize = 11.sp,
                                    color = readerTheme.secondary,
                                    modifier = Modifier.width(30.dp)
                                )
                            }
                        }

                        // 底部操作按钮行
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 上一章（系列模式）
                            if (chapters.size > 1 && onSelectChapter != null) {
                                IconButton(
                                    onClick = { onSelectChapter(currentChapterIndex - 1) },
                                    enabled = currentChapterIndex > 0
                                ) {
                                    Icon(
                                        Icons.Default.ChevronLeft,
                                        contentDescription = stringResource(R.string.doc_prev_chapter),
                                        tint = if (currentChapterIndex > 0) readerTheme.text else readerTheme.secondary.copy(alpha = 0.35f)
                                    )
                                }
                            }

                            // 翻页 / 滚动模式切换
                            ReaderBottomToolButton(
                                icon = if (layoutMode == ReaderLayoutMode.PAGED) Icons.AutoMirrored.Filled.MenuBook else Icons.Default.ViewStream,
                                label = stringResource(
                                    if (layoutMode == ReaderLayoutMode.PAGED) R.string.doc_mode_paged else R.string.doc_mode_scroll
                                ),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    layoutModeName = if (layoutMode == ReaderLayoutMode.PAGED) {
                                        ReaderLayoutMode.SCROLL.name
                                    } else {
                                        ReaderLayoutMode.PAGED.name
                                    }
                                }
                            )

                            // Aa 阅读外观（主题/字号/行距）
                            ReaderBottomToolButton(
                                icon = Icons.Default.FormatSize,
                                label = stringResource(R.string.doc_appearance),
                                tint = readerTheme.text,
                                onClick = { showAppearanceSheet = true }
                            )

                            // 目录 / 系列章节
                            val hasHeadings = remember(renderBlocks) {
                                renderBlocks.any { it is RenderBlock.TextBlock && it.isHeading }
                            }
                            if (chapters.size > 1 || hasHeadings) {
                                ReaderBottomToolButton(
                                    icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    label = stringResource(R.string.doc_toc),
                                    tint = readerTheme.text,
                                    onClick = { showTocSheet = true }
                                )
                            }

                            // PDF 原版页面渲染视图切换
                            if (isPdf && onSwitchToPdfPages != null) {
                                ReaderBottomToolButton(
                                    icon = Icons.Default.PictureAsPdf,
                                    label = stringResource(R.string.doc_open_pages),
                                    tint = readerTheme.text,
                                    onClick = onSwitchToPdfPages
                                )
                            }

                            // 下一章（系列模式）
                            if (chapters.size > 1 && onSelectChapter != null) {
                                IconButton(
                                    onClick = { onSelectChapter(currentChapterIndex + 1) },
                                    enabled = currentChapterIndex < chapters.lastIndex
                                ) {
                                    Icon(
                                        Icons.Default.ChevronRight,
                                        contentDescription = stringResource(R.string.doc_next_chapter),
                                        tint = if (currentChapterIndex < chapters.lastIndex) readerTheme.text else readerTheme.secondary.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── 外观设置弹窗（ReadEra 风格：4 套主题 + 字号 + 行距）──
            if (showAppearanceSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showAppearanceSheet = false },
                    containerColor = readerTheme.surface,
                    contentColor = readerTheme.text
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.doc_appearance),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = readerTheme.text
                        )
                        // 主题色块
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ReaderTheme.entries.forEach { t ->
                                val selected = t == readerTheme
                                Surface(
                                    onClick = { themeName = t.name },
                                    shape = RoundedCornerShape(12.dp),
                                    color = t.bg,
                                    border = BorderStroke(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else t.divider
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(t.labelRes),
                                        color = t.text,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                                    )
                                }
                            }
                        }
                        // 字体族切换（无衬线 / 书卷衬线）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.doc_font_family),
                                fontSize = 13.sp,
                                color = readerTheme.text,
                                modifier = Modifier.width(56.dp)
                            )
                            listOf(
                                false to stringResource(R.string.doc_font_sans),
                                true to stringResource(R.string.doc_font_serif)
                            ).forEach { (serif, label) ->
                                val selected = useSerifFont == serif
                                Surface(
                                    onClick = { useSerifFont = serif },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else readerTheme.bg,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else readerTheme.divider
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = label,
                                        fontFamily = if (serif) FontFamily.Serif else FontFamily.SansSerif,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary else readerTheme.text,
                                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                        // 字号
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.doc_font_size), fontSize = 13.sp, color = readerTheme.text)
                                Text("${fontSizeSp.roundToInt()} sp", fontSize = 12.sp, color = readerTheme.secondary)
                            }
                            Slider(
                                value = fontSizeSp,
                                onValueChange = { fontSizeSp = it },
                                valueRange = 13f..26f
                            )
                        }
                        // 行距
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.doc_line_spacing), fontSize = 13.sp, color = readerTheme.text)
                                Text(String.format("%.1f×", lineHeightMult), fontSize = 12.sp, color = readerTheme.secondary)
                            }
                            Slider(
                                value = lineHeightMult,
                                onValueChange = { lineHeightMult = it },
                                valueRange = 1.3f..2.1f
                            )
                        }
                    }
                }
            }

            // ── 目录 / 章节列表弹窗 ──
            if (showTocSheet) {
                val headings = remember(renderBlocks) {
                    renderBlocks.withIndex().mapNotNull { (idx, b) ->
                        if (b is RenderBlock.TextBlock && b.isHeading) idx to b.text else null
                    }
                }
                ModalBottomSheet(
                    onDismissRequest = { showTocSheet = false },
                    containerColor = readerTheme.surface,
                    contentColor = readerTheme.text
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 28.dp)
                    ) {
                        Text(
                            text = if (chapters.size > 1) {
                                stringResource(R.string.comic_reader_toc_header, chapters.size)
                            } else {
                                stringResource(R.string.doc_toc)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = readerTheme.text,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                            if (chapters.size > 1 && onSelectChapter != null) {
                                itemsIndexed(chapters) { idx, ch ->
                                    val isCurrent = idx == currentChapterIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                showTocSheet = false
                                                onSelectChapter(idx)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            fontSize = 12.sp,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else readerTheme.secondary,
                                            modifier = Modifier.width(28.dp)
                                        )
                                        Text(
                                            text = ch.title,
                                            fontSize = 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else readerTheme.text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            } else {
                                items(headings.size) { i ->
                                    val (renderIdx, headingText) = headings[i]
                                    Text(
                                        text = headingText,
                                        fontSize = 14.sp,
                                        color = readerTheme.text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                showTocSheet = false
                                                jumpToRenderBlock(renderIdx)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 11.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 内嵌图片点击全屏缩放预览（支持双击放大与双指捏合拖动）
    previewImageBlock?.let { imgBlock ->
        Dialog(
            onDismissRequest = { previewImageBlock = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.96f))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { if (scale <= 1.05f) previewImageBlock = null },
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(imgBlock.bytes ?: imgBlock.url)
                        .build(),
                    imageLoader = ImageLoaderFactory.getInstance(context),
                    contentDescription = imgBlock.caption.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
        }
    }

    if (showTranslationSettings) {
        DocumentTranslationSettingsDialog(onDismiss = { showTranslationSettings = false })
    }
}

@Composable
private fun ReaderBottomToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(text = label, fontSize = 10.sp, color = tint, maxLines = 1)
    }
}

@Composable
private fun RenderDocumentBlockItem(
    block: RenderBlock,
    highlightQuery: String,
    prefs: com.furflix.app.translate.data.TranslationUiPrefs,
    theme: ReaderTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    onTapText: () -> Unit,
    onTapImage: (RenderBlock.ImageBlock) -> Unit
) {
    val context = LocalContext.current
    when (block) {
        is RenderBlock.ImageBlock -> {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = theme.surface,
                border = BorderStroke(1.dp, theme.divider),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTapImage(block) }
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(block.bytes ?: block.url)
                            .build(),
                        imageLoader = ImageLoaderFactory.getInstance(context),
                        contentDescription = block.caption.ifBlank { null },
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                    )
                    if (block.caption.isNotBlank()) {
                        Text(
                            text = block.caption,
                            fontSize = 12.sp,
                            color = theme.secondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
        is RenderBlock.TextBlock -> {
            DocumentParagraph(
                paragraph = block.text,
                isHeading = block.isHeading,
                headingLevel = block.headingLevel,
                highlightQuery = highlightQuery,
                entries = block.entries,
                prefs = prefs,
                theme = theme,
                fontSizeSp = fontSizeSp,
                lineHeightMult = lineHeightMult,
                fontFamily = fontFamily,
                onTap = onTapText
            )
        }
    }
}

/**
 * 对标 ReadEra 的真像素级排版分页器：
 * 使用 Compose [TextMeasurer] 在真实视口宽度、字号、字体族与行距下测量每一段文本的实际渲染高度，
 * 当超长段落装不下当前页剩余空间时，直接在精确行边界切分到下一页，做到整页严丝合缝铺满、
 * 零截断且无需页内二次滚动。
 */
private fun paginateBlocksMeasured(
    blocks: List<RenderBlock>,
    textMeasurer: TextMeasurer,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    blockGapPx: Int
): List<ReaderPage> {
    if (blocks.isEmpty()) return emptyList()
    val safeW = viewportWidthPx.coerceAtLeast(180)
    val safeH = viewportHeightPx.coerceAtLeast(220)
    val constraints = Constraints(maxWidth = safeW)

    val pages = ArrayList<ReaderPage>()
    var curBlocks = ArrayList<RenderBlock>()
    var usedHeightPx = 0
    var firstParaIdx = -1

    fun flushPage() {
        if (curBlocks.isNotEmpty()) {
            pages.add(ReaderPage(curBlocks, firstParaIdx.coerceAtLeast(0)))
            curBlocks = ArrayList()
            usedHeightPx = 0
            firstParaIdx = -1
        }
    }

    for (block in blocks) {
        when (block) {
            is RenderBlock.ImageBlock -> {
                val imgHeightPx = (safeH * 0.62f).roundToInt().coerceAtLeast(180)
                if (curBlocks.isNotEmpty() && usedHeightPx + blockGapPx + imgHeightPx > safeH) {
                    flushPage()
                }
                curBlocks.add(block)
                usedHeightPx += imgHeightPx + blockGapPx
                if (usedHeightPx >= (safeH * 0.85f).roundToInt()) {
                    flushPage()
                }
            }
            is RenderBlock.TextBlock -> {
                val effSp = if (block.isHeading) {
                    fontSizeSp + when (block.headingLevel) {
                        1 -> 5f
                        2 -> 3f
                        else -> 1.5f
                    }
                } else fontSizeSp
                val style = TextStyle(
                    fontSize = effSp.sp,
                    lineHeight = (effSp * lineHeightMult).sp,
                    fontWeight = if (block.isHeading) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = fontFamily
                )
                var remainingText = block.text
                var isFirstSlice = true
                while (remainingText.isNotEmpty()) {
                    val layout = textMeasurer.measure(
                        text = AnnotatedString(remainingText),
                        style = style,
                        constraints = constraints
                    )
                    val totalH = layout.size.height
                    val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
                    if (usedHeightPx + gap + totalH <= safeH) {
                        if (firstParaIdx < 0) firstParaIdx = block.paragraphIndex
                        curBlocks.add(
                            if (isFirstSlice && remainingText.length == block.text.length) block
                            else block.copy(text = remainingText, entries = if (isFirstSlice) block.entries else emptyList())
                        )
                        usedHeightPx += gap + totalH
                        remainingText = ""
                    } else {
                        val availH = safeH - usedHeightPx - gap
                        // 找当前页能完整放下的最后一行
                        var fitLines = 0
                        for (ln in 0 until layout.lineCount) {
                            if (layout.getLineBottom(ln) <= availH.toFloat()) {
                                fitLines = ln + 1
                            } else {
                                break
                            }
                        }
                        if (fitLines <= 0 || (curBlocks.isNotEmpty() && fitLines < 2 && layout.lineCount >= 2)) {
                            if (curBlocks.isNotEmpty()) {
                                flushPage()
                                continue
                            } else {
                                // 单行都超过整屏的极端情况，至少放 1 行保证推进
                                fitLines = 1
                            }
                        }
                        val splitOffset = layout.getLineEnd(fitLines - 1, visibleEnd = false)
                            .coerceIn(1, remainingText.length)
                        val head = remainingText.substring(0, splitOffset).trimEnd()
                        val tail = remainingText.substring(splitOffset).trimStart()
                        if (head.isNotEmpty()) {
                            if (firstParaIdx < 0) firstParaIdx = block.paragraphIndex
                            curBlocks.add(
                                block.copy(
                                    text = head,
                                    entries = if (isFirstSlice) block.entries else emptyList()
                                )
                            )
                        }
                        isFirstSlice = false
                        flushPage()
                        remainingText = tail
                    }
                }
            }
        }
    }
    flushPage()
    return pages
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentParagraph(
    paragraph: String,
    isHeading: Boolean,
    headingLevel: Int,
    highlightQuery: String,
    entries: List<TranslationEntry>,
    prefs: com.furflix.app.translate.data.TranslationUiPrefs,
    theme: ReaderTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    onTap: () -> Unit
) {
    val annotated: AnnotatedString = remember(paragraph, highlightQuery) {
        if (highlightQuery.isEmpty()) {
            AnnotatedString(paragraph)
        } else {
            buildAnnotatedString {
                append(paragraph)
                val q = highlightQuery.lowercase()
                val lower = paragraph.lowercase()
                var from = 0
                while (true) {
                    val hit = lower.indexOf(q, from)
                    if (hit < 0) break
                    addStyle(
                        SpanStyle(background = Color(0xFF3D6BFF).copy(alpha = 0.45f)),
                        hit,
                        hit + q.length
                    )
                    from = hit + q.length
                }
            }
        }
    }

    val states = entries.map { it.state.collectAsStateWithLifecycle().value }
    val allSuccess = states.isNotEmpty() && states.all { it is TranslationUiState.Success }
    val translationShowing = allSuccess &&
        states.all { (it as TranslationUiState.Success).showing }
    val translationOnly = prefs.displayMode(TranslationCategory.DESCRIPTION) ==
        TranslationDisplayMode.TRANSLATION_ONLY

    val effectiveSize = if (isHeading) {
        (fontSizeSp + when (headingLevel) {
            1 -> 5f
            2 -> 3f
            else -> 1.5f
        }).sp
    } else {
        fontSizeSp.sp
    }
    val effectiveLineHeight = (effectiveSize.value * lineHeightMult).sp

    Column(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onTap
        )
    ) {
        SelectionContainer {
            Column {
                if (!(translationOnly && translationShowing)) {
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = effectiveSize,
                            lineHeight = effectiveLineHeight,
                            fontFamily = fontFamily,
                            fontWeight = if (isHeading) FontWeight.Bold else FontWeight.Normal,
                            color = theme.text
                        )
                    )
                }
                StoryParagraph(
                    paragraph = "",
                    entries = entries,
                    prefs = prefs
                )
            }
        }
    }
}

private suspend fun exportTextToDownloads(
    context: android.content.Context,
    title: String,
    paragraphs: List<String>
): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val safeTitle = title.trim()
        .replace(Regex("[^\\w\\u4e00-\\u9fff\\- ]"), "_")
        .trim().ifBlank { "document" }.take(60)
    val name = "FurFlix_$safeTitle.txt"
    val body = paragraphs.joinToString("\n\n")
    try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/FurFlix")
            }
            val uri = context.contentResolver.insert(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            ) ?: return@withContext null
            context.contentResolver.openOutputStream(uri)?.use { os ->
                os.write(body.toByteArray(Charsets.UTF_8))
            } ?: return@withContext null
        } else {
            @Suppress("DEPRECATION")
            val dir = java.io.File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                ),
                "FurFlix"
            )
            dir.mkdirs()
            java.io.File(dir, name).writeText(body, Charsets.UTF_8)
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(java.io.File(dir, name).absolutePath),
                arrayOf("text/plain"), null
            )
        }
        name
    } catch (_: Exception) {
        null
    }
}
