package com.furay.app.ui.screens

import androidx.compose.ui.res.stringResource
import com.furay.app.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import com.furay.app.data.local.CachedBookItem
import com.furay.app.data.local.CachedDocEntry
import com.furay.app.data.local.LocalBookItem
import com.furay.app.ui.components.DocumentViewerScreen
import com.furay.app.ui.components.FlashPlayerViewer
import com.furay.app.ui.components.PdfViewerScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furay.app.data.download.DownloadManager
import com.furay.app.data.download.DownloadStatus
import com.furay.app.data.download.DownloadTask
import com.furay.app.data.local.DownloadHelper
import com.furay.app.data.local.DownloadedItem
import com.furay.app.data.model.GalleryViewMode
import com.furay.app.data.local.DownloadedMediaRegistry
import com.furay.app.data.repository.FurRepository
import com.furay.app.ui.components.HazeTopAppBar
import com.furay.app.ui.components.RetrySubcomposeAsyncImage
import com.furay.app.ui.components.rememberBarsVisibility
import com.furay.app.ui.components.rememberRetryImageState
import com.furay.app.ui.components.galleryGridCells
import com.furay.app.ui.components.masonryGridCells
import com.furay.app.ui.components.GalleryScrollMemory
import com.furay.app.ui.components.TimelineNode
import com.furay.app.ui.components.lazyGridHandle
import com.furay.app.ui.components.lazyStaggeredHandle
import com.furay.app.ui.glass.LiquidGlassScreenHost
import com.furay.app.ui.glass.LiquidGlassSegmentedControl
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.LocalLiquidGlassStyle
import com.furay.app.ui.glass.conditionalHazeSource
import com.furay.app.ui.glass.liquidFrostedSurface
import com.furay.app.ui.glass.liquidGlassCard
import com.furay.app.ui.theme.*
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

data class DownloadMeta(
    val author: String,
    val authorUsername: String,
    val title: String,
    val postId: String
)

private fun parseMeta(context: Context, item: DownloadedItem): DownloadMeta? {
    val id = DownloadHelper.resolvePostId(context, item.uri, item.filename) ?: return null
    val prefs = context.getSharedPreferences("downloads_meta", Context.MODE_PRIVATE)
    val jsonStr = prefs.getString(id, null)

    if (jsonStr == null) {
        val parts = item.filename.substringBeforeLast(".").split("_")
        if (parts.size >= 4 && parts[0] == "FA") {
            return DownloadMeta(
                author = parts[1],
                authorUsername = parts[1],
                title = parts.subList(2, parts.size - 1).joinToString("_"),
                postId = id
            )
        }
        return DownloadMeta(
            author = "Unknown",
            authorUsername = "",
            title = item.filename.substringBeforeLast("_", item.filename.substringBeforeLast(".")),
            postId = id
        )
    }

    return try {
        val json = org.json.JSONObject(jsonStr)
        val author = json.optString("author", "Unknown")
        DownloadMeta(
            author = author,
            authorUsername = json.optString("authorUsername", "").ifBlank { author },
            title = json.optString("title", "Unknown"),
            postId = json.optString("postId", id)
        )
    } catch (_: Exception) { null }
}

/**
 * 下载画廊的滚动条刻度：DownloadedItem 只含 uri/文件名/尺寸，没有日期字段，
 * 无法走 buildTimelineNodes 的按月打点，这里退化为等距刻度，保证滚动条可用。
 */
private fun downloadTimelineNodes(count: Int, maxNodes: Int = 12): List<TimelineNode> {
    if (count < 2) return emptyList()
    val step = (count / maxNodes).coerceAtLeast(1)
    return (0 until count step step).take(maxNodes).map { TimelineNode(it, "") }
}

