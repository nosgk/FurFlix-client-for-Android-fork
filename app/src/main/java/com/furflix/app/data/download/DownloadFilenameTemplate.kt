package com.furflix.app.data.download

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 可在自定义下载命名模板中使用的占位键值。
 * 故意保持精简、语义直观，配合 UI 按钮一键插入，不堆砌晦涩开关。
 */
enum class FilenameToken(
    val token: String,
    val sampleValue: String
) {
    TITLE("{title}", "Starry_Night"),
    ID("{id}", "66212428"),
    AUTHOR("{author}", "Zyyphelze"),
    USERNAME("{username}", "zyyphelze"),
    DATE("{date}", "2026-08-31"),
    RATING("{rating}", "General"),
    CATEGORY("{category}", "Artwork"),
    TYPE("{type}", "Image")
}

/** 渲染命名模板所需的作品上下文（纯数据，不依赖 Android 框架，便于 JVM 单测）。 */
data class DownloadNamingContext(
    val id: String,
    val title: String = "",
    val author: String = "",
    val username: String = "",
    val uploadTimestampSec: Long = 0L,
    val dateText: String = "",
    val rating: String = "",
    val category: String = "",
    val fileType: String = "",
    val extension: String = "jpg"
)

/** 模板渲染后的安全路径：可选多级相对子文件夹 + 不含扩展名的文件名 + 小写扩展名。 */
data class ResolvedDownloadPath(
    val subDirs: List<String>,
    val baseName: String,
    val extension: String
) {
    val fileName: String get() = "$baseName.$extension"

    /** 返回供界面预览的相对路径（如 `Pictures/FurFlix/Zyyphelze/Starry_Night_66212428.png`）。 */
    fun previewPath(baseFolder: String): String {
        val cleanBase = baseFolder.trim().trim('/')
        val parts = buildList {
            if (cleanBase.isNotEmpty()) add(cleanBase)
            addAll(subDirs)
            add(fileName)
        }
        return parts.joinToString("/")
    }
}

/**
 * 自定义下载文件名命名模板解析器：
 * - 支持 `{title}` / `{id}` / `{author}` / `{username}` / `{date}` / `{rating}` / `{category}` / `{type}`；
 * - 支持 `/` 分隔多级子文件夹（自动过滤 `..`/非法字符/空段/过深层级）；
 * - 扩展名自动按真实媒体类型追加（若用户误写 `.{ext}` 会自动剥离避免双扩展名）。
 */
object DownloadFilenameTemplate {

    const val DEFAULT_TEMPLATE = "{title}_{id}"

    private const val MAX_SUBDIR_DEPTH = 4
    private const val MAX_DIR_SEGMENT_LEN = 50
    private const val MAX_FILENAME_STEM_LEN = 100

    private val ILLEGAL_FS_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val MULTI_SPACE_RE = Regex("""\s+""")
    private val MULTI_UNDERSCORE_RE = Regex("""_{2,}""")
    private val EXT_TOKEN_SUFFIX_RE = Regex("""\.?\{ext\}$""", RegexOption.IGNORE_CASE)

    /** 快捷模板预设（供设置页一键套用）。 */
    val PRESETS: List<String> = listOf(
        DEFAULT_TEMPLATE,
        "{author}/{title}_{id}",
        "{author}/{date}_{title}_{id}",
        "{type}/{author}_{username}/{title}_{id}"
    )

    val SAMPLE_CONTEXT = DownloadNamingContext(
        id = "66212428",
        title = "Starry Night",
        author = "Zyyphelze",
        username = "zyyphelze",
        uploadTimestampSec = 1_788_188_265L,
        dateText = "August 31, 2026 22:57:45",
        rating = "General",
        category = "Artwork",
        fileType = "Image",
        extension = "png"
    )

