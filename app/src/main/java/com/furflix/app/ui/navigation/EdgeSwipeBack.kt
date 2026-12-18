package com.furflix.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt

/** Screen edge where a horizontal edge-swipe-back gesture started. */
enum class SwipeEdge {
    LEFT,
    RIGHT
}

/**
 * Pure-Kotlin geometry and threshold logic for the in-app horizontal edge-swipe back gesture.
 */
object EdgeSwipeBackLogic {
    private const val HORIZONTAL_SLOPE_RATIO = 1.35f
    private const val FLING_DISTANCE_FRACTION = 0.42f
    private const val MAX_PROGRESS = 1.35f

    fun detectEdge(startX: Float, containerWidth: Float, edgeWidthPx: Float): SwipeEdge? {
        if (containerWidth <= edgeWidthPx * 2f || edgeWidthPx <= 0f) return null
        return when {
            startX <= edgeWidthPx -> SwipeEdge.LEFT
            startX >= containerWidth - edgeWidthPx -> SwipeEdge.RIGHT
            else -> null
        }
    }

    fun inwardDelta(edge: SwipeEdge, totalDx: Float): Float = when (edge) {
        SwipeEdge.LEFT -> totalDx
        SwipeEdge.RIGHT -> -totalDx
    }

    fun shouldCapture(
        edge: SwipeEdge,
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float
    ): Boolean {
        val inward = inwardDelta(edge, totalDx)
        return inward > touchSlopPx && inward > abs(totalDy) * HORIZONTAL_SLOPE_RATIO
    }

    fun shouldAbort(
        edge: SwipeEdge,
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float
    ): Boolean {
        val inward = inwardDelta(edge, totalDx)
        if (inward < -touchSlopPx) return true
        return abs(totalDy) > touchSlopPx && abs(totalDy) >= abs(totalDx)
    }

    fun progress(inwardPx: Float, triggerDistancePx: Float): Float {
        if (triggerDistancePx <= 0f || inwardPx <= 0f) return 0f
        return (inwardPx / triggerDistancePx).coerceIn(0f, MAX_PROGRESS)
    }

    fun shouldTriggerBack(
        inwardPx: Float,
        triggerDistancePx: Float,
        inwardVelocityPxPerSec: Float,
        minFlingVelocityPxPerSec: Float
    ): Boolean {
        if (triggerDistancePx <= 0f) return false
        if (inwardPx >= triggerDistancePx) return true
        return inwardPx >= triggerDistancePx * FLING_DISTANCE_FRACTION &&
            inwardVelocityPxPerSec >= minFlingVelocityPxPerSec
    }
}

/**
 * Wraps the navigation content to provide an optional horizontal edge-swipe-back gesture
 * from either the left or right screen edge with live damped translation and a floating
 * directional indicator pill.
 */
