package com.furflix.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LensBlur
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furflix.app.R
import com.furflix.app.data.model.GalleryViewMode
import com.furflix.app.data.remote.DynamicThumbnail
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.ImageLoaderFactory
import com.furflix.app.ui.glass.LiquidGlassConfig
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LiquidGlassSegmentedControl
import com.furflix.app.ui.glass.LiquidGlassSlider
import com.furflix.app.ui.glass.LiquidGlassToggle
import com.furflix.app.ui.glass.LocalGlassAccent
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.ui.theme.AppIcon
import com.furflix.app.ui.theme.ThemePreference
import com.furflix.app.utils.IconManager
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun AppearanceSettingsScreen(
    onBack: () -> Unit,
    onNavigateToLiquidGlass: () -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val scope = rememberCoroutineScope()

    val themePref by repository.themeFlow.collectAsState(initial = ThemePreference.DEFAULT)
    val liquidGlassConfig by repository.liquidGlassConfigState.collectAsState()
    val glassEnabled = liquidGlassConfig.enabled
    val appIcon by repository.appIconFlow.collectAsState(initial = AppIcon.DARK)
    val persistedViewMode by repository.viewModeState.collectAsState()
    val gridColumnsPref by repository.gridColumnsState.collectAsState()
    val thumbnailQuality by repository.thumbnailQualityFlow.collectAsState(initial = 0)
    val detailImageQuality by repository.detailImageQualityFlow.collectAsState(initial = FurRepository.DETAIL_QUALITY_AUTO)
    val imageInterpolation by repository.imageInterpolationFlow.collectAsState(
        initial = FurRepository.IMAGE_INTERPOLATION_AUTO
    )
    val imageFidelity by repository.imageFidelityFlow.collectAsState(initial = false)
    val fidelityThumbnails by repository.imageFidelityThumbnailsFlow.collectAsState(initial = false)
    val detailLayoutPref by repository.detailLayoutFlow.collectAsState(initial = FurRepository.DETAIL_LAYOUT_AUTO)
    val detailSplit by repository.detailSplitFlow.collectAsState(initial = FurRepository.DETAIL_SPLIT_DEFAULT)
    val textScale by repository.textScaleFlow.collectAsState(initial = 1f)
    val autoHideBars by repository.hideBarsOnScrollFlow.collectAsState(initial = true)
    val hideBottomBarLabels by repository.hideBottomBarLabelsState.collectAsState()
    val rememberTimeline by repository.rememberTimelinePositionState.collectAsState()
    val defaultTab by repository.defaultTabFlow.collectAsState(initial = 0)
    val splashBannerRefresh by repository.splashBannerRefreshFlow.collectAsState(initial = true)
    val splashBannerLandscapeTop by repository.splashBannerLandscapeTopFlow.collectAsState(initial = true)
    val splashBannerPortraitRight by repository.splashBannerPortraitRightFlow.collectAsState(initial = false)
    val bannerSource by repository.watchlistBannerSourceFlow.collectAsState(
        initial = FurRepository.WATCHLIST_BANNER_SOURCE_BANNER
    )
    val savedBlur by repository.watchlistBannerBlurFlow.collectAsState(initial = 0f)

    var pendingViewMode by remember { mutableStateOf<GalleryViewMode?>(null) }
    val viewMode = pendingViewMode ?: persistedViewMode
    LaunchedEffect(persistedViewMode) {
        if (pendingViewMode == persistedViewMode) pendingViewMode = null
    }

    val hazeState = remember { HazeState() }
    var pendingIconChange by remember { mutableStateOf<AppIcon?>(null) }

    pendingIconChange?.let { newIcon ->
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { pendingIconChange = null },
            title = { Text(stringResource(R.string.settings_app_icon)) },
            text = { Text(stringResource(R.string.settings_app_icon_restart_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingIconChange = null
                    scope.launch {
                        repository.saveAppIcon(newIcon)
                        val activity = context.findActivity()
                        if (activity != null) {
                            IconManager.applyIconAndRestart(activity, newIcon)
                        }
                    }
                }) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingIconChange = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    LiquidGlassScreenHost(
        overlay = { pageBackdrop ->
            if (glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_appearance)) },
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
    Scaffold(
        containerColor = if (glassEnabled) Color.Transparent else Color.Black,
        topBar = {
            if (!glassEnabled) {
                HazeTopAppBar(
                    title = { Text(stringResource(R.string.settings_appearance)) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (glassEnabled) Modifier else Modifier.padding(padding).background(Color.Black))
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
                    bottom = if (glassEnabled) {
                        padding.calculateBottomPadding() + 8.dp
                    } else {
                        8.dp
                    }
                )
        ) {
            // ── 1. 主题与字体 ──────────────────────────────────────────────────────
            SettingsSectionHeader(stringResource(R.string.settings_appearance_section_theme))
            SettingsGroupCard {
                // 界面视觉风格：经典深色 / iOS 26 液态玻璃（可选）
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.LensBlur,
                        iconColor = Color(0xFF00D4FF),
                        title = stringResource(R.string.settings_theme_style),
                        subtitle = if (glassEnabled) {
                            stringResource(R.string.settings_theme_style_liquid_glass_desc)
                        } else {
                            stringResource(R.string.settings_theme_style_classic_desc)
                        }
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_theme_style_classic) to false,
                            stringResource(R.string.settings_theme_style_liquid_glass) to true
                        ),
                        selected = glassEnabled,
                        onSelect = { enableGlass ->
                            scope.launch {
                                repository.saveLiquidGlassConfig(
                                    liquidGlassConfig.copy(enabled = enableGlass)
                                )
                            }
                        }
                    )
                    AnimatedVisibility(visible = glassEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val activePreset = liquidGlassConfig.detectPreset()
                            val presetSummary = stringResource(
                                R.string.settings_liquid_glass_summary,
                                stringResource(presetLabelRes(activePreset)),
                                (liquidGlassConfig.refraction * 100f).roundToInt(),
                                (liquidGlassConfig.blur * 100f).roundToInt()
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LocalGlassAccent.current.copy(alpha = 0.14f))
                                    .clickable(onClick = onNavigateToLiquidGlass)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = LocalGlassAccent.current,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_liquid_glass_customize),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = presetSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = LocalGlassAccent.current,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                CardInnerDivider()

                // 主题色
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.ColorLens,
                        iconColor = Color(0xFFAB47BC),
                        title = stringResource(R.string.settings_theme),
                        subtitle = stringResource(themePref.titleRes)
                    )
                    val listState = rememberLazyListState()
                    LaunchedEffect(themePref) {
                        val index = ThemePreference.entries.indexOf(themePref)
                        if (index != -1) listState.animateScrollToItem(maxOf(0, index - 1))
                    }
                    LazyRow(
                        state = listState,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(ThemePreference.entries.toTypedArray()) { theme ->
                            val isSelected = theme == themePref
                            val backgroundColor by animateColorAsState(
                                targetValue = if (isSelected) theme.color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                label = "themeBg"
                            )
                            val borderColor by animateColorAsState(
                                targetValue = if (isSelected) theme.color else Color.Transparent,
                                label = "themeBorder"
                            )
                            val dotSize by animateDpAsState(
                                targetValue = if (isSelected) 22.dp else 28.dp,
                                label = "themeDot"
                            )
                            Surface(
                                modifier = Modifier
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(25.dp))
                                    .clickable { scope.launch { repository.saveTheme(theme.id) } },
                                color = backgroundColor,
                                border = BorderStroke(
                                    if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) borderColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                ),
                                shape = RoundedCornerShape(25.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = if (isSelected) 14.dp else 11.dp)
                                        .fillMaxHeight()
                                        .animateContentSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(dotSize)
                                            .clip(CircleShape)
                                            .background(theme.color)
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(theme.titleRes),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                CardInnerDivider()

                // 应用图标
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Apps,
                        iconColor = Color(0xFF29B6F6),
                        title = stringResource(R.string.settings_app_icon),
                        subtitle = stringResource(appIcon.titleRes)
                    )
                    val iconListState = rememberLazyListState()
                    LaunchedEffect(appIcon) {
                        val index = AppIcon.entries.indexOf(appIcon)
                        if (index != -1) iconListState.animateScrollToItem(maxOf(0, index - 1))
                    }
                    LazyRow(
                        state = iconListState,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(AppIcon.entries.toTypedArray()) { icon ->
                            val isSelected = icon == appIcon
                            val backgroundColor by animateColorAsState(
                                targetValue = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                label = "iconBg"
                            )
                            val borderColor by animateColorAsState(
                                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                label = "iconBorder"
                            )
                            val imgSize by animateDpAsState(
                                targetValue = if (isSelected) 34.dp else 44.dp,
                                label = "iconSize"
                            )
                            Surface(
                                modifier = Modifier
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(29.dp))
                                    .clickable { pendingIconChange = icon },
                                color = backgroundColor,
                                border = BorderStroke(
                                    if (isSelected) 2.dp else 1.dp,
                                    if (isSelected) borderColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                ),
                                shape = RoundedCornerShape(29.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = if (isSelected) 14.dp else 7.dp)
                                        .fillMaxHeight()
                                        .animateContentSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(
                                        painter = painterResource(id = icon.previewRes),
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(imgSize)
                                            .clip(CircleShape)
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = stringResource(icon.titleRes),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                CardInnerDivider()

                // 字体大小
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.FormatSize,
                        iconColor = Color(0xFF66BB6A),
                        title = stringResource(R.string.settings_text_size),
                        subtitle = stringResource(R.string.settings_text_size_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_text_scale_small) to 0.85f,
                            stringResource(R.string.settings_text_scale_standard) to 1.0f,
                            stringResource(R.string.settings_text_scale_large) to 1.15f,
                            stringResource(R.string.settings_text_scale_xlarge) to 1.3f,
                            stringResource(R.string.settings_text_scale_max) to 1.5f
                        ),
                        selected = textScale,
                        compactText = true,
                        onSelect = { scale -> scope.launch { repository.saveTextScale(scale) } }
                    )
                }
            }

            // ── 2. 画廊与浏览 ──────────────────────────────────────────────────────
            SettingsSectionHeader(stringResource(R.string.settings_appearance_section_browsing))
            SettingsGroupCard {
                // 视图模式 + 实时布局预览
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.GridView,
                        iconColor = Color(0xFF26C6DA),
                        title = when (viewMode) {
                            GalleryViewMode.GRID -> stringResource(R.string.settings_grid_view)
                            GalleryViewMode.MASONRY -> stringResource(R.string.settings_view_masonry)
                            GalleryViewMode.LIST -> stringResource(R.string.settings_list_view)
                        },
                        subtitle = stringResource(R.string.settings_view_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_grid_view) to GalleryViewMode.GRID,
                            stringResource(R.string.settings_view_masonry) to GalleryViewMode.MASONRY,
                            stringResource(R.string.settings_list_view) to GalleryViewMode.LIST
                        ),
                        selected = viewMode,
                        onSelect = { mode ->
                            pendingViewMode = mode
                            scope.launch { repository.saveViewMode(mode) }
                        }
                    )
                    GalleryModeMiniPreview(viewMode = viewMode)
                }

                CardInnerDivider()

                // 网格列数
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.ViewAgenda,
                        iconColor = Color(0xFF42A5F5),
                        title = stringResource(R.string.settings_grid_columns),
                        subtitle = stringResource(R.string.settings_grid_columns_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_grid_columns_adaptive) to 0,
                            "2" to 2,
                            "3" to 3,
                            "4" to 4,
                            "5" to 5
                        ),
                        selected = gridColumnsPref,
                        onSelect = { count -> scope.launch { repository.saveGridColumns(count) } }
                    )
                }

                CardInnerDivider()

                // 启动默认页面
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Home,
                        iconColor = Color(0xFFFFA726),
                        title = stringResource(R.string.settings_startup_tab),
                        subtitle = stringResource(R.string.settings_startup_tab_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.nav_tab_browse) to 0,
                            stringResource(R.string.nav_tab_latest) to 1,
                            stringResource(R.string.nav_tab_search) to 2,
                            stringResource(R.string.nav_tab_profile) to 3
                        ),
                        selected = defaultTab,
                        compactText = true,
                        onSelect = { index -> scope.launch { repository.saveDefaultTab(index) } }
                    )
                }

                CardInnerDivider()

                // 滚动时自动隐藏顶底栏
                AppearanceSwitchRow(
                    icon = Icons.Default.VisibilityOff,
                    iconColor = Color(0xFF7E57C2),
                    title = stringResource(R.string.settings_auto_hide_bars),
                    subtitle = stringResource(R.string.settings_auto_hide_bars_desc),
                    checked = autoHideBars,
                    onCheckedChange = { scope.launch { repository.saveHideBarsOnScroll(it) } }
                )

                CardInnerDivider()

                // 隐藏悬浮底栏文字说明
                AppearanceSwitchRow(
                    icon = Icons.Default.SubtitlesOff,
                    iconColor = Color(0xFFEC407A),
                    title = stringResource(R.string.settings_hide_bottom_bar_labels),
                    subtitle = stringResource(R.string.settings_hide_bottom_bar_labels_desc),
                    checked = hideBottomBarLabels,
                    onCheckedChange = { scope.launch { repository.saveHideBottomBarLabels(it) } }
                )

                CardInnerDivider()

                // 记住最后浏览位置
                AppearanceSwitchRow(
                    icon = Icons.Default.History,
                    iconColor = Color(0xFF26A69A),
                    title = stringResource(R.string.settings_remember_timeline),
                    subtitle = stringResource(R.string.settings_remember_timeline_desc),
                    checked = rememberTimeline,
                    onCheckedChange = { scope.launch { repository.saveRememberTimelinePosition(it) } }
                )
            }

            // ── 3. 画质与解码 ──────────────────────────────────────────────────────
            SettingsSectionHeader(stringResource(R.string.settings_appearance_section_image))
            SettingsGroupCard {
                // 缩略图清晰度
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.PhotoSizeSelectLarge,
                        iconColor = Color(0xFF29B6F6),
                        title = stringResource(R.string.settings_thumbnail_quality),
                        subtitle = stringResource(R.string.settings_thumbnail_quality_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_thumb_quality_auto) to DynamicThumbnail.TIER_AUTO
                        ) + DynamicThumbnail.TIERS.map { tier -> "${tier}px" to tier },
                        selected = thumbnailQuality,
                        compactText = true,
                        onSelect = { tier -> scope.launch { repository.saveThumbnailQuality(tier) } }
                    )
                }

                CardInnerDivider()

                // 详情页画质
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.HighQuality,
                        iconColor = Color(0xFF66BB6A),
                        title = stringResource(R.string.settings_detail_quality),
                        subtitle = stringResource(R.string.settings_detail_quality_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_thumb_quality_auto) to FurRepository.DETAIL_QUALITY_AUTO
                        ) + FurRepository.DETAIL_QUALITY_TIERS.map { tier -> "${tier}px" to tier } +
                            listOf(stringResource(R.string.settings_detail_quality_original) to FurRepository.DETAIL_QUALITY_ORIGINAL),
                        selected = detailImageQuality,
                        compactText = true,
                        onSelect = { tier -> scope.launch { repository.saveDetailImageQuality(tier) } }
                    )
                }

                CardInnerDivider()

                // 图像缩放插值算法
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Tune,
                        iconColor = Color(0xFFFFB300),
                        title = stringResource(R.string.settings_image_interpolation),
                        subtitle = stringResource(R.string.settings_image_interpolation_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_interpolation_auto) to FurRepository.IMAGE_INTERPOLATION_AUTO,
                            stringResource(R.string.settings_interpolation_low) to FurRepository.IMAGE_INTERPOLATION_BILINEAR,
                            stringResource(R.string.settings_interpolation_medium) to FurRepository.IMAGE_INTERPOLATION_BICUBIC,
                            stringResource(R.string.settings_interpolation_high) to FurRepository.IMAGE_INTERPOLATION_LANCZOS
                        ),
                        selected = imageInterpolation,
                        compactText = true,
                        onSelect = { mode -> scope.launch { repository.saveImageInterpolation(mode) } }
                    )
                }

                CardInnerDivider()

                // 高保真解码（行点击与开关共用回调，均重置 ImageLoaderFactory 使缓存立即刷新）
                val toggleFidelity: (Boolean) -> Unit = { enabled ->
                    scope.launch {
                        repository.saveImageFidelity(enabled)
                        ImageLoaderFactory.reset()
                    }
                }
                AppearanceSwitchRow(
                    icon = Icons.Default.AutoAwesome,
                    iconColor = Color(0xFFEC407A),
                    title = stringResource(R.string.settings_image_fidelity),
                    subtitle = stringResource(R.string.settings_image_fidelity_desc),
                    checked = imageFidelity,
                    onCheckedChange = toggleFidelity
                )

                // 子开关：缩略图网格同步高保真（修复行点击遗漏 reset() 的问题）
                AnimatedVisibility(visible = imageFidelity) {
                    Column {
                        CardInnerDivider()
                        val toggleThumbFidelity: (Boolean) -> Unit = { enabled ->
                            scope.launch {
                                repository.saveImageFidelityThumbnails(enabled)
                                ImageLoaderFactory.reset()
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { toggleThumbFidelity(!fidelityThumbnails) }
                                .padding(start = 32.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.GridView,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.settings_image_fidelity_thumbnails),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    stringResource(R.string.settings_image_fidelity_thumbnails_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            if (glassEnabled) {
                                LiquidGlassToggle(checked = fidelityThumbnails, onCheckedChange = toggleThumbFidelity)
                            } else {
                                Switch(checked = fidelityThumbnails, onCheckedChange = toggleThumbFidelity)
                            }
                        }
                    }
                }
            }

            // ── 4. 详情页布局 ──────────────────────────────────────────────────────
            SettingsSectionHeader(stringResource(R.string.settings_appearance_section_detail))
            SettingsGroupCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Dashboard,
                        iconColor = Color(0xFF5C6BC0),
                        title = stringResource(R.string.settings_detail_layout),
                        subtitle = stringResource(R.string.settings_detail_layout_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_detail_layout_auto) to FurRepository.DETAIL_LAYOUT_AUTO,
                            stringResource(R.string.settings_detail_layout_single) to FurRepository.DETAIL_LAYOUT_SINGLE,
                            stringResource(R.string.settings_detail_layout_dual) to FurRepository.DETAIL_LAYOUT_DUAL
                        ),
                        selected = detailLayoutPref,
                        onSelect = { layout -> scope.launch { repository.saveDetailLayout(layout) } }
                    )
                }

                CardInnerDivider()

                val splitEnabled = detailLayoutPref != FurRepository.DETAIL_LAYOUT_SINGLE
                var pendingSplit by remember(detailSplit) { mutableFloatStateOf(detailSplit.toFloat()) }
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .alpha(if (splitEnabled) 1f else 0.45f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.settings_detail_split),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.settings_detail_split_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            stringResource(
                                R.string.settings_detail_split_value,
                                pendingSplit.toInt(),
                                100 - pendingSplit.toInt()
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (glassEnabled) {
                        LiquidGlassSlider(
                            value = pendingSplit,
                            enabled = splitEnabled,
                            onValueChange = { pendingSplit = it },
                            onValueChangeFinished = {
                                scope.launch { repository.saveDetailSplit(pendingSplit.toInt()) }
                            },
                            valueRange = FurRepository.DETAIL_SPLIT_MIN.toFloat()..FurRepository.DETAIL_SPLIT_MAX.toFloat(),
                            steps = 4
                        )
                    } else {
                        Slider(
                            value = pendingSplit,
                            enabled = splitEnabled,
                            onValueChange = { pendingSplit = it },
                            onValueChangeFinished = {
                                scope.launch { repository.saveDetailSplit(pendingSplit.toInt()) }
                            },
                            valueRange = FurRepository.DETAIL_SPLIT_MIN.toFloat()..FurRepository.DETAIL_SPLIT_MAX.toFloat(),
                            steps = 4
                        )
                    }
                }
            }

            // ── 5. 启动页与关注卡片 ────────────────────────────────────────────────
            SettingsSectionHeader(stringResource(R.string.settings_appearance_section_banners))
            SettingsGroupCard {
                // 启动页横幅
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Image,
                        iconColor = Color(0xFFFF7043),
                        title = stringResource(R.string.settings_splash_banner),
                        subtitle = stringResource(R.string.settings_splash_banner_desc)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { scope.launch { repository.saveSplashBannerRefresh(!splashBannerRefresh) } }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.settings_splash_banner_refresh),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (glassEnabled) {
                            LiquidGlassToggle(
                                checked = splashBannerRefresh,
                                onCheckedChange = { scope.launch { repository.saveSplashBannerRefresh(it) } }
                            )
                        } else {
                            Switch(
                                checked = splashBannerRefresh,
                                onCheckedChange = { scope.launch { repository.saveSplashBannerRefresh(it) } }
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.settings_splash_banner_landscape),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_splash_banner_top) to true,
                            stringResource(R.string.settings_splash_banner_bottom) to false
                        ),
                        selected = splashBannerLandscapeTop,
                        onSelect = { top -> scope.launch { repository.saveSplashBannerLandscapeTop(top) } }
                    )
                    Text(
                        stringResource(R.string.settings_splash_banner_portrait),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_splash_banner_left) to false,
                            stringResource(R.string.settings_splash_banner_right) to true
                        ),
                        selected = splashBannerPortraitRight,
                        onSelect = { right -> scope.launch { repository.saveSplashBannerPortraitRight(right) } }
                    )
                }

                CardInnerDivider()

                // 关注卡片背景来源 + 模糊半径
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppearanceOptionHeader(
                        icon = Icons.Default.Wallpaper,
                        iconColor = Color(0xFF26A69A),
                        title = stringResource(R.string.settings_watchlist_card_bg),
                        subtitle = stringResource(R.string.settings_watchlist_card_bg_desc)
                    )
                    SegmentedOptionBar(
                        options = listOf(
                            stringResource(R.string.settings_watchlist_bg_profile) to FurRepository.WATCHLIST_BANNER_SOURCE_BANNER,
                            stringResource(R.string.settings_watchlist_bg_latest) to FurRepository.WATCHLIST_BANNER_SOURCE_LATEST
                        ),
                        selected = bannerSource,
                        onSelect = { src -> scope.launch { repository.saveWatchlistBannerSource(src) } }
                    )
                    Text(
                        stringResource(R.string.settings_watchlist_card_bg_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    var pendingBlur by remember(savedBlur) { mutableFloatStateOf(savedBlur) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.BlurOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    stringResource(R.string.settings_watchlist_bg_blur),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    stringResource(R.string.settings_watchlist_bg_blur_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.settings_watchlist_bg_blur_value, pendingBlur.roundToInt()),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (glassEnabled) {
                        LiquidGlassSlider(
                            value = pendingBlur,
                            onValueChange = { pendingBlur = it },
                            onValueChangeFinished = {
                                scope.launch { repository.saveWatchlistBannerBlur(pendingBlur) }
                            },
                            valueRange = 0f..FurRepository.WATCHLIST_BANNER_BLUR_MAX
                        )
                    } else {
                        Slider(
                            value = pendingBlur,
                            onValueChange = { pendingBlur = it },
                            onValueChangeFinished = {
                                scope.launch { repository.saveWatchlistBannerBlur(pendingBlur) }
                            },
                            valueRange = 0f..FurRepository.WATCHLIST_BANNER_BLUR_MAX
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
    }
}

@Composable
private fun CardInnerDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    )
}

@Composable
private fun AppearanceOptionHeader(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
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
    }
}

