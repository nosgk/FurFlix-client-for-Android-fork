package com.furflix.app.data.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure immutable record-mutation helpers for on-device recommendation signals and
 * viewport impressions. Kept separate from [LocalRecommendationEngine] so each file
 * stays concise; callers may invoke either directly or through the engine facade.
 */
object RecommendationRecordOps {

    const val MAX_STORED_TAGS_PER_RECORD = 16
    const val MAX_STORED_RECORDS = 300
    const val MAX_IMPRESSION_RECORDS = 400
    const val MAX_ACTIVITY_LOG = 800
    const val ACTIVITY_MAX_AGE_DAYS = 90L
    private const val ACTIVITY_COALESCE_WINDOW_MS = 30_000L

    fun seedFromSubmission(
        submission: Submission,
        source: RecommendationSignalSource,
        interactedAtMs: Long = System.currentTimeMillis()
    ): RecommendationSeed {
        val compactTags = submission.tags
            .asSequence()
            .map { LocalRecommendationEngine.normalizeTag(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_STORED_TAGS_PER_RECORD)
            .toList()
        return RecommendationSeed(
            source = source,
            tags = compactTags,
            artist = LocalRecommendationEngine.canonicalArtistKey(submission.authorUsername.ifBlank { submission.author }),
            artistDisplay = submission.author.ifBlank { submission.authorUsername }.trim().take(80),
            species = submission.species.trim(),
            theme = submission.theme.trim(),
            category = submission.category.trim(),
            title = submission.title.trim().take(120),
            submissionId = submission.id.trim().takeIf { it.isNotEmpty() },
            interactedAtMs = interactedAtMs,
            engaged = source == RecommendationSignalSource.DOWNLOADED || source == RecommendationSignalSource.FAVORITED,
            fileType = LocalRecommendationEngine.normalizeFileType(submission.fileType, submission.fileExt, submission.category),
            rating = submission.rating.trim()
        )
    }

    fun mergeRecord(
        existing: List<RecommendationSeed>,
        incoming: RecommendationSeed,
        limit: Int = MAX_STORED_RECORDS
    ): List<RecommendationSeed> {
        val incomingId = incoming.submissionId?.trim().orEmpty()
        if (incomingId.isEmpty()) return (listOf(incoming) + existing).take(limit.coerceAtLeast(1))
        var previous: RecommendationSeed? = null
        val rest = ArrayList<RecommendationSeed>(existing.size)
        for (item in existing) {
            if (item.submissionId == incomingId && previous == null) previous = item
            else if (item.submissionId != incomingId) rest.add(item)
        }
        val merged = if (previous != null) {
            val chosenSource = if (previous.source.priority >= incoming.source.priority) previous.source else incoming.source
            val incomingStrong = incoming.source == RecommendationSignalSource.DOWNLOADED ||
                incoming.source == RecommendationSignalSource.FAVORITED ||
                incoming.source == RecommendationSignalSource.DEEP_DWELL ||
                incoming.engaged
            val nextEngaged = previous.engaged || incoming.engaged || incomingStrong
            val nextBounceCount = if (incomingStrong || chosenSource.priority >= RecommendationSignalSource.DEEP_DWELL.priority) {
                0
            } else {
                previous.bounceCount + incoming.bounceCount
            }
            RecommendationSeed(
                source = chosenSource,
                tags = mergeTagLists(incoming.tags, previous.tags),
                artist = incoming.artist.ifBlank { previous.artist },
                artistDisplay = incoming.artistDisplay.ifBlank { previous.artistDisplay },
                species = incoming.species.ifBlank { previous.species },
                theme = incoming.theme.ifBlank { previous.theme },
                category = incoming.category.ifBlank { previous.category },
                title = incoming.title.ifBlank { previous.title },
                submissionId = incomingId,
                interactedAtMs = max(incoming.interactedAtMs ?: 0L, previous.interactedAtMs ?: 0L).takeIf { it > 0L },
                dwellMs = previous.dwellMs + incoming.dwellMs,
                revisitCount = max(1, previous.revisitCount + 1),
                bounceCount = nextBounceCount,
                engaged = nextEngaged,
                fileType = incoming.fileType.ifBlank { previous.fileType },
                rating = incoming.rating.ifBlank { previous.rating }
            )
        } else {
            incoming
        }
        return (listOf(merged) + rest).take(limit.coerceAtLeast(1))
    }

    fun mergeDwellRecord(
        existing: List<RecommendationSeed>,
        submission: Submission,
        sessionDwellMs: Long,
        engaged: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = MAX_STORED_RECORDS
    ): List<RecommendationSeed> {
        val cleanId = submission.id.trim()
        if (cleanId.isEmpty() || sessionDwellMs < LocalRecommendationEngine.MIN_VALID_DWELL_MS) return existing
        val clampedDwell = sessionDwellMs.coerceAtMost(LocalRecommendationEngine.MAX_DWELL_PER_SESSION_MS)

        var previous: RecommendationSeed? = null
        val rest = ArrayList<RecommendationSeed>(existing.size)
        for (item in existing) {
            if (item.submissionId == cleanId && previous == null) previous = item
            else if (item.submissionId != cleanId) rest.add(item)
        }
        val base = seedFromSubmission(submission, RecommendationSignalSource.HISTORY, nowMs)
        val totalDwell = (previous?.dwellMs ?: 0L) + clampedDwell
        val anyEngaged = engaged || submission.isFavorited || (previous?.engaged == true) ||
            previous?.source == RecommendationSignalSource.DOWNLOADED ||
            previous?.source == RecommendationSignalSource.FAVORITED
        val prevSource = previous?.source
        val protectedRevisit = (previous?.revisitCount ?: 0) >= 2 && prevSource != RecommendationSignalSource.BOUNCE
        val protectedSource = prevSource == RecommendationSignalSource.WATCHED ||
            prevSource == RecommendationSignalSource.SEARCH ||
            prevSource == RecommendationSignalSource.DEEP_DWELL
        val isBounce = !anyEngaged && !protectedRevisit && !protectedSource &&
            totalDwell < LocalRecommendationEngine.BOUNCE_THRESHOLD_MS
        val isDeep = totalDwell >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS || (engaged && !isBounce)

        val nextSource = when {
            prevSource == RecommendationSignalSource.DOWNLOADED || prevSource == RecommendationSignalSource.FAVORITED -> prevSource
            submission.isFavorited -> RecommendationSignalSource.FAVORITED
            isBounce -> RecommendationSignalSource.BOUNCE
            isDeep -> RecommendationSignalSource.DEEP_DWELL
            prevSource != null && prevSource.priority > RecommendationSignalSource.HISTORY.priority -> prevSource
            else -> RecommendationSignalSource.HISTORY
        }
        val next = RecommendationSeed(
            source = nextSource,
            tags = if (previous != null) mergeTagLists(base.tags, previous.tags) else base.tags,
            artist = base.artist.ifBlank { previous?.artist.orEmpty() },
            artistDisplay = base.artistDisplay.ifBlank { previous?.artistDisplay.orEmpty() },
            species = base.species.ifBlank { previous?.species.orEmpty() },
            theme = base.theme.ifBlank { previous?.theme.orEmpty() },
            category = base.category.ifBlank { previous?.category.orEmpty() },
            title = base.title.ifBlank { previous?.title.orEmpty() },
            submissionId = cleanId,
            interactedAtMs = max(nowMs, previous?.interactedAtMs ?: 0L),
            dwellMs = totalDwell,
            revisitCount = max(1, previous?.revisitCount ?: 1),
            bounceCount = if (anyEngaged || isDeep) 0 else (previous?.bounceCount ?: 0) + if (isBounce) 1 else 0,
            engaged = anyEngaged,
            fileType = base.fileType.ifBlank { previous?.fileType.orEmpty() },
            rating = base.rating.ifBlank { previous?.rating.orEmpty() }
        )
        return (listOf(next) + rest).take(limit.coerceAtLeast(1))
    }

    fun mergeImpressions(
        existing: List<ImpressionRecord>,
        submissions: Iterable<Submission>,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = MAX_IMPRESSION_RECORDS
    ): List<ImpressionRecord> {
        val byId = LinkedHashMap<String, ImpressionRecord>(existing.size + 16)
        for (rec in existing) {
            if (rec.submissionId.isNotBlank()) byId[rec.submissionId] = rec
        }
        var changed = false
        for (sub in submissions) {
            val id = sub.id.trim()
            if (id.isEmpty()) continue
            val prev = byId.remove(id)
            val tags = sub.tags.asSequence()
                .map { LocalRecommendationEngine.normalizeTag(it) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(6)
                .toList()
                .ifEmpty { prev?.tags.orEmpty() }
            val artist = LocalRecommendationEngine.canonicalArtistKey(sub.authorUsername.ifBlank { sub.author })
                .ifEmpty { prev?.artist.orEmpty() }
            byId[id] = ImpressionRecord(
                submissionId = id,
                tags = tags,
                artist = artist,
                count = (prev?.count ?: 0) + 1,
                lastSeenAtMs = nowMs,
                clicked = prev?.clicked ?: false
            )
            changed = true
        }
        if (!changed) return existing
        val values = byId.values.toList()
        return if (values.size > limit) values.takeLast(limit) else values
    }

    fun markImpressionClicked(existing: List<ImpressionRecord>, submissionId: String): List<ImpressionRecord> {
        val cleanId = submissionId.trim()
        if (cleanId.isEmpty()) return existing
        var modified = false
        val updated = existing.map { rec ->
            if (rec.submissionId == cleanId && !rec.clicked) {
                modified = true
                rec.copy(clicked = true)
            } else rec
        }
        return if (modified) updated else existing
    }

    fun applyUnfavorite(existing: List<RecommendationSeed>, submissionId: String): List<RecommendationSeed> {
        val cleanId = submissionId.trim()
        if (cleanId.isEmpty()) return existing
        return existing.filterNot { it.submissionId == cleanId && it.source == RecommendationSignalSource.FAVORITED }
    }

    fun removeBySubmissionIds(existing: List<RecommendationSeed>, ids: Collection<String>): List<RecommendationSeed> {
        if (ids.isEmpty()) return existing
        val idSet = ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (idSet.isEmpty()) return existing
        return existing.filterNot { it.submissionId in idSet }
    }

    fun updateWatchedArtist(
        existing: List<RecommendationSeed>,
        username: String,
        watched: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = MAX_STORED_RECORDS
    ): List<RecommendationSeed> {
        val slug = LocalRecommendationEngine.canonicalArtistKey(username)
        if (slug.isEmpty()) return existing
        val filtered = existing.filterNot {
            it.submissionId == null &&
                it.source == RecommendationSignalSource.WATCHED &&
                LocalRecommendationEngine.canonicalArtistKey(it.artist) == slug
        }
        if (!watched) return filtered
        return (listOf(RecommendationSeed(RecommendationSignalSource.WATCHED, artist = slug, interactedAtMs = nowMs)) + filtered)
            .take(limit.coerceAtLeast(1))
    }

    fun eventFromSubmission(
        submission: Submission,
        source: RecommendationSignalSource,
        dwellMs: Long = 0L,
        tsMs: Long = System.currentTimeMillis()
    ): ActivitySessionEvent {
        val compactTags = submission.tags.asSequence()
            .map { LocalRecommendationEngine.normalizeTag(it) }
            .filter { it.isNotEmpty() && !LocalRecommendationEngine.isGenericTag(it) }
            .distinct()
            .take(8)
            .toList()
        return ActivitySessionEvent(
            tsMs = tsMs,
            dwellMs = dwellMs.coerceAtLeast(0L).coerceAtMost(LocalRecommendationEngine.MAX_DWELL_PER_SESSION_MS),
            source = source,
            artist = LocalRecommendationEngine.canonicalArtistKey(submission.authorUsername.ifBlank { submission.author }),
            artistDisplay = submission.author.ifBlank { submission.authorUsername }.trim().take(80),
            tags = compactTags,
            species = submission.species.trim().take(48),
            rating = submission.rating.trim().take(16),
            submissionId = submission.id.trim(),
            title = submission.title.trim().take(100)
        )
    }

    /**
     * Appends a timestamped [ActivitySessionEvent], pruning aged entries and coalescing
     * back-to-back events for the same submission (e.g. optimistic FAVORITED + immediate dwell).
     */
    fun appendActivityEvent(
        existing: List<ActivitySessionEvent>,
        event: ActivitySessionEvent,
        nowMs: Long = event.tsMs,
        limit: Int = MAX_ACTIVITY_LOG,
        maxAgeDays: Long = ACTIVITY_MAX_AGE_DAYS
    ): List<ActivitySessionEvent> {
        if (event.tsMs <= 0L) return existing
        val out = if (maxAgeDays > 0L) {
            val maxAgeMs = maxAgeDays * 86_400_000L
            val cutoff = if (nowMs > maxAgeMs) nowMs - maxAgeMs else 0L
            existing.filter { it.tsMs >= cutoff }.toMutableList()
        } else {
            existing.toMutableList()
        }
        if (event.submissionId.isNotEmpty()) {
            val matchIdx = out.indexOfLast {
                it.submissionId == event.submissionId && abs(event.tsMs - it.tsMs) <= ACTIVITY_COALESCE_WINDOW_MS
            }
            if (matchIdx >= 0) {
                val prev = out[matchIdx]
                val chosen = if (event.source.priority >= prev.source.priority) event.source else prev.source
                out[matchIdx] = prev.copy(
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
                return if (out.size > limit) out.takeLast(limit) else out
            }
        }
        out.add(event)
        return if (out.size > limit) out.takeLast(limit) else out
    }

    /** Forgives past bounce records and excess impression fatigue without locking tags forever. */
    fun clearAllBounces(state: RecommendationStoreState): RecommendationStoreState {
        val cleanedSeeds = state.seeds.mapNotNull { seed ->
            if (seed.source == RecommendationSignalSource.BOUNCE) {
                if (seed.dwellMs >= LocalRecommendationEngine.BOUNCE_THRESHOLD_MS) {
                    seed.copy(source = RecommendationSignalSource.HISTORY, bounceCount = 0)
                } else {
                    null
                }
            } else if (seed.bounceCount > 0) {
                seed.copy(bounceCount = 0)
            } else {
                seed
            }
        }
        val cleanedImpressions = state.impressions.map { imp ->
            if (!imp.clicked && imp.count >= 2) imp.copy(count = 1) else imp
        }
        return state.copy(
            seeds = cleanedSeeds,
            impressions = cleanedImpressions,
            ignoredBounceTags = emptyList(),
            ignoredBounceArtists = emptyList()
        )
    }

    private fun mergeTagLists(primary: List<String>, secondary: List<String>): List<String> =
        (primary + secondary).asSequence()
            .map { LocalRecommendationEngine.normalizeTag(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_STORED_TAGS_PER_RECORD)
            .toList()
}

/** Shared high-frequency tag and title stop-word lexicons used by [LocalRecommendationEngine]. */
internal object RecommendationLexicon {
    val GENERIC_TAGS = setOf(
        "anthro", "feral", "male", "female", "solo", "duo", "group",
        "clothed", "nude", "hi_res", "absurd_res", "digital_media_(artwork)",
        "simple_background", "detailed_background", "standing", "sitting",
        "looking_at_viewer", "conditional_dnp",
        "art", "artwork", "furry", "fursona", "oc", "ocs", "character",
        "commission", "commissions", "comm", "com", "sketch", "wip",
        "ych", "adopt", "adoptable", "digital", "traditional", "drawing",
        "illustration", "painting", "cute", "sfw", "nsfw", "general",
        "mature", "adult", "gift", "fanart", "color", "colored", "shaded",
        "flatcolor", "lineart", "fullbody", "bust", "headshot", "halfbody",
        "icon", "portrait", "ref", "reference", "refsheet", "sheet",
        "patreon", "free", "raffle", "open", "closed", "sale", "auction",
        "all", "other", "misc", "miscellaneous", "unspecified", "any",
        "all_themes", "unspecified_/_any", "all_categories"
    )

    val TITLE_STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "this", "that", "you", "your",
        "his", "her", "its", "our", "are", "was", "were", "have", "has",
        "out", "off", "new", "old", "part", "page", "day", "night", "time",
        "just", "some", "more", "into", "over", "under", "about", "like",
        "here", "there", "when", "what", "who", "why", "how", "not", "but",
        "can", "will", "all", "one", "two", "three", "vol", "edition",
        "price", "usd", "slot", "slots", "untitled", "preview", "final",
        "version", "ver", "update", "finished", "done", "example", "bundle",
        "pack", "set", "animated", "animation", "badge", "sticker", "music",
        "story", "chapter", "request", "trade", "collab", "collaboration"
    )
}

/** Adaptive saturation, horizon blending, and leaderboard-aware bounce attribution math. */
internal object RecommendationFeedbackMath {

    const val TAG_SATURATION_KNEE = 14.0
    const val ARTIST_SATURATION_KNEE = 28.0
    private const val NEGATIVE_NOISE_FLOOR = 0.08
    private const val GENERIC_BOUNCE_PENALTY = 0.15
    private const val MS_PER_DAY = 86_400_000.0

    /** Keeps small weights exact while gently compressing huge legacy piles so tastes stay fluid. */
    fun softCap(value: Double, knee: Double): Double =
        if (value <= knee) value else knee + knee * ln(1.0 + (value - knee) / knee)

    /**
     * Tilts blend up from 38% toward 55% short-term when recent 5-day activity diverges
     * from long-term 60-day history (prevents stale interests from locking out new moods).
     */
    fun adaptiveShortBlend(
        longWeights: Map<String, Double>,
        shortWeights: Map<String, Double>,
        signalCount: Int
    ): Double {
        val base = LocalRecommendationEngine.SHORT_TERM_BLEND
        if (signalCount < 8 || longWeights.isEmpty() || shortWeights.isEmpty()) return base
        var dot = 0.0
        var normL = 0.0
        var normS = 0.0
        var sumL = 0.0
        var sumS = 0.0
        for ((tag, lw) in longWeights) {
            val sw = shortWeights[tag] ?: 0.0
            dot += lw * sw
            normL += lw * lw
            normS += sw * sw
            sumL += lw
            sumS += sw
        }
        if (normL <= 0.0 || normS <= 0.0 || sumL <= 0.0) return base
        val cosine = (dot / (sqrt(normL) * sqrt(normS))).coerceIn(0.0, 1.0)
        val divergence = 1.0 - cosine
        val recentRatio = (sumS / sumL).coerceIn(0.0, 1.0)
        return (base + 0.17 * divergence * (0.5 + 0.5 * recentRatio)).coerceIn(base, 0.55)
    }

    fun tagProtection(tag: String, topTagRanks: Map<String, Int>, blendedTagWeights: Map<String, Double>): Double {
        val rank = topTagRanks[tag]
        val posW = blendedTagWeights[tag] ?: 0.0
        return when {
            rank != null && rank < 5 -> 0.10
            rank != null && rank < 12 -> 0.20
            rank != null && rank < 25 -> 0.35
            posW > 0.0 -> (1.0 / (1.0 + posW / 2.5)).coerceIn(0.35, 0.85)
            else -> 1.0
        }
    }

    fun artistProtection(artistKey: String, topArtistRanks: Map<String, Int>, artistWeights: Map<String, Double>): Double {
        val rank = topArtistRanks[artistKey]
        val posW = artistWeights[artistKey] ?: 0.0
        return when {
            rank != null && rank < 5 -> 0.10
            rank != null && rank < 15 -> 0.25
            posW > 0.0 -> (1.0 / (1.0 + posW / 4.0)).coerceIn(0.25, 0.85)
            else -> 1.0
        }
    }

    fun forgiveness(strongTimes: List<Long>?, bounceTs: Long): Double {
        if (strongTimes.isNullOrEmpty() || bounceTs <= 0L) return 1.0
        val newer = strongTimes.count { it > bounceTs }
        return when {
            newer >= 2 -> 0.0
            newer == 1 -> 0.20
            else -> 1.0
        }
    }

    data class NegativeResult(
        val negTagWeights: HashMap<String, Double>,
        val negArtistWeights: HashMap<String, Double>,
        val bouncedIds: HashSet<String>,
        val fatigueIds: HashMap<String, Int>,
        val protectedTags: HashSet<String>
    )

    fun computeNegativeFeedback(
        bounceSeeds: List<RecommendationSeed>,
        impressions: Iterable<ImpressionRecord>,
        positiveStrongIds: Set<String>,
        blendedTagWeights: Map<String, Double>,
        artistWeights: Map<String, Double>,
        strongTagTimes: Map<String, List<Long>>,
        strongArtistTimes: Map<String, List<Long>>,
        blockedTokens: Set<String>,
        blockedArtistSet: Set<String>,
        ignoredTagSet: Set<String>,
        ignoredArtistSet: Set<String>,
        nowMs: Long
    ): NegativeResult {
        val topTagRanks = blendedTagWeights.entries
            .asSequence()
            .filter { it.value > 0.0 && !LocalRecommendationEngine.isGenericTag(it.key) }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(25)
            .mapIndexed { idx, e -> e.key to idx }
            .toMap()
        val topArtistRanks = artistWeights.entries
            .asSequence()
            .filter { it.value > 0.0 }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(15)
            .mapIndexed { idx, e -> e.key to idx }
            .toMap()

        val negTagWeights = HashMap<String, Double>()
        val negArtistWeights = HashMap<String, Double>()
        val bouncedIds = HashSet<String>()
        val protectedTags = HashSet<String>()

        for (seed in bounceSeeds) {
            val cleanId = seed.submissionId?.trim()?.takeIf { it.isNotEmpty() }
            if (seed.engaged || (cleanId != null && cleanId in positiveStrongIds)) continue
            if (cleanId != null) bouncedIds.add(cleanId)

            val bounceTs = seed.interactedAtMs?.takeIf { it > 0L } ?: nowMs
            val days = max(0.0, (nowMs - bounceTs).toDouble() / MS_PER_DAY)
            val bounceDecay = LocalRecommendationEngine.decay(days, LocalRecommendationEngine.BOUNCE_HALF_LIFE_DAYS)
            val repeatBoost = 1.0 + 0.45 * (seed.bounceCount.coerceAtLeast(1) - 1).coerceAtMost(4)
            val baseNeg = LocalRecommendationEngine.BOUNCE_BASE_WEIGHT * repeatBoost * bounceDecay

            val candidates = ArrayList<Pair<String, Double>>()
            val seenLocal = HashSet<String>()
            fun collect(raw: String, scale: Double) {
                val tag = LocalRecommendationEngine.normalizeTag(raw)
                if (tag.isEmpty() || !seenLocal.add(tag)) return
                candidates.add(tag to scale)
            }
            seed.tags.forEach { collect(it, 1.0) }
            if (seed.species.isNotBlank()) LocalRecommendationEngine.extractMetadataTokens(seed.species).forEach { collect(it, 0.9) }
            if (seed.theme.isNotBlank()) LocalRecommendationEngine.extractMetadataTokens(seed.theme).forEach { collect(it, 0.8) }
            if (seed.title.isNotBlank()) LocalRecommendationEngine.extractTitleTokens(seed.title).forEach { collect(it, 0.4) }

            val specificCount = candidates.count { !LocalRecommendationEngine.isGenericTag(it.first) }.coerceIn(1, 16)
            val dilution = 1.0 / sqrt(specificCount.toDouble())
            val artistKey = LocalRecommendationEngine.canonicalArtistKey(seed.artist)
            val hasLovedContext = (topArtistRanks[artistKey] ?: 99) < 12 ||
                candidates.any { (t, _) -> (topTagRanks[t] ?: 99) < 12 }

            if (artistKey.isNotEmpty() && artistKey !in ignoredArtistSet && artistKey !in blockedArtistSet) {
                val prot = artistProtection(artistKey, topArtistRanks, artistWeights)
                val forgive = forgiveness(strongArtistTimes[artistKey], bounceTs)
                val delta = baseNeg * 0.85 * prot * forgive
                if (delta > 0.0) negArtistWeights[artistKey] = (negArtistWeights[artistKey] ?: 0.0) + delta
            }
            for ((tag, scale) in candidates) {
                if (tag in ignoredTagSet || LocalRecommendationEngine.isBlockedToken(tag, blockedTokens)) continue
                val generic = LocalRecommendationEngine.isGenericTag(tag)
                val genericMult = if (generic) GENERIC_BOUNCE_PENALTY else 1.0
                val rank = topTagRanks[tag]
                val isUnfamiliar = !generic && (blendedTagWeights[tag] ?: 0.0) <= 0.0
                val baseProt = tagProtection(tag, topTagRanks, blendedTagWeights)
                val prot = when {
                    isUnfamiliar && hasLovedContext -> 1.18
                    hasLovedContext && rank != null && rank < 12 -> baseProt * 0.8
                    else -> baseProt
                }
                val forgive = forgiveness(strongTagTimes[tag], bounceTs)
                if ((rank != null || forgive < 1.0) && !generic) protectedTags.add(tag)
                val delta = baseNeg * scale * genericMult * dilution * prot * forgive
                if (delta > 0.0) negTagWeights[tag] = (negTagWeights[tag] ?: 0.0) + delta
            }
        }

        val fatigueIds = HashMap<String, Int>()
        for (imp in impressions) {
            if (imp.clicked || imp.submissionId.isBlank()) continue
            if (imp.count >= 2) {
                fatigueIds[imp.submissionId] = max(fatigueIds[imp.submissionId] ?: 0, imp.count)
            }
            if (imp.count >= 3) {
                val days = imp.lastSeenAtMs.takeIf { it > 0L }?.let { max(0.0, (nowMs - it) / MS_PER_DAY) } ?: 0.0
                val fatigueW = 0.22 * (imp.count - 2).coerceAtMost(4) *
                    LocalRecommendationEngine.decay(days, LocalRecommendationEngine.IMPRESSION_FATIGUE_HALF_LIFE_DAYS)
                val aKey = LocalRecommendationEngine.canonicalArtistKey(imp.artist)
                if (aKey.isNotEmpty() && aKey !in ignoredArtistSet) {
                    val prot = artistProtection(aKey, topArtistRanks, artistWeights)
                    negArtistWeights[aKey] = (negArtistWeights[aKey] ?: 0.0) + fatigueW * prot
                }
                for (rawTag in imp.tags) {
                    val tag = LocalRecommendationEngine.normalizeTag(rawTag)
                    if (tag.isNotEmpty() && !LocalRecommendationEngine.isGenericTag(tag) && tag !in ignoredTagSet) {
                        val prot = tagProtection(tag, topTagRanks, blendedTagWeights)
                        negTagWeights[tag] = (negTagWeights[tag] ?: 0.0) + fatigueW * prot
                    }
                }
            }
        }

        negTagWeights.entries.removeAll { it.value < NEGATIVE_NOISE_FLOOR }
        negArtistWeights.entries.removeAll { it.value < NEGATIVE_NOISE_FLOOR }
        return NegativeResult(negTagWeights, negArtistWeights, bouncedIds, fatigueIds, protectedTags)
    }
}