@Composable
fun EdgeSwipeBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val haptic = LocalHapticFeedback.current

    val currentOnBack by rememberUpdatedState(onBack)
    val currentHaptic by rememberUpdatedState(haptic)

    val edgeWidthPx = with(density) { 30.dp.toPx() }
    val triggerDistancePx = with(density) { 80.dp.toPx() }
    val maxShiftPx = with(density) { 42.dp.toPx() }
    val minFlingVelocityPx = with(density) { 680.dp.toPx() }
    val touchSlopPx = viewConfig.touchSlop

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var activeEdge by remember { mutableStateOf<SwipeEdge?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var rawDragPx by remember { mutableFloatStateOf(0f) }
    var touchY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            isDragging = false
            rawDragPx = 0f
            activeEdge = null
        }
    }

    val animatedDragPx by animateFloatAsState(
        targetValue = if (isDragging) rawDragPx else 0f,
        animationSpec = if (isDragging) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "edgeSwipeBackOffset"
    )

    val progress = EdgeSwipeBackLogic.progress(animatedDragPx, triggerDistancePx)
    val isReady = progress >= 1f

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(enabled, edgeWidthPx, triggerDistancePx, touchSlopPx) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val edge = EdgeSwipeBackLogic.detectEdge(
                        startX = down.position.x,
                        containerWidth = size.width.toFloat(),
                        edgeWidthPx = edgeWidthPx
                    ) ?: return@awaitEachGesture

                    val pointerId = down.id
                    val startX = down.position.x
                    val startY = down.position.y
                    var captured = false
                    var crossedThreshold = false
                    var latestInward = 0f
                    var cancelled = false
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val activeChanges = event.changes.filter { it.pressed }
                        if (activeChanges.size > 1) {
                            // Multi-touch (e.g. pinch-to-zoom) cancels edge back cleanly.
                            cancelled = true
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            latestInward = EdgeSwipeBackLogic.inwardDelta(edge, change.position.x - startX)
                            if (captured) change.consume()
                            break
                        }

                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val totalDx = change.position.x - startX
                        val totalDy = change.position.y - startY

                        if (!captured) {
                            if (EdgeSwipeBackLogic.shouldAbort(edge, totalDx, totalDy, touchSlopPx)) {
                                return@awaitEachGesture
                            }
                            if (EdgeSwipeBackLogic.shouldCapture(edge, totalDx, totalDy, touchSlopPx)) {
                                captured = true
                                activeEdge = edge
                                isDragging = true
                                touchY = startY
                            }
                        }

                        if (captured) {
                            change.consume()
                            val inward = EdgeSwipeBackLogic.inwardDelta(edge, totalDx).coerceAtLeast(0f)
                            latestInward = inward
                            touchY = change.position.y
                            rawDragPx = inward

                            val nowReady = inward >= triggerDistancePx
                            if (nowReady && !crossedThreshold) {
                                crossedThreshold = true
                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (!nowReady && crossedThreshold) {
                                crossedThreshold = false
                            }
                        }
                    }

                    if (captured) {
                        val rawVelX = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                        val inwardVel = EdgeSwipeBackLogic.inwardDelta(edge, rawVelX)
                        val shouldFire = !cancelled && EdgeSwipeBackLogic.shouldTriggerBack(
                            inwardPx = latestInward,
                            triggerDistancePx = triggerDistancePx,
                            inwardVelocityPxPerSec = inwardVel,
                            minFlingVelocityPxPerSec = minFlingVelocityPx
                        )
                        isDragging = false
                        rawDragPx = 0f
                        if (shouldFire) {
                            currentOnBack()
                        }
                    }
                }
            }
    ) {
        val edgeNow = activeEdge
        val shiftFraction = (animatedDragPx / (triggerDistancePx * 1.4f)).coerceIn(0f, 1f)
        val visualShift = if (edgeNow != null && shiftFraction > 0.002f) {
            val amount = maxShiftPx * shiftFraction
            if (edgeNow == SwipeEdge.LEFT) amount else -amount
        } else {
            0f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (visualShift != 0f) {
                        translationX = visualShift
                    }
                }
        ) {
            content()
        }

        if (edgeNow != null && progress > 0.04f && containerSize.height > 0) {
            val pillBg by animateColorAsState(
                targetValue = if (isReady) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f)
                },
                label = "edgeBackBg"
            )
            val pillFg by animateColorAsState(
                targetValue = if (isReady) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                label = "edgeBackFg"
            )

            val pillWidthDp = (28f + 16f * progress.coerceIn(0f, 1.15f)).dp
            val pillHeightDp = 52.dp
            val pillHeightPx = with(density) { pillHeightDp.toPx() }
            val marginPx = with(density) { 12.dp.toPx() }
            val maxY = (containerSize.height - pillHeightPx - marginPx).coerceAtLeast(marginPx)
            val clampedY = (touchY - pillHeightPx * 0.5f).coerceIn(marginPx, maxY).roundToInt()

            val shape = if (edgeNow == SwipeEdge.LEFT) {
                RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp)
            } else {
                RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
            }
            val align = if (edgeNow == SwipeEdge.LEFT) Alignment.TopStart else Alignment.TopEnd

            Surface(
                shape = shape,
                color = pillBg,
                shadowElevation = 6.dp,
                border = BorderStroke(
                    0.75.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isReady) 0.1f else 0.45f)
                ),
                modifier = Modifier
                    .align(align)
                    .zIndex(12f)
                    .offset { IntOffset(0, clampedY) }
                    .width(pillWidthDp)
                    .height(pillHeightDp)
                    .graphicsLayer {
                        alpha = (progress * 1.4f).coerceIn(0f, 1f)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = pillFg,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
