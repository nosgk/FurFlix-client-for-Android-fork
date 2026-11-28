package com.furflix.app.data.local

import com.furflix.app.data.model.CachedGalleryPage
import com.furflix.app.data.model.GalleryPagePayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.TreeMap

/**
 * 全画廊共享的内存分页缓存（纯 Kotlin 实现，可直接做 JVM 单测）：
 * - 按 `contextKey`（画廊类型 + 查询词 + 筛选 + 排序 + 用户名/文件夹 + NSFW 口径）隔离上下文；
 * - 同一上下文内保存已访问页与后台预加载页，翻页直接命中内存列表（零重抓），切换上下文自然重置计数；
 * - 去重统计口诀：当前/已访问渲染页全部作品 ID + 后台预加载页已完成缩略图预热的作品 ID（按作品 ID 去重）。
 */
class GalleryPageStore(
    private val maxContexts: Int = DEFAULT_MAX_CONTEXTS,
    private val maxPagesPerContext: Int = DEFAULT_MAX_PAGES_PER_CONTEXT
) {
    private class ContextBucket {
        val pages = TreeMap<Int, CachedGalleryPage>()
        var knownTotalPages: Int? = null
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

    fun getKnownTotalPages(contextKey: String): Int? = synchronized(lock) {
        buckets[contextKey]?.knownTotalPages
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
                totalPages = payload.totalPages,
                hasNext = payload.hasNext,
                hasPrev = payload.hasPrev,
                nextUrl = payload.nextUrl ?: prev?.nextUrl,
                prevUrl = payload.prevUrl ?: prev?.prevUrl,
                searchStats = payload.searchStats ?: prev?.searchStats,
                visited = true,
                warmedThumbIds = prev?.warmedThumbIds.orEmpty(),
                preheatCompleted = prev?.preheatCompleted ?: false
            )
            updateKnownTotalPagesLocked(bucket, payload)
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
                totalPages = payload.totalPages,
                hasNext = payload.hasNext,
                hasPrev = payload.hasPrev,
                nextUrl = payload.nextUrl ?: prev?.nextUrl,
                prevUrl = payload.prevUrl ?: prev?.prevUrl,
                searchStats = payload.searchStats ?: prev?.searchStats,
                visited = prev?.visited ?: false,
                warmedThumbIds = prev?.warmedThumbIds.orEmpty(),
                preheatCompleted = prev?.preheatCompleted ?: false
            )
            updateKnownTotalPagesLocked(bucket, payload)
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

    private fun updateKnownTotalPagesLocked(bucket: ContextBucket, payload: GalleryPagePayload) {
        val incomingTotal = payload.totalPages
        if (incomingTotal != null && incomingTotal >= 1) {
            bucket.knownTotalPages = incomingTotal
        } else if (!payload.hasNext && (payload.page == 1 || payload.rawCount > 0)) {
            bucket.knownTotalPages = payload.page
        }
    }

    companion object {
        const val DEFAULT_MAX_CONTEXTS = 24
        const val DEFAULT_MAX_PAGES_PER_CONTEXT = 80

        /**
         * 统计口诀：已访问/当前渲染页的所有作品 + 后台预加载页已完成缩略图预热的作品，按作品 ID 去重。
         */
        fun computeCachedWorksCount(pages: Map<Int, CachedGalleryPage>): Int {
            val uniqueIds = HashSet<String>()
            for (entry in pages.values) {
                if (entry.visited) {
                    for (sub in entry.submissions) {
                        if (sub.id.isNotEmpty()) uniqueIds.add(sub.id)
                    }
                } else {
                    for (id in entry.warmedThumbIds) {
                        if (id.isNotEmpty()) uniqueIds.add(id)
                    }
                }
            }
            return uniqueIds.size
        }
    }
}

/** 进程级共享画廊分页缓存单例。 */
object GalleryPageCache {
    val store = GalleryPageStore()
}
