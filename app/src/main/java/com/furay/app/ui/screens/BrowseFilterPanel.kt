package com.furay.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.furay.app.R
import com.furay.app.data.FA_ART_TYPES
import com.furay.app.data.FA_ART_TYPE_GROUPS
import com.furay.app.data.FA_CATEGORIES
import com.furay.app.data.FA_CATEGORY_GROUPS
import com.furay.app.data.FA_GENDER_OPTIONS
import com.furay.app.data.FA_SPECIES_FULL_MAP
import com.furay.app.data.FA_SPECIES_GROUPS
import com.furay.app.data.SEARCH_PAGE_SIZE
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LiquidGlassDialogSurface
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.LocalLiquidGlassStyle
import com.furay.app.ui.glass.liquidGlassCard
import com.furay.app.ui.glass.liquidGlassChip
import com.furay.app.ui.glass.liquidPressFeedback
import com.furay.app.ui.glass.performGlassClick
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.CardBackground
import com.furay.app.ui.theme.DarkSurface
import com.furay.app.ui.theme.DarkSurfaceVariant
import com.furay.app.ui.theme.MutedText
import com.furay.app.ui.theme.Rating_Adult
import com.furay.app.ui.theme.Rating_General
import com.furay.app.ui.theme.Rating_Mature
import com.furay.app.ui.theme.SubtleGray

/**
 * 浏览页（「最新发布」/ `/browse/`）快捷筛选行 + 生效摘要芯片条：
 * - 主行对齐搜索页 `InlineFiltersRow` 交互语言：Category / Type（均带 FA 原生 optgroup 分组）
 *   + Species（398 项全量可搜索分组选择器）+ 高级筛选面板开关（含生效维度徽标）；
 * - 当用户通过高级筛选面板设置了 Gender / 自定义 Rating / 自定义每页数量时，
 *   下方自动浮现可一键移除的摘要芯片条，未设置时零占位。
 */
@Composable
fun BrowseQuickFiltersRow(
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    isFilterPanelOpen: Boolean,
    onFiltersChange: (SearchFilters) -> Unit,
    onToggleFilterPanel: () -> Unit,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val norm = filters.toBrowseOnlyFilters()
    val activeCount = norm.browseFilterCount(nsfwEnabled)
    val categoryGroups = remember { groupedOptions(FA_CATEGORIES, FA_CATEGORY_GROUPS) }
    val artTypeGroups = remember { groupedOptions(FA_ART_TYPES, FA_ART_TYPE_GROUPS) }

    val categoryPlaceholder = stringResource(R.string.filter_category)
    val artTypePlaceholder = stringResource(R.string.filter_arttype)
    val speciesPlaceholder = stringResource(R.string.filter_species)

    val categoryLabel = if (norm.category == 0) {
        categoryPlaceholder
    } else {
        FA_CATEGORIES.firstOrNull { it.first == norm.category }?.second ?: categoryPlaceholder
    }
    val artTypeLabel = if (norm.artType == 0) {
        artTypePlaceholder
    } else {
        FA_ART_TYPES.firstOrNull { it.first == norm.artType }?.second ?: artTypePlaceholder
    }
    val speciesLabel = if (norm.species == 0) {
        speciesPlaceholder
    } else {
        FA_SPECIES_FULL_MAP[norm.species] ?: speciesPlaceholder
    }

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

    val ratingCustomized = !norm.ratingGeneral ||
        norm.ratingMature != nsfwEnabled ||
        norm.ratingAdult != nsfwEnabled
    val perPageCustomized = norm.perpage != SEARCH_PAGE_SIZE
    val showSecondaryRow = norm.genders.isNotEmpty() || ratingCustomized || perPageCustomized

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickGroupedDropdownChip(
                label = categoryLabel,
                selectedValue = norm.category.toString(),
                isDefault = norm.category == 0,
                groups = categoryGroups,
                onSelect = { idStr ->
                    onFiltersChange(norm.copy(category = idStr.toIntOrNull() ?: 0))
                },
                modifier = Modifier.weight(1f)
            )
            QuickGroupedDropdownChip(
                label = artTypeLabel,
                selectedValue = norm.artType.toString(),
                isDefault = norm.artType == 0,
                groups = artTypeGroups,
                onSelect = { idStr ->
                    onFiltersChange(norm.copy(artType = idStr.toIntOrNull() ?: 0))
                },
                modifier = Modifier.weight(1f)
            )
            QuickPickerTriggerChip(
                label = speciesLabel,
                isDefault = norm.species == 0,
                onClick = { showSpeciesDialog = true },
                modifier = Modifier.weight(1f)
            )
            BrowseFilterToggleButton(
                activeCount = activeCount,
                isOpen = isFilterPanelOpen,
                onClick = onToggleFilterPanel
            )
        }

        if (showSecondaryRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                norm.genders.forEach { gender ->
                    ActiveBrowseTagChip(
                        label = genderLabel(gender),
                        onRemove = {
                            onFiltersChange(norm.copy(genders = norm.genders - gender))
                        }
                    )
                }
                if (ratingCustomized) {
                    val activeRatings = buildList {
                        if (norm.ratingGeneral) add(stringResource(R.string.filter_general))
                        if (norm.ratingMature) add(stringResource(R.string.filter_mature))
                        if (norm.ratingAdult) add(stringResource(R.string.filter_adult))
                    }
                    val ratingSummary = if (activeRatings.isEmpty()) {
                        stringResource(R.string.filter_rating)
                    } else {
                        activeRatings.joinToString(" · ")
                    }
                    ActiveBrowseTagChip(
                        label = ratingSummary,
                        onRemove = {
                            onFiltersChange(
                                norm.copy(
                                    ratingGeneral = true,
                                    ratingMature = nsfwEnabled,
                                    ratingAdult = nsfwEnabled
                                )
                            )
                        }
                    )
                }
                if (perPageCustomized) {
                    ActiveBrowseTagChip(
                        label = stringResource(R.string.browse_filter_perpage_chip, norm.perpage),
                        onRemove = {
                            onFiltersChange(norm.copy(perpage = SEARCH_PAGE_SIZE))
                        }
                    )
                }
                if (activeCount > 1) {
                    TextButton(
                        onClick = onResetFilters,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.search_clear_all),
                            style = MaterialTheme.typography.labelSmall,
                            color = SubtleGray
                        )
                    }
                }
            }
        }
    }
}

