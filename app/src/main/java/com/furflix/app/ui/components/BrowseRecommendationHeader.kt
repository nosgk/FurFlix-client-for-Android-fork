package com.furflix.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furflix.app.R
import com.furflix.app.data.model.BrowseFeedMode
import com.furflix.app.data.model.RecommendationFeedStatus
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.theme.ChipBackground
import com.furflix.app.ui.theme.ChipBorder

/**
 * Inline header for the Browse tab when on-device personalized recommendations are enabled:
 * toggles between "For you" and standard "All" browsing, displays the local profile status,
 * exposes a one-tap refresh action, and hosts the cache-restored hint so it never overlaps
 * the segmented control.
 */
@Composable
fun BrowseRecommendationHeader(
    mode: BrowseFeedMode,
    status: RecommendationFeedStatus,
    isLoading: Boolean,
    restoredFromCache: Boolean,
    onModeChange: (BrowseFeedMode) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val forYouLabel = stringResource(R.string.browse_mode_for_you)
    val followingLabel = stringResource(R.string.browse_mode_following)
    val latestAllLabel = stringResource(R.string.browse_mode_all)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CustomTabRow(
            tabs = listOf(forYouLabel, followingLabel, latestAllLabel),
            selectedTab = when (mode) {
                BrowseFeedMode.FOR_YOU -> 0
                BrowseFeedMode.FOLLOWING -> 1
                BrowseFeedMode.ALL -> 2
            },
            onTabSelected = { index ->
                onModeChange(
                    when (index) {
                        0 -> BrowseFeedMode.FOR_YOU
                        1 -> BrowseFeedMode.FOLLOWING
                        else -> BrowseFeedMode.ALL
                    }
                )
            }
        )

        AnimatedVisibility(
            visible = mode == BrowseFeedMode.FOR_YOU,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            val statusText = when {
                status.isActive && status.isColdStart -> stringResource(
                    R.string.browse_rec_cold_start,
                    status.signalCount,
                    status.coldStartThreshold
                )
                status.usingFallbackBrowse -> stringResource(R.string.browse_rec_fallback_browse)
                status.topTags.isNotEmpty() -> stringResource(
                    R.string.browse_rec_active_tags,
                    status.topTags.joinToString(" · ")
                )
                else -> stringResource(R.string.browse_rec_active_local)
            }
            val pillShape = RoundedCornerShape(12.dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip(
                                selected = status.isActive && !status.isColdStart && !status.usingFallbackBrowse,
                                shape = pillShape
                            )
                        } else {
                            Modifier
                                .clip(pillShape)
                                .background(ChipBackground)
                                .border(1.dp, ChipBorder, pillShape)
                        }
                    )
                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_recommendations),
                        tint = if (isLoading) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = restoredFromCache,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip()
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.list_restored_from_cache),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
