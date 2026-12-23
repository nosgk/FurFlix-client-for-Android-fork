package com.furflix.app.ui.components

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.furflix.app.R
import com.furflix.app.data.local.CardStatsCache
import com.furflix.app.data.local.DownloadedMediaRegistry
import com.furflix.app.data.local.GalleryPageCache
import com.furflix.app.data.local.GalleryThumbnailPreheater
import com.furflix.app.data.local.KnownFavoritesStore
import com.furflix.app.data.local.RecommendationSignalStore
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.GalleryStyleConfig
import com.furflix.app.data.model.RecommendationSignalSource
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.translate.data.HtmlEntities
import com.furflix.app.translate.data.TranslationCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.furflix.app.translate.data.TranslationPriority
import com.furflix.app.translate.ui.TranslatableAutoEffect
import com.furflix.app.translate.ui.TranslatableText
import com.furflix.app.translate.ui.rememberTranslationEntry
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.theme.Cyan
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.Pink
import com.furflix.app.ui.theme.Rating_Adult
import com.furflix.app.ui.theme.Rating_General
import com.furflix.app.ui.theme.Rating_Mature
import java.util.Locale

val LocalGalleryStyleConfig = compositionLocalOf { GalleryStyleConfig() }

private val TwitterPlaceholderPainter = ColorPainter(DarkSurfaceVariant)
private val TwitterHeartColor = Color(0xFFF91880)
private val TwitterHairlineDark = Color(0xFF2F3336)
private val TwitterMutedDark = Color(0xFF71767B)

