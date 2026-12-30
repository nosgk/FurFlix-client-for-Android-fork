package com.furay.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furay.app.data.model.GalleryLayoutIndexMap
import com.furay.app.data.model.GalleryPaginationState
import com.furay.app.data.model.GalleryScrollAnchor
import com.furay.app.data.model.Submission
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 画廊快速拖动滚动条（时间线）+ 最后浏览位置记忆 + 视口优先统计调度（Module 2 & 3）。
 */

/** 懒列表滚动句柄：三种 Lazy 状态没有公共父类型，用适配器统一。 */
interface GalleryScrollHandle {
    val firstVisibleIndex: Int
    val firstVisibleOffset: Int
    val totalCount: Int
    val isScrollInProgress: Boolean
    val canScrollForward: Boolean get() = true
    fun visibleItemIndices(): List<Int>
    suspend fun scrollTo(index: Int, offset: Int = 0)

    /** 连续 0f..1f 滚动进度（含首项像素偏移与触底判定），驱动无卡顿的右侧滚动条。 */
    fun scrollProgress(): Float {
        val total = totalCount
        if (total <= 1) return 0f
        if (!canScrollForward && firstVisibleIndex > 0) return 1f
        return (firstVisibleIndex.toFloat() / (total - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    /** 按 0f..1f 比例平滑定位（含项内像素微调），避免拖动时整行跳变卡顿。 */
    suspend fun scrollToFraction(fraction: Float) {
        val total = totalCount
        if (total <= 1) return
        val f = fraction.coerceIn(0f, 1f)
        val idx = (f * (total - 1)).toInt().coerceIn(0, total - 1)
        scrollTo(idx, 0)
    }
}

private fun computeFractionalProgress(
    firstIdx: Int,
    firstOffset: Int,
    total: Int,
    canScrollForward: Boolean,
    firstItemSizePx: Int,
    visibleSpan: Int
): Float {
    if (total <= 1 || visibleSpan <= 0) return 0f
    if (!canScrollForward && (firstIdx > 0 || firstOffset > 0)) return 1f
    val fracPos = firstIdx + (firstOffset.toFloat() / firstItemSizePx.coerceAtLeast(1)).coerceIn(0f, 0.999f)
    val maxFirst = (total - visibleSpan).coerceAtLeast(1)
    return (fracPos / maxFirst).coerceIn(0f, 1f)
}

private fun computeFractionScrollTarget(
    fraction: Float,
    total: Int,
    visibleSpan: Int,
    avgItemSizePx: Int
): Pair<Int, Int> {
    val f = fraction.coerceIn(0f, 1f)
    val maxFirst = (total - visibleSpan.coerceAtLeast(1)).coerceAtLeast(1)
    val exact = f * maxFirst
    val idx = exact.toInt().coerceIn(0, (total - 1).coerceAtLeast(0))
    val subOffset = if (f >= 0.999f) 0 else ((exact - idx) * avgItemSizePx.coerceAtLeast(0)).toInt().coerceAtLeast(0)
    return idx to subOffset
}

fun lazyListHandle(state: LazyListState): GalleryScrollHandle = object : GalleryScrollHandle {
    override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
    override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
    override val totalCount: Int get() = state.layoutInfo.totalItemsCount
    override val isScrollInProgress: Boolean get() = state.isScrollInProgress
    override val canScrollForward: Boolean get() = state.canScrollForward
    override fun visibleItemIndices(): List<Int> = state.layoutInfo.visibleItemsInfo.map { it.index }

    override fun scrollProgress(): Float {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return 0f
        return computeFractionalProgress(
            state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset,
            state.layoutInfo.totalItemsCount, state.canScrollForward,
            visible.first().size, visible.size
        )
    }

    override suspend fun scrollTo(index: Int, offset: Int) {
        state.scrollToItem(index.coerceIn(0, (totalCount - 1).coerceAtLeast(0)), offset.coerceAtLeast(0))
    }

    override suspend fun scrollToFraction(fraction: Float) {
        val visible = state.layoutInfo.visibleItemsInfo
        val total = state.layoutInfo.totalItemsCount
        if (total <= 1) return
        val avg = if (visible.isNotEmpty()) visible.sumOf { it.size } / visible.size else 0
        val (idx, offset) = computeFractionScrollTarget(fraction, total, visible.size, avg)
        state.scrollToItem(idx, offset)
    }
}

fun lazyGridHandle(state: LazyGridState): GalleryScrollHandle = object : GalleryScrollHandle {
    override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
    override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
    override val totalCount: Int get() = state.layoutInfo.totalItemsCount
    override val isScrollInProgress: Boolean get() = state.isScrollInProgress
    override val canScrollForward: Boolean get() = state.canScrollForward
    override fun visibleItemIndices(): List<Int> = state.layoutInfo.visibleItemsInfo.map { it.index }

    override fun scrollProgress(): Float {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return 0f
        return computeFractionalProgress(
            state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset,
            state.layoutInfo.totalItemsCount, state.canScrollForward,
            visible.first().size.height, visible.size
        )
    }

    override suspend fun scrollTo(index: Int, offset: Int) {
        state.scrollToItem(index.coerceIn(0, (totalCount - 1).coerceAtLeast(0)), offset.coerceAtLeast(0))
    }

    override suspend fun scrollToFraction(fraction: Float) {
        val visible = state.layoutInfo.visibleItemsInfo
        val total = state.layoutInfo.totalItemsCount
        if (total <= 1) return
        val avg = if (visible.isNotEmpty()) visible.sumOf { it.size.height } / visible.size else 0
        val (idx, offset) = computeFractionScrollTarget(fraction, total, visible.size, avg)
        state.scrollToItem(idx, offset)
    }
}

fun lazyStaggeredHandle(state: LazyStaggeredGridState): GalleryScrollHandle = object : GalleryScrollHandle {
    override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
    override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
    override val totalCount: Int get() = state.layoutInfo.totalItemsCount
    override val isScrollInProgress: Boolean get() = state.isScrollInProgress
    override val canScrollForward: Boolean get() = state.canScrollForward
    override fun visibleItemIndices(): List<Int> = state.layoutInfo.visibleItemsInfo.map { it.index }

    override fun scrollProgress(): Float {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return 0f
        return computeFractionalProgress(
            state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset,
            state.layoutInfo.totalItemsCount, state.canScrollForward,
            visible.first().size.height, visible.size
        )
    }

    override suspend fun scrollTo(index: Int, offset: Int) {
        state.scrollToItem(index.coerceIn(0, (totalCount - 1).coerceAtLeast(0)), offset.coerceAtLeast(0))
    }

    override suspend fun scrollToFraction(fraction: Float) {
        val visible = state.layoutInfo.visibleItemsInfo
        val total = state.layoutInfo.totalItemsCount
        if (total <= 1) return
        val avg = if (visible.isNotEmpty()) visible.sumOf { it.size.height } / visible.size else 0
        val (idx, offset) = computeFractionScrollTarget(fraction, total, visible.size, avg)
        state.scrollToItem(idx, offset)
    }
}

/**
 * 进程期滚动锚点内存库：
 * 即使路由重组或切换视图（Grid ↔ Masonry ↔ List）销毁了 Lazy*State，
 * 也能在 0ms 内把同一 (index, offsetPx, anchorId) 精确写回新列表；DataStore 承担冷启动持久化。
 */
object SessionScrollMemory {
    private const val MAX_ANCHORS = 128
    private val lock = Any()
    private val anchors = object : LinkedHashMap<String, GalleryScrollAnchor>(32, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, GalleryScrollAnchor>?
        ): Boolean = size > MAX_ANCHORS
    }

    fun get(key: String): GalleryScrollAnchor? = synchronized(lock) { anchors[key] }

    fun put(key: String, anchor: GalleryScrollAnchor) {
        synchronized(lock) { anchors[key] = anchor }
    }

    fun clearKey(key: String) {
        synchronized(lock) { anchors.remove(key) }
    }

    fun clearPrefix(prefix: String) {
        synchronized(lock) { anchors.keys.removeIf { it.startsWith(prefix) } }
    }
}

/**
 * 详情页 ↔ 列表页返回位置同步：
 * 若用户在详情页内横向滑动切到了别的条目，返回列表时若该条目已滚出视口则顺势对齐到该条目；
 * 若仍在原点或条目已可见，则保留精确像素位置不动。
 */
object DetailReturnSync {
    data class PendingDetailReturn(val initialPostId: String, val lastPostId: String)

    private const val MAX_RECORDS = 64
    private val lock = Any()
    private val records = object : LinkedHashMap<String, PendingDetailReturn>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, PendingDetailReturn>?
        ): Boolean = size > MAX_RECORDS
    }

