package com.furay.app.data.model

import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 浏览页三栏目（「猜你喜欢」/「关注」/「最新发布」）共用的纯函数筛选、排序与查询组合引擎：
 * - 零 Android 依赖，全部逻辑由 JVM 单测锁死；
 * - 负责将 Search 同款筛选条件准确映射到：
 *   1. 「猜你喜欢」召回查询（括号包裹 OR 子句并安全叠加 `@keywords` 性别过滤）；
 *   2. 「关注」(`/msg/submissions/`) 与 `/browse/` 列表页的精准客户端过滤（分级 / 内容类型 / 基于缩略图时间戳的时间范围 / 排序）；
 *   3. 人性化内容类型一键单选 / 多选切换语义（全选态点某类型一步聚焦该类型，避免连续点 6 次取消）。
 */
object BrowseFilterEngine {

    /** FA 缩略图 CDN 路径 `{id}@{tier}-{uploadUnixSec}.{ext}` 中的上传时间戳提取正则。 */
    private val THUMB_TS_REGEX = Regex("""@\d+-(\d{9,11})\.""")

    /** 从作品对象或缩略图 URL 提取上传 Unix 秒级时间戳；无法提取返回 0L。 */
    fun extractUploadTimestampSec(sub: Submission): Long {
        if (sub.uploadTimestamp > 0L) return sub.uploadTimestamp
        val raw = sub.thumbnailUrl.substringBefore('#').substringBefore('?')
        return THUMB_TS_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
    }

    /**
     * 把推荐召回查询（如 `@keywords fox | wolf` 或 `@lower alice | bob`）安全包裹括号，
     * 以便 `SearchFilters.buildKeywordQuery` 追加 `@keywords male ...` 时不破坏 Sphinx `|` 优先级。
     */
    fun wrapRecallQueryForGenders(recallQuery: String, genders: List<String>): String {
        val trimmed = recallQuery.trim()
        if (trimmed.isEmpty() || genders.isEmpty()) return trimmed
        return when {
            trimmed.startsWith("@keywords ", ignoreCase = true) -> {
                val body = trimmed.substring(10).trim()
                if (body.isEmpty()) "" else "@keywords ($body)"
            }
            trimmed.startsWith("@lower ", ignoreCase = true) -> {
                val body = trimmed.substring(7).trim()
                if (body.isEmpty()) "" else "@lower ($body)"
            }
            else -> "($trimmed)"
        }
    }

    /**
     * 对列表页抓回的 [submissions] 应用客户端过滤与排序：
     * - [applyRating]：按 `General` / `Mature` / `Adult` 过滤（`/msg/submissions/` 使用）；
     * - [applyContentTypes]：按 FA `<figure>` 的 `t-*` 内容类型过滤（未解析出类型时放行，避免误伤）；
     * - [applyTimeRange]：按 `range` / `rangeFrom` / `rangeTo` 过滤上传时间戳（无时间戳条目放行）；
     * - [applySort]：按 `date asc` / `popularity`（结合本地缓存收藏数）排序，`date desc` 保留服务端顺序。
     */
    fun applyLocalListingFilters(
        submissions: List<Submission>,
        filters: SearchFilters,
        cardStats: Map<String, CardStats> = emptyMap(),
        applyRating: Boolean = true,
        applyContentTypes: Boolean = true,
        applyTimeRange: Boolean = true,
        applySort: Boolean = true,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): List<Submission> {
        if (submissions.isEmpty()) return submissions
        val norm = filters.normalized()
        val filterTypes = applyContentTypes && !norm.allContentTypesSelected
        val timeBounds = if (applyTimeRange && norm.range != "all") {
            resolveTimeRangeBoundsSec(norm.range, norm.rangeFrom, norm.rangeTo, nowEpochSec)
        } else {
            null
        }

        val filtered = submissions.filter { sub ->
            if (applyRating && !matchesRating(sub.rating, norm)) return@filter false
            if (filterTypes && !matchesContentType(sub.fileType, norm)) return@filter false
            if (timeBounds != null) {
                val ts = extractUploadTimestampSec(sub)
                if (ts > 0L) {
                    val (minSec, maxSec) = timeBounds
                    if (minSec != null && ts < minSec) return@filter false
                    if (maxSec != null && ts > maxSec) return@filter false
                }
            }
            true
        }

        if (!applySort || filtered.size <= 1) return filtered
        return when {
            norm.orderBy == "popularity" -> {
                val cmp = compareBy<Submission> { sub ->
                    maxOf(sub.favorites, cardStats[sub.id]?.favorites ?: 0)
                }.thenBy { it.id.toLongOrNull() ?: 0L }
                if (norm.orderDirection == "asc") filtered.sortedWith(cmp)
                else filtered.sortedWith(cmp.reversed())
            }
            norm.orderBy == "date" && norm.orderDirection == "asc" -> {
                filtered.sortedBy { it.id.toLongOrNull() ?: Long.MAX_VALUE }
            }
            else -> filtered
        }
    }

    internal fun matchesRating(rating: String, filters: SearchFilters): Boolean = when {
        rating.equals("Adult", ignoreCase = true) -> filters.ratingAdult
        rating.equals("Mature", ignoreCase = true) -> filters.ratingMature
        else -> filters.ratingGeneral
    }

