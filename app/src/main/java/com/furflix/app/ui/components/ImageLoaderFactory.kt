package com.furflix.app.ui.components

import android.content.Context
import coil3.EventListener
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.log.LogHttpSummary
import com.furflix.app.data.remote.CloudflareGate
import com.furflix.app.data.remote.FaMediaClient
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.data.remote.FurHeaders
import com.furflix.app.data.remote.ImageLoadProgressInterceptor
import com.furflix.app.data.remote.RetryInterceptor
import com.furflix.app.data.remote.UserAgent
import com.furflix.app.data.remote.isCloudflareChallenge
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Path.Companion.toPath
import java.util.concurrent.TimeUnit

object ImageLoaderFactory {

    private var imageLoader: ImageLoader? = null

    @Volatile
    private var okHttpClient: OkHttpClient? = null

    /**
     * 图片磁盘缓存配额（字节），-1 = 跟随可用空间百分比（Coil 默认 25%）。
     * 构建期读定：设置页改配额后经"清空重建"路径生效（变更时清空缓存是一次性
     * 动作，改上限属低频操作）；日常超限由 Coil LRU 在配额内自动末尾淘汰。
     */
    @Volatile
    var diskCacheLimitBytes: Long = -1L

    fun getInstance(context: Context): ImageLoader {
        return imageLoader ?: synchronized(this) {
            imageLoader ?: createLoader(context.applicationContext).also { imageLoader = it }
        }
    }

    /** CF 验证通过后驱逐图片链路连接池，避免旧 TCP 连接带着被拒历史继续 403。 */
    fun evictConnectionPool() {
        runCatching { okHttpClient?.connectionPool?.evictAll() }
        AppLog.debug("HttpImage", "Image connection pool evicted")
    }

    fun reset() {
        val loader = imageLoader
        imageLoader = null
        evictConnectionPool()
        loader?.memoryCache?.clear()
        loader?.diskCache?.clear()
        AppLog.info("HttpImage", "ImageLoader reset (memory+disk cache and pool cleared)")
    }

    private fun buildFaImageRequest(original: Request): Request {
        val host = original.url.host
        val builder = original.newBuilder()
            .header("User-Agent", UserAgent.current())
            .header("Referer", "https://www.furaffinity.net/")
        // 图片端 Fetch Metadata 拟真：*.furaffinity.net 为 same-site，其余域为 cross-site，
        // 与 UA 同源自洽，避免矛盾的 Fetch Metadata 触发 Cloudflare/CDN 拦截
        FurHeaders.applyImageHints(builder, sameSite = FaMediaClient.isSameSiteFaHost(host))
        val cookiesStr = runCatching { FurAffinityScraper.getCookiesString() }.getOrDefault("")
        if (cookiesStr.isNotEmpty()) {
            builder.header("Cookie", cookiesStr)
        }
        return builder.build()
    }

