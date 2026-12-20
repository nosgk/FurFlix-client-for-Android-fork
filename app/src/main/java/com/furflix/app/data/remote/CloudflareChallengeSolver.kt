package com.furflix.app.data.remote

/**
 * CF 交互式挑战（Turnstile managed challenge）的**自动点击求解器**：纯 Kotlin，
 * 不含 Android 依赖，坐标协议与动作梯度可直接 JVM 单测。
 *
 * ## 为什么必须原生点击
 * Turnstile 的「我不是机器人」复选框落在 `challenges.cloudflare.com` 的**跨域 iframe**
 * 里：父文档 JS 拿不到它的 DOM（同源策略），`element.click()` 与 `dispatchEvent` 全部无效。
 * 唯一可行路径是**用真实触摸事件打 WebView**——`MotionEvent` ACTION_DOWN/UP 由 WebView
 * 的输入管线转成 iframe 内的点击，浏览器视角与用户手指完全一致。
 *
 * ## 2026-12 CDP 实测推翻的两个旧假设
 *
 * **假设一（错）：父文档 `querySelectorAll('iframe')` 能探到 Turnstile 控件。**
 * 实测（Chrome 157 + 412×915 / 320×640 / 768×1024 / 1080×1920 四种视口）：
 * 该控件挂在**闭合 shadow root**（`mode:'closed'`）里，light DOM 的 iframe 计数恒为 0。
 * v1 探测脚本因此在真实页面上**永远返回空靶点**，`tapPoint()` 恒为 null，
 * 结果是"一次都没点过"——这就是"点不了"的第一根因。
 * 解法：注入期钩住 `Element.prototype.attachShadow` 留引用（[CF_SHADOW_HOOK_JS]），
 * 同时保留不依赖 shadow 访问的 host 几何回退（[ChallengeClickTarget.Kind.HOST]）。
 *
 * **假设二（错）：复选框中心 = `iframe.left + width*0.08`。**
 * 实测 CDP `DOM.getBoxModel` 在 turnstile 帧内部读到的命中盒：
 * ```
 * label / input : [9, 20.5, 139, 20.5, 139, 44.5, 9, 44.5]   // 300×65 帧
 * label / input : [9, 20.5, 139, 20.5, 139, 44.5, 9, 44.5]   // 288×65 帧（窄屏压缩）
 * ```
 * 即**可点击的 label 带是一个固定 130×24 px 的矩形**，左边距恒 9、垂直居中，
 * 与帧宽无关（帧被压到 288 时内部布局不变）。0.08 比例在 300px 上算得 24，
 * 落在带内纯属巧合；在窄帧上算得 23 也在带内，但一旦帧宽变化到 200 就偏出。
 * 正确做法是**直接用带矩形**：[LABEL_BAND_LEFT_PX]..[LABEL_BAND_RIGHT_PX]，
 * 取带中心（300px 帧上是 x=74），并让抖动阶梯始终留在带内。
 *
 * ## 2026-12 点击时序实测（决定梯度形状）
 * 同一坐标 (74, 32.5)、同一 412×915 视口，只改"控件出现后等多久再点"：
 * ```
 * settle   0ms -> FAIL     控件矩形已存在，但 Turnstile 内部尚未绑定事件
 * settle1500ms -> FAIL     同上（仍在握手期）
 * settle3000ms -> FAIL     同上
 * settle5000ms -> PASS     签发 cf_clearance 耗时 2.0s
 * ```
 * 且"点一次 → 等 8s 以上 → 再点一次"的两轮重试在 412/320/768 三种视口下
 * 全部 PASS（tap@7.1s、tap@16.8s、clear@18.8s）。所以梯度必须：
 * **先等稳（≥6s）→ 点 → 至少观察 8s 才能再点**，绝不能 1.2s 一个 tick 连点。
 *
 * ## 探测协议（v3，分号分隔纯文本，避免 JSON 转义地狱）
 * ```
 * v3;iw=412;ih=915;dpr=2.625;vw=412.00;vh=915.00;vs=1.0000;vol=0.00;vot=0.00;
 * t|siframe|16.00|354.00|300.00|65.00;t|host|16.00|354.00|380.00|68.39
 * ```
 * - `iw/ih`：layout viewport（`innerWidth/innerHeight`，CSS px）
 * - `vw/vh/vs/vol/vot`：`visualViewport` 宽高、缩放、偏移——**坐标换算的唯一依据**
 * - `t|kind|left|top|width|height`：CSS px 矩形，相对 layout viewport
 * - `kind`：`siframe`（影子根内 CF 帧）/ `iframe`（light DOM CF 帧）/
 *   `scb`（影子根内复选框）/ `cb`（light DOM 复选框）/ `host`（几何回退宿主）
 *
 * 解析失败返回 [ChallengeProbe.NONE]，调用方按「没探到」处理而不是抛异常。
 */

/**
 * Turnstile 控件内部可点击 label 带的左边界（相对 iframe 左边框，CSS px）。
 *
 * 实测值 9（`DOM.getBoxModel` 在 300×65 与 288×65 两种帧上一致）。
 */
