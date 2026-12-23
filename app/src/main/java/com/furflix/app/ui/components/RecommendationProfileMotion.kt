package com.furflix.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.ReserveStatsMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tactile spring scale-down feedback for interactive bento cards and tool tiles.
 */
fun Modifier.expressivePressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.975f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bentoPressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Silky staggered card entrance choreography (fade + gentle upward glide + subtle scale).
 */
@Composable
fun StaggeredProfileReveal(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val waitMs = (index.coerceIn(0, 7) * 32L)
        if (waitMs > 0L) delay(waitMs)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value.coerceIn(0f, 1f)
            alpha = p
            translationY = (1f - p) * 18f
            val s = 0.975f + 0.025f * p
            scaleX = s
            scaleY = s
        }
    ) {
        content()
    }
}

/**
 * Smoothly rolling integer counter text for live-updating profile metrics.
 */
@Composable
fun AnimatedCounterText(
    value: Int,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    fontSize: TextUnit = 24.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val animated by animateIntAsState(
        targetValue = value,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "counterRoll"
    )
    Text(
        text = "$prefix$animated$suffix",
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
        modifier = modifier
    )
}

/**
 * One-shot entrance wave animator: when a wavy line first appears on screen, it gently ripples
 * for [rippleDurationMs] and then smoothly eases its amplitude from `1f -> 0f` over
 * [settleDurationMs], settling into a crisp straight line with zero ongoing GPU ticks.
 */
@Composable
internal fun rememberEntranceWaveState(
    rippleDurationMs: Int = 1500,
    settleDurationMs: Int = 850
): Pair<Float, Float> {
    val phaseAnim = remember { Animatable(0f) }
    val ampScaleAnim = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        val totalMs = (rippleDurationMs + settleDurationMs).coerceAtLeast(300)
        coroutineScope {
            launch {
                phaseAnim.animateTo(
                    targetValue = (2.8 * 2.0 * PI).toFloat(),
                    animationSpec = tween(durationMillis = totalMs, easing = LinearEasing)
                )
            }
            delay(rippleDurationMs.toLong())
            ampScaleAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = settleDurationMs, easing = FastOutSlowInEasing)
            )
        }
    }
    return phaseAnim.value to ampScaleAnim.value
}

/**
 * Material 3 Expressive wavy progress track:
 * ripples as an animated sine wave when first displayed, then smoothly flattens into a crisp
 * straight line so the UI stays calm and zero-overhead at rest.
 */
