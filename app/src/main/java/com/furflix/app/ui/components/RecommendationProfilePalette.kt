package com.furflix.app.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.model.WeightedTerm
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.ui.theme.FA_Accent
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Harmonized Material 3 Expressive tonal palette for the User Profile bento dashboard
 * and its drill-down sub-pages (uses dynamic wallpaper colors on Android 12+ when the
 * neutral default theme is active, otherwise derives a calm tonal ramp from the app accent
 * or fresh sage-emerald seed).
 */
data class ExpressiveProfilePalette(
    val isDark: Boolean,
    val canvas: Color,
    val cardHero: Color,
    val cardMint: Color,
    val cardSoft: Color,
    val cardNeutral: Color,
    val cardError: Color,
    val cardRibbon: Color,
    val cardBanner: Color,
    val onCardBanner: Color,
    val cardBannerButton: Color,
    val onCardBannerButton: Color,
    val accent: Color,
    val accentStrong: Color,
    val onAccentStrong: Color,
    val secondary: Color,
    val tertiary: Color,
    val error: Color,
    val reserveDrain: Color,
    val activeCardBorder: Color,
    val pillAccentBg: Color,
    val pillAccentFg: Color,
    val pillSoftBg: Color,
    val pillSoftFg: Color,
    val pillMutedBg: Color,
    val pillMutedFg: Color,
    val barTrack: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val watermark: Color,
    val gridLine: Color,
    val waveLine: Color,
    val chartColors: List<Color>
)

