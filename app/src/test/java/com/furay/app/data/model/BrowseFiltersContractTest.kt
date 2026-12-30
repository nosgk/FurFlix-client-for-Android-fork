package com.furay.app.data.model

import com.furay.app.data.FA_SPECIES
import com.furay.app.data.FA_SPECIES_FULL_MAP
import com.furay.app.data.FA_SPECIES_GROUPS
import com.furay.app.data.SEARCH_PAGE_SIZE
import com.furay.app.data.remote.FaLink
import com.furay.app.data.remote.parseFaLink
import com.furay.app.viewmodel.GalleryPaginationController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览页（`/browse/`）多维高级筛选契约测试：
 * 覆盖 Category / Type / Species / Gender / Rating / Per-page 的归一化、计数、
 * 性别筛选走 `/search/` 保分页等价映射、分享链接往返、缓存上下文隔离与物种分组完整性。
 */
class BrowseFiltersContractTest {

    @Test
    fun `toBrowseOnlyFilters strips search-only fields and normalizes species sentinel 1`() {
        val raw = SearchFilters(
            orderBy = "popularity",
            orderDirection = "asc",
            ratingGeneral = true,
            ratingMature = false,
            ratingAdult = true,
            typeArt = false,
            typeStory = false,
            category = 2,
            artType = 5,
            species = 1, // FA "Unspecified / Any" sentinel
            genders = listOf("male", "non_binary", "invalid_gender"),
            keywords = listOf("fox", "!feral"),
            perpage = 48,
            range = "30days",
            rangeFrom = "2026-01-01",
            rangeTo = "2026-03-01",
            mode = "all"
        )
        val clean = raw.toBrowseOnlyFilters()

        assertEquals("date", clean.orderBy)
        assertEquals("desc", clean.orderDirection)
        assertEquals("all", clean.range)
        assertEquals("", clean.rangeFrom)
        assertEquals("", clean.rangeTo)
        assertEquals("extended", clean.mode)
        assertTrue(clean.keywords.isEmpty())
        assertTrue(clean.typeArt && clean.typeStory)
        assertEquals(2, clean.category)
        assertEquals(5, clean.artType)
        assertEquals(0, clean.species)
        assertEquals(listOf("male", "non_binary"), clean.genders)
        assertEquals(48, clean.perpage)
        assertTrue(clean.ratingGeneral && !clean.ratingMature && clean.ratingAdult)
    }

    @Test
    fun `browseFilterCount respects global SFW default and counts each dimension once`() {
        // Default NSFW on -> 0 active filters
        assertEquals(0, SearchFilters.defaultBrowseFilters(nsfwEnabled = true).browseFilterCount(nsfwEnabled = true))
        // Default SFW mode -> Mature/Adult off matches SFW default, so still 0 active filters
        assertEquals(0, SearchFilters.defaultBrowseFilters(nsfwEnabled = false).browseFilterCount(nsfwEnabled = false))

        // Individual dimensions
        assertEquals(1, SearchFilters(category = 2).browseFilterCount(nsfwEnabled = true))
        assertEquals(1, SearchFilters(artType = 5).browseFilterCount(nsfwEnabled = true))
        assertEquals(1, SearchFilters(species = 6016).browseFilterCount(nsfwEnabled = true))
        assertEquals(0, SearchFilters(species = 1).browseFilterCount(nsfwEnabled = true))
        assertEquals(1, SearchFilters(genders = listOf("male", "female")).browseFilterCount(nsfwEnabled = true))
        assertEquals(1, SearchFilters(ratingAdult = false).browseFilterCount(nsfwEnabled = true))
        assertEquals(1, SearchFilters(perpage = 48).browseFilterCount(nsfwEnabled = true))

        // All 6 browse dimensions active simultaneously
        val allSix = SearchFilters(
            category = 2,
            artType = 5,
            species = 6016,
            genders = listOf("male", "non_binary"),
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false,
            perpage = 24
        )
        assertEquals(6, allSix.browseFilterCount(nsfwEnabled = true))
        assertTrue(allSix.hasBrowseFilters)
        assertFalse(SearchFilters(species = 1).hasBrowseFilters)
    }

