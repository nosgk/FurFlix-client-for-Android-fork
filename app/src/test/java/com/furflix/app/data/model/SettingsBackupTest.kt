package com.furflix.app.data.model

import com.furflix.app.ui.glass.LiquidGlassConfig
import com.furflix.app.ui.glass.LiquidGlassTint
import com.furflix.app.ui.theme.ThemeAccentSource
import com.furflix.app.ui.theme.ThemeColorSpec
import com.furflix.app.ui.theme.ThemeConfig
import com.furflix.app.ui.theme.ThemePaletteStyle
import com.furflix.app.ui.theme.WallpaperMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupTest {

    @Test
    fun roundTripPreservesCustomSettingsWithoutSecrets() {
        val original = SettingsBackup(
            exportedAt = "2026-12-17T22:00:00+08:00",
            appLocale = "zh-CN",
            appearance = AppearanceSettingsBackup(
                themeId = 5,
                textScale = 1.15f,
                liquidGlass = LiquidGlassConfig(
                    enabled = true,
                    refraction = 1.25f,
                    blur = 0.8f,
                    tint = LiquidGlassTint.IOS_BLUE
                ),
                themeConfig = ThemeConfig(
                    wallpaperMode = WallpaperMode.SOLID_COLOR,
                    wallpaperOpacity = 0.55f,
                    wallpaperSolidColorArgb = 0xFF102A33L,
                    monetEnabled = true,
                    accentSource = ThemeAccentSource.CUSTOM,
                    customAccentArgb = 0xFF3B82F6L,
                    paletteStyle = ThemePaletteStyle.VIBRANT,
                    colorSpec = ThemeColorSpec.SPEC_2025
                ),
                splashBannerRefresh = false
            ),
            browsing = BrowsingSettingsBackup(
                defaultTab = 2,
                viewMode = GalleryViewMode.MASONRY.name,
                gridColumns = 3,
                hideBottomBarLabels = true,
                autoAppendNextPage = true,
                detailLayout = "dual",
                detailSplitPercent = 70,
                galleryPreloadPageCount = 5
            ),
            image = ImageSettingsBackup(
                thumbnailQuality = 600,
                detailImageQuality = 2160,
                imageInterpolation = 3,
                imageFidelity = true,
                imageCacheLimitBytes = 2L * 1024 * 1024 * 1024
            ),
            downloads = DownloadSettingsBackup(
                downloadFolder = "Pictures/FurFlix",
                downloadMethod = "original",
                downloadFilenameTemplate = "{author}/{title}_{id}",
                favoriteDownloadAll = true
            ),
            filters = FilterSettingsBackup(
                nsfwEnabled = false,
                mutedWords = listOf("spoiler", "ai"),
                blockedArtists = listOf("spammer")
            ),
            behavior = BehaviorSettingsBackup(
                personalizedRecommendations = false,
                clipboardLinkEnabled = false,
                predictiveBackEnabled = false,
                edgeSwipeBackEnabled = true,
                logLevelName = "DEBUG"
            ),
            translation = TranslationSettingsBackup(
                enabled = true,
                provider = "openai",
                model = "gpt-4o-mini",
                displayModes = mapOf("description" to "translationOnly"),
                apiKey = null
            ),
            recommendation = RecommendationSettingsBackup(
                explorationLevel = "explore",
                reserveStatsMode = ReserveStatsMode.BURST.key,
                customTags = listOf(CustomTagPreference(tag = "Dragon", weight = 3.5f))
            ),
            searchPresets = listOf(SearchPreset(name = "Foxes", query = "fox")),
            userNotes = mapOf("artist_one" to "great shading")
        )

        val encoded = original.encodeJson(pretty = true)
        val parsed = SettingsBackup.decodeJson(encoded)
        assertTrue(parsed is SettingsBackupParseResult.Success)
        val restored = (parsed as SettingsBackupParseResult.Success).backup

        assertEquals(11, parsed.sectionCount)
        assertFalse(restored.containsTranslationSecrets())
        assertEquals("zh-CN", restored.appLocale)
        assertEquals(5, restored.appearance?.themeId)
        assertEquals(true, restored.appearance?.liquidGlass?.enabled)
        assertEquals(LiquidGlassTint.IOS_BLUE, restored.appearance?.liquidGlass?.tint)
        assertEquals(WallpaperMode.SOLID_COLOR, restored.appearance?.themeConfig?.wallpaperMode)
        assertEquals(true, restored.appearance?.themeConfig?.monetEnabled)
        assertEquals(ThemePaletteStyle.VIBRANT, restored.appearance?.themeConfig?.paletteStyle)
        assertEquals(ThemeColorSpec.SPEC_2025, restored.appearance?.themeConfig?.colorSpec)
        assertEquals(3, restored.browsing?.gridColumns)
        assertEquals(true, restored.browsing?.hideBottomBarLabels)
        assertEquals(true, restored.browsing?.autoAppendNextPage)
        assertEquals(600, restored.image?.thumbnailQuality)
        assertEquals("Pictures/FurFlix", restored.downloads?.downloadFolder)
        assertEquals(listOf("spoiler", "ai"), restored.filters?.mutedWords)
        assertEquals("DEBUG", restored.behavior?.logLevelName)
        assertEquals(false, restored.behavior?.predictiveBackEnabled)
        assertEquals(true, restored.behavior?.edgeSwipeBackEnabled)
        assertNull(restored.translation?.apiKey)
        assertEquals("explore", restored.recommendation?.explorationLevel)
        assertEquals(ReserveStatsMode.BURST.key, restored.recommendation?.reserveStatsMode)
        assertEquals(1, restored.recommendation?.customTags?.size)
        assertEquals("dragon", restored.recommendation?.customTags?.first()?.tag)
        assertEquals(3.5f, restored.recommendation?.customTags?.first()?.weight)
        assertEquals(1, restored.searchPresets?.size)
        assertEquals("great shading", restored.userNotes?.get("artist_one"))
    }

    @Test
    fun roundTripWithSecretsFlagsContainsSecrets() {
        val backup = SettingsBackup(
            translation = TranslationSettingsBackup(
                enabled = true,
                provider = "openai",
                apiKey = "sk-test-token"
            )
        )
        val parsed = SettingsBackup.decodeJson(backup.encodeJson()) as SettingsBackupParseResult.Success
        assertTrue(parsed.backup.containsTranslationSecrets())
        assertEquals("sk-test-token", parsed.backup.translation?.apiKey)
    }

    @Test
    fun ignoresUnknownKeysAndSanitizesOutOfRangeValues() {
        val raw = """
            {
              "schemaVersion": 1,
              "app": "FurFlix",
              "futureField": "ignored",
              "appLocale": "zh_CN",
              "appearance": {
                "themeId": 999,
                "textScale": 99.0,
                "liquidGlass": { "enabled": true, "refraction": 42.0 }
              },
              "browsing": {
                "defaultTab": -5,
                "gridColumns": 99,
                "detailLayout": "weird",
                "detailSplitPercent": 20,
                "galleryPreloadPageCount": 500
              },
              "downloads": {
                "downloadFolder": "../../etc/passwd",
                "downloadMethod": "unknown",
                "downloadFilenameTemplate": "   "
              },
              "behavior": {
                "logLevelName": "INVALID"
              },
              "recommendation": {
                "explorationLevel": "nope",
                "reserveStatsMode": "invalid_mode",
                "customTags": [
                  { "tag": "  Wolf ", "weight": 99.0 },
                  { "tag": "   ", "weight": 2.0 }
                ]
              }
            }
        """.trimIndent()

        val result = SettingsBackup.decodeJson(raw) as SettingsBackupParseResult.Success
        val b = result.backup
        assertEquals("zh-CN", b.appLocale)
        assertEquals(0, b.appearance?.themeId)
        assertEquals(1.8f, b.appearance?.textScale)
        assertEquals(LiquidGlassConfig.MAX_OPTICAL, b.appearance?.liquidGlass?.refraction)
        assertEquals(0, b.browsing?.defaultTab)
        assertEquals(5, b.browsing?.gridColumns)
        assertEquals("auto", b.browsing?.detailLayout)
        assertEquals(50, b.browsing?.detailSplitPercent)
        assertEquals(GalleryPaginationLogic.MAX_PRELOAD_PAGES, b.browsing?.galleryPreloadPageCount)
        assertEquals("", b.downloads?.downloadFolder)
        assertEquals("copy", b.downloads?.downloadMethod)
        assertEquals("{title}_{id}", b.downloads?.downloadFilenameTemplate)
        assertEquals("INFO", b.behavior?.logLevelName)
        assertEquals(ExplorationLevel.BALANCED.key, b.recommendation?.explorationLevel)
        assertEquals(ReserveStatsMode.RESERVE.key, b.recommendation?.reserveStatsMode)
        assertEquals(1, b.recommendation?.customTags?.size)
        assertEquals("wolf", b.recommendation?.customTags?.first()?.tag)
        assertEquals(CustomTagPreference.MAX_WEIGHT, b.recommendation?.customTags?.first()?.weight)
    }

    @Test
    fun rejectsMalformedWrongAppAndUnsupportedVersions() {
        assertEquals(SettingsBackupParseResult.InvalidFormat, SettingsBackup.decodeJson("not json"))
        assertEquals(SettingsBackupParseResult.InvalidFormat, SettingsBackup.decodeJson("{}"))
        assertEquals(
            SettingsBackupParseResult.InvalidFormat,
            SettingsBackup.decodeJson("""{"schemaVersion":1,"app":"OtherApp","appLocale":"en"}""")
        )
        assertEquals(
            SettingsBackupParseResult.UnsupportedVersion(99),
            SettingsBackup.decodeJson("""{"schemaVersion":99,"app":"FurFlix","appLocale":"en"}""")
        )
    }

    @Test
    fun normalizesLegacyDownloadsFolder() {
        assertEquals("Download/FurFlix", SettingsBackup.sanitizeDownloadFolder("Downloads\\FurFlix/"))
        assertEquals("DCIM/Art", SettingsBackup.sanitizeDownloadFolder("dcim/Art"))
        assertEquals("", SettingsBackup.sanitizeDownloadFolder("Movies/Bad"))
    }
}
