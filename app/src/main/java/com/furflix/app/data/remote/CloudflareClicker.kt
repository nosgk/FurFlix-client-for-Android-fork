package com.furflix.app.data.remote

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.WebView
import com.furflix.app.data.log.AppLog

/**
 * CF 挑战页自动点击（Android 侧动作层，借鉴 gamemale `_try_click_turnstile`）。
 *
 * Turnstile 复选框在跨域 iframe 内，页面 JS 点不到；但把 [MotionEvent] 直接交给
 * [WebView.dispatchTouchEvent] 后，事件走浏览器自己的输入管线与命中测试——
 * 和真人触摸一样穿透到 iframe 内部（等价于 Playwright 的 `mouse.click`），
 * 事件在页面内 `isTrusted=true`。
 *
 * 流程：探测（[CF_CLICK_PROBE_JS]，纯解析见 [parseCfClickProbe]）→ 按序派发
 * DOWN/MOVE/UP 触摸序列 → 各点之间留 [TAP_GAP_MS] 间隔。探测到非挑战页或
 * 无可测量控件时**一个事件都不派发**，因此可以在静默窗口内周期调用。
 *
 * 线程纪律：所有方法可任意线程调用，内部统一切主线程（WebView 只能在主线程用）。
 */
object CloudflareClicker {

    private const val TAG = "CFClick"

    /** 单点触摸内 MOVE 相对 DOWN 的延迟 */
    private const val TAP_MOVE_DELAY_MS = 50L

    /** 单点触摸内 UP 相对 DOWN 的延迟 */
    private const val TAP_UP_DELAY_MS = 120L

    /** 相邻两个点击点之间的间隔（给浏览器处理上一次点击留时间） */
    private const val TAP_GAP_MS = 380L

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 是否有一次**合成**触摸手势正在派发（DOWN 已发、UP 未发）。
     * 对话框用它区分"用户自己在点"与"我们替用户点"：用户一旦真的动手，
     * 自动点击立即让位（见 [com.furflix.app.ui.components.CloudflareGateDialog]）。
     */
    @Volatile
    var syntheticGestureActive: Boolean = false
        private set

