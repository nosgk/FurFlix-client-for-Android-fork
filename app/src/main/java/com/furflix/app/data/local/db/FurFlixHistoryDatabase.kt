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

/**
 * String interning dictionary shared across browsing history, card stats, and recommendation tables.
 * Stores each distinct tag / artist / species / theme / category / fileType once as an Int ID.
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
 * Unlimited browsing history and card stats table.
 * Hot fields live in indexed columns; sparse/text fields live in a compressed binary payload.
 */
@Entity(
    tableName = "submission_stats",
    indices = [
        Index(value = ["visited", "updated_at"]),
        Index(value = ["visited", "fetched_at"])
    ]
)
data class SubmissionStatsEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: String,
    val visited: Int,
    val favorited: Int,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Unlimited user profile visit history table (also powers Watchlist "Recently Viewed" sort).
 */
@Entity(
    tableName = "user_visits",
    indices = [Index(value = ["visited_at"])]
)
data class UserVisitEntity(
    @PrimaryKey @ColumnInfo(name = "username_key") val usernameKey: String,
    val username: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "avatar_url", typeAffinity = ColumnInfo.BLOB) val avatarUrlBlob: ByteArray,
    @ColumnInfo(name = "visited_at") val visitedAt: Long
)

/**
 * Unlimited recommendation interaction seeds (favorites, downloads, dwells, bounces, watches).
 */
@Entity(
    tableName = "rec_seeds",
    indices = [
        Index(value = ["interacted_at_ms"]),
        Index(value = ["submission_id"])
    ]
)
data class RecSeedEntity(
    @PrimaryKey @ColumnInfo(name = "seed_key") val seedKey: String,
    @ColumnInfo(name = "submission_id") val submissionId: String?,
    @ColumnInfo(name = "source_ord") val sourceOrd: Int,
    @ColumnInfo(name = "interacted_at_ms") val interactedAtMs: Long,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Unlimited viewport impression records for recommendation fatigue decay.
 */
@Entity(
    tableName = "rec_impressions",
    indices = [Index(value = ["last_seen_at_ms"])]
)
data class RecImpressionEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: String,
    val count: Int,
    @ColumnInfo(name = "last_seen_at_ms") val lastSeenAtMs: Long,
    val clicked: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Unlimited timestamped activity session events powering profile analytics & briefs.
 */
@Entity(
    tableName = "rec_activity_events",
    indices = [
        Index(value = ["ts_ms"]),
        Index(value = ["submission_id", "ts_ms"])
    ]
)
data class RecActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "ts_ms") val tsMs: Long,
    @ColumnInfo(name = "dwell_ms") val dwellMs: Long,
    @ColumnInfo(name = "source_ord") val sourceOrd: Int,
    @ColumnInfo(name = "submission_id") val submissionId: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Compressed key-value store for recommendation preferences, custom/suppressed tags, and migration flags.
 */
@Entity(tableName = "rec_preferences")
data class RecPreferenceEntity(
    @PrimaryKey @ColumnInfo(name = "pref_key") val prefKey: String,
    @ColumnInfo(name = "value_blob", typeAffinity = ColumnInfo.BLOB) val valueBlob: ByteArray
)

/**
 * Persistent mapping from submissionId -> prefix-compressed fullImageUrl so gallery cards
 * continue reusing cached high-res images across app restarts.
 */
