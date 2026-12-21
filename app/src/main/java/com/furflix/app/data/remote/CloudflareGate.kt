package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import kotlinx.coroutines.CompletableDeferred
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
 *  2. 挑战页自身特征：页面**标题**就是挑战页标题（含多语言本地化标题，
 *     借鉴 gamemale 的 interstitial 识别），或正文含内联挑战配置
 *     `_cf_chl_opt` 等结构性标记（正常页面不会出现）。
 *
 * 为什么不再扫正文里的 "just a moment" / "checking your browser"：这两个短语会
 * 出现在**用户内容**里（作品标题、描述、评论、搜索结果页），一扫正文就会把正常
 * 页面判成挑战——用户侧表现正是"浏览过程中莫名弹出安全检查"。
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
    val titleHit = CF_CHALLENGE_TITLES.any { title.contains(it) }
    val structuralHit = CF_STRUCTURAL_MARKERS.any { lower.contains(it) }
    return if (titleHit || structuralHit) CloudflareVerdict.CHALLENGE else CloudflareVerdict.NONE
}

private val TITLE_REGEX = Regex(
    "<title[^>]*>(.*?)</title>",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
)

/**
 * 挑战页标题特征（小写比对）。本地化标题用 Unicode 转义书写：
 * \u8bf7\u7a0d\u5019 = 简体"请稍候"；
 * \u6b63\u5728\u8fdb\u884c\u5b89\u5168\u9a8c\u8bc1 = 简体"正在进行安全验证"；
 * 英/法/德等为 CF 各语言版 interstitial 标题。
 */
private val CF_CHALLENGE_TITLES = listOf(
    "just a moment",
    "checking your browser",
    "attention required",
    "security check",
    "please wait",
    "un instant",
    "einen moment",
    "ddos-guard",
    "\u8bf7\u7a0d\u5019",
    "\u6b63\u5728\u8fdb\u884c\u5b89\u5168\u9a8c\u8bc1"
)

/** 仅挑战页才会出现的结构性标记（均不会出现在正常页面/用户内容里）。 */
private val CF_STRUCTURAL_MARKERS = listOf(
    "_cf_chl_opt",
    "id=\"challenge-error-title\"",
    "id=\"cf-challenge-running\"",
    "__cf_chl_rt_tk"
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
 *
 * 借鉴 gamemale `_wait_cloudflare_pass`：文档仍在 loading、标题为(多语言)挑战标题、
 * 或仍存在挑战结构标记，均视为未通过。
 */
const val CF_PASS_CHECK_JS =
    "(function(){var t=(document.title||'').toLowerCase();" +
        "if(location.protocol==='about:')return'CHALLENGE';" +
        "var h=(document.body?document.body.innerHTML:'');" +
        "var hasMarker=h.indexOf('_cf_chl_opt')>=0||h.indexOf('challenge-error-title')>=0||" +
        "h.indexOf('cf-challenge-running')>=0||h.indexOf('__cf_chl_rt_tk')>=0;" +
        "if(hasMarker)return'CHALLENGE';" +
        "if(t.indexOf('just a moment')>=0||t.indexOf('checking your browser')>=0||" +
        "t.indexOf('checking if the site')>=0||" +
        "t.indexOf('attention required')>=0||t.indexOf('security check')>=0||" +
        "t.indexOf('please wait')>=0||t.indexOf('un instant')>=0||" +
        "t.indexOf('einen moment')>=0||t.indexOf('ddos-guard')>=0||" +
        "t.indexOf('\\u8bf7\\u7a0d\\u5019')>=0||" +
        "t.indexOf('\\u6b63\\u5728\\u8fdb\\u884c\\u5b89\\u5168\\u9a8c\\u8bc1')>=0)return'CHALLENGE';" +
        "if(t.indexOf('fur affinity')>=0)return'OK';" +
        "if(document.readyState==='loading')return'CHALLENGE';" +
        "return'OK';})();"

/**
 * 从 Cookie 请求头中提取非空的 `cf_clearance` 值（纯 Kotlin，便于 JVM 单测）。
 */
fun extractCfClearanceValue(rawCookieHeader: String?): String? {
    if (rawCookieHeader.isNullOrBlank()) return null
    for (part in rawCookieHeader.split(";")) {
        val trimmed = part.trim()
        if (trimmed.startsWith("cf_clearance=")) {
            val value = trimmed.substringAfter("cf_clearance=").trim()
            if (value.isNotEmpty()) return value
        }
    }
    return null
}

/**
 * 判断本次观测到的 `cf_clearance` 是否为**新签发**（区别于进入验证前残留的过期旧值）。
 */
fun isFreshCfClearance(initialValue: String?, currentValue: String?): Boolean =
    !currentValue.isNullOrBlank() && currentValue != initialValue

/**
 * URL 是否仍停留在挑战/空白页阶段（含 CF token 重定向参数或 challenge-platform 路径）。
 */
fun isCloudflareChallengeUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return true
    val lower = url.lowercase()
    return lower.startsWith("about:") ||
        lower.contains("__cf_chl_") ||
        lower.contains("/cdn-cgi/challenge-platform")
}

