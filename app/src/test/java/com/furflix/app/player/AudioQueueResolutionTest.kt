package com.furflix.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioQueueResolutionTest {

    @Test
    fun `matches listing queue item with empty url by postId instead of falling back to index 0`() {
        val listingA = AudioTrack(postId = "100", title = "Song A", artist = "A", coverUrl = null, url = "")
        val listingB = AudioTrack(postId = "200", title = "Song B", artist = "B", coverUrl = null, url = "")
        val listingC = AudioTrack(postId = "300", title = "Song C", artist = "C", coverUrl = null, url = "")
        val detailB = AudioTrack(
            postId = "200",
            title = "Song B (Full)",
            artist = "Artist B",
            coverUrl = "https://t.furaffinity.net/200@600-1.jpg",
            url = "https://d.furaffinity.net/art/b/music/1/song_b.mp3",
            artistUsername = "artistb"
        )

        val (items, startIndex) = resolvePlaybackQueue(detailB, listOf(listingA, listingB, listingC))
        assertEquals(1, startIndex)
        assertEquals("200", items[startIndex].postId)
        assertEquals(detailB.url, items[startIndex].url)
        assertEquals(detailB.title, items[startIndex].title)
        assertEquals(detailB.coverUrl, items[startIndex].coverUrl)
        assertEquals(listOf("100", "200", "300"), items.map { it.postId })
    }

    @Test
    fun `prepends track at index 0 when absent from context queue`() {
        val listingA = AudioTrack(postId = "100", title = "Song A", artist = "A", coverUrl = null, url = "")
        val externalTrack = AudioTrack(
            postId = "999",
            title = "Detected by ext",
            artist = "Z",
            coverUrl = null,
            url = "https://d.furaffinity.net/art/z/music/1/z.mp3"
        )

        val (items, startIndex) = resolvePlaybackQueue(externalTrack, listOf(listingA))
        assertEquals(0, startIndex)
        assertEquals(listOf("999", "100"), items.map { it.postId })
        assertEquals(externalTrack.url, items[0].url)
    }

    @Test
    fun `deduplicates queue entries by postId and handles empty queue`() {
        val track = AudioTrack(postId = "200", title = "B", artist = "B", coverUrl = null, url = "https://example.com/b.mp3")
        val (single, singleIdx) = resolvePlaybackQueue(track, emptyList())
        assertEquals(0, singleIdx)
        assertEquals(1, single.size)

        val dupQueue = listOf(
            AudioTrack("100", "A", "A", null, ""),
            AudioTrack("100", "A dup", "A", null, ""),
            AudioTrack("200", "B", "B", null, "")
        )
        val (items, idx) = resolvePlaybackQueue(track, dupQueue)
        assertEquals(1, idx)
        assertEquals(listOf("100", "200"), items.map { it.postId })
    }

    @Test
    fun `isSameAudioTrack prefers non-empty postId over empty url`() {
        assertTrue(isSameAudioTrack("200", "https://d.furaffinity.net/b.mp3", "200", ""))
        assertFalse(isSameAudioTrack("200", "https://d.furaffinity.net/b.mp3", "100", "https://d.furaffinity.net/b.mp3"))
        assertTrue(isSameAudioTrack("", "https://d.furaffinity.net/b.mp3", "", "https://d.furaffinity.net/b.mp3"))
        assertFalse(isSameAudioTrack("", "", "", ""))
    }
}
