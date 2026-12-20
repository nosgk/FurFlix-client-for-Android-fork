package com.furflix.app.data.remote

import android.content.Context
import com.furflix.app.data.log.AppLog
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * FA 全链路统一传输底座：为抓取、图片、媒体流、下载四条客户端提供共享资源与双模传输。
 *
 * ## 架构设计
 * 1. **共享 DNS 缓存 ([ScraperDns.shared])**：60s 热缓存 + 10min Stale-If-Error + 同 host
 *    并发折叠；冷启动异步预解析 `www`/`t`/`d`/`a.furaffinity.net`；
 * 2. **共享连接池 ([sharedFaConnectionPool])**：24 条 5min 保活连接跨四条链路复用，避免
 *    抓取/缩略图/媒体/下载各自维护隔离连接池重复做 TCP+TLS 握手；
 * 3. **RFC 8305 Happy Eyeballs (`fastFallback = true`)**：显式确保双栈快速竞速；
 * 4. **双模最内层传输 ([TransportInterceptor])**：
 *    - Android 14+ (API 34+) 优先走 [HttpEngineTransport]（系统原生 Chromium **HTTP/3 QUIC +
 *      0-RTT + BoringSSL + 原生 C++ Brotli/Gzip + 协议级流优先级**）；
 *    - API 26–33、单测或特殊请求无缝回落 OkHttp 5.5.1 + [Compression.interceptor]
 *      (`zstd,br,gzip`) + 共享 HTTP/2 连接池。
 *    两条路径向外层拦截器（重试、节流、CF 判定、进度监听）交付的均是**已解压正文**。
 *
 * 注：翻译客户端（`TranslationService`）面向第三方 API 且严格隔离 FA Cookie，不接入本共享池。
 */
object ScraperTransport {

    /** FA 四条客户端共享的高吞吐连接池（对齐 ASSET.max=24 + 跨子域并发）。 */
    val sharedFaConnectionPool: ConnectionPool = ConnectionPool(24, 5, TimeUnit.MINUTES)

    private object TransportInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val httpEngineResponse = HttpEngineTransport.executeOrNull(chain)
            if (httpEngineResponse != null) {
                return httpEngineResponse
            }
            return Compression.interceptor.intercept(chain)
        }
    }

    /**
     * 冷启动初始化：
     *  - API 34+ 预初始化原生 HTTP/3 QUIC 引擎；
     *  - 全版本后台预解析 FA 核心四域 DNS，消除首屏 DNS 阻塞。
     */
    fun init(context: Context) {
        HttpEngineTransport.init(context)
        ScraperDns.shared.prewarmHosts(ScraperDns.FA_CORE_HOSTS)
    }

    /**
     * 为 FA 域 OkHttpClient.Builder 装配共享 DNS、共享连接池、Happy Eyeballs 与双模传输拦截器。
     * 必须在所有业务拦截器（CF 判定、重试、节流）**之后**调用（最内层）。
     */
    fun install(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        builder
            .dns(ScraperDns.shared)
            .connectionPool(sharedFaConnectionPool)
            .fastFallback(true)
        if (builder.interceptors().none { it === TransportInterceptor }) {
            builder.addInterceptor(TransportInterceptor)
        }
        return builder
    }

    /**
     * Cloudflare 过盾 / 登出后统一驱逐全链路连接（原生 HTTP/3 引擎轮换 + 共享 OkHttp 连接池清空）。
     */
    fun evictAll() {
        HttpEngineTransport.evictConnections()
        runCatching { sharedFaConnectionPool.evictAll() }
        AppLog.debug("ScraperTransport", "Evicted shared FA connection pool & rotated HttpEngine")
    }
}
