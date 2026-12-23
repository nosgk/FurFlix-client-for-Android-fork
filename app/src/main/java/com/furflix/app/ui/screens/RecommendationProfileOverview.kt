package com.furflix.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.model.WeightedTerm
import com.furflix.app.ui.components.AnimatedCounterText
import com.furflix.app.ui.components.BehaviorLegendRow
import com.furflix.app.ui.components.ExpressiveArcGauge
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.HeroChartModeToggle
import com.furflix.app.ui.components.PreferencePreviewRow
import com.furflix.app.ui.components.ReserveCapsuleOrLineChart
import com.furflix.app.ui.components.ReserveModeAmbientCanvas
import com.furflix.app.ui.components.ScallopedCookieBadge
import com.furflix.app.ui.components.ScallopedIconBadge
import com.furflix.app.ui.components.SparklineMetricCard
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.StaggeredProfileReveal
import com.furflix.app.ui.components.TenDayDualBarChart
import com.furflix.app.ui.components.ToolQuickTile
import com.furflix.app.ui.components.TriMetricRibbon
import com.furflix.app.ui.components.ViscousLiquidMlBar
import com.furflix.app.ui.components.WavyDivider
import com.furflix.app.ui.components.rememberReserveModeTheme
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Distinct overview bento card highlight keys so every clickable card highlights strictly itself
 * (fixes "短期热度" highlighting "偏好画师" and "秒退率" having no highlight).
 */
enum class ProfileCardHighlight {
    RESERVE,
    ETA,
    MATURITY,
    TODAY_SESSION,
    SHORT_TERM_HEAT,
    BOUNCE_RATE,
    PREFERENCES,
    HISTORY,
    BRIEF,
    TOOL_ENGINE,
    TOOL_SIGNALS,
    TOOL_CUSTOM_TAGS,
    TOOL_NEGATIVE
}

