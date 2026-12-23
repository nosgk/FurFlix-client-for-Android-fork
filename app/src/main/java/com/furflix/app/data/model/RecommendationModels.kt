package com.furflix.app.data.model

import kotlinx.serialization.Serializable

/**
 * Browse tab feed presentation mode:
 * - [FOR_YOU]: on-device personalized recommendations ("猜你喜欢")
 * - [FOLLOWING]: followed artists' submissions feed (`/msg/submissions/`, "关注")
 * - [ALL]: site-wide latest submissions (`/browse/`, "最新发布")
 */
enum class BrowseFeedMode {
    FOR_YOU,
    FOLLOWING,
    ALL
}

/**
 * User-selectable exploration strength controlling how aggressively the engine injects
 * fresh, under-explored works to avoid filter bubbles.
 */
enum class ExplorationLevel(val ratio: Double, val key: String) {
    FOCUSED(0.10, "focused"),
    BALANCED(0.20, "balanced"),
    EXPLORE(0.35, "explore");

    companion object {
        fun fromKey(key: String?): ExplorationLevel =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BALANCED
    }
}

/**
 * Origin of a local on-device user-interest signal.
 *
 * Explicit saves rank highest, followed by watched artists, deep dwell (engaged reading,
 * listening, or zooming), search intent, normal visits, and [BOUNCE] (fast exit after
 * content loaded without engaging, feeding the decaying negative profile rather than positive).
 */
@Serializable
enum class RecommendationSignalSource(
    val baseWeight: Double,
    val priority: Int
) {
    DOWNLOADED(3.0, 6),
    FAVORITED(2.4, 5),
    WATCHED(2.2, 4),
    DEEP_DWELL(1.8, 3),
    SEARCH(1.2, 2),
    HISTORY(0.8, 1),
    BOUNCE(0.0, 0)
}

/**
 * Metadata category weight for FurAffinity submission signals.
 */
enum class RecommendationCategory(val weight: Double) {
    ARTIST(2.0),
    SPECIES(1.3),
    THEME(1.2),
    TAG(1.0),
    CATEGORY(0.9),
    TITLE(0.5)
}

/**
 * A single local interaction item used to build the user's on-device interest profile.
 * Stored inside `com.furflix.app.data.model` so R8 keeps its generated serializer.
 * All fields added in v2 carry defaults for seamless migration from v1 snapshots.
 */
@Serializable
data class RecommendationSeed(
    val source: RecommendationSignalSource,
    val tags: List<String> = emptyList(),
    val artist: String = "",
    val artistDisplay: String = "",
    val species: String = "",
    val theme: String = "",
    val category: String = "",
    val title: String = "",
    val submissionId: String? = null,
    val interactedAtMs: Long? = null,
    val dwellMs: Long = 0L,
    val revisitCount: Int = 1,
    val bounceCount: Int = 0,
    val engaged: Boolean = false,
    val fileType: String = "",
    val rating: String = ""
)

/**
 * Compact viewport impression entry tracking how many times a recommended submission was
 * settled on screen without being opened (powers impression fatigue and mild skip decay).
 */
@Serializable
data class ImpressionRecord(
    val submissionId: String,
    val tags: List<String> = emptyList(),
    val artist: String = "",
    val count: Int = 1,
    val lastSeenAtMs: Long = 0L,
    val clicked: Boolean = false
)

/**
 * Compact timestamped interaction event used for daily/weekly/custom-range briefs,
 * hourly heatmaps, reading-time totals, and the playful local reserve gauge.
 */
@Serializable
data class ActivitySessionEvent(
    val tsMs: Long,
    val dwellMs: Long = 0L,
    val source: RecommendationSignalSource = RecommendationSignalSource.HISTORY,
    val artist: String = "",
    val artistDisplay: String = "",
    val tags: List<String> = emptyList(),
    val species: String = "",
    val rating: String = "",
    val submissionId: String = "",
    val title: String = ""
)

/**
 * User-authored custom preference tag with fine-grained weight multiplier (`0.1` .. `5.0`).
 * Stored in `com.furflix.app.data.model` so R8 keeps its generated serializer.
 */
@Serializable
data class CustomTagPreference(
    val tag: String,
    val weight: Float = DEFAULT_WEIGHT,
    val addedAtMs: Long = 0L
) {
    fun normalizedWeight(): Float =
        if (weight.isFinite()) ((weight * 10f).toInt() / 10f).coerceIn(MIN_WEIGHT, MAX_WEIGHT) else DEFAULT_WEIGHT

    companion object {
        const val MIN_WEIGHT = 0.1f
        const val MAX_WEIGHT = 5.0f
        const val DEFAULT_WEIGHT = 1.5f
        const val MAX_CUSTOM_TAGS = 100
    }
}

