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
 * High-compression binary codec for FurFlix's local history, card stats, and recommendation DB.
 *
 * Design goals:
 * - Zero Android framework dependencies (fully JVM unit-testable).
 * - String dictionary interning for highly repetitive FA fields (tags, artists, species, themes,
 *   categories, file types/extensions) so strings shrink to 1-2 byte varint IDs.
 * - FA CDN prefix codes strip 26-30 redundant URL bytes per thumbnail/full-image URL.
 * - Delta-encoded sorted varint ID arrays for tag lists (~1.2 bytes/tag vs ~15 bytes in JSON).
 * - Adaptive raw-Deflate wrapper (`nowrap = true`): compresses whenever smaller than raw binary,
 *   while leaving short already-tiny payloads uncompressed for zero-overhead decoding.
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
    private const val DEFLATE_MIN_BYTES = 40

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

    private const val RATING_EMPTY = 0
    private const val RATING_GENERAL = 1
    private const val RATING_MATURE = 2
    private const val RATING_ADULT = 3
    private const val RATING_CUSTOM = 4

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

    // ── Compression envelope ────────────────────────────────────────────────────────

    fun compressIfSmaller(raw: ByteArray): ByteArray {
        if (raw.size >= DEFLATE_MIN_BYTES) {
            val deflated = deflateRaw(raw)
            if (deflated.size + 1 < raw.size) {
                val out = ByteArray(deflated.size + 1)
                out[0] = WRAP_DEFLATE
                System.arraycopy(deflated, 0, out, 1, deflated.size)
                return out
            }
        }
        val out = ByteArray(raw.size + 1)
        out[0] = WRAP_RAW
        System.arraycopy(raw, 0, out, 1, raw.size)
        return out
    }

    fun decompress(wrapped: ByteArray): ByteArray {
        if (wrapped.isEmpty()) return ByteArray(0)
        return when (wrapped[0]) {
            WRAP_RAW -> wrapped.copyOfRange(1, wrapped.size)
            WRAP_DEFLATE -> inflateRaw(wrapped, 1, wrapped.size - 1)
            else -> ByteArray(0)
        }
    }

    fun deflateRaw(input: ByteArray, level: Int = Deflater.BEST_COMPRESSION): ByteArray {
        val deflater = Deflater(level, true)
        return try {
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

    fun inflateRaw(input: ByteArray, offset: Int = 0, length: Int = input.size - offset): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(input, offset, length)
            val out = ByteArrayOutputStream((length * 2).coerceAtLeast(64))
            val buf = ByteArray(1024)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    out.write(buf, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    // ── URL prefix helpers ──────────────────────────────────────────────────────────

    fun encodeCompactUrl(url: String): ByteArray {
        val w = ByteWriter(url.length.coerceAtLeast(8))
        w.writeCompactUrl(url)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCompactUrl(bytes: ByteArray): String {
        val raw = decompress(bytes)
        if (raw.isEmpty()) return ""
        return ByteReader(raw).readCompactUrl()
    }

    // ── CardStats payload ───────────────────────────────────────────────────────────

    fun encodeCardStats(stats: CardStats, interner: StringInterner): ByteArray {
        val w = ByteWriter(64)
        w.writeByte(1) // schema version 1
        w.writeVarInt(stats.views.coerceAtLeast(0))
        w.writeVarInt(stats.favorites.coerceAtLeast(0))
        w.writeVarInt(stats.comments.coerceAtLeast(0))
        // Store aspect ratio scaled by 1000 (0.001 precision, 1-2 bytes vs 4-10 bytes)
        val scaledRatio = if (stats.ratio.isFinite() && stats.ratio > 0f) {
            (stats.ratio * 1000f).roundToInt().coerceIn(1, 65535)
        } else 0
        w.writeVarInt(scaledRatio)
        w.writeVarInt(interner.intern(KIND_ARTIST_DISPLAY, stats.author))
        w.writeVarInt(interner.intern(KIND_ARTIST, stats.authorUsername))
        w.writeVarInt(interner.intern(KIND_FILE_TYPE, stats.fileType))
        w.writeVarInt(interner.intern(KIND_FILE_EXT, stats.fileExt))
        w.writeRating(stats.rating)
        w.writeCompactUrl(stats.thumbnailUrl)
        w.writeUtf8(stats.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeCardStats(
        bytes: ByteArray,
        visited: Boolean,
        favorited: Boolean,
        fetchedAt: Long,
        interner: StringInterner
    ): CardStats {
        val raw = decompress(bytes)
        if (raw.isEmpty()) return CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
        val r = ByteReader(raw)
        val version = r.readByte()
        if (version != 1) return CardStats(visited = visited, favorited = favorited, fetchedAt = fetchedAt)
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

    // ── RecommendationSeed payload ──────────────────────────────────────────────────

    fun encodeSeed(seed: RecommendationSeed, interner: StringInterner): ByteArray {
        val w = ByteWriter(64)
        w.writeByte(1) // schema v1
        w.writeByte(if (seed.engaged) 1 else 0)
        w.writeVarLong(seed.dwellMs.coerceAtLeast(0L))
        w.writeVarInt(seed.revisitCount.coerceAtLeast(0))
        w.writeVarInt(seed.bounceCount.coerceAtLeast(0))
        w.writeVarInt(interner.intern(KIND_ARTIST, seed.artist))
        w.writeVarInt(interner.intern(KIND_ARTIST_DISPLAY, seed.artistDisplay))
        w.writeVarInt(interner.intern(KIND_SPECIES, seed.species))
        w.writeVarInt(interner.intern(KIND_THEME, seed.theme))
        w.writeVarInt(interner.intern(KIND_CATEGORY, seed.category))
        w.writeVarInt(interner.intern(KIND_FILE_TYPE, seed.fileType))
        w.writeRating(seed.rating)
        w.writeDeltaIntList(seed.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } })
        w.writeUtf8(seed.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeSeed(
        bytes: ByteArray,
        sourceOrd: Int,
        submissionId: String?,
        interactedAtMs: Long,
        interner: StringInterner
    ): RecommendationSeed {
        val source = RecommendationSignalSource.entries.getOrElse(sourceOrd) { RecommendationSignalSource.HISTORY }
        val raw = decompress(bytes)
        if (raw.isEmpty()) {
            return RecommendationSeed(
                source = source,
                submissionId = submissionId,
                interactedAtMs = interactedAtMs.takeIf { it > 0L }
            )
        }
        val r = ByteReader(raw)
        val version = r.readByte()
        if (version != 1) {
            return RecommendationSeed(
                source = source,
                submissionId = submissionId,
                interactedAtMs = interactedAtMs.takeIf { it > 0L }
            )
        }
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
            revisitCount = revisitCount.coerceAtLeast(1),
            bounceCount = bounceCount,
            engaged = (flags and 1) != 0,
            fileType = fileType,
            rating = rating
        )
    }

    // ── ImpressionRecord payload ────────────────────────────────────────────────────

    fun encodeImpression(imp: ImpressionRecord, interner: StringInterner): ByteArray {
        val w = ByteWriter(24)
        w.writeByte(1)
        w.writeVarInt(interner.intern(KIND_ARTIST, imp.artist))
        w.writeDeltaIntList(imp.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } })
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeImpression(
        bytes: ByteArray,
        submissionId: String,
        count: Int,
        lastSeenAtMs: Long,
        clicked: Boolean,
        interner: StringInterner
    ): ImpressionRecord {
        val raw = decompress(bytes)
        if (raw.isEmpty()) {
            return ImpressionRecord(
                submissionId = submissionId,
                count = count,
                lastSeenAtMs = lastSeenAtMs,
                clicked = clicked
            )
        }
        val r = ByteReader(raw)
        if (r.readByte() != 1) {
            return ImpressionRecord(submissionId = submissionId, count = count, lastSeenAtMs = lastSeenAtMs, clicked = clicked)
        }
        val artist = interner.resolve(r.readVarInt())
        val tags = r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
        return ImpressionRecord(
            submissionId = submissionId,
            tags = tags,
            artist = artist,
            count = count,
            lastSeenAtMs = lastSeenAtMs,
            clicked = clicked
        )
    }

    // ── ActivitySessionEvent payload ────────────────────────────────────────────────

    fun encodeActivityEvent(event: ActivitySessionEvent, interner: StringInterner): ByteArray {
        val w = ByteWriter(48)
        w.writeByte(1)
        w.writeVarInt(interner.intern(KIND_ARTIST, event.artist))
        w.writeVarInt(interner.intern(KIND_ARTIST_DISPLAY, event.artistDisplay))
        w.writeVarInt(interner.intern(KIND_SPECIES, event.species))
        w.writeRating(event.rating)
        w.writeDeltaIntList(event.tags.mapNotNull { t -> t.takeIf { it.isNotEmpty() }?.let { interner.intern(KIND_TAG, it) } })
        w.writeUtf8(event.title)
        return compressIfSmaller(w.toByteArray())
    }

    fun decodeActivityEvent(
        bytes: ByteArray,
        tsMs: Long,
        dwellMs: Long,
        sourceOrd: Int,
        submissionId: String,
        interner: StringInterner
    ): ActivitySessionEvent {
        val source = RecommendationSignalSource.entries.getOrElse(sourceOrd) { RecommendationSignalSource.HISTORY }
        val raw = decompress(bytes)
        if (raw.isEmpty()) {
            return ActivitySessionEvent(tsMs = tsMs, dwellMs = dwellMs, source = source, submissionId = submissionId)
        }
        val r = ByteReader(raw)
        if (r.readByte() != 1) {
            return ActivitySessionEvent(tsMs = tsMs, dwellMs = dwellMs, source = source, submissionId = submissionId)
        }
        val artist = interner.resolve(r.readVarInt())
        val artistDisplay = interner.resolve(r.readVarInt())
        val species = interner.resolve(r.readVarInt())
        val rating = r.readRating()
        val tags = r.readDeltaIntList().mapNotNull { interner.resolve(it).takeIf { s -> s.isNotEmpty() } }
        val title = r.readUtf8()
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
            when {
                rating.isEmpty() -> writeByte(RATING_EMPTY)
                rating.equals("General", ignoreCase = true) -> writeByte(RATING_GENERAL)
                rating.equals("Mature", ignoreCase = true) -> writeByte(RATING_MATURE)
                rating.equals("Adult", ignoreCase = true) -> writeByte(RATING_ADULT)
                else -> {
                    writeByte(RATING_CUSTOM)
                    writeUtf8(rating)
                }
            }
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
            val suffix = readUtf8()
            if (prefixCode == 0) return suffix
            val prefix = URL_PREFIXES.getOrElse(prefixCode) { "" }
            return prefix + suffix
        }

        fun readRating(): String = when (readByte()) {
            RATING_EMPTY -> ""
            RATING_GENERAL -> "General"
            RATING_MATURE -> "Mature"
            RATING_ADULT -> "Adult"
            RATING_CUSTOM -> readUtf8()
            else -> ""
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
