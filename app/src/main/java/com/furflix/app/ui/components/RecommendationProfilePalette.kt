package com.furflix.app.ui.components

import android.os.Build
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
import com.furflix.app.data.model.WeightedTerm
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
    val accent: Color,
    val accentStrong: Color,
    val onAccentStrong: Color,
    val secondary: Color,
    val tertiary: Color,
    val error: Color,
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
        if (isDark) {
            val ink = Color(0xFF0D110E)
            val white = Color(0xFFF0F4F0)
            ExpressiveProfilePalette(
                isDark = true,
                canvas = lerp(ink, seedPrimary, 0.04f),
                cardHero = lerp(Color(0xFF141B16), seedPrimary, 0.13f),
                cardMint = lerp(Color(0xFF13221A), seedSecondary, 0.22f),
                cardSoft = lerp(Color(0xFF141C16), seedPrimary, 0.11f),
                cardNeutral = lerp(Color(0xFF141815), seedPrimary, 0.06f),
                cardError = lerp(Color(0xFF1E1414), err, 0.14f),
                accent = lerp(seedPrimary, white, 0.18f),
                accentStrong = lerp(seedPrimary, Color(0xFF0B3D24), 0.28f),
                onAccentStrong = Color(0xFFF4FFF7),
                secondary = lerp(seedSecondary, white, 0.15f),
                tertiary = lerp(seedTertiary, white, 0.15f),
                error = err,
                pillAccentBg = lerp(seedPrimary, Color(0xFF00C853), 0.30f),
                pillAccentFg = Color(0xFF04210E),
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
            ExpressiveProfilePalette(
                isDark = false,
                canvas = lerp(paper, seedPrimary, 0.03f),
                cardHero = lerp(Color(0xFFE5EFE2), seedPrimary, 0.12f),
                cardMint = lerp(Color(0xFFC8EBD5), seedSecondary, 0.16f),
                cardSoft = lerp(Color(0xFFE3EEE0), seedPrimary, 0.11f),
                cardNeutral = lerp(Color(0xFFEDF2EB), seedPrimary, 0.05f),
                cardError = lerp(Color(0xFFF7E5E4), err, 0.10f),
                accent = lerp(seedPrimary, ink, 0.18f),
                accentStrong = lerp(seedPrimary, Color(0xFF004D25), 0.22f),
                onAccentStrong = Color.White,
                secondary = lerp(seedSecondary, ink, 0.12f),
                tertiary = lerp(seedTertiary, ink, 0.12f),
                error = err,
                pillAccentBg = lerp(seedPrimary, Color(0xFF00D67D), 0.45f),
                pillAccentFg = Color(0xFF002B14),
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
    modifier: Modifier = Modifier
) {
    ExpressiveBentoCard(
        containerColor = palette.cardNeutral,
        corner = 22.dp,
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(badgeColor.copy(alpha = if (palette.isDark) 0.24f else 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = term.key.firstOrNull()?.uppercaseChar()?.toString() ?: prefix,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = term.key,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format(Locale.US, "%.1f · %d%%", term.score, (term.normalized * 100f).roundToInt()),
                    fontSize = 11.sp,
                    color = palette.textSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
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
