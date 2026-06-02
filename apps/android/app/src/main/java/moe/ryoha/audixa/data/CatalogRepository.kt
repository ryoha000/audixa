package moe.ryoha.audixa.data

import android.content.Context
import androidx.core.content.edit
import androidx.room.withTransaction
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import moe.ryoha.audixa.BuildConfig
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

    suspend fun getWorkSearchRows(): List<WorkSearchRow> {
        ensureDefaultSmartCollections()
        return dao.getWorkSearchRows()
    }

    suspend fun getTrackLibraryRows(): List<TrackLibraryRow> = dao.getTrackLibraryRows()

    suspend fun getCreatorLibraryRows(): List<CreatorLibraryRow> = dao.getCreatorLibraryRows()

    suspend fun getTracks(workId: String): List<TrackEntity> = dao.getTracks(workId)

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
        val current = dao.getPlaybackState(track.id)
        val state = current?.copy(
            positionMs = positionMs.coerceIn(0, track.durationMs.coerceAtLeast(0)),
            durationMs = track.durationMs,
            playCount = current.playCount + 1,
            lastPlayedAt = now
        ) ?: PlaybackStateEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = positionMs.coerceIn(0, track.durationMs.coerceAtLeast(0)),
            durationMs = track.durationMs,
            playCount = 1,
            lastPlayedAt = now,
            completedAt = null,
            favorite = false,
            skippedCount = 0,
            lastSkippedAt = null
        )
        database.withTransaction {
            dao.upsertPlaybackState(state)
            dao.insertPlaybackHistory(
                PlaybackHistoryEntity(
                    trackId = track.id,
                    workId = track.workId,
                    playedAt = now,
                    positionMs = state.positionMs,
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
        val current = dao.getPlaybackState(track.id)
        val state = current?.copy(
            positionMs = clamped,
            durationMs = track.durationMs,
            completedAt = if (completed) now else current.completedAt
        ) ?: PlaybackStateEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = clamped,
            durationMs = track.durationMs,
            playCount = 0,
            lastPlayedAt = null,
            completedAt = if (completed) now else null,
            favorite = false,
            skippedCount = 0,
            lastSkippedAt = null
        )
        database.withTransaction {
            dao.upsertPlaybackState(state)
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
        val current = dao.getPlaybackState(track.id)
        val nextFavorite = current?.favorite != true
        val state = current?.copy(favorite = nextFavorite) ?: PlaybackStateEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = 0,
            durationMs = track.durationMs,
            playCount = 0,
            lastPlayedAt = null,
            completedAt = null,
            favorite = nextFavorite,
            skippedCount = 0,
            lastSkippedAt = null
        )
        dao.upsertPlaybackState(state)
        return nextFavorite
    }

    suspend fun recordSkip(track: TrackEntity, positionMs: Long) {
        val now = System.currentTimeMillis()
        val current = dao.getPlaybackState(track.id)
        val state = current?.copy(
            positionMs = positionMs.coerceAtLeast(0),
            durationMs = track.durationMs,
            skippedCount = current.skippedCount + 1,
            lastSkippedAt = now
        ) ?: PlaybackStateEntity(
            trackId = track.id,
            workId = track.workId,
            positionMs = positionMs.coerceAtLeast(0),
            durationMs = track.durationMs,
            playCount = 0,
            lastPlayedAt = null,
            completedAt = null,
            favorite = false,
            skippedCount = 1,
            lastSkippedAt = now
        )
        database.withTransaction {
            dao.upsertPlaybackState(state)
            dao.insertPlaybackHistory(
                PlaybackHistoryEntity(
                    trackId = track.id,
                    workId = track.workId,
                    playedAt = now,
                    positionMs = state.positionMs,
                    durationMs = track.durationMs,
                    event = "skip"
                )
            )
        }
    }

    suspend fun addBookmark(track: TrackEntity, positionMs: Long, memo: String) {
        dao.insertBookmark(
            BookmarkEntity(
                trackId = track.id,
                workId = track.workId,
                positionMs = positionMs.coerceAtLeast(0),
                memo = memo.ifBlank { "Bookmark" },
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

    private suspend fun ensureDefaultSmartCollections() {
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

    private fun request(method: String, path: String, body: String? = null, token: String? = null): String {
        val connection = URL(BuildConfig.AUDIXA_API_BASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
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

        try {
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (connection.responseCode !in 200..299) {
                error("HTTP ${connection.responseCode}: $text")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }
}
