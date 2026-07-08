package moe.ryoha.audixa.data

import android.content.Context
import androidx.room.Embedded
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

data class WorkSearchRow(
    @Embedded val work: WorkEntity,
    val searchText: String?,
    val playCount: Long,
    val lastPlayedAt: Long?,
    val favorite: Boolean,
    val inProgress: Boolean
)

data class TrackLibraryRow(
    @Embedded val track: TrackEntity,
    val workTitle: String,
    val workSourceKind: String,
    val searchText: String?,
    val createdAt: String,
    val updatedAt: String,
    val playCount: Long,
    val lastPlayedAt: Long?,
    val favorite: Boolean,
    val inProgress: Boolean
)

data class CreatorLibraryRow(
    val id: String,
    val name: String,
    val coverWorkId: String?,
    val searchText: String?,
    val workCount: Int,
    val trackCount: Int,
    val createdAt: String,
    val updatedAt: String,
    val playCount: Long,
    val lastPlayedAt: Long?,
    val favorite: Boolean,
    val inProgress: Boolean,
    val hasStoreWork: Boolean
)

data class BookmarkRow(
    @Embedded val bookmark: BookmarkEntity,
    val trackTitle: String,
    val workTitle: String
)

@Dao
interface CatalogDao {
    @Query("SELECT * FROM sync_state WHERE id = 'default'")
    suspend fun getSyncState(): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE id = 'default'")
    fun observeSyncState(): Flow<SyncStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state")
    suspend fun clearSyncState()

    @Query("DELETE FROM works")
    suspend fun clearWorks()

    @Query("DELETE FROM creators")
    suspend fun clearCreators()

    @Query("SELECT * FROM works ORDER BY updatedAt DESC, title COLLATE NOCASE")
    suspend fun getWorks(): List<WorkEntity>

    @Query("SELECT * FROM works WHERE id = :workId")
    suspend fun getWork(workId: String): WorkEntity?

    @Query(
        """
        SELECT
            works.*,
            work_search_index.searchText AS searchText,
            COALESCE(SUM(playback_states.playCount), 0) AS playCount,
            MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
            COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
            COALESCE(MAX(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END
            ), 0) AS inProgress
        FROM works
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.workId = works.id
        GROUP BY works.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE
        """
    )
    suspend fun getWorkSearchRows(): List<WorkSearchRow>

    @Query(
        """
        SELECT
            works.*,
            work_search_index.searchText AS searchText,
            COALESCE(SUM(playback_states.playCount), 0) AS playCount,
            MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
            COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
            COALESCE(MAX(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END
            ), 0) AS inProgress
        FROM works
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.workId = works.id
        GROUP BY works.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE
        """
    )
    fun observeWorkSearchRows(): Flow<List<WorkSearchRow>>

    @Query(
        """
        SELECT
            tracks.*,
            works.title AS workTitle,
            works.sourceKind AS workSourceKind,
            work_search_index.searchText AS searchText,
            works.importedAt AS createdAt,
            works.updatedAt AS updatedAt,
            COALESCE(playback_states.playCount, 0) AS playCount,
            playback_states.lastPlayedAt AS lastPlayedAt,
            COALESCE(playback_states.favorite, 0) AS favorite,
            COALESCE(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END,
                0
            ) AS inProgress
        FROM tracks
        INNER JOIN works ON works.id = tracks.workId
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.trackId = tracks.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE, tracks.trackIndex
        """
    )
    suspend fun getTrackLibraryRows(): List<TrackLibraryRow>

    @Query(
        """
        SELECT
            tracks.*,
            works.title AS workTitle,
            works.sourceKind AS workSourceKind,
            work_search_index.searchText AS searchText,
            works.importedAt AS createdAt,
            works.updatedAt AS updatedAt,
            COALESCE(playback_states.playCount, 0) AS playCount,
            playback_states.lastPlayedAt AS lastPlayedAt,
            COALESCE(playback_states.favorite, 0) AS favorite,
            COALESCE(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END,
                0
            ) AS inProgress
        FROM tracks
        INNER JOIN works ON works.id = tracks.workId
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.trackId = tracks.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE, tracks.trackIndex
        """
    )
    fun observeTrackLibraryRows(): Flow<List<TrackLibraryRow>>

