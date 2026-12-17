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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextAlign
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationUiPrefs
import com.furflix.app.translate.ui.TranslatableText
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.rememberTranslationEntry

private val CardPlaceholderPainter = ColorPainter(DarkSurfaceVariant)
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.theme.*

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
        glassStyle.scaledCorner(if (compact) 12.dp else 18.dp)
    } else {
        if (compact) 8.dp else 12.dp
    }
    val outerShape = remember(cornerDp) { RoundedCornerShape(cornerDp) }
    val rimAlpha = if (glassEnabled) (0.18f * glassStyle.highlight.coerceIn(0f, 2f)).coerceIn(0f, 0.42f) else 0f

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
            containerColor = if (glassEnabled) Color(0xFF141822).copy(alpha = 0.68f) else CardDark
        ),
        border = when {
            isSelected -> BorderStroke(1.5.dp, FA_Accent)
            glassEnabled && rimAlpha > 0.01f -> BorderStroke(
                width = 0.65.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.25f),
                        Color.White.copy(alpha = rimAlpha * 0.55f)
                    )
                )
            )
            else -> null
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column {
            val cardShape = if (!showTitle || compact)
                outerShape
            else
                RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp)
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
            val quality = LocalThumbnailQuality.current
            val displayUrl = remember(submission.thumbnailUrl, boxWidthPx, boxHeightPx, quality) {
                DynamicThumbnail(submission.thumbnailUrl)
                    .bestThumbnailUrl(boxWidthPx, boxHeightPx, quality)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(displayRatio)
            ) {
                // 统计浮层：类型徽标即时显示（列表页 figure 的 t-* class 直填
                // submission.fileType，零请求），收藏/浏览/评论计数由统计预热
                // 回填后点亮；收藏 tab 整页实心心形
                val instantTypeLabel = when (submission.fileType) {
                    "Image" -> "IMG"
                    "" -> ""
                    else -> submission.fileType.uppercase().take(6)
                }
                val showStats = stats != null || forceFavorited || instantTypeLabel.isNotEmpty()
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
                // 多选角标：激活时右上角勾选圈
                if (selectionActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) FA_Accent else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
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

                // Soft bottom scrim — fades in only over the lower third so
                // the artwork stays clean; just enough to anchor the author text.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.55f to Color.Transparent,
                                    0.80f to Color.Black.copy(alpha = if (compact) 0.16f else 0.20f),
                                    1.0f to Color.Black.copy(alpha = if (compact) 0.40f else 0.48f)
                                )
                            )
                        )
                )

                // Rating badge
                if (submission.rating.isNotEmpty()) {
                    val ratingColor = when {
                        submission.rating.contains("General", true) -> Rating_General
                        submission.rating.contains("Mature", true)  -> Rating_Mature
                        submission.rating.contains("Adult", true)   -> Rating_Adult
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        modifier = Modifier
                            .padding(if (compact) 5.dp else 8.dp)
                            .align(Alignment.TopStart),
                        shape = if (glassEnabled) CircleShape else RoundedCornerShape(if (compact) 4.dp else 6.dp),
                        color = if (glassEnabled) ratingColor.copy(alpha = 0.82f) else ratingColor,
                        border = if (glassEnabled) BorderStroke(0.6.dp, Color.White.copy(alpha = 0.35f)) else null
                    ) {
                        Text(
                            text = submission.rating.take(1),
                            modifier = Modifier.padding(horizontal = if (compact) 5.dp else 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }

                // Stats overlay — bottom-end on the scrim; heart goes pink when
                // the submission is locally known to be favorited. A file-type
                // badge (ext, falling back to FA's type label) leads the row.
                // 条件放外层由 AnimatedVisibility 驱动：预热并发化后统计整批点亮，
                // 入场走轻量淡入+下滑，避免数字突兀地砸出来。
                // 全限定调用：此处处于 Card 的 ColumnScope 内，非限定名会解析到
                // ColumnScope.AnimatedVisibility 扩展重载而非顶层函数
                androidx.compose.animation.AnimatedVisibility(
                    visible = showStats,
                    enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 4 },
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    val statStyle = MaterialTheme.typography.labelSmall.copy(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.8f),
                            offset = Offset(0f, 1f),
                            blurRadius = 4f
                        )
                    )
                    Row(
                        modifier = Modifier.padding(end = if (compact) 6.dp else 10.dp, bottom = if (compact) 6.dp else 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val favorited = forceFavorited || (stats?.favorited ?: false)
                        // 文件类型徽标：统计回填后扩展名优先（JPG/GIF/SWF/TXT/MP3…），
                        // 回填前用列表页即时类型占位，两段式点亮无突兀跳变
                        val typeLabel = stats?.let { s ->
                            s.fileExt.ifEmpty { s.fileType }.uppercase().take(6)
                        } ?: instantTypeLabel
                        if (typeLabel.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = Color.Black.copy(alpha = 0.45f)
                            ) {
                                Text(
                                    text = typeLabel,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (favorited) Pink else Color.White.copy(alpha = 0.9f)
                        )
                        if (stats != null) {
                            Text(formatCount(stats.favorites), style = statStyle, color = if (favorited) Pink else Color.White)
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = Color.White.copy(alpha = 0.9f)
                            )
                            Text(formatCount(stats.views), style = statStyle, color = Color.White)
                            Icon(
                                imageVector = Icons.Default.ChatBubble,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = Color.White.copy(alpha = 0.9f)
                            )
                            Text(formatCount(stats.comments), style = statStyle, color = Color.White)
                        }
                    }
                }

                // Author name (always shown inside image) — tappable, opens the artist profile; long-press copies when not multi-selecting
                if (submission.author.isNotEmpty()) {
                    val baseStyle = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
                    Text(
                        text = if (compact) submission.author else "by ${submission.author}",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .then(
                                if (!selectionActive && onAuthorClick != null) {
                                    Modifier.copyOnLongClick(
                                        text = submission.author,
                                        onClick = {
                                            onAuthorClick(submission.authorUsername.ifEmpty { submission.author })
                                        }
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .padding(
                                start = if (compact) 6.dp else 10.dp,
                                end = (if (compact) 6.dp else 10.dp) + if (showStats) 96.dp else 0.dp,
                                top = if (compact) 6.dp else 10.dp,
                                bottom = if (compact) 6.dp else 10.dp
                            ),
                        style = baseStyle.copy(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.8f),
                                offset = Offset(0f, 1f),
                                blurRadius = 4f
                            )
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Title inside image when showTitle=true and compact
                if (showTitle && compact) {
                    // Title is shown inside the card below, not overlaid when compact
                }
            }

            // Bottom section — only shown in full (1-column) mode or when showTitle=true and not compact
            if (!compact) {
                if (showTitle) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        // 标题双语翻译：全局翻译开启时自动送翻（防抖），双语/仅译文随类别设置
                        val translationPrefs = rememberTranslationPrefs()
                        val titleEntry = rememberTranslationEntry(
                            key = submission.id,
                            text = submission.title,
                            category = TranslationCategory.TITLE
                        )
                        CardTitleAutoEffect(titleEntry, translationPrefs)
                        TranslatableText(
                            entry = titleEntry,
                            prefs = translationPrefs,
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (submission.favorites > 0) {
                                    StatChip(icon = Icons.Default.Favorite, text = formatCount(submission.favorites), color = FA_Accent)
                                }
                                if (submission.comments > 0) {
                                    StatChip(icon = Icons.Default.ChatBubble, text = formatCount(submission.comments), color = FA_LightBlue)
                                }
                                if (submission.views > 0) {
                                    StatChip(icon = Icons.Default.Visibility, text = formatCount(submission.views), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else {
                    // No title, no padding — image fills card edge-to-edge
                }
            } else {
                // Compact mode: show title below image as small text if showTitle=true
                if (showTitle) {
                    val translationPrefs = rememberTranslationPrefs()
                    val titleEntry = rememberTranslationEntry(
                        key = submission.id,
                        text = submission.title,
                        category = TranslationCategory.TITLE
                    )
                    CardTitleAutoEffect(titleEntry, translationPrefs)
                    TranslatableText(
                        entry = titleEntry,
                        prefs = translationPrefs,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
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
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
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
