package com.furflix.app.data.log

import okhttp3.Response
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 诊断日志辅助：脱敏提取 HTTP 响应头摘要，并对图片/网络异常做结构化归因
 * （区分 HTTP 状态码、超时、连接异常、解码错误）。
 */
object LogHttpSummary {

    private val INTERESTING_HEADERS = listOf(
        "content-type",
        "content-length",
        "cf-ray",
        "cf-mitigated",
        "cf-cache-status",
        "fa-upstream",
        "server",
        "location",
        "retry-after",
        "cache-control",
        "x-cache"
    )

    /** 提取安全诊断响应头；`Set-Cookie` 仅记 cookie 键名，绝不落盘真实凭证值。 */
    fun formatResponseHeaders(response: Response): String {
        val parts = ArrayList<String>(8)
        for (name in INTERESTING_HEADERS) {
            val value = response.header(name)?.trim()
            if (!value.isNullOrEmpty()) {
                parts.add("$name=$value")
            }
        }
        val setCookies = response.headers("Set-Cookie")
        if (setCookies.isNotEmpty()) {
            val cookieNames = setCookies.mapNotNull { raw ->
                raw.substringBefore('=').trim().takeIf { it.isNotEmpty() }
            }.distinct()
            if (cookieNames.isNotEmpty()) {
                parts.add("set-cookie-keys=${cookieNames.joinToString(",")}")
            }
        }
        return if (parts.isEmpty()) "headers=none" else parts.joinToString(", ")
    }

    enum class FailureKind {
        HTTP_STATUS,
        TIMEOUT,
        NETWORK,
        DECODE_ERROR,
        UNKNOWN
    }

    data class FailureDiagnosis(
        val kind: FailureKind,
        val httpCode: Int? = null,
        val summary: String
    )

    /** 沿异常因果链识别图片/资源加载失败根因。 */
    fun classifyThrowable(t: Throwable?): FailureDiagnosis {
        if (t == null) return FailureDiagnosis(FailureKind.UNKNOWN, summary = "Unknown error")
        var cur: Throwable? = t
        repeat(6) {
            val c = cur ?: return@repeat
            val className = c.javaClass.name
            if (className == "coil3.network.HttpException") {
                val code = runCatching {
                    val resp = c.javaClass.getMethod("getResponse").invoke(c)
                    resp?.javaClass?.getMethod("getCode")?.invoke(resp) as? Int
                }.getOrNull()
                if (code != null) {
                    return FailureDiagnosis(
                        kind = FailureKind.HTTP_STATUS,
                        httpCode = code,
                        summary = "HTTP $code"
                    )
                }
            }
            if (c is SocketTimeoutException) {
                return FailureDiagnosis(
                    kind = FailureKind.TIMEOUT,
                    summary = "Timeout (${c.javaClass.simpleName}: ${c.message.orEmpty()})"
                )
            }
            if (c is UnknownHostException || c is ConnectException || c is SSLException) {
                return FailureDiagnosis(
                    kind = FailureKind.NETWORK,
                    summary = "Network (${c.javaClass.simpleName}: ${c.message.orEmpty()})"
                )
            }
            if (className.contains("DecodeException", ignoreCase = true) ||
                c is OutOfMemoryError ||
                (c.message?.contains("decode", ignoreCase = true) == true) ||
                (c.message?.contains("bitmap", ignoreCase = true) == true) ||
                (c.message?.contains("corrupt", ignoreCase = true) == true) ||
                (c.message?.contains("gif", ignoreCase = true) == true)
            ) {
                return FailureDiagnosis(
                    kind = FailureKind.DECODE_ERROR,
                    summary = "DecodeError (${c.javaClass.simpleName}: ${c.message.orEmpty()})"
                )
            }
            if (c is InterruptedIOException && c.message?.contains("timeout", ignoreCase = true) == true) {
                return FailureDiagnosis(
                    kind = FailureKind.TIMEOUT,
                    summary = "Timeout (${c.message.orEmpty()})"
                )
            }
            cur = c.cause
        }
        // 第二遍兜底普通 IOException（放在具体子类与 HTTP/Decode 之后）
        cur = t
        repeat(6) {
            val c = cur ?: return@repeat
            if (c is java.io.IOException) {
                return FailureDiagnosis(
                    kind = FailureKind.NETWORK,
                    summary = "IO (${c.javaClass.simpleName}: ${c.message.orEmpty()})"
                )
            }
            cur = c.cause
        }
        return FailureDiagnosis(
            kind = FailureKind.UNKNOWN,
            summary = "${t.javaClass.simpleName}: ${t.message.orEmpty()}".take(160)
        )
    }
}
