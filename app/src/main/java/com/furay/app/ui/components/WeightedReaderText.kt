package com.furay.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.furay.app.data.local.ReaderFontManager
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.local.ResolvedReaderFont

/**
 * Custom-weight-aware reader [Text] renderer:
 * - On system fonts and OpenType Variable Fonts (`fvar` `wght`), uses native [FontWeight] / variation axes;
 * - On single-weight static `.ttf`/`.otf` fonts (such as bundled `LXGWWenKai-Medium.ttf` and most
 *   user-imported fonts where Compose ignores `FontWeight` on `LoadedFontFamily`), applies continuous
 *   vector stroke emboldening (`StrokeJoin.Round`) above the font's OS/2 native weight and gentle
 *   optical contrast lightening below native weight, preserving exact line metrics and `SelectionContainer`.
 */
@Composable
internal fun WeightedReaderText(
    text: AnnotatedString,
    style: TextStyle,
    resolvedFont: ResolvedReaderFont,
    targetWeight: Int,
    modifier: Modifier = Modifier,
    matchWidth: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: (TextLayoutResult) -> Unit = {}
) {
    val clampedWeight = targetWeight.coerceIn(
        ReaderPreferences.MIN_FONT_WEIGHT,
        ReaderPreferences.MAX_FONT_WEIGHT
    )
    val density = LocalDensity.current

    val strokeRatio = if (resolvedFont.isStaticFileFont) {
        ReaderFontManager.computeStaticFontStrokeRatio(clampedWeight, resolvedFont.nativeWeight)
    } else {
        0f
    }
    val inkAlpha = if (resolvedFont.isStaticFileFont) {
        ReaderFontManager.computeStaticFontInkAlpha(clampedWeight, resolvedFont.nativeWeight)
    } else {
        1f
    }

    val effectiveColor = if (inkAlpha < 0.999f && style.color != Color.Unspecified) {
        style.color.copy(alpha = style.color.alpha * inkAlpha)
    } else {
        style.color
    }
    val effectiveStyle = style.copy(
        fontFamily = resolvedFont.fontFamily,
        fontWeight = FontWeight(clampedWeight),
        color = effectiveColor
    )

    if (strokeRatio <= 0.0001f) {
        Text(
            text = text,
            style = effectiveStyle,
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = onTextLayout,
            modifier = modifier
        )
        return
    }

    val fontSizeSp = if (effectiveStyle.fontSize.isSp) effectiveStyle.fontSize else 18.sp
    val strokeWidthPx = with(density) { (fontSizeSp.toPx() * strokeRatio).coerceAtLeast(0.4f) }
    val strokeAnnotated = remember(text) { stripBackgroundSpans(text) }
    val innerModifier = if (matchWidth) Modifier.fillMaxWidth() else Modifier

    Box(modifier = modifier) {
        Text(
            text = text,
            style = effectiveStyle,
            maxLines = maxLines,
            overflow = overflow,
            onTextLayout = onTextLayout,
            modifier = innerModifier
        )
        DisableSelection {
            Text(
                text = strokeAnnotated,
                style = effectiveStyle.copy(
                    drawStyle = Stroke(
                        width = strokeWidthPx,
                        join = StrokeJoin.Round,
                        cap = StrokeCap.Round
                    )
                ),
                maxLines = maxLines,
                overflow = overflow,
                modifier = innerModifier
            )
        }
    }
}

private fun stripBackgroundSpans(source: AnnotatedString): AnnotatedString {
    if (source.spanStyles.none { it.item.background != Color.Unspecified }) return source
    return buildAnnotatedString {
        append(source.text)
        source.spanStyles.forEach { range ->
            val cleaned = if (range.item.background != Color.Unspecified) {
                range.item.copy(background = Color.Unspecified)
            } else {
                range.item
            }
            addStyle(cleaned, range.start, range.end)
        }
    }
}
