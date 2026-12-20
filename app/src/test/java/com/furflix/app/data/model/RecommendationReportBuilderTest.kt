package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RecommendationReportBuilderTest {

    private val utc = ZoneOffset.UTC
    private val hourMs = RecommendationReportBuilder.HOUR_MS
    private val nowMs = LocalDate.of(2026, 12, 18).atTime(15, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `reserve status drains on saves and passively recharges over time`() {
        val full = RecommendationReportBuilder.computeReserveStatus(emptyList(), nowMs, utc)
        assertEquals(100, full.percent)
        assertEquals(ReserveStatus.CAPACITY_ML, full.currentMl)
        assertEquals(ReserveTier.FULL, full.tier)
        assertEquals(24, full.hourlyLevels.size)
        assertFalse(full.isDraining)

        // Bounce must drain nothing.
        val bounceOnly = listOf(
            ActivitySessionEvent(tsMs = nowMs - 60_000L, source = RecommendationSignalSource.BOUNCE, rating = "Adult")
        )
        assertEquals(100, RecommendationReportBuilder.computeReserveStatus(bounceOnly, nowMs, utc).percent)

        // Recent adult favorite + download drops reserve and marks active draining.
        val heavy = listOf(
            ActivitySessionEvent(tsMs = nowMs - 300_000L, dwellMs = 45_000L, source = RecommendationSignalSource.FAVORITED, rating = "Adult"),
            ActivitySessionEvent(tsMs = nowMs - 120_000L, dwellMs = 60_000L, source = RecommendationSignalSource.DOWNLOADED, rating = "Adult")
        )
        val drained = RecommendationReportBuilder.computeReserveStatus(heavy, nowMs, utc)
        assertTrue(drained.percent < 70)
        assertTrue(drained.isDraining)
        assertTrue(drained.hoursToFull > 0f)
        assertTrue(drained.hourlyDrains.last() > 0f)

        // 16 hours later, passive recharge brings it back up to 100%.
        val recovered = RecommendationReportBuilder.computeReserveStatus(heavy, nowMs + 16L * hourMs, utc)
        assertEquals(100, recovered.percent)
        assertFalse(recovered.isDraining)
    }

    @Test
    fun `brief report filters custom date range builds heatmap peak hour and rankings`() {
        val dec16OneAm = LocalDate.of(2026, 12, 16).atTime(1, 15).toInstant(utc).toEpochMilli()
        val dec18TwoPm = LocalDate.of(2026, 12, 18).atTime(14, 20).toInstant(utc).toEpochMilli()
        val outside = LocalDate.of(2026, 12, 1).atTime(10, 0).toInstant(utc).toEpochMilli()

        val events = listOf(
            ActivitySessionEvent(dec16OneAm, 40_000L, RecommendationSignalSource.FAVORITED, "starfox", "Star_Fox", listOf("kitsune", "neon"), "Fox", "Adult", "1", "One"),
            ActivitySessionEvent(dec16OneAm + 120_000L, 50_000L, RecommendationSignalSource.DOWNLOADED, "starfox", "Star_Fox", listOf("kitsune"), "Fox", "Adult", "2", "Two"),
            ActivitySessionEvent(dec18TwoPm, 10_000L, RecommendationSignalSource.HISTORY, "other", "Other", listOf("forest"), "Wolf", "General", "3", "Three"),
            ActivitySessionEvent(outside, 90_000L, RecommendationSignalSource.DOWNLOADED, "old", "Old", listOf("ignored"), "Dragon", "Mature", "4", "Old")
        )

        val report = RecommendationReportBuilder.buildBriefReport(
            events = events,
            startDate = LocalDate.of(2026, 12, 14),
            endDate = LocalDate.of(2026, 12, 20),
            zoneId = utc,
            nowMs = nowMs
        )
        assertEquals(7, report.heatmap.size)
        assertTrue(report.heatmap.all { it.size == 24 })
        assertEquals(1, report.peakHour)
        assertTrue(report.peakHourSharePercent >= 60)
        assertEquals(100_000L, report.totalDwellMs)
        assertEquals(1, report.favoritesCount)
        assertEquals(1, report.downloadsCount)
        assertEquals(2, report.adultCount)
        assertEquals(1, report.generalCount)
        assertEquals("Star_Fox", report.topArtists.first().displayName)
        assertEquals("kitsune", report.topTags.first().tag)
        assertTrue(report.score in 1..100)
        assertEquals(7, report.dailyBars.size)
    }

    @Test
    fun `clearAllBounces resets past bounces without locking tags into ignore list`() {
        val state = RecommendationStoreState(
            seeds = listOf(
                RecommendationSeed(RecommendationSignalSource.BOUNCE, tags = listOf("oops"), submissionId = "b1", dwellMs = 1_000L, bounceCount = 1),
                RecommendationSeed(RecommendationSignalSource.FAVORITED, tags = listOf("keep"), submissionId = "f1", dwellMs = 20_000L, bounceCount = 1)
            ),
            impressions = listOf(ImpressionRecord("imp1", count = 4, clicked = false)),
            ignoredBounceTags = listOf("legacy")
        )
        val cleaned = RecommendationRecordOps.clearAllBounces(state)
        assertEquals(listOf("f1"), cleaned.seeds.map { it.submissionId })
        assertEquals(0, cleaned.seeds.first().bounceCount)
        assertEquals(1, cleaned.impressions.first().count)
        assertTrue(cleaned.ignoredBounceTags.isEmpty())
    }

    @Test
    fun `discipline mode tracks clean streak resistance bonuses and adult slips`() {
        val clean = ReserveModeCalculator.computeDisciplineReserve(emptyList(), nowMs, utc)
        assertEquals(ReserveStatsMode.DISCIPLINE, clean.mode)
        assertEquals(100, clean.percent)
        assertEquals(ReserveModeCalculator.DISCIPLINE_CAPACITY_ML, clean.currentMl)
        assertTrue(clean.cleanStreakHours >= 72f)
        assertFalse(clean.isDraining)

        val events = listOf(
            ActivitySessionEvent(tsMs = nowMs - 2L * hourMs, dwellMs = 40_000L, source = RecommendationSignalSource.FAVORITED, rating = "Adult"),
            ActivitySessionEvent(tsMs = nowMs - 30L * 60_000L, dwellMs = 1_500L, source = RecommendationSignalSource.BOUNCE, rating = "Adult"),
            ActivitySessionEvent(tsMs = nowMs - 10L * 60_000L, dwellMs = 20_000L, source = RecommendationSignalSource.HISTORY, rating = "General")
        )
        val status = ReserveModeCalculator.computeDisciplineReserve(events, nowMs, utc)
        assertEquals(ReserveStatsMode.DISCIPLINE, status.mode)
        assertTrue(status.percent < 100)
        assertEquals(1, status.todayDrainCount)
        assertEquals(2, status.temptationResistedCount)
        assertTrue(status.cleanStreakHours in 1.9f..2.1f)
        assertTrue(ReserveModeCalculator.historyEventDelta(events[0], ReserveStatsMode.DISCIPLINE) < 0)
        assertTrue(ReserveModeCalculator.historyEventDelta(events[1], ReserveStatsMode.DISCIPLINE) > 0)
    }

    @Test
    fun `burst pool accumulates upward with combo multiplier overflow and passive cooldown`() {
        val dry = ReserveModeCalculator.computeBurstPool(emptyList(), nowMs, utc)
        assertEquals(ReserveStatsMode.BURST, dry.mode)
        assertEquals(0, dry.percent)
        assertEquals(0, dry.currentMl)
        assertEquals(ReserveModeCalculator.BURST_POOL_CAPACITY_ML, dry.capacityMl)

        // Rapid-fire Adult saves within 20 minutes build combo multiplier and overflow past 1000 mL.
        val frenzy = (0 until 8).map { i ->
            ActivitySessionEvent(
                tsMs = nowMs - (8 - i) * 60_000L,
                dwellMs = 45_000L,
                source = RecommendationSignalSource.DOWNLOADED,
                rating = "Adult"
            )
        }
        val pool = ReserveModeCalculator.computeBurstPool(frenzy, nowMs, utc)
        assertEquals(ReserveStatsMode.BURST, pool.mode)
        assertTrue(pool.isDraining)
        assertTrue("Expected peak combo >= 2.0x, got ${pool.peakCombo}", pool.peakCombo >= 2.0f)
        assertTrue("Expected overflow > 100%, got ${pool.overflowPercent}", pool.overflowPercent > 100)
        assertEquals(100, pool.percent)
        assertTrue(pool.currentMl > ReserveModeCalculator.BURST_POOL_CAPACITY_ML)
        assertTrue(pool.todayOutputMl > 1000)
        assertTrue(ReserveModeCalculator.historyEventDelta(frenzy.first(), ReserveStatsMode.BURST) > 50)

        // After 10 hours of idle cooldown (-30 mL/h), pool level drops noticeably.
        val cooled = ReserveModeCalculator.computeBurstPool(frenzy, nowMs + 10L * hourMs, utc)
        assertTrue(cooled.currentMl < pool.currentMl)
        assertFalse(cooled.isDraining)
    }
}
