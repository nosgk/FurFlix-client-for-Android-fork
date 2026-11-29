package com.furflix.app.data.remote

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CF 挑战页「自动点击」的探测协议（纯 Kotlin，无 Android 依赖，可直接 JVM 单测）。
 *
 * 背景：Turnstile 复选框位于 `challenges.cloudflare.com` 的**跨域 iframe** 里，
 * 页面 JS 拿不到其 DOM（closed shadow root / 跨域边界），所以只能像真人一样
 * 在控件坐标上派发**真实触摸**——由浏览器命中测试穿透到 iframe 内部。
 * 本文件负责第一阶段：在页面内定位可点击控件矩形，并换算成 WebView 视图像素
 * 坐标；派发动作在 [CloudflareClicker]（Android 侧）。
 *
 * 借鉴 gamemale `_try_click_turnstile` / `_wait_cloudflare_pass`：
 *  - 只在**挑战页**上点（`_cf_chl_opt` / `challenge-stage` / 多语言挑战标题），
 *    正常页面绝不触碰——避免误点链接；
 *  - 首选 `#turnstile` 控件，其次挑战 iframe；经典 300×65 控件按
 *    「左侧 +28px、垂直居中」命中复选框热区，再补一次控件中心（等价于
 *    Playwright 对 iframe 元素的 click）；
 *  - 控件在视口外时先 `scrollIntoView` 再测量，避免小屏幕点空；
 *  - interactive 挑战若量不出矩形（shadow DOM），退回键盘 Tab+Space。
 *
 * 坐标换算：`getBoundingClientRect()` 给的是视口内 CSS px；Chromium 的
 * `window.devicePixelRatio` = device_scale × page_scale，即 1 CSS px 对应的
 * **物理/视图像素**，故 `viewPx = cssPx × dpr`。
 */
sealed class CfClickProbe {
    /** 非挑战页（正常页面/挑战已通过）：绝不派发点击。 */
    data object NotChallenge : CfClickProbe()

    /** 挑战页但没有可测量的控件（managed 自动阶段）：不点击，静默等待。 */
    data object NoTarget : CfClickProbe()

    /** 可点击目标：视图像素坐标，按派发顺序排列。 */
    data class Targets(val points: List<CfTapPoint>) : CfClickProbe()
}

/** 单个点击点：WebView 视图像素坐标（相对 WebView 左上角）。 */
data class CfTapPoint(val xPx: Int, val yPx: Int, val label: String)

/** 一次自动点击最多派发的点数：控件矩形再多也不超过这个数，防误点。 */
internal const val MAX_CF_TAPS = 5

/** 探测结果协议前缀，与 [CF_CLICK_PROBE_JS] 的返回值一一对应。 */
private const val PROBE_PREFIX = "cfclick:"

/** 经典 Turnstile 控件（300×65）里复选框中心的水平偏移。 */
private const val TURNSTILE_CHECKBOX_X = 28f

private const val MIN_DPR = 0.5f
private const val MAX_DPR = 6f

/** 两点曼哈顿距离小于该值视为同一位置（去重，避免原地连点）。 */
private const val DEDUPE_DISTANCE_PX = 24

/**
 * 挑战页控件探测 JS。返回值协议（`|diag` 段为诊断尾巴，仅供日志）：
 *  - `cfclick:NONE|t=…;ct=…`  非挑战页；
 *  - `cfclick:BARE|t=…;ct=…`  挑战页但无可测量控件（managed 自动阶段）；
 *  - `cfclick:HIT|left,top,w,h;…|dpr=2.75|t=…` 可点击矩形。
 *
 * 诊断尾巴的来历：2026-11-29 线上实测 FA 返回 `cType:managed` 的挑战页**初始 HTML
 * 里没有任何控件**（`#turnstile`/iframe 都由挑战脚本稍后注入），人工对话框只在
 * 1.8s/4.6s 点两次会整轮错过——修成持续补点后，还需要日志能回答"当时页面长什么
 * 样"，故把 title/cType/stage/turnstile/iframe/shadow/readyState/visibility/focus
 * 一并带回（`vs`/`hf` 用来判定隐藏 WebView 是否因不可见/无焦点而卡住）。
 *
 * 定位策略（2026-11-29 第二次修正：用户明确要"自动点掉请验证您是真人"）：
 *  1. 浅层 DOM：`#turnstile` 与挑战 iframe（原本的做法）；
 *  2. **穿透 open shadow root**：CF 第二阶段页（标题「请稍候…」）的控件常常画在
 *     `#challenge-stage` 的 shadow root 里——浅层 `getElementById/querySelectorAll`
 *     完全看不到（装机日志：`st=0;tw=0;ifr=0`，但屏幕上确实有验证按钮）。逐层
 *     走 `el.shadowRoot`，把 shadow 里的 iframe/控件宿主也量出矩形；
 *  3. **任意挑战页都做视口中央兜底**：仍量不出（closed shadow root）就合成一个
 *     视口中央 300×65 矩形——CF 的「请验证您是真人」卡片就在中央，命中测试能
 *     穿进 iframe/shadow。managed 页中央即使只是留白，点一下也无副作用。
 *
 * 用 raw string 书写：JS 里的 `\u8bf7` 等转义必须原样落到页面里由 JS 解析。
 */
