package com.furflix.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidFrostedSurface
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furflix.app.R
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.FavoritesSearchState
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.SubtleGray

/**
 * 收藏夹 / 浏览记录共用的检索筛选组件：
 * - 浏览记录为纯本地数据，仅在本地列表做即时筛选；
 * - 收藏夹通过可选的 [traversalState] 接入 [com.furflix.app.data.remote.FavoritesSearchEngine]，
 *   自动跨游标分页遍历全部收藏并实时汇报扫描进度与命中数。
 */

enum class SubmissionSortOrder { TIME_DESC, TIME_ASC, TITLE_ASC }

enum class SubmissionTypeGroup { ALL, IMAGE, VIDEO, TEXT, MUSIC, FLASH, DOCUMENT, OTHER }

data class SubmissionFilterState(
    val query: String = "",
    val type: SubmissionTypeGroup = SubmissionTypeGroup.ALL,
    val sort: SubmissionSortOrder = SubmissionSortOrder.TIME_DESC
)

private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif", "heic")
private val AUDIO_EXTS = setOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "mid", "midi")
private val DOC_EXTS = setOf("pdf", "doc", "docx", "rtf", "odt")
private val QUERY_SPLIT_RE = Regex("""\s+""")

/** 类型分组：FA 的 t-* class（fileType）与文件扩展名取并集判断，两者任一命中即可。 */
fun typeGroupOf(sub: Submission): SubmissionTypeGroup {
    val type = sub.fileType.lowercase()
    val ext = sub.fileExt.lowercase()
    return when {
        type == "video" || sub.embedUrl.isNotBlank() -> SubmissionTypeGroup.VIDEO
        type == "music" || ext in AUDIO_EXTS -> SubmissionTypeGroup.MUSIC
        type == "flash" || ext == "swf" -> SubmissionTypeGroup.FLASH
        type == "story" || type == "poetry" || type == "text" || ext == "txt" ->
            SubmissionTypeGroup.TEXT
        ext in DOC_EXTS -> SubmissionTypeGroup.DOCUMENT
        type == "image" || ext in IMAGE_EXTS -> SubmissionTypeGroup.IMAGE
        else -> SubmissionTypeGroup.OTHER
    }
}

/**
 * 关键词（支持空格分词 AND 匹配标题/作者昵称/作者用户名/作品 ID）+ 类型筛选 + 排序。
 * 空白关键词与 ALL 类型原样通过。
 */
fun applySubmissionFilter(
    items: List<Submission>,
    state: SubmissionFilterState
): List<Submission> {
    val tokens = state.query.trim().lowercase().split(QUERY_SPLIT_RE).filter { it.isNotEmpty() }
    val byKeyword = if (tokens.isEmpty()) {
        items
    } else {
        items.filter { sub ->
            val titleL = sub.title.lowercase()
            val authorL = sub.author.lowercase()
            val usernameL = sub.authorUsername.lowercase()
            val idL = sub.id.lowercase()
            tokens.all { token ->
                titleL.contains(token) ||
                    authorL.contains(token) ||
                    usernameL.contains(token) ||
                    idL.contains(token)
            }
        }
    }
    val byType = if (state.type == SubmissionTypeGroup.ALL) {
        byKeyword
    } else {
        byKeyword.filter { typeGroupOf(it) == state.type }
    }
    return when (state.sort) {
        SubmissionSortOrder.TIME_DESC -> byType
        SubmissionSortOrder.TIME_ASC -> byType.asReversed()
        SubmissionSortOrder.TITLE_ASC -> byType.sortedBy { it.title.lowercase() }
    }
}

@StringRes
private fun typeLabelRes(group: SubmissionTypeGroup): Int = when (group) {
    SubmissionTypeGroup.ALL -> R.string.list_filter_type_all
    SubmissionTypeGroup.IMAGE -> R.string.list_filter_type_image
    SubmissionTypeGroup.VIDEO -> R.string.list_filter_type_video
    SubmissionTypeGroup.TEXT -> R.string.list_filter_type_text
    SubmissionTypeGroup.MUSIC -> R.string.list_filter_type_music
    SubmissionTypeGroup.FLASH -> R.string.list_filter_type_flash
    SubmissionTypeGroup.DOCUMENT -> R.string.list_filter_type_document
    SubmissionTypeGroup.OTHER -> R.string.list_filter_type_other
}

@StringRes
private fun sortLabelRes(order: SubmissionSortOrder): Int = when (order) {
    SubmissionSortOrder.TIME_DESC -> R.string.list_filter_sort_time_desc
    SubmissionSortOrder.TIME_ASC -> R.string.list_filter_sort_time_asc
    SubmissionSortOrder.TITLE_ASC -> R.string.list_filter_sort_title
}

