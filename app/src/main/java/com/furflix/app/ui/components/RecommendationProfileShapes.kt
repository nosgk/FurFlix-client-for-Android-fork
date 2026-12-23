package com.furflix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BarChart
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidFrostedSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Flat Material 3 Expressive tonal bento card (tactile press bounce, animated selection ring, Liquid Glass aware). */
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
    val animatedBorder by animateColorAsState(
        targetValue = if (selected && selectedBorderColor.alpha > 0f) selectedBorderColor else Color.Transparent,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "bentoBorderColor"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.expressivePressScale(interactionSource) else Modifier)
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
                if (animatedBorder.alpha > 0.01f) {
                    Modifier.border(2.dp, animatedBorder, shape)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = indication,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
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

/** Soft 4-lobe Material 3 Expressive organic clover silhouette with gentle ambient sway. */
@Composable
fun OrganicBlobWatermark(color: Color, modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "organicBlobFloat")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Restart),
        label = "blobAngle"
    )
    val breath by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "blobBreath"
    )
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val cx = size.width * 0.72f
        val cy = size.height * 0.34f
        val baseR = size.minDimension * 0.56f * breath
        path.reset()
        val steps = 72
        for (i in 0..steps) {
            val theta = (i.toDouble() / steps) * 2.0 * PI
            val r = baseR * (1.0 + 0.14 * cos(4.0 * theta - 0.6))
            val x = cx + (r * cos(theta)).toFloat()
            val y = cy + (r * sin(theta)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        withTransform({ rotate(degrees = angle, pivot = Offset(cx, cy)) }) {
            drawPath(path, color = color)
        }
    }
}

/**
 * 12-lobe scalloped M3 Expressive "cookie" badge whose scalloped ring smoothly rotates
 * continuously while keeping the percentage readout steady and upright, optionally adorned
 * with a glossy maturity sweep ring.
 */
