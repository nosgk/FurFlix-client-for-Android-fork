package com.furflix.app.data.local

import org.brotli.dec.BrotliInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader

/**
 * Verifies the Brotli-11 lossless offline tags index (`tags_fur_v4.brbin`) and bundled reader font
 * (`fonts/LXGWWenKai-Medium.ttf.brbin`) stay 100% lossless and parseable after APK size optimization.
 */
class TagsAssetIntegrityTest {

    @Test
    fun compressedTagsAsset_hasValidRowsAndExpectedEntries() {
        val candidates = listOf(
            File("src/main/assets/tags_fur_v4.brbin"),
            File("app/src/main/assets/tags_fur_v4.brbin")
        )
        val asset = candidates.firstOrNull { it.isFile }
        assertTrue("tags_fur_v4.brbin asset must exist", asset != null)

        var rowCount = 0
        var sawDragon = false
        FileInputStream(asset!!).use { raw ->
            BrotliInputStream(raw).use { br ->
                BufferedReader(InputStreamReader(br, Charsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val row = line!!
                        val tabIdx = row.lastIndexOf('\t')
                        assertTrue("Row must contain tab separator: $row", tabIdx > 0 && tabIdx < row.lastIndex)
                        val name = row.substring(0, tabIdx)
                        val count = row.substring(tabIdx + 1).toLongOrNull()
                        assertTrue("Count must be valid non-negative long: $row", count != null && count >= 0L)
                        if (name == "dragon") sawDragon = true
                        rowCount++
                    }
                }
            }
        }
        assertEquals("Exact lossless tag count must be preserved", 391_235, rowCount)
        assertTrue("Expected well-known tag 'dragon' to exist", sawDragon)
    }

    @Test
    fun compressedFontAsset_decompressesToExactValidTrueTypeFont() {
        val candidates = listOf(
            File("src/main/assets/fonts/LXGWWenKai-Medium.ttf.brbin"),
            File("app/src/main/assets/fonts/LXGWWenKai-Medium.ttf.brbin")
        )
        val asset = candidates.firstOrNull { it.isFile }
        assertTrue("LXGWWenKai-Medium.ttf.brbin asset must exist", asset != null)

        val header = ByteArray(4)
        var headerRead = 0
        var totalBytes = 0L
        val buf = ByteArray(32 * 1024)
        FileInputStream(asset!!).use { raw ->
            BrotliInputStream(raw).use { br ->
                while (true) {
                    val n = br.read(buf)
                    if (n < 0) break
                    if (headerRead < 4) {
                        val copy = minOf(4 - headerRead, n)
                        System.arraycopy(buf, 0, header, headerRead, copy)
                        headerRead += copy
                    }
                    totalBytes += n
                }
            }
        }
        assertEquals("Exact lossless TTF byte length must be preserved", 13_801_408L, totalBytes)
        assertEquals(0x00, header[0].toInt() and 0xFF)
        assertEquals(0x01, header[1].toInt() and 0xFF)
        assertEquals(0x00, header[2].toInt() and 0xFF)
        assertEquals(0x00, header[3].toInt() and 0xFF)
    }
}
