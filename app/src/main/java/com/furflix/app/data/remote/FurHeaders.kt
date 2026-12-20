package com.furflix.app.data.remote

import android.os.Build
import okhttp3.Request
import java.util.Locale

/**
 * 抓取请求的浏览器拟真头集（Fetch Metadata / Client Hints / Priority）。
 *
 * ## 依据不是猜测，是实测
 *
 * 2026-12 用真实 Edge 154 打开 `https://www.furaffinity.net/` 并抓取其 CDP
 * `Network.requestWillBeSent` 实际出站头（21 个），同时用 curl 取站点响应头。两条
 * 关键结论直接改写了本文件：
 *
 * 1. **服务端自己在索要哪些 Client Hint**
 *    FA 的响应带
 *    `Accept-Ch: Sec-CH-UA-Bitness, Sec-CH-UA-Arch, Sec-CH-UA-Full-Version,
 *     Sec-CH-UA-Mobile, Sec-CH-UA-Model, Sec-CH-UA-Platform-Version,
 *     Sec-CH-UA-Full-Version-List, Sec-CH-UA-Platform, Sec-CH-UA`
 *    且同名单也在 `Critical-Ch` 里。也就是说：只要客户端声明自己是 Chromium 的
 *    UA-CH 客户端，就必须把这九项发全；缺 `Full-Version` / `Full-Version-List` /
 *    `Arch` / `Bitness` 就是一份「自称 Chromium 却对 Critical-Ch 装聋」的指纹，
 *    比完全不发 CH 更显眼。改动前这四项一个都没发。
 *
 * 2. **导航请求的真实 `Sec-Fetch-Site` 是 `none`，不是 `same-origin`**
 *    直接导航（地址栏、深链、冷启动）的 site 值是 `none`；`same-origin` 只出现在
 *    「从站内页点链接进来」。改动前所有文档请求硬写 `same-origin`，等于宣称每一个
 *    抓取都是站内点击产生、且没有一次是首次进入，与真实导航链矛盾。现按调用方
 *    传入是否站内跳转决定。
 *
 * 3. **`priority: u=0, i` 实测未出现**。Edge 154 的文档导航不发该头（RFC 9218 的
 *    Priority 头仍在灰度）。改动前硬写它反而是「多发了一个真浏览器不发的东西」。
 *    文档导航已移除；图片/媒体仍保留（资源请求的 `priority: i` 是 Chromium 常态）。
 *
 * ## 关于 `Accept-Encoding`
 *
 * 实测同一 URL 的 wire 体积：gzip 25,677 / br 22,707 / identity 117,045，br 比
 * gzip 省 11.6%（列表页）到 49.9%（用户页）。5.5.x 之前这条收益拿不到：OkHttp
 * 没有 br 解码器，手工写 `Accept-Encoding` 会让 `BridgeInterceptor` 不再装透明
 * gzip 解码器，正文变乱码。
 *
 * 现已接入官方 `okhttp-brotli:5.5.1`（`CompressionInterceptor(Brotli, Gzip)`，见
 * [Compression]），由它自行托管 `Accept-Encoding: br,gzip` 并同时解两种编码。
 * 实测 FA 对任何含 `br` 的 `Accept-Encoding` 都回 `Content-Encoding: br`
 * （`gzip, deflate, br, zstd` 也回 br），只有列表里完全没有 br 时才回 gzip。
 * 所以这里**不要**在请求上手工写 `Accept-Encoding`。
 *
 * ## 关于 `Connection: keep-alive`
 *
 * 实测 FA 走 HTTP/2（文档响应无 `Content-Length`、chunked）。H2 是协议禁止连接级
 * 头的，Chrome 的 H2 流量根本不发 `Connection`。早期本仓库手工加过，反而成为
 * 「非浏览器客户端」特征。现由 OkHttp 自行管理（H1 默认 keep-alive，H2 不发送）。
 */
object FurHeaders {

    /** 当前应发送的浏览器画像（与 [UserAgent.requestUa] 同源自洽）。 */
    fun browserProfile(): BrowserProfile {
        val ua = UserAgent.requestUa()
        val (arch, bitness) = deviceArchBitness()
        return BrowserProfile(
            ua = ua,
            chromiumMajor = UserAgent.chromiumMajorVersion(),
            isMobile = true,
            platform = "Android",
            platformVersion = androidVersion(),
            model = deviceModel(),
            acceptLanguage = localeTag(),
            arch = arch,
            bitness = bitness
        )
    }

