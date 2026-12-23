package com.furflix.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.furflix.app.ui.glass.LiquidGlassConfig
import com.furflix.app.ui.glass.LocalGlassAccent
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.MutableLiquidGlassStyle
import com.furflix.app.ui.glass.toComposeColor

private fun readableOnAccent(accent: Color): Color =
    if (accent.luminance() > 0.42f) Color.Black else Color.White

private fun createDarkColorScheme(
    primaryAccent: Color,
    liquidGlassEnabled: Boolean = false
): ColorScheme {
    val tokens = MonetColorEngine.generateTokens(
        seedArgb = primaryAccent.toArgb(),
        isDark = true,
        style = ThemePaletteStyle.FIDELITY,
        spec = ThemeColorSpec.SPEC_2025
    )
    return darkColorScheme(
        primary = primaryAccent,
        onPrimary = readableOnAccent(primaryAccent),
        primaryContainer = Color(tokens.primaryContainer),
        onPrimaryContainer = Color(tokens.onPrimaryContainer),
        inversePrimary = Color(tokens.inversePrimary),
        secondary = Color(tokens.secondary),
        onSecondary = Color(tokens.onSecondary),
        secondaryContainer = Color(tokens.secondaryContainer),
        onSecondaryContainer = Color(tokens.onSecondaryContainer),
        tertiary = Color(tokens.tertiary),
        onTertiary = Color(tokens.onTertiary),
        tertiaryContainer = Color(tokens.tertiaryContainer),
        onTertiaryContainer = Color(tokens.onTertiaryContainer),
        background = if (liquidGlassEnabled) Color(0xFF05070B) else DarkBackground,
        surface = if (liquidGlassEnabled) Color(0xFF12151C) else DarkSurface,
        surfaceVariant = if (liquidGlassEnabled) Color(0xFF1A1E28) else DarkSurfaceVariant,
        surfaceTint = primaryAccent,
        surfaceContainerLowest = if (liquidGlassEnabled) Color(0xFF0B0E14) else DarkBackground,
        surfaceContainerLow = if (liquidGlassEnabled) Color(0xFF121620) else DarkSurface,
        surfaceContainer = if (liquidGlassEnabled) Color(0xFF161B27) else DarkSurface,
        surfaceContainerHigh = if (liquidGlassEnabled) Color(0xFF1C2230) else DarkSurfaceVariant,
        surfaceContainerHighest = if (liquidGlassEnabled) Color(0xFF22293A) else DarkSurfaceVariant,
        onBackground = DarkOnSurface,
        onSurface = DarkOnSurface,
        onSurfaceVariant = DarkOnSurfaceVariant,
        outline = if (liquidGlassEnabled) Color(0xFF343B4A) else DividerDark,
        outlineVariant = if (liquidGlassEnabled) Color(0xFF2B3140) else DividerDark
    )
}

private fun createLightColorScheme(primaryAccent: Color): ColorScheme {
    val tokens = MonetColorEngine.generateTokens(
        seedArgb = primaryAccent.toArgb(),
        isDark = false,
        style = ThemePaletteStyle.FIDELITY,
        spec = ThemeColorSpec.SPEC_2025
    )
    return lightColorScheme(
        primary = primaryAccent,
        onPrimary = readableOnAccent(primaryAccent),
        primaryContainer = Color(tokens.primaryContainer),
        onPrimaryContainer = Color(tokens.onPrimaryContainer),
        inversePrimary = Color(tokens.inversePrimary),
        secondary = Color(tokens.secondary),
        onSecondary = Color(tokens.onSecondary),
        secondaryContainer = Color(tokens.secondaryContainer),
        onSecondaryContainer = Color(tokens.onSecondaryContainer),
        tertiary = Color(tokens.tertiary),
        onTertiary = Color(tokens.onTertiary),
        tertiaryContainer = Color(tokens.tertiaryContainer),
        onTertiaryContainer = Color(tokens.onTertiaryContainer),
        background = Color.White,
        surface = Color(0xFFF8F9FA),
        surfaceTint = primaryAccent,
        onBackground = Color(0xFF1C1B1F),
        onSurface = Color(0xFF1C1B1F)
    )
}

/**
 * Resolves the active accent/seed color given the legacy [ThemePreference],
 * [ThemeConfig.accentSource], system dynamic seed, and extracted wallpaper seed.
 */
