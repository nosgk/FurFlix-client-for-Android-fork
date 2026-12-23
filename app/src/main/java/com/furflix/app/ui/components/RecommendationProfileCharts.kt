package com.furflix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.DailyActivityBar
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidFrostedSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Material 3 Expressive grouped stacked list-card item (large outer corners,
 * tight inner corners separated by 3.dp vertical gap; Liquid Glass aware).
 */
@Composable
fun GroupedStackedCard(
    index: Int,
    count: Int,
    containerColor: Color,
    modifier: Modifier = Modifier,
    outerCorner: Dp = 22.dp,
    innerCorner: Dp = 5.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val top = if (index == 0) outerCorner else innerCorner
    val bottom = if (index == count - 1) outerCorner else innerCorner
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidFrostedSurface(
                        shape = shape,
                        accentTint = containerColor,
                        baseAlpha = 0.56f,
                        sheenAlpha = 0.08f
                    )
                } else {
                    Modifier.clip(shape).background(containerColor, shape)
                }
            )
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content
    )
}

/** 8-lobe scalloped M3 Expressive badge wrapping a vector icon (optional gentle backdrop rotation). */
@Composable
fun ScallopedIconBadge(
    icon: ImageVector,
    containerColor: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    rotating: Boolean = false
) {
    val infinite = rememberInfiniteTransition(label = "iconBadgeSpin")
    val deg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Restart),
        label = "iconBadgeDeg"
    )
    val path = remember { Path() }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val baseR = this.size.minDimension * 0.45f
            path.reset()
            val steps = 72
            for (i in 0..steps) {
                val theta = (i.toDouble() / steps) * 2.0 * PI
                val r = baseR * (1.0 + 0.09 * cos(8.0 * theta))
                val x = cx + (r * cos(theta)).toFloat()
                val y = cy + (r * sin(theta)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            withTransform({
                if (rotating) rotate(degrees = deg, pivot = Offset(cx, cy))
            }) {
                drawPath(path, color = containerColor)
            }
        }
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
    }
}

/**
 * 24-hour segmented vertical capsule bar or smooth line chart for the hero reserve card.
 * Supports mode-specific colors (Reserve / Discipline / Burst) and animated reveal.
 */
