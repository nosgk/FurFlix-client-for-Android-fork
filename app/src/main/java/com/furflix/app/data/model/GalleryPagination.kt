package com.furflix.app.data.model

/**
 * 分页机制分类（对齐 FurAffinity 网页真实行为）：
 * - [PAGE_NUMBERED]：URL 带页码参数/路径（Search / Browse / 用户主画廊 / Scraps / 文件夹），
 *   支持直接跳转至任意页码；
 * - [CURSOR]：游标链路翻页（Latest `/msg/submissions/new~id@72`、Favorites `/favorites/{user}/{id}/next`），
 *   站点忽略任意页码直跳，仅支持上/下一页与沿游标链顺次预加载。
 */
enum class GalleryPaginationMode {
    PAGE_NUMBERED,
    CURSOR
}

/**
 * 抓取层返回的单页结构化回包：作品列表 + 站点分页元数据。
 */
data class GalleryPagePayload(
    val page: Int,
    val submissions: List<Submission>,
    val rawCount: Int = submissions.size,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = page > 1,
    val nextUrl: String? = null,
    val prevUrl: String? = null,
    val searchStats: SearchQueryStats? = null
)

/**
 * 页面缓存在内存中的单页条目：区分“用户已访问渲染”与“仅后台预加载并完成缩略图预热”。
 */
data class CachedGalleryPage(
    val page: Int,
    val submissions: List<Submission>,
    val rawCount: Int,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = page > 1,
    val nextUrl: String? = null,
    val prevUrl: String? = null,
    val searchStats: SearchQueryStats? = null,
    val visited: Boolean = false,
    val warmedThumbIds: Set<String> = emptySet(),
    val preheatCompleted: Boolean = false,
    val fetchedAt: Long = System.currentTimeMillis()
)

/**
 * Single page segment inside a continuously stitched gallery list.
 */
data class GalleryPageRange(
    val page: Int,
    val startIndex: Int,
    val count: Int
) {
    val endExclusive: Int get() = startIndex + count
}

/**
 * One-shot viewport scroll target emitted by [com.furflix.app.viewmodel.GalleryPaginationController]
 * when jumping/stepping to a page inside a continuously stitched gallery list.
 */
data class GalleryScrollToPageRequest(
    val requestId: Int,
    val targetPage: Int
)

/**
 * One-shot scroll-anchor compensation emitted after prepending an earlier page above the
 * current top in continuous mode so the viewport stays pinned to the exact same card.
 */
data class GalleryPrependShift(
    val shiftId: Int,
    val addedLazyEntries: Int
)

/**
 * 暴露给各画廊 UI 的不可变分页与预加载状态快照。
 */
data class GalleryPaginationState(
    val contextKey: String = "",
    val paginationMode: GalleryPaginationMode = GalleryPaginationMode.PAGE_NUMBERED,
    val currentPage: Int = 1,
    /** 当前视口实际浏览到的页码（连页模式下随上下滚动实时更新）。 */
    val visiblePage: Int = currentPage,
    /** 当前列表中已衔接的首个页码（未开启连续衔接时等于 [currentPage]）。 */
    val loadedStartPage: Int = 1,
    /** 连页拼接后的各页索引区间；未拼接或单页时至多 1 段。 */
    val pageRanges: List<GalleryPageRange> = emptyList(),
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val isPageLoading: Boolean = false,
    /** 自动衔接下一页（或连页模式下向后拼接跳页）正在加载（不触发整页骨架与顶栏刷新指示器）。 */
    val isAppendingNextPage: Boolean = false,
    /** 连页模式下向上补齐上一页正在加载。 */
    val isPrependingPrevPage: Boolean = false,
    /** 仅在“替换列表”的切页/刷新/切换上下文时自增；连续衔接/连页跳页不自增，避免列表滚回顶部。 */
    val replaceEpoch: Int = 0,
    /** 连页模式下页码跳转/翻页完成后的一次性滚动定位指令。 */
    val scrollToPageRequest: GalleryScrollToPageRequest? = null,
    /** 连页模式下向上补齐旧页后的视口位移补偿指令。 */
    val prependShift: GalleryPrependShift? = null,
    val isJumping: Boolean = false,
    val jumpCurrentStep: Int = 0,
    val jumpTotalSteps: Int = 0,
    val cachedWorksCount: Int = 0,
    val cachedPageNumbers: List<Int> = emptyList(),
    val isPreloading: Boolean = false,
    /**
     * 「预热本页」：正在把当前页还没进 Coil 缓存的缩略图补齐。
     * 与 [isPreloading]（预加载下 X 页）互斥，两者任一进行中时另一按钮禁用。
     */
    val isPreloadingCurrentPage: Boolean = false,
    val preloadCompletedPages: Int = 0,
    val preloadTotalPages: Int = 0,
    val preloadFailedPages: Int = 0,
    val preloadFailedThumbs: Int = 0,
    val reachedEndByPreload: Boolean = false,
    val preloadError: String? = null
) {
    /** 供悬浮页码窗显示的实时页码：连页跨页时取视口页码，否则取当前页。 */
    val displayPage: Int get() = if (pageRanges.size > 1) visiblePage.coerceAtLeast(1) else currentPage
}

