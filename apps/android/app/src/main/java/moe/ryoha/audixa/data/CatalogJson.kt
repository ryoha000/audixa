package moe.ryoha.audixa.data

import org.json.JSONArray
import org.json.JSONObject

object CatalogJson {
    fun parseManifest(json: String): SyncManifest {
        val root = JSONObject(json)
        return SyncManifest(
            schemaVersion = root.getInt("schemaVersion"),
            libraryId = root.getString("libraryId"),
            generatedAt = root.getString("generatedAt"),
            works = root.getJSONArray("works").mapObjects { item ->
                ManifestWork(
                    id = item.getString("id"),
                    path = item.getString("path"),
                    sha256 = item.getString("sha256"),
                    updatedAt = item.getString("updatedAt")
                )
            }
        )
    }

    fun parseWork(json: String): Work {
        val root = JSONObject(json)
        return Work(
            id = root.getString("id"),
            title = root.getString("title"),
            originalTitle = root.optNullableString("originalTitle"),
            kind = root.getString("kind"),
            creators = root.getJSONArray("creators").mapObjects { creator ->
                Creator(
                    id = creator.getString("id"),
                    name = creator.getString("name")
                )
            },
            releases = root.getJSONArray("releases").mapObjects { release ->
                Release(
                    id = release.getString("id"),
                    source = release.getString("source"),
                    mediaType = release.getString("mediaType"),
                    catalogId = release.optNullableString("catalogId"),
                    releasedAt = release.optNullableString("releasedAt"),
                    tracks = release.getJSONArray("tracks").mapObjects { track ->
                        Track(
                            id = track.getString("id"),
                            index = track.getInt("index"),
                            title = track.getString("title"),
                            durationMs = track.getLong("durationMs"),
                            audioAssetId = track.getString("audioAssetId"),
                            spokenLanguage = track.optNullableString("spokenLanguage"),
                            contentTags = track.getJSONArray("contentTags").mapStrings()
                        )
                    },
                    assets = release.getJSONArray("assets").mapObjects { asset ->
                        Asset(
                            id = asset.getString("id"),
                            kind = asset.getString("kind"),
                            storageKey = asset.getString("storageKey"),
                            sha256 = asset.getString("sha256"),
                            mimeType = asset.getString("mimeType"),
                            byteLength = asset.getLong("byteLength")
                        )
                    }
                )
            },
            tags = root.getJSONArray("tags").mapStrings(),
            createdAt = root.getString("createdAt"),
            updatedAt = root.getString("updatedAt")
        )
    }

    fun parseSignedUrl(json: String): SignedUrl {
        val root = JSONObject(json)
        return SignedUrl(
            url = root.getString("url"),
            expiresAt = root.getString("expiresAt")
        )
    }

    fun parseDeviceRegistration(json: String): DeviceRegistration {
        val root = JSONObject(json)
        return DeviceRegistration(
            deviceId = root.getString("deviceId"),
            deviceToken = root.optNullableString("deviceToken")
                ?: root.optNullableString("bearerToken")
                ?: root.optNullableString("accessToken")
                ?: root.optNullableString("token")
        )
    }

    fun parseMetadataSearchResult(json: String): MetadataSearchResult {
        val root = JSONObject(json)
        return MetadataSearchResult(
            candidates = root.getJSONArray("candidates").mapObjects { candidate ->
                MetadataCandidate(
                    source = candidate.getString("source"),
                    sourceId = candidate.getString("sourceId"),
                    title = candidate.getString("title"),
                    creatorName = candidate.getString("creatorName"),
                    kind = candidate.getString("kind"),
                    tags = candidate.getJSONArray("tags").mapStrings(),
                    releaseYear = if (!candidate.has("releaseYear") || candidate.isNull("releaseYear")) null else candidate.getInt("releaseYear"),
                    coverImages = candidate.getJSONArray("coverImages").mapObjects { image ->
                        MetadataCoverImage(
                            imageUri = image.getString("imageUri"),
                            thumbnailUri = image.optNullableString("thumbnailUri"),
                            isFront = image.getBoolean("isFront"),
                            types = image.getJSONArray("types").mapStrings()
                        )
                    },
                    tracks = candidate.getJSONArray("tracks").mapObjects { track ->
                        MetadataTrackCandidate(
                            index = track.getInt("index"),
                            title = track.getString("title"),
                            creatorName = track.optNullableString("creatorName"),
                            durationSeconds = if (!track.has("durationSeconds") || track.isNull("durationSeconds")) null else track.getInt("durationSeconds")
                        )
                    },
                    score = candidate.getInt("score"),
                    reason = candidate.getString("reason")
                )
            }
        )
    }

    private fun JSONObject.optNullableString(name: String): String? =
        if (!has(name) || isNull(name)) null else getString(name)

    private fun JSONArray.mapStrings(): List<String> =
        List(length()) { index -> getString(index) }

    private fun <T> JSONArray.mapObjects(block: (JSONObject) -> T): List<T> =
        List(length()) { index -> block(getJSONObject(index)) }
}
