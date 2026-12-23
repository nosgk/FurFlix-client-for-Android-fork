package com.furflix.app.ui.components

import kotlin.math.ceil

/**
 * Pure-Kotlin tokenization and pacing engine for Apple Books-inspired **Fast Read Mode**
 * (both RSVP ORP spotlight and Guided Bionic Pacer).
 *
 * Handles mixed CJK (Chinese/Japanese/Korean) and Latin/Cyrillic text seamlessly:
 * - Latin words stay whole (long compound words > 14 chars hyphen-split cleanly);
 * - CJK runs group into natural 2–4 character reading chunks broken at punctuation boundaries;
 * - Punctuation and paragraph boundaries carry natural cognitive pause multipliers;
 * - Computes Optimal Recognition Point (ORP) pivot index for zero-saccade spotlight focus.
 */
object DocumentFastReadEngine {

    data class FastReadToken(
        val text: String,
        val paragraphIndex: Int,
        val startOffsetInParagraph: Int,
        val endOffsetInParagraph: Int,
        val orpIndex: Int,
        val pauseMultiplier: Float,
        val isParagraphEnd: Boolean = false
    )

    private val SENTENCE_END_CHARS = setOf('.', '!', '?', '。', '！', '？', '…')
    private val CLAUSE_PAUSE_CHARS = setOf(',', ';', ':', '，', '；', '：', '、', '—', '–', '”', '」', '』', ')')
    private val OPEN_PUNCT_CHARS = setOf('"', '\'', '“', '‘', '「', '『', '(', '（', '[', '【', '《')

