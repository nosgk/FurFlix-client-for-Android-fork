package com.furflix.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.CustomTagPreference
import com.furflix.app.data.model.LocalRecommendationEngine
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.ui.components.DottedProgressTrack
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.ExpressiveStatusPill
import com.furflix.app.ui.components.GroupedStackedCard
import com.furflix.app.ui.components.StaggeredProfileReveal
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sub-page: Fine-grained Custom Preference Tags manager.
 * Lets users add tags (with local FA tag dictionary autocomplete), dial precise weights (`0.1×`–`5.0×`)
 * via slider, micro-steppers, or presets, one-tap pin existing top tags, and see live recall impact.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomTagsDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onUpsertTag: (String, Float) -> Unit,
    onRemoveTag: (String) -> Unit,
    onClearCustomTags: () -> Unit,
    onSearchTagSuggestions: suspend (String) -> List<String>,
    onNavigateToTag: (String) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var draftWeight by rememberSaveable { mutableFloatStateOf(CustomTagPreference.DEFAULT_WEIGHT) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(inputText) {
        val cleaned = inputText.trim().removePrefix("#").trim()
        if (cleaned.length < 2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(140L)
        suggestions = onSearchTagSuggestions(cleaned)
    }

    val submitDraft: () -> Unit = {
        val cleaned = LocalRecommendationEngine.normalizeTag(inputText.removePrefix("#"))
        if (cleaned.isNotEmpty()) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onUpsertTag(cleaned, snapWeight(draftWeight))
            inputText = ""
            suggestions = emptyList()
        }
    }

    // 1. Add custom preference tag card
    StaggeredProfileReveal(index = 0) {
        ExpressiveBentoCard(
            containerColor = palette.cardHero,
            corner = 26.dp,
            watermarkAlignment = Alignment.TopEnd,
            watermarkColor = palette.watermark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.user_profile_custom_tags_intro),
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    lineHeight = 18.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Default.Tag, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.user_profile_custom_tags_input_label),
                                fontSize = 13.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitDraft() }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.gridLine,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            cursorColor = palette.accent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        enabled = LocalRecommendationEngine.normalizeTag(inputText.removePrefix("#")).isNotEmpty(),
                        onClick = submitDraft,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = palette.accentStrong,
                            contentColor = palette.onAccentStrong
                        ),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.user_profile_custom_tags_add), fontWeight = FontWeight.SemiBold)
                    }
                }

                // Local FA tag dictionary autocomplete chips
                AnimatedVisibility(visible = suggestions.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.user_profile_custom_tags_suggestions),
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestions.take(10).forEach { tag ->
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.pillSoftBg)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onUpsertTag(tag, snapWeight(draftWeight))
                                            inputText = ""
                                            suggestions = emptyList()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("#$tag", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.pillSoftFg)
                                    Icon(Icons.Default.Add, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }

                // Fine initial weight slider + micro-steppers
                WeightControlBar(
                    weight = draftWeight,
                    palette = palette,
                    onWeightChange = { draftWeight = snapWeight(it) },
                    onWeightCommit = { draftWeight = snapWeight(it) }
                )

                // Quick weight presets
                Text(
                    text = stringResource(R.string.user_profile_custom_tags_presets_label),
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                val presets = listOf(
                    0.5f to stringResource(R.string.user_profile_custom_tags_preset_subtle),
                    1.0f to stringResource(R.string.user_profile_custom_tags_preset_normal),
                    2.0f to stringResource(R.string.user_profile_custom_tags_preset_boost),
                    3.5f to stringResource(R.string.user_profile_custom_tags_preset_strong),
                    5.0f to stringResource(R.string.user_profile_custom_tags_preset_max)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (presetVal, label) ->
                        val active = (draftWeight - presetVal).let { it > -0.05f && it < 0.05f }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.pillAccentBg else palette.barTrack.copy(alpha = 0.72f))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    draftWeight = presetVal
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) palette.pillAccentFg else palette.textPrimary
                            )
                        }
                    }
                }
            }
        }
    }

    // 2. One-tap pin from learned top tags
    val existingKeys = remember(insight.customTags) { insight.customTags.map { it.tag }.toSet() }
    val quickPickTags = remember(insight.topTags, existingKeys) {
        insight.topTags.map { it.key }.filterNot { it in existingKeys }.take(8)
    }
    if (quickPickTags.isNotEmpty()) {
        StaggeredProfileReveal(index = 1) {
            ExpressiveBentoCard(
                containerColor = palette.cardMint,
                corner = 24.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = palette.accentStrong, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.user_profile_custom_tags_quick_pick),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickPickTags.forEach { tag ->
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.pillSoftBg)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpsertTag(tag, snapWeight(draftWeight))
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Column {
                                    Text("#$tag", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.pillSoftFg)
                                    com.furflix.app.ui.components.ProfileTagTranslationText(
                                        rawTag = tag,
                                        color = palette.pillSoftFg.copy(alpha = 0.78f),
                                        fontSize = 10.sp
                                    )
                                }
                                Icon(Icons.Default.Add, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // 3. Pinned custom tags list with inline fine weight sliders & wavy progress bars
    StaggeredProfileReveal(index = 2) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(
                    R.string.user_profile_custom_tags_list_title,
                    insight.customTags.size,
                    CustomTagPreference.MAX_CUSTOM_TAGS
                ),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.accentStrong,
                modifier = Modifier.padding(start = 4.dp)
            )
            if (insight.customTags.isEmpty()) {
                ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.user_profile_custom_tags_empty),
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    insight.customTags.forEachIndexed { idx, pref ->
                        CustomTagPreferenceItemCard(
                            pref = pref,
                            index = idx,
                            totalCount = insight.customTags.size,
                            palette = palette,
                            onCommitWeight = { newW -> onUpsertTag(pref.tag, newW) },
                            onRemove = { onRemoveTag(pref.tag) },
                            onClickTag = { onNavigateToTag(pref.tag) }
                        )
                    }
                }
            }
        }
    }

    // 4. Live recall query preview so user immediately sees custom tags working
    if (insight.customTags.isNotEmpty() && insight.recallPlan.query.isNotBlank()) {
        StaggeredProfileReveal(index = 3) {
            ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.user_profile_recall_title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.barTrack.copy(alpha = 0.72f))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = insight.recallPlan.query,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }
    }

    // 5. Clear custom tags button
    if (insight.customTags.isNotEmpty()) {
        FilledTonalButton(
            onClick = { showClearDialog = true },
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = palette.cardError,
                contentColor = palette.error
            ),
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().height(46.dp)
        ) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.user_profile_custom_tags_clear), fontWeight = FontWeight.SemiBold)
        }
    }

    if (showClearDialog) {
        com.furflix.app.ui.glass.LiquidGlassAlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = palette.cardHero,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text(stringResource(R.string.user_profile_custom_tags_clear_title)) },
            text = { Text(stringResource(R.string.user_profile_custom_tags_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearCustomTags()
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
private fun CustomTagPreferenceItemCard(
    pref: CustomTagPreference,
    index: Int,
    totalCount: Int,
    palette: ExpressiveProfilePalette,
    onCommitWeight: (Float) -> Unit,
    onRemove: () -> Unit,
    onClickTag: () -> Unit
) {
    var localWeight by remember(pref.tag, pref.weight) { mutableFloatStateOf(pref.normalizedWeight()) }
    val fraction = (localWeight / CustomTagPreference.MAX_WEIGHT).coerceIn(0.02f, 1f)
    val accentColor = palette.chartColors[index % palette.chartColors.size]

    GroupedStackedCard(index = index, count = totalCount, containerColor = palette.cardNeutral) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClickTag)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = "#${pref.tag}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        com.furflix.app.ui.components.ProfileTagTranslationText(
                            rawTag = pref.tag,
                            color = palette.textSecondary,
                            fontSize = 11.sp
                        )
                    }
                    ExpressiveStatusPill(
                        text = String.format(Locale.US, "%.1f×", localWeight),
                        containerColor = accentColor.copy(alpha = if (palette.isDark) 0.24f else 0.16f),
                        contentColor = accentColor
                    )
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.user_profile_custom_tags_delete_cd),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            DottedProgressTrack(
                fraction = fraction,
                fillColor = accentColor,
                trackColor = palette.barTrack
            )

            WeightControlBar(
                weight = localWeight,
                palette = palette,
                showHeaderLabel = false,
                onWeightChange = { localWeight = snapWeight(it) },
                onWeightCommit = {
                    val snapped = snapWeight(it)
                    localWeight = snapped
                    onCommitWeight(snapped)
                }
            )
        }
    }
}