/**
 * 读取系统 CookieManager 中任一 FA 源站当前的 `cf_clearance` 值（未签发返回 null）。
 */
fun readCfClearanceCookie(): String? = runCatching {
    val cm = android.webkit.CookieManager.getInstance()
    for (origin in CF_COOKIE_CHECK_ORIGINS) {
        val value = extractCfClearanceValue(cm.getCookie(origin))
        if (value != null) return@runCatching value
    }
    null
}.getOrNull()

private val CF_COOKIE_CHECK_ORIGINS = listOf(
    "https://www.furaffinity.net",
    "https://furaffinity.net",
    "https://www.furaffinity.net/",
)

/**
 * `cf_clearance` 是否已落入系统 CookieManager（任一 FA 源站）。
 *
 * 这是**过盾已经成功**的最强信号：Turnstile 只在服务端校验通过后才下发这个
 * cookie。实测环境里它先于页面跳转出现（约提前 4~16 s），所以一旦探到就必须
 * 让求解器收手——继续输入会把刚通过的会话重新打回挑战页。
 */
fun hasCfClearanceCookie(): Boolean = readCfClearanceCookie() != null

/**
 * 交互式挑战探测：复选框挑战在 closed shadow root + 跨域 iframe 里，JS 点不到，
 * 静默路径傻等必超时——探到即提前升级人工（借鉴 gamemale 的早期 interactive 判定）。
 * 返回 INTERACTIVE / MANAGED / NONE。
 */
const val CF_INTERACTIVE_PROBE_JS =
    "(function(){try{var o=window._cf_chl_opt;" +
        "if(o&&o.cType){return String(o.cType).toLowerCase()==='interactive'?'INTERACTIVE':'MANAGED';}" +
        "if(document.querySelector('#challenge-stage input[type=\"checkbox\"]'))return'INTERACTIVE';" +
        "return'NONE';}catch(e){return'NONE';}})();"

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
 * CF 验证处理模块（Single-Flight）：
 *
 *  - 并发命中拦截的任意多个请求通过 [acquireAndAwait] **合并为同一次验证飞行**
 *    （同一时刻最多一个静默 WebView / 一个人工对话框），统一等待同一个
 *    [CompletableDeferred]，通过后各自带新凭证恰好重试一次；
 *  - **复用窗口**：请求发出后、验证恰在其返回前完成（`lastResolvedAtMs > requestStartedAtMs`，
 *    弱网下迟到二十余秒也认，见 [LATE_RESPONSE_REUSE_MS]），或刚通过不久
 *    （[RECENT_PASS_GRACE_MS] 内）——直接复用刚签发的凭证重试，不再为"迟到的 403" 重新拉起验证；
 *  - **失败冷却**：只有验证**失败过**才进入冷却——连续失败 2 次后固定 20 秒内
 *    新请求直接失败（成功即清零计数），杜绝"弱网下反复过验证"的死循环；
 *    用户主动关闭对话框后冷却 20s；
 *  - **断网短路**：[networkAvailable] 探测到无可用出口时直接失败，不拉起注定超时的
 *    静默 WebView；
 *  - 仅静默模式（`allowInteractive = false`，后台图片/预取请求）永不弹模态框。
 *
 * 验证 cookie 由 WebView 落入系统 CookieManager，getCookiesString 合并读取，
 * OkHttp 链路无需显式搬运。本对象保持纯 Kotlin（无 Android 依赖），可直接 JVM 单测。
 */
