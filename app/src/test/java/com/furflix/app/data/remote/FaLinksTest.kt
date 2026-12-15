package com.furflix.app.data.remote

import com.furflix.app.data.model.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FA 链接解析回归：真实世界的复制分享形态（裸域、包裹噪声、句子内嵌链接、
 * 带 query 的 view 链接）必须全部可达——"应用内打不开 FA 链接"的根因在此。
 */
class FaLinksTest {

    private fun submission(url: String): FaLink.Submission =
        parseFaLink(url) as? FaLink.Submission ?: error("expected Submission for: $url (got ${parseFaLink(url)})")

    private fun user(url: String): FaLink.User =
        parseFaLink(url) as? FaLink.User ?: error("expected User for: $url")

    @Test
    fun `canonical https view link`() {
        assertEquals("58235654", submission("https://www.furaffinity.net/view/58235654/").id)
    }

    @Test
    fun `scheme-less bare-domain link from clipboard`() {
        assertEquals("123", submission("www.furaffinity.net/view/123").id)
        assertEquals("123", submission("furaffinity.net/view/123/").id)
    }

    @Test
    fun `full image page routes to submission`() {
        assertEquals("77", submission("https://www.furaffinity.net/full/77/").id)
    }

    @Test
    fun `view link with query key keeps numeric id`() {
        assertEquals("123", submission("https://www.furaffinity.net/view/123?key=abc").id)
    }

    @Test
    fun `trailing punctuation and zero-width noise are stripped`() {
        assertEquals("9", submission("https://www.furaffinity.net/view/9。").id)
        assertEquals("9", submission("https://www.furaffinity.net/view/9/\"").id)
        assertEquals("9", submission("https://www.furaffinity.net/view/9\u200B/").id)
    }

    @Test
    fun `link wrapped in surrounding whitespace survives`() {
        assertEquals("42", submission("  https://www.furaffinity.net/view/42/ \n").id)
    }

    @Test
    fun `embedded link inside a sentence is extracted`() {
        val link = submission("看看这个 furaffinity.net/view/9。很好看")
        assertEquals("9", link.id)
    }

    @Test
    fun `non-fa host is not a fa link`() {
        assertNull(parseFaLink("https://example.com/view/123/"))
        assertNull(parseFaLink("https://www.furaffinity.net.evil.io/view/123/"))
    }

    @Test
    fun `plain search words are not links`() {
        assertNull(parseFaLink("red fox 2024"))
        assertNull(parseFaLink("furaffinity.net"))
        assertNull(parseFaLink("furaffinity.net/forums"))
        assertNull(parseFaLink("https://www.furaffinity.net/view/abc/"))
    }

    @Test
    fun `user pages`() {
        assertEquals("foxie", user("https://www.furaffinity.net/user/foxie/").username)
        assertEquals("foxie", user("furaffinity.net/user/foxie").username)
    }

    @Test
    fun `user sub-pages fall back to user profile`() {
        assertEquals("foxie", user("https://www.furaffinity.net/gallery/foxie/").username)
        assertEquals("foxie", user("https://www.furaffinity.net/favorites/foxie/").username)
        assertEquals("foxie", user("https://www.furaffinity.net/scraps/foxie/").username)
        assertEquals("foxie", user("https://www.furaffinity.net/journals/foxie/").username)
    }

    @Test
    fun `favorites sub-page opens the favorites tab`() {
        // 网页版 /favorites/{user}/ 就是收藏页：深链必须直达收藏 tab，
        // 与“我的收藏夹 → 别人的收藏夹”的站内入口行为一致。
        assertEquals("favorites", user("https://www.furaffinity.net/favorites/foxie/").tab)
        assertEquals("favorites", user("furaffinity.net/favorites/foxie").tab)
        assertNull(user("https://www.furaffinity.net/gallery/foxie/").tab)
        assertNull(user("https://www.furaffinity.net/user/foxie/").tab)
    }

    @Test
    fun `search deep link carries query and clamped filters`() {
        val link = parseFaLink("https://www.furaffinity.net/search/?q=red+fox&order-by=date&perpage=100&rating-general=1")
            as? FaLink.Search ?: error("expected Search")
        assertEquals("red fox", link.query)
        assertEquals("date", link.filters.orderBy)
        assertEquals(SearchFilters.PERPAGE_MAX, link.filters.perpage)
        assertTrue(link.filters.ratingGeneral)
    }

    @Test
    fun `search inline-at form also parses`() {
        val link = parseFaLink("https://www.furaffinity.net/search/@q=fox&rating-general=1")
            as? FaLink.Search ?: error("expected Search")
        assertEquals("fox", link.query)
        assertTrue(link.filters.ratingGeneral)
    }

