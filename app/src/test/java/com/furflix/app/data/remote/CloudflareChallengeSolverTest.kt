package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动求解器纯逻辑回归：探测解析、label 带几何、坐标映射、动作梯度、浏览器画像。
 *
 * 几何期望值全部来自 2026-12 Chrome CDP 实测，不是估算：
 *  - `DOM.getBoxModel` 在 turnstile 帧内读到 `label/input = [9,20.5,139,20.5,139,44.5,9,44.5]`；
 *  - 四种视口点击扫描 `x=24..150 / y=22..44` 全部签发 `cf_clearance`，`x=16` 全失败。
 *
 * 真机触摸投递需要 UI 环境，由装机验证覆盖；这里锁的是所有可测的判定面。
 */
class CloudflareChallengeSolverTest {

    // ── 探测解析（v3 协议） ──────────────────────────────────

    @Test
    fun `parses v3 probe with shadow iframe and viewport metrics`() {
        val raw = "v3;iw=412;ih=915;dpr=2.625;vw=412.00;vh=915.00;vs=1.0000;" +
            "vol=0.00;vot=0.00;t|siframe|16.00|354.00|300.00|65.00"
        val probe = CloudflareChallengeSolver.parseProbe(raw)

        assertEquals(412f, probe.viewportWidth)
        assertEquals(915f, probe.viewportHeight)
        assertEquals(412f, probe.visualViewportWidth)
        assertEquals(1f, probe.visualViewportScale)
        assertTrue(probe.isInteractive)
        assertTrue(probe.hasTargets)

        val t = probe.bestTarget()!!
        assertEquals(TargetKind.SHADOW_IFRAME, t.kind)
        assertEquals(16f, t.left)
        assertEquals(354f, t.top)
        assertEquals(300f, t.width)
        assertEquals(65f, t.height)
    }

    @Test
    fun `parses zoomed probe keeping visual viewport separate from layout viewport`() {
        // 1.5 倍缩放：layout 仍是 412，可见宽度缩到 274.67
        val raw = "v3;iw=412;ih=915;vw=274.67;vh=610.00;vs=1.5000;vol=0.00;vot=0.00;" +
            "t|siframe|16.00|354.00|300.00|65.00"
        val probe = CloudflareChallengeSolver.parseProbe(raw)

        assertEquals(412f, probe.viewportWidth)
        assertEquals(274.67f, probe.visualViewportWidth)
        assertEquals(1.5f, probe.visualViewportScale)
        assertEquals(300f, probe.firstOfKind(TargetKind.SHADOW_IFRAME)!!.width)
    }

    @Test
    fun `shadow iframe outranks light iframe and host`() {
        val raw = "v3;iw=412;ih=915;" +
            "t|host|16.00|354.00|380.00|68.39;" +
            "t|iframe|16.00|354.00|300.00|65.00;" +
            "t|siframe|16.00|354.00|300.00|65.00"
        val probe = CloudflareChallengeSolver.parseProbe(raw)
        assertEquals(TargetKind.SHADOW_IFRAME, probe.bestTarget()!!.kind)
    }

    @Test
    fun `host fallback is used when no shadow root was captured`() {
        // 钩子未生效时只有 host 腿能命中：实测 380x68.39 的空壳宿主
        val raw = "v3;iw=412;ih=915;t|host|16.00|354.00|380.00|68.39"
        val probe = CloudflareChallengeSolver.parseProbe(raw)
        val t = probe.bestTarget()!!
        assertEquals(TargetKind.HOST, t.kind)

        val box = t.widgetBox()
        // 宽度夹到标准 300；高度固定 65 并垂直居中：(68.39-65)/2 = 1.695
        assertEquals(300f, box.width, 0.01f)
        assertEquals(65f, box.height, 0.01f)
        assertEquals(354f + 1.695f, box.top, 0.02f)
    }

