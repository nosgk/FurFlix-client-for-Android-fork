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
    val totalPages: Int? = null,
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
    val totalPages: Int? = null,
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
 * 暴露给各画廊 UI 的不可变分页与预加载状态快照。
 */
data class GalleryPaginationState(
    val contextKey: String = "",
    val paginationMode: GalleryPaginationMode = GalleryPaginationMode.PAGE_NUMBERED,
    val currentPage: Int = 1,
    val totalPages: Int? = null,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val isPageLoading: Boolean = false,
    val isJumping: Boolean = false,
    val jumpCurrentStep: Int = 0,
    val jumpTotalSteps: Int = 0,
    val cachedWorksCount: Int = 0,
    val cachedPageNumbers: List<Int> = emptyList(),
    val isPreloading: Boolean = false,
    val preloadCompletedPages: Int = 0,
    val preloadTotalPages: Int = 0,
    val preloadFailedPages: Int = 0,
    val preloadFailedThumbs: Int = 0,
    val reachedEndByPreload: Boolean = false,
    val preloadError: String? = null
)

/**
 * 画廊分页、跳页校验、预加载页码规划与范围压缩的纯函数集合（无 Android 依赖，供 JVM 单测直接覆盖）。
 */
object GalleryPaginationLogic {

    const val DEFAULT_PRELOAD_PAGES = 3
    const val MIN_PRELOAD_PAGES = 1
    const val MAX_PRELOAD_PAGES = 20

    /** FA /search/ 实测服务端最大匹配数上限（offset + perpage <= 5000）。 */
    const val FA_SEARCH_MAX_MATCHES = 5_000L

    fun clampPreloadPageCount(count: Int): Int =
        count.coerceIn(MIN_PRELOAD_PAGES, MAX_PRELOAD_PAGES)

    /**
     * 跳页目标校验：仅允许正整数；< 1 修正为 1；已知总页数且 > totalPages 时修正为末页。
     */
    fun clampJumpPage(requestedPage: Int?, totalPages: Int?): Int {
        val positive = (requestedPage ?: 1).coerceAtLeast(1)
        return if (totalPages != null && totalPages >= 1) {
            positive.coerceAtMost(totalPages)
        } else {
            positive
        }
    }

    /**
     * 计算本次点击「预加载下 X 页」应抓取的目标页码列表：
     * 从当前页起跨过连续已缓存区间，顺次选取最多 [count] 个尚未缓存的页码；
     * 若触达已知 [totalPages] 则提前截断。
     */
    fun computeNextPreloadPages(
        currentPage: Int,
        count: Int,
        cachedPages: Set<Int>,
        totalPages: Int?
    ): List<Int> {
        val targetCount = count.coerceAtLeast(0)
        if (targetCount == 0) return emptyList()
        var cursor = currentPage.coerceAtLeast(1)
        while (cursor in cachedPages) {
            if (totalPages != null && cursor >= totalPages) return emptyList()
            cursor++
        }
        val result = ArrayList<Int>(targetCount)
        while (result.size < targetCount) {
            if (totalPages != null && cursor > totalPages) break
            if (cursor !in cachedPages) {
                result.add(cursor)
            }
            if (totalPages != null && cursor >= totalPages) break
            cursor++
        }
        return result
    }

    /**
     * 根据服务端命中的总结果数与 perpage 推算总页数（Search 遵守 5000 上限）。
     */
    fun computeCappedTotalPages(
        totalResults: Long?,
        perPage: Int,
        maxMatches: Long = FA_SEARCH_MAX_MATCHES
    ): Int? {
        if (totalResults == null || totalResults < 0L || perPage <= 0) return null
        if (totalResults == 0L) return 1
        val effectiveTotal = minOf(totalResults, maxMatches)
        return ((effectiveTotal + perPage - 1L) / perPage).toInt().coerceAtLeast(1)
    }

    /** 根据作品总数与单页条目数计算已知总页数（用户画廊/文件夹/收藏夹均按 72 条/页）。 */
    fun computePageCount(totalSubmissions: Int?, perPage: Int = 72): Int? {
        if (totalSubmissions == null || totalSubmissions <= 0 || perPage <= 0) return null
        return ((totalSubmissions + perPage - 1) / perPage).coerceAtLeast(1)
    }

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
