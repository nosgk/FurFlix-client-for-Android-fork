package com.furay.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.furay.app.R
import com.furay.app.data.local.DocFileCache
import com.furay.app.data.remote.Compression
import com.furay.app.data.remote.FurAffinityScraper
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val RUFFLE_VERSION = "0.8.0"
private const val RUFFLE_CACHE_DIR = "ruffle_0_8_0"
private const val RUFFLE_VIRTUAL_PREFIX = "https://d.furaffinity.net/__ruffle_0_8_0__/"
private const val LOCAL_SWF_VIRTUAL_URL = "https://d.furaffinity.net/__local_swf__/cached.swf"
private const val FLASH_PREFS_NAME = "flash_player_prefs_v1"

private val RUFFLE_CDN_BASES = listOf(
    "https://cdn.jsdelivr.net/npm/@ruffle-rs/ruffle@$RUFFLE_VERSION/",
    "https://unpkg.com/@ruffle-rs/ruffle@$RUFFLE_VERSION/"
)

private val ruffleHttpClient: OkHttpClient by lazy {
    Compression.install(
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
    ).build()
}

private val CORS_HEADERS = mapOf(
    "Access-Control-Allow-Origin" to "*",
    "Cache-Control" to "public, max-age=31536000"
)

private enum class FlashRenderScale(val prefValue: String, val dprJs: String) {
    FAST("fast", "0.75"),
    BALANCED("balanced", "1.0"),
    NATIVE("native", "(window.devicePixelRatio || 1)");

    companion object {
        fun fromPref(v: String?): FlashRenderScale =
            entries.firstOrNull { it.prefValue == v } ?: BALANCED
    }
}

private enum class FlashQuality(val prefValue: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high");

    companion object {
        fun fromPref(v: String?): FlashQuality =
            entries.firstOrNull { it.prefValue == v } ?: MEDIUM
    }
}

private enum class FlashRenderer(val prefValue: String, val jsValue: String) {
    WEBGL("webgl", "\"webgl\""),
    AUTO("auto", "null"),
    CANVAS("canvas", "\"canvas\"");

    companion object {
        fun fromPref(v: String?): FlashRenderer =
            entries.firstOrNull { it.prefValue == v } ?: WEBGL
    }
}

private enum class FlashDpadMode(val prefValue: String) {
    ARROWS("arrows"),
    WASD("wasd");

    companion object {
        fun fromPref(v: String?): FlashDpadMode =
            entries.firstOrNull { it.prefValue == v } ?: ARROWS
    }
}

private data class FlashVirtualKey(
    val key: String,
    val code: String,
    val keyCode: Int
)

private object FlashKeys {
    val UP = FlashVirtualKey("ArrowUp", "ArrowUp", 38)
    val DOWN = FlashVirtualKey("ArrowDown", "ArrowDown", 40)
    val LEFT = FlashVirtualKey("ArrowLeft", "ArrowLeft", 37)
    val RIGHT = FlashVirtualKey("ArrowRight", "ArrowRight", 39)

    val W = FlashVirtualKey("w", "KeyW", 87)
    val S = FlashVirtualKey("s", "KeyS", 83)
    val A = FlashVirtualKey("a", "KeyA", 65)
    val D = FlashVirtualKey("d", "KeyD", 68)

    val SPACE = FlashVirtualKey(" ", "Space", 32)
    val ENTER = FlashVirtualKey("Enter", "Enter", 13)
    val Z = FlashVirtualKey("z", "KeyZ", 90)
    val X = FlashVirtualKey("x", "KeyX", 88)
    val SHIFT = FlashVirtualKey("Shift", "ShiftLeft", 16)
    val CTRL = FlashVirtualKey("Control", "ControlLeft", 17)
    val ESC = FlashVirtualKey("Escape", "Escape", 27)
}

/**
 * 锁定触摸事件的 WebView 子类：在所有触摸阶段向父容器宣告独占触摸，
 * 与外层 HorizontalPager 的 userScrollEnabled 双重防护，避免玩 Flash 游戏
 * 左右滑动时误触发作品切换。
 */
private class TouchLockedWebView(context: Context) : WebView(context) {
    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        return super.onTouchEvent(event)
    }
}

