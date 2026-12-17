package com.furflix.app.data.remote

import com.furflix.app.data.local.ThumbnailRetryPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 图片网络层重试必须与缩略图统一策略同节奏（2026-11-30 反馈："缩略图重试没有
 * 被完全接入"——日志里还只看到旧版 300ms 单次重试）。
 */
class RetryInterceptorBackoffTest {

    @Test
    fun `default schedule stays 300 600 1200 with clamp`() {
        val interceptor = RetryInterceptor(jitterMs = { 0L })
        assertEquals(300L, interceptor.backoffFor(0))
        assertEquals(600L, interceptor.backoffFor(1))
        assertEquals(1_200L, interceptor.backoffFor(2))
        assertEquals("越界收敛到最后一档", 1_200L, interceptor.backoffFor(5))
    }

    @Test
    fun `thumbnail schedule mirrors the shared retry policy`() {
        val interceptor = RetryInterceptor(
            maxRetries = 1,
            backoffScheduleMs = ThumbnailRetryPolicy.AUTO_RETRY_DELAYS_MS,
            jitterMs = { 0L }
        )
        assertEquals(1_500L, interceptor.backoffFor(0))
        assertEquals(3_500L, interceptor.backoffFor(1))
        assertEquals(6_000L, interceptor.backoffFor(2))
        assertEquals(6_000L, interceptor.backoffFor(9))
    }

    @Test
    fun `jitter is added on top of the scheduled delay`() {
        val interceptor = RetryInterceptor(
            backoffScheduleMs = longArrayOf(1_000L),
            jitterMs = { 250L }
        )
        assertEquals(1_250L, interceptor.backoffFor(0))
    }

    @Test
    fun `retryDelayMs honors bounded Retry-After seconds`() {
        val defaultInterceptor = RetryInterceptor(jitterMs = { 0L })
        assertEquals(3_000L, defaultInterceptor.retryDelayMs(0, "3"))
        assertEquals(300L, defaultInterceptor.retryDelayMs(0, "10"))
        assertEquals(300L, defaultInterceptor.retryDelayMs(0, "0"))
        assertEquals(300L, defaultInterceptor.retryDelayMs(0, "not-a-number"))
        assertEquals(300L, defaultInterceptor.retryDelayMs(0, null))

        val slowerInterceptor = RetryInterceptor(
            backoffScheduleMs = longArrayOf(1_500L),
            jitterMs = { 0L }
        )
        assertEquals(1_500L, slowerInterceptor.retryDelayMs(0, "1"))
        assertEquals(5_000L, slowerInterceptor.retryDelayMs(0, "5"))
    }
}
