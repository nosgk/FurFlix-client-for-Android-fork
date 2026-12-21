package com.furflix.app.data.log

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 应用日志中枢（多文件按启动时间落盘 + 异步非阻塞 IO + 内存实时环形缓冲）：
 *
 *  - 五档记录级别 [Level]（OFF 关闭全部记录），阈值持久化在 DataStore；
 *  - **按次启动分文件**：每次冷启动在日志目录初始化 `yyyyMMddHHmm.log`（如 `202611281643.log`）；
 *    若同分钟多次重启导致同名文件已存在，自动追加 `_2`、`_3` 后缀（避免静默覆盖或混写，
 *    保持每次启动独立成卷、可单独分享/删除）；
 *  - **非阻塞异步写盘**：调用线程仅向无锁有界 [Channel] 投递格式化行，单线程后台 writer
 *    批量写入并 flush，绝不阻塞主线程/UI；
 *  - **键名脱敏**：cookie/token/key/password/session/secret 值自动替换为 `[redacted]`；
 *  - **10 秒窗口去重**：连续相同 (level, tag, message) 在窗口内合并计数，防止刷屏。
 */
object AppLog {

    /** 记录级别（用户在设置页五档选择；OFF = 不记录任何条目） */
    enum class Level { DEBUG, INFO, WARNING, ERROR, OFF }

    data class Entry(
        val timeMillis: Long,
        val level: Level,
        val tag: String,
        val message: String,
        val baseMessage: String = message,
        val repeatCount: Int = 1
    )

    private sealed interface ControlOp {
        data class Flush(val ack: CompletableDeferred<Unit>) : ControlOp
        data class DeleteFile(val file: File, val ack: CompletableDeferred<Boolean>) : ControlOp
        data class ClearOld(val ack: CompletableDeferred<Int>) : ControlOp
        data class ClearActive(val ack: CompletableDeferred<Unit>) : ControlOp
    }

    private const val MAX_ENTRIES = 500
    private const val DEDUPE_WINDOW_MS = 10_000L
    private const val WRITE_CHANNEL_CAPACITY = 4096
    private const val FLUSH_TIMEOUT_MS = 2_000L

    private val buffer = ArrayDeque<Entry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    /** 当前记录阈值（设置页写入；App 启动时从 DataStore 恢复） */
    @Volatile
    var level: Level = Level.INFO
        private set

    private val _levelFlow = MutableStateFlow(Level.INFO)
    val levelFlow: StateFlow<Level> = _levelFlow.asStateFlow()

    @Volatile
    private var logDir: File? = null

    @Volatile
    private var activeLogFile: File? = null

    private val _logDirPath = MutableStateFlow("")
    val logDirPath: StateFlow<String> = _logDirPath.asStateFlow()

    private val _activeFileName = MutableStateFlow("")
    val activeFileName: StateFlow<String> = _activeFileName.asStateFlow()

    private val _fileRevision = MutableStateFlow(0L)
    val fileRevision: StateFlow<Long> = _fileRevision.asStateFlow()

    private val droppedCount = AtomicLong(0L)
    private val appendChannel = Channel<String>(
        capacity = WRITE_CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    // Control operations (Flush/Delete/Clear) live in an unbounded channel so DROP_OLDEST
    // log pressure can never evict an ack and deadlock LogViewerScreen.
    private val controlChannel = Channel<ControlOp>(capacity = Channel.UNLIMITED)

    private val writerDispatcher by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "AppLogWriter").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
    private val writerScope by lazy { CoroutineScope(SupervisorJob() + writerDispatcher) }

    @Volatile
    private var writerStarted = false

    @Volatile
    private var initialized = false

    /**
     * Android Application 启动初始化：优先使用外部应用私有目录 `Android/data/<pkg>/files/logs`
     * （无需存储权限即可由用户通过文件管理器/MTP 自主查看、提取、删除），不可用时回落 `filesDir/logs`。
     */
    fun init(context: Context, versionInfo: String = "") {
        val appCtx = context.applicationContext
        val dir = appCtx.getExternalFilesDir("logs") ?: File(appCtx.filesDir, "logs")
        initDirectory(dir, LocalDateTime.now(), versionInfo)
    }

    /** 纯 JVM / 可测初始化入口：在 [dir] 下分配本次启动日志文件并开启后台写盘协程。 */
    internal fun initDirectory(
        dir: File,
        now: LocalDateTime = LocalDateTime.now(),
        versionInfo: String = ""
    ) {
        synchronized(this) {
            if (!dir.exists()) dir.mkdirs()
            val sessionFile = LogFileStore.allocateSessionFile(dir, now)
            logDir = dir
            activeLogFile = sessionFile
            _logDirPath.value = dir.absolutePath
            _activeFileName.value = sessionFile.name
            initialized = true
            ensureWriterLoopStartedLocked()
        }
        if (level != Level.OFF) {
            val verPart = if (versionInfo.isNotBlank()) " $versionInfo" else ""
            info("AppLog", "Session started -> ${activeLogFile?.name}$verPart (level=$level)")
        }
    }

