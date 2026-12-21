/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.Highlight
import com.furflix.app.ui.glass.backdrop.InnerShadow
import com.furflix.app.ui.glass.backdrop.Shadow
import com.furflix.app.ui.glass.backdrop.blur
import com.furflix.app.ui.glass.backdrop.drawBackdrop
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.lens
import com.furflix.app.ui.glass.backdrop.rememberCombinedBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import kotlin.math.abs

/**
 * Authentic iOS 26 Liquid Glass segmented control with spring-gliding refractive capsule thumb.
 * Uses a single-pass frosted capsule at rest (zero idle offscreen passes) and seamlessly engages
 * live AGSL refraction + chromatic aberration while pressed or gliding.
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
    val view = LocalView.current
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
        val touchSlop = LocalViewConfiguration.current.touchSlop
        val dragPos = remember { floatArrayOf(0f) }
        val lastHovered = remember { intArrayOf(safeSelected) }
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
                    lastHovered[0] = targetValue.fastRoundToInt().fastCoerceIn(0, count - 1)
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
                        val hovered = (next / segW).fastRoundToInt().fastCoerceIn(0, count - 1)
                        if (hovered != lastHovered[0]) {
                            lastHovered[0] = hovered
                            performGlassSegmentTick(view)
                        }
                        updateValue(next / segW)
                    }
                }
            )
        }

        LaunchedEffect(safeSelected) {
            lastHovered[0] = safeSelected
            if (abs(dragAnim.targetValue - safeSelected.toFloat()) > 0.01f) {
                dragAnim.animateToValue(safeSelected.toFloat())
            }
        }

        val isLensActive by remember(dragAnim) {
            derivedStateOf { dragAnim.pressProgress > 0.01f }
        }
        val trackBackdrop = rememberLayerBackdrop()
        val thumbBackdrop = rememberCombinedBackdrop(backdrop, trackBackdrop)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(dragAnim.modifier),
            contentAlignment = Alignment.CenterStart
        ) {
            // Track layer kept stably attached to prevent Frame-1 blank flash when lens activates
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(trackBackdrop)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            )

            // Floating glass thumb: keep frosted base mounted underneath and smoothly cross-fade
            // the AGSL refractive lens during active press/glide (zero mount pop / release snap).
            val hi = style.highlight.coerceIn(0f, 2f)
            Box(
                modifier = Modifier
                    .padding(3.dp)
                    .graphicsLayer {
                        val x = dragAnim.value * segW
                        translationX = if (isLtr) x else -x
                    }
                    .fillMaxHeight()
                    .width(with(density) { segW.toDp() })
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = (1f - dragAnim.pressProgress * 0.85f).coerceIn(0.15f, 1f)
                            scaleX = dragAnim.scaleX
                            scaleY = dragAnim.scaleY
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            drawRect(accent.copy(alpha = 0.28f))
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = (0.20f * (0.5f + 0.5f * hi)).coerceIn(0f, 0.34f)),
                                    0.55f to Color.White.copy(alpha = 0.08f),
                                    1f to Color.Black.copy(alpha = 0.06f)
                                )
                            )
                        }
                        .then(
                            if (hi > 0.01f) {
                                Modifier.border(
                                    width = 0.75.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            Color.White.copy(alpha = (0.30f * hi).coerceIn(0f, 0.60f)),
                                            Color.White.copy(alpha = (0.08f * hi).coerceIn(0f, 0.22f)),
                                            accent.copy(alpha = (0.28f * hi).coerceIn(0f, 0.55f))
                                        )
                                    ),
                                    shape = CircleShape
                                )
                            } else {
                                Modifier
                            }
                        )
                )
                if (isLensActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = (dragAnim.pressProgress * 3.5f).coerceIn(0f, 1f)
                            }
                            .drawBackdrop(
                                backdrop = thumbBackdrop,
                                shape = { CircleShape },
                                effects = {
                                    val progress = dragAnim.pressProgress
                                    blur(6.dp.toPx() * (1f - progress * 0.7f) * style.blur)
                                    lens(
                                        refractionHeight = 11.dp.toPx() * progress * style.refraction,
                                        refractionAmount = 16.dp.toPx() * progress * style.refraction,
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
                    )
                }
            }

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
                                    if (index != safeSelected) {
                                        performGlassSegmentTick(view)
                                    }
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
