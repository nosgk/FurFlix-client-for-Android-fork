package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicSeriesParserTest {

    @Test
    fun `sample 57724812 parses chapter title and description prev first next links`() {
        val html = """
            <div align="center">
              <a href="/view/57636544/">&lt;&lt;&lt; PREV</a> |
              <a href="/view/52490331/">FIRST</a> |
              <a href="/view/57810167/">NEXT &gt;&gt;&gt;</a>
            </div>
        """.trimIndent()
        val sub = Submission(
            id = "57724812",
            title = "Foundations of Creation - Chapter 18",
            author = "neopuc",
            authorUsername = "neopuc",
            description = html,
            fileType = "Story",
            folders = listOf(GalleryFolder(id = "123", name = "Foundations of Creation", href = "/gallery/neopuc/folder/123/Foundations-of-Creation/", count = 25))
        )

        val hint = ComicSeriesParser.detectSeriesHint(sub)
        assertNotNull(hint)
        assertEquals("Foundations of Creation", hint!!.displayTitle)
        assertEquals("57636544", hint.navLinks.prevId)
        assertEquals("52490331", hint.navLinks.firstId)
        assertEquals("57810167", hint.navLinks.nextId)
        assertEquals(18, hint.titleSeries?.chapter)
        assertTrue(hint.hasDescriptionLinks)
        assertFalse(hint.needsTitleSearch)
        assertEquals("Foundations of Creation", hint.matchingFolder?.name)
    }

    @Test
    fun `sample 67370075 with zero description links detects Part 24 and builds author title search query`() {
        val sub = Submission(
            id = "67370075",
            title = "What A Birthday Boy Wants- | Part 24",
            author = "lizardlars",
            authorUsername = "lizardlars",
            description = "Hope you enjoy this update! Commission info in bio.",
            folders = listOf(GalleryFolder(id = "456", name = "What A Birthday Boy Wants-", href = "/gallery/lizardlars/folder/456/What-A-Birthday-Boy-Wants/", count = 24))
        )

        val hint = ComicSeriesParser.detectSeriesHint(sub)
        assertNotNull(hint)
        assertEquals("What A Birthday Boy Wants", hint!!.displayTitle)
        assertEquals(24, hint.titleSeries?.part)
        assertFalse(hint.hasDescriptionLinks)
        assertTrue(hint.needsTitleSearch)
        assertEquals("What A Birthday Boy Wants-", hint.matchingFolder?.name)

        val query = ComicSeriesParser.buildAuthorTitleSearchQuery(sub.authorUsername, hint.displayTitle)
        assertEquals("@lower lizardlars What Birthday Boy Wants", query)
    }

    @Test
    fun `sample 67130181 parses Pg 7 and description nav links despite differing display name`() {
        val html = """
            <a href="/view/67097717/">&lt;&lt;&lt; PREV</a> |
            <a href="/view/66875608/">FIRST</a> |
            <a href="/view/67190902/">NEXT &gt;&gt;&gt;</a>
        """.trimIndent()
        val sub = Submission(
            id = "67130181",
            title = "The Knot Tightens - Pg 7",
            author = "Fid",
            authorUsername = "fidchellvore",
            description = html,
            folders = listOf(GalleryFolder(id = "789", name = "Worlds - The Tribalverse", href = "/gallery/fidchellvore/folder/789/Worlds-The-Tribalverse/", count = 40))
        )

        val hint = ComicSeriesParser.detectSeriesHint(sub)
        assertNotNull(hint)
        assertEquals("The Knot Tightens", hint!!.displayTitle)
        assertEquals(7, hint.titleSeries?.page)
        assertEquals("67097717", hint.navLinks.prevId)
        assertEquals("66875608", hint.navLinks.firstId)
        assertEquals("67190902", hint.navLinks.nextId)
    }

    @Test
    fun `parses fraction xx slash xx, partx, CJK numbering, cover and epilogue and sorts in reading order`() {
        val frac = ComicSeriesParser.parseTitleSeries("Midnight Delivery (3/12)")
        assertNotNull(frac)
        assertEquals("Midnight Delivery", frac!!.seriesTitle)
        assertEquals(3, frac.page)
        assertEquals(12, frac.totalExpected)

        val compactPart = ComicSeriesParser.parseTitleSeries("Starlight Cafe part4")
        assertNotNull(compactPart)
        assertEquals("Starlight Cafe", compactPart!!.seriesTitle)
        assertEquals(4, compactPart.part)

        val cjk = ComicSeriesParser.parseTitleSeries("龙族物语 第05话")
        assertNotNull(cjk)
        assertEquals("龙族物语", cjk!!.seriesTitle)
        assertEquals(5, cjk.chapter)

        // Standalone artwork with no numbering should NOT falsely trigger series detection
        assertNull(ComicSeriesParser.parseTitleSeries("Portrait Commission for Alex"))

        val unsorted = listOf(
            Submission(id = "500", title = "Moonlight Walk - Epilogue", authorUsername = "artist"),
            Submission(id = "300", title = "Moonlight Walk (3/5)", authorUsername = "artist"),
            Submission(id = "100", title = "Moonlight Walk - Cover", authorUsername = "artist"),
            Submission(id = "200", title = "Moonlight Walk (1/5)", authorUsername = "artist"),
            Submission(id = "250", title = "Moonlight Walk (2/5)", authorUsername = "artist")
        )
        val sorted = ComicSeriesParser.sortSeriesSubmissions(unsorted)
        assertEquals(listOf("100", "200", "250", "300", "500"), sorted.map { it.id })

        // Candidate matching filters out unrelated authors or unrelated series
        val key = ComicSeriesParser.normalizeSeriesKey("Moonlight Walk")
        assertTrue(ComicSeriesParser.matchesSeriesCandidate(unsorted[1], key, "artist"))
        assertFalse(ComicSeriesParser.matchesSeriesCandidate(unsorted[1], key, "other_artist"))
        assertFalse(
            ComicSeriesParser.matchesSeriesCandidate(
                Submission(id = "999", title = "Unrelated Art (3/5)", authorUsername = "artist"),
                key,
                "artist"
            )
        )
    }

    @Test
    fun `auto-corrects duplicate prev-next typo, self-link, swapped links, and supports full URLs and context labels`() {
        // Case A: Author accidentally pasted the previous post ID into BOTH Prev and Next (duplicate typo!)
        val dupHtml = """
            Prev: <a href="https://www.furaffinity.net/full/60330600/">here</a> |
            Next: <a href="/view/60330600/">here</a>
        """.trimIndent()
        val dupLinks = ComicSeriesParser.extractDescriptionNavLinks(dupHtml, currentPostId = "60330661")
        assertTrue(dupLinks.hadDuplicatePrevNext)
        assertTrue(dupLinks.needsLinkRecovery)
        assertEquals("60330600", dupLinks.prevId)
        assertNull(dupLinks.nextId)
        assertEquals(1, dupLinks.autoCorrectedCount)

        // Case B: Author pasted current post's own ID into Next (self-link)
        val selfHtml = """
            <a href="/view/60330600/">« Prev</a> | <a href="/view/60330661/">Next »</a>
        """.trimIndent()
        val selfLinks = ComicSeriesParser.extractDescriptionNavLinks(selfHtml, currentPostId = "60330661")
        assertTrue(selfLinks.hadSelfLink)
        assertTrue(selfLinks.needsLinkRecovery)
        assertEquals("60330600", selfLinks.prevId)
        assertNull(selfLinks.nextId)

        // Case C: Author swapped Prev and Next links (prev > current && next < current)
        val swappedHtml = """
            <a href="/view/60330700/">← Prev</a> | <a href="/view/60330610/">Next →</a>
        """.trimIndent()
        val swappedLinks = ComicSeriesParser.extractDescriptionNavLinks(swappedHtml, currentPostId = "60330661")
        assertTrue(swappedLinks.hadSwappedPrevNext)
        assertEquals("60330610", swappedLinks.prevId)
        assertEquals("60330700", swappedLinks.nextId)

        // Case D: "Last | First | Next" where Last means previous page
        val lastAsPrevHtml = """
            <a href="/view/60330610/">Last</a> | <a href="/view/60330500/">First</a> | <a href="/view/60330700/">Next</a>
        """.trimIndent()
        val lastAsPrev = ComicSeriesParser.extractDescriptionNavLinks(lastAsPrevHtml, currentPostId = "60330661")
        assertEquals("60330610", lastAsPrev.prevId)
        assertEquals("60330500", lastAsPrev.firstId)
        assertEquals("60330700", lastAsPrev.nextId)
        assertNull(lastAsPrev.lastId)
    }

    @Test
    fun `parses prefix numbering, Roman numerals, sub-pages, CJK upper-mid-lower, and Story series detection`() {
        val prefixFrac = ComicSeriesParser.parseTitleSeries("[2/8] Starlight Journey")
        assertNotNull(prefixFrac)
        assertEquals("Starlight Journey", prefixFrac!!.seriesTitle)
        assertEquals(2, prefixFrac.page)
        assertEquals(8, prefixFrac.totalExpected)

        val prefixCh = ComicSeriesParser.parseTitleSeries("Ch. 4 - Echoes of Winter")
        assertNotNull(prefixCh)
        assertEquals("Echoes of Winter", prefixCh!!.seriesTitle)
        assertEquals(4, prefixCh.chapter)

        val roman = ComicSeriesParser.parseTitleSeries("Northern Tales - Part IV")
        assertNotNull(roman)
        assertEquals("Northern Tales", roman!!.seriesTitle)
        assertEquals(4, roman.part)

        val subA = ComicSeriesParser.parseTitleSeries("Forest Walk - Pg 4")
        val subB = ComicSeriesParser.parseTitleSeries("Forest Walk - Pg 4.5")
        val subC = ComicSeriesParser.parseTitleSeries("Forest Walk - Pg 5")
        assertNotNull(subA)
        assertNotNull(subB)
        assertNotNull(subC)
        assertTrue(subA!! < subB!!)
        assertTrue(subB < subC!!)

        val cjkUpper = ComicSeriesParser.parseTitleSeries("冬夜奇谈（上）")
        val cjkLower = ComicSeriesParser.parseTitleSeries("冬夜奇谈（下）")
        assertEquals(1, cjkUpper?.part)
        assertEquals(3, cjkLower?.part)

        val storyPages = listOf(
            Submission(id = "1", title = "Chronicles Ch. 1", fileType = "Story", fileExt = "docx"),
            Submission(id = "2", title = "Chronicles Ch. 2", fileType = "Story", fileExt = "txt")
        )
        assertTrue(ComicSeriesParser.isStorySeries(storyPages))
        val artPages = listOf(
            Submission(id = "3", title = "Comic Pg 1", fileType = "Artwork", fileExt = "png", fullImageUrl = "https://d.furaffinity.net/art/a/1.png"),
            Submission(id = "4", title = "Comic Pg 2", fileType = "Artwork", fileExt = "png", fullImageUrl = "https://d.furaffinity.net/art/a/2.png")
        )
        assertFalse(ComicSeriesParser.isStorySeries(artPages))
    }

    @Test
    fun `sample 1 Another 12 Days of Gutsmas matches Day 7 and Day 8 without generic folder pollution or entity artifacts`() {
        val genericFolder = GalleryFolder(
            id = "99",
            name = "Bellies by Type - Sequences / Comics",
            href = "/gallery/jakeshepherd502/folder/99/Sequences-Comics/",
            count = 348
        )
        assertTrue(ComicSeriesParser.isGenericCategoryFolder(genericFolder.name))
        assertFalse(ComicSeriesParser.isGenericCategoryFolder("Foundations of Creation"))

        val day7 = Submission(
            id = "67397419",
            title = "&quot;Another\u00A012\u00A0Days\u00A0of\u00A0Gutsmas&quot;\u00A0-\u00A0Day\u00A07\u00A0[Christmas\u00A02026]",
            author = "Jake Shepherd",
            authorUsername = "jakeshepherd502",
            folders = listOf(genericFolder)
        )
        val day8 = Submission(
            id = "67407906",
            title = "\"Another 12 Days of Gutsmas\" - Day 8 [Christmas 2026]",
            author = "Jake Shepherd",
            authorUsername = "jakeshepherd502",
            folders = listOf(genericFolder)
        )
        val day0 = Submission(
            id = "67300000",
            title = "\"Another 12 Days of Gutsmas\" - Day 0 [Christmas 2026]",
            author = "Jake Shepherd",
            authorUsername = "jakeshepherd502"
        )
        val unrelatedOct = Submission(
            id = "54111111",
            title = "[Octummber 2023] Day 17: Rainy - &quot;Movie Night&quot;",
            author = "Jake Shepherd",
            authorUsername = "jakeshepherd502"
        )
        val unrelatedPumpkin = Submission(
            id = "54222222",
            title = "Pumpkin Poppers - normal alt",
            author = "Jake Shepherd",
            authorUsername = "jakeshepherd502"
        )

        val hint = ComicSeriesParser.detectSeriesHint(day7)
        assertNotNull(hint)
        assertEquals("Another 12 Days of Gutsmas", hint!!.displayTitle)
        assertEquals(7, hint.titleSeries?.page)
        assertNull("Generic category folder must NOT be selected as dedicated series folder", hint.matchingFolder)

        assertTrue(ComicSeriesParser.matchesSeriesCandidate(day8, hint.seriesKey, "jakeshepherd502"))
        assertTrue(ComicSeriesParser.matchesSeriesCandidate(day0, hint.seriesKey, "jakeshepherd502"))
        assertFalse(ComicSeriesParser.matchesSeriesCandidate(unrelatedOct, hint.seriesKey, "jakeshepherd502"))
        assertFalse(ComicSeriesParser.matchesSeriesCandidate(unrelatedPumpkin, hint.seriesKey, "jakeshepherd502"))

        val sorted = ComicSeriesParser.sortSeriesSubmissions(listOf(day8, day7, day0))
        assertEquals(listOf("67300000", "67397419", "67407906"), sorted.map { it.id })
    }

    @Test
    fun `sample 2 Belly of the Beast and Belly of the Beast 2 link and sort as a 2-part story series`() {
        val part1 = Submission(
            id = "58577355",
            title = "Belly of the Beast",
            author = "Vorse",
            authorUsername = "qazxswedcxswqaz3131",
            fileType = "Story",
            fileExt = "pdf",
            description = """Part 2 - <a href="https://www.furaffinity.net/view/60330661/">https://www.furaffinity.net/view/60330661/</a>"""
        )
        val part2 = Submission(
            id = "60330661",
            title = "Belly of the Beast 2",
            author = "Vorse",
            authorUsername = "qazxswedcxswqaz3131",
            fileType = "Story",
            fileExt = "pdf",
            description = "Part 1 - https://www.furaffinity.net/view/58577355/"
        )

        val hint1 = ComicSeriesParser.detectSeriesHint(part1)
        assertNotNull(hint1)
        assertTrue(hint1!!.isStory)
        assertTrue(hint1.hasDescriptionLinks)
        assertEquals(listOf("60330661"), hint1.navLinks.numberedLinks.map { it.postId })
        assertEquals(2, hint1.navLinks.numberedLinks.first().explicitNumber)

        val hint2 = ComicSeriesParser.detectSeriesHint(part2)
        assertNotNull(hint2)
        assertTrue(hint2!!.isStory)
        assertEquals("Belly of the Beast", hint2.displayTitle)
        assertEquals(2, hint2.titleSeries?.part)
        assertTrue(hint2.hasDescriptionLinks)
        assertEquals(listOf("58577355"), hint2.navLinks.numberedLinks.map { it.postId })
        assertEquals(1, hint2.navLinks.numberedLinks.first().explicitNumber)

        assertTrue(ComicSeriesParser.matchesSeriesCandidate(part1, hint2.seriesKey, "qazxswedcxswqaz3131"))
        val sorted = ComicSeriesParser.sortSeriesSubmissions(listOf(part2, part1))
        assertEquals(listOf("58577355", "60330661"), sorted.map { it.id })
    }
}
