package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.GalleryFolder
import com.furflix.app.data.model.Journal
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.WatchlistUser
import com.furflix.app.translate.data.HtmlEntities
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Evaluator
import org.jsoup.select.QueryParser
import java.net.URLDecoder
import java.util.Locale

/**
 * FA 列表/画廊/消息中心/文件夹/日志列表/关注列表的预编译高性能 HTML 解析器。
 *
 * 优化要点：
 *  - 所有 CSS 选择器通过 [QueryParser.parse] 进程级预编译为 [Evaluator]，避免每页/每卡片重复解析选择器字符串；
 *  - 所有正则预编译为常量；数字抽取改用零正则分配的 [extractDigitsInt]；
 *  - [parseFigure]（单页执行 72 次）改用直接标签遍历（`getElementsByTag("img")` + `figcaption` 单次扫锚点），
 *    从每卡片 6 次 CSS 选择器求值（432 次/页）降至 0 次 CSS 解析。
 */
internal object FaHtmlParsers {

    private const val FA_BASE = FurAffinityScraper.FA_BASE

    private val FIG_USER_CLASS_REGEX = Regex("(?:^|\\s)u-([a-zA-Z0-9._~-]+)(?=\\s|$)")
    private val FOLDER_HREF_REGEX = Regex("/gallery/([^/]+)/folder/(\\d+)/([^/?#]+)")
    private val FOLDER_TITLE_COUNT_REGEX = Regex("([\\d,]+)\\s*submissions", RegexOption.IGNORE_CASE)
    private val FOLDER_TEXT_COUNT_REGEX = Regex("[(\\[]\\s*([\\d,]+)")
    private val WHITESPACE_REGEX = Regex("\\s+")

    // 预编译 Jsoup Evaluator（线程安全，全局复用）
    private val EV_GUEST_GATE: Evaluator = QueryParser.parse(".redirect-message")
    private val EV_MSG_CENTER_FIGURES: Evaluator = QueryParser.parse(
        "#messagecenter-submissions section figure, " +
            "#messagecenter-new-submissions figure, " +
            "div#messagecenter-submissions figure"
    )
    private val EV_SID_FIGURES: Evaluator = QueryParser.parse("figure[id^=\"sid-\"]")
    private val EV_SEARCH_FIGURES: Evaluator = QueryParser.parse(
        "section#gallery-browse figure, section#gallery-search-results figure, " +
            "section#gallery-gallery figure, section#gallery-scraps figure, section#gallery-favorites figure"
    )
    private val EV_FALLBACK_FIGURES: Evaluator = QueryParser.parse("figure[id^=\"sid-\"], figure[id^=\"id-\"]")
    private val EV_GALLERY_OWNER_NAME: Evaluator = QueryParser.parse(
        "userpage-nav-user-details .c-usernameBlock__displayName, " +
            ".userpage-flex-container .c-usernameBlock__displayName, " +
            ".username-in-nav-bar .c-usernameBlock__displayName, " +
            "userpage-nav-header .c-usernameBlock__displayName"
    )
    private val EV_FOLDER_CONTAINER_1: Evaluator = QueryParser.parse(".folder-list .user-folders")
    private val EV_FOLDER_CONTAINER_2: Evaluator = QueryParser.parse(".user-folders")
    private val EV_FOLDER_CONTAINER_3: Evaluator = QueryParser.parse(".folder-list")
    private val EV_FOLDER_ANCHOR: Evaluator = QueryParser.parse("a[href*=/folder/]")
    private val EV_JOURNAL_OLDER_FORM: Evaluator = QueryParser.parse("form[action*=\"/journals/\"]")
    private val EV_JOURNAL_SECTIONS: Evaluator = QueryParser.parse("div.content section")
    private val EV_JOURNAL_HEADER_H2: Evaluator = QueryParser.parse(".section-header h2")
    private val EV_POPUP_DATE: Evaluator = QueryParser.parse("span.popup_date")
    private val EV_CONTENT_RATING: Evaluator = QueryParser.parse("span[class*=c-contentRating]")
    private val EV_JOURNAL_BODY: Evaluator = QueryParser.parse(".journal-body")
    private val EV_JOURNAL_COMMENT_COUNT: Evaluator = QueryParser.parse(".section-footer a span.font-large")
    private val EV_WATCHLIST_ITEMS: Evaluator = QueryParser.parse("div.watch-list-items")
    private val EV_WATCHLIST_USER_LINK: Evaluator = QueryParser.parse("a[href*=\"/user/\"]")
    private val EV_WATCHLIST_DISPLAY_NAME: Evaluator = QueryParser.parse(".c-usernameBlockSimple__displayName")
    private val EV_WATCHLIST_NEXT_BTN: Evaluator = QueryParser.parse("div.section-footer div.floatright form button[type=\"submit\"]")
    private val EV_SITE_BANNER: Evaluator = QueryParser.parse("site-banner picture img, site-banner img, img[usemap*=banner-map]")
    private val EV_LOGGED_IN_AVATAR: Evaluator = QueryParser.parse("a.loggedin_user_avatar, a:has(img.loggedin_user_avatar)")
    private val EV_NAV_USER_LINK: Evaluator = QueryParser.parse(".nav-user-menu a[href^=\"/user/\"], ul.navhideonmobile a[href^=\"/user/\"]")
    private val EV_ANY_USER_LINK: Evaluator = QueryParser.parse("a[href^=\"/user/\"]")

