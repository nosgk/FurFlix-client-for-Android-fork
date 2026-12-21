package com.furflix.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.LensBlur
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RoundedCorner
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.repository.FurRepository
import com.furflix.app.ui.glass.LiquidGlassAmbientBackground
import com.furflix.app.ui.glass.LiquidGlassButton
import com.furflix.app.ui.glass.LiquidGlassConfig
import com.furflix.app.ui.glass.LiquidGlassPreset
import com.furflix.app.ui.glass.LiquidGlassSegmentedControl
import com.furflix.app.ui.glass.LiquidGlassSlider
import com.furflix.app.ui.glass.LiquidGlassTint
import com.furflix.app.ui.glass.LiquidGlassToggle
import com.furflix.app.ui.glass.LiquidGlassTopBar
import com.furflix.app.ui.glass.LocalGlassAccent
import com.furflix.app.ui.glass.LocalGlassBackdrop
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.MutableLiquidGlassStyle
import com.furflix.app.ui.glass.backdrop.currentLiquidGlassRenderTier
import com.furflix.app.ui.glass.backdrop.isRuntimeShaderSupported
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.glass.toComposeColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Dedicated interactive studio for enabling and customizing the optional iOS 26 Liquid Glass theme.
 *
 * Features a pinned interactive live preview stage at the top (real AGSL refraction, dispersion,
 * draggable pill tab bar, switch & capsule buttons over 4 switchable colorful backdrops) paired
 * with live optical sliders, presets, tint swatches, and advanced toggles below.
 */