    @Query(
        """
        SELECT
            creators.id AS id,
            creators.name AS name,
            MIN(works.id) AS coverWorkId,
            creator_search.searchText AS searchText,
            COUNT(DISTINCT works.id) AS workCount,
            COALESCE(SUM(works.trackCount), 0) AS trackCount,
            MIN(works.importedAt) AS createdAt,
            MAX(works.updatedAt) AS updatedAt,
            COALESCE(creator_playback.playCount, 0) AS playCount,
            creator_playback.lastPlayedAt AS lastPlayedAt,
            COALESCE(creator_playback.favorite, 0) AS favorite,
            COALESCE(creator_playback.inProgress, 0) AS inProgress,
            COALESCE(MAX(CASE WHEN works.sourceKind IN ('dlsite', 'dmm') THEN 1 ELSE 0 END), 0) AS hasStoreWork
        FROM creators
        INNER JOIN work_creators ON work_creators.creatorId = creators.id
        INNER JOIN works ON works.id = work_creators.workId
        LEFT JOIN (
            SELECT
                work_creators.creatorId AS creatorId,
                GROUP_CONCAT(work_search_index.searchText, ' ') AS searchText
            FROM work_creators
            LEFT JOIN work_search_index ON work_search_index.workId = work_creators.workId
            GROUP BY work_creators.creatorId
        ) AS creator_search ON creator_search.creatorId = creators.id
        LEFT JOIN (
            SELECT
                work_creators.creatorId AS creatorId,
                COALESCE(SUM(playback_states.playCount), 0) AS playCount,
                MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
                COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
                COALESCE(MAX(
                    CASE
                        WHEN playback_states.positionMs > 0
                         AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                        THEN 1 ELSE 0
                    END
                ), 0) AS inProgress
            FROM work_creators
            LEFT JOIN playback_states ON playback_states.workId = work_creators.workId
            GROUP BY work_creators.creatorId
        ) AS creator_playback ON creator_playback.creatorId = creators.id
        GROUP BY creators.id
        ORDER BY creators.name COLLATE NOCASE
        """
    )
    suspend fun getCreatorLibraryRows(): List<CreatorLibraryRow>

    @Query(
        """
        SELECT
            creators.id AS id,
            creators.name AS name,
            MIN(works.id) AS coverWorkId,
            creator_search.searchText AS searchText,
            COUNT(DISTINCT works.id) AS workCount,
            COALESCE(SUM(works.trackCount), 0) AS trackCount,
            MIN(works.importedAt) AS createdAt,
            MAX(works.updatedAt) AS updatedAt,
            COALESCE(creator_playback.playCount, 0) AS playCount,
            creator_playback.lastPlayedAt AS lastPlayedAt,
            COALESCE(creator_playback.favorite, 0) AS favorite,
            COALESCE(creator_playback.inProgress, 0) AS inProgress,
            COALESCE(MAX(CASE WHEN works.sourceKind IN ('dlsite', 'dmm') THEN 1 ELSE 0 END), 0) AS hasStoreWork
        FROM creators
        INNER JOIN work_creators ON work_creators.creatorId = creators.id
        INNER JOIN works ON works.id = work_creators.workId
        LEFT JOIN (
            SELECT
                work_creators.creatorId AS creatorId,
                GROUP_CONCAT(work_search_index.searchText, ' ') AS searchText
            FROM work_creators
            LEFT JOIN work_search_index ON work_search_index.workId = work_creators.workId
            GROUP BY work_creators.creatorId
        ) AS creator_search ON creator_search.creatorId = creators.id
        LEFT JOIN (
            SELECT
                work_creators.creatorId AS creatorId,
                COALESCE(SUM(playback_states.playCount), 0) AS playCount,
                MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
                COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
                COALESCE(MAX(
                    CASE
                        WHEN playback_states.positionMs > 0
                         AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                        THEN 1 ELSE 0
                    END
                ), 0) AS inProgress
            FROM work_creators
            LEFT JOIN playback_states ON playback_states.workId = work_creators.workId
            GROUP BY work_creators.creatorId
        ) AS creator_playback ON creator_playback.creatorId = creators.id
        GROUP BY creators.id
        ORDER BY creators.name COLLATE NOCASE
        """
    )
    fun observeCreatorLibraryRows(): Flow<List<CreatorLibraryRow>>