    /** 统一清洗标题/目录/作者等展示文本：解开 FA 双重转义实体并把 NBSP 等归一化为普通空格。 */
    internal fun sanitizeDisplayText(raw: String): String =
        HtmlEntities.decodeDisplayText(raw).replace(WHITESPACE_REGEX, " ").trim()

    /** 零正则分配的数字抽取：过滤非数字字符并解析为非负 Int。 */
    internal fun extractDigitsInt(raw: String?): Int? {
        if (raw.isNullOrEmpty()) return null
        var acc = 0L
        var found = false
        for (i in 0 until raw.length) {
            val c = raw[i]
            if (c in '0'..'9') {
                found = true
                acc = acc * 10L + (c - '0')
                if (acc > Int.MAX_VALUE) return Int.MAX_VALUE
            }
        }
        return if (found) acc.toInt() else null
    }

    /** 站内相对/协议相对链接 → 绝对 https 链接（FA 静态资源常用 //d.furaffinity.net 形态）。 */
    internal fun absoluteFaUrl(url: String): String = when {
        url.isEmpty() -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("http") -> url
        url.startsWith("/") -> "$FA_BASE$url"
        else -> "$FA_BASE/$url"
    }

    /** 门页识别：System Message 里“registered users only”是所有者隐私门的固定文案。 */
    internal fun isGuestGate(doc: Document): Boolean =
        doc.selectFirst(EV_GUEST_GATE)?.text()
            ?.contains("registered users only", ignoreCase = true) == true

    internal fun extractLoggedInUsername(doc: Document): String? {
        val avatarLink = doc.selectFirst(EV_LOGGED_IN_AVATAR)
        var name = avatarLink?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")
        if (name.isNullOrEmpty()) {
            val usernameEl = doc.selectFirst(EV_NAV_USER_LINK)
            name = usernameEl?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")
                ?.takeIf { it.isNotEmpty() }
                ?: usernameEl?.text()?.trim()
        }
        if (!name.isNullOrEmpty() && name != "Logged in") {
            return name
        }
        val alt = doc.selectFirst(EV_ANY_USER_LINK)
        val altHref = alt?.attr("href")?.trim('/')?.removePrefix("user/")?.substringBefore("/")
        val altName = altHref?.takeIf { it.isNotEmpty() } ?: alt?.text()?.trim()
        return altName?.takeIf { it.isNotEmpty() && !it.contains(" ") && it.length < 40 }
    }

