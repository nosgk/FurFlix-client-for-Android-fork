package com.furay.app.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.furay.app.data.local.db.CompactBinaryCodec
import com.furay.app.data.local.db.FurayHistoryDatabase
import com.furay.app.data.log.AppLog
import com.furay.app.utils.DocumentTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale

enum class LocalBookSource {
    IMPORTED,
    LINKED_FOLDER
}

data class LinkedLocalFolder(
    val treeUri: String,
    val displayName: String,
    val linkedAtMs: Long,
    val accessible: Boolean = true,
    val documentCount: Int = 0
)

data class LocalBookItem(
    val id: String,
    val source: LocalBookSource,
    val title: String,
    val fileName: String,
    val ext: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val localFile: File? = null,
    val contentUri: String = "",
    val folderUri: String = "",
    val folderName: String = "",
    val relativePath: String = "",
    val pageIndex: Int = 0,
    val totalPages: Int = 0
) {
    /** Stable key used to persist and restore reading progress in v3 database. */
    val progressUrlKey: String
        get() = when (source) {
            LocalBookSource.IMPORTED -> "localbook://$id"
            LocalBookSource.LINKED_FOLDER -> contentUri.ifBlank { "localuri://$id" }
        }

    val progressFraction: Float
        get() = if (totalPages > 0) ((pageIndex + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) else 0f

    val isPdf: Boolean
        get() = ext.equals("pdf", ignoreCase = true)
}

data class LocalLibrarySnapshot(
    val importedBooks: List<LocalBookItem> = emptyList(),
    val linkedFolders: List<LinkedLocalFolder> = emptyList(),
    val folderBooks: Map<String, List<LocalBookItem>> = emptyMap()
) {
    val totalBookCount: Int
        get() = importedBooks.size + folderBooks.values.sumOf { it.size }

    val totalSizeBytes: Long
        get() = importedBooks.sumOf { it.sizeBytes } +
            folderBooks.values.sumOf { list -> list.sumOf { it.sizeBytes } }
}

data class LocalImportResult(
    val imported: List<LocalBookItem>,
    val skippedCount: Int
)

/**
 * Manages locally imported documents (`filesDir/local_books`) and SAF-linked local folders
 * (`OpenDocumentTree` with persistable read URI permissions) for the Document Reader & Library.
 */
object LocalLibraryManager {

    private const val TAG = "LocalLibrary"
    private const val IMPORTED_DIR_NAME = "local_books"
    private const val PREFS_NAME = "local_library_meta_v1"
    private const val KEY_IMPORTED_META = "imported_books_json"
    private const val KEY_LINKED_FOLDERS = "linked_folders_json"

    const val MAX_IMPORT_BYTES: Long = 64L * 1024L * 1024L
    private const val MAX_FOLDER_SCAN_DEPTH = 4
    private const val MAX_DOCS_PER_FOLDER = 500
    private val NATURAL_TOKEN_RE = Regex("(\\d+|\\D+)")

    fun isSupportedDocumentExtension(ext: String): Boolean {
        val clean = ext.trim().lowercase(Locale.ROOT).removePrefix(".")
        return clean == "pdf" || DocumentTextExtractor.isSupported(clean)
    }

    fun inferExtension(displayName: String, mimeType: String? = null): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromName.isNotEmpty() && fromName != displayName.lowercase(Locale.ROOT) &&
            isSupportedDocumentExtension(fromName)
        ) {
            return fromName
        }
        return when (mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()) {
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            "text/markdown", "text/x-markdown" -> "md"
            "text/html", "application/xhtml+xml" -> "html"
            "application/epub+zip" -> "epub"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/msword" -> "doc"
            "application/vnd.oasis.opendocument.text" -> "odt"
            "application/rtf", "text/rtf" -> "rtf"
            "application/x-fictionbook+xml", "application/x-fictionbook" -> "fb2"
            else -> fromName
        }
    }

    fun deriveBookTitle(fileName: String): String {
        val base = fileName.substringBeforeLast('.', fileName).trim()
        return base.ifBlank { fileName.trim().ifBlank { "Untitled" } }
    }

    /** Natural alphanumeric comparator so `Chapter 2` sorts before `Chapter 10`. */
    fun compareNatural(a: String, b: String): Int {
        val tokensA = NATURAL_TOKEN_RE.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val tokensB = NATURAL_TOKEN_RE.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        val len = minOf(tokensA.size, tokensB.size)
        for (i in 0 until len) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            if (ta == tb) continue
            val na = ta.toBigIntegerOrNull()
            val nb = tb.toBigIntegerOrNull()
            val cmp = if (na != null && nb != null) na.compareTo(nb) else ta.compareTo(tb)
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
    }

    private fun importedDir(context: Context): File =
        File(context.applicationContext.filesDir, IMPORTED_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Copies one or more SAF-picked local files into persistent app storage. */
    suspend fun importLocalFiles(context: Context, uris: List<Uri>): LocalImportResult =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val resolver = app.contentResolver
            val dir = importedDir(app)
            val metaMap = readImportedMetaMap(app)
            val imported = ArrayList<LocalBookItem>(uris.size)
            var skipped = 0

            for (uri in uris) {
                val rawName = queryDisplayName(app, uri)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "document_${System.currentTimeMillis()}.txt"
                val mime = runCatching { resolver.getType(uri) }.getOrNull()
                val ext = inferExtension(rawName, mime)
                if (!isSupportedDocumentExtension(ext)) {
                    skipped++
                    continue
                }

                val tmpFile = File(dir, ".import_${System.nanoTime()}.$ext")
                try {
                    val digest = MessageDigest.getInstance("SHA-1")
                    var totalBytes = 0L
                    resolver.openInputStream(uri)?.use { input ->
                        tmpFile.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                totalBytes += read
                                if (totalBytes > MAX_IMPORT_BYTES) {
                                    error("File exceeds 64 MB limit")
                                }
                                digest.update(buf, 0, read)
                                output.write(buf, 0, read)
                            }
                        }
                    } ?: error("Unable to open input stream")

                    if (totalBytes <= 0L) {
                        tmpFile.delete()
                        skipped++
                        continue
                    }

                    val hashHex = digest.digest().joinToString("") { "%02x".format(it) }.take(20)
                    val storedFileName = "${hashHex}.$ext"
                    val destFile = File(dir, storedFileName)
                    if (destFile.exists()) destFile.delete()
                    if (!tmpFile.renameTo(destFile)) {
                        tmpFile.copyTo(destFile, overwrite = true)
                        tmpFile.delete()
                    }
                    val now = System.currentTimeMillis()
                    runCatching { destFile.setLastModified(now) }
                    val title = deriveBookTitle(rawName)
                    val entryJson = JSONObject().apply {
                        put("title", title)
                        put("originalName", rawName)
                        put("ext", ext)
                        put("importedAtMs", now)
                    }
                    metaMap[storedFileName] = entryJson
                    imported.add(
                        LocalBookItem(
                            id = storedFileName,
                            source = LocalBookSource.IMPORTED,
                            title = title,
                            fileName = rawName,
                            ext = ext,
                            sizeBytes = destFile.length(),
                            lastModifiedMs = now,
                            localFile = destFile
                        )
                    )
                } catch (e: Exception) {
                    tmpFile.delete()
                    AppLog.warning(TAG, "Import failed for $rawName: ${e.message}")
                    skipped++
                }
            }

            if (imported.isNotEmpty()) {
                writeImportedMetaMap(app, metaMap)
            }
            LocalImportResult(imported = imported, skippedCount = skipped)
        }

    /** Deletes a locally imported book copy (does not affect the user's original external file). */
    suspend fun deleteImportedBook(context: Context, bookId: String): Boolean =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val file = File(importedDir(app), bookId)
            val deleted = !file.exists() || file.delete()
            val metaMap = readImportedMetaMap(app)
            if (metaMap.remove(bookId) != null) {
                writeImportedMetaMap(app, metaMap)
            }
            deleted
        }

    /** Persists read permission for a SAF document tree URI and registers the folder. */
    suspend fun linkLocalFolder(context: Context, treeUri: Uri): Result<LinkedLocalFolder> =
        withContext(Dispatchers.IO) {
            runCatching {
                val app = context.applicationContext
                runCatching {
                    app.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }.onFailure { err ->
                    AppLog.warning(TAG, "takePersistableUriPermission warning: ${err.message}")
                }
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val folderDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
                val displayName = queryDisplayName(app, folderDocUri)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: treeDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Folder" }

                val now = System.currentTimeMillis()
                val existing = readLinkedFolders(app).toMutableList()
                val uriStr = treeUri.toString()
                existing.removeAll { it.treeUri == uriStr }
                val folder = LinkedLocalFolder(
                    treeUri = uriStr,
                    displayName = displayName,
                    linkedAtMs = now,
                    accessible = true
                )
                existing.add(0, folder)
                writeLinkedFolders(app, existing)
                folder
            }
        }

    /** Unlinks a folder and releases its persisted read URI permission without deleting any files. */
    suspend fun unlinkLocalFolder(context: Context, treeUriString: String) =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val existing = readLinkedFolders(app).filterNot { it.treeUri == treeUriString }
            writeLinkedFolders(app, existing)
            runCatching {
                app.contentResolver.releasePersistableUriPermission(
                    Uri.parse(treeUriString),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }

    /** Loads all imported books and scans all linked local folders, enriched with reading progress. */
    suspend fun loadLibrarySnapshot(context: Context): LocalLibrarySnapshot =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val progressDao = runCatching {
                FurayHistoryDatabase.getInstance(app).docReadingProgressDao()
            }.getOrNull()

            val importedBooks = loadImportedBooks(app, progressDao)
            val storedFolders = readLinkedFolders(app)
            val updatedFolders = ArrayList<LinkedLocalFolder>(storedFolders.size)
            val folderBooks = LinkedHashMap<String, List<LocalBookItem>>(storedFolders.size)

            for (folder in storedFolders) {
                val (accessible, docs) = scanFolderTree(app, folder, progressDao)
                updatedFolders.add(
                    folder.copy(
                        accessible = accessible,
                        documentCount = docs.size
                    )
                )
                folderBooks[folder.treeUri] = docs
            }

            LocalLibrarySnapshot(
                importedBooks = importedBooks,
                linkedFolders = updatedFolders,
                folderBooks = folderBooks
            )
        }

    /** Reads bytes safely from a SAF content URI up to [maxBytes]. */
    suspend fun readUriBytes(
        context: Context,
        uri: Uri,
        maxBytes: Long = MAX_IMPORT_BYTES
    ): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            context.applicationContext.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) error("Document exceeds size limit")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }.onFailure { err ->
            AppLog.warning(TAG, "Failed reading content URI: ${err.message}")
        }.getOrNull()
    }

    private fun loadImportedBooks(
        app: Context,
        progressDao: com.furay.app.data.local.db.DocReadingProgressDao?
    ): List<LocalBookItem> {
        val dir = importedDir(app)
        val files = dir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && !it.name.startsWith(".") }
            .orEmpty()
        if (files.isEmpty()) return emptyList()
        val metaMap = readImportedMetaMap(app)
        return files.mapNotNull { file ->
            val meta = metaMap[file.name]
            val ext = meta?.optString("ext").orEmpty().ifBlank { file.extension.lowercase(Locale.ROOT) }
            if (!isSupportedDocumentExtension(ext)) return@mapNotNull null
            val originalName = meta?.optString("originalName").orEmpty().ifBlank { file.name }
            val title = meta?.optString("title").orEmpty().ifBlank { deriveBookTitle(originalName) }
            val progressKey = CompactBinaryCodec.stableNegativeKey("localbook://${file.name}")
            val progress = runCatching { progressDao?.getSync(progressKey) }.getOrNull()
            LocalBookItem(
                id = file.name,
                source = LocalBookSource.IMPORTED,
                title = title,
                fileName = originalName,
                ext = ext,
                sizeBytes = file.length(),
                lastModifiedMs = maxOf(file.lastModified(), meta?.optLong("importedAtMs", 0L) ?: 0L),
                localFile = file,
                pageIndex = progress?.pageIndex ?: 0,
                totalPages = progress?.totalPages ?: 0
            )
        }.sortedByDescending { it.lastModifiedMs }
    }

    private fun scanFolderTree(
        app: Context,
        folder: LinkedLocalFolder,
        progressDao: com.furay.app.data.local.db.DocReadingProgressDao?
    ): Pair<Boolean, List<LocalBookItem>> {
        val treeUri = runCatching { Uri.parse(folder.treeUri) }.getOrNull() ?: return false to emptyList()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return false to emptyList()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val discovered = ArrayList<LocalBookItem>()
        var rootAccessible = false

        fun walk(parentDocId: String, relPrefix: String, depth: Int) {
            if (depth > MAX_FOLDER_SCAN_DEPTH || discovered.size >= MAX_DOCS_PER_FOLDER) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val cursor = try {
                app.contentResolver.query(childrenUri, projection, null, null, null)
            } catch (e: SecurityException) {
                AppLog.warning(TAG, "Folder permission lost for ${folder.displayName}: ${e.message}")
                return
            } catch (e: Exception) {
                AppLog.warning(TAG, "Folder scan failed for ${folder.displayName}: ${e.message}")
                return
            }
            if (cursor == null) return
            if (depth == 0) rootAccessible = true

            cursor.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                val subDirs = ArrayList<Pair<String, String>>()
                while (c.moveToNext() && discovered.size < MAX_DOCS_PER_FOLDER) {
                    val docId = if (idIdx >= 0) c.getString(idIdx) else continue
                    val name = (if (nameIdx >= 0) c.getString(nameIdx) else null).orEmpty()
                    if (docId.isNullOrBlank() || name.isBlank() || name.startsWith(".")) continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val nextPrefix = if (relPrefix.isEmpty()) name else "$relPrefix/$name"
                        subDirs.add(docId to nextPrefix)
                        continue
                    }
                    val ext = inferExtension(name, mime)
                    if (!isSupportedDocumentExtension(ext)) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                    val sizeBytes = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val lastMod = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx).coerceAtLeast(0L) else 0L
                    val progressKey = CompactBinaryCodec.stableNegativeKey(docUri)
                    val progress = runCatching { progressDao?.getSync(progressKey) }.getOrNull()
                    discovered.add(
                        LocalBookItem(
                            id = docUri,
                            source = LocalBookSource.LINKED_FOLDER,
                            title = deriveBookTitle(name),
                            fileName = name,
                            ext = ext,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastMod,
                            contentUri = docUri,
                            folderUri = folder.treeUri,
                            folderName = folder.displayName,
                            relativePath = relPrefix,
                            pageIndex = progress?.pageIndex ?: 0,
                            totalPages = progress?.totalPages ?: 0
                        )
                    )
                }
                subDirs.sortWith { a, b -> compareNatural(a.second, b.second) }
                for ((subId, subRel) in subDirs) {
                    if (discovered.size >= MAX_DOCS_PER_FOLDER) break
                    walk(subId, subRel, depth + 1)
                }
            }
        }

        walk(rootDocId, "", 0)
        discovered.sortWith { a, b ->
            val relCmp = compareNatural(a.relativePath, b.relativePath)
            if (relCmp != 0) relCmp else compareNatural(a.fileName, b.fileName)
        }
        return rootAccessible to discovered
    }

    private fun readImportedMetaMap(app: Context): MutableMap<String, JSONObject> {
        val raw = prefs(app).getString(KEY_IMPORTED_META, null) ?: return LinkedHashMap()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return LinkedHashMap()
        val out = LinkedHashMap<String, JSONObject>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            obj.optJSONObject(k)?.let { out[k] = it }
        }
        return out
    }

    private fun writeImportedMetaMap(app: Context, map: Map<String, JSONObject>) {
        val root = JSONObject()
        map.forEach { (k, v) -> root.put(k, v) }
        prefs(app).edit().putString(KEY_IMPORTED_META, root.toString()).apply()
    }

    private fun readLinkedFolders(app: Context): List<LinkedLocalFolder> {
        val raw = prefs(app).getString(KEY_LINKED_FOLDERS, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LinkedLocalFolder>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val uri = item.optString("treeUri").trim()
            if (uri.isEmpty()) continue
            out.add(
                LinkedLocalFolder(
                    treeUri = uri,
                    displayName = item.optString("displayName").ifBlank { "Folder" },
                    linkedAtMs = item.optLong("linkedAtMs", 0L)
                )
            )
        }
        return out
    }

    private fun writeLinkedFolders(app: Context, folders: List<LinkedLocalFolder>) {
        val arr = JSONArray()
        for (f in folders) {
            arr.put(
                JSONObject().apply {
                    put("treeUri", f.treeUri)
                    put("displayName", f.displayName)
                    put("linkedAtMs", f.linkedAtMs)
                }
            )
        }
        prefs(app).edit().putString(KEY_LINKED_FOLDERS, arr.toString()).apply()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.applicationContext.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