    /**
     * HTML 文档导航请求（抓取链路）。
     *
     * @param sameSiteNavigation true = 从站内页面点链接进入（`same-origin`）；
     *   false = 首次/直接导航（`none`）。传错不会报错但会造成指纹矛盾，调用方
     *   应按「是否有上一张成功页面作为 Referer」判断。
     */
    fun applyDocumentHints(builder: Request.Builder, sameSiteNavigation: Boolean = false) {
        val p = browserProfile()
        applyClientHints(builder, p)
        builder.header("sec-fetch-dest", "document")
            .header("sec-fetch-mode", "navigate")
            .header("sec-fetch-site", if (sameSiteNavigation) "same-origin" else "none")
            .header("sec-fetch-user", "?1")
            .header("upgrade-insecure-requests", "1")
            .header("accept", DOCUMENT_ACCEPT)
            .header("accept-language", p.acceptLanguage)
    }

    /** 表单提交请求（登录 POST、收藏/关注切换）：同导航集，无 user 提示、带 Origin。 */
    fun applyFormHints(builder: Request.Builder, sameSiteNavigation: Boolean = true) {
        val p = browserProfile()
        applyClientHints(builder, p)
        builder.header("sec-fetch-dest", "document")
            .header("sec-fetch-mode", "navigate")
            .header("sec-fetch-site", if (sameSiteNavigation) "same-origin" else "none")
            .header("upgrade-insecure-requests", "1")
            .header("accept", DOCUMENT_ACCEPT)
            .header("accept-language", p.acceptLanguage)
            .header("origin", FurAffinityScraper.FA_BASE)
    }

