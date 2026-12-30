package com.furay.app.ui.components

import android.content.Context
import coil3.EventListener
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.furay.app.data.log.AppLog
import com.furay.app.data.log.LogHttpSummary
import com.furay.app.data.remote.CloudflareGate
import com.furay.app.data.remote.FaMediaClient
import com.furay.app.data.remote.FurAffinityScraper
import com.furay.app.data.remote.FurHeaders
import com.furay.app.data.remote.ImageLoadProgressInterceptor
import com.furay.app.data.remote.RetryInterceptor
import com.furay.app.data.remote.UserAgent
import com.furay.app.data.remote.isCloudflareChallenge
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

    /** CF 验证通过后驱逐图片链路连接池与原生 HTTP/3 引擎，避免旧连接带着被拒历史继续 403。 */
    fun evictConnectionPool() {
        com.furay.app.data.remote.ScraperTransport.evictAll()
        runCatching { okHttpClient?.connectionPool?.evictAll() }
        AppLog.debug("HttpImage", "Image connection pool evicted")
    }

    /** 仅清空内存解码位图缓存（保留磁盘原始字节），用于切换插值算法或高保真解码后立即重新解码生效。 */
    fun clearMemoryCache() {
        runCatching { imageLoader?.memoryCache?.clear() }
        AppLog.info("HttpImage", "ImageLoader memory cache cleared (re-decode on next load)")
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    fun reset(context: Context? = null, deleteDiskCacheDir: Boolean = false) {
        val (oldLoader, oldClient) = synchronized(this) {
            val l = imageLoader
            val c = okHttpClient
            imageLoader = null
            okHttpClient = null
            l to c
        }
        com.furay.app.data.remote.ScraperTransport.evictAll()
        runCatching { oldClient?.dispatcher?.cancelAll() }
        runCatching { oldClient?.connectionPool?.evictAll() }
        runCatching { oldLoader?.memoryCache?.clear() }
        runCatching { oldLoader?.diskCache?.clear() }
        runCatching { oldLoader?.shutdown() }
        runCatching { oldClient?.dispatcher?.executorService?.shutdown() }

        val appCtx = context?.applicationContext ?: runCatching { com.furay.app.FurayApp.instance }.getOrNull()
        if (deleteDiskCacheDir && appCtx != null) {
            runCatching { appCtx.cacheDir.resolve("image_cache").deleteRecursively() }
        }
        if (appCtx != null) {
            coil3.SingletonImageLoader.setUnsafe(getInstance(appCtx))
        }
        AppLog.info("HttpImage", "ImageLoader reset (old loader shutdown, memory+disk cache and pool cleared)")
    }

    private fun resolvePriority(original: Request): com.furay.app.data.remote.ScrapeThrottle.Priority {
        val header = original.header(com.furay.app.data.remote.ScrapeThrottle.PRIORITY_HEADER)
        return if (header.equals(com.furay.app.data.remote.ScrapeThrottle.PRIORITY_BACKGROUND, ignoreCase = true)) {
            com.furay.app.data.remote.ScrapeThrottle.Priority.BACKGROUND
        } else {
            com.furay.app.data.remote.ScrapeThrottle.Priority.FOREGROUND
        }
    }

    private fun buildFaImageRequest(original: Request): Request {
        val host = original.url.host
        val priority = resolvePriority(original)
        val builder = original.newBuilder()
            .removeHeader(com.furay.app.data.remote.DynamicThumbnail.NATIVE_THUMB_HEADER)
            .removeHeader(com.furay.app.data.remote.ScrapeThrottle.PRIORITY_HEADER)
            .tag(com.furay.app.data.remote.ScrapeThrottle.Priority::class.java, priority)
            .header("User-Agent", UserAgent.requestUa())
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

    /**
     * 对 `t.furaffinity.net` 缩略图执行受限超时（10s 连接 / 8s 读取）与多档降级回落：
     * 请求档位 -> HTML 原生档位 -> @200（边缘缓存命中率最高）等（单次加载最多尝试 3 档）。
     * 调用已取消时立即中止，绝不发起额外回落请求。
     */
    private fun proceedWithThumbFallback(
        chain: okhttp3.Interceptor.Chain,
        firstRequest: Request,
        nativeThumbHint: String?
    ): okhttp3.Response {
        val isThumbHost = firstRequest.method == "GET" &&
            firstRequest.url.host.equals("t.furaffinity.net", ignoreCase = true)
        if (!isThumbHost) {
            return chain.proceed(firstRequest)
        }

        val candidates = com.furay.app.data.remote.DynamicThumbnail
            .fallbackUrls(firstRequest.url.toString(), nativeThumbHint)
            .take(3)
        if (candidates.size <= 1) {
            val timedChain = chain
                .withConnectTimeout(6_000, java.util.concurrent.TimeUnit.MILLISECONDS)
                .withReadTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            return timedChain.proceed(firstRequest)
        }

        val call = chain.call()
        val timedChain = chain
            .withConnectTimeout(6_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .withReadTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
        val cleanNative = nativeThumbHint?.substringBefore('#')?.trim()
        var lastError: java.io.IOException? = null

        for (idx in candidates.indices) {
            if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                throw lastError ?: java.io.IOException("Canceled")
            }
            val candidateUrl = candidates[idx]
            val attemptReq = if (idx == 0) {
                firstRequest
            } else {
                firstRequest.newBuilder().url(candidateUrl).build()
            }
            try {
                val resp = timedChain.proceed(attemptReq)
                val cfMitigated = resp.header("Cf-Mitigated")?.lowercase()
                if (cfMitigated == "challenge" || cfMitigated == "block") {
                    return resp
                }
                if (resp.isSuccessful) {
                    if (idx > 0) {
                        com.furay.app.data.log.AppLog.info(
                            "ImageFallback",
                            "Recovered thumb tier ${idx + 1}/${candidates.size}: $candidateUrl"
                        )
                    }
                    return resp
                }
                val shouldFallback = resp.code >= 500 ||
                    resp.code == 429 ||
                    (resp.code == 404 && idx == 0 && !cleanNative.isNullOrEmpty() && candidateUrl != cleanNative)
                if (idx < candidates.lastIndex && shouldFallback) {
                    com.furay.app.data.log.AppLog.warning(
                        "ImageFallback",
                        "HTTP ${resp.code} on $candidateUrl -> trying fallback tier"
                    )
                    resp.close()
                    continue
                }
                return resp
            } catch (e: java.io.IOException) {
                val canceled = call.isCanceled() ||
                    Thread.currentThread().isInterrupted ||
                    (e.message?.contains("Canceled", ignoreCase = true) == true)
                if (canceled) throw e
                lastError = e
                if (idx < candidates.lastIndex) {
                    com.furay.app.data.log.AppLog.warning(
                        "ImageFallback",
                        "${e.javaClass.simpleName} on $candidateUrl -> trying fallback tier"
                    )
                } else {
                    throw e
                }
            }
        }
        throw lastError ?: java.io.IOException("Thumbnail fallback exhausted")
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
            // 超时统一收紧（2026-11-30）：连接 8s / 读取 12s；callTimeout 把单张图
            // （含缩略图多档降级 + RetryInterceptor 重试）整体封顶 25s，
            // 弱网下宁可失败后由卡片失败态/预热重试接管，也不长时间挂着占并发。
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            // 画廊缩略图几乎全在 t.furaffinity.net 单一 host：对齐 ASSET.max=24 与
            // HTTP/2 & HTTP/3 多路复用，释放首屏图墙与预热的吞吐能力
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 24
            })
            .addInterceptor { chain ->
                // 前后台联动闸门（必须最先挂）：退到后台时一切图片网络请求在
                // 此阻塞等待回前台，杜绝后台预加载的隐性流量；已取消调用立即释放线程。
                // 内存/磁盘命中不经过网络层，离线秒开与回滚复用完全不受影响。
                val call = chain.call()
                com.furay.app.data.lifecycle.AppLifecycleTracker.blockUntilForeground { call.isCanceled() }
                if (call.isCanceled()) throw java.io.IOException("Canceled")
                chain.proceed(chain.request())
            }
            // 重试拦截器置于多档缩略图降级外层：单档超时（如 @600 卡死 5s）立即
            // 切往 @300/@200 边缘命中，避免在坏档位上先耗尽 20s 重试预算；
            // 全部档位均瞬断时再按 ThumbnailRetryPolicy（1.5s + 抖动）补试一次。
            // 5xx/429 与 513 交给内层 CDN 降档与 UI 重试，避免叠加重试风暴。
            .addInterceptor(
                RetryInterceptor(
                    maxRetries = 1,
                    retry5xxAnd429 = false,
                    backoffScheduleMs = com.furay.app.data.local.ThumbnailRetryPolicy.AUTO_RETRY_DELAYS_MS,
                    jitterMs = { com.furay.app.data.local.ThumbnailRetryPolicy.jitterMs() }
                )
            )
            .addInterceptor { chain ->
                val call = chain.call()
                val original = chain.request()
                val nativeThumbHint = original.header(com.furay.app.data.remote.DynamicThumbnail.NATIVE_THUMB_HEADER)
                val faHost = FaMediaClient.isFaHost(original.url.host)
                val firstRequest = if (faHost) {
                    buildFaImageRequest(original)
                } else {
                    original.newBuilder()
                        .removeHeader(com.furay.app.data.remote.DynamicThumbnail.NATIVE_THUMB_HEADER)
                        .removeHeader(com.furay.app.data.remote.ScrapeThrottle.PRIORITY_HEADER)
                        .build()
                }
                val startedAt = System.currentTimeMillis()
                val response = proceedWithThumbFallback(chain, firstRequest, nativeThumbHint)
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
                    if (call.isCanceled()) throw java.io.IOException("Canceled")
                    val passed = runBlocking {
                        CloudflareGate.acquireAndAwait(
                            url = original.url.toString(),
                            requestStartedAtMs = startedAt,
                            allowInteractive = false,
                            maxWaitMs = 18_000L,
                            isCanceled = { call.isCanceled() }
                        )
                    }
                    if (call.isCanceled()) throw java.io.IOException("Canceled")
                    if (passed) {
                        evictConnectionPool()
                        val retryStart = System.currentTimeMillis()
                        val retryResp = proceedWithThumbFallback(
                            chain,
                            buildFaImageRequest(original),
                            nativeThumbHint
                        )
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
            .addInterceptor(ImageLoadProgressInterceptor())
            // 资源车道节流挂最内层：图片 CF 过盾等待不占窗口名额，
            // 每次真实取图（含缩略图多档降级与 CF 重试）都单独取许可
            .addInterceptor(com.furay.app.data.remote.ThrottleInterceptor(lane = com.furay.app.data.remote.ScrapeThrottle.Lane.ASSET))
            // 统一传输底座挂最内层：API 34+ 原生 HTTP/3 QUIC，其余回落 OkHttp + Zstd/Br/Gzip + 共享 DNS/池
            .also { com.furay.app.data.remote.ScraperTransport.install(it) }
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