    @Query(
        """
        SELECT
            works.*,
            work_search_index.searchText AS searchText,
            COALESCE(SUM(playback_states.playCount), 0) AS playCount,
            MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
            COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
            COALESCE(MAX(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END
            ), 0) AS inProgress
        FROM works
        INNER JOIN work_creators ON work_creators.workId = works.id
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.workId = works.id
        WHERE work_creators.creatorId = :creatorId
        GROUP BY works.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE
        """
    )
    suspend fun getCreatorWorkRows(creatorId: String): List<WorkSearchRow>

    @Query(
        """
        SELECT
            works.*,
            work_search_index.searchText AS searchText,
            COALESCE(SUM(playback_states.playCount), 0) AS playCount,
            MAX(playback_states.lastPlayedAt) AS lastPlayedAt,
            COALESCE(MAX(CASE WHEN playback_states.favorite THEN 1 ELSE 0 END), 0) AS favorite,
            COALESCE(MAX(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END
            ), 0) AS inProgress
        FROM works
        INNER JOIN work_creators ON work_creators.workId = works.id
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.workId = works.id
        WHERE work_creators.creatorId = :creatorId
        GROUP BY works.id
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE
        """
    )
    fun observeCreatorWorkRows(creatorId: String): Flow<List<WorkSearchRow>>

    @Query(
        """
        SELECT
            tracks.*,
            works.title AS workTitle,
            works.sourceKind AS workSourceKind,
            work_search_index.searchText AS searchText,
            works.importedAt AS createdAt,
            works.updatedAt AS updatedAt,
            COALESCE(playback_states.playCount, 0) AS playCount,
            playback_states.lastPlayedAt AS lastPlayedAt,
            COALESCE(playback_states.favorite, 0) AS favorite,
            COALESCE(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END,
                0
            ) AS inProgress
        FROM tracks
        INNER JOIN works ON works.id = tracks.workId
        INNER JOIN work_creators ON work_creators.workId = works.id
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.trackId = tracks.id
        WHERE work_creators.creatorId = :creatorId
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE, tracks.trackIndex
        """
    )
    suspend fun getCreatorTrackRows(creatorId: String): List<TrackLibraryRow>

    @Query(
        """
        SELECT
            tracks.*,
            works.title AS workTitle,
            works.sourceKind AS workSourceKind,
            work_search_index.searchText AS searchText,
            works.importedAt AS createdAt,
            works.updatedAt AS updatedAt,
            COALESCE(playback_states.playCount, 0) AS playCount,
            playback_states.lastPlayedAt AS lastPlayedAt,
            COALESCE(playback_states.favorite, 0) AS favorite,
            COALESCE(
                CASE
                    WHEN playback_states.positionMs > 0
                     AND (playback_states.durationMs <= 0 OR playback_states.positionMs < playback_states.durationMs - 30000)
                    THEN 1 ELSE 0
                END,
                0
            ) AS inProgress
        FROM tracks
        INNER JOIN works ON works.id = tracks.workId
        INNER JOIN work_creators ON work_creators.workId = works.id
        LEFT JOIN work_search_index ON work_search_index.workId = works.id
        LEFT JOIN playback_states ON playback_states.trackId = tracks.id
        WHERE work_creators.creatorId = :creatorId
        ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE, tracks.trackIndex
        """
    )
    fun observeCreatorTrackRows(creatorId: String): Flow<List<TrackLibraryRow>>

