package com.furflix.app.data.local

import android.annotation.SuppressLint
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import org.brotli.dec.BrotliInputStream

@SuppressLint("StaticFieldLeak")
class TagsDatabase(private val context: Context) {

    private val compressedAssetName = "tags_fur_v4.brbin"
    private val localDbName = "tags_fur_v5.db"
    @Volatile
    private var db: SQLiteDatabase? = null

    fun prefetch() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                getDatabase()
            } catch (e: Exception) {
                android.util.Log.e("TagsDatabase", "Error prefetching database", e)
            }
        }
    }

    suspend fun searchTags(query: String, limit: Int = 10): List<String> = withContext(Dispatchers.IO) {
        val database = getDatabase()
        val tags = mutableListOf<String>()
        val cursor = try {
            val safeQuery = query.replace("\"", "")
            database.rawQuery(
                """
                SELECT tags.name 
                FROM tags_fts 
                JOIN tags ON tags_fts.rowid = tags.id 
                WHERE tags_fts.name MATCH ? 
                ORDER BY 
                    CASE WHEN tags.name LIKE ? THEN 0 ELSE 1 END,
                    tags.post_count DESC 
                LIMIT ?
                """.trimIndent(),
                arrayOf("\"$safeQuery*\"", "$safeQuery%", limit.toString())
            )
        } catch (e: Exception) {
            android.util.Log.e("TagsDatabase", "Error searching tags for '$query'", e)
            return@withContext emptyList()
        }
        cursor.use {
            if (it.moveToFirst()) {
                do {
                    tags.add(it.getString(0))
                } while (it.moveToNext())
            }
        }
        tags
    }

    @Synchronized
    private fun getDatabase(): SQLiteDatabase {
        db?.let { if (it.isOpen) return it }
        val dbFile = context.getDatabasePath(localDbName)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            buildLocalDatabaseFromAsset(dbFile)
        }
        val opened = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        db = opened
        return opened
    }

    private fun buildLocalDatabaseFromAsset(dbFile: File) {
        dbFile.parentFile?.mkdirs()
        val tempFile = File(dbFile.absolutePath + ".tmp")
        cleanupSqliteArtifacts(tempFile)
        try {
            val buildDb = SQLiteDatabase.openOrCreateDatabase(tempFile, null)
            try {
                buildDb.execSQL("PRAGMA synchronous = OFF")
                buildDb.execSQL("PRAGMA journal_mode = OFF")
                buildDb.execSQL("PRAGMA temp_store = MEMORY")
                buildDb.execSQL("PRAGMA cache_size = -16000")
                buildDb.execSQL(
                    """
                    CREATE TABLE tags (
                        id INTEGER PRIMARY KEY,
                        name TEXT,
                        post_count INTEGER
                    )
                    """.trimIndent()
                )
                buildDb.execSQL(
                    """CREATE VIRTUAL TABLE tags_fts USING fts4(content="tags", name TEXT)"""
                )

                val insertStmt = buildDb.compileStatement(
                    "INSERT INTO tags(name, post_count) VALUES(?, ?)"
                )
                buildDb.beginTransaction()
                try {
                    context.assets.open(compressedAssetName).use { rawIn ->
                        BrotliInputStream(rawIn).use { br ->
                            BufferedReader(InputStreamReader(br, Charsets.UTF_8), 32 * 1024).use { reader ->
                                var line: String?
                                while (reader.readLine().also { line = it } != null) {
                                    val row = line ?: continue
                                    val tabIdx = row.lastIndexOf('\t')
                                    if (tabIdx <= 0 || tabIdx >= row.lastIndex) continue
                                    val name = row.substring(0, tabIdx)
                                    val count = row.substring(tabIdx + 1).toLongOrNull() ?: 0L
                                    insertStmt.clearBindings()
                                    insertStmt.bindString(1, name)
                                    insertStmt.bindLong(2, count)
                                    insertStmt.executeInsert()
                                }
                            }
                        }
                    }
                    buildDb.setTransactionSuccessful()
                } finally {
                    buildDb.endTransaction()
                    insertStmt.close()
                }

                buildDb.execSQL("CREATE INDEX idx_tags_name ON tags(name COLLATE NOCASE)")
                buildDb.execSQL("INSERT INTO tags_fts(tags_fts) VALUES('rebuild')")
            } finally {
                buildDb.close()
            }

            if (dbFile.exists()) dbFile.delete()
            if (!tempFile.renameTo(dbFile)) {
                tempFile.copyTo(dbFile, overwrite = true)
                tempFile.delete()
            }
            cleanupSqliteSidecars(tempFile)
            cleanupSqliteSidecars(dbFile)
            // 清理早期版本遗留的未压缩 tags_fur_v4.db，释放用户约 33 MB 内部存储
            cleanupSqliteArtifacts(context.getDatabasePath("tags_fur_v4.db"))
        } catch (e: Exception) {
            cleanupSqliteArtifacts(tempFile)
            throw e
        }
    }

    private fun cleanupSqliteArtifacts(base: File) {
        if (base.exists()) base.delete()
        cleanupSqliteSidecars(base)
    }

    private fun cleanupSqliteSidecars(base: File) {
        listOf("-journal", "-wal", "-shm").forEach { suffix ->
            val f = File(base.absolutePath + suffix)
            if (f.exists()) f.delete()
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: TagsDatabase? = null

        fun getInstance(context: Context): TagsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TagsDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
