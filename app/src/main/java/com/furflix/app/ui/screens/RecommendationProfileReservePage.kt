package com.furflix.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.model.ReserveStatus
import com.furflix.app.data.model.ReserveTier
import com.furflix.app.ui.components.AnimatedCounterText
import com.furflix.app.ui.components.DetailedReserveChart
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveSegmentedPills
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.HeroChartModeToggle
import com.furflix.app.ui.components.ReserveModeAmbientCanvas
import com.furflix.app.ui.components.ReserveModeTheme
import com.furflix.app.ui.components.StaggeredProfileReveal
import com.furflix.app.ui.components.TriMetricRibbon
import com.furflix.app.ui.components.ViscousLiquidMlBar
import com.furflix.app.ui.components.rememberReserveModeTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact 3-mode segmented switcher pill strip (Classic Reserve / Discipline / Burst Pool)
 * usable inline inside the overview hero card.
 */
@Composable
internal fun ReserveModeCompactSwitcher(
    selectedMode: ReserveStatsMode,
    modeTheme: ReserveModeTheme,
    palette: ExpressiveProfilePalette,
    onSelectMode: (ReserveStatsMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val modes = ReserveStatsMode.entries
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(palette.barTrack.copy(alpha = if (palette.isDark) 0.60f else 0.48f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        modes.forEach { mode ->
            val selected = mode == selectedMode
            val bg by animateColorAsState(
                targetValue = if (selected) modeTheme.accentStrong else Color.Transparent,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "compactModeBg_${mode.key}"
            )
            val fg by animateColorAsState(
                targetValue = if (selected) modeTheme.onAccentStrong else palette.textSecondary,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "compactModeFg_${mode.key}"
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable {
                        if (!selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMode(mode)
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = reserveModeIcon(mode),
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = reserveModeShortLabel(mode),
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Sub-page: Playful multi-mode semen telemetry page supporting Classic Reserve ("精液储量"),
 * Discipline ("自律"), and Burst Pool ("射爆" / "精液池") — each with dedicated calculation,
 * animated ambient canvas, viscous white liquid mL bar, theme colors, metrics, and copy.
 */
@Composable
internal fun ReserveDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onSelectMode: (ReserveStatsMode) -> Unit
) {
    val reserve = insight.reserve
    val mode = reserve.mode
    val modeTheme = rememberReserveModeTheme(mode, palette)
    var windowIdx by rememberSaveable { mutableIntStateOf(2) }
    var showLine by rememberSaveable { mutableStateOf(true) }
    var showExplain by rememberSaveable(mode) { mutableStateOf(true) }

    val sliceHours = when (windowIdx) {
        0 -> 6
        1 -> 12
        else -> 24
    }
    val levels = reserve.hourlyLevels.takeLast(sliceHours)
    val drains = reserve.hourlyDrains.takeLast(sliceHours)
    val minPct = ((levels.minOrNull() ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
    val maxPct = ((levels.maxOrNull() ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
    val avgPct = (levels.average().takeIf { !it.isNaN() }?.times(100.0)?.roundToInt() ?: 0).coerceIn(0, 100)

    val modes = ReserveStatsMode.entries
    val selectedModeIdx = modes.indexOf(mode).coerceAtLeast(0)

    // 1. Prominent 3-mode selector bar
    StaggeredProfileReveal(index = 0) {
        ExpressiveSegmentedPills(
            options = listOf(
                stringResource(R.string.user_profile_sub_reserve),
                stringResource(R.string.user_profile_mode_discipline_short),
                stringResource(R.string.user_profile_mode_burst_short)
            ),
            selectedIndex = selectedModeIdx,
            palette = palette,
            activeBgOverride = modeTheme.accentStrong,
            activeFgOverride = modeTheme.onAccentStrong,
            onSelect = { onSelectMode(modes[it]) }
        )
    }

    // 2. Mode-themed Hero Header with Ambient Canvas + Big Rolling Metric + Viscous Liquid mL Bar
    val displayPercent = if (mode == ReserveStatsMode.BURST) reserve.overflowPercent else reserve.percent
    val mlLabel = if (mode == ReserveStatsMode.BURST && reserve.currentMl > reserve.capacityMl) {
        stringResource(R.string.user_profile_burst_ml_overflow_fmt, reserve.currentMl, reserve.capacityMl)
    } else {
        stringResource(R.string.user_profile_reserve_ml_fmt, reserve.currentMl, reserve.capacityMl)
    }
    val statusBg = reserveStatusContainerColor(reserve, modeTheme, palette)
    val statusFg = reserveStatusContentColor(reserve, modeTheme, palette)

    StaggeredProfileReveal(index = 1) {
        ExpressiveBentoCard(
            containerColor = modeTheme.cardBg,
            corner = 28.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                ReserveModeAmbientCanvas(
                    mode = mode,
                    accent = modeTheme.accent,
                    highlight = modeTheme.highlight,
                    isActivePulse = reserve.isDraining || reserve.overflowPercent >= 100,
                    modifier = Modifier.matchParentSize()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = reserveModeTitle(mode),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = modeTheme.accent
                            )
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                AnimatedCounterText(
                                    value = displayPercent,
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        mode == ReserveStatsMode.BURST && reserve.overflowPercent >= 100 -> modeTheme.accent
                                        mode != ReserveStatsMode.BURST && reserve.percent < 20 -> modeTheme.eventAccent
                                        else -> palette.textPrimary
                                    }
                                )
                                Text(
                                    text = "%",
                                    fontSize = 16.sp,
                                    color = palette.textSecondary,
                                    modifier = Modifier.padding(bottom = 7.dp)
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExpressiveStatusPill(
                                text = reserveStatusLabel(reserve),
                                containerColor = statusBg,
                                contentColor = statusFg,
                                leading = {
                                    Icon(
                                        imageVector = reserveModeIcon(mode),
                                        contentDescription = null,
                                        tint = statusFg,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            )
                            ExpressiveStatusPill(
                                text = reserveModeBadgeLabel(mode),
                                containerColor = modeTheme.badgeBg,
                                contentColor = modeTheme.badgeFg
                            )
                        }
                    }

                    // Prominent white viscous liquid mL gauge
                    ViscousLiquidMlBar(
                        currentMl = reserve.currentMl,
                        capacityMl = reserve.capacityMl,
                        labelText = mlLabel,
                        mode = mode,
                        palette = palette,
                        height = 44.dp,
                        accentRim = modeTheme.accent
                    )
                }
            }
        }
    }

    // 3. Mode-specific primary 3-metric ribbon
    StaggeredProfileReveal(index = 2) {
        val primaryItems = when (mode) {
            ReserveStatsMode.RESERVE -> listOf(
                Triple(
                    stringResource(R.string.user_profile_reserve_eta_title),
                    formatHoursToFull(reserve.hoursToFull),
                    modeTheme.accent
                ),
                Triple(
                    stringResource(R.string.user_profile_reserve_today_drain),
                    "-${reserve.todayDrainPercent}%",
                    if (reserve.todayDrainPercent > 0) modeTheme.eventAccent else palette.textPrimary
                ),
                Triple(
                    stringResource(R.string.user_profile_reserve_today_count),
                    "${reserve.todayDrainCount}",
                    palette.textPrimary
                )
            )
            ReserveStatsMode.DISCIPLINE -> listOf(
                Triple(
                    stringResource(R.string.user_profile_discipline_streak_title),
                    formatCleanStreakHours(reserve.cleanStreakHours),
                    modeTheme.accent
                ),
                Triple(
                    stringResource(R.string.user_profile_discipline_resisted),
                    "${reserve.temptationResistedCount}",
                    modeTheme.highlight
                ),
                Triple(
                    stringResource(R.string.user_profile_discipline_slips),
                    "${reserve.todayDrainCount}",
                    if (reserve.todayDrainCount > 0) modeTheme.eventAccent else palette.textPrimary
                )
            )
            ReserveStatsMode.BURST -> listOf(
                Triple(
                    stringResource(R.string.user_profile_burst_combo_title),
                    formatComboMultiplier(reserve.peakCombo),
                    modeTheme.highlight
                ),
                Triple(
                    stringResource(R.string.user_profile_burst_today_output),
                    "+${reserve.todayOutputMl} mL",
                    modeTheme.accent
                ),
                Triple(
                    stringResource(R.string.user_profile_burst_today_shots),
                    "${reserve.todayDrainCount}",
                    palette.textPrimary
                )
            )
        }
        TriMetricRibbon(
            items = primaryItems,
            containerColor = palette.cardNeutral,
            labelColor = palette.textSecondary,
            dividerColor = palette.gridLine
        )
    }

    // 4. Mode-themed 24h trajectory chart
    StaggeredProfileReveal(index = 3) {
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.user_profile_reserve_range_24h),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    HeroChartModeToggle(
                        showLine = showLine,
                        lineCd = stringResource(R.string.user_profile_cd_line_chart),
                        barCd = stringResource(R.string.user_profile_cd_bar_chart),
                        palette = palette,
                        activeBgColor = modeTheme.accentStrong,
                        activeFgColor = modeTheme.onAccentStrong,
                        onSelectLine = { showLine = it }
                    )
                }
                DetailedReserveChart(
                    levels = levels,
                    drains = drains,
                    currentPercent = displayPercent,
                    startLabel = stringResource(R.string.user_profile_reserve_ago_h, sliceHours),
                    midLabel = stringResource(R.string.user_profile_reserve_ago_h, sliceHours / 2),
                    endLabel = stringResource(R.string.user_profile_reserve_now),
                    palette = palette,
                    showLine = showLine,
                    primaryColor = modeTheme.accent,
                    strongColor = modeTheme.accentStrong,
                    onStrongColor = modeTheme.onAccentStrong,
                    eventColor = modeTheme.eventAccent,
                    badgeTextOverride = "$displayPercent%"
                )
            }
        }
    }

    // 5. Window selector (6h / 12h / 24h)
    ExpressiveSegmentedPills(
        options = listOf(
            stringResource(R.string.user_profile_reserve_win_6h),
            stringResource(R.string.user_profile_reserve_win_12h),
            stringResource(R.string.user_profile_reserve_win_24h)
        ),
        selectedIndex = windowIdx,
        palette = palette,
        activeBgOverride = modeTheme.pillActiveBg,
        activeFgOverride = modeTheme.pillActiveFg,
        onSelect = { windowIdx = it }
    )

    // 6. Mode-specific secondary statistics ribbon
    val secondaryItems = when (mode) {
        ReserveStatsMode.RESERVE -> listOf(
            Triple(stringResource(R.string.user_profile_reserve_stat_min), "$minPct%", modeTheme.eventAccent),
            Triple(stringResource(R.string.user_profile_reserve_stat_avg), "$avgPct%", palette.textPrimary),
            Triple(stringResource(R.string.user_profile_reserve_stat_rate), stringResource(R.string.user_profile_reserve_rate_val), modeTheme.accent)
        )
        ReserveStatsMode.DISCIPLINE -> listOf(
            Triple(stringResource(R.string.user_profile_discipline_stat_min), "$minPct%", modeTheme.eventAccent),
            Triple(stringResource(R.string.user_profile_discipline_stat_avg), "$avgPct%", palette.textPrimary),
            Triple(stringResource(R.string.user_profile_discipline_stat_rate), stringResource(R.string.user_profile_discipline_rate_val), modeTheme.accent)
        )
        ReserveStatsMode.BURST -> listOf(
            Triple(stringResource(R.string.user_profile_burst_stat_peak), "${maxOf(maxPct, reserve.overflowPercent)}%", modeTheme.accent),
            Triple(stringResource(R.string.user_profile_burst_stat_avg), "$avgPct%", palette.textPrimary),
            Triple(stringResource(R.string.user_profile_burst_stat_rate), stringResource(R.string.user_profile_burst_rate_val), modeTheme.highlight)
        )
    }
    TriMetricRibbon(
        items = secondaryItems,
        containerColor = modeTheme.ribbonBg,
        labelColor = palette.textSecondary,
        dividerColor = palette.gridLine
    )

    // 7. Mode-specific cheeky tier commentary card
    AnimatedContent(
        targetState = Pair(mode, reserve.tier),
        transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
        label = "tierCommentary"
    ) { (curMode, curTier) ->
        ExpressiveBentoCard(
            containerColor = modeTheme.cardAltBg,
            corner = 24.dp,
            watermarkAlignment = Alignment.CenterEnd,
            watermarkColor = modeTheme.accent.copy(alpha = 0.09f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = reserveModeTierCommentary(curMode, curTier),
                fontSize = 13.sp,
                color = palette.textPrimary,
                lineHeight = 19.sp,
                modifier = Modifier.padding(18.dp)
            )
        }
    }

    // 8. Mode-specific dismissible explanation card
    if (showExplain) {
        ExpressiveBentoCard(
            containerColor = modeTheme.pillActiveBg,
            corner = 24.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (mode) {
                            ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_reserve_explain_title)
                            ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_discipline_explain_title)
                            ReserveStatsMode.BURST -> stringResource(R.string.user_profile_burst_explain_title)
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = modeTheme.pillActiveFg,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showExplain = false }, modifier = Modifier.size(26.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = modeTheme.pillActiveFg,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = when (mode) {
                        ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_reserve_explain_body)
                        ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_discipline_explain_body)
                        ReserveStatsMode.BURST -> stringResource(R.string.user_profile_burst_explain_body)
                    },
                    fontSize = 12.sp,
                    color = modeTheme.pillActiveFg.copy(alpha = 0.92f),
                    lineHeight = 18.sp
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

internal fun reserveModeIcon(mode: ReserveStatsMode): ImageVector = when (mode) {
    ReserveStatsMode.RESERVE -> Icons.Default.WaterDrop
    ReserveStatsMode.DISCIPLINE -> Icons.Default.SelfImprovement
    ReserveStatsMode.BURST -> Icons.Default.Bolt
}

@Composable
internal fun reserveModeTitle(mode: ReserveStatsMode): String = when (mode) {
    ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_sub_reserve)
    ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_sub_discipline)
    ReserveStatsMode.BURST -> stringResource(R.string.user_profile_sub_burst)
}

@Composable
internal fun reserveModeShortLabel(mode: ReserveStatsMode): String = when (mode) {
    ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_mode_reserve_short)
    ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_mode_discipline_short)
    ReserveStatsMode.BURST -> stringResource(R.string.user_profile_mode_burst_short)
}

@Composable
internal fun reserveModeBadgeLabel(mode: ReserveStatsMode): String = when (mode) {
    ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_reserve_badge_fun)
    ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_discipline_badge)
    ReserveStatsMode.BURST -> stringResource(R.string.user_profile_burst_badge)
}

