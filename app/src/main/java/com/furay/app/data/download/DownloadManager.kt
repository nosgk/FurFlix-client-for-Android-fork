package com.furay.app.data.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.furay.app.R
import com.furay.app.data.local.DownloadedMediaRegistry
import com.furay.app.data.log.AppLog
import com.furay.app.data.log.LogHttpSummary
import com.furay.app.data.model.Submission
import com.furay.app.data.remote.CloudflareGate
import com.furay.app.data.remote.FaMediaClient
import com.furay.app.data.remote.FurAffinityScraper
import com.furay.app.data.remote.FurHeaders
import com.furay.app.data.remote.ScrapeThrottle
import com.furay.app.data.remote.ThrottleInterceptor
import com.furay.app.data.remote.UserAgent
import com.furay.app.data.remote.isCloudflareChallenge
import com.furay.app.data.repository.FurRepository
import com.furay.app.ui.components.ImageLoaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.FileSystem
import okio.buffer
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class DownloadStatus { QUEUED, RUNNING, COMPLETED, FAILED }

/** DIRECT = 已知 URL 直下；PARSE_THEN_DOWNLOAD = 先解析详情页取原件与元数据（批量下载）。 */
enum class DownloadKind { DIRECT, PARSE_THEN_DOWNLOAD }

data class DownloadTask(
    val id: Long,
    val submissionId: String,
    val kind: DownloadKind = DownloadKind.DIRECT,
    val url: String,
    val fileName: String,
    val author: String,
    val title: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytes: Long = 0,
    val totalBytes: Long = -1L,
    val speedBps: Long = 0,
    val error: String? = null,
    val submission: Submission? = null
)

internal fun pruneDownloadTasks(
    list: List<DownloadTask>,
    maxTerminal: Int = 40
): List<DownloadTask> {
    var terminalCount = 0
    for (t in list) {
        if (t.status == DownloadStatus.COMPLETED || t.status == DownloadStatus.FAILED) {
            terminalCount++
        }
    }
    if (terminalCount <= maxTerminal) return list
    var toDrop = terminalCount - maxTerminal
    return list.filter { t ->
        val isTerminal = t.status == DownloadStatus.COMPLETED || t.status == DownloadStatus.FAILED
        if (isTerminal && toDrop > 0) {
            toDrop--
            false
        } else {
            true
        }
    }
}

/**
 * 进程内下载队列：串行消费，逐任务上报进度/速度/状态。
 * - 支持图片、音乐、文学/文档、Flash、视频等全类型作品下载；
 * - 支持自定义文件名命名模板（含 `/` 分级子文件夹）；
 * - 支持写入标准化媒体元数据（作者昵称@用户名、上传日期、作品简介），并自动为音乐嵌入封面缩略图；
 * - 除图片外所有媒体类型均在同目录附带保存同名缩略图；
 * - 完成事件经 [refreshSignal] 通知下载页重查 MediaStore。
 */
object DownloadManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<DownloadTask>(Channel.UNLIMITED)
    private val idCounter = AtomicLong(1)

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun peekTaskForSubmission(submissionId: String): DownloadTask? =
        _tasks.value.lastOrNull { it.submissionId == submissionId }

    private val _refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val refreshSignal: SharedFlow<Unit> = _refreshSignal.asSharedFlow()

    private var appContext: Context? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private const val REFERER = "https://www.furaffinity.net/"
    private const val MAX_THUMB_BYTES = 15 * 1024 * 1024
    private const val MAX_TERMINAL_TASKS = 40

    internal val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
    internal val AUDIO_EXTS = setOf("mp3", "m4a", "ogg", "wav", "flac", "aac", "mid", "midi")
    internal val VIDEO_EXTS = setOf("mp4", "webm", "mov")
    internal val DOC_EXTS = setOf("txt", "pdf", "doc", "docx", "rtf", "swf")
    internal val KNOWN_EXTS = IMAGE_EXTS + AUDIO_EXTS + VIDEO_EXTS + DOC_EXTS
    private val NON_IMAGE_TYPES = setOf(
        "music", "audio", "story", "poetry", "text", "flash", "video", "document"
    )
    private val THUMB_SIZE_RE = Regex("""(@)(100|200|300|400)(-\d+)""")

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // 资源车道节流：大批量下载时仍保持资源类并发，不绕过限速
            .addInterceptor(ThrottleInterceptor(lane = ScrapeThrottle.Lane.ASSET))
            .also { com.furay.app.data.remote.ScraperTransport.install(it) }
            .build()
    }

    internal data class TargetDirectory(
        val rootDir: String,
        val relativePath: String
    )

    /** CF 验证通过后驱逐下载链路连接池，避免旧连接持续 403。 */
    fun evictConnectionPool() {
        com.furay.app.data.remote.ScraperTransport.evictAll()
        runCatching { downloadHttpClient.connectionPool.evictAll() }
        AppLog.debug("Download", "Download connection pool evicted")
    }

    private fun buildDownloadRequest(workUrl: String, forceImageHeaders: Boolean = false): Request {
        val ext = extFromUrl(workUrl)
        val host = runCatching { URI(workUrl).host.orEmpty() }.getOrDefault("")
        val sameSite = FaMediaClient.isSameSiteFaHost(host)
        val requestBuilder = Request.Builder().url(workUrl)
            .header("User-Agent", UserAgent.requestUa())
            .header("Referer", REFERER)
        when {
            forceImageHeaders || ext in IMAGE_EXTS -> FurHeaders.applyImageHints(requestBuilder, sameSite)
            ext in AUDIO_EXTS || ext in VIDEO_EXTS -> FurHeaders.applyMediaHints(requestBuilder, sameSite)
            else -> {
                // 文档类下载（PDF/ZIP/TXT）：浏览器的附件下载导航语义
                FurHeaders.applyDownloadHints(requestBuilder, sameSite)
            }
        }
        if (FaMediaClient.isFaHost(host)) {
            val cookieHeader = FurAffinityScraper.getCookiesString()
            if (cookieHeader.isNotEmpty()) {
                requestBuilder.header("Cookie", cookieHeader)
            }
        }
        return requestBuilder.build()
    }

    private fun isCfDownloadChallenge(response: Response): Boolean {
        val mitigated = response.header("Cf-Mitigated")
        if (mitigated.equals("challenge", ignoreCase = true)) return true
        if (response.code !in listOf(403, 503)) return false
        val ct = response.header("Content-Type").orEmpty()
        if (ct.startsWith("image/", ignoreCase = true)) return false
        val snippet = runCatching { response.peekBody(16_384).string() }.getOrDefault("")
        return isCloudflareChallenge(response.code, snippet, mitigated)
    }

    init {
        scope.launch {
            for (task in channel) {
                run(task)
            }
        }
    }

    /**
     * 详情页首选入口：传入完整 [Submission]，避免非图片媒体被误取缩略图并完整保留作者/上传日期/简介元数据。
     */
    fun enqueue(context: Context, sub: Submission) {
        if (sub.id.isBlank()) return
        appContext = context.applicationContext
        val pending = _tasks.value.any {
            it.submissionId == sub.id &&
                (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING)
        }
        if (pending) return

        val previewName = DownloadFilenameTemplate.render(
            DownloadFilenameTemplate.DEFAULT_TEMPLATE,
            namingContextOf(sub, extFromUrl(sub.fileUrl.ifEmpty { sub.fullImageUrl }).ifEmpty { "jpg" })
        ).fileName
        val task = DownloadTask(
            id = idCounter.getAndIncrement(),
            submissionId = sub.id,
            kind = DownloadKind.DIRECT,
            url = sub.fileUrl.ifEmpty { sub.fullImageUrl },
            fileName = previewName,
            author = sub.author,
            title = sub.title,
            submission = sub
        )
        _tasks.update { pruneTasks(it + task) }
        AppLog.info("Download", "Enqueued submission download sub=${sub.id} type=${sub.fileType}")
        scope.launch { channel.send(task) }
    }

    /** 兼容旧调用签名：按 URL 直下，执行时会尽可能补拉详情元数据。 */
    fun enqueue(context: Context, submissionId: String, url: String, author: String, title: String) {
        if (url.isEmpty()) return
        appContext = context.applicationContext
        val fileName = buildFallbackFileName(title, submissionId, url)
        val pending = _tasks.value.any {
            (it.submissionId.isNotEmpty() && it.submissionId == submissionId || it.fileName == fileName) &&
                (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING)
        }
        if (pending) return

        val task = DownloadTask(
            id = idCounter.getAndIncrement(),
            submissionId = submissionId,
            url = url,
            fileName = fileName,
            author = author,
            title = title
        )
        _tasks.update { pruneTasks(it + task) }
        AppLog.info("Download", "Enqueued direct download sub=$submissionId file=$fileName")
        scope.launch { channel.send(task) }
    }

    /**
     * 批量下载入口：只带 submissionId，执行时先解析详情页拿原件与元数据。
     */
    fun enqueueDownload(context: Context, submissionId: String) {
        if (submissionId.isBlank()) return
        appContext = context.applicationContext
        val pending = _tasks.value.any {
            it.submissionId == submissionId &&
                (it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING)
        }
        if (pending) return
        val task = DownloadTask(
            id = idCounter.getAndIncrement(),
            submissionId = submissionId,
            kind = DownloadKind.PARSE_THEN_DOWNLOAD,
            url = "",
            fileName = "submission_$submissionId",
            author = "",
            title = ""
        )
        _tasks.update { pruneTasks(it + task) }
        AppLog.info("Download", "Enqueued batch download sub=$submissionId")
        scope.launch { channel.send(task) }
    }

    /** 重试一个失败任务（沿用原 id；详情页按 submissionId 追踪仍能命中）。 */
    fun retry(taskId: Long) {
        val task = _tasks.value.firstOrNull { it.id == taskId && it.status == DownloadStatus.FAILED } ?: return
        update(taskId) {
            it.copy(status = DownloadStatus.QUEUED, bytes = 0, totalBytes = -1L, speedBps = 0, error = null)
        }
        scope.launch { channel.send(task.copy(status = DownloadStatus.QUEUED)) }
    }

    private suspend fun run(task: DownloadTask) {
        val ctx = appContext ?: return
        update(task.id) { it.copy(status = DownloadStatus.RUNNING) }
        var insertedUri: Uri? = null
        val tmpDir = File(ctx.cacheDir, "download_tmp").apply { mkdirs() }
        val tmpFile = File(tmpDir, "dl_${task.id}_${System.nanoTime()}.tmp")
        var sidecarTmpFile: File? = null

        try {
            val repo = FurRepository.getInstance(ctx)
            val method = repo.downloadMethodFlow.first()
            val folderPref = repo.downloadFolderFlow.first()
            val templatePref = repo.downloadFilenameTemplateFlow.first()
            val writeMetaPref = repo.downloadWriteMetadataFlow.first()

            // 1. 解析或复用详情元数据
            var sub = task.submission
            if (sub == null && task.submissionId.isNotBlank()) {
                val mustParse = task.kind == DownloadKind.PARSE_THEN_DOWNLOAD || task.url.isEmpty()
                sub = if (mustParse) {
                    repo.getSubmission(task.submissionId, loadStoryText = false)
                        ?: throw Exception("Detail unavailable")
                } else {
                    runCatching { repo.getSubmission(task.submissionId, loadStoryText = false) }.getOrNull()
                }
            }

            // 2. 「收藏下载全都要」反向链路：下载未收藏作品时自动收藏（失败不阻断下载）
            if (sub != null && sub.favUrl.isNotEmpty() && !sub.isFavorited) {
                try {
                    if (repo.favoriteDownloadAllFlow.first()) {
                        repo.toggleFavorite(sub.favUrl)
                        toast(ctx, ctx.getString(R.string.toast_download_favorited))
                    }
                } catch (_: Exception) {
                    // 收藏失败不影响下载主流程
                }
            }

            // 3. 选择真实媒体下载直链：非图片作品（音乐/文学/Flash/视频等）强制取原件 fileUrl，
            //    彻底修复 COPY 模式下下载音乐只保存缩略图的问题。
            if (sub != null && sub.embedUrl.isNotBlank() && sub.fileUrl.isBlank()) {
                throw Exception(ctx.getString(R.string.video_embed_download_unsupported))
            }
            val workUrl = selectMediaDownloadUrl(sub, task.url, method)
            if (workUrl.isEmpty()) throw Exception("No downloadable media URL")

            val author = sub?.author?.ifBlank { task.author } ?: task.author
            val authorUsername = sub?.authorUsername.orEmpty()
            val title = sub?.title?.ifBlank { task.title } ?: task.title

            val urlExt = extFromUrl(workUrl)
            val hasKnownUrlExt = urlExt in KNOWN_EXTS
            var finalExt = if (hasKnownUrlExt) urlExt else "jpg"
            var resolved = renderDownloadPath(templatePref, sub, task, author, authorUsername, title, finalExt)
            var isImage = finalExt in IMAGE_EXTS

            update(task.id) {
                it.copy(
                    url = workUrl,
                    author = author,
                    title = title,
                    fileName = resolved.fileName
                )
            }

            // 已知扩展名时先查重，避免重复下载消耗流量
            if (hasKnownUrlExt && alreadyDownloaded(ctx, resolved, folderPref, forceDownloads = !isImage)) {
                update(task.id) { it.copy(status = DownloadStatus.COMPLETED, speedBps = 0, submission = null) }
                toast(ctx, ctx.getString(R.string.downloads_already_exists))
                _refreshSignal.emit(Unit)
                return
            }

            // 4. 拉取媒体字节到临时文件（仅图片 + COPY 模式可走 Coil 磁盘缓存零网络快速路径）
            var fetchedFromCache = false
            if (method == FurRepository.DOWNLOAD_METHOD_COPY && hasKnownUrlExt && isImage) {
                val cachedBytes = readImageCacheBytes(ctx, workUrl)
                if (cachedBytes != null && cachedBytes.isNotEmpty()) {
                    tmpFile.writeBytes(cachedBytes)
                    fetchedFromCache = true
                    update(task.id) {
                        it.copy(
                            bytes = cachedBytes.size.toLong(),
                            totalBytes = cachedBytes.size.toLong()
                        )
                    }
                }
            }

            if (!fetchedFromCache) {
                val startedAt = System.currentTimeMillis()
                var activeResponse = downloadHttpClient.newCall(buildDownloadRequest(workUrl)).execute()
                if (isCfDownloadChallenge(activeResponse)) {
                    AppLog.warning(
                        "Download",
                        "Download hit CF challenge HTTP ${activeResponse.code} url=$workUrl headers=[${LogHttpSummary.formatResponseHeaders(activeResponse)}]"
                    )
                    activeResponse.close()
                    val passed = CloudflareGate.acquireAndAwait(
                        url = REFERER,
                        requestStartedAtMs = startedAt,
                        allowInteractive = true
                    )
                    if (!passed) throw Exception("Cloudflare verification cancelled")
                    evictConnectionPool()
                    activeResponse = downloadHttpClient.newCall(buildDownloadRequest(workUrl)).execute()
                }

                activeResponse.use { response ->
                    val hdrs = LogHttpSummary.formatResponseHeaders(response)
                    if (!response.isSuccessful) {
                        AppLog.error("Download", "Download HTTP ${response.code} url=$workUrl headers=[$hdrs]")
                        throw Exception("HTTP ${response.code}")
                    }
                    AppLog.debug("Download", "Download HTTP ${response.code} url=$workUrl headers=[$hdrs]")
                    val rawBody = response.body ?: throw Exception("Empty response")

                    finalExt = resolveExtension(workUrl, rawBody.contentType()?.toString())
                    isImage = finalExt in IMAGE_EXTS
                    resolved = renderDownloadPath(templatePref, sub, task, author, authorUsername, title, finalExt)
                    val contentLength = rawBody.contentLength()
                    update(task.id) {
                        it.copy(
                            fileName = resolved.fileName,
                            totalBytes = if (contentLength > 0) contentLength else -1L
                        )
                    }

                    if (!hasKnownUrlExt && alreadyDownloaded(ctx, resolved, folderPref, forceDownloads = !isImage)) {
                        update(task.id) { it.copy(status = DownloadStatus.COMPLETED, speedBps = 0, submission = null) }
                        toast(ctx, ctx.getString(R.string.downloads_already_exists))
                        _refreshSignal.emit(Unit)
                        return
                    }

                    val speedometer = Speedometer()
                    var lastFlush = 0L
                    val body = ProgressResponseBody(rawBody) { totalRead, length ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastFlush >= 120) {
                            lastFlush = now
                            val speed = speedometer.sample(totalRead, now)
                            update(task.id) { t ->
                                t.copy(
                                    bytes = totalRead,
                                    totalBytes = if (length > 0) length else -1L,
                                    speedBps = speed ?: t.speedBps
                                )
                            }
                        }
                    }

                    FileOutputStream(tmpFile).use { fos ->
                        body.byteStream().use { input ->
                            input.copyTo(fos)
                        }
                    }
                }
            }

            // 5. 非图片媒体：抓取缩略图（用于音频自动嵌入封面 + 所有非图片媒体保存同名缩略图）
            val isAudio = finalExt in AUDIO_EXTS
            var thumbBytes: ByteArray? = null
            var thumbInfo: Pair<String, String>? = null
            if (!isImage && sub != null) {
                val thumbCandidates = selectThumbnailCandidateUrls(sub, workUrl)
                val fetchedThumb = fetchValidThumbnailBytes(thumbCandidates)
                if (fetchedThumb != null) {
                    thumbBytes = fetchedThumb.first
                    thumbInfo = fetchedThumb.second
                }
            }

            // 6. 写入标准化媒体元数据（作者昵称@用户名 / 上传日期 / 作品简介）+ 音乐封面自动嵌入
            val cleanTitle = MediaMetadataSanitizer.sanitizeSingleLine(title, MediaMetadataSanitizer.MAX_TITLE_CHARS)
            val cleanAuthor = MediaMetadataSanitizer.formatAuthor(author, authorUsername)
            val cleanDesc = MediaMetadataSanitizer.htmlToPlainDescription(sub?.description.orEmpty())
            val uploadTs = sub?.uploadTimestamp ?: 0L
            val dateText = sub?.date.orEmpty()
            val normalizedAudioCover = if (isAudio && thumbBytes != null) {
                runCatching { MediaMetadataWriter.normalizeCoverArtForAudio(thumbBytes) }.getOrNull()
            } else {
                null
            }
            val metaPayload = MediaMetadataPayload(
                title = cleanTitle,
                author = cleanAuthor,
                uploadTimestampSec = uploadTs,
                dateText = dateText,
                description = cleanDesc,
                coverBytes = normalizedAudioCover?.first,
                coverMime = normalizedAudioCover?.second ?: "image/jpeg"
            )
            if (writeMetaPref || (isAudio && normalizedAudioCover != null)) {
                MediaMetadataWriter.writeToFile(
                    file = tmpFile,
                    ext = finalExt,
                    meta = metaPayload,
                    writeTextMetadata = writeMetaPref,
                    embedAudioCover = isAudio
                )
            }

            // 7. 持久化主媒体文件到 MediaStore / 外部存储
            val dateTakenEpochSec = if (writeMetaPref) {
                MediaMetadataSanitizer.resolveUploadEpochSeconds(uploadTs, dateText)
            } else {
                0L
            }
            insertedUri = persistFile(
                ctx = ctx,
                sourceFile = tmpFile,
                ext = finalExt,
                resolved = resolved,
                folderPref = folderPref,
                forceDownloads = !isImage,
                dateTakenEpochSec = dateTakenEpochSec
            )

            // 8. 除图片外其他类型媒体：在同目录保存与主文件同名的缩略图
            if (!isImage && thumbBytes != null && thumbInfo != null) {
                runCatching {
                    val (thumbExt, _) = thumbInfo
                    val sidecarResolved = ResolvedDownloadPath(
                        subDirs = resolved.subDirs,
                        baseName = resolved.baseName,
                        extension = thumbExt
                    )
                    if (!alreadyDownloaded(ctx, sidecarResolved, folderPref, forceDownloads = true)) {
                        val sTmp = File(tmpDir, "thumb_${task.id}_${System.nanoTime()}.$thumbExt")
                        sidecarTmpFile = sTmp
                        sTmp.writeBytes(thumbBytes)
                        if (writeMetaPref) {
                            MediaMetadataWriter.writeToFile(
                                file = sTmp,
                                ext = thumbExt,
                                meta = metaPayload.copy(coverBytes = null),
                                writeTextMetadata = true,
                                embedAudioCover = false
                            )
                        }
                        persistFile(
                            ctx = ctx,
                            sourceFile = sTmp,
                            ext = thumbExt,
                            resolved = sidecarResolved,
                            folderPref = folderPref,
                            forceDownloads = true,
                            dateTakenEpochSec = dateTakenEpochSec
                        )
                        AppLog.info(
                            "Download",
                            "Saved sidecar thumbnail sub=${task.submissionId} file=${sidecarResolved.fileName}"
                        )
                    }
                }.onFailure { err ->
                    AppLog.warning(
                        "Download",
                        "Sidecar thumbnail skipped sub=${task.submissionId}: ${err.javaClass.simpleName}: ${err.message}"
                    )
                }
            }

            // 9. 登记本地图片副本并持久化元数据及反向索引（适配自定义命名模板）
            if (isImage) {
                DownloadedMediaRegistry.register(task.submissionId, insertedUri)
            }
            writeMeta(ctx, task.submissionId, author, authorUsername, title, resolved.fileName, insertedUri)
            update(task.id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    bytes = tmpFile.length(),
                    totalBytes = tmpFile.length(),
                    speedBps = 0,
                    submission = null
                )
            }
            AppLog.info(
                "Download",
                "Saved download sub=${task.submissionId} file=${resolved.previewPath(folderPref)} bytes=${tmpFile.length()} cache=$fetchedFromCache"
            )
            toast(ctx, ctx.getString(R.string.toast_download_saved, resolved.fileName))
            _refreshSignal.emit(Unit)
        } catch (e: Exception) {
            insertedUri?.let { uri ->
                runCatching { ctx.contentResolver.delete(uri, null, null) }
            }
            val diagnosis = LogHttpSummary.classifyThrowable(e)
            AppLog.error(
                "Download",
                "Download failed sub=${task.submissionId} (${diagnosis.kind}: ${diagnosis.summary})"
            )
            update(task.id) {
                it.copy(status = DownloadStatus.FAILED, speedBps = 0, error = e.message ?: "Unknown")
            }
            toast(ctx, ctx.getString(R.string.toast_download_failed, e.message ?: ""))
        } finally {
            if (tmpFile.exists()) runCatching { tmpFile.delete() }
            sidecarTmpFile?.let { if (it.exists()) runCatching { it.delete() } }
        }
    }

    /**
     * 选择本次下载的媒体直链：
     * - 非图片作品（音乐/文学/文档/Flash/视频等）：无论下载方式为何，始终优先取原件 `fileUrl`；
     * - 图片作品：`original` 取 `fileUrl`（无则回落 `fullImageUrl`），`copy` 取 `fullImageUrl`。
     */
    internal fun selectMediaDownloadUrl(
        sub: Submission?,
        fallbackUrl: String,
        method: String
    ): String {
        if (sub == null) return fallbackUrl
        if (isNonImageSubmission(sub)) {
            return sub.fileUrl.ifEmpty { sub.fullImageUrl }.ifEmpty { fallbackUrl }
        }
        return if (method == FurRepository.DOWNLOAD_METHOD_ORIGINAL) {
            sub.fileUrl.ifEmpty { sub.fullImageUrl }.ifEmpty { fallbackUrl }
        } else {
            sub.fullImageUrl.ifEmpty { sub.fileUrl }.ifEmpty { fallbackUrl }
        }
    }

    internal fun isNonImageSubmission(sub: Submission): Boolean {
        val fileExt = extFromUrl(sub.fileUrl)
        if (fileExt.isNotEmpty() && fileExt !in IMAGE_EXTS) return true
        val typeLower = sub.fileType.trim().lowercase(Locale.ROOT)
        if (typeLower in NON_IMAGE_TYPES) return true
        return false
    }

    /** 按画质从高到低收集非图片作品可用的缩略图/封面候选 URL。 */
    internal fun selectThumbnailCandidateUrls(sub: Submission, mediaUrl: String): List<String> {
        val result = LinkedHashSet<String>()
        fun offer(raw: String) {
            val url = raw.trim()
            if (url.isEmpty() || url == mediaUrl) return
            if (url.contains("a.furaffinity.net", ignoreCase = true)) return
            val ext = extFromUrl(url)
            if (ext.isNotEmpty() && ext !in IMAGE_EXTS) return
            result.add(url)
        }
        // 1. 详情页展示封面（如音乐/文学页面的 img#submissionImg data-fullview-src）
        offer(sub.fullImageUrl)
        // 2. 缩略图 CDN 高清档（@600）及原始 thumbnailUrl
        val thumb = sub.thumbnailUrl.trim()
        if (thumb.isNotEmpty()) {
            val upgraded = THUMB_SIZE_RE.replace(thumb, "$1600$3")
            if (upgraded != thumb) offer(upgraded)
            offer(thumb)
        }
        return result.toList()
    }

    private fun fetchValidThumbnailBytes(candidates: List<String>): Pair<ByteArray, Pair<String, String>>? {
        for (url in candidates) {
            val bytes = runCatching {
                downloadHttpClient.newCall(buildDownloadRequest(url, forceImageHeaders = true)).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body ?: return@use null
                    val cl = body.contentLength()
                    if (cl > MAX_THUMB_BYTES) return@use null
                    val raw = body.bytes()
                    if (raw.isEmpty() || raw.size > MAX_THUMB_BYTES) null else raw
                }
            }.getOrNull() ?: continue
            val detected = MediaMetadataWriter.detectImageType(bytes)
            if (detected != null) {
                return bytes to detected
            }
        }
        return null
    }

    private fun renderDownloadPath(
        template: String,
        sub: Submission?,
        task: DownloadTask,
        author: String,
        authorUsername: String,
        title: String,
        ext: String
    ): ResolvedDownloadPath {
        val ctx = DownloadNamingContext(
            id = sub?.id?.ifBlank { task.submissionId } ?: task.submissionId,
            title = title,
            author = author,
            username = authorUsername,
            uploadTimestampSec = sub?.uploadTimestamp ?: 0L,
            dateText = sub?.date.orEmpty(),
            rating = sub?.rating.orEmpty(),
            category = sub?.category.orEmpty(),
            fileType = sub?.fileType.orEmpty(),
            extension = ext
        )
        return DownloadFilenameTemplate.render(template, ctx)
    }

    private fun namingContextOf(sub: Submission, ext: String) = DownloadNamingContext(
        id = sub.id,
        title = sub.title,
        author = sub.author,
        username = sub.authorUsername,
        uploadTimestampSec = sub.uploadTimestamp,
        dateText = sub.date,
        rating = sub.rating,
        category = sub.category,
        fileType = sub.fileType,
        extension = ext
    )

    private fun readImageCacheBytes(ctx: Context, url: String): ByteArray? = runCatching {
        ImageLoaderFactory.getInstance(ctx)
            .diskCache?.openSnapshot(url)?.let { snapshot ->
                try {
                    FileSystem.SYSTEM.source(snapshot.data).buffer().use { it.readByteArray() }
                } finally {
                    runCatching { snapshot.close() }
                }
            }
    }.getOrNull()

    /**
     * 解析目标存储根目录与相对路径：
     * - 图片遵循用户设置的根目录（Pictures / DCIM / Download），叠加用户子目录与模板 `/` 子文件夹；
     * - 非图片媒体及其同名缩略图统一落至 `Download/<用户子目录>/<模板子文件夹>`，
     *   在 Android 10+ Scoped Storage 下保证媒体文件与缩略图稳定落入完全相同的文件夹且不触发集合越权异常。
     */
    internal fun resolveTargetDirectory(
        folderPref: String,
        subDirs: List<String>,
        forceDownloads: Boolean
    ): TargetDirectory {
        val normalized = FurRepository.normalizeDownloadFolder(folderPref)
        val parts = normalized.split('/').filter { it.isNotBlank() }
        val (preferredRoot, userSubParts) = when {
            parts.isEmpty() -> Environment.DIRECTORY_PICTURES to listOf("Furay")
            parts[0].equals(Environment.DIRECTORY_PICTURES, ignoreCase = true) ->
                Environment.DIRECTORY_PICTURES to parts.drop(1).ifEmpty { listOf("Furay") }
            parts[0].equals(Environment.DIRECTORY_DCIM, ignoreCase = true) ->
                Environment.DIRECTORY_DCIM to parts.drop(1).ifEmpty { listOf("Furay") }
            parts[0].equals(Environment.DIRECTORY_DOWNLOADS, ignoreCase = true) ->
                Environment.DIRECTORY_DOWNLOADS to parts.drop(1).ifEmpty { listOf("Furay") }
            else -> Environment.DIRECTORY_PICTURES to parts
        }
        val actualRoot = if (forceDownloads) Environment.DIRECTORY_DOWNLOADS else preferredRoot
        val allParts = buildList {
            add(actualRoot)
            addAll(userSubParts)
            addAll(subDirs)
        }
        return TargetDirectory(rootDir = actualRoot, relativePath = allParts.joinToString("/"))
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaCollectionFor(target: TargetDirectory): Uri =
        if (target.rootDir == Environment.DIRECTORY_DOWNLOADS) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

    private fun persistFile(
        ctx: Context,
        sourceFile: File,
        ext: String,
        resolved: ResolvedDownloadPath,
        folderPref: String,
        forceDownloads: Boolean,
        dateTakenEpochSec: Long
    ): Uri? {
        val target = resolveTargetDirectory(folderPref, resolved.subDirs, forceDownloads)
        val mime = mimeFor(ext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = mediaCollectionFor(target)
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, resolved.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, target.relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                if (dateTakenEpochSec > 0L && collection == MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
                    put(MediaStore.MediaColumns.DATE_TAKEN, dateTakenEpochSec * 1000L)
                }
            }
            val uri = ctx.contentResolver.insert(collection, contentValues)
                ?: throw Exception("MediaStore insert failed")
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { os ->
                    FileInputStream(sourceFile).use { fis -> fis.copyTo(os) }
                } ?: throw Exception("Output stream unavailable")
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                ctx.contentResolver.update(uri, publish, null, null)
            } catch (e: Exception) {
                runCatching { ctx.contentResolver.delete(uri, null, null) }
                throw e
            }
            return uri
        } else {
            @Suppress("DEPRECATION")
            val rootFile = Environment.getExternalStoragePublicDirectory(target.rootDir)
            val subPath = target.relativePath.substringAfter('/', "Furay")
            val dir = File(rootFile, subPath)
            dir.mkdirs()
            val destFile = File(dir, resolved.fileName)
            FileInputStream(sourceFile).use { fis ->
                FileOutputStream(destFile).use { fos -> fis.copyTo(fos) }
            }
            if (dateTakenEpochSec > 0L) {
                runCatching { destFile.setLastModified(dateTakenEpochSec * 1000L) }
            }
            MediaScannerConnection.scanFile(ctx, arrayOf(destFile.absolutePath), arrayOf(mime), null)
            return Uri.fromFile(destFile)
        }
    }

    private fun update(taskId: Long, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> pruneTasks(list.map { if (it.id == taskId) transform(it) else it }) }
    }

    internal fun pruneTasks(list: List<DownloadTask>): List<DownloadTask> =
        pruneDownloadTasks(list, MAX_TERMINAL_TASKS)

    private fun toast(context: Context, message: String) {
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun buildFallbackFileName(title: String, submissionId: String, url: String): String {
        val ext = extFromUrl(url).takeIf { it in KNOWN_EXTS } ?: "jpg"
        return DownloadFilenameTemplate.render(
            DownloadFilenameTemplate.DEFAULT_TEMPLATE,
            DownloadNamingContext(id = submissionId, title = title, extension = ext)
        ).fileName
    }

    internal fun extFromUrl(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase(Locale.ROOT)

    internal fun resolveExtension(url: String, contentType: String?): String {
        val fromUrl = extFromUrl(url)
        if (fromUrl in KNOWN_EXTS) return fromUrl
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when (mime) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/aac" -> "aac"
            "audio/midi", "audio/mid", "audio/x-midi" -> "mid"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "text/plain" -> "txt"
            "application/pdf" -> "pdf"
            "application/msword" -> "doc"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/rtf", "text/rtf" -> "rtf"
            "application/x-shockwave-flash" -> "swf"
            else -> "jpg"
        }
    }

    internal fun mimeFor(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "gif" -> "image/gif"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "aac" -> "audio/aac"
        "mid", "midi" -> "audio/midi"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "txt" -> "text/plain"
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "rtf" -> "application/rtf"
        "swf" -> "application/x-shockwave-flash"
        else -> "image/jpeg"
    }

    private fun alreadyDownloaded(
        ctx: Context,
        resolved: ResolvedDownloadPath,
        folderPref: String,
        forceDownloads: Boolean
    ): Boolean = try {
        val target = resolveTargetDirectory(folderPref, resolved.subDirs, forceDownloads)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = mediaCollectionFor(target)
            ctx.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)",
                arrayOf(resolved.fileName, target.relativePath, "${target.relativePath}/"),
                null
            )?.use { it.count > 0 } ?: false
        } else {
            @Suppress("DEPRECATION")
            val rootFile = Environment.getExternalStoragePublicDirectory(target.rootDir)
            val subPath = target.relativePath.substringAfter('/', "Furay")
            File(File(rootFile, subPath), resolved.fileName).exists()
        }
    } catch (_: Exception) {
        false
    }

    private fun writeMeta(
        ctx: Context,
        submissionId: String,
        author: String,
        authorUsername: String,
        title: String,
        fileName: String,
        uri: Uri?
    ) {
        if (submissionId.isBlank()) return
        val metadata = JSONObject().apply {
            put("author", author)
            put("authorUsername", authorUsername)
            put("title", title)
            put("postId", submissionId)
            put("fileName", fileName)
            if (uri != null) put("uri", uri.toString())
        }.toString()
        ctx.getSharedPreferences("downloads_meta", Context.MODE_PRIVATE).edit().apply {
            putString(submissionId, metadata)
            if (fileName.isNotBlank()) putString("file:$fileName", submissionId)
            if (uri != null) putString("uri:$uri", submissionId)
            apply()
        }
    }
}
