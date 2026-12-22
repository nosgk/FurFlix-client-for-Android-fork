package com.furflix.app.data.local.db

import android.content.Context
import com.furflix.app.data.local.CardStatsCache
import com.furflix.app.data.local.RecommendationSignalStore
import com.furflix.app.data.log.AppLog
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure JVM-testable budget & eviction planning policy tied to the user's
 * "Storage -> Local Cache Limit" (`image_cache_limit_bytes`) preference.
 */
object StorageBudgetPolicy {

    const val AUTO_LIMIT_FRACTION = 0.25
    const val MIN_AUTO_TOTAL_BYTES = 256L * 1024L * 1024L
    const val MAX_AUTO_TOTAL_BYTES = 16L * 1024L * 1024L * 1024L

    /** Minimum dedicated budget guaranteed to the compressed history & recommendation DB. */
    const val MIN_DB_BUDGET_BYTES = 64L * 1024L * 1024L
    /** Share of total local cache limit allocated as soft ceiling for the history DB. */
    const val DB_BUDGET_SHARE = 0.25
    /** Hard cap on persistent hero-URL lookup table before trimming oldest entries. */
    const val MAX_HERO_URL_ENTRIES = 25_000
    /** Soft cap on cached comic/series link index entries (small compressed blobs). */
    const val MAX_COMIC_SERIES_CACHE_ENTRIES = 2_000
    /** Soft cap on stored document reading progress bookmarks. */
    const val MAX_DOC_PROGRESS_ENTRIES = 5_000

    fun effectiveTotalBudgetBytes(configuredLimitBytes: Long, usableDiskBytes: Long): Long {
        if (configuredLimitBytes > 0L) return configuredLimitBytes
        val auto = (usableDiskBytes.coerceAtLeast(0L) * AUTO_LIMIT_FRACTION).toLong()
        return auto.coerceIn(MIN_AUTO_TOTAL_BYTES, MAX_AUTO_TOTAL_BYTES)
    }

    /**
     * Maximum bytes the history/recommendation DB may occupy before incremental eviction runs.
     * Even 100,000 compressed records take only a few MB, so normal usage stays truly unlimited.
     */
    fun effectiveDbBudgetBytes(configuredLimitBytes: Long, usableDiskBytes: Long): Long {
        val total = effectiveTotalBudgetBytes(configuredLimitBytes, usableDiskBytes)
        val share = (total * DB_BUDGET_SHARE).toLong()
        return share.coerceAtLeast(MIN_DB_BUDGET_BYTES).coerceAtMost(total)
    }

    /**
     * Returns true when DB eviction should run: either the DB alone exceeds its sub-budget,
     * or combined managed caches + DB exceed the configured total local cache limit.
     */
    fun needsDbEviction(
        dbBytes: Long,
        otherCacheBytes: Long,
        configuredLimitBytes: Long,
        usableDiskBytes: Long
    ): Boolean {
        val totalBudget = effectiveTotalBudgetBytes(configuredLimitBytes, usableDiskBytes)
        val dbBudget = effectiveDbBudgetBytes(configuredLimitBytes, usableDiskBytes)
        if (dbBytes > dbBudget) return true
        // Only trim DB due to combined total if DB is non-trivial (> 16 MB) and combined exceeds cap
        return dbBytes > 16L * 1024L * 1024L && (dbBytes + otherCacheBytes) > totalBudget
    }
}

/**
 * Coordinates the "Storage -> Local Cache Limit" quota across the compressed Room history/recs DB
 * and local caches, evicting lowest-value data first (unvisited prefetched card stats -> stale
 * impressions -> oldest activity events -> oldest visited history/seeds) only if the budget is
 * ever exceeded.
 */
object StorageBudgetManager {