@Composable
fun LiquidGlassSettingsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember { FurRepository.getInstance(context) }
    val scope = rememberCoroutineScope()

    val persistedConfig by repository.liquidGlassConfigState.collectAsState()
    var draftConfig by remember { mutableStateOf(persistedConfig) }
    LaunchedEffect(persistedConfig) {
        draftConfig = persistedConfig
    }

    val liveStyle = LocalLiquidGlassStyle.current
    val themeAccent = MaterialTheme.colorScheme.primary
    val previewStyle = remember { MutableLiquidGlassStyle(draftConfig) }
    LaunchedEffect(draftConfig) {
        previewStyle.syncFrom(draftConfig)
        liveStyle.syncFrom(draftConfig)
    }

    fun applyImmediate(updated: LiquidGlassConfig, persist: Boolean = true) {
        val norm = updated.normalized()
        draftConfig = norm
        previewStyle.syncFrom(norm)
        liveStyle.syncFrom(norm)
        if (persist) {
            scope.launch { repository.saveLiquidGlassConfig(norm) }
        }
    }

    val wallpaperRenderKey = com.furflix.app.ui.theme.LocalThemeWallpaperState.current.renderKey
    val ambientBackdrop = rememberLayerBackdrop(
        staticKey = listOf(draftConfig.ambientBackdrop, draftConfig.tint, themeAccent, wallpaperRenderKey)
    )
    val resolvedAccent = draftConfig.tint.toComposeColor(themeAccent)
        .takeIf { it.isSpecified } ?: LocalGlassAccent.current
    val renderTier = remember { currentLiquidGlassRenderTier() }
    val detectedPreset = draftConfig.detectPreset()

    CompositionLocalProvider(
        LocalLiquidGlassStyle provides previewStyle,
        LocalGlassBackdrop provides ambientBackdrop,
        LocalGlassAccent provides resolvedAccent
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LiquidGlassAmbientBackground(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(ambientBackdrop)
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                LiquidGlassTopBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings_liquid_glass_studio),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    backdrop = ambientBackdrop,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { applyImmediate(draftConfig.resetToDefaults()) }
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.settings_liquid_glass_reset)
                            )
                        }
                    }
                )

                // Pinned Interactive Live Preview Stage
                LiquidGlassLivePreviewStage(
                    renderTier = renderTier,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                // Scrollable customization controls
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Master toggle + Presets
                    GlassStudioCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    applyImmediate(draftConfig.copy(enabled = !draftConfig.enabled))
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconBadge(Icons.Default.AutoAwesome, resolvedAccent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_liquid_glass_enable),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.settings_liquid_glass_enable_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.68f)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            LiquidGlassToggle(
                                checked = draftConfig.enabled,
                                onCheckedChange = { enabled ->
                                    applyImmediate(draftConfig.copy(enabled = enabled))
                                },
                                accentColor = resolvedAccent
                            )
                        }

                        GlassCardDivider()

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GlassIconBadge(Icons.Default.Tune, Color(0xFF38BDF8))
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_liquid_glass_presets),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(presetLabelRes(detectedPreset)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = resolvedAccent
                                    )
                                }
                                if (detectedPreset == LiquidGlassPreset.CUSTOM) {
                                    Surface(
                                        shape = CircleShape,
                                        color = resolvedAccent.copy(alpha = 0.22f),
                                        border = BorderStroke(1.dp, resolvedAccent.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = stringResource(R.string.liquid_glass_preset_custom),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            val presetLabels = listOf(
                                stringResource(R.string.liquid_glass_preset_standard),
                                stringResource(R.string.liquid_glass_preset_clear),
                                stringResource(R.string.liquid_glass_preset_tinted),
                                stringResource(R.string.liquid_glass_preset_frosted)
                            )
                            val activePresetIdx = LiquidGlassConfig.BUILTIN_PRESETS.indexOf(detectedPreset)
                                .coerceAtLeast(0)
                            LiquidGlassSegmentedControl(
                                labels = presetLabels,
                                selectedIndex = activePresetIdx,
                                compactText = true,
                                onSelect = { idx ->
                                    val chosen = LiquidGlassConfig.BUILTIN_PRESETS[idx]
                                    applyImmediate(draftConfig.applyPreset(chosen))
                                }
                            )
                        }
                    }

                    // 2. Optical Parameters
                    GlassStudioSectionLabel(stringResource(R.string.settings_liquid_glass_section_optics))
                    GlassStudioCard {
                        GlassSliderItem(
                            icon = Icons.Default.LensBlur,
                            iconColor = Color(0xFF00E5FF),
                            title = stringResource(R.string.settings_liquid_glass_refraction),
                            subtitle = stringResource(R.string.settings_liquid_glass_refraction_desc),
                            value = previewStyle.refraction,
                            valueRange = LiquidGlassConfig.MIN_OPTICAL..LiquidGlassConfig.MAX_OPTICAL,
                            valueLabel = "${(previewStyle.refraction * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.refraction = v
                                liveStyle.refraction = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(refraction = previewStyle.refraction), persist = true)
                            }
                        )
                        GlassCardDivider()
                        GlassSliderItem(
                            icon = Icons.Default.BlurOn,
                            iconColor = Color(0xFF60A5FA),
                            title = stringResource(R.string.settings_liquid_glass_blur),
                            subtitle = stringResource(R.string.settings_liquid_glass_blur_desc),
                            value = previewStyle.blur,
                            valueRange = LiquidGlassConfig.MIN_OPTICAL..LiquidGlassConfig.MAX_OPTICAL,
                            valueLabel = "${(previewStyle.blur * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.blur = v
                                liveStyle.blur = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(blur = previewStyle.blur), persist = true)
                            }
                        )
                        GlassCardDivider()
                        GlassSliderItem(
                            icon = Icons.Default.Tonality,
                            iconColor = Color(0xFFA78BFA),
                            title = stringResource(R.string.settings_liquid_glass_opacity),
                            subtitle = stringResource(R.string.settings_liquid_glass_opacity_desc),
                            value = previewStyle.opacity,
                            valueRange = LiquidGlassConfig.MIN_OPTICAL..LiquidGlassConfig.MAX_OPTICAL,
                            valueLabel = "${(previewStyle.opacity * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.opacity = v
                                liveStyle.opacity = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(opacity = previewStyle.opacity), persist = true)
                            }
                        )
                        GlassCardDivider()
                        GlassSliderItem(
                            icon = Icons.Default.Flare,
                            iconColor = Color(0xFFFBBF24),
                            title = stringResource(R.string.settings_liquid_glass_highlight),
                            subtitle = stringResource(R.string.settings_liquid_glass_highlight_desc),
                            value = previewStyle.highlight,
                            valueRange = LiquidGlassConfig.MIN_OPTICAL..LiquidGlassConfig.MAX_OPTICAL,
                            valueLabel = "${(previewStyle.highlight * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.highlight = v
                                liveStyle.highlight = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(highlight = previewStyle.highlight), persist = true)
                            }
                        )
                        GlassCardDivider()
                        GlassSliderItem(
                            icon = Icons.Default.Palette,
                            iconColor = Color(0xFFF472B6),
                            title = stringResource(R.string.settings_liquid_glass_vibrancy),
                            subtitle = stringResource(R.string.settings_liquid_glass_vibrancy_desc),
                            value = previewStyle.vibrancy,
                            valueRange = LiquidGlassConfig.MIN_OPTICAL..LiquidGlassConfig.MAX_OPTICAL,
                            valueLabel = "${(previewStyle.vibrancy * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.vibrancy = v
                                liveStyle.vibrancy = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(vibrancy = previewStyle.vibrancy), persist = true)
                            }
                        )
                        GlassCardDivider()
                        GlassSliderItem(
                            icon = Icons.Default.RoundedCorner,
                            iconColor = Color(0xFF34D399),
                            title = stringResource(R.string.settings_liquid_glass_corner_scale),
                            subtitle = stringResource(R.string.settings_liquid_glass_corner_scale_desc),
                            value = previewStyle.cornerScale,
                            valueRange = LiquidGlassConfig.MIN_CORNER_SCALE..LiquidGlassConfig.MAX_CORNER_SCALE,
                            valueLabel = "${(previewStyle.cornerScale * 100f).roundToInt()}%",
                            onValueChange = { v ->
                                previewStyle.cornerScale = v
                                liveStyle.cornerScale = v
                            },
                            onValueChangeFinished = {
                                applyImmediate(draftConfig.copy(cornerScale = previewStyle.cornerScale), persist = true)
                            }
                        )
                    }

                    // 3. Glass Tint
                    GlassStudioSectionLabel(stringResource(R.string.settings_liquid_glass_section_tint))
                    GlassStudioCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassIconBadge(Icons.Default.ColorLens, resolvedAccent)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.settings_liquid_glass_tint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(tintLabelRes(draftConfig.tint)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.68f)
                                    )
                                }
                            }

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(LiquidGlassTint.entries.toTypedArray()) { option ->
                                    val isSelected = option == draftConfig.tint
                                    val swatchColor = when (option) {
                                        LiquidGlassTint.NEUTRAL -> Color(0xFFD8E0EA)
                                        LiquidGlassTint.FOLLOW_THEME -> themeAccent
                                        else -> option.toComposeColor(themeAccent)
                                    }
                                    val bgColor by animateColorAsState(
                                        targetValue = if (isSelected) swatchColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f),
                                        label = "tintBg"
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .height(44.dp)
                                            .clip(CircleShape)
                                            .clickable { applyImmediate(draftConfig.copy(tint = option)) },
                                        color = bgColor,
                                        border = BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) swatchColor else Color.White.copy(alpha = 0.16f)
                                        ),
                                        shape = CircleShape
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .padding(horizontal = if (isSelected) 12.dp else 9.dp)
                                                .fillMaxHeight()
                                                .animateContentSize(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(swatchColor)
                                                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                                            )
                                            if (isSelected) {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = stringResource(tintLabelRes(option)),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(visible = draftConfig.tint != LiquidGlassTint.NEUTRAL) {
                            Column {
                                GlassCardDivider()
                                GlassSliderItem(
                                    icon = Icons.Default.Gradient,
                                    iconColor = resolvedAccent,
                                    title = stringResource(R.string.settings_liquid_glass_tint_strength),
                                    subtitle = stringResource(R.string.settings_liquid_glass_tint_strength_desc),
                                    value = draftConfig.tintStrength,
                                    valueRange = LiquidGlassConfig.MIN_TINT_STRENGTH..LiquidGlassConfig.MAX_TINT_STRENGTH,
                                    valueLabel = "${(draftConfig.tintStrength * 100f).roundToInt()}%",
                                    onValueChange = { v -> applyImmediate(draftConfig.copy(tintStrength = v), persist = false) },
                                    onValueChangeFinished = { applyImmediate(draftConfig, persist = true) }
                                )
                            }
                        }
                    }

                    // 4. Advanced Features
                    GlassStudioSectionLabel(stringResource(R.string.settings_liquid_glass_section_advanced))
                    GlassStudioCard {
                        GlassToggleItem(
                            icon = Icons.Default.AutoAwesome,
                            iconColor = Color(0xFFEC4899),
                            title = stringResource(R.string.settings_liquid_glass_dispersion),
                            subtitle = if (isRuntimeShaderSupported()) {
                                stringResource(R.string.settings_liquid_glass_dispersion_desc)
                            } else {
                                stringResource(R.string.settings_liquid_glass_dispersion_api_note)
                            },
                            checked = draftConfig.chromaticAberration,
                            enabled = isRuntimeShaderSupported(),
                            onCheckedChange = { applyImmediate(draftConfig.copy(chromaticAberration = it)) }
                        )
                        GlassCardDivider()
                        GlassToggleItem(
                            icon = Icons.Default.TouchApp,
                            iconColor = Color(0xFF22D3EE),
                            title = stringResource(R.string.settings_liquid_glass_interactive),
                            subtitle = stringResource(R.string.settings_liquid_glass_interactive_desc),
                            checked = draftConfig.interactiveDeform,
                            onCheckedChange = { applyImmediate(draftConfig.copy(interactiveDeform = it)) }
                        )
                        GlassCardDivider()
                        GlassToggleItem(
                            icon = Icons.Default.Wallpaper,
                            iconColor = Color(0xFF818CF8),
                            title = stringResource(R.string.settings_liquid_glass_ambient_bg),
                            subtitle = stringResource(R.string.settings_liquid_glass_ambient_bg_desc),
                            checked = draftConfig.ambientBackdrop,
                            onCheckedChange = { applyImmediate(draftConfig.copy(ambientBackdrop = it)) }
                        )
                    }

                    // 5. Reset Button
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LiquidGlassButton(
                            onClick = { applyImmediate(draftConfig.resetToDefaults()) },
                            modifier = Modifier.fillMaxWidth(),
                            height = 48.dp
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_liquid_glass_reset),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun GlassStudioSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = LocalGlassAccent.current.copy(alpha = 0.92f),
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp)
    )
}

