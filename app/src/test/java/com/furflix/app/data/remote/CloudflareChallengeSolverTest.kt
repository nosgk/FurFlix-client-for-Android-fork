package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动求解器纯逻辑回归：探测解析、动作梯度、命中点推导、浏览器画像自洽性。
 * 这些是自动点击能否打到「我不是机器人」的全部可测面（真机触摸投递需要 UI 环境，
 * 由装机验证覆盖）。
 */
class CloudflareChallengeSolverTest {

    // ── 探测解析 ─────────────────────────────────────────────

    @Test
    fun `parses interactive probe with iframe and checkbox targets`() {
        val raw = "v1;cType=interactive;vw=412;vh=915;" +
            "t|iframe|10|380|300|65;t|stage|0|0|412|480"
        val probe = CloudflareChallengeSolver.parseProbe(raw)
        assertEquals("interactive", probe.cType)
        assertEquals(412, probe.viewportWidth)
        assertEquals(915, probe.viewportHeight)
        assertTrue(probe.isInteractive)
        assertTrue(probe.hasTargets)
        assertEquals(2, probe.targets.size)
        val iframe = probe.firstOfKind("iframe")!!
        assertEquals(10, iframe.left)
        assertEquals(380, iframe.top)
        assertEquals(300, iframe.width)
        assertEquals(65, iframe.height)
    }

    @Test
    fun `checkbox center lands in left padding band of turnstile widget`() {
        val probe = CloudflareChallengeSolver.parseProbe("v1;cType=managed;vw=412;vh=915;t|iframe|10|380|300|65")
        val t = probe.firstOfKind("iframe")!!
        // 300px 宽 iframe：0.08 * 300 = 24（实测绝对坐标 235+24=259）
        assertEquals(10 + 24, t.checkboxX)
        // 垂直居中：65/2 = 32（实测 280+32=312）
        assertEquals(380 + 32, t.checkboxY)
    }

    @Test
    fun `narrow iframe keeps checkbox x inside 14 to 30 band`() {
        val t = ChallengeClickTarget("iframe", 0, 0, 60, 65)
        // 60*0.08 = 4 -> 夹到下限 14
        assertEquals(14, t.checkboxX)
        assertEquals(32, t.checkboxY)
        assertTrue(t.isPlausible)
    }

    @Test
    fun `wide iframe checkbox x is capped to avoid privacy link`() {
        val t = ChallengeClickTarget("iframe", 0, 0, 600, 65)
        // 600*0.08 = 48 -> 夹到上限 30
        assertEquals(30, t.checkboxX)
    }

    @Test
    fun `checkbox target uses its own center not the iframe inset`() {
        // 同源探到的复选框本身就是 24x24 的框，中心即命中点
        val t = ChallengeClickTarget("checkbox", 96, 420, 24, 24)
        assertEquals(108, t.checkboxX)
        assertEquals(432, t.checkboxY)
    }

    @Test
    fun `click jitter walks a deterministic three step ladder`() {
        val t = ChallengeClickTarget("iframe", 235, 280, 300, 65)
        assertEquals(259f to 312f, t.checkboxPoint(0))
        assertEquals(260f to 311f, t.checkboxPoint(1))
        assertEquals(257f to 314f, t.checkboxPoint(2))
        // 超出阶梯长度后取模，回到第一格
        assertEquals(t.checkboxPoint(0), t.checkboxPoint(3))
    }

