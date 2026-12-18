package com.furflix.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.LocalRecommendationEngine
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.RecommendationSignalSource
import com.furflix.app.data.model.WeightedTerm
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.ui.components.DottedProgressTrack
import com.furflix.app.ui.components.DwellCurveChart
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveSegmentedPills
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.MultiArcDonut
import com.furflix.app.ui.components.ScallopedCookieBadge
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.TriMetricRibbon
import com.furflix.app.ui.components.UserAvatar
import com.furflix.app.ui.components.WavyDivider
import java.util.Locale
import kotlin.math.roundToInt

/** Sub-page 1: Engine transparency, live recall query, exploration tuning, and 5-stage pipeline. */
@Composable
internal fun EngineDetailPage(
    insight: RecommendationProfileInsight,
    personalizedEnabled: Boolean,
    palette: ExpressiveProfilePalette,
    onSelectExploration: (ExplorationLevel) -> Unit,
    onRequestClear: () -> Unit
) {
    val levels = ExplorationLevel.entries
    val selectedIdx = levels.indexOf(insight.explorationLevel).let { if (it >= 0) it else 1 }
    val modeFlavor = when (insight.explorationLevel) {
        ExplorationLevel.FOCUSED -> stringResource(R.string.user_profile_explore_flavor_focused)
        ExplorationLevel.BALANCED -> stringResource(R.string.user_profile_explore_flavor_balanced)
        ExplorationLevel.EXPLORE -> stringResource(R.string.user_profile_explore_flavor_discover)
    }

    ExpressiveBentoCard(
        containerColor = palette.cardHero,
        corner = 26.dp,
        watermarkAlignment = Alignment.TopEnd,
        watermarkColor = palette.watermark,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.user_profile_explore_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Text(
                text = stringResource(
                    R.string.user_profile_explore_desc,
                    (insight.explorationLevel.ratio * 100.0).roundToInt()
                ),
                fontSize = 13.sp,
                color = palette.textSecondary
            )
            ExpressiveSegmentedPills(
                options = listOf(
                    stringResource(R.string.user_profile_explore_focused),
                    stringResource(R.string.user_profile_explore_balanced),
                    stringResource(R.string.user_profile_explore_discover)
                ),
                selectedIndex = selectedIdx,
                palette = palette,
                onSelect = { onSelectExploration(levels[it]) }
            )
            Text(
                text = modeFlavor,
                fontSize = 12.sp,
                color = palette.accent,
                fontWeight = FontWeight.Medium
            )
            if (insight.activeShortTermBlendPercent > 38) {
                Text(
                    text = stringResource(R.string.user_profile_adaptive_blend_hint, insight.activeShortTermBlendPercent),
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
            if (!personalizedEnabled) {
                Text(stringResource(R.string.user_profile_paused_notice), fontSize = 12.sp, color = palette.error)
            }
        }
    }

    // Live recall query card
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.user_profile_recall_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            val plan = insight.recallPlan
            val primaryText = if (insight.isColdStart || plan.query.isBlank()) {
                stringResource(R.string.user_profile_recall_fallback_browse)
            } else {
                plan.query
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.barTrack.copy(alpha = 0.7f))
                    .padding(12.dp)
            ) {
                Text(
                    text = primaryText,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textPrimary,
                    lineHeight = 18.sp
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveStatusPill(
                    text = stringResource(R.string.user_profile_recall_range, plan.range),
                    containerColor = palette.pillSoftBg,
                    contentColor = palette.pillSoftFg
                )
                val secName = when (plan.secondaryChannel) {
                    LocalRecommendationEngine.CHANNEL_SHORT_TERM -> stringResource(R.string.user_profile_channel_short_term)
                    LocalRecommendationEngine.CHANNEL_ARTIST -> stringResource(R.string.user_profile_channel_artist)
                    else -> stringResource(R.string.user_profile_channel_explore)
                }
                ExpressiveStatusPill(
                    text = stringResource(R.string.user_profile_channel_secondary, secName),
                    containerColor = palette.pillMutedBg,
                    contentColor = palette.pillMutedFg
                )
            }
            if (plan.secondaryQuery.isNotBlank() && !insight.isColdStart) {
                Text(
                    text = plan.secondaryQuery,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary
                )
            }
        }
    }

    // 5-stage pipeline transparency card (ordered sequence)
    ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.user_profile_pipeline_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            val stages = listOf(
                stringResource(R.string.user_profile_stage_1_title) to stringResource(R.string.user_profile_stage_1_desc),
                stringResource(R.string.user_profile_stage_2_title) to stringResource(R.string.user_profile_stage_2_desc),
                stringResource(R.string.user_profile_stage_3_title) to stringResource(R.string.user_profile_stage_3_desc),
                stringResource(R.string.user_profile_stage_4_title) to stringResource(R.string.user_profile_stage_4_desc),
                stringResource(R.string.user_profile_stage_5_title) to stringResource(R.string.user_profile_stage_5_desc)
            )
            stages.forEachIndexed { idx, (title, desc) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(palette.accentStrong),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.onAccentStrong)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        Text(desc, fontSize = 12.sp, color = palette.textSecondary, lineHeight = 17.sp)
                    }
                }
            }
        }
    }

    if (insight.hasAnyStoredData) {
        FilledTonalButton(
            onClick = onRequestClear,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = palette.cardError,
                contentColor = palette.error
            ),
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.user_profile_clear_action), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Sub-page 2: Multi-arc donut, 7 signal source weights, capacity, and media/species/theme facets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SignalsDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette
) {
    val totalAll = insight.sourceCounts.sumOf { it.count }
    val segments = insight.sourceCounts.mapIndexed { idx, entry ->
        entry.count.toFloat() to palette.chartColors[idx % palette.chartColors.size]
    }

    ExpressiveBentoCard(containerColor = palette.cardHero, corner = 26.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            MultiArcDonut(
                segments = segments,
                centerValue = totalAll.toString(),
                centerLabel = stringResource(R.string.user_profile_total_records),
                trackColor = palette.barTrack,
                textColor = palette.textPrimary,
                subColor = palette.textSecondary
            )
            ExpressiveStatusPill(
                text = stringResource(R.string.user_profile_store_capacity, insight.storedSeedCount, insight.maxStoreCapacity),
                containerColor = palette.pillMutedBg,
                contentColor = palette.pillMutedFg
            )
        }
    }

    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.user_profile_sources_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            val maxCount = insight.sourceCounts.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
            insight.sourceCounts.forEachIndexed { idx, entry ->
                val color = palette.chartColors[idx % palette.chartColors.size]
                val multText = if (entry.weightMultiplier < 0) {
                    String.format(Locale.US, "%.2f", entry.weightMultiplier)
                } else {
                    String.format(Locale.US, "×%.1f", entry.weightMultiplier)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(8.dp))
                        Text(sourceLabel(entry.source), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Text(multText, fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.padding(end = 10.dp))
                        Text(
                            entry.count.toString(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                        )
                    }
                    SplitCapsuleBar(
                        fraction = entry.count.toFloat() / maxCount.toFloat(),
                        fillColor = color,
                        trackColor = palette.barTrack,
                        height = 6.dp
                    )
                }
            }
        }
    }

    FacetChipsCard(
        title = stringResource(R.string.user_profile_facet_types),
        items = insight.contentTypes.map { contentTypeLabel(it.key) to it.normalized },
        containerColor = palette.cardMint,
        chipBg = palette.pillSoftBg,
        chipFg = palette.pillSoftFg,
        palette = palette
    )
    FacetChipsCard(
        title = stringResource(R.string.user_profile_facet_species),
        items = insight.topSpecies.map { it.key to it.normalized },
        containerColor = palette.cardSoft,
        chipBg = palette.pillMutedBg,
        chipFg = palette.pillMutedFg,
        palette = palette
    )
    FacetChipsCard(
        title = stringResource(R.string.user_profile_facet_themes),
        items = insight.topThemes.map { it.key to it.normalized },
        containerColor = palette.cardNeutral,
        chipBg = palette.barTrack,
        chipFg = palette.textPrimary,
        palette = palette
    )
}

