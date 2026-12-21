package com.furflix.app.ui.screens

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.R
import com.furflix.app.data.download.DownloadFilenameTemplate
import com.furflix.app.data.local.SettingsBackupManager
import com.furflix.app.data.local.SettingsReadResult
import com.furflix.app.data.model.SettingsBackup
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.DownloadFilenameTemplateDialog
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.UserAvatar
import com.furflix.app.ui.glass.LiquidGlassDialogSurface
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LiquidGlassToggle
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.theme.LocalThemeWallpaperState
import com.furflix.app.ui.theme.appCardSurfaceColor
import com.furflix.app.ui.theme.appScreenContainerColor
import com.furflix.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToFilters: () -> Unit,
    onNavigateToRecommendationProfile: () -> Unit = {},
    onNavigateToTranslation: () -> Unit,
    onNavigateToPlaylists: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToStorage: () -> Unit = {},
    onNavigateToLogs: () -> Unit = {},
    viewModel: MainViewModel = viewModel()
) {
    val isLoggedIn by viewModel.isLoggedIn.collectAsState()
    val username by viewModel.username.collectAsState()

    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val scope = rememberCoroutineScope()

    val clipboardLinkEnabled by repository.clipboardLinkEnabledFlow.collectAsState(initial = true)
    val galleryStyleConfig by repository.galleryStyleConfigState.collectAsState()
    val predictiveBackEnabled by repository.predictiveBackEnabledState.collectAsState()
    val edgeSwipeBackEnabled by repository.edgeSwipeBackEnabledState.collectAsState()
    val favoriteDownloadAll by repository.favoriteDownloadAllFlow.collectAsState(initial = false)
    val logLevelName by repository.logLevelFlow.collectAsState(initial = "INFO")
    val downloadMethod by repository.downloadMethodFlow.collectAsState(initial = FurRepository.DOWNLOAD_METHOD_COPY)
    val downloadTemplate by repository.downloadFilenameTemplateFlow.collectAsState(
        initial = DownloadFilenameTemplate.DEFAULT_TEMPLATE
    )
    val downloadWriteMetadata by repository.downloadWriteMetadataFlow.collectAsState(initial = true)
    val downloadOpenTarget by repository.downloadOpenTargetFlow.collectAsState(
        initial = FurRepository.DOWNLOAD_OPEN_SYSTEM
    )

    val downloadPath by viewModel.downloadFolder.collectAsState()
    val displayPath = FurRepository.normalizeDownloadFolder(downloadPath).ifEmpty { "Pictures/FurFlix" }

    var showLogLevelDialog by remember { mutableStateOf(false) }
    var showGalleryStyleDialog by remember { mutableStateOf(false) }
    var showDownloadFolderDialog by remember { mutableStateOf(false) }
    var showDownloadTemplateDialog by remember { mutableStateOf(false) }
    var showDownloadMethodDialog by remember { mutableStateOf(false) }
    var showDownloadOpenTargetDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportIncludeApiKeys by remember { mutableStateOf(false) }
    var pendingImportBackup by remember { mutableStateOf<Pair<SettingsBackup, Int>?>(null) }

    val exportSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val includeSecrets = exportIncludeApiKeys
        scope.launch {
            val result = SettingsBackupManager.exportToUri(context, uri, includeSecrets)
            if (result.isSuccess) {
                showSettingsBackupToast(context, R.string.toast_settings_exported)
            } else {
                showSettingsBackupToast(context, R.string.toast_settings_export_failed)
            }
        }
    }

    val importSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val read = SettingsBackupManager.readFromUri(context, uri)) {
                is SettingsReadResult.Parsed -> {
                    pendingImportBackup = read.backup to read.sectionCount
                }
                SettingsReadResult.InvalidFormat -> {
                    showSettingsBackupToast(context, R.string.toast_settings_import_invalid)
                }
                is SettingsReadResult.UnsupportedVersion -> {
                    showSettingsBackupToast(context, R.string.toast_settings_import_unsupported, read.version)
                }
                SettingsReadResult.TooLarge -> {
                    showSettingsBackupToast(context, R.string.toast_settings_import_too_large)
                }
                SettingsReadResult.IoError -> {
                    showSettingsBackupToast(context, R.string.toast_settings_import_failed)
                }
            }
        }
    }

    val appLocales = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()
    val currentLanguageCode = appLocales[0]?.language
    // 语言锚点恒显母语名(不参与翻译);"zh" 仅作比对键,应用侧实际写入 zh-CN
    val languageNameMap = mapOf("en" to "English", "ru" to "Русский", "uk" to "Українська", "zh" to "中文")
    val currentLanguageName = currentLanguageCode?.let { languageNameMap[it] }
        ?: stringResource(R.string.settings_language_system)

    val hazeState = remember { HazeState() }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_title)) },
                    hazeState = hazeState,
                    backdrop = pageBackdrop,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                )
            }
        }
    ) {
    val hasCustomBackdrop = glassEnabled || LocalThemeWallpaperState.current.hasActiveWallpaper
    Scaffold(
        containerColor = appScreenContainerColor(),
        topBar = {
            if (!glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_title)) },
                    hazeState = hazeState,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                )
            }
        }
    ) { padding ->
        Box(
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
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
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
                // --- Account Hero Card ---
                AccountHeroCard(
                    isLoggedIn = isLoggedIn,
                    username = username,
                    onLoginClick = onNavigateToLogin,
                    onLogoutClick = { viewModel.logout() }
                )

                // --- Group 1: Experience ---
                SettingsSectionHeader(stringResource(R.string.settings_section_experience))
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Default.ColorLens,
                        iconColor = Color(0xFFAB47BC),
                        title = stringResource(R.string.settings_appearance),
                        subtitle = stringResource(R.string.settings_appearance_desc),
                        onClick = onNavigateToAppearance
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.DynamicFeed,
                        iconColor = Color(0xFF1D9BF0),
                        title = stringResource(R.string.settings_gallery_style_title),
                        subtitle = stringResource(
                            R.string.settings_gallery_style_row_subtitle,
                            com.furflix.app.ui.components.galleryStyleSummary(galleryStyleConfig)
                        ),
                        onClick = { showGalleryStyleDialog = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.FilterAlt,
                        iconColor = Color(0xFFFF9800),
                        title = stringResource(R.string.settings_filters_content),
                        subtitle = stringResource(R.string.settings_filters_desc),
                        onClick = onNavigateToFilters
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Insights,
                        iconColor = Color(0xFF00C853),
                        title = stringResource(R.string.settings_user_profile_taste),
                        subtitle = stringResource(R.string.settings_user_profile_taste_desc),
                        onClick = onNavigateToRecommendationProfile
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Translate,
                        iconColor = Color(0xFF00BCD4),
                        title = stringResource(R.string.settings_translation),
                        subtitle = stringResource(R.string.settings_translation_desc),
                        onClick = onNavigateToTranslation
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.QueueMusic,
                        iconColor = Color(0xFF00E5FF),
                        title = stringResource(R.string.playlist_title),
                        subtitle = stringResource(R.string.settings_playlists_desc),
                        onClick = onNavigateToPlaylists
                    )
                }

                // --- Group 2: Downloads & Media ---
                SettingsSectionHeader(stringResource(R.string.settings_section_downloads))
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Default.FolderOpen,
                        iconColor = Color(0xFF4CAF50),
                        title = stringResource(R.string.settings_downloads_folder),
                        subtitle = displayPath,
                        onClick = { showDownloadFolderDialog = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.DriveFileRenameOutline,
                        iconColor = Color(0xFF26C6DA),
                        title = stringResource(R.string.settings_download_template),
                        subtitle = downloadTemplate,
                        onClick = { showDownloadTemplateDialog = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.FileCopy,
                        iconColor = Color(0xFF03A9F4),
                        title = stringResource(R.string.settings_download_method),
                        subtitle = stringResource(
                            if (downloadMethod == FurRepository.DOWNLOAD_METHOD_ORIGINAL) {
                                R.string.settings_download_method_original
                            } else {
                                R.string.settings_download_method_copy
                            }
                        ),
                        onClick = { showDownloadMethodDialog = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Info,
                        iconColor = Color(0xFF7E57C2),
                        title = stringResource(R.string.settings_download_write_metadata),
                        subtitle = stringResource(R.string.settings_download_write_metadata_desc),
                        onClick = { scope.launch { repository.saveDownloadWriteMetadata(!downloadWriteMetadata) } },
                        trailing = {
                            SettingsSwitch(
                                checked = downloadWriteMetadata,
                                onCheckedChange = { checked ->
                                    scope.launch { repository.saveDownloadWriteMetadata(checked) }
                                }
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.OpenInNew,
                        iconColor = Color(0xFFFFB300),
                        title = stringResource(R.string.settings_download_open_target),
                        subtitle = stringResource(
                            if (downloadOpenTarget == FurRepository.DOWNLOAD_OPEN_INAPP) {
                                R.string.settings_download_open_inapp
                            } else {
                                R.string.settings_download_open_system
                            }
                        ),
                        onClick = { showDownloadOpenTargetDialog = true }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Favorite,
                        iconColor = Color(0xFFFF007F),
                        title = stringResource(R.string.settings_fav_download_all),
                        subtitle = stringResource(R.string.settings_fav_download_all_desc),
                        onClick = { scope.launch { repository.saveFavoriteDownloadAll(!favoriteDownloadAll) } },
                        trailing = {
                            SettingsSwitch(
                                checked = favoriteDownloadAll,
                                onCheckedChange = { checked ->
                                    scope.launch { repository.saveFavoriteDownloadAll(checked) }
                                }
                            )
                        }
                    )
                }

                // --- Group 3: System & Diagnostics ---
                SettingsSectionHeader(stringResource(R.string.settings_section_system))
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Default.Language,
                        iconColor = Color(0xFF2196F3),
                        title = stringResource(R.string.settings_language),
                        subtitle = stringResource(R.string.settings_language_desc),
                        onClick = { showLanguageDialog = true },
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = currentLanguageName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.ContentPaste,
                        iconColor = Color(0xFF8BC34A),
                        title = stringResource(R.string.settings_clipboard_link),
                        subtitle = stringResource(R.string.settings_clipboard_link_desc),
                        onClick = { scope.launch { repository.saveClipboardLinkEnabled(!clipboardLinkEnabled) } },
                        trailing = {
                            SettingsSwitch(
                                checked = clipboardLinkEnabled,
                                onCheckedChange = { checked ->
                                    scope.launch { repository.saveClipboardLinkEnabled(checked) }
                                }
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Gesture,
                        iconColor = Color(0xFF42A5F5),
                        title = stringResource(R.string.settings_predictive_back),
                        subtitle = stringResource(R.string.settings_predictive_back_desc),
                        onClick = { scope.launch { repository.savePredictiveBackEnabled(!predictiveBackEnabled) } },
                        trailing = {
                            SettingsSwitch(
                                checked = predictiveBackEnabled,
                                onCheckedChange = { checked ->
                                    scope.launch { repository.savePredictiveBackEnabled(checked) }
                                }
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.SwipeRight,
                        iconColor = Color(0xFF26C6DA),
                        title = stringResource(R.string.settings_edge_swipe_back),
                        subtitle = stringResource(R.string.settings_edge_swipe_back_desc),
                        onClick = { scope.launch { repository.saveEdgeSwipeBackEnabled(!edgeSwipeBackEnabled) } },
                        trailing = {
                            SettingsSwitch(
                                checked = edgeSwipeBackEnabled,
                                onCheckedChange = { checked ->
                                    scope.launch { repository.saveEdgeSwipeBackEnabled(checked) }
                                }
                            )
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.DeleteSweep,
                        iconColor = Color(0xFFFF5252),
                        title = stringResource(R.string.settings_storage_management),
                        subtitle = stringResource(R.string.settings_storage_management_desc),
                        onClick = onNavigateToStorage
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.BugReport,
                        iconColor = Color(0xFF9C27B0),
                        title = stringResource(R.string.settings_logs),
                        subtitle = stringResource(R.string.settings_logs_desc),
                        onClick = { showLogLevelDialog = true },
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = logLevelLabel(logLevelName),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Description,
                        iconColor = Color(0xFF26A69A),
                        title = stringResource(R.string.settings_logs_viewer),
                        subtitle = stringResource(R.string.settings_logs_viewer_desc),
                        onClick = onNavigateToLogs
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.UploadFile,
                        iconColor = Color(0xFF42A5F5),
                        title = stringResource(R.string.settings_backup_export),
                        subtitle = stringResource(R.string.settings_backup_export_desc),
                        onClick = {
                            exportIncludeApiKeys = false
                            showExportDialog = true
                        }
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = Icons.Default.Download,
                        iconColor = Color(0xFF66BB6A),
                        title = stringResource(R.string.settings_backup_import),
                        subtitle = stringResource(R.string.settings_backup_import_desc),
                        onClick = {
                            importSettingsLauncher.launch(
                                arrayOf("application/json", "text/plain", "*/*")
                            )
                        }
                    )
                }

                // --- Group 4: About ---
                SettingsSectionHeader(stringResource(R.string.settings_about))
                AboutHeroCard(onClick = onNavigateToAbout)

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
    }

    if (showGalleryStyleDialog) {
        com.furflix.app.ui.components.GalleryStyleSettingsDialog(
            config = galleryStyleConfig,
            onConfigChange = { next ->
                scope.launch { repository.saveGalleryStyleConfig(next) }
            },
            onDismiss = { showGalleryStyleDialog = false }
        )
    }

    if (showDownloadTemplateDialog) {
        DownloadFilenameTemplateDialog(
            initialTemplate = downloadTemplate,
            baseFolder = displayPath,
            onDismiss = { showDownloadTemplateDialog = false },
            onSave = { newTemplate ->
                scope.launch { repository.saveDownloadFilenameTemplate(newTemplate) }
                showDownloadTemplateDialog = false
            }
        )
    }

    if (showDownloadOpenTargetDialog) {
        Dialog(onDismissRequest = { showDownloadOpenTargetDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.OpenInNew, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                stringResource(R.string.settings_download_open_target),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.settings_download_open_target_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(
                                FurRepository.DOWNLOAD_OPEN_SYSTEM,
                                R.string.settings_download_open_system,
                                Icons.Default.PhotoLibrary
                            ),
                            Triple(
                                FurRepository.DOWNLOAD_OPEN_INAPP,
                                R.string.settings_download_open_inapp,
                                Icons.Default.Pets
                            )
                        ).forEach { (target, titleRes, icon) ->
                            val isSelected = downloadOpenTarget == target
                            val bgColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                                label = "openTargetBg"
                            )
                            val borderColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                label = "openTargetBorder"
                            )
                            val textColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                label = "openTargetText"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(bgColor)
                                    .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                    .clickable {
                                        scope.launch { repository.saveDownloadOpenTarget(target) }
                                        showDownloadOpenTargetDialog = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icon, contentDescription = null, tint = textColor, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    stringResource(titleRes),
                                    color = textColor,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLogLevelDialog) {
        Dialog(onDismissRequest = { showLogLevelDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.BugReport, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_logs),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val levels = listOf("DEBUG", "INFO", "WARNING", "ERROR", "OFF")
                        levels.forEach { name ->
                            val selected = logLevelName == name
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent
                                    )
                                    .clickable {
                                        scope.launch { repository.saveLogLevel(name) }
                                        com.furflix.app.data.log.AppLog.setLevel(
                                            runCatching { com.furflix.app.data.log.AppLog.Level.valueOf(name) }
                                                .getOrDefault(com.furflix.app.data.log.AppLog.Level.INFO)
                                        )
                                        showLogLevelDialog = false
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        scope.launch { repository.saveLogLevel(name) }
                                        com.furflix.app.data.log.AppLog.setLevel(
                                            runCatching { com.furflix.app.data.log.AppLog.Level.valueOf(name) }
                                                .getOrDefault(com.furflix.app.data.log.AppLog.Level.INFO)
                                        )
                                        showLogLevelDialog = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = logLevelLabel(name), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                showLogLevelDialog = false
                                onNavigateToLogs()
                            }
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_logs_viewer))
                        }
                    }
                }
            }
        }
    }

    if (showLanguageDialog) {
        Dialog(onDismissRequest = { showLanguageDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.Language, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_language),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val isSystemSelected = appLocales.isEmpty
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSystemSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSystemSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.Transparent,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                                        androidx.core.os.LocaleListCompat.getEmptyLocaleList()
                                    )
                                    showLanguageDialog = false
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_language_system),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSystemSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSystemSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSystemSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        languageNameMap.forEach { (code, name) ->
                            val isSelected = currentLanguageCode == code
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.Transparent,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        val tag = if (code == "zh") "zh-CN" else code
                                        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                                            androidx.core.os.LocaleListCompat.forLanguageTags(tag)
                                        )
                                        showLanguageDialog = false
                                    }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDownloadMethodDialog) {
        Dialog(onDismissRequest = { showDownloadMethodDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.FileCopy, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_download_method),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            FurRepository.DOWNLOAD_METHOD_COPY to R.string.settings_download_method_copy_desc,
                            FurRepository.DOWNLOAD_METHOD_ORIGINAL to R.string.settings_download_method_original_desc
                        ).forEach { (method, descRes) ->
                            val isSelected = downloadMethod == method
                            val bgColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                                label = "methodBg"
                            )
                            val borderColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                label = "methodBorder"
                            )
                            val textColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                label = "methodText"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bgColor)
                                    .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                                    .clickable {
                                        scope.launch { repository.saveDownloadMethod(method) }
                                        showDownloadMethodDialog = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (method == FurRepository.DOWNLOAD_METHOD_ORIGINAL) {
                                        Icons.Default.Download
                                    } else {
                                        Icons.Default.FileCopy
                                    },
                                    contentDescription = null,
                                    tint = textColor,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(
                                            if (method == FurRepository.DOWNLOAD_METHOD_ORIGINAL) {
                                                R.string.settings_download_method_original
                                            } else {
                                                R.string.settings_download_method_copy
                                            }
                                        ),
                                        color = textColor,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDownloadFolderDialog) {
        val initialBase = when {
            displayPath.startsWith(Environment.DIRECTORY_DOWNLOADS, ignoreCase = true) -> Environment.DIRECTORY_DOWNLOADS
            displayPath.startsWith(Environment.DIRECTORY_DCIM, ignoreCase = true) -> Environment.DIRECTORY_DCIM
            else -> Environment.DIRECTORY_PICTURES
        }
        var selectedBaseDir by remember(displayPath) { mutableStateOf(initialBase) }
        var subfolderName by remember(displayPath) {
            mutableStateOf(if (displayPath.contains("/")) displayPath.substringAfter("/") else "FurFlix")
        }

        Dialog(onDismissRequest = { showDownloadFolderDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.FolderSpecial, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_download_dialog_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        stringResource(R.string.settings_download_base_dir),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Environment.DIRECTORY_PICTURES,
                            Environment.DIRECTORY_DOWNLOADS,
                            Environment.DIRECTORY_DCIM
                        ).forEach { dir ->
                            val isSelected = selectedBaseDir == dir
                            val bgColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                                label = "dirBg"
                            )
                            val borderColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                label = "dirBorder"
                            )
                            val textColor by animateColorAsState(
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                label = "dirText"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(bgColor)
                                    .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                    .clickable { selectedBaseDir = dir }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val icon = when (dir) {
                                    Environment.DIRECTORY_PICTURES -> Icons.Default.Image
                                    Environment.DIRECTORY_DOWNLOADS -> Icons.Default.Download
                                    else -> Icons.Default.CameraAlt
                                }
                                Icon(icon, contentDescription = null, tint = textColor, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    when (dir) {
                                        Environment.DIRECTORY_PICTURES -> stringResource(R.string.settings_download_pictures)
                                        Environment.DIRECTORY_DOWNLOADS -> stringResource(R.string.settings_download_downloads)
                                        else -> stringResource(R.string.settings_download_dcim)
                                    },
                                    color = textColor,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        stringResource(R.string.settings_download_subfolder),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = subfolderName,
                        onValueChange = { subfolderName = it.replace(Regex("[^a-zA-Z0-9_-]"), "") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val effectiveSub = subfolderName.ifEmpty { "FurFlix" }
                    Text(
                        stringResource(R.string.settings_download_path_preview, "$selectedBaseDir/$effectiveSub"),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.settings_download_non_image_note, effectiveSub),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showDownloadFolderDialog = false }) {
                            Text(
                                stringResource(R.string.action_cancel),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val newFolder = "$selectedBaseDir/$effectiveSub"
                                viewModel.setDownloadFolder(newFolder)
                                showDownloadFolderDialog = false
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }

    if (showExportDialog) {
        Dialog(onDismissRequest = { showExportDialog = false }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.UploadFile, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_backup_export_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        stringResource(R.string.settings_backup_export_msg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { exportIncludeApiKeys = !exportIncludeApiKeys }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_backup_include_keys),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.settings_backup_include_keys_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        SettingsSwitch(
                            checked = exportIncludeApiKeys,
                            onCheckedChange = { exportIncludeApiKeys = it }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showExportDialog = false }) {
                            Text(
                                stringResource(R.string.action_cancel),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                showExportDialog = false
                                exportSettingsLauncher.launch(SettingsBackupManager.defaultExportFilename())
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.settings_backup_export_confirm))
                        }
                    }
                }
            }
        }
    }

    pendingImportBackup?.let { (backup, sectionCount) ->
        Dialog(onDismissRequest = { pendingImportBackup = null }) {
            SettingsDialogSurface {
                Column(modifier = Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DialogIconTile(icon = Icons.Default.Download, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            stringResource(R.string.settings_backup_import_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        stringResource(R.string.settings_backup_import_msg, sectionCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (backup.exportedAt.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.settings_backup_import_meta, backup.exportedAt),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(
                            if (backup.containsTranslationSecrets()) {
                                R.string.settings_backup_import_has_keys
                            } else {
                                R.string.settings_backup_import_no_keys
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (backup.containsTranslationSecrets()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { pendingImportBackup = null }) {
                            Text(
                                stringResource(R.string.action_cancel),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                pendingImportBackup = null
                                scope.launch {
                                    val result = SettingsBackupManager.applyBackup(context, backup)
                                    if (result.isSuccess) {
                                        viewModel.refreshProfileInsight()
                                        showSettingsBackupToast(
                                            context,
                                            R.string.toast_settings_imported,
                                            sectionCount
                                        )
                                        result.getOrNull()?.let { localeTag ->
                                            SettingsBackupManager.applyLocaleOnMain(localeTag)
                                        }
                                    } else {
                                        showSettingsBackupToast(context, R.string.toast_settings_import_failed)
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.settings_backup_import_confirm))
                        }
                    }
                }
            }
        }
    }
}

private fun showSettingsBackupToast(context: Context, @StringRes resId: Int, vararg args: Any) {
    val msg = if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

@Composable
private fun AccountHeroCard(
    isLoggedIn: Boolean,
    username: String,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(22.dp) else 22.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 22.dp) else Modifier)
            .then(if (!isLoggedIn) Modifier.clickable(onClick = onLoginClick) else Modifier),
        shape = shape,
        color = if (glassEnabled) Color.Transparent else appCardSurfaceColor(),
        border = if (glassEnabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLoggedIn && username.isNotBlank() && !username.contains(" ")) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.5.dp, primary.copy(alpha = 0.55f), CircleShape)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    UserAvatar(
                        url = FurAffinityScraper.resolveAvatarUrl("", username),
                        contentDescription = stringResource(R.string.cd_avatar_of, username),
                        size = 44.dp
                    )
                }
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .border(width = 1.5.dp, color = primary.copy(alpha = 0.5f), shape = CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                if (isLoggedIn) {
                    SelectionContainer {
                        Text(
                            text = username,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_not_logged_in),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                if (isLoggedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF2EA043))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_account_connected),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF2EA043)
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.settings_login_to_furaffinity),
                        style = MaterialTheme.typography.bodyMedium,
                        color = primary
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isLoggedIn) {
                IconButton(
                    onClick = onLogoutClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF5252).copy(alpha = 0.08f))
                        .border(1.dp, Color(0xFFFF5252).copy(alpha = 0.22f), CircleShape)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Logout,
                        contentDescription = stringResource(R.string.cd_logout),
                        tint = Color(0xFFFF5252),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsSectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
