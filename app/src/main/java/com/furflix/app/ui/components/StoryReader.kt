package com.furflix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.furflix.app.R
import com.furflix.app.data.model.Submission
import com.furflix.app.translate.data.StoryGranularity
import com.furflix.app.translate.data.TranslationCategory
import com.furflix.app.translate.data.TranslationDisplayMode
import com.furflix.app.translate.data.TranslationPriority
import com.furflix.app.translate.data.TranslationSettings
import com.furflix.app.translate.data.TranslationUiPrefs
import com.furflix.app.translate.ui.LocalTranslationActive
import com.furflix.app.translate.ui.TranslationEntry
import com.furflix.app.translate.ui.TranslationUiState
import com.furflix.app.translate.ui.rememberTranslationPrefs
import com.furflix.app.translate.ui.translationErrorText
import com.furflix.app.ui.glass.LocalLiquidGlassConfig
import com.furflix.app.ui.glass.liquidGlassCard
import com.furflix.app.ui.theme.BorderDark
import com.furflix.app.ui.theme.CardBackground
import com.furflix.app.ui.theme.MutedText
import com.furflix.app.ui.theme.SubtleGray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 小说(.txt)正文阅读器：段落式排版 + 可选全文翻译。
 * 送翻单元按设置切分（整段/整句，设置→翻译可改，页内也可快切）；
 * 展示跟随"简介"类别的双语/仅译文方式逐段渲染。
 * 全文翻译为手动触发——整本小说动辄上百请求，不适合自动。
 */
