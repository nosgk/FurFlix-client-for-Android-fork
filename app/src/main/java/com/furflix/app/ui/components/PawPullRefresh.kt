package com.furflix.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassChip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Silky jelly-elastic pull-to-refresh physics engine shared by [PawPullRefreshBox] and [HomeScreen].
 *
 * Physics highlights:
 * - Asymptotic rubber-band curve `M * (r * k) / (M + r * k)`: responsive 0.58x initial follow-through
 *   with smooth progressive resistance and zero hard-wall slam or `sqrt` jump near zero;
 * - Bidirectional finger tracking: pushing back UP smoothly retracts the pull 1:1 before scrolling;
 * - Haptic pop on crossing trigger threshold, triggering refresh on release with a bouncy jelly
 *   spring settling at rest height (or soft elastic snap-back if canceled);
 * - Jelly squash-and-stretch scale factors (`jellyScaleX`, `jellyScaleY`) for the floating paw pill.
 */
@Stable
class JellyPullRefreshState internal constructor(
    val triggerDistancePx: Float,
    val refreshRestPx: Float,
    val maxStretchPx: Float,
    private val scope: CoroutineScope,
    private val isEnabledProvider: () -> Boolean,
    private val isRefreshingProvider: () -> Boolean,
    private val onRefreshProvider: () -> Unit,
    private val onThresholdCrossed: (reached: Boolean) -> Unit
) {
    private val offsetAnim = Animatable(0f)
    private var rawPullPx by mutableFloatStateOf(0f)
    private var thresholdReached by mutableStateOf(false)
    private var dragging by mutableStateOf(false)

    /** Hardware-accelerated vertical translation (px) to apply to scrollable content via `graphicsLayer`. */
    val contentOffsetPx: Float
        get() = offsetAnim.value.coerceAtLeast(0f)

    /** Normalized pull progress (0f..1.6f); >= 1f means release will trigger refresh. */
    val progress: Float
        get() = (contentOffsetPx / triggerDistancePx.coerceAtLeast(1f)).coerceIn(0f, 1.8f)

    /** True whenever the jelly indicator should be visible (dragging, rebounding, or refreshing). */
    val isIndicatorVisible: Boolean
        get() = contentOffsetPx > 1.5f || isRefreshingProvider()

    /** Subtle jelly stretch vertically & squash horizontally when over-stretching past threshold. */
    val jellyScaleY: Float
        get() {
            val over = (progress - 0.85f).coerceAtLeast(0f)
            return (1f + over * 0.16f).coerceIn(0.92f, 1.16f)
        }

    val jellyScaleX: Float
        get() {
            val over = (progress - 0.85f).coerceAtLeast(0f)
            return (1f - over * 0.10f).coerceIn(0.88f, 1.06f)
        }

    /** Indicator opacity smoothly fades in during the first 35% of the pull. */
    val indicatorAlpha: Float
        get() = if (isRefreshingProvider()) 1f else (progress / 0.35f).coerceIn(0f, 1f)

    /** Floating indicator Y translation so it drops down fluidly like jelly from the top edge. */
    val indicatorTranslationYPx: Float
        get() = (contentOffsetPx * 0.42f - 14f * (1f - indicatorAlpha)).coerceAtLeast(-12f)

    internal fun syncRefreshingState(refreshing: Boolean) {
        if (refreshing) {
            dragging = false
            rawPullPx = inverseRubberBand(refreshRestPx, maxStretchPx)
            scope.launch {
                offsetAnim.animateTo(
                    targetValue = refreshRestPx,
                    animationSpec = spring(
                        dampingRatio = 0.50f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        } else if (!dragging) {
            rawPullPx = 0f
            thresholdReached = false
            if (offsetAnim.value > 0.5f) {
                scope.launch {
                    offsetAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.64f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            } else {
                scope.launch { offsetAnim.snapTo(0f) }
            }
        }
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!isEnabledProvider() || source != NestedScrollSource.UserInput || isRefreshingProvider()) {
                return Offset.Zero
            }
            // Bidirectional follow-through: dragging finger back UP retracts the jelly smoothly 1:1
            if (available.y < 0f && rawPullPx > 0f) {
                val prevRaw = rawPullPx
                val nextRaw = (rawPullPx + available.y).coerceAtLeast(0f)
                rawPullPx = nextRaw
                dragging = nextRaw > 0f
                val visual = rubberBand(nextRaw, maxStretchPx)
                updateThreshold(visual)
                scope.launch { offsetAnim.snapTo(visual) }
                val consumedY = nextRaw - prevRaw // negative
                return Offset(0f, consumedY)
            }
            return Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            if (!isEnabledProvider() || source != NestedScrollSource.UserInput || isRefreshingProvider()) {
                return Offset.Zero
            }
            if (available.y > 0f) {
                dragging = true
                rawPullPx = (rawPullPx + available.y).coerceAtLeast(0f)
                val visual = rubberBand(rawPullPx, maxStretchPx)
                updateThreshold(visual)
                scope.launch { offsetAnim.snapTo(visual) }
                return Offset(0f, available.y)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging && rawPullPx <= 0f) return Velocity.Zero
            dragging = false
            val visual = offsetAnim.value
            val shouldRefresh = isEnabledProvider() && !isRefreshingProvider() && visual >= triggerDistancePx
            if (shouldRefresh) {
                rawPullPx = inverseRubberBand(refreshRestPx, maxStretchPx)
                onRefreshProvider()
                // Bouncy jelly snap into resting refresh position
                scope.launch {
                    offsetAnim.animateTo(
                        targetValue = refreshRestPx,
                        animationSpec = spring(
                            dampingRatio = 0.48f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            } else {
                rawPullPx = 0f
                thresholdReached = false
                // Soft elastic jelly rebound back to 0
                scope.launch {
                    offsetAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.56f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            }
            return Velocity.Zero
        }
    }

    private fun updateThreshold(visualPx: Float) {
        val reached = visualPx >= triggerDistancePx
        if (reached != thresholdReached) {
            thresholdReached = reached
            onThresholdCrossed(reached)
        }
    }

    companion object {
        private const val INITIAL_DAMPING = 0.62f

        /** Smooth asymptotic rubber-band transfer function with zero discontinuity at 0. */
        fun rubberBand(rawPx: Float, maxPx: Float): Float {
            val r = rawPx.coerceAtLeast(0f)
            if (r <= 0f || maxPx <= 0f) return 0f
            val scaled = r * INITIAL_DAMPING
            return (maxPx * scaled) / (maxPx + scaled)
        }

        private fun inverseRubberBand(visualPx: Float, maxPx: Float): Float {
            val v = visualPx.coerceIn(0f, maxPx * 0.95f)
            if (v <= 0f) return 0f
            return (v * maxPx) / ((maxPx - v) * INITIAL_DAMPING)
        }
    }
}

@Composable
fun rememberJellyPullRefreshState(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean = true,
    triggerDistance: Dp = 84.dp,
    refreshRestHeight: Dp = 64.dp,
    maxStretch: Dp = 168.dp
): JellyPullRefreshState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val latestEnabled by rememberUpdatedState(enabled)
    val latestRefreshing by rememberUpdatedState(isRefreshing)
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    val triggerPx = with(density) { triggerDistance.toPx() }
    val restPx = with(density) { refreshRestHeight.toPx() }
    val maxPx = with(density) { maxStretch.toPx() }

    val state = remember(triggerPx, restPx, maxPx, scope) {
        JellyPullRefreshState(
            triggerDistancePx = triggerPx,
            refreshRestPx = restPx,
            maxStretchPx = maxPx,
            scope = scope,
            isEnabledProvider = { latestEnabled },
            isRefreshingProvider = { latestRefreshing },
            onRefreshProvider = { latestOnRefresh() },
            onThresholdCrossed = { reached ->
                haptic.performHapticFeedback(
                    if (reached) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                )
            }
        )
    }

    LaunchedEffect(isRefreshing) {
        state.syncRefreshingState(isRefreshing)
    }

    return state
}

/**
 * Reusable silky jelly-elastic pull-to-refresh container used by Profile, UserProfile,
 * TagSearch, and sub-feed tabs. Smoothly translates content with rubber-band damping and
 * bounces the floating paw pill with spring physics.
 */
@Composable
fun PawPullRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    topPadding: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val pullState = rememberJellyPullRefreshState(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        enabled = enabled
    )

    Box(modifier.nestedScroll(pullState.nestedScrollConnection)) {
        Box(
            modifier = Modifier.graphicsLayer {
                translationY = pullState.contentOffsetPx
            }
        ) {
            content()
        }

        if (pullState.isIndicatorVisible) {
            val glassEnabled = LocalLiquidGlassConfig.current.enabled
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPadding)
                    .graphicsLayer {
                        translationY = pullState.indicatorTranslationYPx
                        scaleX = pullState.jellyScaleX
                        scaleY = pullState.jellyScaleY
                        alpha = pullState.indicatorAlpha
                    }
                    .size(54.dp)
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip(shape = CircleShape)
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(27.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                PawPullIndicator(
                    isRefreshing = isRefreshing,
                    pullProgress = pullState.progress
                )
            }
        }
    }
}
