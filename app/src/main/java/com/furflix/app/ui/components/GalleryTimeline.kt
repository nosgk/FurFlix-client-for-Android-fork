package com.furflix.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.GalleryLayoutIndexMap
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.data.model.GalleryScrollAnchor
import com.furflix.app.data.model.Submission
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 画廊快速拖动滚动条（时间线）+ 最后浏览位置记忆 + 视口优先统计调度（Module 2 & 3）。
 */

/** 懒列表滚动句柄：三种 Lazy 状态没有公共父类型，用适配器统一。 */
interface GalleryScrollHandle {
    val firstVisibleIndex: Int
    val firstVisibleOffset: Int
    val totalCount: Int
    val isScrollInProgress: Boolean
    fun visibleItemIndices(): List<Int>
    suspend fun scrollTo(index: Int, offset: Int = 0)
}

fun lazyListHandle(state: LazyListState): GalleryScrollHandle = object : GalleryScrollHandle {
    override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
    override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
    override val totalCount: Int get() = state.layoutInfo.totalItemsCount
    override val isScrollInProgress: Boolean get() = state.isScrollInProgress
    override fun visibleItemIndices(): List<Int> =
        state.layoutInfo.visibleItemsInfo.map { it.index }

    override suspend fun scrollTo(index: Int, offset: Int) {
        val max = (totalCount - 1).coerceAtLeast(0)
        state.scrollToItem(index.coerceIn(0, max), offset.coerceAtLeast(0))
    }
}

fun lazyGridHandle(state: LazyGridState): GalleryScrollHandle = object : GalleryScrollHandle {
    override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
    override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
    override val totalCount: Int get() = state.layoutInfo.totalItemsCount
    override val isScrollInProgress: Boolean get() = state.isScrollInProgress
    override fun visibleItemIndices(): List<Int> =
        state.layoutInfo.visibleItemsInfo.map { it.index }

    override suspend fun scrollTo(index: Int, offset: Int) {
        val max = (totalCount - 1).coerceAtLeast(0)
        state.scrollToItem(index.coerceIn(0, max), offset.coerceAtLeast(0))
    }
}

fun lazyStaggeredHandle(state: LazyStaggeredGridState): GalleryScrollHandle =
    object : GalleryScrollHandle {
        override val firstVisibleIndex: Int get() = state.firstVisibleItemIndex
        override val firstVisibleOffset: Int get() = state.firstVisibleItemScrollOffset
        override val totalCount: Int get() = state.layoutInfo.totalItemsCount
        override val isScrollInProgress: Boolean get() = state.isScrollInProgress
        override fun visibleItemIndices(): List<Int> =
            state.layoutInfo.visibleItemsInfo.map { it.index }

        override suspend fun scrollTo(index: Int, offset: Int) {
            val max = (totalCount - 1).coerceAtLeast(0)
            state.scrollToItem(index.coerceIn(0, max), offset.coerceAtLeast(0))
        }
    }

/**
 * 进程期滚动锚点内存库：
 * 即使路由重组或切换视图（Grid ↔ Masonry ↔ List）销毁了 Lazy*State，
 * 也能在 0ms 内把同一 (index, offsetPx, anchorId) 精确写回新列表；DataStore 承担冷启动持久化。
 */
object SessionScrollMemory {
    private val anchors = ConcurrentHashMap<String, GalleryScrollAnchor>()

    fun get(key: String): GalleryScrollAnchor? = anchors[key]

    fun put(key: String, anchor: GalleryScrollAnchor) {
        anchors[key] = anchor
    }

    fun clearKey(key: String) {
        anchors.remove(key)
    }

    fun clearPrefix(prefix: String) {
        anchors.keys.removeIf { it.startsWith(prefix) }
    }
}

/**
 * 详情页 ↔ 列表页返回位置同步：
 * 若用户在详情页内横向滑动切到了别的条目，返回列表时若该条目已滚出视口则顺势对齐到该条目；
 * 若仍在原点或条目已可见，则保留精确像素位置不动。
 */
object DetailReturnSync {
    data class PendingDetailReturn(val initialPostId: String, val lastPostId: String)

    private val records = ConcurrentHashMap<String, PendingDetailReturn>()

