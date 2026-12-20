package com.furflix.app.data.remote

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 压缩链的回归防线（2026-12 实测驱动）。
 *
 * 实测 `https://www.furaffinity.net/` 对不同 `Accept-Encoding` 的应答：
 *
 * | 请求 | Content-Encoding |
 * | --- | --- |
 * | `br` | `br` |
 * | `br,gzip` | `br` |
 * | `gzip, br` | `br` |
 * | `gzip, deflate, br, zstd` | `br` |
 * | 不含 br（如只有 `gzip`） | `gzip` |
 *
 * 只要列表里出现 br 服务端就回 br，所以「能解 br」是启用它的硬前提；而 FA 也可能
 * 回 gzip，因此解压链必须同时覆盖两种。这些断言防的是两类事故：
 *  - 有人把拦截器换成只解 br 的实现 -> gzip 正文变乱码；
 *  - 有人把拦截器摆到 CF 判定外层 -> `peekBody` 读到压缩字节，挑战/限流识别失效。
 */
class CompressionTest {

    @Test
    fun `chain advertises br and gzip (and zstd when native codec available)`() {
        val expected = if (Compression.isZstdAvailable) "zstd,br,gzip" else "br,gzip"
        assertEquals(expected, Compression.advertisedEncodings())
        assertTrue(Compression.supportsBrotli())
        assertEquals(Compression.isZstdAvailable, Compression.supportsZstd())
    }

    @Test
    fun `chain keeps gzip alongside brotli`() {
        assertTrue("只解 br 的链会让 gzip 响应变成乱码", Compression.supportsGzip())
    }

    @Test
    fun `install accepts gzip response and strips content headers`() {
        val client = OkHttpClient.Builder()
            .also { Compression.install(it) }
            .addInterceptor { chain ->
                val request = chain.request()
                val gzipped = gzip("hello-gzip")
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .header("Content-Encoding", "gzip")
                    .header("Content-Length", gzipped.size.toString())
                    .body(gzipped.toResponseBody())
                    .build()
            }
            .build()

        client.newCall(Request.Builder().url("https://example.invalid/").build()).execute().use { resp ->
            assertEquals("hello-gzip", resp.body.string())
            assertNull("解压后必须摘掉 Content-Encoding", resp.header("Content-Encoding"))
            assertNull("解压后长度不再可信，必须摘掉 Content-Length", resp.header("Content-Length"))
        }
    }

    @Test
    fun `install accepts brotli response and strips content headers`() {
        // Pre-generated Brotli of "brotli-fixture: hello-brotli" (deterministic fixture, no encoder needed at test time).
        val compressed = base64("iw2AYnJvdGxpLWZpeHR1cmU6IGhlbGxvLWJyb3RsaQM=")
        val client = OkHttpClient.Builder()
            .also { Compression.install(it) }
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .header("Content-Encoding", "br")
                    .header("Content-Length", compressed.size.toString())
                    .body(compressed.toResponseBody())
                    .build()
            }
            .build()

        client.newCall(Request.Builder().url("https://example.invalid/").build()).execute().use { resp ->
            assertEquals("brotli-fixture: hello-brotli", resp.body.string())
            assertNull("解压后必须摘掉 Content-Encoding", resp.header("Content-Encoding"))
            assertNull("解压后长度不再可信，必须摘掉 Content-Length", resp.header("Content-Length"))
        }
    }

    @Test
    fun `install twice does not stack duplicate compression interceptors`() {
        val builder = OkHttpClient.Builder()
        Compression.install(builder)
        Compression.install(builder)
        assertEquals(1, builder.interceptors().count { it is okhttp3.CompressionInterceptor })
    }

    @Test
    fun `installed client sends br and gzip in accept-encoding`() {
        var seen: String? = null
        val client = OkHttpClient.Builder()
            .also { Compression.install(it) }
            .addInterceptor { chain ->
                seen = chain.request().header("Accept-Encoding")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody())
                    .build()
            }
            .build()

        client.newCall(Request.Builder().url("https://example.invalid/").build()).execute().use { }

        assertNotNull("压缩链必须自己接管 Accept-Encoding", seen)
        assertTrue("声明里必须含 br: $seen", seen!!.contains("br"))
        assertTrue("声明里必须含 gzip: $seen", seen!!.contains("gzip"))
    }

    private fun gzip(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private fun base64(value: String): ByteArray = java.util.Base64.getDecoder().decode(value)
}