@Composable
fun rememberExpressiveProfilePalette(): ExpressiveProfilePalette {
    val context = LocalContext.current
    val base = MaterialTheme.colorScheme
    val isDark = base.background.luminance() < 0.5f
    val isNeutralSeed = base.primary == FA_Accent
    return remember(isDark, base.primary, base.secondary, base.tertiary, isNeutralSeed) {
        val (seedPrimary, seedSecondary, seedTertiary) = if (isNeutralSeed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dyn = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            Triple(dyn.primary, dyn.secondary, dyn.tertiary)
        } else if (isNeutralSeed) {
            Triple(
                if (isDark) Color(0xFF4ADE80) else Color(0xFF006D3B),
                if (isDark) Color(0xFF5EEAD4) else Color(0xFF006A60),
                if (isDark) Color(0xFF93C5FD) else Color(0xFF3A608F)
            )
        } else {
            Triple(base.primary, base.secondary, base.tertiary)
        }
        val err = if (isDark) Color(0xFFF28B82) else Color(0xFFBA1A1A)
        val drain = if (isDark) Color(0xFFFF6B93) else Color(0xFFE11D48)
        if (isDark) {
            val ink = Color(0xFF0D110E)
            val white = Color(0xFFF0F4F0)
            val pillBg = lerp(seedPrimary, Color(0xFF00E676), 0.32f)
            val pillFg = if (pillBg.luminance() > 0.36f) Color(0xFF04210E) else Color(0xFFF4FFF7)
            val banner = lerp(Color(0xFF103429), seedSecondary, 0.36f)
            ExpressiveProfilePalette(
                isDark = true,
                canvas = lerp(ink, seedPrimary, 0.04f),
                cardHero = lerp(Color(0xFF141B16), seedPrimary, 0.13f),
                cardMint = lerp(Color(0xFF13221A), seedSecondary, 0.22f),
                cardSoft = lerp(Color(0xFF141C16), seedPrimary, 0.11f),
                cardNeutral = lerp(Color(0xFF141815), seedPrimary, 0.06f),
                cardError = lerp(Color(0xFF1E1414), err, 0.14f),
                cardRibbon = lerp(Color(0xFF11261E), seedSecondary, 0.24f),
                cardBanner = banner,
                onCardBanner = Color(0xFFE8FFF5),
                cardBannerButton = lerp(seedSecondary, Color(0xFF69F0AE), 0.35f),
                onCardBannerButton = Color(0xFF032316),
                accent = lerp(seedPrimary, white, 0.18f),
                accentStrong = lerp(seedPrimary, Color(0xFF0B3D24), 0.28f),
                onAccentStrong = Color(0xFFF4FFF7),
                secondary = lerp(seedSecondary, white, 0.15f),
                tertiary = lerp(seedTertiary, white, 0.15f),
                error = err,
                reserveDrain = drain,
                activeCardBorder = lerp(seedPrimary, white, 0.22f).copy(alpha = 0.72f),
                pillAccentBg = pillBg,
                pillAccentFg = pillFg,
                pillSoftBg = lerp(Color(0xFF1A2A24), seedSecondary, 0.28f),
                pillSoftFg = lerp(white, seedSecondary, 0.25f),
                pillMutedBg = lerp(Color(0xFF212B23), seedPrimary, 0.14f),
                pillMutedFg = lerp(white, seedPrimary, 0.10f),
                barTrack = lerp(Color(0xFF243027), seedPrimary, 0.10f),
                textPrimary = lerp(white, seedPrimary, 0.05f),
                textSecondary = lerp(Color(0xFF9AA89D), seedPrimary, 0.08f),
                watermark = lerp(white, seedPrimary, 0.25f).copy(alpha = 0.07f),
                gridLine = white.copy(alpha = 0.08f),
                waveLine = white.copy(alpha = 0.20f),
                chartColors = listOf(
                    lerp(seedPrimary, Color(0xFF00E676), 0.35f),
                    Color(0xFFF48FB1),
                    Color(0xFF64B5F6),
                    lerp(seedSecondary, Color(0xFF4DD0E1), 0.35f),
                    Color(0xFFFFD54F),
                    lerp(seedTertiary, Color(0xFFB39DDB), 0.35f),
                    err
                )
            )
        } else {
            val paper = Color(0xFFF4F7F2)
            val ink = Color(0xFF141E16)
            val pillBg = lerp(seedPrimary, Color(0xFF52F76C), 0.52f)
            val pillFg = if (pillBg.luminance() > 0.34f) Color(0xFF002B14) else Color.White
            val banner = lerp(Color(0xFFA7F0D1), seedSecondary, 0.16f)
            ExpressiveProfilePalette(
                isDark = false,
                canvas = lerp(paper, seedPrimary, 0.03f),
                cardHero = lerp(Color(0xFFE5EFE2), seedPrimary, 0.12f),
                cardMint = lerp(Color(0xFFC8EBD5), seedSecondary, 0.16f),
                cardSoft = lerp(Color(0xFFE3EEE0), seedPrimary, 0.11f),
                cardNeutral = lerp(Color(0xFFEDF2EB), seedPrimary, 0.05f),
                cardError = lerp(Color(0xFFF7E5E4), err, 0.10f),
                cardRibbon = lerp(Color(0xFFC5EED9), seedSecondary, 0.14f),
                cardBanner = banner,
                onCardBanner = Color(0xFF052E20),
                cardBannerButton = lerp(seedPrimary, Color(0xFF004D36), 0.45f),
                onCardBannerButton = Color(0xFFEFFFF7),
                accent = lerp(seedPrimary, ink, 0.18f),
                accentStrong = lerp(seedPrimary, Color(0xFF004D25), 0.22f),
                onAccentStrong = Color.White,
                secondary = lerp(seedSecondary, ink, 0.12f),
                tertiary = lerp(seedTertiary, ink, 0.12f),
                error = err,
                reserveDrain = drain,
                activeCardBorder = lerp(seedPrimary, Color(0xFF005C2E), 0.25f).copy(alpha = 0.65f),
                pillAccentBg = pillBg,
                pillAccentFg = pillFg,
                pillSoftBg = lerp(Color(0xFFBFE6DB), seedSecondary, 0.18f),
                pillSoftFg = Color(0xFF063029),
                pillMutedBg = lerp(Color(0xFFC3D1C0), seedPrimary, 0.12f),
                pillMutedFg = ink,
                barTrack = lerp(Color(0xFFCDD8CA), seedPrimary, 0.08f),
                textPrimary = ink,
                textSecondary = lerp(Color(0xFF49574B), seedPrimary, 0.08f),
                watermark = lerp(ink, seedPrimary, 0.35f).copy(alpha = 0.07f),
                gridLine = ink.copy(alpha = 0.08f),
                waveLine = ink.copy(alpha = 0.22f),
                chartColors = listOf(
                    lerp(seedPrimary, Color(0xFF00894B), 0.35f),
                    Color(0xFFC2185B),
                    Color(0xFF1976D2),
                    Color(0xFF00796B),
                    Color(0xFFF57C00),
                    Color(0xFF5E35B1),
                    err
                )
            )
        }
    }
}

/**
 * Mode-specific animated visual theme tokens for the 3 playful semen stats modes:
 * - [ReserveStatsMode.RESERVE]: Classic Emerald Reserve Tank
 * - [ReserveStatsMode.DISCIPLINE]: Zen Jade & Holy Gold Willpower Vault ("自律")
 * - [ReserveStatsMode.BURST]: Electric Hot Magenta & Plasma Coral Cum Pool ("射爆" / "精液池")
 */
