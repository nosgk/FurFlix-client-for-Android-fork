package com.furflix.app.data.local.db

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe bidirectional in-memory cache over [StringDictDao].
 *
 * All dictionary entries load once into RAM (~30 KB per 1,000 unique tags/artists) so every
 * row decode resolves interned integer IDs in O(1) with zero SQL joins, and repeat writes
 * avoid SQLite round-trips entirely.
 */
class DbStringInterner private constructor(
    private val dao: StringDictDao
) : CompactBinaryCodec.StringInterner {

    private val loadLock = Any()
    @Volatile
    private var loaded = false

    private val idToValue = ConcurrentHashMap<Int, String>(512)
    private val kindValueToId = ConcurrentHashMap<Int, ConcurrentHashMap<String, Int>>(16)

    fun ensureLoaded() {
        if (loaded) return
        // Read outside loadLock or load once: SQLite reads are safe under WAL and never nest
        // inside a write lock, avoiding lock-order inversion with Room transactions.
        val all = runCatching { dao.getAllSync() }.getOrDefault(emptyList())
        synchronized(loadLock) {
            if (loaded) return
            for (row in all) {
                idToValue[row.id] = row.value
                kindValueToId.computeIfAbsent(row.kind) { ConcurrentHashMap() }[row.value] = row.id
            }
            loaded = true
        }
    }

    override fun intern(kind: Int, value: String): Int {
        if (value.isEmpty()) return 0
        ensureLoaded()
        val bucket = kindValueToId.computeIfAbsent(kind) { ConcurrentHashMap() }
        bucket[value]?.let { return it }

        // Never hold a JVM monitor across SQLite I/O: SQLite UNIQUE(kind, value) resolves races
        // atomically and prevents AB-BA deadlocks when called inside vs outside Room transactions.
        val inserted = dao.insertIgnoreSync(StringDictEntity(kind = kind, value = value))
        val resolvedId = if (inserted > 0L) {
            inserted.toInt()
        } else {
            dao.findIdSync(kind, value) ?: return 0
        }
        val existing = bucket.putIfAbsent(value, resolvedId)
        val canonicalId = existing ?: resolvedId
        idToValue.putIfAbsent(canonicalId, value)
        return canonicalId
    }

    override fun resolve(id: Int): String {
        if (id <= 0) return ""
        ensureLoaded()
        idToValue[id]?.let { return it }
        // Rare fallback if another thread inserted after initial load before cache update
        val fresh = runCatching { dao.getAllSync() }.getOrDefault(emptyList())
        for (row in fresh) {
            idToValue.putIfAbsent(row.id, row.value)
            kindValueToId.computeIfAbsent(row.kind) { ConcurrentHashMap() }.putIfAbsent(row.value, row.id)
        }
        return idToValue[id].orEmpty()
    }

    fun resetMemoryCache() {
        synchronized(loadLock) {
            idToValue.clear()
            kindValueToId.clear()
            loaded = false
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: DbStringInterner? = null

        fun getInstance(context: Context): DbStringInterner =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: DbStringInterner(
                    FurFlixHistoryDatabase.getInstance(context).stringDictDao()
                ).also { INSTANCE = it }
            }
    }
}
