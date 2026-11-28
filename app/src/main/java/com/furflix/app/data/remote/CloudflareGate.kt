package com.furflix.app.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** CF 拦截判定结果。 */
enum class CloudflareVerdict {
    /** 与 CF 无关的正常页面。 */
    NONE,

    /** 可人工通过的交互式挑战：弹验证框让用户走真实 WebView。 */
    CHALLENGE,

    /**
     * CF 封禁/限流错误页（1015 限流、1020 拒绝等）。人工验证**通不过**，
     * 若按挑战处理会把用户困在一个永远无法完成的验证界面里——必须如实报错。
     */
    BLOCK
}

/**
 * CF 拦截特征判定（纯函数，供单测）。
 *
 * 判定优先级（2026-11-26 重构，修复"封禁页被当挑战弹窗"事故）：
 *  0. [cfMitigated] 响应头是 CF 自己的判决（"challenge"/"block"），最具权威性，
 *     直接采纳——正常抓取链路拿得到完整响应头，这是最便宜的强证据；
 *  1. 封禁/错误页判定**先于**挑战标题判定：cf-error-details 且状态码 4xx/5xx →
 *     BLOCK。CF 1015/1020 错误页的标题恰恰是 "Attention Required!"，若先判标题
 *     会把它误判成 CHALLENGE 弹出一个人工永远通不过的验证框（用户侧表现即
 *     "浏览时发癫一样不停弹验证"）。要求非 2xx 是为了避免把正文里偶然提到该
 *     词条的正常页面误判成封禁；
 *  2. 挑战页自身特征：页面标题就是挑战页标题（"Just a moment..." /
 *     "Checking your browser" / "Attention Required"），或正文含内联挑战配置
 *     `_cf_chl_opt`（正常页面不会出现）。
 *
 * 为什么不再扫正文里的 "just a moment" / "checking your browser"：这两个短语会
 * 出现在**用户内容**里（作品标题、描述、评论、搜索结果页），一扫正文就会把正常
 * 页面判成挑战——用户侧表现正是"浏览过程中莫名弹出安全检查"，而且弹出来的
 * WebView 加载的是正常页面，看起来"根本不是真正的 CF 检查"。
 *
 * 为什么不再拿 `/cdn-cgi/challenge-platform/` 当特征：CF 会在**正常页面**注入该
 * 脚本（Turnstile 等），它是脚本路径而非挑战页判据。
 *
 * 注意不能拿 challenges.cloudflare.com/turnstile/api.js 当特征——
 * FA 登录页正常状态就带 Turnstile 组件（2026-10-07 实测），会误判。
 */
fun classifyCloudflare(status: Int, html: String, cfMitigated: String? = null): CloudflareVerdict {
    when (cfMitigated?.lowercase()) {
        "challenge" -> return CloudflareVerdict.CHALLENGE
        "block" -> return CloudflareVerdict.BLOCK
    }
    val lower = html.lowercase()
    // 封禁判定先于挑战标题判定:1015/1020 页标题就是 "Attention Required!",
    // 顺序反了会把人工永远通不过的封禁页误判成可挑战(回归样本见 CloudflareChallengeTest)
    if (status >= 400 && lower.contains("cf-error-details")) return CloudflareVerdict.BLOCK
    if (html.length < 200) return CloudflareVerdict.NONE
    val title = TITLE_REGEX.find(html)?.groupValues?.get(1)?.lowercase().orEmpty()
    val isChallenge = title.contains("just a moment") ||
        title.contains("checking your browser") ||
        title.contains("attention required") ||
        lower.contains("_cf_chl_opt")
    return if (isChallenge) CloudflareVerdict.CHALLENGE else CloudflareVerdict.NONE
}

private val TITLE_REGEX = Regex(
    "<title[^>]*>(.*?)</title>",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
)

/** 是否为可人工通过的 CF 挑战（验证对话框只对这种页面弹出）。 */
fun isCloudflareChallenge(status: Int, html: String, cfMitigated: String? = null): Boolean =
    classifyCloudflare(status, html, cfMitigated) == CloudflareVerdict.CHALLENGE