/**
 * 画廊分页、跳页校验、预加载页码规划与范围压缩的纯函数集合（无 Android 依赖，供 JVM 单测直接覆盖）。
 */
object GalleryPaginationLogic {

    const val DEFAULT_PRELOAD_PAGES = 3
    const val MIN_PRELOAD_PAGES = 1
    const val MAX_PRELOAD_PAGES = 20

    fun clampPreloadPageCount(count: Int): Int =
        count.coerceIn(MIN_PRELOAD_PAGES, MAX_PRELOAD_PAGES)

    /**
     * 跳页目标校验：仅允许正整数；< 1 修正为 1。
     */
    fun clampJumpPage(requestedPage: Int?): Int =
        (requestedPage ?: 1).coerceAtLeast(1)

    /**
     * 计算本次点击「预加载下 X 页」应抓取的目标页码列表：
     * 从当前页起跨过连续已缓存区间，顺次选取最多 [count] 个尚未缓存的页码。
     */
    fun computeNextPreloadPages(
        currentPage: Int,
        count: Int,
        cachedPages: Set<Int>
    ): List<Int> {
        val targetCount = count.coerceAtLeast(0)
        if (targetCount == 0) return emptyList()
        var cursor = currentPage.coerceAtLeast(1)
        while (cursor in cachedPages) {
            cursor++
        }
        val result = ArrayList<Int>(targetCount)
        while (result.size < targetCount) {
            if (cursor !in cachedPages) {
                result.add(cursor)
            }
            cursor++
        }
        return result
    }

    /**
     * 页面抓取超时落在 CF 过盾期间时，是否续期等待（2026-12 模拟器端到端实测）。
     *
     * 实测：`Page fetch timed out page=1` 发生在 `CF verification passed`（clearance
     * 签发）后 0.9s —— 外层 15s 的 withTimeout 把已经成功的过盾连结果一起判死。
     * 把过盾等待从「页面抓取的 15s 预算」里剥离出来：过盾期间（飞行进行中，或本次
     * 抓取期间刚签发 clearance）允许续期，直到总耗时达到 `pageTimeoutMs + overheadWindowMs`。
     *
     * @param cfInProgress 抓取超时时过盾是否仍在进行（飞行未结束 / 本次抓取期间刚签发 clearance）
     * @param elapsedMs 本次抓取已耗时间（含被续期前的全部尝试）
     */
    fun shouldExtendFetchForCf(
        cfInProgress: Boolean,
        elapsedMs: Long,
        pageTimeoutMs: Long,
        overheadWindowMs: Long
    ): Boolean = cfInProgress && elapsedMs < pageTimeoutMs + overheadWindowMs

    /**
     * 将已缓存页码集合折叠为紧凑区间串（如 `[1, 2, 3, 4, 6]` → `"1–4, 6"`）。
     */
    fun formatCachedPageRanges(pages: Collection<Int>): String {
        val sorted = pages.filter { it > 0 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var rangeStart = sorted[0]
        var rangeEnd = sorted[0]
        for (i in 1 until sorted.size) {
            val p = sorted[i]
            if (p == rangeEnd + 1) {
                rangeEnd = p
            } else {
                parts.add(if (rangeStart == rangeEnd) "$rangeStart" else "$rangeStart–$rangeEnd")
                rangeStart = p
                rangeEnd = p
            }
        }
        parts.add(if (rangeStart == rangeEnd) "$rangeStart" else "$rangeStart–$rangeEnd")
        return parts.joinToString(", ")
    }
}
