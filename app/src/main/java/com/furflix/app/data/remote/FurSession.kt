package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import com.furflix.app.data.log.AppLog
import android.webkit.CookieManager

/**
 * FA 会话与 cookie 管理(从 FurAffinityScraper 抽出,REFACTOR-004)。
 *
 * 职责边界:
 *  - 持有登录态(`loggedIn` / `username`)与登录时的会话 cookie 快照;
 *  - 在系统 CookieManager 与抓取链路之间搬运 cookie;
 *  - 提供合并后的 Cookie 请求头(合并策略见 [CookieMerger])。
 *
 * 不负责:页面抓取、HTML 解析、分页游标 —— 那些留在 [FurAffinityScraper]。
 *
 * 为什么是 object:与 [UserAgent] / [CloudflareGate] 同为进程级单例,
 * 与系统 CookieManager 的生命周期对齐。抽出的收益是 FurAffinityScraper
 * 不再混杂会话状态,便于单独演进与替换(例如未来引入 DI)。
 */
object FurSession {

    /** FA 全部子域(页面 / 原图 CDN / 缩略图 CDN / 头像 CDN)。 */
    private val FA_COOKIE_ORIGINS = listOf(
        "https://furaffinity.net",
        "https://www.furaffinity.net",
        "https://d.furaffinity.net",
        "https://t.furaffinity.net",
        "https://a.furaffinity.net"
    )

    /** 页面 + 验证 WebView 共用的两个主域。 */
    private val FA_PAGE_ORIGINS = listOf("https://furaffinity.net", "https://www.furaffinity.net")

    /** 会话 cookie(按名索引)。FA 真实登录 cookie 名为 "a" 与 "b"。使用线程安全容器避免多路并发图片线程迭代崩溃。 */
    private val sessionCookies = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile
    private var loggedIn = false
    @Volatile
    private var username = ""

    private val cookieManager: CookieManager get() = CookieManager.getInstance()

    @SuppressLint("SetJavaScriptEnabled")
    fun init(context: Context) {
        CookieManager.getInstance().setAcceptCookie(true)
        if (sessionCookies.isNotEmpty()) {
            applySessionCookiesToCookieManager()
        }
    }

    fun isLoggedIn(): Boolean = loggedIn

    fun getUsername(): String = username

    fun setUsername(name: String) {
        username = name
    }

    /** 抓取链路解析出登录态后回写(供 Scraper 的登录校验路径调用)。 */
    fun markLoggedIn(name: String) {
        username = name
        loggedIn = true
    }

    /**
     * Cookie 请求头。合并策略见 [CookieMerger]:
     * CF 系 cookie 以运行时 CookieManager 为权威,会话快照仅作回落。
     *
     * @param forceNsfw true 去掉 sfw;false 注入 sfw=1;null 不动
     */
    fun getCookiesString(forceNsfw: Boolean? = null): String =
        CookieMerger.merge(
            session = sessionCookies,
            runtime = parseCm(),
            // 弱网下 CookieManager 读取可能滞后/为空：用最近一次验证通过时
            // 被 CF 实际认可的 CF cookie 快照接住，避免误判成需要重新过验证
            verifiedCf = CloudflareCredentialStore.cfCookies(),
            forceNsfw = forceNsfw,
        )

    /** 解析系统 CookieManager 的当前值(各子域合并,后者同名覆盖)。 */
    private fun parseCm(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        FA_COOKIE_ORIGINS.map { cookieManager.getCookie(it) }.forEach { raw ->
            raw?.split(";")?.forEach { part ->
                val kv = part.trim().split("=", limit = 2)
                if (kv.size == 2 && kv[0].trim().isNotEmpty()) {
                    map[kv[0].trim()] = kv[1].trim()
                }
            }
        }
        return map
    }

