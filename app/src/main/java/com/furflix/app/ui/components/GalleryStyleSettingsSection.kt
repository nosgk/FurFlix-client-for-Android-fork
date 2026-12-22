package com.furflix.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furflix.app.R
import com.furflix.app.data.model.GalleryPresentationStyle
import com.furflix.app.data.model.GalleryStyleConfig
import com.furflix.app.data.model.GalleryStyleScope
import com.furflix.app.data.model.GalleryStyleTarget

@Composable
fun galleryStyleSummary(config: GalleryStyleConfig): String = when {
    config.style == GalleryPresentationStyle.CLASSIC ->
        stringResource(R.string.settings_gallery_style_classic)
    config.scope == GalleryStyleScope.GLOBAL ->
        stringResource(R.string.settings_gallery_style_summary_twitter_global)
    else ->
        stringResource(R.string.settings_gallery_style_summary_twitter_local, config.twitterTargets.size)
}

@Composable
fun galleryStyleTargetLabel(target: GalleryStyleTarget): String = when (target) {
    GalleryStyleTarget.BROWSE_FOR_YOU -> stringResource(R.string.browse_mode_for_you)
    GalleryStyleTarget.BROWSE_FOLLOWING -> stringResource(R.string.browse_mode_following)
    GalleryStyleTarget.BROWSE_LATEST -> stringResource(R.string.browse_mode_all)
    GalleryStyleTarget.SEARCH -> stringResource(R.string.nav_tab_search)
    GalleryStyleTarget.FAVORITES -> stringResource(R.string.profile_favorites)
    GalleryStyleTarget.HISTORY -> stringResource(R.string.profile_view_history)
    GalleryStyleTarget.USER_PROFILE -> stringResource(R.string.settings_gallery_style_target_user_profile)
}

