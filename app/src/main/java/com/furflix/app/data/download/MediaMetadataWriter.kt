package com.furflix.app.data.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.furflix.app.data.log.AppLog
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.CRC32

/** 待写入下载媒体的标准化元数据。 */
data class MediaMetadataPayload(
    val title: String = "",
    val author: String = "",
    val uploadTimestampSec: Long = 0L,
    val dateText: String = "",
    val description: String = "",
    val coverBytes: ByteArray? = null,
    val coverMime: String = "image/jpeg"
)

/**
 * 媒体元数据清洗与字数限制（纯 Kotlin，可直接在 JVM 单测验证）：
 * - 作者固定格式：`作者昵称@用户名`（缺任一侧则优雅降级）；
 * - 拍摄日期/创作日期来自作品上传日期（优先 `span.popup_date[data-time]` 秒级时间戳）；
 * - 备注来自作品简介（HTML 转纯文本并保留自然段落）；
 * - 全部字段排除控制字符、双向覆盖/零宽字符、非字符与孤立代理项，并按 Unicode 码点安全截断。
 */
object MediaMetadataSanitizer {

    const val MAX_AUTHOR_CHARS = 120
    const val MAX_TITLE_CHARS = 200
    const val MAX_DESCRIPTION_CHARS = 2000

    private const val MIN_VALID_EPOCH_SEC = 946_684_800L   // 2000-01-01T00:00:00Z
    private const val MAX_VALID_EPOCH_SEC = 4_102_444_800L // 2100-01-01T00:00:00Z

    private val DATE_PATTERNS = listOf(
        "MMMM d, yyyy HH:mm:ss",
        "MMMM d, yyyy h:mm:ss a",
        "MMMM d, yyyy HH:mm",
        "MMMM d, yyyy h:mm a",
        "MMM d, yyyy HH:mm:ss",
        "MMM d, yyyy h:mm:ss a",
        "MMM d, yyyy HH:mm",
        "MMM d, yyyy h:mm a",
        "MMM dd, yyyy h:mm a",
        "MMMM d, yyyy",
        "MMM d, yyyy",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )

    private val MULTI_SPACE_RE = Regex("""[ \t]+""")
    private val MULTI_NEWLINE_RE = Regex("""\n{3,}""")

    fun formatAuthor(displayName: String, username: String): String {
        val cleanDisplay = sanitizeSingleLine(displayName, MAX_AUTHOR_CHARS)
        val cleanUser = sanitizeSingleLine(username.trim().trimStart('~', '!', '@'), MAX_AUTHOR_CHARS)
        val combined = when {
            cleanDisplay.isNotEmpty() && cleanUser.isNotEmpty() -> "$cleanDisplay@$cleanUser"
            cleanUser.isNotEmpty() -> "@$cleanUser"
            cleanDisplay.isNotEmpty() -> cleanDisplay
            else -> ""
        }
        return truncateCodePoints(combined, MAX_AUTHOR_CHARS)
    }

    fun htmlToPlainDescription(htmlOrText: String): String {
        if (htmlOrText.isBlank()) return ""
        val text = if (htmlOrText.contains('<') && htmlOrText.contains('>')) {
            runCatching {
                val doc = Jsoup.parse(htmlOrText)
                doc.outputSettings(Document.OutputSettings().prettyPrint(false))
                doc.select("br").after("\\n")
                doc.select("p, div, li").before("\\n")
                doc.text().replace("\\n", "\n")
            }.getOrElse { htmlOrText }
        } else {
            htmlOrText
        }
        return sanitizeMultiLine(text, MAX_DESCRIPTION_CHARS)
    }