private class FlashJsBridge(
    private val mainHandler: Handler,
    private val onReadyCallback: () -> Unit,
    private val onFpsCallback: (Int) -> Unit,
    private val onErrorCallback: () -> Unit
) {
    @JavascriptInterface
    fun onReady() {
        mainHandler.post(onReadyCallback)
    }

    @JavascriptInterface
    fun onFps(fps: Int) {
        mainHandler.post { onFpsCallback(fps.coerceIn(0, 240)) }
    }

    @JavascriptInterface
    fun onError() {
        mainHandler.post(onErrorCallback)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Flash 全屏播放器（基于 Ruffle 0.8.0）：
 * - 通过虚拟同源拦截将 Ruffle 0.8.0 JS/WASM 缓存到磁盘，首启加速且支持已缓存 Flash 离线运行；
 * - 移动端深度帧率优化：可控渲染 DPR（默认 1.0×，相对 3× 屏削减 9× GPU 像素填充）、WebGL 后端与画质分级；
 * - 全屏触摸隔离（不会误触外层切换作品）+ 多点触控虚拟手柄（8 向 D-Pad / WASD + 动作键 + 透明度可调）；
 * - 支持一键横竖屏切换、暂停/静音/软键盘呼出与实时 FPS 监控。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FlashPlayerViewer(
    swfUrl: String,
    pageUrl: String,
    onClose: () -> Unit,
    localFile: File? = null,
    title: String = "",
    author: String = "",
    postId: String = "",
    coverUrl: String = ""
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(FLASH_PREFS_NAME, Context.MODE_PRIVATE)
    }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var pageReady by remember { mutableStateOf(false) }
    var engineError by remember { mutableStateOf(false) }
    var currentFps by remember { mutableIntStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var toolbarExpanded by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }

    var showGamepad by remember {
        mutableStateOf(prefs.getBoolean("show_gamepad", true))
    }
    var renderScale by remember {
        mutableStateOf(FlashRenderScale.fromPref(prefs.getString("render_scale", null)))
    }
    var quality by remember {
        mutableStateOf(FlashQuality.fromPref(prefs.getString("quality", null)))
    }
    var renderer by remember {
        mutableStateOf(FlashRenderer.fromPref(prefs.getString("renderer", null)))
    }
    var dpadMode by remember {
        mutableStateOf(FlashDpadMode.fromPref(prefs.getString("dpad_mode", null)))
    }
    var gamepadOpacity by remember {
        mutableFloatStateOf(prefs.getFloat("gamepad_opacity", 0.52f).coerceIn(0.25f, 0.85f))
    }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedKey by remember { mutableStateOf<String?>(null) }

    val sendKeyEvent = remember {
        { type: String, key: FlashVirtualKey ->
            val wv = webViewRef
            if (wv != null) {
                val escapedKey = key.key.replace("\\", "\\\\").replace("\"", "\\\"")
                val js = "window.__furKey&&window.__furKey(\"$type\",\"$escapedKey\",\"${key.code}\",${key.keyCode});"
                wv.evaluateJavascript(js, null)
            }
        }
    }

    val releaseAllKeys = remember {
        {
            webViewRef?.evaluateJavascript("window.__furReleaseAllKeys&&window.__furReleaseAllKeys();", null)
            Unit
        }
    }

    // 退出时恢复系统默认方向并释放按键状态
    DisposableEffect(activity) {
        onDispose {
            releaseAllKeys()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 当隐藏虚拟手柄或切换 D-Pad 模式时立即释放残留按下状态，避免方向键卡死
    LaunchedEffect(showGamepad, dpadMode, isPaused) {
        if (!showGamepad || isPaused) {
            releaseAllKeys()
        }
    }

    BackHandler {
        if (showSettings) {
            showSettings = false
        } else {
            onClose()
        }
    }

    val effectiveSwfUrl = remember(swfUrl, localFile) {
        if (localFile != null && localFile.isFile) LOCAL_SWF_VIRTUAL_URL else swfUrl
    }
    val loadKey = "$effectiveSwfUrl|${renderScale.prefValue}|${quality.prefValue}|${renderer.prefValue}|$reloadNonce"

    // 配置变更或手动重载时，安全重新注入 Ruffle 壳页（跳过首次已由 factory 加载的情况）
    LaunchedEffect(loadKey, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (lastLoadedKey == loadKey) return@LaunchedEffect
        lastLoadedKey = loadKey
        pageReady = false
        engineError = false
        currentFps = 0
        isPaused = false
        releaseAllKeys()
        loadRuffleShell(
            webView = wv,
            swfUrl = effectiveSwfUrl,
            renderScale = renderScale,
            quality = quality,
            renderer = renderer
        )
    }

    val accentColor = MaterialTheme.colorScheme.primary
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val appContext = remember(context) { context.applicationContext }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TouchLockedWebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setBackgroundColor(android.graphics.Color.BLACK)

                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false

                    addJavascriptInterface(
                        FlashJsBridge(
                            mainHandler = mainHandler,
                            onReadyCallback = {
                                pageReady = true
                                engineError = false
                            },
                            onFpsCallback = { fps ->
                                currentFps = fps
                            },
                            onErrorCallback = {
                                pageReady = true
                                engineError = true
                            }
                        ),
                        "FurFlashBridge"
                    )

                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val url = request?.url?.toString() ?: return null

                            // 1) Ruffle 0.8.0 脚本与 WASM 磁盘缓存拦截（免 CORS、二启秒开、离线可玩）
                            if (url.startsWith(RUFFLE_VIRTUAL_PREFIX)) {
                                val fileName = url
                                    .removePrefix(RUFFLE_VIRTUAL_PREFIX)
                                    .substringBefore('?')
                                    .substringBefore('#')
                                return interceptRuffleAsset(appContext, fileName)
                            }

                            // 2) 本地已缓存 SWF 直读（已缓存 → Flash 离线播放路径）
                            if (localFile != null && url == LOCAL_SWF_VIRTUAL_URL) {
                                if (!localFile.isFile) return null
                                return WebResourceResponse(
                                    "application/x-shockwave-flash",
                                    null,
                                    200,
                                    "OK",
                                    CORS_HEADERS,
                                    localFile.inputStream()
                                )
                            }

                            // 3) 在线 SWF 走 DocFileCache 缓存落盘并记录元数据，自动归档至「已缓存 → Flash」
                            if (swfUrl.isNotBlank() && url.equals(swfUrl, ignoreCase = true)) {
                                val file = runCatching {
                                    runBlocking {
                                        DocFileCache.obtain(appContext, url, "swf") {
                                            FurAffinityScraper.fetchBinary(url, maxBytes = 64_000_000)
                                        }
                                    }
                                }.getOrNull() ?: return null

                                DocFileCache.recordMetadata(
                                    context = appContext,
                                    url = url,
                                    ext = "swf",
                                    title = title,
                                    author = author,
                                    postId = postId,
                                    coverUrl = coverUrl
                                )
                                return WebResourceResponse(
                                    "application/x-shockwave-flash",
                                    null,
                                    200,
                                    "OK",
                                    CORS_HEADERS,
                                    file.inputStream()
                                )
                            }

                            return null
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            // 给 Ruffle 挂载留出首帧时间，由 JS bridge onReady 精确置位；兜底仍允许退出加载态
                            mainHandler.postDelayed({
                                if (!pageReady) pageReady = true
                            }, 1800L)
                        }
                    }

                    webViewRef = this
                    lastLoadedKey = loadKey
                    loadRuffleShell(
                        webView = this,
                        swfUrl = effectiveSwfUrl,
                        renderScale = renderScale,
                        quality = quality,
                        renderer = renderer
                    )
                }
            },
            onRelease = { wv ->
                mainHandler.removeCallbacksAndMessages(null)
                if (webViewRef === wv) webViewRef = null
                runCatching { wv.stopLoading() }
                runCatching { wv.onPause() }
                runCatching { wv.removeJavascriptInterface("FurFlashBridge") }
                runCatching { wv.webChromeClient = null }
                runCatching { wv.webViewClient = WebViewClient() }
                runCatching { wv.loadUrl("about:blank") }
                runCatching { wv.removeAllViews() }
                runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
                runCatching { wv.destroy() }
            }
        )

        // 加载中指示器
        if (!pageReady) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(40.dp),
                    color = accentColor
                )
                Text(
                    text = stringResource(R.string.flash_loading_engine),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
        }

        // 引擎加载失败提示
        if (engineError) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xD91A1A20),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.flash_engine_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlashActionPill(
                            text = stringResource(R.string.flash_cd_reload),
                            active = true,
                            accentColor = accentColor,
                            onClick = { reloadNonce++ }
                        )
                        if (pageUrl.isNotBlank()) {
                            FlashActionPill(
                                text = stringResource(R.string.cd_open_in_browser),
                                active = false,
                                accentColor = accentColor,
                                onClick = { openInBrowser(context, pageUrl) }
                            )
                        }
                    }
                }
            }
        }

        // 虚拟手柄多点触控覆盖层
        AnimatedVisibility(
            visible = showGamepad,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = if (isLandscape) 20.dp else 14.dp,
                        vertical = if (isLandscape) 14.dp else 22.dp
                    )
            ) {
                // 左侧 8 向多点触控方向盘（支持滑动斜向）
                VirtualDpad(
                    modifier = Modifier.align(Alignment.BottomStart),
                    dpadMode = dpadMode,
                    opacity = gamepadOpacity,
                    accentColor = accentColor,
                    onKeyChange = { key, down ->
                        if (down) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendKeyEvent(if (down) "keydown" else "keyup", key)
                    }
                )

                // 右侧动作键组（Space / Z / X / Enter + 顶部辅助键 Esc / Shift / Ctrl）
                VirtualActionPad(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    opacity = gamepadOpacity,
                    accentColor = accentColor,
                    onKeyChange = { key, down ->
                        if (down) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendKeyEvent(if (down) "keydown" else "keyup", key)
                    }
                )
            }
        }

        // 顶部浮动控制栏（可一键收起，减少画面遮挡）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左上状态胶囊：收起/展开 + 实时 FPS + 离线标识
            Surface(
                shape = CircleShape,
                color = Color(0xB3121216),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (toolbarExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(
                            if (toolbarExpanded) R.string.flash_cd_hide_toolbar else R.string.flash_cd_show_toolbar
                        ),
                        tint = Color.White,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable {
                                toolbarExpanded = !toolbarExpanded
                                if (!toolbarExpanded) showSettings = false
                            }
                    )
                    if (currentFps > 0) {
                        val fpsColor = when {
                            currentFps >= 45 -> Color(0xFF4ADE80)
                            currentFps >= 25 -> Color(0xFFFBBF24)
                            else -> Color(0xFFF87171)
                        }
                        Text(
                            text = stringResource(R.string.flash_fps_badge, currentFps),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = fpsColor
                        )
                    }
                    if (localFile != null) {
                        Text(
                            text = stringResource(R.string.flash_offline_ready),
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor
                        )
                    }
                }
            }

            // 右上操作胶囊
            Surface(
                shape = CircleShape,
                color = Color(0xB3121216),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (toolbarExpanded) {
                        FlashToolbarIconButton(
                            icon = Icons.Default.SportsEsports,
                            contentDescription = stringResource(R.string.flash_gamepad_toggle),
                            active = showGamepad,
                            accentColor = accentColor,
                            onClick = {
                                showGamepad = !showGamepad
                                prefs.edit().putBoolean("show_gamepad", showGamepad).apply()
                            }
                        )
                        FlashToolbarIconButton(
                            icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = stringResource(
                                if (isPaused) R.string.flash_cd_resume else R.string.flash_cd_pause
                            ),
                            active = isPaused,
                            accentColor = accentColor,
                            onClick = {
                                isPaused = !isPaused
                                webViewRef?.evaluateJavascript(
                                    if (isPaused) "window.__furSetPaused&&window.__furSetPaused(true);"
                                    else "window.__furSetPaused&&window.__furSetPaused(false);",
                                    null
                                )
                            }
                        )
                        FlashToolbarIconButton(
                            icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(
                                if (isMuted) R.string.flash_cd_unmute else R.string.flash_cd_mute
                            ),
                            active = isMuted,
                            accentColor = accentColor,
                            onClick = {
                                isMuted = !isMuted
                                webViewRef?.evaluateJavascript(
                                    if (isMuted) "window.__furSetMuted&&window.__furSetMuted(true);"
                                    else "window.__furSetMuted&&window.__furSetMuted(false);",
                                    null
                                )
                            }
                        )
                        FlashToolbarIconButton(
                            icon = Icons.Default.ScreenRotation,
                            contentDescription = stringResource(R.string.flash_cd_rotate),
                            active = isLandscape,
                            accentColor = accentColor,
                            onClick = {
                                activity?.requestedOrientation = if (isLandscape) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            }
                        )
                        FlashToolbarIconButton(
                            icon = Icons.Default.Keyboard,
                            contentDescription = stringResource(R.string.flash_cd_keyboard),
                            active = false,
                            accentColor = accentColor,
                            onClick = {
                                webViewRef?.let { wv ->
                                    wv.requestFocus()
                                    wv.evaluateJavascript("window.__furOpenKeyboard&&window.__furOpenKeyboard();", null)
                                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                    imm?.showSoftInput(wv, InputMethodManager.SHOW_IMPLICIT)
                                }
                            }
                        )
                        FlashToolbarIconButton(
                            icon = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.flash_cd_settings),
                            active = showSettings,
                            accentColor = accentColor,
                            onClick = { showSettings = !showSettings }
                        )
                        if (pageUrl.isNotBlank()) {
                            FlashToolbarIconButton(
                                icon = Icons.Default.OpenInBrowser,
                                contentDescription = stringResource(R.string.cd_open_in_browser),
                                active = false,
                                accentColor = accentColor,
                                onClick = { openInBrowser(context, pageUrl) }
                            )
                        }
                    }
                    FlashToolbarIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        active = false,
                        accentColor = accentColor,
                        onClick = onClose
                    )
                }
            }
        }

        // 性能与虚拟手柄设置面板
        AnimatedVisibility(
            visible = showSettings,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 56.dp, end = 12.dp, start = 12.dp)
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 320.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xE614141A),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.flash_settings_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.flash_cd_reload),
                            tint = accentColor,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable {
                                    reloadNonce++
                                    showSettings = false
                                }
                        )
                    }

                    // 渲染分辨率（直接控制 devicePixelRatio，移动端提帧核心）
                    FlashSettingOptionGroup(
                        title = stringResource(R.string.flash_render_scale),
                        options = listOf(
                            FlashRenderScale.FAST to stringResource(R.string.flash_scale_perf),
                            FlashRenderScale.BALANCED to stringResource(R.string.flash_scale_balanced),
                            FlashRenderScale.NATIVE to stringResource(R.string.flash_scale_native)
                        ),
                        selected = renderScale,
                        accentColor = accentColor,
                        onSelect = { next ->
                            renderScale = next
                            prefs.edit().putString("render_scale", next.prefValue).apply()
                        }
                    )

                    // 画质等级
                    FlashSettingOptionGroup(
                        title = stringResource(R.string.flash_quality),
                        options = listOf(
                            FlashQuality.LOW to stringResource(R.string.flash_quality_low),
                            FlashQuality.MEDIUM to stringResource(R.string.flash_quality_medium),
                            FlashQuality.HIGH to stringResource(R.string.flash_quality_high)
                        ),
                        selected = quality,
                        accentColor = accentColor,
                        onSelect = { next ->
                            quality = next
                            prefs.edit().putString("quality", next.prefValue).apply()
                        }
                    )

                    // 渲染后端
                    FlashSettingOptionGroup(
                        title = stringResource(R.string.flash_renderer),
                        options = listOf(
                            FlashRenderer.WEBGL to stringResource(R.string.flash_renderer_webgl),
                            FlashRenderer.AUTO to stringResource(R.string.flash_renderer_auto),
                            FlashRenderer.CANVAS to stringResource(R.string.flash_renderer_canvas)
                        ),
                        selected = renderer,
                        accentColor = accentColor,
                        onSelect = { next ->
                            renderer = next
                            prefs.edit().putString("renderer", next.prefValue).apply()
                        }
                    )

                    // 方向键映射
                    FlashSettingOptionGroup(
                        title = stringResource(R.string.flash_dpad_mode),
                        options = listOf(
                            FlashDpadMode.ARROWS to stringResource(R.string.flash_dpad_arrows),
                            FlashDpadMode.WASD to stringResource(R.string.flash_dpad_wasd)
                        ),
                        selected = dpadMode,
                        accentColor = accentColor,
                        onSelect = { next ->
                            dpadMode = next
                            prefs.edit().putString("dpad_mode", next.prefValue).apply()
                        }
                    )

                    // 手柄透明度
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(
                                R.string.flash_gamepad_opacity,
                                (gamepadOpacity * 100f).roundToInt()
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                        Slider(
                            value = gamepadOpacity,
                            onValueChange = { v ->
                                gamepadOpacity = v.coerceIn(0.25f, 0.85f)
                            },
                            onValueChangeFinished = {
                                prefs.edit().putFloat("gamepad_opacity", gamepadOpacity).apply()
                            },
                            valueRange = 0.25f..0.85f,
                            colors = SliderDefaults.colors(
                                thumbColor = accentColor,
                                activeTrackColor = accentColor,
                                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                            )
                        )
                    }
                }
            }
        }

        // 底部轻提示（虚拟手柄隐藏时才显示，避免与方向盘重叠）
        if (!showGamepad) {
            Text(
                text = stringResource(R.string.flash_ruffle_hint),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.45f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(14.dp)
            )
        }
    }
}

