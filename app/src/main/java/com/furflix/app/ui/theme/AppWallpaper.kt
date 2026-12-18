package com.furflix.app.ui.theme

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Resolved runtime state for the global app background wallpaper layer.
 */
@Immutable
data class ThemeWallpaperState(
    val mode: WallpaperMode = WallpaperMode.NONE,
    val opacity: Float = ThemeConfig.DEFAULT_WALLPAPER_OPACITY,
    val solidColorArgb: Long = ThemeConfig.DEFAULT_SOLID_WALLPAPER_ARGB,
    val bitmap: ImageBitmap? = null,
    val systemPaletteColors: List<Color> = emptyList(),
    /** True when the Activity should display the real system wallpaper behind a translucent window. */
    val useWindowWallpaper: Boolean = false,
    /** Extracted dominant seed color from the active wallpaper (null when unavailable). */
    val extractedSeedArgb: Long? = null,
    /** Increments whenever the decoded bitmap payload updates so cached backdrops re-record. */
    val bitmapGeneration: Int = 0
) {
    /** True when any custom wallpaper (solid, image, or system) is actively displayed. */
    val hasActiveWallpaper: Boolean
        get() = when (mode) {
            WallpaperMode.NONE -> false
            WallpaperMode.SOLID_COLOR -> true
            WallpaperMode.CUSTOM_IMAGE, WallpaperMode.FAVORITE_IMAGE -> bitmap != null
            WallpaperMode.SYSTEM -> bitmap != null || useWindowWallpaper || systemPaletteColors.isNotEmpty()
        }

    /** Structural key for [com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop] static caches. */
    val renderKey: List<Any?>
        get() = listOf(mode, opacity, solidColorArgb, bitmapGeneration, useWindowWallpaper, systemPaletteColors.size)
}

/** Active persisted/previewed [ThemeConfig] provided at the root of [FurFlixTheme]. */
val LocalThemeConfig = compositionLocalOf { ThemeConfig() }

/** Active resolved [ThemeWallpaperState] provided at the root of [FurFlixTheme]. */
val LocalThemeWallpaperState = compositionLocalOf { ThemeWallpaperState() }

/** Active device Monet seed color ARGB (resolved once per composition/theme update). */
val LocalSystemSeedArgb = compositionLocalOf { ThemeConfig.DEFAULT_CUSTOM_ACCENT_ARGB }

/** True when Android predictive back transitions should be honored instead of legacy BackHandlers. */
val LocalPredictiveBackEnabled = compositionLocalOf { true }

/**
 * Loads and caches the active wallpaper bitmap & dominant seed color off the main thread.
 */
@Composable
fun rememberAppWallpaperState(themeConfig: ThemeConfig): ThemeWallpaperState {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val maxDimPx = remember(configuration.screenWidthDp, configuration.screenHeightDp, density.density) {
        val wPx = with(density) { configuration.screenWidthDp.dp.toPx() }
        val hPx = with(density) { configuration.screenHeightDp.dp.toPx() }
        max(wPx, hPx).roundToInt().coerceIn(1080, 2160)
    }

    var decodedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var systemPalette by remember { mutableStateOf<List<Color>>(emptyList()) }
    var useWindowWallpaper by remember { mutableStateOf(false) }
    var extractedSeed by remember { mutableStateOf<Long?>(null) }
    var bitmapGen by remember { mutableIntStateOf(0) }

    LaunchedEffect(
        themeConfig.wallpaperMode,
        themeConfig.wallpaperRevision,
        themeConfig.wallpaperSolidColorArgb,
        maxDimPx
    ) {
        when (themeConfig.wallpaperMode) {
            WallpaperMode.NONE -> {
                decodedBitmap = null
                systemPalette = emptyList()
                useWindowWallpaper = false
                extractedSeed = null
                bitmapGen++
            }
            WallpaperMode.SOLID_COLOR -> {
                decodedBitmap = null
                systemPalette = emptyList()
                useWindowWallpaper = false
                extractedSeed = ThemeConfig.forceOpaqueArgb(themeConfig.wallpaperSolidColorArgb)
                bitmapGen++
            }
            WallpaperMode.CUSTOM_IMAGE, WallpaperMode.FAVORITE_IMAGE -> {
                systemPalette = emptyList()
                useWindowWallpaper = false
                val file = WallpaperManagerStore.fileForMode(context, themeConfig.wallpaperMode)
                val bmp = file?.let { WallpaperManagerStore.loadDownsampledBitmap(it, maxDimPx) }
                decodedBitmap = bmp?.asImageBitmap()
                extractedSeed = bmp?.let { WallpaperManagerStore.extractSeedFromBitmap(it) }
                bitmapGen++
            }
            WallpaperMode.SYSTEM -> {
                val result = WallpaperManagerStore.loadSystemWallpaper(context, maxDimPx)
                val colors = result.paletteColorsArgb.map { Color(it) }
                systemPalette = colors
                if (result.bitmap != null) {
                    decodedBitmap = result.bitmap.asImageBitmap()
                    useWindowWallpaper = false
                    extractedSeed = result.paletteColorsArgb.firstOrNull()
                        ?: WallpaperManagerStore.extractSeedFromBitmap(result.bitmap)
                } else {
                    decodedBitmap = null
                    // Android 11+ (API 30+) supports Activity.setTranslucent(true) + FLAG_SHOW_WALLPAPER
                    // so the real (including live) system wallpaper shines straight through without
                    // READ_EXTERNAL_STORAGE. Older devices fall back to the WallpaperColors gradient.
                    useWindowWallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    extractedSeed = result.paletteColorsArgb.firstOrNull()
                }
                bitmapGen++
            }
        }
    }

    return remember(
        themeConfig.wallpaperMode,
        themeConfig.wallpaperOpacity,
        themeConfig.wallpaperSolidColorArgb,
        decodedBitmap,
        systemPalette,
        useWindowWallpaper,
        extractedSeed,
        bitmapGen
    ) {
        ThemeWallpaperState(
            mode = themeConfig.wallpaperMode,
            opacity = themeConfig.wallpaperOpacity.coerceIn(0f, 1f),
            solidColorArgb = themeConfig.wallpaperSolidColorArgb,
            bitmap = decodedBitmap,
            systemPaletteColors = systemPalette,
            useWindowWallpaper = useWindowWallpaper,
            extractedSeedArgb = extractedSeed,
            bitmapGeneration = bitmapGen
        )
    }
}

