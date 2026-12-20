package com.furflix.app.data.remote

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文档导航头必须与实测 FA/Edge 流量一致（2026-12 实测，见 FurHeaders 类注释）：
 *  - `Accept` 含 signed-exchange 末项；
 *  - 首次导航 `sec-fetch-site: none`，站内跳转 `same-origin`；
 *  - 文档导航不发 `priority`（Edge 154 实测未发）；
 *  - 响应 `Accept-Ch`/`Critical-Ch` 点名的九项 Client Hint 必须齐全。
 */
class FurHeadersTest {

    private fun docRequest(sameSite: Boolean = false): Request =
        Request.Builder()
            .url("https://www.furaffinity.net/")
            .also { FurHeaders.applyDocumentHints(it, sameSiteNavigation = sameSite) }
            .build()

    @Test
    fun documentAcceptMatchesChromiumNavigationForm() {
        val accept = docRequest().header("accept")
        assertNotNull(accept)
        assertTrue(
            "Accept 末项应为 signed-exchange: $accept",
            accept!!.endsWith("application/signed-exchange;v=b3;q=0.7")
        )
        assertTrue("Accept 应含 image/apng", accept.contains("image/apng"))
    }

    @Test
    fun documentNavigationSendsNoneByDefaultAndSameOriginExplicitly() {
        assertEquals("none", docRequest(sameSite = false).header("sec-fetch-site"))
        assertEquals("same-origin", docRequest(sameSite = true).header("sec-fetch-site"))
    }

    @Test
    fun documentNavigationDoesNotSendPriority() {
        assertNull(
            "Edge 154 文档导航实测不发 priority，硬写反而是特征",
            docRequest().header("priority")
        )
    }

    @Test
    fun documentEmitsAllNineClientHintsRequestedByAcceptCh() {
        val req = docRequest()
        val required = listOf(
            "sec-ch-ua",
            "sec-ch-ua-mobile",
            "sec-ch-ua-platform",
            "sec-ch-ua-platform-version",
            "sec-ch-ua-model",
            "sec-ch-ua-full-version",
            "sec-ch-ua-full-version-list",
            "sec-ch-ua-arch",
            "sec-ch-ua-bitness"
        )
        for (h in required) {
            assertNotNull("缺少 FA Accept-Ch 点名的 $h", req.header(h))
        }
        val major = UserAgent.chromiumMajorVersion()
        assertEquals("\"$major.0.0.0\"", req.header("sec-ch-ua-full-version"))
        assertTrue(
            "full-version-list 应含同版本 Chromium: ${req.header("sec-ch-ua-full-version-list")}",
            req.header("sec-ch-ua-full-version-list")!!.contains("\"Chromium\";v=\"$major.0.0.0\"")
        )
        assertTrue(req.header("sec-ch-ua-arch")!! in setOf("\"arm\"", "\"x86\"", "\"mips\""))
        assertTrue(req.header("sec-ch-ua-bitness")!! in setOf("\"32\"", "\"64\""))
    }

    @Test
    fun formHintsKeepOriginAndDropSecFetchUser() {
        val req = Request.Builder()
            .url("https://www.furaffinity.net/login/")
            .also { FurHeaders.applyFormHints(it) }
            .build()
        assertEquals(FurAffinityScraper.FA_BASE, req.header("origin"))
        assertNull(req.header("sec-fetch-user"))
        assertEquals("same-origin", req.header("sec-fetch-site"))
        assertNotNull(req.header("sec-ch-ua-full-version"))
        assertNotNull(req.header("sec-ch-ua-bitness"))
    }

    @Test
    fun imageHintsGetHighEntropyHintsAndKeepPriority() {
        val req = Request.Builder()
            .url("https://t.furaffinity.net/1@400-1.jpg")
            .also { FurHeaders.applyImageHints(it, sameSite = true) }
            .build()
        assertEquals("same-site", req.header("sec-fetch-site"))
        assertEquals("i", req.header("priority"))
        assertNotNull(req.header("sec-ch-ua-full-version-list"))
        assertNotNull(req.header("sec-ch-ua-arch"))
    }

    @Test
    fun browserProfileIsSelfConsistent() {
        val p = FurHeaders.browserProfile()
        assertTrue("画像必须自洽: $p", p.isSelfConsistent())
        assertFalse(p.secChUa().contains("Google Chrome"))
    }
}