@Composable
private fun FlashToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (active) accentColor.copy(alpha = 0.24f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) accentColor else Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun <T> FlashSettingOptionGroup(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    accentColor: Color,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.78f)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                FlashActionPill(
                    text = label,
                    active = isSelected,
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f),
                    onClick = { if (!isSelected) onSelect(value) }
                )
            }
        }
    }
}

@Composable
private fun FlashActionPill(
    text: String,
    active: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (active) accentColor.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.08f),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) accentColor.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.14f)
        )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 8 向滑动多点触控方向盘：
 * 支持单指按住滑动自然触发斜向（如 上+右），且不与右侧动作键手势冲突。
 */
@Composable
private fun VirtualDpad(
    modifier: Modifier = Modifier,
    dpadMode: FlashDpadMode,
    opacity: Float,
    accentColor: Color,
    onKeyChange: (FlashVirtualKey, Boolean) -> Unit
) {
    val upKey = if (dpadMode == FlashDpadMode.WASD) FlashKeys.W else FlashKeys.UP
    val downKey = if (dpadMode == FlashDpadMode.WASD) FlashKeys.S else FlashKeys.DOWN
    val leftKey = if (dpadMode == FlashDpadMode.WASD) FlashKeys.A else FlashKeys.LEFT
    val rightKey = if (dpadMode == FlashDpadMode.WASD) FlashKeys.D else FlashKeys.RIGHT

    var activeKeys by remember(dpadMode) { mutableStateOf<Set<FlashVirtualKey>>(emptySet()) }

    DisposableEffect(dpadMode) {
        onDispose {
            activeKeys.forEach { onKeyChange(it, false) }
            activeKeys = emptySet()
        }
    }

    val padSize = 148.dp
    Box(
        modifier = modifier
            .size(padSize)
            .clip(CircleShape)
            .background(Color(0xFF14141A).copy(alpha = opacity * 0.55f))
            .border(1.dp, Color.White.copy(alpha = opacity * 0.4f), CircleShape)
            .pointerInput(dpadMode) {
                awaitPointerEventScope {
                    var current = emptySet<FlashVirtualKey>()
                    while (true) {
                        val event = awaitPointerEvent()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val cx = w * 0.5f
                        val cy = h * 0.5f
                        val threshold = minOf(w, h) * 0.14f

                        val next = mutableSetOf<FlashVirtualKey>()
                        for (change in event.changes) {
                            if (change.pressed) {
                                change.consume()
                                val dx = change.position.x - cx
                                val dy = change.position.y - cy
                                if (dy < -threshold) next += upKey
                                if (dy > threshold) next += downKey
                                if (dx < -threshold) next += leftKey
                                if (dx > threshold) next += rightKey
                            }
                        }

                        if (next != current) {
                            for (released in current - next) {
                                onKeyChange(released, false)
                            }
                            for (pressed in next - current) {
                                onKeyChange(pressed, true)
                            }
                            current = next
                            activeKeys = next
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val upLabel = if (dpadMode == FlashDpadMode.WASD) "W" else "▲"
        val downLabel = if (dpadMode == FlashDpadMode.WASD) "S" else "▼"
        val leftLabel = if (dpadMode == FlashDpadMode.WASD) "A" else "◀"
        val rightLabel = if (dpadMode == FlashDpadMode.WASD) "D" else "▶"

        DpadCap(
            label = upLabel,
            pressed = upKey in activeKeys,
            opacity = opacity,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
        )
        DpadCap(
            label = downLabel,
            pressed = downKey in activeKeys,
            opacity = opacity,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
        DpadCap(
            label = leftLabel,
            pressed = leftKey in activeKeys,
            opacity = opacity,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 8.dp)
        )
        DpadCap(
            label = rightLabel,
            pressed = rightKey in activeKeys,
            opacity = opacity,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp)
        )
        // 中心定位圆点
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = opacity * 0.25f))
        )
    }
}

