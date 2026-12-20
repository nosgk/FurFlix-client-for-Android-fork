package com.furflix.app

import android.app.Application
import android.webkit.WebView
import androidx.core.content.pm.PackageInfoCompat
import coil3.SingletonImageLoader
import com.furflix.app.data.lifecycle.AppLifecycleTracker
import com.furflix.app.data.local.CacheJanitor
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class FurFlixApp : Application() {
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    override fun onCreate() {
        super.onCreate()
        instance = this
        // debug 包开启 WebView 远程调试：Turnstile 的控件装在 closed shadow root 里，
        // 只能通过 chrome://inspect / CDP 在**应用内真实 WebView** 里读几何与验证点击。
        // 用 ApplicationInfo.FLAG_DEBUGGABLE 判断而非 BuildConfig（本模块未开 buildConfig 特性）：
        // release 包 FLAG_DEBUGGABLE 不置位，线上不开放调试端口。
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        }
        // 单次 DataStore 快照预热 UI 热流状态、缓存配额与日志级别（消除冷启动串行读与首帧视图闪切）
        val repo = FurRepository.getInstance(this@FurFlixApp)
        val startupPrefs = runCatching { repo.warmStartupStateSync() }.getOrNull()
        // 日志级别与多文件落盘会话尽早初始化，确保冷启动后的 CF/抓取/图片/调度事件完整入盘
        runCatching {
            val savedLevelName = startupPrefs?.get(androidx.datastore.preferences.core.stringPreferencesKey("log_level_name"))
                ?: runBlocking { repo.logLevelFlow.first() }
            com.furflix.app.data.log.AppLog.setLevel(
                runCatching {
                    com.furflix.app.data.log.AppLog.Level.valueOf(savedLevelName)
                }.getOrDefault(com.furflix.app.data.log.AppLog.Level.INFO)
            )
        }
        runCatching {
            val pkgInfo = packageManager.getPackageInfo(packageName, 0)
            val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
            val versionTag = "v${pkgInfo.versionName ?: "?"}($versionCode) API=${android.os.Build.VERSION.SDK_INT}"
            com.furflix.app.data.log.AppLog.init(this@FurFlixApp, versionTag)
        }.onFailure {
            runCatching { com.furflix.app.data.log.AppLog.init(this@FurFlixApp) }
        }
        // 前后台单一事实源：图片网络层闸门与后台预热协程都读它
        AppLifecycleTracker.install(this)
        // 全链路 UA 单一来源先于任何网络组件就绪（cf_clearance 的 UA 绑定
        // 要求抓取/图片/下载与验证 WebView 同 UA，见 UserAgent KDoc）
        com.furflix.app.data.remote.UserAgent.init(this)
        // 统一传输底座初始化：API 34+ 启用系统原生 HTTP/3 QUIC HttpEngine + 后台预热 FA 核心域 DNS
        com.furflix.app.data.remote.ScraperTransport.init(this)
        FurAffinityScraper.init(this)
        runCatching {
            ImageLoaderFactory.diskCacheLimitBytes =
                startupPrefs?.get(androidx.datastore.preferences.core.longPreferencesKey("image_cache_limit_bytes"))
                    ?: runBlocking { repo.imageCacheLimitFlow.first() }
        }
        // Route ALL Coil loads (even bare AsyncImage calls) through our loader,
        // which carries FA headers/cookies and the GIF decoder for animated avatars.
        SingletonImageLoader.setUnsafe(ImageLoaderFactory.getInstance(this))
        // CF 静默验证执行器与取消器注入：挑战先走无 UI 后台 WebView（CloudflareSilentVerifier），
        // 升级人工/取消时销毁静默 WebView，确保两套 WebView 绝不共存争抢 cookie
        com.furflix.app.data.remote.CloudflareGate.silentLauncher = { url ->
            com.furflix.app.data.remote.CloudflareSilentVerifier.start(this, url)
        }
        com.furflix.app.data.remote.CloudflareGate.silentCanceller = {
            com.furflix.app.data.remote.CloudflareSilentVerifier.cancelActive()
        }
        // 弱网/断网短路：验证 WebView 在无可用出口时必然超时失败，一轮轮拉起
        // 只会表现为"反复过验证"。只认 VALIDATED（系统已确认能连通互联网）的
        // 活动网络；探测异常时按可用处理，不误伤验证链路。
        com.furflix.app.data.remote.CloudflareGate.networkAvailable = {
            runCatching {
                val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                val network = cm?.activeNetwork
                val caps = network?.let { cm.getNetworkCapabilities(it) }
                caps != null &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.getOrDefault(true)
        }
        // 验证通过即驱逐全链路连接池（原生 HTTP/3 引擎轮换 + 共享 OkHttp 连接池清空）：
        // 旧连接带被拒历史，不清池重试仍 403
        com.furflix.app.data.remote.CloudflareGate.onResolved = {
            com.furflix.app.data.remote.ScraperTransport.evictAll()
            com.furflix.app.data.remote.FurAffinityScraper.evictConnectionPool()
            ImageLoaderFactory.evictConnectionPool()
            com.furflix.app.data.remote.FaMediaClient.evictConnectionPool()
            com.furflix.app.data.download.DownloadManager.evictConnectionPool()
            // 过盾是限速器最重要的反馈点：日志里带两车道当前窗口/惩罚剩余及传输层统计
            com.furflix.app.data.log.AppLog.info(
                "Throttle",
                "post-clearance doc=${com.furflix.app.data.remote.ScrapeThrottle.stats(com.furflix.app.data.remote.ScrapeThrottle.Lane.DOCUMENT)} " +
                    "asset=${com.furflix.app.data.remote.ScrapeThrottle.stats(com.furflix.app.data.remote.ScrapeThrottle.Lane.ASSET)} " +
                    "h3=${com.furflix.app.data.remote.HttpEngineTransport.stats()} " +
                    "dns=${com.furflix.app.data.remote.ScraperDns.shared.stats()}"
            )
        }
        // 缓存碎片清理：旧版 PDF 临时残留 / 陈旧 .tmp / 文档缓存配额修剪
        CacheJanitor.cleanOnce(this)
        // 已下载作品登记表预热（后台线程）：让"软件内查看已下载作品"直接读本地
        // 文件而不重新下载；也覆盖本次改动之前下载的条目（靠文件名里的 postId）
        com.furflix.app.data.local.DownloadedMediaRegistry.warmUpOnce(this)
    }

    companion object {
        lateinit var instance: FurFlixApp
            private set
    }
}
