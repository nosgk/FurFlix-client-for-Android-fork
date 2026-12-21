package com.furflix.app.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Gallery presentation style:
 * - [CLASSIC]: Existing grid / masonry / list card layout.
 * - [TWITTER]: Twitter/X-inspired single-column social timeline feed with author header,
 *   full-width media preview, and interactive engagement action bar.
 */
@Serializable
enum class GalleryPresentationStyle(val id: String) {
    CLASSIC("classic"),
    TWITTER("twitter");

    companion object {
        fun fromId(raw: String?): GalleryPresentationStyle = when (raw?.trim()?.lowercase()) {
            "twitter", "x", "feed" -> TWITTER
            else -> CLASSIC
        }
    }
}

/**
 * Scope where the selected gallery presentation style applies:
 * - [GLOBAL]: Applies to all supported gallery feeds.
 * - [LOCAL]: Only the user-selected [GalleryStyleConfig.twitterTargets] use Twitter style;
 *   all other feeds stay in Classic style.
 */
@Serializable
enum class GalleryStyleScope(val id: String) {
    GLOBAL("global"),
    LOCAL("local");

    companion object {
        fun fromId(raw: String?): GalleryStyleScope = when (raw?.trim()?.lowercase()) {
            "local", "partial", "selected" -> LOCAL
            else -> GLOBAL
        }
    }
}

/**
 * Supported gallery feed sections that can independently toggle Twitter view when
 * [GalleryStyleScope.LOCAL] is chosen.
 */
@Serializable
enum class GalleryStyleTarget(val id: String) {
    BROWSE_FOR_YOU("browse_for_you"),
    BROWSE_FOLLOWING("browse_following"),
    BROWSE_LATEST("browse_latest"),
    SEARCH("search"),
    FAVORITES("favorites"),
    HISTORY("history"),
    USER_PROFILE("user_profile");

    companion object {
        fun fromId(raw: String?): GalleryStyleTarget? =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }

        val defaultLocalSelection: Set<GalleryStyleTarget> = setOf(
            BROWSE_FOR_YOU,
            BROWSE_FOLLOWING,
            BROWSE_LATEST
        )
    }
}

/**
 * Complete user configuration for Classic vs. Twitter gallery browsing view.
 */
@Serializable
data class GalleryStyleConfig(
    val style: GalleryPresentationStyle = GalleryPresentationStyle.CLASSIC,
    val scope: GalleryStyleScope = GalleryStyleScope.GLOBAL,
    val twitterTargets: Set<GalleryStyleTarget> = GalleryStyleTarget.defaultLocalSelection
) {
    /**
     * Returns true when [target] should render with the Twitter-style timeline layout.
     * - If [style] is [GalleryPresentationStyle.CLASSIC]: always false.
     * - If [scope] is [GalleryStyleScope.GLOBAL]: always true.
     * - If [scope] is [GalleryStyleScope.LOCAL]: true iff [target] is in [twitterTargets].
     */
    fun isTwitterFor(target: GalleryStyleTarget): Boolean {
        if (style != GalleryPresentationStyle.TWITTER) return false
        return when (scope) {
            GalleryStyleScope.GLOBAL -> true
            GalleryStyleScope.LOCAL -> target in twitterTargets
        }
    }

    fun toggleTarget(target: GalleryStyleTarget): GalleryStyleConfig {
        val next = if (target in twitterTargets) twitterTargets - target else twitterTargets + target
        return copy(twitterTargets = next)
    }

    fun normalized(): GalleryStyleConfig = copy(
        twitterTargets = twitterTargets.toSet()
    )

    fun encodeJson(): String = json.encodeToString(serializer(), normalized())

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decodeJson(raw: String?): GalleryStyleConfig {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return GalleryStyleConfig()
            return runCatching {
                json.decodeFromString(serializer(), trimmed).normalized()
            }.getOrDefault(GalleryStyleConfig())
        }
    }
}
