package com.furflix.app.data.remote

import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.Submission
import com.furflix.app.ui.components.SubmissionFilterState
import com.furflix.app.ui.components.SubmissionTypeGroup
import com.furflix.app.ui.components.applySubmissionFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 收藏夹全页遍历搜索的实时状态。 */
data class FavoritesSearchState(
    val active: Boolean = false,
    val isScanning: Boolean = false,
    val scannedPages: Int = 0,
    val scannedItems: Int = 0,
    val hasMorePages: Boolean = false,
    val matches: List<Submission> = emptyList(),
    val error: String? = null
)

/**
 * 收藏夹全页遍历搜索引擎（纯协程实现，无 Android 框架依赖，支持 JVM 单测）：
 * - FA 站点未提供收藏夹服务端搜索接口，且收藏夹为纯游标分页（`/favorites/{user}/{favId}/next`）；
 * - 本引擎自动按游标逐页抓取并缓存在内存中：用户输入关键词或按类型筛选时，先立即匹配已缓存页，
 *   再在后台节流遍历剩余页面并实时流式推送命中结果；
 * - 重复改词/切换排序复用已扫页零重拉；支持中途停止、继续遍历、错误处无损重试及游标环路保护。
 */
class FavoritesSearchEngine(
    private val scope: CoroutineScope,
    private val delayBetweenPagesMs: Long = 150L,
    private val pagesPerBatch: Int = 50
) {
    private val _state = MutableStateFlow(FavoritesSearchState())
    val state: StateFlow<FavoritesSearchState> = _state.asStateFlow()

    private var cacheContextKey: String = ""
    private val cachedItems = ArrayList<Submission>()
    private val seenIds = HashSet<String>()
    private var pagesScanned: Int = 0
    private var nextCursorUrl: String? = null
    private var hasMore: Boolean = true
    private val visitedCursors = HashSet<String>()

    private var scanJob: Job? = null
    private var currentFilter: SubmissionFilterState = SubmissionFilterState()
    private var currentFetcher: (suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload)? = null

    /** 由首屏正常加载回填第 1 页，避免用户起搜时重复请求第 1 页。 */
    fun seedFirstPage(contextKey: String, payload: GalleryPagePayload) {
        if (contextKey.isBlank()) return
        if (cacheContextKey != contextKey) {
            resetCacheOnly(contextKey)
        }
        if (pagesScanned == 0 && payload.page == 1) {
            appendPage(payload, pageNum = 1)
            if (_state.value.active) {
                val matches = applySubmissionFilter(cachedItems, currentFilter)
                _state.value = _state.value.copy(
                    scannedPages = pagesScanned,
                    scannedItems = cachedItems.size,
                    hasMorePages = hasMore,
                    matches = matches
                )
            }
        }
    }

    /**
     * 更新筛选条件：
     * - 关键词非空或类型非 ALL 时进入全页遍历搜索态（先瞬时命中已缓存页，再后台续扫剩余页）；
     * - 关键词为空且类型为 ALL 时退出遍历搜索态，但保留内存缓存供下次秒查。
     */
    fun updateFilter(
        contextKey: String,
        filter: SubmissionFilterState,
        debounceMs: Long = 450L,
        fetcher: suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload
    ) {
        if (cacheContextKey != contextKey) {
            resetCacheOnly(contextKey)
        }
        currentFilter = filter
        currentFetcher = fetcher

        val shouldTraverse = filter.query.isNotBlank() || filter.type != SubmissionTypeGroup.ALL
        if (!shouldTraverse) {
            scanJob?.cancel()
            scanJob = null
            _state.value = FavoritesSearchState(
                active = false,
                isScanning = false,
                scannedPages = pagesScanned,
                scannedItems = cachedItems.size,
                hasMorePages = hasMore,
                matches = emptyList(),
                error = null
            )
            return
        }

        val immediateMatches = applySubmissionFilter(cachedItems, filter)
        _state.value = FavoritesSearchState(
            active = true,
            isScanning = hasMore,
            scannedPages = pagesScanned,
            scannedItems = cachedItems.size,
            hasMorePages = hasMore,
            matches = immediateMatches,
            error = null
        )

        scanJob?.cancel()
        if (!hasMore) {
            scanJob = null
            return
        }
        scanJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            scanBatch(pagesPerBatch)
        }
    }

    /** 中途停止扫描，保留当前已命中的全部结果并允许稍后继续。 */
    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        val cur = _state.value
        if (cur.active) {
            _state.value = cur.copy(isScanning = false, hasMorePages = hasMore)
        }
    }

    /** 从上次暂停或达到单批上限的游标继续遍历下一页。 */
    fun continueScan() {
        val cur = _state.value
        if (!cur.active || !hasMore || currentFetcher == null) return
        scanJob?.cancel()
        _state.value = cur.copy(isScanning = true, error = null)
        scanJob = scope.launch {
            scanBatch(pagesPerBatch)
        }
    }

    /** 错误恢复：从失败的同一游标继续，不丢失已遍历数据。 */
    fun retryScan() = continueScan()

    /** 清空全部缓存与搜索态（下拉刷新 / NSFW 切换 / 账号切换时调用）。 */
    fun invalidate() {
        scanJob?.cancel()
        scanJob = null
        resetCacheOnly("")
        currentFilter = SubmissionFilterState()
        currentFetcher = null
        _state.value = FavoritesSearchState()
    }

    private fun resetCacheOnly(newContextKey: String) {
        cacheContextKey = newContextKey
        cachedItems.clear()
        seenIds.clear()
        pagesScanned = 0
        nextCursorUrl = null
        hasMore = true
        visitedCursors.clear()
    }

    private fun appendPage(payload: GalleryPagePayload, pageNum: Int) {
        for (item in payload.submissions) {
            if (seenIds.add(item.id)) {
                cachedItems.add(item)
            }
        }
        pagesScanned = pageNum
        val next = payload.nextUrl?.trim()?.takeIf { it.isNotEmpty() }
        nextCursorUrl = next
        hasMore = payload.hasNext && next != null && next !in visitedCursors && payload.submissions.isNotEmpty()
    }

    private suspend fun scanBatch(maxPagesInBatch: Int) {
        val fetcher = currentFetcher ?: return
        var fetchedInBatch = 0
        val ctx = currentCoroutineContext()

        while (ctx.isActive && hasMore && fetchedInBatch < maxPagesInBatch) {
            val nextPage = pagesScanned + 1
            val cursor = if (nextPage == 1) null else nextCursorUrl
            if (nextPage > 1) {
                if (cursor.isNullOrBlank() || !visitedCursors.add(cursor)) {
                    hasMore = false
                    break
                }
                if (delayBetweenPagesMs > 0L) delay(delayBetweenPagesMs)
            }

            val payload = try {
                fetcher(nextPage, cursor)
            } catch (ce: CancellationException) {
                if (cursor != null) visitedCursors.remove(cursor)
                throw ce
            } catch (e: Exception) {
                if (cursor != null) visitedCursors.remove(cursor)
                _state.value = _state.value.copy(
                    isScanning = false,
                    scannedPages = pagesScanned,
                    scannedItems = cachedItems.size,
                    hasMorePages = hasMore,
                    error = e.message ?: e.javaClass.simpleName
                )
                return
            }

            appendPage(payload, pageNum = nextPage)
            fetchedInBatch++
            val matches = applySubmissionFilter(cachedItems, currentFilter)
            _state.value = FavoritesSearchState(
                active = true,
                isScanning = hasMore && fetchedInBatch < maxPagesInBatch,
                scannedPages = pagesScanned,
                scannedItems = cachedItems.size,
                hasMorePages = hasMore,
                matches = matches,
                error = null
            )
        }

        val finalMatches = applySubmissionFilter(cachedItems, currentFilter)
        _state.value = FavoritesSearchState(
            active = true,
            isScanning = false,
            scannedPages = pagesScanned,
            scannedItems = cachedItems.size,
            hasMorePages = hasMore,
            matches = finalMatches,
            error = null
        )
    }
}