/** Sub-page 3: Dwell-time histogram, response curve, bounce detection, and impression fatigue. */
@Composable
internal fun BehaviorDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette
) {
    // Reading-time summary ribbon (today / this week / all-time)
    TriMetricRibbon(
        items = listOf(
            Triple(
                stringResource(R.string.user_profile_read_today),
                formatDurationCompact(insight.todayDwellMs),
                palette.accent
            ),
            Triple(
                stringResource(R.string.user_profile_read_week),
                formatDurationCompact(insight.weekDwellMs),
                palette.textPrimary
            ),
            Triple(
                stringResource(R.string.user_profile_read_total),
                formatDurationCompact(insight.totalDwellMs),
                palette.secondary
            )
        ),
        containerColor = palette.cardRibbon,
        labelColor = palette.textSecondary,
        dividerColor = palette.gridLine
    )

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.user_profile_card_bounce_rate), fontSize = 13.sp, color = palette.textSecondary)
                ScallopedCookieBadge(
                    valueText = (insight.bounceRate * 100f).roundToInt().toString(),
                    unitText = "%",
                    containerColor = if (insight.bounceRate > 0.25f) palette.cardError else palette.pillMutedBg,
                    contentColor = if (insight.bounceRate > 0.25f) palette.error else palette.pillMutedFg
                )
                Text(
                    text = stringResource(R.string.user_profile_bounce_of_views, insight.bounceCount, insight.viewedCount),
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
        ExpressiveBentoCard(containerColor = palette.cardMint, corner = 24.dp, modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.user_profile_avg_dwell), fontSize = 13.sp, color = palette.textSecondary)
                Text(
                    text = if (insight.avgDwellMs > 0L) formatDwellSeconds(insight.avgDwellMs) else "--",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(stringResource(R.string.user_profile_deep_total, insight.deepDwellCount), fontSize = 12.sp, color = palette.textPrimary)
                Text(stringResource(R.string.user_profile_impressions_total, insight.trackedImpressionCount), fontSize = 12.sp, color = palette.textSecondary)
            }
        }
    }

    // 5-bin dwell histogram
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.user_profile_dwell_hist_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            val labels = listOf("<2.8s", "3-10s", "10-30s", "30-60s", "60s+")
            val maxBin = insight.dwellHistogram.maxOrNull()?.coerceAtLeast(1) ?: 1
            Row(
                modifier = Modifier.fillMaxWidth().height(120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                labels.forEachIndexed { idx, label ->
                    val count = insight.dwellHistogram.getOrElse(idx) { 0 }
                    val frac = count.toFloat() / maxBin.toFloat()
                    val color = if (idx == 0) palette.error else palette.accentStrong
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(count.toString(), fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.padding(bottom = 4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.barTrack),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            if (count > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(frac.coerceAtLeast(0.14f))
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(color)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(label, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1)
                    }
                }
            }
        }
    }

    // Dwell multiplier response curve
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.user_profile_dwell_curve_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            DwellCurveChart(palette = palette)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.user_profile_curve_bounce), fontSize = 11.sp, color = palette.error)
                Text(stringResource(R.string.user_profile_curve_deep), fontSize = 11.sp, color = palette.accent)
                Text("90s+", fontSize = 11.sp, color = palette.textSecondary)
            }
            WavyDivider(color = palette.waveLine)
            Text(
                text = stringResource(R.string.user_profile_behavior_note),
                fontSize = 12.sp,
                color = palette.textSecondary,
                lineHeight = 18.sp
            )
        }
    }
}

