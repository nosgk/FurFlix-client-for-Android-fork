package com.furflix.app.data.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CachedDocEntry(
    val file: File,
    val fileName: String,
    val ext: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val url: String = "",
    val title: String = "",
    val author: String = "",
    val postId: String = "",
    val coverUrl: String = ""
)

/**
 * 文档类资源（PDF/docx/rtf/odt/txt 等原件）的持久字节缓存：cacheDir/docs 下
 * 按 URL 哈希落盘。缓存优先——重开同一作品零下载直接出文，与图片的
 * Coil 磁盘缓存同级；由 [CacheJanitor] 按 TTL 与总量上限修剪（LRU）。
 */
object DocFileCache {
    private const val DIR_NAME = "docs"
    private const val META_PREFS = "doc_cache_meta_v1"

    /** 文档缓存总量上限（字节） */
    private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024

    /** 条目 TTL：30 天未触碰即视为可清理 */
    private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    fun cacheDir(context: android.content.Context): File =
        File(context.cacheDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun fileFor(context: android.content.Context, url: String, ext: String): File {
        val safeExt = ext.lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
        return File(cacheDir(context), sha1(url) + "." + safeExt)
    }

    /**
     * 缓存优先取件：命中直接返回（并刷新 LRU 触点），未命中走 [fetch] 下载
     * 后落盘。[fetch] 返回 null（超限/网络失败）时不留半截文件。
     */
    suspend fun obtain(
        context: android.content.Context,
        url: String,
        ext: String,
        fetch: suspend () -> ByteArray?
    ): File? {
        val file = fileFor(context, url, ext)
        if (file.isFile && file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val bytes = fetch() ?: return null
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    file.writeBytes(bytes)
                    tmp.delete()
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }
        return file
    }

    /** 配额/TTL 修剪：过期先删，超总量从最旧开始淘汰（被 [CacheJanitor] 调用）。 */
    fun trim(context: android.content.Context) {
        val dir = cacheDir(context)
        val now = System.currentTimeMillis()
        val live = dir.listFiles()?.filter { it.isFile } ?: return
        var total = 0L
        val fresh = mutableListOf<File>()
        val removed = mutableListOf<String>()
        for (f in live) {
            if (now - f.lastModified() > MAX_AGE_MS) {
                if (f.delete()) removed.add(f.name)
            } else {
                fresh.add(f)
                total += f.length()
            }
        }
        for (f in fresh.sortedBy { it.lastModified() }) {
            if (total <= MAX_TOTAL_BYTES) break
            val len = f.length()
            if (f.delete()) {
                total -= len
                removed.add(f.name)
            }
        }
        if (removed.isNotEmpty()) {
            val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            prefs.edit().apply {
                removed.forEach { remove(it) }
            }.apply()
        }
    }

    /** 记录缓存文档的可读元数据，供「已下载 → 已缓存 → 书库」离线展示与直达阅读。 */
    fun recordMetadata(
        context: Context,
        url: String,
        ext: String,
        title: String,
        author: String = "",
        postId: String = "",
        coverUrl: String = ""
    ) {
        if (url.isBlank()) return
        val fileName = fileFor(context, url, ext).name
        recordMetadataByFileName(
            context = context,
            fileName = fileName,
            url = url,
            ext = ext,
            title = title,
            author = author,
            postId = postId,
            coverUrl = coverUrl
        )
    }

    fun recordMetadataByFileName(
        context: Context,
        fileName: String,
        url: String,
        ext: String,
        title: String,
        author: String = "",
        postId: String = "",
        coverUrl: String = ""
    ) {
        if (fileName.isBlank()) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            val existing = prefs.getString(fileName, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val json = JSONObject().apply {
                put("url", url.ifBlank { existing?.optString("url").orEmpty() })
                put("ext", ext.lowercase().ifBlank { existing?.optString("ext").orEmpty() })
                put("title", title.ifBlank { existing?.optString("title").orEmpty() })
                put("author", author.ifBlank { existing?.optString("author").orEmpty() })
                put("postId", postId.ifBlank { existing?.optString("postId").orEmpty() })
                put("coverUrl", coverUrl.ifBlank { existing?.optString("coverUrl").orEmpty() })
                put("savedAt", System.currentTimeMillis())
            }
            prefs.edit().putString(fileName, json.toString()).apply()
        }
    }

    /** 列出磁盘上全部真实缓存文档，按最近访问时间倒序排列。 */
    fun listCachedDocs(context: Context): List<CachedDocEntry> {
        val dir = cacheDir(context)
        val files = dir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && !it.name.endsWith(".tmp") }
            ?: return emptyList()
        val prefs = context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
        return files.map { file ->
            val rawJson = prefs.getString(file.name, null)
            val meta = rawJson?.let { runCatching { JSONObject(it) }.getOrNull() }
            val ext = meta?.optString("ext").orEmpty().ifBlank {
                file.extension.lowercase().ifBlank { "bin" }
            }
            val url = meta?.optString("url").orEmpty()
            val title = meta?.optString("title").orEmpty().ifBlank {
                url.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
                    .replace('_', ' ')
                    .ifBlank { file.nameWithoutExtension.take(12) + "." + ext }
            }
            CachedDocEntry(
                file = file,
                fileName = file.name,
                ext = ext,
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                url = url,
                title = title,
                author = meta?.optString("author").orEmpty(),
                postId = meta?.optString("postId").orEmpty(),
                coverUrl = meta?.optString("coverUrl").orEmpty()
            )
        }.sortedByDescending { it.lastModifiedMs }
    }

    fun deleteCachedDoc(context: Context, fileName: String): Boolean {
        val file = File(cacheDir(context), fileName)
        val deleted = !file.exists() || file.delete()
        context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit().remove(fileName).apply()
        return deleted
    }

    fun clearAll(context: Context) {
        val dir = cacheDir(context)
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        context.applicationContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
