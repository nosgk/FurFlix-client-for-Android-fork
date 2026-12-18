package com.furflix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.LocalRecommendationEngine
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidFrostedSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Flat Material 3 Expressive tonal bento card (no borders/shadows; adapts to Liquid Glass). */
@Composable
fun ExpressiveBentoCard(
    containerColor: Color,
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    selected: Boolean = false,
    selectedBorderColor: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    watermarkAlignment: Alignment? = null,
    watermarkColor: Color = Color.Transparent,
    watermarkSize: Dp = 110.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(corner) else corner)
    Box(
        modifier = modifier
            .then(
                if (glassEnabled) {
                    Modifier.liquidFrostedSurface(
                        shape = shape,
                        accentTint = containerColor,
                        baseAlpha = 0.56f,
                        sheenAlpha = 0.09f
                    )
                } else {
                    Modifier
                        .clip(shape)
                        .background(containerColor, shape)
                }
            )
            .then(
                if (selected && selectedBorderColor.alpha > 0f) {
                    Modifier.border(2.dp, selectedBorderColor, shape)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        if (watermarkAlignment != null && watermarkColor.alpha > 0f) {
            OrganicBlobWatermark(
                color = watermarkColor,
                modifier = Modifier
                    .align(watermarkAlignment)
                    .size(watermarkSize)
            )
        }
        content()
    }
}

/** Soft 4-lobe Material 3 Expressive organic clover silhouette tucked into a card corner. */
@Composable
fun OrganicBlobWatermark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.72f
        val cy = size.height * 0.34f
        val baseR = size.minDimension * 0.56f
        val path = Path()
        val steps = 72
        for (i in 0..steps) {
            val theta = (i.toDouble() / steps) * 2.0 * PI
            val r = baseR * (1.0 + 0.14 * cos(4.0 * theta - 0.6))
            val x = cx + (r * cos(theta)).toFloat()
            val y = cy + (r * sin(theta)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color = color)
    }
}

/** 12-lobe scalloped M3 Expressive "cookie" badge (mirrors the Battery Health badge). */
@Composable
fun ScallopedCookieBadge(
    valueText: String,
    unitText: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 74.dp
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val baseR = this.size.minDimension * 0.455f
            val path = Path()
            val steps = 96
            for (i in 0..steps) {
                val theta = (i.toDouble() / steps) * 2.0 * PI
                val r = baseR * (1.0 + 0.068 * cos(12.0 * theta))
                val x = cx + (r * cos(theta)).toFloat()
                val y = cy + (r * sin(theta)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color = containerColor)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = valueText,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
            )
            if (unitText.isNotEmpty()) {
                Text(
                    text = unitText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor.copy(alpha = 0.85f),
                    modifier = Modifier.padding(bottom = 2.dp, start = 1.dp)
                )
            }
        }
    }
}

/** Thick rounded-cap circular arc gauge for the hero card. */
@Composable
fun ExpressiveArcGauge(
    percent: Int,
    trackColor: Color,
    progressColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 94.dp,
    strokeWidth: Dp = 6.5.dp,
    valueFontSize: TextUnit = 26.sp,
    showPercent: Boolean = true,
    unitText: String = "%"
) {
    val animated by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100) / 100f),
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "arcGauge"
    )
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val inset = sw / 2f
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            if (animated > 0.005f) {
                drawArc(
                    color = progressColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = sw, cap = StrokeCap.Round)
                )
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = percent.toString(),
                fontSize = valueFontSize,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum")
            )
            if (showPercent && unitText.isNotEmpty()) {
                Text(
                    text = unitText,
                    fontSize = (valueFontSize.value * 0.46f).coerceIn(10f, 14f).sp,
                    fontWeight = FontWeight.Medium,
                    color = textColor.copy(alpha = 0.8f),
                    modifier = Modifier.padding(bottom = 4.dp, start = 1.dp)
                )
            }
        }
    }
}

