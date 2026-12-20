package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import okhttp3.CompressionInterceptor
import okhttp3.Gzip
import okhttp3.OkHttpClient
import okhttp3.brotli.Brotli
import okhttp3.brotli.BrotliInterceptor
import okhttp3.zstd.Zstd
import okio.Buffer

/**
 * 压缩协商的唯一落点：为 OkHttp 降级/直连路径统一装配 `zstd + br + gzip`（原生 Zstd
 * 不可用时自动回落 `br + gzip`）解压链。
 *
 * ## 为什么把 Zstd 加入解压链
 *  - Cloudflare 边缘与现代 CDN 已广泛支持 `Content-Encoding: zstd`，在移动 ARM CPU 上
 *    Zstd 解压吞吐约为 Brotli 的 3–5 倍，且压缩率接近，可显著降低大型画廊/详情 HTML 的
 *    解析前 CPU 耗时；
 *  - 仍完整保留 `Brotli` 与 `Gzip`：FA 当前对含 `br` 的请求稳定回 `br`，不含 `br` 时回
 *    `gzip`，三套编码同链协商保证零乱码。
 *
 * ## 运行时自检降级
 * `okhttp-zstd` 依赖 `zstd-kmp` 原生库。初始化时用 9 字节空 Zstd 帧做一次真实解压自检：
 *  - 通过（Android 实机 arm64/x86_64 等）：启用 `CompressionInterceptor(Zstd, Brotli, Gzip)`；
 *  - 失败（极端 ABI 或无本地 DLL 的主机单测环境）：安全回落至官方 `BrotliInterceptor`
 *    (`br,gzip`)，绝不声明自己解不了的编码。
 *
 * ## 摆放位置的硬约束
 * 必须装在**应用拦截器链最内层**（排在 CF 判定、重试、节流之后）：外层 `peekBody()`
 * 读到的必须是**已解压文本**，否则 `isCloudflareChallenge` / `Error 503 -- Fur Affinity`
 * 正文检测会失效。
 *
 * 注意：Android 14+ 走 [HttpEngineTransport]（HTTP/3 QUIC）的请求由系统原生 Chromium C++
 * 栈透明处理 `Accept-Encoding: gzip, deflate, br` 与解压，不经过本拦截器。
 */
object Compression {

    /** 标准 9 字节空 Zstd 帧（Magic 0xFD2FB528 + Frame_Header + 0-byte Raw_Block + Last=1）。 */
    private val EMPTY_ZSTD_FRAME = byteArrayOf(
        0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(),
        0x20, 0x00, 0x01, 0x00, 0x00
    )

    /** 运行时校验原生 Zstd 解码器是否真实可用（单次求值后缓存）。 */
    val isZstdAvailable: Boolean by lazy {
        try {
            val source = Buffer().write(EMPTY_ZSTD_FRAME)
            Zstd.decompress(source).use { decompressed ->
                val sink = Buffer()
                while (decompressed.read(sink, 1024L) != -1L) {
                    // drain
                }
            }
            true
        } catch (t: Throwable) {
            AppLog.debug(
                "Compression",
                "Native zstd unavailable (${t.javaClass.simpleName}), falling back to br+gzip"
            )
            false
        }
    }

    /** 统一解压拦截器实例（与 OkHttp 降级路径与 HttpEngine 旁路共用）。 */
    internal val interceptor: CompressionInterceptor by lazy {
        if (isZstdAvailable) {
            CompressionInterceptor(Zstd, Brotli, Gzip)
        } else {
            BrotliInterceptor
        }
    }

    /**
     * 给构建器装上压缩解压链（幂等：重复调用不会叠加拦截器）。
     */
    fun install(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        val target = interceptor
        if (builder.interceptors().none { it === target || it is CompressionInterceptor }) {
            builder.addInterceptor(target)
        }
        return builder
    }

    /** 当前解压链声明的编码列表（诊断与单测用）。 */
    fun advertisedEncodings(): String =
        interceptor.algorithms.joinToString(",") { it.encoding }

    /** 明确断言 gzip 仍在解压链里（防止有人换成只解 br/zstd 的自定义实现）。 */
    fun supportsGzip(): Boolean =
        interceptor.algorithms.any { it.encoding == Gzip.encoding }

    /** 明确断言 brotli 仍在解压链里。 */
    fun supportsBrotli(): Boolean =
        interceptor.algorithms.any { it.encoding == Brotli.encoding }

    /** 当前运行时是否启用了 zstd 解压。 */
    fun supportsZstd(): Boolean =
        interceptor.algorithms.any { it.encoding == Zstd.encoding }
}
