/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 */
package com.furflix.app.ui.glass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.Highlight
import com.furflix.app.ui.glass.backdrop.HighlightStyle
import com.furflix.app.ui.glass.backdrop.LayerBackdrop
import com.furflix.app.ui.glass.backdrop.Shadow
import com.furflix.app.ui.glass.backdrop.blur
import com.furflix.app.ui.glass.backdrop.drawBackdrop
import com.furflix.app.ui.glass.backdrop.isRenderEffectSupported
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.lens
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.backdrop.vibrancy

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
 * Subtle rim highlight for larger frosted glass panels (cards, sheets, bars).
 */
fun glassPanelHighlight(style: MutableLiquidGlassStyle): Highlight? {
    val factor = style.highlight.coerceIn(0f, 2f)
    if (factor <= 0.01f) return null
    val alpha = (0.16f * factor).coerceIn(0f, 0.55f)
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

    // Dim behind then subtly lift: matches iOS 26 dark glass optical calibration.
    drawRect(Color.Black.copy(alpha = (dim * op * compatBoost).coerceIn(0f, 0.88f)))
    drawRect(
        color = Color.White.copy(alpha = (lift * op).coerceIn(0f, 0.28f)),
        blendMode = BlendMode.Plus
    )

    if (resolvedTint.isSpecified) {
        val strength = if (explicitTint.isSpecified) 0.55f else style.tintStrength.coerceIn(0f, 1f)
        if (strength > 0.005f) {
            drawRect(
                color = resolvedTint.copy(alpha = (0.28f * strength * op).coerceIn(0f, 0.65f)),
                blendMode = BlendMode.Screen
            )
            drawRect(
                color = resolvedTint.copy(alpha = (0.18f * strength * op).coerceIn(0f, 0.45f))
            )
        }
    }

    // On API < 31, add a subtle vertical glass sheen so cards remain unmistakably glassy.
    if (!isRenderEffectSupported()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.10f * style.highlight).coerceIn(0f, 0.22f)),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.14f)
                )
            )
        )
    }
}

/**
 * Regular iOS 26 Liquid Glass material: crisp refraction, light blur, specular rim & soft shadow.
 * Ideal for floating bars, pills, action buttons, and compact overlays.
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
                chromaticAberration = style.chromaticAberration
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
 * Thicker Liquid Glass panel material for cards, settings groups, pagination panels & popovers.
 * Uses deeper blur and softer rim so body text stays effortlessly legible.
 */
@Composable
fun Modifier.liquidGlassPanel(
    backdrop: Backdrop = LocalGlassBackdrop.current,
    shape: () -> Shape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 14.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 26.dp,
    depthEffect: Boolean = true,
    shadowRadius: Dp = 18.dp,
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
                chromaticAberration = style.chromaticAberration
            )
        },
        highlight = { glassPanelHighlight(style) },
        shadow = if (shadowRadius > 0.dp) {
            { Shadow(radius = shadowRadius, color = Color.Black.copy(alpha = 0.32f)) }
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
 * Convenience helper for rounded settings/content cards that automatically scales corner radius
 * with [MutableLiquidGlassStyle.cornerScale].
 */
@Composable
fun Modifier.liquidGlassCard(
    baseCorner: Dp = 22.dp,
    backdrop: Backdrop = LocalGlassBackdrop.current,
    exportedBackdrop: LayerBackdrop? = null
): Modifier {
    val style = LocalLiquidGlassStyle.current
    return liquidGlassPanel(
        backdrop = backdrop,
        shape = { RoundedCornerShape(style.scaledCorner(baseCorner)) },
        blurRadius = 12.dp,
        refractionHeight = 10.dp,
        refractionAmount = 18.dp,
        depthEffect = false,
        shadowRadius = 10.dp,
        exportedBackdrop = exportedBackdrop
    )
}

/**
 * Subtle multi-orb deep ambient glow drawn behind dark screens when Liquid Glass &
 * [LiquidGlassConfig.ambientBackdrop] are enabled, giving glass cards and floating bars
 * organic luminous color to refract instead of flat empty black.
 */
@Composable
fun LiquidGlassAmbientBackground(
    modifier: Modifier = Modifier
) {
    val style = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    val accent = LocalGlassAccent.current

    if (!style.enabled || !style.ambientBackdrop) {
        Box(modifier = modifier.fillMaxSize().background(Color.Black))
        return
    }

    val tintColor = style.resolveTintColor(themeAccent).takeIf { it.isSpecified } ?: accent
    val secondaryOrb = Color(0xFF4F46E5)
    val tertiaryOrb = Color(0xFF06B6D4)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF05070C))
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Top-left primary orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tintColor.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(w * 0.18f, h * 0.14f),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * 0.18f, h * 0.14f)
        )
        // Mid-right cool aurora orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryOrb.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.42f),
                radius = w * 0.68f
            ),
            radius = w * 0.68f,
            center = Offset(w * 0.88f, h * 0.42f)
        )
        // Bottom-left deep indigo orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryOrb.copy(alpha = 0.18f), Color.Transparent),
                center = Offset(w * 0.25f, h * 0.86f),
                radius = w * 0.78f
            ),
            radius = w * 0.78f,
            center = Offset(w * 0.25f, h * 0.86f)
        )
    }
}

/**
 * Two-layer Liquid Glass screen container mirroring AndroidLiquidGlass's `UIGlassHost`:
 * - Layer 1 (`ambientBackdrop`): records [LiquidGlassAmbientBackground] only, provided to [content]
 *   via [LocalGlassBackdrop] so cards & controls inside [content] refract the background safely.
 * - Layer 2 (`pageBackdrop`): records both background & scrolling [content], passed to [overlay]
 *   (floating top bars, bottom bars, toolbars) so chrome refracts real scrolling content cleanly.
 *
 * When Liquid Glass is disabled, this renders zero extra GraphicsLayers.
 */
@Composable
fun LiquidGlassScreenHost(
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.(pageBackdrop: Backdrop) -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    if (!glassEnabled) {
        Box(modifier = modifier.fillMaxSize()) {
            content()
            overlay(com.furflix.app.ui.glass.backdrop.emptyBackdrop())
        }
        return
    }

    val ambientBackdrop = rememberLayerBackdrop()
    val pageBackdrop = rememberLayerBackdrop()

    Box(modifier = modifier.fillMaxSize()) {
        // Recorded page + ambient layer sampled by overlay bars (topBar / bottomBar / floating pills)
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

        // Overlay chrome sits outside pageBackdrop so it can refract scrolling content with zero cycles.
        overlay(pageBackdrop)
    }
}