/** Expressive shape-morphing toggle pair: rounded-square (inactive) vs filled circle (active). */
@Composable
fun HeroChartModeToggle(
    showLine: Boolean,
    lineCd: String,
    barCd: String,
    palette: ExpressiveProfilePalette,
    onSelectLine: (Boolean) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val lineBg by animateColorAsState(
            if (showLine) palette.accentStrong else palette.barTrack,
            tween(180),
            label = "lineToggleBg"
        )
        val barBg by animateColorAsState(
            if (!showLine) palette.accentStrong else palette.barTrack,
            tween(180),
            label = "barToggleBg"
        )
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(if (showLine) CircleShape else RoundedCornerShape(11.dp))
                .background(lineBg)
                .clickable { onSelectLine(true) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.ShowChart,
                contentDescription = lineCd,
                tint = if (showLine) palette.onAccentStrong else palette.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(if (!showLine) CircleShape else RoundedCornerShape(11.dp))
                .background(barBg)
                .clickable { onSelectLine(false) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.BarChart,
                contentDescription = barCd,
                tint = if (!showLine) palette.onAccentStrong else palette.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 16 plump vertical capsule bars with dashed gridlines, or smooth filled line sparkline. */
@Composable
fun HeroCapsuleOrLineChart(
    buckets: List<Float>,
    showLine: Boolean,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    val safe = if (buckets.isEmpty()) List(16) { 0f } else buckets
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "heroChart"
    )
    Canvas(modifier = modifier.fillMaxWidth().height(64.dp)) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        for (i in 0..2) {
            val y = size.height * (0.25f + i * 0.35f)
            drawLine(palette.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = dash)
        }
        if (showLine) {
            val n = safe.size
            if (n < 2) return@Canvas
            val stepX = size.width / (n - 1).toFloat()
            val padY = 6f
            val usableH = (size.height - padY * 2).coerceAtLeast(1f)
            val line = Path()
            val fill = Path()
            for (i in 0 until n) {
                val x = i * stepX
                val v = (safe[i].coerceIn(0f, 1f) * animProgress)
                val y = size.height - padY - v * usableH
                if (i == 0) {
                    line.moveTo(x, y)
                    fill.moveTo(x, size.height)
                    fill.lineTo(x, y)
                } else {
                    val prevX = (i - 1) * stepX
                    val prevY = size.height - padY - (safe[i - 1].coerceIn(0f, 1f) * animProgress) * usableH
                    val midX = (prevX + x) / 2f
                    line.cubicTo(midX, prevY, midX, y, x, y)
                    fill.cubicTo(midX, prevY, midX, y, x, y)
                }
            }
            fill.lineTo(size.width, size.height)
            fill.close()
            drawPath(
                fill,
                Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.28f), Color.Transparent))
            )
            drawPath(line, palette.accent, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val lastY = size.height - padY - (safe.last().coerceIn(0f, 1f) * animProgress) * usableH
            drawCircle(palette.accent, radius = 3.5.dp.toPx(), center = Offset(size.width - 2f, lastY))
        } else {
            val n = safe.size
            val gap = 3.dp.toPx()
            val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(3f)
            val radius = CornerRadius(barW / 2f, barW / 2f)
            for (i in 0 until n) {
                val x = i * (barW + gap)
                // Gentle left-to-right fade matching the expressive reference screenshot
                val slotAlpha = 0.28f + 0.72f * (i.toFloat() / (n - 1).coerceAtLeast(1).toFloat())
                drawRoundRect(
                    color = palette.barTrack.copy(alpha = slotAlpha),
                    topLeft = Offset(x, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = radius
                )
                val v = safe[i].coerceIn(0f, 1f) * animProgress
                if (v > 0.01f) {
                    val fillH = (size.height * v).coerceAtLeast(barW)
                    drawRoundRect(
                        color = palette.accent.copy(alpha = 0.65f + 0.35f * slotAlpha),
                        topLeft = Offset(x, size.height - fillH),
                        size = Size(barW, fillH),
                        cornerRadius = radius
                    )
                }
            }
        }
    }
}

/** Iconic Material 3 Expressive sine-wave squiggle divider. */
@Composable
fun WavyDivider(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxWidth().height(10.dp)) {
        val midY = size.height / 2f
        val amp = 3.dp.toPx()
        val waveLen = 14.dp.toPx()
        val path = Path()
        var x = 0f
        while (x <= size.width) {
            val y = midY + (sin((x / waveLen) * 2.0 * PI) * amp).toFloat()
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += 2f
        }
        drawPath(path, color = color, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Thick rounded-capsule split progress bar. */
@Composable
fun SplitCapsuleBar(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(450), label = "splitBar")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        if (animated > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fillColor)
            )
        }
    }
}

/** Smooth edge-to-edge gradient sparkline anchored to the bottom of a bento metric card. */
@Composable
fun BottomSparkline(
    values: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val safe = if (values.size < 2) listOf(0f, 0f) else values
    Canvas(modifier = modifier.fillMaxWidth().height(34.dp)) {
        val n = safe.size
        val stepX = size.width / (n - 1).toFloat()
        val topPad = 4.dp.toPx()
        val bottomPad = 4.dp.toPx()
        val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val line = Path()
        val fill = Path()
        for (i in 0 until n) {
            val x = i * stepX
            val y = size.height - bottomPad - safe[i].coerceIn(0f, 1f) * usableH
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                val prevX = (i - 1) * stepX
                val prevY = size.height - bottomPad - safe[i - 1].coerceIn(0f, 1f) * usableH
                val midX = (prevX + x) / 2f
                line.cubicTo(midX, prevY, midX, y, x, y)
                fill.cubicTo(midX, prevY, midX, y, x, y)
            }
        }
        fill.lineTo(size.width, size.height)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.24f), Color.Transparent)))
        drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Segmented rounded-cap donut chart for the Signals detail sub-page. */
