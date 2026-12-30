package com.furay.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furay.app.R
import com.furay.app.data.FA_ART_TYPES
import com.furay.app.data.FA_ART_TYPE_GROUPS
import com.furay.app.data.FA_CATEGORIES
import com.furay.app.data.FA_CATEGORY_GROUPS
import com.furay.app.data.FA_SPECIES_FULL_MAP
import com.furay.app.data.SEARCH_PAGE_SIZE
import com.furay.app.data.model.BrowseFeedMode
import com.furay.app.data.model.BrowseFilterEngine
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.liquidGlassChip
import com.furay.app.ui.glass.liquidPressFeedback
import com.furay.app.ui.glass.performGlassClick
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.DarkSurfaceVariant
import com.furay.app.ui.theme.MutedText
import com.furay.app.ui.theme.SubtleGray

/**
 * 浏览页三栏目（「猜你喜欢」/「关注」/「最新发布」）共用的快捷筛选行 + 生效筛选摘要条：
 * - 自适应屏幕宽度：窄屏紧凑排布不挤文字，平板/横屏平铺更多高频筛选项，排版均衡舒展；
 * - 「猜你喜欢」与「最新发布」快捷提供分类 / 类型 / 物种（+ 宽屏排序/时间）；
 * - 「关注」快捷提供 100% 即时生效的分级 / 内容类型 / 时间 / 排序，零无效占位；
 * - 高级筛选开关为集成胶囊按钮（带内联计数，永不溢出裁切）；
 * - 任一筛选生效时自动展开可一键移除的摘要芯片条与「清除全部」。
 */