@Composable
internal fun reserveStatusLabel(reserve: ReserveStatus): String = when (reserve.mode) {
    ReserveStatsMode.RESERVE -> when {
        reserve.isDraining -> stringResource(R.string.user_profile_reserve_state_draining)
        reserve.tier == ReserveTier.SAGE -> stringResource(R.string.user_profile_reserve_state_sage)
        reserve.percent >= 98 -> stringResource(R.string.user_profile_reserve_state_full)
        else -> stringResource(R.string.user_profile_reserve_state_charging)
    }
    ReserveStatsMode.DISCIPLINE -> when {
        reserve.isDraining -> stringResource(R.string.user_profile_discipline_state_slipping)
        reserve.tier == ReserveTier.SAGE -> stringResource(R.string.user_profile_discipline_state_broken)
        reserve.percent >= 95 -> stringResource(R.string.user_profile_discipline_state_zen)
        else -> stringResource(R.string.user_profile_discipline_state_steady)
    }
    ReserveStatsMode.BURST -> when {
        reserve.overflowPercent >= 100 -> stringResource(R.string.user_profile_burst_state_overflow)
        reserve.isDraining -> stringResource(R.string.user_profile_burst_state_surging)
        reserve.currentMl > 0 -> stringResource(R.string.user_profile_burst_state_warming)
        else -> stringResource(R.string.user_profile_burst_state_dry)
    }
}

