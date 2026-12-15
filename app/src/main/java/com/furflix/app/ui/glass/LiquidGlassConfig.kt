package com.furflix.app.ui.glass

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

/**
 * Built-in optical presets for the optional iOS 26 Liquid Glass theme.
 * Mirrors AndroidLiquidGlass's Default / Clear / Tinted styles plus a soft Frosted mode.
 */
@Serializable
enum class LiquidGlassPreset {
    /** Balanced iOS 26 regular Liquid Glass. */
    STANDARD,
    /** Crystal-clear optical lens: stronger refraction, lighter blur, low opacity. */
    CLEAR,
    /** Tinted frosted glass: deeper blur and higher tint/surface opacity. */
    TINTED,
    /** Soft matte frost: heavy blur, gentle lens refraction, calm legibility. */
    FROSTED,
    /** User-customized combination that does not match a built-in preset. */
    CUSTOM
}

/**
 * Selectable glass surface tint hues.
 */
@Serializable
enum class LiquidGlassTint(val argb: Long?) {
    /** Pure crystal neutral glass (no color cast). */
    NEUTRAL(null),
    /** Dynamically follows the user's active FurFlix accent theme color. */
    FOLLOW_THEME(0x00000000L),
    /** Signature iOS 26 Blue. */
    IOS_BLUE(0xFF0A84FFL),
    /** Cool cyan aurora tint. */
    AURORA_CYAN(0xFF00D4FFL),
    /** Warm sakura pink tint. */
    SAKURA_PINK(0xFFFF6B9DL),
    /** Warm amber gold tint. */
    AMBER_GOLD(0xFFFFB800L),
    /** Deep neon violet tint. */
    NEON_VIOLET(0xFFA855F7L),
    /** Fresh emerald mint tint. */
    MINT_EMERALD(0xFF30D158L);

    fun resolveArgb(themeAccentArgb: Long): Long? = when (this) {
        NEUTRAL -> null
        FOLLOW_THEME -> themeAccentArgb
        else -> argb
    }
}

/**
 * Persistent configuration for the optional iOS 26 Liquid Glass theme.
 *
 * Pure Kotlin + kotlinx.serialization so it can be unit-tested on the JVM without Android APIs
 * and persisted cleanly in DataStore Preferences.
 */
