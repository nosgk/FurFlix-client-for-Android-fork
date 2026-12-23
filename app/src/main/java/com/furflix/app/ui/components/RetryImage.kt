package com.furflix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.network.HttpException
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.log.LogHttpSummary
import com.furflix.app.data.remote.ImageLoadProgress
import kotlinx.coroutines.delay

/**
 * 图片加载重试状态：失败自动退避重试最多 [maxRetries] 次，档位与画廊预热/
 * 图片网络层共用 [com.furflix.app.data.local.ThumbnailRetryPolicy]
 * （1.5s/3.5s/6s + 抖动；默认 [maxRetries] 即策略的三档）。
 * 重试耗尽后 UI 呈现原始错误码与手动重试按钮。effectiveUrl 用 URL 片段
 * 区分重试轮次，天然形成不同的缓存键，且片段不会发到服务端。
 */
class RetryImageState internal constructor(
    val url: String,
    internal val maxRetries: Int
) {
    var attempt by mutableIntStateOf(0)
        private set
    var manualRound by mutableIntStateOf(0)
        private set
    var lastError by mutableStateOf<Throwable?>(null)
        private set

    val effectiveUrl: String
        get() = if (attempt == 0 && manualRound == 0) {
            url
        } else {
            "${url.substringBefore('#')}#r${manualRound}_$attempt"
        }

    val exhausted: Boolean
        get() = lastError != null && attempt >= maxRetries

    internal fun onError(t: Throwable?) {
        lastError = t ?: Throwable("Unknown")
        val diagnosis = LogHttpSummary.classifyThrowable(t)
        val nonRetryable = isNonRetryableImageError(t)
        if (nonRetryable) {
            attempt = maxRetries
            AppLog.warning(
                "RetryImage",
                "Non-retryable ${diagnosis.kind} (${diagnosis.summary}) url=$url"
            )
        } else {
            val nextStep = if (attempt < maxRetries) "will auto-retry ${attempt + 1}/$maxRetries" else "auto-retries exhausted"
            AppLog.warning(
                "RetryImage",
                "${diagnosis.kind} (${diagnosis.summary}) round=$manualRound attempt=$attempt ($nextStep) url=$url"
            )
        }
    }

    internal fun onSuccess() {
        lastError = null
    }

    fun retry() {
        if (attempt < maxRetries) {
            attempt++
            lastError = null
            AppLog.debug("RetryImage", "Scheduling auto-retry attempt=$attempt/$maxRetries url=$url")
        } else {
            // 手动重试突破自动退避次数上限：开启新一轮 r{round}_0 请求，保证「重试」按钮真实有效
            manualRound++
            attempt = 0
            lastError = null
            AppLog.info("RetryImage", "Manual retry round=$manualRound triggered for $url")
        }
    }
}

internal fun isNonRetryableImageError(t: Throwable?): Boolean {
    var cause = t
    repeat(4) {
        val c = cause ?: return false
        if (c is HttpException && c.response.code in listOf(401, 404, 410)) return true
        cause = c.cause
    }
    return false
}

@Composable
fun rememberRetryImageState(
    url: String,
    maxRetries: Int = com.furflix.app.data.local.ThumbnailRetryPolicy.maxAutoRetries
): RetryImageState = remember(url, maxRetries) { RetryImageState(url, maxRetries) }

/** 失败后的自动退避重试循环；成功/重试耗尽时静默；CF 通行证签发后自动再拉一次。 */
@Composable
fun RetryEffect(state: RetryImageState) {
    val clearanceEpoch by com.furflix.app.data.remote.CloudflareGate.clearanceEpoch.collectAsState()
    var lastClearanceEpoch by remember(state) { mutableIntStateOf(clearanceEpoch) }
    LaunchedEffect(clearanceEpoch) {
        if (clearanceEpoch > lastClearanceEpoch) {
            lastClearanceEpoch = clearanceEpoch
            if (state.lastError != null) {
                state.retry()
            }
        }
    }
    LaunchedEffect(state.lastError, state.attempt) {
        if (state.lastError == null || state.exhausted) return@LaunchedEffect
        // 与画廊预热共用同一份失败重试节奏（1.5s/3.5s/6s + 抖动）
        val waitMs = com.furflix.app.data.local.ThumbnailRetryPolicy.delayForRetry(state.attempt) +
            com.furflix.app.data.local.ThumbnailRetryPolicy.jitterMs()
        delay(waitMs)
        state.retry()
    }
}