/**
 * Versioned on-device container persisted in `recommendation_signals_v1.json`.
 */
@Serializable
data class RecommendationStoreState(
    val version: Int = 2,
    val seeds: List<RecommendationSeed> = emptyList(),
    val impressions: List<ImpressionRecord> = emptyList(),
    val suppressedTags: List<String> = emptyList(),
    val suppressedArtists: List<String> = emptyList(),
    val ignoredBounceTags: List<String> = emptyList(),
    val ignoredBounceArtists: List<String> = emptyList(),
    val explorationLevel: String = ExplorationLevel.BALANCED.key,
    val activityLog: List<ActivitySessionEvent> = emptyList(),
    val customTags: List<CustomTagPreference> = emptyList(),
    val reserveStatsMode: String = ReserveStatsMode.RESERVE.key
)

/**
 * Dual-horizon weighted local tag, artist, co-occurrence, and negative-feedback profile
 * computed entirely on-device.
 */
data class LocalTagProfile(
    val tagWeights: Map<String, Double>,
    val artistWeights: Map<String, Double>,
    val cooccurrence: Map<String, Map<String, Double>>,
    val signalCount: Int,
    val seenSubmissionIds: Set<String>,
    val isColdStart: Boolean,
    val shortTermTagWeights: Map<String, Double> = emptyMap(),
    val longTermTagWeights: Map<String, Double> = emptyMap(),
    val negativeTagWeights: Map<String, Double> = emptyMap(),
    val negativeArtistWeights: Map<String, Double> = emptyMap(),
    val contentTypeWeights: Map<String, Double> = emptyMap(),
    val ratingWeights: Map<String, Double> = emptyMap(),
    val speciesWeights: Map<String, Double> = emptyMap(),
    val themeWeights: Map<String, Double> = emptyMap(),
    val impressionFatigueIds: Map<String, Int> = emptyMap(),
    val bouncedSubmissionIds: Set<String> = emptySet(),
    val protectedBounceTags: Set<String> = emptySet(),
    val activeShortTermBlend: Double = LocalRecommendationEngine.SHORT_TERM_BLEND,
    val customTagKeys: Set<String> = emptySet()
) {
    /**
     * Top-N non-blocked blended seed tags ordered by descending weight, preferring specific
     * tags over high-frequency generic structural tags unless no specific tags remain.
     */
    fun topSeedTags(limit: Int = 10, preferSpecific: Boolean = true): List<String> =
        selectTopTags(tagWeights, limit, preferSpecific)

    /** Top-N short-term (5-day half-life) trending tags. */
    fun topShortTermTags(limit: Int = 10, preferSpecific: Boolean = true): List<String> =
        selectTopTags(shortTermTagWeights, limit, preferSpecific)

    /** Top-N long-term (60-day half-life) stable tags. */
    fun topLongTermTags(limit: Int = 10, preferSpecific: Boolean = true): List<String> =
        selectTopTags(longTermTagWeights, limit, preferSpecific)

    /** Top-N canonical lowercase artist slugs ordered by descending weight. */
    fun topSeedArtists(limit: Int = 6): List<String> {
        if (limit <= 0 || artistWeights.isEmpty()) return emptyList()
        return artistWeights.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { it.key }
    }

    private fun selectTopTags(
        weights: Map<String, Double>,
        limit: Int,
        preferSpecific: Boolean
    ): List<String> {
        if (limit <= 0 || weights.isEmpty()) return emptyList()
        val sorted = weights.entries.sortedWith(
            compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }
        )
        if (!preferSpecific) return sorted.take(limit).map { it.key }
        val specific = sorted
            .filterNot { LocalRecommendationEngine.isGenericTag(it.key) }
            .take(limit)
            .map { it.key }
        if (specific.size >= limit) return specific
        val remaining = sorted
            .asSequence()
            .map { it.key }
            .filter { it !in specific }
            .take(limit - specific.size)
            .toList()
        return specific + remaining
    }

    companion object {
        const val DEFAULT_COLD_START_THRESHOLD = 5
    }
}

/**
 * Multi-channel candidate recall query plan targeting FurAffinity's `/search/` GET endpoint
 * (and optional `/browse/` exploration pool).
 */
