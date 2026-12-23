package com.furflix.app.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import org.json.JSONObject
import java.io.File

data class CachedAudioEntry(
    val cacheKey: String,
    val url: String,
    val postId: String,
    val title: String,
    val artist: String,
    val artistUsername: String,
    val coverUrl: String?,
    val cachedBytes: Long,
    val totalBytes: Long,
    val lastTouchedMs: Long
) {
    fun toAudioTrack(): AudioTrack = AudioTrack(
        postId = postId.ifBlank { cacheKey },
        title = title,
        artist = artist,
        coverUrl = coverUrl,
        url = url.ifBlank { cacheKey },
        artistUsername = artistUsername
    )
}

/**
 * 音频作品的本地磁盘缓存（media3 SimpleCache）。
 *
 * 解决两件事：一是"重复进入详情页重复下载"——音频直链按 URL 建索引，首次播放
 * 边下边播并落盘，再次播放直接读本地（零网络）；二是"听了半截退出的流量白花"
 * ——media3 的缓存支持断点续传，重播从中断处续拉。
 *
 * 配额由 LRU 淘汰器自管（[MAX_BYTES]），所以不需要 [com.furflix.app.data.local.CacheJanitor]
 * 再修剪一次（它与文档缓存那种"按 TTL 手动 trim"的模型不同）。
 *
 * SimpleCache 要求同一目录在进程内只有一个实例（目录里含索引与锁文件，重复打开
 * 会抛异常），故这里做进程级单例。
 *
 * SimpleCache / StandaloneDatabaseProvider 等均标了 media3 的 `@UnstableApi`，
 * 本对象整体接受该 opt-in。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object AudioCache {

    private const val DIR_NAME = "audio_cache"
    private const val META_PREFS = "audio_cache_meta_v1"

    /** 音频缓存上限 512MB：无损单曲约 30–60MB，够装十几张专辑，超限按 LRU 淘汰。 */
    private const val MAX_BYTES = 512L * 1024 * 1024

    @Volatile
    private var instance: SimpleCache? = null

    /** 取（必要时创建）缓存实例，可跨线程调用。 */
    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val app = context.applicationContext
            val created = SimpleCache(
                File(app.cacheDir, DIR_NAME),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(app)
            )
            instance = created
            return created
        }
    }

    /** 记录正在缓冲/播放的音频元数据，供「已下载 → 已缓存 → 音频列表」离线回放展示。 */
    fun recordTrackMetadata(context: Context, url: String, track: AudioTrack) {
        val key = url.trim()
        if (key.isBlank()) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            val json = JSONObject().apply {
                put("url", key)
                put("postId", track.postId)
                put("title", track.title)
                put("artist", track.artist)
                put("artistUsername", track.artistUsername)
                put("coverUrl", track.coverUrl.orEmpty())
                put("savedAt", System.currentTimeMillis())
            }
            prefs.edit().putString(key, json.toString()).apply()
        }
    }

    /** 列出 SimpleCache 中真实存在的全部音频缓存条目，按最近播放时间倒序排列。 */
    fun listCachedAudios(context: Context): List<CachedAudioEntry> {
        val app = context.applicationContext
        val cache = runCatching { get(app) }.getOrNull() ?: return emptyList()
        val prefs = app.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        val result = ArrayList<CachedAudioEntry>(keys.size)
        for (key in keys) {
            val spans = runCatching { cache.getCachedSpans(key) }.getOrNull() ?: continue
            var cachedBytes = 0L
            var lastTouch = 0L
            for (sp in spans) {
                if (sp.isCached && sp.length > 0L) {
                    cachedBytes += sp.length
                    if (sp.lastTouchTimestamp > lastTouch) lastTouch = sp.lastTouchTimestamp
                }
            }
            if (cachedBytes <= 0L) continue
            val totalLen = runCatching {
                ContentMetadata.getContentLength(cache.getContentMetadata(key))
            }.getOrDefault(-1L)
            val meta = prefs.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val fallbackTitle = key.substringBefore('?').substringAfterLast('/')
                .substringBeforeLast('.')
                .replace('_', ' ')
                .ifBlank { "Audio" }
            val url = meta?.optString("url").orEmpty().ifBlank { key }
            val savedAt = meta?.optLong("savedAt", 0L) ?: 0L
            result.add(
                CachedAudioEntry(
                    cacheKey = key,
                    url = url,
                    postId = meta?.optString("postId").orEmpty(),
                    title = meta?.optString("title").orEmpty().ifBlank { fallbackTitle },
                    artist = meta?.optString("artist").orEmpty(),
                    artistUsername = meta?.optString("artistUsername").orEmpty(),
                    coverUrl = meta?.optString("coverUrl").orEmpty().ifBlank { null },
                    cachedBytes = cachedBytes,
                    totalBytes = totalLen,
                    lastTouchedMs = maxOf(lastTouch, savedAt)
                )
            )
        }
        return result.sortedByDescending { it.lastTouchedMs }
    }

    /** 删除单条音频缓存资源（及其元数据）。 */
    fun removeCachedAudio(context: Context, cacheKey: String) {
        val app = context.applicationContext
        runCatching { get(app).removeResource(cacheKey) }
        runCatching {
            app.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
                .edit().remove(cacheKey).apply()
        }
    }

    /**
     * 清空缓存：先释放实例（否则文件被占用删不掉），再删目录，下次访问自动重建。
     * **调用前必须先停止播放**（[PlaybackController.stop]）——播放器仍持有该缓存时
     * 释放会打断读取。
     */
    fun clear(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            instance?.release()
            instance = null
        }
        runCatching { File(app.cacheDir, DIR_NAME).deleteRecursively() }
        runCatching {
            app.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
    }
}