    @Query(
        """
        SELECT creators.*
        FROM creators
        INNER JOIN work_creators ON work_creators.creatorId = creators.id
        WHERE work_creators.workId = :workId
        ORDER BY creators.name COLLATE NOCASE
        """
    )
    suspend fun getWorkCreators(workId: String): List<CreatorEntity>

    @Query(
        """
        SELECT creators.*
        FROM creators
        INNER JOIN work_creators ON work_creators.creatorId = creators.id
        WHERE work_creators.workId = :workId
        ORDER BY creators.name COLLATE NOCASE
        """
    )
    fun observeWorkCreators(workId: String): Flow<List<CreatorEntity>>

    @Query("SELECT * FROM tracks WHERE workId = :workId ORDER BY trackIndex")
    suspend fun getTracks(workId: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE workId = :workId ORDER BY trackIndex")
    fun observeTracks(workId: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM assets WHERE workId = :workId ORDER BY id")
    suspend fun getAssets(workId: String): List<AssetEntity>

    @Query("SELECT * FROM assets WHERE workId = :workId ORDER BY id")
    fun observeAssets(workId: String): Flow<List<AssetEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getTrack(trackId: String): TrackEntity?

    @Query("SELECT * FROM playback_states WHERE trackId = :trackId")
    suspend fun getPlaybackState(trackId: String): PlaybackStateEntity?

    @Query("SELECT * FROM playback_states WHERE workId = :workId")
    suspend fun getPlaybackStates(workId: String): List<PlaybackStateEntity>

    @Query("SELECT * FROM playback_states WHERE workId = :workId")
    fun observePlaybackStates(workId: String): Flow<List<PlaybackStateEntity>>

    @Query("SELECT * FROM track_playback_resume WHERE trackId = :trackId")
    suspend fun getPlaybackResume(trackId: String): TrackPlaybackResumeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaybackResume(resume: TrackPlaybackResumeEntity)

    @Query("SELECT * FROM track_user_marks WHERE trackId = :trackId")
    suspend fun getTrackUserMark(trackId: String): TrackUserMarkEntity?

    @Query("SELECT * FROM track_user_marks WHERE trackId = :trackId")
    fun observeTrackUserMark(trackId: String): Flow<TrackUserMarkEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackUserMark(mark: TrackUserMarkEntity)

    @Query("SELECT * FROM track_playback_stats WHERE trackId = :trackId")
    suspend fun getPlaybackStats(trackId: String): TrackPlaybackStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaybackStats(stats: TrackPlaybackStatsEntity)

    @Insert
    suspend fun insertPlaybackHistory(history: PlaybackHistoryEntity)

    @Insert
    suspend fun insertBookmark(bookmark: BookmarkEntity)

    @Query(
        """
        SELECT bookmarks.*, tracks.title AS trackTitle, works.title AS workTitle
        FROM bookmarks
        INNER JOIN tracks ON tracks.id = bookmarks.trackId
        INNER JOIN works ON works.id = bookmarks.workId
        ORDER BY bookmarks.createdAt DESC
        """
    )
    suspend fun getBookmarks(): List<BookmarkRow>

    @Query(
        """
        SELECT bookmarks.*, tracks.title AS trackTitle, works.title AS workTitle
        FROM bookmarks
        INNER JOIN tracks ON tracks.id = bookmarks.trackId
        INNER JOIN works ON works.id = bookmarks.workId
        ORDER BY bookmarks.createdAt DESC
        """
    )
    fun observeBookmarks(): Flow<List<BookmarkRow>>

    @Query(
        """
        SELECT bookmarks.*, tracks.title AS trackTitle, works.title AS workTitle
        FROM bookmarks
        INNER JOIN tracks ON tracks.id = bookmarks.trackId
        INNER JOIN works ON works.id = bookmarks.workId
        WHERE bookmarks.workId = :workId
        ORDER BY bookmarks.createdAt DESC
        """
    )
    suspend fun getBookmarks(workId: String): List<BookmarkRow>

    @Query(
        """
        SELECT bookmarks.*, tracks.title AS trackTitle, works.title AS workTitle
        FROM bookmarks
        INNER JOIN tracks ON tracks.id = bookmarks.trackId
        INNER JOIN works ON works.id = bookmarks.workId
        WHERE bookmarks.workId = :workId
        ORDER BY bookmarks.createdAt DESC
        """
    )
    fun observeBookmarks(workId: String): Flow<List<BookmarkRow>>

    @Query("SELECT * FROM smart_collections ORDER BY createdAt, name COLLATE NOCASE")
    suspend fun getSmartCollections(): List<SmartCollectionEntity>

    @Query("SELECT * FROM smart_collections ORDER BY createdAt, name COLLATE NOCASE")
    fun observeSmartCollections(): Flow<List<SmartCollectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSmartCollections(items: List<SmartCollectionEntity>)

    @Query("SELECT * FROM assets WHERE id = :assetId")
    suspend fun getAsset(assetId: String): AssetEntity?

    @Query("SELECT * FROM assets ORDER BY CASE WHEN kind = 'cover_image' THEN 0 ELSE 1 END, workId, id")
    suspend fun getAllAssets(): List<AssetEntity>

    @Query("SELECT * FROM assets WHERE localPath IS NOT NULL ORDER BY lastAccessedAt ASC")
    suspend fun getCachedAssetsOldestFirst(): List<AssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorks(items: List<WorkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(items: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCreators(items: List<CreatorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkCreators(items: List<WorkCreatorCrossRef>)

    @Query("DELETE FROM work_creators WHERE workId = :workId")
    suspend fun deleteWorkCreators(workId: String)

    @Query("DELETE FROM works WHERE id = :id")
    suspend fun deleteWork(id: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteTrack(id: String)

    @Query("DELETE FROM creators WHERE id = :id")
    suspend fun deleteCreator(id: String)

    @Query("DELETE FROM work_creators WHERE workId = :workId AND creatorId = :creatorId")
    suspend fun deleteWorkCreator(workId: String, creatorId: String)

    @Query("DELETE FROM assets WHERE id = :id")
    suspend fun deleteAsset(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssets(items: List<AssetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchIndex(items: List<WorkSearchIndexEntity>)

    @Query("UPDATE assets SET localPath = :localPath, cachedAt = :cachedAt, lastAccessedAt = :lastAccessedAt WHERE id = :assetId")
    suspend fun markAssetCached(assetId: String, localPath: String, cachedAt: Long, lastAccessedAt: Long)

    @Query("UPDATE assets SET localPath = NULL, cachedAt = NULL, lastAccessedAt = NULL WHERE id = :assetId")
    suspend fun clearAssetCache(assetId: String)
}

@Database(
    entities = [
        SyncStateEntity::class,
        WorkEntity::class,
        TrackEntity::class,
        CreatorEntity::class,
        WorkCreatorCrossRef::class,
        AssetEntity::class,
        WorkSearchIndexEntity::class,
        TrackPlaybackResumeEntity::class,
        TrackUserMarkEntity::class,
        TrackPlaybackStatsEntity::class,
        PlaybackHistoryEntity::class,
        BookmarkEntity::class,
        SmartCollectionEntity::class
    ],
    views = [PlaybackStateEntity::class],
    version = 8,
    exportSchema = false
)
abstract class AudixaDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao

    companion object {
        @Volatile
        private var instance: AudixaDatabase? = null

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_playback_resume` (
                        `trackId` TEXT NOT NULL,
                        `workId` TEXT NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`),
                        FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`workId`) REFERENCES `works`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_playback_resume_workId` ON `track_playback_resume` (`workId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_user_marks` (
                        `trackId` TEXT NOT NULL,
                        `workId` TEXT NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`),
                        FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`workId`) REFERENCES `works`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_user_marks_workId` ON `track_user_marks` (`workId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_playback_stats` (
                        `trackId` TEXT NOT NULL,
                        `workId` TEXT NOT NULL,
                        `playCount` INTEGER NOT NULL,
                        `lastPlayedAt` INTEGER,
                        `completedAt` INTEGER,
                        `skippedCount` INTEGER NOT NULL,
                        `lastSkippedAt` INTEGER,
                        PRIMARY KEY(`trackId`),
                        FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`workId`) REFERENCES `works`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_playback_stats_workId` ON `track_playback_stats` (`workId`)")
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `track_playback_resume` (`trackId`, `workId`, `positionMs`, `durationMs`, `updatedAt`)
                    SELECT `trackId`, `workId`, `positionMs`, `durationMs`, COALESCE(`lastPlayedAt`, 0)
                    FROM `playback_states`
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `track_user_marks` (`trackId`, `workId`, `favorite`, `updatedAt`)
                    SELECT `trackId`, `workId`, `favorite`, COALESCE(`lastPlayedAt`, 0)
                    FROM `playback_states`
                    WHERE `favorite` != 0
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `track_playback_stats` (
                        `trackId`, `workId`, `playCount`, `lastPlayedAt`, `completedAt`, `skippedCount`, `lastSkippedAt`
                    )
                    SELECT `trackId`, `workId`, `playCount`, `lastPlayedAt`, `completedAt`, `skippedCount`, `lastSkippedAt`
                    FROM `playback_states`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE IF EXISTS `playback_states`")
                db.execSQL("CREATE VIEW `playback_states` AS $PLAYBACK_STATES_VIEW_SQL")
            }
        }

        fun get(context: Context): AudixaDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AudixaDatabase::class.java,
                    "audixa.db"
                ).addMigrations(MIGRATION_6_7)
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
    }
}

