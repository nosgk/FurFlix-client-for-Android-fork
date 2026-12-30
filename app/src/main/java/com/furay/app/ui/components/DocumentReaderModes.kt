package com.furay.app.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.filled.BlurOff
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.material.icons.filled.FormatLineSpacing
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Speed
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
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
import com.furay.app.R
import com.furay.app.data.local.ReaderFontItem
import com.furay.app.data.local.ReaderFontManager
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.local.ResolvedReaderFont
import com.furay.app.translate.data.TranslationUiPrefs
import com.furay.app.translate.ui.TranslationEntry
import com.furay.app.translate.ui.TranslationUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Curated Apple Books highlighter palette for Line Guide & Guided Fast Read annotations. */
internal val READER_HIGHLIGHT_SWATCHES: List<Long> = listOf(
    0xFF0A84FFL, // Apple Blue
    0xFFFFB300L, // Warm Amber
    0xFF30D158L, // Emerald Green
    0xFFFF375FL, // Rose Crimson
    0xFFBF5AF2L, // Orchid Violet
    0xFFFF6B35L, // Sunset Coral
    0xFF32ADE6L  // Sky Cyan
)

/** Smooth cross-API blur helper: native RenderEffect blur on Android 12+ (API 31+), clean no-op below. */
internal fun Modifier.softSurroundingBlur(radius: Dp): Modifier =
    if (radius > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.blur(radius = radius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        this
    }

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

/** Reader layout & reading modes (Single, Double-Page Spread, Scroll, Paragraph Focus, Line Guide, Fast Read). */
internal enum class ReaderLayoutMode(val labelRes: Int, val icon: ImageVector) {
    PAGED(R.string.doc_mode_single, Icons.AutoMirrored.Filled.MenuBook),
    DOUBLE_PAGE(R.string.doc_mode_double, Icons.Default.AutoStories),
    SCROLL(R.string.doc_mode_scroll, Icons.Default.ViewStream),
    PARAGRAPH(R.string.doc_mode_paragraph, Icons.Default.CenterFocusStrong),
    LINE_GUIDE(R.string.doc_mode_line_guide, Icons.Default.FormatLineSpacing),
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
        val paragraphIndex: Int,
        val sliceStartOffset: Int = 0,
        val precomputedTranslation: String? = null,
        val isContinuationSlice: Boolean = false
    ) : RenderBlock()

    data class ImageBlock(
        val bytes: ByteArray? = null,
        val url: String? = null,
        val caption: String = "",
        val intrinsicWidth: Int = 0,
        val intrinsicHeight: Int = 0,
        val mediaIndex: Int = 0
    ) : RenderBlock()
}

internal data class ReaderPage(
    val blocks: List<RenderBlock>,
    val firstParagraphIndex: Int,
    val firstBlockIndex: Int = 0
)

/**
 * Resolves the effective display text of a [RenderBlock.TextBlock] taking active translation
 * entries, their [TranslationUiState.Success.showing] visibility flag, and [ReaderTranslationViewMode]
 * into account.
 */
internal fun resolveEffectiveParagraphText(
    block: RenderBlock.TextBlock,
    viewMode: ReaderTranslationViewMode
): String {
    if (viewMode == ReaderTranslationViewMode.ORIGINAL) {
        return block.text
    }
    val precomputed = block.precomputedTranslation
    if (precomputed != null) {
        return when (viewMode) {
            ReaderTranslationViewMode.TRANSLATION_ONLY -> precomputed.ifEmpty { block.text }
            ReaderTranslationViewMode.BILINGUAL -> when {
                block.text.isNotEmpty() && precomputed.isNotEmpty() -> "${block.text}\n$precomputed"
                precomputed.isNotEmpty() -> precomputed
                else -> block.text
            }
            ReaderTranslationViewMode.ORIGINAL -> block.text
        }
    }
    if (block.entries.isEmpty()) return block.text
    val states = block.entries.map { it.state.value }
    val allShowingSuccess = states.isNotEmpty() &&
        states.all { it is TranslationUiState.Success && it.showing }
    if (!allShowingSuccess) return block.text
    val translated = states.joinToString(" ") { (it as TranslationUiState.Success).translated }.trim()
    if (translated.isEmpty()) return block.text
    return when (viewMode) {
        ReaderTranslationViewMode.TRANSLATION_ONLY -> translated
        ReaderTranslationViewMode.BILINGUAL -> "${block.text}\n$translated"
        ReaderTranslationViewMode.ORIGINAL -> block.text
    }
}

/** Indexed text slice inside a paginated [ReaderPage], used for Double-Page Assist modes. */
private data class SpreadTextSlot(
    val flatIdx: Int,
    val pageIdx: Int,
    val blockIdxInPage: Int,
    val block: RenderBlock.TextBlock
)

private fun buildSpreadTextSlots(pages: List<ReaderPage>): List<SpreadTextSlot> {
    if (pages.isEmpty()) return emptyList()
    val out = ArrayList<SpreadTextSlot>()
    var flat = 0
    pages.forEachIndexed { pageIdx, page ->
        page.blocks.forEachIndexed { blockIdx, block ->
            if (block is RenderBlock.TextBlock) {
                out.add(SpreadTextSlot(flat++, pageIdx, blockIdx, block))
            }
        }
    }
    return out
}

@Composable
private fun AssistDoublePageToggleChip(
    doublePageSpread: Boolean,
    accent: Color,
    theme: AppleBooksTheme,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(999.dp),
        color = if (doublePageSpread) accent.copy(alpha = 0.18f) else Color.Transparent,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (doublePageSpread) accent else theme.divider
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoStories,
                contentDescription = stringResource(R.string.doc_mode_double),
                tint = if (doublePageSpread) accent else theme.secondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.doc_mode_double),
                fontSize = 11.sp,
                fontWeight = if (doublePageSpread) FontWeight.SemiBold else FontWeight.Medium,
                color = if (doublePageSpread) accent else theme.secondary,
                maxLines = 1
            )
        }
    }
}

/**
 * Shared Apple Books open-book double-page spread container with left/right headers,
 * realistic book-spine crease shadow, and outer page footers — reused across Line Guide,
 * Fast Read (RSVP & Guided Bionic), and Paragraph Focus modes.
 */