@Composable
fun ReserveCapsuleOrLineChart(
    levels: List<Float>,
    drains: List<Float>,
    showLine: Boolean,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier,
    primaryColor: Color = palette.accent,
    strongColor: Color = palette.accentStrong,
    eventColor: Color = palette.reserveDrain
) {
    val safeLevels = if (levels.size == 24) levels else List(24) { levels.lastOrNull() ?: 1f }
    val safeDrains = if (drains.size == 24) drains else List(24) { 0f }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(660, easing = FastOutSlowInEasing),
        label = "reserveHero"
    )
    val line = remember { Path() }
    val fill = remember { Path() }
    Canvas(modifier = modifier.fillMaxWidth().height(64.dp)) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
        for (i in 0..2) {
            val y = size.height * (0.20f + i * 0.35f)
            drawLine(palette.gridLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = dash)
        }
        if (showLine) {
            val n = safeLevels.size
            val stepX = size.width / (n - 1).toFloat()
            val padY = 5.dp.toPx()
            val usableH = (size.height - padY * 2).coerceAtLeast(1f)
            line.reset()
            fill.reset()
            for (i in 0 until n) {
                val x = i * stepX
                val v = safeLevels[i].coerceIn(0.02f, 1f)
                val y = size.height - padY - v * usableH * anim
                if (i == 0) {
                    line.moveTo(x, y)
                    fill.moveTo(x, size.height)
                    fill.lineTo(x, y)
                } else {
                    val px = (i - 1) * stepX
                    val py = size.height - padY - safeLevels[i - 1].coerceIn(0.02f, 1f) * usableH * anim
                    val mx = (px + x) / 2f
                    line.cubicTo(mx, py, mx, y, x, y)
                    fill.cubicTo(mx, py, mx, y, x, y)
                }
            }
            fill.lineTo(size.width, size.height)
            fill.close()
            drawPath(fill, Brush.verticalGradient(listOf(primaryColor.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(line, primaryColor, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in 0 until n) {
                if (safeDrains[i] > 0.12f) {
                    val x = i * stepX
                    val y = size.height - padY - safeLevels[i].coerceIn(0.02f, 1f) * usableH * anim
                    drawLine(
                        eventColor.copy(alpha = 0.35f + 0.45f * safeDrains[i]),
                        Offset(x, y),
                        Offset(x, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(eventColor, radius = 2.8.dp.toPx(), center = Offset(x, y))
                }
            }
            val lastY = size.height - padY - safeLevels.last().coerceIn(0.02f, 1f) * usableH * anim
            drawCircle(strongColor, radius = 3.6.dp.toPx(), center = Offset(size.width - 2f, lastY))
        } else {
            val n = safeLevels.size
            val gap = 2.dp.toPx()
            val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(2.5f)
            val radius = CornerRadius(barW / 2f, barW / 2f)
            for (i in 0 until n) {
                val x = i * (barW + gap)
                val v = safeLevels[i].coerceIn(0.04f, 1f) * anim
                val d = safeDrains[i].coerceIn(0f, 1f)
                val fade = 0.35f + 0.65f * (i.toFloat() / (n - 1).toFloat())
                val fillH = (size.height * v).coerceAtLeast(barW * 1.4f)
                val color = when {
                    d > 0.18f -> lerp(primaryColor, eventColor, (0.45f + d * 0.55f).coerceIn(0f, 1f))
                    i == n - 1 -> primaryColor
                    else -> palette.barTrack.copy(alpha = fade)
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, size.height - fillH),
                    size = Size(barW, fillH),
                    cornerRadius = radius
                )
            }
        }
    }
}

/** Full-width reserve trend chart with dashed Y gridlines, event ribbons, mode theming, and reveal animation. */
@Composable
fun DetailedReserveChart(
    levels: List<Float>,
    drains: List<Float>,
    currentPercent: Int,
    startLabel: String,
    midLabel: String,
    endLabel: String,
    palette: ExpressiveProfilePalette,
    showLine: Boolean,
    modifier: Modifier = Modifier,
    primaryColor: Color = palette.accent,
    strongColor: Color = palette.accentStrong,
    onStrongColor: Color = palette.onAccentStrong,
    eventColor: Color = palette.reserveDrain,
    badgeTextOverride: String? = null
) {
    val safeL = if (levels.isEmpty()) listOf(1f, 1f) else levels
    val safeD = if (drains.size == safeL.size) drains else List(safeL.size) { 0f }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "detailedReserveAnim"
    )
    val line = remember { Path() }
    val fill = remember { Path() }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier.height(170.dp).width(36.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("100%", fontSize = 10.sp, color = palette.textSecondary)
                Text("50%", fontSize = 10.sp, color = palette.textSecondary)
                Text("0%", fontSize = 10.sp, color = palette.textSecondary)
            }
            Box(modifier = Modifier.weight(1f).height(170.dp)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(170.dp)) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    val padY = 10.dp.toPx()
                    val usableH = (size.height - padY * 2).coerceAtLeast(1f)
                    for (frac in listOf(0f, 0.5f, 1f)) {
                        val y = padY + usableH * (1f - frac)
                        drawLine(palette.gridLine, Offset(0f, y), Offset(size.width, y), 1.2f, pathEffect = dash)
                    }
                    val n = safeL.size.coerceAtLeast(2)
                    if (showLine) {
                        val stepX = size.width / (n - 1).toFloat()
                        line.reset()
                        fill.reset()
                        for (i in 0 until n) {
                            val x = i * stepX
                            val v = safeL.getOrElse(i) { safeL.last() }.coerceIn(0f, 1f) * anim
                            val y = padY + usableH * (1f - v)
                            if (i == 0) {
                                line.moveTo(x, y)
                                fill.moveTo(x, padY + usableH)
                                fill.lineTo(x, y)
                            } else {
                                val px = (i - 1) * stepX
                                val py = padY + usableH * (1f - safeL.getOrElse(i - 1) { safeL.last() }.coerceIn(0f, 1f) * anim)
                                val mx = (px + x) / 2f
                                line.cubicTo(mx, py, mx, y, x, y)
                                fill.cubicTo(mx, py, mx, y, x, y)
                            }
                            val d = safeD.getOrElse(i) { 0f }
                            if (d > 0.1f) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        listOf(eventColor.copy(alpha = 0.28f + 0.35f * d), Color.Transparent),
                                        startY = y,
                                        endY = padY + usableH
                                    ),
                                    topLeft = Offset((x - 4.dp.toPx()).coerceAtLeast(0f), y),
                                    size = Size(8.dp.toPx(), (padY + usableH - y).coerceAtLeast(0f))
                                )
                            }
                        }
                        fill.lineTo(size.width, padY + usableH)
                        fill.close()
                        drawPath(fill, Brush.verticalGradient(listOf(primaryColor.copy(alpha = 0.25f), Color.Transparent)))
                        drawPath(line, strongColor, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        val endY = padY + usableH * (1f - safeL.last().coerceIn(0f, 1f) * anim)
                        val endColor = if (safeD.last() > 0.1f) eventColor else strongColor
                        drawCircle(endColor.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(size.width - 3f, endY))
                        drawCircle(endColor, radius = 4.2.dp.toPx(), center = Offset(size.width - 3f, endY))
                    } else {
                        val gap = 3.dp.toPx()
                        val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(3f)
                        val r = CornerRadius(barW / 2f, barW / 2f)
                        for (i in 0 until n) {
                            val x = i * (barW + gap)
                            val v = safeL.getOrElse(i) { safeL.last() }.coerceIn(0.03f, 1f) * anim
                            val d = safeD.getOrElse(i) { 0f }
                            val h = (usableH * v).coerceAtLeast(barW)
                            val color = if (d > 0.12f) eventColor else primaryColor
                            drawRoundRect(
                                color = palette.barTrack.copy(alpha = 0.35f),
                                topLeft = Offset(x, padY),
                                size = Size(barW, usableH),
                                cornerRadius = r
                            )
                            drawRoundRect(
                                color = color.copy(alpha = 0.55f + 0.45f * (i.toFloat() / (n - 1))),
                                topLeft = Offset(x, padY + usableH - h),
                                size = Size(barW, h),
                                cornerRadius = r
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 4.dp)
                        .clip(CircleShape)
                        .background(strongColor)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeTextOverride ?: "$currentPercent%",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = onStrongColor,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(startLabel, fontSize = 10.sp, color = palette.textSecondary)
            Text(midLabel, fontSize = 10.sp, color = palette.textSecondary)
            Text(endLabel, fontSize = 10.sp, color = palette.textSecondary)
        }
    }
}

