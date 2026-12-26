package com.furay.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.furay.app.R
import com.furay.app.data.local.DocFileCache
import com.furay.app.data.local.ReaderFontItem
import com.furay.app.data.local.ReaderFontManager
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.local.db.CompactBinaryCodec
import com.furay.app.data.local.db.DocReadingProgressEntity
import com.furay.app.data.local.db.FurayHistoryDatabase
import com.furay.app.data.repository.FurRepository
import com.furay.app.translate.data.StoryGranularity
import com.furay.app.translate.data.TranslationCategory
import com.furay.app.translate.data.TranslationSettings
import com.furay.app.translate.data.TranslationUiPrefs
import com.furay.app.translate.ui.DocumentTranslationSettingsDialog
import com.furay.app.translate.ui.TranslationEntry
import com.furay.app.translate.ui.TranslationUiState
import com.furay.app.translate.ui.rememberTranslationPrefs
import com.furay.app.ui.theme.MutedText
import com.furay.app.utils.DocumentTextExtractor
import com.furay.app.utils.DocumentTextExtractor.DocumentBlock
import com.furay.app.utils.PdfTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 系列文档连续阅读的章节项。 */
data class DocumentChapterItem(
    val postId: String,
    val title: String,
    val fileUrl: String = "",
    val initialText: String = "",
    val coverUrl: String? = null
)

