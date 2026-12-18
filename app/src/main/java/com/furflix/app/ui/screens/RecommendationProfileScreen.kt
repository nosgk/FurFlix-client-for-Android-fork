package com.furflix.app.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.R
import com.furflix.app.data.model.BriefRangePreset
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.RecommendationReportBuilder
import com.furflix.app.data.model.ReserveTier
import com.furflix.app.data.model.WeightedTerm
import com.furflix.app.ui.components.BehaviorLegendRow
import com.furflix.app.ui.components.ExpressiveArcGauge
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.HeroChartModeToggle
import com.furflix.app.ui.components.PreferencePreviewRow
import com.furflix.app.ui.components.ReserveCapsuleOrLineChart
import com.furflix.app.ui.components.ScallopedCookieBadge
import com.furflix.app.ui.components.ScallopedIconBadge
import com.furflix.app.ui.components.SparklineMetricCard
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.TenDayDualBarChart
import com.furflix.app.ui.components.ToolQuickTile
import com.furflix.app.ui.components.TriMetricRibbon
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
    RESERVE,
    BRIEF,
    HISTORY,
    ENGINE,
    SIGNALS,
    BEHAVIOR,
    TAGS,
    ARTISTS,
    NEGATIVE
}

/**
 * Material 3 Expressive "User Profile" screen exposing the local recommendation engine,
 * playful reserve telemetry, favorite artist/tag rankings, 10-day history, and
 * customizable Today / Week / Month / Custom-range briefs. Adapts into a master-detail
 * two-pane layout on wide screens (`>= 840.dp`).
 */
