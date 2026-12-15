/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.Highlight
import com.furflix.app.ui.glass.backdrop.InnerShadow
import com.furflix.app.ui.glass.backdrop.Shadow
import com.furflix.app.ui.glass.backdrop.blur
import com.furflix.app.ui.glass.backdrop.drawBackdrop
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.lens
import com.furflix.app.ui.glass.backdrop.rememberBackdrop
import com.furflix.app.ui.glass.backdrop.rememberCombinedBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Interactive iOS 26 Liquid Glass capsule button with damped spring drag deformation and touch light.
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    tint: Color = Color.Unspecified,
    height: Dp = 44.dp,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val style = LocalLiquidGlassStyle.current
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(
            animationScope = animationScope,
            enabled = { enabled && style.interactiveDeform }
        )
    }
    val lifted by remember { derivedStateOf { interactiveHighlight.pressProgress > 0.01f } }
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .zIndex(if (lifted) 1f else 0f)
            .alpha(if (enabled) 1f else 0.45f)
            .liquidGlass(
                backdrop = backdrop,
                shape = { CircleShape },
                tint = tint,
                blurRadius = 3.dp,
                refractionHeight = 12.dp,
                refractionAmount = 22.dp,
                shadow = true,
                layerBlock = {
                    if (style.interactiveDeform) {
                        val w = size.width.coerceAtLeast(1f)
                        val h = size.height.coerceAtLeast(1f)
                        val progress = interactiveHighlight.pressProgress
                        val baseScale = lerp(1f, 1f + 4.dp.toPx() / h, progress)
                        val maxOffset = size.minDimension.coerceAtLeast(1f)
                        val offset = interactiveHighlight.offset
                        translationX = maxOffset * tanh(0.05f * offset.x / maxOffset)
                        translationY = maxOffset * tanh(0.05f * offset.y / maxOffset)

                        val maxDragScale = 4.dp.toPx() / h
                        val angle = atan2(offset.y, offset.x)
                        scaleX = baseScale + maxDragScale * abs(cos(angle) * offset.x / size.maxDimension.coerceAtLeast(1f)) *
                            (w / h).fastCoerceAtMost(1f)
                        scaleY = baseScale + maxDragScale * abs(sin(angle) * offset.y / size.maxDimension.coerceAtLeast(1f)) *
                            (h / w).fastCoerceAtMost(1f)
                    }
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .then(if (enabled) interactiveHighlight.modifier else Modifier)
            .then(if (enabled) interactiveHighlight.gestureModifier else Modifier)
            .height(height)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            content()
        }
    }
}

/**
 * Circular iOS 26 Liquid Glass icon button.
 */
