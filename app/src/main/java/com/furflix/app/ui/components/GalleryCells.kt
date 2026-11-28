package com.furflix.app.ui.components

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor

/**
 * 网格列数偏好（FurRepository.gridColumnsFlow：0 = 自适应，2..5 = 固定列数）
 * 到 LazyGrid 单元格策略的统一换算；列表视图恒为单列。
 *
 * 三个换算函数都是 @Composable：自适应档要读屏宽，而它们只在
 * LazyVerticalGrid/StaggeredGrid 的 columns 参数处被调用（必在组合期）。
 */
const val GALLERY_ADAPTIVE_COLUMNS = 0
val GALLERY_ADAPTIVE_MIN_WIDTH = 160.dp

/**
 * 自适应档的"最小卡片宽"按屏宽分档：大屏上单纯按 160dp 自适应会切出七八列
 * 邮票大小的卡片，排版层级随之塌掉。
 *
 * 上限刻意压在 200dp：FA CDN 的缩略图最高只有 600px 档，卡片按自身物理像素
 * 宽度协商档位——200dp 在 3x 密度屏上正好 600px，再宽就只能把小图放大，
 * "响应式"反而换来更糊的卡片。改这个常量前先确认 CDN 档位表
 * （[com.furflix.app.data.remote.DynamicThumbnail.TIERS]）是否跟着放宽了。
 */
@Composable
fun adaptiveGalleryMinWidth(): Dp {
    val widthDp = LocalConfiguration.current.screenWidthDp
    return when {
        widthDp >= 840 -> 200.dp
        widthDp >= 600 -> 180.dp
        else -> GALLERY_ADAPTIVE_MIN_WIDTH
    }
}

@Composable
fun galleryGridCells(columnsPref: Int, isList: Boolean): GridCells =
    if (isList) {
        GridCells.Fixed(1)
    } else {
        galleryGridCells(columnsPref)
    }

@Composable
fun galleryGridCells(columnsPref: Int): GridCells =
    if (columnsPref <= GALLERY_ADAPTIVE_COLUMNS) {
        GridCells.Adaptive(adaptiveGalleryMinWidth())
    } else {
        GridCells.Fixed(columnsPref.coerceIn(2, 5))
    }

/** 由列表外层提供当前列宽估计值（px），消除每张 SubmissionCard 内部的 BoxWithConstraints 子组合开销。 */
val LocalEstimatedCardWidthPx = compositionLocalOf { 0f }

/**
 * 网格/瀑布流卡片物理像素宽度的确定性估算：
 * 预热器与 [SubmissionCard] 共用同一套换算，缓存键 100% 对齐，滚动期间零 SubcomposeLayout 重测。
 */
@Composable
fun rememberEstimatedCardWidthPx(
    columnsPref: Int,
    isList: Boolean = false
): Float {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val density = LocalDensity.current
    val minWidthDp = adaptiveGalleryMinWidth()
    return remember(screenWidthDp, density.density, columnsPref, isList, minWidthDp) {
        val horizontalPaddingDp = if (isList) 24f else 12f
        val spacingDp = if (isList) 12f else 4f
        val availDp = (screenWidthDp - horizontalPaddingDp).coerceAtLeast(160f)
        val lanes = when {
            isList -> 1
            columnsPref <= GALLERY_ADAPTIVE_COLUMNS -> {
                floor((availDp + spacingDp) / (minWidthDp.value + spacingDp)).toInt().coerceAtLeast(1)
            }
            else -> columnsPref.coerceIn(2, 5)
        }
        val cardWidthDp = ((availDp - spacingDp * (lanes - 1)) / lanes).coerceAtLeast(80f)
        with(density) { cardWidthDp.dp.toPx() }
    }
}

@Composable
fun masonryGridCells(columnsPref: Int): StaggeredGridCells =
    if (columnsPref <= GALLERY_ADAPTIVE_COLUMNS) {
        StaggeredGridCells.Adaptive(adaptiveGalleryMinWidth())
    } else {
        StaggeredGridCells.Fixed(columnsPref.coerceIn(2, 5))
    }