    fun record(sourceKey: String, initialPostId: String, lastPostId: String) {
        if (sourceKey.isNotEmpty() && lastPostId.isNotEmpty()) {
            synchronized(lock) {
                records[sourceKey] = PendingDetailReturn(initialPostId, lastPostId)
            }
        }
    }

    fun peek(sourceKey: String?): PendingDetailReturn? =
        if (sourceKey.isNullOrEmpty()) null else synchronized(lock) { records[sourceKey] }

    fun clear(sourceKey: String?) {
        if (!sourceKey.isNullOrEmpty()) synchronized(lock) { records.remove(sourceKey) }
    }
}

/** 滚动条上的一个节点：[index] 为条目下标，[label] 为空表示只画刻度不标注。 */
data class TimelineNode(val index: Int, val label: String)

private val FA_DATE_PATTERNS = listOf(
    "MMM d, yyyy h:mm a",
    "MMM d, yyyy",
    "MMM dd, yyyy h:mm a"
)

/** FA 日期串（如 "Oct 15, 2026 10:23 AM" / "Oct 14, 2026"）→ epoch ms；解析不出返回 null。 */
fun parseFaDate(raw: String): Long? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    for (pattern in FA_DATE_PATTERNS) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = true }.parse(s)
        }.getOrNull()
        if (parsed != null) return parsed.time
    }
    return null
}

