package com.furay.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.furay.app.R
import com.furay.app.data.model.Submission
import com.furay.app.data.repository.FurRepository
import com.furay.app.ui.glass.LiquidGlassSlider
import com.furay.app.ui.theme.AppWallpaperBackdrop
import com.furay.app.ui.theme.LocalThemeWallpaperState
import com.furay.app.ui.theme.ThemeAccentSource
import com.furay.app.ui.theme.ThemeConfig
import com.furay.app.ui.theme.WallpaperManagerStore
import com.furay.app.ui.theme.WallpaperMode
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Appearance → Theme → Background wallpaper configuration block:
 * supports none, import from favorites, device system wallpaper, custom image, solid color,
 * live preview, and wallpaper opacity adjustment.
 */
@Composable
internal fun WallpaperSettingsSection(
    repository: FurRepository,
    themeConfig: ThemeConfig,
    glassEnabled: Boolean,
    initialFavoritesProvider: () -> List<Submission>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wallpaperState = LocalThemeWallpaperState.current

    val importFailedMsg = stringResource(R.string.theme_wallpaper_import_failed)
    val importSuccessMsg = stringResource(R.string.theme_wallpaper_updated)

    var isImportingWallpaper by remember { mutableStateOf(false) }
    var showFavoritePicker by remember { mutableStateOf(false) }
    var showSolidColorPicker by remember { mutableStateOf(false) }

    val pickCustomWallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImportingWallpaper = true
        scope.launch {
            val result = WallpaperManagerStore.importFromUri(context, uri)
            isImportingWallpaper = false
            if (result.isSuccess) {
                repository.saveThemeConfig(
                    themeConfig.copy(
                        wallpaperMode = WallpaperMode.CUSTOM_IMAGE,
                        wallpaperRevision = System.currentTimeMillis()
                    )
                )
                Toast.makeText(context, importSuccessMsg, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, importFailedMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val requestWallpaperPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        scope.launch {
            repository.saveThemeConfig(
                themeConfig.copy(
                    wallpaperMode = WallpaperMode.SYSTEM,
                    wallpaperRevision = System.currentTimeMillis()
                )
            )
        }
    }

    fun selectSystemWallpaper() {
        val hasLiveWallpaper = runCatching {
            android.app.WallpaperManager.getInstance(context.applicationContext).wallpaperInfo != null
        }.getOrDefault(false)
        val needsLegacyPerm = !WallpaperManagerStore.shouldUseWindowWallpaperDirectly(
            sdkInt = Build.VERSION.SDK_INT,
            hasLiveWallpaper = hasLiveWallpaper
        ) && ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) != PackageManager.PERMISSION_GRANTED
        if (needsLegacyPerm) {
            requestWallpaperPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            scope.launch {
                repository.saveThemeConfig(
                    themeConfig.copy(
                        wallpaperMode = WallpaperMode.SYSTEM,
                        wallpaperRevision = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun launchCustomImagePicker() {
        pickCustomWallpaperLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun clearWallpaper() {
        scope.launch {
            val nextAccent = if (themeConfig.accentSource == ThemeAccentSource.APP_WALLPAPER) {
                ThemeAccentSource.PRESET
            } else {
                themeConfig.accentSource
            }
            repository.saveThemeConfig(
                themeConfig.copy(
                    wallpaperMode = WallpaperMode.NONE,
                    accentSource = nextAccent
                )
            )
        }
    }

    val wallpaperSubtitle = when (themeConfig.wallpaperMode) {
        WallpaperMode.NONE -> stringResource(R.string.theme_wallpaper_none)
        WallpaperMode.SOLID_COLOR -> stringResource(
            R.string.theme_wallpaper_solid_summary,
            ThemeConfig.formatHexRgb(themeConfig.wallpaperSolidColorArgb)
        )
        WallpaperMode.SYSTEM -> stringResource(R.string.theme_wallpaper_system)
        WallpaperMode.CUSTOM_IMAGE -> stringResource(R.string.theme_wallpaper_custom)
        WallpaperMode.FAVORITE_IMAGE -> {
            val label = themeConfig.wallpaperFavoriteTitle.ifBlank {
                if (themeConfig.wallpaperFavoriteId.isNotBlank()) "#${themeConfig.wallpaperFavoriteId}" else ""
            }
            if (label.isNotEmpty()) {
                stringResource(R.string.theme_wallpaper_favorite_summary, label)
            } else {
                stringResource(R.string.theme_wallpaper_favorite)
            }
        }
    }

    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearanceOptionHeader(
            icon = Icons.Default.Wallpaper,
            iconColor = Color(0xFF26A69A),
            title = stringResource(R.string.theme_wallpaper_title),
            subtitle = wallpaperSubtitle
        )

        val wallpaperOptions = listOf(
            Triple(WallpaperMode.NONE, R.string.theme_wallpaper_none, Icons.Default.Block),
            Triple(WallpaperMode.FAVORITE_IMAGE, R.string.theme_wallpaper_favorite, Icons.Default.Favorite),
            Triple(WallpaperMode.SYSTEM, R.string.theme_wallpaper_system, Icons.Default.Smartphone),
            Triple(WallpaperMode.CUSTOM_IMAGE, R.string.theme_wallpaper_custom, Icons.Default.PhotoLibrary),
            Triple(WallpaperMode.SOLID_COLOR, R.string.theme_wallpaper_solid, Icons.Default.FormatColorFill)
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(wallpaperOptions) { (mode, labelRes, icon) ->
                SelectableIconChip(
                    label = stringResource(labelRes),
                    icon = icon,
                    selected = themeConfig.wallpaperMode == mode,
                    onClick = {
                        when (mode) {
                            WallpaperMode.NONE -> clearWallpaper()
                            WallpaperMode.SOLID_COLOR -> scope.launch {
                                repository.saveThemeConfig(
                                    themeConfig.copy(wallpaperMode = WallpaperMode.SOLID_COLOR)
                                )
                            }
                            WallpaperMode.SYSTEM -> selectSystemWallpaper()
                            WallpaperMode.CUSTOM_IMAGE -> launchCustomImagePicker()
                            WallpaperMode.FAVORITE_IMAGE -> showFavoritePicker = true
                        }
                    }
                )
            }
        }

        if (isImportingWallpaper) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.theme_wallpaper_importing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(visible = themeConfig.wallpaperMode != WallpaperMode.NONE) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(14.dp)
                        )
                ) {
                    AppWallpaperBackdrop(
                        modifier = Modifier.fillMaxSize(),
                        state = wallpaperState,
                        previewFallbackForWindowWallpaper = true
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f),
                            border = BorderStroke(
                                0.5.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        ) {
                            Text(
                                text = "Furay",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val actionIcon = when (themeConfig.wallpaperMode) {
                                WallpaperMode.CUSTOM_IMAGE -> Icons.Default.PhotoLibrary
                                WallpaperMode.FAVORITE_IMAGE -> Icons.Default.Favorite
                                WallpaperMode.SYSTEM -> Icons.Default.Refresh
                                WallpaperMode.SOLID_COLOR -> Icons.Default.Colorize
                                WallpaperMode.NONE -> null
                            }
                            if (actionIcon != null) {
                                WallpaperPreviewActionButton(
                                    icon = actionIcon,
                                    contentDescription = stringResource(R.string.theme_wallpaper_change),
                                    onClick = {
                                        when (themeConfig.wallpaperMode) {
                                            WallpaperMode.CUSTOM_IMAGE -> launchCustomImagePicker()
                                            WallpaperMode.FAVORITE_IMAGE -> showFavoritePicker = true
                                            WallpaperMode.SYSTEM -> selectSystemWallpaper()
                                            WallpaperMode.SOLID_COLOR -> showSolidColorPicker = true
                                            WallpaperMode.NONE -> Unit
                                        }
                                    }
                                )
                            }
                            WallpaperPreviewActionButton(
                                icon = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.theme_wallpaper_clear),
                                onClick = ::clearWallpaper
                            )
                        }
                    }
                }

                if (themeConfig.wallpaperMode == WallpaperMode.SOLID_COLOR) {
                    SolidWallpaperSwatchesRow(
                        selectedArgb = themeConfig.wallpaperSolidColorArgb,
                        onSelectSwatch = { argb ->
                            scope.launch {
                                repository.saveThemeConfig(themeConfig.copy(wallpaperSolidColorArgb = argb))
                            }
                        },
                        onOpenPicker = { showSolidColorPicker = true }
                    )
                }

                if (themeConfig.wallpaperMode == WallpaperMode.SYSTEM && wallpaperState.useWindowWallpaper) {
                    Text(
                        text = stringResource(R.string.theme_wallpaper_system_window_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                var pendingOpacity by remember(themeConfig.wallpaperMode, themeConfig.wallpaperRevision) {
                    mutableFloatStateOf(themeConfig.wallpaperOpacity)
                }
                LaunchedEffect(themeConfig.wallpaperOpacity) {
                    if (abs(pendingOpacity - themeConfig.wallpaperOpacity) > 0.02f) {
                        pendingOpacity = themeConfig.wallpaperOpacity
                    }
                }
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Opacity,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.theme_wallpaper_opacity),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${(pendingOpacity * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (glassEnabled) {
                        LiquidGlassSlider(
                            value = pendingOpacity,
                            onValueChange = { v ->
                                pendingOpacity = v
                                repository.previewThemeConfig(themeConfig.copy(wallpaperOpacity = v))
                            },
                            onValueChangeFinished = {
                                scope.launch {
                                    repository.saveThemeConfig(themeConfig.copy(wallpaperOpacity = pendingOpacity))
                                }
                            },
                            valueRange = 0f..1f
                        )
                    } else {
                        Slider(
                            value = pendingOpacity,
                            onValueChange = { v ->
                                pendingOpacity = v
                                repository.previewThemeConfig(themeConfig.copy(wallpaperOpacity = v))
                            },
                            onValueChangeFinished = {
                                scope.launch {
                                    repository.saveThemeConfig(themeConfig.copy(wallpaperOpacity = pendingOpacity))
                                }
                            },
                            valueRange = 0f..1f
                        )
                    }
                }
            }
        }
    }

    if (showFavoritePicker) {
        val seeded = remember { initialFavoritesProvider() }
        FavoriteWallpaperPickerDialog(
            repository = repository,
            initialFavorites = seeded,
            onDismiss = { showFavoritePicker = false },
            onImported = { submission ->
                showFavoritePicker = false
                scope.launch {
                    repository.saveThemeConfig(
                        themeConfig.copy(
                            wallpaperMode = WallpaperMode.FAVORITE_IMAGE,
                            wallpaperRevision = System.currentTimeMillis(),
                            wallpaperFavoriteId = submission.id,
                            wallpaperFavoriteTitle = submission.title
                        )
                    )
                    Toast.makeText(context, importSuccessMsg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showSolidColorPicker) {
        ThemeColorPickerDialog(
            titleRes = R.string.theme_wallpaper_solid_pick,
            initialArgb = themeConfig.wallpaperSolidColorArgb,
            swatches = ThemeConfig.SOLID_WALLPAPER_SWATCHES,
            onDismiss = { showSolidColorPicker = false },
            onConfirm = { argb ->
                showSolidColorPicker = false
                scope.launch {
                    repository.saveThemeConfig(
                        themeConfig.copy(
                            wallpaperMode = WallpaperMode.SOLID_COLOR,
                            wallpaperSolidColorArgb = argb
                        )
                    )
                }
            }
        )
    }
}

@Composable
private fun WallpaperPreviewActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.52f),
        modifier = Modifier
            .size(32.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SolidWallpaperSwatchesRow(
    selectedArgb: Long,
    onSelectSwatch: (Long) -> Unit,
    onOpenPicker: () -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(ThemeConfig.SOLID_WALLPAPER_SWATCHES) { swatch ->
            val clean = ThemeConfig.forceOpaqueArgb(swatch)
            val selected = clean == selectedArgb
            val color = Color(clean)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        },
                        shape = CircleShape
                    )
                    .clickable { onSelectSwatch(clean) },
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (color.luminance() > 0.45f) Color.Black else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        item {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        CircleShape
                    )
                    .clickable(onClick = onOpenPicker),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Colorize,
                    contentDescription = stringResource(R.string.theme_color_custom_pick),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SelectableIconChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val bgColor by animateColorAsState(
        targetValue = if (selected) primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
        label = "chipBorder"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) primary else MaterialTheme.colorScheme.onSurface,
        label = "chipContent"
    )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
