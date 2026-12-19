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
import kotlinx.coroutines.ensureActive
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
    private val pagesPerBatch: Int = 50,
    /** 页间节流钩子；单测用挂起屏障复现「取消恰好落在节流窗内」。默认等价于 delay。 */
    private val paceBetweenPages: suspend (Long) -> Unit = { delay(it) }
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

    /** 第 1 页是否已由 seed 或扫描提交过；防止两份首屏快照被并集混合。 */
    private var scanCommittedPage1: Boolean = false

    private var scanJob: Job? = null
    private var currentFilter: SubmissionFilterState = SubmissionFilterState()
    private var currentFetcher: (suspend (page: Int, cursorUrl: String?) -> GalleryPagePayload)? = null

    /**
     * 扫描代际。任何一次「重置缓存 / 停止 / 换筛选 / 起新批次」都会自增；
     * [scanBatch] 在开始处捕获，之后每次写缓存或状态前都对一次。
     *
     * 只靠 `Job.cancel()` 不够：fetcher 是外部传入的挂起函数，取消不一定在被调方
     * 立刻生效（阻塞 IO、吞掉 CancellationException）；没有代际校验时，旧批次迟到的
     * 回包会被 `appendPage` 追加到已切换的上下文里，甚至把 `active=false` 的搜索态复活。
     */
    private var generation: Int = 0

    /** 由首屏正常加载回填第 1 页，避免用户起搜时重复请求第 1 页。 */
    fun seedFirstPage(contextKey: String, payload: GalleryPagePayload) {
        if (contextKey.isBlank()) return
        if (cacheContextKey != contextKey) {
            // 上下文切换：旧批次的回包不能再写进新上下文，且旧 fetcher/扫描态
            // 必须解绑，否则 UI 会停在「扫描中」并继续用上一个账号的 fetcher。
            generation++
            scanJob?.cancel()
            scanJob = null
            resetCacheOnly(contextKey)
            currentFetcher = null
            // 换上下文后旧扫描已作废：搜索态整体复位，不保留「扫描中」也不保留
            // 上一个上下文的 matches/hasMore，等新上下文自己 seed/update。
            _state.value = FavoritesSearchState(
                active = _state.value.active,
                scannedPages = pagesScanned,
                scannedItems = cachedItems.size,
                hasMorePages = hasMore,
                matches = emptyList()
            )
        }
        if (pagesScanned == 0 && payload.page == 1) {
            // 首屏回填与在飞扫描可能同时到达：只有「扫描尚未提交过第 1 页」才允许
            // 回填，否则两份不同快照的 ID 求并集会混合新旧条目并覆盖游标。
            if (scanCommittedPage1) return
            scanCommittedPage1 = true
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
            generation++
            scanJob?.cancel()
            scanJob = null
            resetCacheOnly(contextKey)
            currentFetcher = null
        }
        currentFilter = filter
        currentFetcher = fetcher

        val shouldTraverse = filter.query.isNotBlank() || filter.type != SubmissionTypeGroup.ALL
        if (!shouldTraverse) {
            generation++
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
            generation++
            scanJob = null
            return
        }
        generation++
        val epoch = generation
        scanJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            scanBatch(pagesPerBatch, epoch)
        }
    }

    /** 中途停止扫描，保留当前已命中的全部结果并允许稍后继续。 */
    fun stopScan() {
        generation++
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
        generation++
        val epoch = generation
        scanJob?.cancel()
        _state.value = cur.copy(isScanning = true, error = null)
        scanJob = scope.launch {
            scanBatch(pagesPerBatch, epoch)
        }
    }

    /** 错误恢复：从失败的同一游标继续，不丢失已遍历数据。 */
    fun retryScan() = continueScan()

    /** 清空全部缓存与搜索态（下拉刷新 / NSFW 切换 / 账号切换时调用）。 */
    fun invalidate() {
        generation++
        scanJob?.cancel()
        scanJob = null
        resetCacheOnly("")
        currentFilter = SubmissionFilterState()
        currentFetcher = null
        _state.value = FavoritesSearchState()
    }

    private fun resetCacheOnly(newContextKey: String) {
        generation++
        cacheContextKey = newContextKey
        cachedItems.clear()
        seenIds.clear()
        pagesScanned = 0
        nextCursorUrl = null
        hasMore = true
        visitedCursors.clear()
        scanCommittedPage1 = false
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
        // 本页被本地屏蔽词/NSFW 过滤成空列表时，`hasNext` 与游标依然有效：
        // 用 submissions 是否为空判断会让后续页永远扫不到。环路由 visitedCursors 保护。
        hasMore = payload.hasNext && next != null && next !in visitedCursors
    }

    private suspend fun scanBatch(maxPagesInBatch: Int, epoch: Int) {
        val fetcher = currentFetcher ?: return
        var fetchedInBatch = 0
        val ctx = currentCoroutineContext()

        while (ctx.isActive && hasMore && fetchedInBatch < maxPagesInBatch) {
            if (epoch != generation) return
            val nextPage = pagesScanned + 1
            val cursor = if (nextPage == 1) null else nextCursorUrl
            if (nextPage > 1) {
                // 延迟之前只做「是否走过」的判定，不写入 visitedCursors：
                // 若在节流窗里被 stopScan/invalidate 取消，游标不能被永久占用，
                // 否则 continueScan 会把这一页当成环路直接结束。
                if (cursor.isNullOrBlank() || cursor in visitedCursors) {
                    hasMore = false
                    break
                }
                if (delayBetweenPagesMs > 0L) paceBetweenPages(delayBetweenPagesMs)
                ctx.ensureActive()
                if (epoch != generation) return
            }

            val payload = try {
                fetcher(nextPage, cursor)
            } catch (ce: CancellationException) {
                // 若是当前批次自身被取消（stop/invalidate/换上下文），直接把取消继续抛；
                // 若是 fetcher 内部取消（如 withTimeout）而批次仍有效，只结束本页状态，
                // 不能让 isScanning 永远停在 true——游标尚未写入 visitedCursors，可重试。
                if (!ctx.isActive || epoch != generation) throw ce
                _state.value = _state.value.copy(
                    isScanning = false,
                    scannedPages = pagesScanned,
                    scannedItems = cachedItems.size,
                    hasMorePages = hasMore,
                    error = ce.message ?: "Cancelled"
                )
                return
            } catch (e: Exception) {
                if (epoch != generation) return
                _state.value = _state.value.copy(
                    isScanning = false,
                    scannedPages = pagesScanned,
                    scannedItems = cachedItems.size,
                    hasMorePages = hasMore,
                    error = e.message ?: e.javaClass.simpleName
                )
                return
            }

            // 取消后或已换上下文：丢弃这页，既不追加也不动游标
            if (!ctx.isActive || epoch != generation) return
            if (nextPage == 1) {
                if (scanCommittedPage1) return
                scanCommittedPage1 = true
            }
            if (cursor != null) visitedCursors.add(cursor)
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

        if (epoch != generation) return
        // 批末只改本批次负责的两个字段：整对象重建会把 updateFilter(!shouldTraverse)
        // 或 invalidate() 刚写入的 active/error 盖回旧值，让已退出的搜索态复活。
        _state.value = _state.value.copy(
            isScanning = false,
            hasMorePages = hasMore
        )
    }
}