@Composable
private fun GlassStudioCard(
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassCard(baseCorner = 22.dp)
    ) {
        content()
    }
}

@Composable
private fun GlassCardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = Color.White.copy(alpha = 0.10f)
    )
}

@Composable
private fun GlassIconBadge(icon: ImageVector, color: Color) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun GlassSliderItem(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIconBadge(icon, iconColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.64f)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = LocalGlassAccent.current
            )
        }
        LiquidGlassSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            accentColor = LocalGlassAccent.current
        )
    }
}

@Composable
private fun GlassToggleItem(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassIconBadge(icon, iconColor)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = if (enabled) 0.66f else 0.42f)
            )
        }
        Spacer(Modifier.width(12.dp))
        LiquidGlassToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            accentColor = LocalGlassAccent.current
        )
    }
}

internal fun presetLabelRes(preset: LiquidGlassPreset): Int = when (preset) {
    LiquidGlassPreset.STANDARD -> R.string.liquid_glass_preset_standard
    LiquidGlassPreset.CLEAR -> R.string.liquid_glass_preset_clear
    LiquidGlassPreset.TINTED -> R.string.liquid_glass_preset_tinted
    LiquidGlassPreset.FROSTED -> R.string.liquid_glass_preset_frosted
    LiquidGlassPreset.CUSTOM -> R.string.liquid_glass_preset_custom
}

internal fun tintLabelRes(tint: LiquidGlassTint): Int = when (tint) {
    LiquidGlassTint.NEUTRAL -> R.string.liquid_glass_tint_neutral
    LiquidGlassTint.FOLLOW_THEME -> R.string.liquid_glass_tint_follow_theme
    LiquidGlassTint.IOS_BLUE -> R.string.liquid_glass_tint_ios_blue
    LiquidGlassTint.AURORA_CYAN -> R.string.liquid_glass_tint_aurora_cyan
    LiquidGlassTint.SAKURA_PINK -> R.string.liquid_glass_tint_sakura_pink
    LiquidGlassTint.AMBER_GOLD -> R.string.liquid_glass_tint_amber_gold
    LiquidGlassTint.NEON_VIOLET -> R.string.liquid_glass_tint_neon_violet
    LiquidGlassTint.MINT_EMERALD -> R.string.liquid_glass_tint_mint_emerald
}