object CloudflareGate {

    /**
     * 仅静默飞行（后台图片/预取）的等待上限。
     *
     * 真机日志（模拟器 API 37 冷启动）显示：挑战控件会在静默 WebView 启动后
     * 最多 42s 才注入（Turnstile 脚本要等首帧 + 网络往返），而控件登台后还需
     * 6s 静置 + 两轮点击（每轮 8s 观察）≈ 22s。因此静默总量上限定为 90s：
     * 覆盖"慢设备冷启动 42s + 求解 22s + 令牌恢复余量"而不至于让后台请求长时间挂着。
     *
     * 超时后后台请求如实失败，让卡片失败态/预热重试处理。
     */
    /**
     * 静默验证（含 WebView 起停 + 挑战页加载 + 控件等待 + clearance 落地）的总时限。
     *
     * 2026-12 模拟器端到端实测：`cf_clearance` 由页面自身 managed challenge 在
     * **零点击**下约 16s 签发（tick=16），之后 +900ms reload 换内容、reload 后再等
     * `onPageLoaded` 重建文档（约 1.8s）才会判通过；慢设备冷启动下控件也可能在
     * start() 后 42s 才注入。90s 覆盖"慢启动 + 静默过盾 + 重载换取内容"全部路径，
     * 后台请求如实失败时由上层错误卡/重试按钮接住。
     */
    private const val AWAIT_TIMEOUT_SILENT_ONLY_MS = 90_000L

    /** 允许人工验证的飞行等待上限（用户亲自操作，按人节奏；较重构前 210s 收紧） */
    private const val AWAIT_TIMEOUT_INTERACTIVE_MS = 180_000L

    /** 用户主动关闭人工验证框后的冷却（期内不再重新拉起验证） */
    const val INTERACTIVE_CANCEL_COOLDOWN_MS = 20_000L

    /** 静默/超时连续失败 2 次后的固定冷却 */
    const val FAILURE_COOLDOWN_MS = 20_000L

    /**
     * 迟到响应的复用窗口：请求在验证通过**之前**发出、因弱网直到通过后才收到
     * 挑战/403——它带的是旧请求头，此时直接复用刚签发的 clearance 重试一次，
     * 而不是为一条迟到响应再拉起一轮验证。窗口与"单次重试预算"对齐（25s）。
     */
    const val LATE_RESPONSE_REUSE_MS = 25_000L

    /** 刚通过验证后的复用宽限：期内到达的迟到拦截直接复用新凭证 */
    const val RECENT_PASS_GRACE_MS = 2_500L

    /** 可注入时钟（单测用） */
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    /**
     * 静默验证执行器，由应用壳（FurFlixApp）注入——gate 本体保持纯 Kotlin、
     * 无 Android 依赖（单测环境不注入即自动升级交互式，行为与重构前一致）。
     * 实现内部负责主线程调度；成功回调 [CloudflareGate.resolve]，失败回调
     * [CloudflareGate.promoteToInteractive]。
     */
    var silentLauncher: ((url: String) -> Unit)? = null

    /**
     * 静默验证取消器（应用壳注入）：飞行离开 Silent 相位（升级人工/取消/失败）时
     * 调用，销毁后台 WebView——保证后台与人工两个 WebView 绝不同时存在、
     * 不会互相争抢 CookieManager。
     */
    var silentCanceller: (() -> Unit)? = null

    /**
     * 弱网/断网探测（应用壳注入）：网络不可用/未验证时静默 WebView 必然失败，
     * 直接短路不发飞行（如实失败给调用方，由 UI 出网络错误），避免"明知不通
     * 还一轮轮过验证"。
     */
    var networkAvailable: (() -> Boolean)? = null

    /**
     * 验证通过回执的收尾钩子（应用壳注入）：执行各 HTTP 客户端的连接池驱逐——
     * 连接池旧连接带着被拒历史,不清池重试仍 403（同站实测 0%→100% 的关键步）。
     */
    var onResolved: (() -> Unit)? = null