/**
 * 自研全屏文档阅读器（UI 全面对齐 Apple Books）：
 * - 六套 Apple Books 阅读主题（原始 / 安静 / 纸张 / 醒目 / 平静 / 专注）与悬浮极简控制条；
 * - 五种阅读模式：单页翻页 / 双页阅读（中缝阴影对开）/ 连续滚动 / 段落聚焦模式 / 快读模式（RSVP ORP 聚焦 + Bionic 引导）；
 * - 自带霞鹜文楷（LXGWWenKai-Medium.ttf），支持自由导入自定义 `.ttf`/`.otf` 字体；
 * - 原文 / 双语对照 / 仅译文阅读器内一键切换，字体/字号/行距/粗体/对齐方式对原文与译文同步实时生效；
 * - 支持 txt / md / html / docx / odt / rtf / epub / fb2 / pdf 图文混排、全文查找、导出与章节目录连续阅读。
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
    isResolvingSeries: Boolean = false,
    localFile: java.io.File? = null,
    postId: String = "",
    author: String = ""
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prefs = rememberTranslationPrefs()
    val settings = remember { TranslationSettings.getInstance(context) }
    val documentConfig by settings.documentConfig
        .collectAsState(initial = com.furay.app.translate.data.TranslationConfig())
    val docOverride by settings.docOverrideFlow.collectAsState(initial = false)

    // Persisted Apple Books reader preferences + custom TTF font registry
    val persistedPrefs by remember(context) { ReaderFontManager.preferencesFlow(context) }
        .collectAsState(initial = ReaderPreferences())
    var optimisticPrefs by remember { mutableStateOf<ReaderPreferences?>(null) }
    val readerPrefs = optimisticPrefs ?: persistedPrefs
    LaunchedEffect(persistedPrefs) {
        if (optimisticPrefs == persistedPrefs) optimisticPrefs = null
    }
    fun updateReaderPrefs(next: ReaderPreferences) {
        optimisticPrefs = next
        scope.launch { ReaderFontManager.savePreferences(context, next) }
    }

    var customFonts by remember { mutableStateOf<List<ReaderFontItem>>(emptyList()) }
    LaunchedEffect(context) {
        customFonts = withContext(Dispatchers.IO) { ReaderFontManager.listCustomFonts(context) }
    }

    val fontImportedTemplate = stringResource(R.string.doc_font_imported_toast)
    val fontImportFailedText = stringResource(R.string.doc_font_import_failed)
    val fontDeletedText = stringResource(R.string.doc_font_deleted_toast)

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = ReaderFontManager.importCustomFont(context, uri)
            result.onSuccess { item ->
                customFonts = withContext(Dispatchers.IO) { ReaderFontManager.listCustomFonts(context) }
                updateReaderPrefs(readerPrefs.copy(fontId = item.id))
                android.widget.Toast.makeText(
                    context,
                    String.format(fontImportedTemplate, item.displayName),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }.onFailure {
                android.widget.Toast.makeText(context, fontImportFailedText, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val readerTheme = remember(readerPrefs.themeName) { AppleBooksTheme.fromStored(readerPrefs.themeName) }
    val layoutMode = remember(readerPrefs.layoutModeName) { ReaderLayoutMode.fromStored(readerPrefs.layoutModeName) }
    val translationViewMode = remember(readerPrefs.translationViewMode) {
        ReaderTranslationViewMode.fromStored(readerPrefs.translationViewMode)
    }
    val fastReadStyle = remember(readerPrefs.fastReadStyle) { FastReadSubStyle.fromStored(readerPrefs.fastReadStyle) }
    val readerFontFamily = remember(readerPrefs.fontId, customFonts) {
        ReaderFontManager.resolveFontFamily(context, readerPrefs.fontId)
    }
    val fontSizeSp = readerPrefs.fontSizeSp
    val lineHeightMult = readerPrefs.lineHeightMult
    val horizontalMarginDp = readerPrefs.horizontalMarginDp.dp
    val boldText = readerPrefs.boldText || readerTheme.defaultBoldBoost
    val justifyText = readerPrefs.justifyText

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
                FurayHistoryDatabase.getInstance(context).docReadingProgressDao().getSync(progressKey)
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

    LaunchedEffect(fileUrl, initialText, localFile, attempt) {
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
        val ext = (localFile?.extension?.lowercase()?.takeIf { it.isNotBlank() }
            ?: fileUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase())
        isPdf = ext == "pdf"
        val file = when {
            localFile != null && localFile.isFile && localFile.length() > 0L -> {
                runCatching { localFile.setLastModified(System.currentTimeMillis()) }
                localFile
            }
            isPdf || DocumentTextExtractor.isSupported(ext) -> {
                DocFileCache.obtain(context, fileUrl, ext.ifBlank { "bin" }) {
                    FurRepository.getInstance(context).fetchSubmissionFile(fileUrl)
                }
            }
            else -> null
        }
        if (file == null) {
            unsupported = !isPdf && !DocumentTextExtractor.isSupported(ext)
            failed = !unsupported
            loading = false
            return@LaunchedEffect
        }
        // 记录文档元数据，供「已下载 → 已缓存 → 书库」离线展示与直达阅读
        DocFileCache.recordMetadataByFileName(
            context = context,
            fileName = file.name,
            url = fileUrl,
            ext = ext.ifBlank { "bin" },
            title = title,
            author = author.ifBlank { sourceLabel.orEmpty() },
            postId = postId,
            coverUrl = coverUrl.orEmpty()
        )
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

    // Debounced translation completion tick so pagination & Fast Read re-measure cleanly once translations finish
    var translationEpoch by remember(allEntries) { mutableIntStateOf(0) }
    var hasUntranslated by remember(allEntries) { mutableStateOf(allEntries.isNotEmpty()) }
    @OptIn(FlowPreview::class)
    LaunchedEffect(allEntries) {
        if (allEntries.isEmpty()) {
            hasUntranslated = false
            return@LaunchedEffect
        }
        hasUntranslated = allEntries.any { it.state.value is TranslationUiState.Idle }
        allEntries.map { it.state }.merge()
            .debounce(260L)
            .collect {
                hasUntranslated = allEntries.any { it.state.value is TranslationUiState.Idle }
                translationEpoch++
            }
    }

    // 查找状态
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    var activeParagraphIndex by remember(progressKey) { mutableIntStateOf(0) }
    var matchCursor by remember { mutableIntStateOf(0) }
    val matchRenderIndices = remember(renderBlocks, findQuery, translationEpoch, translationViewMode) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else renderBlocks.withIndex().mapNotNull { (idx, block) ->
            if (block is RenderBlock.TextBlock) {
                val effective = resolveEffectiveParagraphText(block, translationViewMode)
                if (block.text.contains(q, ignoreCase = true) || effective.contains(q, ignoreCase = true)) idx else null
            } else null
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
    val decodedTitle = remember(title) { com.furay.app.translate.data.HtmlEntities.decodeDisplayText(title) }

    val animatedBg by animateColorAsState(
        targetValue = readerTheme.bg,
        animationSpec = tween(320),
        label = "readerBg"
    )
    val animatedSurface by animateColorAsState(
        targetValue = readerTheme.surface,
        animationSpec = tween(320),
        label = "readerSurface"
    )

    BackHandler(enabled = previewImageBlock != null) { previewImageBlock = null }

    Surface(modifier = Modifier.fillMaxSize(), color = animatedBg) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val textMeasurer = rememberTextMeasurer()
            val isDoublePage = layoutMode == ReaderLayoutMode.DOUBLE_PAGE
            val isAssistMode = layoutMode == ReaderLayoutMode.PARAGRAPH ||
                layoutMode == ReaderLayoutMode.LINE_GUIDE ||
                layoutMode == ReaderLayoutMode.FAST_READ
            val isSpreadLayout = isDoublePage || (isAssistMode && readerPrefs.assistDoublePage)
            val effectiveDoubleOuter = horizontalMarginDp.coerceIn(10.dp, 26.dp)
            val columnWidthPx = with(density) {
                if (isSpreadLayout) {
                    // Two columns + left/right outer margins + 12dp spine + 2*12dp inner gutters
                    ((maxWidth - effectiveDoubleOuter * 2 - 36.dp) / 2f).coerceAtLeast(116.dp).roundToPx()
                } else {
                    (maxWidth - horizontalMarginDp * 2).coerceAtLeast(200.dp).roundToPx()
                }
            }
            val extraAssistReserve = when {
                !isSpreadLayout || isDoublePage -> 0.dp
                layoutMode == ReaderLayoutMode.FAST_READ -> 190.dp
                layoutMode == ReaderLayoutMode.LINE_GUIDE -> 110.dp
                else -> 70.dp
            }
            val viewportHeightPx = with(density) {
                (maxHeight - 156.dp - extraAssistReserve).coerceAtLeast(180.dp).roundToPx()
            }
            val effectivePageFontSp = if (isSpreadLayout && maxWidth < 520.dp) {
                (fontSizeSp * 0.84f).coerceAtLeast(12f)
            } else {
                fontSizeSp
            }

            // 真像素精确断行分页（同步响应字体/字号/行距/页边距/粗体/单双页/翻译显示模式）
            val pages = remember(
                renderBlocks,
                columnWidthPx,
                viewportHeightPx,
                effectivePageFontSp,
                lineHeightMult,
                readerPrefs.fontId,
                boldText,
                translationViewMode,
                translationEpoch,
                isSpreadLayout
            ) {
                paginateBlocksMeasured(
                    blocks = renderBlocks,
                    textMeasurer = textMeasurer,
                    viewportWidthPx = columnWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    fontSizeSp = effectivePageFontSp,
                    lineHeightMult = lineHeightMult,
                    fontFamily = readerFontFamily,
                    boldText = boldText,
                    translationMode = translationViewMode,
                    blockGapPx = with(density) { (if (isSpreadLayout) 10.dp else 12.dp).roundToPx() }
                )
            }
            val spreadCount = remember(pages.size, isDoublePage) {
                if (isDoublePage) ((pages.size + 1) / 2).coerceAtLeast(1) else pages.size.coerceAtLeast(1)
            }
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { spreadCount })

            // 从 v3 数据库恢复上次阅读页码/滚动位置
            LaunchedEffect(progressKey, pages.size, restoredProgress, isDoublePage) {
                val saved = restoredProgress
                if (!hasAppliedRestoredProgress && pages.isNotEmpty()) {
                    hasAppliedRestoredProgress = true
                    if (saved != null) {
                        val logicalPage = saved.pageIndex.coerceIn(0, pages.lastIndex)
                        val targetPagerIdx = if (isDoublePage) (logicalPage / 2).coerceIn(0, spreadCount - 1) else logicalPage
                        runCatching { pagerState.scrollToPage(targetPagerIdx) }
                        if (saved.scrollIndex > 0) {
                            activeParagraphIndex = saved.scrollIndex
                            runCatching { listState.scrollToItem(saved.scrollIndex.coerceAtMost(renderBlocks.lastIndex.coerceAtLeast(0))) }
                        }
                    } else {
                        runCatching { pagerState.scrollToPage(0) }
                    }
                }
            }

            // 阅读进度自动防抖落库 v3 数据库
            @OptIn(FlowPreview::class)
            LaunchedEffect(progressKey, pages.size, currentChapterIndex, isDoublePage) {
                if (pages.isEmpty()) return@LaunchedEffect
                snapshotFlow {
                    val logicalPg = if (isDoublePage) (pagerState.currentPage * 2).coerceAtMost(pages.lastIndex) else pagerState.currentPage
                    Triple(logicalPg, listState.firstVisibleItemIndex, activeParagraphIndex)
                }
                    .distinctUntilChanged()
                    .debounce(600L)
                    .collect { (pg, scrollIdx, paraIdx) ->
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val dao = FurayHistoryDatabase.getInstance(context).docReadingProgressDao()
                                dao.upsertSync(
                                    DocReadingProgressEntity(
                                        docKey = progressKey,
                                        pageIndex = pg,
                                        totalPages = pages.size,
                                        chapterIndex = currentChapterIndex,
                                        scrollIndex = maxOf(scrollIdx, paraIdx),
                                        updatedSec = CompactBinaryCodec.msToEpochSec(System.currentTimeMillis())
                                    )
                                )
                            }
                        }
                    }
            }

            fun jumpToRenderBlock(renderIndex: Int) {
                val targetBlock = renderBlocks.getOrNull(renderIndex) as? RenderBlock.TextBlock
                if (targetBlock != null) {
                    activeParagraphIndex = targetBlock.paragraphIndex
                }
                when (layoutMode) {
                    ReaderLayoutMode.SCROLL -> {
                        scope.launch { runCatching { listState.animateScrollToItem(renderIndex) } }
                    }
                    ReaderLayoutMode.PAGED, ReaderLayoutMode.DOUBLE_PAGE -> {
                        if (targetBlock == null) return
                        val pageIdx = pages.indexOfFirst { p ->
                            p.blocks.any { it is RenderBlock.TextBlock && it.paragraphIndex == targetBlock.paragraphIndex }
                        }
                        if (pageIdx >= 0) {
                            val pagerIdx = if (isDoublePage) (pageIdx / 2).coerceIn(0, spreadCount - 1) else pageIdx
                            scope.launch { runCatching { pagerState.animateScrollToPage(pagerIdx) } }
                        }
                    }
                    ReaderLayoutMode.PARAGRAPH, ReaderLayoutMode.LINE_GUIDE, ReaderLayoutMode.FAST_READ -> Unit
                }
            }

            fun scrollToMatch(index: Int) {
                if (matchRenderIndices.isEmpty()) return
                matchCursor = ((index % matchRenderIndices.size) + matchRenderIndices.size) % matchRenderIndices.size
                jumpToRenderBlock(matchRenderIndices[matchCursor])
            }

            val chapterSubtitle = when {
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

            var overflowOpen by remember { mutableStateOf(false) }

            val activeFontDisplayName = when (readerPrefs.fontId) {
                ReaderFontManager.FONT_LXGW_WENKAI -> stringResource(R.string.doc_font_lxgw)
                ReaderFontManager.FONT_SERIF -> stringResource(R.string.doc_font_serif)
                ReaderFontManager.FONT_SANS -> stringResource(R.string.doc_font_sans)
                ReaderFontManager.FONT_MONO -> stringResource(R.string.doc_font_mono)
                else -> customFonts.firstOrNull { it.id == readerPrefs.fontId }?.displayName
                    ?: stringResource(R.string.doc_font_lxgw)
            }

            fun cycleTranslationViewMode() {
                val nextMode = when (translationViewMode) {
                    ReaderTranslationViewMode.BILINGUAL -> ReaderTranslationViewMode.TRANSLATION_ONLY
                    ReaderTranslationViewMode.TRANSLATION_ONLY -> ReaderTranslationViewMode.ORIGINAL
                    ReaderTranslationViewMode.ORIGINAL -> ReaderTranslationViewMode.BILINGUAL
                }
                updateReaderPrefs(readerPrefs.copy(translationViewMode = nextMode.name))
            }

            fun toggleGuideFocusMode() {
                val inGuide = layoutMode == ReaderLayoutMode.PARAGRAPH || layoutMode == ReaderLayoutMode.LINE_GUIDE
                val next = if (inGuide) {
                    if (readerPrefs.assistDoublePage) ReaderLayoutMode.DOUBLE_PAGE else ReaderLayoutMode.PAGED
                } else {
                    ReaderLayoutMode.PARAGRAPH
                }
                val nextAssistDouble = if (!inGuide && layoutMode == ReaderLayoutMode.DOUBLE_PAGE) {
                    true
                } else {
                    readerPrefs.assistDoublePage
                }
                updateReaderPrefs(
                    readerPrefs.copy(
                        layoutModeName = next.name,
                        assistDoublePage = nextAssistDouble
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // ── Apple Books 极简编辑式顶栏（对齐官网概念图） ──
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = expandVertically(animationSpec = tween(240)) + fadeIn(tween(220)),
                    exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(tween(180))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(animatedBg)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 6.dp)
                        ) {
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = readerTheme.text,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = decodedTitle,
                                fontFamily = readerFontFamily,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = readerTheme.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            if (!loading && !failed && !unsupported && !pdfNoTextLayer && paragraphs.isNotEmpty()) {
                                val guideActive = layoutMode == ReaderLayoutMode.PARAGRAPH ||
                                    layoutMode == ReaderLayoutMode.LINE_GUIDE
                                Surface(
                                    onClick = ::toggleGuideFocusMode,
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (guideActive) {
                                        readerTheme.surface
                                    } else {
                                        readerTheme.surface.copy(alpha = 0.65f)
                                    },
                                    border = if (guideActive) {
                                        BorderStroke(0.75.dp, readerTheme.accent.copy(alpha = 0.32f))
                                    } else null
                                ) {
                                    Text(
                                        text = stringResource(R.string.doc_action_guide_short),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (guideActive) readerTheme.accent else readerTheme.secondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }

                                Surface(
                                    onClick = ::cycleTranslationViewMode,
                                    shape = RoundedCornerShape(999.dp),
                                    color = readerTheme.surface,
                                    border = if (translationViewMode != ReaderTranslationViewMode.ORIGINAL) {
                                        BorderStroke(0.75.dp, readerTheme.accent.copy(alpha = 0.32f))
                                    } else null
                                ) {
                                    Text(
                                        text = stringResource(translationViewMode.labelRes),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (translationViewMode != ReaderTranslationViewMode.ORIGINAL) {
                                            readerTheme.accent
                                        } else {
                                            readerTheme.secondary
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            Box {
                                IconButton(
                                    onClick = { overflowOpen = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = stringResource(R.string.doc_more_actions),
                                        tint = readerTheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = overflowOpen,
                                    onDismissRequest = { overflowOpen = false },
                                    containerColor = readerTheme.sheetBg
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.cd_document_find), color = readerTheme.text) },
                                        leadingIcon = {
                                            Icon(Icons.Default.FindInPage, contentDescription = null, tint = readerTheme.text)
                                        },
                                        onClick = {
                                            overflowOpen = false
                                            findOpen = !findOpen
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.document_translation_service), color = readerTheme.text) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Translate,
                                                contentDescription = null,
                                                tint = if (docOverride) readerTheme.accent else readerTheme.text
                                            )
                                        },
                                        onClick = {
                                            overflowOpen = false
                                            showTranslationSettings = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.cd_document_copy_all), color = readerTheme.text) },
                                        leadingIcon = {
                                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = readerTheme.text)
                                        },
                                        enabled = paragraphs.isNotEmpty(),
                                        onClick = {
                                            overflowOpen = false
                                            val copyLines = textBlocks.map { resolveEffectiveParagraphText(it, translationViewMode) }
                                            clipboard.setText(AnnotatedString(copyLines.joinToString("\n\n")))
                                            android.widget.Toast.makeText(context, allCopiedToast, android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.cd_document_save_txt), color = readerTheme.text) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Download, contentDescription = null, tint = readerTheme.text)
                                        },
                                        enabled = paragraphs.isNotEmpty(),
                                        onClick = {
                                            overflowOpen = false
                                            scope.launch {
                                                val exportLines = textBlocks.map { resolveEffectiveParagraphText(it, translationViewMode) }
                                                val saved = exportTextToDownloads(context, title, exportLines)
                                                android.widget.Toast.makeText(
                                                    context,
                                                    if (saved != null) String.format(txtSavedTemplate, saved) else txtFailedText,
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    )
                                    if (onRefreshSeries != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.comic_reader_refresh), color = readerTheme.text) },
                                            leadingIcon = {
                                                Icon(Icons.Default.Refresh, contentDescription = null, tint = readerTheme.text)
                                            },
                                            enabled = !isResolvingSeries,
                                            onClick = {
                                                overflowOpen = false
                                                onRefreshSeries()
                                            }
                                        )
                                    }
                                    if (isPdf && onSwitchToPdfPages != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.doc_open_pages), color = readerTheme.text) },
                                            leadingIcon = {
                                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = readerTheme.text)
                                            },
                                            onClick = {
                                                overflowOpen = false
                                                onSwitchToPdfPages()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // 查找条（按需展开）
                        AnimatedVisibility(
                            visible = findOpen,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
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

                        // 翻译调度条：仅当翻译启用且用户切换为双语/仅译文、且尚有未译段落时展示轻量触发栏
                        if (!loading && !failed && !unsupported && !pdfNoTextLayer &&
                            paragraphs.isNotEmpty() && prefs.enabled &&
                            translationViewMode != ReaderTranslationViewMode.ORIGINAL && hasUntranslated
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .padding(bottom = 6.dp)
                            ) {
                                StoryReaderHeader(
                                    entries = allEntries,
                                    paragraphCount = paragraphs.size,
                                    prefs = prefs,
                                    settings = settings,
                                    scope = scope,
                                    blockEntries = blockEntriesList,
                                    visibleRangeProvider = {
                                        when (layoutMode) {
                                            ReaderLayoutMode.PAGED -> {
                                                val curPage = pages.getOrNull(pagerState.currentPage)
                                                val indices = curPage?.blocks?.filterIsInstance<RenderBlock.TextBlock>()?.map { it.paragraphIndex }.orEmpty()
                                                if (indices.isEmpty()) 0..0 else indices.first()..indices.last()
                                            }
                                            ReaderLayoutMode.DOUBLE_PAGE -> {
                                                val leftIdx = pagerState.currentPage * 2
                                                val p1 = pages.getOrNull(leftIdx)?.blocks.orEmpty()
                                                val p2 = pages.getOrNull(leftIdx + 1)?.blocks.orEmpty()
                                                val indices = (p1 + p2).filterIsInstance<RenderBlock.TextBlock>().map { it.paragraphIndex }
                                                if (indices.isEmpty()) 0..0 else indices.first()..indices.last()
                                            }
                                            ReaderLayoutMode.PARAGRAPH, ReaderLayoutMode.LINE_GUIDE ->
                                                activeParagraphIndex..activeParagraphIndex
                                            else -> {
                                                val vis = listState.layoutInfo.visibleItemsInfo
                                                if (vis.isEmpty()) 0..0 else vis.first().index..vis.last().index
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        HorizontalDivider(
                            color = readerTheme.divider,
                            thickness = 0.75.dp,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                    }
                }

                // ── 主阅读区 ──
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = readerTheme.accent)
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
                                    tint = readerTheme.accent,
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
                                        color = readerTheme.accent.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, readerTheme.accent.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = stringResource(R.string.doc_open_pages),
                                            color = readerTheme.accent,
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
                        else -> {
                            AnimatedContent(
                                targetState = layoutMode,
                                transitionSpec = {
                                    (fadeIn(tween(250)) + scaleIn(initialScale = 0.975f, animationSpec = tween(250)))
                                        .togetherWith(
                                            fadeOut(tween(170)) + scaleOut(targetScale = 0.985f, animationSpec = tween(170))
                                        )
                                },
                                modifier = Modifier.fillMaxSize(),
                                label = "readerModeTransition"
                            ) { activeMode ->
                                when (activeMode) {
                                    ReaderLayoutMode.PAGED, ReaderLayoutMode.DOUBLE_PAGE -> {
                                        val isSpread = activeMode == ReaderLayoutMode.DOUBLE_PAGE
                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .pointerInput(spreadCount, currentChapterIndex, chapters.size) {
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
                                                                if (pagerState.currentPage < spreadCount - 1) {
                                                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                                                } else if (onSelectChapter != null && currentChapterIndex < chapters.lastIndex) {
                                                                    onSelectChapter(currentChapterIndex + 1)
                                                                }
                                                            }
                                                            else -> controlsVisible = !controlsVisible
                                                        }
                                                    }
                                                }
                                        ) { pagerIdx ->
                                            val pageOffset = pagerState.getOffsetDistanceInPages(pagerIdx)
                                            val absOffset = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer {
                                                        val scale = 1f - absOffset * 0.045f
                                                        scaleX = scale
                                                        scaleY = scale
                                                        alpha = (1f - absOffset * 0.26f).coerceIn(0.68f, 1f)
                                                        translationX = if (pageOffset > 0f) -size.width * pageOffset * 0.055f else 0f
                                                        rotationY = (-pageOffset * 5.5f).coerceIn(-5.5f, 5.5f)
                                                        cameraDistance = 14f * density.density
                                                    }
                                                    .drawWithContent {
                                                        drawContent()
                                                        if (absOffset > 0.01f) {
                                                            val shadowAlpha = (absOffset * if (readerTheme.isDark) 0.40f else 0.16f)
                                                                .coerceIn(0f, 0.42f)
                                                            val shadowBrush = if (pageOffset >= 0f) {
                                                                Brush.horizontalGradient(
                                                                    colors = listOf(Color.Black.copy(alpha = shadowAlpha), Color.Transparent),
                                                                    startX = 0f,
                                                                    endX = size.width * 0.22f
                                                                )
                                                            } else {
                                                                Brush.horizontalGradient(
                                                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = shadowAlpha)),
                                                                    startX = size.width * 0.78f,
                                                                    endX = size.width
                                                                )
                                                            }
                                                            drawRect(brush = shadowBrush)
                                                        }
                                                    }
                                            ) {
                                                if (isSpread) {
                                                    val leftIdx = pagerIdx * 2
                                                    val rightIdx = leftIdx + 1
                                                    DoublePageSpreadView(
                                                        leftPage = pages.getOrNull(leftIdx),
                                                        rightPage = pages.getOrNull(rightIdx),
                                                        leftPageNumber = leftIdx + 1,
                                                        rightPageNumber = if (rightIdx < pages.size) rightIdx + 1 else null,
                                                        totalPages = pages.size.coerceAtLeast(1),
                                                        bookTitle = decodedTitle,
                                                        chapterSubtitle = chapterSubtitle,
                                                        highlightQuery = findQuery.trim(),
                                                        prefs = prefs,
                                                        translationMode = translationViewMode,
                                                        theme = readerTheme,
                                                        fontSizeSp = effectivePageFontSp,
                                                        lineHeightMult = lineHeightMult,
                                                        fontFamily = readerFontFamily,
                                                        boldText = boldText,
                                                        justifyText = justifyText,
                                                        outerMarginDp = effectiveDoubleOuter,
                                                        onTapText = { controlsVisible = !controlsVisible },
                                                        onTapImage = { previewImageBlock = it }
                                                    )
                                                } else {
                                                    val page = pages.getOrNull(pagerIdx)
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = horizontalMarginDp, vertical = 12.dp)
                                                    ) {
                                                        // Apple Books centered subtle running header
                                                        Text(
                                                            text = decodedTitle,
                                                            fontSize = 11.sp,
                                                            color = readerTheme.secondary.copy(alpha = 0.68f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(bottom = 10.dp)
                                                        )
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
                                                                    translationMode = translationViewMode,
                                                                    theme = readerTheme,
                                                                    fontSizeSp = fontSizeSp,
                                                                    lineHeightMult = lineHeightMult,
                                                                    fontFamily = readerFontFamily,
                                                                    boldText = boldText,
                                                                    justifyText = justifyText,
                                                                    onTapText = { controlsVisible = !controlsVisible },
                                                                    onTapImage = { previewImageBlock = it }
                                                                )
                                                            }
                                                        }
                                                        // Apple Books centered footer
                                                        val totalPages = pages.size.coerceAtLeast(1)
                                                        val pct = (((pagerIdx + 1).toFloat() / totalPages.toFloat()) * 100f).roundToInt()
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(top = 8.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.doc_page_single_counter, pagerIdx + 1, totalPages),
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
                                        }
                                    }
                                    ReaderLayoutMode.PARAGRAPH -> {
                                        AppleBooksParagraphModeView(
                                            renderBlocks = renderBlocks,
                                            initialParagraphIndex = activeParagraphIndex,
                                            highlightQuery = findQuery.trim(),
                                            prefs = prefs,
                                            translationMode = translationViewMode,
                                            theme = readerTheme,
                                            fontSizeSp = fontSizeSp,
                                            lineHeightMult = lineHeightMult,
                                            fontFamily = readerFontFamily,
                                            boldText = boldText,
                                            justifyText = justifyText,
                                            horizontalMarginDp = horizontalMarginDp,
                                            onFocusedParagraphChanged = { activeParagraphIndex = it },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            onTapImage = { previewImageBlock = it },
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            outerMarginDp = effectiveDoubleOuter,
                                            spreadFontSizeSp = effectivePageFontSp,
                                            controlsVisible = controlsVisible
                                        )
                                    }
                                    ReaderLayoutMode.LINE_GUIDE -> {
                                        AppleBooksLineGuideView(
                                            renderBlocks = renderBlocks,
                                            initialParagraphIndex = activeParagraphIndex,
                                            translationMode = translationViewMode,
                                            translationEpoch = translationEpoch,
                                            theme = readerTheme,
                                            fontSizeSp = fontSizeSp,
                                            lineHeightMult = lineHeightMult,
                                            fontFamily = readerFontFamily,
                                            boldText = boldText,
                                            justifyText = justifyText,
                                            horizontalMarginDp = horizontalMarginDp,
                                            windowLines = readerPrefs.lineGuideWindowLines,
                                            stepMs = readerPrefs.lineGuideStepMs,
                                            highlightColorArgb = readerPrefs.fastReadHighlightColorArgb,
                                            blurSurrounding = readerPrefs.fastReadBlurSurrounding,
                                            onWindowLinesChange = { updateReaderPrefs(readerPrefs.copy(lineGuideWindowLines = it)) },
                                            onStepMsChange = { updateReaderPrefs(readerPrefs.copy(lineGuideStepMs = it)) },
                                            onHighlightColorChange = { updateReaderPrefs(readerPrefs.copy(fastReadHighlightColorArgb = it)) },
                                            onBlurSurroundingChange = { updateReaderPrefs(readerPrefs.copy(fastReadBlurSurrounding = it)) },
                                            onFocusedParagraphChanged = { activeParagraphIndex = it },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            onTapImage = { previewImageBlock = it },
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            outerMarginDp = effectiveDoubleOuter,
                                            spreadFontSizeSp = effectivePageFontSp
                                        )
                                    }
                                    ReaderLayoutMode.FAST_READ -> {
                                        AppleBooksFastReadModeView(
                                            textBlocks = textBlocks,
                                            translationMode = translationViewMode,
                                            translationEpoch = translationEpoch,
                                            theme = readerTheme,
                                            fontSizeSp = fontSizeSp,
                                            lineHeightMult = lineHeightMult,
                                            fontFamily = readerFontFamily,
                                            boldText = boldText,
                                            wpm = readerPrefs.fastReadWpm,
                                            subStyle = fastReadStyle,
                                            highlightColorArgb = readerPrefs.fastReadHighlightColorArgb,
                                            blurSurrounding = readerPrefs.fastReadBlurSurrounding,
                                            onWpmChange = { updateReaderPrefs(readerPrefs.copy(fastReadWpm = it)) },
                                            onSubStyleChange = { updateReaderPrefs(readerPrefs.copy(fastReadStyle = it.name)) },
                                            onHighlightColorChange = { updateReaderPrefs(readerPrefs.copy(fastReadHighlightColorArgb = it)) },
                                            onBlurSurroundingChange = { updateReaderPrefs(readerPrefs.copy(fastReadBlurSurrounding = it)) },
                                            onActiveParagraphChanged = { activeParagraphIndex = it },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            outerMarginDp = effectiveDoubleOuter,
                                            spreadFontSizeSp = effectivePageFontSp
                                        )
                                    }
                                    ReaderLayoutMode.SCROLL -> {
                                        // 连续滚动模式（图文混排）
                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(
                                                start = horizontalMarginDp,
                                                end = horizontalMarginDp,
                                                top = 16.dp,
                                                bottom = if (controlsVisible) 196.dp else 32.dp
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            items(count = renderBlocks.size, key = { idx -> "rb$idx" }) { index ->
                                                val block = renderBlocks.getOrNull(index) ?: return@items
                                                RenderDocumentBlockItem(
                                                    block = block,
                                                    highlightQuery = findQuery.trim(),
                                                    prefs = prefs,
                                                    translationMode = translationViewMode,
                                                    theme = readerTheme,
                                                    fontSizeSp = fontSizeSp,
                                                    lineHeightMult = lineHeightMult,
                                                    fontFamily = readerFontFamily,
                                                    boldText = boldText,
                                                    justifyText = justifyText,
                                                    onTapText = { controlsVisible = !controlsVisible },
                                                    onTapImage = { previewImageBlock = it }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 底部柔和渐变羽化：让滚入悬浮控制卡下方的文字自然隐退，避免卡片背后文字透出
                    if (controlsVisible && !loading && !failed && !unsupported && !pdfNoTextLayer) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(210.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            0.38f to animatedBg.copy(alpha = 0.86f),
                                            0.72f to animatedBg,
                                            1.0f to animatedBg
                                        )
                                    )
                                )
                        )
                    }

                    // ── Apple Books 悬浮圆角底部控制卡（对齐官网概念图） ──
                    val progressFraction = remember(
                        layoutMode,
                        pagerState.currentPage,
                        spreadCount,
                        activeParagraphIndex,
                        textBlocks.size,
                        listState.firstVisibleItemIndex,
                        renderBlocks.size
                    ) {
                        when (layoutMode) {
                            ReaderLayoutMode.PAGED, ReaderLayoutMode.DOUBLE_PAGE -> {
                                if (spreadCount <= 1) 1f
                                else ((pagerState.currentPage + 1).toFloat() / spreadCount.toFloat()).coerceIn(0f, 1f)
                            }
                            ReaderLayoutMode.SCROLL -> {
                                if (renderBlocks.size <= 1) 1f
                                else ((listState.firstVisibleItemIndex + 1).toFloat() / renderBlocks.size.toFloat()).coerceIn(0f, 1f)
                            }
                            else -> {
                                if (textBlocks.size <= 1) 1f
                                else ((activeParagraphIndex + 1).toFloat() / textBlocks.size.toFloat()).coerceIn(0f, 1f)
                            }
                        }
                    }
                    val progressPercent = (progressFraction * 100f).roundToInt().coerceIn(0, 100)
                    val totalCharCount = remember(textBlocks) { textBlocks.sumOf { it.text.length } }
                    val remainingMinutes = remember(totalCharCount, progressFraction) {
                        val remainingChars = (totalCharCount * (1f - progressFraction)).coerceAtLeast(0f)
                        (remainingChars / 420f).roundToInt().coerceAtLeast(1)
                    }
                    val leftStatusText = if (chapters.size > 1) {
                        "${stringResource(R.string.doc_chapter_progress, currentChapterIndex + 1, chapters.size)} · $activeFontDisplayName"
                    } else {
                        val pageIdx = if (isDoublePage) {
                            (pagerState.currentPage * 2 + 1).coerceAtMost(pages.size.coerceAtLeast(1))
                        } else {
                            (pagerState.currentPage + 1).coerceAtMost(pages.size.coerceAtLeast(1))
                        }
                        "${stringResource(R.string.doc_page_single_counter, pageIdx, pages.size.coerceAtLeast(1))} · $activeFontDisplayName"
                    }
                    val rightStatusText = "$progressPercent% · ${stringResource(R.string.doc_reader_remaining_min, remainingMinutes)}"

                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible && !loading && !failed && !unsupported && !pdfNoTextLayer,
                        enter = slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(220)),
                        exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(180)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = readerTheme.sheetBg,
                            border = BorderStroke(1.dp, readerTheme.divider),
                            shadowElevation = 10.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                // 1. 章节 / 字体 + 百分比 / 剩余时间
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = leftStatusText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readerTheme.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        text = rightStatusText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readerTheme.secondary,
                                        maxLines = 1
                                    )
                                }

                                Spacer(Modifier.height(7.dp))

                                // 2. 极简圆角进度条（支持点击快速跳转）
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(14.dp)
                                        .pointerInput(layoutMode, spreadCount, textBlocks.size, renderBlocks.size) {
                                            detectTapGestures { offset ->
                                                if (size.width <= 0) return@detectTapGestures
                                                val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                when (layoutMode) {
                                                    ReaderLayoutMode.PAGED, ReaderLayoutMode.DOUBLE_PAGE -> {
                                                        if (spreadCount > 1) {
                                                            val target = (ratio * (spreadCount - 1)).roundToInt().coerceIn(0, spreadCount - 1)
                                                            scope.launch { pagerState.scrollToPage(target) }
                                                        }
                                                    }
                                                    ReaderLayoutMode.SCROLL -> {
                                                        if (renderBlocks.isNotEmpty()) {
                                                            val target = (ratio * renderBlocks.lastIndex).roundToInt().coerceIn(0, renderBlocks.lastIndex)
                                                            scope.launch { listState.scrollToItem(target) }
                                                        }
                                                    }
                                                    else -> {
                                                        if (textBlocks.isNotEmpty()) {
                                                            val target = (ratio * textBlocks.lastIndex).roundToInt().coerceIn(0, textBlocks.lastIndex)
                                                            activeParagraphIndex = target
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(readerTheme.divider)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(progressFraction.coerceAtLeast(0.03f))
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(readerTheme.accent)
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                // 3. 六套 Apple Books 主题一键直切条
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppleBooksTheme.entries.forEach { preset ->
                                        val selected = preset == readerTheme
                                        Surface(
                                            onClick = {
                                                updateReaderPrefs(readerPrefs.copy(themeName = preset.name))
                                            },
                                            shape = RoundedCornerShape(9.dp),
                                            color = preset.bg,
                                            border = BorderStroke(
                                                width = if (selected) 2.dp else 0.9.dp,
                                                color = if (selected) readerTheme.accent else readerTheme.divider
                                            ),
                                            shadowElevation = if (selected) 2.dp else 0.dp,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = stringResource(preset.labelRes),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = preset.text,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = readerTheme.divider, thickness = 0.75.dp)
                                Spacer(Modifier.height(6.dp))

                                // 4. 五栏精简底部操作条（目录 / 排版 Aa / 双语 / 行引导 / 快读）
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 目录
                                    ReaderBottomToolButton(
                                        icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                        label = stringResource(R.string.doc_toc),
                                        tint = readerTheme.secondary,
                                        onClick = { showTocSheet = true }
                                    )

                                    // 排版 Aa（打开完整字体/字号/行距/单双页设置面板）
                                    ReaderBottomToolButton(
                                        icon = Icons.Default.FormatSize,
                                        label = stringResource(R.string.doc_action_layout),
                                        tint = if (showAppearanceSheet) readerTheme.accent else readerTheme.secondary,
                                        active = showAppearanceSheet,
                                        onClick = { showAppearanceSheet = true }
                                    )

                                    // 双语切换（原文 / 双语 / 仅译文）
                                    val bilingualOn = translationViewMode != ReaderTranslationViewMode.ORIGINAL
                                    ReaderBottomToolButton(
                                        icon = Icons.Default.Translate,
                                        label = stringResource(R.string.doc_action_bilingual_short),
                                        tint = if (bilingualOn) readerTheme.accent else readerTheme.secondary,
                                        active = bilingualOn,
                                        onClick = ::cycleTranslationViewMode
                                    )

                                    // 行引导 / 段落聚焦
                                    val isGuideOn = layoutMode == ReaderLayoutMode.PARAGRAPH ||
                                        layoutMode == ReaderLayoutMode.LINE_GUIDE
                                    ReaderBottomToolButton(
                                        icon = Icons.Default.CenterFocusStrong,
                                        label = stringResource(R.string.doc_action_guide_short),
                                        tint = if (isGuideOn) readerTheme.accent else readerTheme.secondary,
                                        active = isGuideOn,
                                        onClick = ::toggleGuideFocusMode
                                    )

                                    // 快读模式
                                    val isFastReadOn = layoutMode == ReaderLayoutMode.FAST_READ
                                    ReaderBottomToolButton(
                                        icon = Icons.Default.Bolt,
                                        label = stringResource(R.string.doc_mode_fast_read),
                                        tint = if (isFastReadOn) readerTheme.accent else readerTheme.secondary,
                                        active = isFastReadOn,
                                        onClick = {
                                            val next = if (isFastReadOn) {
                                                if (readerPrefs.assistDoublePage) ReaderLayoutMode.DOUBLE_PAGE else ReaderLayoutMode.PAGED
                                            } else {
                                                ReaderLayoutMode.FAST_READ
                                            }
                                            val nextAssistDouble = if (!isFastReadOn && layoutMode == ReaderLayoutMode.DOUBLE_PAGE) {
                                                true
                                            } else {
                                                readerPrefs.assistDoublePage
                                            }
                                            updateReaderPrefs(
                                                readerPrefs.copy(
                                                    layoutModeName = next.name,
                                                    assistDoublePage = nextAssistDouble
                                                )
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── Apple Books `Aa` 主题、字体、双页/段落/快读、译文显示设置面板 ──
            if (showAppearanceSheet) {
                AppleBooksAppearanceSheet(
                    readerPrefs = readerPrefs,
                    theme = readerTheme,
                    customFonts = customFonts,
                    onUpdatePrefs = ::updateReaderPrefs,
                    onImportCustomFont = {
                        fontPickerLauncher.launch(
                            arrayOf(
                                "font/ttf",
                                "font/otf",
                                "application/x-font-ttf",
                                "application/x-font-opentype",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    onDeleteCustomFont = { fontId ->
                        scope.launch {
                            val deleted = ReaderFontManager.deleteCustomFont(context, fontId)
                            if (deleted) {
                                customFonts = withContext(Dispatchers.IO) { ReaderFontManager.listCustomFonts(context) }
                                if (readerPrefs.fontId == fontId) {
                                    updateReaderPrefs(readerPrefs.copy(fontId = ReaderFontManager.FONT_LXGW_WENKAI))
                                }
                                android.widget.Toast.makeText(context, fontDeletedText, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onOpenTranslationSettings = {
                        showAppearanceSheet = false
                        showTranslationSettings = true
                    },
                    onDismiss = { showAppearanceSheet = false }
                )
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
                    containerColor = readerTheme.sheetBg,
                    contentColor = readerTheme.text,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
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
                                                if (isCurrent) readerTheme.accent.copy(alpha = 0.14f)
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
                                            color = if (isCurrent) readerTheme.accent else readerTheme.secondary,
                                            modifier = Modifier.width(28.dp)
                                        )
                                        Text(
                                            text = ch.title,
                                            fontSize = 14.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isCurrent) readerTheme.accent else readerTheme.text,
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
    active: Boolean = false,
    onClick: () -> Unit
) {
    val iconScale by animateFloatAsState(
        targetValue = if (active) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "readerToolScale"
    )
    val animTint by animateColorAsState(
        targetValue = tint,
        animationSpec = tween(220),
        label = "readerToolTint"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = animTint,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = animTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun RenderDocumentBlockItem(
    block: RenderBlock,
    highlightQuery: String,
    prefs: TranslationUiPrefs,
    translationMode: ReaderTranslationViewMode,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    justifyText: Boolean,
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
                            fontFamily = fontFamily,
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
                translationMode = translationMode,
                theme = theme,
                fontSizeSp = fontSizeSp,
                lineHeightMult = lineHeightMult,
                fontFamily = fontFamily,
                boldText = boldText,
                justifyText = justifyText,
                onTap = onTapText
            )
        }
    }
}

/**
 * 真像素级排版分页器：
 * 在真实视口/双页单栏宽度、字号、字体族、粗体、行距与译文模式下测量每段高度，
 * 当超长段落装不下当前页剩余空间时按精确行边界切分到下一页，做到单双页均零截断。
 */
