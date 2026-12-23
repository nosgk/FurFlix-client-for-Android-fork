package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.local.db.CompactBinaryCodec
import com.furflix.app.data.local.db.FurFlixHistoryDatabase
import com.furflix.app.player.AudioCache
import com.furflix.app.player.CachedAudioEntry
import com.furflix.app.player.PlaybackController
import com.furflix.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CachedGalleryItem(
    val postId: String,
    val imageUrl: String,
    val localDataFile: File,
    val title: String,
    val author: String,
    val authorUsername: String,
    val sizeBytes: Long,
    val cachedAtMs: Long,
    val isFullRes: Boolean,
    val aspectRatio: Float
)

data class CachedBookItem(
    val entry: CachedDocEntry,
    val pageIndex: Int,
    val totalPages: Int
) {
    val progressFraction: Float
        get() = if (totalPages > 0) ((pageIndex + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * 本地离线缓存媒体扫描与管理器：
 * 为「已下载 → 已缓存」子页的「图库」「书库」「音频列表」三个栏目提供真实磁盘缓存聚合、
 * 元数据关联、单条清理与整栏清理能力。
 */
object CachedMediaScanner {

    /** 扫描真实 Coil 磁盘缓存中的画廊图片（原图优先，未命中原图则补充已落盘缩略图），零网络请求。 */
    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    suspend fun loadCachedGallery(context: Context): List<CachedGalleryItem> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val loader = ImageLoaderFactory.getInstance(app)
        val diskCache = loader.diskCache ?: return@withContext emptyList()
        val statsMap = runCatching { CardStatsCache.getInstance(app).snapshot() }.getOrDefault(emptyMap())
        val heroRows = runCatching {
            FurFlixHistoryDatabase.getInstance(app).heroUrlDao().getRecentSync(1500)
        }.getOrDefault(emptyList())

        val seenPostIds = HashSet<String>(heroRows.size + 128)
        val seenUrls = HashSet<String>(heroRows.size + 128)
        val results = ArrayList<CachedGalleryItem>(256)

        // 1) 优先扫描高分辨率原图（HeroUpgradeRegistry 持久化表）
        CompactBinaryCodec.withBatchDecoder { decoder ->
            for (row in heroRows) {
                val postId = row.submissionId.takeIf { it > 0L }?.toString() ?: continue
                val url = CompactBinaryCodec.decodeCompactUrl(
                    row.urlBlob,
                    decoder = decoder,
                    knownPostId = row.submissionId
                ).substringBefore('#').trim()
                if (url.isBlank() || !seenUrls.add(url)) continue

                val snapshot = runCatching { diskCache.openSnapshot(url) }.getOrNull() ?: continue
                snapshot.use { snap ->
                    val dataFile = snap.data.toFile()
                    if (!dataFile.isFile || dataFile.length() <= 0L) return@use
                    val stats = statsMap[postId]
                    val fallbackTitle = url.substringBefore('?').substringAfterLast('/')
                        .substringBeforeLast('.')
                        .replace('_', ' ')
                    results.add(
                        CachedGalleryItem(
                            postId = postId,
                            imageUrl = url,
                            localDataFile = dataFile,
                            title = stats?.title.orEmpty().ifBlank { fallbackTitle.ifBlank { "#$postId" } },
                            author = stats?.author.orEmpty(),
                            authorUsername = stats?.authorUsername.orEmpty(),
                            sizeBytes = dataFile.length(),
                            cachedAtMs = maxOf(dataFile.lastModified(), CompactBinaryCodec.epochSecToMs(row.updatedSec)),
                            isFullRes = true,
                            aspectRatio = stats?.ratio?.takeIf { it > 0.25f && it < 4f } ?: 1f
                        )
                    )
                    seenPostIds.add(postId)
                }
            }
        }

        // 2) 补充已缓存在 Coil 磁盘中的作品缩略图（跳过已有原图的作品，限制最近 600 条避免 IO 过重）
        val sortedStats = statsMap.entries
            .asSequence()
            .filter { (postId, stats) ->
                postId !in seenPostIds && stats.thumbnailUrl.isNotBlank()
            }
            .sortedByDescending { it.value.fetchedAt }
            .take(600)

        for ((postId, stats) in sortedStats) {
            val thumbUrl = stats.thumbnailUrl.substringBefore('#').trim()
            if (thumbUrl.isBlank() || !seenUrls.add(thumbUrl)) continue
            val snapshot = runCatching { diskCache.openSnapshot(thumbUrl) }.getOrNull() ?: continue
            snapshot.use { snap ->
                val dataFile = snap.data.toFile()
                if (!dataFile.isFile || dataFile.length() <= 0L) return@use
                results.add(
                    CachedGalleryItem(
                        postId = postId,
                        imageUrl = thumbUrl,
                        localDataFile = dataFile,
                        title = stats.title.ifBlank { "#$postId" },
                        author = stats.author,
                        authorUsername = stats.authorUsername,
                        sizeBytes = dataFile.length(),
                        cachedAtMs = maxOf(dataFile.lastModified(), stats.fetchedAt),
                        isFullRes = false,
                        aspectRatio = stats.ratio.takeIf { it > 0.25f && it < 4f } ?: 1f
                    )
                )
                seenPostIds.add(postId)
            }
        }

        results.sortedByDescending { it.cachedAtMs }
    }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    suspend fun deleteCachedGalleryItem(context: Context, item: CachedGalleryItem) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val loader = ImageLoaderFactory.getInstance(app)
        runCatching { loader.diskCache?.remove(item.imageUrl) }
        runCatching { loader.memoryCache?.remove(coil3.memory.MemoryCache.Key(item.imageUrl)) }
    }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    suspend fun clearCachedGallery(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val loader = ImageLoaderFactory.getInstance(app)
        runCatching { loader.memoryCache?.clear() }
        runCatching { loader.diskCache?.clear() }
    }

    /** 扫描 DocFileCache 中的全部缓存文档并关联 v3 数据库阅读进度与卡片元数据。 */
    suspend fun loadCachedBooks(context: Context): List<CachedBookItem> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val docs = DocFileCache.listCachedDocs(app)
        if (docs.isEmpty()) return@withContext emptyList()
        val statsMap = runCatching { CardStatsCache.getInstance(app).snapshot() }.getOrDefault(emptyMap())
        val progressDao = runCatching { FurFlixHistoryDatabase.getInstance(app).docReadingProgressDao() }.getOrNull()

        docs.map { raw ->
            val stats = raw.postId.takeIf { it.isNotBlank() }?.let { statsMap[it] }
            val enriched = raw.copy(
                title = raw.title.ifBlank { stats?.title.orEmpty() },
                author = raw.author.ifBlank { stats?.author.orEmpty() },
                coverUrl = raw.coverUrl.ifBlank { stats?.thumbnailUrl.orEmpty() }
            )
            val progressKey = CompactBinaryCodec.stableNegativeKey(
                enriched.url.ifBlank { "inline:${enriched.title}" }
            )
            val progress = runCatching { progressDao?.getSync(progressKey) }.getOrNull()
            CachedBookItem(
                entry = enriched,
                pageIndex = progress?.pageIndex ?: 0,
                totalPages = progress?.totalPages ?: 0
            )
        }
    }

    suspend fun deleteCachedBook(context: Context, item: CachedBookItem) = withContext(Dispatchers.IO) {
        DocFileCache.deleteCachedDoc(context.applicationContext, item.entry.fileName)
    }

    suspend fun clearCachedBooks(context: Context) = withContext(Dispatchers.IO) {
        DocFileCache.clearAll(context.applicationContext)
    }

    /** 扫描 Media3 SimpleCache 中的全部缓存音频流并补充作品卡片元数据。 */
    suspend fun loadCachedAudios(context: Context): List<CachedAudioEntry> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val entries = AudioCache.listCachedAudios(app)
        if (entries.isEmpty()) return@withContext emptyList()
        val statsMap = runCatching { CardStatsCache.getInstance(app).snapshot() }.getOrDefault(emptyMap())
        entries.map { entry ->
            val stats = entry.postId.takeIf { it.isNotBlank() }?.let { statsMap[it] }
            if (stats == null) {
                entry
            } else {
                entry.copy(
                    title = entry.title.ifBlank { stats.title },
                    artist = entry.artist.ifBlank { stats.author },
                    artistUsername = entry.artistUsername.ifBlank { stats.authorUsername },
                    coverUrl = entry.coverUrl ?: stats.thumbnailUrl.ifBlank { null }
                )
            }
        }
    }

    suspend fun deleteCachedAudio(context: Context, entry: CachedAudioEntry) {
        val playing = PlaybackController.state.value.track
        if (playing != null && (playing.url == entry.url || playing.url == entry.cacheKey)) {
            withContext(Dispatchers.Main) { PlaybackController.stop() }
        }
        withContext(Dispatchers.IO) {
            AudioCache.removeCachedAudio(context.applicationContext, entry.cacheKey)
        }
    }

    suspend fun clearCachedAudios(context: Context) {
        withContext(Dispatchers.Main) { PlaybackController.stop() }
        withContext(Dispatchers.IO) {
            AudioCache.clear(context.applicationContext)
        }
    }
}
