package com.furflix.app.data.model

import com.furflix.app.translate.data.HtmlEntities
import java.util.Locale

/**
 * Pure-Kotlin comic & story series parser, link-anomaly detector, and matcher for FurAffinity.
 *
 * Handles:
 * 1. Explicit HTML navigation links inside the submission description (`/view/{id}` and `/full/{id}`,
 *    text/symbol arrows, surrounding-context labels like `Prev: <a ...>here</a>`, CJK/JP nav words,
 *    smart `Last` disambiguation, numbered/Roman TOC lists, and title-bearing anchors).
 * 2. Automatic anomaly detection & link auto-correction for author copy-paste typos (duplicate
 *    `PREV == NEXT`, self-links pointing to the current post, swapped `PREV`/`NEXT` order, or
 *    `NEXT == FIRST`).
 * 3. Rich series title patterns (prefix/suffix Chapter, Volume, Book, Part, Page, Episode, Scene,
 *    Issue, decimal/letter sub-pages like `Pg 4.5` / `Part 3a`, Roman numerals `Part IV`, fractions
 *    `(3/12)` / `3 of 12`, bracketed numbers `(1)` / `[02]`, CJK `第3章` / `上中下`, Cover/Prologue/
 *    Interlude/Epilogue/Bonus).
 * 4. Story ("store" / document) submission & series detection (`txt`/`docx`/`odt`/`rtf`/`pdf`,
 *    `fileType == "Story"`, `storyText`, or prose-in-description).
 */
object ComicSeriesParser {

    enum class LinkRole { FIRST, PREV, NEXT, LAST, NUMBERED }

    data class DescriptionNavLink(
        val postId: String,
        val role: LinkRole,
        val label: String,
        val explicitNumber: Int? = null
    )

    data class DescriptionNavLinks(
        val firstId: String? = null,
        val prevId: String? = null,
        val nextId: String? = null,
        val lastId: String? = null,
        val numberedLinks: List<DescriptionNavLink> = emptyList(),
        val rawLinkedIds: List<String> = emptyList(),
        val hadSelfLink: Boolean = false,
        val hadDuplicatePrevNext: Boolean = false,
        val hadSwappedPrevNext: Boolean = false,
        val needsLinkRecovery: Boolean = false,
        val autoCorrectedCount: Int = 0
    ) {
        val hasChainLinks: Boolean
            get() = firstId != null || prevId != null || nextId != null || lastId != null

        val hasSeriesLinks: Boolean
            get() = hasChainLinks || numberedLinks.isNotEmpty()

        val hasAnomalies: Boolean
            get() = hadSelfLink || hadDuplicatePrevNext || hadSwappedPrevNext || needsLinkRecovery
    }

    /**
     * Structured episode/page metadata extracted from a submission title.
     * Orders pages naturally: Cover/Prologue first -> volume -> chapter -> part -> page -> subOrder -> Epilogue.
     */
    data class ParsedTitleSeries(
        val seriesTitle: String,
        val seriesKey: String,
        val volume: Int = 0,
        val chapter: Int = 0,
        val part: Int = 0,
        val page: Int = 0,
        val subOrder: Int = 0,
        val totalExpected: Int? = null,
        val isCover: Boolean = false,
        val isEpilogue: Boolean = false,
        val rawEpisodeLabel: String = ""
    ) : Comparable<ParsedTitleSeries> {
        val primaryNumber: Int
            get() = when {
                page > 0 -> page
                part > 0 -> part
                chapter > 0 -> chapter
                volume > 0 -> volume
                else -> 0
            }

        override fun compareTo(other: ParsedTitleSeries): Int {
            val rankA = when {
                isCover -> -1
                isEpilogue -> 1
                else -> 0
            }
            val rankB = when {
                other.isCover -> -1
                other.isEpilogue -> 1
                else -> 0
            }
            if (rankA != rankB) return rankA.compareTo(rankB)
            if (volume != other.volume) return volume.compareTo(other.volume)
            if (chapter != other.chapter) return chapter.compareTo(other.chapter)
            if (part != other.part) return part.compareTo(other.part)
            if (page != other.page) return page.compareTo(other.page)
            return subOrder.compareTo(other.subOrder)
        }
    }

    /**
     * Lightweight detection hint computed synchronously on PostDetailScreen to decide whether
     * to surface the one-tap "Generate Comic/Series Reader" banner.
     */
    data class SeriesHint(
        val displayTitle: String,
        val seriesKey: String,
        val navLinks: DescriptionNavLinks,
        val titleSeries: ParsedTitleSeries?,
        val matchingFolder: GalleryFolder?,
        val knownRelatedCount: Int,
        val isStory: Boolean = false
    ) {
        val hasDescriptionLinks: Boolean get() = navLinks.hasSeriesLinks
        val needsTitleSearch: Boolean get() = (!navLinks.hasChainLinks || navLinks.hasAnomalies) && titleSeries != null
    }

    private val STORY_FILE_EXTS = setOf("txt", "docx", "odt", "rtf", "pdf", "doc", "md", "markdown", "html", "htm", "epub", "fb2")

