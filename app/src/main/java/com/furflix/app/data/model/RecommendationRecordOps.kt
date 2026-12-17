package com.furflix.app.data.model

import kotlin.math.max

/**
 * Pure immutable record-mutation helpers for on-device recommendation signals and
 * viewport impressions. Kept separate from [LocalRecommendationEngine] so each file
 * stays concise; callers may invoke either directly or through the engine facade.
 */
object RecommendationRecordOps {

    const val MAX_STORED_TAGS_PER_RECORD = 16
    const val MAX_STORED_RECORDS = 300
    const val MAX_IMPRESSION_RECORDS = 400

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
            RecommendationSeed(
                source = chosenSource,
                tags = mergeTagLists(incoming.tags, previous.tags),
                artist = incoming.artist.ifBlank { previous.artist },
                species = incoming.species.ifBlank { previous.species },
                theme = incoming.theme.ifBlank { previous.theme },
                category = incoming.category.ifBlank { previous.category },
                title = incoming.title.ifBlank { previous.title },
                submissionId = incomingId,
                interactedAtMs = max(incoming.interactedAtMs ?: 0L, previous.interactedAtMs ?: 0L).takeIf { it > 0L },
                dwellMs = previous.dwellMs + incoming.dwellMs,
                revisitCount = max(1, previous.revisitCount + 1),
                bounceCount = previous.bounceCount + incoming.bounceCount,
                engaged = previous.engaged || incoming.engaged,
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
        val anyEngaged = engaged || (previous?.engaged == true) ||
            previous?.source == RecommendationSignalSource.DOWNLOADED ||
            previous?.source == RecommendationSignalSource.FAVORITED
        val isBounce = !anyEngaged && totalDwell < LocalRecommendationEngine.BOUNCE_THRESHOLD_MS
        val isDeep = totalDwell >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS || (engaged && !isBounce)

        val prevSource = previous?.source
        val nextSource = when {
            prevSource == RecommendationSignalSource.DOWNLOADED || prevSource == RecommendationSignalSource.FAVORITED -> prevSource
            isBounce -> RecommendationSignalSource.BOUNCE
            isDeep -> RecommendationSignalSource.DEEP_DWELL
            prevSource != null && prevSource.priority > RecommendationSignalSource.HISTORY.priority -> prevSource
            else -> RecommendationSignalSource.HISTORY
        }
        val next = RecommendationSeed(
            source = nextSource,
            tags = if (previous != null) mergeTagLists(base.tags, previous.tags) else base.tags,
            artist = base.artist.ifBlank { previous?.artist.orEmpty() },
            species = base.species.ifBlank { previous?.species.orEmpty() },
            theme = base.theme.ifBlank { previous?.theme.orEmpty() },
            category = base.category.ifBlank { previous?.category.orEmpty() },
            title = base.title.ifBlank { previous?.title.orEmpty() },
            submissionId = cleanId,
            interactedAtMs = max(nowMs, previous?.interactedAtMs ?: 0L),
            dwellMs = totalDwell,
            revisitCount = max(1, previous?.revisitCount ?: 1),
            bounceCount = (previous?.bounceCount ?: 0) + if (isBounce) 1 else 0,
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
