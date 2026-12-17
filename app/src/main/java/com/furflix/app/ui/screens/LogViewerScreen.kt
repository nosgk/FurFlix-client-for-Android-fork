package com.furflix.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.furflix.app.R
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.log.LogFileStore
import com.furflix.app.data.repository.FurRepository
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidFrostedSurface
import com.furflix.app.ui.glass.conditionalHazeSource
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val LOG_PAGE_BATCH_SIZE = 250

/**
 * 诊断日志查看与管理页：
 *  - 顶部直出日志目录完整本地路径，支持「一键复制路径」与「打开所在文件夹」；
 *  - 按次启动多文件列表（时间倒序），支持切换任意历史 `.log` 卷、删除单卷、一键清空全部旧日志；
 *  - 日志阅读器采用 64KB 尾部块分页 + `LazyColumn` 虚拟滚动（防大文件卡顿 / OOM），
 *    支持按等级筛选、加载更早历史、一键复制/导出 `.log` 文件与悬浮跳到最新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogViewerScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hazeState = remember { HazeState() }
    val repository = remember(context) { FurRepository.getInstance(context) }

    // 组合期解析 Toast 与分享文案（避免 @Composable 内调 LocalContext.current.getString 触发 LocalContextGetResourceValueCall）
    val emptyToastText = stringResource(R.string.log_viewer_empty)
    val copiedToastText = stringResource(R.string.log_viewer_copied)
    val copiedTailToastText = stringResource(R.string.log_viewer_copied_tail)
    val pathCopiedToastText = stringResource(R.string.log_viewer_path_copied)
    val clearOldNoneToastText = stringResource(R.string.log_viewer_clear_old_none)
    val clearedToastText = stringResource(R.string.log_cleared_toast)
    val shareTitleText = stringResource(R.string.log_viewer_share_file)
    val shareFailedText = stringResource(R.string.log_viewer_share_failed)
    val folderUnsupportedText = stringResource(R.string.log_viewer_open_folder_unsupported)

    val logDirPath by AppLog.logDirPath.collectAsState()
    val activeFileName by AppLog.activeFileName.collectAsState()
    val fileRevision by AppLog.fileRevision.collectAsState()
    val currentCaptureLevel by AppLog.levelFlow.collectAsState()

    var logFiles by remember { mutableStateOf<List<LogFileStore.LogFileMeta>>(emptyList()) }
    var selectedFilePath by remember { mutableStateOf<String?>(null) }
    var levelFilter by remember { mutableStateOf<AppLog.Level?>(null) }

    var loadedEntries by remember { mutableStateOf<List<LogFileStore.ParsedLine>>(emptyList()) }
    var nextBeforeOffset by remember { mutableLongStateOf(0L) }
    var hasMoreOlder by remember { mutableStateOf(false) }
    var totalFileBytes by remember { mutableLongStateOf(0L) }
    var isLoadingPage by remember { mutableStateOf(true) }
    var isLoadingOlder by remember { mutableStateOf(false) }

    var manualRefreshTick by remember { mutableIntStateOf(0) }
    var pendingDeleteFile by remember { mutableStateOf<LogFileStore.LogFileMeta?>(null) }
    var showClearOldConfirm by remember { mutableStateOf(false) }
    var showClearActiveConfirm by remember { mutableStateOf(false) }
    var showCaptureLevelDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val showJumpToBottom by remember {
        derivedStateOf {
            loadedEntries.isNotEmpty() && listState.canScrollForward
        }
    }

    val selectedMeta = remember(logFiles, selectedFilePath) {
        logFiles.firstOrNull { it.file.absolutePath == selectedFilePath }
            ?: logFiles.firstOrNull { it.isActive }
            ?: logFiles.firstOrNull()
    }

    suspend fun reloadTail(scrollToBottom: Boolean) {
        AppLog.flush()
        val files = AppLog.listLogFiles()
        logFiles = files
        val target = files.firstOrNull { it.file.absolutePath == selectedFilePath }
            ?: files.firstOrNull { it.isActive }
            ?: files.firstOrNull()
        if (target == null) {
            selectedFilePath = null
            loadedEntries = emptyList()
            hasMoreOlder = false
            nextBeforeOffset = 0L
            totalFileBytes = 0L
            isLoadingPage = false
            return
        }
        selectedFilePath = target.file.absolutePath
        val page = AppLog.readLogPage(
            file = target.file,
            beforeOffset = null,
            maxEntries = LOG_PAGE_BATCH_SIZE,
            levelFilter = levelFilter
        )
        loadedEntries = page.entries
        nextBeforeOffset = page.nextBeforeOffset
        hasMoreOlder = page.hasMoreOlder
        totalFileBytes = page.totalFileBytes
        isLoadingPage = false
        if (scrollToBottom && page.entries.isNotEmpty()) {
            listState.scrollToItem(page.entries.lastIndex)
        }
    }

    // 切换文件 / 切换筛选 / 手动刷新：重置列表并滚到最新尾部
    LaunchedEffect(selectedFilePath, levelFilter, manualRefreshTick) {
        isLoadingPage = loadedEntries.isEmpty()
        reloadTail(scrollToBottom = true)
    }

    // 正在看当前启动会话且已有新日志落盘时，温和刷新尾部（保留用户上翻阅读位置）
    LaunchedEffect(fileRevision) {
        val viewingActive = selectedMeta?.isActive == true || selectedFilePath == null
        if (!viewingActive) return@LaunchedEffect
        delay(220L)
        val wasNearBottom = !listState.canScrollForward
        reloadTail(scrollToBottom = wasNearBottom)
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val topBarContent: @Composable (com.furflix.app.ui.glass.backdrop.Backdrop?) -> Unit = { barBackdrop ->
        HazeTopAppBar(
            title = {
                Column {
                    Text(
                        text = stringResource(R.string.log_viewer_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedMeta != null) {
                        val sizeLabel = if (totalFileBytes <= 0L) {
                            stringResource(R.string.log_viewer_file_size_empty)
                        } else {
                            Formatter.formatShortFileSize(context, totalFileBytes)
                        }
                        Text(
                            text = stringResource(
                                R.string.log_viewer_meta_summary,
                                sizeLabel,
                                loadedEntries.size
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            hazeState = hazeState,
            backdrop = barBackdrop,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            },
            actions = {
                IconButton(onClick = { manualRefreshTick++ }) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.log_viewer_refresh)
                    )
                }
                IconButton(
                    enabled = selectedMeta != null,
                    onClick = {
                        val targetFile = selectedMeta?.file ?: return@IconButton
                        scope.launch {
                            val (text, truncated) = AppLog.readTailForCopy(targetFile)
                            if (text.isBlank()) {
                                Toast.makeText(
                                    context,
                                    emptyToastText,
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@launch
                            }
                            copyToClipboard(context, "FurFlix Logs", text)
                            Toast.makeText(
                                context,
                                if (truncated) copiedTailToastText else copiedToastText,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.log_viewer_copy_logs)
                    )
                }
                IconButton(
                    enabled = selectedMeta != null,
                    onClick = {
                        val targetFile = selectedMeta?.file ?: return@IconButton
                        scope.launch {
                            shareLogFile(
                                context = context,
                                file = targetFile,
                                shareTitle = shareTitleText,
                                shareFailedText = shareFailedText,
                                emptyText = emptyToastText
                            )
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.log_viewer_share_file)
                    )
                }
                IconButton(
                    enabled = selectedMeta != null,
                    onClick = {
                        val meta = selectedMeta ?: return@IconButton
                        if (meta.isActive) {
                            showClearActiveConfirm = true
                        } else {
                            pendingDeleteFile = meta
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = stringResource(R.string.log_viewer_clear)
                    )
                }
            }
        )
    }

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) topBarContent(pageBackdrop)
        }
    ) {
    Scaffold(
        containerColor = if (glassEnabled) Color.Transparent else Color.Black,
        topBar = {
            if (!glassEnabled) topBarContent(null)
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = showJumpToBottom,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (loadedEntries.isNotEmpty()) {
                            scope.launch {
                                listState.animateScrollToItem(loadedEntries.lastIndex)
                            }
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    text = {
                        Text(text = stringResource(R.string.log_viewer_jump_bottom))
                    }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .conditionalHazeSource(hazeState, glassEnabled)
                .then(
                    if (glassEnabled) {
                        Modifier.padding(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 68.dp,
                            bottom = innerPadding.calculateBottomPadding()
                        )
                    } else {
                        Modifier.padding(innerPadding)
                    }
                )
        ) {
            // 1. 日志存储路径卡片（完整展示本地目录 + 一键复制路径 + 打开所在文件夹）
            LogDirectoryCard(
                dirPath = logDirPath,
                onCopyPath = {
                    if (logDirPath.isNotBlank()) {
                        copyToClipboard(context, "FurFlix Log Path", logDirPath)
                        Toast.makeText(
                            context,
                            pathCopiedToastText,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onOpenFolder = {
                    if (logDirPath.isNotBlank()) {
                        openLogFolderSafely(context, logDirPath, folderUnsupportedText)
                    }
                }
            )

            // 2. 多文件按次启动日志选择器（时间倒序 + 文件大小 + 单删 + 一键清空旧日志）
            val oldFilesCount = remember(logFiles) { logFiles.count { !it.isActive } }
            SessionFilesBar(
                files = logFiles,
                selectedFilePath = selectedMeta?.file?.absolutePath,
                oldFilesCount = oldFilesCount,
                onSelectFile = { meta ->
                    if (selectedFilePath != meta.file.absolutePath) {
                        loadedEntries = emptyList()
                        selectedFilePath = meta.file.absolutePath
                    }
                },
                onDeleteFile = { meta ->
                    pendingDeleteFile = meta
                },
                onClearOldLogs = {
                    if (oldFilesCount == 0) {
                        Toast.makeText(
                            context,
                            clearOldNoneToastText,
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        showClearOldConfirm = true
                    }
                }
            )

            // 3. 日志等级筛选栏 + 当前写入等级入口
            LogLevelFilterBar(
                selectedFilter = levelFilter,
                captureLevelLabel = logLevelLabel(currentCaptureLevel.name),
                onSelectFilter = { levelFilter = it },
                onClickCaptureLevel = { showCaptureLevelDialog = true }
            )

            // 4. 日志阅读区（头部按需加载更早块 + LazyColumn 虚拟滚动）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    isLoadingPage -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    selectedMeta == null -> {
                        EmptyLogHint(
                            text = stringResource(R.string.log_viewer_no_files),
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    loadedEntries.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (hasMoreOlder) {
                                OutlinedButton(
                                    enabled = !isLoadingOlder,
                                    onClick = {
                                        val file = selectedMeta.file
                                        scope.launch {
                                            isLoadingOlder = true
                                            val older = AppLog.readLogPage(
                                                file = file,
                                                beforeOffset = nextBeforeOffset,
                                                maxEntries = LOG_PAGE_BATCH_SIZE,
                                                levelFilter = levelFilter
                                            )
                                            loadedEntries = older.entries
                                            nextBeforeOffset = older.nextBeforeOffset
                                            hasMoreOlder = older.hasMoreOlder
                                            totalFileBytes = older.totalFileBytes
                                            isLoadingOlder = false
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.log_viewer_load_older))
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            EmptyLogHint(text = stringResource(R.string.log_viewer_empty))
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 8.dp,
                                bottom = 84.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (hasMoreOlder) {
                                item(key = "__load_older__") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        OutlinedButton(
                                            enabled = !isLoadingOlder,
                                            onClick = {
                                                val file = selectedMeta.file
                                                scope.launch {
                                                    isLoadingOlder = true
                                                    val anchorIdx = listState.firstVisibleItemIndex
                                                    val anchorOffset = listState.firstVisibleItemScrollOffset
                                                    val older = AppLog.readLogPage(
                                                        file = file,
                                                        beforeOffset = nextBeforeOffset,
                                                        maxEntries = LOG_PAGE_BATCH_SIZE,
                                                        levelFilter = levelFilter
                                                    )
                                                    val addedCount = older.entries.size
                                                    if (addedCount > 0) {
                                                        loadedEntries = older.entries + loadedEntries
                                                        // 保持当前阅读视角不跳动
                                                        listState.scrollToItem(
                                                            index = anchorIdx + addedCount,
                                                            scrollOffset = anchorOffset
                                                        )
                                                    }
                                                    nextBeforeOffset = older.nextBeforeOffset
                                                    hasMoreOlder = older.hasMoreOlder
                                                    totalFileBytes = older.totalFileBytes
                                                    isLoadingOlder = false
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            if (isLoadingOlder) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text(stringResource(R.string.log_viewer_load_older))
                                        }
                                    }
                                }
                            }

                            items(
                                items = loadedEntries,
                                key = { entry -> "${entry.id}_${entry.timeMillis}" }
                            ) { entry ->
                                LogEntryCard(entry = entry)
                            }
                        }
                    }
                }
            }
        }
    }
    }

    // 删除单个日志文件确认
    pendingDeleteFile?.let { target ->
        val fileDeletedText = stringResource(R.string.log_viewer_file_deleted, target.name)
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { pendingDeleteFile = null },
            title = { Text(stringResource(R.string.log_viewer_delete_file_title)) },
            text = { Text(stringResource(R.string.log_viewer_delete_file_message, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteFile = null
                        scope.launch {
                            val ok = AppLog.deleteLogFile(target.file)
                            if (ok) {
                                if (selectedFilePath == target.file.absolutePath) {
                                    selectedFilePath = AppLog.activeSessionFile()?.absolutePath
                                    loadedEntries = emptyList()
                                }
                                Toast.makeText(
                                    context,
                                    fileDeletedText,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            manualRefreshTick++
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFF5252))
                ) {
                    Text(stringResource(R.string.log_viewer_delete_file))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFile = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // 一键清空旧日志确认
    if (showClearOldConfirm) {
        val count = logFiles.count { !it.isActive }
        val clearOldDoneText = stringResource(R.string.log_viewer_clear_old_done, count)
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { showClearOldConfirm = false },
            title = { Text(stringResource(R.string.log_viewer_clear_old_title)) },
            text = { Text(stringResource(R.string.log_viewer_clear_old_message, count)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearOldConfirm = false
                        scope.launch {
                            val removed = AppLog.clearOldLogFiles()
                            if (selectedMeta?.isActive != true) {
                                selectedFilePath = AppLog.activeSessionFile()?.absolutePath
                                loadedEntries = emptyList()
                            }
                            val toastText = if (removed == count) {
                                clearOldDoneText
                            } else {
                                formatClearOldDone(context, removed)
                            }
                            Toast.makeText(
                                context,
                                toastText,
                                Toast.LENGTH_SHORT
                            ).show()
                            manualRefreshTick++
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFF5252))
                ) {
                    Text(stringResource(R.string.log_viewer_clear_old))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearOldConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // 清空当前活跃日志文件确认
    if (showClearActiveConfirm) {
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { showClearActiveConfirm = false },
            title = { Text(stringResource(R.string.log_viewer_clear_active_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.log_viewer_clear_active_message,
                        activeFileName.ifBlank { selectedMeta?.name.orEmpty() }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearActiveConfirm = false
                        scope.launch {
                            AppLog.clear()
                            loadedEntries = emptyList()
                            Toast.makeText(
                                context,
                                clearedToastText,
                                Toast.LENGTH_SHORT
                            ).show()
                            manualRefreshTick++
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFF5252))
                ) {
                    Text(stringResource(R.string.log_viewer_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearActiveConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // 快捷调整全局记录级别对话框（同步写入 DataStore）
    if (showCaptureLevelDialog) {
        Dialog(onDismissRequest = { showCaptureLevelDialog = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.settings_logs),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(14.dp))
                    listOf("DEBUG", "INFO", "WARNING", "ERROR", "OFF").forEach { name ->
                        val selected = currentCaptureLevel.name == name
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    scope.launch { repository.saveLogLevel(name) }
                                    AppLog.setLevel(
                                        runCatching { AppLog.Level.valueOf(name) }
                                            .getOrDefault(AppLog.Level.INFO)
                                    )
                                    showCaptureLevelDialog = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    scope.launch { repository.saveLogLevel(name) }
                                    AppLog.setLevel(
                                        runCatching { AppLog.Level.valueOf(name) }
                                            .getOrDefault(AppLog.Level.INFO)
                                    )
                                    showCaptureLevelDialog = false
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = logLevelLabel(name), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogDirectoryCard(
    dirPath: String,
    onCopyPath: () -> Unit,
    onOpenFolder: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.log_viewer_dir_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onCopyPath,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.log_viewer_copy_path),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onOpenFolder,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.log_viewer_open_folder),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(
                    text = dirPath.ifBlank { "-" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SessionFilesBar(
    files: List<LogFileStore.LogFileMeta>,
    selectedFilePath: String?,
    oldFilesCount: Int,
    onSelectFile: (LogFileStore.LogFileMeta) -> Unit,
    onDeleteFile: (LogFileStore.LogFileMeta) -> Unit,
    onClearOldLogs: () -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.log_viewer_files_title, files.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (oldFilesCount > 0) {
                TextButton(
                    onClick = onClearOldLogs,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFFF6E6E),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.log_viewer_clear_old),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFF6E6E)
                    )
                }
            }
        }

        if (files.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(files, key = { it.file.absolutePath }) { meta ->
                    val selected = meta.file.absolutePath == selectedFilePath
                    val sizeText = if (meta.sizeBytes <= 0L) {
                        stringResource(R.string.log_viewer_file_size_empty)
                    } else {
                        Formatter.formatShortFileSize(context, meta.sizeBytes)
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            }
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectFile(meta) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = meta.name,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace
                                        ),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (meta.isActive) {
                                        Spacer(Modifier.width(5.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF2EA043))
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = stringResource(R.string.log_viewer_active_badge),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = Color(0xFF4CAF50)
                                        )
                                    }
                                }
                                Text(
                                    text = sizeText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { onDeleteFile(meta) },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.log_viewer_delete_file),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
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
private fun LogLevelFilterBar(
    selectedFilter: AppLog.Level?,
    captureLevelLabel: String,
    onSelectFilter: (AppLog.Level?) -> Unit,
    onClickCaptureLevel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = selectedFilter == null,
            onClick = { onSelectFilter(null) },
            label = { Text(stringResource(R.string.log_viewer_level_all), fontSize = 12.sp) }
        )
        listOf(
            AppLog.Level.DEBUG to R.string.log_level_debug,
            AppLog.Level.INFO to R.string.log_level_info,
            AppLog.Level.WARNING to R.string.log_level_warning,
            AppLog.Level.ERROR to R.string.log_level_error
        ).forEach { (lvl, labelRes) ->
            FilterChip(
                selected = selectedFilter == lvl,
                onClick = { onSelectFilter(if (selectedFilter == lvl) null else lvl) },
                label = { Text(stringResource(labelRes), fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = levelColor(lvl).copy(alpha = 0.22f),
                    selectedLabelColor = levelColor(lvl)
                )
            )
        }
        Spacer(Modifier.width(4.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClickCaptureLevel)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.log_viewer_recording_level, captureLevelLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LogEntryCard(entry: LogFileStore.ParsedLine) {
    val badgeColor = levelColor(entry.level)
    val shortBadge = when (entry.level) {
        AppLog.Level.DEBUG -> "D"
        AppLog.Level.INFO -> "I"
        AppLog.Level.WARNING -> "W"
        AppLog.Level.ERROR -> "E"
        AppLog.Level.OFF -> "-"
    }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val entryShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidFrostedSurface(shape = entryShape, baseAlpha = 0.54f)
                } else {
                    Modifier
                        .clip(entryShape)
                        .background(Color(0xFF141418))
                        .border(1.dp, Color.White.copy(alpha = 0.06f), entryShape)
                }
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(badgeColor.copy(alpha = 0.18f))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = shortBadge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    ),
                    color = badgeColor
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = entry.timestampText.substringAfter(' '),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                ),
                color = Color(0xFF9E9EA8)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.tag,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = Color(0xFFD0D4E0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        SelectionContainer {
            Text(
                text = entry.message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                ),
                color = Color(0xFFEDEDEF)
            )
        }
    }
}

@Composable
private fun EmptyLogHint(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

private fun levelColor(level: AppLog.Level): Color = when (level) {
    AppLog.Level.DEBUG -> Color(0xFF78909C)
    AppLog.Level.INFO -> Color(0xFF42A5F5)
    AppLog.Level.WARNING -> Color(0xFFFFB74D)
    AppLog.Level.ERROR -> Color(0xFFEF5350)
    AppLog.Level.OFF -> Color(0xFF757575)
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun formatClearOldDone(context: Context, removed: Int): String =
    context.getString(R.string.log_viewer_clear_old_done, removed)

private suspend fun shareLogFile(
    context: Context,
    file: File,
    shareTitle: String,
    shareFailedText: String,
    emptyText: String
) {
    AppLog.flush()
    val authority = "${context.packageName}.fileprovider"
    val fileUri = runCatching { FileProvider.getUriForFile(context, authority, file) }.getOrNull()
    if (fileUri != null) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            putExtra(Intent.EXTRA_STREAM, fileUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, shareTitle)
        runCatching { context.startActivity(chooser) }
            .onFailure {
                Toast.makeText(context, shareFailedText, Toast.LENGTH_SHORT).show()
            }
        return
    }
    // 回落：按尾部纯文本分享
    val (tailText, _) = AppLog.readTailForCopy(file)
    if (tailText.isBlank()) {
        Toast.makeText(context, emptyText, Toast.LENGTH_SHORT).show()
        return
    }
    val fallback = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        putExtra(Intent.EXTRA_TEXT, tailText)
    }
    runCatching {
        context.startActivity(Intent.createChooser(fallback, shareTitle))
    }.onFailure {
        Toast.makeText(context, shareFailedText, Toast.LENGTH_SHORT).show()
    }
}

private fun openLogFolderSafely(
    context: Context,
    dirPath: String,
    unsupportedText: String
) {
    val normalized = dirPath.replace('\\', '/')
    val primaryIdx = normalized.indexOf("/Android/data/")
    if (primaryIdx >= 0) {
        val relPath = normalized.substring(primaryIdx + 1).trimEnd('/')
        val docUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:$relPath"
        )
        val docIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (tryStartActivity(context, docIntent)) return
    }

    val resourceFolderIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.fromFile(File(dirPath)), "resource/folder")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (tryStartActivity(context, resourceFolderIntent)) return

    copyToClipboard(context, "FurFlix Log Path", dirPath)
    Toast.makeText(context, unsupportedText, Toast.LENGTH_LONG).show()
}

private fun tryStartActivity(context: Context, intent: Intent): Boolean {
    return runCatching {
        if (intent.resolveActivity(context.packageManager) != null) {
            context.startActivity(intent)
            true
        } else {
            false
        }
    }.getOrDefault(false)
}
