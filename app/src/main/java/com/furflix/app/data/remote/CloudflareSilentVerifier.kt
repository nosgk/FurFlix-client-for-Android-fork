package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * CF 静默验证器：挑战出现时在一个**真实渲染但被不透明背景遮挡**的 WebView 里
 * 走浏览器验证，通过后抓取协程无感恢复。
 *
 * 视口尺寸是 managed challenge 成败的硬约束（2026-11-27 调研定案，同站点
 * furaffinity.net 同平台 Android WebView 实测，Ceylo/FurAffinityApp）：
 *  - 1dp×1dp 微缩视口下 Turnstile 容器实测 0×69 CSS px，managed challenge
 *    数学上不可能完成——装机实测 0% 成功率的根因；
 *  - WebView 未 attach 到窗口时渲染器不执行页面 JS（上一版踩过的另一个坑）。
 * 因此本实现：全屏尺寸 + attach 到 decorView + 不透明背景遮挡（用户不可见
 * 但一切照常渲染）。唯一代价是挑战期间多一次全页渲染流量，可接受。
 *
 * 其余纪律（全部来自同站实测/生产项目 Mihon）：
 *  - interactive 挑战（_cf_chl_opt.cType）提前放弃静默直接升级人工——复选框在
 *    closed shadow root + 跨域 iframe 里，JS 无法触及，傻等必超时；
 *  - 通过后由 [CloudflareGate] 驱动 OkHttp 连接池驱逐 + 恰好重试一次
 *    （旧连接带着被拒历史，不清池重试仍 403）；
 *  - 全程 UA 不覆盖（系统 WebView 原生值）并回写单一来源（cf_clearance 按
 *    UA 绑定）；同时只跑一个静默尝试（并发会互踩 cookie）。
 */
@SuppressLint("SetJavaScriptEnabled")
object CloudflareSilentVerifier {

    /** 静默尝试总超时：同站实测模拟器上 managed challenge 可达 15–20s，留足余量 */
    private const val TIMEOUT_MS = 25_000L

    /** 通过判据的回看延迟，与人工对话框一致 */
    private const val PASS_CHECK_DELAY_MS = 800L

    /** OK 后的复查延迟：躲开 meta-refresh 链的最后一跳 */
    private const val RECHECK_DELAY_MS = 600L

    @Volatile
    private var active: WebView? = null

    @Volatile
    private var activeContainer: FrameLayout? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 由 [CloudflareGate.silentLauncher] 调用；任意线程安全（内部跳主线程）。 */
    fun start(context: Context, url: String) {
        val appContext = context.applicationContext
        mainHandler.post { begin(appContext, url) }
    }

    private fun begin(appContext: Context, url: String) {
        if (active != null) {
            CloudflareGate.promoteToInteractive()
            return
        }
        val activity = com.furflix.app.data.lifecycle.AppLifecycleTracker.currentActivity(appContext)
        if (activity == null || activity.isFinishing || activity.window == null) {
            // 无前台窗口可挂载：静默路径不可用，直接给人工对话框（不白等 25s）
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
        active = webView
        activeContainer = container
        var settled = false
        var recheckPending = false
        var sawInteractive = false

        fun settle(passed: Boolean) {
            if (settled) return
            settled = true
            active = null
            activeContainer = null
            mainHandler.post {
                (webView.parent as? ViewGroup)?.removeView(webView)
                (container.parent as? ViewGroup)?.removeView(container)
                webView.destroy()
            }
            if (passed) {
                // UA 漂移检查（Ceylo [CFDIAG] 实践）：clearance 按 UA 绑定，
                // 若验证期间 UA 变了，签发的通行证对抓取链路全部失效
                val currentUa = UserAgent.current()
                val webViewUa = webView.settings.userAgentString
                if (currentUa != webViewUa) {
                    com.furflix.app.data.log.AppLog.warning(
                        "CFSilent", "User-Agent drifted during verification — clearance may not apply"
                    )
                    UserAgent.update(webViewUa)
                }
                // 失败计数器观察（HttpOnly 清不掉会累积,值高说明此前反复失败）
                CookieManager.getInstance().flush()
                val rcNi = Regex("""cf_chl_rc_ni=(\d+)""").find(
                    CookieManager.getInstance().getCookie("https://furaffinity.net") ?: ""
                )?.groupValues?.get(1)
                com.furflix.app.data.log.AppLog.info(
                    "CFSilent", "challenge PASSED silently (cf_chl_rc_ni=${rcNi ?: "n/a"})"
                )
                // 与人工对话框同款：先清会话快照旧 CF 键（K-001）再放行
                FurAffinityScraper.dropStaleCfSessionCookies()
                CloudflareGate.resolve()
            } else {
                com.furflix.app.data.log.AppLog.warning(
                    "CFSilent", "challenge FAILED (interactive=$sawInteractive) — promoting to dialog"
                )
                CloudflareGate.promoteToInteractive()
            }
        }

        /** 一轮通过判据：OK 且未在复查中 → 复查；复查也 OK → 放行。 */
        fun runPassCheck(view: WebView?) {
            if (settled || view == null) return
            CookieManager.getInstance().flush()
            view.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r != "OK") {
                    recheckPending = false
                    return@evaluateJavascript
                }
                if (!recheckPending) {
                    recheckPending = true
                    mainHandler.postDelayed({
                        if (settled) return@postDelayed
                        runPassCheck(active)
                    }, RECHECK_DELAY_MS)
                } else {
                    settle(passed = true)
                }
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        // UA 不覆盖：原生 WebView UA 与平台/TLS 指纹一致（同站实测 FA 照样放行），
        // 并把运行时 UA 回写单一来源（cf_clearance 按 UA 绑定，链路必须一致）
        UserAgent.update(webView.settings.userAgentString)
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                super.onPageFinished(view, finishedUrl)
                if (settled) return
                mainHandler.postDelayed({
                    if (!settled) runPassCheck(view)
                }, PASS_CHECK_DELAY_MS)
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 先 attach（全屏、decorView 底层）再 loadUrl：渲染器只有挂到窗口才执行 JS
        activity.window.decorView.post {
            if (settled) return@post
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

        // 诊断与降级：10s 时探一次是否 interactive（cType == "interactive"）——
        // 复选框挑战 JS 点不到（closed shadow root），提前放弃不傻等 25s
        mainHandler.postDelayed({
            val v = active
            if (!settled && v != null) {
                v.evaluateJavascript(
                    "(function(){try{return (window._cf_chl_opt&&window._cf_chl_opt.cType)||'none';}catch(e){return 'err';}})()"
                ) { r ->
                    val cType = r?.removeSurrounding("\"")?.trim() ?: ""
                    if (cType.equals("interactive", ignoreCase = true)) {
                        sawInteractive = true
                        settle(passed = false)
                    }
                }
            }
        }, 10_000L)

        // 补刀：16s 时若仍未决，reload 一次——挑战流程常在后台已签发 cf_clearance，
        // 刷新后判据立即接住
        mainHandler.postDelayed({
            val v = active
            if (!settled && v != null) {
                recheckPending = false
                v.reload()
            }
        }, 16_000L)

        mainHandler.postDelayed({
            settle(passed = false)
        }, TIMEOUT_MS)
    }
}