data class RecallQueryPlan(
    val query: String,
    val range: String = "all",
    val mode: String = "extended",
    val usesArtists: Boolean = false,
    val secondaryQuery: String = "",
    val secondaryRange: String = "all",
    val secondaryChannel: String = "",
    val explorationRatio: Double = ExplorationLevel.BALANCED.ratio
)

/**
 * Multi-select submission content type filter for the local "For you" recommendation bar.
 * Empty selection means all types enabled (unrestricted diverse feed).
 */
enum class RecommendationTypeFilter(val key: String) {
    ART("art"),
    STORY("story"),
    POETRY("poetry"),
    MUSIC("music"),
    FLASH("flash"),
    PHOTO("photo"),
    VIDEO("video");

    companion object {
        fun applyToSearchFilters(
            base: SearchFilters,
            selected: Set<RecommendationTypeFilter>
        ): SearchFilters {
            val allEnabled = selected.isEmpty() || selected.size == entries.size
            return base.copy(
                typeArt = allEnabled || ART in selected,
                typeStory = allEnabled || STORY in selected,
                typePoetry = allEnabled || POETRY in selected,
                typeMusic = allEnabled || MUSIC in selected,
                typeFlash = allEnabled || FLASH in selected,
                typePhoto = allEnabled || PHOTO in selected,
                typeVideo = allEnabled || VIDEO in selected
            )
        }
    }
}

/**
 * Date range preset for the local "For you" recommendation bar.
 * FA `/search/` natively accepts `all`, `3days`, `1year`, and `manual` (`range_from`/`range_to`);
 * 15-day and 31-day presets map cleanly to `manual` with computed ISO date bounds.
 */
enum class RecommendationDateRangePreset(val key: String) {
    ALL("all"),
    DAYS_3("3days"),
    DAYS_15("15days"),
    DAYS_31("31days"),
    YEAR_1("1year"),
    CUSTOM("custom");

    companion object {
        fun fromKey(key: String?): RecommendationDateRangePreset =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ALL
    }
}

data class RecommendationDateRange(
    val preset: RecommendationDateRangePreset = RecommendationDateRangePreset.ALL,
    val customFrom: String = "",
    val customTo: String = ""
) {
    val isActive: Boolean
        get() = when (preset) {
            RecommendationDateRangePreset.ALL -> false
            RecommendationDateRangePreset.CUSTOM ->
                DATE_RE.matches(customFrom.trim()) || DATE_RE.matches(customTo.trim())
            else -> true
        }

    fun normalized(): RecommendationDateRange {
        if (preset != RecommendationDateRangePreset.CUSTOM) {
            return copy(customFrom = "", customTo = "")
        }
        val cleanFrom = customFrom.trim().takeIf { DATE_RE.matches(it) }.orEmpty()
        val cleanTo = customTo.trim().takeIf { DATE_RE.matches(it) }.orEmpty()
        if (cleanFrom.isEmpty() && cleanTo.isEmpty()) {
            return ALL
        }
        return if (cleanFrom.isNotEmpty() && cleanTo.isNotEmpty() && cleanFrom > cleanTo) {
            copy(customFrom = cleanTo, customTo = cleanFrom)
        } else {
            copy(customFrom = cleanFrom, customTo = cleanTo)
        }
    }

    fun applyToSearchFilters(
        base: SearchFilters,
        today: java.time.LocalDate = java.time.LocalDate.now()
    ): SearchFilters {
        val clean = normalized()
        return when (clean.preset) {
            RecommendationDateRangePreset.ALL -> base.copy(
                range = "all",
                rangeFrom = "",
                rangeTo = ""
            )
            RecommendationDateRangePreset.DAYS_3 -> base.copy(
                range = "3days",
                rangeFrom = "",
                rangeTo = ""
            )
            RecommendationDateRangePreset.DAYS_15 -> base.copy(
                range = "manual",
                rangeFrom = today.minusDays(15).toString(),
                rangeTo = today.toString()
            )
            RecommendationDateRangePreset.DAYS_31 -> base.copy(
                range = "manual",
                rangeFrom = today.minusDays(31).toString(),
                rangeTo = today.toString()
            )
            RecommendationDateRangePreset.YEAR_1 -> base.copy(
                range = "1year",
                rangeFrom = "",
                rangeTo = ""
            )
            RecommendationDateRangePreset.CUSTOM -> base.copy(
                range = "manual",
                rangeFrom = clean.customFrom,
                rangeTo = clean.customTo
            )
        }
    }

    fun contextKeyToken(): String {
        val clean = normalized()
        return when (clean.preset) {
            RecommendationDateRangePreset.CUSTOM -> "custom:${clean.customFrom}..${clean.customTo}"
            else -> clean.preset.key
        }
    }

    companion object {
        val ALL = RecommendationDateRange()
        private val DATE_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    }
}

