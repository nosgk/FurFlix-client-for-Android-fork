package com.furflix.app.data.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SingleFlightTest {

    @Test
    fun `concurrent callers on same key share one execution`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val start = CountDownLatch(1)
            val release = CompletableDeferred<Unit>()
            val calls = AtomicInteger()

            val first = async(Dispatchers.Default) {
                flight.run("key") {
                    calls.incrementAndGet()
                    start.countDown()
                    release.await()
                    "shared"
                }
            }
            assert(start.await(5, TimeUnit.SECONDS) || start.count == 0L)

            // Second caller arrives while first is in flight
            val second = async(Dispatchers.Default) {
                flight.run("key") {
                    calls.incrementAndGet()
                    "other"
                }
            }
            // Give second caller time to join
            kotlinx.coroutines.delay(50)
            release.complete(Unit)
            val results = awaitAll(first, second)
            assertEquals(listOf("shared", "shared"), results)
            assertEquals(1, calls.get())
            assertEquals(0, flight.inFlightCount())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `completed entry is not reused for a later call`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val first = flight.run("key") { "one" }
            val second = flight.run("key") { "two" }
            assertEquals("one", first)
            assertEquals("two", second)
            assertEquals(0, flight.inFlightCount())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `result is not shared between distinct keys`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val a = async { flight.run("a") { "A" } }
            val b = async { flight.run("b") { "B" } }
            assertEquals(listOf("A", "B"), awaitAll(a, b))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `cancelling one waiter keeps shared execution alive for other waiter`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val release = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val started = CountDownLatch(1)

            // Both waiters must use the same result type: the entry map is keyed by
            // string only and erases generics, so mixed types would share a Deferred.
            val first = async(Dispatchers.Default) {
                flight.run("key") {
                    calls.incrementAndGet()
                    started.countDown()
                    release.await()
                    "shared"
                }
            }
            assert(started.await(5, TimeUnit.SECONDS))

            val second = async(Dispatchers.Default) {
                flight.run("key") {
                    calls.incrementAndGet()
                    "second-block-should-not-run"
                }
            }
            kotlinx.coroutines.delay(50)
            first.cancel()
            release.complete(Unit)
            assertEquals("shared", withTimeout(5_000) { second.await() })
            assertEquals(1, calls.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `failed execution is removed and retried by next caller`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val calls = AtomicInteger()
            val error = runCatching {
                flight.run<Int>("key") {
                    calls.incrementAndGet()
                    throw IllegalStateException("boom")
                }
            }.exceptionOrNull()
            assertEquals("boom", error?.message)
            val value = flight.run("key") {
                calls.incrementAndGet()
                42
            }
            assertEquals(42, value)
            assertEquals(2, calls.get())
            assertEquals(0, flight.inFlightCount())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `two callers racing on a cold key run the block once`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val flight = SingleFlight(scope)
            val calls = AtomicInteger()
            val results = (1..32).map {
                async(Dispatchers.Default) {
                    flight.run("race") {
                        calls.incrementAndGet()
                        Thread.sleep(10)
                        "v"
                    }
                }
            }.awaitAll()
            assertEquals(List(32) { "v" }, results)
            assertEquals(1, calls.get())
        } finally {
            scope.cancel()
        }
    }
}
