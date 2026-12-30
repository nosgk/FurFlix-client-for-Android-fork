package com.furay.app.data.remote

import android.content.Context
import com.furay.app.data.log.AppLog
import com.furay.app.data.log.LogHttpSummary
import com.furay.app.data.model.GalleryFolder
import com.furay.app.data.model.GalleryPagePayload
import com.furay.app.data.model.Journal
import com.furay.app.data.model.SearchFilters
import com.furay.app.data.model.SearchResult
import com.furay.app.data.model.Submission
import com.furay.app.data.model.UserProfile
import com.furay.app.data.model.WatchlistUser
import com.furay.app.data.repository.SingleFlight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * FA 的“仅注册用户可见”门页：所有者把用户页/画廊/Scraps 设为登录可见，
 * 非浏览器指纹的请求未带有效会话时 FA 会返回 System Message 门页而非内容。
 * 抛出后由 ViewModel 转成“登录后可见”提示，且不得写入任何分页/文件夹缓存。
 */
class GuestBlockedException(message: String = "Guest gate page") : Exception(message)

/** 原件直链里"上传时间戳"那一段：`.../music/1792030318/1791988079.xxx.mp3` → 1792030318 */
private val FILE_TS_REGEX = Regex("/(\\d{9,})/[^/]*$")

/**
 * 由作品号 + 原件直链推导作品缩略图地址。
 * FA 缩略图地址形如 `t.furaffinity.net/<postId>@<tier>-<uploadTs>.jpg`，`<uploadTs>` 即原件直链里的类型后时间戳段。
 */
fun faDerivedThumbnailUrl(postId: String, fileUrl: String): String? {
    if (postId.isBlank()) return null
    val ts = FILE_TS_REGEX.find(fileUrl)?.groupValues?.get(1) ?: return null
    return "https://t.furaffinity.net/$postId@300-$ts.jpg"
}

object FurAffinityScraper {

    val USER_AGENT: String
        get() = UserAgent.requestUa()

    const val FA_BASE = "https://www.furaffinity.net"

    @Volatile
    var latestNextUrl: String? = null
    @Volatile
    var watchlistNextUrl: String? = null
    @Volatile
    var browseNextUrl: String? = null
    @Volatile
    var searchNextUrl: String? = null

    private const val MAX_USER_FOLDERS_CACHE = 200
    private const val MAX_PAGINATION_CURSORS = 200

    private class BoundedLruMap<K, V>(private val maxEntries: Int) {
        private val lock = Any()
        private val map = object : LinkedHashMap<K, V>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                size > maxEntries
        }