    private val _phase = MutableStateFlow<CloudflareGatePhase>(CloudflareGatePhase.Idle)

    /** 当前验证相位（UI 只对 Interactive 弹对话框；Silent 阶段用户无感） */
    val phase: StateFlow<CloudflareGatePhase> = _phase.asStateFlow()

    private val _clearanceEpoch = MutableStateFlow(0)

    /** CF 验证每次通过自增，驱动此前失败的头像/横幅等图片自动重拉 */
    val clearanceEpoch: StateFlow<Int> = _clearanceEpoch.asStateFlow()

    private var activeDeferred: CompletableDeferred<Boolean>? = null
    private var currentFlightAllowInteractive = false

    /**
     * 本次飞行是否只是应用启动时的后台预热（prewarm）。
     *
     * 预热飞行失败/无挑战时只静默收尾：不弹人工框、不计失败冷却，
     * 避免启动预检把正常的请求触发验证链路毒化。真实请求合并进来时
     * 该标志会立即清掉，飞行恢复为普通验证。
     */
    @Volatile
    private var currentFlightIsPrewarm = false

    /** 验证回执代次：每次 resolve/cancel/失败自增 */
    @Volatile
    private var resolutionSeq = 0L

    /** 最近一次回执是否为真实通过 */
    @Volatile
    private var lastResolutionPassed = false

    @Volatile
    private var lastResolvedAtMs = 0L
    private var consecutiveFailures = 0

    @Volatile
    private var cooldownUntilMs = 0L

    /** 仅供单测：恢复初始状态。 */
    internal fun resetForTest() {
        synchronized(this) {
            activeDeferred?.complete(false)
            activeDeferred = null
            currentFlightAllowInteractive = false
            currentFlightIsPrewarm = false
            resolutionSeq = 0L
            lastResolutionPassed = false
            lastResolvedAtMs = 0L
            consecutiveFailures = 0
            cooldownUntilMs = 0L
            _phase.value = CloudflareGatePhase.Idle
            _clearanceEpoch.value = 0
        }
        clockMs = { System.currentTimeMillis() }
        silentLauncher = null
        silentCanceller = null
        networkAvailable = null
        onResolved = null
    }

    /**
     * 在已持锁状态下开启飞行（调用方保证当前 Idle）。返回创建的 deferred。
     */
    private fun startFlightLocked(
        url: String,
        allowInteractive: Boolean,
        prewarm: Boolean = false
    ): CompletableDeferred<Boolean> {
        val d = CompletableDeferred<Boolean>()
        activeDeferred = d
        currentFlightAllowInteractive = allowInteractive
        currentFlightIsPrewarm = prewarm
        _phase.value = CloudflareGatePhase.Silent(url)
        return d
    }

    private fun launchSilent(url: String, allowInteractive: Boolean) {
        val launcher = silentLauncher
        if (launcher != null) {
            AppLog.info("CFGate", "Launching silent verification (allowInteractive=$allowInteractive) for $url")
            launcher(url)
        } else if (allowInteractive) {
            // 未注入执行器（单测/极早期）：直接升级交互式，行为与重构前一致
            AppLog.info("CFGate", "No silentLauncher; promoting straight to interactive for $url")
            promoteToInteractive()
        } else {
            AppLog.debug("CFGate", "No silentLauncher for silent-only flight; failing flight for $url")
            failFlight()
        }
    }

