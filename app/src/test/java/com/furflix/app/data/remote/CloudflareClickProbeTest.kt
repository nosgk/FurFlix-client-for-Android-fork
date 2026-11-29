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
    fun `challenge without widget maps to no target or keyboard only`() {
        assertEquals(CfClickProbe.NoTarget, parseCfClickProbe("cfclick:BARE"))
        assertEquals(CfClickProbe.KeyboardOnly, parseCfClickProbe("\"cfclick:KB\""))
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
        assertTrue(CF_CLICK_PROBE_JS.contains("cfclick:KB"))
    }
}
