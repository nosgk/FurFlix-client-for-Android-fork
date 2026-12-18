package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEmbedTest {

    @Test
    fun normalizesAndValidatesHttpUrlsOnly() {
        assertEquals(
            "https://drive.google.com/file/d/abc/preview",
            VideoEmbedHelper.normalizeUrl("https://drive.google.com/file/d/abc/preview")
        )
        assertEquals(
            "https://player.vimeo.com/video/12345",
            VideoEmbedHelper.normalizeUrl("//player.vimeo.com/video/12345")
        )
        assertEquals("", VideoEmbedHelper.normalizeUrl("javascript:alert(1)"))
        assertEquals("", VideoEmbedHelper.normalizeUrl("data:text/html,<script>alert(1)</script>"))
        assertEquals("", VideoEmbedHelper.normalizeUrl("file:///etc/passwd"))
        assertEquals("", VideoEmbedHelper.normalizeUrl("https://example.com/bad url"))
        assertEquals("", VideoEmbedHelper.normalizeUrl(""))
    }

    @Test
    fun infersSupportedPlatforms() {
        assertEquals(
            "Google Drive",
            VideoEmbedHelper.inferPlatform("https://drive.google.com/file/d/1y1lZ8Xu/preview")
        )
        assertEquals(
            "YouTube",
            VideoEmbedHelper.inferPlatform("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ")
        )
        assertEquals(
            "YouTube",
            VideoEmbedHelper.inferPlatform("", "https://youtu.be/dQw4w9WgXcQ")
        )
        assertEquals(
            "Vimeo",
            VideoEmbedHelper.inferPlatform("https://player.vimeo.com/video/987654")
        )
        assertEquals(
            "Backblaze",
            VideoEmbedHelper.inferPlatform("https://f002.backblazeb2.com/file/bucket/clip.mp4")
        )
        assertEquals("", VideoEmbedHelper.inferPlatform("https://unknown.example.org/embed"))
    }

    @Test
    fun detectsDirectVideoUrls() {
        assertTrue(VideoEmbedHelper.isDirectVideoUrl("https://f002.backblazeb2.com/file/bucket/clip.mp4?auth=1"))
        assertTrue(VideoEmbedHelper.isDirectVideoUrl("https://cdn.example.com/video.WEBM#t=10"))
        assertFalse(VideoEmbedHelper.isDirectVideoUrl("https://drive.google.com/file/d/1y1lZ8Xu/preview"))
        assertFalse(VideoEmbedHelper.isDirectVideoUrl("https://www.youtube.com/embed/xyz"))
    }

    @Test
    fun checksSameOrSubdomainAndEmbedPresence() {
        assertTrue(
            VideoEmbedHelper.isSameOrSubdomain(
                "https://drive.google.com/file/d/1/view",
                "https://drive.google.com/file/d/1/preview"
            )
        )
        assertFalse(
            VideoEmbedHelper.isSameOrSubdomain(
                "https://evil.example.com/",
                "https://drive.google.com/file/d/1/preview"
            )
        )
        assertTrue(VideoEmbedHelper.isVideoEmbed("https://drive.google.com/file/d/1/preview", "", "", ""))
        assertTrue(VideoEmbedHelper.isVideoEmbed("", "https://drive.google.com/file/d/1/view", "", ""))
        assertFalse(VideoEmbedHelper.isVideoEmbed("", "", "https://d.furaffinity.net/art/a.png", "https://d.furaffinity.net/art/a.png"))
    }
}
