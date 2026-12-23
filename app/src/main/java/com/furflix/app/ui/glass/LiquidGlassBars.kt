/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.furflix.app.ui.components.GlassBarTab
import com.furflix.app.ui.components.LocalHideBottomBarLabels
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
import com.furflix.app.ui.glass.backdrop.vibrancy
import com.furflix.app.ui.screens.GlassActionItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/**
 * Floating iOS 26 Liquid Glass top bar used by [com.furflix.app.ui.components.HazeTopAppBar]
 * when the optional Liquid Glass theme is active.
 */
@Composable
fun LiquidGlassTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    val style = LocalLiquidGlassStyle.current
    val cornerRadius = style.scaledCorner(26.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { RoundedCornerShape(cornerRadius) },
                    blurRadius = 10.dp,
                    refractionHeight = 14.dp,
                    refractionAmount = 22.dp,
                    depthEffect = false,
                    shadow = true,
                    allowDispersion = false
                )
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(
                LocalContentColor provides Color.White
            ) {
                navigationIcon()
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    CompositionLocalProvider(
                        LocalTextStyle provides MaterialTheme.typography.titleLarge.copy(
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    ) {
                        title()
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = actions
                )
            }
        }
    }
}

/**
 * iOS 26 Liquid Glass floating bottom tab bar inspired by AndroidLiquidGlass's `LiquidBottomTabs`.
 * Features real AGSL backdrop refraction, specular rim highlight, draggable & tap-gliding liquid
 * lens pill with chromatic aberration, velocity squash/stretch, and touch-tracking radial light.
 */