    // Matches both /view/{id} and /full/{id} FA submission anchors
    private val ANCHOR_REGEX = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']*?/(?:view|full)/(\d+)/?[^"']*)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    // Fallback for bare FA submission URLs in plain text descriptions (e.g. `Part 1 - https://www.furaffinity.net/view/58577355/`)
    private val BARE_FA_LINK_REGEX = Regex(
        """https?://(?:www\.)?furaffinity\.net/(?:view|full)/(\d+)/?""",
        RegexOption.IGNORE_CASE
    )
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val NON_ALNUM_KEY_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val TRAILING_SEP_REGEX = Regex("""[\s\-–—|:;,·•/\\(\[\{【（]+$""")
    private val LEADING_SEP_REGEX = Regex("""^[\s\-–—|:;,·•/\\)\]\}】）]+""")
    private val WRAPPING_QUOTES_REGEX = Regex("""^["“”'‘’「」『』]+|["“”'‘’「」『』]+$""")

    // Description link classifiers (anchor text or adjacent label context)
    private val LINK_FIRST_REGEX = Regex(
        """\b(first|start|beginning|cover|page\s*0?1|pg\.?\s*0?1|part\s*0?1|ch(?:apter)?\.?\s*0?1|prologue)\b|\|<<?|⏮|首页|第一[页话章回篇部]|序章|封面|最初へ?""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_PREV_REGEX = Regex(
        """\b(prev(?:ious)?|back|before|earlier|prior|last\s+(?:page|part|ch(?:apter)?|ep(?:isode)?))\b|<{2,}|^\s*<\s*$|«+|←+|◄+|◀+|<[-–—]+|上一[页话章回篇部]|前[一]?[页话章篇]|前へ|戻る""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_NEXT_REGEX = Regex(
        """\b(next|continue|forward|following|onward)\b|>{2,}|^\s*>\s*$|»+|→+|►+|▶+|[-–—]+>|下一[页话章回篇部]|后[一]?[页话章篇]|续篇|次へ|進む""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_LAST_REGEX = Regex(
        """\b(last|latest|newest|end|final|current)\b|>>?\||⏭|末页|最新へ?|最终[页话章篇]|完结""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_NUMBERED_REGEX = Regex(
        """(?:^|[\s(\[【（])(?:page|pg\.?|p\.?|part|pt\.?|chapter|ch\.?|ep(?:isode)?\.?|vol(?:ume)?\.?|book|issue|scene|#|第)\s*(\d{1,4})(?:\s*[页頁话話章回篇部])?(?:\s*/\s*\d{1,4})?(?:[\s)\]】）]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_BARE_NUM_REGEX = Regex("""^[\[\(【（#]?\s*(\d{1,3})\s*[\]\)】）]?$""")
    private val LINK_ROMAN_REGEX = Regex(
        """^(?:(?:part|pt\.?|chapter|ch\.?|vol(?:ume)?\.?|book|act|episode|ep\.?)\s+)?([IVXL]{1,6})$""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_ANCHOR_TEXT_REGEX = Regex(
        """^(?:here|link|click\s*here|this|view|full|https?://\S+|www\.\S+|#\d+|\d{6,10})$""",
        RegexOption.IGNORE_CASE
    )
    private val CONTEXT_PREV_TAIL_REGEX = Regex(
        """(?:prev(?:ious)?|back|before|上一[页话章回篇]|前[一]?[页话章篇]|前へ|«|←|◄|<[-–—]+)\s*[:：\-–—|]*\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val CONTEXT_NEXT_TAIL_REGEX = Regex(
        """(?:next|continue|forward|下一[页话章回篇]|后[一]?[页话章篇]|次へ|»|→|►|[-–—]+>)\s*[:：\-–—|]*\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val CONTEXT_FIRST_TAIL_REGEX = Regex(
        """(?:first|start|beginning|cover|首页|第一[页话章回篇]|封面)\s*[:：\-–—|]*\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val CONTEXT_LAST_TAIL_REGEX = Regex(
        """(?:last|latest|newest|final|末页|最新)\s*[:：\-–—|]*\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val CONTEXT_NUMBERED_TAIL_REGEX = Regex(
        """(?:page|pg\.?|p\.?|part|pt\.?|chapter|ch\.?|ep(?:isode)?\.?|vol(?:ume)?\.?|book|issue|scene|day|#|第)\s*(\d{1,4})(?:\s*[页頁话話章回篇部])?\s*[:：\-–—|]*\s*$""",
        RegexOption.IGNORE_CASE
    )

    // ── Title series patterns (ordered most specific -> most general) ─────────────
    // 1. Combined Volume/Book + Chapter/Part/Page: "Title Vol.2 Ch.5" / "Title Book 1 Part 3"
    private val TITLE_VOL_CH_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:vol(?:ume)?\.?|book)\s*(\d{1,3})\s*[\-–—|:·,\s]*(?:chapter|ch\.?|part|pt\.?|page|pg\.?|p\.?)\s*(\d{1,4})\b.*$""",
        RegexOption.IGNORE_CASE
    )
    // 2. Combined Chapter + Part/Page: "Title Ch.2 Pg.5" / "Title Chapter 1 Part 3"
    private val TITLE_CH_PG_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:chapter|ch\.?)\s*(\d{1,4})\s*[\-–—|:·,\s]*(?:page|pg\.?|p\.?|part|pt\.?)\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?\b.*$""",
        RegexOption.IGNORE_CASE
    )
    // 3. Prefix fraction: "[1/10] Title", "(03/12) Title", "3/12 - Title"
    private val TITLE_PREFIX_FRACTION_REGEX = Regex(
        """^[\(\[【（]?\s*(?:(?:page|pg\.?|p\.?|part|pt\.?)\s*)?(\d{1,4})\s*(?:/|of)\s*(\d{1,4})\s*[\)\]】）]?\s*[\-–—|:·]*\s*(.{2,})$""",
        RegexOption.IGNORE_CASE
    )
    // 4. Suffix fraction: "Title (3/12)", "Title [03/12]", "Title - 3/12", "Title 3 of 12"
    private val TITLE_FRACTION_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:(?:page|pg\.?|p\.?|part|pt\.?)\s*)?(\d{1,4})\s*(?:/|of)\s*(\d{1,4})\s*[\)\]】）]?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 5. Prefix explicit keyword: "Ch. 3 - Title", "Part 2: Title", "Page 05 | Title", "Vol.1 - Title"
    private val TITLE_PREFIX_KEYWORD_REGEX = Regex(
        """^[\(\[【（]?\s*(chapter|ch\.?|part|pt\.?|page|pg\.?|episode|ep\.?|vol(?:ume)?\.?|book|issue|scene|act)\s*#?\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?\s*[\)\]】）]?\s*[\-–—|:·]+\s*(.{2,})$""",
        RegexOption.IGNORE_CASE
    )
    // 6. Prefix CJK: "第3章 标题", "【第12话】标题"
    private val TITLE_PREFIX_CJK_REGEX = Regex(
        """^[\(\[【（]?\s*第\s*(\d{1,4})\s*([页頁话話章回部篇集])\s*[\)\]】）]?\s*[\-–—|:：·\s]+(.{1,})$"""
    )
    // 7. Prefix hash: "#04 - Title", "[#12] Title"
    private val TITLE_PREFIX_HASH_REGEX = Regex(
        """^[\(\[【（]?\s*#\s*(\d{1,4})\s*[\)\]】）]?\s*[\-–—|:·]+\s*(.{2,})$"""
    )
    // 8. Explicit Volume / Book: "Title - Vol. 2", "Title Book 3"
    private val TITLE_VOLUME_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:vol(?:ume)?\.?|book)\s*#?\s*(\d{1,3})(?:\s*[\)\]】）])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 9. Explicit Chapter: "Foundations of Creation - Chapter 18", "Title Ch. 4.5"
    private val TITLE_CHAPTER_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:chapter|ch\.?)\s*#?\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?(?:\s*[\)\]】）])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 10. Explicit Part / Episode / Issue / Scene / Strip / Act / Log / Entry:
    private val TITLE_PART_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:part|pt\.?|episode|ep\.?|act|issue|scene|strip|section|log|entry)\s*#?\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?(?:\s*[\)\]】）])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 11. Explicit Page: "The Knot Tightens - Pg 7", "Title Page 12.5", "Title P.4", "Title p05a"
    private val TITLE_PAGE_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(?:page|pg\.?|p\.?)\s*#?\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?(?:\s*[\)\]】）])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 11b. Explicit Day series: `"Another 12 Days of Gutsmas" - Day 7 [Christmas 2026]`, `Title Day 0`
    private val TITLE_DAY_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*day\s*#?\s*(\d{1,3})(?:[.\-](\d{1,2})|([a-e]))?(?:\s*[\)\]】）])?(?:\s*[\-–—|:·\[(\{【（].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 12. Roman numeral episode: "Title - Part IV", "Title Chapter III", "Title Vol. II"
    private val TITLE_ROMAN_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*(chapter|ch\.?|part|pt\.?|vol(?:ume)?\.?|book|act|episode|ep\.?)\s+([IVXL]{1,6})(?:\s*[\)\]】）])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 13. CJK chapter/part/page: "作品名 第3页", "作品名 第12话", "作品名 第4章"
    private val TITLE_CJK_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*第\s*(\d{1,4})\s*([页頁话話章回部篇集])\s*[\)\]】）]?(?:\s*[\-–—|:].*)?$"""
    )
    // 14. CJK positional parts: "标题（上）", "标题 中篇", "标题 - 下"
    private val TITLE_CJK_POS_REGEX = Regex(
        """^(.{2,}?)\s*(?:[\-–—|:·(\[【（]+|\s+)(上篇?|中篇?|下篇?|前篇|后篇|續篇|续篇)\s*[\)\]】）]?$"""
    )
    // 15. Hash episode number: "Title #12", "Title - #05"
    private val TITLE_HASH_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【（]*\s*#\s*(\d{1,4})(?:[.\-](\d{1,2})|([a-e]))?(?:\s*[\)\]】）])?$""",
        RegexOption.IGNORE_CASE
    )
    // 16. Bracketed trailing number: "Title (1)", "Title [02]", "Title【3】", "Title（4）"
    private val TITLE_BRACKET_NUM_REGEX = Regex(
        """^(.{3,}?)\s*[\(\[【（]\s*(\d{1,3})\s*[\)\]】）]\s*$"""
    )
    // 17. Delimited trailing number: "Title - 04", "Title | 12" (avoid years 1900..2099!)
    private val TITLE_DELIM_NUM_REGEX = Regex(
        """^(.{3,}?)\s*(?:[\-–—|:]\s*|page\s+|pg\s+)(\d{1,3})(?:[.\-](\d{1,2})|([a-e]))?\s*$""",
        RegexOption.IGNORE_CASE
    )
    // 17b. Space-separated sequel number: "Belly of the Beast 2", "The Midnight Wolf 3"
    private val TITLE_SPACE_NUM_REGEX = Regex(
        """^(.{4,}?)\s+(\d{1,2})\s*$"""
    )
    private val SPACE_NUM_BLOCKED_LAST_WORDS = setOf(
        "in", "at", "on", "of", "to", "for", "from", "by", "with", "no", "number",
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        "january", "february", "march", "april", "june", "july", "august", "september", "october", "november", "december",
        "v", "ver", "version", "age", "level", "lv", "lvl", "size", "tier", "grade", "slot", "slots",
        "hour", "hours", "min", "mins", "minute", "minutes", "year", "years", "month", "months", "week", "weeks"
    )
    // 18. Cover / Prologue / Interlude / Epilogue / Afterword companion pages
    private val TITLE_SPECIAL_REGEX = Regex(
        """^(.{3,}?)\s*[\-–—|:·(\[【（]+\s*(cover|title\s*page|prologue|intro(?:duction)?|epilogue|finale|afterword|fin|the\s*end|bonus|extra|interlude|封面|序章|序幕|引子|楔子|尾声|终章|最终章|完结篇?|番外)\s*[\)\]】）]?$""",
        RegexOption.IGNORE_CASE
    )

    private val COMIC_FOLDER_HINT_REGEX = Regex(
        """\b(comic|comics|series|manga|story|stories|chapter|chapters|sequence|sequences|novel|fiction|book|saga|arc)\b|漫画|本子|连载|系列|合集|小说|故事|文集""",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_CATEGORY_FOLDER_PHRASES = Regex(
        """\b(by\s+type|by\s+theme|by\s+species|by\s+character|misc(?:ellaneous)?|archive|general|commissions?|sketches?|sfw|nsfw|all\s+comics|all\s+stories|all\s+art|main\s+gallery)\b""",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_FOLDER_STOP_WORDS = setOf(
        "comic", "comics", "sequence", "sequences", "series", "manga", "story", "stories",
        "chapter", "chapters", "novel", "fiction", "book", "books", "art", "artwork", "gallery",
        "folder", "misc", "other", "main", "featured", "all", "my", "the", "a", "an", "and", "or",
        "by", "type", "theme", "bellies", "stuff", "works", "work", "writing", "writings",
        "漫画", "本子", "连载", "系列", "合集", "小说", "故事", "文集", "其他", "杂项"
    )

    /**
     * Returns true when a gallery folder name represents a broad catch-all category
     * (e.g. "Bellies by Type - Sequences / Comics", "Comics & Sequences", "Stories / Fiction")
     * rather than a single specific comic or story series.
     */
    fun isGenericCategoryFolder(folderName: String): Boolean {
        val clean = HtmlEntities.decodeDisplayText(folderName).trim()
        if (clean.isEmpty()) return true
        if (GENERIC_CATEGORY_FOLDER_PHRASES.containsMatchIn(clean)) return true
        if (clean.contains('/') && COMIC_FOLDER_HINT_REGEX.containsMatchIn(clean)) return true
        val tokens = normalizeSeriesKey(clean).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val distinctive = tokens.filterNot { it in GENERIC_FOLDER_STOP_WORDS }
        return distinctive.isEmpty()
    }

    fun isStorySubmission(sub: Submission): Boolean {
        if (sub.fileType.equals("Story", ignoreCase = true)) return true
        val ext = sub.fileExt.trim().lowercase(Locale.ROOT).ifEmpty {
            sub.fileUrl.substringBefore('?').substringBefore('#')
                .substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
        if (ext in STORY_FILE_EXTS) return true
        if (sub.storyText.isNotBlank()) return true
        val cat = sub.category.lowercase(Locale.ROOT)
        if (cat.contains("story") || cat.contains("poetry") || cat.contains("writing") || cat.contains("prose")) {
            return true
        }
        return sub.fullImageUrl.isBlank() && sub.embedUrl.isBlank() && sub.description.length > 500
    }

    /** Returns true when a resolved series is primarily Story/Document ("store") works. */
    fun isStorySeries(pages: List<Submission>, seedHint: Submission? = null): Boolean {
        if (pages.isEmpty()) return seedHint?.let { isStorySubmission(it) } ?: false
        val detailed = pages.filter {
            it.fileType.isNotBlank() || it.fileExt.isNotBlank() || it.fileUrl.isNotBlank() ||
                it.fullImageUrl.isNotBlank() || it.storyText.isNotBlank() || it.description.isNotBlank()
        }
        val pool = detailed.ifEmpty { pages }
        val storyCount = pool.count { isStorySubmission(it) }
        if (storyCount == 0) return seedHint?.let { isStorySubmission(it) } ?: false
        return storyCount * 2 >= pool.size
    }

    fun normalizeSeriesKey(raw: String): String =
        HtmlEntities.decodeDisplayText(raw)
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_KEY_REGEX, " ")
            .trim()
            .replace(WHITESPACE_REGEX, " ")

    private fun cleanSeriesTitle(raw: String): String {
        var s = HtmlEntities.decodeDisplayText(raw)
            .trim()
            .replace(TRAILING_SEP_REGEX, "")
            .replace(LEADING_SEP_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        val unquoted = s.replace(WRAPPING_QUOTES_REGEX, "").trim()
        if (unquoted.length >= 2) s = unquoted
        return s
    }

    private fun stripHtml(html: String): String =
        HtmlEntities.decodeDisplayText(html.replace(HTML_TAG_REGEX, " "))
            .replace(WHITESPACE_REGEX, " ")
            .trim()

    private fun parseSubOrder(numGroup: String?, letterGroup: String?): Int {
        numGroup?.toIntOrNull()?.let { if (it in 1..99) return it }
        letterGroup?.lowercase(Locale.ROOT)?.firstOrNull()?.let { ch ->
            if (ch in 'a'..'e') return (ch - 'a') + 1
        }
        return 0
    }

    internal fun parseRomanNumeral(raw: String): Int? {
        val s = raw.trim().uppercase(Locale.ROOT)
        if (s.isEmpty() || s.length > 6) return null
        var total = 0
        var prev = 0
        for (i in s.lastIndex downTo 0) {
            val v = when (s[i]) {
                'I' -> 1
                'V' -> 5
                'X' -> 10
                'L' -> 50
                else -> return null
            }
            if (v < prev) total -= v else total += v
            prev = v
        }
        return total.takeIf { it in 1..49 }
    }

    /**
     * Extracts directional (`FIRST`, `PREV`, `NEXT`, `LAST`) and numbered `/view/{id}` or `/full/{id}`
     * links from description HTML, while detecting & auto-correcting common author copy-paste typos
     * (self-links, duplicate `PREV == NEXT`, swapped `PREV`/`NEXT`, `Last` meaning `Prev`).
     */
    fun extractDescriptionNavLinks(descriptionHtml: String, currentPostId: String = ""): DescriptionNavLinks {
        if (descriptionHtml.isBlank()) return DescriptionNavLinks()
        var firstId: String? = null
        var prevId: String? = null
        var nextId: String? = null
        var lastId: String? = null
        var hadSelfLink = false
        var hadDuplicatePrevNext = false
        var hadSwappedPrevNext = false
        var needsLinkRecovery = false
        var autoCorrected = 0

        val numbered = ArrayList<DescriptionNavLink>()
        val seenNumberedIds = HashSet<String>()
        val rawLinkedIds = LinkedHashSet<String>()

        val anchorMatchedRanges = ArrayList<IntRange>()

        fun processFoundLink(postId: String, text: String, beforeCtx: String) {
            val isSelf = currentPostId.isNotEmpty() && postId == currentPostId
            if (!isSelf) rawLinkedIds.add(postId)

            val role: LinkRole? = classifyAnchorRole(text, beforeCtx)
            if (isSelf) {
                if (role == LinkRole.PREV || role == LinkRole.NEXT || role == LinkRole.FIRST || role == LinkRole.LAST) {
                    hadSelfLink = true
                    needsLinkRecovery = true
                    autoCorrected++
                }
                return
            }

            when (role) {
                LinkRole.PREV -> if (prevId == null) prevId = postId
                LinkRole.NEXT -> if (nextId == null) nextId = postId
                LinkRole.FIRST -> if (firstId == null) firstId = postId
                LinkRole.LAST -> if (lastId == null) lastId = postId
                else -> {}
            }

            // Extract numbered TOC/Part links independently from FIRST/LAST roles so
            // `Part 1 - https://.../view/58577355/` is ALWAYS captured in numberedLinks too.
            val num = extractNumberedLinkOrdinal(text, beforeCtx)
            if (num != null && seenNumberedIds.add(postId)) {
                val cleanLabel = when {
                    text.isNotEmpty() && !GENERIC_ANCHOR_TEXT_REGEX.matches(text) -> text
                    else -> "Part $num"
                }
                numbered.add(
                    DescriptionNavLink(
                        postId = postId,
                        role = LinkRole.NUMBERED,
                        label = cleanLabel,
                        explicitNumber = num
                    )
                )
            }
        }

        for (m in ANCHOR_REGEX.findAll(descriptionHtml)) {
            anchorMatchedRanges.add(m.range)
            val postId = m.groupValues[2].trim()
            if (postId.isEmpty()) continue
            val text = stripHtml(m.groupValues[3])
            val preStart = (m.range.first - 64).coerceAtLeast(0)
            val beforeCtx = stripHtml(descriptionHtml.substring(preStart, m.range.first))
            processFoundLink(postId, text, beforeCtx)
        }

        // Also scan bare FA submission URLs that were not wrapped in an <a> tag
        for (m in BARE_FA_LINK_REGEX.findAll(descriptionHtml)) {
            if (anchorMatchedRanges.any { m.range.first >= it.first && m.range.last <= it.last }) continue
            val postId = m.groupValues[1].trim()
            if (postId.isEmpty()) continue
            val preStart = (m.range.first - 64).coerceAtLeast(0)
            val beforeCtx = stripHtml(descriptionHtml.substring(preStart, m.range.first))
            processFoundLink(postId, m.value, beforeCtx)
        }

        val currentNum = currentPostId.toLongOrNull()

        // Disambiguate "Last | First | Next" where author used "Last" to mean "Previous page"
        if (prevId == null && lastId != null && nextId != null) {
            val lastNum = lastId.toLongOrNull()
            if (currentNum == null || lastNum == null || lastNum < currentNum) {
                prevId = lastId
                lastId = null
            }
        }

        // Auto-correct duplicate PREV == NEXT (classic author copy-paste typo!)
        if (prevId != null && prevId == nextId) {
            hadDuplicatePrevNext = true
            needsLinkRecovery = true
            autoCorrected++
            val dupNum = prevId.toLongOrNull()
            if (currentNum != null && dupNum != null) {
                if (dupNum < currentNum) {
                    // Duplicate points to an older submission -> valid as PREV, missing real NEXT
                    nextId = null
                } else {
                    // Duplicate points to a newer submission -> valid as NEXT, missing real PREV
                    prevId = null
                }
            } else {
                nextId = null
            }
        }

        // Auto-correct swapped PREV / NEXT using monotonic FA submission IDs
        if (prevId != null && nextId != null && currentNum != null) {
            val prevNum = prevId.toLongOrNull()
            val nextNum = nextId.toLongOrNull()
            if (prevNum != null && nextNum != null && prevNum > currentNum && nextNum < currentNum) {
                val tmp = prevId
                prevId = nextId
                nextId = tmp
                hadSwappedPrevNext = true
                autoCorrected++
            }
        }

        // Auto-correct NEXT accidentally pasted as FIRST (points backward to chapter 1)
        if (nextId != null && firstId != null && nextId == firstId && currentNum != null) {
            val firstNum = firstId.toLongOrNull()
            if (firstNum != null && firstNum < currentNum) {
                nextId = null
                needsLinkRecovery = true
                autoCorrected++
            }
        }

        // Auto-correct PREV accidentally pointing newer than LAST or NEXT pointing older than FIRST
        if (prevId != null && currentNum != null) {
            val prevNum = prevId.toLongOrNull()
            if (prevNum != null && nextId == null && prevNum > currentNum && firstId != null && firstId != prevId) {
                // Single "Prev" link actually has a newer ID while an older First exists -> likely typo
                needsLinkRecovery = true
            }
        }

        return DescriptionNavLinks(
            firstId = firstId,
            prevId = prevId,
            nextId = nextId,
            lastId = lastId,
            numberedLinks = numbered.sortedBy { it.explicitNumber ?: Int.MAX_VALUE },
            rawLinkedIds = rawLinkedIds.toList(),
            hadSelfLink = hadSelfLink,
            hadDuplicatePrevNext = hadDuplicatePrevNext,
            hadSwappedPrevNext = hadSwappedPrevNext,
            needsLinkRecovery = needsLinkRecovery,
            autoCorrectedCount = autoCorrected
        )
    }

    private fun classifyAnchorRole(text: String, beforeCtx: String): LinkRole? {
        if (text.isNotEmpty() && !GENERIC_ANCHOR_TEXT_REGEX.matches(text)) {
            when {
                LINK_PREV_REGEX.containsMatchIn(text) -> return LinkRole.PREV
                LINK_NEXT_REGEX.containsMatchIn(text) -> return LinkRole.NEXT
                LINK_FIRST_REGEX.containsMatchIn(text) -> return LinkRole.FIRST
                LINK_LAST_REGEX.containsMatchIn(text) -> return LinkRole.LAST
            }
        }
        // Fallback: check label immediately preceding the anchor (e.g. `Prev: <a href="...">here</a>`)
        if (beforeCtx.isNotEmpty()) {
            when {
                CONTEXT_PREV_TAIL_REGEX.containsMatchIn(beforeCtx) -> return LinkRole.PREV
                CONTEXT_NEXT_TAIL_REGEX.containsMatchIn(beforeCtx) -> return LinkRole.NEXT
                CONTEXT_FIRST_TAIL_REGEX.containsMatchIn(beforeCtx) -> return LinkRole.FIRST
                CONTEXT_LAST_TAIL_REGEX.containsMatchIn(beforeCtx) -> return LinkRole.LAST
            }
        }
        return null
    }

    private fun extractNumberedLinkOrdinal(text: String, beforeCtx: String = ""): Int? {
        if (text.isNotEmpty() && !GENERIC_ANCHOR_TEXT_REGEX.matches(text)) {
            LINK_NUMBERED_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            LINK_BARE_NUM_REGEX.matchEntire(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
                if (n in 1..500) return n
            }
            LINK_ROMAN_REGEX.matchEntire(text)?.groupValues?.getOrNull(1)?.let { roman ->
                parseRomanNumeral(roman)?.let { return it }
            }
            parseTitleSeries(text)?.let { parsed ->
                val n = parsed.primaryNumber
                if (n > 0) return n
            }
        }
        if (beforeCtx.isNotEmpty()) {
            CONTEXT_NUMBERED_TAIL_REGEX.find(beforeCtx)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
                if (n in 1..500) return n
            }
        }
        return null
    }

    /** Parses series title + volume/chapter/part/page/sub-page numbers from a submission title. */
    fun parseTitleSeries(rawTitle: String): ParsedTitleSeries? {
        val title = HtmlEntities.decodeDisplayText(rawTitle).replace(WHITESPACE_REGEX, " ").trim()
        if (title.length < 3) return null

        TITLE_VOL_CH_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val vol = m.groupValues[2].toIntOrNull() ?: return@let
            val ch = m.groupValues[3].toIntOrNull() ?: return@let
            if (base.length >= 2 && vol > 0 && ch > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    volume = vol,
                    chapter = ch,
                    rawEpisodeLabel = "Vol.$vol Ch.$ch"
                )
            }
        }

        TITLE_CH_PG_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val ch = m.groupValues[2].toIntOrNull() ?: return@let
            val pg = m.groupValues[3].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(4), m.groupValues.getOrNull(5))
            if (base.length >= 2) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = ch,
                    page = pg,
                    subOrder = sub,
                    rawEpisodeLabel = "Ch.$ch Pg.$pg"
                )
            }
        }

        TITLE_PREFIX_FRACTION_REGEX.matchEntire(title)?.let { m ->
            val num = m.groupValues[1].toIntOrNull() ?: return@let
            val den = m.groupValues[2].toIntOrNull() ?: return@let
            val base = cleanSeriesTitle(m.groupValues[3])
            val bogus = num > den + 2 || den > 500 || num <= 0 || den < 2
            if (base.length >= 2 && !bogus) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = num,
                    totalExpected = den,
                    rawEpisodeLabel = "$num/$den"
                )
            }
        }

        TITLE_FRACTION_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val num = m.groupValues[2].toIntOrNull() ?: return@let
            val den = m.groupValues[3].toIntOrNull() ?: return@let
            val looksLikeDate = (num in 1..12 && den in 13..31 && base.isEmpty()) || num > den + 2 || den > 500 || num <= 0 || den < 2
            if (base.length >= 2 && !looksLikeDate) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = num,
                    totalExpected = den,
                    rawEpisodeLabel = "$num/$den"
                )
            }
        }

        TITLE_PREFIX_KEYWORD_REGEX.matchEntire(title)?.let { m ->
            val kw = m.groupValues[1].lowercase(Locale.ROOT)
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            val base = cleanSeriesTitle(m.groupValues[5])
            if (base.length >= 2 && n > 0) {
                return when {
                    kw.startsWith("vol") || kw == "book" -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), volume = n, subOrder = sub, rawEpisodeLabel = "Vol.$n"
                    )
                    kw.startsWith("ch") -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), chapter = n, subOrder = sub, rawEpisodeLabel = "Ch.$n"
                    )
                    kw.startsWith("pg") || kw.startsWith("page") -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), page = n, subOrder = sub, rawEpisodeLabel = "Pg.$n"
                    )
                    else -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), part = n, subOrder = sub, rawEpisodeLabel = "Part $n"
                    )
                }
            }
        }

        TITLE_PREFIX_CJK_REGEX.matchEntire(title)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@let
            val unit = m.groupValues[2]
            val base = cleanSeriesTitle(m.groupValues[3])
            if (base.length >= 1 && n > 0) {
                val isChapter = unit in setOf("章", "话", "話", "回", "部", "篇", "集")
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = if (isChapter) n else 0,
                    page = if (isChapter) 0 else n,
                    rawEpisodeLabel = "第$n$unit"
                )
            }
        }

        TITLE_PREFIX_HASH_REGEX.matchEntire(title)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@let
            val base = cleanSeriesTitle(m.groupValues[2])
            if (base.length >= 2 && n in 1..999) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    rawEpisodeLabel = "#$n"
                )
            }
        }

        TITLE_VOLUME_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val vol = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 2 && vol > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    volume = vol,
                    rawEpisodeLabel = "Vol.$vol"
                )
            }
        }

        TITLE_CHAPTER_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val ch = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 2 && ch > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = ch,
                    subOrder = sub,
                    rawEpisodeLabel = "Ch.$ch"
                )
            }
        }

        TITLE_PART_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val pt = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 2 && pt > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    part = pt,
                    subOrder = sub,
                    rawEpisodeLabel = "Part $pt"
                )
            }
        }

        TITLE_PAGE_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val pg = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 2 && pg > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = pg,
                    subOrder = sub,
                    rawEpisodeLabel = "Pg.$pg"
                )
            }
        }

        TITLE_DAY_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val day = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 2 && day in 0..366) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = day,
                    subOrder = sub,
                    isCover = day == 0,
                    rawEpisodeLabel = "Day $day"
                )
            }
        }

        TITLE_ROMAN_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val kw = m.groupValues[2].lowercase(Locale.ROOT)
            val roman = m.groupValues[3]
            val n = parseRomanNumeral(roman) ?: return@let
            if (base.length >= 2) {
                return when {
                    kw.startsWith("vol") || kw == "book" -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), volume = n, rawEpisodeLabel = "Vol.$roman"
                    )
                    kw.startsWith("ch") -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), chapter = n, rawEpisodeLabel = "Ch.$roman"
                    )
                    else -> ParsedTitleSeries(
                        seriesTitle = base, seriesKey = normalizeSeriesKey(base), part = n, rawEpisodeLabel = "Part $roman"
                    )
                }
            }
        }

        TITLE_CJK_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val unit = m.groupValues[3]
            if (base.length >= 1 && n > 0) {
                val isChapter = unit in setOf("章", "话", "話", "回", "部", "篇", "集")
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = if (isChapter) n else 0,
                    page = if (isChapter) 0 else n,
                    rawEpisodeLabel = "第$n$unit"
                )
            }
        }

        TITLE_CJK_POS_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val pos = m.groupValues[2]
            val ord = when {
                pos.startsWith("上") || pos.startsWith("前") -> 1
                pos.startsWith("中") -> 2
                else -> 3
            }
            if (base.length >= 2) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    part = ord,
                    rawEpisodeLabel = pos
                )
            }
        }

        TITLE_HASH_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 2 && n in 1..999) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    subOrder = sub,
                    rawEpisodeLabel = "#$n"
                )
            }
        }

        TITLE_BRACKET_NUM_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 3 && n in 1..500) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    rawEpisodeLabel = "($n)"
                )
            }
        }

        TITLE_DELIM_NUM_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = parseSubOrder(m.groupValues.getOrNull(3), m.groupValues.getOrNull(4))
            if (base.length >= 3 && n in 1..500) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    subOrder = sub,
                    rawEpisodeLabel = "#$n"
                )
            }
        }

        TITLE_SPACE_NUM_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val words = normalizeSeriesKey(base).split(' ').filter { it.isNotEmpty() }
            val lastWord = words.lastOrNull().orEmpty()
            if (words.size >= 2 && n in 2..50 && lastWord !in SPACE_NUM_BLOCKED_LAST_WORDS) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    part = n,
                    rawEpisodeLabel = "Part $n"
                )
            }
        }

        TITLE_SPECIAL_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val kw = m.groupValues[2].lowercase(Locale.ROOT)
            val cover = kw.contains("cover") || kw.contains("title") || kw.contains("prologue") ||
                kw.contains("intro") || kw in setOf("封面", "序章", "序幕", "引子", "楔子")
            if (base.length >= 2) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    isCover = cover,
                    isEpilogue = !cover,
                    rawEpisodeLabel = m.groupValues[2]
                )
            }
        }

        return null
    }

    /**
     * Detects whether a submission belongs to a comic/story series and returns a [SeriesHint] for
     * displaying the one-tap waterfall/spliced-reader banner in PostDetailScreen.
     */
    fun detectSeriesHint(
        submission: Submission,
        authorFeedItems: List<Submission> = emptyList()
    ): SeriesHint? {
        val navLinks = extractDescriptionNavLinks(submission.description, submission.id)
        val titleSeries = parseTitleSeries(submission.title)
        val titleKey = titleSeries?.seriesKey.orEmpty()

        // Prefer a folder that actually matches this specific series title (never a broad catch-all
        // category like "Bellies by Type - Sequences / Comics" which mixes unrelated series together).
        val titleMatchedFolder = if (titleKey.isNotEmpty()) {
            submission.folders.firstOrNull { folder ->
                if (isGenericCategoryFolder(folder.name)) return@firstOrNull false
                val fk = normalizeSeriesKey(folder.name)
                keysMatch(fk, titleKey) || (titleKey.length >= 6 && fk.contains(titleKey))
            }
        } else {
            null
        }
        val dedicatedSeriesFolder = titleMatchedFolder ?: if (titleSeries == null) {
            submission.folders.firstOrNull { folder ->
                folder.count >= 2 &&
                    !isGenericCategoryFolder(folder.name) &&
                    COMIC_FOLDER_HINT_REGEX.containsMatchIn(folder.name)
            }
        } else {
            null
        }

        val effectiveKey = titleKey.ifEmpty {
            dedicatedSeriesFolder?.name?.let { normalizeSeriesKey(it) }.orEmpty()
        }
        val baseTitleKey = normalizeSeriesKey(submission.title)
        val relatedFromFeed = if (effectiveKey.isNotEmpty() || baseTitleKey.length >= 6) {
            val lookupKey = effectiveKey.ifEmpty { baseTitleKey }
            authorFeedItems.count { candidate ->
                candidate.id != submission.id &&
                    matchesSeriesCandidate(candidate, lookupKey, submission.authorUsername)
            }
        } else {
            0
        }

        val isSeries = navLinks.hasSeriesLinks ||
            titleSeries != null ||
            relatedFromFeed >= 1 ||
            (dedicatedSeriesFolder != null && dedicatedSeriesFolder.count >= 2)

        if (!isSeries) return null

        val displayTitle = titleSeries?.seriesTitle
            ?: dedicatedSeriesFolder?.name?.let { cleanSeriesTitle(it) }?.takeIf { it.isNotEmpty() }
            ?: cleanSeriesTitle(submission.title)

        return SeriesHint(
            displayTitle = displayTitle.ifEmpty { HtmlEntities.decodeDisplayText(submission.title) },
            seriesKey = titleKey.ifEmpty { normalizeSeriesKey(displayTitle) },
            navLinks = navLinks,
            titleSeries = titleSeries,
            matchingFolder = dedicatedSeriesFolder,
            knownRelatedCount = relatedFromFeed,
            isStory = isStorySubmission(submission)
        )
    }

    /**
     * Builds the primary FA search query for finding all episodes of a title-based series.
     */
    fun buildAuthorTitleSearchQuery(authorUsername: String, seriesTitle: String): String {
        val cleanTitle = seriesTitle
            .replace(Regex("""["'@()\[\]|]"""), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        val words = cleanTitle.split(' ').filter { it.length >= 2 }.take(6)
        val titleQuery = if (words.isNotEmpty()) words.joinToString(" ") else cleanTitle
        val author = authorUsername.trim().lowercase(Locale.ROOT)
        return if (author.isNotEmpty() && titleQuery.isNotEmpty()) {
            "@lower $author $titleQuery"
        } else {
            titleQuery
        }
    }

    /** Checks whether [candidate] belongs to the same author and matches [targetSeriesKey]. */
    fun matchesSeriesCandidate(
        candidate: Submission,
        targetSeriesKey: String,
        expectedAuthorUsername: String
    ): Boolean {
        if (targetSeriesKey.isBlank()) return false
        val expectedAuthor = expectedAuthorUsername.trim().lowercase(Locale.ROOT)
        if (expectedAuthor.isNotEmpty()) {
            val candUser = candidate.authorUsername.trim().lowercase(Locale.ROOT)
            val candDisplay = candidate.author.trim().lowercase(Locale.ROOT)
            val authorOk = candUser.isEmpty() ||
                candUser == expectedAuthor ||
                candDisplay == expectedAuthor
            if (!authorOk) return false
        }

        val parsed = parseTitleSeries(candidate.title)
        if (parsed != null && keysMatch(parsed.seriesKey, targetSeriesKey)) {
            return true
        }
        val fullKey = normalizeSeriesKey(candidate.title)
        return keysMatch(fullKey, targetSeriesKey)
    }

    private fun keysMatch(candidateKey: String, targetKey: String): Boolean {
        if (candidateKey.isEmpty() || targetKey.isEmpty()) return false
        if (candidateKey == targetKey) return true
        val targetTokens = targetKey.split(' ').filter { it.isNotEmpty() }
        if (targetTokens.size >= 2 || targetKey.length >= 6) {
            if (candidateKey.startsWith("$targetKey ") || candidateKey == targetKey) return true
            if (targetKey.startsWith("$candidateKey ") && candidateKey.length >= 6) return true
        }
        return false
    }

    /**
     * Sorts title-matched candidates into natural ascending reading order
     * (Cover -> Volume -> Chapter -> Part -> Page -> SubOrder -> numeric submission ID tie-breaker).
     */
    fun sortSeriesSubmissions(submissions: List<Submission>): List<Submission> {
        return submissions
            .distinctBy { it.id }
            .sortedWith { a, b ->
                val pa = parseTitleSeries(a.title)
                val pb = parseTitleSeries(b.title)
                when {
                    pa != null && pb != null -> {
                        val cmp = pa.compareTo(pb)
                        if (cmp != 0) cmp else comparePostIds(a.id, b.id)
                    }
                    pa == null && pb != null -> {
                        val keyA = normalizeSeriesKey(a.title)
                        when {
                            pb.isCover -> 1
                            keyA == pb.seriesKey && pb.primaryNumber >= 2 -> -1
                            else -> comparePostIds(a.id, b.id)
                        }
                    }
                    pa != null && pb == null -> {
                        val keyB = normalizeSeriesKey(b.title)
                        when {
                            pa.isCover -> -1
                            keyB == pa.seriesKey && pa.primaryNumber >= 2 -> 1
                            else -> comparePostIds(a.id, b.id)
                        }
                    }
                    else -> comparePostIds(a.id, b.id)
                }
            }
    }

    internal fun comparePostIds(a: String, b: String): Int {
        val la = a.toLongOrNull()
        val lb = b.toLongOrNull()
        return if (la != null && lb != null) la.compareTo(lb) else a.compareTo(b)
    }
}
