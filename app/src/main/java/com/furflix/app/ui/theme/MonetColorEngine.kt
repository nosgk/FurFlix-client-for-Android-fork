package com.furflix.app.ui.theme

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-Kotlin Material 3 tonal palette tokens produced by [MonetColorEngine].
 * Every value is a packed 32-bit opaque ARGB integer (`0xAARRGGBB`).
 */
data class MonetColorTokens(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceTint: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val outline: Int,
    val outlineVariant: Int,
    val scrim: Int,
    val surfaceBright: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainerLowest: Int,
    val surfaceDim: Int
)

/**
 * Compact 3-color preview swatch used in the palette-style selector.
 */
data class MonetPreviewSwatch(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val surfaceContainer: Int
)

/**
 * Perceptual Monet / Material 3 tonal color engine built on Oklab/Oklch hue-chroma
 * paired with exact CIE L* (relative luminance) tone matching.
 *
 * Matching each requested tone to its exact CIE L* luminance guarantees deterministic
 * Material 3 / WCAG contrast ratios across all 9 [ThemePaletteStyle] variants and both
 * [ThemeColorSpec.SPEC_2021] and [ThemeColorSpec.SPEC_2025], with zero external dependencies.
 */
object MonetColorEngine {

    private const val LAB_EPSILON = 216.0 / 24389.0
    private const val LAB_KAPPA = 24389.0 / 27.0
    private const val MCU_CHROMA_DIVISOR = 300.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    private val HUE_BREAKPOINTS = doubleArrayOf(0.0, 21.0, 51.0, 121.0, 151.0, 191.0, 271.0, 321.0, 360.0)
    private val VIBRANT_SEC_ROT = doubleArrayOf(18.0, 15.0, 10.0, 12.0, 15.0, 18.0, 15.0, 12.0, 12.0)
    private val VIBRANT_TER_ROT = doubleArrayOf(35.0, 30.0, 20.0, 25.0, 30.0, 35.0, 30.0, 25.0, 25.0)
    private val EXPRESSIVE_SEC_ROT = doubleArrayOf(45.0, 95.0, 45.0, 20.0, 45.0, 90.0, 45.0, 45.0, 45.0)
    private val EXPRESSIVE_TER_ROT = doubleArrayOf(120.0, 120.0, 20.0, 45.0, 20.0, 15.0, 20.0, 120.0, 120.0)

    private data class TonalAxis(val hueDeg: Double, val chromaMcu: Double) {
        fun tone(tone: Double): Int = argbFromHueChromaTone(hueDeg, chromaMcu, tone)
    }

    private data class PaletteAxes(
        val primary: TonalAxis,
        val secondary: TonalAxis,
        val tertiary: TonalAxis,
        val neutral: TonalAxis,
        val neutralVariant: TonalAxis,
        val error: TonalAxis
    )

    private data class OkLch(val l: Double, val c: Double, val hDeg: Double)

    fun previewSwatch(
        seedArgb: Int,
        style: ThemePaletteStyle,
        spec: ThemeColorSpec,
        isDark: Boolean = true
    ): MonetPreviewSwatch {
        val axes = resolveAxes(seedArgb, style, spec)
        val isMono = style == ThemePaletteStyle.MONOCHROME
        val primaryTone = if (isDark) {
            if (isMono) 95.0 else 80.0
        } else {
            if (isMono) 0.0 else 40.0
        }
        val surfaceTone = if (isDark) {
            if (spec == ThemeColorSpec.SPEC_2025) 16.0 else 12.0
        } else {
            if (spec == ThemeColorSpec.SPEC_2025) 92.0 else 94.0
        }
        return MonetPreviewSwatch(
            primary = axes.primary.tone(primaryTone),
            secondary = axes.secondary.tone(if (isDark) 78.0 else 42.0),
            tertiary = axes.tertiary.tone(if (isDark) 78.0 else 42.0),
            surfaceContainer = axes.neutral.tone(surfaceTone)
        )
    }

