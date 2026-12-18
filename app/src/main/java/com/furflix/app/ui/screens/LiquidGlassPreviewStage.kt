package com.furflix.app.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.ui.components.GlassBarTab
import com.furflix.app.ui.components.LocalHideBottomBarLabels
import com.furflix.app.ui.glass.LiquidGlassBottomBar
import com.furflix.app.ui.glass.LiquidGlassButton
import com.furflix.app.ui.glass.LiquidGlassIconButton
import com.furflix.app.ui.glass.LiquidGlassToggle
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.backdrop.LiquidGlassRenderTier
import com.furflix.app.ui.glass.backdrop.layerBackdrop
import com.furflix.app.ui.glass.backdrop.rememberLayerBackdrop
import com.furflix.app.ui.glass.liquidGlass
import com.furflix.app.ui.theme.Cyan
import com.furflix.app.ui.theme.Gold
import com.furflix.app.ui.theme.Pink

/**
 * Interactive live preview stage for [LiquidGlassSettingsScreen]:
 * renders 4 switchable colorful backdrops beneath real interactive iOS 26 Liquid Glass controls
 * (bottom tab bar, toggle, icon button, and capsule button) so optical changes apply live.
 */
@Composable
internal fun LiquidGlassLivePreviewStage(
    renderTier: LiquidGlassRenderTier,
    modifier: Modifier = Modifier
) {
    val style = LocalLiquidGlassStyle.current
    var sceneIndex by remember { mutableIntStateOf(0) }
    val previewBackdrop = rememberLayerBackdrop(staticKey = sceneIndex)
    var sampleTab by remember { mutableIntStateOf(0) }
    var sampleFav by remember { mutableStateOf(true) }
    var sampleSwitch by remember { mutableStateOf(true) }

    val stageCorner = style.scaledCorner(26.dp)
    val sceneLabel = when (sceneIndex) {
        0 -> stringResource(R.string.liquid_glass_preview_aurora)
        1 -> stringResource(R.string.liquid_glass_preview_sunset)
        2 -> stringResource(R.string.liquid_glass_preview_nebula)
        else -> stringResource(R.string.liquid_glass_preview_gallery)
    }
    val tierLabel = when (renderTier) {
        LiquidGlassRenderTier.FULL_AGSL_33 -> stringResource(R.string.liquid_glass_tier_agsl)
        LiquidGlassRenderTier.RENDER_EFFECT_31 -> stringResource(R.string.liquid_glass_tier_blur)
        LiquidGlassRenderTier.COMPAT_FALLBACK_26 -> stringResource(R.string.liquid_glass_tier_compat)
    }

    val previewTabs = listOf(
        GlassBarTab(stringResource(R.string.nav_tab_browse), Icons.Default.Home, Cyan),
        GlassBarTab(stringResource(R.string.nav_tab_search), Icons.Default.Search, Pink),
        GlassBarTab(stringResource(R.string.nav_tab_profile), Icons.Default.Person, Gold)
    )

    Box(
        modifier = modifier
            .height(204.dp)
            .clip(RoundedCornerShape(stageCorner))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(stageCorner))
    ) {
        // Layer 1: Colorful preview wallpaper recorded into previewBackdrop
        PreviewBackdropWallpaper(
            sceneIndex = sceneIndex,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(previewBackdrop)
        )

        // Layer 2: Real interactive Liquid Glass controls refracting previewBackdrop
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .liquidGlass(
                            backdrop = previewBackdrop,
                            shape = { CircleShape },
                            blurRadius = 6.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            shadow = false
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = tierLabel,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .liquidGlass(
                            backdrop = previewBackdrop,
                            shape = { CircleShape },
                            blurRadius = 6.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            shadow = false
                        )
                        .clickable { sceneIndex = (sceneIndex + 1) % 4 }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = sceneLabel,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    icon = if (sampleFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(R.string.action_favorite),
                    onClick = { sampleFav = !sampleFav },
                    backdrop = previewBackdrop,
                    iconTint = if (sampleFav) Pink else Color.White
                )
                LiquidGlassToggle(
                    checked = sampleSwitch,
                    onCheckedChange = { sampleSwitch = it },
                    backdrop = previewBackdrop
                )
                LiquidGlassButton(
                    onClick = { sceneIndex = (sceneIndex + 1) % 4 },
                    backdrop = previewBackdrop,
                    height = 42.dp
                ) {
                    Text(
                        text = stringResource(R.string.liquid_glass_preview_try),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val previewBarHeight by animateDpAsState(
                targetValue = if (LocalHideBottomBarLabels.current) 52.dp else 60.dp,
                label = "previewBottomBarHeight"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(previewBarHeight)
            ) {
                LiquidGlassBottomBar(
                    tabs = previewTabs,
                    selectedIndex = sampleTab,
                    onTabSelected = { sampleTab = it },
                    backdrop = previewBackdrop
                )
            }
        }
    }
}

@Composable
private fun PreviewBackdropWallpaper(
    sceneIndex: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (sceneIndex) {
            0 -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF0A1931), Color(0xFF1A103D), Color(0xFF071A2F))
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xFF00E5FF), Color.Transparent), Offset(w * 0.22f, h * 0.28f), w * 0.45f),
                    radius = w * 0.45f,
                    center = Offset(w * 0.22f, h * 0.28f)
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xFFFF2E93), Color.Transparent), Offset(w * 0.78f, h * 0.35f), w * 0.42f),
                    radius = w * 0.42f,
                    center = Offset(w * 0.78f, h * 0.35f)
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xFF7C3AED), Color.Transparent), Offset(w * 0.50f, h * 0.88f), w * 0.50f),
                    radius = w * 0.50f,
                    center = Offset(w * 0.50f, h * 0.88f)
                )
                val step = (w / 10f).coerceAtLeast(18f)
                var x = 0f
                while (x < w) {
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
                    x += step
                }
            }
            1 -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFF5F6D), Color(0xFFFFC371), Color(0xFF6A11CB))
                    )
                )
                drawCircle(Color(0xFFFFF1A8).copy(alpha = 0.65f), radius = h * 0.34f, center = Offset(w * 0.72f, h * 0.30f))
                drawCircle(Color(0xFF2575FC).copy(alpha = 0.55f), radius = h * 0.42f, center = Offset(w * 0.20f, h * 0.80f))
            }
            2 -> {
                val colors = listOf(
                    Color(0xFF00F5D4), Color(0xFF00BBF9), Color(0xFF9B5DE5),
                    Color(0xFFF15BB5), Color(0xFFFEE440), Color(0xFF00F5D4)
                )
                drawRect(brush = Brush.horizontalGradient(colors))
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.25f), Color.Transparent, Color.Black.copy(alpha = 0.45f))
                    )
                )
            }
            else -> {
                drawRect(Color(0xFF0A0C12))
                val cols = 4
                val rows = 2
                val gap = 8.dp.toPx()
                val tileW = (w - gap * (cols + 1)) / cols
                val tileH = (h - gap * (rows + 1)) / rows
                val palette = listOf(
                    listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)),
                    listOf(Color(0xFFF43F5E), Color(0xFFFB923C)),
                    listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)),
                    listOf(Color(0xFF10B981), Color(0xFF14B8A6)),
                    listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
                    listOf(Color(0xFF6366F1), Color(0xFF06B6D4)),
                    listOf(Color(0xFFEC4899), Color(0xFFF59E0B)),
                    listOf(Color(0xFF22C55E), Color(0xFF3B82F6))
                )
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val left = gap + c * (tileW + gap)
                        val top = gap + r * (tileH + gap)
                        val pair = palette[(r * cols + c) % palette.size]
                        drawRoundRect(
                            brush = Brush.linearGradient(pair, Offset(left, top), Offset(left + tileW, top + tileH)),
                            topLeft = Offset(left, top),
                            size = Size(tileW, tileH),
                            cornerRadius = CornerRadius(12.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}
