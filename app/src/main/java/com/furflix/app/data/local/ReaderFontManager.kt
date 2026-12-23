package com.furflix.app.data.local

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.font.FontFamily
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.repository.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Available typeface entry inside the Document Reader.
 * Supports built-in bundled `LXGWWenKai-Medium.ttf`, system families, and user-imported `.ttf`/`.otf` files.
 */
data class ReaderFontItem(
    val id: String,
    val displayName: String,
    val isCustom: Boolean = false,
    val fileName: String? = null
)

/** Persisted reader-wide typography, layout, translation display, line-guide, and speed-reading preferences. */
data class ReaderPreferences(
    val themeName: String = "FOCUS",
    val layoutModeName: String = "PAGED",
    val fontId: String = ReaderFontManager.FONT_LXGW_WENKAI,
    val fontSizeSp: Float = 18f,
    val lineHeightMult: Float = 1.65f,
    val horizontalMarginDp: Float = 22f,
    val boldText: Boolean = false,
    val justifyText: Boolean = false,
    val translationViewMode: String = "BILINGUAL",
    val fastReadWpm: Int = 320,
    val fastReadStyle: String = "RSVP",
    val fastReadHighlightColorArgb: Long = DEFAULT_HIGHLIGHT_COLOR_ARGB,
    val fastReadBlurSurrounding: Boolean = true,
    val lineGuideWindowLines: Int = 1,
    val lineGuideStepMs: Int = 1800,
    val assistDoublePage: Boolean = false
) {
    companion object {
        const val DEFAULT_HIGHLIGHT_COLOR_ARGB: Long = 0xFF0A84FFL
    }
}

/**
 * Manages bundled (`assets/fonts/LXGWWenKai-Medium.ttf`), system, and user-imported custom
 * `.ttf`/`.otf` fonts plus persistent DataStore preferences for the Apple Books-style Document Reader.
 */
object ReaderFontManager {

    const val FONT_LXGW_WENKAI = "builtin_lxgw_wenkai"
    const val FONT_SERIF = "builtin_serif"
    const val FONT_SANS = "builtin_sans"
    const val FONT_MONO = "builtin_mono"
    const val CUSTOM_PREFIX = "custom:"

    private const val BUNDLED_LXGW_BROTLI_ASSET = "fonts/LXGWWenKai-Medium.ttf.brbin"
    private const val BUNDLED_LXGW_EXTRACTED_NAME = ".bundled_lxgw_wenkai_v1.ttf"
    private const val BUNDLED_LXGW_EXPECTED_BYTES = 13_801_408L
    private const val CUSTOM_FONTS_DIR = "reader_fonts"
    private const val MAX_FONT_BYTES = 45L * 1024L * 1024L

    private val KEY_THEME = stringPreferencesKey("doc_reader_theme_v2")
    private val KEY_LAYOUT = stringPreferencesKey("doc_reader_layout_v2")
    private val KEY_FONT_ID = stringPreferencesKey("doc_reader_font_id_v2")
    private val KEY_FONT_SIZE = floatPreferencesKey("doc_reader_font_size_v2")
    private val KEY_LINE_HEIGHT = floatPreferencesKey("doc_reader_line_height_v2")
    private val KEY_MARGIN_DP = floatPreferencesKey("doc_reader_margin_dp_v2")
    private val KEY_BOLD = booleanPreferencesKey("doc_reader_bold_v2")
    private val KEY_JUSTIFY = booleanPreferencesKey("doc_reader_justify_v2")
    private val KEY_TRANS_MODE = stringPreferencesKey("doc_reader_trans_mode_v2")
    private val KEY_FAST_WPM = intPreferencesKey("doc_reader_fast_wpm_v2")
    private val KEY_FAST_STYLE = stringPreferencesKey("doc_reader_fast_style_v2")
    private val KEY_FAST_HIGHLIGHT_COLOR = longPreferencesKey("doc_reader_fast_highlight_argb_v2")
    private val KEY_FAST_BLUR_SURROUNDING = booleanPreferencesKey("doc_reader_fast_blur_v2")
    private val KEY_LINE_GUIDE_WINDOW = intPreferencesKey("doc_reader_line_guide_window_v2")
    private val KEY_LINE_GUIDE_STEP_MS = intPreferencesKey("doc_reader_line_guide_step_ms_v2")
    private val KEY_ASSIST_DOUBLE_PAGE = booleanPreferencesKey("doc_reader_assist_double_page_v1")

    private val familyCache = ConcurrentHashMap<String, FontFamily>()
    private val bundledFontLock = Any()