    private fun ensureWriterLoopStartedLocked() {
        if (writerStarted) return
        writerStarted = true
        writerScope.launch {
            runWriterLoop()
        }
    }

    private suspend fun runWriterLoop() {
        var currentWriter: BufferedWriter? = null
        var openFile: File? = null

        fun closeWriter() {
            runCatching { currentWriter?.flush() }
            runCatching { currentWriter?.close() }
            currentWriter = null
            openFile = null
        }

        fun ensureOpenWriter(): BufferedWriter? {
            val target = activeLogFile ?: return null
            if (currentWriter != null && openFile == target && target.exists()) {
                return currentWriter
            }
            closeWriter()
            val parent = target.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            return runCatching {
                val w = BufferedWriter(OutputStreamWriter(FileOutputStream(target, true), Charsets.UTF_8))
                currentWriter = w
                openFile = target
                w
            }.getOrNull()
        }

        fun writeLine(line: String) {
            val w = ensureOpenWriter()
            if (w != null) {
                runCatching {
                    w.write(line)
                    w.newLine()
                }
            }
        }

        fun drainPendingAppends(maxCount: Int = 256): Boolean {
            var wrote = false
            var count = 0
            while (count < maxCount) {
                val line = appendChannel.tryReceive().getOrNull() ?: break
                writeLine(line)
                wrote = true
                count++
            }
            return wrote
        }

        fun handleControl(op: ControlOp) {
            when (op) {
                is ControlOp.Flush -> {
                    drainPendingAppends(maxCount = WRITE_CHANNEL_CAPACITY)
                    runCatching { currentWriter?.flush() }
                    _fileRevision.value = _fileRevision.value + 1L
                    op.ack.complete(Unit)
                }
                is ControlOp.DeleteFile -> {
                    val isDeletingActive = activeLogFile?.absolutePath == op.file.absolutePath
                    if (isDeletingActive) {
                        while (appendChannel.tryReceive().isSuccess) { /* discard pre-delete buffered lines */ }
                        closeWriter()
                    }
                    val deleted = runCatching { !op.file.exists() || op.file.delete() }.getOrDefault(false)
                    if (isDeletingActive && deleted) {
                        synchronized(buffer) {
                            buffer.clear()
                            publishLocked()
                        }
                    }
                    _fileRevision.value = _fileRevision.value + 1L
                    op.ack.complete(deleted)
                }
                is ControlOp.ClearOld -> {
                    val dir = logDir
                    val activeName = activeLogFile?.name
                    var removed = 0
                    if (dir != null && dir.exists()) {
                        dir.listFiles { f ->
                            f.isFile && f.name.endsWith(".log", ignoreCase = true) && f.name != activeName
                        }?.forEach { oldFile ->
                            if (runCatching { oldFile.delete() }.getOrDefault(false)) {
                                removed++
                            }
                        }
                    }
                    _fileRevision.value = _fileRevision.value + 1L
                    op.ack.complete(removed)
                }
                is ControlOp.ClearActive -> {
                    // Discard any log lines queued before clear() so they don't get flushed after truncation
                    while (appendChannel.tryReceive().isSuccess) { /* discard */ }
                    closeWriter()
                    val target = activeLogFile
                    if (target != null && target.exists()) {
                        runCatching { target.writeText("", Charsets.UTF_8) }
                    }
                    synchronized(buffer) {
                        buffer.clear()
                        publishLocked()
                    }
                    _fileRevision.value = _fileRevision.value + 1L
                    op.ack.complete(Unit)
                }
            }
        }

        while (true) {
            // Drain any waiting control ops first
            val immediateCtrl = controlChannel.tryReceive().getOrNull()
            if (immediateCtrl != null) {
                handleControl(immediateCtrl)
                continue
            }
            val pendingLine = appendChannel.tryReceive().getOrNull()
            if (pendingLine != null) {
                writeLine(pendingLine)
                drainPendingAppends(maxCount = 63)
                runCatching { currentWriter?.flush() }
                _fileRevision.value = _fileRevision.value + 1L
                continue
            }
            // Wait for either a control op or a new log line
            kotlinx.coroutines.selects.select<Unit> {
                controlChannel.onReceive { ctrl ->
                    handleControl(ctrl)
                }
                appendChannel.onReceive { line ->
                    writeLine(line)
                    drainPendingAppends(maxCount = 63)
                    runCatching { currentWriter?.flush() }
                    _fileRevision.value = _fileRevision.value + 1L
                }
            }
        }
    }

