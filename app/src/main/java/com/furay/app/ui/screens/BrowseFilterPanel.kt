package com.furay.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.furay.app.R
import com.furay.app.data.model.BrowseFeedMode
import com.furay.app.data.model.SearchFilters
import com.furay.app.ui.glass.LocalLiquidGlassConfig
import com.furay.app.ui.glass.LocalLiquidGlassStyle
import com.furay.app.ui.glass.liquidGlassCard
import com.furay.app.ui.theme.BorderDark
import com.furay.app.ui.theme.CardBackground
import com.furay.app.ui.theme.SubtleGray

/**
 * 浏览页高级筛选面板（复用 Search 同源 `SharedFilterSections.kt`）：
 * - 自然高度布局（无 `.weight()`，杜绝 LazyGrid header 折叠空白），外层列表顺滑滚动无嵌套冲突；
 * - 宽屏（>= 600dp，如平板/横屏）自动切换平衡双栏排版，一眼看全所有维度；
 * - 适配全部三栏目（「猜你喜欢」/「关注」/「最新发布」），并按栏目展示 100% 真实生效的筛选项。
 */
@Composable
fun InlineBrowseFilters(
    mode: BrowseFeedMode,
    filters: SearchFilters,
    nsfwEnabled: Boolean,
    currentPage: Int,
    onApply: (SearchFilters) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchToLatest: (() -> Unit)? = null
) {
    val cleanInitial = remember(filters, nsfwEnabled) { filters.toBrowseFilters(nsfwEnabled) }
    var draft by remember(cleanInitial) { mutableStateOf(cleanInitial) }
    val isFollowing = mode == BrowseFeedMode.FOLLOWING
    val activeCount = draft.browseFilterCount(nsfwEnabled, mode)
    val hasChanges = draft != cleanInitial
    val hasAnyRating = draft.ratingGeneral ||
        (nsfwEnabled && (draft.ratingMature || draft.ratingAdult))

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.toast_browse_link_copied)
    val dividerColor = if (glassEnabled) Color.White.copy(alpha = 0.09f) else BorderDark

    Surface(
        modifier = modifier
            .fillMaxWidth()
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
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // ── 面板顶栏 ─────────────────────────────────────────────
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
                        if (mode == BrowseFeedMode.ALL) {
                            IconButton(
                                onClick = {
                                    val url = draft.toFaBrowseShareUrl(currentPage)
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("FA browse", url))
                                    Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Link,
                                    contentDescription = stringResource(R.string.cd_copy_browse_link),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = { draft = SearchFilters.defaultBrowseFilters(nsfwEnabled) },
                            enabled = activeCount > 0 || draft.hasBrowseMetadataFilters,
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.search_clear_all),
                                color = if (activeCount > 0 || draft.hasBrowseMetadataFilters) SubtleGray
                                else SubtleGray.copy(alpha = 0.4f),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                HorizontalDivider(color = dividerColor, thickness = 1.dp)

                // ── 「关注」动态元数据说明提示条 ──────────────────────────
                if (isFollowing) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.browse_filter_following_scope_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (draft.hasBrowseMetadataFilters && onSwitchToLatest != null) {
                                TextButton(
                                    onClick = onSwitchToLatest,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.browse_filter_switch_to_latest),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // ── 主体筛选区（宽屏双栏 / 窄屏单栏，自然高度零裁切）──────
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (isFollowing) {
                            Column(modifier = Modifier.weight(1f)) {
                                SortCriteriaFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    includeRelevancy = false
                                )
                                RatingFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    nsfwEnabled = nsfwEnabled,
                                    enforceSfwLock = true
                                )
                                PerPageFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    showDivider = false
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                ContentTypeFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it }
                                )
                                TimeRangeFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    showDivider = false
                                )
                            }
                        } else {
                            Column(modifier = Modifier.weight(1f)) {
                                UploadTypeFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it }
                                )
                                GenderFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it }
                                )
                                SortCriteriaFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    includeRelevancy = true,
                                    showDivider = false
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                RatingFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    nsfwEnabled = nsfwEnabled,
                                    enforceSfwLock = true
                                )
                                ContentTypeFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it }
                                )
                                TimeRangeFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it }
                                )
                                PerPageFilterSection(
                                    filters = draft,
                                    onFiltersChanged = { draft = it },
                                    showDivider = false
                                )
                            }
                        }
                    }
                } else {
                    if (!isFollowing) {
                        UploadTypeFilterSection(
                            filters = draft,
                            onFiltersChanged = { draft = it }
                        )
                        GenderFilterSection(
                            filters = draft,
                            onFiltersChanged = { draft = it }
                        )
                    }
                    SortCriteriaFilterSection(
                        filters = draft,
                        onFiltersChanged = { draft = it },
                        includeRelevancy = !isFollowing
                    )
                    RatingFilterSection(
                        filters = draft,
                        onFiltersChanged = { draft = it },
                        nsfwEnabled = nsfwEnabled,
                        enforceSfwLock = true
                    )
                    ContentTypeFilterSection(
                        filters = draft,
                        onFiltersChanged = { draft = it }
                    )
                    TimeRangeFilterSection(
                        filters = draft,
                        onFiltersChanged = { draft = it }
                    )
                    PerPageFilterSection(
                        filters = draft,
                        onFiltersChanged = { draft = it },
                        showDivider = false
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = dividerColor, thickness = 1.dp)
                Spacer(modifier = Modifier.height(10.dp))

                // ── 底部操作栏：状态提示 + 取消 + 应用 / 完成 ────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (activeCount > 0) {
                            stringResource(R.string.browse_filter_active_summary, activeCount)
                        } else {
                            stringResource(R.string.browse_filter_default_summary)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasChanges) MaterialTheme.colorScheme.primary else SubtleGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                color = SubtleGray
                            )
                        }
                        Button(
                            onClick = {
                                if (hasChanges) onApply(draft) else onDismiss()
                            },
                            enabled = hasAnyRating,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (hasChanges) R.string.action_apply else R.string.browse_filter_done
                                ),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