/** 关键词输入 + 类型/排序下拉 + 命中数量 + 可选全页遍历状态条。 */
@Composable
fun SubmissionFilterBar(
    state: SubmissionFilterState,
    onStateChange: (SubmissionFilterState) -> Unit,
    resultCount: Int,
    modifier: Modifier = Modifier,
    placeholderText: String? = null,
    traversalState: FavoritesSearchState? = null,
    onSearchSubmit: (() -> Unit)? = null,
    onStopScan: (() -> Unit)? = null,
    onContinueScan: (() -> Unit)? = null,
    onRetryScan: (() -> Unit)? = null
) {
    var typeMenuOpen by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current
    val view = LocalView.current

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (glassEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidFrostedSurface(
                        shape = CircleShape,
                        baseAlpha = 0.56f,
                        sheenAlpha = 0.09f
                    )
            ) {
                TextField(
                    value = state.query,
                    onValueChange = { onStateChange(state.copy(query = it)) },
                    placeholder = {
                        Text(
                            placeholderText ?: stringResource(R.string.list_filter_search_hint),
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onStateChange(state.copy(query = "")) }) {
                                Icon(Icons.Default.Clear, contentDescription = null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            onSearchSubmit?.invoke()
                        }
                    ),
                    textStyle = LocalTextStyle.current.copy(fontSize = 14.sp, color = Color.White),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            OutlinedTextField(
                value = state.query,
                onValueChange = { onStateChange(state.copy(query = it)) },
                placeholder = {
                    Text(
                        placeholderText ?: stringResource(R.string.list_filter_search_hint),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onStateChange(state.copy(query = "")) }) {
                            Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        onSearchSubmit?.invoke()
                    }
                ),
                textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(if (glassEnabled) 8.dp else 4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (glassEnabled) 8.dp else 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box {
                if (glassEnabled) {
                    val typeInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .liquidPressFeedback(typeInteraction, pressedScale = 0.95f)
                            .liquidGlassChip(selected = state.type != SubmissionTypeGroup.ALL)
                            .clickable(
                                interactionSource = typeInteraction,
                                indication = null,
                                onClick = {
                                    performGlassClick(view)
                                    typeMenuOpen = true
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(typeLabelRes(state.type)), fontSize = 12.sp, color = Color.White)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    TextButton(
                        onClick = { typeMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(stringResource(typeLabelRes(state.type)), fontSize = 12.sp)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                DropdownMenu(
                    expanded = typeMenuOpen,
                    onDismissRequest = { typeMenuOpen = false },
                    containerColor = if (glassEnabled) Color(0xEE141924) else MaterialTheme.colorScheme.surface,
                    border = if (glassEnabled) BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)) else null
                ) {
                    SubmissionTypeGroup.entries.forEach { group ->
                        DropdownMenuItem(
                            text = { Text(stringResource(typeLabelRes(group))) },
                            onClick = {
                                onStateChange(state.copy(type = group))
                                typeMenuOpen = false
                            }
                        )
                    }
                }
            }
            Box {
                if (glassEnabled) {
                    val sortInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .liquidPressFeedback(sortInteraction, pressedScale = 0.95f)
                            .liquidGlassChip(selected = state.sort != SubmissionSortOrder.TIME_DESC)
                            .clickable(
                                interactionSource = sortInteraction,
                                indication = null,
                                onClick = {
                                    performGlassClick(view)
                                    sortMenuOpen = true
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(sortLabelRes(state.sort)), fontSize = 12.sp, color = Color.White)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    TextButton(
                        onClick = { sortMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(stringResource(sortLabelRes(state.sort)), fontSize = 12.sp)
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                DropdownMenu(
                    expanded = sortMenuOpen,
                    onDismissRequest = { sortMenuOpen = false },
                    containerColor = if (glassEnabled) Color(0xEE141924) else MaterialTheme.colorScheme.surface,
                    border = if (glassEnabled) BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)) else null
                ) {
                    SubmissionSortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sortLabelRes(order))) },
                            onClick = {
                                onStateChange(state.copy(sort = order))
                                sortMenuOpen = false
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.list_filter_count, resultCount),
                fontSize = 11.sp,
                color = SubtleGray
            )
        }

        if (traversalState != null && traversalState.active) {
            Spacer(Modifier.height(6.dp))
            val statusShape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(14.dp) else 10.dp)
            Surface(
                shape = statusShape,
                color = if (glassEnabled) Color.Transparent else DarkSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (glassEnabled) Modifier.liquidFrostedSurface(shape = statusShape, baseAlpha = 0.56f) else Modifier
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        traversalState.isScanning -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        traversalState.error != null -> {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        !traversalState.hasMorePages -> {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        else -> {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = SubtleGray,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val statusMsg = when {
                        traversalState.isScanning -> stringResource(
                            R.string.fav_search_scanning,
                            traversalState.scannedPages,
                            traversalState.scannedItems,
                            traversalState.matches.size
                        )
                        traversalState.error != null -> stringResource(
                            R.string.fav_search_interrupted,
                            traversalState.scannedPages,
                            traversalState.matches.size
                        )
                        traversalState.hasMorePages -> stringResource(
                            R.string.fav_search_paused,
                            traversalState.scannedPages,
                            traversalState.scannedItems,
                            traversalState.matches.size
                        )
                        else -> stringResource(
                            R.string.fav_search_complete,
                            traversalState.scannedPages,
                            traversalState.scannedItems,
                            traversalState.matches.size
                        )
                    }
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = SubtleGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    when {
                        traversalState.isScanning && onStopScan != null -> {
                            TextButton(
                                onClick = onStopScan,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(stringResource(R.string.fav_search_stop), fontSize = 12.sp)
                            }
                        }
                        traversalState.error != null && onRetryScan != null -> {
                            TextButton(
                                onClick = onRetryScan,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(stringResource(R.string.action_retry), fontSize = 12.sp)
                            }
                        }
                        traversalState.hasMorePages && onContinueScan != null -> {
                            TextButton(
                                onClick = onContinueScan,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(stringResource(R.string.fav_search_continue), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
