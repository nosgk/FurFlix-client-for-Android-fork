package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.local.db.ComicSeriesCacheEntity
import com.furflix.app.data.local.db.ComicSeriesMemberEntity
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.DbStringInterner
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.data.local.db.StorageBudgetManager
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.model.ComicSeriesParser
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.ComicSeriesResolveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Persistent + in-memory cache of resolved comic/story series link tables.
 *
 * Keyed via `comic_series_members(post_id -> series_key)` so opening ANY chapter/page
 * belonging to a previously resolved series hits the cached ordered link list instantly
 * without re-crawling FurAffinity. Tapping the reader's Refresh button invalidates the
 * cached series and forces a live re-resolution.
 */
class ComicSeriesCache private constructor(private val appContext: Context) {

    private val db = FurFlixHistoryDatabase.getInstance(appContext)
    private val dao = db.comicSeriesDao()
    private val interner = DbStringInterner.getInstance(appContext)
    private val memLock = Any()
    private val memBySeriesKey = object : LinkedHashMap<String, CachedSeriesEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSeriesEntry>?): Boolean =
            size > MAX_MEMORY_ENTRIES
    }
    private val postToSeriesKey = HashMap<String, String>()

    data class CachedSeriesEntry(
        val seriesKey: String,
        val state: ComicSeriesResolveState,
        val updatedAtMs: Long
    )

    suspend fun lookupByPostId(postId: String): ComicSeriesResolveState? = withContext(Dispatchers.IO) {
        val cleanId = postId.trim()
        if (cleanId.isEmpty()) return@withContext null

        // 1. Hot in-memory check
        synchronized(memLock) {
            val key = postToSeriesKey[cleanId]
            val hit = key?.let { memBySeriesKey[it] }
            if (hit != null && System.currentTimeMillis() - hit.updatedAtMs <= CACHE_TTL_MS) {
                return@withContext hit.state
            }
        }

        // 2. Room DB lookup (compressed binary blob)
        runCatching {
            interner.ensureLoaded()
            val seriesKey = dao.findSeriesKeyByPostIdSync(cleanId) ?: return@withContext null
            val row = dao.getSeriesSync(seriesKey) ?: return@withContext null
            if (System.currentTimeMillis() - row.updatedAt > CACHE_TTL_MS) {
                return@withContext null
            }
            val decoded = CompactBinaryCodec.decodeSeriesCache(row.payload, interner) ?: return@withContext null
            if (decoded.pages.size < 2) return@withContext null
            val pages = decoded.pages.map { p ->
                Submission(
                    id = p.id,
                    title = p.title,
                    author = p.author,
                    authorUsername = p.authorUsername,
                    thumbnailUrl = p.thumbnailUrl,
                    fullImageUrl = p.fullImageUrl,
                    fileType = p.fileType,
                    fileExt = p.fileExt,
                    rating = p.rating,
                    fileUrl = p.downloadUrl
                )
            }
            val authorName = pages.firstOrNull { it.author.isNotBlank() }?.author
                ?: pages.firstOrNull { it.authorUsername.isNotBlank() }?.authorUsername.orEmpty()
            val resolved = ComicSeriesResolveState(
                seriesTitle = decoded.seriesTitle,
                author = authorName,
                pages = pages,
                isResolving = false,
                resolvedFromLinks = true,
                resolvedFromSearch = false,
                resolvedFromCache = true,
                isStorySeries = decoded.isStorySeries,
                autoCorrectedLinks = decoded.autoCorrectedCount,
                matchedFolderName = decoded.matchedFolderName
            )
            synchronized(memLock) {
                memBySeriesKey[seriesKey] = CachedSeriesEntry(seriesKey, resolved, row.updatedAt)
                pages.forEach { postToSeriesKey[it.id] = seriesKey }
            }
            resolved
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Lookup failed for $cleanId: ${e.javaClass.simpleName}")
        }.getOrNull()
    }

    suspend fun save(state: ComicSeriesResolveState) = withContext(Dispatchers.IO) {
        if (state.pages.size < 2) return@withContext
        val now = System.currentTimeMillis()
        val firstId = state.pages.first().id.trim()
        val authorSlug = state.pages.firstNotNullOfOrNull { it.authorUsername.trim().takeIf { u -> u.isNotEmpty() } }
            ?: state.author.trim().lowercase()
        val normTitle = ComicSeriesParser.normalizeSeriesKey(state.seriesTitle)
        val seriesKey = if (normTitle.isNotEmpty() && authorSlug.isNotEmpty()) {
            "$authorSlug::$normTitle"
        } else {
            "series::$firstId"
        }

        val pageRecords = state.pages.mapIndexed { idx, sub ->
            val parsed = ComicSeriesParser.parseTitleSeries(sub.title)
            CompactBinaryCodec.CachedSeriesPageRecord(
                id = sub.id.trim(),
                title = sub.title,
                author = sub.author,
                authorUsername = sub.authorUsername,
                thumbnailUrl = sub.thumbnailUrl,
                fullImageUrl = sub.fullImageUrl,
                fileType = sub.fileType,
                fileExt = sub.fileExt,
                rating = sub.rating,
                downloadUrl = sub.fileUrl,
                pageNumber = parsed?.primaryNumber?.takeIf { it > 0 } ?: (idx + 1),
                totalExpected = parsed?.totalExpected
            )
        }
        val cachedRecord = CompactBinaryCodec.CachedSeriesRecord(
            seriesTitle = state.seriesTitle,
            isStorySeries = state.isStorySeries,
            autoCorrectedCount = state.autoCorrectedLinks,
            matchedFolderName = state.matchedFolderName,
            pages = pageRecords
        )

        runCatching {
            interner.ensureLoaded()
            val payload = CompactBinaryCodec.encodeSeriesCache(cachedRecord, interner)
            val members = pageRecords.map { p ->
                ComicSeriesMemberEntity(
                    postId = p.id,
                    seriesKey = seriesKey,
                    updatedAt = now
                )
            }
            db.runInTransaction {
                dao.deleteMembersBySeriesSync(seriesKey)
                dao.upsertSeriesSync(
                    ComicSeriesCacheEntity(
                        seriesKey = seriesKey,
                        updatedAt = now,
                        pageCount = pageRecords.size,
                        isStory = if (state.isStorySeries) 1 else 0,
                        payload = payload
                    )
                )
                dao.upsertMembersSync(members)
            }
            val cachedState = state.copy(isResolving = false, resolvedFromCache = true)
            synchronized(memLock) {
                memBySeriesKey[seriesKey] = CachedSeriesEntry(seriesKey, cachedState, now)
                pageRecords.forEach { postToSeriesKey[it.id] = seriesKey }
            }
            StorageBudgetManager.scheduleBudgetCheck(appContext)
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Save failed for $seriesKey: ${e.javaClass.simpleName}")
        }
    }

    suspend fun invalidateByPostId(postId: String) = withContext(Dispatchers.IO) {
        val cleanId = postId.trim()
        if (cleanId.isEmpty()) return@withContext
        var keyToDrop: String? = null
        synchronized(memLock) {
            keyToDrop = postToSeriesKey.remove(cleanId)
            if (keyToDrop != null) {
                memBySeriesKey.remove(keyToDrop)
                postToSeriesKey.entries.removeAll { it.value == keyToDrop }
            }
        }
        runCatching {
            val dbKey = keyToDrop ?: dao.findSeriesKeyByPostIdSync(cleanId)
            if (dbKey != null) {
                db.runInTransaction {
                    dao.deleteMembersBySeriesSync(dbKey)
                    dao.deleteSeriesSync(dbKey)
                }
                synchronized(memLock) {
                    memBySeriesKey.remove(dbKey)
                    postToSeriesKey.entries.removeAll { it.value == dbKey }
                }
            }
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Invalidate failed for $cleanId: ${e.javaClass.simpleName}")
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(memLock) {
            memBySeriesKey.clear()
            postToSeriesKey.clear()
        }
        runCatching {
            db.runInTransaction {
                dao.deleteAllMembersSync()
                dao.deleteAllSeriesSync()
            }
        }
    }

    companion object {
        private const val MAX_MEMORY_ENTRIES = 64
        private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

        @Volatile
        private var INSTANCE: ComicSeriesCache? = null

        fun getInstance(context: Context): ComicSeriesCache =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: ComicSeriesCache(context.applicationContext).also { INSTANCE = it }
            }
    }
}
