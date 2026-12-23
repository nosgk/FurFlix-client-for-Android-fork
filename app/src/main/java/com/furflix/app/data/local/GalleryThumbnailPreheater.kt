package com.furflix.app.data.local

import android.content.Context
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.furflix.app.data.lifecycle.AppLifecycleTracker
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.ui.components.ImageLoaderFactory
import com.furflix.app.ui.components.applyImageQuality
import com.furflix.app.ui.components.imageQualityMemoryKey
import com.furflix.app.ui.components.negotiateThumbnailUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 画廊缩略图预热配置：与 [com.furflix.app.ui.components.SubmissionCard] 保持同一套
 * 档位协商宽度、比例策略与高保真配置，确保预热写入 Coil 的缓存键与翻页渲染 100% 命中。
 */
data class ThumbnailWarmingSpec(
    val cardWidthPx: Float = 450f,
    val thumbnailQuality: Int = DynamicThumbnail.TIER_AUTO,
    val thumbnailFidelity: Boolean = false,
    val interpolation: Int = com.furflix.app.data.repository.FurRepository.IMAGE_INTERPOLATION_AUTO,
    val compact: Boolean = true,
    val useAspectRatio: Boolean = true
)

/**
 * 后台静默缩略图预热器：
 * - 严格只预热缩略图（[Submission.thumbnailUrl] 协商档位），绝不触碰详情原图；
 * - 单页内限制最大并发为 [MAX_CONCURRENT_THUMBNAILS]（10 路，适配 HTTP/2 & HTTP/3 多路复用），
 *   并透传 [com.furflix.app.data.remote.ScrapeThrottle.Priority.BACKGROUND] 让前台可视卡片随时抢占；
 * - 全局内存 Set 去重，跳过已预热过的同 URL+保真口径缩略图；
 * - 单张失败按 [ThumbnailRetryPolicy] 自动补拉（1.5s/3.5s/6s + 抖动）；补拉耗尽后
 *   只忽略该张，绝不阻塞整页/后续页预热；响应协程取消立即中止（含重试等待）。
 */
object GalleryThumbnailPreheater {

    const val MAX_CONCURRENT_THUMBNAILS = 10

    /**
     * 单张缩略图预热的等待上限（2026-11-30 由 6s 收紧）：超过 5s 视为本次失败，
     * 交给 [ThumbnailRetryPolicy] 的下一轮补拉，不阻塞整页节奏。
     */
    const val THUMBNAIL_WARM_TIMEOUT_MS = 5_000L

    data class WarmBatchResult(
        val warmedIds: Set<String> = emptySet(),
        val failedCount: Int = 0
    )

    private const val MAX_WARMED_KEYS = 4096

    private val warmedUrlKeys = ConcurrentHashMap.newKeySet<String>()

    private fun rememberWarmedKey(keys: MutableSet<String>, dedupeKey: String) {
        if (keys.size >= MAX_WARMED_KEYS) {
            keys.clear()
        }
        keys.add(dedupeKey)
    }

    /** 计算与 SubmissionCard 完全一致的缩略图请求 URL 与尺寸。 */
    fun resolveThumbnailRequestSpec(
        submission: Submission,
        spec: ThumbnailWarmingSpec
    ): Triple<String, Int, Int>? {
        if (submission.thumbnailUrl.isBlank()) return null
        val displayRatio = when {
            spec.useAspectRatio && submission.thumbnailWidthOnHeightRatio > 0f ->
                submission.thumbnailWidthOnHeightRatio.coerceIn(0.45f, 2.2f)
            spec.compact -> 1f
            else -> 4f / 3f
        }
        val widthPx = spec.cardWidthPx.coerceAtLeast(100f)
        val heightPx = (widthPx / displayRatio).coerceAtLeast(100f)
        val url = negotiateThumbnailUrl(
            thumbnailUrl = submission.thumbnailUrl,
            displayWidthPx = widthPx,
            displayHeightPx = heightPx,
            quality = spec.thumbnailQuality,
            thumbFidelity = spec.thumbnailFidelity
        )
        if (url.isBlank()) return null
        return Triple(url, widthPx.toInt(), heightPx.toInt())
    }