suspend fun AudixaDatabase.applySyncChanges(response: SyncChangesResponse, startedAt: Long) {
    withTransaction {
        val now = System.currentTimeMillis()
        val tagsByWork = response.entities.workTags
            .groupBy { it.workId }
            .mapValues { entry ->
                entry.value.mapNotNull { workTag -> response.entities.tags.firstOrNull { it.id == workTag.tagId }?.name }
                    .distinct()
                    .joinToString(", ")
            }
        val trackCountByWork = response.entities.tracks.groupingBy { it.workId }.eachCount()
        val coverAssetByWork = response.entities.assets
            .filter { it.kind == "cover_image" }
            .associate { it.workId to it.id }

        catalogDao().upsertWorks(response.entities.works.map { work ->
            WorkEntity(
                id = work.id,
                title = work.title,
                originalTitle = work.originalTitle,
                kind = work.kind,
                sourceKind = work.sourceKind,
                releaseYear = work.releaseYear,
                tags = tagsByWork[work.id].orEmpty(),
                importedAt = work.importedAt,
                updatedAt = work.updatedAt,
                trackCount = trackCountByWork[work.id] ?: 0,
                coverAssetId = coverAssetByWork[work.id]
            )
        })
        catalogDao().upsertCreators(response.entities.creators.map { CreatorEntity(it.id, it.name) }.distinctBy { it.id })
        catalogDao().upsertWorkCreators(response.entities.workCreators.map { WorkCreatorCrossRef(it.workId, it.creatorId, it.displayOrder) })
        catalogDao().upsertTracks(response.entities.tracks.map {
            TrackEntity(
                id = it.id,
                workId = it.workId,
                discNumber = it.discNumber,
                trackIndex = it.trackNumber,
                title = it.title,
                durationMs = it.durationMs,
                audioAssetId = it.audioAssetId
            )
        })
        val assetWorkIds = response.entities.assets.map { it.workId }.distinct()
        val existingAssets = assetWorkIds.flatMap { catalogDao().getAssets(it) }.associateBy { it.id }
        catalogDao().upsertAssets(response.entities.assets.map {
            val existing = existingAssets[it.id]
            AssetEntity(
                id = it.id,
                workId = it.workId,
                trackId = it.trackId,
                kind = it.kind,
                driveFileId = it.driveFileId,
                fileName = it.fileName,
                byteLength = it.byteLength ?: 0,
                localPath = existing?.localPath,
                cachedAt = existing?.cachedAt,
                lastAccessedAt = existing?.lastAccessedAt
            )
        })
        catalogDao().upsertSearchIndex(response.entities.works.map { work ->
            WorkSearchIndexEntity(
                workId = work.id,
                searchText = SearchNormalizer.expand(
                    listOf(
                        work.title,
                        work.originalTitle.orEmpty(),
                        work.kind,
                        tagsByWork[work.id].orEmpty(),
                        response.entities.workCreators
                            .filter { it.workId == work.id }
                            .mapNotNull { row -> response.entities.creators.firstOrNull { it.id == row.creatorId }?.name }
                            .joinToString(" "),
                        response.entities.tracks.filter { it.workId == work.id }.joinToString(" ") { it.title }
                    ).joinToString(" ")
                )
            )
        })

        for (change in response.changes.filter { it.operation == "delete" }) {
            when (change.entityType) {
                "work" -> catalogDao().deleteWork(change.entityId)
                "track" -> catalogDao().deleteTrack(change.entityId)
                "creator" -> catalogDao().deleteCreator(change.entityId)
                "asset" -> catalogDao().deleteAsset(change.entityId)
                "work_creator" -> change.entityId.split(":", limit = 2).takeIf { it.size == 2 }?.let { catalogDao().deleteWorkCreator(it[0], it[1]) }
            }
        }
        catalogDao().upsertSyncState(
            SyncStateEntity(
                lastSeq = response.latestSeq,
                lastSyncStartedAt = startedAt,
                lastSyncFinishedAt = now,
                lastError = null
            )
        )
    }
}

