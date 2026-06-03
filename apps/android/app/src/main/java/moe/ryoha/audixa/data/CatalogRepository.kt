package moe.ryoha.audixa.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.room.withTransaction
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import moe.ryoha.audixa.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

class CatalogRepository(
    private val context: Context,
    private val database: AudixaDatabase = AudixaDatabase.get(context)
) {
    private val prefs = context.getSharedPreferences("audixa_device", Context.MODE_PRIVATE)
    private val dao = database.catalogDao()
    private val cacheLimitBytes = 2L * 1024L * 1024L * 1024L

    suspend fun sync(): SyncStateEntity {
        val startedAt = System.currentTimeMillis()
        dao.upsertSyncState(
            (dao.getSyncState() ?: SyncStateEntity()).copy(
                lastSyncStartedAt = startedAt,
                lastError = null
            )
        )

        return try {
            val manifest: SyncManifest
            val works: List<Work>
            if (isDebugMockCatalogAvailable()) {
                manifest = CatalogJson.parseManifest(readDebugAssetText("mock-catalog/manifest.json"))
                works = manifest.works.map { entry ->
                    CatalogJson.parseWork(readDebugAssetText("mock-catalog/works/${entry.id}.json"))
                }
            } else {
                ensureDeviceToken()
                manifest = CatalogJson.parseManifest(get("/v1/library/manifest"))
                works = manifest.works.map { entry ->
                    CatalogJson.parseWork(get("/v1/works/${entry.id}"))
                }
            }
            database.replaceCatalog(manifest, works)
            dao.getSyncState() ?: SyncStateEntity()
        } catch (error: Exception) {
            val failed = (dao.getSyncState() ?: SyncStateEntity()).copy(
                lastSyncStartedAt = startedAt,
                lastSyncFinishedAt = System.currentTimeMillis(),
                lastError = error.message
            )
            dao.upsertSyncState(failed)
            failed
        }
    }

    suspend fun getWorks(): List<WorkEntity> = dao.getWorks()

    fun observeSyncState(): Flow<SyncStateEntity?> = dao.observeSyncState()

    fun observeWorkSearchRows(): Flow<List<WorkSearchRow>> = dao.observeWorkSearchRows()

    fun observeTrackLibraryRows(): Flow<List<TrackLibraryRow>> = dao.observeTrackLibraryRows()

    fun observeCreatorLibraryRows(): Flow<List<CreatorLibraryRow>> = dao.observeCreatorLibraryRows()

    fun observeSmartCollections(): Flow<List<SmartCollectionEntity>> = dao.observeSmartCollections()

    fun observeCreatorWorkRows(creatorId: String): Flow<List<WorkSearchRow>> = dao.observeCreatorWorkRows(creatorId)

    fun observeCreatorTrackRows(creatorId: String): Flow<List<TrackLibraryRow>> = dao.observeCreatorTrackRows(creatorId)

    fun observeWorkCreators(workId: String): Flow<List<CreatorEntity>> = dao.observeWorkCreators(workId)

    fun observeTracks(workId: String): Flow<List<TrackEntity>> = dao.observeTracks(workId)

    fun observePlaybackStates(workId: String): Flow<List<PlaybackStateEntity>> = dao.observePlaybackStates(workId)

    fun observeTrackUserMark(trackId: String): Flow<TrackUserMarkEntity?> = dao.observeTrackUserMark(trackId)

    fun observeBookmarks(workId: String? = null): Flow<List<BookmarkRow>> =
        if (workId == null) dao.observeBookmarks() else dao.observeBookmarks(workId)

    suspend fun getWorkSearchRows(): List<WorkSearchRow> {
        ensureDefaultSmartCollections()
        return dao.getWorkSearchRows()
    }

    suspend fun getTrackLibraryRows(): List<TrackLibraryRow> = dao.getTrackLibraryRows()

    suspend fun getCreatorLibraryRows(): List<CreatorLibraryRow> = dao.getCreatorLibraryRows()

    suspend fun getCreatorWorkRows(creatorId: String): List<WorkSearchRow> = dao.getCreatorWorkRows(creatorId)

    suspend fun getCreatorTrackRows(creatorId: String): List<TrackLibraryRow> = dao.getCreatorTrackRows(creatorId)

    suspend fun getWorkCreators(workId: String): List<CreatorEntity> = dao.getWorkCreators(workId)

    suspend fun getTracks(workId: String): List<TrackEntity> = dao.getTracks(workId)

    suspend fun searchMetadata(keyword: String, trackCount: Int, trackDurationsSeconds: List<Int>): List<MetadataCandidate> {
        if (keyword.isBlank()) return emptyList()
        val body = JSONObject()
            .put("keyword", keyword.trim())
            .put("trackCount", trackCount)
            .put("trackDurationsSeconds", JSONArray(trackDurationsSeconds))
            .toString()
        return CatalogJson.parseMetadataSearchResult(post("/v1/metadata/search", body)).candidates
    }

    suspend fun updateWorkMetadata(
        workId: String,
        title: String,
        kind: String,
        creators: List<Creator>,
        tags: List<String>,
        coverImageUri: String?,
        trackTitles: Map<String, String>
    ) {
        val current = buildWorkContract(workId)
        val now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).toString()
        val coverAsset = coverImageUri?.takeIf { it.isNotBlank() }?.let { prepareCoverAsset(workId, it) }
        val next = current.copy(
            title = title.trim(),
            kind = kind,
            creators = creators,
            tags = tags.map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            tracks = current.tracks.map { track ->
                track.copy(title = trackTitles[track.id]?.trim()?.takeIf { it.isNotBlank() } ?: track.title)
            },
            assets = coverAsset?.let { cover ->
                current.assets.filterNot { it.kind == "cover_image" } + cover
            } ?: current.assets,
            updatedAt = now
        )
        if (!isDebugMockCatalogAvailable()) {
            put("/v1/works/$workId", serializeWork(next))
        }
        database.replaceWork(next)
    }

    suspend fun getPlaybackState(trackId: String): PlaybackStateEntity? = dao.getPlaybackState(trackId)

    suspend fun getPlaybackStates(workId: String): List<PlaybackStateEntity> = dao.getPlaybackStates(workId)

    suspend fun getBookmarks(workId: String? = null): List<BookmarkRow> =
        if (workId == null) dao.getBookmarks() else dao.getBookmarks(workId)

    suspend fun getSmartCollections(): List<SmartCollectionEntity> {
        ensureDefaultSmartCollections()
        return dao.getSmartCollections()
    }

    suspend fun markPlaybackStarted(track: TrackEntity, positionMs: Long) {
        val now = System.currentTimeMillis()
        val clamped = positionMs.coerceIn(0, track.durationMs.coerceAtLeast(0))
        val currentStats = dao.getPlaybackStats(track.id)
        val stats = currentStats?.copy(
            playCount = currentStats.playCount + 1,
            lastPlayedAt = now
        ) ?: TrackPlaybackStatsEntity(
            trackId = track.id,
            workId = track.workId,
            playCount = 1,
            lastPlayedAt = now,
            completedAt = null,
            skippedCount = 0,
            lastSkippedAt = null
        )
        val resume = TrackPlaybackResumeEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = clamped,
            durationMs = track.durationMs,
            updatedAt = now
        )
        database.withTransaction {
            dao.upsertPlaybackResume(resume)
            dao.upsertPlaybackStats(stats)
            dao.insertPlaybackHistory(
                PlaybackHistoryEntity(
                    trackId = track.id,
                    workId = track.workId,
                    playedAt = now,
                    positionMs = clamped,
                    durationMs = track.durationMs,
                    event = "play"
                )
            )
        }
    }

    suspend fun savePlaybackPosition(track: TrackEntity, positionMs: Long, event: String = "position") {
        val now = System.currentTimeMillis()
        val clamped = positionMs.coerceIn(0, track.durationMs.coerceAtLeast(0))
        val completed = track.durationMs > 0 && clamped >= track.durationMs - 30_000
        val resume = TrackPlaybackResumeEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = clamped,
            durationMs = track.durationMs,
            updatedAt = now
        )
        val currentStats = dao.getPlaybackStats(track.id)
        val stats = currentStats?.copy(
            completedAt = if (completed) now else currentStats.completedAt
        ) ?: TrackPlaybackStatsEntity(
            trackId = track.id,
            workId = track.workId,
            playCount = 0,
            lastPlayedAt = null,
            completedAt = if (completed) now else null,
            skippedCount = 0,
            lastSkippedAt = null
        )
        database.withTransaction {
            dao.upsertPlaybackResume(resume)
            dao.upsertPlaybackStats(stats)
            dao.insertPlaybackHistory(
                PlaybackHistoryEntity(
                    trackId = track.id,
                    workId = track.workId,
                    playedAt = now,
                    positionMs = clamped,
                    durationMs = track.durationMs,
                    event = event
                )
            )
        }
    }

    suspend fun toggleFavorite(track: TrackEntity): Boolean {
        val current = dao.getTrackUserMark(track.id)
        val nextFavorite = current?.favorite != true
        dao.upsertTrackUserMark(
            TrackUserMarkEntity(
                trackId = track.id,
                workId = track.workId,
                favorite = nextFavorite,
                updatedAt = System.currentTimeMillis()
            )
        )
        return nextFavorite
    }

    suspend fun recordSkip(track: TrackEntity, positionMs: Long) {
        val now = System.currentTimeMillis()
        val clamped = positionMs.coerceIn(0, track.durationMs.coerceAtLeast(0))
        val currentStats = dao.getPlaybackStats(track.id)
        val stats = currentStats?.copy(
            skippedCount = currentStats.skippedCount + 1,
            lastSkippedAt = now
        ) ?: TrackPlaybackStatsEntity(
            trackId = track.id,
            workId = track.workId,
            playCount = 0,
            lastPlayedAt = null,
            completedAt = null,
            skippedCount = 1,
            lastSkippedAt = now
        )
        val resume = TrackPlaybackResumeEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = clamped,
            durationMs = track.durationMs,
            updatedAt = now
        )
        database.withTransaction {
            dao.upsertPlaybackResume(resume)
            dao.upsertPlaybackStats(stats)
            dao.insertPlaybackHistory(
                PlaybackHistoryEntity(
                    trackId = track.id,
                    workId = track.workId,
                    playedAt = now,
                    positionMs = clamped,
                    durationMs = track.durationMs,
                    event = "skip"
                )
            )
        }
    }

    suspend fun addBookmark(track: TrackEntity, positionMs: Long) {
        dao.insertBookmark(
            BookmarkEntity(
                trackId = track.id,
                workId = track.workId,
                positionMs = positionMs.coerceAtLeast(0),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun downloadAsset(assetId: String): File {
        ensureDeviceToken()
        val asset = dao.getAsset(assetId) ?: error("Asset not found: $assetId")
        asset.localPath?.let { path ->
            val cached = File(path)
            if (cached.exists()) {
                dao.markAssetCached(assetId, cached.absolutePath, asset.cachedAt ?: System.currentTimeMillis(), System.currentTimeMillis())
                return cached
            }
        }

        val target = File(context.filesDir, "assets/${asset.storageKey}").also {
            it.parentFile?.mkdirs()
        }
        if (BuildConfig.DEBUG && copyDebugAssetToFile(asset.storageKey, target)) {
            val now = System.currentTimeMillis()
            dao.markAssetCached(assetId, target.absolutePath, now, now)
            enforceCacheLimit()
            return target
        }

        val signedUrl = CatalogJson.parseSignedUrl(get("/v1/assets/$assetId/download-url"))
        withContext(Dispatchers.IO) {
            val connection = URL(signedUrl.url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            try {
                if (connection.responseCode !in 200..299) {
                    error("Asset download failed: HTTP ${connection.responseCode}")
                }
                connection.inputStream.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            } finally {
                connection.disconnect()
            }
        }

        val now = System.currentTimeMillis()
        dao.markAssetCached(assetId, target.absolutePath, now, now)
        enforceCacheLimit()
        return target
    }

    suspend fun clearCachedAssets(): Long {
        var clearedBytes = 0L
        for (asset in dao.getCachedAssetsOldestFirst()) {
            val path = asset.localPath ?: continue
            val file = File(path)
            if (file.exists()) {
                clearedBytes += file.length()
                file.delete()
            }
            dao.clearAssetCache(asset.id)
        }
        return clearedBytes
    }

    private suspend fun ensureDeviceToken(): String {
        prefs.getString("deviceToken", null)?.let { return it }
        val body = JSONObject()
            .put("deviceName", android.os.Build.MODEL ?: "Android")
            .put("platform", "android")
            .toString()
        val registration = CatalogJson.parseDeviceRegistration(post("/v1/devices/register", body, authorized = false))
        val token = registration.deviceToken ?: error("Device registration did not return a token.")
        prefs.edit {
            putString("deviceId", registration.deviceId)
            putString("deviceToken", token)
        }
        return token
    }

    suspend fun ensureDefaultSmartCollections() {
        if (dao.getSmartCollections().isNotEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertSmartCollections(
            listOf(
                SmartCollectionEntity("recent", "最近追加", "recent", now),
                SmartCollectionEntity("unplayed", "未再生", "unplayed", now + 1),
                SmartCollectionEntity("in_progress", "途中まで再生", "in_progress", now + 2),
                SmartCollectionEntity("frequent", "よく聴く", "frequent", now + 3),
                SmartCollectionEntity("favorite", "Favorite", "favorite", now + 4)
            )
        )
    }

    private suspend fun enforceCacheLimit() {
        var total = dao.getCachedAssetsOldestFirst()
            .mapNotNull { it.localPath?.let(::File) }
            .filter { it.exists() }
            .sumOf { it.length() }
        if (total <= cacheLimitBytes) {
            return
        }

        for (asset in dao.getCachedAssetsOldestFirst()) {
            val path = asset.localPath ?: continue
            val file = File(path)
            val length = if (file.exists()) file.length() else 0L
            file.delete()
            dao.clearAssetCache(asset.id)
            total -= length
            if (total <= cacheLimitBytes) {
                break
            }
        }
    }

    private fun isDebugMockCatalogAvailable(): Boolean {
        if (!BuildConfig.DEBUG) return false
        return try {
            context.assets.open("mock-catalog/manifest.json").close()
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun readDebugAssetText(path: String): String =
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun copyDebugAssetToFile(storageKey: String, target: File): Boolean {
        return try {
            context.assets.open(storageKey).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            true
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun get(path: String): String {
        val token = ensureDeviceToken()
        return try {
            request("GET", path, token = token)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("HTTP 401") != true) throw error
            prefs.edit { remove("deviceToken") }
            request("GET", path, token = ensureDeviceToken())
        }
    }

    private suspend fun post(path: String, body: String, authorized: Boolean = true): String {
        if (!authorized) {
            return request("POST", path, body = body)
        }

        val token = ensureDeviceToken()
        return try {
            request("POST", path, body = body, token = token)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("HTTP 401") != true) throw error
            prefs.edit { remove("deviceToken") }
            request("POST", path, body = body, token = ensureDeviceToken())
        }
    }

    private suspend fun put(path: String, body: String): String {
        val token = ensureDeviceToken()
        return try {
            request("PUT", path, body = body, token = token)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("HTTP 401") != true) throw error
            prefs.edit { remove("deviceToken") }
            request("PUT", path, body = body, token = ensureDeviceToken())
        }
    }

    private suspend fun prepareCoverAsset(workId: String, imageUri: String): Asset {
        val data = readCoverBytes(imageUri)
        val sha256 = sha256(data)
        val contentType = detectImageMimeType(data) ?: resolveImageMimeType(imageUri)
        val extension = when (contentType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val storageKey = "covers/$workId/front.$extension"
        val target = File(context.filesDir, "assets/$storageKey").also { it.parentFile?.mkdirs() }
        withContext(Dispatchers.IO) {
            target.writeBytes(data)
        }
        if (!isDebugMockCatalogAvailable()) {
            val upload = createUploadUrl(storageKey, contentType, data.size.toLong(), sha256)
            uploadBytes(upload.url, data, contentType)
        }
        return Asset(
            id = "asset_${workId.removePrefix("work_")}_cover_front",
            kind = "cover_image",
            storageKey = storageKey,
            sha256 = sha256,
            mimeType = contentType,
            byteLength = data.size.toLong()
        )
    }

    private suspend fun readCoverBytes(imageUri: String): ByteArray {
        val uri = Uri.parse(imageUri)
        return when (uri.scheme?.lowercase()) {
            "content", "file" -> withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Cover image cannot be opened: $imageUri")
            }
            else -> downloadBytes(imageUri)
        }
    }

    private fun resolveImageMimeType(imageUri: String): String {
        val uri = Uri.parse(imageUri)
        if (uri.scheme == "content") {
            context.contentResolver.getType(uri)?.takeIf { it.startsWith("image/") }?.let { return it }
        }
        return when {
            imageUri.endsWith(".png", ignoreCase = true) -> "image/png"
            imageUri.endsWith(".webp", ignoreCase = true) -> "image/webp"
            else -> "image/jpeg"
        }
    }

    private fun detectImageMimeType(data: ByteArray): String? =
        when {
            data.size >= 8 &&
                data[0] == 0x89.toByte() &&
                data[1] == 0x50.toByte() &&
                data[2] == 0x4e.toByte() &&
                data[3] == 0x47.toByte() -> "image/png"
            data.size >= 12 &&
                data[0] == 0x52.toByte() &&
                data[1] == 0x49.toByte() &&
                data[2] == 0x46.toByte() &&
                data[3] == 0x46.toByte() &&
                data[8] == 0x57.toByte() &&
                data[9] == 0x45.toByte() &&
                data[10] == 0x42.toByte() &&
                data[11] == 0x50.toByte() -> "image/webp"
            data.size >= 2 &&
                data[0] == 0xff.toByte() &&
                data[1] == 0xd8.toByte() -> "image/jpeg"
            else -> null
        }

    private data class UploadUrl(val url: String)

    private suspend fun createUploadUrl(storageKey: String, contentType: String, byteLength: Long, sha256: String): UploadUrl {
        val body = JSONObject()
            .put("storageKey", storageKey)
            .put("contentType", contentType)
            .put("byteLength", byteLength)
            .put("sha256", sha256)
            .toString()
        val root = JSONObject(post("/v1/assets/upload-url", body))
        return UploadUrl(root.getString("url"))
    }

    private suspend fun downloadBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            if (connection.responseCode !in 200..299) {
                error("Cover download failed: HTTP ${connection.responseCode} ($url)")
            }
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun uploadBytes(url: String, data: ByteArray, contentType: String) = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Content-Type", contentType)
            connection.outputStream.use { it.write(data) }
            if (connection.responseCode !in 200..299) {
                error("Cover upload failed: HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(data)
            .joinToString("") { "%02x".format(it) }

    private suspend fun request(method: String, path: String, body: String? = null, token: String? = null): String = withContext(Dispatchers.IO) {
        val endpoint = "$method $path"
        val connection = URL(BuildConfig.AUDIXA_API_BASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (connection.responseCode !in 200..299) {
                error("$endpoint failed: HTTP ${connection.responseCode}: $text")
            }
            text
        } catch (error: IOException) {
            throw IOException("$endpoint failed: ${error.message ?: error.javaClass.simpleName}", error)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun buildWorkContract(workId: String): Work {
        val work = dao.getWork(workId) ?: error("Work not found: $workId")
        val creators = dao.getWorkCreators(workId).map {
            Creator(it.id, it.name)
        }
        val tracks = dao.getTracks(workId)
        val assets = dao.getAssets(workId)
        return Work(
            id = work.id,
            title = work.title,
            originalTitle = work.originalTitle,
            kind = work.kind,
            creators = creators,
            tracks = tracks.map {
                Track(
                    id = it.id,
                    index = it.trackIndex,
                    title = it.title,
                    durationMs = it.durationMs,
                    audioAssetId = it.audioAssetId,
                    spokenLanguage = it.spokenLanguage,
                    contentTags = it.contentTags.split(",").map(String::trim).filter(String::isNotBlank)
                )
            },
            assets = assets.map {
                Asset(
                    id = it.id,
                    kind = it.kind,
                    storageKey = it.storageKey,
                    sha256 = it.sha256,
                    mimeType = it.mimeType,
                    byteLength = it.byteLength
                )
            },
            tags = work.tags.split(",").map(String::trim).filter(String::isNotBlank),
            createdAt = work.createdAt,
            updatedAt = work.updatedAt
        )
    }

    private fun serializeWork(work: Work): String =
        JSONObject()
            .put("id", work.id)
            .put("title", work.title)
            .put("originalTitle", work.originalTitle)
            .put("kind", work.kind)
            .put("creators", JSONArray(work.creators.map { creator ->
                JSONObject()
                    .put("id", creator.id)
                    .put("name", creator.name)
            }))
            .put("tracks", JSONArray(work.tracks.map { track ->
                JSONObject()
                    .put("id", track.id)
                    .put("index", track.index)
                    .put("title", track.title)
                    .put("durationMs", track.durationMs)
                    .put("audioAssetId", track.audioAssetId)
                    .put("spokenLanguage", track.spokenLanguage)
                    .put("contentTags", JSONArray(track.contentTags))
            }))
            .put("assets", JSONArray(work.assets.map { asset ->
                JSONObject()
                    .put("id", asset.id)
                    .put("kind", asset.kind)
                    .put("storageKey", asset.storageKey)
                    .put("sha256", asset.sha256)
                    .put("mimeType", asset.mimeType)
                    .put("byteLength", asset.byteLength)
            }))
            .put("tags", JSONArray(work.tags))
            .put("createdAt", work.createdAt)
            .put("updatedAt", work.updatedAt)
            .toString()
}