private enum class DownloadsPrimaryTab { DOWNLOADED, CACHED }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onNavigateToUser: (String) -> Unit = {},
    onNavigateToPost: (String) -> Unit = {},
    onNavigateToStorage: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val repository = remember { FurRepository.getInstance(context) }
    val hazeState = remember { HazeState() }
    val accent = MaterialTheme.colorScheme.primary

    var primaryTab by rememberSaveable { mutableStateOf(DownloadsPrimaryTab.DOWNLOADED) }
    var openingCachedBook by remember { mutableStateOf<CachedBookItem?>(null) }
    var openingCachedPdf by remember { mutableStateOf<CachedBookItem?>(null) }
    var openingLocalBook by remember { mutableStateOf<LocalBookItem?>(null) }
    var openingLocalPdf by remember { mutableStateOf<LocalBookItem?>(null) }
    var openingCachedFlash by remember { mutableStateOf<CachedDocEntry?>(null) }

    var images by remember { mutableStateOf<List<DownloadedItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    // 三视图（网格/瀑布流/列表）与列数偏好读取热流 StateFlow，首帧即准确值
    val viewMode by repository.downloadsViewModeState.collectAsState()
    val gridColumnsPref by repository.gridColumnsState.collectAsState()
    // 主点击落点：系统相册（默认）或软件内详情页（设置页可切）
    val downloadOpenTarget by repository.downloadOpenTargetFlow.collectAsState(
        initial = FurRepository.DOWNLOAD_OPEN_SYSTEM
    )

    // 实时任务状态（排队/下载中/失败）+ 完成信号驱动列表重查
    val downloadTasks by DownloadManager.tasks.collectAsState()
    val activeTasks = downloadTasks.filter { it.status != DownloadStatus.COMPLETED }

    val gridState = rememberLazyGridState()
    val staggeredState = rememberLazyStaggeredGridState()

    val autoHideBars by repository.hideBarsOnScrollFlow.collectAsState(initial = true)
    val barsVisibility = rememberBarsVisibility(viewMode) {
        when (viewMode) {
            GalleryViewMode.GRID -> gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            else -> staggeredState.firstVisibleItemIndex to staggeredState.firstVisibleItemScrollOffset
        }
    }
    val barsVisible = !autoHideBars || primaryTab == DownloadsPrimaryTab.CACHED || barsVisibility.visible

    LaunchedEffect(Unit) {
        images = DownloadHelper.getDownloadedImages(context)
        // 全量校验登记表：既补齐新条目，也剔除已被外部删除的旧条目——点"软件内查看"
        // 进详情页时读到的本地副本始终与实际文件一致，不再受"只在启动时校验一次"限制
        DownloadedMediaRegistry.revalidate(context, images)
        isLoading = false
    }
    LaunchedEffect(Unit) {
        DownloadManager.refreshSignal.collect {
            images = DownloadHelper.getDownloadedImages(context)
            DownloadedMediaRegistry.revalidate(context, images)
        }
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val primaryLabels = listOf(
        stringResource(R.string.downloads_subpage_downloaded),
        stringResource(R.string.downloads_subpage_cached)
    )
    val topBarContent: @Composable (com.furay.app.ui.glass.backdrop.Backdrop?) -> Unit = { barBackdrop ->
        androidx.compose.animation.AnimatedVisibility(
            visible = barsVisible,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)) +
                androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(200)) { -it },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +
                androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(200)) { -it }
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HazeTopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.nav_tab_downloads),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    },
                    hazeState = hazeState,
                    backdrop = barBackdrop,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    actions = {
                        if (primaryTab == DownloadsPrimaryTab.DOWNLOADED) {
                            IconButton(onClick = {
                                val next = when (viewMode) {
                                    GalleryViewMode.GRID -> GalleryViewMode.MASONRY
                                    GalleryViewMode.MASONRY -> GalleryViewMode.LIST
                                    GalleryViewMode.LIST -> GalleryViewMode.GRID
                                }
                                coroutineScope.launch { repository.saveDownloadsViewMode(next) }
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = when (viewMode) {
                                        GalleryViewMode.GRID -> Icons.Default.GridView
                                        GalleryViewMode.MASONRY -> Icons.Default.Dashboard
                                        GalleryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = stringResource(R.string.cd_toggle_layout),
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onNavigateToStorage,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = stringResource(R.string.downloads_open_storage),
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
                if (glassEnabled && barBackdrop != null) {
                    LiquidGlassSegmentedControl(
                        labels = primaryLabels,
                        selectedIndex = primaryTab.ordinal,
                        onSelect = { idx -> primaryTab = DownloadsPrimaryTab.entries[idx] },
                        backdrop = barBackdrop,
                        height = 40.dp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                topBarContent(pageBackdrop)
            }
        }
    ) {
    Scaffold(
        topBar = {
            if (!glassEnabled) {
                topBarContent(null)
            }
        },
        containerColor = com.furay.app.ui.theme.appScreenContainerColor()
    ) { paddingValues ->
        val glassHeaderClearance = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 114.dp
        val bottomInset = paddingValues.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (glassEnabled) Modifier else Modifier.padding(paddingValues))
                .conditionalHazeSource(hazeState, glassEnabled)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 非液态玻璃模式下的顶部分段子页切换（液态玻璃模式已悬浮在上方折射叠层中）
                if (!glassEnabled) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(
                                Triple(DownloadsPrimaryTab.DOWNLOADED, R.string.downloads_subpage_downloaded, Icons.Default.Download),
                                Triple(DownloadsPrimaryTab.CACHED, R.string.downloads_subpage_cached, Icons.Default.Storage)
                            ).forEach { (tab, labelRes, icon) ->
                                val selected = primaryTab == tab
                                val pillColor by animateColorAsState(
                                    targetValue = if (selected) accent else Color.Transparent,
                                    animationSpec = tween(220),
                                    label = "downloadsPrimaryPill"
                                )
                                Surface(
                                    onClick = { primaryTab = tab },
                                    shape = RoundedCornerShape(11.dp),
                                    color = pillColor,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(labelRes),
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = primaryTab,
                    transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(160))) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    label = "downloadsPrimaryContent"
                ) { activePrimary ->
                    if (activePrimary == DownloadsPrimaryTab.CACHED) {
                        CachedMediaSubPage(
                            gridColumnsPref = gridColumnsPref,
                            onNavigateToPost = onNavigateToPost,
                            onOpenBook = { book -> openingCachedBook = book },
                            onOpenLocalBook = { localBook -> openingLocalBook = localBook },
                            onOpenFlash = { flash -> openingCachedFlash = flash },
                            topContentPadding = if (glassEnabled) glassHeaderClearance else 0.dp,
                            bottomContentPadding = if (glassEnabled) bottomInset else 0.dp
                        )
                    } else {
                        val listTopPad = if (glassEnabled) glassHeaderClearance else 0.dp
                        val listBottomPad = if (glassEnabled) bottomInset else 0.dp
                        Column(modifier = Modifier.fillMaxSize()) {
                // 实时任务面板：排队/下载中/失败的任务置顶展示
                AnimatedVisibility(visible = activeTasks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(top = listTopPad + 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.downloads_section_in_progress),
                            style = MaterialTheme.typography.labelLarge,
                            color = SubtleGray
                        )
                        activeTasks.forEach { task ->
                            DownloadTaskRow(
                                task = task,
                                onRetry = { DownloadManager.retry(task.id) }
                            )
                        }
                    }
                }
                val gridTopPadding = if (activeTasks.isNotEmpty()) 12.dp else (12.dp + listTopPad)
                val gridBottomPadding = 12.dp + listBottomPad
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (isLoading) {
                // 首屏骨架（列表形态，与结果列表同构）：替换裸转圈
                com.furay.app.ui.components.SkeletonList(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = listTopPad)
                )
            } else if (images.isEmpty() && activeTasks.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = listTopPad, bottom = listBottomPad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(72.dp), tint = DividerDark)
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.downloads_empty_title), style = MaterialTheme.typography.titleMedium, color = SubtleGray)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.downloads_empty_desc), style = MaterialTheme.typography.bodyMedium, color = DividerDark)
                }
            } else {
                // 卡片动作回调只定义一次，三种视图共用（回调按条目分发）
                val shareVia = stringResource(R.string.share_via)
                val noAppToOpenMsg = stringResource(R.string.toast_no_app_to_open)
                val viewPostAction: (DownloadedItem) -> Unit = { item ->
                    parseMeta(context, item)?.let { onNavigateToPost(it.postId) }
                }
                val openAction: (DownloadedItem) -> Unit = { item ->
                    val postId = parseMeta(context, item)?.postId
                    if (downloadOpenTarget == FurRepository.DOWNLOAD_OPEN_INAPP && postId != null) {
                        onNavigateToPost(postId)
                    } else {
                        val mime = item.mimeType
                            .ifBlank { DownloadHelper.guessMimeFromName(item.filename) }
                            .ifBlank { "*/*" }
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(item.uri, mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            android.widget.Toast.makeText(
                                context,
                                noAppToOpenMsg,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                val viewAuthorAction: (DownloadedItem) -> Unit = { item ->
                    parseMeta(context, item)?.let {
                        val targetUser = it.authorUsername.ifBlank { it.author }
                        if (targetUser != "Unknown" && targetUser.isNotBlank()) {
                            onNavigateToUser(targetUser)
                        }
                    }
                }
                val shareAction: (DownloadedItem) -> Unit = { item ->
                    val mime = item.mimeType
                        .ifBlank { DownloadHelper.guessMimeFromName(item.filename) }
                        .ifBlank { "*/*" }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, item.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, shareVia))
                }
                val deleteAction: (DownloadedItem) -> Unit = { item ->
                    coroutineScope.launch {
                        DownloadHelper.deleteImage(context, item.uri, item.sidecarThumbUri)
                        images = images.filter { it.uri != item.uri }
                    }
                }

                Crossfade(targetState = viewMode, animationSpec = tween(300), label = "viewMode") { mode ->
                    when (mode) {
                        GalleryViewMode.GRID -> {
                            val timelineHandle = remember(gridState) { lazyGridHandle(gridState) }
                            val timelineNodes = remember(images) { downloadTimelineNodes(images.size) }
                            GalleryScrollMemory(
                                galleryKey = "downloads",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            LazyVerticalGrid(
                                columns = galleryGridCells(gridColumnsPref),
                                modifier = Modifier.fillMaxSize(),
                                state = gridState,
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = gridTopPadding,
                                    bottom = gridBottomPadding
                                ),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(images, key = { it.uri.toString() }) { item ->
                                    DownloadCard(
                                        modifier = Modifier.animateItem(),
                                        item = item,
                                        useOriginalRatio = false,
                                        onOpen = openAction,
                                        onViewPost = viewPostAction,
                                        onViewAuthor = viewAuthorAction,
                                        onShare = shareAction,
                                        onDelete = deleteAction
                                    )
                                }
                            }
                            }
                        }
                        GalleryViewMode.MASONRY -> {
                            val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                            val timelineNodes = remember(images) { downloadTimelineNodes(images.size) }
                            GalleryScrollMemory(
                                galleryKey = "downloads",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            LazyVerticalStaggeredGrid(
                                columns = masonryGridCells(gridColumnsPref),
                                modifier = Modifier.fillMaxSize(),
                                state = staggeredState,
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = gridTopPadding,
                                    bottom = gridBottomPadding
                                ),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalItemSpacing = 8.dp
                            ) {
                                items(images, key = { it.uri.toString() }) { item ->
                                    DownloadCard(
                                        modifier = Modifier.animateItem(),
                                        item = item,
                                        useOriginalRatio = true,
                                        onOpen = openAction,
                                        onViewPost = viewPostAction,
                                        onViewAuthor = viewAuthorAction,
                                        onShare = shareAction,
                                        onDelete = deleteAction
                                    )
                                }
                            }
                            }
                        }
                        GalleryViewMode.LIST -> {
                            val timelineHandle = remember(staggeredState) { lazyStaggeredHandle(staggeredState) }
                            val timelineNodes = remember(images) { downloadTimelineNodes(images.size) }
                            GalleryScrollMemory(
                                galleryKey = "downloads",
                                handle = timelineHandle,
                                nodes = timelineNodes,
                                modifier = Modifier.fillMaxSize()
                            ) {
                            LazyVerticalStaggeredGrid(
                                columns = StaggeredGridCells.Fixed(1),
                                modifier = Modifier.fillMaxSize(),
                                state = staggeredState,
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = gridTopPadding,
                                    bottom = gridBottomPadding
                                ),
                                verticalItemSpacing = 16.dp
                            ) {
                                items(images, key = { it.uri.toString() }) { item ->
                                    DownloadCard(
                                        modifier = Modifier.animateItem(),
                                        item = item,
                                        useOriginalRatio = true,
                                        onOpen = openAction,
                                        onViewPost = viewPostAction,
                                        onViewAuthor = viewAuthorAction,
                                        onShare = shareAction,
                                        onDelete = deleteAction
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
            }
        }
    }

    // 离线缓存书库直接拉起全屏文档阅读器 / PDF 渲染器
    openingCachedBook?.let { book ->
        val entry = book.entry
        val isPdfBook = entry.ext.equals("pdf", ignoreCase = true)
        DocumentViewerScreen(
            title = entry.title,
            fileUrl = entry.url,
            initialText = "",
            coverUrl = entry.coverUrl.ifBlank { null },
            localFile = entry.file,
            postId = entry.postId,
            author = entry.author,
            onSwitchToPdfPages = if (isPdfBook) {
                {
                    openingCachedBook = null
                    openingCachedPdf = book
                }
            } else null,
            onClose = { openingCachedBook = null }
        )
    }

    openingCachedPdf?.let { book ->
        val entry = book.entry
        PdfViewerScreen(
            pdfUrl = entry.url,
            title = entry.title,
            localFile = entry.file,
            postId = entry.postId,
            author = entry.author,
            onClose = { openingCachedPdf = null }
        )
    }

    openingLocalBook?.let { localBook ->
        val importedLabel = stringResource(R.string.local_library_source_imported)
        DocumentViewerScreen(
            title = localBook.title,
            fileUrl = localBook.progressUrlKey,
            initialText = "",
            sourceLabel = localBook.folderName.takeIf { it.isNotBlank() } ?: importedLabel,
            localFile = localBook.localFile,
            localUri = localBook.contentUri.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() },
            onSwitchToPdfPages = if (localBook.isPdf) {
                {
                    openingLocalBook = null
                    openingLocalPdf = localBook
                }
            } else null,
            onClose = { openingLocalBook = null }
        )
    }

    openingLocalPdf?.let { localBook ->
        PdfViewerScreen(
            pdfUrl = localBook.progressUrlKey,
            title = localBook.title,
            localFile = localBook.localFile,
            localUri = localBook.contentUri.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() },
            onClose = { openingLocalPdf = null }
        )
    }

    openingCachedFlash?.let { flash ->
        FlashPlayerViewer(
            swfUrl = flash.url,
            pageUrl = flash.postId.takeIf { it.isNotBlank() }
                ?.let { "https://www.furaffinity.net/view/$it/" }
                .orEmpty(),
            onClose = { openingCachedFlash = null },
            localFile = flash.file,
            title = flash.title,
            author = flash.author,
            postId = flash.postId,
            coverUrl = flash.coverUrl
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadedItem,
    useOriginalRatio: Boolean,
    onOpen: (DownloadedItem) -> Unit,
    onViewPost: (DownloadedItem) -> Unit,
    onViewAuthor: (DownloadedItem) -> Unit,
    onShare: (DownloadedItem) -> Unit,
    onDelete: (DownloadedItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val meta = remember(item.uri, item.filename) { parseMeta(context, item) }
    var deleteConfirm by remember { mutableStateOf(false) }

    val displayAuthor = if (meta != null && meta.author != "Unknown" && meta.author.isNotBlank()) "@${meta.author}" else null

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val corner = if (glassEnabled) glassStyle.scaledCorner(18.dp) else 14.dp

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 18.dp) else Modifier),
        shape = RoundedCornerShape(corner),
        colors = CardDefaults.cardColors(containerColor = if (glassEnabled) Color.Transparent else DarkSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column {
            // Image：瀑布流/列表按实测宽高比展示（不裁切）；网格保持方形紧凑格
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (useOriginalRatio) Modifier.aspectRatio(item.ratio.coerceIn(0.45f, 2.2f))
                        else Modifier.aspectRatio(1f)
                    )
                    .clip(RoundedCornerShape(topStart = corner, topEnd = corner))
                    .clickable { onOpen(item) }
            ) {
                val previewUri = if (item.isImage) item.uri else item.sidecarThumbUri
                if (previewUri != null) {
                    val retryState = rememberRetryImageState(previewUri.toString())
                    RetrySubcomposeAsyncImage(
                        state = retryState,
                        contentDescription = stringResource(R.string.cd_downloaded_image),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val fallbackIcon = when {
                        item.isAudio -> Icons.Default.MusicNote
                        item.isVideo -> Icons.Default.Videocam
                        else -> Icons.Default.Description
                    }
                    Box(
                        modifier = Modifier.fillMaxSize().background(DarkSurfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                fallbackIcon,
                                contentDescription = null,
                                tint = SubtleGray,
                                modifier = Modifier.size(40.dp)
                            )
                            if (item.extension.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.extension.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SubtleGray,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                // 非图片媒体角标（即便显示了同名缩略图封面，也能一眼区分音频/视频/文档）
                if (!item.isImage) {
                    val badgeIcon = when {
                        item.isAudio -> Icons.Default.MusicNote
                        item.isVideo -> Icons.Default.Videocam
                        else -> Icons.Default.Description
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.7f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            if (item.extension.isNotEmpty()) {
                                Text(
                                    text = item.extension.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Actions row (No text labels)
            Column(modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionPill(
                        icon = Icons.Default.Description,
                        onClick = { onViewPost(item) },
                        modifier = Modifier
                    )
                    if (displayAuthor != null) {
                        ActionPill(
                        icon = Icons.Default.Person,
                        onClick = { onViewAuthor(item) },
                        modifier = Modifier
                    )
                    }
                    ActionPill(
                        icon = Icons.Default.Share,
                        onClick = { onShare(item) },
                        modifier = Modifier
                    )
                    ActionPill(
                        icon = Icons.Default.Delete,
                        onClick = { deleteConfirm = true },
                        modifier = Modifier
                    )
                }

                // Delete confirmation inside card
                AnimatedVisibility(
                    visible = deleteConfirm,
                    enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it },
                    exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it }
                ) {
                    val confirmShape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .then(
                                if (glassEnabled) {
                                    Modifier.liquidFrostedSurface(shape = confirmShape, baseAlpha = 0.62f)
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DarkSurface)
                                }
                            )
                            .padding(12.dp)
                    ) {
                        Text(stringResource(R.string.downloads_delete_confirm), style = MaterialTheme.typography.bodySmall, color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPill(
                        icon = Icons.Default.Close,
                        onClick = { deleteConfirm = false },
                        modifier = Modifier
                    )
                            ActionPill(
                        icon = Icons.Default.Delete,
                        onClick = {
                                    onDelete(item)
                                    deleteConfirm = false
                                },
                        modifier = Modifier
                    )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun DownloadTaskRow(task: DownloadTask, onRetry: () -> Unit) {
    val context = LocalContext.current
    val failed = task.status == DownloadStatus.FAILED

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 16.dp) else Modifier),
        shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(16.dp) else 12.dp),
        colors = CardDefaults.cardColors(containerColor = if (glassEnabled) Color.Transparent else DarkSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (failed) Icons.Default.ErrorOutline else Icons.Default.Download,
                contentDescription = null,
                tint = if (failed) Color(0xFFFF5252) else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    task.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                if (failed) {
                    Text(
                        stringResource(R.string.error_load_failed_with_code, task.error ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF5252)
                    )
                } else {
                    val fraction = if (task.totalBytes > 0) {
                        (task.bytes.toFloat() / task.totalBytes).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = DividerDark
                    )
                    Spacer(Modifier.height(4.dp))
                    val statusText = stringResource(
                        when (task.status) {
                            DownloadStatus.QUEUED -> R.string.downloads_status_queued
                            DownloadStatus.RUNNING -> R.string.downloads_status_running
                            DownloadStatus.COMPLETED -> R.string.downloads_status_completed
                            DownloadStatus.FAILED -> R.string.downloads_status_failed
                        }
                    )
                    val percentText = if (task.status == DownloadStatus.RUNNING && task.totalBytes > 0) {
                        val pct = ((task.bytes * 100 / task.totalBytes).toInt()).coerceIn(0, 100)
                        stringResource(R.string.load_percent_format, pct)
                    } else {
                        null
                    }
                    val speedText = if (task.status == DownloadStatus.RUNNING && task.speedBps > 0) {
                        stringResource(R.string.load_speed_format, Formatter.formatFileSize(context, task.speedBps))
                    } else {
                        null
                    }
                    Text(
                        listOfNotNull(statusText, percentText, speedText).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = SubtleGray
                    )
                }
            }
            if (failed) {
                IconButton(onClick = onRetry, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.downloads_retry),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