/** Sub-page 4: Dual-horizon tag explorer (blended / 5-day short-term / 60-day long-term). */
@Composable
internal fun TagsDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onNavigateToTag: (String) -> Unit,
    onSuppressTag: (String) -> Unit
) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    ExpressiveSegmentedPills(
        options = listOf(
            stringResource(R.string.user_profile_horizon_blended),
            stringResource(R.string.user_profile_horizon_short),
            stringResource(R.string.user_profile_horizon_long)
        ),
        selectedIndex = mode,
        palette = palette,
        onSelect = { mode = it }
    )
    val list = when (mode) {
        1 -> insight.shortTermTags
        2 -> insight.longTermTags
        else -> insight.topTags
    }
    Text(stringResource(R.string.user_profile_tags_tip), fontSize = 12.sp, color = palette.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        if (list.isEmpty()) {
            Text(stringResource(R.string.user_profile_empty_hint), fontSize = 13.sp, color = palette.textSecondary, modifier = Modifier.padding(20.dp))
        } else {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.forEachIndexed { idx, term ->
                    val stat = insight.tagStats[term.key]
                    val subtitle = if (stat != null) {
                        stringResource(
                            R.string.user_profile_tag_stat_sub,
                            stat.count,
                            formatDurationCompact(stat.dwellMs),
                            stat.sharePercent
                        )
                    } else null
                    EditableWeightedRow(
                        label = "${idx + 1}. #${term.key}",
                        subtitle = subtitle,
                        term = term,
                        showHotBadge = mode == 0 && term.isShortTermHot,
                        barColor = if (mode == 1) palette.secondary else palette.accentStrong,
                        palette = palette,
                        onClick = { onNavigateToTag(term.key) },
                        onDismiss = { onSuppressTag(term.key) },
                        dismissCd = stringResource(R.string.user_profile_suppress_item)
                    )
                }
            }
        }
    }
}

