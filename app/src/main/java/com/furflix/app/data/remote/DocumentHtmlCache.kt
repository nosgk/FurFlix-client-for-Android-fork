package com.furflix.app.data.remote

import java.util.Locale

/** 响应缓存指令的落地分类。 */
internal enum class Cacheability {
    /** 可按页面 TTL 写入内存缓存。 */ CACHEABLE,
    /** 可缓存，但受响应 `max-age` 约束（短于页面 TTL 时以响应为准）。 */ CACHEABLE_WITH_MAX_AGE,
    /** 每次复用前须回源；无验证器时不得复用旧正文。 */ NO_CACHE,
    /** 不得存储。 */ NO_STORE
}

/**
 * 文档 HTML 的**内存**LRU 缓存（替代原先 8MB 的 OkHttp 磁盘 Cache）。
 *
 * ## 为什么磁盘 Cache 必须撤掉（实测结论）
 *
 * 对 FA 七类文档页（home/browse/search/userpage/view/gallery/msgcenter）实测：
 *
 * | 响应头 | 实测值 |
 * |---|---|
 * | `ETag` | **null**（7/7） |
 * | `Last-Modified` | **null**（7/7） |
 * | `Cache-Control` | `no-cache` |
 * | `Content-Length` | **null**（chunked） |
 * | `Cf-Cache-Status` | `DYNAMIC` |
 *
 * 没有 `ETag`/`Last-Modified` 就没有条件请求，没有 `max-age`/`Expires` 就没有新鲜期
 * ——OkHttp 的 `Cache` 对这类响应**一次命中都不可能**，只会把每个页面正文完整写盘
 * 再完整读回，额外付出序列化与磁盘 IO。实测连续两次 `browse/` 均为 200 + 完整
 * 116KB 重传，正是这个结论的直接证据。
 *
 * 而真正需要缓存的是「用户翻回上一页 / 重复打开同一作品」这种**秒级回访**，它的
 * 时间尺度远短于站点内容变化的尺度，用内存持有解压后的 HTML 既省一次磁盘往返，
 * 也省一次网络往返。
 *
 * ## 键与隔离
 *
 * 键 = `url` + cookie 指纹。同一 URL 在「未登录 / 已登录 / 强制 NSFW」三种会话态下
 * 服务端返回的正文不同（FA 会按会话折叠成人内容），不隔离就会串页。指纹用 cookie
 * 串的哈希，避免把敏感 cookie 明文留在缓存键里。
 *
 * ## 容量
 *
 * 双约束：条目数 + 累计字符数。`view` 页实测解码后可达 2MB，只按条数限制会让
 * 几十个详情页吃掉上百 MB，因此字符数才是主约束。
 */
