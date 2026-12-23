package com.furflix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.furflix.app.R
import com.furflix.app.data.local.ReaderFontItem
import com.furflix.app.data.local.ReaderFontManager
import com.furflix.app.data.local.ReaderPreferences
import com.furflix.app.translate.data.TranslationUiPrefs
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Six Apple Books-aligned reading themes (Original / Quiet / Paper / Bold / Calm / Focus).
 */
internal enum class AppleBooksTheme(
    val bg: Color,
    val surface: Color,
    val sheetBg: Color,
    val pillBg: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val accent: Color,
    val isDark: Boolean,
    val labelRes: Int,
    val defaultBoldBoost: Boolean = false
) {
    ORIGINAL(
        bg = Color(0xFFFFFFFF),
        surface = Color(0xFFF5F5F7),
        sheetBg = Color(0xFFFAFAFC),
        pillBg = Color(0xF2F5F5F7),
        text = Color(0xFF1C1C1E),
        secondary = Color(0xFF6E6E73),
        divider = Color(0xFFE5E5EA),
        accent = Color(0xFF007AFF),
        isDark = false,
        labelRes = R.string.doc_theme_original
    ),
    QUIET(
        bg = Color(0xFF2C2C2E),
        surface = Color(0xFF222224),
        sheetBg = Color(0xFF242426),
        pillBg = Color(0xF0202022),
        text = Color(0xFFE5E5EA),
        secondary = Color(0xFF98989D),
        divider = Color(0xFF3A3A3C),
        accent = Color(0xFF64D2FF),
        isDark = true,
        labelRes = R.string.doc_theme_quiet
    ),
    PAPER(
        bg = Color(0xFFF6EFE2),
        surface = Color(0xFFECE2CE),
        sheetBg = Color(0xFFF3EBDC),
        pillBg = Color(0xF2ECE2CE),
        text = Color(0xFF332A20),
        secondary = Color(0xFF7B6B58),
        divider = Color(0xFFDCD0B8),
        accent = Color(0xFFA66324),
        isDark = false,
        labelRes = R.string.doc_theme_paper
    ),
    BOLD(
        bg = Color(0xFFFDFDFB),
        surface = Color(0xFFF1F1ED),
        sheetBg = Color(0xFFFAF9F6),
        pillBg = Color(0xF4F1F1ED),
        text = Color(0xFF000000),
        secondary = Color(0xFF48484A),
        divider = Color(0xFFD6D6D2),
        accent = Color(0xFF1C1C1E),
        isDark = false,
        labelRes = R.string.doc_theme_bold,
        defaultBoldBoost = true
    ),
    CALM(
        bg = Color(0xFFE7E2D8),
        surface = Color(0xFFDBD5C9),
        sheetBg = Color(0xFFE3DDD2),
        pillBg = Color(0xF2DBD5C9),
        text = Color(0xFF2E2A24),
        secondary = Color(0xFF6B645A),
        divider = Color(0xFFC8C0B2),
        accent = Color(0xFF7C5936),
        isDark = false,
        labelRes = R.string.doc_theme_calm
    ),
    FOCUS(
        bg = Color(0xFF000000),
        surface = Color(0xFF141416),
        sheetBg = Color(0xFF17171A),
        pillBg = Color(0xEB18181B),
        text = Color(0xFFE4E4E8),
        secondary = Color(0xFF8E8E93),
        divider = Color(0xFF28282D),
        accent = Color(0xFF0A84FF),
        isDark = true,
        labelRes = R.string.doc_theme_focus
    );

    companion object {
        fun fromStored(name: String): AppleBooksTheme = when (name) {
            "NIGHT" -> FOCUS
            "TWILIGHT" -> QUIET
            "SEPIA" -> PAPER
            "DAY" -> ORIGINAL
            else -> entries.firstOrNull { it.name == name } ?: FOCUS
        }
    }
}

/** Reader layout & reading modes (Single, Double-Page Spread, Scroll, Paragraph Focus, Fast Read). */
internal enum class ReaderLayoutMode(val labelRes: Int, val icon: ImageVector) {
    PAGED(R.string.doc_mode_single, Icons.AutoMirrored.Filled.MenuBook),
    DOUBLE_PAGE(R.string.doc_mode_double, Icons.Default.AutoStories),
    SCROLL(R.string.doc_mode_scroll, Icons.Default.ViewStream),
    PARAGRAPH(R.string.doc_mode_paragraph, Icons.Default.CenterFocusStrong),
    FAST_READ(R.string.doc_mode_fast_read, Icons.Default.Bolt);

