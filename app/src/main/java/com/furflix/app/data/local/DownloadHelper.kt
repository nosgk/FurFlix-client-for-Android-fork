package com.furflix.app.data.local

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.furflix.app.data.download.DownloadManager
import com.furflix.app.data.repository.FurRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class DownloadedItem(
    val uri: Uri,
    val filename: String,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val relativePath: String = "",
    val sidecarThumbUri: Uri? = null,
    val dateAddedSec: Long = 0L
) {
    /** 宽高未知（旧数据或 pre-Q 量测失败）时按 1:1 处理，不劣于旧版显示。 */
    val ratio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height else 1f

    val extension: String
        get() = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val isAudio: Boolean
        get() = mimeType.startsWith("audio/") || extension in DownloadManager.AUDIO_EXTS

    val isVideo: Boolean
        get() = mimeType.startsWith("video/") || extension in DownloadManager.VIDEO_EXTS

    val isDoc: Boolean
        get() = mimeType.startsWith("application/") ||
            mimeType.startsWith("text/") ||
            extension in DownloadManager.DOC_EXTS

    val isImage: Boolean
        get() = !isAudio && !isVideo && !isDoc
}

object DownloadHelper {

    suspend fun getDownloadedImages(context: Context): List<DownloadedItem> = withContext(Dispatchers.IO) {
        val rawItems = mutableListOf<DownloadedItem>()
        try {
            val folderPref = runCatching {
                FurRepository.getInstance(context).downloadFolderFlow.first()
            }.getOrDefault("")
            val configuredImageDir = DownloadManager.resolveTargetDirectory(
                folderPref = folderPref,
                subDirs = emptyList(),
                forceDownloads = false
            )
            val configuredNonImageDir = DownloadManager.resolveTargetDirectory(
                folderPref = folderPref,
                subDirs = emptyList(),
                forceDownloads = true
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DATE_ADDED
                )

                val queries = LinkedHashSet<Pair<Uri, String>>().apply {
                    // 用户配置的当前目录
                    if (configuredImageDir.rootDir == Environment.DIRECTORY_DOWNLOADS) {
                        add(MediaStore.Downloads.EXTERNAL_CONTENT_URI to configuredImageDir.relativePath)
                    } else {
                        add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to configuredImageDir.relativePath)
                    }
                    add(MediaStore.Downloads.EXTERNAL_CONTENT_URI to configuredNonImageDir.relativePath)
                    // 兜底兼容历史默认目录（用户修改过目录或旧版写入 Music/FurFlix 仍可见）
                    add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/FurFlix")
                    add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/FurFlix")
                    add(MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/FurFlix")
                }

                // 按 (归一化目录, 文件名小写) 去重，防止 Downloads 与 Images/Audio 集合返回同一物理文件
                val dedup = LinkedHashMap<String, DownloadedItem>()
                for ((collection, prefix) in queries) {
                    val cleanPrefix = prefix.trimEnd('/')
                    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                    val selectionArgs = arrayOf("$cleanPrefix%")
                    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                    context.contentResolver.query(
                        collection,
                        projection,
                        selection,
                        selectionArgs,
                        sortOrder
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                        val widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                        val heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                        val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                        val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val name = cursor.getString(nameCol) ?: continue
                            val relPath = (if (relCol >= 0) cursor.getString(relCol) else null)
                                ?.trimEnd('/') ?: cleanPrefix
                            val mime = (cursor.getString(mimeCol) ?: "").ifBlank { guessMimeFromName(name) }
                            val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                            val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                            val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                            val contentUri = Uri.withAppendedPath(collection, id.toString())
                            val key = "${relPath.lowercase(Locale.ROOT)}/${name.lowercase(Locale.ROOT)}"
                            val candidate = DownloadedItem(
                                uri = contentUri,
                                filename = name,
                                width = width,
                                height = height,
                                mimeType = mime,
                                relativePath = relPath,
                                dateAddedSec = dateAdded
                            )
                            val existing = dedup[key]
                            if (existing == null || (existing.width == 0 && candidate.width > 0)) {
                                dedup[key] = candidate
                            }
                        }
                    }
                }
                rawItems.addAll(dedup.values)
            } else {
                // pre-Q：递归扫描配置目录与历史默认目录（支持模板创建的 `/` 子文件夹）
                @Suppress("DEPRECATION")
                val roots = LinkedHashSet<File>().apply {
                    fun addDir(target: DownloadManager.TargetDirectory) {
                        val sub = target.relativePath.substringAfter('/', "FurFlix")
                        add(File(Environment.getExternalStoragePublicDirectory(target.rootDir), sub))
                    }
                    addDir(configuredImageDir)
                    addDir(configuredNonImageDir)
                    add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "FurFlix"))
                    add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "FurFlix"))
                    add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FurFlix"))
                }
                val seenPaths = HashSet<String>()
                for (dir in roots) {
                    if (!dir.exists() || !dir.isDirectory) continue
                    dir.walkTopDown()
                        .filter { it.isFile && seenPaths.add(it.absolutePath) }
                        .forEach { file ->
                            val mime = guessMimeFromName(file.name)
                            val isImg = mime.isEmpty() || mime.startsWith("image/")
                            var w = 0
                            var h = 0
                            if (isImg) {
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(file.absolutePath, bounds)
                                w = bounds.outWidth
                                h = bounds.outHeight
                            }
                            rawItems.add(
                                DownloadedItem(
                                    uri = Uri.fromFile(file),
                                    filename = file.name,
                                    width = w,
                                    height = h,
                                    mimeType = mime,
                                    relativePath = file.parentFile?.absolutePath.orEmpty(),
                                    dateAddedSec = file.lastModified() / 1000L
                                )
                            )
                        }
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadHelper", "Error getting downloaded images", e)
        }
        pairSidecarThumbnails(rawItems).sortedByDescending { it.dateAddedSec }
    }

    /**
     * 将同目录中与非图片媒体同主文件名的缩略图绑定到媒体卡片的 [DownloadedItem.sidecarThumbUri]，
     * 并从顶层列表隐藏已被绑定的附属缩略图，避免下载页出现“音频+封面”两条重复卡片。
     */
    internal fun pairSidecarThumbnails(items: List<DownloadedItem>): List<DownloadedItem> {
        if (items.isEmpty()) return items
        val thumbLookup = HashMap<String, DownloadedItem>()
        for (item in items) {
            if (item.isImage) {
                val key = stemKey(item.relativePath, item.filename)
                thumbLookup.putIfAbsent(key, item)
            }
        }
        val pairedSidecarUris = HashSet<Uri>()
        val enriched = items.map { item ->
            if (!item.isImage) {
                val key = stemKey(item.relativePath, item.filename)
                val sidecar = thumbLookup[key]
                if (sidecar != null) {
                    pairedSidecarUris.add(sidecar.uri)
                    item.copy(
                        sidecarThumbUri = sidecar.uri,
                        width = if (item.width > 0) item.width else sidecar.width,
                        height = if (item.height > 0) item.height else sidecar.height
                    )
                } else {
                    item
                }
            } else {
                item
            }
        }
        return enriched.filterNot { it.isImage && it.uri in pairedSidecarUris }
    }

    private fun stemKey(relativePath: String, filename: String): String {
        val dir = relativePath.trimEnd('/').lowercase(Locale.ROOT)
        val stem = filename.substringBeforeLast('.', filename).lowercase(Locale.ROOT)
        return "$dir/$stem"
    }

    fun guessMimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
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
            else -> ""
        }
    }

    /**
     * 解析已下载条目的作品 ID：优先读 `downloads_meta` 中的 uri/文件名反向索引
     * （兼容不含 `{id}` 的自定义命名模板），无命中再回落文件名尾部 `_<id>` 解析。
     */
    fun resolvePostId(context: Context, uri: Uri?, filename: String): String? {
        val prefs = context.getSharedPreferences("downloads_meta", Context.MODE_PRIVATE)
        if (uri != null) {
            prefs.getString("uri:$uri", null)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        if (filename.isNotBlank()) {
            prefs.getString("file:$filename", null)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return DownloadedMediaRegistry.postIdFromFileName(filename)
    }

    fun exists(context: Context, uri: Uri): Boolean = try {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null
            )?.use { it.moveToFirst() } ?: false
        } else {
            uri.path?.let { File(it).exists() } ?: false
        }
    } catch (e: Exception) {
        Log.w("DownloadHelper", "exists() query failed, keeping registration", e)
        true
    }

    fun deleteImage(context: Context, uri: Uri, sidecarThumbUri: Uri? = null): Boolean {
        return try {
            val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: ""
            val id = resolvePostId(context, uri, name)
            val deleted = if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null) > 0
            } else {
                uri.path?.let { File(it).delete() } ?: false
            }
            if (deleted) {
                sidecarThumbUri?.let { thumb ->
                    runCatching {
                        if (thumb.scheme == "content") {
                            context.contentResolver.delete(thumb, null, null)
                        } else {
                            thumb.path?.let { File(it).delete() }
                        }
                    }
                }
                val prefs = context.getSharedPreferences("downloads_meta", Context.MODE_PRIVATE)
                prefs.edit().apply {
                    if (!id.isNullOrEmpty()) remove(id)
                    if (name.isNotBlank()) remove("file:$name")
                    remove("uri:$uri")
                    apply()
                }
                if (!id.isNullOrEmpty()) {
                    DownloadedMediaRegistry.unregister(id)
                }
            }
            deleted
        } catch (e: Exception) {
            Log.e("DownloadHelper", "Failed to delete image", e)
            false
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = try {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}