/**
 * 构造时间线节点。过半条目有日期 → 按月分桶（取每月首条）；否则等距位置刻度。
 * 节点数上限 [maxNodes]，避免滚动条被刻度塞满。
 */
fun buildTimelineNodes(
    items: List<Submission>,
    maxNodes: Int = 12,
    indexOffset: Int = 0,
    indexMap: GalleryLayoutIndexMap? = null
): List<TimelineNode> {
    if (items.size < 2) return emptyList()
    fun toLazy(subIdx: Int): Int = indexMap?.submissionIndexToLazyIndex(subIdx) ?: (indexOffset + subIdx)
    val dates = items.map { parseFaDate(it.date) }
    val datedCount = dates.count { it != null }
    return if (datedCount * 2 >= items.size) {
        val monthKey = SimpleDateFormat("yyyy-MM", Locale.US)
        val monthLabel = SimpleDateFormat("MMM yyyy", Locale.US)
        val seen = LinkedHashMap<String, TimelineNode>()
        items.forEachIndexed { index, _ ->
            val time = dates[index] ?: return@forEachIndexed
            val key = monthKey.format(Date(time))
            if (!seen.containsKey(key)) {
                seen[key] = TimelineNode(toLazy(index), monthLabel.format(Date(time)))
            }
        }
        seen.values.take(maxNodes).toList()
    } else {
        val step = (items.size / maxNodes).coerceAtLeast(1)
        (0 until items.size step step).take(maxNodes).map { TimelineNode(toLazy(it), "") }
    }
}

/**
 * 视口实时页码追踪副作用：连页模式下随用户上下滚动实时回写当前视口所在页码，
 * 供悬浮页码窗（GalleryPaginationOverlay）即时刷新。
 */
@Composable
fun VisiblePageTrackerEffect(
    handle: GalleryScrollHandle,
    indexMap: GalleryLayoutIndexMap,
    active: Boolean = true,
    onVisiblePageChanged: (Int) -> Unit
) {
    val latestMap by rememberUpdatedState(indexMap)
    val latestCallback by rememberUpdatedState(onVisiblePageChanged)

    LaunchedEffect(active, handle, indexMap.hasDividers, indexMap.totalFeedEntries) {
        if (!active || !latestMap.hasDividers || latestMap.totalFeedEntries == 0) return@LaunchedEffect
        snapshotFlow { handle.visibleItemIndices() }
            .distinctUntilChanged()
            .collect { visibleIndices ->
                val page = latestMap.resolveVisiblePage(visibleIndices)
                if (page != null) {
                    latestCallback(page)
                }
            }
    }
}

/**
 * 视口优先的统计调度副作用（Module 2）：
 * 仅在列表处于活跃屏幕（[active] = true）且用户**停滚稳态** 150ms 后，
 * 按视觉顺序取当前可视条目（+ 至多 4 条紧邻卡片，总批 ≤ 24）静默回填统计；
 * 一旦开始滑动、切走 tab 或跳往详情页（组合 dispose），立即 cancel 排队协程。
 */