@Composable
fun BrowseQuickFiltersRow(
    mode: BrowseFeedMode,
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    isFilterPanelOpen: Boolean,
    onFiltersChange: (SearchFilters) -> Unit,
    onToggleFilterPanel: () -> Unit,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val norm = filters.toBrowseFilters(nsfwEnabled)
    val activeCount = norm.browseFilterCount(nsfwEnabled, mode)
    val isFollowing = mode == BrowseFeedMode.FOLLOWING
    val categoryGroups = remember { groupedOptions(FA_CATEGORIES, FA_CATEGORY_GROUPS) }
    val artTypeGroups = remember { groupedOptions(FA_ART_TYPES, FA_ART_TYPE_GROUPS) }

    var showSpeciesDialog by remember { mutableStateOf(false) }
    if (showSpeciesDialog) {
        SearchableSpeciesPickerDialog(
            selectedSpeciesId = norm.species,
            onSelect = { id ->
                showSpeciesDialog = false
                onFiltersChange(norm.copy(species = id))
            },
            onDismiss = { showSpeciesDialog = false }
        )
    }

    val categoryPlaceholder = stringResource(R.string.filter_category)
    val artTypePlaceholder = stringResource(R.string.filter_arttype)
    val speciesPlaceholder = stringResource(R.string.filter_species)
    val categoryLabel = if (norm.category == 0) categoryPlaceholder
    else FA_CATEGORIES.firstOrNull { it.first == norm.category }?.second ?: categoryPlaceholder
    val artTypeLabel = if (norm.artType == 0) artTypePlaceholder
    else FA_ART_TYPES.firstOrNull { it.first == norm.artType }?.second ?: artTypePlaceholder
    val speciesLabel = if (norm.species == 0) speciesPlaceholder
    else FA_SPECIES_FULL_MAP[norm.species] ?: speciesPlaceholder

    val sortOptions = buildList {
        add("date_desc" to stringResource(R.string.filter_sort_recent))
        add("date_asc" to stringResource(R.string.filter_sort_oldest))
        if (!isFollowing) add("relevancy" to stringResource(R.string.filter_sort_relevancy))
        add("popularity" to stringResource(R.string.filter_sort_popular))
    }
    val currentSortPreset = when {
        norm.orderBy == "relevancy" && !isFollowing -> "relevancy"
        norm.orderBy == "popularity" -> "popularity"
        norm.orderDirection == "asc" -> "date_asc"
        else -> "date_desc"
    }
    val sortLabel = sortOptions.firstOrNull { it.first == currentSortPreset }?.second
        ?: stringResource(R.string.filter_sort_recent)
    val sortIsDefault = norm.orderBy == "date" && norm.orderDirection == "desc"

    val timeOptions = timeRangeOptionPairs()
    val timeIsDefault = norm.range == "all"
    val timeLabel = if (timeIsDefault) stringResource(R.string.browse_rec_date_filter_label) else timeRangeLabel(norm)

    val ratingCustomized = !norm.ratingGeneral ||
        norm.ratingMature != nsfwEnabled ||
        norm.ratingAdult != nsfwEnabled
    val ratingSummaryLabel = buildRatingSummaryLabel(norm, nsfwEnabled)
    val contentTypeSummaryLabel = buildContentTypeSummaryLabel(norm)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 540.dp
            val isUltraCompact = maxWidth < 360.dp

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isFollowing) {
                    if (isWide) {
                        QuickRatingDropdownChip(
                            label = if (ratingCustomized) ratingSummaryLabel else stringResource(R.string.filter_rating),
                            isDefault = !ratingCustomized,
                            filters = norm,
                            nsfwEnabled = nsfwEnabled,
                            onSelect = onFiltersChange,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    QuickContentTypeDropdownChip(
                        label = contentTypeSummaryLabel,
                        isDefault = norm.allContentTypesSelected,
                        filters = norm,
                        onSelect = onFiltersChange,
                        modifier = Modifier.weight(1f)
                    )
                    QuickGroupedDropdownChip(
                        label = timeLabel,
                        selectedValue = norm.normalizedRange,
                        isDefault = timeIsDefault,
                        groups = listOf("" to timeOptions.filterNot { it.first == "manual" }),
                        onSelect = { selected ->
                            onFiltersChange(norm.copy(range = selected, rangeFrom = "", rangeTo = ""))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    QuickGroupedDropdownChip(
                        label = sortLabel,
                        selectedValue = currentSortPreset,
                        isDefault = sortIsDefault,
                        groups = listOf("" to sortOptions),
                        onSelect = { preset -> onFiltersChange(applySortPreset(norm, preset)) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    QuickGroupedDropdownChip(
                        label = categoryLabel,
                        selectedValue = norm.category.toString(),
                        isDefault = norm.category == 0,
                        groups = categoryGroups,
                        onSelect = { idStr -> onFiltersChange(norm.copy(category = idStr.toIntOrNull() ?: 0)) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickGroupedDropdownChip(
                        label = artTypeLabel,
                        selectedValue = norm.artType.toString(),
                        isDefault = norm.artType == 0,
                        groups = artTypeGroups,
                        onSelect = { idStr -> onFiltersChange(norm.copy(artType = idStr.toIntOrNull() ?: 0)) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickPickerTriggerChip(
                        label = speciesLabel,
                        isDefault = norm.species == 0,
                        onClick = { showSpeciesDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                    if (isWide) {
                        QuickGroupedDropdownChip(
                            label = sortLabel,
                            selectedValue = currentSortPreset,
                            isDefault = sortIsDefault,
                            groups = listOf("" to sortOptions),
                            onSelect = { preset -> onFiltersChange(applySortPreset(norm, preset)) },
                            modifier = Modifier.weight(0.95f)
                        )
                        QuickGroupedDropdownChip(
                            label = timeLabel,
                            selectedValue = norm.normalizedRange,
                            isDefault = timeIsDefault,
                            groups = listOf("" to timeOptions.filterNot { it.first == "manual" }),
                            onSelect = { selected ->
                                onFiltersChange(norm.copy(range = selected, rangeFrom = "", rangeTo = ""))
                            },
                            modifier = Modifier.weight(0.95f)
                        )
                    }
                }

                BrowseFilterToggleButton(
                    activeCount = activeCount,
                    isOpen = isFilterPanelOpen,
                    compact = isUltraCompact,
                    onClick = onToggleFilterPanel
                )
            }
        }

        if (activeCount > 0) {
            ActiveBrowseFilterSummaryBar(
                mode = mode,
                filters = norm,
                nsfwEnabled = nsfwEnabled,
                onFiltersChange = onFiltersChange,
                onResetAll = onResetFilters
            )
        }
    }
}

@Composable
private fun ActiveBrowseFilterSummaryBar(
    mode: BrowseFeedMode,
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    onFiltersChange: (SearchFilters) -> Unit,
    onResetAll: () -> Unit
) {
    val isFollowing = mode == BrowseFeedMode.FOLLOWING
    val ratingCustomized = !filters.ratingGeneral ||
        filters.ratingMature != nsfwEnabled ||
        filters.ratingAdult != nsfwEnabled

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isFollowing && filters.category != 0) {
            FA_CATEGORIES.firstOrNull { it.first == filters.category }?.second?.let { name ->
                ActiveBrowseTagChip(label = name) { onFiltersChange(filters.copy(category = 0)) }
            }
        }
        if (!isFollowing && filters.artType != 0) {
            FA_ART_TYPES.firstOrNull { it.first == filters.artType }?.second?.let { name ->
                ActiveBrowseTagChip(label = name) { onFiltersChange(filters.copy(artType = 0)) }
            }
        }
        if (!isFollowing && filters.species != 0) {
            FA_SPECIES_FULL_MAP[filters.species]?.let { name ->
                ActiveBrowseTagChip(label = name) { onFiltersChange(filters.copy(species = 0)) }
            }
        }
        if (!isFollowing) {
            filters.genders.forEach { gender ->
                ActiveBrowseTagChip(label = genderLabel(gender)) {
                    onFiltersChange(filters.copy(genders = filters.genders - gender))
                }
            }
        }
        if (!filters.allContentTypesSelected) {
            listOf(
                Triple(BrowseFilterEngine.CONTENT_TYPE_ART, R.string.filter_type_art, filters.typeArt),
                Triple(BrowseFilterEngine.CONTENT_TYPE_FLASH, R.string.filter_type_flash, filters.typeFlash),
                Triple(BrowseFilterEngine.CONTENT_TYPE_PHOTO, R.string.filter_type_photo, filters.typePhoto),
                Triple(BrowseFilterEngine.CONTENT_TYPE_MUSIC, R.string.filter_type_music, filters.typeMusic),
                Triple(BrowseFilterEngine.CONTENT_TYPE_STORY, R.string.filter_type_story, filters.typeStory),
                Triple(BrowseFilterEngine.CONTENT_TYPE_POETRY, R.string.filter_type_poetry, filters.typePoetry),
                Triple(BrowseFilterEngine.CONTENT_TYPE_VIDEO, R.string.filter_type_video, filters.typeVideo)
            ).filter { it.third }.forEach { (key, labelRes, _) ->
                ActiveBrowseTagChip(label = stringResource(labelRes)) {
                    onFiltersChange(BrowseFilterEngine.toggleContentTypeErgonomic(filters, key))
                }
            }
        }
        if (filters.range != "all") {
            ActiveBrowseTagChip(label = timeRangeLabel(filters)) {
                onFiltersChange(filters.copy(range = "all", rangeFrom = "", rangeTo = ""))
            }
        }
        if (filters.orderBy != "date" || filters.orderDirection != "desc") {
            ActiveBrowseTagChip(label = sortSummaryLabel(filters)) {
                onFiltersChange(filters.copy(orderBy = "date", orderDirection = "desc"))
            }
        }
        if (ratingCustomized) {
            ActiveBrowseTagChip(label = buildRatingSummaryLabel(filters, nsfwEnabled)) {
                onFiltersChange(
                    filters.copy(
                        ratingGeneral = true,
                        ratingMature = nsfwEnabled,
                        ratingAdult = nsfwEnabled
                    )
                )
            }
        }
        if (filters.perpage != SEARCH_PAGE_SIZE) {
            ActiveBrowseTagChip(label = stringResource(R.string.browse_filter_perpage_chip, filters.perpage)) {
                onFiltersChange(filters.copy(perpage = SEARCH_PAGE_SIZE))
            }
        }
        TextButton(
            onClick = onResetAll,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(26.dp)
        ) {
            Text(
                text = stringResource(R.string.search_clear_all),
                style = MaterialTheme.typography.labelSmall,
                color = SubtleGray
            )
        }
    }
}

private fun applySortPreset(filters: SearchFilters, preset: String): SearchFilters = when (preset) {
    "date_asc" -> filters.copy(orderBy = "date", orderDirection = "asc")
    "relevancy" -> filters.copy(orderBy = "relevancy", orderDirection = "desc")
    "popularity" -> filters.copy(orderBy = "popularity", orderDirection = "desc")
    else -> filters.copy(orderBy = "date", orderDirection = "desc")
}

@Composable
private fun buildRatingSummaryLabel(filters: SearchFilters, nsfwEnabled: Boolean): String {
    val active = buildList {
        if (filters.ratingGeneral) add(stringResource(R.string.filter_general))
        if (nsfwEnabled && filters.ratingMature) add(stringResource(R.string.filter_mature))
        if (nsfwEnabled && filters.ratingAdult) add(stringResource(R.string.filter_adult))
    }
    return if (active.isEmpty()) stringResource(R.string.filter_rating) else active.joinToString("·")
}

@Composable
private fun buildContentTypeSummaryLabel(filters: SearchFilters): String {
    if (filters.allContentTypesSelected) return stringResource(R.string.filter_content_type)
    val picked = buildList {
        if (filters.typeArt) add(stringResource(R.string.filter_type_art))
        if (filters.typeFlash) add(stringResource(R.string.filter_type_flash))
        if (filters.typePhoto) add(stringResource(R.string.filter_type_photo))
        if (filters.typeMusic) add(stringResource(R.string.filter_type_music))
        if (filters.typeStory) add(stringResource(R.string.filter_type_story))
        if (filters.typePoetry) add(stringResource(R.string.filter_type_poetry))
        if (filters.typeVideo) add(stringResource(R.string.filter_type_video))
    }
    return when {
        picked.isEmpty() -> stringResource(R.string.filter_content_type)
        picked.size == 1 -> picked.first()
        else -> stringResource(R.string.browse_rec_type_filter_count, picked.size)
    }
}

@Composable
private fun QuickRatingDropdownChip(
    label: String,
    isDefault: Boolean,
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    onSelect: (SearchFilters) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = buildList {
        add("default" to stringResource(R.string.browse_filter_all_option))
        add("general" to stringResource(R.string.filter_general))
        if (nsfwEnabled) {
            add("mature" to stringResource(R.string.filter_mature))
            add("adult" to stringResource(R.string.filter_adult))
            add("sfw_plus_m" to "${stringResource(R.string.filter_general)} + ${stringResource(R.string.filter_mature)}")
            add("nsfw_only" to "${stringResource(R.string.filter_mature)} + ${stringResource(R.string.filter_adult)}")
        }
    }
    val selectedKey = when {
        !isDefault && filters.ratingGeneral && !filters.ratingMature && !filters.ratingAdult -> "general"
        !isDefault && !filters.ratingGeneral && filters.ratingMature && !filters.ratingAdult -> "mature"
        !isDefault && !filters.ratingGeneral && !filters.ratingMature && filters.ratingAdult -> "adult"
        !isDefault && filters.ratingGeneral && filters.ratingMature && !filters.ratingAdult -> "sfw_plus_m"
        !isDefault && !filters.ratingGeneral && filters.ratingMature && filters.ratingAdult -> "nsfw_only"
        else -> "default"
    }
    QuickGroupedDropdownChip(
        label = label,
        selectedValue = selectedKey,
        isDefault = isDefault,
        groups = listOf("" to options),
        onSelect = { key ->
            val updated = when (key) {
                "general" -> filters.copy(ratingGeneral = true, ratingMature = false, ratingAdult = false)
                "mature" -> filters.copy(ratingGeneral = false, ratingMature = true, ratingAdult = false)
                "adult" -> filters.copy(ratingGeneral = false, ratingMature = false, ratingAdult = true)
                "sfw_plus_m" -> filters.copy(ratingGeneral = true, ratingMature = true, ratingAdult = false)
                "nsfw_only" -> filters.copy(ratingGeneral = false, ratingMature = true, ratingAdult = true)
                else -> filters.copy(ratingGeneral = true, ratingMature = nsfwEnabled, ratingAdult = nsfwEnabled)
            }
            onSelect(updated)
        },
        modifier = modifier
    )
}

@Composable
private fun QuickContentTypeDropdownChip(
    label: String,
    isDefault: Boolean,
    filters: SearchFilters,
    onSelect: (SearchFilters) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        BrowseFilterEngine.CONTENT_TYPE_ALL to stringResource(R.string.browse_rec_type_filter_all),
        BrowseFilterEngine.CONTENT_TYPE_ART to stringResource(R.string.filter_type_art),
        BrowseFilterEngine.CONTENT_TYPE_STORY to stringResource(R.string.filter_type_story),
        BrowseFilterEngine.CONTENT_TYPE_MUSIC to stringResource(R.string.filter_type_music),
        BrowseFilterEngine.CONTENT_TYPE_FLASH to stringResource(R.string.filter_type_flash),
        BrowseFilterEngine.CONTENT_TYPE_VIDEO to stringResource(R.string.filter_type_video),
        BrowseFilterEngine.CONTENT_TYPE_POETRY to stringResource(R.string.filter_type_poetry),
        BrowseFilterEngine.CONTENT_TYPE_PHOTO to stringResource(R.string.filter_type_photo)
    )
    val selectedKey = when {
        filters.allContentTypesSelected -> BrowseFilterEngine.CONTENT_TYPE_ALL
        filters.typeArt && !filters.typeFlash && !filters.typePhoto && !filters.typeMusic && !filters.typeStory && !filters.typePoetry && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_ART
        filters.typeStory && !filters.typeArt && !filters.typeFlash && !filters.typePhoto && !filters.typeMusic && !filters.typePoetry && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_STORY
        filters.typeMusic && !filters.typeArt && !filters.typeFlash && !filters.typePhoto && !filters.typeStory && !filters.typePoetry && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_MUSIC
        filters.typeFlash && !filters.typeArt && !filters.typePhoto && !filters.typeMusic && !filters.typeStory && !filters.typePoetry && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_FLASH
        filters.typeVideo && !filters.typeArt && !filters.typeFlash && !filters.typePhoto && !filters.typeMusic && !filters.typeStory && !filters.typePoetry -> BrowseFilterEngine.CONTENT_TYPE_VIDEO
        filters.typePoetry && !filters.typeArt && !filters.typeFlash && !filters.typePhoto && !filters.typeMusic && !filters.typeStory && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_POETRY
        filters.typePhoto && !filters.typeArt && !filters.typeFlash && !filters.typeMusic && !filters.typeStory && !filters.typePoetry && !filters.typeVideo -> BrowseFilterEngine.CONTENT_TYPE_PHOTO
        else -> ""
    }
    QuickGroupedDropdownChip(
        label = label,
        selectedValue = selectedKey,
        isDefault = isDefault,
        groups = listOf("" to options),
        onSelect = { key ->
            val next = if (key == BrowseFilterEngine.CONTENT_TYPE_ALL) {
                BrowseFilterEngine.toggleContentTypeErgonomic(filters, key)
            } else {
                BrowseFilterEngine.toggleContentTypeErgonomic(
                    filters.copy(
                        typeArt = true,
                        typeFlash = true,
                        typePhoto = true,
                        typeMusic = true,
                        typeStory = true,
                        typePoetry = true,
                        typeVideo = true
                    ),
                    key
                )
            }
            onSelect(next)
        },
        modifier = modifier
    )
}

@Composable
private fun QuickGroupedDropdownChip(
    label: String,
    selectedValue: String,
    isDefault: Boolean,
    groups: List<Pair<String, List<Pair<String, String>>>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled

    Box(modifier = modifier) {
        QuickPickerTriggerChip(
            label = label,
            isDefault = isDefault,
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(if (glassEnabled) 14.dp else 8.dp),
            containerColor = if (glassEnabled) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (glassEnabled) Color.White.copy(alpha = 0.16f) else BorderDark),
            modifier = Modifier.heightIn(max = 420.dp).widthIn(min = 180.dp, max = 300.dp)
        ) {
            groups.forEach { (groupName, options) ->
                if (groupName.isNotEmpty()) {
                    Text(
                        text = groupName,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = SubtleGray,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp)
                    )
                }
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = text,
                                color = if (value == selectedValue) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = {
                            onSelect(value)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickPickerTriggerChip(
    label: String,
    isDefault: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    if (glassEnabled) {
        Box(
            modifier = modifier
                .height(34.dp)
                .liquidPressFeedback(interactionSource, pressedScale = 0.96f)
                .liquidGlassChip(selected = !isDefault, shape = CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        performGlassClick(view)
                        onClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isDefault) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (isDefault) Color.White.copy(alpha = 0.80f) else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = if (isDefault) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    } else {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            color = DarkSurfaceVariant,
            border = BorderStroke(
                1.dp,
                if (isDefault) BorderDark else MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
            ),
            modifier = modifier.height(34.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isDefault) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/** 集成胶囊式高级筛选开关按钮（内联计数徽标，绝不溢出边界裁切）。 */
@Composable
private fun BrowseFilterToggleButton(
    activeCount: Int,
    isOpen: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val highlighted = activeCount > 0 || isOpen
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val tint = if (highlighted) MaterialTheme.colorScheme.primary
    else if (glassEnabled) Color.White.copy(alpha = 0.82f)
    else MutedText

    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 9.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.Tune,
                contentDescription = stringResource(R.string.cd_browse_filters),
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            if (!compact) {
                Text(
                    text = stringResource(if (isOpen) R.string.browse_filter_collapse else R.string.search_filters),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                    color = tint,
                    maxLines = 1
                )
            }
            if (activeCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = activeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 0.dp)
                    )
                }
            }
        }
    }

    if (glassEnabled) {
        Box(
            modifier = Modifier
                .height(34.dp)
                .liquidPressFeedback(interactionSource, pressedScale = 0.94f)
                .liquidGlassChip(selected = highlighted, shape = CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        performGlassClick(view)
                        onClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    } else {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else DarkSurfaceVariant,
            border = BorderStroke(
                1.dp,
                if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else BorderDark
            ),
            modifier = Modifier.height(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

@Composable
private fun ActiveBrowseTagChip(
    label: String,
    onRemove: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassChip(selected = true, shape = shape)
                } else {
                    Modifier
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                }
            )
            .clickable(onClick = onRemove)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.cd_remove),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}
