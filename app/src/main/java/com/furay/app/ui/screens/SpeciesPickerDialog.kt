package com.furay.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.window.Dialog
import com.furay.app.R
import com.furay.app.data.FA_SPECIES_FULL_MAP
import com.furay.app.data.FA_SPECIES_GROUPS
import com.furay.app.ui.glass.LiquidGlassDialogSurface
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.CardBackground
import com.furay.app.ui.theme.MutedText
import com.furay.app.ui.theme.SubtleGray

/** 面板内的物种选择行（Browse / Search 共用）：点击弹出 398 项全量分组可搜索对话框。 */
@Composable
internal fun SpeciesFilterSelectRow(
    selectedSpeciesId: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }
    val allLabel = stringResource(R.string.browse_filter_all_option)
    val isDefault = selectedSpeciesId == 0 || selectedSpeciesId == 1
    val valueLabel = if (isDefault) allLabel else FA_SPECIES_FULL_MAP[selectedSpeciesId] ?: allLabel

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
            .clip(RoundedCornerShape(8.dp))
            .clickable { showDialog = true }
            .defaultMinSize(minHeight = 44.dp)
            .padding(vertical = 8.dp, horizontal = 2.dp),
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
}

private sealed interface SpeciesListItem {
    data object AllOption : SpeciesListItem
    data class GroupHeader(val name: String) : SpeciesListItem
    data class Option(val id: Int, val name: String) : SpeciesListItem
}

/** 全量 398 项 FA 物种可搜索分组对话框（LazyColumn 虚拟化，兼容输入法与液态玻璃主题）。 */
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
                    speciesList.forEach { (id, name) -> add(SpeciesListItem.Option(id, name)) }
                }
            } else {
                FA_SPECIES_GROUPS.forEach { (groupName, speciesList) ->
                    val matches = speciesList.filter { (_, name) ->
                        name.contains(trimmed, ignoreCase = true)
                    }
                    if (matches.isNotEmpty()) {
                        add(SpeciesListItem.GroupHeader(groupName))
                        matches.forEach { (id, name) -> add(SpeciesListItem.Option(id, name)) }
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
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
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
                    modifier = Modifier.fillMaxWidth().height(140.dp),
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
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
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
                                SpeciesDialogOptionRow(
                                    label = allLabel,
                                    selected = selectedSpeciesId == 0 || selectedSpeciesId == 1,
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
            LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) { dialogBody() }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = CardBackground,
                border = BorderStroke(1.dp, BorderDark)
            ) { dialogBody() }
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