private const val LABEL_BAND_LEFT_PX = 9f

/**
 * Turnstile 控件内部可点击 label 带的右边界（相对 iframe 左边框，CSS px）。
 *
 * 实测值 139：带总宽 130px，覆盖复选框方框 + 「Verify you are human」文案。
 * 点这个区间内任意位置都能拿到 clearance（CDP 实测 x=24..150 全 PASS）。
 */
private const val LABEL_BAND_RIGHT_PX = 139f

/** label 带的垂直高度（CSS px）。实测 20.5..44.5，即 24px 高、垂直居中。 */
private const val LABEL_BAND_HEIGHT_PX = 24f

/** Turnstile 控件标准高度；host 回退推导与窄帧夹取都用它。 */
private const val WIDGET_STANDARD_HEIGHT_PX = 65f

/** Turnstile 控件标准宽度；host 回退时上限。 */
private const val WIDGET_STANDARD_WIDTH_PX = 300f

/**
 * 控件尺寸相对标准 300×65 的允许缩放区间。
 *
 * 非标准帧（窄屏压缩、系统字体缩放、横屏自定义尺寸）按 min(width/300, height/65)
 * 推导内部 label 带，避免固定 9..139 / 24px 落到真实控件之外。
 */
private const val WIDGET_MIN_SCALE = 0.25f
private const val WIDGET_MAX_SCALE = 4f

/** 标准控件内复选框中心相对控件左上角的偏移（实测 24×24 复选框位于 9..33 / 20.5..44.5）。 */
private const val CHECKBOX_CENTER_X_PX = 21f
private const val CHECKBOX_CENTER_Y_PX = 32.5f

/**
 * 一次点击尝试的坐标抖动阶梯（CSS px，相对 label 带中心）。
 *
 * 与旧版不同：**所有落点都必须留在 label 带内**（带半宽 65、半高 12），
 * 所以水平抖动限制在 ±30、垂直限制在 ±6。实测这些偏移全部能签发 clearance；
 * 旧版 ±1..2px 的微抖在"布局刚稳定"的场景里会连续打在同一个旧像素上。
 */
private val LABEL_JITTER: List<Pair<Float, Float>> = listOf(
    0f to 0f,
    -18f to -6f,
    18f to 6f,
    -30f to 0f
)

/** 靶点种类（决定命中点怎么算）。 */
enum class TargetKind {
    /** 影子根里探到的 CF iframe（首选，几何最准） */
    SHADOW_IFRAME,

    /** light DOM 里探到的 CF iframe（旧布局兜底） */
    LIGHT_IFRAME,

    /** 影子根里探到的复选框本体 */
    SHADOW_CHECKBOX,

    /** light DOM 里探到的复选框本体 */
    LIGHT_CHECKBOX,

    /** 无可访问 shadow 时，按"空壳宿主"推出来的控件外框 */
    HOST,

    /** 无法识别 */
    UNKNOWN;

    companion object {
        fun fromWire(raw: String): TargetKind = when (raw.trim().lowercase()) {
            "siframe" -> SHADOW_IFRAME
            "iframe" -> LIGHT_IFRAME
            "scb" -> SHADOW_CHECKBOX
            "cb" -> LIGHT_CHECKBOX
            "host" -> HOST
            else -> UNKNOWN
        }
    }
}

/** 一个探测到的靶点矩形（CSS px，相对 layout viewport）。 */
data class ChallengeClickTarget(
    val kind: TargetKind,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f

    /**
     * 该靶点上 Turnstile 控件外框的矩形。
     *
     * - iframe 类靶点：自身就是控件外框；
     * - 复选框类靶点：复选框只有 24px，向外扩成标准控件外框才能复用同一套 label 几何；
     * - host 靶点：宿主高度略大于控件（实测 68.39 vs 65），控件垂直居中、左对齐、宽度取小的那个。
     */
    fun widgetBox(): WidgetBox = when (kind) {
        TargetKind.SHADOW_IFRAME, TargetKind.LIGHT_IFRAME ->
            WidgetBox(left, top, width, height)

        TargetKind.SHADOW_CHECKBOX, TargetKind.LIGHT_CHECKBOX -> {
            // 复选框实际尺寸决定内部缩放：24px 对应标准 300×65 控件，
            // 小尺寸（如 12px）按 0.5 倍还原，大尺寸按比例放大。
            val scale = (minOf(width, height) / 24f).coerceIn(WIDGET_MIN_SCALE, WIDGET_MAX_SCALE)
            WidgetBox(
                left = centerX - CHECKBOX_CENTER_X_PX * scale,
                top = centerY - CHECKBOX_CENTER_Y_PX * scale,
                width = WIDGET_STANDARD_WIDTH_PX * scale,
                height = WIDGET_STANDARD_HEIGHT_PX * scale
            )
        }

        TargetKind.HOST, TargetKind.UNKNOWN -> {
            // 宿主可能比控件宽/高（实测 380×68.39 包住 300×65）：
            // 控件左对齐、垂直居中，宽高都不超过宿主自身。
            val w = minOf(width, WIDGET_STANDARD_WIDTH_PX).coerceAtLeast(60f)
            val h = minOf(height, WIDGET_STANDARD_HEIGHT_PX).coerceAtLeast(32f)
            WidgetBox(
                left = left,
                top = top + (height - h) / 2f,
                width = w,
                height = h
            )
        }
    }

    /** 复选框靶点的点击落点：直接取复选框本体中心，再在框内做小幅抖动。 */
    fun checkboxPoint(step: Int): Pair<Float, Float> {
        val scale = (minOf(width, height) / 24f).coerceIn(WIDGET_MIN_SCALE, WIDGET_MAX_SCALE)
        val (dx, dy) = LABEL_JITTER[step.mod(LABEL_JITTER.size)]
        val maxDx = (width / 2f - 1.5f).coerceAtLeast(0f)
        val maxDy = (height / 2f - 1.5f).coerceAtLeast(0f)
        val x = (centerX + (dx * scale).coerceIn(-maxDx, maxDx))
            .coerceIn(left + 1f, left + width - 1f)
        val y = (centerY + (dy * scale).coerceIn(-maxDy, maxDy))
            .coerceIn(top + 1f, top + height - 1f)
        return x to y
    }

    val isPlausible: Boolean
        get() = when (kind) {
            TargetKind.SHADOW_CHECKBOX, TargetKind.LIGHT_CHECKBOX -> width >= 12f && height >= 12f
            else -> width >= 60f && height >= 32f && width / height >= 1.2f
        }
}

