package moe.ryoha.audixa.data

data class SyncManifest(
    val schemaVersion: Int,
    val libraryId: String,
    val generatedAt: String,
    val works: List<ManifestWork>
)

data class ManifestWork(
    val id: String,
    val path: String,
    val sha256: String,
    val updatedAt: String
)

data class Work(
    val id: String,
    val title: String,
    val originalTitle: String?,
    val kind: String,
    val creators: List<Creator>,
    val tracks: List<Track>,
    val assets: List<Asset>,
    val tags: List<String>,
    val createdAt: String,
    val updatedAt: String
)

data class Creator(
    val id: String,
    val name: String
)

data class Track(
    val id: String,
    val index: Int,
    val title: String,
    val durationMs: Long,
    val audioAssetId: String,
    val spokenLanguage: String?,
    val contentTags: List<String>
)

data class Asset(
    val id: String,
    val kind: String,
    val storageKey: String,
    val sha256: String,
    val mimeType: String,
    val byteLength: Long
)

data class SignedUrl(
    val url: String,
    val expiresAt: String
)

data class DeviceRegistration(
    val deviceId: String,
    val deviceToken: String?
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
