package com.furay.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furay.app.R
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.VideoEmbedHelper
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.liquidGlassChip
import com.furay.app.ui.theme.Cyan
import com.furay.app.ui.theme.DarkBackground
import com.furay.app.ui.theme.Pink
import com.furay.app.ui.theme.Rating_Adult
import com.furay.app.ui.theme.Rating_General
import com.furay.app.ui.theme.Rating_Mature

private const val FA_REFERER = "https://www.furaffinity.net/"

/** True when [sub] is a FurAffinity embedded video submission (`t-video` / `page-content-type-embed`). */
fun isVideoEmbedSubmission(sub: Submission): Boolean =
    VideoEmbedHelper.isVideoEmbed(
        embedUrl = sub.embedUrl,
        externalUrl = sub.externalUrl,
        fileUrl = sub.fileUrl,
        fullImageUrl = sub.fullImageUrl
    )

/** Opens an external HTTP(S) video link in the user's browser or matching native app. */
fun openExternalVideoUrl(context: Context, url: String) {
    val safe = VideoEmbedHelper.normalizeUrl(url)
    if (safe.isEmpty()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
    }
}

/**
 * Hero card for embedded video submissions. Renders a clean 16:9 preview poster with
 * platform pill, rating badge, play trigger (opens [VideoEmbedFullscreenViewer] so
 * `HorizontalPager` swiping never gets hijacked by a WebView), and an external "Open" button.
 */
