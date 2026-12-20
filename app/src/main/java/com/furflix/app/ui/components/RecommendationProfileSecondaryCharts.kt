package com.furflix.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.LocalRecommendationEngine

/** 16 plump vertical capsule bars with dashed gridlines, or smooth filled line sparkline. */
@Composable
fun HeroCapsuleOrLineChart(
    buckets: List<Float>,
    showLine: Boolean,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    val safe = if (buckets.isEmpty()) List(16) { 0f } else buckets
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val animProgress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "heroChart"
    )
    val line = remember { Path() }
    val fill = remember { Path() }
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
            line.reset()
            fill.reset()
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

/** Smooth edge-to-edge gradient sparkline with left-to-right animated draw-in reveal. */
@Composable
fun BottomSparkline(
    values: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val safe = if (values.size < 2) listOf(0f, 0f) else values
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val revealFrac by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "sparklineReveal"
    )
    val line = remember { Path() }
    val fill = remember { Path() }
    Canvas(modifier = modifier.fillMaxWidth().height(34.dp)) {
        val n = safe.size
        val stepX = size.width / (n - 1).toFloat()
        val topPad = 4.dp.toPx()
        val bottomPad = 4.dp.toPx()
        val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        line.reset()
        fill.reset()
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
        clipRect(left = 0f, top = 0f, right = size.width * revealFrac, bottom = size.height) {
            drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.24f), Color.Transparent)))
            drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (revealFrac > 0.92f) {
            val lastY = size.height - bottomPad - safe.last().coerceIn(0f, 1f) * usableH
            drawCircle(lineColor, radius = 2.6.dp.toPx(), center = Offset(size.width - 2.6.dp.toPx(), lastY))
        }
    }
}

/** Segmented rounded-cap donut chart for the Signals detail sub-page with animated sweep reveal. */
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
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(720, easing = FastOutSlowInEasing),
        label = "donut"
    )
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
            val parsed = centerValue.toIntOrNull()
            val animatedNum by animateIntAsState(
                targetValue = if (revealed) (parsed ?: 0) else 0,
                animationSpec = tween(640, easing = FastOutSlowInEasing),
                label = "donutValRoll"
            )
            Text(
                text = if (parsed != null) animatedNum.toString() else centerValue,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum")
            )
            Text(text = centerLabel, fontSize = 12.sp, color = subColor)
        }
    }
}

/** Visualizes the exact dwell-time multiplier curve (0..90s) with animated curve draw-in. */
@Composable
fun DwellCurveChart(
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val revealFrac by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(720, easing = FastOutSlowInEasing),
        label = "dwellCurveReveal"
    )
    val path = remember { Path() }
    val fill = remember { Path() }
    Canvas(modifier = modifier.fillMaxWidth().height(110.dp)) {
        val maxSec = 90f
        val pad = 10.dp.toPx()
        val w = (size.width - pad * 2).coerceAtLeast(1f)
        val h = (size.height - pad * 2).coerceAtLeast(1f)
        val bounceX = pad + (2.8f / maxSec) * w
        val deepX = pad + (15f / maxSec) * w

        drawRect(
            color = palette.error.copy(alpha = 0.16f),
            topLeft = Offset(pad, pad),
            size = Size((bounceX - pad).coerceAtLeast(4f), h)
        )
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        drawLine(palette.error.copy(alpha = 0.6f), Offset(bounceX, pad), Offset(bounceX, pad + h), 1.5f, pathEffect = dash)
        drawLine(palette.accent.copy(alpha = 0.55f), Offset(deepX, pad), Offset(deepX, pad + h), 1.5f, pathEffect = dash)

        path.reset()
        fill.reset()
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
        clipRect(left = 0f, top = 0f, right = pad + w * revealFrac, bottom = size.height) {
            drawPath(fill, Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.25f), Color.Transparent)))
            drawPath(path, palette.accent, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