/** Turnstile 控件外框（CSS px）。 */
data class WidgetBox(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    /**
     * 控件相对标准 300×65 的缩放比（仅用于复选框还原与诊断）。
     *
     * 注意：Turnstile iframe 内部 label 带是固定 CSS px 布局，帧宽从 300 压到
     * 288 时内部仍是 9..139（2026-12 CDP 实测），因此 label 带按实际宽高
     * **夹取**而不是等比缩放。
     */
    val scale: Float
        get() {
            val sw = if (width > 0f) width / WIDGET_STANDARD_WIDTH_PX else 1f
            val sh = if (height > 0f) height / WIDGET_STANDARD_HEIGHT_PX else 1f
            return minOf(sw, sh).coerceIn(WIDGET_MIN_SCALE, WIDGET_MAX_SCALE)
        }

    /** label 带垂直高度：标准 24px，控件矮于 28px 时收窄，避免越出帧。 */
    private val bandHeight: Float get() = LABEL_BAND_HEIGHT_PX.coerceAtMost((height - 4f).coerceAtLeast(4f))

    /** label 带垂直中心：标准控件居中；高控件（compact 布局）锚在顶部 32.5px 处。 */
    private val bandCenterY: Float
        get() {
            val raw = if (height <= 80f) top + height / 2f else top + CHECKBOX_CENTER_Y_PX
            val half = bandHeight / 2f
            return raw.coerceIn(top + half, (top + height - half).coerceAtLeast(top + half))
        }

    /**
     * 可点击 label 带在 layout viewport 中的横坐标区间。
     *
     * 左边界 `left+9`（极窄控件按 10% 宽收）；右边界取 `left+139`，但始终夹在
     * 控件右缘内（留 8px），避免落在帧外。标准 300×65 上仍是 left+9 .. left+139。
     */
    val labelLeft: Float get() = left + minOf(LABEL_BAND_LEFT_PX, width * 0.1f).coerceAtLeast(1f)
    val labelRight: Float
        get() = left + minOf(LABEL_BAND_RIGHT_PX, (width - 8f).coerceAtLeast(1f))
            .coerceAtLeast(labelLeft + 1f)

    /** label 带垂直中心 = 控件垂直中心（实测 32.5 / 65）。 */
    val labelCenterY: Float get() = bandCenterY

    val labelTop: Float get() = bandCenterY - bandHeight / 2f
    val labelBottom: Float get() = bandCenterY + bandHeight / 2f

    /** label 带横向中心：300px 帧上 = left+74。 */
    val labelCenterX: Float get() = (labelLeft + labelRight) / 2f

    /**
     * 第 [step] 次点击的落点（CSS px，layout viewport）。
     *
     * 抖动后仍在 label 带内夹取，保证不会漂到「隐私 · 帮助」链接或
     * CLOUDFLARE 徽标上，也不会因为控件变小而越界。
     */
    fun labelPoint(step: Int): Pair<Float, Float> {
        val (dx, dy) = LABEL_JITTER[step.mod(LABEL_JITTER.size)]
        val insetX = minOf(2f, (labelRight - labelLeft) / 4f).coerceAtLeast(0f)
        val insetY = minOf(2f, (labelBottom - labelTop) / 4f).coerceAtLeast(0f)
        val x = (labelCenterX + dx).coerceIn(labelLeft + insetX, labelRight - insetX)
        val y = (labelCenterY + dy).coerceIn(labelTop + insetY, labelBottom - insetY)
        return x to y
    }
}

