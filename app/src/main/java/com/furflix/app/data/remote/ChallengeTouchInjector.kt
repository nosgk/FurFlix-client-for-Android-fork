package com.furflix.app.data.remote

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import com.furflix.app.data.log.AppLog

/**
 * 原生触摸注入：把 WebView 视口内的 **CSS px** 坐标转成 `MotionEvent` 序列并投递。
 *
 * 为什么不用 JS 的 `elementFromPoint(...).click()`：Turnstile 的复选框在
 * `challenges.cloudflare.com` 的跨域 iframe 里，父文档拿不到该 DOM；只有真正经过
 * WebView 输入管线（renderer → iframe hit-test）的事件才会被浏览器当作**用户手势**
 * （`isTrusted=true`，且带真实 pointer 采样）。这是自动过 managed challenge 的关键，
 * 也是本模块存在的唯一理由。
 *
 * 投递序列按真实手指形态：
 *  ACTION_DOWN(pressure 0.8, size 0.2, SOURCE_TOUCHSCREEN) →
 *  ACTION_MOVE ×1（微抖 0.5dp，Turnstile 的 pointermove 采样需要非零位移） →
 *  ACTION_UP。
 * 每次注入带 [MIN_TAP_GAP_MS] 节律闸门，避免被「点击过快/零抖动」启发式扣分。
 */
object ChallengeTouchInjector {

    /** 两次注入之间的最小间隔：真人连续点击不会低于此节律。 */
    const val MIN_TAP_GAP_MS = 320L

    /** DOWN 与 UP 之间的按压时长（真人轻点典型 60..110ms）。 */
    private const val PRESS_MS = 80L

    @Volatile
    private var lastTapAtMs = 0L

    /** CSS px 命中盒判定：目标须落在视口内且视口本身有效。 */
    internal fun isHittable(x: Float, y: Float, viewportWidthPx: Float, viewportHeightPx: Float): Boolean =
        x >= 0f && y >= 0f && x <= viewportWidthPx && y <= viewportHeightPx &&
            viewportWidthPx > 0f && viewportHeightPx > 0f

    /**
     * 在 [webView] 的 (cssX, cssY) 处注入一次轻点。任意线程安全（内部跳主线程）。
     *
     * @return true = 已投递；false = 目标在视口外/节律闸门内/WebView 不可用。
     */
    fun tapCss(webView: WebView, cssX: Float, cssY: Float, cssViewportWidth: Int = 0): Boolean {
        val density = webView.resources.displayMetrics.density
        // CSS px → 设备 px 的真实比例：页面若带 viewport meta（initial-scale），
        // 视口 CSS 宽 ≠ viewWidth/density，必须用探到的 innerWidth 反算，
        // 否则点击会横向偏移（点不到复选框）。
        val scale = if (cssViewportWidth > 0 && webView.width > 0) {
            webView.width.toFloat() / cssViewportWidth.toFloat()
        } else {
            density
        }
        val px = cssX * scale
        val py = cssY * scale
        if (!isHittable(px, py, webView.width.toFloat(), webView.height.toFloat())) {
            AppLog.debug(
                "CFTap",
                "tap skipped: (${cssX.toInt()},${cssY.toInt()})css -> (${px.toInt()},${py.toInt()})px " +
                    "outside ${webView.width}x${webView.height}"
            )
            return false
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastTapAtMs < MIN_TAP_GAP_MS) return false
        lastTapAtMs = now

        val jitter = if (now % 2L == 0L) 0.5f else -0.5f

        fun deliver() {
            val t0 = SystemClock.uptimeMillis()
            val down = runCatching {
                webView.dispatchTouchEvent(event(t0, t0, MotionEvent.ACTION_DOWN, px, py, scale))
            }.getOrDefault(false)
            val move = runCatching {
                webView.dispatchTouchEvent(
                    event(t0, t0 + 24L, MotionEvent.ACTION_MOVE, px + jitter * scale, py, scale)
                )
            }.getOrDefault(false)
            val up = runCatching {
                webView.dispatchTouchEvent(
                    event(t0, t0 + PRESS_MS, MotionEvent.ACTION_UP, px + jitter * scale, py, scale)
                )
            }.getOrDefault(false)
            AppLog.info(
                "CFTap",
                "touch tap css=(${cssX.toInt()},${cssY.toInt()}) scale=$scale " +
                    "down=$down move=$move up=$up"
            )
        }

        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) deliver()
        else webView.post { deliver() }
        return true
    }

    /**
     * 单点事件构造。用 14 参 `obtain` 直接带 source/flags，避免构造后再改只读属性。
     */
    private fun event(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        @Suppress("UNUSED_PARAMETER") density: Float
    ): MotionEvent {
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (action == MotionEvent.ACTION_UP) 0f else 0.8f
            size = 0.2f
        }
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            arrayOf(props),
            arrayOf(coords),
            0,
            0,
            1f,
            1f,
            0,
            0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
    }

    /** 仅供单测：复位节律闸门。 */
    internal fun resetForTest() {
        lastTapAtMs = 0L
    }
}
