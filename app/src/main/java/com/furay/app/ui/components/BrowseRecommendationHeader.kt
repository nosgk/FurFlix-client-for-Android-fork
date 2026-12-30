package com.furay.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import com.furay.app.R
import com.furay.app.data.model.BrowseFeedMode
import com.furay.app.data.model.RecommendationDateRange
import com.furay.app.data.model.RecommendationDateRangePreset
import com.furay.app.data.model.RecommendationFeedStatus
import com.furay.app.data.model.RecommendationTypeFilter
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LiquidGlassAlertDialog
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.liquidGlassChip
import com.furay.app.ui.screens.BrowseQuickFiltersRow
import com.furay.app.ui.screens.InlineBrowseFilters
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.ChipBackground
import com.furay.app.ui.theme.ChipBorder
import com.furay.app.ui.theme.MutedText

/**
 * Inline header for the Browse tab when on-device personalized recommendations are enabled:
 * toggles between "For you", "Following", and "All", displays the local profile status,
 * exposes multi-select content-type and date-range filters on the local recommendation bar,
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
    onSelectedTypesChange: ((Set<RecommendationTypeFilter>) -> Unit)? = null,
    dateRange: RecommendationDateRange = RecommendationDateRange.ALL,
    onDateRangeChange: ((RecommendationDateRange) -> Unit)? = null,
    browseFilters: SearchFilters = SearchFilters(),
    nsfwEnabled: Boolean = true,
    currentBrowsePage: Int = 1,
    isBrowseFilterPanelOpen: Boolean = false,
    onToggleBrowseFilterPanel: (() -> Unit)? = null,
    onBrowseFiltersChange: ((SearchFilters) -> Unit)? = null,
    onResetBrowseFilters: (() -> Unit)? = null
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val forYouLabel = stringResource(R.string.browse_mode_for_you)
    val followingLabel = stringResource(R.string.browse_mode_following)
    val latestAllLabel = stringResource(R.string.browse_mode_all)
    var showTypeFilterDialog by remember { mutableStateOf(false) }
    var showDateFilterDialog by remember { mutableStateOf(false) }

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
            val typeFilterActive = activeTypeCount > 0
            val dateFilterActive = dateRange.isActive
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
                Spacer(modifier = Modifier.width(4.dp))

                // 作品类型多选筛选按钮
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (typeFilterActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                        .clickable(enabled = !isLoading) {
                            if (onSelectedTypesChange != null) {
                                showTypeFilterDialog = true
                            } else {
                                onRefresh()
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.cd_filter_recommendation_types),
                        tint = if (isLoading) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else if (typeFilterActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (typeFilterActive) {
                            stringResource(R.string.browse_rec_type_filter_count, activeTypeCount)
                        } else {
                            stringResource(R.string.browse_rec_type_filter_all)
                        },
                        fontSize = 11.sp,
                        fontWeight = if (typeFilterActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (typeFilterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                if (onDateRangeChange != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    // 日期范围筛选按钮（紧邻“类型筛选”旁）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (dateFilterActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                            .clickable(enabled = !isLoading) {
                                showDateFilterDialog = true
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = stringResource(R.string.cd_filter_recommendation_date),
                            tint = if (isLoading) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            } else if (dateFilterActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = recommendationDateRangeChipLabel(dateRange),
                            fontSize = 11.sp,
                            fontWeight = if (dateFilterActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (dateFilterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = mode == BrowseFeedMode.ALL && onBrowseFiltersChange != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BrowseQuickFiltersRow(
                    filters = browseFilters,
                    nsfwEnabled = nsfwEnabled,
                    isFilterPanelOpen = isBrowseFilterPanelOpen,
                    onFiltersChange = { updated -> onBrowseFiltersChange?.invoke(updated) },
                    onToggleFilterPanel = { onToggleBrowseFilterPanel?.invoke() },
                    onResetFilters = { onResetBrowseFilters?.invoke() }
                )
                AnimatedVisibility(
                    visible = isBrowseFilterPanelOpen,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    InlineBrowseFilters(
                        filters = browseFilters,
                        nsfwEnabled = nsfwEnabled,
                        currentPage = currentBrowsePage,
                        onApply = { applied ->
                            onBrowseFiltersChange?.invoke(applied)
                            if (isBrowseFilterPanelOpen) onToggleBrowseFilterPanel?.invoke()
                        },
                        onDismiss = {
                            if (isBrowseFilterPanelOpen) onToggleBrowseFilterPanel?.invoke()
                        }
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
        LiquidGlassAlertDialog(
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

    if (showDateFilterDialog && onDateRangeChange != null) {
        var draftPreset by remember(dateRange) { mutableStateOf(dateRange.preset) }
        var draftFrom by remember(dateRange) { mutableStateOf(dateRange.customFrom) }
        var draftTo by remember(dateRange) { mutableStateOf(dateRange.customTo) }

        val canApply = draftPreset != RecommendationDateRangePreset.CUSTOM ||
            draftFrom.isNotBlank() || draftTo.isNotBlank()

        LiquidGlassAlertDialog(
            onDismissRequest = { showDateFilterDialog = false },
            title = { Text(stringResource(R.string.browse_rec_date_filter_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.browse_rec_date_filter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RecommendationDateRangePreset.entries.forEach { preset ->
                            val selected = draftPreset == preset
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    draftPreset = preset
                                    if (preset == RecommendationDateRangePreset.CUSTOM &&
                                        draftFrom.isBlank() && draftTo.isBlank()
                                    ) {
                                        val today = java.time.LocalDate.now()
                                        draftFrom = today.minusDays(30).toString()
                                        draftTo = today.toString()
                                    }
                                },
                                label = { Text(recommendationDatePresetLabel(preset)) },
                                leadingIcon = if (selected) {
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

                    AnimatedVisibility(visible = draftPreset == RecommendationDateRangePreset.CUSTOM) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RecommendationDateField(
                                label = stringResource(R.string.filter_time_from),
                                value = draftFrom,
                                onPick = { draftFrom = it },
                                modifier = Modifier.weight(1f)
                            )
                            RecommendationDateField(
                                label = stringResource(R.string.filter_time_to),
                                value = draftTo,
                                onPick = { draftTo = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canApply,
                    onClick = {
                        showDateFilterDialog = false
                        onDateRangeChange(
                            RecommendationDateRange(
                                preset = draftPreset,
                                customFrom = draftFrom,
                                customTo = draftTo
                            ).normalized()
                        )
                    }
                ) {
                    Text(stringResource(R.string.action_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDateFilterDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecommendationDateField(
    label: String,
    value: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPicker by remember { mutableStateOf(false) }
    if (showPicker) {
        val initialMillis = remember(value) {
            runCatching {
                java.time.LocalDate.parse(value)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onPick(
                            java.time.Instant.ofEpochMilli(millis)
                                .atZone(java.time.ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                        )
                    }
                    showPicker = false
                }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
    Box(modifier = modifier) {
        OutlinedTextField(
            value = value.ifBlank { stringResource(R.string.browse_rec_date_pick_hint) },
            onValueChange = {},
            readOnly = true,
            enabled = false,
            singleLine = true,
            label = { Text(label) },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                color = if (value.isBlank()) MutedText else MaterialTheme.colorScheme.onSurface
            ),
            trailingIcon = {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            colors = OutlinedTextFieldDefaults.colors(
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = if (value.isEmpty()) BorderDark else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                disabledLabelColor = MutedText,
                disabledTrailingIconColor = MutedText
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(4.dp))
                .clickable { showPicker = true }
        )
    }
}

@Composable
private fun recommendationDatePresetLabel(preset: RecommendationDateRangePreset): String = when (preset) {
    RecommendationDateRangePreset.ALL -> stringResource(R.string.browse_rec_date_all)
    RecommendationDateRangePreset.DAYS_3 -> stringResource(R.string.browse_rec_date_3d)
    RecommendationDateRangePreset.DAYS_15 -> stringResource(R.string.browse_rec_date_15d)
    RecommendationDateRangePreset.DAYS_31 -> stringResource(R.string.browse_rec_date_31d)
    RecommendationDateRangePreset.YEAR_1 -> stringResource(R.string.browse_rec_date_1y)
    RecommendationDateRangePreset.CUSTOM -> stringResource(R.string.browse_rec_date_custom)
}

@Composable
private fun recommendationDateRangeChipLabel(dateRange: RecommendationDateRange): String {
    val clean = dateRange.normalized()
    return when (clean.preset) {
        RecommendationDateRangePreset.ALL -> stringResource(R.string.browse_rec_date_filter_label)
        RecommendationDateRangePreset.DAYS_3 -> stringResource(R.string.browse_rec_date_3d)
        RecommendationDateRangePreset.DAYS_15 -> stringResource(R.string.browse_rec_date_15d)
        RecommendationDateRangePreset.DAYS_31 -> stringResource(R.string.browse_rec_date_31d)
        RecommendationDateRangePreset.YEAR_1 -> stringResource(R.string.browse_rec_date_1y)
        RecommendationDateRangePreset.CUSTOM -> {
            val f = clean.customFrom.takeLast(5)
            val t = clean.customTo.takeLast(5)
            when {
                f.isNotEmpty() && t.isNotEmpty() -> "$f~$t"
                f.isNotEmpty() -> "$f+"
                t.isNotEmpty() -> "~$t"
                else -> stringResource(R.string.browse_rec_date_custom)
            }
        }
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