    fun generateTokens(
        seedArgb: Int,
        isDark: Boolean,
        style: ThemePaletteStyle,
        spec: ThemeColorSpec
    ): MonetColorTokens {
        val axes = resolveAxes(seedArgb, style, spec)
        val isMono = style == ThemePaletteStyle.MONOCHROME
        return if (spec == ThemeColorSpec.SPEC_2025) {
            buildSpec2025(axes, isDark, isMono, style)
        } else {
            buildSpec2021(axes, isDark, isMono)
        }
    }

    private fun buildSpec2021(axes: PaletteAxes, isDark: Boolean, isMono: Boolean): MonetColorTokens {
        if (isDark) {
            val primary = axes.primary.tone(if (isMono) 100.0 else 80.0)
            val surface = axes.neutral.tone(6.0)
            return MonetColorTokens(
                primary = primary,
                onPrimary = axes.primary.tone(if (isMono) 10.0 else 20.0),
                primaryContainer = axes.primary.tone(if (isMono) 85.0 else 30.0),
                onPrimaryContainer = axes.primary.tone(if (isMono) 0.0 else 90.0),
                inversePrimary = axes.primary.tone(40.0),
                secondary = axes.secondary.tone(80.0),
                onSecondary = axes.secondary.tone(if (isMono) 10.0 else 20.0),
                secondaryContainer = axes.secondary.tone(30.0),
                onSecondaryContainer = axes.secondary.tone(90.0),
                tertiary = axes.tertiary.tone(if (isMono) 90.0 else 80.0),
                onTertiary = axes.tertiary.tone(if (isMono) 10.0 else 20.0),
                tertiaryContainer = axes.tertiary.tone(if (isMono) 60.0 else 30.0),
                onTertiaryContainer = axes.tertiary.tone(if (isMono) 0.0 else 90.0),
                background = surface,
                onBackground = axes.neutral.tone(90.0),
                surface = surface,
                onSurface = axes.neutral.tone(90.0),
                surfaceVariant = axes.neutralVariant.tone(30.0),
                onSurfaceVariant = axes.neutralVariant.tone(80.0),
                surfaceTint = primary,
                inverseSurface = axes.neutral.tone(90.0),
                inverseOnSurface = axes.neutral.tone(20.0),
                error = axes.error.tone(80.0),
                onError = axes.error.tone(20.0),
                errorContainer = axes.error.tone(30.0),
                onErrorContainer = axes.error.tone(90.0),
                outline = axes.neutralVariant.tone(60.0),
                outlineVariant = axes.neutralVariant.tone(30.0),
                scrim = 0xFF000000.toInt(),
                surfaceBright = axes.neutral.tone(24.0),
                surfaceContainer = axes.neutral.tone(12.0),
                surfaceContainerHigh = axes.neutral.tone(17.0),
                surfaceContainerHighest = axes.neutral.tone(22.0),
                surfaceContainerLow = axes.neutral.tone(10.0),
                surfaceContainerLowest = axes.neutral.tone(4.0),
                surfaceDim = surface
            )
        }
        val primary = axes.primary.tone(if (isMono) 0.0 else 40.0)
        val surface = axes.neutral.tone(98.0)
        return MonetColorTokens(
            primary = primary,
            onPrimary = axes.primary.tone(if (isMono) 90.0 else 100.0),
            primaryContainer = axes.primary.tone(if (isMono) 25.0 else 90.0),
            onPrimaryContainer = axes.primary.tone(if (isMono) 100.0 else 10.0),
            inversePrimary = axes.primary.tone(80.0),
            secondary = axes.secondary.tone(40.0),
            onSecondary = axes.secondary.tone(100.0),
            secondaryContainer = axes.secondary.tone(if (isMono) 85.0 else 90.0),
            onSecondaryContainer = axes.secondary.tone(10.0),
            tertiary = axes.tertiary.tone(if (isMono) 25.0 else 40.0),
            onTertiary = axes.tertiary.tone(100.0),
            tertiaryContainer = axes.tertiary.tone(if (isMono) 49.0 else 90.0),
            onTertiaryContainer = axes.tertiary.tone(if (isMono) 100.0 else 10.0),
            background = surface,
            onBackground = axes.neutral.tone(10.0),
            surface = surface,
            onSurface = axes.neutral.tone(10.0),
            surfaceVariant = axes.neutralVariant.tone(90.0),
            onSurfaceVariant = axes.neutralVariant.tone(30.0),
            surfaceTint = primary,
            inverseSurface = axes.neutral.tone(20.0),
            inverseOnSurface = axes.neutral.tone(95.0),
            error = axes.error.tone(40.0),
            onError = axes.error.tone(100.0),
            errorContainer = axes.error.tone(90.0),
            onErrorContainer = axes.error.tone(10.0),
            outline = axes.neutralVariant.tone(50.0),
            outlineVariant = axes.neutralVariant.tone(80.0),
            scrim = 0xFF000000.toInt(),
            surfaceBright = surface,
            surfaceContainer = axes.neutral.tone(94.0),
            surfaceContainerHigh = axes.neutral.tone(92.0),
            surfaceContainerHighest = axes.neutral.tone(90.0),
            surfaceContainerLow = axes.neutral.tone(96.0),
            surfaceContainerLowest = axes.neutral.tone(100.0),
            surfaceDim = axes.neutral.tone(87.0)
        )
    }

