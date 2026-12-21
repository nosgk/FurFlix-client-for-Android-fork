package com.furflix.app.data.local

import android.content.Context
import android.util.LruCache
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.local.db.HeroUrlEntity
import com.furflix.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 跨视图原图缓存复用登记表（内存 + Room 持久化 + Coil 磁盘缓存探测）：
 *
 * 1. 详情页 / 缩放查看器 / 预取完整加载过的原图（fullUrl）按 postId 登记并落库
 *    (`furflix_history_v1.db` 的 `hero_urls` 表)，跨进程重启后依然有效；
 * 2. 返回画廊/搜索列表时，卡片不仅检查 Coil 内存缓存（原图 Bitmap 易被 30% RAM 上限逐出），
 *    还会异步探测 Coil 磁盘缓存（结果缓存在 [diskPresence]，避免滚动期重复磁盘 I/O）；
 * 3. 卡片侧以 `networkCachePolicy(CachePolicy.DISABLED)` + 卡片专属内存键从磁盘零网络
 *    解码出高清缩略图，既彻底解决"原图已缓存但画廊仍显示糊缩略图"的问题，又不污染原图 RAM 缓存、
 *    不产生任何额外网络请求。
 */
object HeroUpgradeRegistry {
    private const val MAX_MEM_ENTRIES = 2048
    private const val MAX_DB_ENTRIES = 4096

    private val heroes = LruCache<String, String>(MAX_MEM_ENTRIES)
    private val diskPresence = ConcurrentHashMap<String, Boolean>()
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
                val rows = FurFlixHistoryDatabase.getInstance(app).heroUrlDao().getRecentSync(MAX_MEM_ENTRIES)
                if (rows.isNotEmpty()) {
                    rows.asReversed().forEach { row ->
                        val decodedUrl = CompactBinaryCodec.decodeCompactUrl(row.urlBlob)
                        if (row.submissionId.isNotBlank() && decodedUrl.isNotBlank()) {
                            heroes.put(row.submissionId, decodedUrl)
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
        diskPresence[cleanUrl] = true
        _version.value++

        val ctx = appContext ?: return
        ioScope.launch {
            runCatching {
                val dao = FurFlixHistoryDatabase.getInstance(ctx).heroUrlDao()
                dao.upsertSync(
                    HeroUrlEntity(
                        submissionId = cleanId,
                        urlBlob = CompactBinaryCodec.encodeCompactUrl(cleanUrl),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                val count = dao.countSync()
                if (count > MAX_DB_ENTRIES) {
                    dao.deleteOldestSync(count - MAX_DB_ENTRIES + 128)
                }
            }
        }
    }

    fun lookup(postId: String): String? =
        postId.takeIf { it.isNotBlank() }?.let { heroes.get(it) }

    /**
     * 快速同步查询已知状态：
     * - 内存缓存命中 -> true
     * - 已知磁盘缓存命中 -> true
     * - 已知磁盘未命中 -> false
     * - 未知（尚未探测磁盘）-> null（调用方可在 LaunchedEffect 中调用 [probeDiskCache]）
     */
    fun peekCachedAvailability(context: Context, fullUrl: String): Boolean? {
        val clean = fullUrl.substringBefore('#')
        if (clean.isEmpty()) return false
        val loader = ImageLoaderFactory.getInstance(context)
        if (loader.memoryCache?.get(coil3.memory.MemoryCache.Key(clean)) != null) {
            diskPresence[clean] = true
            return true
        }
        return diskPresence[clean]
    }

    /** 在 IO 线程探测 Coil 磁盘缓存是否持有 [fullUrl]；结果记入 [diskPresence] 避免重复 I/O。 */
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
        diskPresence[clean] = hit
        return hit
    }

    /** 若卡片解码该原图时发现磁盘缓存已被逐出，立刻标记未命中并退回缩略图。 */
    fun markDiskMiss(fullUrl: String) {
        val clean = fullUrl.substringBefore('#')
        if (clean.isNotEmpty()) {
            diskPresence[clean] = false
        }
    }

    fun clear() {
        heroes.evictAll()
        diskPresence.clear()
        _version.value++
        val ctx = appContext ?: return
        ioScope.launch {
            runCatching { FurFlixHistoryDatabase.getInstance(ctx).heroUrlDao().deleteAllSync() }
        }
    }
}