    /**
     * 预热一页缩略图，接入与前台单图加载相同的失败自动重试节奏
     * （[ThumbnailRetryPolicy]：1.5s/3.5s/6s 三档 + 抖动）：
     * 首轮失败的图会自动补拉，只有三轮后仍失败的才计入
     * [WarmBatchResult.failedCount]（无缩略图 URL 的条目除外，那类不重试）。
     * 协程取消时立即中止（含重试等待），不产生额外请求。
     */
    suspend fun warmPageThumbnails(
        context: Context,
        submissions: List<Submission>,
        spec: ThumbnailWarmingSpec,
        perItemTimeoutMs: Long = THUMBNAIL_WARM_TIMEOUT_MS,
        onSubmissionWarmed: (String) -> Unit
    ): WarmBatchResult {
        if (submissions.isEmpty()) return WarmBatchResult()
        val appContext = context.applicationContext
        val loader = ImageLoaderFactory.getInstance(appContext)
        val warmedIds = ConcurrentHashMap.newKeySet<String>()
        var pending: List<Submission> = submissions
        var retryIndex = 0
        var permanentFailures = 0

        while (true) {
            warmWithBoundedPool(
                submissions = pending,
                maxConcurrent = MAX_CONCURRENT_THUMBNAILS,
                perItemTimeoutMs = perItemTimeoutMs,
                warmedKeys = warmedUrlKeys,
                keyResolver = { submission ->
                    resolveThumbnailRequestSpec(submission, spec)?.let { (url, widthPx, heightPx) ->
                        ResolvedThumbnail(
                            dedupeKey = "$url|f=${spec.thumbnailFidelity}",
                            url = url,
                            nativeUrl = submission.thumbnailUrl,
                            widthPx = widthPx,
                            heightPx = heightPx
                        )
                    }
                },
                executor = { item ->
                    AppLifecycleTracker.suspendUntilForeground()
                    val decodeSize = if (spec.thumbnailFidelity) {
                        coil3.size.Size.ORIGINAL
                    } else {
                        coil3.size.Size(item.widthPx, item.heightPx)
                    }
                    val request = ImageRequest.Builder(appContext)
                        .data(item.url)
                        .diskCacheKey(item.url)
                        .memoryCacheKey(imageQualityMemoryKey(item.url, spec.thumbnailFidelity, spec.interpolation))
                        .apply {
                            val headersBuilder = NetworkHeaders.Builder()
                                .set(
                                    com.furflix.app.data.remote.ScrapeThrottle.PRIORITY_HEADER,
                                    com.furflix.app.data.remote.ScrapeThrottle.PRIORITY_BACKGROUND
                                )
                            if (item.nativeUrl.isNotBlank()) {
                                headersBuilder.set(DynamicThumbnail.NATIVE_THUMB_HEADER, item.nativeUrl)
                            }
                            httpHeaders(headersBuilder.build())
                        }
                        .applyImageQuality(
                            fidelity = spec.thumbnailFidelity,
                            size = decodeSize,
                            interpolation = spec.interpolation
                        )
                        .build()
                    loader.execute(request) is SuccessResult
                },
                onSubmissionWarmed = { id ->
                    warmedIds.add(id)
                    onSubmissionWarmed(id)
                }
            )

            // 没缩略图 URL 的条目永远拉不到，不计入重试队列（但仍算失败）
            permanentFailures += pending.count { resolveThumbnailRequestSpec(it, spec) == null }
            pending = pending.filter { sub ->
                sub.id !in warmedIds && resolveThumbnailRequestSpec(sub, spec) != null
            }
            if (pending.isEmpty()) break
            if (retryIndex >= ThumbnailRetryPolicy.maxAutoRetries) break

            val waitMs = ThumbnailRetryPolicy.delayForRetry(retryIndex) +
                ThumbnailRetryPolicy.jitterMs()
            AppLog.info(
                "ThumbPreheater",
                "Retrying ${pending.size} failed thumbnails in ${waitMs}ms (round ${retryIndex + 1}/${ThumbnailRetryPolicy.maxAutoRetries})"
            )
            delay(waitMs)
            retryIndex++
        }

        val result = WarmBatchResult(
            warmedIds = warmedIds.toSet(),
            failedCount = permanentFailures + pending.size
        )
        AppLog.debug(
            "ThumbPreheater",
            "Warmed ${result.warmedIds.size}/${submissions.size} thumbnails (failed=${result.failedCount})"
        )
        return result
    }

