package com.furay.app.data.model

import com.furay.app.data.local.CollectedFavoritesRecord
import com.furay.app.player.CustomPlaylistStore
import com.furay.app.player.StoredPlaylist
import com.furay.app.player.StoredPlaylistItem
import com.furay.app.ui.glass.LiquidGlassConfig
import com.furay.app.ui.theme.ThemeConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Portable JSON backup schema for user-customized Furay settings & curated collections.
 *
 * Intentionally excludes session cookies, usernames, caches, scroll history,
 * recent searches, and launcher icon aliases. Translation API keys are omitted
 * by default unless explicitly opted in during export.
 */
@Serializable
data class SettingsBackup(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val app: String = APP_ID,
    val exportedAt: String = "",
    val appLocale: String? = null,
    val appearance: AppearanceSettingsBackup? = null,
    val browsing: BrowsingSettingsBackup? = null,
    val image: ImageSettingsBackup? = null,
    val downloads: DownloadSettingsBackup? = null,
    val filters: FilterSettingsBackup? = null,
    val behavior: BehaviorSettingsBackup? = null,
    val translation: TranslationSettingsBackup? = null,
    val recommendation: RecommendationSettingsBackup? = null,
    val searchPresets: List<SearchPreset>? = null,
    val userNotes: Map<String, String>? = null,
    val collectedFavorites: List<CollectedFavoritesRecord>? = null,
    val playlists: List<StoredPlaylist>? = null
) {
    /** Count of populated top-level sections present in this backup. */
    fun populatedSectionCount(): Int {
        var count = 0
        if (appLocale != null) count++
        if (appearance != null) count++
        if (browsing != null) count++
        if (image != null) count++
        if (downloads != null) count++
        if (filters != null) count++
        if (behavior != null) count++
        if (translation != null) count++
        if (recommendation != null) count++
        if (searchPresets != null) count++
        if (userNotes != null) count++
        if (collectedFavorites != null) count++
        if (playlists != null) count++
        return count
    }

    /** True when the backup carries at least one non-blank translation API key. */
    fun containsTranslationSecrets(): Boolean {
        val t = translation ?: return false
        return !t.azureKey.isNullOrBlank() ||
            !t.apiKey.isNullOrBlank() ||
            !t.docAzureKey.isNullOrBlank() ||
            !t.docApiKey.isNullOrBlank()
    }

    /** Sanitizes and clamps all fields so malformed or out-of-range JSON cannot break app state. */
    fun normalized(): SettingsBackup = copy(
        schemaVersion = CURRENT_SCHEMA_VERSION,
        app = APP_ID,
        exportedAt = exportedAt.trim().take(64),
        appLocale = appLocale?.let { sanitizeLocale(it) },
        appearance = appearance?.normalized(),
        browsing = browsing?.normalized(),
        image = image?.normalized(),
        downloads = downloads?.normalized(),
        filters = filters?.normalized(),
        behavior = behavior?.normalized(),
        translation = translation?.normalized(),
        recommendation = recommendation?.normalized(),
        searchPresets = searchPresets?.mapNotNull { preset ->
            val name = preset.name.trim()
            val query = preset.query.trim()
            if (name.isEmpty() && query.isEmpty()) null
            else SearchPreset(
                name = name.ifEmpty { query }.take(80),
                query = query.take(256),
                filters = preset.filters.normalized()
            )
        }?.take(MAX_SEARCH_PRESETS),
        userNotes = userNotes?.entries
            ?.mapNotNull { (k, v) ->
                val cleanKey = k.trim().lowercase()
                val cleanVal = v.trim()
                if (cleanKey.isEmpty() || cleanVal.isEmpty()) null
                else cleanKey.take(80) to cleanVal.take(1000)
            }
            ?.take(MAX_USER_NOTES)
            ?.toMap(),
        collectedFavorites = collectedFavorites?.let { list ->
            val seen = HashSet<String>()
            list.mapNotNull { rec ->
                val u = rec.username.trim()
                val key = u.lowercase()
                if (u.isEmpty() || !seen.add(key)) null
                else CollectedFavoritesRecord(
                    username = u.take(80),
                    displayName = rec.displayName.trim().take(120),
                    avatarUrl = rec.avatarUrl.trim().take(512),
                    collectedAt = rec.collectedAt.coerceAtLeast(0L)
                )
            }.take(MAX_COLLECTED_FAVORITES)
        },
        playlists = playlists?.let { lists ->
            lists.mapNotNull { pl ->
                val cleanId = pl.id.trim().take(64)
                if (cleanId.isEmpty()) return@mapNotNull null
                val cleanName = if (cleanId == CustomPlaylistStore.BUILT_IN_FAVORITES) "" else pl.name.trim().take(80)
                val seenPostIds = HashSet<String>()
                val cleanItems = pl.items.mapNotNull { item ->
                    val pid = item.postId.trim().take(32)
                    if (pid.isEmpty() || !seenPostIds.add(pid)) null
                    else StoredPlaylistItem(
                        postId = pid,
                        title = item.title.trim().take(200),
                        artist = item.artist.trim().take(120),
                        coverUrl = item.coverUrl?.trim()?.take(512)?.ifEmpty { null },
                        url = item.url?.trim()?.take(512)?.ifEmpty { null },
                        artistUsername = item.artistUsername.trim().take(80)
                    )
                }.take(MAX_PLAYLIST_ITEMS)
                StoredPlaylist(id = cleanId, name = cleanName, items = cleanItems)
            }.distinctBy { it.id }.take(MAX_PLAYLISTS)
        }
    )

    fun encodeJson(pretty: Boolean = true): String {
        val codec = if (pretty) prettyJson else compactJson
        return codec.encodeToString(serializer(), normalized())
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val APP_ID = "Furay"
        private val LEGACY_APP_IDS = setOf("FurFlix")
        const val MAX_BACKUP_BYTES = 4 * 1024 * 1024
        private const val MAX_SEARCH_PRESETS = 100
        private const val MAX_USER_NOTES = 2000
        private const val MAX_COLLECTED_FAVORITES = 200
        private const val MAX_PLAYLISTS = 100
        private const val MAX_PLAYLIST_ITEMS = 500

        val SUPPORTED_LOCALES = setOf("", "en", "ru", "uk", "zh-CN")

        private val prettyJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            prettyPrint = true
        }

        private val compactJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            prettyPrint = false
        }

        fun decodeJson(raw: String): SettingsBackupParseResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
                return SettingsBackupParseResult.InvalidFormat
            }
            val parsed = try {
                compactJson.decodeFromString(serializer(), trimmed)
            } catch (_: Exception) {
                return SettingsBackupParseResult.InvalidFormat
            }
            val validAppId = parsed.app.equals(APP_ID, ignoreCase = true) ||
                LEGACY_APP_IDS.any { parsed.app.equals(it, ignoreCase = true) }
            if (!validAppId) {
                return SettingsBackupParseResult.InvalidFormat
            }
            if (parsed.schemaVersion <= 0) {
                return SettingsBackupParseResult.InvalidFormat
            }
            if (parsed.schemaVersion > CURRENT_SCHEMA_VERSION) {
                return SettingsBackupParseResult.UnsupportedVersion(parsed.schemaVersion)
            }
            val clean = parsed.normalized()
            val sections = clean.populatedSectionCount()
            if (sections == 0) {
                return SettingsBackupParseResult.InvalidFormat
            }
            return SettingsBackupParseResult.Success(clean, sections)
        }

        internal fun sanitizeLocale(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return when (trimmed.lowercase()) {
                "en" -> "en"
                "ru" -> "ru"
                "uk" -> "uk"
                "zh", "zh-cn", "zh_cn" -> "zh-CN"
                else -> ""
            }
        }

        internal fun sanitizeFloat(value: Float, min: Float, max: Float, fallback: Float): Float =
            if (value.isFinite()) value.coerceIn(min, max) else fallback

        internal fun sanitizeDownloadFolder(raw: String): String {
            val normalized = raw.trim().replace('\\', '/').trim('/')
            if (normalized.isEmpty()) return ""
            val segments = normalized.split('/').filter { it.isNotBlank() }
            if (segments.isEmpty() || segments.any { it == "." || it == ".." }) return ""
            val base = when (segments.first().lowercase()) {
                "pictures" -> "Pictures"
                "download", "downloads" -> "Download"
                "dcim" -> "DCIM"
                else -> return ""
            }
            val rest = segments.drop(1).mapNotNull { seg ->
                val cleaned = seg.replace(Regex("[<>:\"|?*\\u0000-\\u001F]"), "").trim()
                cleaned.takeIf { it.isNotEmpty() && it != "." && it != ".." }
            }
            return if (rest.isEmpty()) base else "$base/${rest.joinToString("/")}"
        }
    }
}

