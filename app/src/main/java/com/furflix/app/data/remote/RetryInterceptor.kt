package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * GET 请求自动重试：网络异常 / 5xx / 429 时按 300/600/1200ms 退避重试，
 * 最多额外重试 [maxRetries] 次。图片（Coil fetcher）与页面抓取共用。
 *
 * [backoffScheduleMs] 非空时用调用方给的梯度（如缩略图统一策略
 * [com.furflix.app.data.local.ThumbnailRetryPolicy] 的 1.5s/3.5s/6s），
 * 让"图片网络层重试"与"卡片/预热层的失败自动重试"用同一份节奏，而不是两套。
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

    /** 结合服务端 `Retry-After`（1..5s）计算实际退避时长，避免早于服务端要求重撞。 */
    internal fun retryDelayMs(attempt: Int, retryAfterHeader: String?): Long {
        val base = backoffFor(attempt)
        val retryAfterSec = retryAfterHeader?.trim()?.toLongOrNull() ?: return base
        if (retryAfterSec !in 1L..MAX_RETRY_AFTER_SEC) return base
        return maxOf(base, retryAfterSec * 1_000L)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val call = chain.call()
        val url = request.url.toString()
        val attempts = if (request.method == "GET") maxRetries + 1 else 1

        var response: Response? = null
        var lastError: IOException? = null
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
                val retryAfterHeader = candidate.header("Retry-After")
                val retryAfterSec = retryAfterHeader?.trim()?.toLongOrNull()
                val shouldRetryStatus = retry5xxAnd429 &&
                    (candidate.code >= 500 || candidate.code == 429) &&
                    candidate.code != 513 &&
                    (retryAfterSec == null || retryAfterSec <= MAX_RETRY_AFTER_SEC)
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
                if (isCallCanceled(call, e)) {
                    throw e
                }
                lastError = e
                if (attempt < attempts - 1) {
                    val backoffMs = backoffFor(attempt)
                    AppLog.warning(
                        "HttpRetry",
                        "IO ${e.javaClass.simpleName} retry ${attempt + 1}/$maxRetries in ${backoffMs}ms: $url (${e.message})"
                    )
                    sleepCancellable(call, backoffMs)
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

    private fun isCallCanceled(call: okhttp3.Call, error: IOException): Boolean {
        if (call.isCanceled() || Thread.currentThread().isInterrupted) return true
        val msg = error.message ?: return false
        return msg.contains("Canceled", ignoreCase = true)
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
    }
}
