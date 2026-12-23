package com.furflix.app.data.model

import com.furflix.app.viewmodel.GalleryPaginationController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecommendationDateRangeTest {

    private val fixedToday = LocalDate.of(2026, 12, 23)

    @Test
    fun allSixPresetsMapToValidSearchFilters() {
        val base = SearchFilters()

        val all = RecommendationDateRange(RecommendationDateRangePreset.ALL)
            .applyToSearchFilters(base, fixedToday)
        assertEquals("all", all.range)
        assertEquals("", all.rangeFrom)
        assertEquals("", all.rangeTo)
        assertFalse(RecommendationDateRange.ALL.isActive)

        val d3 = RecommendationDateRange(RecommendationDateRangePreset.DAYS_3)
            .applyToSearchFilters(base, fixedToday)
        assertEquals("3days", d3.range)
        assertEquals("", d3.rangeFrom)
        assertEquals("", d3.rangeTo)

        val d15 = RecommendationDateRange(RecommendationDateRangePreset.DAYS_15)
            .applyToSearchFilters(base, fixedToday)
        assertEquals("manual", d15.range)
        assertEquals("2026-12-08", d15.rangeFrom)
        assertEquals("2026-12-23", d15.rangeTo)

        val d31 = RecommendationDateRange(RecommendationDateRangePreset.DAYS_31)
            .applyToSearchFilters(base, fixedToday)
        assertEquals("manual", d31.range)
        assertEquals("2026-11-22", d31.rangeFrom)
        assertEquals("2026-12-23", d31.rangeTo)

        val y1 = RecommendationDateRange(RecommendationDateRangePreset.YEAR_1)
            .applyToSearchFilters(base, fixedToday)
        assertEquals("1year", y1.range)
        assertEquals("", y1.rangeFrom)
        assertEquals("", y1.rangeTo)

        val custom = RecommendationDateRange(
            preset = RecommendationDateRangePreset.CUSTOM,
            customFrom = "2026-06-01",
            customTo = "2026-06-30"
        )
        assertTrue(custom.isActive)
        val customFilters = custom.applyToSearchFilters(base, fixedToday)
        assertEquals("manual", customFilters.range)
        assertEquals("2026-06-01", customFilters.rangeFrom)
        assertEquals("2026-06-30", customFilters.rangeTo)
    }

    @Test
    fun customRangeSwapsInvertedBoundsAndSanitizesBlank() {
        val inverted = RecommendationDateRange(
            preset = RecommendationDateRangePreset.CUSTOM,
            customFrom = "2026-12-20",
            customTo = "2026-12-01"
        ).normalized()
        assertEquals("2026-12-01", inverted.customFrom)
        assertEquals("2026-12-20", inverted.customTo)

        val emptyCustom = RecommendationDateRange(
            preset = RecommendationDateRangePreset.CUSTOM,
            customFrom = "invalid",
            customTo = ""
        ).normalized()
        assertEquals(RecommendationDateRangePreset.ALL, emptyCustom.preset)
        assertFalse(emptyCustom.isActive)
    }

    @Test
    fun browseContextKeyDistinguishesDateRangeAndTypeFilters() {
        val filters = SearchFilters()
        val keyAll = GalleryPaginationController.browseContextKey(
            filters = filters,
            nsfw = true,
            forYou = true,
            extraForYouKey = "types=|date=${RecommendationDateRange.ALL.contextKeyToken()}"
        )
        val key15d = GalleryPaginationController.browseContextKey(
            filters = filters,
            nsfw = true,
            forYou = true,
            extraForYouKey = "types=|date=${RecommendationDateRange(RecommendationDateRangePreset.DAYS_15).contextKeyToken()}"
        )
        val keyCustom = GalleryPaginationController.browseContextKey(
            filters = filters,
            nsfw = true,
            forYou = true,
            extraForYouKey = "types=flash|date=${RecommendationDateRange(RecommendationDateRangePreset.CUSTOM, "2026-01-01", "2026-02-01").contextKeyToken()}"
        )
        assertNotEquals(keyAll, key15d)
        assertNotEquals(key15d, keyCustom)
    }
}
