package com.furflix.app.data.model

import java.util.Locale

/**
 * Pure-Kotlin comic / episodic series parser & matcher for FurAffinity submissions.
 *
 * Handles both:
 * 1. Explicit HTML navigation links inside the submission description
 *    (`<<< PREV | FIRST | NEXT >>>`, numbered page tables, etc., e.g. FA #57724812, #67130181).
 * 2. Series title patterns when the author omits prev/next links in the description
 *    (`What A Birthday Boy Wants- | Part 24` #67370075, `The Knot Tightens - Pg 7` #67130181,
 *    `Foundations of Creation - Chapter 18` #57724812, `Title (3/12)`, `Title 3/12`, `Title pt3`,
 *    `Title #04`, `标题 第3页`, etc.) so the resolver can query FA search / author folders and
 *    assemble the entire ordered book automatically.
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
        val numberedLinks: List<DescriptionNavLink> = emptyList()
    ) {
        val hasChainLinks: Boolean
            get() = firstId != null || prevId != null || nextId != null || lastId != null

        val hasSeriesLinks: Boolean
            get() = hasChainLinks || numberedLinks.size >= 2
    }

    /**
     * Structured episode/page metadata extracted from a submission title.
     * [sortKey] orders pages naturally: Cover/Prologue first, then chapter -> part -> page -> subPage.
     */
    data class ParsedTitleSeries(
        val seriesTitle: String,
        val seriesKey: String,
        val chapter: Int = 0,
        val part: Int = 0,
        val page: Int = 0,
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
            if (chapter != other.chapter) return chapter.compareTo(other.chapter)
            if (part != other.part) return part.compareTo(other.part)
            return page.compareTo(other.page)
        }
    }

    /**
     * Lightweight detection hint computed synchronously on PostDetailScreen to decide whether
     * to surface the one-tap "Generate Comic/Series Waterfall Reader" banner.
     */
    data class SeriesHint(
        val displayTitle: String,
        val seriesKey: String,
        val navLinks: DescriptionNavLinks,
        val titleSeries: ParsedTitleSeries?,
        val matchingFolder: GalleryFolder?,
        val knownRelatedCount: Int
    ) {
        val hasDescriptionLinks: Boolean get() = navLinks.hasSeriesLinks
        val needsTitleSearch: Boolean get() = !navLinks.hasChainLinks && titleSeries != null
    }

    private val ANCHOR_REGEX = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']*?/view/(\d+)/?[^"']*)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val NON_ALNUM_KEY_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val TRAILING_SEP_REGEX = Regex("""[\s\-–—|:;,·•/\\(\[\{]+$""")
    private val LEADING_SEP_REGEX = Regex("""^[\s\-–—|:;,·•/\\)\]]+""")

    // Description link classifiers
    private val LINK_FIRST_REGEX = Regex(
        """\b(first|start|beginning|cover|page\s*0?1|pg\.?\s*0?1|part\s*0?1|ch(?:apter)?\.?\s*0?1)\b|首页|第一页|第一章|第一话|封面""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_PREV_REGEX = Regex(
        """\b(prev(?:ious)?|back)\b|<{2,}|^\s*<\s*$|上一[页话章回]|前[一]?[页话章]""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_NEXT_REGEX = Regex(
        """\b(next|continue|forward)\b|>{2,}|^\s*>\s*$|下一[页话章回]|后[一]?[页话章]""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_LAST_REGEX = Regex(
        """\b(last|latest|newest|end|final)\b|末页|最新|最终[页话章]""",
        RegexOption.IGNORE_CASE
    )
    private val LINK_NUMBERED_REGEX = Regex(
        """(?:^|[\s(\[])(?:page|pg\.?|p\.?|part|pt\.?|chapter|ch\.?|ep(?:isode)?\.?|#|第)\s*(\d{1,4})(?:\s*[页话章回])?(?:\s*/\s*\d{1,4})?(?:[\s)\]]|$)""",
        RegexOption.IGNORE_CASE
    )

    // Title series patterns (ordered most specific -> most general)
    // 1. Combined Chapter + Page: "Title Ch.2 Pg.5" / "Title Chapter 1 Page 3"
    private val TITLE_CH_PG_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*(?:chapter|ch\.?)\s*(\d{1,4})\s*[\-–—|:·,\s]*(?:page|pg\.?|p\.?|part|pt\.?)\s*(\d{1,4})\b.*$""",
        RegexOption.IGNORE_CASE
    )
    // 2. Fraction pattern: "Title (3/12)", "Title [03/12]", "Title - 3/12", "Title 3 of 12"
    private val TITLE_FRACTION_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*(?:(?:page|pg\.?|p\.?|part|pt\.?)\s*)?(\d{1,4})\s*(?:/|of)\s*(\d{1,4})\s*[\)\]]?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 3. Explicit Chapter: "Foundations of Creation - Chapter 18", "Title Ch. 4"
    private val TITLE_CHAPTER_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*(?:chapter|ch\.?)\s*#?\s*(\d{1,4})(?:\s*[\)\]])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 4. Explicit Part / Episode: "What A Birthday Boy Wants- | Part 24", "Title Part3", "Title Pt. 2", "Title Ep 5"
    private val TITLE_PART_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*(?:part|pt\.?|episode|ep\.?|act)\s*#?\s*(\d{1,4})(?:\s*[\)\]])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 5. Explicit Page: "The Knot Tightens - Pg 7", "Title Page 12", "Title P.4", "Title p05"
    private val TITLE_PAGE_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*(?:page|pg\.?|p\.?)\s*#?\s*(\d{1,4})(?:\s*[\)\]])?(?:\s*[\-–—|:].*)?$""",
        RegexOption.IGNORE_CASE
    )
    // 6. CJK chapter/part/page: "作品名 第3页", "作品名 第12话", "作品名 第4章"
    private val TITLE_CJK_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[【]*\s*第\s*(\d{1,4})\s*([页頁话話章回部篇])\s*[\)\]】]?(?:\s*[\-–—|:].*)?$"""
    )
    // 7. Hash episode number: "Title #12", "Title - #05"
    private val TITLE_HASH_REGEX = Regex(
        """^(.*?)\s*[\-–—|:·,(\[]*\s*#\s*(\d{1,4})(?:\s*[\)\]])?$"""
    )
    // 8. Delimited trailing number: "Title - 04", "Title | 12" (avoid years 1900..2099!)
    private val TITLE_DELIM_NUM_REGEX = Regex(
        """^(.{3,}?)\s*(?:[\-–—|:]\s*|page\s+|pg\s+)(\d{1,3})\s*$""",
        RegexOption.IGNORE_CASE
    )
    // 9. Cover / Prologue / Epilogue companion pages: "Title - Cover", "Title | Prologue"
    private val TITLE_SPECIAL_REGEX = Regex(
        """^(.{3,}?)\s*[\-–—|:·(\[]+\s*(cover|title\s*page|prologue|intro|epilogue|finale|bonus|extra|封面|序章|尾声|番外)\s*[\)\]]?$""",
        RegexOption.IGNORE_CASE
    )

    private val COMIC_FOLDER_HINT_REGEX = Regex(
        """\b(comic|comics|series|manga|story|stories|chapter|chapters|sequence|sequence)\b|漫画|本子|连载|系列|合集""",
        RegexOption.IGNORE_CASE
    )

    fun normalizeSeriesKey(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(NON_ALNUM_KEY_REGEX, " ")
            .trim()
            .replace(WHITESPACE_REGEX, " ")

    private fun cleanSeriesTitle(raw: String): String =
        raw.trim()
            .replace(TRAILING_SEP_REGEX, "")
            .replace(LEADING_SEP_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()

    private fun stripHtml(html: String): String =
        html.replace(HTML_TAG_REGEX, " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&nbsp;", " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()

    /** Extracts directional (`FIRST`, `PREV`, `NEXT`, `LAST`) and numbered `/view/{id}/` links from description HTML. */
    fun extractDescriptionNavLinks(descriptionHtml: String, currentPostId: String = ""): DescriptionNavLinks {
        if (descriptionHtml.isBlank()) return DescriptionNavLinks()
        var firstId: String? = null
        var prevId: String? = null
        var nextId: String? = null
        var lastId: String? = null
        val numbered = ArrayList<DescriptionNavLink>()
        val seenNumberedIds = HashSet<String>()

        for (m in ANCHOR_REGEX.findAll(descriptionHtml)) {
            val postId = m.groupValues[2].trim()
            if (postId.isEmpty() || postId == currentPostId) continue
            val text = stripHtml(m.groupValues[3])
            if (text.isEmpty()) continue

            when {
                LINK_PREV_REGEX.containsMatchIn(text) && prevId == null -> prevId = postId
                LINK_NEXT_REGEX.containsMatchIn(text) && nextId == null -> nextId = postId
                LINK_FIRST_REGEX.containsMatchIn(text) && firstId == null -> firstId = postId
                LINK_LAST_REGEX.containsMatchIn(text) && lastId == null -> lastId = postId
                else -> {
                    val numMatch = LINK_NUMBERED_REGEX.find(text)
                    val num = numMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (num != null && seenNumberedIds.add(postId)) {
                        numbered.add(
                            DescriptionNavLink(
                                postId = postId,
                                role = LinkRole.NUMBERED,
                                label = text,
                                explicitNumber = num
                            )
                        )
                    }
                }
            }
        }

        return DescriptionNavLinks(
            firstId = firstId,
            prevId = prevId,
            nextId = nextId,
            lastId = lastId,
            numberedLinks = numbered.sortedBy { it.explicitNumber ?: Int.MAX_VALUE }
        )
    }

    /** Parses series title + episode/part/page numbers from a submission title. */
    fun parseTitleSeries(rawTitle: String): ParsedTitleSeries? {
        val title = rawTitle.replace(WHITESPACE_REGEX, " ").trim()
        if (title.length < 3) return null

        TITLE_CH_PG_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val ch = m.groupValues[2].toIntOrNull() ?: return@let
            val pg = m.groupValues[3].toIntOrNull() ?: return@let
            if (base.length >= 2) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = ch,
                    page = pg,
                    rawEpisodeLabel = "Ch.$ch Pg.$pg"
                )
            }
        }

        TITLE_FRACTION_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val num = m.groupValues[2].toIntOrNull() ?: return@let
            val den = m.groupValues[3].toIntOrNull() ?: return@let
            // Filter out calendar dates like 12/25 or 2026/05 and bogus 0/0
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

        TITLE_CHAPTER_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val ch = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 2 && ch > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = ch,
                    rawEpisodeLabel = "Ch.$ch"
                )
            }
        }

        TITLE_PART_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val pt = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 2 && pt > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    part = pt,
                    rawEpisodeLabel = "Part $pt"
                )
            }
        }

        TITLE_PAGE_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val pg = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 2 && pg > 0) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = pg,
                    rawEpisodeLabel = "Pg.$pg"
                )
            }
        }

        TITLE_CJK_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            val unit = m.groupValues[3]
            if (base.length >= 1 && n > 0) {
                val isChapter = unit in setOf("章", "话", "話", "回", "部", "篇")
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    chapter = if (isChapter) n else 0,
                    page = if (isChapter) 0 else n,
                    rawEpisodeLabel = "第$n$unit"
                )
            }
        }

        TITLE_HASH_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 2 && n in 1..999) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    rawEpisodeLabel = "#$n"
                )
            }
        }

        TITLE_DELIM_NUM_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val n = m.groupValues[2].toIntOrNull() ?: return@let
            if (base.length >= 3 && n in 1..500) {
                return ParsedTitleSeries(
                    seriesTitle = base,
                    seriesKey = normalizeSeriesKey(base),
                    page = n,
                    rawEpisodeLabel = "#$n"
                )
            }
        }

        TITLE_SPECIAL_REGEX.matchEntire(title)?.let { m ->
            val base = cleanSeriesTitle(m.groupValues[1])
            val kw = m.groupValues[2].lowercase(Locale.ROOT)
            val cover = kw.contains("cover") || kw.contains("title") || kw.contains("prologue") ||
                kw.contains("intro") || kw == "封面" || kw == "序章"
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
     * Detects whether a submission belongs to a comic/series and returns a [SeriesHint] for
     * displaying the one-tap waterfall banner in PostDetailScreen.
     */
    fun detectSeriesHint(
        submission: Submission,
        authorFeedItems: List<Submission> = emptyList()
    ): SeriesHint? {
        val navLinks = extractDescriptionNavLinks(submission.description, submission.id)
        val titleSeries = parseTitleSeries(submission.title)
        val titleKey = titleSeries?.seriesKey.orEmpty()

        // Find a folder on the submission that clearly matches the series title or is comic-named
        val matchingFolder = submission.folders.firstOrNull { folder ->
            val fk = normalizeSeriesKey(folder.name)
            (titleKey.isNotEmpty() && (fk == titleKey || fk.contains(titleKey) || titleKey.contains(fk))) ||
                (folder.count >= 2 && COMIC_FOLDER_HINT_REGEX.containsMatchIn(folder.name))
        }

        val relatedFromFeed = if (titleKey.isNotEmpty()) {
            authorFeedItems.count { candidate ->
                candidate.id != submission.id &&
                    matchesSeriesCandidate(candidate, titleKey, submission.authorUsername)
            }
        } else {
            0
        }

        val isSeries = navLinks.hasSeriesLinks ||
            titleSeries != null ||
            relatedFromFeed >= 1 ||
            (matchingFolder != null && matchingFolder.count >= 2 &&
                (titleKey.isNotEmpty() || COMIC_FOLDER_HINT_REGEX.containsMatchIn(matchingFolder.name)))

        if (!isSeries) return null

        val displayTitle = titleSeries?.seriesTitle
            ?: matchingFolder?.name?.let { cleanSeriesTitle(it) }?.takeIf { it.isNotEmpty() }
            ?: cleanSeriesTitle(submission.title)

        return SeriesHint(
            displayTitle = displayTitle.ifEmpty { submission.title },
            seriesKey = titleKey.ifEmpty { normalizeSeriesKey(displayTitle) },
            navLinks = navLinks,
            titleSeries = titleSeries,
            matchingFolder = matchingFolder,
            knownRelatedCount = relatedFromFeed
        )
    }

    /**
     * Builds the primary FA search query for finding all episodes of a title-based series
     * (e.g. `@lower lizardlars "What A Birthday Boy Wants"` -> clean tokens for FA Sphinx search).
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
        // Allow prefix match when targetKey has at least 2 tokens or 6 chars (e.g. subtitle added to Cover/Part 1)
        val targetTokens = targetKey.split(' ').filter { it.isNotEmpty() }
        if (targetTokens.size >= 2 || targetKey.length >= 6) {
            if (candidateKey.startsWith("$targetKey ") || candidateKey == targetKey) return true
            if (targetKey.startsWith("$candidateKey ") && candidateKey.length >= 6) return true
        }
        return false
    }

    /**
     * Sorts title-matched candidates into natural ascending reading order
     * (Cover -> Chapter -> Part -> Page -> numeric submission ID tie-breaker).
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
                    pa != null && pa.isCover -> -1
                    pb != null && pb.isCover -> 1
                    else -> comparePostIds(a.id, b.id)
                }
            }
    }

    private fun comparePostIds(a: String, b: String): Int {
        val la = a.toLongOrNull()
        val lb = b.toLongOrNull()
        return if (la != null && lb != null) la.compareTo(lb) else a.compareTo(b)
    }
}
