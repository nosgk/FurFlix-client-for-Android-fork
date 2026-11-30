package com.furflix.app.data.local

import kotlin.random.Random

/**
 * 缩略图失败自动重试的统一节奏（前台单图加载与后台预热共用）。
 *
 * 第 1/2/3 次重试分别等待 1.5s / 3.5s / 6s，每次叠加 0–450ms 抖动，避免同一屏
 * 失败图在同一毫秒一起冲回服务端。
 *
 * 背景：这两条链路曾各写一套——RetryImageState 的自动退避是 1.5/3.5/6s，而
 * GalleryThumbnailPreheater 对每张图只试一次就直接计入"跳过 N 张"。结果同一张
 * 失败缩略图在列表里会自己恢复，在"预热本页"的结果里却永久失败。抽成同一份策略后，
 * 预热也按同样节奏自动补拉。
 */
object ThumbnailRetryPolicy {

    val AUTO_RETRY_DELAYS_MS = longArrayOf(1_500L, 3_500L, 6_000L)

    /** 第 [retryIndex] 次重试（0 起）的等待时长；越界收敛到最后一档。 */
    fun delayForRetry(retryIndex: Int): Long =
        AUTO_RETRY_DELAYS_MS[retryIndex.coerceIn(0, AUTO_RETRY_DELAYS_MS.lastIndex)]

    /** 抖动：0–450ms */
    fun jitterMs(random: Random = Random.Default): Long = random.nextLong(0L, 451L)

    /** 预热链路最多自动补拉的轮数（与前台单图自动重试次数同档）。 */
    val maxAutoRetries: Int get() = AUTO_RETRY_DELAYS_MS.size
}
