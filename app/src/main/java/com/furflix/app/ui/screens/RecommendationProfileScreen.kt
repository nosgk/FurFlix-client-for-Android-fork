package com.furflix.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.R
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.WeightedTerm
import com.furflix.app.ui.components.BehaviorLegendRow
import com.furflix.app.ui.components.ExpressiveArcGauge
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.HeroCapsuleOrLineChart
import com.furflix.app.ui.components.HeroChartModeToggle
import com.furflix.app.ui.components.PreferencePreviewRow
import com.furflix.app.ui.components.ScallopedCookieBadge
import com.furflix.app.ui.components.SparklineMetricCard
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.WavyDivider
import com.furflix.app.ui.components.rememberExpressiveProfilePalette
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import java.util.Locale
import kotlin.math.roundToInt

enum class ProfileSubPage {
    OVERVIEW,
    ENGINE,
    SIGNALS,
    BEHAVIOR,
    TAGS,
    ARTISTS,
    NEGATIVE
}

/**
 * Material 3 Expressive "User Profile" screen exposing the local recommendation engine's
 * live metrics, dual-horizon taste profile, bounce/fatigue signals, and recall query plan.
 * Every bento card opens a dedicated drill-down sub-page for inspection and control.
 */
@Composable
fun RecommendationProfileScreen(
    onBack: () -> Unit,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onNavigateToFilters: () -> Unit,
    viewModel: MainViewModel = viewModel()
) {
    val insight by viewModel.profileInsight.collectAsState()
    val personalizedEnabled by viewModel.personalizedRecommendationsEnabled.collectAsState()
    var activePage by rememberSaveable { mutableStateOf(ProfileSubPage.OVERVIEW) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshProfileInsight()
    }

    BackHandler(enabled = activePage != ProfileSubPage.OVERVIEW) {
        activePage = ProfileSubPage.OVERVIEW
    }

    val palette = rememberExpressiveProfilePalette()
    val hazeState = remember { HazeState() }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val pageTitle = when (activePage) {
        ProfileSubPage.OVERVIEW -> stringResource(R.string.user_profile_title)
        ProfileSubPage.ENGINE -> stringResource(R.string.user_profile_sub_engine)
        ProfileSubPage.SIGNALS -> stringResource(R.string.user_profile_sub_signals)
        ProfileSubPage.BEHAVIOR -> stringResource(R.string.user_profile_sub_behavior)
        ProfileSubPage.TAGS -> stringResource(R.string.user_profile_sub_tags)
        ProfileSubPage.ARTISTS -> stringResource(R.string.user_profile_sub_artists)
        ProfileSubPage.NEGATIVE -> stringResource(R.string.user_profile_sub_negative)
    }

    val handleBack: () -> Unit = {
        if (activePage == ProfileSubPage.OVERVIEW) onBack() else activePage = ProfileSubPage.OVERVIEW
    }

    val topBar: @Composable (com.furflix.app.ui.glass.backdrop.Backdrop?) -> Unit = { backdrop ->
        HazeTopAppBar(
            title = { Text(pageTitle, color = palette.textPrimary, fontWeight = FontWeight.SemiBold) },
            hazeState = hazeState,
            backdrop = backdrop,
            navigationIcon = {
                IconButton(onClick = handleBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = palette.textPrimary
                    )
                }
            },
            actions = {
                if (activePage == ProfileSubPage.OVERVIEW) {
                    IconButton(onClick = { viewModel.refreshProfileInsight() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.user_profile_refresh),
                            tint = palette.textPrimary
                        )
                    }
                }
            }
        )
    }

    LiquidGlassScreenHost(
        overlay = { pageBackdrop -> if (glassEnabled) topBar(pageBackdrop) }
    ) {
        Scaffold(
            containerColor = if (glassEnabled) Color.Transparent else palette.canvas,
            topBar = { if (!glassEnabled) topBar(null) }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (glassEnabled) Modifier
                        else Modifier.padding(padding).background(palette.canvas)
                    )
                    .conditionalHazeSource(hazeState, glassEnabled)
            ) {
                val data = insight
                if (data == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                } else {
                    val topPad = if (glassEnabled) statusTop + 68.dp else 8.dp
                    val bottomPad = (if (glassEnabled) navBottom else 0.dp) + 40.dp
                    AnimatedContent(
                        targetState = activePage,
                        transitionSpec = {
                            val forward = targetState != ProfileSubPage.OVERVIEW
                            val enter = fadeIn() + slideInHorizontally { if (forward) it / 8 else -it / 8 }
                            val exit = fadeOut() + slideOutHorizontally { if (forward) -it / 8 else it / 8 }
                            enter togetherWith exit
                        },
                        label = "profileSubPage"
                    ) { page ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 14.dp, end = 14.dp, top = topPad, bottom = bottomPad),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (page) {
                                ProfileSubPage.OVERVIEW -> ProfileOverviewBento(
                                    insight = data,
                                    personalizedEnabled = personalizedEnabled,
                                    palette = palette,
                                    onOpen = { activePage = it },
                                    onNavigateToTag = onNavigateToTag,
                                    onNavigateToUser = onNavigateToUser,
                                    onRequestClear = { showClearDialog = true }
                                )
                                ProfileSubPage.ENGINE -> EngineDetailPage(
                                    insight = data,
                                    personalizedEnabled = personalizedEnabled,
                                    palette = palette,
                                    onSelectExploration = viewModel::setRecommendationExploration,
                                    onRequestClear = { showClearDialog = true }
                                )
                                ProfileSubPage.SIGNALS -> SignalsDetailPage(
                                    insight = data,
                                    palette = palette
                                )
                                ProfileSubPage.BEHAVIOR -> BehaviorDetailPage(
                                    insight = data,
                                    palette = palette
                                )
                                ProfileSubPage.TAGS -> TagsDetailPage(
                                    insight = data,
                                    palette = palette,
                                    onNavigateToTag = onNavigateToTag,
                                    onSuppressTag = { viewModel.setRecommendationTagSuppressed(it, true) }
                                )
                                ProfileSubPage.ARTISTS -> ArtistsDetailPage(
                                    insight = data,
                                    palette = palette,
                                    onNavigateToUser = onNavigateToUser,
                                    onSuppressArtist = { viewModel.setRecommendationArtistSuppressed(it, true) }
                                )
                                ProfileSubPage.NEGATIVE -> NegativeDetailPage(
                                    insight = data,
                                    palette = palette,
                                    onRestoreBouncedTag = viewModel::restoreBouncedTag,
                                    onRestoreBouncedArtist = viewModel::restoreBouncedArtist,
                                    onUnsuppressTag = { viewModel.setRecommendationTagSuppressed(it, false) },
                                    onUnsuppressArtist = { viewModel.setRecommendationArtistSuppressed(it, false) },
                                    onNavigateToFilters = onNavigateToFilters
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = palette.cardHero,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text(stringResource(R.string.user_profile_clear_title)) },
            text = { Text(stringResource(R.string.user_profile_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearRecommendationProfile()
                    }
                ) {
                    Text(stringResource(R.string.user_profile_clear_confirm), color = palette.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ProfileOverviewBento(
    insight: RecommendationProfileInsight,
    personalizedEnabled: Boolean,
    palette: ExpressiveProfilePalette,
    onOpen: (ProfileSubPage) -> Unit,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onRequestClear: () -> Unit
) {
    var showLineChart by rememberSaveable { mutableStateOf(false) }
    var showArtists by rememberSaveable { mutableStateOf(false) }

    val explorationShort = explorationLabel(insight.explorationLevel)
    val stateLabel = when {
        !personalizedEnabled -> stringResource(R.string.user_profile_status_paused)
        insight.isColdStart -> stringResource(R.string.user_profile_status_learning)
        else -> stringResource(R.string.user_profile_status_ready)
    }

    // 1. Hero Card (full-width)
    ExpressiveBentoCard(
        containerColor = palette.cardHero,
        corner = 28.dp,
        onClick = { onOpen(ProfileSubPage.ENGINE) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.user_profile_card_overview),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                ExpressiveStatusPill(
                    text = explorationShort,
                    containerColor = palette.pillSoftBg,
                    contentColor = palette.pillSoftFg,
                    leading = {
                        Icon(Icons.Default.Explore, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(13.dp))
                    }
                )
                Spacer(Modifier.width(6.dp))
                ExpressiveStatusPill(
                    text = stateLabel,
                    containerColor = if (personalizedEnabled && !insight.isColdStart) palette.pillAccentBg else palette.pillMutedBg,
                    contentColor = if (personalizedEnabled && !insight.isColdStart) palette.pillAccentFg else palette.pillMutedFg,
                    leading = {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = if (personalizedEnabled && !insight.isColdStart) palette.pillAccentFg else palette.pillMutedFg,
                            modifier = Modifier.size(13.dp)
                        )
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
                ExpressiveArcGauge(
                    percent = insight.maturityPercent,
                    trackColor = palette.barTrack,
                    progressColor = palette.accent,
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
                        onSelectLine = { showLineChart = it }
                    )
                    HeroCapsuleOrLineChart(
                        buckets = insight.activityBuckets,
                        showLine = showLineChart,
                        palette = palette
                    )
                }
            }
        }
    }

    // 2. Asymmetric middle bento row (left stacked pair | right tall session card)
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.weight(0.47f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Left-top compact accent card
            ExpressiveBentoCard(
                containerColor = palette.cardMint,
                corner = 22.dp,
                onClick = { onOpen(ProfileSubPage.ENGINE) },
                watermarkAlignment = Alignment.CenterEnd,
                watermarkColor = palette.watermark,
                watermarkSize = 92.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = stringResource(R.string.user_profile_card_mode),
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (insight.isColdStart) {
                            stringResource(R.string.user_profile_measuring)
                        } else {
                            stringResource(R.string.user_profile_mode_headline, explorationShort)
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Left-bottom scalloped cookie card
            ExpressiveBentoCard(
                containerColor = palette.cardSoft,
                corner = 24.dp,
                onClick = { onOpen(ProfileSubPage.SIGNALS) },
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.user_profile_card_diversity),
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
                    val hasDiversity = insight.diversityScore > 0f
                    ScallopedCookieBadge(
                        valueText = if (hasDiversity) (insight.diversityScore * 100f).roundToInt().toString() else "--",
                        unitText = "%",
                        containerColor = palette.pillMutedBg,
                        contentColor = palette.pillMutedFg
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(palette.pillMutedBg)
                            .padding(vertical = 8.dp, horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (insight.isColdStart) {
                                "${insight.signalCount} / ${insight.coldStartThreshold}"
                            } else {
                                "${insight.storedSeedCount} / ${insight.maxStoreCapacity}"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.pillMutedFg,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = insight.positiveSignalCount.toString(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.barTrack)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.user_profile_entropy_hint),
                                fontSize = 10.sp,
                                color = palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Right tall behavior card
        ExpressiveBentoCard(
            containerColor = palette.cardNeutral,
            corner = 24.dp,
            onClick = { onOpen(ProfileSubPage.BEHAVIOR) },
            watermarkAlignment = Alignment.TopEnd,
            watermarkColor = palette.watermark,
            watermarkSize = 136.dp,
            modifier = Modifier.weight(0.53f).fillMaxHeight()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.user_profile_card_behavior),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.user_profile_recent_7d), fontSize = 11.sp, color = palette.textSecondary)
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        text = "+${insight.recentPositiveCount}",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.user_profile_deep_count_inline, insight.recentDeepCount),
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.user_profile_avg_dwell), fontSize = 11.sp, color = palette.textSecondary)
                Text(
                    text = if (insight.avgDwellMs > 0L) formatDwellSeconds(insight.avgDwellMs) else stringResource(R.string.user_profile_measuring),
                    fontSize = 15.sp,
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
                    label = stringResource(R.string.user_profile_positive_signals),
                    value = insight.positiveSignalCount.toString(),
                    palette = palette
                )
                Spacer(Modifier.height(6.dp))
                BehaviorLegendRow(
                    dotColor = if (insight.bounceCount > 0) palette.error else palette.textSecondary,
                    label = stringResource(R.string.user_profile_bounces),
                    value = insight.bounceCount.toString(),
                    palette = palette
                )
            }
        }
    }

    // 3. Equal dual sparkline metric cards
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SparklineMetricCard(
            title = stringResource(R.string.user_profile_card_short_term),
            bigValue = insight.shortTermSharePercent.toString(),
            unit = "%",
            valueColor = palette.accent,
            topStat = stringResource(R.string.user_profile_new_tags_short, insight.recentNewTagCount),
            bottomStat = stringResource(R.string.user_profile_total_tags_short, insight.totalUniqueTagCount),
            sparkline = insight.shortTermSparkline,
            sparkColor = palette.accent,
            palette = palette,
            onClick = { onOpen(ProfileSubPage.TAGS) },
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
            onClick = { onOpen(ProfileSubPage.NEGATIVE) },
            modifier = Modifier.weight(1f)
        )
    }

    // 4. Bottom full-width preference ranking card (tags / artists toggle)
    ExpressiveBentoCard(
        containerColor = palette.cardNeutral,
        corner = 24.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.user_profile_card_preferences),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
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
                        .clickable { onOpen(if (showArtists) ProfileSubPage.ARTISTS else ProfileSubPage.TAGS) }
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = (if (showArtists) insight.topArtists.size else insight.totalUniqueTagCount).toString(),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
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

            val previewItems: List<WeightedTerm> = if (showArtists) insight.topArtists.take(5) else insight.topTags.take(5)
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
                        PreferencePreviewRow(
                            term = term,
                            badgeColor = badgeColor,
                            prefix = if (showArtists) "@" else "#",
                            palette = palette,
                            onClick = { if (showArtists) onNavigateToUser(term.key) else onNavigateToTag(term.key) }
                        )
                    }
                }
            }
        }
    }

    // 5. Quiet local-only privacy footer
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
            Text(stringResource(R.string.user_profile_local_only), fontSize = 11.sp, color = palette.textSecondary)
        }
        if (insight.hasAnyStoredData) {
            TextButton(onClick = onRequestClear) {
                Text(stringResource(R.string.user_profile_clear_action), fontSize = 12.sp, color = palette.error)
            }
        }
    }
}

@Composable
internal fun explorationLabel(level: ExplorationLevel): String = when (level) {
    ExplorationLevel.FOCUSED -> stringResource(R.string.user_profile_explore_focused)
    ExplorationLevel.BALANCED -> stringResource(R.string.user_profile_explore_balanced)
    ExplorationLevel.EXPLORE -> stringResource(R.string.user_profile_explore_discover)
}

@Composable
internal fun formatDwellSeconds(ms: Long): String {
    val sec = ms / 1000.0
    return if (sec >= 60.0) {
        val m = (sec / 60.0).toInt()
        val s = (sec % 60.0).roundToInt()
        stringResource(R.string.user_profile_dwell_min_sec, m, s)
    } else {
        stringResource(R.string.user_profile_dwell_sec, String.format(Locale.US, "%.1f", sec))
    }
}