    fun setLevel(l: Level) {
        val prev = level
        level = l
        _levelFlow.value = l
        if (initialized && prev != l && l != Level.OFF) {
            log(l, "AppLog", "Log level updated: $prev -> $l")
        }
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
        var isDuplicateInWindow = false

        synchronized(buffer) {
            val last = buffer.lastOrNull()
            if (last != null &&
                last.level == l &&
                last.tag == tag &&
                last.baseMessage == clean &&
                now - last.timeMillis < DEDUPE_WINDOW_MS
            ) {
                val nextCount = last.repeatCount + 1
                buffer.removeLast()
                buffer.addLast(
                    last.copy(
                        timeMillis = now,
                        message = "$clean ×$nextCount",
                        repeatCount = nextCount
                    )
                )
                publishLocked()
                isDuplicateInWindow = true
            } else {
                buffer.addLast(Entry(now, l, tag, clean, baseMessage = clean, repeatCount = 1))
                while (buffer.size > MAX_ENTRIES) buffer.removeFirst()
                publishLocked()
            }
        }

        if (!isDuplicateInWindow && initialized) {
            val formatted = LogFileStore.formatLine(now, l, tag, clean)
            val sent = appendChannel.trySend(formatted)
            if (!sent.isSuccess) {
                droppedCount.incrementAndGet()
            }
        }

        // 同步镜像到 logcat（纯 JVM 单测环境下 android.util.Log 未 mock，安全吞掉异常）
        runCatching {
            val prio = when (l) {
                Level.DEBUG -> android.util.Log.DEBUG
                Level.INFO -> android.util.Log.INFO
                Level.WARNING -> android.util.Log.WARN
                Level.ERROR -> android.util.Log.ERROR
                Level.OFF -> return
            }
            android.util.Log.println(prio, tag.take(23), clean)
        }
    }

    /** 刷新后台缓冲队列至磁盘（分享/读取当前日志文件前调用，带超时防卡死）。 */
    suspend fun flush() {
        if (!initialized) return
        val ack = CompletableDeferred<Unit>()
        controlChannel.trySend(ControlOp.Flush(ack))
        kotlinx.coroutines.withTimeoutOrNull(FLUSH_TIMEOUT_MS) { ack.await() }
    }

    /** 列出日志目录下所有 `.log` 文件（按启动时间倒序）。 */
    suspend fun listLogFiles(): List<LogFileStore.LogFileMeta> = withContext(Dispatchers.IO) {
        val dir = logDir ?: return@withContext emptyList()
        LogFileStore.listLogFiles(dir, activeLogFile?.name)
    }

    /** 当前活跃会话文件（可能尚未落盘）。 */
    fun activeSessionFile(): File? = activeLogFile

    /** 分页读取指定日志文件（自动先 flush 当前活跃文件；大文件仅读尾部块）。 */
    suspend fun readLogPage(
        file: File,
        beforeOffset: Long? = null,
        maxEntries: Int = 250,
        levelFilter: Level? = null
    ): LogFileStore.LogPageResult {
        if (activeLogFile?.absolutePath == file.absolutePath) {
            flush()
        }
        return withContext(Dispatchers.IO) {
            LogFileStore.readTailPage(
                file = file,
                beforeOffset = beforeOffset,
                maxEntries = maxEntries,
                levelFilter = levelFilter
            )
        }
    }

    /** 安全读取尾部文本供复制（避免大文件触发 OOM 或 Clipboard Binder 限制）。 */
    suspend fun readTailForCopy(file: File, maxBytes: Int = 256 * 1024): Pair<String, Boolean> {
        if (activeLogFile?.absolutePath == file.absolutePath) {
            flush()
        }
        return withContext(Dispatchers.IO) {
            LogFileStore.readTailText(file, maxBytes)
        }
    }

    /** 删除单个日志文件（若为当前会话文件则同步清空内存缓冲）。 */
    suspend fun deleteLogFile(file: File): Boolean {
        if (!initialized) return withContext(Dispatchers.IO) { !file.exists() || file.delete() }
        val ack = CompletableDeferred<Boolean>()
        controlChannel.trySend(ControlOp.DeleteFile(file, ack))
        return kotlinx.coroutines.withTimeoutOrNull(5_000L) { ack.await() } ?: false
    }

    /** 一键清空除当前启动会话外的全部历史旧日志文件。 */
    suspend fun clearOldLogFiles(): Int {
        if (!initialized) return 0
        val ack = CompletableDeferred<Int>()
        controlChannel.trySend(ControlOp.ClearOld(ack))
        return kotlinx.coroutines.withTimeoutOrNull(5_000L) { ack.await() } ?: 0
    }

    /** 清空内存缓冲并同步清理当前会话文件。 */
    fun clear() {
        synchronized(buffer) {
            buffer.clear()
            publishLocked()
        }
        if (initialized) {
            controlChannel.trySend(ControlOp.ClearActive(CompletableDeferred()))
        }
    }

    private fun publishLocked() {
        _entries.value = buffer.toList()
    }

    /** 键名黑名单脱敏：cookie=/token=/key=/password=/session=/secret= 后的值打码。 */
    internal fun redact(message: String): String = message.replace(
        Regex("(?i)(cookie|token|key|password|session|secret)(=|:\\s*)[^\\s;&\"]+"),
        "$1$2[redacted]"
    )
}
