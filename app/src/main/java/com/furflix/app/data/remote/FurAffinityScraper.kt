package com.furflix.app.data.remote

import android.content.Context
import android.util.Log
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.log.LogHttpSummary
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.Comment
import com.furflix.app.data.model.GalleryFolder
import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Journal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * FA 的“仅注册用户可见”门页：所有者把用户页/画廊/Scraps 设为登录可见，
 * 非浏览器指纹的请求未带有效会话时 FA 会返回 System Message 门页而非内容。
 * 抛出后由 ViewModel 转成“登录后可见”提示，且不得写入任何分页/文件夹缓存。
 */
class GuestBlockedException(message: String = "Guest gate page") : Exception(message)

/** 图片类 URL 判据：用于判断"派生封面能否当图渲染"（音频/文档类会落成原件直链）。 */
private val IMAGE_URL_REGEX = Regex(
    "\\.(jpe?g|png|gif|webp|avif|bmp)([?#]|$)",
    RegexOption.IGNORE_CASE
)

/** 原件直链里"上传时间戳"那一段：`.../music/1792030318/1791988079.xxx.mp3` → 1792030318 */
private val FILE_TS_REGEX = Regex("/(\\d{9,})/[^/]*$")

/**
 * 由作品号 + 原件直链推导作品缩略图地址。
 *
 * FA 的缩略图地址形如 `t.furaffinity.net/<postId>@<tier>-<uploadTs>.jpg`，而
 * **`<uploadTs>` 正是原件直链里类型目录之后的那一段**。两个实测样本：
 *  - `/art/dragons-and-drawings/music/1792030318/1791988079.….mp3`
 *    ↔ `t.furaffinity.net/66696429@200-1792030318.jpg`
 *  - `/art/grgle/music/1664406930/1664406930.….mp3`
 *    ↔ `t.furaffinity.net/49183907@600-1664406930.jpg`
 *
 * 这条推导是音频/文档/Flash 类作品拿到封面的可靠兜底：这类作品的 fullImageUrl 会落成
 * 原件直链（不能当图渲染），而**详情页对没有封面的作品不给封面**（og:image 会回落成
 * 站点 logo 横幅，实测 /view/66696429/）。
 */
fun faDerivedThumbnailUrl(postId: String, fileUrl: String): String? {
    if (postId.isBlank()) return null
    val ts = FILE_TS_REGEX.find(fileUrl)?.groupValues?.get(1) ?: return null
    return "https://t.furaffinity.net/$postId@300-$ts.jpg"
}

object FurAffinityScraper {

    // 会话与 cookie 管理已抽至 FurSession(REFACTOR-004):本对象只做抓取与解析,
    // 下列委托方法保持既有调用方(FurRepository / DownloadManager /
    // ImageLoaderFactory / MainViewModel)签名不变。

    // UA 全链路单一来源（UserAgent）：设备真实 WebView UA。cf_clearance 按 UA
    // 绑定校验，抓取与验证两链路必须同 UA，否则验证通过后重试仍被拒、验证
    // 对话框循环弹出（2026-10-08 实机事故）；解析层以该 UA 下 FA 的实际形态为准。
    // requestUa() 在复用窗口内锁定签发 clearance 的那个 UA（弱网/多 WebView 时序防漂移）。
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
    private val galleryNextUrls = ConcurrentHashMap<String, String>()
    private val scrapsNextUrls = ConcurrentHashMap<String, String>()
    private val favoritesNextUrls = ConcurrentHashMap<String, String>()

    /** 用户画廊文件夹缓存（侧栏解析结果；键 = 小写 username + 会话指纹，空结果不落缓存）。 */
    private val userFoldersCache = ConcurrentHashMap<String, List<GalleryFolder>>()
    private val journalsNextUrls = ConcurrentHashMap<String, String>()

    /**
     * 页面级**内存** HTML 缓存（LRU + 按页面类型分档 TTL）。
     *
     * 原先这里是 8MB 的 OkHttp 磁盘 `Cache`，注释声称「FA 的 HTML 带 ETag / Last-Modified」。
     * 2026-12 实测七类文档页的响应头：`ETag` 全为 null、`Last-Modified` 全为 null、
     * `Cache-Control: no-cache`、`Content-Length` 全为 null（chunked）、
     * `Cf-Cache-Status: DYNAMIC`。没有验证器也没有新鲜期，磁盘 Cache **一次命中都
     * 不可能发生**，只会把每个页面完整写盘再完整读回。连续两次 `browse/` 实测均为
     * 200 且完整重传 116KB，即为此结论的直接证据。
     *
     * 因此改持有解压后的 HTML 于内存：命中即省一次网络往返（实测 browse 单次 RTT
     * 380–391ms），对「翻回上一页 / 详情↔列表来回」这类秒级回访是纯收益。
     */
    private val documentCache = DocumentHtmlCache()

