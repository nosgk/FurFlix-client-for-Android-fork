package com.furay.app.data.model

import com.furay.app.ui.glass.LiquidGlassConfig
import com.furay.app.ui.glass.LiquidGlassTint
import com.furay.app.ui.theme.ThemeAccentSource
import com.furay.app.ui.theme.ThemeColorSpec
import com.furay.app.ui.theme.ThemeConfig
import com.furay.app.ui.theme.ThemePaletteStyle
import com.furay.app.ui.theme.WallpaperMode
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
                watchlistSortMode = "recent_viewed",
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
                downloadFolder = "Pictures/Furay",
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
                logLevelName = "DEBUG"
            ),
            translation = TranslationSettingsBackup(
                enabled = true,
                provider = "openai",
                model = "gpt-4o-mini",
                displayModes = mapOf("description" to "translationOnly"),
                showProviderLabel = false,
                apiKey = null
            ),
            recommendation = RecommendationSettingsBackup(
                explorationLevel = "explore",
                reserveStatsMode = ReserveStatsMode.BURST.key,
                customTags = listOf(CustomTagPreference(tag = "Dragon", weight = 3.5f)),
                suppressedTags = listOf("Sketch"),
                suppressedArtists = listOf("Artist_Two"),
                ignoredBounceTags = listOf("Wolf"),
                ignoredBounceArtists = listOf("FastArtist")
            ),
            searchPresets = listOf(SearchPreset(name = "Foxes", query = "fox")),
            userNotes = mapOf("artist_one" to "great shading"),
            collectedFavorites = listOf(
                com.furay.app.data.local.CollectedFavoritesRecord(
                    username = "favfriend",
                    displayName = "Fav Friend",
                    avatarUrl = "https://a.furaffinity.net/favfriend.gif",
                    collectedAt = 1_774_900_000_000L
                )
            ),
            playlists = listOf(
                com.furay.app.player.StoredPlaylist(
                    id = com.furay.app.player.CustomPlaylistStore.BUILT_IN_FAVORITES,
                    name = "",
                    items = listOf(
                        com.furay.app.player.StoredPlaylistItem(
                            postId = "60330661",
                            title = "Night Theme",
                            artist = "Composer"
                        )
                    )
                )
            )
        )

        val encoded = original.encodeJson(pretty = true)
        val parsed = SettingsBackup.decodeJson(encoded)
        assertTrue(parsed is SettingsBackupParseResult.Success)
        val restored = (parsed as SettingsBackupParseResult.Success).backup

        assertEquals(13, parsed.sectionCount)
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
        assertEquals("recent_viewed", restored.browsing?.watchlistSortMode)
        assertEquals(600, restored.image?.thumbnailQuality)
        assertEquals("Pictures/Furay", restored.downloads?.downloadFolder)
        assertEquals(listOf("spoiler", "ai"), restored.filters?.mutedWords)
        assertEquals("DEBUG", restored.behavior?.logLevelName)
        assertEquals(false, restored.behavior?.predictiveBackEnabled)
        assertNull(restored.translation?.apiKey)
        assertEquals(false, restored.translation?.showProviderLabel)
        assertEquals("explore", restored.recommendation?.explorationLevel)
        assertEquals(ReserveStatsMode.BURST.key, restored.recommendation?.reserveStatsMode)
        assertEquals(1, restored.recommendation?.customTags?.size)
        assertEquals("dragon", restored.recommendation?.customTags?.first()?.tag)
        assertEquals(3.5f, restored.recommendation?.customTags?.first()?.weight)
        assertEquals(listOf("sketch"), restored.recommendation?.suppressedTags)
        assertEquals(listOf("artisttwo"), restored.recommendation?.suppressedArtists)
        assertEquals(listOf("wolf"), restored.recommendation?.ignoredBounceTags)
        assertEquals(listOf("fastartist"), restored.recommendation?.ignoredBounceArtists)
        assertEquals(1, restored.searchPresets?.size)
        assertEquals("great shading", restored.userNotes?.get("artist_one"))
        assertEquals(1, restored.collectedFavorites?.size)
        assertEquals("favfriend", restored.collectedFavorites?.first()?.username)
        assertEquals(1, restored.playlists?.size)
        assertEquals("60330661", restored.playlists?.first()?.items?.first()?.postId)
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
              "app": "Furay",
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
                "edgeSwipeBackEnabled": true,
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
            SettingsBackup.decodeJson("""{"schemaVersion":99,"app":"Furay","appLocale":"en"}""")
        )
    }

    @Test
    fun normalizesLegacyDownloadsFolder() {
        assertEquals("Download/Furay", SettingsBackup.sanitizeDownloadFolder("Downloads\\Furay/"))
        assertEquals("DCIM/Art", SettingsBackup.sanitizeDownloadFolder("dcim/Art"))
        assertEquals("", SettingsBackup.sanitizeDownloadFolder("Movies/Bad"))
    }

    @Test
    fun importsMinimalLegacyJsonSettingsBackupCleanlyAfterV3DbUpgrade() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "app": "Furay",
              "exportedAt": "2025-11-01T08:00:00Z",
              "appLocale": "zh-CN",
              "appearance": {
                "themeId": 2,
                "textScale": 1.1
              },
              "browsing": {
                "viewMode": "MASONRY",
                "gridColumns": 3,
                "galleryStyle": {
                  "style": "TWITTER",
                  "scope": "GLOBAL"
                }
              },
              "filters": {
                "nsfwEnabled": true,
                "mutedWords": ["ai_art"]
              },
              "recommendation": {
                "explorationLevel": "balanced",
                "customTags": [{ "tag": "dragon", "weight": 2.0 }]
              }
            }
        """.trimIndent()
        val parsed = SettingsBackup.decodeJson(legacyJson)
        assertTrue(parsed is SettingsBackupParseResult.Success)
        val backup = (parsed as SettingsBackupParseResult.Success).backup
        assertEquals("zh-CN", backup.appLocale)
        assertEquals(2, backup.appearance?.themeId)
        assertEquals(GalleryPresentationStyle.TWITTER, backup.browsing?.galleryStyle?.style)
        assertEquals(
            GalleryStyleConfig.DEFAULT_TWITTER_HORIZONTAL_PADDING_DP,
            backup.browsing?.galleryStyle?.twitterHorizontalPaddingDp
        )
        assertEquals(listOf("ai_art"), backup.filters?.mutedWords)
        assertEquals("dragon", backup.recommendation?.customTags?.first()?.tag)
        assertNull(backup.collectedFavorites)
        assertNull(backup.playlists)
    }

    @Test
    fun acceptsLegacyFurFlixAppIdForSmoothRenameMigration() {
        val legacyFurFlixJson = """
            {
              "schemaVersion": 1,
              "app": "FurFlix",
              "appLocale": "zh-CN",
              "appearance": { "themeId": 3 }
            }
        """.trimIndent()
        val parsed = SettingsBackup.decodeJson(legacyFurFlixJson)
        assertTrue(parsed is SettingsBackupParseResult.Success)
        val backup = (parsed as SettingsBackupParseResult.Success).backup
        assertEquals("zh-CN", backup.appLocale)
        assertEquals(3, backup.appearance?.themeId)
    }
}
