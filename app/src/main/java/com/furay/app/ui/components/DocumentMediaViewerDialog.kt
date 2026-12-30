package com.furay.app.ui.components

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.furay.app.R
import com.furay.app.data.download.DownloadManager
import com.furay.app.data.download.MediaMetadataWriter
import com.furay.app.data.repository.FurRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.buffer
import java.io.File
import java.util.Locale

/**
 * 全屏文档内嵌媒体画廊查看器：
 * - 支持左右滑动切换当前文档内的所有媒体，并兼容双指缩放 / 双击放大 / 缩放后拖动（1× 下不拦截翻页滑动）；
 * - 顶栏提供一键保存当前图片到用户下载/相册目录（兼容内嵌字节与远程链接，自动识别 PNG/JPG/GIF/WebP/BMP）；
 * - 底部提供该文档内全部媒体的可左右滑动缩略图条，切换主图时自动居中联动，点击任意缩略图直达。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocumentMediaViewerDialog(
    mediaItems: List<RenderBlock.ImageBlock>,
    initialIndex: Int,
    documentTitle: String,
    accentColor: Color,
    onDismiss: () -> Unit
) {
    if (mediaItems.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, mediaItems.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { mediaItems.size })
    val thumbListState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)

    var chromeVisible by remember { mutableStateOf(true) }
    var activeScale by remember { mutableFloatStateOf(1f) }
    var isSaving by remember { mutableStateOf(false) }

    val savedToastTemplate = stringResource(R.string.toast_doc_media_saved)
    val saveFailedToast = stringResource(R.string.toast_doc_media_save_failed)

    // 主图切换时重置缩放并让底部缩略图条居中对齐当前项
    LaunchedEffect(pagerState.currentPage) {
        activeScale = 1f
        try {
            val viewportWidth = thumbListState.layoutInfo.viewportSize.width
            val centerOffset = if (viewportWidth > 0) -(viewportWidth / 2 - 90) else 0
            thumbListState.animateScrollToItem(
                index = pagerState.currentPage.coerceIn(0, mediaItems.lastIndex),
                scrollOffset = centerOffset
            )
        } catch (_: Exception) {
            // 忽略滚动取消或布局尚未就绪时的短暂异常
        }
    }

    val currentItem = mediaItems.getOrNull(pagerState.currentPage) ?: mediaItems.first()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.97f))
        ) {
            // 主画廊左右滑动视图
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeScale <= 1.05f,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val imgBlock = mediaItems[pageIdx]
                ZoomableMediaPage(
                    imgBlock = imgBlock,
                    isActivePage = pageIdx == pagerState.currentPage,
                    onScaleChanged = { newScale ->
                        if (pageIdx == pagerState.currentPage) {
                            activeScale = newScale
                        }
                    },
                    onSingleTap = { chromeVisible = !chromeVisible }
                )
            }

            // 顶部悬浮栏（关闭 / 序号与图注 / 保存图片）
            AnimatedVisibility(
                visible = chromeVisible,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = onDismiss,
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.cd_close),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.doc_media_counter,
                                    pagerState.currentPage + 1,
                                    mediaItems.size
                                ),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (currentItem.caption.isNotBlank()) {
                                Text(
                                    text = currentItem.caption,
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // 一键保存当前图片
                        Surface(
                            onClick = {
                                if (isSaving) return@Surface
                                isSaving = true
                                scope.launch {
                                    val savedName = saveDocumentMediaImage(
                                        context = context,
                                        item = currentItem,
                                        documentTitle = documentTitle,
                                        mediaNumber = pagerState.currentPage + 1
                                    )
                                    isSaving = false
                                    Toast.makeText(
                                        context,
                                        if (savedName != null) {
                                            String.format(savedToastTemplate, savedName)
                                        } else {
                                            saveFailedToast
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = accentColor.copy(alpha = 0.90f),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = stringResource(R.string.doc_media_save_image),
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.doc_media_save_image),
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 底部悬浮：该文档内所有媒体可左右滑动缩略图小列表
            AnimatedVisibility(
                visible = chromeVisible,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(top = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (currentItem.caption.isNotBlank()) {
                        Text(
                            text = currentItem.caption,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.doc_media_strip_label, mediaItems.size),
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (mediaItems.size > 1) {
                            Text(
                                text = "${pagerState.currentPage + 1} / ${mediaItems.size}",
                                color = Color.White.copy(alpha = 0.82f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    LazyRow(
                        state = thumbListState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(
                            items = mediaItems,
                            key = { idx, item -> "doc_media_thumb_${item.mediaIndex}_$idx" }
                        ) { idx, item ->
                            val selected = idx == pagerState.currentPage
                            val thumbScale by animateFloatAsState(
                                targetValue = if (selected) 1.07f else 0.94f,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                                label = "mediaThumbScale"
                            )
                            val thumbAlpha by animateFloatAsState(
                                targetValue = if (selected) 1f else 0.62f,
                                label = "mediaThumbAlpha"
                            )
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .graphicsLayer {
                                        scaleX = thumbScale
                                        scaleY = thumbScale
                                    }
                                    .alpha(thumbAlpha)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(
                                        width = if (selected) 2.dp else 0.75.dp,
                                        color = if (selected) accentColor else Color.White.copy(alpha = 0.28f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(idx) }
                                    }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(item.bytes ?: item.url)
                                        .build(),
                                    imageLoader = ImageLoaderFactory.getInstance(context),
                                    contentDescription = item.caption.ifBlank { null },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (selected) accentColor.copy(alpha = 0.92f)
                                            else Color.Black.copy(alpha = 0.62f)
                                        )
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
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
private fun ZoomableMediaPage(
    imgBlock: RenderBlock.ImageBlock,
    isActivePage: Boolean,
    onScaleChanged: (Float) -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(imgBlock) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                        onScaleChanged(scale)
                    }
                )
            }
            .pointerInput(imgBlock) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val shouldTransform = pressed >= 2 || scale > 1.05f
                        if (shouldTransform) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = nextScale
                            onScaleChanged(nextScale)
                            if (nextScale <= 1.02f) {
                                offset = Offset.Zero
                            } else {
                                val maxX = (containerSize.width * (nextScale - 1f) * 0.5f).coerceAtLeast(0f)
                                val maxY = (containerSize.height * (nextScale - 1f) * 0.5f).coerceAtLeast(0f)
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                            }
                            if (pressed >= 2 || panChange != Offset.Zero) {
                                event.changes.forEach { if (it.pressed) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(imgBlock.bytes ?: imgBlock.url)
                .build(),
            imageLoader = ImageLoaderFactory.getInstance(context),
            contentDescription = imgBlock.caption.ifBlank { null },
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}

private suspend fun saveDocumentMediaImage(
    context: Context,
    item: RenderBlock.ImageBlock,
    documentTitle: String,
    mediaNumber: Int
): String? = withContext(Dispatchers.IO) {
    val appCtx = context.applicationContext
    val rawBytes: ByteArray = when {
        item.bytes != null && item.bytes.isNotEmpty() -> item.bytes
        !item.url.isNullOrBlank() -> {
            val cached = runCatching {
                ImageLoaderFactory.getInstance(appCtx)
                    .diskCache?.openSnapshot(item.url)?.let { snap ->
                        try {
                            FileSystem.SYSTEM.source(snap.data).buffer().use { it.readByteArray() }
                        } finally {
                            try {
                                snap.close()
                            } catch (_: Exception) {
                                // 忽略缓存快照关闭异常
                            }
                        }
                    }
            }.getOrNull()
            cached?.takeIf { it.isNotEmpty() }
                ?: FurRepository.getInstance(appCtx).fetchSubmissionFile(item.url)
                ?: return@withContext null
        }
        else -> return@withContext null
    }
    if (rawBytes.isEmpty()) return@withContext null

    val (ext, mime) = detectImageExtAndMime(rawBytes, item.url)
    val safeTitle = documentTitle.trim()
        .replace(Regex("[^\\w\\u4e00-\\u9fff\\- ]"), "_")
        .trim()
        .ifBlank { "document" }
        .take(48)
    val stamp = System.currentTimeMillis() % 100_000
    val fileName = "Furay_${safeTitle}_img${mediaNumber}_$stamp.$ext"

    val folderPref = runCatching {
        FurRepository.getInstance(appCtx).downloadFolderFlow.first()
    }.getOrDefault("")
    val target = DownloadManager.resolveTargetDirectory(
        folderPref = folderPref,
        subDirs = emptyList(),
        forceDownloads = false
    )

    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (target.rootDir == Environment.DIRECTORY_DOWNLOADS) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, target.relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = appCtx.contentResolver.insert(collection, values) ?: return@withContext null
            try {
                appCtx.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(rawBytes)
                } ?: run {
                    try {
                        appCtx.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                        // 忽略回滚清理失败
                    }
                    return@withContext null
                }
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                appCtx.contentResolver.update(uri, publish, null, null)
            } catch (_: Exception) {
                try {
                    appCtx.contentResolver.delete(uri, null, null)
                } catch (_: Exception) {
                    // 忽略回滚清理失败
                }
                return@withContext null
            }
        } else {
            @Suppress("DEPRECATION")
            val rootDir = Environment.getExternalStoragePublicDirectory(target.rootDir)
            val subPath = target.relativePath.substringAfter('/', "Furay")
            val dir = File(rootDir, subPath).apply { mkdirs() }
            val destFile = File(dir, fileName)
            destFile.writeBytes(rawBytes)
            MediaScannerConnection.scanFile(
                appCtx,
                arrayOf(destFile.absolutePath),
                arrayOf(mime),
                null
            )
        }
        fileName
    } catch (_: Exception) {
        null
    }
}

internal fun detectImageExtAndMime(bytes: ByteArray, sourceUrl: String? = null): Pair<String, String> {
    MediaMetadataWriter.detectImageType(bytes)?.let { return it }
    if (bytes.size >= 2 && bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte()) {
        return "bmp" to "image/bmp"
    }
    val urlExt = sourceUrl
        ?.substringBefore('?')
        ?.substringBefore('#')
        ?.substringAfterLast('.', "")
        ?.lowercase(Locale.ROOT)
    return when (urlExt) {
        "png" -> "png" to "image/png"
        "gif" -> "gif" to "image/gif"
        "webp" -> "webp" to "image/webp"
        "bmp" -> "bmp" to "image/bmp"
        else -> "jpg" to "image/jpeg"
    }
}
