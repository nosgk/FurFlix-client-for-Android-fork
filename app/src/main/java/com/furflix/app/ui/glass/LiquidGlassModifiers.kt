/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.Highlight
import com.furflix.app.ui.glass.backdrop.HighlightStyle
import com.furflix.app.ui.glass.backdrop.LayerBackdrop
import com.furflix.app.ui.glass.backdrop.Shadow
import com.furflix.app.ui.glass.backdrop.blur
import com.furflix.app.ui.glass.backdrop.drawBackdrop
import com.furflix.app.ui.glass.backdrop.emptyBackdrop
import com.furflix.app.ui.glass.backdrop.isRenderEffectSupported
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.lens
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.backdrop.vibrancy
import com.furflix.app.ui.theme.AppWallpaperBackdrop
import com.furflix.app.ui.theme.LocalThemeWallpaperState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Attaches [hazeSource] ONLY when the classic Haze theme is active.
 * Disabling Haze recording while Liquid Glass is active eliminates duplicate full-screen
 * offscreen GraphicsLayer passes on every scroll frame.
 */
fun Modifier.conditionalHazeSource(hazeState: HazeState, glassEnabled: Boolean): Modifier =
    if (glassEnabled) this else this.hazeSource(state = hazeState)

/**
 * Tactile iOS 26 spring press scale feedback driven by an [InteractionSource].
 */
fun Modifier.liquidPressFeedback(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.975f
): Modifier = composed {
    val style = LocalLiquidGlassStyle.current
    val pressed by interactionSource.collectIsPressedAsState()
    val targetScale = if (pressed && style.interactiveDeform) pressedScale else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidPressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Default drop shadow for regular Liquid Glass capsules & floating controls.
 */
fun glassShadow(alpha: Float = 0.24f, radius: Dp = 8.dp): Shadow = Shadow(
    radius = radius,
    offset = DpOffset(0.dp, 2.dp),
    color = Color.Black.copy(alpha = alpha)
)

/**
 * Specular directional rim highlight for regular Liquid Glass surfaces, scaled by user setting.
 */
fun glassHighlight(style: MutableLiquidGlassStyle): Highlight? {
    val factor = style.highlight.coerceIn(0f, 2f)
    if (factor <= 0.01f) return null
    val alpha = (0.30f * factor).coerceIn(0f, 0.85f)
    return Highlight(
        width = 0.75.dp,
        blurRadius = 0.5.dp,
        alpha = alpha,
        style = HighlightStyle.Default(
            color = Color.White,
            blendMode = BlendMode.Plus,
            angle = 45f,
            falloff = 1.1f
        )
    )
}

/**
 * Subtle rim highlight for larger floating glass panels (mini player, pagination overlay).
 */
fun glassPanelHighlight(style: MutableLiquidGlassStyle): Highlight? {
    val factor = style.highlight.coerceIn(0f, 2f)
    if (factor <= 0.01f) return null
    val alpha = (0.18f * factor).coerceIn(0f, 0.55f)
    return Highlight(
        width = 0.75.dp,
        blurRadius = 0.4.dp,
        alpha = alpha,
        style = HighlightStyle.Default(
            color = Color.White,
            blendMode = DrawScope.DefaultBlendMode,
            angle = 45f,
            falloff = 1.25f
        )
    )
}

/**
 * Draws iOS 26 dark Liquid Glass surface shading (dim + luminous lift + optional tint wash),
 * automatically boosting scrim opacity on API < 31 where RenderEffect blur is unavailable.
 */
internal fun DrawScope.drawDarkGlassSurface(
    style: MutableLiquidGlassStyle,
    themeAccent: Color,
    explicitTint: Color = Color.Unspecified,
    dim: Float = 0.34f,
    lift: Float = 0.095f
) {
    val op = style.opacity.coerceIn(0f, 2f)
    val compatBoost = if (isRenderEffectSupported()) 1f else 1.55f
    val resolvedTint = when {
        explicitTint.isSpecified -> explicitTint
        else -> style.resolveTintColor(themeAccent)
    }

    drawRect(Color.Black.copy(alpha = (dim * op * compatBoost).coerceIn(0f, 0.88f)))
    drawRect(
        color = Color.White.copy(alpha = (lift * op).coerceIn(0f, 0.28f)),
        blendMode = BlendMode.Plus
    )

    if (resolvedTint.isSpecified) {
        val strength = if (explicitTint.isSpecified) 0.52f else style.tintStrength.coerceIn(0f, 1f)
        if (strength > 0.005f) {
            drawRect(
                color = resolvedTint.copy(alpha = (0.26f * strength * op).coerceIn(0f, 0.62f)),
                blendMode = BlendMode.Screen
            )
            drawRect(
                color = resolvedTint.copy(alpha = (0.16f * strength * op).coerceIn(0f, 0.42f))
            )
        }
    }

    if (!isRenderEffectSupported()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.11f * style.highlight).coerceIn(0f, 0.24f)),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.14f)
                )
            )
        )
    }
}