    /** 单个文档正文的解码上限（实测 view/1/ 为 2,043,981 字节，留足余量）。 */
    private const val MAX_DOCUMENT_BYTES = 4 * 1024 * 1024

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // 超时统一（2026-12 重调）：连接 8s / 读取 12s；callTimeout 把
            // "单次抓取（含 RetryInterceptor 的退避重试 + 节流排队）"整体封顶在 30s 内。
            // 读取从 10s 放宽到 12s 是因为大画廊页（72 件 + 内联统计）在弱网下
            // 偶发 10s 边界超时——超时重试的代价远高于多等 2s。
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            // 连接池对齐车道窗口（ASSET.max=16）+ 跨 host（www/d/t/a）并取：
            // 16 条空闲连接足够覆盖缩略图突发与页面抓取，反复 TCP+TLS 握手是
            // 首字节延迟的最大单一来源。
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                // 调度器只做「不排队太久」的上限；真正的速率由 ScrapeThrottle 的
                // 车道窗口 + 均匀节律控制（此处放宽不会提高实际出站密度）
                maxRequests = 64
                maxRequestsPerHost = 16
            })
            .followRedirects(true)
            .followSslRedirects(true)
            // 页面抓取失败自动重试 3 次（指数退避）
            .addInterceptor(com.furflix.app.data.remote.RetryInterceptor())
            // 文档车道节流：RetryInterceptor 在外层，每次重试都会重新取许可
            .addInterceptor(ThrottleInterceptor(lane = ScrapeThrottle.Lane.DOCUMENT))
            // 压缩解压层必须最靠内（紧跟真实网络）：外层拦截器的 peekBody / 正文
            // 判定（CF 挑战、Error 503）只能在已解压的文本上工作
            .also { Compression.install(it) }
            .build()
    }

    /**
     * 共享连接池与调度器的大文件抓取客户端（用于 10MB+ PDF/GIF 原件），
     * 避免大体积下载在页面抓取的 25s 总超时内被提前截断。
     */
    private val largeBinaryClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 有界读取流（二进制链路沿用，保留给既有调用点与单测）。
     * 超过 [maxBytes] 立即中止并返回 null，防止缺失 Content-Length 的 chunked 响应触发 OOM。
     */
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
        // 空列表通常是解析失败或门页，不得作为「该用户没有文件夹」长期缓存。
        if (folders.isEmpty()) return
        if (userFoldersCache.size >= MAX_USER_FOLDERS_CACHE) {
            userFoldersCache.clear()
        }
        userFoldersCache[userFolderKey(username, sessionKey)] = folders
    }

    /** 文件夹缓存键：用户名 Locale.ROOT 折叠 + 发起请求时的会话指纹。 */
    private fun userFolderKey(username: String, sessionKey: String): String =
        username.lowercase(Locale.ROOT) + "|" + sessionKey

    /**
     * 当前会话指纹（与 [DocumentHtmlCache.keyFor] 同源）。
     *
     * 必须在**发起请求之前**取，并随响应一起使用：若在回包后才读 cookie，
     * 期间切换账号会把 A 的内容以 B 的键写进缓存。
     */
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

    /** 合并后的 Cookie 请求头;合并策略见 CookieMerger / FurSession。 */
    fun getCookiesString(forceNsfw: Boolean? = null): String =
        FurSession.getCookiesString(forceNsfw)

    /** CF 验证通过后清理会话快照中的 CF 系脏键(见 K-001)。 */
    fun dropStaleCfSessionCookies() {
        FurSession.dropStaleCfSessionCookies()
    }

    /**
     * CF 验证通过后驱逐 OkHttp 连接池（同站实测关键步，Ceylo/FurAffinityApp）：
     * 连接池里的旧连接带着"被 CF 拒绝"的历史,不驱逐直接重试仍 403——
     * 实测把强制挑战场景从 0% 修到 100% 的正是这一步 + 恰好重试一次。
     */
    fun evictConnectionPool() {
        try {
            httpClient.connectionPool.evictAll()
            AppLog.debug("FurScraper", "Scraper connection pool evicted")
        } catch (_: Exception) {
        }
    }

    /** 登录 WebView 回传 cookie 后调用(实现见 FurSession)。 */
    fun setCookiesFromWebView(cookiesString: String) {
        FurSession.setCookiesFromWebView(cookiesString)
    }

    /** 登出:清空会话、系统 cookie 及进程内分页/文件夹缓存(实现见 FurSession)。 */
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

    /** 8 位日期路径（//a.furaffinity.net/YYYYMMDD/<user>.gif）实测可能 404，改走规范 slug 直链；9 位以上 Unix 时间戳保留。 */
    private val DATED_AVATAR_PATH_REGEX =
        Regex("""^https?://a\.furaffinity\.net/\d{8}/[^/?#]+$""", RegexOption.IGNORE_CASE)

    /** 带数字前缀的头像地址（//a.furaffinity.net/<digits>/<name>.gif）→ 无前缀规范回落地址。 */
    private val NUMBERED_AVATAR_PATH_REGEX =
        Regex("""^(https?://a\.furaffinity\.net)/\d+/([^/?#]+)$""", RegexOption.IGNORE_CASE)

    /**
     * 归一化 FA 头像 URL：
     *  - 补全 `https:` / `$FA_BASE`；
     *  - 8 位日期占位路径改走规范 slug 直链 `a.furaffinity.net/{slug}.gif`（2026-12 实测部分日期路径返回 404，
     *    而无前缀 slug 直链 HTTP 200）；9 位以上 Unix 时间戳路径保留；
     *  - 缺失或非本站地址按规范 slug（小写、去下划线）回落 `a.furaffinity.net/{slug}.gif`。
     */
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

    /** 带时间戳/日期段的头像加载失败时，推导无前缀的 `a.furaffinity.net/{file}` 回落地址。 */
    fun avatarFallbackUrl(url: String): String? {
        val clean = url.substringBefore('#').substringBefore('?').trim()
        val m = NUMBERED_AVATAR_PATH_REGEX.find(clean) ?: return null
        val fallback = "${m.groupValues[1]}/${m.groupValues[2]}"
        return fallback.takeIf { !it.equals(clean, ignoreCase = true) }
    }

    private suspend fun fetchDocument(url: String, forceNsfw: Boolean? = null): org.jsoup.nodes.Document = withCfGuard(url) {
        withContext(Dispatchers.IO) {
            val cookieHeader = getCookiesString(forceNsfw)
            val cacheKey = DocumentHtmlCache.keyFor(url, cookieHeader)
            val cached = documentCache.get(cacheKey, DocumentHtmlCache.ttlMsFor(url))
            if (cached != null) {
                AppLog.debug(
                    "HttpScraper",
                    "HTTP document memory-cache HIT (${cached.length} chars) $url"
                )
                // 命中也要推进 Referer 链：浏览器回退/重开已看过的页面同样是导航，
                // 后续请求的 Referer 不应停留在「上一张真正发过请求的页面」
                lastFetchedPageUrl = url
                return@withContext Jsoup.parse(cached, FA_BASE)
            }
            val previousPage = lastFetchedPageUrl
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Referer", refererFor(url))
            // 有上一张成功页面才算站内导航（same-origin），否则是首次/直接导航（none）
            FurHeaders.applyDocumentHints(reqBuilder, sameSiteNavigation = previousPage != null && previousPage != url)

            val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
            if (cookieHeader.isNotEmpty() && FaMediaClient.isFaHost(host)) {
                reqBuilder.header("Cookie", cookieHeader)
            }

            val startedAt = System.currentTimeMillis()
            val (html, finalUrl, directive, maxAgeMs) = httpClient.newCall(reqBuilder.build()).awaitUse { response ->
                val bodyText = response.body.readBoundedText(MAX_DOCUMENT_BYTES)
                val elapsedMs = System.currentTimeMillis() - startedAt
                val landedUrl = response.request.url.toString()
                val hdrs = LogHttpSummary.formatResponseHeaders(response)

                if (landedUrl.contains("/login")) {
                    AppLog.warning("FurScraper", "Redirected to /login (session missing or expired) url=$landedUrl")
                }

                // Cf-Mitigated 是 CF 自己的判决响应头(challenge/block),权威证据优先采纳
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
                    "HTTP ${response.code} (${elapsedMs}ms) bytes=${bodyText.length} cacheHit=${response.networkResponse == null} $landedUrl headers=[$hdrs]"
                )
                lastFetchedPageUrl = landedUrl
                // 多行 Cache-Control 必须合并后再判：只看最后一个 header 会漏掉
                // 前一行 no-store。`response.header` 只返回首个值，这里用 headers.values。
                val cacheControl = response.headers.values("Cache-Control").joinToString(", ")
                val pragma = response.headers.values("Pragma").joinToString(", ")
                val directive = DocumentHtmlCache.cacheDirective(cacheControl, pragma)
                val maxAgeMs = DocumentHtmlCache.maxAgeMsOf(cacheControl)
                CacheSnapshot(bodyText, landedUrl, directive, maxAgeMs)
            }
            val parsed = Jsoup.parse(html, FA_BASE)
            // 门页/登录页不得写入缓存：不能只看「System Message && Guest」子串，
            // 它与解析层 isGuestGate 的 DOM 判定不一致；用最终 URL 与 DOM 双侧判定。
            val gateLike = responseHadLogin(finalUrl) || isGuestGate(parsed) ||
                (html.contains("System Message") && html.contains("Guest"))
            // no-cache 必须回源验证：没有 ETag/Last-Modified 可用时等价于不得复用旧正文，
            // 也不能写入内存缓存。允许缓存的响应才写（访客门页同样不得写入）。
            val cacheable = !gateLike && cacheableByHeader(directive)
            when {
                directive == Cacheability.NO_STORE || !cacheableByHeader(directive) ->
                    // no-store / no-cache：旧正文立即作废，并驱逐该 URL 全部会话变体。
                    documentCache.removeMatching {
                        DocumentHtmlCache.urlOfKey(it) == DocumentHtmlCache.normalizeUrl(url)
                    }
                cacheable -> documentCache.put(cacheKey, html, maxAgeMs)
            }
            parsed
        }
    }

    private data class CacheSnapshot(
        val html: String,
        val finalUrl: String,
        val directive: Cacheability,
        val maxAgeMs: Long?
    )

    private fun cacheableByHeader(directive: Cacheability): Boolean =
        directive == Cacheability.CACHEABLE || directive == Cacheability.CACHEABLE_WITH_MAX_AGE

    /** 关注动作改变 `/user/{name}/` 与用户主页视图：按 URL 形态整类驱逐。 */
    private fun htmlCacheEvictUserPages(actionUrl: String) {
        val match = Regex("""/watch/([^/?#]+)/?""").find(actionUrl) ?: return
        val slug = match.groupValues[1]
        val needle = DocumentHtmlCache.normalizeUrl("$FA_BASE/user/$slug/")
        documentCache.removeMatching { DocumentHtmlCache.urlOfKey(it).startsWith(needle) }
    }

    /** 收藏动作改变 `/view/{id}/` 的收藏态：按作品号驱逐全部会话变体。 */
    private fun htmlCacheEvictViewPages(actionUrl: String) {
        val match = Regex("""/fav/(\d+)/?""").find(actionUrl) ?: return
        val viewNeedle = DocumentHtmlCache.normalizeUrl("$FA_BASE/view/${match.groupValues[1]}/")
        documentCache.removeMatching { DocumentHtmlCache.urlOfKey(it).startsWith(viewNeedle) }
    }

    /** 响应最终落地到登录页（被重定向到 /login）不算目标页面内容。 */
    private fun responseHadLogin(finalUrl: String): Boolean =
        runCatching { java.net.URI(finalUrl).path.orEmpty() }.getOrDefault(finalUrl).contains("/login")

    /**
     * 文档请求的 Referer：**用上一张成功抓取的页面**作为来源页，形成真实的导航
     * 链（首页 → 搜索 → 作品页 → 下一件），这是浏览器点击流的天然副产品，也是
     * CF 判定「是否从站内导航进入」的强信号。
     *
     * 之前所有请求硬写根域 Referer，等于宣称「每个页面都是从首页新开标签进入」，
     * 与真实浏览行为矛盾。首个请求（无历史）仍回落根域。
     */
    private fun refererFor(url: String): String {
        val prev = lastFetchedPageUrl
        if (prev != null && prev != url) return prev
        return "$FA_BASE/"
    }

    /** 最近一次成功抓取的文档 URL（Referer 链）；仅主线程内使用，@Volatile 保可见。 */
    @Volatile
    private var lastFetchedPageUrl: String? = null

    /**
     * CF 验证 guard（Single-Flight）：并发命中拦截的多个请求自动合并为单次过盾飞行，
     * 通过（或刚在宽限期内通过）后驱逐连接池并恰好重试一次；用户取消/冷却直接上抛。
     */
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
            // 双保险:resolve 钩子已驱逐过一次,这里再确认(时序上钩子可能晚于等待者恢复)
            evictConnectionPool()
            return block()
        }
    }

    /**
     * After successful WebView login, verify the session by fetching the home page
     * and extracting the logged-in username — same as iOS does in OnlineFASession.init().
     */
    suspend fun verifyLoginAndGetUsername(): String? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/")

            // Most reliable source: the logged-in avatar link, whose href is always
            // "/user/{canonical-lowercase-username}/" — its <img> has no useful text,
            // so we must read the href, not .text(). This avoids accidentally picking up
            // a menu link whose visible text is something generic like "Logged in".
            val avatarLink = doc.selectFirst("a.loggedin_user_avatar, a:has(img.loggedin_user_avatar)")
            var name = avatarLink?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")

            if (name.isNullOrEmpty()) {
                // Fallback: nav-user-menu / navhideonmobile links, but again prefer href over text
                // since these can also wrap icons or generic labels.
                val usernameEl = doc.selectFirst(
                    ".nav-user-menu a[href^=\"/user/\"], ul.navhideonmobile a[href^=\"/user/\"]"
                )
                name = usernameEl?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")
                    ?.takeIf { it.isNotEmpty() }
                    ?: usernameEl?.text()?.trim()
            }

            if (!name.isNullOrEmpty() && name != "Logged in") {
                Log.d("FurScraper", "Verified login, username=$name")
                FurSession.markLoggedIn(name)
            } else {
                // Try alternate selector
                val alt = doc.selectFirst("a[href^=\"/user/\"]")
                val altHref = alt?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")
                val altName = altHref?.takeIf { it.isNotEmpty() } ?: alt?.text()?.trim()
                if (!altName.isNullOrEmpty() && !altName.contains(" ") && altName.length < 40) {
                    FurSession.markLoggedIn(altName)
                    Log.d("FurScraper", "Verified login via alt selector, username=$altName")
                } else {
                    Log.w("FurScraper", "Could not find username on home page")
                }
            }
            FurSession.getUsername().ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FurScraper", "verifyLogin error: ${e.message}", e)
            null
        }
    }

    suspend fun login(user: String, pass: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val loginClient = httpClient.newBuilder()
                // 登录同样收紧：单次连接 8s / 读取 12s，整次调用（含重定向）≤25s，复用底层连接池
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
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(Exception("Login error: ${e.message}"))
        }
    }

    // ------------------------------------------------------------------------------------------
    // Content fetching — URL structure taken directly from iOS FAURLs.swift
    // ------------------------------------------------------------------------------------------

    /**
     * New submissions feed (logged-in watchlist).
     * iOS uses: https://www.furaffinity.net/msg/submissions/new@72
     */
    suspend fun getLatestPage(page: Int = 1): List<Submission> =
        getLatestPageWithPagination(page).submissions

    suspend fun getLatestPageWithPagination(
        page: Int = 1,
        cursorUrl: String? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        try {
            // For page 1: /msg/submissions/new@72
            // For page 2+: FA uses SID-based cursor navigation
            val url = if (page <= 1) {
                "$FA_BASE/msg/submissions/new@72"
            } else {
                cursorUrl ?: latestNextUrl ?: return@withContext GalleryPagePayload(page, emptyList())
            }
            val doc = fetchDocument(url)
            val items = parseMessageCenterSubmissions(doc)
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
            Log.e("FurScraper", "getLatestPage error: ${e.message}", e)
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(page.coerceAtLeast(1), emptyList())
        }
    }

    /**
     * Browse / recent art page.
     */
    suspend fun getBrowsePage(
        page: Int = 1,
        filters: com.furflix.app.data.model.SearchFilters = com.furflix.app.data.model.SearchFilters()
    ): List<Submission> = getBrowsePageWithPagination(page, filters).submissions

    suspend fun getBrowsePageWithPagination(
        page: Int = 1,
        filters: com.furflix.app.data.model.SearchFilters = com.furflix.app.data.model.SearchFilters()
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        try {
            val effectivePage = page.coerceAtLeast(1)
            val url = filters.toFaBrowseUrl(effectivePage)

            val forceNsfw = filters.ratingAdult || filters.ratingMature
            val doc = fetchDocument(url, forceNsfw)
            val items = parseSearchResults(doc)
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
            Log.e("FurScraper", "getBrowsePage error: ${e.message}", e)
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(page.coerceAtLeast(1), emptyList())
        }
    }

    /**
     * 今日站点横幅：任意主页面页头 site-banner 的图片地址（每日更换，1850x300，
     * 形如 //d.furaffinity.net/media/banners/modern/20261005-eeeevio.jpg）。
     * 返回补全协议后的 https URL；拿不到返回 null（调用方静默降级）。
     */
    suspend fun fetchSiteBannerUrl(): String? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/")
            val el = doc.select("site-banner picture img, site-banner img, img[usemap*=banner-map]")
                .firstOrNull { candidate ->
                    val raw = candidate.attr("src").trim()
                    !raw.contains("/themes/", ignoreCase = true)
                }
            val src = el?.let { img ->
                img.attr("src").trim().ifEmpty { img.attr("data-src").trim() }.ifEmpty {
                    img.parent()?.selectFirst("source[srcset]")?.attr("srcset")
                        ?.substringBefore(" ")?.substringBefore(",")?.trim().orEmpty()
                }
            }
            src?.takeIf { it.isNotBlank() }?.let {
                when {
                    it.startsWith("http", ignoreCase = true) -> it
                    it.startsWith("//") -> "https:$it"
                    else -> "$FA_BASE/${it.trimStart('/')}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.warning("FurScraper", "fetchSiteBannerUrl error: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * 搜索（FA 原生 /search/ 表单，2026-10-07 GET 实测字段全集见 SearchFilters）。
     * 必须走 GET：FA 的搜索表单是 method=get，POST 提交的筛选参数会被整包忽略
     * （浏览器实测同表单 GET 4467 条 / POST 25675 条，POST 下类型/评级/时间
     * 全部失效）——这正是历史版本"筛选近乎无效"的根因。
     * 异常不吞：网络失败如实上抛，由 ViewModel 呈现错误态。
     * 回包附带 #query-stats 服务端统计（逐词命中 + 总数 + 耗时）。
     */
    suspend fun search(
        query: String,
        page: Int = 1,
        filters: com.furflix.app.data.model.SearchFilters = com.furflix.app.data.model.SearchFilters()
    ): com.furflix.app.data.model.SearchResult {
        val payload = searchWithPagination(query, page, filters)
        return com.furflix.app.data.model.SearchResult(
            submissions = payload.submissions,
            stats = payload.searchStats
        )
    }

    suspend fun searchWithPagination(
        query: String,
        page: Int = 1,
        filters: com.furflix.app.data.model.SearchFilters = com.furflix.app.data.model.SearchFilters()
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        // Deterministic form: q/page/perpage first, then the filter map
        // in declaration order (see SearchFilters.buildSearchForm).
        val qs = filters.buildSearchForm(query, effectivePage)
            .joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
            }

        val forceNsfw = filters.ratingAdult || filters.ratingMature
        val doc = fetchDocument("$FA_BASE/search/?$qs", forceNsfw)

        val items = parseSearchResults(doc)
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
                val parsed = parseSubmissionDetail(doc, submissionId)
                // 小说作品：正文由页面 JS 注入，静态 HTML 里是空的——直接抓 Download
                // 指向的 .txt 原文。统计预热不加载（省流量），真实到访才拉全文。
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
                Log.e("FurScraper", "getSubmissionDetails error: ${e.message}", e)
                null
            }
        }

    /** 抓取文本资源（小说 .txt 原文）；失败或超过 2MB 视为空串，阅读器回落占位态。 */
    suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val bytes = fetchBinary(url, maxBytes = 2_000_000) ?: return@withContext ""
        decodeText(bytes)
    }

    /** 抓取二进制资源（GIF 逐帧播放/小说原文件）；命中 CF 走统一过盾重试；失败返回 null。 */
    suspend fun fetchBinary(url: String, maxBytes: Int = 20_000_000): ByteArray? =
        try {
            withCfGuard(url) {
                withContext(Dispatchers.IO) {
                    val urlHost = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
                    val reqBuilder = Request.Builder()
                        .url(url)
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

    /** FA 文本多为 UTF-8；老上传可能是 cp1252——先按 UTF-8 严格解码，失败回落单字节。 */
    private fun decodeText(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        String(bytes, java.nio.charset.Charset.forName("windows-1252"))
    }

    suspend fun getWatchlistPage(page: Int = 1): List<Submission> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) "$FA_BASE/msg/submissions/new@72" else watchlistNextUrl ?: return@withContext emptyList()
            val doc = fetchDocument(url)

            val nextButton = doc.select("a").firstOrNull { it.text().contains("Next", ignoreCase = true) && it.attr("href").contains("~") }
            watchlistNextUrl = nextButton?.attr("href")?.let { "$FA_BASE$it" }

            parseMessageCenterSubmissions(doc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FurScraper", "getWatchlistPage error: ${e.message}", e)
            emptyList()
        }
    }

    /** 下拉刷新用：清空该用户的画廊/草稿箱/收藏分页缓存，防止刷新后续页错位。 */
    fun clearUserPagination(username: String) {
        // 显式刷新：除分页游标外，还要驱逐该用户的画廊文件夹与 HTML 文档缓存。
        // 只清 nextUrl 不够：文件夹缓存命中会直接返回旧侧栏，HTML 缓存命中会让
        // 重新请求的页面仍是旧正文。前缀匹配清掉全部会话/NSFW 变体。
        galleryNextUrls.remove(username)
        scrapsNextUrls.remove(username)
        favoritesNextUrls.remove(username)
        folderNextUrls.keys.removeAll { it.startsWith("$username:") }
        val prefix = "$FA_BASE/gallery/$username/"
        userFoldersCache.keys.removeAll { it.startsWith(userFolderPrefix(username)) }
        documentCache.removeMatching { key ->
            val url = DocumentHtmlCache.urlOfKey(key)
            url == DocumentHtmlCache.normalizeUrl(prefix) ||
                url.startsWith(DocumentHtmlCache.normalizeUrl(prefix))
        }
    }

    private fun userFolderPrefix(username: String): String = username.lowercase(Locale.ROOT) + "|"

    private val folderNextUrls = ConcurrentHashMap<String, String>()

    /**
     * 文件夹内容分页：直接支持 `/gallery/{user}/folder/{id}/{slug}/{page}/` 跳页。
     */
    suspend fun getUserGalleryFolder(
        username: String,
        folder: com.furflix.app.data.model.GalleryFolder,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): List<Submission> = getUserGalleryFolderWithPagination(username, folder, page, forceNsfw).submissions

    suspend fun getUserGalleryFolderWithPagination(
        username: String,
        folder: com.furflix.app.data.model.GalleryFolder,
        page: Int = 1,
        forceNsfw: Boolean? = null
    ): GalleryPagePayload = withContext(Dispatchers.IO) {
        val effectivePage = page.coerceAtLeast(1)
        try {
            val baseHref = folder.href.trimEnd('/')
            val pathUrl = if (effectivePage <= 1) "$baseHref/" else "$baseHref/$effectivePage/"
            val url = FaGalleryPaginationParser.absoluteFaUrl(pathUrl)
            val doc = fetchDocument(url, forceNsfw)
            if (isGuestGate(doc)) throw GuestBlockedException()

            val ownerName = extractGalleryOwnerDisplayName(doc, username)
            val items = parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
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
            Log.e("FurScraper", "getUserGalleryFolder error: ${e.message}", e)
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
            if (isGuestGate(doc)) throw GuestBlockedException()

            // 用户画廊文件夹（画廊页侧栏解析；缓存命中零请求）。
            // 会话指纹必须在**请求前**取：回包后再读 cookie 会在账号切换时
            // 把 A 的侧栏写到 B 的键下。
            if (effectivePage == 1) {
                cacheUserFolders(username, parseGalleryFolders(doc), sessionKey)
            }

            val ownerName = extractGalleryOwnerDisplayName(doc, username)
            val items = parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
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
            Log.e("FurScraper", "getUserGallery error: ${e.message}", e)
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    /** 取该用户全部画廊文件夹：优先用画廊页已解析的缓存，未命中才补一次 /gallery/{user}/ 请求。 */
    suspend fun getUserGalleryFolders(username: String): List<GalleryFolder> = withContext(Dispatchers.IO) {
        userFoldersCache[userFolderKey(username, sessionFingerprint(null))]?.let { return@withContext it }
        try {
            val sessionKey = sessionFingerprint(null)
            val doc = fetchDocument("$FA_BASE/gallery/$username/")
            // 门页不得写入缓存：登录后（或下次会话）应重试真实页面
            if (isGuestGate(doc)) throw GuestBlockedException()
            val folders = parseGalleryFolders(doc)
            cacheUserFolders(username, folders, sessionKey)
            folders
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FurScraper", "getUserGalleryFolders error: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Scraps（草稿箱，/scraps/{user}/）：支持 `/scraps/{user}/{page}/` 直接跳页。
     */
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
            if (isGuestGate(doc)) throw GuestBlockedException()

            val ownerName = extractGalleryOwnerDisplayName(doc, username)
            val items = parseSearchResults(doc, defaultAuthor = ownerName, defaultAuthorUsername = username)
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
            Log.e("FurScraper", "getUserScraps error: ${e.message}", e)
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }

    /** 门页识别：System Message 里“registered users only”是所有者隐私门的固定文案。 */
    private fun isGuestGate(doc: org.jsoup.nodes.Document): Boolean =
        doc.selectFirst(".redirect-message")?.text()
            ?.contains("registered users only", ignoreCase = true) == true

    /**
     * 解析 /gallery/{user}/ 的 Gallery Folders 区块（现代用户页已不再内嵌该列表）。
     * DOM 形态：.user-folders 直接子节点里 h4 分组标题与 <ul> 交替出现；
     * 第一个 h4 是区块自身标题（"Gallery Folders"），不算分组；
     * ul.default-group 的文件夹无分组。计数在链接 title="N submissions" 属性里。
     */
    private fun parseGalleryFolders(doc: org.jsoup.nodes.Document): List<GalleryFolder> {
        val container = doc.selectFirst(".folder-list .user-folders")
            ?: doc.selectFirst(".user-folders")
            ?: doc.selectFirst(".folder-list")
            ?: return emptyList()

        val folders = mutableListOf<GalleryFolder>()
        var group = ""
        var sawAny = false
        for (child in container.children()) {
            val h4 = child.selectFirst("h4")
            if (h4 != null && child.selectFirst("a[href*=/folder/]") == null) {
                val heading = h4.text().trim()
                if (!heading.equals("Gallery Folders", ignoreCase = true)) group = heading
                continue
            }
            // ul.default-group 是站点的“默认分组”（无组头），不应继承上一个 h4
            val effectiveGroup = if (child.hasClass("default-group")) "" else group
            for (a in child.select("a[href*=/folder/]")) {
                val folder = parseFolderAnchor(a, effectiveGroup) ?: continue
                if (folders.any { it.id == folder.id }) continue
                folders.add(folder)
                sawAny = true
            }
        }
        if (!sawAny) {
            // 未知主题形态：整页兜底扫一遍 /folder/ 链接（退化为无分组平铺）。
            // 文本本身是 URL/路径的锚点是导航残留而非文件夹，跳过
            for (a in doc.select("a[href*=/folder/]")) {
                val text = a.text().trim()
                if (text.isEmpty() || text.startsWith("/") || text.contains("://")) continue
                val folder = parseFolderAnchor(a, "") ?: continue
                if (folders.any { it.id == folder.id }) continue
                folders.add(folder)
            }
        }
        return folders
    }

    /** 单个文件夹链接：href/名称/计数（title 属性优先），[fallbackGroup] 为当前分组上下文。 */
    private fun parseFolderAnchor(a: org.jsoup.nodes.Element, fallbackGroup: String): GalleryFolder? {
        val hrefAttr = a.attr("href")
        val m = Regex("/gallery/([^/]+)/folder/(\\d+)/([^/?#]+)").find(hrefAttr) ?: return null
        val id = m.groupValues[2]
        val slug = m.groupValues[3]
        // href 一律取正则命中的站内路径：正文 BBCode 里常见绝对链接
        // （https://www.furaffinity.net/gallery/...），此前非"/"开头一律补"/"会把
        // 绝对链接拼成 "/https://..."，点进去拉到垃圾页 → 文件夹显示为空
        val href = m.value
        // view 页结构：<strong>分组</strong> - <span>名</span>；画廊侧栏无 strong/span，名即链接文本。
        // 文本缺失或本身就是链接形态（URL/路径）时回落 slug 解码，杜绝把链接当名字展示
        val group = a.selectFirst("strong")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallbackGroup
        val rawName = a.selectFirst("span")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: a.text().trim()
        val name = if (rawName.isEmpty() || rawName.startsWith("/") || rawName.contains("://")) {
            runCatching {
                java.net.URLDecoder.decode(slug.replace('-', ' ').replace('_', ' '), "UTF-8")
            }.getOrDefault(slug)
        } else rawName
        val titleAttr = a.attr("title")
        val count = Regex("([\\d,]+)\\s*submissions", RegexOption.IGNORE_CASE).find(titleAttr)
            ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
            ?: Regex("[(\\[]\\s*([\\d,]+)").find(a.text())
                ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
            ?: 0
        return GalleryFolder(
            id = id,
            name = name,
            href = href,
            thumbUrl = absoluteFaUrl(a.selectFirst("img")?.attr("src")?.trim().orEmpty()),
            count = count,
            group = group
        )
    }

    /**
     * 用户日志列表（/journals/{user}/）。
     * 条目 = div.content section[id^="jid:"]：h2 标题 + popup_date 日期 +
     * journal-body 全文（作摘要）+ section-footer 的评论数链接；
     * 分页是 form[action=/journals/{user}/{n}/] 的 "Older" 按钮（"Newer" 表单同时存在，须区分）。
     */
    suspend fun getUserJournals(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Journal> = withContext(Dispatchers.IO) {
        try {
            val url = if (page == 1) {
                "$FA_BASE/journals/$username/"
            } else {
                journalsNextUrls[username] ?: return@withContext emptyList()
            }
            val doc = fetchDocument(url, forceNsfw)

            val olderForm = doc.select("form[action*=\"/journals/\"]").firstOrNull { form ->
                (form.selectFirst("button")?.text() ?: form.selectFirst("input")?.attr("value") ?: "")
                    .contains("Older", ignoreCase = true)
            }
            val action = olderForm?.attr("action")
            if (!action.isNullOrEmpty()) {
                journalsNextUrls[username] = if (action.startsWith("http")) action else "$FA_BASE$action"
            } else {
                journalsNextUrls.remove(username)
            }

            val journals = mutableListOf<Journal>()
            for (section in doc.select("div.content section")) {
                if (!section.id().startsWith("jid:")) continue
                val id = section.id().removePrefix("jid:").trim()
                if (id.isEmpty()) continue
                val title = section.selectFirst(".section-header h2")?.text()?.trim() ?: continue
                val dateEl = section.selectFirst("span.popup_date")
                val date = dateEl?.attr("title")?.trim() ?: ""
                val timestamp = dateEl?.attr("data-time")?.toLongOrNull() ?: 0
                val rating = section.selectFirst("span[class*=c-contentRating]")?.text()?.trim() ?: ""
                val excerpt = section.selectFirst(".journal-body")?.text()?.trim()
                    ?.replace(Regex("\\s+"), " ")?.take(240) ?: ""
                val commentCount = section.selectFirst(".section-footer a span.font-large")?.text()
                    ?.replace(Regex("[^0-9]"), "")?.toIntOrNull() ?: 0
                journals.add(Journal(
                    id = id,
                    title = title,
                    date = date,
                    timestamp = timestamp,
                    rating = rating,
                    excerpt = excerpt,
                    commentCount = commentCount
                ))
            }
            journals
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FurScraper", "getUserJournals error: ${e.message}", e)
            emptyList()
        }
    }

    /** 日志详情（/journal/{id}/）：正文 + 页脚 + 评论（结构与作品评论一致，共用解析）。 */
    suspend fun getJournalDetails(journalId: String): Journal? = withContext(Dispatchers.IO) {
        try {
            val doc = fetchDocument("$FA_BASE/journal/$journalId/")
            val content = doc.selectFirst("#columnpage div.content") ?: doc

            val title = content.selectFirst("#c-journalTitleTop__subject h3")?.text()?.trim()
                ?: content.selectFirst(".section-header h3")?.text()?.trim()
                ?: content.selectFirst(".section-header h2")?.text()?.trim()
                ?: "Untitled"
            val dateEl = content.selectFirst("span.popup_date")
            val rating = content.selectFirst("span[class*=c-contentRating]")?.text()?.trim() ?: ""
            val bodyEl = content.selectFirst(".journal-content") ?: content.selectFirst(".journal-body")
            bodyEl?.select("a[href^=\"/\"]")?.forEach {
                it.attr("href", "$FA_BASE${it.attr("href")}")
            }
            val body = bodyEl?.html()?.trim() ?: ""
            val footer = content.selectFirst(".journal-footer")?.text()?.trim() ?: ""
            val commentCount = content.selectFirst(".section-footer span.font-large")?.text()
                ?.replace(Regex("[^0-9]"), "")?.toIntOrNull() ?: 0

            // 作者信息在导航栏用户块
            val authorEl = doc.selectFirst(".username-in-nav-bar a.c-usernameBlock__displayName")
                ?: doc.selectFirst(".username-in-nav-bar a[href*=\"/user/\"]")
            val author = authorEl?.text()?.trim() ?: ""
            val authorUrl = authorEl?.attr("href") ?: ""
            val authorUsername = if (authorUrl.contains("/user/")) {
                authorUrl.substringAfter("/user/").substringBefore("/")
            } else ""
            val rawAvatar = doc.selectFirst("userpage-nav-avatar img")?.attr("src").orEmpty()
            val authorAvatar = resolveAvatarUrl(rawAvatar, authorUsername)

            Journal(
                id = journalId,
                title = title,
                date = dateEl?.attr("title")?.trim() ?: "",
                timestamp = dateEl?.attr("data-time")?.toLongOrNull() ?: 0,
                rating = rating,
                commentCount = commentCount,
                author = author,
                authorUsername = authorUsername,
                authorAvatar = authorAvatar,
                body = body,
                footer = footer,
                commentList = parseCommentsList(content)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FurScraper", "getJournalDetails error: ${e.message}", e)
            null
        }
    }

    suspend fun getUserFavorites(username: String, page: Int = 1, forceNsfw: Boolean? = null): List<Submission> =
        getUserFavoritesWithPagination(username, page, forceNsfw = forceNsfw).submissions

    /**
     * 收藏夹分页（FA 网页实测为纯游标制 `/favorites/{user}/{favId}/next`，忽略数字页码段）。
     */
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
            if (isGuestGate(doc)) throw GuestBlockedException()

            val results = parseSearchResults(doc)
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
            Log.e("FurScraper", "getUserFavorites error: ${e.message}", e)
            if (shouldSurfaceFetchError(e)) throw e
            GalleryPagePayload(effectivePage, emptyList())
        }
    }


    fun getImageUrl(url: String): String {
        if (url.startsWith("http")) return url
        return "$FA_BASE$url"
    }

    // ------------------------------------------------------------------------------------------
    // Parsers — ported from iOS FASubmissionsPage.swift and FASearchPage.swift
    // ------------------------------------------------------------------------------------------

    /**
     * Parses the /msg/submissions/ page (logged-in submission feed).
     * iOS query: "figure" inside "#messagecenter-submissions section"
     * Figure id format: "sid-XXXXXX" (not "id-XXXXXX"!)
     */
    private fun parseMessageCenterSubmissions(doc: org.jsoup.nodes.Document): List<Submission> {
        val figures = doc.select(
            "#messagecenter-submissions section figure, " +
                    "#messagecenter-new-submissions figure, " +
                    "div#messagecenter-submissions figure"
        )
        Log.d("FurScraper", "parseMessageCenter: found ${figures.size} figures")

        if (figures.isEmpty()) {
            // Fallback: any figure with sid- prefix
            val fallback = doc.select("figure[id^=\"sid-\"]")
            Log.d("FurScraper", "parseMessageCenter fallback: ${fallback.size} sid- figures")
            return fallback.mapNotNull { parseFigure(it, sidPrefix = "sid-") }
        }

        return figures.mapNotNull { parseFigure(it, sidPrefix = "sid-") }
    }

    private val figUserClassRegex = Regex("(?:^|\\s)u-([a-zA-Z0-9._~-]+)(?=\\s|$)")

    private fun extractGalleryOwnerDisplayName(
        doc: org.jsoup.nodes.Document,
        fallbackUsername: String
    ): String {
        val nameEl = doc.select(
            "userpage-nav-user-details .c-usernameBlock__displayName, " +
                ".userpage-flex-container .c-usernameBlock__displayName, " +
                ".username-in-nav-bar .c-usernameBlock__displayName, " +
                "userpage-nav-header .c-usernameBlock__displayName"
        ).firstOrNull { el -> el.parents().none { p -> p.id() == "header" } }
        val name = nameEl?.text()?.trim()
            ?.removePrefix("~")?.removePrefix("!")?.removePrefix("@")?.trim()
        return if (!name.isNullOrEmpty()) name else fallbackUsername
    }

    /**
     * Parses search results page.
     * iOS: doc.select("section#gallery-search-results figure")
     */
    private fun parseSearchResults(
        doc: org.jsoup.nodes.Document,
        defaultAuthor: String = "",
        defaultAuthorUsername: String = ""
    ): List<Submission> {
        val figures = doc.select("section#gallery-search-results figure")
        Log.d("FurScraper", "parseSearch: found ${figures.size} figures")

        if (figures.isEmpty()) {
            // Fallback to any figure with id pattern
            val fallback = doc.select("figure[id^=\"sid-\"], figure[id^=\"id-\"]")
            Log.d("FurScraper", "parseSearch fallback: ${fallback.size} figures")
            return fallback.mapNotNull {
                val prefix = if (it.attr("id").startsWith("sid-")) "sid-" else "id-"
                parseFigure(
                    it,
                    sidPrefix = prefix,
                    defaultAuthor = defaultAuthor,
                    defaultAuthorUsername = defaultAuthorUsername
                )
            }
        }

        return figures.mapNotNull {
            parseFigure(
                it,
                sidPrefix = "sid-",
                defaultAuthor = defaultAuthor,
                defaultAuthorUsername = defaultAuthorUsername
            )
        }
    }

    /**
     * Parse a single figure element.
     * iOS: figure b u a img for thumbnail; figcaption p a for title/author.
     * Figure ID is "sid-XXXXXX".
     */
    private fun parseFigure(
        figure: Element,
        sidPrefix: String,
        defaultAuthor: String = "",
        defaultAuthorUsername: String = ""
    ): Submission? {
        return try {
            val rawId = figure.attr("id")
            val id = rawId.removePrefix(sidPrefix)
            if (id.isEmpty() || id == rawId) return null

            // Thumbnail — iOS: "figure b u a img"
            val imgEl = figure.selectFirst("b u a img, a img, img")
            var thumbnailUrl = imgEl?.attr("src")?.trim().orEmpty()
            if (thumbnailUrl.isEmpty()) thumbnailUrl = imgEl?.attr("data-src")?.trim().orEmpty()
            if (thumbnailUrl.isNotEmpty() && !thumbnailUrl.startsWith("data:", ignoreCase = true)) {
                thumbnailUrl = absoluteFaUrl(thumbnailUrl)
            }

            // Listing thumbs carry display dimensions in data-width/data-height
            // (width can be fractional, e.g. "238.09"); the ratio lets the UI
            // pre-size items before the image loads. Missing attributes → 0,
            // which makes the UI fall back to a fixed ratio instead of failing.
            val thumbWidth = imgEl?.attr("data-width")?.toFloatOrNull() ?: 0f
            val thumbHeight = imgEl?.attr("data-height")?.toFloatOrNull() ?: 0f
            val thumbRatio = if (thumbWidth > 0f && thumbHeight > 0f) thumbWidth / thumbHeight else 0f

            // Title and author — prefer explicit /view/ and /user/ links, falling back to
            // figure's `u-<username>` class and page-level gallery owner when FA omits author links.
            val captionLinks = figure.select("figcaption p a")
            val title = figure.selectFirst("figcaption a[href*=\"/view/\"]")?.text()?.trim()?.ifEmpty { null }
                ?: captionLinks.getOrNull(0)?.text()?.trim()?.ifEmpty { null }
                ?: figure.selectFirst("a[href*=\"/view/\"]")?.attr("title")?.trim()?.ifEmpty { null }
                ?: "Untitled"
            val authorLink = figure.selectFirst("figcaption a[href*=\"/user/\"]")
                ?: captionLinks.getOrNull(1)?.takeIf { it.attr("href").contains("/user/") }
                ?: figure.selectFirst("a[href*=\"/user/\"]")
            val authorUrl = authorLink?.attr("href").orEmpty()
            val parsedUsername = if (authorUrl.contains("/user/")) {
                authorUrl.substringAfter("/user/").substringBefore("/")
            } else ""

            // Rating from figure class — iOS: Rating(submissionFigureClass: node.attr("class"))
            val figClass = figure.attr("class")
            val classUsername = if (parsedUsername.isEmpty()) {
                figUserClassRegex.find(figClass)?.groupValues?.getOrNull(1).orEmpty()
            } else ""
            val authorUsername = parsedUsername.ifEmpty { classUsername }.ifEmpty { defaultAuthorUsername }
            val author = authorLink?.text()?.trim().orEmpty()
                .ifEmpty { authorLink?.attr("title")?.trim().orEmpty() }
                .ifEmpty { if (authorUsername.isNotEmpty() && authorUsername.equals(defaultAuthorUsername, true)) defaultAuthor else "" }
                .ifEmpty { classUsername }
                .ifEmpty { defaultAuthor }

            val rating = when {
                figClass.contains("r-adult") || figClass.contains("rating-adult") -> "Adult"
                figClass.contains("r-mature") || figClass.contains("rating-mature") -> "Mature"
                else -> "General"
            }

            // 类型 class 直填（实测词表：t-image/t-video/t-text/t-audio/t-flash），
            // 卡片浮层的类型徽标零请求即时点亮，统计预热后再被详情侧 fileExt 精化
            val fileType = when {
                figClass.contains("t-video") || figClass.contains("t-embed") -> "Video"
                figClass.contains("t-audio") -> "Music"
                figClass.contains("t-flash") -> "Flash"
                figClass.contains("t-story") -> "Story"
                figClass.contains("t-poetry") -> "Poetry"
                figClass.contains("t-text") -> "Text"
                figClass.contains("t-image") -> "Image"
                else -> ""
            }

            Submission(
                id = id,
                title = title,
                author = author,
                authorUsername = authorUsername,
                thumbnailUrl = thumbnailUrl,
                thumbnailWidthOnHeightRatio = thumbRatio,
                rating = rating,
                favorites = 0,
                comments = 0,
                views = 0,
                fileType = fileType
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun parseSubmissionDetail(
        doc: org.jsoup.nodes.Document,
        submissionId: String
    ): Submission {
        // ── 2026-11-26 实测重写（装机反馈：作者显示成登录用户名、头像/标题错取）──
        // 新版式详情页把登录用户的导航链接（Userpage 等）与站点公告 h2 都放进
        // 了 #pageid-submission 区域，旧的宽匹配 a[href*="/user/"] 与
        // h2 选择器全部被导航/登录态污染。现按实测锚点收敛：
        //
        // 标题：og:title（"作品名 by 作者"，服务器原始 HTML 恒有、无渲染依赖）
        // 作者：.c-usernameBlockSimple__displayName（作品区唯一的显示名 span，
        //       父链 a[href] 就是作者用户页；实测唯一命中 "Galvin"）
        // 头像：作者用户名推导 a.furaffinity.net/{user}.gif（iOS 同款，最稳）；
        //       旧 sidebar img.avatar 会命中登录用户的侧栏头像（loggedin_user_avatar）
        val ogTitle = doc.selectFirst("meta[property=\"og:title\"]")?.attr("content")?.trim().orEmpty()

        // 实测显示名 span 全页唯一且指向作者；仍排除 header 祖先防 FA 未来在
        // 顶栏加同名元素（jsoup 无 :has+closest 组合取反，用列表过滤）
        val authorEl = doc.select("a:has(span.c-usernameBlockSimple__displayName), .c-usernameBlockSimple a[href*=\"/user/\"]")
            .firstOrNull { el ->
                el.selectFirst("span.c-usernameBlockSimple__displayName") != null &&
                    el.parents().none { p -> p.id() == "header" }
            }
        val author = authorEl?.selectFirst("span.c-usernameBlockSimple__displayName")?.text()?.trim()
            ?: authorEl?.text()?.trim().orEmpty()

        val authorUrl = authorEl?.attr("href") ?: ""
        val authorUsername = if (authorUrl.contains("/user/")) {
            authorUrl.substringAfter("/user/").substringBefore("/")
        } else ""

        // og:title 兜底链：作品页 meta → 旧 .submission-title → Untitled
        // （不再用页面 h2 兜底——新版式首个 h2 是导航/公告标题，会错取用户名）
        // og:title 形如 "作品名 by 作者"，剥离 " by {author}" 尾巴再入模型
        val rawTitle = ogTitle.ifEmpty {
            doc.selectFirst(".submission-title h2")?.text()?.trim()
        } ?: "Untitled"
        val title = if (author.isNotEmpty()) {
            rawTitle.removeSuffix(" by $author").ifEmpty { rawTitle }.trim()
        } else rawTitle

        // 头像：实测作品区作者图标 img.submission-user-icon（logged-in 侧栏头像的
        // class 是 loggedin_user_avatar，不在本选择器内）；比对支持规范小写去下划线 slug
        val rawAuthorAvatar =
            doc.selectFirst("img.submission-user-icon, div.artist-profile-avatar img")
                ?.attr("src").orEmpty()
        val canonicalAuthorSlug = FurSession.canonicalFaSlug(authorUsername)
        val avatarBelongsToAuthor = rawAuthorAvatar.isEmpty() ||
            rawAuthorAvatar.contains("/$authorUsername.", ignoreCase = true) ||
            (canonicalAuthorSlug.isNotEmpty() && rawAuthorAvatar.contains("/$canonicalAuthorSlug.", ignoreCase = true))
        val authorAvatar = resolveAvatarUrl(
            rawSrc = if (avatarBelongsToAuthor) rawAuthorAvatar else "",
            fallbackUsername = authorUsername
        )

        // Favorite button — "+Fav" / "-Fav" in #submission-options, href carries the CSRF key
        val favButton = doc.select("div#submission-options a.button, div.submission-content-inner a.button")
            .firstOrNull { it.text().trim() in listOf("+Fav", "-Fav") }
        val isFavorited = favButton?.text()?.trim() == "-Fav"
        val favUrlAttr = favButton?.attr("href") ?: ""
        val favUrl = if (favUrlAttr.isNotEmpty() && !favUrlAttr.startsWith("http")) {
            "$FA_BASE$favUrlAttr"
        } else favUrlAttr

        var fullImageUrl = ""
        // 2026-11-26 现网实测（浏览器抓服务器原始 HTML）：FA 详情页已从 #page-submission
        // 改版为 #pageid-submission，主图是 img#submissionImg，原图直链同时出现在
        // data-fullview-src（官方全图属性，最稳）与 src；.submission-image 容器 class 仍在。
        // 选择顺序：官方 data 属性 > id 直取 > 容器类名（覆盖旧版式）> writing 区（文档类）。
        val mainImg =
            doc.selectFirst("img#submissionImg, img[data-fullview-src], .submission-image img, .submission-body img, .submission-writing img")
        if (mainImg != null) {
            // blocked-content 类是新版式的 JS 前占位标记,不影响属性读取
            fullImageUrl = mainImg.attr("data-fullview-src").trim()
                .ifEmpty { mainImg.attr("src").trim() }
                .ifEmpty { mainImg.attr("data-src").trim() }
            if (fullImageUrl.isNotEmpty() && !fullImageUrl.startsWith("data:", ignoreCase = true)) {
                fullImageUrl = absoluteFaUrl(fullImageUrl)
            }
        }
        if (fullImageUrl.isEmpty() || fullImageUrl.startsWith("data:")) {
            // 新版式 Download 按钮不再走 /download/ 路径,而是 .submission-options 里
            // 文本为 "Download" 的 <a> 直链 d.furaffinity.net;旧路径选择器保留兜底
            val dl = doc.selectFirst("a[href*=\"/download/\"], a.download, a.button[href*=\"d.furaffinity.net\"]")
                ?: doc.select("a").firstOrNull {
                    it.text().trim().equals("Download", ignoreCase = true) &&
                        it.attr("href").contains("d.furaffinity.net")
                }
            if (dl != null) {
                fullImageUrl = absoluteFaUrl(dl.attr("href"))
            }
        }

        val descNode = doc.selectFirst(".submission-description-text")
            ?: doc.selectFirst(".submission-description")
            ?: doc.selectFirst(".text")

        // Remove the 'by User on Date' header if it's included in the description container
        descNode?.select(".submission-id-sub-container")?.remove()
        descNode?.select(".submission-content-header")?.remove()
        descNode?.select("a[href^=\"/\"]")?.forEach {
            it.attr("href", "$FA_BASE${it.attr("href")}")
        }
        val description = descNode?.html()?.trim() ?: ""

        val sidebar = doc.selectFirst(".submission-sidebar, .sidebar, .stats")
        var rating = ""
        var category = ""
        var species = ""
        var gender = ""
        var views = 0
        var favorites = 0
        var comments = 0
        val dateEl = doc.selectFirst("span.popup_date")
        val uploadTimestamp = dateEl?.attr("data-time")?.trim()?.toLongOrNull() ?: 0L
        val titleDate = dateEl?.attr("title")?.trim().orEmpty()
        val textDate = dateEl?.text()?.trim().orEmpty()
        fun looksRelativeDate(s: String): Boolean =
            s.contains("ago", ignoreCase = true) || s.equals("just now", ignoreCase = true)
        var date = when {
            textDate.isNotEmpty() && !looksRelativeDate(textDate) -> textDate
            titleDate.isNotEmpty() && !looksRelativeDate(titleDate) -> titleDate
            uploadTimestamp > 0L -> java.text.SimpleDateFormat("MMM d, yyyy HH:mm", java.util.Locale.US)
                .format(java.util.Date(uploadTimestamp * 1000L))
            else -> titleDate.ifEmpty { textDate }
        }

        if (sidebar != null) {
            for (section in sidebar.select("section, div.stats-row, .mobile-section, .info-container div")) {
                val text = section.text().lowercase()
                val header = section.selectFirst("header, h5, h3, h4, strong")?.text()?.trim()?.lowercase() ?: ""
                val value = section.selectFirst("div, span, p")?.text()?.trim() ?: section.text().trim()

                when {
                    header.contains("category") || text.contains("category:") -> category = value.substringAfter(":")
                    header.contains("species") || text.contains("species:") -> species = value.substringAfter(":")
                    header.contains("gender") || text.contains("gender:") -> gender = value.substringAfter(":")
                    header.contains("views") || text.contains("views:") -> views = value.replace(Regex("[^0-9]"), "").toIntOrNull() ?: views
                    header.contains("favorites") || text.contains("favorites:") -> favorites = value.replace(Regex("[^0-9]"), "").toIntOrNull() ?: favorites
                    header.contains("comments") || text.contains("comments:") -> comments = value.replace(Regex("[^0-9]"), "").toIntOrNull() ?: comments
                    header.contains("date") || header.contains("posted") -> if (date.isEmpty()) date = value
                    header.contains("rating") || text.contains("rating:") -> rating = value.substringAfter(":")
                }
            }
        }

        // Direct selectors for beta theme stats container
        doc.select("div.stats-container div.views, .views, .submission-page-stats div[title=\"Views\"], div[title=\"Views\"]").firstOrNull()?.text()?.replace(Regex("[^0-9]"), "")?.toIntOrNull()?.let { views = it }
        doc.select("div.stats-container div.favorites, .favorites, .submission-page-stats div[title=\"Favorites\"], div[title=\"Favorites\"]").firstOrNull()?.text()?.replace(Regex("[^0-9]"), "")?.toIntOrNull()?.let { favorites = it }
        doc.select("div.stats-container div.comments, .comments, .submission-page-stats div[title=\"Comments\"], div[title=\"Comments\"]").firstOrNull()?.text()?.replace(Regex("[^0-9]"), "")?.toIntOrNull()?.let { comments = it }

        val tagElements = doc.select("section.tags-row a, .tags-row .tags a, .submission-sidebar .tags a")
            .ifEmpty { doc.select(".tag a, .tags a, a[href*=\"/search/?q=\"]") }
        val tags = tagElements
            .map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length < 50 }
            .distinctBy { it.lowercase(Locale.ROOT) }

        // 新版式 Download 是 .submission-options 里文本链接直指 d.furaffinity.net;
        // 音乐页还自带 audio#c-musicPlayer_inner[src]，Flash 页自带 ruffle-object/object#flash_embed[data]
        val dlLink = doc.selectFirst("a[href*=\"/download/\"], a.download, a.button[href*=\"d.furaffinity.net\"]")
            ?: doc.select("a").firstOrNull {
                it.text().trim().equals("Download", ignoreCase = true) &&
                    it.attr("href").contains("d.furaffinity.net")
            }
        val audioPlayerSrc = doc.selectFirst("audio#c-musicPlayer_inner[src], audio[src], audio source[src]")
            ?.attr("src")?.trim().orEmpty()
        val flashEmbed = doc.selectFirst(
            "ruffle-object#flash_embed, object#flash_embed, object[type=\"application/x-shockwave-flash\"], ruffle-object[type=\"application/x-shockwave-flash\"]"
        )
        val flashDataSrc = flashEmbed?.attr("data")?.trim().orEmpty()
        // 外链嵌入视频（FA Video Embeds: YouTube / Vimeo / Backblaze / Google Drive）
        val isEmbedPage = doc.selectFirst(".page-content-type-embed, div.submission-video") != null
        val rawEmbedSrc = doc.selectFirst(
            "div.submission-video iframe[src], .page-content-type-embed .submission-area iframe[src]"
        )?.attr("src")?.trim().orEmpty()
            .ifEmpty {
                doc.selectFirst("div.submission-video video[src], div.submission-video video source[src]")
                    ?.attr("src")?.trim().orEmpty()
            }
        val embedUrl = VideoEmbedHelper.normalizeUrl(rawEmbedSrc)
        val openButton = if (isEmbedPage || embedUrl.isNotEmpty()) {
            doc.select("div#submission-options a.button, .submission-controls-upper a.button, div.submission-content-inner a.button")
                .firstOrNull { it.text().trim().equals("Open", ignoreCase = true) }
        } else null
        val externalUrl = VideoEmbedHelper.normalizeUrl(openButton?.attr("href").orEmpty())
        val dlHref = dlLink?.let { absoluteFaUrl(it.attr("href").trim()) }.orEmpty()
        val dlExt = dlHref.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "").lowercase(Locale.ROOT)
        val dlIsAudio = dlExt in com.furflix.app.player.AUDIO_EXTENSIONS
        var fileUrl = when {
            dlIsAudio -> dlHref
            audioPlayerSrc.isNotEmpty() -> absoluteFaUrl(audioPlayerSrc)
            dlHref.isNotEmpty() -> dlHref
            flashDataSrc.isNotEmpty() -> absoluteFaUrl(flashDataSrc)
            fullImageUrl.isNotEmpty() -> fullImageUrl
            else -> ""
        }

        // 文件类型徽标数据：扩展名从下载链接/原图 URL 截取（仅接受 1-5 位小写字母数字，
        // 防止把 CDN 路径里的句点误当扩展名）；fileName 供下载器与阅读器使用
        fun extFromUrl(url: String): String {
            if (url.isEmpty()) return ""
            val path = url.substringBefore('?').substringBefore('#')
            val ext = path.substringAfterLast('.', "").lowercase()
            return if (Regex("^[a-z0-9]{1,5}$").matches(ext)) ext else ""
        }
        val fileExt = extFromUrl(fileUrl).ifEmpty { extFromUrl(fullImageUrl) }
        val fileName = fileUrl.substringBefore('?').substringBefore('#')
            .substringAfterLast('/')
            .takeIf { it.contains('.') }
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?: ""

        var resolution = ""
        var fileSize = ""
        var fileType = ""

        // Flash 作品：ruffle-object/object#flash_embed 携带原始画布尺寸（FA 页面用 Ruffle 模拟播放）
        var flashWidth = 0
        var flashHeight = 0
        if (flashEmbed != null) {
            flashWidth = flashEmbed.attr("data-width").toIntOrNull()
                ?: flashEmbed.attr("width").toIntOrNull() ?: 0
            flashHeight = flashEmbed.attr("data-height").toIntOrNull()
                ?: flashEmbed.attr("height").toIntOrNull() ?: 0
        }

        val statsLabels = doc.select("div.submission-content-stats span.highlight span")
        val statsValues = doc.select("div.submission-content-stats > span:not(.highlight) span")
        var theme = ""
        var embedPlatform = ""
        if (statsLabels.size == statsValues.size) {
            for (i in statsLabels.indices) {
                val label = statsLabels[i].text().trim().lowercase()
                val value = statsValues[i].text().trim()
                when {
                    label.contains("resolution") -> resolution = value
                    label.contains("file size") -> fileSize = value
                    label.contains("platform") -> if (embedPlatform.isEmpty()) embedPlatform = value
                    // 现代版式的 Category/Theme/Species 只在这里出现（旧侧栏选择器拿不到）
                    label.contains("theme") -> if (theme.isEmpty()) theme = value
                    label.contains("species") -> if (species.isEmpty()) species = value
                    label.contains("type") || label.contains("category") -> {
                        if (fileType.isEmpty()) fileType = value
                        if (category.isEmpty()) category = value
                    }
                }
            }
        }
        if (embedPlatform.isEmpty() && (embedUrl.isNotEmpty() || externalUrl.isNotEmpty())) {
            embedPlatform = VideoEmbedHelper.inferPlatform(embedUrl, externalUrl)
        }
        if ((embedUrl.isNotEmpty() || isEmbedPage) && !fileType.equals("Video", ignoreCase = true)) {
            if (category.isEmpty()) category = fileType
            fileType = "Video"
        }

        val commentList = parseCommentsList(doc)

        // 作品所属画廊文件夹（sidebar-lower 的 Folders 区块）
        val folders = parseSubmissionFolders(doc)

        // 封面：音频/文档/Flash 类作品的 img#submissionImg 往往给出高分辨率封面；若无 img#submissionImg
        // （如 Flash 页），则优先取非站点 logo 的 og:image，再按原件时间戳推导缩略图。
        val ogImage = doc.selectFirst("meta[property=\"og:image\"]")?.attr("content")?.trim().orEmpty()
            .let { raw ->
                val abs = if (raw.isNotEmpty()) absoluteFaUrl(raw) else ""
                val isSitePlaceholder = abs.contains("/themes/", ignoreCase = true) ||
                    abs.contains("/media/banners/", ignoreCase = true) ||
                    abs.contains("logo", ignoreCase = true)
                if (abs.isNotEmpty() && !isSitePlaceholder && IMAGE_URL_REGEX.containsMatchIn(abs)) abs else ""
            }
        val derivedCover = fullImageUrl.ifEmpty { ogImage }.ifEmpty { authorAvatar }
        val coverUrl = when {
            IMAGE_URL_REGEX.containsMatchIn(derivedCover) -> derivedCover
            ogImage.isNotEmpty() -> ogImage
            else -> faDerivedThumbnailUrl(submissionId, fileUrl) ?: derivedCover
        }

        // ── minigallery：本作品在作者列表中的位置辅助（2026-12-02 实测结构）──
        //   div#minigallery > section.minigallery-container
        //     > div [3 件更新的作品]
        //     > .minigallery-title  (Main Gallery|Scraps|文件夹 链接 · N submissions · « Newer / Older »)
        //     > div [3 件更旧的作品]
        // 总数只作二分页码上界（可能大于列表实际可见条目，见 wendell123：276 vs 192）；
        // Newer/Older 是站点给出的权威相邻作品，用于校验窗口是否贴合当前作品。
        val miniTitle = doc.selectFirst("div#minigallery .minigallery-title, #minigallery .minigallery-title")
        val miniGalleryHref = miniTitle
            ?.selectFirst("a[href*=\"/gallery/\"], a[href*=\"/scraps/\"]")
            ?.attr("href")?.trim().orEmpty()
        val miniTotal = Regex("""([\d,]+)\s+submissions""", RegexOption.IGNORE_CASE)
            .find(miniTitle?.text().orEmpty())
            ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
            ?: 0
        val miniNav = miniTitle?.selectFirst(".minigallery-navigation")
        fun miniNavId(label: String): String =
            miniNav?.select("a")
                ?.firstOrNull { it.text().contains(label, ignoreCase = true) }
                ?.attr("href")
                ?.let { Regex("""/view/(\d+)/""").find(it)?.groupValues?.get(1) }
                .orEmpty()
        val olderPostId = miniNavId("Older")
        val newerPostId = miniNavId("Newer")

        return Submission(
            id = submissionId,
            title = title,
            author = author,
            authorUsername = authorUsername,
            authorAvatar = authorAvatar,
            thumbnailUrl = coverUrl,
            fullImageUrl = fullImageUrl,
            description = description,
            rating = rating,
            category = category,
            theme = theme,
            species = species,
            gender = gender,
            views = views,
            favorites = favorites,
            comments = commentList.size,
            date = date,
            uploadTimestamp = uploadTimestamp,
            tags = tags,
            fileUrl = fileUrl,
            fileName = fileName,
            fileExt = fileExt,
            flashWidth = flashWidth,
            flashHeight = flashHeight,
            resolution = resolution,
            fileSize = fileSize,
            fileType = fileType,
            embedUrl = embedUrl,
            embedPlatform = embedPlatform,
            externalUrl = externalUrl,
            folders = folders,
            galleryHref = miniGalleryHref,
            galleryTotal = miniTotal,
            olderPostId = olderPostId,
            newerPostId = newerPostId,
            commentList = commentList,
            isFavorited = isFavorited,
            favUrl = favUrl
        )
    }

    /** 站内相对/协议相对链接 → 绝对 https 链接（FA 静态资源常用 //d.furaffinity.net 形态）。 */
    private fun absoluteFaUrl(url: String): String = when {
        url.isEmpty() -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("http") -> url
        url.startsWith("/") -> "$FA_BASE$url"
        else -> "$FA_BASE/$url"
    }

    /** view 页侧栏的 Folders 区块（#submission-sidebar-lower .submission-folder a）。 */
    private fun parseSubmissionFolders(doc: org.jsoup.nodes.Document): List<GalleryFolder> {
        val anchors = doc.select("#submission-sidebar-lower .submission-folder a")
            .ifEmpty { doc.select(".folder-list-container .submission-folder a") }
        val folders = mutableListOf<GalleryFolder>()
        for (a in anchors) {
            val folder = parseFolderAnchor(a, "") ?: continue
            if (folders.any { it.id == folder.id }) continue
            folders.add(folder)
        }
        return folders
    }

    /**
     * 评论解析（view 页与 journal 页同构，共用）。
     * FA encodes reply nesting as a shrinking container width:
     * style="width:N%" → indentation = 100 - N (iOS FAPageComment).
     */
    private fun parseCommentsList(scope: org.jsoup.nodes.Element): List<Comment> {
        val comments = mutableListOf<Comment>()
        for (commentEl in scope.select("div.comment_container")) {
            val indentation = Regex("width:(\\d+)%").find(commentEl.attr("style"))
                ?.groupValues?.get(1)?.toIntOrNull()
                ?.let { w -> (100 - w).coerceAtLeast(0) } ?: 0

            // Anchor is <a id="cid:N"> — the comment_anchor class is not always
            // present, so fall back to any cid: anchor in the container.
            val commentId = (
                commentEl.selectFirst("a.comment_anchor")?.id()
                    ?: commentEl.selectFirst("a[id^=\"cid:\"]")?.id()
                )?.removePrefix("cid:")?.trim().orEmpty()

            if (commentId.isEmpty()) {
                // Without a cid the row can't be keyed or threaded — drop it
                // rather than render a duplicate-keyed ghost.
                Log.w("FurScraper", "Skipping comment container without cid anchor")
                continue
            }

            try {
                val timestamp = commentEl.attr("data-timestamp").toLongOrNull() ?: 0

                val avatarEl = commentEl.selectFirst("img.comment_useravatar")
                val commentUsername = avatarEl?.attr("alt")?.trim().orEmpty()
                val commentAvatar = resolveAvatarUrl(avatarEl?.attr("src"), commentUsername)

                val displayNameEl = commentEl.selectFirst("a.c-usernameBlock__displayName span.js-displayName")
                val commentAuthor = displayNameEl?.text()?.trim() ?: commentUsername

                val commentTitle = commentEl.selectFirst("comment-title")?.text()?.trim() ?: ""

                val commentTextEl = commentEl.selectFirst("comment-user-text")
                commentTextEl?.select("a[href^=\"/\"]")?.forEach {
                    it.attr("href", "$FA_BASE${it.attr("href")}")
                }
                val commentText = commentTextEl?.text()?.trim() ?: ""

                comments.add(Comment(
                    id = commentId,
                    author = commentAuthor,
                    authorUsername = commentUsername,
                    authorAvatar = commentAvatar,
                    title = commentTitle,
                    text = commentText,
                    timestamp = timestamp,
                    indentation = indentation
                ))
            } catch (e: Exception) {
                // Hidden-comment degradation (iOS FAPageComment): keep the row
                // with its cid/indentation instead of dropping it, so the page
                // never loses a comment and counts stay consistent.
                Log.w("FurScraper", "Comment $commentId degraded to hidden: ${e.message}")
                comments.add(Comment(id = commentId, indentation = indentation))
            }
        }
        return comments
    }

    suspend fun getUserProfile(username: String): com.furflix.app.data.model.UserProfile = withContext(Dispatchers.IO) {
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
        if (isGuestGate(doc)) throw GuestBlockedException()

        // iOS approach: look for the watch/unwatch button in userpage-nav-interface-buttons
        val watchBtn = doc.selectFirst("userpage-nav-interface-buttons a.button")
        val watchUrlAttr = watchBtn?.attr("href") ?: ""
        val watchUrl = if (watchUrlAttr.isNotEmpty() && !watchUrlAttr.startsWith("http")) {
            "$FA_BASE$watchUrlAttr"
        } else watchUrlAttr

        // iOS approach: watching = URL path starts with /unwatch/
        val isWatching = watchUrlAttr.startsWith("/unwatch/")

        // 头像只认页面所有者容器，并优先筛选 a.furaffinity.net（排除 avatar-decor 叠层与勋章图）：
        // 登录态页头菜单里的 loggedin_user_avatar 同样带 `avatar` 类且文档顺序更靠前，绝不能命中。
        val pageOwnerHref = doc.selectFirst("userpage-nav-avatar a[href*=\"/user/\"], userpage-nav-header a[href*=\"/user/\"]")
            ?.attr("href").orEmpty()
        val pageOwnerFromDom = if (pageOwnerHref.contains("/user/")) {
            pageOwnerHref.substringAfter("/user/").substringBefore("/").trim()
        } else ""
        val ownerCandidates = listOf(cleanUsername, pageOwnerFromDom)
            .flatMap { listOf(it, FurSession.canonicalFaSlug(it)) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(java.util.Locale.ROOT) }
        fun extractImgSrc(el: org.jsoup.nodes.Element): String =
            el.attr("src").trim().ifEmpty { el.attr("data-src").trim() }
        val avatarCandidates = doc.select(
            "userpage-nav-avatar img, userpage-nav-header a[href*=\"/user/\"] img, " +
                "#userpage-header img, .userpage-avatars img, img.user-nav-avatar"
        ).filter { el ->
            val src = extractImgSrc(el)
            src.isNotEmpty() &&
                !el.hasClass("loggedin_user_avatar") &&
                !src.contains("/avatar-decor/", ignoreCase = true) &&
                !src.contains("/badges/", ignoreCase = true) &&
                !src.contains("/themes/", ignoreCase = true)
        }
        val avatarEl = avatarCandidates.firstOrNull { el ->
            extractImgSrc(el).contains("a.furaffinity.net", ignoreCase = true)
        } ?: avatarCandidates.firstOrNull()
        val rawAvatar = avatarEl?.let { extractImgSrc(it) }.orEmpty()
        // 双保险：文件名必须属于页面所有者（含规范 slug 与 DOM 权威所有者名），否则走 slug 回落
        val avatarBelongsToOwner = rawAvatar.isEmpty() ||
            ownerCandidates.any { candidate -> rawAvatar.contains("/$candidate.", ignoreCase = true) }
        val fallbackOwner = pageOwnerFromDom.ifEmpty { cleanUsername }
        val avatarUrl = resolveAvatarUrl(
            rawSrc = if (avatarBelongsToOwner) rawAvatar else "",
            fallbackUsername = fallbackOwner
        )

        fun normalizeBannerSrc(raw: String): String {
            val s = raw.trim()
            if (s.isEmpty()) return ""
            return when {
                s.startsWith("http", ignoreCase = true) -> s
                s.startsWith("//") -> "https:$s"
                else -> "$FA_BASE/${s.trimStart('/')}"
            }
        }
        fun extractBannerFromEl(el: org.jsoup.nodes.Element): String {
            val direct = el.attr("src").trim().ifEmpty { el.attr("data-src").trim() }
            if (direct.isNotEmpty()) return direct
            return el.parent()?.selectFirst("source[srcset]")?.attr("srcset")
                ?.substringBefore(" ")?.substringBefore(",")?.trim().orEmpty()
        }
        // 用户自定义个人页横幅（排除站点推广 map / /media/banners/ / /themes/）；
        // 若用户未设置个人横幅，另提取 <site-banner> 非 theme 图作 fallbackBannerUrl，
        // 避免用户主页头部只剩纯渐变（同时保持关注列表卡片只认个人横幅/最新作品）。
        val bannerCandidates = doc.select("site-banner picture img, site-banner img, #header a img, img.sitebanner")
        val customBannerEl = bannerCandidates.firstOrNull { el ->
            val raw = extractBannerFromEl(el)
            raw.isNotEmpty() &&
                !el.hasAttr("usemap") &&
                !raw.contains("/media/banners/", ignoreCase = true) &&
                !raw.contains("/themes/", ignoreCase = true)
        }
        var bannerUrl = customBannerEl?.let { normalizeBannerSrc(extractBannerFromEl(it)) }.orEmpty()
        if (bannerUrl.isEmpty()) {
            val bgRaw = doc.select("site-banner, #header, userpage-nav-header")
                .mapNotNull { el ->
                    val st = el.attr("style")
                    Regex("""background-image\s*:\s*url\(['"]?([^'")]+)['"]?\)""", RegexOption.IGNORE_CASE)
                        .find(st)?.groupValues?.get(1)?.trim()
                }
                .firstOrNull { raw ->
                    raw.isNotEmpty() &&
                        !raw.contains("/media/banners/", ignoreCase = true) &&
                        !raw.contains("/themes/", ignoreCase = true)
                }
            if (!bgRaw.isNullOrEmpty()) bannerUrl = normalizeBannerSrc(bgRaw)
        }
        val siteFallbackEl = bannerCandidates.firstOrNull { el ->
            val raw = extractBannerFromEl(el)
            raw.isNotEmpty() &&
                !el.hasAttr("usemap") &&
                !raw.contains("/themes/", ignoreCase = true)
        }
        val fallbackBannerUrl = if (bannerUrl.isNotEmpty()) {
            ""
        } else {
            siteFallbackEl?.let { normalizeBannerSrc(extractBannerFromEl(it)) }.orEmpty()
        }

        // Display name: iOS uses c-usernameBlock a.c-usernameBlock__displayName
        val displayName = doc
            .selectFirst("a.c-usernameBlock__displayName, userpage-nav-header .c-usernameBlock__displayName")
            ?.text()?.trim()
            ?.trimStart('~', '!')
            ?: username

        // User title ("Fursuiter | Registered: ...") — own text of span.user-title before the pipe
        val userTitleEl = doc.selectFirst("span.user-title")
        val userTitle = userTitleEl?.ownText()
            ?.substringBefore('|')?.trim() ?: ""

        // Registration date — the popup_date inside user-title carries title="19 years ago"
        val registeredText = userTitleEl?.selectFirst("span.popup_date")?.attr("title")?.trim() ?: ""

        // PM (note) link sits next to the watch button
        val noteUrlAttr = doc.selectFirst("userpage-nav-interface-buttons a[href*=\"/newpm/\"]")?.attr("href") ?: ""
        val noteUrl = if (noteUrlAttr.isNotEmpty() && !noteUrlAttr.startsWith("http")) {
            "$FA_BASE$noteUrlAttr"
        } else noteUrlAttr

        // Profile bio text — .userpage-profile, keeping <br> line breaks via marker chars
        val profileEl = doc.selectFirst(".userpage-profile")
        // 富文本 HTML（iconusername 内联头像/bbcode），BioCard 富渲染用；
        // 站内相对链接须在抽取前绝对化（HtmlTextView 的 parseFaLink 才能站内路由）
        profileEl?.select("a[href^=\"/\"]")?.forEach { it.attr("href", "$FA_BASE${it.attr("href")}") }
        val profileTextHtml = profileEl?.html()?.trim() ?: ""
        profileEl?.select("br")?.forEach { it.after(org.jsoup.nodes.TextNode("")) }
        val profileText = (profileEl?.text() ?: "")
            .replace("", "\n")
            .lines().joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        // Stats block: <h2>Stats</h2> section with "Views: 78297 Submissions: 498 ..." cells
        var views = 0
        var galleryCount = 0
        var favoritesCount = 0
        var commentsCount = 0
        var journalsCount = 0
        val statsH2 = doc.select("h2").firstOrNull { it.text().trim().equals("Stats", ignoreCase = true) }
        val statsText = statsH2?.closest("section")?.text() ?: ""
        fun statValue(label: String): Int =
            Regex("$label:\\s*([\\d,]+)").find(statsText)?.groupValues?.get(1)
                ?.replace(",", "")?.toIntOrNull() ?: 0
        if (statsText.isNotEmpty()) {
            views = statValue("Views")
            galleryCount = statValue("Submissions")
            favoritesCount = statValue("Favs")
            commentsCount = statValue("Comments Earned")
            journalsCount = statValue("Journals")
        }

        // Watchers / Watching counts live in "View List (Watched by 2944)" links
        var watchersCount = 0
        var watchingCount = 0
        doc.selectFirst("a[href*=\"/watchlist/to/\"]")?.text()?.let { text ->
            watchersCount = Regex("Watched by\\s*([\\d,]+)").find(text)
                ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: 0
        }
        doc.selectFirst("a[href*=\"/watchlist/by/\"]")?.text()?.let { text ->
            watchingCount = Regex("Watching\\s*([\\d,]+)").find(text)
                ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: 0
        }

        // Legacy fallback for stats if the new selectors found nothing
        if (galleryCount == 0 && favoritesCount == 0) {
            val statElements = doc.select("userpage-nav-stat")
            for (el in statElements) {
                val label = el.selectFirst("span")?.text()?.trim()?.lowercase() ?: ""
                val value = el.selectFirst("b")?.text()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0
                when {
                    label.contains("gallery") -> galleryCount = value
                    label.contains("favorite") -> favoritesCount = value
                    label.contains("watcher") -> watchersCount = value
                    label.contains("watching") -> watchingCount = value
                    label.contains("comment") -> commentsCount = value
                }
            }
        }

        // Profile questions: "Accepting Trades", "Accepting Commissions", "Character Species"
        var acceptingTrades = ""
        var acceptingCommissions = ""
        var species = ""
        for (row in doc.select("#userpage-contact-item .table-row")) {
            val question = row.selectFirst(".userpage-profile-question")?.text()?.trim() ?: continue
            val value = row.text().removePrefix(question).trim()
            when {
                question.contains("Accepting Trades", true) -> acceptingTrades = value
                question.contains("Accepting Commissions", true) -> acceptingCommissions = value
                question.contains("Character Species", true) -> species = value
            }
        }

        // Contact links — icon class carries the type (contact-icon-website etc.)
        val contactLinks = doc.select(".user-contact-item").mapNotNull { item ->
            val type = item.selectFirst("img[class*=\"contact-icon-\"]")?.classNames()
                ?.firstOrNull { it.startsWith("contact-icon-") }
                ?.removePrefix("contact-icon-") ?: "link"
            val info = item.selectFirst(".user-contact-user-info") ?: return@mapNotNull null
            val label = info.selectFirst("strong")?.text()?.trim()
                ?.ifEmpty { null } ?: type.replaceFirstChar { it.uppercase() }
            val anchor = info.selectFirst("a") ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            val text = anchor.text().trim()
            // Some links (e.g. Website) use javascript:void(0) — keep the visible text instead
            val linkUrl = when {
                href.startsWith("http") -> href
                text.startsWith("http") -> text
                text.contains(".") && !text.contains(" ") -> "https://$text"
                else -> return@mapNotNull null
            }
            com.furflix.app.data.model.ContactLink(type = type, label = label, url = linkUrl)
        }

        // Gallery folders：现代主题的用户页已不含文件夹列表（只在 /gallery/ 页侧栏，
        // 由 ViewModel 经 getUserGalleryFolders 从画廊页解析补取）；此处仅兜底扫描
        // 经典主题仍内嵌的文件夹列表区块。范围必须限定在 folder 类容器内——正文
        // BBCode 里用户手贴的 /folder/ 链接（如 HungryDevilGoat 用户页）不算文件夹
        // 列表，误收会让 ViewModel 误判"已有文件夹"而跳过画廊页的真实树。
        val folders = doc.select(
            "[class*=folder-list] a[href*=/folder/], [class*=user-folders] a[href*=/folder/], " +
                "[class*=folder-controls] a[href*=/folder/], [id*=folder] a[href*=/folder/]"
        )
            .mapNotNull { parseFolderAnchor(it, "") }
            .distinctBy { it.id }

        com.furflix.app.data.model.UserProfile(
            username = username,
            displayName = displayName,
            avatarUrl = avatarUrl,
            bannerUrl = bannerUrl,
            fallbackBannerUrl = fallbackBannerUrl,
            isWatching = isWatching,
            watchUrl = watchUrl,
            profileText = profileText,
            profileTextHtml = profileTextHtml,
            galleryCount = galleryCount,
            favoritesCount = favoritesCount,
            watchersCount = watchersCount,
            watchingCount = watchingCount,
            commentsCount = commentsCount,
            userTitle = userTitle,
            registeredText = registeredText,
            noteUrl = noteUrl,
            views = views,
            journalsCount = journalsCount,
            acceptingTrades = acceptingTrades,
            acceptingCommissions = acceptingCommissions,
            species = species,
            contactLinks = contactLinks,
            folders = folders
        )
    }

    suspend fun toggleWatch(watchUrl: String): Boolean = withCfGuard(watchUrl) {
        withContext(Dispatchers.IO) {
            val reqBuilder = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "$FA_BASE/")
            FurHeaders.applyFormHints(reqBuilder)
            val watchHost = runCatching { java.net.URI(watchUrl).host.orEmpty() }.getOrDefault("")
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
                    // 关注状态已变：该用户页与首页的 HTML 都立即过期。UserViewModel 在成功后
                    // 会立刻 loadProfileInternal()，不驱逐就会把旧的 isWatching 写回去。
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
            val favHost = runCatching { java.net.URI(favUrl).host.orEmpty() }.getOrDefault("")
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
                // 会话过期时 FA 会 302 到 /login/，OkHttp 跟随后状态码仍是 2xx——
                // 必须复核最终落地 URL，否则收藏被静默判成"成功"
                val ok = response.isSuccessful && !response.request.url.encodedPath.contains("/login/")
                if (ok) {
                    // 收藏状态已变：对应 /view/{id}/ 与当前用户收藏列表都必须失效，
                    // 否则 MainViewModel 的同步会读回旧 HTML 并覆盖乐观更新。
                    htmlCacheEvictViewPages(favUrl)
                    AppLog.info("HttpScraper", "toggleFavorite HTTP ${response.code} ok ($finalUrl) headers=[$hdrs]")
                } else {
                    AppLog.warning("HttpScraper", "toggleFavorite failed HTTP ${response.code} finalUrl=$finalUrl headers=[$hdrs]")
                }
                ok
            }
        }
    }

    /**
     * Returns (users, hasNextPage) for "users I am watching".
     * Endpoint: https://www.furaffinity.net/watchlist/by/{username}?page=N
     */
    suspend fun getWatchlistBy(
        username: String,
        page: Int = 1
    ): Pair<List<com.furflix.app.data.model.WatchlistUser>, Boolean> = withContext(Dispatchers.IO) {
        val doc = fetchDocument("$FA_BASE/watchlist/by/$username?page=$page")
        if (isGuestGate(doc)) throw GuestBlockedException()
        parseWatchlistPage(doc, "by")
    }

    /**
     * Returns (users, hasNextPage) for "users watching me" (Followers tab).
     * Endpoint: https://www.furaffinity.net/watchlist/to/{username}?page=N
     */
    suspend fun getWatchlistTo(
        username: String,
        page: Int = 1
    ): Pair<List<com.furflix.app.data.model.WatchlistUser>, Boolean> = withContext(Dispatchers.IO) {
        val doc = fetchDocument("$FA_BASE/watchlist/to/$username?page=$page")
        if (isGuestGate(doc)) throw GuestBlockedException()
        parseWatchlistPage(doc, "to")
    }

    /**
     * Parse the /watchlist/by and /watchlist/to pages.
     * Each user lives in <div class="watch-list-items watch-row ..."> with an
     * <a href="/user/{name}/"> inside a <span class="c-usernameBlockSimple__displayName">.
     * The `title` attribute on the displayName span holds the canonical lowercase username.
     * Pagination is form-based: the "Next" button has `disabled=""` when there is no next page.
     *
     * Returns (unique users, hasNextPage).
     */
    private fun parseWatchlistPage(doc: org.jsoup.nodes.Document, label: String = ""): Pair<List<com.furflix.app.data.model.WatchlistUser>, Boolean> {
        val rawItems = doc.select("div.watch-list-items")
        AppLog.debug("FurScraper", "parseWatchlistPage[$label]: rawItems=${rawItems.size}")

        if (rawItems.isEmpty()) {
            AppLog.warning("FurScraper", "parseWatchlistPage[$label]: 0 items (title='${doc.title()}')")
        }

        var skippedFlexHidden = 0
        var skippedNoLink = 0
        var skippedEmptyUsername = 0

        val users = rawItems.mapNotNull { item ->
            // Skip the empty placeholder rows FA uses for flex layout
            if (item.classNames().contains("flex-hidden-item-watches")) {
                skippedFlexHidden++
                return@mapNotNull null
            }
            val link = item.selectFirst("a[href*=\"/user/\"]")
            if (link == null) {
                skippedNoLink++
                return@mapNotNull null
            }

            val href = link.attr("href")
            val extractedUsername = href.substringAfter("/user/").substringBefore("/")
            if (extractedUsername.isEmpty()) {
                skippedEmptyUsername++
                return@mapNotNull null
            }

            // Prefer the displayName span (text = display name, title = canonical lowercase)
            val displayNameEl = item.selectFirst(".c-usernameBlockSimple__displayName")
            val displayName = displayNameEl?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: link.text().trim().takeIf { it.isNotEmpty() }
                ?: extractedUsername

            com.furflix.app.data.model.WatchlistUser(
                username = extractedUsername,
                displayName = displayName,
                avatarUrl = "" // /watchlist/by and /watchlist/to do not expose avatars; WatchlistScreen falls back to a.furaffinity.net/{user}.gif
            )
        }.distinctBy { it.username.lowercase() }

        AppLog.debug(
            "FurScraper",
            "parseWatchlistPage[$label]: parsed=${users.size}, skipped=$skippedFlexHidden/$skippedNoLink/$skippedEmptyUsername"
        )

        // Form-based pagination: the "Next 200" button is disabled when there is no next page.
        // Section structure:
        //   <div class="section-footer watchlist-navigation">
        //     <div class="floatright">
        //       <form method="get" action="/watchlist/by/{user}">
        //         <input type="hidden" name="page" value="N">
        //         <button class="button" type="submit" disabled>Next 200</button>
        //       </form>
        //     </div>
        //   </div>
        val nextButton = doc.selectFirst("div.section-footer div.floatright form button[type=\"submit\"]")
        val hasNext = nextButton?.let { !it.hasAttr("disabled") } ?: false
        AppLog.debug("FurScraper", "parseWatchlistPage[$label]: nextButtonFound=${nextButton != null}, hasNext=$hasNext")

        return Pair(users, hasNext)
    }
}