internal fun resolveEffectiveAccentColor(
    themePreference: ThemePreference,
    themeConfig: ThemeConfig,
    systemSeedArgb: Long,
    wallpaperSeedArgb: Long?
): Color = when (themeConfig.accentSource) {
    ThemeAccentSource.PRESET -> themePreference.color
    ThemeAccentSource.CUSTOM -> Color(ThemeConfig.forceOpaqueArgb(themeConfig.customAccentArgb))
    ThemeAccentSource.SYSTEM -> Color(ThemeConfig.forceOpaqueArgb(systemSeedArgb))
    ThemeAccentSource.APP_WALLPAPER -> Color(
        wallpaperSeedArgb?.let { ThemeConfig.forceOpaqueArgb(it) }
            ?: ThemeConfig.forceOpaqueArgb(systemSeedArgb)
    )
}

@Composable
fun FurFlixTheme(
    darkTheme: Boolean = true,
    themePreference: ThemePreference = ThemePreference.DEFAULT,
    themeConfig: ThemeConfig = ThemeConfig(),
    liquidGlassConfig: LiquidGlassConfig = LiquidGlassConfig(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val normalizedTheme = remember(themeConfig) { themeConfig.normalized() }
    val wallpaperState = rememberAppWallpaperState(normalizedTheme)

    val systemSeedArgb = remember(
        context,
        normalizedTheme.monetEnabled,
        normalizedTheme.accentSource,
        wallpaperState.bitmapGeneration
    ) {
        WallpaperManagerStore.readSystemSeedArgb(context)
    }

    val effectiveAccent = remember(
        themePreference,
        normalizedTheme.accentSource,
        normalizedTheme.customAccentArgb,
        systemSeedArgb,
        wallpaperState.extractedSeedArgb
    ) {
        resolveEffectiveAccentColor(
            themePreference = themePreference,
            themeConfig = normalizedTheme,
            systemSeedArgb = systemSeedArgb,
            wallpaperSeedArgb = wallpaperState.extractedSeedArgb
        )
    }

    val liveGlassStyle = remember { MutableLiquidGlassStyle(liquidGlassConfig) }
    LaunchedEffect(liquidGlassConfig) {
        liveGlassStyle.syncFrom(liquidGlassConfig)
    }

    val colorScheme: ColorScheme = remember(
        darkTheme,
        effectiveAccent,
        normalizedTheme.monetEnabled,
        normalizedTheme.accentSource,
        normalizedTheme.paletteStyle,
        normalizedTheme.colorSpec,
        liquidGlassConfig.enabled
    ) {
        if (normalizedTheme.monetEnabled) {
            val useNativeSystemScheme = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                normalizedTheme.accentSource == ThemeAccentSource.SYSTEM &&
                normalizedTheme.paletteStyle == ThemePaletteStyle.TONAL_SPOT &&
                normalizedTheme.colorSpec == ThemeColorSpec.SPEC_2021
            if (useNativeSystemScheme) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                buildMonetColorScheme(
                    seedArgb = effectiveAccent.toArgb(),
                    isDark = darkTheme,
                    style = normalizedTheme.paletteStyle,
                    spec = normalizedTheme.colorSpec
                )
            }
        } else if (darkTheme) {
            createDarkColorScheme(
                primaryAccent = effectiveAccent,
                liquidGlassEnabled = liquidGlassConfig.enabled
            )
        } else {
            createLightColorScheme(effectiveAccent)
        }
    }

    val tintBaseAccent = if (normalizedTheme.monetEnabled) colorScheme.primary else effectiveAccent
    val tintAccent = liquidGlassConfig.tint.toComposeColor(tintBaseAccent)
    val glassAccent = when {
        tintAccent.isSpecified -> tintAccent
        normalizedTheme.monetEnabled -> colorScheme.primary
        normalizedTheme.accentSource != ThemeAccentSource.PRESET -> effectiveAccent
        themePreference != ThemePreference.DEFAULT -> themePreference.color
        else -> Color(0xFF0A84FF)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        @Suppress("DEPRECATION")
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalThemeConfig provides normalizedTheme,
        LocalThemeWallpaperState provides wallpaperState,
        LocalSystemSeedArgb provides systemSeedArgb,
        LocalLiquidGlassConfig provides liquidGlassConfig,
        LocalLiquidGlassStyle provides liveGlassStyle,
        LocalGlassAccent provides glassAccent
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
