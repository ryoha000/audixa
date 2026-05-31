package moe.ryoha.audixa.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "manifest_works")
data class ManifestWorkEntity(
    @PrimaryKey val id: String,
    val path: String,
    val sha256: String,
    val updatedAt: String
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: String = "default",
    val libraryId: String? = null,
    val manifestGeneratedAt: String? = null,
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
    val description: String?,
    val tags: String,
    val createdAt: String,
    val updatedAt: String,
    val releaseCount: Int,
    val trackCount: Int,
    val coverAssetId: String?
)

@Entity(
    tableName = "releases",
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
data class ReleaseEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val source: String,
    val mediaType: String,
    val catalogId: String?,
    val releasedAt: String?
)

@Entity(
    tableName = "tracks",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ReleaseEntity::class,
            parentColumns = ["id"],
            childColumns = ["releaseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId"), Index("releaseId"), Index("audioAssetId")]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val releaseId: String,
    val trackIndex: Int,
    val title: String,
    val durationMs: Long,
    val audioAssetId: String,
    val spokenLanguage: String?,
    val contentTags: String
)

@Entity(tableName = "creators")
data class CreatorEntity(
    @PrimaryKey val id: String,
    val name: String,
    val roles: String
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
    val creatorId: String
)

@Entity(
    tableName = "assets",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["workId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ReleaseEntity::class,
            parentColumns = ["id"],
            childColumns = ["releaseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workId"), Index("releaseId"), Index("kind")]
)
data class AssetEntity(
    @PrimaryKey val id: String,
    val workId: String,
    val releaseId: String,
    val kind: String,
    val storageKey: String,
    val sha256: String,
    val mimeType: String,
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

@Entity(
    tableName = "playback_states",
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
data class PlaybackStateEntity(
    @PrimaryKey val trackId: String,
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
    val memo: String,
    val createdAt: Long
)

@Entity(tableName = "smart_collections")
data class SmartCollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filter: String,
    val createdAt: Long
)
