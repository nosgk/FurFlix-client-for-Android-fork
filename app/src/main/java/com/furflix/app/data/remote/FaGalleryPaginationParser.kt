package com.furflix.app.data.remote

import com.furflix.app.data.model.GalleryPaginationLogic
import com.furflix.app.data.model.SearchQueryStats
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * 网页实测对齐的 FurAffinity 分页解析器（纯 Jsoup，供抓取层与 JVM 单测共用）：
 * - Search (`/search/`): `<select name="page">` / `button[name="page"]`（含 Last/Next/Prev）+ `#query-stats`
 * - Browse (`/browse/`): `<form>` + `Back`/`Next` button（无总页数）
 * - Latest (`/msg/submissions/new@72`): `a[href*="~"]` 游标链接（`Next 72` / `Prev. 72`）
 * - User Gallery / Scraps / Folder: `<form action="/gallery/.../{page}/">` 或 `<a>` `Prev`/`Next`
 * - User Favorites (`/favorites/{user}/`): `<form action="/favorites/{user}/{cursor}/next|prev">` 游标表单
 */
object FaGalleryPaginationParser {

    private const val FA_BASE = "https://www.furaffinity.net"

    data class ParsedPaginationMeta(
        val totalPages: Int? = null,
        val hasNext: Boolean = false,
        val hasPrev: Boolean = false,
        val nextUrl: String? = null,
        val prevUrl: String? = null
    )

    fun parseSearchPagination(
        doc: Document,
        currentPage: Int,
        perPage: Int,
        stats: SearchQueryStats?,
        rawItemCount: Int
    ): ParsedPaginationMeta {
        val pageButtons = doc.select("button[name=page]")
        val nextBtn = pageButtons.firstOrNull { it.text().contains("Next", ignoreCase = true) }
        val prevBtn = pageButtons.firstOrNull { it.text().contains("Prev", ignoreCase = true) }
        val lastBtnPage = pageButtons.firstOrNull {
            it.text().contains("Last", ignoreCase = true)
        }?.attr("value")?.trim()?.toIntOrNull()

        val maxSelectPage = doc.select("select[name=page] option")
            .mapNotNull { opt ->
                opt.attr("value").trim().toIntOrNull()
                    ?: Regex("\\d+").find(opt.text())?.value?.toIntOrNull()
            }
            .maxOrNull()

        val hasNext = nextBtn != null && !nextBtn.hasAttr("disabled")
        val hasPrev = (prevBtn != null && !prevBtn.hasAttr("disabled")) || currentPage > 1

        val domTotal = listOfNotNull(lastBtnPage, maxSelectPage).maxOrNull()
        val statsTotal = GalleryPaginationLogic.computeCappedTotalPages(stats?.totalResults, perPage)
        val totalPages = when {
            domTotal != null && domTotal >= 1 -> domTotal
            statsTotal != null -> statsTotal
            !hasNext && (currentPage == 1 || rawItemCount > 0) -> currentPage
            else -> null
        }

        return ParsedPaginationMeta(
            totalPages = totalPages,
            hasNext = hasNext,
            hasPrev = hasPrev
        )
    }

    fun parseBrowsePagination(
        doc: Document,
        currentPage: Int,
        rawItemCount: Int
    ): ParsedPaginationMeta {
        // FA /browse/ 的分页表单可能省略 action（即提交到当前路径 /browse/）
        val nextUrl = findFormOrAnchorTarget(doc, "/browse/", listOf("Next"), allowBlankAction = true)
        val prevUrl = findFormOrAnchorTarget(doc, "/browse/", listOf("Back", "Prev"), allowBlankAction = true)
        val hasNext = nextUrl != null
        val hasPrev = prevUrl != null || currentPage > 1
        val totalPages = if (!hasNext && (currentPage == 1 || rawItemCount > 0)) currentPage else null
        return ParsedPaginationMeta(
            totalPages = totalPages,
            hasNext = hasNext,
            hasPrev = hasPrev,
            nextUrl = nextUrl,
            prevUrl = prevUrl
        )
    }

