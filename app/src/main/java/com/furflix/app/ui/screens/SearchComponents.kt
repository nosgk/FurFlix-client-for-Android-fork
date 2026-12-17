package com.furflix.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.furflix.app.R
import com.furflix.app.data.FA_ART_TYPES
import com.furflix.app.data.FA_CATEGORIES
import com.furflix.app.data.model.SearchFilters
import com.furflix.app.data.model.SearchResultView
import com.furflix.app.data.model.addTagToken
import com.furflix.app.data.model.toggleTagExclusion
import com.furflix.app.data.remote.FaLink
import com.furflix.app.data.remote.parseSearchDirectTarget
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.LocalLiquidGlassStyle
import com.furflix.app.ui.glass.liquidFrostedSurface
import com.furflix.app.ui.glass.liquidGlassChip
import com.furflix.app.ui.glass.liquidPressFeedback
import com.furflix.app.ui.glass.performGlassClick
import com.furflix.app.ui.theme.BorderDark
import com.furflix.app.ui.theme.CardBackground
import com.furflix.app.ui.theme.DarkSurface
import com.furflix.app.ui.theme.DarkSurfaceVariant
import com.furflix.app.ui.theme.MutedText
import com.furflix.app.ui.theme.SubtleGray

/**
 * 搜索模块共享组件：SearchBar / 快捷筛选行 / 多维复合筛选面板。
 * 首页搜索 tab 与标签搜索页（TagSearchScreen）两处挂载同一套，
 * 改动时务必两侧联检（下拉刷新、多选、滚动源各自独立）。
 */

/**
 * 搜索框草稿（框内文本 + 标签 chips）的持有者：托管在 ViewModel 中，
 * 切 tab / 顶栏随滚动收起 / 进详情返回 / 点最近搜索与预设时草稿全程存活，不再无故清空。
 */
class SearchBarDraftState {
    var text: String by mutableStateOf("")
    var tags: List<String> by mutableStateOf(emptyList())

    fun clear() {
        text = ""
        tags = emptyList()
    }

    /** 将完整搜索串（如 `wolf @keywords blue !feral`）同步还原到输入框文本与标签 chips。 */
    fun syncFromQuery(rawQuery: String) {
        val trimmed = rawQuery.trim()
        val match = KEYWORDS_GROUP_RE.find(trimmed)
        if (match != null) {
            text = trimmed.substring(0, match.range.first).trim()
            tags = match.groupValues[1].trim()
                .split(WHITESPACE_RE)
                .filter { it.isNotEmpty() }
                .distinct()
        } else {
            text = trimmed
            tags = emptyList()
        }
    }

