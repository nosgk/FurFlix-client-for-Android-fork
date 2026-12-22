package com.furflix.app.data.local.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * String interning dictionary shared across browsing history, card stats, recommendation tables,
 * and comic/story series caches. Stores each distinct tag / artist / species / theme / category /
 * fileType once as an Int ID.
 */
@Entity(
    tableName = "string_dict",
    indices = [Index(value = ["kind", "value"], unique = true)]
)
data class StringDictEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val kind: Int,
    val value: String
)

/**
 * v3 Unlimited browsing history and card stats table.
 * - Uses INTEGER PRIMARY KEY (`submission_id` = SQLite ROWID, zero extra PK B-tree).
 * - Packs `visited` (bit 0) and `favorited` (bit 1) into a single 1-byte `flags` column.
 * - Stores epoch seconds (4 bytes) instead of milliseconds (8 bytes) for fetched/updated timestamps.
 * - Sparse/text fields live in a v3 bitmask + preset-dictionary compressed binary payload.
 */
@Entity(
    tableName = "submission_stats",
    indices = [
        Index(value = ["flags", "updated_sec"]),
        Index(value = ["flags", "fetched_sec"])
    ]
)
data class SubmissionStatsEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: Long,
    val flags: Int,
    @ColumnInfo(name = "fetched_sec") val fetchedSec: Int,
    @ColumnInfo(name = "updated_sec") val updatedSec: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
) {
    val isVisited: Boolean get() = (flags and FLAG_VISITED) != 0
    val isFavorited: Boolean get() = (flags and FLAG_FAVORITED) != 0

    companion object {
        const val FLAG_VISITED = 1
        const val FLAG_FAVORITED = 2
        fun packFlags(visited: Boolean, favorited: Boolean): Int =
            (if (visited) FLAG_VISITED else 0) or (if (favorited) FLAG_FAVORITED else 0)
    }
}

/**
 * v3 Unlimited user profile visit history table (also powers Watchlist "Recently Viewed" sort).
 * Packs username, displayName, and 1-byte pattern-compressed avatar URL into a single tiny blob.
 */
@Entity(
    tableName = "user_visits",
    indices = [Index(value = ["visited_sec"])]
)
data class UserVisitEntity(
    @PrimaryKey @ColumnInfo(name = "username_key") val usernameKey: String,
    @ColumnInfo(name = "visited_sec") val visitedSec: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * v3 Unlimited recommendation interaction seeds (favorites, downloads, dwells, bounces, watches).
 * Uses INTEGER PRIMARY KEY (`seed_id` = SQLite ROWID, zero extra PK B-tree):
 * positive = numeric submissionId; negative = deterministic 64-bit hash for watch/anon seeds.
 */
@Entity(
    tableName = "rec_seeds",
    indices = [Index(value = ["interacted_sec"])]
)
data class RecSeedEntity(
    @PrimaryKey @ColumnInfo(name = "seed_id") val seedId: Long,
    @ColumnInfo(name = "source_ord") val sourceOrd: Int,
    @ColumnInfo(name = "interacted_sec") val interactedSec: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * v3 Unlimited viewport impression records for recommendation fatigue decay.
 * INTEGER PRIMARY KEY (`submission_id` = ROWID); `count_flags` packs clicked (bit 0) + count (ushr 1).
 */
@Entity(
    tableName = "rec_impressions",
    indices = [Index(value = ["last_seen_sec"])]
)
data class RecImpressionEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: Long,
    @ColumnInfo(name = "count_flags") val countFlags: Int,
    @ColumnInfo(name = "last_seen_sec") val lastSeenSec: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
) {
    val isClicked: Boolean get() = (countFlags and 1) != 0
    val count: Int get() = countFlags ushr 1

    companion object {
        fun packCountFlags(count: Int, clicked: Boolean): Int =
            (count.coerceAtLeast(0) shl 1) or (if (clicked) 1 else 0)
    }
}

/**
 * v3 Unlimited timestamped activity session events powering profile analytics & briefs.
 */
@Entity(
    tableName = "rec_activity_events",
    indices = [
        Index(value = ["ts_sec"]),
        Index(value = ["submission_id", "ts_sec"])
    ]
)
data class RecActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "ts_sec") val tsSec: Int,
    @ColumnInfo(name = "dwell_ms") val dwellMs: Int,
    @ColumnInfo(name = "source_ord") val sourceOrd: Int,
    @ColumnInfo(name = "submission_id") val submissionId: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Compressed key-value store for recommendation preferences, custom/suppressed tags, etc.
 */
