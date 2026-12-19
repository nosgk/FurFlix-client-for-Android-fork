package com.furflix.app.data.remote

/**
 * CF 交互式挑战（Turnstile managed challenge）的**自动点击求解器**：纯 Kotlin，
 * 不含 Android 依赖，坐标协议与动作梯度可直接 JVM 单测。
 *
 * ## 为什么必须原生点击
 * Turnstile 的「我不是机器人」复选框落在 `challenges.cloudflare.com` 的**跨域 iframe**
 * 里：父文档 JS 拿不到它的 DOM（同源策略），`element.click()` 与 `dispatchEvent`
 * 全部无效。唯一可行路径是**用真实触摸事件打 WebView**——`MotionEvent`
 * ACTION_DOWN/ACTION_UP 由 WebView 的输入管线转成 iframe 内的点击，浏览器视角
 * 与用户手指完全一致（带 `pressure`/`size`/`source=TOUCHSCREEN`）。
 *
 * 更进一步：该复选框在 Turnstile 帧的 **closed shadow root** 里，所以父文档
 * `querySelector('input[type=checkbox]')` 返回 0 并不代表没有复选框。"探不到靶点"
 * 时必须改走 iframe 外框 + 内缩量的坐标推算，而不是放弃点击。
 *
 * ## 2026-12 桌面 Edge 实测得到的硬结论（已写进实现）
 *  - 托管挑战下 `cType=managed`，首屏只有 CSS 转圈，复选框迟到 0.5~2 s 才注入；
 *  - 300×65 控件里复选框中心 = `iframe.left + 24`、`iframe.top + 32`（曾按 1/6
 *    估成 +36，实测偏右 12px 打在文案区）；
 *  - 点 iframe 正中（150,32）**永远无效**；
 *  - 一旦 `cf_clearance` 签发，继续点击或重载会把会话打回挑战页，只能零输入纯等；
 *  - 有效点击 1~3 次即可，全流程 16~21 s 落地（记录：2 次点击 / 20.8 s / 224 个作品链接）。
 *
 * 因此求解器分两条腿：
 *  - 页内 checkbox（非跨域，`#challenge-stage input[type=checkbox]`）→ JS 合成
 *    pointer/mouse 序列 + change 事件；
 *  - iframe 内的复选框 → 探测 iframe 外框 rect，按 Turnstile 实测内缩量
 *    （左 24 px、垂直居中）推算点击点，交给原生触摸注入。
 *
 * ## 探测协议（避免 JSON 转义地狱）
 * `CF_PROBE_JS` 返回分号分隔的纯文本：
 * ```
 * v1;cType=interactive;vw=412;vh=915;t|iframe|10|380|300|65;t|checkbox|...
 * ```
 * 字段：`t|kind|left|top|width|height`（CSS px，相对视口）。解析失败返回
 * [ChallengeProbe.NONE]，调用方按「没探到」处理而不是抛异常打断验证流程。
 */
/**
 * Turnstile 复选框相对 iframe 左边框的实测内缩量：
 *
 * - 桌面 1366×900 视口下托管挑战的控件是 300×65，复选框中心实测落在
 *   `left+24`（相对 iframe 外框 `(235,280)` → 绝对 `(259,312)`）；
 * - 比例 0.08 在 300px 时正好 24，窄控件按 14..30 夹取，避免压到
 *   「隐私 · 帮助」链接与 CLOUDFLARE 徽标。
 *
 * 曾经用 1/6（50 → 夹到 36）估算，真机与浏览器实测均证明偏右 12px，
 * 点击落在文案区而非复选框。
 */
private const val TURNSTILE_CHECKBOX_INSET_RATIO = 0.08f

/**
 * 一次点击尝试的坐标抖动阶梯（CSS px，相对复选框估算中心）。
 *
 * 实测 checkbox 由 Turnstile 迟到注入（本次 0~2 s），注入首帧的布局尚未稳定，
 * 同一坐标连打会重复打在旧位置上。阶梯按「中心 → 右上 1px → 左下 2px」递进，
 * 覆盖 ±2px 的渲染抖动，同时保持每次点击都是**确定性**的，便于单测锁定。
 */
private val TURNSTILE_JITTER: List<Pair<Int, Int>> = listOf(0 to 0, 1 to -1, -2 to 2)

