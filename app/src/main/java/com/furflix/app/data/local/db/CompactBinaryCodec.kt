package com.furflix.app.data.local.db

import com.furflix.app.data.model.ActivitySessionEvent
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.ImpressionRecord
import com.furflix.app.data.model.RecommendationSeed
import com.furflix.app.data.model.RecommendationSignalSource
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToInt

/**
 * High-compression binary codec for FurFlix's dedicated local history, card stats,
 * recommendation profile, and comic/series link cache database.
 *
 * Design highlights:
 * - Zero Android framework dependencies (fully JVM unit-testable).
 * - Schema v2 bit-packed field presence masks: absent/zero/default fields cost 0 bytes,
 *   ratings pack directly into 2 header bits, and identical author/display names store 1 ID.
 * - String dictionary interning for highly repetitive FA fields (tags, artists, species, themes,
 *   categories, file types/extensions) so strings shrink to 1-2 byte varint IDs.
 * - Structured FA CDN URL template compression: `t.furaffinity.net/<id>@<tier>-<ts>.<ext>`,
 *   `a.furaffinity.net/<slug>.gif`, and `d.furaffinity.net/art/<user>/<ts>/<ts>.<user>_*`
 *   collapse 40-85 byte URLs down to 10-25 bytes before entropy coding.
 * - Curated FA preset dictionary Deflate (`WRAP_DEFLATE_DICT = 2`): compresses even tiny
 *   24-120 byte blobs aggressively using native zlib C routines with fast level-6 speed,
 *   while staying 100% backward-compatible with v1 (`WRAP_RAW = 0`, `WRAP_DEFLATE = 1`).
 */
object CompactBinaryCodec {

    const val KIND_ARTIST = 1
    const val KIND_ARTIST_DISPLAY = 2
    const val KIND_TAG = 3
    const val KIND_SPECIES = 4
    const val KIND_THEME = 5
    const val KIND_CATEGORY = 6
    const val KIND_FILE_TYPE = 7
    const val KIND_FILE_EXT = 8

    private const val WRAP_RAW: Byte = 0
    private const val WRAP_DEFLATE: Byte = 1
    private const val WRAP_DEFLATE_DICT: Byte = 2
    private const val DEFLATE_DICT_MIN_BYTES = 24
    private const val DEFLATE_PLAIN_MIN_BYTES = 40
    private const val DEFAULT_DEFLATE_LEVEL = 6

    private val URL_PREFIXES = arrayOf(
        "",
        "https://t.furaffinity.net/",
        "https://d.furaffinity.net/art/",
        "https://d.furaffinity.net/",
        "https://a.furaffinity.net/",
        "https://www.furaffinity.net/",
        "//t.furaffinity.net/",
        "//d.furaffinity.net/"
    )

    private const val URL_TMPL_THUMB_HTTPS = 8
    private const val URL_TMPL_AVATAR_HTTPS = 9
    private const val URL_TMPL_ART_DEDUP_HTTPS = 10

    private val THUMB_TIERS = intArrayOf(100, 200, 300, 400, 600, 800, 1200, 1600)
    private val THUMB_EXTS = arrayOf("jpg", "png", "gif", "webp", "jpeg")

    private val THUMB_HTTPS_REGEX = Regex("""^https://t\.furaffinity\.net/(\d+)@(\d+)-(\d+)\.([a-zA-Z0-9]+)$""")
    private val AVATAR_HTTPS_REGEX = Regex("""^https://a\.furaffinity\.net/([^/?#]+)\.gif$""")
    private val ART_DEDUP_HTTPS_REGEX = Regex("""^https://d\.furaffinity\.net/art/([^/]+)/(\d+)/\2\.\1_(.+)$""")

    private const val RATING_EMPTY = 0
    private const val RATING_GENERAL = 1
    private const val RATING_MATURE = 2
    private const val RATING_ADULT = 3
    private const val RATING_CUSTOM = 4

    /**
     * Static domain preset dictionary shared by `WRAP_DEFLATE_DICT` rows.
     * NEVER reorder or edit existing bytes without bumping a new wrapper byte!
     */
    private val FA_PRESET_DICT: ByteArray = (
        "https://t.furaffinity.net/https://d.furaffinity.net/art/https://a.furaffinity.net/" +
            "https://www.furaffinity.net/view/.jpg.png.gif.webp.txt.docx.pdf.mp3.mp4" +
            "Commission commission Sketch sketch Colored colored Finished finished " +
            "Artwork artwork Illustration illustration Portrait portrait Fanart fanart " +
            "Character character Sheet sheet Reference reference Adopt adopt YCH ych " +
            "Comic comic Page page Part part Chapter chapter Episode episode Story story " +
            "Prologue prologue Epilogue epilogue Cover cover Bonus bonus Extra extra " +
            "General Mature Adult Artwork Digital Traditional Photography Writing Music " +
            "wolf fox dragon canine feline dragoness husky cat lion tiger deer horse " +
            "rabbit bunny bear otter shark gryphon bird avian reptile lizard kobold " +
            "furry anthro feral male female solo couple duo group macro micro tf " +
            "nsfw sfw cute fluffy chibi headshot bust halfbody fullbody icon badge " +
            "background forest night sunset beach city fantasy scifi cyberpunk magic " +
            "gift trade request wip lineart flatcolor shaded painting animation loop " +
            "suppressedTags suppressedArtists ignoredBounceTags ignoredBounceArtists " +
            "explorationLevel customTags reserveStatsMode balanced conservative exploratory " +
            "The the And and Of of In in To to For for With with On on By by From from " +
            "Part 1 Part 2 Part 3 Page 1 Page 2 Page 3 Chapter 1 Chapter 2 (1) (2) (3)"
        ).toByteArray(Charsets.UTF_8)

