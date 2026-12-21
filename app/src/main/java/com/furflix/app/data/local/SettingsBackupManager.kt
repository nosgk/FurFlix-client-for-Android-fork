package com.furflix.app.data.local

import android.content.Context
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.RecommendationSettingsBackup
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.model.SettingsBackup
import com.furflix.app.data.model.SettingsBackupParseResult
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.translate.data.TranslationSettings
import com.furflix.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

sealed interface SettingsReadResult {
    data class Parsed(val backup: SettingsBackup, val sectionCount: Int) : SettingsReadResult
    data object InvalidFormat : SettingsReadResult
    data class UnsupportedVersion(val version: Int) : SettingsReadResult
    data object TooLarge : SettingsReadResult
    data object IoError : SettingsReadResult
}

/**
 * Coordinates JSON settings export/import across FurFlix's local preference stores
 * (`furflix_prefs`, `translate_prefs`, `RecommendationSignalStore`, and app locale).
 */
object SettingsBackupManager {

    private val fileNameFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    fun defaultExportFilename(): String {
        val stamp = runCatching { OffsetDateTime.now().format(fileNameFormatter) }.getOrDefault("backup")
        return "furflix-settings-$stamp.json"
    }

    suspend fun buildBackup(
        context: Context,
        includeTranslationSecrets: Boolean = false
    ): SettingsBackup = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val repository = FurRepository.getInstance(appContext)
        val translationSettings = TranslationSettings.getInstance(appContext)
        val recommendationStore = RecommendationSignalStore.getInstance(appContext)

        val base = repository.exportSettingsBackupParts()
        val translation = translationSettings.exportBackup(includeSecrets = includeTranslationSecrets)
        val recState = runCatching { recommendationStore.snapshotState() }.getOrNull()
        val collectedFavs = runCatching { CollectedFavoritesStore.getInstance(appContext).snapshot() }.getOrNull()
        val playlists = runCatching {
            com.furflix.app.player.CustomPlaylistStore.getInstance(appContext).current()
        }.getOrNull()
        val localeTag = currentLocaleTag()
        val exportedAt = runCatching {
            OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        }.getOrDefault("")

        base.copy(
            exportedAt = exportedAt,
            appLocale = localeTag,
            translation = translation,
            recommendation = RecommendationSettingsBackup(
                explorationLevel = recState?.explorationLevel ?: ExplorationLevel.BALANCED.key,
                reserveStatsMode = recState?.reserveStatsMode ?: ReserveStatsMode.RESERVE.key,
                customTags = recState?.customTags.orEmpty(),
                suppressedTags = recState?.suppressedTags.orEmpty(),
                suppressedArtists = recState?.suppressedArtists.orEmpty(),
                ignoredBounceTags = recState?.ignoredBounceTags.orEmpty(),
                ignoredBounceArtists = recState?.ignoredBounceArtists.orEmpty()
            ),
            collectedFavorites = collectedFavs,
            playlists = playlists
        ).normalized()
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        includeTranslationSecrets: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val backup = buildBackup(context, includeTranslationSecrets)
            val payload = backup.encodeJson(pretty = true)
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IllegalStateException("Unable to open output stream")
            out.use { stream ->
                stream.write(payload.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            AppLog.info("SettingsBackup", "Exported settings JSON (${backup.populatedSectionCount()} sections)")
        }.onFailure { err ->
            AppLog.warning("SettingsBackup", "Settings export failed: ${err.javaClass.simpleName}")
        }
    }

    suspend fun readFromUri(context: Context, uri: Uri): SettingsReadResult = withContext(Dispatchers.IO) {
        val raw = try {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext SettingsReadResult.IoError
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > SettingsBackup.MAX_BACKUP_BYTES) {
                        return@withContext SettingsReadResult.TooLarge
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (err: Exception) {
            AppLog.warning("SettingsBackup", "Failed to read settings backup: ${err.javaClass.simpleName}")
            return@withContext SettingsReadResult.IoError
        }

        when (val parsed = SettingsBackup.decodeJson(raw)) {
            is SettingsBackupParseResult.Success ->
                SettingsReadResult.Parsed(parsed.backup, parsed.sectionCount)
            SettingsBackupParseResult.InvalidFormat ->
                SettingsReadResult.InvalidFormat
            is SettingsBackupParseResult.UnsupportedVersion ->
                SettingsReadResult.UnsupportedVersion(parsed.version)
        }
    }

    /**
     * Applies a validated [SettingsBackup]. Returns the locale tag to apply on the main thread
     * if [SettingsBackup.appLocale] differs from the current locale, or `null` if unchanged.
     */
    suspend fun applyBackup(context: Context, backup: SettingsBackup): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = backup.normalized()
            val appContext = context.applicationContext
            val repository = FurRepository.getInstance(appContext)
            repository.importSettingsBackupParts(clean)

            clean.behavior?.let { beh ->
                val level = runCatching { AppLog.Level.valueOf(beh.logLevelName) }
                    .getOrDefault(AppLog.Level.INFO)
                AppLog.setLevel(level)
            }

            clean.image?.let { img ->
                ImageLoaderFactory.diskCacheLimitBytes = img.imageCacheLimitBytes
            }

            clean.translation?.let { tr ->
                TranslationSettings.getInstance(appContext).importBackup(tr)
            }

            clean.recommendation?.let { rec ->
                val recStore = RecommendationSignalStore.getInstance(appContext)
                recStore.applyBackupRules(
                    explorationLevel = ExplorationLevel.fromKey(rec.explorationLevel),
                    reserveStatsMode = ReserveStatsMode.fromKey(rec.reserveStatsMode),
                    customTags = rec.customTags,
                    suppressedTags = rec.suppressedTags,
                    suppressedArtists = rec.suppressedArtists,
                    ignoredBounceTags = rec.ignoredBounceTags,
                    ignoredBounceArtists = rec.ignoredBounceArtists
                )
            }

            clean.collectedFavorites?.let { favs ->
                CollectedFavoritesStore.getInstance(appContext).replaceAll(favs)
            }

            clean.playlists?.let { lists ->
                com.furflix.app.player.CustomPlaylistStore.getInstance(appContext).replaceAll(lists)
            }

            AppLog.info("SettingsBackup", "Imported settings JSON (${clean.populatedSectionCount()} sections)")

            val targetLocale = clean.appLocale
            if (targetLocale != null && targetLocale != currentLocaleTag()) targetLocale else null
        }.onFailure { err ->
            AppLog.warning("SettingsBackup", "Settings import apply failed: ${err.javaClass.simpleName}")
        }
    }

    /** Must be called on the main thread (may recreate the Activity when locale changes). */
    fun applyLocaleOnMain(localeTag: String) {
        val locales = if (localeTag.isEmpty()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(localeTag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    private fun currentLocaleTag(): String {
        val code = AppCompatDelegate.getApplicationLocales()[0]?.language ?: return ""
        return when (code) {
            "zh" -> "zh-CN"
            "en", "ru", "uk" -> code
            else -> ""
        }
    }
}
