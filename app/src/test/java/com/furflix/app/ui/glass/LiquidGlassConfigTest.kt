package com.furflix.app.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassConfigTest {

    @Test
    fun defaultsDisabledAndMatchStandardPreset() {
        val cfg = LiquidGlassConfig()
        assertFalse(cfg.enabled)
        assertEquals(LiquidGlassPreset.STANDARD, cfg.detectPreset())
        assertEquals(1.5f, cfg.saturationFactor(), 0.0001f)
        assertEquals(22f, cfg.scaledCornerDp(22f), 0.0001f)
    }

    @Test
    fun presetsApplyAndDetectRoundTrip() {
        val base = LiquidGlassConfig(enabled = true, tint = LiquidGlassTint.IOS_BLUE)
        for (preset in LiquidGlassConfig.BUILTIN_PRESETS) {
            val applied = base.applyPreset(preset)
            assertTrue("enabled must be preserved", applied.enabled)
            assertEquals("tint must be preserved", LiquidGlassTint.IOS_BLUE, applied.tint)
            assertEquals("preset $preset should detect itself", preset, applied.detectPreset())
        }
    }

    @Test
    fun divergingSliderYieldsCustomPreset() {
        val custom = LiquidGlassConfig(enabled = true, refraction = 1.72f, blur = 0.33f)
        assertEquals(LiquidGlassPreset.CUSTOM, custom.detectPreset())
        assertEquals(custom, custom.applyPreset(LiquidGlassPreset.CUSTOM))
    }

    @Test
    fun normalizedClampsOutOfRangeAndNonFiniteValues() {
        val wild = LiquidGlassConfig(
            enabled = true,
            refraction = Float.NaN,
            blur = 99f,
            opacity = -5f,
            highlight = Float.POSITIVE_INFINITY,
            vibrancy = 3.5f,
            tintStrength = 2.0f,
            cornerScale = 0.1f
        ).normalized()

        assertEquals(1.0f, wild.refraction, 0.0001f)
        assertEquals(LiquidGlassConfig.MAX_OPTICAL, wild.blur, 0.0001f)
        assertEquals(LiquidGlassConfig.MIN_OPTICAL, wild.opacity, 0.0001f)
        assertEquals(1.0f, wild.highlight, 0.0001f)
        assertEquals(LiquidGlassConfig.MAX_OPTICAL, wild.vibrancy, 0.0001f)
        assertEquals(LiquidGlassConfig.MAX_TINT_STRENGTH, wild.tintStrength, 0.0001f)
        assertEquals(LiquidGlassConfig.MIN_CORNER_SCALE, wild.cornerScale, 0.0001f)
    }

    @Test
    fun jsonRoundTripPreservesAllFields() {
        val original = LiquidGlassConfig(
            enabled = true,
            refraction = 1.42f,
            blur = 0.78f,
            opacity = 1.25f,
            highlight = 1.60f,
            vibrancy = 0.90f,
            chromaticAberration = false,
            tint = LiquidGlassTint.AURORA_CYAN,
            tintStrength = 0.55f,
            interactiveDeform = false,
            cornerScale = 1.2f,
            ambientBackdrop = false
        )
        val encoded = original.encodeJson()
        val decoded = LiquidGlassConfig.decodeJson(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun decodeMalformedOrBlankJsonFallsBackSafely() {
        assertEquals(LiquidGlassConfig(), LiquidGlassConfig.decodeJson(null))
        assertEquals(LiquidGlassConfig(), LiquidGlassConfig.decodeJson(""))
        assertEquals(LiquidGlassConfig(), LiquidGlassConfig.decodeJson("{not-valid-json"))
        // Unknown future keys are ignored gracefully
        val partial = LiquidGlassConfig.decodeJson("""{"enabled":true,"refraction":5.0,"futureKey":123}""")
        assertTrue(partial.enabled)
        assertEquals(LiquidGlassConfig.MAX_OPTICAL, partial.refraction, 0.0001f)
    }

    @Test
    fun resetToDefaultsPreservesEnabledFlag() {
        val tweaked = LiquidGlassConfig(
            enabled = true,
            refraction = 1.8f,
            blur = 0.2f,
            tint = LiquidGlassTint.SAKURA_PINK,
            chromaticAberration = false
        )
        val reset = tweaked.resetToDefaults()
        assertTrue(reset.enabled)
        assertEquals(LiquidGlassPreset.STANDARD, reset.detectPreset())
        assertEquals(LiquidGlassTint.NEUTRAL, reset.tint)
        assertTrue(reset.chromaticAberration)
    }

    @Test
    fun tintResolutionHandlesNeutralFollowAndFixedHues() {
        val accent = 0xFFFFB7C5L
        assertNull(LiquidGlassTint.NEUTRAL.resolveArgb(accent))
        assertEquals(accent, LiquidGlassTint.FOLLOW_THEME.resolveArgb(accent))
        assertEquals(0xFF0A84FFL, LiquidGlassTint.IOS_BLUE.resolveArgb(accent))
    }
}
