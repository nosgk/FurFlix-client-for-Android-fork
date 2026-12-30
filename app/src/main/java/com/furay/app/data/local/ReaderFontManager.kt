package com.furay.app.data.local

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.ui.text.font.FontFamily
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.furay.app.data.log.AppLog
import com.furay.app.data.repository.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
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

/**
 * Resolved typeface + OpenType weight capability metadata so custom font weight (100..900)
 * renders genuinely on system fonts, variable `.ttf`/`.otf` fonts, AND static single-weight
 * `.ttf`/`.otf` fonts (including bundled `LXGWWenKai-Medium.ttf`).
 */
data class ResolvedReaderFont(
    val fontFamily: FontFamily,
    val isStaticFileFont: Boolean = false,
    val nativeWeight: Int = ReaderPreferences.DEFAULT_FONT_WEIGHT,
    val isVariableFont: Boolean = false
)

/** Persisted reader-wide typography, 4-side margins, first-line indent, bilingual style, layout, translation, line-guide, and speed-reading preferences. */
data class ReaderPreferences(
    val themeName: String = "FOCUS",
    val layoutModeName: String = "PAGED",
    val fontId: String = ReaderFontManager.FONT_LXGW_WENKAI,
    val fontSizeSp: Float = 18f,
    val fontWeight: Int = DEFAULT_FONT_WEIGHT,
    val lineHeightMult: Float = 1.65f,
    val marginTopDp: Float = DEFAULT_MARGIN_VERTICAL_DP,
    val marginBottomDp: Float = DEFAULT_MARGIN_VERTICAL_DP,
    val marginLeftDp: Float = DEFAULT_MARGIN_HORIZONTAL_DP,
    val marginRightDp: Float = DEFAULT_MARGIN_HORIZONTAL_DP,
    val firstLineIndentEm: Float = DEFAULT_FIRST_LINE_INDENT_EM,
    val justifyText: Boolean = false,
    val translationViewMode: String = "BILINGUAL",
    val bilingualStyleName: String = DEFAULT_BILINGUAL_STYLE,
    val bilingualAccentColorArgb: Long = DEFAULT_BILINGUAL_ACCENT_COLOR_ARGB,
    val bilingualFontScale: Float = DEFAULT_BILINGUAL_FONT_SCALE,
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
        const val MIN_FONT_WEIGHT: Int = 100
        const val MAX_FONT_WEIGHT: Int = 900
        const val DEFAULT_FONT_WEIGHT: Int = 400
        const val MIN_MARGIN_VERTICAL_DP: Float = 0f
        const val MIN_MARGIN_HORIZONTAL_DP: Float = 4f
        const val MAX_MARGIN_DP: Float = 64f
        const val DEFAULT_MARGIN_VERTICAL_DP: Float = 14f
        const val DEFAULT_MARGIN_HORIZONTAL_DP: Float = 22f
        const val MIN_FIRST_LINE_INDENT_EM: Float = 0f
        const val MAX_FIRST_LINE_INDENT_EM: Float = 4f
        const val DEFAULT_FIRST_LINE_INDENT_EM: Float = 0f
        const val DEFAULT_BILINGUAL_STYLE: String = "PLAIN"
        const val DEFAULT_BILINGUAL_ACCENT_COLOR_ARGB: Long = 0L
        const val MIN_BILINGUAL_FONT_SCALE: Float = 0.75f
        const val MAX_BILINGUAL_FONT_SCALE: Float = 1.10f
        const val DEFAULT_BILINGUAL_FONT_SCALE: Float = 1.0f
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
    private val KEY_FONT_WEIGHT = intPreferencesKey("doc_reader_font_weight_v3")
    private val KEY_LINE_HEIGHT = floatPreferencesKey("doc_reader_line_height_v2")
    private val KEY_MARGIN_DP = floatPreferencesKey("doc_reader_margin_dp_v2")
    private val KEY_MARGIN_TOP_DP = floatPreferencesKey("doc_reader_margin_top_dp_v3")
    private val KEY_MARGIN_BOTTOM_DP = floatPreferencesKey("doc_reader_margin_bottom_dp_v3")
    private val KEY_MARGIN_LEFT_DP = floatPreferencesKey("doc_reader_margin_left_dp_v3")
    private val KEY_MARGIN_RIGHT_DP = floatPreferencesKey("doc_reader_margin_right_dp_v3")
    private val KEY_FIRST_LINE_INDENT_EM = floatPreferencesKey("doc_reader_first_line_indent_em_v1")
    private val KEY_BOLD = booleanPreferencesKey("doc_reader_bold_v2")
    private val KEY_JUSTIFY = booleanPreferencesKey("doc_reader_justify_v2")
    private val KEY_TRANS_MODE = stringPreferencesKey("doc_reader_trans_mode_v2")
    private val KEY_BILINGUAL_STYLE = stringPreferencesKey("doc_reader_bilingual_style_v1")
    private val KEY_BILINGUAL_ACCENT_COLOR = longPreferencesKey("doc_reader_bilingual_accent_argb_v1")
    private val KEY_BILINGUAL_FONT_SCALE = floatPreferencesKey("doc_reader_bilingual_font_scale_v1")
    private val KEY_FAST_WPM = intPreferencesKey("doc_reader_fast_wpm_v2")
    private val KEY_FAST_STYLE = stringPreferencesKey("doc_reader_fast_style_v2")
    private val KEY_FAST_HIGHLIGHT_COLOR = longPreferencesKey("doc_reader_fast_highlight_argb_v2")
    private val KEY_FAST_BLUR_SURROUNDING = booleanPreferencesKey("doc_reader_fast_blur_v2")
    private val KEY_LINE_GUIDE_WINDOW = intPreferencesKey("doc_reader_line_guide_window_v2")
    private val KEY_LINE_GUIDE_STEP_MS = intPreferencesKey("doc_reader_line_guide_step_ms_v2")
    private val KEY_ASSIST_DOUBLE_PAGE = booleanPreferencesKey("doc_reader_assist_double_page_v1")

    internal data class FontFileMetrics(
        val isVariableWeight: Boolean,
        val nativeWeight: Int
    )

    private const val MAX_CACHED_FONT_FAMILIES = 8
    private val familyCacheLock = Any()
    private val familyCache = LruCache<String, FontFamily>(MAX_CACHED_FONT_FAMILIES)
    private val metricsCache = ConcurrentHashMap<String, FontFileMetrics>()
    private val bundledFontLock = Any()

    private fun getOrPutFontFamily(key: String, create: () -> FontFamily): FontFamily {
        synchronized(familyCacheLock) {
            familyCache.get(key)?.let { return it }
        }
        val created = create()
        synchronized(familyCacheLock) {
            familyCache.get(key)?.let { return it }
            familyCache.put(key, created)
        }
        return created
    }

    private fun evictFontFamiliesFor(fontId: String) {
        synchronized(familyCacheLock) {
            val keysToRemove = familyCache.snapshot().keys.filter {
                it == fontId || it.startsWith("$fontId:")
            }
            keysToRemove.forEach { familyCache.remove(it) }
        }
    }

    /**
     * Computes the vector stroke width ratio (relative to font size in px) used to smoothly embolden
     * single-weight static `.ttf`/`.otf` fonts when [targetWeight] exceeds [nativeWeight].
     */
    fun computeStaticFontStrokeRatio(targetWeight: Int, nativeWeight: Int): Float {
        val clampedTarget = targetWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        val clampedNative = nativeWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        val delta = clampedTarget - clampedNative
        if (delta <= 0) return 0f
        return ((delta.toFloat() / 400f).coerceIn(0f, 1.25f)) * 0.062f
    }

    /**
     * Computes a gentle optical ink lightness multiplier when [targetWeight] is lighter than a static
     * font's [nativeWeight], giving clear visual differentiation down to Thin (100) while keeping text crisp.
     */
    fun computeStaticFontInkAlpha(targetWeight: Int, nativeWeight: Int): Float {
        val clampedTarget = targetWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        val clampedNative = nativeWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        val delta = clampedNative - clampedTarget
        if (delta <= 0) return 1f
        return 1f - ((delta.toFloat() / 400f).coerceIn(0f, 1f)) * 0.22f
    }

    fun preferencesFlow(context: Context): Flow<ReaderPreferences> =
        context.applicationContext.dataStore.data.map { p ->
            val legacyHorizontal = (p[KEY_MARGIN_DP] ?: ReaderPreferences.DEFAULT_MARGIN_HORIZONTAL_DP)
                .coerceIn(ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP, ReaderPreferences.MAX_MARGIN_DP)
            val resolvedWeight = (p[KEY_FONT_WEIGHT] ?: if (p[KEY_BOLD] == true) 700 else ReaderPreferences.DEFAULT_FONT_WEIGHT)
                .coerceIn(ReaderPreferences.MIN_FONT_WEIGHT, ReaderPreferences.MAX_FONT_WEIGHT)
            ReaderPreferences(
                themeName = p[KEY_THEME] ?: "FOCUS",
                layoutModeName = p[KEY_LAYOUT] ?: "PAGED",
                fontId = p[KEY_FONT_ID] ?: FONT_LXGW_WENKAI,
                fontSizeSp = (p[KEY_FONT_SIZE] ?: 18f).coerceIn(13f, 30f),
                fontWeight = resolvedWeight,
                lineHeightMult = (p[KEY_LINE_HEIGHT] ?: 1.65f).coerceIn(1.25f, 2.2f),
                marginTopDp = (p[KEY_MARGIN_TOP_DP] ?: ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP)
                    .coerceIn(ReaderPreferences.MIN_MARGIN_VERTICAL_DP, ReaderPreferences.MAX_MARGIN_DP),
                marginBottomDp = (p[KEY_MARGIN_BOTTOM_DP] ?: ReaderPreferences.DEFAULT_MARGIN_VERTICAL_DP)
                    .coerceIn(ReaderPreferences.MIN_MARGIN_VERTICAL_DP, ReaderPreferences.MAX_MARGIN_DP),
                marginLeftDp = (p[KEY_MARGIN_LEFT_DP] ?: legacyHorizontal)
                    .coerceIn(ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP, ReaderPreferences.MAX_MARGIN_DP),
                marginRightDp = (p[KEY_MARGIN_RIGHT_DP] ?: legacyHorizontal)
                    .coerceIn(ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP, ReaderPreferences.MAX_MARGIN_DP),
                firstLineIndentEm = (p[KEY_FIRST_LINE_INDENT_EM] ?: ReaderPreferences.DEFAULT_FIRST_LINE_INDENT_EM)
                    .coerceIn(ReaderPreferences.MIN_FIRST_LINE_INDENT_EM, ReaderPreferences.MAX_FIRST_LINE_INDENT_EM),
                justifyText = p[KEY_JUSTIFY] ?: false,
                translationViewMode = p[KEY_TRANS_MODE] ?: "BILINGUAL",
                bilingualStyleName = p[KEY_BILINGUAL_STYLE] ?: ReaderPreferences.DEFAULT_BILINGUAL_STYLE,
                bilingualAccentColorArgb = p[KEY_BILINGUAL_ACCENT_COLOR]
                    ?: ReaderPreferences.DEFAULT_BILINGUAL_ACCENT_COLOR_ARGB,
                bilingualFontScale = (p[KEY_BILINGUAL_FONT_SCALE] ?: ReaderPreferences.DEFAULT_BILINGUAL_FONT_SCALE)
                    .coerceIn(ReaderPreferences.MIN_BILINGUAL_FONT_SCALE, ReaderPreferences.MAX_BILINGUAL_FONT_SCALE),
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
        val clampedWeight = prefs.fontWeight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        val clampedTop = prefs.marginTopDp.coerceIn(
            ReaderPreferences.MIN_MARGIN_VERTICAL_DP,
            ReaderPreferences.MAX_MARGIN_DP
        )
        val clampedBottom = prefs.marginBottomDp.coerceIn(
            ReaderPreferences.MIN_MARGIN_VERTICAL_DP,
            ReaderPreferences.MAX_MARGIN_DP
        )
        val clampedLeft = prefs.marginLeftDp.coerceIn(
            ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP,
            ReaderPreferences.MAX_MARGIN_DP
        )
        val clampedRight = prefs.marginRightDp.coerceIn(
            ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP,
            ReaderPreferences.MAX_MARGIN_DP
        )
        val clampedIndent = prefs.firstLineIndentEm.coerceIn(
            ReaderPreferences.MIN_FIRST_LINE_INDENT_EM,
            ReaderPreferences.MAX_FIRST_LINE_INDENT_EM
        )
        val clampedBilingualScale = prefs.bilingualFontScale.coerceIn(
            ReaderPreferences.MIN_BILINGUAL_FONT_SCALE,
            ReaderPreferences.MAX_BILINGUAL_FONT_SCALE
        )
        context.applicationContext.dataStore.edit { p ->
            p[KEY_THEME] = prefs.themeName
            p[KEY_LAYOUT] = prefs.layoutModeName
            p[KEY_FONT_ID] = prefs.fontId
            p[KEY_FONT_SIZE] = prefs.fontSizeSp.coerceIn(13f, 30f)
            p[KEY_FONT_WEIGHT] = clampedWeight
            p[KEY_BOLD] = clampedWeight >= 600
            p[KEY_LINE_HEIGHT] = prefs.lineHeightMult.coerceIn(1.25f, 2.2f)
            p[KEY_MARGIN_TOP_DP] = clampedTop
            p[KEY_MARGIN_BOTTOM_DP] = clampedBottom
            p[KEY_MARGIN_LEFT_DP] = clampedLeft
            p[KEY_MARGIN_RIGHT_DP] = clampedRight
            p[KEY_MARGIN_DP] = ((clampedLeft + clampedRight) / 2f)
                .coerceIn(ReaderPreferences.MIN_MARGIN_HORIZONTAL_DP, ReaderPreferences.MAX_MARGIN_DP)
            p[KEY_FIRST_LINE_INDENT_EM] = clampedIndent
            p[KEY_JUSTIFY] = prefs.justifyText
            p[KEY_TRANS_MODE] = prefs.translationViewMode
            p[KEY_BILINGUAL_STYLE] = prefs.bilingualStyleName
            p[KEY_BILINGUAL_ACCENT_COLOR] = prefs.bilingualAccentColorArgb
            p[KEY_BILINGUAL_FONT_SCALE] = clampedBilingualScale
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

    /** Resolves a [fontId] into a Compose [FontFamily] (preview/default weight). */
    fun resolveFontFamily(context: Context, fontId: String): FontFamily =
        resolveFont(context, fontId, ReaderPreferences.DEFAULT_FONT_WEIGHT).fontFamily

    /**
     * Resolves a [fontId] + custom [weight] (100..900) into a [ResolvedReaderFont]:
     * - Variable `.ttf`/`.otf` fonts (containing OpenType `fvar` `wght` axis) build a true native
     *   variable [Typeface] via [Typeface.Builder.setFontVariationSettings];
     * - Static `.ttf`/`.otf` fonts (including bundled `LXGWWenKai-Medium.ttf`) expose their parsed
     *   OS/2 `usWeightClass` so the reader applies smooth continuous vector weight reinforcement;
     * - System families delegate natively to Compose/Android `FontWeight(weight)`.
     */
    fun resolveFont(
        context: Context,
        fontId: String,
        weight: Int = ReaderPreferences.DEFAULT_FONT_WEIGHT
    ): ResolvedReaderFont {
        val clampedWeight = weight.coerceIn(
            ReaderPreferences.MIN_FONT_WEIGHT,
            ReaderPreferences.MAX_FONT_WEIGHT
        )
        return when {
            fontId == FONT_SERIF -> ResolvedReaderFont(FontFamily.Serif)
            fontId == FONT_SANS -> ResolvedReaderFont(FontFamily.SansSerif)
            fontId == FONT_MONO -> ResolvedReaderFont(FontFamily.Monospace)
            fontId == FONT_LXGW_WENKAI -> {
                val file = ensureBundledLxgwExtracted(context)
                if (file != null) {
                    resolveFileFont(fontId, file, clampedWeight)
                } else {
                    ResolvedReaderFont(FontFamily.Serif)
                }
            }
            fontId.startsWith(CUSTOM_PREFIX) -> {
                val name = fontId.removePrefix(CUSTOM_PREFIX)
                val file = File(customFontsDir(context), name)
                if (file.isFile && file.length() > 1024) {
                    resolveFileFont(fontId, file, clampedWeight)
                } else {
                    val fallbackFile = ensureBundledLxgwExtracted(context)
                    if (fallbackFile != null) {
                        resolveFileFont(FONT_LXGW_WENKAI, fallbackFile, clampedWeight)
                    } else {
                        ResolvedReaderFont(FontFamily.SansSerif)
                    }
                }
            }
            else -> {
                val fallbackFile = ensureBundledLxgwExtracted(context)
                if (fallbackFile != null) {
                    resolveFileFont(FONT_LXGW_WENKAI, fallbackFile, clampedWeight)
                } else {
                    ResolvedReaderFont(FontFamily.SansSerif)
                }
            }
        }
    }

    private fun resolveFileFont(
        fontId: String,
        file: File,
        clampedWeight: Int
    ): ResolvedReaderFont {
        val metrics = metricsCache.getOrPut(file.absolutePath) { inspectFontMetrics(file) }
        if (metrics.isVariableWeight) {
            val cacheKey = "$fontId:var:$clampedWeight"
            val family = getOrPutFontFamily(cacheKey) {
                runCatching {
                    val tf = Typeface.Builder(file)
                        .setFontVariationSettings("'wght' $clampedWeight")
                        .build()
                    FontFamily(tf)
                }.getOrElse {
                    runCatching { FontFamily(Typeface.createFromFile(file)) }
                        .getOrDefault(FontFamily.SansSerif)
                }
            }
            return ResolvedReaderFont(
                fontFamily = family,
                isStaticFileFont = false,
                nativeWeight = clampedWeight,
                isVariableFont = true
            )
        }

        val family = getOrPutFontFamily(fontId) {
            runCatching { FontFamily(Typeface.createFromFile(file)) }
                .getOrDefault(FontFamily.SansSerif)
        }
        return ResolvedReaderFont(
            fontFamily = family,
            isStaticFileFont = true,
            nativeWeight = metrics.nativeWeight,
            isVariableFont = false
        )
    }

    /**
     * Reads the OpenType/TrueType SFNT table directory (zero native allocations) to detect:
     * 1) Whether an `fvar` table containing a `wght` axis exists (true variable font);
     * 2) The font's native OS/2 `usWeightClass` (e.g. 500 for `LXGWWenKai-Medium.ttf`, 400 default).
     */
    internal fun inspectFontMetrics(file: File): FontFileMetrics = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 12L) return@runCatching FontFileMetrics(false, 400)
            val sfntTag = raf.readInt()
            // TTC font collection ('ttcf'): follow first font offset
            val tableStartOffset = if (sfntTag == 0x74746366) {
                if (raf.length() < 16L) return@runCatching FontFileMetrics(false, 400)
                raf.seek(12L)
                raf.readInt().toLong() and 0xFFFFFFFFL
            } else {
                0L
            }
            raf.seek(tableStartOffset)
            if (tableStartOffset + 12L > raf.length()) return@runCatching FontFileMetrics(false, 400)
            raf.readInt() // sfntVersion
            val numTables = raf.readUnsignedShort()
            raf.skipBytes(6) // searchRange, entrySelector, rangeShift

            var os2Offset = -1L
            var os2Length = 0L
            var fvarOffset = -1L
            var fvarLength = 0L
            val tagBuf = ByteArray(4)
            for (i in 0 until numTables.coerceAtMost(128)) {
                if (raf.filePointer + 16L > raf.length()) break
                raf.readFully(tagBuf)
                val tag = String(tagBuf, Charsets.US_ASCII)
                raf.skipBytes(4) // checksum
                val offset = raf.readInt().toLong() and 0xFFFFFFFFL
                val length = raf.readInt().toLong() and 0xFFFFFFFFL
                when (tag) {
                    "OS/2" -> {
                        os2Offset = offset
                        os2Length = length
                    }
                    "fvar" -> {
                        fvarOffset = offset
                        fvarLength = length
                    }
                }
            }

            var nativeWeight = 400
            if (os2Offset >= 0 && os2Length >= 6 && os2Offset + 6L <= raf.length()) {
                raf.seek(os2Offset + 4L)
                val rawWeight = raf.readUnsignedShort()
                if (rawWeight in 100..900) {
                    nativeWeight = rawWeight
                }
            }

            var isVarWght = false
            if (fvarOffset >= 0 && fvarLength >= 16 && fvarOffset + 16L <= raf.length()) {
                raf.seek(fvarOffset + 4L)
                val axesArrayOffset = raf.readUnsignedShort()
                raf.skipBytes(2) // reserved
                val axisCount = raf.readUnsignedShort()
                val axisSize = raf.readUnsignedShort().coerceAtLeast(20)
                val axesStart = fvarOffset + axesArrayOffset
                for (a in 0 until axisCount.coerceAtMost(32)) {
                    val pos = axesStart + a.toLong() * axisSize
                    if (pos + 4L > raf.length()) break
                    raf.seek(pos)
                    raf.readFully(tagBuf)
                    if (String(tagBuf, Charsets.US_ASCII) == "wght") {
                        isVarWght = true
                        break
                    }
                }
            }

            FontFileMetrics(isVariableWeight = isVarWght, nativeWeight = nativeWeight)
        }
    }.getOrDefault(FontFileMetrics(false, 400))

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
                    evictFontFamiliesFor(id)
                    metricsCache.remove(destFile.absolutePath)
                    synchronized(familyCacheLock) {
                        familyCache.put(id, FontFamily(tf))
                    }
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
            evictFontFamiliesFor(fontId)
            val file = File(customFontsDir(context), fileName)
            metricsCache.remove(file.absolutePath)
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
