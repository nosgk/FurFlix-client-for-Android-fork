package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动点击探测协议的回归样本：坐标换算（CSS px × devicePixelRatio）、
 * 控件类型判定（经典 300×65 走复选框热区，其余走中心）、以及
 * "非挑战页绝不点击"这一安全前提。
 */
class CloudflareClickProbeTest {

    private fun targetsOf(raw: String): List<CfTapPoint> {
        val probe = parseCfClickProbe(raw)
        assertTrue("expected Targets, got $probe", probe is CfClickProbe.Targets)
        return (probe as CfClickProbe.Targets).points
    }

    @Test
    fun `non challenge and unknown payloads never click`() {
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe("cfclick:NONE"))
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe(null))
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe(""))
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe("OK"))
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe("cfclick:WHAT"))
        // evaluateJavascript 会把字符串结果包成 JSON 字符串，解析需容忍引号与空白
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe("  \"cfclick:NONE\"  "))
    }

    @Test
    fun `challenge without widget maps to no target`() {
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:BARE"))
        // 旧协议里的 KB 已并入「中心兜底点击」；陌生协议一律按非挑战处理（不点）
        assertEquals(CfClickProbe.NotChallenge, parseCfClickProbe("\"cfclick:KB\""))
    }

    @Test
    fun `diagnostic tails are tolerated on every kind`() {
        // 2026-11-29 起探测返回带诊断尾巴（title/cType/stage/turnstile/iframe/readyState），
        // 解析只看前缀，尾巴只进日志
        assertEquals(
            CfClickProbe.NotChallenge,
            parseCfClickProbe("cfclick:NONE|t=Fur Affinity;ct=-;st=0;tw=0;ifr=0;rs=complete")
        )
        assertEquals(
            CfClickProbe.NoTarget,
            parseCfClickProbe("cfclick:BARE|t=Just a moment...;ct=managed;st=1;tw=0;ifr=0;rs=complete")
        )
        assertEquals(
            CfClickProbe.NoTarget,
            parseCfClickProbe("cfclick:BARE|t=Just a moment...;ct=interactive;st=1;tw=0;ifr=0;rs=complete")
        )
        assertEquals(
            listOf(CfTapPoint(76, 105, "widget/cb"), CfTapPoint(320, 105, "widget/center")),
            targetsOf("cfclick:HIT|10,20,300,65|dpr=2|t=Just a moment;ct=managed;st=1;tw=1;ifr=1;rs=complete")
        )
    }

    @Test
    fun `challenge without measurable widget falls back to viewport center`() {
        // CF 第二阶段页（「请稍候…」）的验证按钮常画在 shadow DOM 里，浅层 DOM 量不到；
        // 此时合成一个视口中央 300×65 矩形，走同一套「复选框热区 + 中心」点击
        //（400×800 视口 → left=50, top=368）。managed 页中央是留白，点一下无副作用。
        assertEquals(
            listOf(
                CfTapPoint(78, 401, "widget/cb"),
                CfTapPoint(200, 401, "widget/center")
            ),
            targetsOf("cfclick:HIT|50,368,300,65|dpr=1|t=请稍候…;ct=;st=0;tw=0;ifr=0;sd=1;rs=complete")
        )
    }

    @Test
    fun `viewport scale beats devicePixelRatio when page is laid out wider than the view`() {
        // 2026-11-29 装机日志的真实数字：page innerWidth=1293 CSS px，而 WebView 视图
        // 只有 1080×2400 px（桌面宽视口排版再缩小）。此时必须按 viewWidth/innerWidth
        // 换算；只乘 dpr=2.625 会得到 x=1376/1696 —— 屏幕外，点了等于没点。
        val probe = parseCfClickProbe(
            "cfclick:HIT|496,457,300,65|dpr=2.625|vp=1293x915|t=请稍候…;ct=-",
            viewWidth = 1080,
            viewHeight = 2400
        )
        assertTrue("expected Targets, got $probe", probe is CfClickProbe.Targets)
        assertEquals(
            listOf(
                CfTapPoint(438, 1284, "widget/cb"),
                CfTapPoint(540, 1284, "widget/center")
            ),
            (probe as CfClickProbe.Targets).points
        )
    }

    @Test
    fun `classic turnstile taps checkbox hotspot then widget center`() {
        // 300×65 经典控件：复选框热区 = (left+28, top+32.5)，再补中心 (left+150)
        val points = targetsOf("cfclick:HIT|10,20,300,65|dpr=2")
        assertEquals(
            listOf(
                CfTapPoint(76, 105, "widget/cb"),
                CfTapPoint(320, 105, "widget/center")
            ),
            points
        )
    }

    @Test
    fun `multiple frames are tapped in order with distinct labels`() {
        val points = targetsOf("cfclick:HIT|10,20,300,65;150,300,300,65|dpr=2")
        assertEquals(
            listOf(
                CfTapPoint(76, 105, "widget/cb"),
                CfTapPoint(320, 105, "widget/center"),
                CfTapPoint(356, 665, "frame1/cb"),
                CfTapPoint(600, 665, "frame1/center")
            ),
            points
        )
    }

    @Test
    fun `compact widget is tapped at its center only`() {
        // 150×140 compact 布局没有固定复选框偏移，中心点即命中标签区域
        val points = targetsOf("cfclick:HIT|0,0,150,140|dpr=1")
        assertEquals(listOf(CfTapPoint(75, 70, "widget/center")), points)
    }

    @Test
    fun `dpr falls back to one and clamps into sane range`() {
        // 52.5 的 roundToInt 半值向上 → 53
        assertEquals(
            listOf(CfTapPoint(38, 53, "widget/cb"), CfTapPoint(160, 53, "widget/center")),
            targetsOf("cfclick:HIT|10,20,300,65|dpr=abc")
        )
        assertEquals(
            listOf(CfTapPoint(19, 26, "widget/cb"), CfTapPoint(80, 26, "widget/center")),
            targetsOf("cfclick:HIT|10,20,300,65|dpr=0.01")
        )
        assertEquals(
            listOf(CfTapPoint(228, 315, "widget/cb"), CfTapPoint(960, 315, "widget/center")),
            targetsOf("cfclick:HIT|10,20,300,65|dpr=99")
        )
    }

    @Test
    fun `degenerate rects and malformed payloads produce no tap`() {
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:HIT|10,20,4,4|dpr=1"))
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:HIT|bad|dpr=1"))
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:HIT||dpr=1"))
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:HIT|1,2,3|dpr=1"))
    }

    @Test
    fun `tap count is capped to avoid stray clicks`() {
        val raw = "cfclick:HIT|0,0,300,65;0,100,300,65;0,200,300,65;0,300,300,65|dpr=1"
        val points = targetsOf(raw)
        assertEquals(MAX_CF_TAPS, points.size)
        assertEquals(
            listOf(
                CfTapPoint(28, 33, "widget/cb"),
                CfTapPoint(150, 33, "widget/center"),
                CfTapPoint(28, 133, "frame1/cb"),
                CfTapPoint(150, 133, "frame1/center"),
                CfTapPoint(28, 233, "frame2/cb")
            ),
            points
        )
    }

    @Test
    fun `probe js guards on challenge markers and localized titles`() {
        assertTrue(CF_CLICK_PROBE_JS.contains("_cf_chl_opt"))
        assertTrue(CF_CLICK_PROBE_JS.contains("challenge-stage"))
        assertTrue(CF_CLICK_PROBE_JS.contains("challenges.cloudflare.com"))
        assertTrue(CF_CLICK_PROBE_JS.contains("scrollIntoView"))
        assertTrue(CF_CLICK_PROBE_JS.contains("dpr="))
        // 简体中文挑战页标题（\\u 转义必须原样落到页面里由 JS 解析）
        assertTrue(CF_CLICK_PROBE_JS.contains("\\u8bf7\\u7a0d\\u5019"))
        assertTrue(CF_CLICK_PROBE_JS.contains("\\u6b63\\u5728\\u8fdb\\u884c\\u5b89\\u5168\\u9a8c\\u8bc1"))
        // 非挑战页必须返回 NONE（探测层就拦住误点）
        assertTrue(CF_CLICK_PROBE_JS.contains("cfclick:NONE"))
        assertTrue(CF_CLICK_PROBE_JS.contains("cfclick:BARE"))
        // 诊断尾巴：title/cType/stage/turnstile/iframe/shadow/readyState/visibility/focus
        assertTrue(CF_CLICK_PROBE_JS.contains("function diag()"))
        assertTrue(CF_CLICK_PROBE_JS.contains("';st='"))
        assertTrue(CF_CLICK_PROBE_JS.contains("';tw='"))
        assertTrue(CF_CLICK_PROBE_JS.contains("';sd='"))
        // 可见性/焦点（判定隐藏 WebView 是否卡住）
        assertTrue(CF_CLICK_PROBE_JS.contains("';vs='"))
        assertTrue(CF_CLICK_PROBE_JS.contains("';hf='"))
        // 穿透 open shadow root：CF 的验证按钮常在 #challenge-stage 的 shadow 里
        assertTrue(CF_CLICK_PROBE_JS.contains("el.shadowRoot"))
        // 任意挑战页量不到控件时都合成视口中央矩形（自动点"请验证您是真人"）
        assertTrue(CF_CLICK_PROBE_JS.contains("window.innerWidth/2-150"))
    }
}
