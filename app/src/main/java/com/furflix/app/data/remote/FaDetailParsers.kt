package com.furflix.app.data.remote

import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.Comment
import com.furflix.app.data.model.ContactLink
import com.furflix.app.data.model.GalleryFolder
import com.furflix.app.data.model.Journal
import com.furflix.app.data.model.Submission
import com.furflix.app.data.model.UserProfile
import com.furflix.app.data.remote.FaHtmlParsers.absoluteFaUrl
import com.furflix.app.data.remote.FaHtmlParsers.extractDigitsInt
import com.furflix.app.data.remote.FaHtmlParsers.hasHeaderAncestor
import com.furflix.app.data.remote.FaHtmlParsers.parseFolderAnchor
import com.furflix.app.data.remote.FaHtmlParsers.sanitizeDisplayText
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.select.Evaluator
import org.jsoup.select.QueryParser
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * FA 详情页（作品 / 评论 / 日志详情 / 用户主页）的预编译高性能 HTML 解析器。
 *
 * 优化要点：
 *  - 预编译所有正则与 Jsoup [Evaluator]（尤其是评论循环内原先每次迭代重编的 `width:(\d+)%`）；
 *  - 作品详情页 Download 链接只求值一次，彻底消除全量 2MB DOM 上重复扫描全部 `<a>` 的开销；
 *  - 全链路使用零分配 [extractDigitsInt] 与 [AppLog] 替代 `Regex("[^0-9]")` 与裸 `Log`。
 */
internal object FaDetailParsers {

    private const val FA_BASE = FurAffinityScraper.FA_BASE

    private val IMAGE_URL_REGEX = Regex("\\.(jpe?g|png|gif|webp|avif|bmp)([?#]|$)", RegexOption.IGNORE_CASE)
    private val FILE_EXT_REGEX = Regex("^[a-z0-9]{1,5}$")
    private val MINI_TOTAL_REGEX = Regex("""([\d,]+)\s+submissions""", RegexOption.IGNORE_CASE)
    private val MINI_VIEW_ID_REGEX = Regex("""/view/(\d+)/""")
    private val COMMENT_WIDTH_REGEX = Regex("width:(\\d+)%")
    private val BG_URL_REGEX = Regex("""background-image\s*:\s*url\(['"]?([^'")]+)['"]?\)""", RegexOption.IGNORE_CASE)
    private val MULTI_NEWLINE_REGEX = Regex("\n{3,}")
    private val STAT_VIEWS_REGEX = Regex("""Views:\s*([\d,]+)""")
    private val STAT_SUBMISSIONS_REGEX = Regex("""Submissions:\s*([\d,]+)""")
    private val STAT_FAVS_REGEX = Regex("""Favs:\s*([\d,]+)""")
    private val STAT_COMMENTS_REGEX = Regex("""Comments Earned:\s*([\d,]+)""")
    private val STAT_JOURNALS_REGEX = Regex("""Journals:\s*([\d,]+)""")
    private val WATCHERS_REGEX = Regex("""Watched by\s*([\d,]+)""")
    private val WATCHING_REGEX = Regex("""Watching\s*([\d,]+)""")