private fun paginateBlocksMeasured(
    blocks: List<RenderBlock>,
    textMeasurer: TextMeasurer,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    translationMode: ReaderTranslationViewMode,
    blockGapPx: Int
): List<ReaderPage> {
    if (blocks.isEmpty()) return emptyList()
    val safeW = viewportWidthPx.coerceAtLeast(110)
    val safeH = viewportHeightPx.coerceAtLeast(200)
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
                val imgHeightPx = (safeH * 0.56f).roundToInt().coerceAtLeast(160)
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
                    fontWeight = when {
                        block.isHeading -> FontWeight.Bold
                        boldText -> FontWeight.SemiBold
                        else -> FontWeight.Normal
                    },
                    fontFamily = fontFamily
                )
                // Estimate height using effective translated text when translation is ready so bilingual/translation-only doesn't overflow
                val measuredSource = resolveEffectiveParagraphText(block, translationMode)
                val useSplitOriginal = measuredSource == block.text
                if (!useSplitOriginal) {
                    val layout = textMeasurer.measure(
                        text = AnnotatedString(measuredSource),
                        style = style,
                        constraints = constraints
                    )
                    val totalH = layout.size.height + if (translationMode == ReaderTranslationViewMode.BILINGUAL) blockGapPx else 0
                    val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
                    if (curBlocks.isNotEmpty() && usedHeightPx + gap + totalH > safeH) {
                        flushPage()
                    }
                    if (firstParaIdx < 0) firstParaIdx = block.paragraphIndex
                    curBlocks.add(block)
                    usedHeightPx += (if (curBlocks.size == 1) 0 else blockGapPx) + totalH
                    continue
                }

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