        operator fun get(key: K): V? = synchronized(lock) { map[key] }
        operator fun set(key: K, value: V) { synchronized(lock) { map[key] = value } }
        fun remove(key: K): V? = synchronized(lock) { map.remove(key) }
        fun removeKeysIf(predicate: (K) -> Boolean) {
            synchronized(lock) { map.keys.removeIf(predicate) }
        }
        fun clear() { synchronized(lock) { map.clear() } }
    }

    private val galleryNextUrls = BoundedLruMap<String, String>(MAX_PAGINATION_CURSORS)
    private val scrapsNextUrls = BoundedLruMap<String, String>(MAX_PAGINATION_CURSORS)
    private val favoritesNextUrls = BoundedLruMap<String, String>(MAX_PAGINATION_CURSORS)
    private val folderNextUrls = BoundedLruMap<String, String>(MAX_PAGINATION_CURSORS)
    private val userFoldersCache = BoundedLruMap<String, List<GalleryFolder>>(MAX_USER_FOLDERS_CACHE)
    private val journalsNextUrls = BoundedLruMap<String, String>(MAX_PAGINATION_CURSORS)

    /**
     * 页面级内存 HTML 缓存（LRU + 按页面类型分档 TTL，严格按完整 Cookie 指纹隔离）。
     * 通过 [DocumentHtmlCache.allowsPrivateShortCache] 放行 FA 站点的 `Cache-Control: no-cache`
     * 私有短窗复用（仅 `no-store` / `max-age=0` / 门页 / 登录重定向禁止写入），收藏/关注/
     * 下拉刷新/登出显式驱逐。
     */
    private val documentCache = DocumentHtmlCache()

    /** URL + 会话指纹级在途请求折叠：并发打开同一画廊/文件夹/作品页仅发 1 次网络往返。 */
    private val flightScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchSingleFlight = SingleFlight(flightScope)

    /** 单个文档正文的解码上限（实测 view/1/ 为 2,043,981 字节，留足余量）。 */
    private const val MAX_DOCUMENT_BYTES = 4 * 1024 * 1024

    /** HTML 体积超过该阈值时把 CPU 密集的 Jsoup HTML5 分词移至 [Dispatchers.Default]，避免阻塞 IO 线程池。 */
    private const val LARGE_HTML_PARSE_THRESHOLD = 48_000

    private val WATCH_SLUG_REGEX = Regex("""/(?:un)?watch/([^/?#]+)/?""")
    private val FAV_ID_REGEX = Regex("""/(?:un)?fav/(\d+)/?""")
    private val DATED_AVATAR_PATH_REGEX =
        Regex("""^https?://a\.furaffinity\.net/\d{8}/[^/?#]+$""", RegexOption.IGNORE_CASE)
    private val NUMBERED_AVATAR_PATH_REGEX =
        Regex("""^(https?://a\.furaffinity\.net)/\d+/([^/?#]+)$""", RegexOption.IGNORE_CASE)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 24
            })
            .followRedirects(true)
            .followSslRedirects(true)
            // 页面抓取失败自动重试（含 0ms 过期连接快重与 CrawlerBodyLimitException 熔断）
            .addInterceptor(RetryInterceptor())
            // 文档车道节流 + 前后台优先级调度：RetryInterceptor 在外层，每次重试重新取许可
            .addInterceptor(ThrottleInterceptor(lane = ScrapeThrottle.Lane.DOCUMENT))
            // 最内层统一传输底座：Android 14+ 原生 HTTP/3 QUIC，其余回落 OkHttp + Zstd/Br/Gzip + 共享 DNS/池
            .also { ScraperTransport.install(it) }
            .build()
    }

    /** 共享传输底座的大文件抓取客户端（用于 10MB+ PDF/GIF 原件）。 */
    private val largeBinaryClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** 有界读取流（二进制链路沿用，保留给既有调用点与单测）。 */
    internal fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        if (maxBytes <= 0) return ByteArray(0)
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun cacheUserFolders(username: String, folders: List<GalleryFolder>, sessionKey: String) {
        if (folders.isEmpty()) return
        userFoldersCache[userFolderKey(username, sessionKey)] = folders
    }

    private fun userFolderKey(username: String, sessionKey: String): String =
        username.lowercase(Locale.ROOT) + "|" + sessionKey

    private fun sessionFingerprint(forceNsfw: Boolean? = null): String =
        DocumentHtmlCache.keyFor(FA_BASE, getCookiesString(forceNsfw)).substringBefore('|')

    fun init(context: Context) {
        FurSession.init(context)
    }

    fun isLoggedIn(): Boolean = FurSession.isLoggedIn()

    fun getUsername(): String = FurSession.getUsername()

    fun setUsername(name: String) {
        FurSession.setUsername(name)
    }

    fun getCookiesString(forceNsfw: Boolean? = null): String =
        FurSession.getCookiesString(forceNsfw)

    fun dropStaleCfSessionCookies() {
        FurSession.dropStaleCfSessionCookies()
    }

    /** CF 验证通过后驱逐全链路连接池与原生 HTTP/3 引擎，避免旧连接带着被拒历史持续 403。 */
    fun evictConnectionPool() {
        runCatching {
            ScraperTransport.evictAll()
            httpClient.connectionPool.evictAll()
            AppLog.debug("FurScraper", "Scraper connection pool evicted")
        }
    }

    fun setCookiesFromWebView(cookiesString: String) {
        FurSession.setCookiesFromWebView(cookiesString)
    }

    fun clearSession() {
        FurSession.clearSession()
        latestNextUrl = null
        watchlistNextUrl = null
        browseNextUrl = null
        searchNextUrl = null
        galleryNextUrls.clear()
        scrapsNextUrls.clear()
        favoritesNextUrls.clear()
        folderNextUrls.clear()
        userFoldersCache.clear()
        journalsNextUrls.clear()
        documentCache.clear()
    }

    fun resolveAvatarUrl(rawSrc: String?, fallbackUsername: String): String {
        val trimmed = rawSrc?.trim().orEmpty()
        val normalized = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$FA_BASE$trimmed"
            else -> trimmed
        }
        val slug = FurSession.canonicalFaSlug(fallbackUsername)
        if (normalized.startsWith("http://", true) || normalized.startsWith("https://", true)) {
            if (DATED_AVATAR_PATH_REGEX.matches(normalized) && slug.isNotEmpty()) {
                return "https://a.furaffinity.net/$slug.gif"
            }
            return normalized
        }
        return if (slug.isNotEmpty()) "https://a.furaffinity.net/$slug.gif" else ""
    }

    fun avatarFallbackUrl(url: String): String? {
        val clean = url.substringBefore('#').substringBefore('?').trim()
        val m = NUMBERED_AVATAR_PATH_REGEX.find(clean) ?: return null
        val fallback = "${m.groupValues[1]}/${m.groupValues[2]}"
        return fallback.takeIf { !it.equals(clean, ignoreCase = true) }
    }

    private suspend fun parseHtml(html: String): Document =
        if (html.length >= LARGE_HTML_PARSE_THRESHOLD) {
            withContext(Dispatchers.Default) { Jsoup.parse(html, FA_BASE) }
        } else {
            Jsoup.parse(html, FA_BASE)
        }

    private suspend fun fetchDocument(
        url: String,
        forceNsfw: Boolean? = null,
        forceRefresh: Boolean = false
    ): Document {
        val priority = currentScrapePriority()
        val html = withContext(Dispatchers.IO) {
            val cookieHeader = getCookiesString(forceNsfw)
            val cacheKey = DocumentHtmlCache.keyFor(url, cookieHeader)
            if (!forceRefresh) {
                val cached = documentCache.get(cacheKey, DocumentHtmlCache.ttlMsFor(url))
                if (cached != null) {
                    AppLog.debug(
                        "HttpScraper",
                        "HTTP document memory-cache HIT (${cached.length} chars) $url"
                    )
                    lastFetchedPageUrl = url
                    return@withContext cached
                }
            }
            val fetchBlock: suspend () -> String = {
                withCfGuard(url) {
                    fetchHtmlFromNetwork(
                        url = url,
                        cookieHeader = cookieHeader,
                        cacheKey = cacheKey,
                        priority = priority
                    )
                }
            }
            if (forceRefresh) {
                fetchBlock()
            } else {
                fetchSingleFlight.run(cacheKey, fetchBlock)
            }
        }
        return parseHtml(html)
    }

    private suspend fun fetchHtmlFromNetwork(
        url: String,
        cookieHeader: String,
        cacheKey: String,
        priority: ScrapeThrottle.Priority
    ): String {
        val previousPage = lastFetchedPageUrl
        val reqBuilder = Request.Builder()
            .url(url)
            .tag(ScrapeThrottle.Priority::class.java, priority)
            .header("User-Agent", USER_AGENT)
            .header("Referer", refererFor(url))
        FurHeaders.applyDocumentHints(reqBuilder, sameSiteNavigation = previousPage != null && previousPage != url)

        val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
        if (cookieHeader.isNotEmpty() && FaMediaClient.isFaHost(host)) {
            reqBuilder.header("Cookie", cookieHeader)
        }

        val startedAt = System.currentTimeMillis()
        val snapshot = httpClient.newCall(reqBuilder.build()).awaitUse { response ->
            val bodyText = response.body.readBoundedText(MAX_DOCUMENT_BYTES)
            val elapsedMs = System.currentTimeMillis() - startedAt
            val landedUrl = response.request.url.toString()
            val hdrs = LogHttpSummary.formatResponseHeaders(response)

            if (landedUrl.contains("/login")) {
                AppLog.warning("FurScraper", "Redirected to /login (session missing or expired) url=$landedUrl")
            }

            when (classifyCloudflare(response.code, bodyText, response.header("Cf-Mitigated"))) {
                CloudflareVerdict.CHALLENGE -> {
                    AppLog.warning(
                        "HttpScraper",
                        "CF CHALLENGE HTTP ${response.code} (${elapsedMs}ms) $landedUrl headers=[$hdrs]"
                    )
                    throw CloudflareChallengeException(landedUrl)
                }
                CloudflareVerdict.BLOCK -> {
                    AppLog.error(
                        "HttpScraper",
                        "CF BLOCK HTTP ${response.code} (${elapsedMs}ms) $landedUrl headers=[$hdrs]"
                    )
                    throw CloudflareBlockedException(landedUrl, response.code)
                }
                CloudflareVerdict.NONE -> Unit
            }

            if (!response.isSuccessful) {
                AppLog.warning(
                    "HttpScraper",
                    "HTTP ${response.code} (${elapsedMs}ms) $landedUrl headers=[$hdrs]"
                )
                throw HttpStatusException(response.code, landedUrl)
            }

            AppLog.debug(
                "HttpScraper",
                "HTTP ${response.code} ${response.protocol} (${elapsedMs}ms) bytes=${bodyText.length} prio=$priority $landedUrl headers=[$hdrs]"
            )
            lastFetchedPageUrl = landedUrl
            val cacheControl = response.headers.values("Cache-Control").joinToString(", ")
            val pragma = response.headers.values("Pragma").joinToString(", ")
            val directive = DocumentHtmlCache.cacheDirective(cacheControl, pragma)
            val maxAgeMs = DocumentHtmlCache.maxAgeMsOf(cacheControl)
            CacheSnapshot(bodyText, landedUrl, directive, maxAgeMs)
        }

        val html = snapshot.html
        val mayBeGuestGate = html.contains("registered users only", ignoreCase = true)
        val confirmedGuestGate = mayBeGuestGate && FaHtmlParsers.isGuestGate(Jsoup.parse(html, FA_BASE))
        val gateLike = responseHadLogin(snapshot.finalUrl) || confirmedGuestGate ||
            (html.contains("System Message") && html.contains("Guest"))
        val allowPrivateCache = DocumentHtmlCache.allowsPrivateShortCache(snapshot.directive, snapshot.maxAgeMs)
        when {
            !allowPrivateCache -> {
                documentCache.removeMatching {
                    DocumentHtmlCache.urlOfKey(it) == DocumentHtmlCache.normalizeUrl(url)
                }
            }
            !gateLike -> documentCache.put(cacheKey, html, snapshot.maxAgeMs)
        }
        return html
    }

    private data class CacheSnapshot(
        val html: String,
        val finalUrl: String,
        val directive: Cacheability,
        val maxAgeMs: Long?
    )

    private fun htmlCacheEvictUserPages(actionUrl: String) {
        val match = WATCH_SLUG_REGEX.find(actionUrl) ?: return
        val slug = match.groupValues[1]
        val needle = DocumentHtmlCache.normalizeUrl("$FA_BASE/user/$slug/")
        documentCache.removeMatching { DocumentHtmlCache.urlOfKey(it).startsWith(needle) }
    }

    private fun htmlCacheEvictViewPages(actionUrl: String) {
        val match = FAV_ID_REGEX.find(actionUrl) ?: return
        val viewNeedle = DocumentHtmlCache.normalizeUrl("$FA_BASE/view/${match.groupValues[1]}/")
        val myFavPrefix = getUsername().takeIf { it.isNotEmpty() }?.let {
            DocumentHtmlCache.normalizeUrl("$FA_BASE/favorites/$it/")
        }
        documentCache.removeMatching { key ->
            val u = DocumentHtmlCache.urlOfKey(key)
            u.startsWith(viewNeedle) || (myFavPrefix != null && u.startsWith(myFavPrefix))
        }
    }

    private fun responseHadLogin(finalUrl: String): Boolean =
        runCatching { URI(finalUrl).path.orEmpty() }.getOrDefault(finalUrl).contains("/login")

    private fun refererFor(url: String): String {
        val prev = lastFetchedPageUrl
        if (prev != null && prev != url) return prev
        return "$FA_BASE/"
    }

    @Volatile
    private var lastFetchedPageUrl: String? = null

    private suspend fun <T> withCfGuard(url: String, block: suspend () -> T): T {
        val startedAt = System.currentTimeMillis()
        try {
            return block()
        } catch (e: CloudflareChallengeException) {
            AppLog.warning("FurScraper", "CF challenge hit for $url; waiting for single-flight verification")
            val passed = CloudflareGate.acquireAndAwait(
                url = e.pageUrl.ifBlank { url },
                requestStartedAtMs = startedAt,
                allowInteractive = true
            )
            if (!passed) {
                AppLog.warning("FurScraper", "CF verification aborted or in cooldown for $url")
                throw e
            }
            AppLog.info("FurScraper", "CF verification passed; evicting pool and retrying once for $url")
            evictConnectionPool()
            return block()
        }
    }

    suspend fun verifyLoginAndGetUsername(): String? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/", forceRefresh = true)
            val name = FaHtmlParsers.extractLoggedInUsername(doc)
            if (!name.isNullOrEmpty()) {
                AppLog.debug("FurScraper", "Verified login, username=$name")
                FurSession.markLoggedIn(name)
            } else {
                AppLog.warning("FurScraper", "Could not find username on home page")
            }
            FurSession.getUsername().ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "verifyLogin error: ${e.message}")
            null
        }
    }

    suspend fun login(user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val loginClient = httpClient.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()

            val html = loginClient.newCall(
                Request.Builder()
                    .url("$FA_BASE/login/")
                    .header("User-Agent", USER_AGENT)
                    .also { FurHeaders.applyDocumentHints(it) }
                    .build()
            ).awaitUse { it.body.readBoundedText(MAX_DOCUMENT_BYTES) }
            if (html.isEmpty()) return@withContext Result.failure(Exception("Empty response"))

            val doc = Jsoup.parse(html)
            val csrfToken = doc.selectFirst("input[name=\"csrf_token\"]")?.attr("value") ?: ""
            if (csrfToken.isEmpty()) {
                return@withContext Result.failure(Exception("Could not find login form."))
            }

            val (respHtml, respUrl) = loginClient.newCall(
                Request.Builder()
                    .url("$FA_BASE/login/")
                    .post(
                        FormBody.Builder()
                            .add("action", "login")
                            .add("retard_language", "en")
                            .add("username", user)
                            .add("password", pass)
                            .add("csrf_token", csrfToken)
                            .build()
                    )
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "$FA_BASE/login/")
                    .also { FurHeaders.applyFormHints(it) }
                    .build()
            ).awaitUse { it.body.readBoundedText(MAX_DOCUMENT_BYTES) to it.request.url.toString() }

            if (respUrl.contains("login") &&
                (respHtml.contains("Login to access") || respHtml.contains("Invalid username"))
            ) {
                val msg = when {
                    respHtml.contains("Incorrect Password") -> "Incorrect password"
                    respHtml.contains("Invalid username") -> "Invalid username"
                    else -> "Login failed. Check your credentials."
                }
                return@withContext Result.failure(Exception(msg))
            }

            FurSession.markLoggedIn(user)
            documentCache.clear()
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(Exception("Login error: ${e.message}"))
        }
    }

    suspend fun getLatestPage(page: Int = 1): List<Submission> =
        getLatestPageWithPagination(page).submissions

    suspend fun getLatestPageWithPagination(
        page: Int = 1,
        cursorUrl: String? = null,
        perPage: Int = com.furay.app.data.SEARCH_PAGE_SIZE
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        try {
            val safePerPage = SearchFilters.PERPAGE_CHOICES.minByOrNull { kotlin.math.abs(it - perPage) }
                ?: SearchFilters.PERPAGE_MAX
            val url = if (page <= 1) {
                "$FA_BASE/msg/submissions/new@$safePerPage"
            } else {
                cursorUrl ?: latestNextUrl ?: return@withContext GalleryPagePayload(page, emptyList())
            }
            val doc = fetchDocument(url)
            val items = FaHtmlParsers.parseMessageCenterSubmissions(doc)
            val meta = FaGalleryPaginationParser.parseMessageCenterPagination(doc, page, items.size)
            latestNextUrl = meta.nextUrl

            GalleryPagePayload(
                page = page.coerceAtLeast(1),
                submissions = items,
                rawCount = items.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getLatestPage error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(page.coerceAtLeast(1), emptyList())
        }
    }

    suspend fun getBrowsePage(
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): List<Submission> = getBrowsePageWithPagination(page, filters).submissions

    suspend fun getBrowsePageWithPagination(
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        try {
            val effectivePage = page.coerceAtLeast(1)
            val full = filters.toBrowseFilters(nsfwEnabled = true)
            // FA `/browse/` 收到非空 gender 参数时会 302 跳转到 `/search/` 并丢弃 page/perpage；
            // 直接走等价 `/search/` 请求既省一次跳转又能由服务端完整应用性别、排序、时间范围与内容类型。
            if (full.genders.isNotEmpty()) {
                return@withContext searchWithPagination(
                    query = "",
                    page = effectivePage,
                    filters = full.toBrowseGenderSearchFilters()
                )
            }
            val norm = full.toBrowseOnlyFilters()
            val url = norm.toFaBrowseUrl(effectivePage)
            val forceNsfw = norm.ratingAdult || norm.ratingMature
            val doc = fetchDocument(url, forceNsfw)
            val items = FaHtmlParsers.parseSearchResults(doc)
            val meta = FaGalleryPaginationParser.parseBrowsePagination(doc, effectivePage, items.size)
            GalleryPagePayload(
                page = effectivePage,
                submissions = items,
                rawCount = items.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getBrowsePage error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(page.coerceAtLeast(1), emptyList())
        }
    }

    suspend fun fetchSiteBannerUrl(): String? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/")
            FaHtmlParsers.parseSiteBannerUrl(doc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.warning("FurScraper", "fetchSiteBannerUrl error: ${e.javaClass.simpleName}")
            null
        }
    }

    suspend fun search(
        query: String,
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): SearchResult {
        val payload = searchWithPagination(query, page, filters)
        return SearchResult(
            submissions = payload.submissions,
            stats = payload.searchStats
        )
    }

    suspend fun searchWithPagination(
        query: String,
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        val qs = filters.buildSearchForm(query, effectivePage)
            .joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
            }

        val forceNsfw = filters.ratingAdult || filters.ratingMature
        val doc = fetchDocument("$FA_BASE/search/?$qs", forceNsfw)

        val items = FaHtmlParsers.parseSearchResults(doc)
        val stats = SearchQueryStatsParser.parse(doc.selectFirst("#query-stats"))
        val meta = FaGalleryPaginationParser.parseSearchPagination(
            doc = doc,
            currentPage = effectivePage,
            perPage = filters.perpage,
            stats = stats,
            rawItemCount = items.size
        )
        searchNextUrl = if (meta.hasNext) "has_next" else null

        GalleryPagePayload(
            page = effectivePage,
            submissions = items,
            rawCount = items.size,
            hasNext = meta.hasNext,
            hasPrev = meta.hasPrev,
            searchStats = stats
        )
    }

    suspend fun getSubmissionDetails(submissionId: String, loadStoryText: Boolean = true): Submission? =
        withContext(Dispatchers.IO) {
            try {
                val doc = fetchDocument("$FA_BASE/view/$submissionId/")
                val parsed = FaDetailParsers.parseSubmissionDetail(doc, submissionId)
                if (loadStoryText && parsed.fileExt == "txt" && parsed.fileUrl.isNotEmpty()) {
                    parsed.copy(storyText = fetchText(parsed.fileUrl))
                } else {
                    parsed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CloudflareBlockedException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("FurScraper", "getSubmissionDetails error: ${e.message}")
                null
            }
        }

    suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val bytes = fetchBinary(url, maxBytes = 2_000_000) ?: return@withContext ""
        decodeText(bytes)
    }

    suspend fun fetchBinary(url: String, maxBytes: Int = 20_000_000): ByteArray? =
        try {
            val priority = currentScrapePriority()
            withCfGuard(url) {
                withContext(Dispatchers.IO) {
                    val urlHost = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .tag(ScrapeThrottle.Priority::class.java, priority)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", "$FA_BASE/")
                    FurHeaders.applyMediaHints(reqBuilder, sameSite = FaMediaClient.isSameSiteFaHost(urlHost))
                    if (FaMediaClient.isFaHost(urlHost)) {
                        val cookies = getCookiesString()
                        if (cookies.isNotEmpty()) reqBuilder.header("Cookie", cookies)
                    }
                    val startedAt = System.currentTimeMillis()
                    val binaryClient = if (maxBytes > 10_000_000) largeBinaryClient else httpClient
                    binaryClient.newCall(reqBuilder.build()).awaitUse { response ->
                        val elapsedMs = System.currentTimeMillis() - startedAt
                        val hdrs = LogHttpSummary.formatResponseHeaders(response)
                        val mitigated = response.header("Cf-Mitigated")
                        val contentType = response.header("Content-Type").orEmpty()
                        if (mitigated.equals("challenge", ignoreCase = true) ||
                            (response.code in listOf(403, 503) &&
                                !contentType.startsWith("image/", ignoreCase = true) &&
                                isCloudflareChallenge(response.code, response.peekBody(16_384).string(), mitigated))
                        ) {
                            AppLog.warning(
                                "HttpScraper",
                                "fetchBinary CF CHALLENGE HTTP ${response.code} (${elapsedMs}ms) $url headers=[$hdrs]"
                            )
                            throw CloudflareChallengeException("$FA_BASE/")
                        }
                        if (!response.isSuccessful) {
                            AppLog.warning(
                                "HttpScraper",
                                "fetchBinary HTTP ${response.code} (${elapsedMs}ms) $url headers=[$hdrs]"
                            )
                            return@awaitUse null
                        }
                        val body = response.body
                        val declaredLen = body.contentLength()
                        if (declaredLen > maxBytes) {
                            AppLog.warning("HttpScraper", "fetchBinary skipped: contentLength=$declaredLen > $maxBytes ($url)")
                            return@awaitUse null
                        }
                        val bytes = body.byteStream().use { readBoundedBytes(it, maxBytes) }
                        if (bytes == null) {
                            AppLog.warning("HttpScraper", "fetchBinary dropped: streamed bytes > $maxBytes ($url)")
                            null
                        } else {
                            AppLog.debug(
                                "HttpScraper",
                                "fetchBinary HTTP ${response.code} (${elapsedMs}ms) bytes=${bytes.size} $url headers=[$hdrs]"
                            )
                            bytes
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.warning("FurScraper", "fetchBinary failed: ${e.javaClass.simpleName}")
            null
        }

    private fun decodeText(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        String(bytes, Charset.forName("windows-1252"))
    }

    suspend fun getWatchlistPage(page: Int = 1): List<Submission> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) "$FA_BASE/msg/submissions/new@72" else watchlistNextUrl ?: return@withContext emptyList()
            val doc = fetchDocument(url)
            val nextButton = doc.getElementsByTag("a").firstOrNull {
                it.text().contains("Next", ignoreCase = true) && it.attr("href").contains("~")
            }
            watchlistNextUrl = nextButton?.attr("href")?.let { "$FA_BASE$it" }
            FaHtmlParsers.parseMessageCenterSubmissions(doc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getWatchlistPage error: ${e.message}")
            emptyList()
        }
    }

    fun clearUserPagination(username: String) {
        galleryNextUrls.remove(username)
        scrapsNextUrls.remove(username)
        favoritesNextUrls.remove(username)
        journalsNextUrls.remove(username)
        folderNextUrls.removeKeysIf { it.startsWith("$username:") }
        userFoldersCache.removeKeysIf { it.startsWith(userFolderPrefix(username)) }
        val galleryPrefix = DocumentHtmlCache.normalizeUrl("$FA_BASE/gallery/$username/")
        val scrapsPrefix = DocumentHtmlCache.normalizeUrl("$FA_BASE/scraps/$username/")
        val favsPrefix = DocumentHtmlCache.normalizeUrl("$FA_BASE/favorites/$username/")
        val userPrefix = DocumentHtmlCache.normalizeUrl("$FA_BASE/user/$username/")
        documentCache.removeMatching { key ->
            val u = DocumentHtmlCache.urlOfKey(key)
            u.startsWith(galleryPrefix) || u.startsWith(scrapsPrefix) ||
                u.startsWith(favsPrefix) || u.startsWith(userPrefix)
        }
    }

    private fun userFolderPrefix(username: String): String = username.lowercase(Locale.ROOT) + "|"

    suspend fun getUserGalleryFolder(
        username: String,
        folder: GalleryFolder,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): List<Submission> = getUserGalleryFolderWithPagination(username, folder, page, forceNsfw).submissions

    suspend fun getUserGalleryFolderWithPagination(
        username: String,
        folder: GalleryFolder,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        try {
            val baseHref = folder.href.trimEnd('/')
            val pathUrl = if (effectivePage <= 1) "$baseHref/" else "$baseHref/$effectivePage/"
            val url = FaGalleryPaginationParser.absoluteFaUrl(pathUrl)
            val doc = fetchDocument(url, forceNsfw)
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()

            val ownerName = FaHtmlParsers.extractGalleryOwnerDisplayName(doc, username)
            val items = FaHtmlParsers.parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
            val meta = FaGalleryPaginationParser.parsePathPagination(doc, "/gallery/", effectivePage, items.size)
            val key = "$username:${folder.id}"
            if (meta.nextUrl != null) {
                folderNextUrls[key] = meta.nextUrl
            } else {
                folderNextUrls.remove(key)
            }
            GalleryPagePayload(
                page = effectivePage,
                submissions = items,
                rawCount = items.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getUserGalleryFolder error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    suspend fun getUserGallery(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Submission> =
        getUserGalleryWithPagination(username, page, forceNsfw).submissions

    suspend fun getUserGalleryWithPagination(
        username: String,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        try {
            val url = if (effectivePage <= 1) {
                "$FA_BASE/gallery/$username/"
            } else {
                "$FA_BASE/gallery/$username/$effectivePage/"
            }
            val sessionKey = sessionFingerprint(forceNsfw)
            val doc = fetchDocument(url, forceNsfw)
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()

            if (effectivePage == 1) {
                cacheUserFolders(username, FaHtmlParsers.parseGalleryFolders(doc), sessionKey)
            }

            val ownerName = FaHtmlParsers.extractGalleryOwnerDisplayName(doc, username)
            val items = FaHtmlParsers.parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
            val meta = FaGalleryPaginationParser.parsePathPagination(doc, "/gallery/", effectivePage, items.size)
            if (meta.nextUrl != null) {
                galleryNextUrls[username] = meta.nextUrl
            } else {
                galleryNextUrls.remove(username)
            }

            GalleryPagePayload(
                page = effectivePage,
                submissions = items,
                rawCount = items.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getUserGallery error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    suspend fun getUserGalleryFolders(username: String, forceNsfw: Boolean? = null): List<GalleryFolder> = withContext(Dispatchers.IO) {
        val sessionKey = sessionFingerprint(forceNsfw)
        userFoldersCache[userFolderKey(username, sessionKey)]?.let { return@withContext it }
        try {
            val doc = fetchDocument("$FA_BASE/gallery/$username/", forceNsfw)
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()
            val folders = FaHtmlParsers.parseGalleryFolders(doc)
            cacheUserFolders(username, folders, sessionKey)
            folders
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getUserGalleryFolders error: ${e.message}")
            emptyList()
        }
    }

    suspend fun getUserScraps(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Submission> =
        getUserScrapsWithPagination(username, page, forceNsfw).submissions

    suspend fun getUserScrapsWithPagination(
        username: String,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        try {
            val url = if (effectivePage <= 1) {
                "$FA_BASE/scraps/$username/"
            } else {
                "$FA_BASE/scraps/$username/$effectivePage/"
            }
            val doc = fetchDocument(url, forceNsfw)
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()

            val ownerName = FaHtmlParsers.extractGalleryOwnerDisplayName(doc, username)
            val items = FaHtmlParsers.parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
            val meta = FaGalleryPaginationParser.parsePathPagination(doc, "/scraps/", effectivePage, items.size)
            if (meta.nextUrl != null) {
                scrapsNextUrls[username] = meta.nextUrl
            } else {
                scrapsNextUrls.remove(username)
            }

            GalleryPagePayload(
                page = effectivePage,
                submissions = items,
                rawCount = items.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getUserScraps error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    suspend fun getUserJournals(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Journal> =
        withContext(Dispatchers.IO) {
            try {
                val url = if (page == 1) {
                    "$FA_BASE/journals/$username/"
                } else {
                    journalsNextUrls[username] ?: return@withContext emptyList()
                }
                val doc = fetchDocument(url, forceNsfw)
                val (journals, nextUrl) = FaHtmlParsers.parseUserJournalsPage(doc)
                if (nextUrl != null) {
                    journalsNextUrls[username] = nextUrl
                } else {
                    journalsNextUrls.remove(username)
                }
                journals
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("FurScraper", "getUserJournals error: ${e.message}")
                emptyList()
            }
        }

    suspend fun getJournalDetails(journalId: String): Journal? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/journal/$journalId/")
            FaDetailParsers.parseJournalDetails(doc, journalId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getJournalDetails error: ${e.message}")
            null
        }
    }

    suspend fun getUserFavorites(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Submission> =
        getUserFavoritesWithPagination(username, page, forceNsfw = forceNsfw).submissions

    suspend fun getUserFavoritesWithPagination(
        username: String,
        page: Int = 1,
        cursorUrl: String? = null,
        forceNsfw: Boolean? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        try {
            val url = if (effectivePage <= 1) {
                "$FA_BASE/favorites/$username/"
            } else {
                cursorUrl ?: favoritesNextUrls[username] ?: return@withContext GalleryPagePayload(effectivePage, emptyList())
            }
            val doc = fetchDocument(url, forceNsfw)
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()

            val results = FaHtmlParsers.parseSearchResults(doc)
            val meta = FaGalleryPaginationParser.parsePathPagination(doc, "/favorites/", effectivePage, results.size)
            if (meta.nextUrl != null) {
                favoritesNextUrls[username] = meta.nextUrl
            } else {
                favoritesNextUrls.remove(username)
            }
            GalleryPagePayload(
                page = effectivePage,
                submissions = results,
                rawCount = results.size,
                hasNext = meta.hasNext,
                hasPrev = meta.hasPrev,
                nextUrl = meta.nextUrl,
                prevUrl = meta.prevUrl
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("FurScraper", "getUserFavorites error: ${e.message}")
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    fun getImageUrl(url: String): String {
        if (url.startsWith("http")) return url
        return "$FA_BASE$url"
    }

    suspend fun getUserProfile(username: String): UserProfile = withContext(Dispatchers.IO) {
        val cleanUsername = username.trim().trimStart('~', '!', '@')
        val doc = try {
            fetchDocument("$FA_BASE/user/$cleanUsername/")
        } catch (e: HttpStatusException) {
            val slug = FurSession.canonicalFaSlug(cleanUsername)
            if (e.statusCode == 404 && slug.isNotEmpty() && slug != cleanUsername) {
                fetchDocument("$FA_BASE/user/$slug/")
            } else {
                throw e
            }
        }
        if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()
        FaDetailParsers.parseUserProfile(doc, username, cleanUsername)
    }

    suspend fun toggleWatch(watchUrl: String): Boolean = withCfGuard(watchUrl) {
        withContext(Dispatchers.IO) {
            val reqBuilder = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "$FA_BASE/")
            FurHeaders.applyFormHints(reqBuilder)
            val watchHost = runCatching { URI(watchUrl).host.orEmpty() }.getOrDefault("")
            if (FaMediaClient.isFaHost(watchHost)) {
                val cookies = getCookiesString()
                if (cookies.isNotEmpty()) reqBuilder.header("Cookie", cookies)
            }
            httpClient.newCall(reqBuilder.build()).awaitUse { response ->
                val body = response.body.readBoundedText(MAX_DOCUMENT_BYTES)
                val finalUrl = response.request.url.toString()
                val hdrs = LogHttpSummary.formatResponseHeaders(response)
                if (classifyCloudflare(response.code, body, response.header("Cf-Mitigated")) == CloudflareVerdict.CHALLENGE) {
                    AppLog.warning("HttpScraper", "toggleWatch CF CHALLENGE HTTP ${response.code} $finalUrl headers=[$hdrs]")
                    throw CloudflareChallengeException(finalUrl)
                }
                val ok = response.isSuccessful && !response.request.url.encodedPath.contains("/login/")
                if (ok) {
                    documentCache.removeUrl("$FA_BASE/")
                    htmlCacheEvictUserPages(watchUrl)
                    AppLog.info("HttpScraper", "toggleWatch HTTP ${response.code} ok ($finalUrl) headers=[$hdrs]")
                } else {
                    AppLog.warning("HttpScraper", "toggleWatch failed HTTP ${response.code} finalUrl=$finalUrl headers=[$hdrs]")
                }
                ok
            }
        }
    }

    suspend fun toggleFavorite(favUrl: String): Boolean = withCfGuard(favUrl) {
        withContext(Dispatchers.IO) {
            val reqBuilder = Request.Builder()
                .url(favUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "$FA_BASE/")
            FurHeaders.applyFormHints(reqBuilder)
            val favHost = runCatching { URI(favUrl).host.orEmpty() }.getOrDefault("")
            if (FaMediaClient.isFaHost(favHost)) {
                val cookies = getCookiesString()
                if (cookies.isNotEmpty()) reqBuilder.header("Cookie", cookies)
            }
            httpClient.newCall(reqBuilder.build()).awaitUse { response ->
                val body = response.body.readBoundedText(MAX_DOCUMENT_BYTES)
                val finalUrl = response.request.url.toString()
                val hdrs = LogHttpSummary.formatResponseHeaders(response)
                if (classifyCloudflare(response.code, body, response.header("Cf-Mitigated")) == CloudflareVerdict.CHALLENGE) {
                    AppLog.warning("HttpScraper", "toggleFavorite CF CHALLENGE HTTP ${response.code} $finalUrl headers=[$hdrs]")
                    throw CloudflareChallengeException(finalUrl)
                }
                val ok = response.isSuccessful && !response.request.url.encodedPath.contains("/login/")
                if (ok) {
                    htmlCacheEvictViewPages(favUrl)
                    AppLog.info("HttpScraper", "toggleFavorite HTTP ${response.code} ok ($finalUrl) headers=[$hdrs]")
                } else {
                    AppLog.warning("HttpScraper", "toggleFavorite failed HTTP ${response.code} finalUrl=$finalUrl headers=[$hdrs]")
                }
                ok
            }
        }
    }

    suspend fun getWatchlistBy(username: String, page: Int = 1): Pair<List<WatchlistUser>, Boolean> =
        withContext(Dispatchers.IO) {
            val doc = fetchDocument("$FA_BASE/watchlist/by/$username?page=$page")
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()
            FaHtmlParsers.parseWatchlistPage(doc, "by")
        }

    suspend fun getWatchlistTo(username: String, page: Int = 1): Pair<List<WatchlistUser>, Boolean> =
        withContext(Dispatchers.IO) {
            val doc = fetchDocument("$FA_BASE/watchlist/to/$username?page=$page")
            if (FaHtmlParsers.isGuestGate(doc)) throw GuestBlockedException()
            FaHtmlParsers.parseWatchlistPage(doc, "to")
        }
}
