package moe.ryoha.audixa.data

import android.content.Context
import androidx.room.Embedded
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Ignore
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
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
) {
    // Only build the index for rows that participate in a search. Never persist this UI cache.
    @delegate:Ignore
    internal val expandedSearchText by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val titles = "${track.title} $workTitle"
        SearchNormalizer.expand(if (searchText == null || searchText == titles) titles else "$titles $searchText")
    }

    @delegate:Ignore
    internal val sortTitle by lazy(LazyThreadSafetyMode.PUBLICATION) { track.title.lowercase() }
}

internal fun String?.displayCreatorName(): String {
    val trimmed = this?.trim()
    return if (trimmed.isNullOrBlank() || trimmed.equals("Unknown creator", ignoreCase = true)) {
        "不明なクリエイター"
    } else {
        trimmed
    }
}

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
) {
    @delegate:Ignore
    internal val expandedSearchText by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val original = SearchNormalizer.expand(name)
        val display = name.displayCreatorName()
        val extra = if (display == name) "" else SearchNormalizer.expand(display)
        "$original $extra ${searchText.orEmpty()}"
    }
}

data class BookmarkRow(
    @Embedded val bookmark: BookmarkEntity,
    val trackTitle: String,
    val workTitle: String
)

data class WorkCreatorName(val workId: String, val name: String)

// Aggregate each sparse history table once per work. Joining them before grouping would
// multiply the counts for works with several favorites or saved positions.
private const val WORK_HISTORY_JOINS = """
    LEFT JOIN (
        SELECT workId, SUM(playCount) AS playCount, MAX(lastPlayedAt) AS lastPlayedAt
        FROM track_playback_stats GROUP BY workId
    ) AS history ON history.workId = works.id
    LEFT JOIN (
        SELECT DISTINCT workId FROM track_user_marks WHERE favorite
    ) AS favorites ON favorites.workId = works.id
    LEFT JOIN (
        SELECT DISTINCT workId FROM track_playback_resume
        WHERE positionMs > 0 AND (durationMs <= 0 OR positionMs < durationMs - 30000)
    ) AS active ON active.workId = works.id
"""
private const val WORK_SEARCH_SELECT = """
    SELECT works.*, SUBSTR(work_search_index.searchText, 1, 8192) AS searchText,
           COALESCE(history.playCount, 0) AS playCount, history.lastPlayedAt AS lastPlayedAt,
           favorites.workId IS NOT NULL AS favorite, active.workId IS NOT NULL AS inProgress
    FROM works
    LEFT JOIN work_search_index ON work_search_index.workId = works.id
""" + WORK_HISTORY_JOINS
private const val WORK_ORDER = " ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE"
private const val WORK_SEARCH_QUERY = WORK_SEARCH_SELECT + WORK_ORDER
private const val CREATOR_WORK_QUERY = WORK_SEARCH_SELECT + """
    INNER JOIN work_creators ON work_creators.workId = works.id
    WHERE work_creators.creatorId = :creatorId
""" + WORK_ORDER

private const val CREATOR_LIBRARY_QUERY = """
    SELECT creators.id AS id, creators.name AS name, MIN(works.id) AS coverWorkId,
           GROUP_CONCAT(works.title, ' ') AS searchText,
           COUNT(*) AS workCount, SUM(works.trackCount) AS trackCount,
           MIN(works.importedAt) AS createdAt, MAX(works.updatedAt) AS updatedAt,
           COALESCE(SUM(history.playCount), 0) AS playCount, MAX(history.lastPlayedAt) AS lastPlayedAt,
           MAX(favorites.workId IS NOT NULL) AS favorite, MAX(active.workId IS NOT NULL) AS inProgress,
           MAX(works.sourceKind COLLATE NOCASE IN ('dlsite', 'dmm')) AS hasStoreWork
    FROM creators
    INNER JOIN work_creators ON work_creators.creatorId = creators.id
    INNER JOIN works ON works.id = work_creators.workId
""" + WORK_HISTORY_JOINS + """
    GROUP BY creators.id
    ORDER BY creators.name COLLATE NOCASE
"""

