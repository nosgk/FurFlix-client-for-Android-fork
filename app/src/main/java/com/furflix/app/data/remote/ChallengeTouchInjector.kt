package com.furflix.app.data.remote

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import com.furflix.app.data.log.AppLog

/**
 * 原生触摸注入：把 WebView 视口内的 **CSS px** 坐标转成 `MotionEvent` 序列并投递。
 *
 * ## 为什么不用 JS 点击
 * Turnstile 复选框在 `challenges.cloudflare.com` 的跨域 iframe 里，父文档拿不到该 DOM；
 * 只有真正经过 WebView 输入管线（renderer → 命中测试 → iframe 路由）的事件才会被
 * 浏览器当作**用户手势**（`isTrusted=true`，带真实 pointer 采样）。
 *
 * ## 坐标换算（2026-12 CDP 实测校准）
 * 旧实现用 `webView.width / innerWidth` 作比例、忽略 `visualViewport` 偏移。
 * 页面一旦被缩放（双指 / `loadWithOverviewMode` / 系统字体缩放触发的 auto-zoom），
 * 点击就会横向或纵向漂移，正好漂出复选框。正确公式：
 * ```
 * k = webView.width / visualViewport.width            // 设备 px per 可见 CSS px
 * px = (cssX - visualViewport.offsetLeft) * k
 * py = (cssY - visualViewport.offsetTop)  * kY        // 纵向用 vh 单独算，避免非等比缩放
 * ```
 * `getBoundingClientRect()` 已是 viewport 相对坐标（含滚动），因此**不再叠加 scrollX/Y**。
 *
 * CDP 实测验证（412×915@2.625 / 320×640@2 / 768×1024@2 / 1080×1920@3 / 1.5 倍缩放）：
 * 同一 label 中心点在五种场景下全部签发 `cf_clearance`。
 *
 * ## 投递序列
 * `ACTION_DOWN(pressure 0.8, size 0.2, SOURCE_TOUCHSCREEN)` →
 * `ACTION_MOVE`（1dp 微抖，Turnstile 的 pointermove 采样需要非零位移）→ `ACTION_UP`。
 * 每次注入带 [MIN_TAP_GAP_MS] 节律闸门。
 */
object ChallengeTouchInjector {

    /** 两次注入之间的最小间隔：真人连续点击不会低于此节律。 */
    const val MIN_TAP_GAP_MS = 320L

    /** DOWN 与 UP 之间的按压时长（真人轻点典型 60..110ms）。 */
    private const val PRESS_MS = 85L

    /** DOWN 与 MOVE 之间的间隔。 */
    private const val MOVE_MS = 24L

    @Volatile
    private var lastTapAtMs = 0L

    /** 视口命中盒判定：目标须落在 WebView 设备像素范围内。 */
    internal fun isHittable(x: Float, y: Float, viewportWidthPx: Float, viewportHeightPx: Float): Boolean =
        x >= 0f && y >= 0f && x <= viewportWidthPx && y <= viewportHeightPx &&
            viewportWidthPx > 0f && viewportHeightPx > 0f