    private val trimMutex = Mutex()
    private val budgetCheckScheduled = AtomicBoolean(false)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val budgetScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1)
    )

    @Volatile
    private var lastTrimAtMs = 0L
    private const val MIN_TRIM_INTERVAL_MS = 60_000L

    fun historyDbBytes(context: Context): Long = FurFlixHistoryDatabase.diskSizeBytes(context)

    fun imageCacheBytes(context: Context): Long =
        dirSize(File(context.applicationContext.cacheDir, "image_cache"))

    fun docCacheBytes(context: Context): Long =
        dirSize(File(context.applicationContext.cacheDir, "docs"))

    fun galleryPageCacheBytes(context: Context): Long {
        val f = File(context.applicationContext.cacheDir, "gallery_page_cache_v1.json")
        return if (f.exists()) f.length() else 0L
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    /**
     * Non-blocking, coalesced trigger for background budget enforcement.
     * Safe to call after any DB write without risking Mutex re-entrancy or blocking write callers.
     */
    fun scheduleBudgetCheck(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastTrimAtMs < MIN_TRIM_INTERVAL_MS) return
        if (!budgetCheckScheduled.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        budgetScope.launch {
            try {
                enforceBudgetIfNeeded(appCtx, force = force)
            } finally {
                budgetCheckScheduled.set(false)
            }
        }
    }

    /**
     * Checks whether the history/recommendation DB exceeds the configured "Local Cache Limit"
     * budget and incrementally evicts lowest-priority data if needed.
     */
    suspend fun enforceBudgetIfNeeded(
        context: Context,
        force: Boolean = false,
        configuredLimitOverride: Long? = null
    ) {
        val now = System.currentTimeMillis()
        if (!force && now - lastTrimAtMs < MIN_TRIM_INTERVAL_MS) return
        val appCtx = context.applicationContext
        var evictedAny = false
        var finalDbBytes = 0L
        trimMutex.withLock {
            if (!force && System.currentTimeMillis() - lastTrimAtMs < MIN_TRIM_INTERVAL_MS) return
            lastTrimAtMs = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                runCatching {
                    val configuredLimit = configuredLimitOverride
                        ?: FurRepository.getInstance(appCtx).imageCacheLimitFlow.first()
                    val usable = appCtx.filesDir.usableSpace.coerceAtLeast(0L)
                    val db = FurFlixHistoryDatabase.getInstance(appCtx)

                    // Keep hero URL & comic series link caches bounded gently (tiny compressed blobs)
                    val heroCount = db.heroUrlDao().countSync()
                    if (heroCount > StorageBudgetPolicy.MAX_HERO_URL_ENTRIES) {
                        db.heroUrlDao().deleteOldestSync(heroCount - StorageBudgetPolicy.MAX_HERO_URL_ENTRIES + 500)
                    }
                    val seriesCount = db.comicSeriesDao().countSync()
                    if (seriesCount > StorageBudgetPolicy.MAX_COMIC_SERIES_CACHE_ENTRIES) {
                        val oldIds = db.comicSeriesDao().oldestSeriesIdsSync(
                            seriesCount - StorageBudgetPolicy.MAX_COMIC_SERIES_CACHE_ENTRIES + 100
                        )
                        if (oldIds.isNotEmpty()) {
                            db.comicSeriesDao().deleteMembersBySeriesIdsSync(oldIds)
                            db.comicSeriesDao().deleteSeriesByIdsSync(oldIds)
                        }
                    }
                    val docProgCount = db.docReadingProgressDao().countSync()
                    if (docProgCount > StorageBudgetPolicy.MAX_DOC_PROGRESS_ENTRIES) {
                        db.docReadingProgressDao().deleteOldestSync(
                            docProgCount - StorageBudgetPolicy.MAX_DOC_PROGRESS_ENTRIES + 100
                        )
                    }

                    val otherBytes = imageCacheBytes(appCtx) + docCacheBytes(appCtx) + galleryPageCacheBytes(appCtx)
                    var dbBytes = FurFlixHistoryDatabase.diskSizeBytes(appCtx)
                    if (!StorageBudgetPolicy.needsDbEviction(dbBytes, otherBytes, configuredLimit, usable)) {
                        return@runCatching
                    }

                    var rounds = 0
                    while (rounds < 20 &&
                        StorageBudgetPolicy.needsDbEviction(dbBytes, otherBytes, configuredLimit, usable)
                    ) {
                        rounds++
                        var removed = db.submissionStatsDao().deleteOldestUnvisitedSync(500)
                        if (removed == 0) {
                            val oldSeriesIds = db.comicSeriesDao().oldestSeriesIdsSync(200)
                            if (oldSeriesIds.isNotEmpty()) {
                                db.comicSeriesDao().deleteMembersBySeriesIdsSync(oldSeriesIds)
                                removed = db.comicSeriesDao().deleteSeriesByIdsSync(oldSeriesIds)
                            }
                        }
                        if (removed == 0) removed = db.recImpressionDao().deleteOldestSync(500)
                        if (removed == 0) removed = db.recActivityDao().deleteOldestSync(500)
                        if (removed == 0) removed = db.submissionStatsDao().deleteOldestVisitedSync(250)
                        if (removed == 0) removed = db.recSeedDao().deleteOldestSync(250)
                        if (removed == 0) break
                        evictedAny = true
                        db.reclaimSpace()
                        dbBytes = FurFlixHistoryDatabase.diskSizeBytes(appCtx)
                    }
                    finalDbBytes = dbBytes
                }
            }
        }
        // Reload in-memory stores strictly AFTER releasing trimMutex to prevent re-entrant deadlocks
        if (evictedAny) {
            AppLog.info("StorageBudget", "Trimmed history DB under cache limit -> ${finalDbBytes}B")
            runCatching { CardStatsCache.getInstance(appCtx).reloadFromDatabase() }
            runCatching { RecommendationSignalStore.getInstance(appCtx).reloadFromDatabase() }
        }
    }
}
