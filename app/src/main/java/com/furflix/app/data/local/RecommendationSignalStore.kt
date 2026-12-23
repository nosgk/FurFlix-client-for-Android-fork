package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.DbStringInterner
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.local.db.RecActivityEntity
import com.furflix.app.data.local.db.RecImpressionEntity
import com.furflix.app.data.local.db.RecPreferenceEntity
import com.furflix.app.data.local.db.RecSeedEntity
import com.furflix.app.data.local.db.StorageBudgetManager
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.ActivitySessionEvent
import com.furflix.app.data.model.CustomTagPreference
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.ImpressionRecord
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.max

/**
 * v3 Persistent on-device store for recommendation interaction signals, dwell/bounce records,
 * viewport impression fatigue, reversible tag/artist suppressions, custom preference tags,
 * and timestamped activity events.
 *
 * Backed by [FurFlixHistoryDatabase] v3 (INTEGER ROWID PKs + bit-packed flags + 4-byte epoch
 * seconds + string dictionary interning + preset-dictionary Deflate) with unlimited capacity,
 * governed dynamically by "Storage -> Local Cache Limit" via [StorageBudgetManager].
 */
class RecommendationSignalStore private constructor(private val appContext: Context) {

    @Serializable
    private data class StoredPrefsBundle(
        val suppressedTags: List<String> = emptyList(),
        val suppressedArtists: List<String> = emptyList(),
        val ignoredBounceTags: List<String> = emptyList(),
        val ignoredBounceArtists: List<String> = emptyList(),
        val explorationLevel: String = ExplorationLevel.BALANCED.key,
        val customTags: List<CustomTagPreference> = emptyList(),
        val reserveStatsMode: String = ReserveStatsMode.RESERVE.key
    )

    private val db = FurFlixHistoryDatabase.getInstance(appContext)
    private val seedDao = db.recSeedDao()
    private val impDao = db.recImpressionDao()
    private val actDao = db.recActivityDao()
    private val prefDao = db.recPreferenceDao()
    private val interner = DbStringInterner.getInstance(appContext)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val prefsSerializer = StoredPrefsBundle.serializer()
    private val mutex = Mutex()

    private var loaded = false
    private var state = RecommendationStoreState()

