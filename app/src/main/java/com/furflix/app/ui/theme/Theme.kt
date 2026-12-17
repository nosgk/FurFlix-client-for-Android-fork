package com.furflix.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.furflix.app.ui.glass.LiquidGlassConfig
import com.furflix.app.ui.glass.LocalGlassAccent
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.MutableLiquidGlassStyle
import com.furflix.app.ui.glass.toComposeColor

private fun createDarkColorScheme(
    primaryAccent: Color,
    liquidGlassEnabled: Boolean = false
) = darkColorScheme(
    primary = primaryAccent,
    secondary = FA_LightBlue,
    tertiary = PurpleGrey80,
    background = if (liquidGlassEnabled) Color(0xFF05070B) else DarkBackground,
    surface = if (liquidGlassEnabled) Color(0xFF12151C) else DarkSurface,
    surfaceVariant = if (liquidGlassEnabled) Color(0xFF1A1E28) else DarkSurfaceVariant,
    surfaceContainerLowest = if (liquidGlassEnabled) Color(0xFF0B0E14) else DarkBackground,
    surfaceContainerLow = if (liquidGlassEnabled) Color(0xFF121620) else DarkSurface,
    surfaceContainer = if (liquidGlassEnabled) Color(0xFF161B27) else DarkSurface,
    surfaceContainerHigh = if (liquidGlassEnabled) Color(0xFF1C2230) else DarkSurfaceVariant,
    surfaceContainerHighest = if (liquidGlassEnabled) Color(0xFF22293A) else DarkSurfaceVariant,
    onPrimary = Color.Black,
    onSecondary = Color.Black,
    onTertiary = Color.Black,
    onBackground = DarkOnSurface,
    onSurface = DarkOnSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = if (liquidGlassEnabled) Color(0xFF343B4A) else DividerDark,
    outlineVariant = if (liquidGlassEnabled) Color(0xFF2B3140) else DividerDark
)

private fun createLightColorScheme(primaryAccent: Color) = lightColorScheme(
    primary = primaryAccent,
    secondary = FA_LightBlue,
    tertiary = PurpleGrey40,
    background = Color.White,
    surface = Color(0xFFF8F9FA),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
)

@Composable
fun FurFlixTheme(
    darkTheme: Boolean = true,
    themePreference: ThemePreference = ThemePreference.DEFAULT,
    liquidGlassConfig: LiquidGlassConfig = LiquidGlassConfig(),
    content: @Composable () -> Unit
) {
    val liveGlassStyle = remember { MutableLiquidGlassStyle(liquidGlassConfig) }
    LaunchedEffect(liquidGlassConfig) {
        liveGlassStyle.syncFrom(liquidGlassConfig)
    }

    val tintAccent = liquidGlassConfig.tint.toComposeColor(themePreference.color)
    val glassAccent = when {
        tintAccent.isSpecified -> tintAccent
        themePreference != ThemePreference.DEFAULT -> themePreference.color
        else -> Color(0xFF0A84FF)
    }

    val colorScheme = remember(darkTheme, themePreference, liquidGlassConfig.enabled) {
        if (darkTheme) {
            createDarkColorScheme(
                primaryAccent = themePreference.color,
                liquidGlassEnabled = liquidGlassConfig.enabled
            )
        } else {
            createLightColorScheme(themePreference.color)
        }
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