    @Test
    fun `malformed probe payloads degrade to NONE without throwing`() {
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe(null))
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe(""))
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe("ERR"))
        // v1/v2 是旧协议，v3 求解器拒绝解析（防止半升级状态下用错坐标语义）
        assertEquals(ChallengeProbe.NONE, CloudflareChallengeSolver.parseProbe("v2;foo=bar"))
        assertEquals(
            ChallengeProbe.NONE,
            CloudflareChallengeSolver.parseProbe("v1;cType=managed;vw=412;t|iframe|0|0|0|0")
        )
    }

    @Test
    fun `degenerate targets are filtered out`() {
        // 0 尺寸 / 过窄（不是控件）都不该进靶点列表
        val probe = CloudflareChallengeSolver.parseProbe(
            "v3;iw=412;ih=915;t|siframe|0|0|0|0;t|iframe|10|10|20|20;t|host|0|0|40|40"
        )
        assertFalse(probe.hasTargets)
        assertNull(probe.bestTarget())
    }

    @Test
    fun `probe decoding survives evaluateJavascript escaping`() {
        val escaped = "\"v3;iw=412;ih=915;t|siframe|16.00|354.00|300.00|65.00\""
        val decoded = escaped.removeSurrounding("\"").replace("\\\"", "\"")
        val probe = CloudflareChallengeSolver.parseProbe(decoded)
        assertTrue(probe.isInteractive)
        assertNotNull(probe.bestTarget())
    }

    // ── label 带几何（实测标定） ────────────────────────────

    @Test
    fun `label band matches measured turnstile hit box`() {
        // 300x65 帧，left=16：实测 label/input = [9,20.5 .. 139,44.5]
        val box = WidgetBox(left = 16f, top = 354f, width = 300f, height = 65f)
        assertEquals(25f, box.labelLeft, 0.01f)          // 16 + 9
        assertEquals(155f, box.labelRight, 0.01f)        // 16 + 139
        assertEquals(386.5f, box.labelCenterY, 0.01f)    // 354 + 32.5
        assertEquals(90f, box.labelCenterX, 0.01f)       // (25+155)/2
    }

    @Test
    fun `narrow iframe keeps label band inside widget`() {
        // 288x65 帧（320 宽视口压缩）：实测内部布局不变，带仍是 130 宽
        val box = WidgetBox(left = 16f, top = 378f, width = 288f, height = 65f)
        assertEquals(25f, box.labelLeft, 0.01f)
        assertEquals(155f, box.labelRight, 0.01f)
        assertEquals(90f, box.labelCenterX, 0.01f)
    }

    @Test
    fun `non standard iframe sizes keep every jitter point inside widget`() {
        // 分辨率 / 字体缩放 / 横屏导致的非标准帧：所有候选落点必须留在控件矩形内
        val sizes = listOf(
            300f to 65f,
            288f to 65f,
            220f to 52f,
            180f to 40f,
            120f to 65f,
            100f to 65f,
            380f to 100f,
            412f to 70f,
            160f to 32f
        )
        for ((w, h) in sizes) {
            val box = WidgetBox(left = 16f, top = 354f, width = w, height = h)
            for (step in 0..15) {
                val (x, y) = box.labelPoint(step)
                assertTrue("${w}x$h step=$step x=$x 越出控件", x >= box.left + 1f && x <= box.left + w - 1f)
                assertTrue("${w}x$h step=$step y=$y 越出控件", y >= box.top + 1f && y <= box.top + h - 1f)
                assertTrue("${w}x$h step=$step x=$x 不在 label 带内", x >= box.labelLeft - 0.01f && x <= box.labelRight + 0.01f)
                assertTrue("${w}x$h step=$step y=$y 不在 label 带内", y >= box.labelTop - 0.01f && y <= box.labelBottom + 0.01f)
            }
        }
    }

    @Test
    fun `short and tall widgets anchor label band inside their frame`() {
        // 矮控件：band 收窄并保持居中
        val short = WidgetBox(left = 0f, top = 100f, width = 300f, height = 40f)
        assertEquals(120f, short.labelCenterY, 0.01f)
        assertTrue(short.labelTop >= 100f)
        assertTrue(short.labelBottom <= 140f)

        // 高控件（compact/扩展布局）：锚在顶部 32.5px 处，不落到下方空白区
        val tall = WidgetBox(left = 0f, top = 100f, width = 300f, height = 120f)
        assertEquals(132.5f, tall.labelCenterY, 0.01f)
        assertTrue(tall.labelTop >= 100f)
        assertTrue(tall.labelBottom <= 220f)
    }

    @Test
    fun `checkbox tap point hits the checkbox center instead of fixed band`() {
        val probe = CloudflareChallengeSolver.parseProbe(
            "v3;iw=412;ih=915;t|scb|25.00|374.50|24.00|24.00"
        )
        val target = probe.bestTarget()!!
        assertEquals(TargetKind.SHADOW_CHECKBOX, target.kind)
        for (step in 0..3) {
            val (x, y) = CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_LABEL, step)!!
            assertTrue("step=$step x=$x 越出复选框", x >= target.left + 1f && x <= target.left + target.width - 1f)
            assertTrue("step=$step y=$y 越出复选框", y >= target.top + 1f && y <= target.top + target.height - 1f)
        }
        // 第 0 档正好是复选框中心
        val center = CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_LABEL, 0)!!
        assertEquals(37f, center.first, 0.01f)
        assertEquals(386.5f, center.second, 0.01f)
    }

    @Test
    fun `host fallback respects non standard host dimensions`() {
        // 窄宿主（宽 180、高 50）：控件框不得超出宿主
        val narrowHost = ChallengeClickTarget(TargetKind.HOST, 10f, 200f, 180f, 50f)
        val box = narrowHost.widgetBox()
        assertEquals(180f, box.width, 0.01f)
        assertEquals(50f, box.height, 0.01f)
        assertTrue(box.labelRight <= narrowHost.left + narrowHost.width)
        assertTrue(box.labelPoint(0).first in narrowHost.left..(narrowHost.left + narrowHost.width))
        assertTrue(box.labelPoint(0).second in narrowHost.top..(narrowHost.top + narrowHost.height))
    }

    @Test
    fun `extremely narrow widget clamps label band inside its frame`() {
        // 100 宽控件：139 会超出帧，右边界夹到 left+92
        val box = WidgetBox(left = 0f, top = 0f, width = 100f, height = 65f)
        assertEquals(9f, box.labelLeft, 0.01f)
        assertEquals(92f, box.labelRight, 0.01f)
        assertTrue("label 右界必须在帧内", box.labelRight <= box.width)
    }

    @Test
    fun `checkbox target expands back into a standard widget box`() {
        // 实测复选框 24x24，left=25 -> 展开成 300x65 控件框，label 带重新对齐
        val t = ChallengeClickTarget(TargetKind.SHADOW_CHECKBOX, 25f, 374.5f, 24f, 24f)
        val box = t.widgetBox()
        assertEquals(16f, box.left, 0.01f)               // 25 - 9
        assertEquals(300f, box.width, 0.01f)
        assertEquals(65f, box.height, 0.01f)
        // 带中心仍落在复选框本体上：25+12 = 37 = 16+21（几何自洽，不依赖带中心）
        assertEquals(37f, t.centerX, 0.01f)
    }

    @Test
    fun `all jitter steps stay inside the measured hit band`() {
        // 实测 x=24..150 / y=22..44 全 PASS，x=16 全 FAIL：
        // 每一档抖动都必须留在 [left+9+2, left+139-2] x [top+20.5+2, top+44.5-2] 内
        val box = WidgetBox(left = 16f, top = 354f, width = 300f, height = 65f)
        for (step in 0..15) {
            val (x, y) = box.labelPoint(step)
            assertTrue("step=$step x=$x 低于实测可行下界", x >= 25f + 2f - 0.01f)
            assertTrue("step=$step x=$x 高于实测可行上界", x <= 155f - 2f + 0.01f)
            assertTrue("step=$step y=$y 低于实测可行下界", y >= 375f - 0.01f)
            assertTrue("step=$step y=$y 高于实测可行上界", y <= 398f + 0.01f)
        }
    }

    @Test
    fun `jitter ladder is deterministic and cycles`() {
        val box = WidgetBox(left = 16f, top = 354f, width = 300f, height = 65f)
        // 第一档是带中心（实测 x=90 落在 24..150 的可行区间正中偏右，全视口一致 PASS）
        assertEquals(90f to 386.5f, box.labelPoint(0))
        assertEquals(box.labelPoint(0), box.labelPoint(4))
        assertEquals(box.labelPoint(1), box.labelPoint(5))
    }

    // ── CSS -> 设备 px 映射（缩放安全） ─────────────────────

    @Test
    fun `coordinate mapping is identity when viewport matches view`() {
        val m = ChallengeTouchInjector.CoordinateMapping(
            viewWidthPx = 412f, viewHeightPx = 915f,
            visualViewportWidth = 412f, visualViewportHeight = 915f
        )
        assertEquals(1f, m.scaleX, 0.0001f)
        assertEquals(90f, m.toDeviceX(90f), 0.0001f)
        assertEquals(386.5f, m.toDeviceY(386.5f), 0.0001f)
    }

    @Test
    fun `coordinate mapping rescales when page is zoomed`() {
        // 1.5 倍缩放：可见 CSS 宽 274.67 -> 设备宽 412
        val m = ChallengeTouchInjector.CoordinateMapping(
            viewWidthPx = 412f, viewHeightPx = 915f,
            visualViewportWidth = 274.67f, visualViewportHeight = 610f
        )
        assertEquals(1.5f, m.scaleX, 0.01f)
        assertEquals(1.5f, m.scaleY, 0.01f)
        // 点 CSS 90 -> 设备 135，正好是实测 zoom1.5 场景的有效落点
        assertEquals(135f, m.toDeviceX(90f), 0.5f)
        assertEquals(579.75f, m.toDeviceY(386.5f), 0.5f)
    }

    @Test
    fun `coordinate mapping subtracts visual viewport offset`() {
        // 用户放大后平移到 offsetLeft=60：同一 CSS 点必须左移
        val m = ChallengeTouchInjector.CoordinateMapping(
            viewWidthPx = 412f, viewHeightPx = 915f,
            visualViewportWidth = 274.67f, visualViewportHeight = 610f,
            offsetLeft = 60f, offsetTop = 40f
        )
        assertEquals((90f - 60f) * 1.5f, m.toDeviceX(90f), 0.01f)
        assertEquals((386.5f - 40f) * 1.5f, m.toDeviceY(386.5f), 0.01f)
    }

    @Test
    fun `coordinate mapping is unusable with zero viewport`() {
        val m = ChallengeTouchInjector.CoordinateMapping(
            viewWidthPx = 0f, viewHeightPx = 0f,
            visualViewportWidth = 0f, visualViewportHeight = 0f
        )
        assertFalse(m.isUsable)
    }

    // ── 布局稳定性判据 ──────────────────────────────────────

    @Test
    fun `layout stability tolerates sub pixel drift but rejects frame resize`() {
        val a = WidgetBox(16f, 354f, 300f, 65f)
        assertTrue(CloudflareChallengeSolver.isLayoutStable(a, a.copy(left = 16.8f)))
        // 300 -> 288 是窄屏重排，必须判不稳定（否则点击落在旧几何上）
        assertFalse(CloudflareChallengeSolver.isLayoutStable(a, a.copy(width = 288f)))
        assertFalse(CloudflareChallengeSolver.isLayoutStable(a, null))
        assertFalse(CloudflareChallengeSolver.isLayoutStable(null, a))
    }

    // ── 动作梯度 ────────────────────────────────────────────

    @Test
    fun `action gradient waits for widget to settle before first click`() {
        val firstClickTick = CloudflareChallengeSolver.ticksFor(CloudflareChallengeSolver.MIN_SETTLE_MS)
        for (tick in 0 until firstClickTick) {
            assertEquals("tick=$tick 必须纯等", ChallengeAction.SCAN, CloudflareChallengeSolver.actionForTick(tick))
        }
        assertEquals(ChallengeAction.TOUCH_LABEL, CloudflareChallengeSolver.actionForTick(firstClickTick))
        // 静置窗口必须覆盖实测的 5s 成功点
        assertTrue(CloudflareChallengeSolver.MIN_SETTLE_MS >= 5_000L)
    }

    @Test
    fun `action gradient observes for eight seconds after every click`() {
        val gapTicks = CloudflareChallengeSolver.ticksFor(CloudflareChallengeSolver.CLICK_OBSERVE_MS)
        val firstClickTick = CloudflareChallengeSolver.ticksFor(CloudflareChallengeSolver.MIN_SETTLE_MS)
        // 从第一次点击到第二次点击，中间必须全是 SCAN
        for (tick in firstClickTick + 1 until firstClickTick + gapTicks) {
            assertEquals(
                "tick=$tick 落在观察窗内，不得点击",
                ChallengeAction.SCAN,
                CloudflareChallengeSolver.actionForTick(tick)
            )
        }
        // 观察窗至少 8s（实测点击到签发最长 8s）
        assertTrue(CloudflareChallengeSolver.CLICK_OBSERVE_MS >= 8_000L)
    }

    @Test
    fun `action gradient never targets widget center`() {
        // 反例回归：控件正中（150,32）实测永远无效且打断握手，梯度里不得再出现
        for (tick in 0..80) {
            val action = CloudflareChallengeSolver.actionForTick(tick)
            assertTrue(
                "tick=$tick 出现了未定义动作之外的点击型",
                action == ChallengeAction.SCAN ||
                    action == ChallengeAction.TOUCH_LABEL ||
                    action == ChallengeAction.JS_CLICK_CHECKBOX ||
                    action == ChallengeAction.RELOAD ||
                    action == ChallengeAction.GIVE_UP
            )
        }
    }

    @Test
    fun `action gradient keeps observing more than clicking`() {
        var clicks = 0
        var scans = 0
        for (tick in 0..40) {
            val action = CloudflareChallengeSolver.actionForTick(tick)
            if (CloudflareChallengeSolver.isClickAction(action)) clicks++
            if (action == ChallengeAction.SCAN) scans++
        }
        assertTrue("观察轮必须远多于点击轮: scans=$scans clicks=$clicks", scans > clicks * 2)
        assertTrue("仍须保留多次点击重试: clicks=$clicks", clicks >= 2)
    }

    @Test
    fun `action gradient ends with give up`() {
        assertTrue(CloudflareChallengeSolver.actionForTick(80) == ChallengeAction.GIVE_UP)
        // 放弃点在两轮点击 + 观察之后，不会太早也不会无限拖
        assertTrue(CloudflareChallengeSolver.actionForTick(30) != ChallengeAction.GIVE_UP)
    }

    @Test
    fun `click budget is a small hard cap`() {
        // 实测两轮点击即过盾；超过 4 次说明坐标或时序错了，继续点只会打断握手
        assertTrue(CloudflareChallengeSolver.MAX_CLICK_ATTEMPTS in 2..6)
    }

    @Test
    fun `isClickAction classifies only real click actions`() {
        assertTrue(CloudflareChallengeSolver.isClickAction(ChallengeAction.TOUCH_LABEL))
        assertTrue(CloudflareChallengeSolver.isClickAction(ChallengeAction.JS_CLICK_CHECKBOX))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.SCAN))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.RELOAD))
        assertFalse(CloudflareChallengeSolver.isClickAction(ChallengeAction.GIVE_UP))
    }

    // ── 命中点推导 ───────────────────────────────────────────

    @Test
    fun `tap point for touch derives from label band center`() {
        val probe = CloudflareChallengeSolver.parseProbe(
            "v3;iw=412;ih=915;t|siframe|16.00|354.00|300.00|65.00"
        )
        val pt = CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.TOUCH_LABEL, 0)
        assertNotNull(pt)
        assertEquals(90f, pt!!.first, 0.01f)
        assertEquals(386.5f, pt.second, 0.01f)
    }

    @Test
    fun `non touch actions produce no tap point`() {
        val probe = CloudflareChallengeSolver.parseProbe(
            "v3;iw=412;ih=915;t|siframe|16.00|354.00|300.00|65.00"
        )
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.SCAN))
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.RELOAD))
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.JS_CLICK_CHECKBOX))
        assertNull(CloudflareChallengeSolver.tapPoint(probe, ChallengeAction.GIVE_UP))
    }

    @Test
    fun `no target means no tap point`() {
        assertNull(
            CloudflareChallengeSolver.tapPoint(ChallengeProbe.NONE, ChallengeAction.TOUCH_LABEL)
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

    @Test
    fun `tap gap gate stays at human rhythm`() {
        assertTrue(ChallengeTouchInjector.MIN_TAP_GAP_MS in 250L..400L)
    }

    // ── 脚本内容 ─────────────────────────────────────────────

    @Test
    fun `shadow hook captures closed roots and is idempotent`() {
        assertTrue("必须钩 attachShadow", CF_SHADOW_HOOK_JS.contains("attachShadow"))
        assertTrue("必须记录 root 引用", CF_SHADOW_HOOK_JS.contains("__ffCFRoots"))
        assertTrue("必须幂等", CF_SHADOW_HOOK_JS.contains("__ffShadowHooked"))
        // 只记录、不改行为：不得出现阻止原始调用的 return false
        assertFalse(CF_SHADOW_HOOK_JS.contains("return false"))
    }

    @Test
    fun `probe script reports v3 and reads both shadow and light dom`() {
        assertTrue(CF_PROBE_JS.contains("'v3'"))
        assertTrue("必须遍历影子根", CF_PROBE_JS.contains("__ffCFRoots"))
        assertTrue("必须保留 light DOM 兜底", CF_PROBE_JS.contains("querySelectorAll('iframe')"))
        assertTrue("必须回传 visualViewport", CF_PROBE_JS.contains("visualViewport"))
        assertTrue("必须回传 host 回退", CF_PROBE_JS.contains("'host'"))
        assertTrue("必须识别 cf-turnstile / data-sitekey 容器", CF_PROBE_JS.contains("cf-turnstile"))
        // 只读：不得出现写 DOM 或点击的调用
        assertFalse(CF_PROBE_JS.contains(".click("))
        assertFalse(CF_PROBE_JS.contains("innerHTML="))
    }

    @Test
    fun `fingerprint script neutralises webdriver and is idempotent`() {
        assertTrue(CF_FINGERPRINT_JS.contains("webdriver"))
        assertTrue("必须用 defineProperty 而非直接赋值", CF_FINGERPRINT_JS.contains("defineProperty"))
        assertTrue("必须幂等，避免重复注入改值", CF_FINGERPRINT_JS.contains("__ffFp"))
        assertTrue(CF_FINGERPRINT_JS.contains("WebGLRenderingContext"))
        assertTrue(CF_FINGERPRINT_JS.contains("hardwareConcurrency"))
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

    /**
     * 2026-12 模拟器实测：`cf_clearance` 在零点击时签发，页面仍停在 "Just a moment..."，
     * 求解器只在 LOCKDOWN 轮询直到软截止判 FAILED。clearance 落地后必须主动 reload。
     */
    @Test
    fun `clearance issued reloads page to exchange for content`() {
        val delay = CloudflareChallengeSolver.CLEARANCE_RELOAD_DELAY_MS
        val max = CloudflareChallengeSolver.MAX_CLEARANCE_RELOADS
        assertTrue("clearance 后需要等 CookieManager 落盘", delay >= 300L)
        assertTrue("clearance 后允许至少一次 reload", max >= 1)
        // 2026-12 模拟器端到端实测：clearance 后 600ms 就 reload，第一次 reload 尚未完成
        // （onPageLoaded 约 1.8s 后才回来）→ 日志 `reloading (1)` → `reloading (2)` 双重重载；
        // 现改为 900ms 且预算 1 次：换内容只需要一次重载。
        assertTrue("延迟需避开首次 reload 完成窗口(实测 ~1.8s)", delay >= 900L)
        assertEquals("clearance 换内容只做一次 reload", 1, max)
        // 未观测到 clearance：不重载
        assertFalse(CloudflareChallengeSolver.shouldReloadAfterClearance(null, 0))
        // 刚观测到还没到延迟：不重载
        assertFalse(CloudflareChallengeSolver.shouldReloadAfterClearance(0L, 0))
        assertFalse(CloudflareChallengeSolver.shouldReloadAfterClearance(delay - 1, 0))
        // 到点且未超预算：重载
        assertTrue(CloudflareChallengeSolver.shouldReloadAfterClearance(delay, 0))
        assertTrue(CloudflareChallengeSolver.shouldReloadAfterClearance(delay + 500, 0))
        // 用完重载预算后停止，避免无限 reload 循环
        assertFalse(CloudflareChallengeSolver.shouldReloadAfterClearance(delay + 500, max))
        assertFalse(CloudflareChallengeSolver.shouldReloadAfterClearance(Long.MAX_VALUE, max + 1))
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