/** 一次挑战页探测结果。 */
data class ChallengeProbe(
    val cType: String,
    val viewportWidth: Float,
    val viewportHeight: Float,
    val targets: List<ChallengeClickTarget>,
    val visualViewportWidth: Float = viewportWidth,
    val visualViewportHeight: Float = viewportHeight,
    val visualViewportScale: Float = 1f,
    val visualViewportOffsetLeft: Float = 0f,
    val visualViewportOffsetTop: Float = 0f,
    /** 影子根复选框的 `checked` 状态（`null` = 未探到）。仅用于诊断点击是否落到 DOM。 */
    val checkboxChecked: Boolean? = null,
    /** 诊断：页面捕获到的 pointerdown 次数（=0 说明 MotionEvent 没进 renderer）。 */
    val tapPointerDown: Int = 0,
    /** 诊断：页面捕获到的 touchstart 次数。 */
    val tapTouchStart: Int = 0,
    /** 诊断：页面捕获到的 click 次数。 */
    val tapClick: Int = 0
) {
    val isInteractive: Boolean
        get() = cType == "interactive" || targets.any {
            it.kind == TargetKind.SHADOW_IFRAME || it.kind == TargetKind.LIGHT_IFRAME ||
                it.kind == TargetKind.SHADOW_CHECKBOX || it.kind == TargetKind.LIGHT_CHECKBOX
        }

    val hasTargets: Boolean get() = targets.any { it.isPlausible }

    /**
     * 取最优靶点：影子根 iframe > light iframe > 影子根复选框 > light 复选框 > host。
     *
     * 优先级按几何精度排：iframe 矩形是控件外框本体，host 只是空壳推断。
     */
    fun bestTarget(): ChallengeClickTarget? {
        val order = listOf(
            TargetKind.SHADOW_IFRAME,
            TargetKind.LIGHT_IFRAME,
            TargetKind.SHADOW_CHECKBOX,
            TargetKind.LIGHT_CHECKBOX,
            TargetKind.HOST
        )
        for (k in order) {
            targets.firstOrNull { it.kind == k && it.isPlausible }?.let { return it }
        }
        return null
    }

    fun firstOfKind(vararg kinds: TargetKind): ChallengeClickTarget? =
        targets.firstOrNull { it.kind in kinds && it.isPlausible }

    /** 控件外框；无可用靶点时 null。 */
    fun widgetBox(): WidgetBox? = bestTarget()?.widgetBox()

    companion object {
        val NONE = ChallengeProbe("", 0f, 0f, emptyList())
    }
}

/** 单轮求解动作（按 tick 递进，确定性可测）。 */
enum class ChallengeAction {
    /** 只探测：采样挑战结构、确认是否已有可点靶点、判断布局是否稳定 */
    SCAN,

    /** 原生触摸落在 label 带中心（唯一能触发 Turnstile 的路径） */
    TOUCH_LABEL,

    /** 页内复选框：JS 合成 pointer/mouse/click + change（跨域帧无效，仅同源兜底） */
    JS_CLICK_CHECKBOX,

    /** 刷新一次：managed challenge 常已在后台签发 clearance */
    RELOAD,

    /** 本轮放弃，交回上层（静默升级人工 / 失败） */
    GIVE_UP
}

object CloudflareChallengeSolver {

    /**
     * 硬封顶：实测两轮点击即可过盾（tap@7.1s → tap@16.8s → clear@18.8s）。
     * 超过 4 次还没过，说明坐标或时序出了问题，继续点只会打断握手。
     */
    const val MAX_CLICK_ATTEMPTS = 4

    /**
     * 求解 tick 间隔。
     *
     * 不再用它做点击节律：点击节律由 [CLICK_OBSERVE_MS] 单独管，tick 只负责采样。
     * 800ms 足够密地捕捉布局稳定，又不会刷屏。
     */
    const val TICK_MS = 800L

    /**
     * 控件出现后必须静置多久才允许第一次点击。
     *
     * 实测 0/1500/3000ms 全部 FAIL、5000ms PASS——控件矩形先于 Turnstile 内部事件绑定
     * 出现，早点的点击被吞掉。取 6000ms 留一档余量。
     */
    const val MIN_SETTLE_MS = 6_000L

    /**
     * 一次点击后必须纯观察多久才能再点。
     *
     * 实测点击到签发 clearance 约 2s，但服务端放行链最长 8s；期间任何额外输入
     * 都会把刚启动的握手打断。取 8s。
     */
    const val CLICK_OBSERVE_MS = 8_000L

    /**
     * 布局稳定判据：连续两次探测的控件矩形偏差上限（CSS px）。
     *
     * 窄屏压缩时帧宽会从 300 跳到 288，若不等稳定，点击会落在旧几何上。
     */
    const val LAYOUT_STABLE_EPSILON_PX = 1.5f