// Joining the individual tables avoids materializing playback_states (which itself scans tracks)
// for every library or creator query. Keep the in-progress threshold in sync with the work list.
private const val TRACK_LIBRARY_SELECT = """
    SELECT tracks.*, works.title AS workTitle, works.sourceKind AS workSourceKind,
           (tracks.title || ' ' || works.title) AS searchText,
           works.importedAt AS createdAt, works.updatedAt AS updatedAt,
           COALESCE(stats.playCount, 0) AS playCount, stats.lastPlayedAt AS lastPlayedAt,
           COALESCE(marks.favorite, 0) AS favorite,
           CASE WHEN resume.positionMs > 0 AND
                     (resume.durationMs <= 0 OR resume.positionMs < resume.durationMs - 30000)
                THEN 1 ELSE 0 END AS inProgress
    FROM works
    INNER JOIN tracks ON tracks.workId = works.id
    LEFT JOIN track_playback_stats AS stats ON stats.trackId = tracks.id
    LEFT JOIN track_user_marks AS marks ON marks.trackId = tracks.id
    LEFT JOIN track_playback_resume AS resume ON resume.trackId = tracks.id
"""
private const val TRACK_LIBRARY_ORDER = """
    ORDER BY works.updatedAt DESC, works.title COLLATE NOCASE, tracks.discNumber, tracks.trackIndex, tracks.id
"""
private const val TRACK_LIBRARY_QUERY = TRACK_LIBRARY_SELECT +
    " WHERE :showStoreWorks OR works.sourceKind COLLATE NOCASE NOT IN ('dlsite', 'dmm') " + TRACK_LIBRARY_ORDER