    companion object {
        fun fromStored(name: String): ReaderLayoutMode =
            entries.firstOrNull { it.name == name } ?: PAGED
    }
}

/** Reader-local translation display selector (Original / Bilingual / Translation-Only). */
internal enum class ReaderTranslationViewMode(val labelRes: Int) {
    ORIGINAL(R.string.doc_trans_original_only),
    BILINGUAL(R.string.doc_trans_bilingual),
    TRANSLATION_ONLY(R.string.doc_trans_only);

    companion object {
        fun fromStored(name: String): ReaderTranslationViewMode =
            entries.firstOrNull { it.name == name } ?: BILINGUAL
    }
}

internal enum class FastReadSubStyle(val labelRes: Int) {
    RSVP(R.string.doc_fast_read_rsvp),
    BIONIC(R.string.doc_fast_read_bionic);

    companion object {
        fun fromStored(name: String): FastReadSubStyle =
            entries.firstOrNull { it.name == name } ?: RSVP
    }
}

/** 文档渲染单元：绑定文本块与翻译条目，或图片块。 */
internal sealed class RenderBlock {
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

internal data class ReaderPage(
    val blocks: List<RenderBlock>,
    val firstParagraphIndex: Int
)

/**
 * Resolves the effective display text of a [RenderBlock.TextBlock] taking active translation
 * entries and [ReaderTranslationViewMode] into account.
 */
internal fun resolveEffectiveParagraphText(
    block: RenderBlock.TextBlock,
    viewMode: ReaderTranslationViewMode
): String {
    if (viewMode == ReaderTranslationViewMode.ORIGINAL || block.entries.isEmpty()) {
        return block.text
    }
    val states = block.entries.map { it.state.value }
    val allSuccess = states.isNotEmpty() && states.all { it is TranslationUiState.Success }
    if (!allSuccess) return block.text
    val translated = states.joinToString(" ") { (it as TranslationUiState.Success).translated }.trim()
    if (translated.isEmpty()) return block.text
    return when (viewMode) {
        ReaderTranslationViewMode.TRANSLATION_ONLY -> translated
        ReaderTranslationViewMode.BILINGUAL -> "${block.text}\n$translated"
        ReaderTranslationViewMode.ORIGINAL -> block.text
    }
}

/**
 * Apple Books-style **Double-Page Spread** view: renders left and right pages side-by-side
 * with a subtle central book-spine crease shadow, balanced running headers, and bottom outer page numbers.
 */
@Composable
internal fun DoublePageSpreadView(
    leftPage: ReaderPage?,
    rightPage: ReaderPage?,
    leftPageNumber: Int,
    rightPageNumber: Int?,
    totalPages: Int,
    bookTitle: String,
    chapterSubtitle: String?,
    highlightQuery: String,
    prefs: TranslationUiPrefs,
    translationMode: ReaderTranslationViewMode,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    justifyText: Boolean,
    outerMarginDp: Dp,
    onTapText: () -> Unit,
    onTapImage: (RenderBlock.ImageBlock) -> Unit
) {
    val spineDark = if (theme.isDark) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.11f)
    val spineMid = if (theme.isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.35f)
    val effectiveOuter = outerMarginDp.coerceIn(10.dp, 26.dp)
    val innerGutter = 12.dp

