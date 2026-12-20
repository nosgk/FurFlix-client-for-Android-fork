package com.furflix.app.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自适应限速闸门的纯逻辑回归：AIMD 窗口、均匀节律、惩罚窗排队、异常归档、双车道隔离。
 * 用可控时钟隔离真实时间，验证确定性行为。
 */
class ScrapeThrottleTest {

    private class FakeClock(start: Long = 100_000L) : ScrapeThrottle.Clock {
        var now = start
        val sleeps = mutableListOf<Long>()

        override fun nowMs(): Long = now

        override suspend fun sleepMs(ms: Long) {
            sleeps += ms
            now += ms
        }
    }

    private val doc = ScrapeThrottle.Lane.DOCUMENT
    private val asset = ScrapeThrottle.Lane.ASSET

    @Test
    fun `success grows window up to lane max`() {
        ScrapeThrottle.resetForTest(FakeClock())
        ScrapeThrottle.setWindowForTest(doc, doc.initial)
        runBlocking { ScrapeThrottle.acquire(doc) }
        repeat(20) { ScrapeThrottle.onSuccess(doc, 120L) }
        assertEquals(doc.max, ScrapeThrottle.currentWindow(doc))
        assertTrue(ScrapeThrottle.stats(doc).ok >= 20L)
    }

    @Test
    fun `throttle halves window and floors at lane min`() {
        ScrapeThrottle.resetForTest(FakeClock())
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onThrottled(doc)
        assertEquals(doc.max / 2, ScrapeThrottle.currentWindow(doc))
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onThrottled(doc)
        // 6 -> 3；3 -> 1 被夹回下限 2
        assertEquals(doc.min, ScrapeThrottle.currentWindow(doc))
        repeat(4) {
            runBlocking { ScrapeThrottle.acquire(doc) }
            ScrapeThrottle.onThrottled(doc)
        }
        assertEquals("连续限流不得跌破车道下限", doc.min, ScrapeThrottle.currentWindow(doc))
    }

    @Test
    fun `hard block enters penalty window and acquire queues instead of dropping`() {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onThrottled(doc, hardBlock = true)
        val before = clock.now
        assertTrue(
            ScrapeThrottle.stats(doc).penaltyRemainingMs >= ScrapeThrottle.BLOCK_PENALTY_MS - 1_000L
        )
        runBlocking { ScrapeThrottle.acquire(doc) }
        assertTrue(
            "应在惩罚窗结束后才放行",
            clock.now - before >= ScrapeThrottle.BLOCK_PENALTY_MS - 1_000L
        )
        ScrapeThrottle.onSuccess(doc)
    }

    @Test
    fun `hard block shrinks both lanes`() {
        ScrapeThrottle.resetForTest(FakeClock())
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        ScrapeThrottle.setWindowForTest(asset, asset.max)
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onThrottled(doc, hardBlock = true)
        assertEquals(doc.max / 2, ScrapeThrottle.currentWindow(doc))
        assertEquals("硬封禁时资源车道必须同步退让", asset.max / 2, ScrapeThrottle.currentWindow(asset))
    }

    @Test
    fun `soft throttle only affects its own lane window`() {
        ScrapeThrottle.resetForTest(FakeClock())
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        ScrapeThrottle.setWindowForTest(asset, asset.max)
        runBlocking { ScrapeThrottle.acquire(asset) }
        ScrapeThrottle.onThrottled(asset, hardBlock = false)
        assertEquals(asset.max / 2, ScrapeThrottle.currentWindow(asset))
        assertEquals("软限流不应波及文档车道", doc.max, ScrapeThrottle.currentWindow(doc))
    }

    @Test
    fun `acquire spaces requests by lane interval plus jitter`() {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        runBlocking { ScrapeThrottle.acquire(doc) }
        val t1 = clock.now
        ScrapeThrottle.onSuccess(doc)
        runBlocking { ScrapeThrottle.acquire(doc) }
        val t2 = clock.now
        ScrapeThrottle.onSuccess(doc)
        val gap = t2 - t1
        val minGap = (doc.baseIntervalMs * (1 - doc.jitterRatio)).toLong() - 5
        val maxGap = (doc.baseIntervalMs * (1 + doc.jitterRatio)).toLong() + 50
        assertTrue("文档车道节律间隔应在抖动带内: $gap", gap in minGap..maxGap)
    }

