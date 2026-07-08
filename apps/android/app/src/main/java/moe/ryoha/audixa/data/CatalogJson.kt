package moe.ryoha.audixa.data

import org.json.JSONArray
import org.json.JSONObject

object CatalogJson {
    fun parseSyncChanges(json: String): SyncChangesResponse {
        val root = JSONObject(json)
        val entities = root.getJSONObject("entities")
        return SyncChangesResponse(
            latestSeq = root.getLong("latestSeq"),
            changes = root.getJSONArray("changes").mapObjects { change ->
                SyncChange(
                    seq = change.getLong("seq"),
                    entityType = change.getString("entityType"),
                    entityId = change.getString("entityId"),
                    operation = change.getString("operation"),
                    changedAt = change.getString("changedAt"),
                    deviceId = change.optNullableString("deviceId")
                )
            },
            entities = SyncEntities(
                works = entities.getJSONArray("works").mapObjects { work ->
                    WorkRow(
                        id = work.getString("id"),
                        title = work.getString("title"),
                        originalTitle = work.optNullableString("originalTitle"),
                        kind = work.getString("kind"),
                        sourceKind = work.getString("sourceKind"),
                        releaseYear = if (!work.has("releaseYear") || work.isNull("releaseYear")) null else work.getInt("releaseYear"),
                        importedAt = work.getString("importedAt"),
                        updatedAt = work.getString("updatedAt")
                    )
                },
                tracks = entities.getJSONArray("tracks").mapObjects { track ->
                    TrackRow(
                        id = track.getString("id"),
                        workId = track.getString("workId"),
                        discNumber = track.getInt("discNumber"),
                        trackNumber = track.getInt("trackNumber"),
                        title = track.getString("title"),
                        durationMs = track.getLong("durationMs"),
                        audioAssetId = track.getString("audioAssetId"),
                        updatedAt = track.getString("updatedAt")
                    )
                },
                creators = entities.getJSONArray("creators").mapObjects { creator ->
                    CreatorRow(
                        id = creator.getString("id"),
                        name = creator.getString("name"),
                        sortName = creator.optNullableString("sortName"),
                        updatedAt = creator.getString("updatedAt")
                    )
                },
                workCreators = entities.getJSONArray("workCreators").mapObjects { row ->
                    WorkCreatorRow(
                        workId = row.getString("workId"),
                        creatorId = row.getString("creatorId"),
                        displayOrder = row.getInt("displayOrder")
                    )
                },
                tags = entities.getJSONArray("tags").mapObjects { tag ->
                    TagRow(tag.getString("id"), tag.getString("name"))
                },
                workTags = entities.getJSONArray("workTags").mapObjects { tag ->
                    WorkTagRow(tag.getString("workId"), tag.getString("tagId"))
                },
                assets = entities.getJSONArray("assets").mapObjects { asset ->
                    AssetRow(
                        id = asset.getString("id"),
                        workId = asset.getString("workId"),
                        trackId = asset.optNullableString("trackId"),
                        kind = asset.getString("kind"),
                        driveFileId = asset.getString("driveFileId"),
                        fileName = asset.optNullableString("fileName"),
                        byteLength = if (!asset.has("byteLength") || asset.isNull("byteLength")) null else asset.getLong("byteLength"),
                        updatedAt = asset.getString("updatedAt")
                    )
                }
            )
        )
    }

    fun parseDeviceRegistration(json: String): DeviceRegistration {
        val root = JSONObject(json)
        return DeviceRegistration(
            deviceId = root.getString("deviceId"),
            deviceToken = root.optNullableString("deviceToken")
                ?: root.optNullableString("bearerToken")
                ?: root.optNullableString("accessToken")
                ?: root.optNullableString("token"),
            accountId = root.optNullableString("accountId")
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
