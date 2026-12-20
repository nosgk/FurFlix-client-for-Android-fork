package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * GET 请求自动重试：网络异常 / 5xx / 429 时按 300/600/1200ms 退避重试，
 * 最多额外重试 [maxRetries] 次。图片（Coil fetcher）与页面抓取共用。
 *
 * [backoffScheduleMs] 非空时用调用方给的梯度（如缩略图统一策略
 * [com.furflix.app.data.local.ThumbnailRetryPolicy] 的 1.5s/3.5s/6s），
 * 让「图片网络层重试」与「卡片/预热层的失败自动重试」用同一份节奏，而不是两套。
 *
 * ## 503 的两种语义（2026-12 实测区分）
 *
 * 对 `www.furaffinity.net` 连发 8 次 `browse/` 实测：第 0–3 次 200，**第 4 次 503**，
 * 第 5–6 次 200，**第 7 次 503**。该 503 的正文是站点自己的错误页
 * `<?xml ... ?><!DOCTYPE html ... <title>Error 503 -- Fur Affinity [dot] net`，
 * 且**不带 `Retry-After`**。这是 FA 应用层的「你太快了」，不是边缘的临时抖动。
 *
 * 对这种响应原地 300ms 重试是错误的：
 *  - 服务端刚说了「慢点」，300ms 后重撞只会把惩罚期拉长；
 *  - 重试 3 次意味着一次页面请求实际打出 4 个请求，把限流推向更深。
 *
 * 因此识别到站点错误页的 503 时**不重试**，直接把响应交回上层：
 * [ThrottleInterceptor] 会立即收缩车道窗口并进惩罚窗，[ScrapeThrottle.withPermit]
 * 一侧再按 `HttpStatusException(503)` 归档，让下一次请求自然拉开间隔。
 * 真正的边缘 5xx（无站点错误页正文）仍走短退避。
 */
