package com.furflix.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 取消路径回归：`awaitUse` 在读取 body 期间被取消时，必须同时
 *  1. `Call.cancel()` 通知底层连接中断（不依赖 body.close 的副作用）；
 *  2. `response.use` 负责关闭 body（不依赖 Call.cancel 代劳）。
 *
 * 测试用自定义 Call 故意让 `cancel()` 不关闭 body，并单独记录调用，
 * 从而分别验证两个契约。
 */
class CrawlerResponseTest {

    @Test
    fun `cancelling while reading body cancels call and closes response exactly once`() = runBlocking {
        val call = RealBlockingCall()
        val requestJob = launch(Dispatchers.IO) {
            call.awaitUse { it.body.readBoundedText(32) }
        }

        assertTrue(call.source.entered.await(5, TimeUnit.SECONDS))
        requestJob.cancelAndJoin()

        assertTrue("Call.cancel() must reach the underlying call", call.cancelObserved.await(5, TimeUnit.SECONDS))
        assertTrue("body must be closed by response.use", call.source.closedLatch.await(5, TimeUnit.SECONDS))
        assertTrue(call.source.closed.get())
        assertEquals(1, call.source.closeCount.get())
    }

    /**
     * A Call that enqueues a callback with a real [Response] whose body blocks until
     * [cancel] or [BlockingSource.close] unblocks it. [cancel] intentionally does NOT
     * close the body, so closure proves `response.use` owns cleanup.
     */
    private class RealBlockingCall : Call by OkHttpClient().newCall(
        Request.Builder().url("https://example.test/").build()
    ) {
        private val request = Request.Builder().url("https://example.test/").build()
        val source = BlockingSource()
        val cancelObserved = CountDownLatch(1)
        private val canceled = AtomicBoolean(false)

        override fun enqueue(responseCallback: Callback) {
            Thread {
                val response = Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(object : ResponseBody() {
                        override fun contentType(): MediaType? = null
                        override fun contentLength(): Long = -1L
                        override fun source(): BufferedSource = source.buffer()
                    })
                    .build()
                responseCallback.onResponse(this, response)
            }.start()
        }

        override fun cancel() {
            canceled.set(true)
            cancelObserved.countDown()
            source.unblock()
        }

        override fun isCanceled(): Boolean = canceled.get()

        override fun clone(): Call = RealBlockingCall()
    }

    private class BlockingSource : Source {
        val entered = CountDownLatch(1)
        private val unblocked = CountDownLatch(1)
        val closedLatch = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        val closeCount = java.util.concurrent.atomic.AtomicInteger(0)

        fun unblock() = unblocked.countDown()

        override fun read(sink: Buffer, byteCount: Long): Long {
            entered.countDown()
            unblocked.await()
            throw IOException("Canceled")
        }

        override fun timeout(): Timeout = Timeout.NONE

        override fun close() {
            closeCount.incrementAndGet()
            closed.set(true)
            closedLatch.countDown()
            unblocked.countDown()
        }
    }
}