/** 是否为不可通过的 CF 封禁/错误页（限流等，应退避重试而非弹验证框）。 */
fun isCloudflareBlock(status: Int, html: String, cfMitigated: String? = null): Boolean =
    classifyCloudflare(status, html, cfMitigated) == CloudflareVerdict.BLOCK

/**
 * 验证 WebView 的「已离开挑战态」JS 判据——人工验证对话框与静默验证器共用
 * 同一份字符串，保证两条链路的通过口径完全一致。
 */
const val CF_PASS_CHECK_JS =
    "(function(){var t=(document.title||'').toLowerCase();" +
        "var h=(document.body?document.body.innerHTML:'');" +
        "if(t.indexOf('just a moment')>=0||t.indexOf('checking')>=0||" +
        "h.indexOf('_cf_chl_opt')>=0)return'CHALLENGE';" +
        "return'OK';})();"

/**
 * 抓取层 catch-all 是否应把异常上抛给 ViewModel（让错误卡与重试按钮可达）。
 *
 * 背景：列表抓取层历史行为是 catch(Exception) → emptyList()，把网络超时、CF
 * 拦截等**可重试失败**吞成"空成功"——VM 收不到错误、错误卡不渲染、用户看到
 * 无提示空白网格，重试按钮形同虚设（2026-11-26 重构修）。本判定只放行三类：
 *  - CF 挑战/封禁（挑战须弹验证，封禁须出错误卡）；
 *  - 门页（VM 有专属"登录后可见"文案）；
 *  - IO/超时（OkHttp 的 SocketTimeoutException 等 IOException 子类）。
 * 解析类异常（选择器变更、字段缺失）继续吞成空列表，保留原业务行为。
 */
fun shouldSurfaceFetchError(e: Throwable): Boolean =
    e is CloudflareChallengeException ||
        e is CloudflareBlockedException ||
        e is GuestBlockedException ||
        e is HttpStatusException ||
        e is java.io.IOException

/** 站点返回非 2xx HTTP 状态（如 429 限流、404、5xx）时上抛，供预加载与翻页保留现场并提示。 */
class HttpStatusException(val statusCode: Int, val pageUrl: String) :
    Exception("HTTP $statusCode: $pageUrl")

/** 抓取层命中 CF 拦截时抛出；携带被拦页 URL 供验证对话框加载 */
class CloudflareChallengeException(val pageUrl: String) :
    Exception("Cloudflare challenge: $pageUrl")

/**
 * 抓取层命中 CF 封禁/限流错误页时抛出。与挑战不同，这类响应人工验证也通不过，
 * 不应触发验证对话框，按可重试的服务端错误处理。
 */
class CloudflareBlockedException(val pageUrl: String, val status: Int) :
    Exception("Cloudflare block (HTTP $status): $pageUrl")

/**
 * 验证处理的两段相位：命中拦截后先走 [Silent]（无 UI 的后台 WebView 静默尝试，
 * managed challenge 的非交互阶段通常可自动通过，用户全程无感）；静默超时/失败
 * 才升级为 [Interactive]（弹出人工验证对话框）。通过回执统一走 [CloudflareGate.resolve]。
 */
sealed class CloudflareGatePhase {
    data object Idle : CloudflareGatePhase()

    /** 静默验证进行中：无 UI，底层抓取协程挂起等待 */
    data class Silent(val url: String) : CloudflareGatePhase()

    /** 静默尝试未通过：弹出人工验证对话框 */
    data class Interactive(val url: String) : CloudflareGatePhase()
}

/**
 * CF 验证处理模块：抓取链路命中拦截 → [request] 进入静默相位 →（失败则升级
 * 交互式）→ UI 层弹出验证对话框（真实 WebView 人工通过）→ [resolve] 回执 →
 * [awaitResolution] 恢复、抓取协程自动重试一次。
 * 验证 cookie 由 WebView 落入系统 CookieManager，getCookiesString 合并读取，
 * OkHttp 链路无需显式搬运；并发命中的多个请求共享同一次验证结果。
 */