    companion object {
        private val KEYWORDS_GROUP_RE = Regex("""(?:^|\s)@keywords\s+(.+)$""", RegexOption.IGNORE_CASE)
        private val WHITESPACE_RE = Regex("""\s+""")
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SearchBar(
    query: String = "",
    onSearch: (String) -> Unit,
    onFilterClick: () -> Unit = {},
    activeFilterCount: Int = 0,
    isFilterOpen: Boolean = false,
    tagSuggestions: List<String> = emptyList(),
    onTypingWordChanged: (String) -> Unit = {},
    /** 外置草稿：传入后框内文本/标签托管在 ViewModel，组合移除/切页不再清空输入 */
    draft: SearchBarDraftState? = null
) {
    var localTags by remember { mutableStateOf(emptyList<String>()) }
    var localText by remember { mutableStateOf("") }
    fun curTags(): List<String> = draft?.tags ?: localTags
    fun curText(): String = draft?.text ?: localText
    fun setTags(v: List<String>) { if (draft != null) draft.tags = v else localTags = v }
    fun setText(v: String) { if (draft != null) draft.text = v else localText = v }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val directTarget = remember(curText(), curTags()) {
        if (curTags().isEmpty()) parseSearchDirectTarget(curText()) else null
    }

    fun submitCurrentQuery() {
        val trimmedInput = curText().trim()
        if (curTags().isEmpty() && parseSearchDirectTarget(trimmedInput) != null) {
            onSearch(trimmedInput)
            onTypingWordChanged("")
            keyboardController?.hide()
            return
        }
        var finalText = trimmedInput
        var updatedTags = curTags()
        val lastWord = finalText.split(" ").lastOrNull()
        if (lastWord != null && lastWord.startsWith("#") && lastWord.length > 1) {
            updatedTags = addTagToken(updatedTags, lastWord.removePrefix("#"))
            setTags(updatedTags)
            finalText = finalText.substringBeforeLast(lastWord).trim()
        }
        val finalQuery = buildString {
            append(finalText)
            if (updatedTags.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                append("@keywords ")
                append(updatedTags.joinToString(" "))
            }
        }
        if (finalQuery.isNotBlank()) {
            setText(finalText)
            onSearch(finalQuery.trim())
            onTypingWordChanged("")
            keyboardController?.hide()
        }
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val glassStyle = LocalLiquidGlassStyle.current

    Column(modifier = Modifier.fillMaxWidth()) {
        val barCorner = if (glassEnabled) glassStyle.scaledCorner(22.dp) else 16.dp
        val barShape = RoundedCornerShape(barCorner)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
                .then(
                    if (glassEnabled) {
                        Modifier.liquidFrostedSurface(
                            shape = barShape,
                            baseAlpha = 0.60f,
                            sheenAlpha = 0.10f
                        )
                    } else {
                        Modifier
                    }
                ),
            shape = barShape,
            color = if (glassEnabled) Color.Transparent else CardBackground,
            border = if (glassEnabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            shadowElevation = if (glassEnabled) 0.dp else 6.dp,
            tonalElevation = if (glassEnabled) 0.dp else 4.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { submitCurrentQuery() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = stringResource(R.string.nav_tab_search),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        TextField(
                            value = curText(),
                            onValueChange = { newText ->
                                val commitWord = if (newText.endsWith(" ")) {
                                    val words = newText.trimEnd().split(" ")
                                    val lastWord = words.lastOrNull()
                                    lastWord != null && lastWord.startsWith("#") && lastWord.length > 1
                                } else false
                                if (commitWord) {
                                    val words = newText.trimEnd().split(" ")
                                    val lastWord = words.last()
                                    setTags(addTagToken(curTags(), lastWord.removePrefix("#")))
                                    setText(words.dropLast(1).joinToString(" ").let { if (it.isNotEmpty()) "$it " else "" })
                                    onTypingWordChanged("")
                                    return@TextField
                                }
                                setText(newText)

                                if (curTags().isEmpty() && parseSearchDirectTarget(newText) != null) {
                                    onTypingWordChanged("")
                                } else {
                                    val currentWord = newText.split(" ").lastOrNull() ?: ""
                                    if (currentWord.startsWith("#")) {
                                        onTypingWordChanged(currentWord.removePrefix("#"))
                                    } else {
                                        onTypingWordChanged(currentWord)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        event.key == Key.Backspace &&
                                        curText().isEmpty() && curTags().isNotEmpty()
                                    ) {
                                        setTags(curTags().dropLast(1))
                                        true
                                    } else {
                                        false
                                    }
                                },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitCurrentQuery() }),
                            placeholder = {
                                Text(
                                    stringResource(R.string.search_hint),
                                    color = MutedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1
                                )
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                                cursorColor = MaterialTheme.colorScheme.primary
                            )
                        )

                        DropdownMenu(
                            expanded = directTarget == null && tagSuggestions.isNotEmpty(),
                            onDismissRequest = { onTypingWordChanged("") },
                            properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                            shape = RoundedCornerShape(if (glassEnabled) 14.dp else 4.dp),
                            containerColor = if (glassEnabled) Color(0xEE141924) else DarkSurfaceVariant,
                            border = BorderStroke(1.dp, if (glassEnabled) Color.White.copy(alpha = 0.16f) else BorderDark),
                            modifier = Modifier.heightIn(max = 250.dp)
                        ) {
                            tagSuggestions.forEach { suggestion ->
                                DropdownMenuItem(
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    text = {
                                        Surface(
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                        ) {
                                            Text(
                                                "#$suggestion",
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                color = DarkSurface,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    },
                                    onClick = {
                                        setTags(addTagToken(curTags(), suggestion))
                                        val words = curText().split(" ").toMutableList()
                                        if (words.isNotEmpty()) {
                                            words.removeAt(words.lastIndex)
                                        }
                                        setText(words.joinToString(" ") + if (words.isNotEmpty()) " " else "")
                                        onTypingWordChanged("")
                                    }
                                )
                            }
                        }
                    }

                    if (curText().isNotEmpty() || curTags().isNotEmpty()) {
                        IconButton(
                            onClick = {
                                setText("")
                                setTags(emptyList())
                                onTypingWordChanged("")
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = MutedText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box {
                        IconButton(onClick = onFilterClick, modifier = Modifier.size(36.dp)) {
                            Icon(
                                if (isFilterOpen) Icons.Default.KeyboardArrowUp else Icons.Default.FilterList,
                                contentDescription = stringResource(R.string.cd_filters),
                                tint = if (activeFilterCount > 0 || isFilterOpen) MaterialTheme.colorScheme.primary else MutedText
                            )
                        }
                        if (activeFilterCount > 0) {
                            Surface(
                                modifier = Modifier
                                    .size(18.dp)
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = activeFilterCount.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DarkSurface,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // 标签 chips 独立折行展示在搜索框底部，不再与输入框挤在同一横滚行内
                if (curTags().isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        curTags().forEach { tag ->
                            val excluded = tag.startsWith("!")
                            Surface(
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                                color = if (excluded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clickable { setTags(toggleTagExclusion(curTags(), tag)) }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${tag.removePrefix("!")}",
                                        color = DarkSurface,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = if (excluded) TextDecoration.LineThrough else null
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.cd_remove),
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { setTags(curTags() - tag) },
                                        tint = DarkSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 数字作品 ID / @作者ID / FA 链接直达提示条
        if (directTarget != null) {
            val (icon, titleText, subtitleText) = when (directTarget) {
                is FaLink.Submission -> Triple(
                    Icons.Default.Tag,
                    stringResource(R.string.search_direct_jump_post, directTarget.id),
                    "furaffinity.net/view/${directTarget.id}/"
                )
                is FaLink.User -> Triple(
                    Icons.Default.Person,
                    stringResource(R.string.search_direct_jump_user, directTarget.username),
                    "furaffinity.net/user/${directTarget.username}/"
                )
                else -> Triple(
                    Icons.Default.Link,
                    stringResource(R.string.search_direct_jump_link),
                    curText().trim()
                )
            }
            val directShape = RoundedCornerShape(if (glassEnabled) glassStyle.scaledCorner(16.dp) else 12.dp)
            Surface(
                onClick = { submitCurrentQuery() },
                shape = directShape,
                color = if (glassEnabled) Color.Transparent else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = if (glassEnabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 6.dp)
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidFrostedSurface(
                                shape = directShape,
                                accentTint = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Modifier
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = SubtleGray,
                            maxLines = 1
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/** 搜索结果视图切换的图标映射（紧凑→瀑布流→大图→列表循环）。 */
fun searchViewIcon(view: SearchResultView) = when (view) {
    SearchResultView.COMPACT -> Icons.Default.Apps
    SearchResultView.MASONRY -> Icons.Default.Dashboard
    SearchResultView.LARGE -> Icons.Default.Image
    SearchResultView.LIST -> Icons.AutoMirrored.Filled.List
}

fun searchViewLabel(view: SearchResultView): Int = when (view) {
    SearchResultView.COMPACT -> R.string.cd_search_view_compact
    SearchResultView.MASONRY -> R.string.cd_search_view_masonry
    SearchResultView.LARGE -> R.string.cd_search_view_large
    SearchResultView.LIST -> R.string.cd_search_view_list
}

/**
 * 常驻快捷筛选行：分类 / 类型 / 排序（三高下拉）+ 结果视图切换按钮。
 * 排序合并 FA 的 order-by × order-direction 为四个人性化选项。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun InlineFiltersRow(
    filters: SearchFilters,
    onFilterChange: (SearchFilters) -> Unit,
    searchView: SearchResultView,
    onToggleSearchView: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        InlineDropdown(
            label = FA_CATEGORIES.firstOrNull { it.first == filters.category }?.second ?: "All",
            isDefault = filters.category == 0,
            options = FA_CATEGORIES,
            onSelect = { onFilterChange(filters.copy(category = it)) },
            modifier = Modifier.weight(1f)
        )
        InlineDropdown(
            label = FA_ART_TYPES.firstOrNull { it.first == filters.artType }?.second ?: "All",
            isDefault = filters.artType == 0,
            options = FA_ART_TYPES,
            onSelect = { onFilterChange(filters.copy(artType = it)) },
            modifier = Modifier.weight(1f)
        )
        InlineTextDropdown(
            label = stringResource(filters.sortPresetLabel()),
            isDefault = filters.orderBy == "date" && filters.orderDirection == "desc",
            options = listOf(
                "date_desc" to stringResource(R.string.filter_sort_recent),
                "date_asc" to stringResource(R.string.filter_sort_oldest),
                "relevancy" to stringResource(R.string.filter_sort_relevancy),
                "popularity" to stringResource(R.string.filter_sort_popular)
            ),
            onSelect = { preset ->
                when (preset) {
                    "date_asc" -> onFilterChange(filters.copy(orderBy = "date", orderDirection = "asc"))
                    "relevancy" -> onFilterChange(filters.copy(orderBy = "relevancy", orderDirection = "desc"))
                    "popularity" -> onFilterChange(filters.copy(orderBy = "popularity", orderDirection = "desc"))
                    else -> onFilterChange(filters.copy(orderBy = "date", orderDirection = "desc"))
                }
            },
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onToggleSearchView,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                searchViewIcon(searchView),
                contentDescription = stringResource(searchViewLabel(searchView)),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun SearchFilters.sortPresetLabel(): Int = when {
    orderBy == "relevancy" -> R.string.filter_sort_relevancy
    orderBy == "popularity" -> R.string.filter_sort_popular
    orderDirection == "asc" -> R.string.filter_sort_oldest
    else -> R.string.filter_sort_recent
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun InlineDropdown(
    label: String,
    isDefault: Boolean,
    options: List<Pair<Int, String>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    Box(modifier = modifier) {
        if (glassEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidPressFeedback(interactionSource, pressedScale = 0.96f)
                    .liquidGlassChip(selected = !isDefault, shape = CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            performGlassClick(view)
                            expanded = true
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDefault) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = if (isDefault) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else {
            Surface(
                onClick = { expanded = true },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                color = DarkSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (isDefault) BorderDark else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = if (glassEnabled) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (glassEnabled) Color.White.copy(alpha = 0.16f) else BorderDark)
        ) {
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            name,
                            color = if (value == 0 && options[0].first == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { onSelect(value); expanded = false }
                )
            }
        }
    }
}

/** 字符串值版下拉（排序合并选项用）。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun InlineTextDropdown(
    label: String,
    isDefault: Boolean,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    Box(modifier = modifier) {
        if (glassEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidPressFeedback(interactionSource, pressedScale = 0.96f)
                    .liquidGlassChip(selected = !isDefault, shape = CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            performGlassClick(view)
                            expanded = true
                        }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDefault) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = if (isDefault) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else {
            Surface(
                onClick = { expanded = true },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                color = DarkSurfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (isDefault) BorderDark else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = if (isDefault) MutedText else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = if (glassEnabled) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (glassEnabled) Color.White.copy(alpha = 0.16f) else BorderDark)
        ) {
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            name,
                            color = if (name == label) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { onSelect(value); expanded = false }
                )
            }
        }
    }
}

/**
 * 带过滤输入的行内下拉：长列表（物种 398 项）先键入缩小范围再点选，
 * 空查询时截断展示前 80 项避免一次性组合。
 */
@Composable
fun SearchableFilterDropdownRow(
    title: String,
    currentValueLabel: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true; query = "" }
                .padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(currentValueLabel, style = MaterialTheme.typography.bodyMedium, color = MutedText, maxLines = 1)
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MutedText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        val menuGlass = com.furflix.app.ui.glass.LocalLiquidGlassConfig.current.enabled
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false; query = "" },
            shape = RoundedCornerShape(if (menuGlass) 14.dp else 4.dp),
            containerColor = if (menuGlass) Color(0xEE141924) else DarkSurfaceVariant,
            border = BorderStroke(1.dp, if (menuGlass) Color.White.copy(alpha = 0.16f) else BorderDark),
            modifier = Modifier.fillMaxWidth(0.75f)
        ) {
            val filtered = remember(query, options) {
                val trimmed = query.trim()
                if (trimmed.isEmpty()) {
                    options.take(80)
                } else {
                    options.filter { it.second.contains(trimmed, ignoreCase = true) }.take(100)
                }
            }
            DropdownMenuItem(
                text = {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        placeholder = { Text(stringResource(R.string.filter_species_search), style = MaterialTheme.typography.bodySmall, color = MutedText) },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                onClick = {}
            )
            filtered.forEach { (value, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            color = if (label == currentValueLabel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { onSelect(value); expanded = false; query = "" }
                )
            }
            if (filtered.size < options.size) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.filter_species_narrow),
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedText
                        )
                    },
                    onClick = {}
                )
            }
        }
        androidx.compose.material3.HorizontalDivider(color = BorderDark, thickness = 1.dp)
    }
}

/** 千分位计数展示（与 FA 站点数字口径一致）。 */
private fun formatSearchCount(count: Long): String =
    java.text.DecimalFormat("#,###").format(count)

/**
 * 服务端检索统计条（FA /search/ #query-stats 的镜像）：
 * 逐词命中（点击重搜该词）+ 结果区间 + 耗时。[visible] 为 true 且有数据才渲染，
 * 首页搜索 tab 传 hasSearched（搜索后常驻，不随搜索栏收起），标签搜索页恒传 true。
 */
@Composable
fun QueryStatsBar(
    stats: com.furflix.app.data.model.SearchQueryStats?,
    visible: Boolean,
    onTermClick: (String) -> Unit = {}
) {
    if (!visible || stats == null) return
    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        stats.perTerm.forEach { (term, count) ->
            Box(
                modifier = Modifier
                    .then(
                        if (glassEnabled) {
                            Modifier.liquidGlassChip()
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(DarkSurfaceVariant)
                        }
                    )
                    .clickable { onTermClick(term) }
            ) {
                Text(
                    text = stringResource(R.string.search_stats_found_in, term, formatSearchCount(count)),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        if (stats.hasTotal) {
            Box(
                modifier = if (glassEnabled) {
                    Modifier.liquidGlassChip(selected = true)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                }
            ) {
                Text(
                    text = buildString {
                        append(
                            stringResource(
                                R.string.search_stats_range,
                                stats.shownFrom ?: 0,
                                stats.shownTo ?: 0,
                                formatSearchCount(stats.totalResults ?: 0)
                            )
                        )
                        stats.elapsedSeconds?.let {
                            append(" · ")
                            append(stringResource(R.string.search_stats_time, it))
                        }
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
