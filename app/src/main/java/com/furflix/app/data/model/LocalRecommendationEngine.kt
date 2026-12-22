package com.furflix.app.data.model

import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure on-device recommendation engine for FurAffinity (zero Android framework imports,
 * zero external telemetry).
 *
 * Implements a multi-stage recommendation pipeline:
 * 1. **Dual-horizon profiling**: blends fast short-term (5-day half-life) and slow long-term
 *    (60-day half-life) positive weights weighted by explicit intent, foreground dwell-time
 *    curve, repeat visits, and 2nd-order tag co-occurrence.
 * 2. **Negative feedback & fatigue**: tracks fast bounces (`< 2.8s` after content loaded
 *    without engaging, 14-day half-life forgiveness), repeated unclicked viewport impressions
 *    (7-day half-life fatigue), and reversible user-suppressed tags/artists, while always
 *    enforcing `mutedWords` and `blockedArtists` at highest priority.
 * 3. **Multi-channel recall**: emits a primary Sphinx extended query with `sessionSalt`
 *    slot rotation for fresh refreshes plus an optional secondary channel (short-term shift,
 *    artist affinity, or `/browse/` exploration pool).
 * 4. **Scoring & greedy scatter re-ranking**: combines positive similarity, co-occurrence,
 *    artist/type affinity, capped popularity, freshness, UCB exploration, and negative/fatigue
 *    penalties, followed by sliding-window artist + tag-overlap diversification and smooth
 *    exploration interleaving.
 */
object LocalRecommendationEngine {

    const val LONG_TERM_HALF_LIFE_DAYS = 60.0
    const val SHORT_TERM_HALF_LIFE_DAYS = 5.0
    const val BOUNCE_HALF_LIFE_DAYS = 10.0
    const val IMPRESSION_FATIGUE_HALF_LIFE_DAYS = 7.0
    const val LONG_TERM_BLEND = 0.62
    const val SHORT_TERM_BLEND = 0.38
    const val BOUNCE_BASE_WEIGHT = 1.15
    const val CUSTOM_TAG_BASE_SCALE = 3.5

    const val MIN_VALID_DWELL_MS = 400L
    const val BOUNCE_THRESHOLD_MS = 2_800L
    const val DEEP_DWELL_THRESHOLD_MS = 15_000L
    const val MAX_DWELL_PER_SESSION_MS = 180_000L

    private const val MS_PER_DAY = 86_400_000.0
    private const val GENERIC_TAG_PENALTY = 0.25
    private const val MAX_COOCCUR_TAGS_PER_SEED = 15
    private const val MAX_COOCCUR_SEEDS = 2_000
    private const val MIN_COOCCUR_DECAY = 0.08
    private const val COOCCUR_SCALE = 0.18
    private const val ARTIST_AFFINITY_SCALE = 1.1
    private const val TYPE_AFFINITY_SCALE = 0.25
    private const val POPULARITY_PRIOR_SCALE = 0.14
    private const val POPULARITY_PRIOR_CAP = 0.85
    private const val FRESHNESS_PRIOR_SCALE = 0.05
    private const val NON_ART_DIVERSITY_BONUS = 0.14
    private const val TYPE_DIVERSITY_PENALTY = 0.22
    private const val ADJACENT_TYPE_PENALTY = 0.26
    private const val NEGATIVE_TAG_PENALTY_SCALE = 0.95
    private const val NEGATIVE_ARTIST_PENALTY_SCALE = 0.90
    private const val SUPPRESSED_PENALTY = 3.5
    private const val BOUNCED_POST_PENALTY = 2.5
    private const val IMPRESSION_FATIGUE_SCALE = 0.45
    private const val ARTIST_DIVERSITY_PENALTY = 0.35
    private const val ADJACENT_ARTIST_PENALTY = 0.55
    private const val ADJACENT_TAG_OVERLAP_PENALTY = 0.20
    private const val MAX_STORED_RECORDS = RecommendationRecordOps.MAX_STORED_RECORDS
    private const val MAX_IMPRESSION_RECORDS = RecommendationRecordOps.MAX_IMPRESSION_RECORDS
    private const val CORE_ROTATION_ANCHORS = 4

    const val CHANNEL_SHORT_TERM = "short_term"
    const val CHANNEL_ARTIST = "artist"
    const val CHANNEL_EXPLORE_BROWSE = "explore_browse"

    private val SAFE_QUERY_TAG_REGEX = Regex("""^[a-z0-9][a-z0-9_-]{1,31}$""")
    private val SAFE_ARTIST_SLUG_REGEX = Regex("""^[a-z0-9][a-z0-9.-]{0,39}$""")
    private val SPLIT_WHITESPACE_REGEX = Regex("""\s+""")
    private val TITLE_TOKEN_REGEX = Regex("""[a-z0-9_]{3,28}""")
    private val COMMENT_SUFFIX_REGEX = Regex("""\s#.*$""")
    private val LEADING_TILDE_HASH_REGEX = Regex("""^[~#]+""")
    private val PURE_DIGITS_REGEX = Regex("""^\d+$""")
    private val FIELD_DIRECTIVES = setOf("@keywords", "@title", "@message", "@lower", "@upper", "@all")