/** 7x24 activity heatmap with gentle animated intensity reveal. */
@Composable
fun ActivityHeatmapGrid(
    rows: List<List<Float>>,
    rowLabels: List<String>,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    if (rows.isEmpty()) return
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(620, easing = FastOutSlowInEasing),
        label = "heatmapReveal"
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { rIdx, cols ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = rowLabels.getOrElse(rIdx) { "" },
                    fontSize = 10.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(42.dp)
                )
                Canvas(modifier = Modifier.weight(1f).height(16.dp)) {
                    val n = 24
                    val gap = 2.dp.toPx()
                    val cellW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(2f)
                    val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    val emptyColor = palette.barTrack.copy(alpha = if (palette.isDark) 0.50f else 0.45f)
                    for (h in 0 until n) {
                        val v = cols.getOrElse(h) { 0f }.coerceIn(0f, 1f)
                        val color = if (v <= 0.01f) {
                            emptyColor
                        } else {
                            lerp(
                                emptyColor,
                                lerp(palette.pillSoftBg, palette.accentStrong, (0.28f + v * 0.72f).coerceIn(0f, 1f)),
                                anim
                            )
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(h * (cellW + gap), 0f),
                            size = Size(cellW, size.height),
                            cornerRadius = radius
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0h", fontSize = 10.sp, color = palette.textSecondary)
            Text("6h", fontSize = 10.sp, color = palette.textSecondary)
            Text("12h", fontSize = 10.sp, color = palette.textSecondary)
            Text("18h", fontSize = 10.sp, color = palette.textSecondary)
            Text("23h", fontSize = 10.sp, color = palette.textSecondary)
        }
    }
}

/** 10-day dual mini-bar chart (saved vs viewed) with animated growth and dashed top guide. */
@Composable
fun TenDayDualBarChart(
    bars: List<DailyActivityBar>,
    dayLabels: List<String>,
    savedLabel: String,
    viewedLabel: String,
    noDataLabel: String,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 80.dp,
    legendOnTop: Boolean = true
) {
    val maxVal = max(1, bars.maxOfOrNull { max(it.saved, it.views) } ?: 1)
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "tenDayDualBars"
    )
    val legend: @Composable () -> Unit = {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot(palette.accentStrong, savedLabel, palette.textSecondary)
            LegendDot(palette.reserveDrain, viewedLabel, palette.textSecondary)
            LegendDot(palette.barTrack, noDataLabel, palette.textSecondary)
        }
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (legendOnTop) legend()
        Canvas(modifier = Modifier.fillMaxWidth().height(chartHeight)) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            drawLine(palette.gridLine, Offset(0f, 4.dp.toPx()), Offset(size.width, 4.dp.toPx()), 1.2f, pathEffect = dash)
            val n = bars.size.coerceAtLeast(1)
            val groupW = size.width / n.toFloat()
            val innerGap = 2.dp.toPx()
            val barW = ((groupW * 0.62f - innerGap) / 2f).coerceIn(3f, 12.dp.toPx())
            val radius = CornerRadius(barW / 2f, barW / 2f)
            val usableH = (size.height - 8.dp.toPx()).coerceAtLeast(10f)
            val minH = 2.5.dp.toPx()
            for (i in bars.indices) {
                val b = bars[i]
                val cx = i * groupW + groupW / 2f
                val leftX = cx - innerGap / 2f - barW
                val rightX = cx + innerGap / 2f
                val savedH = if (b.saved > 0) (usableH * (b.saved.toFloat() / maxVal) * anim).coerceAtLeast(6.dp.toPx()) else minH
                val viewH = if (b.views > 0) (usableH * (b.views.toFloat() / maxVal) * anim).coerceAtLeast(6.dp.toPx()) else minH
                drawRoundRect(
                    color = if (b.saved > 0) palette.accentStrong else palette.barTrack.copy(alpha = 0.7f),
                    topLeft = Offset(leftX, size.height - savedH),
                    size = Size(barW, savedH),
                    cornerRadius = radius
                )
                drawRoundRect(
                    color = if (b.views > 0) palette.reserveDrain else palette.barTrack.copy(alpha = 0.7f),
                    topLeft = Offset(rightX, size.height - viewH),
                    size = Size(barW, viewH),
                    cornerRadius = radius
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            bars.forEachIndexed { idx, _ ->
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = dayLabels.getOrElse(idx) { "" },
                        fontSize = 10.sp,
                        color = palette.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
        if (!legendOnTop) legend()
    }
}

@Composable
private fun LegendDot(color: Color, label: String, textColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 11.sp, color = textColor, maxLines = 1)
    }
}