    fun isCjkChar(c: Char): Boolean {
        val code = c.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0x3040..0x30FF) ||
            (code in 0xAC00..0xD7AF)
    }

    /**
     * Optimal Recognition Point (pivot letter index) positioned roughly 30–35% into the token,
     * matching standard speed-reading / Spritz / Apple-style fixation optics.
     */
    fun computeOrpIndex(token: String): Int {
        if (token.isEmpty()) return 0
        // Ignore leading/trailing punctuation when computing visual core length
        var leading = 0
        while (leading < token.length && !token[leading].isLetterOrDigit() && !isCjkChar(token[leading])) {
            leading++
        }
        var trailing = token.length
        while (trailing > leading && !token[trailing - 1].isLetterOrDigit() && !isCjkChar(token[trailing - 1])) {
            trailing--
        }
        val coreLen = (trailing - leading).coerceAtLeast(1)
        val corePivot = when {
            coreLen <= 1 -> 0
            coreLen <= 3 -> 1
            coreLen <= 5 -> 1
            coreLen <= 9 -> 2
            coreLen <= 13 -> 3
            else -> 4
        }
        return (leading + corePivot).coerceIn(0, token.lastIndex)
    }

    /**
     * Number of leading characters to emphasize in Bionic / Guided Reading mode (~40% of core word).
     */
    fun bionicLeadLength(word: String): Int {
        if (word.isEmpty()) return 0
        val coreLen = word.count { it.isLetterOrDigit() || isCjkChar(it) }
        if (coreLen <= 1) return 1
        return when {
            word.any { isCjkChar(it) } -> if (coreLen <= 2) 1 else ceil(coreLen * 0.45).toInt()
            coreLen <= 3 -> 1
            coreLen <= 5 -> 2
            else -> ceil(coreLen * 0.42).toInt()
        }.coerceIn(1, word.length)
    }

    /** Tokenizes a list of paragraphs into an ordered stream of [FastReadToken] items. */
    fun tokenizeParagraphs(paragraphs: List<String>): List<FastReadToken> {
        val out = ArrayList<FastReadToken>(paragraphs.size * 16)
        paragraphs.forEachIndexed { pIdx, raw ->
            tokenizeSingleParagraph(raw, pIdx, out)
        }
        return out
    }

    fun tokenizeSingleParagraph(
        paragraph: String,
        paragraphIndex: Int,
        out: MutableList<FastReadToken> = ArrayList()
    ): List<FastReadToken> {
        val n = paragraph.length
        var i = 0
        val startSize = out.size
        while (i < n) {
            while (i < n && paragraph[i].isWhitespace()) i++
            if (i >= n) break

            val chunkStart = i
            if (isCjkChar(paragraph[i]) || (paragraph[i] in OPEN_PUNCT_CHARS && i + 1 < n && isCjkChar(paragraph[i + 1]))) {
                // Consume natural 2-3 character CJK chunk, attaching adjacent opening/closing punctuation
                var cjkCount = 0
                if (paragraph[i] in OPEN_PUNCT_CHARS) i++
                while (i < n && isCjkChar(paragraph[i]) && cjkCount < 3) {
                    i++
                    cjkCount++
                }
                // Avoid leaving a solitary dangling 1-char CJK before punctuation/whitespace
                if (i + 1 == n && isCjkChar(paragraph[i])) {
                    i++
                } else if (i < n && isCjkChar(paragraph[i]) &&
                    (i + 1 >= n || paragraph[i + 1].isWhitespace() || paragraph[i + 1] in SENTENCE_END_CHARS || paragraph[i + 1] in CLAUSE_PAUSE_CHARS)
                ) {
                    i++
                }
                while (i < n && (paragraph[i] in SENTENCE_END_CHARS || paragraph[i] in CLAUSE_PAUSE_CHARS)) {
                    i++
                }
            } else {
                // Latin / numeric / symbol word
                while (i < n && !paragraph[i].isWhitespace() && !isCjkChar(paragraph[i])) {
                    i++
                }
            }

            val text = paragraph.substring(chunkStart, i)
            if (text.isBlank()) continue
            val lastChar = text.last()
            val basePause = when {
                lastChar in SENTENCE_END_CHARS -> 2.15f
                lastChar in CLAUSE_PAUSE_CHARS -> 1.45f
                text.length >= 10 -> 1.25f
                else -> 1.0f
            }
            out.add(
                FastReadToken(
                    text = text,
                    paragraphIndex = paragraphIndex,
                    startOffsetInParagraph = chunkStart,
                    endOffsetInParagraph = i,
                    orpIndex = computeOrpIndex(text),
                    pauseMultiplier = basePause
                )
            )
        }
        if (out.size > startSize) {
            val last = out.last()
            out[out.lastIndex] = last.copy(
                pauseMultiplier = maxOf(last.pauseMultiplier, 2.3f),
                isParagraphEnd = true
            )
        }
        return out
    }

    /** Computes exact display duration in milliseconds for a token at [wpm] (words/chunks per minute). */
    fun delayMsForToken(token: FastReadToken, wpm: Int): Long {
        val safeWpm = wpm.coerceIn(120, 800)
        val baseMs = 60_000f / safeWpm.toFloat()
        return (baseMs * token.pauseMultiplier).toLong().coerceIn(55L, 2200L)
    }

    /** Estimates remaining reading time in seconds from [currentIndex] to the end of [tokens]. */
    fun estimateRemainingSeconds(tokens: List<FastReadToken>, currentIndex: Int, wpm: Int): Int {
        if (tokens.isEmpty() || currentIndex >= tokens.size) return 0
        var totalMs = 0L
        for (i in currentIndex.coerceAtLeast(0) until tokens.size) {
            totalMs += delayMsForToken(tokens[i], wpm)
        }
        return ((totalMs + 500L) / 1000L).toInt().coerceAtLeast(1)
    }

    /** Finds the first token index of the previous or next sentence relative to [currentIndex]. */
    fun findSentenceJumpIndex(tokens: List<FastReadToken>, currentIndex: Int, forward: Boolean): Int {
        if (tokens.isEmpty()) return 0
        val idx = currentIndex.coerceIn(0, tokens.lastIndex)
        if (forward) {
            for (i in idx until tokens.lastIndex) {
                val t = tokens[i]
                if (t.isParagraphEnd || t.text.last() in SENTENCE_END_CHARS) {
                    return (i + 1).coerceAtMost(tokens.lastIndex)
                }
            }
            return tokens.lastIndex
        } else {
            var i = (idx - 2).coerceAtLeast(0)
            while (i > 0) {
                val t = tokens[i - 1]
                if (t.isParagraphEnd || t.text.last() in SENTENCE_END_CHARS) {
                    return i
                }
                i--
            }
            return 0
        }
    }
}