    interface StringInterner {
        fun intern(kind: Int, value: String): Int
        fun resolve(id: Int): String
    }

    /** In-memory interner for JVM unit tests and transient encoding. */
    class MemoryStringInterner : StringInterner {
        private val toId = HashMap<Long, MutableMap<String, Int>>()
        private val byId = ArrayList<String>().apply { add("") }

        override fun intern(kind: Int, value: String): Int {
            if (value.isEmpty()) return 0
            val bucket = toId.getOrPut(kind.toLong()) { HashMap() }
            bucket[value]?.let { return it }
            val id = byId.size
            byId.add(value)
            bucket[value] = id
            return id
        }

        override fun resolve(id: Int): String =
            if (id in 1 until byId.size) byId[id] else ""
    }

    /**
     * Reusable single-thread decoder session that avoids per-row JNI `Inflater` allocation
     * when hydrating tens of thousands of compressed rows from Room.
     */
    class BatchDecoder : AutoCloseable {
        private val inflater = Inflater(true)
        private val scratch = ByteArray(1024)

        fun decompress(wrapped: ByteArray): ByteArray {
            if (wrapped.isEmpty()) return ByteArray(0)
            return when (wrapped[0]) {
                WRAP_RAW -> wrapped.copyOfRange(1, wrapped.size)
                WRAP_DEFLATE -> inflateWith(inflater, scratch, wrapped, 1, wrapped.size - 1, useDict = false)
                WRAP_DEFLATE_DICT -> inflateWith(inflater, scratch, wrapped, 1, wrapped.size - 1, useDict = true)
                else -> ByteArray(0)
            }
        }

        override fun close() {
            inflater.end()
        }
    }

    inline fun <T> withBatchDecoder(block: (BatchDecoder) -> T): T =
        BatchDecoder().use(block)

    // ── Compression envelope ────────────────────────────────────────────────────────

    fun compressIfSmaller(raw: ByteArray): ByteArray {
        var bestWrap = WRAP_RAW
        var bestPayload = raw

        if (raw.size >= DEFLATE_DICT_MIN_BYTES) {
            val dictDeflated = deflateRaw(raw, level = DEFAULT_DEFLATE_LEVEL, dict = FA_PRESET_DICT)
            if (dictDeflated.size < bestPayload.size) {
                bestWrap = WRAP_DEFLATE_DICT
                bestPayload = dictDeflated
            }
        }
        if (raw.size >= DEFLATE_PLAIN_MIN_BYTES) {
            val plainDeflated = deflateRaw(raw, level = DEFAULT_DEFLATE_LEVEL, dict = null)
            if (plainDeflated.size < bestPayload.size) {
                bestWrap = WRAP_DEFLATE
                bestPayload = plainDeflated
            }
        }

        val out = ByteArray(bestPayload.size + 1)
        out[0] = bestWrap
        System.arraycopy(bestPayload, 0, out, 1, bestPayload.size)
        return out
    }

    fun decompress(wrapped: ByteArray): ByteArray {
        if (wrapped.isEmpty()) return ByteArray(0)
        return when (wrapped[0]) {
            WRAP_RAW -> wrapped.copyOfRange(1, wrapped.size)
            WRAP_DEFLATE -> inflateRaw(wrapped, 1, wrapped.size - 1, useDict = false)
            WRAP_DEFLATE_DICT -> inflateRaw(wrapped, 1, wrapped.size - 1, useDict = true)
            else -> ByteArray(0)
        }
    }

    fun deflateRaw(
        input: ByteArray,
        level: Int = DEFAULT_DEFLATE_LEVEL,
        dict: ByteArray? = null
    ): ByteArray {
        val deflater = Deflater(level, true)
        return try {
            if (dict != null) deflater.setDictionary(dict)
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream((input.size / 2).coerceAtLeast(32))
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun inflateRaw(
        input: ByteArray,
        offset: Int = 0,
        length: Int = input.size - offset,
        useDict: Boolean = false
    ): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflateWith(inflater, ByteArray(1024), input, offset, length, useDict)
        } finally {
            inflater.end()
        }
    }

