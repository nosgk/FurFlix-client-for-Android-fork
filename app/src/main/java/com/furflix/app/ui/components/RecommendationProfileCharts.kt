package com.furflix.app.ui.components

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

/** 12-lobe scalloped M3 Expressive badge wrapping a vector icon. */
@Composable
fun ScallopedIconBadge(
    icon: ImageVector,
    containerColor: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val baseR = this.size.minDimension * 0.45f
            val path = Path()
            val steps = 72
            for (i in 0..steps) {
                val theta = (i.toDouble() / steps) * 2.0 * PI
                val r = baseR * (1.0 + 0.09 * cos(8.0 * theta))
                val x = cx + (r * cos(theta)).toFloat()
                val y = cy + (r * sin(theta)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color = containerColor)
        }
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
    }
}

/**
 * 24-hour segmented vertical capsule bar or smooth line chart for the hero reserve card.
 * Active drain hours glow in [ExpressiveProfilePalette.reserveDrain] while steady recovery
 * hours stay calm in tinted track tone (mirrors Battery Guru's hero telemetry chart).
 */
@Composable
fun ReserveCapsuleOrLineChart(
    levels: List<Float>,
    drains: List<Float>,
    showLine: Boolean,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    val safeLevels = if (levels.size == 24) levels else List(24) { levels.lastOrNull() ?: 1f }
    val safeDrains = if (drains.size == 24) drains else List(24) { 0f }
    val anim by animateFloatAsState(1f, tween(550, easing = FastOutSlowInEasing), label = "reserveHero")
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
            val line = Path()
            val fill = Path()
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
            drawPath(fill, Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.25f), Color.Transparent)))
            drawPath(line, palette.accent, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in 0 until n) {
                if (safeDrains[i] > 0.12f) {
                    val x = i * stepX
                    val y = size.height - padY - safeLevels[i].coerceIn(0.02f, 1f) * usableH * anim
                    drawLine(
                        palette.reserveDrain.copy(alpha = 0.35f + 0.45f * safeDrains[i]),
                        Offset(x, y),
                        Offset(x, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(palette.reserveDrain, radius = 2.8.dp.toPx(), center = Offset(x, y))
                }
            }
            val lastY = size.height - padY - safeLevels.last().coerceIn(0.02f, 1f) * usableH * anim
            drawCircle(palette.accentStrong, radius = 3.6.dp.toPx(), center = Offset(size.width - 2f, lastY))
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
                    d > 0.18f -> lerp(palette.accent, palette.reserveDrain, (0.45f + d * 0.55f).coerceIn(0f, 1f))
                    i == n - 1 -> palette.accent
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

/** Full-width reserve trend chart with dashed Y gridlines, drain ribbons, and terminal dot. */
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
    modifier: Modifier = Modifier
) {
    val safeL = if (levels.isEmpty()) listOf(1f, 1f) else levels
    val safeD = if (drains.size == safeL.size) drains else List(safeL.size) { 0f }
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
                        val line = Path()
                        val fill = Path()
                        for (i in 0 until n) {
                            val x = i * stepX
                            val v = safeL.getOrElse(i) { safeL.last() }.coerceIn(0f, 1f)
                            val y = padY + usableH * (1f - v)
                            if (i == 0) {
                                line.moveTo(x, y)
                                fill.moveTo(x, padY + usableH)
                                fill.lineTo(x, y)
                            } else {
                                val px = (i - 1) * stepX
                                val py = padY + usableH * (1f - safeL.getOrElse(i - 1) { safeL.last() }.coerceIn(0f, 1f))
                                val mx = (px + x) / 2f
                                line.cubicTo(mx, py, mx, y, x, y)
                                fill.cubicTo(mx, py, mx, y, x, y)
                            }
                            val d = safeD.getOrElse(i) { 0f }
                            if (d > 0.1f) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        listOf(palette.reserveDrain.copy(alpha = 0.28f + 0.35f * d), Color.Transparent),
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
                        drawPath(fill, Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.22f), Color.Transparent)))
                        drawPath(line, palette.accentStrong, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        val endY = padY + usableH * (1f - safeL.last().coerceIn(0f, 1f))
                        val endColor = if (safeD.last() > 0.1f) palette.reserveDrain else palette.accentStrong
                        drawCircle(endColor.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(size.width - 3f, endY))
                        drawCircle(endColor, radius = 4.2.dp.toPx(), center = Offset(size.width - 3f, endY))
                    } else {
                        val gap = 3.dp.toPx()
                        val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(3f)
                        val r = CornerRadius(barW / 2f, barW / 2f)
                        for (i in 0 until n) {
                            val x = i * (barW + gap)
                            val v = safeL.getOrElse(i) { safeL.last() }.coerceIn(0.03f, 1f)
                            val d = safeD.getOrElse(i) { 0f }
                            val h = (usableH * v).coerceAtLeast(barW)
                            val color = if (d > 0.12f) palette.reserveDrain else palette.accent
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
                        .background(palette.accentStrong)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$currentPercent%",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.onAccentStrong,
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

/** 7x24 activity heatmap matching Battery Guru's hourly drain grid. */
@Composable
fun ActivityHeatmapGrid(
    rows: List<List<Float>>,
    rowLabels: List<String>,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier
) {
    if (rows.isEmpty()) return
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
                            lerp(palette.pillSoftBg, palette.accentStrong, (0.28f + v * 0.72f).coerceIn(0f, 1f))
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

/** 10-day dual mini-bar chart (saved vs viewed) with dashed top guide and legend. */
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
                val savedH = if (b.saved > 0) (usableH * (b.saved.toFloat() / maxVal)).coerceAtLeast(6.dp.toPx()) else minH
                val viewH = if (b.views > 0) (usableH * (b.views.toFloat() / maxVal)).coerceAtLeast(6.dp.toPx()) else minH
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

/** Rounded quick-tool tile with a scalloped colorful icon badge (2x2 grid). */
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
    Row(
        modifier = modifier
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
                if (selected) Modifier.border(2.dp, palette.activeCardBorder, shape) else Modifier
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScallopedIconBadge(
            icon = icon,
            containerColor = iconBg,
            iconTint = iconTint,
            size = 36.dp,
            iconSize = 18.dp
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

/** Compact multi-segment horizontal bar used for rating breakdown (General / Mature / Adult). */
@Composable
fun MultiSegmentCapsuleBar(
    segments: List<Pair<Float, Color>>,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val total = segments.sumOf { it.first.toDouble() }.toFloat()
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(trackColor, Offset.Zero, size, r)
        if (total <= 0f) return@Canvas
        val nonZero = segments.filter { it.first > 0f }
        val gap = if (nonZero.size > 1) 3.dp.toPx() else 0f
        val availW = (size.width - gap * (nonZero.size - 1)).coerceAtLeast(1f)
        var x = 0f
        for ((value, color) in nonZero) {
            val w = ((value / total) * availW).coerceAtLeast(size.height.coerceAtMost(availW))
            val clampedW = w.coerceAtMost((size.width - x).coerceAtLeast(0f))
            if (clampedW > 0f) {
                drawRoundRect(color, Offset(x, 0f), Size(clampedW, size.height), r)
            }
            x += clampedW + gap
        }
    }
}

/** Formats a percentage ratio cleanly for reserve/stat display. */
internal fun formatSharePercent(count: Int, total: Int): Int =
    if (total <= 0) 0 else ((count.toFloat() / total.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
