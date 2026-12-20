package com.furflix.app.data.remote

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import kotlin.coroutines.resume

/**
 * 抓取链路的响应读取工具（2026-12 实测驱动）。
 *
 * ## 为什么不是 `awaitExecute().use { it.body.string() }`
 *
 * 旧写法的顺序是「先 resume 协程、再在外层 use 里读 body」。协程一旦被取消
 * （切页/滑走/超时），resume 之后的读取会落在无人持有的 Response 上：`use` 仍会
 * 关闭，但**取消判定与 body 读取之间没有原子性**——取消可能插在 resume 与 use
 * 之间，此时 body 已从连接池取出却没人关，只能等 GC 或空闲连接回收。高频翻页时
 * 这会累积成 fd 与连接池泄漏。
 *
 * 本实现把 `response.use(read)` 整体放进 [Callback.onResponse]，读完（或抛错）
 * 之后才 resume：[Continuation.isActive] 为 false 就只关不读，取消路径不再有窗口。
 *
 * ## 为什么要有界
 *
 * 实测 FA 文档响应**全部是 chunked、`Content-Length: null`**（home/browse/search/
 * userpage/view/gallery 七类页面无一例外），因此「按声明长度预判」永远无效，
 * 只能流式计数。`view/1/` 实测解码后 2,043,981 字节，超过上限的真正异常页不应
 * 被整份读进堆。
 */
internal suspend fun <T> Call.awaitUse(read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    runCatching { response.close() }
                    return
                }
                continuation.resumeWith(runCatching { response.use(read) })
            }
        })
    }

/**
 * 有界读取正文（按**解码后**字节计）。
 *
 * `Content-Length` 在 FA 上恒为 null（chunked），且即便存在也只描述压缩表示，
 * 所以上限判定必须发生在解码后的 source 上：先 `request(maxBytes + 1)` 探测，
 * 能凑满即超限，直接抛 [CrawlerBodyLimitException]，不做全量载入。
 */
internal fun ResponseBody.readBoundedText(maxBytes: Int): String {
    require(maxBytes > 0) { "maxBytes must be positive" }
    val source = source()
    if (contentLength() > maxBytes || source.request(maxBytes + 1L)) {
        throw CrawlerBodyLimitException(maxBytes)
    }
    return string()
}

/** 正文超过抓取上限（不是网络错误，重试无意义）。 */
internal class CrawlerBodyLimitException(maxBytes: Int) :
    IOException("Response body exceeds the $maxBytes-byte crawler limit")
