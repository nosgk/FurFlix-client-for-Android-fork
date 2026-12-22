package com.furflix.app.data.remote

import android.content.Context
import android.net.http.ConnectionMigrationOptions
import android.net.http.DnsOptions
import android.net.http.HttpEngine
import android.net.http.HttpException
import android.net.http.QuicOptions
import android.net.http.UploadDataProvider
import android.net.http.UploadDataSink
import android.net.http.UrlRequest
import android.net.http.UrlResponseInfo
import android.os.Build
import androidx.annotation.RequiresApi
import com.furflix.app.data.log.AppLog
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Pipe
import okio.buffer
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import java.time.Duration
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Android 14+（API 34+）系统原生 `android.net.http.HttpEngine`（Chromium Cronet 内核）传输层。
 *
 * ## 核心优势（零 APK 体积增量、零 GMS 依赖）
 *  - **真 HTTP/3 (QUIC) + 0-RTT**：通过 `addQuicHint` 预注册 FA 四个核心域名，首包即直连
 *    QUIC 消除 TCP+TLS 往返，并开启 QUIC 连接迁移（Wi-Fi ↔ 5G 切网不断流）；
 *  - **BoringSSL TLS 指纹同源**：与 Android 系统 WebView 共享 Chromium BoringSSL 网络栈，
 *    从传输层对齐 Cloudflare 校验指纹；
 *  - **原生 C++ Brotli/Gzip + 异步 Stale DNS**：解压与 DNS 解析均在原生层完成；
 *  - **协议级优先级**：把 [ScrapeThrottle.Priority] 映射到 HTTP/3 / HTTP/2 流优先级
 *    (`REQUEST_PRIORITY_HIGHEST` vs `REQUEST_PRIORITY_LOW`)，前台点击在 Cloudflare 边缘直接插队；
 *  - **无损过盾连接驱逐**：`evictConnections()` 原子轮换新 `HttpEngine` 实例（双磁盘槽隔离），
 *    彻底解决 Cloudflare 过盾后旧连接继续返回 403 的顽疾；
 *  - **自动熔断降级**：API < 34、JVM 单测或引擎级异常连续触发时自动静默回落 OkHttp 5.5.1。
 */
object HttpEngineTransport {

    data class Stats(
        val available: Boolean,
        val h3Responses: Long,
        val h2Responses: Long,
        val otherResponses: Long,
        val rotations: Long,
        val fallbackCount: Long
    )

    private const val MAX_REDIRECTS = 20
    private const val PIPE_BUFFER_BYTES = 128L * 1024L
    private const val READ_BUFFER_BYTES = 32 * 1024
    private const val MAX_INLINE_UPLOAD_BYTES = 512L * 1024L
    private const val CIRCUIT_BREAKER_THRESHOLD = 3

    private val circuitTripped = AtomicBoolean(false)
    private val consecutiveEngineCrashes = AtomicInteger(0)

    private val h3Responses = AtomicLong(0L)
    private val h2Responses = AtomicLong(0L)
    private val otherResponses = AtomicLong(0L)
    private val rotations = AtomicLong(0L)
    private val lastRotationAtMs = AtomicLong(0L)
    private val fallbackCount = AtomicLong(0L)

    @Volatile
    private var api34Holder: Any? = null

    /** 应用冷启动时初始化原生 HTTP/3 引擎（API < 34 时空操作）。 */
    fun init(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (circuitTripped.get()) return
        if (api34Holder != null) return
        synchronized(this) {
            if (api34Holder != null) return
            try {
                val holder = Api34EngineHolder(context.applicationContext)
                if (holder.ensureReady()) {
                    api34Holder = holder
                    AppLog.info(
                        "HttpEngine",
                        "Android native HTTP/3 HttpEngine initialized (version=${holder.versionString()})"
                    )
                }
            } catch (t: Throwable) {
                circuitTripped.set(true)
                AppLog.warning(
                    "HttpEngine",
                    "HttpEngine init failed, using OkHttp fallback: ${t.javaClass.simpleName}: ${t.message}"
                )
            }
        }
    }

    /** 当前进程是否可走原生 HTTP/3 传输层。 */
    fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !circuitTripped.get() &&
            api34Holder != null

