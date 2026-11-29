package com.furflix.app.translate.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * 翻译任务调度器（纯 Kotlin 实现，可独立做 JVM 单测）：
 * 1. 按 [TranslationPriority] + FIFO 顺序分配全局并发槽位；
 * 2. 槽位等待被取消时安全退队，若已被移交所有权则归还许可，杜绝 permit 泄漏；
 * 3. 对同 key 请求做引用计数单飞去重：支持优先级提升，全部等待方取消后立即中止底层在飞任务。
 */
internal class TranslationTaskScheduler(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private class SlotWaiter(
        val seq: Long,
        val priorityRank: Int,
        val deferred: CompletableDeferred<Unit>,
    ) : Comparable<SlotWaiter> {
        override fun compareTo(other: SlotWaiter): Int {
            val rankCmp = priorityRank.compareTo(other.priorityRank)
            return if (rankCmp != 0) rankCmp else seq.compareTo(other.seq)
        }
    }

    private class InFlightEntry<T>(
        val deferred: Deferred<T>,
        val minPriorityRank: AtomicInteger,
        var waiters: Int = 0,
    )

    private val slotMutex = Mutex()
    private var activeSlots = 0
    private var nextSeq = 0L
    private val slotWaiters = PriorityQueue<SlotWaiter>()

    private val intervalMutex = Mutex()
    private var hasStartedAny = false
    private var lastStartAt = 0L

    private val inFlightLock = Any()
    private val inFlightEntries = HashMap<String, InFlightEntry<*>>()

    suspend fun acquireSlot(maxConcurrency: Int, priority: TranslationPriority) {
        val limit = maxConcurrency.coerceAtLeast(1)
        val waiter = slotMutex.withLock {
            if (activeSlots < limit) {
                activeSlots++
                null
            } else {
                SlotWaiter(
                    seq = nextSeq++,
                    priorityRank = priority.rank,
                    deferred = CompletableDeferred(),
                ).also { slotWaiters.add(it) }
            }
        } ?: return

        try {
            waiter.deferred.await()
        } catch (e: CancellationException) {
            val removedBeforeGrant = withContext(NonCancellable) {
                slotMutex.withLock { slotWaiters.remove(waiter) }
            }
            if (!removedBeforeGrant && waiter.deferred.isCompleted) {
                // 许可刚由 releaseSlot 移交给本 waiter 但尚未来得及消费，归还槽位防泄漏
                withContext(NonCancellable) { releaseSlot() }
            }
            throw e
        }
    }

    suspend fun releaseSlot() {
        slotMutex.withLock {
            val next = slotWaiters.poll()
            if (next != null) {
                next.deferred.complete(Unit)
            } else {
                activeSlots = (activeSlots - 1).coerceAtLeast(0)
            }
        }
    }

    suspend fun <T> withSlot(
        maxConcurrency: Int,
        priority: TranslationPriority,
        block: suspend () -> T,
    ): T {
        acquireSlot(maxConcurrency, priority)
        return try {
            block()
        } finally {
            withContext(NonCancellable) { releaseSlot() }
        }
    }

    suspend fun paceInterval(intervalMs: Int) {
        if (intervalMs <= 0) return
        intervalMutex.withLock {
            val now = nowMs()
            if (!hasStartedAny) {
                hasStartedAny = true
                lastStartAt = now
                return
            }
            val wait = lastStartAt + intervalMs - now
            if (wait > 0) {
                delay(wait)
                lastStartAt = nowMs()
            } else {
                lastStartAt = now
            }
        }
    }

    suspend fun <T> runDeduplicated(
        key: String,
        priority: TranslationPriority,
        block: suspend (currentPriority: () -> TranslationPriority) -> T,
    ): T {
        val entry = synchronized(inFlightLock) {
            @Suppress("UNCHECKED_CAST")
            val existing = inFlightEntries[key] as? InFlightEntry<T>
            if (existing != null && existing.deferred.isActive) {
                existing.waiters++
                existing.minPriorityRank.updateAndGet { cur -> minOf(cur, priority.rank) }
                existing
            } else {
                val rankHolder = AtomicInteger(priority.rank)
                lateinit var holder: InFlightEntry<T>
                val created = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        block { rankToPriority(rankHolder.get()) }
                    } finally {
                        synchronized(inFlightLock) {
                            if (inFlightEntries[key] === holder) {
                                inFlightEntries.remove(key)
                            }
                        }
                    }
                }
                holder = InFlightEntry(
                    deferred = created,
                    minPriorityRank = rankHolder,
                    waiters = 1,
                )
                inFlightEntries[key] = holder
                holder
            }
        }

        entry.deferred.start()
        return try {
            entry.deferred.await()
        } finally {
            var toCancel: Deferred<*>? = null
            synchronized(inFlightLock) {
                entry.waiters--
                if (entry.waiters <= 0) {
                    if (inFlightEntries[key] === entry) {
                        inFlightEntries.remove(key)
                    }
                    toCancel = entry.deferred
                }
            }
            toCancel?.cancel()
        }
    }

    internal fun activeInFlightCount(): Int = synchronized(inFlightLock) { inFlightEntries.size }

    private fun rankToPriority(rank: Int): TranslationPriority = when (rank) {
        TranslationPriority.MANUAL.rank -> TranslationPriority.MANUAL
        TranslationPriority.VIEWPORT_PRIMARY.rank -> TranslationPriority.VIEWPORT_PRIMARY
        TranslationPriority.VIEWPORT_ITEM.rank -> TranslationPriority.VIEWPORT_ITEM
        else -> TranslationPriority.PREFETCH_WINDOW
    }
}
