package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.model.CachedGalleryPage
import com.furflix.app.data.model.GalleryPagePayload
import com.furflix.app.data.model.SearchQueryStats
import com.furflix.app.data.model.Submission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.TreeMap

/**
 * 全画廊共享的内存分页缓存（纯 Kotlin 实现，可直接做 JVM 单测）：
 * - 按 `contextKey`（画廊类型 + 查询词 + 筛选 + 排序 + 用户名/文件夹 + NSFW 口径）隔离上下文；
 * - 同一上下文内保存已访问页与后台预加载页，翻页直接命中内存列表（零重抓），切换上下文自然重置计数；
 * - 去重统计口径：仅统计已完成缩略图缓存/预热的作品 ID（含前台渲染成功与后台预热），按作品 ID 去重。
 */
class GalleryPageStore(
    private val maxContexts: Int = DEFAULT_MAX_CONTEXTS,
    private val maxPagesPerContext: Int = DEFAULT_MAX_PAGES_PER_CONTEXT
) {
    private class ContextBucket {
        val pages = TreeMap<Int, CachedGalleryPage>()
        var activePage: Int = 1
    }

    private val lock = Any()
    private val buckets = LinkedHashMap<String, ContextBucket>(16, 0.75f, true)

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun touchLocked(contextKey: String): ContextBucket {
        val existing = buckets[contextKey]
        if (existing != null) return existing
        val created = ContextBucket()
        buckets[contextKey] = created
        while (buckets.size > maxContexts) {
            val eldest = buckets.keys.firstOrNull() ?: break
            buckets.remove(eldest)
        }
        return created
    }

    private fun evictExcessPagesLocked(bucket: ContextBucket) {
        while (bucket.pages.size > maxPagesPerContext) {
            val candidate = bucket.pages.keys.firstOrNull { it != bucket.activePage }
                ?: bucket.pages.keys.firstOrNull()
                ?: break
            bucket.pages.remove(candidate)
        }
    }

    private fun bumpRevision() {
        _revision.value = _revision.value + 1L
    }

    fun getPage(contextKey: String, page: Int): CachedGalleryPage? = synchronized(lock) {
        buckets[contextKey]?.pages?.get(page)
    }

    fun getHighestCachedPageBefore(contextKey: String, targetPage: Int): CachedGalleryPage? = synchronized(lock) {
        val bucket = buckets[contextKey] ?: return@synchronized null
        bucket.pages.entries
            .filter { it.key < targetPage }
            .maxByOrNull { it.key }
            ?.value
    }

    fun getCachedPageNumbers(contextKey: String): List<Int> = synchronized(lock) {
        val bucket = buckets[contextKey] ?: return@synchronized emptyList()
        bucket.pages.values
            .filter { it.visited || it.preheatCompleted }
            .map { it.page }
            .sorted()
    }

    fun getCachedPageNumbersSet(contextKey: String): Set<Int> = synchronized(lock) {
        val bucket = buckets[contextKey] ?: return@synchronized emptySet()
        bucket.pages.values
            .filter { it.visited || it.preheatCompleted }
            .mapTo(HashSet()) { it.page }
    }

    fun getCachedWorksCount(contextKey: String): Int = synchronized(lock) {
        val bucket = buckets[contextKey] ?: return@synchronized 0
        computeCachedWorksCount(bucket.pages)
    }

    fun getAllSubmissionIds(contextKey: String): Set<String> = synchronized(lock) {
        val bucket = buckets[contextKey] ?: return@synchronized emptySet()
        val ids = HashSet<String>()
        for (entry in bucket.pages.values) {
            for (sub in entry.submissions) {
                if (sub.id.isNotBlank()) ids.add(sub.id)
            }
        }
        ids
    }

    /**
     * Prepends a freshly refreshed Page 1 into [contextKey], shifting every previously stored
     * page `n` right to `n + 1` (so former Page 1 becomes Page 2, Page 2 becomes Page 3, etc.).
     * Returns the inserted Page 1 entry (with `hasNext = true` whenever any shifted page exists).
     */
    fun prependFreshPageAndShift(contextKey: String, freshPage1: GalleryPagePayload): CachedGalleryPage {
        val inserted: CachedGalleryPage
        synchronized(lock) {
            val bucket = touchLocked(contextKey)
            val hadExisting = bucket.pages.isNotEmpty()
            val shifted = TreeMap<Int, CachedGalleryPage>()
            for ((oldPage, entry) in bucket.pages) {
                val newPage = oldPage + 1
                shifted[newPage] = entry.copy(
                    page = newPage,
                    hasPrev = true
                )
            }
            inserted = CachedGalleryPage(
                page = 1,
                submissions = freshPage1.submissions,
                rawCount = freshPage1.rawCount,
                hasNext = freshPage1.hasNext || hadExisting,
                hasPrev = false,
                nextUrl = freshPage1.nextUrl,
                prevUrl = null,
                searchStats = freshPage1.searchStats,
                visited = true,
                warmedThumbIds = emptySet(),
                preheatCompleted = false
            )
            shifted[1] = inserted
            bucket.pages.clear()
            bucket.pages.putAll(shifted)
            bucket.activePage = 1
            // Evict highest tail pages if beyond maxPagesPerContext
            while (bucket.pages.size > maxPagesPerContext) {
                val tail = bucket.pages.keys.lastOrNull() ?: break
                if (tail <= 1) break
                bucket.pages.remove(tail)
            }
        }
        bumpRevision()
        return inserted
    }

    fun setActivePage(contextKey: String, page: Int) {
        synchronized(lock) {
            val bucket = touchLocked(contextKey)
            bucket.activePage = page.coerceAtLeast(1)
            bucket.pages[page]?.let { existing ->
                if (!existing.visited) {
                    bucket.pages[page] = existing.copy(visited = true)
                }
            }
        }
        bumpRevision()
    }

    fun putVisitedPage(contextKey: String, payload: GalleryPagePayload) {
        synchronized(lock) {
            val bucket = touchLocked(contextKey)
            bucket.activePage = payload.page
            val prev = bucket.pages[payload.page]
            bucket.pages[payload.page] = CachedGalleryPage(
                page = payload.page,
                submissions = payload.submissions,
                rawCount = payload.rawCount,
                hasNext = payload.hasNext,
                hasPrev = payload.hasPrev,
                nextUrl = payload.nextUrl ?: prev?.nextUrl,
                prevUrl = payload.prevUrl ?: prev?.prevUrl,
                searchStats = payload.searchStats ?: prev?.searchStats,
                visited = true,
                warmedThumbIds = prev?.warmedThumbIds.orEmpty(),
                preheatCompleted = prev?.preheatCompleted ?: false
            )
            evictExcessPagesLocked(bucket)
        }
        bumpRevision()
    }

    fun putPreloadedPage(contextKey: String, payload: GalleryPagePayload) {
        synchronized(lock) {
            val bucket = touchLocked(contextKey)
            val prev = bucket.pages[payload.page]
            bucket.pages[payload.page] = CachedGalleryPage(
                page = payload.page,
                submissions = payload.submissions,
                rawCount = payload.rawCount,
                hasNext = payload.hasNext,
                hasPrev = payload.hasPrev,
                nextUrl = payload.nextUrl ?: prev?.nextUrl,
                prevUrl = payload.prevUrl ?: prev?.prevUrl,
                searchStats = payload.searchStats ?: prev?.searchStats,
                visited = prev?.visited ?: false,
                warmedThumbIds = prev?.warmedThumbIds.orEmpty(),
                preheatCompleted = prev?.preheatCompleted ?: false
            )
            evictExcessPagesLocked(bucket)
        }
        bumpRevision()
    }

    fun markThumbWarmed(contextKey: String, page: Int, submissionId: String) {
        if (submissionId.isEmpty()) return
        var changed = false
        synchronized(lock) {
            val bucket = buckets[contextKey] ?: return
            val existing = bucket.pages[page] ?: return
            if (submissionId !in existing.warmedThumbIds) {
                bucket.pages[page] = existing.copy(
                    warmedThumbIds = existing.warmedThumbIds + submissionId
                )
                changed = true
            }
        }
        if (changed) bumpRevision()
    }

    fun markThumbsWarmed(contextKey: String, page: Int, submissionIds: Collection<String>) {
        if (contextKey.isBlank() || submissionIds.isEmpty()) return
        var changed = false
        synchronized(lock) {
            val bucket = buckets[contextKey] ?: return
            val existing = bucket.pages[page] ?: return
            val missing = submissionIds.filter { it.isNotEmpty() && it !in existing.warmedThumbIds }
            if (missing.isNotEmpty()) {
                bucket.pages[page] = existing.copy(
                    warmedThumbIds = existing.warmedThumbIds + missing
                )
                changed = true
            }
        }
        if (changed) bumpRevision()
    }

    fun markPagePreheatCompleted(contextKey: String, page: Int) {
        var changed = false
        synchronized(lock) {
            val bucket = buckets[contextKey] ?: return
            val existing = bucket.pages[page] ?: return
            if (!existing.preheatCompleted) {
                bucket.pages[page] = existing.copy(preheatCompleted = true)
                changed = true
            }
        }
        if (changed) bumpRevision()
    }

    fun clearContext(contextKey: String) {
        val removed = synchronized(lock) { buckets.remove(contextKey) != null }
        if (removed) bumpRevision()
    }

    fun clearAll() {
        synchronized(lock) { buckets.clear() }
        bumpRevision()
    }

    @Serializable
    internal data class DiskPageEntry(
        val page: Int,
        val submissions: List<Submission> = emptyList(),
        val rawCount: Int = 0,
        val hasNext: Boolean = false,
        val hasPrev: Boolean = false,
        val nextUrl: String? = null,
        val prevUrl: String? = null,
        val visited: Boolean = false,
        val warmedThumbIds: List<String> = emptyList(),
        val preheatCompleted: Boolean = false
    )

    @Serializable
    internal data class DiskBucketEntry(
        val pages: List<DiskPageEntry> = emptyList()
    )

    internal fun snapshotForDisk(maxContexts: Int = 12, maxPagesPerCtx: Int = 12): Map<String, DiskBucketEntry> =
        synchronized(lock) {
            val entries = buckets.entries.toList().takeLast(maxContexts)
            val result = LinkedHashMap<String, DiskBucketEntry>(entries.size)
            for ((ctxKey, bucket) in entries) {
                val pages = bucket.pages.values
                    .filter { it.visited || it.preheatCompleted || it.warmedThumbIds.isNotEmpty() }
                    .take(maxPagesPerCtx)
                    .map { p ->
                        DiskPageEntry(
                            page = p.page,
                            submissions = p.submissions,
                            rawCount = p.rawCount,
                            hasNext = p.hasNext,
                            hasPrev = p.hasPrev,
                            nextUrl = p.nextUrl,
                            prevUrl = p.prevUrl,
                            visited = p.visited,
                            warmedThumbIds = p.warmedThumbIds.toList(),
                            preheatCompleted = p.preheatCompleted
                        )
                    }
                if (pages.isNotEmpty()) {
                    result[ctxKey] = DiskBucketEntry(
                        pages = pages
                    )
                }
            }
            result
        }

    internal fun restoreFromDiskSnapshot(snapshot: Map<String, DiskBucketEntry>) {
        if (snapshot.isEmpty()) return
        var restoredAny = false
        synchronized(lock) {
            for ((ctxKey, diskBucket) in snapshot) {
                val existing = buckets[ctxKey]
                if (existing != null && existing.pages.isNotEmpty()) continue
                val bucket = touchLocked(ctxKey)
                for (dp in diskBucket.pages) {
                    bucket.pages[dp.page] = CachedGalleryPage(
                        page = dp.page,
                        submissions = dp.submissions,
                        rawCount = dp.rawCount,
                        hasNext = dp.hasNext,
                        hasPrev = dp.hasPrev,
                        nextUrl = dp.nextUrl,
                        prevUrl = dp.prevUrl,
                        visited = dp.visited,
                        warmedThumbIds = dp.warmedThumbIds.toSet(),
                        preheatCompleted = dp.preheatCompleted
                    )
                    restoredAny = true
                }
            }
        }
        if (restoredAny) bumpRevision()
    }

    companion object {
        const val DEFAULT_MAX_CONTEXTS = 24
        const val DEFAULT_MAX_PAGES_PER_CONTEXT = 80

        /**
         * 统计口径：仅统计各页（当前/已访问渲染页与后台预加载页）真实已完成缩略图缓存/预热的作品，按作品 ID 去重。
         */
        fun computeCachedWorksCount(pages: Map<Int, CachedGalleryPage>): Int {
            val uniqueIds = HashSet<String>()
            for (entry in pages.values) {
                for (id in entry.warmedThumbIds) {
                    if (id.isNotEmpty()) uniqueIds.add(id)
                }
            }
            return uniqueIds.size
        }
    }
}

