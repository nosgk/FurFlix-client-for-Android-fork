package com.furflix.app.data.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TimeZone
import java.util.zip.CRC32

class MediaMetadataWriterTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val fakeJpegCover = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
        0x00, 0x01, 0xFF.toByte(), 0xD9.toByte()
    )

    @Test
    fun `formatAuthor joins displayName and username and strips illegal chars with length cap`() {
        val formatted = MediaMetadataSanitizer.formatAuthor(
            displayName = "画师\u0000昵称\u202E\n测试",
            username = "~zyyphelze\u200B"
        )
        assertEquals("画师昵称 测试@zyyphelze", formatted)

        val longAuthor = MediaMetadataSanitizer.formatAuthor("A".repeat(150), "user")
        assertEquals(MediaMetadataSanitizer.MAX_AUTHOR_CHARS, longAuthor.codePointCount(0, longAuthor.length))
    }

    @Test
    fun `htmlToPlainDescription cleans html preserves paragraphs and caps code points`() {
        val html = "<p>Hello <b>world</b><br>Line 2\u0007\u200B</p><p>Para 2</p>"
        val clean = MediaMetadataSanitizer.htmlToPlainDescription(html)
        assertTrue(clean.contains("Hello world"))
        assertTrue(clean.contains("Line 2"))
        assertTrue(clean.contains("Para 2"))
        assertTrue('\u0007' !in clean && '\u200B' !in clean)

        val overLimit = MediaMetadataSanitizer.htmlToPlainDescription("字".repeat(2500))
        assertEquals(MediaMetadataSanitizer.MAX_DESCRIPTION_CHARS, overLimit.codePointCount(0, overLimit.length))
    }

    @Test
    fun `resolveUploadEpochSeconds prefers timestamp parses absolute date and rejects relative strings`() {
        assertEquals(1_788_188_265L, MediaMetadataSanitizer.resolveUploadEpochSeconds(1_788_188_265L, "3 months ago"))
        assertEquals(0L, MediaMetadataSanitizer.resolveUploadEpochSeconds(0L, "3 months ago"))
        val parsed = MediaMetadataSanitizer.resolveUploadEpochSeconds(0L, "August 31, 2026 22:57:45")
        assertTrue(parsed > 1_700_000_000L)
    }

    @Test
    fun `detectImageType identifies valid image headers and rejects html`() {
        assertEquals("jpg" to "image/jpeg", MediaMetadataWriter.detectImageType(fakeJpegCover))
        assertNull(MediaMetadataWriter.detectImageType("<html>404 Not Found</html>".toByteArray()))
    }

    @Test
    fun `writeMp3Id3v23 writes metadata frames and cover art while preserving audio payload`() {
        val tmp = File.createTempFile("test_song", ".mp3")
        try {
            val audioPayload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64, 1, 2, 3, 4)
            tmp.writeBytes(audioPayload)

            val meta = MediaMetadataPayload(
                title = "Night Theme",
                author = "Zyyphelze@zyyphelze",
                uploadTimestampSec = 1_788_188_265L,
                description = "Track description",
                coverBytes = fakeJpegCover,
                coverMime = "image/jpeg"
            )
            assertTrue(BinaryMediaTagger.writeMp3Id3v23(tmp, meta, utc))

            val written = tmp.readBytes()
            assertEquals("ID3", String(written, 0, 3, Charsets.US_ASCII))
            val asciiScan = String(written, Charsets.ISO_8859_1)
            assertTrue(asciiScan.contains("TIT2"))
            assertTrue(asciiScan.contains("TPE1"))
            assertTrue(asciiScan.contains("TYER"))
            assertTrue(asciiScan.contains("COMM"))
            assertTrue(asciiScan.contains("APIC"))
            assertTrue(asciiScan.contains("image/jpeg"))
            assertArrayEquals(audioPayload, written.copyOfRange(written.size - audioPayload.size, written.size))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `writeFlacMetadata writes vorbis comments and picture block preserving streaminfo and audio`() {
        val tmp = File.createTempFile("test_song", ".flac")
        try {
            val streamInfo = ByteArray(34) { it.toByte() }
            val audioFrames = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x69, 0x02, 0x11, 0x22)
            val baos = ByteArrayOutputStream()
            baos.write("fLaC".toByteArray(Charsets.US_ASCII))
            baos.write(0x80) // last block, type 0 (STREAMINFO)
            baos.write(0); baos.write(0); baos.write(34)
            baos.write(streamInfo)
            baos.write(audioFrames)
            tmp.writeBytes(baos.toByteArray())

            val meta = MediaMetadataPayload(
                title = "FLAC Track",
                author = "Artist@artist",
                uploadTimestampSec = 1_788_188_265L,
                description = "Lossless notes",
                coverBytes = fakeJpegCover,
                coverMime = "image/jpeg"
            )
            assertTrue(BinaryMediaTagger.writeFlacMetadata(tmp, meta, utc))
            val out = tmp.readBytes()
            assertEquals("fLaC", String(out, 0, 4, Charsets.US_ASCII))
            val utf8 = String(out, Charsets.UTF_8)
            assertTrue(utf8.contains("ARTIST=Artist@artist"))
            assertTrue(utf8.contains("DATE=2026-08-31"))
            assertTrue(utf8.contains("COMMENT=Lossless notes"))
            assertArrayEquals(audioFrames, out.copyOfRange(out.size - audioFrames.size, out.size))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `writeWavMetadata appends LIST INFO and ID3 chunks with valid RIFF length`() {
        val tmp = File.createTempFile("test_song", ".wav")
        try {
            val fmtData = ByteArray(16) { 0 }
            val pcmData = byteArrayOf(10, 20, 30, 40)
            val riffBodyLen = 4 + (8 + fmtData.size) + (8 + pcmData.size)
            val buf = ByteBuffer.allocate(8 + riffBodyLen).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("RIFF".toByteArray(Charsets.US_ASCII))
            buf.putInt(riffBodyLen)
            buf.put("WAVE".toByteArray(Charsets.US_ASCII))
            buf.put("fmt ".toByteArray(Charsets.US_ASCII))
            buf.putInt(fmtData.size)
            buf.put(fmtData)
            buf.put("data".toByteArray(Charsets.US_ASCII))
            buf.putInt(pcmData.size)
            buf.put(pcmData)
            tmp.writeBytes(buf.array())

            val meta = MediaMetadataPayload(
                title = "Wave Song",
                author = "Fox@fox",
                uploadTimestampSec = 1_788_188_265L,
                description = "Wave notes",
                coverBytes = fakeJpegCover
            )
            assertTrue(BinaryMediaTagger.writeWavMetadata(tmp, meta, utc))
            val out = tmp.readBytes()
            val declaredRiffLen = ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            assertEquals(out.size - 8, declaredRiffLen)
            val ascii = String(out, Charsets.ISO_8859_1)
            assertTrue(ascii.contains("LIST"))
            assertTrue(ascii.contains("INFO"))
            assertTrue(ascii.contains("IART"))
            assertTrue(ascii.contains("ID3 "))
            assertTrue(ascii.contains("APIC"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `writePngITxt inserts UTF-8 iTXt chunks before IEND`() {
        val tmp = File.createTempFile("test_img", ".png")
        try {
            val baos = ByteArrayOutputStream()
            baos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            fun pngChunk(type: String, body: ByteArray) {
                val tb = type.toByteArray(Charsets.US_ASCII)
                val crc = CRC32().apply { update(tb); update(body) }.value.toInt()
                val bb = ByteBuffer.allocate(12 + body.size).order(ByteOrder.BIG_ENDIAN)
                bb.putInt(body.size).put(tb).put(body).putInt(crc)
                baos.write(bb.array())
            }
            pngChunk("IHDR", ByteArray(13))
            pngChunk("IEND", ByteArray(0))
            tmp.writeBytes(baos.toByteArray())

            val meta = MediaMetadataPayload(
                title = "PNG Title",
                author = "画师@artist",
                uploadTimestampSec = 1_788_188_265L,
                description = "中文简介"
            )
            assertTrue(BinaryMediaTagger.writePngITxt(tmp, meta, utc))
            val out = tmp.readBytes()
            val utf8 = String(out, Charsets.UTF_8)
            assertTrue(utf8.contains("iTXt"))
            assertTrue(utf8.contains("画师@artist"))
            assertTrue(utf8.contains("中文简介"))
            assertEquals("IEND", String(out, out.size - 8, 4, Charsets.US_ASCII))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `writeGifComment appends GIF89a comment block before trailer`() {
        val tmp = File.createTempFile("test_img", ".gif")
        try {
            val rawGif = "GIF89a".toByteArray(Charsets.US_ASCII) + ByteArray(8) + byteArrayOf(0x3B)
            tmp.writeBytes(rawGif)

            val meta = MediaMetadataPayload(
                author = "GifArtist@gifartist",
                uploadTimestampSec = 1_788_188_265L,
                description = "Animated gif"
            )
            assertTrue(BinaryMediaTagger.writeGifComment(tmp, meta, utc))
            val out = tmp.readBytes()
            assertEquals(0x3B.toByte(), out.last())
            val utf8 = String(out, Charsets.UTF_8)
            assertTrue(utf8.contains("Author: GifArtist@gifartist"))
            assertTrue(utf8.contains("Description: Animated gif"))
            assertNotNull(MediaMetadataWriter.detectImageType(out))
        } finally {
            tmp.delete()
        }
    }
}