internal fun reserveStatusContainerColor(
    reserve: ReserveStatus,
    modeTheme: ReserveModeTheme,
    palette: ExpressiveProfilePalette
): Color = when (reserve.mode) {
    ReserveStatsMode.RESERVE -> when {
        reserve.isDraining -> modeTheme.eventAccent.copy(alpha = 0.16f)
        reserve.tier == ReserveTier.SAGE -> palette.cardError
        else -> modeTheme.pillActiveBg
    }
    ReserveStatsMode.DISCIPLINE -> when {
        reserve.isDraining -> modeTheme.eventAccent.copy(alpha = 0.20f)
        reserve.tier == ReserveTier.SAGE -> palette.cardError
        else -> modeTheme.pillActiveBg
    }
    ReserveStatsMode.BURST -> when {
        reserve.overflowPercent >= 100 -> modeTheme.accentStrong
        reserve.isDraining -> modeTheme.eventAccent.copy(alpha = 0.22f)
        reserve.currentMl > 0 -> modeTheme.badgeBg
        else -> palette.pillMutedBg
    }
}

internal fun reserveStatusContentColor(
    reserve: ReserveStatus,
    modeTheme: ReserveModeTheme,
    palette: ExpressiveProfilePalette
): Color = when (reserve.mode) {
    ReserveStatsMode.RESERVE -> when {
        reserve.isDraining -> modeTheme.eventAccent
        reserve.tier == ReserveTier.SAGE -> palette.error
        else -> modeTheme.pillActiveFg
    }
    ReserveStatsMode.DISCIPLINE -> when {
        reserve.isDraining -> modeTheme.eventAccent
        reserve.tier == ReserveTier.SAGE -> palette.error
        else -> modeTheme.pillActiveFg
    }
    ReserveStatsMode.BURST -> when {
        reserve.overflowPercent >= 100 -> modeTheme.onAccentStrong
        reserve.isDraining -> modeTheme.eventAccent
        reserve.currentMl > 0 -> modeTheme.badgeFg
        else -> palette.pillMutedFg
    }
}

