package com.furflix.app.data.remote

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.WebView
import com.furflix.app.data.log.AppLog

/**
 * CF 挑战自动求解战役驱动器（Android WebView 侧接管）。
 *
 * 静默验证器与人工验证对话框**共用**这一份 tick 逻辑，保证两处过盾口径一致：
 *
 *  1. **指纹对齐**：首 tick 注入 [CF_FINGERPRINT_JS]（幂等），把
 *     `navigator.webdriver` / plugins / `window.chrome` / WebGL vendor /
 *     notifications 权限态补成真实移动 Chrome 形态；
 *  2. **通过判据**：每 tick 跑 [CF_PASS_CHECK_JS]，连续两次 OK（间隔
 *     ≥ [MIN_OK_GAP_MS]）才算过——躲开 challenge 骨架的 meta-refresh 最后一跳；
 *  3. **自动点击**：探测 [CF_PROBE_JS] → 按 [CloudflareChallengeSolver.actionForTick]
 *     的确定性梯度推进。页内复选框走 JS 合成事件；跨域 iframe 里的复选框走
 *     [ChallengeTouchInjector] 的原生触摸（唯一能触发 Turnstile 的路径）；
 *     全流程点击次数由 [CloudflareChallengeSolver.MAX_CLICK_ATTEMPTS] 硬封顶；
 *  4. **输入锁定期**：一旦 [onClearanceIssued] 被调用（`cf_clearance` 已落库），
 *     立刻停止一切点击与重载，只轮询通过判据——实测这是唯一不把会话打回
 *     挑战页的做法（2026-12 桌面 Edge 实测：签发后重载 100% 重新进挑战）；
 *  5. **中途 reload 一次**：仅在尚未拿到 clearance 时执行；
 *  6. **到期如实交回**：软截止不通过 → [onExhausted]，由调用方决定升级人工还是失败。
 *
 * 线程纪律：所有 tick 在 WebView 所属主线程的 Handler 上串行执行；[stop] 可从
 * 任意线程调用且幂等（销毁 WebView 前必须先 stop，避免向已 destroy 的 view 派发）。
 */
