package com.furflix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.remote.CloudflareGate
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.SubtleGray
import kotlinx.coroutines.delay

/**
 * 圆形头像(D-003 公共件):底层图标占位 + 顶层 AsyncImage（不用 SubcomposeAsyncImage + crossfade，
 * 避免 Coil 3 AnimatedImageDecoder 解码 FA 的 .gif 头像时在过渡阶段偶发不可见）。
 *
 * 自动降级：带时间戳/日期段的 `a.furaffinity.net/<digits>/<slug>.gif` 遇到 404 或加载失败时，
 * 自动切换为无前缀 `a.furaffinity.net/<slug>.gif` 重试；其余瞬时错误再做一次退避重试。
 */
@Composable
fun UserAvatar(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    placeholder: ImageVector = Icons.Default.Person,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val clickable = if (onClick != null) {
        Modifier.clickable(enabled = enabled, onClick = onClick)
    } else {
        Modifier
    }
    val innerSize = (size - 2.dp).coerceAtLeast(16.dp)
    val clearanceEpoch by CloudflareGate.clearanceEpoch.collectAsState()
    val fallbackUrl = remember(url) { FurAffinityScraper.avatarFallbackUrl(url) }
    var useFallback by remember(url, clearanceEpoch) { mutableStateOf(false) }
    var transientRetry by remember(url, clearanceEpoch, useFallback) { mutableIntStateOf(0) }
    var scheduleTransientRetry by remember(url, clearanceEpoch, useFallback) { mutableStateOf(false) }
    LaunchedEffect(scheduleTransientRetry) {
        if (scheduleTransientRetry && transientRetry == 0) {
            delay(900L)
            transientRetry = 1
        }
    }

    val activeUrl = if (useFallback && !fallbackUrl.isNullOrEmpty()) fallbackUrl else url

    Box(
        modifier = modifier
            .size(size)
            .then(clickable),
        contentAlignment = Alignment.Center
    ) {
        // 底层始终垫占位圆：加载中、404 或空 URL 时自然露出，加载成功后由顶层头像无缝覆盖
        AvatarPlaceholderCircle(size = innerSize, placeholder = placeholder)
        if (activeUrl.isNotEmpty()) {
            key(activeUrl, clearanceEpoch, transientRetry) {
                val bypassCache = clearanceEpoch > 0 || transientRetry > 0
                val isGif = activeUrl.substringBefore('?').substringBefore('#')
                    .endsWith(".gif", ignoreCase = true)
                val cacheKey = "avatar:${activeUrl.substringBefore('#')}"
                val request = remember(activeUrl, clearanceEpoch, transientRetry) {
                    ImageRequest.Builder(context)
                        .data(activeUrl)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .apply {
                            if (bypassCache) {
                                memoryCachePolicy(CachePolicy.WRITE_ONLY)
                                diskCachePolicy(CachePolicy.WRITE_ONLY)
                            }
                            // GIF 动图/静态 GIF 在 Coil 3 AnimatedImageDecoder 下禁 crossfade，避免首帧不绘
                            if (!isGif) crossfade(200)
                        }
                        .build()
                }
                AsyncImage(
                    model = request,
                    imageLoader = ImageLoaderFactory.getInstance(context),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    onError = { errorState ->
                        val errDesc = describeError(errorState.result.throwable)
                        if (!useFallback && !fallbackUrl.isNullOrEmpty()) {
                            AppLog.debug("UserAvatar", "Primary avatar failed ($errDesc), trying slug fallback")
                            useFallback = true
                        } else if (errDesc.contains("404")) {
                            AppLog.debug("UserAvatar", "No custom avatar on CDN (404)")
                        } else {
                            AppLog.warning("UserAvatar", "Avatar load failed ($errDesc)")
                            if (transientRetry == 0 && !errDesc.contains("401") && !errDesc.contains("410")) {
                                scheduleTransientRetry = true
                            }
                        }
                    },
                    modifier = Modifier
                        .size(innerSize)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun AvatarPlaceholderCircle(size: Dp, placeholder: ImageVector) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(DarkSurfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            placeholder,
            contentDescription = null,
            tint = SubtleGray,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

/** 仅占位图标的圆形头像(评论区"继续该楼"等无头像场景)。 */
@Composable
fun PlaceholderAvatar(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp
) {
    UserAvatar(
        url = "",
        contentDescription = null,
        modifier = modifier,
        size = size,
        placeholder = icon
    )
}

/** 头像点击态的背景色(供需要高亮选中头像的场景复用)。 */
val AvatarSurfaceColor @Composable get() = MaterialTheme.colorScheme.surfaceVariant
