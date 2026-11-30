package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog

/**
 * 最近一次 CF 验证通过时**被 CF 实际认可**的请求头快照：`cf_clearance`
 * + 当时的运行时 UA。
 *
 * ## 为什么需要（弱网下"过验证过于频繁"的一条根因）
 * `cf_clearance` 按 UA 绑定、由验证 WebView 写进系统 CookieManager。网络环境不良时：
 *  - WebView 的 cookie flush/读取存在时序抖动，[FurSession.getCookiesString] 按次现取
 *    可能拿不到刚签发的值（读到空/旧值）；
 *  - 任何丢失 clearance 的请求都会被判为挑战，于是重新拉起验证——一次网络抖动就能
 *    演变成"反复过盾"。
 *
 * 验证通过时把 clearance 与 UA 快照到这里，作为 Cookie 合并的**次级回落层**
 * （运行时 CookieManager 仍最权威），并作为请求 UA 的首选：只要快照还在
 * [REUSE_TTL_MS] 内，就继续用这份被证明有效的请求头，而不是重新现取/重新验证。
 *
 * 纯 Kotlin（无 Android 依赖），可直接 JVM 单测。
 */
object CloudflareCredentialStore {

    /**
     * 快照复用窗口。cf_clearance 典型有效期约 30 分钟（站点/策略相关），
     * 这里留出余量；过期后自然回落到现取，若确已失效则走一次验证后重新快照。
     */
    const val REUSE_TTL_MS = 20 * 60_000L

    /**
     * 只快照真正的通行凭证 `cf_clearance`。`__cf_bm` 等短寿命 cookie 交给运行时
     * 实时刷新——冻结它们再回注反而可能把"脏值"送出去，加剧被挑战。
     */
    private val SNAPSHOT_COOKIE_NAMES = setOf("cf_clearance")

    data class Snapshot(
        val userAgent: String,
        val cfCookies: Map<String, String>,
        val capturedAtMs: Long
    )

    @Volatile
    private var snapshot: Snapshot? = null

    /** 可注入时钟（单测用） */
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    /**
     * 验证通过后调用（[FurSession.onCloudflareClearanceIssued]）。
     * 只接受 CF 系 cookie；没有任何 CF cookie 时不清空旧快照（保留上一条仍可能有效的凭证）。
     */
    fun capture(userAgent: String, runtimeCookies: Map<String, String>, atMs: Long = clockMs()) {
        val cf = runtimeCookies.filterKeys { it in SNAPSHOT_COOKIE_NAMES }
        if (cf.isEmpty()) {
            AppLog.debug("CFCred", "No CF cookies in runtime after verification; snapshot kept")
            return
        }
        snapshot = Snapshot(
            userAgent = userAgent.trim(),
            cfCookies = cf,
            capturedAtMs = atMs
        )
        AppLog.info(
            "CFCred",
            "Captured verified headers (cfCookies=${cf.keys.sorted()}, uaLen=${userAgent.length})"
        )
    }

    /** 仍在复用窗口内的快照；过期返回 null（按过期处理，不做无限复用）。 */
    fun fresh(nowMs: Long = clockMs()): Snapshot? {
        val current = snapshot ?: return null
        return if (nowMs - current.capturedAtMs <= REUSE_TTL_MS) current else null
    }

    /** Cookie 合并的次级回落层：运行时缺失 CF cookie 时用这份已验证值接住。 */
    fun cfCookies(nowMs: Long = clockMs()): Map<String, String> =
        fresh(nowMs)?.cfCookies.orEmpty()

    /**
     * 请求应使用的 UA：快照有效时恒用签发 clearance 的那个 UA，
     * 避免任何链路把 UA 改成与凭证不匹配的值后触发新一轮验证。
     */
    fun validUserAgent(nowMs: Long = clockMs()): String? =
        fresh(nowMs)?.userAgent?.takeIf { it.isNotBlank() }

    /** 登录态变更/登出时调用：旧会话的 clearance 不再代表当前身份。 */
    fun clear() {
        if (snapshot != null) {
            AppLog.debug("CFCred", "Verified header snapshot cleared")
        }
        snapshot = null
    }

    /** 仅供单测：恢复初始状态。 */
    internal fun resetForTest() {
        snapshot = null
        clockMs = { System.currentTimeMillis() }
    }
}
