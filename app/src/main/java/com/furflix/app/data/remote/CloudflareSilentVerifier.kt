package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * CF 静默验证器：挑战出现时先在**用户不可见但真实渲染**的 WebView 里走一遍
 * 浏览器验证，通过后抓取协程无感恢复。
 *
 * 2026-11-26 修复「静默认证完全不能自动过」（装机实测 100% 失败）：
 * 上一版创建 WebView 后**直接 loadUrl、从未 attach 到 view 层级**——Android
 * WebView 的渲染器在 view 未 attach 到窗口前不执行页面 JS（等同 onPause 态），
 * CF 挑战脚本完全不跑，判据永远等不到 OK，25s 必超时升级人工。
 *
 * 修复：把 WebView attach 到前台 Activity 的 decorView 上——1dp × 1dp、
 * 全透明、零偏移（用户肉眼不可见，不遮挡不抢焦点），但窗口真实合成、JS 正常
 * 执行。验证完成（或超时）后从 decorView 移除并销毁。
 * 兜底：拿不到前台 Activity 时直接升级人工验证对话框（与旧失败路径一致）。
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

    @Volatile
    private var activeContainer: FrameLayout? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 由 [CloudflareGate.silentLauncher] 调用；任意线程安全（内部跳主线程）。
     * 找不到前台 Activity（极端时序）→ 直接升级人工，行为与失败路径一致。
     */
    fun start(context: Context, url: String) {
        val appContext = context.applicationContext
        mainHandler.post { begin(appContext, url) }
    }

    /** 取最近 resumed 的前台 Activity（抓取协程只有应用上下文，须经生命周期回调回查）。 */
    private fun foregroundActivity(context: Context): Activity? =
        com.furflix.app.data.lifecycle.AppLifecycleTracker.currentActivity(context)

    private fun begin(appContext: Context, url: String) {
        // 同一时间只跑一个静默尝试；已有尝试在跑说明新挑战出现而旧挑战未决——
        // 直接升级人工，避免两个 WebView 互相踩 cookie。
        if (active != null) {
            CloudflareGate.promoteToInteractive()
            return
        }
        val activity = foregroundActivity(appContext)
        if (activity == null || activity.isFinishing || activity.window == null) {
            // 无前台窗口可挂载：静默路径不可用，直接给人工对话框（不白等 25s）
            CloudflareGate.promoteToInteractive()
            return
        }

        val container = FrameLayout(appContext).apply {
            // 1dp 见方 + 全透明：真实参与合成但用户不可见；不拦截触摸
            layoutParams = ViewGroup.LayoutParams(1, 1)
            setBackgroundColor(Color.TRANSPARENT)
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val webView = WebView(appContext)
        active = webView
        activeContainer = container
        var settled = false
        var recheckPending = false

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
                    mainHandler.postDelayed({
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
        // 底色深色：加载间隙不闪白（虽然 1dp 透明容器里不可见，双保险）
        webView.setBackgroundColor(android.graphics.Color.parseColor("#121212"))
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
                mainHandler.postDelayed({
                    if (!settled) runPassCheck(view)
                }, PASS_CHECK_DELAY_MS)
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 先 attach 再 loadUrl：渲染器只有在 view 挂到窗口后才真正执行页面
        activity.window.decorView.post {
            if (settled) return@post
            (activity.window.decorView as? ViewGroup)?.addView(
                container,
                FrameLayout.LayoutParams(1, 1)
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

        // 补刀：13s 时若仍未决，reload 一次挑战页——挑战流程常在后台已签发
        // cf_clearance，刷新后页面直接放行（多轮复查判据会立刻接住）
        mainHandler.postDelayed({
            val v = active
            if (!settled && v != null) {
                recheckPending = false
                v.reload()
            }
        }, 13_000L)

        mainHandler.postDelayed({
            settle(passed = false)
        }, TIMEOUT_MS)
    }
}