    // 作品详情预编译 Evaluator
    private val EV_OG_TITLE: Evaluator = QueryParser.parse("meta[property=\"og:title\"]")
    private val EV_OG_IMAGE: Evaluator = QueryParser.parse("meta[property=\"og:image\"]")
    private val EV_SUB_AUTHOR: Evaluator = QueryParser.parse(
        "a:has(span.c-usernameBlockSimple__displayName), .c-usernameBlockSimple a[href*=\"/user/\"]"
    )
    private val EV_DISPLAY_NAME_SPAN: Evaluator = QueryParser.parse("span.c-usernameBlockSimple__displayName")
    private val EV_SUB_TITLE_H2: Evaluator = QueryParser.parse(".submission-title h2")
    private val EV_SUB_USER_ICON: Evaluator = QueryParser.parse("img.submission-user-icon, div.artist-profile-avatar img")
    private val EV_FAV_BUTTONS: Evaluator = QueryParser.parse("div#submission-options a.button, div.submission-content-inner a.button")
    private val EV_MAIN_IMG: Evaluator = QueryParser.parse(
        "img#submissionImg, img[data-fullview-src], .submission-image img, .submission-body img, .submission-writing img"
    )
    private val EV_DL_PRIMARY: Evaluator = QueryParser.parse(
        "a[href*=\"/download/\"], a.download, a.button[href*=\"d.furaffinity.net\"]"
    )
    private val EV_DESC_1: Evaluator = QueryParser.parse(".submission-description-text")
    private val EV_DESC_2: Evaluator = QueryParser.parse(".submission-description")
    private val EV_DESC_3: Evaluator = QueryParser.parse(".text")
    private val EV_REL_HREF_A: Evaluator = QueryParser.parse("a[href^=\"/\"]")
    private val EV_SIDEBAR: Evaluator = QueryParser.parse(".submission-sidebar, .sidebar, .stats")
    private val EV_SIDEBAR_SECTIONS: Evaluator = QueryParser.parse("section, div.stats-row, .mobile-section, .info-container div")
    private val EV_SIDEBAR_HEADER: Evaluator = QueryParser.parse("header, h5, h3, h4, strong")
    private val EV_SIDEBAR_VALUE: Evaluator = QueryParser.parse("div, span, p")
    private val EV_POPUP_DATE: Evaluator = QueryParser.parse("span.popup_date")
    private val EV_STAT_VIEWS: Evaluator = QueryParser.parse(
        ".submission-page-stats div[title=\"Views\"], div[title=\"Views\"], div.stats-container div.views, .views"
    )
    private val EV_STAT_FAVS: Evaluator = QueryParser.parse(
        ".submission-page-stats div[title=\"Favorites\"], div[title=\"Favorites\"], div.stats-container div.favorites, .favorites"
    )
    private val EV_STAT_COMMENTS: Evaluator = QueryParser.parse(
        ".submission-page-stats div[title=\"Comments\"], div[title=\"Comments\"], div.stats-container div.comments, .comments"
    )
    private val EV_SUB_RATING_BADGE: Evaluator = QueryParser.parse(
        ".submission-page-stats [class*=c-contentRating], [class*=c-contentRating]"
    )
    private val EV_TAGS_PRIMARY: Evaluator = QueryParser.parse(
        ".submission-tags .tags a:not(.add-tag), .submission-tags a[href*=\"/search/\"]:not(.add-tag), " +
            "section.tags-row a:not(.add-tag), .tags-row .tags a:not(.add-tag), .submission-sidebar .tags a:not(.add-tag)"
    )
    private val EV_TAGS_FALLBACK: Evaluator = QueryParser.parse(
        ".tag a:not(.add-tag), .tags a:not(.add-tag), a[href*=\"/search/?q=\"]:not(.add-tag)"
    )
    private val EV_AUDIO_SRC: Evaluator = QueryParser.parse("audio#c-musicPlayer_inner[src], audio[src], audio source[src]")
    private val EV_FLASH_EMBED: Evaluator = QueryParser.parse(
        "ruffle-object#flash_embed, object#flash_embed, object[type=\"application/x-shockwave-flash\"], ruffle-object[type=\"application/x-shockwave-flash\"]"
    )
    private val EV_EMBED_PAGE: Evaluator = QueryParser.parse(".page-content-type-embed, div.submission-video")
    private val EV_EMBED_IFRAME: Evaluator = QueryParser.parse("div.submission-video iframe[src], .page-content-type-embed .submission-area iframe[src]")
    private val EV_EMBED_VIDEO: Evaluator = QueryParser.parse("div.submission-video video[src], div.submission-video video source[src]")
    private val EV_OPEN_BUTTONS: Evaluator = QueryParser.parse(
        "div#submission-options a.button, .submission-controls-upper a.button, div.submission-content-inner a.button"
    )
    private val EV_STATS_LABELS: Evaluator = QueryParser.parse("div.submission-content-stats span.highlight span")
    private val EV_STATS_VALUES: Evaluator = QueryParser.parse("div.submission-content-stats > span:not(.highlight) span")
    private val EV_MINIGALLERY_TITLE: Evaluator = QueryParser.parse("div#minigallery .minigallery-title, #minigallery .minigallery-title")
    private val EV_MINIGALLERY_HREF: Evaluator = QueryParser.parse("a[href*=\"/gallery/\"], a[href*=\"/scraps/\"]")
    private val EV_SUB_FOLDERS_1: Evaluator = QueryParser.parse("#submission-sidebar-lower .submission-folder a")
    private val EV_SUB_FOLDERS_2: Evaluator = QueryParser.parse(".folder-list-container .submission-folder a")

    // 评论预编译 Evaluator
    private val EV_COMMENT_CONTAINER: Evaluator = QueryParser.parse("div.comment_container")
    private val EV_COMMENT_ANCHOR: Evaluator = QueryParser.parse("a.comment_anchor")
    private val EV_COMMENT_CID_FALLBACK: Evaluator = QueryParser.parse("a[id^=\"cid:\"]")
    private val EV_COMMENT_CID_HREF: Evaluator = QueryParser.parse("a[href*=\"#cid:\"]")
    private val EV_COMMENT_AVATAR: Evaluator = QueryParser.parse("img.comment_useravatar")
    private val EV_COMMENT_AUTHOR: Evaluator = QueryParser.parse("a.c-usernameBlock__displayName span.js-displayName")

    // 用户主页预编译 Evaluator
    private val EV_USER_WATCH_BTN: Evaluator = QueryParser.parse("userpage-nav-interface-buttons a.button")
    private val EV_USER_OWNER_LINK: Evaluator = QueryParser.parse("userpage-nav-avatar a[href*=\"/user/\"], userpage-nav-header a[href*=\"/user/\"]")
    private val EV_USER_AVATAR_CANDIDATES: Evaluator = QueryParser.parse(
        "userpage-nav-avatar img, userpage-nav-header a[href*=\"/user/\"] img, " +
            "#userpage-header img, .userpage-avatars img, img.user-nav-avatar"
    )
    private val EV_USER_BANNER_CANDIDATES: Evaluator = QueryParser.parse("site-banner picture img, site-banner img, #header a img, img.sitebanner")
    private val EV_USER_BG_CONTAINERS: Evaluator = QueryParser.parse("site-banner, #header, userpage-nav-header")
    private val EV_USER_DISPLAY_NAME: Evaluator = QueryParser.parse("a.c-usernameBlock__displayName, userpage-nav-header .c-usernameBlock__displayName")
    private val EV_USER_TITLE: Evaluator = QueryParser.parse("span.user-title")
    private val EV_USER_NOTE_LINK: Evaluator = QueryParser.parse("userpage-nav-interface-buttons a[href*=\"/newpm/\"]")
    private val EV_USER_PROFILE_BIO: Evaluator = QueryParser.parse(".userpage-profile")
    private val EV_WATCHLIST_TO: Evaluator = QueryParser.parse("a[href*=\"/watchlist/to/\"]")
    private val EV_WATCHLIST_BY: Evaluator = QueryParser.parse("a[href*=\"/watchlist/by/\"]")
    private val EV_LEGACY_STATS: Evaluator = QueryParser.parse("userpage-nav-stat")
    private val EV_CONTACT_ROWS: Evaluator = QueryParser.parse("#userpage-contact-item .table-row")
    private val EV_CONTACT_ITEMS: Evaluator = QueryParser.parse(".user-contact-item")
    private val EV_CONTACT_ICON: Evaluator = QueryParser.parse("img[class*=\"contact-icon-\"]")
    private val EV_PROFILE_FOLDERS: Evaluator = QueryParser.parse(
        "[class*=folder-list] a[href*=/folder/], [class*=user-folders] a[href*=/folder/], " +
            "[class*=folder-controls] a[href*=/folder/], [id*=folder] a[href*=/folder/]"
    )

