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
}
