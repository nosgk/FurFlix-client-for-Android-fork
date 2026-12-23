package com.furflix.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.local.ThumbnailWarmingSpec
import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.GalleryPaginationState
import com.furflix.app.ui.glass.LocalGlassBackdrop
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.backdrop.Backdrop
import com.furflix.app.ui.glass.liquidGlassPanel
import kotlin.math.floor
import kotlin.math.roundToInt

data class GalleryThumbContext(
    val contextKey: String,
    val page: Int
)

val LocalGalleryThumbContext = androidx.compose.runtime.compositionLocalOf<GalleryThumbContext?> { null }

/**
 * 根据当前屏宽、列数设置与视图模式，算出与 [SubmissionCard] 同口径的缩略图预热参数，
 * 确保后台预热的 URL 档位与真正在屏幕绘制时完全一致。
 */
@Composable
fun rememberThumbnailWarmingSpec(
    columnsPref: Int,
    compact: Boolean,
    useAspectRatio: Boolean,
    isList: Boolean = false
): ThumbnailWarmingSpec {
    val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = columnsPref, isList = isList)
    val quality = LocalThumbnailQuality.current
    val fidelity = thumbnailFidelity()

    return remember(cardWidthPx, compact, useAspectRatio, quality, fidelity) {
        ThumbnailWarmingSpec(
            cardWidthPx = cardWidthPx,
            thumbnailQuality = quality,
            thumbnailFidelity = fidelity,
            compact = compact,
            useAspectRatio = useAspectRatio
        )
    }
}

/**
 * 所有远端画廊右上角通用的分页状态与后台缩略图预加载浮窗：
 * - 自适应 Material 3 深浅色与全局强调色；
 * - 支持一键折叠/展开、当前页/总页数展示、去重已缓存缩略图计数与页码角标；
 * - 支持页码直跳（正整数边界校验，游标分页自动禁用并提示）；
 * - 支持调整预加载页数（1..20）并触发/取消后台静默缩略图预热，两个并列动作：
 *   预加载下 X 页（跨页预热）与预热本页（当前页整页预热，不换页）；错误非阻塞且可重试。
 */