@Composable
fun WavyLinearProgressBar(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp,
    strokeWidth: Dp = 3.2.dp,
    waveAmplitude: Dp = 2.2.dp,
    waveLength: Dp = 15.dp,
    showEndDot: Boolean = false,
    waveDurationMs: Int = 1800
) {
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessLow
        ),
        label = "wavyBarFrac"
    )
    val (phase, ampScale) = rememberEntranceWaveState(
        rippleDurationMs = (waveDurationMs * 0.85f).roundToInt().coerceIn(900, 2200),
        settleDurationMs = 820
    )
    val wavePath = remember { Path() }

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val midY = size.height / 2f
        val sw = strokeWidth.toPx().coerceAtMost(size.height * 0.65f)
        val dotR = if (showEndDot) 2.5.dp.toPx() else 0f
        val lineEnd = if (showEndDot) (size.width - dotR * 2f - 4.dp.toPx()).coerceAtLeast(0f) else size.width
        val fillEnd = (lineEnd * animatedFraction).coerceIn(0f, lineEnd)
        val gap = if (fillEnd > sw && fillEnd < lineEnd - sw) 3.dp.toPx() else 0f

        // Unfilled straight track segment
        val trackStart = (fillEnd + gap).coerceAtMost(lineEnd)
        if (lineEnd - trackStart > 1f) {
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(trackStart, midY - sw / 2f),
                size = Size((lineEnd - trackStart).coerceAtLeast(0f), sw),
                cornerRadius = CornerRadius(sw / 2f, sw / 2f)
            )
        } else if (fillEnd <= 1f && lineEnd > 0f) {
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, midY - sw / 2f),
                size = Size(lineEnd, sw),
                cornerRadius = CornerRadius(sw / 2f, sw / 2f)
            )
        }

        // Filled segment: wavy on initial reveal, then settles into a crisp straight line
        if (fillEnd > 1.5f) {
            val baseAmp = waveAmplitude.toPx().coerceAtMost((size.height - sw) / 2f).coerceAtLeast(0.8f)
            val amp = baseAmp * ampScale
            if (amp <= 0.08f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(0f, midY - sw / 2f),
                    size = Size(fillEnd, sw),
                    cornerRadius = CornerRadius(sw / 2f, sw / 2f)
                )
            } else {
                val wl = waveLength.toPx().coerceAtLeast(8f)
                val step = 2.2f
                val taperPx = (wl * 0.45f).coerceAtMost(fillEnd * 0.35f)
                wavePath.reset()
                var x = 0f
                while (x <= fillEnd) {
                    val edgeEnvelope = when {
                        taperPx <= 0.1f -> 1f
                        x < taperPx -> (x / taperPx).coerceIn(0f, 1f)
                        fillEnd - x < taperPx -> ((fillEnd - x) / taperPx).coerceIn(0f, 1f)
                        else -> 1f
                    }
                    val y = midY + sin((x / wl) * (2.0 * PI) - phase).toFloat() * amp * edgeEnvelope
                    if (x == 0f) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                    x += step
                }
                wavePath.lineTo(fillEnd, midY)
                drawPath(
                    path = wavePath,
                    color = fillColor,
                    style = Stroke(
                        width = sw,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

        if (showEndDot) {
            drawCircle(
                color = fillColor,
                radius = dotR,
                center = Offset(size.width - dotR, midY)
            )
        }
    }
}

/**
 * Tactile mL progress capsule filled with thick pearlescent white viscous liquid that continuously
 * flows, ripples along its vertical meniscus, and drifts glossy bubbles — with split-clip text so
 * the `mL` readout stays razor-sharp across both liquid and empty track regions.
 */
@Composable
fun ViscousLiquidMlBar(
    currentMl: Int,
    capacityMl: Int,
    labelText: String,
    mode: ReserveStatsMode,
    palette: ExpressiveProfilePalette,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    accentRim: Color = palette.accent
) {
    val safeCapacity = capacityMl.coerceAtLeast(1)
    val rawFraction = (currentMl.toFloat() / safeCapacity.toFloat()).coerceIn(0f, 1f)
    val isOverflow = currentMl > safeCapacity
    val animatedFraction by animateFloatAsState(
        targetValue = rawFraction,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessVeryLow
        ),
        label = "viscousMlFrac"
    )

    val flowDuration = when (mode) {
        ReserveStatsMode.BURST -> 1750
        ReserveStatsMode.DISCIPLINE -> 3300
        ReserveStatsMode.RESERVE -> 2400
    }
    val sloshDuration = when (mode) {
        ReserveStatsMode.BURST -> 2200
        ReserveStatsMode.DISCIPLINE -> 3900
        ReserveStatsMode.RESERVE -> 2950
    }
    val infinite = rememberInfiniteTransition(label = "viscousLiquidFlow")
    val flowPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(flowDuration, easing = LinearEasing), RepeatMode.Restart),
        label = "liquidFlowPhase"
    )
    val sloshPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(sloshDuration, easing = LinearEasing), RepeatMode.Restart),
        label = "liquidSloshPhase"
    )
    val driftProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "liquidBubbleDrift"
    )

    val bodyPath = remember { Path() }
    val streakPath1 = remember { Path() }
    val streakPath2 = remember { Path() }

    val chamberBg = if (palette.isDark) {
        Color(0xFF171D26).copy(alpha = 0.90f)
    } else {
        Color(0xFF222A33).copy(alpha = 0.78f)
    }
    val rimColor = if (isOverflow) {
        accentRim.copy(alpha = 0.85f)
    } else {
        accentRim.copy(alpha = if (palette.isDark) 0.34f else 0.42f)
    }

    // Thick creamy pearlescent white tones subtly harmonized with active stats mode
    val liquidTop = Color(0xFFFFFFFF)
    val liquidMid = when (mode) {
        ReserveStatsMode.DISCIPLINE -> Color(0xFFF3FBF8)
        ReserveStatsMode.BURST -> Color(0xFFFFF6FA)
        ReserveStatsMode.RESERVE -> Color(0xFFF6F7FB)
    }
    val liquidBottom = when (mode) {
        ReserveStatsMode.DISCIPLINE -> Color(0xFFD5EAE4)
        ReserveStatsMode.BURST -> Color(0xFFF0D9E5)
        ReserveStatsMode.RESERVE -> Color(0xFFD9DFEC)
    }
    val waveTint = when (mode) {
        ReserveStatsMode.DISCIPLINE -> Color(0xFFC2E5DC)
        ReserveStatsMode.BURST -> Color(0xFFEFC6DC)
        ReserveStatsMode.RESERVE -> Color(0xFFCBD4E6)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .border(width = if (isOverflow) 1.5.dp else 1.dp, color = rimColor, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            // Recessed chamber track
            drawRect(color = chamberBg)
            // Subtle inner glass highlight along top wall of chamber
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.10f),
                    0.4f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.22f)
                )
            )

            val fillX = (w * animatedFraction).coerceIn(0f, w)
            if (fillX > 2f) {
                val meniscusAmp = if (animatedFraction in 0.03f..0.97f) {
                    (if (mode == ReserveStatsMode.BURST) 5.5.dp else 4.2.dp).toPx()
                } else {
                    0f
                }

                // 1. Thick white viscous liquid silhouette with organic undulating leading meniscus
                bodyPath.reset()
                bodyPath.moveTo(0f, 0f)
                val edgeXTop = (fillX + meniscusAmp * sin(sloshPhase)).coerceIn(0f, w)
                bodyPath.lineTo(edgeXTop, 0f)
                val vSteps = 18
                for (i in 1..vSteps) {
                    val t = i.toFloat() / vSteps.toFloat()
                    val y = t * h
                    val bulge = sin(t * PI).toFloat() * meniscusAmp * 0.55f
                    val ripple = sin(t * 2.4 * PI + sloshPhase).toFloat() * meniscusAmp * 0.65f +
                        cos(t * 4.2 * PI - flowPhase).toFloat() * meniscusAmp * 0.30f
                    val x = (fillX + bulge + ripple).coerceIn(0f, w)
                    bodyPath.lineTo(x, y)
                }
                bodyPath.lineTo(0f, h)
                bodyPath.close()

                drawPath(
                    path = bodyPath,
                    brush = Brush.verticalGradient(
                        0f to liquidTop,
                        0.48f to liquidMid,
                        1f to liquidBottom
                    )
                )

                // 2. Internal flowing viscous currents (two layered moving ribbons clipped to fill)
                clipRect(left = 0f, top = 0f, right = (fillX + meniscusAmp).coerceAtMost(w), bottom = h) {
                    val wl1 = (w * 0.42f).coerceAtLeast(36.dp.toPx())
                    val wl2 = (w * 0.31f).coerceAtLeast(28.dp.toPx())
                    streakPath1.reset()
                    streakPath2.reset()
                    val xStep = 5f
                    val maxX = (fillX + meniscusAmp).coerceAtMost(w)
                    var x = 0f
                    while (x <= maxX + xStep) {
                        val cx = x.coerceAtMost(maxX)
                        val y1 = h * 0.38f + sin((cx / wl1) * 2.0 * PI - flowPhase).toFloat() * (h * 0.14f)
                        val y2 = h * 0.66f + cos((cx / wl2) * 2.0 * PI - flowPhase * 1.35f + 1.1f).toFloat() * (h * 0.13f)
                        if (x == 0f) {
                            streakPath1.moveTo(cx, y1)
                            streakPath2.moveTo(cx, y2)
                        } else {
                            streakPath1.lineTo(cx, y1)
                            streakPath2.lineTo(cx, y2)
                        }
                        x += xStep
                    }
                    // Creamy viscous shadow swirl
                    drawPath(
                        path = streakPath2,
                        color = waveTint.copy(alpha = 0.55f),
                        style = Stroke(width = (h * 0.20f).coerceAtLeast(4f), cap = StrokeCap.Round)
                    )
                    // Bright glossy flowing white current
                    drawPath(
                        path = streakPath1,
                        color = Color.White.copy(alpha = 0.82f),
                        style = Stroke(width = (h * 0.16f).coerceAtLeast(3.5f), cap = StrokeCap.Round)
                    )

                    // 3. Drifting glossy viscous pearls/droplets inside the liquid
                    val bubbleCount = if (mode == ReserveStatsMode.BURST) 6 else 4
                    for (b in 0 until bubbleCount) {
                        val seed = b / bubbleCount.toFloat()
                        val prog = (driftProgress + seed) % 1f
                        val bx = prog * maxX
                        val by = h * (0.28f + 0.44f * ((b * 37 % 10) / 10f)) +
                            sin(sloshPhase + b * 1.4f) * (h * 0.08f)
                        val br = (2.0f + (b % 3) * 0.9f).dp.toPx().coerceAtMost(h * 0.14f)
                        drawCircle(
                            color = waveTint.copy(alpha = 0.42f),
                            radius = br * 1.25f,
                            center = Offset(bx, by + 0.8f)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.92f),
                            radius = br,
                            center = Offset(bx, by)
                        )
                    }

                    // 4. Wet specular gloss line along top surface of the viscous liquid
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0.25f),
                            0.5f to Color.White.copy(alpha = 0.80f),
                            1f to Color.White.copy(alpha = 0.30f)
                        ),
                        topLeft = Offset(h * 0.22f, h * 0.12f),
                        size = Size((maxX - h * 0.44f).coerceAtLeast(0f), (h * 0.12f).coerceAtLeast(2f)),
                        cornerRadius = CornerRadius(h * 0.06f, h * 0.06f)
                    )
                }

                // 5. Subtle viscous edge sheen right along the advancing meniscus
                if (meniscusAmp > 0f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                            center = Offset(fillX, h * 0.5f),
                            radius = h * 0.45f
                        ),
                        radius = h * 0.45f,
                        center = Offset(fillX, h * 0.5f)
                    )
                }
            }
        }

        // Split-clip crisp label: dark ink over white liquid, bright white over dark chamber track
        Text(
            text = labelText,
            fontSize = if (height >= 40.dp) 13.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF3F6FA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.drawWithContent {
                val splitX = size.width * animatedFraction
                clipRect(left = splitX, top = 0f, right = size.width, bottom = size.height) {
                    this@drawWithContent.drawContent()
                }
            }
        )
        Text(
            text = labelText,
            fontSize = if (height >= 40.dp) 13.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF141B24),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.drawWithContent {
                val splitX = size.width * animatedFraction
                clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                    this@drawWithContent.drawContent()
                }
            }
        )
    }
}

