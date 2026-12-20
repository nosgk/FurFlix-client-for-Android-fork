package com.furflix.app.data.remote

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * CF 拦截特征判定的回归样本（2026-10-07 浏览器实测校准）：
 * FA 登录页正常状态就带 Turnstile 组件与 challenges.cloudflare.com 脚本，
 * 这些绝不能当挑战特征——否则登录链路会被自己误判成挑战而拒绝放行。
 */
class CloudflareChallengeTest {

    private val loginPageNormalHtml = """
        <html><head><title>System Login -- Fur Affinity [dot] net</title>
        <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit"></script>
        </head><body>
        <div class="cf-turnstile" data-sitekey="0x4AAAAAABl0FuBaPYQlKnEi"></div>
        <input name="cf-turnstile-response" value="0.tfGwAAAA...">
        <input name="name"><input name="pass">
        </body></html>
    """.trimIndent()

    private val interstitialHtml = """
        <html><head><title>Just a moment...</title></head>
        <body><script>window._cf_chl_opt = {cvId: '3'};</script>
        <script src="/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1?ray=abc"></script>
        <div id="challenge-form">Verifying you are human</div></body></html>
    """.trimIndent()

    private val errorDetailsHtml = """
        <html><head><title>Error 1020 | Fur Affinity [dot] net</title></head>
        <body>
        <div class="cf-error-details">
            <h1>Error 1020 — Access denied (Ray ID: 8f3a1b2c9d4e5f60)</h1>
            <p>This website is using a security service to protect itself from online attacks.
            The action you just performed triggered the security solution. There are several
            actions that could trigger this block including submitting a certain word or phrase,
            a SQL command or malformed data.</p>
        </div>
        </body></html>
    """.trimIndent()

    @Test
    fun `interstitial challenge page is detected`() {
        assertTrue(isCloudflareChallenge(403, interstitialHtml))
        assertTrue(isCloudflareChallenge(503, interstitialHtml))
        // 挑战骨架经 meta-refresh 回放时可能以 200 呈现
        assertTrue(isCloudflareChallenge(200, interstitialHtml))
    }

    @Test
    fun `cf error page is a block, not a solvable challenge`() {
        // 1015 限流 / 1020 拒绝这类错误页人工验证通不过：绝不能当挑战弹验证框，
        // 否则用户被困在永远无法完成的验证界面（"安全检查误拦"）。
        assertFalse(isCloudflareChallenge(403, errorDetailsHtml))
        assertTrue(isCloudflareBlock(403, errorDetailsHtml))
        assertTrue(isCloudflareBlock(503, errorDetailsHtml))
        // 2xx 且带该词条多为正常页面正文偶然提及，不判为封禁
        assertEquals(CloudflareVerdict.NONE, classifyCloudflare(200, errorDetailsHtml))
    }

    @Test
    fun `normal login page with turnstile is NOT a challenge`() {
        assertFalse(isCloudflareChallenge(200, loginPageNormalHtml))
    }

    @Test
    fun `plain content page is not a challenge`() {
        assertFalse(
            isCloudflareChallenge(
                200,
                "<html><head><title>Browse</title></head><body><figure id=\"sid-1\">art</figure></body></html>"
            )
        )
    }

    @Test
    fun `user content that merely mentions the phrases is not a challenge`() {
        // 扫正文会把这类正常页面误判成挑战——用户侧表现就是"浏览中莫名弹出安全检查"，
        // 而且弹出的 WebView 加载的是正常页面，看起来"根本不是真正的 CF 检查"。
        val journal = "<html><head><title>My journal -- Fur Affinity [dot] net</title></head><body>" +
            "<div class=\"journal-body\"><p>I kept getting &quot;Just a moment...&quot; and " +
            "&quot;Checking your browser&quot; pages all day while browsing, and the site asked me " +
            "to prove I am human before letting me in. Very annoying.</p></div></body></html>"
        assertTrue(journal.length > 200)
        assertFalse(isCloudflareChallenge(200, journal))
    }