private fun highlightAnnotated(text: String, highlightQuery: String, highlightColor: Color): AnnotatedString {
    if (highlightQuery.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val q = highlightQuery.lowercase()
        val lower = text.lowercase()
        var from = 0
        while (true) {
            val hit = lower.indexOf(q, from)
            if (hit < 0) break
            addStyle(SpanStyle(background = highlightColor), hit, hit + q.length)
            from = hit + q.length
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentParagraph(
    paragraph: String,
    isHeading: Boolean,
    headingLevel: Int,
    highlightQuery: String,
    entries: List<TranslationEntry>,
    prefs: TranslationUiPrefs,
    translationMode: ReaderTranslationViewMode,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    justifyText: Boolean,
    onTap: () -> Unit
) {
    val highlightBg = theme.accent.copy(alpha = 0.36f)
    val annotated = remember(paragraph, highlightQuery, highlightBg) {
        highlightAnnotated(paragraph, highlightQuery, highlightBg)
    }

    val states = entries.map { it.state.collectAsStateWithLifecycle().value }
    val allSuccess = states.isNotEmpty() && states.all { it is TranslationUiState.Success }
    val anyLoading = states.any { it is TranslationUiState.Loading }
    val failure = states.filterIsInstance<TranslationUiState.Failed>().firstOrNull()
    val translationShowing = allSuccess && states.all { (it as TranslationUiState.Success).showing }
    val translatedText = remember(allSuccess, translationShowing, states) {
        if (allSuccess && translationShowing) {
            states.joinToString(" ") { (it as TranslationUiState.Success).translated }.trim()
        } else {
            ""
        }
    }
    val annotatedTranslated = remember(translatedText, highlightQuery, highlightBg) {
        highlightAnnotated(translatedText, highlightQuery, highlightBg)
    }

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
    val effectiveWeight = when {
        isHeading -> FontWeight.Bold
        boldText -> FontWeight.SemiBold
        else -> FontWeight.Normal
    }
    val textAlign = if (justifyText && !isHeading) TextAlign.Justify else TextAlign.Start

    // 统一排版样式：原文与译文完全共享字体族（含霞鹜文楷与自定义 TTF）、行距、粗体与对齐设置；
    // 双语对照时适度柔化原文对比度，让中文译文成为主要视觉焦点（对齐官网概念图）。
    val primaryStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = effectiveSize,
        lineHeight = effectiveLineHeight,
        fontFamily = fontFamily,
        fontWeight = effectiveWeight,
        textAlign = textAlign,
        color = theme.text
    )
    val bilingualOriginalStyle = primaryStyle.copy(
        fontSize = (effectiveSize.value - 1f).coerceAtLeast(12f).sp,
        lineHeight = ((effectiveSize.value - 1f).coerceAtLeast(12f) * lineHeightMult).sp,
        color = if (theme.isDark) theme.text.copy(alpha = 0.72f) else theme.text.copy(alpha = 0.76f)
    )
    val bilingualTranslationStyle = primaryStyle

    val showTranslation = translationMode != ReaderTranslationViewMode.ORIGINAL &&
        (prefs.enabled || translationShowing || anyLoading || failure != null)
    val hideOriginalForTranslationOnly = translationMode == ReaderTranslationViewMode.TRANSLATION_ONLY &&
        translatedText.isNotEmpty()
    val hasBilingualPair = !hideOriginalForTranslationOnly && showTranslation && translatedText.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap
            )
    ) {
        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!hideOriginalForTranslationOnly) {
                    Text(
                        text = annotated,
                        style = if (hasBilingualPair) bilingualOriginalStyle else primaryStyle,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (showTranslation) {
                    when {
                        anyLoading && !allSuccess -> {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "…",
                                style = bilingualTranslationStyle.copy(color = theme.secondary.copy(alpha = 0.6f))
                            )
                        }
                        translatedText.isNotEmpty() -> {
                            if (!hideOriginalForTranslationOnly) {
                                Spacer(Modifier.height(6.dp))
                            }
                            Text(
                                text = annotatedTranslated,
                                style = if (hideOriginalForTranslationOnly) primaryStyle else bilingualTranslationStyle,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        failure != null -> {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = com.furay.app.translate.ui.translationErrorText(failure),
                                fontSize = 11.sp,
                                fontFamily = fontFamily,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun exportTextToDownloads(
    context: android.content.Context,
    title: String,
    paragraphs: List<String>
): String? = withContext(Dispatchers.IO) {
    val safeTitle = title.trim()
        .replace(Regex("[^\\w\\u4e00-\\u9fff\\- ]"), "_")
        .trim().ifBlank { "document" }.take(60)
    val name = "Furay_$safeTitle.txt"
    val body = paragraphs.joinToString("\n\n")
    try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/Furay")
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
                "Furay"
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
