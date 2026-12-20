package com.furflix.app.data.remote

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.WebView
import com.furflix.app.data.log.AppLog

/**
 * CF 挑战自动求解战役驱动器（Android WebView 侧接管）。
 *
 * 静默验证器与人工验证对话框**共用**这一份 tick 逻辑，保证两处过盾口径一致。
 *
 * ## 时序契约（2026-12 CDP 实测锁定，见 [CloudflareChallengeSolver] 文档）
 *
 * ```
 * onPageStarted → 注入 CF_SHADOW_HOOK_JS + CF_FINGERPRINT_JS（必须在页面脚本前）
 *         │
 *   ┌─────▼──────────────────────────────────────────────────────┐
 *   │ 阶段 A：等待控件登台（无点击）                             │
 *   │   · 每 tick 探测，直到 widgetBox() != null                 │
 *   │   · 记下首次可见时刻 tVisible                              │
 *   └─────┬──────────────────────────────────────────────────────┘
 *         │ 阶段 B：静置 + 布局稳定（无点击）
 *   ┌─────▼──────────────────────────────────────────────────────┐
 *   │   · now - tVisible >= MIN_SETTLE_MS (6s)                   │
 *   │   · 连续两帧 widgetBox 偏差 <= LAYOUT_STABLE_EPSILON_PX    │
 *   │   · clearance 未签发                                        │
 *   └─────┬──────────────────────────────────────────────────────┘
 *         │ 阶段 C：点击 → 纯观察
 *   ┌─────▼──────────────────────────────────────────────────────┐
 *   │   · 点 label 带中心（第 N 次叠加带内抖动）                 │
 *   │   · 此后 CLICK_OBSERVE_MS (8s) 内**零输入**，只判通过      │
 *   │   · 未过 → 回到阶段 B 再点，最多 MAX_CLICK_ATTEMPTS (4) 次 │
 *   └─────┬──────────────────────────────────────────────────────┘
 *         │ 阶段 D：clearance 已签发 → 输入锁定期
 *   ┌─────▼──────────────────────────────────────────────────────┐
 *   │   · 停止一切点击与重载，只轮询通过判据                     │
 *   └────────────────────────────────────────────────────────────┘
 * ```
 *
 * 这四段是从实测反推的：只改"控件出现后等多久"就能把结果从 FAIL 翻成 PASS，
 * 说明 Turnstile 的矩形先于内部事件绑定出现，早点必被吞。
 *
 * 线程纪律：所有 tick 在 WebView 所属主线程的 Handler 上串行执行；[stop] 可从
 * 任意线程调用且幂等（销毁 WebView 前必须先 stop，避免向已 destroy 的 view 派发）。
 */