    internal data class ResolvedThumbnail(
        val dedupeKey: String,
        val url: String,
        val nativeUrl: String = "",
        val widthPx: Int,
        val heightPx: Int
    )

    internal suspend fun warmWithBoundedPool(
        submissions: List<Submission>,
        maxConcurrent: Int = MAX_CONCURRENT_THUMBNAILS,
        perItemTimeoutMs: Long = THUMBNAIL_WARM_TIMEOUT_MS,
        warmedKeys: MutableSet<String> = warmedUrlKeys,
        keyResolver: (Submission) -> ResolvedThumbnail?,
        executor: suspend (ResolvedThumbnail) -> Boolean,
        onSubmissionWarmed: (String) -> Unit
    ): WarmBatchResult {
        if (submissions.isEmpty()) return WarmBatchResult()
        val semaphore = Semaphore(maxConcurrent.coerceAtLeast(1))
        val warmedIds = ConcurrentHashMap.newKeySet<String>()
        val failedCount = AtomicInteger(0)
        coroutineScope {
            for (submission in submissions) {
                val resolved = keyResolver(submission)
                if (resolved == null) {
                    failedCount.incrementAndGet()
                    continue
                }
                if (warmedKeys.contains(resolved.dedupeKey)) {
                    warmedIds.add(submission.id)
                    onSubmissionWarmed(submission.id)
                    continue
                }
                launch {
                    semaphore.withPermit {
                        val succeeded = try {
                            withTimeoutOrNull(perItemTimeoutMs.coerceAtLeast(1L)) {
                                executor(resolved)
                            } == true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // 单张缩略图加载失败不阻塞整页预热流程
                            false
                        }
                        if (succeeded) {
                            rememberWarmedKey(warmedKeys, resolved.dedupeKey)
                            warmedIds.add(submission.id)
                            onSubmissionWarmed(submission.id)
                        } else {
                            failedCount.incrementAndGet()
                        }
                    }
                }
            }
        }
        return WarmBatchResult(
            warmedIds = warmedIds.toSet(),
            failedCount = failedCount.get()
        )
    }

    fun recordWarmed(url: String, fidelity: Boolean) {
        val clean = url.substringBefore('#').trim()
        if (clean.isNotEmpty()) {
            rememberWarmedKey(warmedUrlKeys, "$clean|f=$fidelity")
        }
    }

    fun isThumbInCoilCache(
        context: Context,
        submission: Submission,
        spec: ThumbnailWarmingSpec
    ): Boolean {
        val (url, _, _) = resolveThumbnailRequestSpec(submission, spec) ?: return false
        val clean = url.substringBefore('#').trim()
        if (clean.isEmpty()) return false
        val dedupeKey = "$clean|f=${spec.thumbnailFidelity}"
        if (warmedUrlKeys.contains(dedupeKey)) return true

        val loader = ImageLoaderFactory.getInstance(context.applicationContext)
        val inMemory = !spec.thumbnailFidelity &&
            loader.memoryCache?.get(coil3.memory.MemoryCache.Key(clean)) != null
        if (inMemory) {
            rememberWarmedKey(warmedUrlKeys, dedupeKey)
            return true
        }
        val onDisk = runCatching {
            loader.diskCache?.openSnapshot(clean)?.let { snapshot ->
                try {
                    true
                } finally {
                    runCatching { snapshot.close() }
                }
            } == true
        }.getOrDefault(false)
        if (onDisk) {
            rememberWarmedKey(warmedUrlKeys, dedupeKey)
            return true
        }
        return false
    }

    fun filterAlreadyCachedIds(
        context: Context,
        submissions: List<Submission>,
        spec: ThumbnailWarmingSpec
    ): List<String> {
        if (submissions.isEmpty()) return emptyList()
        val cachedIds = ArrayList<String>(submissions.size)
        for (submission in submissions) {
            if (submission.id.isNotEmpty() && isThumbInCoilCache(context, submission, spec)) {
                cachedIds.add(submission.id)
            }
        }
        return cachedIds
    }

    fun clear() {
        warmedUrlKeys.clear()
    }
}