    /**
     * 登录 WebView 回传 cookie 后调用:解析并存入会话快照。
     * 只有名为 "a" 的 cookie 才代表真实登录(与 iOS 端一致);
     * FCCDCF / FCNEC 等只是 Cloudflare/consent cookie,不算登录。
     */
    fun setCookiesFromWebView(cookiesString: String) {
        // 新登录/身份切换：上一条凭证快照不再代表当前会话
        CloudflareCredentialStore.clear()
        sessionCookies.clear()
        cookiesString.split(";").forEach { cookie ->
            val parts = cookie.trim().split("=", limit = 2)
            if (parts.size == 2) {
                val name = parts[0].trim()
                val value = parts[1].trim()
                if (name.isNotEmpty()) {
                    sessionCookies[name] = value
                }
            }
        }
        applySessionCookiesToCookieManager()
        // 登录 WebView 可能已顺带通过挑战：把其中的 CF 凭证也快照下来，
        // 后续抓取/图片请求直接复用同一套已生效的请求头
        CloudflareCredentialStore.capture(UserAgent.current(), parseCm())

        val hasAuthCookie = sessionCookies.containsKey("a")
        loggedIn = hasAuthCookie

        AppLog.debug(
            "FurSession",
            "Cookies set: ${sessionCookies.keys}, hasAuthCookie(a)=$hasAuthCookie, loggedIn=$loggedIn"
        )
    }

    private fun applySessionCookiesToCookieManager() {
        sessionCookies.forEach { (name, value) ->
            FA_PAGE_ORIGINS.forEach { origin -> cookieManager.setCookie(origin, "$name=$value") }
        }
        cookieManager.flush()
    }

    /**
     * 验证 WebView 加载挑战页**之前**调用：把会话 cookie(a/b 等)预置进浏览器上下文
     * （借鉴 gamemale `_seed_context_cookies`）——否则登录用户的验证 WebView 以访客身份
     * 过盾，签发的 clearance 与后续带登录 cookie 的请求指纹不一致。仅写会话快照里的
     * 非 CF 项；CF 项由验证流程自己签发，绝不覆盖。
     */
    fun seedCookiesToCookieManager() {
        sessionCookies.forEach { (name, value) ->
            if (name in CookieMerger.CF_COOKIE_NAMES) return@forEach
            FA_PAGE_ORIGINS.forEach { origin ->
                cookieManager.setCookie(origin, "$name=$value; Domain=.furaffinity.net; Path=/; Secure")
            }
        }
        cookieManager.flush()
    }

    /**
     * 验证通过后调用：把 WebView 刚签发的 CF 系 cookie 镜像到全部 FA 子域
     * （原图/缩略图/头像 CDN 的请求同样要吃到 clearance），清理会话快照里已被取代的
     * 旧 CF 键（K-001），并 flush。UA 回写由调用方经 [UserAgent.updateAndPersist] 完成。
     */
    @Suppress("UNUSED_PARAMETER")
    fun onCloudflareClearanceIssued(context: Context) {
        val runtime = parseCm()
        runtime.forEach { (name, value) ->
            if (name !in CookieMerger.CF_COOKIE_NAMES) return@forEach
            FA_COOKIE_ORIGINS.forEach { origin ->
                cookieManager.setCookie(origin, "$name=$value; Domain=.furaffinity.net; Path=/; Secure")
            }
        }
        dropStaleCfSessionCookies()
        // 快照"被 CF 实际认可"的请求头（CF cookie + 签发时 UA）：
        // 弱网下现取 CookieManager 可能滞后，后续请求优先复用这份凭证
        CloudflareCredentialStore.capture(UserAgent.current(), runtime)
        // 仅在全部内存写入完成后 flush 一次，减少主线程 SQLite 落盘开销
        cookieManager.flush()
    }

    fun clearSession() {
        sessionCookies.clear()
        CloudflareCredentialStore.clear()
        loggedIn = false
        username = ""
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
    }

    /**
     * CF 验证通过后调用:清理会话快照里已被运行时新值取代的 CF 系脏键,
     * 避免重登前的旧 clearance 在任何回落路径上复活(见 K-001)。
     */
    fun dropStaleCfSessionCookies() {
        val stale = CookieMerger.staleSessionKeys(sessionCookies, parseCm())
        if (stale.isEmpty()) return
        stale.forEach { sessionCookies.remove(it) }
        AppLog.debug("FurSession", "Dropped stale CF session cookies: $stale")
    }

    /**
     * FA 头像 CDN 的规范 slug（a.furaffinity.net/{slug}.gif）：去前缀符号、去下划线与
     * 空格、转小写。2026-11 实测：显示名 `Forge_ofGlass` 请求 `Forge_ofGlass.gif` 返回
     * 404，规范 slug `forgeofglass.gif` 才有效；连字符保留（`alef-gp`）。
     */
    fun canonicalFaSlug(rawUsername: String): String =
        rawUsername.trim()
            .trimStart('~', '!', '@')
            .replace("_", "")
            .replace(" ", "")
            .lowercase(java.util.Locale.ROOT)
}