    fun record(sourceKey: String, initialPostId: String, lastPostId: String) {
        if (sourceKey.isNotEmpty() && lastPostId.isNotEmpty()) {
            records[sourceKey] = PendingDetailReturn(initialPostId, lastPostId)
        }
    }

    fun peek(sourceKey: String?): PendingDetailReturn? =
        if (sourceKey.isNullOrEmpty()) null else records[sourceKey]

    fun clear(sourceKey: String?) {
        if (!sourceKey.isNullOrEmpty()) records.remove(sourceKey)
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
    onAppendNextPage: () -> Unit
) {
    val latestOnAppend by rememberUpdatedState(onAppendNextPage)
    val latestItemCount by rememberUpdatedState(itemCount)
    val latestOffset by rememberUpdatedState(indexOffset)
    val latestIndexMap by rememberUpdatedState(indexMap)
    var lastTriggeredPage by remember(state.contextKey, state.replaceEpoch, enabled) {
        mutableIntStateOf(0)
    }

    LaunchedEffect(
        enabled,
        active,
        state.contextKey,
        state.currentPage,
        state.hasNext,
        state.isPageLoading,
        state.isAppendingNextPage,
        state.preloadError,
        state.replaceEpoch,
        itemCount
    ) {
        if (!enabled || !active || !state.hasNext || state.isPageLoading ||
            state.isAppendingNextPage || state.preloadError != null || itemCount <= 0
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
}

/**
 * 右侧快速拖动滚动条。拖动/点按按比例映射到条目下标并直接跳转；拖动时在右上角
 * 显示最近的节点标签（有日期时即月份）。
 */
@Composable
fun GalleryTimelineScrubber(
    handle: GalleryScrollHandle,
    nodes: List<TimelineNode>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val total = handle.totalCount
    if (total <= 1) return

    val thumbColor = MaterialTheme.colorScheme.primary
    var dragging by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    val currentIndex = if (dragIndex >= 0) dragIndex else handle.firstVisibleIndex
    val progress = (currentIndex.toFloat() / (total - 1).coerceAtLeast(1)).coerceIn(0f, 1f)

    Box(modifier = modifier.fillMaxHeight().width(20.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxHeight()
                .width(20.dp)
                .align(Alignment.CenterEnd)
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            val f = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            dragIndex = (f * (total - 1)).toInt()
                            scope.launch { handle.scrollTo(dragIndex, 0) }
                        },
                        onDragEnd = {
                            dragging = false
                            dragIndex = -1
                        },
                        onDragCancel = {
                            dragging = false
                            dragIndex = -1
                        }
                    ) { change, _ ->
                        change.consume()
                        val f = (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        dragIndex = (f * (total - 1)).toInt()
                        scope.launch { handle.scrollTo(dragIndex, 0) }
                    }
                }
                .pointerInput(total) {
                    detectTapGestures { offset ->
                        val f = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        scope.launch { handle.scrollTo((f * (total - 1)).toInt(), 0) }
                    }
                }
        ) {
            val h = size.height
            val w = size.width
            val trackX = w - 3.dp.toPx()
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(trackX - 2.dp.toPx(), 0f),
                size = Size(4.dp.toPx(), h),
                cornerRadius = CornerRadius(2.dp.toPx())
            )
            nodes.forEach { node ->
                val y = (node.index.toFloat() / (total - 1).coerceAtLeast(1)) * h
                drawLine(
                    color = Color.White.copy(alpha = 0.38f),
                    start = Offset(trackX - 9.dp.toPx(), y),
                    end = Offset(trackX + 2.dp.toPx(), y),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
            val thumbH = 28.dp.toPx()
            val thumbY = (progress * (h - thumbH)).coerceIn(0f, (h - thumbH).coerceAtLeast(0f))
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(trackX - 6.dp.toPx(), thumbY),
                size = Size(12.dp.toPx(), thumbH),
                cornerRadius = CornerRadius(6.dp.toPx())
            )
        }

        if (dragging) {
            val label = nodes
                .filter { it.label.isNotEmpty() }
                .minByOrNull { kotlin.math.abs(it.index - currentIndex) }
                ?.label
            if (label != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 22.dp, top = 8.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.Black,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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
    val repository = remember { com.furflix.app.data.repository.FurRepository.getInstance(context) }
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
        com.furflix.app.data.repository.FurRepository.getInstance(context).scrollPositionsLoaded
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