@Composable
internal fun ProfileOverviewBento(
    insight: RecommendationProfileInsight,
    personalizedEnabled: Boolean,
    palette: ExpressiveProfilePalette,
    selectedHighlight: ProfileCardHighlight?,
    onOpen: (ProfileSubPage, ProfileCardHighlight) -> Unit,
    onSelectReserveMode: (ReserveStatsMode) -> Unit,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onShareText: (String) -> Unit,
    onRequestImportFavorites: () -> Unit = {},
    onRequestClear: () -> Unit
) {
    var showLineChart by rememberSaveable { mutableStateOf(false) }
    var showArtists by rememberSaveable { mutableStateOf(true) }

    val reserve = insight.reserve
    val mode = reserve.mode
    val modeTheme = rememberReserveModeTheme(mode, palette)
    val explorationShort = explorationLabel(insight.explorationLevel)
    val stateBg = reserveStatusContainerColor(reserve, modeTheme, palette)
    val stateFg = reserveStatusContentColor(reserve, modeTheme, palette)
    val displayPercent = if (mode == ReserveStatsMode.BURST) reserve.overflowPercent else reserve.percent
    val overflowProgress = if (mode == ReserveStatsMode.BURST && reserve.overflowPercent > 100) {
        ((reserve.overflowPercent - 100) / 150f).coerceIn(0f, 1f)
    } else {
        0f
    }

    // 1. Hero Card — Mode-themed Reserve / Discipline / Burst Pool Gauge + 24h Curve + Compact Mode Switcher
    StaggeredProfileReveal(index = 0) {
        ExpressiveBentoCard(
            containerColor = modeTheme.cardBg,
            corner = 28.dp,
            selected = selectedHighlight == ProfileCardHighlight.RESERVE,
            selectedBorderColor = modeTheme.borderColor,
            onClick = { onOpen(ProfileSubPage.RESERVE, ProfileCardHighlight.RESERVE) },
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
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AnimatedContent(
                            targetState = mode,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                            label = "heroModeTitle",
                            modifier = Modifier.weight(1f)
                        ) { activeMode ->
                            Text(
                                text = reserveModeTitle(activeMode),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ExpressiveStatusPill(
                            text = explorationShort,
                            containerColor = palette.pillSoftBg,
                            contentColor = palette.pillSoftFg,
                            modifier = Modifier.clickable {
                                onOpen(ProfileSubPage.ENGINE, ProfileCardHighlight.TOOL_ENGINE)
                            },
                            leading = {
                                Icon(Icons.Default.Explore, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(13.dp))
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        ExpressiveStatusPill(
                            text = reserveStatusLabel(reserve),
                            containerColor = stateBg,
                            contentColor = stateFg,
                            leading = {
                                Icon(reserveModeIcon(mode), contentDescription = null, tint = stateFg, modifier = Modifier.size(13.dp))
                            }
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        val gaugeColor = when {
                            mode == ReserveStatsMode.BURST -> modeTheme.accentStrong
                            reserve.percent < 20 -> modeTheme.eventAccent
                            else -> modeTheme.accentStrong
                        }
                        ExpressiveArcGauge(
                            percent = reserve.percent,
                            displayValue = displayPercent,
                            overflowProgress = overflowProgress,
                            overflowColor = modeTheme.highlight,
                            trackColor = palette.barTrack,
                            progressColor = gaugeColor,
                            textColor = palette.textPrimary
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeroChartModeToggle(
                                showLine = showLineChart,
                                lineCd = stringResource(R.string.user_profile_cd_line_chart),
                                barCd = stringResource(R.string.user_profile_cd_bar_chart),
                                palette = palette,
                                activeBgColor = modeTheme.accentStrong,
                                activeFgColor = modeTheme.onAccentStrong,
                                onSelectLine = { showLineChart = it }
                            )
                            ReserveCapsuleOrLineChart(
                                levels = reserve.hourlyLevels,
                                drains = reserve.hourlyDrains,
                                showLine = showLineChart,
                                palette = palette,
                                primaryColor = modeTheme.accent,
                                strongColor = modeTheme.accentStrong,
                                eventColor = modeTheme.eventAccent
                            )
                        }
                    }

                    // Quick 3-mode switcher strip right inside the hero card
                    ReserveModeCompactSwitcher(
                        selectedMode = mode,
                        modeTheme = modeTheme,
                        palette = palette,
                        onSelectMode = onSelectReserveMode
                    )
                }
            }
        }
    }

    // 2. Asymmetric middle bento row (left mode highlight + rotating maturity cookie & viscous liquid mL bar | right tall today session)
    StaggeredProfileReveal(index = 1) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(0.47f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mode-specific highlight KPI card
                ExpressiveBentoCard(
                    containerColor = modeTheme.cardAltBg,
                    corner = 22.dp,
                    selected = selectedHighlight == ProfileCardHighlight.ETA,
                    selectedBorderColor = modeTheme.borderColor,
                    onClick = { onOpen(ProfileSubPage.RESERVE, ProfileCardHighlight.ETA) },
                    watermarkAlignment = Alignment.CenterEnd,
                    watermarkColor = modeTheme.accent.copy(alpha = 0.09f),
                    watermarkSize = 92.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(
                            text = when (mode) {
                                ReserveStatsMode.RESERVE -> stringResource(R.string.user_profile_reserve_eta_title)
                                ReserveStatsMode.DISCIPLINE -> stringResource(R.string.user_profile_discipline_streak_title)
                                ReserveStatsMode.BURST -> stringResource(R.string.user_profile_burst_combo_title)
                            },
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when (mode) {
                                ReserveStatsMode.RESERVE -> formatHoursToFull(reserve.hoursToFull)
                                ReserveStatsMode.DISCIPLINE -> formatCleanStreakHours(reserve.cleanStreakHours)
                                ReserveStatsMode.BURST -> formatComboMultiplier(reserve.peakCombo)
                            },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (mode == ReserveStatsMode.BURST) modeTheme.accent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Maturity Card with Rotating Scalloped Percentage Circle + Flowing White Viscous Liquid mL Bar
                ExpressiveBentoCard(
                    containerColor = palette.cardSoft,
                    corner = 24.dp,
                    selected = selectedHighlight == ProfileCardHighlight.MATURITY,
                    selectedBorderColor = palette.activeCardBorder,
                    onClick = { onOpen(ProfileSubPage.SIGNALS, ProfileCardHighlight.MATURITY) },
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.user_profile_card_maturity),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        ScallopedCookieBadge(
                            valueText = if (insight.positiveSignalCount > 0 || insight.customTags.isNotEmpty()) "${insight.maturityPercent}" else "--",
                            unitText = "%",
                            containerColor = palette.pillMutedBg,
                            contentColor = palette.pillMutedFg,
                            rotating = true,
                            progressFraction = insight.maturityPercent / 100f,
                            ringAccentColor = palette.accentStrong
                        )
                        Spacer(Modifier.height(12.dp))
                        ViscousLiquidMlBar(
                            currentMl = reserve.currentMl,
                            capacityMl = reserve.capacityMl,
                            labelText = stringResource(R.string.user_profile_reserve_ml_fmt, reserve.currentMl, reserve.capacityMl),
                            mode = mode,
                            palette = palette,
                            height = 36.dp,
                            accentRim = modeTheme.accent
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (insight.maxStoreCapacity > 0) {
                                    "${insight.storedSeedCount}/${insight.maxStoreCapacity}"
                                } else {
                                    "${insight.storedSeedCount} · ∞"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.barTrack)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.user_profile_mode_headline, explorationShort),
                                    fontSize = 10.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Right tall card — Today's session
            ExpressiveBentoCard(
                containerColor = palette.cardNeutral,
                corner = 24.dp,
                selected = selectedHighlight == ProfileCardHighlight.TODAY_SESSION,
                selectedBorderColor = palette.activeCardBorder,
                onClick = { onOpen(ProfileSubPage.BEHAVIOR, ProfileCardHighlight.TODAY_SESSION) },
                watermarkAlignment = Alignment.TopEnd,
                watermarkColor = palette.watermark,
                watermarkSize = 136.dp,
                modifier = Modifier.weight(0.53f).fillMaxHeight()
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.user_profile_card_today_session),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.user_profile_today_hits), fontSize = 11.sp, color = palette.textSecondary)
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 2.dp)) {
                        AnimatedCounterText(
                            value = insight.todayPositiveCount,
                            prefix = "+",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.accentStrong
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (insight.streakDays > 0) stringResource(R.string.user_profile_streak_short, insight.streakDays) else "",
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(bottom = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.user_profile_read_today), fontSize = 11.sp, color = palette.textSecondary)
                    Text(
                        text = formatDurationCompact(insight.todayDwellMs),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 2.dp)
                    )

                    Spacer(Modifier.weight(1f))
                    WavyDivider(color = palette.waveLine, modifier = Modifier.padding(vertical = 8.dp))
                    val totalJudged = (insight.positiveSignalCount + insight.bounceCount).coerceAtLeast(1)
                    SplitCapsuleBar(
                        fraction = insight.positiveSignalCount.toFloat() / totalJudged.toFloat(),
                        fillColor = palette.accentStrong,
                        trackColor = palette.barTrack
                    )
                    Spacer(Modifier.height(12.dp))
                    BehaviorLegendRow(
                        dotColor = palette.accentStrong,
                        label = stringResource(R.string.user_profile_read_total),
                        value = formatDurationCompact(insight.totalDwellMs),
                        palette = palette
                    )
                    Spacer(Modifier.height(6.dp))
                    BehaviorLegendRow(
                        dotColor = if (insight.bounceCount > 0) palette.error else palette.textSecondary,
                        label = stringResource(R.string.user_profile_bounces),
                        value = "${insight.bounceCount}",
                        palette = palette
                    )
                }
            }
        }
    }

    // 3. Equal dual sparkline metric cards — each tracks its own independent highlight state
    StaggeredProfileReveal(index = 2) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SparklineMetricCard(
                title = stringResource(R.string.user_profile_card_short_term),
                bigValue = "${insight.shortTermSharePercent}",
                unit = "%",
                valueColor = palette.accentStrong,
                topStat = stringResource(R.string.user_profile_new_tags_short, insight.recentNewTagCount),
                bottomStat = stringResource(R.string.user_profile_total_tags_short, insight.totalUniqueTagCount),
                sparkline = insight.shortTermSparkline,
                sparkColor = palette.accentStrong,
                palette = palette,
                selected = selectedHighlight == ProfileCardHighlight.SHORT_TERM_HEAT,
                onClick = { onOpen(ProfileSubPage.TAGS, ProfileCardHighlight.SHORT_TERM_HEAT) },
                modifier = Modifier.weight(1f)
            )
            val highBounce = insight.bounceRate > 0.25f
            val bounceColor = if (highBounce) palette.error else palette.secondary
            SparklineMetricCard(
                title = stringResource(R.string.user_profile_card_bounce_rate),
                bigValue = String.format(Locale.US, "%.1f", insight.bounceRate * 100f),
                unit = "%",
                valueColor = bounceColor,
                topStat = stringResource(R.string.user_profile_bounce_count_short, insight.bounceCount),
                bottomStat = stringResource(R.string.user_profile_fatigue_count_short, insight.fatiguedPostCount),
                sparkline = insight.bounceSparkline,
                sparkColor = bounceColor,
                palette = palette,
                selected = selectedHighlight == ProfileCardHighlight.BOUNCE_RATE,
                onClick = { onOpen(ProfileSubPage.NEGATIVE, ProfileCardHighlight.BOUNCE_RATE) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // 4. Favorite artists & tags ranking card — only highlights on ProfileCardHighlight.PREFERENCES
    StaggeredProfileReveal(index = 3) {
        val customBadge = stringResource(R.string.user_profile_badge_custom)
        ExpressiveBentoCard(
            containerColor = palette.cardNeutral,
            corner = 24.dp,
            selected = selectedHighlight == ProfileCardHighlight.PREFERENCES,
            selectedBorderColor = palette.activeCardBorder,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(if (showArtists) R.string.user_profile_sub_artists else R.string.user_profile_sub_tags),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                onOpen(if (showArtists) ProfileSubPage.ARTISTS else ProfileSubPage.TAGS, ProfileCardHighlight.PREFERENCES)
                            }
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.barTrack)
                            .clickable { showArtists = !showArtists }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            if (showArtists) Icons.Default.Person else Icons.Default.Tag,
                            contentDescription = null,
                            tint = palette.textPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(if (showArtists) R.string.user_profile_tab_artists else R.string.user_profile_tab_tags),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable {
                                onOpen(if (showArtists) ProfileSubPage.ARTISTS else ProfileSubPage.TAGS, ProfileCardHighlight.PREFERENCES)
                            }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    AnimatedCounterText(
                        value = if (showArtists) insight.topArtists.size else insight.totalUniqueTagCount,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accentStrong
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(if (showArtists) R.string.user_profile_unit_artists else R.string.user_profile_unit_tags),
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))

                val previewItems: List<WeightedTerm> = if (showArtists) insight.topArtists.take(4) else insight.topTags.take(4)
                if (previewItems.isEmpty()) {
                    Text(
                        text = stringResource(R.string.user_profile_empty_hint),
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        previewItems.forEachIndexed { idx, term ->
                            val badgeColor = palette.chartColors[idx % palette.chartColors.size]
                            if (showArtists) {
                                val stat = insight.artistStats[term.key]
                                val disp = stat?.displayName?.ifBlank { term.key } ?: term.key
                                val trailing = stat?.let {
                                    stringResource(R.string.user_profile_artist_stat_sub, it.favCount, formatDurationCompact(it.dwellMs), it.sharePercent)
                                }
                                PreferencePreviewRow(
                                    term = term,
                                    badgeColor = badgeColor,
                                    prefix = "@",
                                    palette = palette,
                                    displayName = disp,
                                    trailingText = trailing,
                                    avatarUsername = term.key,
                                    onClick = { onNavigateToUser(term.key) }
                                )
                            } else {
                                val stat = insight.tagStats[term.key]
                                val trailing = stat?.let {
                                    stringResource(R.string.user_profile_tag_stat_sub, it.count, formatDurationCompact(it.dwellMs), it.sharePercent)
                                }
                                PreferencePreviewRow(
                                    term = term,
                                    badgeColor = badgeColor,
                                    prefix = "#",
                                    palette = palette,
                                    displayName = "#${term.key}",
                                    trailingText = trailing,
                                    rankBadge = idx + 1,
                                    customBadgeText = customBadge,
                                    onClick = { onNavigateToTag(term.key) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 5. Mode-aware Cheeky Daily Tip banner
    StaggeredProfileReveal(index = 4) {
        DailyCheekyTipCard(
            insight = insight,
            palette = palette,
            onOpenBrief = { onOpen(ProfileSubPage.BRIEF, ProfileCardHighlight.BRIEF) }
        )
    }

    // 6. Statistics section — 10-day history chart + 3-column summary ribbon
    Text(
        text = stringResource(R.string.user_profile_section_stats),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.accentStrong,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
    StaggeredProfileReveal(index = 5) {
        ExpressiveBentoCard(
            containerColor = palette.cardNeutral,
            corner = 24.dp,
            selected = selectedHighlight == ProfileCardHighlight.HISTORY,
            selectedBorderColor = palette.activeCardBorder,
            onClick = { onOpen(ProfileSubPage.HISTORY, ProfileCardHighlight.HISTORY) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.user_profile_sub_history),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    ExpressiveStatusPill(
                        text = stringResource(R.string.user_profile_last_10_days),
                        containerColor = palette.barTrack.copy(alpha = 0.7f),
                        contentColor = palette.textPrimary,
                        leading = { Icon(Icons.Default.Schedule, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(12.dp)) }
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
                val dayLabels = insight.tenDayBars.map { weekdayShortLabel(it.dayOfWeekIso) }
                TenDayDualBarChart(
                    bars = insight.tenDayBars,
                    dayLabels = dayLabels,
                    savedLabel = stringResource(R.string.user_profile_legend_saved),
                    viewedLabel = stringResource(R.string.user_profile_legend_viewed),
                    noDataLabel = stringResource(R.string.user_profile_legend_nodata),
                    palette = palette
                )
                val saved10 = insight.tenDayBars.sumOf { it.saved }
                val viewed10 = insight.tenDayBars.sumOf { it.views }
                val dwell10 = insight.tenDayBars.sumOf { it.dwellMs }
                TriMetricRibbon(
                    items = listOf(
                        Triple(stringResource(R.string.user_profile_col_saved), "$saved10", palette.accentStrong),
                        Triple(stringResource(R.string.user_profile_col_viewed), "$viewed10", palette.reserveDrain),
                        Triple(stringResource(R.string.user_profile_col_time), formatDurationCompact(dwell10), palette.textPrimary)
                    ),
                    containerColor = palette.cardRibbon,
                    labelColor = palette.textSecondary,
                    dividerColor = palette.gridLine
                )
            }
        }
    }

    // 7. Weekly brief banner card
    val weekGradeText = briefGradeLabel(insight.weekBriefGrade)
    StaggeredProfileReveal(index = 6) {
        ExpressiveBentoCard(
            containerColor = palette.cardSoft,
            corner = 24.dp,
            selected = selectedHighlight == ProfileCardHighlight.BRIEF,
            selectedBorderColor = palette.activeCardBorder,
            onClick = { onOpen(ProfileSubPage.BRIEF, ProfileCardHighlight.BRIEF) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ExpressiveArcGauge(
                    percent = insight.weekBriefScore,
                    trackColor = palette.barTrack,
                    progressColor = palette.textPrimary,
                    textColor = palette.textPrimary,
                    size = 62.dp,
                    strokeWidth = 5.5.dp,
                    valueFontSize = 19.sp,
                    showPercent = false
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.user_profile_weekly_brief_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    ExpressiveStatusPill(
                        text = weekGradeText,
                        containerColor = palette.accentStrong,
                        contentColor = palette.onAccentStrong
                    )
                    Text(
                        text = stringResource(R.string.user_profile_weekly_brief_sub, formatDurationCompact(insight.weekDwellMs)),
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }

    // 8. Tools section — uses precomputed weekly brief summary (no redundant report recomputation!)
    val wLabel = remember(insight.weekBriefStartEpoch, insight.weekBriefEndEpoch) {
        val s = if (insight.weekBriefStartEpoch > 0L) LocalDate.ofEpochDay(insight.weekBriefStartEpoch) else LocalDate.now().minusDays(6)
        val e = if (insight.weekBriefEndEpoch > 0L) LocalDate.ofEpochDay(insight.weekBriefEndEpoch) else LocalDate.now()
        formatDateRangeLabel(s, e)
    }
    val noneText = stringResource(R.string.user_profile_none_yet)
    val topArtistDisp = insight.weekBriefTopArtist.ifBlank { noneText }
    val topTagDisp = insight.weekBriefTopTag.takeIf { it.isNotBlank() }?.let { "#$it" } ?: noneText
    val quickShareText = stringResource(
        R.string.user_profile_brief_share_text_mode,
        wLabel,
        insight.weekBriefScore,
        weekGradeText,
        formatDurationCompact(insight.weekDwellMs),
        insight.weekBriefSavedCount,
        insight.weekBriefViewsCount,
        reserveModeTitle(mode),
        displayPercent,
        reserve.currentMl,
        reserve.capacityMl,
        topArtistDisp,
        topTagDisp
    )

    Text(
        text = stringResource(R.string.user_profile_section_tools),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.accentStrong,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
    StaggeredProfileReveal(index = 7) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_engine),
                    subtitle = stringResource(R.string.user_profile_mode_headline, explorationShort),
                    icon = Icons.Default.Tune,
                    iconBg = palette.chartColors.getOrElse(4) { palette.accent }.copy(alpha = 0.25f),
                    iconTint = palette.textPrimary,
                    palette = palette,
                    selected = selectedHighlight == ProfileCardHighlight.TOOL_ENGINE,
                    onClick = { onOpen(ProfileSubPage.ENGINE, ProfileCardHighlight.TOOL_ENGINE) },
                    modifier = Modifier.weight(1f)
                )
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_signals),
                    subtitle = "${insight.signalCount} ${stringResource(R.string.user_profile_total_records)}",
                    icon = Icons.Default.DonutLarge,
                    iconBg = palette.chartColors.getOrElse(2) { palette.tertiary }.copy(alpha = 0.25f),
                    iconTint = palette.textPrimary,
                    palette = palette,
                    selected = selectedHighlight == ProfileCardHighlight.TOOL_SIGNALS,
                    onClick = { onOpen(ProfileSubPage.SIGNALS, ProfileCardHighlight.TOOL_SIGNALS) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_custom_tags),
                    subtitle = stringResource(R.string.user_profile_tool_custom_tags_sub, insight.customTags.size),
                    icon = Icons.Default.BookmarkAdd,
                    iconBg = palette.chartColors.getOrElse(0) { palette.accent }.copy(alpha = 0.25f),
                    iconTint = palette.textPrimary,
                    palette = palette,
                    selected = selectedHighlight == ProfileCardHighlight.TOOL_CUSTOM_TAGS,
                    onClick = { onOpen(ProfileSubPage.CUSTOM_TAGS, ProfileCardHighlight.TOOL_CUSTOM_TAGS) },
                    modifier = Modifier.weight(1f)
                )
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_negative),
                    subtitle = "${insight.negativeTags.size + insight.suppressedTags.size}",
                    icon = Icons.Default.Shield,
                    iconBg = palette.chartColors.getOrElse(5) { palette.secondary }.copy(alpha = 0.25f),
                    iconTint = palette.textPrimary,
                    palette = palette,
                    selected = selectedHighlight == ProfileCardHighlight.TOOL_NEGATIVE,
                    onClick = { onOpen(ProfileSubPage.NEGATIVE, ProfileCardHighlight.TOOL_NEGATIVE) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_import_favs),
                    subtitle = stringResource(R.string.user_profile_tool_import_favs_sub),
                    icon = Icons.Default.CloudDownload,
                    iconBg = palette.accent.copy(alpha = 0.22f),
                    iconTint = palette.accentStrong,
                    palette = palette,
                    onClick = onRequestImportFavorites,
                    modifier = Modifier.weight(1f)
                )
                ToolQuickTile(
                    title = stringResource(R.string.user_profile_tool_share),
                    subtitle = "${insight.weekBriefScore}/100 · $wLabel",
                    icon = Icons.Default.Share,
                    iconBg = palette.chartColors.getOrElse(1) { palette.reserveDrain }.copy(alpha = 0.25f),
                    iconTint = palette.textPrimary,
                    palette = palette,
                    onClick = { onShareText(quickShareText) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    // 9. Quiet local-only privacy footer
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
            Text(stringResource(R.string.user_profile_local_only), fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (insight.hasAnyStoredData) {
            TextButton(onClick = onRequestClear) {
                Text(stringResource(R.string.user_profile_clear_action), fontSize = 12.sp, color = palette.error)
            }
        }
    }
}

@Composable
private fun DailyCheekyTipCard(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onOpenBrief: () -> Unit
) {
    val reserve = insight.reserve
    val mode = reserve.mode
    val (title, body) = when {
        insight.isColdStart -> stringResource(R.string.user_profile_tip_cold_title) to stringResource(R.string.user_profile_tip_cold_body)
        mode == ReserveStatsMode.DISCIPLINE && reserve.todayDrainCount > 0 ->
            stringResource(R.string.user_profile_discipline_tip_slip_title) to stringResource(
                R.string.user_profile_discipline_tip_slip_body,
                reserve.percent,
                reserve.todayDrainCount
            )
        mode == ReserveStatsMode.DISCIPLINE ->
            stringResource(R.string.user_profile_discipline_tip_title) to stringResource(
                R.string.user_profile_discipline_tip_body,
                formatCleanStreakHours(reserve.cleanStreakHours),
                reserve.temptationResistedCount,
                reserve.percent
            )
        mode == ReserveStatsMode.BURST && reserve.overflowPercent >= 85 ->
            stringResource(R.string.user_profile_burst_tip_overflow_title) to stringResource(
                R.string.user_profile_burst_tip_overflow_body,
                reserve.overflowPercent,
                reserve.currentMl,
                String.format(Locale.US, "%.2f", reserve.peakCombo)
            )
        mode == ReserveStatsMode.BURST && reserve.todayOutputMl > 0 ->
            stringResource(R.string.user_profile_burst_tip_active_title) to stringResource(
                R.string.user_profile_burst_tip_active_body,
                reserve.todayOutputMl,
                reserve.todayDrainCount
            )
        mode == ReserveStatsMode.RESERVE && reserve.percent < 35 ->
            stringResource(R.string.user_profile_tip_low_title) to stringResource(
                R.string.user_profile_tip_low_body,
                reserve.percent,
                formatDurationCompact(insight.todayDwellMs)
            )
        insight.peakHour in 0..4 || insight.peakHour == 23 ->
            stringResource(R.string.user_profile_tip_night_title) to stringResource(
                R.string.user_profile_tip_night_body,
                formatHourLabel(insight.peakHour)
            )
        insight.bounceRate > 0.30f && insight.bounceCount >= 3 ->
            stringResource(R.string.user_profile_tip_bounce_title) to stringResource(
                R.string.user_profile_tip_bounce_body,
                (insight.bounceRate * 100f).roundToInt()
            )
        insight.topArtists.isNotEmpty() -> {
            val key = insight.topArtists.first().key
            val name = insight.artistStats[key]?.displayName?.ifBlank { key } ?: key
            stringResource(R.string.user_profile_tip_artist_title) to stringResource(R.string.user_profile_tip_artist_body, name)
        }
        else -> stringResource(R.string.user_profile_tip_default_title) to stringResource(
            R.string.user_profile_tip_default_body,
            reserve.percent
        )
    }

    ExpressiveBentoCard(containerColor = palette.cardBanner, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ExpressiveStatusPill(
                text = stringResource(R.string.user_profile_tip_badge),
                containerColor = palette.onCardBanner.copy(alpha = 0.12f),
                contentColor = palette.onCardBanner
            )
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ScallopedIconBadge(
                    icon = if (mode != ReserveStatsMode.RESERVE || reserve.percent < 35) reserveModeIcon(mode) else Icons.Default.TipsAndUpdates,
                    containerColor = palette.onCardBanner.copy(alpha = 0.14f),
                    iconTint = palette.onCardBanner,
                    size = 44.dp,
                    iconSize = 20.dp,
                    rotating = true
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.onCardBanner)
                    Text(body, fontSize = 12.sp, color = palette.onCardBanner.copy(alpha = 0.9f), lineHeight = 18.sp)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.cardBannerButton)
                        .clickable(onClick = onOpenBrief)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.user_profile_tip_cta),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onCardBannerButton
                    )
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.onCardBannerButton, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