private const val CREATOR_TRACK_QUERY = TRACK_LIBRARY_SELECT +
    " INNER JOIN work_creators ON work_creators.workId = works.id WHERE work_creators.creatorId = :creatorId " +
    TRACK_LIBRARY_ORDER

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

    @Query("SELECT * FROM works WHERE id = :workId")
    fun observeWork(workId: String): Flow<WorkEntity?>

    @Query(WORK_SEARCH_QUERY)
    suspend fun getWorkSearchRows(): List<WorkSearchRow>

    @Query(WORK_SEARCH_QUERY)
    fun observeWorkSearchRows(): Flow<List<WorkSearchRow>>

    @Query(TRACK_LIBRARY_QUERY)
    suspend fun getTrackLibraryRows(showStoreWorks: Boolean = true): List<TrackLibraryRow>

    @Query(TRACK_LIBRARY_QUERY)
    fun observeTrackLibraryRows(showStoreWorks: Boolean = true): Flow<List<TrackLibraryRow>>

    @Query(CREATOR_LIBRARY_QUERY)
    suspend fun getCreatorLibraryRows(): List<CreatorLibraryRow>

    @Query(CREATOR_LIBRARY_QUERY)
    fun observeCreatorLibraryRows(): Flow<List<CreatorLibraryRow>>

    @Query(CREATOR_WORK_QUERY)
    suspend fun getCreatorWorkRows(creatorId: String): List<WorkSearchRow>

    @Query(CREATOR_WORK_QUERY)
    fun observeCreatorWorkRows(creatorId: String): Flow<List<WorkSearchRow>>

    @Query(CREATOR_TRACK_QUERY)
    suspend fun getCreatorTrackRows(creatorId: String): List<TrackLibraryRow>

    @Query(CREATOR_TRACK_QUERY)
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

    @Query(
        """
        SELECT work_creators.workId, creators.name
        FROM work_creators
        INNER JOIN creators ON creators.id = work_creators.creatorId
        ORDER BY work_creators.workId, creators.name COLLATE NOCASE
        """
    )
    fun observeWorkCreatorNames(): Flow<List<WorkCreatorName>>

    @Query("SELECT * FROM tracks WHERE workId IN (:workIds) ORDER BY workId, discNumber, trackIndex, id")
    suspend fun getTracksForWorks(workIds: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE workId = :workId ORDER BY discNumber, trackIndex, id")
    suspend fun getTracks(workId: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE workId = :workId ORDER BY discNumber, trackIndex, id")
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

    @Query("SELECT * FROM assets WHERE id IN (:assetIds)")
    suspend fun getAssetsById(assetIds: List<String>): List<AssetEntity>

    @Query("SELECT * FROM assets WHERE kind = 'cover_image' ORDER BY workId, id")
    suspend fun getCoverAssets(): List<AssetEntity>

    @Query("SELECT * FROM assets WHERE localPath IS NOT NULL ORDER BY lastAccessedAt ASC")
    suspend fun getCachedAssetsOldestFirst(): List<AssetEntity>

    // REPLACE deletes the old parent, cascading into local history, cache paths and creator links.
    @Upsert
    suspend fun upsertWorks(items: List<WorkEntity>)

    @Upsert
    suspend fun upsertTracks(items: List<TrackEntity>)

    @Upsert
    suspend fun upsertCreators(items: List<CreatorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkCreators(items: List<WorkCreatorCrossRef>)

    @Query("DELETE FROM work_creators WHERE workId = :workId")
    suspend fun deleteWorkCreators(workId: String)

    @Query("DELETE FROM works WHERE id = :id")
    suspend fun deleteWork(id: String)

    @Query("SELECT id FROM tracks WHERE workId = :workId")
    suspend fun getTrackIds(workId: String): List<String>

    @Query("DELETE FROM tracks WHERE workId = :workId AND id IN (:trackIds)")
    suspend fun deleteTracks(workId: String, trackIds: List<String>)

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
        val tagNames = response.entities.tags.distinctBy { it.id }.associate { it.id to it.name }
        val creatorNames = response.entities.creators.distinctBy { it.id }.associate { it.id to it.name }
        val creatorsByWork = response.entities.workCreators.groupBy { it.workId }
        val tracksByWork = response.entities.tracks.groupBy { it.workId }
        val tagsByWork = response.entities.workTags
            .groupBy { it.workId }
            .mapValues { entry ->
                entry.value.mapNotNull { tagNames[it.tagId] }
                    .distinct()
                    .joinToString(", ")
            }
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
                trackCount = tracksByWork[work.id].orEmpty().size,
                coverAssetId = coverAssetByWork[work.id]
            )
        })
        catalogDao().upsertCreators(creatorNames.map { (id, name) -> CreatorEntity(id, name) })
        catalogDao().upsertWorkCreators(response.entities.workCreators.map { WorkCreatorCrossRef(it.workId, it.creatorId, it.displayOrder) })
        catalogDao().upsertTracks(response.entities.tracks.map {
            TrackEntity(
                id = it.id,
                workId = it.workId,
                discNumber = it.discNumber,
                trackNumber = it.trackNumber,
                title = it.title,
                durationMs = it.durationMs,
                audioAssetId = it.audioAssetId
            )
        })
        val existingAssets = response.entities.assets.map { it.id }.chunked(900)
            .flatMap { catalogDao().getAssetsById(it) }
            .associateBy { it.id }
        catalogDao().upsertAssets(response.entities.assets.map {
            val existing = existingAssets[it.id]?.takeIf { saved ->
                saved.workId == it.workId && saved.trackId == it.trackId &&
                    saved.kind == it.kind && saved.driveFileId == it.driveFileId
            }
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
                        creatorsByWork[work.id].orEmpty().mapNotNull { creatorNames[it.creatorId] }.joinToString(" "),
                        tracksByWork[work.id].orEmpty().joinToString(" ") { it.title }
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
        // This is a full editor snapshot. Incremental sync instead uses explicit deletion records.
        val nextTrackIds = work.tracks.mapTo(hashSetOf()) { it.id }
        catalogDao().getTrackIds(work.id).filterNot { it in nextTrackIds }.chunked(900).forEach {
            catalogDao().deleteTracks(work.id, it)
        }
        catalogDao().upsertTracks(work.tracks.map {
            TrackEntity(
                id = it.id,
                workId = work.id,
                discNumber = it.discNumber,
                trackNumber = it.trackNumber,
                title = it.title,
                durationMs = it.durationMs,
                audioAssetId = it.audioAssetId
            )
        })
        val existingAssets = catalogDao().getAssets(work.id).associateBy { it.id }
        val nextAssetIds = work.assets.map { it.id }.toSet()
        catalogDao().upsertAssets(work.assets.map {
            val existing = existingAssets[it.id]?.takeIf { saved ->
                saved.workId == it.workId && saved.trackId == it.trackId &&
                    saved.kind == it.kind && saved.driveFileId == it.driveFileId
            }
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