    /**
     * 命中拦截后的统一入口：合并飞行、复用刚通过的凭证、冷却保护。
     *
     * @param requestStartedAtMs 触发拦截的那次请求**发出**的时刻；
     *   若验证在其之后完成，说明新凭证已就绪，直接 true（调用方重试一次）。
     * @param allowInteractive false = 仅静默（后台图片/预取），失败不弹模态框。
     * @return true = 凭证就绪可重试一次；false = 放弃/冷却/超时，调用方如实上抛。
     */
    suspend fun acquireAndAwait(
        url: String,
        requestStartedAtMs: Long = clockMs(),
        allowInteractive: Boolean = true,
        maxWaitMs: Long? = null,
        isCanceled: (() -> Boolean)? = null
    ): Boolean {
        if (isCanceled?.invoke() == true) return false
        var needLaunch = false
        var merged = false
        val deferred: CompletableDeferred<Boolean>
        // 网络探测放在锁外：跨进程 binder 调用不该占住单飞锁
        val networkOk = networkAvailable?.invoke() ?: true
        synchronized(this) {
            val idle = _phase.value is CloudflareGatePhase.Idle
            val now = clockMs()
            val lateResponseFromBeforePass = lastResolutionPassed && lastResolvedAtMs > 0L &&
                lastResolvedAtMs > requestStartedAtMs &&
                now - lastResolvedAtMs <= LATE_RESPONSE_REUSE_MS
            val justPassed = lastResolutionPassed && lastResolvedAtMs > 0L &&
                now - lastResolvedAtMs <= RECENT_PASS_GRACE_MS
            if (idle && (lateResponseFromBeforePass || justPassed)) {
                AppLog.debug("CFGate", "Reusing recent CF clearance for $url (late=$lateResponseFromBeforePass)")
                return true
            }
            if (idle && now < cooldownUntilMs) {
                val remainMs = (cooldownUntilMs - now).coerceAtLeast(0L)
                AppLog.warning("CFGate", "CF gate in cooldown (${remainMs}ms left); skipping flight for $url")
                return false
            }
            if (idle && !networkOk) {
                // 弱网/断网：验证 WebView 起不来，拉起只会白耗 20s 并加剧"频繁过验证"
                AppLog.warning("CFGate", "Network unavailable; skipping CF flight for $url")
                return false
            }
            if (idle) {
                if (!allowInteractive && silentLauncher == null) {
                    AppLog.debug("CFGate", "Skipping silent-only flight without launcher for $url")
                    return false
                }
                deferred = startFlightLocked(url, allowInteractive)
                needLaunch = true
            } else {
                val existing = activeDeferred ?: return false
                // 已有飞行：合并等待；真实请求合并到启动预热上时，把预热升级为普通验证
                if (currentFlightIsPrewarm) currentFlightIsPrewarm = false
                // 任一方允许人工则整次飞行可升级人工
                if (allowInteractive) currentFlightAllowInteractive = true
                deferred = existing
                merged = true
            }
        }
        if (merged) {
            AppLog.debug("CFGate", "Coalesced onto active CF flight (allowInteractive=$allowInteractive) for $url")
        }
        if (needLaunch) launchSilent(url, allowInteractive)
        val defaultWaitMs = if (allowInteractive) {
            AWAIT_TIMEOUT_INTERACTIVE_MS
        } else {
            AWAIT_TIMEOUT_SILENT_ONLY_MS
        }
        val waitMs = maxWaitMs?.coerceIn(500L, defaultWaitMs) ?: defaultWaitMs
        val result: Boolean? = if (isCanceled == null) {
            withTimeoutOrNull(waitMs) { deferred.await() }
        } else {
            var remaining = waitMs
            var resolved: Boolean? = null
            while (remaining > 0L) {
                if (isCanceled() || Thread.currentThread().isInterrupted) return false
                val slice = minOf(remaining, 120L)
                val probe = withTimeoutOrNull(slice) { deferred.await() }
                if (probe != null) {
                    resolved = probe
                    break
                }
                remaining -= slice
            }
            resolved
        }
        if (result == null) {
            AppLog.warning(
                "CFGate",
                "CF flight wait timed out after ${waitMs}ms (allowInteractive=$allowInteractive) for $url"
            )
            // 仅静默的等待方超时只放弃自己：此时飞行可能已升级为人工验证，
            // 不能把用户正在操作的对话框一并判失败。
            if (allowInteractive) failFlight(onlyIf = deferred)
            return false
        }
        return result
    }

