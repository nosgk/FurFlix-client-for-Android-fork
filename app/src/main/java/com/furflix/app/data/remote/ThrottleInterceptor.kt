package com.furflix.app.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * OkHttp 侧的节流落点：把 [ScrapeThrottle] 的 AIMD 窗口 + 优先级调度 + 均匀节律
 * 套到**每一次**出站调用上（含登录、翻页、二进制、媒体、下载）。
 *
 * 优先级读取规则：
 *  - 优先读 OkHttp `request.tag(ScrapeThrottle.Priority::class.java)`；
 *  - 默认 [ScrapeThrottle.Priority.FOREGROUND]（用户可见交互请求）；
 *  - 后台预热/预填请求（如 `CardStatsPrefetcher`、`GalleryThumbnailPreheater`、后页预加载）
 *    标记为 [ScrapeThrottle.Priority.BACKGROUND]，在前台点击到来时自动让出并发与带宽。
 *
 * 取消感知：在等待惩罚窗/窗口/节律期间即时检查 `chain.call().isCanceled()`，切页或取消
 * 立即释放工作线程，不占并发名额也不记入失败惩罚。
 */
class ThrottleInterceptor(
    private val lane: ScrapeThrottle.Lane = ScrapeThrottle.Lane.DOCUMENT,
    private val faHostOnly: Boolean = true
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (faHostOnly && !FaMediaClient.isFaHost(request.url.host)) {
            return chain.proceed(request)
        }
        val call = chain.call()
        if (call.isCanceled() || Thread.currentThread().isInterrupted) {
            throw IOException("Canceled")
        }
        val priority = request.tag(ScrapeThrottle.Priority::class.java)
            ?: ScrapeThrottle.Priority.FOREGROUND

        return runBlocking {
            ScrapeThrottle.acquire(
                lane = lane,
                priority = priority,
                isCanceled = { call.isCanceled() }
            )
            val started = System.currentTimeMillis()
            val response: Response
            try {
                response = chain.proceed(request)
            } catch (e: IOException) {
                if (call.isCanceled() || e.message?.contains("Canceled", ignoreCase = true) == true) {
                    ScrapeThrottle.onCanceled(lane)
                } else {
                    ScrapeThrottle.onFailure(lane)
                }
                throw e
            } catch (e: Throwable) {
                ScrapeThrottle.onFailure(lane)
                throw e
            }
            val rtt = System.currentTimeMillis() - started
            val mitigated = response.header("Cf-Mitigated")?.lowercase()
            when {
                mitigated == "block" -> ScrapeThrottle.onThrottled(lane, hardBlock = true)
                mitigated == "challenge" -> ScrapeThrottle.onThrottled(lane, hardBlock = false)
                response.code == 429 -> ScrapeThrottle.onThrottled(lane, hardBlock = false)
                response.code == 513 -> ScrapeThrottle.onThrottled(lane, hardBlock = true)
                // FA 应用层限流错误页（503，无 Retry-After）：立即收缩窗口进惩罚窗
                response.code == 503 -> {
                    val isFaError = runCatching { response.peekBody(2_048).string() }
                        .getOrDefault("")
                        .contains("Error 503", ignoreCase = true)
                    if (isFaError) ScrapeThrottle.onThrottled(lane, hardBlock = false)
                    else ScrapeThrottle.onFailure(lane)
                }
                response.code >= 500 -> ScrapeThrottle.onFailure(lane)
                else -> ScrapeThrottle.onSuccess(lane, rtt)
            }
            response
        }
    }
}