    @Test
    fun `cf challenge platform script alone is not a challenge marker`() {
        // CF 会在正常页面注入该脚本（Turnstile 等），它是脚本路径而非挑战页判据
        val normalWithCfScript = "<html><head><title>Browse -- Fur Affinity [dot] net</title>" +
            "<script src=\"/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1?ray=abc\"></script>" +
            "</head><body><figure id=\"sid-1\">art</figure></body></html>"
        assertFalse(isCloudflareChallenge(200, normalWithCfScript))
    }

    @Test
    fun `short or empty responses are never treated as challenges`() {
        assertFalse(isCloudflareChallenge(403, ""))
        assertFalse(isCloudflareChallenge(403, "<html>403</html>"))
        assertFalse(isCloudflareChallenge(503, "Just a moment"))
    }

    // ── 2026-11-26 重构回归样本 ──────────────────────────────────────

    @Test
    fun `rate limit page titled attention required is BLOCK not CHALLENGE`() {
        // CF 1015 限流页标题恰是 "Attention Required! | Cloudflare"，正文带
        // cf-error-details。旧版标题判定先于封禁判定 → 弹一个永远过不去的验证框，
        // 用户重试再弹，就是"浏览时发癫一样不停弹网页"的根因。
        val rateLimitHtml = """
            <html><head><title>Attention Required! | Cloudflare</title></head>
            <body><div class="cf-error-details"><h1>Error 1015</h1>
            <p>You are performing too many requests.</p></div>
            <p>${"x".repeat(250)}</p></body></html>
        """.trimIndent()
        assertEquals(CloudflareVerdict.BLOCK, classifyCloudflare(429, rateLimitHtml))
        assertFalse(isCloudflareChallenge(429, rateLimitHtml))
    }

    @Test
    fun `cf mitigated header is authoritative`() {
        // Cf-Mitigated 是 CF 自己的判决响应头，优先于 HTML 启发式判定。
        // block 头即使页面长得像挑战页也按封禁处理（防误弹验证框）。
        val trickyHtml = """
            <html><head><title>Just a moment...</title></head>
            <body><div class="cf-error-details">Access denied</div>
            <p>${"x".repeat(250)}</p></body></html>
        """.trimIndent()
        assertEquals(CloudflareVerdict.BLOCK, classifyCloudflare(403, trickyHtml, "block"))
        assertEquals(CloudflareVerdict.CHALLENGE, classifyCloudflare(503, errorDetailsHtml, "challenge"))
        // 正常页带无关头取值时不影响启发式判定
        assertEquals(CloudflareVerdict.NONE, classifyCloudflare(200, loginPageNormalHtml, "none"))
    }

    @Test
    fun `localized interstitial title is CHALLENGE`() {
        val cnInterstitial =
            "<html><head><title>\u8bf7\u7a0d\u5019...</title></head>" +
                "<body><p>${"x".repeat(250)}</p></body></html>"
        assertEquals(CloudflareVerdict.CHALLENGE, classifyCloudflare(403, cnInterstitial))
    }

    @Test
    fun `acquireAndAwait coalesces concurrent callers into single flight`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            var now = 10_000L
            CloudflareGate.clockMs = { now }
            val launches = AtomicInteger(0)
            CloudflareGate.silentLauncher = { launches.incrementAndGet() }

