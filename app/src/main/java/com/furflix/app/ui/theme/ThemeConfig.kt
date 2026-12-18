package com.furflix.app.ui.theme

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Source mode for the global app background wallpaper layer.
 */
@Serializable
enum class WallpaperMode {
    NONE,
    SOLID_COLOR,
    SYSTEM,
    CUSTOM_IMAGE,
    FAVORITE_IMAGE
}

/**
 * Source of the active accent (or Monet seed) color.
 */
@Serializable
enum class ThemeAccentSource {
    /** Uses the legacy [ThemePreference] swatch stored in `theme_id`. */
    PRESET,
    /** Uses [ThemeConfig.customAccentArgb]. */
    CUSTOM,
    /** Extracts the dynamic seed color from the device wallpaper / Android 12+ Material You. */
    SYSTEM,
    /** Extracts the dominant seed color from the active in-app background wallpaper. */
    APP_WALLPAPER
}

/**
 * Material 3 dynamic palette variants matching Material Color Utilities.
 */
@Serializable
enum class ThemePaletteStyle {
    TONAL_SPOT,
    VIBRANT,
    EXPRESSIVE,
    NEUTRAL,
    MONOCHROME,
    FIDELITY,
    CONTENT,
    RAINBOW,
    FRUIT_SALAD
}

/**
 * Material 3 color specification version.
 */
@Serializable
enum class ThemeColorSpec {
    /** Classic Material 3 / Material You (2021) tonal role mapping. */
    SPEC_2021,
    /** Material 3 Expressive (2025) tonal role mapping with richer surface stepping and contrast. */
    SPEC_2025
}

/**
 * Persistent configuration for app wallpaper, Monet dynamic color, accent color,
 * palette style, and Material color spec.
 *
 * Pure Kotlin + kotlinx.serialization (no Android or Compose dependencies) so it can
 * be shared with [com.furflix.app.data.model.SettingsBackup] and verified in JVM tests.
 */