/**
 * Mode-specific animated ambient backdrop inside the Reserve/Discipline/Burst hero card & detail card:
 * - [ReserveStatsMode.RESERVE]: calm liquid drift contour & soft pearlescent shimmer.
 * - [ReserveStatsMode.DISCIPLINE]: slow zen breathing concentric aura rings + rising jade-gold motes.
 * - [ReserveStatsMode.BURST]: high-energy rising splash droplets + surging overdrive pulse rings.
 */
@Composable
fun ReserveModeAmbientCanvas(
    mode: ReserveStatsMode,
    accent: Color,
    highlight: Color,
    isActivePulse: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "reserveModeAmbient")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (mode) {
                    ReserveStatsMode.BURST -> if (isActivePulse) 2200 else 3200
                    ReserveStatsMode.DISCIPLINE -> 5200
                    ReserveStatsMode.RESERVE -> 4400
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambientPhase"
    )
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (mode == ReserveStatsMode.BURST) 1300 else 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ambientBreath"
    )
    val contourPath = remember { Path() }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        when (mode) {
            ReserveStatsMode.RESERVE -> {
                // Soft flowing horizon ribbon in card corner
                contourPath.reset()
                val baseY = h * 0.78f
                val amp = 7.dp.toPx()
                val step = 10f
                var x = 0f
                while (x <= w + step) {
                    val cx = x.coerceAtMost(w)
                    val y = baseY + sin((cx / w) * 3.0 * PI + phase * 2.0 * PI).toFloat() * amp
                    if (x == 0f) contourPath.moveTo(cx, y) else contourPath.lineTo(cx, y)
                    x += step
                }
                drawPath(
                    path = contourPath,
                    color = accent.copy(alpha = 0.09f + 0.04f * breath),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.11f + 0.05f * breath), Color.Transparent),
                        center = Offset(w * 0.16f, h * 0.65f),
                        radius = h * 0.62f
                    ),
                    radius = h * 0.62f,
                    center = Offset(w * 0.16f, h * 0.65f)
                )
            }

            ReserveStatsMode.DISCIPLINE -> {
                // Serene Zen concentric breathing aura centered near top-right + ascending gold-jade motes
                val center = Offset(w * 0.84f, h * 0.30f)
                val maxR = h * 0.85f
                for (ring in 0..2) {
                    val p = (phase + ring * 0.33f) % 1f
                    val r = maxR * (0.24f + 0.76f * p)
                    val a = ((1f - p) * 0.22f).coerceIn(0f, 0.24f)
                    drawCircle(
                        color = accent.copy(alpha = a),
                        radius = r,
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(highlight.copy(alpha = 0.12f + 0.06f * breath), Color.Transparent),
                        center = center,
                        radius = h * 0.55f
                    ),
                    radius = h * 0.55f,
                    center = center
                )
                for (m in 0..5) {
                    val p = (phase + m * 0.17f) % 1f
                    val mx = w * (0.12f + 0.78f * ((m * 29 % 10) / 10f)) + sin(p * 2.0 * PI + m).toFloat() * 8.dp.toPx()
                    val my = h * (1f - p)
                    val ma = sin(p * PI).toFloat() * 0.32f
                    drawCircle(
                        color = if (m % 2 == 0) highlight.copy(alpha = ma) else accent.copy(alpha = ma),
                        radius = (1.8f + (m % 2) * 0.8f).dp.toPx(),
                        center = Offset(mx, my)
                    )
                }
            }

            ReserveStatsMode.BURST -> {
                // High-energy rising splash droplets + surging hot plasma glow
                val glowCenter = Offset(w * 0.20f, h * 0.70f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.18f + 0.10f * breath), Color.Transparent),
                        center = glowCenter,
                        radius = h * (0.65f + 0.14f * breath)
                    ),
                    radius = h * (0.65f + 0.14f * breath),
                    center = glowCenter
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(highlight.copy(alpha = 0.14f + 0.07f * breath), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.24f),
                        radius = h * 0.50f
                    ),
                    radius = h * 0.50f,
                    center = Offset(w * 0.88f, h * 0.24f)
                )
                val drops = if (isActivePulse) 10 else 7
                for (d in 0 until drops) {
                    val p = (phase + d * (1f / drops)) % 1f
                    val dx = w * (0.08f + 0.86f * ((d * 43 % 11) / 11f)) +
                        sin(p * 3.0 * PI + d * 1.1f).toFloat() * 6.dp.toPx()
                    val dy = h * (1.05f - p * 1.1f)
                    val da = sin(p * PI).toFloat() * (if (isActivePulse) 0.45f else 0.30f)
                    val r = (2.2f + (d % 3) * 1.1f).dp.toPx()
                    val color = when (d % 3) {
                        0 -> Color.White.copy(alpha = da * 0.9f)
                        1 -> accent.copy(alpha = da)
                        else -> highlight.copy(alpha = da)
                    }
                    drawCircle(color = color, radius = r, center = Offset(dx, dy))
                }
            }
        }
    }
}