    /** Monotonically increasing revision emitted on every local store write for real-time UI sync. */
    private val _stateRevision = MutableStateFlow(0L)
    val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        interner.ensureLoaded()
        state = readAllFromDbLocked()
    }

    private fun readAllFromDbLocked(): RecommendationStoreState =
        CompactBinaryCodec.withBatchDecoder { decoder ->
            val seeds = seedDao.getAllOrderedSync().map { row ->
                val subIdStr = if (row.seedId > 0L) row.seedId.toString() else null
                CompactBinaryCodec.decodeSeed(
                    bytes = row.payload,
                    sourceOrd = row.sourceOrd,
                    submissionId = subIdStr,
                    interactedAtMs = CompactBinaryCodec.epochSecToMs(row.interactedSec),
                    interner = interner,
                    decoder = decoder
                )
            }
            val impressions = impDao.getAllOrderedSync().map { row ->
                CompactBinaryCodec.decodeImpression(
                    bytes = row.payload,
                    submissionId = row.submissionId.toString(),
                    count = row.count,
                    lastSeenAtMs = CompactBinaryCodec.epochSecToMs(row.lastSeenSec),
                    clicked = row.isClicked,
                    interner = interner,
                    decoder = decoder
                )
            }
            val activity = actDao.getAllOrderedSync().map { row ->
                CompactBinaryCodec.decodeActivityEvent(
                    bytes = row.payload,
                    tsMs = CompactBinaryCodec.epochSecToMs(row.tsSec),
                    dwellMs = row.dwellMs.toLong().coerceAtLeast(0L),
                    sourceOrd = row.sourceOrd,
                    submissionId = if (row.submissionId > 0L) row.submissionId.toString() else "",
                    interner = interner,
                    decoder = decoder
                )
            }
            val bundle = readPrefsBundleLocked()
            RecommendationStoreState(
                version = 3,
                seeds = seeds,
                impressions = impressions,
                suppressedTags = bundle.suppressedTags,
                suppressedArtists = bundle.suppressedArtists,
                ignoredBounceTags = bundle.ignoredBounceTags,
                ignoredBounceArtists = bundle.ignoredBounceArtists,
                explorationLevel = bundle.explorationLevel,
                activityLog = activity,
                customTags = bundle.customTags,
                reserveStatsMode = bundle.reserveStatsMode
            )
        }

    private fun readPrefsBundleLocked(): StoredPrefsBundle {
        val row = prefDao.getSync(PREF_KEY_BUNDLE) ?: return StoredPrefsBundle()
        return runCatching {
            val rawBytes = CompactBinaryCodec.decompress(row.valueBlob)
            if (rawBytes.isEmpty()) StoredPrefsBundle()
            else json.decodeFromString(prefsSerializer, rawBytes.toString(Charsets.UTF_8))
        }.getOrDefault(StoredPrefsBundle())
    }

    private fun persistPrefsBundleLocked(s: RecommendationStoreState) {
        val bundle = StoredPrefsBundle(
            suppressedTags = s.suppressedTags,
            suppressedArtists = s.suppressedArtists,
            ignoredBounceTags = s.ignoredBounceTags,
            ignoredBounceArtists = s.ignoredBounceArtists,
            explorationLevel = s.explorationLevel,
            customTags = s.customTags,
            reserveStatsMode = s.reserveStatsMode
        )
        val encoded = json.encodeToString(prefsSerializer, bundle).toByteArray(Charsets.UTF_8)
        prefDao.upsertSync(
            RecPreferenceEntity(
                prefKey = PREF_KEY_BUNDLE,
                valueBlob = CompactBinaryCodec.compressIfSmaller(encoded)
            )
        )
    }

    private fun seedIdOf(seed: RecommendationSeed): Long {
        val subId = seed.submissionId?.trim().orEmpty()
        if (subId.isNotEmpty()) return CompactBinaryCodec.submissionIdToKey(subId)
        if (seed.source == RecommendationSignalSource.WATCHED && seed.artist.isNotBlank()) {
            return CompactBinaryCodec.stableNegativeKey("watch:${LocalRecommendationEngine.canonicalArtistKey(seed.artist)}")
        }
        val ts = seed.interactedAtMs ?: 0L
        return CompactBinaryCodec.stableNegativeKey(
            "anon:${seed.source.ordinal}:$ts:${seed.artist}|${seed.tags.joinToString(",")}|${seed.title}"
        )
    }

    private fun toSeedEntity(seed: RecommendationSeed): RecSeedEntity = RecSeedEntity(
        seedId = seedIdOf(seed),
        sourceOrd = seed.source.ordinal,
        interactedSec = CompactBinaryCodec.msToEpochSec(seed.interactedAtMs ?: 0L),
        payload = CompactBinaryCodec.encodeSeed(seed, interner)
    )

    private fun toImpEntity(imp: ImpressionRecord): RecImpressionEntity = RecImpressionEntity(
        submissionId = CompactBinaryCodec.submissionIdToKey(imp.submissionId),
        countFlags = RecImpressionEntity.packCountFlags(imp.count, imp.clicked),
        lastSeenSec = CompactBinaryCodec.msToEpochSec(imp.lastSeenAtMs),
        payload = CompactBinaryCodec.encodeImpression(imp, interner)
    )

    private fun toActivityEntity(ev: ActivitySessionEvent, id: Long = 0L): RecActivityEntity = RecActivityEntity(
        id = id,
        tsSec = CompactBinaryCodec.msToEpochSec(ev.tsMs),
        dwellMs = ev.dwellMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        sourceOrd = ev.source.ordinal,
        submissionId = ev.submissionId.trim().takeIf { it.isNotEmpty() }?.let { CompactBinaryCodec.submissionIdToKey(it) } ?: 0L,
        payload = CompactBinaryCodec.encodeActivityEvent(ev, interner)
    )

    private fun persistActivityEventLocked(event: ActivitySessionEvent) {
        if (event.tsMs <= 0L) return
        val subId = event.submissionId.trim()
        if (subId.isNotEmpty()) {
            val subKey = CompactBinaryCodec.submissionIdToKey(subId)
            val latest = actDao.getLatestForSubmissionSync(subKey)
            val latestTsMs = latest?.let { CompactBinaryCodec.epochSecToMs(it.tsSec) } ?: 0L
            if (latest != null && abs(event.tsMs - latestTsMs) <= 30_000L) {
                val prev = CompactBinaryCodec.decodeActivityEvent(
                    latest.payload, latestTsMs, latest.dwellMs.toLong(), latest.sourceOrd, subId, interner
                )
                val chosen = if (event.source.priority >= prev.source.priority) event.source else prev.source
                val merged = prev.copy(
                    tsMs = max(prev.tsMs, event.tsMs),
                    dwellMs = max(prev.dwellMs, event.dwellMs),
                    source = chosen,
                    artist = event.artist.ifBlank { prev.artist },
                    artistDisplay = event.artistDisplay.ifBlank { prev.artistDisplay },
                    tags = if (event.tags.isNotEmpty()) (event.tags + prev.tags).distinct().take(8) else prev.tags,
                    species = event.species.ifBlank { prev.species },
                    rating = event.rating.ifBlank { prev.rating },
                    title = event.title.ifBlank { prev.title }
                )
                actDao.upsertSync(toActivityEntity(merged, id = latest.id))
                return
            }
        }
        actDao.upsertSync(toActivityEntity(event))
    }

    private suspend fun mutate(
        enforceBudget: Boolean = false,
        block: (RecommendationStoreState) -> Pair<RecommendationStoreState, (() -> Unit)?>
    ) {
        var changed = false
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
                val (updated, dbWrite) = block(state)
                if (updated != state) {
                    state = updated
                    if (dbWrite != null) {
                        runCatching { db.runInTransaction { dbWrite() } }
                            .onFailure { e ->
                                AppLog.warning("RecommendationStore", "DB write failed: ${e.javaClass.simpleName}")
                            }
                    }
                    changed = true
                }
            }
        }
        if (changed) {
            _stateRevision.update { it + 1L }
            if (enforceBudget) {
                StorageBudgetManager.scheduleBudgetCheck(appContext)
            }
        }
    }

    suspend fun snapshotState(): RecommendationStoreState = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            state
        }
    }

    suspend fun snapshot(): List<RecommendationSeed> = snapshotState().seeds

    suspend fun reloadFromDatabase() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                interner.ensureLoaded()
                loaded = true
                state = readAllFromDbLocked()
            }
        }
        _stateRevision.update { it + 1L }
    }

    /**
     * Batch-imports historical favorites into taste seeds (`interactedAtMs = null`, `source = FAVORITED`,
     * `engaged = true`) in a single Room transaction. Because imported seeds carry no synthetic
     * timestamp, they enrich local recommendation preferences (artists, tags, species, themes,
     * content types) without fabricating fake "today" drain spikes in activity analytics.
     *
     * @return number of unique submissions added or enriched in the store.
     */
    suspend fun importFavoritesBatch(submissions: List<Submission>): Int {
        val valid = submissions
            .asSequence()
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id.trim() }
            .toList()
        if (valid.isEmpty()) return 0

        var touchedCount = 0
        mutate(enforceBudget = true) { cur ->
            val byId = LinkedHashMap<String, RecommendationSeed>(cur.seeds.size + valid.size)
            val anonymous = ArrayList<RecommendationSeed>()
            for (seed in cur.seeds) {
                val sid = seed.submissionId?.trim().orEmpty()
                if (sid.isEmpty()) anonymous.add(seed) else byId[sid] = seed
            }
            val changedEntities = ArrayList<RecSeedEntity>(valid.size)
            for (sub in valid) {
                val cleanId = sub.id.trim()
                val rawIncoming = LocalRecommendationEngine.seedFromSubmission(
                    sub,
                    RecommendationSignalSource.FAVORITED,
                    0L
                ).copy(interactedAtMs = null, engaged = true)
                val prev = byId[cleanId]
                val merged = if (prev != null) {
                    val chosenSource = if (prev.source.priority >= rawIncoming.source.priority) {
                        prev.source
                    } else {
                        rawIncoming.source
                    }
                    val mergedTags = (rawIncoming.tags + prev.tags)
                        .distinct()
                        .take(RecommendationRecordOps.MAX_STORED_TAGS_PER_RECORD)
                    prev.copy(
                        source = chosenSource,
                        tags = mergedTags,
                        artist = rawIncoming.artist.ifBlank { prev.artist },
                        artistDisplay = rawIncoming.artistDisplay.ifBlank { prev.artistDisplay },
                        species = rawIncoming.species.ifBlank { prev.species },
                        theme = rawIncoming.theme.ifBlank { prev.theme },
                        category = rawIncoming.category.ifBlank { prev.category },
                        title = rawIncoming.title.ifBlank { prev.title },
                        engaged = true,
                        bounceCount = 0,
                        fileType = rawIncoming.fileType.ifBlank { prev.fileType },
                        rating = rawIncoming.rating.ifBlank { prev.rating }
                    )
                } else {
                    rawIncoming
                }
                if (merged != prev) {
                    byId[cleanId] = merged
                    changedEntities.add(toSeedEntity(merged))
                    touchedCount++
                }
            }
            if (changedEntities.isEmpty()) {
                cur to null
            } else {
                val nextSeeds = ArrayList<RecommendationSeed>(byId.size + anonymous.size).apply {
                    addAll(byId.values)
                    addAll(anonymous)
                }
                cur.copy(seeds = nextSeeds) to {
                    seedDao.upsertAllSync(changedEntities)
                }
            }
        }
        KnownFavoritesStore.getInstance(appContext).markAll(valid.map { it.id.trim() })
        return touchedCount
    }

    suspend fun recordSubmission(
        submission: Submission,
        source: RecommendationSignalSource,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submission.id.isBlank()) return
        val incoming = LocalRecommendationEngine.seedFromSubmission(submission, source, nowMs)
        val subKey = CompactBinaryCodec.submissionIdToKey(submission.id)
        mutate(enforceBudget = true) { cur ->
            val shouldLogActivity = source == RecommendationSignalSource.FAVORITED ||
                source == RecommendationSignalSource.DOWNLOADED ||
                source == RecommendationSignalSource.HISTORY ||
                source == RecommendationSignalSource.DEEP_DWELL
            val activityEvent = if (shouldLogActivity) {
                RecommendationRecordOps.eventFromSubmission(submission, source, dwellMs = 0L, tsMs = nowMs)
            } else null
            val nextSeeds = LocalRecommendationEngine.mergeRecord(cur.seeds, incoming, UNLIMITED)
            val savedSeed = nextSeeds.firstOrNull { it.submissionId == submission.id.trim() } ?: incoming
            val nextImpressions = LocalRecommendationEngine.markImpressionClicked(cur.impressions, submission.id)
            val nextLog = if (activityEvent != null) {
                RecommendationRecordOps.appendActivityEvent(
                    existing = cur.activityLog,
                    event = activityEvent,
                    nowMs = nowMs,
                    limit = UNLIMITED,
                    maxAgeDays = NO_AGE_LIMIT
                )
            } else cur.activityLog
            val nextState = cur.copy(seeds = nextSeeds, impressions = nextImpressions, activityLog = nextLog)
            nextState to {
                seedDao.upsertSync(toSeedEntity(savedSeed))
                impDao.markClickedSync(subKey)
                if (activityEvent != null) persistActivityEventLocked(activityEvent)
            }
        }
    }

    suspend fun recordDwell(
        submission: Submission,
        dwellMs: Long,
        engaged: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submission.id.isBlank() || dwellMs < LocalRecommendationEngine.MIN_VALID_DWELL_MS) return
        mutate(enforceBudget = true) { cur ->
            val nextSeeds = LocalRecommendationEngine.mergeDwellRecord(
                existing = cur.seeds,
                submission = submission,
                sessionDwellMs = dwellMs,
                engaged = engaged,
                nowMs = nowMs,
                limit = UNLIMITED
            )
            val savedSeed = nextSeeds.firstOrNull { it.submissionId == submission.id.trim() }
            val resolvedSource = savedSeed?.source ?: RecommendationSignalSource.HISTORY
            val activityEvent = RecommendationRecordOps.eventFromSubmission(
                submission, resolvedSource, dwellMs = dwellMs, tsMs = nowMs
            )
            val nextLog = RecommendationRecordOps.appendActivityEvent(
                existing = cur.activityLog,
                event = activityEvent,
                nowMs = nowMs,
                limit = UNLIMITED,
                maxAgeDays = NO_AGE_LIMIT
            )
            val nextState = cur.copy(seeds = nextSeeds, activityLog = nextLog)
            nextState to {
                if (savedSeed != null) seedDao.upsertSync(toSeedEntity(savedSeed))
                persistActivityEventLocked(activityEvent)
            }
        }
    }

    suspend fun recordImpressions(
        submissions: Collection<Submission>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (submissions.isEmpty()) return
        val incomingIds = submissions.mapNotNull { it.id.trim().takeIf { id -> id.isNotEmpty() } }.toSet()
        if (incomingIds.isEmpty()) return
        mutate(enforceBudget = true) { cur ->
            val nextImpressions = LocalRecommendationEngine.mergeImpressions(
                existing = cur.impressions,
                submissions = submissions,
                nowMs = nowMs,
                limit = UNLIMITED
            )
            val affected = nextImpressions.filter { it.submissionId in incomingIds }
            cur.copy(impressions = nextImpressions) to {
                if (affected.isNotEmpty()) {
                    impDao.upsertAllSync(affected.map { toImpEntity(it) })
                }
            }
        }
    }

    suspend fun recordUnfavorite(submissionId: String) {
        if (submissionId.isBlank()) return
        val cleanId = submissionId.trim()
        val subKey = CompactBinaryCodec.submissionIdToKey(cleanId)
        mutate { cur ->
            val cleanedLog = cur.activityLog.mapNotNull { ev ->
                if (ev.submissionId == cleanId && ev.source == RecommendationSignalSource.FAVORITED) {
                    if (ev.dwellMs > 0L) ev.copy(source = RecommendationSignalSource.HISTORY) else null
                } else {
                    ev
                }
            }
            val nextSeeds = LocalRecommendationEngine.applyUnfavorite(cur.seeds, submissionId)
            val seedRemoved = nextSeeds.none { it.submissionId == cleanId }
            cur.copy(seeds = nextSeeds, activityLog = cleanedLog) to {
                if (seedRemoved) {
                    seedDao.deleteByIdSync(subKey)
                }
                val favRows = actDao.getBySubmissionAndSourceSync(subKey, RecommendationSignalSource.FAVORITED.ordinal)
                for (row in favRows) {
                    if (row.dwellMs > 0) {
                        actDao.upsertSync(row.copy(sourceOrd = RecommendationSignalSource.HISTORY.ordinal))
                    } else {
                        actDao.deleteByIdSync(row.id)
                    }
                }
            }
        }
    }

    suspend fun recordWatchedArtist(
        username: String,
        watched: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (username.isBlank()) return
        val slug = LocalRecommendationEngine.canonicalArtistKey(username)
        if (slug.isEmpty()) return
        val watchKey = CompactBinaryCodec.stableNegativeKey("watch:$slug")
        mutate { cur ->
            val nextSeeds = LocalRecommendationEngine.updateWatchedArtist(
                existing = cur.seeds,
                username = username,
                watched = watched,
                nowMs = nowMs,
                limit = UNLIMITED
            )
            val added = if (watched) {
                nextSeeds.firstOrNull {
                    it.submissionId == null && it.source == RecommendationSignalSource.WATCHED && it.artist == slug
                }
            } else null
            cur.copy(seeds = nextSeeds) to {
                if (watched && added != null) {
                    seedDao.upsertSync(toSeedEntity(added))
                } else {
                    seedDao.deleteByIdSync(watchKey)
                }
            }
        }
    }

    suspend fun setTagSuppressed(tag: String, suppressed: Boolean) {
        val clean = LocalRecommendationEngine.normalizeTag(tag)
        if (clean.isEmpty()) return
        mutate { cur ->
            val nextSuppressed = if (suppressed) {
                (cur.suppressedTags + clean).distinct()
            } else {
                cur.suppressedTags.filterNot { it == clean }
            }
            val nextCustom = if (suppressed) {
                cur.customTags.filterNot { it.tag == clean }
            } else {
                cur.customTags
            }
            val nextState = cur.copy(suppressedTags = nextSuppressed, customTags = nextCustom)
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun setArtistSuppressed(artist: String, suppressed: Boolean) {
        val clean = LocalRecommendationEngine.canonicalArtistKey(artist)
        if (clean.isEmpty()) return
        mutate { cur ->
            val next = if (suppressed) {
                (cur.suppressedArtists + clean).distinct()
            } else {
                cur.suppressedArtists.filterNot { it == clean }
            }
            val nextState = cur.copy(suppressedArtists = next)
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun ignoreBounceTag(tag: String) {
        val clean = LocalRecommendationEngine.normalizeTag(tag)
        if (clean.isEmpty()) return
        mutate { cur ->
            val nextState = cur.copy(ignoredBounceTags = (cur.ignoredBounceTags + clean).distinct())
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun ignoreBounceArtist(artist: String) {
        val clean = LocalRecommendationEngine.canonicalArtistKey(artist)
        if (clean.isEmpty()) return
        mutate { cur ->
            val nextState = cur.copy(ignoredBounceArtists = (cur.ignoredBounceArtists + clean).distinct())
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun clearAllBounces() {
        mutate { cur ->
            val nextState = RecommendationRecordOps.clearAllBounces(cur)
            nextState to {
                seedDao.deleteAllSync()
                if (nextState.seeds.isNotEmpty()) {
                    seedDao.upsertAllSync(nextState.seeds.map { toSeedEntity(it) })
                }
                impDao.resetFatigueCountsSync()
                persistPrefsBundleLocked(nextState)
            }
        }
    }

    suspend fun setExplorationLevel(level: ExplorationLevel) {
        mutate { cur ->
            val nextState = cur.copy(explorationLevel = level.key)
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun setReserveStatsMode(mode: ReserveStatsMode) {
        mutate { cur ->
            val nextState = cur.copy(reserveStatsMode = mode.key)
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun upsertCustomTag(
        rawTag: String,
        weight: Float,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val clean = LocalRecommendationEngine.normalizeTag(rawTag)
        if (clean.isEmpty()) return false
        val clamped = CustomTagPreference(clean, weight, nowMs).normalizedWeight()
        mutate { cur ->
            val prev = cur.customTags.firstOrNull { it.tag == clean }
            val filtered = cur.customTags.filterNot { it.tag == clean }
            val nextItem = CustomTagPreference(
                tag = clean,
                weight = clamped,
                addedAtMs = prev?.addedAtMs?.takeIf { it > 0L } ?: nowMs
            )
            val nextState = cur.copy(
                customTags = (listOf(nextItem) + filtered).take(CustomTagPreference.MAX_CUSTOM_TAGS),
                suppressedTags = cur.suppressedTags.filterNot { it == clean }
            )
            nextState to { persistPrefsBundleLocked(nextState) }
        }
        return true
    }

    suspend fun removeCustomTag(rawTag: String) {
        val clean = LocalRecommendationEngine.normalizeTag(rawTag)
        if (clean.isEmpty()) return
        mutate { cur ->
            val nextState = cur.copy(customTags = cur.customTags.filterNot { it.tag == clean })
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun clearCustomTags() {
        mutate { cur ->
            val nextState = cur.copy(customTags = emptyList())
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun replaceCustomTags(tags: List<CustomTagPreference>) {
        val clean = tags.mapNotNull { pref ->
            val norm = LocalRecommendationEngine.normalizeTag(pref.tag)
            if (norm.isEmpty()) null else CustomTagPreference(norm, pref.normalizedWeight(), pref.addedAtMs)
        }.distinctBy { it.tag }.take(CustomTagPreference.MAX_CUSTOM_TAGS)
        mutate { cur ->
            val nextState = cur.copy(customTags = clean)
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    /** Atomically restores recommendation preference rules from a Settings backup without wiping browsing signals. */
    suspend fun applyBackupRules(
        explorationLevel: ExplorationLevel,
        reserveStatsMode: ReserveStatsMode,
        customTags: List<CustomTagPreference>,
        suppressedTags: List<String>? = null,
        suppressedArtists: List<String>? = null,
        ignoredBounceTags: List<String>? = null,
        ignoredBounceArtists: List<String>? = null
    ) {
        val cleanCustom = customTags.mapNotNull { pref ->
            val norm = LocalRecommendationEngine.normalizeTag(pref.tag)
            if (norm.isEmpty()) null else CustomTagPreference(norm, pref.normalizedWeight(), pref.addedAtMs)
        }.distinctBy { it.tag }.take(CustomTagPreference.MAX_CUSTOM_TAGS)
        val cleanSuppressedTags = suppressedTags?.mapNotNull {
            LocalRecommendationEngine.normalizeTag(it).takeIf { t -> t.isNotEmpty() }
        }?.distinct()
        val cleanSuppressedArtists = suppressedArtists?.mapNotNull {
            LocalRecommendationEngine.canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() }
        }?.distinct()
        val cleanIgnoredTags = ignoredBounceTags?.mapNotNull {
            LocalRecommendationEngine.normalizeTag(it).takeIf { t -> t.isNotEmpty() }
        }?.distinct()
        val cleanIgnoredArtists = ignoredBounceArtists?.mapNotNull {
            LocalRecommendationEngine.canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() }
        }?.distinct()
        mutate { cur ->
            val nextState = cur.copy(
                explorationLevel = explorationLevel.key,
                reserveStatsMode = reserveStatsMode.key,
                customTags = cleanCustom,
                suppressedTags = cleanSuppressedTags ?: cur.suppressedTags,
                suppressedArtists = cleanSuppressedArtists ?: cur.suppressedArtists,
                ignoredBounceTags = cleanIgnoredTags ?: cur.ignoredBounceTags,
                ignoredBounceArtists = cleanIgnoredArtists ?: cur.ignoredBounceArtists
            )
            nextState to { persistPrefsBundleLocked(nextState) }
        }
    }

    suspend fun removeSubmissions(ids: Collection<String>) {
        val cleanIds = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return
        val keyIds = cleanIds.map { CompactBinaryCodec.submissionIdToKey(it) }
        mutate { cur ->
            val nextSeeds = LocalRecommendationEngine.removeBySubmissionIds(cur.seeds, cleanIds)
            cur.copy(seeds = nextSeeds) to {
                keyIds.chunked(200).forEach { batch ->
                    seedDao.deleteByIdsSync(batch)
                }
            }
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
                val keepMode = state.reserveStatsMode
                loaded = true
                val nextState = RecommendationStoreState(version = 3, reserveStatsMode = keepMode)
                state = nextState
                runCatching {
                    db.runInTransaction {
                        seedDao.deleteAllSync()
                        impDao.deleteAllSync()
                        actDao.deleteAllSync()
                        persistPrefsBundleLocked(nextState)
                    }
                    db.reclaimSpace()
                }
            }
        }
        _stateRevision.update { it + 1L }
    }

    companion object {
        private const val PREF_KEY_BUNDLE = "rec_prefs_bundle_v3"

        /** Unlimited capacity marker (0 = unlimited in UI/insights; eviction governed by Local Cache Limit). */
        const val MAX_RECORDS = 0
        const val UNLIMITED = Int.MAX_VALUE
        const val NO_AGE_LIMIT = 0L

        @Volatile
        private var INSTANCE: RecommendationSignalStore? = null

        fun getInstance(context: Context): RecommendationSignalStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: RecommendationSignalStore(context.applicationContext).also { INSTANCE = it }
            }
    }
}