data class ReserveModeTheme(
    val cardBg: Color,
    val cardAltBg: Color,
    val ribbonBg: Color,
    val accent: Color,
    val accentStrong: Color,
    val onAccentStrong: Color,
    val highlight: Color,
    val eventAccent: Color,
    val pillActiveBg: Color,
    val pillActiveFg: Color,
    val badgeBg: Color,
    val badgeFg: Color,
    val borderColor: Color
)

@Composable
fun rememberReserveModeTheme(
    mode: ReserveStatsMode,
    palette: ExpressiveProfilePalette
): ReserveModeTheme {
    val target = remember(mode, palette) {
        when (mode) {
            ReserveStatsMode.RESERVE -> ReserveModeTheme(
                cardBg = palette.cardHero,
                cardAltBg = palette.cardMint,
                ribbonBg = palette.cardRibbon,
                accent = palette.accent,
                accentStrong = palette.accentStrong,
                onAccentStrong = palette.onAccentStrong,
                highlight = palette.reserveDrain,
                eventAccent = palette.reserveDrain,
                pillActiveBg = palette.pillAccentBg,
                pillActiveFg = palette.pillAccentFg,
                badgeBg = palette.pillSoftBg,
                badgeFg = palette.pillSoftFg,
                borderColor = palette.activeCardBorder
            )
            ReserveStatsMode.DISCIPLINE -> if (palette.isDark) {
                ReserveModeTheme(
                    cardBg = Color(0xFF0E2320),
                    cardAltBg = Color(0xFF132D27),
                    ribbonBg = Color(0xFF112925),
                    accent = Color(0xFF2DD4BF),
                    accentStrong = Color(0xFF14B8A6),
                    onAccentStrong = Color(0xFF03211C),
                    highlight = Color(0xFFFBBF24),
                    eventAccent = Color(0xFFF59E0B),
                    pillActiveBg = Color(0xFF1E4C44),
                    pillActiveFg = Color(0xFFA7F3D0),
                    badgeBg = Color(0xFF2A2614),
                    badgeFg = Color(0xFFFDE68A),
                    borderColor = Color(0xFF2DD4BF).copy(alpha = 0.72f)
                )
            } else {
                ReserveModeTheme(
                    cardBg = Color(0xFFD9F3EC),
                    cardAltBg = Color(0xFFC8ECE2),
                    ribbonBg = Color(0xFFC5ECE3),
                    accent = Color(0xFF0F766E),
                    accentStrong = Color(0xFF0D6E64),
                    onAccentStrong = Color(0xFFF2FFFC),
                    highlight = Color(0xFFD97706),
                    eventAccent = Color(0xFFD97706),
                    pillActiveBg = Color(0xFF0D9488),
                    pillActiveFg = Color(0xFFF0FDFA),
                    badgeBg = Color(0xFFFEF3C7),
                    badgeFg = Color(0xFF92400E),
                    borderColor = Color(0xFF0F766E).copy(alpha = 0.65f)
                )
            }
            ReserveStatsMode.BURST -> if (palette.isDark) {
                ReserveModeTheme(
                    cardBg = Color(0xFF26101D),
                    cardAltBg = Color(0xFF321325),
                    ribbonBg = Color(0xFF2D1221),
                    accent = Color(0xFFFF3D9A),
                    accentStrong = Color(0xFFFF2E88),
                    onAccentStrong = Color(0xFFFFF5FA),
                    highlight = Color(0xFFFF7A3D),
                    eventAccent = Color(0xFFFF6B35),
                    pillActiveBg = Color(0xFFFF2E88),
                    pillActiveFg = Color(0xFFFFF5FA),
                    badgeBg = Color(0xFF3B1A15),
                    badgeFg = Color(0xFFFFB088),
                    borderColor = Color(0xFFFF3D9A).copy(alpha = 0.78f)
                )
            } else {
                ReserveModeTheme(
                    cardBg = Color(0xFFFBE0EE),
                    cardAltBg = Color(0xFFF8CFE4),
                    ribbonBg = Color(0xFFF7D1E5),
                    accent = Color(0xFFD81B60),
                    accentStrong = Color(0xFFC2185B),
                    onAccentStrong = Color(0xFFFFF5FA),
                    highlight = Color(0xFFEA580C),
                    eventAccent = Color(0xFFEA580C),
                    pillActiveBg = Color(0xFFD81B60),
                    pillActiveFg = Color(0xFFFFF5FA),
                    badgeBg = Color(0xFFFFEDD5),
                    badgeFg = Color(0xFF9A3412),
                    borderColor = Color(0xFFD81B60).copy(alpha = 0.68f)
                )
            }
        }
    }
    val spec = tween<Color>(durationMillis = 420, easing = FastOutSlowInEasing)
    val cardBg by animateColorAsState(target.cardBg, spec, label = "modeCardBg")
    val cardAltBg by animateColorAsState(target.cardAltBg, spec, label = "modeCardAltBg")
    val ribbonBg by animateColorAsState(target.ribbonBg, spec, label = "modeRibbonBg")
    val accent by animateColorAsState(target.accent, spec, label = "modeAccent")
    val accentStrong by animateColorAsState(target.accentStrong, spec, label = "modeAccentStrong")
    val onAccentStrong by animateColorAsState(target.onAccentStrong, spec, label = "modeOnAccentStrong")
    val highlight by animateColorAsState(target.highlight, spec, label = "modeHighlight")
    val eventAccent by animateColorAsState(target.eventAccent, spec, label = "modeEventAccent")
    val pillActiveBg by animateColorAsState(target.pillActiveBg, spec, label = "modePillBg")
    val pillActiveFg by animateColorAsState(target.pillActiveFg, spec, label = "modePillFg")
    val badgeBg by animateColorAsState(target.badgeBg, spec, label = "modeBadgeBg")
    val badgeFg by animateColorAsState(target.badgeFg, spec, label = "modeBadgeFg")
    val borderColor by animateColorAsState(target.borderColor, spec, label = "modeBorder")

    return ReserveModeTheme(
        cardBg = cardBg,
        cardAltBg = cardAltBg,
        ribbonBg = ribbonBg,
        accent = accent,
        accentStrong = accentStrong,
        onAccentStrong = onAccentStrong,
        highlight = highlight,
        eventAccent = eventAccent,
        pillActiveBg = pillActiveBg,
        pillActiveFg = pillActiveFg,
        badgeBg = badgeBg,
        badgeFg = badgeFg,
        borderColor = borderColor
    )
}

