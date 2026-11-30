package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.os.HandlerCompat
import com.furflix.app.data.log.AppLog

/**
 * CF 静默验证器：挑战出现时在一个**真实渲染但被不透明背景遮挡**的 WebView 里
 * 走浏览器验证，通过后抓取协程无感恢复。
 *
 * 视口尺寸是 managed challenge 成败的硬约束（2026-11-27 调研定案，同站点
 * furaffinity.net 同平台 Android WebView 实测，Ceylo/FurAffinityApp）：
 *  - 1dp×1dp 微缩视口下 Turnstile 容器实测 0×69 CSS px，managed challenge
 *    数学上不可能完成——装机实测 0% 成功率的根因；
 *  - WebView 未 attach 到窗口时渲染器不执行页面 JS。
 * 因此本实现：全屏尺寸 + attach 到 decorView + 不透明背景遮挡（用户不可见
 * 但一切照常渲染）。
 *
 * 借鉴 gamemale（Playwright 过盾流程）并适配 Android WebView：
 *  - **预置会话 cookie**（`_seed_context_cookies`）：加载挑战页前把 a/b 等写入 CookieManager；
 *  - **主动轮询**（`_wait_cloudflare_pass`）：不只依赖 onPageFinished——XHR/子帧里的
 *    Turnstile 完成不会触发它；每 [POLL_INTERVAL_MS] 轮询通过判据，连续两次 OK 才放行；
 *  - **中途 reload 一次**（`_pass_cloudflare_in_page` 的重试）：[RELOAD_AT_MS] 仍未决则刷新，
 *    挑战常在后台已签发 clearance，刷新后判据立即接住；
 *  - **早期 interactive 判定**：[INTERACTIVE_PROBE_EARLY_MS] / [INTERACTIVE_PROBE_LATE_MS]
 *    探测 `_cf_chl_opt.cType`，复选框挑战 JS 点不到，立即升级人工而不是傻等到超时；
 *  - **运行时 UA 提取**：通过后读 `navigator.userAgent` 写回单一来源并持久化，
 *    clearance 按 UA 绑定，冷启动后仍与签发时 UA 一致。
 *
 * 并发纪律：同一时刻只跑一个静默会话。重叠的 start 直接合并（日志后返回），
 * **不再**升级人工对话框——合并由 [CloudflareGate] 的 single-flight 负责；
 * 飞行转入人工/取消时经 [CloudflareGate.silentCanceller] 调 [cancelActive] 销毁本 WebView，
 * 后台与人工两个 WebView 绝不共存。
 */
@SuppressLint("SetJavaScriptEnabled")
object CloudflareSilentVerifier {

    /**
     * 静默尝试总超时（2026-11-30 由 22s 收紧）：超过 18s 仍未通过就交还上层——
     * 允许人工的飞行升级对话框，仅静默的飞行直接失败（Gate 侧等待上限 25s）。
     */
    private const val TIMEOUT_MS = 18_000L

    /** 首次轮询延迟（给 loadUrl 留出提交导航的时间） */
    private const val FIRST_POLL_DELAY_MS = 1_000L

    /** 通过判据轮询间隔 */
    private const val POLL_INTERVAL_MS = 750L

    /** 两次 OK 之间的最小间隔：躲开 meta-refresh 链的最后一跳 */
    private const val MIN_OK_GAP_MS = 400L

    private const val INTERACTIVE_PROBE_EARLY_MS = 3_000L
    private const val INTERACTIVE_PROBE_LATE_MS = 6_000L

    /** 中途 reload（仅一次） */
    private const val RELOAD_AT_MS = 10_000L

    /** 通过后读 UA 的回调兜底时限 */
    private const val UA_READ_FALLBACK_MS = 1_500L

    private class Session(val webView: WebView, val container: FrameLayout) {
        var settled = false
        var completed = false
        var okCount = 0
        var lastOkAt = 0L
    }

    @Volatile
    private var active: Session? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 由 [CloudflareGate.silentLauncher] 调用；任意线程安全（内部跳主线程）。 */
    fun start(context: Context, url: String) {
        val appContext = context.applicationContext
        mainHandler.post { begin(appContext, url) }
    }