    /**
     * Material 3 Expressive (2025) mapping: deeper canvas with wider surface container steps,
     * crisper foreground contrast (`onSurface` 95 vs 90, `onPrimary` 10 vs 20), and stronger
     * primary/secondary/tertiary containers.
     */
    private fun buildSpec2025(
        axes: PaletteAxes,
        isDark: Boolean,
        isMono: Boolean,
        style: ThemePaletteStyle
    ): MonetColorTokens {
        val expressiveBoost = style == ThemePaletteStyle.EXPRESSIVE || style == ThemePaletteStyle.VIBRANT
        if (isDark) {
            val bgTone = if (expressiveBoost) 5.0 else 4.0
            val surface = axes.neutral.tone(bgTone)
            val primary = axes.primary.tone(if (isMono) 100.0 else if (expressiveBoost) 82.0 else 80.0)
            return MonetColorTokens(
                primary = primary,
                onPrimary = axes.primary.tone(10.0),
                primaryContainer = axes.primary.tone(if (isMono) 88.0 else if (expressiveBoost) 38.0 else 32.0),
                onPrimaryContainer = axes.primary.tone(if (isMono) 0.0 else 96.0),
                inversePrimary = axes.primary.tone(40.0),
                secondary = axes.secondary.tone(if (expressiveBoost) 84.0 else 80.0),
                onSecondary = axes.secondary.tone(10.0),
                secondaryContainer = axes.secondary.tone(if (expressiveBoost) 36.0 else 30.0),
                onSecondaryContainer = axes.secondary.tone(96.0),
                tertiary = axes.tertiary.tone(if (isMono) 92.0 else if (expressiveBoost) 84.0 else 80.0),
                onTertiary = axes.tertiary.tone(10.0),
                tertiaryContainer = axes.tertiary.tone(if (isMono) 62.0 else if (expressiveBoost) 38.0 else 32.0),
                onTertiaryContainer = axes.tertiary.tone(if (isMono) 0.0 else 96.0),
                background = surface,
                onBackground = axes.neutral.tone(95.0),
                surface = axes.neutral.tone(10.0),
                onSurface = axes.neutral.tone(95.0),
                surfaceVariant = axes.neutralVariant.tone(28.0),
                onSurfaceVariant = axes.neutralVariant.tone(82.0),
                surfaceTint = primary,
                inverseSurface = axes.neutral.tone(92.0),
                inverseOnSurface = axes.neutral.tone(15.0),
                error = axes.error.tone(82.0),
                onError = axes.error.tone(10.0),
                errorContainer = axes.error.tone(32.0),
                onErrorContainer = axes.error.tone(96.0),
                outline = axes.neutralVariant.tone(62.0),
                outlineVariant = axes.neutralVariant.tone(34.0),
                scrim = 0xFF000000.toInt(),
                surfaceBright = axes.neutral.tone(28.0),
                surfaceContainer = axes.neutral.tone(15.0),
                surfaceContainerHigh = axes.neutral.tone(20.0),
                surfaceContainerHighest = axes.neutral.tone(26.0),
                surfaceContainerLow = axes.neutral.tone(10.0),
                surfaceContainerLowest = axes.neutral.tone(2.0),
                surfaceDim = surface
            )
        }
        val surface = axes.neutral.tone(99.0)
        val primary = axes.primary.tone(if (isMono) 0.0 else if (expressiveBoost) 38.0 else 40.0)
        return MonetColorTokens(
            primary = primary,
            onPrimary = axes.primary.tone(if (isMono) 95.0 else 100.0),
            primaryContainer = axes.primary.tone(if (isMono) 22.0 else if (expressiveBoost) 88.0 else 90.0),
            onPrimaryContainer = axes.primary.tone(if (isMono) 100.0 else 8.0),
            inversePrimary = axes.primary.tone(82.0),
            secondary = axes.secondary.tone(38.0),
            onSecondary = axes.secondary.tone(100.0),
            secondaryContainer = axes.secondary.tone(if (isMono) 86.0 else 88.0),
            onSecondaryContainer = axes.secondary.tone(8.0),
            tertiary = axes.tertiary.tone(if (isMono) 24.0 else 38.0),
            onTertiary = axes.tertiary.tone(100.0),
            tertiaryContainer = axes.tertiary.tone(if (isMono) 48.0 else 88.0),
            onTertiaryContainer = axes.tertiary.tone(if (isMono) 100.0 else 8.0),
            background = surface,
            onBackground = axes.neutral.tone(8.0),
            surface = surface,
            onSurface = axes.neutral.tone(8.0),
            surfaceVariant = axes.neutralVariant.tone(88.0),
            onSurfaceVariant = axes.neutralVariant.tone(28.0),
            surfaceTint = primary,
            inverseSurface = axes.neutral.tone(18.0),
            inverseOnSurface = axes.neutral.tone(96.0),
            error = axes.error.tone(38.0),
            onError = axes.error.tone(100.0),
            errorContainer = axes.error.tone(88.0),
            onErrorContainer = axes.error.tone(8.0),
            outline = axes.neutralVariant.tone(48.0),
            outlineVariant = axes.neutralVariant.tone(78.0),
            scrim = 0xFF000000.toInt(),
            surfaceBright = surface,
            surfaceContainer = axes.neutral.tone(93.0),
            surfaceContainerHigh = axes.neutral.tone(89.0),
            surfaceContainerHighest = axes.neutral.tone(85.0),
            surfaceContainerLow = axes.neutral.tone(96.0),
            surfaceContainerLowest = axes.neutral.tone(100.0),
            surfaceDim = axes.neutral.tone(84.0)
        )
    }

