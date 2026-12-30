package com.furay.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeConfigAndMonetTest {

    @Test
    fun themeConfigRoundTripAndNormalization() {
        val raw = ThemeConfig(
            wallpaperMode = WallpaperMode.SOLID_COLOR,
            wallpaperOpacity = 0.65f,
            wallpaperSolidColorArgb = 0x00123456L, // alpha stripped -> forced opaque
            wallpaperRevision = 12345L,
            wallpaperFavoriteId = " 998877 ",
            wallpaperFavoriteTitle = "  Night Sky  ",
            monetEnabled = true,
            accentSource = ThemeAccentSource.CUSTOM,
            customAccentArgb = 0x00FF8800L,
            paletteStyle = ThemePaletteStyle.EXPRESSIVE,
            colorSpec = ThemeColorSpec.SPEC_2025
        )
        val decoded = ThemeConfig.decodeJson(raw.encodeJson())
        assertEquals(WallpaperMode.SOLID_COLOR, decoded.wallpaperMode)
        assertEquals(0.65f, decoded.wallpaperOpacity, 1e-4f)
        assertEquals(0xFF123456L, decoded.wallpaperSolidColorArgb)
        assertEquals(12345L, decoded.wallpaperRevision)
        assertEquals("998877", decoded.wallpaperFavoriteId)
        assertEquals("Night Sky", decoded.wallpaperFavoriteTitle)
        assertTrue(decoded.monetEnabled)
        assertEquals(ThemeAccentSource.CUSTOM, decoded.accentSource)
        assertEquals(0xFFFF8800L, decoded.customAccentArgb)
        assertEquals(ThemePaletteStyle.EXPRESSIVE, decoded.paletteStyle)
        assertEquals(ThemeColorSpec.SPEC_2025, decoded.colorSpec)
    }

    @Test
    fun themeConfigClampsInvalidOpacityAndCorruptJson() {
        val nanConfig = ThemeConfig(wallpaperOpacity = Float.NaN).normalized()
        assertEquals(ThemeConfig.DEFAULT_WALLPAPER_OPACITY, nanConfig.wallpaperOpacity, 1e-4f)

        val overConfig = ThemeConfig(wallpaperOpacity = 9.5f).normalized()
        assertEquals(1f, overConfig.wallpaperOpacity, 1e-4f)

        val underConfig = ThemeConfig(wallpaperOpacity = -2f).normalized()
        assertEquals(0f, underConfig.wallpaperOpacity, 1e-4f)

        assertEquals(ThemeConfig(), ThemeConfig.decodeJson("{corrupt"))
        assertEquals(ThemeConfig(), ThemeConfig.decodeJson(null))
    }

    @Test
    fun forBackupDropsLocalOnlyImageWallpapersAndWallpaperAccent() {
        val localFav = ThemeConfig(
            wallpaperMode = WallpaperMode.FAVORITE_IMAGE,
            wallpaperRevision = 42L,
            wallpaperFavoriteId = "1234",
            wallpaperFavoriteTitle = "Fox",
            monetEnabled = true,
            accentSource = ThemeAccentSource.APP_WALLPAPER
        ).forBackup()
        assertEquals(WallpaperMode.NONE, localFav.wallpaperMode)
        assertEquals(0L, localFav.wallpaperRevision)
        assertEquals("", localFav.wallpaperFavoriteId)
        assertEquals("", localFav.wallpaperFavoriteTitle)
        assertEquals(ThemeAccentSource.PRESET, localFav.accentSource)

        val solidWithWallpaperAccent = ThemeConfig(
            wallpaperMode = WallpaperMode.SOLID_COLOR,
            wallpaperSolidColorArgb = 0xFF102A33L,
            monetEnabled = true,
            accentSource = ThemeAccentSource.APP_WALLPAPER
        ).forBackup()
        assertEquals(WallpaperMode.SOLID_COLOR, solidWithWallpaperAccent.wallpaperMode)
        assertEquals(ThemeAccentSource.APP_WALLPAPER, solidWithWallpaperAccent.accentSource)
    }

    @Test
    fun hexParseAndFormatHandlesValidAndInvalidInputs() {
        assertEquals("#4A9BD9", ThemeConfig.formatHexRgb(0xFF4A9BD9L))
        assertEquals(0xFF4A9BD9L, ThemeConfig.parseHexRgb("#4a9bd9"))
        assertEquals(0xFF4A9BD9L, ThemeConfig.parseHexRgb("4A9BD9"))
        assertEquals(0xFF4A9BD9L, ThemeConfig.parseHexRgb("#804A9BD9"))
        assertNull(ThemeConfig.parseHexRgb("#12345"))
        assertNull(ThemeConfig.parseHexRgb("#ZZZZZZ"))
    }

    @Test
    fun monetEngineMeetsContrastInvariantsAcrossAllStylesSpecsAndPolarities() {
        val seeds = intArrayOf(
            0xFF4A9BD9.toInt(),
            0xFFFF6B9D.toInt(),
            0xFF00FA9A.toInt(),
            0xFFFFD700.toInt(),
            0xFF808080.toInt()
        )
        for (seed in seeds) {
            for (style in ThemePaletteStyle.entries) {
                for (spec in ThemeColorSpec.entries) {
                    for (isDark in listOf(true, false)) {
                        val tokens = MonetColorEngine.generateTokens(seed, isDark, style, spec)
                        // All tokens must be fully opaque
                        assertEquals(0xFF, (tokens.primary ushr 24) and 0xFF)
                        assertEquals(0xFF, (tokens.surface ushr 24) and 0xFF)
                        assertEquals(0xFF, (tokens.onSurface ushr 24) and 0xFF)

                        // WCAG AA foreground/background legibility (>= 4.5:1)
                        assertTrue(
                            "primary/onPrimary contrast failed for $style/$spec/dark=$isDark",
                            MonetColorEngine.contrastRatio(tokens.primary, tokens.onPrimary) >= 4.5
                        )
                        assertTrue(
                            "background/onBackground contrast failed for $style/$spec/dark=$isDark",
                            MonetColorEngine.contrastRatio(tokens.background, tokens.onBackground) >= 7.0
                        )
                        assertTrue(
                            "surface/onSurface contrast failed for $style/$spec/dark=$isDark",
                            MonetColorEngine.contrastRatio(tokens.surface, tokens.onSurface) >= 7.0
                        )
                        assertTrue(
                            "error/onError contrast failed for $style/$spec/dark=$isDark",
                            MonetColorEngine.contrastRatio(tokens.error, tokens.onError) >= 4.5
                        )
                    }
                }
            }
        }
    }

    @Test
    fun monochromeStyleGeneratesTrueGrayscaleTokens() {
        val tokens = MonetColorEngine.generateTokens(
            seedArgb = 0xFFFF3366.toInt(),
            isDark = true,
            style = ThemePaletteStyle.MONOCHROME,
            spec = ThemeColorSpec.SPEC_2025
        )
        for (argb in intArrayOf(tokens.primary, tokens.secondary, tokens.tertiary, tokens.surface, tokens.surfaceContainer)) {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            assertEquals("Expected grayscale R==G for 0x${argb.toUInt().toString(16)}", r, g)
            assertEquals("Expected grayscale G==B for 0x${argb.toUInt().toString(16)}", g, b)
        }
    }

    @Test
    fun colorSpec2021And2025DifferMeasurably() {
        val seed = 0xFF3B82F6.toInt()
        val s2021 = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.TONAL_SPOT, ThemeColorSpec.SPEC_2021)
        val s2025 = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.TONAL_SPOT, ThemeColorSpec.SPEC_2025)
        assertNotEquals(s2021.onSurface, s2025.onSurface)
        assertNotEquals(s2021.surfaceContainer, s2025.surfaceContainer)
        assertTrue(MonetColorEngine.toneFromArgb(s2025.onSurface) > MonetColorEngine.toneFromArgb(s2021.onSurface))
    }

    @Test
    fun paletteStylesProduceDistinctSchemesForChromaticSeed() {
        val seed = 0xFF22A7F0.toInt()
        val tonal = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.TONAL_SPOT, ThemeColorSpec.SPEC_2025)
        val expressive = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.EXPRESSIVE, ThemeColorSpec.SPEC_2025)
        val fruitSalad = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.FRUIT_SALAD, ThemeColorSpec.SPEC_2025)
        val neutral = MonetColorEngine.generateTokens(seed, isDark = true, ThemePaletteStyle.NEUTRAL, ThemeColorSpec.SPEC_2025)

        assertNotEquals(tonal.primary, expressive.primary)
        assertNotEquals(tonal.primary, fruitSalad.primary)
        assertNotEquals(tonal.primary, neutral.primary)
    }

    @Test
    fun extractSeedFromPixelsFindsDominantChromaticHueAndHandlesEdgeCases() {
        assertNull(MonetColorEngine.extractSeedFromPixels(intArrayOf()))
        assertNull(MonetColorEngine.extractSeedFromPixels(intArrayOf(0x00000000, 0x10FF0000)))

        val pixels = IntArray(100) { idx ->
            if (idx < 70) 0xFF1E90FF.toInt() else 0xFF202020.toInt()
        }
        val seed = MonetColorEngine.extractSeedFromPixels(pixels)!!
        val r = ((seed ushr 16) and 0xFF).toInt()
        val b = (seed and 0xFF).toInt()
        assertTrue("Expected blue-dominant seed, got r=$r b=$b", b > r + 100)
    }

    @Test
    fun achromaticSeedsStayNeutralInTonalSpotAndFidelity() {
        for (graySeed in intArrayOf(0xFFE0E0E0.toInt(), 0xFF808080.toInt())) {
            for (style in listOf(ThemePaletteStyle.TONAL_SPOT, ThemePaletteStyle.FIDELITY, ThemePaletteStyle.CONTENT, ThemePaletteStyle.NEUTRAL)) {
                val tokens = MonetColorEngine.generateTokens(graySeed, isDark = true, style, ThemeColorSpec.SPEC_2025)
                val r = (tokens.primary ushr 16) and 0xFF
                val g = (tokens.primary ushr 8) and 0xFF
                val b = tokens.primary and 0xFF
                assertTrue(
                    "Expected neutral primary for gray seed in $style, got #${tokens.primary.toUInt().toString(16)}",
                    kotlin.math.abs(r - g) <= 2 && kotlin.math.abs(g - b) <= 2
                )
            }
        }
    }

    @Test
    fun distinctPresetSeedsProduceDistinctPrimaryAndContainers() {
        val pride = MonetColorEngine.generateTokens(0xFFFF007F.toInt(), isDark = true, ThemePaletteStyle.FIDELITY, ThemeColorSpec.SPEC_2025)
        val cherry = MonetColorEngine.generateTokens(0xFFFFB7C5.toInt(), isDark = true, ThemePaletteStyle.FIDELITY, ThemeColorSpec.SPEC_2025)
        val gold = MonetColorEngine.generateTokens(0xFFFFD700.toInt(), isDark = true, ThemePaletteStyle.FIDELITY, ThemeColorSpec.SPEC_2025)
        val sky = MonetColorEngine.generateTokens(0xFF005BBC.toInt(), isDark = true, ThemePaletteStyle.FIDELITY, ThemeColorSpec.SPEC_2025)

        assertNotEquals(pride.primary, cherry.primary)
        assertNotEquals(gold.primaryContainer, sky.primaryContainer)
        // Ensure no default Material 3 purple (#4F378B) leaks into containers
        assertNotEquals(0xFF4F378B.toInt(), gold.primaryContainer)
        assertNotEquals(0xFF4F378B.toInt(), sky.primaryContainer)
    }

    @Test
    fun systemWallpaperUsesWindowPassthroughOnAndroid13PlusAndLiveWallpapers() {
        // Android 13 (API 33)+ must bypass WallpaperManager.getDrawable() and use FLAG_SHOW_WALLPAPER
        assertTrue(WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 33, hasLiveWallpaper = false))
        assertTrue(WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 35, hasLiveWallpaper = false))
        assertTrue(WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 36, hasLiveWallpaper = true))

        // Live wallpapers on Android 8-12 must also bypass getDrawable() (which returns built-in static default)
        assertTrue(WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 26, hasLiveWallpaper = true))
        assertTrue(WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 32, hasLiveWallpaper = true))

        // Static wallpapers on Android 8-12 may still attempt getDrawable() for bitmap refraction/seed
        assertEquals(false, WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 26, hasLiveWallpaper = false))
        assertEquals(false, WallpaperManagerStore.shouldUseWindowWallpaperDirectly(sdkInt = 32, hasLiveWallpaper = false))
    }

    @Test
    fun themeWallpaperStateReportsActiveAndUpdatesRenderKeyForWindowPassthrough() {
        val noneState = ThemeWallpaperState(mode = WallpaperMode.NONE)
        assertEquals(false, noneState.hasActiveWallpaper)

        val passthroughState = ThemeWallpaperState(
            mode = WallpaperMode.SYSTEM,
            opacity = 0.5f,
            bitmap = null,
            useWindowWallpaper = true
        )
        assertTrue(passthroughState.hasActiveWallpaper)

        val toggledState = passthroughState.copy(useWindowWallpaper = false)
        assertNotEquals(passthroughState.renderKey, toggledState.renderKey)
    }
}
