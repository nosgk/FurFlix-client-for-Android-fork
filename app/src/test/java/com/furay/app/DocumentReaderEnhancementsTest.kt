package com.furay.app

import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import com.furay.app.data.download.DownloadStatus
import com.furay.app.data.download.DownloadTask
import com.furay.app.data.download.pruneDownloadTasks
import com.furay.app.data.local.LocalLibraryManager
import com.furay.app.data.local.ReaderPreferences
import com.furay.app.data.model.GalleryScrollAnchor
import com.furay.app.data.remote.ImageLoadProgress
import com.furay.app.ui.components.BilingualStyleSpec
import com.furay.app.ui.components.BilingualTranslationStyle
import com.furay.app.ui.components.DetailReturnSync
import com.furay.app.ui.components.ReaderTapZone
import com.furay.app.ui.components.SessionScrollMemory
import com.furay.app.ui.components.classifyReaderTapZone
import com.furay.app.ui.components.computeParagraphTextIndent
import com.furay.app.ui.components.normalizeParagraphForIndent
import com.furay.app.utils.DocumentTextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class DocumentReaderEnhancementsTest {

    // ── First-line indentation ──────────────────────────────────────────────

    @Test
    fun normalizeParagraphForIndent_stripsFullwidthAndAsciiSpacesWhenEnabled() {
        val raw = "\u3000\u3000  第一章开始了。"
        assertEquals(
            "第一章开始了。",
            normalizeParagraphForIndent(raw, firstLineIndentEm = 2f, isHeading = false, isContinuationSlice = false)
        )
        // Disabled indent leaves original leading whitespace untouched
        assertEquals(
            raw,
            normalizeParagraphForIndent(raw, firstLineIndentEm = 0f, isHeading = false, isContinuationSlice = false)
        )
        // Headings and continuation slices are never stripped/indented
        assertEquals(
            raw,
            normalizeParagraphForIndent(raw, firstLineIndentEm = 2f, isHeading = true, isContinuationSlice = false)
        )
        assertEquals(
            raw,
            normalizeParagraphForIndent(raw, firstLineIndentEm = 2f, isHeading = false, isContinuationSlice = true)
        )
    }

    @Test
    fun computeParagraphTextIndent_scalesByEmAndClampsAndSkipsHeadingsAndContinuations() {
        assertEquals(
            TextIndent.None,
            computeParagraphTextIndent(18f, firstLineIndentEm = 0f, isHeading = false, isContinuationSlice = false)
        )
        assertEquals(
            TextIndent(firstLine = 36f.sp),
            computeParagraphTextIndent(18f, firstLineIndentEm = 2f, isHeading = false, isContinuationSlice = false)
        )
        // Clamped to MAX_FIRST_LINE_INDENT_EM (4.0)
        assertEquals(
            TextIndent(firstLine = (20f * ReaderPreferences.MAX_FIRST_LINE_INDENT_EM).sp),
            computeParagraphTextIndent(20f, firstLineIndentEm = 9f, isHeading = false, isContinuationSlice = false)
        )
        assertEquals(
            TextIndent.None,
            computeParagraphTextIndent(18f, firstLineIndentEm = 2f, isHeading = true, isContinuationSlice = false)
        )
        assertEquals(
            TextIndent.None,
            computeParagraphTextIndent(18f, firstLineIndentEm = 2f, isHeading = false, isContinuationSlice = true)
        )
    }

    // ── Bilingual translation styles ────────────────────────────────────────

    @Test
    fun bilingualStyleSpec_clampsFontScaleAndProvidesConsistentInsets() {
        assertEquals(BilingualTranslationStyle.PLAIN, BilingualTranslationStyle.fromStored("UNKNOWN"))
        assertEquals(BilingualTranslationStyle.CARD, BilingualTranslationStyle.fromStored("CARD"))

        val tiny = BilingualStyleSpec(style = BilingualTranslationStyle.HIGHLIGHT, fontScale = 0.2f)
        assertEquals(ReaderPreferences.MIN_BILINGUAL_FONT_SCALE, tiny.clampedFontScale, 0.0001f)
        assertEquals(13.5f, tiny.effectiveFontSp(18f), 0.001f)
        assertEquals(11f, tiny.effectiveFontSp(12f), 0.001f)

        val huge = BilingualStyleSpec(style = BilingualTranslationStyle.CARD, fontScale = 3.0f)
        assertEquals(ReaderPreferences.MAX_BILINGUAL_FONT_SCALE, huge.clampedFontScale, 0.0001f)
        assertTrue(huge.horizontalInsetDp() > 0f)
        assertTrue(huge.verticalInsetDp() > 0f)

        val plain = BilingualStyleSpec(style = BilingualTranslationStyle.PLAIN)
        assertEquals(0f, plain.horizontalInsetDp(), 0.0001f)
        assertEquals(0f, plain.verticalInsetDp(), 0.0001f)
    }

    // ── Tap zone navigation (Fast Read / Line Focus / Paragraph) ────────────

    @Test
    fun classifyReaderTapZone_splitsLeftCenterRightAccurately() {
        assertEquals(ReaderTapZone.LEFT, classifyReaderTapZone(100f, 1000))
        assertEquals(ReaderTapZone.LEFT, classifyReaderTapZone(279f, 1000))
        assertEquals(ReaderTapZone.CENTER, classifyReaderTapZone(280f, 1000))
        assertEquals(ReaderTapZone.CENTER, classifyReaderTapZone(500f, 1000))
        assertEquals(ReaderTapZone.CENTER, classifyReaderTapZone(720f, 1000))
        assertEquals(ReaderTapZone.RIGHT, classifyReaderTapZone(721f, 1000))
        assertEquals(ReaderTapZone.RIGHT, classifyReaderTapZone(999f, 1000))
        assertEquals(ReaderTapZone.CENTER, classifyReaderTapZone(100f, 0))
    }

    // ── Local file & folder library helpers ─────────────────────────────────

    @Test
    fun localLibraryManager_extensionDetectionTitleAndNaturalSort() {
        assertTrue(LocalLibraryManager.isSupportedDocumentExtension("txt"))
        assertTrue(LocalLibraryManager.isSupportedDocumentExtension(".EPUB"))
        assertTrue(LocalLibraryManager.isSupportedDocumentExtension("pdf"))
        assertFalse(LocalLibraryManager.isSupportedDocumentExtension("mp4"))
        assertFalse(LocalLibraryManager.isSupportedDocumentExtension("apk"))

        assertEquals("pdf", LocalLibraryManager.inferExtension("story", "application/pdf"))
        assertEquals("epub", LocalLibraryManager.inferExtension("book.epub", "application/octet-stream"))
        assertEquals("txt", LocalLibraryManager.inferExtension("notes", "text/plain; charset=utf-8"))

        assertEquals("My Novel", LocalLibraryManager.deriveBookTitle("My Novel.epub"))
        assertEquals("Untitled", LocalLibraryManager.deriveBookTitle("   "))

        val chapters = listOf("Chapter 10.txt", "Chapter 2.txt", "Chapter 1.txt", "chapter 11.txt")
        val sorted = chapters.sortedWith(LocalLibraryManager::compareNatural)
        assertEquals(
            listOf("Chapter 1.txt", "Chapter 2.txt", "Chapter 10.txt", "chapter 11.txt"),
            sorted
        )
    }

    // ── Local Chinese TXT encoding & single-newline novel paragraphs ────────

    @Test
    fun documentTextExtractor_decodesGb18030AndUtf16Bom() {
        val sample = "第一章 森林里的微风"
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))
        assertEquals(sample, DocumentTextExtractor.decodeText(gbBytes))

        val utf16LeWithBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, DocumentTextExtractor.decodeText(utf16LeWithBom))
    }

    @Test
    fun documentTextExtractor_splitsSingleNewlineNovelParagraphs() {
        val novel = "\u3000\u3000第一段正文内容足够长用于识别小说格式。\n\u3000\u3000第二段紧接着开始新的情节发展。\n\u3000\u3000第三段继续描写风声与树影。"
        val paragraphs = DocumentTextExtractor.textToParagraphs(novel)
        assertEquals(3, paragraphs.size)
        assertTrue(paragraphs[0].contains("第一段"))
        assertTrue(paragraphs[2].contains("第三段"))
    }

    // ── Memory leak bounds regression tests ─────────────────────────────────

    @Test
    fun imageLoadProgress_autoEvictsOnClearAndStaysBounded() {
        ImageLoadProgress.resetForTest()
        val url = "https://t.furaffinity.net/test-1.jpg"
        ImageLoadProgress.begin(url)
        assertEquals(1, ImageLoadProgress.trackedCount())
        ImageLoadProgress.clear(url)
        assertEquals(0, ImageLoadProgress.trackedCount())

        // Flood > 2x MAX_TRACKED_URLS without calling clear: map must stay bounded
        for (i in 0 until 260) {
            ImageLoadProgress.begin("https://t.furaffinity.net/flood-$i.jpg")
        }
        assertTrue(
            "ImageLoadProgress map must stay bounded, got ${ImageLoadProgress.trackedCount()}",
            ImageLoadProgress.trackedCount() <= ImageLoadProgress.MAX_TRACKED_URLS + 1
        )
        ImageLoadProgress.resetForTest()
    }

    @Test
    fun downloadManager_pruneTasksKeepsAllActiveAndCapsTerminalTasks() {
        val tasks = mutableListOf<DownloadTask>()
        var id = 1L
        // 50 completed + 5 queued + 2 running
        repeat(50) {
            tasks.add(
                DownloadTask(
                    id = id++,
                    submissionId = "done_$it",
                    url = "https://example.com/$it",
                    fileName = "f$it.jpg",
                    author = "a",
                    title = "t",
                    status = DownloadStatus.COMPLETED
                )
            )
        }
        repeat(5) {
            tasks.add(
                DownloadTask(
                    id = id++,
                    submissionId = "queued_$it",
                    url = "https://example.com/q$it",
                    fileName = "q$it.jpg",
                    author = "a",
                    title = "t",
                    status = DownloadStatus.QUEUED
                )
            )
        }
        repeat(2) {
            tasks.add(
                DownloadTask(
                    id = id++,
                    submissionId = "run_$it",
                    url = "https://example.com/r$it",
                    fileName = "r$it.jpg",
                    author = "a",
                    title = "t",
                    status = DownloadStatus.RUNNING
                )
            )
        }

        val pruned = pruneDownloadTasks(tasks)
        assertEquals(40 + 5 + 2, pruned.size)
        assertEquals(5, pruned.count { it.status == DownloadStatus.QUEUED })
        assertEquals(2, pruned.count { it.status == DownloadStatus.RUNNING })
        assertEquals(40, pruned.count { it.status == DownloadStatus.COMPLETED })
        // Oldest 10 completed tasks (done_0..done_9) dropped, done_10..done_49 kept
        assertFalse(pruned.any { it.submissionId == "done_0" })
        assertTrue(pruned.any { it.submissionId == "done_10" })
        assertTrue(pruned.any { it.submissionId == "done_49" })
    }

    @Test
    fun galleryTimelineCaches_evictOldestBeyondLruLimit() {
        for (i in 0 until 150) {
            SessionScrollMemory.put("test_k_$i", GalleryScrollAnchor(index = i, offsetPx = 0))
        }
        assertNull(SessionScrollMemory.get("test_k_0"))
        assertNotNull(SessionScrollMemory.get("test_k_149"))
        SessionScrollMemory.clearPrefix("test_k_")

        for (i in 0 until 80) {
            DetailReturnSync.record("src_$i", "init_$i", "last_$i")
        }
        assertNull(DetailReturnSync.peek("src_0"))
        assertNotNull(DetailReturnSync.peek("src_79"))
        for (i in 0 until 80) DetailReturnSync.clear("src_$i")
    }
}
