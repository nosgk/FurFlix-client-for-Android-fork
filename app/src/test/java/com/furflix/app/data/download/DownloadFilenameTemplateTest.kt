package com.furflix.app.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class DownloadFilenameTemplateTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private val sample = DownloadNamingContext(
        id = "66212428",
        title = "Starry Night",
        author = "Zyyphelze",
        username = "zyyphelze",
        uploadTimestampSec = 1_788_188_265L, // 2026-08-31 UTC
        dateText = "August 31, 2026 22:57:45",
        rating = "General",
        category = "Artwork",
        fileType = "Music",
        extension = "mp3"
    )

    @Test
    fun `default template renders title and id with resolved extension`() {
        val res = DownloadFilenameTemplate.render(DownloadFilenameTemplate.DEFAULT_TEMPLATE, sample, utc)
        assertTrue(res.subDirs.isEmpty())
        assertEquals("Starry_Night_66212428", res.baseName)
        assertEquals("mp3", res.extension)
        assertEquals("Starry_Night_66212428.mp3", res.fileName)
    }

    @Test
    fun `slash creates safe nested subfolders while slashes inside token values are sanitized`() {
        val tricky = sample.copy(
            author = "Artist/Name:Bad*",
            title = "Part 1/2: <Finale>?"
        )
        val res = DownloadFilenameTemplate.render("{type}/{author}/{date}_{title}_{id}", tricky, utc)
        assertEquals(listOf("Music", "Artist_Name_Bad"), res.subDirs)
        assertEquals("2026-08-31_Part_1_2_Finale_66212428", res.baseName)
        assertEquals("mp3", res.extension)
    }

    @Test
    fun `path traversal segments and excessive nesting depth are prevented`() {
        val res = DownloadFilenameTemplate.render(
            "../a/./b/c/d/e/f/{title}_{id}.{ext}",
            sample,
            utc
        )
        assertEquals(listOf("a", "b", "c", "d"), res.subDirs)
        assertEquals("Starry_Night_66212428.mp3", res.fileName)
        assertFalse(res.fileName.contains("{ext}"))
    }

    @Test
    fun `unicode CJK and emoji characters survive sanitization and truncate without splitting surrogates`() {
        val longUnicode = "星空之夜🎨".repeat(40)
        val res = DownloadFilenameTemplate.render(
            "{author}/{title}",
            sample.copy(author = "画师测试", title = longUnicode),
            utc
        )
        assertEquals(listOf("画师测试"), res.subDirs)
        assertTrue(res.baseName.codePointCount(0, res.baseName.length) <= 100)
        // 确认尾部不是孤立的高代理项
        assertFalse(Character.isHighSurrogate(res.baseName.last()))
    }

    @Test
    fun `blank template falls back to default and previewPath joins cleanly`() {
        val res = DownloadFilenameTemplate.render("   ", sample, utc)
        assertEquals("Starry_Night_66212428.mp3", res.fileName)
        assertEquals("Pictures/FurFlix/Starry_Night_66212428.mp3", res.previewPath("Pictures/FurFlix/"))
    }
}
