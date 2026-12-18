package com.furflix.app.data.remote

import java.util.Locale

/**
 * Pure-Kotlin helpers for FurAffinity embedded video submissions
 * (`t-video` / `page-content-type-embed`). Kept free of Android framework
 * classes so unit tests run directly on the JVM.
 */
object VideoEmbedHelper {

    private val HOST_REGEX = Regex("^https?://([^/:?#]+)", RegexOption.IGNORE_CASE)
    private val DIRECT_VIDEO_EXTS = setOf("mp4", "webm", "mov", "m4v", "ogv", "m3u8")

    /** Allows only `http://` and `https://` URLs with no whitespace or control characters. */
    fun isSafeHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        val host = extractHost(trimmed)
        return host.isNotEmpty()
    }

    /** Normalizes protocol-relative URLs (`//...`) and rejects non-HTTP(S) schemes. */
    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val candidate = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> trimmed
        }
        return if (isSafeHttpUrl(candidate)) candidate else ""
    }

    fun extractHost(raw: String): String =
        HOST_REGEX.find(raw.trim())?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT).orEmpty()

    /** True when both URLs share the same host or [targetUrl] is a subdomain of [baseUrl]. */
    fun isSameOrSubdomain(targetUrl: String, baseUrl: String): Boolean {
        val targetHost = extractHost(targetUrl)
        val baseHost = extractHost(baseUrl)
        if (targetHost.isEmpty() || baseHost.isEmpty()) return false
        return targetHost == baseHost || targetHost.endsWith(".$baseHost")
    }

    /** Infers the display label of the hosting platform from an embed or external URL. */
    fun inferPlatform(embedUrl: String, externalUrl: String = ""): String {
        val host = extractHost(embedUrl).ifEmpty { extractHost(externalUrl) }
        return when {
            host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com") ||
                host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> "YouTube"
            host == "vimeo.com" || host.endsWith(".vimeo.com") -> "Vimeo"
            host == "drive.google.com" || host == "docs.google.com" ||
                host == "drive.usercontent.google.com" -> "Google Drive"
            host == "backblazeb2.com" || host.endsWith(".backblazeb2.com") -> "Backblaze"
            host == "streamable.com" || host.endsWith(".streamable.com") -> "Streamable"
            else -> ""
        }
    }

    /** True when [raw] points directly to a video media file/playlist rather than an embed page. */
    fun isDirectVideoUrl(raw: String): Boolean {
        if (!isSafeHttpUrl(raw)) return false
        val withoutQuery = raw.substringBefore('?').substringBefore('#')
        val lastSegment = withoutQuery.substringAfterLast('/')
        val ext = lastSegment.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in DIRECT_VIDEO_EXTS
    }

    fun isVideoEmbed(
        embedUrl: String,
        externalUrl: String,
        fileUrl: String,
        fullImageUrl: String
    ): Boolean = embedUrl.isNotBlank() ||
        (externalUrl.isNotBlank() && fileUrl.isBlank() && fullImageUrl.isBlank())

    fun escapeHtmlAttr(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }
}
