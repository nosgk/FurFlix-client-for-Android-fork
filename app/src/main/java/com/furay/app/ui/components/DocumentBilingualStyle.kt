package com.furay.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furay.app.R
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.local.ResolvedReaderFont

/**
 * Visual presentation styles for translated paragraphs in Bilingual (side-by-side) reading mode.
 */
internal enum class BilingualTranslationStyle(val labelRes: Int) {
    PLAIN(R.string.doc_bilingual_style_plain),
    LEFT_BAR(R.string.doc_bilingual_style_left_bar),
    HIGHLIGHT(R.string.doc_bilingual_style_highlight),
    CARD(R.string.doc_bilingual_style_card),
    UNDERLINE(R.string.doc_bilingual_style_underline),
    ITALIC(R.string.doc_bilingual_style_italic);

    companion object {
        fun fromStored(name: String): BilingualTranslationStyle =
            entries.firstOrNull { it.name == name } ?: PLAIN
    }
}

/**
 * Resolved configuration for bilingual translation styling + exact pagination inset metrics.
 */
internal data class BilingualStyleSpec(
    val style: BilingualTranslationStyle = BilingualTranslationStyle.PLAIN,
    val accentColorArgb: Long = ReaderPreferences.DEFAULT_BILINGUAL_ACCENT_COLOR_ARGB,
    val fontScale: Float = ReaderPreferences.DEFAULT_BILINGUAL_FONT_SCALE
) {
    val clampedFontScale: Float
        get() = fontScale.coerceIn(
            ReaderPreferences.MIN_BILINGUAL_FONT_SCALE,
            ReaderPreferences.MAX_BILINGUAL_FONT_SCALE
        )

    fun resolveAccent(theme: AppleBooksTheme): Color =
        if (accentColorArgb == 0L) theme.accent else Color(accentColorArgb)

    fun effectiveFontSp(baseSp: Float): Float =
        (baseSp * clampedFontScale).coerceAtLeast(11f)

    /** Horizontal padding (start + end) consumed by bilingual decoration in dp. */
    fun horizontalInsetDp(): Float = when (style) {
        BilingualTranslationStyle.PLAIN,
        BilingualTranslationStyle.UNDERLINE,
        BilingualTranslationStyle.ITALIC -> 0f
        BilingualTranslationStyle.LEFT_BAR -> 13f
        BilingualTranslationStyle.HIGHLIGHT -> 14f
        BilingualTranslationStyle.CARD -> 20f
    }

    /** Extra vertical padding (top + bottom) consumed by bilingual decoration in dp. */
    fun verticalInsetDp(): Float = when (style) {
        BilingualTranslationStyle.PLAIN,
        BilingualTranslationStyle.ITALIC -> 0f
        BilingualTranslationStyle.LEFT_BAR -> 4f
        BilingualTranslationStyle.UNDERLINE -> 4f
        BilingualTranslationStyle.HIGHLIGHT -> 10f
        BilingualTranslationStyle.CARD -> 16f
    }
}

/**
 * Screen tap zones shared by paged reading and assist modes (Fast Read / Line Focus / Paragraph).
 */
internal enum class ReaderTapZone {
    LEFT,
    CENTER,
    RIGHT
}

internal fun classifyReaderTapZone(tapX: Float, widthPx: Int): ReaderTapZone {
    if (widthPx <= 0) return ReaderTapZone.CENTER
    val ratio = tapX / widthPx.toFloat()
    return when {
        ratio < 0.28f -> ReaderTapZone.LEFT
        ratio > 0.72f -> ReaderTapZone.RIGHT
        else -> ReaderTapZone.CENTER
    }
}

/**
 * Strips baked-in leading spaces/fullwidth spaces when explicit first-line indent is active
 * so Chinese novels with `　　` do not double-indent.
 */
internal fun normalizeParagraphForIndent(
    text: String,
    firstLineIndentEm: Float,
    isHeading: Boolean,
    isContinuationSlice: Boolean
): String {
    if (isHeading || isContinuationSlice || firstLineIndentEm <= 0.01f) return text
    return text.trimStart(' ', '\t', '\u3000')
}

/**
 * Computes Compose [TextIndent] for a paragraph in em units relative to [fontSizeSp].
 * Headings and split continuation slices never receive first-line indentation.
 */
internal fun computeParagraphTextIndent(
    fontSizeSp: Float,
    firstLineIndentEm: Float,
    isHeading: Boolean,
    isContinuationSlice: Boolean
): TextIndent {
    if (isHeading || isContinuationSlice || firstLineIndentEm <= 0.01f) return TextIndent.None
    val clamped = firstLineIndentEm.coerceIn(
        ReaderPreferences.MIN_FIRST_LINE_INDENT_EM,
        ReaderPreferences.MAX_FIRST_LINE_INDENT_EM
    )
    return TextIndent(firstLine = (fontSizeSp * clamped).sp)
}

/**
 * Renders the translated paragraph in Bilingual mode according to [spec] (plain muted text,
 * left quote accent bar, highlighter fill, tinted card, dashed underline annotation, or italic).
 */
