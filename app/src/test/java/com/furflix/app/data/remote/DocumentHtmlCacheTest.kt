package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `entry count eviction keeps char count accurate`() {
        val c = cache({ t0 }, maxEntries = 2, maxChars = 100)
        c.put("a", "aa")
        c.put("b", "bb")
        c.put("c", "cc")
        assertEquals(2, c.size)
        assertEquals(4L, c.charCount)
        assertNull("最久未用的 a 应被淘汰", c.get("a", 10_000L))
        assertNotNull(c.get("b", 10_000L))
        assertNotNull(c.get("c", 10_000L))
    }

    @Test
    fun `entry and char limits interact without inflating char count`() {
        val c = cache({ t0 }, maxEntries = 2, maxChars = 4)
        c.put("a", "aa")
        c.put("b", "bb")
        c.put("c", "cc")
        assertEquals("条数约束先淘汰 a，b/c 仍应保留", 2, c.size)
        assertEquals(4L, c.charCount)
        assertNotNull(c.get("b", 10_000L))
        assertNotNull(c.get("c", 10_000L))

        c.put("d", "dd")
        assertEquals(2, c.size)
        assertEquals(4L, c.charCount)
        assertNull(c.get("b", 10_000L))
        assertNotNull(c.get("c", 10_000L))
        assertNotNull(c.get("d", 10_000L))
    }

    @Test
    fun `removeUrl evicts only matching url across sessions`() {
        val url = "https://www.furaffinity.net/gallery/alice/"
        val other = "https://www.furaffinity.net/gallery/bob/"
        val c = cache({ t0 })
        c.put(DocumentHtmlCache.keyFor(url, "a=1"), "alice-1")
        c.put(DocumentHtmlCache.keyFor(url, "a=2"), "alice-2")
        c.put(DocumentHtmlCache.keyFor(other, "a=1"), "bob")
        assertEquals(17L, c.charCount)

        assertEquals(2, c.removeUrl(url))
        assertEquals(1, c.size)
        assertEquals(3L, c.charCount)
        assertFalse(c.contains(DocumentHtmlCache.keyFor(url, "a=1")))
        assertTrue(c.contains(DocumentHtmlCache.keyFor(other, "a=1")))
    }

    @Test
    fun `response no-store and no-cache disable caching while max-age shortens ttl`() {
        assertEquals(Cacheability.NO_STORE, DocumentHtmlCache.cacheDirective("no-store", null))
        assertEquals(Cacheability.NO_STORE, DocumentHtmlCache.cacheDirective("private, no-store", null))
        assertEquals(Cacheability.NO_STORE, DocumentHtmlCache.cacheDirective("max-age=60, no-store", null))
        assertEquals(Cacheability.NO_CACHE, DocumentHtmlCache.cacheDirective("no-cache", null))
        assertEquals(Cacheability.NO_CACHE, DocumentHtmlCache.cacheDirective("private, no-cache", null))
        assertEquals(Cacheability.NO_CACHE, DocumentHtmlCache.cacheDirective("max-age=0", null))
        assertEquals(Cacheability.NO_CACHE, DocumentHtmlCache.cacheDirective(null, "no-cache"))
        assertEquals(Cacheability.NO_CACHE, DocumentHtmlCache.cacheDirective("private, max-age=0", null))
        assertEquals(Cacheability.CACHEABLE_WITH_MAX_AGE, DocumentHtmlCache.cacheDirective("private, max-age=2", null))
        assertEquals(Cacheability.CACHEABLE, DocumentHtmlCache.cacheDirective("private", null))
        assertEquals(Cacheability.CACHEABLE, DocumentHtmlCache.cacheDirective(null, null))
        // Multi-line Cache-Control values are joined by the caller; the joined form must be honored.
        assertEquals(Cacheability.NO_STORE, DocumentHtmlCache.cacheDirective("no-store, private", null))
    }

    @Test
    fun `max-age shortens but never extends the page ttl`() {
        var now = t0
        val c = cache({ now })
        c.put("short", "x", maxAgeMs = 2_000L)
        now += 2_001L
        assertNull("max-age 先过期必须未命中", c.get("short", 100_000L))

        now = t0
        c.put("long", "y", maxAgeMs = 900_000L)
        now += 1_001L
        assertNull("页面 TTL 更短时以页面 TTL 为准", c.get("long", 1_000L))
    }

    @Test
    fun `put with zero max-age does not store anything`() {
        val c = cache({ t0 })
        c.put("k", "x", maxAgeMs = 0L)
        assertEquals(0, c.size)
        assertNull(c.get("k", 10_000L))
    }

    @Test
    fun `put with zero max-age evicts a previously stored entry for the same key`() {
        val c = cache({ t0 })
        c.put("k", "old")
        assertEquals(3L, c.charCount)
        c.put("k", "new", maxAgeMs = 0L)
        assertNull(c.get("k", 10_000L))
        assertEquals(0, c.size)
        assertEquals(0L, c.charCount)
    }

    @Test
    fun `allowsPrivateShortCache permits FA no-cache but rejects no-store and zero max-age`() {
        assertTrue(DocumentHtmlCache.allowsPrivateShortCache(Cacheability.CACHEABLE, null))
        assertTrue(DocumentHtmlCache.allowsPrivateShortCache(Cacheability.CACHEABLE_WITH_MAX_AGE, 30_000L))
        assertTrue(
            "FA 默认回 Cache-Control: no-cache（无 max-age=0）允许私有短窗内存缓存",
            DocumentHtmlCache.allowsPrivateShortCache(Cacheability.NO_CACHE, null)
        )
        assertFalse(DocumentHtmlCache.allowsPrivateShortCache(Cacheability.NO_STORE, null))
        assertFalse(DocumentHtmlCache.allowsPrivateShortCache(Cacheability.NO_CACHE, 0L))
    }
}
