package com.furflix.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 画廊列表首屏骨架屏（三视图变体）：加载占位与真实网格同构（同列数策略、
 * 同间距、同比例区间），避免加载完成后整页跳动；脉动为单一整块缓入缓出，
 * 不做逐块 shimmer 扫光（长列表里成片扫光既噪又费帧）。
 * 布局参数与 GalleryCells 同源，由调用方按当前视图传入。
 */
/** 占位图块宽高比池（模拟真实作品版式的多样性，瀑布流尤其需要）；网格内联骨架复用同一池 */
val SKELETON_RATIOS = listOf(0.72f, 1.25f, 0.95f, 0.6f, 1.1f, 0.8f, 1.35f, 0.9f, 0.75f, 1.05f)

private object SkeletonDefaults {
    val ratios = SKELETON_RATIOS
}

@Composable
fun SkeletonBlock(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        // 0.05→0.11 在近黑卡片底上几乎看不出脉动（实测视觉上像静态灰块），
        // 抬到 0.08→0.17 才既能读出"正在加载"，又不至于抢注意力
        initialValue = 0.08f,
        targetValue = 0.17f,
        animationSpec = infiniteRepeatable(
            tween(780, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    val baseColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind { drawRect(baseColor.copy(alpha = alpha)) }
    )
}

/** 单张骨架卡：图块（按给定比例占位）+ 可选标题/署名行 */
@Composable
fun SkeletonCard(
    ratio: Float,
    modifier: Modifier = Modifier,
    showText: Boolean = false
) {
    Column(modifier = modifier) {
        SkeletonBlock(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio),
            shape = RoundedCornerShape(8.dp)
        )
        if (showText) {
            Spacer(modifier = Modifier.height(6.dp))
            SkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(10.dp),
                shape = RoundedCornerShape(3.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            SkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .height(9.dp),
                shape = RoundedCornerShape(3.dp)
            )
        }
    }
}

/** 单条骨架文本行：宽度比例 + 行高，供详情页等非卡片版式的首屏骨架复用 */
@Composable
fun SkeletonLine(
    widthFraction: Float,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    SkeletonBlock(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(height),
        shape = RoundedCornerShape(3.dp)
    )
}

@Composable
private fun combinePadding(base: PaddingValues, extra: PaddingValues): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        start = base.calculateStartPadding(layoutDirection) + extra.calculateStartPadding(layoutDirection),
        top = base.calculateTopPadding() + extra.calculateTopPadding(),
        end = base.calculateEndPadding(layoutDirection) + extra.calculateEndPadding(layoutDirection),
        bottom = base.calculateBottomPadding() + extra.calculateBottomPadding()
    )
}

/** 紧凑/大图网格骨架：与 LazyVerticalGrid 同列数、同间距、等高比例 */
@Composable
fun SkeletonGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    itemCount: Int = 12,
    showTitle: Boolean = false,
    itemRatio: Float = 1f,
    extraPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyVerticalGrid(
        columns = columns,
        modifier = modifier.fillMaxSize(),
        contentPadding = combinePadding(PaddingValues(6.dp), extraPadding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        userScrollEnabled = false
    ) {
        items((0 until itemCount).toList()) {
            SkeletonCard(
                ratio = itemRatio,
                showText = showTitle
            )
        }
    }
}

/** 瀑布流骨架：与 LazyVerticalStaggeredGrid 同列数、同间距，逐块变比例 */
@Composable
fun SkeletonMasonry(
    columns: androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells,
    modifier: Modifier = Modifier,
    itemCount: Int = 10,
    extraPadding: PaddingValues = PaddingValues(0.dp)
) {
    LazyVerticalStaggeredGrid(
        columns = columns,
        modifier = modifier.fillMaxSize(),
        contentPadding = combinePadding(PaddingValues(6.dp), extraPadding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
        userScrollEnabled = false
    ) {
        staggeredItems((0 until itemCount).toList()) { index ->
            SkeletonCard(
                ratio = SkeletonDefaults.ratios[index % SkeletonDefaults.ratios.size]
            )
        }
        item(span = StaggeredGridItemSpan.FullLine) { Spacer(modifier = Modifier.height(1.dp)) }
    }
}

/** 单列列表骨架：4:3 图块 + 标题/署名行，与列表卡同构 */
@Composable
fun SkeletonList(
    modifier: Modifier = Modifier,
    itemCount: Int = 4,
    extraPadding: PaddingValues = PaddingValues(0.dp)
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(combinePadding(PaddingValues(12.dp), extraPadding)),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(itemCount) {
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                SkeletonCard(
                    ratio = 4f / 3f,
                    modifier = Modifier.weight(1f),
                    showText = true
                )
            }
        }
    }
}

/** 画廊三视图的骨架分派（浏览/最新等跟随全局 viewMode 的列表用） */
@Composable
fun GallerySkeletonPlaceholder(
    viewMode: com.furflix.app.data.model.GalleryViewMode,
    gridColumnsPref: Int,
    modifier: Modifier = Modifier,
    extraPadding: PaddingValues = PaddingValues(0.dp)
) {
    when (viewMode) {
        com.furflix.app.data.model.GalleryViewMode.MASONRY ->
            SkeletonMasonry(masonryGridCells(gridColumnsPref), modifier, extraPadding = extraPadding)
        com.furflix.app.data.model.GalleryViewMode.LIST ->
            SkeletonList(modifier, extraPadding = extraPadding)
        else ->
            SkeletonGrid(galleryGridCells(gridColumnsPref, isList = false), modifier, extraPadding = extraPadding)
    }
}

/** 搜索结果四视图的骨架分派（首页搜索 tab 与标签搜索页共用） */
@Composable
fun SearchSkeletonPlaceholder(
    view: com.furflix.app.data.model.SearchResultView,
    gridColumnsPref: Int,
    modifier: Modifier = Modifier,
    extraPadding: PaddingValues = PaddingValues(0.dp)
) {
    when (view) {
        com.furflix.app.data.model.SearchResultView.MASONRY ->
            SkeletonMasonry(masonryGridCells(gridColumnsPref), modifier, extraPadding = extraPadding)
        com.furflix.app.data.model.SearchResultView.LIST ->
            SkeletonList(modifier, extraPadding = extraPadding)
        com.furflix.app.data.model.SearchResultView.LARGE ->
            SkeletonGrid(
                GridCells.Fixed(2),
                modifier,
                showTitle = true,
                itemRatio = 4f / 3f,
                extraPadding = extraPadding
            )
        else ->
            SkeletonGrid(galleryGridCells(0), modifier, extraPadding = extraPadding)
    }
}