@Composable
fun StoryReader(sub: Submission) {
    val context = LocalContext.current
    val prefs = rememberTranslationPrefs()
    val settings = remember { TranslationSettings.getInstance(context) }
    val scope = rememberCoroutineScope()

    // 正文 → 段落（空行分隔；归一化 CRLF）
    val paragraphs = remember(sub.id, sub.storyText) {
        sub.storyText.replace("\r\n", "\n")
            .split(Regex("\n{2,}"))
            .map { it.trim('\n', ' ') }
            .filter { it.isNotBlank() }
    }
    // 每段的送翻单元：整段 = 段落自身；整句 = 句子列表（切分粒度变化即重建）
    val paragraphUnits = remember(paragraphs, prefs.storyGranularity) {
        if (prefs.storyGranularity == StoryGranularity.SENTENCE) {
            paragraphs.map { splitSentences(it) }
        } else {
            paragraphs.map { listOf(it) }
        }
    }
    val entriesByParagraph = remember(paragraphUnits) {
        paragraphUnits.map { units ->
            units.map { TranslationEntry(it, TranslationCategory.DESCRIPTION) }
        }
    }
    val allEntries = remember(entriesByParagraph) { entriesByParagraph.flatten() }
    DisposableEffect(allEntries) {
        onDispose { allEntries.forEach { it.cancel() } }
    }

    val glassEnabled = LocalLiquidGlassConfig.current.enabled
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (glassEnabled) {
                    Modifier.liquidGlassCard(baseCorner = 18.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardBackground)
                        .border(1.dp, BorderDark, RoundedCornerShape(16.dp))
                }
            )
            .padding(16.dp)
    ) {
        StoryReaderHeader(
            entries = allEntries,
            paragraphCount = paragraphs.size,
            prefs = prefs,
            settings = settings,
            scope = scope,
            blockEntries = entriesByParagraph
        )
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                paragraphs.forEachIndexed { pIndex, paragraph ->
                    StoryParagraph(
                        paragraph = paragraph,
                        // 与段落列表同源，但仍按 getOrNull 取：两份派生列表在重建空窗里
                        // 一旦不同步就是 IndexOutOfBounds（见 DocumentViewerScreen 的同类修复）
                        entries = entriesByParagraph.getOrNull(pIndex).orEmpty(),
                        prefs = prefs
                    )
                    if (pIndex != paragraphs.lastIndex) Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
fun StoryReaderHeader(
    entries: List<TranslationEntry>,
    paragraphCount: Int,
    prefs: TranslationUiPrefs,
    settings: TranslationSettings,
    scope: CoroutineScope,
    blockEntries: List<List<TranslationEntry>>? = null,
    visibleRangeProvider: (() -> IntRange)? = null,
) {
    val states = entries.map { it.state.collectAsStateWithLifecycle().value }
    val successCount = states.count { it is TranslationUiState.Success }
    val loading = states.any { it is TranslationUiState.Loading }
    val hasPending = states.any { it is TranslationUiState.Idle || it is TranslationUiState.Failed }
    val anyShowing = states.any { it is TranslationUiState.Success && it.showing }
    var batchJob by remember(entries) { mutableStateOf<Job?>(null) }
    val translationActive = LocalTranslationActive.current

    DisposableEffect(entries) {
        onDispose {
            batchJob?.cancel()
            batchJob = null
            entries.forEach { it.cancelIfLoading() }
        }
    }
    LaunchedEffect(translationActive) {
        if (!translationActive) {
            batchJob?.cancel()
            batchJob = null
            entries.forEach { it.cancelIfLoading() }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.story_paragraph_count, paragraphCount),
            fontSize = 13.sp,
            color = SubtleGray
        )
        Spacer(Modifier.weight(1f))
        if (prefs.enabled && entries.isNotEmpty()) {
            // 粒度快切：整段 ↔ 整句（写入全局设置，下次进页保持）
            TextButton(
                onClick = {
                    val next = if (prefs.storyGranularity == StoryGranularity.SENTENCE) {
                        StoryGranularity.PARAGRAPH
                    } else {
                        StoryGranularity.SENTENCE
                    }
                    scope.launch { settings.saveStoryGranularity(next) }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = stringResource(
                        if (prefs.storyGranularity == StoryGranularity.SENTENCE) {
                            R.string.story_granularity_sentence
                        } else {
                            R.string.story_granularity_paragraph
                        }
                    ),
                    fontSize = 11.sp,
                    color = MutedText
                )
            }
            Spacer(Modifier.width(4.dp))
            // 全文翻译：加载中再次点击立即取消；有未译单元按当前视口最近优先+受限并发推进；全部译完后在隐藏/显示译文之间统一切换
            TextButton(
                onClick = {
                    if (loading || batchJob?.isActive == true) {
                        batchJob?.cancel()
                        batchJob = null
                        entries.forEach { it.cancelIfLoading() }
                        return@TextButton
                    }
                    if (!hasPending) {
                        val targetShow = !anyShowing
                        entries.forEach { it.setShowing(targetShow) }
                    } else {
                        val blocks = blockEntries ?: entries.map { listOf(it) }
                        val indexedItems = blocks.flatMapIndexed { blockIdx, blockList ->
                            blockList.mapIndexed { innerIdx, item ->
                                Triple(blockIdx, innerIdx, item)
                            }
                        }
                        fun isPendingState(state: TranslationUiState): Boolean =
                            state is TranslationUiState.Idle || state is TranslationUiState.Failed

                        fun distanceToRange(blockIdx: Int, range: IntRange): Int = when {
                            blockIdx < range.first -> range.first - blockIdx
                            blockIdx > range.last -> blockIdx - range.last
                            else -> 0
                        }

                        batchJob?.cancel()
                        batchJob = scope.launch {
                            val claimed = HashSet<TranslationEntry>()
                            fun nextNearestPending(): Pair<TranslationEntry, TranslationPriority>? {
                                val range = visibleRangeProvider?.invoke() ?: 0..0
                                val best = indexedItems
                                    .asSequence()
                                    .filter { (_, _, e) ->
                                        e !in claimed && isPendingState(e.state.value)
                                    }
                                    .minWithOrNull(
                                        compareBy<Triple<Int, Int, TranslationEntry>>(
                                            { distanceToRange(it.first, range) },
                                            { it.first },
                                            { it.second }
                                        )
                                    ) ?: return null
                                claimed.add(best.third)
                                val dist = distanceToRange(best.first, range)
                                val priority = when {
                                    dist == 0 -> TranslationPriority.VIEWPORT_PRIMARY
                                    dist <= 3 -> TranslationPriority.VIEWPORT_ITEM
                                    else -> TranslationPriority.PREFETCH_WINDOW
                                }
                                return best.third to priority
                            }

                            val (probeEntry, _) = nextNearestPending() ?: return@launch
                            probeEntry.translateAndWait(
                                auto = false,
                                priority = TranslationPriority.MANUAL
                            )
                            if (probeEntry.state.value is TranslationUiState.Failed) return@launch

                            coroutineScope {
                                val workerCount = 3
                                repeat(workerCount) {
                                    launch {
                                        while (true) {
                                            val next = synchronized(claimed) { nextNearestPending() } ?: break
                                            next.first.translateAndWait(auto = false, priority = next.second)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = when {
                        loading -> stringResource(R.string.story_translating_progress, successCount, entries.size)
                        hasPending -> stringResource(R.string.story_translate_all)
                        anyShowing -> stringResource(R.string.story_hide_translations)
                        else -> stringResource(R.string.story_show_translations)
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun StoryParagraph(
    paragraph: String,
    entries: List<TranslationEntry>,
    prefs: TranslationUiPrefs,
    bodyStyleOverride: androidx.compose.ui.text.TextStyle? = null,
    translationStyleOverride: androidx.compose.ui.text.TextStyle? = null,
    displayModeOverride: TranslationDisplayMode? = null
) {
    val mode = displayModeOverride ?: prefs.displayMode(TranslationCategory.DESCRIPTION)
    val states = entries.map { it.state.collectAsStateWithLifecycle().value }
    val allSuccess = states.isNotEmpty() && states.all { it is TranslationUiState.Success }
    val anyLoading = states.any { it is TranslationUiState.Loading }
    val failure = states.filterIsInstance<TranslationUiState.Failed>().firstOrNull()
    val showing = allSuccess && states.all { (it as TranslationUiState.Success).showing }

    // 阅读排版：允许调用方（如自研文档阅读器）注入真实字号/字体/行距/主题色，使译文与原文同步响应排版调节
    val bodyStyle = bodyStyleOverride ?: MaterialTheme.typography.bodyLarge.copy(
        lineHeight = 26.sp,
        color = Color(0xFFE0E0E0)
    )
    val transStyle = translationStyleOverride ?: bodyStyle.copy(
        color = if (bodyStyleOverride != null) bodyStyle.color.copy(alpha = 0.85f) else SubtleGray
    )

    Column {
        if (paragraph.isNotEmpty() && !(allSuccess && showing && mode == TranslationDisplayMode.TRANSLATION_ONLY)) {
            Text(text = paragraph, style = bodyStyle)
        }
        if (prefs.enabled || displayModeOverride != null) {
            when {
                anyLoading && !allSuccess -> Text("…", style = transStyle.copy(color = transStyle.color.copy(alpha = 0.55f)))
                allSuccess && showing -> {
                    val translated = entries.mapIndexed { i, _ ->
                        (states[i] as TranslationUiState.Success).translated
                    }.joinToString(" ").trim()
                    if (translated.isNotEmpty()) {
                        if (paragraph.isNotEmpty() && mode != TranslationDisplayMode.TRANSLATION_ONLY) {
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(text = translated, style = transStyle)
                    }
                }
                failure != null -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = translationErrorText(failure),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

/** 句子切分：句末标点（含中文标点）后的空白处断开；无标点长段保持单句。 */
fun splitSentences(text: String): List<String> =
    text.split(Regex("(?<=[.!?…。！？])\\s+"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