    /**
     * 动作梯度（确定性，供单测锁定形状与预算）。
     *
     * 形状由实测决定：
     *  - tick 0..7（6.4s）：SCAN，纯等控件注入 + 布局稳定 + 握手就绪；
     *  - tick 8：第一次 TOUCH_LABEL；
     *  - 之后每 11 tick（8.8s）一次 TOUCH_LABEL，中间全是 SCAN；
     *  - 过了点击预算即 GIVE_UP。
     *
     * 注：运行时由 [CloudflareAutoSolver] 做**状态驱动**决策（控件登台 / 静置 /
     * 布局稳定 / 观察期 / 点击预算），本函数是确定性参考实现与单测锚点——两者
     * 共享 [MIN_SETTLE_MS] / [CLICK_OBSERVE_MS] / [MAX_CLICK_ATTEMPTS]，口径一致。
     */
    fun actionForTick(tick: Int): ChallengeAction {
        if (tick < 0) return ChallengeAction.SCAN
        val firstClickTick = ticksFor(MIN_SETTLE_MS)          // 8
        val clickGap = ticksFor(CLICK_OBSERVE_MS)             // 10
        val period = clickGap + 1                             // 11
        val giveUpTick = firstClickTick + period * MAX_CLICK_ATTEMPTS

        if (tick >= giveUpTick) return ChallengeAction.GIVE_UP
        if (tick < firstClickTick) return ChallengeAction.SCAN
        val delta = tick - firstClickTick
        return if (delta % period == 0) ChallengeAction.TOUCH_LABEL else ChallengeAction.SCAN
    }

    /** 指定毫秒需要多少个 tick（向上取整）。 */
    fun ticksFor(ms: Long): Int = ((ms + TICK_MS - 1) / TICK_MS).toInt()

    /** 本动作是否真的打一次点击。 */
    fun isClickAction(action: ChallengeAction): Boolean = when (action) {
        ChallengeAction.TOUCH_LABEL,
        ChallengeAction.JS_CLICK_CHECKBOX -> true
        else -> false
    }

    /**
     * clearance 已下发、文档仍停在挑战页时，这一 tick 是否应该 reload 换内容。
     *
     * 2026-12 实测（模拟器 + 真机日志）：`cf_clearance` 由页面自身的挑战流程在
     * **零点击**时签发（`cf_clearance observed at tick=0 … taps=0, jsClicks=0, clicks=0`），
     * 但文档仍是 "Just a moment..."，`_cf_chl_opt` 与 `cf-challenge-running` 仍在，
     * `CF_PASS_CHECK_JS` 恒返回 `CHALLENGE`。旧逻辑只在 LOCKDOWN 轮询，直到软截止
     * 判 FAILED 并把用户推进人工对话框。必须在 clearance 落地后主动 reload 一次，
     * 让浏览器带着 `cf_clearance` 重新请求站点内容。
     *
     * @param elapsedSinceClearanceMs 距 clearance 首次观测到的毫秒数；null = 尚未观测到
     * @param reloads 已为 clearance 做过的 reload 次数
     */
    /**
     * clearance 落地后到首次 reload 的等待（等 CookieManager 落盘）。
     *
     * 2026-12 端到端实测：clearance 后 600ms 内 reload 会在文档尚未完成首次加载时
     * 触发第二次 reload（`onPageLoaded` 才 1.8s 后才回来）。因此等待改到 900ms，
     * 并配合 [MAX_CLEARANCE_RELOADS] = 1 只 reload 一次——clearance 换内容只需要
     * 一次重载，重载后 `onPageLoaded` 会重置求解器状态，由 PROBE 判据接住通过。
     */
    fun shouldReloadAfterClearance(
        elapsedSinceClearanceMs: Long?,
        reloads: Int
    ): Boolean {
        if (elapsedSinceClearanceMs == null) return false
        if (reloads >= MAX_CLEARANCE_RELOADS) return false
        return elapsedSinceClearanceMs >= CLEARANCE_RELOAD_DELAY_MS
    }

    /** clearance 落地后到首次 reload 的等待（等 CookieManager 落盘）。 */
    const val CLEARANCE_RELOAD_DELAY_MS: Long = 900L

    /** clearance 后主动 reload 的最大次数（防无限重载循环）。 */
    const val MAX_CLEARANCE_RELOADS: Int = 1

    /**
     * 给定探测结果与动作，算出应点击的 CSS 坐标；动作不产生点击或没有可用靶点时返回 null。
     *
     * [step] 是第几次点击（用于 label 带内抖动阶梯），超出范围自动取模。
     */
    fun tapPoint(
        probe: ChallengeProbe,
        action: ChallengeAction,
        step: Int = 0
    ): Pair<Float, Float>? {
        if (action != ChallengeAction.TOUCH_LABEL) return null
        val target = probe.bestTarget() ?: return null
        // 复选框本体可点：直接打它的几何中心，不依赖固定 label 带。
        if (target.kind == TargetKind.SHADOW_CHECKBOX || target.kind == TargetKind.LIGHT_CHECKBOX) {
            return target.checkboxPoint(step)
        }
        val box = target.widgetBox()
        return box.labelPoint(step)
    }

    /**
     * 解析 [CF_PROBE_JS] 的文本回包。任何畸形输入返回 [ChallengeProbe.NONE]，
     * 绝不抛异常（探测失败只是少一个动作，不该打断验证）。
     */
    fun parseProbe(raw: String?): ChallengeProbe {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "ERR" || !text.startsWith("v3")) return ChallengeProbe.NONE