internal val CF_CLICK_PROBE_JS: String = """
(function(){
try{
var title=(document.title||'').toLowerCase();
var opt=window._cf_chl_opt;
var stage=document.getElementById('challenge-stage');
var challenged=!!opt||!!stage||
!!document.getElementById('cf-challenge-running')||
title.indexOf('just a moment')>=0||title.indexOf('checking')>=0||
title.indexOf('attention required')>=0||title.indexOf('security check')>=0||
title.indexOf('please wait')>=0||title.indexOf('un instant')>=0||
title.indexOf('einen moment')>=0||title.indexOf('ddos-guard')>=0||
title.indexOf('\u8bf7\u7a0d\u5019')>=0||
title.indexOf('\u6b63\u5728\u8fdb\u884c\u5b89\u5168\u9a8c\u8bc1')>=0;
var sdCount=0;
function diag(){
var t=(document.title||'').split('|').join(' ').split(';').join(' ').split('"').join('').slice(0,48);
return 't='+t+';ct='+(opt?String(opt.cType||''):'-')+';st='+(stage?1:0)+
';tw='+(document.getElementById('turnstile')?1:0)+
';ifr='+document.querySelectorAll('iframe').length+';sd='+sdCount+
';rs='+document.readyState+
';vs='+(document.visibilityState||'-')+
';hf='+(document.hasFocus&&document.hasFocus()?1:0);
}
if(!challenged){return 'cfclick:NONE|'+diag();}
var rects=[];
var big=[];
function seen(arr,r){
for(var i=0;i<arr.length;i++){
var p=arr[i];
if(Math.abs(p[0]-r.left)<4&&Math.abs(p[1]-r.top)<4&&Math.abs(p[2]-r.width)<4){return true;}
}
return false;
}
function add(el){
if(!el){return;}
var r=el.getBoundingClientRect();
if(!r||r.width<12||r.height<8){return;}
if(r.bottom<=0||r.top>=window.innerHeight){
try{el.scrollIntoView({block:'center',inline:'center'});}catch(e){return;}
r=el.getBoundingClientRect();
if(!r||r.width<12||r.height<8){return;}
}
if(seen(rects,r)||seen(big,r)){return;}
// 大容器（满屏 stage 等）排到最后：真正的控件/按钮要优先被点到
var cell=(r.width>520||r.height>200)?big:rects;
cell.push([Math.round(r.left),Math.round(r.top),Math.round(r.width),Math.round(r.height)]);
}
function interesting(el){
if(!el){return false;}
if(el.id==='turnstile'||el.id==='challenge-stage'||el.id==='cf-stage'||el.id==='challenge-form'){return true;}
if(el.tagName!=='IFRAME'){return false;}
var s=(el.src||'')+' '+(el.title||'');
return s.indexOf('challenge')>=0||s.indexOf('turnstile')>=0||s.indexOf('Cloudflare')>=0;
}
function addLightFrames(){
var fs=document.querySelectorAll("iframe[src*='challenges.cloudflare.com'],"+
"iframe[src*='turnstile'],iframe[title*='Cloudflare'],iframe[title*='Turnstile']");
for(var j=0;j<fs.length&&j<3;j++){add(fs[j]);}
}
function walk(root,depth){
if(!root||depth>4){return;}
var nodes=root.querySelectorAll('*');
for(var i=0;i<nodes.length&&i<800;i++){
var el=nodes[i];
if(interesting(el)){add(el);}
if(el.shadowRoot){sdCount++;walk(el.shadowRoot,depth+1);}
}
}
add(document.getElementById('turnstile'));
addLightFrames();
walk(document,0);
if(!rects.length&&window.innerWidth>20&&window.innerHeight>20){
rects.push([Math.round(window.innerWidth/2-150),Math.round(window.innerHeight/2-32),300,65]);
}
var ordered=rects.concat(big);
if(!ordered.length){return 'cfclick:BARE|'+diag();}
var out=[];
for(var k=0;k<ordered.length&&k<4;k++){out.push(ordered[k].join(','));}
return 'cfclick:HIT|'+out.join(';')+'|dpr='+(window.devicePixelRatio||1)+
'|vp='+Math.round(window.innerWidth)+'x'+Math.round(window.innerHeight)+'|'+diag();
}catch(e){return 'cfclick:NONE|err';}
})();
""".trimIndent()

