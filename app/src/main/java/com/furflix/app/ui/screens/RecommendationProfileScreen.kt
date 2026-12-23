package com.furflix.app.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.furflix.app.R
import com.furflix.app.data.model.ExplorationLevel
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.data.model.ReserveStatsMode
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.HazeTopAppBar
import com.furflix.app.ui.components.rememberExpressiveProfilePalette
import com.furflix.app.ui.glass.LiquidGlassScreenHost
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.conditionalHazeSource
import com.furflix.app.viewmodel.MainViewModel
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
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
    CUSTOM_TAGS,
    NEGATIVE
}

/**
 * Material 3 Expressive "User Profile" screen exposing the local recommendation engine,
 * multi-mode playful telemetry (Reserve / Discipline / Burst Pool), custom preference tags,
 * favorite artist/tag rankings, 10-day history, and customizable briefs. Adapts into a
 * master-detail two-pane layout on wide screens (`>= 840.dp`).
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
    var selectedHighlight by rememberSaveable { mutableStateOf(ProfileCardHighlight.BRIEF) }
    var tagsInitialMode by rememberSaveable { mutableIntStateOf(0) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showImportFavoritesDialog by remember { mutableStateOf(false) }
    val favoritesImportProgress by viewModel.favoritesImportProgress.collectAsState()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val shareViaLabel = stringResource(R.string.share_via)
    val shareText: (String) -> Unit = { payload ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        context.startActivity(Intent.createChooser(intent, shareViaLabel))
    }

    // Immediate refresh on enter + live periodic tick so time-dependent gauges stay real-time.
    LaunchedEffect(Unit) {
        viewModel.refreshProfileInsight()
        while (true) {
            delay(30_000L)
            viewModel.refreshProfileInsight()
        }
    }

    // Refresh immediately whenever returning from a submission, artist, tag, or filters screen.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshProfileInsight()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = !isTwoPane && activePage != ProfileSubPage.OVERVIEW) {
        activePage = ProfileSubPage.OVERVIEW
    }

    val palette = rememberExpressiveProfilePalette()
    val hazeState = remember { HazeState() }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val currentMode = insight?.reserveStatsMode ?: ReserveStatsMode.RESERVE
    val shownTitle = if (isTwoPane) {
        stringResource(R.string.user_profile_title)
    } else {
        subPageTitle(activePage, currentMode)
    }
    val handleBack: () -> Unit = {
        if (!isTwoPane && activePage != ProfileSubPage.OVERVIEW) activePage = ProfileSubPage.OVERVIEW else onBack()
    }
    val openPage: (ProfileSubPage, ProfileCardHighlight) -> Unit = { page, highlight ->
        selectedHighlight = highlight
        if (page == ProfileSubPage.TAGS) {
            tagsInitialMode = if (highlight == ProfileCardHighlight.SHORT_TERM_HEAT) 1 else 0
        }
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
                                    selectedHighlight = selectedHighlight,
                                    onOpen = openPage,
                                    onSelectReserveMode = viewModel::setReserveStatsMode,
                                    onNavigateToTag = onNavigateToTag,
                                    onNavigateToUser = onNavigateToUser,
                                    onShareText = shareText,
                                    onRequestImportFavorites = {
                                        viewModel.resetFavoritesImportState()
                                        showImportFavoritesDialog = true
                                    },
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
                                    text = subPageTitle(wideDetailPage, data.reserveStatsMode),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(bottom = 12.dp, start = 2.dp)
                                )
                                AnimatedContent(
                                    targetState = wideDetailPage,
                                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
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
                                            tagsInitialMode = tagsInitialMode,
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
                                val enter = fadeIn(tween(240)) + slideInHorizontally(tween(260)) { if (forward) it / 8 else -it / 8 }
                                val exit = fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { if (forward) -it / 8 else it / 8 }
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
                                        selectedHighlight = null,
                                        onOpen = openPage,
                                        onSelectReserveMode = viewModel::setReserveStatsMode,
                                        onNavigateToTag = onNavigateToTag,
                                        onNavigateToUser = onNavigateToUser,
                                        onShareText = shareText,
                                        onRequestImportFavorites = {
                                            viewModel.resetFavoritesImportState()
                                            showImportFavoritesDialog = true
                                        },
                                        onRequestClear = { showClearDialog = true }
                                    )
                                } else {
                                    ProfileSubPageContent(
                                        page = page,
                                        data = data,
                                        personalizedEnabled = personalizedEnabled,
                                        tagsInitialMode = tagsInitialMode,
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

    if (showImportFavoritesDialog) {
        ImportFavoritesProfileDialog(
            progress = favoritesImportProgress,
            palette = palette,
            onStart = { pages, enrich -> viewModel.startImportFavoritesToProfile(pages, enrich) },
            onCancel = { viewModel.cancelFavoritesImport() },
            onDismiss = {
                if (!favoritesImportProgress.isRunning) {
                    viewModel.resetFavoritesImportState()
                    showImportFavoritesDialog = false
                }
            }
        )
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
    tagsInitialMode: Int,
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
        ProfileSubPage.RESERVE -> ReserveDetailPage(
            insight = data,
            palette = palette,
            onSelectMode = viewModel::setReserveStatsMode
        )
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
            initialMode = tagsInitialMode,
            onNavigateToTag = onNavigateToTag,
            onSuppressTag = { viewModel.setRecommendationTagSuppressed(it, true) }
        )
        ProfileSubPage.ARTISTS -> ArtistsDetailPage(
            insight = data,
            palette = palette,
            onNavigateToUser = onNavigateToUser,
            onSuppressArtist = { viewModel.setRecommendationArtistSuppressed(it, true) }
        )
        ProfileSubPage.CUSTOM_TAGS -> CustomTagsDetailPage(
            insight = data,
            palette = palette,
            onUpsertTag = viewModel::upsertCustomPreferenceTag,
            onRemoveTag = viewModel::removeCustomPreferenceTag,
            onClearCustomTags = viewModel::clearCustomPreferenceTags,
            onSearchTagSuggestions = viewModel::searchLocalTagSuggestions,
            onNavigateToTag = onNavigateToTag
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
internal fun subPageTitle(page: ProfileSubPage, mode: ReserveStatsMode = ReserveStatsMode.RESERVE): String = when (page) {
    ProfileSubPage.OVERVIEW -> stringResource(R.string.user_profile_title)
    ProfileSubPage.RESERVE -> reserveModeTitle(mode)
    ProfileSubPage.BRIEF -> stringResource(R.string.user_profile_sub_brief)
    ProfileSubPage.HISTORY -> stringResource(R.string.user_profile_sub_history)
    ProfileSubPage.ENGINE -> stringResource(R.string.user_profile_sub_engine)
    ProfileSubPage.SIGNALS -> stringResource(R.string.user_profile_sub_signals)
    ProfileSubPage.BEHAVIOR -> stringResource(R.string.user_profile_sub_behavior)
    ProfileSubPage.TAGS -> stringResource(R.string.user_profile_sub_tags)
    ProfileSubPage.ARTISTS -> stringResource(R.string.user_profile_sub_artists)
    ProfileSubPage.CUSTOM_TAGS -> stringResource(R.string.user_profile_sub_custom_tags)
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

@Composable
private fun ImportFavoritesProfileDialog(
    progress: MainViewModel.FavoritesImportProgress,
    palette: ExpressiveProfilePalette,
    onStart: (maxPages: Int, enrichTags: Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPages by rememberSaveable { mutableIntStateOf(3) }
    var enrichTags by rememberSaveable { mutableStateOf(true) }

    com.furflix.app.ui.glass.LiquidGlassAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardHero,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = {
            Text(
                text = stringResource(R.string.user_profile_import_favs_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.user_profile_import_favs_desc),
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                    lineHeight = 19.sp
                )

                if (!progress.isRunning && !progress.completed) {
                    Text(
                        text = stringResource(R.string.user_profile_import_favs_pages_label),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1, 3, 5, 10).forEach { count ->
                            val selected = selectedPages == count
                            Surface(
                                onClick = { selectedPages = count },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) palette.accentStrong.copy(alpha = 0.18f) else palette.cardNeutral,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 0.75.dp,
                                    color = if (selected) palette.accentStrong else palette.gridLine
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (count == 1) {
                                        stringResource(R.string.user_profile_import_favs_page_single)
                                    } else {
                                        stringResource(R.string.user_profile_import_favs_page_option, count)
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) palette.accentStrong else palette.textPrimary,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { enrichTags = !enrichTags }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.user_profile_import_favs_enrich_tags),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = stringResource(R.string.user_profile_import_favs_enrich_tags_desc),
                                fontSize = 11.5.sp,
                                color = palette.textSecondary,
                                lineHeight = 16.sp
                            )
                        }
                        Switch(
                            checked = enrichTags,
                            onCheckedChange = { enrichTags = it }
                        )
                    }
                }

                if (progress.isRunning) {
                    val statusText = if (progress.detailsTotal > 0) {
                        stringResource(
                            R.string.user_profile_import_favs_enriching,
                            progress.detailsFetched,
                            progress.detailsTotal
                        )
                    } else {
                        stringResource(
                            R.string.user_profile_import_favs_scanning,
                            progress.pagesScanned.coerceAtLeast(1),
                            progress.maxPages,
                            progress.itemsFound
                        )
                    }
                    Text(
                        text = statusText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accentStrong
                    )
                    if (progress.detailsTotal > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (progress.detailsFetched.toFloat() / progress.detailsTotal.toFloat()).coerceIn(0f, 1f)
                            },
                            color = palette.accentStrong,
                            trackColor = palette.barTrack,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(
                            color = palette.accentStrong,
                            trackColor = palette.barTrack,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (progress.completed) {
                    Text(
                        text = stringResource(R.string.user_profile_import_favs_done, progress.importedCount),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accentStrong
                    )
                }

                progress.errorMessage?.let { err ->
                    Text(
                        text = err,
                        fontSize = 12.5.sp,
                        color = palette.error
                    )
                }
            }
        },
        confirmButton = {
            when {
                progress.isRunning -> {
                    TextButton(onClick = onCancel) {
                        Text(stringResource(R.string.action_cancel), color = palette.error, fontWeight = FontWeight.SemiBold)
                    }
                }
                progress.completed -> {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_confirm), color = palette.accentStrong, fontWeight = FontWeight.SemiBold)
                    }
                }
                else -> {
                    TextButton(onClick = { onStart(selectedPages, enrichTags) }) {
                        Text(
                            stringResource(R.string.user_profile_import_favs_start),
                            color = palette.accentStrong,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (!progress.isRunning && !progress.completed) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = palette.textSecondary)
                }
            }
        }
    )
}