@Composable
fun BehaviorLegendRow(dotColor: Color, label: String, value: String, palette: ExpressiveProfilePalette) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
fun SparklineMetricCard(
    title: String,
    bigValue: String,
    unit: String,
    valueColor: Color,
    topStat: String,
    bottomStat: String,
    sparkline: List<Float>,
    sparkColor: Color,
    palette: ExpressiveProfilePalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    ExpressiveBentoCard(
        containerColor = palette.cardNeutral,
        corner = 22.dp,
        selected = selected,
        selectedBorderColor = palette.activeCardBorder,
        onClick = onClick,
        modifier = modifier.height(128.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.weight(1f)) {
                        Text(
                            text = bigValue,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = valueColor,
                            maxLines = 1,
                            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
                        )
                        Text(
                            text = unit,
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(bottom = 3.dp, start = 2.dp)
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(topStat, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1)
                        Text(bottomStat, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1)
                    }
                }
            }
            BottomSparkline(values = sparkline, lineColor = sparkColor)
        }
    }
}

@Composable
fun PreferencePreviewRow(
    term: WeightedTerm,
    badgeColor: Color,
    prefix: String,
    palette: ExpressiveProfilePalette,
    onClick: () -> Unit,
    displayName: String = term.key,
    trailingText: String? = null,
    avatarUsername: String? = null,
    rankBadge: Int? = null,
    customBadgeText: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!avatarUsername.isNullOrBlank()) {
            val avatarUrl = remember(avatarUsername) { FurAffinityScraper.resolveAvatarUrl("", avatarUsername) }
            UserAvatar(
                url = avatarUrl,
                contentDescription = displayName,
                size = 36.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = if (palette.isDark) 0.24f else 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (rankBadge != null) "#$rankBadge" else (displayName.firstOrNull()?.uppercaseChar()?.toString() ?: prefix),
                    fontSize = if (rankBadge != null) 12.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = displayName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (term.isCustom && !customBadgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.pillSoftBg)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = customBadgeText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.pillSoftFg,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = trailingText ?: String.format(Locale.US, "%.1f · %d%%", term.score, (term.normalized * 100f).roundToInt()),
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                )
            }
            if (prefix == "#") {
                ProfileTagTranslationText(
                    rawTag = term.key,
                    color = palette.textSecondary,
                    fontSize = 11.sp
                )
            }
            DottedProgressTrack(
                fraction = term.normalized,
                fillColor = palette.accentStrong,
                trackColor = palette.barTrack
            )
        }
    }
}