@Composable
private fun AssistSpreadBookFrame(
    leftHeader: String,
    rightHeader: String,
    leftFooter: String,
    rightFooter: String,
    theme: AppleBooksTheme,
    marginTopDp: Dp,
    marginBottomDp: Dp,
    marginLeftDp: Dp,
    marginRightDp: Dp,
    modifier: Modifier = Modifier,
    bottomExtraInsetDp: Dp = 0.dp,
    leftContent: @Composable () -> Unit,
    rightContent: @Composable () -> Unit
) {
    val spineDark = if (theme.isDark) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.11f)
    val spineMid = if (theme.isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.35f)
    val effectiveLeft = marginLeftDp.coerceIn(4.dp, 40.dp)
    val effectiveRight = marginRightDp.coerceIn(4.dp, 40.dp)
    val effectiveTop = marginTopDp.coerceIn(0.dp, 48.dp)
    val effectiveBottom = marginBottomDp.coerceIn(0.dp, 48.dp) + bottomExtraInsetDp
    val innerGutter = 10.dp

    Row(modifier = modifier.fillMaxSize()) {
        // Left book page
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = effectiveLeft, end = innerGutter, top = effectiveTop, bottom = effectiveBottom)
        ) {
            Text(
                text = leftHeader,
                fontSize = 10.sp,
                color = theme.secondary.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                leftContent()
            }
            if (leftFooter.isNotEmpty()) {
                Text(
                    text = leftFooter,
                    fontSize = 10.sp,
                    color = theme.secondary.copy(alpha = 0.78f),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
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
                .padding(start = innerGutter, end = effectiveRight, top = effectiveTop, bottom = effectiveBottom)
        ) {
            Text(
                text = rightHeader,
                fontSize = 10.sp,
                color = theme.secondary.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                rightContent()
            }
            if (rightFooter.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = rightFooter,
                        fontSize = 10.sp,
                        color = theme.secondary.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}

/**
 * Apple Books-style **Double-Page Spread** view: renders left and right pages side-by-side
 * with a subtle central book-spine crease shadow, balanced running headers, and bottom outer page numbers.
 * Page contents are strictly non-scrollable (fixed book spread pages).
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
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    marginTopDp: Dp,
    marginBottomDp: Dp,
    marginLeftDp: Dp,
    marginRightDp: Dp,
    firstLineIndentEm: Float = 0f,
    bilingualStyleSpec: BilingualStyleSpec = BilingualStyleSpec(),
    totalMediaCount: Int = 0,
    maxImageHeightDp: Dp = 460.dp,
    onTapText: (() -> Unit)? = null,
    onTapImage: (RenderBlock.ImageBlock) -> Unit
) {
    val spineDark = if (theme.isDark) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.11f)
    val spineMid = if (theme.isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.35f)
    val effectiveLeft = marginLeftDp.coerceIn(4.dp, 48.dp)
    val effectiveRight = marginRightDp.coerceIn(4.dp, 48.dp)
    val effectiveTop = marginTopDp.coerceIn(0.dp, 64.dp)
    val effectiveBottom = marginBottomDp.coerceIn(0.dp, 64.dp)
    val innerGutter = 12.dp

    Row(modifier = Modifier.fillMaxSize()) {
        // Left book page (non-scrollable)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = effectiveLeft, end = innerGutter, top = effectiveTop, bottom = effectiveBottom)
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
                    .clipToBounds(),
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
                        resolvedFont = resolvedFont,
                        fontWeight = fontWeight,
                        justifyText = justifyText,
                        firstLineIndentEm = firstLineIndentEm,
                        bilingualStyleSpec = bilingualStyleSpec,
                        onTapText = onTapText,
                        onTapImage = onTapImage,
                        totalMediaCount = totalMediaCount,
                        maxImageHeightDp = maxImageHeightDp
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

        // Right book page (non-scrollable)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = innerGutter, end = effectiveRight, top = effectiveTop, bottom = effectiveBottom)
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
                    .clipToBounds(),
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
                        resolvedFont = resolvedFont,
                        fontWeight = fontWeight,
                        justifyText = justifyText,
                        firstLineIndentEm = firstLineIndentEm,
                        bilingualStyleSpec = bilingualStyleSpec,
                        onTapText = onTapText,
                        onTapImage = onTapImage,
                        totalMediaCount = totalMediaCount,
                        maxImageHeightDp = maxImageHeightDp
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
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    marginTopDp: Dp,
    marginBottomDp: Dp,
    marginLeftDp: Dp,
    marginRightDp: Dp,
    onFocusedParagraphChanged: (Int) -> Unit,
    onToggleControls: () -> Unit,
    onTapImage: (RenderBlock.ImageBlock) -> Unit,
    firstLineIndentEm: Float = 0f,
    bilingualStyleSpec: BilingualStyleSpec = BilingualStyleSpec(),
    controlsVisible: Boolean = false,
    onHideControls: () -> Unit = {},
    totalMediaCount: Int = 0,
    pages: List<ReaderPage> = emptyList(),
    doublePageSpread: Boolean = false,
    onDoublePageSpreadChange: ((Boolean) -> Unit)? = null,
    bookTitle: String = "",
    chapterSubtitle: String? = null,
    spreadFontSizeSp: Float = fontSizeSp,
    maxImageHeightDp: Dp = 460.dp
) {
    val textRenderIndices = remember(renderBlocks) {
        renderBlocks.mapIndexedNotNull { idx, b -> if (b is RenderBlock.TextBlock) idx else null }
    }
    val spreadSlots = remember(pages) { buildSpreadTextSlots(pages) }
    val spreadSlotByPageBlock = remember(spreadSlots) {
        spreadSlots.associateBy { it.pageIdx to it.blockIdxInPage }
    }
    val useSpread = doublePageSpread && spreadSlots.isNotEmpty()

    var focusedPos by rememberSaveable(renderBlocks.size) {
        val initialPos = textRenderIndices.indexOfFirst { rIdx ->
            (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.paragraphIndex == initialParagraphIndex
        }.coerceAtLeast(0)
        mutableIntStateOf(initialPos)
    }
    var focusedSpreadPos by rememberSaveable(spreadSlots.size) {
        val initSlot = spreadSlots.indexOfFirst { it.block.paragraphIndex == initialParagraphIndex }.coerceAtLeast(0)
        mutableIntStateOf(initSlot)
    }

    // Keep reading position synced when toggling Single ↔ Double Page
    LaunchedEffect(useSpread, spreadSlots.size) {
        if (useSpread) {
            val activeParaIdx = (renderBlocks.getOrNull(textRenderIndices.getOrNull(focusedPos) ?: -1) as? RenderBlock.TextBlock)
                ?.paragraphIndex ?: initialParagraphIndex
            val matched = spreadSlots.indexOfFirst { it.block.paragraphIndex == activeParaIdx }
            if (matched >= 0) focusedSpreadPos = matched
        } else {
            val activeParaIdx = spreadSlots.getOrNull(focusedSpreadPos)?.block?.paragraphIndex ?: return@LaunchedEffect
            val matched = textRenderIndices.indexOfFirst { rIdx ->
                (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.paragraphIndex == activeParaIdx
            }
            if (matched >= 0) focusedPos = matched
        }
    }

    val safeFocusedPos = focusedPos.coerceIn(0, (textRenderIndices.size - 1).coerceAtLeast(0))
    val focusedRenderIdx = textRenderIndices.getOrNull(safeFocusedPos) ?: 0
    val safeSpreadPos = focusedSpreadPos.coerceIn(0, (spreadSlots.size - 1).coerceAtLeast(0))
    val activeSpreadSlot = spreadSlots.getOrNull(safeSpreadPos)

    val listState = rememberLazyListState()

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) onHideControls()
    }

    LaunchedEffect(useSpread, safeFocusedPos, safeSpreadPos, textRenderIndices.size, spreadSlots.size) {
        if (useSpread) {
            activeSpreadSlot?.let { onFocusedParagraphChanged(it.block.paragraphIndex) }
        } else {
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
    }

    val activeTotal = if (useSpread) spreadSlots.size else textRenderIndices.size
    val activePos = if (useSpread) safeSpreadPos else safeFocusedPos
    val activeBlock = if (useSpread) {
        activeSpreadSlot?.block
    } else {
        renderBlocks.getOrNull(focusedRenderIdx) as? RenderBlock.TextBlock
    }

    val stepParagraphAction by rememberUpdatedState<(Int) -> Unit> { delta ->
        if (useSpread) {
            val next = (safeSpreadPos + delta).coerceIn(0, (spreadSlots.size - 1).coerceAtLeast(0))
            if (next != safeSpreadPos) focusedSpreadPos = next
        } else {
            val next = (safeFocusedPos + delta).coerceIn(0, (textRenderIndices.size - 1).coerceAtLeast(0))
            if (next != safeFocusedPos) focusedPos = next
        }
    }
    val latestToggleControls by rememberUpdatedState(onToggleControls)
    val latestHideControls by rememberUpdatedState(onHideControls)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    when (classifyReaderTapZone(offset.x, size.width)) {
                        ReaderTapZone.LEFT -> {
                            latestHideControls()
                            stepParagraphAction(-1)
                        }
                        ReaderTapZone.RIGHT -> {
                            latestHideControls()
                            stepParagraphAction(+1)
                        }
                        ReaderTapZone.CENTER -> latestToggleControls()
                    }
                }
            }
    ) {
        if (useSpread && activeSpreadSlot != null) {
            val spreadIdx = activeSpreadSlot.pageIdx / 2
            val totalPages = pages.size.coerceAtLeast(1)

            AnimatedContent(
                targetState = spreadIdx,
                transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                modifier = Modifier.fillMaxSize(),
                label = "paraSpreadTurn"
            ) { sIdx ->
                val lIdx = sIdx * 2
                val rIdx = lIdx + 1
                val leftPage = pages.getOrNull(lIdx)
                val rightPage = pages.getOrNull(rIdx)
                val rightFooter = if (rIdx < pages.size) {
                    val pct = (((rIdx + 1).toFloat() / totalPages) * 100f).roundToInt()
                    "${rIdx + 1} · $pct%"
                } else ""

                @Composable
                fun SpreadPageBlocks(pageIdx: Int, page: ReaderPage?) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        page?.blocks?.forEachIndexed { bIdx, block ->
                            val slot = spreadSlotByPageBlock[pageIdx to bIdx]
                            val isFocused = slot != null && slot.flatIdx == safeSpreadPos
                            val targetAlpha = when {
                                block is RenderBlock.ImageBlock -> if (pageIdx == activeSpreadSlot.pageIdx) 0.96f else 0.35f
                                isFocused -> 1f
                                else -> 0.24f
                            }
                            val animAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(220),
                                label = "paraSpreadAlpha"
                            )
                            val cardBg by animateColorAsState(
                                targetValue = if (isFocused) theme.accent.copy(alpha = if (theme.isDark) 0.12f else 0.08f) else Color.Transparent,
                                animationSpec = tween(220),
                                label = "paraSpreadBg"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cardBg)
                                    .padding(
                                        horizontal = if (isFocused) 8.dp else 2.dp,
                                        vertical = if (isFocused) 8.dp else 2.dp
                                    )
                                    .alpha(animAlpha),
                                verticalAlignment = Alignment.Top
                            ) {
                                if (isFocused) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 3.dp, end = 6.dp)
                                            .width(2.5.dp)
                                            .height(20.dp)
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
                                        fontSizeSp = if (isFocused) spreadFontSizeSp + 0.3f else spreadFontSizeSp,
                                        lineHeightMult = lineHeightMult,
                                        resolvedFont = resolvedFont,
                                        fontWeight = fontWeight,
                                        justifyText = justifyText,
                                        firstLineIndentEm = firstLineIndentEm,
                                        bilingualStyleSpec = bilingualStyleSpec,
                                        onTapText = null,
                                        onTapImage = onTapImage,
                                        totalMediaCount = totalMediaCount,
                                        maxImageHeightDp = maxImageHeightDp
                                    )
                                }
                            }
                        }
                    }
                }

                AssistSpreadBookFrame(
                    leftHeader = bookTitle,
                    rightHeader = chapterSubtitle.orEmpty().ifBlank { bookTitle },
                    leftFooter = "${lIdx + 1}",
                    rightFooter = rightFooter,
                    theme = theme,
                    marginTopDp = marginTopDp,
                    marginBottomDp = marginBottomDp,
                    marginLeftDp = marginLeftDp,
                    marginRightDp = marginRightDp,
                    bottomExtraInsetDp = 66.dp,
                    leftContent = { SpreadPageBlocks(lIdx, leftPage) },
                    rightContent = { SpreadPageBlocks(rIdx, rightPage) }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = marginLeftDp,
                    end = marginRightDp,
                    top = marginTopDp + 22.dp,
                    bottom = marginBottomDp + 102.dp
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardBg)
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
                                resolvedFont = resolvedFont,
                                fontWeight = fontWeight,
                                justifyText = justifyText,
                                firstLineIndentEm = firstLineIndentEm,
                                bilingualStyleSpec = bilingualStyleSpec,
                                onTapText = null,
                                onTapImage = onTapImage,
                                totalMediaCount = totalMediaCount
                            )
                        }
                    }
                }
            }
        }

        // Apple Books floating paragraph stepper pill (auto-hides while main menu overlay is visible)
        AnimatedVisibility(
            visible = activeTotal > 0 && !controlsVisible,
            enter = slideInVertically(tween(200)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = theme.pillBg,
                border = BorderStroke(0.75.dp, theme.divider),
                shadowElevation = 6.dp,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = { stepParagraphAction(-1) },
                        enabled = activePos > 0,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.doc_paragraph_prev),
                            tint = if (activePos > 0) theme.text else theme.secondary.copy(alpha = 0.35f)
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.doc_paragraph_counter,
                            activePos + 1,
                            activeTotal
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.text,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    IconButton(
                        onClick = { stepParagraphAction(+1) },
                        enabled = activePos < activeTotal - 1,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.doc_paragraph_next),
                            tint = if (activePos < activeTotal - 1) theme.text else theme.secondary.copy(alpha = 0.35f)
                        )
                    }
                    if (onDoublePageSpreadChange != null) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(theme.divider)
                        )
                        AssistDoublePageToggleChip(
                            doublePageSpread = doublePageSpread,
                            accent = theme.accent,
                            theme = theme,
                            onToggle = { onDoublePageSpreadChange(!doublePageSpread) }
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
 * Apple Books-style **Line-by-Line Guided Reading Mode (逐行导读)**:
 * Tracks real rendered wrapped visual lines via [TextLayoutResult], draws a spring-animated
 * translucent reading-ruler spotlight across 1 / 2 / 3 lines at a time with customizable highlight
 * color and optional surrounding text blur/fade, tap-any-line jump, and smooth auto-glide pacing.
 */
@Composable
internal fun AppleBooksLineGuideView(
    renderBlocks: List<RenderBlock>,
    initialParagraphIndex: Int,
    translationMode: ReaderTranslationViewMode,
    translationEpoch: Int,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    marginTopDp: Dp,
    marginBottomDp: Dp,
    marginLeftDp: Dp,
    marginRightDp: Dp,
    windowLines: Int,
    stepMs: Int,
    highlightColorArgb: Long,
    blurSurrounding: Boolean,
    onWindowLinesChange: (Int) -> Unit,
    onStepMsChange: (Int) -> Unit,
    onHighlightColorChange: (Long) -> Unit,
    onBlurSurroundingChange: (Boolean) -> Unit,
    onFocusedParagraphChanged: (Int) -> Unit,
    onToggleControls: () -> Unit,
    onTapImage: (RenderBlock.ImageBlock) -> Unit,
    firstLineIndentEm: Float = 0f,
    controlsVisible: Boolean = false,
    onHideControls: () -> Unit = {},
    totalMediaCount: Int = 0,
    pages: List<ReaderPage> = emptyList(),
    doublePageSpread: Boolean = false,
    onDoublePageSpreadChange: ((Boolean) -> Unit)? = null,
    bookTitle: String = "",
    chapterSubtitle: String? = null,
    spreadFontSizeSp: Float = fontSizeSp,
    maxImageHeightDp: Dp = 460.dp
) {
    val highlightColor = remember(highlightColorArgb) { Color(highlightColorArgb) }
    val density = LocalDensity.current
    val textRenderIndices = remember(renderBlocks) {
        renderBlocks.mapIndexedNotNull { idx, b -> if (b is RenderBlock.TextBlock) idx else null }
    }
    val spreadSlots = remember(pages) { buildSpreadTextSlots(pages) }
    val spreadSlotByPageBlock = remember(spreadSlots) {
        spreadSlots.associateBy { it.pageIdx to it.blockIdxInPage }
    }
    val useSpread = doublePageSpread && spreadSlots.isNotEmpty()

    var focusedTextPos by rememberSaveable(renderBlocks.size) {
        val initialPos = textRenderIndices.indexOfFirst { rIdx ->
            (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.paragraphIndex == initialParagraphIndex
        }.coerceAtLeast(0)
        mutableIntStateOf(initialPos)
    }
    var focusedSpreadPos by rememberSaveable(spreadSlots.size) {
        val initSlot = spreadSlots.indexOfFirst { it.block.paragraphIndex == initialParagraphIndex }.coerceAtLeast(0)
        mutableIntStateOf(initSlot)
    }
    var focusedLineInPara by rememberSaveable(renderBlocks.size) { mutableIntStateOf(0) }
    var isAutoGliding by remember { mutableStateOf(false) }

    LaunchedEffect(isAutoGliding) {
        if (isAutoGliding) onHideControls()
    }

    // Keep reading position aligned when flipping Single ↔ Double Page
    LaunchedEffect(useSpread, spreadSlots.size) {
        if (useSpread) {
            val activeParaIdx = (renderBlocks.getOrNull(textRenderIndices.getOrNull(focusedTextPos) ?: -1) as? RenderBlock.TextBlock)
                ?.paragraphIndex ?: initialParagraphIndex
            val matched = spreadSlots.indexOfFirst { it.block.paragraphIndex == activeParaIdx }
            if (matched >= 0) {
                focusedSpreadPos = matched
                focusedLineInPara = 0
            }
        } else {
            val activeParaIdx = spreadSlots.getOrNull(focusedSpreadPos)?.block?.paragraphIndex ?: return@LaunchedEffect
            val matched = textRenderIndices.indexOfFirst { rIdx ->
                (renderBlocks.getOrNull(rIdx) as? RenderBlock.TextBlock)?.paragraphIndex == activeParaIdx
            }
            if (matched >= 0) {
                focusedTextPos = matched
                focusedLineInPara = 0
            }
        }
    }

    val lineCounts = remember(renderBlocks, fontSizeSp, lineHeightMult, resolvedFont, fontWeight, firstLineIndentEm, translationMode, translationEpoch) {
        mutableStateMapOf<Int, Int>()
    }
    val layouts = remember(renderBlocks, fontSizeSp, lineHeightMult, resolvedFont, fontWeight, firstLineIndentEm, translationMode, translationEpoch) {
        mutableStateMapOf<Int, TextLayoutResult>()
    }
    val spreadLineCounts = remember(pages, spreadFontSizeSp, lineHeightMult, resolvedFont, fontWeight, firstLineIndentEm, translationMode, translationEpoch) {
        mutableStateMapOf<Int, Int>()
    }
    val spreadLayouts = remember(pages, spreadFontSizeSp, lineHeightMult, resolvedFont, fontWeight, firstLineIndentEm, translationMode, translationEpoch) {
        mutableStateMapOf<Int, TextLayoutResult>()
    }

    val safeTextPos = focusedTextPos.coerceIn(0, (textRenderIndices.size - 1).coerceAtLeast(0))
    val focusedRenderIdx = textRenderIndices.getOrNull(safeTextPos) ?: 0
    val safeSpreadPos = focusedSpreadPos.coerceIn(0, (spreadSlots.size - 1).coerceAtLeast(0))
    val activeSpreadSlot = spreadSlots.getOrNull(safeSpreadPos)

    LaunchedEffect(focusedRenderIdx) {
        pruneLayoutMap(layouts, focusedRenderIdx)
    }
    LaunchedEffect(safeSpreadPos) {
        pruneLayoutMap(spreadLayouts, safeSpreadPos)
    }

    val activePos = if (useSpread) safeSpreadPos else safeTextPos
    val activeTotal = if (useSpread) spreadSlots.size else textRenderIndices.size
    val activeLineCount = (
        (if (useSpread) spreadLineCounts[safeSpreadPos] else lineCounts[focusedRenderIdx])
            ?: 1
        ).coerceAtLeast(1)
    val safeLineInPara = focusedLineInPara.coerceIn(0, (activeLineCount - 1).coerceAtLeast(0))
    val safeWindow = windowLines.coerceIn(1, 3)

    val listState = rememberLazyListState()

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) onHideControls()
    }

    fun stepLine(delta: Int): Boolean {
        if (useSpread) {
            if (spreadSlots.isEmpty()) return false
            if (delta > 0) {
                val nextLine = safeLineInPara + 1
                if (nextLine < activeLineCount) {
                    focusedLineInPara = nextLine
                    return true
                }
                if (safeSpreadPos < spreadSlots.lastIndex) {
                    focusedSpreadPos = safeSpreadPos + 1
                    focusedLineInPara = 0
                    return true
                }
                return false
            } else {
                if (safeLineInPara > 0) {
                    focusedLineInPara = safeLineInPara - 1
                    return true
                }
                if (safeSpreadPos > 0) {
                    val prevPos = safeSpreadPos - 1
                    val prevLines = (spreadLineCounts[prevPos] ?: 1).coerceAtLeast(1)
                    focusedSpreadPos = prevPos
                    focusedLineInPara = (prevLines - 1).coerceAtLeast(0)
                    return true
                }
                return false
            }
        }
        if (textRenderIndices.isEmpty()) return false
        if (delta > 0) {
            val nextLine = safeLineInPara + 1
            if (nextLine < activeLineCount) {
                focusedLineInPara = nextLine
                return true
            }
            if (safeTextPos < textRenderIndices.lastIndex) {
                focusedTextPos = safeTextPos + 1
                focusedLineInPara = 0
                return true
            }
            return false
        } else {
            if (safeLineInPara > 0) {
                focusedLineInPara = safeLineInPara - 1
                return true
            }
            if (safeTextPos > 0) {
                val prevPos = safeTextPos - 1
                val prevRenderIdx = textRenderIndices[prevPos]
                val prevLines = (lineCounts[prevRenderIdx] ?: 1).coerceAtLeast(1)
                focusedTextPos = prevPos
                focusedLineInPara = (prevLines - 1).coerceAtLeast(0)
                return true
            }
            return false
        }
    }

    // Auto-glide line-by-line timer (seamlessly crosses spine & turns spreads in double-page mode)
    LaunchedEffect(useSpread, isAutoGliding, activePos, safeLineInPara, stepMs, activeLineCount, activeTotal) {
        if (!isAutoGliding || activeTotal == 0) return@LaunchedEffect
        delay(stepMs.toLong().coerceIn(700L, 4500L))
        if (!stepLine(+1)) {
            isAutoGliding = false
        }
    }

    // Report focused paragraph & smooth scroll in single-column mode
    LaunchedEffect(useSpread, safeTextPos, safeSpreadPos, safeLineInPara, focusedRenderIdx) {
        if (useSpread) {
            activeSpreadSlot?.let { onFocusedParagraphChanged(it.block.paragraphIndex) }
        } else {
            if (textRenderIndices.isEmpty()) return@LaunchedEffect
            (renderBlocks.getOrNull(focusedRenderIdx) as? RenderBlock.TextBlock)?.let {
                onFocusedParagraphChanged(it.paragraphIndex)
            }
            runCatching {
                val viewportH = listState.layoutInfo.viewportSize.height
                val layout = layouts[focusedRenderIdx]
                val lineTopPx = if (layout != null && safeLineInPara < layout.lineCount) {
                    layout.getLineTop(safeLineInPara).roundToInt()
                } else 0
                val targetOffset = if (viewportH > 0) (lineTopPx - viewportH / 3) else (lineTopPx - 160)
                listState.animateScrollToItem(index = focusedRenderIdx, scrollOffset = targetOffset)
            }
        }
    }

    val latestStepLine by rememberUpdatedState<(Int) -> Boolean> { delta -> stepLine(delta) }
    val latestToggleControls by rememberUpdatedState(onToggleControls)
    val latestHideControls by rememberUpdatedState(onHideControls)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    when (classifyReaderTapZone(offset.x, size.width)) {
                        ReaderTapZone.LEFT -> {
                            latestHideControls()
                            latestStepLine(-1)
                        }
                        ReaderTapZone.RIGHT -> {
                            latestHideControls()
                            latestStepLine(+1)
                        }
                        ReaderTapZone.CENTER -> latestToggleControls()
                    }
                }
            }
    ) {
        if (useSpread && activeSpreadSlot != null) {
            val activeSpreadIdx = activeSpreadSlot.pageIdx / 2
            val totalPages = pages.size.coerceAtLeast(1)

            AnimatedContent(
                targetState = activeSpreadIdx,
                transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                modifier = Modifier.fillMaxSize(),
                label = "lineGuideSpreadTurn"
            ) { sIdx ->
                val lIdx = sIdx * 2
                val rIdx = lIdx + 1
                val leftPage = pages.getOrNull(lIdx)
                val rightPage = pages.getOrNull(rIdx)
                val rightFooter = if (rIdx < pages.size) {
                    val pct = (((rIdx + 1).toFloat() / totalPages) * 100f).roundToInt()
                    "${rIdx + 1} · $pct%"
                } else ""

                @Composable
                fun SpreadLineGuidePage(pageIdx: Int, page: ReaderPage?) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        page?.blocks?.forEachIndexed { bIdx, block ->
                            if (block is RenderBlock.ImageBlock) {
                                val isNear = pageIdx == activeSpreadSlot.pageIdx
                                val imgAlpha by animateFloatAsState(
                                    targetValue = if (isNear) 0.95f else if (blurSurrounding) 0.25f else 0.65f,
                                    animationSpec = tween(220),
                                    label = "lgSpreadImgAlpha"
                                )
                                Box(modifier = Modifier.alpha(imgAlpha)) {
                                    RenderDocumentBlockItem(
                                        block = block,
                                        highlightQuery = "",
                                        prefs = TranslationUiPrefs(),
                                        translationMode = translationMode,
                                        theme = theme,
                                        fontSizeSp = spreadFontSizeSp,
                                        lineHeightMult = lineHeightMult,
                                        resolvedFont = resolvedFont,
                                        fontWeight = fontWeight,
                                        justifyText = justifyText,
                                        firstLineIndentEm = firstLineIndentEm,
                                        onTapText = null,
                                        onTapImage = onTapImage,
                                        totalMediaCount = totalMediaCount,
                                        maxImageHeightDp = maxImageHeightDp
                                    )
                                }
                            } else if (block is RenderBlock.TextBlock) {
                                val slot = spreadSlotByPageBlock[pageIdx to bIdx]
                                val flatIdx = slot?.flatIdx ?: -1
                                val isFocusedPara = flatIdx >= 0 && flatIdx == safeSpreadPos
                                LineGuideParagraphBlock(
                                    block = block,
                                    isFocusedPara = isFocusedPara,
                                    safeLineInPara = safeLineInPara,
                                    safeWindow = safeWindow,
                                    paraLayout = if (flatIdx >= 0) spreadLayouts[flatIdx] else null,
                                    translationMode = translationMode,
                                    translationEpoch = translationEpoch,
                                    theme = theme,
                                    highlightColor = highlightColor,
                                    blurSurrounding = blurSurrounding,
                                    fontSizeSp = spreadFontSizeSp,
                                    lineHeightMult = lineHeightMult,
                                    resolvedFont = resolvedFont,
                                    fontWeight = fontWeight,
                                    justifyText = justifyText,
                                    firstLineIndentEm = firstLineIndentEm,
                                    compactInset = true,
                                    onTextLayout = { result ->
                                        if (flatIdx >= 0) {
                                            spreadLineCounts[flatIdx] = result.lineCount.coerceAtLeast(1)
                                            spreadLayouts[flatIdx] = result
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                AssistSpreadBookFrame(
                    leftHeader = bookTitle,
                    rightHeader = chapterSubtitle.orEmpty().ifBlank { bookTitle },
                    leftFooter = "${lIdx + 1}",
                    rightFooter = rightFooter,
                    theme = theme,
                    marginTopDp = marginTopDp,
                    marginBottomDp = marginBottomDp,
                    marginLeftDp = marginLeftDp,
                    marginRightDp = marginRightDp,
                    bottomExtraInsetDp = 110.dp,
                    leftContent = { SpreadLineGuidePage(lIdx, leftPage) },
                    rightContent = { SpreadLineGuidePage(rIdx, rightPage) }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = marginLeftDp,
                    end = marginRightDp,
                    top = marginTopDp + 14.dp,
                    bottom = marginBottomDp + 146.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(renderBlocks, key = { idx, _ -> "line_guide_$idx" }) { idx, block ->
                    if (block is RenderBlock.ImageBlock) {
                        val isNear = abs(idx - focusedRenderIdx) <= 1
                        val imgAlpha by animateFloatAsState(
                            targetValue = if (isNear) 0.95f else if (blurSurrounding) 0.25f else 0.65f,
                            animationSpec = tween(220),
                            label = "lgImgAlpha"
                        )
                        Box(modifier = Modifier.alpha(imgAlpha)) {
                            RenderDocumentBlockItem(
                                block = block,
                                highlightQuery = "",
                                prefs = TranslationUiPrefs(),
                                translationMode = translationMode,
                                theme = theme,
                                fontSizeSp = fontSizeSp,
                                lineHeightMult = lineHeightMult,
                                resolvedFont = resolvedFont,
                                fontWeight = fontWeight,
                                justifyText = justifyText,
                                firstLineIndentEm = firstLineIndentEm,
                                onTapText = null,
                                onTapImage = onTapImage,
                                totalMediaCount = totalMediaCount
                            )
                        }
                    } else if (block is RenderBlock.TextBlock) {
                        val isFocusedPara = idx == focusedRenderIdx
                        LineGuideParagraphBlock(
                            block = block,
                            isFocusedPara = isFocusedPara,
                            safeLineInPara = safeLineInPara,
                            safeWindow = safeWindow,
                            paraLayout = layouts[idx],
                            translationMode = translationMode,
                            translationEpoch = translationEpoch,
                            theme = theme,
                            highlightColor = highlightColor,
                            blurSurrounding = blurSurrounding,
                            fontSizeSp = fontSizeSp,
                            lineHeightMult = lineHeightMult,
                            resolvedFont = resolvedFont,
                            fontWeight = fontWeight,
                            justifyText = justifyText,
                            firstLineIndentEm = firstLineIndentEm,
                            compactInset = false,
                            onTextLayout = { result ->
                                lineCounts[idx] = result.lineCount.coerceAtLeast(1)
                                layouts[idx] = result
                            }
                        )
                    }
                }
            }
        }

        // Floating Apple Books Line-Guide Control Dock (auto-hides while main menu overlay is visible)
        AnimatedVisibility(
            visible = activeTotal > 0 && !controlsVisible,
            enter = slideInVertically(tween(200)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                // Compact style bar: highlight color swatches + surrounding blur toggle + double-page toggle
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = theme.pillBg,
                    border = BorderStroke(0.75.dp, theme.divider),
                    shadowElevation = 4.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        READER_HIGHLIGHT_SWATCHES.forEach { argb ->
                            val swatchColor = Color(argb)
                            val selected = argb == highlightColorArgb
                            val dotScale by animateFloatAsState(
                                targetValue = if (selected) 1.18f else 1f,
                                animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                                label = "lgSwatchScale"
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer {
                                        scaleX = dotScale
                                        scaleY = dotScale
                                    }
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selected) 2.dp else 0.75.dp,
                                        color = if (selected) Color.White else theme.divider,
                                        shape = CircleShape
                                    )
                                    .clickable { onHighlightColorChange(argb) }
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.width(1.dp).height(16.dp).background(theme.divider))

                        // Surrounding text blur toggle
                        Surface(
                            onClick = { onBlurSurroundingChange(!blurSurrounding) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (blurSurrounding) highlightColor.copy(alpha = 0.18f) else Color.Transparent,
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = if (blurSurrounding) highlightColor else theme.divider
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Icon(
                                    imageVector = if (blurSurrounding) Icons.Default.BlurOn else Icons.Default.BlurOff,
                                    contentDescription = stringResource(R.string.doc_surrounding_blur),
                                    tint = if (blurSurrounding) highlightColor else theme.secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.doc_surrounding_blur_short),
                                    fontSize = 11.sp,
                                    fontWeight = if (blurSurrounding) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (blurSurrounding) highlightColor else theme.secondary
                                )
                            }
                        }

                        if (onDoublePageSpreadChange != null) {
                            AssistDoublePageToggleChip(
                                doublePageSpread = doublePageSpread,
                                accent = highlightColor,
                                theme = theme,
                                onToggle = { onDoublePageSpreadChange(!doublePageSpread) }
                            )
                        }
                    }
                }

                // Main line stepper + auto-glide + window-lines capsule
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = theme.pillBg,
                    border = BorderStroke(0.75.dp, theme.divider),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        IconButton(
                            onClick = { stepLine(-1) },
                            enabled = activePos > 0 || safeLineInPara > 0,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.doc_line_guide_prev),
                                tint = if (activePos > 0 || safeLineInPara > 0) theme.text else theme.secondary.copy(alpha = 0.35f)
                            )
                        }

                        // Auto-glide play/pause button
                        Surface(
                            onClick = { isAutoGliding = !isAutoGliding },
                            shape = CircleShape,
                            color = if (isAutoGliding) highlightColor else highlightColor.copy(alpha = 0.16f),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isAutoGliding) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isAutoGliding) R.string.doc_fast_read_pause else R.string.doc_line_guide_auto
                                    ),
                                    tint = if (isAutoGliding) Color.White else highlightColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { stepLine(+1) },
                            enabled = activePos < activeTotal - 1 || safeLineInPara + 1 < activeLineCount,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.doc_line_guide_next),
                                tint = if (activePos < activeTotal - 1 || safeLineInPara + 1 < activeLineCount) {
                                    theme.text
                                } else theme.secondary.copy(alpha = 0.35f)
                            )
                        }

                        Box(modifier = Modifier.width(1.dp).height(18.dp).background(theme.divider))

                        // Line window selector (1 / 2 / 3 lines)
                        Surface(
                            onClick = { onWindowLinesChange(if (safeWindow >= 3) 1 else safeWindow + 1) },
                            shape = RoundedCornerShape(999.dp),
                            color = theme.surface,
                            border = BorderStroke(0.75.dp, theme.divider)
                        ) {
                            Text(
                                text = stringResource(R.string.doc_line_guide_window_chip, safeWindow),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = highlightColor,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }

                        // Auto-glide speed cycle (1.0s / 1.8s / 2.8s)
                        val nextStepMs = when {
                            stepMs <= 1200 -> 1800
                            stepMs <= 2100 -> 2800
                            else -> 1000
                        }
                        Surface(
                            onClick = { onStepMsChange(nextStepMs) },
                            shape = RoundedCornerShape(999.dp),
                            color = theme.surface,
                            border = BorderStroke(0.75.dp, theme.divider)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Default.Speed,
                                    contentDescription = null,
                                    tint = theme.secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = String.format(java.util.Locale.ROOT, "%.1fs", stepMs / 1000f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = theme.text
                                )
                            }
                        }

                        Text(
                            text = "${safeLineInPara + 1}/$activeLineCount",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.secondary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LineGuideParagraphBlock(
    block: RenderBlock.TextBlock,
    isFocusedPara: Boolean,
    safeLineInPara: Int,
    safeWindow: Int,
    paraLayout: TextLayoutResult?,
    translationMode: ReaderTranslationViewMode,
    translationEpoch: Int,
    theme: AppleBooksTheme,
    highlightColor: Color,
    blurSurrounding: Boolean,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    justifyText: Boolean,
    firstLineIndentEm: Float,
    compactInset: Boolean,
    onTextLayout: (TextLayoutResult) -> Unit
) {
    val density = LocalDensity.current
    val displayText = remember(block, translationMode, translationEpoch, firstLineIndentEm) {
        normalizeParagraphForIndent(
            text = resolveEffectiveParagraphText(block, translationMode),
            firstLineIndentEm = firstLineIndentEm,
            isHeading = block.isHeading,
            isContinuationSlice = block.isContinuationSlice
        )
    }

    val targetAlpha = when {
        isFocusedPara -> 1f
        blurSurrounding -> 0.26f
        else -> 0.72f
    }
    val animAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(240),
        label = "lgParaAlpha"
    )
    val targetBlur = if (!isFocusedPara && blurSurrounding) 2.2.dp else 0.dp
    val animBlur by animateDpAsState(
        targetValue = targetBlur,
        animationSpec = tween(240),
        label = "lgParaBlur"
    )

    val startLine = if (isFocusedPara && paraLayout != null) {
        safeLineInPara.coerceIn(0, (paraLayout.lineCount - 1).coerceAtLeast(0))
    } else 0
    val endLine = if (isFocusedPara && paraLayout != null) {
        (startLine + safeWindow - 1).coerceIn(startLine, (paraLayout.lineCount - 1).coerceAtLeast(0))
    } else 0

    val rawBandTop = if (isFocusedPara && paraLayout != null && paraLayout.lineCount > 0) {
        paraLayout.getLineTop(startLine)
    } else 0f
    val rawBandBottom = if (isFocusedPara && paraLayout != null && paraLayout.lineCount > 0) {
        paraLayout.getLineBottom(endLine)
    } else 0f

    val animBandTop by animateFloatAsState(
        targetValue = rawBandTop,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "lgBandTop"
    )
    val animBandBottom by animateFloatAsState(
        targetValue = rawBandBottom,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "lgBandBottom"
    )

    val annotatedText = remember(
        displayText,
        isFocusedPara,
        startLine,
        endLine,
        paraLayout,
        theme.text,
        blurSurrounding,
        highlightColor,
        fontWeight,
        block.isHeading
    ) {
        if (!isFocusedPara || paraLayout == null || paraLayout.lineCount == 0) {
            AnnotatedString(displayText)
        } else {
            val sChar = paraLayout.getLineStart(startLine).coerceIn(0, displayText.length)
            val eChar = paraLayout.getLineEnd(endLine, visibleEnd = true).coerceIn(sChar, displayText.length)
            val dimAlpha = if (blurSurrounding) 0.27f else 0.62f
            val activeSpanWeight = FontWeight(
                (if (block.isHeading) fontWeight + 150 else fontWeight + 100)
                    .coerceIn(ReaderPreferences.MIN_FONT_WEIGHT, ReaderPreferences.MAX_FONT_WEIGHT)
            )
            buildAnnotatedString {
                if (sChar > 0) {
                    pushStyle(SpanStyle(color = theme.text.copy(alpha = dimAlpha)))
                    append(displayText.substring(0, sChar))
                    pop()
                }
                pushStyle(
                    SpanStyle(
                        color = theme.text,
                        fontWeight = activeSpanWeight
                    )
                )
                append(displayText.substring(sChar, eChar))
                pop()
                if (eChar < displayText.length) {
                    pushStyle(SpanStyle(color = theme.text.copy(alpha = dimAlpha)))
                    append(displayText.substring(eChar))
                    pop()
                }
            }
        }
    }

    val effFontSize = if (block.isHeading) {
        fontSizeSp + when (block.headingLevel) {
            1 -> if (compactInset) 3.5f else 5f
            2 -> if (compactInset) 2f else 3f
            else -> 1.2f
        }
    } else fontSizeSp

    val bandPadPx = with(density) { (if (compactInset) 3.dp else 4.dp).toPx() }
    val bandCornerPx = with(density) { (if (compactInset) 8.dp else 10.dp).toPx() }
    val barWidthPx = with(density) { (if (compactInset) 2.5.dp else 3.5.dp).toPx() }
    val barInsetPx = with(density) { (if (compactInset) 5.dp else 8.dp).toPx() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .softSurroundingBlur(animBlur)
            .alpha(animAlpha)
            .padding(
                start = if (compactInset) 6.dp else 10.dp,
                end = if (compactInset) 2.dp else 4.dp,
                top = 2.dp,
                bottom = 2.dp
            )
            .drawBehind {
                if (isFocusedPara && animBandBottom > animBandTop + 2f) {
                    val top = (animBandTop - bandPadPx).coerceAtLeast(-bandPadPx)
                    val height = (animBandBottom - animBandTop + bandPadPx * 2f).coerceAtLeast(8f)
                    drawRoundRect(
                        color = highlightColor.copy(alpha = if (theme.isDark) 0.22f else 0.16f),
                        topLeft = Offset(-barInsetPx, top),
                        size = Size(size.width + barInsetPx + 4f, height),
                        cornerRadius = CornerRadius(bandCornerPx, bandCornerPx)
                    )
                    drawRoundRect(
                        color = highlightColor,
                        topLeft = Offset(-barInsetPx, top + 3f),
                        size = Size(barWidthPx, (height - 6f).coerceAtLeast(6f)),
                        cornerRadius = CornerRadius(barWidthPx, barWidthPx)
                    )
                }
            }
    ) {
        val effWeight = if (block.isHeading) {
            (fontWeight + 150).coerceIn(ReaderPreferences.MIN_FONT_WEIGHT, ReaderPreferences.MAX_FONT_WEIGHT)
        } else {
            fontWeight
        }
        val indent = computeParagraphTextIndent(
            fontSizeSp = effFontSize,
            firstLineIndentEm = firstLineIndentEm,
            isHeading = block.isHeading,
            isContinuationSlice = block.isContinuationSlice
        )
        WeightedReaderText(
            text = annotatedText,
            style = TextStyle(
                fontSize = effFontSize.sp,
                lineHeight = (effFontSize * lineHeightMult).sp,
                color = theme.text,
                textAlign = if (justifyText && !block.isHeading) TextAlign.Justify else TextAlign.Start,
                textIndent = indent
            ),
            resolvedFont = resolvedFont,
            targetWeight = effWeight,
            onTextLayout = onTextLayout,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Apple Books-inspired **Fast Read Mode (快读模式)**:
 * - **Spotlight RSVP (聚焦快读)**: Center-aligned ORP pivot highlight with customizable highlight
 *   accent, optical fixation guides, punctuation-aware pacing, and context strip.
 * - **Guided Fast Read (引导快读)**: Full-document flowing LazyColumn with Bionic fixation anchors,
 *   smooth gliding highlighter pill in customizable color, tap-any-word jump, auto-centering scroll,
 *   and toggleable surrounding text blur/fade effect.
 */
@Composable
internal fun AppleBooksFastReadModeView(
    textBlocks: List<RenderBlock.TextBlock>,
    translationMode: ReaderTranslationViewMode,
    translationEpoch: Int,
    theme: AppleBooksTheme,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    wpm: Int,
    subStyle: FastReadSubStyle,
    highlightColorArgb: Long,
    blurSurrounding: Boolean,
    onWpmChange: (Int) -> Unit,
    onSubStyleChange: (FastReadSubStyle) -> Unit,
    onHighlightColorChange: (Long) -> Unit,
    onBlurSurroundingChange: (Boolean) -> Unit,
    onActiveParagraphChanged: (Int) -> Unit = {},
    onToggleControls: () -> Unit,
    firstLineIndentEm: Float = 0f,
    controlsVisible: Boolean = false,
    onHideControls: () -> Unit = {},
    pages: List<ReaderPage> = emptyList(),
    doublePageSpread: Boolean = false,
    onDoublePageSpreadChange: ((Boolean) -> Unit)? = null,
    bookTitle: String = "",
    chapterSubtitle: String? = null,
    marginTopDp: Dp = 14.dp,
    marginBottomDp: Dp = 14.dp,
    marginLeftDp: Dp = 22.dp,
    marginRightDp: Dp = 22.dp,
    spreadFontSizeSp: Float = fontSizeSp,
    onChromeHeightMeasured: ((Int) -> Unit)? = null
) {
    val highlightColor = remember(highlightColorArgb) { Color(highlightColorArgb) }
    val density = LocalDensity.current
    val outerVerticalPadPx = remember(density) { with(density) { 20.dp.roundToPx() } }
    var topChromePx by remember { mutableIntStateOf(0) }
    var bottomChromePx by remember { mutableIntStateOf(0) }
    LaunchedEffect(topChromePx, bottomChromePx, outerVerticalPadPx) {
        if (topChromePx > 0 && bottomChromePx > 0) {
            onChromeHeightMeasured?.invoke(topChromePx + bottomChromePx + outerVerticalPadPx)
        }
    }
    val spreadSlots = remember(pages) { buildSpreadTextSlots(pages) }
    val spreadSlotByPageBlock = remember(spreadSlots) {
        spreadSlots.associateBy { it.pageIdx to it.blockIdxInPage }
    }
    val useSpread = doublePageSpread && spreadSlots.isNotEmpty()

    // Collect active translation states so Fast Read immediately reflects translated content
    val effectiveParagraphs = remember(useSpread, textBlocks, spreadSlots, translationMode, translationEpoch, firstLineIndentEm) {
        if (useSpread) {
            spreadSlots.map { slot ->
                normalizeParagraphForIndent(
                    text = resolveEffectiveParagraphText(slot.block, translationMode),
                    firstLineIndentEm = firstLineIndentEm,
                    isHeading = slot.block.isHeading,
                    isContinuationSlice = slot.block.isContinuationSlice
                )
            }
        } else {
            textBlocks.map { block ->
                normalizeParagraphForIndent(
                    text = resolveEffectiveParagraphText(block, translationMode),
                    firstLineIndentEm = firstLineIndentEm,
                    isHeading = block.isHeading,
                    isContinuationSlice = block.isContinuationSlice
                )
            }
        }
    }
    val tokens = remember(effectiveParagraphs) {
        DocumentFastReadEngine.tokenizeParagraphs(effectiveParagraphs)
    }
    val tokensByParagraph = remember(tokens) {
        tokens.withIndex().groupBy { it.value.paragraphIndex }
    }

    var tokenIndex by rememberSaveable(textBlocks.size) { mutableIntStateOf(0) }
    var lastOriginalParaIndex by rememberSaveable(textBlocks.size) { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaying) {
        if (isPlaying) onHideControls()
    }

    // Preserve reading spot when toggling Single ↔ Double Page
    LaunchedEffect(useSpread, effectiveParagraphs.size) {
        if (tokens.isEmpty()) return@LaunchedEffect
        val targetSlotIdx = if (useSpread) {
            spreadSlots.indexOfFirst { it.block.paragraphIndex == lastOriginalParaIndex }
        } else {
            textBlocks.indexOfFirst { it.paragraphIndex == lastOriginalParaIndex }
        }
        if (targetSlotIdx >= 0) {
            val firstTok = tokensByParagraph[targetSlotIdx]?.firstOrNull()?.index
            if (firstTok != null) tokenIndex = firstTok
        }
    }

    val safeIndex = tokenIndex.coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
    val currentToken = tokens.getOrNull(safeIndex)

    LaunchedEffect(useSpread, currentToken?.paragraphIndex) {
        currentToken?.let { tok ->
            val origIdx = if (useSpread) {
                spreadSlots.getOrNull(tok.paragraphIndex)?.block?.paragraphIndex
            } else {
                textBlocks.getOrNull(tok.paragraphIndex)?.paragraphIndex
            }
            if (origIdx != null) {
                lastOriginalParaIndex = origIdx
                onActiveParagraphChanged(origIdx)
            }
        }
    }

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
    val guidedListState = rememberLazyListState()

    LaunchedEffect(guidedListState.isScrollInProgress) {
        if (guidedListState.isScrollInProgress) onHideControls()
    }

    val guidedLayouts = remember(effectiveParagraphs, fontSizeSp, spreadFontSizeSp, lineHeightMult, resolvedFont, fontWeight, firstLineIndentEm, useSpread) {
        mutableStateMapOf<Int, TextLayoutResult>()
    }

    LaunchedEffect(currentToken?.paragraphIndex) {
        currentToken?.paragraphIndex?.let { activeIdx ->
            pruneLayoutMap(guidedLayouts, activeIdx)
        }
    }

    // Smooth auto-scroll in single-column Guided Fast Read to keep the active paragraph & word centered
    LaunchedEffect(useSpread, subStyle, currentToken?.paragraphIndex, currentToken?.startOffsetInParagraph) {
        if (useSpread || subStyle != FastReadSubStyle.BIONIC || currentToken == null) return@LaunchedEffect
        val pIdx = currentToken.paragraphIndex
        runCatching {
            val viewportH = guidedListState.layoutInfo.viewportSize.height
            val layout = guidedLayouts[pIdx]
            val lineTopPx = if (layout != null && currentToken.startOffsetInParagraph < layout.layoutInput.text.length) {
                val line = layout.getLineForOffset(currentToken.startOffsetInParagraph)
                layout.getLineTop(line).roundToInt()
            } else 0
            val offset = if (viewportH > 0) (lineTopPx - viewportH / 3) else (lineTopPx - 140)
            guidedListState.animateScrollToItem(index = pIdx, scrollOffset = offset)
        }
    }

    val stepSentenceAction by rememberUpdatedState<(Boolean) -> Unit> { forward ->
        if (tokens.isNotEmpty()) {
            tokenIndex = DocumentFastReadEngine.findSentenceJumpIndex(tokens, safeIndex, forward = forward)
        }
    }
    val latestToggleControls by rememberUpdatedState(onToggleControls)
    val latestHideControls by rememberUpdatedState(onHideControls)
    val chromeAlpha by animateFloatAsState(
        targetValue = if (controlsVisible) 0f else 1f,
        animationSpec = tween(160),
        label = "fastReadChromeAlpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = if (useSpread) 8.dp else marginLeftDp.coerceIn(4.dp, 48.dp),
                end = if (useSpread) 8.dp else marginRightDp.coerceIn(4.dp, 48.dp),
                top = marginTopDp.coerceIn(0.dp, 40.dp),
                bottom = marginBottomDp.coerceIn(0.dp, 40.dp)
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = chromeAlpha }
                .onSizeChanged { if (it.height > 0) topChromePx = it.height }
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
                        val pillColor by animateColorAsState(
                            targetValue = if (active) highlightColor else Color.Transparent,
                            animationSpec = tween(220),
                            label = "fastSubBg"
                        )
                        Surface(
                            onClick = { onSubStyleChange(st) },
                            shape = RoundedCornerShape(999.dp),
                            color = pillColor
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

            Spacer(Modifier.height(8.dp))

            // Inline Annotation Color Swatches + Surrounding Blur Toggle + Double-Page Spread Toggle
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = theme.surface.copy(alpha = 0.86f),
                border = BorderStroke(0.75.dp, theme.divider)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    READER_HIGHLIGHT_SWATCHES.forEach { argb ->
                        val swatch = Color(argb)
                        val selected = argb == highlightColorArgb
                        val scale by animateFloatAsState(
                            targetValue = if (selected) 1.18f else 1f,
                            animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                            label = "frSwatchScale"
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (selected) 2.dp else 0.75.dp,
                                    color = if (selected) Color.White else theme.divider,
                                    shape = CircleShape
                                )
                                .clickable { onHighlightColorChange(argb) }
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.width(1.dp).height(16.dp).background(theme.divider))

                    Surface(
                        onClick = { onBlurSurroundingChange(!blurSurrounding) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (blurSurrounding) highlightColor.copy(alpha = 0.18f) else Color.Transparent,
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = if (blurSurrounding) highlightColor else theme.divider
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = if (blurSurrounding) Icons.Default.BlurOn else Icons.Default.BlurOff,
                                contentDescription = stringResource(R.string.doc_surrounding_blur),
                                tint = if (blurSurrounding) highlightColor else theme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.doc_surrounding_blur_short),
                                fontSize = 11.sp,
                                fontWeight = if (blurSurrounding) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (blurSurrounding) highlightColor else theme.secondary
                            )
                        }
                    }

                    if (onDoublePageSpreadChange != null) {
                        AssistDoublePageToggleChip(
                            doublePageSpread = doublePageSpread,
                            accent = highlightColor,
                            theme = theme,
                            onToggle = { onDoublePageSpreadChange(!doublePageSpread) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        // Main focal reading stage with 3-zone tap navigation (Left = prev sentence, Center = toggle menu, Right = next sentence)
        AnimatedContent(
            targetState = subStyle to useSpread,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(initialScale = 0.98f, animationSpec = tween(220)))
                    .togetherWith(fadeOut(tween(150)) + scaleOut(targetScale = 0.99f, animationSpec = tween(150)))
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        when (classifyReaderTapZone(offset.x, size.width)) {
                            ReaderTapZone.LEFT -> {
                                latestHideControls()
                                stepSentenceAction(false)
                            }
                            ReaderTapZone.RIGHT -> {
                                latestHideControls()
                                stepSentenceAction(true)
                            }
                            ReaderTapZone.CENTER -> latestToggleControls()
                        }
                    }
                },
            label = "fastReadSubTransition"
        ) { (activeSubStyle, spreadActive) ->
            if (currentToken == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "—",
                        color = theme.secondary,
                        fontSize = 24.sp,
                        fontFamily = resolvedFont.fontFamily
                    )
                }
            } else if (activeSubStyle == FastReadSubStyle.RSVP && spreadActive) {
                // Dual-Pane Spread RSVP: Left page = Optical RSVP Focal Stage, Right page = Synchronized Live Context Book Page
                val activeSlot = spreadSlots.getOrNull(currentToken.paragraphIndex)
                val activePageIdx = activeSlot?.pageIdx ?: 0
                val activePage = pages.getOrNull(activePageIdx)
                val totalPages = pages.size.coerceAtLeast(1)
                val pct = (((activePageIdx + 1).toFloat() / totalPages) * 100f).roundToInt()

                AssistSpreadBookFrame(
                    leftHeader = bookTitle.ifBlank { stringResource(R.string.doc_fast_read_rsvp) },
                    rightHeader = stringResource(R.string.doc_rsvp_context_page),
                    leftFooter = "$wpm WPM",
                    rightFooter = "${activePageIdx + 1}/$totalPages · $pct%",
                    theme = theme,
                    marginTopDp = marginTopDp.coerceAtMost(24.dp),
                    marginBottomDp = 6.dp,
                    marginLeftDp = marginLeftDp,
                    marginRightDp = marginRightDp,
                    leftContent = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 5.dp)
                                            .width(2.5.dp)
                                            .height(12.dp)
                                            .clip(CircleShape)
                                            .background(highlightColor.copy(alpha = 0.9f))
                                    )
                                    HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                                }

                                Spacer(Modifier.height(20.dp))

                                val word = currentToken.text
                                val pivot = currentToken.orpIndex.coerceIn(0, word.lastIndex)
                                val annotatedWord = remember(word, pivot, theme.text, highlightColor) {
                                    buildAnnotatedString {
                                        if (pivot > 0) append(word.substring(0, pivot))
                                        pushStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.ExtraBold))
                                        append(word[pivot])
                                        pop()
                                        if (pivot + 1 < word.length) append(word.substring(pivot + 1))
                                    }
                                }
                                WeightedReaderText(
                                    text = annotatedWord,
                                    style = TextStyle(
                                        fontSize = (spreadFontSizeSp * 1.75f).coerceIn(22f, 40f).sp,
                                        color = theme.text,
                                        textAlign = TextAlign.Center
                                    ),
                                    resolvedFont = resolvedFont,
                                    targetWeight = maxOf(fontWeight, 500),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                )

                                Spacer(Modifier.height(20.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 5.dp)
                                            .width(2.5.dp)
                                            .height(12.dp)
                                            .clip(CircleShape)
                                            .background(highlightColor.copy(alpha = 0.9f))
                                    )
                                    HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                                }
                            }
                        }
                    },
                    rightContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            activePage?.blocks?.forEachIndexed { bIdx, block ->
                                if (block is RenderBlock.TextBlock) {
                                    val slot = spreadSlotByPageBlock[activePageIdx to bIdx] ?: return@forEachIndexed
                                    val pIdx = slot.flatIdx
                                    val paraText = effectiveParagraphs.getOrNull(pIdx).orEmpty()
                                    FastReadGuidedParagraphRow(
                                        pIdx = pIdx,
                                        paraText = paraText,
                                        isActivePara = pIdx == currentToken.paragraphIndex,
                                        currentToken = currentToken,
                                        safeIndex = safeIndex,
                                        indexedParaTokens = tokensByParagraph[pIdx].orEmpty(),
                                        paraLayout = guidedLayouts[pIdx],
                                        theme = theme,
                                        highlightColor = highlightColor,
                                        blurSurrounding = blurSurrounding,
                                        fontSizeSp = spreadFontSizeSp,
                                        lineHeightMult = lineHeightMult,
                                        resolvedFont = resolvedFont,
                                        fontWeight = fontWeight,
                                        firstLineIndentEm = firstLineIndentEm,
                                        isHeading = block.isHeading,
                                        isContinuationSlice = block.isContinuationSlice,
                                        compactInset = true,
                                        onTextLayout = { lr -> guidedLayouts[pIdx] = lr }
                                    )
                                }
                            }
                        }
                    }
                )
            } else if (activeSubStyle == FastReadSubStyle.RSVP) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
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
                                    .width(2.5.dp)
                                    .height(13.dp)
                                    .clip(CircleShape)
                                    .background(highlightColor.copy(alpha = 0.9f))
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                        }

                        Spacer(Modifier.height(26.dp))

                        // Center RSVP word with customizable highlight color ORP pivot letter
                        val word = currentToken.text
                        val pivot = currentToken.orpIndex.coerceIn(0, word.lastIndex)
                        val annotatedWord = remember(word, pivot, theme.text, highlightColor) {
                            buildAnnotatedString {
                                if (pivot > 0) append(word.substring(0, pivot))
                                pushStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.ExtraBold))
                                append(word[pivot])
                                pop()
                                if (pivot + 1 < word.length) append(word.substring(pivot + 1))
                            }
                        }
                        WeightedReaderText(
                            text = annotatedWord,
                            style = TextStyle(
                                fontSize = (fontSizeSp * 1.95f).coerceIn(28f, 52f).sp,
                                color = theme.text,
                                textAlign = TextAlign.Center
                            ),
                            resolvedFont = resolvedFont,
                            targetWeight = maxOf(fontWeight, 500),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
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
                                    .width(2.5.dp)
                                    .height(13.dp)
                                    .clip(CircleShape)
                                    .background(highlightColor.copy(alpha = 0.9f))
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = theme.divider)
                        }

                        Spacer(Modifier.height(24.dp))

                        // Context paragraph strip showing current token position
                        val activePara = effectiveParagraphs.getOrNull(currentToken.paragraphIndex).orEmpty()
                        if (activePara.isNotEmpty()) {
                            val contextAnnotated = remember(
                                activePara,
                                currentToken,
                                highlightColor,
                                theme.text,
                                theme.secondary,
                                blurSurrounding
                            ) {
                                buildAnnotatedString {
                                    val s = currentToken.startOffsetInParagraph.coerceIn(0, activePara.length)
                                    val e = currentToken.endOffsetInParagraph.coerceIn(s, activePara.length)
                                    val preAlpha = if (blurSurrounding) 0.34f else 0.76f
                                    val postAlpha = if (blurSurrounding) 0.24f else 0.66f
                                    pushStyle(SpanStyle(color = theme.secondary.copy(alpha = preAlpha)))
                                    append(activePara.substring(0, s))
                                    pop()
                                    pushStyle(
                                        SpanStyle(
                                            color = theme.text,
                                            fontWeight = FontWeight.Bold,
                                            background = highlightColor.copy(alpha = if (theme.isDark) 0.34f else 0.26f)
                                        )
                                    )
                                    append(activePara.substring(s, e))
                                    pop()
                                    pushStyle(SpanStyle(color = theme.secondary.copy(alpha = postAlpha)))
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
                                    fontFamily = resolvedFont.fontFamily,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
            } else if (spreadActive) {
                // Two-Column Open-Book Guided Bionic Fast Read:
                // Glides word-by-word down left page → crosses book spine to right page → auto-flips spread!
                val activeSlot = spreadSlots.getOrNull(currentToken.paragraphIndex)
                val activeSpreadIdx = (activeSlot?.pageIdx ?: 0) / 2
                val totalPages = pages.size.coerceAtLeast(1)

                AnimatedContent(
                    targetState = activeSpreadIdx,
                    transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                    modifier = Modifier.fillMaxSize(),
                    label = "bionicSpreadTurn"
                ) { sIdx ->
                    val lIdx = sIdx * 2
                    val rIdx = lIdx + 1
                    val leftPage = pages.getOrNull(lIdx)
                    val rightPage = pages.getOrNull(rIdx)
                    val rightFooter = if (rIdx < pages.size) {
                        val pct = (((rIdx + 1).toFloat() / totalPages) * 100f).roundToInt()
                        "${rIdx + 1} · $pct%"
                    } else ""

                    @Composable
                    fun SpreadBionicPage(pageIdx: Int, page: ReaderPage?) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            page?.blocks?.forEachIndexed { bIdx, block ->
                                if (block is RenderBlock.TextBlock) {
                                    val slot = spreadSlotByPageBlock[pageIdx to bIdx] ?: return@forEachIndexed
                                    val pIdx = slot.flatIdx
                                    val paraText = effectiveParagraphs.getOrNull(pIdx).orEmpty()
                                    FastReadGuidedParagraphRow(
                                        pIdx = pIdx,
                                        paraText = paraText,
                                        isActivePara = pIdx == currentToken.paragraphIndex,
                                        currentToken = currentToken,
                                        safeIndex = safeIndex,
                                        indexedParaTokens = tokensByParagraph[pIdx].orEmpty(),
                                        paraLayout = guidedLayouts[pIdx],
                                        theme = theme,
                                        highlightColor = highlightColor,
                                        blurSurrounding = blurSurrounding,
                                        fontSizeSp = spreadFontSizeSp,
                                        lineHeightMult = lineHeightMult,
                                        resolvedFont = resolvedFont,
                                        fontWeight = fontWeight,
                                        firstLineIndentEm = firstLineIndentEm,
                                        isHeading = block.isHeading,
                                        isContinuationSlice = block.isContinuationSlice,
                                        compactInset = true,
                                        onTextLayout = { lr -> guidedLayouts[pIdx] = lr }
                                    )
                                }
                            }
                        }
                    }

                    AssistSpreadBookFrame(
                        leftHeader = bookTitle,
                        rightHeader = chapterSubtitle.orEmpty().ifBlank { bookTitle },
                        leftFooter = "${lIdx + 1}",
                        rightFooter = rightFooter,
                        theme = theme,
                        marginTopDp = marginTopDp.coerceAtMost(24.dp),
                        marginBottomDp = 6.dp,
                        marginLeftDp = marginLeftDp,
                        marginRightDp = marginRightDp,
                        leftContent = { SpreadBionicPage(lIdx, leftPage) },
                        rightContent = { SpreadBionicPage(rIdx, rightPage) }
                    )
                }
            } else {
                // Full-document Single-Column Guided Fast Read (引导快读)
                LazyColumn(
                    state = guidedListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(effectiveParagraphs, key = { pIdx, _ -> "fr_guided_$pIdx" }) { pIdx, paraText ->
                        val sourceBlock = textBlocks.getOrNull(pIdx)
                        FastReadGuidedParagraphRow(
                            pIdx = pIdx,
                            paraText = paraText,
                            isActivePara = pIdx == currentToken.paragraphIndex,
                            currentToken = currentToken,
                            safeIndex = safeIndex,
                            indexedParaTokens = tokensByParagraph[pIdx].orEmpty(),
                            paraLayout = guidedLayouts[pIdx],
                            theme = theme,
                            highlightColor = highlightColor,
                            blurSurrounding = blurSurrounding,
                            fontSizeSp = fontSizeSp + 0.5f,
                            lineHeightMult = lineHeightMult,
                            resolvedFont = resolvedFont,
                            fontWeight = fontWeight,
                            firstLineIndentEm = firstLineIndentEm,
                            isHeading = sourceBlock?.isHeading == true,
                            isContinuationSlice = sourceBlock?.isContinuationSlice == true,
                            compactInset = false,
                            onTextLayout = { lr -> guidedLayouts[pIdx] = lr }
                        )
                    }
                }
            }
        }

        // Progress bar + remaining time (fades out cleanly while main menu overlay is shown, preserving layout height)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = chromeAlpha }
                .onSizeChanged { if (it.height > 0) bottomChromePx = it.height },
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
                color = highlightColor,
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
                val playScale by animateFloatAsState(
                    targetValue = if (isPlaying) 1.06f else 1f,
                    animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                    label = "frPlayScale"
                )
                Surface(
                    onClick = {
                        if (safeIndex >= tokens.lastIndex && !isPlaying) tokenIndex = 0
                        isPlaying = !isPlaying
                    },
                    shape = CircleShape,
                    color = highlightColor,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .size(54.dp)
                        .graphicsLayer {
                            scaleX = playScale
                            scaleY = playScale
                        }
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
                    color = highlightColor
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
                        thumbColor = highlightColor,
                        activeTrackColor = highlightColor,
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
                    val selected = abs(wpm - preset) <= 15
                    Surface(
                        onClick = { onWpmChange(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) highlightColor.copy(alpha = 0.16f) else theme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.25.dp else 0.75.dp,
                            color = if (selected) highlightColor else theme.divider
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "$preset",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) highlightColor else theme.secondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FastReadGuidedParagraphRow(
    pIdx: Int,
    paraText: String,
    isActivePara: Boolean,
    currentToken: DocumentFastReadEngine.FastReadToken,
    safeIndex: Int,
    indexedParaTokens: List<IndexedValue<DocumentFastReadEngine.FastReadToken>>,
    paraLayout: TextLayoutResult?,
    theme: AppleBooksTheme,
    highlightColor: Color,
    blurSurrounding: Boolean,
    fontSizeSp: Float,
    lineHeightMult: Float,
    resolvedFont: ResolvedReaderFont,
    fontWeight: Int,
    firstLineIndentEm: Float = 0f,
    isHeading: Boolean = false,
    isContinuationSlice: Boolean = false,
    compactInset: Boolean,
    onTextLayout: (TextLayoutResult) -> Unit
) {
    val density = LocalDensity.current
    val pillCornerPx = with(density) { (if (compactInset) 5.dp else 6.dp).toPx() }
    val pillPadX = with(density) { (if (compactInset) 2.dp else 3.dp).toPx() }
    val pillPadY = with(density) { (if (compactInset) 1.dp else 1.5.dp).toPx() }

    val targetAlpha = when {
        isActivePara -> 1f
        blurSurrounding -> 0.27f
        else -> 0.82f
    }
    val animAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(240),
        label = "frGuidedAlpha"
    )
    val targetBlur = if (!isActivePara && blurSurrounding) (if (compactInset) 2.2.dp else 2.8.dp) else 0.dp
    val animBlur by animateDpAsState(
        targetValue = targetBlur,
        animationSpec = tween(240),
        label = "frGuidedBlur"
    )
    val targetScale = if (!isActivePara && blurSurrounding) 0.985f else 1f
    val animScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(240),
        label = "frGuidedScale"
    )
    val cardBg by animateColorAsState(
        targetValue = if (isActivePara) {
            highlightColor.copy(alpha = if (theme.isDark) 0.09f else 0.06f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(240),
        label = "frGuidedCardBg"
    )

    val tokenBox = remember(isActivePara, paraLayout, currentToken, paraText.length) {
        if (!isActivePara || paraLayout == null || paraText.isEmpty()) {
            null
        } else {
            val s = currentToken.startOffsetInParagraph.coerceIn(0, paraText.lastIndex)
            val e = (currentToken.endOffsetInParagraph - 1).coerceIn(s, paraText.lastIndex)
            runCatching {
                val sLine = paraLayout.getLineForOffset(s)
                val eLine = paraLayout.getLineForOffset(e)
                if (sLine == eLine) {
                    val bStart = paraLayout.getBoundingBox(s)
                    val bEnd = paraLayout.getBoundingBox(e)
                    listOf(
                        Offset(minOf(bStart.left, bEnd.left), paraLayout.getLineTop(sLine)) to
                            Size(
                                (maxOf(bStart.right, bEnd.right) - minOf(bStart.left, bEnd.left)).coerceAtLeast(8f),
                                (paraLayout.getLineBottom(sLine) - paraLayout.getLineTop(sLine)).coerceAtLeast(8f)
                            )
                    )
                } else {
                    (sLine..eLine).map { ln ->
                        val segLeft = if (ln == sLine) paraLayout.getBoundingBox(s).left else paraLayout.getLineLeft(ln)
                        val segRight = if (ln == eLine) paraLayout.getBoundingBox(e).right else paraLayout.getLineRight(ln)
                        Offset(segLeft, paraLayout.getLineTop(ln)) to
                            Size(
                                (segRight - segLeft).coerceAtLeast(8f),
                                (paraLayout.getLineBottom(ln) - paraLayout.getLineTop(ln)).coerceAtLeast(8f)
                            )
                    }
                }
            }.getOrNull()
        }
    }

    val firstSeg = tokenBox?.firstOrNull()
    val animPillLeft by animateFloatAsState(
        targetValue = firstSeg?.first?.x ?: 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "frPillX"
    )
    val animPillTop by animateFloatAsState(
        targetValue = firstSeg?.first?.y ?: 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "frPillY"
    )
    val animPillW by animateFloatAsState(
        targetValue = firstSeg?.second?.width ?: 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "frPillW"
    )
    val animPillH by animateFloatAsState(
        targetValue = firstSeg?.second?.height ?: 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "frPillH"
    )

    val bionicAnnotated = remember(
        paraText,
        indexedParaTokens,
        isActivePara,
        if (isActivePara) currentToken else null,
        theme.text,
        highlightColor,
        blurSurrounding
    ) {
        buildAnnotatedString {
            var cursor = 0
            for (entry in indexedParaTokens) {
                val tok = entry.value
                val s = tok.startOffsetInParagraph.coerceIn(cursor, paraText.length)
                val e = tok.endOffsetInParagraph.coerceIn(s, paraText.length)
                if (s > cursor) {
                    val spaceAlpha = if (isActivePara && !blurSurrounding) 0.85f else 0.45f
                    pushStyle(SpanStyle(color = theme.text.copy(alpha = spaceAlpha)))
                    append(paraText.substring(cursor, s))
                    pop()
                }
                val chunk = paraText.substring(s, e)
                val isCurrent = isActivePara &&
                    tok.startOffsetInParagraph == currentToken.startOffsetInParagraph &&
                    tok.endOffsetInParagraph == currentToken.endOffsetInParagraph
                val leadLen = DocumentFastReadEngine.bionicLeadLength(chunk).coerceIn(0, chunk.length)
                val baseAlpha = when {
                    isCurrent -> 1f
                    !isActivePara -> if (blurSurrounding) 0.82f else 0.94f
                    blurSurrounding -> when {
                        tok.startOffsetInParagraph < currentToken.startOffsetInParagraph -> 0.34f
                        abs(entry.index - safeIndex) <= 2 -> 0.64f
                        else -> 0.38f
                    }
                    else -> when {
                        tok.startOffsetInParagraph < currentToken.startOffsetInParagraph -> 0.74f
                        else -> 0.94f
                    }
                }
                val tokenColor = if (isCurrent) {
                    theme.text
                } else {
                    theme.text.copy(alpha = baseAlpha)
                }
                if (leadLen > 0) {
                    pushStyle(
                        SpanStyle(
                            color = tokenColor,
                            fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Bold
                        )
                    )
                    append(chunk.substring(0, leadLen))
                    pop()
                }
                if (leadLen < chunk.length) {
                    pushStyle(
                        SpanStyle(
                            color = if (isCurrent) theme.text else theme.text.copy(alpha = baseAlpha * 0.84f),
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                    append(chunk.substring(leadLen))
                    pop()
                }
                cursor = e
            }
            if (cursor < paraText.length) {
                append(paraText.substring(cursor))
            }
        }
    }

    val textIndent = computeParagraphTextIndent(
        fontSizeSp = fontSizeSp,
        firstLineIndentEm = firstLineIndentEm,
        isHeading = isHeading,
        isContinuationSlice = isContinuationSlice
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = animScale
                scaleY = animScale
            }
            .softSurroundingBlur(animBlur)
            .alpha(animAlpha)
            .clip(RoundedCornerShape(if (compactInset) 10.dp else 14.dp))
            .background(cardBg)
            .padding(
                horizontal = if (isActivePara) (if (compactInset) 7.dp else 12.dp) else (if (compactInset) 2.dp else 6.dp),
                vertical = if (isActivePara) (if (compactInset) 6.dp else 10.dp) else (if (compactInset) 2.dp else 4.dp)
            ),
        verticalAlignment = Alignment.Top
    ) {
        if (isActivePara) {
            Box(
                modifier = Modifier
                    .padding(top = 3.dp, end = if (compactInset) 6.dp else 9.dp)
                    .width(if (compactInset) 2.5.dp else 3.dp)
                    .height(if (compactInset) 18.dp else 22.dp)
                    .clip(CircleShape)
                    .background(highlightColor)
            )
        }
        WeightedReaderText(
            text = bionicAnnotated,
            style = TextStyle(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * lineHeightMult).sp,
                color = theme.text,
                textIndent = textIndent
            ),
            resolvedFont = resolvedFont,
            targetWeight = fontWeight,
            onTextLayout = onTextLayout,
            modifier = Modifier
                .weight(1f)
                .drawBehind {
                    if (isActivePara && tokenBox != null) {
                        val fill = highlightColor.copy(alpha = if (theme.isDark) 0.34f else 0.25f)
                        if (tokenBox.size == 1 && animPillW > 1f && animPillH > 1f) {
                            drawRoundRect(
                                color = fill,
                                topLeft = Offset(animPillLeft - pillPadX, animPillTop - pillPadY),
                                size = Size(animPillW + pillPadX * 2f, animPillH + pillPadY * 2f),
                                cornerRadius = CornerRadius(pillCornerPx, pillCornerPx)
                            )
                        } else {
                            tokenBox.forEach { (topLeft, segSize) ->
                                drawRoundRect(
                                    color = fill,
                                    topLeft = Offset(topLeft.x - pillPadX, topLeft.y - pillPadY),
                                    size = Size(segSize.width + pillPadX * 2f, segSize.height + pillPadY * 2f),
                                    cornerRadius = CornerRadius(pillCornerPx, pillCornerPx)
                                )
                            }
                        }
                    }
                }
        )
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

            // 1) Apple Books Font Size A- / A+ Capsule + Custom Font Weight Control
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = theme.surface,
                border = BorderStroke(0.75.dp, theme.divider),
                modifier = Modifier.fillMaxWidth()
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
                            text = "A-",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (readerPrefs.fontSizeSp > 13f) theme.text else theme.secondary.copy(alpha = 0.4f)
                        )
                    }
                    Box(modifier = Modifier.width(1.dp).height(22.dp).background(theme.divider))
                    Text(
                        text = "${readerPrefs.fontSizeSp.roundToInt()} sp",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.secondary,
                        modifier = Modifier.padding(horizontal = 16.dp)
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
                            text = "A+",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (readerPrefs.fontSizeSp < 30f) theme.text else theme.secondary.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            // 1.5) Custom Font Weight (100–900 continuous steps + live font preview + quick presets)
            val previewResolvedFont = remember(readerPrefs.fontId, readerPrefs.fontWeight, customFonts) {
                ReaderFontManager.resolveFont(context, readerPrefs.fontId, readerPrefs.fontWeight)
            }
            val weightLabelRes = when {
                readerPrefs.fontWeight <= 250 -> R.string.doc_weight_thin
                readerPrefs.fontWeight <= 350 -> R.string.doc_weight_light
                readerPrefs.fontWeight <= 450 -> R.string.doc_weight_regular
                readerPrefs.fontWeight <= 550 -> R.string.doc_weight_medium
                readerPrefs.fontWeight <= 650 -> R.string.doc_weight_semibold
                readerPrefs.fontWeight <= 750 -> R.string.doc_weight_bold
                else -> R.string.doc_weight_heavy
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = theme.surface,
                border = BorderStroke(0.75.dp, theme.divider),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.doc_font_weight),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.text
                            )
                            Text(
                                text = "${stringResource(weightLabelRes)} · ${readerPrefs.fontWeight}",
                                fontSize = 11.5.sp,
                                color = theme.accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        WeightedReaderText(
                            text = AnnotatedString(stringResource(R.string.doc_font_weight_preview)),
                            style = TextStyle(fontSize = 14.sp, color = theme.text),
                            resolvedFont = previewResolvedFont,
                            targetWeight = readerPrefs.fontWeight,
                            matchWidth = false,
                            maxLines = 1
                        )
                    }
                    Slider(
                        value = readerPrefs.fontWeight.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 50f).roundToInt() * 50)
                                .coerceIn(ReaderPreferences.MIN_FONT_WEIGHT, ReaderPreferences.MAX_FONT_WEIGHT)
                            if (snapped != readerPrefs.fontWeight) {
                                onUpdatePrefs(readerPrefs.copy(fontWeight = snapped))
                            }
                        },
                        valueRange = ReaderPreferences.MIN_FONT_WEIGHT.toFloat()..ReaderPreferences.MAX_FONT_WEIGHT.toFloat(),
                        steps = 15,
                        colors = SliderDefaults.colors(
                            thumbColor = theme.accent,
                            activeTrackColor = theme.accent,
                            inactiveTrackColor = theme.divider
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(300, 400, 500, 600, 700, 900).forEach { presetWeight ->
                            val selected = readerPrefs.fontWeight == presetWeight
                            Surface(
                                onClick = { onUpdatePrefs(readerPrefs.copy(fontWeight = presetWeight)) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.bg.copy(alpha = 0.5f),
                                border = BorderStroke(
                                    width = if (selected) 1.25.dp else 0.75.dp,
                                    color = if (selected) theme.accent else theme.divider
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "$presetWeight",
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) theme.accent else theme.secondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 5.dp)
                                )
                            }
                        }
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

            // 3) Reading Modes (2 rows × 3 cards: Single / Double / Scroll / Paragraph / Line Guide / Fast Read)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.doc_reading_mode),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.secondary
                )
                val modeRows = remember { ReaderLayoutMode.entries.chunked(3) }
                modeRows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { mode ->
                            val selected = mode == activeLayout
                            Surface(
                                onClick = {
                                    val isAssist = mode == ReaderLayoutMode.PARAGRAPH ||
                                        mode == ReaderLayoutMode.LINE_GUIDE ||
                                        mode == ReaderLayoutMode.FAST_READ
                                    val nextAssistDouble = when {
                                        isAssist && activeLayout == ReaderLayoutMode.DOUBLE_PAGE -> true
                                        mode == ReaderLayoutMode.DOUBLE_PAGE -> true
                                        else -> readerPrefs.assistDoublePage
                                    }
                                    onUpdatePrefs(
                                        readerPrefs.copy(
                                            layoutModeName = mode.name,
                                            assistDoublePage = nextAssistDouble
                                        )
                                    )
                                },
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
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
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
                                        fontSize = 11.sp,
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
                if (activeLayout == ReaderLayoutMode.PARAGRAPH ||
                    activeLayout == ReaderLayoutMode.LINE_GUIDE ||
                    activeLayout == ReaderLayoutMode.FAST_READ
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = theme.surface,
                        border = BorderStroke(0.75.dp, theme.divider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoStories,
                                    contentDescription = null,
                                    tint = if (readerPrefs.assistDoublePage) theme.accent else theme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.doc_assist_double_page),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = theme.text
                                )
                            }
                            Switch(
                                checked = readerPrefs.assistDoublePage,
                                onCheckedChange = {
                                    onUpdatePrefs(readerPrefs.copy(assistDoublePage = it))
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = theme.accent
                                )
                            )
                        }
                    }
                }
            }

            // 3.5) Highlight Color & Surrounding Blur (Guided Fast Read + Line Guide)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.doc_highlight_and_focus),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.secondary
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.doc_highlight_color),
                                fontSize = 13.sp,
                                color = theme.text
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                READER_HIGHLIGHT_SWATCHES.forEach { argb ->
                                    val selected = readerPrefs.fastReadHighlightColorArgb == argb
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(
                                                width = if (selected) 2.dp else 0.75.dp,
                                                color = if (selected) Color.White else theme.divider,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                onUpdatePrefs(readerPrefs.copy(fastReadHighlightColorArgb = argb))
                                            }
                                    ) {
                                        if (selected) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = theme.divider, thickness = 0.5.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = stringResource(R.string.doc_surrounding_blur),
                                    fontSize = 13.sp,
                                    color = theme.text
                                )
                                Text(
                                    text = stringResource(R.string.doc_surrounding_blur_desc),
                                    fontSize = 11.sp,
                                    color = theme.secondary
                                )
                            }
                            Switch(
                                checked = readerPrefs.fastReadBlurSurrounding,
                                onCheckedChange = {
                                    onUpdatePrefs(readerPrefs.copy(fastReadBlurSurrounding = it))
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Color(readerPrefs.fastReadHighlightColorArgb)
                                )
                            )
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

                // 4.5) Bilingual Translation Style (style presets, accent color, relative font scale + live preview)
                val activeBilingualStyle = BilingualTranslationStyle.fromStored(readerPrefs.bilingualStyleName)
                val bilingualSpec = BilingualStyleSpec(
                    style = activeBilingualStyle,
                    accentColorArgb = readerPrefs.bilingualAccentColorArgb,
                    fontScale = readerPrefs.bilingualFontScale
                )
                var bilingualStyleExpanded by remember(activeTransMode) {
                    mutableStateOf(activeTransMode == ReaderTranslationViewMode.BILINGUAL)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { bilingualStyleExpanded = !bilingualStyleExpanded }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.doc_bilingual_style_title),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.text
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(activeBilingualStyle.labelRes),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = theme.accent
                                )
                                Icon(
                                    imageVector = if (bilingualStyleExpanded) {
                                        Icons.Default.KeyboardArrowUp
                                    } else {
                                        Icons.Default.KeyboardArrowDown
                                    },
                                    contentDescription = null,
                                    tint = theme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (bilingualStyleExpanded) {
                            // Live bilingual preview card
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = theme.bg,
                                border = BorderStroke(0.75.dp, theme.divider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    WeightedReaderText(
                                        text = AnnotatedString(stringResource(R.string.doc_bilingual_preview_original)),
                                        style = TextStyle(
                                            fontSize = 13.5.sp,
                                            lineHeight = 19.sp,
                                            color = theme.text
                                        ),
                                        resolvedFont = previewResolvedFont,
                                        targetWeight = readerPrefs.fontWeight,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    BilingualStyledTranslationText(
                                        annotatedText = AnnotatedString(
                                            stringResource(R.string.doc_bilingual_preview_translated)
                                        ),
                                        baseStyle = TextStyle(
                                            fontSize = 13.5.sp,
                                            lineHeight = 19.sp,
                                            color = theme.text
                                        ),
                                        resolvedFont = previewResolvedFont,
                                        targetWeight = readerPrefs.fontWeight,
                                        theme = theme,
                                        spec = bilingualSpec,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            // 2×3 Style Selector
                            val styleRows = remember { BilingualTranslationStyle.entries.chunked(3) }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                styleRows.forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        row.forEach { st ->
                                            val selected = st == activeBilingualStyle
                                            Surface(
                                                onClick = {
                                                    onUpdatePrefs(readerPrefs.copy(bilingualStyleName = st.name))
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.bg.copy(alpha = 0.5f),
                                                border = BorderStroke(
                                                    width = if (selected) 1.35.dp else 0.75.dp,
                                                    color = if (selected) theme.accent else theme.divider
                                                ),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = stringResource(st.labelRes),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) theme.accent else theme.text,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Accent color swatches (Follow Theme + palette)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.doc_bilingual_style_color),
                                    fontSize = 12.sp,
                                    color = theme.secondary
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val followSelected = readerPrefs.bilingualAccentColorArgb == 0L
                                    Surface(
                                        onClick = {
                                            onUpdatePrefs(readerPrefs.copy(bilingualAccentColorArgb = 0L))
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (followSelected) theme.accent.copy(alpha = 0.18f) else theme.bg.copy(alpha = 0.6f),
                                        border = BorderStroke(
                                            width = if (followSelected) 1.25.dp else 0.75.dp,
                                            color = if (followSelected) theme.accent else theme.divider
                                        )
                                    ) {
                                        Text(
                                            text = stringResource(R.string.doc_bilingual_style_follow_theme),
                                            fontSize = 10.5.sp,
                                            fontWeight = if (followSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (followSelected) theme.accent else theme.secondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                    READER_HIGHLIGHT_SWATCHES.forEach { argb ->
                                        val selected = readerPrefs.bilingualAccentColorArgb == argb
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb))
                                                .border(
                                                    width = if (selected) 2.dp else 0.75.dp,
                                                    color = if (selected) Color.White else theme.divider,
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    onUpdatePrefs(readerPrefs.copy(bilingualAccentColorArgb = argb))
                                                }
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Relative translation font scale slider + quick presets
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.doc_bilingual_style_scale),
                                        fontSize = 12.sp,
                                        color = theme.secondary
                                    )
                                    Text(
                                        text = "${(bilingualSpec.clampedFontScale * 100f).roundToInt()}%",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.accent
                                    )
                                }
                                Slider(
                                    value = bilingualSpec.clampedFontScale,
                                    onValueChange = { raw ->
                                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(
                                            ReaderPreferences.MIN_BILINGUAL_FONT_SCALE,
                                            ReaderPreferences.MAX_BILINGUAL_FONT_SCALE
                                        )
                                        if (abs(snapped - readerPrefs.bilingualFontScale) > 0.001f) {
                                            onUpdatePrefs(readerPrefs.copy(bilingualFontScale = snapped))
                                        }
                                    },
                                    valueRange = ReaderPreferences.MIN_BILINGUAL_FONT_SCALE..ReaderPreferences.MAX_BILINGUAL_FONT_SCALE,
                                    steps = 6,
                                    colors = SliderDefaults.colors(
                                        thumbColor = theme.accent,
                                        activeTrackColor = theme.accent,
                                        inactiveTrackColor = theme.divider
                                    )
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(0.85f, 0.95f, 1.00f, 1.05f).forEach { presetScale ->
                                        val selected = abs(bilingualSpec.clampedFontScale - presetScale) < 0.02f
                                        Surface(
                                            onClick = { onUpdatePrefs(readerPrefs.copy(bilingualFontScale = presetScale)) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.bg.copy(alpha = 0.5f),
                                            border = BorderStroke(
                                                width = if (selected) 1.25.dp else 0.75.dp,
                                                color = if (selected) theme.accent else theme.divider
                                            ),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = "${(presetScale * 100f).roundToInt()}%",
                                                fontSize = 11.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) theme.accent else theme.secondary,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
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

            // 6) Line Spacing + First-Line Indent + Page Margins + Alignment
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

                // First-Line Paragraph Indentation (0–4 em, 0.5 steps + quick presets)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surface,
                    border = BorderStroke(0.75.dp, theme.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.doc_first_line_indent),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.text
                            )
                            val indentValueText = if (readerPrefs.firstLineIndentEm <= 0.01f) {
                                stringResource(R.string.doc_first_line_indent_off)
                            } else {
                                val formatted = if (abs(readerPrefs.firstLineIndentEm - readerPrefs.firstLineIndentEm.roundToInt()) < 0.05f) {
                                    "${readerPrefs.firstLineIndentEm.roundToInt()}"
                                } else {
                                    String.format(java.util.Locale.ROOT, "%.1f", readerPrefs.firstLineIndentEm)
                                }
                                stringResource(R.string.doc_first_line_indent_value, formatted)
                            }
                            Text(
                                text = indentValueText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (readerPrefs.firstLineIndentEm > 0.01f) theme.accent else theme.secondary
                            )
                        }
                        Slider(
                            value = readerPrefs.firstLineIndentEm.coerceIn(
                                ReaderPreferences.MIN_FIRST_LINE_INDENT_EM,
                                ReaderPreferences.MAX_FIRST_LINE_INDENT_EM
                            ),
                            onValueChange = { raw ->
                                val snapped = ((raw * 2f).roundToInt() / 2f).coerceIn(
                                    ReaderPreferences.MIN_FIRST_LINE_INDENT_EM,
                                    ReaderPreferences.MAX_FIRST_LINE_INDENT_EM
                                )
                                if (abs(snapped - readerPrefs.firstLineIndentEm) > 0.01f) {
                                    onUpdatePrefs(readerPrefs.copy(firstLineIndentEm = snapped))
                                }
                            },
                            valueRange = ReaderPreferences.MIN_FIRST_LINE_INDENT_EM..ReaderPreferences.MAX_FIRST_LINE_INDENT_EM,
                            steps = 7,
                            colors = SliderDefaults.colors(
                                thumbColor = theme.accent,
                                activeTrackColor = theme.accent,
                                inactiveTrackColor = theme.divider
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0, 1, 2, 3, 4).forEach { presetEm ->
                                val selected = abs(readerPrefs.firstLineIndentEm - presetEm.toFloat()) < 0.1f
                                Surface(
                                    onClick = {
                                        onUpdatePrefs(readerPrefs.copy(firstLineIndentEm = presetEm.toFloat()))
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) theme.accent.copy(alpha = 0.16f) else theme.bg.copy(alpha = 0.5f),
                                    border = BorderStroke(
                                        width = if (selected) 1.25.dp else 0.75.dp,
                                        color = if (selected) theme.accent else theme.divider
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (presetEm == 0) {
                                            stringResource(R.string.doc_first_line_indent_off)
                                        } else {
                                            stringResource(R.string.doc_first_line_indent_preset_em, presetEm)
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) theme.accent else theme.secondary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.padding(vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4-Side Independent Page Margins (Top / Bottom / Left / Right)
                val marginsCustomized =
                    readerPrefs.marginTopDp.roundToInt() != ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP.roundToInt() ||
                        readerPrefs.marginBottomDp.roundToInt() != ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP.roundToInt() ||
                        readerPrefs.marginLeftDp.roundToInt() != ReaderPreferences.DEFAULT_MARGIN_HORIZONTAL_DP.roundToInt() ||
                        readerPrefs.marginRightDp.roundToInt() != ReaderPreferences.DEFAULT_MARGIN_HORIZONTAL_DP.roundToInt()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.doc_margins),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.text
                        )
                        if (marginsCustomized) {
                            Text(
                                text = stringResource(R.string.doc_margins_reset),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onUpdatePrefs(
                                            readerPrefs.copy(
                                                marginTopDp = ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP,
                                                marginBottomDp = ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP,
                                                marginLeftDp = ReaderPreferences.DEFAULT_MARGIN_HORIZONTAL_DP,
                                                marginRightDp = ReaderPreferences.DEFAULT_MARGIN_HORIZONTAL_DP
                                            )
                                        )
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = theme.surface,
                        border = BorderStroke(0.75.dp, theme.divider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            MarginSliderRow(
                                label = stringResource(R.string.doc_margin_top),
                                valueDp = readerPrefs.marginTopDp,
                                range = ReaderPreferences.MIN_MARGIN_VERTICAL_DP..ReaderPreferences.MAX_MARGIN_DP,
                                theme = theme,
                                onValueChange = { onUpdatePrefs(readerPrefs.copy(marginTopDp = it.roundToInt().toFloat())) }
                            )
                            MarginSliderRow(
                                label = stringResource(R.string.doc_margin_bottom),
                                valueDp = readerPrefs.marginBottomDp,
                                range = ReaderPreferences.MIN_MARGIN_VERTICAL_DP..ReaderPreferences.MAX_MARGIN_DP,
                                theme = theme,
                                onValueChange = { onUpdatePrefs(readerPrefs.copy(marginBottomDp = it.roundToInt().toFloat())) }
                            )
                            MarginSliderRow(
                                label = stringResource(R.string.doc_margin_left),
                                valueDp = readerPrefs.marginLeftDp,
                                range = ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP..ReaderPreferences.MAX_MARGIN_DP,
                                theme = theme,
                                onValueChange = { onUpdatePrefs(readerPrefs.copy(marginLeftDp = it.roundToInt().toFloat())) }
                            )
                            MarginSliderRow(
                                label = stringResource(R.string.doc_margin_right),
                                valueDp = readerPrefs.marginRightDp,
                                range = ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP..ReaderPreferences.MAX_MARGIN_DP,
                                theme = theme,
                                onValueChange = { onUpdatePrefs(readerPrefs.copy(marginRightDp = it.roundToInt().toFloat())) }
                            )
                        }
                    }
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

private const val LAYOUT_CACHE_MAX_SIZE = 48
private const val LAYOUT_CACHE_KEEP_RADIUS = 24

private fun pruneLayoutMap(map: MutableMap<Int, TextLayoutResult>, centerIndex: Int) {
    if (map.size <= LAYOUT_CACHE_MAX_SIZE) return
    val keysToDrop = map.keys.filter { key -> abs(key - centerIndex) > LAYOUT_CACHE_KEEP_RADIUS }
    keysToDrop.forEach { map.remove(it) }
}

@Composable
private fun MarginSliderRow(
    label: String,
    valueDp: Float,
    range: ClosedFloatingPointRange<Float>,
    theme: AppleBooksTheme,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = theme.secondary,
            modifier = Modifier.width(34.dp),
            maxLines = 1
        )
        Slider(
            value = valueDp.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = theme.accent,
                activeTrackColor = theme.accent,
                inactiveTrackColor = theme.divider
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${valueDp.roundToInt()}dp",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = theme.text,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp),
            maxLines = 1
        )
    }
}
