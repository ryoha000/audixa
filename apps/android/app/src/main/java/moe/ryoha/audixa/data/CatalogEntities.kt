package moe.ryoha.audixa.data

import androidx.room.ColumnInfo
import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

const val PLAYBACK_STATES_VIEW_SQL =
    "SELECT tracks.id AS trackId, tracks.workId AS workId, " +
        "COALESCE(track_playback_resume.positionMs, 0) AS positionMs, " +
        "COALESCE(track_playback_resume.durationMs, tracks.durationMs) AS durationMs, " +
        "COALESCE(track_playback_stats.playCount, 0) AS playCount, " +
        "track_playback_stats.lastPlayedAt AS lastPlayedAt, " +
        "track_playback_stats.completedAt AS completedAt, " +
        "COALESCE(track_user_marks.favorite, 0) AS favorite, " +
        "COALESCE(track_playback_stats.skippedCount, 0) AS skippedCount, " +
        "track_playback_stats.lastSkippedAt AS lastSkippedAt " +
        "FROM tracks " +
        "LEFT JOIN track_playback_resume ON track_playback_resume.trackId = tracks.id " +
        "LEFT JOIN track_playback_stats ON track_playback_stats.trackId = tracks.id " +
        "LEFT JOIN track_user_marks ON track_user_marks.trackId = tracks.id"

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: String = "default",
    val lastSeq: Long = 0,
    val lastSyncStartedAt: Long? = null,
    val lastSyncFinishedAt: Long? = null,
    val lastError: String? = null
)

@Entity(tableName = "works")
data class WorkEntity(
    @PrimaryKey val id: String,
    val title: String,
    val originalTitle: String?,
    val kind: String,
    val sourceKind: String,
    val releaseYear: Int?,
    val tags: String,
    val importedAt: String,
    val updatedAt: String,
    val trackCount: Int,
    val coverAssetId: String?
)

@Entity(
    tableName = "tracks",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId"), Index("audioAssetId")]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val discNumber: Int,
    @ColumnInfo(name = "trackIndex") val trackNumber: Int,
    val title: String,
    val durationMs: Long,
    val audioAssetId: String
)

internal fun TrackEntity.toContractTrack(): Track =
    Track(
        id = id,
        discNumber = discNumber,
        trackNumber = trackNumber,
        title = title,
        durationMs = durationMs,
        audioAssetId = audioAssetId
    )

@Entity(tableName = "creators")
data class CreatorEntity(
    @PrimaryKey val id: String,
    val name: String
)

@Entity(
    tableName = "work_creators",
    primaryKeys = ["workId", "creatorId"],
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CreatorEntity::class,
            parentColumns = ["id"],
            childColumns = ["creatorId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("creatorId")]
)
data class WorkCreatorCrossRef(
    val workId: String,
    val creatorId: String,
    val displayOrder: Int
)

@Entity(
    tableName = "assets",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId"), Index("kind")]
)
data class AssetEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val trackId: String?,
    val kind: String,
    val driveFileId: String,
    val fileName: String?,
    val byteLength: Long,
    val localPath: String?,
    val cachedAt: Long?,
    val lastAccessedAt: Long?
)

@Entity(
    tableName = "work_search_index",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId")]
)
data class WorkSearchIndexEntity(
    @PrimaryKey val workId: String,
    val searchText: String
)

@DatabaseView(
    viewName = "playback_states",
    value = PLAYBACK_STATES_VIEW_SQL
)
data class PlaybackStateEntity(
    val trackId: String,
    val workId: String,
    val positionMs: Long,
    val durationMs: Long,
    val playCount: Int,
    val lastPlayedAt: Long?,
    val completedAt: Long?,
    val favorite: Boolean,
    val skippedCount: Int,
    val lastSkippedAt: Long?
)

@Entity(
    tableName = "track_playback_resume",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId")]
)
data class TrackPlaybackResumeEntity(
    @PrimaryKey val trackId: String,
    val workId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "track_user_marks",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId")]
)
data class TrackUserMarkEntity(
    @PrimaryKey val trackId: String,
    val workId: String,
    val favorite: Boolean,
    val updatedAt: Long
)

@Entity(
    tableName = "track_playback_stats",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId")]
)
data class TrackPlaybackStatsEntity(
    @PrimaryKey val trackId: String,
    val workId: String,
    val playCount: Int,
    val lastPlayedAt: Long?,
    val completedAt: Long?,
    val skippedCount: Int,
    val lastSkippedAt: Long?
)

@Entity(
    tableName = "playback_history",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId"), Index("workId"), Index("playedAt")]
)
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val workId: String,
    val playedAt: Long,
    val positionMs: Long,
    val durationMs: Long,
    val event: String
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId"), Index("workId"), Index("createdAt")]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val workId: String,
    val positionMs: Long,
    val createdAt: Long
)

@Entity(tableName = "smart_collections")
data class SmartCollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filter: String,
    val createdAt: Long
)