/**
 * Renders the active background wallpaper layer blended over [baseColor] according to
 * [ThemeWallpaperState.opacity]. When [ThemeWallpaperState.useWindowWallpaper] is active,
 * paints only the translucent dark scrim so the real system wallpaper behind the Activity shows.
 */
@Composable
fun AppWallpaperBackdrop(
    modifier: Modifier = Modifier,
    baseColor: Color = MaterialTheme.colorScheme.background,
    state: ThemeWallpaperState = LocalThemeWallpaperState.current,
    previewFallbackForWindowWallpaper: Boolean = false
) {
    val opacity = state.opacity.coerceIn(0f, 1f)
    when (state.mode) {
        WallpaperMode.NONE -> {
            Box(modifier = modifier.background(baseColor))
        }
        WallpaperMode.SOLID_COLOR -> {
            Box(modifier = modifier.background(baseColor)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(state.solidColorArgb).copy(alpha = opacity))
                )
            }
        }
        WallpaperMode.CUSTOM_IMAGE, WallpaperMode.FAVORITE_IMAGE -> {
            Box(modifier = modifier.background(baseColor)) {
                val bmp = state.bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = opacity,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        WallpaperMode.SYSTEM -> {
            val bmp = state.bitmap
            when {
                bmp != null -> {
                    Box(modifier = modifier.background(baseColor)) {
                        Image(
                            bitmap = bmp,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = opacity,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                state.useWindowWallpaper && !previewFallbackForWindowWallpaper -> {
                    Box(
                        modifier = modifier.background(
                            baseColor.copy(alpha = (1f - opacity).coerceIn(0f, 1f))
                        )
                    )
                }
                state.systemPaletteColors.isNotEmpty() -> {
                    val stops = if (state.systemPaletteColors.size == 1) {
                        listOf(
                            state.systemPaletteColors.first(),
                            state.systemPaletteColors.first().copy(alpha = 0.55f),
                            baseColor
                        )
                    } else {
                        state.systemPaletteColors
                    }
                    Box(modifier = modifier.background(baseColor)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = stops.map { it.copy(alpha = it.alpha * opacity) }
                                    )
                                )
                        )
                    }
                }
                else -> {
                    Box(modifier = modifier.background(baseColor))
                }
            }
        }
    }
}

/**
 * Standard root screen container color that stays transparent whenever Liquid Glass or
 * an active background wallpaper supplies the backdrop, and otherwise tracks the active
 * [MaterialTheme.colorScheme.background] (pure OLED black in classic mode, tinted in Monet).
 */
@Composable
fun appScreenContainerColor(
    fallback: Color = MaterialTheme.colorScheme.background
): Color {
    if (LocalLiquidGlassConfig.current.enabled || LocalThemeWallpaperState.current.hasActiveWallpaper) {
        return Color.Transparent
    }
    return fallback
}

/**
 * Returns a card surface color softened slightly when a background wallpaper is active
 * in non-Liquid-Glass mode so the wallpaper breathes through without sacrificing legibility.
 */
@Composable
fun appCardSurfaceColor(
    base: Color = MaterialTheme.colorScheme.surface
): Color {
    val wallpaper = LocalThemeWallpaperState.current
    if (!wallpaper.hasActiveWallpaper) return base
    val alpha = (0.94f - 0.28f * wallpaper.opacity.coerceIn(0f, 1f)).coerceIn(0.62f, 0.94f)
    return base.copy(alpha = alpha)
}