@Composable
fun RetrySubcomposeAsyncImage(
    state: RetryImageState,
    modifier: Modifier = Modifier,
    contentDescription: String?,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeMs: Int = 300,
    requestSize: coil3.size.Size? = null,
    /**
     * 覆盖请求数据（用于已下载作品的本地 Uri）：非空时用它替代 state.effectiveUrl。
     * 类型是 Any?，因为 Coil 的 Uri/File 数据源不是字符串。
     */
    dataOverride: Any? = null,
    /** 重采样插值档位（FurRepository.IMAGE_INTERPOLATION_*）；null = 跟随组合树 */
    interpolation: Int? = null,
    /** 高保真解码：强制 ARGB_8888 + 精确采样；null = 跟随组合树 */
    fidelity: Boolean? = null,
    /** FA HTML 原生缩略图 URL（可选），供多档降级回落拦截器使用 */
    nativeThumbUrl: String? = null,
    onLoading: () -> Unit = {},
    onSuccess: () -> Unit = {},
    onSettledError: () -> Unit = {},
    loading: @Composable BoxScope.() -> Unit = { ProgressSpinner() },
    errorContent: (@Composable BoxScope.() -> Unit)? = null
) {
    RetryEffect(state)
    // 组合树注入：调用点未显式传参时跟随 NavGraph 提供的全局偏好
    val effectiveInterpolation = interpolation ?: LocalImageInterpolation.current
    val effectiveFidelity = fidelity ?: LocalImageFidelity.current
    val context = LocalContext.current
    val canonicalUrl = state.url.substringBefore('#')
    val modelData = dataOverride ?: state.effectiveUrl
    val bypassCache = dataOverride == null && canonicalUrl.isNotEmpty() &&
        (state.attempt > 0 || state.manualRound > 0)
    val request = remember(
        context,
        modelData,
        canonicalUrl,
        dataOverride,
        bypassCache,
        effectiveFidelity,
        effectiveInterpolation,
        requestSize,
        crossfadeMs,
        nativeThumbUrl
    ) {
        ImageRequest.Builder(context)
            .data(modelData)
            .apply {
                if (dataOverride == null && canonicalUrl.isNotEmpty()) {
                    // 规范缓存键绑定到原 URL + 保真/插值后缀，消除重试撕裂且切换画质立即重解
                    diskCacheKey(canonicalUrl)
                    memoryCacheKey(imageQualityMemoryKey(canonicalUrl, effectiveFidelity, effectiveInterpolation))
                    if (bypassCache) {
                        memoryCachePolicy(coil3.request.CachePolicy.WRITE_ONLY)
                        diskCachePolicy(coil3.request.CachePolicy.WRITE_ONLY)
                    }
                } else if (dataOverride != null) {
                    memoryCacheKey(imageQualityMemoryKey("local:$dataOverride", effectiveFidelity, effectiveInterpolation))
                }
                if (!nativeThumbUrl.isNullOrBlank()) {
                    httpHeaders(
                        NetworkHeaders.Builder()
                            .set(com.furflix.app.data.remote.DynamicThumbnail.NATIVE_THUMB_HEADER, nativeThumbUrl)
                            .build()
                    )
                }
            }
            .crossfade(crossfadeMs)
            .applyImageQuality(
                fidelity = effectiveFidelity,
                size = requestSize,
                interpolation = effectiveInterpolation
            )
            .build()
    }
    SubcomposeAsyncImage(
        model = request,
        imageLoader = ImageLoaderFactory.getInstance(context),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        filterQuality = imageFilterQuality(effectiveInterpolation),
        onLoading = {
            onLoading()
            ImageLoadProgress.clear(state.url)
        },
        onSuccess = {
            state.onSuccess()
            onSuccess()
            ImageLoadProgress.clear(state.url)
        },
        onError = { errorState ->
            state.onError(errorState.result.throwable)
            if (state.exhausted) {
                onSettledError()
                ImageLoadProgress.clear(state.url)
            }
        },
        // slot 实参带 SubcomposeAsyncImageScope（是 BoxScope 子类型）与状态参数，
        // 这里适配成无参的 BoxScope lambda
        loading = { _ -> loading() },
        error = { _ ->
            if (state.exhausted) {
                errorContent?.invoke(this)
                    ?: DefaultImageErrorContent(
                        errorText = describeError(state.lastError),
                        onRetry = { state.retry() },
                        modifier = Modifier.align(Alignment.Center)
                    )
            } else {
                // 自动重试的退避间隔里继续呈现加载态，避免错误浮层闪烁
                loading()
            }
        }
    )
}

@Composable
private fun ProgressSpinner() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            strokeWidth = 2.dp
        )
    }
}

@Composable
fun DefaultImageErrorContent(errorText: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(12.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = Color(0xFFFF5252),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            errorText,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onRetry,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
        ) {
            Text(
                stringResource(R.string.downloads_retry),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/** 原始错误码字段：HTTP 状态优先，其余退回异常名/消息。 */
fun describeError(t: Throwable?): String {
    if (t == null) return "Unknown"
    var cause: Throwable? = t
    repeat(4) {
        val c = cause ?: return@repeat
        if (c is HttpException) return "HTTP ${c.response.code}"
        cause = c.cause
    }
    return t.message?.takeIf { it.isNotBlank() }?.take(80) ?: t.javaClass.simpleName
}
