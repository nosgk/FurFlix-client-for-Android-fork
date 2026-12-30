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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.furay.app.data.model.RecommendationFeedStatus
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.liquidGlassChip
import com.furay.app.ui.screens.BrowseQuickFiltersRow
import com.furay.app.ui.screens.InlineBrowseFilters
import com.furay.app.ui.theme.ChipBackground
import com.furay.app.ui.theme.ChipBorder

/**
 * 浏览页统一顶部头组件：
 * - 顶层分段切换「猜你喜欢」/「关注」/「最新发布」；
 * - 「猜你喜欢」模式下展示精简本地兴趣画像状态条与一键「换一批」刷新按钮；
 * - 三个栏目统一挂载与搜索页同源的快捷筛选行与可展开高级筛选面板（未登录的「关注」登录态除外）；
 * - 承接离线缓存恢复提示条。
 */
@Composable
fun BrowseRecommendationHeader(
    mode: BrowseFeedMode,
    status: RecommendationFeedStatus,
    isLoading: Boolean,
    restoredFromCache: Boolean,
    onModeChange: (BrowseFeedMode) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    browseFilters: SearchFilters = SearchFilters(),
    nsfwEnabled: Boolean = true,
    currentBrowsePage: Int = 1,
    showFilterBar: Boolean = true,
    isBrowseFilterPanelOpen: Boolean = false,
    onToggleBrowseFilterPanel: (() -> Unit)? = null,
    onBrowseFiltersChange: ((SearchFilters) -> Unit)? = null,
    onResetBrowseFilters: (() -> Unit)? = null
) {
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val forYouLabel = stringResource(R.string.browse_mode_for_you)
    val followingLabel = stringResource(R.string.browse_mode_following)
    val latestAllLabel = stringResource(R.string.browse_mode_all)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                        .clickable(enabled = !isLoading, onClick = onRefresh)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_recommendations),
                        tint = if (isLoading) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = stringResource(R.string.cd_refresh_recommendations),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isLoading) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showFilterBar && onBrowseFiltersChange != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BrowseQuickFiltersRow(
                    mode = mode,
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
                        mode = mode,
                        filters = browseFilters,
                        nsfwEnabled = nsfwEnabled,
                        currentPage = currentBrowsePage,
                        onApply = { applied ->
                            onBrowseFiltersChange?.invoke(applied)
                            if (isBrowseFilterPanelOpen) onToggleBrowseFilterPanel?.invoke()
                        },
                        onSwitchToLatest = {
                            if (isBrowseFilterPanelOpen) onToggleBrowseFilterPanel?.invoke()
                            onModeChange(BrowseFeedMode.ALL)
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
}