    Row(modifier = Modifier.fillMaxSize()) {
        // Left book page
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = effectiveOuter, end = innerGutter, top = 10.dp, bottom = 10.dp)
        ) {
            Text(
                text = bookTitle,
                fontSize = 10.5.sp,
                color = theme.secondary.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                leftPage?.blocks?.forEach { block ->
                    RenderDocumentBlockItem(
                        block = block,
                        highlightQuery = highlightQuery,
                        prefs = prefs,
                        translationMode = translationMode,
                        theme = theme,
                        fontSizeSp = fontSizeSp,
                        lineHeightMult = lineHeightMult,
                        fontFamily = fontFamily,
                        boldText = boldText,
                        justifyText = justifyText,
                        onTapText = onTapText,
                        onTapImage = onTapImage
                    )
                }
            }
            Text(
                text = "$leftPageNumber",
                fontSize = 10.5.sp,
                color = theme.secondary.copy(alpha = 0.78f),
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        // Book-spine central crease shadow
        Box(
            modifier = Modifier
                .width(12.dp)
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color.Transparent,
                        0.42f to spineDark,
                        0.50f to theme.divider.copy(alpha = 0.65f),
                        0.58f to spineMid,
                        1.0f to Color.Transparent
                    )
                )
        )

        // Right book page
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = innerGutter, end = effectiveOuter, top = 10.dp, bottom = 10.dp)
        ) {
            Text(
                text = chapterSubtitle.orEmpty().ifBlank { bookTitle },
                fontSize = 10.5.sp,
                color = theme.secondary.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rightPage?.blocks?.forEach { block ->
                    RenderDocumentBlockItem(
                        block = block,
                        highlightQuery = highlightQuery,
                        prefs = prefs,
                        translationMode = translationMode,
                        theme = theme,
                        fontSizeSp = fontSizeSp,
                        lineHeightMult = lineHeightMult,
                        fontFamily = fontFamily,
                        boldText = boldText,
                        justifyText = justifyText,
                        onTapText = onTapText,
                        onTapImage = onTapImage
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End
            ) {
                if (rightPageNumber != null) {
                    val pct = ((rightPageNumber.toFloat() / totalPages.coerceAtLeast(1)) * 100f).roundToInt()
                    Text(
                        text = "$rightPageNumber · $pct%",
                        fontSize = 10.5.sp,
                        color = theme.secondary.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}

/**
 * Apple Books **Paragraph Focus Mode (段落模式)**:
 * Spotlights one active paragraph at full crisp contrast while softly dimming surrounding paragraphs
 * so eyes lock onto a single thought at a time. Supports tap-to-focus, smooth centering, and
 * prev/next paragraph stepping + instant single-paragraph translation.
 */
@Composable
internal fun AppleBooksParagraphModeView(
    renderBlocks: List<RenderBlock>,
    initialParagraphIndex: Int,
    highlightQuery: String,
    prefs: TranslationUiPrefs,
    translationMode: ReaderTranslationViewMode,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    justifyText: Boolean,
    horizontalMarginDp: Dp,
    onFocusedParagraphChanged: (Int) -> Unit,
    onToggleControls: () -> Unit,
    onTapImage: (RenderBlock.ImageBlock) -> Unit
) {
    val textRenderIndices = remember(renderBlocks) {
        renderBlocks.mapIndexedNotNull { idx, b -> if (b is RenderBlock.TextBlock) idx else null }
    }
    var focusedPos by rememberSaveable(renderBlocks.size) {
        val initialPos = textRenderIndices.indexOfFirst { rIdx ->
            (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.paragraphIndex == initialParagraphIndex
        }.coerceAtLeast(0)
        mutableIntStateOf(initialPos)
    }
    val safeFocusedPos = focusedPos.coerceIn(0, (textRenderIndices.size - 1).coerceAtLeast(0))
    val focusedRenderIdx = textRenderIndices.getOrNull(safeFocusedPos) ?: 0
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(safeFocusedPos, textRenderIndices.size) {
        if (textRenderIndices.isEmpty()) return@LaunchedEffect
        val rIdx = textRenderIndices[safeFocusedPos]
        (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.let {
            onFocusedParagraphChanged(it.paragraphIndex)
        }
        runCatching {
            val viewportH = listState.layoutInfo.viewportSize.height
            val centerOffset = if (viewportH > 0) -(viewportH / 4) else -140
            listState.animateScrollToItem(index = rIdx, scrollOffset = centerOffset)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalMarginDp,
                end = horizontalMarginDp,
                top = 36.dp,
                bottom = 116.dp
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            itemsIndexed(renderBlocks, key = { idx, _ -> "para_mode_$idx" }) { idx, block ->
                val isFocused = idx == focusedRenderIdx
                val targetAlpha = when {
                    block is RenderBlock.ImageBlock -> if (kotlin.math.abs(idx - focusedRenderIdx) <= 1) 1f else 0.35f
                    isFocused -> 1f
                    else -> 0.22f
                }
                val animatedAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(240),
                    label = "paraFocusAlpha"
                )
                val cardBg by animateColorAsState(
                    targetValue = if (isFocused && block is RenderBlock.TextBlock) {
                        theme.accent.copy(alpha = if (theme.isDark) 0.11f else 0.07f)
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(240),
                    label = "paraFocusBg"
                )

                val textPos = if (block is RenderBlock.TextBlock) textRenderIndices.indexOf(idx) else -1
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cardBg)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (textPos >= 0) {
                                if (textPos == safeFocusedPos) {
                                    onToggleControls()
                                } else {
                                    focusedPos = textPos
                                }
                            } else {
                                onToggleControls()
                            }
                        }
                        .padding(
                            horizontal = if (isFocused && block is RenderBlock.TextBlock) 14.dp else 4.dp,
                            vertical = if (isFocused && block is RenderBlock.TextBlock) 12.dp else 4.dp
                        )
                        .alpha(animatedAlpha),
                    verticalAlignment = Alignment.Top
                ) {
                    if (isFocused && block is RenderBlock.TextBlock) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp, end = 10.dp)
                                .width(3.dp)
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(theme.accent)
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        RenderDocumentBlockItem(
                            block = block,
                            highlightQuery = highlightQuery,
                            prefs = prefs,
                            translationMode = translationMode,
                            theme = theme,
                            fontSizeSp = if (isFocused) fontSizeSp + 0.5f else fontSizeSp,
                            lineHeightMult = lineHeightMult,
                            fontFamily = fontFamily,
                            boldText = boldText,
                            justifyText = justifyText,
                            onTapText = {
                                if (textPos >= 0 && textPos != safeFocusedPos) {
                                    focusedPos = textPos
                                } else {
                                    onToggleControls()
                                }
                            },
                            onTapImage = onTapImage
                        )
                    }
                }
            }
        }

        // Apple Books floating paragraph stepper pill
        if (textRenderIndices.isNotEmpty()) {
            val activeBlock = renderBlocks.getOrNull(focusedRenderIdx) as? RenderBlock.TextBlock
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = theme.pillBg,
                border = BorderStroke(0.75.dp, theme.divider),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = { if (safeFocusedPos > 0) focusedPos = safeFocusedPos - 1 },
                        enabled = safeFocusedPos > 0,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.doc_paragraph_prev),
                            tint = if (safeFocusedPos > 0) theme.text else theme.secondary.copy(alpha = 0.35f)
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.doc_paragraph_counter,
                            safeFocusedPos + 1,
                            textRenderIndices.size
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.text,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    IconButton(
                        onClick = {
                            if (safeFocusedPos < textRenderIndices.lastIndex) focusedPos = safeFocusedPos + 1
                        },
                        enabled = safeFocusedPos < textRenderIndices.lastIndex,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.doc_paragraph_next),
                            tint = if (safeFocusedPos < textRenderIndices.lastIndex) theme.text else theme.secondary.copy(alpha = 0.35f)
                        )
                    }
                    if (activeBlock != null && activeBlock.entries.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(theme.divider)
                        )
                        IconButton(
                            onClick = {
                                activeBlock.entries.forEach { it.translate() }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.Translate,
                                contentDescription = stringResource(R.string.cd_translate),
                                tint = theme.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Apple Books-inspired **Fast Read Mode (快读模式)**:
 * - **Spotlight RSVP**: Center-aligned ORP pivot highlight with top/bottom optical fixation guides,
 *   punctuation-aware pacing, live sentence rewind/forward, WPM control (120–800), and live context preview.
 * - **Guided Bionic Pacer**: Flowing paragraph text with bolded lead fixation anchors + smooth
 *   word-by-word highlight pacer gliding at the configured WPM.
 */
@Composable
internal fun AppleBooksFastReadModeView(
    textBlocks: List<RenderBlock.TextBlock>,
    translationMode: ReaderTranslationViewMode,
    translationEpoch: Int,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    boldText: Boolean,
    wpm: Int,
    subStyle: FastReadSubStyle,
    onWpmChange: (Int) -> Unit,
    onSubStyleChange: (FastReadSubStyle) -> Unit,
    onToggleControls: () -> Unit
) {
    // Collect active translation states so Fast Read immediately reflects translated content
    val effectiveParagraphs = remember(textBlocks, translationMode, translationEpoch) {
        textBlocks.map { resolveEffectiveParagraphText(it, translationMode) }
    }
    val tokens = remember(effectiveParagraphs) {
        DocumentFastReadEngine.tokenizeParagraphs(effectiveParagraphs)
    }

    var tokenIndex by rememberSaveable(effectiveParagraphs.size) { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }

    val safeIndex = tokenIndex.coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
    val currentToken = tokens.getOrNull(safeIndex)

    LaunchedEffect(isPlaying, safeIndex, wpm, tokens) {
        if (!isPlaying || tokens.isEmpty()) return@LaunchedEffect
        val tok = tokens.getOrNull(safeIndex) ?: run {
            isPlaying = false
            return@LaunchedEffect
        }
        val waitMs = DocumentFastReadEngine.delayMsForToken(tok, wpm)
        delay(waitMs)
        if (safeIndex < tokens.lastIndex) {
            tokenIndex = safeIndex + 1
        } else {
            isPlaying = false
        }
    }

    val remainingSeconds = remember(tokens, safeIndex, wpm) {
        DocumentFastReadEngine.estimateRemainingSeconds(tokens, safeIndex, wpm)
    }
    val progress = if (tokens.size <= 1) 1f else safeIndex.toFloat() / tokens.lastIndex.toFloat()
    val orpAccent = Color(0xFFFF3B30)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Sub-mode pill switcher: Spotlight RSVP vs Guided Bionic Pacer
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = theme.surface,
            border = BorderStroke(0.75.dp, theme.divider)
        ) {
            Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FastReadSubStyle.entries.forEach { st ->
                    val active = st == subStyle
                    Surface(
                        onClick = { onSubStyleChange(st) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) theme.accent else Color.Transparent
                    ) {
                        Text(
                            text = stringResource(st.labelRes),
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) Color.White else theme.secondary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Main focal reading stage
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { isPlaying = !isPlaying },
                        onDoubleTap = { onToggleControls() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (currentToken == null) {
                Text(
                    text = "—",
                    color = theme.secondary,
                    fontSize = 24.sp,
                    fontFamily = fontFamily
                )
            } else if (subStyle == FastReadSubStyle.RSVP) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Optical fixation guide bar (top)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .width(2.dp)
                                .height(12.dp)
                                .background(orpAccent.copy(alpha = 0.8f))
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                    }

                    Spacer(Modifier.height(26.dp))

                    // Center RSVP word with ORP pivot letter accented
                    val word = currentToken.text
                    val pivot = currentToken.orpIndex.coerceIn(0, word.lastIndex)
                    val annotatedWord = remember(word, pivot, theme.text, orpAccent) {
                        buildAnnotatedString {
                            if (pivot > 0) append(word.substring(0, pivot))
                            pushStyle(SpanStyle(color = orpAccent, fontWeight = FontWeight.Bold))
                            append(word[pivot])
                            pop()
                            if (pivot + 1 < word.length) append(word.substring(pivot + 1))
                        }
                    }
                    Text(
                        text = annotatedWord,
                        fontSize = (fontSizeSp * 1.95f).coerceIn(28f, 52f).sp,
                        fontFamily = fontFamily,
                        fontWeight = if (boldText || theme.defaultBoldBoost) FontWeight.Bold else FontWeight.Medium,
                        color = theme.text,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    Spacer(Modifier.height(26.dp))

                    // Optical fixation guide bar (bottom)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .width(2.dp)
                                .height(12.dp)
                                .background(orpAccent.copy(alpha = 0.8f))
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                    }

                    Spacer(Modifier.height(24.dp))

                    // Subtle context paragraph strip showing current token position
                    val activePara = effectiveParagraphs.getOrNull(currentToken.paragraphIndex).orEmpty()
                    if (activePara.isNotEmpty()) {
                        val contextAnnotated = remember(activePara, currentToken, theme.accent, theme.text, theme.secondary) {
                            buildAnnotatedString {
                                val s = currentToken.startOffsetInParagraph.coerceIn(0, activePara.length)
                                val e = currentToken.endOffsetInParagraph.coerceIn(s, activePara.length)
                                pushStyle(SpanStyle(color = theme.secondary.copy(alpha = 0.65f)))
                                append(activePara.substring(0, s))
                                pop()
                                pushStyle(
                                    SpanStyle(
                                        color = theme.text,
                                        fontWeight = FontWeight.Bold,
                                        background = theme.accent.copy(alpha = 0.22f)
                                    )
                                )
                                append(activePara.substring(s, e))
                                pop()
                                pushStyle(SpanStyle(color = theme.secondary.copy(alpha = 0.45f)))
                                append(activePara.substring(e))
                                pop()
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = theme.surface.copy(alpha = 0.72f),
                            border = BorderStroke(0.75.dp, theme.divider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = contextAnnotated,
                                fontSize = (fontSizeSp * 0.82f).coerceIn(13f, 18f).sp,
                                lineHeight = (fontSizeSp * 0.82f * 1.55f).sp,
                                fontFamily = fontFamily,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            } else {
                // Guided Bionic Pacer: renders full active paragraph with Bionic anchors + gliding highlight
                val activePara = effectiveParagraphs.getOrNull(currentToken.paragraphIndex).orEmpty()
                val paraTokens = remember(tokens, currentToken.paragraphIndex) {
                    tokens.filter { it.paragraphIndex == currentToken.paragraphIndex }
                }
                val bionicAnnotated = remember(activePara, paraTokens, currentToken, theme.text, theme.accent) {
                    buildAnnotatedString {
                        var cursor = 0
                        for (tok in paraTokens) {
                            val s = tok.startOffsetInParagraph.coerceIn(cursor, activePara.length)
                            val e = tok.endOffsetInParagraph.coerceIn(s, activePara.length)
                            if (s > cursor) {
                                append(activePara.substring(cursor, s))
                            }
                            val chunk = activePara.substring(s, e)
                            val isCurrent = tok === currentToken ||
                                (tok.startOffsetInParagraph == currentToken.startOffsetInParagraph &&
                                    tok.endOffsetInParagraph == currentToken.endOffsetInParagraph)
                            val leadLen = DocumentFastReadEngine.bionicLeadLength(chunk).coerceIn(0, chunk.length)
                            val bg = if (isCurrent) theme.accent.copy(alpha = 0.26f) else Color.Transparent
                            val baseAlpha = when {
                                isCurrent -> 1f
                                tok.startOffsetInParagraph < currentToken.startOffsetInParagraph -> 0.56f
                                else -> 0.88f
                            }
                            if (leadLen > 0) {
                                pushStyle(
                                    SpanStyle(
                                        color = theme.text.copy(alpha = baseAlpha),
                                        fontWeight = FontWeight.Bold,
                                        background = bg
                                    )
                                )
                                append(chunk.substring(0, leadLen))
                                pop()
                            }
                            if (leadLen < chunk.length) {
                                pushStyle(
                                    SpanStyle(
                                        color = theme.text.copy(alpha = baseAlpha * 0.82f),
                                        fontWeight = FontWeight.Normal,
                                        background = bg
                                    )
                                )
                                append(chunk.substring(leadLen))
                                pop()
                            }
                            cursor = e
                        }
                        if (cursor < activePara.length) {
                            append(activePara.substring(cursor))
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = bionicAnnotated,
                        fontSize = (fontSizeSp + 1f).sp,
                        lineHeight = ((fontSizeSp + 1f) * lineHeightMult).sp,
                        fontFamily = fontFamily
                    )
                }
            }
        }

        // Progress bar + remaining time
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${(progress * 100f).roundToInt()}% · ${safeIndex + 1}/${tokens.size.coerceAtLeast(1)}",
                    fontSize = 11.5.sp,
                    color = theme.secondary
                )
                Text(
                    text = if (remainingSeconds >= 60) {
                        stringResource(R.string.doc_fast_read_remaining_min, (remainingSeconds + 30) / 60)
                    } else {
                        stringResource(R.string.doc_fast_read_remaining_sec, remainingSeconds)
                    },
                    fontSize = 11.5.sp,
                    color = theme.secondary
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                color = theme.accent,
                trackColor = theme.divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
            )

            // Playback controls: Restart / Prev Sentence / Play-Pause / Next Sentence
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        isPlaying = false
                        tokenIndex = 0
                    }
                ) {
                    Icon(
                        Icons.Default.Replay,
                        contentDescription = stringResource(R.string.doc_fast_read_reset),
                        tint = theme.secondary
                    )
                }
                IconButton(
                    onClick = {
                        tokenIndex = DocumentFastReadEngine.findSentenceJumpIndex(tokens, safeIndex, forward = false)
                    }
                ) {
                    Icon(
                        Icons.Default.FastRewind,
                        contentDescription = stringResource(R.string.doc_fast_read_prev_sentence),
                        tint = theme.text
                    )
                }
                Surface(
                    onClick = {
                        if (safeIndex >= tokens.lastIndex && !isPlaying) tokenIndex = 0
                        isPlaying = !isPlaying
                    },
                    shape = CircleShape,
                    color = theme.accent,
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.doc_fast_read_pause else R.string.doc_fast_read_play
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        tokenIndex = DocumentFastReadEngine.findSentenceJumpIndex(tokens, safeIndex, forward = true)
                    }
                ) {
                    Icon(
                        Icons.Default.FastForward,
                        contentDescription = stringResource(R.string.doc_fast_read_next_sentence),
                        tint = theme.text
                    )
                }
                // WPM readout badge
                Text(
                    text = stringResource(R.string.doc_fast_read_wpm_unit, wpm),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.accent
                )
            }

            // Speed slider + quick presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Slider(
                    value = wpm.toFloat(),
                    onValueChange = { onWpmChange((it / 10f).roundToInt() * 10) },
                    valueRange = 120f..800f,
                    colors = SliderDefaults.colors(
                        thumbColor = theme.accent,
                        activeTrackColor = theme.accent,
                        inactiveTrackColor = theme.divider
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(220, 320, 450, 600).forEach { preset ->
                    val selected = kotlin.math.abs(wpm - preset) <= 15
                    Surface(
                        onClick = { onWpmChange(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.25.dp else 0.75.dp,
                            color = if (selected) theme.accent else theme.divider
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "$preset",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) theme.accent else theme.secondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Authentic **Apple Books `Aa` Themes & Settings Bottom Sheet**:
 * - Font size `A-` / `A+` capsule + Bold text toggle
 * - 6 Apple Books Theme Cards (`Aa` previews with real background/ink)
 * - Reading Mode selector (Single / Double Page / Scroll / Paragraph / Fast Read)
 * - Reader-level Translation Display switcher (Original / Bilingual / Translation Only)
 * - Font Family picker (Bundled LXGW WenKai Medium + System Serif/Sans/Mono + Custom `.ttf`/`.otf` import & remove)
 * - Line Spacing, Margins, and Alignment controls
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AppleBooksAppearanceSheet(
    readerPrefs: ReaderPreferences,
    theme: AppleBooksTheme,
    customFonts: List<ReaderFontItem>,
    onUpdatePrefs: (ReaderPreferences) -> Unit,
    onImportCustomFont: () -> Unit,
    onDeleteCustomFont: (String) -> Unit,
    onOpenTranslationSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activeLayout = ReaderLayoutMode.fromStored(readerPrefs.layoutModeName)
    val activeTransMode = ReaderTranslationViewMode.fromStored(readerPrefs.translationViewMode)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = theme.sheetBg,
        contentColor = theme.text,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Sheet Title Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.doc_themes_and_settings),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = theme.text
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = theme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 1) Apple Books Font Size A- / A+ Capsule + Bold Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable {
                                    onUpdatePrefs(
                                        readerPrefs.copy(fontSizeSp = (readerPrefs.fontSizeSp - 1f).coerceAtLeast(13f))
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (readerPrefs.fontSizeSp > 13f) theme.text else theme.secondary.copy(alpha = 0.4f)
                            )
                        }
                        Box(modifier = Modifier.width(1.dp).height(22.dp).background(theme.divider))
                        Text(
                            text = "${readerPrefs.fontSizeSp.roundToInt()}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.secondary,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        Box(modifier = Modifier.width(1.dp).height(22.dp).background(theme.divider))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable {
                                    onUpdatePrefs(
                                        readerPrefs.copy(fontSizeSp = (readerPrefs.fontSizeSp + 1f).coerceAtMost(30f))
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (readerPrefs.fontSizeSp < 30f) theme.text else theme.secondary.copy(alpha = 0.4f)
                            )
                        }
                    }
                }

                // Bold Text toggle pill
                Surface(
                    onClick = { onUpdatePrefs(readerPrefs.copy(boldText = !readerPrefs.boldText)) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (readerPrefs.boldText) theme.accent.copy(alpha = 0.16f) else theme.surface,
                    border = BorderStroke(
                        width = if (readerPrefs.boldText) 1.5.dp else 0.75.dp,
                        color = if (readerPrefs.boldText) theme.accent else theme.divider
                    ),
                    modifier = Modifier.height(46.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    ) {
                        Icon(
                            Icons.Default.FormatBold,
                            contentDescription = stringResource(R.string.doc_bold_text),
                            tint = if (readerPrefs.boldText) theme.accent else theme.text,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.doc_bold_text),
                            fontSize = 13.sp,
                            fontWeight = if (readerPrefs.boldText) FontWeight.Bold else FontWeight.Medium,
                            color = if (readerPrefs.boldText) theme.accent else theme.text
                        )
                    }
                }
            }

            // 2) Apple Books 6 Theme Cards (2 rows × 3 cards with real "Aa" previews)
            val themeRows = remember { AppleBooksTheme.entries.chunked(3) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                themeRows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { t ->
                            val selected = t == theme
                            Surface(
                                onClick = { onUpdatePrefs(readerPrefs.copy(themeName = t.name)) },
                                shape = RoundedCornerShape(16.dp),
                                color = t.bg,
                                border = BorderStroke(
                                    width = if (selected) 2.2.dp else 1.dp,
                                    color = if (selected) theme.accent else t.divider
                                ),
                                shadowElevation = if (selected) 3.dp else 0.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp)
                                ) {
                                    Text(
                                        text = "Aa",
                                        fontSize = 20.sp,
                                        fontWeight = if (t.defaultBoldBoost) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = t.text
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(t.labelRes),
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = t.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3) Reading Modes (Single / Double / Scroll / Paragraph / Fast Read)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.doc_reading_mode),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.secondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReaderLayoutMode.entries.forEach { mode ->
                        val selected = mode == activeLayout
                        Surface(
                            onClick = { onUpdatePrefs(readerPrefs.copy(layoutModeName = mode.name)) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.surface,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) theme.accent else theme.divider
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 2.dp)
                            ) {
                                Icon(
                                    imageVector = mode.icon,
                                    contentDescription = stringResource(mode.labelRes),
                                    tint = if (selected) theme.accent else theme.text,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = stringResource(mode.labelRes),
                                    fontSize = 10.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) theme.accent else theme.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 4) Translation Display Switcher (Original / Bilingual / Translation Only)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.doc_translation_display),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.secondary
                    )
                    Text(
                        text = stringResource(R.string.document_translation_service),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenTranslationSettings)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReaderTranslationViewMode.entries.forEach { tMode ->
                        val selected = tMode == activeTransMode
                        Surface(
                            onClick = { onUpdatePrefs(readerPrefs.copy(translationViewMode = tMode.name)) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.surface,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) theme.accent else theme.divider
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(tMode.labelRes),
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) theme.accent else theme.text,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }
            }

            // 5) Fonts (Bundled LXGW WenKai Medium + System + Custom TTF Import)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.doc_font_family),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.secondary
                    )
                    Surface(
                        onClick = onImportCustomFont,
                        shape = RoundedCornerShape(999.dp),
                        color = theme.accent.copy(alpha = 0.14f),
                        border = BorderStroke(0.75.dp, theme.accent.copy(alpha = 0.45f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = theme.accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.doc_font_import),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.accent
                            )
                        }
                    }
                }
                val builtinFonts = listOf(
                    ReaderFontItem(ReaderFontManager.FONT_LXGW_WENKAI, stringResource(R.string.doc_font_lxgw)),
                    ReaderFontItem(ReaderFontManager.FONT_SERIF, stringResource(R.string.doc_font_serif)),
                    ReaderFontItem(ReaderFontManager.FONT_SANS, stringResource(R.string.doc_font_sans)),
                    ReaderFontItem(ReaderFontManager.FONT_MONO, stringResource(R.string.doc_font_mono))
                )
                val allFonts = builtinFonts + customFonts
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    allFonts.forEach { fontItem ->
                        val selected = readerPrefs.fontId == fontItem.id
                        val previewFamily = remember(fontItem.id) {
                            ReaderFontManager.resolveFontFamily(context, fontItem.id)
                        }
                        Surface(
                            onClick = { onUpdatePrefs(readerPrefs.copy(fontId = fontItem.id)) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.surface,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) theme.accent else theme.divider
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(
                                    start = 12.dp,
                                    end = if (fontItem.isCustom) 6.dp else 12.dp,
                                    top = 8.dp,
                                    bottom = 8.dp
                                )
                            ) {
                                Text(
                                    text = fontItem.displayName,
                                    fontFamily = previewFamily,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) theme.accent else theme.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (fontItem.isCustom) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.doc_font_delete_cd),
                                        tint = theme.secondary,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .clickable { onDeleteCustomFont(fontItem.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6) Line Spacing + Page Margins + Alignment
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.doc_line_spacing), fontSize = 13.sp, color = theme.text)
                        Text(
                            String.format(java.util.Locale.ROOT, "%.2f×", readerPrefs.lineHeightMult),
                            fontSize = 12.sp,
                            color = theme.secondary
                        )
                    }
                    Slider(
                        value = readerPrefs.lineHeightMult,
                        onValueChange = { onUpdatePrefs(readerPrefs.copy(lineHeightMult = it)) },
                        valueRange = 1.25f..2.2f,
                        colors = SliderDefaults.colors(
                            thumbColor = theme.accent,
                            activeTrackColor = theme.accent,
                            inactiveTrackColor = theme.divider
                        )
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.doc_margins), fontSize = 13.sp, color = theme.text)
                        Text(
                            "${readerPrefs.horizontalMarginDp.roundToInt()} dp",
                            fontSize = 12.sp,
                            color = theme.secondary
                        )
                    }
                    Slider(
                        value = readerPrefs.horizontalMarginDp,
                        onValueChange = { onUpdatePrefs(readerPrefs.copy(horizontalMarginDp = it)) },
                        valueRange = 12f..44f,
                        colors = SliderDefaults.colors(
                            thumbColor = theme.accent,
                            activeTrackColor = theme.accent,
                            inactiveTrackColor = theme.divider
                        )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.doc_alignment),
                        fontSize = 13.sp,
                        color = theme.text,
                        modifier = Modifier.weight(0.75f)
                    )
                    listOf(
                        Triple(false, R.string.doc_align_left, Icons.AutoMirrored.Filled.FormatAlignLeft),
                        Triple(true, R.string.doc_align_justify, Icons.Default.FormatAlignJustify)
                    ).forEach { (justify, labelRes, icon) ->
                        val selected = readerPrefs.justifyText == justify
                        Surface(
                            onClick = { onUpdatePrefs(readerPrefs.copy(justifyText = justify)) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.surface,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) theme.accent else theme.divider
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) theme.accent else theme.text,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = stringResource(labelRes),
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) theme.accent else theme.text,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
