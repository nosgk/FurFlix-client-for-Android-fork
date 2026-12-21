package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import com.furflix.app.data.log.LogHttpSummary
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * FA 媒体文件（音频/视频直链）取流专用客户端。
 *
 * 存在的理由：`d.furaffinity.net` 的原件直链对**无会话**请求返回 403——这与
 * [com.furflix.app.data.download.DownloadManager] 里 K-002 记的是同一条站点行为。
 * 因此任何"直接按 URL 拉媒体字节"的实现（ExoPlayer 默认数据源、裸 OkHttp GET）
 * 都会失败；必须带上与抓取/图片链路同源的会话头。
 *
 * 头的取法刻意放在拦截器里而非静态默认头：Cookie 会随登录与 CF 校验变化，
 * 静态快照会过期。且只对 FA 域生效，不把会话 cookie 泄漏给第三方主机
 * （转录链路也会用它取音频，而大模型请求走的是另一套不带站点头的客户端）。
 *
 * 此客户端**不挂** AppLifecycleTracker 前后台闸门：否则退到后台的音频续播会被
 * 阻塞（媒体播放本来就要求后台可继续取流）。
 */
object FaMediaClient {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val call = chain.call()
                val original = chain.request()
                if (!isFaHost(original.url.host)) return@addInterceptor chain.proceed(original)
                val startedAt = System.currentTimeMillis()
                val req = buildMediaRequest(original)
                val response = chain.proceed(req)
                val elapsedMs = System.currentTimeMillis() - startedAt
                val hdrs = LogHttpSummary.formatResponseHeaders(response)
                if (isCfChallengeResponse(response)) {
                    AppLog.warning(
                        "HttpMedia",
                        "CF challenge ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                    )
                    response.close()
                    if (call.isCanceled()) throw java.io.IOException("Canceled")
                    val passed = runBlocking {
                        CloudflareGate.acquireAndAwait(
                            url = "https://www.furaffinity.net/",
                            requestStartedAtMs = startedAt,
                            allowInteractive = false,
                            maxWaitMs = 25_000L,
                            isCanceled = { call.isCanceled() }
                        )
                    }
                    if (call.isCanceled()) throw java.io.IOException("Canceled")
                    if (passed) {
                        evictConnectionPool()
                        val retryStart = System.currentTimeMillis()
                        val retryResp = chain.proceed(buildMediaRequest(original))
                        val retryMs = System.currentTimeMillis() - retryStart
                        AppLog.info(
                            "HttpMedia",
                            "Media CF retry HTTP ${retryResp.code} (${retryMs}ms) ${original.url} headers=[${LogHttpSummary.formatResponseHeaders(retryResp)}]"
                        )
                        return@addInterceptor retryResp
                    }
                    AppLog.warning("HttpMedia", "Media silent CF verification did not pass: ${original.url}")
                } else if (!response.isSuccessful) {
                    AppLog.warning(
                        "HttpMedia",
                        "HTTP ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                    )
                } else {
                    AppLog.debug(
                        "HttpMedia",
                        "HTTP ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                    )
                }
                response
            }
            // 节流挂在最内层：CF 挑战等待（可能数十秒）不占资源车道的并发名额，
            // 而每次真实取流与 CF 后重试各取一次许可（重试不得绕过限速）
            .addInterceptor(ThrottleInterceptor(lane = ScrapeThrottle.Lane.ASSET))
            .also { ScraperTransport.install(it) }
            .build()
    }

    private fun buildMediaRequest(original: Request): Request {
        val builder = original.newBuilder()
            .header("User-Agent", UserAgent.requestUa())
            .header("Referer", "https://www.furaffinity.net/")
        FurHeaders.applyMediaHints(builder, sameSite = isSameSiteFaHost(original.url.host))
        val cookies = runCatching { FurAffinityScraper.getCookiesString() }.getOrDefault("")
        if (cookies.isNotEmpty()) builder.header("Cookie", cookies)
        return builder.build()
    }

    private fun isCfChallengeResponse(response: Response): Boolean {
        val mitigated = response.header("Cf-Mitigated")
        if (mitigated.equals("challenge", ignoreCase = true)) return true
        if (response.code !in listOf(403, 503)) return false
        val contentType = response.header("Content-Type").orEmpty()
        if (!contentType.contains("text/html", ignoreCase = true)) return false
        val snippet = runCatching { response.peekBody(16_384).string() }.getOrDefault("")
        return isCloudflareChallenge(response.code, snippet, mitigated)
    }

    /** CF 验证通过后驱逐媒体链路连接池。 */
    fun evictConnectionPool() {
        ScraperTransport.evictAll()
        runCatching { httpClient.connectionPool.evictAll() }
        AppLog.debug("HttpMedia", "Media connection pool evicted")
    }

    fun client(): OkHttpClient = httpClient

    /** 取媒体字节（转录链路复用同一套头）。 */
    fun newCall(url: String): Call = httpClient.newCall(Request.Builder().url(url).get().build())

    internal fun isFaHost(host: String): Boolean {
        val h = host.trim().lowercase(java.util.Locale.ROOT)
        return h == "furaffinity.net" ||
            h.endsWith(".furaffinity.net") ||
            h == "facdn.net" ||
            h.endsWith(".facdn.net")
    }

    internal fun isSameSiteFaHost(host: String): Boolean {
        val h = host.trim().lowercase(java.util.Locale.ROOT)
        return h == "furaffinity.net" || h.endsWith(".furaffinity.net")
    }
}