@Composable
fun RecommendationProfileScreen(
    onBack: () -> Unit,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onNavigateToFilters: () -> Unit,
    onNavigateToPost: ((String) -> Unit)? = null,
    viewModel: MainViewModel = viewModel()
) {
    val insight by viewModel.profileInsight.collectAsState()
    val personalizedEnabled by viewModel.personalizedRecommendationsEnabled.collectAsState()
    val isTwoPane = LocalConfiguration.current.screenWidthDp >= 840
    var activePage by rememberSaveable { mutableStateOf(ProfileSubPage.OVERVIEW) }
    var wideDetailPage by rememberSaveable { mutableStateOf(ProfileSubPage.BRIEF) }
    var showClearDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val shareViaLabel = stringResource(R.string.share_via)
    val shareText: (String) -> Unit = { payload ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        context.startActivity(Intent.createChooser(intent, shareViaLabel))
    }

    LaunchedEffect(Unit) {
        viewModel.refreshProfileInsight()
    }

    BackHandler(enabled = !isTwoPane && activePage != ProfileSubPage.OVERVIEW) {
        activePage = ProfileSubPage.OVERVIEW
    }

    val palette = rememberExpressiveProfilePalette()
    val hazeState = remember { HazeState() }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val shownTitle = if (isTwoPane) stringResource(R.string.user_profile_title) else subPageTitle(activePage)
    val handleBack: () -> Unit = {
        if (!isTwoPane && activePage != ProfileSubPage.OVERVIEW) activePage = ProfileSubPage.OVERVIEW else onBack()
    }
    val openPage: (ProfileSubPage) -> Unit = { page ->
        if (isTwoPane) {
            if (page != ProfileSubPage.OVERVIEW) wideDetailPage = page
        } else {
            activePage = page
        }
    }

    val topBar: @Composable (com.furflix.app.ui.glass.backdrop.Backdrop?) -> Unit = { backdrop ->
        HazeTopAppBar(
            title = { Text(shownTitle, color = palette.textPrimary, fontWeight = FontWeight.SemiBold) },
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
                if (isTwoPane || activePage == ProfileSubPage.OVERVIEW) {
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
            containerColor = com.furflix.app.ui.theme.appScreenContainerColor(fallback = palette.canvas),
            topBar = { if (!glassEnabled) topBar(null) }
        ) { padding ->
            val hasCustomBackdrop = glassEnabled || com.furflix.app.ui.theme.LocalThemeWallpaperState.current.hasActiveWallpaper
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        when {
                            glassEnabled -> Modifier
                            hasCustomBackdrop -> Modifier.padding(padding)
                            else -> Modifier.padding(padding).background(palette.canvas)
                        }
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
                    if (isTwoPane) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                                    .padding(top = topPad, bottom = bottomPad),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ProfileOverviewBento(
                                    insight = data,
                                    personalizedEnabled = personalizedEnabled,
                                    palette = palette,
                                    selectedPage = wideDetailPage,
                                    onOpen = openPage,
                                    onNavigateToTag = onNavigateToTag,
                                    onNavigateToUser = onNavigateToUser,
                                    onShareText = shareText,
                                    onRequestClear = { showClearDialog = true }
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .fillMaxHeight()
                                    .padding(top = topPad, bottom = bottomPad)
                            ) {
                                Text(
                                    text = subPageTitle(wideDetailPage),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(bottom = 12.dp, start = 2.dp)
                                )
                                AnimatedContent(
                                    targetState = wideDetailPage,
                                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                                    label = "wideProfileDetail"
                                ) { page ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        ProfileSubPageContent(
                                            page = page,
                                            data = data,
                                            personalizedEnabled = personalizedEnabled,
                                            palette = palette,
                                            viewModel = viewModel,
                                            onNavigateToTag = onNavigateToTag,
                                            onNavigateToUser = onNavigateToUser,
                                            onNavigateToFilters = onNavigateToFilters,
                                            onNavigateToPost = onNavigateToPost,
                                            onShareText = shareText,
                                            onRequestClear = { showClearDialog = true }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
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
                                if (page == ProfileSubPage.OVERVIEW) {
                                    ProfileOverviewBento(
                                        insight = data,
                                        personalizedEnabled = personalizedEnabled,
                                        palette = palette,
                                        selectedPage = null,
                                        onOpen = openPage,
                                        onNavigateToTag = onNavigateToTag,
                                        onNavigateToUser = onNavigateToUser,
                                        onShareText = shareText,
                                        onRequestClear = { showClearDialog = true }
                                    )
                                } else {
                                    ProfileSubPageContent(
                                        page = page,
                                        data = data,
                                        personalizedEnabled = personalizedEnabled,
                                        palette = palette,
                                        viewModel = viewModel,
                                        onNavigateToTag = onNavigateToTag,
                                        onNavigateToUser = onNavigateToUser,
                                        onNavigateToFilters = onNavigateToFilters,
                                        onNavigateToPost = onNavigateToPost,
                                        onShareText = shareText,
                                        onRequestClear = { showClearDialog = true }
                                    )
                                }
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
private fun ProfileSubPageContent(
    page: ProfileSubPage,
    data: RecommendationProfileInsight,
    personalizedEnabled: Boolean,
    palette: ExpressiveProfilePalette,
    viewModel: MainViewModel,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onNavigateToFilters: () -> Unit,
    onNavigateToPost: ((String) -> Unit)?,
    onShareText: (String) -> Unit,
    onRequestClear: () -> Unit
) {
    when (page) {
        ProfileSubPage.OVERVIEW -> Unit
        ProfileSubPage.RESERVE -> ReserveDetailPage(insight = data, palette = palette)
        ProfileSubPage.BRIEF -> BriefDetailPage(
            insight = data,
            palette = palette,
            onNavigateToUser = onNavigateToUser,
            onNavigateToTag = onNavigateToTag,
            onShareText = onShareText
        )
        ProfileSubPage.HISTORY -> HistoryDetailPage(
            insight = data,
            palette = palette,
            onNavigateToPost = onNavigateToPost
        )
        ProfileSubPage.ENGINE -> EngineDetailPage(
            insight = data,
            personalizedEnabled = personalizedEnabled,
            palette = palette,
            onSelectExploration = viewModel::setRecommendationExploration,
            onRequestClear = onRequestClear
        )
        ProfileSubPage.SIGNALS -> SignalsDetailPage(insight = data, palette = palette)
        ProfileSubPage.BEHAVIOR -> BehaviorDetailPage(insight = data, palette = palette)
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
            onRestoreAllBounced = viewModel::restoreAllBounced,
            onUnsuppressTag = { viewModel.setRecommendationTagSuppressed(it, false) },
            onUnsuppressArtist = { viewModel.setRecommendationArtistSuppressed(it, false) },
            onNavigateToFilters = onNavigateToFilters
        )
    }
}

@Composable
private fun ProfileOverviewBento(
    insight: RecommendationProfileInsight,
    personalizedEnabled: Boolean,
    palette: ExpressiveProfilePalette,
    selectedPage: ProfileSubPage?,
    onOpen: (ProfileSubPage) -> Unit,
    onNavigateToTag: (String) -> Unit,
    onNavigateToUser: (String) -> Unit,
    onShareText: (String) -> Unit,
    onRequestClear: () -> Unit
) {
    var showLineChart by rememberSaveable { mutableStateOf(false) }
    var showArtists by rememberSaveable { mutableStateOf(true) }

    val reserve = insight.reserve
    val explorationShort = explorationLabel(insight.explorationLevel)
    val stateBg = when {
        reserve.isDraining -> palette.reserveDrain.copy(alpha = 0.16f)
        reserve.tier == ReserveTier.SAGE -> palette.cardError
        personalizedEnabled && !insight.isColdStart -> palette.pillAccentBg
        else -> palette.pillMutedBg
    }
    val stateFg = when {
        reserve.isDraining -> palette.reserveDrain
        reserve.tier == ReserveTier.SAGE -> palette.error
        personalizedEnabled && !insight.isColdStart -> palette.pillAccentFg
        else -> palette.pillMutedFg
    }

    // 1. Hero Card — Reserve Gauge & 24h segmented curve
    ExpressiveBentoCard(
        containerColor = palette.cardHero,
        corner = 28.dp,
        selected = selectedPage == ProfileSubPage.RESERVE,
        selectedBorderColor = palette.activeCardBorder,
        onClick = { onOpen(ProfileSubPage.RESERVE) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.user_profile_sub_reserve),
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
                    modifier = Modifier.clickable { onOpen(ProfileSubPage.ENGINE) },
                    leading = { Icon(Icons.Default.Explore, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(13.dp)) }
                )
                Spacer(Modifier.width(6.dp))
                ExpressiveStatusPill(
                    text = reserveStatusLabel(reserve),
                    containerColor = stateBg,
                    contentColor = stateFg,
                    leading = { Icon(Icons.Default.WaterDrop, contentDescription = null, tint = stateFg, modifier = Modifier.size(13.dp)) }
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
                    percent = reserve.percent,
                    trackColor = palette.barTrack,
                    progressColor = if (reserve.percent < 20) palette.reserveDrain else palette.accentStrong,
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
                    ReserveCapsuleOrLineChart(
                        levels = reserve.hourlyLevels,
                        drains = reserve.hourlyDrains,
                        showLine = showLineChart,
                        palette = palette
                    )
                }
            }
        }
    }

    // 2. Asymmetric middle bento row (left ETA + maturity cookie | right tall today session)
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.weight(0.47f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExpressiveBentoCard(
                containerColor = palette.cardMint,
                corner = 22.dp,
                selected = selectedPage == ProfileSubPage.ENGINE,
                selectedBorderColor = palette.activeCardBorder,
                onClick = { onOpen(ProfileSubPage.ENGINE) },
                watermarkAlignment = Alignment.CenterEnd,
                watermarkColor = palette.watermark,
                watermarkSize = 92.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = stringResource(R.string.user_profile_reserve_eta_title),
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatHoursToFull(reserve.hoursToFull),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            ExpressiveBentoCard(
                containerColor = palette.cardSoft,
                corner = 24.dp,
                selected = selectedPage == ProfileSubPage.SIGNALS,
                selectedBorderColor = palette.activeCardBorder,
                onClick = { onOpen(ProfileSubPage.SIGNALS) },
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
                        valueText = if (insight.positiveSignalCount > 0) "${insight.maturityPercent}" else "--",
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
                            text = "${reserve.currentMl} / ${reserve.capacityMl} mL",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.pillMutedFg,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${insight.storedSeedCount}/${insight.maxStoreCapacity}",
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

        ExpressiveBentoCard(
            containerColor = palette.cardNeutral,
            corner = 24.dp,
            selected = selectedPage == ProfileSubPage.BEHAVIOR,
            selectedBorderColor = palette.activeCardBorder,
            onClick = { onOpen(ProfileSubPage.BEHAVIOR) },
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
                    Text(
                        text = "+${insight.todayPositiveCount}",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accentStrong,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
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

    // 3. Equal dual sparkline metric cards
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

    // 4. Favorite artists & tags ranking card (real UserAvatar for artists)
    ExpressiveBentoCard(
        containerColor = palette.cardNeutral,
        corner = 24.dp,
        selected = selectedPage == ProfileSubPage.ARTISTS || selectedPage == ProfileSubPage.TAGS,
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
                    color = palette.accentStrong,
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
                                onClick = { onNavigateToTag(term.key) }
                            )
                        }
                    }
                }
            }
        }
    }

    // 5. Cheeky Daily Tip banner (mirrors Screenshot 2)
    DailyCheekyTipCard(insight = insight, palette = palette, onOpenBrief = { onOpen(ProfileSubPage.BRIEF) })

    // 6. Statistics section — 10-day history chart + 3-column summary ribbon (mirrors Screenshot 3)
    Text(
        text = stringResource(R.string.user_profile_section_stats),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.accentStrong,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
    ExpressiveBentoCard(
        containerColor = palette.cardNeutral,
        corner = 24.dp,
        selected = selectedPage == ProfileSubPage.HISTORY,
        selectedBorderColor = palette.activeCardBorder,
        onClick = { onOpen(ProfileSubPage.HISTORY) },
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

    // 7. Weekly brief banner card (mirrors Screenshot 3/4)
    val weekGradeText = briefGradeLabel(insight.weekBriefGrade)
    ExpressiveBentoCard(
        containerColor = palette.cardSoft,
        corner = 24.dp,
        selected = selectedPage == ProfileSubPage.BRIEF,
        selectedBorderColor = palette.activeCardBorder,
        onClick = { onOpen(ProfileSubPage.BRIEF) },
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

    // 8. Tools section — 2x2 quick tile grid (mirrors Screenshot 3)
    val (wStart, wEnd) = remember { RecommendationReportBuilder.presetDateRange(BriefRangePreset.WEEK, 0) }
    val wReport = remember(insight.allEvents, wStart, wEnd) {
        RecommendationReportBuilder.buildBriefReport(insight.allEvents, wStart, wEnd)
    }
    val wLabel = remember(wStart, wEnd) { formatDateRangeLabel(wStart, wEnd) }
    val noneText = stringResource(R.string.user_profile_none_yet)
    val topArtistDisp = wReport.topArtists.firstOrNull()?.displayName ?: noneText
    val topTagDisp = wReport.topTags.firstOrNull()?.let { "#${it.tag}" } ?: noneText
    val quickShareText = stringResource(
        R.string.user_profile_brief_share_text,
        wLabel,
        wReport.score,
        briefGradeLabel(wReport.grade),
        formatDurationCompact(wReport.totalDwellMs),
        wReport.favoritesCount + wReport.downloadsCount,
        wReport.viewsCount,
        reserve.percent,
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolQuickTile(
                title = stringResource(R.string.user_profile_tool_engine),
                subtitle = stringResource(R.string.user_profile_mode_headline, explorationShort),
                icon = Icons.Default.Tune,
                iconBg = palette.chartColors.getOrElse(4) { palette.accent }.copy(alpha = 0.25f),
                iconTint = palette.textPrimary,
                palette = palette,
                selected = selectedPage == ProfileSubPage.ENGINE,
                onClick = { onOpen(ProfileSubPage.ENGINE) },
                modifier = Modifier.weight(1f)
            )
            ToolQuickTile(
                title = stringResource(R.string.user_profile_tool_signals),
                subtitle = "${insight.signalCount} ${stringResource(R.string.user_profile_total_records)}",
                icon = Icons.Default.DonutLarge,
                iconBg = palette.chartColors.getOrElse(2) { palette.tertiary }.copy(alpha = 0.25f),
                iconTint = palette.textPrimary,
                palette = palette,
                selected = selectedPage == ProfileSubPage.SIGNALS,
                onClick = { onOpen(ProfileSubPage.SIGNALS) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolQuickTile(
                title = stringResource(R.string.user_profile_tool_negative),
                subtitle = "${insight.negativeTags.size + insight.suppressedTags.size}",
                icon = Icons.Default.Shield,
                iconBg = palette.chartColors.getOrElse(5) { palette.secondary }.copy(alpha = 0.25f),
                iconTint = palette.textPrimary,
                palette = palette,
                selected = selectedPage == ProfileSubPage.NEGATIVE,
                onClick = { onOpen(ProfileSubPage.NEGATIVE) },
                modifier = Modifier.weight(1f)
            )
            ToolQuickTile(
                title = stringResource(R.string.user_profile_tool_share),
                subtitle = "${insight.weekBriefScore}/100",
                icon = Icons.Default.Share,
                iconBg = palette.chartColors.getOrElse(1) { palette.reserveDrain }.copy(alpha = 0.25f),
                iconTint = palette.textPrimary,
                palette = palette,
                onClick = { onShareText(quickShareText) },
                modifier = Modifier.weight(1f)
            )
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
    val (title, body) = when {
        insight.isColdStart -> stringResource(R.string.user_profile_tip_cold_title) to stringResource(R.string.user_profile_tip_cold_body)
        insight.reserve.percent < 35 -> stringResource(R.string.user_profile_tip_low_title) to stringResource(
            R.string.user_profile_tip_low_body,
            insight.reserve.percent,
            formatDurationCompact(insight.todayDwellMs)
        )
        insight.peakHour in 0..4 || insight.peakHour == 23 -> stringResource(R.string.user_profile_tip_night_title) to stringResource(
            R.string.user_profile_tip_night_body,
            formatHourLabel(insight.peakHour)
        )
        insight.bounceRate > 0.30f && insight.bounceCount >= 3 -> stringResource(R.string.user_profile_tip_bounce_title) to stringResource(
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
            insight.reserve.percent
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
                    icon = if (insight.reserve.percent < 35) Icons.Default.WaterDrop else Icons.Default.TipsAndUpdates,
                    containerColor = palette.onCardBanner.copy(alpha = 0.14f),
                    iconTint = palette.onCardBanner,
                    size = 44.dp,
                    iconSize = 20.dp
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

@Composable
internal fun subPageTitle(page: ProfileSubPage): String = when (page) {
    ProfileSubPage.OVERVIEW -> stringResource(R.string.user_profile_title)
    ProfileSubPage.RESERVE -> stringResource(R.string.user_profile_sub_reserve)
    ProfileSubPage.BRIEF -> stringResource(R.string.user_profile_sub_brief)
    ProfileSubPage.HISTORY -> stringResource(R.string.user_profile_sub_history)
    ProfileSubPage.ENGINE -> stringResource(R.string.user_profile_sub_engine)
    ProfileSubPage.SIGNALS -> stringResource(R.string.user_profile_sub_signals)
    ProfileSubPage.BEHAVIOR -> stringResource(R.string.user_profile_sub_behavior)
    ProfileSubPage.TAGS -> stringResource(R.string.user_profile_sub_tags)
    ProfileSubPage.ARTISTS -> stringResource(R.string.user_profile_sub_artists)
    ProfileSubPage.NEGATIVE -> stringResource(R.string.user_profile_sub_negative)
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