/** Soft 3-column summary ribbon with hairline vertical dividers. */
@Composable
fun TriMetricRibbon(
    items: List<Triple<String, String, Color>>,
    containerColor: Color,
    labelColor: Color,
    dividerColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(containerColor)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { idx, (label, value, valueColor) ->
            if (idx > 0) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(30.dp)
                        .background(dividerColor)
                )
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(label, fontSize = 11.sp, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = value,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

/** Rounded quick-tool tile with tactile spring feedback and a scalloped colorful icon badge. */
@Composable
fun ToolQuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    palette: ExpressiveProfilePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    val shape = RoundedCornerShape(20.dp)
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val interactionSource = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    val animatedBorder by animateColorAsState(
        targetValue = if (selected) palette.activeCardBorder else Color.Transparent,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "toolTileBorder"
    )
    Row(
        modifier = modifier
            .expressivePressScale(interactionSource)
            .then(
                if (glassEnabled) {
                    Modifier.liquidFrostedSurface(
                        shape = shape,
                        accentTint = palette.cardNeutral,
                        baseAlpha = 0.56f,
                        sheenAlpha = 0.08f
                    )
                } else {
                    Modifier.clip(shape).background(palette.cardNeutral, shape)
                }
            )
            .then(
                if (animatedBorder.alpha > 0.01f) Modifier.border(2.dp, animatedBorder, shape) else Modifier
            )
            .clip(shape)
            .clickable(interactionSource = interactionSource, indication = indication, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScallopedIconBadge(
            icon = icon,
            containerColor = iconBg,
            iconTint = iconTint,
            size = 36.dp,
            iconSize = 18.dp,
            rotating = selected
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Multi-segment horizontal wavy bar that ripples on initial reveal and smoothly flattens into straight segments. */
@Composable
fun MultiSegmentCapsuleBar(
    segments: List<Pair<Float, Color>>,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 12.dp
) {
    val total = segments.sumOf { it.first.toDouble() }.toFloat()
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val anim by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(680, easing = FastOutSlowInEasing),
        label = "multiSegReveal"
    )
    val (phase, ampScale) = rememberEntranceWaveState(rippleDurationMs = 1500, settleDurationMs = 850)
    val segPath = remember { Path() }
    Canvas(modifier = modifier.fillMaxWidth().height(height.coerceAtLeast(10.dp))) {
        val midY = size.height / 2f
        val sw = 3.2.dp.toPx().coerceAtMost(size.height * 0.52f)
        if (total <= 0f) {
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, midY - sw / 2f),
                size = Size(size.width, sw),
                cornerRadius = CornerRadius(sw / 2f, sw / 2f)
            )
            return@Canvas
        }
        val nonZero = segments.filter { it.first > 0f }
        val gap = if (nonZero.size > 1) 5.dp.toPx() else 0f
        val availW = (size.width - gap * (nonZero.size - 1)).coerceAtLeast(1f)
        val amp = 2.2.dp.toPx().coerceAtMost((size.height - sw) / 2f).coerceAtLeast(0.8f) * ampScale
        val wl = 15.dp.toPx()
        var xStart = 0f
        for ((value, color) in nonZero) {
            val rawW = ((value / total) * availW * anim).coerceAtLeast(sw * 1.2f)
            val segW = rawW.coerceAtMost((size.width - xStart).coerceAtLeast(0f))
            if (segW > 2f) {
                if (amp <= 0.08f) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(xStart, midY - sw / 2f),
                        size = Size(segW, sw),
                        cornerRadius = CornerRadius(sw / 2f, sw / 2f)
                    )
                } else {
                    segPath.reset()
                    val taper = (wl * 0.35f).coerceAtMost(segW * 0.35f)
                    var dx = 0f
                    while (dx <= segW) {
                        val env = when {
                            taper <= 0.1f -> 1f
                            dx < taper -> (dx / taper).coerceIn(0f, 1f)
                            segW - dx < taper -> ((segW - dx) / taper).coerceIn(0f, 1f)
                            else -> 1f
                        }
                        val gx = xStart + dx
                        val y = midY + sin((gx / wl) * 2.0 * PI - phase).toFloat() * amp * env
                        if (dx == 0f) segPath.moveTo(gx, y) else segPath.lineTo(gx, y)
                        dx += 2.2f
                    }
                    segPath.lineTo(xStart + segW, midY)
                    drawPath(
                        path = segPath,
                        color = color,
                        style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
            xStart += segW + gap
        }
    }
}

/** Formats a percentage ratio cleanly for reserve/stat display. */
internal fun formatSharePercent(count: Int, total: Int): Int =
    if (total <= 0) 0 else ((count.toFloat() / total.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
