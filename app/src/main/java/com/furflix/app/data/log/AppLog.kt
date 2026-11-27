package com.furflix.app.data.log

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用日志中枢（设计借鉴 e1547 的 lib/logs 三件套，按本项目需求裁剪）：
 *  - 五档记录级别 [Level]（OFF 关闭全部记录），阈值持久化在 DataStore；
 *  - 内存环形缓冲 [buffer]（500 条，超限裁最旧），供设置页查看器实时读取；
 *  - 键名脱敏（cookie/token/key/password/session/secret 值替换为 [REDACTED]）；
 *  - 10 秒窗口去重：相同 (tag+message+level) 短时间刷屏时计数抑制。
 *
 * 使用约定：tag 用子系统名（"CFSilent"/"Download"/"Nav"...），与 android.util.Log
 * 的 tag 一致——本类是**应用级**日志（缓冲可查看/导出），不是 logcat 的替代。
 */
object AppLog {

    /** 记录级别（用户在设置页五档选择；OFF = 不记录任何条目） */
    enum class Level { DEBUG, INFO, WARNING, ERROR, OFF }

    data class Entry(
        val timeMillis: Long,
        val level: Level,
        val tag: String,
        val message: String
    )

    private const val MAX_ENTRIES = 500
    private const val DEDUPE_WINDOW_MS = 10_000L

    private val buffer = ArrayDeque<Entry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    /** 当前记录阈值（设置页写入；App 启动时从 DataStore 恢复） */
    @Volatile
    var level: Level = Level.INFO
        private set

    private val _levelFlow = MutableStateFlow(Level.INFO)
    val levelFlow: StateFlow<Level> = _levelFlow.asStateFlow()

    fun setLevel(l: Level) {
        level = l
        _levelFlow.value = l
    }

    fun debug(tag: String, message: String) = log(Level.DEBUG, tag, message)
    fun info(tag: String, message: String) = log(Level.INFO, tag, message)
    fun warning(tag: String, message: String) = log(Level.WARNING, tag, message)
    fun error(tag: String, message: String) = log(Level.ERROR, tag, message)

    fun log(l: Level, tag: String, message: String) {
        val threshold = level
        if (threshold == Level.OFF || l.ordinal < threshold.ordinal) return
        val clean = redact(message)
        val now = System.currentTimeMillis()
        synchronized(buffer) {
            // 去重：窗口期内相同内容只计数不打条（查最近一条同内容记录）
            val last = buffer.lastOrNull()
            if (last != null && last.level == l && last.tag == tag && last.message == clean &&
                now - last.timeMillis < DEDUPE_WINDOW_MS
            ) {
                buffer.removeLast()
                buffer.addLast(last.copy(timeMillis = now, message = "$clean ×${repeatCount(last, clean, now) + 1}"))
                publishLocked()
                return
            }
            buffer.addLast(Entry(now, l, tag, clean))
            while (buffer.size > MAX_ENTRIES) buffer.removeFirst()
            publishLocked()
        }
        // 同步镜像到 logcat（不脱敏——logcat 是开发者通道）
        android.util.Log.println(when (l) {
            Level.DEBUG -> android.util.Log.DEBUG
            Level.INFO -> android.util.Log.INFO
            Level.WARNING -> android.util.Log.WARN
            Level.ERROR -> android.util.Log.ERROR
            Level.OFF -> return
        }, tag.take(23), message)
    }

    private fun repeatCount(last: Entry, clean: String, now: Long): Int {
        // 从 "msg ×N" 形态提取 N（无则 1）
        val m = Regex("\\s×(\\d+)$").find(last.message) ?: return 1
        return (m.groupValues[1].toIntOrNull() ?: 1)
    }

    fun clear() {
        synchronized(buffer) {
            buffer.clear()
            publishLocked()
        }
    }

    private fun publishLocked() {
        _entries.value = buffer.toList()
    }

    /** 键名黑名单脱敏：cookie=/token=/key=/password=/session=/secret= 后的值打码。 */
    private fun redact(message: String): String = message.replace(
        Regex("(?i)(cookie|token|key|password|session|secret)(=|:\\s*)[^\\s;&\"]+"),
        "$1$2[redacted]"
    )
}
