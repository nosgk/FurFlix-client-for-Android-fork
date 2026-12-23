package com.furflix.app.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.furflix.app.R
import com.furflix.app.data.local.CachedBookItem
import com.furflix.app.data.local.CachedDocEntry
import com.furflix.app.data.local.CachedGalleryItem
import com.furflix.app.data.local.CachedMediaScanner
import com.furflix.app.player.CachedAudioEntry
import com.furflix.app.player.PlaybackController
import com.furflix.app.translate.data.HtmlEntities
import com.furflix.app.ui.components.ImageLoaderFactory
import com.furflix.app.ui.components.galleryGridCells
import com.furflix.app.ui.glass.LiquidGlassAlertDialog
import com.furflix.app.ui.glass.LiquidGlassSegmentedControl
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.DividerDark
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal enum class CachedMediaTab(val labelRes: Int, val icon: ImageVector) {
    GALLERY(R.string.cached_tab_gallery, Icons.Default.PhotoLibrary),
    BOOKS(R.string.cached_tab_books, Icons.Default.AutoStories),
    AUDIO(R.string.cached_tab_audio, Icons.Default.LibraryMusic),
    FLASH(R.string.cached_tab_flash, Icons.Default.SportsEsports)
}

/**
 * 「已下载」页的「已缓存」子页面：
 * 内置「图库」「书库」「音频」「Flash」四个栏目，直接读取本地磁盘缓存（Coil / DocFileCache /
 * Media3 SimpleCache），支持零网络浏览、离线阅读、离线听歌、离线游玩 Flash、单条清理与按栏清空。
 */
