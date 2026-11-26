package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * CF 静默验证器：挑战出现时先在**无 UI 的后台 WebView**里走一遍真实浏览器验证
 * ——managed challenge 的非交互阶段通常可自动通过，通过后抓取协程无感恢复，
 * 用户全程看不到验证弹窗（重构前每次挑战都弹全屏对话框，浏览被打断）。
 * 静默超时/页面无法自动通过时升级为交互式验证对话框（[CloudflareGate] 相位机）。
 *
 * WebView 配方与 [com.furflix.app.ui.components.CloudflareGateDialog] 完全一致：
 *  - 不设 UA（Android 原生 UA 与平台/TLS 指纹一致），运行时 UA 回写单一来源
 *    ——cf_clearance 按 UA 绑定，抓取链路必须与本 WebView 同 UA；
 *  - cookie 开关全开，凭证落入系统 CookieManager 由 CookieMerger 合并生效；
 *  - 800ms 延迟 + [CF_PASS_CHECK_JS] 通过判据（躲开挑战骨架的 meta-refresh
 *    中间帧），通过先清会话快照旧 CF 键（K-001）再 resolve，防对话框循环。
 */
@SuppressLint("SetJavaScriptEnabled")
object CloudflareSilentVerifier {

    /** 静默尝试超时：managed challenge 的自动通过通常在数秒内完成 */
    private const val TIMEOUT_MS = 20_000L

    /** 通过判据的回看延迟，与对话框一致 */
    private const val PASS_CHECK_DELAY_MS = 800L

    @Volatile
    private var active: WebView? = null

    /**
     * 由 [CloudflareGate.silentLauncher] 调用；任意线程安全（内部跳主线程）。
     * 成功 → [CloudflareGate.resolve]；超时/失败 → [CloudflareGate.promoteToInteractive]。
     */
    fun start(context: Context, url: String) {
        val appContext = context.applicationContext
        Handler(Looper.getMainLooper()).post { begin(appContext, url) }
    }

    private fun begin(appContext: Context, url: String) {
        // 同一时间只跑一个静默尝试；gate 相位机已保证 request 幂等，这里是防御。
        // 已有尝试在跑时说明出现了新挑战而旧挑战仍未决——直接升级人工处理，
        // 避免两个 WebView 互相踩 cookie。
        if (active != null) {
            CloudflareGate.promoteToInteractive()
            return
        }
        val webView = WebView(appContext)
        active = webView
        var settled = false

        fun settle(passed: Boolean) {
            if (settled) return
            settled = true
            active = null
            webView.destroy()
            if (passed) {
                // 与对话框同款：先清会话快照里被新签发值取代的旧 CF 键（K-001）
                // 再放行，否则重试仍带旧凭证、验证循环出现。
                FurAffinityScraper.dropStaleCfSessionCookies()
                CloudflareGate.resolve()
            } else {
                CloudflareGate.promoteToInteractive()
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        // 验证 WebView 不设 UA：Android 原生 UA 与平台/TLS 指纹一致，CF 按合法
        // 客户端放行；同时把运行时 UA 回写单一来源（cf_clearance 按 UA 绑定）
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
                Handler(Looper.getMainLooper()).postDelayed({
                    if (settled) return@postDelayed
                    view?.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                        val r = result?.removeSurrounding("\"")?.trim() ?: ""
                        if (r == "OK") settle(passed = true)
                    }
                }, PASS_CHECK_DELAY_MS)
            }
        }
        webView.webChromeClient = WebChromeClient()
        webView.loadUrl(url)

        Handler(Looper.getMainLooper()).postDelayed({
            settle(passed = false)
        }, TIMEOUT_MS)
    }
}
