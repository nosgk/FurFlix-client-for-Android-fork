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
 * 用户全程看不到验证弹窗。静默超时/页面无法自动通过时升级为交互式验证对话框。
 *
 * 2026-11-26 强化（目标 99% 自动通过率）：
 *  1. **多轮复查**：挑战页经 meta-refresh 链推进（骨架页 → 中间帧 → 通过页），
 *     单次 onPageFinished 判据容易在中间帧误判"仍在挑战"或过早判 OK。改为
 *     通过判据 OK 后**再复查一轮**（600ms 后再验一次），两轮都 OK 才放行；
 *  2. **整页 reload 补刀**：多轮复查仍未通过时 reload 一次挑战 URL——
 *     cf_clearance 常在第一轮挑战里已签发，刷新后页面直接放行；
 *  3. **cookie 预写回**：每轮判据执行前把 CookieManager 落盘 flush，确保
 *     OkHttp 侧 getCookiesString 能立刻读到新凭证；
 *  4. 判据与人工对话框共用 [CF_PASS_CHECK_JS]，口径一致。
 */
@SuppressLint("SetJavaScriptEnabled")
object CloudflareSilentVerifier {

    /** 静默尝试总超时：两轮复查 + 一次 reload 补刀的预算 */
    private const val TIMEOUT_MS = 25_000L

    /** 通过判据的回看延迟，与对话框一致 */
    private const val PASS_CHECK_DELAY_MS = 800L

    /** OK 后的复查延迟：躲开 meta-refresh 链的最后一跳 */
    private const val RECHECK_DELAY_MS = 600L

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
        var recheckPending = false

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
                    // 第一轮 OK：延迟复查一轮，躲开挑战骨架 meta-refresh 的中间帧
                    recheckPending = true
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (settled) return@postDelayed
                        runPassCheck(active)
                    }, RECHECK_DELAY_MS)
                } else {
                    // 两轮都 OK：真实通过
                    settle(passed = true)
                }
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
                    if (!settled) runPassCheck(view)
                }, PASS_CHECK_DELAY_MS)
            }
        }
        webView.webChromeClient = WebChromeClient()
        webView.loadUrl(url)

        // 补刀：13s 时若仍未决，reload 一次挑战页——挑战流程常在后台已签发
        // cf_clearance，刷新后直接放行（多轮复查判据会立刻接住）
        Handler(Looper.getMainLooper()).postDelayed({
            val v = active
            if (!settled && v != null) {
                recheckPending = false
                v.reload()
            }
        }, 13_000L)

        Handler(Looper.getMainLooper()).postDelayed({
            settle(passed = false)
        }, TIMEOUT_MS)
    }
}