@Composable
fun LiquidGlassBottomBar(
    tabs: List<GlassBarTab>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    modifier: Modifier = Modifier
) {
    if (tabs.isEmpty()) return

    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    val tabsCount = tabs.size
    val hasSelection = selectedIndex in tabs.indices
    val safeSelected = selectedIndex.coerceIn(0, tabsCount - 1)

    val activeColor by animateColorAsState(
        targetValue = if (hasSelection) tabs[safeSelected].color else Color.White,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "liquidTabColor"
    )

    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val view = LocalView.current
        val animationScope = rememberCoroutineScope()
        val currentOnTabSelected by rememberUpdatedState(onTabSelected)

        val insetPx = with(density) { 4.dp.toPx() }
        val totalBarWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val tabWidthPx = ((totalBarWidthPx - insetPx * 2f) / tabsCount).coerceAtLeast(1f)

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density, totalBarWidthPx) {
            derivedStateOf {
                if (!style.interactiveDeform) 0f
                else {
                    val fraction = (offsetAnimation.value / totalBarWidthPx).fastCoerceIn(-1f, 1f)
                    with(density) {
                        4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                    }
                }
            }
        }

        val dragPos = remember { floatArrayOf(0f) }
        val lastHoveredTab = remember { intArrayOf(safeSelected) }
        val dampedDrag = remember(animationScope, tabsCount, tabWidthPx) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = safeSelected.toFloat(),
                valueRange = 0f..(tabsCount - 1).coerceAtLeast(1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.24f,
                deformEnabled = { style.interactiveDeform },
                onDragStarted = {
                    dragPos[0] = targetValue * tabWidthPx
                    lastHoveredTab[0] = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                },
                onDragStopped = {
                    val targetIdx = (dragPos[0] / tabWidthPx).fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    animateToValue(targetIdx.toFloat())
                    currentOnTabSelected(targetIdx)
                    animationScope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                },
                onDrag = { _, dragAmount ->
                    val maxStart = (tabsCount - 1) * tabWidthPx
                    val nextStart = (dragPos[0] + dragAmount.x * if (isLtr) 1f else -1f)
                        .fastCoerceIn(0f, maxStart)
                    dragPos[0] = nextStart
                    val hovered = (nextStart / tabWidthPx).fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    if (hovered != lastHoveredTab[0]) {
                        lastHoveredTab[0] = hovered
                        performGlassSegmentTick(view)
                    }
                    updateValue(nextStart / tabWidthPx)
                    if (style.interactiveDeform) {
                        animationScope.launch {
                            offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                        }
                    }
                }
            )
        }

        LaunchedEffect(safeSelected) {
            lastHoveredTab[0] = safeSelected
            if (abs(dampedDrag.targetValue - safeSelected.toFloat()) > 0.01f) {
                dampedDrag.animateToValue(safeSelected.toFloat())
            }
        }

        val isPillActive by remember(dampedDrag) {
            derivedStateOf { dampedDrag.pressProgress > 0.01f }
        }

        val interactiveHighlight = remember(animationScope, tabWidthPx) {
            InteractiveHighlight(
                animationScope = animationScope,
                enabled = { style.interactiveDeform },
                position = { size, _ ->
                    val centerX = insetPx + dampedDrag.value * tabWidthPx + tabWidthPx / 2f + panelOffset
                    Offset(
                        x = if (isLtr) centerX else size.width - centerX,
                        y = size.height / 2f
                    )
                }
            )
        }

        // Layer 1: Outer Liquid Glass capsule with base tab icons & labels
        Row(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy(style.saturationFactor())
                        blur(8.dp.toPx() * style.blur)
                        lens(
                            refractionHeight = 20.dp.toPx() * style.refraction,
                            refractionAmount = 24.dp.toPx() * style.refraction,
                            chromaticAberration = style.chromaticAberration
                        )
                    },
                    highlight = { glassHighlight(style) },
                    shadow = { glassShadow(alpha = 0.28f, radius = 12.dp) },
                    layerBlock = {
                        val progress = if (style.interactiveDeform) dampedDrag.pressProgress else 0f
                        val scale = lerp(1f, 1f + 12.dp.toPx() / size.width.coerceAtLeast(1f), progress)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = {
                        drawDarkGlassSurface(
                            style = style,
                            themeAccent = themeAccent,
                            dim = 0.36f,
                            lift = 0.10f
                        )
                    }
                )
                .then(interactiveHighlight.modifier)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidBottomTabsContent(
                tabs = tabs,
                selectedIndex = selectedIndex,
                accentColor = activeColor,
                iconScale = { 1f },
                onTabTap = { idx ->
                    if (idx != selectedIndex) {
                        performGlassSegmentTick(view)
                    } else {
                        performGlassClick(view)
                    }
                    dampedDrag.animateToValue(idx.toFloat())
                    currentOnTabSelected(idx)
                }
            )
        }

        // Layer 2: Offscreen accented copy recorded into tabsBackdrop cleanly (record BEFORE alpha=0
        // so the captured GraphicsLayer is never blanked by an upstream alpha(0f) modifier).
        if (hasSelection && isPillActive) {
            Row(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0f }
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer { translationX = panelOffset }
                    .padding(horizontal = 4.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(activeColor)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidBottomTabsContent(
                    tabs = tabs,
                    selectedIndex = selectedIndex,
                    accentColor = activeColor,
                    iconScale = { lerp(1f, 1.16f, dampedDrag.pressProgress) },
                    onTabTap = null
                )
            }
        }

        // Layer 3: Draggable / gliding Liquid Lens Pill magnifying the active tab.
        // Keep the frosted resting pill mounted underneath and smoothly cross-fade the
        // refractive lens overlay on top to eliminate Frame-1 blank flashes and release pops.
        if (hasSelection) {
            val pillBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)
            val hi = style.highlight.coerceIn(0f, 2f)
            Box(
                modifier = Modifier
                    .padding(4.dp)
                    .graphicsLayer {
                        val offset = dampedDrag.value * tabWidthPx
                        translationX = (if (isLtr) offset else -offset) + panelOffset
                    }
                    .then(interactiveHighlight.gestureModifier)
                    .then(dampedDrag.modifier)
                    .fillMaxHeight()
                    .layout { measurable, constraints ->
                        val w = tabWidthPx.fastRoundToInt().coerceAtLeast(1)
                        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = dampedDrag.pressProgress
                            alpha = (1f - p * 0.85f).coerceIn(0.15f, 1f)
                            scaleX = dampedDrag.scaleX
                            scaleY = dampedDrag.scaleY
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            drawRect(activeColor.copy(alpha = 0.16f))
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = (0.18f * (0.5f + 0.5f * hi)).coerceIn(0f, 0.30f)),
                                    0.55f to Color.White.copy(alpha = 0.07f),
                                    1f to Color.Black.copy(alpha = 0.05f)
                                )
                            )
                        }
                        .then(
                            if (hi > 0.01f) {
                                Modifier.border(
                                    width = 0.75.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            Color.White.copy(alpha = (0.28f * hi).coerceIn(0f, 0.58f)),
                                            Color.White.copy(alpha = (0.08f * hi).coerceIn(0f, 0.20f)),
                                            activeColor.copy(alpha = (0.22f * hi).coerceIn(0f, 0.45f))
                                        )
                                    ),
                                    shape = CircleShape
                                )
                            } else {
                                Modifier
                            }
                        )
                )
                if (isPillActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = (dampedDrag.pressProgress * 3.5f).coerceIn(0f, 1f)
                            }
                            .drawBackdrop(
                                backdrop = pillBackdrop,
                                shape = { CircleShape },
                                effects = {
                                    val progress = dampedDrag.pressProgress
                                    lens(
                                        refractionHeight = 10.dp.toPx() * progress * style.refraction,
                                        refractionAmount = 14.dp.toPx() * progress * style.refraction,
                                        chromaticAberration = style.chromaticAberration
                                    )
                                },
                                highlight = {
                                    val factor = style.highlight.coerceIn(0f, 2f)
                                    if (factor <= 0.01f) null
                                    else Highlight.Ambient.copy(
                                        width = 0.75.dp,
                                        alpha = ((0.18f + 0.55f * dampedDrag.pressProgress) * factor).coerceIn(0f, 1f)
                                    )
                                },
                                shadow = {
                                    val progress = dampedDrag.pressProgress
                                    if (progress > 0.01f) Shadow(radius = 12.dp, alpha = progress * 0.45f) else null
                                },
                                innerShadow = {
                                    val progress = dampedDrag.pressProgress
                                    if (progress > 0.01f) InnerShadow(radius = 8.dp * progress, alpha = progress) else null
                                },
                                layerBlock = {
                                    scaleX = dampedDrag.scaleX
                                    scaleY = dampedDrag.scaleY
                                    val velocity = dampedDrag.velocity / 10f
                                    scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                    scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                                },
                                onDrawSurface = {
                                    val progress = dampedDrag.pressProgress
                                    drawRect(Color.White.copy(alpha = (0.13f * (1f - progress)).coerceIn(0f, 0.25f)))
                                    drawRect(activeColor.copy(alpha = (0.15f * (1f - progress * 0.5f)).coerceIn(0f, 0.28f)))
                                }
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.LiquidBottomTabsContent(
    tabs: List<GlassBarTab>,
    selectedIndex: Int,
    accentColor: Color,
    iconScale: () -> Float,
    onTabTap: ((Int) -> Unit)?
) {
    val hideLabels = LocalHideBottomBarLabels.current
    CompositionLocalProvider(
        LocalTextStyle provides LocalTextStyle.current.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = index == selectedIndex
            val itemAlpha by animateFloatAsState(
                targetValue = if (selectedIndex < 0) 0.85f else if (selected) 1f else 0.52f,
                label = "liquidTabAlpha$index"
            )
            val tint by animateColorAsState(
                targetValue = if (selected) accentColor else Color.White,
                animationSpec = tween(220),
                label = "liquidTabTint$index"
            )
            val interactionSource = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .alpha(itemAlpha)
                    .then(
                        if (onTabTap != null) {
                            Modifier.clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onTabTap(index) }
                            )
                        } else {
                            Modifier
                        }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.title,
                    tint = tint,
                    modifier = Modifier
                        .size(if (hideLabels) 24.dp else 22.dp)
                        .graphicsLayer {
                            val s = iconScale()
                            scaleX = s
                            scaleY = s
                        }
                )
                if (!hideLabels) {
                    Text(
                        text = tab.title,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Floating iOS 26 Liquid Glass action toolbar for PostDetailScreen.
 * Preserves spark celebration animations and stable tap handling.
 */
@Composable
fun LiquidGlassActionBar(
    items: List<GlassActionItem>,
    onItemClick: (Int) -> Unit,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    modifier: Modifier = Modifier
) {
    val style = LocalLiquidGlassStyle.current
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(
            animationScope = animationScope,
            enabled = { style.interactiveDeform }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // Absorb taps on gaps/dividers so parent full-screen tap doesn't dismiss the toolbar.
            .pointerInput(Unit) { detectTapGestures { } }
            .liquidGlass(
                backdrop = backdrop,
                shape = { CircleShape },
                blurRadius = 10.dp,
                refractionHeight = 16.dp,
                refractionAmount = 26.dp,
                depthEffect = false,
                shadow = true,
                layerBlock = {
                    val progress = interactiveHighlight.pressProgress
                    val s = lerp(1f, 1.025f, progress)
                    scaleX = s
                    scaleY = s
                }
            )
            .then(interactiveHighlight.modifier)
            .then(interactiveHighlight.gestureModifier)
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides LocalTextStyle.current.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            LocalContentColor provides Color.White.copy(alpha = 0.90f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    LiquidActionToolbarButton(
                        item = item,
                        onClick = { onItemClick(index) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    if (index != items.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(0.75.dp)
                                .fillMaxHeight(0.38f)
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                    }
                }
            }
        }
    }
}

private val LiquidActionBounceSpec = keyframes<Float> {
    durationMillis = 420
    0.86f at 60
    1.12f at 210
    1f at 420
}

private class LiquidActionMotionState(
    val scale: Float,
    val iconColor: Color,
    val burstProgress: Float,
    val sparks: List<Triple<Float, Float, Float>>,
    val triggerTap: () -> Unit
)

@Composable
private fun rememberLiquidActionMotion(
    accentColor: Color,
    isActive: Boolean,
    inactiveColor: Color = Color.White.copy(alpha = 0.94f)
): LiquidActionMotionState {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val scaleAnim = remember { Animatable(1f) }
    var scaleJob by remember { mutableStateOf<Job?>(null) }
    var isFlashing by remember { mutableStateOf(false) }
    var flashJob by remember { mutableStateOf<Job?>(null) }

    val restingColor = if (isActive) accentColor else inactiveColor
    val iconColor by animateColorAsState(
        targetValue = if (isFlashing) accentColor else restingColor,
        animationSpec = if (isFlashing) snap() else tween(durationMillis = 720),
        label = "liquidActionIconColor"
    )

    var wasActive by remember { mutableStateOf(isActive) }
    var burstTrigger by remember { mutableStateOf(false) }
    LaunchedEffect(isActive) {
        if (isActive && !wasActive) {
            performGlassConfirm(view)
            burstTrigger = true
            delay(1200)
            burstTrigger = false
        }
        wasActive = isActive
    }

    val burstProgress by animateFloatAsState(
        targetValue = if (burstTrigger) 1f else 0f,
        animationSpec = if (burstTrigger) tween(1200, easing = FastOutSlowInEasing) else snap(),
        label = "liquidActionBurst"
    )

    val sparks = remember(burstTrigger) {
        if (burstTrigger) {
            List(12) { i ->
                val angle = (i * 30 + Random.nextInt(-10, 10)) * (Math.PI / 180f).toFloat()
                val speed = Random.nextFloat() * 40f + 40f
                val length = Random.nextFloat() * 12f + 8f
                Triple(angle, speed, length)
            }
        } else {
            emptyList()
        }
    }

    return LiquidActionMotionState(
        scale = scaleAnim.value,
        iconColor = iconColor,
        burstProgress = burstProgress,
        sparks = sparks,
        triggerTap = {
            performGlassClick(view)
            scaleJob?.cancel()
            scaleJob = scope.launch {
                scaleAnim.snapTo(1f)
                scaleAnim.animateTo(1f, LiquidActionBounceSpec)
            }
            flashJob?.cancel()
            flashJob = scope.launch {
                isFlashing = true
                delay(180)
                isFlashing = false
            }
        }
    )
}

@Composable
private fun LiquidActionBurstCanvas(
    color: Color,
    burstProgress: Float,
    sparks: List<Triple<Float, Float, Float>>,
    maxRadius: Dp,
    modifier: Modifier = Modifier
) {
    if (burstProgress <= 0f || burstProgress >= 1f) return
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val ringAlpha = 1f - burstProgress
        val p = 1f - (1f - burstProgress) * (1f - burstProgress)
        drawCircle(
            color = color.copy(alpha = ringAlpha * 0.6f),
            radius = p * maxRadius.toPx(),
            center = center,
            style = Stroke(width = 3.dp.toPx() * (1f - burstProgress))
        )
        sparks.forEach { (angle, speed, sparkLen) ->
            val dist = speed * p.dp.toPx()
            val currentLen = sparkLen.dp.toPx() * (1f - burstProgress)
            drawLine(
                color = color.copy(alpha = ringAlpha),
                start = Offset(center.x + cos(angle) * dist, center.y + sin(angle) * dist),
                end = Offset(
                    center.x + cos(angle) * (dist + currentLen),
                    center.y + sin(angle) * (dist + currentLen)
                ),
                strokeWidth = 2.dp.toPx() * (1f - burstProgress),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun LiquidActionToolbarButton(
    item: GlassActionItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hideLabels = LocalHideBottomBarLabels.current
    val motion = rememberLiquidActionMotion(accentColor = item.color, isActive = item.isActive)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentTriggerTap by rememberUpdatedState(motion.triggerTap)
    Column(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures {
                currentTriggerTap()
                currentOnClick()
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.Center) {
            LiquidActionBurstCanvas(
                color = item.color,
                burstProgress = motion.burstProgress,
                sparks = motion.sparks,
                maxRadius = 30.dp,
                modifier = Modifier.matchParentSize()
            )
            AnimatedContent(
                targetState = item.icon,
                transitionSpec = {
                    (scaleIn(tween(420)) + fadeIn(tween(420))) togetherWith (scaleOut(tween(420)) + fadeOut(tween(420)))
                },
                label = "liquidActionIconSwap"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = item.title,
                    tint = motion.iconColor,
                    modifier = Modifier
                        .size(24.dp)
                        .scale(motion.scale)
                )
            }
        }
        if (!hideLabels) {
            Text(
                text = item.title,
                color = Color.White.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Single entry in [LiquidGlassStatsBar] (views, favorites, comments). */
data class LiquidGlassStatItem(
    val icon: ImageVector,
    val value: String,
    val contentDescription: String,
    val color: Color,
    val isActive: Boolean = false,
    val onClick: (() -> Unit)? = null
)

/**
 * Liquid Glass stats capsule matching [LiquidGlassActionBar] physics and motion:
 * press-scaled refracting capsule with [InteractiveHighlight], hairline dividers,
 * tap bounce keyframes, accent flash, icon swap animation, and active-state spark burst.
 */
@Composable
fun LiquidGlassStatsBar(
    items: List<LiquidGlassStatItem>,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    modifier: Modifier = Modifier
) {
    val style = LocalLiquidGlassStyle.current
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(
            animationScope = animationScope,
            enabled = { style.interactiveDeform }
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .pointerInput(Unit) { detectTapGestures { } }
            .liquidGlass(
                backdrop = backdrop,
                shape = { CircleShape },
                blurRadius = 10.dp,
                refractionHeight = 16.dp,
                refractionAmount = 26.dp,
                depthEffect = false,
                shadow = true,
                layerBlock = {
                    val progress = interactiveHighlight.pressProgress
                    val s = lerp(1f, 1.025f, progress)
                    scaleX = s
                    scaleY = s
                }
            )
            .then(interactiveHighlight.modifier)
            .then(interactiveHighlight.gestureModifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val compact = items.size >= 4
            items.forEachIndexed { index, item ->
                LiquidGlassStatButton(
                    item = item,
                    compact = compact,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                if (index != items.lastIndex) {
                    Box(
                        modifier = Modifier
                            .width(0.75.dp)
                            .fillMaxHeight(0.38f)
                            .background(Color.White.copy(alpha = 0.14f))
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassStatButton(
    item: LiquidGlassStatItem,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val interactive = item.onClick != null
    val motion = rememberLiquidActionMotion(
        accentColor = item.color,
        isActive = item.isActive,
        inactiveColor = Color.White.copy(alpha = if (interactive) 0.94f else 0.78f)
    )
    val currentOnClick by rememberUpdatedState(item.onClick)
    val currentTriggerTap by rememberUpdatedState(motion.triggerTap)
    Row(
        modifier = modifier
            .then(
                if (interactive) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures {
                            val click = currentOnClick ?: return@detectTapGestures
                            currentTriggerTap()
                            click()
                        }
                    }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = if (compact) 4.dp else 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            LiquidActionBurstCanvas(
                color = item.color,
                burstProgress = motion.burstProgress,
                sparks = motion.sparks,
                maxRadius = 26.dp,
                modifier = Modifier.matchParentSize()
            )
            AnimatedContent(
                targetState = item.icon,
                transitionSpec = {
                    (scaleIn(tween(420)) + fadeIn(tween(420))) togetherWith (scaleOut(tween(420)) + fadeOut(tween(420)))
                },
                label = "liquidStatIconSwap"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = item.contentDescription,
                    tint = motion.iconColor,
                    modifier = Modifier
                        .size(if (compact) 17.dp else 18.dp)
                        .scale(motion.scale)
                )
            }
        }
        Spacer(modifier = Modifier.width(if (compact) 5.dp else 7.dp))
        Text(
            text = item.value,
            fontSize = if (compact) 13.sp else 14.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = if (interactive) 0.96f else 0.86f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
