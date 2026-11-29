package com.furflix.app.translate.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class TranslationSchedulerTest {

    @Test
    fun `higher priority waiters acquire concurrency slot before lower priority ones`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = TranslationTaskScheduler(scope)
        val acquisitionOrder = Collections.synchronizedList(mutableListOf<String>())
        val allAcquired = CompletableDeferred<Unit>()

        // 占满唯一的并发槽位
        scheduler.acquireSlot(maxConcurrency = 1, priority = TranslationPriority.VIEWPORT_PRIMARY)

        val jobs = listOf(
            "PREFETCH" to TranslationPriority.PREFETCH_WINDOW,
            "VIEWPORT_ITEM" to TranslationPriority.VIEWPORT_ITEM,
            "MANUAL" to TranslationPriority.MANUAL,
        ).map { (label, priority) ->
            launch {
                scheduler.acquireSlot(maxConcurrency = 1, priority = priority)
                acquisitionOrder.add(label)
                scheduler.releaseSlot()
                if (acquisitionOrder.size == 3) {
                    allAcquired.complete(Unit)
                }
            }
        }

        // 让三个等待协程都进入 PriorityQueue
        delay(60)
        scheduler.releaseSlot()
        allAcquired.await()
        jobs.forEach { it.join() }

        assertEquals(listOf("MANUAL", "VIEWPORT_ITEM", "PREFETCH"), acquisitionOrder.toList())
        scope.cancel()
    }

    @Test
    fun `cancelling suspended slot waiter does not leak concurrency permit`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = TranslationTaskScheduler(scope)

        scheduler.acquireSlot(maxConcurrency = 1, priority = TranslationPriority.VIEWPORT_PRIMARY)

        val queuedWaiter = launch {
            scheduler.acquireSlot(maxConcurrency = 1, priority = TranslationPriority.VIEWPORT_ITEM)
        }
        delay(40)
        queuedWaiter.cancel()
        queuedWaiter.join()

        val followerAcquired = CompletableDeferred<Unit>()
        val follower = launch {
            scheduler.acquireSlot(maxConcurrency = 1, priority = TranslationPriority.PREFETCH_WINDOW)
            followerAcquired.complete(Unit)
            scheduler.releaseSlot()
        }
        delay(40)
        scheduler.releaseSlot()
        followerAcquired.await()
        follower.join()

        // 槽位应完全归还，可再次直接获取
        scheduler.acquireSlot(maxConcurrency = 1, priority = TranslationPriority.MANUAL)
        scheduler.releaseSlot()
        scope.cancel()
    }

    @Test
    fun `cancelling all callers aborts shared deduplicated task while partial cancel preserves it`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = TranslationTaskScheduler(scope)

        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val aborted = CompletableDeferred<Boolean>()

        val callerA = launch {
            scheduler.runDeduplicated("same_key", TranslationPriority.VIEWPORT_ITEM) {
                started.complete(Unit)
                try {
                    gate.await()
                    "done"
                } catch (e: CancellationException) {
                    aborted.complete(true)
                    throw e
                }
            }
        }
        started.await()

        val callerB = launch {
            scheduler.runDeduplicated("same_key", TranslationPriority.MANUAL) {
                gate.await()
                "done"
            }
        }
        delay(40)

        // 仅取消 callerA，callerB 仍在等待：底层任务不得中止
        callerA.cancel()
        callerA.join()
        assertFalse(aborted.isCompleted)
        assertEquals(1, scheduler.activeInFlightCount())

        // 全部等待方均取消后，底层任务立即中止并清理登记表
        callerB.cancel()
        callerB.join()
        assertTrue(aborted.await())
        assertEquals(0, scheduler.activeInFlightCount())
        scope.cancel()
    }

    @Test
    fun `higher priority waiter escalates deduplicated in-flight task priority`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = TranslationTaskScheduler(scope)

        val blockEntered = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()
        val observedPriority = CompletableDeferred<TranslationPriority>()

        val firstCaller = launch {
            scheduler.runDeduplicated("shared", TranslationPriority.PREFETCH_WINDOW) { currentPriority ->
                blockEntered.complete(Unit)
                releaseGate.await()
                observedPriority.complete(currentPriority())
                "ok"
            }
        }
        blockEntered.await()

        val escalatedCaller = launch {
            scheduler.runDeduplicated("shared", TranslationPriority.MANUAL) { _ ->
                "unexpected"
            }
        }
        delay(40)
        releaseGate.complete(Unit)

        assertEquals(TranslationPriority.MANUAL, observedPriority.await())
        firstCaller.join()
        escalatedCaller.join()
        assertEquals(0, scheduler.activeInFlightCount())
        scope.cancel()
    }
}
