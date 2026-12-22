package com.furflix.app.data.local.db

import com.furflix.app.data.model.ActivitySessionEvent
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.ImpressionRecord
import com.furflix.app.data.model.RecommendationSeed
import com.furflix.app.data.model.RecommendationSignalSource
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactBinaryCodecTest {

    @Test
    fun `card stats round-trip preserves fields and shrinks size sharply vs JSON`() {
        val interner = CompactBinaryCodec.MemoryStringInterner()
        val sample = CardStats(
            views = 18420,
            favorites = 2310,
            comments = 148,
            favorited = true,
            title = "What A Birthday Boy Wants- | Part 24",
            author = "LizardLars",
            authorUsername = "lizardlars",
            thumbnailUrl = "https://t.furaffinity.net/67370075@600-1774837487.jpg",
            rating = "Adult",
            ratio = 0.725f,
            fileType = "Artwork",
            fileExt = "png",
            visited = true,
            fetchedAt = 1_774_837_487_000L
        )

        val encoded = CompactBinaryCodec.encodeCardStats(sample, interner)
        val decoded = CompactBinaryCodec.decodeCardStats(
            bytes = encoded,
            visited = sample.visited,
            favorited = sample.favorited,
            fetchedAt = sample.fetchedAt,
            interner = interner
        )

        assertEquals(sample.views, decoded.views)
        assertEquals(sample.favorites, decoded.favorites)
        assertEquals(sample.comments, decoded.comments)
        assertEquals(sample.favorited, decoded.favorited)
        assertEquals(sample.title, decoded.title)
        assertEquals(sample.author, decoded.author)
        assertEquals(sample.authorUsername, decoded.authorUsername)
        assertEquals(sample.thumbnailUrl, decoded.thumbnailUrl)
        assertEquals(sample.rating, decoded.rating)
        assertEquals(sample.ratio, decoded.ratio, 0.002f)
        assertEquals(sample.fileType, decoded.fileType)
        assertEquals(sample.fileExt, decoded.fileExt)
        assertEquals(sample.visited, decoded.visited)
        assertEquals(sample.fetchedAt, decoded.fetchedAt)

        // Compare bulk size across 100 repetitive artist/tag entries against JSON
        val json = Json { encodeDefaults = true }
        var totalJsonBytes = 0
        var totalBinBytes = 0
        repeat(100) { idx ->
            val item = sample.copy(
                title = "Foundations of Creation - Chapter ${idx + 1}",
                thumbnailUrl = "https://t.furaffinity.net/${67000000 + idx}@600-1774837487.jpg"
            )
            totalJsonBytes += json.encodeToString(item).toByteArray().size
            totalBinBytes += CompactBinaryCodec.encodeCardStats(item, interner).size
        }
        assertTrue(
            "Expected compact binary ($totalBinBytes B) to be less than 35% of JSON ($totalJsonBytes B)",
            totalBinBytes < totalJsonBytes * 0.35
        )
    }

    @Test
    fun `recommendation seed round-trip preserves tags, dwell, revisit, bounce, and engaged`() {
        val interner = CompactBinaryCodec.MemoryStringInterner()
        val seed = RecommendationSeed(
            source = RecommendationSignalSource.FAVORITED,
            tags = listOf("dragon", "wolf", "comic", "macro", "transformation", "fantasy", "armor"),
            artist = "fidchellvore",
            artistDisplay = "Fid",
            species = "Dragon",
            theme = "Fantasy",
            category = "Comic",
            title = "The Knot Tightens - Pg 7",
            submissionId = "67130181",
            interactedAtMs = 1_774_900_000_000L,
            dwellMs = 42_500L,
            revisitCount = 3,
            bounceCount = 1,
            engaged = true,
            fileType = "Artwork",
            rating = "Mature"
        )

        val encoded = CompactBinaryCodec.encodeSeed(seed, interner)
        val decoded = CompactBinaryCodec.decodeSeed(
            bytes = encoded,
            sourceOrd = seed.source.ordinal,
            submissionId = seed.submissionId,
            interactedAtMs = seed.interactedAtMs ?: 0L,
            interner = interner
        )

        assertEquals(seed.source, decoded.source)
        assertEquals(seed.tags.toSet(), decoded.tags.toSet())
        assertEquals(seed.artist, decoded.artist)
        assertEquals(seed.artistDisplay, decoded.artistDisplay)
        assertEquals(seed.species, decoded.species)
        assertEquals(seed.theme, decoded.theme)
        assertEquals(seed.category, decoded.category)
        assertEquals(seed.title, decoded.title)
        assertEquals(seed.submissionId, decoded.submissionId)
        assertEquals(seed.interactedAtMs, decoded.interactedAtMs)
        assertEquals(seed.dwellMs, decoded.dwellMs)
        assertEquals(seed.revisitCount, decoded.revisitCount)
        assertEquals(seed.bounceCount, decoded.bounceCount)
        assertEquals(seed.engaged, decoded.engaged)
        assertEquals(seed.fileType, decoded.fileType)
        assertEquals(seed.rating, decoded.rating)
    }

    @Test
    fun `impression, activity event, and CDN compact URL round-trip cleanly`() {
        val interner = CompactBinaryCodec.MemoryStringInterner()
        val imp = ImpressionRecord(
            submissionId = "57724812",
            tags = listOf("story", "dragon", "sci-fi"),
            artist = "neopuc",
            count = 4,
            lastSeenAtMs = 1_774_500_000_000L,
            clicked = true
        )
        val decodedImp = CompactBinaryCodec.decodeImpression(
            bytes = CompactBinaryCodec.encodeImpression(imp, interner),
            submissionId = imp.submissionId,
            count = imp.count,
            lastSeenAtMs = imp.lastSeenAtMs,
            clicked = imp.clicked,
            interner = interner
        )
        assertEquals(imp.submissionId, decodedImp.submissionId)
        assertEquals(imp.artist, decodedImp.artist)
        assertEquals(imp.tags.toSet(), decodedImp.tags.toSet())
        assertEquals(imp.count, decodedImp.count)
        assertEquals(imp.clicked, decodedImp.clicked)

        val event = ActivitySessionEvent(
            tsMs = 1_774_600_000_000L,
            dwellMs = 18_300L,
            source = RecommendationSignalSource.HISTORY,
            artist = "lizardlars",
            artistDisplay = "LizardLars",
            tags = listOf("comic", "birthday", "lizard"),
            species = "Lizard",
            rating = "Adult",
            submissionId = "67370075",
            title = "What A Birthday Boy Wants- | Part 24"
        )
        val decodedEvent = CompactBinaryCodec.decodeActivityEvent(
            bytes = CompactBinaryCodec.encodeActivityEvent(event, interner),
            tsMs = event.tsMs,
            dwellMs = event.dwellMs,
            sourceOrd = event.source.ordinal,
            submissionId = event.submissionId,
            interner = interner
        )
        assertEquals(event.artist, decodedEvent.artist)
        assertEquals(event.artistDisplay, decodedEvent.artistDisplay)
        assertEquals(event.species, decodedEvent.species)
        assertEquals(event.rating, decodedEvent.rating)
        assertEquals(event.title, decodedEvent.title)
        assertEquals(event.tags.toSet(), decodedEvent.tags.toSet())

        val heroUrl = "https://d.furaffinity.net/art/lizardlars/1774837487/1774837487.lizardlars_part24.png"
        val encodedUrl = CompactBinaryCodec.encodeCompactUrl(heroUrl)
        assertEquals(heroUrl, CompactBinaryCodec.decodeCompactUrl(encodedUrl))
        assertTrue("Expected dedup art URL (${encodedUrl.size}B) to be < 45% of raw (${heroUrl.length}B)", encodedUrl.size < heroUrl.length * 0.45)

        val thumbUrl = "https://t.furaffinity.net/67370075@600-1774837487.jpg"
        val encodedThumb = CompactBinaryCodec.encodeCompactUrl(thumbUrl)
        assertEquals(thumbUrl, CompactBinaryCodec.decodeCompactUrl(encodedThumb))
        assertTrue("Expected template thumb URL (${encodedThumb.size}B) to be <= 16B", encodedThumb.size <= 16)

        val avatarUrl = "https://a.furaffinity.net/lizardlars.gif"
        val encodedAvatar = CompactBinaryCodec.encodeCompactUrl(avatarUrl)
        assertEquals(avatarUrl, CompactBinaryCodec.decodeCompactUrl(encodedAvatar))
        assertTrue(encodedAvatar.size < avatarUrl.length / 2)
    }

    @Test
    fun `batch decoder and comic series cache round-trip cleanly with high compression`() {
        val interner = CompactBinaryCodec.MemoryStringInterner()
        val series = CompactBinaryCodec.CachedSeriesRecord(
            seriesTitle = "Foundations of Creation",
            isStorySeries = true,
            autoCorrectedCount = 2,
            matchedFolderName = "Foundations Story",
            pages = (1..20).map { idx ->
                CompactBinaryCodec.CachedSeriesPageRecord(
                    id = (60330600 + idx).toString(),
                    title = "Foundations of Creation - Chapter $idx",
                    author = "StoryAuthor",
                    authorUsername = "storyauthor",
                    thumbnailUrl = "https://t.furaffinity.net/${60330600 + idx}@400-1774837487.jpg",
                    fullImageUrl = "",
                    fileType = "Story",
                    fileExt = "txt",
                    rating = "General",
                    downloadUrl = "https://d.furaffinity.net/art/storyauthor/stories/1774837487.storyauthor_ch$idx.txt",
                    pageNumber = idx,
                    totalExpected = 20
                )
            }
        )
        val encoded = CompactBinaryCodec.encodeSeriesCache(series, interner)
        val decoded = CompactBinaryCodec.decodeSeriesCache(encoded, interner)
        assertEquals(series, decoded)
        assertTrue("Expected 20-chapter series cache (${encoded.size}B) to be < 1000B", encoded.size < 1000)

        // Verify BatchDecoder decodes multiple mixed rows cleanly
        val statsA = CardStats(views = 100, favorites = 10, title = "Wolf Commission Part 1", author = "artist1", authorUsername = "artist1", rating = "General", visited = true)
        val statsB = CardStats(views = 5000, favorites = 800, title = "Dragon Sketch Bonus", author = "Artist2", authorUsername = "artist2", thumbnailUrl = "https://t.furaffinity.net/60330661@600-1774837487.jpg", rating = "Adult", visited = true)
        val encA = CompactBinaryCodec.encodeCardStats(statsA, interner)
        val encB = CompactBinaryCodec.encodeCardStats(statsB, interner)
        CompactBinaryCodec.withBatchDecoder { decoder ->
            val decA = CompactBinaryCodec.decodeCardStats(encA, visited = true, favorited = false, fetchedAt = 0L, interner = interner, decoder = decoder)
            val decB = CompactBinaryCodec.decodeCardStats(encB, visited = true, favorited = false, fetchedAt = 0L, interner = interner, decoder = decoder)
            assertEquals(statsA.title, decA.title)
            assertEquals(statsA.authorUsername, decA.authorUsername)
            assertEquals(statsB.thumbnailUrl, decB.thumbnailUrl)
            assertEquals(statsB.rating, decB.rating)
        }
    }

    @Test
    fun `v3 user visit, known-id thumbnail, stories URL template, and integer keys work cleanly`() {
        val interner = CompactBinaryCodec.MemoryStringInterner()
        val postKey = CompactBinaryCodec.submissionIdToKey("62808216")
        assertEquals(62808216L, postKey)
        assertTrue(CompactBinaryCodec.stableNegativeKey("watch:fox") < 0L)
        assertTrue(CompactBinaryCodec.stablePositiveKey("author::series") >= 0L)

        // Same-ID thumbnail drops postId bytes completely
        val stats = CardStats(
            views = 999,
            favorites = 123,
            title = "Story Cover",
            author = "Sini",
            authorUsername = "xsini",
            thumbnailUrl = "https://t.furaffinity.net/62808216@600-1761777855.jpg",
            rating = "Adult",
            visited = true
        )
        val encWithKnownId = CompactBinaryCodec.encodeCardStats(stats, interner, knownSubmissionId = postKey)
        val decWithKnownId = CompactBinaryCodec.decodeCardStats(
            bytes = encWithKnownId,
            visited = true,
            favorited = false,
            fetchedAt = 0L,
            interner = interner,
            knownSubmissionId = postKey
        )
        assertEquals(stats.thumbnailUrl, decWithKnownId.thumbnailUrl)

        // UserVisit standard avatar shrinks into a tiny payload
        val visitBlob = CompactBinaryCodec.encodeUserVisit(
            usernameKey = "xsini",
            username = "xsini",
            displayName = "Sini",
            avatarUrl = "https://a.furaffinity.net/xsini.gif"
        )
        val decodedVisit = CompactBinaryCodec.decodeUserVisit(visitBlob, "xsini")
        assertEquals("xsini", decodedVisit.username)
        assertEquals("Sini", decodedVisit.displayName)
        assertEquals("https://a.furaffinity.net/xsini.gif", decodedVisit.avatarUrl)
        assertTrue("Expected compact user visit blob (${visitBlob.size}B) <= 12B", visitBlob.size <= 12)

        // FA stories download URL template round-trip
        val storyUrl = "https://d.furaffinity.net/download/art/xsini/stories/1761777855/1761777698.xsini_monster_hunter.pdf"
        val encStory = CompactBinaryCodec.encodeCompactUrl(storyUrl)
        assertEquals(storyUrl, CompactBinaryCodec.decodeCompactUrl(encStory))
        assertTrue("Expected story URL (${encStory.size}B) < 55% of raw (${storyUrl.length}B)", encStory.size < storyUrl.length * 0.55)
    }
}