    internal fun parseSiteBannerUrl(doc: Document): String? {
        val el = doc.select(EV_SITE_BANNER).firstOrNull { candidate ->
            val raw = candidate.attr("src").trim()
            !raw.contains("/themes/", ignoreCase = true)
        }
        val src = el?.let { img ->
            img.attr("src").trim().ifEmpty { img.attr("data-src").trim() }.ifEmpty {
                img.parent()?.selectFirst("source[srcset]")?.attr("srcset")
                    ?.substringBefore(" ")?.substringBefore(",")?.trim().orEmpty()
            }
        }
        return src?.takeIf { it.isNotBlank() }?.let {
            when {
                it.startsWith("http", ignoreCase = true) -> it
                it.startsWith("//") -> "https:$it"
                else -> "$FA_BASE/${it.trimStart('/')}"
            }
        }
    }

    internal fun parseMessageCenterSubmissions(doc: Document): List<Submission> {
        val figures = doc.select(EV_MSG_CENTER_FIGURES)
        AppLog.debug("FurScraper", "parseMessageCenter: found ${figures.size} figures")
        val target = if (figures.isNotEmpty()) {
            figures
        } else {
            val fallback = doc.select(EV_SID_FIGURES)
            AppLog.debug("FurScraper", "parseMessageCenter fallback: ${fallback.size} sid- figures")
            fallback
        }
        val out = ArrayList<Submission>(target.size)
        for (fig in target) {
            parseFigure(fig, sidPrefix = "sid-")?.let { out.add(it) }
        }
        return out
    }

    internal fun extractGalleryOwnerDisplayName(doc: Document, fallbackUsername: String): String {
        val nameEl = doc.select(EV_GALLERY_OWNER_NAME)
            .firstOrNull { el -> !hasHeaderAncestor(el) }
        val name = nameEl?.text()?.trim()
            ?.removePrefix("~")?.removePrefix("!")?.removePrefix("@")?.trim()
        return if (!name.isNullOrEmpty()) name else fallbackUsername
    }

    internal fun hasHeaderAncestor(el: Element): Boolean {
        var cur = el.parent()
        while (cur != null) {
            if (cur.id() == "header") return true
            cur = cur.parent()
        }
        return false
    }

    internal fun parseSearchResults(
        doc: Document,
        defaultAuthor: String = "",
        defaultAuthorUsername: String = ""
    ): List<Submission> {
        val figures = doc.select(EV_SEARCH_FIGURES)
        AppLog.debug("FurScraper", "parseSearch: found ${figures.size} figures")
        if (figures.isEmpty()) {
            val fallback = doc.select(EV_FALLBACK_FIGURES)
            AppLog.debug("FurScraper", "parseSearch fallback: ${fallback.size} figures")
            val out = ArrayList<Submission>(fallback.size)
            for (fig in fallback) {
                val prefix = if (fig.id().startsWith("sid-")) "sid-" else "id-"
                parseFigure(
                    figure = fig,
                    sidPrefix = prefix,
                    defaultAuthor = defaultAuthor,
                    defaultAuthorUsername = defaultAuthorUsername
                )?.let { out.add(it) }
            }
            return out
        }
        val out = ArrayList<Submission>(figures.size)
        for (fig in figures) {
            parseFigure(
                figure = fig,
                sidPrefix = "sid-",
                defaultAuthor = defaultAuthor,
                defaultAuthorUsername = defaultAuthorUsername
            )?.let { out.add(it) }
        }
        return out
    }

