package com.furflix.app.data.model

import java.time.Instant
import java.time.ZoneId
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure JVM builder converting local recommendation engine state + [LocalTagProfile]
 * into a transparent [RecommendationProfileInsight] snapshot for the User Profile UI.
 */
object RecommendationInsights {

    private const val DAY_MS = 86_400_000L
    private const val ACTIVITY_DAYS = 16
    private const val SPARKLINE_DAYS = 12
    const val BOUNCE_DISPLAY_WEIGHT = -LocalRecommendationEngine.BOUNCE_BASE_WEIGHT

    fun build(
        storeState: RecommendationStoreState,
        allSeeds: List<RecommendationSeed>,
        profile: LocalTagProfile,
        recallPlan: RecallQueryPlan,
        mutedWordCount: Int,
        blockedArtistCount: Int,
        maxStoreCapacity: Int = 0,
        dbSizeBytes: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecommendationProfileInsight {
        val countsBySource = LinkedHashMap<RecommendationSignalSource, Int>()
        for (src in RecommendationSignalSource.entries) countsBySource[src] = 0

        var positiveCount = 0
        var bounceCount = 0
        var deepDwellCount = 0
        var dwellSum = 0L
        var dwellSamples = 0
        var viewedCount = 0
        var recentPositiveCount = 0
        var recentDeepCount = 0
        val sevenDaysAgo = nowMs - 7L * DAY_MS

        val activityRaw = IntArray(ACTIVITY_DAYS)
        val sparkPos = IntArray(SPARKLINE_DAYS)
        val sparkBounce = IntArray(SPARKLINE_DAYS)
        val sparkViews = IntArray(SPARKLINE_DAYS)
        val dwellBins = IntArray(5)
        val tagEarliestMs = HashMap<String, Long>()

        for (seed in allSeeds) {
            countsBySource[seed.source] = (countsBySource[seed.source] ?: 0) + 1
            val isBounce = seed.source == RecommendationSignalSource.BOUNCE
            if (isBounce) {
                bounceCount += max(1, seed.bounceCount)
                viewedCount++
            } else {
                positiveCount++
                if (seed.source == RecommendationSignalSource.DEEP_DWELL) deepDwellCount++
                if (seed.source == RecommendationSignalSource.HISTORY ||
                    seed.source == RecommendationSignalSource.DEEP_DWELL ||
                    seed.dwellMs > 0L
                ) {
                    viewedCount++
                }
            }

            if (seed.dwellMs > 0L) {
                dwellSum += seed.dwellMs
                dwellSamples++
                val bin = when {
                    seed.dwellMs < LocalRecommendationEngine.BOUNCE_THRESHOLD_MS -> 0
                    seed.dwellMs < 10_000L -> 1
                    seed.dwellMs < 30_000L -> 2
                    seed.dwellMs < 60_000L -> 3
                    else -> 4
                }
                dwellBins[bin]++
            } else if (isBounce) {
                dwellBins[0]++
            }

            val ts = seed.interactedAtMs?.takeIf { it > 0L }
            if (ts != null) {
                val ageDays = ((nowMs - ts) / DAY_MS).toInt()
                if (ageDays in 0 until ACTIVITY_DAYS) {
                    activityRaw[ACTIVITY_DAYS - 1 - ageDays]++
                }
                if (ageDays in 0 until SPARKLINE_DAYS) {
                    val idx = SPARKLINE_DAYS - 1 - ageDays
                    if (isBounce) {
                        sparkBounce[idx]++
                        sparkViews[idx]++
                    } else {
                        sparkPos[idx]++
                        if (seed.source == RecommendationSignalSource.HISTORY ||
                            seed.source == RecommendationSignalSource.DEEP_DWELL ||
                            seed.dwellMs > 0L
                        ) {
                            sparkViews[idx]++
                        }
                    }
                }
                if (ts >= sevenDaysAgo && !isBounce) {
                    recentPositiveCount++
                    if (seed.source == RecommendationSignalSource.DEEP_DWELL) recentDeepCount++
                }
                if (!isBounce) {
                    for (rawTag in seed.tags) {
                        val tag = LocalRecommendationEngine.normalizeTag(rawTag)
                        if (tag.isEmpty() || LocalRecommendationEngine.isGenericTag(tag)) continue
                        val prev = tagEarliestMs[tag]
                        if (prev == null || ts < prev) tagEarliestMs[tag] = ts
                    }
                }
            }
        }

        val maxAct = activityRaw.maxOrNull()?.coerceAtLeast(1) ?: 1
        val activityBuckets = activityRaw.map { it.toFloat() / maxAct.toFloat() }
        val maxSparkPos = sparkPos.maxOrNull()?.coerceAtLeast(1) ?: 1
        val shortTermSparkline = sparkPos.map { it.toFloat() / maxSparkPos.toFloat() }
        val bounceSparkline = (0 until SPARKLINE_DAYS).map { i ->
            if (sparkViews[i] <= 0) 0f else (sparkBounce[i].toFloat() / sparkViews[i].toFloat()).coerceIn(0f, 1f)
        }

        val shortEnergy = profile.shortTermTagWeights.values.sum()
        val longEnergy = profile.longTermTagWeights.values.sum()
        val shortTermSharePercent = if (shortEnergy + longEnergy > 0.0) {
            ((shortEnergy / (shortEnergy + longEnergy)) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            0
        }

        val recentNewTagCount = tagEarliestMs.count { (_, earliest) -> earliest >= sevenDaysAgo }
        val maturityPercent = if (positiveCount <= 0) {
            0
        } else {
            ((ln(1.0 + positiveCount.toDouble()) / ln(1.0 + 60.0)) * 100.0)
                .roundToInt()
                .coerceIn(1, 100)
        }

        val sourceCounts = RecommendationSignalSource.entries.map { src ->
            val mult = if (src == RecommendationSignalSource.BOUNCE) BOUNCE_DISPLAY_WEIGHT else src.baseWeight
            SignalSourceCount(src, countsBySource[src] ?: 0, mult)
        }

        val shortMax = profile.shortTermTagWeights.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
        val longMax = profile.longTermTagWeights.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
        val customKeys = profile.customTagKeys
        val topTags = toWeightedTerms(profile.tagWeights, limit = 25, preferSpecific = true, customKeys = customKeys) { key, _ ->
            val sShare = (profile.shortTermTagWeights[key] ?: 0.0) / shortMax
            val lShare = (profile.longTermTagWeights[key] ?: 0.0) / longMax
            val hot = sShare > 0.05 && sShare >= lShare * 1.25
            lShare.toFloat().coerceIn(0f, 1f) to hot
        }
        val shortTermTags = toWeightedTerms(profile.shortTermTagWeights, limit = 25, preferSpecific = true, customKeys = customKeys) { _, norm ->
            norm to true
        }
        val longTermTags = toWeightedTerms(profile.longTermTagWeights, limit = 25, preferSpecific = true, customKeys = customKeys) { _, norm ->
            norm to false
        }

        val diversityScore = computeEntropyDiversity(profile.tagWeights)
        val avgDwellMs = if (dwellSamples > 0) dwellSum / dwellSamples else 0L
        val bounceRate = if (viewedCount > 0) {
            (bounceCount.toFloat() / viewedCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val suppressedTagSet = storeState.suppressedTags.toSet()
        val suppressedArtistSet = storeState.suppressedArtists.toSet()
        val topFiveTagSet = profile.topSeedTags(limit = 5, preferSpecific = true).toSet()
        val negativeTags = toWeightedTerms(
            profile.negativeTagWeights.filterKeys { it !in suppressedTagSet && it !in topFiveTagSet },
            limit = 16,
            preferSpecific = false
        )
        val negativeArtists = toWeightedTerms(
            profile.negativeArtistWeights.filterKeys { it !in suppressedArtistSet },
            limit = 12,
            preferSpecific = false
        )

        val allEvents = RecommendationReportBuilder.collectUnifiedEvents(storeState.activityLog, allSeeds)
        val statsMode = ReserveStatsMode.fromKey(storeState.reserveStatsMode)
        val reserve = RecommendationReportBuilder.computeReserveStatus(
            events = allEvents,
            nowMs = nowMs,
            zoneId = zoneId,
            mode = statsMode
        )
        val tenDayBars = RecommendationReportBuilder.buildTenDayBars(allEvents, zoneId = zoneId, nowMs = nowMs)
        val streakDays = RecommendationReportBuilder.computeStreakDays(allEvents, zoneId = zoneId, nowMs = nowMs)
        val (weekStart, weekEnd) = RecommendationReportBuilder.presetDateRange(BriefRangePreset.WEEK, 0, zoneId, nowMs)
        val weekReport = RecommendationReportBuilder.buildBriefReport(allEvents, weekStart, weekEnd, zoneId, nowMs)
        val todayDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        var todayPositiveCount = 0
        var totalEventDwell = 0L
        var ratedCount = 0
        var adultCount = 0
        val hourHist = IntArray(24)
        for (ev in allEvents) {
            if (ev.source == RecommendationSignalSource.BOUNCE) continue
            totalEventDwell += ev.dwellMs
            val zdt = Instant.ofEpochMilli(ev.tsMs).atZone(zoneId)
            hourHist[zdt.hour.coerceIn(0, 23)]++
            if (zdt.toLocalDate() == todayDate) todayPositiveCount++
            val r = ev.rating.trim()
            if (r.isNotEmpty()) {
                ratedCount++
                if (r.equals("adult", ignoreCase = true) || r.equals("mature", ignoreCase = true)) adultCount++
            }
        }
        val peakHour = if (hourHist.any { it > 0 }) hourHist.indices.maxByOrNull { hourHist[it] } ?: -1 else -1
        val adultSharePercent = if (ratedCount > 0) ((adultCount * 100.0) / ratedCount).roundToInt().coerceIn(0, 100) else 0
        val artistStatsMap = RecommendationReportBuilder.aggregateArtists(allEvents, limit = 60).associateBy { it.slug }
        val tagStatsMap = RecommendationReportBuilder.aggregateTags(allEvents, limit = 80).associateBy { it.tag }

        val hasAnyStoredData = storeState.seeds.isNotEmpty() ||
            storeState.activityLog.isNotEmpty() ||
            storeState.impressions.isNotEmpty() ||
            storeState.suppressedTags.isNotEmpty() ||
            storeState.suppressedArtists.isNotEmpty() ||
            storeState.ignoredBounceTags.isNotEmpty() ||
            storeState.ignoredBounceArtists.isNotEmpty() ||
            storeState.customTags.isNotEmpty()

        return RecommendationProfileInsight(
            isColdStart = profile.isColdStart,
            maturityPercent = maturityPercent,
            signalCount = profile.signalCount,
            positiveSignalCount = positiveCount,
            storedSeedCount = storeState.seeds.size,
            maxStoreCapacity = maxStoreCapacity,
            dbSizeBytes = dbSizeBytes,
            coldStartThreshold = LocalTagProfile.DEFAULT_COLD_START_THRESHOLD,
            diversityScore = diversityScore,
            avgDwellMs = avgDwellMs,
            deepDwellCount = deepDwellCount,
            bounceCount = bounceCount,
            viewedCount = viewedCount,
            bounceRate = bounceRate,
            recentPositiveCount = recentPositiveCount,
            recentDeepCount = recentDeepCount,
            shortTermSharePercent = shortTermSharePercent,
            recentNewTagCount = recentNewTagCount,
            totalUniqueTagCount = profile.tagWeights.size,
            trackedImpressionCount = storeState.impressions.size,
            fatiguedPostCount = profile.impressionFatigueIds.size,
            activityBuckets = activityBuckets,
            activityCounts = activityRaw.toList(),
            shortTermSparkline = shortTermSparkline,
            bounceSparkline = bounceSparkline,
            dwellHistogram = dwellBins.toList(),
            sourceCounts = sourceCounts,
            topTags = topTags,
            shortTermTags = shortTermTags,
            longTermTags = longTermTags,
            topArtists = toWeightedTerms(profile.artistWeights, limit = 15, preferSpecific = false),
            topSpecies = toWeightedTerms(profile.speciesWeights, limit = 10, preferSpecific = false),
            topThemes = toWeightedTerms(profile.themeWeights, limit = 10, preferSpecific = false),
            contentTypes = toWeightedTerms(profile.contentTypeWeights, limit = 8, preferSpecific = false),
            negativeTags = negativeTags,
            suppressedTags = storeState.suppressedTags,
            negativeArtists = negativeArtists,
            suppressedArtists = storeState.suppressedArtists,
            mutedWordCount = mutedWordCount,
            blockedArtistCount = blockedArtistCount,
            recallPlan = recallPlan,
            explorationLevel = ExplorationLevel.fromKey(storeState.explorationLevel),
            hasAnyStoredData = hasAnyStoredData,
            totalDwellMs = max(dwellSum, totalEventDwell),
            todayDwellMs = reserve.todayDwellMs,
            weekDwellMs = weekReport.totalDwellMs,
            todayPositiveCount = todayPositiveCount,
            streakDays = streakDays,
            peakHour = peakHour,
            adultSharePercent = adultSharePercent,
            activeShortTermBlendPercent = (profile.activeShortTermBlend * 100.0).roundToInt().coerceIn(0, 100),
            protectedBounceCount = profile.protectedBounceTags.size,
            ignoredBounceCount = storeState.ignoredBounceTags.size + storeState.ignoredBounceArtists.size,
            reserve = reserve,
            reserveStatsMode = statsMode,
            customTags = storeState.customTags.sortedWith(
                compareByDescending<CustomTagPreference> { it.normalizedWeight() }.thenBy { it.tag }
            ),
            tenDayBars = tenDayBars,
            weekBriefScore = weekReport.score,
            weekBriefGrade = weekReport.grade,
            weekBriefSavedCount = weekReport.favoritesCount + weekReport.downloadsCount,
            weekBriefViewsCount = weekReport.viewsCount,
            weekBriefTopArtist = weekReport.topArtists.firstOrNull()?.displayName.orEmpty(),
            weekBriefTopTag = weekReport.topTags.firstOrNull()?.tag.orEmpty(),
            weekBriefStartEpoch = weekStart.toEpochDay(),
            weekBriefEndEpoch = weekEnd.toEpochDay(),
            artistStats = artistStatsMap,
            tagStats = tagStatsMap,
            allEvents = allEvents
        )
    }

    private fun toWeightedTerms(
        weights: Map<String, Double>,
        limit: Int,
        preferSpecific: Boolean,
        customKeys: Set<String> = emptySet(),
        extra: (key: String, normalized: Float) -> Pair<Float, Boolean> = { _, _ -> 0f to false }
    ): List<WeightedTerm> {
        if (weights.isEmpty() || limit <= 0) return emptyList()
        val sorted = weights.entries
            .filter { it.value > 0.0 }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
        val picked = if (preferSpecific) {
            val specific = sorted.filterNot { LocalRecommendationEngine.isGenericTag(it.key) }.take(limit)
            if (specific.size >= limit) specific else specific + sorted.filter { it !in specific }.take(limit - specific.size)
        } else {
            sorted.take(limit)
        }
        val maxVal = picked.firstOrNull()?.value?.takeIf { it > 0.0 } ?: return emptyList()
        return picked.map { (k, v) ->
            val norm = (v / maxVal).toFloat().coerceIn(0f, 1f)
            val (sec, hot) = extra(k, norm)
            WeightedTerm(
                key = k,
                score = v,
                normalized = norm,
                secondaryNormalized = sec,
                isShortTermHot = hot,
                isCustom = k in customKeys
            )
        }
    }

    private fun computeEntropyDiversity(tagWeights: Map<String, Double>): Float {
        val values = tagWeights.entries
            .filter { it.value > 0.0 && !LocalRecommendationEngine.isGenericTag(it.key) }
            .sortedByDescending { it.value }
            .take(20)
            .map { it.value }
        if (values.size <= 1) return 0f
        val total = values.sum()
        if (total <= 0.0) return 0f
        var entropy = 0.0
        for (v in values) {
            val p = v / total
            if (p > 0.0) entropy -= p * ln(p)
        }
        return (entropy / ln(values.size.toDouble())).toFloat().coerceIn(0f, 1f)
    }
}
