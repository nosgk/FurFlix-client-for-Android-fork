package com.furflix.app.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * OkHttp 侧的节流落点：把 [ScrapeThrottle] 的 AIMD 窗口 + 均匀节律套到**每一次**
 * 出站调用上（含登录、翻页、二进制、媒体、下载），而不必在每个调用点手写
 * `withPermit`——少一处遗漏就是一个绕过限速的口子。
 *
 * 车道由客户端决定：
 *  - 文档抓取客户端传 [ScrapeThrottle.Lane.DOCUMENT]（拟人导航节律）；
 *  - 图片/媒体/下载客户端传 [ScrapeThrottle.Lane.ASSET]（浏览器并发拉资源的高吞吐车道）。
 *
 * 只对 FA 域生效：第三方主机（翻译 API、视频嵌入站点）有自己的配额模型，
 * 套用站内节律只会无谓拖慢。
 *
 * 归档按**响应状态**判定（不是按异常）：拦截器拿到的是正常 `Response`，
 * 429/5xx/CF 判决在这里就能读出并立刻收缩窗口，比等上层抛异常更早一步。
 * 作为 OkHttp 的 application interceptor，它在 [RetryInterceptor] 内层，
 * 每次重试都会重新取一次许可——「原地重试」不会绕过限速。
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
        // 拦截器运行在 OkHttp 自己的线程池：runBlocking 只阻塞该工作线程，
        // 不牵动主线程（FaMediaClient 的 CF 过盾已在用同一模式）。
        return runBlocking {
            ScrapeThrottle.acquire(lane)
            val started = System.currentTimeMillis()
            val response: Response
            try {
                response = chain.proceed(request)
            } catch (e: IOException) {
                ScrapeThrottle.onFailure(lane)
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
                // FA 应用层限流错误页（503，实测第 4/7 次连发命中，无 Retry-After）：
                // 视同限流信号立即收缩窗口进惩罚窗，而不是每 3 次才 shrink 的 onFailure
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