@Composable
private fun WeightControlBar(
    weight: Float,
    palette: ExpressiveProfilePalette,
    onWeightChange: (Float) -> Unit,
    onWeightCommit: (Float) -> Unit,
    showHeaderLabel: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val formatted = String.format(Locale.US, "%.1f", weight)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (showHeaderLabel) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.user_profile_custom_tags_weight_label, formatted),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                )
                Text(
                    text = "0.1× – 5.0×",
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                enabled = weight > CustomTagPreference.MIN_WEIGHT + 0.01f,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val next = snapWeight(weight - 0.1f)
                    onWeightChange(next)
                    onWeightCommit(next)
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = stringResource(R.string.user_profile_custom_tags_dec_cd),
                    tint = palette.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Slider(
                value = weight.coerceIn(CustomTagPreference.MIN_WEIGHT, CustomTagPreference.MAX_WEIGHT),
                onValueChange = { onWeightChange(snapWeight(it)) },
                onValueChangeFinished = { onWeightCommit(snapWeight(weight)) },
                valueRange = CustomTagPreference.MIN_WEIGHT..CustomTagPreference.MAX_WEIGHT,
                steps = 48,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accentStrong,
                    activeTrackColor = palette.accentStrong,
                    inactiveTrackColor = palette.barTrack
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                enabled = weight < CustomTagPreference.MAX_WEIGHT - 0.01f,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val next = snapWeight(weight + 0.1f)
                    onWeightChange(next)
                    onWeightCommit(next)
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.user_profile_custom_tags_inc_cd),
                    tint = palette.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun snapWeight(raw: Float): Float =
    ((raw * 10f).roundToInt() / 10f).coerceIn(CustomTagPreference.MIN_WEIGHT, CustomTagPreference.MAX_WEIGHT)