    @Test
    fun `search link with rating key present but zero means explicit uncheck`() {
        val link = parseFaLink("https://www.furaffinity.net/search/?q=fox&rating-general=0&rating-mature=0&rating-adult=0")
            as? FaLink.Search ?: error("expected Search")
        assertEquals("fox", link.query)
        assertTrue(!link.filters.ratingGeneral && !link.filters.ratingMature && !link.filters.ratingAdult)
    }

    @Test
    fun `bare search url without q is not routable`() {
        assertNull(parseFaLink("https://www.furaffinity.net/search/"))
    }

    @Test
    fun `browse filters round trip via toFaBrowseUrl`() {
        val filters = SearchFilters(
            perpage = 48,
            category = 2,
            genders = listOf("male"),
            ratingGeneral = true,
            ratingMature = true,
            ratingAdult = false
        )
        val url = filters.toFaBrowseUrl(page = 3)
        val link = parseFaLink(url) as? FaLink.Browse ?: error("expected Browse for: $url")
        assertEquals(3, link.page)
        assertEquals(48, link.filters.perpage)
        assertEquals(2, link.filters.category)
        assertEquals(listOf("male"), link.filters.genders)
        assertTrue(link.filters.ratingGeneral && link.filters.ratingMature && !link.filters.ratingAdult)
    }

    @Test
    fun `browse link clamps invalid parameters`() {
        val link = parseFaLink("https://www.furaffinity.net/browse/2/?perpage=999&cat=999999&rating_general=1&rating_mature=0&rating_adult=0")
            as? FaLink.Browse ?: error("expected Browse")
        assertEquals(2, link.page)
        assertEquals(SearchFilters.PERPAGE_MAX, link.filters.perpage)
        assertEquals(0, link.filters.category)
        assertTrue(link.filters.ratingGeneral && !link.filters.ratingMature && !link.filters.ratingAdult)
    }

    @Test
    fun `live captured browse and search urls map All sentinels and page cleanly`() {
        val browse = parseFaLink(
            "https://www.furaffinity.net/browse/?cat=1&atype=1&species=1&gender=&perpage=48&page=2&rating_general=1&rating_mature=1&rating_adult=1&go=Apply"
        ) as? FaLink.Browse ?: error("expected Browse")
        assertEquals(2, browse.page)
        assertEquals(48, browse.filters.perpage)
        assertEquals(0, browse.filters.category)
        assertEquals(0, browse.filters.artType)
        assertEquals(0, browse.filters.species)
        assertEquals(0, browse.filters.advancedFilterCount)

        val nextFormBrowse = parseFaLink(
            "https://www.furaffinity.net/browse/?cat=0&atype=0&species=0&rating_general=1&rating_mature=1&rating_adult=1&per_page=48&page=3"
        ) as? FaLink.Browse ?: error("expected Browse")
        assertEquals(3, nextFormBrowse.page)
        assertEquals(48, nextFormBrowse.filters.perpage)

        val liveSearch = parseFaLink(
            "https://www.furaffinity.net/search/?perpage=48&order-by=popularity&order-direction=desc&range=7days&rating-general=1&rating-mature=1&rating-adult=1&type-art=1&type-music=1&type-flash=1&type-story=1&type-photo=1&type-poetry=1&type-video=1&q=fox&page=2"
        ) as? FaLink.Search ?: error("expected Search")
        assertEquals("fox", liveSearch.query)
        assertEquals(2, liveSearch.page)
        assertEquals(48, liveSearch.filters.perpage)
        assertEquals("popularity", liveSearch.filters.orderBy)
        assertEquals("desc", liveSearch.filters.orderDirection)
        assertEquals("7days", liveSearch.filters.range)
        assertEquals("extended", liveSearch.filters.mode)
    }

    @Test
    fun `search direct target jumps on numeric submission id and at-prefixed username`() {
        val post = parseSearchDirectTarget("66212428") as? FaLink.Submission
            ?: error("expected direct Submission")
        assertEquals("66212428", post.id)

        val userHalf = parseSearchDirectTarget("@zyyphelze") as? FaLink.User
            ?: error("expected direct User for @zyyphelze")
        assertEquals("zyyphelze", userHalf.username)

        val userFullWidth = parseSearchDirectTarget("＠dark_wolf.99-a~") as? FaLink.User
            ?: error("expected direct User for full-width ＠")
        assertEquals("dark_wolf.99-a~", userFullWidth.username)

        // 剪贴板解析 parseFaLink 不得误判裸数字或 @用户名
        assertNull(parseFaLink("66212428"))
        assertNull(parseFaLink("@zyyphelze"))

        // FA 搜索语法与多词查询不得被劫持为直达
        assertNull(parseSearchDirectTarget("@keywords"))
        assertNull(parseSearchDirectTarget("@title"))
        assertNull(parseSearchDirectTarget("@keywords fox"))
        assertNull(parseSearchDirectTarget("66212428 wolf"))
        assertNull(parseSearchDirectTarget("@zyyphelze art"))
        assertNull(parseSearchDirectTarget("0"))
    }
}