@Composable
fun ViewportStatsWarmEffect(
    submissions: List<Submission>,
    handle: GalleryScrollHandle,
    indexOffset: Int = 0,
    indexMap: GalleryLayoutIndexMap? = null,
    active: Boolean = true,
    onWarmVisibleIds: suspend (List<String>) -> Unit
) {
    val latestSubmissions by rememberUpdatedState(submissions)
    val latestCallback by rememberUpdatedState(onWarmVisibleIds)
    val latestIndexOffset by rememberUpdatedState(indexOffset)
    val latestIndexMap by rememberUpdatedState(indexMap)
    val listHeadId = submissions.firstOrNull()?.id.orEmpty()
    val listSize = submissions.size

    LaunchedEffect(active, handle, listHeadId, listSize) {
        if (!active || listSize == 0) return@LaunchedEffect
        var warmJob: Job? = null
        snapshotFlow {
            handle.isScrollInProgress to handle.visibleItemIndices()
        }.distinctUntilChanged().collectLatest { (scrolling, visibleIndices) ->
            warmJob?.cancel()
            warmJob = null
            if (scrolling || visibleIndices.isEmpty()) return@collectLatest
            val list = latestSubmissions
            if (list.isEmpty()) return@collectLatest
            warmJob = launch {
                delay(150L)
                val offset = latestIndexOffset
                val map = latestIndexMap
                val sortedVisible = visibleIndices.sorted()
                val visibleSubIndices = sortedVisible.mapNotNull { lazyIdx ->
                    val subIdx = map?.lazyIndexToSubmissionIndex(lazyIdx) ?: (lazyIdx - offset)
                    subIdx.takeIf { it in list.indices }
                }
                val lastSubIdx = visibleSubIndices.maxOrNull() ?: 0
                val targetIds = buildList {
                    for (subIdx in visibleSubIndices) {
                        add(list[subIdx].id)
                    }
                    // 紧邻可视末尾 4 条预读，顺滑滚动时更快点亮
                    for (extra in 1..4) {
                        val subIdx = lastSubIdx + extra
                        if (subIdx in list.indices) add(list[subIdx].id)
                    }
                }.distinct().take(24)
                if (targetIds.isNotEmpty()) {
                    latestCallback(targetIds)
                }
            }
        }
    }
}

/**
 * 自动衔接下一页副作用：开启后当用户滚到列表底部附近（距末尾 ≤ [threshold] 项）时，
 * 自动触发 [onAppendNextPage] 将下一页无缝追加到当前列表，不重置滚动位置。
 * 每页最多触发一次；遇到加载错误时暂停自动触发，待用户点重试或重开开关后恢复。
 */
