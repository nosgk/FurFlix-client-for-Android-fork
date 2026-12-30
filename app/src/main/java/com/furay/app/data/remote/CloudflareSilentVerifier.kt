package com.furay.app.data.remote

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
import androidx.core.graphics.toColorInt
import com.furay.app.data.log.AppLog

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
 * 验证逻辑（2026-12 重构）全量委托 [CloudflareAutoSolver]：
 *  - **指纹对齐**：webdriver / plugins / window.chrome / WebGL vendor / permissions；
 *  - **自动点击「我不是机器人」**：页内复选框走 JS 合成 pointer+mouse 序列；
 *    跨域 iframe 里的 Turnstile 复选框走 [ChallengeTouchInjector] 的原生
 *    MotionEvent（唯一被浏览器认作真实用户手势的路径），按 1.2s 节律推进
 *    确定性动作梯度；
 *  - **主动轮询 + 连续两次 OK** 判定通过（XHR/子帧里的 Turnstile 完成不会触发
 *    onPageFinished）；
 *  - **中途 reload 一次**：挑战常在后台已签发 clearance，刷新后判据立即接住；
 *  - **运行时 UA 提取**：通过后读 `navigator.userAgent` 写回单一来源并持久化，
 *    clearance 按 UA 绑定，冷启动后仍与签发时 UA 一致。
 *
 * 并发纪律：同一时刻只跑一个静默会话。重叠的 start 直接合并（日志后返回），
 * 合并由 [CloudflareGate] 的 single-flight 负责；飞行转入人工/取消时经
 * [CloudflareGate.silentCanceller] 调 [cancelActive] 销毁本 WebView，
 * 后台与人工两个 WebView 绝不共存。
 */
@SuppressLint("SetJavaScriptEnabled")
object CloudflareSilentVerifier {

    /**
     * 控件登台后的求解软截止。
     *
     * 2026-12 实测重新标定：控件登台后必须静置 ≥6s 才允许第一次点击（早点必被 Turnstile
     * 吞掉），一次点击后必须纯观察 8s，两轮 ≈22s；再留一次 reload 与令牌恢复的余量，
     * 总预算 36s。低于这个数会在该过的场景里提前收手，把用户推进人工框。
     *
     * 注：该时限从**控件登台**时刻起算（不是从 WebView 启动起算）——模拟器真机日志
     * 显示控件会在 start() 后 42s 才注入；求解器的硬上限是该值的 2 倍。
     */
    private const val TIMEOUT_MS = 36_000L

    /** 通过后读 UA 的回调兜底时限 */
    private const val UA_READ_FALLBACK_MS = 450L

    /** 首帧到求解器启动之间的稳定期（视口定尺寸后再探测 rect 才可信） */
    private const val SOLVER_START_DELAY_MS = 400L

    /** decorView.post 挂载超时兜底：若 Activity 销毁/窗口分离导致 post 永不执行，避免 active 永久悬挂 */
    private const val ATTACH_WATCHDOG_MS = 3_000L

    private class Session(
        val webView: WebView,
        val container: FrameLayout,
        val hostActivityRef: java.lang.ref.WeakReference<android.app.Activity>
    ) {
        var settled = false
        var completed = false
        var attached = false
        var solver: CloudflareAutoSolver? = null
        var startSolverRunnable: Runnable? = null
    }

    /**
     * 当前静默会话。@SuppressLint("StaticFieldLeak") 是有意为之：
     * 生命周期由 [start]/[cancelActive]/[onActivityDestroyed]/[teardown] 严格管理，每个会话在
     * 通过、失败、取消或宿主 Activity 销毁任一分支都会立即销毁 WebView 并清空此引用。
     */
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile
    private var active: Session? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 由 [CloudflareGate.silentLauncher] 调用；任意线程安全（内部跳主线程）。 */
    fun start(context: Context, url: String) {
        val appContext = context.applicationContext
        mainHandler.post { begin(appContext, url) }
    }

