package com.furflix.app.data.remote

import java.util.Locale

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

    private data class Entry(val html: String, val storedAtMs: Long)

    private val entries = object : LinkedHashMap<String, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > maxEntries
    }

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
        if (ttlMs <= 0L || clock() - entry.storedAtMs > ttlMs) {
            entries.remove(key)
            totalChars -= entry.html.length
            return null
        }
        return entry.html
    }

    /** 写入缓存；正文超过单条字符上限时直接放弃（不值得挤掉其它条目）。 */
    @Synchronized
    fun put(key: String, html: String) {
        if (html.isEmpty()) return
        if (html.length > maxChars) return
        entries.remove(key)?.let { totalChars -= it.html.length }
        entries[key] = Entry(html, clock())
        totalChars += html.length
        while (totalChars > maxChars && entries.isNotEmpty()) {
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
         * 缓存键：URL 归一化（去 fragment、统一小写 host）+ cookie 指纹。
         * `query` 必须保留——`/browse/?page=2` 与 `/browse/` 是不同页面。
         */
        fun keyFor(url: String, cookieHeader: String): String {
            val normalized = url.substringBefore('#').let { raw ->
                val schemeEnd = raw.indexOf("://")
                if (schemeEnd < 0) raw else {
                    val scheme = raw.substring(0, schemeEnd)
                    val rest = raw.substring(schemeEnd + 3)
                    val slash = rest.indexOf('/')
                    val host = if (slash < 0) rest else rest.substring(0, slash)
                    val tail = if (slash < 0) "" else rest.substring(slash)
                    "$scheme://${host.lowercase(Locale.ROOT)}$tail"
                }
            }
            val fingerprint = if (cookieHeader.isEmpty()) 0 else cookieHeader.hashCode()
            return "$fingerprint|$normalized"
        }
    }
}
