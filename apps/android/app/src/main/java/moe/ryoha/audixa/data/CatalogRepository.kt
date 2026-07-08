package moe.ryoha.audixa.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.room.withTransaction
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.ryoha.audixa.BuildConfig
import moe.ryoha.audixa.sonos.SonosAudioCompatibility
import org.json.JSONArray
import org.json.JSONObject

data class CatalogSyncWorkProgress(
    val workId: String,
    val title: String,
    val totalTracks: Int,
    val completedTracks: Int,
    val totalBytes: Long,
    val completedBytes: Long,
    val progress: Float
)

data class CatalogSyncProgress(
    val completedAssets: Int,
    val totalAssets: Int,
    val completedBytes: Long,
    val totalBytes: Long,
    val works: List<CatalogSyncWorkProgress>,
    val phase: String? = null,
    val phaseProgress: Float? = null,
    val activeAssetName: String? = null
) {
    val progress: Float =
        if (totalBytes > 0L) {
            (completedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else if (totalAssets > 0) {
            (completedAssets.toFloat() / totalAssets.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
}

data class WorkAssetDownloadStatus(
    val isStoreDerived: Boolean,
    val audioAssetCount: Int,
    val downloadedAudioAssetCount: Int,
    val totalAudioBytes: Long,
    val downloadedAudioBytes: Long
) {
    val isAudioDownloaded: Boolean =
        audioAssetCount > 0 && downloadedAudioAssetCount >= audioAssetCount

    val progress: Float =
        if (totalAudioBytes > 0L) {
            (downloadedAudioBytes.toDouble() / totalAudioBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else if (audioAssetCount > 0) {
            (downloadedAudioAssetCount.toFloat() / audioAssetCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
    }
}

private data class GoogleOpenIdAccount(
    val subject: String,
    val email: String?
)

class CatalogRepository(
    private val context: Context,
    private val database: AudixaDatabase = AudixaDatabase.get(context)
) {
    private val prefs = context.getSharedPreferences("audixa_device", Context.MODE_PRIVATE)
    private val dao = database.catalogDao()
    private val supportedCoverExtensions = setOf("jpg", "png", "webp")
    private val driveFormatVersionFolderName = "v1"
    private val driveKeyFileName = "key.bin"
    private val driveObjectsFolderName = "objects"
    private val driveTransferConcurrency = 5
    private val driveMetadataLock = Any()
    private val explicitDownloadSourceKinds = setOf("dlsite", "dmm")
    private val sonosCompatibleAudioDirectory: File by lazy { File(context.cacheDir, "sonos-compatible-audio") }
    private val googleDriveScopes = listOf(
        "openid",
        "email",
        "profile",
        "https://www.googleapis.com/auth/drive.file",
        "https://www.googleapis.com/auth/drive.readonly"
    )
    private var cachedDriveKey: ByteArray? = null

    suspend fun sync(onProgress: (CatalogSyncProgress) -> Unit = {}): SyncStateEntity {
        val startedAt = System.currentTimeMillis()
        dao.upsertSyncState(
            (dao.getSyncState() ?: SyncStateEntity()).copy(
                lastSyncStartedAt = startedAt,
                lastError = null
            )
        )

        return try {
            ensureDeviceToken()
            var lastSeq = dao.getSyncState()?.lastSeq ?: 0
            val shouldDownloadChangedAudioAssets = lastSeq > 0
            val changedAudioAssetIds = mutableSetOf<String>()
            while (true) {
                val response = CatalogJson.parseSyncChanges(get("/v1/sync/changes?since=$lastSeq"))
                if (response.changes.isEmpty() || response.latestSeq <= lastSeq) {
                    break
                }
                if (shouldDownloadChangedAudioAssets) {
                    changedAudioAssetIds += response.entities.assets
                        .filter { it.kind == "audio" }
                        .map { it.id }
                }
                database.applySyncChanges(response, startedAt)
                lastSeq = response.latestSeq
            }
            val syncWarning = downloadAutomaticallySyncedAssets(onProgress, changedAudioAssetIds)
            val completed = (dao.getSyncState() ?: SyncStateEntity()).copy(
                lastSyncFinishedAt = System.currentTimeMillis(),
                lastError = syncWarning
            )
            dao.upsertSyncState(completed)
            completed
        } catch (error: CancellationException) {
            throw error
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

    suspend fun getWork(workId: String): WorkEntity? = dao.getWork(workId)

    fun observeSyncState(): Flow<SyncStateEntity?> = dao.observeSyncState()

    fun observeWorkSearchRows(): Flow<List<WorkSearchRow>> = dao.observeWorkSearchRows()

    fun observeTrackLibraryRows(): Flow<List<TrackLibraryRow>> = dao.observeTrackLibraryRows()

    fun observeCreatorLibraryRows(): Flow<List<CreatorLibraryRow>> = dao.observeCreatorLibraryRows()

    fun observeSmartCollections(): Flow<List<SmartCollectionEntity>> = dao.observeSmartCollections()

    fun observeCreatorWorkRows(creatorId: String): Flow<List<WorkSearchRow>> = dao.observeCreatorWorkRows(creatorId)

    fun observeCreatorTrackRows(creatorId: String): Flow<List<TrackLibraryRow>> = dao.observeCreatorTrackRows(creatorId)

    fun observeWorkCreators(workId: String): Flow<List<CreatorEntity>> = dao.observeWorkCreators(workId)

    fun observeTracks(workId: String): Flow<List<TrackEntity>> = dao.observeTracks(workId)

    fun observeAssets(workId: String): Flow<List<AssetEntity>> = dao.observeAssets(workId)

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
        return CatalogJson.parseMetadataSearchResult(post("/v1/metadata/search", body, authorized = false)).candidates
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
        val preparedCover = coverImageUri?.takeIf { it.isNotBlank() }?.let {
            prepareCoverAsset(
                workId = workId,
                title = title.trim().ifBlank { current.title },
                coverImageUri = it
            )
        }
        val next = current.copy(
            title = title.trim(),
            kind = kind,
            creators = creators,
            tags = tags.map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            tracks = current.tracks.map { track ->
                track.copy(title = trackTitles[track.id]?.trim()?.takeIf { it.isNotBlank() } ?: track.title)
            },
            assets = preparedCover?.let { cover ->
                current.assets.filter { it.kind != "cover_image" } + cover.asset
            } ?: current.assets,
            updatedAt = now
        )
        try {
            put("/v1/works/$workId", serializeWork(next))
            database.replaceWork(next)
            preparedCover?.let { cover ->
                installPreparedCover(workId, cover)
            }
        } finally {
            preparedCover?.temporaryFile?.delete()
        }
    }

    private data class PreparedCoverAsset(
        val asset: Asset,
        val temporaryFile: File
    )

    private suspend fun prepareCoverAsset(
        workId: String,
        title: String,
        coverImageUri: String
    ): PreparedCoverAsset {
        val accessToken = getGoogleDriveAccessToken()
        return withContext(Dispatchers.IO) {
            val coverEditDirectory = File(context.cacheDir, "cover-edit").also { it.mkdirs() }
            val temporaryRawFile = File(coverEditDirectory, "$workId-${System.nanoTime()}.tmp")
            val detectedContentType = copyCoverSourceToFile(coverImageUri, temporaryRawFile)
            val extension = coverExtension(coverImageUri, detectedContentType)
            val fileName = "front.$extension"
            val temporaryFile = File(coverEditDirectory, "${temporaryRawFile.nameWithoutExtension}.$extension")
            if (temporaryRawFile != temporaryFile) {
                temporaryRawFile.copyTo(temporaryFile, overwrite = true)
                temporaryRawFile.delete()
            }
            if (temporaryFile.length() <= 0L) {
                temporaryFile.delete()
                error("カバー画像を読み込めませんでした。")
            }

            val assetId = "asset_${normalizeId("${workId}_cover_image_${System.nanoTime()}")}"
            val driveFileId = uploadCoverToDrive(
                accessToken = accessToken,
                assetId = assetId,
                file = temporaryFile
            )
            PreparedCoverAsset(
                asset = Asset(
                    id = assetId,
                    workId = workId,
                    trackId = null,
                    kind = "cover_image",
                    driveFileId = driveFileId,
                    fileName = fileName,
                    byteLength = temporaryFile.length()
                ),
                temporaryFile = temporaryFile
            )
        }
    }

    private suspend fun installPreparedCover(workId: String, cover: PreparedCoverAsset) = withContext(Dispatchers.IO) {
        val fileName = cover.asset.fileName ?: "front.jpg"
        val targetDirectory = File(context.filesDir, "assets/covers/$workId").also { it.mkdirs() }
        val installTemporaryFile = File(targetDirectory, ".$fileName.${System.nanoTime()}.tmp")
        val targetFile = File(targetDirectory, fileName)
        cover.temporaryFile.copyTo(installTemporaryFile, overwrite = true)
        workCoverFiles(workId).forEach { it.delete() }
        if (!installTemporaryFile.renameTo(targetFile)) {
            installTemporaryFile.copyTo(targetFile, overwrite = true)
            installTemporaryFile.delete()
        }
        val now = System.currentTimeMillis()
        dao.markAssetCached(cover.asset.id, targetFile.absolutePath, now, now)
    }

    private fun copyCoverSourceToFile(coverImageUri: String, target: File): String? {
        target.parentFile?.mkdirs()
        val uri = Uri.parse(coverImageUri)
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> copyHttpCoverToFile(coverImageUri, target)
            "content" -> {
                val contentType = context.contentResolver.getType(uri)
                context.contentResolver.openInputStream(uri)
                    ?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    ?: error("カバー画像を開けませんでした。")
                contentType
            }
            "file" -> {
                val source = File(uri.path ?: error("カバー画像のパスが不正です。"))
                source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                coverContentType(source.extension.lowercase())
            }
            else -> {
                val source = File(coverImageUri)
                source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                coverContentType(source.extension.lowercase())
            }
        }
    }

    private fun copyHttpCoverToFile(coverImageUri: String, target: File): String? {
        val connection = URL(coverImageUri).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Accept", "image/*")
        try {
            if (connection.responseCode !in 200..299) {
                error("カバー画像の取得に失敗しました: HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return connection.contentType
        } finally {
            connection.disconnect()
        }
    }

    private fun uploadCoverToDrive(
        accessToken: String,
        assetId: String,
        file: File
    ): String {
        val key = getOrCreateDriveKey(accessToken)
        val encryptedFile = File(context.cacheDir, "drive-encrypted/${System.nanoTime()}.adb").also {
            it.parentFile?.mkdirs()
        }
        try {
            file.inputStream().use { input ->
                encryptedFile.outputStream().use { output ->
                    EncryptedDriveBlobCodec.encrypt(input, output, key)
                }
            }
            return uploadEncryptedDriveObject(
                accessToken = accessToken,
                assetId = assetId,
                file = encryptedFile
            )
        } finally {
            encryptedFile.delete()
        }
    }

    private fun uploadEncryptedDriveObject(
        accessToken: String,
        assetId: String,
        file: File
    ): String {
        val objectFolderId = getDriveObjectFolder(accessToken, assetId)
        val boundary = "AudixaBoundary${System.nanoTime()}"
        val connection = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,size")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setChunkedStreamingMode(0)
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val metadata = JSONObject()
                .put("name", EncryptedDriveBlobCodec.createOpaqueObjectName())
                .put("parents", JSONArray(listOf(objectFolderId)))
                .toString()
            connection.outputStream.use { output ->
                output.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                output.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.write(metadata.toByteArray(Charsets.UTF_8))
                output.write("\r\n--$boundary\r\n".toByteArray(Charsets.UTF_8))
                output.write("Content-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
                file.inputStream().use { input -> input.copyTo(output) }
                output.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }
            val response = connection.readTextOrThrow("Google Drive upload")
            return JSONObject(response).getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun getOrCreateDriveKey(accessToken: String): ByteArray = synchronized(driveMetadataLock) {
        cachedDriveKey?.let { return@synchronized it }
        val versionFolderId = getDriveVersionFolder(accessToken)
        findDriveFile(accessToken, versionFolderId, driveKeyFileName)?.let { fileId ->
            return@synchronized readDriveKey(accessToken, fileId)
        }

        val key = EncryptedDriveBlobCodec.createKey()
        uploadDriveBytes(
            accessToken = accessToken,
            parentId = versionFolderId,
            fileName = driveKeyFileName,
            contentType = "application/octet-stream",
            bytes = key
        )
        cachedDriveKey = key
        key
    }

    private fun getExistingDriveKey(accessToken: String): ByteArray = synchronized(driveMetadataLock) {
        cachedDriveKey?.let { return@synchronized it }
        val versionFolderId = getDriveVersionFolder(accessToken)
        val fileId = findDriveFile(accessToken, versionFolderId, driveKeyFileName)
            ?: error("Audixa Drive key was not found: Audixa/$driveFormatVersionFolderName/$driveKeyFileName")
        readDriveKey(accessToken, fileId)
    }

    private fun readDriveKey(accessToken: String, fileId: String): ByteArray {
        val key = downloadDriveFileBytes(accessToken, fileId)
        EncryptedDriveBlobCodec.validateKey(key)
        cachedDriveKey = key
        return key
    }

    private fun getDriveObjectFolder(accessToken: String, assetId: String): String = synchronized(driveMetadataLock) {
        val versionFolderId = getDriveVersionFolder(accessToken)
        val objectsFolderId = getOrCreateDriveFolder(accessToken, versionFolderId, driveObjectsFolderName)
        val shard = objectShard(assetId)
        val firstShardFolderId = getOrCreateDriveFolder(accessToken, objectsFolderId, shard.substring(0, 2))
        getOrCreateDriveFolder(accessToken, firstShardFolderId, shard.substring(2, 4))
    }

    private fun getDriveVersionFolder(accessToken: String): String {
        val rootFolderId = getOrCreateDriveFolder(accessToken, "root", "Audixa")
        return getOrCreateDriveFolder(accessToken, rootFolderId, driveFormatVersionFolderName)
    }

    private fun findDriveFile(accessToken: String, parentId: String, fileName: String): String? {
        val query = "mimeType != 'application/vnd.google-apps.folder' and name = '${escapeDriveQuery(fileName)}' and '${escapeDriveQuery(parentId)}' in parents and trashed = false"
        val encodedQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "https://www.googleapis.com/drive/v3/files?q=$encodedQuery&fields=files(id,name)&pageSize=1"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            val files = JSONObject(connection.readTextOrThrow("Google Drive file lookup")).getJSONArray("files")
            return files.takeIf { it.length() > 0 }?.getJSONObject(0)?.getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadDriveFileBytes(accessToken: String, fileId: String): ByteArray {
        val encodedFileId = URLEncoder.encode(fileId, Charsets.UTF_8.name())
        val connection = URL("https://www.googleapis.com/drive/v3/files/$encodedFileId?alt=media").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            if (connection.responseCode !in 200..299) {
                error("Google Drive file download failed: HTTP ${connection.responseCode}")
            }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun uploadDriveBytes(
        accessToken: String,
        parentId: String,
        fileName: String,
        contentType: String,
        bytes: ByteArray
    ): String {
        val boundary = "AudixaBoundary${System.nanoTime()}"
        val connection = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,size")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            val metadata = JSONObject()
                .put("name", fileName)
                .put("parents", JSONArray(listOf(parentId)))
                .toString()
            connection.outputStream.use { output ->
                output.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                output.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.write(metadata.toByteArray(Charsets.UTF_8))
                output.write("\r\n--$boundary\r\n".toByteArray(Charsets.UTF_8))
                output.write("Content-Type: $contentType\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.write(bytes)
                output.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }
            return JSONObject(connection.readTextOrThrow("Google Drive file upload")).getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun getOrCreateDriveFolder(accessToken: String, parentId: String, folderName: String): String {
        findDriveFolder(accessToken, parentId, folderName)?.let { return it }
        val connection = URL("https://www.googleapis.com/drive/v3/files?fields=id")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val body = JSONObject()
                .put("name", folderName)
                .put("mimeType", "application/vnd.google-apps.folder")
                .put("parents", JSONArray(listOf(parentId)))
                .toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            return JSONObject(connection.readTextOrThrow("Google Drive folder create")).getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun findDriveFolder(accessToken: String, parentId: String, folderName: String): String? {
        val query = "mimeType = 'application/vnd.google-apps.folder' and name = '${escapeDriveQuery(folderName)}' and '${escapeDriveQuery(parentId)}' in parents and trashed = false"
        val encodedQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "https://www.googleapis.com/drive/v3/files?q=$encodedQuery&fields=files(id,name)&pageSize=1"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            val files = JSONObject(connection.readTextOrThrow("Google Drive folder lookup")).getJSONArray("files")
            return files.takeIf { it.length() > 0 }?.getJSONObject(0)?.getString("id")
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.readTextOrThrow(label: String): String {
        val text = (if (responseCode in 200..299) inputStream else errorStream)
            ?.bufferedReader()
            ?.use { it.readText() }
            .orEmpty()
        if (responseCode !in 200..299) {
            error("$label failed: HTTP $responseCode: $text")
        }
        return text
    }

    private fun workCoverFiles(workId: String): List<File> =
        supportedCoverExtensions.map { extension -> File(context.filesDir, "assets/covers/$workId/front.$extension") }

    private fun coverExtension(coverImageUri: String, contentType: String?): String {
        extensionForContentType(contentType)?.let { return it }
        val fromUri = Uri.parse(coverImageUri).lastPathSegment
            ?.substringBefore('?')
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
        return fromUri?.takeIf { it in supportedCoverExtensions } ?: "jpg"
    }

    private fun extensionForContentType(contentType: String?): String? =
        when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> null
        }

    private fun coverContentType(extension: String): String =
        when (extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }

    private fun escapeDriveQuery(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'")

    private fun objectShard(assetId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(assetId.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun normalizeId(value: String): String {
        val normalized = buildString(value.length) {
            value.lowercase().forEach { character ->
                append(
                    when (character) {
                        in 'a'..'z', in '0'..'9' -> character
                        else -> '_'
                    }
                )
            }
        }.trim('_').replace(Regex("_+"), "_")
        return normalized.ifBlank { System.nanoTime().toString() }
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

    suspend fun getWorkAssetDownloadStatus(workId: String): WorkAssetDownloadStatus {
        val work = dao.getWork(workId) ?: error("Work not found: $workId")
        return workAssetDownloadStatus(work, dao.getAssets(workId))
    }

    fun workAssetDownloadStatus(work: WorkEntity, assets: List<AssetEntity>): WorkAssetDownloadStatus {
        val audioAssets = assets.filter { it.kind == "audio" }
        var downloadedAudioAssetCount = 0
        var downloadedAudioBytes = 0L
        for (asset in audioAssets) {
            val cached = resolvedCachedFile(asset)
            if (cached != null) {
                downloadedAudioAssetCount += 1
                downloadedAudioBytes += asset.byteLength.coerceAtLeast(cached.length())
            }
        }
        return WorkAssetDownloadStatus(
            isStoreDerived = work.requiresExplicitAssetDownload(),
            audioAssetCount = audioAssets.size,
            downloadedAudioAssetCount = downloadedAudioAssetCount,
            totalAudioBytes = audioAssets.sumOf { it.byteLength.coerceAtLeast(0L) },
            downloadedAudioBytes = downloadedAudioBytes
        )
    }

    suspend fun downloadWorkAssets(workId: String, onProgress: (CatalogSyncProgress) -> Unit = {}) {
        val work = dao.getWork(workId) ?: error("Work not found: $workId")
        val assets = dao.getAssets(workId).filter { it.kind == "audio" || it.kind == "cover_image" }
        if (assets.none { it.kind == "audio" }) {
            error("このワークにはダウンロードできる音声アセットがありません: $workId")
        }
        ensureDeviceToken()
        val accessToken = getGoogleDriveAccessToken()
        downloadAssets(
            assets = assets,
            works = mapOf(work.id to work),
            accessToken = accessToken,
            onProgress = onProgress
        )
    }

    suspend fun downloadAsset(assetId: String): File {
        val asset = dao.getAsset(assetId) ?: error("Asset not found: $assetId")
        asset.localPath?.let { path ->
            val cached = File(path)
            if (cached.exists()) {
                dao.markAssetCached(asset.id, cached.absolutePath, asset.cachedAt ?: System.currentTimeMillis(), System.currentTimeMillis())
                prepareSonosCompatibleAudio(asset, cached)
                return cached
            }
        }
        ensureDeviceToken()
        return downloadAsset(asset, getGoogleDriveAccessToken())
    }

    private suspend fun downloadAsset(
        asset: AssetEntity,
        accessToken: String,
        onBytesDownloaded: (Long) -> Unit = {},
        onCompatibilityProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File {
        asset.localPath?.let { path ->
            val cached = File(path)
            if (cached.exists()) {
                dao.markAssetCached(asset.id, cached.absolutePath, asset.cachedAt ?: System.currentTimeMillis(), System.currentTimeMillis())
                prepareSonosCompatibleAudio(asset, cached, onCompatibilityProgress)
                return cached
            }
        }

        val target = targetFileFor(asset).also {
            it.parentFile?.mkdirs()
        }
        if (target.isReusableCachedFile(asset)) {
            val now = System.currentTimeMillis()
            dao.markAssetCached(asset.id, target.absolutePath, asset.cachedAt ?: now, now)
            prepareSonosCompatibleAudio(asset, target, onCompatibilityProgress)
            return target
        }
        withContext(Dispatchers.IO) {
            val encryptedDownload = File(target.parentFile, ".${asset.id}.${System.nanoTime()}.drive")
            val installTemporaryFile = File(target.parentFile, ".${asset.id}.${System.nanoTime()}.tmp")
            val encodedFileId = java.net.URLEncoder.encode(asset.driveFileId, Charsets.UTF_8.name())
            val connection = URL("https://www.googleapis.com/drive/v3/files/$encodedFileId?alt=media").openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            try {
                if (connection.responseCode !in 200..299) {
                    error("Asset download failed: HTTP ${connection.responseCode} (${asset.kind} ${asset.id}, file=${asset.fileName ?: "-"}, driveFileId=${asset.driveFileId})")
                }
                connection.inputStream.use { input ->
                    encryptedDownload.outputStream().use { output ->
                        val buffer = ByteArray(512 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            onBytesDownloaded(read.toLong())
                        }
                    }
                }
                encryptedDownload.inputStream().use { probe ->
                    if (EncryptedDriveBlobCodec.hasMagic(probe)) {
                        val key = getExistingDriveKey(accessToken)
                        encryptedDownload.inputStream().use { encryptedInput ->
                            installTemporaryFile.outputStream().use { output ->
                                EncryptedDriveBlobCodec.decrypt(encryptedInput, output, key)
                            }
                        }
                    } else {
                        encryptedDownload.copyTo(installTemporaryFile, overwrite = true)
                    }
                }
                if (target.exists() && !target.delete()) {
                    error("既存のキャッシュファイルを置き換えられませんでした: ${target.absolutePath}")
                }
                if (!installTemporaryFile.renameTo(target)) {
                    installTemporaryFile.copyTo(target, overwrite = true)
                    installTemporaryFile.delete()
                }
            } finally {
                connection.disconnect()
                encryptedDownload.delete()
                installTemporaryFile.delete()
            }
        }

        val now = System.currentTimeMillis()
        dao.markAssetCached(asset.id, target.absolutePath, now, now)
        prepareSonosCompatibleAudio(asset, target, onCompatibilityProgress)
        return target
    }

    private suspend fun downloadAutomaticallySyncedAssets(
        onProgress: (CatalogSyncProgress) -> Unit,
        changedAudioAssetIds: Set<String>
    ): String? {
        val works = dao.getWorks().associateBy { it.id }
        val allAssets = dao.getAllAssets()
        val coverAssets = allAssets.filter { it.kind == "cover_image" }
        val changedAudioAssets = if (changedAudioAssetIds.isEmpty()) {
            emptyList()
        } else {
            allAssets.filter { asset ->
                asset.kind == "audio" &&
                    asset.id in changedAudioAssetIds &&
                    works[asset.workId]?.requiresExplicitAssetDownload() != true
            }
        }
        if (coverAssets.isEmpty() && changedAudioAssets.isEmpty()) {
            onProgress(CatalogSyncProgress(0, 0, 0L, 0L, emptyList()))
            return null
        }
        ensureDeviceToken()
        val accessToken = getGoogleDriveAccessToken()
        val coverFailures = mutableListOf<String>()
        if (coverAssets.isNotEmpty()) {
            coverFailures += downloadAssets(
                assets = coverAssets,
                works = works,
                accessToken = accessToken,
                onProgress = onProgress,
                continueOnAssetError = true
            )
        }
        if (changedAudioAssets.isNotEmpty()) {
            downloadAssets(changedAudioAssets, works, accessToken, onProgress)
        }
        return if (coverFailures.isEmpty()) {
            null
        } else {
            "一部のカバー画像を同期できませんでした: ${coverFailures.first()}${if (coverFailures.size > 1) " ほか${coverFailures.size - 1}件" else ""}"
        }
    }

    private suspend fun downloadAssets(
        assets: List<AssetEntity>,
        works: Map<String, WorkEntity>,
        accessToken: String,
        onProgress: (CatalogSyncProgress) -> Unit,
        continueOnAssetError: Boolean = false
    ): List<String> {
        val progressByAsset = assets.associate { asset ->
            val cached = resolvedCachedFile(asset)
            asset.id to (cached?.length()?.takeIf { it > 0L } ?: 0L)
        }.toMutableMap()
        val failures = mutableListOf<String>()
        val progressLock = Any()

        fun reportLocked(
            phase: String? = null,
            phaseProgress: Float? = null,
            activeAssetName: String? = null
        ) {
            val completedBytes = progressByAsset.values.sum()
            val completedAssets = assets.count { asset ->
                val completed = progressByAsset[asset.id] ?: 0L
                completed >= asset.byteLength.coerceAtLeast(1L)
            }
            val workProgress = assets
                .groupBy { it.workId }
                .mapNotNull { (workId, workAssets) ->
                    val work = works[workId] ?: return@mapNotNull null
                    val audioAssets = workAssets.filter { it.kind == "audio" }
                    val totalTracks = audioAssets.size.coerceAtLeast(work.trackCount).coerceAtLeast(1)
                    val completedTracks = audioAssets.count { asset ->
                        val completed = progressByAsset[asset.id] ?: 0L
                        completed >= asset.byteLength.coerceAtLeast(1L)
                    }.coerceIn(0, totalTracks)
                    val totalBytes = workAssets.sumOf { it.byteLength.coerceAtLeast(0L) }.coerceAtLeast(1L)
                    val completedWorkBytes = workAssets.sumOf { asset -> (progressByAsset[asset.id] ?: 0L).coerceAtMost(asset.byteLength.coerceAtLeast(0L)) }
                    CatalogSyncWorkProgress(
                        workId = workId,
                        title = work.title,
                        totalTracks = totalTracks,
                        completedTracks = completedTracks,
                        totalBytes = totalBytes,
                        completedBytes = completedWorkBytes,
                        progress = (completedWorkBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                    )
                }
                .sortedWith(compareBy<CatalogSyncWorkProgress> { it.progress >= 1f }.thenByDescending { it.totalBytes })

            onProgress(
                CatalogSyncProgress(
                    completedAssets = completedAssets,
                    totalAssets = assets.size,
                    completedBytes = completedBytes,
                    totalBytes = assets.sumOf { it.byteLength.coerceAtLeast(0L) },
                    works = workProgress,
                    phase = phase,
                    phaseProgress = phaseProgress,
                    activeAssetName = activeAssetName
                )
            )
        }

        fun report() {
            synchronized(progressLock) {
                reportLocked()
            }
        }

        fun reportCompatibilityProgress(asset: AssetEntity, convertedBytes: Long, totalBytes: Long) {
            synchronized(progressLock) {
                reportLocked(
                    phase = "Sonos用音源を準備中",
                    phaseProgress = if (totalBytes > 0L) {
                        (convertedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                    } else {
                        null
                    },
                    activeAssetName = asset.fileName ?: asset.id
                )
            }
        }

        report()
        val pendingAssets = mutableListOf<AssetEntity>()
        for (asset in assets) {
            val cached = resolvedCachedFile(asset)
            if (cached != null) {
                val now = System.currentTimeMillis()
                dao.markAssetCached(asset.id, cached.absolutePath, asset.cachedAt ?: now, now)
                prepareSonosCompatibleAudio(asset, cached) { convertedBytes, totalBytes ->
                    reportCompatibilityProgress(asset, convertedBytes, totalBytes)
                }
                synchronized(progressLock) {
                    progressByAsset[asset.id] = asset.byteLength.coerceAtLeast(cached.length())
                    reportLocked()
                }
                continue
            }

            pendingAssets += asset
        }

        val transferSemaphore = Semaphore(driveTransferConcurrency)
        coroutineScope {
            pendingAssets.map { asset ->
                async {
                    transferSemaphore.withPermit {
                        var downloadedBytes = 0L
                        try {
                            downloadAsset(
                                asset = asset,
                                accessToken = accessToken,
                                onBytesDownloaded = { bytes ->
                                    downloadedBytes += bytes
                                    synchronized(progressLock) {
                                        progressByAsset[asset.id] = downloadedBytes.coerceAtMost(asset.byteLength.coerceAtLeast(downloadedBytes))
                                        reportLocked()
                                    }
                                },
                                onCompatibilityProgress = { convertedBytes, totalBytes ->
                                    reportCompatibilityProgress(asset, convertedBytes, totalBytes)
                                }
                            )
                            synchronized(progressLock) {
                                progressByAsset[asset.id] = asset.byteLength.coerceAtLeast(downloadedBytes)
                                reportLocked()
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            if (!continueOnAssetError) throw error
                            synchronized(progressLock) {
                                failures += error.message ?: "Asset download failed: ${asset.id}"
                                progressByAsset[asset.id] = asset.byteLength.coerceAtLeast(1L)
                                reportLocked()
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        return failures
    }

    private fun WorkEntity.requiresExplicitAssetDownload(): Boolean =
        sourceKind.lowercase() in explicitDownloadSourceKinds

    private fun resolvedCachedFile(asset: AssetEntity): File? {
        asset.localPath?.let { path ->
            val file = File(path)
            if (file.isCompleteCachedFile(asset)) return file
        }
        val target = targetFileFor(asset)
        return target.takeIf { it.isReusableCachedFile(asset) }
    }

    private fun File.isCompleteCachedFile(asset: AssetEntity): Boolean =
        exists() && length() > 0L && (asset.byteLength <= 0L || length() >= asset.byteLength)

    private fun File.isReusableCachedFile(asset: AssetEntity): Boolean =
        isCompleteCachedFile(asset) &&
            (asset.kind != "cover_image" || asset.localPath?.let { File(it).absolutePath == absolutePath } == true)

    private fun targetFileFor(asset: AssetEntity): File =
        if (asset.kind == "cover_image") {
            File(context.filesDir, "assets/covers/${asset.workId}/front.${coverExtension(asset.fileName)}")
        } else {
            File(context.filesDir, "assets/${asset.id}/${asset.fileName ?: asset.id}")
        }

    private suspend fun prepareSonosCompatibleAudio(
        asset: AssetEntity,
        file: File,
        onCompatibilityProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        if (asset.kind != "audio") return
        withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            SonosAudioCompatibility.prepare(
                file = file,
                cacheDirectory = sonosCompatibleAudioDirectory,
                onProgress = onCompatibilityProgress,
                checkCancelled = { coroutineContext.ensureActive() }
            )
        }
    }

    private fun coverExtension(fileName: String?): String =
        when (fileName?.substringAfterLast('.', missingDelimiterValue = "")?.lowercase()) {
            "jpeg", "jpg" -> "jpg"
            "png" -> "png"
            "webp" -> "webp"
            else -> "jpg"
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
        if (sonosCompatibleAudioDirectory.exists()) {
            sonosCompatibleAudioDirectory.walkBottomUp().forEach { file ->
                if (file.isFile) clearedBytes += file.length()
                if (file != sonosCompatibleAudioDirectory) file.delete()
            }
        }
        return clearedBytes
    }

    private suspend fun ensureDeviceToken(): String {
        val googleAccessToken = getGoogleDriveAccessToken()
        val googleAccount = getGoogleOpenIdAccount(googleAccessToken)
        val savedToken = prefs.getString("deviceToken", null)
        val savedAccountId = prefs.getString("accountId", null)
        if (!savedToken.isNullOrBlank() && savedAccountId == googleAccount.subject) {
            return savedToken
        }
        if (!savedToken.isNullOrBlank() && (savedAccountId.isNullOrBlank() || savedAccountId != googleAccount.subject)) {
            clearLocalCatalogForAccountChange()
        }
        clearSavedDeviceRegistration()
        val body = JSONObject()
            .put("deviceName", android.os.Build.MODEL ?: "Android")
            .put("platform", "android")
            .put("googleAccessToken", googleAccessToken)
            .toString()
        val registration = CatalogJson.parseDeviceRegistration(post("/v1/devices/register", body, authorized = false))
        val token = registration.deviceToken ?: error("Device registration did not return a token.")
        val accountId = registration.accountId ?: error("Device registration did not return a Google account id.")
        if (accountId != googleAccount.subject) {
            error("Device registration returned a different Google account id.")
        }
        prefs.edit {
            putString("deviceId", registration.deviceId)
            putString("deviceToken", token)
            putString("accountId", accountId)
        }
        return token
    }

    private suspend fun clearLocalCatalogForAccountChange() {
        clearCachedAssets()
        database.withTransaction {
            dao.clearSyncState()
            dao.clearWorks()
            dao.clearCreators()
        }
    }

    private fun clearSavedDeviceRegistration() {
        prefs.edit {
            remove("deviceId")
            remove("deviceToken")
            remove("accountId")
        }
    }

    suspend fun ensureDefaultSmartCollections() {
        if (dao.getSmartCollections().isNotEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertSmartCollections(
            listOf(
                SmartCollectionEntity("recent", "最近追加", "recent", now),
                SmartCollectionEntity("unplayed", "未再生", "unplayed", now + 1),
                SmartCollectionEntity("in_progress", "途中まで", "in_progress", now + 2),
                SmartCollectionEntity("frequent", "よく聴く", "frequent", now + 3),
                SmartCollectionEntity("favorite", "お気に入り", "favorite", now + 4)
            )
        )
    }

    private suspend fun getGoogleDriveAccessToken(): String = withContext(Dispatchers.IO) {
        val account = GoogleSignIn.getLastSignedInAccount(context)
            ?: error("Google Drive is not connected.")
        val androidAccount = account.account ?: error("Google account is not available.")
        GoogleAuthUtil.getToken(context, androidAccount, "oauth2:${googleDriveScopes.joinToString(" ")}")
    }

    private suspend fun getGoogleOpenIdAccount(accessToken: String): GoogleOpenIdAccount = withContext(Dispatchers.IO) {
        val connection = URL("https://openidconnect.googleapis.com/v1/userinfo").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            val text = (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (connection.responseCode !in 200..299) {
                error("Google account info failed: HTTP ${connection.responseCode} $text")
            }
            val root = JSONObject(text)
            GoogleOpenIdAccount(
                subject = root.optString("sub").takeIf { it.isNotBlank() } ?: error("Google account info did not include sub."),
                email = root.optString("email").takeIf { it.isNotBlank() }
            )
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun get(path: String): String {
        val token = ensureDeviceToken()
        return try {
            request("GET", path, token = token)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("HTTP 401") != true) throw error
            clearSavedDeviceRegistration()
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
            clearSavedDeviceRegistration()
            request("POST", path, body = body, token = ensureDeviceToken())
        }
    }

    private suspend fun put(path: String, body: String): String {
        val token = ensureDeviceToken()
        return try {
            request("PUT", path, body = body, token = token)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("HTTP 401") != true) throw error
            clearSavedDeviceRegistration()
            request("PUT", path, body = body, token = ensureDeviceToken())
        }
    }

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
                    discNumber = it.discNumber,
                    trackNumber = it.trackIndex,
                    title = it.title,
                    durationMs = it.durationMs,
                    audioAssetId = it.audioAssetId
                )
            },
            assets = assets.map {
                Asset(
                    id = it.id,
                    workId = it.workId,
                    trackId = it.trackId,
                    kind = it.kind,
                    driveFileId = it.driveFileId,
                    fileName = it.fileName,
                    byteLength = it.byteLength
                )
            },
            tags = work.tags.split(",").map(String::trim).filter(String::isNotBlank),
            sourceKind = work.sourceKind,
            releaseYear = work.releaseYear,
            importedAt = work.importedAt,
            updatedAt = work.updatedAt
        )
    }

    private fun serializeWork(work: Work): String =
        JSONObject()
            .put("id", work.id)
            .put("title", work.title)
            .put("originalTitle", work.originalTitle)
            .put("kind", work.kind)
            .put("sourceKind", work.sourceKind)
            .put("releaseYear", work.releaseYear)
            .put("creators", JSONArray(work.creators.map { creator ->
                JSONObject()
                    .put("id", creator.id)
                    .put("name", creator.name)
                    .put("sortName", creator.sortName)
            }))
            .put("tracks", JSONArray(work.tracks.map { track ->
                JSONObject()
                    .put("id", track.id)
                    .put("discNumber", track.discNumber)
                    .put("trackNumber", track.trackNumber)
                    .put("title", track.title)
                    .put("durationMs", track.durationMs)
                    .put("audioAssetId", track.audioAssetId)
            }))
            .put("assets", JSONArray(work.assets.map { asset ->
                JSONObject()
                    .put("id", asset.id)
                    .put("workId", asset.workId)
                    .put("trackId", asset.trackId)
                    .put("kind", asset.kind)
                    .put("driveFileId", asset.driveFileId)
                    .put("fileName", asset.fileName)
                    .put("byteLength", asset.byteLength)
            }))
            .put("tags", JSONArray(work.tags))
            .put("importedAt", work.importedAt)
            .put("updatedAt", work.updatedAt)
            .toString()
}