sealed interface SettingsBackupParseResult {
    data class Success(val backup: SettingsBackup, val sectionCount: Int) : SettingsBackupParseResult
    data object InvalidFormat : SettingsBackupParseResult
    data class UnsupportedVersion(val version: Int) : SettingsBackupParseResult
}

@Serializable
data class AppearanceSettingsBackup(
    val themeId: Int = 0,
    val textScale: Float = 1.0f,
    val liquidGlass: LiquidGlassConfig = LiquidGlassConfig(),
    val themeConfig: ThemeConfig = ThemeConfig(),
    val splashBannerRefresh: Boolean = true,
    val splashBannerLandscapeTop: Boolean = true,
    val splashBannerPortraitRight: Boolean = false
) {
    fun normalized(): AppearanceSettingsBackup = copy(
        themeId = if (themeId in VALID_THEME_IDS) themeId else 0,
        textScale = SettingsBackup.sanitizeFloat(textScale, 0.7f, 1.8f, 1.0f),
        liquidGlass = liquidGlass.normalized(),
        themeConfig = themeConfig.forBackup()
    )

    companion object {
        private val VALID_THEME_IDS = setOf(0, 1, 2, 3, 4, 5, 6, 7)
    }
}

@Serializable
data class BrowsingSettingsBackup(
    val defaultTab: Int = 0,
    val viewMode: String = GalleryViewMode.GRID.name,
    val downloadsViewMode: String = GalleryViewMode.GRID.name,
    val searchViewMode: String = SearchResultView.MASONRY.id,
    val gridColumns: Int = 2,
    val cardTitles: Boolean = true,
    val hideBarsOnScroll: Boolean = true,
    val hideBottomBarLabels: Boolean = false,
    val autoAppendNextPage: Boolean = false,
    val rememberTimelinePosition: Boolean = true,
    val detailLayout: String = "auto",
    val detailSplitPercent: Int = 65,
    val watchlistBannerSource: String = "banner",
    val watchlistBannerBlurDp: Float = 0f,
    val watchlistSortMode: String = "default",
    val galleryPreloadPageCount: Int = GalleryPaginationLogic.DEFAULT_PRELOAD_PAGES,
    val galleryPagerCollapsed: Boolean = false,
    val galleryPagerOffsetXDp: Float = -12f,
    val galleryPagerOffsetYDp: Float = 68f,
    val galleryStyle: GalleryStyleConfig = GalleryStyleConfig()
) {
    fun normalized(): BrowsingSettingsBackup = copy(
        defaultTab = defaultTab.coerceIn(0, 3),
        viewMode = GalleryViewMode.fromId(viewMode).name,
        downloadsViewMode = GalleryViewMode.fromId(downloadsViewMode).name,
        searchViewMode = SearchResultView.fromId(searchViewMode).id,
        gridColumns = if (gridColumns == 0) 0 else gridColumns.coerceIn(2, 5),
        detailLayout = when (detailLayout) {
            "single", "dual", "auto" -> detailLayout
            else -> "auto"
        },
        detailSplitPercent = detailSplitPercent.coerceIn(50, 75),
        watchlistBannerSource = if (watchlistBannerSource == "latest_thumb") "latest_thumb" else "banner",
        watchlistBannerBlurDp = SettingsBackup.sanitizeFloat(watchlistBannerBlurDp, 0f, 20f, 0f),
        watchlistSortMode = when (watchlistSortMode) {
            "default", "alpha_asc", "alpha_desc", "recent_viewed", "latest_updated" -> watchlistSortMode
            else -> "default"
        },
        galleryPreloadPageCount = GalleryPaginationLogic.clampPreloadPageCount(galleryPreloadPageCount),
        galleryPagerOffsetXDp = SettingsBackup.sanitizeFloat(galleryPagerOffsetXDp, -1000f, 1000f, -12f),
        galleryPagerOffsetYDp = SettingsBackup.sanitizeFloat(galleryPagerOffsetYDp, -1000f, 1000f, 68f),
        galleryStyle = galleryStyle.normalized()
    )
}