    @Test
    fun `toBrowseGenderSearchFilters preserves all browse dimensions and pagination perpage`() {
        val browse = SearchFilters(
            category = 2,
            artType = 100,
            species = 6016,
            genders = listOf("male", "female"),
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false,
            perpage = 48
        )
        val searchEquivalent = browse.toBrowseGenderSearchFilters()
        val form = searchEquivalent.buildSearchForm("", page = 3).toMap()

        assertEquals("@keywords male female", form["q"])
        assertEquals("3", form["page"])
        assertEquals("48", form["perpage"])
        assertEquals("date", form["order-by"])
        assertEquals("desc", form["order-direction"])
        assertEquals("all", form["range"])
        assertEquals("extended", form["mode"])
        assertEquals("2", form["category"])
        assertEquals("100", form["arttype"])
        assertEquals("6016", form["species"])
        assertEquals("1", form["rating-general"])
        assertEquals("1", form["rating-mature"])
        assertFalse(form.containsKey("rating-adult"))
        assertEquals("1", form["type-art"])
        assertEquals("1", form["type-video"])
    }

    @Test
    fun `toFaBrowseShareUrl uses browse url for 0-1 gender and search url for multi-gender`() {
        val singleGender = SearchFilters(
            category = 2,
            artType = 5,
            species = 6016,
            genders = listOf("male"),
            perpage = 48
        )
        val singleUrl = singleGender.toFaBrowseShareUrl(page = 2)
        assertTrue(singleUrl.startsWith("https://www.furaffinity.net/browse/?"))
        val parsedBrowse = parseFaLink(singleUrl) as? FaLink.Browse
            ?: error("expected Browse link for $singleUrl")
        assertEquals(2, parsedBrowse.page)
        assertEquals(2, parsedBrowse.filters.category)
        assertEquals(5, parsedBrowse.filters.artType)
        assertEquals(6016, parsedBrowse.filters.species)
        assertEquals(listOf("male"), parsedBrowse.filters.genders)
        assertEquals(48, parsedBrowse.filters.perpage)

        val multiGender = singleGender.copy(genders = listOf("male", "non_binary"))
        val multiUrl = multiGender.toFaBrowseShareUrl(page = 2)
        assertTrue(multiUrl.startsWith("https://www.furaffinity.net/search/?"))
        val parsedSearch = parseFaLink(multiUrl) as? FaLink.Search
            ?: error("expected Search link for $multiUrl")
        assertEquals(2, parsedSearch.page)
        assertEquals(listOf("male", "non_binary"), parsedSearch.filters.genders)
        assertEquals(6016, parsedSearch.filters.species)
        assertEquals(48, parsedSearch.filters.perpage)
    }

    @Test
    fun `browseContextKey distinguishes every browse filter dimension including multi-gender`() {
        val base = SearchFilters(perpage = SEARCH_PAGE_SIZE)
        val kBase = GalleryPaginationController.browseContextKey(base, nsfw = true)
        val kCat = GalleryPaginationController.browseContextKey(base.copy(category = 2), nsfw = true)
        val kType = GalleryPaginationController.browseContextKey(base.copy(artType = 5), nsfw = true)
        val kSpecies = GalleryPaginationController.browseContextKey(base.copy(species = 6016), nsfw = true)
        val kGender1 = GalleryPaginationController.browseContextKey(base.copy(genders = listOf("male")), nsfw = true)
        val kGender2 = GalleryPaginationController.browseContextKey(
            base.copy(genders = listOf("male", "female")),
            nsfw = true
        )
        val kRating = GalleryPaginationController.browseContextKey(base.copy(ratingAdult = false), nsfw = true)
        val kPerPage = GalleryPaginationController.browseContextKey(base.copy(perpage = 48), nsfw = true)

        val allKeys = setOf(kBase, kCat, kType, kSpecies, kGender1, kGender2, kRating, kPerPage)
        assertEquals(8, allKeys.size)
        assertNotEquals(kGender1, kGender2)
    }

    @Test
    fun `species groups match exact FurAffinity browse optgroup structure`() {
        assertEquals(398, FA_SPECIES.size)
        assertEquals(5, FA_SPECIES_GROUPS.size)
        assertEquals(
            listOf(
                "General" to 31,
                "Fandom Creations" to 22,
                "Mythological / Fantasy" to 51,
                "Games / Media" to 50,
                "Animal Kingdom" to 243
            ),
            FA_SPECIES_GROUPS.map { it.first to it.second.size }
        )
        val flattened = FA_SPECIES_GROUPS.flatMap { it.second }
        assertEquals(FA_SPECIES.size - 1, flattened.size)
        assertEquals(FA_SPECIES.drop(1), flattened)
        assertEquals("Wolf", FA_SPECIES_FULL_MAP[6016])
        assertEquals("Red Fox", FA_SPECIES_FULL_MAP[14117])
        assertEquals("Protogen", FA_SPECIES_FULL_MAP[11007])
        assertEquals("Dragon (Other)", FA_SPECIES_FULL_MAP[4000])
    }
}
