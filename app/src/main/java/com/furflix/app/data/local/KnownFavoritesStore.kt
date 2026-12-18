package com.furflix.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.furflix.app.data.repository.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Lightweight persisted set of submission IDs known to be favorited by the active user.
 * Seeded from the user's own `/favorites/` pages, favorite toggles, and observed detail
 * fetches so gallery cards can show favorited state immediately without waiting for `/view/`.
 * Cleared on logout.
 */
class KnownFavoritesStore private constructor(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(String.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val persistMutex = Mutex()

    private val orderedIds = ArrayList<String>()
    private val _flow = MutableStateFlow<Set<String>>(emptySet())
    val flow: StateFlow<Set<String>> = _flow.asStateFlow()

    @Volatile
    private var lastSyncedAtMs: Long = 0L
    private var hydrated = false
    private var lastWrittenRaw: String? = null
    private var persistJob: Job? = null

    init {
        scope.launch {
            context.dataStore.data
                .map { prefs -> prefs[STORAGE_KEY] to (prefs[SYNCED_AT_KEY] ?: 0L) }
                .distinctUntilChanged()
                .collect { (raw, syncedAt) ->
                    val decoded = decode(raw)
                    synchronized(lock) {
                        if (syncedAt > lastSyncedAtMs) {
                            lastSyncedAtMs = syncedAt
                        }
                        if (!hydrated) {
                            hydrated = true
                            val merged = applyChanges(decoded, orderedIds, emptyList(), MAX_ENTRIES)
                            orderedIds.clear()
                            orderedIds.addAll(merged)
                            _flow.value = merged.toHashSet()
                        } else if (raw != lastWrittenRaw) {
                            orderedIds.clear()
                            orderedIds.addAll(decoded.take(MAX_ENTRIES))
                            _flow.value = orderedIds.toHashSet()
                        }
                    }
                }
        }
    }

    fun isStale(nowMs: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_SYNC_TTL_MS): Boolean {
        val synced = lastSyncedAtMs
        return synced <= 0L || nowMs - synced >= ttlMs
    }

    fun markAll(ids: Collection<String>, markSynced: Boolean = false) {
        if (ids.isEmpty() && !markSynced) return
        val now = if (markSynced) System.currentTimeMillis() else 0L
        var changed = false
        synchronized(lock) {
            if (markSynced && now > lastSyncedAtMs) {
                lastSyncedAtMs = now
                changed = true
            }
            if (ids.isNotEmpty()) {
                val next = applyChanges(orderedIds, added = ids, removed = emptyList(), limit = MAX_ENTRIES)
                if (next != orderedIds) {
                    orderedIds.clear()
                    orderedIds.addAll(next)
                    _flow.value = next.toHashSet()
                    changed = true
                }
            }
        }
        if (changed) schedulePersist(immediate = markSynced)
    }

    fun setFavorited(id: String, favorited: Boolean) {
        if (id.isBlank()) return
        val changed = synchronized(lock) {
            val next = if (favorited) {
                applyChanges(orderedIds, added = listOf(id), removed = emptyList(), limit = MAX_ENTRIES)
            } else {
                applyChanges(orderedIds, added = emptyList(), removed = listOf(id), limit = MAX_ENTRIES)
            }
            if (next != orderedIds) {
                orderedIds.clear()
                orderedIds.addAll(next)
                _flow.value = next.toHashSet()
                true
            } else {
                false
            }
        }
        if (changed) schedulePersist(immediate = true)
    }

    fun applyObservedStates(observed: Collection<Pair<String, Boolean>>) {
        if (observed.isEmpty()) return
        val added = ArrayList<String>()
        val removed = ArrayList<String>()
        for ((id, isFav) in observed) {
            if (id.isBlank()) continue
            if (isFav) added.add(id) else removed.add(id)
        }
        if (added.isEmpty() && removed.isEmpty()) return
        val changed = synchronized(lock) {
            val next = applyChanges(orderedIds, added = added, removed = removed, limit = MAX_ENTRIES)
            if (next != orderedIds) {
                orderedIds.clear()
                orderedIds.addAll(next)
                _flow.value = next.toHashSet()
                true
            } else {
                false
            }
        }
        if (changed) schedulePersist(immediate = false)
    }

    suspend fun clear() {
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = null
            orderedIds.clear()
            _flow.value = emptySet()
            lastSyncedAtMs = 0L
            lastWrittenRaw = null
            hydrated = true
        }
        persistMutex.withLock {
            context.dataStore.edit { prefs ->
                prefs.remove(STORAGE_KEY)
                prefs.remove(SYNCED_AT_KEY)
            }
        }
    }

    private fun schedulePersist(immediate: Boolean) {
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = scope.launch {
                if (!immediate) delay(PERSIST_DEBOUNCE_MS)
                persistMutex.withLock {
                    val (snapshot, syncedAt) = synchronized(lock) {
                        ArrayList(orderedIds) to lastSyncedAtMs
                    }
                    val encoded = if (snapshot.isEmpty()) "" else json.encodeToString(listSerializer, snapshot)
                    synchronized(lock) { lastWrittenRaw = encoded }
                    context.dataStore.edit { prefs ->
                        if (encoded.isEmpty()) prefs.remove(STORAGE_KEY) else prefs[STORAGE_KEY] = encoded
                        if (syncedAt > 0L) prefs[SYNCED_AT_KEY] = syncedAt else prefs.remove(SYNCED_AT_KEY)
                    }
                }
            }
        }
    }

    private fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching { json.decodeFromString(listSerializer, raw) }.getOrDefault(emptyList())
    }

    companion object {
        private val STORAGE_KEY = stringPreferencesKey("known_favorite_ids")
        private val SYNCED_AT_KEY = longPreferencesKey("known_favorite_synced_at")
        private const val PERSIST_DEBOUNCE_MS = 400L
        const val DEFAULT_SYNC_TTL_MS = 10L * 60 * 1000
        const val MAX_ENTRIES = 2000

        /** Moves newly added IDs to the head, drops removed IDs, and caps length at [limit]. */
        internal fun applyChanges(
            existing: List<String>,
            added: Collection<String>,
            removed: Collection<String>,
            limit: Int = MAX_ENTRIES
        ): List<String> {
            val removedSet = if (removed.isEmpty()) emptySet() else removed.toHashSet()
            val result = LinkedHashSet<String>(minOf(existing.size + added.size, limit))
            for (id in added) {
                if (id.isNotBlank() && id !in removedSet) {
                    result.add(id)
                    if (result.size >= limit) return result.toList()
                }
            }
            for (id in existing) {
                if (id.isNotBlank() && id !in removedSet) {
                    result.add(id)
                    if (result.size >= limit) return result.toList()
                }
            }
            return result.toList()
        }

        @Volatile
        private var INSTANCE: KnownFavoritesStore? = null

        fun getInstance(context: Context): KnownFavoritesStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: KnownFavoritesStore(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