/**
 * Tier A — Regular live-refracting iOS 26 Liquid Glass material.
 * Reserved for floating foreground chrome (top bars, bottom bars, action bars, active pills,
 * floating buttons) so scrolling stays locked at 60/120fps.
 */
@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop = LocalGlassBackdrop.current,
    shape: () -> Shape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 6.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 24.dp,
    depthEffect: Boolean = false,
    shadow: Boolean = true,
    allowDispersion: Boolean = true,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    exportedBackdrop: LayerBackdrop? = null
): Modifier {
    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    return drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        layerBlock = layerBlock,
        exportedBackdrop = exportedBackdrop,
        effects = {
            vibrancy(style.saturationFactor())
            blur(blurRadius.toPx() * style.blur)
            lens(
                refractionHeight = refractionHeight.toPx() * style.refraction,
                refractionAmount = refractionAmount.toPx() * style.refraction,
                depthEffect = depthEffect,
                chromaticAberration = allowDispersion && style.chromaticAberration
            )
        },
        highlight = { glassHighlight(style) },
        shadow = if (shadow) {
            { glassShadow() }
        } else {
            null
        },
        onDrawSurface = {
            drawDarkGlassSurface(
                style = style,
                themeAccent = themeAccent,
                explicitTint = tint,
                dim = 0.34f,
                lift = 0.095f
            )
        }
    )
}

/**
 * Tier A — Thicker floating Liquid Glass panel for MiniPlayer and GalleryPaginationOverlay.
 * Matches AndroidLiquidGlass `liquidGlassPanel`: 1-tap depth lens (no 7-tap dispersion) +
 * deeper Gaussian blur for crisp readability and high frame rate.
 */
@Composable
fun Modifier.liquidGlassPanel(
    backdrop: Backdrop = LocalGlassBackdrop.current,
    shape: () -> Shape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 12.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 24.dp,
    depthEffect: Boolean = true,
    shadowRadius: Dp = 16.dp,
    exportedBackdrop: LayerBackdrop? = null
): Modifier {
    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    return drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        exportedBackdrop = exportedBackdrop,
        effects = {
            vibrancy(style.saturationFactor())
            blur(blurRadius.toPx() * style.blur)
            lens(
                refractionHeight = refractionHeight.toPx() * style.refraction,
                refractionAmount = refractionAmount.toPx() * style.refraction,
                depthEffect = depthEffect,
                chromaticAberration = false
            )
        },
        highlight = { glassPanelHighlight(style) },
        shadow = if (shadowRadius > 0.dp) {
            { Shadow(radius = shadowRadius, color = Color.Black.copy(alpha = 0.30f)) }
        } else {
            null
        },
        onDrawSurface = {
            drawDarkGlassSurface(
                style = style,
                themeAccent = themeAccent,
                explicitTint = tint,
                dim = 0.44f,
                lift = 0.085f
            )
        }
    )
}

/**
 * Tier B — Zero-offscreen, single-pass iOS 26 Frosted Inset-Grouped Glass surface.
 *
 * Used for in-page cards, settings groups, search bars, filter panels, author cards, comment cards,
 * chips, and modal dialogs. Eliminates per-card RenderEffect / GraphicsLayer allocations so long
 * scrolling lists remain locked at 60/120fps while still reacting live to user opacity, highlight,
 * tint, tintStrength, and cornerScale settings.
 */
