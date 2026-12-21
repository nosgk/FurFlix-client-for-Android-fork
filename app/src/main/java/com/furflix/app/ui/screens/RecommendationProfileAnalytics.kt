package com.furflix.app.ui.screens

import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.furflix.app.data.model.ActivitySessionEvent
import com.furflix.app.data.model.BriefGrade
import com.furflix.app.data.model.BriefRangePreset
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.RecommendationReportBuilder
import com.furflix.app.data.model.RecommendationSignalSource
import com.furflix.app.data.model.ReserveModeCalculator
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.data.remote.FurAffinityScraper
import com.furflix.app.ui.components.ActivityHeatmapGrid
import com.furflix.app.ui.components.DottedProgressTrack
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveSegmentedPills
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.GroupedStackedCard
import com.furflix.app.ui.components.MultiSegmentCapsuleBar
import com.furflix.app.ui.components.ReserveModeTheme
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.TenDayDualBarChart
import com.furflix.app.ui.components.TriMetricRibbon
import com.furflix.app.ui.components.UserAvatar
import com.furflix.app.ui.components.formatSharePercent
import com.furflix.app.ui.components.rememberReserveModeTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Sub-page: Today / Week / Month / Custom date-range brief with score, heatmap, and rankings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BriefDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onNavigateToUser: (String) -> Unit,
    onNavigateToTag: (String) -> Unit,
    onShareText: (String) -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(insight.allEvents.size, insight.reserve.todayDwellMs) { LocalDate.now(zone) }
    var presetIdx by rememberSaveable { mutableIntStateOf(1) }
    var periodOffset by rememberSaveable { mutableIntStateOf(0) }
    var customStartEpoch by rememberSaveable { mutableLongStateOf(today.minusDays(6).toEpochDay()) }
    var customEndEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var showDatePicker by remember { mutableStateOf(false) }

    val presets = BriefRangePreset.entries
    val preset = presets.getOrElse(presetIdx) { BriefRangePreset.WEEK }
    val (startDate, endDate) = remember(preset, periodOffset, customStartEpoch, customEndEpoch, today) {
        if (preset == BriefRangePreset.CUSTOM) {
            val s = LocalDate.ofEpochDay(customStartEpoch)
            val e = LocalDate.ofEpochDay(customEndEpoch)
            if (s <= e) s to e else e to s
        } else {
            RecommendationReportBuilder.presetDateRange(preset, periodOffset, zone)
        }
    }
    val report = remember(insight.allEvents, startDate, endDate) {
        RecommendationReportBuilder.buildBriefReport(insight.allEvents, startDate, endDate, zone)
    }
    val rangeLabel = remember(startDate, endDate) { formatDateRangeLabel(startDate, endDate) }
    val gradeLabel = briefGradeLabel(report.grade)
    val noneText = stringResource(R.string.user_profile_none_yet)
    val shareDisplayPct = if (insight.reserveStatsMode == ReserveStatsMode.BURST) {
        insight.reserve.overflowPercent
    } else {
        insight.reserve.percent
    }
    val sharePayload = stringResource(
        R.string.user_profile_brief_share_text_mode,
        rangeLabel,
        report.score,
        gradeLabel,
        formatDurationCompact(report.totalDwellMs),
        report.favoritesCount + report.downloadsCount,
        report.viewsCount,
        reserveModeTitle(insight.reserveStatsMode),
        shareDisplayPct,
        insight.reserve.currentMl,
        insight.reserve.capacityMl,
        report.topArtists.firstOrNull()?.displayName ?: noneText,
        report.topTags.firstOrNull()?.let { "#${it.tag}" } ?: noneText
    )

    ExpressiveSegmentedPills(
        options = listOf(
            stringResource(R.string.user_profile_brief_today),
            stringResource(R.string.user_profile_brief_week),
            stringResource(R.string.user_profile_brief_month),
            stringResource(R.string.user_profile_brief_custom)
        ),
        selectedIndex = presetIdx,
        palette = palette,
        onSelect = { idx ->
            presetIdx = idx
            if (presets[idx] == BriefRangePreset.CUSTOM) {
                showDatePicker = true
            } else {
                periodOffset = 0
            }
        }
    )

    // Date range stepper (tapping the center label opens the custom date-range picker)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = {
                if (preset == BriefRangePreset.CUSTOM) {
                    val span = (customEndEpoch - customStartEpoch).coerceAtLeast(0L) + 1L
                    customStartEpoch -= span
                    customEndEpoch -= span
                } else {
                    periodOffset -= 1
                }
            }
        ) {
            Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.user_profile_brief_prev), tint = palette.textPrimary)
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { showDatePicker = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Text(rangeLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val canGoNext = if (preset == BriefRangePreset.CUSTOM) endDate.isBefore(today) else periodOffset < 0
            IconButton(
                enabled = canGoNext,
                onClick = {
                    if (preset == BriefRangePreset.CUSTOM) {
                        val span = (customEndEpoch - customStartEpoch).coerceAtLeast(0L) + 1L
                        customStartEpoch += span
                        customEndEpoch = (customEndEpoch + span).coerceAtMost(today.toEpochDay())
                    } else if (periodOffset < 0) {
                        periodOffset += 1
                    }
                }
            ) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = stringResource(R.string.user_profile_brief_next),
                    tint = if (canGoNext) palette.textPrimary else palette.textSecondary.copy(alpha = 0.35f)
                )
            }
            IconButton(onClick = { onShareText(sharePayload) }) {
                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.user_profile_brief_share_cd), tint = palette.accent, modifier = Modifier.size(18.dp))
            }
        }
    }

    // Grouped stacked summary: score card + reading metrics + rating mix (mirrors Screenshot 4)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        GroupedStackedCard(index = 0, count = 3, containerColor = palette.cardNeutral) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.user_profile_brief_score_title),
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    ExpressiveStatusPill(
                        text = gradeLabel,
                        containerColor = if (report.grade == BriefGrade.S || report.grade == BriefGrade.A) palette.pillAccentBg else palette.pillSoftBg,
                        contentColor = if (report.grade == BriefGrade.S || report.grade == BriefGrade.A) palette.pillAccentFg else palette.pillSoftFg
                    )
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${report.score}",
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accentStrong,
                        style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum")
                    )
                    Text("/ 100", fontSize = 15.sp, color = palette.textSecondary, modifier = Modifier.padding(bottom = 8.dp))
                }
                Text(
                    text = briefGradeBlurb(report.grade),
                    fontSize = 13.sp,
                    color = palette.textPrimary,
                    lineHeight = 19.sp
                )
            }
        }
        GroupedStackedCard(index = 1, count = 3, containerColor = palette.cardNeutral) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TriMetricRibbon(
                    items = listOf(
                        Triple(stringResource(R.string.user_profile_col_saved), "${report.favoritesCount + report.downloadsCount}", palette.accentStrong),
                        Triple(stringResource(R.string.user_profile_col_viewed), "${report.viewsCount}", palette.reserveDrain),
                        Triple(stringResource(R.string.user_profile_col_time), formatDurationCompact(report.totalDwellMs), palette.textPrimary)
                    ),
                    containerColor = palette.cardRibbon,
                    labelColor = palette.textSecondary,
                    dividerColor = palette.gridLine
                )
                Text(
                    text = stringResource(
                        R.string.user_profile_brief_active_days,
                        report.activeDays,
                        report.totalDays,
                        formatDurationCompact(report.avgDwellMs)
                    ),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
        }
        GroupedStackedCard(index = 2, count = 3, containerColor = palette.cardNeutral) {
            val ratedTotal = report.generalCount + report.matureCount + report.adultCount
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.user_profile_brief_rating_title), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                MultiSegmentCapsuleBar(
                    segments = listOf(
                        report.generalCount.toFloat() to palette.secondary,
                        report.matureCount.toFloat() to palette.chartColors.getOrElse(4) { palette.tertiary },
                        report.adultCount.toFloat() to palette.reserveDrain
                    ),
                    trackColor = palette.barTrack
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${stringResource(R.string.user_profile_rating_general)} ${formatSharePercent(report.generalCount, ratedTotal)}%", fontSize = 11.sp, color = palette.textSecondary)
                    Text("${stringResource(R.string.user_profile_rating_mature)} ${formatSharePercent(report.matureCount, ratedTotal)}%", fontSize = 11.sp, color = palette.textSecondary)
                    Text("${stringResource(R.string.user_profile_rating_adult)} ${formatSharePercent(report.adultCount, ratedTotal)}%", fontSize = 11.sp, color = palette.reserveDrain)
                }
            }
        }
    }

    // 7x24 Activity Heatmap (mirrors Screenshot 5)
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.user_profile_brief_heatmap_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Text(stringResource(R.string.user_profile_brief_heatmap_sub), fontSize = 11.sp, color = palette.textSecondary)
            val rowLabels = report.heatmapDayEpochs.map { epoch ->
                if (epoch < 0L) {
                    weekdayShortLabel((-epoch).toInt())
                } else {
                    val d = LocalDate.ofEpochDay(epoch)
                    "${weekdayShortLabel(d.dayOfWeek.value)} ${d.dayOfMonth}"
                }
            }
            ActivityHeatmapGrid(rows = report.heatmap, rowLabels = rowLabels, palette = palette)
        }
    }

    // Cheeky insights bullets
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.user_profile_brief_insights_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            if (report.peakHour < 0 && report.topArtists.isEmpty()) {
                Text(stringResource(R.string.user_profile_brief_insight_empty), fontSize = 12.sp, color = palette.textSecondary)
            } else {
                if (report.peakHour >= 0) {
                    val hourText = formatHourLabel(report.peakHour)
                    InsightBullet(
                        title = stringResource(R.string.user_profile_brief_insight_peak, hourText, report.peakHourSharePercent),
                        subtitle = stringResource(R.string.user_profile_brief_insight_peak_sub),
                        palette = palette
                    )
                }
                report.topArtists.firstOrNull()?.let { top ->
                    InsightBullet(
                        title = stringResource(R.string.user_profile_brief_insight_artist, top.displayName, top.count, formatDurationCompact(top.dwellMs)),
                        subtitle = null,
                        palette = palette
                    )
                }
                val rated = report.generalCount + report.matureCount + report.adultCount
                if (rated > 0) {
                    val spicyPct = formatSharePercent(report.matureCount + report.adultCount, rated)
                    InsightBullet(
                        title = stringResource(R.string.user_profile_brief_insight_adult, spicyPct),
                        subtitle = null,
                        palette = palette
                    )
                }
            }
        }
    }

    // Top artists in selected range (with real UserAvatar)
    if (report.topArtists.isNotEmpty()) {
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.user_profile_brief_top_artists), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                report.topArtists.take(6).forEach { artist ->
                    val url = remember(artist.slug) { FurAffinityScraper.resolveAvatarUrl("", artist.slug) }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onNavigateToUser(artist.slug) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatar(url = url, contentDescription = artist.displayName, size = 34.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(artist.displayName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    stringResource(R.string.user_profile_artist_stat_sub, artist.favCount, formatDurationCompact(artist.dwellMs), artist.sharePercent),
                                    fontSize = 11.sp,
                                    color = palette.textSecondary
                                )
                            }
                            DottedProgressTrack(artist.normalized, palette.accentStrong, palette.barTrack)
                        }
                    }
                }
            }
        }
    }

    // Top tags in selected range
    if (report.topTags.isNotEmpty()) {
        ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.user_profile_brief_top_tags), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                report.topTags.take(8).forEachIndexed { idx, tag ->
                    Column(
                        modifier = Modifier.fillMaxWidth().clickable { onNavigateToTag(tag.tag) },
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${idx + 1}. #${tag.tag}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                stringResource(R.string.user_profile_tag_stat_sub, tag.count, formatDurationCompact(tag.dwellMs), tag.sharePercent),
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                        com.furflix.app.ui.components.ProfileTagTranslationText(
                            rawTag = tag.tag,
                            color = palette.accent,
                            fontSize = 11.sp
                        )
                        DottedProgressTrack(tag.normalized, palette.secondary, palette.barTrack)
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            initialSelectedEndDateMillis = endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    enabled = pickerState.selectedStartDateMillis != null,
                    onClick = {
                        val sMs = pickerState.selectedStartDateMillis ?: return@TextButton
                        val eMs = pickerState.selectedEndDateMillis ?: sMs
                        customStartEpoch = Instant.ofEpochMilli(sMs).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        customEndEpoch = Instant.ofEpochMilli(eMs).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        presetIdx = BriefRangePreset.CUSTOM.ordinal
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.user_profile_brief_picker_confirm), color = palette.accentStrong, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel), color = palette.textSecondary)
                }
            }
        ) {
            DateRangePicker(
                state = pickerState,
                title = {
                    Text(
                        text = stringResource(R.string.user_profile_brief_picker_title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
                    )
                },
                modifier = Modifier.fillMaxWidth().height(480.dp)
            )
        }
    }
}

