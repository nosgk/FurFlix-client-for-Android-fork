package com.furflix.app.data.log

import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure-JVM log file naming, formatting, parsing, sorting, and chunked tail/page reader.
 *
 * File naming contract:
 *  - Each launch creates a dedicated `.log` file named after the local start minute:
 *    `yyyyMMddHHmm.log` (e.g. `202611281643.log`).
 *  - Same-minute restart collision handling: appends `_2`, `_3`, ... (`202611281643_2.log`)
 *    instead of silently overwriting or mixing launches into one file.
 */
object LogFileStore {

    private val FILE_MINUTE_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US)

    private val LINE_TIMESTAMP_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val LOG_FILE_NAME_REGEX = Regex("""^(\d{12})(?:_(\d+))?\.log$""")
    private val LOG_LINE_REGEX = Regex(
        """^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) \| ([A-Z]+) \| ([^|]*) \| (.*)$"""
    )

    data class LogFileMeta(
        val file: File,
        val name: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val isActive: Boolean
    )

    data class ParsedLine(
        val id: Long,
        val timestampText: String,
        val timeMillis: Long,
        val level: AppLog.Level,
        val tag: String,
        val message: String
    )

    data class LogPageResult(
        val entries: List<ParsedLine>,
        val nextBeforeOffset: Long,
        val hasMoreOlder: Boolean,
        val totalFileBytes: Long
    )

    /**
     * Resolves a unique session log [File] inside [dir] for [now].
     * Uses `yyyyMMddHHmm.log` first, then `yyyyMMddHHmm_2.log`, `_3.log`, ... on collision.
     */
    fun allocateSessionFile(
        dir: File,
        now: LocalDateTime = LocalDateTime.now()
    ): File {
        if (!dir.exists()) dir.mkdirs()
        val stem = now.format(FILE_MINUTE_FMT)
        val first = File(dir, "$stem.log")
        if (!first.exists()) return first
        var suffix = 2
        while (true) {
            val candidate = File(dir, "${stem}_$suffix.log")
            if (!candidate.exists()) return candidate
            suffix++
        }
    }

    /** Formats one entry as a single physical line (embedded newlines escaped). */
    fun formatLine(timeMillis: Long, level: AppLog.Level, tag: String, message: String): String {
        val ts = Instant.ofEpochMilli(timeMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()
            .format(LINE_TIMESTAMP_FMT)
        val safeTag = tag.replace("|", "/").replace("\r", "").replace("\n", " ").trim()
        val safeMsg = message.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")
        return "$ts | ${level.name} | $safeTag | $safeMsg"
    }

    /** Parses one formatted log line back into structured UI fields. */
    fun parseLine(rawLine: String, lineId: Long): ParsedLine? {
        val line = rawLine.trimEnd('\r', '\n')
        if (line.isBlank()) return null
        val match = LOG_LINE_REGEX.matchEntire(line)
        if (match != null) {
            val tsText = match.groupValues[1]
            val levelName = match.groupValues[2]
            val tag = match.groupValues[3].trim()
            val msg = match.groupValues[4].replace("\\n", "\n")
            val parsedLevel = runCatching { AppLog.Level.valueOf(levelName) }
                .getOrDefault(AppLog.Level.INFO)
            val millis = runCatching {
                LocalDateTime.parse(tsText, LINE_TIMESTAMP_FMT)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }.getOrDefault(0L)
            return ParsedLine(
                id = lineId,
                timestampText = tsText,
                timeMillis = millis,
                level = parsedLevel,
                tag = tag,
                message = msg
            )
        }
        return ParsedLine(
            id = lineId,
            timestampText = "",
            timeMillis = 0L,
            level = AppLog.Level.INFO,
            tag = "Raw",
            message = line
        )
    }

    /**
     * Lists `.log` files in [dir] sorted newest-first by launch timestamp + restart index.
     */
    fun listLogFiles(dir: File, activeFileName: String? = null): List<LogFileMeta> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".log", ignoreCase = true) }
            ?: return emptyList()
        return files
            .map { f ->
                LogFileMeta(
                    file = f,
                    name = f.name,
                    sizeBytes = f.length(),
                    lastModifiedMs = f.lastModified(),
                    isActive = activeFileName != null && f.name == activeFileName
                )
            }
            .sortedWith(
                compareByDescending<LogFileMeta> { sortMinuteKey(it.name) }
                    .thenByDescending { sortLaunchIndex(it.name) }
                    .thenByDescending { it.lastModifiedMs }
                    .thenByDescending { it.name }
            )
    }

    internal fun sortMinuteKey(fileName: String): Long {
        val m = LOG_FILE_NAME_REGEX.matchEntire(fileName) ?: return -1L
        return m.groupValues[1].toLongOrNull() ?: -1L
    }

    internal fun sortLaunchIndex(fileName: String): Int {
        val m = LOG_FILE_NAME_REGEX.matchEntire(fileName) ?: return 0
        val suffix = m.groupValues[2]
        return if (suffix.isEmpty()) 1 else (suffix.toIntOrNull() ?: 1)
    }

    /**
     * Reads a page of log entries backwards from [beforeOffset] (defaults to EOF),
     * filtering by [levelFilter] (null = all levels) without loading huge files into RAM.
     *
     * Returned [LogPageResult.entries] are ordered chronologically (oldest -> newest within the page).
     */
    fun readTailPage(
        file: File,
        beforeOffset: Long? = null,
        maxEntries: Int = 250,
        levelFilter: AppLog.Level? = null,
        chunkBytes: Int = 64 * 1024,
        maxScanBytes: Long = 8L * 1024 * 1024
    ): LogPageResult {
        if (!file.exists() || !file.isFile) {
            return LogPageResult(emptyList(), 0L, hasMoreOlder = false, totalFileBytes = 0L)
        }
        val totalBytes = file.length()
        if (totalBytes == 0L) {
            return LogPageResult(emptyList(), 0L, hasMoreOlder = false, totalFileBytes = 0L)
        }

        val effectiveEnd = (beforeOffset ?: totalBytes).coerceIn(0L, totalBytes)
        if (effectiveEnd == 0L) {
            return LogPageResult(emptyList(), 0L, hasMoreOlder = false, totalFileBytes = totalBytes)
        }

        val collectedDesc = ArrayList<ParsedLine>(maxEntries.coerceAtMost(512))
        var cursor = effectiveEnd
        var scannedBytes = 0L
        var resultBoundary = cursor

        RandomAccessFile(file, "r").use { raf ->
            var trailingCarryBytes = ByteArray(0)
            while (cursor > 0L && collectedDesc.size < maxEntries && scannedBytes < maxScanBytes) {
                val readStart = (cursor - chunkBytes).coerceAtLeast(0L)
                val readLen = (cursor - readStart).toInt()
                val buf = ByteArray(readLen)
                raf.seek(readStart)
                raf.readFully(buf)
                scannedBytes += readLen

                // Combine current chunk with incomplete first-line prefix carried from the right chunk
                val combined = if (trailingCarryBytes.isEmpty()) {
                    buf
                } else {
                    ByteArray(buf.size + trailingCarryBytes.size).also { merged ->
                        System.arraycopy(buf, 0, merged, 0, buf.size)
                        System.arraycopy(trailingCarryBytes, 0, merged, buf.size, trailingCarryBytes.size)
                    }
                }

                // Scan backwards for '\n' line boundaries within `combined`.
                // Everything before the first '\n' (when readStart > 0) is carried to the previous chunk.
                var lineEnd = combined.size
                var idx = combined.size - 1
                var stoppedEarly = false

                while (idx >= 0) {
                    if (combined[idx] == '\n'.code.toByte()) {
                        val lineStart = idx + 1
                        val lineOffsetInFile = readStart + lineStart
                        if (lineStart < lineEnd) {
                            val raw = String(combined, lineStart, lineEnd - lineStart, Charsets.UTF_8)
                            val parsed = parseLine(raw, lineOffsetInFile)
                            if (parsed != null && (levelFilter == null || parsed.level == levelFilter)) {
                                collectedDesc.add(parsed)
                                resultBoundary = lineOffsetInFile
                                if (collectedDesc.size >= maxEntries) {
                                    stoppedEarly = true
                                    break
                                }
                            } else if (parsed != null) {
                                resultBoundary = lineOffsetInFile
                            }
                        }
                        lineEnd = idx
                    }
                    idx--
                }

                if (stoppedEarly) {
                    cursor = resultBoundary
                    trailingCarryBytes = ByteArray(0)
                    break
                }

                if (readStart == 0L) {
                    if (lineEnd > 0) {
                        val raw = String(combined, 0, lineEnd, Charsets.UTF_8)
                        val parsed = parseLine(raw, 0L)
                        if (parsed != null && (levelFilter == null || parsed.level == levelFilter)) {
                            collectedDesc.add(parsed)
                        }
                    }
                    resultBoundary = 0L
                    cursor = 0L
                    trailingCarryBytes = ByteArray(0)
                } else {
                    trailingCarryBytes = combined.copyOfRange(0, lineEnd)
                    cursor = readStart
                    resultBoundary = readStart
                }
            }
        }

        val finalBoundary = if (collectedDesc.isEmpty() && scannedBytes >= maxScanBytes) {
            resultBoundary
        } else {
            resultBoundary
        }

        return LogPageResult(
            entries = collectedDesc.asReversed(),
            nextBeforeOffset = finalBoundary,
            hasMoreOlder = finalBoundary > 0L,
            totalFileBytes = totalBytes
        )
    }

    /**
     * Reads up to [maxBytes] from the tail of [file] for safe clipboard copy without OOM/Binder overflow.
     */
    fun readTailText(file: File, maxBytes: Int = 256 * 1024): Pair<String, Boolean> {
        if (!file.exists() || !file.isFile) return "" to false
        val len = file.length()
        if (len == 0L) return "" to false
        val truncated = len > maxBytes
        val start = (len - maxBytes).coerceAtLeast(0L)
        val size = (len - start).toInt()
        val buf = ByteArray(size)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            raf.readFully(buf)
        }
        var text = String(buf, Charsets.UTF_8)
        if (truncated) {
            // Align to first complete newline to avoid partial UTF-8/line header at cut point
            val nl = text.indexOf('\n')
            if (nl >= 0 && nl + 1 < text.length) {
                text = text.substring(nl + 1)
            }
        }
        return text to truncated
    }
}