    /** 图片请求（Coil 图片端，FA 子域为 same-site，第三方外域为 cross-site） */
    fun applyImageHints(builder: Request.Builder, sameSite: Boolean = true) {
        val p = browserProfile()
        applyClientHints(builder, p)
        builder.header("sec-fetch-dest", "image")
            .header("sec-fetch-mode", "no-cors")
            .header("sec-fetch-site", if (sameSite) "same-site" else "cross-site")
            .header("priority", "i")
            .header("accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
            .header("accept-language", p.acceptLanguage)
    }

    /**
     * 媒体文件请求（音频/视频直链取流）：与图片集同族，但 dest 是 audio 语义。
     * 不能复用 [applyImageHints]——对 mp3 声明图片类 accept 语义不符，
     * 可能被 CDN/CF 判为异常流量。
     */
    fun applyMediaHints(builder: Request.Builder, sameSite: Boolean = true) {
        val p = browserProfile()
        applyClientHints(builder, p)
        builder.header("sec-fetch-dest", "audio")
            .header("sec-fetch-mode", "no-cors")
            .header("sec-fetch-site", if (sameSite) "same-site" else "cross-site")
            .header("priority", "i")
            .header("accept", "*/*")
            .header("accept-language", p.acceptLanguage)
    }

    /**
     * 附件下载（PDF/GIF 原件）：Chrome 对 `a[download]` 触发的是普通导航取流，
     * dest 仍为 document、site 为 same-origin，accept 收窄到二进制。
     */
    fun applyDownloadHints(builder: Request.Builder, sameSite: Boolean = true) {
        val p = browserProfile()
        applyClientHints(builder, p)
        builder.header("sec-fetch-dest", "empty")
            .header("sec-fetch-mode", "cors")
            .header("sec-fetch-site", if (sameSite) "same-origin" else "cross-site")
            .header("priority", "u=1, i")
            .header("accept", "application/octet-stream,*/*;q=0.8")
            .header("accept-language", p.acceptLanguage)
    }

    /**
     * 九项 Client Hint 全量（对齐 FA 的 `Accept-Ch` / `Critical-Ch` 名单）。
     * 顺序与真实 Chrome 一致：先低熵品牌三元组，再 mobile/platform/model，最后
     * 高熵 full-version/arch/bitness。
     */
    private fun applyClientHints(builder: Request.Builder, p: BrowserProfile) {
        builder.header("sec-ch-ua", p.secChUa())
            .header("sec-ch-ua-mobile", "?1")
            .header("sec-ch-ua-platform", "\"${p.platform}\"")
            .header("sec-ch-ua-platform-version", "\"${p.platformVersion}\"")
            .header("sec-ch-ua-model", "\"${p.model}\"")
            .header("sec-ch-ua-full-version", "\"${p.fullVersion}\"")
            .header("sec-ch-ua-full-version-list", p.secChUaFullVersionList())
            .header("sec-ch-ua-arch", "\"${p.arch}\"")
            .header("sec-ch-ua-bitness", "\"${p.bitness}\"")
    }

    /**
     * Chrome/Edge 的文档导航 `Accept`（实测 Edge 154 原样）：
     * 浏览器把 signed-exchange 放在末位 `q=0.7`，WebBundle/预加载链路会据此协商。
     * 缺失它不影响拿到 HTML，但会让请求头集合与任何真实 Chromium 都不同。
     */
    private const val DOCUMENT_ACCEPT =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp," +
            "image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"

    private fun androidVersion(): String =
        runCatching { Build.VERSION.RELEASE.orEmpty().substringBefore('-') }
            .getOrDefault("")
            .ifBlank { "14.0.0" }
            .let { v -> if (v.count { it == '.' } >= 2) v else "$v.0" }

    /**
     * 机型字符串：UA-CH 的 `sec-ch-ua-model` 就是 `Build.MODEL`（Chrome 原样上报）。
     * 仅清洗引号/反斜杠/控制字符（头注入防护），不做「隐私化」处理——改动会与
     * UA 中的 `Build` 片段矛盾，反而更可疑。
     */
    private fun deviceModel(): String =
        runCatching { Build.MODEL.orEmpty() }
            .getOrDefault("")
            .filter { it.code in 0x20..0x7E && it != '"' && it != '\\' }
            .trim()
            .ifBlank { "Pixel 7" }

    /**
     * 架构与位宽：由 `Build.SUPPORTED_ABIS` 首项推导，与设备自洽。
     *
     * Chromium 的 Android 侧取值口径：`arm64-v8a` → `arch="arm"`, `bitness="64"`；
     * `armeabi-v7a` → `arch="arm"`, `bitness="32"`；`x86_64` → `arch="x86"`,
     * `bitness="64"`。WebView 上这两项不会是空串（空串只在桌面某些平台出现）。
     */
    private fun deviceArchBitness(): Pair<String, String> {
        val abi = runCatching { Build.SUPPORTED_ABIS?.firstOrNull() }.getOrNull().orEmpty()
            .lowercase(Locale.ROOT)
        val arch = when {
            abi.startsWith("arm64") || abi.startsWith("armeabi") -> "arm"
            abi.startsWith("x86") || abi.startsWith("i686") -> "x86"
            abi.startsWith("mips") -> "mips"
            else -> "arm"
        }
        val bitness = when {
            abi.contains("64") -> "64"
            abi.isEmpty() -> "64"
            else -> "32"
        }
        return arch to bitness
    }

    /** `Accept-Language` 与系统 locale 对齐（Chrome 同行为，`q=0.9` 通配）。 */
    private fun localeTag(): String {
        val locale = runCatching { java.util.Locale.getDefault() }.getOrNull() ?: return "en-US,en;q=0.9"
        val lang = locale.language.ifBlank { "en" }
        val region = locale.country.ifBlank { "" }
        val primary = if (region.isNotEmpty()) "$lang-$region" else lang
        return if (lang == "en") "en-US,en;q=0.9" else "$primary,$lang;q=0.9,en-US;q=0.8,en;q=0.7"
    }
}

/** 一次请求应呈现的浏览器画像（纯数据，可直接单测）。 */
data class BrowserProfile(
    val ua: String,
    val chromiumMajor: Int,
    val isMobile: Boolean,
    val platform: String,
    val platformVersion: String,
    val model: String,
    val acceptLanguage: String,
    val arch: String = "arm",
    val bitness: String = "64"
) {
    /**
     * WebView 的完整版本：UA 里只有 `Chrome/<major>.0.0.0`（WebView 主动抹掉后三段），
     * 因此 `sec-ch-ua-full-version` 必须同样上报 `<major>.0.0.0` 才自洽——上报一个
     * 更细的版本号反而与 UA 矛盾。
     */
    val fullVersion: String
        get() = "$chromiumMajor.0.0.0"

    /** 低熵 UA-CH 品牌三元组（与 UA 版本自洽）。 */
    fun secChUa(): String {
        val v = chromiumMajor
        return "\"Not_A Brand\";v=\"24\", \"Chromium\";v=\"$v\", \"Android WebView\";v=\"$v\""
    }

    /** 高熵品牌全版本列表，与 [secChUa] 同品牌同版本。 */
    fun secChUaFullVersionList(): String {
        val fv = fullVersion
        return "\"Not_A Brand\";v=\"24.0.0.0\", \"Chromium\";v=\"$fv\", \"Android WebView\";v=\"$fv\""
    }

    /** 画像自洽性检查（单测与运行期断言共用）。 */
    fun isSelfConsistent(): Boolean {
        val uaVersion = Regex("""Chrome/(\d+)""").find(ua)?.groupValues?.get(1)?.toIntOrNull()
        return uaVersion == chromiumMajor &&
            ua.contains("Android", ignoreCase = true) &&
            !ua.contains("Windows NT") &&
            platform == "Android" &&
            platformVersion.isNotBlank() &&
            model.isNotBlank() &&
            acceptLanguage.isNotBlank() &&
            arch.isNotBlank() &&
            bitness in setOf("32", "64") &&
            fullVersion == "$uaVersion.0.0.0"
    }
}
