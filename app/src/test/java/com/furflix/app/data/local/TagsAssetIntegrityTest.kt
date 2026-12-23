package com.furflix.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Verifies the compressed offline tags index asset (`tags_fur_v4.tsv.gz`) stays lossless
 * and parseable after APK size optimization.
 */
class TagsAssetIntegrityTest {

    @Test
    fun compressedTagsAsset_hasValidRowsAndExpectedEntries() {
        val candidates = listOf(
            File("src/main/assets/tags_fur_v4.gzbin"),
            File("app/src/main/assets/tags_fur_v4.gzbin")
        )
        val asset = candidates.firstOrNull { it.isFile }
        assertTrue("tags_fur_v4.gzbin asset must exist", asset != null)

        var rowCount = 0
        var sawDragon = false
        GZIPInputStream(FileInputStream(asset!!)).use { gz ->
            BufferedReader(InputStreamReader(gz, Charsets.UTF_8)).use { reader ->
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
        assertEquals("Exact lossless tag count must be preserved", 391_235, rowCount)
        assertTrue("Expected well-known tag 'dragon' to exist", sawDragon)
    }
}
