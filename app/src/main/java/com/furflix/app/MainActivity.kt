package com.furflix.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.furflix.app.data.remote.parseFaLink
import com.furflix.app.data.remote.hasCfClearanceCookie
import com.furflix.app.ui.navigation.FurFlixNavGraph
import com.furflix.app.ui.screens.SplashScreen
import com.furflix.app.ui.theme.AppWallpaperBackdrop
import com.furflix.app.ui.theme.FurFlixTheme
import com.furflix.app.ui.theme.LocalThemeWallpaperState
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : AppCompatActivity() {

    /** 外部 VIEW intent 与剪贴板弹窗共用的链接事件通道（NavGraph 消费后置回 null） */
    private val deepLinkUri = MutableStateFlow<Uri?>(null)

    /** 启动后台 CF 预热只做一次（同进程内），避免每次回前台重复拉起 */
    private var cfPrewarmRequested = false

    override fun onResume() {
        super.onResume()
        // 打开软件即在后台预过 CF：无 clearance 时拉起静默 WebView，
        // 有挑战就自动识别并点击人机验证框；无挑战快速收尾，不打扰用户。
        // 必须 post 到 decorView：ActivityLifecycleCallbacks.onActivityResumed 在
        // onResume 返回后才派发，此刻直接调用会拿不到前台 Activity 而误升级人工框。
        if (!cfPrewarmRequested) {
            cfPrewarmRequested = true
            window?.decorView?.post {
                if (!isFinishing && !hasCfClearanceCookie()) {
                    com.furflix.app.data.remote.CloudflareGate.prewarm("https://www.furaffinity.net/")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        // 全局 SingletonImageLoader 已在 FurFlixApp.onCreate 统一注册为
        // ImageLoaderFactory.getInstance(this)（内含动图解码器与唯一磁盘/内存缓存池），
        // 这里不再 newBuilder() 重建第二套实例，避免 AsyncImage 与显式 loader 分裂缓存。

        enableEdgeToEdge()
        // 冷启动即带 VIEW intent（浏览器/App Links 唤起）
        handleViewIntent(intent)
        setContent {
            val repository = remember { com.furflix.app.data.repository.FurRepository.getInstance(this) }
            val themePref by repository.themeFlow.collectAsState(initial = com.furflix.app.ui.theme.ThemePreference.DEFAULT)
            val themeConfig by repository.themeConfigState.collectAsState()
            val liquidGlassConfig by repository.liquidGlassConfigState.collectAsState()
            // 旧 pendingAppIcon/onStop 图标机制已随上游合并移除:
            // 图标切换改走 IconManager.applyIconAndRestart(确认弹窗+前台重启+killProcess)
            val textScale by repository.textScaleFlow.collectAsState(initial = 1f)

            // 文字缩放：用户倍率乘在系统 fontScale 之上（1.0 = 跟随系统）
            val density = LocalDensity.current
            val scaledDensity = remember(density.density, density.fontScale, textScale) {
                Density(density.density, density.fontScale * textScale)
            }
            CompositionLocalProvider(
                LocalDensity provides scaledDensity
            ) {
            FurFlixTheme(
                themePreference = themePref,
                themeConfig = themeConfig,
                liquidGlassConfig = liquidGlassConfig
            ) {
                var showSplash by remember { mutableStateOf(true) }
                val wallpaperState = LocalThemeWallpaperState.current
                val enableWindowWallpaper = !showSplash && wallpaperState.useWindowWallpaper
                DisposableEffect(enableWindowWallpaper) {
                    applySystemWallpaperWindowMode(enableWindowWallpaper)
                    onDispose {
                        if (enableWindowWallpaper) {
                            applySystemWallpaperWindowMode(false)
                        }
                    }
                }

                // ── 剪贴板链接识别：回前台检查一次；同一段内容每进程只询问一次，
                //    设置→通用 提供 开/关（clipboardLinkEnabledFlow）──
                val clipboardLinkEnabled by repository.clipboardLinkEnabledFlow.collectAsState(initial = true)
                var pendingClipboardLink by remember { mutableStateOf<String?>(null) }
                val lastCheckedClipboard = remember { mutableStateOf<String?>(null) }
                LifecycleResumeEffect(clipboardLinkEnabled) {
                    if (clipboardLinkEnabled) {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
                        if (!text.isNullOrEmpty() && text != lastCheckedClipboard.value) {
                            lastCheckedClipboard.value = text
                            if (parseFaLink(text) != null) {
                                pendingClipboardLink = text
                            }
                        }
                    }
                    onPauseOrDispose { }
                }

                if (showSplash) {
                    SplashScreen(
                        onSplashFinished = { showSplash = false },
                        repository = repository
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = if (wallpaperState.useWindowWallpaper) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.background
                        }
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Liquid Glass screens render AppWallpaperBackdrop inside their own
                            // pageBackdrop host so floating glass bars refract the wallpaper;
                            // non-glass mode mounts a single shared backdrop here behind NavHost.
                            if (!liquidGlassConfig.enabled && wallpaperState.hasActiveWallpaper) {
                                AppWallpaperBackdrop(
                                    modifier = Modifier.fillMaxSize(),
                                    state = wallpaperState
                                )
                            }
                            FurFlixNavGraph(deepLinkUri = deepLinkUri)
                        }

                        pendingClipboardLink?.let { link ->
                            com.furflix.app.ui.glass.LiquidGlassAlertDialog(
                                onDismissRequest = { pendingClipboardLink = null },
                                title = { Text(stringResource(R.string.clipboard_link_dialog_title)) },
                                text = {
                                    androidx.compose.foundation.text.selection.SelectionContainer {
                                        Text(link)
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        pendingClipboardLink = null
                                        deepLinkUri.value = Uri.parse(
                                            if (link.startsWith("http")) link else "https://$link"
                                        )
                                    }) {
                                        Text(stringResource(R.string.link_open))
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { pendingClipboardLink = null }) {
                                        Text(stringResource(R.string.link_dismiss))
                                    }
                                }
                            )
                        }
                    }
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // singleTask：应用在后台时点链接经此分发进现有导航栈
        handleViewIntent(intent)
    }

    private fun applySystemWallpaperWindowMode(enabled: Boolean) {
        val win = window ?: return
        runCatching {
            // Never call setTranslucent(true): that sets occludesParent=false in ActivityTaskManager,
            // leaving the Launcher Activity (and all desktop icons/widgets) visible behind our window.
            // Keeping the Activity opaque while setting FLAG_SHOW_WALLPAPER + PixelFormat.TRANSLUCENT
            // matches AOSP Theme.Wallpaper: Launcher is hidden and only the wallpaper surface renders behind us.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setTranslucent(false)
            }
            if (enabled) {
                win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                win.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                win.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                win.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                win.setFormat(PixelFormat.TRANSLUCENT)
            } else {
                win.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                win.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
                win.decorView.setBackgroundColor(android.graphics.Color.BLACK)
                win.setFormat(PixelFormat.OPAQUE)
            }
        }
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { deepLinkUri.value = it }
        }
    }
}