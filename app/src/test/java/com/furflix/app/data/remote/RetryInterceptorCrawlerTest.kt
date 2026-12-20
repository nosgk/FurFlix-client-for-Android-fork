package com.furflix.app.data.remote

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12 实测驱动的两条新契约：
 *  1. `Retry-After` 同时接受 delta-seconds 与 HTTP-date（RFC 9110）；
 *  2. FA 应用层 503（正文 `Error 503 -- Fur Affinity`）不原地重试，
 *     避免 300ms 重撞把站点限流推向更深。
 */
class RetryInterceptorCrawlerTest {

    private fun statusResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_2)
            .code(code)
            .message(if (code == 503) "Service Unavailable" else "OK")
            .body(body.toResponseBody())
            .build()

    /**
     * 真 OkHttp 客户端 + 一个「假网络」拦截器：顺序执行，先 RetryInterceptor，
     * 再由 responder 按序吐出预置响应。最贴近真实拦截器链。
     */
    private fun callWith(
        responses: List<Pair<Int, String>>,
        retry: RetryInterceptor
    ): Pair<Response, Int> {
        val hitCount = intArrayOf(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(retry)
            .addInterceptor { chain ->
                val i = hitCount[0]
                hitCount[0]++
                val (code, body) = responses.getOrElse(i) { responses.last() }
                statusResponse(chain.request(), code, body)
            }
            .build()
        val resp = client.newCall(
            Request.Builder().url("https://www.furaffinity.net/browse/").build()
        ).execute()
        return resp to hitCount[0]
    }

    private fun httpDate(epochMs: Long): String =
        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(
            java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneOffset.UTC)
        )

    @Test
    fun `retry-after accepts http-date`() {
        val interceptor = RetryInterceptor(jitterMs = { 0L })
        val now = 1_700_000_000_000L
        val delay = interceptor.retryDelayMs(0, httpDate(now + 3_000L), nowMs = now)
        assertEquals(3_000L, delay)
    }

    @Test
    fun `retry-after far-future http-date falls back to default schedule`() {
        val interceptor = RetryInterceptor(jitterMs = { 0L })
        val now = 1_700_000_000_000L
        // 超过上限 -> 回落默认退避；调用方据 retryAfterDelayMs 的哨兵值跳过重试
        assertEquals(300L, interceptor.retryDelayMs(0, httpDate(now + 60_000L), nowMs = now))
    }

    @Test
    fun `retry-after negative or unparseable falls back to default`() {
        val interceptor = RetryInterceptor(jitterMs = { 0L })
        assertEquals(300L, interceptor.retryDelayMs(0, "-1"))
        assertEquals(300L, interceptor.retryDelayMs(0, "not-a-date"))
        assertEquals(300L, interceptor.retryDelayMs(0, null))
    }

    @Test
    fun `fa application 503 is returned without in-place retry`() {
        val body = "<?xml version=\"1.0\" encoding=\"UTF-8\" ?><!DOCTYPE html><html><head>" +
            "<title>Error 503 -- Fur Affinity [dot] net</title></head></html>"
        val (resp, hits) = callWith(
            listOf(503 to body, 200 to "<html>second</html>"),
            RetryInterceptor(maxRetries = 3, jitterMs = { 0L })
        )
        assertEquals("应用层 503 不得被原地重试", 1, hits)
        assertEquals(503, resp.code)
        resp.close()
    }

    @Test
    fun `generic edge 503 still retries`() {
        val (resp, hits) = callWith(
            listOf(503 to "<html>edge error</html>", 200 to "<html>recovered</html>"),
            RetryInterceptor(maxRetries = 1, jitterMs = { 0L })
        )
        assertEquals("普通边缘 5xx 仍走短退避重试", 2, hits)
        assertEquals(200, resp.code)
        resp.close()
    }

    @Test
    fun `bounded text rejects body over limit`() {
        val body = "x".repeat(100).toResponseBody()
        val error = runCatching { body.readBoundedText(50) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue("应抛 CrawlerBodyLimitException: $error", error is CrawlerBodyLimitException)
    }

    @Test
    fun `bounded text accepts body within limit and preserves content`() {
        val body = "hello".toResponseBody()
        assertEquals("hello", body.readBoundedText(50))
    }

    @Test
    fun `body limit exception is never retried`() {
        val hits = intArrayOf(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(RetryInterceptor(maxRetries = 3, jitterMs = { 0L }))
            .addInterceptor {
                hits[0]++
                throw CrawlerBodyLimitException(1024)
            }
            .build()
        val err = runCatching {
            client.newCall(Request.Builder().url("https://www.furaffinity.net/view/1/").build()).execute()
        }.exceptionOrNull()
        assertTrue("超限异常应原样抛出", err is CrawlerBodyLimitException)
        assertEquals("超限正文重试无意义，只允许 1 次尝试", 1, hits[0])
    }

    @Test
    fun `stale pooled stream reset performs immediate 0ms fast retry`() {
        val hits = intArrayOf(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(
                RetryInterceptor(
                    maxRetries = 2,
                    backoffScheduleMs = longArrayOf(2_000L),
                    jitterMs = { 0L }
                )
            )
            .addInterceptor { chain ->
                val attempt = hits[0]++
                if (attempt == 0) {
                    throw java.io.EOFException("unexpected end of stream on https://www.furaffinity.net/")
                }
                statusResponse(chain.request(), 200, "recovered")
            }
            .build()
        val started = System.currentTimeMillis()
        client.newCall(Request.Builder().url("https://www.furaffinity.net/browse/").build()).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            assertEquals(200, resp.code)
            assertEquals(2, hits[0])
            assertTrue("陈旧连接重置应走 0ms 快重而非等待 2000ms，实测=${elapsed}ms", elapsed < 1_000L)
        }
    }
}