    /** 宿主 Activity 销毁时立即拆离并释放静默验证 WebView，防止静态会话泄漏已销毁 Activity。 */
    fun onActivityDestroyed(activity: android.app.Activity) {
        val task = Runnable {
            val session = active ?: return@Runnable
            if (session.hostActivityRef.get() === activity) {
                session.settled = true
                session.solver?.stop()
                teardown(session)
                AppLog.info("CFSilent", "Host activity destroyed during silent verification; torn down cleanly")
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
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
                session.solver?.stop()
                teardown(session)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
    }

    private fun teardown(session: Session) {
        mainHandler.removeCallbacksAndMessages(session)
        session.solver?.stop()
        session.solver = null
        if (active === session) active = null
        val wv = session.webView
        session.startSolverRunnable?.let { runCatching { wv.removeCallbacks(it) } }
        session.startSolverRunnable = null
        runCatching { wv.stopLoading() }
        runCatching { wv.onPause() }
        runCatching { wv.webChromeClient = null }
        runCatching { wv.webViewClient = WebViewClient() }
        runCatching { wv.loadUrl("about:blank") }
        runCatching { wv.removeAllViews() }
        (wv.parent as? ViewGroup)?.removeView(wv)
        session.container.removeAllViews()
        (session.container.parent as? ViewGroup)?.removeView(session.container)
        runCatching { wv.destroy() }
    }

    private fun begin(appContext: Context, url: String) {
        if (active != null) {
            // 合并：已有静默会话在跑，single-flight 由 CloudflareGate 保证，这里什么都不做
            AppLog.debug("CFSilent", "Silent verification already active; coalescing")
            return
        }
        val activity = com.furay.app.data.lifecycle.AppLifecycleTracker.currentActivity(appContext)
        if (activity == null || activity.isFinishing || activity.isDestroyed || activity.window == null) {
            // 无前台窗口可挂载：静默路径不可用，直接升级（不白等 22s）
            AppLog.info("CFSilent", "No foreground window for silent verification — promoting")
            CloudflareGate.promoteToInteractive()
            return
        }

        // 全屏容器 + 不透明背景：真实视口让 Turnstile 容器拿到实际尺寸，
        // 不透明底色保证用户全程看不到挑战页内容
        val container = FrameLayout(appContext).apply {
            // 不用 toColorInt：与旧写法保持等价，避免不必要的 core-ktx 依赖面扩大
            setBackgroundColor("#121212".toColorInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val webView = WebView(appContext)
        val session = Session(webView, container, java.lang.ref.WeakReference(activity))
        active = session

        fun settle(passed: Boolean) {
            if (session.settled) return
            session.settled = true
            session.solver?.stop()
            if (!passed) {
                teardown(session)
                AppLog.warning("CFSilent", "challenge FAILED after auto-solve — promoting to dialog")
                CloudflareGate.promoteToInteractive()
                return
            }
            // 预热页面没有出现挑战（页面正常通过但没签发 clearance）：静默收尾，
            // 不写 UA、不广播 clearanceEpoch、不计失败。
            val prewarm = CloudflareGate.isPrewarmFlight()
            val hasClearance = hasCfClearanceCookie()
            if (prewarm && !hasClearance) {
                teardown(session)
                AppLog.info("CFSilent", "pre-verification page has no challenge; finishing quietly")
                CloudflareGate.finishPrewarmWithoutChallenge()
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
            mainHandler.postAtTime(
                { complete("") },
                session,
                android.os.SystemClock.uptimeMillis() + UA_READ_FALLBACK_MS
            )
            runCatching {
                webView.evaluateJavascript("(function(){return navigator.userAgent||'';})()") { raw ->
                    complete(raw?.removeSurrounding("\"")?.trim().orEmpty())
                }
            }.onFailure { complete("") }
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Turnstile 会往 localStorage/sessionStorage 写 challenge 状态
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // 视口宽=device-width：CSS px 与探测 rect 的单位一致（点击换算前提）
            useWideViewPort = true
            loadWithOverviewMode = false
            builtInZoomControls = false
            displayZoomControls = false
        }
        // UA 不覆盖：原生 WebView UA 与平台/TLS 指纹一致（同站实测 FA 照样放行）；
        // 通过后再以 navigator.userAgent 为准写回单一来源并持久化
        UserAgent.update(webView.settings.userAgentString)
        // 焦点：WebView 被插在 decorView 的 index 0（内容页盖在上面），本身不获得用户焦点。
        // Android 的 WebView 在无窗口焦点时会丢弃注入的 MotionEvent（表现为
        // dispatched=true 但页面 pointerdown 计数恒为 0），Turnstile 因此永远拿不到点击。
        // 必须显式声明可聚焦并请求焦点——不影响用户可见内容，只让输入管线接收事件。
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
        // 预置会话 cookie（登录用户以登录态过盾，签发的 clearance 与后续请求指纹一致）
        FurSession.seedCookiesToCookieManager()
        val initialClearance = readCfClearanceCookie()

        // solver 在构造时就需要 beforePassCheck 回调，而回调又要引用 solver 本身，
        // 因此用一个本地可变引量做自引用槽位（只在主线程读，无并发风险）。
        var solverRef: CloudflareAutoSolver? = null

        val solver = CloudflareAutoSolver(
            webView = webView,
            softDeadlineMs = TIMEOUT_MS,
            onPassed = { settle(passed = true) },
            onExhausted = { reason ->
                AppLog.info("CFSilent", "auto-solve gave up: $reason")
                settle(passed = false)
            },
            beforePassCheck = {
                // 仅当 cf_clearance 相对进入前发生了真实签发/刷新时才锁死输入，
                // 防止过期旧 clearance 在 tick=1 就锁死自动点击与重载预算
                if (isFreshCfClearance(initialClearance, readCfClearanceCookie())) {
                    solverRef?.onClearanceIssued()
                }
            }
        )
        solverRef = solver
        session.solver = solver

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageStarted(view: WebView?, startedUrl: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, startedUrl, favicon)
                if (session.settled || view == null) return
                // 必须在页面脚本执行前钩住 attachShadow：Turnstile 的 iframe 装在
                // closed shadow root 里，页面跑完再钩就拿不到这个 root 的引用了。
                runCatching { view.evaluateJavascript(CF_SHADOW_HOOK_JS, null) }
                runCatching { view.evaluateJavascript(CF_FINGERPRINT_JS, null) }
            }

            override fun onPageCommitVisible(view: WebView?, commitUrl: String?) {
                super.onPageCommitVisible(view, commitUrl)
                if (session.settled) return
                solver.onPageLoaded()
            }

            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                super.onPageFinished(view, finishedUrl)
                if (session.settled) return
                // 导航/重载后文档重建：补一次钩子（onPageStarted 可能早于 document_start）、
                // 指纹重注、控件登台与布局稳定状态清零
                runCatching { view?.evaluateJavascript(CF_SHADOW_HOOK_JS, null) }
                runCatching { view?.evaluateJavascript(CF_FINGERPRINT_JS, null) }
                solver.onPageLoaded()
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 看门狗：若 decorView.post 因 Activity 提前销毁/分离未执行，超时自动清理并升级
        mainHandler.postAtTime(
            {
                if (!session.settled && !session.attached) {
                    AppLog.warning("CFSilent", "Silent WebView attach timed out; tearing down")
                    settle(passed = false)
                }
            },
            session,
            android.os.SystemClock.uptimeMillis() + ATTACH_WATCHDOG_MS
        )

        // 先 attach（全屏、decorView 底层）再 loadUrl：渲染器只有挂到窗口才执行 JS
        val posted = activity.window.decorView.post {
            if (session.settled) return@post
            val host = session.hostActivityRef.get()
            if (host == null || host.isFinishing || host.isDestroyed || host.window == null) {
                settle(passed = false)
                return@post
            }
            val decor = host.window.decorView as? ViewGroup ?: run {
                settle(passed = false)
                return@post
            }
            session.attached = true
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
            webView.requestFocus()
            webView.loadUrl(url)
            val startRunnable = Runnable { if (!session.settled) solver.start() }
            session.startSolverRunnable = startRunnable
            webView.postDelayed(startRunnable, SOLVER_START_DELAY_MS)
        }
        if (!posted) {
            settle(passed = false)
        }
    }
}
