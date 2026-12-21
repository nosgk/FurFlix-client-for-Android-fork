package com.furflix.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.RecommendationProfileInsight
import com.furflix.app.ui.components.ExpressiveBentoCard
import com.furflix.app.ui.components.ExpressiveProfilePalette
import com.furflix.app.ui.components.SplitCapsuleBar
import com.furflix.app.ui.components.StaggeredProfileReveal

/** Sub-page 6: Negative feedback (bounce/fatigue demotions), reversible suppressions, and hard filters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NegativeDetailPage(
    insight: RecommendationProfileInsight,
    palette: ExpressiveProfilePalette,
    onRestoreBouncedTag: (String) -> Unit,
    onRestoreBouncedArtist: (String) -> Unit,
    onRestoreAllBounced: () -> Unit,
    onUnsuppressTag: (String) -> Unit,
    onUnsuppressArtist: (String) -> Unit,
    onNavigateToFilters: () -> Unit
) {
    StaggeredProfileReveal(index = 0) {
        ExpressiveBentoCard(
            containerColor = palette.cardError,
            corner = 26.dp,
            watermarkAlignment = Alignment.CenterEnd,
            watermarkColor = palette.error.copy(alpha = 0.08f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.user_profile_neg_summary_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    text = stringResource(
                        R.string.user_profile_neg_summary_desc,
                        insight.bounceCount,
                        insight.fatiguedPostCount,
                        insight.suppressedTags.size + insight.suppressedArtists.size
                    ),
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
                if (insight.protectedBounceCount > 0) {
                    Row(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(CircleShape)
                            .background(palette.pillSoftBg)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = palette.pillSoftFg, modifier = Modifier.size(14.dp))
                        Text(
                            text = stringResource(R.string.user_profile_neg_protected_pill, insight.protectedBounceCount),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.pillSoftFg
                        )
                    }
                }
                if (insight.negativeTags.isNotEmpty() || insight.negativeArtists.isNotEmpty() || insight.bounceCount > 0) {
                    FilledTonalButton(
                        onClick = onRestoreAllBounced,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = palette.pillAccentBg,
                            contentColor = palette.pillAccentFg
                        ),
                        shape = CircleShape,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.user_profile_neg_forgive_all), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    StaggeredProfileReveal(index = 1) {
        ExpressiveBentoCard(containerColor = palette.cardMint, corner = 22.dp, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.user_profile_neg_smart_hint),
                fontSize = 12.sp,
                color = palette.textPrimary,
                lineHeight = 18.sp,
                modifier = Modifier.padding(16.dp)
            )
        }
    }

    // Auto bounce/skip negative tags & artists
    StaggeredProfileReveal(index = 2) {
        ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.user_profile_neg_auto_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                if (insight.negativeTags.isEmpty() && insight.negativeArtists.isEmpty()) {
                    Text(stringResource(R.string.user_profile_neg_empty), fontSize = 13.sp, color = palette.textSecondary)
                } else {
                    insight.negativeTags.forEach { term ->
                        RestorableNegativeRow("#${term.key}", term.normalized, palette, rawTag = term.key) { onRestoreBouncedTag(term.key) }
                    }
                    insight.negativeArtists.forEach { term ->
                        RestorableNegativeRow("@${term.key}", term.normalized, palette) { onRestoreBouncedArtist(term.key) }
                    }
                }
            }
        }
    }

    // User-suppressed tags & artists
    if (insight.suppressedTags.isNotEmpty() || insight.suppressedArtists.isNotEmpty()) {
        ExpressiveBentoCard(containerColor = palette.cardSoft, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.user_profile_neg_manual_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    insight.suppressedTags.forEach { tag ->
                        RestorableChip("#$tag", palette, rawTag = tag) { onUnsuppressTag(tag) }
                    }
                    insight.suppressedArtists.forEach { artist ->
                        RestorableChip("@$artist", palette) { onUnsuppressArtist(artist) }
                    }
                }
            }
        }
    }

    // Hard denylist bridge
    ExpressiveBentoCard(containerColor = palette.cardNeutral, corner = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.user_profile_hard_filter_title), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    stringResource(R.string.user_profile_hard_filter_desc, insight.mutedWordCount, insight.blockedArtistCount),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
            FilledTonalButton(
                onClick = onNavigateToFilters,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = palette.pillSoftBg, contentColor = palette.pillSoftFg),
                shape = CircleShape
            ) {
                Icon(Icons.Default.FilterAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.user_profile_open_filters), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun RestorableNegativeRow(
    label: String,
    fraction: Float,
    palette: ExpressiveProfilePalette,
    rawTag: String? = null,
    onRestore: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!rawTag.isNullOrBlank()) {
                com.furflix.app.ui.components.ProfileTagTranslationText(
                    rawTag = rawTag,
                    color = palette.textSecondary,
                    fontSize = 11.sp
                )
            }
            SplitCapsuleBar(fraction = fraction, fillColor = palette.error, trackColor = palette.barTrack, height = 8.dp)
        }
        TextButton(onClick = onRestore) {
            Icon(Icons.Default.Restore, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.user_profile_restore), fontSize = 12.sp, color = palette.accent)
        }
    }
}

@Composable
private fun RestorableChip(
    label: String,
    palette: ExpressiveProfilePalette,
    rawTag: String? = null,
    onRestore: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.pillMutedBg)
            .clickable(onClick = onRestore)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Column {
            Text(label, fontSize = 12.sp, color = palette.pillMutedFg)
            if (!rawTag.isNullOrBlank()) {
                com.furflix.app.ui.components.ProfileTagTranslationText(
                    rawTag = rawTag,
                    color = palette.pillMutedFg.copy(alpha = 0.78f),
                    fontSize = 10.sp
                )
            }
        }
        Icon(Icons.Default.Restore, contentDescription = stringResource(R.string.user_profile_restore), tint = palette.accent, modifier = Modifier.size(14.dp))
    }
}
