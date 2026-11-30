package com.furflix.app.data.remote

import com.furflix.app.data.model.GalleryScrollAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cookie 合并策略(纯函数)—— K-001 回归锁定。
 *
 * 核心不变量:**运行时(CookieManager)签发的 CF 系 cookie 必须胜出**,
 * 会话快照中的同名旧值只能作回落,绝不能覆盖新值。
 * 违反即回到"验证通过后仍循环弹窗"的缺陷。
 */
class CookieMergerTest {

    private val cf = mapOf("cf_clearance" to "NEW-from-webview")
    private val session = mapOf("a" to "auth-a", "b" to "auth-b")

    // ---------------------------------------------------------------- K-001

    @Test
    fun `newly issued cf_clearance wins over stale session snapshot`() {
        val stale = mapOf("cf_clearance" to "OLD-from-login")

        val out = CookieMerger.merge(
            session = session + stale,
            runtime = cf,
        )

        assertTrue(
            "运行时新签发的 clearance 必须胜出",
            out.contains("cf_clearance=NEW-from-webview")
        )
        assertFalse(
            "快照中的旧值不得出现",
            out.contains("OLD-from-login")
        )
    }

    @Test
    fun `stale cf value is used only as fallback when runtime has none`() {
        val stale = mapOf("cf_clearance" to "OLD-from-login")

        val out = CookieMerger.merge(
            session = session + stale,
            runtime = emptyMap(),
        )

        assertTrue(
            "运行时缺失时回落快照值",
            out.contains("cf_clearance=OLD-from-login")
        )
    }

    @Test
    fun `session auth cookies remain authoritative`() {
        val out = CookieMerger.merge(
            session = session,
            runtime = cf + mapOf("a" to "runtime-a"),
        )

        // a 是非 CF 项,会话快照权威,运行时的同名值不覆盖
        assertTrue(out.contains("a=auth-a"))
        assertFalse(out.contains("a=runtime-a"))
        assertTrue(out.contains("cf_clearance=NEW-from-webview"))
    }

    // ---------------------------------------------------------------- 访客态

    @Test
    fun `guest mode falls back to full runtime cookies`() {
        val out = CookieMerger.merge(
            session = emptyMap(),
            runtime = cf + mapOf("FCCDCF" to "consent"),
        )

        assertTrue(out.contains("cf_clearance=NEW-from-webview"))
        assertTrue(out.contains("FCCDCF=consent"))
    }

    @Test
    fun `guest mode ignores session when empty`() {
        val out = CookieMerger.merge(session = emptyMap(), runtime = cf)
        assertFalse(out.contains("a="))
    }

    // ---------------------------------------------------------------- sfw

    @Test
    fun `forceNsfw true removes sfw`() {
        val out = CookieMerger.merge(
            session = session + mapOf("sfw" to "1"),
            runtime = cf,
            forceNsfw = true,
        )
        assertFalse(out.contains("sfw="))
    }

    @Test
    fun `forceNsfw false injects sfw=1`() {
        val out = CookieMerger.merge(
            session = session,
            runtime = cf,
            forceNsfw = false,
        )
        assertTrue(out.contains("sfw=1"))
    }

    @Test
    fun `forceNsfw null leaves sfw untouched`() {
        val out = CookieMerger.merge(
            session = session + mapOf("sfw" to "1"),
            runtime = cf,
            forceNsfw = null,
        )
        assertTrue(out.contains("sfw=1"))
    }

    // ---------------------------------------------------------------- 已验证快照回落（弱网）

    @Test
    fun `verified snapshot fills missing runtime cf cookies`() {
        val out = CookieMerger.merge(
            session = session,
            runtime = emptyMap(),
            verifiedCf = mapOf("cf_clearance" to "VERIFIED", "a" to "must-not-leak"),
        )

        // 弱网下运行时读不到 clearance 时，必须由已验证快照接住
        assertTrue(out.contains("cf_clearance=VERIFIED"))
        // 快照只收 CF 系键，非 CF 项不得混入
        assertFalse(out.contains("must-not-leak"))
    }