    /** 兼容旧入口：抓取协程报告命中拦截；已有待处理验证时保持首个（幂等） */
    /**
     * 应用启动时的后台 CF 预热：仅在 Idle 且无冷却时开启一次静默飞行。
     *
     * 与 [acquireAndAwait] 的区别：预热没有等待者，也不允许人工升级；
     * 无挑战时由静默验证器调 [finishPrewarmWithoutChallenge] 快速收尾，
     * 失败时由 [promoteToInteractive] 的预热分支静默中止，不进入失败冷却。
     */
    fun prewarm(url: String) {
        var needLaunch = false
        val networkOk = networkAvailable?.invoke() ?: true
        synchronized(this) {
            if (_phase.value !is CloudflareGatePhase.Idle) return
            if (clockMs() < cooldownUntilMs) return
            if (!networkOk) return
            if (silentLauncher == null) return
            startFlightLocked(url, allowInteractive = false, prewarm = true)
            needLaunch = true
        }
        if (needLaunch) {
            AppLog.info("CFGate", "Launching startup pre-verification for $url")
            launchSilent(url, allowInteractive = false)
        }
    }

    /** 当前飞行是否仍为启动预热（真实请求合并后会变为 false）。 */
    fun isPrewarmFlight(): Boolean = currentFlightIsPrewarm

    /**
     * 预热页面没有出现挑战（正常页面直接通过）：静默收尾，不产生 clearance 回执、
     * 不计失败、不进冷却。若飞行已升级为真实验证则忽略。
     */
    fun finishPrewarmWithoutChallenge() {
        var cancel = false
        synchronized(this) {
            if (_phase.value !is CloudflareGatePhase.Silent || !currentFlightIsPrewarm) return
            currentFlightIsPrewarm = false
            _phase.value = CloudflareGatePhase.Idle
            activeDeferred?.complete(false)
            activeDeferred = null
            cancel = true
        }
        AppLog.info("CFGate", "Startup pre-verification finished: no challenge on page")
        if (cancel) silentCanceller?.invoke()
    }

    fun request(url: String) {
        var needLaunch = false
        synchronized(this) {
            if (_phase.value is CloudflareGatePhase.Idle) {
                startFlightLocked(url, allowInteractive = true)
                needLaunch = true
            } else {
                currentFlightIsPrewarm = false
                currentFlightAllowInteractive = true
            }
        }
        if (needLaunch) launchSilent(url, allowInteractive = true)
    }

    /**
     * 兼容旧入口：挂起等待当前飞行回执。true = 通过（可重试一次）；false = 放弃/超时。
     * 无活跃飞行时直接返回最近一次回执结果。
     */
    suspend fun awaitResolution(): Boolean {
        val d = synchronized(this) { activeDeferred } ?: return synchronized(this) { lastResolutionPassed }
        val result = withTimeoutOrNull(AWAIT_TIMEOUT_INTERACTIVE_MS) { d.await() }
        if (result == null) {
            AppLog.warning("CFGate", "Legacy awaitResolution timed out after ${AWAIT_TIMEOUT_INTERACTIVE_MS}ms")
            failFlight(onlyIf = d)
            return false
        }
        return result
    }

    /** 静默尝试未通过（超时/页面无法自动通过）：升级为人工验证对话框（或仅静默飞行直接失败） */
    fun promoteToInteractive() {
        var tearDownSilent = false
        var failIt = false
        var abortPrewarm = false
        var promotedUrl = ""
        synchronized(this) {
            val current = _phase.value
            if (current is CloudflareGatePhase.Silent) {
                promotedUrl = current.url
                if (currentFlightIsPrewarm) {
                    // 预热失败只静默中止：不弹框、不计失败、不进冷却
                    currentFlightIsPrewarm = false
                    _phase.value = CloudflareGatePhase.Idle
                    activeDeferred?.complete(false)
                    activeDeferred = null
                    abortPrewarm = true
                } else if (currentFlightAllowInteractive) {
                    _phase.value = CloudflareGatePhase.Interactive(current.url)
                    tearDownSilent = true
                } else {
                    failIt = true
                }
            }
        }
        if (abortPrewarm) {
            AppLog.info("CFGate", "Startup pre-verification aborted quietly ($promotedUrl)")
            silentCanceller?.invoke()
        } else if (failIt) {
            AppLog.info("CFGate", "Silent-only CF flight failed without interactive fallback ($promotedUrl)")
            failFlight()
        } else if (tearDownSilent) {
            AppLog.info("CFGate", "Promoting CF flight to interactive dialog ($promotedUrl)")
            silentCanceller?.invoke()
        }
    }

