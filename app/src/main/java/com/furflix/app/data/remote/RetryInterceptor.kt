package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * GET 请求自动重试：网络异常 / 5xx / 429 时按 300/600/1200ms 退避重试，
 * 最多额外重试 [maxRetries] 次。图片（Coil fetcher）与页面抓取共用。
 */
class RetryInterceptor(private val maxRetries: Int = 3) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        val attempts = if (request.method == "GET") maxRetries + 1 else 1

        var response: Response? = null
        var lastError: IOException? = null
        repeat(attempts) { attempt ->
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
                if (attempt < attempts - 1 && (candidate.code >= 500 || candidate.code == 429)) {
                    // 可重试状态：丢掉本次响应，退避后再来
                    val backoffMs = BACKOFF_MS shl attempt.coerceIn(0, 2)
                    AppLog.warning(
                        "HttpRetry",
                        "HTTP ${candidate.code} retry ${attempt + 1}/$maxRetries in ${backoffMs}ms: $url"
                    )
                    candidate.close()
                    Thread.sleep(backoffMs)
                    return@repeat
                }
                response = candidate
                return candidate
            } catch (e: IOException) {
                lastError = e
                if (attempt < attempts - 1) {
                    val backoffMs = BACKOFF_MS shl attempt.coerceIn(0, 2)
                    AppLog.warning(
                        "HttpRetry",
                        "IO ${e.javaClass.simpleName} retry ${attempt + 1}/$maxRetries in ${backoffMs}ms: $url (${e.message})"
                    )
                    Thread.sleep(backoffMs)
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

    private companion object {
        const val BACKOFF_MS = 300L
    }
}
