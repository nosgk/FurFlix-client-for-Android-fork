package com.furflix.app.data.local

import android.content.Context
import com.furflix.app.data.model.CardStats
import com.furflix.app.data.model.Submission
import com.furflix.app.data.remote.CloudflareBlockedException
import com.furflix.app.data.remote.CloudflareChallengeException
import com.furflix.app.data.remote.ScrapeThrottle
import com.furflix.app.data.remote.withScrapePriority
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 视口优先的统计回填调度器（Module 2 重构）：
 *  - FA 列表页 HTML 不含 fav/view/comment 与文件扩展名，回填靠抓详情页；
 *  - **严禁整页 72 项无界后台抓取**：由 UI [ViewportStatsWarmEffect] 仅在停滚稳态后
 *    投喂当前可视视口（最多 [MAX_VIEWPORT_BATCH] 项），快滑/切 tab/离开页面立即 cancel；
 *  - 未实际发起请求的条目绝不预先标为 attempted——取消后回滚仍可被正常补抓；
 *  - 停在某一屏完成可见项回填后，后台队列彻底归于平静，零持续流量与 IO。
 */
object CardStatsPrefetcher {

    /** 并发详情抓取槽位上限（实际出站受 ScrapeThrottle BACKGROUND 半窗动态兜底，前台点击随时抢占） */
    private const val CONCURRENCY = 5

    /** 单工作协程两次抓取之间的轻间隔（节律与防 503 已统一由 ScrapeThrottle 后台优先级兜底） */
    private const val PACING_MS = 40L

    /** 单次视口批次上限（超出丢弃，只处理当前可见区及紧邻预读） */
    private const val MAX_VIEWPORT_BATCH = 24

    /** 攒批下限 */
    private const val FLUSH_MIN_BATCH = 2

    /** 攒批时限 */
    private const val FLUSH_INTERVAL_MS = 250L

    /** 瞬时网络失败冷却期：过期后滑回视口允许重试，避免永久空心 */
    private const val FAILURE_COOLDOWN_MS = 90_000L

    /** CF 拦截/限流短冷却 */
    private const val RATE_LIMIT_COOLDOWN_MS = 30_000L

    /** 未到访预热条目的新鲜期：期内重投喂不再重抓（internal 供单测对照） */
    internal const val PREFETCH_TTL_MS = 6L * 60 * 60 * 1000

    private const val MAX_ATTEMPTED = 4096

    private val attempted = LinkedHashSet<String>()
    private val failedCooldown = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(CONCURRENCY)

    /**
     * 预热必要性判定（纯函数，供单测）：无缓存 → 抓；真实到访过的历史条目 →
     * 数据权威且新鲜，永不重抓；旧版无时间戳条目 → 视为过期补抓一轮；
     * 其余按 TTL。
     */
    fun needsPrefetch(existing: CardStats?, now: Long): Boolean {
        if (existing == null) return true
        if (existing.visited) return false
        if (existing.fetchedAt <= 0L) return true
        return now - existing.fetchedAt >= PREFETCH_TTL_MS
    }