    /**
     * Cloudflare 过盾或登出后原子轮换 `HttpEngine` 实例，确保后续请求建立全新 QUIC/TLS 连接，
     * 不再复用携带被拒历史的旧连接。
     */
    fun evictConnections() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val holder = api34Holder as? Api34EngineHolder ?: return
        // 500ms 合并窗口：CF 过盾时多条链路同步触发 evict 只轮换一次引擎，避免并发重复建池
        val now = System.currentTimeMillis()
        val prev = lastRotationAtMs.get()
        if (now - prev < 500L) return
        if (!lastRotationAtMs.compareAndSet(prev, now)) return
        runCatching {
            holder.rotateEngine()
            rotations.incrementAndGet()
            AppLog.debug("HttpEngine", "HttpEngine rotated (evicted connections)")
        }.onFailure { t ->
            AppLog.warning("HttpEngine", "HttpEngine rotation failed: ${t.javaClass.simpleName}")
        }
    }

    /**
     * 若当前请求适合由原生 `HttpEngine` 执行则直接完成并返回 OkHttp [Response]；
     * 返回 `null` 表示应无缝回落给 OkHttp 5.5.1 执行（如非 HTTPS、超大流式上传、跨站 Cookie 重定向等）。
     */
    @Throws(IOException::class)
    internal fun executeOrNull(chain: Interceptor.Chain): Response? {
        if (!isAvailable()) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val holder = api34Holder as? Api34EngineHolder ?: return null
        val request = chain.request()
        if (!isEligible(request)) {
            fallbackCount.incrementAndGet()
            return null
        }
        return try {
            val response = holder.execute(chain, request)
            if (response != null) {
                consecutiveEngineCrashes.set(0)
            } else {
                fallbackCount.incrementAndGet()
            }
            response
        } catch (e: IOException) {
            throw e
        } catch (t: Throwable) {
            val crashes = consecutiveEngineCrashes.incrementAndGet()
            fallbackCount.incrementAndGet()
            AppLog.warning(
                "HttpEngine",
                "Engine-level error #$crashes, falling back to OkHttp: ${t.javaClass.simpleName}: ${t.message}"
            )
            if (crashes >= CIRCUIT_BREAKER_THRESHOLD) {
                circuitTripped.set(true)
                AppLog.error("HttpEngine", "Circuit breaker tripped; routing remaining traffic via OkHttp")
            }
            null
        }
    }

    internal fun isEligible(request: Request): Boolean {
        if (!request.isHttps) return false
        val method = request.method.uppercase(Locale.ROOT)
        if (method != "GET" && method != "HEAD" && method != "POST") return false
        // 若调用方显式指定了 Accept-Encoding，则交由 OkHttp/CompressionInterceptor 精确协商
        if (request.header("Accept-Encoding") != null) return false
        // FurAffinity /download/ 链路对含逗号文件名的故事/文档常返回未加引号的 Content-Disposition，
        // Chromium Cronet 会严格按多头报错 ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION (-349)。
        // 提前走 OkHttp 可一次成功并避免无效重试。
        val rawUrl = request.url.toString()
        if (rawUrl.contains("/download/", ignoreCase = true) &&
            (rawUrl.contains(',') || rawUrl.contains("%2c", ignoreCase = true))
        ) {
            return false
        }
        val body = request.body
        if (body != null) {
            if (body.isDuplex() || body.isOneShot()) return false
            val len = runCatching { body.contentLength() }.getOrDefault(-1L)
            if (len < 0L || len > MAX_INLINE_UPLOAD_BYTES) return false
        }
        return true
    }

    /**
     * 判断 Cronet/HttpEngine 报错是否源于 Chromium 严格响应头校验（如未加引号的逗号触发
     * `ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION`, InternalErrorCode=-349）。
     * 这类错误在 OkHttp 上可正常读取，不应直接失败或浪费重试。
     */
    internal fun isCronetHeaderStrictnessError(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        return message.contains("ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_DISPOSITION", ignoreCase = true) ||
            message.contains("ERR_RESPONSE_HEADERS_MULTIPLE_CONTENT_LENGTH", ignoreCase = true) ||
            message.contains("ERR_RESPONSE_HEADERS_MULTIPLE_LOCATION", ignoreCase = true) ||
            message.contains("ERR_INVALID_HTTP_RESPONSE", ignoreCase = true) ||
            message.contains("InternalErrorCode=-349", ignoreCase = true) ||
            message.contains("InternalErrorCode=-346", ignoreCase = true) ||
            message.contains("InternalErrorCode=-350", ignoreCase = true) ||
            message.contains("InternalErrorCode=-321", ignoreCase = true)
    }

    internal fun mapProtocol(negotiated: String?): Protocol {
        val raw = negotiated?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            raw.startsWith("h3") || raw.contains("quic") -> Protocol.QUIC
            raw == "h2" || raw.startsWith("h2") -> Protocol.HTTP_2
            raw == "http/1.0" -> Protocol.HTTP_1_0
            else -> Protocol.HTTP_1_1
        }
    }

    internal fun isCompressedEncoding(contentEncoding: String?): Boolean {
        val value = contentEncoding?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (value.isEmpty() || value == "identity") return false
        return value.contains("br") ||
            value.contains("gzip") ||
            value.contains("deflate") ||
            value.contains("zstd")
    }

    fun stats(): Stats = Stats(
        available = isAvailable(),
        h3Responses = h3Responses.get(),
        h2Responses = h2Responses.get(),
        otherResponses = otherResponses.get(),
        rotations = rotations.get(),
        fallbackCount = fallbackCount.get()
    )

    private class CrossSiteCookieRedirectException : Exception()
    private class CronetHeaderStrictnessFallbackException : Exception()

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private class Api34EngineHolder(private val appContext: Context) {

        private inner class ManagedEngine(val engine: HttpEngine) {
            private val activeRequests = AtomicInteger(0)
            private val retired = AtomicBoolean(false)
            private val shutdownScheduled = AtomicBoolean(false)

            fun tryAcquire(): Boolean {
                while (true) {
                    if (retired.get()) return false
                    val current = activeRequests.get()
                    if (current < 0) return false
                    if (activeRequests.compareAndSet(current, current + 1)) {
                        if (retired.get()) {
                            release()
                            return false
                        }
                        return true
                    }
                }
            }

            fun release() {
                val remaining = activeRequests.decrementAndGet()
                if (remaining <= 0 && retired.get()) {
                    scheduleShutdownIfReady()
                }
            }

            fun retire() {
                retired.set(true)
                if (activeRequests.get() <= 0) {
                    scheduleShutdownIfReady()
                } else {
                    // Fallback sweep in case an in-flight native callback lags
                    scheduleShutdownRetry(attempt = 0, delayMs = 3_000L)
                }
            }

            private fun scheduleShutdownIfReady() {
                if (!shutdownScheduled.compareAndSet(false, true)) return
                scheduleShutdownRetry(attempt = 0, delayMs = 250L)
            }

            private fun scheduleShutdownRetry(attempt: Int, delayMs: Long) {
                shutdownExecutor.schedule({
                    if (activeRequests.get() > 0 && attempt < 6) {
                        scheduleShutdownRetry(attempt + 1, 2_000L)
                        return@schedule
                    }
                    val closed = runCatching { engine.shutdown() }.isSuccess
                    if (!closed && attempt < 6) {
                        scheduleShutdownRetry(attempt + 1, 3_000L)
                    }
                }, delayMs, TimeUnit.MILLISECONDS)
            }
        }

        private val engineRef = AtomicReference<ManagedEngine?>(null)
        private val storageSlot = AtomicInteger(0)
        private val callbackThreadSeq = AtomicInteger(1)
        // Bounded pool prevents unbounded native/Java thread creation while supporting up to 32 concurrent streams.
        private val callbackExecutor = java.util.concurrent.ThreadPoolExecutor(
            32,
            32,
            30L,
            TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue(),
            { r ->
                Thread(r, "FurHttpEngine-IO-${callbackThreadSeq.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }
        ).apply {
            allowCoreThreadTimeOut(true)
        }
        private val shutdownExecutor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "FurHttpEngine-Shutdown").apply { isDaemon = true }
        }

        fun versionString(): String = runCatching { HttpEngine.getVersionString() }.getOrDefault("unknown")

        fun ensureReady(): Boolean {
            if (engineRef.get() != null) return true
            val created = ManagedEngine(buildEngine())
            if (!engineRef.compareAndSet(null, created)) {
                created.retire()
            }
            return engineRef.get() != null
        }

        fun rotateEngine() {
            val fresh = ManagedEngine(buildEngine())
            val old = engineRef.getAndSet(fresh)
            old?.retire()
        }

        private fun acquireEngine(): ManagedEngine? {
            repeat(3) {
                val holder = engineRef.get() ?: return null
                if (holder.tryAcquire()) return holder
            }
            return null
        }

        private fun buildEngine(): HttpEngine {
            // 双磁盘槽轮换：确保 QUIC 0-RTT 服务端配置持久化，同时过盾轮换引擎时不撞目录锁
            val slot = storageSlot.getAndIncrement() and 1
            val storageDir = File(appContext.cacheDir, "httpengine_quic_$slot")
            val hasStorage = runCatching {
                if (!storageDir.exists()) storageDir.mkdirs()
                storageDir.isDirectory && storageDir.canWrite()
            }.getOrDefault(false)

            return try {
                createEngineBuilder(storageDir.takeIf { hasStorage }).build()
            } catch (_: Throwable) {
                // 若磁盘槽仍被旧引擎持有，立即降级为纯内存 QUIC 引擎（同样支持 HTTP/3 + 内存 0-RTT）
                createEngineBuilder(storageDir = null).build()
            }
        }

        private fun createEngineBuilder(storageDir: File?): HttpEngine.Builder {
            val builder = HttpEngine.Builder(appContext)
                .setEnableQuic(true)
                .setEnableHttp2(true)
                .setEnableBrotli(true)
                .setUserAgent(UserAgent.requestUa())

            if (storageDir != null) {
                builder
                    .setStoragePath(storageDir.absolutePath)
                    .setEnableHttpCache(HttpEngine.Builder.HTTP_CACHE_DISK_NO_HTTP, 0L)
            } else {
                builder.setEnableHttpCache(HttpEngine.Builder.HTTP_CACHE_DISABLED, 0L)
            }

            runCatching {
                val quicOptions = QuicOptions.Builder()
                    .setInMemoryServerConfigsCacheSize(32)
                    .setIdleConnectionTimeout(Duration.ofSeconds(120))
                    .build()
                builder.setQuicOptions(quicOptions)
            }

            runCatching {
                val staleOpts = DnsOptions.StaleDnsOptions.Builder()
                    .setUseStaleOnNameNotResolved(DnsOptions.DNS_OPTION_ENABLED)
                    .setMaxExpiredDelay(Duration.ofMinutes(10))
                    .build()
                val dnsBuilder = DnsOptions.Builder()
                    .setUseHttpStackDnsResolver(DnsOptions.DNS_OPTION_ENABLED)
                    .setStaleDns(DnsOptions.DNS_OPTION_ENABLED)
                    .setStaleDnsOptions(staleOpts)
                if (storageDir != null) {
                    dnsBuilder.setPersistHostCache(DnsOptions.DNS_OPTION_ENABLED)
                }
                builder.setDnsOptions(dnsBuilder.build())
            }

            runCatching {
                val migration = ConnectionMigrationOptions.Builder()
                    .setDefaultNetworkMigration(ConnectionMigrationOptions.MIGRATION_OPTION_ENABLED)
                    .build()
                builder.setConnectionMigrationOptions(migration)
            }

            for (host in ScraperDns.FA_CORE_HOSTS) {
                builder.addQuicHint(host, 443, 443)
            }
            return builder
        }

        @Throws(IOException::class)
        fun execute(chain: Interceptor.Chain, request: Request): Response? {
            val managed = acquireEngine() ?: return null
            val call = chain.call()
            if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                managed.release()
                throw IOException("Canceled")
            }

            val hasCookieHeader = request.header("Cookie") != null
            val headersFuture = CompletableFuture<Response>()
            val pipe = Pipe(PIPE_BUFFER_BYTES)
            val streamFailure = AtomicReference<IOException?>(null)
            val finished = AtomicBoolean(false)
            val leaseReleased = AtomicBoolean(false)
            val redirectCount = AtomicInteger(0)
            val requestRef = AtomicReference<UrlRequest?>(null)
            val readBuffer = ByteBuffer.allocateDirect(READ_BUFFER_BYTES)
            val copyChunk = ByteArray(READ_BUFFER_BYTES)
            val scratchBuffer = Buffer()
            val bodyReadTimeoutMs = chain.readTimeoutMillis().toLong().coerceAtLeast(5_000L)
            pipe.source.timeout().timeout(bodyReadTimeoutMs, TimeUnit.MILLISECONDS)
            // Bound sink writes as well so an abandoned response body can never block a callback thread forever.
            pipe.sink.timeout().timeout(bodyReadTimeoutMs, TimeUnit.MILLISECONDS)

            fun releaseLeaseOnce() {
                if (leaseReleased.compareAndSet(false, true)) {
                    managed.release()
                }
            }

            fun failRequest(urlRequest: UrlRequest?, error: Throwable) {
                finished.set(true)
                val ioError = (error as? IOException) ?: IOException("HttpEngine callback error: ${error.message}", error)
                streamFailure.compareAndSet(null, ioError)
                if (!headersFuture.isDone) {
                    headersFuture.completeExceptionally(ioError)
                }
                pipe.cancel()
                runCatching { urlRequest?.cancel() }
                releaseLeaseOnce()
            }

            val callback = object : UrlRequest.Callback {
                override fun onRedirectReceived(
                    urlRequest: UrlRequest,
                    info: UrlResponseInfo,
                    newLocationUrl: String
                ) {
                    try {
                        if (call.isCanceled()) {
                            urlRequest.cancel()
                            return
                        }
                        if (redirectCount.incrementAndGet() > MAX_REDIRECTS) {
                            urlRequest.cancel()
                            headersFuture.completeExceptionally(IOException("Too many follow-up requests: $MAX_REDIRECTS"))
                            return
                        }
                        // 携带 FA Cookie 的请求若被重定向到第三方域，交给 OkHttp 走安全跨站剥离路径
                        if (hasCookieHeader) {
                            val targetHost = runCatching { URI(newLocationUrl).host.orEmpty() }.getOrDefault("")
                            if (targetHost.isNotEmpty() && !FaMediaClient.isFaHost(targetHost)) {
                                urlRequest.cancel()
                                headersFuture.completeExceptionally(CrossSiteCookieRedirectException())
                                return
                            }
                        }
                        urlRequest.followRedirect()
                    } catch (t: Throwable) {
                        failRequest(urlRequest, t)
                    }
                }

                override fun onResponseStarted(urlRequest: UrlRequest, info: UrlResponseInfo) {
                    try {
                        if (call.isCanceled()) {
                            urlRequest.cancel()
                            return
                        }
                        val protocol = mapProtocol(info.negotiatedProtocol)
                        when (protocol) {
                            Protocol.QUIC -> h3Responses.incrementAndGet()
                            Protocol.HTTP_2 -> h2Responses.incrementAndGet()
                            else -> otherResponses.incrementAndGet()
                        }

                        val rawHeaders = info.headers.asList
                        val hasCompressedBody = rawHeaders.any { (name, value) ->
                            name.equals("Content-Encoding", ignoreCase = true) && isCompressedEncoding(value)
                        }
                        val headersBuilder = Headers.Builder()
                        var contentTypeHeader: String? = null
                        var contentLength = -1L
                        for ((name, value) in rawHeaders) {
                            if (hasCompressedBody &&
                                (name.equals("Content-Encoding", ignoreCase = true) ||
                                    name.equals("Content-Length", ignoreCase = true))
                            ) {
                                continue
                            }
                            if (name.equals("Content-Type", ignoreCase = true)) {
                                contentTypeHeader = value
                            } else if (name.equals("Content-Length", ignoreCase = true)) {
                                contentLength = value.trim().toLongOrNull() ?: -1L
                            }
                            headersBuilder.addUnsafeNonAscii(name, value)
                        }

                        val finalUrl = info.url
                        val finalRequest = if (finalUrl.isNotEmpty() && finalUrl != request.url.toString()) {
                            runCatching { request.newBuilder().url(finalUrl).build() }.getOrDefault(request)
                        } else {
                            request
                        }

                        val wrappedSource: BufferedSource = object : ForwardingSource(pipe.source) {
                            override fun read(sink: Buffer, byteCount: Long): Long {
                                if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                                    if (!finished.get()) {
                                        runCatching { urlRequest.cancel() }
                                    }
                                    pipe.cancel()
                                    throw IOException("Canceled")
                                }
                                return try {
                                    super.read(sink, byteCount)
                                } catch (e: IOException) {
                                    throw streamFailure.get() ?: e
                                }
                            }

                            override fun close() {
                                if (!finished.get()) {
                                    runCatching { urlRequest.cancel() }
                                }
                                pipe.cancel()
                                runCatching { super.close() }
                            }
                        }.buffer()

                        val responseBody: ResponseBody = wrappedSource.asResponseBody(
                            contentType = contentTypeHeader?.toMediaTypeOrNull(),
                            contentLength = if (hasCompressedBody) -1L else contentLength
                        )
                        val statusMessage = info.httpStatusText.ifEmpty { "HTTP ${info.httpStatusCode}" }
                        val okResponse = Response.Builder()
                            .request(finalRequest)
                            .protocol(protocol)
                            .code(info.httpStatusCode)
                            .message(statusMessage)
                            .headers(headersBuilder.build())
                            .body(responseBody)
                            .build()

                        headersFuture.complete(okResponse)
                        readBuffer.clear()
                        urlRequest.read(readBuffer)
                    } catch (t: Throwable) {
                        failRequest(urlRequest, t)
                    }
                }

                override fun onReadCompleted(
                    urlRequest: UrlRequest,
                    info: UrlResponseInfo,
                    byteBuffer: ByteBuffer
                ) {
                    if (call.isCanceled()) {
                        urlRequest.cancel()
                        return
                    }
                    try {
                        byteBuffer.flip()
                        val remaining = byteBuffer.remaining()
                        if (remaining > 0) {
                            byteBuffer.get(copyChunk, 0, remaining)
                            scratchBuffer.clear()
                            scratchBuffer.write(copyChunk, 0, remaining)
                            pipe.sink.write(scratchBuffer, remaining.toLong())
                        }
                        byteBuffer.clear()
                        urlRequest.read(byteBuffer)
                    } catch (e: IOException) {
                        // 调用方提前关闭了响应体（如只 peekBody 后关闭）或读端超时
                        finished.set(true)
                        runCatching { urlRequest.cancel() }
                        runCatching { pipe.sink.close() }
                    } catch (t: Throwable) {
                        failRequest(urlRequest, t)
                    }
                }

                override fun onSucceeded(urlRequest: UrlRequest, info: UrlResponseInfo) {
                    finished.set(true)
                    runCatching { pipe.sink.close() }
                    releaseLeaseOnce()
                }

                override fun onFailed(
                    urlRequest: UrlRequest,
                    info: UrlResponseInfo?,
                    error: HttpException
                ) {
                    finished.set(true)
                    val strictHeaderErr = isCronetHeaderStrictnessError(error.message) ||
                        isCronetHeaderStrictnessError(error.cause?.message) ||
                        isCronetHeaderStrictnessError(error.toString())
                    if (strictHeaderErr && !headersFuture.isDone) {
                        AppLog.info(
                            "HttpEngine",
                            "Cronet strict header error on ${request.url.encodedPath}, falling back to OkHttp"
                        )
                        headersFuture.completeExceptionally(CronetHeaderStrictnessFallbackException())
                        pipe.cancel()
                        releaseLeaseOnce()
                        return
                    }
                    val ioError = IOException("HttpEngine failed: ${error.message}", error)
                    streamFailure.compareAndSet(null, ioError)
                    if (!headersFuture.isDone) {
                        headersFuture.completeExceptionally(ioError)
                    }
                    pipe.cancel()
                    releaseLeaseOnce()
                }

                override fun onCanceled(urlRequest: UrlRequest, info: UrlResponseInfo?) {
                    finished.set(true)
                    val canceledErr = IOException("Canceled")
                    streamFailure.compareAndSet(null, canceledErr)
                    if (!headersFuture.isDone) {
                        headersFuture.completeExceptionally(canceledErr)
                    }
                    pipe.cancel()
                    releaseLeaseOnce()
                }
            }

            val urlRequest = try {
                val reqBuilder = managed.engine.newUrlRequestBuilder(
                    request.url.toString(),
                    callbackExecutor,
                    callback
                )
                    .setHttpMethod(request.method)
                    .setCacheDisabled(true)

                val priority = request.tag(ScrapeThrottle.Priority::class.java)
                    ?: ScrapeThrottle.Priority.FOREGROUND
                reqBuilder.setPriority(
                    when (priority) {
                        ScrapeThrottle.Priority.FOREGROUND -> UrlRequest.REQUEST_PRIORITY_HIGHEST
                        ScrapeThrottle.Priority.BACKGROUND -> UrlRequest.REQUEST_PRIORITY_LOW
                    }
                )

                val headers = request.headers
                var hasContentType = false
                for (i in 0 until headers.size) {
                    val name = headers.name(i)
                    val value = headers.value(i)
                    if (name.equals("Accept-Encoding", ignoreCase = true) ||
                        name.equals("Host", ignoreCase = true) ||
                        name.equals("Connection", ignoreCase = true) ||
                        name.equals("Content-Length", ignoreCase = true)
                    ) {
                        continue
                    }
                    if (name.equals("Content-Type", ignoreCase = true)) {
                        hasContentType = true
                    }
                    reqBuilder.addHeader(name, value)
                }

                val body = request.body
                if (body != null) {
                    if (!hasContentType) {
                        body.contentType()?.toString()?.let { reqBuilder.addHeader("Content-Type", it) }
                    }
                    val bytes = Buffer().apply { body.writeTo(this) }.readByteArray()
                    reqBuilder.setUploadDataProvider(ByteArrayUploadProvider(bytes), callbackExecutor)
                }

                reqBuilder.build().also { built ->
                    requestRef.set(built)
                    built.start()
                }
            } catch (t: Throwable) {
                pipe.cancel()
                releaseLeaseOnce()
                throw t
            }

            val headerTimeoutMs = (chain.connectTimeoutMillis().toLong() + chain.readTimeoutMillis().toLong())
                .coerceAtLeast(15_000L)
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(headerTimeoutMs)

            while (true) {
                if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                    urlRequest.cancel()
                    pipe.cancel()
                    throw IOException("Canceled")
                }
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())
                if (remainingMs <= 0L) {
                    urlRequest.cancel()
                    pipe.cancel()
                    throw SocketTimeoutException("HttpEngine header timeout after ${headerTimeoutMs}ms: ${request.url}")
                }
                val sliceMs = minOf(remainingMs, 100L)
                try {
                    return headersFuture.get(sliceMs, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    // 继续轮询取消态与剩余超时
                } catch (e: ExecutionException) {
                    val cause = e.cause
                    if (cause is CrossSiteCookieRedirectException ||
                        cause is CronetHeaderStrictnessFallbackException
                    ) {
                        return null
                    }
                    if (cause is IOException) throw cause
                    throw IOException("HttpEngine execution failed: ${cause?.message}", cause)
                } catch (_: InterruptedException) {
                    urlRequest.cancel()
                    pipe.cancel()
                    Thread.currentThread().interrupt()
                    throw IOException("Canceled")
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private class ByteArrayUploadProvider(private val payload: ByteArray) : UploadDataProvider() {
        private var offset = 0

        override fun getLength(): Long = payload.size.toLong()

        override fun read(uploadDataSink: UploadDataSink, byteBuffer: ByteBuffer) {
            val toWrite = minOf(byteBuffer.remaining(), payload.size - offset)
            if (toWrite > 0) {
                byteBuffer.put(payload, offset, toWrite)
                offset += toWrite
            }
            uploadDataSink.onReadSucceeded(false)
        }

        override fun rewind(uploadDataSink: UploadDataSink) {
            offset = 0
            uploadDataSink.onRewindSucceeded()
        }
    }
}
