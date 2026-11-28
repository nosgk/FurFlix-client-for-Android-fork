package com.furflix.app.data.remote

import com.furflix.app.data.model.SearchQueryStats
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaGalleryPaginationParserTest {

    @Test
    fun `parseSearchPagination reads page select, Last button and Next state`() {
        val html = """
            <html><body>
              <form method="get" action="/search/">
                <button type="submit" name="page" value="1" disabled="disabled">Prev</button>
                <select name="page">
                  <option value="1" selected="selected">1</option>
                  <option value="2">2</option>
                  <option value="70">70</option>
                </select>
                <button type="submit" name="page" value="2">Next</button>
                <button type="submit" name="page" value="70">Last</button>
              </form>
            </body></html>
        """.trimIndent()
        val meta = FaGalleryPaginationParser.parseSearchPagination(
            doc = Jsoup.parse(html),
            currentPage = 1,
            perPage = 72,
            stats = SearchQueryStats(totalResults = 12_346L),
            rawItemCount = 72
        )
        assertEquals(70, meta.totalPages)
        assertTrue(meta.hasNext)
        assertFalse(meta.hasPrev)
    }

    @Test
    fun `parseSearchPagination falls back to capped query-stats when select is absent`() {
        val html = """
            <html><body>
              <button type="submit" name="page" value="2">Next</button>
            </body></html>
        """.trimIndent()
        val meta = FaGalleryPaginationParser.parseSearchPagination(
            doc = Jsoup.parse(html),
            currentPage = 1,
            perPage = 72,
            stats = SearchQueryStats(totalResults = 9_999L),
            rawItemCount = 72
        )
        assertEquals(70, meta.totalPages)
        assertTrue(meta.hasNext)
    }

    @Test
    fun `parseBrowsePagination supports blank form action and unknown total`() {
        val html = """
            <html><body>
              <div class="aligncenter">
                <form method="GET"><button type="submit">Back</button></form>
                <span>Page #2</span>
                <form method="GET"><button type="submit">Next</button></form>
              </div>
            </body></html>
        """.trimIndent()
        val meta = FaGalleryPaginationParser.parseBrowsePagination(
            doc = Jsoup.parse(html),
            currentPage = 2,
            rawItemCount = 72
        )
        assertNull(meta.totalPages)
        assertTrue(meta.hasNext)
        assertTrue(meta.hasPrev)
        assertEquals("https://www.furaffinity.net/browse/", meta.nextUrl)
    }

    @Test
    fun `parseMessageCenterPagination extracts cursor links with tilde`() {
        val html = """
            <html><body>
              <a class="button standard prev" href="/msg/submissions/new~99999999@72/">Prev. 72</a>
              <a class="button standard" href="/msg/submissions/new~12345678@72/">Next 72</a>
            </body></html>
        """.trimIndent()
        val meta = FaGalleryPaginationParser.parseMessageCenterPagination(
            doc = Jsoup.parse(html),
            currentPage = 2,
            rawItemCount = 72
        )
        assertNull(meta.totalPages)
        assertTrue(meta.hasNext)
        assertTrue(meta.hasPrev)
        assertEquals("https://www.furaffinity.net/msg/submissions/new~12345678@72/", meta.nextUrl)
        assertEquals("https://www.furaffinity.net/msg/submissions/new~99999999@72/", meta.prevUrl)
    }

    @Test
    fun `parsePathPagination handles user gallery and user favorites cursor forms`() {
        val galleryHtml = """
            <html><body>
              <form method="post" action="/gallery/artist/1/"><button type="submit">Prev</button></form>
              <form method="post" action="/gallery/artist/3/"><button type="submit">Next</button></form>
            </body></html>
        """.trimIndent()
        val galleryMeta = FaGalleryPaginationParser.parsePathPagination(
            doc = Jsoup.parse(galleryHtml),
            pathPrefix = "/gallery/artist/",
            currentPage = 2,
            rawItemCount = 72
        )
        assertNull(galleryMeta.totalPages)
        assertTrue(galleryMeta.hasNext)
        assertTrue(galleryMeta.hasPrev)
        assertEquals("https://www.furaffinity.net/gallery/artist/3/", galleryMeta.nextUrl)

        val favEndHtml = """
            <html><body>
              <form method="get" action="/favorites/artist/555000/prev"><button type="submit">Prev</button></form>
            </body></html>
        """.trimIndent()
        val favEndMeta = FaGalleryPaginationParser.parsePathPagination(
            doc = Jsoup.parse(favEndHtml),
            pathPrefix = "/favorites/artist/",
            currentPage = 4,
            rawItemCount = 19
        )
        assertEquals(4, favEndMeta.totalPages)
        assertFalse(favEndMeta.hasNext)
        assertTrue(favEndMeta.hasPrev)
        assertNull(favEndMeta.nextUrl)
    }
}