@Serializable
data class ImageSettingsBackup(
    val thumbnailQuality: Int = 0,
    val detailImageQuality: Int = 0,
    val imageInterpolation: Int = 0,
    val imageFidelity: Boolean = false,
    val imageFidelityThumbnails: Boolean = false,
    val imageCacheLimitBytes: Long = -1L
) {
    fun normalized(): ImageSettingsBackup = copy(
        thumbnailQuality = when (thumbnailQuality) {
            0, 200, 300, 400, 600 -> thumbnailQuality
            1 -> 300
            2 -> 600
            320 -> 300
            else -> 0
        },
        detailImageQuality = when (detailImageQuality) {
            -1, 0, 1080, 1440, 2160 -> detailImageQuality
            else -> 0
        },
        imageInterpolation = imageInterpolation.coerceIn(0, 3),
        imageCacheLimitBytes = if (imageCacheLimitBytes == -1L || imageCacheLimitBytes in VALID_CACHE_LIMITS) {
            imageCacheLimitBytes
        } else {
            -1L
        }
    )

    companion object {
        private val VALID_CACHE_LIMITS = setOf(
            512L * 1024 * 1024,
            1024L * 1024 * 1024,
            2L * 1024 * 1024 * 1024,
            4L * 1024 * 1024 * 1024,
            8L * 1024 * 1024 * 1024
        )
    }
}

