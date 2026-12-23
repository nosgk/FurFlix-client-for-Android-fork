package com.furflix.app.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachedMediaFilterTest {

    @Test
    fun acceptsStandardImageSubmissions() {
        assertTrue(
            CachedMediaScanner.isGalleryImageCandidate(
                fileType = "Art",
                fileExt = "png",
                url = "https://d.furaffinity.net/art/artist/12345/art.png",
                postId = "1001",
                nonImagePostIds = emptySet()
            )
        )
        assertTrue(
            CachedMediaScanner.isGalleryImageCandidate(
                fileType = "",
                fileExt = "gif",
                url = "https://d.furaffinity.net/art/artist/12345/anim.gif",
                postId = "1002",
                nonImagePostIds = emptySet()
            )
        )
        assertTrue(
            CachedMediaScanner.isGalleryImageCandidate(
                fileType = "Photography",
                fileExt = "jpg",
                url = "https://t.furaffinity.net/1003@600-1700000000.jpg",
                postId = "1003",
                nonImagePostIds = emptySet()
            )
        )
    }

    @Test
    fun rejectsStoryStoreFlashMusicVideoAndDocuments() {
        val rejectedTypes = listOf("Story", "Store", "Poetry", "Writing", "Flash", "Music", "Audio", "Video")
        for (type in rejectedTypes) {
            assertFalse(
                "Expected $type to be excluded from cached gallery",
                CachedMediaScanner.isGalleryImageCandidate(
                    fileType = type,
                    fileExt = "",
                    url = "https://t.furaffinity.net/2001@400-1700000000.jpg",
                    postId = "2001",
                    nonImagePostIds = emptySet()
                )
            )
        }

        val rejectedExts = listOf("swf", "mp3", "wav", "ogg", "pdf", "docx", "txt", "rtf", "mp4")
        for (ext in rejectedExts) {
            assertFalse(
                "Expected .$ext to be excluded from cached gallery",
                CachedMediaScanner.isGalleryImageCandidate(
                    fileType = "",
                    fileExt = ext,
                    url = "https://t.furaffinity.net/2002@400-1700000000.jpg",
                    postId = "2002",
                    nonImagePostIds = emptySet()
                )
            )
        }

        assertFalse(
            CachedMediaScanner.isGalleryImageCandidate(
                fileType = "",
                fileExt = "",
                url = "https://d.furaffinity.net/stories/artist/story_cover.jpg",
                postId = "2003",
                nonImagePostIds = emptySet()
            )
        )

        assertFalse(
            CachedMediaScanner.isGalleryImageCandidate(
                fileType = "",
                fileExt = "",
                url = "https://t.furaffinity.net/2004@400-1700000000.jpg",
                postId = "2004",
                nonImagePostIds = setOf("2004")
            )
        )
    }
}
