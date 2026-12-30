package com.furay.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.furay.app.R
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LiquidGlassDialogSurface
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.LocalLiquidGlassStyle
import com.furay.app.ui.glass.liquidGlassCard
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.CardBackground
import com.furay.app.ui.theme.DarkSurfaceVariant
import com.furay.app.ui.theme.MutedText
import com.furay.app.ui.theme.SubtleGray

/**
 * 搜索与筛选面板（复用 `SharedFilterSections.kt` 同源分区，宽屏自动切换平衡双栏排版）。
 * 行为契约不变：SearchFilters 字段读写、FA 原生枚举取值、URL 镜像与所有回调签名完全兼容。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineSearchFilters(
    filters: SearchFilters,
    onFiltersChanged: (SearchFilters) -> Unit,
    onClear: () -> Unit,
    query: String,
    onRunQuery: (String) -> Unit,
    onSavePreset: (String) -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    if (showSaveDialog) {
        SavePresetDialog(
            initialName = query,
            onConfirm = { name ->
                onSavePreset(name)
                showSaveDialog = false
            },
            onDismiss = { showSaveDialog = false }
        )
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val modes = listOf(
        "all" to stringResource(R.string.filter_require_all),
        "any" to stringResource(R.string.filter_require_any),
        "extended" to stringResource(R.string.filter_advanced)
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp)
            .then(if (glassEnabled) Modifier.liquidGlassCard(baseCorner = 22.dp) else Modifier),
        shape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(22.dp) else 16.dp),
        color = if (glassEnabled) Color.Transparent else CardBackground,
        border = if (glassEnabled) null else BorderStroke(1.dp, BorderDark)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 600.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                FilterPanelHeader(
                    activeCount = filters.advancedFilterCount,
                    query = query,
                    filters = filters,
                    onClear = onClear,
                    onSaveClick = { showSaveDialog = true }
                )

                Spacer(modifier = Modifier.height(4.dp))

                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            SortCriteriaFilterSection(filters, onFiltersChanged)
                            UploadTypeFilterSection(filters, onFiltersChanged)
                            GenderFilterSection(filters, onFiltersChanged, showDivider = false)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            RatingFilterSection(filters, onFiltersChanged)
                            ContentTypeFilterSection(filters, onFiltersChanged)
                            TimeRangeFilterSection(filters, onFiltersChanged)
                            PerPageFilterSection(filters, onFiltersChanged)
                            MatchModeSection(filters, modes, onFiltersChanged, showDivider = false)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(
                        color = if (glassEnabled) Color.White.copy(alpha = 0.08f) else BorderDark,
                        thickness = 1.dp
                    )
                } else {
                    SortCriteriaFilterSection(filters, onFiltersChanged)
                    UploadTypeFilterSection(filters, onFiltersChanged)
                    RatingFilterSection(filters, onFiltersChanged)
                    GenderFilterSection(filters, onFiltersChanged)
                    ContentTypeFilterSection(filters, onFiltersChanged)
                    TimeRangeFilterSection(filters, onFiltersChanged)
                    PerPageFilterSection(filters, onFiltersChanged)
                    MatchModeSection(filters, modes, onFiltersChanged)
                }

                SearchSyntaxSection(query = query, onRunQuery = onRunQuery)
            }
        }
    }
}

@Composable
private fun MatchModeSection(
    filters: SearchFilters,
    modes: List<Pair<String, String>>,
    onFiltersChanged: (SearchFilters) -> Unit,
    showDivider: Boolean = true
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val boxColor = if (glassEnabled) Color.White.copy(alpha = 0.045f) else DarkSurfaceVariant.copy(alpha = 0.65f)
    val boxBorder = if (glassEnabled) Color.White.copy(alpha = 0.09f) else BorderDark
    FilterSection(
        title = stringResource(R.string.filter_match_mode),
        showDivider = showDivider
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = boxColor,
            border = BorderStroke(1.dp, boxBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            GroupedFilterSelect(
                label = stringResource(R.string.filter_match_mode),
                valueLabel = modes.firstOrNull { it.first == filters.mode }?.second
                    ?: stringResource(R.string.filter_advanced),
                isDefault = filters.mode == "extended",
                groups = listOf("" to modes),
                onSelect = { onFiltersChanged(filters.copy(mode = it)) },
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchSyntaxSection(
    query: String,
    onRunQuery: (String) -> Unit
) {
    var showSyntax by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { showSyntax = !showSyntax }
            .defaultMinSize(minHeight = 44.dp)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.search_syntax_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Icon(
            imageVector = if (showSyntax) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = MutedText,
            modifier = Modifier.size(18.dp)
        )
    }
    if (showSyntax) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("@title", "@message", "@keywords", "@lower", "@(title,keywords)").forEach { op ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        onClick = { onRunQuery("$op $query".trim()) }
                    ) {
                        Text(
                            op,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(stringResource(R.string.search_syntax_intro), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_and), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_or), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_not), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_group), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_phrase), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_order), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_proximity), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_quorum), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_fields), style = MaterialTheme.typography.bodySmall, color = MutedText)
            Text(stringResource(R.string.search_syntax_multi), style = MaterialTheme.typography.bodySmall, color = MutedText)
        }
    }
}

/** 面板顶栏：标题 + 生效筛选数徽标 + 分享链接 / 保存预设 / 清空。 */
@Composable
private fun FilterPanelHeader(
    activeCount: Int,
    query: String,
    filters: SearchFilters,
    onClear: () -> Unit,
    onSaveClick: () -> Unit
) {
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.toast_search_link_copied)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                stringResource(R.string.search_filters),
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
                    val url = filters.toFaSearchUrl(query)
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("FA search", url))
                    android.widget.Toast.makeText(context, copiedToast, android.widget.Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    Icons.Default.Link,
                    contentDescription = stringResource(R.string.cd_copy_search_link),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onSaveClick, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Default.BookmarkAdd,
                    contentDescription = stringResource(R.string.search_save_preset),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            TextButton(
                onClick = onClear,
                enabled = activeCount > 0,
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text(
                    stringResource(R.string.search_clear_all),
                    color = if (activeCount > 0) SubtleGray else SubtleGray.copy(alpha = 0.4f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

/** 保存检索预设对话框：预设名默认取当前查询词。 */
@Composable
fun SavePresetDialog(
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    var name by remember { mutableStateOf(initialName) }
    if (glassEnabled) {
        Dialog(onDismissRequest = onDismiss) {
            LiquidGlassDialogSurface(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.search_save_preset),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.search_preset_name)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel), color = Color.White.copy(alpha = 0.72f))
                        }
                        TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                            Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_save_preset)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.search_preset_name)) }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
