package com.furflix.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furflix.app.R
import com.furflix.app.data.model.Submission
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.theme.LocalSystemSeedArgb
import com.furflix.app.ui.theme.LocalThemeWallpaperState
import com.furflix.app.ui.theme.MonetColorEngine
import com.furflix.app.ui.theme.ThemeAccentSource
import com.furflix.app.ui.theme.ThemeColorSpec
import com.furflix.app.ui.theme.ThemeConfig
import com.furflix.app.ui.theme.ThemePaletteStyle
import com.furflix.app.ui.theme.ThemePreference
import com.furflix.app.ui.theme.resolveEffectiveAccentColor
import kotlinx.coroutines.launch

/**
 * Appearance → Theme customization controls:
 * delegates background wallpaper settings to [WallpaperSettingsSection], followed by
 * Monet dynamic color toggle, accent color selector, palette style, and Material color spec.
 */
@Composable
internal fun ThemeCustomizationControls(
    repository: FurRepository,
    themePref: ThemePreference,
    themeConfig: ThemeConfig,
    glassEnabled: Boolean,
    initialFavoritesProvider: () -> List<Submission>
) {
    val scope = rememberCoroutineScope()
    val wallpaperState = LocalThemeWallpaperState.current
    val systemSeedArgb = LocalSystemSeedArgb.current
    var showAccentColorPicker by remember { mutableStateOf(false) }

    // ── 1. 背景壁纸 ────────────────────────────────────────────────────────
    WallpaperSettingsSection(
        repository = repository,
        themeConfig = themeConfig,
        glassEnabled = glassEnabled,
        initialFavoritesProvider = initialFavoritesProvider
    )

    CardInnerDivider()

    // ── 2. 启用 Monet 颜色 ─────────────────────────────────────────────────
    AppearanceSwitchRow(
        icon = Icons.Default.AutoAwesome,
        iconColor = Color(0xFF7E57C2),
        title = stringResource(R.string.theme_monet_enable),
        subtitle = stringResource(R.string.theme_monet_enable_desc),
        checked = themeConfig.monetEnabled,
        onCheckedChange = { enabled ->
            scope.launch {
                val updatedAccentSource = when {
                    enabled &&
                        themeConfig.accentSource == ThemeAccentSource.PRESET &&
                        themePref == ThemePreference.DEFAULT -> ThemeAccentSource.SYSTEM
                    !enabled && (
                        themeConfig.accentSource == ThemeAccentSource.SYSTEM ||
                            themeConfig.accentSource == ThemeAccentSource.APP_WALLPAPER
                        ) -> ThemeAccentSource.PRESET
                    else -> themeConfig.accentSource
                }
                repository.saveThemeConfig(
                    themeConfig.copy(
                        monetEnabled = enabled,
                        accentSource = updatedAccentSource
                    )
                )
            }
        }
    )

    AnimatedVisibility(visible = themeConfig.monetEnabled) {
        val scheme = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 64.dp, end = 16.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                scheme.primary,
                scheme.primaryContainer,
                scheme.secondary,
                scheme.tertiary,
                scheme.surfaceContainerHigh
            ).forEach { toneColor ->
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(toneColor)
                        .border(0.75.dp, scheme.outline.copy(alpha = 0.35f), CircleShape)
                )
            }
        }
    }

    CardInnerDivider()

    // ── 3. 强调色 ──────────────────────────────────────────────────────────
    val accentSubtitle = when (themeConfig.accentSource) {
        ThemeAccentSource.PRESET -> stringResource(themePref.titleRes)
        ThemeAccentSource.SYSTEM -> stringResource(R.string.theme_accent_system)
        ThemeAccentSource.APP_WALLPAPER -> stringResource(R.string.theme_accent_wallpaper)
        ThemeAccentSource.CUSTOM -> ThemeConfig.formatHexRgb(themeConfig.customAccentArgb)
    }

    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearanceOptionHeader(
            icon = Icons.Default.ColorLens,
            iconColor = Color(0xFFAB47BC),
            title = stringResource(R.string.theme_accent_color),
            subtitle = accentSubtitle
        )

        val accentListState = rememberLazyListState()
        LazyRow(
            state = accentListState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (themeConfig.monetEnabled) {
                item(key = "accent_system") {
                    AccentPill(
                        color = Color(systemSeedArgb),
                        label = stringResource(R.string.theme_accent_system),
                        selected = themeConfig.accentSource == ThemeAccentSource.SYSTEM,
                        onClick = {
                            scope.launch {
                                repository.saveThemeConfig(
                                    themeConfig.copy(accentSource = ThemeAccentSource.SYSTEM)
                                )
                            }
                        }
                    )
                }
                val wpSeed = wallpaperState.extractedSeedArgb
                if (themeConfig.supportsWallpaperAccent() && wpSeed != null) {
                    item(key = "accent_wallpaper") {
                        AccentPill(
                            color = Color(wpSeed),
                            label = stringResource(R.string.theme_accent_wallpaper),
                            selected = themeConfig.accentSource == ThemeAccentSource.APP_WALLPAPER,
                            onClick = {
                                scope.launch {
                                    repository.saveThemeConfig(
                                        themeConfig.copy(accentSource = ThemeAccentSource.APP_WALLPAPER)
                                    )
                                }
                            }
                        )
                    }
                }
            }

            items(ThemePreference.entries.toTypedArray(), key = { "preset_${it.id}" }) { preset ->
                AccentPill(
                    color = preset.color,
                    label = stringResource(preset.titleRes),
                    selected = themeConfig.accentSource == ThemeAccentSource.PRESET && preset == themePref,
                    onClick = {
                        scope.launch {
                            repository.saveTheme(preset.id)
                            if (themeConfig.accentSource != ThemeAccentSource.PRESET) {
                                repository.saveThemeConfig(
                                    themeConfig.copy(accentSource = ThemeAccentSource.PRESET)
                                )
                            }
                        }
                    }
                )
            }

            items(ThemeConfig.ACCENT_SWATCHES, key = { "swatch_$it" }) { swatch ->
                val clean = ThemeConfig.forceOpaqueArgb(swatch)
                AccentPill(
                    color = Color(clean),
                    label = ThemeConfig.formatHexRgb(clean),
                    selected = themeConfig.accentSource == ThemeAccentSource.CUSTOM &&
                        themeConfig.customAccentArgb == clean,
                    onClick = {
                        scope.launch {
                            repository.saveThemeConfig(
                                themeConfig.copy(
                                    accentSource = ThemeAccentSource.CUSTOM,
                                    customAccentArgb = clean
                                )
                            )
                        }
                    }
                )
            }

            item(key = "accent_custom") {
                val isCustomNonSwatch = themeConfig.accentSource == ThemeAccentSource.CUSTOM &&
                    themeConfig.customAccentArgb !in ThemeConfig.ACCENT_SWATCHES
                val previewColor = if (themeConfig.accentSource == ThemeAccentSource.CUSTOM) {
                    Color(themeConfig.customAccentArgb)
                } else {
                    MaterialTheme.colorScheme.primary
                }
                Surface(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { showAccentColorPicker = true },
                    color = if (isCustomNonSwatch) {
                        previewColor.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    border = BorderStroke(
                        if (isCustomNonSwatch) 2.dp else 1.dp,
                        if (isCustomNonSwatch) {
                            previewColor
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        }
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Colorize,
                            contentDescription = stringResource(R.string.theme_color_custom_pick),
                            tint = if (isCustomNonSwatch) previewColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isCustomNonSwatch) {
                                ThemeConfig.formatHexRgb(themeConfig.customAccentArgb)
                            } else {
                                stringResource(R.string.theme_color_custom)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    // ── 4. 调色板风格 & 5. 色彩规范（Monet 开启时展示）────────────────────
    AnimatedVisibility(visible = themeConfig.monetEnabled) {
        val effectiveSeedArgb = resolveEffectiveAccentColor(
            themePreference = themePref,
            themeConfig = themeConfig,
            systemSeedArgb = systemSeedArgb,
            wallpaperSeedArgb = wallpaperState.extractedSeedArgb
        ).toArgb()

        Column {
            CardInnerDivider()

            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppearanceOptionHeader(
                    icon = Icons.Default.Palette,
                    iconColor = Color(0xFF42A5F5),
                    title = stringResource(R.string.theme_palette_style),
                    subtitle = stringResource(paletteStyleLabelRes(themeConfig.paletteStyle))
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(ThemePaletteStyle.entries.toTypedArray(), key = { it.name }) { style ->
                        val selected = themeConfig.paletteStyle == style
                        val swatch = remember(effectiveSeedArgb, style, themeConfig.colorSpec) {
                            MonetColorEngine.previewSwatch(
                                seedArgb = effectiveSeedArgb,
                                style = style,
                                spec = themeConfig.colorSpec,
                                isDark = true
                            )
                        }
                        PaletteStyleCard(
                            label = stringResource(paletteStyleLabelRes(style)),
                            primary = Color(swatch.primary),
                            secondary = Color(swatch.secondary),
                            tertiary = Color(swatch.tertiary),
                            surface = Color(swatch.surfaceContainer),
                            selected = selected,
                            onClick = {
                                scope.launch {
                                    repository.saveThemeConfig(themeConfig.copy(paletteStyle = style))
                                }
                            }
                        )
                    }
                }
            }

            CardInnerDivider()

            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppearanceOptionHeader(
                    icon = Icons.Default.Tune,
                    iconColor = Color(0xFFFFA726),
                    title = stringResource(R.string.theme_color_spec),
                    subtitle = stringResource(
                        if (themeConfig.colorSpec == ThemeColorSpec.SPEC_2025) {
                            R.string.theme_color_spec_2025_desc
                        } else {
                            R.string.theme_color_spec_2021_desc
                        }
                    )
                )
                SegmentedOptionBar(
                    options = listOf(
                        stringResource(R.string.theme_color_spec_2021) to ThemeColorSpec.SPEC_2021,
                        stringResource(R.string.theme_color_spec_2025) to ThemeColorSpec.SPEC_2025
                    ),
                    selected = themeConfig.colorSpec,
                    onSelect = { spec ->
                        scope.launch {
                            repository.saveThemeConfig(themeConfig.copy(colorSpec = spec))
                        }
                    }
                )
            }
        }
    }

    if (showAccentColorPicker) {
        ThemeColorPickerDialog(
            titleRes = R.string.theme_accent_custom_pick,
            initialArgb = if (themeConfig.accentSource == ThemeAccentSource.CUSTOM) {
                themeConfig.customAccentArgb
            } else {
                themePref.color.toArgb().toLong()
            },
            swatches = ThemeConfig.ACCENT_SWATCHES,
            onDismiss = { showAccentColorPicker = false },
            onConfirm = { argb ->
                showAccentColorPicker = false
                scope.launch {
                    repository.saveThemeConfig(
                        themeConfig.copy(
                            accentSource = ThemeAccentSource.CUSTOM,
                            customAccentArgb = argb
                        )
                    )
                }
            }
        )
    }
}

@Composable
private fun AccentPill(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        label = "accentBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) color else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
        label = "accentBorder"
    )
    val dotSize by animateDpAsState(
        targetValue = if (selected) 22.dp else 28.dp,
        label = "accentDot"
    )
    Surface(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
        color = bgColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = if (selected) 13.dp else 10.dp)
                .fillMaxHeight()
                .animateContentSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (color.luminance() > 0.45f) Color.Black else Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PaletteStyleCard(
    label: String,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    surface: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) primary.copy(alpha = 0.14f) else surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .width(82.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(primary)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(secondary)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(tertiary)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@StringRes
private fun paletteStyleLabelRes(style: ThemePaletteStyle): Int = when (style) {
    ThemePaletteStyle.TONAL_SPOT -> R.string.theme_palette_tonal_spot
    ThemePaletteStyle.VIBRANT -> R.string.theme_palette_vibrant
    ThemePaletteStyle.EXPRESSIVE -> R.string.theme_palette_expressive
    ThemePaletteStyle.NEUTRAL -> R.string.theme_palette_neutral
    ThemePaletteStyle.MONOCHROME -> R.string.theme_palette_monochrome
    ThemePaletteStyle.FIDELITY -> R.string.theme_palette_fidelity
    ThemePaletteStyle.CONTENT -> R.string.theme_palette_content
    ThemePaletteStyle.RAINBOW -> R.string.theme_palette_rainbow
    ThemePaletteStyle.FRUIT_SALAD -> R.string.theme_palette_fruit_salad
}