@Composable
internal fun BilingualStyledTranslationText(
    annotatedText: AnnotatedString,
    baseStyle: TextStyle,
    resolvedFont: ResolvedReaderFont,
    targetWeight: Int,
    theme: AppleBooksTheme,
    spec: BilingualStyleSpec,
    modifier: Modifier = Modifier
) {
    val accent = spec.resolveAccent(theme)
    val hasCustomColor = spec.accentColorArgb != 0L
    val baseSp = if (baseStyle.fontSize.isSp) baseStyle.fontSize.value else 18f
    val baseLineSp = if (baseStyle.lineHeight.isSp) baseStyle.lineHeight.value else baseSp * 1.65f
    val scaledSp = spec.effectiveFontSp(baseSp)
    val scaledLineSp = (baseLineSp * spec.clampedFontScale).coerceAtLeast(scaledSp * 1.2f)
    val scaledIndent = if (baseStyle.textIndent != null && baseStyle.textIndent != TextIndent.None) {
        val rawFirst = baseStyle.textIndent?.firstLine
        if (rawFirst != null && rawFirst.isSp && rawFirst.value > 0f) {
            TextIndent(firstLine = (rawFirst.value * spec.clampedFontScale).sp)
        } else {
            TextIndent.None
        }
    } else {
        TextIndent.None
    }

    val defaultMutedColor = if (theme.isDark) theme.text.copy(alpha = 0.82f) else theme.secondary
    val styledColor = when (spec.style) {
        BilingualTranslationStyle.HIGHLIGHT,
        BilingualTranslationStyle.CARD -> theme.text.copy(alpha = if (theme.isDark) 0.94f else 0.92f)
        BilingualTranslationStyle.LEFT_BAR,
        BilingualTranslationStyle.UNDERLINE -> if (hasCustomColor) {
            theme.text.copy(alpha = if (theme.isDark) 0.90f else 0.88f)
        } else {
            defaultMutedColor
        }
        BilingualTranslationStyle.PLAIN,
        BilingualTranslationStyle.ITALIC -> if (hasCustomColor) {
            accent.copy(alpha = if (theme.isDark) 0.92f else 0.88f)
        } else {
            defaultMutedColor
        }
    }

    val effectiveStyle = baseStyle.copy(
        fontSize = scaledSp.sp,
        lineHeight = scaledLineSp.sp,
        textIndent = scaledIndent,
        color = styledColor,
        fontStyle = if (spec.style == BilingualTranslationStyle.ITALIC) FontStyle.Italic else FontStyle.Normal
    )

    when (spec.style) {
        BilingualTranslationStyle.PLAIN,
        BilingualTranslationStyle.ITALIC -> {
            WeightedReaderText(
                text = annotatedText,
                style = effectiveStyle,
                resolvedFont = resolvedFont,
                targetWeight = targetWeight,
                modifier = modifier.fillMaxWidth()
            )
        }

        BilingualTranslationStyle.LEFT_BAR -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val barW = 3.dp.toPx()
                        val insetY = 3.dp.toPx()
                        drawRoundRect(
                            color = accent.copy(alpha = if (theme.isDark) 0.86f else 0.80f),
                            topLeft = Offset(0f, insetY),
                            size = Size(barW, (size.height - insetY * 2f).coerceAtLeast(8f)),
                            cornerRadius = CornerRadius(barW, barW)
                        )
                    }
                    .padding(start = 11.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
            ) {
                WeightedReaderText(
                    text = annotatedText,
                    style = effectiveStyle,
                    resolvedFont = resolvedFont,
                    targetWeight = targetWeight,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        BilingualTranslationStyle.HIGHLIGHT -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = if (theme.isDark) 0.22f else 0.16f))
                    .padding(horizontal = 7.dp, vertical = 5.dp)
            ) {
                WeightedReaderText(
                    text = annotatedText,
                    style = effectiveStyle,
                    resolvedFont = resolvedFont,
                    targetWeight = targetWeight,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        BilingualTranslationStyle.CARD -> {
            val shape = RoundedCornerShape(10.dp)
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(accent.copy(alpha = if (theme.isDark) 0.13f else 0.08f))
                    .border(
                        width = 0.75.dp,
                        color = accent.copy(alpha = if (theme.isDark) 0.36f else 0.28f),
                        shape = shape
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                WeightedReaderText(
                    text = annotatedText,
                    style = effectiveStyle,
                    resolvedFont = resolvedFont,
                    targetWeight = targetWeight,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        BilingualTranslationStyle.UNDERLINE -> {
            var layoutResult by remember(annotatedText) { mutableStateOf<TextLayoutResult?>(null) }
            val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) }
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .drawBehind {
                        val lr = layoutResult ?: return@drawBehind
                        val strokeW = 1.4.dp.toPx()
                        val yGap = 1.dp.toPx()
                        val lineColor = accent.copy(alpha = if (theme.isDark) 0.74f else 0.68f)
                        for (ln in 0 until lr.lineCount) {
                            val left = lr.getLineLeft(ln)
                            val right = lr.getLineRight(ln)
                            if (right <= left + 1f) continue
                            val y = (lr.getLineBottom(ln) + yGap).coerceAtMost(size.height)
                            drawLine(
                                color = lineColor,
                                start = Offset(left, y),
                                end = Offset(right, y),
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round,
                                pathEffect = dashEffect
                            )
                        }
                    }
            ) {
                WeightedReaderText(
                    text = annotatedText,
                    style = effectiveStyle,
                    resolvedFont = resolvedFont,
                    targetWeight = targetWeight,
                    onTextLayout = { layoutResult = it },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
