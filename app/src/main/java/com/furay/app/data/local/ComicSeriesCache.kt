package com.furay.app.data.local

import android.content.Context
import com.furay.app.data.local.db.ComicSeriesCacheEntity
import com.furay.app.data.local.db.ComicSeriesMemberEntity
import com.furay.app.data.local.db.CompactBinaryCodec
import com.furay.app.data.local.db.DbStringInterner
import com.furay.app.data.local.db.FurayHistoryDatabase
import com.furay.app.data.local.db.StorageBudgetManager
import com.furay.app.data.log.AppLog
import com.furay.app.data.model.ComicSeriesParser
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.ComicSeriesResolveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * v3 Persistent + in-memory cache of resolved comic/story series link tables.
 *
 * Keyed via integer ROWID `comic_series_members(post_id: Long -> series_id: Long)` so opening
 * ANY chapter/page belonging to a previously resolved series hits the cached ordered link list
 * instantly with minimal disk footprint.
 */
class ComicSeriesCache private constructor(private val appContext: Context) {

    private val db = FurayHistoryDatabase.getInstance(appContext)
    private val dao = db.comicSeriesDao()
    private val interner = DbStringInterner.getInstance(appContext)
    private val memLock = Any()
    private val memBySeriesId = object : LinkedHashMap<Long, CachedSeriesEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CachedSeriesEntry>?): Boolean {
            if (size > MAX_MEMORY_ENTRIES) {
                val evictedSeriesId = eldest?.key
                if (evictedSeriesId != null) {
                    postToSeriesId.entries.removeAll { it.value == evictedSeriesId }
                }
                return true
            }
            return false
        }
    }
    private val postToSeriesId = HashMap<Long, Long>()

    data class CachedSeriesEntry(
        val seriesId: Long,
        val state: ComicSeriesResolveState,
        val updatedAtMs: Long
    )

    /**
     * Synchronous hot in-memory lookup so screens returning from backstack (e.g. PostDetail ->
     * ComicWaterfallReaderScreen) can initialize their full page list on Frame 0 without collapsing
     * LazyColumn to 1 item and resetting scroll position.
     */
    fun peekByPostId(postId: String): ComicSeriesResolveState? {
        val cleanId = postId.trim()
        if (cleanId.isEmpty()) return null
        val postKey = CompactBinaryCodec.submissionIdToKey(cleanId)
        synchronized(memLock) {
            val sid = postToSeriesId[postKey] ?: return null
            val hit = memBySeriesId[sid] ?: return null
            return if (System.currentTimeMillis() - hit.updatedAtMs <= CACHE_TTL_MS) {
                hit.state
            } else {
                null
            }
        }
    }

    /**
     * Updates the hot in-memory map immediately (without waiting for disk I/O) so navigating away
     * and back preserves the resolved series pages synchronously.
     */
    fun putMemorySnapshot(startPostId: String, state: ComicSeriesResolveState) {
        if (state.pages.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val firstId = state.pages.first().id.trim()
        val authorSlug = state.pages.firstNotNullOfOrNull { it.authorUsername.trim().takeIf { u -> u.isNotEmpty() } }
            ?: state.author.trim().lowercase()
        val normTitle = ComicSeriesParser.normalizeSeriesKey(state.seriesTitle)
        val rawSeriesKey = if (normTitle.isNotEmpty() && authorSlug.isNotEmpty()) {
            "$authorSlug::$normTitle"
        } else {
            "series::${firstId.ifEmpty { startPostId.trim() }}"
        }
        val seriesId = CompactBinaryCodec.stablePositiveKey(rawSeriesKey)
        synchronized(memLock) {
            memBySeriesId[seriesId] = CachedSeriesEntry(seriesId, state, nowMs)
            state.pages.forEach { p ->
                val clean = p.id.trim()
                if (clean.isNotEmpty()) {
                    postToSeriesId[CompactBinaryCodec.submissionIdToKey(clean)] = seriesId
                }
            }
            val startClean = startPostId.trim()
            if (startClean.isNotEmpty()) {
                postToSeriesId[CompactBinaryCodec.submissionIdToKey(startClean)] = seriesId
            }
        }
    }

    suspend fun lookupByPostId(postId: String): ComicSeriesResolveState? = withContext(Dispatchers.IO) {
        val cleanId = postId.trim()
        if (cleanId.isEmpty()) return@withContext null
        val postKey = CompactBinaryCodec.submissionIdToKey(cleanId)

        // 1. Hot in-memory check
        synchronized(memLock) {
            val sid = postToSeriesId[postKey]
            val hit = sid?.let { memBySeriesId[it] }
            if (hit != null && System.currentTimeMillis() - hit.updatedAtMs <= CACHE_TTL_MS) {
                return@withContext hit.state
            }
        }

        // 2. Room v3 DB lookup (integer ROWID + compressed binary blob)
        runCatching {
            interner.ensureLoaded()
            val seriesId = dao.findSeriesIdByPostIdSync(postKey) ?: return@withContext null
            val row = dao.getSeriesSync(seriesId) ?: return@withContext null
            val updatedAtMs = CompactBinaryCodec.epochSecToMs(row.updatedSec)
            if (System.currentTimeMillis() - updatedAtMs > CACHE_TTL_MS) {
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
                memBySeriesId[seriesId] = CachedSeriesEntry(seriesId, resolved, updatedAtMs)
                pages.forEach { postToSeriesId[CompactBinaryCodec.submissionIdToKey(it.id)] = seriesId }
            }
            resolved
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Lookup failed for $cleanId: ${e.javaClass.simpleName}")
        }.getOrNull()
    }

    suspend fun save(state: ComicSeriesResolveState) = withContext(Dispatchers.IO) {
        if (state.pages.size < 2) return@withContext
        val nowMs = System.currentTimeMillis()
        val nowSec = CompactBinaryCodec.msToEpochSec(nowMs)
        val firstId = state.pages.first().id.trim()
        val authorSlug = state.pages.firstNotNullOfOrNull { it.authorUsername.trim().takeIf { u -> u.isNotEmpty() } }
            ?: state.author.trim().lowercase()
        val normTitle = ComicSeriesParser.normalizeSeriesKey(state.seriesTitle)
        val rawSeriesKey = if (normTitle.isNotEmpty() && authorSlug.isNotEmpty()) {
            "$authorSlug::$normTitle"
        } else {
            "series::$firstId"
        }
        val seriesId = CompactBinaryCodec.stablePositiveKey(rawSeriesKey)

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
                    postId = CompactBinaryCodec.submissionIdToKey(p.id),
                    seriesId = seriesId,
                    updatedSec = nowSec
                )
            }
            db.runInTransaction {
                dao.deleteMembersBySeriesSync(seriesId)
                dao.upsertSeriesSync(
                    ComicSeriesCacheEntity(
                        seriesId = seriesId,
                        updatedSec = nowSec,
                        metaFlags = ComicSeriesCacheEntity.packMetaFlags(pageRecords.size, state.isStorySeries),
                        payload = payload
                    )
                )
                dao.upsertMembersSync(members)
            }
            val cachedState = state.copy(isResolving = false, resolvedFromCache = true)
            synchronized(memLock) {
                memBySeriesId[seriesId] = CachedSeriesEntry(seriesId, cachedState, nowMs)
                members.forEach { postToSeriesId[it.postId] = seriesId }
            }
            StorageBudgetManager.scheduleBudgetCheck(appContext)
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Save failed for $rawSeriesKey: ${e.javaClass.simpleName}")
        }
    }

    suspend fun invalidateByPostId(postId: String) = withContext(Dispatchers.IO) {
        val cleanId = postId.trim()
        if (cleanId.isEmpty()) return@withContext
        val postKey = CompactBinaryCodec.submissionIdToKey(cleanId)
        var idToDrop: Long? = null
        synchronized(memLock) {
            idToDrop = postToSeriesId.remove(postKey)
            if (idToDrop != null) {
                memBySeriesId.remove(idToDrop)
                postToSeriesId.entries.removeAll { it.value == idToDrop }
            }
        }
        runCatching {
            val dbSeriesId = idToDrop ?: dao.findSeriesIdByPostIdSync(postKey)
            if (dbSeriesId != null) {
                db.runInTransaction {
                    dao.deleteMembersBySeriesSync(dbSeriesId)
                    dao.deleteSeriesSync(dbSeriesId)
                }
                synchronized(memLock) {
                    memBySeriesId.remove(dbSeriesId)
                    postToSeriesId.entries.removeAll { it.value == dbSeriesId }
                }
            }
        }.onFailure { e ->
            AppLog.warning("ComicSeriesCache", "Invalidate failed for $cleanId: ${e.javaClass.simpleName}")
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(memLock) {
            memBySeriesId.clear()
            postToSeriesId.clear()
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