@Composable
fun ScallopedCookieBadge(
    valueText: String,
    unitText: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 74.dp,
    rotating: Boolean = true,
    progressFraction: Float? = null,
    ringAccentColor: Color = contentColor
) {
    val infinite = rememberInfiniteTransition(label = "cookieSpin")
    val rotationDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cookieRotation"
    )
    val arcOrbitDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9_500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cookieOrbit"
    )
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val animFrac by animateFloatAsState(
        targetValue = if (revealed) (progressFraction ?: 0f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "cookieProgress"
    )
    val path = remember { Path() }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val baseR = this.size.minDimension * 0.445f
            path.reset()
            val steps = 96
            for (i in 0..steps) {
                val theta = (i.toDouble() / steps) * 2.0 * PI
                val r = baseR * (1.0 + 0.068 * cos(12.0 * theta))
                val x = cx + (r * cos(theta)).toFloat()
                val y = cy + (r * sin(theta)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            withTransform({
                if (rotating) rotate(degrees = rotationDeg, pivot = Offset(cx, cy))
            }) {
                drawPath(path, color = containerColor)
                drawPath(
                    path = path,
                    color = ringAccentColor.copy(alpha = 0.22f),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }

            if (progressFraction != null) {
                val ringStroke = 2.6.dp.toPx()
                val ringRadius = baseR * 0.78f
                val arcTopLeft = Offset(cx - ringRadius, cy - ringRadius)
                val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
                drawArc(
                    color = ringAccentColor.copy(alpha = 0.16f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                )
                val sweep = (360f * animFrac).coerceAtLeast(if (animFrac > 0.01f) 18f else 0f)
                if (sweep > 1f) {
                    val startAngle = if (rotating) -90f + arcOrbitDeg else -90f
                    drawArc(
                        color = ringAccentColor.copy(alpha = 0.85f),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                    )
                    val tipRad = Math.toRadians((startAngle + sweep).toDouble())
                    val tipX = cx + (ringRadius * cos(tipRad)).toFloat()
                    val tipY = cy + (ringRadius * sin(tipRad)).toFloat()
                    drawCircle(
                        color = ringAccentColor,
                        radius = 2.6.dp.toPx(),
                        center = Offset(tipX, tipY)
                    )
                }
            }
        }
        val parsedInt = valueText.toIntOrNull()
        val animatedInt by animateIntAsState(
            targetValue = parsedInt ?: 0,
            animationSpec = tween(520, easing = FastOutSlowInEasing),
            label = "cookieValRoll"
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (parsedInt != null) animatedInt.toString() else valueText,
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

/** Thick rounded-cap circular arc gauge with reveal sweep, glowing endpoint, and optional overflow ring. */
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
    unitText: String = "%",
    displayValue: Int = percent,
    overflowProgress: Float = 0f,
    overflowColor: Color = progressColor
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }
    val animated by animateFloatAsState(
        targetValue = if (revealed) (percent.coerceIn(0, 100) / 100f) else 0f,
        animationSpec = tween(720, easing = FastOutSlowInEasing),
        label = "arcGauge"
    )
    val animatedOverflow by animateFloatAsState(
        targetValue = if (revealed) overflowProgress.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(780, easing = FastOutSlowInEasing),
        label = "arcGaugeOverflow"
    )
    val animatedNumber by animateIntAsState(
        targetValue = if (revealed) displayValue else 0,
        animationSpec = tween(620, easing = FastOutSlowInEasing),
        label = "arcGaugeNum"
    )
    val infinite = rememberInfiniteTransition(label = "arcGaugePulse")
    val tipGlow by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "arcTipGlow"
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
                val sweep = 360f * animated
                drawArc(
                    color = progressColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = sw, cap = StrokeCap.Round)
                )
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val radius = (this.size.minDimension - sw) / 2f
                val rad = Math.toRadians((-90f + sweep).toDouble())
                val tx = cx + (radius * cos(rad)).toFloat()
                val ty = cy + (radius * sin(rad)).toFloat()
                drawCircle(
                    color = progressColor.copy(alpha = 0.28f * tipGlow),
                    radius = sw * 0.92f,
                    center = Offset(tx, ty)
                )
            }
            if (animatedOverflow > 0.01f) {
                val innerInset = inset + sw * 1.15f
                val innerDim = (this.size.minDimension - innerInset * 2f).coerceAtLeast(4f)
                drawArc(
                    color = overflowColor.copy(alpha = 0.85f),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedOverflow,
                    useCenter = false,
                    topLeft = Offset(innerInset, innerInset),
                    size = Size(innerDim, innerDim),
                    style = Stroke(width = (sw * 0.55f).coerceAtLeast(2.5f), cap = StrokeCap.Round)
                )
            }
        }
        val compactFontSize = if (animatedNumber >= 100) (valueFontSize.value * 0.84f).sp else valueFontSize
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = animatedNumber.toString(),
                fontSize = compactFontSize,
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
    onSelectLine: (Boolean) -> Unit,
    activeBgColor: Color = palette.accentStrong,
    activeFgColor: Color = palette.onAccentStrong
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val lineBg by animateColorAsState(
            if (showLine) activeBgColor else palette.barTrack,
            tween(220),
            label = "lineToggleBg"
        )
        val barBg by animateColorAsState(
            if (!showLine) activeBgColor else palette.barTrack,
            tween(220),
            label = "barToggleBg"
        )
        val lineCorner by animateDpAsState(if (showLine) 17.dp else 11.dp, tween(220), label = "lineCorner")
        val barCorner by animateDpAsState(if (!showLine) 17.dp else 11.dp, tween(220), label = "barCorner")
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(lineCorner))
                .background(lineBg)
                .clickable { onSelectLine(true) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ShowChart,
                contentDescription = lineCd,
                tint = if (showLine) activeFgColor else palette.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(barCorner))
                .background(barBg)
                .clickable { onSelectLine(false) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.BarChart,
                contentDescription = barCd,
                tint = if (!showLine) activeFgColor else palette.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Material 3 Expressive sine-wave divider that ripples briefly on reveal, then settles into a clean straight line. */
@Composable
fun WavyDivider(color: Color, modifier: Modifier = Modifier) {
    val (phase, ampScale) = rememberEntranceWaveState(rippleDurationMs = 1500, settleDurationMs = 850)
    val path = remember { Path() }
    Canvas(modifier = modifier.fillMaxWidth().height(10.dp)) {
        val midY = size.height / 2f
        val sw = 1.6.dp.toPx()
        val amp = 3.dp.toPx() * ampScale
        if (amp <= 0.08f) {
            drawLine(
                color = color,
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = sw,
                cap = StrokeCap.Round
            )
            return@Canvas
        }
        val waveLen = 14.dp.toPx()
        path.reset()
        var x = 0f
        while (x <= size.width) {
            val y = midY + (sin((x / waveLen) * 2.0 * PI - phase) * amp).toFloat()
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += 2.2f
        }
        drawPath(path, color = color, style = Stroke(width = sw, cap = StrokeCap.Round))
    }
}

/** Expressive flowing wavy-line progress bar (upgraded from static capsule bar). */
@Composable
fun SplitCapsuleBar(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val effectiveHeight = height.coerceAtLeast(8.dp)
    val strokeW = (effectiveHeight * 0.34f).coerceIn(2.4.dp, 3.6.dp)
    val amp = (effectiveHeight * 0.24f).coerceIn(1.5.dp, 2.5.dp)
    WavyLinearProgressBar(
        fraction = fraction,
        fillColor = fillColor,
        trackColor = trackColor,
        modifier = modifier,
        height = effectiveHeight,
        strokeWidth = strokeW,
        waveAmplitude = amp,
        waveLength = 15.dp,
        showEndDot = false,
        waveDurationMs = 1850
    )
}

/** Tactile Material 3 Expressive segmented pill selector (optional accent override for stats modes). */
@Composable
fun ExpressiveSegmentedPills(
    options: List<String>,
    selectedIndex: Int,
    palette: ExpressiveProfilePalette,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    vibrant: Boolean = true,
    activeBgOverride: Color? = null,
    activeFgOverride: Color? = null
) {
    val haptic = LocalHapticFeedback.current
    val activeBg = activeBgOverride ?: if (vibrant) palette.pillAccentBg else palette.accentStrong
    val activeFg = activeFgOverride ?: if (vibrant) palette.pillAccentFg else palette.onAccentStrong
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
                tween(220, easing = FastOutSlowInEasing),
                label = "segPillBg$index"
            )
            val fg by animateColorAsState(
                if (selected) activeFg else palette.textPrimary,
                tween(220, easing = FastOutSlowInEasing),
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

/** Flowing wavy-line preference track with a terminal accent dot. */
@Composable
fun DottedProgressTrack(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    WavyLinearProgressBar(
        fraction = fraction,
        fillColor = fillColor,
        trackColor = trackColor,
        modifier = modifier,
        height = 10.dp,
        strokeWidth = 2.7.dp,
        waveAmplitude = 2.0.dp,
        waveLength = 14.dp,
        showEndDot = true,
        waveDurationMs = 2000
    )
}
