package com.furflix.app.data.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Pure JVM analytics builder powering the User Profile's playful reserve gauge,
 * 10-day history bars, 7x24 activity heatmaps, artist/tag leaderboards, and
 * Today / Week / Month / Custom-range brief reports.
 *
 * Uses `java.time` directly (native on `minSdk = 26`, no Android framework imports).
 */
object RecommendationReportBuilder {

    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 86_400_000L
    const val PASSIVE_RECHARGE_PER_HOUR = 7.5f
    private const val RESERVE_LOOKBACK_HOURS = 72
    private const val ACTIVE_DRAIN_WINDOW_MS = 15L * 60_000L
    private const val SEED_DEDUPE_WINDOW_MS = 60_000L
    private const val HISTORY_BAR_DAYS = 10

    /**
     * Merges the precise [activityLog] with legacy timestamped [allSeeds] without
     * double-counting submissions already present in the log, returning events
     * ordered newest-first.
     */
    fun collectUnifiedEvents(
        activityLog: List<ActivitySessionEvent>,
        allSeeds: List<RecommendationSeed>
    ): List<ActivitySessionEvent> {
        val out = ArrayList<ActivitySessionEvent>(activityLog.size + 64)
        val loggedById = HashMap<String, MutableList<Long>>()
        for (ev in activityLog) {
            if (ev.tsMs <= 0L) continue
            out.add(ev)
            if (ev.submissionId.isNotEmpty()) {
                loggedById.getOrPut(ev.submissionId) { ArrayList(2) }.add(ev.tsMs)
            }
        }
        for (seed in allSeeds) {
            val ts = seed.interactedAtMs?.takeIf { it > 0L } ?: continue
            if (seed.source == RecommendationSignalSource.SEARCH) continue
            val id = seed.submissionId?.trim().orEmpty()
            if (id.isEmpty() && seed.source == RecommendationSignalSource.WATCHED) continue
            if (id.isNotEmpty()) {
                val times = loggedById[id]
                if (times != null && times.any { abs(it - ts) <= SEED_DEDUPE_WINDOW_MS }) continue
                loggedById.getOrPut(id) { ArrayList(2) }.add(ts)
            }
            val tags = seed.tags.asSequence()
                .map { LocalRecommendationEngine.normalizeTag(it) }
                .filter { it.isNotEmpty() && !LocalRecommendationEngine.isGenericTag(it) }
                .distinct()
                .take(8)
                .toList()
            val slug = LocalRecommendationEngine.canonicalArtistKey(seed.artist)
            out.add(
                ActivitySessionEvent(
                    tsMs = ts,
                    dwellMs = seed.dwellMs.coerceAtLeast(0L).coerceAtMost(LocalRecommendationEngine.MAX_DWELL_PER_SESSION_MS),
                    source = seed.source,
                    artist = slug,
                    artistDisplay = seed.artistDisplay.ifBlank { seed.artist }.trim(),
                    tags = tags,
                    species = seed.species.trim(),
                    rating = seed.rating.trim(),
                    submissionId = id,
                    title = seed.title.trim()
                )
            )
        }
        out.sortByDescending { it.tsMs }
        return out
    }

    /** Playful deterministic stamina drain (0..~27 %) for a single interaction event. */
    fun drainForEvent(ev: ActivitySessionEvent): Float {
        if (ev.source == RecommendationSignalSource.BOUNCE ||
            ev.source == RecommendationSignalSource.SEARCH ||
            ev.source == RecommendationSignalSource.WATCHED
        ) {
            return 0f
        }
        val ratingMult = when (ev.rating.trim().lowercase(Locale.ROOT)) {
            "adult" -> 1.45f
            "mature" -> 1.0f
            else -> 0.6f
        }
        val deepBonus = if (ev.dwellMs >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS) {
            (ev.dwellMs / 30_000f).coerceAtMost(6f)
        } else {
            0f
        }
        val base = when {
            ev.source == RecommendationSignalSource.DOWNLOADED -> 12.5f + deepBonus
            ev.source == RecommendationSignalSource.FAVORITED -> 10.0f + deepBonus
            ev.source == RecommendationSignalSource.DEEP_DWELL ||
                ev.dwellMs >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS ->
                4.5f + (ev.dwellMs / 20_000f).coerceAtMost(14f)
            ev.dwellMs >= LocalRecommendationEngine.BOUNCE_THRESHOLD_MS -> 1.8f
            else -> 0.8f
        }
        return base * ratingMult
    }