@Composable
fun AutoAppendNextPageEffect(
    enabled: Boolean,
    active: Boolean,
    state: GalleryPaginationState,
    handle: GalleryScrollHandle,
    itemCount: Int,
    indexOffset: Int = 0,
    indexMap: GalleryLayoutIndexMap? = null,
    threshold: Int = 6,
    onAppendNextPage: () -> Unit,
    onPrependPrevPage: (() -> Unit)? = null
) {
    val latestOnAppend by rememberUpdatedState(onAppendNextPage)
    val latestOnPrepend by rememberUpdatedState(onPrependPrevPage)
    val latestItemCount by rememberUpdatedState(itemCount)
    val latestOffset by rememberUpdatedState(indexOffset)
    val latestIndexMap by rememberUpdatedState(indexMap)
    var lastTriggeredPage by remember(state.contextKey, state.replaceEpoch, enabled) {
        mutableIntStateOf(0)
    }
    var lastHandledScrollRequestId by remember(state.contextKey) {
        mutableIntStateOf(state.scrollToPageRequest?.requestId ?: 0)
    }
    var lastHandledPrependShiftId by remember(state.contextKey) {
        mutableIntStateOf(state.prependShift?.shiftId ?: 0)
    }
    var lastTriggeredPrependStartPage by remember(state.contextKey, state.replaceEpoch, enabled) {
        mutableIntStateOf(0)
    }

    // 1) 连页模式页码跳转/上翻/下翻后的精准滚动定位（等待 indexMap 与 Lazy 布局含目标页后执行一次）
    val scrollReq = state.scrollToPageRequest
    LaunchedEffect(active, scrollReq?.requestId, indexMap?.totalFeedEntries, itemCount) {
        if (!active || scrollReq == null || scrollReq.requestId == lastHandledScrollRequestId) return@LaunchedEffect
        val map = latestIndexMap
        val targetLazyIdx = map?.firstLazyIndexForPage(scrollReq.targetPage) ?: return@LaunchedEffect
        if (handle.totalCount <= targetLazyIdx) {
            snapshotFlow { handle.totalCount }.first { it > targetLazyIdx }
        }
        lastHandledScrollRequestId = scrollReq.requestId
        handle.scrollTo(targetLazyIdx, 0)
    }

    // 2) 连页模式向上补齐旧页后的视口锚点补偿（等待布局计入新增项后再平移，保持当前卡片不动）
    val prependShift = state.prependShift
    LaunchedEffect(active, prependShift?.shiftId, itemCount) {
        if (!active || prependShift == null || prependShift.shiftId == lastHandledPrependShiftId) return@LaunchedEffect
        if (prependShift.addedLazyEntries > 0) {
            val minTotal = prependShift.addedLazyEntries + latestOffset
            if (handle.totalCount < minTotal) {
                snapshotFlow { handle.totalCount }.first { it >= minTotal }
            }
            val nextIdx = (handle.firstVisibleIndex + prependShift.addedLazyEntries)
                .coerceIn(0, (handle.totalCount - 1).coerceAtLeast(0))
            handle.scrollTo(nextIdx, handle.firstVisibleOffset)
            lastHandledPrependShiftId = prependShift.shiftId
        }
    }

    // 3) 滚近列表底部自动无缝衔接下一页
    LaunchedEffect(
        enabled,
        active,
        state.contextKey,
        state.currentPage,
        state.hasNext,
        state.isPageLoading,
        state.isAppendingNextPage,
        state.isPrependingPrevPage,
        state.preloadError,
        state.replaceEpoch,
        itemCount
    ) {
        if (!enabled || !active || !state.hasNext || state.isPageLoading ||
            state.isAppendingNextPage || state.isPrependingPrevPage || state.preloadError != null || itemCount <= 0
        ) {
            return@LaunchedEffect
        }
        if (lastTriggeredPage == state.currentPage) return@LaunchedEffect
        snapshotFlow {
            val visible = handle.visibleItemIndices()
            visible to handle.totalCount
        }.distinctUntilChanged().collect { (visible, total) ->
            val count = latestItemCount
            if (count <= 0 || total <= 0 || visible.isEmpty()) return@collect
            val map = latestIndexMap
            val lastSubIdx = if (map != null) {
                visible.mapNotNull { map.lazyIndexToSubmissionIndex(it) }.maxOrNull() ?: -1
            } else {
                (visible.maxOrNull() ?: -1) - latestOffset
            }
            val triggerAt = (count - threshold.coerceAtLeast(1)).coerceAtLeast(0)
            if (lastSubIdx >= triggerAt && lastTriggeredPage != state.currentPage) {
                lastTriggeredPage = state.currentPage
                latestOnAppend()
            }
        }
    }

    // 4) 大跨度跳页后 loadedStartPage > 1 时，向上滑近顶部自动补齐上一页，不破坏连页体验
    val pendingPrependShift = state.prependShift != null && state.prependShift.shiftId != lastHandledPrependShiftId
    LaunchedEffect(
        enabled,
        active,
        state.contextKey,
        state.loadedStartPage,
        state.isPageLoading,
        state.isAppendingNextPage,
        state.isPrependingPrevPage,
        state.preloadError,
        state.replaceEpoch,
        pendingPrependShift,
        itemCount
    ) {
        if (!enabled || !active || state.loadedStartPage <= 1 || latestOnPrepend == null ||
            pendingPrependShift ||
            state.isPageLoading || state.isAppendingNextPage || state.isPrependingPrevPage ||
            state.preloadError != null || itemCount <= 0
        ) {
            return@LaunchedEffect
        }
        if (lastTriggeredPrependStartPage == state.loadedStartPage) return@LaunchedEffect
        snapshotFlow {
            handle.firstVisibleIndex to handle.totalCount
        }.distinctUntilChanged().collect { (firstIdx, total) ->
            if (total <= 0) return@collect
            if (firstIdx <= latestOffset + 2 && lastTriggeredPrependStartPage != state.loadedStartPage) {
                lastTriggeredPrependStartPage = state.loadedStartPage
                latestOnPrepend?.invoke()
            }
        }
    }
}