@Composable
fun Modifier.liquidFrostedSurface(
    shape: Shape,
    accentTint: Color = Color.Unspecified,
    baseAlpha: Float = 0.56f,
    sheenAlpha: Float = 0.085f,
    borderWidth: Dp = 0.75.dp
): Modifier {
    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    val op = style.opacity.coerceIn(0f, 2f)
    val hi = style.highlight.coerceIn(0f, 2f)
    val resolvedTint = if (accentTint.isSpecified) accentTint else style.resolveTintColor(themeAccent)
    val tintAlpha = if (accentTint.isSpecified) {
        (0.18f * op).coerceIn(0.05f, 0.42f)
    } else if (resolvedTint.isSpecified) {
        (0.16f * style.tintStrength.coerceIn(0f, 1f) * op).coerceIn(0f, 0.36f)
    } else {
        0f
    }

    val fillAlpha = (baseAlpha * (0.45f + 0.55f * op)).coerceIn(0.18f, 0.92f)
    val topSheen = (sheenAlpha * (0.4f + 0.6f * hi)).coerceIn(0f, 0.24f)
    val rimTop = (0.24f * hi).coerceIn(0f, 0.55f)
    val rimMid = (0.07f * hi).coerceIn(0f, 0.22f)
    val rimBottom = (0.12f * hi).coerceIn(0f, 0.30f)

    return this
        .clip(shape)
        .drawBehind {
            drawRect(Color(0xFF141822).copy(alpha = fillAlpha))
            if (tintAlpha > 0.002f && resolvedTint.isSpecified) {
                drawRect(resolvedTint.copy(alpha = tintAlpha))
            }
            if (topSheen > 0.002f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = topSheen),
                        0.45f to Color.White.copy(alpha = topSheen * 0.18f),
                        1f to Color.Black.copy(alpha = 0.10f)
                    )
                )
            }
        }
        .then(
            if (hi > 0.01f) {
                Modifier.border(
                    width = borderWidth,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = rimTop),
                            Color.White.copy(alpha = rimMid),
                            Color.White.copy(alpha = rimBottom)
                        )
                    ),
                    shape = shape
                )
            } else {
                Modifier
            }
        )
}

/**
 * Convenience helper for rounded settings/content cards using the high-FPS Tier B frosted glass
 * material with automatic [MutableLiquidGlassStyle.cornerScale] scaling.
 */
@Composable
fun Modifier.liquidGlassCard(
    baseCorner: Dp = 22.dp,
    accentTint: Color = Color.Unspecified
): Modifier {
    val style = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(style.scaledCorner(baseCorner))
    return liquidFrostedSurface(
        shape = shape,
        accentTint = accentTint,
        baseAlpha = 0.58f,
        sheenAlpha = 0.09f
    )
}

/**
 * Compact frosted glass pill/chip material for tags, folders, filter pills, and dropdown buttons.
 */
@Composable
fun Modifier.liquidGlassChip(
    selected: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    shape: Shape = CircleShape
): Modifier {
    val tint = if (selected) accentColor else Color.Unspecified
    return liquidFrostedSurface(
        shape = shape,
        accentTint = tint,
        baseAlpha = if (selected) 0.42f else 0.48f,
        sheenAlpha = if (selected) 0.12f else 0.08f,
        borderWidth = if (selected) 1.dp else 0.75.dp
    )
}

/**
 * Reusable iOS 26 frosted glass modal dialog container with smooth spring scale-in presentation
 * (`1.06 -> 1.0`, matching Apple iOS 26 `UIAlertController` / `LiquidAlert`).
 */
@Composable
fun LiquidGlassDialogSurface(
    modifier: Modifier = Modifier,
    baseCorner: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val style = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(style.scaledCorner(baseCorner))
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entrance.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 460f))
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(
            modifier = modifier
                .graphicsLayer {
                    val p = entrance.value.coerceIn(0f, 1f)
                    val s = lerp(1.06f, 1f, p)
                    scaleX = s
                    scaleY = s
                    alpha = p
                }
                .liquidFrostedSurface(
                    shape = shape,
                    baseAlpha = 0.82f,
                    sheenAlpha = 0.11f,
                    borderWidth = 0.85.dp
                ),
            content = content
        )
    }
}

/**
 * Drop-in Liquid Glass-aware replacement for Material 3 [AlertDialog].
 * Renders inside [LiquidGlassDialogSurface] when Liquid Glass is active, and falls back to
 * standard [AlertDialog] in classic themes.
 */
@Composable
fun LiquidGlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (LocalLiquidGlassConfig.current.enabled) {
        Dialog(onDismissRequest = onDismissRequest) {
            LiquidGlassDialogSurface(modifier = modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(22.dp)) {
                    if (title != null) {
                        ProvideTextStyle(MaterialTheme.typography.titleLarge) {
                            CompositionLocalProvider(LocalContentColor provides Color.White) {
                                title()
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    if (text != null) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.82f)) {
                                text()
                            }
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (dismissButton != null) {
                            dismissButton()
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        confirmButton()
                    }
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            title = title,
            text = text,
            containerColor = containerColor,
            titleContentColor = titleContentColor,
            textContentColor = textContentColor
        )
    }
}

/**
 * Subtle iOS 26 top scroll-edge gradient veil drawn behind a floating [LiquidGlassTopBar]
 * so scrolling content dissolves gracefully instead of cutting harshly at the status bar.
 */
@Composable
fun LiquidGlassTopEdgeScrim(
    modifier: Modifier = Modifier
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(topInset + 72.dp)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color(0xFF04060A).copy(alpha = 0.68f),
                        0.6f to Color(0xFF04060A).copy(alpha = 0.28f),
                        1f to Color.Transparent
                    )
                )
            }
    )
}

