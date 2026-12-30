package com.furay.app.data.local

import android.content.Context
import android.util.LruCache
import com.furay.app.data.local.db.CompactBinaryCodec
import com.furay.app.data.local.db.FurayHistoryDatabase
import com.furay.app.data.local.db.HeroUrlEntity
import com.furay.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 跨视图原图缓存复用登记表（内存 + v3 Room ROWID 持久化 + Coil 磁盘缓存探测）：
 */
object HeroUpgradeRegistry {
    private const val MAX_MEM_ENTRIES = 2048
    private const val MAX_DISK_PRESENCE_ENTRIES = 4096
    private const val MAX_DB_ENTRIES = 8192

    private val heroes = LruCache<String, String>(MAX_MEM_ENTRIES)
    private val diskPresence = LruCache<String, Boolean>(MAX_DISK_PRESENCE_ENTRIES)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var dbLoaded = false

    private val _version = MutableStateFlow(0L)
    /** 登记表版本号：每次成功登记或磁盘状态刷新时自增，供画廊卡片订阅以触发重查。 */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        if (appContext == null) appContext = app
        if (dbLoaded) return
        synchronized(this) {
            if (dbLoaded) return
            dbLoaded = true
        }
        ioScope.launch {
            runCatching {
                val rows = FurayHistoryDatabase.getInstance(app).heroUrlDao().getRecentSync(MAX_MEM_ENTRIES)
                if (rows.isNotEmpty()) {
                    CompactBinaryCodec.withBatchDecoder { decoder ->
                        rows.asReversed().forEach { row ->
                            val decodedUrl = CompactBinaryCodec.decodeCompactUrl(
                                row.urlBlob,
                                decoder = decoder,
                                knownPostId = row.submissionId
                            )
                            if (row.submissionId > 0L && decodedUrl.isNotBlank()) {
                                heroes.put(row.submissionId.toString(), decodedUrl)
                            }
                        }
                    }
                    _version.value++
                }
            }
        }
    }

    fun record(postId: String, fullUrl: String, context: Context? = null) {
        val cleanId = postId.trim()
        val cleanUrl = fullUrl.substringBefore('#').trim()
        if (cleanId.isBlank() || cleanUrl.isBlank()) return
        // GIF 原图不登记——列表卡解码动图会拖垮网格内存
        if (cleanUrl.substringBefore('?').endsWith(".gif", ignoreCase = true)) return

        context?.applicationContext?.let { if (appContext == null) appContext = it }
        heroes.put(cleanId, cleanUrl)
        diskPresence.put(cleanUrl, true)
        _version.value++

        val ctx = appContext ?: return
        val keyId = CompactBinaryCodec.submissionIdToKey(cleanId)
        ioScope.launch {
            runCatching {
                val dao = FurayHistoryDatabase.getInstance(ctx).heroUrlDao()
                dao.upsertSync(
                    HeroUrlEntity(
                        submissionId = keyId,
                        urlBlob = CompactBinaryCodec.encodeCompactUrl(cleanUrl, knownPostId = keyId),
                        updatedSec = CompactBinaryCodec.msToEpochSec(System.currentTimeMillis())
                    )
                )
                val count = dao.countSync()
                if (count > MAX_DB_ENTRIES) {
                    dao.deleteOldestSync(count - MAX_DB_ENTRIES + 256)
                }
            }
        }
    }

    fun lookup(postId: String): String? =
        postId.takeIf { it.isNotBlank() }?.let { heroes.get(it) }

    fun peekCachedAvailability(context: Context, fullUrl: String): Boolean? {
        val clean = fullUrl.substringBefore('#')
        if (clean.isEmpty()) return false
        val loader = ImageLoaderFactory.getInstance(context)
        if (loader.memoryCache?.get(coil3.memory.MemoryCache.Key(clean)) != null) {
            diskPresence.put(clean, true)
            return true
        }
        return diskPresence.get(clean)
    }

    suspend fun probeDiskCache(context: Context, fullUrl: String): Boolean {
        val clean = fullUrl.substringBefore('#')
        if (clean.isEmpty()) return false
        peekCachedAvailability(context, clean)?.let { return it }
        val hit = withContext(Dispatchers.IO) {
            runCatching {
                val diskCache = ImageLoaderFactory.getInstance(context).diskCache
                diskCache?.openSnapshot(clean)?.use { true } ?: false
            }.getOrDefault(false)
        }
        diskPresence.put(clean, hit)
        return hit
    }

    fun markDiskMiss(fullUrl: String) {
        val clean = fullUrl.substringBefore('#')
        if (clean.isNotEmpty()) {
            diskPresence.put(clean, false)
        }
    }

    fun clear() {
        heroes.evictAll()
        diskPresence.evictAll()
        _version.value++
        val ctx = appContext ?: return
        ioScope.launch {
            runCatching { FurayHistoryDatabase.getInstance(ctx).heroUrlDao().deleteAllSync() }
        }
    }
}
