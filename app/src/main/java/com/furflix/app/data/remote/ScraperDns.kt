package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicLong

/**
 * 带短 TTL 缓存、并发去重（Single-Flight）与过期容错（Stale-If-Error）的 DNS 解析器。
 *
 * ## 设计动机
 * 默认 `Dns.SYSTEM` 每次新建连接都要穿过 Android netd IPC；冷启动/批量加载画廊时，
 * 文档抓取、缩略图、头像、媒体直链 4 条客户端并发解析 `*.furaffinity.net` 会重复
 * 触发阻塞查找。统一共享一份 [ScraperDns]：
 *  - **热缓存（60s TTL）**：命中直接微秒级返回，省去跨进程解析延迟；
 *  - **同 host 并发折叠**：TTL 过期瞬间 12 路缩略图同时解析 `t.furaffinity.net`
 *    只打一次真实系统查询，其余调用共享同一 `CompletableFuture` 结果；
 *  - **陈旧兜底（10min Stale-If-Error）**：Wi-Fi/蜂窝切换瞬间的短暂 DNS 失败
 *    回退最近一次有效解析结果，避免整屏图片与翻页连片报错；
 *  - **冷启动异步预热**：应用启动即预解析 FA 四个核心域，首屏请求零 DNS 等待。
 *
 * 保留系统原始地址顺序，配合 OkHttp 5.x 默认开启的 RFC 8305 Happy Eyeballs
 * (`fastFallback = true`) 实现 IPv6/IPv4 竞速，不人为屏蔽任何协议族。
 */
class ScraperDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val staleTtlMs: Long = DEFAULT_STALE_TTL_MS,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : Dns {

    private data class Entry(
        val addresses: List<InetAddress>,
        val resolvedAtMs: Long
    )

    data class Stats(
        val hits: Long,
        val misses: Long,
        val staleHits: Long,
        val coalesced: Long,
        val cachedHosts: Int
    )

    private val cache = ConcurrentHashMap<String, Entry>()
    private val inFlight = ConcurrentHashMap<String, CompletableFuture<List<InetAddress>>>()

    private val hits = AtomicLong(0L)
    private val misses = AtomicLong(0L)
    private val staleHits = AtomicLong(0L)
    private val coalesced = AtomicLong(0L)

    @Throws(UnknownHostException::class)
    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) throw UnknownHostException("Empty hostname")

        val now = clock()
        val cached = cache[key]
        if (cached != null && now - cached.resolvedAtMs < ttlMs) {
            hits.incrementAndGet()
            return cached.addresses
        }

        val freshFuture = CompletableFuture<List<InetAddress>>()
        val existing = inFlight.putIfAbsent(key, freshFuture)
        if (existing != null) {
            coalesced.incrementAndGet()
            return awaitFuture(key, existing, cached, now)
        }

        misses.incrementAndGet()
        return try {
            val resolved = delegate.lookup(hostname)
            if (resolved.isEmpty()) {
                throw UnknownHostException("DNS returned no addresses for $hostname")
            }
            val copy = resolved.toList()
            cache[key] = Entry(copy, clock())
            freshFuture.complete(copy)
            copy
        } catch (t: Throwable) {
            val fallback = cached?.takeIf { clock() - it.resolvedAtMs < staleTtlMs }
            if (fallback != null) {
                staleHits.incrementAndGet()
                AppLog.debug(
                    "ScraperDns",
                    "DNS lookup failed for $key (${t.javaClass.simpleName}), serving stale (${fallback.addresses.size} addr)"
                )
                freshFuture.complete(fallback.addresses)
                fallback.addresses
            } else {
                val uhe = asUnknownHostException(hostname, t)
                freshFuture.completeExceptionally(uhe)
                throw uhe
            }
        } finally {
            inFlight.remove(key, freshFuture)
        }
    }

    private fun awaitFuture(
        key: String,
        future: CompletableFuture<List<InetAddress>>,
        staleCandidate: Entry?,
        now: Long
    ): List<InetAddress> {
        return try {
            future.get()
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            val fallback = staleCandidate?.takeIf { now - it.resolvedAtMs < staleTtlMs }
            if (fallback != null) {
                staleHits.incrementAndGet()
                fallback.addresses
            } else {
                throw asUnknownHostException(key, cause)
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw asUnknownHostException(key, e)
        }
    }

    private fun asUnknownHostException(hostname: String, t: Throwable): UnknownHostException {
        if (t is UnknownHostException) return t
        return UnknownHostException("Broken system behaviour for dns lookup of $hostname").apply {
            initCause(t)
        }
    }

    /** 清空全部缓存（切网或手动重置网络栈时调用）。 */
    fun invalidate() {
        cache.clear()
    }

    /** 后台预解析一组高频主机名，不阻塞调用方。 */
    fun prewarmHosts(hosts: Collection<String> = FA_CORE_HOSTS) {
        if (hosts.isEmpty()) return
        prewarmScope.launch {
            for (host in hosts) {
                launch {
                    runCatching { lookup(host) }
                }
            }
        }
    }

    fun stats(): Stats = Stats(
        hits = hits.get(),
        misses = misses.get(),
        staleHits = staleHits.get(),
        coalesced = coalesced.get(),
        cachedHosts = cache.size
    )

    companion object {
        const val DEFAULT_TTL_MS = 60_000L
        const val DEFAULT_STALE_TTL_MS = 10 * 60_000L

        val FA_CORE_HOSTS: List<String> = listOf(
            "www.furaffinity.net",
            "t.furaffinity.net",
            "d.furaffinity.net",
            "a.furaffinity.net"
        )

        private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 进程内 FA 四条链路（抓取 / 图片 / 媒体 / 下载）共享的 DNS 实例。 */
        val shared: ScraperDns = ScraperDns()
    }
}