@Entity(
    tableName = "hero_urls",
    indices = [Index(value = ["updated_at"])]
)
data class HeroUrlEntity(
    @PrimaryKey @ColumnInfo(name = "submission_id") val submissionId: String,
    @ColumnInfo(name = "url_blob", typeAffinity = ColumnInfo.BLOB) val urlBlob: ByteArray,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * Compressed resolved comic/story series cache entry.
 */
@Entity(
    tableName = "comic_series_cache",
    indices = [Index(value = ["updated_at"])]
)
data class ComicSeriesCacheEntity(
    @PrimaryKey @ColumnInfo(name = "series_key") val seriesKey: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    @ColumnInfo(name = "is_story") val isStory: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray
)

/**
 * Reverse lookup mapping any member submission ID -> its cached comic/story series key.
 */
@Entity(
    tableName = "comic_series_members",
    indices = [Index(value = ["series_key"])]
)
data class ComicSeriesMemberEntity(
    @PrimaryKey @ColumnInfo(name = "post_id") val postId: String,
    @ColumnInfo(name = "series_key") val seriesKey: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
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
    @Query("SELECT * FROM submission_stats ORDER BY updated_at ASC")
    fun getAllOrderedSync(): List<SubmissionStatsEntity>

    @Query("SELECT * FROM submission_stats WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: String): SubmissionStatsEntity?

    @Query("SELECT COUNT(*) FROM submission_stats")
    fun countAllSync(): Int

    @Query("SELECT COUNT(*) FROM submission_stats WHERE visited = 1")
    fun countVisitedSync(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: SubmissionStatsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<SubmissionStatsEntity>)

    @Query("DELETE FROM submission_stats WHERE submission_id IN (:ids)")
    fun deleteByIdsSync(ids: List<String>)

    @Query("DELETE FROM submission_stats WHERE submission_id IN (SELECT submission_id FROM submission_stats WHERE visited = 0 ORDER BY fetched_at ASC LIMIT :batch)")
    fun deleteOldestUnvisitedSync(batch: Int): Int

    @Query("DELETE FROM submission_stats WHERE submission_id IN (SELECT submission_id FROM submission_stats WHERE visited = 1 ORDER BY updated_at ASC LIMIT :batch)")
    fun deleteOldestVisitedSync(batch: Int): Int

    @Query("DELETE FROM submission_stats")
    fun deleteAllSync()
}

@Dao
interface UserVisitDao {
    @Query("SELECT * FROM user_visits ORDER BY visited_at DESC")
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
    @Query("SELECT * FROM rec_seeds ORDER BY interacted_at_ms DESC")
    fun getAllOrderedSync(): List<RecSeedEntity>

    @Query("SELECT * FROM rec_seeds WHERE seed_key = :seedKey LIMIT 1")
    fun getByKeySync(seedKey: String): RecSeedEntity?

    @Query("SELECT COUNT(*) FROM rec_seeds")
    fun countSync(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecSeedEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<RecSeedEntity>)

    @Query("DELETE FROM rec_seeds WHERE seed_key = :seedKey")
    fun deleteByKeySync(seedKey: String)

    @Query("DELETE FROM rec_seeds WHERE submission_id IN (:ids)")
    fun deleteBySubmissionIdsSync(ids: List<String>)

    @Query("DELETE FROM rec_seeds WHERE seed_key IN (SELECT seed_key FROM rec_seeds ORDER BY interacted_at_ms ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM rec_seeds")
    fun deleteAllSync()
}

@Dao
interface RecImpressionDao {
    @Query("SELECT * FROM rec_impressions ORDER BY last_seen_at_ms ASC")
    fun getAllOrderedSync(): List<RecImpressionEntity>

    @Query("SELECT * FROM rec_impressions WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: String): RecImpressionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecImpressionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAllSync(entities: List<RecImpressionEntity>)

    @Query("UPDATE rec_impressions SET clicked = 1 WHERE submission_id = :id AND clicked = 0")
    fun markClickedSync(id: String): Int

    @Query("UPDATE rec_impressions SET count = 1 WHERE clicked = 0 AND count >= 2")
    fun resetFatigueCountsSync(): Int

    @Query("DELETE FROM rec_impressions WHERE submission_id IN (SELECT submission_id FROM rec_impressions ORDER BY last_seen_at_ms ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("DELETE FROM rec_impressions")
    fun deleteAllSync()
}

@Dao
interface RecActivityDao {
    @Query("SELECT * FROM rec_activity_events ORDER BY ts_ms ASC, id ASC")
    fun getAllOrderedSync(): List<RecActivityEntity>

    @Query("SELECT * FROM rec_activity_events WHERE submission_id = :submissionId ORDER BY ts_ms DESC, id DESC LIMIT 1")
    fun getLatestForSubmissionSync(submissionId: String): RecActivityEntity?

    @Query("SELECT * FROM rec_activity_events WHERE submission_id = :submissionId AND source_ord = :sourceOrd")
    fun getBySubmissionAndSourceSync(submissionId: String, sourceOrd: Int): List<RecActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: RecActivityEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAllSync(entities: List<RecActivityEntity>)

    @Query("DELETE FROM rec_activity_events WHERE id = :id")
    fun deleteByIdSync(id: Long)

    @Query("DELETE FROM rec_activity_events WHERE id IN (SELECT id FROM rec_activity_events ORDER BY ts_ms ASC, id ASC LIMIT :batch)")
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
    @Query("SELECT * FROM hero_urls ORDER BY updated_at DESC LIMIT :limit")
    fun getRecentSync(limit: Int): List<HeroUrlEntity>

    @Query("SELECT * FROM hero_urls WHERE submission_id = :id LIMIT 1")
    fun getByIdSync(id: String): HeroUrlEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSync(entity: HeroUrlEntity)

    @Query("DELETE FROM hero_urls WHERE submission_id IN (SELECT submission_id FROM hero_urls ORDER BY updated_at ASC LIMIT :batch)")
    fun deleteOldestSync(batch: Int): Int

    @Query("SELECT COUNT(*) FROM hero_urls")
    fun countSync(): Int

    @Query("DELETE FROM hero_urls")
    fun deleteAllSync()
}

@Dao
interface ComicSeriesDao {
    @Query("SELECT series_key FROM comic_series_members WHERE post_id = :postId LIMIT 1")
    fun findSeriesKeyByPostIdSync(postId: String): String?

    @Query("SELECT * FROM comic_series_cache WHERE series_key = :seriesKey LIMIT 1")
    fun getSeriesSync(seriesKey: String): ComicSeriesCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSeriesSync(entity: ComicSeriesCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertMembersSync(members: List<ComicSeriesMemberEntity>)

    @Query("DELETE FROM comic_series_members WHERE series_key = :seriesKey")
    fun deleteMembersBySeriesSync(seriesKey: String)

    @Query("DELETE FROM comic_series_cache WHERE series_key = :seriesKey")
    fun deleteSeriesSync(seriesKey: String)

    @Query("SELECT series_key FROM comic_series_cache ORDER BY updated_at ASC LIMIT :batch")
    fun oldestSeriesKeysSync(batch: Int): List<String>

    @Query("DELETE FROM comic_series_members WHERE series_key IN (:seriesKeys)")
    fun deleteMembersBySeriesKeysSync(seriesKeys: List<String>)

    @Query("DELETE FROM comic_series_cache WHERE series_key IN (:seriesKeys)")
    fun deleteSeriesByKeysSync(seriesKeys: List<String>): Int

    @Query("SELECT COUNT(*) FROM comic_series_cache")
    fun countSync(): Int

    @Query("DELETE FROM comic_series_members")
    fun deleteAllMembersSync()

    @Query("DELETE FROM comic_series_cache")
    fun deleteAllSeriesSync()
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
        ComicSeriesMemberEntity::class
    ],
    version = 2,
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

    fun reclaimSpace() {
        runCatching {
            val db = openHelper.writableDatabase
            db.query("PRAGMA incremental_vacuum(256)").use { it.moveToFirst() }
            // PASSIVE checkpoint never stalls concurrent readers or risks WAL lock contention
            db.query("PRAGMA wal_checkpoint(PASSIVE)").use { it.moveToFirst() }
        }
    }

    companion object {
        const val DB_NAME = "furflix_history_v1.db"

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `comic_series_cache` (
                        `series_key` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `page_count` INTEGER NOT NULL,
                        `is_story` INTEGER NOT NULL,
                        `payload` BLOB NOT NULL,
                        PRIMARY KEY(`series_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_comic_series_cache_updated_at` ON `comic_series_cache` (`updated_at`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `comic_series_members` (
                        `post_id` TEXT NOT NULL,
                        `series_key` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`post_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_comic_series_members_series_key` ON `comic_series_members` (`series_key`)"
                )
            }
        }

        @Volatile
        private var INSTANCE: FurFlixHistoryDatabase? = null

        fun getInstance(context: Context): FurFlixHistoryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FurFlixHistoryDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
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
                                db.execSQL("PRAGMA cache_size = -6000")
                                db.execSQL("PRAGMA journal_size_limit = 2097152")
                                db.execSQL("PRAGMA mmap_size = 16777216")
                            }
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }

        /** Total disk bytes of main DB file + WAL + SHM. */
        fun diskSizeBytes(context: Context): Long {
            val base = context.applicationContext.getDatabasePath(DB_NAME)
            val wal = java.io.File("${base.path}-wal")
            val shm = java.io.File("${base.path}-shm")
            var total = 0L
            if (base.exists()) total += base.length()
            if (wal.exists()) total += wal.length()
            if (shm.exists()) total += shm.length()
            return total
        }
    }
}