@Composable
private fun DpadCap(
    label: String,
    pressed: Boolean,
    opacity: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (pressed) accentColor.copy(alpha = (opacity + 0.35f).coerceAtMost(0.95f))
                else Color.White.copy(alpha = opacity * 0.24f)
            )
            .border(
                width = 1.dp,
                color = if (pressed) accentColor else Color.White.copy(alpha = opacity * 0.45f),
                shape = RoundedCornerShape(12.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = if (pressed) 1f else (opacity + 0.3f).coerceAtMost(0.95f))
        )
    }
}

/**
 * 右侧独立多点触控动作按键区（可与左侧 D-Pad 及其他动作键同时按住）。
 */
@Composable
private fun VirtualActionPad(
    modifier: Modifier = Modifier,
    opacity: Float,
    accentColor: Color,
    onKeyChange: (FlashVirtualKey, Boolean) -> Unit
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 辅助功能键行：ESC / SHIFT / CTRL
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VirtualKeyButton(
                label = stringResource(R.string.flash_key_esc),
                key = FlashKeys.ESC,
                width = 48.dp,
                height = 30.dp,
                cornerRadius = 15.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
            VirtualKeyButton(
                label = stringResource(R.string.flash_key_shift),
                key = FlashKeys.SHIFT,
                width = 56.dp,
                height = 30.dp,
                cornerRadius = 15.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
            VirtualKeyButton(
                label = stringResource(R.string.flash_key_ctrl),
                key = FlashKeys.CTRL,
                width = 50.dp,
                height = 30.dp,
                cornerRadius = 15.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
        }

        // 上排动作键：Z / X
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VirtualKeyButton(
                label = "Z",
                key = FlashKeys.Z,
                width = 56.dp,
                height = 56.dp,
                cornerRadius = 28.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
            VirtualKeyButton(
                label = "X",
                key = FlashKeys.X,
                width = 56.dp,
                height = 56.dp,
                cornerRadius = 28.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
        }

        // 下排主键：SPACE（大键） + ENTER
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VirtualKeyButton(
                label = stringResource(R.string.flash_key_space),
                key = FlashKeys.SPACE,
                width = 88.dp,
                height = 52.dp,
                cornerRadius = 26.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
            VirtualKeyButton(
                label = stringResource(R.string.flash_key_enter),
                key = FlashKeys.ENTER,
                width = 66.dp,
                height = 52.dp,
                cornerRadius = 26.dp,
                opacity = opacity,
                accentColor = accentColor,
                onKeyChange = onKeyChange
            )
        }
    }
}

@Composable
private fun VirtualKeyButton(
    label: String,
    key: FlashVirtualKey,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    opacity: Float,
    accentColor: Color,
    onKeyChange: (FlashVirtualKey, Boolean) -> Unit
) {
    var pressed by remember(key) { mutableStateOf(false) }

    DisposableEffect(key) {
        onDispose {
            if (pressed) {
                onKeyChange(key, false)
                pressed = false
            }
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(shape)
            .background(
                if (pressed) accentColor.copy(alpha = (opacity + 0.35f).coerceAtMost(0.95f))
                else Color(0xFF14141A).copy(alpha = opacity * 0.72f)
            )
            .border(
                width = 1.dp,
                color = if (pressed) accentColor else Color.White.copy(alpha = opacity * 0.55f),
                shape = shape
            )
            .pointerInput(key) {
                awaitPointerEventScope {
                    var isDown = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val anyPressed = event.changes.any { it.pressed }
                        if (anyPressed) {
                            event.changes.forEach { if (it.pressed) it.consume() }
                        }
                        if (anyPressed != isDown) {
                            isDown = anyPressed
                            pressed = isDown
                            onKeyChange(key, isDown)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = if (height <= 34.dp) 10.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = if (pressed) 1f else (opacity + 0.35f).coerceAtMost(0.98f)),
            maxLines = 1
        )
    }
}

private fun openInBrowser(context: Context, pageUrl: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl)))
    }
}