/**
 * Optional local metadata enrichment (e.g. from cached detail pages or [CardStats])
 * for FurAffinity listing items, whose HTML figures omit tags, species, and fav counts.
 */
data class CandidateMetadata(
    val tags: List<String> = emptyList(),
    val species: String = "",
    val theme: String = "",
    val category: String = "",
    val favorites: Int = 0,
    val fileType: String = ""
)

/**
 * Immutable UI summary of the current on-device "For you" feed session.
 */
data class RecommendationFeedStatus(
    val isActive: Boolean = false,
    val isColdStart: Boolean = true,
    val signalCount: Int = 0,
    val coldStartThreshold: Int = LocalTagProfile.DEFAULT_COLD_START_THRESHOLD,
    val topTags: List<String> = emptyList(),
    val usingFallbackBrowse: Boolean = false,
    val explorationRatio: Double = ExplorationLevel.BALANCED.ratio
)

/** Single weighted entry rendered in the transparent user-profile screen. */
data class WeightedTerm(
    val key: String,
    val score: Double,
    val normalized: Float,
    val secondaryNormalized: Float = 0f,
    val isShortTermHot: Boolean = false,
    val isCustom: Boolean = false
)

/** Aggregated count and multiplier for one signal source. */
data class SignalSourceCount(
    val source: RecommendationSignalSource,
    val count: Int,
    val weightMultiplier: Double
)

/** Playful local stamina/reserve gauge tier. */
enum class ReserveTier { FULL, HIGH, MEDIUM, LOW, SAGE }

/** Deterministic local estimate powering the Battery-Guru-style reserve/discipline/burst telemetry card. */
data class ReserveStatus(
    val percent: Int = 100,
    val currentMl: Int = CAPACITY_ML,
    val capacityMl: Int = CAPACITY_ML,
    val isDraining: Boolean = false,
    val hoursToFull: Float = 0f,
    val todayDrainCount: Int = 0,
    val todayDrainPercent: Int = 0,
    val todayDwellMs: Long = 0L,
    val hourlyLevels: List<Float> = List(24) { 1f },
    val hourlyDrains: List<Float> = List(24) { 0f },
    val tier: ReserveTier = ReserveTier.FULL,
    val mode: ReserveStatsMode = ReserveStatsMode.RESERVE,
    val overflowPercent: Int = percent,
    val cleanStreakHours: Float = 0f,
    val temptationResistedCount: Int = 0,
    val peakCombo: Float = 1f,
    val todayOutputMl: Int = 0
) {
    companion object {
        const val CAPACITY_ML = 450
    }
}

/** Grade badge shown in daily/weekly/custom-range profile briefs. */
enum class BriefGrade { S, A, B, C, IDLE }

/** Preset date range selectors for the Brief sub-page. */
enum class BriefRangePreset { TODAY, WEEK, MONTH, CUSTOM }

/** Single day bar for the 10-day history chart and brief breakdowns. */
data class DailyActivityBar(
    val dayEpoch: Long,
    val dayOfWeekIso: Int,
    val views: Int = 0,
    val saved: Int = 0,
    val dwellMs: Long = 0L,
    val drainPercent: Int = 0
)

/** Per-artist aggregated engagement stats (supports real display name & avatar lookup). */
data class RankedArtistStat(
    val slug: String,
    val displayName: String,
    val count: Int,
    val favCount: Int,
    val dwellMs: Long,
    val sharePercent: Int,
    val normalized: Float
)

/** Per-tag aggregated engagement stats. */
data class RankedTagStat(
    val tag: String,
    val count: Int,
    val dwellMs: Long,
    val sharePercent: Int,
    val normalized: Float
)

/** Aggregated report computed on demand for Today / Week / Month / Custom date ranges. */
data class ProfileBriefReport(
    val startDayEpoch: Long,
    val endDayEpoch: Long,
    val score: Int = 0,
    val grade: BriefGrade = BriefGrade.IDLE,
    val totalDwellMs: Long = 0L,
    val avgDwellMs: Long = 0L,
    val sessionCount: Int = 0,
    val activeDays: Int = 0,
    val totalDays: Int = 1,
    val favoritesCount: Int = 0,
    val downloadsCount: Int = 0,
    val viewsCount: Int = 0,
    val bounceCount: Int = 0,
    val adultCount: Int = 0,
    val matureCount: Int = 0,
    val generalCount: Int = 0,
    val heatmap: List<List<Float>> = emptyList(),
    val heatmapDayEpochs: List<Long> = emptyList(),
    val peakHour: Int = -1,
    val peakHourSharePercent: Int = 0,
    val topArtists: List<RankedArtistStat> = emptyList(),
    val topTags: List<RankedTagStat> = emptyList(),
    val topSpecies: List<Pair<String, Int>> = emptyList(),
    val dailyBars: List<DailyActivityBar> = emptyList()
)

