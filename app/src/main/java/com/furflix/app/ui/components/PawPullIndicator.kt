package com.furflix.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.furflix.app.R

/**
 * Silky 1:1 finger-tracked paw pull-to-refresh indicator with bouncy threshold pop
 * and lively orbital spinning + breathing animation while refreshing.
 */
@Composable
fun PawPullIndicator(
    isRefreshing: Boolean,
    pullProgress: Float,
    modifier: Modifier = Modifier
) {
    val clampedProgress = pullProgress.coerceIn(0f, 1.6f)
    val arcProgress = if (isRefreshing) 1f else clampedProgress.coerceIn(0f, 1f)
    val isReady = isRefreshing || clampedProgress >= 1f

    // Bouncy jelly pop the instant the pull crosses the trigger threshold
    val readyScale by animateFloatAsState(
        targetValue = if (isReady && !isRefreshing) 1.14f else 1f,
        animationSpec = spring(
            dampingRatio = 0.42f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pawReadyPop"
    )

    // Continuous lively orbital spinner & gentle breathing when refreshing
    val spinAngle: Float
    val pulseScale: Float
    val wiggleDeg: Float
    if (isRefreshing) {
        val infinite = rememberInfiniteTransition(label = "pawRefreshLoop")
        spinAngle = infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 820, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pawOrbit"
        ).value
        pulseScale = infinite.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pawPulse"
        ).value
        wiggleDeg = infinite.animateFloat(
            initialValue = -9f,
            targetValue = 9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pawWiggle"
        ).value
    } else {
        spinAngle = 0f
        pulseScale = (0.76f + 0.24f * arcProgress).coerceIn(0.76f, 1.08f)
        wiggleDeg = -18f + 22f * arcProgress
    }

    Box(modifier = modifier.size(48.dp), contentAlignment = Alignment.Center) {
        val accentColor = androidx.compose.material3.MaterialTheme.colorScheme.primary
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 3.dp.toPx()
            val arcSize = size.minDimension - strokeWidth
            val topLeft = Offset((size.width - arcSize) / 2f, (size.height - arcSize) / 2f)

            // Track ring
            drawArc(
                color = Color.White.copy(alpha = 0.20f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                topLeft = topLeft,
                size = Size(arcSize, arcSize)
            )

            if (isRefreshing) {
                // Smooth rotating orbital arc while loading
                drawArc(
                    color = accentColor,
                    startAngle = -90f + spinAngle,
                    sweepAngle = 255f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    topLeft = topLeft,
                    size = Size(arcSize, arcSize)
                )
            } else {
                // Direct 1:1 finger-tracked arc (zero tween lag)
                drawArc(
                    color = if (isReady) accentColor else accentColor.copy(alpha = 0.78f),
                    startAngle = -90f + (clampedProgress - 1f).coerceAtLeast(0f) * 70f,
                    sweepAngle = 360f * arcProgress,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    topLeft = topLeft,
                    size = Size(arcSize, arcSize)
                )
            }
        }

        Icon(
            imageVector = Icons.Default.Pets,
            contentDescription = stringResource(R.string.cd_pull_to_refresh),
            tint = if (isReady) accentColor else Color.White.copy(alpha = 0.65f + 0.35f * arcProgress),
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    val s = pulseScale * readyScale
                    scaleX = s
                    scaleY = s
                    rotationZ = wiggleDeg
                }
        )
    }
}