    /**
     * 仅对传入（视口可见）的一小批 id 做去重、TTL 跳过与有界抓取。
     * 协程取消时立即停止排队的后续条目，并在 [NonCancellable] 上下文将已完成条目落库。
     */
    suspend fun prefetch(
        context: Context,
        ids: List<String>,
        onBatchResolved: suspend (List<Pair<String, Submission>>) -> Unit = { _ -> }
    ) = withContext(Dispatchers.IO) {
        val nowStart = System.currentTimeMillis()
        val uniqueCandidates = synchronized(attempted) {
            if (attempted.size > MAX_ATTEMPTED) attempted.clear()
            if (failedCooldown.size > MAX_ATTEMPTED) failedCooldown.clear()
            ids.asSequence()
                .filter { id ->
                    if (id.isEmpty() || id in attempted) return@filter false
                    val retryAfter = failedCooldown[id]
                    if (retryAfter != null && retryAfter > nowStart) return@filter false
                    true
                }
                .distinct()
                .take(MAX_VIEWPORT_BATCH)
                .toList()
        }
        if (uniqueCandidates.isEmpty()) return@withContext

        val appContext = context.applicationContext
        val repository = FurRepository.getInstance(appContext)
        val cache = CardStatsCache.getInstance(appContext)

        val snapshot = cache.snapshot()
        val now = System.currentTimeMillis()
        val pendingIds = uniqueCandidates.filter { id ->
            val need = needsPrefetch(snapshot[id], now)
            // 已新鲜命中缓存的标记进 attempted，后续滑过免再扫快照
            if (!need) synchronized(attempted) { attempted.add(id) }
            need
        }
        if (pendingIds.isEmpty()) return@withContext
        com.furflix.app.data.log.AppLog.debug(
            "CardStatsPrefetch",
            "Scheduling viewport stats prefetch count=${pendingIds.size} (ids=${pendingIds.take(4).joinToString(",")})"
        )

        val pending = ConcurrentHashMap<String, Submission>()
        val lastFlushAt = AtomicLong(0L)
        val flushMutex = Mutex()

        suspend fun flush() {
            flushMutex.withLock {
                if (pending.isEmpty()) return
                val batchIds = pending.keys.toList()
                val batch = batchIds.mapNotNull { id -> pending[id]?.let { id to it } }
                batchIds.forEach { pending.remove(it) }
                if (batch.isEmpty()) return
                lastFlushAt.set(System.currentTimeMillis())
                try {
                    onBatchResolved(batch)
                    if (repository.isLoggedIn()) {
                        KnownFavoritesStore.getInstance(appContext)
                            .applyObservedStates(batch.map { (id, sub) -> id to sub.isFavorited })
                    }
                    cache.putAll(
                        batch.associate { (id, sub) -> id to CardStats.of(sub, visited = false) },
                        preserveVisited = true
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 单批统计落库异常不中断视口渲染，后续再访仍可重填
                    com.furflix.app.data.log.AppLog.debug(
                        "CardStatsPrefetcher",
                        "batch persist skipped: ${e.javaClass.simpleName}"
                    )
                }
            }
        }

        try {
            // 按视觉顺序固定 worker 池消费，确保屏幕上方优先点亮；全程标记 BACKGROUND 优先级，
            // 用户点击打开作品/画廊时立即让出文档车道并发与 HTTP/3 流优先级。
            withScrapePriority(ScrapeThrottle.Priority.BACKGROUND) {
                val nextIndex = AtomicInteger(0)
                val workerCount = minOf(CONCURRENCY, pendingIds.size)
                coroutineScope {
                    repeat(workerCount) {
                        launch {
                            while (true) {
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= pendingIds.size) break
                                val id = pendingIds[idx]
                                var backedOff = false
                                slots.withPermit {
                                    if (synchronized(attempted) { id in attempted }) return@withPermit
                                    com.furflix.app.data.lifecycle.AppLifecycleTracker.suspendUntilForeground()
                                    val sub = try {
                                        repository.getSubmission(id, loadStoryText = false)
                                    } catch (e: CancellationException) {
                                        // 取消时不记录 attempted：卡片滑回视口仍可重新补抓
                                        throw e
                                    } catch (_: CloudflareChallengeException) {
                                        failedCooldown[id] = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
                                        backedOff = true
                                        null
                                    } catch (_: CloudflareBlockedException) {
                                        failedCooldown[id] = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
                                        backedOff = true
                                        null
                                    } catch (_: IOException) {
                                        failedCooldown[id] = System.currentTimeMillis() + FAILURE_COOLDOWN_MS
                                        null
                                    } catch (_: Exception) {
                                        // 解析失败本轮记 attempted，避免死循环重撞
                                        synchronized(attempted) { attempted.add(id) }
                                        null
                                    }
                                    if (sub != null) {
                                        failedCooldown.remove(id)
                                        synchronized(attempted) { attempted.add(id) }
                                        pending[id] = sub
                                        if (pending.size >= FLUSH_MIN_BATCH ||
                                            System.currentTimeMillis() - lastFlushAt.get() >= FLUSH_INTERVAL_MS
                                        ) {
                                            flush()
                                        }
                                    } else if (!failedCooldown.containsKey(id)) {
                                        synchronized(attempted) { attempted.add(id) }
                                    }
                                    delay(if (backedOff) 800L else PACING_MS)
                                }
                                if (backedOff) break
                            }
                        }
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { flush() }
        }
    }
}