    /**
     * 高频单卡片解析（72 次/画廊页）：直接按标签名遍历子元素，零 CSS 选择器编译。
     */
    internal fun parseFigure(
        figure: Element,
        sidPrefix: String,
        defaultAuthor: String = "",
        defaultAuthorUsername: String = ""
    ): Submission? {
        return try {
            val rawId = figure.id()
            val id = rawId.removePrefix(sidPrefix)
            if (id.isEmpty() || id == rawId) return null

            val imgEl = figure.getElementsByTag("img").firstOrNull()
            var thumbnailUrl = imgEl?.attr("src")?.trim().orEmpty()
            if (thumbnailUrl.isEmpty()) thumbnailUrl = imgEl?.attr("data-src")?.trim().orEmpty()
            if (thumbnailUrl.isNotEmpty() && !thumbnailUrl.startsWith("data:", ignoreCase = true)) {
                thumbnailUrl = absoluteFaUrl(thumbnailUrl)
            }

            val thumbWidth = imgEl?.attr("data-width")?.toFloatOrNull() ?: 0f
            val thumbHeight = imgEl?.attr("data-height")?.toFloatOrNull() ?: 0f
            val thumbRatio = if (thumbWidth > 0f && thumbHeight > 0f) thumbWidth / thumbHeight else 0f

            // 单次扫描 figcaption 内所有 <a>，同时提取标题与作者链接
            val caption = figure.getElementsByTag("figcaption").firstOrNull()
            var captionViewLink: Element? = null
            var captionAuthorLink: Element? = null
            var firstCaptionPAnchor: Element? = null
            var secondCaptionPAnchor: Element? = null
            var pAnchorIndex = 0
            if (caption != null) {
                for (a in caption.getElementsByTag("a")) {
                    val href = a.attr("href")
                    if (captionViewLink == null && href.contains("/view/")) {
                        captionViewLink = a
                    }
                    if (captionAuthorLink == null && href.contains("/user/")) {
                        captionAuthorLink = a
                    }
                    if (a.parent()?.normalName() == "p") {
                        if (pAnchorIndex == 0) firstCaptionPAnchor = a
                        else if (pAnchorIndex == 1) secondCaptionPAnchor = a
                        pAnchorIndex++
                    }
                }
            }

            var fallbackViewLink: Element? = null
            var fallbackAuthorLink: Element? = null
            if (captionViewLink == null || captionAuthorLink == null) {
                for (a in figure.getElementsByTag("a")) {
                    val href = a.attr("href")
                    if (fallbackViewLink == null && href.contains("/view/")) fallbackViewLink = a
                    if (fallbackAuthorLink == null && href.contains("/user/")) fallbackAuthorLink = a
                    if (fallbackViewLink != null && fallbackAuthorLink != null) break
                }
            }

            val rawTitle = captionViewLink?.text()?.trim()?.ifEmpty { null }
                ?: firstCaptionPAnchor?.text()?.trim()?.ifEmpty { null }
                ?: fallbackViewLink?.attr("title")?.trim()?.ifEmpty { null }
                ?: "Untitled"
            val title = sanitizeDisplayText(rawTitle).ifEmpty { "Untitled" }

            val authorLink = captionAuthorLink
                ?: secondCaptionPAnchor?.takeIf { it.attr("href").contains("/user/") }
                ?: fallbackAuthorLink
            val authorUrl = authorLink?.attr("href").orEmpty()
            val parsedUsername = if (authorUrl.contains("/user/")) {
                authorUrl.substringAfter("/user/").substringBefore("/")
            } else ""

            val figClass = figure.attr("class")
            val classUsername = if (parsedUsername.isEmpty()) {
                FIG_USER_CLASS_REGEX.find(figClass)?.groupValues?.getOrNull(1).orEmpty()
            } else ""
            val authorUsername = parsedUsername.ifEmpty { classUsername }.ifEmpty { defaultAuthorUsername }
            val author = authorLink?.text()?.trim().orEmpty()
                .ifEmpty { authorLink?.attr("title")?.trim().orEmpty() }
                .ifEmpty {
                    if (authorUsername.isNotEmpty() && authorUsername.equals(defaultAuthorUsername, true)) {
                        defaultAuthor
                    } else ""
                }
                .ifEmpty { classUsername }
                .ifEmpty { defaultAuthor }

            val rating = when {
                figClass.contains("r-adult") || figClass.contains("rating-adult") -> "Adult"
                figClass.contains("r-mature") || figClass.contains("rating-mature") -> "Mature"
                else -> "General"
            }

            val fileType = when {
                figClass.contains("t-video") || figClass.contains("t-embed") -> "Video"
                figClass.contains("t-audio") -> "Music"
                figClass.contains("t-flash") -> "Flash"
                figClass.contains("t-story") -> "Story"
                figClass.contains("t-poetry") -> "Poetry"
                figClass.contains("t-text") -> "Text"
                figClass.contains("t-image") -> "Image"
                else -> ""
            }

            Submission(
                id = id,
                title = title,
                author = author,
                authorUsername = authorUsername,
                thumbnailUrl = thumbnailUrl,
                thumbnailWidthOnHeightRatio = thumbRatio,
                rating = rating,
                favorites = 0,
                comments = 0,
                views = 0,
                fileType = fileType
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseGalleryFolders(doc: Document): List<GalleryFolder> {
        val container = doc.selectFirst(EV_FOLDER_CONTAINER_1)
            ?: doc.selectFirst(EV_FOLDER_CONTAINER_2)
            ?: doc.selectFirst(EV_FOLDER_CONTAINER_3)
            ?: return emptyList()

        val folders = ArrayList<GalleryFolder>()
        val seenIds = HashSet<String>()
        var group = ""
        var sawAny = false
        for (child in container.children()) {
            val h4 = child.getElementsByTag("h4").firstOrNull()
            if (h4 != null && child.selectFirst(EV_FOLDER_ANCHOR) == null) {
                val heading = h4.text().trim()
                if (!heading.equals("Gallery Folders", ignoreCase = true)) group = heading
                continue
            }
            val effectiveGroup = if (child.hasClass("default-group")) "" else group
            for (a in child.select(EV_FOLDER_ANCHOR)) {
                val folder = parseFolderAnchor(a, effectiveGroup) ?: continue
                if (seenIds.add(folder.id)) {
                    folders.add(folder)
                    sawAny = true
                }
            }
        }
        if (!sawAny) {
            for (a in doc.select(EV_FOLDER_ANCHOR)) {
                val text = a.text().trim()
                if (text.isEmpty() || text.startsWith("/") || text.contains("://")) continue
                val folder = parseFolderAnchor(a, "") ?: continue
                if (seenIds.add(folder.id)) {
                    folders.add(folder)
                }
            }
        }
        return folders
    }

    internal fun parseFolderAnchor(a: Element, fallbackGroup: String): GalleryFolder? {
        val hrefAttr = a.attr("href")
        val m = FOLDER_HREF_REGEX.find(hrefAttr) ?: return null
        val id = m.groupValues[2]
        val slug = m.groupValues[3]
        val href = m.value
        val group = a.getElementsByTag("strong").firstOrNull()?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallbackGroup
        val rawName = a.getElementsByTag("span").firstOrNull()?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: a.text().trim()
        val name = sanitizeDisplayText(
            if (rawName.isEmpty() || rawName.startsWith("/") || rawName.contains("://")) {
                runCatching {
                    URLDecoder.decode(slug.replace('-', ' ').replace('_', ' '), "UTF-8")
                }.getOrDefault(slug)
            } else rawName
        )
        val titleAttr = a.attr("title")
        val count = FOLDER_TITLE_COUNT_REGEX.find(titleAttr)?.groupValues?.get(1)?.let(::extractDigitsInt)
            ?: FOLDER_TEXT_COUNT_REGEX.find(a.text())?.groupValues?.get(1)?.let(::extractDigitsInt)
            ?: 0
        return GalleryFolder(
            id = id,
            name = name,
            href = href,
            thumbUrl = absoluteFaUrl(a.getElementsByTag("img").firstOrNull()?.attr("src")?.trim().orEmpty()),
            count = count,
            group = group
        )
    }

    internal fun parseUserJournalsPage(doc: Document): Pair<List<Journal>, String?> {
        val olderForm = doc.select(EV_JOURNAL_OLDER_FORM).firstOrNull { form ->
            val label = form.getElementsByTag("button").firstOrNull()?.text()
                ?: form.getElementsByTag("input").firstOrNull()?.attr("value")
                ?: ""
            label.contains("Older", ignoreCase = true)
        }
        val action = olderForm?.attr("action")
        val nextUrl = if (!action.isNullOrEmpty()) {
            if (action.startsWith("http")) action else "$FA_BASE$action"
        } else null

        val journals = ArrayList<Journal>()
        for (section in doc.select(EV_JOURNAL_SECTIONS)) {
            if (!section.id().startsWith("jid:")) continue
            val id = section.id().removePrefix("jid:").trim()
            if (id.isEmpty()) continue
            val title = sanitizeDisplayText(section.selectFirst(EV_JOURNAL_HEADER_H2)?.text()?.trim() ?: continue)
            val dateEl = section.selectFirst(EV_POPUP_DATE)
            val date = dateEl?.attr("title")?.trim() ?: ""
            val timestamp = dateEl?.attr("data-time")?.toLongOrNull() ?: 0L
            val rating = section.selectFirst(EV_CONTENT_RATING)?.text()?.trim() ?: ""
            val excerpt = section.selectFirst(EV_JOURNAL_BODY)?.text()?.trim()
                ?.replace(WHITESPACE_REGEX, " ")?.take(240) ?: ""
            val commentCount = extractDigitsInt(section.selectFirst(EV_JOURNAL_COMMENT_COUNT)?.text()) ?: 0
            journals.add(
                Journal(
                    id = id,
                    title = title,
                    date = date,
                    timestamp = timestamp,
                    rating = rating,
                    excerpt = excerpt,
                    commentCount = commentCount
                )
            )
        }
        return journals to nextUrl
    }

    internal fun parseWatchlistPage(doc: Document, label: String = ""): Pair<List<WatchlistUser>, Boolean> {
        val rawItems = doc.select(EV_WATCHLIST_ITEMS)
        AppLog.debug("FurScraper", "parseWatchlistPage[$label]: rawItems=${rawItems.size}")
        if (rawItems.isEmpty()) {
            AppLog.warning("FurScraper", "parseWatchlistPage[$label]: 0 items (title='${doc.title()}')")
        }

        var skippedFlexHidden = 0
        var skippedNoLink = 0
        var skippedEmptyUsername = 0
        val seen = HashSet<String>(rawItems.size)
        val users = ArrayList<WatchlistUser>(rawItems.size)

        for (item in rawItems) {
            if (item.hasClass("flex-hidden-item-watches")) {
                skippedFlexHidden++
                continue
            }
            val link = item.selectFirst(EV_WATCHLIST_USER_LINK)
            if (link == null) {
                skippedNoLink++
                continue
            }
            val href = link.attr("href")
            val extractedUsername = href.substringAfter("/user/").substringBefore("/")
            if (extractedUsername.isEmpty()) {
                skippedEmptyUsername++
                continue
            }
            if (!seen.add(extractedUsername.lowercase(Locale.ROOT))) continue

            val displayNameEl = item.selectFirst(EV_WATCHLIST_DISPLAY_NAME)
            val displayName = displayNameEl?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: link.text().trim().takeIf { it.isNotEmpty() }
                ?: extractedUsername

            users.add(
                WatchlistUser(
                    username = extractedUsername,
                    displayName = displayName,
                    avatarUrl = ""
                )
            )
        }

        AppLog.debug(
            "FurScraper",
            "parseWatchlistPage[$label]: parsed=${users.size}, skipped=$skippedFlexHidden/$skippedNoLink/$skippedEmptyUsername"
        )

        val nextButton = doc.selectFirst(EV_WATCHLIST_NEXT_BTN)
        val hasNext = nextButton?.let { !it.hasAttr("disabled") } ?: false
        AppLog.debug("FurScraper", "parseWatchlistPage[$label]: nextButtonFound=${nextButton != null}, hasNext=$hasNext")

        return Pair(users, hasNext)
    }
}