    /**
     * 当前飞行失败（静默失败/超时/网络不可用）：计入失败计数，
     * 连续失败 2 次后进入固定 [FAILURE_COOLDOWN_MS] 冷却（成功即清零）。
     */
    private fun failFlight(onlyIf: CompletableDeferred<Boolean>? = null) {
        var cancelSilent = false
        var failures = 0
        var cooldownEntered = false
        synchronized(this) {
            if (_phase.value is CloudflareGatePhase.Idle) return
            if (onlyIf != null && activeDeferred !== onlyIf) return
            consecutiveFailures++
            failures = consecutiveFailures
            if (consecutiveFailures >= 2) {
                cooldownUntilMs = clockMs() + FAILURE_COOLDOWN_MS
                cooldownEntered = true
            }
            lastResolutionPassed = false
            resolutionSeq++
            _phase.value = CloudflareGatePhase.Idle
            activeDeferred?.complete(false)
            activeDeferred = null
            currentFlightIsPrewarm = false
            cancelSilent = true
        }
        AppLog.warning(
            "CFGate",
            "CF flight failed (consecutive=$failures, cooldownEntered=$cooldownEntered)"
        )
        if (cancelSilent) silentCanceller?.invoke()
    }

    /** 验证通过（静默自动通过或人工在对话框完成）后回执 */
    fun resolve() {
        val nextEpoch: Int
        synchronized(this) {
            lastResolutionPassed = true
            lastResolvedAtMs = clockMs()
            consecutiveFailures = 0
            cooldownUntilMs = 0L
            resolutionSeq++
            _phase.value = CloudflareGatePhase.Idle
            nextEpoch = _clearanceEpoch.value + 1
            _clearanceEpoch.value = nextEpoch
            activeDeferred?.complete(true)
            activeDeferred = null
            currentFlightIsPrewarm = false
        }
        AppLog.info("CFGate", "CF verification passed (clearanceEpoch=$nextEpoch)")
        try {
            silentCanceller?.invoke()
            onResolved?.invoke()
        } catch (e: Exception) {
            // 收尾钩子失败不应影响等待方恢复（连接池驱逐为尽力而为）
            currentHookError = e.javaClass.simpleName
            AppLog.warning("CFGate", "Post-resolve hook error: ${e.javaClass.simpleName}")
        }
    }

    /** 最近一次收尾钩子异常的类名（诊断用，不含敏感信息） */
    @Volatile
    var currentHookError: String? = null
        private set

    /** 用户放弃验证（关闭对话框）：等待方恢复但按未通过处理，不自动重试；进入冷却 */
    fun cancel() {
        var hadFlight = false
        synchronized(this) {
            lastResolutionPassed = false
            consecutiveFailures++
            cooldownUntilMs = clockMs() + INTERACTIVE_CANCEL_COOLDOWN_MS
            resolutionSeq++
            hadFlight = _phase.value !is CloudflareGatePhase.Idle
            _phase.value = CloudflareGatePhase.Idle
            activeDeferred?.complete(false)
            activeDeferred = null
            currentFlightIsPrewarm = false
        }
        if (hadFlight) {
            AppLog.info("CFGate", "Interactive CF verification cancelled by user; cooldown=${INTERACTIVE_CANCEL_COOLDOWN_MS}ms")
            silentCanceller?.invoke()
        } else {
            AppLog.debug("CFGate", "CF verification cancel invoked while idle")
        }
    }

    /** 当前是否处于冷却窗口（UI 可据此提示） */
    fun isCoolingDown(): Boolean = clockMs() < cooldownUntilMs

    /**
     * 当前是否有 CF 验证飞行在进行（静默或人工）。
     *
     * 供抓取层的「超时续期」判定：若页面抓取超时恰好落在过盾期间（飞行仍在跑），
     * 这次超时不是真正失败，应把这次抓取的等待延长到过盾结束
     * （见 GalleryPaginationController.awaitPageFetch 的 2026-12 实测结论）。
     */
    fun isFlightActive(): Boolean = _phase.value !is CloudflareGatePhase.Idle
}