@Composable
private fun InsightBullet(title: String, subtitle: String?, palette: ExpressiveProfilePalette) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(palette.accentStrong)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, color = palette.textSecondary)
            }
        }
    }
}

/** Sub-page: 10-day bar chart + grouped stacked Today / Yesterday / date session timeline. */
@Composable
internal fun HistoryDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onNavigateToPost: ((String) -> Unit)?
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(insight.allEvents.size, insight.reserve.todayDwellMs) { LocalDate.now(zone) }
    val yesterday = remember(today) { today.minusDays(1) }
    val modeTheme = rememberReserveModeTheme(insight.reserveStatsMode, palette)
    val dayLabels = insight.tenDayBars.map { weekdayShortLabel(it.dayOfWeekIso) }

    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            TenDayDualBarChart(
                bars = insight.tenDayBars,
                dayLabels = dayLabels,
                savedLabel = stringResource(R.string.user_profile_legend_saved),
                viewedLabel = stringResource(R.string.user_profile_legend_viewed),
                noDataLabel = stringResource(R.string.user_profile_legend_nodata),
                palette = palette,
                chartHeight = 88.dp,
                legendOnTop = false
            )
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 22.dp, modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.user_profile_history_sessions), fontSize = 12.sp, color = palette.textSecondary)
                Text(
                    text = "${insight.allEvents.size}",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.accentStrong,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
                )
            }
        }
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 22.dp, modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = palette.reserveDrain, modifier = Modifier.size(14.dp))
                    Text(stringResource(R.string.user_profile_history_streak), fontSize = 12.sp, color = palette.textSecondary)
                }
                Text(
                    text = stringResource(R.string.user_profile_history_streak_val, insight.streakDays),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            }
        }
    }

    var visibleLimit by remember(insight.allEvents.size) { mutableIntStateOf(60) }
    val recent = remember(insight.allEvents, visibleLimit) { insight.allEvents.take(visibleLimit) }
    if (recent.isEmpty()) {
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 22.dp, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.user_profile_history_empty),
                fontSize = 13.sp,
                color = palette.textSecondary,
                modifier = Modifier.padding(18.dp)
            )
        }
        return
    }

    val grouped = remember(recent) {
        recent.groupBy { Instant.ofEpochMilli(it.tsMs).atZone(zone).toLocalDate() }
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MM-dd", Locale.getDefault()) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }

    grouped.forEach { (date, items) ->
        val header = when (date) {
            today -> stringResource(R.string.user_profile_history_today)
            yesterday -> stringResource(R.string.user_profile_history_yesterday)
            else -> "${date.format(dateFmt)} ${weekdayShortLabel(date.dayOfWeek.value)}"
        }
        Text(
            text = header,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.accentStrong,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items.forEachIndexed { idx, ev ->
                HistoryEventRow(
                    event = ev,
                    mode = insight.reserveStatsMode,
                    modeTheme = modeTheme,
                    index = idx,
                    count = items.size,
                    timeText = Instant.ofEpochMilli(ev.tsMs).atZone(zone).format(timeFmt),
                    palette = palette,
                    onClick = if (ev.submissionId.isNotEmpty() && onNavigateToPost != null) {
                        { onNavigateToPost(ev.submissionId) }
                    } else null
                )
            }
        }
    }

    if (insight.allEvents.size > recent.size) {
        androidx.compose.material3.OutlinedButton(
            onClick = { visibleLimit += 80 },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(
                    R.string.user_profile_history_load_more,
                    insight.allEvents.size - recent.size
                )
            )
        }
    }

    Text(
        text = stringResource(R.string.user_profile_history_unlimited_note, recent.size, insight.allEvents.size),
        fontSize = 11.sp,
        color = palette.textSecondary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun HistoryEventRow(
    event: ActivitySessionEvent,
    mode: ReserveStatsMode,
    modeTheme: ReserveModeTheme,
    index: Int,
    count: Int,
    timeText: String,
    palette: ExpressiveProfilePalette,
    onClick: (() -> Unit)?
) {
    val isSaved = event.source == RecommendationSignalSource.FAVORITED || event.source == RecommendationSignalSource.DOWNLOADED
    val isBounce = event.source == RecommendationSignalSource.BOUNCE
    val modeDelta = ReserveModeCalculator.historyEventDelta(event, mode)
    val deltaText = when (mode) {
        ReserveStatsMode.RESERVE -> if (modeDelta > 0) stringResource(R.string.user_profile_history_drain_fmt, modeDelta) else ""
        ReserveStatsMode.DISCIPLINE -> when {
            modeDelta < 0 -> stringResource(R.string.user_profile_history_drain_fmt, abs(modeDelta))
            modeDelta > 0 -> stringResource(R.string.user_profile_discipline_history_gain_fmt, modeDelta)
            else -> ""
        }
        ReserveStatsMode.BURST -> if (modeDelta > 0) stringResource(R.string.user_profile_burst_history_ml_fmt, modeDelta) else ""
    }
    val deltaColor = when (mode) {
        ReserveStatsMode.RESERVE -> if (isSaved) palette.accentStrong else palette.reserveDrain
        ReserveStatsMode.DISCIPLINE -> if (modeDelta < 0) modeTheme.eventAccent else modeTheme.accent
        ReserveStatsMode.BURST -> modeTheme.accent
    }
    val barColor = when {
        isBounce -> palette.textSecondary
        mode != ReserveStatsMode.RESERVE && modeDelta != 0 -> deltaColor
        isSaved -> palette.accentStrong
        else -> palette.reserveDrain
    }
    val titleText = event.title.ifBlank {
        if (event.submissionId.isNotEmpty()) stringResource(R.string.user_profile_history_untitled, event.submissionId)
        else event.artistDisplay.ifBlank { event.artist }
    }
    GroupedStackedCard(index = index, count = count, containerColor = palette.cardNeutral, onClick = onClick) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(titleText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val author = event.artistDisplay.ifBlank { event.artist }
                    val durText = if (event.dwellMs > 0L) formatDurationCompact(event.dwellMs) else ""
                    val subLine = listOf(author, durText).filter { it.isNotEmpty() }.joinToString(" · ")
                    if (subLine.isNotEmpty()) {
                        Text(subLine, fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    if (deltaText.isNotEmpty()) {
                        Text(
                            text = deltaText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = deltaColor,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                        )
                    }
                    Text(timeText, fontSize = 10.sp, color = palette.textSecondary)
                }
            }
            val frac = when {
                event.dwellMs > 0L -> (event.dwellMs / 60_000f).coerceIn(0.08f, 1f)
                isSaved -> 0.55f
                else -> 0.12f
            }
            SplitCapsuleBar(
                fraction = frac,
                fillColor = barColor,
                trackColor = barColor.copy(alpha = 0.22f),
                height = 8.dp
            )
            if (event.rating.isNotEmpty() || event.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (event.rating.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.pillSoftBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(event.rating, fontSize = 10.sp, color = palette.pillSoftFg, fontWeight = FontWeight.Medium)
                        }
                    }
                    event.tags.take(2).forEach { tag ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.barTrack.copy(alpha = 0.7f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text("#$tag", fontSize = 10.sp, color = palette.textSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun briefGradeLabel(grade: BriefGrade): String = when (grade) {
    BriefGrade.S -> stringResource(R.string.user_profile_brief_grade_s)
    BriefGrade.A -> stringResource(R.string.user_profile_brief_grade_a)
    BriefGrade.B -> stringResource(R.string.user_profile_brief_grade_b)
    BriefGrade.C -> stringResource(R.string.user_profile_brief_grade_c)
    BriefGrade.IDLE -> stringResource(R.string.user_profile_brief_grade_idle)
}

@Composable
private fun briefGradeBlurb(grade: BriefGrade): String = when (grade) {
    BriefGrade.S -> stringResource(R.string.user_profile_brief_blurb_s)
    BriefGrade.A -> stringResource(R.string.user_profile_brief_blurb_a)
    BriefGrade.B -> stringResource(R.string.user_profile_brief_blurb_b)
    BriefGrade.C -> stringResource(R.string.user_profile_brief_blurb_c)
    BriefGrade.IDLE -> stringResource(R.string.user_profile_brief_blurb_idle)
}

@Composable
internal fun formatDurationCompact(ms: Long): String {
    if (ms <= 0L) return stringResource(R.string.user_profile_dur_zero)
    val totalSec = (ms / 1000L).coerceAtLeast(1L)
    val days = totalSec / 86_400L
    val hours = (totalSec % 86_400L) / 3_600L
    val mins = (totalSec % 3_600L) / 60L
    val secs = totalSec % 60L
    return when {
        days > 0L -> stringResource(R.string.user_profile_dur_day_hour, days.toInt(), hours.toInt())
        hours > 0L -> stringResource(R.string.user_profile_dur_hour_min, hours.toInt(), mins.toInt())
        mins >= 10L -> stringResource(R.string.user_profile_dur_min, mins.toInt())
        mins > 0L -> stringResource(R.string.user_profile_dur_min_sec, mins.toInt(), secs.toInt())
        else -> stringResource(R.string.user_profile_dur_sec, secs.toInt())
    }
}

@Composable
internal fun formatHoursToFull(hours: Float): String {
    if (hours <= 0.05f) return stringResource(R.string.user_profile_reserve_eta_full)
    val totalMin = (hours * 60f).roundToInt().coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) {
        stringResource(R.string.user_profile_dur_hour_min, h, m)
    } else {
        stringResource(R.string.user_profile_dur_min, m)
    }
}

@Composable
internal fun weekdayShortLabel(isoDay: Int): String = when (isoDay) {
    1 -> stringResource(R.string.user_profile_dow_1)
    2 -> stringResource(R.string.user_profile_dow_2)
    3 -> stringResource(R.string.user_profile_dow_3)
    4 -> stringResource(R.string.user_profile_dow_4)
    5 -> stringResource(R.string.user_profile_dow_5)
    6 -> stringResource(R.string.user_profile_dow_6)
    else -> stringResource(R.string.user_profile_dow_7)
}

internal fun formatHourLabel(hour: Int): String =
    "${hour.coerceIn(0, 23).toString().padStart(2, '0')}:00"

internal fun formatDateRangeLabel(start: LocalDate, end: LocalDate): String {
    val locale = Locale.getDefault()
    val skeleton = if (start.year == end.year) "MMMd" else "yMMMd"
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    val fmt = DateTimeFormatter.ofPattern(pattern, locale)
    return if (start == end) start.format(fmt) else "${start.format(fmt)} - ${end.format(fmt)}"
}