    private fun resolveAxes(
        seedArgb: Int,
        style: ThemePaletteStyle,
        spec: ThemeColorSpec
    ): PaletteAxes {
        val seed = okLchFromArgb(seedArgb)
        val hue = sanitizeHue(seed.hDeg)
        val sourceChroma = (seed.c * MCU_CHROMA_DIVISOR).coerceIn(0.0, 120.0)
        val isAchromaticSeed = seed.c < 0.015
        val is2025 = spec == ThemeColorSpec.SPEC_2025
        val neutralScale = if (is2025) 1.55 else 1.0
        val errorAxis = if (style == ThemePaletteStyle.MONOCHROME) {
            TonalAxis(25.0, 0.0)
        } else {
            TonalAxis(28.0, if (is2025) 90.0 else 80.0)
        }

        // Neutral/gray seeds (e.g. DEFAULT #E0E0E0, DARK #808080, monochrome wallpapers)
        // must stay perceptually neutral instead of inheriting an arbitrary blue fallback hue.
        if (isAchromaticSeed && style in setOf(
                ThemePaletteStyle.TONAL_SPOT,
                ThemePaletteStyle.NEUTRAL,
                ThemePaletteStyle.FIDELITY,
                ThemePaletteStyle.CONTENT,
                ThemePaletteStyle.MONOCHROME
            )
        ) {
            return PaletteAxes(
                primary = TonalAxis(hue, 0.0),
                secondary = TonalAxis(hue, 0.0),
                tertiary = TonalAxis(hue, 0.0),
                neutral = TonalAxis(hue, 0.0),
                neutralVariant = TonalAxis(hue, 0.0),
                error = errorAxis
            )
        }

        val tonalPrimaryChroma = max(
            if (is2025) 44.0 else 36.0,
            (sourceChroma * 0.78).coerceAtMost(if (is2025) 72.0 else 58.0)
        )

        return when (style) {
            ThemePaletteStyle.TONAL_SPOT -> PaletteAxes(
                primary = TonalAxis(hue, tonalPrimaryChroma),
                secondary = TonalAxis(hue, if (is2025) 22.0 else 16.0),
                tertiary = TonalAxis(sanitizeHue(hue + 60.0), if (is2025) 32.0 else 24.0),
                neutral = TonalAxis(hue, 6.5 * neutralScale),
                neutralVariant = TonalAxis(hue, 9.0 * neutralScale),
                error = errorAxis
            )
            ThemePaletteStyle.VIBRANT -> PaletteAxes(
                primary = TonalAxis(hue, 200.0),
                secondary = TonalAxis(rotatedHue(hue, VIBRANT_SEC_ROT), if (is2025) 32.0 else 24.0),
                tertiary = TonalAxis(rotatedHue(hue, VIBRANT_TER_ROT), if (is2025) 42.0 else 32.0),
                neutral = TonalAxis(hue, 9.5 * neutralScale),
                neutralVariant = TonalAxis(hue, 13.0 * neutralScale),
                error = errorAxis
            )
            ThemePaletteStyle.EXPRESSIVE -> PaletteAxes(
                primary = TonalAxis(sanitizeHue(hue + 240.0), if (is2025) 54.0 else 42.0),
                secondary = TonalAxis(rotatedHue(hue, EXPRESSIVE_SEC_ROT), if (is2025) 30.0 else 24.0),
                tertiary = TonalAxis(rotatedHue(hue, EXPRESSIVE_TER_ROT), if (is2025) 44.0 else 32.0),
                neutral = TonalAxis(sanitizeHue(hue + 15.0), 8.5 * neutralScale),
                neutralVariant = TonalAxis(sanitizeHue(hue + 15.0), 12.5 * neutralScale),
                error = errorAxis
            )
            ThemePaletteStyle.NEUTRAL -> PaletteAxes(
                primary = TonalAxis(hue, if (is2025) 14.0 else 12.0),
                secondary = TonalAxis(hue, if (is2025) 10.0 else 8.0),
                tertiary = TonalAxis(hue, if (is2025) 18.0 else 16.0),
                neutral = TonalAxis(hue, if (is2025) 3.0 else 2.0),
                neutralVariant = TonalAxis(hue, if (is2025) 4.5 else 2.5),
                error = errorAxis
            )
            ThemePaletteStyle.MONOCHROME -> PaletteAxes(
                primary = TonalAxis(hue, 0.0),
                secondary = TonalAxis(hue, 0.0),
                tertiary = TonalAxis(hue, 0.0),
                neutral = TonalAxis(hue, 0.0),
                neutralVariant = TonalAxis(hue, 0.0),
                error = errorAxis
            )
            ThemePaletteStyle.FIDELITY -> PaletteAxes(
                primary = TonalAxis(hue, max(sourceChroma * 1.12, if (is2025) 22.0 else 16.0).coerceAtMost(120.0)),
                secondary = TonalAxis(hue, max(sourceChroma - 20.0, sourceChroma * 0.56).coerceAtLeast(8.0)),
                tertiary = TonalAxis(sanitizeHue(hue + 180.0), max(sourceChroma * 0.85, 24.0)),
                neutral = TonalAxis(hue, (sourceChroma / 7.5).coerceIn(2.0, 14.0) * neutralScale),
                neutralVariant = TonalAxis(hue, (sourceChroma / 4.5).coerceIn(4.0, 18.0) * neutralScale),
                error = errorAxis
            )
            ThemePaletteStyle.CONTENT -> PaletteAxes(
                primary = TonalAxis(hue, max(sourceChroma * 1.12, if (is2025) 22.0 else 16.0).coerceAtMost(120.0)),
                secondary = TonalAxis(hue, max(sourceChroma - 24.0, sourceChroma * 0.48).coerceAtLeast(8.0)),
                tertiary = TonalAxis(sanitizeHue(hue + 40.0), max(sourceChroma * 0.72, 22.0)),
                neutral = TonalAxis(hue, (sourceChroma / 8.0).coerceIn(2.0, 12.0) * neutralScale),
                neutralVariant = TonalAxis(hue, (sourceChroma / 4.5).coerceIn(4.0, 16.0) * neutralScale),
                error = errorAxis
            )
            ThemePaletteStyle.RAINBOW -> PaletteAxes(
                primary = TonalAxis(hue, if (is2025) 56.0 else 48.0),
                secondary = TonalAxis(hue, if (is2025) 22.0 else 16.0),
                tertiary = TonalAxis(sanitizeHue(hue + 60.0), if (is2025) 32.0 else 24.0),
                neutral = TonalAxis(hue, 0.0),
                neutralVariant = TonalAxis(hue, 0.0),
                error = errorAxis
            )
            ThemePaletteStyle.FRUIT_SALAD -> PaletteAxes(
                primary = TonalAxis(sanitizeHue(hue - 50.0), if (is2025) 56.0 else 48.0),
                secondary = TonalAxis(sanitizeHue(hue - 50.0), if (is2025) 42.0 else 36.0),
                tertiary = TonalAxis(hue, if (is2025) 42.0 else 36.0),
                neutral = TonalAxis(hue, 10.0 * neutralScale),
                neutralVariant = TonalAxis(hue, 15.0 * neutralScale),
                error = errorAxis
            )
        }
    }

