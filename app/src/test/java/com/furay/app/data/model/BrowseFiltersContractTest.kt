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
 * 浏览页三栏目（「猜你喜欢」/「关注」/「最新发布」）统一高级筛选契约测试：
 * 覆盖 9 维归一化、按栏目计数、性别召回查询包裹、客户端精准过滤与时间戳解析、
 * 一步聚焦内容类型切换、分享链接往返、缓存上下文隔离与物种分组完整性。
 */
class BrowseFiltersContractTest {

    @Test
    fun `toBrowseFilters retains all search-grade browse dimensions while normalizing sentinel and SFW`() {
        val raw = SearchFilters(
            orderBy = "popularity",
            orderDirection = "asc",
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = true,
            typeArt = true,
            typeStory = false,
            category = 2,
            artType = 5,
            species = 1, // FA "Unspecified / Any" sentinel
            genders = listOf("male", "non_binary", "invalid_gender"),
            keywords = listOf("fox", "!feral"),
            perpage = 48,
            range = "30days",
            mode = "all"
        )
        val nsfwOn = raw.toBrowseFilters(nsfwEnabled = true)
        assertEquals("popularity", nsfwOn.orderBy)
        assertEquals("asc", nsfwOn.orderDirection)
        assertEquals("30days", nsfwOn.range)
        assertEquals("extended", nsfwOn.mode)
        assertTrue(nsfwOn.keywords.isEmpty())
        assertTrue(nsfwOn.typeArt && !nsfwOn.typeStory)
        assertEquals(2, nsfwOn.category)
        assertEquals(5, nsfwOn.artType)
        assertEquals(0, nsfwOn.species)
        assertEquals(listOf("male", "non_binary"), nsfwOn.genders)
        assertEquals(48, nsfwOn.perpage)

        val sfwMode = raw.toBrowseFilters(nsfwEnabled = false)
        assertTrue(sfwMode.ratingGeneral && !sfwMode.ratingMature && !sfwMode.ratingAdult)
    }

    @Test
    fun `toBrowseOnlyFilters strips search-only fields for native browse URL`() {
        val raw = SearchFilters(
            orderBy = "popularity",
            orderDirection = "asc",
            category = 2,
            artType = 5,
            species = 1,
            genders = listOf("male"),
            keywords = listOf("fox"),
            perpage = 48,
            range = "30days",
            mode = "all"
        )
        val clean = raw.toBrowseOnlyFilters()
        assertEquals("date", clean.orderBy)
        assertEquals("desc", clean.orderDirection)
        assertEquals("all", clean.range)
        assertTrue(clean.keywords.isEmpty())
        assertEquals(0, clean.species)
        assertEquals(2, clean.category)
        assertEquals(5, clean.artType)
        assertEquals(listOf("male"), clean.genders)
        assertEquals(48, clean.perpage)
    }

    @Test
    fun `browseFilterCount counts effective dimensions per mode and respects SFW default`() {
        assertEquals(0, SearchFilters.defaultBrowseFilters(true).browseFilterCount(true, BrowseFeedMode.ALL))
        assertEquals(0, SearchFilters.defaultBrowseFilters(false).browseFilterCount(false, BrowseFeedMode.ALL))
        assertEquals(0, SearchFilters.defaultBrowseFilters(false).browseFilterCount(false, BrowseFeedMode.FOR_YOU))
        assertEquals(0, SearchFilters.defaultBrowseFilters(false).browseFilterCount(false, BrowseFeedMode.FOLLOWING))

        val allNine = SearchFilters(
            orderBy = "popularity",
            orderDirection = "desc",
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false,
            typeStory = false,
            category = 2,
            artType = 5,
            species = 6016,
            genders = listOf("male", "non_binary"),
            perpage = 24,
            range = "7days"
        )
        assertEquals(9, allNine.browseFilterCount(nsfwEnabled = true, mode = BrowseFeedMode.ALL))
        assertEquals(9, allNine.browseFilterCount(nsfwEnabled = true, mode = BrowseFeedMode.FOR_YOU))
        // Following inbox applies Rating, Content Type, Time Range, Sort, Per-page (5 dimensions)
        assertEquals(5, allNine.browseFilterCount(nsfwEnabled = true, mode = BrowseFeedMode.FOLLOWING))
        assertTrue(allNine.hasBrowseMetadataFilters)
        assertFalse(SearchFilters(species = 1).hasBrowseMetadataFilters)
    }