/**
 * Interactive selector for Classic vs. Twitter gallery browsing view, with Global / Local
 * (multi-select per section) scope and clear explanatory helper text.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GalleryStyleSelectorPanel(
    config: GalleryStyleConfig,
    onConfigChange: (GalleryStyleConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Style segmented pills: Classic vs Twitter
        GalleryStyleSegmentedRow(
            options = listOf(
                stringResource(R.string.settings_gallery_style_classic) to GalleryPresentationStyle.CLASSIC,
                stringResource(R.string.settings_gallery_style_twitter) to GalleryPresentationStyle.TWITTER
            ),
            selected = config.style,
            onSelect = { style -> onConfigChange(config.copy(style = style)) }
        )

        // Explanatory helper callout
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (config.style == GalleryPresentationStyle.TWITTER) {
                        Icons.Default.DynamicFeed
                    } else {
                        Icons.Default.GridView
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(16.dp)
                )
                Text(
                    text = stringResource(
                        if (config.style == GalleryPresentationStyle.TWITTER) {
                            R.string.settings_gallery_style_twitter_explain
                        } else {
                            R.string.settings_gallery_style_classic_explain
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(
            visible = config.style == GalleryPresentationStyle.TWITTER,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.settings_gallery_style_scope_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                GalleryStyleSegmentedRow(
                    options = listOf(
                        stringResource(R.string.settings_gallery_style_scope_global) to GalleryStyleScope.GLOBAL,
                        stringResource(R.string.settings_gallery_style_scope_local) to GalleryStyleScope.LOCAL
                    ),
                    selected = config.scope,
                    onSelect = { scope -> onConfigChange(config.copy(scope = scope)) }
                )

                Text(
                    text = stringResource(
                        if (config.scope == GalleryStyleScope.GLOBAL) {
                            R.string.settings_gallery_style_scope_global_desc
                        } else {
                            R.string.settings_gallery_style_scope_local_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AnimatedVisibility(
                    visible = config.scope == GalleryStyleScope.LOCAL,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.settings_gallery_style_local_selected_count,
                                    config.twitterTargets.size,
                                    GalleryStyleTarget.entries.size
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        onConfigChange(config.copy(twitterTargets = GalleryStyleTarget.entries.toSet()))
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_gallery_style_select_all),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        onConfigChange(config.copy(twitterTargets = GalleryStyleTarget.defaultLocalSelection))
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_gallery_style_select_browse_only),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GalleryStyleTarget.entries.forEach { target ->
                                val selected = target in config.twitterTargets
                                FilterChip(
                                    selected = selected,
                                    onClick = { onConfigChange(config.toggleTarget(target)) },
                                    label = {
                                        Text(
                                            text = galleryStyleTargetLabel(target),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }

                        if (config.twitterTargets.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.settings_gallery_style_local_empty_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // ── Adaptive High-DPI & Customizable Layout Parameters for Twitter View ──
                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.settings_twitter_layout_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = { onConfigChange(config.resetTwitterLayout()) }) {
                        Text(
                            text = stringResource(R.string.settings_twitter_layout_reset),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                // Toggle: Adaptive high-DPI sizing
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onConfigChange(config.copy(twitterAdaptiveSize = !config.twitterAdaptiveSize)) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_twitter_adaptive_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_twitter_adaptive_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = config.twitterAdaptiveSize,
                            onCheckedChange = { checked ->
                                onConfigChange(config.copy(twitterAdaptiveSize = checked))
                            }
                        )
                    }
                }

                // Slider 1: Overall outer side margins from screen edges (dp)
                TwitterLayoutSliderRow(
                    label = stringResource(R.string.settings_twitter_side_padding),
                    valueText = "${config.twitterHorizontalPaddingDp} dp",
                    value = config.twitterHorizontalPaddingDp.toFloat(),
                    valueRange = GalleryStyleConfig.MIN_TWITTER_HORIZONTAL_PADDING_DP.toFloat()..
                        GalleryStyleConfig.MAX_TWITTER_HORIZONTAL_PADDING_DP.toFloat(),
                    onValueChange = { v ->
                        val snapped = (kotlin.math.round(v / 4f) * 4).toInt()
                        onConfigChange(config.copy(twitterHorizontalPaddingDp = snapped).normalized())
                    }
                )

                // Slider 2: Media scale (%)
                val scalePct = kotlin.math.round(config.twitterMediaScale * 100f).toInt()
                TwitterLayoutSliderRow(
                    label = stringResource(R.string.settings_twitter_media_scale),
                    valueText = "$scalePct%",
                    value = config.twitterMediaScale,
                    valueRange = GalleryStyleConfig.MIN_TWITTER_MEDIA_SCALE..GalleryStyleConfig.MAX_TWITTER_MEDIA_SCALE,
                    onValueChange = { v ->
                        val snapped = kotlin.math.round(v * 20f) / 20f
                        onConfigChange(config.copy(twitterMediaScale = snapped).normalized())
                    }
                )

                // Slider 3: Max image height (% of viewport height)
                TwitterLayoutSliderRow(
                    label = stringResource(R.string.settings_twitter_max_height),
                    valueText = "${config.twitterMaxMediaHeightPercent}%",
                    value = config.twitterMaxMediaHeightPercent.toFloat(),
                    valueRange = GalleryStyleConfig.MIN_TWITTER_MAX_HEIGHT_PERCENT.toFloat()..
                        GalleryStyleConfig.MAX_TWITTER_MAX_HEIGHT_PERCENT.toFloat(),
                    onValueChange = { v ->
                        val snapped = (kotlin.math.round(v / 5f) * 5).toInt()
                        onConfigChange(config.copy(twitterMaxMediaHeightPercent = snapped).normalized())
                    }
                )
            }
        }
    }
}

@Composable
private fun TwitterLayoutSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        androidx.compose.material3.Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
private fun <T> GalleryStyleSegmentedRow(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        else Color.Transparent
                    )
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun GalleryStyleSettingsDialog(
    config: GalleryStyleConfig,
    onConfigChange: (GalleryStyleConfig) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_gallery_style_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                GalleryStyleSelectorPanel(
                    config = config,
                    onConfigChange = onConfigChange
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}