@Entity(tableName = "rec_preferences")
data class RecPreferenceEntity(
    @PrimaryKey @ColumnInfo(name = "pref_key") val prefKey: String,
    @ColumnInfo(name = "value_blob", typeAffinity = ColumnInfo.BLOB) val valueBlob: ByteArray
)

/**
 * v3 Persistent mapping from integer submissionId (ROWID) -> template-compressed fullImageUrl.
 */
@Entity(
    tableName = "hero_urls",
    indices = [Index(value = ["updated_sec"])]
)
data class HeroUrlEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: Long,
    @ColumnInfo(name = "url_blob", typeAffinity = ColumnInfo.BLOB) val urlBlob: ByteArray,
    @ColumnInfo(name = "updated_sec") val updatedSec: Int
)

/**
 * v3 Compressed resolved comic/story series cache entry.
 * Uses 64-bit FNV-1a ROWID (`series_id`), epoch seconds (`updated_sec`), and packed `meta_flags`
 * (bit 0 = isStory, bits 1..31 = pageCount).
 */
@Entity(
    tableName = "comic_series_cache",
    indices = [Index(value = ["updated_sec"])]
)
data class ComicSeriesCacheEntity(
    @PrimaryKey @ColumnInfo(name = "series_id") val seriesId: Long,
    @ColumnInfo(name = "updated_sec") val updatedSec: Int,
    @ColumnInfo(name = "meta_flags") val metaFlags: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
) {
    val isStory: Boolean get() = (metaFlags and 1) != 0
    val pageCount: Int get() = metaFlags ushr 1

    companion object {
        fun packMetaFlags(pageCount: Int, isStory: Boolean): Int =
            (pageCount.coerceAtLeast(0) shl 1) or (if (isStory) 1 else 0)
    }
}

/**
 * v3 Compact integer reverse lookup mapping any member submission ROWID -> cached series ROWID.
 */
@Entity(
    tableName = "comic_series_members",
    indices = [Index(value = ["series_id"])]
)
data class ComicSeriesMemberEntity(
    @PrimaryKey @ColumnInfo(name = "post_id") val postId: Long,
    @ColumnInfo(name = "series_id") val seriesId: Long,
    @ColumnInfo(name = "updated_sec") val updatedSec: Int
)

/**
 * v3 Persistent document reader progress bookmarks (ROWID keyed by doc/submission hash).
 */
@Entity(
    tableName = "doc_reading_progress",
    indices = [Index(value = ["updated_sec"])]
)
data class DocReadingProgressEntity(
    @PrimaryKey @ColumnInfo(name = "doc_key") val docKey: Long,
    @ColumnInfo(name = "page_index") val pageIndex: Int,
    @ColumnInfo(name = "total_pages") val totalPages: Int,
    @ColumnInfo(name = "chapter_index") val chapterIndex: Int,
    @ColumnInfo(name = "scroll_index") val scrollIndex: Int,
    @ColumnInfo(name = "updated_sec") val updatedSec: Int
)

@Dao
interface StringDictDao {
    @Query("SELECT * FROM string_dict")
    fun getAllSync(): List<StringDictEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIgnoreSync(entity: StringDictEntity): Long

    @Query("SELECT id FROM string_dict WHERE kind = :kind AND value = :value LIMIT 1")
    fun findIdSync(kind: Int, value: String): Int?