    private fun inflateWith(
        inflater: Inflater,
        buf: ByteArray,
        input: ByteArray,
        offset: Int,
        length: Int,
        useDict: Boolean
    ): ByteArray {
        inflater.reset()
        if (useDict) inflater.setDictionary(FA_PRESET_DICT)
        inflater.setInput(input, offset, length)
        val out = ByteArrayOutputStream((length * 2).coerceAtLeast(64))
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n > 0) {
                out.write(buf, 0, n)
            } else if (inflater.needsInput() || inflater.needsDictionary()) {
                break
            }
        }
        return out.toByteArray()
    }

    // ── URL prefix & template helpers ───────────────────────────────────────────────

    fun encodeCompactUrl(url: String): ByteArray {
        val w = ByteWriter(url.length.coerceAtLeast(8))
        w.writeCompactUrl(url)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCompactUrl(bytes: ByteArray, decoder: BatchDecoder? = null): String {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) return ""
        return ByteReader(raw).readCompactUrl()
    }

    // ── CardStats payload (Schema v2 bit-packed, backward-compatible with v1) ──────

    fun encodeCardStats(stats: CardStats, interner: StringInterner): ByteArray {
        val w = ByteWriter(48)
        w.writeByte(2) // schema v2
        val views = stats.views.coerceAtLeast(0)
        val favs = stats.favorites.coerceAtLeast(0)
        val comments = stats.comments.coerceAtLeast(0)
        val scaledRatio = if (stats.ratio.isFinite() && stats.ratio > 0f) {
            (stats.ratio * 1000f).roundToInt().coerceIn(1, 65535)
        } else 0
        val authorId = interner.intern(KIND_ARTIST_DISPLAY, stats.author)
        val sameAuthor = stats.author.isNotEmpty() && stats.author == stats.authorUsername
        val usernameId = if (sameAuthor) 0 else interner.intern(KIND_ARTIST, stats.authorUsername)
        val fileTypeId = interner.intern(KIND_FILE_TYPE, stats.fileType)
        val fileExtId = interner.intern(KIND_FILE_EXT, stats.fileExt)
        val ratingCode = ratingCodeOf(stats.rating)

        var flags = 0
        if (views != 0) flags = flags or (1 shl 0)
        if (favs != 0) flags = flags or (1 shl 1)
        if (comments != 0) flags = flags or (1 shl 2)
        if (scaledRatio != 0) flags = flags or (1 shl 3)
        if (authorId != 0) flags = flags or (1 shl 4)
        if (sameAuthor) flags = flags or (1 shl 5)
        if (usernameId != 0) flags = flags or (1 shl 6)
        if (fileTypeId != 0) flags = flags or (1 shl 7)
        if (fileExtId != 0) flags = flags or (1 shl 8)
        if (stats.thumbnailUrl.isNotEmpty()) flags = flags or (1 shl 9)
        if (stats.title.isNotEmpty()) flags = flags or (1 shl 10)
        // Rating code uses 3 bits (bits 11..13)
        flags = flags or ((ratingCode and 0x7) shl 11)

        w.writeVarInt(flags)
        if (views != 0) w.writeVarInt(views)
        if (favs != 0) w.writeVarInt(favs)
        if (comments != 0) w.writeVarInt(comments)
        if (scaledRatio != 0) w.writeVarInt(scaledRatio)
        if (authorId != 0) w.writeVarInt(authorId)
        if (usernameId != 0) w.writeVarInt(usernameId)
        if (fileTypeId != 0) w.writeVarInt(fileTypeId)
        if (fileExtId != 0) w.writeVarInt(fileExtId)
        if (ratingCode == RATING_CUSTOM) w.writeUtf8(stats.rating)
        if (stats.thumbnailUrl.isNotEmpty()) w.writeCompactUrl(stats.thumbnailUrl)
        if (stats.title.isNotEmpty()) w.writeUtf8(stats.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCardStats(
        bytes: ByteArray,
        visited: Boolean,
        favorited: Boolean,
        fetchedAt: Long,
        interner: StringInterner,
        decoder: BatchDecoder? = null
    ): CardStats {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) return CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
        val r = ByteReader(raw)
        return when (r.readByte()) {
            1 -> {
                val views = r.readVarInt()
                val favorites = r.readVarInt()
                val comments = r.readVarInt()
                val scaledRatio = r.readVarInt()
                val author = interner.resolve(r.readVarInt())
                val authorUsername = interner.resolve(r.readVarInt())
                val fileType = interner.resolve(r.readVarInt())
                val fileExt = interner.resolve(r.readVarInt())
                val rating = r.readRating()
                val thumbUrl = r.readCompactUrl()
                val title = r.readUtf8()
                CardStats(
                    views = views,
                    favorites = favorites,
                    comments = comments,
                    favorited = favorited,
                    title = title,
                    author = author,
                    authorUsername = authorUsername,
                    thumbnailUrl = thumbUrl,
                    rating = rating,
                    ratio = scaledRatio / 1000f,
                    fileType = fileType,
                    fileExt = fileExt,
                    visited = visited,
                    fetchedAt = fetchedAt
                )
            }
            2 -> {
                val flags = r.readVarInt()
                val views = if ((flags and (1 shl 0)) != 0) r.readVarInt() else 0
                val favorites = if ((flags and (1 shl 1)) != 0) r.readVarInt() else 0
                val comments = if ((flags and (1 shl 2)) != 0) r.readVarInt() else 0
                val scaledRatio = if ((flags and (1 shl 3)) != 0) r.readVarInt() else 0
                val author = if ((flags and (1 shl 4)) != 0) interner.resolve(r.readVarInt()) else ""
                val sameAuthor = (flags and (1 shl 5)) != 0
                val authorUsername = when {
                    sameAuthor -> author
                    (flags and (1 shl 6)) != 0 -> interner.resolve(r.readVarInt())
                    else -> ""
                }
                val fileType = if ((flags and (1 shl 7)) != 0) interner.resolve(r.readVarInt()) else ""
                val fileExt = if ((flags and (1 shl 8)) != 0) interner.resolve(r.readVarInt()) else ""
                val ratingCode = (flags ushr 11) and 0x7
                val rating = ratingFromCode(ratingCode) { r.readUtf8() }
                val thumbUrl = if ((flags and (1 shl 9)) != 0) r.readCompactUrl() else ""
                val title = if ((flags and (1 shl 10)) != 0) r.readUtf8() else ""
                CardStats(
                    views = views,
                    favorites = favorites,
                    comments = comments,
                    favorited = favorited,
                    title = title,
                    author = author,
                    authorUsername = authorUsername,
                    thumbnailUrl = thumbUrl,
                    rating = rating,
                    ratio = scaledRatio / 1000f,
                    fileType = fileType,
                    fileExt = fileExt,
                    visited = visited,
                    fetchedAt = fetchedAt
                )
            }
            else -> CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
        }
    }

    // ── RecommendationSeed payload (Schema v2 bit-packed, backward-compatible v1) ───

    fun encodeSeed(seed: RecommendationSeed, interner: StringInterner): ByteArray {
        val w = ByteWriter(48)
        w.writeByte(2) // schema v2
        val dwellMs = seed.dwellMs.coerceAtLeast(0L)
        val revisit = seed.revisitCount.coerceAtLeast(1)
        val bounce = seed.bounceCount.coerceAtLeast(0)
        val artistId = interner.intern(KIND_ARTIST, seed.artist)
        val sameDisplay = seed.artist.isNotEmpty() && seed.artistDisplay == seed.artist
        val artistDisplayId = if (sameDisplay) 0 else interner.intern(KIND_ARTIST_DISPLAY, seed.artistDisplay)
        val speciesId = interner.intern(KIND_SPECIES, seed.species)
        val themeId = interner.intern(KIND_THEME, seed.theme)
        val categoryId = interner.intern(KIND_CATEGORY, seed.category)
        val fileTypeId = interner.intern(KIND_FILE_TYPE, seed.fileType)
        val ratingCode = ratingCodeOf(seed.rating)
        val tagIds = seed.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } }

        var flags = 0
        if (seed.engaged) flags = flags or (1 shl 0)
        if (dwellMs > 0L) flags = flags or (1 shl 1)
        if (revisit > 1) flags = flags or (1 shl 2)
        if (bounce > 0) flags = flags or (1 shl 3)
        if (artistId != 0) flags = flags or (1 shl 4)
        if (sameDisplay) flags = flags or (1 shl 5)
        if (artistDisplayId != 0) flags = flags or (1 shl 6)
        if (speciesId != 0) flags = flags or (1 shl 7)
        if (themeId != 0) flags = flags or (1 shl 8)
        if (categoryId != 0) flags = flags or (1 shl 9)
        if (fileTypeId != 0) flags = flags or (1 shl 10)
        if (tagIds.isNotEmpty()) flags = flags or (1 shl 11)
        if (seed.title.isNotEmpty()) flags = flags or (1 shl 12)
        flags = flags or ((ratingCode and 0x7) shl 13)

        w.writeVarInt(flags)
        if (dwellMs > 0L) w.writeVarLong(dwellMs)
        if (revisit > 1) w.writeVarInt(revisit)
        if (bounce > 0) w.writeVarInt(bounce)
        if (artistId != 0) w.writeVarInt(artistId)
        if (artistDisplayId != 0) w.writeVarInt(artistDisplayId)
        if (speciesId != 0) w.writeVarInt(speciesId)
        if (themeId != 0) w.writeVarInt(themeId)
        if (categoryId != 0) w.writeVarInt(categoryId)
        if (fileTypeId != 0) w.writeVarInt(fileTypeId)
        if (ratingCode == RATING_CUSTOM) w.writeUtf8(seed.rating)
        if (tagIds.isNotEmpty()) w.writeDeltaIntList(tagIds)
        if (seed.title.isNotEmpty()) w.writeUtf8(seed.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeSeed(
        bytes: ByteArray,
        sourceOrd: Int,
        submissionId: String?,
        interactedAtMs: Long,
        interner: StringInterner,
        decoder: BatchDecoder? = null
    ): RecommendationSeed {
        val source = RecommendationSignalSource.entries.getOrElse(sourceOrd) { RecommendationSignalSource.HISTORY }
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) {
            return RecommendationSeed(
                source = source,
                submissionId = submissionId,
                interactedAtMs = interactedAtMs.takeIf { it > 0L }
            )
        }
        val r = ByteReader(raw)
        return when (r.readByte()) {
            1 -> {
                val flags = r.readByte()
                val dwellMs = r.readVarLong()
                val revisitCount = r.readVarInt()
                val bounceCount = r.readVarInt()
                val artist = interner.resolve(r.readVarInt())
                val artistDisplay = interner.resolve(r.readVarInt())
                val species = interner.resolve(r.readVarInt())
                val theme = interner.resolve(r.readVarInt())
                val category = interner.resolve(r.readVarInt())
                val fileType = interner.resolve(r.readVarInt())
                val rating = r.readRating()
                val tagIds = r.readDeltaIntList()
                val tags = tagIds.mapNotNull { id -> interner.resolve(id).takeIf { it.isNotEmpty() } }
                val title = r.readUtf8()
                RecommendationSeed(
                    source = source,
                    tags = tags,
                    artist = artist,
                    artistDisplay = artistDisplay,
                    species = species,
                    theme = theme,
                    category = category,
                    title = title,
                    submissionId = submissionId?.takeIf { it.isNotEmpty() },
                    interactedAtMs = interactedAtMs.takeIf { it > 0L },
                    dwellMs = dwellMs,
                    revisitCount = revisitCount.coerceAtLeast(1),
                    bounceCount = bounceCount,
                    engaged = (flags and 1) != 0,
                    fileType = fileType,
                    rating = rating
                )
            }
            2 -> {
                val flags = r.readVarInt()
                val engaged = (flags and (1 shl 0)) != 0
                val dwellMs = if ((flags and (1 shl 1)) != 0) r.readVarLong() else 0L
                val revisitCount = if ((flags and (1 shl 2)) != 0) r.readVarInt().coerceAtLeast(1) else 1
                val bounceCount = if ((flags and (1 shl 3)) != 0) r.readVarInt() else 0
                val artist = if ((flags and (1 shl 4)) != 0) interner.resolve(r.readVarInt()) else ""
                val sameDisplay = (flags and (1 shl 5)) != 0
                val artistDisplay = when {
                    sameDisplay -> artist
                    (flags and (1 shl 6)) != 0 -> interner.resolve(r.readVarInt())
                    else -> ""
                }
                val species = if ((flags and (1 shl 7)) != 0) interner.resolve(r.readVarInt()) else ""
                val theme = if ((flags and (1 shl 8)) != 0) interner.resolve(r.readVarInt()) else ""
                val category = if ((flags and (1 shl 9)) != 0) interner.resolve(r.readVarInt()) else ""
                val fileType = if ((flags and (1 shl 10)) != 0) interner.resolve(r.readVarInt()) else ""
                val ratingCode = (flags ushr 13) and 0x7
                val rating = ratingFromCode(ratingCode) { r.readUtf8() }
                val tags = if ((flags and (1 shl 11)) != 0) {
                    r.readDeltaIntList().mapNotNull { id -> interner.resolve(id).takeIf { it.isNotEmpty() } }
                } else emptyList()
                val title = if ((flags and (1 shl 12)) != 0) r.readUtf8() else ""
                RecommendationSeed(
                    source = source,
                    tags = tags,
                    artist = artist,
                    artistDisplay = artistDisplay,
                    species = species,
                    theme = theme,
                    category = category,
                    title = title,
                    submissionId = submissionId?.takeIf { it.isNotEmpty() },
                    interactedAtMs = interactedAtMs.takeIf { it > 0L },
                    dwellMs = dwellMs,
                    revisitCount = revisitCount,
                    bounceCount = bounceCount,
                    engaged = engaged,
                    fileType = fileType,
                    rating = rating
                )
            }
            else -> RecommendationSeed(
                source = source,
                submissionId = submissionId,
                interactedAtMs = interactedAtMs.takeIf { it > 0L }
            )
        }
    }

    // ── ImpressionRecord payload ────────────────────────────────────────────────────

    fun encodeImpression(imp: ImpressionRecord, interner: StringInterner): ByteArray {
        val w = ByteWriter(20)
        w.writeByte(2)
        val artistId = interner.intern(KIND_ARTIST, imp.artist)
        val tagIds = imp.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } }
        var flags = 0
        if (artistId != 0) flags = flags or 1
        if (tagIds.isNotEmpty()) flags = flags or 2
        w.writeByte(flags)
        if (artistId != 0) w.writeVarInt(artistId)
        if (tagIds.isNotEmpty()) w.writeDeltaIntList(tagIds)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeImpression(
        bytes: ByteArray,
        submissionId: String,
        count: Int,
        lastSeenAtMs: Long,
        clicked: Boolean,
        interner: StringInterner,
        decoder: BatchDecoder? = null
    ): ImpressionRecord {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) {
            return ImpressionRecord(
                submissionId = submissionId,
                count = count,
                lastSeenAtMs = lastSeenAtMs,
                clicked = clicked
            )
        }
        val r = ByteReader(raw)
        return when (r.readByte()) {
            1 -> {
                val artist = interner.resolve(r.readVarInt())
                val tags = r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
                ImpressionRecord(
                    submissionId = submissionId,
                    tags = tags,
                    artist = artist,
                    count = count,
                    lastSeenAtMs = lastSeenAtMs,
                    clicked = clicked
                )
            }
            2 -> {
                val flags = r.readByte()
                val artist = if ((flags and 1) != 0) interner.resolve(r.readVarInt()) else ""
                val tags = if ((flags and 2) != 0) {
                    r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
                } else emptyList()
                ImpressionRecord(
                    submissionId = submissionId,
                    tags = tags,
                    artist = artist,
                    count = count,
                    lastSeenAtMs = lastSeenAtMs,
                    clicked = clicked
                )
            }
            else -> ImpressionRecord(submissionId = submissionId, count = count, lastSeenAtMs = lastSeenAtMs, clicked = clicked)
        }
    }

    // ── ActivitySessionEvent payload ────────────────────────────────────────────────

    fun encodeActivityEvent(event: ActivitySessionEvent, interner: StringInterner): ByteArray {
        val w = ByteWriter(36)
        w.writeByte(2)
        val artistId = interner.intern(KIND_ARTIST, event.artist)
        val sameDisplay = event.artist.isNotEmpty() && event.artistDisplay == event.artist
        val artistDisplayId = if (sameDisplay) 0 else interner.intern(KIND_ARTIST_DISPLAY, event.artistDisplay)
        val speciesId = interner.intern(KIND_SPECIES, event.species)
        val ratingCode = ratingCodeOf(event.rating)
        val tagIds = event.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } }

        var flags = 0
        if (artistId != 0) flags = flags or (1 shl 0)
        if (sameDisplay) flags = flags or (1 shl 1)
        if (artistDisplayId != 0) flags = flags or (1 shl 2)
        if (speciesId != 0) flags = flags or (1 shl 3)
        if (tagIds.isNotEmpty()) flags = flags or (1 shl 4)
        if (event.title.isNotEmpty()) flags = flags or (1 shl 5)
        flags = flags or ((ratingCode and 0x7) shl 6)

        w.writeVarInt(flags)
        if (artistId != 0) w.writeVarInt(artistId)
        if (artistDisplayId != 0) w.writeVarInt(artistDisplayId)
        if (speciesId != 0) w.writeVarInt(speciesId)
        if (ratingCode == RATING_CUSTOM) w.writeUtf8(event.rating)
        if (tagIds.isNotEmpty()) w.writeDeltaIntList(tagIds)
        if (event.title.isNotEmpty()) w.writeUtf8(event.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeActivityEvent(
        bytes: ByteArray,
        tsMs: Long,
        dwellMs: Long,
        sourceOrd: Int,
        submissionId: String,
        interner: StringInterner,
        decoder: BatchDecoder? = null
    ): ActivitySessionEvent {
        val source = RecommendationSignalSource.entries.getOrElse(sourceOrd) { RecommendationSignalSource.HISTORY }
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) {
            return ActivitySessionEvent(tsMs = tsMs, dwellMs = dwellMs, source = source, submissionId = submissionId)
        }
        val r = ByteReader(raw)
        return when (r.readByte()) {
            1 -> {
                val artist = interner.resolve(r.readVarInt())
                val artistDisplay = interner.resolve(r.readVarInt())
                val species = interner.resolve(r.readVarInt())
                val rating = r.readRating()
                val tags = r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
                val title = r.readUtf8()
                ActivitySessionEvent(
                    tsMs = tsMs,
                    dwellMs = dwellMs,
                    source = source,
                    artist = artist,
                    artistDisplay = artistDisplay,
                    tags = tags,
                    species = species,
                    rating = rating,
                    submissionId = submissionId,
                    title = title
                )
            }
            2 -> {
                val flags = r.readVarInt()
                val artist = if ((flags and (1 shl 0)) != 0) interner.resolve(r.readVarInt()) else ""
                val sameDisplay = (flags and (1 shl 1)) != 0
                val artistDisplay = when {
                    sameDisplay -> artist
                    (flags and (1 shl 2)) != 0 -> interner.resolve(r.readVarInt())
                    else -> ""
                }
                val species = if ((flags and (1 shl 3)) != 0) interner.resolve(r.readVarInt()) else ""
                val ratingCode = (flags ushr 6) and 0x7
                val rating = ratingFromCode(ratingCode) { r.readUtf8() }
                val tags = if ((flags and (1 shl 4)) != 0) {
                    r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
                } else emptyList()
                val title = if ((flags and (1 shl 5)) != 0) r.readUtf8() else ""
                ActivitySessionEvent(
                    tsMs = tsMs,
                    dwellMs = dwellMs,
                    source = source,
                    artist = artist,
                    artistDisplay = artistDisplay,
                    tags = tags,
                    species = species,
                    rating = rating,
                    submissionId = submissionId,
                    title = title
                )
            }
            else -> ActivitySessionEvent(tsMs = tsMs, dwellMs = dwellMs, source = source, submissionId = submissionId)
        }
    }

    // ── Comic/Story Series Cache payload ────────────────────────────────────────────

    data class CachedSeriesPageRecord(
        val id: String,
        val title: String,
        val author: String,
        val authorUsername: String,
        val thumbnailUrl: String,
        val fullImageUrl: String,
        val fileType: String = "",
        val fileExt: String = "",
        val rating: String = "",
        val downloadUrl: String = "",
        val pageNumber: Int? = null,
        val totalExpected: Int? = null
    )

    data class CachedSeriesRecord(
        val seriesTitle: String,
        val isStorySeries: Boolean,
        val autoCorrectedCount: Int,
        val matchedFolderName: String?,
        val pages: List<CachedSeriesPageRecord>
    )

    fun encodeSeriesCache(record: CachedSeriesRecord, interner: StringInterner): ByteArray {
        val w = ByteWriter(128)
        w.writeByte(1) // schema v1
        var headerFlags = 0
        if (record.isStorySeries) headerFlags = headerFlags or 1
        if (record.autoCorrectedCount > 0) headerFlags = headerFlags or 2
        if (!record.matchedFolderName.isNullOrEmpty()) headerFlags = headerFlags or 4
        w.writeByte(headerFlags)
        w.writeUtf8(record.seriesTitle)
        if (record.autoCorrectedCount > 0) w.writeVarInt(record.autoCorrectedCount)
        if (!record.matchedFolderName.isNullOrEmpty()) w.writeUtf8(record.matchedFolderName)
        w.writeVarInt(record.pages.size)
        for (p in record.pages) {
            val authorId = interner.intern(KIND_ARTIST_DISPLAY, p.author)
            val sameAuthor = p.author.isNotEmpty() && p.author == p.authorUsername
            val userId = if (sameAuthor) 0 else interner.intern(KIND_ARTIST, p.authorUsername)
            val typeId = interner.intern(KIND_FILE_TYPE, p.fileType)
            val extId = interner.intern(KIND_FILE_EXT, p.fileExt)
            val ratingCode = ratingCodeOf(p.rating)
            var pFlags = 0
            if (authorId != 0) pFlags = pFlags or (1 shl 0)
            if (sameAuthor) pFlags = pFlags or (1 shl 1)
            if (userId != 0) pFlags = pFlags or (1 shl 2)
            if (p.thumbnailUrl.isNotEmpty()) pFlags = pFlags or (1 shl 3)
            if (p.fullImageUrl.isNotEmpty()) pFlags = pFlags or (1 shl 4)
            if (typeId != 0) pFlags = pFlags or (1 shl 5)
            if (extId != 0) pFlags = pFlags or (1 shl 6)
            if (p.downloadUrl.isNotEmpty()) pFlags = pFlags or (1 shl 7)
            if (p.pageNumber != null) pFlags = pFlags or (1 shl 8)
            if (p.totalExpected != null) pFlags = pFlags or (1 shl 9)
            pFlags = pFlags or ((ratingCode and 0x7) shl 10)
            w.writeVarInt(pFlags)
            w.writeUtf8(p.id)
            w.writeUtf8(p.title)
            if (authorId != 0) w.writeVarInt(authorId)
            if (userId != 0) w.writeVarInt(userId)
            if (p.thumbnailUrl.isNotEmpty()) w.writeCompactUrl(p.thumbnailUrl)
            if (p.fullImageUrl.isNotEmpty()) w.writeCompactUrl(p.fullImageUrl)
            if (typeId != 0) w.writeVarInt(typeId)
            if (extId != 0) w.writeVarInt(extId)
            if (ratingCode == RATING_CUSTOM) w.writeUtf8(p.rating)
            if (p.downloadUrl.isNotEmpty()) w.writeCompactUrl(p.downloadUrl)
            if (p.pageNumber != null) w.writeVarInt(p.pageNumber.coerceAtLeast(0))
            if (p.totalExpected != null) w.writeVarInt(p.totalExpected.coerceAtLeast(0))
        }
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeSeriesCache(bytes: ByteArray, interner: StringInterner): CachedSeriesRecord? {
        val raw = decompress(bytes)
        if (raw.isEmpty()) return null
        val r = ByteReader(raw)
        if (r.readByte() != 1) return null
        val headerFlags = r.readByte()
        val isStory = (headerFlags and 1) != 0
        val hasCorrected = (headerFlags and 2) != 0
        val hasFolder = (headerFlags and 4) != 0
        val seriesTitle = r.readUtf8()
        val autoCorrected = if (hasCorrected) r.readVarInt() else 0
        val folderName = if (hasFolder) r.readUtf8().ifEmpty { null } else null
        val count = r.readVarInt().coerceIn(0, 1000)
        val pages = ArrayList<CachedSeriesPageRecord>(count)
        for (i in 0 until count) {
            val pFlags = r.readVarInt()
            val id = r.readUtf8()
            val title = r.readUtf8()
            val author = if ((pFlags and (1 shl 0)) != 0) interner.resolve(r.readVarInt()) else ""
            val sameAuthor = (pFlags and (1 shl 1)) != 0
            val authorUsername = when {
                sameAuthor -> author
                (pFlags and (1 shl 2)) != 0 -> interner.resolve(r.readVarInt())
                else -> ""
            }
            val thumb = if ((pFlags and (1 shl 3)) != 0) r.readCompactUrl() else ""
            val full = if ((pFlags and (1 shl 4)) != 0) r.readCompactUrl() else ""
            val fileType = if ((pFlags and (1 shl 5)) != 0) interner.resolve(r.readVarInt()) else ""
            val fileExt = if ((pFlags and (1 shl 6)) != 0) interner.resolve(r.readVarInt()) else ""
            val ratingCode = (pFlags ushr 10) and 0x7
            val rating = ratingFromCode(ratingCode) { r.readUtf8() }
            val downloadUrl = if ((pFlags and (1 shl 7)) != 0) r.readCompactUrl() else ""
            val pageNumber = if ((pFlags and (1 shl 8)) != 0) r.readVarInt() else null
            val totalExpected = if ((pFlags and (1 shl 9)) != 0) r.readVarInt() else null
            if (id.isNotEmpty()) {
                pages.add(
                    CachedSeriesPageRecord(
                        id = id,
                        title = title,
                        author = author,
                        authorUsername = authorUsername,
                        thumbnailUrl = thumb,
                        fullImageUrl = full,
                        fileType = fileType,
                        fileExt = fileExt,
                        rating = rating,
                        downloadUrl = downloadUrl,
                        pageNumber = pageNumber,
                        totalExpected = totalExpected
                    )
                )
            }
        }
        return CachedSeriesRecord(
            seriesTitle = seriesTitle,
            isStorySeries = isStory,
            autoCorrectedCount = autoCorrected,
            matchedFolderName = folderName,
            pages = pages
        )
    }

    // ── Rating helpers ──────────────────────────────────────────────────────────────

    private fun ratingCodeOf(rating: String): Int = when {
        rating.isEmpty() -> RATING_EMPTY
        rating.equals("General", ignoreCase = true) -> RATING_GENERAL
        rating.equals("Mature", ignoreCase = true) -> RATING_MATURE
        rating.equals("Adult", ignoreCase = true) -> RATING_ADULT
        else -> RATING_CUSTOM
    }

    private inline fun ratingFromCode(code: Int, readCustom: () -> String): String = when (code) {
        RATING_EMPTY -> ""
        RATING_GENERAL -> "General"
        RATING_MATURE -> "Mature"
        RATING_ADULT -> "Adult"
        RATING_CUSTOM -> readCustom()
        else -> ""
    }

    // ── Low-level binary stream helpers ─────────────────────────────────────────────

    private class ByteWriter(initialCapacity: Int = 64) {
        private val out = ByteArrayOutputStream(initialCapacity)

        fun writeByte(v: Int) {
            out.write(v and 0xFF)
        }

        fun writeVarInt(value: Int) {
            var v = value
            while ((v and 0x7F.inv()) != 0) {
                out.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            out.write(v and 0x7F)
        }

        fun writeVarLong(value: Long) {
            var v = value
            while ((v and 0x7FL.inv()) != 0L) {
                out.write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7FL).toInt())
        }

        fun writeUtf8(s: String) {
            if (s.isEmpty()) {
                writeVarInt(0)
                return
            }
            val b = s.toByteArray(Charsets.UTF_8)
            writeVarInt(b.size)
            out.write(b)
        }

        fun writeCompactUrl(url: String) {
            if (url.isEmpty()) {
                writeByte(0)
                writeVarInt(0)
                return
            }
            // Structured FA CDN templates shrink common thumbnail/avatar/art URLs by 60-80%
            THUMB_HTTPS_REGEX.matchEntire(url)?.let { m ->
                val postId = m.groupValues[1].toLongOrNull()
                val tier = m.groupValues[2].toIntOrNull()
                val ts = m.groupValues[3].toLongOrNull()
                val ext = m.groupValues[4]
                if (postId != null && tier != null && ts != null &&
                    postId.toString() == m.groupValues[1] &&
                    tier.toString() == m.groupValues[2] &&
                    ts.toString() == m.groupValues[3]
                ) {
                    writeByte(URL_TMPL_THUMB_HTTPS)
                    writeVarLong(postId)
                    val tierIdx = THUMB_TIERS.indexOf(tier)
                    if (tierIdx >= 0) {
                        writeByte(tierIdx)
                    } else {
                        writeByte(0xFF)
                        writeVarInt(tier)
                    }
                    writeVarLong(ts)
                    val extIdx = THUMB_EXTS.indexOf(ext)
                    if (extIdx >= 0) {
                        writeByte(extIdx)
                    } else {
                        writeByte(0xFF)
                        writeUtf8(ext)
                    }
                    return
                }
            }
            AVATAR_HTTPS_REGEX.matchEntire(url)?.let { m ->
                writeByte(URL_TMPL_AVATAR_HTTPS)
                writeUtf8(m.groupValues[1])
                return
            }
            ART_DEDUP_HTTPS_REGEX.matchEntire(url)?.let { m ->
                val ts = m.groupValues[2].toLongOrNull()
                if (ts != null && ts.toString() == m.groupValues[2]) {
                    writeByte(URL_TMPL_ART_DEDUP_HTTPS)
                    writeUtf8(m.groupValues[1])
                    writeVarLong(ts)
                    writeUtf8(m.groupValues[3])
                    return
                }
            }
            for (i in 1 until URL_PREFIXES.size) {
                val p = URL_PREFIXES[i]
                if (url.startsWith(p)) {
                    writeByte(i)
                    writeUtf8(url.substring(p.length))
                    return
                }
            }
            writeByte(0)
            writeUtf8(url)
        }

        fun writeRating(rating: String) {
            val code = ratingCodeOf(rating)
            writeByte(code)
            if (code == RATING_CUSTOM) writeUtf8(rating)
        }

        fun writeDeltaIntList(ids: List<Int>) {
            if (ids.isEmpty()) {
                writeVarInt(0)
                return
            }
            val sorted = ids.distinct().sorted()
            writeVarInt(sorted.size)
            var prev = 0
            for (id in sorted) {
                writeVarInt((id - prev).coerceAtLeast(0))
                prev = id
            }
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class ByteReader(private val data: ByteArray) {
        private var pos = 0

        fun readByte(): Int {
            if (pos >= data.size) return 0
            return data[pos++].toInt() and 0xFF
        }

        fun readVarInt(): Int {
            var result = 0
            var shift = 0
            while (pos < data.size && shift < 35) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readVarLong(): Long {
            var result = 0L
            var shift = 0
            while (pos < data.size && shift < 70) {
                val b = data[pos++].toLong() and 0xFFL
                result = result or ((b and 0x7FL) shl shift)
                if ((b and 0x80L) == 0L) return result
                shift += 7
            }
            return result
        }

        fun readUtf8(): String {
            val len = readVarInt()
            if (len <= 0 || pos >= data.size) return ""
            val safeLen = len.coerceAtMost(data.size - pos)
            val s = String(data, pos, safeLen, Charsets.UTF_8)
            pos += safeLen
            return s
        }

        fun readCompactUrl(): String {
            val prefixCode = readByte()
            return when (prefixCode) {
                URL_TMPL_THUMB_HTTPS -> {
                    val postId = readVarLong()
                    val tierCode = readByte()
                    val tier = if (tierCode == 0xFF) readVarInt() else THUMB_TIERS.getOrElse(tierCode) { 400 }
                    val ts = readVarLong()
                    val extCode = readByte()
                    val ext = if (extCode == 0xFF) readUtf8() else THUMB_EXTS.getOrElse(extCode) { "jpg" }
                    "https://t.furaffinity.net/$postId@$tier-$ts.$ext"
                }
                URL_TMPL_AVATAR_HTTPS -> {
                    val slug = readUtf8()
                    "https://a.furaffinity.net/$slug.gif"
                }
                URL_TMPL_ART_DEDUP_HTTPS -> {
                    val artist = readUtf8()
                    val ts = readVarLong()
                    val rest = readUtf8()
                    "https://d.furaffinity.net/art/$artist/$ts/$ts.${artist}_$rest"
                }
                0 -> readUtf8()
                else -> {
                    val suffix = readUtf8()
                    val prefix = URL_PREFIXES.getOrElse(prefixCode) { "" }
                    prefix + suffix
                }
            }
        }

        fun readRating(): String = ratingFromCode(readByte()) { readUtf8() }

        fun readDeltaIntList(): List<Int> {
            val count = readVarInt()
            if (count <= 0) return emptyList()
            val out = ArrayList<Int>(count.coerceAtMost(64))
            var acc = 0
            for (i in 0 until count) {
                if (pos >= data.size) break
                acc += readVarInt()
                out.add(acc)
            }
            return out
        }
    }
}