    /** Computes an opaque ARGB color at exact CIE L* [tone] (`0..100`) and perceptual [hueDeg]. */
    fun argbFromHueChromaTone(hueDeg: Double, chromaMcu: Double, tone: Double): Int {
        val clampedTone = tone.coerceIn(0.0, 100.0)
        if (clampedTone <= 0.001) return 0xFF000000.toInt()
        if (clampedTone >= 99.999) return 0xFFFFFFFF.toInt()

        val targetY = yFromLstar(clampedTone)
        val targetC = (chromaMcu / MCU_CHROMA_DIVISOR).coerceIn(0.0, 0.37)
        if (targetC <= 1e-4) {
            val g = linearToChannel(targetY)
            return packArgb(g, g, g)
        }

        val rad = sanitizeHue(hueDeg) * DEG_TO_RAD
        val cosH = cos(rad)
        val sinH = sin(rad)
        val rgb = DoubleArray(3)

        if (solveLForTargetY(targetC, cosH, sinH, targetY, rgb)) {
            return packArgb(linearToChannel(rgb[0]), linearToChannel(rgb[1]), linearToChannel(rgb[2]))
        }

        var lo = 0.0
        var hi = targetC
        val best = doubleArrayOf(targetY, targetY, targetY)
        repeat(14) {
            val mid = (lo + hi) * 0.5
            if (solveLForTargetY(mid, cosH, sinH, targetY, rgb)) {
                lo = mid
                best[0] = rgb[0]
                best[1] = rgb[1]
                best[2] = rgb[2]
            } else {
                hi = mid
            }
        }
        return packArgb(linearToChannel(best[0]), linearToChannel(best[1]), linearToChannel(best[2]))
    }

