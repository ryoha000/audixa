package moe.ryoha.audixa.data

import android.content.Context
import androidx.core.content.edit
import java.io.File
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
            ensureDeviceToken()
            val manifest = CatalogJson.parseManifest(get("/v1/library/manifest"))
            val works = manifest.works.map { entry ->
                CatalogJson.parseWork(get("/v1/works/${entry.id}"))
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

    suspend fun getTracks(workId: String): List<TrackEntity> = dao.getTracks(workId)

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

        val signedUrl = CatalogJson.parseSignedUrl(get("/v1/assets/$assetId/download-url"))
        val target = File(context.filesDir, "assets/${asset.storageKey}").also {
            it.parentFile?.mkdirs()
        }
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