    @Query("DELETE FROM string_dict")
    fun deleteAllSync()
}

@Dao
interface SubmissionStatsDao {
    @Query("SELECT * FROM submission_stats ORDER BY updated_sec ASC")
    fun getAllOrderedSync(): List<SubmissionStatsEntity>

    @Query("SELECT * FROM submission_stats WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: Long): SubmissionStatsEntity?

    @Query("SELECT COUNT(*) FROM submission_stats")
    fun countAllSync(): Int

    @Query("SELECT COUNT(*) FROM submission_stats WHERE (flags & 1) != 0")
    fun countVisitedSync(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: SubmissionStatsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<SubmissionStatsEntity>)

    @Query("DELETE FROM submission_stats WHERE submission_id IN (:ids)")
    fun deleteByIdsSync(ids: List<Long>)

    @Query("DELETE FROM submission_stats WHERE submission_id IN (SELECT submission_id FROM submission_stats WHERE (flags & 1) = 0 ORDER BY fetched_sec ASC LIMIT :batch)")
    fun deleteOldestUnvisitedSync(batch: Int): Int

    @Query("DELETE FROM submission_stats WHERE submission_id IN (SELECT submission_id FROM submission_stats WHERE (flags & 1) != 0 ORDER BY updated_sec ASC LIMIT :batch)")
    fun deleteOldestVisitedSync(batch: Int): Int

    @Query("DELETE FROM submission_stats")
    fun deleteAllSync()
}

@Dao
interface UserVisitDao {
    @Query("SELECT * FROM user_visits ORDER BY visited_sec DESC")
    fun getAllOrderedSync(): List<UserVisitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: UserVisitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<UserVisitEntity>)

    @Query("DELETE FROM user_visits WHERE username_key = :usernameKey")
    fun deleteByKeySync(usernameKey: String)

    @Query("DELETE FROM user_visits")
    fun deleteAllSync()
}

@Dao
interface RecSeedDao {
    @Query("SELECT * FROM rec_seeds ORDER BY interacted_sec DESC")
    fun getAllOrderedSync(): List<RecSeedEntity>

    @Query("SELECT * FROM rec_seeds WHERE seed_id = :seedId LIMIT 1")
    fun getByIdSync(seedId: Long): RecSeedEntity?

    @Query("SELECT COUNT(*) FROM rec_seeds")
    fun countSync(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecSeedEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<RecSeedEntity>)

    @Query("DELETE FROM rec_seeds WHERE seed_id = :seedId")
    fun deleteByIdSync(seedId: Long)

    @Query("DELETE FROM rec_seeds WHERE seed_id IN (:ids)")
    fun deleteByIdsSync(ids: List<Long>)

    @Query("DELETE FROM rec_seeds WHERE seed_id IN (SELECT seed_id FROM rec_seeds ORDER BY interacted_sec ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM rec_seeds")
    fun deleteAllSync()
}

@Dao
interface RecImpressionDao {
    @Query("SELECT * FROM rec_impressions ORDER BY last_seen_sec ASC")
    fun getAllOrderedSync(): List<RecImpressionEntity>

    @Query("SELECT * FROM rec_impressions WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: Long): RecImpressionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecImpressionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<RecImpressionEntity>)

    @Query("UPDATE rec_impressions SET count_flags = (count_flags | 1) WHERE submission_id = :id AND (count_flags & 1) = 0")
    fun markClickedSync(id: Long): Int

    @Query("UPDATE rec_impressions SET count_flags = 2 WHERE (count_flags & 1) = 0 AND count_flags >= 4")
    fun resetFatigueCountsSync(): Int

    @Query("DELETE FROM rec_impressions WHERE submission_id IN (SELECT submission_id FROM rec_impressions ORDER BY last_seen_sec ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM rec_impressions")
    fun deleteAllSync()
}

@Dao
interface RecActivityDao {
    @Query("SELECT * FROM rec_activity_events ORDER BY ts_sec ASC, id ASC")
    fun getAllOrderedSync(): List<RecActivityEntity>