    fun sanitizeSingleLine(raw: String, maxCodePoints: Int): String {
        if (raw.isEmpty() || maxCodePoints <= 0) return ""
        val sb = StringBuilder(raw.length.coerceAtMost(maxCodePoints * 2))
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    val cp = Character.toCodePoint(ch, raw[i + 1])
                    if (!isIllegalCodePoint(cp)) {
                        sb.append(ch).append(raw[i + 1])
                    }
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i++
                continue
            }
            val cp = ch.code
            when {
                cp == '\r'.code || cp == '\n'.code || cp == '\t'.code -> sb.append(' ')
                isIllegalCodePoint(cp) -> Unit
                else -> sb.append(ch)
            }
            i++
        }
        val normalized = MULTI_SPACE_RE.replace(sb.toString(), " ").trim()
        return truncateCodePoints(normalized, maxCodePoints)
    }

    fun sanitizeMultiLine(raw: String, maxCodePoints: Int): String {
        if (raw.isEmpty() || maxCodePoints <= 0) return ""
        val normalizedCr = raw.replace("\r\n", "\n").replace('\r', '\n')
        val sb = StringBuilder(normalizedCr.length.coerceAtMost(maxCodePoints * 2))
        var i = 0
        while (i < normalizedCr.length) {
            val ch = normalizedCr[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < normalizedCr.length && Character.isLowSurrogate(normalizedCr[i + 1])) {
                    val cp = Character.toCodePoint(ch, normalizedCr[i + 1])
                    if (!isIllegalCodePoint(cp)) {
                        sb.append(ch).append(normalizedCr[i + 1])
                    }
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i++
                continue
            }
            val cp = ch.code
            when {
                cp == '\n'.code -> sb.append('\n')
                cp == '\t'.code -> sb.append(' ')
                isIllegalCodePoint(cp) -> Unit
                else -> sb.append(ch)
            }
            i++
        }
        val cleanedLines = sb.toString()
            .lines()
            .joinToString("\n") { MULTI_SPACE_RE.replace(it, " ").trimEnd() }
            .let { MULTI_NEWLINE_RE.replace(it, "\n\n") }
            .trim()
        return truncateCodePoints(cleanedLines, maxCodePoints)
    }

    fun resolveUploadEpochSeconds(uploadTimestampSec: Long, dateText: String): Long {
        if (uploadTimestampSec in MIN_VALID_EPOCH_SEC..MAX_VALID_EPOCH_SEC) {
            return uploadTimestampSec
        }
        val trimmed = dateText.trim()
        if (trimmed.isEmpty() || trimmed.contains("ago", ignoreCase = true)) return 0L
        for (pattern in DATE_PATTERNS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(trimmed)
            }.getOrNull()
            if (parsed != null) {
                val sec = parsed.time / 1000L
                if (sec in MIN_VALID_EPOCH_SEC..MAX_VALID_EPOCH_SEC) return sec
            }
        }
        return 0L
    }

    fun formatExifDate(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(epochSec * 1000L))
    }

    fun formatExifOffset(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        val offsetMs = timeZone.getOffset(epochSec * 1000L)
        val sign = if (offsetMs >= 0) "+" else "-"
        val absMinutes = kotlin.math.abs(offsetMs) / 60_000
        val hours = absMinutes / 60
        val mins = absMinutes % 60
        return String.format(Locale.US, "%s%02d:%02d", sign, hours, mins)
    }

    fun formatIsoDateTime(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(epochSec * 1000L))
    }

    fun formatIsoDate(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(epochSec * 1000L))
    }

    fun formatYear(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("yyyy", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(epochSec * 1000L))
    }

    fun formatDdMm(epochSec: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (epochSec <= 0L) return ""
        return SimpleDateFormat("ddMM", Locale.US).apply {
            this.timeZone = timeZone
        }.format(Date(epochSec * 1000L))
    }

    private fun isIllegalCodePoint(cp: Int): Boolean =
        (cp in 0x0000..0x001F) ||
            (cp in 0x007F..0x009F) ||
            (cp in 0x200B..0x200F) ||
            (cp in 0x202A..0x202E) ||
            (cp in 0x2066..0x2069) ||
            cp == 0xFEFF ||
            cp == 0xFFFE ||
            cp == 0xFFFF ||
            (cp in 0xFDD0..0xFDEF)

    private fun truncateCodePoints(text: String, maxCodePoints: Int): String {
        if (maxCodePoints <= 0 || text.isEmpty()) return ""
        if (text.length <= maxCodePoints) return text
        var cpCount = 0
        var i = 0
        while (i < text.length && cpCount < maxCodePoints) {
            i += Character.charCount(text.codePointAt(i))
            cpCount++
        }
        return text.substring(0, i)
    }
}

/**
 * 纯 Kotlin 无损二进制元数据与封面写入器（不依赖 Android/AWT，JVM 单测全覆盖）：
 * - MP3: ID3v2.3 (UTF-16 `TIT2`/`TPE1`/`TYER`/`TDAT`/`TDRC`/`COMM` + `APIC` 封面)
 * - FLAC: `VORBIS_COMMENT` + `PICTURE` 封面
 * - WAV: RIFF `LIST INFO` + `ID3 ` 块（含 `APIC` 封面）
 * - OGG Vorbis: Vorbis Comment 头 + `METADATA_BLOCK_PICTURE` 封面
 * - PNG: `iTXt` UTF-8 块（`Title`/`Author`/`Creation Time`/`Description`）
 * - GIF: GIF89a 注释扩展（`0x21 0xFE`）
 */
object BinaryMediaTagger {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    // ── MP3 (ID3v2.3) ──────────────────────────────────────────────────────────────

    fun buildId3v23Bytes(
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): ByteArray {
        val frames = ByteArrayOutputStream()
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)

