package com.furflix.app.data.remote

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaHtmlParsersTest {

    @Test
    fun `extractDigitsInt parses formatted numbers and ignores noise`() {
        assertEquals(123456, FaHtmlParsers.extractDigitsInt("123,456 views"))
        assertEquals(42, FaHtmlParsers.extractDigitsInt("  42  "))
        assertEquals(0, FaHtmlParsers.extractDigitsInt("0"))
        assertNull(FaHtmlParsers.extractDigitsInt("no digits"))
        assertNull(FaHtmlParsers.extractDigitsInt(""))
        assertNull(FaHtmlParsers.extractDigitsInt(null))
        assertEquals(Int.MAX_VALUE, FaHtmlParsers.extractDigitsInt("99999999999999"))
    }

    @Test
    fun `parseFigure extracts thumbnail ratio, rating, type, and author fallbacks in one pass`() {
        val html = """
            <section id="gallery-search-results">
              <figure id="sid-66696429" class="r-adult t-audio u-wolf_artist">
                <b><u><a href="/view/66696429/" title="Fallback Title">
                  <img src="//t.furaffinity.net/66696429@300-1792030318.jpg" data-width="300" data-height="200" />
                </a></u></b>
                <figcaption>
                  <p><a href="/view/66696429/">Midnight Synth</a></p>
                  <p><a href="/user/wolf_artist/">Wolf Artist</a></p>
                </figcaption>
              </figure>
              <figure id="sid-66696430" class="r-mature t-video u-fox_creator">
                <b><u><a href="/view/66696430/" title="No Caption Link">
                  <img data-src="/media/thumb.png" />
                </a></u></b>
                <figcaption></figcaption>
              </figure>
            </section>
        """.trimIndent()

        val doc = Jsoup.parse(html, FurAffinityScraper.FA_BASE)
        val items = FaHtmlParsers.parseSearchResults(doc, defaultAuthor = "DefaultOwner", defaultAuthorUsername = "owner")
        assertEquals(2, items.size)

        val first = items[0]
        assertEquals("66696429", first.id)
        assertEquals("Midnight Synth", first.title)
        assertEquals("Wolf Artist", first.author)
        assertEquals("wolf_artist", first.authorUsername)
        assertEquals("https://t.furaffinity.net/66696429@300-1792030318.jpg", first.thumbnailUrl)
        assertEquals(1.5f, first.thumbnailWidthOnHeightRatio, 0.001f)
        assertEquals("Adult", first.rating)
        assertEquals("Music", first.fileType)

        val second = items[1]
        assertEquals("66696430", second.id)
        assertEquals("No Caption Link", second.title)
        assertEquals("fox_creator", second.authorUsername)
        assertEquals("https://www.furaffinity.net/media/thumb.png", second.thumbnailUrl)
        assertEquals("Mature", second.rating)
        assertEquals("Video", second.fileType)
    }

    @Test
    fun `parseSubmissionDetail extracts metadata, comments nesting, minigallery, and download link`() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Starlit Ridge by Galvin" />
                <meta property="og:image" content="//d.furaffinity.net/art/galvin/1700000000/1700000000.galvin_ridge.png" />
              </head>
              <body>
                <div id="header">
                  <a href="/user/logged_in_me/"><span class="c-usernameBlockSimple__displayName">LoggedInMe</span></a>
                </div>
                <div id="pageid-submission">
                  <a href="/user/galvin/"><span class="c-usernameBlockSimple__displayName">Galvin</span></a>
                  <img class="submission-user-icon" src="//a.furaffinity.net/1700000000/galvin.gif" />
                  <img id="submissionImg" data-fullview-src="//d.furaffinity.net/art/galvin/1700000000/1700000000.galvin_ridge.png" />
                  <div id="submission-options">
                    <a class="button" href="/fav/12345/?key=abc">-Fav</a>
                    <a class="button" href="//d.furaffinity.net/art/galvin/1700000000/1700000000.galvin_ridge.png">Download</a>
                  </div>
                  <div class="submission-description-text">
                    <div class="submission-content-header">strip me</div>
                    Hello <a href="/user/friend/">friend</a>
                  </div>
                  <span class="popup_date" data-time="1700000000" title="Nov 14, 2023 22:13">2 hours ago</span>
                  <div class="stats-container">
                    <div class="views">12,345</div>
                    <div class="favorites">678</div>
                    <div class="comments">2</div>
                  </div>
                  <section class="tags-row">
                    <a href="/search/?q=wolf">wolf</a>
                    <a href="/search/?q=Wolf">Wolf</a>
                    <a href="/search/?q=night">night</a>
                  </section>
                  <div id="minigallery">
                    <div class="minigallery-title">
                      <a href="/gallery/galvin/">Main Gallery</a> 1,234 submissions
                      <div class="minigallery-navigation">
                        <a href="/view/12346/">Newer</a>
                        <a href="/view/12344/">Older</a>
                      </div>
                    </div>
                  </div>
                  <div class="comment_container" style="width:100%" data-timestamp="1700000100">
                    <a class="comment_anchor" id="cid:101"></a>
                    <img class="comment_useravatar" alt="alice" src="//a.furaffinity.net/alice.gif" />
                    <a class="c-usernameBlock__displayName"><span class="js-displayName">Alice</span></a>
                    <comment-user-text>First!</comment-user-text>
                  </div>
                  <div class="comment_container" style="width:94%" data-timestamp="1700000200">
                    <a id="cid:102"></a>
                    <img class="comment_useravatar" alt="bob" src="//a.furaffinity.net/bob.gif" />
                    <a class="c-usernameBlock__displayName"><span class="js-displayName">Bob</span></a>
                    <comment-user-text>Reply</comment-user-text>
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()

        val doc = Jsoup.parse(html, FurAffinityScraper.FA_BASE)
        val sub = FaDetailParsers.parseSubmissionDetail(doc, "12345")
        assertEquals("Starlit Ridge", sub.title)
        assertEquals("Galvin", sub.author)
        assertEquals("galvin", sub.authorUsername)
        assertTrue(sub.isFavorited)
        assertEquals("https://www.furaffinity.net/fav/12345/?key=abc", sub.favUrl)
        assertEquals(12345, sub.views)
        assertEquals(678, sub.favorites)
        assertEquals(listOf("wolf", "night"), sub.tags)
        assertEquals("png", sub.fileExt)
        assertEquals(1234, sub.galleryTotal)
        assertEquals("12346", sub.newerPostId)
        assertEquals("12344", sub.olderPostId)
        assertFalse(sub.description.contains("strip me"))
        assertTrue(sub.description.contains("https://www.furaffinity.net/user/friend/"))
        assertEquals(2, sub.commentList.size)
        assertEquals(0, sub.commentList[0].indentation)
        assertEquals(6, sub.commentList[1].indentation)
    }

    @Test
    fun `parseUserProfile preserves bio line breaks, stats, and owner avatar isolation`() {
        val html = """
            <html><body>
              <userpage-nav-header>
                <a class="c-usernameBlock__displayName">~LunaFox</a>
                <userpage-nav-avatar>
                  <a href="/user/lunafox/"><img src="//a.furaffinity.net/1700000000/lunafox.gif" /></a>
                </userpage-nav-avatar>
                <userpage-nav-interface-buttons>
                  <a class="button" href="/unwatch/lunafox/?key=xyz">-Watch</a>
                  <a href="/newpm/lunafox/">Note</a>
                </userpage-nav-interface-buttons>
              </userpage-nav-header>
              <span class="user-title">Illustrator | <span class="popup_date" title="5 years ago"></span></span>
              <div class="userpage-profile">Line one<br>Line two<br><br><br>Line three</div>
              <section>
                <h2>Stats</h2>
                Views: 98,765 Submissions: 321 Favs: 4,321 Comments Earned: 654 Journals: 12
              </section>
              <a href="/watchlist/to/lunafox/">View List (Watched by 2,944)</a>
              <a href="/watchlist/by/lunafox/">View List (Watching 180)</a>
            </body></html>
        """.trimIndent()

        val doc = Jsoup.parse(html, FurAffinityScraper.FA_BASE)
        val profile = FaDetailParsers.parseUserProfile(doc, "lunafox", "lunafox")
        assertEquals("LunaFox", profile.displayName)
        assertTrue(profile.isWatching)
        assertEquals("https://a.furaffinity.net/1700000000/lunafox.gif", profile.avatarUrl)
        assertEquals("Illustrator", profile.userTitle)
        assertEquals("5 years ago", profile.registeredText)
        assertEquals("Line one\nLine two\n\nLine three", profile.profileText)
        assertEquals(98765, profile.views)
        assertEquals(321, profile.galleryCount)
        assertEquals(4321, profile.favoritesCount)
        assertEquals(654, profile.commentsCount)
        assertEquals(12, profile.journalsCount)
        assertEquals(2944, profile.watchersCount)
        assertEquals(180, profile.watchingCount)
    }

    @Test
    fun `parseGalleryFolders respects h4 groups and default-group reset`() {
        val html = """
            <div class="folder-list">
              <div class="user-folders">
                <div><h4>Gallery Folders</h4></div>
                <div><h4>Commissions</h4></div>
                <ul>
                  <li><a href="/gallery/artist/folder/10/portraits/" title="14 submissions">Portraits</a></li>
                </ul>
                <ul class="default-group">
                  <li><a href="/gallery/artist/folder/11/misc/" title="3 submissions">Misc</a></li>
                </ul>
              </div>
            </div>
        """.trimIndent()

        val folders = FaHtmlParsers.parseGalleryFolders(Jsoup.parse(html, FurAffinityScraper.FA_BASE))
        assertEquals(2, folders.size)
        assertEquals("Commissions", folders[0].group)
        assertEquals(14, folders[0].count)
        assertEquals("", folders[1].group)
        assertEquals(3, folders[1].count)
    }

    @Test
    fun `parseWatchlistPage skips placeholders, deduplicates users, and detects disabled next`() {
        val html = """
            <div>
              <div class="watch-list-items flex-hidden-item-watches"></div>
              <div class="watch-list-items"><a href="/user/alpha/"><span class="c-usernameBlockSimple__displayName">Alpha</span></a></div>
              <div class="watch-list-items"><a href="/user/Alpha/"><span class="c-usernameBlockSimple__displayName">Alpha Dup</span></a></div>
              <div class="watch-list-items"><a href="/user/beta/"><span class="c-usernameBlockSimple__displayName">Beta</span></a></div>
              <div class="section-footer"><div class="floatright"><form><button type="submit" disabled>Next 200</button></form></div></div>
            </div>
        """.trimIndent()

        val (users, hasNext) = FaHtmlParsers.parseWatchlistPage(Jsoup.parse(html, FurAffinityScraper.FA_BASE), "by")
        assertEquals(2, users.size)
        assertEquals(listOf("alpha", "beta"), users.map { it.username })
        assertFalse(hasNext)
    }

    @Test
    fun `modern live FA DOM selectors match gallery-browse, submission-tags excluding add-tag, rating badge, and href cid`() {
        val browseHtml = """
            <section id="gallery-browse" class="gallery s-200">
              <figure id="sid-67398942" class="r-general t-image u-spaceowl">
                <b><u><a href="/view/67398942/">
                  <img src="//t.furaffinity.net/67398942@300-1797766916.jpg" data-width="236.848" data-height="200" />
                </a></u></b>
                <figcaption>
                  <p><a href="/view/67398942/">[PHM] Adrian</a></p>
                  <p><a href="/user/spaceowl/">Terrestrialien</a></p>
                </figcaption>
              </figure>
            </section>
        """.trimIndent()
        val browseItems = FaHtmlParsers.parseSearchResults(Jsoup.parse(browseHtml, FurAffinityScraper.FA_BASE))
        assertEquals(1, browseItems.size)
        assertEquals("67398942", browseItems[0].id)
        assertEquals("Terrestrialien", browseItems[0].author)

        val detailHtml = """
            <html>
              <head><meta property="og:title" content="[PHM] Adrian by Terrestrialien" /></head>
              <body>
                <div id="pageid-submission">
                  <a href="/user/spaceowl/"><span class="c-usernameBlockSimple__displayName">Terrestrialien</span></a>
                  <img id="submissionImg" data-fullview-src="//d.furaffinity.net/art/spaceowl/1797766916/1797766916.spaceowl_adrian.png" />
                  <div class="submission-page-stats">
                    <div title="Views">512</div>
                    <div title="Favorites">48</div>
                    <div title="Comments">1</div>
                    <div class="c-contentRating--general">General</div>
                  </div>
                  <div class="submission-tags">
                    <span class="tags">
                      <a class="tag-block add-tag" href="#">+</a>
                      <a href="/search/@keywords%20scifi">scifi</a>
                      <a class="tag-block add-tag" href="#">+</a>
                      <a href="/search/@keywords%20alien">alien</a>
                    </span>
                  </div>
                  <div class="comment_container" style="width:97%" data-timestamp="1797767000">
                    <a href="#cid:194883855">#</a>
                    <img class="comment_useravatar" alt="reader" src="//a.furaffinity.net/reader.gif" />
                    <comment-user-text>Awesome work!</comment-user-text>
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()
        val detail = FaDetailParsers.parseSubmissionDetail(Jsoup.parse(detailHtml, FurAffinityScraper.FA_BASE), "67398942")
        assertEquals("General", detail.rating)
        assertEquals(512, detail.views)
        assertEquals(48, detail.favorites)
        assertEquals(listOf("scifi", "alien"), detail.tags)
        assertEquals(1, detail.commentList.size)
        assertEquals("194883855", detail.commentList[0].id)
        assertEquals(3, detail.commentList[0].indentation)
    }
}