    @Test
    fun `asset lane is strictly faster than document lane`() {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(asset, asset.max)
        runBlocking { ScrapeThrottle.acquire(asset) }
        val t1 = clock.now
        ScrapeThrottle.onSuccess(asset)
        runBlocking { ScrapeThrottle.acquire(asset) }
        val assetGap = clock.now - t1
        clock.now = 200_000L
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        runBlocking { ScrapeThrottle.acquire(doc) }
        val t3 = clock.now
        ScrapeThrottle.onSuccess(doc)
        runBlocking { ScrapeThrottle.acquire(doc) }
        val docGap = clock.now - t3
        assertTrue("资源车道($assetGap ms)必须显著快于文档车道($docGap ms)", assetGap < docGap)
    }

    @Test
    fun `withPermit rolls back in-flight on exceptions`() = runBlocking {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        var caught = false
        try {
            ScrapeThrottle.withPermit<Unit>(doc) {
                throw HttpStatusException(429, "https://www.furaffinity.net/")
            }
        } catch (_: HttpStatusException) {
            caught = true
        }
        assertTrue(caught)
        assertEquals("异常路径不得泄漏并发名额", 0, ScrapeThrottle.stats(doc).inFlight)
        assertTrue(ScrapeThrottle.stats(doc).throttled >= 1L)
    }

    @Test
    fun `blocked exception counts as hard throttle`() = runBlocking {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        runCatching {
            ScrapeThrottle.withPermit<Unit>(doc) {
                throw CloudflareBlockedException("https://www.furaffinity.net/", 429)
            }
        }
        assertEquals(0, ScrapeThrottle.stats(doc).inFlight)
        assertTrue(ScrapeThrottle.stats(doc).penaltyRemainingMs > 0L)
        assertTrue(ScrapeThrottle.currentWindow(doc) < doc.max)
    }

    @Test
    fun `challenge exception shrinks window without long penalty`() = runBlocking {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, doc.max)
        runCatching {
            ScrapeThrottle.withPermit<Unit>(doc) {
                throw CloudflareChallengeException("https://www.furaffinity.net/")
            }
        }
        assertEquals(0, ScrapeThrottle.stats(doc).inFlight)
        assertTrue(ScrapeThrottle.currentWindow(doc) < doc.max)
        // 软惩罚窗远短于硬封禁窗
        assertTrue(ScrapeThrottle.stats(doc).penaltyRemainingMs < ScrapeThrottle.BLOCK_PENALTY_MS)
    }

    @Test
    fun `growth is blocked during cooldown after shrink`() {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setWindowForTest(doc, 4)
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onThrottled(doc)
        val shrunk = ScrapeThrottle.currentWindow(doc)
        ScrapeThrottle.onSuccess(doc)
        assertEquals("冷却期内不得加窗", shrunk, ScrapeThrottle.currentWindow(doc))
        clock.now += ScrapeThrottle.GROWTH_COOLDOWN_MS + 10
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onSuccess(doc)
        assertTrue(ScrapeThrottle.currentWindow(doc) > shrunk)
    }

    @Test
    fun `ewma rtt tracks latency smoothly`() {
        ScrapeThrottle.resetForTest(FakeClock())
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onSuccess(doc, 200L)
        assertEquals(200L, ScrapeThrottle.stats(doc).ewmaRttMs)
        runBlocking { ScrapeThrottle.acquire(doc) }
        ScrapeThrottle.onSuccess(doc, 400L)
        // (200 * 3 + 400) / 4 = 250
        assertEquals(250L, ScrapeThrottle.stats(doc).ewmaRttMs)
    }

    @Test
    fun `canceled acquire aborts immediately without leaking in-flight permit`() = runBlocking {
        val clock = FakeClock()
        ScrapeThrottle.resetForTest(clock)
        ScrapeThrottle.setPenaltyForTest(clock.now + 10_000L)
        var checks = 0
        val error = runCatching {
            ScrapeThrottle.acquire(
                lane = doc,
                priority = ScrapeThrottle.Priority.FOREGROUND,
                isCanceled = { ++checks >= 2 }
            )
        }.exceptionOrNull()
        assertTrue("取消应立即抛 IOException: $error", error is java.io.IOException)
        assertEquals("取消不得泄漏并发名额", 0, ScrapeThrottle.stats(doc).inFlight)
    }

    @Test
    fun `withScrapePriority propagates priority through coroutine context`() = runBlocking {
        assertEquals(ScrapeThrottle.Priority.FOREGROUND, currentScrapePriority())
        val inside = withScrapePriority(ScrapeThrottle.Priority.BACKGROUND) {
            currentScrapePriority()
        }
        assertEquals(ScrapeThrottle.Priority.BACKGROUND, inside)
        assertEquals(ScrapeThrottle.Priority.FOREGROUND, currentScrapePriority())
    }
}