@Serializable
data class DownloadSettingsBackup(
    val downloadFolder: String = "",
    val downloadMethod: String = "copy",
    val downloadFilenameTemplate: String = "{title}_{id}",
    val downloadWriteMetadata: Boolean = true,
    val downloadOpenTarget: String = "system",
    val favoriteDownloadAll: Boolean = false
) {
    fun normalized(): DownloadSettingsBackup = copy(
        downloadFolder = SettingsBackup.sanitizeDownloadFolder(downloadFolder),
        downloadMethod = if (downloadMethod == "original") "original" else "copy",
        downloadFilenameTemplate = downloadFilenameTemplate.trim().take(200).ifEmpty { "{title}_{id}" },
        downloadOpenTarget = if (downloadOpenTarget == "inapp") "inapp" else "system"
    )
}

@Serializable
data class FilterSettingsBackup(
    val nsfwEnabled: Boolean = true,
    val mutedWords: List<String> = emptyList(),
    val blockedArtists: List<String> = emptyList()
) {
    fun normalized(): FilterSettingsBackup = copy(
        mutedWords = mutedWords.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(500),
        blockedArtists = blockedArtists.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(500)
    )
}

@Serializable
data class BehaviorSettingsBackup(
    val personalizedRecommendations: Boolean = true,
    val clipboardLinkEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val logLevelName: String = "INFO"
) {
    fun normalized(): BehaviorSettingsBackup = copy(
        logLevelName = if (logLevelName.uppercase() in VALID_LOG_LEVELS) logLevelName.uppercase() else "INFO"
    )

    companion object {
        private val VALID_LOG_LEVELS = setOf("DEBUG", "INFO", "WARNING", "ERROR", "OFF")
    }
}

