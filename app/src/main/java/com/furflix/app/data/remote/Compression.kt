package com.furflix.app.data.remote

import okhttp3.Gzip
import okhttp3.OkHttpClient
import okhttp3.brotli.BrotliInterceptor

/**
 * 压缩协商的唯一落点：给每条 OkHttp 客户端加装 br + gzip 解压链。
 *
 * ## 为什么必须是「一条拦截器同时解 br 和 gzip」
 *
 * `okhttp-brotli` 的 `BrotliInterceptor` 不是只管 brotli：它是
 * `CompressionInterceptor(Brotli, Gzip)` 的单例，构造时把两种
 * `DecompressionAlgorithm` 一起装进解压链，并**自己**写
 * `Accept-Encoding: br,gzip`。也就是说装它之后：
 *
 *  - 请求头由它掌管，`BridgeInterceptor` 不再插入自己的 `Accept-Encoding: gzip`；
 *  - 响应按 `Content-Encoding` 查表解码，br 与 gzip 都能解。
 *
 * 这正好补上 5.4.0 时代的缺口——那时没有任何 br 解码器，手工写 `Accept-Encoding`
 * 反而会让 `BridgeInterceptor` 放弃安装 gzip 解码器，正文变成乱码。
 *
 * ## 实测：FA 一定会回 br
 *
 * 对 `https://www.furaffinity.net/` 用同一 UA 逐条测 `Accept-Encoding`：
 *
 * | 请求的 Accept-Encoding | 服务端 Content-Encoding |
 * | --- | --- |
 * | `br` | `br` |
 * | `br,gzip` | `br` |
 * | `br, gzip` | `br` |
 * | `gzip, br` | `br` |
 * | `gzip, deflate, br, zstd` | `br` |
 *
 * 只要列表里出现 br，服务端就回 br；只有请求里完全没有 br 时才回 gzip。所以
 * 「装了解压器」不是可选优化，而是启用 br 的前提。
 *
 * ## 摆放位置的硬约束
 *
 * 必须装在**应用拦截器链的内层**（`addInterceptor` 里排在 CF 判定、重试、节流之后，
 * 即更靠近真实网络）。原因：`CompressionInterceptor` 是在 `chain.proceed()` 返回后
 * 才替换 body 的。如果它在外层，内层拦截器拿到的 `response.peekBody()` 是**压缩
 * 字节**，`isCloudflareChallenge` / `Error 503 -- Fur Affinity` 这类正文判定会全部
 * 失效——它们会去正则匹配一段 brotli 二进制。
 *
 * 反过来，`RetryInterceptor` 的重试发生在同一请求上，位置在解压层之外不会重复解压，
 * 也不影响 `peekBody` 的正确性。
 *
 * ## 为什么单独抽成函数
 *
 * 五条链路（文档抓取 / 媒体 / 图片 / 下载 / 翻译）各自建 client，若各自
 * `addInterceptor(BrotliInterceptor)`，任何一处漏写或写错顺序都会造成「请求头说支持
 * br、正文却是乱码」这种极难定位的问题。统一入口后，装配顺序只在这一个文件里定义。
 */
object Compression {

    /**
     * 给构建器装上 br + gzip 解压链（幂等：重复调用不会叠加拦截器）。
     *
     * 调用点必须在自己的业务拦截器**之后**追加，例如：
     *
     * ```
     * OkHttpClient.Builder()
     *     .addInterceptor(RetryInterceptor())
     *     .addInterceptor(ThrottleInterceptor())
     *     .also { Compression.install(it) }   // 最内层
     *     .build()
     * ```
     */
    fun install(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        if (builder.interceptors().none { it === BrotliInterceptor }) {
            builder.addInterceptor(BrotliInterceptor)
        }
        return builder
    }

    /**
     * 当前解压链声明的编码列表（诊断与单测用）。
     *
     * 从公开的 `algorithms` 拼接，顺序与官方一致：`br,gzip`。不用
     * `acceptEncoding`（Kotlin 侧是 internal，编译期不可见）。
     */
    fun advertisedEncodings(): String =
        BrotliInterceptor.algorithms.joinToString(",") { it.encoding }

    /** 明确断言 gzip 仍在解压链里（防止有人换成只解 br 的自定义实现）。 */
    fun supportsGzip(): Boolean = BrotliInterceptor.algorithms.any { it.encoding == Gzip.encoding }
}