    @Test
    fun `malformed probe payloads degrade to NONE without throwing`() {
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe(null))
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe(""))
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe("ERR"))
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe("v2;foo=bar"))
        // 结构合法但靶点尺寸不合理（0 宽/0 高）→ 被过滤，无可用靶点
        val degenerate = CloudflareChallengeSolver.parseProbe("v1;cType=managed;vw=412;vh=915;t|iframe|0|0|0|0")
        assertFalse(degenerate.hasTargets)
    }

    @Test
    fun `probe decoding survives evaluateJavascript escaping`() {
        // WebView 回包把双引号转义成 \" 并整体加引号，调用方先剥引号再传
        val escaped = "\"v1;cType=interactive;vw=412;vh=915;t|checkbox|96|420|24|24\""
        val decoded = escaped.removeSurrounding("\"").replace("\\\"", "\"")
        val probe = CloudflareChallengeSolver.parseProbe(decoded)
        assertTrue(probe.isInteractive)
        val cb = probe.firstOfKind("checkbox")!!
        // 复选框靶点直接取中心（96+12），不再叠加 iframe 内缩
        assertEquals(96 + 12, cb.checkboxX)
    }

    // ── 动作梯度 ─────────────────────────────────────────────

    @Test
    fun `action gradient waits for turnstile injection before clicking`() {
        // 复选框是迟到注入的，前三轮必须纯等
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(0))
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(1))
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(2))
        assertEquals(ChallengeAction.TOUCH_CHECKBOX, CloudflareChallengeSolver.actionForTick(3))
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(4))
        assertEquals(ChallengeAction.TOUCH_CHECKBOX, CloudflareChallengeSolver.actionForTick(5))
        assertEquals(ChallengeAction.JS_CLICK_CHECKBOX, CloudflareChallengeSolver.actionForTick(6))
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(7))
        assertEquals(ChallengeAction.TOUCH_CHECKBOX, CloudflareChallengeSolver.actionForTick(8))
        assertEquals(ChallengeAction.RELOAD, CloudflareChallengeSolver.actionForTick(9))
        assertEquals(ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(10))
    }

    @Test
    fun `action gradient never targets iframe center`() {
        // 实测：300x65 控件正中是文案区，点击无效且会打断握手
        for (tick in 0..60) {
            assertFalse(
                "梯度内不得再打 iframe 正中 tick=$tick",
                CloudflareChallengeSolver.actionForTick(tick) == ChallengeAction.TOUCH_IFRAME_CENTER
            )
        }
    }

    @Test
    fun `action gradient keeps observing more than clicking`() {
        var clicks = 0
        var scans = 0
        for (tick in 8..40) {
            val action = CloudflareChallengeSolver.actionForTick(tick)
            assertFalse("梯度内不得提前放弃 tick=$tick", action == ChallengeAction.GIVE_UP)
            if (CloudflareChallengeSolver.isClickAction(action)) clicks++
            if (action == ChallengeAction.SCAN) scans++
        }
        assertTrue("观察轮应多于点击轮: scans=$scans clicks=$clicks", scans > clicks)
        assertTrue("仍须保留点击重试: clicks=$clicks", clicks >= 6)
    }

    @Test
    fun `only one reload in the whole gradient`() {
        val reloads = (0..40).count { CloudflareChallengeSolver.actionForTick(it) == ChallengeAction.RELOAD }
        assertEquals(1, reloads)
    }

    @Test
    fun `click budget is a small hard cap`() {
        // 实测过盾只需 1~3 次有效点击；封顶值必须小到能防止无限点击把会话打回挑战
        assertTrue(CloudflareChallengeSolver.MAX_CLICK_ATTEMPTS in 3..8)
    }

    @Test
    fun `isClickAction classifies only real click actions`() {
        assertTrue(CloudflareChallengeSolver.isClickAction(ChallengeAction.TOUCH_CHECKBOX))
        assertTrue(CloudflareChallengeSolver.isClickAction(ChallengeAction.JS_CLICK_CHECKBOX))
        assertTrue(CloudflareChallengeSolver.isClickAction(ChallengeAction.TOUCH_IFRAME_CENTER))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.SCAN))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.RELOAD))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.GIVE_UP))
    }

    // ── 命中点推导 ───────────────────────────────────────────

    @Test
    fun `tap point for touch actions derives from probe target`() {
        val probe = CloudflareChallengeSolver.parseProbe("v1;cType=interactive;vw=412;vh=915;t|iframe|10|380|300|65")
        val box = CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_CHECKBOX)
        assertNotNull(box)
        assertEquals(34f, box!!.first)
        assertEquals(412f, box.second)

        val center = CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_IFRAME_CENTER)
        assertNotNull(center)
        assertEquals(160f, center!!.first)
        assertEquals(412f, center.second)
    }

    @Test
    fun `tap point step advances the jitter ladder`() {
        val probe = CloudflareChallengeSolver.parseProbe("v1;cType=managed;vw=412;vh=915;t|iframe|235|280|300|65")
        assertEquals(259f to 312f, CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_CHECKBOX, 0))
        assertEquals(260f to 311f, CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_CHECKBOX, 1))
        assertEquals(257f to 314f, CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_CHECKBOX, 2))
    }

    @Test
    fun `non touch actions produce no tap point`() {
        val probe = CloudflareChallengeSolver.parseProbe("v1;cType=interactive;vw=412;vh=915;t|iframe|10|380|300|65")
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.SCAN))
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.RELOAD))
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.JS_CLICK_CHECKBOX))
    }

    @Test
    fun `no target means no tap point`() {
        assertNull(
            CloudflareChallengeSolver.tapPoint(ChallengeProbe.NONE, ChallengeAction.TOUCH_CHECKBOX)
        )
    }

    // ── 触摸命中盒 ───────────────────────────────────────────

    @Test
    fun `hit test rejects out of viewport coordinates`() {
        assertTrue(ChallengeTouchInjector.isHittable(10f, 20f, 1080f, 2400f))
        assertFalse(ChallengeTouchInjector.isHittable(-1f, 20f, 1080f, 2400f))
        assertFalse(ChallengeTouchInjector.isHittable(10f, 2401f, 1080f, 2400f))
        assertFalse(ChallengeTouchInjector.isHittable(10f, 20f, 0f, 0f))
    }

    // ── 指纹脚本内容 ─────────────────────────────────────────

    @Test
    fun `fingerprint script neutralises webdriver and is idempotent`() {
        assertTrue(CF_FINGERPRINT_JS.contains("webdriver"))
        assertTrue("必须用 defineProperty 而非直接赋值", CF_FINGERPRINT_JS.contains("defineProperty"))
        assertTrue("必须幂等，避免重复注入改值", CF_FINGERPRINT_JS.contains("__ffFp"))
        assertTrue(CF_FINGERPRINT_JS.contains("WebGLRenderingContext"))
        assertTrue(CF_FINGERPRINT_JS.contains("hardwareConcurrency"))
    }

    @Test
    fun `probe script only reads dom and reports version tag`() {
        assertTrue(CF_PROBE_JS.contains("getBoundingClientRect"))
        assertTrue(CF_PROBE_JS.contains("challenges.cloudflare.com"))
        assertTrue(CF_PROBE_JS.contains("'v1'"))
        // 只读：不得出现写 DOM 的调用
        assertFalse(CF_PROBE_JS.contains(".click("))
        assertFalse(CF_PROBE_JS.contains("innerHTML="))
    }

    @Test
    fun `js click script fires full pointer and mouse sequence`() {
        listOf("pointerdown", "mousedown", "pointerup", "mouseup", "click").forEach {
            assertTrue("缺少事件 $it", CF_JS_CLICK_JS.contains(it))
        }
        assertTrue("复选框需同步 checked 并派发 change", CF_JS_CLICK_JS.contains("change"))
    }

    // ── 浏览器画像 ───────────────────────────────────────────

    @Test
    fun `browser profile is self consistent with ua version`() {
        val profile = BrowserProfile(
            ua = "Mozilla/5.0 (Linux; Android 14; Pixel 7 Build/AP1A) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/141.0.0.0 Mobile Safari/537.36",
            chromiumMajor = 141,
            isMobile = true,
            platform = "Android",
            platformVersion = "14.0.0",
            model = "Pixel 7",
            acceptLanguage = "en-US,en;q=0.9"
        )
        assertTrue(profile.isSelfConsistent())
        assertTrue(profile.secChUa().contains("\"Chromium\";v=\"141\""))
        assertTrue(profile.secChUa().contains("\"Android WebView\";v=\"141\""))
    }

    @Test
    fun `browser profile rejects desktop ua`() {
        val profile = BrowserProfile(
            ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/141.0.0.0 Safari/537.36",
            chromiumMajor = 141,
            isMobile = false,
            platform = "Android",
            platformVersion = "14.0.0",
            model = "Pixel 7",
            acceptLanguage = "en-US"
        )
        assertFalse(profile.isSelfConsistent())
    }

    @Test
    fun `browser profile rejects version drift between ua and client hints`() {
        val profile = BrowserProfile(
            ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36",
            chromiumMajor = 141,
            isMobile = true,
            platform = "Android",
            platformVersion = "14.0.0",
            model = "Pixel 7",
            acceptLanguage = "en-US"
        )
        assertFalse("UA 与 CH 版本不一致必须被判定为不自洽", profile.isSelfConsistent())
    }
}
