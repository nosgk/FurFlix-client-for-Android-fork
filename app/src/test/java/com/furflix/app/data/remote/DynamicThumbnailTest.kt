package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicThumbnailTest {

    private val url = "https://t.furaffinity.net/66586891@300-1791160058.jpg"

    @Test
    fun `upgrades to the smallest tier covering the display box`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@600-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(500f, 416f)
        )
    }

    @Test
    fun `picks a mid tier for a mid-sized box`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@400-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(350f, 100f)
        )
    }

    @Test
    fun `keeps the tier already in the url when it covers the box`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@300-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(280f, 280f)
        )
    }

    @Test
    fun `caps at the largest tier for oversized boxes`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@600-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(2000f, 3000f)
        )
    }

    @Test
    fun `returns the input untouched when the tier pattern does not match`() {
        val odd = "https://a.furaffinity.net/someuser.gif"
        assertEquals(odd, DynamicThumbnail(odd).bestThumbnailUrl(500f, 500f))
    }

    @Test
    fun `forced tier overrides the negotiated one`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@300-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(500f, 416f, 300)
        )
        assertEquals(
            "https://t.furaffinity.net/66586891@600-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(120f, 90f, 600)
        )
    }

    @Test
    fun `every advertised tier is honored`() {
        for (tier in DynamicThumbnail.TIERS) {
            val expected = "https://t.furaffinity.net/66586891@$tier-1791160058.jpg"
            assertEquals(expected, DynamicThumbnail(url).bestThumbnailUrl(2000f, 2000f, tier))
        }
    }

    @Test
    fun `unknown tier values fall back to auto`() {
        assertEquals(
            "https://t.furaffinity.net/66586891@300-1791160058.jpg",
            DynamicThumbnail(url).bestThumbnailUrl(280f, 280f, 999)
        )
    }

    @Test
    fun `non tier urls are untouched under every tier`() {
        val odd = "https://a.furaffinity.net/someuser.gif"
        assertEquals(odd, DynamicThumbnail(odd).bestThumbnailUrl(500f, 500f, 600))
        assertEquals(odd, DynamicThumbnail(odd).bestThumbnailUrl(500f, 500f, 200))
    }

    @Test
    fun `fallbackUrls puts requested then native then prioritizes 200`() {
        val requested = "https://t.furaffinity.net/66586891@600-1791160058.jpg#retry=1"
        val native = "https://t.furaffinity.net/66586891@300-1791160058.jpg"
        assertEquals(
            listOf(
                "https://t.furaffinity.net/66586891@600-1791160058.jpg",
                "https://t.furaffinity.net/66586891@300-1791160058.jpg",
                "https://t.furaffinity.net/66586891@200-1791160058.jpg",
                "https://t.furaffinity.net/66586891@400-1791160058.jpg",
            ),
            DynamicThumbnail.fallbackUrls(requested, native)
        )
    }

    @Test
    fun `fallbackUrls deduplicates identical requested and native tiers`() {
        val requested = "https://t.furaffinity.net/66586891@200-1791160058.jpg"
        assertEquals(
            listOf(
                "https://t.furaffinity.net/66586891@200-1791160058.jpg",
                "https://t.furaffinity.net/66586891@300-1791160058.jpg",
                "https://t.furaffinity.net/66586891@400-1791160058.jpg",
                "https://t.furaffinity.net/66586891@600-1791160058.jpg",
            ),
            DynamicThumbnail.fallbackUrls(requested, requested)
        )
    }

    @Test
    fun `fallbackUrls returns clean url unchanged when pattern is non tiered`() {
        val odd = "https://a.furaffinity.net/someuser.gif#retry=2"
        assertEquals(
            listOf("https://a.furaffinity.net/someuser.gif"),
            DynamicThumbnail.fallbackUrls(odd)
        )
    }
}
