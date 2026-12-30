package com.furay.app.player

import android.content.Context
import android.util.Log
import android.util.LruCache
import com.furay.app.data.repository.FurRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * 音频直链按需解析：postId → 可播放直链。
 *
 * 为什么需要它：画师/文件夹列表项来自 `figure` 解析，只有 `/view/` 链接、没有
 * 原件直链（直链只在详情页的下载锚里）。开播前逐条抓详情会让"播放全部"等很久，
 * 所以队列只存 postId，轮到哪条解析哪条。
 *
 * 结果按 postId 缓存在有界内存 LRU 里（一次会话内不重复抓）；失败返回 null 由调用方跳过。
 */
object AudioUrlResolver {

    private const val TAG = "AudioUrlResolver"
    private const val MAX_CACHE_ENTRIES = 512
    private const val MAX_LOCK_ENTRIES = 64

    private val cache = LruCache<String, String>(MAX_CACHE_ENTRIES)

    /** 同一 postId 的并发解析折叠为一次请求。 */
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun cached(postId: String): String? =
        postId.takeIf { it.isNotBlank() }?.let { cache.get(it) }

    suspend fun resolve(context: Context, postId: String): String? {
        if (postId.isBlank()) return null
        cache.get(postId)?.let { return it }
        if (locks.size > MAX_LOCK_ENTRIES) {
            locks.entries.removeIf { !it.value.isLocked }
        }
        val appCtx = context.applicationContext
        val lock = locks.getOrPut(postId) { Mutex() }
        return lock.withLock {
            cache.get(postId)?.let { return@withLock it }
            val url = try {
                FurRepository.getInstance(appCtx).getSubmission(postId)
                    ?.let { it.fileUrl.ifEmpty { it.fullImageUrl } }
                    ?.takeIf { it.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "resolve failed for $postId: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (url != null) cache.put(postId, url)
            url
        }
    }

    /** 预热（播放前把下一条准备好，切歌不卡）。 */
    suspend fun prefetch(context: Context, postId: String) {
        if (postId.isBlank() || cache.get(postId) != null) return
        try {
            resolve(context, postId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "prefetch failed for $postId: ${e.javaClass.simpleName}")
        }
    }
}