/**
 * 解析 [CF_CLICK_PROBE_JS] 的返回值（容忍 evaluateJavascript 的 JSON 引号包裹与诊断尾巴）。
 *
 * @param viewWidth  验证 WebView 的视图像素宽（`webView.width`），用于把页内 CSS px
 *   换算成真实的 View 坐标；0 表示未知，回落到 `devicePixelRatio`。
 * @param viewHeight 同上（`webView.height`）。
 *
 * **为什么不能只乘 devicePixelRatio**（2026-11-29 第二次装机日志定案）：验证 WebView
 * 默认 `useWideViewPort=false`，挑战页被按 **~1293 CSS px 的桌面宽视口**排版、再整体
 * 缩小塞进 1080px 宽的视图；此时 `window.devicePixelRatio` 只反映屏幕密度（2.62），
 * 直接相乘把点击派到 x=1696px——**屏幕外**，一次都没生效。真实比例是
 * `viewWidth / innerWidth`（1080/1293≈0.84），故页面必须带上 `vp=WxH`。
 */
fun parseCfClickProbe(raw: String?, viewWidth: Int = 0, viewHeight: Int = 0): CfClickProbe {
    val text = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
    if (!text.startsWith(PROBE_PREFIX)) return CfClickProbe.NotChallenge
    val body = text.substring(PROBE_PREFIX.length)
    return when {
        body.startsWith("NONE") -> CfClickProbe.NotChallenge
        body.startsWith("BARE") -> CfClickProbe.NoTarget
        body.startsWith("HIT|") -> parseHit(body, viewWidth, viewHeight) ?: CfClickProbe.NoTarget
        else -> CfClickProbe.NotChallenge
    }
}

private class ProbeRect(val left: Int, val top: Int, val width: Int, val height: Int)

private fun parseHit(body: String, viewWidth: Int, viewHeight: Int): CfClickProbe.Targets? {
    val sections = body.split('|')
    val dpr = sections.getOrNull(2)
        ?.removePrefix("dpr=")
        ?.toFloatOrNull()
        ?.coerceIn(MIN_DPR, MAX_DPR)
        ?: 1f
    // 页面视口（CSS px）→ View 像素：优先真实比例 viewWidth/innerWidth；
    // 页面没带 vp= 时才回落到 dpr（见 parseCfClickProbe 的 KDoc）
    val vpText = sections.firstOrNull { it.startsWith("vp=") }?.removePrefix("vp=")
    val pageWidth = vpText?.substringBefore('x')?.toIntOrNull() ?: 0
    val pageHeight = vpText?.substringAfter('x', "")?.toIntOrNull() ?: 0
    val scaleX = if (pageWidth > 0 && viewWidth > 0) viewWidth.toFloat() / pageWidth else dpr
    val scaleY = if (pageHeight > 0 && viewHeight > 0) viewHeight.toFloat() / pageHeight else dpr
    val rects = sections.getOrNull(1).orEmpty().split(';').mapNotNull(::parseRect)
    if (rects.isEmpty()) return null
    val points = mutableListOf<CfTapPoint>()

    fun addPoint(point: CfTapPoint) {
        if (points.size >= MAX_CF_TAPS) return
        if (points.any { abs(it.xPx - point.xPx) + abs(it.yPx - point.yPx) < DEDUPE_DISTANCE_PX }) return
        points += point
    }

    rects.forEachIndexed { index, rect ->
        val label = if (index == 0) "widget" else "frame$index"
        if (isClassicTurnstile(rect)) {
            // 先打复选框热区（真人第一下必然落在这里），再补控件中心
            addPoint(
                CfTapPoint(
                    xPx = toViewPx(rect.left + TURNSTILE_CHECKBOX_X, scaleX),
                    yPx = toViewPx(rect.top + rect.height / 2f, scaleY),
                    label = "$label/cb"
                )
            )
        }
        addPoint(
            CfTapPoint(
                xPx = toViewPx(rect.left + rect.width / 2f, scaleX),
                yPx = toViewPx(rect.top + rect.height / 2f, scaleY),
                label = "$label/center"
            )
        )
    }
    return if (points.isEmpty()) null else CfClickProbe.Targets(points)
}

private fun parseRect(part: String): ProbeRect? {
    val fields = part.trim().split(',')
    if (fields.size != 4) return null
    val left = fields[0].trim().toIntOrNull() ?: return null
    val top = fields[1].trim().toIntOrNull() ?: return null
    val width = fields[2].trim().toIntOrNull() ?: return null
    val height = fields[3].trim().toIntOrNull() ?: return null
    if (width < 12 || height < 8) return null
    return ProbeRect(left, top, width, height)
}

/** 经典 Turnstile 控件尺寸（含 flexible 之外的两种常见布局里的标准款）。 */
private fun isClassicTurnstile(rect: ProbeRect): Boolean =
    rect.width in 200..420 && rect.height in 40..110

/** 页内 CSS px → View 像素（[scale] 来自 viewWidth/innerWidth，见 parseCfClickProbe）。 */
private fun toViewPx(cssPx: Float, scale: Float): Int =
    (cssPx * scale).roundToInt().coerceAtLeast(0)
