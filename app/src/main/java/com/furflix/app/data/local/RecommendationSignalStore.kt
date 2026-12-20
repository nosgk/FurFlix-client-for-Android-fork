package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.CustomTagPreference
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.LocalRecommendationEngine
import com.furflix.app.data.model.RecommendationRecordOps
import com.furflix.app.data.model.RecommendationSeed
import com.furflix.app.data.model.RecommendationSignalSource
import com.furflix.app.data.model.RecommendationStoreState
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.model.Submission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persistent on-device store for recommendation interaction signals, dwell/bounce records,
 * viewport impression fatigue, reversible tag/artist suppressions, and exploration level.
 *
 * Stored in its own JSON file under `filesDir` (atomic `.tmp` rename) rather than inside
 * `furflix_prefs` DataStore so interaction writes never trigger unrelated preference-flow
 * emissions across the app. Automatically migrates v1 bare JSON arrays to v2 objects.
 */
class RecommendationSignalStore private constructor(private val appContext: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stateSerializer = RecommendationStoreState.serializer()
    private val legacyListSerializer = ListSerializer(RecommendationSeed.serializer())
    private val mutex = Mutex()

    private var loaded = false
    private var state = RecommendationStoreState()

    /** Monotonically increasing revision emitted on every local store write for real-time UI sync. */
    private val _stateRevision = MutableStateFlow(0L)
    val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private fun storageFile(): File = File(appContext.filesDir, FILE_NAME)

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val file = storageFile()
        if (!file.exists()) {
            state = RecommendationStoreState()
            return
        }
        state = try {
            val raw = file.readText(Charsets.UTF_8).trim()
            when {
                raw.isEmpty() -> RecommendationStoreState()
                raw.startsWith("[") -> {
                    val legacy = json.decodeFromString(legacyListSerializer, raw)
                    RecommendationStoreState(version = 2, seeds = legacy.take(MAX_RECORDS))
                }
                else -> json.decodeFromString(stateSerializer, raw)
            }
        } catch (e: Exception) {
            AppLog.warning("RecommendationStore", "Failed to read signal store; resetting: ${e.javaClass.simpleName}")
            RecommendationStoreState()
        }
    }

    private fun isDefaultEmpty(s: RecommendationStoreState): Boolean =
        s.seeds.isEmpty() &&
            s.impressions.isEmpty() &&
            s.suppressedTags.isEmpty() &&
            s.suppressedArtists.isEmpty() &&
            s.ignoredBounceTags.isEmpty() &&
            s.ignoredBounceArtists.isEmpty() &&
            s.explorationLevel == ExplorationLevel.BALANCED.key &&
            s.activityLog.isEmpty() &&
            s.customTags.isEmpty() &&
            s.reserveStatsMode == ReserveStatsMode.RESERVE.key

    private fun persistLocked(next: RecommendationStoreState) {
        val target = storageFile()
        val tmp = File(appContext.filesDir, "$FILE_NAME.tmp")
        try {
            if (isDefaultEmpty(next)) {
                if (target.exists()) target.delete()
                if (tmp.exists()) tmp.delete()
                return
            }
            tmp.writeText(json.encodeToString(stateSerializer, next), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            runCatching { if (tmp.exists()) tmp.delete() }
            AppLog.warning("RecommendationStore", "Failed to persist signal store: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun updateState(transform: (RecommendationStoreState) -> RecommendationStoreState) {
        var changed = false
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
                val updated = transform(state)
                if (updated != state) {
                    state = updated
                    persistLocked(updated)
                    changed = true
                }
            }
        }
        if (changed) {
            _stateRevision.update { it + 1L }
        }
    }

    suspend fun snapshotState(): RecommendationStoreState = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            state
        }
    }

    suspend fun snapshot(): List<RecommendationSeed> = snapshotState().seeds

    suspend fun recordSubmission(
        submission: Submission,
        source: RecommendationSignalSource,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submission.id.isBlank()) return
        val incoming = LocalRecommendationEngine.seedFromSubmission(submission, source, nowMs)
        updateState { cur ->
            val shouldLogActivity = source == RecommendationSignalSource.FAVORITED ||
                source == RecommendationSignalSource.DOWNLOADED ||
                source == RecommendationSignalSource.HISTORY ||
                source == RecommendationSignalSource.DEEP_DWELL
            val nextLog = if (shouldLogActivity) {
                RecommendationRecordOps.appendActivityEvent(
                    existing = cur.activityLog,
                    event = RecommendationRecordOps.eventFromSubmission(submission, source, dwellMs = 0L, tsMs = nowMs),
                    nowMs = nowMs
                )
            } else {
                cur.activityLog
            }
            cur.copy(
                seeds = LocalRecommendationEngine.mergeRecord(cur.seeds, incoming, MAX_RECORDS),
                impressions = LocalRecommendationEngine.markImpressionClicked(cur.impressions, submission.id),
                activityLog = nextLog
            )
        }
    }

    suspend fun recordDwell(
        submission: Submission,
        dwellMs: Long,
        engaged: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submission.id.isBlank() || dwellMs < LocalRecommendationEngine.MIN_VALID_DWELL_MS) return
        updateState { cur ->
            val nextSeeds = LocalRecommendationEngine.mergeDwellRecord(
                existing = cur.seeds,
                submission = submission,
                sessionDwellMs = dwellMs,
                engaged = engaged,
                nowMs = nowMs,
                limit = MAX_RECORDS
            )
            val resolvedSource = nextSeeds.firstOrNull { it.submissionId == submission.id.trim() }?.source
                ?: RecommendationSignalSource.HISTORY
            val nextLog = RecommendationRecordOps.appendActivityEvent(
                existing = cur.activityLog,
                event = RecommendationRecordOps.eventFromSubmission(submission, resolvedSource, dwellMs = dwellMs, tsMs = nowMs),
                nowMs = nowMs
            )
            cur.copy(seeds = nextSeeds, activityLog = nextLog)
        }
    }

    suspend fun recordImpressions(
        submissions: Collection<Submission>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submissions.isEmpty()) return
        updateState { cur ->
            cur.copy(
                impressions = LocalRecommendationEngine.mergeImpressions(
                    existing = cur.impressions,
                    submissions = submissions,
                    nowMs = nowMs,
                    limit = MAX_IMPRESSIONS
                )
            )
        }
    }

    suspend fun recordUnfavorite(submissionId: String) {
        if (submissionId.isBlank()) return
        val cleanId = submissionId.trim()
        updateState { cur ->
            val cleanedLog = cur.activityLog.mapNotNull { ev ->
                if (ev.submissionId == cleanId && ev.source == RecommendationSignalSource.FAVORITED) {
                    if (ev.dwellMs > 0L) ev.copy(source = RecommendationSignalSource.HISTORY) else null
                } else {
                    ev
                }
            }
            cur.copy(
                seeds = LocalRecommendationEngine.applyUnfavorite(cur.seeds, submissionId),
                activityLog = cleanedLog
            )
        }
    }

    suspend fun recordWatchedArtist(
        username: String,
        watched: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (username.isBlank()) return
        updateState { cur ->
            cur.copy(
                seeds = LocalRecommendationEngine.updateWatchedArtist(
                    existing = cur.seeds,
                    username = username,
                    watched = watched,
                    nowMs = nowMs,
                    limit = MAX_RECORDS
                )
            )
        }
    }

    suspend fun setTagSuppressed(tag: String, suppressed: Boolean) {
        val clean = LocalRecommendationEngine.normalizeTag(tag)
        if (clean.isEmpty()) return
        updateState { cur ->
            val next = if (suppressed) {
                (cur.suppressedTags + clean).distinct().take(MAX_SUPPRESSED)
            } else {
                cur.suppressedTags.filterNot { it == clean }
            }
            cur.copy(suppressedTags = next)
        }
    }

    suspend fun setArtistSuppressed(artist: String, suppressed: Boolean) {
        val clean = LocalRecommendationEngine.canonicalArtistKey(artist)
        if (clean.isEmpty()) return
        updateState { cur ->
            val next = if (suppressed) {
                (cur.suppressedArtists + clean).distinct().take(MAX_SUPPRESSED)
            } else {
                cur.suppressedArtists.filterNot { it == clean }
            }
            cur.copy(suppressedArtists = next)
        }
    }

    suspend fun ignoreBounceTag(tag: String) {
        val clean = LocalRecommendationEngine.normalizeTag(tag)
        if (clean.isEmpty()) return
        updateState { cur ->
            cur.copy(ignoredBounceTags = (cur.ignoredBounceTags + clean).distinct().take(MAX_SUPPRESSED))
        }
    }

    suspend fun ignoreBounceArtist(artist: String) {
        val clean = LocalRecommendationEngine.canonicalArtistKey(artist)
        if (clean.isEmpty()) return
        updateState { cur ->
            cur.copy(ignoredBounceArtists = (cur.ignoredBounceArtists + clean).distinct().take(MAX_SUPPRESSED))
        }
    }

    suspend fun clearAllBounces() {
        updateState { cur -> RecommendationRecordOps.clearAllBounces(cur) }
    }

    suspend fun setExplorationLevel(level: ExplorationLevel) {
        updateState { cur -> cur.copy(explorationLevel = level.key) }
    }

    suspend fun setReserveStatsMode(mode: ReserveStatsMode) {
        updateState { cur -> cur.copy(reserveStatsMode = mode.key) }
    }

    suspend fun upsertCustomTag(
        rawTag: String,
        weight: Float,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val clean = LocalRecommendationEngine.normalizeTag(rawTag)
        if (clean.isEmpty()) return false
        val clamped = CustomTagPreference(clean, weight, nowMs).normalizedWeight()
        updateState { cur ->
            val prev = cur.customTags.firstOrNull { it.tag == clean }
            val filtered = cur.customTags.filterNot { it.tag == clean }
            val nextItem = CustomTagPreference(
                tag = clean,
                weight = clamped,
                addedAtMs = prev?.addedAtMs?.takeIf { it > 0L } ?: nowMs
            )
            // Adding a tag as a custom preference also un-suppresses it so the user's explicit intent wins.
            cur.copy(
                customTags = (listOf(nextItem) + filtered).take(CustomTagPreference.MAX_CUSTOM_TAGS),
                suppressedTags = cur.suppressedTags.filterNot { it == clean }
            )
        }
        return true
    }

    suspend fun removeCustomTag(rawTag: String) {
        val clean = LocalRecommendationEngine.normalizeTag(rawTag)
        if (clean.isEmpty()) return
        updateState { cur ->
            cur.copy(customTags = cur.customTags.filterNot { it.tag == clean })
        }
    }

    suspend fun clearCustomTags() {
        updateState { cur -> cur.copy(customTags = emptyList()) }
    }

    suspend fun replaceCustomTags(tags: List<CustomTagPreference>) {
        val clean = tags.mapNotNull { pref ->
            val norm = LocalRecommendationEngine.normalizeTag(pref.tag)
            if (norm.isEmpty()) null else CustomTagPreference(norm, pref.normalizedWeight(), pref.addedAtMs)
        }.distinctBy { it.tag }.take(CustomTagPreference.MAX_CUSTOM_TAGS)
        updateState { cur -> cur.copy(customTags = clean) }
    }

    suspend fun removeSubmissions(ids: Collection<String>) {
        if (ids.isEmpty()) return
        updateState { cur ->
            cur.copy(seeds = LocalRecommendationEngine.removeBySubmissionIds(cur.seeds, ids))
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
                val keepMode = state.reserveStatsMode
                loaded = true
                state = RecommendationStoreState(reserveStatsMode = keepMode)
                persistLocked(state)
            }
        }
        _stateRevision.update { it + 1L }
    }

    companion object {
        private const val FILE_NAME = "recommendation_signals_v1.json"
        const val MAX_RECORDS = 300
        const val MAX_IMPRESSIONS = 400
        private const val MAX_SUPPRESSED = 200

        @Volatile
        private var INSTANCE: RecommendationSignalStore? = null

        fun getInstance(context: Context): RecommendationSignalStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: RecommendationSignalStore(context.applicationContext).also { INSTANCE = it }
            }
    }
}