@Composable
internal fun CachedMediaSubPage(
    gridColumnsPref: Int,
    onNavigateToPost: (String) -> Unit,
    onOpenBook: (CachedBookItem) -> Unit,
    onOpenFlash: (CachedDocEntry) -> Unit,
    modifier: Modifier = Modifier,
    topContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 0.dp
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var activeTab by rememberSaveable { mutableStateOf(CachedMediaTab.GALLERY) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    var galleryItems by remember { mutableStateOf<List<CachedGalleryItem>>(emptyList()) }
    var galleryLoading by remember { mutableStateOf(true) }

    var bookItems by remember { mutableStateOf<List<CachedBookItem>>(emptyList()) }
    var booksLoading by remember { mutableStateOf(true) }

    var audioItems by remember { mutableStateOf<List<CachedAudioEntry>>(emptyList()) }
    var audioLoading by remember { mutableStateOf(true) }

    var flashItems by remember { mutableStateOf<List<CachedDocEntry>>(emptyList()) }
    var flashLoading by remember { mutableStateOf(true) }

    var previewGalleryItem by remember { mutableStateOf<CachedGalleryItem?>(null) }
    var clearConfirmTab by remember { mutableStateOf<CachedMediaTab?>(null) }

    LaunchedEffect(activeTab, refreshNonce) {
        when (activeTab) {
            CachedMediaTab.GALLERY -> {
                galleryLoading = true
                galleryItems = CachedMediaScanner.loadCachedGallery(context)
                galleryLoading = false
            }
            CachedMediaTab.BOOKS -> {
                booksLoading = true
                bookItems = CachedMediaScanner.loadCachedBooks(context)
                booksLoading = false
            }
            CachedMediaTab.AUDIO -> {
                audioLoading = true
                audioItems = CachedMediaScanner.loadCachedAudios(context)
                audioLoading = false
            }
            CachedMediaTab.FLASH -> {
                flashLoading = true
                flashItems = CachedMediaScanner.loadCachedFlashes(context)
                flashLoading = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = topContentPadding, bottom = bottomContentPadding)
    ) {
        // 4 栏目切换条：图库 / 书库 / 音频 / Flash（液态玻璃开启时使用原生折射分段胶囊）
        val tabLabels = CachedMediaTab.entries.map { stringResource(it.labelRes) }
        if (glassEnabled) {
            LiquidGlassSegmentedControl(
                labels = tabLabels,
                selectedIndex = activeTab.ordinal,
                onSelect = { idx -> activeTab = CachedMediaTab.entries[idx] },
                compactText = true,
                height = 38.dp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CachedMediaTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                        animationSpec = tween(220),
                        label = "cachedTabBg"
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
                        animationSpec = tween(220),
                        label = "cachedTabBorder"
                    )
                    Surface(
                        onClick = { activeTab = tab },
                        shape = RoundedCornerShape(12.dp),
                        color = bgColor,
                        border = BorderStroke(if (selected) 1.25.dp else 0.75.dp, borderColor),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (selected) accent else onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(tab.labelRes),
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) accent else onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 统计与快捷操作栏（数量 + 体积 + 刷新 + 清空）
        val (itemCount, totalBytes, isTabLoading) = when (activeTab) {
            CachedMediaTab.GALLERY -> Triple(galleryItems.size, galleryItems.sumOf { it.sizeBytes }, galleryLoading)
            CachedMediaTab.BOOKS -> Triple(bookItems.size, bookItems.sumOf { it.entry.sizeBytes }, booksLoading)
            CachedMediaTab.AUDIO -> Triple(audioItems.size, audioItems.sumOf { it.cachedBytes }, audioLoading)
            CachedMediaTab.FLASH -> Triple(flashItems.size, flashItems.sumOf { it.sizeBytes }, flashLoading)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(
                    R.string.cached_summary_format,
                    itemCount,
                    Formatter.formatFileSize(context, totalBytes)
                ),
                fontSize = 12.sp,
                color = onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { refreshNonce++ },
                    enabled = !isTabLoading,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cached_refresh),
                        tint = onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (itemCount > 0) {
                    IconButton(
                        onClick = { clearConfirmTab = activeTab },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = stringResource(R.string.cached_clear_tab),
                            tint = Color(0xFFFF6B6B),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        // 四栏目主内容区
        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(150))) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            label = "cachedSubTabContent"
        ) { tab ->
            when (tab) {
                CachedMediaTab.GALLERY -> CachedGallerySection(
                    items = galleryItems,
                    loading = galleryLoading,
                    gridColumnsPref = gridColumnsPref,
                    onClickItem = { previewGalleryItem = it },
                    onDeleteItem = { item ->
                        scope.launch {
                            CachedMediaScanner.deleteCachedGalleryItem(context, item)
                            galleryItems = galleryItems.filterNot { it.imageUrl == item.imageUrl }
                        }
                    }
                )
                CachedMediaTab.BOOKS -> CachedBooksSection(
                    items = bookItems,
                    loading = booksLoading,
                    onOpenBook = onOpenBook,
                    onOpenPost = onNavigateToPost,
                    onDeleteBook = { book ->
                        scope.launch {
                            CachedMediaScanner.deleteCachedBook(context, book)
                            bookItems = bookItems.filterNot { it.entry.fileName == book.entry.fileName }
                        }
                    }
                )
                CachedMediaTab.AUDIO -> CachedAudioSection(
                    items = audioItems,
                    loading = audioLoading,
                    onOpenPost = onNavigateToPost,
                    onDeleteAudio = { entry ->
                        scope.launch {
                            CachedMediaScanner.deleteCachedAudio(context, entry)
                            audioItems = audioItems.filterNot { it.cacheKey == entry.cacheKey }
                        }
                    }
                )
                CachedMediaTab.FLASH -> CachedFlashSection(
                    items = flashItems,
                    loading = flashLoading,
                    onOpenFlash = onOpenFlash,
                    onOpenPost = onNavigateToPost,
                    onDeleteFlash = { entry ->
                        scope.launch {
                            CachedMediaScanner.deleteCachedFlash(context, entry)
                            flashItems = flashItems.filterNot { it.fileName == entry.fileName }
                        }
                    }
                )
            }
        }
    }

    // 图库离线原图全屏缩放预览
    previewGalleryItem?.let { item ->
        CachedGalleryFullscreenPreview(
            item = item,
            onDismiss = { previewGalleryItem = null },
            onOpenDetail = {
                previewGalleryItem = null
                if (item.postId.isNotBlank()) onNavigateToPost(item.postId)
            },
            onDelete = {
                previewGalleryItem = null
                scope.launch {
                    CachedMediaScanner.deleteCachedGalleryItem(context, item)
                    galleryItems = galleryItems.filterNot { it.imageUrl == item.imageUrl }
                }
            }
        )
    }

    // 清空当前栏目缓存确认弹窗（自动适配液态玻璃）
    clearConfirmTab?.let { targetTab ->
        LiquidGlassAlertDialog(
            onDismissRequest = { clearConfirmTab = null },
            title = {
                Text(
                    text = stringResource(R.string.cached_clear_confirm_title, stringResource(targetTab.labelRes)),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.cached_clear_confirm_desc),
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearConfirmTab = null
                        scope.launch {
                            when (targetTab) {
                                CachedMediaTab.GALLERY -> {
                                    CachedMediaScanner.clearCachedGallery(context)
                                    galleryItems = emptyList()
                                }
                                CachedMediaTab.BOOKS -> {
                                    CachedMediaScanner.clearCachedBooks(context)
                                    bookItems = emptyList()
                                }
                                CachedMediaTab.AUDIO -> {
                                    CachedMediaScanner.clearCachedAudios(context)
                                    audioItems = emptyList()
                                }
                                CachedMediaTab.FLASH -> {
                                    CachedMediaScanner.clearCachedFlashes(context)
                                    flashItems = emptyList()
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_clear), color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { clearConfirmTab = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun CachedGallerySection(
    items: List<CachedGalleryItem>,
    loading: Boolean,
    gridColumnsPref: Int,
    onClickItem: (CachedGalleryItem) -> Unit,
    onDeleteItem: (CachedGalleryItem) -> Unit
) {
    val context = LocalContext.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val accent = MaterialTheme.colorScheme.primary

    when {
        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
        }
        items.isEmpty() -> CachedEmptyState(
            icon = Icons.Default.PhotoLibrary,
            title = stringResource(R.string.cached_gallery_empty_title),
            desc = stringResource(R.string.cached_gallery_empty_desc)
        )
        else -> LazyVerticalGrid(
            columns = galleryGridCells(gridColumnsPref),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items, key = { it.imageUrl }) { item ->
                val decodedTitle = remember(item.title) { HtmlEntities.decodeDisplayText(item.title) }
                val cardCorner = if (glassEnabled) glassStyle.scaledCorner(14.dp) else 12.dp
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 14.dp) else Modifier)
                        .clickable { onClickItem(item) },
                    shape = RoundedCornerShape(cardCorner),
                    colors = CardDefaults.cardColors(
                        containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(DarkSurfaceVariant)
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(item.localDataFile)
                                .networkCachePolicy(CachePolicy.DISABLED)
                                .build(),
                            imageLoader = ImageLoaderFactory.getInstance(context),
                            contentDescription = decodedTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        // 左上角：原图/缩略图 徽标
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (item.isFullRes) accent.copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (item.isFullRes) R.string.cached_badge_full_res else R.string.cached_badge_thumb
                                ),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (item.isFullRes) MaterialTheme.colorScheme.onPrimary else Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        // 右上角：文件大小 + 快速删除
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clickable { onDeleteItem(item) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = Formatter.formatShortFileSize(context, item.sizeBytes),
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = Color.White.copy(alpha = 0.82f),
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        // 底部标题与作者渐隐条
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                                    )
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Column {
                                Text(
                                    text = decodedTitle,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.author.isNotBlank()) {
                                    Text(
                                        text = "@${item.author}",
                                        fontSize = 10.sp,
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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

@Composable
private fun CachedBooksSection(
    items: List<CachedBookItem>,
    loading: Boolean,
    onOpenBook: (CachedBookItem) -> Unit,
    onOpenPost: (String) -> Unit,
    onDeleteBook: (CachedBookItem) -> Unit
) {
    val context = LocalContext.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    when {
        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
        }
        items.isEmpty() -> CachedEmptyState(
            icon = Icons.Default.AutoStories,
            title = stringResource(R.string.cached_books_empty_title),
            desc = stringResource(R.string.cached_books_empty_desc)
        )
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.entry.fileName }) { book ->
                val entry = book.entry
                val decodedTitle = remember(entry.title) { HtmlEntities.decodeDisplayText(entry.title) }
                val isPdf = entry.ext.equals("pdf", ignoreCase = true)
                val cardCorner = if (glassEnabled) glassStyle.scaledCorner(16.dp) else 14.dp

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 16.dp) else Modifier)
                        .clickable { onOpenBook(book) },
                    shape = RoundedCornerShape(cardCorner),
                    colors = CardDefaults.cardColors(
                        containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 52.dp, height = 68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isPdf) Color(0xFF442228) else accent.copy(alpha = 0.16f)
                                )
                        ) {
                            if (entry.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(entry.coverUrl)
                                        .networkCachePolicy(CachePolicy.DISABLED)
                                        .build(),
                                    imageLoader = ImageLoaderFactory.getInstance(context),
                                    contentDescription = decodedTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = if (isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
                                        contentDescription = null,
                                        tint = if (isPdf) Color(0xFFFF6B6B) else accent,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = entry.ext.uppercase().take(5),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPdf) Color(0xFFFF9A9A) else accent
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = decodedTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = buildList {
                                if (entry.author.isNotBlank()) add("@${entry.author}")
                                add(entry.ext.uppercase())
                                add(Formatter.formatShortFileSize(context, entry.sizeBytes))
                            }.joinToString(" · ")
                            Text(
                                text = subtitle,
                                fontSize = 11.5.sp,
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (book.totalPages > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    LinearProgressIndicator(
                                        progress = { book.progressFraction },
                                        color = accent,
                                        trackColor = DividerDark,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(3.5.dp)
                                            .clip(CircleShape)
                                    )
                                    Text(
                                        text = "${(book.progressFraction * 100f).roundToInt()}%",
                                        fontSize = 10.5.sp,
                                        color = accent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        if (entry.postId.isNotBlank()) {
                            IconButton(
                                onClick = { onOpenPost(entry.postId) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.cached_view_detail),
                                    tint = onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { onDeleteBook(book) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CachedAudioSection(
    items: List<CachedAudioEntry>,
    loading: Boolean,
    onOpenPost: (String) -> Unit,
    onDeleteAudio: (CachedAudioEntry) -> Unit
) {
    val context = LocalContext.current
    val playbackState by PlaybackController.state.collectAsState()
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    when {
        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
        }
        items.isEmpty() -> CachedEmptyState(
            icon = Icons.Default.LibraryMusic,
            title = stringResource(R.string.cached_audio_empty_title),
            desc = stringResource(R.string.cached_audio_empty_desc)
        )
        else -> {
            val allTracks = remember(items) { items.map { it.toAudioTrack() } }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.cacheKey }) { entry ->
                    val decodedTitle = remember(entry.title) { HtmlEntities.decodeDisplayText(entry.title) }
                    val activeTrack = playbackState.track
                    val isCurrent = activeTrack != null &&
                        (activeTrack.url == entry.url || activeTrack.url == entry.cacheKey ||
                            (entry.postId.isNotBlank() && activeTrack.postId == entry.postId))
                    val isPlayingThis = isCurrent && playbackState.isPlaying
                    val cardCorner = if (glassEnabled) glassStyle.scaledCorner(16.dp) else 14.dp

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 16.dp) else Modifier)
                            .clickable {
                                if (isCurrent) {
                                    PlaybackController.togglePlayPause()
                                } else {
                                    PlaybackController.play(context, entry.toAudioTrack(), allTracks)
                                }
                            },
                        shape = RoundedCornerShape(cardCorner),
                        border = if (isCurrent) BorderStroke(1.25.dp, accent.copy(alpha = 0.7f)) else null,
                        colors = CardDefaults.cardColors(
                            containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) accent.copy(alpha = 0.22f) else DarkSurfaceVariant)
                            ) {
                                if (!entry.coverUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(entry.coverUrl)
                                            .networkCachePolicy(CachePolicy.DISABLED)
                                            .build(),
                                        imageLoader = ImageLoaderFactory.getInstance(context),
                                        contentDescription = decodedTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = if (isCurrent) accent else onSurfaceVariant,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCurrent) accent.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.58f)
                                        )
                                ) {
                                    Icon(
                                        imageVector = if (isPlayingThis) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = decodedTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isCurrent) accent else onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sizeLabel = if (entry.totalBytes > 0L && entry.cachedBytes < entry.totalBytes) {
                                    "${Formatter.formatShortFileSize(context, entry.cachedBytes)} / ${Formatter.formatShortFileSize(context, entry.totalBytes)}"
                                } else {
                                    Formatter.formatShortFileSize(context, entry.cachedBytes)
                                }
                                val metaLine = buildList {
                                    if (entry.artist.isNotBlank()) add("@${entry.artist}")
                                    add(sizeLabel)
                                }.joinToString(" · ")
                                Text(
                                    text = metaLine,
                                    fontSize = 11.5.sp,
                                    color = onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (entry.postId.isNotBlank()) {
                                IconButton(
                                    onClick = { onOpenPost(entry.postId) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = stringResource(R.string.cached_view_detail),
                                        tint = onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteAudio(entry) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CachedFlashSection(
    items: List<CachedDocEntry>,
    loading: Boolean,
    onOpenFlash: (CachedDocEntry) -> Unit,
    onOpenPost: (String) -> Unit,
    onDeleteFlash: (CachedDocEntry) -> Unit
) {
    val context = LocalContext.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    when {
        loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
        }
        items.isEmpty() -> CachedEmptyState(
            icon = Icons.Default.SportsEsports,
            title = stringResource(R.string.cached_flash_empty_title),
            desc = stringResource(R.string.cached_flash_empty_desc)
        )
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { it.fileName }) { entry ->
                val decodedTitle = remember(entry.title) { HtmlEntities.decodeDisplayText(entry.title) }
                val cardCorner = if (glassEnabled) glassStyle.scaledCorner(16.dp) else 14.dp

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 16.dp) else Modifier)
                        .clickable { onOpenFlash(entry) },
                    shape = RoundedCornerShape(cardCorner),
                    colors = CardDefaults.cardColors(
                        containerColor = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f))
                        ) {
                            if (entry.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(entry.coverUrl)
                                        .networkCachePolicy(CachePolicy.DISABLED)
                                        .build(),
                                    imageLoader = ImageLoaderFactory.getInstance(context),
                                    contentDescription = decodedTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.62f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = stringResource(R.string.cached_flash_play),
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.SportsEsports,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Text(
                                        text = "SWF",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = decodedTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = buildList {
                                if (entry.author.isNotBlank()) add("@${entry.author}")
                                add("SWF")
                                add(Formatter.formatShortFileSize(context, entry.sizeBytes))
                            }.joinToString(" · ")
                            Text(
                                text = subtitle,
                                fontSize = 11.5.sp,
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (entry.postId.isNotBlank()) {
                            IconButton(
                                onClick = { onOpenPost(entry.postId) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.cached_view_detail),
                                    tint = onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { onDeleteFlash(entry) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CachedEmptyState(
    icon: ImageVector,
    title: String,
    desc: String
) {
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(64.dp), tint = onSurfaceVariant.copy(alpha = 0.45f))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(
            desc,
            style = MaterialTheme.typography.bodySmall,
            color = onSurfaceVariant.copy(alpha = 0.72f)
        )
    }
}

@Composable
private fun CachedGalleryFullscreenPreview(
    item: CachedGalleryItem,
    onDismiss: () -> Unit,
    onOpenDetail: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val decodedTitle = remember(item.title) { HtmlEntities.decodeDisplayText(item.title) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.localDataFile)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build(),
                imageLoader = ImageLoaderFactory.getInstance(context),
                contentDescription = decodedTitle,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { if (scale <= 1.05f) onDismiss() },
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            scale = next
                            offset = if (next <= 1.01f) Offset.Zero else offset + pan
                        }
                    }
            )

            // 顶栏信息与操作
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close), tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = decodedTitle,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildList {
                            if (item.author.isNotBlank()) add("@${item.author}")
                            add(Formatter.formatFileSize(context, item.sizeBytes))
                        }.joinToString(" · "),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.5.sp,
                        maxLines = 1
                    )
                }
                if (item.postId.isNotBlank()) {
                    IconButton(onClick = onOpenDetail) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.cached_view_detail),
                            tint = accent
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = Color(0xFFFF6B6B)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp)
            )
        }
    }
}