    /** Simulates the last 72h reserve curve + 24 hourly buckets ending at [nowMs]. */
    fun computeReserveStatus(
        events: List<ActivitySessionEvent>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReserveStatus {
        val windowStart = nowMs - RESERVE_LOOKBACK_HOURS.toLong() * HOUR_MS
        val chartStart = nowMs - 24L * HOUR_MS
        val recent = events.asSequence()
            .filter { it.tsMs in windowStart..nowMs }
            .sortedBy { it.tsMs }
            .toList()

        val hourlyLevels = FloatArray(24)
        val hourlyRawDrain = FloatArray(24)
        var level = 100f
        var cursorMs = windowStart
        var evIdx = 0

        fun rechargeTo(targetMs: Long) {
            if (targetMs > cursorMs) {
                val hours = (targetMs - cursorMs).toFloat() / HOUR_MS.toFloat()
                level = (level + hours * PASSIVE_RECHARGE_PER_HOUR).coerceIn(0f, 100f)
                cursorMs = targetMs
            }
        }

        // Advance through the first 48h warm-up window
        while (evIdx < recent.size && recent[evIdx].tsMs <= chartStart) {
            val ev = recent[evIdx++]
            rechargeTo(ev.tsMs)
            level = (level - drainForEvent(ev)).coerceIn(0f, 100f)
        }
        rechargeTo(chartStart)

        // Walk each of the 24 trailing hours and sample the end-of-hour reserve level
        for (slot in 0 until 24) {
            val slotEnd = chartStart + (slot + 1).toLong() * HOUR_MS
            while (evIdx < recent.size && recent[evIdx].tsMs <= slotEnd) {
                val ev = recent[evIdx++]
                rechargeTo(ev.tsMs)
                val drain = drainForEvent(ev)
                if (drain > 0f) {
                    level = (level - drain).coerceIn(0f, 100f)
                    hourlyRawDrain[slot] += drain
                }
            }
            rechargeTo(slotEnd)
            hourlyLevels[slot] = (level / 100f).coerceIn(0f, 1f)
        }

        val todayStartMs = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
            .atStartOfDay(zoneId).toInstant().toEpochMilli()
        var todayDrainCount = 0
        var todayDrainSum = 0f
        var todayDwellMs = 0L
        var isDraining = false
        for (ev in recent) {
            val drain = drainForEvent(ev)
            if (drain > 0f && nowMs - ev.tsMs <= ACTIVE_DRAIN_WINDOW_MS) {
                isDraining = true
            }
            if (ev.tsMs >= todayStartMs) {
                if (ev.source != RecommendationSignalSource.BOUNCE) {
                    todayDwellMs += ev.dwellMs
                }
                if (drain >= 1.5f) {
                    todayDrainCount++
                    todayDrainSum += drain
                }
            }
        }

        val percent = level.roundToInt().coerceIn(0, 100)
        val currentMl = (percent / 100f * ReserveStatus.CAPACITY_ML).roundToInt()
            .coerceIn(0, ReserveStatus.CAPACITY_ML)
        val hoursToFull = if (percent >= 100) 0f else ((100f - level) / PASSIVE_RECHARGE_PER_HOUR).coerceAtLeast(0f)
        val tier = when {
            percent >= 85 -> ReserveTier.FULL
            percent >= 60 -> ReserveTier.HIGH
            percent >= 35 -> ReserveTier.MEDIUM
            percent >= 15 -> ReserveTier.LOW
            else -> ReserveTier.SAGE
        }
        return ReserveStatus(
            percent = percent,
            currentMl = currentMl,
            capacityMl = ReserveStatus.CAPACITY_ML,
            isDraining = isDraining,
            hoursToFull = hoursToFull,
            todayDrainCount = todayDrainCount,
            todayDrainPercent = todayDrainSum.roundToInt().coerceAtMost(999),
            todayDwellMs = todayDwellMs,
            hourlyLevels = hourlyLevels.toList(),
            hourlyDrains = hourlyRawDrain.map { (it / 20f).coerceIn(0f, 1f) },
            tier = tier
        )
    }

    /** Returns the [HISTORY_BAR_DAYS]-day trailing daily breakdown ending today. */
    fun buildTenDayBars(
        events: List<ActivitySessionEvent>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): List<DailyActivityBar> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val start = today.minusDays((HISTORY_BAR_DAYS - 1).toLong())
        return buildDailyBars(events, start, today, zoneId)
    }