    /**
     * 探测并点击一轮。
     *
     * @param reason 日志标记（静默节拍/对话框/页面加载完成等）
     */
    fun attempt(webView: WebView, reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { attempt(webView, reason) }
            return
        }
        if (!webView.isAttachedToWindow) {
            AppLog.debug(TAG, "skip ($reason): WebView detached")
            return
        }
        runCatching {
            webView.evaluateJavascript(CF_CLICK_PROBE_JS) { raw ->
                // 传真实视图尺寸：页内 CSS px 必须按 viewWidth/innerWidth 换算，
                // 只乘 devicePixelRatio 会把点派到屏幕外（见 parseCfClickProbe KDoc）
                val probe = parseCfClickProbe(raw, webView.width, webView.height)
                val diag = probeDiag(raw)
                when (probe) {
                    CfClickProbe.NotChallenge ->
                        AppLog.debug(TAG, "no tap ($reason): $diag")
                    CfClickProbe.NoTarget ->
                        // managed 挑战没有可点控件是常态；打出页面实况便于对账
                        // "为什么没点"（title/cType/stage/turnstile/iframe/readyState）
                        AppLog.info(TAG, "challenge w/o widget ($reason): $diag")
                    is CfClickProbe.Targets -> {
                        AppLog.info(
                            TAG,
                            "tap x${probe.points.size} ($reason): " +
                                probe.points.joinToString { "${it.label}(${it.xPx},${it.yPx})" } +
                                " | $diag"
                        )
                        dispatchTaps(webView, probe.points)
                        if (needsKeyboardFallback(diag)) {
                            AppLog.info(TAG, "keyboard fallback after taps ($reason)")
                            mainHandler.postDelayed(
                                { dispatchKeyboardFallback(webView) },
                                TAP_UP_DELAY_MS
                            )
                        }
                    }
                }
            }
        }.onFailure {
            AppLog.warning(TAG, "probe failed ($reason): ${it.javaClass.simpleName}")
        }
    }

    /**
     * 量不到真实控件（`tw=0;ifr=0`）的 interactive 挑战：除了中心兜底点击，再补一次
     * 键盘 Tab/Space（gamemale 同款）——部分版本把控件画在 closed shadow root 里，
     * 触摸命中测试够不到，但 Tab 仍可能把焦点送进 iframe。
     */
    private fun needsKeyboardFallback(diag: String): Boolean =
        diag.contains("ct=interactive") && diag.contains("tw=0") && diag.contains("ifr=0")

    /** 截取探测返回里的诊断尾巴（`t=…;ct=…;st=…;tw=…;ifr=…;rs=…`），供日志定位页面实况。 */
    private fun probeDiag(raw: String?): String {
        val text = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
        if (text.isEmpty()) return "<empty>"
        val tail = text.substringAfterLast('|')
        return (if (tail == text) text else tail).take(160)
    }

    /** 按序派发全部点击点：每点一个完整 DOWN→MOVE→UP 手势。 */
    private fun dispatchTaps(webView: WebView, points: List<CfTapPoint>) {
        var delayMs = 0L
        for (point in points) {
            mainHandler.postDelayed({
                if (webView.isAttachedToWindow) {
                    dispatchTap(webView, point.xPx.toFloat(), point.yPx.toFloat())
                }
            }, delayMs)
            delayMs += TAP_GAP_MS
        }
    }

    /**
     * 派发一次「轻微移动」的点击：DOWN 后 50ms 带 2px 位移的 MOVE、120ms 抬起。
     * 位移让输入序列看起来像手指轻点而非纯程序点，且符合触摸判定（无 MOVE 的
     * DOWN/UP 在部分内核里会被当成 tap 的退化情况处理）。
     */
    private fun dispatchTap(webView: WebView, x: Float, y: Float) {
        val downAt = SystemClock.uptimeMillis()
        syntheticGestureActive = true
        sendMotion(webView, downAt, downAt, MotionEvent.ACTION_DOWN, x, y)
        mainHandler.postDelayed({
            sendMotion(
                webView, downAt, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE, x + 2f, y + 1f
            )
        }, TAP_MOVE_DELAY_MS)
        mainHandler.postDelayed({
            sendMotion(
                webView, downAt, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP, x + 2f, y + 1f
            )
            syntheticGestureActive = false
        }, TAP_UP_DELAY_MS)
    }

    private fun sendMotion(
        webView: WebView,
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float
    ) {
        if (!webView.isAttachedToWindow) return
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        // 标成触摸源：浏览器按触摸手势处理（否则可能被当成未知输入源忽略）
        runCatching { event.source = InputDevice.SOURCE_TOUCHSCREEN }
        runCatching { webView.dispatchTouchEvent(event) }
        event.recycle()
    }

    /**
     * 键盘兜底（gamemale 的 `page.keyboard.press('Tab'); press('Space')`）：
     * interactive 挑战但控件在 shadow DOM 里量不出矩形时（诊断尾巴
     * `ct=interactive;tw=0;ifr=0`），中心兜底点击之后再补一次——Tab 把焦点移进
     * Turnstile iframe、Space 勾选复选框。managed/正常页面绝不调用。
     */
    private fun dispatchKeyboardFallback(webView: WebView) {
        runCatching {
            // 记下原焦点：静默验证的 WebView 藏在界面底下，抢走输入焦点会顺手
            // 关掉用户正在用的软键盘——按键派发完立刻还回去
            val previousFocus = webView.rootView.findFocus()
            webView.requestFocus()
            val now = SystemClock.uptimeMillis()
            for (code in intArrayOf(KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SPACE)) {
                webView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                webView.dispatchKeyEvent(KeyEvent(now, now + 40, KeyEvent.ACTION_UP, code, 0))
            }
            if (previousFocus != null && previousFocus !== webView) {
                previousFocus.requestFocus()
            }
        }.onFailure { AppLog.warning(TAG, "keyboard fallback failed: ${it.javaClass.simpleName}") }
    }
}