    @Query("SELECT * FROM rec_activity_events WHERE submission_id = :submissionId ORDER BY ts_sec DESC, id DESC LIMIT 1")
    fun getLatestForSubmissionSync(submissionId: Long): RecActivityEntity?

    @Query("SELECT * FROM rec_activity_events WHERE submission_id = :submissionId AND source_ord = :sourceOrd")
    fun getBySubmissionAndSourceSync(submissionId: Long, sourceOrd: Int): List<RecActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecActivityEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAllSync(entities: List<RecActivityEntity>)

    @Query("DELETE FROM rec_activity_events WHERE id = :id")
    fun deleteByIdSync(id: Long)

    @Query("DELETE FROM rec_activity_events WHERE id IN (SELECT id FROM rec_activity_events ORDER BY ts_sec ASC, id ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM rec_activity_events")
    fun deleteAllSync()
}

@Dao
interface RecPreferenceDao {
    @Query("SELECT * FROM rec_preferences WHERE pref_key = :key LIMIT 1")
    fun getSync(key: String): RecPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecPreferenceEntity)

    @Query("DELETE FROM rec_preferences WHERE pref_key = :key")
    fun deleteSync(key: String)
}

@Dao
interface HeroUrlDao {
    @Query("SELECT * FROM hero_urls ORDER BY updated_sec DESC LIMIT :limit")
    fun getRecentSync(limit: Int): List<HeroUrlEntity>

