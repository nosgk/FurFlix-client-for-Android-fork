package com.furflix.app.ui.glass

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.backdrop.emptyBackdrop

/**
 * Snapshot-state holder synchronized with [LiquidGlassConfig].
 *
 * Reading these snapshot properties inside `drawBackdrop { effects / onDrawSurface }` lambdas
 * lets live slider changes redraw every Liquid Glass surface in-place without recomposing
 * the entire screen tree (matching AndroidLiquidGlass's LiquidGlassStyle design).
 */
@Stable
class MutableLiquidGlassStyle(initial: LiquidGlassConfig = LiquidGlassConfig()) {
    var enabled by mutableStateOf(initial.enabled)
    var refraction by mutableFloatStateOf(initial.refraction)
    var blur by mutableFloatStateOf(initial.blur)
    var opacity by mutableFloatStateOf(initial.opacity)
    var highlight by mutableFloatStateOf(initial.highlight)
    var vibrancy by mutableFloatStateOf(initial.vibrancy)
    var chromaticAberration by mutableStateOf(initial.chromaticAberration)
    var tint by mutableStateOf(initial.tint)
    var tintStrength by mutableFloatStateOf(initial.tintStrength)
    var interactiveDeform by mutableStateOf(initial.interactiveDeform)
    var cornerScale by mutableFloatStateOf(initial.cornerScale)
    var ambientBackdrop by mutableStateOf(initial.ambientBackdrop)

    fun syncFrom(config: LiquidGlassConfig) {
        val norm = config.normalized()
        enabled = norm.enabled
        refraction = norm.refraction
        blur = norm.blur
        opacity = norm.opacity
        highlight = norm.highlight
        vibrancy = norm.vibrancy
        chromaticAberration = norm.chromaticAberration
        tint = norm.tint
        tintStrength = norm.tintStrength
        interactiveDeform = norm.interactiveDeform
        cornerScale = norm.cornerScale
        ambientBackdrop = norm.ambientBackdrop
    }

    fun snapshotConfig(): LiquidGlassConfig = LiquidGlassConfig(
        enabled = enabled,
        refraction = refraction,
        blur = blur,
        opacity = opacity,
        highlight = highlight,
        vibrancy = vibrancy,
        chromaticAberration = chromaticAberration,
        tint = tint,
        tintStrength = tintStrength,
        interactiveDeform = interactiveDeform,
        cornerScale = cornerScale,
        ambientBackdrop = ambientBackdrop
    ).normalized()

    fun saturationFactor(): Float = 1.0f + 0.5f * vibrancy.coerceIn(0f, 2f)

    fun scaledCorner(base: Dp): Dp = (base.value * cornerScale.coerceIn(0.6f, 1.4f)).coerceAtLeast(4f).dp

    fun resolveTintColor(themeAccent: Color): Color {
        val argb = tint.resolveArgb(themeAccent.toArgb().toLong() and 0xFFFFFFFFL) ?: return Color.Unspecified
        return Color(argb)
    }
}

/**
 * Resolves a [LiquidGlassTint] to a Compose [Color] given the active [themeAccent].
 */
fun LiquidGlassTint.toComposeColor(themeAccent: Color): Color {
    val argb = resolveArgb(themeAccent.toArgb().toLong() and 0xFFFFFFFFL) ?: return Color.Unspecified
    return Color(argb)
}

/** Immutable persisted configuration of the optional iOS 26 Liquid Glass theme. */
val LocalLiquidGlassConfig = compositionLocalOf { LiquidGlassConfig() }

/** Live snapshot-state optical parameters read inside draw lambdas. */
val LocalLiquidGlassStyle = staticCompositionLocalOf { MutableLiquidGlassStyle() }

/** Ambient [Backdrop] provided by screen/panel hosts for nested glass surfaces to sample safely. */
val LocalGlassBackdrop = compositionLocalOf<Backdrop> { emptyBackdrop() }

/** Active accent color for Liquid Glass controls (follows tint or active FurFlix theme accent). */
val LocalGlassAccent = compositionLocalOf { Color(0xFF0A84FF) }
