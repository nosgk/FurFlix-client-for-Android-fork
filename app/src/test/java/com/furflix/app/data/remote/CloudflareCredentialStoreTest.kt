package com.furflix.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 已验证请求头快照（弱网下复用有效 CF 凭证）。
 *
 * 核心不变量：
 *  - 只收录 CF 系 cookie（会话/consent cookie 不冻结在快照里）；
 *  - 快照只在复用窗口内生效，过期必须回到现取（避免用过期 clearance 死撑）；
 *  - 登出/换账号必须清空（旧凭证不代表当前身份）。
 */
class CloudflareCredentialStoreTest {

    private val ua = "Mozilla/5.0 (Linux; Android 14; Pixel) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"

    @Test
    fun `capture keeps only cf cookies and exposes ua`() {
        CloudflareCredentialStore.resetForTest()
        CloudflareCredentialStore.capture(
            userAgent = ua,
            runtimeCookies = mapOf(
                "cf_clearance" to "clearance-1",
                "__cf_bm" to "bm-1",
                "a" to "auth-a",
                "FCCDCF" to "consent"
            ),
            atMs = 1_000L
        )

        val fresh = CloudflareCredentialStore.fresh(nowMs = 1_000L)
        assertEquals(setOf("cf_clearance"), fresh?.cfCookies?.keys)
        assertEquals("clearance-1", CloudflareCredentialStore.cfCookies(1_000L)["cf_clearance"])
        assertEquals(ua, CloudflareCredentialStore.validUserAgent(1_000L))
        CloudflareCredentialStore.resetForTest()
    }

    @Test
    fun `snapshot expires after reuse ttl`() {
        CloudflareCredentialStore.resetForTest()
        CloudflareCredentialStore.capture(ua, mapOf("cf_clearance" to "c"), atMs = 5_000L)

        assertTrue(CloudflareCredentialStore.cfCookies(5_000L + CloudflareCredentialStore.REUSE_TTL_MS).isNotEmpty())
        assertTrue(CloudflareCredentialStore.cfCookies(5_000L + CloudflareCredentialStore.REUSE_TTL_MS + 1).isEmpty())
        assertNull(
            CloudflareCredentialStore.validUserAgent(5_000L + CloudflareCredentialStore.REUSE_TTL_MS + 1)
        )
        CloudflareCredentialStore.resetForTest()
    }

    @Test
    fun `capture without cf cookies keeps previous snapshot`() {
        CloudflareCredentialStore.resetForTest()
        CloudflareCredentialStore.capture(ua, mapOf("cf_clearance" to "c1"), atMs = 1_000L)
        CloudflareCredentialStore.capture(ua, mapOf("a" to "auth-a"), atMs = 2_000L)

        // 没有 CF cookie 的"通过"不应把上一份仍有效的凭证清掉
        assertEquals("c1", CloudflareCredentialStore.cfCookies(2_000L)["cf_clearance"])
        CloudflareCredentialStore.resetForTest()
    }

    @Test
    fun `clear drops snapshot on logout`() {
        CloudflareCredentialStore.resetForTest()
        CloudflareCredentialStore.capture(ua, mapOf("cf_clearance" to "c1"), atMs = 1_000L)
        CloudflareCredentialStore.clear()

        assertTrue(CloudflareCredentialStore.cfCookies(1_000L).isEmpty())
        assertNull(CloudflareCredentialStore.validUserAgent(1_000L))
        CloudflareCredentialStore.resetForTest()
    }
}
