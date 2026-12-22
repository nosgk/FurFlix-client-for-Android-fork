package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.local.db.UserVisitEntity
import com.furflix.app.data.log.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * v3 「浏览历史 → 用户」栏目 & 关注列表「最近查看」排序底座：
 * - 单列二进制紧凑存储 username / displayName / 1 字节同源头像模板 + 4 字节 epoch 秒；
 * - 暴露 [lastViewedMapFlow]（canonical username -> visitedAt ms）供关注列表 O(1) 排序。
 */
@Serializable
data class UserVisitRecord(
    val username: String,
    val displayName: String = "",
    val avatarUrl: String = "",
    val visitedAt: Long = 0L
)

class UserVisitCache private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val db = FurFlixHistoryDatabase.getInstance(appContext)
    private val dao = db.userVisitDao()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val hydrated = CompletableDeferred<Unit>()

    private val _records = MutableStateFlow<List<UserVisitRecord>>(emptyList())
    val flow: Flow<List<UserVisitRecord>> = _records.asStateFlow()

    private val _lastViewedMap = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** 小写用户名 -> 最近查看时间戳（epoch ms），供关注列表按「最近查看」实时排序。 */
    val lastViewedMapFlow: StateFlow<Map<String, Long>> = _lastViewedMap.asStateFlow()

    init {
        scope.launch {
            runCatching { hydrateFromDb() }
                .onFailure { e ->
                    AppLog.warning("UserVisitCache", "DB hydration failed: ${e.javaClass.simpleName}")
                }
            hydrated.complete(Unit)
        }
    }

    private suspend fun hydrateFromDb() {
        mutex.withLock {
            val rows = dao.getAllOrderedSync()
            val list = ArrayList<UserVisitRecord>(rows.size)
            CompactBinaryCodec.withBatchDecoder { decoder ->
                for (row in rows) {
                    val decoded = CompactBinaryCodec.decodeUserVisit(row.payload, row.usernameKey, decoder)
                    list.add(
                        UserVisitRecord(
                            username = decoded.username,
                            displayName = decoded.displayName,
                            avatarUrl = decoded.avatarUrl,
                            visitedAt = CompactBinaryCodec.epochSecToMs(row.visitedSec)
                        )
                    )
                }
            }
            publishLocked(list)
        }
    }

    private fun publishLocked(list: List<UserVisitRecord>) {
        _records.value = list
        val map = HashMap<String, Long>(list.size)
        for (rec in list) {
            val key = canonicalKey(rec.username)
            if (key.isNotEmpty()) {
                val prev = map[key]
                if (prev == null || rec.visitedAt > prev) {
                    map[key] = rec.visitedAt
                }
            }
        }
        _lastViewedMap.value = map
    }

    private fun toEntity(key: String, rec: UserVisitRecord): UserVisitEntity = UserVisitEntity(
        usernameKey = key,
        visitedSec = CompactBinaryCodec.msToEpochSec(rec.visitedAt),
        payload = CompactBinaryCodec.encodeUserVisit(
            usernameKey = key,
            username = rec.username,
            displayName = rec.displayName,
            avatarUrl = rec.avatarUrl
        )
    )

    /** 记一笔并顶到最前；同名（忽略大小写）去重，无条目数量上限。 */
    suspend fun put(username: String, displayName: String, avatarUrl: String) {
        val clean = username.trim()
        val key = canonicalKey(clean)
        if (key.isEmpty()) return
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(8_000L) { hydrated.await() }
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val record = UserVisitRecord(
                    username = clean,
                    displayName = displayName,
                    avatarUrl = avatarUrl,
                    visitedAt = System.currentTimeMillis()
                )
                runCatching { dao.upsertSync(toEntity(key, record)) }
                val rest = _records.value.filterNot { canonicalKey(it.username) == key }
                publishLocked(listOf(record) + rest)
            }
        }
    }

    /** 长按删除单条（忽略大小写）。 */
    suspend fun remove(username: String) {
        val key = canonicalKey(username)
        if (key.isEmpty()) return
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(8_000L) { hydrated.await() }
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching { dao.deleteByKeySync(key) }
                publishLocked(_records.value.filterNot { canonicalKey(it.username) == key })
            }
        }
    }

    suspend fun clear() {
        if (!hydrated.isCompleted) kotlinx.coroutines.withTimeoutOrNull(8_000L) { hydrated.await() }
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    dao.deleteAllSync()
                    db.reclaimSpace()
                }
                publishLocked(emptyList())
            }
        }
    }

    companion object {
        /** 历史常量兼容保留；运行时已切换 Room v3 无上限存储。 */
        const val MAX_ENTRIES = Int.MAX_VALUE

        fun canonicalKey(username: String): String =
            username.trim().lowercase(Locale.ROOT)

        @Volatile
        private var INSTANCE: UserVisitCache? = null

        fun getInstance(context: Context): UserVisitCache {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: UserVisitCache(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
