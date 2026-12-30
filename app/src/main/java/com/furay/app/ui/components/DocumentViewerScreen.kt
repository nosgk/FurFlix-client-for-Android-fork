package com.furay.app.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.furay.app.R
import com.furay.app.data.local.DocFileCache
import com.furay.app.data.local.LocalBookItem
import com.furay.app.data.local.LocalLibraryManager
import com.furay.app.data.local.LocalLibrarySnapshot
import com.furay.app.data.local.ReaderFontItem
import com.furay.app.data.local.ReaderFontManager
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.local.ResolvedReaderFont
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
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
 * - 多种阅读模式：单页翻页 / 双页阅读（中缝阴影对开）/ 连续滚动 / 段落聚焦 / 逐行导读 / 快读模式；
 * - 支持首行缩进、自定义字体与字重、双语对照译文样式（引用条/高亮/卡片/下划线/斜体等）；
 * - 支持导入本地文档与链接本地文件夹，支持 txt / md / html / docx / odt / rtf / epub / fb2 / pdf 图文混排。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    title: String,
    fileUrl: String,
    initialText: String,
    onClose: () -> Unit,
    initialHtml: String = "",
    sourceLabel: String? = null,
    coverUrl: String? = null,
    chapters: List<DocumentChapterItem> = emptyList(),
    currentChapterIndex: Int = 0,
    onSelectChapter: ((Int) -> Unit)? = null,
    onSwitchToPdfPages: (() -> Unit)? = null,
    onRefreshSeries: (() -> Unit)? = null,
    isResolvingSeries: Boolean = false,
    localFile: java.io.File? = null,
    localUri: Uri? = null,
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

    // In-reader local bookshelf override (when user imports or opens a local file/folder book directly)
    var activeLocalBook by remember { mutableStateOf<LocalBookItem?>(null) }
    var activeLocalPdfBook by remember { mutableStateOf<LocalBookItem?>(null) }
    var showLocalLibrarySheet by remember { mutableStateOf(false) }
    var localLibrarySnapshot by remember { mutableStateOf(LocalLibrarySnapshot()) }
    var localLibraryLoading by remember { mutableStateOf(false) }

    fun refreshLocalLibrary() {
        scope.launch {
            localLibraryLoading = true
            localLibrarySnapshot = LocalLibraryManager.loadLibrarySnapshot(context)
            localLibraryLoading = false
        }
    }
    LaunchedEffect(showLocalLibrarySheet) {
        if (showLocalLibrarySheet) {
            localLibraryLoading = true
            localLibrarySnapshot = LocalLibraryManager.loadLibrarySnapshot(context)
            localLibraryLoading = false
        }
    }

    val localImportedToastTemplate = stringResource(R.string.local_library_imported_toast)
    val localImportFailedText = stringResource(R.string.local_library_import_failed)
    val localFolderLinkedTemplate = stringResource(R.string.local_library_folder_linked_toast)
    val localFolderLinkFailedText = stringResource(R.string.local_library_folder_link_failed)
    val localBookDeletedText = stringResource(R.string.local_library_deleted_toast)
    val localFolderUnlinkedText = stringResource(R.string.local_library_folder_unlinked_toast)
    val localImportedSourceLabel = stringResource(R.string.local_library_source_imported)

    val localFileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val result = LocalLibraryManager.importLocalFiles(context, uris)
            refreshLocalLibrary()
            if (result.imported.isNotEmpty()) {
                android.widget.Toast.makeText(
                    context,
                    String.format(localImportedToastTemplate, result.imported.size),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                activeLocalBook = result.imported.first()
                showLocalLibrarySheet = false
            } else {
                android.widget.Toast.makeText(context, localImportFailedText, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val localFolderLinkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = LocalLibraryManager.linkLocalFolder(context, treeUri)
            refreshLocalLibrary()
            result.onSuccess { folder ->
                android.widget.Toast.makeText(
                    context,
                    String.format(localFolderLinkedTemplate, folder.displayName),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }.onFailure {
                android.widget.Toast.makeText(context, localFolderLinkFailedText, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val effectiveTitle = activeLocalBook?.title ?: title
    val effectiveFileUrl = activeLocalBook?.progressUrlKey ?: fileUrl
    val effectiveInitialText = if (activeLocalBook != null) "" else initialText
    val effectiveInitialHtml = if (activeLocalBook != null) "" else initialHtml
    val effectiveCoverUrl = if (activeLocalBook != null) null else coverUrl
    val effectiveSourceLabel = activeLocalBook?.let { book ->
        book.folderName.takeIf { it.isNotBlank() } ?: localImportedSourceLabel
    } ?: sourceLabel
    val effectiveLocalFile = if (activeLocalBook != null) activeLocalBook?.localFile else localFile
    val effectiveLocalUri = if (activeLocalBook != null) {
        activeLocalBook?.contentUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
    } else {
        localUri
    }
    val effectiveChapters = if (activeLocalBook != null) emptyList() else chapters
    val effectiveOnSelectChapter = if (activeLocalBook != null) null else onSelectChapter
    val effectiveOnSwitchToPdfPages: (() -> Unit)? = when {
        activeLocalBook?.isPdf == true -> { { activeLocalPdfBook = activeLocalBook } }
        activeLocalBook != null -> null
        else -> onSwitchToPdfPages
    }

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
    val fontWeight = readerPrefs.fontWeight
    val resolvedReaderFont = remember(readerPrefs.fontId, fontWeight, customFonts) {
        ReaderFontManager.resolveFont(context, readerPrefs.fontId, fontWeight)
    }
    val fontSizeSp = readerPrefs.fontSizeSp
    val lineHeightMult = readerPrefs.lineHeightMult
    val marginTopDp = readerPrefs.marginTopDp.dp
    val marginBottomDp = readerPrefs.marginBottomDp.dp
    val marginLeftDp = readerPrefs.marginLeftDp.dp
    val marginRightDp = readerPrefs.marginRightDp.dp
    val justifyText = readerPrefs.justifyText
    val firstLineIndentEm = readerPrefs.firstLineIndentEm
    val bilingualStyleSpec = remember(
        readerPrefs.bilingualStyleName,
        readerPrefs.bilingualAccentColorArgb,
        readerPrefs.bilingualFontScale
    ) {
        BilingualStyleSpec(
            style = BilingualTranslationStyle.fromStored(readerPrefs.bilingualStyleName),
            accentColorArgb = readerPrefs.bilingualAccentColorArgb,
            fontScale = readerPrefs.bilingualFontScale
        )
    }

    // v3 数据库断点续读键（按 effectiveFileUrl 或 effectiveTitle 确定性映射到 64-bit ROWID）
    val progressKey = remember(effectiveFileUrl, effectiveTitle) {
        val raw = effectiveFileUrl.ifBlank { "inline:$effectiveTitle" }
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

    var attempt by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableIntStateOf(0)
    }
    var loading by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf(effectiveInitialText.isBlank() && effectiveInitialHtml.isBlank())
    }
    var failed by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf(false)
    }
    var docBlocks by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf<List<DocumentBlock>>(emptyList())
    }
    var unsupported by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf(false)
    }
    var pdfNoTextLayer by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf(false)
    }
    var isPdf by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri) {
        mutableStateOf(false)
    }

    LaunchedEffect(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml, effectiveLocalFile, effectiveLocalUri, attempt) {
        if (effectiveInitialHtml.isNotBlank()) {
            val parsedHtml = runCatching { DocumentTextExtractor.parseHtml(effectiveInitialHtml) }.getOrNull()
            val htmlBlocks = parsedHtml?.effectiveBlocks.orEmpty()
            docBlocks = if (htmlBlocks.isNotEmpty()) {
                htmlBlocks
            } else {
                DocumentTextExtractor.textToParagraphs(effectiveInitialText).map { DocumentBlock.Paragraph(it) }
            }
            loading = false
            failed = docBlocks.isEmpty()
            unsupported = false
            pdfNoTextLayer = false
            return@LaunchedEffect
        }
        if (effectiveInitialText.isNotBlank()) {
            val paras = DocumentTextExtractor.textToParagraphs(effectiveInitialText)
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
        val ext = (activeLocalBook?.ext?.lowercase()?.takeIf { it.isNotBlank() }
            ?: effectiveLocalFile?.extension?.lowercase()?.takeIf { it.isNotBlank() }
            ?: effectiveFileUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase()
                .takeIf { it.isNotBlank() && it.length <= 10 }
            ?: effectiveLocalUri?.let { uri ->
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                LocalLibraryManager.inferExtension(uri.lastPathSegment.orEmpty(), mime)
            }.orEmpty())
        isPdf = ext == "pdf"

        if (effectiveLocalUri != null) {
            if (!isPdf && !DocumentTextExtractor.isSupported(ext)) {
                unsupported = true
                loading = false
                return@LaunchedEffect
            }
            if (isPdf) {
                val pdfText = PdfTextExtractor.extractFromUri(context, effectiveLocalUri)
                when {
                    pdfText == null -> failed = true
                    pdfText.isEmpty -> {
                        pdfNoTextLayer = true
                        docBlocks = emptyList()
                    }
                    else -> docBlocks = PdfTextExtractor.toDocumentBlocks(pdfText)
                }
            } else {
                val bytes = LocalLibraryManager.readUriBytes(context, effectiveLocalUri)
                if (bytes == null || bytes.isEmpty()) {
                    failed = true
                } else {
                    val parsed = runCatching { DocumentTextExtractor.parse(ext, bytes) }.getOrNull()
                    val blocks = parsed?.effectiveBlocks.orEmpty()
                    docBlocks = blocks
                    failed = blocks.isEmpty()
                }
            }
            loading = false
            return@LaunchedEffect
        }

        val file = when {
            effectiveLocalFile != null && effectiveLocalFile.isFile && effectiveLocalFile.length() > 0L -> {
                runCatching { effectiveLocalFile.setLastModified(System.currentTimeMillis()) }
                effectiveLocalFile
            }
            isPdf || DocumentTextExtractor.isSupported(ext) -> {
                DocFileCache.obtain(context, effectiveFileUrl, ext.ifBlank { "bin" }) {
                    FurRepository.getInstance(context).fetchSubmissionFile(effectiveFileUrl)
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
        // 仅当文件位于 DocFileCache 缓存目录时才写入缓存元数据，避免本地导入/文件夹书籍污染离线缓存清单
        val isDocCacheFile = runCatching {
            file.parentFile?.canonicalPath == DocFileCache.cacheDir(context).canonicalPath
        }.getOrDefault(false)
        if (isDocCacheFile) {
            DocFileCache.recordMetadataByFileName(
                context = context,
                fileName = file.name,
                url = effectiveFileUrl,
                ext = ext.ifBlank { "bin" },
                title = effectiveTitle,
                author = author.ifBlank { effectiveSourceLabel.orEmpty() },
                postId = postId,
                coverUrl = effectiveCoverUrl.orEmpty()
            )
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

    // 轻量 O(1) 翻译状态变更通知流，避免在大文档中为数千段落创建 merge() 并发协程
    val translationChangedFlow = remember(docBlocks, effectiveCoverUrl, prefs.storyGranularity, documentConfig) {
        MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    }

    // 构造保序图文渲染块，同时将封面图（若有且文档自身无首图）优雅置于篇首，并为每张媒体赋予确定序号与固有宽高
    val renderBlocks = remember(docBlocks, effectiveCoverUrl, prefs.storyGranularity, documentConfig) {
        var pIdx = 0
        var mediaIdx = 0
        val list = ArrayList<RenderBlock>(docBlocks.size + 1)
        val notifyChanged: () -> Unit = { translationChangedFlow.tryEmit(Unit) }
        val firstIsImage = docBlocks.firstOrNull() is DocumentBlock.Image
        if (!effectiveCoverUrl.isNullOrBlank() && !firstIsImage) {
            list.add(RenderBlock.ImageBlock(url = effectiveCoverUrl, mediaIndex = mediaIdx++))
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
                                TranslationEntry(
                                    text = it,
                                    category = TranslationCategory.DESCRIPTION,
                                    configOverride = settings.documentConfig,
                                    onStateChanged = notifyChanged
                                )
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
                                TranslationEntry(
                                    text = it,
                                    category = TranslationCategory.DESCRIPTION,
                                    configOverride = settings.documentConfig,
                                    onStateChanged = notifyChanged
                                )
                            },
                            paragraphIndex = pIdx++
                        )
                    )
                }
                is DocumentBlock.Image -> {
                    if (block.hasContent) {
                        val (imgW, imgH) = if (block.bytes.isNotEmpty()) {
                            decodeImageBounds(block.bytes)
                        } else {
                            0 to 0
                        }
                        list.add(
                            RenderBlock.ImageBlock(
                                bytes = block.bytes.takeIf { it.isNotEmpty() },
                                url = block.url.takeIf { it.isNotBlank() },
                                caption = block.caption,
                                intrinsicWidth = imgW,
                                intrinsicHeight = imgH,
                                mediaIndex = mediaIdx++
                            )
                        )
                    }
                }
            }
        }
        list
    }

    val documentMedia = remember(renderBlocks) { renderBlocks.filterIsInstance<RenderBlock.ImageBlock>() }
    val textBlocks = remember(renderBlocks) { renderBlocks.filterIsInstance<RenderBlock.TextBlock>() }
    val paragraphs = remember(textBlocks) { textBlocks.map { it.text } }
    val allEntries = remember(textBlocks) { textBlocks.flatMap { it.entries } }
    val blockEntriesList = remember(textBlocks) { textBlocks.map { it.entries } }
    DisposableEffect(allEntries) {
        onDispose { allEntries.forEach { it.cancel() } }
    }

    // Debounced translation completion tick so pagination & Fast Read re-measure cleanly once translations finish
    var translationEpoch by remember(allEntries) { mutableIntStateOf(0) }
    @OptIn(FlowPreview::class)
    LaunchedEffect(translationChangedFlow) {
        translationChangedFlow
            .debounce(260L)
            .collect {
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
    var previewMediaIndex by remember(effectiveFileUrl, effectiveInitialText, effectiveInitialHtml) {
        mutableStateOf<Int?>(null)
    }

    // 进入快读 / 逐行 / 段落辅助模式时自动隐藏顶部与底部菜单，保持沉浸视野
    LaunchedEffect(layoutMode) {
        if (layoutMode == ReaderLayoutMode.PARAGRAPH ||
            layoutMode == ReaderLayoutMode.LINE_GUIDE ||
            layoutMode == ReaderLayoutMode.FAST_READ
        ) {
            controlsVisible = false
        }
    }

    val openMediaPreview: (RenderBlock.ImageBlock) -> Unit = { clicked ->
        val idx = documentMedia.indexOfFirst { it.mediaIndex == clicked.mediaIndex }
            .let { if (it >= 0) it else documentMedia.indexOf(clicked) }
        if (idx >= 0) previewMediaIndex = idx
    }

    val allCopiedToast = stringResource(R.string.toast_document_full_copied)
    val txtSavedTemplate = stringResource(R.string.toast_document_txt_saved)
    val txtFailedText = stringResource(R.string.toast_document_txt_failed)
    val decodedTitle = remember(effectiveTitle) { com.furay.app.translate.data.HtmlEntities.decodeDisplayText(effectiveTitle) }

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

    BackHandler(enabled = previewMediaIndex != null) { previewMediaIndex = null }

    Surface(modifier = Modifier.fillMaxSize(), color = animatedBg) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val density = LocalDensity.current
            val textMeasurer = rememberTextMeasurer()
            val bodyLargeStyle = MaterialTheme.typography.bodyLarge
            val isDoublePage = layoutMode == ReaderLayoutMode.DOUBLE_PAGE
            val isAssistMode = layoutMode == ReaderLayoutMode.PARAGRAPH ||
                layoutMode == ReaderLayoutMode.LINE_GUIDE ||
                layoutMode == ReaderLayoutMode.FAST_READ
            val isSpreadLayout = isDoublePage || (isAssistMode && readerPrefs.assistDoublePage)
            val effectiveDoubleLeft = marginLeftDp.coerceIn(4.dp, 48.dp)
            val effectiveDoubleRight = marginRightDp.coerceIn(4.dp, 48.dp)
            val maxDoubleOuter = maxOf(effectiveDoubleLeft, effectiveDoubleRight)
            val assistLeft = marginLeftDp.coerceIn(4.dp, 40.dp)
            val assistRight = marginRightDp.coerceIn(4.dp, 40.dp)
            val maxAssistOuter = maxOf(assistLeft, assistRight)
            val effectiveDoubleTop = marginTopDp.coerceIn(0.dp, 64.dp)
            val effectiveDoubleBottom = marginBottomDp.coerceIn(0.dp, 64.dp)
            val assistTop = marginTopDp.coerceIn(0.dp, 48.dp)
            val assistBottom = marginBottomDp.coerceIn(0.dp, 48.dp)

            val showBottomBar = !loading && !failed && !unsupported && !pdfNoTextLayer
            val showTopTranslationBar = showBottomBar && paragraphs.isNotEmpty()
            var fastReadChromeHeightPx by remember { mutableIntStateOf(with(density) { 304.dp.roundToPx() }) }

            // 顶/底菜单采用悬浮覆层，不再挤压阅读区高度，显隐控制栏时零重新分页、零页码跳变
            val stageHeightPx = with(density) {
                maxHeight.roundToPx().coerceAtLeast(180.dp.roundToPx())
            }

            val columnWidthPx = with(density) {
                if (isSpreadLayout) {
                    val rawColDp = when (layoutMode) {
                        ReaderLayoutMode.DOUBLE_PAGE -> {
                            // Two columns + left/right outer margins + 12dp spine + 2*12dp inner gutters
                            (maxWidth - 12.dp) / 2f - maxDoubleOuter - 12.dp
                        }
                        ReaderLayoutMode.PARAGRAPH -> {
                            // AssistSpreadBookFrame + focused block horizontal padding (16dp) & accent bar (8.5dp)
                            (maxWidth - 12.dp) / 2f - maxAssistOuter - 10.dp - 26.dp
                        }
                        ReaderLayoutMode.LINE_GUIDE -> {
                            // AssistSpreadBookFrame + compactInset horizontal padding (6dp + 2dp)
                            (maxWidth - 12.dp) / 2f - maxAssistOuter - 10.dp - 10.dp
                        }
                        ReaderLayoutMode.FAST_READ -> {
                            // FastRead outer horizontal padding (16dp) + AssistSpreadBookFrame + compactInset active row (22.5dp)
                            (maxWidth - 16.dp - 12.dp) / 2f - maxAssistOuter - 10.dp - 24.dp
                        }
                        else -> (maxWidth - 12.dp) / 2f - maxDoubleOuter - 12.dp
                    }
                    rawColDp.coerceAtLeast(96.dp).roundToPx()
                } else {
                    (maxWidth - marginLeftDp - marginRightDp).coerceAtLeast(160.dp).roundToPx()
                }
            }

            val pageChromeReservePx = with(density) {
                val doubleLinePx = (10.5.sp.toPx() * 1.45f).roundToInt()
                val assistLinePx = (10.sp.toPx() * 1.45f).roundToInt()
                when {
                    !isSpreadLayout -> {
                        val singleLinePx = (11.sp.toPx() * 1.45f).roundToInt()
                        singleLinePx * 2 + (marginTopDp + marginBottomDp + 26.dp).roundToPx()
                    }
                    layoutMode == ReaderLayoutMode.DOUBLE_PAGE -> {
                        doubleLinePx * 2 + (effectiveDoubleTop + effectiveDoubleBottom + 24.dp).roundToPx()
                    }
                    layoutMode == ReaderLayoutMode.PARAGRAPH -> {
                        assistLinePx * 2 + (assistTop + assistBottom + 66.dp + 36.dp).roundToPx()
                    }
                    layoutMode == ReaderLayoutMode.LINE_GUIDE -> {
                        assistLinePx * 2 + (assistTop + assistBottom + 110.dp + 22.dp).roundToPx()
                    }
                    layoutMode == ReaderLayoutMode.FAST_READ -> {
                        fastReadChromeHeightPx + assistLinePx * 2 +
                            (marginTopDp.coerceAtMost(24.dp) + 6.dp + 30.dp).roundToPx()
                    }
                    else -> doubleLinePx * 2 + (effectiveDoubleTop + effectiveDoubleBottom + 24.dp).roundToPx()
                }
            }

            val viewportHeightPx = with(density) {
                (stageHeightPx - pageChromeReservePx).coerceAtLeast(120.dp.roundToPx())
            }
            val effectivePageFontSp = if (isSpreadLayout && maxWidth < 520.dp) {
                (fontSizeSp * 0.84f).coerceAtLeast(12f)
            } else {
                fontSizeSp
            }
            val spreadBlockGapPx = with(density) {
                when {
                    !isSpreadLayout -> 12.dp.roundToPx()
                    layoutMode == ReaderLayoutMode.FAST_READ -> 8.dp.roundToPx()
                    else -> 10.dp.roundToPx()
                }
            }
            val perBlockExtraHeightPx = with(density) {
                when {
                    !isSpreadLayout || layoutMode == ReaderLayoutMode.DOUBLE_PAGE -> 0
                    layoutMode == ReaderLayoutMode.PARAGRAPH -> 4.dp.roundToPx()
                    layoutMode == ReaderLayoutMode.LINE_GUIDE -> 4.dp.roundToPx()
                    layoutMode == ReaderLayoutMode.FAST_READ -> 4.dp.roundToPx()
                    else -> 0
                }
            }
            val bilingualGapPx = with(density) { 6.dp.roundToPx() }
            val measureFontSp = if (isSpreadLayout && layoutMode == ReaderLayoutMode.PARAGRAPH) {
                effectivePageFontSp + 0.3f
            } else {
                effectivePageFontSp
            }
            val measureFontWeight = if (isSpreadLayout && layoutMode == ReaderLayoutMode.FAST_READ) {
                maxOf(fontWeight, 600)
            } else {
                fontWeight
            }
            val singleMaxImageHeightDp = with(density) {
                (viewportHeightPx * 0.62f).toDp().coerceIn(80.dp, 460.dp)
            }
            val spreadMaxImageHeightDp = with(density) {
                (viewportHeightPx * 0.50f).toDp().coerceIn(80.dp, 460.dp)
            }
            val activeMaxImageHeightPx = with(density) {
                (if (isSpreadLayout) spreadMaxImageHeightDp else singleMaxImageHeightDp).roundToPx()
            }

            // 真像素精确断行分页（响应字体/字号/字重/行距/首行缩进/四向页边距/单双页/双语样式/翻译模式，显隐菜单绝不触发重排）
            val pages = remember(
                renderBlocks,
                columnWidthPx,
                viewportHeightPx,
                measureFontSp,
                lineHeightMult,
                readerPrefs.fontId,
                measureFontWeight,
                justifyText,
                firstLineIndentEm,
                bilingualStyleSpec,
                translationViewMode,
                translationEpoch,
                isSpreadLayout,
                spreadBlockGapPx,
                perBlockExtraHeightPx,
                bilingualGapPx,
                activeMaxImageHeightPx,
                bodyLargeStyle,
                density.density
            ) {
                paginateBlocksMeasured(
                    blocks = renderBlocks,
                    textMeasurer = textMeasurer,
                    viewportWidthPx = columnWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    fontSizeSp = measureFontSp,
                    lineHeightMult = lineHeightMult,
                    resolvedFont = resolvedReaderFont,
                    fontWeight = measureFontWeight,
                    justifyText = justifyText,
                    baseBodyStyle = bodyLargeStyle,
                    translationMode = translationViewMode,
                    blockGapPx = spreadBlockGapPx,
                    perBlockExtraHeightPx = perBlockExtraHeightPx,
                    bilingualGapPx = bilingualGapPx,
                    maxImageHeightPx = activeMaxImageHeightPx,
                    firstLineIndentEm = firstLineIndentEm,
                    bilingualStyleSpec = bilingualStyleSpec,
                    densityScale = density.density
                )
            }
            val spreadCount = remember(pages.size, isDoublePage) {
                if (isDoublePage) ((pages.size + 1) / 2).coerceAtLeast(1) else pages.size.coerceAtLeast(1)
            }
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { spreadCount })
            var anchorParagraphIndex by remember(progressKey) { mutableIntStateOf(0) }
            var anchorCharOffset by remember(progressKey) { mutableIntStateOf(0) }
            var anchorBlockIndex by remember(progressKey) { mutableIntStateOf(0) }
            var lastAnchoredPages by remember(progressKey) { mutableStateOf<List<ReaderPage>?>(null) }

            // 从 v3 数据库恢复上次阅读页码/滚动位置
            LaunchedEffect(progressKey, pages.size, restoredProgress, isDoublePage) {
                val saved = restoredProgress
                if (!hasAppliedRestoredProgress && pages.isNotEmpty()) {
                    hasAppliedRestoredProgress = true
                    if (saved != null) {
                        val logicalPage = saved.pageIndex.coerceIn(0, pages.lastIndex)
                        val targetPagerIdx = if (isDoublePage) (logicalPage / 2).coerceIn(0, spreadCount - 1) else logicalPage
                        runCatching { pagerState.scrollToPage(targetPagerIdx) }
                        val firstTb = pages[logicalPage].blocks.filterIsInstance<RenderBlock.TextBlock>().firstOrNull()
                        anchorParagraphIndex = firstTb?.paragraphIndex ?: pages[logicalPage].firstParagraphIndex
                        anchorCharOffset = firstTb?.sliceStartOffset ?: 0
                        anchorBlockIndex = pages[logicalPage].firstBlockIndex
                        if (saved.scrollIndex > 0) {
                            activeParagraphIndex = saved.scrollIndex
                            runCatching { listState.scrollToItem(saved.scrollIndex.coerceAtMost(renderBlocks.lastIndex.coerceAtLeast(0))) }
                        }
                    } else {
                        runCatching { pagerState.scrollToPage(0) }
                        anchorParagraphIndex = 0
                        anchorCharOffset = 0
                        anchorBlockIndex = 0
                    }
                    lastAnchoredPages = pages
                }
            }

            // 仅在真正重排（调字号/字重/首行缩进/页边距/切换单双页/译文就绪）后重锚到当前段落，避免页数缩减夹紧误改锚点
            LaunchedEffect(pages, isDoublePage, hasAppliedRestoredProgress) {
                if (!hasAppliedRestoredProgress || pages.isEmpty()) return@LaunchedEffect
                val anchoredPage = findAnchorPageIndex(
                    pages = pages,
                    anchorParagraphIndex = anchorParagraphIndex,
                    anchorCharOffset = anchorCharOffset,
                    anchorBlockIndex = anchorBlockIndex
                )
                val targetPagerIdx = if (isDoublePage) {
                    (anchoredPage / 2).coerceIn(0, spreadCount - 1)
                } else {
                    anchoredPage.coerceIn(0, spreadCount - 1)
                }
                if (pagerState.currentPage != targetPagerIdx) {
                    runCatching { pagerState.scrollToPage(targetPagerIdx) }
                }
                lastAnchoredPages = pages
            }

            // 仅当当前分页版本已完成重锚后，用户手动翻页才更新阅读锚点
            val latestPages by rememberUpdatedState(pages)
            val latestIsDouble by rememberUpdatedState(isDoublePage)
            LaunchedEffect(pagerState, progressKey) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { curPager ->
                        val activePages = latestPages
                        if (!hasAppliedRestoredProgress || activePages.isEmpty() || lastAnchoredPages !== activePages) {
                            return@collect
                        }
                        val logicalPg = if (latestIsDouble) {
                            (curPager * 2).coerceIn(0, activePages.lastIndex)
                        } else {
                            curPager.coerceIn(0, activePages.lastIndex)
                        }
                        val page = activePages[logicalPg]
                        val firstTb = page.blocks.filterIsInstance<RenderBlock.TextBlock>().firstOrNull()
                        anchorParagraphIndex = firstTb?.paragraphIndex ?: page.firstParagraphIndex
                        anchorCharOffset = firstTb?.sliceStartOffset ?: 0
                        anchorBlockIndex = page.firstBlockIndex
                        activeParagraphIndex = anchorParagraphIndex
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
                    anchorParagraphIndex = targetBlock.paragraphIndex
                    anchorCharOffset = 0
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
                isResolvingSeries && activeLocalBook == null -> stringResource(
                    R.string.comic_reader_resolving_count,
                    effectiveChapters.size.coerceAtLeast(1)
                )
                effectiveChapters.size > 1 -> stringResource(
                    R.string.doc_chapter_progress,
                    currentChapterIndex + 1,
                    effectiveChapters.size
                )
                effectiveSourceLabel != null -> effectiveSourceLabel
                else -> null
            }

            Box(modifier = Modifier.fillMaxSize()) {
                // ── 主阅读区（始终占满全屏，菜单采用悬浮覆层，彻底消除显隐菜单导致的重排与页码跳转） ──
                Box(modifier = Modifier.fillMaxSize()) {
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
                                if (effectiveOnSwitchToPdfPages != null) {
                                    Spacer(Modifier.height(14.dp))
                                    Surface(
                                        onClick = effectiveOnSwitchToPdfPages,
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
                                                .pointerInput(spreadCount, currentChapterIndex, effectiveChapters.size) {
                                                    detectTapGestures { offset ->
                                                        when (classifyReaderTapZone(offset.x, size.width)) {
                                                            ReaderTapZone.LEFT -> {
                                                                controlsVisible = false
                                                                if (pagerState.currentPage > 0) {
                                                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                                                } else if (effectiveOnSelectChapter != null && currentChapterIndex > 0) {
                                                                    effectiveOnSelectChapter(currentChapterIndex - 1)
                                                                }
                                                            }
                                                            ReaderTapZone.RIGHT -> {
                                                                controlsVisible = false
                                                                if (pagerState.currentPage < spreadCount - 1) {
                                                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                                                } else if (effectiveOnSelectChapter != null && currentChapterIndex < effectiveChapters.lastIndex) {
                                                                    effectiveOnSelectChapter(currentChapterIndex + 1)
                                                                }
                                                            }
                                                            ReaderTapZone.CENTER -> controlsVisible = !controlsVisible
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
                                                        resolvedFont = resolvedReaderFont,
                                                        fontWeight = fontWeight,
                                                        justifyText = justifyText,
                                                        marginTopDp = effectiveDoubleTop,
                                                        marginBottomDp = effectiveDoubleBottom,
                                                        marginLeftDp = effectiveDoubleLeft,
                                                        marginRightDp = effectiveDoubleRight,
                                                        firstLineIndentEm = firstLineIndentEm,
                                                        bilingualStyleSpec = bilingualStyleSpec,
                                                        totalMediaCount = documentMedia.size,
                                                        maxImageHeightDp = spreadMaxImageHeightDp,
                                                        onTapText = null,
                                                        onTapImage = openMediaPreview
                                                    )
                                                } else {
                                                    val page = pages.getOrNull(pagerIdx)
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(
                                                                start = marginLeftDp,
                                                                end = marginRightDp,
                                                                top = marginTopDp,
                                                                bottom = marginBottomDp
                                                            )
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
                                                                .clipToBounds(),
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
                                                                    resolvedFont = resolvedReaderFont,
                                                                    fontWeight = fontWeight,
                                                                    justifyText = justifyText,
                                                                    firstLineIndentEm = firstLineIndentEm,
                                                                    bilingualStyleSpec = bilingualStyleSpec,
                                                                    onTapText = null,
                                                                    onTapImage = openMediaPreview,
                                                                    totalMediaCount = documentMedia.size,
                                                                    maxImageHeightDp = singleMaxImageHeightDp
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
                                            resolvedFont = resolvedReaderFont,
                                            fontWeight = fontWeight,
                                            justifyText = justifyText,
                                            marginTopDp = marginTopDp,
                                            marginBottomDp = marginBottomDp,
                                            marginLeftDp = marginLeftDp,
                                            marginRightDp = marginRightDp,
                                            onFocusedParagraphChanged = {
                                                activeParagraphIndex = it
                                                anchorParagraphIndex = it
                                                anchorCharOffset = 0
                                            },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            onTapImage = openMediaPreview,
                                            firstLineIndentEm = firstLineIndentEm,
                                            bilingualStyleSpec = bilingualStyleSpec,
                                            controlsVisible = controlsVisible,
                                            onHideControls = { controlsVisible = false },
                                            totalMediaCount = documentMedia.size,
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            spreadFontSizeSp = effectivePageFontSp,
                                            maxImageHeightDp = spreadMaxImageHeightDp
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
                                            resolvedFont = resolvedReaderFont,
                                            fontWeight = fontWeight,
                                            justifyText = justifyText,
                                            marginTopDp = marginTopDp,
                                            marginBottomDp = marginBottomDp,
                                            marginLeftDp = marginLeftDp,
                                            marginRightDp = marginRightDp,
                                            windowLines = readerPrefs.lineGuideWindowLines,
                                            stepMs = readerPrefs.lineGuideStepMs,
                                            highlightColorArgb = readerPrefs.fastReadHighlightColorArgb,
                                            blurSurrounding = readerPrefs.fastReadBlurSurrounding,
                                            onWindowLinesChange = { updateReaderPrefs(readerPrefs.copy(lineGuideWindowLines = it)) },
                                            onStepMsChange = { updateReaderPrefs(readerPrefs.copy(lineGuideStepMs = it)) },
                                            onHighlightColorChange = { updateReaderPrefs(readerPrefs.copy(fastReadHighlightColorArgb = it)) },
                                            onBlurSurroundingChange = { updateReaderPrefs(readerPrefs.copy(fastReadBlurSurrounding = it)) },
                                            onFocusedParagraphChanged = {
                                                activeParagraphIndex = it
                                                anchorParagraphIndex = it
                                                anchorCharOffset = 0
                                            },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            onTapImage = openMediaPreview,
                                            firstLineIndentEm = firstLineIndentEm,
                                            controlsVisible = controlsVisible,
                                            onHideControls = { controlsVisible = false },
                                            totalMediaCount = documentMedia.size,
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            spreadFontSizeSp = effectivePageFontSp,
                                            maxImageHeightDp = spreadMaxImageHeightDp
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
                                            resolvedFont = resolvedReaderFont,
                                            fontWeight = fontWeight,
                                            wpm = readerPrefs.fastReadWpm,
                                            subStyle = fastReadStyle,
                                            highlightColorArgb = readerPrefs.fastReadHighlightColorArgb,
                                            blurSurrounding = readerPrefs.fastReadBlurSurrounding,
                                            onWpmChange = { updateReaderPrefs(readerPrefs.copy(fastReadWpm = it)) },
                                            onSubStyleChange = { updateReaderPrefs(readerPrefs.copy(fastReadStyle = it.name)) },
                                            onHighlightColorChange = { updateReaderPrefs(readerPrefs.copy(fastReadHighlightColorArgb = it)) },
                                            onBlurSurroundingChange = { updateReaderPrefs(readerPrefs.copy(fastReadBlurSurrounding = it)) },
                                            onActiveParagraphChanged = {
                                                activeParagraphIndex = it
                                                anchorParagraphIndex = it
                                                anchorCharOffset = 0
                                            },
                                            onToggleControls = { controlsVisible = !controlsVisible },
                                            firstLineIndentEm = firstLineIndentEm,
                                            controlsVisible = controlsVisible,
                                            onHideControls = { controlsVisible = false },
                                            pages = pages,
                                            doublePageSpread = readerPrefs.assistDoublePage,
                                            onDoublePageSpreadChange = {
                                                updateReaderPrefs(readerPrefs.copy(assistDoublePage = it))
                                            },
                                            bookTitle = decodedTitle,
                                            chapterSubtitle = chapterSubtitle,
                                            marginTopDp = marginTopDp,
                                            marginBottomDp = marginBottomDp,
                                            marginLeftDp = marginLeftDp,
                                            marginRightDp = marginRightDp,
                                            spreadFontSizeSp = effectivePageFontSp,
                                            onChromeHeightMeasured = { if (it > 0) fastReadChromeHeightPx = it }
                                        )
                                    }
                                    ReaderLayoutMode.SCROLL -> {
                                        // 连续滚动模式（图文混排，支持四向页边距、首行缩进与双语译文样式）
                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .pointerInput(Unit) {
                                                    detectTapGestures { controlsVisible = !controlsVisible }
                                                },
                                            contentPadding = PaddingValues(
                                                start = marginLeftDp,
                                                end = marginRightDp,
                                                top = marginTopDp,
                                                bottom = marginBottomDp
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
                                                    resolvedFont = resolvedReaderFont,
                                                    fontWeight = fontWeight,
                                                    justifyText = justifyText,
                                                    firstLineIndentEm = firstLineIndentEm,
                                                    bilingualStyleSpec = bilingualStyleSpec,
                                                    onTapText = { controlsVisible = !controlsVisible },
                                                    onTapImage = openMediaPreview,
                                                    totalMediaCount = documentMedia.size
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Apple Books 悬浮顶栏覆层（不改变阅读区尺寸） ──
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = slideInVertically(animationSpec = tween(220)) { -it } + fadeIn(tween(180)),
                    exit = slideOutVertically(animationSpec = tween(180)) { -it } + fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Surface(
                        color = animatedSurface.copy(alpha = 0.96f),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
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
                                        text = decodedTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readerTheme.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (chapterSubtitle != null) {
                                        Text(
                                            text = chapterSubtitle,
                                            fontSize = 11.sp,
                                            color = readerTheme.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (onRefreshSeries != null && activeLocalBook == null) {
                                    IconButton(
                                        onClick = onRefreshSeries,
                                        enabled = !isResolvingSeries
                                    ) {
                                        if (isResolvingSeries) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = readerTheme.accent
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
                                        tint = if (findOpen) readerTheme.accent else readerTheme.text
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val copyLines = textBlocks.map { resolveEffectiveParagraphText(it, translationViewMode) }
                                        clipboard.setText(AnnotatedString(copyLines.joinToString("\n\n")))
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
                                            val exportLines = textBlocks.map { resolveEffectiveParagraphText(it, translationViewMode) }
                                            val saved = exportTextToDownloads(context, effectiveTitle, exportLines)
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
                                        tint = if (docOverride) readerTheme.accent else readerTheme.text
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

                            // 翻译快捷栏（含 译文显示 一键切：原文 / 双语 / 仅译文 + 整篇翻译按钮）
                            if (showTopTranslationBar) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 4.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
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
                                    // 1-tap Original / Bilingual / Translation-Only pill
                                    Surface(
                                        onClick = {
                                            val nextMode = when (translationViewMode) {
                                                ReaderTranslationViewMode.BILINGUAL -> ReaderTranslationViewMode.TRANSLATION_ONLY
                                                ReaderTranslationViewMode.TRANSLATION_ONLY -> ReaderTranslationViewMode.ORIGINAL
                                                ReaderTranslationViewMode.ORIGINAL -> ReaderTranslationViewMode.BILINGUAL
                                            }
                                            updateReaderPrefs(readerPrefs.copy(translationViewMode = nextMode.name))
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = readerTheme.accent.copy(alpha = 0.14f),
                                        border = BorderStroke(0.75.dp, readerTheme.accent.copy(alpha = 0.4f))
                                    ) {
                                        Text(
                                            text = stringResource(translationViewMode.labelRes),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = readerTheme.accent,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = readerTheme.divider, thickness = 0.75.dp)
                        }
                    }
                }

                // ── Apple Books 风格底部悬浮控制区覆层（不改变阅读区尺寸） ──
                AnimatedVisibility(
                    visible = controlsVisible && showBottomBar,
                    enter = slideInVertically(animationSpec = tween(220)) { it } + fadeIn(tween(180)),
                    exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(
                        color = animatedSurface.copy(alpha = 0.96f),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = readerTheme.divider, thickness = 0.75.dp)

                        // 页码进度滑块（单页/双页翻页模式）
                        if ((layoutMode == ReaderLayoutMode.PAGED || layoutMode == ReaderLayoutMode.DOUBLE_PAGE) && spreadCount > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val currentLabel = if (isDoublePage) {
                                    val l = pagerState.currentPage * 2 + 1
                                    val r = (l + 1).coerceAtMost(pages.size)
                                    if (r > l) "$l–$r" else "$l"
                                } else {
                                    "${pagerState.currentPage + 1}"
                                }
                                Text(
                                    text = currentLabel,
                                    fontSize = 11.sp,
                                    color = readerTheme.secondary,
                                    modifier = Modifier.width(38.dp)
                                )
                                Slider(
                                    value = pagerState.currentPage.toFloat(),
                                    onValueChange = { v ->
                                        val target = v.roundToInt().coerceIn(0, spreadCount - 1)
                                        if (target != pagerState.currentPage) {
                                            scope.launch { pagerState.scrollToPage(target) }
                                        }
                                    },
                                    valueRange = 0f..(spreadCount - 1).toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = readerTheme.accent,
                                        activeTrackColor = readerTheme.accent,
                                        inactiveTrackColor = readerTheme.divider
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${pages.size}",
                                    fontSize = 11.sp,
                                    color = readerTheme.secondary,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(34.dp)
                                )
                            }
                        }

                        // Apple Books 风格底部操作行（章节切换 / 排版切换 / 辅助阅读(快读·逐行·段落) / Aa / 本地书架 / 目录）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (effectiveChapters.size > 1 && effectiveOnSelectChapter != null) {
                                IconButton(
                                    onClick = { effectiveOnSelectChapter(currentChapterIndex - 1) },
                                    enabled = currentChapterIndex > 0,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ChevronLeft,
                                        contentDescription = stringResource(R.string.doc_prev_chapter),
                                        tint = if (currentChapterIndex > 0) readerTheme.text else readerTheme.secondary.copy(alpha = 0.35f)
                                    )
                                }
                            }

                            // 排版切换：单页 → 双页 → 滚动（在辅助模式下可直接切换单/双页）
                            val pageLayoutActive = layoutMode == ReaderLayoutMode.PAGED ||
                                layoutMode == ReaderLayoutMode.DOUBLE_PAGE ||
                                layoutMode == ReaderLayoutMode.SCROLL
                            val layoutButtonMode = when {
                                pageLayoutActive -> layoutMode
                                readerPrefs.assistDoublePage -> ReaderLayoutMode.DOUBLE_PAGE
                                else -> ReaderLayoutMode.PAGED
                            }
                            ReaderBottomToolButton(
                                icon = layoutButtonMode.icon,
                                label = stringResource(layoutButtonMode.labelRes),
                                tint = if (pageLayoutActive || readerPrefs.assistDoublePage) readerTheme.accent else readerTheme.text,
                                active = pageLayoutActive || readerPrefs.assistDoublePage,
                                onClick = {
                                    if (!pageLayoutActive) {
                                        // 在快读/逐行/段落模式下，点击单页/双页按钮直接原地切换双页排版！
                                        updateReaderPrefs(readerPrefs.copy(assistDoublePage = !readerPrefs.assistDoublePage))
                                    } else {
                                        val next = when (layoutMode) {
                                            ReaderLayoutMode.PAGED -> ReaderLayoutMode.DOUBLE_PAGE
                                            ReaderLayoutMode.DOUBLE_PAGE -> ReaderLayoutMode.SCROLL
                                            else -> ReaderLayoutMode.PAGED
                                        }
                                        updateReaderPrefs(
                                            readerPrefs.copy(
                                                layoutModeName = next.name,
                                                assistDoublePage = if (next == ReaderLayoutMode.DOUBLE_PAGE) true else readerPrefs.assistDoublePage
                                            )
                                        )
                                    }
                                }
                            )

                            // 统一辅助阅读按钮（集成 快读 / 逐行 / 段落 三种模式）
                            var assistMenuExpanded by remember { mutableStateOf(false) }
                            Box {
                                val assistIcon = if (isAssistMode) layoutMode.icon else Icons.Default.AutoAwesome
                                val assistLabel = if (isAssistMode) {
                                    stringResource(layoutMode.labelRes)
                                } else {
                                    stringResource(R.string.doc_assist_reading)
                                }
                                ReaderBottomToolButton(
                                    icon = assistIcon,
                                    label = assistLabel,
                                    tint = if (isAssistMode) readerTheme.accent else readerTheme.text,
                                    active = isAssistMode,
                                    onClick = { assistMenuExpanded = true }
                                )
                                DropdownMenu(
                                    expanded = assistMenuExpanded,
                                    onDismissRequest = { assistMenuExpanded = false },
                                    containerColor = readerTheme.sheetBg
                                ) {
                                    listOf(
                                        ReaderLayoutMode.FAST_READ,
                                        ReaderLayoutMode.LINE_GUIDE,
                                        ReaderLayoutMode.PARAGRAPH
                                    ).forEach { mode ->
                                        val selected = layoutMode == mode
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(mode.labelRes),
                                                    color = if (selected) readerTheme.accent else readerTheme.text,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    fontSize = 13.5.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = mode.icon,
                                                    contentDescription = null,
                                                    tint = if (selected) readerTheme.accent else readerTheme.secondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            },
                                            trailingIcon = if (selected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = readerTheme.accent,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                assistMenuExpanded = false
                                                val nextAssistDouble = if (layoutMode == ReaderLayoutMode.DOUBLE_PAGE) {
                                                    true
                                                } else {
                                                    readerPrefs.assistDoublePage
                                                }
                                                controlsVisible = false
                                                updateReaderPrefs(
                                                    readerPrefs.copy(
                                                        layoutModeName = mode.name,
                                                        assistDoublePage = nextAssistDouble
                                                    )
                                                )
                                            }
                                        )
                                    }
                                    if (isAssistMode) {
                                        HorizontalDivider(color = readerTheme.divider, thickness = 0.5.dp)
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.doc_assist_exit),
                                                    color = readerTheme.secondary,
                                                    fontSize = 13.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = null,
                                                    tint = readerTheme.secondary,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            },
                                            onClick = {
                                                assistMenuExpanded = false
                                                val exitMode = if (readerPrefs.assistDoublePage) {
                                                    ReaderLayoutMode.DOUBLE_PAGE
                                                } else {
                                                    ReaderLayoutMode.PAGED
                                                }
                                                updateReaderPrefs(readerPrefs.copy(layoutModeName = exitMode.name))
                                            }
                                        )
                                    }
                                }
                            }

                            // Aa 主题与字体设置
                            ReaderBottomToolButton(
                                icon = Icons.Default.FormatSize,
                                label = stringResource(R.string.doc_appearance),
                                tint = readerTheme.text,
                                onClick = { showAppearanceSheet = true }
                            )

                            // 本地文件与文件夹书架
                            ReaderBottomToolButton(
                                icon = Icons.Default.FolderOpen,
                                label = stringResource(R.string.doc_local_library_btn),
                                tint = if (activeLocalBook != null) readerTheme.accent else readerTheme.text,
                                active = activeLocalBook != null,
                                onClick = { showLocalLibrarySheet = true }
                            )

                            // 目录 / 系列章节
                            val hasHeadings = remember(renderBlocks) {
                                renderBlocks.any { it is RenderBlock.TextBlock && it.isHeading }
                            }
                            if (effectiveChapters.size > 1 || hasHeadings) {
                                ReaderBottomToolButton(
                                    icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    label = stringResource(R.string.doc_toc),
                                    tint = readerTheme.text,
                                    onClick = { showTocSheet = true }
                                )
                            }

                            if (isPdf && effectiveOnSwitchToPdfPages != null) {
                                ReaderBottomToolButton(
                                    icon = Icons.Default.PictureAsPdf,
                                    label = stringResource(R.string.doc_open_pages),
                                    tint = readerTheme.text,
                                    onClick = effectiveOnSwitchToPdfPages
                                )
                            }

                            if (effectiveChapters.size > 1 && effectiveOnSelectChapter != null) {
                                IconButton(
                                    onClick = { effectiveOnSelectChapter(currentChapterIndex + 1) },
                                    enabled = currentChapterIndex < effectiveChapters.lastIndex,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ChevronRight,
                                        contentDescription = stringResource(R.string.doc_next_chapter),
                                        tint = if (currentChapterIndex < effectiveChapters.lastIndex) readerTheme.text else readerTheme.secondary.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }

            // ── Apple Books `Aa` 主题、字体、双页/段落/快读、双语样式、首行缩进设置面板 ──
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

            // ── 本地文件与链接文件夹书架弹窗 ──
            if (showLocalLibrarySheet) {
                DocumentLocalLibrarySheet(
                    snapshot = localLibrarySnapshot,
                    loading = localLibraryLoading,
                    activeBookKey = effectiveFileUrl,
                    theme = readerTheme,
                    onImportLocalFiles = {
                        localFileImportLauncher.launch(arrayOf("*/*"))
                    },
                    onLinkLocalFolder = {
                        localFolderLinkLauncher.launch(null)
                    },
                    onRefresh = { refreshLocalLibrary() },
                    onOpenBook = { book ->
                        showLocalLibrarySheet = false
                        activeLocalBook = book
                    },
                    onDeleteImportedBook = { book ->
                        scope.launch {
                            val removed = LocalLibraryManager.deleteImportedBook(context, book.id)
                            if (removed) {
                                if (activeLocalBook?.id == book.id) activeLocalBook = null
                                refreshLocalLibrary()
                                android.widget.Toast.makeText(context, localBookDeletedText, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onUnlinkFolder = { folder ->
                        scope.launch {
                            LocalLibraryManager.unlinkLocalFolder(context, folder.treeUri)
                            refreshLocalLibrary()
                            android.widget.Toast.makeText(context, localFolderUnlinkedText, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismiss = { showLocalLibrarySheet = false }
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
                            text = if (effectiveChapters.size > 1) {
                                stringResource(R.string.comic_reader_toc_header, effectiveChapters.size)
                            } else {
                                stringResource(R.string.doc_toc)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = readerTheme.text,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                            if (effectiveChapters.size > 1 && effectiveOnSelectChapter != null) {
                                itemsIndexed(effectiveChapters) { idx, ch ->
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
                                                effectiveOnSelectChapter(idx)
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

    // 本地 PDF 切至原版分页视图
    activeLocalPdfBook?.let { pdfBook ->
        PdfViewerScreen(
            pdfUrl = pdfBook.progressUrlKey,
            title = pdfBook.title,
            onClose = { activeLocalPdfBook = null },
            localFile = pdfBook.localFile,
            localUri = pdfBook.contentUri.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        )
    }

    // 内嵌图片点击全屏画廊预览（支持双指缩放、一键保存与底部文档全部媒体可左右滑动缩略图条）
    previewMediaIndex?.let { startIdx ->
        if (documentMedia.isNotEmpty()) {
            DocumentMediaViewerDialog(
                mediaItems = documentMedia,
                initialIndex = startIdx,
                documentTitle = decodedTitle,
                accentColor = readerTheme.accent,
                onDismiss = { previewMediaIndex = null }
            )
        }
    }

    if (showTranslationSettings) {
        DocumentTranslationSettingsDialog(onDismiss = { showTranslationSettings = false })
    }
}

private fun decodeImageBounds(bytes: ByteArray): Pair<Int, Int> {
    if (bytes.isEmpty()) return 0 to 0
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val w = opts.outWidth.coerceAtLeast(0)
        val h = opts.outHeight.coerceAtLeast(0)
        w to h
    }.getOrDefault(0 to 0)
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
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    firstLineIndentEm: Float = 0f,
    bilingualStyleSpec: BilingualStyleSpec = BilingualStyleSpec(),
    onTapText: (() -> Unit)?,
    onTapImage: (RenderBlock.ImageBlock) -> Unit,
    totalMediaCount: Int = 0,
    maxImageHeightDp: Dp = 460.dp
) {
    val context = LocalContext.current
    when (block) {
        is RenderBlock.ImageBlock -> {
            val aspectModifier = if (block.intrinsicWidth > 0 && block.intrinsicHeight > 0) {
                val ratio = (block.intrinsicWidth.toFloat() / block.intrinsicHeight.toFloat())
                    .coerceIn(0.45f, 2.8f)
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxImageHeightDp)
                    .aspectRatio(ratio, matchHeightConstraintsFirst = false)
            } else {
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = maxImageHeightDp)
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = theme.surface,
                border = BorderStroke(1.dp, theme.divider),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTapImage(block) }
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(block.bytes ?: block.url)
                                .build(),
                            imageLoader = ImageLoaderFactory.getInstance(context),
                            contentDescription = block.caption.ifBlank { null },
                            contentScale = ContentScale.Fit,
                            modifier = aspectModifier
                        )
                        if (totalMediaCount > 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.56f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${block.mediaIndex + 1}/$totalMediaCount",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (block.caption.isNotBlank()) {
                        Text(
                            text = block.caption,
                            fontSize = 12.sp,
                            fontFamily = resolvedFont.fontFamily,
                            color = theme.secondary,
                            maxLines = if (maxImageHeightDp < 460.dp) 2 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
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
                isContinuationSlice = block.isContinuationSlice,
                highlightQuery = highlightQuery,
                entries = block.entries,
                precomputedTranslation = block.precomputedTranslation,
                prefs = prefs,
                translationMode = translationMode,
                theme = theme,
                fontSizeSp = fontSizeSp,
                lineHeightMult = lineHeightMult,
                resolvedFont = resolvedFont,
                fontWeight = fontWeight,
                justifyText = justifyText,
                firstLineIndentEm = firstLineIndentEm,
                bilingualStyleSpec = bilingualStyleSpec,
                onTap = onTapText
            )
        }
    }
}

internal fun findAnchorPageIndex(
    pages: List<ReaderPage>,
    anchorParagraphIndex: Int,
    anchorCharOffset: Int,
    anchorBlockIndex: Int = -1
): Int {
    if (pages.isEmpty()) return 0
    var bestIdx = -1
    pages.forEachIndexed { pageIdx, page ->
        for (block in page.blocks) {
            if (block is RenderBlock.TextBlock && block.paragraphIndex == anchorParagraphIndex) {
                if (block.sliceStartOffset <= anchorCharOffset) {
                    bestIdx = pageIdx
                } else if (bestIdx < 0) {
                    bestIdx = pageIdx
                }
            }
        }
    }
    if (bestIdx >= 0) return bestIdx
    if (anchorBlockIndex >= 0) {
        val byBlock = pages.indexOfLast { it.firstBlockIndex <= anchorBlockIndex }
        if (byBlock >= 0) return byBlock
    }
    val nextIdx = pages.indexOfFirst { it.firstParagraphIndex >= anchorParagraphIndex }
    return when {
        nextIdx < 0 -> pages.lastIndex
        nextIdx > 0 && pages[nextIdx].firstParagraphIndex > anchorParagraphIndex -> nextIdx - 1
        else -> nextIdx
    }
}

/**
 * 真像素级排版分页器：
 * 在真实视口/双页单栏宽度、字号、字体族、自定义字重、行距、首行缩进、四向页边距、对齐与双语译文样式下测量每段高度，
 * 当超长段落（含双语/仅译文）装不下当前页剩余空间时按精确行边界切分到下一页，做到零截断；
 * 同时为纯图页继承上一有效段落号并记录首块序号，保证重排时不跳回第一页。
 */
private fun paginateBlocksMeasured(
    blocks: List<RenderBlock>,
    textMeasurer: TextMeasurer,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    baseBodyStyle: TextStyle,
    translationMode: ReaderTranslationViewMode,
    blockGapPx: Int,
    perBlockExtraHeightPx: Int = 0,
    bilingualGapPx: Int = 0,
    maxImageHeightPx: Int = (viewportHeightPx * 0.56f).roundToInt(),
    firstLineIndentEm: Float = 0f,
    bilingualStyleSpec: BilingualStyleSpec = BilingualStyleSpec(),
    densityScale: Float = 1f
): List<ReaderPage> {
    if (blocks.isEmpty()) return emptyList()
    val strokeRatio = if (resolvedFont.isStaticFileFont) {
        ReaderFontManager.computeStaticFontStrokeRatio(fontWeight, resolvedFont.nativeWeight)
    } else {
        0f
    }
    // Thick synthetic strokes expand glyph edges slightly; reserve tiny horizontal margin to avoid overflow
    val widthSafetyFactor = if (strokeRatio > 0.02f) 0.985f else 1f
    val safeW = (viewportWidthPx * widthSafetyFactor).roundToInt().coerceAtLeast(110)
    val safeH = viewportHeightPx.coerceAtLeast(120)
    val constraints = Constraints(maxWidth = safeW)
    val transHorizInsetPx = (bilingualStyleSpec.horizontalInsetDp() * densityScale).roundToInt().coerceAtLeast(0)
    val transVertInsetPx = (bilingualStyleSpec.verticalInsetDp() * densityScale).roundToInt().coerceAtLeast(0)
    val bilingualConstraints = Constraints(maxWidth = (safeW - transHorizInsetPx).coerceAtLeast(90))

    val pages = ArrayList<ReaderPage>()
    var curBlocks = ArrayList<RenderBlock>()
    var usedHeightPx = 0
    var firstParaIdx = -1
    var firstBlockIdx = -1
    var lastSeenParaIdx = 0

    fun flushPage() {
        if (curBlocks.isNotEmpty()) {
            val resolvedPara = if (firstParaIdx >= 0) firstParaIdx else lastSeenParaIdx
            pages.add(
                ReaderPage(
                    blocks = curBlocks,
                    firstParagraphIndex = resolvedPara.coerceAtLeast(0),
                    firstBlockIndex = firstBlockIdx.coerceAtLeast(0)
                )
            )
            curBlocks = ArrayList()
            usedHeightPx = 0
            firstParaIdx = -1
            firstBlockIdx = -1
        }
    }

    fun appendSplitSlices(
        blockIdx: Int,
        sourceBlock: RenderBlock.TextBlock,
        fullText: String,
        firstSliceStyle: TextStyle,
        continuationStyle: TextStyle,
        measureConstraints: Constraints,
        extraVerticalInsetPx: Int,
        isTranslationSlice: Boolean,
        attachEntriesToFirstSlice: Boolean,
        suppressTranslationOnOriginal: Boolean,
        baseOffset: Int = 0
    ) {
        var remainingText = fullText
        var consumedChars = 0
        var isFirstSlice = true
        while (remainingText.isNotEmpty()) {
            val activeStyle = if (isFirstSlice) firstSliceStyle else continuationStyle
            val layout = textMeasurer.measure(
                text = AnnotatedString(remainingText),
                style = activeStyle,
                constraints = measureConstraints
            )
            val totalH = layout.size.height + extraVerticalInsetPx + perBlockExtraHeightPx
            val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
            if (usedHeightPx + gap + totalH <= safeH) {
                if (firstParaIdx < 0) firstParaIdx = sourceBlock.paragraphIndex
                if (firstBlockIdx < 0) firstBlockIdx = blockIdx
                val sliceBlock = when {
                    isTranslationSlice -> sourceBlock.copy(
                        text = "",
                        entries = emptyList(),
                        sliceStartOffset = baseOffset + consumedChars,
                        precomputedTranslation = remainingText,
                        isContinuationSlice = !isFirstSlice
                    )
                    isFirstSlice && remainingText == sourceBlock.text && !suppressTranslationOnOriginal -> sourceBlock
                    else -> sourceBlock.copy(
                        text = remainingText,
                        entries = if (isFirstSlice && attachEntriesToFirstSlice) sourceBlock.entries else emptyList(),
                        sliceStartOffset = baseOffset + consumedChars,
                        precomputedTranslation = if (suppressTranslationOnOriginal) "" else null,
                        isContinuationSlice = !isFirstSlice
                    )
                }
                curBlocks.add(sliceBlock)
                usedHeightPx += gap + totalH
                remainingText = ""
            } else {
                val availH = safeH - usedHeightPx - gap - extraVerticalInsetPx - perBlockExtraHeightPx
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
                val rawTail = remainingText.substring(splitOffset)
                val tail = rawTail.trimStart()
                val trimmedLead = rawTail.length - tail.length
                if (head.isNotEmpty()) {
                    if (firstParaIdx < 0) firstParaIdx = sourceBlock.paragraphIndex
                    if (firstBlockIdx < 0) firstBlockIdx = blockIdx
                    val sliceBlock = if (isTranslationSlice) {
                        sourceBlock.copy(
                            text = "",
                            entries = emptyList(),
                            sliceStartOffset = baseOffset + consumedChars,
                            precomputedTranslation = head,
                            isContinuationSlice = !isFirstSlice
                        )
                    } else {
                        sourceBlock.copy(
                            text = head,
                            entries = if (isFirstSlice && attachEntriesToFirstSlice) sourceBlock.entries else emptyList(),
                            sliceStartOffset = baseOffset + consumedChars,
                            precomputedTranslation = if (suppressTranslationOnOriginal) "" else null,
                            isContinuationSlice = !isFirstSlice
                        )
                    }
                    curBlocks.add(sliceBlock)
                }
                consumedChars += splitOffset + trimmedLead
                isFirstSlice = false
                flushPage()
                remainingText = tail
            }
        }
    }

    val clampedMaxImgH = maxImageHeightPx.coerceIn(96, (safeH * 0.72f).roundToInt().coerceAtLeast(96))

    blocks.forEachIndexed { blockIdx, block ->
        when (block) {
            is RenderBlock.ImageBlock -> {
                val baseImgH = if (block.intrinsicWidth > 0 && block.intrinsicHeight > 0) {
                    val ratio = (block.intrinsicWidth.toFloat() / block.intrinsicHeight.toFloat())
                        .coerceIn(0.45f, 2.8f)
                    (safeW.toFloat() / ratio).roundToInt().coerceIn(84, clampedMaxImgH)
                } else {
                    (safeH * 0.46f).roundToInt().coerceIn(100, clampedMaxImgH)
                }
                val captionH = if (block.caption.isNotBlank()) {
                    val capLayout = textMeasurer.measure(
                        text = AnnotatedString(block.caption),
                        style = baseBodyStyle.copy(fontSize = 12.sp, fontFamily = resolvedFont.fontFamily),
                        constraints = Constraints(maxWidth = (safeW - 24).coerceAtLeast(80))
                    )
                    capLayout.size.height.coerceAtMost(84) + 16
                } else 0
                val imgHeightPx = (baseImgH + captionH + 8).coerceAtMost(safeH)
                val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
                if (curBlocks.isNotEmpty() && usedHeightPx + gap + imgHeightPx > safeH) {
                    flushPage()
                }
                val placedGap = if (curBlocks.isEmpty()) 0 else blockGapPx
                if (firstBlockIdx < 0) firstBlockIdx = blockIdx
                curBlocks.add(block)
                usedHeightPx += placedGap + imgHeightPx
                if (usedHeightPx >= (safeH * 0.88f).roundToInt()) {
                    flushPage()
                }
            }
            is RenderBlock.TextBlock -> {
                lastSeenParaIdx = block.paragraphIndex
                val effSp = if (block.isHeading) {
                    fontSizeSp + when (block.headingLevel) {
                        1 -> 5f
                        2 -> 3f
                        else -> 1.5f
                    }
                } else fontSizeSp
                val effWeight = if (block.isHeading) {
                    (fontWeight + 150).coerceIn(
                        ReaderPreferences.MIN_FONT_WEIGHT,
                        ReaderPreferences.MAX_FONT_WEIGHT
                    )
                } else {
                    fontWeight.coerceIn(
                        ReaderPreferences.MIN_FONT_WEIGHT,
                        ReaderPreferences.MAX_FONT_WEIGHT
                    )
                }
                val baseIndent = computeParagraphTextIndent(
                    fontSizeSp = effSp,
                    firstLineIndentEm = firstLineIndentEm,
                    isHeading = block.isHeading,
                    isContinuationSlice = false
                )
                val styleCont = baseBodyStyle.copy(
                    fontSize = effSp.sp,
                    lineHeight = (effSp * lineHeightMult).sp,
                    fontWeight = FontWeight(effWeight),
                    fontFamily = resolvedFont.fontFamily,
                    textAlign = if (justifyText && !block.isHeading) TextAlign.Justify else TextAlign.Start,
                    textIndent = TextIndent.None
                )
                val styleFirst = styleCont.copy(textIndent = baseIndent)
                val normalizedOriginal = normalizeParagraphForIndent(
                    text = block.text,
                    firstLineIndentEm = firstLineIndentEm,
                    isHeading = block.isHeading,
                    isContinuationSlice = false
                )
                val readyTranslation = if (translationMode == ReaderTranslationViewMode.ORIGINAL || block.entries.isEmpty()) {
                    ""
                } else {
                    val states = block.entries.map { it.state.value }
                    val allShowing = states.isNotEmpty() &&
                        states.all { it is TranslationUiState.Success && it.showing }
                    if (allShowing) {
                        val rawTrans = states.joinToString(" ") { (it as TranslationUiState.Success).translated }.trim()
                        normalizeParagraphForIndent(
                            text = rawTrans,
                            firstLineIndentEm = firstLineIndentEm,
                            isHeading = block.isHeading,
                            isContinuationSlice = false
                        )
                    } else ""
                }

                when {
                    translationMode == ReaderTranslationViewMode.TRANSLATION_ONLY && readyTranslation.isNotEmpty() -> {
                        val transLayout = textMeasurer.measure(
                            text = AnnotatedString(readyTranslation),
                            style = styleFirst,
                            constraints = constraints
                        )
                        val totalH = transLayout.size.height + perBlockExtraHeightPx
                        if (totalH <= safeH) {
                            val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
                            if (curBlocks.isNotEmpty() && usedHeightPx + gap + totalH > safeH) {
                                flushPage()
                            }
                            val placedGap = if (curBlocks.isEmpty()) 0 else blockGapPx
                            if (firstParaIdx < 0) firstParaIdx = block.paragraphIndex
                            if (firstBlockIdx < 0) firstBlockIdx = blockIdx
                            curBlocks.add(block)
                            usedHeightPx += placedGap + totalH
                        } else {
                            appendSplitSlices(
                                blockIdx = blockIdx,
                                sourceBlock = block,
                                fullText = readyTranslation,
                                firstSliceStyle = styleFirst,
                                continuationStyle = styleCont,
                                measureConstraints = constraints,
                                extraVerticalInsetPx = 0,
                                isTranslationSlice = true,
                                attachEntriesToFirstSlice = false,
                                suppressTranslationOnOriginal = false
                            )
                        }
                    }
                    translationMode == ReaderTranslationViewMode.BILINGUAL && readyTranslation.isNotEmpty() -> {
                        val scaledTransSp = bilingualStyleSpec.effectiveFontSp(effSp)
                        val scaledTransLineSp = (effSp * lineHeightMult * bilingualStyleSpec.clampedFontScale)
                            .coerceAtLeast(scaledTransSp * 1.2f)
                        val transIndent = computeParagraphTextIndent(
                            fontSizeSp = scaledTransSp,
                            firstLineIndentEm = firstLineIndentEm,
                            isHeading = block.isHeading,
                            isContinuationSlice = false
                        )
                        val bilingualContStyle = styleCont.copy(
                            fontSize = scaledTransSp.sp,
                            lineHeight = scaledTransLineSp.sp,
                            fontStyle = if (bilingualStyleSpec.style == BilingualTranslationStyle.ITALIC) {
                                FontStyle.Italic
                            } else {
                                FontStyle.Normal
                            },
                            textIndent = TextIndent.None
                        )
                        val bilingualFirstStyle = bilingualContStyle.copy(textIndent = transIndent)

                        val origLayout = textMeasurer.measure(
                            text = AnnotatedString(normalizedOriginal),
                            style = styleFirst,
                            constraints = constraints
                        )
                        val transLayout = textMeasurer.measure(
                            text = AnnotatedString(readyTranslation),
                            style = bilingualFirstStyle,
                            constraints = bilingualConstraints
                        )
                        val totalH = origLayout.size.height + bilingualGapPx +
                            transLayout.size.height + transVertInsetPx + perBlockExtraHeightPx
                        if (totalH <= safeH) {
                            val gap = if (curBlocks.isEmpty()) 0 else blockGapPx
                            if (curBlocks.isNotEmpty() && usedHeightPx + gap + totalH > safeH) {
                                flushPage()
                            }
                            val placedGap = if (curBlocks.isEmpty()) 0 else blockGapPx
                            if (firstParaIdx < 0) firstParaIdx = block.paragraphIndex
                            if (firstBlockIdx < 0) firstBlockIdx = blockIdx
                            curBlocks.add(block)
                            usedHeightPx += placedGap + totalH
                        } else {
                            // Oversized bilingual paragraph: split original then translation cleanly so non-scrollable spread pages never clip
                            appendSplitSlices(
                                blockIdx = blockIdx,
                                sourceBlock = block,
                                fullText = normalizedOriginal,
                                firstSliceStyle = styleFirst,
                                continuationStyle = styleCont,
                                measureConstraints = constraints,
                                extraVerticalInsetPx = 0,
                                isTranslationSlice = false,
                                attachEntriesToFirstSlice = false,
                                suppressTranslationOnOriginal = true,
                                baseOffset = 0
                            )
                            appendSplitSlices(
                                blockIdx = blockIdx,
                                sourceBlock = block,
                                fullText = readyTranslation,
                                firstSliceStyle = bilingualFirstStyle,
                                continuationStyle = bilingualContStyle,
                                measureConstraints = bilingualConstraints,
                                extraVerticalInsetPx = transVertInsetPx,
                                isTranslationSlice = true,
                                attachEntriesToFirstSlice = false,
                                suppressTranslationOnOriginal = false,
                                baseOffset = normalizedOriginal.length
                            )
                        }
                    }
                    else -> {
                        appendSplitSlices(
                            blockIdx = blockIdx,
                            sourceBlock = block,
                            fullText = normalizedOriginal,
                            firstSliceStyle = styleFirst,
                            continuationStyle = styleCont,
                            measureConstraints = constraints,
                            extraVerticalInsetPx = 0,
                            isTranslationSlice = false,
                            attachEntriesToFirstSlice = true,
                            suppressTranslationOnOriginal = false
                        )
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
    isContinuationSlice: Boolean = false,
    highlightQuery: String,
    entries: List<TranslationEntry>,
    precomputedTranslation: String? = null,
    prefs: TranslationUiPrefs,
    translationMode: ReaderTranslationViewMode,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    firstLineIndentEm: Float = 0f,
    bilingualStyleSpec: BilingualStyleSpec = BilingualStyleSpec(),
    onTap: (() -> Unit)?
) {
    val highlightBg = theme.accent.copy(alpha = 0.36f)
    val displayParagraph = remember(paragraph, firstLineIndentEm, isHeading, isContinuationSlice) {
        normalizeParagraphForIndent(paragraph, firstLineIndentEm, isHeading, isContinuationSlice)
    }
    val annotated = remember(displayParagraph, highlightQuery, highlightBg) {
        highlightAnnotated(displayParagraph, highlightQuery, highlightBg)
    }

    val states = entries.map { it.state.collectAsStateWithLifecycle().value }
    val allSuccess = states.isNotEmpty() && states.all { it is TranslationUiState.Success }
    val anyLoading = states.any { it is TranslationUiState.Loading }
    val failure = states.filterIsInstance<TranslationUiState.Failed>().firstOrNull()
    val translationShowing = allSuccess && states.all { (it as TranslationUiState.Success).showing }
    val translatedText = remember(
        precomputedTranslation,
        allSuccess,
        translationShowing,
        states,
        firstLineIndentEm,
        isHeading,
        isContinuationSlice
    ) {
        val raw = when {
            precomputedTranslation != null -> precomputedTranslation
            allSuccess && translationShowing -> states.joinToString(" ") { (it as TranslationUiState.Success).translated }.trim()
            else -> ""
        }
        if (raw.isEmpty()) "" else normalizeParagraphForIndent(raw, firstLineIndentEm, isHeading, isContinuationSlice)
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
    val effectiveWeightValue = if (isHeading) {
        (fontWeight + 150).coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
    } else {
        fontWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
    }
    val textAlign = if (justifyText && !isHeading) TextAlign.Justify else TextAlign.Start
    val textIndent = computeParagraphTextIndent(
        fontSizeSp = effectiveSize.value,
        firstLineIndentEm = firstLineIndentEm,
        isHeading = isHeading,
        isContinuationSlice = isContinuationSlice
    )

    // 统一排版样式：原文与译文完全共享字号、字体族（含霞鹜文楷与自定义 TTF）、自定义字重、行距、首行缩进与对齐设置
    val primaryStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = effectiveSize,
        lineHeight = effectiveLineHeight,
        fontFamily = resolvedFont.fontFamily,
        fontWeight = FontWeight(effectiveWeightValue),
        textAlign = textAlign,
        textIndent = textIndent,
        color = theme.text
    )
    val bilingualTranslationStyle = primaryStyle.copy(
        color = if (theme.isDark) theme.text.copy(alpha = 0.82f) else theme.secondary
    )

    val showTranslation = translationMode != ReaderTranslationViewMode.ORIGINAL &&
        (precomputedTranslation != null || prefs.enabled || translationShowing || anyLoading || failure != null)
    val hideOriginalForTranslationOnly = (translationMode == ReaderTranslationViewMode.TRANSLATION_ONLY &&
        translatedText.isNotEmpty()) || displayParagraph.isEmpty()

    val containerModifier = if (onTap != null) {
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap
            )
    } else {
        Modifier.fillMaxWidth()
    }

    Column(modifier = containerModifier) {
        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!hideOriginalForTranslationOnly) {
                    WeightedReaderText(
                        text = annotated,
                        style = primaryStyle,
                        resolvedFont = resolvedFont,
                        targetWeight = effectiveWeightValue,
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
                            if (translationMode == ReaderTranslationViewMode.TRANSLATION_ONLY) {
                                WeightedReaderText(
                                    text = annotatedTranslated,
                                    style = primaryStyle,
                                    resolvedFont = resolvedFont,
                                    targetWeight = effectiveWeightValue,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                BilingualStyledTranslationText(
                                    annotatedText = annotatedTranslated,
                                    baseStyle = primaryStyle,
                                    resolvedFont = resolvedFont,
                                    targetWeight = effectiveWeightValue,
                                    theme = theme,
                                    spec = bilingualStyleSpec,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        failure != null -> {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = com.furay.app.translate.ui.translationErrorText(failure),
                                fontSize = 11.sp,
                                fontFamily = resolvedFont.fontFamily,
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
    val appCtx = context.applicationContext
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
            val uri = appCtx.contentResolver.insert(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            ) ?: return@withContext null
            appCtx.contentResolver.openOutputStream(uri)?.use { os ->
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
                appCtx, arrayOf(java.io.File(dir, name).absolutePath),
                arrayOf("text/plain"), null
            )
        }
        name
    } catch (_: Exception) {
        null
    }
}