    private fun solveLForTargetY(
        chroma: Double,
        cosH: Double,
        sinH: Double,
        targetY: Double,
        outRgb: DoubleArray
    ): Boolean {
        val a = chroma * cosH
        val b = chroma * sinH
        var lo = 0.0
        var hi = 1.0
        repeat(18) {
            val mid = (lo + hi) * 0.5
            oklabToLinearSrgb(mid, a, b, outRgb)
            val y = 0.2126 * outRgb[0] + 0.7152 * outRgb[1] + 0.0722 * outRgb[2]
            if (y < targetY) lo = mid else hi = mid
        }
        val finalL = (lo + hi) * 0.5
        oklabToLinearSrgb(finalL, a, b, outRgb)
        val tol = 1e-4
        return outRgb[0] in -tol..(1.0 + tol) &&
            outRgb[1] in -tol..(1.0 + tol) &&
            outRgb[2] in -tol..(1.0 + tol)
    }

    private fun oklabToLinearSrgb(l: Double, a: Double, b: Double, out: DoubleArray) {
        val lPrime = l + 0.3963377774 * a + 0.2158037573 * b
        val mPrime = l - 0.1055613458 * a - 0.0638541728 * b
        val sPrime = l - 0.0894841775 * a - 1.2914855480 * b
        val lc = lPrime * lPrime * lPrime
        val mc = mPrime * mPrime * mPrime
        val sc = sPrime * sPrime * sPrime
        out[0] = +4.0767416621 * lc - 3.3077115913 * mc + 0.2309699292 * sc
        out[1] = -1.2684380046 * lc + 2.6097574011 * mc - 0.3413193965 * sc
        out[2] = -0.0041960863 * lc - 0.7034186147 * mc + 1.7076147010 * sc
    }

