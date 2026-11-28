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
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.remote.CloudflareGate
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.SubtleGray
import kotlinx.coroutines.delay

/**
 * 圆形头像(D-003 公共件):远程图片 + 加载中/失败/无图时的图标占位,两态共用同一圆形容器。
 *
 * 注意：404 是 FA "无自定义头像用户"的常态回执，降级为人像图标并仅打 DEBUG 日志；
 * 其余 HTTP/IO/CF 错误记 WARNING，不再静默留空圆圈。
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
    var transientRetry by remember(url, clearanceEpoch) { mutableIntStateOf(0) }
    var scheduleTransientRetry by remember(url, clearanceEpoch) { mutableStateOf(false) }
    LaunchedEffect(scheduleTransientRetry) {
        if (scheduleTransientRetry && transientRetry == 0) {
            delay(900L)
            transientRetry = 1
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .then(clickable),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNotEmpty()) {
            key(url, clearanceEpoch, transientRetry) {
                val bypassCache = clearanceEpoch > 0 || transientRetry > 0
                val cacheKey = "avatar:${url.substringBefore('#')}"
                val request = remember(url, clearanceEpoch, transientRetry) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .apply {
                            if (bypassCache) {
                                memoryCachePolicy(CachePolicy.WRITE_ONLY)
                                diskCachePolicy(CachePolicy.WRITE_ONLY)
                            }
                        }
                        .crossfade(200)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    imageLoader = ImageLoaderFactory.getInstance(context),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    loading = { AvatarPlaceholderCircle(size = innerSize, placeholder = placeholder) },
                    error = { AvatarPlaceholderCircle(size = innerSize, placeholder = placeholder) },
                    onError = { errorState ->
                        val errDesc = describeError(errorState.result.throwable)
                        if (errDesc.contains("404")) {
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
                        .background(DarkSurfaceVariant)
                )
            }
        } else {
            AvatarPlaceholderCircle(size = innerSize, placeholder = placeholder)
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
