package moe.ryoha.audixa.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.withTransaction

@Dao
interface CatalogDao {
    @Query("SELECT * FROM sync_state WHERE id = 'default'")
    suspend fun getSyncState(): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("SELECT * FROM works ORDER BY updatedAt DESC, title COLLATE NOCASE")
    suspend fun getWorks(): List<WorkEntity>

    @Query("SELECT * FROM tracks WHERE workId = :workId ORDER BY trackIndex")
    suspend fun getTracks(workId: String): List<TrackEntity>

    @Query("SELECT * FROM assets WHERE id = :assetId")
    suspend fun getAsset(assetId: String): AssetEntity?

    @Query("SELECT * FROM assets WHERE localPath IS NOT NULL ORDER BY lastAccessedAt ASC")
    suspend fun getCachedAssetsOldestFirst(): List<AssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManifestWorks(items: List<ManifestWorkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorks(items: List<WorkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReleases(items: List<ReleaseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(items: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCreators(items: List<CreatorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkCreators(items: List<WorkCreatorCrossRef>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssets(items: List<AssetEntity>)

    @Query("UPDATE assets SET localPath = :localPath, cachedAt = :cachedAt, lastAccessedAt = :lastAccessedAt WHERE id = :assetId")
    suspend fun markAssetCached(assetId: String, localPath: String, cachedAt: Long, lastAccessedAt: Long)

    @Query("UPDATE assets SET localPath = NULL, cachedAt = NULL, lastAccessedAt = NULL WHERE id = :assetId")
    suspend fun clearAssetCache(assetId: String)
}

@Database(
    entities = [
        ManifestWorkEntity::class,
        SyncStateEntity::class,
        WorkEntity::class,
        ReleaseEntity::class,
        TrackEntity::class,
        CreatorEntity::class,
        WorkCreatorCrossRef::class,
        AssetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AudixaDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao

    companion object {
        @Volatile
        private var instance: AudixaDatabase? = null

        fun get(context: Context): AudixaDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AudixaDatabase::class.java,
                    "audixa.db"
                ).build().also { instance = it }
            }
    }
}

suspend fun AudixaDatabase.replaceCatalog(
    manifest: SyncManifest,
    works: List<Work>
) {
    withTransaction {
        val now = System.currentTimeMillis()
        catalogDao().upsertManifestWorks(manifest.works.map {
            ManifestWorkEntity(it.id, it.path, it.sha256, it.updatedAt)
        })
        catalogDao().upsertSyncState(
            SyncStateEntity(
                libraryId = manifest.libraryId,
                manifestGeneratedAt = manifest.generatedAt,
                lastSyncStartedAt = now,
                lastSyncFinishedAt = now,
                lastError = null
            )
        )
        catalogDao().upsertWorks(works.map { work ->
            WorkEntity(
                id = work.id,
                title = work.title,
                originalTitle = work.originalTitle,
                kind = work.kind,
                description = work.description,
                tags = work.tags.joinToString(", "),
                createdAt = work.createdAt,
                updatedAt = work.updatedAt,
                releaseCount = work.releases.size,
                trackCount = work.tracks.size,
                coverAssetId = work.assets.firstOrNull { it.kind == "cover_image" }?.id
            )
        })
        catalogDao().upsertCreators(works.flatMap { work ->
            work.creators.map { CreatorEntity(it.id, it.name, it.roles.joinToString(", ")) }
        }.distinctBy { it.id })
        catalogDao().upsertWorkCreators(works.flatMap { work ->
            work.creators.map { WorkCreatorCrossRef(work.id, it.id) }
        })
        catalogDao().upsertReleases(works.flatMap { work ->
            work.releases.map {
                ReleaseEntity(it.id, work.id, it.source, it.mediaType, it.catalogId, it.releasedAt)
            }
        })
        catalogDao().upsertTracks(works.flatMap { work ->
            work.releases.flatMap { release ->
                release.tracks.map {
                    TrackEntity(
                        id = it.id,
                        workId = work.id,
                        releaseId = release.id,
                        trackIndex = it.index,
                        title = it.title,
                        durationMs = it.durationMs,
                        audioAssetId = it.audioAssetId,
                        spokenLanguage = it.spokenLanguage,
                        contentTags = it.contentTags.joinToString(", ")
                    )
                }
            }
        })
        catalogDao().upsertAssets(works.flatMap { work ->
            work.releases.flatMap { release ->
                release.assets.map {
                    AssetEntity(
                        id = it.id,
                        workId = work.id,
                        releaseId = release.id,
                        kind = it.kind,
                        storageKey = it.storageKey,
                        sha256 = it.sha256,
                        mimeType = it.mimeType,
                        byteLength = it.byteLength,
                        localPath = null,
                        cachedAt = null,
                        lastAccessedAt = null
                    )
                }
            }
        })
    }
}