data class ChallengeClickTarget(
    val kind: String,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
) {
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2

    /**
     * 该靶点上「我不是机器人」复选框的估计点。
     *
     * - 靶点本身就是复选框（同源 DOM 探到的 `input[type=checkbox]`）→ 取矩形正中；
     * - 靶点是 Turnstile iframe → 按实测内缩量 [TURNSTILE_CHECKBOX_INSET_RATIO]
     *   推左侧内边距，垂直居中（实测 65px 高时 `top+32` 正好命中框心）。
     */
    val checkboxX: Int
        get() = when {
            kind == "checkbox" -> centerX
            else -> left + (width * TURNSTILE_CHECKBOX_INSET_RATIO).toInt().coerceIn(14, 30)
        }
    val checkboxY: Int get() = when {
        kind == "checkbox" -> centerY
        else -> top + height / 2
    }

    /**
     * 第 [step] 次点击应为的坐标：在 [checkboxX] / [checkboxY] 上叠加
     * [TURNSTILE_JITTER] 阶梯，超出视口时回落到未抖动坐标（由调用方裁剪）。
     */
    fun checkboxPoint(step: Int): Pair<Float, Float> {
        val (dx, dy) = TURNSTILE_JITTER[step.mod(TURNSTILE_JITTER.size)]
        return (checkboxX + dx).toFloat() to (checkboxY + dy).toFloat()
    }

    val isPlausible: Boolean get() = width >= 12 && height >= 12
}

/** 一次挑战页探测结果。 */
data class ChallengeProbe(
    val cType: String,
    val viewportWidth: Int,
    val viewportHeight: Int,
    val targets: List<ChallengeClickTarget>
) {
    val isInteractive: Boolean
        get() = cType == "interactive" || targets.any { it.kind == "iframe" || it.kind == "checkbox" }

    val hasTargets: Boolean get() = targets.any { it.isPlausible }

    fun firstOfKind(vararg kinds: String): ChallengeClickTarget? =
        targets.firstOrNull { it.kind in kinds && it.isPlausible }

    companion object {
        val NONE = ChallengeProbe("", 0, 0, emptyList())
    }
}

/** 单轮求解动作（按 tick 递进，确定性可测）。 */
enum class ChallengeAction {
    /** 只探测：采样挑战结构、确认是否已有可点靶点 */
    SCAN,

    /** 页内复选框：JS 合成 pointer/mouse/click + change */
    JS_CLICK_CHECKBOX,

    /** iframe 复选框：原生触摸落在估算的复选框点位 */
    TOUCH_CHECKBOX,

    /** 兜底：原生触摸落在 iframe 正中（某些布局复选框居中） */
    TOUCH_IFRAME_CENTER,

    /** 刷新一次：managed challenge 常已在后台签发 clearance，重载即接住 */
    RELOAD,

    /** 本轮放弃，交回上层（静默升级人工 / 失败） */
    GIVE_UP
}

object CloudflareChallengeSolver {

    /** 硬封顶：实测过盾只需 1~3 次有效点击，超过这个数就是坐标没打中。 */
    const val MAX_CLICK_ATTEMPTS = 6

    /** 求解 tick 间隔：Turnstile 首次渲染通常 1..3 s 内完成，1.2 s 采样足够密而不刷屏。 */
    const val TICK_MS = 1_200L

    /**
     * 动作梯度（确定性，供单测锁定）。
     *
     * 2026-12 真机与桌面 Edge 实测重写（旧梯度基于错误假设）：
     *  - **首两轮必须纯等待**：托管挑战首屏只渲染 CSS 转圈，复选框是 Turnstile
     *    过 0.5~2 s 才注入的；此时点击全打在空容器上，实测 v1 的 7 次点击全部无效；
     *  - **只打复选框点，不打 iframe 正中**：300×65 控件正中是文案区，实测连点
     *    不仅无效，还会打断 Turnstile 已经开始的握手；
     *  - **JS_CLICK 只作为同源兜底**：跨域 iframe 里 JS 必然拿不到目标，成本低就隔
     *    几个 tick 试一次；
     *  - **RELOAD 一次，且仅在没拿到 clearance 时**（这一点由 [CloudflareAutoSolver]
     *    在动作执行前把关）：真实浏览器实测中，clearance 签发后重载会重新叮嗑挑战；
     *  - 之后在「点击 → 观察」之间交替，观察轮比点击轮多，给 CF 自己的服务端
     *    校验留时间（实测从点击到放行约 4~16 s）。
     */
    fun actionForTick(tick: Int): ChallengeAction = when {
        tick < 0 -> ChallengeAction.SCAN
        else -> when (tick) {
            0, 1, 2 -> ChallengeAction.SCAN
            3 -> ChallengeAction.TOUCH_CHECKBOX
            4 -> ChallengeAction.SCAN
            5 -> ChallengeAction.TOUCH_CHECKBOX
            6 -> ChallengeAction.JS_CLICK_CHECKBOX
            7 -> ChallengeAction.SCAN
            8 -> ChallengeAction.TOUCH_CHECKBOX
            9 -> ChallengeAction.RELOAD
            10 -> ChallengeAction.SCAN
            else -> when (tick % 5) {
                0, 2, 4 -> ChallengeAction.SCAN
                1 -> ChallengeAction.TOUCH_CHECKBOX
                else -> ChallengeAction.JS_CLICK_CHECKBOX
            }
        }
    }