    internal fun parseSubmissionDetail(doc: Document, submissionId: String): Submission {
        val ogTitle = doc.selectFirst(EV_OG_TITLE)?.attr("content")?.trim().orEmpty()

        val authorEl = doc.select(EV_SUB_AUTHOR).firstOrNull { el ->
            el.selectFirst(EV_DISPLAY_NAME_SPAN) != null && !hasHeaderAncestor(el)
        }
        val author = sanitizeDisplayText(
            authorEl?.selectFirst(EV_DISPLAY_NAME_SPAN)?.text()
                ?: authorEl?.text().orEmpty()
        )

        val authorUrl = authorEl?.attr("href").orEmpty()
        val authorUsername = if (authorUrl.contains("/user/")) {
            authorUrl.substringAfter("/user/").substringBefore("/")
        } else ""

        val h2Title = sanitizeDisplayText(doc.selectFirst(EV_SUB_TITLE_H2)?.text().orEmpty())
        val fallbackOgTitle = sanitizeDisplayText(ogTitle).let { raw ->
            if (author.isNotEmpty()) raw.removeSuffix(" by $author").ifEmpty { raw }.trim() else raw
        }
        val title = h2Title.ifEmpty { fallbackOgTitle }.ifEmpty { "Untitled" }

        val rawAuthorAvatar = doc.selectFirst(EV_SUB_USER_ICON)?.attr("src").orEmpty()
        val canonicalAuthorSlug = FurSession.canonicalFaSlug(authorUsername)
        val avatarBelongsToAuthor = rawAuthorAvatar.isEmpty() ||
            rawAuthorAvatar.contains("/$authorUsername.", ignoreCase = true) ||
            (canonicalAuthorSlug.isNotEmpty() && rawAuthorAvatar.contains("/$canonicalAuthorSlug.", ignoreCase = true))
        val authorAvatar = FurAffinityScraper.resolveAvatarUrl(
            rawSrc = if (avatarBelongsToAuthor) rawAuthorAvatar else "",
            fallbackUsername = authorUsername
        )

        val favButton = doc.select(EV_FAV_BUTTONS)
            .firstOrNull { it.text().trim().let { t -> t == "+Fav" || t == "-Fav" } }
        val isFavorited = favButton?.text()?.trim() == "-Fav"
        val favUrlAttr = favButton?.attr("href").orEmpty()
        val favUrl = if (favUrlAttr.isNotEmpty() && !favUrlAttr.startsWith("http")) {
            "$FA_BASE$favUrlAttr"
        } else favUrlAttr

        // Download 链接统一只求值一次，供全图兜底与原件直链共享（避免对 2MB DOM 重复扫描全部 <a>）
        val dlLink = resolveDownloadLink(doc)

        var fullImageUrl = ""
        val mainImg = doc.selectFirst(EV_MAIN_IMG)
        if (mainImg != null) {
            fullImageUrl = mainImg.attr("data-fullview-src").trim()
                .ifEmpty { mainImg.attr("src").trim() }
                .ifEmpty { mainImg.attr("data-src").trim() }
            if (fullImageUrl.isNotEmpty() && !fullImageUrl.startsWith("data:", ignoreCase = true)) {
                fullImageUrl = absoluteFaUrl(fullImageUrl)
            }
        }
        if ((fullImageUrl.isEmpty() || fullImageUrl.startsWith("data:")) && dlLink != null) {
            fullImageUrl = absoluteFaUrl(dlLink.attr("href"))
        }

        val descNode = doc.selectFirst(EV_DESC_1)
            ?: doc.selectFirst(EV_DESC_2)
            ?: doc.selectFirst(EV_DESC_3)
        descNode?.select(".submission-id-sub-container")?.remove()
        descNode?.select(".submission-content-header")?.remove()
        descNode?.select(EV_REL_HREF_A)?.forEach {
            it.attr("href", "$FA_BASE${it.attr("href")}")
        }
        val description = descNode?.html()?.trim().orEmpty()

        val sidebar = doc.selectFirst(EV_SIDEBAR)
        var rating = ""
        var category = ""
        var species = ""
        var gender = ""
        var views = 0
        var favorites = 0
        var comments = 0

        val dateEl = doc.selectFirst(EV_POPUP_DATE)
        val uploadTimestamp = dateEl?.attr("data-time")?.trim()?.toLongOrNull() ?: 0L
        val titleDate = dateEl?.attr("title")?.trim().orEmpty()
        val textDate = dateEl?.text()?.trim().orEmpty()
        var date = when {
            textDate.isNotEmpty() && !looksRelativeDate(textDate) -> textDate
            titleDate.isNotEmpty() && !looksRelativeDate(titleDate) -> titleDate
            uploadTimestamp > 0L -> SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US)
                .format(Date(uploadTimestamp * 1000L))
            else -> titleDate.ifEmpty { textDate }
        }

