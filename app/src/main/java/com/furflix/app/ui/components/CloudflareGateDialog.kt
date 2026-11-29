package com.furflix.app.ui.components

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.furflix.app.R
import com.furflix.app.data.log.AppLog
import com.furflix.app.ui.theme.SubtleGray
import com.furflix.app.ui.theme.DarkBackground

/**
 * CF 验证处理模块的 UI 侧：抓取链路命中 Cloudflare 拦截时由
 * CloudflareGate.phase 的 Interactive 相位驱动弹出，加载被拦页让用户以真实 WebView
 * 完成人机验证（cookie 落入系统 CookieManager）；页面离开挑战态后自动
 * resolve() 回执，挂起的抓取协程随即重试。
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
            // 修"人工验证一片白屏"：Dialog 窗口默认继承主题 windowBackground
            // （浅色），WebView 加载/重定向间隙露出窗口白底。securePolicy 不影响
            // 背景；根治是把整个内容树垫在深色 Box 下并让 WebView 自身底色深色。
        )
    ) {
        // 深色垫底 Box：覆盖 Dialog 窗口全部 surface，WebView 未就位时无白底可露
        Box(modifier = Modifier
            .fillMaxSize()
            .background(com.furflix.app.ui.theme.DarkBackground)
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
    // 通过回执只发一次：挑战页的 meta-refresh 链与主动轮询都会命中
    val passed = remember(url) { java.util.concurrent.atomic.AtomicBoolean(false) }
    // 用户是否已亲手触碰验证页：真碰了就停止自动点击，不跟用户抢手势
    val userTouched = remember(url) { java.util.concurrent.atomic.AtomicBoolean(false) }
    var webViewRef by remember(url) { mutableStateOf<WebView?>(null) }

    fun completePass(view: WebView) {
        if (!passed.compareAndSet(false, true)) return
        val appCtx = view.context.applicationContext
        val fallbackUa = runCatching { view.settings.userAgentString }.getOrNull().orEmpty()
        fun finish(jsUa: String) {
            // 通过后读真实 navigator.userAgent 并持久化 + 跨子域同步 CF cookie，
            // 清掉会话快照旧 clearance (K-001) 再放行重试
            val resolvedUa = jsUa.ifBlank { fallbackUa }
            AppLog.info("CFDialog", "Interactive challenge passed for $url (uaLen=${resolvedUa.length})")
            com.furflix.app.data.remote.UserAgent.updateAndPersist(appCtx, resolvedUa)
            com.furflix.app.data.remote.FurSession.onCloudflareClearanceIssued(appCtx)
            com.furflix.app.data.remote.CloudflareGate.resolve()
        }
        runCatching {
            view.evaluateJavascript("(function(){return navigator.userAgent||'';})()") { raw ->
                finish(raw?.removeSurrounding("\"")?.trim().orEmpty())
            }
        }.onFailure { finish("") }
    }

    // 主动轮询：部分 Turnstile 子帧校验通过不会触发外层 onPageFinished
    LaunchedEffect(url, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        while (!passed.get()) {
            delay(1_000L)
            if (passed.get()) break
            CookieManager.getInstance().flush()
            view.evaluateJavascript(com.furflix.app.data.remote.CF_PASS_CHECK_JS) { result ->
                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                if (r == "OK") {
                    completePass(view)
                }
            }
        }
    }

    // 自动点击：人工兜底也不让用户白点。挑战控件是挑战脚本**稍后注入**的
    // （2026-11-29 实测：初始 HTML 里没有 #turnstile/iframe），早先只点 1.8s/4.6s
    // 两轮会整轮错过——改成持续补点：首轮 1.8s，之后每 3s 一轮，最多
    // [DIALOG_AUTO_CLICK_MAX_ROUNDS] 轮；用户亲手碰了页面或已通过即停手。
    LaunchedEffect(url, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        delay(DIALOG_AUTO_CLICK_FIRST_MS)
        var rounds = 0
        while (!passed.get() && !userTouched.get() && rounds < DIALOG_AUTO_CLICK_MAX_ROUNDS) {
            rounds++
            com.furflix.app.data.remote.CloudflareClicker.attempt(view, "dialog#$rounds")
            delay(DIALOG_AUTO_CLICK_REPEAT_MS)
        }
    }

    // 对话框关闭(通过或用户取消)时销毁 WebView，防止后台继续加载占用内存/争抢 cookie
    DisposableEffect(url) {
        onDispose {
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
                // 移动视口：不设 useWideViewPort 会按桌面宽视口(~1293 CSS px)排版再
                // 缩小塞进屏幕（2026-11-29 日志），挑战控件被缩得很小、坐标换算失真
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                // WebView 自身底色设深色：加载中/重定向间隙露出的是 WebView 底色
                // 而非默认白——"人工验证一片白屏"的另一半根因
                setBackgroundColor(android.graphics.Color.parseColor("#121212"))
                // 验证 WebView 不设 UA：Android 原生 UA 与平台/TLS 指纹一致，
                // CF 按合法客户端放行（桌面 UA 伪装 Windows 平台会被拒绝）。
                // 同时把运行时 UA 回写单一来源——验证即将签发的 cf_clearance
                // 按 UA 绑定，抓取链路必须与本 WebView 同 UA 才能吃到通行证
                com.furflix.app.data.remote.UserAgent.update(settings.userAgentString)
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                // 预置会话 cookie（登录用户以登录态过盾，避免访客/登录指纹分裂）
                com.furflix.app.data.remote.FurSession.seedCookiesToCookieManager()

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = false

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        if (passed.get() || view == null) return
                        // 挑战通过判据与静默验证器共用同一份 JS（CF_PASS_CHECK_JS）：
                        // 页面标题/内容离开挑战态；延迟 800ms 躲开挑战骨架的
                        // meta-refresh 中间帧。注意**不把** cf-error-details 当
                        // "仍在挑战"——封禁/限流错误页在抓取层已被 classifyCloudflare
                        // 判为 BLOCK、根本不会路由到本对话框。
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (passed.get()) return@postDelayed
                            view.evaluateJavascript(
                                com.furflix.app.data.remote.CF_PASS_CHECK_JS
                            ) { result ->
                                val r = result?.removeSurrounding("\"")?.trim() ?: ""
                                if (r == "OK") {
                                    completePass(view)
                                }
                            }
                        }, 800)
                    }
                }
                webChromeClient = WebChromeClient()
                // 用户亲手触摸即视为接管：合成手势（CloudflareClicker）期间不记，
                // 其余 DOWN 都算用户自己在操作，自动点击随即让位
                setOnTouchListener { _, event ->
                    if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN &&
                        !com.furflix.app.data.remote.CloudflareClicker.syntheticGestureActive
                    ) {
                        userTouched.set(true)
                    }
                    false
                }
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

private const val LOADED_TAG = "cf_gate_loaded"

/** 对话框内自动点击：首轮延迟（等挑战骨架渲染） */
private const val DIALOG_AUTO_CLICK_FIRST_MS = 1_200L

/** 对话框内自动点击：补点间隔（挑战控件由脚本稍后注入，需持续探测） */
private const val DIALOG_AUTO_CLICK_REPEAT_MS = 2_500L

/** 对话框内自动点击：最多补点轮数（约半分钟，之后完全交给用户） */
private const val DIALOG_AUTO_CLICK_MAX_ROUNDS = 10