/** Sub-page 5: Favorite artists affinity list. */
@Composable
internal fun ArtistsDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onNavigateToUser: (String) -> Unit,
    onSuppressArtist: (String) -> Unit
) {
    Text(stringResource(R.string.user_profile_artists_tip), fontSize = 12.sp, color = palette.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        if (insight.topArtists.isEmpty()) {
            Text(stringResource(R.string.user_profile_empty_hint), fontSize = 13.sp, color = palette.textSecondary, modifier = Modifier.padding(20.dp))
        } else {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                insight.topArtists.forEachIndexed { idx, term ->
                    val stat = insight.artistStats[term.key]
                    val displayName = stat?.displayName?.ifBlank { term.key } ?: term.key
                    val avatarUrl = FurAffinityScraper.resolveAvatarUrl("", term.key)
                    val meta = if (stat != null) {
                        stringResource(
                            R.string.user_profile_artist_stat_sub,
                            stat.favCount,
                            formatDurationCompact(stat.dwellMs),
                            stat.sharePercent
                        )
                    } else {
                        String.format(Locale.US, "%.1f", term.score)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onNavigateToUser(term.key) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${idx + 1}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (idx < 3) palette.accent else palette.textSecondary,
                            modifier = Modifier.width(18.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                        )
                        UserAvatar(
                            url = avatarUrl,
                            contentDescription = displayName,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(displayName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = meta,
                                    fontSize = 11.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1
                                )
                            }
                            DottedProgressTrack(term.normalized, palette.accentStrong, palette.barTrack)
                        }
                        IconButton(onClick = { onSuppressArtist(term.key) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.user_profile_suppress_item), tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Sub-page 6: Negative feedback (bounce/fatigue demotions), reversible suppressions, and hard filters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NegativeDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onRestoreBouncedTag: (String) -> Unit,
    onRestoreBouncedArtist: (String) -> Unit,
    onRestoreAllBounced: () -> Unit,
    onUnsuppressTag: (String) -> Unit,
    onUnsuppressArtist: (String) -> Unit,
    onNavigateToFilters: () -> Unit
) {
    ExpressiveBentoCard(
        containerColor = palette.cardError,
        corner = 26.dp,
        watermarkAlignment = Alignment.CenterEnd,
        watermarkColor = palette.error.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.user_profile_neg_summary_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Text(
                text = stringResource(
                    R.string.user_profile_neg_summary_desc,
                    insight.bounceCount,
                    insight.fatiguedPostCount,
                    insight.suppressedTags.size + insight.suppressedArtists.size
                ),
                fontSize = 13.sp,
                color = palette.textSecondary
            )
            if (insight.protectedBounceCount > 0) {
                Row(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(CircleShape)
                        .background(palette.pillSoftBg)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(14.dp))
                    Text(
                        text = stringResource(R.string.user_profile_neg_protected_pill, insight.protectedBounceCount),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.pillSoftFg
                    )
                }
            }
            if (insight.negativeTags.isNotEmpty() || insight.negativeArtists.isNotEmpty() || insight.bounceCount > 0) {
                FilledTonalButton(
                    onClick = onRestoreAllBounced,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = palette.pillAccentBg,
                        contentColor = palette.pillAccentFg
                    ),
                    shape = CircleShape,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.user_profile_neg_forgive_all), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    ExpressiveBentoCard(containerColor = palette.cardMint, corner = 22.dp, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.user_profile_neg_smart_hint),
            fontSize = 12.sp,
            color = palette.textPrimary,
            lineHeight = 18.sp,
            modifier = Modifier.padding(16.dp)
        )
    }

    // Auto bounce/skip negative tags & artists
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.user_profile_neg_auto_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            if (insight.negativeTags.isEmpty() && insight.negativeArtists.isEmpty()) {
                Text(stringResource(R.string.user_profile_neg_empty), fontSize = 13.sp, color = palette.textSecondary)
            } else {
                insight.negativeTags.forEach { term ->
                    RestorableNegativeRow("#${term.key}", term.normalized, palette) { onRestoreBouncedTag(term.key) }
                }
                insight.negativeArtists.forEach { term ->
                    RestorableNegativeRow("@${term.key}", term.normalized, palette) { onRestoreBouncedArtist(term.key) }
                }
            }
        }
    }

    // User-suppressed tags & artists
    if (insight.suppressedTags.isNotEmpty() || insight.suppressedArtists.isNotEmpty()) {
        ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.user_profile_neg_manual_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    insight.suppressedTags.forEach { tag ->
                        RestorableChip("#$tag", palette) { onUnsuppressTag(tag) }
                    }
                    insight.suppressedArtists.forEach { artist ->
                        RestorableChip("@$artist", palette) { onUnsuppressArtist(artist) }
                    }
                }
            }
        }
    }

    // Hard denylist bridge
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.user_profile_hard_filter_title), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    stringResource(R.string.user_profile_hard_filter_desc, insight.mutedWordCount, insight.blockedArtistCount),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
            FilledTonalButton(
                onClick = onNavigateToFilters,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = palette.pillSoftBg, contentColor = palette.pillSoftFg),
                shape = CircleShape
            ) {
                Icon(Icons.Default.FilterAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.user_profile_open_filters), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun EditableWeightedRow(
    label: String,
    term: WeightedTerm,
    showHotBadge: Boolean,
    barColor: Color,
    palette: ExpressiveProfilePalette,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    dismissCd: String,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showHotBadge) {
                    Box(
                        modifier = Modifier.clip(CircleShape).background(palette.pillAccentBg).padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(stringResource(R.string.user_profile_badge_hot), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.pillAccentFg)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    String.format(Locale.US, "%d%%", (term.normalized * 100f).roundToInt()),
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DottedProgressTrack(term.normalized, barColor, palette.barTrack)
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = dismissCd, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun RestorableNegativeRow(
    label: String,
    fraction: Float,
    palette: ExpressiveProfilePalette,
    onRestore: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SplitCapsuleBar(fraction = fraction, fillColor = palette.error, trackColor = palette.barTrack, height = 5.dp)
        }
        TextButton(onClick = onRestore) {
            Icon(Icons.Default.Restore, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.user_profile_restore), fontSize = 12.sp, color = palette.accent)
        }
    }
}