    private val AUDIO_EXTS = setOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "mid", "midi")
    private val STORY_EXTS = setOf("txt", "pdf", "doc", "docx", "rtf", "odt")
    private val VIDEO_EXTS = setOf("mp4", "webm", "mov")

    private val GENERIC_TAGS = RecommendationLexicon.GENERIC_TAGS
    private val TITLE_STOP_WORDS = RecommendationLexicon.TITLE_STOP_WORDS

    fun isGenericTag(normalizedTag: String): Boolean = normalizedTag in GENERIC_TAGS

    /** Canonical FurAffinity artist slug (matches `FurSession.canonicalFaSlug`). */
    fun canonicalArtistKey(raw: String): String =
        raw.trim().trimStart('~', '!', '@').replace("_", "").replace(" ", "").lowercase(Locale.ROOT)

    /** Normalizes a submission's coarse media type into a locale-independent key. */
    fun normalizeFileType(fileType: String, fileExt: String = "", category: String = ""): String {
        val ext = fileExt.trim().lowercase(Locale.ROOT)
        val combined = "$fileType $category".lowercase(Locale.ROOT)
        return when {
            ext in AUDIO_EXTS || combined.contains("music") || combined.contains("podcast") || combined.contains("audio") -> "music"
            ext == "swf" || combined.contains("flash") -> "flash"
            ext in VIDEO_EXTS || combined.contains("video") -> "video"
            ext in STORY_EXTS || combined.contains("story") || combined.contains("poetry") || combined.contains("writing") -> "story"
            combined.contains("photo") || combined.contains("fursuit") -> "photo"
            combined.contains("art") || combined.contains("comic") || combined.contains("sketch") ||
                combined.contains("illustration") || combined.contains("pixel") || combined.contains("craft") ||
                combined.contains("3d") || ext in setOf("png", "jpg", "jpeg", "gif", "webp") -> "art"
            else -> ""
        }
    }

    /** Smooth logarithmic dwell-time & revisit multiplier for positive interactions. */
    fun dwellMultiplier(dwellMs: Long, revisitCount: Int = 1): Double {
        val dwellFactor = if (dwellMs <= 0L) {
            1.0
        } else {
            (0.65 + 0.35 * ln(1.0 + dwellMs.toDouble() / 3_000.0)).coerceIn(0.65, 2.20)
        }
        val revisitFactor = (1.0 + 0.25 * ln(revisitCount.coerceAtLeast(1).toDouble())).coerceAtMost(1.75)
        return dwellFactor * revisitFactor
    }

    /** Normalizes a raw tag/keyword into a lowercase token; returns empty if unusable. */
    fun normalizeTag(raw: String): String {
        val cleaned = raw.trim()
            .lowercase(Locale.ROOT)
            .replace(LEADING_TILDE_HASH_REGEX, "")
            .replace(' ', '_')
            .trim('_')
        if (cleaned.length < 2) return ""
        if (cleaned.startsWith("-") || cleaned.startsWith("!") || cleaned.startsWith("@")) return ""
        if (cleaned.any { it == ':' || it == '*' || it == '/' || it == '(' || it == ')' || it == '"' || it == '|' }) {
            return ""
        }
        if (PURE_DIGITS_REGEX.matches(cleaned)) return ""
        return cleaned
    }

    /** Extracts lightweight, non-stopword alphanumeric tokens from a submission title. */
    fun extractTitleTokens(title: String): List<String> {
        if (title.isBlank()) return emptyList()
        val lower = title.lowercase(Locale.ROOT)
        val out = LinkedHashSet<String>()
        for (match in TITLE_TOKEN_REGEX.findAll(lower)) {
            val token = match.value.trim('_')
            if (token.length < 3 || PURE_DIGITS_REGEX.matches(token)) continue
            if (token in TITLE_STOP_WORDS || token in GENERIC_TAGS) continue
            out.add(token)
        }
        return out.toList()
    }

    /** Extracts clean positive search tokens, ignoring URLs, pure IDs, `@user`, directives, and negations. */
    fun extractSearchTokens(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.contains("://") || trimmed.startsWith("furaffinity.net", ignoreCase = true)) return emptyList()
        if (PURE_DIGITS_REGEX.matches(trimmed)) return emptyList()
        val out = LinkedHashSet<String>()
        for (raw in trimmed.split(SPLIT_WHITESPACE_REGEX)) {
            val clean = raw.trim().trim('(', ')', '"', ',')
            if (clean.isEmpty()) continue
            val lower = clean.lowercase(Locale.ROOT)
            if (lower in FIELD_DIRECTIVES || lower == "or" || lower == "and" || lower == "|" || lower == "&") continue
            if (lower.startsWith("@") || lower.startsWith("-") || lower.startsWith("!")) continue
            val tag = normalizeTag(lower)
            if (tag.isNotEmpty() && tag !in TITLE_STOP_WORDS) out.add(tag)
        }
        return out.toList()
    }

    /** Extracts lowercase denylist phrases/tokens from user-configured muted words. */
    fun extractBlockedTokens(mutedWords: Collection<String>): Set<String> {
        if (mutedWords.isEmpty()) return emptySet()
        val blocked = LinkedHashSet<String>()
        for (rawRule in mutedWords) {
            val trimmed = rawRule.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val rule = trimmed.replace(COMMENT_SUFFIX_REGEX, "").trim()
                .replace(LEADING_TILDE_HASH_REGEX, "")
                .trim()
            if (rule.isEmpty() || rule.startsWith("-") || rule.startsWith("!")) continue
            val lowerRule = rule.lowercase(Locale.ROOT)
            blocked.add(lowerRule)
            val underscored = lowerRule.replace(SPLIT_WHITESPACE_REGEX, "_")
            if (underscored != lowerRule) blocked.add(underscored)
        }
        return blocked
    }

    /** Extracts canonical lowercase artist slugs from blocked artist entries. */
    fun extractBlockedArtists(blockedArtists: Collection<String>): Set<String> =
        if (blockedArtists.isEmpty()) emptySet()
        else blockedArtists.mapNotNull { canonicalArtistKey(it).takeIf { k -> k.isNotEmpty() } }.toSet()

    /**
     * Builds a dual-horizon [LocalTagProfile] from local [seeds] and optional [impressions],
     * excluding blocked/suppressed terms from positive weights and feeding bounces & repeated
     * unclicked impressions into decaying negative weights.
     */
    fun buildProfile(
        seeds: Iterable<RecommendationSeed>,
        mutedWords: Collection<String> = emptyList(),
        blockedArtists: Collection<String> = emptyList(),
        coldStartThreshold: Int = LocalTagProfile.DEFAULT_COLD_START_THRESHOLD,
        nowMs: Long = System.currentTimeMillis(),
        impressions: Iterable<ImpressionRecord> = emptyList(),
        suppressedTags: Collection<String> = emptyList(),
        suppressedArtists: Collection<String> = emptyList(),
        ignoredBounceTags: Collection<String> = emptyList(),
        ignoredBounceArtists: Collection<String> = emptyList(),
        customTags: Collection<CustomTagPreference> = emptyList()
    ): LocalTagProfile {
        val blockedTokens = extractBlockedTokens(mutedWords)
        val blockedArtistSet = extractBlockedArtists(blockedArtists)
        val suppressedTagSet = suppressedTags.mapNotNull { normalizeTag(it).takeIf { t -> t.isNotEmpty() } }.toSet()
        val suppressedArtistSet = suppressedArtists.mapNotNull { canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() } }.toSet()
        val ignoredTagSet = ignoredBounceTags.mapNotNull { normalizeTag(it).takeIf { t -> t.isNotEmpty() } }.toSet()
        val ignoredArtistSet = ignoredBounceArtists.mapNotNull { canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() } }.toSet()

        val longTagWeights = HashMap<String, Double>()
        val shortTagWeights = HashMap<String, Double>()
        val artistWeights = HashMap<String, Double>()
        val cooccur = HashMap<String, HashMap<String, Double>>()
        val typeWeights = HashMap<String, Double>()
        val ratingWeights = HashMap<String, Double>()
        val speciesWeights = HashMap<String, Double>()
        val themeWeights = HashMap<String, Double>()
        val seenIds = HashSet<String>()
        val positiveStrongIds = HashSet<String>()
        val strongTagTimes = HashMap<String, MutableList<Long>>()
        val strongArtistTimes = HashMap<String, MutableList<Long>>()
        fun recordTop2Timestamp(map: HashMap<String, MutableList<Long>>, key: String, ts: Long) {
            val list = map[key]
            if (list == null) {
                val created = ArrayList<Long>(2)
                created.add(ts)
                map[key] = created
            } else if (list.size == 1) {
                if (ts >= list[0]) {
                    list.add(0, ts)
                } else {
                    list.add(ts)
                }
            } else if (ts > list[0]) {
                list[1] = list[0]
                list[0] = ts
            } else if (ts > list[1]) {
                list[1] = ts
            }
        }
        val bounceSeeds = ArrayList<RecommendationSeed>()
        var signalCount = 0
        var cooccurBudgetRemaining = MAX_COOCCUR_SEEDS

        for (seed in seeds) {
            val cleanId = seed.submissionId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanId != null) seenIds.add(cleanId)

            if (seed.source == RecommendationSignalSource.BOUNCE) {
                bounceSeeds.add(seed)
                continue
            }

            val seedTs = seed.interactedAtMs?.takeIf { it > 0L }
            val days = seedTs?.let { ts -> max(0.0, (nowMs - ts).toDouble() / MS_PER_DAY) } ?: 0.0
            val artistKey = canonicalArtistKey(seed.artist)
            val isStrong = seed.engaged ||
                seed.source == RecommendationSignalSource.DOWNLOADED ||
                seed.source == RecommendationSignalSource.FAVORITED ||
                seed.source == RecommendationSignalSource.DEEP_DWELL
            if (isStrong && cleanId != null) positiveStrongIds.add(cleanId)
            val effectiveTs = seedTs ?: nowMs

            signalCount++
            val longDecay = decay(days, LONG_TERM_HALF_LIFE_DAYS)
            val shortDecay = decay(days, SHORT_TERM_HALF_LIFE_DAYS)
            val blendDecay = LONG_TERM_BLEND * longDecay + SHORT_TERM_BLEND * shortDecay
            val engagementMult = dwellMultiplier(seed.dwellMs, seed.revisitCount)

            if (artistKey.isNotEmpty() &&
                artistKey !in blockedArtistSet &&
                artistKey !in suppressedArtistSet &&
                !isBlockedToken(artistKey, blockedTokens)
            ) {
                val artistW = seed.source.baseWeight * RecommendationCategory.ARTIST.weight * engagementMult * blendDecay
                artistWeights[artistKey] = (artistWeights[artistKey] ?: 0.0) + artistW
                if (isStrong) recordTop2Timestamp(strongArtistTimes, artistKey, effectiveTs)
            }

            val mediaType = seed.fileType.ifBlank { normalizeFileType("", "", seed.category) }
            if (mediaType.isNotEmpty()) {
                typeWeights[mediaType] = (typeWeights[mediaType] ?: 0.0) + seed.source.baseWeight * engagementMult * blendDecay
            }
            if (seed.rating.isNotBlank()) {
                val rKey = seed.rating.trim().lowercase(Locale.ROOT)
                ratingWeights[rKey] = (ratingWeights[rKey] ?: 0.0) + seed.source.baseWeight * blendDecay
            }

            // Deduplicate per-seed by keeping the strongest category weight per unique tag.
            val seedTagBase = HashMap<String, Double>()
            fun accumulate(raw: String, category: RecommendationCategory) {
                val tag = normalizeTag(raw)
                if (tag.isEmpty() || tag in suppressedTagSet || isBlockedToken(tag, blockedTokens)) return
                val genericPenalty = if (isGenericTag(tag)) GENERIC_TAG_PENALTY else 1.0
                val baseW = seed.source.baseWeight * category.weight * genericPenalty * engagementMult
                val prev = seedTagBase[tag]
                if (prev == null || baseW > prev) seedTagBase[tag] = baseW
            }

            seed.tags.forEach { accumulate(it, RecommendationCategory.TAG) }
            if (seed.species.isNotBlank()) {
                for (tok in extractMetadataTokens(seed.species)) {
                    accumulate(tok, RecommendationCategory.SPECIES)
                    if (tok !in suppressedTagSet && !isBlockedToken(tok, blockedTokens)) {
                        speciesWeights[tok] = (speciesWeights[tok] ?: 0.0) + seed.source.baseWeight * blendDecay
                    }
                }
            }
            if (seed.theme.isNotBlank()) {
                for (tok in extractMetadataTokens(seed.theme)) {
                    accumulate(tok, RecommendationCategory.THEME)
                    if (tok !in suppressedTagSet && !isBlockedToken(tok, blockedTokens)) {
                        themeWeights[tok] = (themeWeights[tok] ?: 0.0) + seed.source.baseWeight * blendDecay
                    }
                }
            }
            if (seed.category.isNotBlank()) {
                extractMetadataTokens(seed.category).forEach { accumulate(it, RecommendationCategory.CATEGORY) }
            }
            // Skip regex title tokenization on ancient (>1yr) negligible-weight seeds to keep unlimited history O(N) fast.
            if (seed.title.isNotBlank() && blendDecay >= 0.005) {
                extractTitleTokens(seed.title).forEach { accumulate(it, RecommendationCategory.TITLE) }
            }

            if (seedTagBase.isNotEmpty()) {
                val blendedLocal = ArrayList<Pair<String, Double>>(seedTagBase.size)
                for ((tag, baseW) in seedTagBase) {
                    val lw = baseW * longDecay
                    val sw = baseW * shortDecay
                    longTagWeights[tag] = (longTagWeights[tag] ?: 0.0) + lw
                    shortTagWeights[tag] = (shortTagWeights[tag] ?: 0.0) + sw
                    if (isStrong) recordTop2Timestamp(strongTagTimes, tag, effectiveTs)
                    blendedLocal.add(tag to (LONG_TERM_BLEND * lw + SHORT_TERM_BLEND * sw))
                }
                if (cooccurBudgetRemaining > 0 && blendDecay >= MIN_COOCCUR_DECAY && blendedLocal.size >= 2) {
                    cooccurBudgetRemaining--
                    val topLocal = blendedLocal
                        .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
                        .take(MAX_COOCCUR_TAGS_PER_SEED)
                    for (i in topLocal.indices) {
                        val (tagA, wA) = topLocal[i]
                        for (j in i + 1 until topLocal.size) {
                            val (tagB, wB) = topLocal[j]
                            val pairW = sqrt(wA * wB)
                            val mapA = cooccur.getOrPut(tagA) { HashMap() }
                            val mapB = cooccur.getOrPut(tagB) { HashMap() }
                            mapA[tagB] = (mapA[tagB] ?: 0.0) + pairW
                            mapB[tagA] = (mapB[tagA] ?: 0.0) + pairW
                        }
                    }
                }
            }
        }

        // Inject user-managed custom preference tags (never time-decayed; always obeys hard denylist & suppressions).
        val customTagKeys = HashSet<String>()
        for (pref in customTags) {
            val tag = normalizeTag(pref.tag)
            if (tag.isEmpty() || tag in suppressedTagSet || isBlockedToken(tag, blockedTokens)) continue
            val contribution = pref.normalizedWeight().toDouble() * CUSTOM_TAG_BASE_SCALE
            if (contribution <= 0.0) continue
            customTagKeys.add(tag)
            longTagWeights[tag] = (longTagWeights[tag] ?: 0.0) + contribution
            shortTagWeights[tag] = (shortTagWeights[tag] ?: 0.0) + contribution
        }

        val shortBlend = RecommendationFeedbackMath.adaptiveShortBlend(longTagWeights, shortTagWeights, signalCount)
        val longBlend = 1.0 - shortBlend
        val blendedTagWeights = HashMap<String, Double>(longTagWeights.size)
        for ((tag, lw) in longTagWeights) {
            val sw = shortTagWeights[tag] ?: 0.0
            blendedTagWeights[tag] = RecommendationFeedbackMath.softCap(
                longBlend * lw + shortBlend * sw,
                RecommendationFeedbackMath.TAG_SATURATION_KNEE
            )
        }
        val cappedArtistWeights = HashMap<String, Double>(artistWeights.size)
        for ((artist, aw) in artistWeights) {
            cappedArtistWeights[artist] = RecommendationFeedbackMath.softCap(
                aw,
                RecommendationFeedbackMath.ARTIST_SATURATION_KNEE
            )
        }

        // Pass 2: leaderboard-protected, diluted, forgiveness-aware bounce & impression fatigue.
        val negative = RecommendationFeedbackMath.computeNegativeFeedback(
            bounceSeeds = bounceSeeds,
            impressions = impressions,
            positiveStrongIds = positiveStrongIds,
            blendedTagWeights = blendedTagWeights,
            artistWeights = cappedArtistWeights,
            strongTagTimes = strongTagTimes,
            strongArtistTimes = strongArtistTimes,
            blockedTokens = blockedTokens,
            blockedArtistSet = blockedArtistSet,
            ignoredTagSet = ignoredTagSet + customTagKeys,
            ignoredArtistSet = ignoredArtistSet,
            nowMs = nowMs
        )

        val threshold = coldStartThreshold.coerceAtLeast(1)
        val hasCustomSeeds = customTagKeys.isNotEmpty()
        val isColdStart = (!hasCustomSeeds && signalCount < threshold) ||
            (blendedTagWeights.isEmpty() && cappedArtistWeights.isEmpty())
        return LocalTagProfile(
            tagWeights = blendedTagWeights,
            artistWeights = cappedArtistWeights,
            cooccurrence = cooccur,
            signalCount = signalCount,
            seenSubmissionIds = seenIds,
            isColdStart = isColdStart,
            shortTermTagWeights = shortTagWeights,
            longTermTagWeights = longTagWeights,
            negativeTagWeights = negative.negTagWeights,
            negativeArtistWeights = negative.negArtistWeights,
            contentTypeWeights = typeWeights,
            ratingWeights = ratingWeights,
            speciesWeights = speciesWeights,
            themeWeights = themeWeights,
            impressionFatigueIds = negative.fatigueIds,
            bouncedSubmissionIds = negative.bouncedIds,
            protectedBounceTags = negative.protectedTags + customTagKeys,
            activeShortTermBlend = shortBlend,
            customTagKeys = customTagKeys
        )
    }

    /**
     * Builds a multi-channel FurAffinity Sphinx extended-mode recall plan.
     * Keeps core anchor tags stable while rotating secondary slots when [sessionSalt] > 0
     * so pulling to refresh surfaces genuinely fresh slices of the user's interest graph.
     */
    fun buildRecallQuery(
        profile: LocalTagProfile,
        mutedWords: Collection<String> = emptyList(),
        blockedArtists: Collection<String> = emptyList(),
        maxTags: Int = 10,
        maxArtists: Int = 6,
        defaultRange: String = "all",
        suppressedTags: Collection<String> = emptyList(),
        suppressedArtists: Collection<String> = emptyList(),
        sessionSalt: Int = 0,
        explorationLevel: ExplorationLevel = ExplorationLevel.BALANCED
    ): RecallQueryPlan {
        val blockedTokens = extractBlockedTokens(mutedWords)
        val blockedArtistSet = extractBlockedArtists(blockedArtists)
        val suppressedTagSet = suppressedTags.mapNotNull { normalizeTag(it).takeIf { t -> t.isNotEmpty() } }.toSet()
        val suppressedArtistSet = suppressedArtists.mapNotNull { canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() } }.toSet()
        val tagLimit = maxTags.coerceAtLeast(1)
        val artistLimit = maxArtists.coerceAtLeast(1)

        val safeTagPool = profile.topSeedTags(limit = max(tagLimit * 3, 24), preferSpecific = true)
            .asSequence()
            .filter { SAFE_QUERY_TAG_REGEX.matches(it) }
            .filterNot { it in suppressedTagSet || isBlockedToken(it, blockedTokens) }
            .toList()

        val safeArtists = profile.topSeedArtists(limit = artistLimit * 2)
            .asSequence()
            .filter { SAFE_ARTIST_SLUG_REGEX.matches(it) }
            .filterNot { it in blockedArtistSet || it in suppressedArtistSet || isBlockedToken(it, blockedTokens) }
            .take(artistLimit)
            .toList()

        if (safeTagPool.isNotEmpty()) {
            val anchors = when (explorationLevel) {
                ExplorationLevel.FOCUSED -> 6
                ExplorationLevel.BALANCED -> CORE_ROTATION_ANCHORS
                ExplorationLevel.EXPLORE -> 2
            }
            val pickedTags = rotateWithAnchors(safeTagPool, tagLimit, anchors, sessionSalt)
            val clause = pickedTags.joinToString(" | ") { quoteSphinxTermIfNeeded(it) }

            val topAnchors = pickedTags.take(anchors).toSet()
            val hotShiftTags = profile.topShortTermTags(limit = 10, preferSpecific = true)
                .asSequence()
                .filter { SAFE_QUERY_TAG_REGEX.matches(it) && it !in topAnchors }
                .filterNot { it in suppressedTagSet || isBlockedToken(it, blockedTokens) }
                .take(4)
                .toList()

            val (secQuery, secRange, secChannel) = when {
                hotShiftTags.size >= 2 && sessionSalt % 3 == 1 ->
                    Triple("@keywords ${hotShiftTags.joinToString(" | ") { quoteSphinxTermIfNeeded(it) }}", "all", CHANNEL_SHORT_TERM)
                safeArtists.isNotEmpty() && sessionSalt % 2 == 0 ->
                    Triple("@lower ${safeArtists.take(4).joinToString(" | ") { quoteSphinxTermIfNeeded(it) }}", "all", CHANNEL_ARTIST)
                else ->
                    Triple("", "all", CHANNEL_EXPLORE_BROWSE)
            }
            return RecallQueryPlan(
                query = "@keywords $clause",
                range = defaultRange,
                mode = "extended",
                usesArtists = false,
                secondaryQuery = secQuery,
                secondaryRange = secRange,
                secondaryChannel = secChannel,
                explorationRatio = explorationLevel.ratio
            )
        }

        if (safeArtists.isNotEmpty()) {
            val clause = safeArtists.joinToString(" | ") { quoteSphinxTermIfNeeded(it) }
            return RecallQueryPlan(
                query = "@lower $clause",
                range = defaultRange,
                mode = "extended",
                usesArtists = true,
                secondaryQuery = "",
                secondaryRange = "all",
                secondaryChannel = CHANNEL_EXPLORE_BROWSE,
                explorationRatio = explorationLevel.ratio
            )
        }

        return RecallQueryPlan(
            query = "",
            range = defaultRange,
            mode = "extended",
            usesArtists = false,
            explorationRatio = explorationLevel.ratio
        )
    }

    /**
     * Scores and diversifies [candidates] using positive/negative vectors, impression fatigue,
     * freshness, capped popularity, UCB exploration, and greedy sliding-window scatter.
     */
    fun rankCandidates(
        candidates: Iterable<Submission>,
        profile: LocalTagProfile,
        mutedWords: Collection<String> = emptyList(),
        blockedArtists: Collection<String> = emptyList(),
        excludeSeen: Boolean = true,
        metadataProvider: (Submission) -> CandidateMetadata? = { null },
        suppressedTags: Collection<String> = emptyList(),
        suppressedArtists: Collection<String> = emptyList(),
        explorationLevel: ExplorationLevel = ExplorationLevel.BALANCED,
        sessionSalt: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): List<Submission> {
        val blockedTokens = extractBlockedTokens(mutedWords)
        val blockedArtistSet = extractBlockedArtists(blockedArtists)
        val suppressedTagSet = suppressedTags.mapNotNull { normalizeTag(it).takeIf { t -> t.isNotEmpty() } }.toSet()
        val suppressedArtistSet = suppressedArtists.mapNotNull { canonicalArtistKey(it).takeIf { a -> a.isNotEmpty() } }.toSet()

        val tagNorm = l2Norm(profile.tagWeights.values)
        val artistNorm = l2Norm(profile.artistWeights.values)
        val negTagNorm = l2Norm(profile.negativeTagWeights.values)
        val negArtistNorm = l2Norm(profile.negativeArtistWeights.values)
        val typeNorm = l2Norm(profile.contentTypeWeights.values)

        val dedupedIds = HashSet<String>()
        val scored = ArrayList<ScoredSubmission>()

        for (sub in candidates) {
            val id = sub.id.trim()
            if (id.isEmpty() || !dedupedIds.add(id)) continue
            if (excludeSeen && id in profile.seenSubmissionIds) continue

            val meta = metadataProvider(sub)
            val artistKey = canonicalArtistKey(sub.authorUsername.ifBlank { sub.author })
            val displayAuthorKey = canonicalArtistKey(sub.author)
            if (artistKey in blockedArtistSet || (displayAuthorKey.isNotEmpty() && displayAuthorKey in blockedArtistSet)) {
                continue
            }

            val allTags = collectCandidateTags(sub, meta)
            if (blockedTokens.isNotEmpty() && isSubmissionBlocked(sub, artistKey, allTags, blockedTokens)) {
                continue
            }

            var dot = 0.0
            var negDot = 0.0
            var cooccurRaw = 0.0
            var hasSuppressedTag = false
            var unexploredSpecific = 0
            val specificTags = HashSet<String>()
            val tagList = allTags.toList()

            for (tag in tagList) {
                if (tag in suppressedTagSet) hasSuppressedTag = true
                if (!isGenericTag(tag)) specificTags.add(tag)
                val w = profile.tagWeights[tag]
                if (w != null && w > 0.0) {
                    dot += w
                } else if (!isGenericTag(tag) && tag !in profile.negativeTagWeights) {
                    unexploredSpecific++
                }
                val nw = profile.negativeTagWeights[tag]
                if (nw != null && nw > 0.0) negDot += nw
                val neighbors = profile.cooccurrence[tag]
                if (neighbors != null) {
                    for (other in tagList) {
                        if (other != tag) cooccurRaw += neighbors[other] ?: 0.0
                    }
                }
            }

            val tagSim = dot / tagNorm
            val cooccurBonus = (cooccurRaw / tagNorm) * COOCCUR_SCALE
            val artistAffinity = if (artistKey.isNotEmpty()) {
                ((profile.artistWeights[artistKey] ?: 0.0) / artistNorm) * ARTIST_AFFINITY_SCALE
            } else 0.0
            val mediaType = normalizeFileType(sub.fileType.ifBlank { meta?.fileType.orEmpty() }, sub.fileExt, sub.category.ifBlank { meta?.category.orEmpty() })
            val typeAffinity = if (mediaType.isNotEmpty()) {
                ((profile.contentTypeWeights[mediaType] ?: 0.0) / typeNorm) * TYPE_AFFINITY_SCALE
            } else 0.0
            val diversityBonus = if (mediaType.isNotEmpty() && mediaType != "art") NON_ART_DIVERSITY_BONUS else 0.0
            val favCount = max(sub.favorites, meta?.favorites ?: 0)
            val popPrior = (ln(1.0 + max(0, favCount).toDouble()) * POPULARITY_PRIOR_SCALE).coerceAtMost(POPULARITY_PRIOR_CAP)
            val freshnessPrior = if (sub.uploadTimestamp > 0L) {
                val ageDays = max(0.0, (nowMs - sub.uploadTimestamp * 1_000L).toDouble() / MS_PER_DAY)
                FRESHNESS_PRIOR_SCALE / (1.0 + ageDays / 180.0)
            } else 0.0

            val negTagPenalty = if (negDot > 0.0) (negDot / negTagNorm) * NEGATIVE_TAG_PENALTY_SCALE else 0.0
            val negArtistPenalty = if (artistKey.isNotEmpty()) {
                ((profile.negativeArtistWeights[artistKey] ?: 0.0) / negArtistNorm) * NEGATIVE_ARTIST_PENALTY_SCALE
            } else 0.0
            val suppressedPenalty = if (hasSuppressedTag || artistKey in suppressedArtistSet) SUPPRESSED_PENALTY else 0.0
            val bouncePenalty = if (id in profile.bouncedSubmissionIds) BOUNCED_POST_PENALTY else 0.0
            val impCount = profile.impressionFatigueIds[id] ?: 0
            val fatiguePenalty = if (impCount >= 2) IMPRESSION_FATIGUE_SCALE * ln(impCount.toDouble()) else 0.0
            val ucbBonus = if (unexploredSpecific > 0 && explorationLevel.ratio > 0.0) {
                (0.08 * ln(1.0 + unexploredSpecific.toDouble()) * explorationLevel.ratio).coerceAtMost(0.18)
            } else 0.0
            val jitterScale = when (explorationLevel) {
                ExplorationLevel.FOCUSED -> 0.02
                ExplorationLevel.BALANCED -> 0.04
                ExplorationLevel.EXPLORE -> 0.07
            }
            val jitter = if (sessionSalt != 0) deterministicJitter(id, sessionSalt) * jitterScale else 0.0

            val total = tagSim + cooccurBonus + artistAffinity + typeAffinity + diversityBonus + popPrior + freshnessPrior +
                ucbBonus + jitter - negTagPenalty - negArtistPenalty - suppressedPenalty - bouncePenalty - fatiguePenalty

            scored.add(
                ScoredSubmission(
                    submission = sub,
                    artistKey = artistKey,
                    mediaType = mediaType,
                    specificTags = specificTags,
                    score = total,
                    originalIndex = scored.size
                )
            )
        }

        // Greedy sliding-window MMR scatter: avoids back-to-back same artist, glued identical tags,
        // and stretches distinct content types (story/music/photo/flash/video/art) across the feed.
        if (scored.size <= 1) return scored.map { it.submission }
        val remaining = scored.toMutableList()
        val picked = ArrayList<ScoredSubmission>(scored.size)
        val artistHits = HashMap<String, Int>()
        val typeHits = HashMap<String, Int>()

        while (remaining.isNotEmpty()) {
            val prev = picked.lastOrNull()
            var bestIdx = 0
            var bestAdjusted = Double.NEGATIVE_INFINITY
            var bestOrig = Int.MAX_VALUE
            for (i in remaining.indices) {
                val item = remaining[i]
                var adj = item.score
                if (item.artistKey.isNotEmpty()) {
                    val hits = artistHits[item.artistKey] ?: 0
                    adj -= hits * ARTIST_DIVERSITY_PENALTY
                    if (prev != null && prev.artistKey == item.artistKey) {
                        adj -= ADJACENT_ARTIST_PENALTY
                    }
                }
                if (item.mediaType.isNotEmpty()) {
                    val tHits = typeHits[item.mediaType] ?: 0
                    if (tHits >= 2) {
                        adj -= ln(tHits.toDouble()) * TYPE_DIVERSITY_PENALTY
                    }
                    if (prev != null && prev.mediaType == item.mediaType && item.mediaType == "art") {
                        adj -= ADJACENT_TYPE_PENALTY
                    }
                }
                if (prev != null && prev.specificTags.isNotEmpty() && item.specificTags.isNotEmpty()) {
                    val overlap = item.specificTags.count { it in prev.specificTags }
                    if (overlap > 0) {
                        adj -= ADJACENT_TAG_OVERLAP_PENALTY * (overlap.toDouble() / max(item.specificTags.size, prev.specificTags.size))
                    }
                }
                if (adj > bestAdjusted || (adj == bestAdjusted && item.originalIndex < bestOrig)) {
                    bestAdjusted = adj
                    bestOrig = item.originalIndex
                    bestIdx = i
                }
            }
            val chosen = remaining.removeAt(bestIdx)
            if (chosen.artistKey.isNotEmpty()) {
                artistHits[chosen.artistKey] = (artistHits[chosen.artistKey] ?: 0) + 1
            }
            if (chosen.mediaType.isNotEmpty()) {
                typeHits[chosen.mediaType] = (typeHits[chosen.mediaType] ?: 0) + 1
            }
            picked.add(chosen)
        }
        return picked.map { it.submission }
    }

    /**
     * Smoothly interleaves fresh exploration items into [primary] after the first 3 core slots
     * at a cadence derived from [ratio] (`0.10`..`0.35`), skipping duplicates.
     */
    fun interleaveExploration(
        primary: List<Submission>,
        explorationPool: List<Submission>,
        ratio: Double
    ): List<Submission> {
        if (primary.size < 4 || explorationPool.isEmpty() || ratio <= 0.0) return primary
        val seen = primary.mapTo(HashSet(primary.size)) { it.id }
        val extras = explorationPool.filter { it.id.isNotBlank() && seen.add(it.id) }
        if (extras.isEmpty()) return primary
        val maxInject = (primary.size * ratio).roundToInt().coerceIn(1, extras.size)
        val cadence = (1.0 / ratio).roundToInt().coerceIn(3, 10)
        val out = ArrayList<Submission>(primary.size + maxInject)
        var extraIdx = 0
        for (i in primary.indices) {
            out.add(primary[i])
            if (i >= 2 && (i + 1) % cadence == 0 && extraIdx < maxInject) {
                out.add(extras[extraIdx++])
            }
        }
        return out
    }

    fun seedFromSubmission(submission: Submission, source: RecommendationSignalSource, interactedAtMs: Long = System.currentTimeMillis()): RecommendationSeed =
        RecommendationRecordOps.seedFromSubmission(submission, source, interactedAtMs)

    fun mergeRecord(existing: List<RecommendationSeed>, incoming: RecommendationSeed, limit: Int = MAX_STORED_RECORDS): List<RecommendationSeed> =
        RecommendationRecordOps.mergeRecord(existing, incoming, limit)

    fun mergeDwellRecord(existing: List<RecommendationSeed>, submission: Submission, sessionDwellMs: Long, engaged: Boolean, nowMs: Long = System.currentTimeMillis(), limit: Int = MAX_STORED_RECORDS): List<RecommendationSeed> =
        RecommendationRecordOps.mergeDwellRecord(existing, submission, sessionDwellMs, engaged, nowMs, limit)

    fun mergeImpressions(existing: List<ImpressionRecord>, submissions: Iterable<Submission>, nowMs: Long = System.currentTimeMillis(), limit: Int = MAX_IMPRESSION_RECORDS): List<ImpressionRecord> =
        RecommendationRecordOps.mergeImpressions(existing, submissions, nowMs, limit)

    fun markImpressionClicked(existing: List<ImpressionRecord>, submissionId: String): List<ImpressionRecord> =
        RecommendationRecordOps.markImpressionClicked(existing, submissionId)

    fun applyUnfavorite(existing: List<RecommendationSeed>, submissionId: String): List<RecommendationSeed> =
        RecommendationRecordOps.applyUnfavorite(existing, submissionId)

    fun removeBySubmissionIds(existing: List<RecommendationSeed>, ids: Collection<String>): List<RecommendationSeed> =
        RecommendationRecordOps.removeBySubmissionIds(existing, ids)

    fun updateWatchedArtist(existing: List<RecommendationSeed>, username: String, watched: Boolean, nowMs: Long = System.currentTimeMillis(), limit: Int = MAX_STORED_RECORDS): List<RecommendationSeed> =
        RecommendationRecordOps.updateWatchedArtist(existing, username, watched, nowMs, limit)

    internal fun decay(days: Double, halfLifeDays: Double): Double = 1.0 / (1.0 + days / halfLifeDays)

    private fun l2Norm(values: Collection<Double>): Double {
        var sq = 0.0
        for (v in values) sq += v * v
        return if (sq > 0.0) sqrt(sq) else 1.0
    }

    private fun rotateWithAnchors(pool: List<String>, limit: Int, anchors: Int, salt: Int): List<String> {
        if (pool.size <= limit || salt <= 0 || limit <= anchors) return pool.take(limit)
        val head = pool.take(anchors)
        val tail = pool.drop(anchors)
        val need = limit - anchors
        val offset = ((salt * 3) % tail.size + tail.size) % tail.size
        val rotated = ArrayList<String>(limit)
        rotated.addAll(head)
        for (i in 0 until need) rotated.add(tail[(offset + i) % tail.size])
        return rotated
    }

    private fun deterministicJitter(id: String, salt: Int): Double {
        var h = (id.hashCode().toLong() * 31L) xor (salt.toLong() * 0x9E3779B97F4A7C15UL.toLong())
        h = (h xor (h ushr 16)) * 0x45D9F3BL
        h = h xor (h ushr 16)
        val unit = ((h and 0xFFFFL).toDouble() / 65535.0)
        return unit * 2.0 - 1.0
    }

    private fun collectCandidateTags(sub: Submission, meta: CandidateMetadata?): LinkedHashSet<String> {
        val allTags = LinkedHashSet<String>()
        sub.tags.forEach { normalizeTag(it).takeIf { t -> t.isNotEmpty() }?.let { t -> allTags.add(t) } }
        meta?.tags?.forEach { normalizeTag(it).takeIf { t -> t.isNotEmpty() }?.let { t -> allTags.add(t) } }
        sub.species.ifBlank { meta?.species.orEmpty() }.takeIf { it.isNotBlank() }?.let { extractMetadataTokens(it).forEach(allTags::add) }
        sub.theme.ifBlank { meta?.theme.orEmpty() }.takeIf { it.isNotBlank() }?.let { extractMetadataTokens(it).forEach(allTags::add) }
        sub.category.ifBlank { meta?.category.orEmpty() }.takeIf { it.isNotBlank() }?.let { extractMetadataTokens(it).forEach(allTags::add) }
        extractTitleTokens(sub.title).forEach(allTags::add)
        return allTags
    }

    internal fun extractMetadataTokens(rawLabel: String): List<String> {
        val out = LinkedHashSet<String>()
        for (part in rawLabel.split('/', '(', ')', ',', '&', '-')) {
            val normalized = normalizeTag(part)
            if (normalized.isNotEmpty() && !isGenericTag(normalized) && normalized !in TITLE_STOP_WORDS) {
                out.add(normalized)
            }
        }
        return out.toList()
    }

    private fun quoteSphinxTermIfNeeded(term: String): String =
        if (term.contains('-') || term.contains('.')) "\"$term\"" else term

    internal fun isBlockedToken(token: String, blockedTokens: Set<String>): Boolean {
        if (blockedTokens.isEmpty()) return false
        if (token in blockedTokens) return true
        if (token.replace('_', ' ') in blockedTokens) return true
        val parts = token.split('_', '-')
        return parts.size > 1 && parts.any { it.isNotEmpty() && it in blockedTokens }
    }

    private fun isSubmissionBlocked(sub: Submission, artistKey: String, tags: Set<String>, blockedTokens: Set<String>): Boolean {
        val titleLower = sub.title.lowercase(Locale.ROOT)
        val authorLower = sub.author.lowercase(Locale.ROOT)
        for (blocked in blockedTokens) {
            if (blocked.isEmpty()) continue
            if (titleLower.contains(blocked) || authorLower == blocked || artistKey == blocked) return true
        }
        return tags.any { isBlockedToken(it, blockedTokens) }
    }

    private data class ScoredSubmission(
        val submission: Submission, val artistKey: String, val mediaType: String, val specificTags: Set<String>, val score: Double, val originalIndex: Int
    )
}