    /** Computes consecutive active days ending today or yesterday. */
    fun computeStreakDays(
        events: List<ActivitySessionEvent>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val activeDays = HashSet<LocalDate>()
        for (ev in events) {
            if (ev.source == RecommendationSignalSource.BOUNCE) continue
            activeDays.add(Instant.ofEpochMilli(ev.tsMs).atZone(zoneId).toLocalDate())
        }
        if (activeDays.isEmpty()) return 0
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        var cursor = if (today in activeDays) today else today.minusDays(1)
        if (cursor !in activeDays) return 0
        var streak = 0
        while (cursor in activeDays) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /** Resolves inclusive start/end local dates for a preset period and non-positive [offset]. */
    fun presetDateRange(
        preset: BriefRangePreset,
        offset: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LocalDate, LocalDate> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val safe = offset.coerceAtMost(0).toLong()
        return when (preset) {
            BriefRangePreset.TODAY -> {
                val d = today.plusDays(safe)
                d to d
            }
            BriefRangePreset.WEEK -> {
                val mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(safe)
                mon to mon.plusDays(6)
            }
            BriefRangePreset.MONTH -> {
                val first = today.withDayOfMonth(1).plusMonths(safe)
                first to first.withDayOfMonth(first.lengthOfMonth())
            }
            BriefRangePreset.CUSTOM -> today.minusDays(6) to today
        }
    }

    /** Builds a full brief report for any inclusive `[startDate, endDate]` range. */
    fun buildBriefReport(
        events: List<ActivitySessionEvent>,
        startDate: LocalDate,
        endDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): ProfileBriefReport {
        val safeStart = if (startDate <= endDate) startDate else endDate
        val safeEnd = if (startDate <= endDate) endDate else startDate
        val totalDays = (ChronoUnit.DAYS.between(safeStart, safeEnd).toInt() + 1).coerceAtLeast(1)
        val useExactDays = totalDays <= 7
        val rowCount = if (useExactDays) totalDays else 7
        val rawGrid = Array(rowCount) { FloatArray(24) }
        val hourTotals = FloatArray(24)
        val activeDaySet = HashSet<LocalDate>()
        val uniqueTags = HashSet<String>()
        val speciesCounts = HashMap<String, Int>()
        val filtered = ArrayList<ActivitySessionEvent>()

        var totalDwellMs = 0L
        var dwellSamples = 0
        var sessionCount = 0
        var favCount = 0
        var dlCount = 0
        var viewCount = 0
        var bounceCount = 0
        var adultCount = 0
        var matureCount = 0
        var generalCount = 0

        for (ev in events) {
            if (ev.tsMs <= 0L || ev.tsMs > nowMs + DAY_MS) continue
            val zdt = Instant.ofEpochMilli(ev.tsMs).atZone(zoneId)
            val date = zdt.toLocalDate()
            if (date.isBefore(safeStart) || date.isAfter(safeEnd)) continue
            filtered.add(ev)
            val hour = zdt.hour.coerceIn(0, 23)
            val isBounce = ev.source == RecommendationSignalSource.BOUNCE
            if (isBounce) {
                bounceCount++
                viewCount++
                continue
            }
            sessionCount++
            activeDaySet.add(date)
            when (ev.source) {
                RecommendationSignalSource.FAVORITED -> favCount++
                RecommendationSignalSource.DOWNLOADED -> dlCount++
                else -> viewCount++
            }
            if (ev.dwellMs > 0L) {
                totalDwellMs += ev.dwellMs
                dwellSamples++
            }
            when (ev.rating.trim().lowercase(Locale.ROOT)) {
                "adult" -> adultCount++
                "mature" -> matureCount++
                "general" -> generalCount++
            }
            val weight = (1f + drainForEvent(ev) * 0.25f + (ev.dwellMs / 25_000f).coerceAtMost(3f))
            val rowIdx = if (useExactDays) {
                ChronoUnit.DAYS.between(safeStart, date).toInt().coerceIn(0, rowCount - 1)
            } else {
                (date.dayOfWeek.value - 1).coerceIn(0, 6)
            }
            rawGrid[rowIdx][hour] += weight
            hourTotals[hour] += weight
            for (tag in ev.tags) {
                val clean = LocalRecommendationEngine.normalizeTag(tag)
                if (clean.isNotEmpty() && !LocalRecommendationEngine.isGenericTag(clean)) {
                    uniqueTags.add(clean)
                }
            }
            val sp = ev.species.trim()
            if (sp.isNotEmpty() && !sp.equals("Unspecified / Any", ignoreCase = true)) {
                speciesCounts[sp] = (speciesCounts[sp] ?: 0) + 1
            }
        }

        val avgDwellMs = if (dwellSamples > 0) totalDwellMs / dwellSamples else 0L
        val (score, grade) = computeBriefScore(
            sessionCount = sessionCount,
            favCount = favCount,
            dlCount = dlCount,
            bounceCount = bounceCount,
            avgDwellMs = avgDwellMs,
            uniqueTagCount = uniqueTags.size
        )

        var maxCell = 0f
        for (r in 0 until rowCount) {
            for (h in 0 until 24) {
                if (rawGrid[r][h] > maxCell) maxCell = rawGrid[r][h]
            }
        }
        val denom = maxCell.coerceAtLeast(1f)
        val heatmap = rawGrid.map { row -> row.map { (it / denom).coerceIn(0f, 1f) } }
        // Positive epoch days for exact <=7 day ranges; negative -1..-7 sentinels for Mon..Sun aggregates.
        val rowEpochs = if (useExactDays) {
            (0 until rowCount).map { safeStart.plusDays(it.toLong()).toEpochDay() }
        } else {
            (1..7).map { -it.toLong() }
        }

        val totalHourEnergy = hourTotals.sum()
        var peakHour = -1
        var peakHourShare = 0
        if (totalHourEnergy > 0f) {
            var bestH = 0
            for (h in 1 until 24) {
                if (hourTotals[h] > hourTotals[bestH]) bestH = h
            }
            peakHour = bestH
            peakHourShare = ((hourTotals[bestH] / totalHourEnergy) * 100f).roundToInt().coerceIn(0, 100)
        }

        val barStart = if (totalDays > 31) safeEnd.minusDays(30) else safeStart
        return ProfileBriefReport(
            startDayEpoch = safeStart.toEpochDay(),
            endDayEpoch = safeEnd.toEpochDay(),
            score = score,
            grade = grade,
            totalDwellMs = totalDwellMs,
            avgDwellMs = avgDwellMs,
            sessionCount = sessionCount,
            activeDays = activeDaySet.size,
            totalDays = totalDays,
            favoritesCount = favCount,
            downloadsCount = dlCount,
            viewsCount = viewCount,
            bounceCount = bounceCount,
            adultCount = adultCount,
            matureCount = matureCount,
            generalCount = generalCount,
            heatmap = heatmap,
            heatmapDayEpochs = rowEpochs,
            peakHour = peakHour,
            peakHourSharePercent = peakHourShare,
            topArtists = aggregateArtists(filtered, limit = 10),
            topTags = aggregateTags(filtered, limit = 12),
            topSpecies = speciesCounts.entries.sortedByDescending { it.value }.take(6).map { it.key to it.value },
            dailyBars = buildDailyBars(filtered, barStart, safeEnd, zoneId)
        )
    }

    private class ArtistAcc(var display: String, var count: Int, var fav: Int, var dwell: Long)

    private class TagAcc(var count: Int, var dwell: Long)

    fun aggregateArtists(events: List<ActivitySessionEvent>, limit: Int = 20): List<RankedArtistStat> {
        val map = HashMap<String, ArtistAcc>()
        var total = 0
        for (ev in events) {
            if (ev.source == RecommendationSignalSource.BOUNCE) continue
            val slug = LocalRecommendationEngine.canonicalArtistKey(ev.artist)
            if (slug.isEmpty()) continue
            val disp = ev.artistDisplay.trim().ifEmpty { ev.artist.trim().ifEmpty { slug } }
            val acc = map.getOrPut(slug) { ArtistAcc(disp, 0, 0, 0L) }
            if (acc.display == slug && disp != slug) acc.display = disp
            acc.count++
            if (ev.source == RecommendationSignalSource.FAVORITED || ev.source == RecommendationSignalSource.DOWNLOADED) {
                acc.fav++
            }
            acc.dwell += ev.dwellMs
            total++
        }
        if (map.isEmpty()) return emptyList()
        val sorted = map.entries.sortedWith(
            compareByDescending<Map.Entry<String, ArtistAcc>> { it.value.count * 2 + it.value.fav * 3 }
                .thenByDescending { it.value.dwell }
                .thenBy { it.key }
        ).take(limit)
        val maxWeight = (sorted.first().value.count * 2 + sorted.first().value.fav * 3).coerceAtLeast(1)
        return sorted.map { (slug, acc) ->
            val w = acc.count * 2 + acc.fav * 3
            RankedArtistStat(
                slug = slug,
                displayName = acc.display,
                count = acc.count,
                favCount = acc.fav,
                dwellMs = acc.dwell,
                sharePercent = ((acc.count.toFloat() / total.coerceAtLeast(1).toFloat()) * 100f).roundToInt(),
                normalized = (w.toFloat() / maxWeight.toFloat()).coerceIn(0f, 1f)
            )
        }
    }

    fun aggregateTags(events: List<ActivitySessionEvent>, limit: Int = 30): List<RankedTagStat> {
        val map = HashMap<String, TagAcc>()
        var totalHits = 0
        for (ev in events) {
            if (ev.source == RecommendationSignalSource.BOUNCE) continue
            val seen = HashSet<String>()
            for (raw in ev.tags) {
                val tag = LocalRecommendationEngine.normalizeTag(raw)
                if (tag.isEmpty() || LocalRecommendationEngine.isGenericTag(tag) || !seen.add(tag)) continue
                val acc = map.getOrPut(tag) { TagAcc(0, 0L) }
                acc.count++
                acc.dwell += ev.dwellMs
                totalHits++
            }
        }
        if (map.isEmpty()) return emptyList()
        val sorted = map.entries.sortedWith(
            compareByDescending<Map.Entry<String, TagAcc>> { it.value.count }
                .thenByDescending { it.value.dwell }
                .thenBy { it.key }
        ).take(limit)
        val maxCount = sorted.first().value.count.coerceAtLeast(1)
        return sorted.map { (tag, acc) ->
            RankedTagStat(
                tag = tag,
                count = acc.count,
                dwellMs = acc.dwell,
                sharePercent = ((acc.count.toFloat() / totalHits.coerceAtLeast(1).toFloat()) * 100f).roundToInt(),
                normalized = (acc.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
            )
        }
    }

    private fun buildDailyBars(
        events: List<ActivitySessionEvent>,
        start: LocalDate,
        end: LocalDate,
        zoneId: ZoneId
    ): List<DailyActivityBar> {
        val days = (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1)
        val views = IntArray(days)
        val saved = IntArray(days)
        val dwells = LongArray(days)
        val drains = FloatArray(days)
        for (ev in events) {
            val d = Instant.ofEpochMilli(ev.tsMs).atZone(zoneId).toLocalDate()
            val idx = ChronoUnit.DAYS.between(start, d).toInt()
            if (idx !in 0 until days) continue
            if (ev.source == RecommendationSignalSource.BOUNCE) {
                views[idx]++
                continue
            }
            if (ev.source == RecommendationSignalSource.FAVORITED || ev.source == RecommendationSignalSource.DOWNLOADED) {
                saved[idx]++
            } else {
                views[idx]++
            }
            dwells[idx] += ev.dwellMs
            drains[idx] += drainForEvent(ev)
        }
        return (0 until days).map { i ->
            val d = start.plusDays(i.toLong())
            DailyActivityBar(
                dayEpoch = d.toEpochDay(),
                dayOfWeekIso = d.dayOfWeek.value,
                views = views[i],
                saved = saved[i],
                dwellMs = dwells[i],
                drainPercent = drains[i].roundToInt()
            )
        }
    }

    private fun computeBriefScore(
        sessionCount: Int,
        favCount: Int,
        dlCount: Int,
        bounceCount: Int,
        avgDwellMs: Long,
        uniqueTagCount: Int
    ): Pair<Int, BriefGrade> {
        if (sessionCount == 0 && favCount == 0 && dlCount == 0) return 0 to BriefGrade.IDLE
        val depth = (ln(1.0 + avgDwellMs / 8_000.0) / ln(1.0 + 90_000.0 / 8_000.0)).coerceIn(0.0, 1.0) * 35.0
        val joy = (ln(1.0 + favCount + dlCount * 1.4) / ln(1.0 + 18.0)).coerceIn(0.0, 1.0) * 30.0
        val bounceRatio = (bounceCount.toDouble() / (sessionCount + bounceCount).coerceAtLeast(1).toDouble()).coerceIn(0.0, 0.85)
        val stickiness = (1.0 - bounceRatio) * 20.0
        val variety = (ln(1.0 + uniqueTagCount.toDouble()) / ln(1.0 + 25.0)).coerceIn(0.0, 1.0) * 15.0
        val score = (depth + joy + stickiness + variety).roundToInt().coerceIn(1, 100)
        val grade = when {
            score >= 85 -> BriefGrade.S
            score >= 68 -> BriefGrade.A
            score >= 48 -> BriefGrade.B
            else -> BriefGrade.C
        }
        return score to grade
    }
}