object CloudflareGate {

    /**
     * 等待上限 = 静默尝试(约 20s) + 人工验证窗口。人工窗口保持重构前 180s 的
     * 量级：awaitResolution 从 request 起算，静默阶段先行消耗约 20s，
     * 故总上限相应放宽，保证人工通过时间与旧版一致。
     */
    private const val AWAIT_TIMEOUT_MS = 210_000L

    /**
     * 静默验证执行器，由应用壳（FurFlixApp）注入——gate 本体保持纯 Kotlin、
     * 无 Android 依赖（单测环境不注入即自动升级交互式，行为与重构前一致）。
     * 实现内部负责主线程调度；成功回调 [CloudflareGate.resolve]，失败回调
     * [CloudflareGate.promoteToInteractive]。
     */
    var silentLauncher: ((url: String) -> Unit)? = null

    private val _phase = MutableStateFlow<CloudflareGatePhase>(CloudflareGatePhase.Idle)

    /** 当前验证相位（UI 只对 Interactive 弹对话框；Silent 阶段用户无感） */
    val phase: StateFlow<CloudflareGatePhase> = _phase.asStateFlow()

    /** 验证回执代次：每次 resolve/cancel 自增；等待方以代次推进为信号 */
    @Volatile
    private var resolutionSeq = 0L

    /** 最近一次回执是否为真实通过（resolve=true / cancel=false） */
    @Volatile
    private var lastResolutionPassed = false

    /** 抓取协程报告命中拦截；已有待处理验证时保持首个（幂等） */
    fun request(url: String) {
        var needLaunch = false
        synchronized(this) {
            if (_phase.value is CloudflareGatePhase.Idle) {
                _phase.value = CloudflareGatePhase.Silent(url)
                needLaunch = true
            }
        }
        if (needLaunch) {
            val launcher = silentLauncher
            if (launcher != null) {
                launcher(url)
            } else {
                // 未注入执行器（单测/极早期）：直接升级交互式，行为与重构前一致
                promoteToInteractive()
            }
        }
    }

    /** 静默尝试未通过（超时/页面无法自动通过）：升级为人工验证对话框 */
    fun promoteToInteractive() {
        synchronized(this) {
            val current = _phase.value
            if (current is CloudflareGatePhase.Silent) {
                _phase.value = CloudflareGatePhase.Interactive(current.url)
            }
        }
    }

    /**
     * 验证通过回执的收尾钩子（应用壳注入）：执行 OkHttp 连接池驱逐——
     * 连接池旧连接带着被拒历史,不清池重试仍 403（同站实测 0%→100% 的关键步）。
     */
    var onResolved: (() -> Unit)? = null

    /** 验证通过（静默自动通过或人工在对话框完成）后回执 */
    fun resolve() {
        synchronized(this) {
            lastResolutionPassed = true
            resolutionSeq++
            _phase.value = CloudflareGatePhase.Idle
        }
        try {
            onResolved?.invoke()
        } catch (_: Exception) {
        }
    }

    /** 用户放弃验证（关闭对话框）：等待方恢复但按未通过处理，不自动重试 */
    fun cancel() {
        synchronized(this) {
            lastResolutionPassed = false
            resolutionSeq++
            _phase.value = CloudflareGatePhase.Idle
        }
    }

    /**
     * 挂起等待验证回执。进入时记下当前代次，回执代次推进后返回：
     * true = 验证通过（可重试一次）；false = 放弃；null（超时）= 未通过。
     */
    suspend fun awaitResolution(): Boolean {
        val enteredSeq = synchronized(this) { resolutionSeq }
        return withTimeoutOrNull(AWAIT_TIMEOUT_MS) {
            while (synchronized(this@CloudflareGate) { resolutionSeq } == enteredSeq) {
                delay(200)
            }
            synchronized(this@CloudflareGate) { lastResolutionPassed }
        } ?: false
    }
}
