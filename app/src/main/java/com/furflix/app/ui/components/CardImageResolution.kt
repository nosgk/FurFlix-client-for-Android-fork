package com.furflix.app.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.data.local.DownloadedMediaRegistry
import com.furflix.app.data.local.HeroUpgradeRegistry
import com.furflix.app.data.remote.DynamicThumbnail

/**
 * Resolved card image request state shared across Classic ([SubmissionCard]) and
 * Twitter ([TwitterSubmissionCard]) gallery items.
 *
 * Priority order (zero extra network traffic):
 * 1. Local downloaded file ([DownloadedMediaRegistry]) — crisp local decode.
 * 2. Cached full-res hero ([HeroUpgradeRegistry]) present in Coil RAM or Disk cache —
 *    decoded at card bounds with a card-scoped memory key (`card_hero:...`) and
 *    `networkCachePolicy(DISABLED)` so full-res RAM cache is never clobbered and
 *    evicted disk entries seamlessly fall back to the thumbnail.
 * 3. Negotiated thumbnail URL ([displayUrl]).
 */
internal class ResolvedCardImage(
    val request: ImageRequest,
    val retryState: RetryImageState,
    val targetBaseUrl: String,
    val isUpgradedHero: Boolean,
    val onDecodeError: () -> Boolean
)

@Composable
internal fun rememberResolvedCardImage(
    context: Context,
    submissionId: String,
    nativeThumbnailUrl: String,
    displayUrl: String,
    requestWidth: Int,
    requestHeight: Int,
    thumbFidelity: Boolean,
    interpolation: Int = LocalImageInterpolation.current
): ResolvedCardImage {
    HeroUpgradeRegistry.ensureLoaded(context)
    val heroVersion by HeroUpgradeRegistry.version.collectAsState()
    val downloadVersion by DownloadedMediaRegistry.version.collectAsState()

    val localDownloadUri = remember(downloadVersion, submissionId) {
        DownloadedMediaRegistry.lookup(submissionId)
    }
    var localDownloadFailed by remember(submissionId, localDownloadUri) { mutableStateOf(false) }
    val activeLocalUri = if (!localDownloadFailed) localDownloadUri else null

    val registeredHeroUrl = remember(heroVersion, submissionId) {
        HeroUpgradeRegistry.lookup(submissionId)
    }
    var heroFallbackToThumb by remember(submissionId, registeredHeroUrl, heroVersion) {
        mutableStateOf(false)
    }

    var diskHeroAvailable by remember(registeredHeroUrl, heroVersion) {
        val peek = if (registeredHeroUrl != null) {
            HeroUpgradeRegistry.peekCachedAvailability(context, registeredHeroUrl)
        } else {
            false
        }
        mutableStateOf(peek == true)
    }

    LaunchedEffect(registeredHeroUrl, heroVersion, activeLocalUri) {
        if (activeLocalUri != null || registeredHeroUrl == null || heroFallbackToThumb) {
            return@LaunchedEffect
        }
        val peek = HeroUpgradeRegistry.peekCachedAvailability(context, registeredHeroUrl)
        if (peek != null) {
            diskHeroAvailable = peek
        } else {
            diskHeroAvailable = HeroUpgradeRegistry.probeDiskCache(context, registeredHeroUrl)
        }
    }

    val upgradedHeroUrl = if (
        activeLocalUri == null &&
        !heroFallbackToThumb &&
        diskHeroAvailable &&
        !registeredHeroUrl.isNullOrBlank()
    ) {
        registeredHeroUrl
    } else {
        null
    }

    val targetBaseUrl = upgradedHeroUrl ?: displayUrl
    val retryState = rememberRetryImageState(targetBaseUrl)
    val bypassCache = activeLocalUri == null &&
        upgradedHeroUrl == null &&
        targetBaseUrl.isNotEmpty() &&
        (retryState.attempt > 0 || retryState.manualRound > 0)

    val request = remember(
        context,
        activeLocalUri,
        upgradedHeroUrl,
        retryState.effectiveUrl,
        targetBaseUrl,
        nativeThumbnailUrl,
        requestWidth,
        requestHeight,
        thumbFidelity,
        interpolation,
        bypassCache
    ) {
        val data: Any = activeLocalUri ?: (upgradedHeroUrl ?: retryState.effectiveUrl)
        val targetW = if (thumbFidelity) (requestWidth * 2).coerceAtMost(2048) else requestWidth
        val targetH = if (thumbFidelity) (requestHeight * 2).coerceAtMost(2048) else requestHeight
        val decodeSize = if (thumbFidelity && activeLocalUri == null && upgradedHeroUrl == null) {
            coil3.size.Size.ORIGINAL
        } else {
            coil3.size.Size(targetW, targetH)
        }
        ImageRequest.Builder(context)
            .data(data)
            .apply {
                when {
                    activeLocalUri != null -> {
                        memoryCacheKey(
                            imageQualityMemoryKey("card_local:${targetW}x${targetH}:$submissionId", thumbFidelity, interpolation)
                        )
                    }
                    upgradedHeroUrl != null -> {
                        // Share diskCacheKey with ProgressiveHeroImage / ZoomableImageViewer,
                        // keep card-sized RAM entry separate, and forbid network fetch so an
                        // evicted disk entry falls back cleanly to thumbnail.
                        diskCacheKey(upgradedHeroUrl)
                        memoryCacheKey(
                            imageQualityMemoryKey("card_hero:${targetW}x${targetH}:$upgradedHeroUrl", thumbFidelity, interpolation)
                        )
                        networkCachePolicy(CachePolicy.DISABLED)
                    }
                    targetBaseUrl.isNotEmpty() -> {
                        diskCacheKey(targetBaseUrl)
                        memoryCacheKey(imageQualityMemoryKey(targetBaseUrl, thumbFidelity, interpolation))
                        if (bypassCache) {
                            memoryCachePolicy(CachePolicy.WRITE_ONLY)
                            diskCachePolicy(CachePolicy.WRITE_ONLY)
                        }
                    }
                }
                if (activeLocalUri == null && upgradedHeroUrl == null && nativeThumbnailUrl.isNotBlank()) {
                    httpHeaders(
                        NetworkHeaders.Builder()
                            .set(DynamicThumbnail.NATIVE_THUMB_HEADER, nativeThumbnailUrl)
                            .build()
                    )
                }
            }
            .crossfade(if (activeLocalUri != null || upgradedHeroUrl != null) 120 else 220)
            .applyImageQuality(
                fidelity = thumbFidelity,
                size = decodeSize,
                interpolation = interpolation
            )
            .build()
    }

    val onDecodeError: () -> Boolean = {
        when {
            activeLocalUri != null -> {
                localDownloadFailed = true
                true
            }
            upgradedHeroUrl != null -> {
                HeroUpgradeRegistry.markDiskMiss(upgradedHeroUrl)
                heroFallbackToThumb = true
                true
            }
            else -> false
        }
    }

    return ResolvedCardImage(
        request = request,
        retryState = retryState,
        targetBaseUrl = targetBaseUrl,
        isUpgradedHero = activeLocalUri != null || upgradedHeroUrl != null,
        onDecodeError = onDecodeError
    )
}
