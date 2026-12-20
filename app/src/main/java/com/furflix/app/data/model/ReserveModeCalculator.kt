package com.furflix.app.data.model

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Selectable playful local statistics modes for the User Profile telemetry card:
 * - [RESERVE]: Classic 450 mL Reserve Tank (drains on spicy saves/views, passively recharges).
 * - [DISCIPLINE]: 600 mL Discipline Vault (tracks abstinence streak, rewards restraint, drops on Adult/Mature slips).
 * - [BURST]: 1000 mL Cum Pool ("精液池") (accumulates upward with combo multipliers and overflow tracking).
 */
enum class ReserveStatsMode(val key: String) {
    RESERVE("reserve"),
    DISCIPLINE("discipline"),
    BURST("burst");

    companion object {
        fun fromKey(key: String?): ReserveStatsMode =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: RESERVE
    }
}

/**
 * Pure-JVM telemetry calculators for each [ReserveStatsMode].
 * Decoupled from [RecommendationReportBuilder] so every mode maintains its own independent
 * scoring rules, capacity, rates, and 24-hour trajectory math.
 */
object ReserveModeCalculator {

    const val CLASSIC_CAPACITY_ML = ReserveStatus.CAPACITY_ML
    const val DISCIPLINE_CAPACITY_ML = 600
    const val BURST_POOL_CAPACITY_ML = 1000

    const val CLASSIC_RECHARGE_PER_HOUR = RecommendationReportBuilder.PASSIVE_RECHARGE_PER_HOUR
    const val DISCIPLINE_GROWTH_PER_HOUR = 4.2f
    const val BURST_COOLDOWN_ML_PER_HOUR = 30f

    private const val HOUR_MS = RecommendationReportBuilder.HOUR_MS
    private const val LOOKBACK_HOURS = 72
    private const val ACTIVE_WINDOW_MS = 15L * 60_000L
    private const val BURST_COMBO_WINDOW_MS = 20L * 60_000L
    private const val MAX_BURST_COMBO = 2.5f

    /** Dispatches to the dedicated calculator for [mode]. */
    fun computeForMode(
        events: List<ActivitySessionEvent>,
        mode: ReserveStatsMode = ReserveStatsMode.RESERVE,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReserveStatus = when (mode) {
        ReserveStatsMode.RESERVE -> computeClassicReserve(events, nowMs, zoneId)
        ReserveStatsMode.DISCIPLINE -> computeDisciplineReserve(events, nowMs, zoneId)
        ReserveStatsMode.BURST -> computeBurstPool(events, nowMs, zoneId)
    }

    /** Mode 1 — Classic Reserve Tank (drains downward from 100% / 450 mL, recharges +7.5%/h). */
    fun computeClassicReserve(
        events: List<ActivitySessionEvent>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReserveStatus {
        val windowStart = nowMs - LOOKBACK_HOURS.toLong() * HOUR_MS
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
                level = (level + hours * CLASSIC_RECHARGE_PER_HOUR).coerceIn(0f, 100f)
                cursorMs = targetMs
            }
        }

        while (evIdx < recent.size && recent[evIdx].tsMs <= chartStart) {
            val ev = recent[evIdx++]
            rechargeTo(ev.tsMs)
            level = (level - classicDrainForEvent(ev)).coerceIn(0f, 100f)
        }
        rechargeTo(chartStart)

        for (slot in 0 until 24) {
            val slotEnd = chartStart + (slot + 1).toLong() * HOUR_MS
            while (evIdx < recent.size && recent[evIdx].tsMs <= slotEnd) {
                val ev = recent[evIdx++]
                rechargeTo(ev.tsMs)
                val drain = classicDrainForEvent(ev)
                if (drain > 0f) {
                    level = (level - drain).coerceIn(0f, 100f)
                    hourlyRawDrain[slot] += drain
                }
            }
            rechargeTo(slotEnd)
            hourlyLevels[slot] = (level / 100f).coerceIn(0f, 1f)
        }

        val todayStartMs = startOfTodayMs(nowMs, zoneId)
        var todayDrainCount = 0
        var todayDrainSum = 0f
        var todayDwellMs = 0L
        var isDraining = false
        for (ev in recent) {
            val drain = classicDrainForEvent(ev)
            if (drain > 0f && nowMs - ev.tsMs <= ACTIVE_WINDOW_MS) isDraining = true
            if (ev.tsMs >= todayStartMs) {
                if (ev.source != RecommendationSignalSource.BOUNCE) todayDwellMs += ev.dwellMs
                if (drain >= 1.5f) {
                    todayDrainCount++
                    todayDrainSum += drain
                }
            }
        }

        val percent = level.roundToInt().coerceIn(0, 100)
        val currentMl = (percent / 100f * CLASSIC_CAPACITY_ML).roundToInt().coerceIn(0, CLASSIC_CAPACITY_ML)
        val hoursToFull = if (percent >= 100) 0f else ((100f - level) / CLASSIC_RECHARGE_PER_HOUR).coerceAtLeast(0f)
        val todayDrainPct = todayDrainSum.roundToInt().coerceAtMost(999)
        return ReserveStatus(
            mode = ReserveStatsMode.RESERVE,
            percent = percent,
            overflowPercent = percent,
            currentMl = currentMl,
            capacityMl = CLASSIC_CAPACITY_ML,
            isDraining = isDraining,
            hoursToFull = hoursToFull,
            todayDrainCount = todayDrainCount,
            todayDrainPercent = todayDrainPct,
            todayDwellMs = todayDwellMs,
            hourlyLevels = hourlyLevels.toList(),
            hourlyDrains = hourlyRawDrain.map { (it / 20f).coerceIn(0f, 1f) },
            tier = tierForPercent(percent),
            todayOutputMl = ((todayDrainSum / 100f) * CLASSIC_CAPACITY_ML).roundToInt().coerceAtLeast(0)
        )
    }