    internal fun matchesContentType(fileType: String, filters: SearchFilters): Boolean {
        val norm = fileType.trim()
        if (norm.isEmpty()) return true
        return when {
            // FA 列表页 <figure> 对插画与摄影共用 t-image，任一勾选即放行
            norm.equals("Image", ignoreCase = true) -> filters.typeArt || filters.typePhoto
            norm.equals("Flash", ignoreCase = true) -> filters.typeFlash
            norm.equals("Music", ignoreCase = true) || norm.equals("Audio", ignoreCase = true) -> filters.typeMusic
            norm.equals("Story", ignoreCase = true) || norm.equals("Text", ignoreCase = true) -> filters.typeStory
            norm.equals("Poetry", ignoreCase = true) -> filters.typePoetry
            norm.equals("Video", ignoreCase = true) -> filters.typeVideo
            else -> true
        }
    }

    internal fun resolveTimeRangeBoundsSec(
        range: String,
        rangeFrom: String,
        rangeTo: String,
        nowEpochSec: Long
    ): Pair<Long?, Long?>? {
        val daySec = 86_400L
        return when (range) {
            "1day" -> (nowEpochSec - 1L * daySec) to null
            "3days" -> (nowEpochSec - 3L * daySec) to null
            "7days" -> (nowEpochSec - 7L * daySec) to null
            "30days" -> (nowEpochSec - 30L * daySec) to null
            "90days" -> (nowEpochSec - 90L * daySec) to null
            "1year" -> (nowEpochSec - 365L * daySec) to null
            "3years" -> (nowEpochSec - 3L * 365L * daySec) to null
            "5years" -> (nowEpochSec - 5L * 365L * daySec) to null
            "manual" -> {
                val parsedFrom = runCatching {
                    rangeFrom.takeIf { it.isNotBlank() }?.let {
                        LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
                    }
                }.getOrNull()
                val parsedTo = runCatching {
                    rangeTo.takeIf { it.isNotBlank() }?.let {
                        LocalDate.parse(it).plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond() - 1L
                    }
                }.getOrNull()
                if (parsedFrom == null && parsedTo == null) {
                    null
                } else if (parsedFrom != null && parsedTo != null && parsedFrom > parsedTo) {
                    val swappedFrom = LocalDate.parse(rangeTo).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
                    val swappedTo = LocalDate.parse(rangeFrom).plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond() - 1L
                    swappedFrom to swappedTo
                } else {
                    parsedFrom to parsedTo
                }
            }
            else -> null
        }
    }

    /**
     * 人性化内容类型切换：
     * - 当全部 7 项均选中（即「全部」态）时，点击某一项直接**单选该项**（一步聚焦，告别连点 6 次取消）；
     * - 处于子集态时，点击未选项加入、点击已选项移除；若全部取消或全部选满则自动回到「全部」态。
     */
    fun toggleContentTypeErgonomic(filters: SearchFilters, key: String): SearchFilters {
        val currentAll = filters.allContentTypesSelected
        if (key == CONTENT_TYPE_ALL) {
            return filters.copy(
                typeArt = true,
                typeFlash = true,
                typePhoto = true,
                typeMusic = true,
                typeStory = true,
                typePoetry = true,
                typeVideo = true
            )
        }
        val next = if (currentAll) {
            filters.copy(
                typeArt = key == CONTENT_TYPE_ART,
                typeFlash = key == CONTENT_TYPE_FLASH,
                typePhoto = key == CONTENT_TYPE_PHOTO,
                typeMusic = key == CONTENT_TYPE_MUSIC,
                typeStory = key == CONTENT_TYPE_STORY,
                typePoetry = key == CONTENT_TYPE_POETRY,
                typeVideo = key == CONTENT_TYPE_VIDEO
            )
        } else {
            when (key) {
                CONTENT_TYPE_ART -> filters.copy(typeArt = !filters.typeArt)
                CONTENT_TYPE_FLASH -> filters.copy(typeFlash = !filters.typeFlash)
                CONTENT_TYPE_PHOTO -> filters.copy(typePhoto = !filters.typePhoto)
                CONTENT_TYPE_MUSIC -> filters.copy(typeMusic = !filters.typeMusic)
                CONTENT_TYPE_STORY -> filters.copy(typeStory = !filters.typeStory)
                CONTENT_TYPE_POETRY -> filters.copy(typePoetry = !filters.typePoetry)
                CONTENT_TYPE_VIDEO -> filters.copy(typeVideo = !filters.typeVideo)
                else -> filters
            }
        }
        val noneSelected = !next.typeArt && !next.typeFlash && !next.typePhoto &&
            !next.typeMusic && !next.typeStory && !next.typePoetry && !next.typeVideo
        return if (noneSelected) {
            next.copy(
                typeArt = true,
                typeFlash = true,
                typePhoto = true,
                typeMusic = true,
                typeStory = true,
                typePoetry = true,
                typeVideo = true
            )
        } else {
            next
        }
    }

    /** 自定义时间范围自动修正起止顺序（若起始晚于结束则交换）。 */
    fun withNormalizedManualDates(filters: SearchFilters, from: String, to: String): SearchFilters {
        val cleanFrom = from.trim()
        val cleanTo = to.trim()
        if (cleanFrom.isNotEmpty() && cleanTo.isNotEmpty() && cleanFrom > cleanTo) {
            return filters.copy(range = "manual", rangeFrom = cleanTo, rangeTo = cleanFrom)
        }
        return filters.copy(range = "manual", rangeFrom = cleanFrom, rangeTo = cleanTo)
    }

    const val CONTENT_TYPE_ALL = "all"
    const val CONTENT_TYPE_ART = "art"
    const val CONTENT_TYPE_FLASH = "flash"
    const val CONTENT_TYPE_PHOTO = "photo"
    const val CONTENT_TYPE_MUSIC = "music"
    const val CONTENT_TYPE_STORY = "story"
    const val CONTENT_TYPE_POETRY = "poetry"
    const val CONTENT_TYPE_VIDEO = "video"
}