    @Test
    fun `toBrowseGenderSearchFilters preserves full browse filters including sort range and types`() {
        val browse = SearchFilters(
            orderBy = "popularity",
            orderDirection = "asc",
            category = 2,
            artType = 100,
            species = 6016,
            genders = listOf("male", "female"),
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false,
            typeArt = true,
            typeMusic = false,
            range = "30days",
            perpage = 48
        )
        val form = browse.toBrowseGenderSearchFilters().buildSearchForm("", page = 3).toMap()

        assertEquals("@keywords male female", form["q"])
        assertEquals("3", form["page"])
        assertEquals("48", form["perpage"])
        assertEquals("popularity", form["order-by"])
        assertEquals("asc", form["order-direction"])
        assertEquals("30days", form["range"])
        assertEquals("extended", form["mode"])
        assertEquals("2", form["category"])
        assertEquals("100", form["arttype"])
        assertEquals("6016", form["species"])
        assertEquals("1", form["rating-general"])
        assertEquals("1", form["rating-mature"])
        assertFalse(form.containsKey("rating-adult"))
        assertEquals("1", form["type-art"])
        assertFalse(form.containsKey("type-music"))
    }

    @Test
    fun `wrapRecallQueryForGenders protects OR precedence for For You gender filtering`() {
        assertEquals(
            "@keywords (fox | wolf | dragon)",
            BrowseFilterEngine.wrapRecallQueryForGenders("@keywords fox | wolf | dragon", listOf("male"))
        )
        assertEquals(
            "@lower (alice | bob)",
            BrowseFilterEngine.wrapRecallQueryForGenders("@lower alice | bob", listOf("female"))
        )
        assertEquals(
            "@keywords fox | wolf",
            BrowseFilterEngine.wrapRecallQueryForGenders("@keywords fox | wolf", emptyList())
        )
        val combined = SearchFilters(genders = listOf("male"))
            .buildKeywordQuery(BrowseFilterEngine.wrapRecallQueryForGenders("@keywords fox | wolf", listOf("male")))
        assertEquals("@keywords (fox | wolf) @keywords male", combined)
    }

    @Test
    fun `applyLocalListingFilters filters rating content type thumbnail timestamp range and sorts`() {
        val nowSec = 1_800_000_000L
        val recentArt = Submission(
            id = "300",
            rating = "General",
            fileType = "Image",
            thumbnailUrl = "https://t.furaffinity.net/300@300-${nowSec - 3600}.jpg"
        )
        val oldArt = Submission(
            id = "100",
            rating = "General",
            fileType = "Image",
            thumbnailUrl = "https://t.furaffinity.net/100@300-${nowSec - 20 * 86_400}.jpg"
        )
        val recentMusicAdult = Submission(
            id = "200",
            rating = "Adult",
            fileType = "Music",
            thumbnailUrl = "https://t.furaffinity.net/200@300-${nowSec - 7200}.jpg"
        )

        assertEquals(nowSec - 3600, BrowseFilterEngine.extractUploadTimestampSec(recentArt))

        // Filter to General + Art only + 7days
        val filters = SearchFilters(
            ratingGeneral = true,
            ratingMature = false,
            ratingAdult = false,
            typeArt = true,
            typeFlash = false,
            typePhoto = false,
            typeMusic = false,
            typeStory = false,
            typePoetry = false,
            typeVideo = false,
            range = "7days"
        )
        val result = BrowseFilterEngine.applyLocalListingFilters(
            submissions = listOf(recentArt, oldArt, recentMusicAdult),
            filters = filters,
            nowEpochSec = nowSec
        )
        assertEquals(listOf("300"), result.map { it.id })

        // Ascending chronological sort
        val asc = BrowseFilterEngine.applyLocalListingFilters(
            submissions = listOf(recentArt, recentMusicAdult, oldArt),
            filters = SearchFilters(orderBy = "date", orderDirection = "asc"),
            nowEpochSec = nowSec
        )
        assertEquals(listOf("100", "200", "300"), asc.map { it.id })

        // Popularity sort using cached CardStats favorites
        val pop = BrowseFilterEngine.applyLocalListingFilters(
            submissions = listOf(recentArt, oldArt, recentMusicAdult),
            filters = SearchFilters(orderBy = "popularity", orderDirection = "desc"),
            cardStats = mapOf(
                "100" to CardStats(favorites = 500),
                "200" to CardStats(favorites = 50),
                "300" to CardStats(favorites = 10)
            ),
            nowEpochSec = nowSec
        )
        assertEquals(listOf("100", "200", "300"), pop.map { it.id })
    }

