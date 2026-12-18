package com.furflix.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationUiPrefs
import com.furflix.app.translate.ui.TranslatableText
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.rememberTranslationEntry
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.theme.*

private val CardPlaceholderPainter = ColorPainter(DarkSurfaceVariant)

/**
 * 卡片标题自动翻译：延迟 500ms 再送翻，快速滑动时卡片离开组合即取消
 * （未发出的不补发），避免长列表刷屏式打翻译服务；缓存与中文跳过由
 * TranslationEntry.translateAuto 统一处理。
 */
@Composable
private fun CardTitleAutoEffect(entry: TranslationEntry, prefs: TranslationUiPrefs) {
    com.furflix.app.translate.ui.TranslatableAutoEffect(
        entry = entry,
        prefs = prefs,
        priority = com.furflix.app.translate.data.TranslationPriority.VIEWPORT_ITEM,
        delayMs = 500L
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SubmissionCard(
    submission: Submission,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    compact: Boolean = false,
    ratio: Float = 0f,
    stats: CardStats? = null,
    forceFavorited: Boolean = false,
    selectionActive: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onAuthorClick: ((String) -> Unit)? = null
) {
    // 长按进入多选时给触觉确认(§17 触觉反馈)
    val haptic = LocalHapticFeedback.current
    val hapticLongClick = onLongClick?.let { callback ->
        {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            callback()
        }
    }
    // 多选勾选触觉：仅在本卡选中态真正翻转时触发（滚动入屏的既有选中态不响）
    var wasSelected by remember { mutableStateOf(isSelected) }
    LaunchedEffect(isSelected, selectionActive) {
        if (selectionActive && isSelected != wasSelected) {
            haptic.performHapticFeedback(
                if (isSelected) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
            )
        }
        wasSelected = isSelected
    }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val cornerDp = if (glassEnabled) {
        glassStyle.scaledCorner(if (compact) 14.dp else 18.dp)
    } else {
        if (compact) 11.dp else 14.dp
    }
    val outerShape = remember(cornerDp) { RoundedCornerShape(cornerDp) }
    val rimAlpha = if (glassEnabled) (0.20f * glassStyle.highlight.coerceIn(0f, 2f)).coerceIn(0f, 0.44f) else 0f

    // 合并即时元数据：作者回落 stats 缓存；收藏态优先命中本地 KnownFavoritesStore（零 /view/ 请求即亮）
    val knownFavorited = rememberIsKnownFavorite(submission.id)
    val effectiveAuthor = submission.author.ifEmpty { stats?.author.orEmpty() }
    val effectiveAuthorUsername = submission.authorUsername
        .ifEmpty { stats?.authorUsername.orEmpty() }
        .ifEmpty { effectiveAuthor }
    val effectiveFileType = stats?.fileType?.ifEmpty { submission.fileType } ?: submission.fileType
    val effectiveFileExt = stats?.fileExt?.ifEmpty { submission.fileExt } ?: submission.fileExt
    val isVideo = effectiveFileType.equals("Video", ignoreCase = true) || submission.embedUrl.isNotBlank()
    val favorited = forceFavorited || submission.isFavorited || knownFavorited || (stats?.favorited == true)
    val hasCounts = stats != null || submission.favorites > 0 || submission.views > 0 || submission.comments > 0
    val favCount = stats?.favorites ?: submission.favorites
    val viewsCount = stats?.views ?: submission.views
    val commentsCount = stats?.comments ?: submission.comments
    val mediaBadge = remember(isVideo, effectiveFileType, effectiveFileExt) {
        resolveSpecialMediaBadge(isVideo, effectiveFileType, effectiveFileExt)
    }

    // 按压态反馈：轻微缩小（Liquid Glass 下用弹性弹簧反馈）
    val cardInteractionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val cardPressed by cardInteractionSource.collectIsPressedAsState()
    val cardScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (cardPressed) 0.968f else 1f,
        animationSpec = if (glassEnabled) {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
        } else {
            androidx.compose.animation.core.tween(120)
        },
        label = "cardPressScale"
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .combinedClickable(
                interactionSource = cardInteractionSource,
                // Compose 1.8+ 新重载：interactionSource 与 indication 必须成对给出
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
                onLongClick = hapticLongClick
            ),
        shape = outerShape,
        colors = CardDefaults.cardColors(
            containerColor = if (glassEnabled) Color(0xFF141822).copy(alpha = 0.74f) else CardDark
        ),
        border = when {
            isSelected -> BorderStroke(1.5.dp, FA_Accent)
            glassEnabled && rimAlpha > 0.01f -> BorderStroke(
                width = 0.7.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.25f),
                        Color.White.copy(alpha = rimAlpha * 0.55f)
                    )
                )
            )
            else -> BorderStroke(0.75.dp, BorderDark.copy(alpha = 0.85f))
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column {
            val cardShape = if (showTitle) {
                RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp)
            } else {
                outerShape
            }
            var imageLoaded by remember { mutableStateOf(false) }

            // Masonry passes the parsed thumbnail ratio so the card pre-sizes to
            // the real image shape (zero jump on load); clamped so extreme
            // artwork can't unbalance the lanes. Grid/list keep fixed ratios.
            val displayRatio = when {
                ratio > 0f -> ratio.coerceIn(0.45f, 2.2f)
                compact -> 1f
                else -> 4f / 3f
            }
            // 移除每卡 BoxWithConstraints（滚动期主线程子组合性能杀手）：
            // 直接读取与预热器同源的估算宽度，实现 CDN 档位 100% 命中同一缓存键
            val boxWidthPx = LocalEstimatedCardWidthPx.current.takeIf { it > 0f }
                ?: rememberEstimatedCardWidthPx(columnsPref = if (compact) 2 else 1, isList = !compact)
            val boxHeightPx = (boxWidthPx / displayRatio).coerceAtLeast(100f)
            val boxWidthDp = boxWidthPx / LocalDensity.current.density
            val isNarrowCompact = compact && boxWidthDp < 138f
            val quality = LocalThumbnailQuality.current
            val displayUrl = remember(submission.thumbnailUrl, boxWidthPx, boxHeightPx, quality) {
                DynamicThumbnail(submission.thumbnailUrl)
                    .bestThumbnailUrl(boxWidthPx, boxHeightPx, quality)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(displayRatio)
                    .clip(cardShape)
            ) {
                val cardContext = LocalContext.current
                val heroVersion by com.furflix.app.data.local.HeroUpgradeRegistry.version
                    .collectAsState()
                val upgradedUrl = remember(heroVersion, submission.id, displayUrl, cardContext) {
                    val heroUrl = com.furflix.app.data.local.HeroUpgradeRegistry.lookup(submission.id)
                    if (heroUrl != null &&
                        ImageLoaderFactory.getInstance(cardContext)
                            .memoryCache?.get(coil3.memory.MemoryCache.Key(heroUrl)) != null
                    ) heroUrl else null
                }
                val targetBaseUrl = upgradedUrl ?: displayUrl
                val thumbFidelity = thumbnailFidelity()
                val galleryThumbCtx = LocalGalleryThumbContext.current
                val retryState = rememberRetryImageState(targetBaseUrl)
                val bypassCache = targetBaseUrl.isNotEmpty() &&
                    (retryState.attempt > 0 || retryState.manualRound > 0)
                val requestWidth = boxWidthPx.toInt().coerceAtLeast(100)
                val requestHeight = boxHeightPx.toInt().coerceAtLeast(100)
                val cardRequest = remember(
                    cardContext,
                    retryState.effectiveUrl,
                    targetBaseUrl,
                    submission.thumbnailUrl,
                    requestWidth,
                    requestHeight,
                    thumbFidelity,
                    bypassCache
                ) {
                    ImageRequest.Builder(cardContext)
                        .data(retryState.effectiveUrl)
                        .size(requestWidth, requestHeight)
                        .apply {
                            if (targetBaseUrl.isNotEmpty()) {
                                diskCacheKey(targetBaseUrl)
                                if (!thumbFidelity) memoryCacheKey(targetBaseUrl)
                                if (bypassCache) {
                                    memoryCachePolicy(coil3.request.CachePolicy.WRITE_ONLY)
                                    diskCachePolicy(coil3.request.CachePolicy.WRITE_ONLY)
                                }
                            }
                            if (submission.thumbnailUrl.isNotBlank()) {
                                httpHeaders(
                                    NetworkHeaders.Builder()
                                        .set(
                                            com.furflix.app.data.remote.DynamicThumbnail.NATIVE_THUMB_HEADER,
                                            submission.thumbnailUrl
                                        )
                                        .build()
                                )
                            }
                        }
                        .crossfade(220)
                        // 缩略图保真由"总开关 + 子开关"共同决定（默认不应用）
                        .applyFidelity(thumbFidelity)
                        .build()
                }
                AsyncImage(
                    model = cardRequest,
                    imageLoader = ImageLoaderFactory.getInstance(cardContext),
                    contentDescription = submission.title,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(cardShape),
                    contentScale = ContentScale.Crop,
                    // 卡片缩放采样跟随设置里的插值档位
                    filterQuality = imageFilterQuality(LocalImageInterpolation.current),
                    placeholder = CardPlaceholderPainter,
                    error = CardPlaceholderPainter,
                    onLoading = {
                        if (imageLoaded) imageLoaded = false
                    },
                    onSuccess = {
                        retryState.onSuccess()
                        imageLoaded = true
                        if (displayUrl.isNotEmpty()) {
                            com.furflix.app.data.local.GalleryThumbnailPreheater.recordWarmed(
                                displayUrl,
                                thumbFidelity
                            )
                        }
                        if (targetBaseUrl.isNotEmpty() && targetBaseUrl != displayUrl) {
                            com.furflix.app.data.local.GalleryThumbnailPreheater.recordWarmed(
                                targetBaseUrl,
                                thumbFidelity
                            )
                        }
                        galleryThumbCtx?.let { thumbCtx ->
                            if (thumbCtx.contextKey.isNotEmpty() && submission.id.isNotEmpty()) {
                                com.furflix.app.data.local.GalleryPageCache.store.markThumbWarmed(
                                    thumbCtx.contextKey,
                                    thumbCtx.page,
                                    submission.id
                                )
                                com.furflix.app.data.local.GalleryPageCache.persistDebounced(cardContext)
                            }
                        }
                    },
                    onError = { errorState ->
                        retryState.onError(errorState.result.throwable)
                        if (retryState.exhausted) imageLoaded = true
                    }
                )
                // 多选角标优先于右上角媒体类型徽标
                if (selectionActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(if (compact) 6.dp else 10.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) FA_Accent else Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(if (compact) 6.dp else 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (mediaBadge != null) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.62f),
                                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.24f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (mediaBadge.icon != null) {
                                        Icon(
                                            imageVector = mediaBadge.icon,
                                            contentDescription = null,
                                            tint = if (isVideo) Cyan else Color.White,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                    Text(
                                        text = mediaBadge.label,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (favorited && (!showTitle && isNarrowCompact)) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.60f))
                                    .border(0.6.dp, Pink.copy(alpha = 0.55f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = null,
                                    tint = Pink,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }

                RetryEffect(retryState)
                if (retryState.exhausted) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(cardShape)
                            .background(Color.Black.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFFF5252),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                describeError(retryState.lastError),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 2,
                                textAlign = TextAlign.Center
                            )
                            TextButton(
                                onClick = { retryState.retry() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(stringResource(R.string.downloads_retry), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                if (!imageLoaded && !compact && !retryState.exhausted) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = FA_Accent.copy(alpha = 0.45f),
                            strokeWidth = 2.dp
                        )
                    }
                }

                // 外链视频居中轻量播放标识，一眼区分静态图
                if (isVideo && !retryState.exhausted && (imageLoaded || compact)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(if (compact) (if (isNarrowCompact) 28.dp else 36.dp) else 48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f))
                            .border(0.9.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(if (compact) (if (isNarrowCompact) 18.dp else 22.dp) else 30.dp)
                        )
                    }
                }

                // 仅在无底栏标题的沉浸图墙模式下绘制底部渐变与信息条；有底栏时画作保持 100% 干净无遮挡
                if (!showTitle) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.56f to Color.Transparent,
                                        0.82f to Color.Black.copy(alpha = if (compact) 0.30f else 0.34f),
                                        1.0f to Color.Black.copy(alpha = if (compact) 0.72f else 0.76f)
                                    )
                                )
                            )
                    )
                }

                // Rating badge (TopStart)
                if (submission.rating.isNotEmpty()) {
                    val ratingColor = when {
                        submission.rating.contains("General", true) -> Rating_General
                        submission.rating.contains("Mature", true) -> Rating_Mature
                        submission.rating.contains("Adult", true) -> Rating_Adult
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        modifier = Modifier
                            .padding(if (compact) 6.dp else 10.dp)
                            .align(Alignment.TopStart),
                        shape = if (glassEnabled) CircleShape else RoundedCornerShape(if (compact) 6.dp else 8.dp),
                        color = ratingColor.copy(alpha = if (glassEnabled) 0.84f else 0.90f),
                        border = BorderStroke(0.6.dp, Color.White.copy(alpha = if (glassEnabled) 0.36f else 0.18f))
                    ) {
                        Text(
                            text = if (compact) submission.rating.take(1) else submission.rating,
                            modifier = Modifier.padding(
                                horizontal = if (compact) 5.5.dp else 8.dp,
                                vertical = if (compact) 1.5.dp else 2.5.dp
                            ),
                            fontSize = if (compact) 9.5.sp else 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                // 沉浸图墙底部单行信息条：左侧作者 weight(1f) 弹性伸缩，右侧紧凑统计，绝不重叠裁切
                if (!showTitle && (effectiveAuthor.isNotEmpty() || favorited || hasCounts)) {
                    val overlayShadow = Shadow(
                        color = Color.Black.copy(alpha = 0.85f),
                        offset = Offset(0f, 1f),
                        blurRadius = 4f
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (compact) 7.dp else 12.dp,
                                vertical = if (compact) 6.dp else 10.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (effectiveAuthor.isNotEmpty()) {
                            Text(
                                text = if (compact) effectiveAuthor else "by $effectiveAuthor",
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (!selectionActive && onAuthorClick != null) {
                                            Modifier.copyOnLongClick(
                                                text = effectiveAuthor,
                                                onClick = { onAuthorClick(effectiveAuthorUsername) }
                                            )
                                        } else {
                                            Modifier
                                        }
                                    ),
                                style = (if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall)
                                    .copy(fontWeight = FontWeight.Medium, shadow = overlayShadow),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = favorited || hasCounts,
                            enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 4 }
                        ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isNarrowCompact || hasCounts) {
                                        Icon(
                                            imageVector = if (favorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                            tint = if (favorited) Pink else Color.White.copy(alpha = 0.88f)
                                        )
                                        if (hasCounts) {
                                            Text(
                                                text = formatCount(favCount),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.5.sp,
                                                    fontWeight = if (favorited) FontWeight.SemiBold else FontWeight.Medium,
                                                    shadow = overlayShadow
                                                ),
                                                color = if (favorited) Pink else Color.White
                                            )
                                        }
                                    }
                                    if (hasCounts && !isNarrowCompact) {
                                        Icon(
                                            imageVector = Icons.Default.Visibility,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                            tint = Color.White.copy(alpha = 0.84f)
                                        )
                                        Text(
                                            text = formatCount(viewsCount),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                shadow = overlayShadow
                                            ),
                                            color = Color.White.copy(alpha = 0.92f)
                                        )
                                    }
                                    if (hasCounts && !compact) {
                                        Icon(
                                            imageVector = Icons.Default.ChatBubble,
                                            contentDescription = null,
                                            modifier = Modifier.size(11.dp),
                                            tint = Color.White.copy(alpha = 0.84f)
                                        )
                                        Text(
                                            text = formatCount(commentsCount),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                shadow = overlayShadow
                                            ),
                                            color = Color.White.copy(alpha = 0.92f)
                                        )
                                    }
                                }
                        }
                    }
                }
            }

            // 独立底部信息区（showTitle = true）：画作零遮挡，标题/作者/收藏与统计分层清晰
            if (showTitle) {
                val translationPrefs = rememberTranslationPrefs()
                val titleEntry = rememberTranslationEntry(
                    key = submission.id,
                    text = submission.title,
                    category = TranslationCategory.TITLE
                )
                CardTitleAutoEffect(titleEntry, translationPrefs)

                if (!compact) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TranslatableText(
                            entry = titleEntry,
                            prefs = translationPrefs,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (effectiveAuthor.isNotEmpty() || favorited || hasCounts || effectiveFileExt.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (effectiveAuthor.isNotEmpty()) {
                                    val avatarUrl = remember(submission.authorAvatar, effectiveAuthorUsername) {
                                        submission.authorAvatar.ifEmpty {
                                            FurAffinityScraper.resolveAvatarUrl("", effectiveAuthorUsername)
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (!selectionActive && onAuthorClick != null) {
                                                    Modifier.copyOnLongClick(
                                                        text = effectiveAuthor,
                                                        onClick = { onAuthorClick(effectiveAuthorUsername) }
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        if (effectiveAuthorUsername.isNotEmpty()) {
                                            UserAvatar(
                                                url = avatarUrl,
                                                contentDescription = null,
                                                size = 22.dp
                                            )
                                        }
                                        Text(
                                            text = effectiveAuthor,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (favorited || hasCounts) {
                                        StatChip(
                                            icon = if (favorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            text = if (hasCounts) formatCount(favCount) else "",
                                            color = if (favorited) Pink else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (hasCounts) {
                                        StatChip(
                                            icon = Icons.Default.Visibility,
                                            text = formatCount(viewsCount),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        StatChip(
                                            icon = Icons.Default.ChatBubble,
                                            text = formatCount(commentsCount),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (effectiveFileExt.isNotEmpty() && mediaBadge == null) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                        ) {
                                            Text(
                                                text = effectiveFileExt.uppercase().take(5),
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (isNarrowCompact) 7.dp else 10.dp,
                                vertical = if (isNarrowCompact) 6.dp else 8.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        TranslatableText(
                            entry = titleEntry,
                            prefs = translationPrefs,
                            style = (if (isNarrowCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall)
                                .copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (effectiveAuthor.isNotEmpty() || favorited || hasCounts) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (effectiveAuthor.isNotEmpty()) {
                                    Text(
                                        text = effectiveAuthor,
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (!selectionActive && onAuthorClick != null) {
                                                    Modifier.copyOnLongClick(
                                                        text = effectiveAuthor,
                                                        onClick = { onAuthorClick(effectiveAuthorUsername) }
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            ),
                                        fontSize = if (isNarrowCompact) 10.sp else 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                                if (favorited || hasCounts) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(if (isNarrowCompact) 3.dp else 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (favorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                contentDescription = null,
                                                modifier = Modifier.size(if (isNarrowCompact) 11.dp else 12.dp),
                                                tint = if (favorited) Pink else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                            )
                                            if (hasCounts) {
                                                Text(
                                                    text = formatCount(favCount),
                                                    fontSize = if (isNarrowCompact) 9.5.sp else 10.5.sp,
                                                    fontWeight = if (favorited) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (favorited) Pink else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        if (hasCounts && !isNarrowCompact) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Visibility,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(12.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                                )
                                                Text(
                                                    text = formatCount(viewsCount),
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class CardMediaBadge(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?
)

private fun resolveSpecialMediaBadge(isVideo: Boolean, fileType: String, fileExt: String): CardMediaBadge? {
    if (isVideo) return CardMediaBadge("VIDEO", Icons.Default.PlayArrow)
    val ext = fileExt.lowercase()
    val type = fileType.lowercase()
    return when {
        ext == "gif" -> CardMediaBadge("GIF", null)
        type == "music" || ext in setOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "mid") ->
            CardMediaBadge(ext.ifEmpty { "AUDIO" }.uppercase().take(5), Icons.Default.MusicNote)
        type == "flash" || ext == "swf" -> CardMediaBadge("SWF", Icons.Default.Bolt)
        ext == "pdf" -> CardMediaBadge("PDF", Icons.Default.PictureAsPdf)
        type in setOf("story", "poetry", "text") || ext in setOf("txt", "doc", "docx", "rtf", "odt") ->
            CardMediaBadge(ext.ifEmpty { "TEXT" }.uppercase().take(5), Icons.Default.Description)
        else -> null
    }
}

@Composable
private fun StatChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(width = 14.dp, height = 14.dp),
            tint = color
        )
        if (text.isNotEmpty()) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
    }
}

/** 已知当前登录用户已收藏的作品 ID 集合（由 [com.furflix.app.data.local.KnownFavoritesStore] 注入）。 */
val LocalKnownFavoriteIds = compositionLocalOf<Set<String>> { emptySet() }

/** 按单卡 id 去重订阅已收藏状态，避免单次收藏变更触发全屏卡片重组。 */
@Composable
fun rememberIsKnownFavorite(id: String): Boolean {
    if (id.isEmpty()) return false
    val latest by androidx.compose.runtime.rememberUpdatedState(LocalKnownFavoriteIds.current)
    return remember(id) { androidx.compose.runtime.derivedStateOf { id in latest } }.value
}

/**
 * 卡片统计查找的重组去重：cardStats 整表热流每次批量回填都换新 map 实例，
 * 直接在 Lazy 网格 item 里读 map 会让所有可见卡片跟着整表重组——滚动预热
 * 期间的成片重组正是"后续项加载迟缓"的主观感受来源之一。这里按 id 用
 * derivedStateOf 提取，仅当该卡自己的统计真正变化时才触发下游重组。
 * 所有画廊列表页的 stats = cardStats[id] 取数必须走本函数。
 */
@Composable
fun rememberCardStats(statsMap: Map<String, CardStats>, id: String): CardStats? {
    val latest by androidx.compose.runtime.rememberUpdatedState(statsMap)
    return remember(id) { androidx.compose.runtime.derivedStateOf { latest[id] } }.value
}
