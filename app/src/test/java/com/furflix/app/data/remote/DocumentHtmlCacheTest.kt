package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内存文档缓存的纯逻辑回归：TTL、LRU 淘汰、按字符数限额、cookie 维度隔离、
 * URL 归一化（fragment 去除 / host 小写 / query 保留）。
 */
class DocumentHtmlCacheTest {

    private val t0 = 1_000_000L

    private fun cache(
        now: () -> Long,
        maxEntries: Int = 4,
        maxChars: Int = 1_000
    ) = DocumentHtmlCache(maxEntries, maxChars, now)

    @Test
    fun `hit within ttl and miss after expiry`() {
        var now = t0
        val c = cache({ now })
        c.put("k", "<html/>")
        assertEquals("<html/>", c.get("k", 1_000L))
        now += 1_001L
        assertNull("TTL 过期必须未命中", c.get("k", 1_000L))
        assertEquals(0, c.size)
    }

    @Test
    fun `ttl zero or negative is always treated as expired`() {
        val c = cache({ t0 })
        c.put("k", "x")
        assertNull(c.get("k", 0L))
        c.put("k", "x")
        assertNull(c.get("k", -5L))
    }

    @Test
    fun `lru evicts least recently used entry`() {
        val c = cache({ t0 }, maxEntries = 2)
        c.put("a", "1")
        c.put("b", "2")
        assertEquals("1", c.get("a", 10_000L)) // a 变为最近使用
        c.put("c", "3")
        assertNull("b 应被淘汰", c.get("b", 10_000L))
        assertNotNull(c.get("a", 10_000L))
        assertNotNull(c.get("c", 10_000L))
    }

    @Test
    fun `char budget evicts oldest entries`() {
        val c = cache({ t0 }, maxEntries = 100, maxChars = 10)
        c.put("a", "12345")
        c.put("b", "67890")
        c.put("c", "abcde") // 15 > 10 -> 淘汰 a
        assertNull(c.get("a", 10_000L))
        assertNotNull(c.get("b", 10_000L))
        assertNotNull(c.get("c", 10_000L))
        assertTrue(c.charCount <= 10L)
    }

    @Test
    fun `oversized single document is not stored`() {
        val c = cache({ t0 }, maxChars = 5)
        c.put("big", "123456")
        assertNull(c.get("big", 10_000L))
        assertEquals(0, c.size)
    }

    @Test
    fun `overwrite same key does not double count chars`() {
        val c = cache({ t0 }, maxChars = 10)
        c.put("k", "12345")
        c.put("k", "67890")
        assertEquals(5L, c.charCount)
        assertEquals("67890", c.get("k", 10_000L))
    }

    @Test
    fun `clear resets entries and char count`() {
        val c = cache({ t0 })
        c.put("a", "1")
        c.put("b", "2")
        c.clear()
        assertEquals(0, c.size)
        assertEquals(0L, c.charCount)
        assertNull(c.get("a", 10_000L))
    }

    @Test
    fun `key isolates different cookie contexts for same url`() {
        val url = "https://www.furaffinity.net/browse/"
        val loggedOut = DocumentHtmlCache.keyFor(url, "")
        val loggedIn = DocumentHtmlCache.keyFor(url, "a=1; b=2")
        val forcedNsfw = DocumentHtmlCache.keyFor(url, "a=1; b=2; rating_adult=1")
        assertTrue("不同会话必须分键", loggedOut != loggedIn)
        assertTrue(loggedIn != forcedNsfw)
        assertEquals("同 cookie 必须同键", loggedIn, DocumentHtmlCache.keyFor(url, "a=1; b=2"))
    }

    @Test
    fun `key normalization drops fragment and lowercases host but keeps query`() {
        val a = DocumentHtmlCache.keyFor("https://www.FurAffinity.net/browse/?page=2#top", "c=1")
        val b = DocumentHtmlCache.keyFor("https://www.furaffinity.net/browse/?page=2", "c=1")
        assertEquals(a, b)

        val page3 = DocumentHtmlCache.keyFor("https://www.furaffinity.net/browse/?page=3", "c=1")
        assertTrue("不同 query 不得同键", a != page3)
    }

    @Test
    fun `view pages get longer ttl than list pages`() {
        val viewTtl = DocumentHtmlCache.ttlMsFor("https://www.furaffinity.net/view/123/")
        val listTtl = DocumentHtmlCache.ttlMsFor("https://www.furaffinity.net/browse/?page=2")
        val rootTtl = DocumentHtmlCache.ttlMsFor("https://www.furaffinity.net/")
        assertTrue("详情页回访最频繁，TTL 应最长: $viewTtl", viewTtl > listTtl)
        assertTrue("列表页 TTL 应短于首页: $listTtl vs $rootTtl", listTtl < rootTtl)
        assertEquals(180_000L, viewTtl)
        assertEquals(25_000L, listTtl)
        assertEquals(30_000L, rootTtl)
    }
}
