package com.furflix.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.repository.dataStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 已看帖子的统计缓存：全部条目放 furflix_prefs 的单键（JSON 对象，插入序 =
 * 新旧序），put 时 LRU 上限淘汰；坏 JSON 视为空缓存重来。
 * 选型与翻译缓存一致：blob 型缓存不值得为它引入 Room。
 * 纯逻辑收敛在 [upsert]，便于无 Android 依赖的单测。
 */
class CardStatsCache private constructor(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), CardStats.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()
    private val persistMutex = Mutex()
    private val _state = MutableStateFlow<Map<String, CardStats>>(emptyMap())
    private val hydrated = CompletableDeferred<Unit>()
    private var lastRaw: String? = null
    private var hasLastRaw = false
    private var lastWrittenRaw: String? = null
    private var persistJob: Job? = null

    init {
        scope.launch {
            context.dataStore.data
                .map { prefs -> prefs[STORAGE_KEY] }
                .distinctUntilChanged()
                .collect { raw ->
                    val decoded = decode(raw)
                    synchronized(cacheLock) {
                        if (!hasLastRaw) {
                            hasLastRaw = true
                            lastRaw = raw
                            _state.value = if (_state.value.isNotEmpty()) {
                                upsertAll(decoded, _state.value)
                            } else {
                                decoded
                            }
                        } else if (raw != lastWrittenRaw && raw != lastRaw) {
                            lastRaw = raw
                            _state.value = decoded
                        } else {
                            lastRaw = raw
                        }
                    }
                    hydrated.complete(Unit)
                }
        }
    }

    /** 内存热流：仅在 [STORAGE_KEY] 真实变化时解码，避免其它偏好写入触发全表反序列化。 */
    val flow: Flow<Map<String, CardStats>> = _state.asStateFlow()

    /** 一次性快照（统计预热入口用于 TTL/visited 判定，首次加载后直接命中内存）。 */
    suspend fun snapshot(): Map<String, CardStats> {
        if (!hydrated.isCompleted) hydrated.await()
        return _state.value
    }

    suspend fun put(id: String, stats: CardStats) {
        if (!hydrated.isCompleted) hydrated.await()
        synchronized(cacheLock) {
            _state.value = upsert(_state.value, id, stats)
            persistJob?.cancel()
            persistJob = null
        }
        persistLatest()
    }

    /**
     * 批量写入：立即更新内存态让卡片零延迟刷新，磁盘落盘合并为单次 JSON 序列化。
     * [preserveVisited] 仅预热链路开启：回填（visited=false）撞上真实到访历史
     * （visited=true）时保留标记只更新计数；显式写 visited 的调用方
     * （如移除浏览历史）必须保持默认关，否则写 false 会被静默吞掉。
     */
    suspend fun putAll(entries: Map<String, CardStats>, preserveVisited: Boolean = false) {
        if (entries.isEmpty()) return
        if (!hydrated.isCompleted) hydrated.await()
        synchronized(cacheLock) {
            _state.value = upsertAll(_state.value, entries, preserveVisited = preserveVisited)
            if (preserveVisited) {
                persistJob?.cancel()
                persistJob = scope.launch {
                    delay(PERSIST_DEBOUNCE_MS)
                    persistLatest()
                }
            } else {
                persistJob?.cancel()
                persistJob = null
            }
        }
        if (!preserveVisited) {
            persistLatest()
        }
    }

    private suspend fun persistLatest() {
        persistMutex.withLock {
            val current = _state.value
            val encoded = if (current.isEmpty()) "" else json.encodeToString(mapSerializer, current)
            synchronized(cacheLock) {
                if (encoded == lastWrittenRaw) return
                lastWrittenRaw = encoded
            }
            context.dataStore.edit { prefs ->
                if (encoded.isEmpty()) prefs.remove(STORAGE_KEY) else prefs[STORAGE_KEY] = encoded
            }
        }
    }

    suspend fun clear() {
        synchronized(cacheLock) {
            persistJob?.cancel()
            persistJob = null
            _state.value = emptyMap()
            lastRaw = null
            lastWrittenRaw = ""
            hasLastRaw = true
        }
        hydrated.complete(Unit)
        persistMutex.withLock {
            context.dataStore.edit { prefs ->
                prefs.remove(STORAGE_KEY)
            }
        }
    }

    private fun decode(raw: String?): Map<String, CardStats> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return try {
            json.decodeFromString(mapSerializer, raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    companion object {
        private val STORAGE_KEY = stringPreferencesKey("card_stats")
        private const val PERSIST_DEBOUNCE_MS = 350L

        /**
         * 800 条 ≈ 单键 ~60KB，对 DataStore 足够轻。统计预热全面铺开后条目流速
         * 远高于从前，靠下面的"预热条目先淘汰"策略保护 visited 历史条目。
         */
        const val MAX_ENTRIES = 800

    /** 命中即挪到末尾（最新）；超限优先淘汰未到访的预热条目，visited 历史最后淘汰 */
    fun upsert(
        existing: Map<String, CardStats>,
        id: String,
        stats: CardStats,
        limit: Int = MAX_ENTRIES
    ): Map<String, CardStats> = upsertAll(existing, mapOf(id to stats), limit)

    /**
     * 批量版 upsert：逐条沿用 [upsert] 的"命中即最新 + 未到访先淘汰"次序。
     * [preserveVisited] 语义见 [putAll]：开启时预热回填（visited=false）覆盖
     * 到访历史（visited=true）会保留 visited 标记、只更新计数——预热数据比
     * 到访时点更新，但不能因此把帖子挤出浏览历史。
     */
    fun upsertAll(
        existing: Map<String, CardStats>,
        entries: Map<String, CardStats>,
        limit: Int = MAX_ENTRIES,
        preserveVisited: Boolean = false
    ): Map<String, CardStats> {
        if (entries.isEmpty()) return existing
        val ordered = LinkedHashMap(existing)
        for ((id, incoming) in entries) {
            val merged = if (preserveVisited && !incoming.visited) {
                ordered[id]?.takeIf { it.visited }?.let { incoming.copy(visited = true) } ?: incoming
            } else {
                incoming
            }
            ordered.remove(id)
            ordered[id] = merged
        }
        while (ordered.size > limit) {
            val victim = ordered.entries.firstOrNull { !it.value.visited }?.key
                ?: ordered.keys.firstOrNull()
                ?: break
            ordered.remove(victim)
        }
        return ordered
    }

        @Volatile
        private var INSTANCE: CardStatsCache? = null

        fun getInstance(context: Context): CardStatsCache {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CardStatsCache(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