/**
 * Subtle multi-orb deep ambient glow drawn behind dark screens when Liquid Glass &
 * [LiquidGlassConfig.ambientBackdrop] are enabled.
 *
 * Uses `drawWithCache` so radial gradient [Brush] objects are allocated ONLY on resize or
 * tint change — zero per-frame allocations during scroll.
 */
@Composable
fun LiquidGlassAmbientBackground(
    modifier: Modifier = Modifier
) {
    val wallpaperState = LocalThemeWallpaperState.current
    if (wallpaperState.hasActiveWallpaper) {
        AppWallpaperBackdrop(
            modifier = modifier.fillMaxSize(),
            state = wallpaperState
        )
        return
    }

    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    val accent = LocalGlassAccent.current
    val baseBg = MaterialTheme.colorScheme.background

    if (!style.enabled || !style.ambientBackdrop) {
        Box(modifier = modifier.fillMaxSize().background(baseBg))
        return
    }

    val tintColor = style.resolveTintColor(themeAccent).takeIf { it.isSpecified } ?: accent

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseBg)
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) {
                    return@drawWithCache onDrawBehind { }
                }
                val primaryCenter = Offset(w * 0.18f, h * 0.14f)
                val primaryRadius = w * 0.72f
                val primaryBrush = Brush.radialGradient(
                    colors = listOf(tintColor.copy(alpha = 0.24f), Color.Transparent),
                    center = primaryCenter,
                    radius = primaryRadius
                )
                val cyanCenter = Offset(w * 0.88f, h * 0.42f)
                val cyanRadius = w * 0.68f
                val cyanBrush = Brush.radialGradient(
                    colors = listOf(Color(0xFF06B6D4).copy(alpha = 0.16f), Color.Transparent),
                    center = cyanCenter,
                    radius = cyanRadius
                )
                val indigoCenter = Offset(w * 0.25f, h * 0.86f)
                val indigoRadius = w * 0.78f
                val indigoBrush = Brush.radialGradient(
                    colors = listOf(Color(0xFF4F46E5).copy(alpha = 0.18f), Color.Transparent),
                    center = indigoCenter,
                    radius = indigoRadius
                )
                onDrawBehind {
                    drawCircle(brush = primaryBrush, radius = primaryRadius, center = primaryCenter)
                    drawCircle(brush = cyanBrush, radius = cyanRadius, center = cyanCenter)
                    drawCircle(brush = indigoBrush, radius = indigoRadius, center = indigoCenter)
                }
            }
    )
}

/**
 * Two-layer Liquid Glass screen container mirroring AndroidLiquidGlass's `UIGlassHost`:
 * - Layer 1 (`ambientBackdrop`): statically cached [LiquidGlassAmbientBackground] (zero re-record
 *   during scroll!), provided via [LocalGlassBackdrop] to inner glass controls.
 * - Layer 2 (`pageBackdrop`): records scrolling [content] for floating overlay bars ([overlay])
 *   with a soft iOS 26 top scroll-edge veil.
 *
 * When Liquid Glass is disabled, this adds zero extra GraphicsLayers.
 */
@Composable
fun LiquidGlassScreenHost(
    modifier: Modifier = Modifier,
    showTopEdgeScrim: Boolean = true,
    overlay: @Composable BoxScope.(pageBackdrop: Backdrop) -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val config = LocalLiquidGlassConfig.current
    if (!config.enabled) {
        Box(modifier = modifier.fillMaxSize()) {
            content()
            overlay(emptyBackdrop())
        }
        return
    }

    val themeAccent = MaterialTheme.colorScheme.primary
    val wallpaperState = LocalThemeWallpaperState.current
    val ambientBackdrop = rememberLayerBackdrop(
        staticKey = listOf(config.ambientBackdrop, config.tint, themeAccent, wallpaperState.renderKey)
    )
    val pageBackdrop = rememberLayerBackdrop()

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
        ) {
            LiquidGlassAmbientBackground(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(ambientBackdrop)
            )
            CompositionLocalProvider(LocalGlassBackdrop provides ambientBackdrop) {
                Box(modifier = Modifier.fillMaxSize(), content = content)
            }
        }

        if (showTopEdgeScrim) {
            LiquidGlassTopEdgeScrim(modifier = Modifier.align(Alignment.TopCenter))
        }
        overlay(pageBackdrop)
    }
}
