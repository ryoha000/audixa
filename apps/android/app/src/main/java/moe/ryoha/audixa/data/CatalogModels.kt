package moe.ryoha.audixa.data

data class SyncChangesResponse(
    val latestSeq: Long,
    val changes: List<SyncChange>,
    val entities: SyncEntities
)

data class SyncChange(
    val seq: Long,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val changedAt: String,
    val deviceId: String?
)

data class SyncEntities(
    val works: List<WorkRow>,
    val tracks: List<TrackRow>,
    val creators: List<CreatorRow>,
    val workCreators: List<WorkCreatorRow>,
    val tags: List<TagRow>,
    val workTags: List<WorkTagRow>,
    val assets: List<AssetRow>
)

data class Work(
    val id: String,
    val title: String,
    val originalTitle: String?,
    val kind: String,
    val sourceKind: String,
    val releaseYear: Int?,
    val creators: List<Creator>,
    val tracks: List<Track>,
    val assets: List<Asset>,
    val tags: List<String>,
    val importedAt: String,
    val updatedAt: String
)

data class WorkRow(
    val id: String,
    val title: String,
    val originalTitle: String?,
    val kind: String,
    val sourceKind: String,
    val releaseYear: Int?,
    val importedAt: String,
    val updatedAt: String
)

data class Creator(
    val id: String,
    val name: String,
    val sortName: String? = null
)

data class CreatorRow(
    val id: String,
    val name: String,
    val sortName: String?,
    val updatedAt: String
)

data class WorkCreatorRow(
    val workId: String,
    val creatorId: String,
    val displayOrder: Int
)

data class Track(
    val id: String,
    val discNumber: Int,
    val trackNumber: Int,
    val title: String,
    val durationMs: Long,
    val audioAssetId: String
)

data class TrackRow(
    val id: String,
    val workId: String,
    val discNumber: Int,
    val trackNumber: Int,
    val title: String,
    val durationMs: Long,
    val audioAssetId: String,
    val updatedAt: String
)

data class Asset(
    val id: String,
    val workId: String,
    val trackId: String?,
    val kind: String,
    val driveFileId: String,
    val fileName: String?,
    val byteLength: Long?
)

data class AssetRow(
    val id: String,
    val workId: String,
    val trackId: String?,
    val kind: String,
    val driveFileId: String,
    val fileName: String?,
    val byteLength: Long?,
    val updatedAt: String
)

data class TagRow(
    val id: String,
    val name: String
)

data class WorkTagRow(
    val workId: String,
    val tagId: String
)

data class DeviceRegistration(
    val deviceId: String,
    val deviceToken: String?,
    val accountId: String?
)

data class MetadataSearchResult(
    val candidates: List<MetadataCandidate>
)

data class MetadataCandidate(
    val source: String,
    val sourceId: String,
    val title: String,
    val creatorName: String,
    val kind: String,
    val tags: List<String>,
    val releaseYear: Int?,
    val coverImages: List<MetadataCoverImage>,
    val tracks: List<MetadataTrackCandidate>,
    val score: Int,
    val reason: String
)

data class MetadataCoverImage(
    val imageUri: String,
    val thumbnailUri: String?,
    val isFront: Boolean,
    val types: List<String>
)

data class MetadataTrackCandidate(
    val index: Int,
    val title: String,
    val creatorName: String?,
    val durationSeconds: Int?
)