@Composable
fun VideoEmbedHeroContent(
    sub: Submission,
    posterUrl: String?,
    modifier: Modifier = Modifier,
    fillContainer: Boolean = false,
    onPlayClick: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val platform = sub.embedPlatform.ifBlank {
        VideoEmbedHelper.inferPlatform(sub.embedUrl, sub.externalUrl)
    }
    val canEmbedPlay = VideoEmbedHelper.isSafeHttpUrl(sub.embedUrl)
    val primaryAction = if (canEmbedPlay) onPlayClick else onOpenExternal
    val resolvedPoster = posterUrl?.takeIf { it.isNotBlank() }
        ?: sub.thumbnailUrl.takeIf { it.isNotBlank() }

    val frameModifier = if (fillContainer) {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(20.dp))
    } else {
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
    }

    Box(
        modifier = modifier
            .background(if (glassEnabled) Color(0xFF05070C) else DarkBackground),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = frameModifier
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF101624),
                            Color(0xFF161327),
                            Color(0xFF0B1420)
                        )
                    )
                )
                .border(
                    width = if (fillContainer) 1.dp else 0.dp,
                    color = if (fillContainer) Color.White.copy(alpha = 0.14f) else Color.Transparent,
                    shape = RoundedCornerShape(if (fillContainer) 20.dp else 0.dp)
                )
                .clickable(onClick = primaryAction),
            contentAlignment = Alignment.Center
        ) {
            if (resolvedPoster != null) {
                val posterContext = LocalContext.current
                val request = remember(posterContext, resolvedPoster) {
                    ImageRequest.Builder(posterContext)
                        .data(resolvedPoster)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = sub.title,
                    imageLoader = ImageLoaderFactory.getInstance(posterContext),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(radius = 8.dp)
                )
            }

            // Subtle vignette & dark scrim for crisp controls over any poster or tiny placeholder
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.36f),
                            0.5f to Color.Black.copy(alpha = 0.50f),
                            1f to Color.Black.copy(alpha = 0.76f)
                        )
                    )
            )
            // Soft ambient accent glow behind the play button
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Cyan.copy(alpha = 0.18f), Pink.copy(alpha = 0.08f), Color.Transparent)
                        )
                    )
            )

            // Rating badge (TopStart)
            if (sub.rating.isNotEmpty()) {
                val badgeColor = when {
                    sub.rating.contains("General", true) -> Rating_General
                    sub.rating.contains("Mature", true) -> Rating_Mature
                    sub.rating.contains("Adult", true) -> Rating_Adult
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .then(if (!fillContainer) Modifier.statusBarsPadding() else Modifier)
                        .padding(14.dp),
                    shape = if (glassEnabled) CircleShape else RoundedCornerShape(8.dp),
                    color = badgeColor.copy(alpha = if (glassEnabled) 0.82f else 0.90f),
                    border = if (glassEnabled) BorderStroke(0.75.dp, Color.White.copy(alpha = 0.35f)) else null
                ) {
                    Text(
                        text = sub.rating,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            // Platform badge (TopEnd)
            val platformLabel = if (platform.isNotEmpty()) platform else "VIDEO"
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .then(if (!fillContainer) Modifier.statusBarsPadding() else Modifier)
                    .padding(14.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = null,
                    tint = Cyan,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = platformLabel,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Center Play button + concise subtitle
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .then(
                            if (glassEnabled) {
                                Modifier.liquidGlassChip(shape = CircleShape)
                            } else {
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (canEmbedPlay) Icons.Default.PlayArrow else Icons.Default.OpenInNew,
                        contentDescription = stringResource(R.string.video_embed_play),
                        tint = Color.White,
                        modifier = Modifier.size(if (canEmbedPlay) 38.dp else 28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        if (canEmbedPlay) R.string.video_embed_tap_to_play else R.string.video_embed_open_external
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.88f),
                    fontWeight = FontWeight.Medium
                )
            }

            // External "Open" pill (BottomEnd)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip(shape = CircleShape)
                        } else {
                            Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        }
                    )
                    .clickable(onClick = onOpenExternal)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.OpenInNew,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.link_open),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Full-screen WebView player for embedded video submissions (YouTube, Vimeo, Google Drive,
 * Backblaze). Supports direct video URLs via an HTML5 `<video>` tag and iframe players via
 * direct navigation with a `Referer` header, without forwarding FurAffinity session cookies.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VideoEmbedFullscreenViewer(
    embedUrl: String,
    externalUrl: String,
    pageUrl: String,
    platform: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val safeEmbedUrl = remember(embedUrl) { VideoEmbedHelper.normalizeUrl(embedUrl) }
    val openTarget = remember(externalUrl, pageUrl) {
        VideoEmbedHelper.normalizeUrl(externalUrl).ifEmpty { VideoEmbedHelper.normalizeUrl(pageUrl) }
    }
    var pageReady by remember { mutableStateOf(false) }
    var inCustomFullscreen by remember { mutableStateOf(false) }
    val customViewCallbackHolder = remember { arrayOfNulls<WebChromeClient.CustomViewCallback>(1) }
    val customViewHolder = remember { arrayOfNulls<View>(1) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }

    BackHandler {
        val cb = customViewCallbackHolder[0]
        if (inCustomFullscreen && cb != null) {
            cb.onCustomViewHidden()
        } else {
            onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (safeEmbedUrl.isNotEmpty()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val container = FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                    val webView = WebView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)

                        webChromeClient = object : WebChromeClient() {
                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                if (view == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                customViewHolder[0]?.let { container.removeView(it) }
                                customViewHolder[0] = view
                                customViewCallbackHolder[0] = callback
                                container.addView(
                                    view,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                                inCustomFullscreen = true
                            }

                            override fun onHideCustomView() {
                                customViewHolder[0]?.let { container.removeView(it) }
                                customViewHolder[0] = null
                                customViewCallbackHolder[0] = null
                                inCustomFullscreen = false
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                if (!VideoEmbedHelper.isSafeHttpUrl(target)) return true
                                if (request?.hasGesture() == true &&
                                    request.isForMainFrame &&
                                    !VideoEmbedHelper.isSameOrSubdomain(target, safeEmbedUrl)
                                ) {
                                    view?.context?.let { openExternalVideoUrl(it, target) }
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                pageReady = true
                            }
                        }

                        if (VideoEmbedHelper.isDirectVideoUrl(safeEmbedUrl)) {
                            val escaped = VideoEmbedHelper.escapeHtmlAttr(safeEmbedUrl)
                            val html = """<!DOCTYPE html><html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;padding:0;height:100%;background:#000;overflow:hidden;display:flex;align-items:center;justify-content:center}
video{width:100%;height:100%;object-fit:contain;background:#000}</style>
</head><body><video src="$escaped" controls autoplay playsinline></video></body></html>"""
                            loadDataWithBaseURL(FA_REFERER, html, "text/html", "UTF-8", null)
                        } else {
                            loadUrl(safeEmbedUrl, mapOf("Referer" to FA_REFERER))
                        }
                    }
                    webViewHolder[0] = webView
                    container.addView(webView)
                    container
                },
                onRelease = { container ->
                    runCatching { customViewCallbackHolder[0]?.onCustomViewHidden() }
                    customViewCallbackHolder[0] = null
                    customViewHolder[0] = null
                    webViewHolder[0]?.let { wv ->
                        runCatching { wv.stopLoading() }
                        runCatching { wv.onPause() }
                        runCatching { wv.webChromeClient = null }
                        runCatching { wv.webViewClient = WebViewClient() }
                        runCatching { wv.loadUrl("about:blank") }
                        runCatching { wv.removeAllViews() }
                        container.removeView(wv)
                        runCatching { wv.destroy() }
                    }
                    container.removeAllViews()
                    webViewHolder[0] = null
                }
            )
        }

        if (!pageReady && safeEmbedUrl.isNotEmpty()) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp),
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (!inCustomFullscreen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (openTarget.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                            .clickable { openExternalVideoUrl(context, openTarget) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = stringResource(R.string.cd_open_in_browser),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.size(10.dp))
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            val resolvedPlatform = platform.ifBlank {
                VideoEmbedHelper.inferPlatform(embedUrl, externalUrl)
            }
            val hint = stringResource(R.string.video_embed_hint)
            Text(
                text = if (resolvedPlatform.isNotEmpty()) "$resolvedPlatform · $hint" else hint,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
            )
        }
    }
}
