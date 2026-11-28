package com.furflix.app.data.log

import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDateTime

class AppLogFileStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `allocateSessionFile uses yyyyMMddHHmm dot log and appends suffix on same minute restart`() {
        val dir = tempFolder.newFolder("logs")
        val t1 = LocalDateTime.of(2026, 11, 28, 16, 43, 5)
        val first = LogFileStore.allocateSessionFile(dir, t1)
        assertEquals("202611281643.log", first.name)
        first.writeText("launch 1\n")

        val t2 = LocalDateTime.of(2026, 11, 28, 16, 43, 42)
        val second = LogFileStore.allocateSessionFile(dir, t2)
        assertEquals("202611281643_2.log", second.name)
        second.writeText("launch 2\n")

        val third = LogFileStore.allocateSessionFile(dir, t2)
        assertEquals("202611281643_3.log", third.name)

        val nextMinute = LocalDateTime.of(2026, 11, 28, 16, 44, 0)
        val fourth = LogFileStore.allocateSessionFile(dir, nextMinute)
        assertEquals("202611281644.log", fourth.name)
    }

    @Test
    fun `listLogFiles sorts newest first including multi-digit restart suffixes`() {
        val dir = tempFolder.newFolder("sorted_logs")
        listOf(
            "202611281643.log",
            "202611281643_2.log",
            "202611281643_10.log",
            "202611281644.log",
            "ignore.txt"
        ).forEach { File(dir, it).writeText("line\n") }

        val metas = LogFileStore.listLogFiles(dir, activeFileName = "202611281644.log")
        assertEquals(
            listOf(
                "202611281644.log",
                "202611281643_10.log",
                "202611281643_2.log",
                "202611281643.log"
            ),
            metas.map { it.name }
        )
        assertTrue(metas.first().isActive)
        assertFalse(metas[1].isActive)
    }

    @Test
    fun `formatLine and parseLine round trip embedded newlines and pipe in tag`() {
        val ts = 1_764_319_380_123L
        val raw = LogFileStore.formatLine(ts, AppLog.Level.WARNING, "CF|Gate", "line1\nline2")
        val parsed = LogFileStore.parseLine(raw, 42L)
        assertNotNull(parsed)
        assertEquals(AppLog.Level.WARNING, parsed!!.level)
        assertEquals("CF/Gate", parsed.tag)
        assertEquals("line1\nline2", parsed.message)
        assertEquals(42L, parsed.id)
    }

    @Test
    fun `readTailPage paginates backwards across small UTF8 chunks without dropping lines`() {
        val file = tempFolder.newFile("202611281700.log")
        val total = 55
        val lines = (1..total).map { i ->
            val level = if (i % 5 == 0) AppLog.Level.ERROR else AppLog.Level.INFO
            LogFileStore.formatLine(1_764_320_000_000L + i * 100L, level, "Worker", "中文事件#$i payload=value_$i")
        }
        file.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)

        // Walk newest -> oldest pages with small 190-byte chunks to force mid-line chunk seams
        val collected = ArrayList<LogFileStore.ParsedLine>()
        var cursor: Long? = null
        var safety = 0
        do {
            val page = LogFileStore.readTailPage(
                file = file,
                beforeOffset = cursor,
                maxEntries = 12,
                levelFilter = null,
                chunkBytes = 190
            )
            // Within each page, entries are chronological (oldest -> newest)
            assertTrue(page.entries.zipWithNext().all { (a, b) -> a.timeMillis <= b.timeMillis })
            collected.addAll(0, page.entries)
            cursor = page.nextBeforeOffset
            safety++
            assertTrue("Pagination loop exceeded guard", safety < 20)
            if (!page.hasMoreOlder) break
        } while (true)

        assertEquals(total, collected.size)
        assertEquals((1..total).map { "中文事件#$it payload=value_$it" }, collected.map { it.message })

        val errorOnly = LogFileStore.readTailPage(
            file = file,
            beforeOffset = null,
            maxEntries = 50,
            levelFilter = AppLog.Level.ERROR,
            chunkBytes = 190
        )
        assertEquals(total / 5, errorOnly.entries.size)
        assertTrue(errorOnly.entries.all { it.level == AppLog.Level.ERROR })
    }

    @Test
    fun `readTailText truncates oversized file at clean line boundary`() {
        val file = tempFolder.newFile("202611281705.log")
        val content = (1..40).joinToString("\n") { idx ->
            "2026-11-28 17:05:00.000 | INFO | Tag | line-number-$idx-padding-1234567890"
        } + "\n"
        file.writeText(content, Charsets.UTF_8)

        val (fullText, truncatedFull) = LogFileStore.readTailText(file, maxBytes = 64 * 1024)
        assertFalse(truncatedFull)
        assertEquals(content, fullText)

        val (tailText, truncatedTail) = LogFileStore.readTailText(file, maxBytes = 240)
        assertTrue(truncatedTail)
        assertTrue(tailText.isNotEmpty())
        assertTrue(tailText.startsWith("2026-11-28 "))
        assertTrue(tailText.contains("line-number-40"))
    }

    @Test
    fun `AppLog redacts secrets, deduplicates within 10s window, flushes to disk and cleans old logs`() = runBlocking {
        val dir = tempFolder.newFolder("applog_rt")
        val old1 = File(dir, "202611271000.log").apply { writeText("old1\n") }
        val old2 = File(dir, "202611280900.log").apply { writeText("old2\n") }

        AppLog.setLevel(AppLog.Level.INFO)
        AppLog.initDirectory(dir, LocalDateTime.of(2026, 11, 28, 18, 0, 0), "vTest")
        AppLog.clear()
        AppLog.flush()

        AppLog.debug("Hidden", "should be filtered out when level is INFO")
        AppLog.info("Http", "auth cookie=secretValue999; token:tok_abc_123")
        AppLog.warning("Retry", "HTTP 503 retry")
        AppLog.warning("Retry", "HTTP 503 retry")
        AppLog.warning("Retry", "HTTP 503 retry")
        AppLog.flush()

        val mem = AppLog.entries.value
        assertEquals(2, mem.size)
        assertFalse(mem.first().message.contains("secretValue999"))
        assertFalse(mem.first().message.contains("tok_abc_123"))
        assertTrue(mem.first().message.contains("[redacted]"))
        assertEquals(3, mem.last().repeatCount)
        assertTrue(mem.last().message.endsWith("×3"))

        val activeFile = AppLog.activeSessionFile()
        assertNotNull(activeFile)
        val page = AppLog.readLogPage(activeFile!!, maxEntries = 50)
        assertEquals(2, page.entries.size)

        val removed = AppLog.clearOldLogFiles()
        assertEquals(2, removed)
        assertFalse(old1.exists())
        assertFalse(old2.exists())
        assertTrue(activeFile.exists())

        AppLog.clear()
        AppLog.flush()
    }

    @Test
    fun `LogHttpSummary masks set-cookie values and classifies throwables`() {
        val req = Request.Builder().url("https://www.furaffinity.net/browse/").build()
        val resp = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .header("Cf-Mitigated", "challenge")
            .header("CF-Ray", "12345-NRT")
            .header("fa-upstream", "mainsite-01")
            .addHeader("Set-Cookie", "cf_clearance=SUPER_SECRET_COOKIE; Path=/; HttpOnly")
            .addHeader("Set-Cookie", "__cf_bm=OTHER_SECRET; Path=/")
            .build()

        val summary = LogHttpSummary.formatResponseHeaders(resp)
        assertTrue(summary.contains("cf-mitigated=challenge"))
        assertTrue(summary.contains("cf-ray=12345-NRT"))
        assertTrue(summary.contains("fa-upstream=mainsite-01"))
        assertTrue(summary.contains("set-cookie-keys=cf_clearance,__cf_bm"))
        assertFalse(summary.contains("SUPER_SECRET_COOKIE"))
        assertFalse(summary.contains("OTHER_SECRET"))

        assertEquals(
            LogHttpSummary.FailureKind.TIMEOUT,
            LogHttpSummary.classifyThrowable(SocketTimeoutException("read timed out")).kind
        )
        assertEquals(
            LogHttpSummary.FailureKind.NETWORK,
            LogHttpSummary.classifyThrowable(UnknownHostException("t.furaffinity.net")).kind
        )
        assertEquals(
            LogHttpSummary.FailureKind.DECODE_ERROR,
            LogHttpSummary.classifyThrowable(IllegalStateException("Bitmap decode error")).kind
        )
    }
}
