package com.furflix.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryStyleConfigTest {

    @Test
    fun `classic style disables twitter across every target regardless of scope`() {
        val cfg = GalleryStyleConfig(
            style = GalleryPresentationStyle.CLASSIC,
            scope = GalleryStyleScope.GLOBAL,
            twitterTargets = GalleryStyleTarget.entries.toSet()
        )
        for (target in GalleryStyleTarget.entries) {
            assertFalse(cfg.isTwitterFor(target))
        }
    }

    @Test
    fun `twitter global enables twitter across every target`() {
        val cfg = GalleryStyleConfig(
            style = GalleryPresentationStyle.TWITTER,
            scope = GalleryStyleScope.GLOBAL,
            twitterTargets = emptySet()
        )
        for (target in GalleryStyleTarget.entries) {
            assertTrue(cfg.isTwitterFor(target))
        }
    }

    @Test
    fun `twitter local multi-select toggles individual sections and round-trips through JSON`() {
        var cfg = GalleryStyleConfig(
            style = GalleryPresentationStyle.TWITTER,
            scope = GalleryStyleScope.LOCAL,
            twitterTargets = setOf(GalleryStyleTarget.BROWSE_FOR_YOU, GalleryStyleTarget.BROWSE_FOLLOWING)
        )
        assertTrue(cfg.isTwitterFor(GalleryStyleTarget.BROWSE_FOR_YOU))
        assertTrue(cfg.isTwitterFor(GalleryStyleTarget.BROWSE_FOLLOWING))
        assertFalse(cfg.isTwitterFor(GalleryStyleTarget.FAVORITES))
        assertFalse(cfg.isTwitterFor(GalleryStyleTarget.USER_PROFILE))

        cfg = cfg.toggleTarget(GalleryStyleTarget.FAVORITES)
            .toggleTarget(GalleryStyleTarget.BROWSE_FOR_YOU)

        assertFalse(cfg.isTwitterFor(GalleryStyleTarget.BROWSE_FOR_YOU))
        assertTrue(cfg.isTwitterFor(GalleryStyleTarget.FAVORITES))

        val encoded = cfg.encodeJson()
        val decoded = GalleryStyleConfig.decodeJson(encoded)
        assertEquals(cfg, decoded)
    }

    @Test
    fun `twitter adaptive sizing keeps high-DPI portrait images bounded and respects custom spacing and scale`() {
        val defaultCfg = GalleryStyleConfig(style = GalleryPresentationStyle.TWITTER)

        // High-DPI phone (e.g. 520dp x 1100dp) with tall portrait artwork (2:3)
        val highDpiPortrait = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 520f,
            screenHeightDp = 1100f,
            aspectRatio = 0.67f,
            config = defaultCfg
        )
        assertTrue("Card max width should center below 520dp on high-DPI", highDpiPortrait.cardMaxWidthDp <= 460f)
        assertTrue("Portrait media height should stay comfortable (< 500dp)", highDpiPortrait.mediaHeightDp <= 480f)
        assertTrue("Aspect ratio preserved proportionally", highDpiPortrait.mediaWidthDp < highDpiPortrait.mediaHeightDp)

        // Custom side padding and smaller scale should visibly reduce media width
        val compactCfg = defaultCfg.copy(
            twitterHorizontalPaddingDp = 48,
            twitterMediaScale = 0.75f,
            twitterMaxMediaHeightPercent = 40
        )
        val compactLayout = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 412f,
            screenHeightDp = 915f,
            aspectRatio = 1.0f,
            config = compactCfg
        )
        val regularLayout = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 412f,
            screenHeightDp = 915f,
            aspectRatio = 1.0f,
            config = defaultCfg
        )
        assertEquals(48f, compactLayout.horizontalPaddingDp, 0.01f)
        assertTrue(compactLayout.mediaWidthDp < regularLayout.mediaWidthDp)

        // Out-of-range parameters clamp cleanly and round-trip through JSON
        val dirty = GalleryStyleConfig(
            style = GalleryPresentationStyle.TWITTER,
            twitterAdaptiveSize = false,
            twitterHorizontalPaddingDp = 999,
            twitterMediaScale = 5.0f,
            twitterMaxMediaHeightPercent = 5
        )
        val clean = GalleryStyleConfig.decodeJson(dirty.encodeJson())
        assertFalse(clean.twitterAdaptiveSize)
        assertEquals(GalleryStyleConfig.MAX_TWITTER_HORIZONTAL_PADDING_DP, clean.twitterHorizontalPaddingDp)
        assertEquals(GalleryStyleConfig.MAX_TWITTER_MEDIA_SCALE, clean.twitterMediaScale, 0.001f)
        assertEquals(GalleryStyleConfig.MIN_TWITTER_MAX_HEIGHT_PERCENT, clean.twitterMaxMediaHeightPercent)

        // Wide tablet screen: dragging twitterHorizontalPaddingDp MUST visibly shift outer gallery margins
        val tabletNarrow = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 1000f,
            screenHeightDp = 720f,
            aspectRatio = 1.0f,
            config = defaultCfg.copy(twitterHorizontalPaddingDp = 16)
        )
        val tabletMedium = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 1000f,
            screenHeightDp = 720f,
            aspectRatio = 1.0f,
            config = defaultCfg.copy(twitterHorizontalPaddingDp = 120)
        )
        val tabletWideMargin = GalleryStyleConfig.computeTwitterMediaLayout(
            screenWidthDp = 1000f,
            screenHeightDp = 720f,
            aspectRatio = 1.0f,
            config = defaultCfg.copy(twitterHorizontalPaddingDp = 240)
        )
        assertTrue(tabletMedium.horizontalPaddingDp > tabletNarrow.horizontalPaddingDp)
        assertTrue(tabletWideMargin.horizontalPaddingDp > tabletMedium.horizontalPaddingDp)
        assertTrue(tabletMedium.cardMaxWidthDp < tabletNarrow.cardMaxWidthDp)
        assertEquals(1000f, tabletMedium.cardMaxWidthDp + tabletMedium.horizontalPaddingDp * 2f, 0.5f)
    }
}