@Composable
fun MultiArcDonut(
    segments: List<Pair<Float, Color>>,
    centerValue: String,
    centerLabel: String,
    trackColor: Color,
    textColor: Color,
    subColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp,
    strokeWidth: Dp = 16.dp
) {
    val total = segments.sumOf { it.first.toDouble() }.toFloat()
    val anim by animateFloatAsState(1f, tween(600, easing = FastOutSlowInEasing), label = "donut")
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val inset = sw / 2f
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            if (total > 0f) {
                val nonZero = segments.filter { it.first > 0f }
                val gapDeg = if (nonZero.size > 1) 8f else 0f
                val availDeg = (360f - gapDeg * nonZero.size).coerceAtLeast(30f)
                var start = -90f
                for ((value, color) in nonZero) {
                    val sweep = (value / total) * availDeg * anim
                    if (sweep > 1f) {
                        drawArc(color, start, sweep, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
                    }
                    start += (value / total) * availDeg + gapDeg
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerValue,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum")
            )
            Text(text = centerLabel, fontSize = 12.sp, color = subColor)
        }
    }
}

/** Visualizes the exact dwell-time multiplier curve (0..90s) with bounce & deep thresholds. */
@Composable
fun DwellCurveChart(
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxWidth().height(110.dp)) {
        val maxSec = 90f
        val pad = 10.dp.toPx()
        val w = (size.width - pad * 2).coerceAtLeast(1f)
        val h = (size.height - pad * 2).coerceAtLeast(1f)
        val bounceX = pad + (2.8f / maxSec) * w
        val deepX = pad + (15f / maxSec) * w

        // Bounce danger zone tint
        drawRect(
            color = palette.error.copy(alpha = 0.16f),
            topLeft = Offset(pad, pad),
            size = Size((bounceX - pad).coerceAtLeast(4f), h)
        )
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        drawLine(palette.error.copy(alpha = 0.6f), Offset(bounceX, pad), Offset(bounceX, pad + h), 1.5f, pathEffect = dash)
        drawLine(palette.accent.copy(alpha = 0.55f), Offset(deepX, pad), Offset(deepX, pad + h), 1.5f, pathEffect = dash)

        val path = Path()
        val fill = Path()
        val samples = 60
        for (i in 0..samples) {
            val sec = 2.8f + (i.toFloat() / samples) * (maxSec - 2.8f)
            val mult = LocalRecommendationEngine.dwellMultiplier((sec * 1000L).toLong()).toFloat()
            val normY = ((mult - 0.5f) / 1.8f).coerceIn(0f, 1f)
            val x = pad + (sec / maxSec) * w
            val y = pad + h - normY * h
            if (i == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, pad + h)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(pad + w, pad + h)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.25f), Color.Transparent)))
        drawPath(path, palette.accent, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Tactile Material 3 Expressive segmented pill selector (no experimental M3 overload risk). */
@Composable
fun ExpressiveSegmentedPills(
    options: List<String>,
    selectedIndex: Int,
    palette: ExpressiveProfilePalette,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    vibrant: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val activeBg = if (vibrant) palette.pillAccentBg else palette.accentStrong
    val activeFg = if (vibrant) palette.pillAccentFg else palette.onAccentStrong
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(palette.barTrack.copy(alpha = if (palette.isDark) 0.72f else 0.58f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(
                if (selected) activeBg else Color.Transparent,
                tween(180, easing = FastOutSlowInEasing),
                label = "segPillBg$index"
            )
            val fg by animateColorAsState(
                if (selected) activeFg else palette.textPrimary,
                tween(180, easing = FastOutSlowInEasing),
                label = "segPillFg$index"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(index)
                    }
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Compact pill badge with optional leading icon. */
@Composable
fun ExpressiveStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (leading != null) leading()
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Sleek thin track with a terminal dot matching the bottom preference list rows. */
@Composable
fun DottedProgressTrack(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val anim by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "dotTrack")
    Canvas(modifier = modifier.fillMaxWidth().height(6.dp)) {
        val midY = size.height / 2f
        val trackH = 3.5.dp.toPx()
        val dotR = 2.5.dp.toPx()
        val lineEnd = (size.width - dotR * 2 - 4.dp.toPx()).coerceAtLeast(0f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, midY - trackH / 2f),
            size = Size(lineEnd, trackH),
            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
        )
        if (anim > 0.01f && lineEnd > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(0f, midY - trackH / 2f),
                size = Size((lineEnd * anim).coerceAtLeast(trackH), trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )
        }
        drawCircle(color = fillColor, radius = dotR, center = Offset(size.width - dotR, midY))
    }
}