    private fun isCfChallengeResponse(response: Response): Boolean {
        val mitigated = response.header("Cf-Mitigated")
        if (mitigated.equals("challenge", ignoreCase = true)) return true
        if (response.code !in listOf(403, 503)) return false
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.startsWith("image/", ignoreCase = true)) return false
        val snippet = runCatching { response.peekBody(16_384).string() }.getOrDefault("")
        return isCloudflareChallenge(response.code, snippet, mitigated)
    }

    private fun createLoader(context: Context): ImageLoader {
        val client = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // 连接池保活对齐并发上限：快速滑动/回滚时 t.furaffinity.net 的空闲
            // 连接仍在池内，省去反复 TCP+TLS 握手（首字节可提前数百毫秒）
            .connectionPool(okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES))
            // 画廊缩略图几乎全在 t.furaffinity.net 单一 host：OkHttp 默认每 host
            // 5 并发会让首屏互相排队，提到 16 保障当前浏览画面优先吃满带宽
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 12
            })
            .addInterceptor { chain ->
                // 前后台联动闸门（必须最先挂）：退到后台时一切图片网络请求在
                // 此阻塞等待回前台，杜绝后台预加载的隐性流量；内存/磁盘命中
                // 不经过网络层，离线秒开与回滚复用完全不受影响。
                com.furflix.app.data.lifecycle.AppLifecycleTracker.blockUntilForeground()
                chain.proceed(chain.request())
            }
            .addInterceptor { chain ->
                val original = chain.request()
                val faHost = FaMediaClient.isFaHost(original.url.host)
                val firstRequest = if (faHost) buildFaImageRequest(original) else original
                val startedAt = System.currentTimeMillis()
                val response = chain.proceed(firstRequest)
                val elapsedMs = System.currentTimeMillis() - startedAt
                val hdrs = if (faHost) LogHttpSummary.formatResponseHeaders(response) else ""
                // 图片 CDN 命中 CF 挑战：合并到 CloudflareGate 仅静默飞行（不主动弹模态框），
                // 待 clearance 签发后驱逐连接池并携带最新 UA+Cookie 恰好重试一次
                if (faHost && isCfChallengeResponse(response)) {
                    AppLog.warning(
                        "HttpImage",
                        "Image CF CHALLENGE HTTP ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                    )
                    response.close()
                    val passed = runBlocking {
                        CloudflareGate.acquireAndAwait(
                            url = original.url.toString(),
                            requestStartedAtMs = startedAt,
                            allowInteractive = false
                        )
                    }
                    if (passed) {
                        evictConnectionPool()
                        val retryStart = System.currentTimeMillis()
                        val retryResp = chain.proceed(buildFaImageRequest(original))
                        val retryMs = System.currentTimeMillis() - retryStart
                        AppLog.info(
                            "HttpImage",
                            "Image CF retry HTTP ${retryResp.code} (${retryMs}ms) ${original.url} headers=[${LogHttpSummary.formatResponseHeaders(retryResp)}]"
                        )
                        return@addInterceptor retryResp
                    }
                    AppLog.warning("HttpImage", "Image silent CF verification failed: ${original.url}")
                } else if (faHost && !response.isSuccessful) {
                    val isOptionalAvatar404 =
                        response.code == 404 && original.url.host.equals("a.furaffinity.net", ignoreCase = true)
                    if (isOptionalAvatar404) {
                        AppLog.debug(
                            "HttpImage",
                            "Avatar HTTP 404 (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                        )
                    } else {
                        AppLog.warning(
                            "HttpImage",
                            "Image HTTP ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                        )
                    }
                } else if (faHost) {
                    AppLog.debug(
                        "HttpImage",
                        "Image HTTP ${response.code} (${elapsedMs}ms) ${original.url} headers=[$hdrs]"
                    )
                }
                response
            }
            // 图片请求底层只额外重试 1 次（5xx/429/IO），避免与 UI RetryImageState 叠加产生 16x 重试风暴
            .addInterceptor(RetryInterceptor(maxRetries = 1))
            .addInterceptor(ImageLoadProgressInterceptor())
            .build()
        okHttpClient = client

        return ImageLoader.Builder(context)
            .eventListenerFactory { _ ->
                object : EventListener() {
                    override fun onError(request: ImageRequest, result: ErrorResult) {
                        val t = result.throwable
                        if (t is kotlinx.coroutines.CancellationException) return
                        val dataUrl = request.data.toString()
                        val diagnosis = LogHttpSummary.classifyThrowable(t)
                        val isOptionalAvatar404 =
                            diagnosis.httpCode == 404 && dataUrl.contains("a.furaffinity.net", ignoreCase = true)
                        val msg = "Coil ${diagnosis.kind} (${diagnosis.summary}) url=$dataUrl"
                        if (isOptionalAvatar404) {
                            AppLog.debug("ImageLoad", msg)
                        } else if (diagnosis.kind == LogHttpSummary.FailureKind.DECODE_ERROR ||
                            (diagnosis.httpCode != null && diagnosis.httpCode >= 500)
                        ) {
                            AppLog.error("ImageLoad", msg)
                        } else {
                            AppLog.warning("ImageLoad", msg)
                        }
                    }
                }
            }
            .components {
                // Coil 3 has no built-in network stack: register the OkHttp
                // fetcher explicitly, wired to our FA headers/cookies client.
                add(OkHttpNetworkFetcherFactory(callFactory = client))
                // Animated avatars: GIFs need an explicit decoder
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    add(coil3.gif.AnimatedImageDecoder.Factory())
                } else {
                    add(coil3.gif.GifDecoder.Factory())
                }
            }
            .memoryCache {
                coil3.memory.MemoryCache.Builder()
                    // 30%：回滚已看过画面更多直接命中内存（零解码零 IO），
                    // 网格/瀑布流反复扫动的场景收益明显
                    .maxSizePercent(context, 0.30)
                    .build()
            }
            .diskCache(
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").absolutePath.toPath())
                    .apply {
                        if (diskCacheLimitBytes > 0) maxSizeBytes(diskCacheLimitBytes)
                        else maxSizePercent(0.25)
                    }
                    .build()
            )
            .build()
    }
}