    fun preferencesFlow(context: Context): Flow<ReaderPreferences> =
        context.applicationContext.dataStore.data.map { p ->
            ReaderPreferences(
                themeName = p[KEY_THEME] ?: "FOCUS",
                layoutModeName = p[KEY_LAYOUT] ?: "PAGED",
                fontId = p[KEY_FONT_ID] ?: FONT_LXGW_WENKAI,
                fontSizeSp = (p[KEY_FONT_SIZE] ?: 18f).coerceIn(13f, 30f),
                lineHeightMult = (p[KEY_LINE_HEIGHT] ?: 1.65f).coerceIn(1.25f, 2.2f),
                horizontalMarginDp = (p[KEY_MARGIN_DP] ?: 22f).coerceIn(12f, 44f),
                boldText = p[KEY_BOLD] ?: false,
                justifyText = p[KEY_JUSTIFY] ?: false,
                translationViewMode = p[KEY_TRANS_MODE] ?: "BILINGUAL",
                fastReadWpm = (p[KEY_FAST_WPM] ?: 320).coerceIn(120, 800),
                fastReadStyle = p[KEY_FAST_STYLE] ?: "RSVP",
                fastReadHighlightColorArgb = p[KEY_FAST_HIGHLIGHT_COLOR]
                    ?: ReaderPreferences.DEFAULT_HIGHLIGHT_COLOR_ARGB,
                fastReadBlurSurrounding = p[KEY_FAST_BLUR_SURROUNDING] ?: true,
                lineGuideWindowLines = (p[KEY_LINE_GUIDE_WINDOW] ?: 1).coerceIn(1, 3),
                lineGuideStepMs = (p[KEY_LINE_GUIDE_STEP_MS] ?: 1800).coerceIn(700, 4500),
                assistDoublePage = p[KEY_ASSIST_DOUBLE_PAGE] ?: false
            )
        }.distinctUntilChanged()

    suspend fun savePreferences(context: Context, prefs: ReaderPreferences) {
        context.applicationContext.dataStore.edit { p ->
            p[KEY_THEME] = prefs.themeName
            p[KEY_LAYOUT] = prefs.layoutModeName
            p[KEY_FONT_ID] = prefs.fontId
            p[KEY_FONT_SIZE] = prefs.fontSizeSp.coerceIn(13f, 30f)
            p[KEY_LINE_HEIGHT] = prefs.lineHeightMult.coerceIn(1.25f, 2.2f)
            p[KEY_MARGIN_DP] = prefs.horizontalMarginDp.coerceIn(12f, 44f)
            p[KEY_BOLD] = prefs.boldText
            p[KEY_JUSTIFY] = prefs.justifyText
            p[KEY_TRANS_MODE] = prefs.translationViewMode
            p[KEY_FAST_WPM] = prefs.fastReadWpm.coerceIn(120, 800)
            p[KEY_FAST_STYLE] = prefs.fastReadStyle
            p[KEY_FAST_HIGHLIGHT_COLOR] = prefs.fastReadHighlightColorArgb
            p[KEY_FAST_BLUR_SURROUNDING] = prefs.fastReadBlurSurrounding
            p[KEY_LINE_GUIDE_WINDOW] = prefs.lineGuideWindowLines.coerceIn(1, 3)
            p[KEY_LINE_GUIDE_STEP_MS] = prefs.lineGuideStepMs.coerceIn(700, 4500)
            p[KEY_ASSIST_DOUBLE_PAGE] = prefs.assistDoublePage
        }
    }

    private fun customFontsDir(context: Context): File =
        File(context.applicationContext.filesDir, CUSTOM_FONTS_DIR).apply { mkdirs() }

    /** Lists all user-imported custom fonts stored in app-private storage (excludes hidden bundled extraction). */
    fun listCustomFonts(context: Context): List<ReaderFontItem> {
        val dir = customFontsDir(context)
        val files = dir.listFiles()
            ?.filter { f ->
                f.isFile && !f.name.startsWith(".") && f.length() > 1024 && (
                    f.name.endsWith(".ttf", ignoreCase = true) ||
                        f.name.endsWith(".otf", ignoreCase = true) ||
                        f.name.endsWith(".ttc", ignoreCase = true)
                    )
            }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        return files.map { f ->
            ReaderFontItem(
                id = CUSTOM_PREFIX + f.name,
                displayName = f.nameWithoutExtension.replace('_', ' ').replace('-', ' '),
                isCustom = true,
                fileName = f.name
            )
        }
    }

    /** Resolves a [fontId] into a Compose [FontFamily] with in-memory caching and safe fallback. */
    fun resolveFontFamily(context: Context, fontId: String): FontFamily {
        familyCache[fontId]?.let { return it }
        val resolved = when {
            fontId == FONT_LXGW_WENKAI -> loadBundledLxgw(context) ?: FontFamily.Serif
            fontId == FONT_SERIF -> FontFamily.Serif
            fontId == FONT_SANS -> FontFamily.SansSerif
            fontId == FONT_MONO -> FontFamily.Monospace
            fontId.startsWith(CUSTOM_PREFIX) -> {
                val name = fontId.removePrefix(CUSTOM_PREFIX)
                val file = File(customFontsDir(context), name)
                if (file.isFile && file.length() > 1024) {
                    runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrNull()
                } else {
                    null
                }
            }
            else -> null
        } ?: (loadBundledLxgw(context) ?: FontFamily.SansSerif)

        if (fontId == FONT_LXGW_WENKAI || fontId.startsWith(CUSTOM_PREFIX)) {
            familyCache[fontId] = resolved
        }
        return resolved
    }

