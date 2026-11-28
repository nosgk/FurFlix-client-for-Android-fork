package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryPaginationUrlPreservationTest {

    @Test
    fun `search buildSearchForm preserves all filters, query and keywords across page jumps`() {
        val filters = SearchFilters(
            orderBy = "popularity",
            orderDirection = "asc",
            category = 14,
            artType = 100,
            species = 6075,
            range = "30days",
            mode = "extended",
            perpage = 72,
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false,
            typeArt = true,
            typeStory = true,
            keywords = listOf("dragon", "!sketch")
        )

        val page1 = filters.buildSearchForm("crimson", 1).toMap()
        val page5 = filters.buildSearchForm("crimson", 5).toMap()

        assertEquals("1", page1["page"])
        assertEquals("5", page5["page"])
        assertEquals(page1 - "page", page5 - "page")
        assertEquals("popularity", page5["order-by"])
        assertEquals("asc", page5["order-direction"])
        assertEquals("14", page5["category"])
        assertEquals("100", page5["arttype"])
        assertEquals("6075", page5["species"])
        assertEquals("30days", page5["range"])
        assertEquals("72", page5["perpage"])
        assertEquals("1", page5["rating-general"])
        assertEquals("1", page5["rating-mature"])
        assertEquals("1", page5["type-art"])
        assertEquals("1", page5["type-story"])
        assertTrue(page5["q"].orEmpty().contains("crimson"))
        assertTrue(page5["q"].orEmpty().contains("dragon"))
    }

    @Test
    fun `browse toBrowseQueryMap preserves category, tag, species, gender and rating filters`() {
        val filters = SearchFilters(
            category = 4,
            artType = 2,
            species = 10,
            genders = listOf("2"),
            keywords = listOf("watercolor"),
            ratingGeneral = true,
            ratingMature = false,
            ratingAdult = true
        )

        val browseMap = filters.toBrowseQueryMap()
        assertEquals("4", browseMap["cat"])
        assertEquals("2", browseMap["atype"])
        assertEquals("10", browseMap["species"])
        assertEquals("2", browseMap["gender"])
        assertEquals("watercolor", browseMap["tag"])
        assertEquals("1", browseMap["rating_general"])
        assertEquals("0", browseMap["rating_mature"])
        assertEquals("1", browseMap["rating_adult"])
    }
}