internal fun SettingsGroupCard(content: @Composable ColumnScope.() -> Unit) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(22.dp) else 22.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 22.dp) else Modifier),
        shape = shape,
        color = if (glassEnabled) Color.Transparent else appCardSurfaceColor(),
        border = if (glassEnabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 70.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    )
}

@Composable
private fun DialogIconTile(icon: ImageVector, color: Color) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.26f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun AboutHeroCard(onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(22.dp) else 22.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 22.dp) else Modifier),
        shape = shape,
        color = if (glassEnabled) Color.Transparent else appCardSurfaceColor(),
        border = if (glassEnabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(primary.copy(alpha = 0.14f))
                    .border(1.dp, primary.copy(alpha = 0.28f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Pets, contentDescription = null, tint = primary, modifier = Modifier.size(26.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "FurFlix",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    stringResource(R.string.settings_about_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    if (LocalLiquidGlassConfig.current.enabled) {
        LiquidGlassToggle(checked = checked, onCheckedChange = onCheckedChange)
    } else {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(21.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** 日志级别名 → 本地化标签（设置行 trailing 与五档对话框共用）。 */
@Composable
fun logLevelLabel(name: String): String = when (name) {
    "DEBUG" -> stringResource(R.string.log_level_debug)
    "WARNING" -> stringResource(R.string.log_level_warning)
    "ERROR" -> stringResource(R.string.log_level_error)
    "OFF" -> stringResource(R.string.log_level_off)
    else -> stringResource(R.string.log_level_info)
}

@Composable
internal fun SettingsDialogSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    if (glassEnabled) {
        LiquidGlassDialogSurface(modifier = modifier.fillMaxWidth()) {
            content()
        }
    } else {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}