/**
 * 浏览页高级筛选面板（复用 `SearchFilterPanel.kt` 同源分区与控件）：
 * 完整覆盖 FA `/browse/` 侧栏 6 大维度（Category / Type / Species / Gender / Rating / Results per page），
 * 附带复制 FA 原生链接（与 `FaLink.Browse` 双向互逆）、一键清空与应用提交。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineBrowseFilters(
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    currentPage: Int,
    onApply: (SearchFilters) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cleanInitial = remember(filters, nsfwEnabled) {
        filters.toBrowseOnlyFilters().let { f ->
            if (nsfwEnabled) f else f.copy(ratingMature = false, ratingAdult = false)
        }
    }
    var draft by remember(cleanInitial) { mutableStateOf(cleanInitial) }
    val activeCount = draft.browseFilterCount(nsfwEnabled)

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.toast_browse_link_copied)

    val categoryGroups = remember { groupedOptions(FA_CATEGORIES, FA_CATEGORY_GROUPS) }
    val artTypeGroups = remember { groupedOptions(FA_ART_TYPES, FA_ART_TYPE_GROUPS) }

    val hasAnyRating = draft.ratingGeneral ||
        (nsfwEnabled && (draft.ratingMature || draft.ratingAdult))

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 22.dp) else Modifier),
        shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(22.dp) else 16.dp),
        color = if (glassEnabled) Color.Transparent else CardBackground,
        border = if (glassEnabled) null else BorderStroke(1.dp, BorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // ── 面板顶栏：标题 + [N] 徽标 + 复制 FA 浏览链接 + 清空 ────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.browse_filters_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    if (activeCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "[$activeCount]",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val url = draft.toFaBrowseShareUrl(currentPage)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("FA browse", url))
                            Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = stringResource(R.string.cd_copy_browse_link),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    TextButton(
                        onClick = { draft = SearchFilters.defaultBrowseFilters(nsfwEnabled) },
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.search_clear_all),
                            color = SubtleGray,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // ── Upload Type Filter（Category / Type / Species）────────────
                FilterSection(title = stringResource(R.string.filter_upload_type)) {
                    GroupedFilterSelect(
                        label = stringResource(R.string.filter_category),
                        valueLabel = FA_CATEGORIES.firstOrNull { it.first == draft.category }?.second
                            ?: stringResource(R.string.browse_filter_all_option),
                        groups = categoryGroups,
                        onSelect = { draft = draft.copy(category = it.toIntOrNull() ?: 0) }
                    )
                    GroupedFilterSelect(
                        label = stringResource(R.string.filter_arttype),
                        valueLabel = FA_ART_TYPES.firstOrNull { it.first == draft.artType }?.second
                            ?: stringResource(R.string.browse_filter_all_option),
                        groups = artTypeGroups,
                        onSelect = { draft = draft.copy(artType = it.toIntOrNull() ?: 0) }
                    )
                    SpeciesFilterSelectRow(
                        selectedSpeciesId = draft.species,
                        onSelect = { draft = draft.copy(species = it) }
                    )
                }

                // ── Gender（与搜索页复用同一组性别芯片）──────────────────────
                FilterSection(title = stringResource(R.string.filter_gender)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FA_GENDER_OPTIONS.filter { it.first.isNotEmpty() }.forEach { (value, _) ->
                            FAFilterChip(
                                label = genderLabel(value),
                                selected = value in draft.genders
                            ) {
                                draft = draft.copy(
                                    genders = if (value in draft.genders) {
                                        draft.genders - value
                                    } else {
                                        draft.genders + value
                                    }
                                )
                            }
                        }
                    }
                }

                // ── Rating（FA 原生三色分级，SFW 模式下锁定成熟/成人向）────────
                FilterSection(title = stringResource(R.string.filter_rating)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RatingChip(
                            label = stringResource(R.string.filter_general),
                            accent = Rating_General,
                            selected = draft.ratingGeneral || !nsfwEnabled,
                            enabled = nsfwEnabled,
                            modifier = Modifier.weight(1f)
                        ) { draft = draft.copy(ratingGeneral = !draft.ratingGeneral) }
                        RatingChip(
                            label = stringResource(R.string.filter_mature),
                            accent = Rating_Mature,
                            selected = draft.ratingMature && nsfwEnabled,
                            enabled = nsfwEnabled,
                            modifier = Modifier.weight(1f)
                        ) { draft = draft.copy(ratingMature = !draft.ratingMature) }
                        RatingChip(
                            label = stringResource(R.string.filter_adult),
                            accent = Rating_Adult,
                            selected = draft.ratingAdult && nsfwEnabled,
                            enabled = nsfwEnabled,
                            modifier = Modifier.weight(1f)
                        ) { draft = draft.copy(ratingAdult = !draft.ratingAdult) }
                    }
                    if (!nsfwEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.browse_filter_sfw_locked_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedText
                        )
                    }
                }

                // ── Results per page（FA 原生 24 / 48 / 72 档位）───────────────
                FilterSection(title = stringResource(R.string.filter_perpage)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchFilters.PERPAGE_CHOICES.forEach { choice ->
                            FAFilterChip(
                                label = choice.toString(),
                                selected = draft.perpage == choice
                            ) { draft = draft.copy(perpage = choice) }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // ── 底部操作栏：取消 + 应用 ──────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = SubtleGray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onApply(draft) },
                    enabled = hasAnyRating,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_apply),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * 面板内的物种选择行（Browse / Search 共用）：
 * 布局与 `GroupedFilterSelect` 完全一致，点击弹出全量 398 项分组可搜索对话框。
 */