class RetryInterceptor(
    private val maxRetries: Int = 3,
    private val retry5xxAnd429: Boolean = true,
    private val backoffScheduleMs: LongArray? = null,
    private val jitterMs: () -> Long = { 0L }
) : Interceptor {

    /** 第 [attempt] 次重试前的等待：自定义梯度优先，越界收敛到最后一档。 */
    internal fun backoffFor(attempt: Int): Long {
        val schedule = backoffScheduleMs
        return if (schedule == null || schedule.size == 0) {
            BACKOFF_MS shl attempt.coerceIn(0, 2)
        } else {
            schedule[attempt.coerceIn(0, schedule.lastIndex)] + jitterMs()
        }
    }

    /**
     * 结合服务端 `Retry-After` 计算实际退避时长，避免早于服务端要求重撞。
     * 同时接受 delta-seconds 与 HTTP-date 两种写法（RFC 9110 允许任一）。
     */
    internal fun retryDelayMs(
        attempt: Int,
        retryAfterHeader: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val base = backoffFor(attempt)
        val serverDelay = retryAfterDelayMs(retryAfterHeader, nowMs) ?: return base
        if (serverDelay !in 1L..MAX_RETRY_AFTER_MS) return base
        return maxOf(base, serverDelay)
    }

    /**
     * `Retry-After` → 毫秒。
     *
     * 返回 `MAX_RETRY_AFTER_MS + 1` 表示「服务端要求等待超过我们的上限」，
     * 调用方据此跳过重试（等不起就不要重撞）。返回 null 表示该头不可解析，
     * 按默认梯度处理。
     */
    private fun retryAfterDelayMs(value: String?, nowMs: Long): Long? {
        val header = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        header.toLongOrNull()?.let { seconds ->
            if (seconds < 0L) return null
            if (seconds > MAX_RETRY_AFTER_SEC) return MAX_RETRY_AFTER_MS + 1L
            return seconds * 1_000L
        }
        val retryAtMs = runCatching {
            ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrNull() ?: return null
        val delta = retryAtMs - nowMs
        if (delta > MAX_RETRY_AFTER_MS) return MAX_RETRY_AFTER_MS + 1L
        return delta.coerceAtLeast(0L)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val call = chain.call()
        val url = request.url.toString()
        val attempts = if (request.method == "GET") maxRetries + 1 else 1

        var response: Response? = null
        var lastError: IOException? = null
        var fastRetriedStaleReset = false
        repeat(attempts) { attempt ->
            if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                response?.close()
                throw lastError ?: IOException("Canceled")
            }
            try {
                response?.close()
                response = null
                val candidate = chain.proceed(request)
                // CF 挑战/封禁页绝不原地退避重撞——由上层 CF 过盾/guard 接管，避免 3 次盲重试加剧限流
                val cfMitigated = candidate.header("Cf-Mitigated")?.lowercase()
                if (cfMitigated == "challenge" || cfMitigated == "block") {
                    AppLog.info(
                        "HttpRetry",
                        "Skipping HTTP retry due to Cf-Mitigated=$cfMitigated code=${candidate.code} url=$url"
                    )
                    response = candidate
                    return candidate
                }
                // 站点应用层 503（「Error 503 -- Fur Affinity」错误页）：不重试，交上层归档
                if (isFaApplicationThrottle(candidate)) {
                    AppLog.warning(
                        "HttpRetry",
                        "FA app-level 503 throttling, no in-place retry: $url"
                    )
                    response = candidate
                    return candidate
                }
                val retryAfterHeader = candidate.header("Retry-After")
                val retryAfterDelay = retryAfterDelayMs(retryAfterHeader, System.currentTimeMillis())
                val shouldRetryStatus = retry5xxAnd429 &&
                    (candidate.code >= 500 || candidate.code == 429) &&
                    candidate.code != 513 &&
                    (retryAfterDelay == null || retryAfterDelay <= MAX_RETRY_AFTER_MS)
                if (attempt < attempts - 1 && shouldRetryStatus) {
                    // 可重试状态：丢掉本次响应，退避后再来（513 与长 Retry-After 交由上层或降档处理）
                    val backoffMs = retryDelayMs(attempt, retryAfterHeader)
                    AppLog.warning(
                        "HttpRetry",
                        "HTTP ${candidate.code} retry ${attempt + 1}/$maxRetries in ${backoffMs}ms: $url"
                    )
                    candidate.close()
                    sleepCancellable(call, backoffMs)
                    return@repeat
                }
                response = candidate
                return candidate
            } catch (e: IOException) {
                if (isCallCanceled(call, e) || e is CrawlerBodyLimitException) {
                    throw e
                }
                lastError = e
                if (attempt < attempts - 1) {
                    val staleReset = !fastRetriedStaleReset && isStalePooledStreamError(e)
                    val backoffMs = if (staleReset) {
                        fastRetriedStaleReset = true
                        0L
                    } else {
                        backoffFor(attempt)
                    }
                    AppLog.warning(
                        "HttpRetry",
                        "IO ${e.javaClass.simpleName} retry ${attempt + 1}/$maxRetries in ${backoffMs}ms: $url (${e.message})"
                    )
                    if (backoffMs > 0L) {
                        sleepCancellable(call, backoffMs)
                    }
                } else {
                    AppLog.error(
                        "HttpRetry",
                        "GET exhausted after $attempts attempt(s): ${e.javaClass.simpleName} $url (${e.message})"
                    )
                }
            }
        }
        throw lastError ?: IOException("Retry exhausted")
    }

    /**
     * 是否 FA 自己的限流错误页。判据同时要求状态码 503 与正文标题特征，
     * 避免把边缘临时 5xx 也当成限流（那类值得短退避重试）。
     * `peekBody` 不消费原始响应体，对上层读取无影响。
     */
    private fun isFaApplicationThrottle(response: Response): Boolean {
        if (response.code != 503) return false
        if (response.header("Cf-Mitigated") != null) return false
        val snippet = runCatching { response.peekBody(2_048).string() }.getOrDefault("")
        return snippet.contains("Error 503", ignoreCase = true) &&
            snippet.contains("Fur Affinity", ignoreCase = true)
    }

    private fun isCallCanceled(call: okhttp3.Call, error: IOException): Boolean {
        if (call.isCanceled() || Thread.currentThread().isInterrupted) return true
        val msg = error.message ?: return false
        return msg.contains("Canceled", ignoreCase = true)
    }

    /**
     * 连接池陈旧连接引发的 HTTP/2 流重置或半关闭 EOF：首次允许 0ms 立即切新连接重发，
     * 省去无谓的 300ms 退避等待（单次调用最多快重一次，避免雪崩）。
     */
    private fun isStalePooledStreamError(error: IOException): Boolean {
        val name = error.javaClass.simpleName
        if (name == "StreamResetException" || name == "ConnectionShutdownException") {
            return true
        }
        val msg = error.message.orEmpty()
        return msg.contains("unexpected end of stream", ignoreCase = true) ||
            msg.contains("ERR_HTTP2_PING_FAILED", ignoreCase = true) ||
            msg.contains("ERR_QUIC_PROTOCOL_ERROR", ignoreCase = true)
    }

    private fun sleepCancellable(call: okhttp3.Call, totalMs: Long) {
        var remaining = totalMs
        while (remaining > 0L) {
            if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                throw IOException("Canceled")
            }
            val slice = remaining.coerceAtMost(50L)
            try {
                Thread.sleep(slice)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Canceled")
            }
            remaining -= slice
        }
    }

    private companion object {
        const val BACKOFF_MS = 300L
        const val MAX_RETRY_AFTER_SEC = 5L
        const val MAX_RETRY_AFTER_MS = MAX_RETRY_AFTER_SEC * 1_000L
    }
}
