package com.furay.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furay.app.R
import com.furay.app.data.FA_ART_TYPES
import com.furay.app.data.FA_ART_TYPE_GROUPS
import com.furay.app.data.FA_CATEGORIES
import com.furay.app.data.FA_CATEGORY_GROUPS
import com.furay.app.data.FA_GENDER_OPTIONS
import com.furay.app.data.model.BrowseFilterEngine
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.DarkSurfaceVariant
import com.furay.app.ui.theme.MutedText
import com.furay.app.ui.theme.Rating_Adult
import com.furay.app.ui.theme.Rating_General
import com.furay.app.ui.theme.Rating_Mature
import com.furay.app.ui.theme.SubtleGray

/**
 * Search 与 Browse（猜你喜欢 / 关注 / 最新发布）共用的精细化筛选分区组件库：
 * - 所有组件均零 `.weight()` 嵌套在无界高度父容器中，杜绝 LazyGrid header 折叠空白；
 * - 统一视觉规范：字距拉开的分区标题、柔和内嵌卡片容器、44dp 触控下限、液态玻璃与普通暗/亮色双适配；
 * - 内容类型支持一步聚焦单选与多选叠加，自定义日期范围自动预填并自动纠正起止顺序。
 */

@Composable
internal fun FilterSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val dividerColor = if (glassEnabled) Color.White.copy(alpha = 0.08f) else BorderDark.copy(alpha = 0.85f)
    Column(modifier = modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = if (glassEnabled) Color.White.copy(alpha = 0.68f) else MutedText,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp
            )
            if (trailing != null) {
                trailing()
            }
        }
        content()
        if (showDivider) {
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = dividerColor, thickness = 1.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SortCriteriaFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    includeRelevancy: Boolean = true,
    showDivider: Boolean = true
) {
    val sortOptions = remember(includeRelevancy) {
        buildList {
            add("date" to R.string.filter_sort_date)
            if (includeRelevancy) add("relevancy" to R.string.filter_sort_relevancy)
            add("popularity" to R.string.filter_sort_popularity)
        }
    }
    FilterSection(
        title = stringResource(R.string.filter_sort_criteria),
        showDivider = showDivider
    ) {
        Text(
            text = stringResource(R.string.filter_order_by),
            style = MaterialTheme.typography.labelSmall,
            color = SubtleGray,
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sortOptions.forEach { (value, labelRes) ->
                FAFilterChip(
                    label = stringResource(labelRes),
                    selected = filters.orderBy == value
                ) { onFiltersChanged(filters.copy(orderBy = value)) }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.filter_sort_direction),
            style = MaterialTheme.typography.labelSmall,
            color = SubtleGray,
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FAFilterChip(
                label = stringResource(R.string.filter_dir_desc),
                selected = filters.orderDirection == "desc"
            ) { onFiltersChanged(filters.copy(orderDirection = "desc")) }
            FAFilterChip(
                label = stringResource(R.string.filter_dir_asc),
                selected = filters.orderDirection == "asc"
            ) { onFiltersChanged(filters.copy(orderDirection = "asc")) }
        }
    }
}

@Composable
internal fun UploadTypeFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val categoryGroups = remember { groupedOptions(FA_CATEGORIES, FA_CATEGORY_GROUPS) }
    val artTypeGroups = remember { groupedOptions(FA_ART_TYPES, FA_ART_TYPE_GROUPS) }
    val allLabel = stringResource(R.string.browse_filter_all_option)
    val boxColor = if (glassEnabled) Color.White.copy(alpha = 0.045f) else DarkSurfaceVariant.copy(alpha = 0.65f)
    val boxBorder = if (glassEnabled) Color.White.copy(alpha = 0.09f) else BorderDark
    val rowDivider = if (glassEnabled) Color.White.copy(alpha = 0.07f) else BorderDark.copy(alpha = 0.7f)

    FilterSection(
        title = stringResource(R.string.filter_upload_type),
        showDivider = showDivider
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = boxColor,
            border = BorderStroke(1.dp, boxBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)) {
                GroupedFilterSelect(
                    label = stringResource(R.string.filter_category),
                    valueLabel = if (filters.category == 0) allLabel
                    else FA_CATEGORIES.firstOrNull { it.first == filters.category }?.second ?: allLabel,
                    isDefault = filters.category == 0,
                    groups = categoryGroups,
                    onSelect = { onFiltersChanged(filters.copy(category = it.toIntOrNull() ?: 0)) }
                )
                HorizontalDivider(color = rowDivider, thickness = 1.dp)
                GroupedFilterSelect(
                    label = stringResource(R.string.filter_arttype),
                    valueLabel = if (filters.artType == 0) allLabel
                    else FA_ART_TYPES.firstOrNull { it.first == filters.artType }?.second ?: allLabel,
                    isDefault = filters.artType == 0,
                    groups = artTypeGroups,
                    onSelect = { onFiltersChanged(filters.copy(artType = it.toIntOrNull() ?: 0)) }
                )
                HorizontalDivider(color = rowDivider, thickness = 1.dp)
                SpeciesFilterSelectRow(
                    selectedSpeciesId = filters.species,
                    onSelect = { onFiltersChanged(filters.copy(species = it)) }
                )
            }
        }
    }
}

