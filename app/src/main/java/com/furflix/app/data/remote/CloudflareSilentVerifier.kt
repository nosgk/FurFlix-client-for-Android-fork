package com.furflix.app.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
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
 * **2026-11-29 装机日志的修正**：FA 的 managed 挑战在**隐藏** WebView 里会卡在
 * CF 第二阶段页（标题「请稍候…」，无 `_cf_chl_opt`）超过 21s 不动；同一页面在
 * **可见且获焦**的验证对话框里 7~10s 就自动通过（全程没点到任何控件）。据此：
 *  - 静默窗口 26s → [TIMEOUT_MS]（12s），其间持续自动点击验证按钮；
 *  - 删掉中途 reload（日志显示 13s reload 后仍停在「请稍候…」，只耽误时间）；
 *  - 输入法空闲时让验页 `requestFocus()`，会话结束 `teardown` 归还焦点——
 *    诊断尾巴的 `vs`/`hf` 会记录这条路径是否有效。
 *
 * 借鉴 gamemale（Playwright 过盾流程）并适配 Android WebView：
 *  - **预置会话 cookie**（`_seed_context_cookies`）：加载挑战页前把 a/b 等写入 CookieManager；
 *  - **主动轮询**（`_wait_cloudflare_pass`）：不只依赖 onPageFinished——XHR/子帧里的
 *    Turnstile 完成不会触发它；每 [POLL_INTERVAL_MS] 轮询通过判据，连续两次 OK 才放行；
 *  - **自动点击复选框**（`_try_click_turnstile`）：interactive 挑战的复选框在跨域
 *    iframe 里，JS 点不到——由 [CloudflareClicker] 在控件坐标上派发真实触摸
 *    （dispatchTouchEvent 穿透 iframe）。[CLICK_FIRST_AT_MS] 起按 [CLICK_REPEAT_MS]
 *    节拍补点，页面加载完成也会立刻补一轮；
 *  - **中途 reload**：已按 2026-11-29 日志移除（reload 后仍停在「请稍候…」，纯耽误时间）；
 *  - **interactive 宽限窗口**：[INTERACTIVE_PROBE_EARLY_MS] / [INTERACTIVE_PROBE_LATE_MS]
 *    探测 `_cf_chl_opt.cType`，interactive 不再立刻升级人工，而是先给自动点击
 *    [INTERACTIVE_PROMOTE_GRACE_MS] 的宽限——点通了全程无感，点不通才升级对话框；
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
     * 静默尝试总超时。**12s**：用户要求"自动点掉『请验证您是真人』以静默过盾"，
     * 探针已能穿透 shadow DOM 并做视口中央兜底点击（见 [CF_CLICK_PROBE_JS]），
     * 12s 给足 4~5 轮点击（含控件晚注入）；仍点不通才升级可见对话框。
     * 整轮（403 + 12s 静默 + 对话框）约 25s，仍落在 30s 的页面抓取预算内。
     */
    private const val TIMEOUT_MS = 12_000L

    /** 首次轮询延迟（给 loadUrl 留出提交导航的时间） */
    private const val FIRST_POLL_DELAY_MS = 1_000L

    /** 通过判据轮询间隔 */
    private const val POLL_INTERVAL_MS = 750L

    /** 两次 OK 之间的最小间隔：躲开 meta-refresh 链的最后一跳 */
    private const val MIN_OK_GAP_MS = 400L

    private const val INTERACTIVE_PROBE_EARLY_MS = 3_000L
    private const val INTERACTIVE_PROBE_LATE_MS = 8_000L

    /**
     * interactive 被探测到后给自动点击的宽限窗口，仍不过才升级人工对话框。
     * 3s：宽限必须落在 [TIMEOUT_MS]=12s 之前，否则这条快速失败路径永远轮不到。
     */
    private const val INTERACTIVE_PROMOTE_GRACE_MS = 3_000L

    /** 首次自动点击时刻（给挑战页与控件渲染留出时间） */
    private const val CLICK_FIRST_AT_MS = 1_500L

    /** 自动点击节拍：挑战页内周期性补点，非挑战页探测后零动作 */
    private const val CLICK_REPEAT_MS = 2_500L

    /** 两次点击之间的最小间隔（onPageFinished 与定时节拍可能同时触发） */
    private const val CLICK_DEBOUNCE_MS = 1_000L

    /** onPageFinished 后延后一轮点击：首帧渲染完控件才有可测量矩形 */
    private const val CLICK_AFTER_PAGE_FINISH_MS = 600L

    /** 通过后读 UA 的回调兜底时限 */
    private const val UA_READ_FALLBACK_MS = 1_500L

    private class Session(
        val webView: WebView,
        val container: FrameLayout,
        /** 会话开始前界面的输入焦点（隐藏验证夺焦后要还原，别关掉用户软键盘） */
        val previousFocus: View?
    ) {
        var settled = false
        var completed = false
        var okCount = 0
        var lastOkAt = 0L

        /** 已派发的自动点击轮数（诊断） */
        var clickAttempts = 0

        /** 最近一次自动点击时刻（uptimeMillis，点击防抖用） */
        var lastClickAt = 0L

        /** 是否已探测到 interactive 挑战（宽限窗口只开一次） */
        var interactiveSeen = false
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
        // 还原界面原焦点：验证会话可能为此短暂夺焦（见 begin 的焦点说明）
        val previous = session.previousFocus
        runCatching {
            if (previous != null && previous !== wv && previous.isAttachedToWindow) {
                previous.requestFocus()
            }
        }
    }

    private fun begin(appContext: Context, url: String) {
        if (active != null) {
            // 合并：已有静默会话在跑，single-flight 由 CloudflareGate 保证，这里什么都不做
            AppLog.debug("CFSilent", "Silent verification already active; coalescing")
            return
        }
        val activity = com.furflix.app.data.lifecycle.AppLifecycleTracker.currentActivity(appContext)
        if (activity == null || activity.isFinishing || activity.window == null) {
            // 无前台窗口可挂载：静默路径不可用，直接升级
            AppLog.info("CFSilent", "No foreground window for silent verification — promoting")
            CloudflareGate.promoteToInteractive()
            return
        }
        // 焦点与可见性试验（2026-11-29 装机日志：隐藏 WebView 里 CF 的"请稍候…"
        // 第二阶段页停滞 21s 不动，同一页面在可见且获焦的对话框里 7~10s 就通过）。
        // 若输入法当前没在用，就让验证 WebView 取得焦点——诊断尾巴的 vs/hf 与
        // 是否早点通过会在下一份日志里给出结论；teardown 时归还焦点。
        val imeTyping = runCatching {
            (appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.isAcceptingText == true
        }.getOrDefault(false)
        val previousFocus = activity.currentFocus

        // 全屏容器 + 不透明背景：真实视口让 Turnstile 容器拿到实际尺寸，
        // 不透明底色保证用户全程看不到挑战页内容
        val container = FrameLayout(appContext).apply {
            setBackgroundColor(Color.parseColor("#121212"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val webView = WebView(appContext)
        val session = Session(webView, container, previousFocus)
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

        /**
         * 自动点击一轮（借鉴 gamemale `_try_click_turnstile`）：探测挑战页上的
         * Turnstile 控件并派发真实触摸。**非挑战页/无可测控件时零动作**，因此
         * 可以在整个静默窗口内周期性触发，不会误点正常页面的链接。
         */
        fun autoClick(reason: String) {
            if (session.settled) return
            val now = SystemClock.uptimeMillis()
            if (now - session.lastClickAt < CLICK_DEBOUNCE_MS) return
            session.lastClickAt = now
            session.clickAttempts++
            // 探测/派发/日志都在 CloudflareClicker 内完成（reason 会带进日志便于关联）
            CloudflareClicker.attempt(webView, "silent#${session.clickAttempts}($reason)")
        }

        fun schedulePoll(delayMs: Long) {
            post(delayMs) {
                runPassCheck()
                schedulePoll(POLL_INTERVAL_MS)
            }
        }

        /**
         * interactive 探测（旧实现一到 3.5s 就升级人工）：现在先开一个宽限窗口，
         * 由自动点击尝试把复选框点掉——点通了用户全程无感；宽限期满仍未通过，
         * 才升级人工对话框（此时用户往往正盯着顶部横幅，有"人工过验证"入口）。
         */
        fun probeInteractive(stage: String) {
            if (session.settled) return
            webView.evaluateJavascript(CF_INTERACTIVE_PROBE_JS) { r ->
                if (session.settled) return@evaluateJavascript
                if (r?.contains("INTERACTIVE", ignoreCase = true) != true) {
                    return@evaluateJavascript
                }
                if (!session.interactiveSeen) {
                    session.interactiveSeen = true
                    AppLog.info(
                        "CFSilent",
                        "interactive challenge detected ($stage): auto-click before promoting"
                    )
                    post(INTERACTIVE_PROMOTE_GRACE_MS) {
                        if (!session.settled) {
                            AppLog.info(
                                "CFSilent",
                                "interactive auto-click did not pass within grace — promoting"
                            )
                            settle(passed = false, interactive = true)
                        }
                    }
                }
                autoClick("interactive-$stage")
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        // 移动视口（2026-11-29 装机日志定案）：不设 useWideViewPort 时 WebView 按
        // 桌面宽视口排版（实测 innerWidth≈1293 CSS px，而屏宽仅 ~411 CSS px），
        // 挑战页被整体缩小、控件又小又偏，CSS↔View 坐标换算也失真（点击落到屏幕外）。
        // 开启后按 width=device-width 排版，与真机浏览器一致。
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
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
                // 挑战页首帧渲染完成即补一轮点击：复选框往往这时才量得出矩形
                post(CLICK_AFTER_PAGE_FINISH_MS) { autoClick("page-finished") }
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
            // 夺焦试验：输入法空闲时让验页取得焦点（CF 第二阶段页可能等 focus/
            // visibility 才继续；见 begin 注释），会话结束由 teardown 归还
            if (!imeTyping) {
                runCatching { webView.requestFocus() }
            }
            webView.loadUrl(url)
        }

        schedulePoll(FIRST_POLL_DELAY_MS)
        // 自动点击节拍：2s 起每 3.5s 一轮，直到 settled（post 以 session 为 token，
        // teardown 时随 removeCallbacksAndMessages 一并清除）
        fun clickTick() {
            autoClick("tick")
            post(CLICK_REPEAT_MS) { clickTick() }
        }
        post(CLICK_FIRST_AT_MS) { clickTick() }
        post(INTERACTIVE_PROBE_EARLY_MS) { probeInteractive("early") }
        post(INTERACTIVE_PROBE_LATE_MS) { probeInteractive("late") }
        post(TIMEOUT_MS) { settle(passed = false) }
    }
}
