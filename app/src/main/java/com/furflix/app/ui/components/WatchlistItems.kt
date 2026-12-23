package com.furflix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.furflix.app.R
import com.furflix.app.data.model.WatchlistUser
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.remote.FurAffinityScraper
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.window.Dialog
import com.furflix.app.ui.glass.LiquidGlassDialogSurface
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.theme.*

/** 长按给触觉确认，与画廊卡片长按多选一致。 */
private fun longPressWithHaptic(
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    callback: (() -> Unit)?
): (() -> Unit)? = callback?.let {
    {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        it()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchlistItem(
    user: WatchlistUser,
    note: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val avatarUrl = remember(user.avatarUrl, user.username) {
        FurAffinityScraper.resolveAvatarUrl(user.avatarUrl, user.username)
    }
    val haptic = LocalHapticFeedback.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier
                        .liquidPressFeedback(interactionSource)
                        .liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(DarkSurface)
                }
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
                onLongClick = longPressWithHaptic(haptic, onLongClick)
            )
            .padding(start = 0.dp, end = 14.dp, top = 11.dp, bottom = 11.dp)
    ) {
        val accent = androidx.compose.material3.MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(50.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                .background(accent)
        )

        Spacer(Modifier.width(12.dp))

        UserAvatar(
            url = avatarUrl,
            contentDescription = stringResource(R.string.cd_avatar_of, user.displayName),
            size = 50.dp,
            modifier = Modifier.border(1.5.dp, accent.copy(alpha = 0.6f), CircleShape)
        )

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.displayName,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = Color.White
            )
            if (!note.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note,
                    fontSize = 12.sp,
                    color = Cyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchlistGridItem(
    user: WatchlistUser,
    bannerUrl: String? = null,
    blurDp: Float = 0f,
    note: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val avatarUrl = remember(user.avatarUrl, user.username) {
        FurAffinityScraper.resolveAvatarUrl(user.avatarUrl, user.username)
    }
    val cardWidthPx = rememberEstimatedCardWidthPx(columnsPref = 2, isList = false)
    val quality = LocalThumbnailQuality.current
    val haptic = LocalHapticFeedback.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val interactionSource = remember { MutableInteractionSource() }
    val cardShape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(18.dp) else 16.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier
                        .liquidPressFeedback(interactionSource)
                        .liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(cardShape)
                        .background(DarkSurface)
                }
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
                onLongClick = longPressWithHaptic(haptic, onLongClick)
            )
    ) {
        // 用户自己设定的个人页横幅（或最新作品缩略图）作为卡片背景；压一层渐变保证名字可读。
        // 统一走 ImageLoaderFactory 保证带走 FA/CF 会话凭证与 User-Agent。
        if (!bannerUrl.isNullOrEmpty()) {
            val displayUrl = remember(bannerUrl, cardWidthPx, quality) {
                DynamicThumbnail(bannerUrl).bestThumbnailUrl(cardWidthPx, cardWidthPx * 0.75f, quality)
            }
            val bannerRequest = remember(context, displayUrl, bannerUrl) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .apply {
                        if (bannerUrl.isNotBlank()) {
                            httpHeaders(
                                coil3.network.NetworkHeaders.Builder()
                                    .set(DynamicThumbnail.NATIVE_THUMB_HEADER, bannerUrl)
                                    .build()
                            )
                        }
                    }
                    .crossfade(200)
                    .build()
            }
            AsyncImage(
                model = bannerRequest,
                imageLoader = ImageLoaderFactory.getInstance(context),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (blurDp > 0f) Modifier.blur(blurDp.dp, BlurredEdgeTreatment.Unbounded)
                        else Modifier
                    )
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.55f))
                        )
                    )
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            UserAvatar(
                url = avatarUrl,
                contentDescription = stringResource(R.string.cd_avatar_of, user.displayName),
                size = 64.dp,
                modifier = Modifier.border(
                    1.5.dp,
                    androidx.compose.material3.MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                    CircleShape
                )
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = user.displayName,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!note.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note,
                    fontSize = 11.sp,
                    color = Cyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 长按用户卡片弹出的本地备注编辑框：纯本地数据，存空 = 清除。
 */
@Composable
fun UserNoteDialog(
    user: WatchlistUser,
    currentNote: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    var text by remember { mutableStateOf(currentNote) }
    if (glassEnabled) {
        Dialog(onDismissRequest = onDismiss) {
            LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.user_note_title, user.displayName),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text(stringResource(R.string.user_note_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (currentNote.isNotEmpty()) {
                            TextButton(onClick = { onSave("") }) {
                                Text(stringResource(R.string.user_note_clear), color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel), color = Color.White.copy(alpha = 0.72f))
                        }
                        TextButton(onClick = { onSave(text) }) {
                            Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkSurface,
        titleContentColor = Color.White,
        textContentColor = SubtleGray,
        title = { Text(stringResource(R.string.user_note_title, user.displayName)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.user_note_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            if (currentNote.isNotEmpty()) {
                TextButton(onClick = { onSave("") }) {
                    Text(stringResource(R.string.user_note_clear), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/** 关注/粉丝单行骨架：与 [WatchlistItem] 同构（左强调条 + 50dp 头像 + 两行标题） */
@Composable
fun WatchlistRowSkeleton(modifier: Modifier = Modifier) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(DarkSurface)
                }
            )
            .padding(start = 0.dp, end = 14.dp, top = 11.dp, bottom = 11.dp)
    ) {
        SkeletonBlock(
            modifier = Modifier
                .width(3.dp)
                .height(50.dp),
            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
        )
        Spacer(Modifier.width(12.dp))
        SkeletonBlock(modifier = Modifier.size(50.dp), shape = CircleShape)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkeletonLine(widthFraction = 0.45f, height = 13.dp)
            SkeletonLine(widthFraction = 0.28f, height = 10.dp)
        }
    }
}

/** 关注/粉丝网格骨架卡：与 [WatchlistGridItem] 同构（圆角卡片 + 64dp 居中头像 + 昵称条） */
@Composable
fun WatchlistGridCardSkeleton(modifier: Modifier = Modifier) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(DarkSurface)
                }
            )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            SkeletonBlock(modifier = Modifier.size(64.dp), shape = CircleShape)
            Spacer(Modifier.height(12.dp))
            SkeletonLine(widthFraction = 0.65f, height = 12.dp)
            Spacer(Modifier.height(6.dp))
            SkeletonLine(widthFraction = 0.42f, height = 9.dp)
        }
    }
}

/** 关注列表双形态同构骨架（2 列卡片网格 / 单列行卡）。 */
@Composable
fun WatchlistSkeleton(
    isGrid: Boolean,
    modifier: Modifier = Modifier
) {
    if (isGrid) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            userScrollEnabled = false
        ) {
            items(8) {
                WatchlistGridCardSkeleton()
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            userScrollEnabled = false
        ) {
            items(8) {
                WatchlistRowSkeleton()
            }
        }
    }
}