@Composable
fun GalleryPaginationOverlay(
    state: GalleryPaginationState,
    preloadCount: Int,
    collapsed: Boolean,
    offsetDp: Pair<Float, Float> = -12f to 172f,
    onOffsetChange: (Float, Float) -> Unit = { _, _ -> },
    onToggleCollapse: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onPreloadCountChange: (Int) -> Unit,
    onPreloadClick: () -> Unit,
    onPreloadCurrentPage: () -> Unit,
    onRetryError: () -> Unit = {},
    onDismissError: () -> Unit,
    backdrop: Backdrop? = null,
    modifier: Modifier = Modifier
) {
    if (state.contextKey.isEmpty()) return

    val density = LocalDensity.current
    val colorScheme = MaterialTheme.colorScheme
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    // 高透明度磨砂观感：保证悬浮时仍可透视下方缩略图与控件
    val surfaceColor = if (glassEnabled) {
        androidx.compose.ui.graphics.Color.Transparent
    } else {
        colorScheme.surface.copy(alpha = if (collapsed) 0.54f else 0.62f)
    }
    val borderColor = colorScheme.outlineVariant.copy(alpha = 0.44f)
    val panelCorner = if (glassEnabled) glassStyle.scaledCorner(if (collapsed) 20.dp else 18.dp) else 14.dp
    val panelShape = remember(panelCorner) { RoundedCornerShape(panelCorner) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        var cardSize by remember { mutableStateOf(IntSize.Zero) }
        var dragging by remember { mutableStateOf(false) }

        val minX = -(maxW - cardSize.width.toFloat()).coerceAtLeast(0f)
        val maxX = 0f
        val minY = 0f
        val maxY = (maxH - cardSize.height.toFloat()).coerceAtLeast(0f)

        var posX by remember { mutableFloatStateOf(with(density) { offsetDp.first.dp.toPx() }) }
        var posY by remember { mutableFloatStateOf(with(density) { offsetDp.second.dp.toPx() }) }

        LaunchedEffect(offsetDp, maxW, maxH, cardSize) {
            if (!dragging) {
                posX = with(density) { offsetDp.first.dp.toPx() }.coerceIn(minX, maxX)
                posY = with(density) { offsetDp.second.dp.toPx() }.coerceIn(minY, maxY)
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .onSizeChanged { cardSize = it }
                .offset {
                    IntOffset(
                        posX.coerceIn(minX, maxX).roundToInt(),
                        posY.coerceIn(minY, maxY).roundToInt()
                    )
                }
                .pointerInput(minX, maxX, minY, maxY, density.density) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            val clampedX = posX.coerceIn(minX, maxX)
                            val clampedY = posY.coerceIn(minY, maxY)
                            posX = clampedX
                            posY = clampedY
                            onOffsetChange(clampedX / density.density, clampedY / density.density)
                        },
                        onDragCancel = { dragging = false }
                    ) { change, dragAmount ->
                        change.consume()
                        posX = (posX + dragAmount.x).coerceIn(minX, maxX)
                        posY = (posY + dragAmount.y).coerceIn(minY, maxY)
                    }
                }
                .then(
                    if (glassEnabled) {
                        Modifier.liquidGlassPanel(
                            backdrop = backdrop ?: LocalGlassBackdrop.current,
                            shape = { panelShape },
                            blurRadius = if (collapsed) 8.dp else 14.dp,
                            refractionHeight = if (collapsed) 10.dp else 14.dp,
                            refractionAmount = if (collapsed) 18.dp else 24.dp,
                            depthEffect = !collapsed,
                            shadowRadius = if (collapsed) 8.dp else 14.dp
                        )
                    } else {
                        Modifier
                    }
                ),
            shape = panelShape,
            color = surfaceColor,
            border = if (glassEnabled) null else BorderStroke(1.dp, borderColor),
            shadowElevation = if (glassEnabled) 0.dp else 2.dp,
            tonalElevation = 0.dp
        ) {
            Box(
                modifier = Modifier.animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            ) {
                AnimatedContent(
                    targetState = collapsed,
                    transitionSpec = {
                        (fadeIn(tween(180)) togetherWith fadeOut(tween(120)))
                            .using(SizeTransform(clip = false))
                    },
                    label = "galleryPagerCollapse"
                ) { isCollapsed ->
                    if (isCollapsed) {
                        CollapsedPagerPill(
                            state = state,
                            onClick = onToggleCollapse
                        )
                    } else {
                        ExpandedPagerCard(
                            state = state,
                            preloadCount = preloadCount,
                            onCollapse = onToggleCollapse,
                            onPrevPage = onPrevPage,
                            onNextPage = onNextPage,
                            onJumpToPage = onJumpToPage,
                            onPreloadCountChange = onPreloadCountChange,
                            onPreloadClick = onPreloadClick,
                            onPreloadCurrentPage = onPreloadCurrentPage,
                            onRetryError = onRetryError,
                            onDismissError = onDismissError
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsedPagerPill(
    state: GalleryPaginationState,
    onClick: () -> Unit
) {
    val label = stringResource(
        R.string.gallery_pager_collapsed_unknown,
        state.displayPage,
        state.cachedWorksCount
    )
    Row(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (state.isPreloading || state.isPreloadingCurrentPage || state.isPageLoading || state.isAppendingNextPage || state.isPrependingPrevPage) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 1.8.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.Default.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.gallery_pager_expand),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun ExpandedPagerCard(
    state: GalleryPaginationState,
    preloadCount: Int,
    onCollapse: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onPreloadCountChange: (Int) -> Unit,
    onPreloadClick: () -> Unit,
    onPreloadCurrentPage: () -> Unit,
    onRetryError: () -> Unit,
    onDismissError: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val displayPage = state.displayPage
    var jumpInput by rememberSaveable(state.contextKey, displayPage) {
        mutableStateOf(displayPage.toString())
    }

    val navBusy = state.isPageLoading || state.isAppendingNextPage || state.isPrependingPrevPage

    fun submitJump() {
        if (navBusy) return
        val parsed = jumpInput.trim().toIntOrNull()
        val clamped = GalleryPaginationLogic.clampJumpPage(parsed)
        jumpInput = clamped.toString()
        focusManager.clearFocus()
        keyboardController?.hide()
        onJumpToPage(clamped)
    }

    Column(
        modifier = Modifier
            .widthIn(min = 240.dp, max = 306.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 第 1 行：拖动手柄 + 位于第 X 页 + 一键折叠
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.DragIndicator,
                contentDescription = stringResource(R.string.gallery_pager_drag_handle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = stringResource(R.string.gallery_pager_position, displayPage),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (state.isPageLoading || state.isAppendingNextPage || state.isPrependingPrevPage) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(
                onClick = onCollapse,
                modifier = Modifier.size(22.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.gallery_pager_collapse),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // 第 2 行：已缓存 N 件作品 + 页码范围角标
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.gallery_pager_cached_count, state.cachedWorksCount),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            val pagesSummary = remember(state.cachedPageNumbers) {
                GalleryPaginationLogic.formatCachedPageRanges(state.cachedPageNumbers)
            }
            if (pagesSummary.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.gallery_pager_cached_pages, pagesSummary),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }

        // 第 3 行：上/下一页 + 页码跳转输入与按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PagerStepIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.gallery_pager_prev),
                enabled = (displayPage > 1) && !navBusy,
                onClick = onPrevPage
            )
            PagerStepIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.gallery_pager_next),
                enabled = (state.hasNext || displayPage < state.currentPage) && !navBusy,
                onClick = onNextPage
            )

            val fieldBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
            val fieldBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f)
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(fieldBg)
                    .border(1.dp, fieldBorder, RoundedCornerShape(7.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = jumpInput,
                    onValueChange = { raw ->
                        jumpInput = raw.filter { it.isDigit() }.take(6)
                    },
                    enabled = !navBusy,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submitJump() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter)
                            ) {
                                submitJump()
                                true
                            } else {
                                false
                            }
                        },
                    decorationBox = { inner ->
                        if (jumpInput.isEmpty()) {
                            Text(
                                text = stringResource(R.string.gallery_pager_jump_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        inner()
                    }
                )
            }

            FilledTonalButton(
                onClick = { submitJump() },
                enabled = !navBusy,
                shape = RoundedCornerShape(7.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
            ) {
                Text(
                    text = stringResource(R.string.gallery_pager_jump_go),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        if (state.isJumping && state.jumpTotalSteps > 0) {
            Text(
                text = stringResource(
                    R.string.gallery_pager_jumping,
                    state.jumpCurrentStep,
                    state.jumpTotalSteps
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 第 4 行：可调预加载页数 X (1..20) + 「预加载下 X 页」|「预热本页」
        // 两个预加载动作分段并列（竖线分隔）：任一进行中时另一侧禁用，进行中的
        // 那一侧原位显示进度并兼作取消，避免两条预热链路同时抢占带宽。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 2.dp)
            ) {
                IconButton(
                    onClick = {
                        onPreloadCountChange(
                            GalleryPaginationLogic.clampPreloadPageCount(preloadCount - 1)
                        )
                    },
                    enabled = !state.isPreloading && preloadCount > GalleryPaginationLogic.MIN_PRELOAD_PAGES,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = stringResource(R.string.gallery_pager_decrease_pages),
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = preloadCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = 18.dp)
                )
                IconButton(
                    onClick = {
                        onPreloadCountChange(
                            GalleryPaginationLogic.clampPreloadPageCount(preloadCount + 1)
                        )
                    },
                    enabled = !state.isPreloading && preloadCount < GalleryPaginationLogic.MAX_PRELOAD_PAGES,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.gallery_pager_increase_pages),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            val nextEnabled = state.isPreloading || (
                !state.isPreloadingCurrentPage &&
                    !state.reachedEndByPreload &&
                    !state.isPageLoading
                )
            Button(
                onClick = onPreloadClick,
                enabled = nextEnabled,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = if (state.isPreloading) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
            ) {
                if (state.isPreloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(5.dp))
                }
                val buttonText = when {
                    state.isPreloading -> stringResource(
                        R.string.gallery_pager_preload_running,
                        state.preloadCompletedPages,
                        state.preloadTotalPages.coerceAtLeast(1)
                    )
                    state.reachedEndByPreload -> stringResource(R.string.gallery_pager_preload_end)
                    else -> stringResource(R.string.gallery_pager_preload_action, preloadCount)
                }
                Text(
                    text = buttonText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalDivider(
                modifier = Modifier.height(20.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f)
            )

            // 本页预热：补齐全页尚未进缓存的缩略图（不换页、不额外抓页）
            FilledTonalButton(
                onClick = onPreloadCurrentPage,
                enabled = state.isPreloadingCurrentPage || (!state.isPreloading && !state.isPageLoading),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)
            ) {
                if (state.isPreloadingCurrentPage) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.8.dp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = if (state.isPreloadingCurrentPage) {
                        stringResource(R.string.gallery_pager_preload_current_running)
                    } else {
                        stringResource(R.string.gallery_pager_preload_current_action)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        // 第 5 行：非阻塞错误/跳过提示（保留已完成进度，支持直接重试与关闭）
        state.preloadError?.let { err ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 7.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRetryError,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    IconButton(
                        onClick = onDismissError,
                        modifier = Modifier.size(18.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PagerStepIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.7f else 0.28f),
        modifier = Modifier.size(28.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/**
 * 画廊底部的原生网页对齐翻页条：上一页 · 第 X / Y 页 · 下一页。
 */
@Composable
fun GalleryPageFooter(
    state: GalleryPaginationState,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
    autoAppendEnabled: Boolean = false,
    onRetryAppend: (() -> Unit)? = null
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = androidx.compose.ui.platform.LocalView.current
    if (autoAppendEnabled) {
        val hasRange = state.loadedStartPage < state.currentPage
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                state.isAppendingNextPage || state.isPageLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.gallery_auto_append_loading, state.currentPage + 1),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (glassEnabled) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.preloadError != null && state.hasNext -> {
                    Text(
                        text = state.preloadError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.TextButton(
                        onClick = { (onRetryAppend ?: onNextPage)() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                !state.hasNext -> {
                    val endText = if (hasRange) {
                        stringResource(R.string.gallery_auto_append_end_range, state.loadedStartPage, state.currentPage)
                    } else {
                        stringResource(R.string.gallery_auto_append_end, state.currentPage)
                    }
                    Text(
                        text = endText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (glassEnabled) Color.White.copy(alpha = 0.52f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
                else -> {
                    val statusText = if (hasRange) {
                        stringResource(R.string.gallery_auto_append_page_range, state.loadedStartPage, state.currentPage)
                    } else {
                        stringResource(R.string.gallery_pager_page_badge_unknown, state.currentPage)
                    }
                    Box(
                        modifier = (if (glassEnabled) {
                            Modifier.liquidGlassChip()
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        }).clickable { (onRetryAppend ?: onNextPage)() }
                    ) {
                        Text(
                            text = "$statusText · ${stringResource(R.string.gallery_auto_append_load_more)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (glassEnabled) Color.White.copy(alpha = 0.90f) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        return
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (glassEnabled) {
            val prevEnabled = state.hasPrev && !state.isPageLoading
            val prevInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .liquidPressFeedback(prevInteraction, pressedScale = 0.95f)
                    .liquidGlassChip()
                    .clickable(
                        interactionSource = prevInteraction,
                        indication = null,
                        enabled = prevEnabled,
                        onClick = {
                            performGlassClick(view)
                            onPrevPage()
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = if (prevEnabled) 0.92f else 0.35f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = stringResource(R.string.gallery_pager_prev),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = if (prevEnabled) 0.92f else 0.35f)
                    )
                }
            }
        } else {
            OutlinedButton(
                onClick = onPrevPage,
                enabled = state.hasPrev && !state.isPageLoading,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = stringResource(R.string.gallery_pager_prev),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (state.isPageLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            val badgeText = if (state.loadedStartPage < state.currentPage) {
                stringResource(R.string.gallery_auto_append_page_range, state.loadedStartPage, state.currentPage)
            } else {
                stringResource(R.string.gallery_pager_page_badge_unknown, state.currentPage)
            }
            Box(
                modifier = if (glassEnabled) {
                    Modifier.liquidGlassChip()
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                }
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (glassEnabled) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        if (glassEnabled) {
            val nextEnabled = state.hasNext && !state.isPageLoading
            val nextInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .liquidPressFeedback(nextInteraction, pressedScale = 0.95f)
                    .liquidGlassChip(selected = nextEnabled)
                    .clickable(
                        interactionSource = nextInteraction,
                        indication = null,
                        enabled = nextEnabled,
                        onClick = {
                            performGlassClick(view)
                            onNextPage()
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.gallery_pager_next),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = if (nextEnabled) 0.96f else 0.35f)
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = if (nextEnabled) 0.96f else 0.35f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        } else {
            FilledTonalButton(
                onClick = onNextPage,
                enabled = state.hasNext && !state.isPageLoading,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.gallery_pager_next),
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
