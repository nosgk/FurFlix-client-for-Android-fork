/*
 * Adapted from Kyant0/AndroidLiquidGlass (Apache License, Version 2.0) for FurFlix Android.
 * https://github.com/Kyant0/AndroidLiquidGlass
 */
package com.furflix.app.ui.glass.backdrop

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

/**
 * Hardware rendering tier available on the current Android device for Liquid Glass surfaces.
 */
enum class LiquidGlassRenderTier {
    /** Android 13+ (API 33+): Full AGSL RuntimeShader lens refraction, dispersion, specular rim & blur. */
    FULL_AGSL_33,
    /** Android 12 (API 31-32): RenderEffect Gaussian blur, vibrancy color filter & translucent glass. */
    RENDER_EFFECT_31,
    /** Android 8-11 (API 26-30): Lightweight translucent glass scrim with bevel highlight & drop shadow. */
    COMPAT_FALLBACK_26
}

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
fun isRenderEffectSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
fun isRuntimeShaderSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

fun currentLiquidGlassRenderTier(): LiquidGlassRenderTier = when {
    isRuntimeShaderSupported() -> LiquidGlassRenderTier.FULL_AGSL_33
    isRenderEffectSupported() -> LiquidGlassRenderTier.RENDER_EFFECT_31
    else -> LiquidGlassRenderTier.COMPAT_FALLBACK_26
}
