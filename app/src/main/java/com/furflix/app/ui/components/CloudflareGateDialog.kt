package com.furflix.app.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.toColorInt
import com.furflix.app.R
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.remote.CF_FINGERPRINT_JS
import com.furflix.app.data.remote.CF_SHADOW_HOOK_JS
import com.furflix.app.data.remote.CloudflareAutoSolver
import com.furflix.app.data.remote.UserAgent
import com.furflix.app.data.remote.hasCfClearanceCookie
import com.furflix.app.ui.theme.DarkBackground
import com.furflix.app.ui.theme.SubtleGray

/**
 * CF 验证处理模块的 UI 侧：抓取链路命中 Cloudflare 拦截时由
 * CloudflareGate.phase 的 Interactive 相位驱动弹出。
 *
 * 2026-12 起对话框**自带自动求解**（[CloudflareAutoSolver]）：打开即注入指纹对齐、
 * 轮询通过判据、自动点击「我不是机器人」（页内复选框走 JS，跨域 Turnstile iframe
 * 走原生触摸注入），无需用户操作即可自动通过；同时保留完整交互能力——用户随时可
 * 亲手点复选框或完成更复杂的挑战，两条路径不冲突（自动点击带节律闸门，人工点击
 * 优先级天然更高）。
 *
 * 通过后页面离开挑战态 → resolve() 回执，挂起的抓取协程随即重试。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudflareGateDialog(
    url: String,
    onDismiss: () -> Unit
) {
    LaunchedEffect(url) {
        AppLog.info("CFDialog", "Interactive verification dialog opened for $url")
    }
    Dialog(
        onDismissRequest = {
            AppLog.info("CFDialog", "Interactive dialog dismissed ($url)")
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            // 修\"人工验证一片白屏\"：Dialog 窗口默认继承主题 windowBackground
            // （浅色），WebView 加载/重定向间隙露出窗口白底。根治是把整个内容树
            // 垫在深色 Box 下并让 WebView 自身底色深色。
        )
    ) {
        // 深色垫底 Box：覆盖 Dialog 窗口全部 surface，WebView 未就位时无白底可露
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DarkBackground)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = DarkBackground
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.cf_gate_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(R.string.cf_gate_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = SubtleGray
                            )
                        }
                        IconButton(onClick = {
                            AppLog.info("CFDialog", "Interactive dialog close clicked ($url)")
                            onDismiss()
                        }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = SubtleGray
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .navigationBarsPadding()
                    ) {
                        CloudflareGateWebView(url = url)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CloudflareGateWebView(url: String) {
    // 通过回执只发一次：自动求解、onPageFinished、meta-refresh 都可能命中
    val passed = remember(url) { java.util.concurrent.atomic.AtomicBoolean(false) }
    var webViewRef by remember(url) { mutableStateOf<WebView?>(null) }
    var solverRef by remember(url) { mutableStateOf<CloudflareAutoSolver?>(null) }

    fun completePass(view: WebView) {
        if (!passed.compareAndSet(false, true)) return
        solverRef?.stop()
        val appCtx = view.context.applicationContext
        val fallbackUa = runCatching { view.settings.userAgentString }.getOrNull().orEmpty()
        fun finish(jsUa: String) {
            // 通过后读真实 navigator.userAgent 并持久化 + 跨子域同步 CF cookie，
            // 清掉会话快照旧 clearance (K-001) 再放行重试
            val resolvedUa = jsUa.ifBlank { fallbackUa }
            AppLog.info("CFDialog", "Interactive challenge passed for $url (uaLen=${resolvedUa.length})")
            UserAgent.updateAndPersist(appCtx, resolvedUa)
            com.furflix.app.data.remote.FurSession.onCloudflareClearanceIssued(appCtx)
            com.furflix.app.data.remote.CloudflareGate.resolve()
        }
        runCatching {
            view.evaluateJavascript("(function(){return navigator.userAgent||'';})()") { raw ->
                finish(raw?.removeSurrounding("\"")?.trim().orEmpty())
            }
        }.onFailure { finish("") }
    }

    // 自动求解器生命周期：WebView 就位后启动，对话框销毁时停止。
    // 人工操作不被阻断——自动点击有 320ms 节律闸门，用户手指永远抢得过它。
    LaunchedEffect(url, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        if (solverRef != null) return@LaunchedEffect
        val solver = CloudflareAutoSolver(
            webView = view,
            softDeadlineMs = INTERACTIVE_SOLVE_WINDOW_MS,
            onPassed = { completePass(view) },
            onExhausted = { reason ->
                // 人工框里自动求解放弃不弹错：用户仍可自己完成，框继续开着
                AppLog.info("CFDialog", "dialog auto-solve gave up ($reason); manual path remains")
            },
            beforePassCheck = {
                CookieManager.getInstance().flush()
                if (hasCfClearanceCookie()) solverRef?.onClearanceIssued()
            }
        )
        solverRef = solver
        solver.start()
    }

    // 对话框关闭（通过或用户取消）时销毁 WebView，防止后台继续加载占用内存/争抢 cookie
    DisposableEffect(url) {
        onDispose {
            solverRef?.stop()
            solverRef = null
            webViewRef?.let { wv ->
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
            webViewRef = null
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                webViewRef = this
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                @Suppress("DEPRECATION")
                settings.databaseEnabled = true
                // 视口宽=device-width：探测 rect 与原生触摸换算同一坐标系
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = false
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                // 焦点：AndroidView 托管的 WebView 在对话框里可能不持窗口焦点，
                // 无焦点时注入的 MotionEvent 会被丢弃（dispatched=true 但页面无响应）。
                // 自动点击依赖输入管线，因此必须显式可聚焦并主动请求焦点。
                isFocusable = true
                isFocusableInTouchMode = true
                requestFocus()
                // WebView 自身底色设深色：加载中/重定向间隙露出的是 WebView 底色
                // 而非默认白——\"人工验证一片白屏\"的另一半根因
                setBackgroundColor("#121212".toColorInt())
                // 验证 WebView 不设 UA：Android 原生 UA 与平台/TLS 指纹一致，
                // CF 按合法客户端放行（桌面 UA 伪装 Windows 平台会被拒绝）。
                // 同时把运行时 UA 回写单一来源——验证即将签发的 cf_clearance
                // 按 UA 绑定，抓取链路必须与本 WebView 同 UA 才能吃到通行证
                UserAgent.update(settings.userAgentString)
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                // 预置会话 cookie（登录用户以登录态过盾，避免访客/登录指纹分裂）
                com.furflix.app.data.remote.FurSession.seedCookiesToCookieManager()

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = false

                    override fun onPageStarted(
                        view: WebView?,
                        startedUrl: String?,
                        favicon: android.graphics.Bitmap?
                    ) {
                        super.onPageStarted(view, startedUrl, favicon)
                        if (passed.get() || view == null) return
                        // 必须在页面脚本执行前钩住 attachShadow：Turnstile 的 iframe 装在
                        // closed shadow root 里，页面跑完再钩就拿不到这个 root 的引用了。
                        runCatching { view.evaluateJavascript(CF_SHADOW_HOOK_JS, null) }
                        runCatching { view.evaluateJavascript(CF_FINGERPRINT_JS, null) }
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        if (passed.get() || view == null) return
                        // 导航/重载后文档重建：补一次钩子、指纹重注、控件登台与布局
                        // 稳定状态清零；通过判据由求解器的 tick 循环负责
                        runCatching { view.evaluateJavascript(CF_SHADOW_HOOK_JS, null) }
                        runCatching { view.evaluateJavascript(CF_FINGERPRINT_JS, null) }
                        solverRef?.onPageLoaded()
                    }
                }
                webChromeClient = WebChromeClient()
                // loadUrl 延迟到首帧后（update 块）：Dialog surface 完成首次布局前
                // 发起挑战加载，重定向链会被挂起——白屏转圈的另一半时序根因
            }
        },
        update = { webView ->
            // attach 完成（首帧）后再发起挑战加载，且只发一次
            if (webView.tag == LOADED_TAG) return@AndroidView
            webView.tag = LOADED_TAG
            webView.post { webView.loadUrl(url) }
        }
    )
}

/**
 * 人工框内自动求解的窗口上限：比静默路径宽（用户在场，框开着不算白耗），
 * 但仍设上限——求解器停手后用户可继续手点，互不阻塞。
 */
private const val INTERACTIVE_SOLVE_WINDOW_MS = 90_000L

private const val LOADED_TAG = "cf_gate_loaded"
