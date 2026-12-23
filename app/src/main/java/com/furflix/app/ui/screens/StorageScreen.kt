package com.furflix.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.R
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.translate.data.TranslationCache
import com.furflix.app.ui.components.HazeTopAppBar
import androidx.compose.ui.window.Dialog
import com.furflix.app.ui.glass.LiquidGlassDialogSurface
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.theme.formatBytes
import com.furflix.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 存储透明化子屏：分项列出本地占用（图片缓存 / 翻译缓存 / 搜索历史 /
 * 已看帖子统计 / 内置标签数据库）并支持分项清理。
 * 本地没有 Room/SQLite 业务库（TagsDatabase 是内置只读 FTS 词库），
 * 所以不存在"重建索引"一说，最大项就是各缓存。
 */
@Composable
fun StorageScreen(
    onBack: () -> Unit,
    onNavigateToDownloads: () -> Unit = {},
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val scope = rememberCoroutineScope()

    val cacheSize by viewModel.cacheSize.collectAsState()
    val isClearingCache by viewModel.isClearingCache.collectAsState()
    val cardStats by viewModel.cardStats.collectAsState()
    val recentSearches by repository.recentSearchesFlow.collectAsState(initial = emptyList())

    val translationCache = remember { TranslationCache.getInstance(context) }
    var translationEpoch by remember { mutableIntStateOf(0) }
    var translationStats by remember { mutableStateOf(0 to 0) }
    LaunchedEffect(translationEpoch) {
        translationStats = translationCache.stats()
    }

    var tagDbBytes by remember { mutableLongStateOf(-1L) }
    var historyDbEpoch by remember { mutableIntStateOf(0) }
    var historyDbBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val dbFile = context.getDatabasePath("tags_fur_v5.db")
            tagDbBytes = if (dbFile.exists()) dbFile.length() else 0L
        }
    }
    LaunchedEffect(historyDbEpoch, cardStats.size) {
        withContext(Dispatchers.IO) {
            historyDbBytes = com.furflix.app.data.local.db.StorageBudgetManager.historyDbBytes(context)
        }
    }

    // 本地缓存上限：图片磁盘缓存的存储配额（Coil LRU 配额内自动末尾淘汰）
    val cacheLimit by repository.imageCacheLimitFlow.collectAsState(
        initial = FurRepository.IMAGE_CACHE_LIMIT_DEFAULT
    )
    var showCacheLimitDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshCacheSize() }

    // Toast 文案在组合期解析（LocalContext.getString 非配置感知，lint 会报错）
    val translationClearedText = stringResource(R.string.translation_cache_cleared)
    val historyClearedText = stringResource(R.string.storage_history_cleared)
    val browseDataClearedText = stringResource(R.string.storage_browse_data_cleared)

    val hazeState = remember { HazeState() }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_storage)) },
                    hazeState = hazeState,
                    backdrop = pageBackdrop,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    actions = {
                        IconButton(onClick = onNavigateToDownloads) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.storage_open_downloads),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            }
        }
    ) {
    Scaffold(
        containerColor = com.furflix.app.ui.theme.appScreenContainerColor(),
        topBar = {
            if (!glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_storage)) },
                    hazeState = hazeState,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    actions = {
                        IconButton(onClick = onNavigateToDownloads) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.storage_open_downloads),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            }
        }
    ) { padding ->
        val hasCustomBackdrop = glassEnabled || com.furflix.app.ui.theme.LocalThemeWallpaperState.current.hasActiveWallpaper
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    when {
                        glassEnabled -> Modifier
                        hasCustomBackdrop -> Modifier.padding(padding)
                        else -> Modifier.padding(padding).background(MaterialTheme.colorScheme.background)
                    }
                )
                .conditionalHazeSource(hazeState, glassEnabled)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (glassEnabled) {
                        WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
                    } else {
                        8.dp
                    },
                    bottom = if (glassEnabled) padding.calculateBottomPadding() + 8.dp else 8.dp
                )
        ) {
            SettingsSectionHeader(stringResource(R.string.settings_storage))
            SettingsGroupCard {
                SettingsRow(
                    icon = Icons.Default.Download,
                    iconColor = MaterialTheme.colorScheme.primary,
                    title = stringResource(R.string.storage_open_downloads),
                    subtitle = stringResource(R.string.storage_open_downloads_desc),
                    onClick = onNavigateToDownloads
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.DataUsage,
                    iconColor = Color(0xFF8BC34A),
                    title = stringResource(R.string.settings_cache_limit),
                    subtitle = if (cacheLimit == FurRepository.IMAGE_CACHE_LIMIT_DEFAULT) {
                        stringResource(R.string.settings_cache_limit_auto)
                    } else {
                        stringResource(R.string.settings_cache_limit_value, formatBytes(cacheLimit))
                    },
                    onClick = { showCacheLimitDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.DeleteSweep,
                    iconColor = Color(0xFFFF5252),
                    title = stringResource(R.string.settings_image_cache),
                    subtitle = if (isClearingCache) stringResource(R.string.settings_clearing) else cacheSize,
                    onClick = { viewModel.clearImageCache() },
                    trailing = {
                        if (isClearingCache) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Cached,
                    iconColor = Color(0xFF00BCD4),
                    title = stringResource(R.string.translation_cache),
                    subtitle = stringResource(R.string.translation_cache_stats, translationStats.first, formatBytes(translationStats.second.toLong())),
                    onClick = {
                        scope.launch {
                            translationCache.clear()
                            translationEpoch++
                            Toast.makeText(context, translationClearedText, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.History,
                    iconColor = Color(0xFF2196F3),
                    title = stringResource(R.string.storage_search_history),
                    subtitle = stringResource(R.string.storage_entries_count, recentSearches.size),
                    onClick = {
                        scope.launch {
                            repository.saveRecentSearches(emptyList())
                            Toast.makeText(context, historyClearedText, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.BarChart,
                    iconColor = Color(0xFFFF9800),
                    title = stringResource(R.string.storage_browse_data),
                    subtitle = stringResource(
                        R.string.translation_cache_stats,
                        cardStats.size,
                        formatBytes(historyDbBytes.coerceAtLeast(0L))
                    ),
                    onClick = {
                        viewModel.clearCardStats()
                        historyDbEpoch++
                        Toast.makeText(context, browseDataClearedText, Toast.LENGTH_SHORT).show()
                    }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Storage,
                    iconColor = Color(0xFF9E9E9E),
                    title = stringResource(R.string.storage_tag_database),
                    subtitle = formatBytes(tagDbBytes.coerceAtLeast(0L)),
                    onClick = {}
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.storage_clear_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
                lineHeight = 18.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
    }

    if (showCacheLimitDialog) {
        val limitChoices = buildList {
            add(FurRepository.IMAGE_CACHE_LIMIT_DEFAULT to stringResource(R.string.settings_cache_limit_auto))
            addAll(FurRepository.IMAGE_CACHE_LIMIT_CHOICES.map { bytes ->
                bytes to formatBytes(bytes)
            })
        }
        if (glassEnabled) {
            Dialog(onDismissRequest = { showCacheLimitDialog = false }) {
                LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = stringResource(R.string.settings_cache_limit),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(12.dp))
                        limitChoices.forEach { (bytes, label) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showCacheLimitDialog = false
                                        if (bytes != cacheLimit) {
                                            scope.launch {
                                                repository.saveImageCacheLimit(bytes)
                                                com.furflix.app.ui.components.ImageLoaderFactory.diskCacheLimitBytes = bytes
                                                viewModel.clearImageCache()
                                                com.furflix.app.data.local.db.StorageBudgetManager.enforceBudgetIfNeeded(
                                                    context,
                                                    force = true,
                                                    configuredLimitOverride = bytes
                                                )
                                                historyDbEpoch++
                                            }
                                        }
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                RadioButton(selected = bytes == cacheLimit, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (bytes == cacheLimit) FontWeight.SemiBold else FontWeight.Normal,
                                    color = Color.White
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_cache_limit_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.68f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { showCacheLimitDialog = false }) {
                                Text(stringResource(R.string.action_cancel), color = Color.White.copy(alpha = 0.78f))
                            }
                        }
                    }
                }
            }
        } else {
            AlertDialog(
                onDismissRequest = { showCacheLimitDialog = false },
                title = { Text(stringResource(R.string.settings_cache_limit)) },
                text = {
                    Column {
                        limitChoices.forEach { (bytes, label) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showCacheLimitDialog = false
                                        if (bytes != cacheLimit) {
                                            scope.launch {
                                                repository.saveImageCacheLimit(bytes)
                                                com.furflix.app.ui.components.ImageLoaderFactory.diskCacheLimitBytes = bytes
                                                viewModel.clearImageCache()
                                                com.furflix.app.data.local.db.StorageBudgetManager.enforceBudgetIfNeeded(
                                                    context,
                                                    force = true,
                                                    configuredLimitOverride = bytes
                                                )
                                                historyDbEpoch++
                                            }
                                        }
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                RadioButton(
                                    selected = bytes == cacheLimit,
                                    onClick = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (bytes == cacheLimit) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_cache_limit_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCacheLimitDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }
}