@Composable
fun LiquidGlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    size: Dp = 44.dp,
    tint: Color = Color.Unspecified,
    iconTint: Color = Color.White,
    enabled: Boolean = true
) {
    val style = LocalLiquidGlassStyle.current
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(
            animationScope = animationScope,
            enabled = { enabled && style.interactiveDeform }
        )
    }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.45f)
            .liquidGlass(
                backdrop = backdrop,
                shape = { CircleShape },
                tint = tint,
                blurRadius = 3.dp,
                refractionHeight = 10.dp,
                refractionAmount = 18.dp,
                shadow = true,
                layerBlock = {
                    if (style.interactiveDeform) {
                        val s = lerp(1f, 1.12f, interactiveHighlight.pressProgress)
                        scaleX = s
                        scaleY = s
                    }
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .then(if (enabled) interactiveHighlight.modifier else Modifier)
            .then(if (enabled) interactiveHighlight.gestureModifier else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Authentic iOS 26 Liquid Glass switch: holding or dragging transforms the solid white capsule thumb
 * into a crystal-clear refractive optical lens with chromatic aberration and velocity deformation.
 */
@Composable
fun LiquidGlassToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    enabled: Boolean = true,
    accentColor: Color = Color(0xFF30D158)
) {
    val style = LocalLiquidGlassStyle.current
    val trackColor = Color(0xFF787880).copy(alpha = 0.36f)
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val dragWidth = with(density) { 20.dp.toPx() }
    val animationScope = rememberCoroutineScope()

    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val currentEnabled by rememberUpdatedState(enabled)

    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }

    val dampedDrag = remember(animationScope, dragWidth) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = if (currentChecked) 1f else 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.42f,
            deformEnabled = { currentEnabled && style.interactiveDeform },
            onDragStarted = {},
            onDragStopped = {
                if (currentEnabled) {
                    val next = if (didDrag) {
                        didDrag = false
                        targetValue >= 0.5f
                    } else {
                        !currentChecked
                    }
                    fraction = if (next) 1f else 0f
                    currentOnCheckedChange(next)
                }
            },
            onDrag = { _, dragAmount ->
                if (currentEnabled) {
                    if (!didDrag) didDrag = dragAmount.x != 0f
                    val delta = dragAmount.x / dragWidth
                    fraction = (if (isLtr) fraction + delta else fraction - delta).fastCoerceIn(0f, 1f)
                }
            }
        )
    }

    LaunchedEffect(dampedDrag) {
        snapshotFlow { fraction }.collectLatest { value ->
            dampedDrag.updateValue(value)
        }
    }
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (abs(target - fraction) > 0.005f) {
            fraction = target
            dampedDrag.animateToValue(target)
        }
    }

    val trackBackdrop = rememberLayerBackdrop()
    val combinedThumbBackdrop = rememberCombinedBackdrop(
        backdrop,
        rememberBackdrop(trackBackdrop) { drawBackdrop ->
            val progress = dampedDrag.pressProgress
            val sx = lerp(2f / 3f, 0.78f, progress)
            val sy = lerp(0f, 0.78f, progress)
            scale(sx, sy) { drawBackdrop() }
        }
    )

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .semantics { role = Role.Switch },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .layerBackdrop(trackBackdrop)
                .clip(CircleShape)
                .drawBehind {
                    drawRect(lerp(trackColor, accentColor, dampedDrag.value.coerceIn(0f, 1f)))
                }
                .size(58.dp, 28.dp)
        )

        Box(
            modifier = Modifier
                .graphicsLayer {
                    val pad = 2.dp.toPx()
                    val v = dampedDrag.value.coerceIn(0f, 1f)
                    translationX = if (isLtr) lerp(pad, pad + dragWidth, v) else lerp(-pad, -(pad + dragWidth), v)
                }
                .then(if (enabled) dampedDrag.modifier else Modifier)
                .drawBackdrop(
                    backdrop = combinedThumbBackdrop,
                    shape = { CircleShape },
                    effects = {
                        val progress = dampedDrag.pressProgress
                        blur(8.dp.toPx() * (1f - progress) * style.blur)
                        lens(
                            refractionHeight = 5.dp.toPx() * progress * style.refraction,
                            refractionAmount = 10.dp.toPx() * progress * style.refraction,
                            chromaticAberration = style.chromaticAberration
                        )
                    },
                    highlight = {
                        val progress = dampedDrag.pressProgress
                        val factor = style.highlight.coerceIn(0f, 2f)
                        if (progress <= 0.01f || factor <= 0.01f) null
                        else Highlight.Ambient.copy(
                            width = 0.5.dp,
                            alpha = (progress * factor).coerceIn(0f, 1f)
                        )
                    },
                    shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.14f)) },
                    innerShadow = {
                        val progress = dampedDrag.pressProgress
                        if (progress > 0.01f) InnerShadow(radius = 4.dp * progress, alpha = progress) else null
                    },
                    layerBlock = {
                        scaleX = dampedDrag.scaleX
                        scaleY = dampedDrag.scaleY
                        val vel = dampedDrag.velocity / 50f
                        scaleX /= 1f - (vel * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (vel * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = dampedDrag.pressProgress
                        drawRect(Color.White.copy(alpha = (1f - progress * 0.92f).coerceIn(0.08f, 1f)))
                    }
                )
                .size(34.dp, 24.dp)
        )
    }
}