        if (sidebar != null) {
            for (section in sidebar.select(EV_SIDEBAR_SECTIONS)) {
                val text = section.text().lowercase(Locale.ROOT)
                val header = section.selectFirst(EV_SIDEBAR_HEADER)?.text()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val value = section.selectFirst(EV_SIDEBAR_VALUE)?.text()?.trim() ?: section.text().trim()
                when {
                    header.contains("category") || text.contains("category:") -> category = value.substringAfter(":")
                    header.contains("species") || text.contains("species:") -> species = value.substringAfter(":")
                    header.contains("gender") || text.contains("gender:") -> gender = value.substringAfter(":")
                    header.contains("views") || text.contains("views:") -> views = extractDigitsInt(value) ?: views
                    header.contains("favorites") || text.contains("favorites:") -> favorites = extractDigitsInt(value) ?: favorites
                    header.contains("comments") || text.contains("comments:") -> comments = extractDigitsInt(value) ?: comments
                    header.contains("date") || header.contains("posted") -> if (date.isEmpty()) date = value
                    header.contains("rating") || text.contains("rating:") -> rating = value.substringAfter(":")
                }
            }
        }

        extractDigitsInt(doc.selectFirst(EV_STAT_VIEWS)?.text())?.let { views = it }
        extractDigitsInt(doc.selectFirst(EV_STAT_FAVS)?.text())?.let { favorites = it }
        extractDigitsInt(doc.selectFirst(EV_STAT_COMMENTS)?.text())?.let { comments = it }
        if (rating.isEmpty()) {
            val ratingEl = doc.selectFirst(EV_SUB_RATING_BADGE)
            val badgeText = ratingEl?.text()?.trim().orEmpty()
            val badgeClass = ratingEl?.className().orEmpty().lowercase(Locale.ROOT)
            rating = when {
                badgeText.isNotEmpty() -> badgeText
                badgeClass.contains("adult") -> "Adult"
                badgeClass.contains("mature") -> "Mature"
                badgeClass.contains("general") -> "General"
                else -> ""
            }
        }

        val tagElements = doc.select(EV_TAGS_PRIMARY).ifEmpty { doc.select(EV_TAGS_FALLBACK) }
        val seenTags = HashSet<String>(tagElements.size)
        val tags = ArrayList<String>(tagElements.size)
        for (el in tagElements) {
            val t = el.text().trim()
            if (t.isNotEmpty() && t.length < 50 && seenTags.add(t.lowercase(Locale.ROOT))) {
                tags.add(t)
            }
        }