@Serializable
data class ThemeConfig(
    val wallpaperMode: WallpaperMode = WallpaperMode.NONE,
    /** Visible opacity of the wallpaper over the base theme background (0.0 .. 1.0). */
    val wallpaperOpacity: Float = DEFAULT_WALLPAPER_OPACITY,
    /** Solid background ARGB color used when [wallpaperMode] is [WallpaperMode.SOLID_COLOR]. */
    val wallpaperSolidColorArgb: Long = DEFAULT_SOLID_WALLPAPER_ARGB,
    /** Monotonic cache-busting stamp updated whenever a custom/favorite wallpaper file changes. */
    val wallpaperRevision: Long = 0L,
    /** Submission ID recorded when [wallpaperMode] is [WallpaperMode.FAVORITE_IMAGE]. */
    val wallpaperFavoriteId: String = "",
    /** Submission title recorded when [wallpaperMode] is [WallpaperMode.FAVORITE_IMAGE]. */
    val wallpaperFavoriteTitle: String = "",
    /** Enables full tonal Material You / Monet scheme generation from the resolved seed color. */
    val monetEnabled: Boolean = false,
    /** Determines which seed/accent color drives the active theme. */
    val accentSource: ThemeAccentSource = ThemeAccentSource.PRESET,
    /** Custom ARGB accent/seed color used when [accentSource] is [ThemeAccentSource.CUSTOM]. */
    val customAccentArgb: Long = DEFAULT_CUSTOM_ACCENT_ARGB,
    /** Palette algorithm used when [monetEnabled] is true. */
    val paletteStyle: ThemePaletteStyle = ThemePaletteStyle.TONAL_SPOT,
    /** Material 3 color spec version used when [monetEnabled] is true. */
    val colorSpec: ThemeColorSpec = ThemeColorSpec.SPEC_2025
) {
    /** Clamps numeric values, forces opaque ARGB colors, and trims stored metadata. */
    fun normalized(): ThemeConfig = copy(
        wallpaperOpacity = if (wallpaperOpacity.isFinite()) {
            wallpaperOpacity.coerceIn(0f, 1f)
        } else {
            DEFAULT_WALLPAPER_OPACITY
        },
        wallpaperSolidColorArgb = forceOpaqueArgb(wallpaperSolidColorArgb),
        wallpaperRevision = wallpaperRevision.coerceAtLeast(0L),
        wallpaperFavoriteId = wallpaperFavoriteId.trim().take(32),
        wallpaperFavoriteTitle = wallpaperFavoriteTitle.trim().take(120),
        customAccentArgb = forceOpaqueArgb(customAccentArgb)
    )

    /**
     * Returns a portable copy suitable for JSON settings backup.
     * Local device-only image wallpapers are dropped because the image bytes are not embedded.
     */
    fun forBackup(): ThemeConfig {
        val clean = normalized()
        val hasLocalImage = clean.wallpaperMode == WallpaperMode.CUSTOM_IMAGE ||
            clean.wallpaperMode == WallpaperMode.FAVORITE_IMAGE
        val portableMode = if (hasLocalImage) WallpaperMode.NONE else clean.wallpaperMode
        val portableAccentSource = if (portableMode == WallpaperMode.NONE &&
            clean.accentSource == ThemeAccentSource.APP_WALLPAPER
        ) {
            ThemeAccentSource.PRESET
        } else {
            clean.accentSource
        }
        return clean.copy(
            wallpaperMode = portableMode,
            wallpaperRevision = 0L,
            wallpaperFavoriteId = "",
            wallpaperFavoriteTitle = "",
            accentSource = portableAccentSource
        )
    }

    /** True when the current mode can supply a real wallpaper seed color. */
    fun supportsWallpaperAccent(): Boolean = wallpaperMode != WallpaperMode.NONE

    fun encodeJson(): String = codecJson.encodeToString(serializer(), normalized())

    companion object {
        const val DEFAULT_WALLPAPER_OPACITY = 0.35f
        const val DEFAULT_SOLID_WALLPAPER_ARGB = 0xFF0D1B2AL
        const val DEFAULT_CUSTOM_ACCENT_ARGB = 0xFF4A9BD9L

        /** Curated dark/atmospheric swatches for the solid-color wallpaper picker. */
        val SOLID_WALLPAPER_SWATCHES: List<Long> = listOf(
            0xFF0D1B2AL, // Deep navy
            0xFF111827L, // Slate charcoal
            0xFF1B1B2FL, // Midnight indigo
            0xFF1A1423L, // Deep plum
            0xFF0F241EL, // Forest pine
            0xFF102A33L, // Abyssal teal
            0xFF2B1920L, // Wine shadow
            0xFF261C15L, // Espresso umber
            0xFF1F2421L, // Moss obsidian
            0xFF1C1C1EL  // Graphite
        )

        /** Curated vivid accent swatches complementing the legacy [ThemePreference] presets. */
        val ACCENT_SWATCHES: List<Long> = listOf(
            0xFF4A9BD9L, // FurAffinity blue
            0xFF6750A4L, // Material violet
            0xFF3B82F6L, // Cobalt blue
            0xFF06B6D4L, // Cyan
            0xFF10B981L, // Emerald
            0xFF84CC16L, // Lime
            0xFFF59E0BL, // Amber
            0xFFF97316L, // Tangerine
            0xFFEF4444L, // Coral red
            0xFFEC4899L  // Rose
        )

        private val codecJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun forceOpaqueArgb(argb: Long): Long = 0xFF000000L or (argb and 0x00FFFFFFL)

        fun decodeJson(raw: String?): ThemeConfig {
            if (raw.isNullOrBlank()) return ThemeConfig()
            return try {
                codecJson.decodeFromString(serializer(), raw).normalized()
            } catch (_: Exception) {
                ThemeConfig()
            }
        }

        /** Formats an ARGB value as `#RRGGBB`. */
        fun formatHexRgb(argb: Long): String {
            val rgb = (argb and 0x00FFFFFFL).toInt()
            return String.format(java.util.Locale.ROOT, "#%06X", rgb)
        }

        /** Parses `#RRGGBB` or `RRGGBB` (optionally with alpha `#AARRGGBB`, forced opaque). */
        fun parseHexRgb(raw: String): Long? {
            val cleaned = raw.trim().removePrefix("#")
            val hex = when (cleaned.length) {
                6 -> cleaned
                8 -> cleaned.substring(2)
                else -> return null
            }
            val parsed = hex.toLongOrNull(16) ?: return null
            return forceOpaqueArgb(parsed)
        }
    }
}