/**
 * Authentic iOS 26 Liquid Glass slider with refractive lens thumb, smooth dragging & tap-to-seek.
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    enabled: Boolean = true,
    steps: Int = 0,
    accentColor: Color = LocalGlassAccent.current,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val style = LocalLiquidGlassStyle.current
    val trackColor = Color(0xFF787880).copy(alpha = 0.36f)
    val trackBackdrop = rememberLayerBackdrop()

    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)
    val currentEnabled by rememberUpdatedState(enabled)

    fun snapValue(raw: Float): Float {
        val clamped = raw.coerceIn(valueRange)
        if (steps <= 0) return clamped
        val span = valueRange.endInclusive - valueRange.start
        if (span <= 0f) return clamped
        val stepSize = span / (steps + 1)
        val idx = ((clamped - valueRange.start) / stepSize).roundToInt()
        return (valueRange.start + idx * stepSize).coerceIn(valueRange)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.CenterStart
    ) {
        val trackWidth = constraints.maxWidth.coerceAtLeast(1)
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
        val threshold = span * 0.002f

        val dampedDrag = remember(animationScope, trackWidth, valueRange) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = value.coerceIn(valueRange),
                valueRange = valueRange,
                visibilityThreshold = threshold,
                initialScale = 1f,
                pressedScale = 1.45f,
                deformEnabled = { currentEnabled && style.interactiveDeform },
                onDragStarted = {},
                onDragStopped = {
                    if (currentEnabled) {
                        val snapped = snapValue(targetValue)
                        updateValue(snapped)
                        currentOnChange(snapped)
                        currentOnFinished?.invoke()
                    }
                },
                onDrag = { _, dragAmount ->
                    if (currentEnabled) {
                        val delta = span * (dragAmount.x / trackWidth)
                        val next = if (isLtr) targetValue + delta else targetValue - delta
                        val snapped = snapValue(next)
                        updateValue(snapped)
                        currentOnChange(snapped)
                    }
                }
            )
        }

        LaunchedEffect(value) {
            val clamped = value.coerceIn(valueRange)
            if (abs(dampedDrag.targetValue - clamped) > threshold) {
                dampedDrag.updateValue(clamped)
            }
        }

        val combinedThumbBackdrop = rememberCombinedBackdrop(
            backdrop,
            rememberBackdrop(trackBackdrop) { drawBackdrop ->
                val progress = dampedDrag.pressProgress
                val sx = lerp(2f / 3f, 1f, progress)
                val sy = lerp(0f, 1f, progress)
                scale(sx, sy) { drawBackdrop() }
            }
        )

        Box(modifier = Modifier.layerBackdrop(trackBackdrop)) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(trackColor)
                    .pointerInput(animationScope, trackWidth, valueRange, enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { pos ->
                            val frac = (pos.x / trackWidth).coerceIn(0f, 1f)
                            val raw = if (isLtr) {
                                valueRange.start + span * frac
                            } else {
                                valueRange.endInclusive - span * frac
                            }
                            val snapped = snapValue(raw)
                            dampedDrag.animateToValue(snapped)
                            currentOnChange(snapped)
                            currentOnFinished?.invoke()
                        }
                    }
                    .height(6.dp)
                    .fillMaxWidth()
            )

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(accentColor)
                    .height(6.dp)
                    .layout { measurable, constraints ->
                        val w = (constraints.maxWidth * dampedDrag.progress).fastRoundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
            )
        }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    val travel = (trackWidth - size.width).coerceAtLeast(0f)
                    val x = travel * dampedDrag.progress
                    translationX = if (isLtr) x else -x
                }
                .then(if (enabled) dampedDrag.modifier else Modifier)
                .drawBackdrop(
                    backdrop = combinedThumbBackdrop,
                    shape = { CircleShape },
                    effects = {
                        val progress = dampedDrag.pressProgress
                        blur(8.dp.toPx() * (1f - progress) * style.blur)
                        lens(
                            refractionHeight = 10.dp.toPx() * progress * style.refraction,
                            refractionAmount = 14.dp.toPx() * progress * style.refraction,
                            chromaticAberration = style.chromaticAberration
                        )
                    },
                    highlight = {
                        val progress = dampedDrag.pressProgress
                        val factor = style.highlight.coerceIn(0f, 2f)
                        if (progress <= 0.01f || factor <= 0.01f) null
                        else Highlight.Ambient.copy(
                            width = 0.6.dp,
                            alpha = (progress * factor).coerceIn(0f, 1f)
                        )
                    },
                    shadow = { Shadow(radius = 5.dp, color = Color.Black.copy(alpha = 0.22f)) },
                    innerShadow = {
                        val progress = dampedDrag.pressProgress
                        if (progress > 0.01f) InnerShadow(radius = 4.dp * progress, alpha = progress) else null
                    },
                    layerBlock = {
                        scaleX = dampedDrag.scaleX
                        scaleY = dampedDrag.scaleY
                        val vel = dampedDrag.velocity / 10f
                        scaleX /= 1f - (vel * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (vel * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = dampedDrag.pressProgress
                        drawRect(Color.White.copy(alpha = (1f - progress * 0.90f).coerceIn(0.10f, 1f)))
                    }
                )
                .size(36.dp, 22.dp)
        )
    }
}

/**
 * Authentic iOS 26 Liquid Glass segmented control with spring-gliding refractive capsule thumb.
 * Used for tabs, appearance option bars, and glass presets when Liquid Glass is active.
 */