@Serializable
data class TranslationSettingsBackup(
    val enabled: Boolean = false,
    val titleAuto: Boolean = false,
    val descriptionAuto: Boolean = false,
    val commentAuto: Boolean = false,
    val profileAuto: Boolean = false,
    val journalAuto: Boolean = false,
    val tagsAuto: Boolean = true,
    val displayModes: Map<String, String> = emptyMap(),
    val showProviderLabel: Boolean = true,
    val storyGranularity: String = "paragraph",
    val targetLanguage: String = "zh-CN",
    val provider: String = "edge",
    val baseUrl: String = "https://api.openai.com/v1",
    val model: String = "gpt-4o-mini",
    val systemPrompt: String = "",
    val userPrompt: String = "",
    val maxConcurrency: Int = 1,
    val requestIntervalMs: Int = 0,
    val timeoutSeconds: Int = 30,
    val retryCount: Int = 2,
    val maxTextLength: Int = 1200,
    val maxParagraphs: Int = 0,
    val cacheLimit: Int = 500,
    val docOverride: Boolean = false,
    val docProvider: String = "edge",
    val docTargetLanguage: String = "",
    val docBaseUrl: String = "",
    val docModel: String = "",
    // Nullable secret fields: omitted (null) unless user explicitly opted in during export.
    // On import, null leaves existing local API keys untouched.
    val azureKey: String? = null,
    val apiKey: String? = null,
    val docAzureKey: String? = null,
    val docApiKey: String? = null
) {
    fun normalized(): TranslationSettingsBackup = copy(
        displayModes = displayModes.entries
            .mapNotNull { (k, v) ->
                if (k in VALID_CATEGORIES && v in VALID_DISPLAY_MODES && v != "bilingual") k to v else null
            }
            .toMap(),
        storyGranularity = if (storyGranularity == "sentence") "sentence" else "paragraph",
        targetLanguage = targetLanguage.trim().take(24).ifEmpty { "zh-CN" },
        provider = if (provider in VALID_PROVIDERS) provider else "edge",
        baseUrl = baseUrl.trim().take(512).ifEmpty { "https://api.openai.com/v1" },
        model = model.trim().take(128).ifEmpty { "gpt-4o-mini" },
        systemPrompt = systemPrompt.take(4000),
        userPrompt = userPrompt.take(4000),
        maxConcurrency = maxConcurrency.coerceIn(1, 8),
        requestIntervalMs = requestIntervalMs.coerceIn(0, 60_000),
        timeoutSeconds = timeoutSeconds.coerceIn(5, 120),
        retryCount = retryCount.coerceIn(0, 5),
        maxTextLength = maxTextLength.coerceIn(200, 20_000),
        maxParagraphs = maxParagraphs.coerceIn(0, 1000),
        cacheLimit = cacheLimit.coerceIn(50, 10_000),
        docProvider = if (docProvider in VALID_PROVIDERS) docProvider else "edge",
        docTargetLanguage = docTargetLanguage.trim().take(24),
        docBaseUrl = docBaseUrl.trim().take(512),
        docModel = docModel.trim().take(128),
        azureKey = azureKey?.trim()?.take(512),
        apiKey = apiKey?.trim()?.take(512),
        docAzureKey = docAzureKey?.trim()?.take(512),
        docApiKey = docApiKey?.trim()?.take(512)
    )

    companion object {
        private val VALID_PROVIDERS = setOf("google", "chrome", "edge", "azure", "openai")
        private val VALID_CATEGORIES = setOf("description", "title", "tag", "comment", "userProfile", "journal")
        private val VALID_DISPLAY_MODES = setOf("bilingual", "translationOnly")
    }
}

@Serializable
data class RecommendationSettingsBackup(
    val explorationLevel: String = ExplorationLevel.BALANCED.key,
    val reserveStatsMode: String = ReserveStatsMode.RESERVE.key,
    val customTags: List<CustomTagPreference> = emptyList(),
    val suppressedTags: List<String>? = null,
    val suppressedArtists: List<String>? = null,
    val ignoredBounceTags: List<String>? = null,
    val ignoredBounceArtists: List<String>? = null
) {
    fun normalized(): RecommendationSettingsBackup = copy(
        explorationLevel = ExplorationLevel.fromKey(explorationLevel).key,
        reserveStatsMode = ReserveStatsMode.fromKey(reserveStatsMode).key,
        customTags = customTags.mapNotNull { pref ->
            val clean = LocalRecommendationEngine.normalizeTag(pref.tag)
            if (clean.isEmpty()) null else CustomTagPreference(clean, pref.normalizedWeight(), pref.addedAtMs)
        }.distinctBy { it.tag }.take(CustomTagPreference.MAX_CUSTOM_TAGS),
        suppressedTags = suppressedTags?.mapNotNull {
            LocalRecommendationEngine.normalizeTag(it).takeIf { t -> t.isNotEmpty() }
        }?.distinct()?.take(500),
        suppressedArtists = suppressedArtists?.mapNotNull {
            LocalRecommendationEngine.canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() }
        }?.distinct()?.take(500),
        ignoredBounceTags = ignoredBounceTags?.mapNotNull {
            LocalRecommendationEngine.normalizeTag(it).takeIf { t -> t.isNotEmpty() }
        }?.distinct()?.take(500),
        ignoredBounceArtists = ignoredBounceArtists?.mapNotNull {
            LocalRecommendationEngine.canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() }
        }?.distinct()?.take(500)
    )
}