@Composable
private fun AppearanceSwitchRow(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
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
        if (LocalLiquidGlassConfig.current.enabled) {
            LiquidGlassToggle(checked = checked, onCheckedChange = onCheckedChange)
        } else {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun <T> SegmentedOptionBar(
    options: List<Pair<String, T>>,
    selected: T,
    compactText: Boolean = false,
    onSelect: (T) -> Unit
) {
    if (LocalLiquidGlassConfig.current.enabled) {
        val selectedIdx = options.indexOfFirst { it.second == selected }.coerceAtLeast(0)
        LiquidGlassSegmentedControl(
            labels = options.map { it.first },
            selectedIndex = selectedIdx,
            compactText = compactText,
            onSelect = { idx ->
                options.getOrNull(idx)?.let { onSelect(it.second) }
            }
        )
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (label, value) ->
            val isSelected = selected == value
            val bgColor by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                label = "segBg"
            )
            val textColor by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                label = "segText"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(bgColor)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = textColor,
                    style = if (compactText) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GalleryModeMiniPreview(viewMode: GalleryViewMode) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(8.dp)
    ) {
        when (viewMode) {
            GalleryViewMode.MASONRY -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .weight(1.25f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        )
                        Box(
                            Modifier
                                .weight(0.75f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .weight(0.75f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                        )
                        Box(
                            Modifier
                                .weight(1.25f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        )
                    }
                }
            }
            GalleryViewMode.GRID -> {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(2) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                            )
                        }
                    }
                }
            }
            GalleryViewMode.LIST -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                    )
                }
            }
        }
    }
}