@Composable
fun LiquidGlassSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    compactText: Boolean = false,
    height: Dp = 40.dp
) {
    if (labels.isEmpty()) return

    val style = LocalLiquidGlassStyle.current
    val count = labels.size
    val safeSelected = selectedIndex.coerceIn(0, count - 1)
    val accent = MaterialTheme.colorScheme.primary
    val animationScope = rememberCoroutineScope()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val density = LocalDensity.current
    val currentOnSelect by rememberUpdatedState(onSelect)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.CenterStart
    ) {
        val insetPx = with(density) { 3.dp.toPx() }
        val totalW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val segW = ((totalW - insetPx * 2f) / count).coerceAtLeast(1f)
        val touchSlop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
        val dragPos = remember { floatArrayOf(0f) }
        var dragDistance by remember { mutableFloatStateOf(0f) }

        val dragAnim = remember(animationScope, count, segW) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = safeSelected.toFloat(),
                valueRange = 0f..(count - 1).coerceAtLeast(1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.14f,
                deformEnabled = { style.interactiveDeform },
                onDragStarted = {
                    dragPos[0] = targetValue * segW
                    dragDistance = 0f
                },
                onDragStopped = {
                    val wasDragged = dragDistance > touchSlop
                    dragDistance = 0f
                    if (wasDragged) {
                        val idx = (dragPos[0] / segW).fastRoundToInt().fastCoerceIn(0, count - 1)
                        animateToValue(idx.toFloat())
                        currentOnSelect(idx)
                    }
                },
                onDrag = { _, dragAmount ->
                    dragDistance += abs(dragAmount.x)
                    if (dragDistance > touchSlop) {
                        val maxStart = (count - 1) * segW
                        val next = (dragPos[0] + dragAmount.x * if (isLtr) 1f else -1f).fastCoerceIn(0f, maxStart)
                        dragPos[0] = next
                        updateValue(next / segW)
                    }
                }
            )
        }

        LaunchedEffect(safeSelected) {
            if (abs(dragAnim.targetValue - safeSelected.toFloat()) > 0.01f) {
                dragAnim.animateToValue(safeSelected.toFloat())
            }
        }

        val trackBackdrop = rememberLayerBackdrop()
        val thumbBackdrop = rememberCombinedBackdrop(backdrop, trackBackdrop)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(dragAnim.modifier),
            contentAlignment = Alignment.CenterStart
        ) {
        // Track layer (recorded so the held thumb magnifies labels beneath it)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(trackBackdrop)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
        )

        // Floating glass thumb
        Box(
            modifier = Modifier
                .padding(3.dp)
                .graphicsLayer {
                    val x = dragAnim.value * segW
                    translationX = if (isLtr) x else -x
                }
                .drawBackdrop(
                    backdrop = thumbBackdrop,
                    shape = { CircleShape },
                    effects = {
                        val progress = dragAnim.pressProgress
                        blur(6.dp.toPx() * (1f - progress * 0.7f) * style.blur)
                        lens(
                            refractionHeight = (6.dp.toPx() + 5.dp.toPx() * progress) * style.refraction,
                            refractionAmount = (10.dp.toPx() + 8.dp.toPx() * progress) * style.refraction,
                            chromaticAberration = style.chromaticAberration
                        )
                    },
                    highlight = {
                        val factor = style.highlight.coerceIn(0f, 2f)
                        if (factor <= 0.01f) null
                        else Highlight.Ambient.copy(
                            width = 0.75.dp,
                            alpha = ((0.24f + 0.45f * dragAnim.pressProgress) * factor).coerceIn(0f, 1f)
                        )
                    },
                    shadow = { Shadow(radius = 6.dp, color = Color.Black.copy(alpha = 0.25f)) },
                    innerShadow = {
                        val progress = dragAnim.pressProgress
                        if (progress > 0.01f) InnerShadow(radius = 4.dp * progress, alpha = progress) else null
                    },
                    layerBlock = {
                        scaleX = dragAnim.scaleX
                        scaleY = dragAnim.scaleY
                        val vel = dragAnim.velocity / 14f
                        scaleX /= 1f - (vel * 0.6f).fastCoerceIn(-0.18f, 0.18f)
                        scaleY *= 1f - (vel * 0.2f).fastCoerceIn(-0.18f, 0.18f)
                    },
                    onDrawSurface = {
                        val progress = dragAnim.pressProgress
                        drawRect(accent.copy(alpha = (0.28f * (1f - progress * 0.65f)).coerceIn(0.08f, 0.45f)))
                        drawRect(Color.White.copy(alpha = (0.14f * (1f - progress * 0.5f)).coerceIn(0.05f, 0.28f)))
                    }
                )
                .fillMaxHeight()
                .width(with(density) { segW.toDp() })
        )

        // Interactive segment labels drawn crisply on top
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEachIndexed { index, label ->
                val isSelected = index == safeSelected
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.68f),
                    animationSpec = tween(200),
                    label = "liquidSegLabel$index"
                )
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                            onClick = {
                                if (dragDistance > touchSlop) return@clickable
                                dragAnim.animateToValue(index.toFloat())
                                currentOnSelect(index)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = if (compactText) 11.sp else 12.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
        }
    }
}