private fun interceptRuffleAsset(context: Context, fileName: String): WebResourceResponse? {
    if (fileName.isBlank() || !fileName.matches(Regex("^[A-Za-z0-9._-]+$"))) {
        return null
    }
    // 跳过 .map 调试映射文件，避免无谓消耗 1.5 MB 流量
    if (fileName.endsWith(".map", ignoreCase = true)) {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            404,
            "Not Found",
            CORS_HEADERS,
            ByteArrayInputStream(ByteArray(0))
        )
    }
    if (!fileName.endsWith(".js", ignoreCase = true) &&
        !fileName.endsWith(".wasm", ignoreCase = true) &&
        !fileName.endsWith(".mjs", ignoreCase = true)
    ) {
        return null
    }

    val cacheDir = File(context.applicationContext.cacheDir, RUFFLE_CACHE_DIR).apply {
        if (!exists()) mkdirs()
    }
    val cachedFile = File(cacheDir, fileName)
    val file = if (cachedFile.isFile && cachedFile.length() > 0L) {
        cachedFile.setLastModified(System.currentTimeMillis())
        cachedFile
    } else {
        downloadRuffleAsset(fileName, cachedFile)
    } ?: return null

    val mime = when {
        fileName.endsWith(".wasm", ignoreCase = true) -> "application/wasm"
        else -> "application/javascript"
    }
    return WebResourceResponse(
        mime,
        null,
        200,
        "OK",
        CORS_HEADERS,
        file.inputStream()
    )
}