    /** Mode 2 — Discipline Mode ("自律"): tracks clean restraint streak, willpower resistance, and temptation slips. */
    fun computeDisciplineReserve(
        events: List<ActivitySessionEvent>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReserveStatus {
        val windowStart = nowMs - LOOKBACK_HOURS.toLong() * HOUR_MS
        val chartStart = nowMs - 24L * HOUR_MS
        val recent = events.asSequence()
            .filter { it.tsMs in windowStart..nowMs }
            .sortedBy { it.tsMs }
            .toList()

        val hourlyLevels = FloatArray(24)
        val hourlySlips = FloatArray(24)
        var willpower = 100f
        var cursorMs = windowStart
        var evIdx = 0

        fun cultivateTo(targetMs: Long) {
            if (targetMs > cursorMs) {
                val hours = (targetMs - cursorMs).toFloat() / HOUR_MS.toFloat()
                willpower = (willpower + hours * DISCIPLINE_GROWTH_PER_HOUR).coerceIn(0f, 100f)
                cursorMs = targetMs
            }
        }

        fun applyDisciplineEvent(ev: ActivitySessionEvent): Float {
            val slip = disciplineSlipForEvent(ev)
            if (slip > 0f) {
                willpower = (willpower - slip).coerceIn(0f, 100f)
                return slip
            }
            val bonus = disciplineResistanceBonus(ev)
            if (bonus > 0f) {
                willpower = (willpower + bonus).coerceIn(0f, 100f)
            }
            return 0f
        }

        while (evIdx < recent.size && recent[evIdx].tsMs <= chartStart) {
            val ev = recent[evIdx++]
            cultivateTo(ev.tsMs)
            applyDisciplineEvent(ev)
        }
        cultivateTo(chartStart)

        for (slot in 0 until 24) {
            val slotEnd = chartStart + (slot + 1).toLong() * HOUR_MS
            while (evIdx < recent.size && recent[evIdx].tsMs <= slotEnd) {
                val ev = recent[evIdx++]
                cultivateTo(ev.tsMs)
                val slip = applyDisciplineEvent(ev)
                if (slip > 0f) hourlySlips[slot] += slip
            }
            cultivateTo(slotEnd)
            hourlyLevels[slot] = (willpower / 100f).coerceIn(0f, 1f)
        }

        val todayStartMs = startOfTodayMs(nowMs, zoneId)
        var todaySlips = 0
        var todaySlipSum = 0f
        var todayResisted = 0
        var todayDwellMs = 0L
        var recentSlipActive = false
        var lastSlipTsMs = 0L

        for (ev in events) {
            if (ev.tsMs > nowMs) continue
            val slip = disciplineSlipForEvent(ev)
            if (slip > 0f && ev.tsMs > lastSlipTsMs) lastSlipTsMs = ev.tsMs
            if (ev.tsMs >= windowStart) {
                if (slip > 0f && nowMs - ev.tsMs <= ACTIVE_WINDOW_MS) recentSlipActive = true
                if (ev.tsMs >= todayStartMs) {
                    if (ev.source != RecommendationSignalSource.BOUNCE) todayDwellMs += ev.dwellMs
                    if (slip > 0f) {
                        todaySlips++
                        todaySlipSum += slip
                    } else if (disciplineResistanceBonus(ev) > 0f) {
                        todayResisted++
                    }
                }
            }
        }

        val cleanStreakHours = if (lastSlipTsMs > 0L) {
            ((nowMs - lastSlipTsMs).coerceAtLeast(0L).toFloat() / HOUR_MS.toFloat()).coerceAtMost(999f)
        } else {
            val earliest = events.minOfOrNull { it.tsMs }?.takeIf { it in 1L..nowMs }
            if (earliest != null) {
                ((nowMs - earliest).toFloat() / HOUR_MS.toFloat()).coerceIn(1f, 999f)
            } else {
                LOOKBACK_HOURS.toFloat()
            }
        }

        val percent = willpower.roundToInt().coerceIn(0, 100)
        val currentMl = (percent / 100f * DISCIPLINE_CAPACITY_ML).roundToInt().coerceIn(0, DISCIPLINE_CAPACITY_ML)
        val hoursToFull = if (percent >= 100) 0f else ((100f - willpower) / DISCIPLINE_GROWTH_PER_HOUR).coerceAtLeast(0f)
        return ReserveStatus(
            mode = ReserveStatsMode.DISCIPLINE,
            percent = percent,
            overflowPercent = percent,
            currentMl = currentMl,
            capacityMl = DISCIPLINE_CAPACITY_ML,
            isDraining = recentSlipActive,
            hoursToFull = hoursToFull,
            todayDrainCount = todaySlips,
            todayDrainPercent = todaySlipSum.roundToInt().coerceAtMost(999),
            todayDwellMs = todayDwellMs,
            hourlyLevels = hourlyLevels.toList(),
            hourlyDrains = hourlySlips.map { (it / 26f).coerceIn(0f, 1f) },
            tier = tierForPercent(percent),
            cleanStreakHours = cleanStreakHours,
            temptationResistedCount = todayResisted,
            todayOutputMl = ((todaySlipSum / 100f) * DISCIPLINE_CAPACITY_ML).roundToInt().coerceAtLeast(0)
        )
    }

    /** Mode 3 — Burst Pool Mode ("射爆" / "精液池"): accumulates upward with combo streaks & overflow. */
    fun computeBurstPool(
        events: List<ActivitySessionEvent>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReserveStatus {
        val windowStart = nowMs - LOOKBACK_HOURS.toLong() * HOUR_MS
        val chartStart = nowMs - 24L * HOUR_MS
        val recent = events.asSequence()
            .filter { it.tsMs in windowStart..nowMs }
            .sortedBy { it.tsMs }
            .toList()

        val hourlyLevels = FloatArray(24)
        val hourlySurges = FloatArray(24)
        var poolMl = 0f
        var cursorMs = windowStart
        var evIdx = 0
        var lastBurstTs = 0L
        var combo = 1.0f
        var peakCombo24h = 1.0f

        fun settleCooldownTo(targetMs: Long) {
            if (targetMs > cursorMs) {
                val hours = (targetMs - cursorMs).toFloat() / HOUR_MS.toFloat()
                poolMl = (poolMl - hours * BURST_COOLDOWN_ML_PER_HOUR).coerceAtLeast(0f)
                cursorMs = targetMs
            }
        }

        fun applyBurstEvent(ev: ActivitySessionEvent, trackPeak: Boolean): Float {
            val baseMl = burstBaseMlForEvent(ev)
            if (baseMl <= 0f) return 0f
            combo = if (lastBurstTs > 0L && ev.tsMs - lastBurstTs <= BURST_COMBO_WINDOW_MS) {
                (combo + 0.25f).coerceAtMost(MAX_BURST_COMBO)
            } else {
                1.0f
            }
            lastBurstTs = ev.tsMs
            if (trackPeak) peakCombo24h = max(peakCombo24h, combo)
            val added = baseMl * combo
            poolMl = (poolMl + added).coerceAtMost(BURST_POOL_CAPACITY_ML * 2.5f)
            return added
        }

        while (evIdx < recent.size && recent[evIdx].tsMs <= chartStart) {
            val ev = recent[evIdx++]
            settleCooldownTo(ev.tsMs)
            applyBurstEvent(ev, trackPeak = false)
        }
        settleCooldownTo(chartStart)

        for (slot in 0 until 24) {
            val slotEnd = chartStart + (slot + 1).toLong() * HOUR_MS
            while (evIdx < recent.size && recent[evIdx].tsMs <= slotEnd) {
                val ev = recent[evIdx++]
                settleCooldownTo(ev.tsMs)
                val added = applyBurstEvent(ev, trackPeak = true)
                if (added > 0f) hourlySurges[slot] += added
            }
            settleCooldownTo(slotEnd)
            hourlyLevels[slot] = (poolMl / BURST_POOL_CAPACITY_ML.toFloat()).coerceIn(0f, 1f)
        }

        val todayStartMs = startOfTodayMs(nowMs, zoneId)
        var todayBurstCount = 0
        var todayOutputMlSum = 0f
        var todayDwellMs = 0L
        var isSurging = false
        var todayCombo = 1.0f
        var todayLastTs = 0L

        for (ev in recent) {
            val base = burstBaseMlForEvent(ev)
            if (base > 0f && nowMs - ev.tsMs <= ACTIVE_WINDOW_MS) isSurging = true
            if (ev.tsMs >= todayStartMs) {
                if (ev.source != RecommendationSignalSource.BOUNCE) todayDwellMs += ev.dwellMs
                if (base > 0f) {
                    todayCombo = if (todayLastTs > 0L && ev.tsMs - todayLastTs <= BURST_COMBO_WINDOW_MS) {
                        (todayCombo + 0.25f).coerceAtMost(MAX_BURST_COMBO)
                    } else {
                        1.0f
                    }
                    todayLastTs = ev.tsMs
                    todayBurstCount++
                    todayOutputMlSum += base * todayCombo
                }
            }
        }

        val currentMl = poolMl.roundToInt().coerceAtLeast(0)
        val rawPercent = ((poolMl / BURST_POOL_CAPACITY_ML.toFloat()) * 100f).roundToInt().coerceAtLeast(0)
        val clampedPercent = rawPercent.coerceIn(0, 100)
        val cooldownHours = if (poolMl <= 1f) 0f else (poolMl / BURST_COOLDOWN_ML_PER_HOUR).coerceAtLeast(0f)
        val todayOutputMl = todayOutputMlSum.roundToInt().coerceAtLeast(0)
        return ReserveStatus(
            mode = ReserveStatsMode.BURST,
            percent = clampedPercent,
            overflowPercent = rawPercent,
            currentMl = currentMl,
            capacityMl = BURST_POOL_CAPACITY_ML,
            isDraining = isSurging,
            hoursToFull = cooldownHours,
            todayDrainCount = todayBurstCount,
            todayDrainPercent = ((todayOutputMlSum / BURST_POOL_CAPACITY_ML.toFloat()) * 100f).roundToInt().coerceAtMost(999),
            todayDwellMs = todayDwellMs,
            hourlyLevels = hourlyLevels.toList(),
            hourlyDrains = hourlySurges.map { (it / 180f).coerceIn(0f, 1f) },
            tier = tierForPercent(clampedPercent),
            peakCombo = peakCombo24h,
            todayOutputMl = todayOutputMl
        )
    }

    /** Playful deterministic stamina drain (0..~27%) for classic Reserve mode. */
    fun classicDrainForEvent(ev: ActivitySessionEvent): Float {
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

    /** Willpower slip penalty in Discipline ("自律") mode — only spicy engagement counts as a slip. */
    fun disciplineSlipForEvent(ev: ActivitySessionEvent): Float {
        if (ev.source == RecommendationSignalSource.BOUNCE ||
            ev.source == RecommendationSignalSource.SEARCH ||
            ev.source == RecommendationSignalSource.WATCHED
        ) {
            return 0f
        }
        val rating = ev.rating.trim().lowercase(Locale.ROOT)
        val isAdult = rating == "adult"
        val isMature = rating == "mature"
        val isDeep = ev.source == RecommendationSignalSource.DEEP_DWELL ||
            ev.dwellMs >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS
        return when {
            isAdult && ev.source == RecommendationSignalSource.DOWNLOADED -> 32f
            isAdult && ev.source == RecommendationSignalSource.FAVORITED -> 26f
            isAdult && isDeep -> 14f + (ev.dwellMs / 30_000f).coerceAtMost(8f)
            isMature && (ev.source == RecommendationSignalSource.DOWNLOADED || ev.source == RecommendationSignalSource.FAVORITED) -> 14f
            isMature && isDeep -> 8f
            // Unrated downloads/favorites still count lightly as temptation slips
            rating.isEmpty() && ev.source == RecommendationSignalSource.DOWNLOADED -> 10f
            rating.isEmpty() && ev.source == RecommendationSignalSource.FAVORITED -> 7f
            else -> 0f
        }
    }

    /** Willpower reinforcement in Discipline ("自律") mode for resisting temptation or staying SFW. */
    fun disciplineResistanceBonus(ev: ActivitySessionEvent): Float {
        val rating = ev.rating.trim().lowercase(Locale.ROOT)
        if (ev.source == RecommendationSignalSource.BOUNCE && (rating == "adult" || rating == "mature")) {
            return 2.5f
        }
        if (rating == "general" && ev.source != RecommendationSignalSource.BOUNCE) {
            return 1.2f
        }
        return 0f
    }

    /** Base volume injected into the Burst Pool ("精液池") in mL before combo multiplier. */
    fun burstBaseMlForEvent(ev: ActivitySessionEvent): Float {
        if (ev.source == RecommendationSignalSource.BOUNCE ||
            ev.source == RecommendationSignalSource.SEARCH ||
            ev.source == RecommendationSignalSource.WATCHED
        ) {
            return 0f
        }
        val ratingMult = when (ev.rating.trim().lowercase(Locale.ROOT)) {
            "adult" -> 1.5f
            "mature" -> 1.05f
            else -> 0.55f
        }
        val dwellExtra = if (ev.dwellMs >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS) {
            (ev.dwellMs / 10_000f * 6f).coerceAtMost(36f)
        } else {
            0f
        }
        val base = when {
            ev.source == RecommendationSignalSource.DOWNLOADED -> 64f + dwellExtra
            ev.source == RecommendationSignalSource.FAVORITED -> 50f + dwellExtra
            ev.source == RecommendationSignalSource.DEEP_DWELL ||
                ev.dwellMs >= LocalRecommendationEngine.DEEP_DWELL_THRESHOLD_MS -> 26f + dwellExtra
            ev.dwellMs >= LocalRecommendationEngine.BOUNCE_THRESHOLD_MS -> 12f
            else -> 6f
        }
        return base * ratingMult
    }

    /** Per-event display delta for History timeline rows according to the active [mode]. */
    fun historyEventDelta(ev: ActivitySessionEvent, mode: ReserveStatsMode): Int = when (mode) {
        ReserveStatsMode.RESERVE -> classicDrainForEvent(ev).roundToInt()
        ReserveStatsMode.DISCIPLINE -> {
            val slip = disciplineSlipForEvent(ev).roundToInt()
            if (slip > 0) -slip else disciplineResistanceBonus(ev).roundToInt()
        }
        ReserveStatsMode.BURST -> burstBaseMlForEvent(ev).roundToInt()
    }

    private fun startOfTodayMs(nowMs: Long, zoneId: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
            .atStartOfDay(zoneId).toInstant().toEpochMilli()

    private fun tierForPercent(percent: Int): ReserveTier = when {
        percent >= 85 -> ReserveTier.FULL
        percent >= 60 -> ReserveTier.HIGH
        percent >= 35 -> ReserveTier.MEDIUM
        percent >= 15 -> ReserveTier.LOW
        else -> ReserveTier.SAGE
    }
}