@Composable
private fun RestorableChip(label: String, palette: ExpressiveProfilePalette, onRestore: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.pillMutedBg)
            .clickable(onClick = onRestore)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(label, fontSize = 12.sp, color = palette.pillMutedFg)
        Icon(Icons.Default.Restore, contentDescription = stringResource(R.string.user_profile_restore), tint = palette.accent, modifier = Modifier.size(14.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FacetChipsCard(
    title: String,
    items: List<Pair<String, Float>>,
    containerColor: Color,
    chipBg: Color,
    chipFg: Color,
    palette: ExpressiveProfilePalette
) {
    if (items.isEmpty()) return
    ExpressiveBentoCard(containerColor = containerColor, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { (label, frac) ->
                    ExpressiveStatusPill(
                        text = "$label · ${(frac * 100f).roundToInt()}%",
                        containerColor = chipBg,
                        contentColor = chipFg
                    )
                }
            }
        }
    }
}

@Composable
private fun sourceLabel(source: RecommendationSignalSource): String = when (source) {
    RecommendationSignalSource.DOWNLOADED -> stringResource(R.string.user_profile_src_downloaded)
    RecommendationSignalSource.FAVORITED -> stringResource(R.string.user_profile_src_favorited)
    RecommendationSignalSource.WATCHED -> stringResource(R.string.user_profile_src_watched)
    RecommendationSignalSource.DEEP_DWELL -> stringResource(R.string.user_profile_src_deep_dwell)
    RecommendationSignalSource.SEARCH -> stringResource(R.string.user_profile_src_search)
    RecommendationSignalSource.HISTORY -> stringResource(R.string.user_profile_src_history)
    RecommendationSignalSource.BOUNCE -> stringResource(R.string.user_profile_src_bounce)
}

@Composable
private fun contentTypeLabel(key: String): String = when (key) {
    "art" -> stringResource(R.string.user_profile_type_art)
    "music" -> stringResource(R.string.user_profile_type_music)
    "story" -> stringResource(R.string.user_profile_type_story)
    "flash" -> "Flash"
    "photo" -> stringResource(R.string.user_profile_type_photo)
    "video" -> stringResource(R.string.user_profile_type_video)
    else -> key
}