@Composable
internal fun reserveModeTierCommentary(mode: ReserveStatsMode, tier: ReserveTier): String = when (mode) {
    ReserveStatsMode.RESERVE -> when (tier) {
        ReserveTier.FULL -> stringResource(R.string.user_profile_reserve_tier_full)
        ReserveTier.HIGH -> stringResource(R.string.user_profile_reserve_tier_high)
        ReserveTier.MEDIUM -> stringResource(R.string.user_profile_reserve_tier_medium)
        ReserveTier.LOW -> stringResource(R.string.user_profile_reserve_tier_low)
        ReserveTier.SAGE -> stringResource(R.string.user_profile_reserve_tier_sage)
    }
    ReserveStatsMode.DISCIPLINE -> when (tier) {
        ReserveTier.FULL -> stringResource(R.string.user_profile_discipline_tier_full)
        ReserveTier.HIGH -> stringResource(R.string.user_profile_discipline_tier_high)
        ReserveTier.MEDIUM -> stringResource(R.string.user_profile_discipline_tier_medium)
        ReserveTier.LOW -> stringResource(R.string.user_profile_discipline_tier_low)
        ReserveTier.SAGE -> stringResource(R.string.user_profile_discipline_tier_sage)
    }
    ReserveStatsMode.BURST -> when (tier) {
        ReserveTier.FULL -> stringResource(R.string.user_profile_burst_tier_full)
        ReserveTier.HIGH -> stringResource(R.string.user_profile_burst_tier_high)
        ReserveTier.MEDIUM -> stringResource(R.string.user_profile_burst_tier_medium)
        ReserveTier.LOW -> stringResource(R.string.user_profile_burst_tier_low)
        ReserveTier.SAGE -> stringResource(R.string.user_profile_burst_tier_sage)
    }
}

@Composable
internal fun formatCleanStreakHours(hours: Float): String {
    val totalMin = (hours * 60f).roundToInt().coerceAtLeast(0)
    val d = totalMin / (24 * 60)
    val h = (totalMin % (24 * 60)) / 60
    val m = totalMin % 60
    return when {
        d > 0 -> stringResource(R.string.user_profile_dur_day_hour, d, h)
        h > 0 -> stringResource(R.string.user_profile_dur_hour_min, h, m)
        m > 0 -> stringResource(R.string.user_profile_dur_min, m)
        else -> stringResource(R.string.user_profile_dur_zero)
    }
}

@Composable
internal fun formatComboMultiplier(combo: Float): String =
    stringResource(R.string.user_profile_burst_combo_val, String.format(Locale.US, "%.2f", combo.coerceAtLeast(1f)))