    fun render(
        template: String,
        ctx: DownloadNamingContext,
        timeZone: TimeZone = TimeZone.getDefault()
    ): ResolvedDownloadPath {
        val rawTemplate = template.trim()
            .replace('\\', '/')
            .let { EXT_TOKEN_SUFFIX_RE.replace(it, "") }
            .ifEmpty { DEFAULT_TEMPLATE }

        val dateStr = resolveShortDate(ctx.uploadTimestampSec, ctx.dateText, timeZone)
        val cleanAuthor = ctx.author.trim().ifEmpty { ctx.username.trim() }.ifEmpty { "Unknown" }
        val cleanUsername = ctx.username.trim().trimStart('~', '!', '@').ifEmpty { cleanAuthor }
        val cleanTitle = ctx.title.trim().ifEmpty { "submission" }
        val cleanId = ctx.id.trim().ifEmpty { "0" }
        val cleanRating = ctx.rating.trim().ifEmpty { "General" }
        val cleanCategory = ctx.category.trim().ifEmpty { "Artwork" }
        val cleanType = ctx.fileType.trim().ifEmpty { inferTypeFromExt(ctx.extension) }

        val tokenMap = mapOf(
            "{title}" to cleanTitle,
            "{id}" to cleanId,
            "{author}" to cleanAuthor,
            "{username}" to cleanUsername,
            "{date}" to dateStr,
            "{rating}" to cleanRating,
            "{category}" to cleanCategory,
            "{type}" to cleanType
        )

        // 先按 `/` 拆段，再在每段内替换键值——防止标题或昵称自带 `/` 意外建出多余目录
        val rawSegments = rawTemplate.split('/')
        val renderedSegments = rawSegments.map { segment ->
            var out = segment
            for ((k, v) in tokenMap) {
                out = out.replace(k, v, ignoreCase = true)
            }
            out
        }

        val lastRaw = renderedSegments.lastOrNull().orEmpty()
        val folderRaws = if (renderedSegments.size > 1) {
            renderedSegments.dropLast(1)
        } else {
            emptyList()
        }

        val safeDirs = folderRaws
            .map { sanitizeSegment(it, MAX_DIR_SEGMENT_LEN) }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .take(MAX_SUBDIR_DEPTH)

        val safeBase = sanitizeSegment(lastRaw, MAX_FILENAME_STEM_LEN)
            .takeIf { it.isNotEmpty() && it != "." && it != ".." }
            ?: "submission_$cleanId"

        val cleanExt = ctx.extension.trim().trimStart('.').lowercase(Locale.ROOT)
            .takeIf { Regex("^[a-z0-9]{1,5}$").matches(it) }
            ?: "jpg"

        return ResolvedDownloadPath(
            subDirs = safeDirs,
            baseName = safeBase,
            extension = cleanExt
        )
    }

    fun samplePreview(
        template: String,
        baseFolder: String = "Pictures/FurFlix",
        timeZone: TimeZone = TimeZone.getTimeZone("UTC")
    ): String = render(template, SAMPLE_CONTEXT, timeZone).previewPath(baseFolder)

    fun sanitizeSegment(raw: String, maxLen: Int): String {
        val cleaned = ILLEGAL_FS_CHARS.replace(raw, "_")
            .let { MULTI_SPACE_RE.replace(it, " ") }
            .trim()
            .trim('.')
            .trim()
            .replace(" ", "_")
            .let { MULTI_UNDERSCORE_RE.replace(it, "_") }
            .trim('_', '.')
        return truncateCodePoints(cleaned, maxLen).trim('_', '.')
    }

    private fun resolveShortDate(
        uploadTimestampSec: Long,
        dateText: String,
        timeZone: TimeZone
    ): String {
        val epochSec = MediaMetadataSanitizer.resolveUploadEpochSeconds(uploadTimestampSec, dateText)
        if (epochSec > 0L) {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                this.timeZone = timeZone
            }.format(Date(epochSec * 1000L))
        }
        return "unknown-date"
    }

    private fun inferTypeFromExt(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "mp3", "m4a", "ogg", "wav", "flac", "aac", "mid", "midi" -> "Music"
        "txt", "rtf" -> "Story"
        "pdf", "doc", "docx" -> "Document"
        "swf" -> "Flash"
        "mp4", "webm", "mov" -> "Video"
        else -> "Image"
    }

    private fun truncateCodePoints(text: String, maxCodePoints: Int): String {
        if (maxCodePoints <= 0 || text.isEmpty()) return ""
        if (text.length <= maxCodePoints) return text
        var cpCount = 0
        var i = 0
        while (i < text.length && cpCount < maxCodePoints) {
            i += Character.charCount(text.codePointAt(i))
            cpCount++
        }
        return text.substring(0, i)
    }
}