    @Query("SELECT * FROM hero_urls WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: Long): HeroUrlEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: HeroUrlEntity)

    @Query("DELETE FROM hero_urls WHERE submission_id IN (SELECT submission_id FROM hero_urls ORDER BY updated_sec ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("SELECT COUNT(*) FROM hero_urls")
    fun countSync(): Int

    @Query("DELETE FROM hero_urls")
    fun deleteAllSync()
}

@Dao
interface ComicSeriesDao {
    @Query("SELECT series_id FROM comic_series_members WHERE post_id = :postId LIMIT 1")
    fun findSeriesIdByPostIdSync(postId: Long): Long?

    @Query("SELECT * FROM comic_series_cache WHERE series_id = :seriesId LIMIT 1")
    fun getSeriesSync(seriesId: Long): ComicSeriesCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSeriesSync(entity: ComicSeriesCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertMembersSync(members: List<ComicSeriesMemberEntity>)

    @Query("DELETE FROM comic_series_members WHERE series_id = :seriesId")
    fun deleteMembersBySeriesSync(seriesId: Long)

    @Query("DELETE FROM comic_series_cache WHERE series_id = :seriesId")
    fun deleteSeriesSync(seriesId: Long)

    @Query("SELECT series_id FROM comic_series_cache ORDER BY updated_sec ASC LIMIT :batch")
    fun oldestSeriesIdsSync(batch: Int): List<Long>

    @Query("DELETE FROM comic_series_members WHERE series_id IN (:seriesIds)")
    fun deleteMembersBySeriesIdsSync(seriesIds: List<Long>)

    @Query("DELETE FROM comic_series_cache WHERE series_id IN (:seriesIds)")
    fun deleteSeriesByIdsSync(seriesIds: List<Long>): Int

    @Query("SELECT COUNT(*) FROM comic_series_cache")
    fun countSync(): Int

    @Query("DELETE FROM comic_series_members")
    fun deleteAllMembersSync()

    @Query("DELETE FROM comic_series_cache")
    fun deleteAllSeriesSync()
}

@Dao
interface DocReadingProgressDao {
    @Query("SELECT * FROM doc_reading_progress WHERE doc_key = :docKey LIMIT 1")
    fun getSync(docKey: Long): DocReadingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: DocReadingProgressEntity)

    @Query("SELECT COUNT(*) FROM doc_reading_progress")
    fun countSync(): Int

    @Query("DELETE FROM doc_reading_progress WHERE doc_key IN (SELECT doc_key FROM doc_reading_progress ORDER BY updated_sec ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM doc_reading_progress")
    fun deleteAllSync()
}

@Database(
    entities = [
        StringDictEntity::class,
        SubmissionStatsEntity::class,
        UserVisitEntity::class,
        RecSeedEntity::class,
        RecImpressionEntity::class,
        RecActivityEntity::class,
        RecPreferenceEntity::class,
        HeroUrlEntity::class,
        ComicSeriesCacheEntity::class,
        ComicSeriesMemberEntity::class,
        DocReadingProgressEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class FurFlixHistoryDatabase : RoomDatabase() {
    abstract fun stringDictDao(): StringDictDao
    abstract fun submissionStatsDao(): SubmissionStatsDao
    abstract fun userVisitDao(): UserVisitDao
    abstract fun recSeedDao(): RecSeedDao
    abstract fun recImpressionDao(): RecImpressionDao
    abstract fun recActivityDao(): RecActivityDao
    abstract fun recPreferenceDao(): RecPreferenceDao
    abstract fun heroUrlDao(): HeroUrlDao
    abstract fun comicSeriesDao(): ComicSeriesDao
    abstract fun docReadingProgressDao(): DocReadingProgressDao

    fun reclaimSpace() {
        runCatching {
            val db = openHelper.writableDatabase
            db.query("PRAGMA incremental_vacuum(256)").use { it.moveToFirst() }
            // PASSIVE checkpoint never stalls concurrent readers or risks WAL lock contention
            db.query("PRAGMA wal_checkpoint(PASSIVE)").use { it.moveToFirst() }
        }
    }

    companion object {
        const val DB_NAME = "furflix_history_v3.db"
        private val LEGACY_DB_NAMES = listOf("furflix_history_v1.db", "furflix_history_v2.db")

        @Volatile
        private var INSTANCE: FurFlixHistoryDatabase? = null

        private fun cleanupLegacyDatabases(context: Context) {
            for (legacyName in LEGACY_DB_NAMES) {
                runCatching {
                    val base = context.getDatabasePath(legacyName)
                    if (base.exists()) base.delete()
                    File("${base.path}-wal").takeIf { it.exists() }?.delete()
                    File("${base.path}-shm").takeIf { it.exists() }?.delete()
                    File("${base.path}-journal").takeIf { it.exists() }?.delete()
                }
            }
        }

        fun getInstance(context: Context): FurFlixHistoryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appCtx = context.applicationContext
                    cleanupLegacyDatabases(appCtx)
                    Room.databaseBuilder(
                        appCtx,
                        FurFlixHistoryDatabase::class.java,
                        DB_NAME
                    )
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                        .addCallback(object : Callback() {
                            override fun onCreate(db: SupportSQLiteDatabase) {
                                super.onCreate(db)
                                runCatching { db.execSQL("PRAGMA auto_vacuum = INCREMENTAL") }
                            }

                            override fun onOpen(db: SupportSQLiteDatabase) {
                                super.onOpen(db)
                                runCatching {
                                    db.execSQL("PRAGMA busy_timeout = 5000")
                                    db.execSQL("PRAGMA synchronous = NORMAL")
                                    db.execSQL("PRAGMA temp_store = MEMORY")
                                    db.execSQL("PRAGMA cache_size = -8000")
                                    db.execSQL("PRAGMA journal_size_limit = 2097152")
                                    db.execSQL("PRAGMA mmap_size = 33554432")
                                }
                            }
                        })
                        .build()
                        .also { INSTANCE = it }
                }
            }

        /** Total disk bytes of main DB file + WAL + SHM. */
        fun diskSizeBytes(context: Context): Long {
            val base = context.applicationContext.getDatabasePath(DB_NAME)
            val wal = File("${base.path}-wal")
            val shm = File("${base.path}-shm")
            var total = 0L
            if (base.exists()) total += base.length()
            if (wal.exists()) total += wal.length()
            if (shm.exists()) total += shm.length()
            return total
        }
    }
}