            val first = async(start = CoroutineStart.UNDISPATCHED) {
                CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 9_500L)
            }
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 9_600L)
            }
            assertEquals(1, launches.get())
            CloudflareGate.resolve()
            assertTrue(first.await())
            assertTrue(second.await())
            assertEquals(1, CloudflareGate.clearanceEpoch.value)
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `post-flight grace reuses clearance without relaunching`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            var now = 10_000L
            CloudflareGate.clockMs = { now }
            val launches = AtomicInteger(0)
            CloudflareGate.silentLauncher = {
                launches.incrementAndGet()
                CloudflareGate.resolve()
            }

            assertTrue(CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 9_000L))
            assertEquals(1, launches.get())

            // 请求在通过前发出但稍晚返回：直接复用新凭证，不再重拉验证
            assertTrue(CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 9_500L))
            // 宽限窗口内抵达的同批请求也直接复用
            now = 11_000L
            assertTrue(CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 11_000L))
            assertEquals(1, launches.get())
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `cancel enters cooldown window and unblocks after expiry`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            var now = 10_000L
            CloudflareGate.clockMs = { now }
            val launches = AtomicInteger(0)
            CloudflareGate.silentLauncher = { launches.incrementAndGet() }

            val flight = async(start = CoroutineStart.UNDISPATCHED) {
                CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = 9_500L)
            }
            CloudflareGate.cancel()
            assertFalse(flight.await())
            assertTrue(CloudflareGate.isCoolingDown())

            now += 1_000L
            assertFalse(CloudflareGate.acquireAndAwait("https://www.furaffinity.net/", requestStartedAtMs = now))
            assertEquals(1, launches.get())

            now = 10_000L + CloudflareGate.INTERACTIVE_CANCEL_COOLDOWN_MS + 1L
            assertFalse(CloudflareGate.isCoolingDown())
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `silent-only flight fails without entering interactive phase`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            CloudflareGate.silentLauncher = { CloudflareGate.promoteToInteractive() }
            val ok = CloudflareGate.acquireAndAwait(
                url = "https://t.furaffinity.net/example.jpg",
                allowInteractive = false
            )
            assertFalse(ok)
            assertTrue(CloudflareGate.phase.value is CloudflareGatePhase.Idle)
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    // ------------------------------------------------ 弱网：失败冷却（连续 2 次、固定 20s）/ 断网短路

    @Test
    fun `cf retry windows stay within the silent-await budget`() {
        // 2026-12 自动求解上线后回暖预算：冷却/复用窗口仍不超 30s，
        // 与 Gate 的仅静默等待上限（30s，覆盖静默验证器 22s + UA 读回）对齐
        assertTrue(CloudflareGate.INTERACTIVE_CANCEL_COOLDOWN_MS <= 30_000L)
        assertTrue(CloudflareGate.FAILURE_COOLDOWN_MS <= 30_000L)
        assertTrue(CloudflareGate.LATE_RESPONSE_REUSE_MS <= 30_000L)
    }

    @Test
    fun `cooldown starts only after two consecutive failures`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            var now = 1_000L
            CloudflareGate.clockMs = { now }
            CloudflareGate.silentLauncher = { /* 静默验证悬置，由 promote 触发失败 */ }

            // 第一次失败：按旧语义不进入冷却
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                CloudflareGate.acquireAndAwait(
                    url = "https://t.furaffinity.net/example.jpg",
                    allowInteractive = false
                )
            }
            CloudflareGate.promoteToInteractive()
            assertFalse(first.await())
            assertFalse(CloudflareGate.isCoolingDown())

            // 连续第二次失败：进入固定 20s 冷却
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                CloudflareGate.acquireAndAwait(
                    url = "https://t.furaffinity.net/example.jpg",
                    allowInteractive = false
                )
            }
            CloudflareGate.promoteToInteractive()
            assertFalse(second.await())
            assertTrue(CloudflareGate.isCoolingDown())

            now += CloudflareGate.FAILURE_COOLDOWN_MS - 1
            assertTrue(CloudflareGate.isCoolingDown())
            now += 1
            assertFalse(CloudflareGate.isCoolingDown())
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `offline network skips verification flight`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            val launches = AtomicInteger(0)
            CloudflareGate.silentLauncher = { launches.incrementAndGet() }
            CloudflareGate.networkAvailable = { false }

            assertFalse(
                CloudflareGate.acquireAndAwait(
                    url = "https://www.furaffinity.net/",
                    allowInteractive = true
                )
            )
            assertEquals("断网时不得拉起验证 WebView", 0, launches.get())
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `verification success resets consecutive failure counter`() = runBlocking {
        CloudflareGate.resetForTest()
        try {
            var now = 1_000L
            CloudflareGate.clockMs = { now }
            CloudflareGate.silentLauncher = { CloudflareGate.promoteToInteractive() }

            // 连续两次失败 → 冷却
            repeat(2) {
                CloudflareGate.acquireAndAwait(
                    url = "https://t.furaffinity.net/a.jpg",
                    allowInteractive = false
                )
            }
            assertTrue(CloudflareGate.isCoolingDown())

            // 冷却结束后成功通过：失败计数清零、冷却清空
            now += CloudflareGate.FAILURE_COOLDOWN_MS
            CloudflareGate.silentLauncher = { CloudflareGate.resolve() }
            assertTrue(
                CloudflareGate.acquireAndAwait(
                    url = "https://www.furaffinity.net/",
                    allowInteractive = true
                )
            )
            assertFalse(CloudflareGate.isCoolingDown())

            // 计数已清零：越过凭证复用宽限后再单独失败一次，不应触发冷却
            now += CloudflareGate.LATE_RESPONSE_REUSE_MS + 1
            CloudflareGate.silentLauncher = { CloudflareGate.promoteToInteractive() }
            assertFalse(
                CloudflareGate.acquireAndAwait(
                    url = "https://t.furaffinity.net/a.jpg",
                    allowInteractive = false
                )
            )
            assertFalse(CloudflareGate.isCoolingDown())
        } finally {
            CloudflareGate.resetForTest()
        }
    }

    @Test
    fun `simplified chinese security verification title is detected as challenge`() {
        val cnInterstitialHtml = """
            <!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8"><title>正在进行安全验证</title></head>
            <body><div id="challenge-stage"><p>请完成以下操作，验证您是真人。www.furaffinity.net 需要先检查您的连接安全性。</p></div>
            <script src="/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1?ray=a61a1bc8f8a43f16"></script></body></html>
        """.trimIndent()
        assertTrue(cnInterstitialHtml.length >= 200)
        assertTrue(isCloudflareChallenge(403, cnInterstitialHtml))
        assertTrue(isCloudflareChallenge(200, cnInterstitialHtml))
        assertTrue(CF_PASS_CHECK_JS.contains("\\u6b63\\u5728\\u8fdb\\u884c\\u5b89\\u5168\\u9a8c\\u8bc1"))
    }

    @Test
    fun `extractCfClearanceValue and isFreshCfClearance distinguish stale from newly issued cookies`() {
        val header = "a=abc; cf_clearance=token_v1.xyz; b=def"
        assertEquals("token_v1.xyz", extractCfClearanceValue(header))
        assertEquals(null, extractCfClearanceValue("a=abc; b=def"))
        assertEquals(null, extractCfClearanceValue(null))

        // Unchanged pre-existing expired clearance must NOT count as fresh
        assertFalse(isFreshCfClearance(initialValue = "token_v1.xyz", currentValue = "token_v1.xyz"))
        assertFalse(isFreshCfClearance(initialValue = "token_v1.xyz", currentValue = null))
        // Newly issued or rotated clearance counts as fresh
        assertTrue(isFreshCfClearance(initialValue = "token_v1.xyz", currentValue = "token_v2.new"))
        assertTrue(isFreshCfClearance(initialValue = null, currentValue = "token_v1.xyz"))
    }

    @Test
    fun `isCloudflareChallengeUrl and pass check js avoid false challenge stalls`() {
        assertTrue(isCloudflareChallengeUrl("https://www.furaffinity.net/cdn-cgi/challenge-platform/h/b/orchestrate"))
        assertTrue(isCloudflareChallengeUrl("https://www.furaffinity.net/?__cf_chl_rt_tk=abc"))
        assertTrue(isCloudflareChallengeUrl("about:blank"))
        assertTrue(isCloudflareChallengeUrl(null))
        assertFalse(isCloudflareChallengeUrl("https://www.furaffinity.net/browse/"))

        // Narrowed pass-check must not stall on normal FA pages containing the word "checking"
        assertFalse(CF_PASS_CHECK_JS.contains("t.indexOf('checking')>=0"))
        assertTrue(CF_PASS_CHECK_JS.contains("t.indexOf('checking your browser')>=0"))
        assertTrue(CF_PASS_CHECK_JS.contains("fur affinity"))
    }
}
