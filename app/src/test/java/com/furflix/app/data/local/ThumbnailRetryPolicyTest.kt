package com.furflix.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缩略图失败重试节奏：前台单图加载与后台预热必须共用同一份档位，
 * 否则又会出现"列表里能自愈、预热结果却永久失败"的不一致。
 */
class ThumbnailRetryPolicyTest {

    @Test
    fun `retry delays follow 1_5s 3_5s 6s schedule`() {
        assertEquals(1_500L, ThumbnailRetryPolicy.delayForRetry(0))
        assertEquals(3_500L, ThumbnailRetryPolicy.delayForRetry(1))
        assertEquals(6_000L, ThumbnailRetryPolicy.delayForRetry(2))
    }

    @Test
    fun `retry index clamps instead of throwing`() {
        assertEquals(1_500L, ThumbnailRetryPolicy.delayForRetry(-3))
        assertEquals(6_000L, ThumbnailRetryPolicy.delayForRetry(99))
        assertEquals(3, ThumbnailRetryPolicy.maxAutoRetries)
    }

    @Test
    fun `total auto retry schedule stays within 25s budget`() {
        // 2026-11-30 约束：所有梯度重试的累计等待不得超过 25s
        val total = ThumbnailRetryPolicy.AUTO_RETRY_DELAYS_MS.sum()
        assertTrue("total=$total", total <= 25_000L)
    }

    @Test
    fun `jitter stays within 0 to 450ms`() {
        repeat(64) {
            val jitter = ThumbnailRetryPolicy.jitterMs()
            assertTrue("jitter=$jitter", jitter in 0L..450L)
        }
    }
}