/**
 * 右侧丝滑快速拖动滚动条：
 * - 普通滚动时仅在 Canvas 绘制期读取 [GalleryScrollHandle.scrollProgress]，零重组零掉帧；
 * - 拖动/点按通过单条 `MutableStateFlow + collectLatest` 管道平滑按比例定位（含项内像素微调），
 *   绝不因连续分页追加而中断手势或堆叠协程；
 * - 拖动时滑块弹性放大，浮窗日期标签紧跟手指位置并跨月轻震动。
 */
@Composable
fun GalleryTimelineScrubber(
    handle: GalleryScrollHandle,
    nodes: List<TimelineNode>,
    modifier: Modifier = Modifier
) {
    val hasScrollableItems by remember(handle) {
        androidx.compose.runtime.derivedStateOf { handle.totalCount > 1 }
    }
    if (!hasScrollableItems) return

    val thumbColor = MaterialTheme.colorScheme.primary
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val latestNodes by rememberUpdatedState(nodes)
    val latestHandle by rememberUpdatedState(handle)
    val dragFlow = remember { kotlinx.coroutines.flow.MutableStateFlow<Float?>(null) }

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableIntStateOf(1) }
    var lastHapticLabel by remember { mutableStateOf<String?>(null) }

    // Single latest-only scroll consumer: guarantees zero coroutine pile-up and smooth fractional scrubbing
    LaunchedEffect(handle) {
        dragFlow.collectLatest { target ->
            if (target != null) {
                latestHandle.scrollToFraction(target)
            }
        }
    }

    val thumbExpand by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.58f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "scrubberThumbExpand"
    )

    fun resolveLabel(frac: Float): String? {
        val total = latestHandle.totalCount
        if (total <= 1) return null
        val approxIdx = (frac * (total - 1)).toInt()
        return latestNodes.filter { it.label.isNotEmpty() }
            .minByOrNull { kotlin.math.abs(it.index - approxIdx) }
            ?.label
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(28.dp)
            .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1) }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxHeight()
                .width(28.dp)
                .align(Alignment.CenterEnd)
                .pointerInput(handle) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            val f = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            dragFraction = f
                            lastHapticLabel = resolveLabel(f)
                            dragFlow.value = f
                        },
                        onDragEnd = {
                            dragging = false
                            dragFlow.value = null
                            lastHapticLabel = null
                        },
                        onDragCancel = {
                            dragging = false
                            dragFlow.value = null
                            lastHapticLabel = null
                        }
                    ) { change, _ ->
                        change.consume()
                        val f = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        dragFraction = f
                        dragFlow.value = f
                        val label = resolveLabel(f)
                        if (label != null && label != lastHapticLabel) {
                            lastHapticLabel = label
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
                .pointerInput(handle) {
                    detectTapGestures { offset ->
                        val f = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        dragFraction = f
                        dragFlow.value = f
                    }
                }
        ) {
            val h = size.height
            val w = size.width
            val total = latestHandle.totalCount.coerceAtLeast(2)
            // Read scrollProgress() strictly inside Draw scope -> zero recompositions during normal scrolling!
            val progress = if (dragging) dragFraction else latestHandle.scrollProgress()
            val trackWidth = (3.dp + 1.5.dp * thumbExpand).toPx()
            val trackX = w - 4.dp.toPx()

            drawRoundRect(
                color = Color.White.copy(alpha = 0.14f + 0.12f * thumbExpand),
                topLeft = Offset(trackX - trackWidth / 2f, 0f),
                size = Size(trackWidth, h),
                cornerRadius = CornerRadius(trackWidth / 2f)
            )
            latestNodes.forEach { node ->
                val y = ((node.index.toFloat() / (total - 1).coerceAtLeast(1)).coerceIn(0f, 1f)) * h
                drawLine(
                    color = Color.White.copy(alpha = 0.34f + 0.24f * thumbExpand),
                    start = Offset(trackX - (7.dp + 3.dp * thumbExpand).toPx(), y),
                    end = Offset(trackX + 2.dp.toPx(), y),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
            val thumbW = (6.dp + 5.dp * thumbExpand).toPx()
            val thumbH = (34.dp + 14.dp * thumbExpand).toPx()
            val thumbY = (progress * (h - thumbH)).coerceIn(0f, (h - thumbH).coerceAtLeast(0f))
            drawRoundRect(
                color = thumbColor.copy(alpha = 0.86f + 0.14f * thumbExpand),
                topLeft = Offset(trackX - thumbW / 2f, thumbY),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f)
            )
        }

        if (dragging) {
            val label = resolveLabel(dragFraction)
            if (label != null) {
                val bubbleY = ((dragFraction * (trackHeightPx - 88)).toInt()).coerceIn(8, (trackHeightPx - 64).coerceAtLeast(8))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(0, bubbleY) }
                        .padding(end = 30.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * 画廊滚动条 + 上次浏览位置记忆的一体化接线：
 * 支持任意页码（不再局限于第 1 页），记住 `(index, offsetPx, anchorId)`，
 * 详情页返回时优先无感保留原视口或对齐用户滑动过的末条，主动刷新/新搜由 [resetEpoch] 归零。
 */
@Composable
fun GalleryScrollMemory(
    galleryKey: String,
    handle: GalleryScrollHandle,
    nodes: List<TimelineNode>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    page: Int = 1,
    submissions: List<Submission> = emptyList(),
    indexOffset: Int = 0,
    indexMap: GalleryLayoutIndexMap? = null,
    resetEpoch: Int = 0,
    detailSourceKey: String? = null,
    content: @Composable () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember { com.furay.app.data.repository.FurRepository.getInstance(context) }
    val rememberPosition by repository.rememberTimelinePositionState.collectAsState()
    val savedPositions by repository.scrollPositionsState.collectAsState()
    val positionsLoaded by repository.scrollPositionsLoaded.collectAsState()
    val scope = rememberCoroutineScope()
    val active = enabled && rememberPosition
    val effectiveKey = if (page <= 1) galleryKey else "${galleryKey}_p$page"

    Box(modifier = modifier) {
        content()
        if (active && nodes.isNotEmpty()) {
            GalleryTimelineScrubber(
                handle = handle,
                nodes = nodes,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }

    val latestSubmissions by rememberUpdatedState(submissions)
    val latestIndexMap by rememberUpdatedState(indexMap)
    fun currentAnchor(): GalleryScrollAnchor {
        val idx = handle.firstVisibleIndex.coerceAtLeast(0)
        val offset = handle.firstVisibleOffset.coerceAtLeast(0)
        val subIdx = latestIndexMap?.lazyIndexToSubmissionIndex(idx) ?: (idx - indexOffset)
        val subId = latestSubmissions.getOrNull(subIdx)?.id
        return GalleryScrollAnchor(index = idx, offsetPx = offset, anchorId = subId)
    }

    var lastHandledResetEpoch by rememberSaveable(effectiveKey) { mutableIntStateOf(resetEpoch) }
    var restored by remember(effectiveKey) { mutableStateOf(false) }

    // 显式重置（下拉刷新 / 新搜索 / 筛选变更）才归零，详情页返回绝不触发
    LaunchedEffect(resetEpoch) {
        if (resetEpoch != lastHandledResetEpoch) {
            lastHandledResetEpoch = resetEpoch
            SessionScrollMemory.clearKey(effectiveKey)
            DetailReturnSync.clear(detailSourceKey)
            if (handle.totalCount > 0) {
                handle.scrollTo(0, 0)
            }
            if (active) {
                repository.saveScrollAnchor(effectiveKey, GalleryScrollAnchor(0, 0, null))
            }
            restored = true
        }
    }

    LaunchedEffect(effectiveKey, active, positionsLoaded, handle.totalCount, detailSourceKey) {
        if (!active || restored) return@LaunchedEffect
        if (!positionsLoaded || handle.totalCount <= indexOffset) return@LaunchedEffect

        // 1) 若刚从详情页滑页切到过别的条目，先检查是否需要对准用户最后停留在详情页的那一张
        val pendingReturn = DetailReturnSync.peek(detailSourceKey)
        if (pendingReturn != null && pendingReturn.lastPostId != pendingReturn.initialPostId) {
            val targetSubPos = latestSubmissions.indexOfFirst { it.id == pendingReturn.lastPostId }
            if (targetSubPos >= 0) {
                val mappedLazy = latestIndexMap?.submissionIndexToLazyIndex(targetSubPos)
                    ?: (targetSubPos + indexOffset)
                val targetLazyIdx = mappedLazy.coerceIn(0, (handle.totalCount - 1).coerceAtLeast(0))
                if (targetLazyIdx !in handle.visibleItemIndices()) {
                    handle.scrollTo(targetLazyIdx, 0)
                }
            }
            DetailReturnSync.clear(detailSourceKey)
            val anchor = currentAnchor()
            SessionScrollMemory.put(effectiveKey, anchor)
            restored = true
            return@LaunchedEffect
        }
        DetailReturnSync.clear(detailSourceKey)

        // 2) Lazy 状态已在 NavBackStackEntry 里完整保留（未回到 0）：原封不动，零跳动
        if (handle.firstVisibleIndex > 0 || handle.firstVisibleOffset > 0) {
            SessionScrollMemory.put(effectiveKey, currentAnchor())
            restored = true
            return@LaunchedEffect
        }

        // 3) 仅当 Lazy 状态从 0 开始重建时，按内存锚点 → DataStore 锚点精准还原
        val savedAnchor = SessionScrollMemory.get(effectiveKey)
            ?: GalleryScrollAnchor.decode(savedPositions[effectiveKey])
        if (savedAnchor != null && (savedAnchor.index > 0 || savedAnchor.offsetPx > 0 || savedAnchor.anchorId != null)) {
            val target = GalleryScrollAnchor.resolveTarget(
                anchor = savedAnchor,
                submissionIds = latestSubmissions.map { it.id },
                indexOffset = indexOffset,
                totalCount = handle.totalCount
            )
            if (target != null && (target.first > 0 || target.second > 0)) {
                handle.scrollTo(target.first, target.second)
            }
        }
        restored = true
    }

    // 停滚写回 + 组合离开时同步快照（防止快滑后立即点卡没赶上 debounce）
    @OptIn(FlowPreview::class)
    LaunchedEffect(effectiveKey, active, handle, restored) {
        if (!active || !restored) return@LaunchedEffect
        snapshotFlow {
            handle.isScrollInProgress to (handle.firstVisibleIndex to handle.firstVisibleOffset)
        }
            .distinctUntilChanged()
            .debounce(500)
            .collect { (scrolling, _) ->
                if (!scrolling) {
                    val anchor = currentAnchor()
                    SessionScrollMemory.put(effectiveKey, anchor)
                    repository.saveScrollAnchor(effectiveKey, anchor)
                }
            }
    }

    DisposableEffect(effectiveKey, active, handle) {
        onDispose {
            if (active && restored && handle.totalCount > indexOffset) {
                val anchor = currentAnchor()
                SessionScrollMemory.put(effectiveKey, anchor)
                scope.launch { repository.saveScrollAnchor(effectiveKey, anchor) }
            }
        }
    }
}

/** 兼容旧调用方的精简位置记忆函数（未迁移页继续可用）。 */
@OptIn(FlowPreview::class)
@Composable
fun RememberGalleryScrollPosition(
    galleryKey: String,
    handle: GalleryScrollHandle,
    savedIndex: Int?,
    enabled: Boolean,
    onSave: (Int) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val positionsLoaded by remember {
        com.furay.app.data.repository.FurRepository.getInstance(context).scrollPositionsLoaded
    }.collectAsState()
    var restored by remember(galleryKey) { mutableStateOf(false) }

    LaunchedEffect(galleryKey, enabled, positionsLoaded, savedIndex, handle.totalCount) {
        if (!enabled || restored || !positionsLoaded) return@LaunchedEffect
        if (handle.totalCount <= 0) return@LaunchedEffect
        if (handle.firstVisibleIndex > 0 || handle.firstVisibleOffset > 0) {
            restored = true
            return@LaunchedEffect
        }
        val mem = SessionScrollMemory.get(galleryKey)
        val target = mem?.index ?: savedIndex ?: 0
        val offset = mem?.offsetPx ?: 0
        if (target > 0 || offset > 0) {
            handle.scrollTo(target.coerceAtMost(handle.totalCount - 1), offset)
        }
        restored = true
    }

    LaunchedEffect(galleryKey, enabled, handle, restored) {
        if (!enabled || !restored) return@LaunchedEffect
        snapshotFlow { handle.firstVisibleIndex }
            .distinctUntilChanged()
            .debounce(600)
            .collect { idx ->
                SessionScrollMemory.put(galleryKey, GalleryScrollAnchor(idx, handle.firstVisibleOffset))
                onSave(idx)
            }
    }
}
