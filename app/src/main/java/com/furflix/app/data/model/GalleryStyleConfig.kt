package com.furflix.app.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.min

/**
 * Gallery presentation style:
 * - [CLASSIC]: Existing grid / masonry / list card layout.
 * - [TWITTER]: Twitter/X-inspired single-column social timeline feed with author header,
 *   adaptive media preview, and interactive engagement action bar.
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
 * Computed dp metrics for a single [TwitterSubmissionCard] row so images stay balanced
 * across high-DPI phones, foldables, and tablets while obeying user layout preferences.
 */
data class TwitterMediaLayout(
    val cardMaxWidthDp: Float,
    val horizontalPaddingDp: Float,
    val mediaWidthDp: Float,
    val mediaHeightDp: Float
)

/**
 * Complete user configuration for Classic vs. Twitter gallery browsing view,
 * including adaptive high-DPI sizing and customizable Twitter-feed spacing/scaling controls.
 */
@Serializable
data class GalleryStyleConfig(
    val style: GalleryPresentationStyle = GalleryPresentationStyle.CLASSIC,
    val scope: GalleryStyleScope = GalleryStyleScope.GLOBAL,
    val twitterTargets: Set<GalleryStyleTarget> = GalleryStyleTarget.defaultLocalSelection,
    val twitterAdaptiveSize: Boolean = true,
    val twitterHorizontalPaddingDp: Int = DEFAULT_TWITTER_HORIZONTAL_PADDING_DP,
    val twitterMediaScale: Float = DEFAULT_TWITTER_MEDIA_SCALE,
    val twitterMaxMediaHeightPercent: Int = DEFAULT_TWITTER_MAX_HEIGHT_PERCENT
) {
    /**
     * Returns true when [target] should render with the Twitter-style timeline layout.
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

    fun resetTwitterLayout(): GalleryStyleConfig = copy(
        twitterAdaptiveSize = true,
        twitterHorizontalPaddingDp = DEFAULT_TWITTER_HORIZONTAL_PADDING_DP,
        twitterMediaScale = DEFAULT_TWITTER_MEDIA_SCALE,
        twitterMaxMediaHeightPercent = DEFAULT_TWITTER_MAX_HEIGHT_PERCENT
    )

    fun normalized(): GalleryStyleConfig = copy(
        twitterTargets = twitterTargets.toSet(),
        twitterHorizontalPaddingDp = twitterHorizontalPaddingDp.coerceIn(
            MIN_TWITTER_HORIZONTAL_PADDING_DP,
            MAX_TWITTER_HORIZONTAL_PADDING_DP
        ),
        twitterMediaScale = if (twitterMediaScale.isFinite()) {
            twitterMediaScale.coerceIn(MIN_TWITTER_MEDIA_SCALE, MAX_TWITTER_MEDIA_SCALE)
        } else {
            DEFAULT_TWITTER_MEDIA_SCALE
        },
        twitterMaxMediaHeightPercent = twitterMaxMediaHeightPercent.coerceIn(
            MIN_TWITTER_MAX_HEIGHT_PERCENT,
            MAX_TWITTER_MAX_HEIGHT_PERCENT
        )
    )

    fun encodeJson(): String = json.encodeToString(serializer(), normalized())

    companion object {
        const val DEFAULT_TWITTER_HORIZONTAL_PADDING_DP = 16
        const val MIN_TWITTER_HORIZONTAL_PADDING_DP = 0
        const val MAX_TWITTER_HORIZONTAL_PADDING_DP = 320

        const val DEFAULT_TWITTER_MEDIA_SCALE = 1.0f
        const val MIN_TWITTER_MEDIA_SCALE = 0.55f
        const val MAX_TWITTER_MEDIA_SCALE = 1.25f

        const val DEFAULT_TWITTER_MAX_HEIGHT_PERCENT = 55
        const val MIN_TWITTER_MAX_HEIGHT_PERCENT = 30
        const val MAX_TWITTER_MAX_HEIGHT_PERCENT = 85

        /** Avatar (40dp) + gutter spacing (10dp) inside the Twitter card row. */
        private const val AVATAR_GUTTER_DP = 50f
        /** Comfortable internal left/right card padding inside the outer screen-edge margin. */
        private const val INNER_CARD_PADDING_DP = 12f
        /** Minimum total column width so narrow phones never collapse the content area. */
        private const val MIN_CARD_WIDTH_DP = 220f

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

        /**
         * Pure-Kotlin adaptive Twitter card & media sizing algorithm.
         *
         * On high-DPI screens (large dp viewport width/height, e.g. 460–600dp smallestWidth phones
         * or tablets), unbounded `fillMaxWidth().aspectRatio(...)` makes portrait artworks enormous.
         * When [GalleryStyleConfig.twitterAdaptiveSize] is enabled:
         * - Centers the feed column within a comfortable adaptive max width (capped around 480–540dp
         *   depending on viewport width & user scale) so high-DPI screens get clean balanced margins;
         * - Bounds media height to `screenHeightDp * maxHeightPercent%` (also gently bounded on very
         *   tall high-DPI displays) and shrinks width proportionally to preserve natural aspect ratio;
         * - Applies the user's [GalleryStyleConfig.twitterHorizontalPaddingDp] and
         *   [GalleryStyleConfig.twitterMediaScale] smoothly on top.
         */
        fun computeTwitterMediaLayout(
            screenWidthDp: Float,
            screenHeightDp: Float,
            aspectRatio: Float,
            config: GalleryStyleConfig
        ): TwitterMediaLayout {
            val clean = config.normalized()
            val safeScreenW = screenWidthDp.coerceAtLeast(280f)
            val safeScreenH = screenHeightDp.coerceAtLeast(480f)
            val safeRatio = if (aspectRatio.isFinite() && aspectRatio > 0f) {
                aspectRatio.coerceIn(0.55f, 1.90f)
            } else {
                4f / 3f
            }

            val userPad = clean.twitterHorizontalPaddingDp.toFloat()
            val scale = clean.twitterMediaScale

            // Outer gallery margin from left/right screen edges:
            // - Always responds monotonically to every dp of the user's side-margin slider.
            // - When adaptive high-DPI sizing is enabled on wide screens (> 460dp), adds gentle
            //   base centering margin on top while still letting the slider shift the gallery immediately.
            val adaptiveExtraMargin = if (clean.twitterAdaptiveSize && safeScreenW > 460f) {
                ((safeScreenW - 460f) / 2f).coerceAtMost(140f)
            } else {
                0f
            }
            val maxAllowedOuterMargin = ((safeScreenW - MIN_CARD_WIDTH_DP) / 2f).coerceAtLeast(0f)
            val effectiveOuterMargin = (adaptiveExtraMargin + userPad).coerceIn(0f, maxAllowedOuterMargin)
            val effectiveCardWidth = (safeScreenW - effectiveOuterMargin * 2f).coerceAtLeast(MIN_CARD_WIDTH_DP)
            val columnWidthDp = (effectiveCardWidth - INNER_CARD_PADDING_DP * 2f - AVATAR_GUTTER_DP).coerceAtLeast(140f)

            // Base media width follows user scale; when adaptive is on, high-DPI wide columns also cap media width
            val adaptiveMediaWidthCap = if (clean.twitterAdaptiveSize) {
                val referenceCap = if (safeScreenW >= 600f) 420f else 360f
                min(columnWidthDp, referenceCap * scale)
            } else {
                columnWidthDp * scale.coerceAtMost(1.0f)
            }
            var mediaW = min(columnWidthDp, adaptiveMediaWidthCap).coerceAtLeast(120f)
            var mediaH = mediaW / safeRatio

            // Cap vertical height relative to viewport height so tall portrait art never takes a whole screen
            val pctFraction = clean.twitterMaxMediaHeightPercent / 100f
            val viewportHeightCap = safeScreenH * pctFraction
            val maxMediaH = if (clean.twitterAdaptiveSize) {
                min(viewportHeightCap, 480f * scale)
            } else {
                viewportHeightCap
            }.coerceAtLeast(160f)

            if (mediaH > maxMediaH) {
                mediaH = maxMediaH
                mediaW = (mediaH * safeRatio).coerceIn(110f, columnWidthDp)
            }

            return TwitterMediaLayout(
                cardMaxWidthDp = effectiveCardWidth,
                horizontalPaddingDp = effectiveOuterMargin,
                mediaWidthDp = mediaW,
                mediaHeightDp = mediaH
            )
        }
    }
}