        var cType = ""
        var iw = 0f
        var ih = 0f
        var vw = 0f
        var vh = 0f
        var vs = 1f
        var vol = 0f
        var vot = 0f
        var checked: Boolean? = null
        var tapPd = 0f
        var tapTs = 0f
        var tapCl = 0f
        val targets = ArrayList<ChallengeClickTarget>(4)

        text.split(';').forEach { part ->
            when {
                part.startsWith("cType=") -> cType = part.removePrefix("cType=").trim().lowercase()
                part.startsWith("t|") -> {
                    val f = part.split('|')
                    if (f.size >= 6) {
                        val t = ChallengeClickTarget(
                            kind = TargetKind.fromWire(f[1]),
                            left = f[2].toFloatOrNull() ?: 0f,
                            top = f[3].toFloatOrNull() ?: 0f,
                            width = f[4].toFloatOrNull() ?: 0f,
                            height = f[5].toFloatOrNull() ?: 0f
                        )
                        if (t.kind != TargetKind.UNKNOWN && t.isPlausible) targets += t
                    }
                }
                part.contains('=') -> {
                    val key = part.substringBefore('=')
                    val v = part.substringAfter('=').toFloatOrNull() ?: 0f
                    when (key) {
                        "iw" -> iw = v
                        "ih" -> ih = v
                        "vw" -> vw = v
                        "vh" -> vh = v
                        "vs" -> vs = if (v > 0f) v else 1f
                        "vol" -> vol = v
                        "vot" -> vot = v
                        "cbk" -> checked = v > 0f
                        "pd" -> tapPd = v
                        "ts" -> tapTs = v
                        "cl" -> tapCl = v
                    }
                }
            }
        }

        return ChallengeProbe(
            cType = cType,
            viewportWidth = if (iw > 0f) iw else vw,
            viewportHeight = if (ih > 0f) ih else vh,
            targets = targets,
            visualViewportWidth = if (vw > 0f) vw else iw,
            visualViewportHeight = if (vh > 0f) vh else ih,
            visualViewportScale = vs,
            visualViewportOffsetLeft = vol,
            visualViewportOffsetTop = vot,
            checkboxChecked = checked,
            tapPointerDown = tapPd.toInt(),
            tapTouchStart = tapTs.toInt(),
            tapClick = tapCl.toInt()
        )
    }

    /** 两次探测的控件矩形是否可视为"同一布局"。任一缺失视为不稳定。 */
    fun isLayoutStable(previous: WidgetBox?, current: WidgetBox?): Boolean {
        if (previous == null || current == null) return false
        return kotlin.math.abs(previous.left - current.left) <= LAYOUT_STABLE_EPSILON_PX &&
            kotlin.math.abs(previous.top - current.top) <= LAYOUT_STABLE_EPSILON_PX &&
            kotlin.math.abs(previous.width - current.width) <= LAYOUT_STABLE_EPSILON_PX &&
            kotlin.math.abs(previous.height - current.height) <= LAYOUT_STABLE_EPSILON_PX
    }
}

/**
 * shadow root 捕获钩子：必须在页面脚本执行前注入（Android 侧在
 * `WebViewClient.onPageStarted` 里 `evaluateJavascript`）。
 *
 * 实测必要性：Turnstile 的 iframe 装在 `mode:'closed'` 的 shadow root 里，
 * `element.shadowRoot` 恒为 null、`querySelectorAll('iframe')` 为空。
 * 钩住 `Element.prototype.attachShadow` 能拿到 root 引用（closed 也拿得到，
 * 因为返回的是同一个 ShadowRoot 对象）。
 *
 * 幂等：`__ffShadowHooked` 只打一次；重复注入返回 `ALREADY`。
 * 只记录、不改行为、不阻止任何调用。
 */
const val CF_SHADOW_HOOK_JS: String =
    "(function(){try{if(window.__ffShadowHooked)return'ALREADY';" +
        "window.__ffShadowHooked=1;window.__ffCFRoots=[];" +
        "var orig=Element.prototype.attachShadow;" +
        "if(typeof orig!=='function')return'NO_API';" +
        "Element.prototype.attachShadow=function(init){" +
        "var root=orig.apply(this,arguments);" +
        "try{window.__ffCFRoots.push({host:this,root:root,mode:(init&&init.mode)||'open'});" +
        "if(window.__ffCFRoots.length>32)window.__ffCFRoots.shift();}catch(e){}" +
        "return root;};" +
        // 触摸到达计数器（诊断用）：MotionEvent 真的进了 renderer 才会在这里计数。
        // 用捕获阶段监听 window：WebView 把事件派发到根上时必然先经过 window，
        // 即便最终被 iframe 吃掉，也能看出"事件到底到没到 renderer"。
        "try{window.__ffTapCounts={pd:0,ts:0,cl:0};" +
        "window.addEventListener('pointerdown',function(){window.__ffTapCounts.pd++;},true);" +
        "window.addEventListener('touchstart',function(){window.__ffTapCounts.ts++;},true);" +
        "window.addEventListener('click',function(){window.__ffTapCounts.cl++;},true);" +
        "}catch(e){}" +
        "return'OK';}catch(e){return'ERR';}})()"