@Composable
internal fun RatingFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    nsfwEnabled: Boolean = true,
    enforceSfwLock: Boolean = false,
    showDivider: Boolean = true
) {
    val lockedToSfw = enforceSfwLock && !nsfwEnabled
    FilterSection(
        title = stringResource(R.string.filter_rating),
        showDivider = showDivider
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RatingChip(
                label = stringResource(R.string.filter_general),
                accent = Rating_General,
                selected = filters.ratingGeneral || lockedToSfw,
                enabled = !lockedToSfw,
                modifier = Modifier.weight(1f)
            ) { onFiltersChanged(filters.copy(ratingGeneral = !filters.ratingGeneral)) }
            RatingChip(
                label = stringResource(R.string.filter_mature),
                accent = Rating_Mature,
                selected = filters.ratingMature && !lockedToSfw,
                enabled = !lockedToSfw,
                modifier = Modifier.weight(1f)
            ) { onFiltersChanged(filters.copy(ratingMature = !filters.ratingMature)) }
            RatingChip(
                label = stringResource(R.string.filter_adult),
                accent = Rating_Adult,
                selected = filters.ratingAdult && !lockedToSfw,
                enabled = !lockedToSfw,
                modifier = Modifier.weight(1f)
            ) { onFiltersChanged(filters.copy(ratingAdult = !filters.ratingAdult)) }
        }
        if (lockedToSfw) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.browse_filter_sfw_locked_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MutedText
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GenderFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    FilterSection(
        title = stringResource(R.string.filter_gender),
        trailing = if (filters.genders.isNotEmpty()) {
            {
                Text(
                    text = stringResource(R.string.browse_filter_reset_section),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onFiltersChanged(filters.copy(genders = emptyList())) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        } else null,
        showDivider = showDivider
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FA_GENDER_OPTIONS.filter { it.first.isNotEmpty() }.forEach { (value, _) ->
                FAFilterChip(
                    label = genderLabel(value),
                    selected = value in filters.genders
                ) {
                    onFiltersChanged(
                        filters.copy(
                            genders = if (value in filters.genders) {
                                filters.genders - value
                            } else {
                                filters.genders + value
                            }
                        )
                    )
                }
            }
        }
    }
}

/**
 * 内容类型筛选分区（人性化一键聚焦交互）：
 * 全选态下点选任意单个类型一步切到「仅看该类型」；再次点击其他类型自动转为多选叠加；
 * 点击「全部」或取消最后一项自动恢复全选。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContentTypeFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    val allSelected = filters.allContentTypesSelected
    FilterSection(
        title = stringResource(R.string.filter_content_type),
        trailing = if (!allSelected) {
            {
                Text(
                    text = stringResource(R.string.browse_filter_reset_section),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onFiltersChanged(
                                BrowseFilterEngine.toggleContentTypeErgonomic(
                                    filters,
                                    BrowseFilterEngine.CONTENT_TYPE_ALL
                                )
                            )
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        } else null,
        showDivider = showDivider
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FAFilterChip(
                label = stringResource(R.string.browse_filter_all_option),
                selected = allSelected
            ) {
                onFiltersChanged(
                    BrowseFilterEngine.toggleContentTypeErgonomic(
                        filters,
                        BrowseFilterEngine.CONTENT_TYPE_ALL
                    )
                )
            }
            listOf(
                Triple(BrowseFilterEngine.CONTENT_TYPE_ART, R.string.filter_type_art, filters.typeArt),
                Triple(BrowseFilterEngine.CONTENT_TYPE_FLASH, R.string.filter_type_flash, filters.typeFlash),
                Triple(BrowseFilterEngine.CONTENT_TYPE_PHOTO, R.string.filter_type_photo, filters.typePhoto),
                Triple(BrowseFilterEngine.CONTENT_TYPE_MUSIC, R.string.filter_type_music, filters.typeMusic),
                Triple(BrowseFilterEngine.CONTENT_TYPE_STORY, R.string.filter_type_story, filters.typeStory),
                Triple(BrowseFilterEngine.CONTENT_TYPE_POETRY, R.string.filter_type_poetry, filters.typePoetry),
                Triple(BrowseFilterEngine.CONTENT_TYPE_VIDEO, R.string.filter_type_video, filters.typeVideo)
            ).forEach { (key, labelRes, checked) ->
                FAFilterChip(
                    label = stringResource(labelRes),
                    selected = !allSelected && checked
                ) {
                    onFiltersChanged(BrowseFilterEngine.toggleContentTypeErgonomic(filters, key))
                }
            }
        }
    }
}

@Composable
internal fun TimeRangeFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val timeRanges = timeRangeOptionPairs()
    val normalized = filters.normalizedRange
    val boxColor = if (glassEnabled) Color.White.copy(alpha = 0.045f) else DarkSurfaceVariant.copy(alpha = 0.65f)
    val boxBorder = if (glassEnabled) Color.White.copy(alpha = 0.09f) else BorderDark

    FilterSection(
        title = stringResource(R.string.filter_time_range),
        showDivider = showDivider
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = boxColor,
            border = BorderStroke(1.dp, boxBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            GroupedFilterSelect(
                label = stringResource(R.string.filter_time_range),
                valueLabel = timeRanges.firstOrNull { it.first == normalized }?.second
                    ?: stringResource(R.string.filter_time_all),
                isDefault = normalized == "all",
                groups = listOf("" to timeRanges),
                onSelect = { selected ->
                    if (selected == "manual" && filters.rangeFrom.isBlank() && filters.rangeTo.isBlank()) {
                        val today = java.time.LocalDate.now()
                        onFiltersChanged(
                            filters.copy(
                                range = "manual",
                                rangeFrom = today.minusDays(30).toString(),
                                rangeTo = today.toString()
                            )
                        )
                    } else if (selected != "manual") {
                        onFiltersChanged(filters.copy(range = selected, rangeFrom = "", rangeTo = ""))
                    } else {
                        onFiltersChanged(filters.copy(range = "manual"))
                    }
                },
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
        if (filters.range == "manual") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ManualDateField(
                    label = stringResource(R.string.filter_time_from),
                    value = filters.rangeFrom,
                    onPick = { picked ->
                        onFiltersChanged(
                            BrowseFilterEngine.withNormalizedManualDates(filters, picked, filters.rangeTo)
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                ManualDateField(
                    label = stringResource(R.string.filter_time_to),
                    value = filters.rangeTo,
                    onPick = { picked ->
                        onFiltersChanged(
                            BrowseFilterEngine.withNormalizedManualDates(filters, filters.rangeFrom, picked)
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
internal fun PerPageFilterSection(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    FilterSection(
        title = stringResource(R.string.filter_perpage),
        showDivider = showDivider
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchFilters.PERPAGE_CHOICES.forEach { choice ->
                FAFilterChip(
                    label = choice.toString(),
                    selected = filters.perpage == choice
                ) { onFiltersChanged(filters.copy(perpage = choice)) }
            }
        }
    }
}

@Composable
internal fun timeRangeOptionPairs(): List<Pair<String, String>> = listOf(
    "all" to stringResource(R.string.filter_time_all),
    "1day" to stringResource(R.string.filter_time_1d),
    "3days" to stringResource(R.string.filter_time_3d),
    "7days" to stringResource(R.string.filter_time_1w),
    "30days" to stringResource(R.string.filter_time_1m),
    "90days" to stringResource(R.string.filter_time_90d),
    "1year" to stringResource(R.string.filter_time_1y),
    "3years" to stringResource(R.string.filter_time_3y),
    "5years" to stringResource(R.string.filter_time_5y),
    "manual" to stringResource(R.string.filter_time_custom)
)

@Composable
internal fun timeRangeLabel(filters: SearchFilters): String {
    val normalized = filters.normalizedRange
    if (normalized == "manual") {
        val f = filters.rangeFrom.takeLast(5)
        val t = filters.rangeTo.takeLast(5)
        return when {
            f.isNotEmpty() && t.isNotEmpty() -> "$f~$t"
            f.isNotEmpty() -> "$f+"
            t.isNotEmpty() -> "~$t"
            else -> stringResource(R.string.filter_time_custom)
        }
    }
    return timeRangeOptionPairs().firstOrNull { it.first == normalized }?.second
        ?: stringResource(R.string.filter_time_all)
}

@Composable
internal fun sortSummaryLabel(filters: SearchFilters): String = when {
    filters.orderBy == "relevancy" -> stringResource(R.string.filter_sort_relevancy)
    filters.orderBy == "popularity" -> stringResource(R.string.filter_sort_popular)
    filters.orderDirection == "asc" -> stringResource(R.string.filter_sort_oldest)
    else -> stringResource(R.string.filter_sort_recent)
}

/**
 * 分组下拉行（FA `<select>` + `<optgroup>` 的 Compose 对应）。
 */
@Composable
internal fun GroupedFilterSelect(
    label: String,
    valueLabel: String,
    groups: List<Pair<String, List<Pair<String, String>>>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDefault: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .defaultMinSize(minHeight = 44.dp)
                .padding(vertical = 8.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                Spacer(modifier = Modifier.width(0.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isDefault) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        val menuGlass = LocalLiquidGlassConfig.current.enabled
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(if (menuGlass) 14.dp else 8.dp),
            containerColor = if (menuGlass) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (menuGlass) Color.White.copy(alpha = 0.16f) else BorderDark),
            modifier = Modifier.heightIn(max = 420.dp).widthIn(min = 200.dp, max = 320.dp)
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
                                color = if (text == valueLabel) MaterialTheme.colorScheme.primary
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

/** 把 FA 常量表按 optgroup 结构展开为分组选项；"All"(id 0) 单列为无标题首组。 */
internal fun groupedOptions(
    table: List<Pair<Int, String>>,
    groups: List<Pair<String, List<Int>>>
): List<Pair<String, List<Pair<String, String>>>> {
    val byId = table.toMap()
    val out = mutableListOf<Pair<String, List<Pair<String, String>>>>()
    byId[0]?.let { out += "" to listOf("0" to it) }
    groups.forEach { (name, ids) ->
        val items = ids.mapNotNull { id -> byId[id]?.let { id.toString() to it } }
        if (items.isNotEmpty()) out += name to items
    }
    return out
}

/** 评级芯片：FA 三色语义，选中时以对应色填充，未选中为暗色描边。 */
@Composable
internal fun RatingChip(
    label: String,
    accent: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.22f),
            selectedLabelColor = accent,
            containerColor = Color.White.copy(alpha = 0.04f),
            labelColor = MutedText,
            disabledContainerColor = Color.White.copy(alpha = 0.02f),
            disabledLabelColor = MutedText.copy(alpha = 0.42f)
        ),
        border = FilterChipDefaults.filterChipBorder(
            borderColor = accent.copy(alpha = if (selected) 0.85f else 0.28f),
            selectedBorderColor = accent,
            disabledBorderColor = BorderDark.copy(alpha = 0.5f),
            enabled = enabled,
            selected = selected
        )
    )
}

@Composable
internal fun genderLabel(value: String): String = when (value) {
    "male" -> stringResource(R.string.filter_gender_male)
    "female" -> stringResource(R.string.filter_gender_female)
    "trans_male" -> stringResource(R.string.filter_gender_trans_male)
    "trans_female" -> stringResource(R.string.filter_gender_trans_female)
    "intersex" -> stringResource(R.string.filter_gender_intersex)
    else -> stringResource(R.string.filter_gender_non_binary)
}

/** 通用筛选芯片（非评级类：性别 / 内容类型 / 排序 / 每页）。 */
@Composable
internal fun FAFilterChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            containerColor = Color.White.copy(alpha = 0.055f),
            labelColor = MutedText
        ),
        border = FilterChipDefaults.filterChipBorder(
            borderColor = Color.White.copy(alpha = 0.09f),
            selectedBorderColor = MaterialTheme.colorScheme.primary,
            enabled = true,
            selected = selected
        )
    )
}

/** 自定义时间范围的单个日期框：只读展示 + 系统日期选择器。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualDateField(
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
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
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
                                .atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                        )
                    }
                    showPicker = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            enabled = false,
            singleLine = true,
            label = { Text(label) },
            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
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