    private fun okLchFromArgb(argb: Int): OkLch {
        val r = channelToLinear((argb ushr 16) and 0xFF)
        val g = channelToLinear((argb ushr 8) and 0xFF)
        val b = channelToLinear(argb and 0xFF)
        val l = cbrt((0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b).coerceAtLeast(0.0))
        val m = cbrt((0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b).coerceAtLeast(0.0))
        val s = cbrt((0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b).coerceAtLeast(0.0))
        val okL = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val okA = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val okB = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        val c = hypot(okA, okB)
        val h = if (c < 1e-6) 240.0 else sanitizeHue(atan2(okB, okA) * RAD_TO_DEG)
        return OkLch(okL, c, h)
    }

    /** Computes WCAG 2.1 contrast ratio (`1.0 .. 21.0`) between two packed ARGB colors. */
    fun contrastRatio(firstArgb: Int, secondArgb: Int): Double {
        val y1 = relativeLuminance(firstArgb)
        val y2 = relativeLuminance(secondArgb)
        val lighter = max(y1, y2)
        val darker = min(y1, y2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** Computes WCAG relative luminance `Y` (`0.0 .. 1.0`). */
    fun relativeLuminance(argb: Int): Double {
        val r = channelToLinear((argb ushr 16) and 0xFF)
        val g = channelToLinear((argb ushr 8) and 0xFF)
        val b = channelToLinear(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Computes CIE L* tone (`0.0 .. 100.0`) from a packed ARGB color. */
    fun toneFromArgb(argb: Int): Double {
        val y = relativeLuminance(argb).coerceIn(0.0, 1.0)
        return if (y <= LAB_EPSILON) y * LAB_KAPPA else 116.0 * cbrt(y) - 16.0
    }

    private fun yFromLstar(lstar: Double): Double {
        val lc = lstar.coerceIn(0.0, 100.0)
        if (lc <= 8.0) return lc / LAB_KAPPA
        val f = (lc + 16.0) / 116.0
        return f * f * f
    }

    private fun rotatedHue(hueDeg: Double, rotations: DoubleArray): Double {
        val h = sanitizeHue(hueDeg)
        for (i in 0 until HUE_BREAKPOINTS.size - 1) {
            if (h >= HUE_BREAKPOINTS[i] && h < HUE_BREAKPOINTS[i + 1]) {
                return sanitizeHue(h + rotations[i])
            }
        }
        return h
    }

    private fun sanitizeHue(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    private fun channelToLinear(channel: Int): Double {
        val c = channel.coerceIn(0, 255) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun linearToChannel(linear: Double): Int {
        val x = linear.coerceIn(0.0, 1.0)
        val srgb = if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1.0 / 2.4) - 0.055
        return (srgb * 255.0).roundToInt().coerceIn(0, 255)
    }

    private fun packArgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    /**
     * Extracts a vibrant representative seed ARGB color from a packed pixel buffer
     * using a 24-bin HSV hue histogram weighted by chroma and mid-lightness.
     * Returns `null` if no opaque pixels are present.
     */
    fun extractSeedFromPixels(pixels: IntArray): Long? {
        if (pixels.isEmpty()) return null
        val bins = 24
        val weights = DoubleArray(bins)
        val sumR = DoubleArray(bins)
        val sumG = DoubleArray(bins)
        val sumB = DoubleArray(bins)
        var grayWeight = 0.0
        var grayR = 0.0
        var grayG = 0.0
        var grayB = 0.0

        for (px in pixels) {
            val alpha = (px ushr 24) and 0xFF
            if (alpha < 128) continue
            val r = ((px ushr 16) and 0xFF) / 255.0
            val g = ((px ushr 8) and 0xFF) / 255.0
            val b = (px and 0xFF) / 255.0
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val sat = if (maxC <= 1e-6) 0.0 else delta / maxC
            val value = maxC

            if (sat < 0.14 || value < 0.14 || (value > 0.94 && sat < 0.22)) {
                grayWeight += 1.0
                grayR += r
                grayG += g
                grayB += b
                continue
            }

            val rawHue = when (maxC) {
                r -> 60.0 * (((g - b) / delta) % 6.0)
                g -> 60.0 * (((b - r) / delta) + 2.0)
                else -> 60.0 * (((r - g) / delta) + 4.0)
            }
            val hue = sanitizeHue(rawHue)
            val bin = ((hue / 360.0) * bins).toInt().coerceIn(0, bins - 1)
            val valueScore = (1.0 - abs(value - 0.58) * 0.9).coerceIn(0.2, 1.0)
            val w = sat * sat * valueScore
            weights[bin] += w
            sumR[bin] += r * w
            sumG[bin] += g * w
            sumB[bin] += b * w
        }

        var bestBin = -1
        var bestWeight = 0.0
        for (i in 0 until bins) {
            if (weights[i] > bestWeight) {
                bestWeight = weights[i]
                bestBin = i
            }
        }
        val argb = if (bestBin >= 0 && bestWeight > 0.0) {
            packArgb(
                (sumR[bestBin] / bestWeight * 255.0).roundToInt().coerceIn(0, 255),
                (sumG[bestBin] / bestWeight * 255.0).roundToInt().coerceIn(0, 255),
                (sumB[bestBin] / bestWeight * 255.0).roundToInt().coerceIn(0, 255)
            )
        } else if (grayWeight > 0.0) {
            packArgb(
                (grayR / grayWeight * 255.0).roundToInt().coerceIn(0, 255),
                (grayG / grayWeight * 255.0).roundToInt().coerceIn(0, 255),
                (grayB / grayWeight * 255.0).roundToInt().coerceIn(0, 255)
            )
        } else {
            return null
        }
        return ThemeConfig.forceOpaqueArgb(argb.toLong())
    }
}
