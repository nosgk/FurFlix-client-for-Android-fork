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

    private val lock = Any()
    @Volatile
    private var loaded = false

    private val idToValue = ConcurrentHashMap<Int, String>(512)
    private val kindValueToId = HashMap<Long, MutableMap<String, Int>>(16)

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val all = dao.getAllSync()
            for (row in all) {
                idToValue[row.id] = row.value
                kindValueToId.getOrPut(row.kind.toLong()) { HashMap() }[row.value] = row.id
            }
            loaded = true
        }
    }

    override fun intern(kind: Int, value: String): Int {
        if (value.isEmpty()) return 0
        ensureLoaded()
        synchronized(lock) {
            val bucket = kindValueToId.getOrPut(kind.toLong()) { HashMap() }
            bucket[value]?.let { return it }
            val inserted = dao.insertIgnoreSync(StringDictEntity(kind = kind, value = value))
            val resolvedId = if (inserted > 0L) {
                inserted.toInt()
            } else {
                dao.findIdSync(kind, value) ?: return 0
            }
            bucket[value] = resolvedId
            idToValue[resolvedId] = value
            return resolvedId
        }
    }

    override fun resolve(id: Int): String {
        if (id <= 0) return ""
        ensureLoaded()
        return idToValue[id].orEmpty()
    }

    fun resetMemoryCache() {
        synchronized(lock) {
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