        val audioPlayerSrc = doc.selectFirst(EV_AUDIO_SRC)?.attr("src")?.trim().orEmpty()
        val flashEmbed = doc.selectFirst(EV_FLASH_EMBED)
        val flashDataSrc = flashEmbed?.attr("data")?.trim().orEmpty()
        val isEmbedPage = doc.selectFirst(EV_EMBED_PAGE) != null
        val rawEmbedSrc = doc.selectFirst(EV_EMBED_IFRAME)?.attr("src")?.trim().orEmpty()
            .ifEmpty { doc.selectFirst(EV_EMBED_VIDEO)?.attr("src")?.trim().orEmpty() }
        val embedUrl = VideoEmbedHelper.normalizeUrl(rawEmbedSrc)
        val openButton = if (isEmbedPage || embedUrl.isNotEmpty()) {
            doc.select(EV_OPEN_BUTTONS).firstOrNull { it.text().trim().equals("Open", ignoreCase = true) }
        } else null
        val externalUrl = VideoEmbedHelper.normalizeUrl(openButton?.attr("href").orEmpty())
        val dlHref = dlLink?.let { absoluteFaUrl(it.attr("href").trim()) }.orEmpty()
        val dlExt = dlHref.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "").lowercase(Locale.ROOT)
        val dlIsAudio = dlExt in com.furflix.app.player.AUDIO_EXTENSIONS
        val fileUrl = when {
            dlIsAudio -> dlHref
            audioPlayerSrc.isNotEmpty() -> absoluteFaUrl(audioPlayerSrc)
            dlHref.isNotEmpty() -> dlHref
            flashDataSrc.isNotEmpty() -> absoluteFaUrl(flashDataSrc)
            fullImageUrl.isNotEmpty() -> fullImageUrl
            else -> ""
        }

        val fileExt = extFromUrl(fileUrl).ifEmpty { extFromUrl(fullImageUrl) }
        val fileName = fileUrl.substringBefore('?').substringBefore('#')
            .substringAfterLast('/')
            .takeIf { it.contains('.') }
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?: ""

        var resolution = ""
        var fileSize = ""
        var fileType = ""

        var flashWidth = 0
        var flashHeight = 0
        if (flashEmbed != null) {
            flashWidth = flashEmbed.attr("data-width").toIntOrNull()
                ?: flashEmbed.attr("width").toIntOrNull() ?: 0
            flashHeight = flashEmbed.attr("data-height").toIntOrNull()
                ?: flashEmbed.attr("height").toIntOrNull() ?: 0
        }

        val statsLabels = doc.select(EV_STATS_LABELS)
        val statsValues = doc.select(EV_STATS_VALUES)
        var theme = ""
        var embedPlatform = ""
        if (statsLabels.size == statsValues.size) {
            for (i in statsLabels.indices) {
                val label = statsLabels[i].text().trim().lowercase(Locale.ROOT)
                val value = statsValues[i].text().trim()
                when {
                    label.contains("resolution") -> resolution = value
                    label.contains("file size") -> fileSize = value
                    label.contains("platform") -> if (embedPlatform.isEmpty()) embedPlatform = value
                    label.contains("theme") -> if (theme.isEmpty()) theme = value
                    label.contains("species") -> if (species.isEmpty()) species = value
                    label.contains("type") || label.contains("category") -> {
                        if (fileType.isEmpty()) fileType = value
                        if (category.isEmpty()) category = value
                    }
                }
            }
        }
        if (embedPlatform.isEmpty() && (embedUrl.isNotEmpty() || externalUrl.isNotEmpty())) {
            embedPlatform = VideoEmbedHelper.inferPlatform(embedUrl, externalUrl)
        }
        if ((embedUrl.isNotEmpty() || isEmbedPage) && !fileType.equals("Video", ignoreCase = true)) {
            if (category.isEmpty()) category = fileType
            fileType = "Video"
        }

        val commentList = parseCommentsList(doc)
        val folders = parseSubmissionFolders(doc)

        val ogImage = doc.selectFirst(EV_OG_IMAGE)?.attr("content")?.trim().orEmpty()
            .let { raw ->
                val abs = if (raw.isNotEmpty()) absoluteFaUrl(raw) else ""
                val isSitePlaceholder = abs.contains("/themes/", ignoreCase = true) ||
                    abs.contains("/media/banners/", ignoreCase = true) ||
                    abs.contains("logo", ignoreCase = true)
                if (abs.isNotEmpty() && !isSitePlaceholder && IMAGE_URL_REGEX.containsMatchIn(abs)) abs else ""
            }
        val derivedCover = fullImageUrl.ifEmpty { ogImage }.ifEmpty { authorAvatar }
        val coverUrl = when {
            IMAGE_URL_REGEX.containsMatchIn(derivedCover) -> derivedCover
            ogImage.isNotEmpty() -> ogImage
            else -> faDerivedThumbnailUrl(submissionId, fileUrl) ?: derivedCover
        }

        val miniTitle = doc.selectFirst(EV_MINIGALLERY_TITLE)
        val miniGalleryHref = miniTitle?.selectFirst(EV_MINIGALLERY_HREF)?.attr("href")?.trim().orEmpty()
        val miniTotal = MINI_TOTAL_REGEX.find(miniTitle?.text().orEmpty())
            ?.groupValues?.get(1)?.let(::extractDigitsInt) ?: 0
        val miniNav = miniTitle?.selectFirst(".minigallery-navigation")
        var olderPostId = ""
        var newerPostId = ""
        if (miniNav != null) {
            for (a in miniNav.getElementsByTag("a")) {
                val txt = a.text()
                if (olderPostId.isEmpty() && txt.contains("Older", ignoreCase = true)) {
                    olderPostId = MINI_VIEW_ID_REGEX.find(a.attr("href"))?.groupValues?.get(1).orEmpty()
                } else if (newerPostId.isEmpty() && txt.contains("Newer", ignoreCase = true)) {
                    newerPostId = MINI_VIEW_ID_REGEX.find(a.attr("href"))?.groupValues?.get(1).orEmpty()
                }
            }
        }

        return Submission(
            id = submissionId,
            title = title,
            author = author,
            authorUsername = authorUsername,
            authorAvatar = authorAvatar,
            thumbnailUrl = coverUrl,
            fullImageUrl = fullImageUrl,
            description = description,
            rating = rating,
            category = category,
            theme = theme,
            species = species,
            gender = gender,
            views = views,
            favorites = favorites,
            comments = commentList.size,
            date = date,
            uploadTimestamp = uploadTimestamp,
            tags = tags,
            fileUrl = fileUrl,
            fileName = fileName,
            fileExt = fileExt,
            flashWidth = flashWidth,
            flashHeight = flashHeight,
            resolution = resolution,
            fileSize = fileSize,
            fileType = fileType,
            embedUrl = embedUrl,
            embedPlatform = embedPlatform,
            externalUrl = externalUrl,
            folders = folders,
            galleryHref = miniGalleryHref,
            galleryTotal = miniTotal,
            olderPostId = olderPostId,
            newerPostId = newerPostId,
            commentList = commentList,
            isFavorited = isFavorited,
            favUrl = favUrl
        )
    }

    private fun resolveDownloadLink(doc: Document): Element? {
        doc.selectFirst(EV_DL_PRIMARY)?.let { return it }
        for (a in doc.getElementsByTag("a")) {
            val href = a.attr("href")
            if (href.contains("d.furaffinity.net") && a.text().trim().equals("Download", ignoreCase = true)) {
                return a
            }
        }
        return null
    }

    private fun looksRelativeDate(s: String): Boolean =
        s.contains("ago", ignoreCase = true) || s.equals("just now", ignoreCase = true)

    private fun extFromUrl(url: String): String {
        if (url.isEmpty()) return ""
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (FILE_EXT_REGEX.matches(ext)) ext else ""
    }

    internal fun parseSubmissionFolders(doc: Document): List<GalleryFolder> {
        val anchors = doc.select(EV_SUB_FOLDERS_1).ifEmpty { doc.select(EV_SUB_FOLDERS_2) }
        val folders = ArrayList<GalleryFolder>(anchors.size)
        val seenIds = HashSet<String>(anchors.size)
        for (a in anchors) {
            val folder = parseFolderAnchor(a, "") ?: continue
            if (seenIds.add(folder.id)) folders.add(folder)
        }
        return folders
    }

    internal fun parseCommentsList(scope: Element): List<Comment> {
        val containers = scope.select(EV_COMMENT_CONTAINER)
        val comments = ArrayList<Comment>(containers.size)
        for (commentEl in containers) {
            val indentation = COMMENT_WIDTH_REGEX.find(commentEl.attr("style"))
                ?.groupValues?.get(1)?.toIntOrNull()
                ?.let { w -> (100 - w).coerceAtLeast(0) } ?: 0

            val commentId = (
                commentEl.selectFirst(EV_COMMENT_ANCHOR)?.id()
                    ?: commentEl.selectFirst(EV_COMMENT_CID_FALLBACK)?.id()
                )?.removePrefix("cid:")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: commentEl.selectFirst(EV_COMMENT_CID_HREF)?.attr("href")
                    ?.substringAfter("#cid:", "")?.substringBefore('&')?.trim().orEmpty()

            if (commentId.isEmpty()) {
                AppLog.warning("FurScraper", "Skipping comment container without cid anchor")
                continue
            }

            try {
                val timestamp = commentEl.attr("data-timestamp").toLongOrNull() ?: 0L
                val avatarEl = commentEl.selectFirst(EV_COMMENT_AVATAR)
                val commentUsername = avatarEl?.attr("alt")?.trim().orEmpty()
                val commentAvatar = FurAffinityScraper.resolveAvatarUrl(avatarEl?.attr("src"), commentUsername)

                val displayNameEl = commentEl.selectFirst(EV_COMMENT_AUTHOR)
                val commentAuthor = displayNameEl?.text()?.trim() ?: commentUsername
                val commentTitle = commentEl.getElementsByTag("comment-title").firstOrNull()?.text()?.trim().orEmpty()

                val commentTextEl = commentEl.getElementsByTag("comment-user-text").firstOrNull()
                commentTextEl?.select(EV_REL_HREF_A)?.forEach {
                    it.attr("href", "$FA_BASE${it.attr("href")}")
                }
                val commentText = commentTextEl?.text()?.trim().orEmpty()

                comments.add(
                    Comment(
                        id = commentId,
                        author = commentAuthor,
                        authorUsername = commentUsername,
                        authorAvatar = commentAvatar,
                        title = commentTitle,
                        text = commentText,
                        timestamp = timestamp,
                        indentation = indentation
                    )
                )
            } catch (e: Exception) {
                AppLog.warning("FurScraper", "Comment $commentId degraded to hidden: ${e.message}")
                comments.add(Comment(id = commentId, indentation = indentation))
            }
        }
        return comments
    }

    internal fun parseJournalDetails(doc: Document, journalId: String): Journal {
        val content = doc.selectFirst("#columnpage div.content") ?: doc
        val title = content.selectFirst("#c-journalTitleTop__subject h3")?.text()?.trim()
            ?: content.selectFirst(".section-header h3")?.text()?.trim()
            ?: content.selectFirst(".section-header h2")?.text()?.trim()
            ?: "Untitled"
        val dateEl = content.selectFirst(EV_POPUP_DATE)
        val rating = content.selectFirst("span[class*=c-contentRating]")?.text()?.trim().orEmpty()
        val bodyEl = content.selectFirst(".journal-content") ?: content.selectFirst(".journal-body")
        bodyEl?.select(EV_REL_HREF_A)?.forEach {
            it.attr("href", "$FA_BASE${it.attr("href")}")
        }
        val body = bodyEl?.html()?.trim().orEmpty()
        val footer = content.selectFirst(".journal-footer")?.text()?.trim().orEmpty()
        val commentCount = extractDigitsInt(content.selectFirst(".section-footer span.font-large")?.text()) ?: 0

        val authorEl = doc.selectFirst(".username-in-nav-bar a.c-usernameBlock__displayName")
            ?: doc.selectFirst(".username-in-nav-bar a[href*=\"/user/\"]")
        val author = authorEl?.text()?.trim().orEmpty()
        val authorUrl = authorEl?.attr("href").orEmpty()
        val authorUsername = if (authorUrl.contains("/user/")) {
            authorUrl.substringAfter("/user/").substringBefore("/")
        } else ""
        val rawAvatar = doc.selectFirst("userpage-nav-avatar img")?.attr("src").orEmpty()
        val authorAvatar = FurAffinityScraper.resolveAvatarUrl(rawAvatar, authorUsername)

        return Journal(
            id = journalId,
            title = title,
            date = dateEl?.attr("title")?.trim().orEmpty(),
            timestamp = dateEl?.attr("data-time")?.toLongOrNull() ?: 0L,
            rating = rating,
            commentCount = commentCount,
            author = author,
            authorUsername = authorUsername,
            authorAvatar = authorAvatar,
            body = body,
            footer = footer,
            commentList = parseCommentsList(content)
        )
    }

    internal fun parseUserProfile(doc: Document, username: String, cleanUsername: String): UserProfile {
        val watchBtn = doc.selectFirst(EV_USER_WATCH_BTN)
        val watchUrlAttr = watchBtn?.attr("href").orEmpty()
        val watchUrl = if (watchUrlAttr.isNotEmpty() && !watchUrlAttr.startsWith("http")) {
            "$FA_BASE$watchUrlAttr"
        } else watchUrlAttr
        val isWatching = watchUrlAttr.startsWith("/unwatch/")

        val pageOwnerHref = doc.selectFirst(EV_USER_OWNER_LINK)?.attr("href").orEmpty()
        val pageOwnerFromDom = if (pageOwnerHref.contains("/user/")) {
            pageOwnerHref.substringAfter("/user/").substringBefore("/").trim()
        } else ""
        val ownerCandidates = listOf(cleanUsername, pageOwnerFromDom)
            .flatMap { listOf(it, FurSession.canonicalFaSlug(it)) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        fun extractImgSrc(el: Element): String =
            el.attr("src").trim().ifEmpty { el.attr("data-src").trim() }

        val avatarCandidates = doc.select(EV_USER_AVATAR_CANDIDATES).filter { el ->
            val src = extractImgSrc(el)
            src.isNotEmpty() &&
                !el.hasClass("loggedin_user_avatar") &&
                !src.contains("/avatar-decor/", ignoreCase = true) &&
                !src.contains("/badges/", ignoreCase = true) &&
                !src.contains("/themes/", ignoreCase = true)
        }
        val avatarEl = avatarCandidates.firstOrNull { el ->
            extractImgSrc(el).contains("a.furaffinity.net", ignoreCase = true)
        } ?: avatarCandidates.firstOrNull()
        val rawAvatar = avatarEl?.let(::extractImgSrc).orEmpty()
        val avatarBelongsToOwner = rawAvatar.isEmpty() ||
            ownerCandidates.any { candidate -> rawAvatar.contains("/$candidate.", ignoreCase = true) }
        val fallbackOwner = pageOwnerFromDom.ifEmpty { cleanUsername }
        val avatarUrl = FurAffinityScraper.resolveAvatarUrl(
            rawSrc = if (avatarBelongsToOwner) rawAvatar else "",
            fallbackUsername = fallbackOwner
        )

        fun normalizeBannerSrc(raw: String): String {
            val s = raw.trim()
            if (s.isEmpty()) return ""
            return when {
                s.startsWith("http", ignoreCase = true) -> s
                s.startsWith("//") -> "https:$s"
                else -> "$FA_BASE/${s.trimStart('/')}"
            }
        }
        fun extractBannerFromEl(el: Element): String {
            val direct = el.attr("src").trim().ifEmpty { el.attr("data-src").trim() }
            if (direct.isNotEmpty()) return direct
            return el.parent()?.selectFirst("source[srcset]")?.attr("srcset")
                ?.substringBefore(" ")?.substringBefore(",")?.trim().orEmpty()
        }

        val bannerCandidates = doc.select(EV_USER_BANNER_CANDIDATES)
        val customBannerEl = bannerCandidates.firstOrNull { el ->
            val raw = extractBannerFromEl(el)
            raw.isNotEmpty() &&
                !el.hasAttr("usemap") &&
                !raw.contains("/media/banners/", ignoreCase = true) &&
                !raw.contains("/themes/", ignoreCase = true)
        }
        var bannerUrl = customBannerEl?.let { normalizeBannerSrc(extractBannerFromEl(it)) }.orEmpty()
        if (bannerUrl.isEmpty()) {
            val bgRaw = doc.select(EV_USER_BG_CONTAINERS)
                .mapNotNull { el -> BG_URL_REGEX.find(el.attr("style"))?.groupValues?.get(1)?.trim() }
                .firstOrNull { raw ->
                    raw.isNotEmpty() &&
                        !raw.contains("/media/banners/", ignoreCase = true) &&
                        !raw.contains("/themes/", ignoreCase = true)
                }
            if (!bgRaw.isNullOrEmpty()) bannerUrl = normalizeBannerSrc(bgRaw)
        }
        val siteFallbackEl = bannerCandidates.firstOrNull { el ->
            val raw = extractBannerFromEl(el)
            raw.isNotEmpty() && !el.hasAttr("usemap") && !raw.contains("/themes/", ignoreCase = true)
        }
        val fallbackBannerUrl = if (bannerUrl.isNotEmpty()) {
            ""
        } else {
            siteFallbackEl?.let { normalizeBannerSrc(extractBannerFromEl(it)) }.orEmpty()
        }

        val displayName = doc.selectFirst(EV_USER_DISPLAY_NAME)
            ?.text()?.trim()?.trimStart('~', '!') ?: username
        val userTitleEl = doc.selectFirst(EV_USER_TITLE)
        val userTitle = userTitleEl?.ownText()?.substringBefore('|')?.trim().orEmpty()
        val registeredText = userTitleEl?.selectFirst(EV_POPUP_DATE)?.attr("title")?.trim().orEmpty()

        val noteUrlAttr = doc.selectFirst(EV_USER_NOTE_LINK)?.attr("href").orEmpty()
        val noteUrl = if (noteUrlAttr.isNotEmpty() && !noteUrlAttr.startsWith("http")) {
            "$FA_BASE$noteUrlAttr"
        } else noteUrlAttr

        val profileEl = doc.selectFirst(EV_USER_PROFILE_BIO)
        profileEl?.select(EV_REL_HREF_A)?.forEach { it.attr("href", "$FA_BASE${it.attr("href")}") }
        val profileTextHtml = profileEl?.html()?.trim().orEmpty()
        profileEl?.getElementsByTag("br")?.forEach { it.after(TextNode("\u0001")) }
        val profileText = (profileEl?.text().orEmpty())
            .replace("\u0001", "\n")
            .lines().joinToString("\n") { it.trim() }
            .replace(MULTI_NEWLINE_REGEX, "\n\n")
            .trim()

        var views = 0
        var galleryCount = 0
        var favoritesCount = 0
        var commentsCount = 0
        var journalsCount = 0
        val statsH2 = doc.getElementsByTag("h2").firstOrNull { it.text().trim().equals("Stats", ignoreCase = true) }
        val statsText = statsH2?.closest("section")?.text().orEmpty()
        if (statsText.isNotEmpty()) {
            views = extractRegexInt(STAT_VIEWS_REGEX, statsText)
            galleryCount = extractRegexInt(STAT_SUBMISSIONS_REGEX, statsText)
            favoritesCount = extractRegexInt(STAT_FAVS_REGEX, statsText)
            commentsCount = extractRegexInt(STAT_COMMENTS_REGEX, statsText)
            journalsCount = extractRegexInt(STAT_JOURNALS_REGEX, statsText)
        }

        var watchersCount = doc.selectFirst(EV_WATCHLIST_TO)?.text()
            ?.let { extractRegexInt(WATCHERS_REGEX, it) } ?: 0
        var watchingCount = doc.selectFirst(EV_WATCHLIST_BY)?.text()
            ?.let { extractRegexInt(WATCHING_REGEX, it) } ?: 0

        if (galleryCount == 0 && favoritesCount == 0) {
            for (el in doc.select(EV_LEGACY_STATS)) {
                val label = el.getElementsByTag("span").firstOrNull()?.text()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val value = extractDigitsInt(el.getElementsByTag("b").firstOrNull()?.text()) ?: 0
                when {
                    label.contains("gallery") -> galleryCount = value
                    label.contains("favorite") -> favoritesCount = value
                    label.contains("watcher") -> watchersCount = value
                    label.contains("watching") -> watchingCount = value
                    label.contains("comment") -> commentsCount = value
                }
            }
        }

        var acceptingTrades = ""
        var acceptingCommissions = ""
        var species = ""
        for (row in doc.select(EV_CONTACT_ROWS)) {
            val question = row.selectFirst(".userpage-profile-question")?.text()?.trim() ?: continue
            val value = row.text().removePrefix(question).trim()
            when {
                question.contains("Accepting Trades", true) -> acceptingTrades = value
                question.contains("Accepting Commissions", true) -> acceptingCommissions = value
                question.contains("Character Species", true) -> species = value
            }
        }

        val contactLinks = doc.select(EV_CONTACT_ITEMS).mapNotNull { item ->
            val type = item.selectFirst(EV_CONTACT_ICON)?.classNames()
                ?.firstOrNull { it.startsWith("contact-icon-") }
                ?.removePrefix("contact-icon-") ?: "link"
            val info = item.selectFirst(".user-contact-user-info") ?: return@mapNotNull null
            val label = info.getElementsByTag("strong").firstOrNull()?.text()?.trim()
                ?.ifEmpty { null } ?: type.replaceFirstChar { it.uppercase(Locale.ROOT) }
            val anchor = info.getElementsByTag("a").firstOrNull() ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            val text = anchor.text().trim()
            val linkUrl = when {
                href.startsWith("http") -> href
                text.startsWith("http") -> text
                text.contains(".") && !text.contains(" ") -> "https://$text"
                else -> return@mapNotNull null
            }
            ContactLink(type = type, label = label, url = linkUrl)
        }

        val folders = doc.select(EV_PROFILE_FOLDERS)
            .mapNotNull { parseFolderAnchor(it, "") }
            .distinctBy { it.id }

        return UserProfile(
            username = username,
            displayName = displayName,
            avatarUrl = avatarUrl,
            bannerUrl = bannerUrl,
            fallbackBannerUrl = fallbackBannerUrl,
            isWatching = isWatching,
            watchUrl = watchUrl,
            profileText = profileText,
            profileTextHtml = profileTextHtml,
            galleryCount = galleryCount,
            favoritesCount = favoritesCount,
            watchersCount = watchersCount,
            watchingCount = watchingCount,
            commentsCount = commentsCount,
            userTitle = userTitle,
            registeredText = registeredText,
            noteUrl = noteUrl,
            views = views,
            journalsCount = journalsCount,
            acceptingTrades = acceptingTrades,
            acceptingCommissions = acceptingCommissions,
            species = species,
            contactLinks = contactLinks,
            folders = folders
        )
    }

    private fun extractRegexInt(regex: Regex, input: String): Int =
        regex.find(input)?.groupValues?.get(1)?.let(::extractDigitsInt) ?: 0
}