@Composable
internal fun SpeciesFilterSelectRow(
    selectedSpeciesId: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }
    val allLabel = stringResource(R.string.browse_filter_all_option)
    val valueLabel = if (selectedSpeciesId == 0 || selectedSpeciesId == 1) {
        allLabel
    } else {
        FA_SPECIES_FULL_MAP[selectedSpeciesId] ?: allLabel
    }

    if (showDialog) {
        SearchableSpeciesPickerDialog(
            selectedSpeciesId = if (selectedSpeciesId == 1) 0 else selectedSpeciesId,
            onSelect = { id ->
                showDialog = false
                onSelect(id)
            },
            onDismiss = { showDialog = false }
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { showDialog = true }
            .defaultMinSize(minHeight = 44.dp)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.filter_species),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MutedText,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private sealed interface SpeciesListItem {
    data object AllOption : SpeciesListItem
    data class GroupHeader(val name: String) : SpeciesListItem
    data class Option(val id: Int, val name: String) : SpeciesListItem
}

/**
 * 全量 398 项 FA 物种可搜索分组对话框（LazyColumn 虚拟化，零截断、兼容输入法与液态玻璃主题）。
 */
@Composable
fun SearchableSpeciesPickerDialog(
    selectedSpeciesId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    var query by remember { mutableStateOf("") }
    val allLabel = stringResource(R.string.browse_filter_all_option)

    val displayItems = remember(query) {
        val trimmed = query.trim()
        buildList {
            if (trimmed.isEmpty()) {
                add(SpeciesListItem.AllOption)
                FA_SPECIES_GROUPS.forEach { (groupName, speciesList) ->
                    add(SpeciesListItem.GroupHeader(groupName))
                    speciesList.forEach { (id, name) ->
                        add(SpeciesListItem.Option(id, name))
                    }
                }
            } else {
                FA_SPECIES_GROUPS.forEach { (groupName, speciesList) ->
                    val matches = speciesList.filter { (_, name) ->
                        name.contains(trimmed, ignoreCase = true)
                    }
                    if (matches.isNotEmpty()) {
                        add(SpeciesListItem.GroupHeader(groupName))
                        matches.forEach { (id, name) ->
                            add(SpeciesListItem.Option(id, name))
                        }
                    }
                }
            }
        }
    }

    val dialogBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.browse_filter_species_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (glassEnabled) Color.White else MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = MutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                placeholder = {
                    Text(
                        text = stringResource(R.string.filter_species_search),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MutedText,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = MutedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = BorderDark
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (displayItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.browse_filter_species_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedText
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    items(
                        items = displayItems,
                        key = { item ->
                            when (item) {
                                SpeciesListItem.AllOption -> "all"
                                is SpeciesListItem.GroupHeader -> "group_${item.name}"
                                is SpeciesListItem.Option -> "sp_${item.id}"
                            }
                        }
                    ) { item ->
                        when (item) {
                            SpeciesListItem.AllOption -> {
                                val selected = selectedSpeciesId == 0 || selectedSpeciesId == 1
                                SpeciesDialogOptionRow(
                                    label = allLabel,
                                    selected = selected,
                                    onClick = { onSelect(0) }
                                )
                                HorizontalDivider(color = BorderDark.copy(alpha = 0.6f), thickness = 1.dp)
                            }
                            is SpeciesListItem.GroupHeader -> {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = SubtleGray,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp)
                                )
                            }
                            is SpeciesListItem.Option -> {
                                SpeciesDialogOptionRow(
                                    label = item.name,
                                    selected = selectedSpeciesId == item.id,
                                    onClick = { onSelect(item.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        if (glassEnabled) {
            LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) {
                dialogBody()
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = CardBackground,
                border = BorderStroke(1.dp, BorderDark)
            ) {
                dialogBody()
            }
        }
    }
}

@Composable
private fun SpeciesDialogOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 42.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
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
            shape = RoundedCornerShape(if (glassEnabled) 14.dp else 4.dp),
            containerColor = if (glassEnabled) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (glassEnabled) Color.White.copy(alpha = 0.16f) else BorderDark),
            modifier = Modifier.heightIn(max = 420.dp)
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
                .liquidPressFeedback(interactionSource, pressedScale = 0.96f)
                .liquidGlassChip(selected = !isDefault, shape = CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        performGlassClick(view)
                        onClick()
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isDefault) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary,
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
            shape = RoundedCornerShape(8.dp),
            color = DarkSurfaceVariant,
            border = BorderStroke(
                1.dp,
                if (isDefault) BorderDark else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            ),
            modifier = modifier
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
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

@Composable
private fun BrowseFilterToggleButton(
    activeCount: Int,
    isOpen: Boolean,
    onClick: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val highlighted = activeCount > 0 || isOpen
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    Box {
        if (glassEnabled) {
            Box(
                modifier = Modifier
                    .size(34.dp)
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
                Icon(
                    imageVector = if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.Tune,
                    contentDescription = stringResource(R.string.cd_browse_filters),
                    tint = if (highlighted) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(8.dp),
                color = DarkSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else BorderDark
                ),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.Tune,
                        contentDescription = stringResource(R.string.cd_browse_filters),
                        tint = if (highlighted) MaterialTheme.colorScheme.primary else MutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (activeCount > 0) {
            Surface(
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = activeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = DarkSurface,
                        fontWeight = FontWeight.Bold
                    )
                }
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
