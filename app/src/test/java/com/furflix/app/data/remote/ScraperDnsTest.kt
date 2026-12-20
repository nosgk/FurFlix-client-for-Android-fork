package com.furflix.app.data.remote

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ScraperDnsTest {

    private fun ip(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test
    fun `lookup caches result within ttl and refreshes after expiry`() {
        var now = 10_000L
        val calls = AtomicInteger(0)
        val firstAddr = listOf(ip(104, 26, 0, 1))
        val secondAddr = listOf(ip(104, 26, 0, 2))
        val dns = ScraperDns(
            delegate = Dns { _ ->
                if (calls.incrementAndGet() == 1) firstAddr else secondAddr
            },
            ttlMs = 60_000L,
            staleTtlMs = 600_000L,
            clock = { now }
        )

        assertEquals(firstAddr, dns.lookup("www.furaffinity.net"))
        now += 30_000L
        assertEquals(firstAddr, dns.lookup("WWW.FURAFFINITY.NET"))
        assertEquals("TTL 内只应查一次系统 DNS", 1, calls.get())
        assertEquals(1L, dns.stats().hits)

        now += 31_000L
        assertEquals(secondAddr, dns.lookup("www.furaffinity.net"))
        assertEquals("TTL 过期后应刷新", 2, calls.get())
    }

    @Test
    fun `lookup serves stale addresses on transient error within stale ttl`() {
        var now = 10_000L
        var shouldFail = false
        val addr = listOf(ip(172, 67, 1, 9))
        val dns = ScraperDns(
            delegate = Dns { host ->
                if (shouldFail) throw UnknownHostException("offline: $host")
                addr
            },
            ttlMs = 60_000L,
            staleTtlMs = 300_000L,
            clock = { now }
        )

        assertEquals(addr, dns.lookup("t.furaffinity.net"))
        now += 70_000L
        shouldFail = true

        assertEquals("短时断网应返回陈旧兜底地址", addr, dns.lookup("t.furaffinity.net"))
        assertEquals(1L, dns.stats().staleHits)

        now += 300_001L
        val err = runCatching { dns.lookup("t.furaffinity.net") }.exceptionOrNull()
        assertTrue("超过陈旧窗口后应如实抛 UnknownHostException", err is UnknownHostException)
    }

    @Test
    fun `concurrent lookups for same host coalesce into single delegate call`() {
        val delegateCalls = AtomicInteger(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val addr = listOf(ip(104, 26, 1, 7))
        val dns = ScraperDns(
            delegate = Dns { _ ->
                delegateCalls.incrementAndGet()
                entered.countDown()
                release.await(3, TimeUnit.SECONDS)
                addr
            },
            ttlMs = 60_000L
        )

        val pool = Executors.newFixedThreadPool(8)
        try {
            val startGate = CountDownLatch(1)
            val futures = (1..8).map {
                pool.submit<List<InetAddress>> {
                    startGate.await(2, TimeUnit.SECONDS)
                    dns.lookup("d.furaffinity.net")
                }
            }
            startGate.countDown()
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            Thread.sleep(40)
            release.countDown()

            val results = futures.map { it.get(3, TimeUnit.SECONDS) }
            results.forEach { assertEquals(addr, it) }
            assertEquals("8 路并发同域解析应折叠为 1 次系统查询", 1, delegateCalls.get())
            assertTrue("应产生并发折叠统计", dns.stats().coalesced >= 1L)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `invalidate forces fresh lookup`() {
        val calls = AtomicInteger(0)
        val dns = ScraperDns(
            delegate = Dns { _ -> listOf(ip(1, 1, 1, calls.incrementAndGet())) },
            ttlMs = 60_000L
        )
        dns.lookup("a.furaffinity.net")
        dns.invalidate()
        dns.lookup("a.furaffinity.net")
        assertEquals(2, calls.get())
    }

    @Test
    fun `httpengine protocol mapping and compression detection match wire tokens`() {
        assertEquals(Protocol.QUIC, HttpEngineTransport.mapProtocol("h3"))
        assertEquals(Protocol.QUIC, HttpEngineTransport.mapProtocol("h3-29"))
        assertEquals(Protocol.QUIC, HttpEngineTransport.mapProtocol("quic/1+spdy/3"))
        assertEquals(Protocol.HTTP_2, HttpEngineTransport.mapProtocol("h2"))
        assertEquals(Protocol.HTTP_1_0, HttpEngineTransport.mapProtocol("http/1.0"))
        assertEquals(Protocol.HTTP_1_1, HttpEngineTransport.mapProtocol("http/1.1"))
        assertEquals(Protocol.HTTP_1_1, HttpEngineTransport.mapProtocol(null))

        assertTrue(HttpEngineTransport.isCompressedEncoding("br"))
        assertTrue(HttpEngineTransport.isCompressedEncoding("gzip"))
        assertTrue(HttpEngineTransport.isCompressedEncoding("zstd"))
        assertTrue(HttpEngineTransport.isCompressedEncoding("deflate"))
        assertFalse(HttpEngineTransport.isCompressedEncoding("identity"))
        assertFalse(HttpEngineTransport.isCompressedEncoding(null))
    }

    @Test
    fun `httpengine eligibility gates non-https, explicit accept-encoding, and unsupported verbs`() {
        val httpsGet = Request.Builder().url("https://www.furaffinity.net/browse/").get().build()
        val httpsHead = Request.Builder().url("https://t.furaffinity.net/1@600-1.jpg").head().build()
        val httpsSmallPost = Request.Builder()
            .url("https://www.furaffinity.net/search/")
            .post("q=wolf".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        val httpPlain = Request.Builder().url("http://www.furaffinity.net/").get().build()
        val explicitEncoding = Request.Builder()
            .url("https://www.furaffinity.net/")
            .header("Accept-Encoding", "zstd")
            .get()
            .build()
        val deleteReq = Request.Builder().url("https://www.furaffinity.net/item").delete().build()

        assertTrue(HttpEngineTransport.isEligible(httpsGet))
        assertTrue(HttpEngineTransport.isEligible(httpsHead))
        assertTrue(HttpEngineTransport.isEligible(httpsSmallPost))
        assertFalse(HttpEngineTransport.isEligible(httpPlain))
        assertFalse(HttpEngineTransport.isEligible(explicitEncoding))
        assertFalse(HttpEngineTransport.isEligible(deleteReq))
    }
}