class CloudflareAutoSolver(
    private val webView: WebView,
    private val softDeadlineMs: Long,
    private val onPassed: () -> Unit,
    private val onExhausted: (reason: String) -> Unit,
    private val beforePassCheck: () -> Unit = {}
) {

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    @Volatile
    private var stopped = false

    private var tick = 0
    private var okCount = 0
    private var lastOkAtMs = 0L
    private var reloaded = false
    private var fingerprintInjected = false
    private var startedAtMs = 0L
    private var lastProbe: ChallengeProbe = ChallengeProbe.NONE
    private var touchTaps = 0
    private var jsClicks = 0

    /** 已发出的点击动作计数（JS 合成 + 原生触摸合计），用于封顶。 */
    private var clickAttempts = 0

    /** clearance 首次被观测到的时刻（`null` = 尚未签发）。 */
    private var clearanceSeenAtMs: Long? = null

    fun start() {
        if (running || stopped) return
        running = true
        startedAtMs = SystemClock.uptimeMillis()
        handler.post(tickRunnable)
    }

    fun stop() {
        stopped = true
        running = false
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * 页面导航完成（含 reload / meta-refresh）：文档重建后指纹标记与 OK 计数都失效，
     * 需重新注入与重新计数；tick 计数保留以延续动作梯度（避免重复打到同一动作）。
     */
    fun onPageLoaded() {
        if (stopped) return
        fingerprintInjected = false
        okCount = 0
        lastOkAtMs = 0L
        // 页面重建后 Turnstile 会重新注入，坐标抖动阶梯从 0 重来。
        // clearanceSeenAtMs 刻意保留：凭证是站点域的，重载不清除它。
    }

    /** 最近一次探测结果（诊断/日志用） */
    fun probe(): ChallengeProbe = lastProbe

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (stopped || !running) return
            if (SystemClock.uptimeMillis() - startedAtMs >= softDeadlineMs) {
                finishExhausted(
                    "soft deadline ${softDeadlineMs}ms reached (tick=$tick, taps=$touchTaps, jsClicks=$jsClicks)"
                )
                return
            }
            step()
        }
    }

    private fun scheduleNext() {
        if (stopped || !running) return
        handler.postDelayed(tickRunnable, CloudflareChallengeSolver.TICK_MS)
    }

    private fun step() {
        if (!fingerprintInjected) {
            fingerprintInjected = true
            runCatching { webView.evaluateJavascript(CF_FINGERPRINT_JS, null) }
        }
        runCatching { beforePassCheck() }

        // 锁定期：clearance 已签发，Turnstile 正在等服务端回执。
        // 实测此时任何输入（点击/重载）都会把刚通过的会话打回挑战页，只能纯等。
        if (clearanceSeenAtMs != null) {
            checkCleared()
            return
        }

        val action = CloudflareChallengeSolver.actionForTick(tick)
        // 先判通过：挑战一旦离开，立即收口，不再多打一次点击
        runCatching {
            webView.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                if (stopped || !running) return@evaluateJavascript
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r == "OK") {
                    val now = SystemClock.uptimeMillis()
                    if (okCount == 0) {
                        okCount = 1
                        lastOkAtMs = now
                    } else if (now - lastOkAtMs >= MIN_OK_GAP_MS) {
                        finishPassed()
                        return@evaluateJavascript
                    }
                } else {
                    okCount = 0
                }
                if (stopped || !running) return@evaluateJavascript
                executeAction(action)
            }
        }.onFailure { executeAction(action) }
    }

    /**
     * 锁定期专用轮询：只判通过，不发任何输入。
     *
     * 实测 clearance 签发后的 4~16 s 里，CF 的 challenge-platform 正在等自家
     * 服务端的放行回执；额外输入会被当成「人类又点了一下」而从头验证。
     */
    private fun checkCleared() {
        runCatching {
            webView.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                if (stopped || !running) return@evaluateJavascript
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r == "OK") {
                    val now = SystemClock.uptimeMillis()
                    if (okCount == 0) {
                        okCount = 1
                        lastOkAtMs = now
                    } else if (now - lastOkAtMs >= MIN_OK_GAP_MS) {
                        finishPassed()
                        return@evaluateJavascript
                    }
                } else {
                    okCount = 0
                }
                scheduleNext()
            }
        }.onFailure { scheduleNext() }
    }

    /**
     * 观测到 `cf_clearance` 已落入 CookieManager 时调用（由静默验证器 / 对话框
     * 的 Cookie 轮询触发）。幂等：重复调用只保留首次时刻。
     */
    fun onClearanceIssued() {
        if (stopped || clearanceSeenAtMs != null) return
        clearanceSeenAtMs = SystemClock.uptimeMillis()
        AppLog.info(
            "CFSolve",
            "cf_clearance observed at tick=$tick; entering input lockdown " +
                "(taps=$touchTaps, jsClicks=$jsClicks, clicks=$clickAttempts)"
        )
    }

    private fun executeAction(action: ChallengeAction) {
        tick++
        // 点击封顶：实测过盾只需 1~3 次有效点击，超预算后只探测只等不点
        val clickAllowed = clickAttempts < CloudflareChallengeSolver.MAX_CLICK_ATTEMPTS
        when (action) {
            ChallengeAction.SCAN -> probeThen { scheduleNext() }
            ChallengeAction.JS_CLICK_CHECKBOX -> if (!clickAllowed) {
                AppLog.debug("CFSolve", "JS click budget exhausted ($clickAttempts); scan only")
                probeThen { scheduleNext() }
            } else {
                probeThen {
                    clickAttempts++
                    jsClicks++
                    runCatching {
                        webView.evaluateJavascript(CF_JS_CLICK_JS) { r ->
                            AppLog.debug("CFSolve", "JS checkbox click -> ${r?.trim()}")
                        }
                    }
                    scheduleNext()
                }
            }
            ChallengeAction.TOUCH_CHECKBOX, ChallengeAction.TOUCH_IFRAME_CENTER -> if (!clickAllowed) {
                AppLog.debug("CFSolve", "touch budget exhausted ($clickAttempts); scan only")
                probeThen { scheduleNext() }
            } else {
                probeThen {
                    val point = CloudflareChallengeSolver.tapPoint(lastProbe, action, clickAttempts)
                    if (point != null) {
                        clickAttempts++
                        val dispatched = ChallengeTouchInjector.tapCss(
                            webView,
                            point.first,
                            point.second,
                            cssViewportWidth = lastProbe.viewportWidth
                        )
                        if (dispatched) touchTaps++
                        AppLog.info(
                            "CFSolve",
                            "touch action=$action stage=${lastProbe.cType} " +
                                "targets=${lastProbe.targets.size} " +
                                "point=(${point.first.toInt()},${point.second.toInt()})css " +
                                "dispatched=$dispatched attempt=$clickAttempts"
                        )
                    } else {
                        AppLog.debug(
                            "CFSolve",
                            "touch action=$action skipped: no plausible target (cType=${lastProbe.cType})"
                        )
                    }
                    scheduleNext()
                }
            }
            ChallengeAction.RELOAD -> {
                // clearance 已签发时重载会把刚通过的会话打回挑战（实测），直接跳过
                if (clearanceSeenAtMs != null) {
                    AppLog.debug("CFSolve", "reload skipped: clearance already issued")
                    probeThen { scheduleNext() }
                } else if (reloaded) {
                    AppLog.debug("CFSolve", "reload already performed; continuing touch gradient")
                    probeThen { scheduleNext() }
                } else {
                    reloaded = true
                    okCount = 0
                    lastOkAtMs = 0L
                    AppLog.info("CFSolve", "reloading challenge page once (no clearance yet)")
                    runCatching { webView.reload() }
                    scheduleNext()
                }
            }
            ChallengeAction.GIVE_UP -> finishExhausted("solver gave up at tick=$tick")
        }
    }

    /** 探测后执行后续动作：探测失败不阻断，按「没有靶点」继续。 */
    private fun probeThen(cont: () -> Unit) {
        runCatching {
            webView.evaluateJavascript(CF_PROBE_JS) { raw ->
                if (stopped || !running) return@evaluateJavascript
                val decoded = raw?.removeSurrounding("\"")?.replace("\\\"", "\"") ?: ""
                lastProbe = CloudflareChallengeSolver.parseProbe(decoded)
                cont()
            }
        }.onFailure {
            lastProbe = ChallengeProbe.NONE
            cont()
        }
    }

    private fun finishPassed() {
        if (stopped) return
        running = false
        handler.removeCallbacksAndMessages(null)
        AppLog.info(
            "CFSolve",
            "challenge PASSED after $tick tick(s) (taps=$touchTaps, jsClicks=$jsClicks, " +
                "clicks=$clickAttempts, lockdown=${clearanceSeenAtMs != null})"
        )
        onPassed()
    }

    private fun finishExhausted(reason: String) {
        if (stopped) return
        running = false
        handler.removeCallbacksAndMessages(null)
        AppLog.warning("CFSolve", "challenge auto-solve exhausted: $reason")
        onExhausted(reason)
    }

    private companion object {
        /** 两次 OK 之间的最小间隔：躲开 meta-refresh 链的最后一跳。 */
        const val MIN_OK_GAP_MS = 400L
    }
}