class CloudflareAutoSolver(
    private val webView: WebView,
    private val softDeadlineMs: Long,
    private val onPassed: () -> Unit,
    private val onExhausted: (reason: String) -> Unit,
    private val beforePassCheck: () -> Unit = {},
    private val fastPassOnClearance: Boolean = false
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
    private var startedAtMs = 0L

    /** 当前探测结果（诊断/日志用，也在点击时提供 visualViewport 参数）。 */
    var lastProbe: ChallengeProbe = ChallengeProbe.NONE
        private set

    /** 首次探到可用控件的时刻（`null` = 尚未登台）。 */
    private var widgetSeenAtMs: Long? = null

    /** 上一帧控件外框，用于布局稳定性判定。 */
    private var lastWidgetBox: WidgetBox? = null

    /** 已确认布局稳定的时刻（`null` = 尚未稳定）。 */
    private var layoutSettledAtMs: Long? = null

    /** 点击后纯观察的截止时刻（0 = 不在观察期）。 */
    private var observeUntilMs = 0L

    private var touchTaps = 0
    private var jsClicks = 0
    private var clickAttempts = 0
    /** clearance 首次被观测到的时刻（`null` = 尚未签发）。 */
    private var clearanceSeenAtMs: Long? = null

    /**
     * clearance 签发后主动换取内容的次数。
     *
     * 实测（2026-12 真机 / 模拟器）：`cf_clearance` 会在**零点击**时由页面自身的
     * 上次挑战流程签发（`cf_clearance observed at tick=0 … taps=0, jsClicks=0, clicks=0`），
     * 而文档仍停在 "Just a moment..."。此时 `CF_PASS_CHECK_JS` 永远返回 `CHALLENGE`
     * （`_cf_chl_opt` / `cf-challenge-running` 还在），旧逻辑只轮询不动作，直到软截止
     * 判 FAILED 并升级人工。必须在 clearance 落地后主动 `reload()` 一次，让浏览器
     * 带着 cf_clearance 重新请求站点内容。
     *
     * 2026-12 实测补充：clearance 后 600ms reload 会在第一次 reload 尚未完成
     * （onPageLoaded 约 1.8s 后才回调）时触发第二次 reload，日志表现为
     * `reloading (1)` → `reloading (2)`。延迟已抬到 900ms、预算降为 1 次，
     * 只换取一次内容即可。
     */
    private var clearanceReloads = 0

    /** 阶段标签，仅日志用。 */
    private fun phase(): String = when {
        clearanceSeenAtMs != null && clearanceReloads > 0 && reloaded -> "LOCKDOWN_RELOADED"
        clearanceSeenAtMs != null -> "LOCKDOWN"
        observeUntilMs > SystemClock.uptimeMillis() -> "OBSERVE"
        layoutSettledAtMs == null -> "SETTLE"
        else -> "CLICK_READY"
    }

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
     * 页面导航完成（含 reload / meta-refresh）：文档重建后指纹标记、控件登台时刻、
     * 布局稳定性、OK 计数全部失效，必须重来。
     *
     * 刻意保留：`clearanceSeenAtMs`（凭证按站点域签发，重载不撤销）、
     * `clickAttempts`（防止 reload 循环无限点击）、`reloaded`。
     */
    fun onPageLoaded() {
        if (stopped) return
        widgetSeenAtMs = null
        lastWidgetBox = null
        layoutSettledAtMs = null
        observeUntilMs = 0L
        okCount = 0
        lastOkAtMs = 0L
        // 页面导航/重载落定后立即复核一次通过判据，不必干等下一轮 800ms tick
        if (running) {
            handler.post {
                if (stopped || !running) return@post
                runCatching { beforePassCheck() }
                checkPassThen { /* 若未通过则继续由常规 tick 接管 */ }
            }
        }
    }

    /** 最近一次探测结果（诊断用）。 */
    fun probe(): ChallengeProbe = lastProbe

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (stopped || !running) return
            val now = SystemClock.uptimeMillis()
            // 硬上限：控件始终不登台（页面挂死 / 非挑战页）时的绝对兑底。
            // 真机日志：模拟器冷启动时控件在 start() 后 42s 才注入，所以硬上限
            // 必须留到 softDeadline 的两倍（默认 72s），又不至于挂几分钟。
            val hardDeadlineMs = softDeadlineMs * 2
            if (now - startedAtMs >= hardDeadlineMs) {
                finishExhausted(
                    "hard deadline ${hardDeadlineMs}ms reached (tick=$tick, phase=${phase()}, " +
                        "taps=$touchTaps, jsClicks=$jsClicks, clicks=$clickAttempts)"
                )
                return
            }
            // 软截止从**控件登台**起算：真机日志显示挑战控件会在 solver.start() 后
            // 42s 才注入（模拟器冷启动 + 慢网），若从 start() 计时会在控件刚出现时
            // 就已经超预算，导致只点一次就收手。控件未登台则不计软截止。
            val anchor = widgetSeenAtMs ?: startedAtMs
            if (now - anchor >= softDeadlineMs) {
                finishExhausted(
                    "soft deadline ${softDeadlineMs}ms reached after widget seen " +
                        "(tick=$tick, phase=${phase()}, taps=$touchTaps, jsClicks=$jsClicks, " +
                        "clicks=$clickAttempts)"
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
        runCatching { beforePassCheck() }
        tick++

        // 输入锁定期：clearance 已签发，Turnstile 正在等服务端回执。
        // 2026-12 实测修正：旧注释说"此时任何输入（点击/重载）都会把刚通过的会话
        // 打回挑战页"——但实测日志显示，clearance 会在**零点击**时由页面自身签发，
        // 文档却仍停在 "Just a moment..."（`_cf_chl_opt` 还在，CF_PASS_CHECK_JS
        // 恒返回 CHALLENGE）。若只轮询，软截止到点会被判 FAILED 并升级人工。
        // 所以 clearance 落地后要主动 reload 一次（带 cf_clearance 换内容），
        // 重载后 `onPageLoaded` 重置探测状态，由 PROBE 判据接住通过。
        val clearanceAt = clearanceSeenAtMs
        if (clearanceAt != null) {
            val now = SystemClock.uptimeMillis()
            val elapsed = now - clearanceAt
            checkPassThen {
                if (stopped || !running) return@checkPassThen
                // 交互式验证中已观测到全新 cf_clearance：即便页面正在慢速重定向/加载目标站点，
                // 新凭证本身已落入 CookieManager，越过宽限即直接回执返回软件，不再把用户困在验证框里
                if (fastPassOnClearance && elapsed >= CLEARANCE_FAST_RETURN_MS) {
                    finishPassed()
                    return@checkPassThen
                }
                if (CloudflareChallengeSolver.shouldReloadAfterClearance(elapsed, clearanceReloads)) {
                    clearanceReloads++
                    AppLog.info(
                        "CFSolve",
                        "clearance is set but page still on challenge; reloading " +
                            "($clearanceReloads) to exchange clearance for content"
                    )
                    runCatching { webView.reload() }
                }
                scheduleNext()
            }
            return
        }

        probeThen { proceedAfterProbe() }
    }

    /** 拿到最新探测结果后的状态机推进。 */
    private fun proceedAfterProbe() {
        val now = SystemClock.uptimeMillis()

        // ① 先判通过：挑战一旦离开立即收口，不再多打一次点击
        checkPassThen {
            if (stopped || !running) return@checkPassThen

            val box = lastProbe.widgetBox()
            if (box != null) {
                if (widgetSeenAtMs == null) {
                    widgetSeenAtMs = now
                    AppLog.info(
                        "CFSolve",
                        "widget detected: box=(${box.left.toInt()},${box.top.toInt()}," +
                            "${box.width.toInt()}x${box.height.toInt()}) " +
                            "targets=${lastProbe.targets.size} cType=${lastProbe.cType.ifEmpty { "n/a" }}"
                    )
                }
                if (CloudflareChallengeSolver.isLayoutStable(lastWidgetBox, box)) {
                    if (layoutSettledAtMs == null) {
                        layoutSettledAtMs = now
                        AppLog.info(
                            "CFSolve",
                            "layout stable after ${now - (widgetSeenAtMs ?: now)}ms " +
                                "(box=(${box.left.toInt()},${box.top.toInt()}))"
                        )
                    }
                } else {
                    // 布局还在动：撤销稳定标记，重新等待
                    layoutSettledAtMs = null
                }
                lastWidgetBox = box
            } else if (lastWidgetBox != null) {
                // 控件消失：回到阶段 A（可能是 Turnstile 重绘）
                lastWidgetBox = null
                layoutSettledAtMs = null
            }

            // ② 观察期内零输入
            if (now < observeUntilMs) {
                scheduleNext()
                return@checkPassThen
            }

            // ③ 判据未满足才评估动作
            val action = decideAction(now, box)
            executeAction(action)
        }
    }

    /**
     * 决定本轮动作。
     *
     * 与旧的 `actionForTick` 表驱动不同：这里是**状态驱动**——只有"控件已登台、
     * 静置够久、布局稳定、不在观察期、点击未超预算"五个条件同时成立才会点击。
     * [CloudflareChallengeSolver.actionForTick] 仍保留作为确定性参考实现（单测锁定
     * 梯度形状与预算），运行时不直接照表执行。
     */
    private fun decideAction(now: Long, box: WidgetBox?): ChallengeAction {
        val seenAt = widgetSeenAtMs ?: return ChallengeAction.SCAN
        if (now - seenAt < CloudflareChallengeSolver.MIN_SETTLE_MS) return ChallengeAction.SCAN
        if (layoutSettledAtMs == null) return ChallengeAction.SCAN
        if (box == null) return ChallengeAction.SCAN

        if (clickAttempts >= CloudflareChallengeSolver.MAX_CLICK_ATTEMPTS) {
            return if (!reloaded) ChallengeAction.RELOAD else ChallengeAction.SCAN
        }

        // 每两次触摸插一次 JS 兜底（同源布局才有意义，成本极低）
        if (clickAttempts in 1..2 && clickAttempts % 2 == 0) {
            return ChallengeAction.JS_CLICK_CHECKBOX
        }
        return ChallengeAction.TOUCH_LABEL
    }

    /** 锁定期专用轮询：只判通过，不发任何输入。 */
    private fun checkCleared() {
        checkPassThen { scheduleNext() }
    }

    private inline fun checkPassThen(crossinline cont: () -> Unit) {
        runCatching {
            webView.evaluateJavascript(CF_PASS_CHECK_JS) { result ->
                if (stopped || !running) return@evaluateJavascript
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r == "OK") {
                    // 新 clearance 已落地时首帧 OK 即刻收口，无需多等一轮 800ms 复核
                    if (clearanceSeenAtMs != null) {
                        finishPassed()
                        return@evaluateJavascript
                    }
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
                cont()
            }
        }.onFailure { cont() }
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
        // 新凭证落地后立刻判一次通过，避免白等下一轮 tick
        if (running) {
            handler.post {
                if (stopped || !running) return@post
                checkPassThen { }
            }
        }
    }

    private fun executeAction(action: ChallengeAction) {
        when (action) {
            ChallengeAction.SCAN -> scheduleNext()

            ChallengeAction.JS_CLICK_CHECKBOX -> {
                clickAttempts++
                jsClicks++
                observeUntilMs = SystemClock.uptimeMillis() + CloudflareChallengeSolver.CLICK_OBSERVE_MS
                runCatching {
                    webView.evaluateJavascript(CF_JS_CLICK_JS) { r ->
                        AppLog.debug("CFSolve", "JS checkbox click -> ${r?.trim()}")
                    }
                }
                AppLog.info(
                    "CFSolve",
                    "JS click attempt=$clickAttempts; observing " +
                        "${CloudflareChallengeSolver.CLICK_OBSERVE_MS}ms"
                )
                scheduleNext()
            }

            ChallengeAction.TOUCH_LABEL -> {
                val point = CloudflareChallengeSolver.tapPoint(
                    lastProbe,
                    ChallengeAction.TOUCH_LABEL,
                    clickAttempts
                )
                if (point == null) {
                    // 靶点消失（Turnstile 重绘）：不消耗预算，回到 SETTLE
                    AppLog.debug("CFSolve", "touch skipped: no widget box in probe")
                    layoutSettledAtMs = null
                    lastWidgetBox = null
                    scheduleNext()
                    return
                }
                clickAttempts++
                observeUntilMs = SystemClock.uptimeMillis() + CloudflareChallengeSolver.CLICK_OBSERVE_MS
                val dispatched = ChallengeTouchInjector.tapCss(
                    webView,
                    point.first,
                    point.second,
                    lastProbe
                )
                if (dispatched) touchTaps++
                AppLog.info(
                    "CFSolve",
                    "touch attempt=$clickAttempts point=(${point.first.toInt()},${point.second.toInt()})css " +
                        "dispatched=$dispatched observing ${CloudflareChallengeSolver.CLICK_OBSERVE_MS}ms " +
                        "(widgets=${lastProbe.targets.size}, phase=${phase()})"
                )
                scheduleNext()
            }

            ChallengeAction.RELOAD -> {
                if (clearanceSeenAtMs != null || reloaded) {
                    AppLog.debug("CFSolve", "reload skipped (clearance=${clearanceSeenAtMs != null}, reloaded=$reloaded)")
                    scheduleNext()
                } else {
                    reloaded = true
                    okCount = 0
                    lastOkAtMs = 0L
                    observeUntilMs = 0L
                    AppLog.info("CFSolve", "reloading challenge page once (clicks=$clickAttempts, no clearance yet)")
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
                lastProbe = CloudflareChallengeSolver.parseProbe(decodeProbeResult(raw))
                if (lastProbe === ChallengeProbe.NONE || lastProbe.targets.isEmpty()) {
                    AppLog.debug("CFSolve", "probe empty/undecodable: ${raw?.take(80)}")
                } else {
                    // 诊断行：checkboxChecked 是判断"触摸是否真的落到 DOM"的唯一现场证据。
                    // false + 无 clearance = 事件未到达 renderer；true + 无 clearance = 到了但不被信任。
                    AppLog.debug(
                        "CFSolve",
                        "probe targets=${lastProbe.targets.size} checked=${lastProbe.checkboxChecked} " +
                            "taps=pd${lastProbe.tapPointerDown}/ts${lastProbe.tapTouchStart}/cl${lastProbe.tapClick} " +
                            "vp=${lastProbe.viewportWidth.toInt()}x${lastProbe.viewportHeight.toInt()} " +
                            "vv=${lastProbe.visualViewportWidth.toInt()}x${lastProbe.visualViewportHeight.toInt()}"
                    )
                }
                cont()
            }
        }.onFailure {
            lastProbe = ChallengeProbe.NONE
            cont()
        }
    }

    /**
     * `evaluateJavascript` 会返回带外层引号、内部双引号转义的 JSON 字符串。
     *
     * 探测回包是纯 ASCII 加数字，未转义时长度可达数百字符；这里做两级解码：
     * 先去外层引号，再把 `\"` 还原，最后兜掉 `\n` / `\\`。
     */
    private fun decodeProbeResult(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return ""
        return text
            .removeSurrounding("\"")
            .replace("\\\\", "\\")
            .replace("\\\"", "\"")
            .replace("\\n", "")
            .replace("\\r", "")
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

        /** 交互式弹窗中观测到新 clearance 后的最大等待宽限（避免慢重定向/慢加载卡住返回）。 */
        const val CLEARANCE_FAST_RETURN_MS = 1_400L
    }
}
