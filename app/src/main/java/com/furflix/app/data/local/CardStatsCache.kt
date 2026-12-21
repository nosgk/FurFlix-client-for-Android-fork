package com.furflix.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.DbStringInterner
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.local.db.StorageBudgetManager
import com.furflix.app.data.local.db.SubmissionStatsEntity
import com.furflix.app.data.log.AppLog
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 已看帖子的浏览历史与卡片统计仓：
 * - 升级为专用 Room + 字典驻留 + 紧凑二进制压缩数据库（[FurFlixHistoryDatabase]），
 *   取消原先 800 条固定上限，容量无限，统一受「存储 → 本地缓存上限」管理；
 * - 增量按行落盘，不再每次改写整个 DataStore JSON；首次启动自动无损迁移旧 DataStore 数据；
 * - 纯逻辑保留在 [upsert]/[upsertAll] 供无 Android 依赖的 JVM 单测直接覆盖。
 */
class CardStatsCache private constructor(private val context: Context) {

    private val appContext = context.applicationContext
    private val db = FurFlixHistoryDatabase.getInstance(appContext)
    private val dao = db.submissionStatsDao()
    private val interner = DbStringInterner.getInstance(appContext)

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), CardStats.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()
    private val persistMutex = Mutex()
    private val _state = MutableStateFlow<Map<String, CardStats>>(emptyMap())
    private val hydrated = CompletableDeferred<Unit>()
    private val pendingWriteIds = LinkedHashSet<String>()
    private var lastSeqMs = 0L
    private var persistJob: Job? = null

    init {
        scope.launch {
            runCatching {
                hydrateAndMigrateFromLegacy()
            }.onFailure { e ->
                AppLog.warning("CardStatsCache", "DB hydration failed: ${e.javaClass.simpleName}")
            }
            hydrated.complete(Unit)
        }
    }

    private suspend fun hydrateAndMigrateFromLegacy() {
        interner.ensureLoaded()
        val existingRows = dao.getAllOrderedSync()
        val loaded = LinkedHashMap<String, CardStats>(existingRows.size + 64)
        var maxUpdated = 0L
        CompactBinaryCodec.withBatchDecoder { decoder ->
            for (row in existingRows) {
                if (row.updatedAt > maxUpdated) maxUpdated = row.updatedAt
                loaded[row.submissionId] = CompactBinaryCodec.decodeCardStats(
                    bytes = row.payload,
                    visited = row.visited != 0,
                    favorited = row.favorited != 0,
                    fetchedAt = row.fetchedAt,
                    interner = interner,
                    decoder = decoder
                )
            }
        }

        // One-time lossless migration from legacy furflix_prefs DataStore JSON
        val legacyRaw = runCatching { appContext.dataStore.data.first()[STORAGE_KEY] }.getOrNull()
        if (!legacyRaw.isNullOrEmpty()) {
            val legacyMap = decodeLegacy(legacyRaw)
            if (legacyMap.isNotEmpty()) {
                val baseTs = maxOf(System.currentTimeMillis() - legacyMap.size.toLong(), maxUpdated + 1L)
                val migratedEntities = ArrayList<SubmissionStatsEntity>(legacyMap.size)
                var idx = 0L
                for ((id, stats) in legacyMap) {
                    if (id.isBlank()) continue
                    if (!loaded.containsKey(id)) {
                        loaded[id] = stats
                        val ts = baseTs + idx++
                        if (ts > maxUpdated) maxUpdated = ts
                        migratedEntities.add(toEntity(id, stats, ts))
                    }
                }
                if (migratedEntities.isNotEmpty()) {
                    db.runInTransaction { dao.upsertAllSync(migratedEntities) }
                    AppLog.info("CardStatsCache", "Migrated ${migratedEntities.size} legacy card_stats into Room DB")
                }
            }
            runCatching {
                appContext.dataStore.edit { prefs -> prefs.remove(STORAGE_KEY) }
            }
        }

        synchronized(cacheLock) {
            lastSeqMs = maxOf(lastSeqMs, maxUpdated)
            _state.value = if (_state.value.isNotEmpty()) {
                upsertAll(loaded, _state.value, limit = UNLIMITED)
            } else {
                loaded
            }
        }
    }

    private fun nextSeqMs(): Long {
        val now = System.currentTimeMillis()
        lastSeqMs = if (now > lastSeqMs) now else lastSeqMs + 1L
        return lastSeqMs
    }

    private fun toEntity(id: String, stats: CardStats, updatedAt: Long): SubmissionStatsEntity =
        SubmissionStatsEntity(
            submissionId = id,
            visited = if (stats.visited) 1 else 0,
            favorited = if (stats.favorited) 1 else 0,
            fetchedAt = stats.fetchedAt,
            updatedAt = updatedAt,
            payload = CompactBinaryCodec.encodeCardStats(stats, interner)
        )

    /** 内存热流：由专用 Room DB 初始化，增量变更零全量反序列化。 */
    val flow: Flow<Map<String, CardStats>> = _state.asStateFlow()

    /** 一次性快照（统计预热入口用于 TTL/visited 判定，首次加载后直接命中内存）。 */
    suspend fun snapshot(): Map<String, CardStats> {
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(HYDRATE_TIMEOUT_MS) { hydrated.await() }
        return _state.value
    }

    suspend fun put(id: String, stats: CardStats) {
        if (id.isBlank()) return
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(HYDRATE_TIMEOUT_MS) { hydrated.await() }
        synchronized(cacheLock) {
            _state.value = upsert(_state.value, id, stats, limit = UNLIMITED)
            pendingWriteIds.remove(id)
            pendingWriteIds.add(id)
            persistJob?.cancel()
            persistJob = null
        }
        flushPendingWrites()
    }

    /**
     * 批量写入：立即更新内存态让卡片零延迟刷新，仅将本次变动行批量写入 SQLite。
     */
    suspend fun putAll(entries: Map<String, CardStats>, preserveVisited: Boolean = false) {
        if (entries.isEmpty()) return
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(HYDRATE_TIMEOUT_MS) { hydrated.await() }
        synchronized(cacheLock) {
            _state.value = upsertAll(
                _state.value,
                entries,
                limit = UNLIMITED,
                preserveVisited = preserveVisited
            )
            for (id in entries.keys) {
                if (id.isNotBlank()) {
                    pendingWriteIds.remove(id)
                    pendingWriteIds.add(id)
                }
            }
            if (preserveVisited) {
                persistJob?.cancel()
                persistJob = scope.launch {
                    delay(PERSIST_DEBOUNCE_MS)
                    flushPendingWrites()
                }
            } else {
                persistJob?.cancel()
                persistJob = null
            }
        }
        if (!preserveVisited) {
            flushPendingWrites()
        }
    }

    private suspend fun flushPendingWrites() {
        var persistedAny = false
        withContext(Dispatchers.IO) {
            persistMutex.withLock {
                val batch: List<Pair<String, CardStats>> = synchronized(cacheLock) {
                    if (pendingWriteIds.isEmpty()) return@withLock
                    val cur = _state.value
                    val list = pendingWriteIds.mapNotNull { id -> cur[id]?.let { id to it } }
                    pendingWriteIds.clear()
                    list
                }
                if (batch.isEmpty()) return@withLock
                runCatching {
                    val entities = batch.map { (id, stats) -> toEntity(id, stats, nextSeqMs()) }
                    db.runInTransaction { dao.upsertAllSync(entities) }
                    persistedAny = true
                }.onFailure { e ->
                    AppLog.warning("CardStatsCache", "Failed to persist stats batch: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
        // Must run AFTER releasing persistMutex: StorageBudgetManager may trigger reloadFromDatabase()
        // which acquires persistMutex; nesting them caused a permanent reentrant Mutex deadlock.
        if (persistedAny) {
            StorageBudgetManager.scheduleBudgetCheck(appContext)
        }
    }

    suspend fun reloadFromDatabase() = withContext(Dispatchers.IO) {
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(HYDRATE_TIMEOUT_MS) { hydrated.await() }
        persistMutex.withLock {
            interner.ensureLoaded()
            val rows = dao.getAllOrderedSync()
            val reloaded = LinkedHashMap<String, CardStats>(rows.size + 16)
            CompactBinaryCodec.withBatchDecoder { decoder ->
                for (row in rows) {
                    reloaded[row.submissionId] = CompactBinaryCodec.decodeCardStats(
                        bytes = row.payload,
                        visited = row.visited != 0,
                        favorited = row.favorited != 0,
                        fetchedAt = row.fetchedAt,
                        interner = interner,
                        decoder = decoder
                    )
                }
            }
            synchronized(cacheLock) {
                _state.value = reloaded
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(cacheLock) {
            persistJob?.cancel()
            persistJob = null
            pendingWriteIds.clear()
            _state.value = emptyMap()
        }
        hydrated.complete(Unit)
        persistMutex.withLock {
            runCatching {
                dao.deleteAllSync()
                db.reclaimSpace()
            }
            runCatching {
                appContext.dataStore.edit { prefs -> prefs.remove(STORAGE_KEY) }
            }
        }
    }

    private fun decodeLegacy(raw: String?): Map<String, CardStats> {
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
        private const val HYDRATE_TIMEOUT_MS = 8_000L

        /** 保留给既有单测默认参数；运行时使用 [UNLIMITED] 并由本地缓存上限统一管理。 */
        const val MAX_ENTRIES = 800
        const val UNLIMITED = Int.MAX_VALUE

        /** 命中即挪到末尾（最新）；超限优先淘汰未到访的预热条目，visited 历史最后淘汰 */
        fun upsert(
            existing: Map<String, CardStats>,
            id: String,
            stats: CardStats,
            limit: Int = MAX_ENTRIES
        ): Map<String, CardStats> = upsertAll(existing, mapOf(id to stats), limit)

        /**
         * 批量版 upsert：逐条沿用 [upsert] 的"命中即最新 + 未到访先淘汰"次序。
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