/**
 * X / Twitter-inspired single-column timeline card modeled after X's feed layout:
 * - Flat stacked edge-to-edge row separated by a crisp 0.75dp hairline divider;
 * - 40dp circular author avatar in the left gutter + 10dp spacing to the right content column;
 * - Single-line author header (bold display name, `@handle`, `·`, date, compact rating pill);
 * - Auto-translatable submission title with clean vertical rhythm;
 * - 16dp-rounded bordered media container preserving natural aspect ratio and reusing
 *   downloaded / disk-cached full-res images;
 * - X-style bottom engagement bar (Comments · Views · Favorite · Downloaded · Share).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TwitterSubmissionCard(
    submission: Submission,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stats: CardStats? = null,
    forceFavorited: Boolean = false,
    selectionActive: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onAuthorClick: ((String) -> Unit)? = null,
    onFavoriteClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val hapticLongClick = onLongClick?.let { cb ->
        {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            cb()
        }
    }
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
    val colorScheme = MaterialTheme.colorScheme
    val isDarkSurface = colorScheme.surface.red * 0.299f + colorScheme.surface.green * 0.587f + colorScheme.surface.blue * 0.114f < 0.5f

    val rowBackground = when {
        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        glassEnabled -> Color(0xFF0A0D13).copy(alpha = 0.52f)
        else -> Color.Transparent
    }
    val dividerColor = if (isDarkSurface || glassEnabled) {
        TwitterHairlineDark.copy(alpha = if (glassEnabled) 0.75f else 0.92f)
    } else {
        colorScheme.outlineVariant.copy(alpha = 0.65f)
    }
    val mutedColor = if (isDarkSurface || glassEnabled) TwitterMutedDark else colorScheme.onSurfaceVariant
    val primaryTextColor = if (glassEnabled) Color(0xFFE7E9EA) else colorScheme.onSurface

    val knownFavorited = rememberIsKnownFavorite(submission.id)
    val effectiveAuthor = submission.author.ifEmpty { stats?.author.orEmpty() }
    val effectiveAuthorUsername = submission.authorUsername
        .ifEmpty { stats?.authorUsername.orEmpty() }
        .ifEmpty { effectiveAuthor }
    val effectiveFileType = stats?.fileType?.ifEmpty { submission.fileType } ?: submission.fileType
    val effectiveFileExt = stats?.fileExt?.ifEmpty { submission.fileExt } ?: submission.fileExt
    val isVideo = effectiveFileType.equals("Video", ignoreCase = true) || submission.embedUrl.isNotBlank()
    val baseFavorited = forceFavorited || submission.isFavorited || knownFavorited || (stats?.favorited == true)
    var localFavOverride by remember(submission.id) { mutableStateOf<Boolean?>(null) }
    var favInFlight by remember(submission.id) { mutableStateOf(false) }
    LaunchedEffect(baseFavorited) {
        if (!favInFlight && localFavOverride == baseFavorited) {
            localFavOverride = null
        }
    }
    val favorited = localFavOverride ?: baseFavorited
    val baseFavCount = stats?.favorites ?: submission.favorites
    val favCount = when {
        localFavOverride == null -> baseFavCount
        localFavOverride == true && !baseFavorited -> baseFavCount + 1
        localFavOverride == false && baseFavorited -> (baseFavCount - 1).coerceAtLeast(0)
        else -> baseFavCount
    }
    val viewsCount = stats?.views ?: submission.views
    val commentsCount = stats?.comments ?: submission.comments

    val handleFavoriteToggle: () -> Unit = {
        if (!favInFlight) {
            val nextFav = !favorited
            haptic.performHapticFeedback(
                if (nextFav) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
            )
            localFavOverride = nextFav
            if (onFavoriteClick != null) {
                onFavoriteClick()
            } else {
                favInFlight = true
                coroutineScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val repo = FurRepository.getInstance(context)
                            val detail = repo.getSubmission(submission.id, loadStoryText = false)
                                ?: return@runCatching false
                            if (detail.favUrl.isBlank()) return@runCatching false
                            if (detail.isFavorited == nextFav) {
                                KnownFavoritesStore.getInstance(context).setFavorited(submission.id, nextFav)
                                return@runCatching true
                            }
                            val toggled = repo.toggleFavorite(detail.favUrl)
                            if (toggled) {
                                KnownFavoritesStore.getInstance(context).setFavorited(submission.id, nextFav)
                                val prevStats = stats
                                CardStatsCache.getInstance(context).put(
                                    submission.id,
                                    CardStats(
                                        views = detail.views.coerceAtLeast(prevStats?.views ?: 0),
                                        favorites = (detail.favorites + if (nextFav) 1 else -1).coerceAtLeast(0),
                                        comments = detail.comments.coerceAtLeast(prevStats?.comments ?: 0),
                                        favorited = nextFav,
                                        title = detail.title.ifBlank { submission.title },
                                        author = detail.author.ifBlank { effectiveAuthor },
                                        authorUsername = detail.authorUsername.ifBlank { effectiveAuthorUsername },
                                        thumbnailUrl = detail.thumbnailUrl.ifBlank { submission.thumbnailUrl },
                                        rating = detail.rating.ifBlank { submission.rating },
                                        ratio = prevStats?.ratio ?: submission.thumbnailWidthOnHeightRatio,
                                        fileType = detail.fileType.ifBlank { effectiveFileType },
                                        fileExt = detail.fileExt.ifBlank { effectiveFileExt },
                                        visited = prevStats?.visited ?: false,
                                        fetchedAt = System.currentTimeMillis()
                                    )
                                )
                                if (nextFav) {
                                    RecommendationSignalStore.getInstance(context)
                                        .recordSubmission(detail, RecommendationSignalSource.FAVORITED)
                                } else {
                                    RecommendationSignalStore.getInstance(context)
                                        .recordUnfavorite(submission.id)
                                }
                            }
                            toggled
                        }.getOrDefault(false)
                    }
                    if (!ok) {
                        localFavOverride = null
                    }
                    favInFlight = false
                }
            }
        }
    }
    val mediaBadge = remember(isVideo, effectiveFileType, effectiveFileExt) {
        resolveSpecialMediaBadge(isVideo, effectiveFileType, effectiveFileExt)
    }

    val downloadVersion by DownloadedMediaRegistry.version.collectAsState()
    val isDownloaded = remember(downloadVersion, submission.id) {
        DownloadedMediaRegistry.lookup(submission.id) != null
    }

    val avatarUrl = remember(effectiveAuthorUsername) {
        val slug = effectiveAuthorUsername.trim().lowercase()
        if (slug.isNotEmpty()) "https://a.furaffinity.net/$slug.gif" else ""
    }

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp.toFloat()
    val screenHeightDp = configuration.screenHeightDp.toFloat()
    val styleConfig = LocalGalleryStyleConfig.current
    val density = LocalDensity.current
    val displayRatio = remember(submission.thumbnailWidthOnHeightRatio) {
        val r = submission.thumbnailWidthOnHeightRatio
        if (r > 0f) r.coerceIn(0.55f, 1.90f) else 4f / 3f
    }
    val mediaLayout = remember(screenWidthDp, screenHeightDp, displayRatio, styleConfig) {
        com.furflix.app.data.model.GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = screenWidthDp,
            screenHeightDp = screenHeightDp,
            aspectRatio = displayRatio,
            config = styleConfig
        )
    }
    val mediaWidthPx = remember(mediaLayout.mediaWidthDp, density.density) {
        with(density) { mediaLayout.mediaWidthDp.dp.toPx() }
    }
    val mediaHeightPx = remember(mediaLayout.mediaHeightDp, density.density) {
        with(density) { mediaLayout.mediaHeightDp.dp.toPx() }
    }
    val quality = LocalThumbnailQuality.current
    val thumbFidelity = thumbnailFidelity()
    val displayUrl = remember(submission.thumbnailUrl, mediaWidthPx, mediaHeightPx, quality, thumbFidelity) {
        negotiateThumbnailUrl(
            thumbnailUrl = submission.thumbnailUrl,
            displayWidthPx = mediaWidthPx,
            displayHeightPx = mediaHeightPx,
            quality = quality,
            thumbFidelity = thumbFidelity
        )
    }
    val galleryThumbCtx = LocalGalleryThumbContext.current
    val requestWidth = mediaWidthPx.toInt().coerceAtLeast(160)
    val requestHeight = mediaHeightPx.toInt().coerceAtLeast(140)

    val cardImage = rememberResolvedCardImage(
        context = context,
        submissionId = submission.id,
        nativeThumbnailUrl = submission.thumbnailUrl,
        displayUrl = displayUrl,
        requestWidth = requestWidth,
        requestHeight = requestHeight,
        thumbFidelity = thumbFidelity
    )
    var imageLoaded by remember(submission.id) { mutableStateOf(false) }

    val cleanTitle = remember(submission.title) { HtmlEntities.decodeDisplayText(submission.title) }
    val interactionSource = remember { MutableInteractionSource() }
    val translationPrefs = rememberTranslationPrefs()
    val titleEntry = rememberTranslationEntry(
        key = submission.id,
        text = cleanTitle,
        category = TranslationCategory.TITLE
    )
    TranslatableAutoEffect(
        entry = titleEntry,
        prefs = translationPrefs,
        priority = TranslationPriority.VIEWPORT_ITEM,
        delayMs = 450L
    )

    // Outer screen-edge gallery margin: directly controls distance from screen left/right edges
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = mediaLayout.horizontalPaddingDp.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(rowBackground)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onClick,
                    onLongClick = hapticLongClick
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top
            ) {
            // Left gutter: 40dp circular author avatar (X.com spec)
            UserAvatar(
                url = avatarUrl,
                contentDescription = effectiveAuthor.ifEmpty { effectiveAuthorUsername },
                size = 40.dp,
                enabled = onAuthorClick != null && effectiveAuthorUsername.isNotBlank(),
                onClick = if (onAuthorClick != null && effectiveAuthorUsername.isNotBlank()) {
                    { onAuthorClick(effectiveAuthorUsername) }
                } else {
                    null
                }
            )

            Spacer(modifier = Modifier.width(10.dp))

            // Right content column
            Column(modifier = Modifier.weight(1f)) {
                // Header row: Display Name + @handle + · date + Rating pill / selection checkbox
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (onAuthorClick != null && effectiveAuthorUsername.isNotBlank()) {
                                    Modifier.clickable { onAuthorClick(effectiveAuthorUsername) }
                                } else {
                                    Modifier
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = effectiveAuthor.ifBlank { effectiveAuthorUsername.ifBlank { "FurAffinity" } },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = primaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (effectiveAuthorUsername.isNotBlank()) {
                            Text(
                                text = "@$effectiveAuthorUsername",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = mutedColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (submission.date.isNotBlank()) {
                            Text(
                                text = "· ${formatTwitterDate(submission.date)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                color = mutedColor,
                                maxLines = 1,
                                overflow = TextOverflow.Clip
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    if (selectionActive) {
                        Icon(
                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else mutedColor,
                            modifier = Modifier.size(20.dp)
                        )
                    } else if (submission.rating.isNotEmpty()) {
                        val ratingColor = when {
                            submission.rating.contains("General", true) -> Rating_General
                            submission.rating.contains("Mature", true) -> Rating_Mature
                            submission.rating.contains("Adult", true) -> Rating_Adult
                            else -> colorScheme.primary
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ratingColor.copy(alpha = 0.16f),
                            border = BorderStroke(0.75.dp, ratingColor.copy(alpha = 0.48f))
                        ) {
                            Text(
                                text = submission.rating.take(1).uppercase(Locale.US),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = ratingColor,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                // Post title / caption (starts ~2dp below header just like tweetText)
                if (submission.title.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    TranslatableText(
                        entry = titleEntry,
                        prefs = translationPrefs,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = primaryTextColor
                        ),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Media frame: adaptive high-DPI bounded width & height with 16dp corners (X.com spec)
                Spacer(modifier = Modifier.height(10.dp))
                val mediaShape = RoundedCornerShape(16.dp)
                Box(
                    modifier = Modifier
                        .width(mediaLayout.mediaWidthDp.dp)
                        .height(mediaLayout.mediaHeightDp.dp)
                        .clip(mediaShape)
                        .border(1.dp, dividerColor, mediaShape)
                        .background(DarkSurfaceVariant)
                ) {
                    AsyncImage(
                        model = cardImage.request,
                        imageLoader = ImageLoaderFactory.getInstance(context),
                        contentDescription = submission.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        filterQuality = imageFilterQuality(LocalImageInterpolation.current),
                        placeholder = TwitterPlaceholderPainter,
                        error = TwitterPlaceholderPainter,
                        onLoading = { if (imageLoaded) imageLoaded = false },
                        onSuccess = {
                            cardImage.retryState.onSuccess()
                            imageLoaded = true
                            if (displayUrl.isNotEmpty()) {
                                GalleryThumbnailPreheater.recordWarmed(displayUrl, thumbFidelity)
                            }
                            if (cardImage.targetBaseUrl.isNotEmpty() && cardImage.targetBaseUrl != displayUrl) {
                                GalleryThumbnailPreheater.recordWarmed(cardImage.targetBaseUrl, thumbFidelity)
                            }
                            galleryThumbCtx?.let { thumbCtx ->
                                if (thumbCtx.contextKey.isNotEmpty() && submission.id.isNotEmpty()) {
                                    GalleryPageCache.store.markThumbWarmed(
                                        thumbCtx.contextKey,
                                        thumbCtx.page,
                                        submission.id
                                    )
                                    GalleryPageCache.persistDebounced(context)
                                }
                            }
                        },
                        onError = { errorState ->
                            if (!cardImage.onDecodeError()) {
                                cardImage.retryState.onError(errorState.result.throwable)
                                if (cardImage.retryState.exhausted) imageLoaded = true
                            }
                        }
                    )

                    if (mediaBadge != null) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.68f),
                            border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.24f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                mediaBadge.icon?.let { iconVec ->
                                    Icon(
                                        imageVector = iconVec,
                                        contentDescription = null,
                                        tint = if (isVideo) Cyan else Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = mediaBadge.label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (isVideo && !cardImage.retryState.exhausted) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.60f))
                                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    RetryEffect(cardImage.retryState)
                    if (cardImage.retryState.exhausted) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = Color(0xFFFF5252),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    describeError(cardImage.retryState.lastError),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center
                                )
                                TextButton(
                                    onClick = { cardImage.retryState.retry() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text(stringResource(R.string.downloads_retry), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    } else if (!imageLoaded) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(22.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                            strokeWidth = 2.dp
                        )
                    }
                }

                // Bottom X-style engagement action bar
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TwitterMetricItem(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        count = commentsCount,
                        tint = mutedColor
                    )
                    TwitterMetricItem(
                        icon = Icons.Default.BarChart,
                        count = viewsCount,
                        tint = mutedColor
                    )
                    TwitterMetricItem(
                        icon = if (favorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        count = favCount,
                        tint = if (favorited) TwitterHeartColor else mutedColor,
                        contentDescription = stringResource(
                            if (favorited) R.string.cd_unfavorite else R.string.cd_favorite
                        ),
                        onClick = handleFavoriteToggle
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isDownloaded) {
                            Icon(
                                imageVector = Icons.Default.DownloadDone,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        } else if (favorited) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.cd_share),
                            tint = mutedColor,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable {
                                    val url = "https://www.furaffinity.net/view/${submission.id}/"
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, submission.title)
                                        putExtra(Intent.EXTRA_TEXT, "${submission.title}\n$url")
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, null))
                                    }
                                }
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = dividerColor
        )
        }
    }
}

@Composable
private fun TwitterMetricItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    tint: Color,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = if (onClick != null) {
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        } else {
            Modifier.padding(vertical = 4.dp)
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(17.dp)
        )
        if (count > 0) {
            Text(
                text = formatCompactMetric(count),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = tint,
                maxLines = 1
            )
        }
    }
}

private fun formatCompactMetric(value: Int): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000f)
    value >= 10_000 -> String.format(Locale.US, "%.1fK", value / 1_000f)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000f)
    else -> value.toString()
}

private fun formatTwitterDate(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length <= 12) return trimmed
    // Trim time portion from FA dates like "Oct 15, 2026 10:23 AM" -> "Oct 15, 2026"
    val commaIdx = trimmed.indexOf(',')
    if (commaIdx > 0 && commaIdx + 6 <= trimmed.length) {
        val afterComma = trimmed.substring(commaIdx + 1).trim()
        val yearToken = afterComma.substringBefore(' ')
        if (yearToken.length == 4 && yearToken.all { it.isDigit() }) {
            return "${trimmed.substring(0, commaIdx)}, $yearToken"
        }
    }
    return trimmed.take(14)
}