        if (meta.title.isNotEmpty()) {
            frames.write(id3TextFrame("TIT2", meta.title))
        }
        if (meta.author.isNotEmpty()) {
            frames.write(id3TextFrame("TPE1", meta.author))
        }
        if (epoch > 0L) {
            frames.write(id3TextFrame("TYER", MediaMetadataSanitizer.formatYear(epoch, timeZone)))
            frames.write(id3TextFrame("TDAT", MediaMetadataSanitizer.formatDdMm(epoch, timeZone)))
            frames.write(id3TextFrame("TDRC", MediaMetadataSanitizer.formatIsoDateTime(epoch, timeZone)))
        }
        if (meta.description.isNotEmpty()) {
            frames.write(id3CommFrame(meta.description))
        }
        val cover = meta.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            frames.write(id3ApicFrame(meta.coverMime, cover))
        }

        val frameBytes = frames.toByteArray()
        if (frameBytes.isEmpty()) return ByteArray(0)

        val out = ByteArrayOutputStream(10 + frameBytes.size)
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte()))
        out.write(0x03) // ID3v2.3
        out.write(0x00) // revision 0
        out.write(0x00) // flags
        out.write(encodeSynchsafeInt(frameBytes.size))
        out.write(frameBytes)
        return out.toByteArray()
    }

    fun writeMp3Id3v23(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val tagBytes = buildId3v23Bytes(meta, timeZone)
        if (tagBytes.isEmpty()) return false

        val audioOffset = detectId3v2Offset(file)
        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(tagBytes)
                FileInputStream(file).use { fis ->
                    if (audioOffset > 0L) skipFully(fis, audioOffset)
                    fis.copyTo(fos)
                }
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private fun detectId3v2Offset(file: File): Long {
        if (file.length() < 10L) return 0L
        val header = ByteArray(10)
        FileInputStream(file).use { fis ->
            if (fis.read(header) < 10) return 0L
        }
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
            return 0L
        }
        val flags = header[5].toInt() and 0xFF
        val tagSize = decodeSynchsafeInt(header, 6).toLong()
        val hasFooter = (flags and 0x10) != 0
        val total = 10L + tagSize + (if (hasFooter) 10L else 0L)
        return if (total in 10L..file.length()) total else 0L
    }

    private fun id3TextFrame(frameId: String, value: String): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(0x01) // UTF-16 with BOM
        payload.write(0xFF)
        payload.write(0xFE)
        payload.write(value.toByteArray(Charsets.UTF_16LE))
        return wrapId3v23Frame(frameId, payload.toByteArray())
    }

    private fun id3CommFrame(comment: String): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(0x01) // UTF-16 with BOM
        payload.write(byteArrayOf('e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte()))
        // Short content description: BOM + empty NUL terminator (UTF-16LE)
        payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00))
        // Actual text: BOM + UTF-16LE bytes
        payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
        payload.write(comment.toByteArray(Charsets.UTF_16LE))
        return wrapId3v23Frame("COMM", payload.toByteArray())
    }

    private fun id3ApicFrame(mime: String, imageBytes: ByteArray): ByteArray {
        val cleanMime = if (mime.equals("image/png", ignoreCase = true)) "image/png" else "image/jpeg"
        val payload = ByteArrayOutputStream(16 + cleanMime.length + imageBytes.size)
        payload.write(0x00) // ISO-8859-1 encoding for description
        payload.write(cleanMime.toByteArray(Charsets.ISO_8859_1))
        payload.write(0x00) // MIME NUL terminator
        payload.write(0x03) // Picture type: Cover (front)
        payload.write(0x00) // Empty description NUL terminator
        payload.write(imageBytes)
        return wrapId3v23Frame("APIC", payload.toByteArray())
    }

    private fun wrapId3v23Frame(frameId: String, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(10 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.put(frameId.toByteArray(Charsets.US_ASCII), 0, 4)
        buf.putInt(payload.size)
        buf.putShort(0)
        buf.put(payload)
        return buf.array()
    }

    private fun encodeSynchsafeInt(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun decodeSynchsafeInt(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)

    // ── FLAC (VORBIS_COMMENT + PICTURE) ───────────────────────────────────────────

    fun writeFlacMetadata(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val comments = buildVorbisCommentFields(meta, timeZone)
        val cover = meta.coverBytes
        if (comments.isEmpty() && (cover == null || cover.isEmpty())) return false

        val keptBlocks = mutableListOf<Pair<Int, ByteArray>>()
        var audioStartOffset = 0L
        var vendor = "FurFlix"

        DataInputStream(FileInputStream(file)).use { dis ->
            val magic = ByteArray(4)
            dis.readFully(magic)
            if (String(magic, Charsets.US_ASCII) != "fLaC") return false
            audioStartOffset = 4L

            var isLast = false
            while (!isLast) {
                val b0 = dis.readUnsignedByte()
                isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val len = (dis.readUnsignedByte() shl 16) or
                    (dis.readUnsignedByte() shl 8) or
                    dis.readUnsignedByte()
                val body = ByteArray(len)
                dis.readFully(body)
                audioStartOffset += 4L + len

                when (blockType) {
                    4 -> {
                        // 保留原始 vendor 字符串
                        if (body.size >= 4) {
                            val vLen = ByteBuffer.wrap(body, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
                            if (vLen in 1..(body.size - 4)) {
                                vendor = String(body, 4, vLen, Charsets.UTF_8)
                            }
                        }
                    }
                    6 -> {
                        // 有新封面则替换旧封面；无新封面则保留原有封面
                        if (cover == null || cover.isEmpty()) {
                            keptBlocks.add(blockType to body)
                        }
                    }
                    else -> keptBlocks.add(blockType to body)
                }
            }
        }

        if (comments.isNotEmpty()) {
            keptBlocks.add(4 to buildVorbisCommentPayload(vendor, comments, addFramingBit = false))
        }
        if (cover != null && cover.isNotEmpty()) {
            keptBlocks.add(6 to buildFlacPictureBlock(meta.coverMime, cover))
        }

        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write("fLaC".toByteArray(Charsets.US_ASCII))
                keptBlocks.forEachIndexed { idx, (blockType, body) ->
                    val lastFlag = if (idx == keptBlocks.lastIndex) 0x80 else 0x00
                    val len = body.size
                    fos.write(lastFlag or (blockType and 0x7F))
                    fos.write((len ushr 16) and 0xFF)
                    fos.write((len ushr 8) and 0xFF)
                    fos.write(len and 0xFF)
                    fos.write(body)
                }
                FileInputStream(file).use { fis ->
                    skipFully(fis, audioStartOffset)
                    fis.copyTo(fos)
                }
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private fun buildVorbisCommentFields(
        meta: MediaMetadataPayload,
        timeZone: TimeZone
    ): List<Pair<String, String>> = buildList {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        if (meta.title.isNotEmpty()) add("TITLE" to meta.title)
        if (meta.author.isNotEmpty()) add("ARTIST" to meta.author)
        if (epoch > 0L) add("DATE" to MediaMetadataSanitizer.formatIsoDate(epoch, timeZone))
        if (meta.description.isNotEmpty()) {
            add("COMMENT" to meta.description)
            add("DESCRIPTION" to meta.description)
        }
    }

    private fun buildVorbisCommentPayload(
        vendor: String,
        fields: List<Pair<String, String>>,
        addFramingBit: Boolean
    ): ByteArray {
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        val encoded = fields.map { (k, v) -> "$k=$v".toByteArray(Charsets.UTF_8) }
        val total = 4 + vendorBytes.size + 4 + encoded.sumOf { 4 + it.size } + (if (addFramingBit) 1 else 0)
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(vendorBytes.size)
        buf.put(vendorBytes)
        buf.putInt(encoded.size)
        for (item in encoded) {
            buf.putInt(item.size)
            buf.put(item)
        }
        if (addFramingBit) buf.put(0x01)
        return buf.array()
    }

    fun buildFlacPictureBlock(mime: String, imageBytes: ByteArray): ByteArray {
        val cleanMime = if (mime.equals("image/png", ignoreCase = true)) "image/png" else "image/jpeg"
        val mimeBytes = cleanMime.toByteArray(Charsets.US_ASCII)
        val buf = ByteBuffer.allocate(32 + mimeBytes.size + imageBytes.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(3) // Picture type: Cover (front)
        buf.putInt(mimeBytes.size)
        buf.put(mimeBytes)
        buf.putInt(0) // description length = 0
        buf.putInt(0) // width (0 = unspecified)
        buf.putInt(0) // height
        buf.putInt(0) // color depth
        buf.putInt(0) // indexed colors
        buf.putInt(imageBytes.size)
        buf.put(imageBytes)
        return buf.array()
    }

    // ── WAV (RIFF LIST/INFO + ID3 chunk) ──────────────────────────────────────────

    fun writeWavMetadata(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val id3Bytes = buildId3v23Bytes(meta, timeZone)
        val infoListBytes = buildWavInfoListChunk(meta, timeZone)
        if (id3Bytes.isEmpty() && infoListBytes.isEmpty()) return false
        if (file.length() < 12L) return false

        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            RandomAccessFile(file, "r").use { raf ->
                val riff = ByteArray(12)
                raf.readFully(riff)
                if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(riff, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) {
                    return false
                }
                FileOutputStream(tmp).use { fos ->
                    fos.write(riff) // RIFF 长度在结尾回填
                    val chunkHeader = ByteArray(8)
                    val buf = ByteArray(65_536)
                    while (raf.filePointer + 8L <= raf.length()) {
                        raf.readFully(chunkHeader)
                        val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                        val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                        val paddedSize = chunkSize + (chunkSize and 1L)
                        if (raf.filePointer + chunkSize > raf.length()) break

                        val skipChunk = if (chunkId == "ID3 " || chunkId == "id3 ") {
                            true
                        } else if (chunkId == "LIST" && chunkSize >= 4L) {
                            val listType = ByteArray(4)
                            raf.readFully(listType)
                            val isInfo = String(listType, Charsets.US_ASCII) == "INFO"
                            if (isInfo) {
                                raf.seek(raf.filePointer + paddedSize - 4L)
                                true
                            } else {
                                fos.write(chunkHeader)
                                fos.write(listType)
                                copyExact(raf, fos, paddedSize - 4L, buf)
                                false
                            }
                        } else {
                            false
                        }
                        if (skipChunk) {
                            if (chunkId != "LIST") {
                                raf.seek((raf.filePointer + paddedSize).coerceAtMost(raf.length()))
                            }
                        } else if (chunkId != "LIST") {
                            fos.write(chunkHeader)
                            copyExact(raf, fos, paddedSize, buf)
                        }
                    }
                    if (infoListBytes.isNotEmpty()) fos.write(infoListBytes)
                    if (id3Bytes.isNotEmpty()) {
                        val id3Header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                        id3Header.put("ID3 ".toByteArray(Charsets.US_ASCII))
                        id3Header.putInt(id3Bytes.size)
                        fos.write(id3Header.array())
                        fos.write(id3Bytes)
                        if ((id3Bytes.size and 1) == 1) fos.write(0)
                    }
                }
            }
            // 回填 RIFF 总长度（文件总长 - 8）
            val riffPayloadLen = (tmp.length() - 8L).coerceAtMost(0xFFFFFFFFL).toInt()
            RandomAccessFile(tmp, "rw").use { outRaf ->
                outRaf.seek(4L)
                val sizeBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(riffPayloadLen).array()
                outRaf.write(sizeBytes)
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private fun buildWavInfoListChunk(meta: MediaMetadataPayload, timeZone: TimeZone): ByteArray {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        val sub = ByteArrayOutputStream()
        fun writeSub(id: String, value: String) {
            if (value.isEmpty()) return
            val bytes = value.toByteArray(Charsets.UTF_8)
            val lenWithNul = bytes.size + 1
            sub.write(id.toByteArray(Charsets.US_ASCII), 0, 4)
            sub.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(lenWithNul).array())
            sub.write(bytes)
            sub.write(0)
            if ((lenWithNul and 1) == 1) sub.write(0)
        }
        writeSub("INAM", meta.title)
        writeSub("IART", meta.author)
        if (epoch > 0L) writeSub("ICRD", MediaMetadataSanitizer.formatIsoDate(epoch, timeZone))
        writeSub("ICMT", meta.description)
        val subBytes = sub.toByteArray()
        if (subBytes.isEmpty()) return ByteArray(0)
        val listLen = 4 + subBytes.size
        val out = ByteArrayOutputStream(8 + listLen)
        out.write("LIST".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(listLen).array())
        out.write("INFO".toByteArray(Charsets.US_ASCII))
        out.write(subBytes)
        return out.toByteArray()
    }

    // ── OGG Vorbis (Vorbis Comment + METADATA_BLOCK_PICTURE) ─────────────────────

    fun writeOggVorbisMetadata(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val fields = buildVorbisCommentFields(meta, timeZone).toMutableList()
        val cover = meta.coverBytes
        if (cover != null && cover.isNotEmpty()) {
            val picBlock = buildFlacPictureBlock(meta.coverMime, cover)
            val b64 = Base64.getEncoder().encodeToString(picBlock)
            fields.add("METADATA_BLOCK_PICTURE" to b64)
        }
        if (fields.isEmpty()) return false

        val allBytes = file.readBytes()
        val pages = parseOggPages(allBytes) ?: return false
        if (pages.size < 2) return false

        // 校验第 1 页是 Vorbis 标识头（\x01vorbis）
        val page0 = pages[0]
        if (page0.payload.size < 7 || page0.payload[0] != 0x01.toByte() ||
            String(page0.payload, 1, 6, Charsets.US_ASCII) != "vorbis"
        ) {
            return false
        }

        // 重组 header packet 2（\x03vorbis 注释头）与 packet 3（\x05vorbis setup 头）
        val headerPackets = mutableListOf<ByteArray>()
        var currentPacket = ByteArrayOutputStream()
        var firstAudioPageIdx = 1
        var idx = 1
        while (idx < pages.size && headerPackets.size < 2) {
            val p = pages[idx]
            var payloadPos = 0
            for (seg in p.segments) {
                val segLen = seg.toInt() and 0xFF
                currentPacket.write(p.payload, payloadPos, segLen)
                payloadPos += segLen
                if (segLen < 255) {
                    headerPackets.add(currentPacket.toByteArray())
                    currentPacket = ByteArrayOutputStream()
                }
            }
            idx++
            firstAudioPageIdx = idx
        }
        if (headerPackets.size < 2) return false
        val oldCommentPacket = headerPackets[0]
        val setupPacket = headerPackets[1]
        if (oldCommentPacket.size < 7 || oldCommentPacket[0] != 0x03.toByte() ||
            String(oldCommentPacket, 1, 6, Charsets.US_ASCII) != "vorbis"
        ) {
            return false
        }

        var vendor = "FurFlix"
        if (oldCommentPacket.size >= 11) {
            val vLen = ByteBuffer.wrap(oldCommentPacket, 7, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (vLen in 1..(oldCommentPacket.size - 11)) {
                vendor = String(oldCommentPacket, 11, vLen, Charsets.UTF_8)
            }
        }
        val newCommentBody = buildVorbisCommentPayload(vendor, fields, addFramingBit = true)
        val newCommentPacket = ByteArray(7 + newCommentBody.size)
        newCommentPacket[0] = 0x03
        "vorbis".toByteArray(Charsets.US_ASCII).copyInto(newCommentPacket, 1)
        newCommentBody.copyInto(newCommentPacket, 7)

        val serial = page0.serial
        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileOutputStream(tmp).use { fos ->
                // 第 1 页原样写出
                fos.write(encodeOggPage(page0.copy(sequence = 0)))
                var seq = 1
                // 写出新的 comment + setup 头页（granule = 0）
                for (pkt in listOf(newCommentPacket, setupPacket)) {
                    val pktPages = packetToOggPages(pkt, serial, seq)
                    for (pp in pktPages) {
                        fos.write(encodeOggPage(pp))
                        seq++
                    }
                }
                // 其余音频数据页顺序递增 page sequence 并重算 CRC
                for (i in firstAudioPageIdx until pages.size) {
                    fos.write(encodeOggPage(pages[i].copy(sequence = seq)))
                    seq++
                }
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private data class OggPage(
        val version: Byte,
        val headerType: Byte,
        val granule: Long,
        val serial: Int,
        val sequence: Int,
        val segments: ByteArray,
        val payload: ByteArray
    )

    private fun parseOggPages(data: ByteArray): List<OggPage>? {
        val result = mutableListOf<OggPage>()
        var pos = 0
        while (pos + 27 <= data.size) {
            if (data[pos] != 'O'.code.toByte() || data[pos + 1] != 'g'.code.toByte() ||
                data[pos + 2] != 'g'.code.toByte() || data[pos + 3] != 'S'.code.toByte()
            ) {
                return null
            }
            val version = data[pos + 4]
            val headerType = data[pos + 5]
            val bb = ByteBuffer.wrap(data, pos + 6, 16).order(ByteOrder.LITTLE_ENDIAN)
            val granule = bb.long
            val serial = bb.int
            val sequence = bb.int
            val segCount = data[pos + 26].toInt() and 0xFF
            if (pos + 27 + segCount > data.size) return null
            val segments = data.copyOfRange(pos + 27, pos + 27 + segCount)
            val payloadSize = segments.sumOf { it.toInt() and 0xFF }
            val payloadStart = pos + 27 + segCount
            if (payloadStart + payloadSize > data.size) return null
            val payload = data.copyOfRange(payloadStart, payloadStart + payloadSize)
            result.add(OggPage(version, headerType, granule, serial, sequence, segments, payload))
            pos = payloadStart + payloadSize
        }
        return if (pos == data.size) result else null
    }

    private fun packetToOggPages(packet: ByteArray, serial: Int, startSeq: Int): List<OggPage> {
        // 每页最多 255 个 lace（每段最大 255 字节），长封面自动跨多页（continuation flag = 0x01）
        val allLaces = mutableListOf<Byte>()
        var remaining = packet.size
        while (remaining >= 255) {
            allLaces.add(255.toByte())
            remaining -= 255
        }
        allLaces.add(remaining.toByte())

        val pages = mutableListOf<OggPage>()
        var laceIdx = 0
        var byteIdx = 0
        var seq = startSeq
        while (laceIdx < allLaces.size) {
            val count = minOf(255, allLaces.size - laceIdx)
            val segs = ByteArray(count) { allLaces[laceIdx + it] }
            val chunkLen = segs.sumOf { it.toInt() and 0xFF }
            val payload = packet.copyOfRange(byteIdx, byteIdx + chunkLen)
            val isCont = laceIdx > 0
            pages.add(
                OggPage(
                    version = 0,
                    headerType = if (isCont) 0x01 else 0x00,
                    granule = 0L,
                    serial = serial,
                    sequence = seq,
                    segments = segs,
                    payload = payload
                )
            )
            laceIdx += count
            byteIdx += chunkLen
            seq++
        }
        return pages
    }

    private fun encodeOggPage(page: OggPage): ByteArray {
        val total = 27 + page.segments.size + page.payload.size
        val out = ByteArray(total)
        out[0] = 'O'.code.toByte()
        out[1] = 'g'.code.toByte()
        out[2] = 'g'.code.toByte()
        out[3] = 'S'.code.toByte()
        out[4] = page.version
        out[5] = page.headerType
        val bb = ByteBuffer.wrap(out, 6, 20).order(ByteOrder.LITTLE_ENDIAN)
        bb.putLong(page.granule)
        bb.putInt(page.serial)
        bb.putInt(page.sequence)
        bb.putInt(0) // CRC placeholder
        out[26] = page.segments.size.toByte()
        page.segments.copyInto(out, 27)
        page.payload.copyInto(out, 27 + page.segments.size)

        val crc = oggCrc32(out)
        ByteBuffer.wrap(out, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
        return out
    }

    private val OGG_CRC_TABLE: IntArray by lazy {
        IntArray(256) { i ->
            var r = i shl 24
            repeat(8) {
                r = if ((r and 0x80000000.toInt()) != 0) (r shl 1) xor 0x04C11DB7 else (r shl 1)
            }
            r
        }
    }

    private fun oggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor OGG_CRC_TABLE[idx]
        }
        return crc
    }

    // ── PNG (iTXt UTF-8 chunks) ───────────────────────────────────────────────────

    fun writePngITxt(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        val entries = buildList {
            if (meta.title.isNotEmpty()) add("Title" to meta.title)
            if (meta.author.isNotEmpty()) add("Author" to meta.author)
            if (epoch > 0L) add("Creation Time" to MediaMetadataSanitizer.formatIsoDateTime(epoch, timeZone))
            if (meta.description.isNotEmpty()) add("Description" to meta.description)
        }
        if (entries.isEmpty()) return false
        val managedKeys = entries.map { it.first }.toSet()

        val data = file.readBytes()
        if (data.size < 8 || !data.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)) return false

        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(PNG_SIGNATURE)
                var pos = 8
                var inserted = false
                while (pos + 12 <= data.size) {
                    val len = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int
                    if (len < 0 || pos + 12 + len > data.size) return false
                    val type = String(data, pos + 4, 4, Charsets.US_ASCII)
                    val chunkEnd = pos + 12 + len
                    if (type == "IEND" && !inserted) {
                        for ((k, v) in entries) {
                            fos.write(buildPngITxtChunk(k, v))
                        }
                        inserted = true
                    }
                    val skipExisting = type == "iTXt" && run {
                        val nulIdx = (pos + 8 until pos + 8 + len).firstOrNull { data[it] == 0.toByte() }
                        nulIdx != null && String(data, pos + 8, nulIdx - (pos + 8), Charsets.ISO_8859_1) in managedKeys
                    }
                    if (!skipExisting) {
                        fos.write(data, pos, 12 + len)
                    }
                    pos = chunkEnd
                }
                if (!inserted) return false
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    private fun buildPngITxtChunk(keyword: String, text: String): ByteArray {
        val kwBytes = keyword.toByteArray(Charsets.ISO_8859_1)
        val txtBytes = text.toByteArray(Charsets.UTF_8)
        val payload = ByteArrayOutputStream(kwBytes.size + 5 + txtBytes.size)
        payload.write(kwBytes)
        payload.write(0) // NUL separator
        payload.write(0) // compression flag: uncompressed
        payload.write(0) // compression method
        payload.write(0) // empty language tag NUL
        payload.write(0) // empty translated keyword NUL
        payload.write(txtBytes)
        val body = payload.toByteArray()

        val typeBytes = "iTXt".toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(body)
        }.value.toInt()

        val out = ByteBuffer.allocate(12 + body.size).order(ByteOrder.BIG_ENDIAN)
        out.putInt(body.size)
        out.put(typeBytes)
        out.put(body)
        out.putInt(crc)
        return out.array()
    }

    // ── GIF (GIF89a Comment Extension) ────────────────────────────────────────────

    fun writeGifComment(
        file: File,
        meta: MediaMetadataPayload,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        val lines = buildList {
            if (meta.author.isNotEmpty()) add("Author: ${meta.author}")
            if (epoch > 0L) add("Date: ${MediaMetadataSanitizer.formatIsoDateTime(epoch, timeZone)}")
            if (meta.description.isNotEmpty()) add("Description: ${meta.description}")
        }
        if (lines.isEmpty()) return false
        val commentBytes = lines.joinToString("\n").toByteArray(Charsets.UTF_8)

        val data = file.readBytes()
        if (data.size < 14) return false
        val sig = String(data, 0, 6, Charsets.US_ASCII)
        if (sig != "GIF87a" && sig != "GIF89a") return false
        val trailerIdx = (data.lastIndex downTo 6).firstOrNull { data[it] == 0x3B.toByte() } ?: return false

        val tmp = File(file.parentFile, "${file.name}.tagtmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write("GIF89a".toByteArray(Charsets.US_ASCII))
                fos.write(data, 6, trailerIdx - 6)
                fos.write(0x21) // Extension Introducer
                fos.write(0xFE) // Comment Label
                var offset = 0
                while (offset < commentBytes.size) {
                    val subLen = minOf(255, commentBytes.size - offset)
                    fos.write(subLen)
                    fos.write(commentBytes, offset, subLen)
                    offset += subLen
                }
                fos.write(0x00) // Block Terminator
                fos.write(0x3B) // Trailer
            }
            return replaceFile(tmp, file)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────────

    private fun skipFully(fis: FileInputStream, bytes: Long) {
        var rem = bytes
        while (rem > 0L) {
            val skipped = fis.skip(rem)
            if (skipped <= 0L) {
                if (fis.read() < 0) break
                rem--
            } else {
                rem -= skipped
            }
        }
    }

    private fun copyExact(raf: RandomAccessFile, fos: FileOutputStream, count: Long, buf: ByteArray) {
        var rem = count
        while (rem > 0L) {
            val toRead = minOf(buf.size.toLong(), rem).toInt()
            val n = raf.read(buf, 0, toRead)
            if (n <= 0) break
            fos.write(buf, 0, n)
            rem -= n
        }
    }

    private fun replaceFile(tmp: File, dest: File): Boolean {
        if (tmp.renameTo(dest)) return true
        // 部分文件系统 renameTo 不可覆盖已有目标，退回拷贝覆盖
        FileInputStream(tmp).use { fis ->
            FileOutputStream(dest).use { fos -> fis.copyTo(fos) }
        }
        tmp.delete()
        return true
    }
}

/**
 * 媒体元数据写入总入口（运行于下载落盘前的临时文件上，写完后再持久化至 MediaStore）。
 * 任何单步异常均被捕获记录日志，绝不损坏或阻断主文件下载。
 */
object MediaMetadataWriter {

    private const val MAX_AUDIO_COVER_DIM = 1200

    /** 校验图像魔数并返回扩展名与 MIME（非有效图片返回 null，防把 404/HTML 误当封面）。 */
    fun detectImageType(bytes: ByteArray): Pair<String, String>? {
        if (bytes.size < 12) return null
        return when {
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() ->
                "jpg" to "image/jpeg"
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() ->
                "png" to "image/png"
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() ->
                "gif" to "image/gif"
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() ->
                "webp" to "image/webp"
            else -> null
        }
    }

    /**
     * 将缩略图转换为音频封面通用格式（JPEG/PNG，尺寸封顶 1200px）。
     * 绝大多数播放器仅识别 ID3 APIC / FLAC PICTURE 中的 JPEG 与 PNG。
     */
    fun normalizeCoverArtForAudio(rawBytes: ByteArray): Pair<ByteArray, String>? {
        val detected = detectImageType(rawBytes) ?: return null
        val (_, mime) = detected
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        val w = opts.outWidth
        val h = opts.outHeight
        if ((mime == "image/jpeg" || mime == "image/png") &&
            w in 1..MAX_AUDIO_COVER_DIM && h in 1..MAX_AUDIO_COVER_DIM
        ) {
            return rawBytes to mime
        }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        return try {
            val scaled = if (bmp.width > MAX_AUDIO_COVER_DIM || bmp.height > MAX_AUDIO_COVER_DIM) {
                val ratio = minOf(
                    MAX_AUDIO_COVER_DIM.toFloat() / bmp.width,
                    MAX_AUDIO_COVER_DIM.toFloat() / bmp.height
                )
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * ratio).toInt().coerceAtLeast(1),
                    (bmp.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            if (scaled !== bmp) scaled.recycle()
            baos.toByteArray() to "image/jpeg"
        } finally {
            bmp.recycle()
        }
    }

    fun writeToFile(
        file: File,
        ext: String,
        meta: MediaMetadataPayload,
        writeTextMetadata: Boolean,
        embedAudioCover: Boolean
    ) {
        val cleanExt = ext.lowercase(Locale.ROOT)
        val audioPayload = MediaMetadataPayload(
            title = if (writeTextMetadata) meta.title else "",
            author = if (writeTextMetadata) meta.author else "",
            uploadTimestampSec = if (writeTextMetadata) meta.uploadTimestampSec else 0L,
            dateText = if (writeTextMetadata) meta.dateText else "",
            description = if (writeTextMetadata) meta.description else "",
            coverBytes = if (embedAudioCover) meta.coverBytes else null,
            coverMime = meta.coverMime
        )
        runCatching {
            when (cleanExt) {
                "jpg", "jpeg", "webp" -> {
                    if (writeTextMetadata) writeExifAttributes(file, meta)
                }
                "png" -> {
                    if (writeTextMetadata) {
                        runCatching { writeExifAttributes(file, meta) }
                        BinaryMediaTagger.writePngITxt(file, meta)
                    }
                }
                "gif" -> {
                    if (writeTextMetadata) BinaryMediaTagger.writeGifComment(file, meta)
                }
                "mp3" -> BinaryMediaTagger.writeMp3Id3v23(file, audioPayload)
                "flac" -> BinaryMediaTagger.writeFlacMetadata(file, audioPayload)
                "wav" -> BinaryMediaTagger.writeWavMetadata(file, audioPayload)
                "ogg" -> BinaryMediaTagger.writeOggVorbisMetadata(file, audioPayload)
                "pdf" -> {
                    if (writeTextMetadata) writePdfMetadata(file, meta)
                }
            }
        }.onFailure { e ->
            AppLog.warning("DownloadMeta", "Metadata write skipped for .$cleanExt: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun writeExifAttributes(file: File, meta: MediaMetadataPayload) {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        val exifDate = MediaMetadataSanitizer.formatExifDate(epoch)
        val exifOffset = MediaMetadataSanitizer.formatExifOffset(epoch)
        if (meta.author.isEmpty() && exifDate.isEmpty() && meta.description.isEmpty()) return

        val exif = ExifInterface(file)
        if (meta.author.isNotEmpty()) {
            exif.setAttribute(ExifInterface.TAG_ARTIST, meta.author)
        }
        if (exifDate.isNotEmpty()) {
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME, exifDate)
            if (exifOffset.isNotEmpty()) {
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, exifOffset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, exifOffset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, exifOffset)
            }
        }
        if (meta.description.isNotEmpty()) {
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, meta.description)
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, meta.description)
        }
        exif.saveAttributes()
    }

    private fun writePdfMetadata(file: File, meta: MediaMetadataPayload) {
        val epoch = MediaMetadataSanitizer.resolveUploadEpochSeconds(meta.uploadTimestampSec, meta.dateText)
        if (meta.author.isEmpty() && meta.title.isEmpty() && meta.description.isEmpty() && epoch <= 0L) return
        val tmp = File(file.parentFile, "${file.name}.pdftmp")
        try {
            PDDocument.load(file).use { doc ->
                if (doc.isEncrypted) return
                val info = doc.documentInformation
                if (meta.title.isNotEmpty()) info.title = meta.title
                if (meta.author.isNotEmpty()) info.author = meta.author
                if (meta.description.isNotEmpty()) info.subject = meta.description
                if (epoch > 0L) {
                    val cal = Calendar.getInstance().apply { timeInMillis = epoch * 1000L }
                    info.creationDate = cal
                }
                doc.save(tmp)
            }
            if (tmp.exists() && tmp.length() > 0L) {
                if (!tmp.renameTo(file)) {
                    FileInputStream(tmp).use { fis ->
                        FileOutputStream(file).use { fos -> fis.copyTo(fos) }
                    }
                    tmp.delete()
                }
            }
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }
}