    @Test
    fun `verified snapshot beats stale session but never runtime`() {
        val out = CookieMerger.merge(
            session = session + mapOf("cf_clearance" to "SESSION-OLD"),
            runtime = mapOf("cf_clearance" to "RUNTIME-NEW"),
            verifiedCf = mapOf("cf_clearance" to "VERIFIED", "__cf_bm" to "bm-verified"),
        )

        assertTrue("运行时仍最权威", out.contains("cf_clearance=RUNTIME-NEW"))
        assertFalse(out.contains("SESSION-OLD"))
        assertFalse(out.contains("cf_clearance=VERIFIED"))
        // 运行时缺失的其它 CF 键由已验证快照补齐
        assertTrue(out.contains("__cf_bm=bm-verified"))
    }

    // ---------------------------------------------------------------- 脏键清理

    @Test
    fun `staleSessionKeys reports cf keys present in both`() {
        val stale = CookieMerger.staleSessionKeys(
            session = mapOf("cf_clearance" to "OLD", "a" to "auth"),
            runtime = mapOf("cf_clearance" to "NEW"),
        )
        assertEquals(setOf("cf_clearance"), stale)
    }

    @Test
    fun `staleSessionKeys is empty when runtime lacks cf cookies`() {
        val stale = CookieMerger.staleSessionKeys(
            session = mapOf("cf_clearance" to "OLD"),
            runtime = emptyMap(),
        )
        assertTrue(stale.isEmpty())
    }

    @Test
    fun `all cf cookie names are treated as cf family`() {
        CookieMerger.CF_COOKIE_NAMES.forEach { name ->
            val out = CookieMerger.merge(
                session = mapOf(name to "OLD"),
                runtime = mapOf(name to "NEW"),
            )
            assertTrue("$name 应被运行时覆盖", out.contains("$name=NEW"))
        }
    }

    // ---------------------------------------------------------------- 格式

    @Test
    fun `output is semicolon separated cookie header`() {
        val out = CookieMerger.merge(
            session = mapOf("a" to "1", "b" to "2"),
            runtime = cf,
        )
        val parts = out.split("; ").map { it.split("=")[0] }
        assertEquals(listOf("a", "b", "cf_clearance"), parts)
    }

    @Test
    fun `empty inputs produce empty header`() {
        assertEquals("", CookieMerger.merge(emptyMap(), emptyMap()))
    }

    // ---------------------------------------------------------------- slug & scroll anchor

    @Test
    fun `canonicalFaSlug normalizes user display variants`() {
        assertEquals("forgeofglass", FurSession.canonicalFaSlug("~Forge_ofGlass"))
        assertEquals("alef-gp", FurSession.canonicalFaSlug("Alef-GP"))
        assertEquals("mircea", FurSession.canonicalFaSlug(" @Mircea "))
    }

    @Test
    fun `GalleryScrollAnchor round trip and legacy integer decoding`() {
        val encoded = GalleryScrollAnchor(index = 18, offsetPx = 142, anchorId = "59123456").encode()
        val decoded = GalleryScrollAnchor.decode(encoded)
        assertEquals(GalleryScrollAnchor(index = 18, offsetPx = 142, anchorId = "59123456"), decoded)

        val legacy = GalleryScrollAnchor.decode("24")
        assertEquals(GalleryScrollAnchor(index = 24, offsetPx = 0, anchorId = null), legacy)
    }

    @Test
    fun `GalleryScrollAnchor resolveTarget follows anchorId across prepended items`() {
        val anchor = GalleryScrollAnchor(index = 3, offsetPx = 96, anchorId = "59123456")
        val ids = listOf("60000002", "60000001", "59123458", "59123457", "59123456", "59123455")
        val shifted = GalleryScrollAnchor.resolveTarget(
            anchor = anchor,
            submissionIds = ids,
            indexOffset = 1,
            totalCount = 7
        )
        assertEquals(5 to 0, shifted)

        val exact = GalleryScrollAnchor.resolveTarget(
            anchor = GalleryScrollAnchor(index = 5, offsetPx = 96, anchorId = "59123456"),
            submissionIds = ids,
            indexOffset = 1,
            totalCount = 7
        )
        assertEquals(5 to 96, exact)
    }
}