    /**
     * CSS px → WebView 设备 px 的换算器。
     *
     * 单独抽出来是为了可单测：这套公式是全流程最容易出错的一环。
     *
     * @param viewWidthPx WebView 的 `width`（设备 px）
     * @param viewHeightPx WebView 的 `height`（设备 px）
     * @param visualViewportWidth 页面 `visualViewport.width`（CSS px）；<=0 时退化为 layout 宽
     * @param visualViewportHeight 页面 `visualViewport.height`（CSS px）；<=0 时退化为 layout 高
     * @param offsetLeft `visualViewport.offsetLeft`（CSS px）
     * @param offsetTop `visualViewport.offsetTop`（CSS px）
     */
    data class CoordinateMapping(
        val viewWidthPx: Float,
        val viewHeightPx: Float,
        val visualViewportWidth: Float,
        val visualViewportHeight: Float,
        val offsetLeft: Float = 0f,
        val offsetTop: Float = 0f
    ) {
        /** 横向：设备 px per 可见 CSS px。 */
        val scaleX: Float
            get() = when {
                visualViewportWidth > 0f && viewWidthPx > 0f -> viewWidthPx / visualViewportWidth
                else -> 1f
            }

        /** 纵向独立换算：横竖缩放不一致时（字体缩放）不能用同一个比例。 */
        val scaleY: Float
            get() = when {
                visualViewportHeight > 0f && viewHeightPx > 0f -> viewHeightPx / visualViewportHeight
                else -> scaleX
            }

        fun toDeviceX(cssX: Float): Float = (cssX - offsetLeft) * scaleX

        fun toDeviceY(cssY: Float): Float = (cssY - offsetTop) * scaleY

        /** 映射是否自洽（视口尺寸为 0 时不投递，避免点到左上角）。 */
        val isUsable: Boolean
            get() = viewWidthPx > 0f && viewHeightPx > 0f && visualViewportWidth > 0f && visualViewportHeight > 0f

        companion object {
            /** 用 WebView 与一次探测结果构造映射。 */
            fun of(webView: WebView, probe: ChallengeProbe): CoordinateMapping = CoordinateMapping(
                viewWidthPx = webView.width.toFloat(),
                viewHeightPx = webView.height.toFloat(),
                visualViewportWidth = probe.visualViewportWidth,
                visualViewportHeight = probe.visualViewportHeight,
                offsetLeft = probe.visualViewportOffsetLeft,
                offsetTop = probe.visualViewportOffsetTop
            )
        }
    }

    /**
     * 在 [webView] 的 (cssX, cssY) 处注入一次轻点。任意线程安全（内部跳主线程）。
     *
     * @param probe 最近一次探测结果（提供 visualViewport 参数）；缺省按 1:1 处理。
     * @return true = 已投递；false = 目标在视口外 / 节律闸门内 / WebView 不可用。
     */
    fun tapCss(webView: WebView, cssX: Float, cssY: Float, probe: ChallengeProbe): Boolean {
        val mapping = CoordinateMapping.of(webView, probe)
        if (!mapping.isUsable) {
            AppLog.debug(
                "CFTap",
                "tap skipped: unusable mapping (view=${webView.width}x${webView.height} " +
                    "vv=${probe.visualViewportWidth}x${probe.visualViewportHeight})"
            )
            return false
        }
        val px = mapping.toDeviceX(cssX)
        val py = mapping.toDeviceY(cssY)
        if (!isHittable(px, py, mapping.viewWidthPx, mapping.viewHeightPx)) {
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

        // 微抖方向按奇偶交替：同一坐标连打会落在同一像素，Turnstile 的 pointermove 采样会判定静止。
        val jitter = if (now % 2L == 0L) 1f else -1f

        fun deliver() {
            val t0 = SystemClock.uptimeMillis()
            val down = runCatching {
                webView.dispatchTouchEvent(event(t0, t0, MotionEvent.ACTION_DOWN, px, py))
            }.getOrDefault(false)
            val move = runCatching {
                webView.dispatchTouchEvent(
                    event(t0, t0 + MOVE_MS, MotionEvent.ACTION_MOVE, px + jitter, py + jitter)
                )
            }.getOrDefault(false)
            val up = runCatching {
                webView.dispatchTouchEvent(
                    event(t0, t0 + PRESS_MS, MotionEvent.ACTION_UP, px + jitter, py + jitter)
                )
            }.getOrDefault(false)
            AppLog.info(
                "CFTap",
                "touch tap css=(${cssX.toInt()},${cssY.toInt()}) px=(${px.toInt()},${py.toInt()}) " +
                    "scale=(${"%.3f".format(mapping.scaleX)},${"%.3f".format(mapping.scaleY)}) " +
                    "offset=(${mapping.offsetLeft.toInt()},${mapping.offsetTop.toInt()}) " +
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
        y: Float
    ): MotionEvent {
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            // ACTION_UP 的 pressure 必须归零，否则部分 renderer 判定"手指未抬起"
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
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
    }

    /** 仅供单测：复位节律闸门。 */
    internal fun resetForTest() {
        lastTapAtMs = 0L
    }
}