    /**
     * 由 [CloudflareGate.silentCanceller] 调用：销毁当前静默会话（若有），
     * **不**触发升级/回执。任意线程安全。
     */
    fun cancelActive() {
        val task = Runnable {
            val session = active
            if (session != null) {
                session.settled = true
                teardown(session)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
    }

    private fun teardown(session: Session) {
        mainHandler.removeCallbacksAndMessages(session)
        if (active === session) active = null
        val wv = session.webView
        runCatching { wv.stopLoading() }
        (wv.parent as? ViewGroup)?.removeView(wv)
        (session.container.parent as? ViewGroup)?.removeView(session.container)
        runCatching { wv.destroy() }
    }

    private fun begin(appContext: Context, url: String) {
        if (active != null) {
            // 合并：已有静默会话在跑，single-flight 由 CloudflareGate 保证，这里什么都不做
            AppLog.debug("CFSilent", "Silent verification already active; coalescing")
            return
        }
        val activity = com.furflix.app.data.lifecycle.AppLifecycleTracker.currentActivity(appContext)
        if (activity == null || activity.isFinishing || activity.window == null) {
            // 无前台窗口可挂载：静默路径不可用，直接升级（不白等 18s）
            AppLog.info("CFSilent", "No foreground window for silent verification — promoting")
            CloudflareGate.promoteToInteractive()
            return
        }

        // 全屏容器 + 不透明背景：真实视口让 Turnstile 容器拿到实际尺寸，
        // 不透明底色保证用户全程看不到挑战页内容
        val container = FrameLayout(appContext).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val webView = WebView(appContext)
        val session = Session(webView, container)
        active = session

        fun post(delayMs: Long, block: () -> Unit) {
            HandlerCompat.postDelayed(mainHandler, { if (!session.settled) block() }, session, delayMs)
        }

        fun settle(passed: Boolean, interactive: Boolean = false) {
            if (session.settled) return
            session.settled = true
            if (!passed) {
                teardown(session)
                AppLog.warning(
                    "CFSilent",
                    "challenge FAILED (interactive=$interactive) — promoting to dialog"
                )
                CloudflareGate.promoteToInteractive()
                return
            }
            // 通过：销毁前先读运行时 UA（clearance 按 UA 绑定），再收尾
            fun complete(jsUa: String) {
                if (session.completed) return
                session.completed = true
                val fallbackUa = runCatching { webView.settings.userAgentString }.getOrNull().orEmpty()
                teardown(session)
                UserAgent.updateAndPersist(appContext, jsUa.ifBlank { fallbackUa })
                FurSession.onCloudflareClearanceIssued(appContext)
                val rcNi = Regex("""cf_chl_rc_ni=(\d+)""").find(
                    CookieManager.getInstance().getCookie("https://furaffinity.net") ?: ""
                )?.groupValues?.get(1)
                AppLog.info("CFSilent", "challenge PASSED silently (cf_chl_rc_ni=${rcNi ?: "n/a"})")
                CloudflareGate.resolve()
            }
            HandlerCompat.postDelayed(mainHandler, { complete("") }, session, UA_READ_FALLBACK_MS)
            runCatching {
                webView.evaluateJavascript("(function(){return navigator.userAgent||'';})()") { raw ->
                    complete(raw?.removeSurrounding("\"")?.trim().orEmpty())
                }
            }.onFailure { complete("") }
        }

        /** 一轮通过判据：连续两次 OK（间隔 ≥ [MIN_OK_GAP_MS]）才放行。 */
        fun runPassCheck() {
            if (session.settled) return
            CookieManager.getInstance().flush()
            webView.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                if (session.settled) return@evaluateJavascript
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r != "OK") {
                    session.okCount = 0
                    return@evaluateJavascript
                }
                val now = SystemClock.uptimeMillis()
                if (session.okCount == 0) {
                    session.okCount = 1
                    session.lastOkAt = now
                } else if (now - session.lastOkAt >= MIN_OK_GAP_MS) {
                    settle(passed = true)
                }
            }
        }

        fun schedulePoll(delayMs: Long) {
            post(delayMs) {
                runPassCheck()
                schedulePoll(POLL_INTERVAL_MS)
            }
        }

        fun probeInteractive() {
            if (session.settled) return
            webView.evaluateJavascript(CF_INTERACTIVE_PROBE_JS) { r ->
                if (session.settled) return@evaluateJavascript
                if (r?.contains("INTERACTIVE", ignoreCase = true) == true) {
                    settle(passed = false, interactive = true)
                }
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        // UA 不覆盖：原生 WebView UA 与平台/TLS 指纹一致（同站实测 FA 照样放行）；
        // 通过后再以 navigator.userAgent 为准写回单一来源并持久化
        UserAgent.update(webView.settings.userAgentString)
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
        // 预置会话 cookie（登录用户以登录态过盾，签发的 clearance 与后续请求指纹一致）
        FurSession.seedCookiesToCookieManager()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                super.onPageFinished(view, finishedUrl)
                if (session.settled) return
                post(POLL_INTERVAL_MS) { runPassCheck() }
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 先 attach（全屏、decorView 底层）再 loadUrl：渲染器只有挂到窗口才执行 JS
        activity.window.decorView.post {
            if (session.settled) return@post
            val decor = activity.window.decorView as? ViewGroup ?: return@post
            // 插到 index 0：内容页全部盖在它上面，用户不可见
            decor.addView(
                container,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            container.addView(
                webView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            webView.loadUrl(url)
        }

        schedulePoll(FIRST_POLL_DELAY_MS)
        post(INTERACTIVE_PROBE_EARLY_MS) { probeInteractive() }
        post(INTERACTIVE_PROBE_LATE_MS) { probeInteractive() }
        // 补刀：仍未决则 reload 一次——挑战流程常在后台已签发 cf_clearance
        post(RELOAD_AT_MS) {
            session.okCount = 0
            runCatching { webView.reload() }
        }
        post(TIMEOUT_MS) { settle(passed = false) }
    }
}
