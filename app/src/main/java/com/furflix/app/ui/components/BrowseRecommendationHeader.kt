package com.furflix.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.furflix.app.data.model.BrowseFeedMode
import com.furflix.app.data.model.RecommendationFeedStatus
import com.furflix.app.data.model.RecommendationTypeFilter
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.theme.ChipBackground
import com.furflix.app.ui.theme.ChipBorder

/**
 * Inline header for the Browse tab when on-device personalized recommendations are enabled:
 * toggles between "For you", "Following", and "All", displays the local profile status,
 * exposes a multi-select content-type filter on the right of the local recommendation bar,
 * and hosts the cache-restored hint.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowseRecommendationHeader(
    mode: BrowseFeedMode,
    status: RecommendationFeedStatus,
    isLoading: Boolean,
    restoredFromCache: Boolean,
    onModeChange: (BrowseFeedMode) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    selectedTypes: Set<RecommendationTypeFilter> = emptySet(),
    onSelectedTypesChange: ((Set<RecommendationTypeFilter>) -> Unit)? = null
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val forYouLabel = stringResource(R.string.browse_mode_for_you)
    val followingLabel = stringResource(R.string.browse_mode_following)
    val latestAllLabel = stringResource(R.string.browse_mode_all)
    var showTypeFilterDialog by remember { mutableStateOf(false) }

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
            val activeTypeCount = if (selectedTypes.size == RecommendationTypeFilter.entries.size) 0 else selectedTypes.size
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
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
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
                Spacer(modifier = Modifier.width(6.dp))
                // 作品类型多选筛选按钮（替代原刷新按钮）
                val filterActive = activeTypeCount > 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (filterActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                        .clickable(enabled = !isLoading) {
                            if (onSelectedTypesChange != null) {
                                showTypeFilterDialog = true
                            } else {
                                onRefresh()
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.cd_filter_recommendation_types),
                        tint = if (isLoading) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else if (filterActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (filterActive) {
                            stringResource(R.string.browse_rec_type_filter_count, activeTypeCount)
                        } else {
                            stringResource(R.string.browse_rec_type_filter_all)
                        },
                        fontSize = 11.sp,
                        fontWeight = if (filterActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (filterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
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

    if (showTypeFilterDialog && onSelectedTypesChange != null) {
        var draft by remember(selectedTypes) { mutableStateOf(selectedTypes) }
        AlertDialog(
            onDismissRequest = { showTypeFilterDialog = false },
            title = { Text(stringResource(R.string.browse_rec_type_filter_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.browse_rec_type_filter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isAll = draft.isEmpty() || draft.size == RecommendationTypeFilter.entries.size
                        FilterChip(
                            selected = isAll,
                            onClick = { draft = emptySet() },
                            label = { Text(stringResource(R.string.browse_rec_type_filter_all)) },
                            leadingIcon = if (isAll) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        RecommendationTypeFilter.entries.forEach { type ->
                            val picked = type in draft && draft.size < RecommendationTypeFilter.entries.size
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    draft = if (type in draft) {
                                        draft - type
                                    } else {
                                        val next = draft + type
                                        if (next.size == RecommendationTypeFilter.entries.size) emptySet() else next
                                    }
                                },
                                label = { Text(recommendationTypeLabel(type)) },
                                leadingIcon = if (picked) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTypeFilterDialog = false
                        onSelectedTypesChange(draft)
                    }
                ) {
                    Text(stringResource(R.string.action_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTypeFilterDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun recommendationTypeLabel(type: RecommendationTypeFilter): String = when (type) {
    RecommendationTypeFilter.ART -> stringResource(R.string.filter_type_art)
    RecommendationTypeFilter.STORY -> stringResource(R.string.filter_type_story)
    RecommendationTypeFilter.POETRY -> stringResource(R.string.filter_type_poetry)
    RecommendationTypeFilter.MUSIC -> stringResource(R.string.filter_type_music)
    RecommendationTypeFilter.FLASH -> stringResource(R.string.filter_type_flash)
    RecommendationTypeFilter.PHOTO -> stringResource(R.string.filter_type_photo)
    RecommendationTypeFilter.VIDEO -> stringResource(R.string.filter_type_video)
}