    /**
     * 本动作是否真的打一次点击。
     *
     * 点击次数必须封顶：实测从点击到服务端放行需要 4~16 s，急着一秒一下只会把
     * 刚启动的握手反复打断（v7 就是在 clearance 已签发后继续点，被打回了挑战页）。
     */
    fun isClickAction(action: ChallengeAction): Boolean = when (action) {
        ChallengeAction.JS_CLICK_CHECKBOX,
        ChallengeAction.TOUCH_CHECKBOX,
        ChallengeAction.TOUCH_IFRAME_CENTER -> true
        else -> false
    }

    /**
     * 给定靶点与动作，算出应点击的 CSS 坐标；动作不产生点击时返回 null。
     *
     * [step] 是第几次点击（用于坐标抖动阶梯），超出范围会自动取模。
     */
    fun tapPoint(
        probe: ChallengeProbe,
        action: ChallengeAction,
        step: Int = 0
    ): Pair<Float, Float>? {
        if (!probe.hasTargets) return null
        return when (action) {
            ChallengeAction.TOUCH_CHECKBOX -> {
                val t = probe.firstOfKind("checkbox") ?: probe.firstOfKind("iframe")
                t?.checkboxPoint(step)
            }
            ChallengeAction.TOUCH_IFRAME_CENTER -> {
                val t = probe.firstOfKind("checkbox") ?: probe.firstOfKind("iframe")
                t?.let { it.centerX.toFloat() to it.centerY.toFloat() }
            }
            else -> null
        }
    }

    /**
     * 解析 [CF_PROBE_JS] 的文本回包。任何畸形输入返回 [ChallengeProbe.NONE]，
     * 绝不抛异常（探测失败只是少一个动作，不该打断验证）。
     */
    fun parseProbe(raw: String?): ChallengeProbe {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "ERR" || !text.startsWith("v1")) return ChallengeProbe.NONE
        var cType = ""
        var vw = 0
        var vh = 0
        val targets = ArrayList<ChallengeClickTarget>(4)
        text.split(';').forEach { part ->
            when {
                part.startsWith("cType=") -> cType = part.removePrefix("cType=").trim().lowercase()
                part.startsWith("vw=") -> vw = part.removePrefix("vw=").trim().toIntOrNull() ?: 0
                part.startsWith("vh=") -> vh = part.removePrefix("vh=").trim().toIntOrNull() ?: 0
                part.startsWith("t|") -> {
                    val f = part.split('|')
                    if (f.size >= 6) {
                        val t = ChallengeClickTarget(
                            kind = f[1].trim().lowercase(),
                            left = f[2].toIntOrNull() ?: 0,
                            top = f[3].toIntOrNull() ?: 0,
                            width = f[4].toIntOrNull() ?: 0,
                            height = f[5].toIntOrNull() ?: 0
                        )
                        if (t.kind.isNotEmpty() && t.isPlausible) targets += t
                    }
                }
            }
        }
        return ChallengeProbe(cType, vw, vh, targets)
    }
}

/**
 * 探测脚本：只读 DOM / rect，不改页面状态，可反复调用。
 * 命中项按优先级入列：页内 checkbox → Turnstile iframe → challenge-stage 容器。
 */
const val CF_PROBE_JS: String =
    "(function(){try{" +
        "var o=window._cf_chl_opt||null;" +
        "var c=o&&o.cType?String(o.cType).toLowerCase():'';" +
        "var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
        "var out=['v1','cType='+c,'vw='+vw,'vh='+vh];" +
        "function push(el,kind){if(!el)return;var r=el.getBoundingClientRect?el.getBoundingClientRect():null;" +
        "if(!r||r.width<8||r.height<8)return;if(r.bottom<-64||r.top>vh+64)return;" +
        "out.push('t|'+kind+'|'+Math.round(r.left)+'|'+Math.round(r.top)+'|'+" +
        "Math.round(r.width)+'|'+Math.round(r.height));}" +
        "var cbs=document.querySelectorAll('input[type=\"checkbox\"],input.cb-lb-input,.cb-lb input');" +
        "for(var i=0;i<cbs.length;i++)push(cbs[i],'checkbox');" +
        "var fr=document.querySelectorAll('iframe');" +
        "for(var j=0;j<fr.length;j++){var s=(fr[j].getAttribute('src')||'').toLowerCase();" +
        "if(s.indexOf('challenges.cloudflare.com')>=0||s.indexOf('challenge-platform')>=0||" +
        "s.indexOf('turnstile')>=0)push(fr[j],'iframe');}" +
        "var st=document.querySelector('#challenge-stage');if(st)push(st,'stage');" +
        "return out.join(';');}catch(e){return 'ERR';}})()"

/**
 * 页内复选框点击：完整 pointer/mouse 序列 + change 事件 + 原生 click()。
 * 只在同源 DOM 上有效（iframe 内由原生触摸接管）。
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
 * 计入 bot score；此处把这几项补齐为「真实移动 Chrome」形态，且幂等
 * （`__ffFp` 只打一次，重复注入不改值）。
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
        "runtime:{OnInstalledReason:{CHROME_UPDATE:'chrome_update'}},loadTimes:function(){return {};}," +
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
