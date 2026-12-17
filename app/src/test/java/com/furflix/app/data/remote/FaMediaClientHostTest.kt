package com.furflix.app.data.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class FaMediaClientHostTest {

    @Test
    fun `isFaHost accepts exact apex and subdomains and rejects lookalikes`() {
        assertTrue(FaMediaClient.isFaHost("furaffinity.net"))
        assertTrue(FaMediaClient.isFaHost("www.furaffinity.net"))
        assertTrue(FaMediaClient.isFaHost("D.FURAFFINITY.NET"))
        assertTrue(FaMediaClient.isFaHost("t.furaffinity.net"))
        assertTrue(FaMediaClient.isFaHost("facdn.net"))
        assertTrue(FaMediaClient.isFaHost("d.facdn.net"))
        assertTrue(FaMediaClient.isFaHost("  a.furaffinity.net  "))

        assertFalse(FaMediaClient.isFaHost("evilfuraffinity.net"))
        assertFalse(FaMediaClient.isFaHost("notfacdn.net"))
        assertFalse(FaMediaClient.isFaHost("furaffinity.net.evil.com"))
        assertFalse(FaMediaClient.isFaHost("example.com"))
        assertFalse(FaMediaClient.isFaHost(""))
        assertFalse(FaMediaClient.isFaHost("   "))
    }

    @Test
    fun `isSameSiteFaHost restricts cookies and navigation to furaffinity net`() {
        assertTrue(FaMediaClient.isSameSiteFaHost("furaffinity.net"))
        assertTrue(FaMediaClient.isSameSiteFaHost("www.furaffinity.net"))
        assertTrue(FaMediaClient.isSameSiteFaHost("T.FURAFFINITY.NET"))

        assertFalse(FaMediaClient.isSameSiteFaHost("facdn.net"))
        assertFalse(FaMediaClient.isSameSiteFaHost("d.facdn.net"))
        assertFalse(FaMediaClient.isSameSiteFaHost("evilfuraffinity.net"))
        assertFalse(FaMediaClient.isSameSiteFaHost(""))
    }

    @Test
    fun `readBoundedBytes enforces cap across single and multi-buffer reads`() {
        val small = byteArrayOf(1, 2, 3, 4)
        assertArrayEquals(small, FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(small), 4))
        assertArrayEquals(small, FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(small), 10))
        assertNull(FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(small), 3))
        assertArrayEquals(ByteArray(0), FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(ByteArray(0)), 10))
        assertArrayEquals(ByteArray(0), FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(small), 0))

        val multiChunk = ByteArray(20_000) { (it % 251).toByte() }
        assertArrayEquals(multiChunk, FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(multiChunk), 20_000))
        assertNull(FurAffinityScraper.readBoundedBytes(ByteArrayInputStream(multiChunk), 19_999))
    }
}