/** 进程级共享画廊分页缓存单例 + 磁盘略缩图预热索引持久层。 */
object GalleryPageCache {
    val store = GalleryPageStore()

    private val diskScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val diskSerializer = MapSerializer(
        String.serializer(),
        GalleryPageStore.DiskBucketEntry.serializer()
    )

    @Volatile
    private var cacheFile: File? = null

    @Volatile
    private var loadedFromDisk = false

    private val persistLock = Any()
    private val persistWriteLock = Any()
    private var persistDebounceJob: Job? = null

    private fun resolveCacheFile(context: Context): File =
        cacheFile ?: File(context.applicationContext.cacheDir, "gallery_page_cache_v1.json")
            .also { cacheFile = it }

    private fun writeSnapshotLocked(target: File) {
        synchronized(persistWriteLock) {
            runCatching {
                val snap = store.snapshotForDisk()
                val encoded = json.encodeToString(diskSerializer, snap)
                target.writeText(encoded, Charsets.UTF_8)
            }
        }
    }

    fun ensureLoaded(context: Context) {
        val target = resolveCacheFile(context)
        if (loadedFromDisk) return
        loadedFromDisk = true
        runCatching {
            if (target.exists()) {
                val raw = target.readText(Charsets.UTF_8)
                if (raw.isNotBlank()) {
                    val decoded = json.decodeFromString(diskSerializer, raw)
                    store.restoreFromDiskSnapshot(decoded)
                }
            }
        }
    }

    fun persistAsync(context: Context) {
        val target = resolveCacheFile(context)
        diskScope.launch {
            writeSnapshotLocked(target)
        }
    }

    fun persistDebounced(context: Context, delayMs: Long = 800L) {
        val target = resolveCacheFile(context)
        synchronized(persistLock) {
            persistDebounceJob?.cancel()
            persistDebounceJob = diskScope.launch {
                delay(delayMs)
                writeSnapshotLocked(target)
            }
        }
    }

    fun clearAll(context: Context? = null) {
        store.clearAll()
        val target = cacheFile ?: context?.let {
            File(it.applicationContext.cacheDir, "gallery_page_cache_v1.json")
        }
        runCatching { target?.delete() }
    }
}