private fun downloadRuffleAsset(fileName: String, target: File): File? {
    for (base in RUFFLE_CDN_BASES) {
        val url = base + fileName
        val ok = runCatching {
            val req = Request.Builder().url(url).get().build()
            ruffleHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                try {
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (tmp.length() <= 0L) {
                        tmp.delete()
                        return@use false
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    true
                } catch (_: Exception) {
                    tmp.delete()
                    false
                }
            }
        }.getOrDefault(false)
        if (ok && target.isFile && target.length() > 0L) {
            return target
        }
    }
    return null
}

/**
 * 注入 Ruffle 0.8.0 移动端优化壳页：
 * - 提前覆写 window.devicePixelRatio（按所选渲染倍率），大幅降低高分屏 GPU 填充开销；
 * - 同源加载被本地缓存拦截的 ruffle.js / .wasm，离线亦可瞬间起播；
 * - 若双 CDN 首次均不可达，自动降级至 FA 官方内置 Ruffle 兜底；
 * - 内置虚拟键盘事件分发、无卡键保护、软键盘输入转发与轻量 FPS 监测。
 */
private fun loadRuffleShell(
    webView: WebView,
    swfUrl: String,
    renderScale: FlashRenderScale,
    quality: FlashQuality,
    renderer: FlashRenderer
) {
    val safeSwf = swfUrl
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("<", "\\u003C")
        .replace("\n", "")

    val html = """<!DOCTYPE html><html><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<style>
html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;touch-action:none;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none;}
#stage{position:fixed;inset:0;width:100%;height:100%;display:flex;align-items:center;justify-content:center;background:#000;touch-action:none;}
ruffle-player{width:100%;height:100%;display:block;touch-action:none;outline:none;}
#fur-ime{position:fixed;left:-9999px;top:0;width:1px;height:1px;opacity:0;border:0;padding:0;}
</style>
<script>
(function(){
  var origDpr = window.devicePixelRatio || 1;
  var targetDpr = ${renderScale.dprJs};
  var effectiveDpr = Math.min(origDpr, targetDpr);
  try {
    Object.defineProperty(window, 'devicePixelRatio', {
      get: function(){ return effectiveDpr; },
      configurable: true
    });
  } catch (_) {}

  window.RufflePlayer = window.RufflePlayer || {};
  window.RufflePlayer.config = {
    publicPath: "$RUFFLE_VIRTUAL_PREFIX",
    autoplay: "on",
    unmuteOverlay: "hidden",
    contextMenu: "off",
    splashScreen: false,
    wmode: "direct",
    quality: "${quality.prefValue}",
    preferredRenderer: ${renderer.jsValue},
    letterbox: "on",
    scale: "showAll",
    maxExecutionDuration: 15,
    allowScriptAccess: false,
    openUrlMode: "confirm"
  };

  window.__furPlayer = null;
  window.__furPressed = Object.create(null);

  window.__furKey = function(type, key, code, keyCode) {
    var p = window.__furPlayer;
    if (!p) return;
    if (type === "keydown") {
      window.__furPressed[code] = { key: key, code: code, keyCode: keyCode };
    } else if (type === "keyup") {
      delete window.__furPressed[code];
    }
    try {
      var target = (p.shadowRoot && p.shadowRoot.querySelector("canvas")) || p;
      if (type === "keydown") {
        try { p.focus({ preventScroll: true }); } catch (_) {}
        try { target.focus && target.focus({ preventScroll: true }); } catch (_) {}
      }
      var ev = new KeyboardEvent(type, {
        key: key,
        code: code,
        keyCode: keyCode,
        which: keyCode,
        bubbles: true,
        composed: true,
        cancelable: true
      });
      target.dispatchEvent(ev);
    } catch (_) {}
  };

  window.__furReleaseAllKeys = function() {
    var map = window.__furPressed || {};
    var codes = Object.keys(map);
    for (var i = 0; i < codes.length; i++) {
      var item = map[codes[i]];
      if (item) window.__furKey("keyup", item.key, item.code, item.keyCode);
    }
    window.__furPressed = Object.create(null);
  };

  window.__furSetPaused = function(paused) {
    var p = window.__furPlayer;
    if (!p) return;
    try {
      if (paused && p.pause) p.pause();
      else if (!paused && p.play) p.play();
    } catch (_) {}
  };

  window.__furSetMuted = function(muted) {
    var p = window.__furPlayer;
    if (!p) return;
    try {
      if ("volume" in p) p.volume = muted ? 0 : 1;
    } catch (_) {}
  };

  window.__furOpenKeyboard = function() {
    var p = window.__furPlayer;
    try {
      if (p && typeof p.openVirtualKeyboard === "function") {
        p.openVirtualKeyboard();
        return;
      }
    } catch (_) {}
    var ime = document.getElementById("fur-ime");
    if (ime) {
      ime.value = "";
      ime.focus();
    }
  };
})();
</script>
</head><body>
<div id="stage"></div>
<input id="fur-ime" type="text" autocomplete="off" autocorrect="off" autocapitalize="off" spellcheck="false" />
<script>
(function(){
  var ime = document.getElementById("fur-ime");
  if (ime) {
    ime.addEventListener("input", function() {
      var val = ime.value || "";
      for (var i = 0; i < val.length; i++) {
        var ch = val.charAt(i);
        var code = ch.charCodeAt(0);
        window.__furKey("keydown", ch, "", code);
        window.__furKey("keyup", ch, "", code);
      }
      ime.value = "";
    });
    ime.addEventListener("keydown", function(e) {
      if (e.key === "Backspace" || e.key === "Enter" || e.key === "Escape") {
        window.__furKey("keydown", e.key, e.code || e.key, e.keyCode || 0);
        window.__furKey("keyup", e.key, e.code || e.key, e.keyCode || 0);
      }
    });
  }

  var frames = 0;
  var lastTime = performance.now();
  function tickFps(now) {
    frames++;
    var elapsed = now - lastTime;
    if (elapsed >= 600) {
      var fps = Math.round((frames * 1000) / elapsed);
      frames = 0;
      lastTime = now;
      if (window.FurFlashBridge && window.FurFlashBridge.onFps) {
        try { window.FurFlashBridge.onFps(fps); } catch (_) {}
      }
    }
    requestAnimationFrame(tickFps);
  }
  requestAnimationFrame(tickFps);

  function mountRuffle() {
    try {
      var ruffle = window.RufflePlayer && window.RufflePlayer.newest && window.RufflePlayer.newest();
      if (!ruffle) throw new Error("Ruffle unavailable");
      var player = ruffle.createPlayer();
      player.style.width = "100%";
      player.style.height = "100%";
      player.setAttribute("tabindex", "0");
      var stage = document.getElementById("stage");
      stage.innerHTML = "";
      stage.appendChild(player);
      window.__furPlayer = player;
      var loadPromise = player.load({
        url: "$safeSwf",
        quality: "${quality.prefValue}",
        preferredRenderer: ${renderer.jsValue},
        wmode: "direct",
        autoplay: "on",
        unmuteOverlay: "hidden",
        contextMenu: "off",
        splashScreen: false,
        letterbox: "on",
        scale: "showAll"
      });
      if (loadPromise && typeof loadPromise.then === "function") {
        loadPromise.then(function() {
          if (window.FurFlashBridge && window.FurFlashBridge.onReady) window.FurFlashBridge.onReady();
        }).catch(function() {
          if (window.FurFlashBridge && window.FurFlashBridge.onError) window.FurFlashBridge.onError();
        });
      } else {
        if (window.FurFlashBridge && window.FurFlashBridge.onReady) window.FurFlashBridge.onReady();
      }
    } catch (e) {
      if (window.FurFlashBridge && window.FurFlashBridge.onError) window.FurFlashBridge.onError();
    }
  }

  function loadScript(src, onOk, onFail) {
    var s = document.createElement("script");
    s.src = src;
    s.async = false;
    s.onload = onOk;
    s.onerror = onFail;
    document.head.appendChild(s);
  }

  loadScript("${RUFFLE_VIRTUAL_PREFIX}ruffle.js", mountRuffle, function() {
    window.RufflePlayer.config.publicPath = "https://d.furaffinity.net/media/ruffle-0.2.0/";
    loadScript("https://d.furaffinity.net/media/ruffle-0.2.0/ruffle.js", mountRuffle, function() {
      if (window.FurFlashBridge && window.FurFlashBridge.onError) window.FurFlashBridge.onError();
    });
  });
})();
</script>
</body></html>"""
    webView.loadDataWithBaseURL("https://d.furaffinity.net/", html, "text/html", "UTF-8", null)
}