    @Test
    fun `ergonomic content type toggle focuses single type in one tap and restores all cleanly`() {
        val all = SearchFilters()
        assertTrue(all.allContentTypesSelected)

        // From All -> tap Music => ONLY Music selected (1 tap!)
        val musicOnly = BrowseFilterEngine.toggleContentTypeErgonomic(all, BrowseFilterEngine.CONTENT_TYPE_MUSIC)
        assertTrue(musicOnly.typeMusic)
        assertFalse(musicOnly.typeArt || musicOnly.typeStory || musicOnly.typeVideo)

        // Add Story => Music + Story
        val musicAndStory = BrowseFilterEngine.toggleContentTypeErgonomic(musicOnly, BrowseFilterEngine.CONTENT_TYPE_STORY)
        assertTrue(musicAndStory.typeMusic && musicAndStory.typeStory)
        assertFalse(musicAndStory.typeArt)

        // Remove Music => Story only; remove Story => automatically restores All
        val storyOnly = BrowseFilterEngine.toggleContentTypeErgonomic(musicAndStory, BrowseFilterEngine.CONTENT_TYPE_MUSIC)
        assertTrue(storyOnly.typeStory && !storyOnly.typeMusic)
        val restored = BrowseFilterEngine.toggleContentTypeErgonomic(storyOnly, BrowseFilterEngine.CONTENT_TYPE_STORY)
        assertTrue(restored.allContentTypesSelected)
    }

    @Test
    fun `manual dates swap automatically if inverted`() {
        val swapped = BrowseFilterEngine.withNormalizedManualDates(
            SearchFilters(),
            from = "2026-12-25",
            to = "2026-12-01"
        )
        assertEquals("manual", swapped.range)
        assertEquals("2026-12-01", swapped.rangeFrom)
        assertEquals("2026-12-25", swapped.rangeTo)
    }

    @Test
    fun `toFaBrowseShareUrl uses browse url for native params and search url for multi-gender or search extras`() {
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
        assertEquals(6016, parsedBrowse.filters.species)

        val multiGender = singleGender.copy(genders = listOf("male", "non_binary"), range = "7days")
        val multiUrl = multiGender.toFaBrowseShareUrl(page = 2)
        assertTrue(multiUrl.startsWith("https://www.furaffinity.net/search/?"))
        val parsedSearch = parseFaLink(multiUrl) as? FaLink.Search
            ?: error("expected Search link for $multiUrl")
        assertEquals(2, parsedSearch.page)
        assertEquals(listOf("male", "non_binary"), parsedSearch.filters.genders)
        assertEquals("7days", parsedSearch.filters.range)
    }

    @Test
    fun `context keys distinguish every browse and following filter dimension`() {
        val base = SearchFilters(perpage = SEARCH_PAGE_SIZE)
        val browseKeys = setOf(
            GalleryPaginationController.browseContextKey(base, nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(category = 2), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(artType = 5), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(species = 6016), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(genders = listOf("male")), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(genders = listOf("male", "female")), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(ratingAdult = false), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(typeStory = false), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(range = "7days"), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(orderBy = "popularity"), nsfw = true),
            GalleryPaginationController.browseContextKey(base.copy(perpage = 48), nsfw = true)
        )
        assertEquals(11, browseKeys.size)

        val latestBase = GalleryPaginationController.latestContextKey(nsfw = true, filters = base)
        val latestRating = GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(ratingAdult = false))
        val latestType = GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(typeMusic = false))
        val latestRange = GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(range = "3days"))
        val latestSort = GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(orderDirection = "asc"))
        val latestPerPage = GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(perpage = 24))
        assertEquals(6, setOf(latestBase, latestRating, latestType, latestRange, latestSort, latestPerPage).size)
        // Metadata-only filters (species) do not invalidate Following cache
        assertEquals(latestBase, GalleryPaginationController.latestContextKey(nsfw = true, filters = base.copy(species = 6016)))
        assertNotEquals(latestBase, latestRating)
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
        assertEquals(FA_SPECIES.drop(1), FA_SPECIES_GROUPS.flatMap { it.second })
        assertEquals("Wolf", FA_SPECIES_FULL_MAP[6016])
        assertEquals("Red Fox", FA_SPECIES_FULL_MAP[14117])
        assertEquals("Protogen", FA_SPECIES_FULL_MAP[11007])
        assertEquals("Dragon (Other)", FA_SPECIES_FULL_MAP[4000])
    }
}