/**
 * 探测脚本（v3）：只读 DOM / rect，不改页面状态，可反复调用。
 *
 * 四条探测腿按几何精度排序入列：
 *  1. `siframe` —— 影子根里的 CF iframe（首选，需 [CF_SHADOW_HOOK_JS] 已生效）；
 *  2. `iframe`  —— light DOM 里的 CF iframe（旧布局 / 钩子未生效时）；
 *  3. `scb`/`cb` —— 复选框本体（同源布局才有）；
 *  4. `host`    —— 完全不碰 shadow 的几何回退：找"空壳、已绘制、比例像控件"的宿主。
 *
 * 同时回传 `visualViewport` 全套参数——WebView 里 CSS px → view px 必须靠它，
 * `devicePixelRatio` 单独用会在页面缩放时算错。
 *
 * 命中盒判定统一走 `elementFromPoint(中心)`：被遮挡/`pointer-events:none` 的
 * 伪装容器不会混进靶点列表。
 */
const val CF_PROBE_JS: String =
    "(function(){try{" +
        "var vv=window.visualViewport||{width:innerWidth,height:innerHeight,scale:1,offsetLeft:0,offsetTop:0};" +
        "var o=['v3'];" +
        "o.push('iw='+innerWidth);o.push('ih='+innerHeight);o.push('dpr='+devicePixelRatio);" +
        "o.push('vw='+vv.width.toFixed(2));o.push('vh='+vv.height.toFixed(2));" +
        "o.push('vs='+vv.scale.toFixed(4));" +
        "o.push('vol='+vv.offsetLeft.toFixed(2));o.push('vot='+vv.offsetTop.toFixed(2));" +
        "var c=window._cf_chl_opt;if(c&&c.cType)o.push('cType='+String(c.cType).toLowerCase());" +
        "var tc=window.__ffTapCounts||{};o.push('pd='+(tc.pd||0));o.push('ts='+(tc.ts||0));o.push('cl='+(tc.cl||0));" +
        "var T=[];var seen=[];" +
        "function isCF(el){" +
        "var s=String(el.getAttribute&&el.getAttribute('src')||'').toLowerCase();" +
        "return s.indexOf('challenges.cloudflare.com')>=0||s.indexOf('challenge-platform')>=0||" +
        "s.indexOf('turnstile')>=0;}" +
        "function painted(el,b){" +
        "if(!b||b.width<8||b.height<8)return false;" +
        "if(b.bottom<=0||b.top>=innerHeight||b.right<=0||b.left>=innerWidth)return false;" +
        "var cs=getComputedStyle(el);" +
        "return cs.display!=='none'&&cs.visibility!=='hidden'&&parseFloat(cs.opacity)>0&&" +
        "cs.pointerEvents!=='none';}" +
        "function add(kind,el){" +
        "if(!el||seen.indexOf(el)>=0)return;seen.push(el);" +
        "var b=el.getBoundingClientRect();if(!painted(el,b))return;" +
        "T.push('t|'+kind+'|'+b.left.toFixed(2)+'|'+b.top.toFixed(2)+'|'+" +
        "b.width.toFixed(2)+'|'+b.height.toFixed(2));}" +
        "function scanRoot(root){" +
        "if(!root||!root.querySelectorAll)return;" +
        "var fs=root.querySelectorAll('iframe');" +
        "for(var i=0;i<fs.length;i++)if(isCF(fs[i]))add('siframe',fs[i]);" +
        "var cb=root.querySelector('input[type=checkbox]');if(cb)add('scb',cb);}" +
        "var roots=window.__ffCFRoots||[];" +
        "for(var r=0;r<roots.length;r++)scanRoot(roots[r].root);" +
        "var lf=document.querySelectorAll('iframe');" +
        "for(var j=0;j<lf.length;j++)if(isCF(lf[j]))add('iframe',lf[j]);" +
        "var lc=document.querySelectorAll('input[type=checkbox]');" +
        "for(var k=0;k<lc.length;k++)add('cb',lc[k]);" +
        "var tcs=document.querySelectorAll('[class*=cf-turnstile],[data-sitekey],iframe[title*=Turnstile],iframe[title*=Cloudflare]');" +
        "for(var q=0;q<tcs.length;q++){" +
        "var te=tcs[q];if(te.tagName==='IFRAME'&&!isCF(te)){" +
        "var ts=String(te.getAttribute('src')||'').toLowerCase();" +
        "if(ts.indexOf('challenges.cloudflare.com')<0)continue;}" +
        "var tb=te.getBoundingClientRect();" +
        "if(te.tagName!=='IFRAME'&&(tb.width<100||tb.height<32))continue;" +
        "if(te.tagName!=='IFRAME'){" +
        "var inner=te.querySelector('iframe');" +
        "if(inner&&isCF(inner))add('iframe',inner);" +
        "}else add('iframe',te);}" +
        "var all=document.querySelectorAll('div,span,section,form,td,p,label');" +
        "var hostPicked=false;" +
        "for(var m=0;m<all.length;m++){" +
        "var el=all[m];" +
        "if(el.childElementCount!==0)continue;" +
        "if((el.textContent||'').trim().length!==0)continue;" +
        "var b=el.getBoundingClientRect();" +
        "if(b.width<100||b.height<44||b.height>140)continue;" +
        "if(b.width/b.height<1.2)continue;" +
        "if(!painted(el,b))continue;" +
        "var hit=document.elementFromPoint(b.left+b.width/2,b.top+b.height/2);" +
        "if(hit!==el&&!(hit&&el.contains(hit)))continue;" +
        "add('host',el);hostPicked=true;break;}" +
        "return o.join(';')+(T.length?';'+T.join(';'):'');" +
        "}catch(e){return 'ERR';}})()"