/**
 * Full transparent snapshot consumed by the Material You 3 "User Profile" dashboard
 * and its drill-down detail sub-pages.
 */
data class RecommendationProfileInsight(
    val isColdStart: Boolean = true,
    val maturityPercent: Int = 0,
    val signalCount: Int = 0,
    val positiveSignalCount: Int = 0,
    val storedSeedCount: Int = 0,
    /** `0` denotes unlimited storage managed by the Local Cache Limit database budget. */
    val maxStoreCapacity: Int = 0,
    val dbSizeBytes: Long = 0L,
    val coldStartThreshold: Int = LocalTagProfile.DEFAULT_COLD_START_THRESHOLD,
    val diversityScore: Float = 0f,
    val avgDwellMs: Long = 0L,
    val deepDwellCount: Int = 0,
    val bounceCount: Int = 0,
    val viewedCount: Int = 0,
    val bounceRate: Float = 0f,
    val recentPositiveCount: Int = 0,
    val recentDeepCount: Int = 0,
    val shortTermSharePercent: Int = 0,
    val recentNewTagCount: Int = 0,
    val totalUniqueTagCount: Int = 0,
    val trackedImpressionCount: Int = 0,
    val fatiguedPostCount: Int = 0,
    val activityBuckets: List<Float> = List(16) { 0f },
    val activityCounts: List<Int> = List(16) { 0 },
    val shortTermSparkline: List<Float> = List(12) { 0f },
    val bounceSparkline: List<Float> = List(12) { 0f },
    val dwellHistogram: List<Int> = List(5) { 0 },
    val sourceCounts: List<SignalSourceCount> = emptyList(),
    val topTags: List<WeightedTerm> = emptyList(),
    val shortTermTags: List<WeightedTerm> = emptyList(),
    val longTermTags: List<WeightedTerm> = emptyList(),
    val topArtists: List<WeightedTerm> = emptyList(),
    val topSpecies: List<WeightedTerm> = emptyList(),
    val topThemes: List<WeightedTerm> = emptyList(),
    val contentTypes: List<WeightedTerm> = emptyList(),
    val negativeTags: List<WeightedTerm> = emptyList(),
    val suppressedTags: List<String> = emptyList(),
    val negativeArtists: List<WeightedTerm> = emptyList(),
    val suppressedArtists: List<String> = emptyList(),
    val mutedWordCount: Int = 0,
    val blockedArtistCount: Int = 0,
    val recallPlan: RecallQueryPlan = RecallQueryPlan(query = ""),
    val explorationLevel: ExplorationLevel = ExplorationLevel.BALANCED,
    val hasAnyStoredData: Boolean = false,
    val totalDwellMs: Long = 0L,
    val todayDwellMs: Long = 0L,
    val weekDwellMs: Long = 0L,
    val todayPositiveCount: Int = 0,
    val streakDays: Int = 0,
    val peakHour: Int = -1,
    val adultSharePercent: Int = 0,
    val activeShortTermBlendPercent: Int = 38,
    val protectedBounceCount: Int = 0,
    val ignoredBounceCount: Int = 0,
    val reserve: ReserveStatus = ReserveStatus(),
    val reserveStatsMode: ReserveStatsMode = ReserveStatsMode.RESERVE,
    val customTags: List<CustomTagPreference> = emptyList(),
    val tenDayBars: List<DailyActivityBar> = emptyList(),
    val weekBriefScore: Int = 0,
    val weekBriefGrade: BriefGrade = BriefGrade.IDLE,
    val weekBriefSavedCount: Int = 0,
    val weekBriefViewsCount: Int = 0,
    val weekBriefTopArtist: String = "",
    val weekBriefTopTag: String = "",
    val weekBriefStartEpoch: Long = 0L,
    val weekBriefEndEpoch: Long = 0L,
    val artistStats: Map<String, RankedArtistStat> = emptyMap(),
    val tagStats: Map<String, RankedTagStat> = emptyMap(),
    val allEvents: List<ActivitySessionEvent> = emptyList()
)