internal class DocumentHtmlCache(
    private val maxEntries: Int = 48,
    private val maxChars: Int = 8_000_000,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    private data class Entry(val html: String, val storedAtMs: Long, val maxAgeMs: Long?)

    /**
     * 访问序 LinkedHashMap。淘汰一律走 [evictOverflow]，**不要**在
     * `removeEldestEntry` 里做：那个钩子在 `put` 内部被调用，此时
     * [totalChars] 还没加上新条目，扣减会与调用方的记账互相踩。
     */
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    private var totalChars = 0L

    /** 缓存条数（诊断用）。 */
    val size: Int
        @Synchronized get() = entries.size

    /** 累计持有字符数（诊断用）。 */
    val charCount: Long
        @Synchronized get() = totalChars

    /**
     * 取缓存；未命中、已过期或内容已被清空（null）时返回 null。
     * 命中会把条目移到 LRU 尾部（`accessOrder = true` 的副作用）。
     */
    @Synchronized
    fun get(key: String, ttlMs: Long): String? {
        val entry = entries[key] ?: return null
        // 响应自带的 max-age 与页面类型 TTL 取小：前者是源站的明确声明，
        // 不能因为应用侧「短窗」更长就继续复用已过期正文。
        val effectiveTtl = entry.maxAgeMs?.let { minOf(ttlMs, it) } ?: ttlMs
        if (effectiveTtl <= 0L || clock() - entry.storedAtMs >= effectiveTtl) {
            entries.remove(key)
            totalChars -= entry.html.length
            return null
        }
        return entry.html
    }

    /** 写入缓存；正文超过单条字符上限时直接放弃（不值得挤掉其它条目）。 */
    @Synchronized
    fun put(key: String, html: String, maxAgeMs: Long? = null) {
        if (html.isEmpty()) return
        if (html.length > maxChars) return
        if (maxAgeMs != null && maxAgeMs <= 0L) {
            // 明确的「已不新鲜」：不写入，且不能留下同键的旧正文继续被命中。
            entries.remove(key)?.let { totalChars -= it.html.length }
            return
        }
        entries.remove(key)?.let { totalChars -= it.html.length }
        entries[key] = Entry(html, clock(), maxAgeMs)
        totalChars += html.length
        evictOverflow()
    }

    /** 按 URL 前缀驱逐（下拉刷新 / 单页强制重取）。返回删除条数。 */
    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean): Int {
        var removed = 0
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (predicate(entry.key)) {
                totalChars -= entry.value.html.length
                iterator.remove()
                removed++
            }
        }
        return removed
    }

    /** 只驱逐某个 URL（忽略会话指纹：登出/关注变化后所有会话视图都已过期）。 */
    @Synchronized
    fun removeUrl(url: String): Int {
        val needle = normalizeUrl(url)
        return removeMatching { urlOfKey(it) == needle }
    }

    /** 单个会话变体是否仍持有可用正文（诊断/测试用）。 */
    @Synchronized
    fun contains(key: String): Boolean = entries.containsKey(key)

    /**
     * 双约束淘汰：条数与字符数共用一条路径，保证 [totalChars] 永远等于
     * 当前持有正文长度之和。访问序模式下 `keys.first()` 即最久未用。
     */
    private fun evictOverflow() {
        while ((entries.size > maxEntries || totalChars > maxChars) && entries.isNotEmpty()) {
            val eldestKey = entries.keys.first()
            val removed = entries.remove(eldestKey) ?: break
            totalChars -= removed.html.length
        }
    }

    /** 清空（登出、切换会话、CF clearance 变化时调用）。 */
    @Synchronized
    fun clear() {
        entries.clear()
        totalChars = 0L
    }

    companion object {

        /** 详情页（`/view/<id>/`）：正文最大、回访最频繁（在详情↔列表间来回）。 */
        private const val TTL_VIEW_MS = 180_000L

        /** 列表/画廊/搜索：翻页后回退常见，但内容更新较快，只给短窗。 */
        private const val TTL_LIST_MS = 25_000L

        /** 首页与消息中心：变化最快。 */
        private const val TTL_ROOT_MS = 30_000L

        /** 其它页面（journal/user/watchlist 等）的保守默认值。 */
        private const val TTL_DEFAULT_MS = 45_000L

        /** 按 URL 形态给出该页可接受的缓存时长。 */
        fun ttlMsFor(url: String): Long {
            val lower = url.lowercase(Locale.ROOT)
            val path = lower.substringAfter("furaffinity.net", "")
            return when {
                path.startsWith("/view/") -> TTL_VIEW_MS
                path.isEmpty() || path == "/" -> TTL_ROOT_MS
                path.startsWith("/msg/") -> TTL_ROOT_MS
                path.startsWith("/browse") ||
                    path.startsWith("/search") ||
                    path.startsWith("/gallery/") ||
                    path.startsWith("/scraps/") ||
                    path.startsWith("/favorites/") ||
                    path.startsWith("/all") -> TTL_LIST_MS
                else -> TTL_DEFAULT_MS
            }
        }

        /**
         * 缓存键：URL 归一化（去 fragment、统一小写 host）+ 会话指纹。
         * `query` 必须保留——`/browse/?page=2` 与 `/browse/` 是不同页面。
         *
         * 指纹是完整 cookie 串的 SHA-256 前 16 字节（十六进制），不用
         * `String.hashCode()`：32 位哈希会碰撞，碰撞即等于把「登录/强制 NSFW」
         * 正文串给另一会话。salt 让指纹不能离线反查弱 cookie 组合。
         */
        fun keyFor(url: String, cookieHeader: String): String {
            val normalized = normalizeUrl(url)
            return "${fingerprint(cookieHeader)}|$normalized"
        }

        /** 缓存键的 URL 部分（用于按页面驱逐，忽略会话指纹）。 */
        fun urlOfKey(key: String): String = key.substringAfter('|', "")

        /** 与 [keyFor] 相同规则的 URL 归一化（去 fragment、host 小写、保留 query/path）。 */
        fun normalizeUrl(raw: String): String = raw.substringBefore('#').let { url ->
            val schemeEnd = url.indexOf("://")
            if (schemeEnd < 0) url else {
                val scheme = url.substring(0, schemeEnd)
                val rest = url.substring(schemeEnd + 3)
                val slash = rest.indexOf('/')
                val host = if (slash < 0) rest else rest.substring(0, slash)
                val tail = if (slash < 0) "" else rest.substring(slash)
                "$scheme://${host.lowercase(Locale.ROOT)}$tail"
            }
        }

        /**
         * 解析响应缓存指令。`no-store` 不保留；`no-cache`（含 `Pragma: no-cache`）
         * 每次复用前须回源，本缓存无验证器，故按不可复用处理；`max-age=0` 同样
         * 视为不新鲜；其余（含没有头的响应、`max-age>0`、`private`）允许按页面 TTL
         * 缓存，但不得超过 `max-age`。
         *
         * 只传单个 header 值会漏掉「前一条 no-store、后一条 private」这种多行
         * Cache-Control；调用方应传入合并后的值（OkHttp `headers.values("Cache-Control")`）。
         */
        fun cacheDirective(cacheControl: String?, pragma: String?): Cacheability {
            val cc = cacheControl.orEmpty().lowercase(Locale.ROOT)
            val directives = cc.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val names = directives.map { it.substringBefore('=').trim() }
            if (names.contains("no-store")) return Cacheability.NO_STORE
            if (names.contains("no-cache") || pragma.orEmpty().lowercase(Locale.ROOT).contains("no-cache")) {
                return Cacheability.NO_CACHE
            }
            val maxAge = directives.firstNotNullOfOrNull { directive ->
                if (directive.startsWith("max-age=")) {
                    directive.substringAfter('=').trim().trim('"').toLongOrNull()
                } else null
            }
            if (maxAge != null && maxAge <= 0L) return Cacheability.NO_CACHE
            return if (maxAge != null) Cacheability.CACHEABLE_WITH_MAX_AGE else Cacheability.CACHEABLE
        }

        /** 响应 `max-age` 换算的毫秒值；没有或非法返回 null，`max-age<=0` 返回 0（调用方据此拒绝写入）。 */
        fun maxAgeMsOf(cacheControl: String?): Long? {
            val maxAge = cacheControl.orEmpty().lowercase(Locale.ROOT)
                .split(',').map { it.trim() }
                .firstNotNullOfOrNull { directive ->
                    if (directive.startsWith("max-age=")) {
                        directive.substringAfter('=').trim().trim('"').toLongOrNull()
                    } else null
                } ?: return null
            if (maxAge <= 0L) return 0L
            return if (maxAge > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else maxAge * 1000L
        }

        /**
         * 进程内按会话指纹隔离的短窗私有缓存准入判定：
         *  - `no-store` 与显式 `max-age=0` 一律禁止写入并驱逐旧条目；
         *  - FA 全站 7 类页面均回 `Cache-Control: no-cache`（意在禁止共享 CDN/代理缓存用户态
         *    HTML），本缓存严格按完整 Cookie SHA-256 指纹隔离、仅存于进程内存 25–180s，
         *    且收藏/关注/刷新/登出时显式驱逐，允许缓存以消除秒级回访的 380ms 整页往返。
         */
        fun allowsPrivateShortCache(directive: Cacheability, maxAgeMs: Long?): Boolean {
            if (directive == Cacheability.NO_STORE) return false
            if (maxAgeMs != null && maxAgeMs <= 0L) return false
            return true
        }

        private fun fingerprint(cookieHeader: String): String {
            if (cookieHeader.isEmpty()) return "anon"
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest((COOKIE_FINGERPRINT_SALT + cookieHeader).toByteArray(Charsets.UTF_8))
            val out = StringBuilder(digest.size * 2)
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
            }
            return out.toString()
        }

        private const val COOKIE_FINGERPRINT_SALT = "furflix-doc-cache-v2:"
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