@Serializable
data class LiquidGlassConfig(
    /** Master switch. False keeps FurFlix's classic dark UI untouched. */
    val enabled: Boolean = false,
    /** AGSL lens refraction multiplier (0.0 .. 2.0, default 1.0). */
    val refraction: Float = 1.0f,
    /** Backdrop Gaussian blur multiplier (0.0 .. 2.0, default 1.0). */
    val blur: Float = 1.0f,
    /** Glass surface opacity / frosting multiplier (0.0 .. 2.0, default 1.0). */
    val opacity: Float = 1.0f,
    /** Specular rim highlight intensity multiplier (0.0 .. 2.0, default 1.0). */
    val highlight: Float = 1.0f,
    /** Backdrop color vibrancy multiplier (0.0 .. 2.0, 1.0 -> 1.5x iOS vibrancy saturation). */
    val vibrancy: Float = 1.0f,
    /** Enables 7-band spectral RGB dispersion at glass rims (Android 13+). */
    val chromaticAberration: Boolean = true,
    /** Surface tint choice. */
    val tint: LiquidGlassTint = LiquidGlassTint.NEUTRAL,
    /** Tint blend intensity when [tint] != [LiquidGlassTint.NEUTRAL] (0.0 .. 1.0). */
    val tintStrength: Float = 0.32f,
    /** Enables iOS 26 damped spring deformation and touch-tracking radial glow. */
    val interactiveDeform: Boolean = true,
    /** Corner radius multiplier for glass surfaces (0.6 .. 1.4, default 1.0). */
    val cornerScale: Float = 1.0f,
    /** Draws subtle ambient gradient orbs behind flat dark pages so glass has light to refract. */
    val ambientBackdrop: Boolean = true
) {
    /** Clamps all numeric knobs into safe, finite ranges. */
    fun normalized(): LiquidGlassConfig = copy(
        refraction = sanitize(refraction, MIN_OPTICAL, MAX_OPTICAL, 1.0f),
        blur = sanitize(blur, MIN_OPTICAL, MAX_OPTICAL, 1.0f),
        opacity = sanitize(opacity, MIN_OPTICAL, MAX_OPTICAL, 1.0f),
        highlight = sanitize(highlight, MIN_OPTICAL, MAX_OPTICAL, 1.0f),
        vibrancy = sanitize(vibrancy, MIN_OPTICAL, MAX_OPTICAL, 1.0f),
        tintStrength = sanitize(tintStrength, MIN_TINT_STRENGTH, MAX_TINT_STRENGTH, 0.32f),
        cornerScale = sanitize(cornerScale, MIN_CORNER_SCALE, MAX_CORNER_SCALE, 1.0f)
    )

    /** Maps [vibrancy] (0..2) to a ColorMatrix saturation factor (1.0 .. 2.0). */
    fun saturationFactor(): Float = 1.0f + 0.5f * vibrancy.coerceIn(MIN_OPTICAL, MAX_OPTICAL)

    /** Scales a base corner radius (in dp) by [cornerScale]. */
    fun scaledCornerDp(baseDp: Float): Float = (baseDp * cornerScale.coerceIn(MIN_CORNER_SCALE, MAX_CORNER_SCALE))
        .coerceAtLeast(4f)

    /** Detects which preset matches the current optical parameters, or [LiquidGlassPreset.CUSTOM]. */
    fun detectPreset(): LiquidGlassPreset {
        for (preset in BUILTIN_PRESETS) {
            val target = presetValues(preset)
            if (approxEq(refraction, target.refraction) &&
                approxEq(blur, target.blur) &&
                approxEq(opacity, target.opacity) &&
                approxEq(highlight, target.highlight) &&
                approxEq(vibrancy, target.vibrancy)
            ) {
                return preset
            }
        }
        return LiquidGlassPreset.CUSTOM
    }

    /** Applies a built-in optical preset while preserving [enabled], [tint], and toggles. */
    fun applyPreset(preset: LiquidGlassPreset): LiquidGlassConfig {
        if (preset == LiquidGlassPreset.CUSTOM) return this
        val target = presetValues(preset)
        return copy(
            refraction = target.refraction,
            blur = target.blur,
            opacity = target.opacity,
            highlight = target.highlight,
            vibrancy = target.vibrancy
        ).normalized()
    }

    /** Resets all customization parameters to Standard defaults while preserving [enabled]. */
    fun resetToDefaults(): LiquidGlassConfig = LiquidGlassConfig(enabled = enabled)

    fun encodeJson(): String = codecJson.encodeToString(serializer(), normalized())

    companion object {
        const val MIN_OPTICAL = 0.0f
        const val MAX_OPTICAL = 2.0f
        const val MIN_TINT_STRENGTH = 0.0f
        const val MAX_TINT_STRENGTH = 1.0f
        const val MIN_CORNER_SCALE = 0.6f
        const val MAX_CORNER_SCALE = 1.4f

        val BUILTIN_PRESETS: List<LiquidGlassPreset> = listOf(
            LiquidGlassPreset.STANDARD,
            LiquidGlassPreset.CLEAR,
            LiquidGlassPreset.TINTED,
            LiquidGlassPreset.FROSTED
        )

        private val codecJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private data class PresetOpticalValues(
            val refraction: Float,
            val blur: Float,
            val opacity: Float,
            val highlight: Float,
            val vibrancy: Float
        )

        private fun presetValues(preset: LiquidGlassPreset): PresetOpticalValues = when (preset) {
            LiquidGlassPreset.STANDARD -> PresetOpticalValues(1.0f, 1.0f, 1.0f, 1.0f, 1.0f)
            LiquidGlassPreset.CLEAR -> PresetOpticalValues(1.30f, 0.45f, 0.40f, 1.25f, 1.20f)
            LiquidGlassPreset.TINTED -> PresetOpticalValues(0.90f, 1.40f, 1.65f, 0.90f, 1.15f)
            LiquidGlassPreset.FROSTED -> PresetOpticalValues(0.55f, 1.85f, 1.45f, 0.80f, 0.85f)
            LiquidGlassPreset.CUSTOM -> PresetOpticalValues(1.0f, 1.0f, 1.0f, 1.0f, 1.0f)
        }

        fun decodeJson(raw: String?): LiquidGlassConfig {
            if (raw.isNullOrBlank()) return LiquidGlassConfig()
            return try {
                codecJson.decodeFromString(serializer(), raw).normalized()
            } catch (_: Exception) {
                LiquidGlassConfig()
            }
        }

        private fun sanitize(value: Float, min: Float, max: Float, fallback: Float): Float {
            if (!value.isFinite()) return fallback
            return value.coerceIn(min, max)
        }

        private fun approxEq(a: Float, b: Float): Boolean = abs(a - b) < 0.015f
    }
}
