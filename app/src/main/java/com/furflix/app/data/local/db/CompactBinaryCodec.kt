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
 * Schema v3 high-density binary codec for FurFlix's local SQLite v3 database.
 *
 * Design highlights (destructive v3 clean break — zero legacy v1/v2 decode overhead):
 * - Zero Android framework dependencies (fully JVM unit-testable).
 * - 64-bit integer ROWID helpers (`submissionIdToKey`, `stableNegativeKey`, `stablePositiveKey`)
 *   and 4-byte epoch-second helpers (`msToEpochSec` / `epochSecToMs`).
 * - Bit-packed presence masks: zero/empty/default fields take 0 bytes; ratings pack directly into
 *   3 header bits; identical author/display names store a single interned varInt ID.
 * - Structured FA CDN URL template compression:
 *   - `t.furaffinity.net/<id>@<tier>-<ts>.<ext>` shrinks to ~6–9 bytes (omitting `<id>` when it
 *     equals the row's primary submissionId).
 *   - `a.furaffinity.net/<username>.gif` shrinks to **1 byte** when matching the row's usernameKey.
 *   - `d.furaffinity.net/art/<user>/<ts>/<ts>.<user>_*` and `/download/art/<user>/stories/...`
 *     deduplicate repeated username & timestamp segments before entropy coding.
 * - Curated FA preset dictionary Deflate (`WRAP_DEFLATE_DICT = 2`) with ThreadLocal reusable
 *   native `Deflater`/`Inflater` buffers plus [BatchDecoder] for zero-churn bulk hydration.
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

    private const val SCHEMA_V3 = 3

    private const val WRAP_RAW: Byte = 0
    private const val WRAP_DEFLATE: Byte = 1
    private const val WRAP_DEFLATE_DICT: Byte = 2
    private const val DEFLATE_DICT_MIN_BYTES = 20
    private const val DEFLATE_PLAIN_MIN_BYTES = 36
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
    private const val URL_TMPL_THUMB_SAME_ID = 9
    private const val URL_TMPL_AVATAR_HTTPS = 10
    private const val URL_TMPL_AVATAR_SAME_USER = 11
    private const val URL_TMPL_ART_DEDUP_HTTPS = 12
    private const val URL_TMPL_STORIES_DEDUP_HTTPS = 13

    private val THUMB_TIERS = intArrayOf(100, 200, 300, 400, 600, 800, 1200, 1600)
    private val THUMB_EXTS = arrayOf("jpg", "png", "gif", "webp", "jpeg")

    private val THUMB_HTTPS_REGEX = Regex("""^https://t\.furaffinity\.net/(\d+)@(\d+)-(\d+)\.([a-zA-Z0-9]+)$""")
    private val AVATAR_HTTPS_REGEX = Regex("""^https://a\.furaffinity\.net/([^/?#]+)\.gif$""")
    private val ART_DEDUP_HTTPS_REGEX = Regex("""^https://d\.furaffinity\.net/art/([^/]+)/(\d+)/\2\.\1_(.+)$""")
    private val STORIES_DEDUP_HTTPS_REGEX = Regex("""^https://d\.furaffinity\.net/download/art/([^/]+)/stories/(\d+)/(\d+)\.\1_(.+)$""")

    private const val RATING_EMPTY = 0
    private const val RATING_GENERAL = 1
    private const val RATING_MATURE = 2
    private const val RATING_ADULT = 3
    private const val RATING_CUSTOM = 4

    /** Static domain preset dictionary shared by `WRAP_DEFLATE_DICT` rows. */
    private val FA_PRESET_DICT: ByteArray = (
        "https://t.furaffinity.net/https://d.furaffinity.net/art/https://a.furaffinity.net/" +
            "https://d.furaffinity.net/download/art/https://www.furaffinity.net/view/" +
            ".jpg.png.gif.webp.txt.docx.pdf.odt.rtf.epub.mp3.mp4" +
            "Commission commission Sketch sketch Colored colored Finished finished " +
            "Artwork artwork Illustration illustration Portrait portrait Fanart fanart " +
            "Character character Sheet sheet Reference reference Adopt adopt YCH ych " +
            "Comic comic Page page Part part Chapter chapter Episode episode Story story Day " +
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

    private class CodecScratch {
        val deflater = Deflater(DEFAULT_DEFLATE_LEVEL, true)
        val inflater = Inflater(true)
        val ioBuf = ByteArray(1024)
    }

    private val threadScratch = ThreadLocal.withInitial { CodecScratch() }

    // ── v3 Integer Key & Epoch-Second Helpers ───────────────────────────────────────

    /** Maps a numeric FA submission ID to its exact positive Long ROWID; non-numeric falls back to negative FNV-1a. */
    fun submissionIdToKey(id: String): Long {
        val clean = id.trim()
        val parsed = clean.toLongOrNull()
        if (parsed != null && parsed > 0L) return parsed
        return stableNegativeKey("sub:$clean")
    }

    /** Deterministic negative 64-bit FNV-1a hash (guaranteed < 0 so it never collides with positive FA submission IDs). */
    fun stableNegativeKey(raw: String): Long {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (i in raw.indices) {
            h = h xor raw[i].code.toLong()
            h *= 1099511628211L
        }
        val neg = h or Long.MIN_VALUE
        return if (neg == Long.MIN_VALUE) -1L else neg
    }

    /** Deterministic non-negative 64-bit FNV-1a key for document progress & series cache ROWIDs. */
    fun stablePositiveKey(raw: String): Long {
        var h = -3750763034362895579L
        for (i in raw.indices) {
            h = h xor raw[i].code.toLong()
            h *= 1099511628211L
        }
        return h and Long.MAX_VALUE
    }

    fun msToEpochSec(ms: Long): Int =
        if (ms <= 0L) 0 else (ms / 1000L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    fun epochSecToMs(sec: Int): Long =
        if (sec <= 0) 0L else sec.toLong() * 1000L

    // ── String Interner & Batch Decoder ─────────────────────────────────────────────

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
            val dictDeflated = deflateWithScratch(raw, dict = FA_PRESET_DICT)
            if (dictDeflated.size < bestPayload.size) {
                bestWrap = WRAP_DEFLATE_DICT
                bestPayload = dictDeflated
            }
        }
        if (raw.size >= DEFLATE_PLAIN_MIN_BYTES) {
            val plainDeflated = deflateWithScratch(raw, dict = null)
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
        val scratch = threadScratch.get()!!
        return when (wrapped[0]) {
            WRAP_RAW -> wrapped.copyOfRange(1, wrapped.size)
            WRAP_DEFLATE -> inflateWith(scratch.inflater, scratch.ioBuf, wrapped, 1, wrapped.size - 1, useDict = false)
            WRAP_DEFLATE_DICT -> inflateWith(scratch.inflater, scratch.ioBuf, wrapped, 1, wrapped.size - 1, useDict = true)
            else -> ByteArray(0)
        }
    }

    private fun deflateWithScratch(input: ByteArray, dict: ByteArray?): ByteArray {
        val scratch = threadScratch.get()!!
        val deflater = scratch.deflater
        deflater.reset()
        if (dict != null) deflater.setDictionary(dict)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream((input.size / 2).coerceAtLeast(32))
        val buf = scratch.ioBuf
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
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

    fun encodeCompactUrl(url: String, knownPostId: Long = 0L, knownUserSlug: String = ""): ByteArray {
        val w = ByteWriter(url.length.coerceAtLeast(8))
        w.writeCompactUrl(url, knownPostId = knownPostId, knownUserSlug = knownUserSlug)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCompactUrl(
        bytes: ByteArray,
        decoder: BatchDecoder? = null,
        knownPostId: Long = 0L,
        knownUserSlug: String = ""
    ): String {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) return ""
        return ByteReader(raw).readCompactUrl(knownPostId = knownPostId, knownUserSlug = knownUserSlug)
    }

    // ── CardStats payload (Schema v3) ───────────────────────────────────────────────

    fun encodeCardStats(
        stats: CardStats,
        interner: StringInterner,
        knownSubmissionId: Long = 0L
    ): ByteArray {
        val w = ByteWriter(48)
        w.writeByte(SCHEMA_V3)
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
        if (stats.thumbnailUrl.isNotEmpty()) w.writeCompactUrl(stats.thumbnailUrl, knownPostId = knownSubmissionId)
        if (stats.title.isNotEmpty()) w.writeUtf8(stats.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCardStats(
        bytes: ByteArray,
        visited: Boolean,
        favorited: Boolean,
        fetchedAt: Long,
        interner: StringInterner,
        knownSubmissionId: Long = 0L,
        decoder: BatchDecoder? = null
    ): CardStats {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) return CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
        val r = ByteReader(raw)
        if (r.readByte() != SCHEMA_V3) {
            return CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
        }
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
        val thumbUrl = if ((flags and (1 shl 9)) != 0) r.readCompactUrl(knownPostId = knownSubmissionId) else ""
        val title = if ((flags and (1 shl 10)) != 0) r.readUtf8() else ""
        return CardStats(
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

    // ── UserVisit payload (Schema v3) ───────────────────────────────────────────────

    data class DecodedUserVisit(
        val username: String,
        val displayName: String,
        val avatarUrl: String
    )

    fun encodeUserVisit(
        usernameKey: String,
        username: String,
        displayName: String,
        avatarUrl: String
    ): ByteArray {
        val w = ByteWriter(32)
        w.writeByte(SCHEMA_V3)
        val sameUsername = username == usernameKey
        val sameDisplay = displayName.isEmpty() || displayName == username
        var flags = 0
        if (!sameUsername) flags = flags or 1
        if (!sameDisplay) flags = flags or 2
        if (avatarUrl.isNotEmpty()) flags = flags or 4
        w.writeByte(flags)
        if (!sameUsername) w.writeUtf8(username)
        if (!sameDisplay) w.writeUtf8(displayName)
        if (avatarUrl.isNotEmpty()) w.writeCompactUrl(avatarUrl, knownUserSlug = usernameKey)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeUserVisit(
        bytes: ByteArray,
        usernameKey: String,
        decoder: BatchDecoder? = null
    ): DecodedUserVisit {
        val raw = decoder?.decompress(bytes) ?: decompress(bytes)
        if (raw.isEmpty()) return DecodedUserVisit(usernameKey, usernameKey, "")
        val r = ByteReader(raw)
        if (r.readByte() != SCHEMA_V3) return DecodedUserVisit(usernameKey, usernameKey, "")
        val flags = r.readByte()
        val username = if ((flags and 1) != 0) r.readUtf8() else usernameKey
        val displayName = if ((flags and 2) != 0) r.readUtf8() else username
        val avatarUrl = if ((flags and 4) != 0) r.readCompactUrl(knownUserSlug = usernameKey) else ""
        return DecodedUserVisit(username = username, displayName = displayName, avatarUrl = avatarUrl)
    }

    // ── RecommendationSeed payload (Schema v3) ──────────────────────────────────────

    fun encodeSeed(seed: RecommendationSeed, interner: StringInterner): ByteArray {
        val w = ByteWriter(48)
        w.writeByte(SCHEMA_V3)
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
        if (r.readByte() != SCHEMA_V3) {
            return RecommendationSeed(
                source = source,
                submissionId = submissionId,
                interactedAtMs = interactedAtMs.takeIf { it > 0L }
            )
        }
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
        return RecommendationSeed(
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

    // ── ImpressionRecord payload (Schema v3) ────────────────────────────────────────

    fun encodeImpression(imp: ImpressionRecord, interner: StringInterner): ByteArray {
        val w = ByteWriter(20)
        w.writeByte(SCHEMA_V3)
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
        if (r.readByte() != SCHEMA_V3) {
            return ImpressionRecord(submissionId = submissionId, count = count, lastSeenAtMs = lastSeenAtMs, clicked = clicked)
        }
        val flags = r.readByte()
        val artist = if ((flags and 1) != 0) interner.resolve(r.readVarInt()) else ""
        val tags = if ((flags and 2) != 0) {
            r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
        } else emptyList()
        return ImpressionRecord(
            submissionId = submissionId,
            tags = tags,
            artist = artist,
            count = count,
            lastSeenAtMs = lastSeenAtMs,
            clicked = clicked
        )
    }

    // ── ActivitySessionEvent payload (Schema v3) ────────────────────────────────────

    fun encodeActivityEvent(event: ActivitySessionEvent, interner: StringInterner): ByteArray {
        val w = ByteWriter(36)
        w.writeByte(SCHEMA_V3)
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
        if (r.readByte() != SCHEMA_V3) {
            return ActivitySessionEvent(tsMs = tsMs, dwellMs = dwellMs, source = source, submissionId = submissionId)
        }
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
        return ActivitySessionEvent(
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

    // ── Comic/Story Series Cache payload (Schema v3) ────────────────────────────────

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
        w.writeByte(SCHEMA_V3)

        // Deduplicate common series author across all pages in header
        val primaryAuthor = record.pages.firstOrNull { it.author.isNotEmpty() }?.author.orEmpty()
        val primaryUser = record.pages.firstOrNull { it.authorUsername.isNotEmpty() }?.authorUsername.orEmpty()
        val primaryAuthorId = interner.intern(KIND_ARTIST_DISPLAY, primaryAuthor)
        val primarySameAuthor = primaryAuthor.isNotEmpty() && primaryAuthor == primaryUser
        val primaryUserId = if (primarySameAuthor) 0 else interner.intern(KIND_ARTIST, primaryUser)

        var headerFlags = 0
        if (record.isStorySeries) headerFlags = headerFlags or (1 shl 0)
        if (record.autoCorrectedCount > 0) headerFlags = headerFlags or (1 shl 1)
        if (!record.matchedFolderName.isNullOrEmpty()) headerFlags = headerFlags or (1 shl 2)
        if (primaryAuthorId != 0) headerFlags = headerFlags or (1 shl 3)
        if (primarySameAuthor) headerFlags = headerFlags or (1 shl 4)
        if (primaryUserId != 0) headerFlags = headerFlags or (1 shl 5)
        w.writeByte(headerFlags)
        w.writeUtf8(record.seriesTitle)
        if (record.autoCorrectedCount > 0) w.writeVarInt(record.autoCorrectedCount)
        if (!record.matchedFolderName.isNullOrEmpty()) w.writeUtf8(record.matchedFolderName)
        if (primaryAuthorId != 0) w.writeVarInt(primaryAuthorId)
        if (primaryUserId != 0) w.writeVarInt(primaryUserId)

        w.writeVarInt(record.pages.size)
        for (p in record.pages) {
            val numericId = p.id.toLongOrNull()?.takeIf { it > 0L && it.toString() == p.id }
            val usesPrimaryAuthor = p.author == primaryAuthor && p.authorUsername == primaryUser
            val authorId = if (usesPrimaryAuthor) 0 else interner.intern(KIND_ARTIST_DISPLAY, p.author)
            val sameAuthor = !usesPrimaryAuthor && p.author.isNotEmpty() && p.author == p.authorUsername
            val userId = if (usesPrimaryAuthor || sameAuthor) 0 else interner.intern(KIND_ARTIST, p.authorUsername)
            val typeId = interner.intern(KIND_FILE_TYPE, p.fileType)
            val extId = interner.intern(KIND_FILE_EXT, p.fileExt)
            val ratingCode = ratingCodeOf(p.rating)

            var pFlags = 0
            if (numericId != null) pFlags = pFlags or (1 shl 0)
            if (usesPrimaryAuthor) pFlags = pFlags or (1 shl 1)
            if (authorId != 0) pFlags = pFlags or (1 shl 2)
            if (sameAuthor) pFlags = pFlags or (1 shl 3)
            if (userId != 0) pFlags = pFlags or (1 shl 4)
            if (p.thumbnailUrl.isNotEmpty()) pFlags = pFlags or (1 shl 5)
            if (p.fullImageUrl.isNotEmpty()) pFlags = pFlags or (1 shl 6)
            if (typeId != 0) pFlags = pFlags or (1 shl 7)
            if (extId != 0) pFlags = pFlags or (1 shl 8)
            if (p.downloadUrl.isNotEmpty()) pFlags = pFlags or (1 shl 9)
            if (p.pageNumber != null) pFlags = pFlags or (1 shl 10)
            if (p.totalExpected != null) pFlags = pFlags or (1 shl 11)
            pFlags = pFlags or ((ratingCode and 0x7) shl 12)

            w.writeVarInt(pFlags)
            if (numericId != null) w.writeVarLong(numericId) else w.writeUtf8(p.id)
            w.writeUtf8(p.title)
            if (authorId != 0) w.writeVarInt(authorId)
            if (userId != 0) w.writeVarInt(userId)
            val knownId = numericId ?: 0L
            if (p.thumbnailUrl.isNotEmpty()) w.writeCompactUrl(p.thumbnailUrl, knownPostId = knownId)
            if (p.fullImageUrl.isNotEmpty()) w.writeCompactUrl(p.fullImageUrl, knownPostId = knownId)
            if (typeId != 0) w.writeVarInt(typeId)
            if (extId != 0) w.writeVarInt(extId)
            if (ratingCode == RATING_CUSTOM) w.writeUtf8(p.rating)
            if (p.downloadUrl.isNotEmpty()) w.writeCompactUrl(p.downloadUrl, knownPostId = knownId)
            if (p.pageNumber != null) w.writeVarInt(p.pageNumber.coerceAtLeast(0))
            if (p.totalExpected != null) w.writeVarInt(p.totalExpected.coerceAtLeast(0))
        }
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeSeriesCache(bytes: ByteArray, interner: StringInterner): CachedSeriesRecord? {
        val raw = decompress(bytes)
        if (raw.isEmpty()) return null
        val r = ByteReader(raw)
        if (r.readByte() != SCHEMA_V3) return null
        val headerFlags = r.readByte()
        val isStory = (headerFlags and (1 shl 0)) != 0
        val hasCorrected = (headerFlags and (1 shl 1)) != 0
        val hasFolder = (headerFlags and (1 shl 2)) != 0
        val hasPrimaryAuthor = (headerFlags and (1 shl 3)) != 0
        val primarySameAuthor = (headerFlags and (1 shl 4)) != 0
        val hasPrimaryUser = (headerFlags and (1 shl 5)) != 0

        val seriesTitle = r.readUtf8()
        val autoCorrected = if (hasCorrected) r.readVarInt() else 0
        val folderName = if (hasFolder) r.readUtf8().ifEmpty { null } else null
        val primaryAuthor = if (hasPrimaryAuthor) interner.resolve(r.readVarInt()) else ""
        val primaryUser = when {
            primarySameAuthor -> primaryAuthor
            hasPrimaryUser -> interner.resolve(r.readVarInt())
            else -> ""
        }

        val count = r.readVarInt().coerceIn(0, 1000)
        val pages = ArrayList<CachedSeriesPageRecord>(count)
        for (i in 0 until count) {
            val pFlags = r.readVarInt()
            val isNumericId = (pFlags and (1 shl 0)) != 0
            val numericId = if (isNumericId) r.readVarLong() else 0L
            val id = if (isNumericId) numericId.toString() else r.readUtf8()
            val title = r.readUtf8()
            val usesPrimaryAuthor = (pFlags and (1 shl 1)) != 0
            val author: String
            val authorUsername: String
            if (usesPrimaryAuthor) {
                author = primaryAuthor
                authorUsername = primaryUser
            } else {
                author = if ((pFlags and (1 shl 2)) != 0) interner.resolve(r.readVarInt()) else ""
                val sameAuthor = (pFlags and (1 shl 3)) != 0
                authorUsername = when {
                    sameAuthor -> author
                    (pFlags and (1 shl 4)) != 0 -> interner.resolve(r.readVarInt())
                    else -> ""
                }
            }
            val thumb = if ((pFlags and (1 shl 5)) != 0) r.readCompactUrl(knownPostId = numericId) else ""
            val full = if ((pFlags and (1 shl 6)) != 0) r.readCompactUrl(knownPostId = numericId) else ""
            val fileType = if ((pFlags and (1 shl 7)) != 0) interner.resolve(r.readVarInt()) else ""
            val fileExt = if ((pFlags and (1 shl 8)) != 0) interner.resolve(r.readVarInt()) else ""
            val ratingCode = (pFlags ushr 12) and 0x7
            val rating = ratingFromCode(ratingCode) { r.readUtf8() }
            val downloadUrl = if ((pFlags and (1 shl 9)) != 0) r.readCompactUrl(knownPostId = numericId) else ""
            val pageNumber = if ((pFlags and (1 shl 10)) != 0) r.readVarInt() else null
            val totalExpected = if ((pFlags and (1 shl 11)) != 0) r.readVarInt() else null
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

        fun writeCompactUrl(url: String, knownPostId: Long = 0L, knownUserSlug: String = "") {
            if (url.isEmpty()) {
                writeByte(0)
                writeVarInt(0)
                return
            }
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
                    if (knownPostId > 0L && postId == knownPostId) {
                        writeByte(URL_TMPL_THUMB_SAME_ID)
                    } else {
                        writeByte(URL_TMPL_THUMB_HTTPS)
                        writeVarLong(postId)
                    }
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
                val slug = m.groupValues[1]
                if (knownUserSlug.isNotEmpty() && slug == knownUserSlug) {
                    writeByte(URL_TMPL_AVATAR_SAME_USER)
                } else {
                    writeByte(URL_TMPL_AVATAR_HTTPS)
                    writeUtf8(slug)
                }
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
            STORIES_DEDUP_HTTPS_REGEX.matchEntire(url)?.let { m ->
                val dirTs = m.groupValues[2].toLongOrNull()
                val fileTs = m.groupValues[3].toLongOrNull()
                if (dirTs != null && fileTs != null &&
                    dirTs.toString() == m.groupValues[2] &&
                    fileTs.toString() == m.groupValues[3]
                ) {
                    writeByte(URL_TMPL_STORIES_DEDUP_HTTPS)
                    writeUtf8(m.groupValues[1])
                    writeVarLong(dirTs)
                    val sameTs = dirTs == fileTs
                    writeByte(if (sameTs) 1 else 0)
                    if (!sameTs) writeVarLong(fileTs)
                    writeUtf8(m.groupValues[4])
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

        fun readCompactUrl(knownPostId: Long = 0L, knownUserSlug: String = ""): String {
            val prefixCode = readByte()
            return when (prefixCode) {
                URL_TMPL_THUMB_HTTPS, URL_TMPL_THUMB_SAME_ID -> {
                    val postId = if (prefixCode == URL_TMPL_THUMB_SAME_ID) knownPostId else readVarLong()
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
                URL_TMPL_AVATAR_SAME_USER -> {
                    "https://a.furaffinity.net/$knownUserSlug.gif"
                }
                URL_TMPL_ART_DEDUP_HTTPS -> {
                    val artist = readUtf8()
                    val ts = readVarLong()
                    val rest = readUtf8()
                    "https://d.furaffinity.net/art/$artist/$ts/$ts.${artist}_$rest"
                }
                URL_TMPL_STORIES_DEDUP_HTTPS -> {
                    val artist = readUtf8()
                    val dirTs = readVarLong()
                    val sameTs = readByte() != 0
                    val fileTs = if (sameTs) dirTs else readVarLong()
                    val rest = readUtf8()
                    "https://d.furaffinity.net/download/art/$artist/stories/$dirTs/$fileTs.${artist}_$rest"
                }
                0 -> readUtf8()
                else -> {
                    val suffix = readUtf8()
                    val prefix = URL_PREFIXES.getOrElse(prefixCode) { "" }
                    prefix + suffix
                }
            }
        }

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