    private fun ensureBundledLxgwExtracted(context: Context): File? {
        val target = File(customFontsDir(context), BUNDLED_LXGW_EXTRACTED_NAME)
        if (target.isFile && target.length() == BUNDLED_LXGW_EXPECTED_BYTES && hasValidFontMagic(target)) {
            return target
        }
        synchronized(bundledFontLock) {
            if (target.isFile && target.length() == BUNDLED_LXGW_EXPECTED_BYTES && hasValidFontMagic(target)) {
                return target
            }
            val tmp = File(target.parentFile, "$BUNDLED_LXGW_EXTRACTED_NAME.tmp")
            try {
                context.applicationContext.assets.open(BUNDLED_LXGW_BROTLI_ASSET).use { rawIn ->
                    org.brotli.dec.BrotliInputStream(rawIn).use { brIn ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = brIn.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
                if (!hasValidFontMagic(tmp) || tmp.length() < 1024L) {
                    tmp.delete()
                    return null
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return target
            } catch (e: Exception) {
                tmp.delete()
                AppLog.warning("ReaderFont", "Bundled LXGWWenKai Brotli unpack failed: ${e.message}")
                return null
            }
        }
    }

    private fun loadBundledLxgw(context: Context): FontFamily? = runCatching {
        val file = ensureBundledLxgwExtracted(context) ?: return null
        val tf = Typeface.createFromFile(file)
        FontFamily(tf)
    }.onFailure { e ->
        AppLog.warning("ReaderFont", "Bundled LXGWWenKai load failed: ${e.message}")
    }.getOrNull()

    /**
     * Copies a user-picked `.ttf`/`.otf`/`.ttc` document from SAF into private storage after
     * validating its OpenType/TrueType magic header and instantiating a real [Typeface].
     */
    suspend fun importCustomFont(context: Context, uri: Uri): Result<ReaderFontItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.applicationContext.contentResolver
                val rawName = queryDisplayName(context, uri)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "CustomFont_${System.currentTimeMillis()}.ttf"
                val ext = rawName.substringAfterLast('.', "").lowercase()
                val safeExt = when (ext) {
                    "ttf", "otf", "ttc" -> ext
                    else -> "ttf"
                }
                val baseName = rawName.substringBeforeLast('.')
                    .replace(Regex("[^\\w\\u4e00-\\u9fff\\- ]"), "_")
                    .trim()
                    .ifBlank { "CustomFont_${System.currentTimeMillis()}" }
                    .take(48)
                val finalFileName = "$baseName.$safeExt"
                val destDir = customFontsDir(context)
                val tmpFile = File(destDir, ".importing_${System.currentTimeMillis()}.$safeExt")
                try {
                    var totalRead = 0L
                    resolver.openInputStream(uri)?.use { input ->
                        tmpFile.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                totalRead += n
                                if (totalRead > MAX_FONT_BYTES) {
                                    error("Font file exceeds 45 MB limit")
                                }
                                output.write(buf, 0, n)
                            }
                        }
                    } ?: error("Unable to open font stream")

                    if (totalRead < 1024L || !hasValidFontMagic(tmpFile)) {
                        error("Invalid TrueType/OpenType font file")
                    }
                    // Verify Android Skia can actually parse the font before committing
                    val tf = Typeface.createFromFile(tmpFile)
                    val destFile = File(destDir, finalFileName)
                    if (destFile.exists()) destFile.delete()
                    if (!tmpFile.renameTo(destFile)) {
                        tmpFile.copyTo(destFile, overwrite = true)
                        tmpFile.delete()
                    }
                    val id = CUSTOM_PREFIX + destFile.name
                    familyCache[id] = FontFamily(tf)
                    ReaderFontItem(
                        id = id,
                        displayName = destFile.nameWithoutExtension.replace('_', ' ').replace('-', ' '),
                        isCustom = true,
                        fileName = destFile.name
                    )
                } finally {
                    if (tmpFile.exists()) tmpFile.delete()
                }
            }
        }

    suspend fun deleteCustomFont(context: Context, fontId: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!fontId.startsWith(CUSTOM_PREFIX)) return@withContext false
            val fileName = fontId.removePrefix(CUSTOM_PREFIX)
            familyCache.remove(fontId)
            val file = File(customFontsDir(context), fileName)
            file.exists() && file.delete()
        }

    private fun hasValidFontMagic(file: File): Boolean {
        val header = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(header) < 4) return false
        }
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        // TrueType: 00 01 00 00 | Apple TrueType: 'true' | OpenType CFF: 'OTTO' | Collection: 'ttcf'
        val isTtf = (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00)
        val tag = String(header, Charsets.US_ASCII)
        return isTtf || tag == "OTTO" || tag == "true" || tag == "ttcf"
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.applicationContext.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