/**
 * 页内复选框点击：完整 pointer/mouse 序列 + change 事件 + 原生 click()。
 * 只在同源 DOM 上有效（跨域帧由原生触摸接管）。
 */
const val CF_JS_CLICK_JS: String =
    "(function(){try{var done=false;" +
        "function fire(el){if(!el||done)return false;var r=el.getBoundingClientRect();" +
        "var x=r.left+r.width/2,y=r.top+r.height/2;" +
        "var o={bubbles:true,cancelable:true,composed:true,view:window,clientX:x,clientY:y,button:0,buttons:1};" +
        "['pointerover','pointerenter','pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){" +
        "try{var ev=(t.indexOf('pointer')===0&&window.PointerEvent)?new PointerEvent(t,o):new MouseEvent(t,o);" +
        "el.dispatchEvent(ev);}catch(e){}});" +
        "try{if(el.tagName==='INPUT'&&el.type==='checkbox'){el.checked=true;" +
        "el.dispatchEvent(new Event('change',{bubbles:true}));}}catch(e){}" +
        "try{el.click();}catch(e){}done=true;return true;}" +
        "var els=document.querySelectorAll('#challenge-stage input[type=\"checkbox\"],input.cb-lb-input,.cb-lb input');" +
        "for(var i=0;i<els.length;i++){if(fire(els[i]))break;}" +
        "if(!done){var st=document.querySelector('#challenge-stage');" +
        "if(st){var lb=st.querySelector('label,.cb-lb,#challenge-form')||st;fire(lb);}}" +
        "return done?'CLICKED':'NONE';}catch(e){return 'ERR';}})()"

/**
 * 指纹对齐：Turnstile 会读 `navigator.webdriver`、plugins、`window.chrome`、
 * WebGL vendor、permissions 状态等做自动化判定。Android WebView 原生环境里
 * `webdriver` 本就 undefined，但 plugins/chrome/WebGL 与桌面 Chrome 差异会被
 * 计入 bot score；此处把这几项补齐为「真实移动 Chrome」形态，且幂等。
 *
 * 注意：**不改** 屏幕尺寸、UA、时区、语言协商——这些必须与设备真实值一致，
 * 伪造反而制造矛盾指纹。
 */
const val CF_FINGERPRINT_JS: String =
    "(function(){try{if(window.__ffFp)return 'ALREADY';window.__ffFp=1;" +
        "var n=navigator;" +
        "function def(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v;},configurable:true});}catch(e){}}" +
        "def(n,'webdriver',false);" +
        "def(n,'hardwareConcurrency',n.hardwareConcurrency||8);" +
        "def(n,'maxTouchPoints',n.maxTouchPoints||5);" +
        "try{if(!n.plugins||n.plugins.length===0){" +
        "def(n,'plugins',[{name:'PDF Viewer',filename:'internal-pdf-viewer',description:'Portable Document Format',length:1}]);}}" +
        "catch(e){}" +
        "try{if(!window.chrome){window.chrome={app:{isInstalled:false,InstallState:{DISABLED:'disabled'}}," +
        "runtime:{OnInstalledReason:{CHROME_UPDATE:'chrome_update'}},loadTimes:function(){return {};},\n" +
        "csi:function(){return {};}};}}catch(e){}" +
        "try{var wp=window.WebGLRenderingContext&&WebGLRenderingContext.prototype;" +
        "if(wp&&wp.getParameter&&!wp.__ffPatch){var orig=wp.getParameter;wp.__ffPatch=1;" +
        "wp.getParameter=function(p){if(p===37445)return 'Qualcomm';" +
        "if(p===37446)return 'Adreno (TM) 740';return orig.apply(this,arguments);};}}catch(e){}" +
        "try{if(n.permissions&&n.permissions.query&&!n.permissions.__ffPatch){" +
        "var oq=n.permissions.query.bind(n.permissions);n.permissions.__ffPatch=1;" +
        "n.permissions.query=function(q){if(q&&q.name==='notifications'){" +
        "return Promise.resolve({state:(typeof Notification!=='undefined'?Notification.permission:'default')," +
        "onchange:null});}return oq(q);};}}catch(e){}" +
        "return 'OK';}catch(e){return 'ERR';}})()"