suspend fun AudixaDatabase.replaceWork(work: Work) {
    withTransaction {
        val now = System.currentTimeMillis()
        catalogDao().upsertWorks(listOf(work.toEntity()))
        catalogDao().upsertCreators(work.creators.map { CreatorEntity(it.id, it.name) }.distinctBy { it.id })
        catalogDao().deleteWorkCreators(work.id)
        catalogDao().upsertWorkCreators(work.creators.mapIndexed { index, creator -> WorkCreatorCrossRef(work.id, creator.id, index) })
        catalogDao().upsertTracks(work.tracks.map {
            TrackEntity(
                id = it.id,
                workId = work.id,
                discNumber = it.discNumber,
                trackIndex = it.trackNumber,
                title = it.title,
                durationMs = it.durationMs,
                audioAssetId = it.audioAssetId
            )
        })
        val existingAssets = catalogDao().getAssets(work.id).associateBy { it.id }
        val nextAssetIds = work.assets.map { it.id }.toSet()
        catalogDao().upsertAssets(work.assets.map {
            val existing = existingAssets[it.id]
            AssetEntity(
                id = it.id,
                workId = it.workId,
                trackId = it.trackId,
                kind = it.kind,
                driveFileId = it.driveFileId,
                fileName = it.fileName,
                byteLength = it.byteLength ?: 0,
                localPath = existing?.localPath,
                cachedAt = existing?.cachedAt,
                lastAccessedAt = existing?.lastAccessedAt ?: existing?.cachedAt ?: now.takeIf { _ -> existing?.localPath != null }
            )
        })
        (existingAssets.keys - nextAssetIds).forEach { assetId ->
            catalogDao().deleteAsset(assetId)
        }
        catalogDao().upsertSearchIndex(listOf(work.toSearchIndex()))
    }
}

private fun Work.toEntity(): WorkEntity =
    WorkEntity(
        id = id,
        title = title,
        originalTitle = originalTitle,
        kind = kind,
        sourceKind = sourceKind,
        releaseYear = releaseYear,
        tags = tags.joinToString(", "),
        importedAt = importedAt,
        updatedAt = updatedAt,
        trackCount = tracks.size,
        coverAssetId = assets.firstOrNull { it.kind == "cover_image" }?.id
    )

private fun Work.toSearchIndex(): WorkSearchIndexEntity =
    WorkSearchIndexEntity(
        workId = id,
        searchText = SearchNormalizer.expand(
            listOf(
                title,
                originalTitle.orEmpty(),
                kind,
                tags.joinToString(" "),
                creators.joinToString(" ") { it.name },
                tracks.joinToString(" ") { it.title }
            ).joinToString(" ")
        )
    )