    fun parseMessageCenterPagination(
        doc: Document,
        currentPage: Int,
        rawItemCount: Int
    ): ParsedPaginationMeta {
        val anchors = doc.select("a[href*=\"~\"]")
        val nextA = anchors.firstOrNull { a ->
            !a.hasClass("prev") &&
                a.text().contains("Next", ignoreCase = true) &&
                !a.text().contains("Prev", ignoreCase = true)
        }
        val prevA = anchors.firstOrNull { a ->
            a.hasClass("prev") || a.text().contains("Prev", ignoreCase = true)
        }
        val nextUrl = nextA?.attr("href")?.takeIf { it.isNotBlank() }?.let(::absoluteFaUrl)
        val prevUrl = prevA?.attr("href")?.takeIf { it.isNotBlank() }?.let(::absoluteFaUrl)
        val hasNext = nextUrl != null
        val hasPrev = prevUrl != null || currentPage > 1
        val totalPages = if (!hasNext && (currentPage == 1 || rawItemCount > 0)) currentPage else null
        return ParsedPaginationMeta(
            totalPages = totalPages,
            hasNext = hasNext,
            hasPrev = hasPrev,
            nextUrl = nextUrl,
            prevUrl = prevUrl
        )
    }

    fun parsePathPagination(
        doc: Document,
        pathPrefix: String,
        currentPage: Int,
        rawItemCount: Int
    ): ParsedPaginationMeta {
        val nextUrl = findFormOrAnchorTarget(doc, pathPrefix, listOf("Next"))
        val prevUrl = findFormOrAnchorTarget(doc, pathPrefix, listOf("Prev", "Back"))
        val hasNext = nextUrl != null
        val hasPrev = prevUrl != null || currentPage > 1
        val totalPages = if (!hasNext && (currentPage == 1 || rawItemCount > 0)) currentPage else null
        return ParsedPaginationMeta(
            totalPages = totalPages,
            hasNext = hasNext,
            hasPrev = hasPrev,
            nextUrl = nextUrl,
            prevUrl = prevUrl
        )
    }

    private fun findFormOrAnchorTarget(
        doc: Document,
        pathNeedle: String,
        labels: List<String>,
        allowBlankAction: Boolean = false
    ): String? {
        val anchor = doc.select("a[href]").firstOrNull { a ->
            val href = a.attr("href")
            val text = a.text().trim()
            href.contains(pathNeedle, ignoreCase = true) &&
                !a.hasAttr("disabled") &&
                labels.any { label -> text.contains(label, ignoreCase = true) }
        }
        if (anchor != null) {
            return absoluteFaUrl(anchor.attr("href"))
        }

        val formControl = doc.select("form button, form input[type=submit]").firstOrNull { el ->
            if (el.hasAttr("disabled")) return@firstOrNull false
            val form = el.closest("form") ?: return@firstOrNull false
            val action = form.attr("action").trim()
            val actionMatches = action.contains(pathNeedle, ignoreCase = true) ||
                (allowBlankAction && action.isEmpty())
            if (!actionMatches) return@firstOrNull false
            val labelText = controlLabel(el)
            labels.any { label -> labelText.contains(label, ignoreCase = true) }
        }
        val actionUrl = formControl?.closest("form")?.attr("action")?.trim()
        return when {
            formControl == null -> null
            actionUrl.isNullOrEmpty() -> absoluteFaUrl(pathNeedle)
            else -> absoluteFaUrl(actionUrl)
        }
    }

    private fun controlLabel(el: Element): String =
        if (el.tagName().equals("input", ignoreCase = true)) {
            el.attr("value").trim()
        } else {
            el.text().trim()
        }

    fun absoluteFaUrl(url: String): String = when {
        url.isEmpty() -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> url
        url.startsWith("/") -> "$FA_BASE$url"
        else -> "$FA_BASE/$url"
    }
}
