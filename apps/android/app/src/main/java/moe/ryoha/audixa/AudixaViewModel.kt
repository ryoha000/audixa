package moe.ryoha.audixa

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import moe.ryoha.audixa.data.displayCreatorName
import moe.ryoha.audixa.data.BookmarkRow
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.CatalogSyncProgress
import moe.ryoha.audixa.data.Creator
import moe.ryoha.audixa.data.CreatorEntity
import moe.ryoha.audixa.data.CreatorLibraryRow
import moe.ryoha.audixa.data.MetadataCandidate
import moe.ryoha.audixa.data.PlaybackStateEntity
import moe.ryoha.audixa.data.SmartCollectionEntity
import moe.ryoha.audixa.data.SyncStateEntity
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackLibraryRow
import moe.ryoha.audixa.data.WorkAssetDownloadStatus
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkSearchRow
import moe.ryoha.audixa.sonos.SonosController
import moe.ryoha.audixa.sonos.SonosDevice
import moe.ryoha.audixa.sonos.SonosDiscovery
import moe.ryoha.audixa.sonos.SonosLocalMediaServer
import moe.ryoha.audixa.sonos.SonosTrackMetadata
import moe.ryoha.audixa.sonos.SonosTransportState
import moe.ryoha.audixa.sonos.effectiveSonosProgressPosition
import moe.ryoha.audixa.sonos.shouldAdvanceSonosQueue

enum class LibraryFilter(val label: String, val collectionId: String) {
    Recent("最近追加", "recent"),
    Unplayed("未再生", "unplayed"),
    InProgress("途中まで", "in_progress"),
    Frequent("よく聴く", "frequent"),
    Favorite("お気に入り", "favorite")
}

enum class QueueMode {
    Work,
    Track
}

enum class PlaybackOutput(val label: String) {
    Device("この端末"),
    Sonos("Sonos")
}

enum class LibraryDisplayUnit(val label: String) {
    Works("ワーク"),
    Tracks("トラック"),
    Creators("クリエイター")
}

enum class LibrarySortMode(val label: String) {
    Added("追加順"),
    RecentlyPlayed("最近再生")
}

enum class LibraryLayoutPreset(
    val label: String,
    val isGrid: Boolean,
    val columns: Int,
    val artworkSizeDp: Int
) {
    ListCompact("小リスト", false, 1, 48),
    ListComfortable("標準リスト", false, 1, 72),
    GridCompact("2列", true, 2, 0),
    GridComfortable("3列", true, 3, 0)
}

data class LibraryItemUi(
    val id: String,
    val workId: String?,
    val title: String,
    val subtitle: String?,
    val meta: String,
    val coverWorkId: String?,
    val coverFallbackLabel: String? = null,
    val searchText: String?,
    val createdAt: String,
    val updatedAt: String,
    val playCount: Long,
    val lastPlayedAt: Long?,
    val favorite: Boolean,
    val inProgress: Boolean,
    val track: TrackEntity? = null
)

private fun WorkSearchRow.toLibraryItem(): LibraryItemUi =
    LibraryItemUi(
        id = work.id,
        workId = work.id,
        title = work.title,
        subtitle = work.originalTitle,
        meta = listOf(
            work.kind.kindLabel(),
            "${work.trackCount} トラック"
        ).joinToString("  •  "),
        coverWorkId = work.id,
        coverFallbackLabel = work.kind.kindLabel(),
        searchText = searchText,
        createdAt = work.importedAt,
        updatedAt = work.updatedAt,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        favorite = favorite,
        inProgress = inProgress
    )

internal fun TrackLibraryRow.toLibraryItem(): LibraryItemUi =
    LibraryItemUi(
        id = track.id,
        workId = track.workId,
        title = track.title,
        subtitle = workTitle,
        meta = "",
        coverWorkId = track.workId,
        coverFallbackLabel = "音源",
        searchText = null,
        createdAt = createdAt,
        updatedAt = updatedAt,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        favorite = favorite,
        inProgress = inProgress,
        track = track
    )

private fun CreatorLibraryRow.toLibraryItem(): LibraryItemUi =
    LibraryItemUi(
        id = id,
        workId = coverWorkId,
        title = name.displayCreatorName(),
        subtitle = null,
        meta = "$workCount ワーク  •  $trackCount トラック",
        coverWorkId = coverWorkId,
        searchText = null,
        createdAt = createdAt,
        updatedAt = updatedAt,
        playCount = playCount,
        lastPlayedAt = lastPlayedAt,
        favorite = favorite,
        inProgress = inProgress
    )

private fun String.kindLabel(): String =
    when (this) {
        "music", "song" -> "音楽"
        "spoken-word", "spoken_word" -> "朗読"
        "drama", "drama-cd", "drama_cd" -> "ドラマ"
        "asmr" -> "ASMR"
        "audiobook" -> "オーディオブック"
        "sound_effect" -> "効果音"
        "other" -> "その他"
        else -> split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
            .ifBlank { "ワーク" }
    }

data class AudixaUserPreferences(
    val skipIntervalSeconds: Int = 30,
    val playbackSpeed: Float = 1.0f,
    val listDensity: String = "Comfortable",
    val artworkSize: String = "Medium",
    val showStoreWorks: Boolean = false,
    val autoUpdateMetadata: Boolean = true
)

private const val USER_PREFS_NAME = "audixa_user_preferences"
private const val PREF_SKIP_INTERVAL_SECONDS = "skipIntervalSeconds"
private const val PREF_PLAYBACK_SPEED = "playbackSpeed"
private const val PREF_LIST_DENSITY = "listDensity"
private const val PREF_ARTWORK_SIZE = "artworkSize"
private const val PREF_EXPLICIT_CONTENT_LEGACY = "explicitContent"
private const val PREF_SHOW_STORE_WORKS = "showStoreWorks"
private const val PREF_AUTO_UPDATE_METADATA = "autoUpdateMetadata"
private const val PREF_PLAYBACK_OUTPUT = "playbackOutput"
private const val PREF_SONOS_HOST = "sonosHost"
private const val PREF_SONOS_PORT = "sonosPort"
private const val PREF_SONOS_ROOM_NAME = "sonosRoomName"
private const val PREF_SONOS_MODEL_NAME = "sonosModelName"
private const val PREF_SONOS_UDN = "sonosUdn"
private const val PREF_LEGACY_PLAYBACK_VOLUME_PERCENT = "playbackVolumePercent"
private const val PREF_DEVICE_PLAYBACK_VOLUME_PERCENT = "devicePlaybackVolumePercent"
private const val PREF_SONOS_PLAYBACK_VOLUME_PERCENT = "sonosPlaybackVolumePercent"
private const val DEFAULT_DEVICE_PLAYBACK_VOLUME_PERCENT = 100
private const val DEFAULT_SONOS_PLAYBACK_VOLUME_PERCENT = 50
private const val MEDIA_METADATA_ARTWORK_MAX_BYTES = 512 * 1024
private const val MEDIA_METADATA_ARTWORK_MAX_SIDE_PX = 512
private const val MEDIA_METADATA_ARTWORK_JPEG_QUALITY = 85
private const val COVER_ARTWORK_CACHE_ENTRIES = 16

private fun SharedPreferences.loadAudixaUserPreferences(): AudixaUserPreferences {
    val defaults = AudixaUserPreferences()
    return AudixaUserPreferences(
        skipIntervalSeconds = getInt(PREF_SKIP_INTERVAL_SECONDS, defaults.skipIntervalSeconds),
        playbackSpeed = getFloat(PREF_PLAYBACK_SPEED, defaults.playbackSpeed),
        listDensity = getString(PREF_LIST_DENSITY, defaults.listDensity) ?: defaults.listDensity,
        artworkSize = getString(PREF_ARTWORK_SIZE, defaults.artworkSize) ?: defaults.artworkSize,
        showStoreWorks = if (contains(PREF_SHOW_STORE_WORKS)) {
            getBoolean(PREF_SHOW_STORE_WORKS, defaults.showStoreWorks)
        } else {
            getBoolean(PREF_EXPLICIT_CONTENT_LEGACY, defaults.showStoreWorks)
        },
        autoUpdateMetadata = getBoolean(PREF_AUTO_UPDATE_METADATA, defaults.autoUpdateMetadata)
    )
}

private fun SharedPreferences.saveAudixaUserPreferences(preferences: AudixaUserPreferences) {
    edit()
        .putInt(PREF_SKIP_INTERVAL_SECONDS, preferences.skipIntervalSeconds)
        .putFloat(PREF_PLAYBACK_SPEED, preferences.playbackSpeed)
        .putString(PREF_LIST_DENSITY, preferences.listDensity)
        .putString(PREF_ARTWORK_SIZE, preferences.artworkSize)
        .putBoolean(PREF_SHOW_STORE_WORKS, preferences.showStoreWorks)
        .putBoolean(PREF_AUTO_UPDATE_METADATA, preferences.autoUpdateMetadata)
        .apply()
}

private fun SharedPreferences.loadPlaybackOutput(): PlaybackOutput =
    getString(PREF_PLAYBACK_OUTPUT, PlaybackOutput.Device.name)
        ?.let { value -> PlaybackOutput.entries.firstOrNull { it.name == value } }
        ?: PlaybackOutput.Device

private fun SharedPreferences.savePlaybackOutput(output: PlaybackOutput) {
    edit().putString(PREF_PLAYBACK_OUTPUT, output.name).apply()
}

private fun SharedPreferences.loadDevicePlaybackVolumePercent(): Int =
    // The legacy key may contain a Sonos volume, so it must not initialize device playback.
    getInt(PREF_DEVICE_PLAYBACK_VOLUME_PERCENT, DEFAULT_DEVICE_PLAYBACK_VOLUME_PERCENT).coerceIn(0, 100)

private fun SharedPreferences.saveDevicePlaybackVolumePercent(volumePercent: Int) {
    edit().putInt(PREF_DEVICE_PLAYBACK_VOLUME_PERCENT, volumePercent.coerceIn(0, 100)).apply()
}

private fun SharedPreferences.loadSonosPlaybackVolumePercent(): Int =
    getInt(
        PREF_SONOS_PLAYBACK_VOLUME_PERCENT,
        getInt(PREF_LEGACY_PLAYBACK_VOLUME_PERCENT, DEFAULT_SONOS_PLAYBACK_VOLUME_PERCENT)
    ).coerceIn(0, 100)

private fun SharedPreferences.saveSonosPlaybackVolumePercent(volumePercent: Int) {
    edit().putInt(PREF_SONOS_PLAYBACK_VOLUME_PERCENT, volumePercent.coerceIn(0, 100)).apply()
}

private fun SharedPreferences.loadSonosDevice(): SonosDevice? {
    val host = getString(PREF_SONOS_HOST, null)?.takeIf { it.isNotBlank() } ?: return null
    val roomName = getString(PREF_SONOS_ROOM_NAME, null)?.takeIf { it.isNotBlank() } ?: "Sonos $host"
    return SonosDevice(
        host = host,
        port = getInt(PREF_SONOS_PORT, 1400),
        roomName = roomName,
        modelName = getString(PREF_SONOS_MODEL_NAME, null),
        udn = getString(PREF_SONOS_UDN, null)
    )
}

private fun SharedPreferences.saveSonosDevice(device: SonosDevice) {
    edit()
        .putString(PREF_SONOS_HOST, device.host)
        .putInt(PREF_SONOS_PORT, device.port)
        .putString(PREF_SONOS_ROOM_NAME, device.roomName)
        .putString(PREF_SONOS_MODEL_NAME, device.modelName)
        .putString(PREF_SONOS_UDN, device.udn)
        .apply()
}

data class TrackPlaybackUi(
    val track: TrackEntity,
    val state: PlaybackStateEntity?
)

data class CreatorEditUi(
    val id: String,
    val name: String
)

data class TrackEditUi(
    val id: String,
    val discNumber: Int,
    val trackNumber: Int,
    val title: String,
    val durationMs: Long
)

data class WorkEditDraft(
    val workId: String,
    val title: String,
    val kind: String,
    val creators: List<CreatorEditUi>,
    val tagsText: String,
    val coverImageUri: String?,
    val tracks: List<TrackEditUi>,
    val searchKeyword: String
)

data class WorkDownloadUiState(
    val status: WorkAssetDownloadStatus? = null,
    val downloadingWorkId: String? = null,
    val progress: Float? = null
) {
    val isDownloading: Boolean get() = downloadingWorkId != null
}

data class AudixaUiState(
    val workRows: List<WorkSearchRow> = emptyList(),
    val isCatalogLoaded: Boolean = false,
    val trackRows: List<TrackLibraryRow> = emptyList(),
    val creatorRows: List<CreatorLibraryRow> = emptyList(),
    val selectedCreatorId: String? = null,
    val selectedCreatorWorks: List<WorkSearchRow> = emptyList(),
    val selectedCreatorTracks: List<TrackLibraryRow> = emptyList(),
    val selectedWorkCreators: List<CreatorEntity> = emptyList(),
    val creatorLabelsByWorkId: Map<String, String> = emptyMap(),
    val tracks: List<TrackPlaybackUi> = emptyList(),
    val selectedWorkDownload: WorkDownloadUiState = WorkDownloadUiState(),
    val bookmarks: List<BookmarkRow> = emptyList(),
    val smartCollections: List<SmartCollectionEntity> = emptyList(),
    val selectedSmartCollectionId: String? = null,
    val selectedWorkId: String? = null,
    val isSelectedWorkLoaded: Boolean = false,
    val query: String = "",
    val activeFilters: Set<LibraryFilter> = emptySet(),
    val isSyncing: Boolean = false,
    val isSyncPaused: Boolean = false,
    val syncProgress: Float? = null,
    val syncTransferProgress: CatalogSyncProgress? = null,
    val coverRefreshKey: Long = 0,
    val isPreparingPlayback: Boolean = false,
    val status: String = "未同期",
    val syncState: SyncStateEntity? = null,
    // Playback must survive queue edits and a change in the library's visibility filter.
    val nowPlayingTrack: TrackEntity? = null,
    val nowPlayingPlaybackState: PlaybackStateEntity? = null,
    val isPlaying: Boolean = false,
    val sleepTimerMinutes: Int? = null,
    val editDraft: WorkEditDraft? = null,
    val metadataCandidates: List<MetadataCandidate> = emptyList(),
    val metadataSearchMessage: String? = null,
    val isMetadataSearching: Boolean = false,
    val isSavingEdit: Boolean = false,
    val queueMode: QueueMode = QueueMode.Work,
    val libraryDisplayUnit: LibraryDisplayUnit = LibraryDisplayUnit.Works,
    val librarySortMode: LibrarySortMode = LibrarySortMode.RecentlyPlayed,
    val libraryLayoutPreset: LibraryLayoutPreset = LibraryLayoutPreset.ListComfortable,
    val preferences: AudixaUserPreferences = AudixaUserPreferences(),
    val trackQueue: List<TrackEntity> = emptyList(),
    val playbackOutput: PlaybackOutput = PlaybackOutput.Device,
    val sonosDevices: List<SonosDevice> = emptyList(),
    val selectedSonosDevice: SonosDevice? = null,
    val isSonosDiscovering: Boolean = false,
    // Local playback routing feedback; never part of the synced catalog.
    val playbackOutputNotice: String? = null,
    val playbackVolumePercent: Int = 50
) {
    val filteredLibraryItems: List<LibraryItemUi>
        get() = filteredItems(LibraryQuery(query))

    internal fun filteredItems(search: LibraryQuery): List<LibraryItemUi> {
        val matches = when (libraryDisplayUnit) {
            LibraryDisplayUnit.Works -> return filteredWorkRows(search, activeFilters).map { it.toLibraryItem() }
            LibraryDisplayUnit.Tracks -> return filteredTrackLibraryRows(search).map { it.toLibraryItem() }
            LibraryDisplayUnit.Creators -> creatorRows.asSequence()
                .filter { preferences.showStoreWorks || !it.hasStoreWork }
                .filter { search.isEmpty || search.matches(it.expandedSearchText) }
                .map { it.toLibraryItem() }
                .toList()
        }
        val filtered = activeFilters.fold(matches) { rows, filter -> rows.applyLibraryItemFilter(filter) }
        return when (librarySortMode) {
            LibrarySortMode.Added -> filtered.sortedWith(
                compareByDescending<LibraryItemUi> { it.createdAt }.thenBy { it.title.lowercase() }
            )
            LibrarySortMode.RecentlyPlayed -> filtered.sortedWith(
                compareByDescending<LibraryItemUi> { it.lastPlayedAt ?: 0L }
                    .thenByDescending { it.updatedAt }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    val filteredRows: List<WorkSearchRow>
        get() {
            val selectedFilter = smartCollections
                .firstOrNull { it.id == selectedSmartCollectionId }
                ?.filter
                ?.let { filter -> LibraryFilter.entries.firstOrNull { it.collectionId == filter } }

            return filteredWorkRows(LibraryQuery(query), activeFilters + listOfNotNull(selectedFilter))
        }

    private fun filteredWorkRows(search: LibraryQuery, filters: Set<LibraryFilter>): List<WorkSearchRow> {
        val visible = visibleWorkRows()
        val matches = if (search.isEmpty) visible else visible.filter { search.matches(it.searchText.orEmpty()) }
        val filtered = filters.fold(matches) { rows, filter -> rows.applyLibraryFilter(filter) }
        return when (librarySortMode) {
            LibrarySortMode.Added -> filtered.sortedWith(
                compareByDescending<WorkSearchRow> { it.work.importedAt }.thenBy { it.work.title.lowercase() }
            )
            LibrarySortMode.RecentlyPlayed -> filtered.sortedWith(
                compareByDescending<WorkSearchRow> { it.lastPlayedAt ?: 0L }
                    .thenByDescending { it.work.updatedAt }
                    .thenBy { it.work.title.lowercase() }
            )
        }
    }

    val filteredWorks: List<WorkEntity>
        get() = filteredRows.map { it.work }

    val visibleTrackRows: List<TrackLibraryRow>
        get() =
            if (preferences.showStoreWorks) {
                trackRows
            } else {
                trackRows.filterNot { it.isStoreSourceTrack() }
            }

    val visibleSelectedCreatorWorks: List<WorkSearchRow>
        get() =
            if (preferences.showStoreWorks) {
                selectedCreatorWorks
            } else {
                selectedCreatorWorks.filterNot { it.work.isStoreSourceWork() }
            }

    val visibleSelectedCreatorTracks: List<TrackLibraryRow>
        get() =
            if (preferences.showStoreWorks) {
                selectedCreatorTracks
            } else {
                selectedCreatorTracks.filterNot { it.isStoreSourceTrack() }
            }

    val nowPlayingTrackId: String? get() = nowPlayingTrack?.id

    private fun visibleWorkRows(): List<WorkSearchRow> =
        if (preferences.showStoreWorks) {
            workRows
        } else {
            workRows.filterNot { it.work.isStoreSourceWork() }
        }
}

private fun WorkEntity.isStoreSourceWork(): Boolean =
    sourceKind.equals("dlsite", ignoreCase = true) || sourceKind.equals("dmm", ignoreCase = true)

private fun TrackLibraryRow.isStoreSourceTrack(): Boolean =
    workSourceKind.equals("dlsite", ignoreCase = true) || workSourceKind.equals("dmm", ignoreCase = true)

private fun List<LibraryItemUi>.applyLibraryItemFilter(filter: LibraryFilter): List<LibraryItemUi> =
    when (filter) {
        LibraryFilter.Recent -> sortedByDescending { it.createdAt }.take(25)
        LibraryFilter.Unplayed -> filter { it.playCount <= 0 }
        LibraryFilter.InProgress -> filter { it.inProgress }
        LibraryFilter.Frequent -> filter { it.playCount > 0 }.sortedByDescending { it.playCount }
        LibraryFilter.Favorite -> filter { it.favorite }
    }

private fun List<WorkSearchRow>.applyLibraryFilter(filter: LibraryFilter): List<WorkSearchRow> =
    when (filter) {
        LibraryFilter.Recent -> sortedByDescending { it.work.importedAt }.take(25)
        LibraryFilter.Unplayed -> filter { it.playCount <= 0 }
        LibraryFilter.InProgress -> filter { it.inProgress }
        LibraryFilter.Frequent -> filter { it.playCount > 0 }.sortedByDescending { it.playCount }
        LibraryFilter.Favorite -> filter { it.favorite }
    }

private data class CatalogSnapshot(
    val workRows: List<WorkSearchRow>,
    val creatorLabels: Map<String, String>,
    val smartCollections: List<SmartCollectionEntity>,
    val syncState: SyncStateEntity?
)

private data class SelectedWorkSnapshot(
    val workId: String?,
    val tracks: List<TrackEntity>,
    val playbackStates: List<PlaybackStateEntity>,
    val bookmarks: List<BookmarkRow>,
    val creators: List<CreatorEntity>,
    val downloadStatus: WorkAssetDownloadStatus?
)

private data class SelectedCreatorSnapshot(
    val creatorId: String?,
    val works: List<WorkSearchRow>,
    val tracks: List<TrackLibraryRow>
)

private enum class PlaybackCompletionOrigin {
    Device,
    Sonos
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AudixaViewModel internal constructor(
    application: Application,
    private val repository: CatalogRepository
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, CatalogRepository(application))
    private val sonosDiscovery = SonosDiscovery(application)
    private val sonosController = SonosController()
    private val sonosMediaServer = SonosLocalMediaServer(application, viewModelScope)
    private val userPreferencesStore = application.getSharedPreferences(USER_PREFS_NAME, Context.MODE_PRIVATE)
    private val initialPreferences = userPreferencesStore.loadAudixaUserPreferences()
    private val initialSonosDevice = userPreferencesStore.loadSonosDevice()
    private val initialPlaybackOutput = userPreferencesStore.loadPlaybackOutput()
    private val initialDevicePlaybackVolumePercent = userPreferencesStore.loadDevicePlaybackVolumePercent()
    private val initialSonosPlaybackVolumePercent = userPreferencesStore.loadSonosPlaybackVolumePercent()
    private val initialPlaybackVolumePercent = when (initialPlaybackOutput) {
        PlaybackOutput.Device -> initialDevicePlaybackVolumePercent
        PlaybackOutput.Sonos -> initialSonosPlaybackVolumePercent
    }
    private val _uiState = MutableStateFlow(
        AudixaUiState(
            preferences = initialPreferences,
            playbackOutput = initialPlaybackOutput,
            sonosDevices = listOfNotNull(initialSonosDevice),
            selectedSonosDevice = initialSonosDevice,
            playbackVolumePercent = initialPlaybackVolumePercent
        )
    )
    val uiState: StateFlow<AudixaUiState> = _uiState
    private val _playerUiState = MutableStateFlow(
        AudixaUiState(
            preferences = initialPreferences,
            playbackOutput = initialPlaybackOutput,
            sonosDevices = listOfNotNull(initialSonosDevice),
            selectedSonosDevice = initialSonosDevice,
            playbackVolumePercent = initialPlaybackVolumePercent
        )
    )
    val playerUiState: StateFlow<AudixaUiState> = _playerUiState
    private var mediaSession: MediaSession? = null
    private var artworkJob: Job? = null
    private val devicePlayer = lazy(LazyThreadSafetyMode.NONE) { createPlayer() }
    private val player: ExoPlayer by devicePlayer

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun createPlayer(): ExoPlayer {
        val player = ExoPlayer.Builder(getApplication<Application>())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val mediaSessionPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands =
                Player.Commands.Builder()
                    .addAll(super.getAvailableCommands())
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .build()

            override fun isCommandAvailable(command: Int): Boolean =
                command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ||
                    command == Player.COMMAND_SEEK_TO_PREVIOUS ||
                    command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                    command == Player.COMMAND_SEEK_TO_NEXT ||
                    super.isCommandAvailable(command)

            override fun hasPreviousMediaItem(): Boolean =
                _playerUiState.value.previousPlaybackTrack() != null || super.hasPreviousMediaItem()

            override fun seekToPreviousMediaItem() {
                playPreviousOrRestart(currentPlaybackPosition(), ::seekPlaybackToStart, ::playTrackFile)
            }

            override fun seekToPrevious() {
                playPreviousOrRestart(currentPlaybackPosition(), ::seekPlaybackToStart, ::playTrackFile)
            }

            override fun hasNextMediaItem(): Boolean =
                _playerUiState.value.nextPlaybackTrack() != null || super.hasNextMediaItem()

            override fun seekToNextMediaItem() {
                playNext(currentPlaybackPosition(), ::playTrackFile)
            }

            override fun seekToNext() {
                playNext(currentPlaybackPosition(), ::playTrackFile)
            }
        }
        mediaSession = MediaSession.Builder(getApplication<Application>(), mediaSessionPlayer)
            .setId("audixa_playback_${android.os.Process.myPid()}_${System.identityHashCode(this)}")
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    handlePlaybackCompleted(
                        trackId = _playerUiState.value.nowPlayingTrackId,
                        positionMs = player.duration.coerceAtLeast(player.currentPosition),
                        playFile = ::playTrackFile,
                        origin = PlaybackCompletionOrigin.Device
                    )
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                setPlayerIsPlaying(isPlaying)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    saveCurrentPosition(player.currentPosition.coerceAtLeast(0L))
                    updateAppAndPlayer { it.copy(isPlaying = false, status = "イヤホン切断で一時停止") }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                reportPlaybackError("再生エラー: ${error.errorCodeName}")
            }
        })
        player.volume = userPreferencesStore.loadDevicePlaybackVolumePercent().toFloat() / 100f
        return player
    }

    private var syncJob: Job? = null
    private var resumeSyncAfterCancellation = false
    private var sleepTimerJob: Job? = null
    private var sonosPlaybackJob: Job? = null
    private var sonosControlJob: Job? = null
    private var sonosStopJob: Job? = null
    private var sonosSession = 0L
    private var sonosControlRevision = 0L
    private var sonosPlaybackFile: File? = null
    private var sonosPlaybackTrackId: String? = null
    private var playbackOutputSwitchJob: Job? = null
    private var playbackStartJob: Job? = null
    private var playbackForegroundServiceRunning = false
    private var sonosActive = false
    private var sonosIsPlaying = false
    private var sonosControlDevice: SonosDevice? = null
    private var sonosCurrentUri: String? = null
    private var sonosBasePositionMs = 0L
    private var sonosBaseElapsedRealtimeMs = 0L
    private val previousTrackRestartThresholdMs = 3_000L

    init {
        observeCatalogState()
        observeSelectedWorkState()
        observeSelectedCreatorState()
        observePlayerFavoriteState()
    }

    fun playTrackFile(file: File, track: TrackEntity, startAtMs: Long) {
        detachSonosPlayback()
        prepareDevicePlayback(file, track, startAtMs, playWhenReady = true)
    }

    private fun detachSonosPlayback(): SonosDevice? {
        val device = sonosControlDevice
        sonosSession++
        sonosActive = false
        sonosIsPlaying = false
        sonosControlDevice = null
        sonosCurrentUri = null
        sonosPlaybackFile = null
        sonosPlaybackTrackId = null
        sonosPlaybackJob?.cancel()
        sonosControlJob?.cancel()
        sonosMediaServer.close()
        return device
    }

    private fun prepareDevicePlayback(file: File, track: TrackEntity, startAtMs: Long, playWhenReady: Boolean) {
        check(file.isFile && file.canRead()) { "音源ファイルを読み込めません: ${file.absolutePath}" }
        player.pause()
        player.volume = userPreferencesStore.loadDevicePlaybackVolumePercent().toFloat() / 100f
        val item = playbackMediaItem(file, track)
        player.setMediaItem(item, startAtMs.coerceAtLeast(0))
        player.playWhenReady = playWhenReady
        player.prepare()
        updateMediaArtwork(item, track.workId)
        if (playWhenReady) startPlaybackForegroundService() else stopPlaybackForegroundService()
    }

    fun currentPlaybackPosition(): Long =
        when {
            sonosActive -> currentSonosPosition()
            devicePlayer.isInitialized() -> player.currentPosition.coerceAtLeast(0)
            else -> 0L
        }

    fun pausePlayback() {
        if (sonosActive) {
            pauseSonosPlayback()
            return
        }
        player.pause()
        stopPlaybackForegroundService()
    }

    fun resumePlayback(): Boolean {
        if (_playerUiState.value.isPreparingPlayback) return false
        if (sonosActive) {
            resumeSonosPlayback()
            return true
        }
        return if (_playerUiState.value.playbackOutput == PlaybackOutput.Sonos || player.mediaItemCount == 0) {
            false
        } else {
            startPlaybackForegroundService()
            player.play()
            true
        }
    }

    fun seekPlaybackRelative(deltaMs: Long) {
        if (sonosActive) {
            seekSonosRelative(deltaMs)
            return
        }
        val duration = player.duration
        val maxPosition = if (duration > 0) duration else Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, maxPosition)
        player.seekTo(target)
        updateCurrentPlaybackPosition(target)
    }

    fun seekPlaybackTo(positionMs: Long) {
        if (sonosActive) {
            seekSonosTo(positionMs)
            return
        }
        val track = _playerUiState.value.nowPlayingTrack
        val trackDuration = track?.durationMs ?: 0L
        val playerDuration = player.duration.takeIf { it > 0L } ?: 0L
        val maxPosition = when {
            trackDuration > 0L -> trackDuration
            playerDuration > 0L -> playerDuration
            else -> Long.MAX_VALUE
        }
        val clampedPosition = positionMs.coerceIn(0L, maxPosition)
        player.seekTo(clampedPosition)
        updateCurrentPlaybackPosition(clampedPosition)
        if (track != null) {
            viewModelScope.launch {
                repository.savePlaybackPosition(track, clampedPosition)
            }
        }
    }

    fun seekPlaybackToStart() {
        if (sonosActive) {
            seekSonosTo(0L)
            return
        }
        player.seekTo(0)
        updateCurrentPlaybackPosition(0L)
    }

    fun setPlayerPlaybackSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
    }

    fun setPlaybackVolume(volumePercent: Int) {
        val clamped = volumePercent.coerceIn(0, 100)
        val isSonosOutput = _uiState.value.playbackOutput == PlaybackOutput.Sonos || sonosActive
        if (isSonosOutput) {
            userPreferencesStore.saveSonosPlaybackVolumePercent(clamped)
        } else {
            userPreferencesStore.saveDevicePlaybackVolumePercent(clamped)
            if (devicePlayer.isInitialized()) player.volume = clamped.toFloat() / 100f
        }
        updateAppAndPlayer { it.copy(playbackVolumePercent = clamped, status = "音量: $clamped%") }
        if (isSonosOutput) {
            val device = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice ?: _uiState.value.selectedSonosDevice
            if (device != null) {
                viewModelScope.launch {
                    runCatching { sonosController.setVolume(device, clamped) }
                        .onFailure { Log.e("AudixaSonos", "Failed to set Sonos volume to $clamped", it) }
                }
            }
        }
    }

    fun routesHardwareVolumeToSonos(): Boolean =
        sonosActive

    fun adjustSonosPlaybackVolume(deltaPercent: Int): Boolean {
        if (!routesHardwareVolumeToSonos()) return false
        val current = _playerUiState.value.playbackVolumePercent
        setPlaybackVolume(current + deltaPercent)
        return true
    }

    override fun onCleared() {
        playbackOutputSwitchJob?.cancel()
        sonosPlaybackJob?.cancel()
        sonosControlJob?.cancel()
        sonosStopJob?.cancel()
        sonosMediaServer.close()
        stopPlaybackForegroundService()
        mediaSession?.release()
        if (devicePlayer.isInitialized()) player.release()
        super.onCleared()
    }

    private fun playbackMediaItem(file: File, track: TrackEntity): MediaItem {
        val work = workForTrack(track)
        val creatorLabel = creatorLabelForWork(track.workId)
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setAlbumTitle(work?.title)
            .setArtist(creatorLabel)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.fromFile(file))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun updateMediaArtwork(item: MediaItem, workId: String) {
        artworkJob?.cancel()
        artworkJob = viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { localCoverArtworkData(workId) } ?: return@launch
            if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
            val metadata = item.mediaMetadata.buildUpon()
                .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
        }
    }

    private fun workForTrack(track: TrackEntity): WorkEntity? =
        _playerUiState.value.workRows.firstOrNull { it.work.id == track.workId }?.work
            ?: _uiState.value.workRows.firstOrNull { it.work.id == track.workId }?.work

    private fun creatorLabelForWork(workId: String): String? =
        _playerUiState.value.creatorLabelsByWorkId[workId]
            ?: _uiState.value.creatorLabelsByWorkId[workId]

    private fun localCoverFile(workId: String): File? {
        val coverDirectory = File(getApplication<Application>().filesDir, "assets/covers/$workId")
        return listOf("front.jpg", "front.png", "front.webp")
            .map { fileName -> File(coverDirectory, fileName) }
            .firstOrNull { it.exists() && it.length() > 0L }
    }

    private val coverArtworkCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
            size > COVER_ARTWORK_CACHE_ENTRIES
    }

    private fun localCoverArtworkData(workId: String): ByteArray? {
        val cover = localCoverFile(workId) ?: return null
        val cacheKey = "$workId:${cover.name}:${cover.lastModified()}:${cover.length()}"
        synchronized(coverArtworkCache) { coverArtworkCache[cacheKey]?.let { return it } }
        val artwork = runCatching {
            if (cover.length() in 1..MEDIA_METADATA_ARTWORK_MAX_BYTES.toLong()) {
                cover.readBytes()
            } else {
                resizedCoverArtworkData(cover)
            }
        }.getOrNull() ?: return null
        synchronized(coverArtworkCache) { coverArtworkCache[cacheKey] = artwork }
        return artwork
    }

    private fun resizedCoverArtworkData(cover: File): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(cover.absolutePath, bounds)
        val sourceWidth = bounds.outWidth
        val sourceHeight = bounds.outHeight
        if (sourceWidth <= 0 || sourceHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = artworkSampleSize(sourceWidth, sourceHeight)
        }
        val decoded = BitmapFactory.decodeFile(cover.absolutePath, decodeOptions) ?: return null
        val output = resizedBitmap(decoded)
        return try {
            ByteArrayOutputStream().use { stream ->
                if (!output.compress(Bitmap.CompressFormat.JPEG, MEDIA_METADATA_ARTWORK_JPEG_QUALITY, stream)) return null
                stream.toByteArray()
            }
        } finally {
            if (output !== decoded) output.recycle()
            decoded.recycle()
        }
    }

    private fun artworkSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        val maxDecodeSide = MEDIA_METADATA_ARTWORK_MAX_SIDE_PX * 2
        while (width / sampleSize > maxDecodeSide || height / sampleSize > maxDecodeSide) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun resizedBitmap(bitmap: Bitmap): Bitmap {
        val maxSide = bitmap.width.coerceAtLeast(bitmap.height)
        if (maxSide <= MEDIA_METADATA_ARTWORK_MAX_SIDE_PX) return bitmap
        val scale = MEDIA_METADATA_ARTWORK_MAX_SIDE_PX.toFloat() / maxSide.toFloat()
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun observeCatalogState() {
        viewModelScope.launch { repository.ensureDefaultSmartCollections() }
        viewModelScope.launch {
            val creatorLabels = repository.observeWorkCreatorNames()
                .map { names ->
                    names.groupBy { it.workId }.mapValues { (_, rows) ->
                        rows.joinToString(" · ") { it.name.displayCreatorName() }
                    }
                }
                .flowOn(Dispatchers.Default)
            combine(
                repository.observeWorkSearchRows(),
                creatorLabels,
                repository.observeSmartCollections(),
                repository.observeSyncState(),
                ::CatalogSnapshot
            ).collect { snapshot ->
                val selected = _uiState.value.selectedWorkId ?: snapshot.workRows.firstOrNull()?.work?.id
                _uiState.update {
                    it.copy(
                        isCatalogLoaded = true,
                        workRows = snapshot.workRows,
                        smartCollections = snapshot.smartCollections,
                        selectedWorkId = selected,
                        syncState = snapshot.syncState,
                        creatorLabelsByWorkId = snapshot.creatorLabels
                    )
                }
                _playerUiState.update {
                    it.copy(
                        isCatalogLoaded = true,
                        workRows = snapshot.workRows,
                        selectedWorkId = if (it.nowPlayingTrackId == null) selected else it.selectedWorkId,
                        smartCollections = snapshot.smartCollections,
                        syncState = snapshot.syncState,
                        creatorLabelsByWorkId = snapshot.creatorLabels
                    )
                }
            }
        }
        // The initial shelf should not have to wait for every track and creator to be decoded.
        viewModelScope.launch {
            _uiState.map { it.preferences.showStoreWorks }
                .distinctUntilChanged()
                .flatMapLatest { showStoreWorks -> repository.observeTrackLibraryRows(showStoreWorks) }
                .collect { tracks ->
                    _uiState.update { it.copy(trackRows = tracks) }
                }
        }
        viewModelScope.launch {
            repository.observeCreatorLibraryRows().collect { creators ->
                _uiState.update { it.copy(creatorRows = creators) }
            }
        }
    }

    private fun observeSelectedWorkState() {
        viewModelScope.launch {
            _uiState
                .map { it.selectedWorkId }
                .distinctUntilChanged()
                .flatMapLatest { workId ->
                    if (workId == null) {
                        flowOf(SelectedWorkSnapshot(null, emptyList(), emptyList(), emptyList(), emptyList(), null))
                    } else {
                        combine(
                            repository.observeTracks(workId),
                            repository.observePlaybackStates(workId),
                            repository.observeBookmarks(workId),
                            repository.observeWorkCreators(workId),
                            repository.observeWorkDownloadStatus(workId)
                        ) { tracks, playbackStates, bookmarks, creators, downloadStatus ->
                            SelectedWorkSnapshot(workId, tracks, playbackStates, bookmarks, creators, downloadStatus)
                        }
                    }
                }
                .collect { snapshot ->
                    val playbackByTrackId = snapshot.playbackStates.associateBy { it.trackId }
                    val trackPlayback = snapshot.tracks.map { track -> TrackPlaybackUi(track, playbackByTrackId[track.id]) }
                    _uiState.update {
                        if (it.selectedWorkId != snapshot.workId) return@update it
                        it.copy(
                            isSelectedWorkLoaded = snapshot.workId != null,
                            selectedWorkCreators = snapshot.creators,
                            tracks = trackPlayback,
                            selectedWorkDownload = it.selectedWorkDownload.copy(status = snapshot.downloadStatus),
                            bookmarks = snapshot.bookmarks
                        )
                    }
                }
        }
    }

    private fun observeSelectedCreatorState() {
        viewModelScope.launch {
            _uiState
                .map { it.selectedCreatorId }
                .distinctUntilChanged()
                .flatMapLatest { creatorId ->
                    if (creatorId == null) {
                        flowOf(SelectedCreatorSnapshot(null, emptyList(), emptyList()))
                    } else {
                        combine(
                            repository.observeCreatorWorkRows(creatorId),
                            repository.observeCreatorTrackRows(creatorId)
                        ) { works, tracks ->
                            SelectedCreatorSnapshot(creatorId, works, tracks)
                        }
                    }
                }
                .collect { snapshot ->
                    _uiState.update {
                        if (it.selectedCreatorId != snapshot.creatorId) return@update it
                        it.copy(
                            selectedCreatorWorks = snapshot.works,
                            selectedCreatorTracks = snapshot.tracks
                        )
                    }
                }
        }
    }

    private fun observePlayerFavoriteState() {
        viewModelScope.launch {
            _playerUiState
                .map { it.nowPlayingTrackId }
                .distinctUntilChanged()
                .flatMapLatest { trackId ->
                    if (trackId == null) flowOf(null) else repository.observeTrackUserMark(trackId)
                }
                .collect { mark ->
                    _playerUiState.update { state ->
                        state.withObservedFavorite(mark?.favorite == true)
                    }
                    _uiState.update { state ->
                        state.withObservedFavorite(mark?.favorite == true)
                    }
                }
        }
    }

    private fun AudixaUiState.withObservedFavorite(favorite: Boolean): AudixaUiState {
        val trackId = nowPlayingTrackId ?: return clearNowPlayingPlaybackState()
        val current = nowPlayingPlaybackState
        val nextCurrent = if (current?.trackId == trackId) current.copy(favorite = favorite) else current
        return copy(
            nowPlayingPlaybackState = nextCurrent,
            tracks = tracks.map { row ->
                if (row.track.id == trackId && row.state != null) {
                    row.copy(state = row.state.copy(favorite = favorite))
                } else {
                    row
                }
            }
        )
    }

    private fun AudixaUiState.clearNowPlayingPlaybackState(): AudixaUiState =
        if (nowPlayingPlaybackState == null) {
            this
        } else {
            copy(nowPlayingPlaybackState = null)
        }

    private fun updateAppAndPlayer(transform: (AudixaUiState) -> AudixaUiState) {
        _uiState.update(transform)
        _playerUiState.update(transform)
    }

    private fun updateUserPreferences(
        status: String? = null,
        transform: (AudixaUserPreferences) -> AudixaUserPreferences
    ) {
        val nextPreferences = transform(_uiState.value.preferences)
        userPreferencesStore.saveAudixaUserPreferences(nextPreferences)
        updateAppAndPlayer {
            it.copy(
                preferences = nextPreferences,
                status = status ?: it.status
            )
        }
    }

    fun sync() {
        if (syncJob?.isActive == true) return
        resumeSyncAfterCancellation = false
        syncJob = viewModelScope.launch {
            updateAppAndPlayer { it.copy(isSyncing = true, isSyncPaused = false, syncProgress = null, syncTransferProgress = null, status = "同期中") }
            try {
                val state = repository.sync { progress ->
                    updateAppAndPlayer {
                        val syncPercent = ((progress.progress * 100).roundToInt()).coerceIn(0, 100)
                        val phaseStatus = progress.phase?.let { phase ->
                            val phasePercent = progress.phaseProgress
                                ?.let { value -> " ${((value * 100).roundToInt()).coerceIn(0, 100)}%" }
                                .orEmpty()
                            val assetName = progress.activeAssetName?.let { name -> " $name" }.orEmpty()
                            "$phase$phasePercent$assetName"
                        }
                        it.copy(
                            syncProgress = progress.phaseProgress ?: progress.progress,
                            syncTransferProgress = progress,
                            status = phaseStatus ?: "同期中 $syncPercent%"
                        )
                    }
                }
                updateAppAndPlayer {
                    it.copy(
                        isSyncing = false,
                        isSyncPaused = false,
                        syncProgress = null,
                        syncTransferProgress = null,
                        coverRefreshKey = it.coverRefreshKey + 1,
                        syncState = state,
                        status = state.lastError ?: "同期完了"
                    )
                }
            } catch (_: CancellationException) {
                if (!resumeSyncAfterCancellation) {
                    updateAppAndPlayer { it.copy(isSyncing = false, isSyncPaused = true, coverRefreshKey = it.coverRefreshKey + 1, status = "同期を一時停止") }
                }
            } catch (error: Exception) {
                Log.e("AudixaSync", "Catalog sync failed", error)
                updateAppAndPlayer {
                    it.copy(
                        isSyncing = false,
                        isSyncPaused = false,
                        syncProgress = null,
                        syncTransferProgress = null,
                        coverRefreshKey = it.coverRefreshKey + 1,
                        status = error.message ?: "同期に失敗しました"
                    )
                }
            } finally {
                val shouldResume = resumeSyncAfterCancellation
                resumeSyncAfterCancellation = false
                syncJob = null
                if (shouldResume) {
                    sync()
                }
            }
        }
    }

    fun previewSyncUi() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            updateAppAndPlayer {
                it.copy(
                    isSyncing = true,
                    isSyncPaused = false,
                    syncProgress = 0f,
                    status = "同期UIをプレビュー"
                )
            }
            try {
                repeat(100) { index ->
                    delay(100)
                    val progress = (index + 1) / 100f
                    updateAppAndPlayer {
                        it.copy(
                            syncProgress = progress,
                            status = "同期UIをプレビュー ${((progress * 100).roundToInt()).coerceIn(0, 100)}%"
                        )
                    }
                }
                val completed = (_uiState.value.syncState ?: SyncStateEntity()).copy(
                    lastSyncStartedAt = startedAt,
                    lastSyncFinishedAt = System.currentTimeMillis(),
                    lastError = null
                )
                updateAppAndPlayer {
                    it.copy(
                        isSyncing = false,
                        isSyncPaused = false,
                        syncProgress = null,
                        syncState = completed,
                        status = "モック同期完了"
                    )
                }
            } catch (_: CancellationException) {
                updateAppAndPlayer { it.copy(isSyncing = false, isSyncPaused = true, status = "同期を一時停止") }
            }
        }
    }

    fun pauseSync() {
        if (syncJob?.isActive == true) {
            resumeSyncAfterCancellation = false
            updateAppAndPlayer { it.copy(isSyncing = false, isSyncPaused = true, status = "同期を一時停止") }
            syncJob?.cancel()
        } else if (_uiState.value.isSyncing) {
            updateAppAndPlayer { it.copy(isSyncing = false, isSyncPaused = true, status = "同期を一時停止") }
        }
    }

    fun resumeSync() {
        if (syncJob?.isActive == true) {
            resumeSyncAfterCancellation = true
            updateAppAndPlayer { it.copy(isSyncing = true, isSyncPaused = false, status = "同期を再開中") }
            syncJob?.cancel()
        } else {
            sync()
        }
    }

    fun retrySync() {
        sync()
    }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun toggleFilter(filter: LibraryFilter) {
        _uiState.update {
            val next = if (filter in it.activeFilters) it.activeFilters - filter else it.activeFilters + filter
            it.copy(activeFilters = next)
        }
    }

    fun selectSmartCollection(collectionId: String?) {
        _uiState.update { it.copy(selectedSmartCollectionId = collectionId) }
    }

    fun selectWork(workId: String) {
        _uiState.update {
            if (it.selectedWorkId == workId) it else it.copy(
                selectedWorkId = workId,
                isSelectedWorkLoaded = false,
                selectedWorkCreators = emptyList(),
                tracks = emptyList(),
                bookmarks = emptyList(),
                selectedWorkDownload = it.selectedWorkDownload.copy(status = null)
            )
        }
    }

    fun selectCreator(creatorId: String) {
        _uiState.update {
            if (it.selectedCreatorId == creatorId) it else it.copy(
                selectedCreatorId = creatorId,
                selectedCreatorWorks = emptyList(),
                selectedCreatorTracks = emptyList()
            )
        }
    }

    fun setQueueMode(mode: QueueMode) {
        _uiState.update { it.copy(queueMode = mode) }
    }

    fun discoverSonosDevices() {
        if (_uiState.value.isSonosDiscovering) return
        viewModelScope.launch {
            updateAppAndPlayer { it.copy(isSonosDiscovering = true, status = "Sonosを探索中") }
            try {
                val devices = sonosDiscovery.discover()
                val selectedDevice = _uiState.value.selectedSonosDevice?.takeIf { selected ->
                    devices.any { it.host == selected.host }
                } ?: devices.firstOrNull()
                selectedDevice?.let { userPreferencesStore.saveSonosDevice(it) }
                updateAppAndPlayer { state ->
                    state.copy(
                        sonosDevices = devices,
                        selectedSonosDevice = selectedDevice,
                        isSonosDiscovering = false,
                        status = if (devices.isEmpty()) "Sonosが見つかりません" else "Sonosを${devices.size}台検出"
                    )
                }
            } catch (error: Exception) {
                Log.e("AudixaSonos", "Sonos discovery failed", error)
                updateAppAndPlayer {
                    it.copy(
                        isSonosDiscovering = false,
                        status = error.message ?: "Sonos探索に失敗しました"
                    )
                }
            }
        }
    }

    fun selectSonosDevice(device: SonosDevice) {
        val previousOutput = _playerUiState.value.playbackOutput
        val previousDevice = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice
        userPreferencesStore.saveSonosDevice(device)
        userPreferencesStore.savePlaybackOutput(PlaybackOutput.Sonos)
        val sonosVolumePercent = userPreferencesStore.loadSonosPlaybackVolumePercent()
        updateAppAndPlayer {
            it.copy(
                selectedSonosDevice = device,
                playbackOutput = PlaybackOutput.Sonos,
                playbackVolumePercent = sonosVolumePercent,
                status = "Sonos出力: ${device.roomName}"
            )
        }
        if (previousOutput != PlaybackOutput.Sonos || previousDevice?.host != device.host) {
            switchCurrentPlaybackOutput(PlaybackOutput.Sonos, previousOutput)
        }
    }

    fun setPlaybackOutput(output: PlaybackOutput) {
        val previousOutput = _playerUiState.value.playbackOutput
        userPreferencesStore.savePlaybackOutput(output)
        val volumePercent = when (output) {
            PlaybackOutput.Device -> userPreferencesStore.loadDevicePlaybackVolumePercent()
            PlaybackOutput.Sonos -> userPreferencesStore.loadSonosPlaybackVolumePercent()
        }
        updateAppAndPlayer {
            it.copy(
                playbackOutput = output,
                playbackVolumePercent = volumePercent,
                status = "出力: ${output.label}"
            )
        }
        if (output != previousOutput) {
            switchCurrentPlaybackOutput(output, previousOutput)
        }
        if (output == PlaybackOutput.Sonos && _uiState.value.sonosDevices.isEmpty() && _playerUiState.value.nowPlayingTrack == null) {
            discoverSonosDevices()
        }
    }

    fun dismissPlaybackOutputNotice() {
        updateAppAndPlayer { it.copy(playbackOutputNotice = null) }
    }

    fun setLibraryDisplayUnit(unit: LibraryDisplayUnit) {
        _uiState.update { it.copy(libraryDisplayUnit = unit, status = "表示単位: ${unit.label}") }
    }

    fun setLibrarySortMode(mode: LibrarySortMode) {
        _uiState.update { it.copy(librarySortMode = mode, status = "並び替え: ${mode.label}") }
    }

    fun setLibraryLayoutPreset(preset: LibraryLayoutPreset) {
        _uiState.update { it.copy(libraryLayoutPreset = preset, status = "表示: ${preset.label}") }
    }

    fun resumeCurrent(resume: () -> Boolean, playFile: (File, TrackEntity, Long) -> Unit) {
        if (_playerUiState.value.isPreparingPlayback) return
        val current = _playerUiState.value.nowPlayingTrack ?: return
        if (resume()) {
            if (!sonosActive) updateAppAndPlayer { it.copy(isPlaying = true, status = "再生中") }
        } else {
            playTrack(current, playFile)
        }
    }

    fun queueWork(workId: String) {
        viewModelScope.launch {
            if (_uiState.value.workRows.none { it.work.id == workId }) return@launch
            val tracks = repository.getTracks(workId)
            val current = _playerUiState.value.trackQueue
            val existing = current.mapTo(hashSetOf()) { it.id }
            val additions = tracks.filter { existing.add(it.id) }
            val queue = if (additions.isEmpty()) current else current + additions
            updateAppAndPlayer {
                it.copy(queueMode = QueueMode.Work, trackQueue = queue, status = "ワークをキューに追加")
            }
        }
    }

    fun queueTrack(track: TrackEntity) {
        val current = _playerUiState.value.trackQueue
        val queue = if (current.any { it.id == track.id }) current else current + track
        updateAppAndPlayer {
            it.copy(queueMode = QueueMode.Track, trackQueue = queue, status = "トラックをキューに追加")
        }
    }

    fun queueSelectedWork() {
        val selectedWork = _uiState.value.selectedWorkId ?: return
        queueWork(selectedWork)
    }

    fun downloadWork(workId: String) {
        if (_uiState.value.selectedWorkDownload.isDownloading) return
        viewModelScope.launch {
            updateAppAndPlayer {
                it.copy(
                    selectedWorkDownload = it.selectedWorkDownload.copy(downloadingWorkId = workId, progress = 0f),
                    status = "ワークをダウンロード中"
                )
            }
            try {
                repository.downloadWorkAssets(workId) { progress ->
                    val workProgress = progress.works.firstOrNull { it.workId == workId }?.progress ?: progress.progress
                    updateAppAndPlayer {
                        it.copy(
                            selectedWorkDownload = it.selectedWorkDownload.copy(progress = workProgress),
                            syncTransferProgress = progress,
                            status = "ワークをダウンロード中 ${((workProgress * 100).roundToInt()).coerceIn(0, 100)}%"
                        )
                    }
                }
                val downloadStatus = repository.getWorkAssetDownloadStatus(workId)
                check(downloadStatus.isAudioDownloaded) { "ワークの音源がすべて保存されていません: $workId" }
                updateAppAndPlayer {
                    it.copy(
                        selectedWorkDownload = WorkDownloadUiState(
                            status = if (it.selectedWorkId == workId) downloadStatus else it.selectedWorkDownload.status
                        ),
                        syncTransferProgress = null,
                        coverRefreshKey = it.coverRefreshKey + 1,
                        status = "ワークをダウンロードしました"
                    )
                }
            } catch (error: CancellationException) {
                updateAppAndPlayer {
                    it.copy(
                        selectedWorkDownload = it.selectedWorkDownload.copy(downloadingWorkId = null, progress = null),
                        syncTransferProgress = null,
                        status = "ダウンロードを中断しました"
                    )
                }
            } catch (error: Exception) {
                Log.e("AudixaDownload", "Work asset download failed workId=$workId", error)
                updateAppAndPlayer {
                    it.copy(
                        selectedWorkDownload = it.selectedWorkDownload.copy(downloadingWorkId = null, progress = null),
                        syncTransferProgress = null,
                        status = error.message ?: "ワークをダウンロードできませんでした"
                    )
                }
            }
        }
    }

    fun playSelected(playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart {
            val workId = _uiState.value.selectedWorkId ?: return@launchPlaybackStart
            playWorkInternal(workId, playFile)
        }
    }

    fun playWork(workId: String, playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart {
            playWorkInternal(workId, playFile)
        }
    }

    fun playWorkFromTrack(workId: String, trackId: String, playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart { playWorkInternal(workId, playFile, trackId) }
    }

    fun playCreatorFromTrack(creatorId: String, trackId: String, playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart {
            val rows = repository.getCreatorTrackRows(creatorId)
            val tracks = rows.map { it.track }
            val startIndex = tracks.indexOfFirst { it.id == trackId }
            if (startIndex < 0) {
                _uiState.update { it.copy(status = "トラックが見つかりません") }
                return@launchPlaybackStart
            }
            val queue = tracks.drop(startIndex)
            val first = queue.first()
            selectCreator(creatorId)
            selectWork(first.workId)
            updateAppAndPlayer {
                it.copy(
                    queueMode = QueueMode.Track,
                    trackQueue = queue,
                    status = "クリエイターのトラックキューを更新"
                )
            }
            startPlayback(first, playFile)
        }
    }

    private suspend fun playWorkInternal(
        workId: String,
        playFile: (File, TrackEntity, Long) -> Unit,
        startTrackId: String? = null
    ) {
        val tracks = repository.getTracks(workId)
        val start = if (startTrackId == null) 0 else tracks.indexOfFirst { it.id == startTrackId }
        if (start !in tracks.indices) {
            val message = if (startTrackId == null) "再生できるトラックがありません" else "トラックが見つかりません"
            updateAppAndPlayer { it.copy(status = message) }
            return
        }
        // The selection observer maintains history, bookmarks and creators. Only the queue gates playback.
        selectWork(workId)
        val queue = if (start == 0) tracks else tracks.drop(start)
        updateAppAndPlayer { it.copy(queueMode = QueueMode.Work, trackQueue = queue) }
        startPlayback(queue.first(), playFile)
    }

    fun queueFilteredWorks() {
        viewModelScope.launch {
            val state = _uiState.value
            val workIds = withContext(Dispatchers.Default) { state.filteredRows.map { it.work.id } }
            val queue = repository.tracksForWorksInOrder(workIds)
            updateAppAndPlayer {
                it.copy(
                    queueMode = QueueMode.Work,
                    trackQueue = queue,
                    status = "表示中のワークをキューに追加"
                )
            }
        }
    }

    fun clearQueue() {
        updateAppAndPlayer { it.copy(trackQueue = emptyList(), status = "キューをクリアしました") }
    }

    fun shuffleCurrentQueue() {
        val source = _playerUiState.value.trackQueue
        if (source.isEmpty()) {
            updateAppAndPlayer { it.copy(status = "シャッフルするトラックがありません") }
            return
        }
        // Publish the same randomly ordered list to both screens, including on a StateFlow retry.
        val queue = source.shuffled()
        updateAppAndPlayer {
            it.copy(queueMode = QueueMode.Track, trackQueue = queue, status = "キューをシャッフルしました")
        }
    }

    fun moveQueueTrack(trackId: String, direction: Int) {
        val state = _playerUiState.value
        val next = reorderedQueueForTrackMove(state.trackQueue, state.nowPlayingTrackId, trackId, direction)
        if (next === state.trackQueue) return
        updateAppAndPlayer {
            it.copy(queueMode = QueueMode.Track, trackQueue = next, status = "キューの順序を更新しました")
        }
    }

    fun playTrack(track: TrackEntity, playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart {
            startPlayback(track, playFile)
        }
    }

    fun playLibraryTrack(
        track: TrackEntity,
        displayedRows: List<TrackLibraryRow>,
        playFile: (File, TrackEntity, Long) -> Unit
    ) {
        launchPlaybackStart {
            val queue = withContext(Dispatchers.Default) { displayedRows.playbackQueueFrom(track.id) }
            if (queue.isEmpty()) {
                _uiState.update { it.copy(status = "表示中のトラックが見つかりません") }
                return@launchPlaybackStart
            }
            selectWork(track.workId)
            updateAppAndPlayer {
                it.copy(
                    queueMode = QueueMode.Track,
                    trackQueue = queue,
                    status = "ライブラリの表示順でキューを更新"
                )
            }
            startPlayback(queue.first(), playFile)
        }
    }

    fun playNext(positionMs: Long, playFile: (File, TrackEntity, Long) -> Unit) {
        launchPlaybackStart {
            advanceToNextTrack(positionMs, currentEvent = "next", playFile = playFile)
        }
    }

    private fun handlePlaybackCompleted(
        trackId: String?,
        positionMs: Long,
        playFile: (File, TrackEntity, Long) -> Unit,
        origin: PlaybackCompletionOrigin
    ) {
        if (trackId == null || _playerUiState.value.nowPlayingTrackId != trackId) {
            return
        }
        launchPlaybackStart {
            if (_playerUiState.value.nowPlayingTrackId != trackId) {
                return@launchPlaybackStart
            }
            Log.i("AudixaPlayback", "Track completed via $origin track=$trackId positionMs=$positionMs")
            advanceToNextTrack(positionMs, currentEvent = "end", playFile = playFile)
        }
    }

    private suspend fun advanceToNextTrack(
        positionMs: Long,
        currentEvent: String,
        playFile: (File, TrackEntity, Long) -> Unit
    ) {
        val state = _playerUiState.value
        val nextTrack = state.nextPlaybackTrack()
        if (nextTrack == null) {
            state.nowPlayingTrack?.let { repository.savePlaybackPosition(it, positionMs, event = "end") }
            stopPlaybackForegroundService()
            updateAppAndPlayer { it.copy(isPlaying = false, status = "次のトラックがありません") }
            return
        }

        state.nowPlayingTrack?.let { repository.savePlaybackPosition(it, positionMs, event = currentEvent) }
        startPlayback(nextTrack, playFile)
    }

    fun playPreviousOrRestart(
        positionMs: Long,
        restart: () -> Unit,
        playFile: (File, TrackEntity, Long) -> Unit
    ) {
        launchPlaybackStart {
            val state = _playerUiState.value
            val current = state.nowPlayingTrack
            if (current == null) {
                updateAppAndPlayer { it.copy(status = "再生中のトラックがありません") }
                return@launchPlaybackStart
            }

            val previousTrack = state.previousPlaybackTrack()
            when {
                positionMs > previousTrackRestartThresholdMs -> restartCurrent(current, restart)
                previousTrack != null -> {
                    repository.savePlaybackPosition(current, positionMs, event = "previous")
                    startPlayback(previousTrack, playFile)
                }
                else -> restartCurrent(current, restart)
            }
        }
    }

    fun restartCurrent(restart: () -> Unit) {
        val track = _playerUiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            restartCurrent(track, restart)
        }
    }

    fun reportPlaybackError(message: String) {
        stopPlaybackForegroundService()
        updateAppAndPlayer { it.copy(isPreparingPlayback = false, isPlaying = false, status = message) }
    }

    fun setPlayerIsPlaying(isPlaying: Boolean) {
        if (sonosActive) return
        if (isPlaying) {
            startPlaybackForegroundService()
        } else if (!player.playWhenReady) {
            stopPlaybackForegroundService()
        }
        updateAppAndPlayer { it.copy(isPlaying = isPlaying) }
    }

    fun updateCurrentPlaybackPosition(positionMs: Long) {
        val updatePosition: (AudixaUiState) -> AudixaUiState = { state ->
            val track = state.nowPlayingTrack
            if (track == null) {
                state
            } else {
                val clampedPosition = if (track.durationMs > 0) {
                    positionMs.coerceIn(0L, track.durationMs)
                } else {
                    positionMs.coerceAtLeast(0L)
                }
                val currentState = state.nowPlayingPlaybackState
                    ?: state.tracks.firstOrNull { it.track.id == track.id }?.state
                    ?: PlaybackStateEntity(
                        trackId = track.id,
                        workId = track.workId,
                        positionMs = 0L,
                        durationMs = track.durationMs,
                        playCount = 0,
                        lastPlayedAt = null,
                        completedAt = null,
                        favorite = false,
                        skippedCount = 0,
                        lastSkippedAt = null
                    )
                val updatedPlaybackState = currentState.copy(
                    positionMs = clampedPosition,
                    durationMs = track.durationMs
                )
                state.copy(
                    nowPlayingPlaybackState = updatedPlaybackState
                )
            }
        }
        _playerUiState.update(updatePosition)
    }

    fun saveCurrentPosition(positionMs: Long) {
        val track = _playerUiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.savePlaybackPosition(track, positionMs)
        }
    }

    fun pauseCurrent(positionMs: Long, pause: () -> Unit) {
        val track = _playerUiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.savePlaybackPosition(track, positionMs, event = "pause")
            pause()
            updateAppAndPlayer { it.copy(isPlaying = false, status = "停止") }
        }
    }

    fun skipCurrent(positionMs: Long, pause: () -> Unit) {
        val track = _playerUiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.recordSkip(track, positionMs)
            pause()
            updateAppAndPlayer { it.copy(isPlaying = false, status = "スキップを記録") }
        }
    }

    fun toggleFavorite(track: TrackEntity) {
        viewModelScope.launch {
            val favorite = repository.toggleFavorite(track)
            _uiState.update { it.copy(status = if (favorite) "お気に入りに追加" else "お気に入りを解除") }
        }
    }

    fun addBookmarkAtCurrentPosition(positionMs: Long) {
        val track = _playerUiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.addBookmark(track, positionMs)
            updateAppAndPlayer { it.copy(status = "ブックマークを保存") }
        }
    }

    fun openWorkEditor(workId: String) {
        viewModelScope.launch {
            selectWork(workId)
            val state = uiState.first { it.selectedWorkId != workId || it.isSelectedWorkLoaded }
            if (state.selectedWorkId != workId) return@launch
            val work = state.workRows.firstOrNull { it.work.id == workId }?.work ?: return@launch
            val creators = state.selectedWorkCreators.map {
                CreatorEditUi(
                    id = it.id,
                    name = it.name.displayCreatorName()
                )
            }.ifEmpty {
                listOf(CreatorEditUi("creator_unknown", "不明なクリエイター"))
            }
            _uiState.update {
                it.copy(
                    editDraft = WorkEditDraft(
                        workId = workId,
                        title = work.title,
                        kind = work.kind,
                        creators = creators,
                        tagsText = work.tags,
                        coverImageUri = null,
                        tracks = state.tracks.map { trackUi ->
                            TrackEditUi(
                                id = trackUi.track.id,
                                discNumber = trackUi.track.discNumber,
                                trackNumber = trackUi.track.trackNumber,
                                title = trackUi.track.title,
                                durationMs = trackUi.track.durationMs
                            )
                        },
                        searchKeyword = work.title
                    ),
                    metadataCandidates = emptyList(),
                    metadataSearchMessage = null
                )
            }
        }
    }

    fun closeWorkEditor() {
        _uiState.update { it.copy(editDraft = null, metadataCandidates = emptyList(), metadataSearchMessage = null, isMetadataSearching = false, isSavingEdit = false) }
    }

    fun setEditTitle(value: String) {
        _uiState.update { state -> state.copy(editDraft = state.editDraft?.copy(title = value)) }
    }

    fun setEditKind(value: String) {
        _uiState.update { state -> state.copy(editDraft = state.editDraft?.copy(kind = value)) }
    }

    fun setEditTags(value: String) {
        _uiState.update { state -> state.copy(editDraft = state.editDraft?.copy(tagsText = value)) }
    }

    fun setEditSearchKeyword(value: String) {
        _uiState.update { state -> state.copy(editDraft = state.editDraft?.copy(searchKeyword = value)) }
    }

    fun setEditCoverImageUri(value: String?) {
        _uiState.update { state -> state.copy(editDraft = state.editDraft?.copy(coverImageUri = value?.takeIf { it.isNotBlank() })) }
    }

    fun setEditCreatorName(index: Int, value: String) {
        _uiState.update { state ->
            val draft = state.editDraft ?: return@update state
            state.copy(editDraft = draft.copy(creators = draft.creators.mapIndexed { i, creator -> if (i == index) creator.copy(name = value) else creator }))
        }
    }

    fun addEditCreator() {
        _uiState.update { state ->
            val draft = state.editDraft ?: return@update state
            state.copy(editDraft = draft.copy(creators = draft.creators + CreatorEditUi("creator_${System.currentTimeMillis()}", "")))
        }
    }

    fun removeEditCreator(index: Int) {
        _uiState.update { state ->
            val draft = state.editDraft ?: return@update state
            if (draft.creators.size <= 1) state else state.copy(editDraft = draft.copy(creators = draft.creators.filterIndexed { i, _ -> i != index }))
        }
    }

    fun setEditTrackTitle(trackId: String, value: String) {
        _uiState.update { state ->
            val draft = state.editDraft ?: return@update state
            state.copy(editDraft = draft.copy(tracks = draft.tracks.map { if (it.id == trackId) it.copy(title = value) else it }))
        }
    }

    fun searchEditMetadata() {
        val draft = _uiState.value.editDraft ?: return
        if (_uiState.value.isMetadataSearching || _uiState.value.isSavingEdit) return
        viewModelScope.launch {
            val keyword = draft.searchKeyword.ifBlank { draft.title }.trim()
            _uiState.update {
                it.copy(
                    metadataCandidates = emptyList(),
                    metadataSearchMessage = "検索中...",
                    isMetadataSearching = true,
                    status = "メタデータ検索中"
                )
            }
            try {
                val candidates = repository.searchMetadata(
                    keyword,
                    draft.tracks.size,
                    draft.tracks
                        .sortedWith(
                            compareBy<TrackEditUi> { it.discNumber }
                                .thenBy { it.trackNumber }
                                .thenBy { it.id }
                        )
                        .map { (it.durationMs / 1000).toInt() }
                )
                _uiState.update {
                    it.copy(
                        metadataCandidates = candidates,
                        metadataSearchMessage = if (candidates.isEmpty()) "候補は見つかりませんでした" else "${candidates.size} 件の候補が見つかりました",
                        isMetadataSearching = false,
                        status = "${candidates.size} 件の候補"
                    )
                }
            } catch (error: Exception) {
                val message = metadataSearchErrorMessage(error)
                _uiState.update {
                    it.copy(
                        metadataSearchMessage = message,
                        isMetadataSearching = false,
                        status = message
                    )
                }
            }
        }
    }

    fun applyMetadataCandidate(candidate: MetadataCandidate) {
        if (_uiState.value.isMetadataSearching || _uiState.value.isSavingEdit) return
        _uiState.update { state ->
            val draft = state.editDraft ?: return@update state
            val candidateTracks = candidate.tracks.associateBy { it.index }
            val creator = CreatorEditUi(
                id = "creator_${normalizeId(candidate.creatorName)}",
                name = candidate.creatorName
            )
            state.copy(editDraft = draft.copy(
                title = candidate.title,
                kind = candidate.kind,
                creators = listOf(creator),
                tagsText = candidate.tags.joinToString(", "),
                coverImageUri = candidate.coverImages.firstOrNull { it.isFront }?.imageUri ?: candidate.coverImages.firstOrNull()?.imageUri,
                tracks = draft.tracks.map { track ->
                    candidateTracks[track.trackNumber]?.let { track.copy(title = it.title) } ?: track
                }
            ))
        }
    }

    fun saveWorkEdit() {
        val draft = _uiState.value.editDraft ?: return
        if (_uiState.value.isSavingEdit || _uiState.value.isMetadataSearching) return
        viewModelScope.launch {
            val title = draft.title.trim()
            val creators = draft.creators
                .mapNotNull { creator ->
                    val name = creator.name.trim()
                    if (name.isBlank()) null else Creator(
                        id = creator.id.takeIf { it.startsWith("creator_") } ?: "creator_${normalizeId(name)}",
                        name = name
                    )
                }
            if (title.isBlank() || creators.isEmpty()) {
                _uiState.update { it.copy(status = "ワーク名とクリエイターは必須です") }
                return@launch
            }
            _uiState.update { it.copy(isSavingEdit = true, status = "保存中") }
            try {
                repository.updateWorkMetadata(
                    workId = draft.workId,
                    title = title,
                    kind = draft.kind,
                    creators = creators,
                    tags = parseEditTags(draft.tagsText),
                    coverImageUri = draft.coverImageUri,
                    trackTitles = draft.tracks.associate { it.id to it.title }
                )
                _uiState.update { it.copy(isSavingEdit = false, coverRefreshKey = it.coverRefreshKey + 1, status = "ワークを保存しました") }
            } catch (error: Exception) {
                _uiState.update { it.copy(isSavingEdit = false, status = error.message ?: "ワークを保存できませんでした") }
            }
        }
    }

    fun setSleepTimer(minutes: Int?, pause: () -> Unit) {
        sleepTimerJob?.cancel()
        _uiState.update { it.copy(sleepTimerMinutes = minutes) }
        if (minutes == null) {
            return
        }

        sleepTimerJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            pause()
            updateAppAndPlayer { it.copy(status = "スリープタイマーで停止", sleepTimerMinutes = null) }
        }
    }

    fun setSkipIntervalSeconds(seconds: Int) {
        updateUserPreferences(status = "スキップ間隔: $seconds 秒") { it.copy(skipIntervalSeconds = seconds) }
    }

    fun setPlaybackSpeed(speed: Float) {
        updateUserPreferences(status = "再生速度: ${"%.2f".format(speed)}×") { it.copy(playbackSpeed = speed) }
    }

    fun setListDensity(value: String) {
        updateUserPreferences(status = "リスト密度: ${listDensityStatusLabel(value)}") { it.copy(listDensity = value) }
    }

    fun setArtworkSize(value: String) {
        updateUserPreferences(status = "カバーサイズ: ${artworkSizeStatusLabel(value)}") { it.copy(artworkSize = value) }
    }

    fun setShowStoreWorks(value: Boolean) {
        updateUserPreferences(status = if (value) "ストア作品を表示" else "ストア作品を非表示") {
            it.copy(showStoreWorks = value)
        }
    }

    fun setAutoUpdateMetadata(value: Boolean) {
        updateUserPreferences { it.copy(autoUpdateMetadata = value) }
    }

    fun clearCachedAssets() {
        viewModelScope.launch {
            val clearedBytes = repository.clearCachedAssets()
            updateAppAndPlayer { it.copy(coverRefreshKey = it.coverRefreshKey + 1, status = "キャッシュを削除: ${clearedBytes / (1024 * 1024)} MB") }
        }
    }

    private fun launchPlaybackStart(block: suspend () -> Unit) {
        playbackOutputSwitchJob?.cancel()
        playbackStartJob?.cancel()
        playbackStartJob = viewModelScope.launch { block() }
    }

    private suspend fun startPlayback(track: TrackEntity, playFile: (File, TrackEntity, Long) -> Unit) {
        val work = repository.getWork(track.workId)
        if (work == null) {
            reportPlaybackError("再生するワークが見つかりません: ${track.workId}")
            return
        }
        // Only store works require a complete set of files. Other sources fetch the selected asset.
        val downloadStatus = repository.explicitDownloadStatus(work)
        if (downloadStatus != null && !downloadStatus.isAudioDownloaded) {
            updateAppAndPlayer {
                it.copy(
                    selectedWorkDownload = if (it.selectedWorkId == work.id) {
                        it.selectedWorkDownload.copy(status = downloadStatus)
                    } else it.selectedWorkDownload,
                    isPreparingPlayback = false,
                    isPlaying = false,
                    status = if (downloadStatus.audioAssetCount == 0) {
                        "このワークには再生できる音声アセットがありません"
                    } else {
                        "このワークは未ダウンロードです"
                    }
                )
            }
            return
        }
        val previousPlayerState = _playerUiState.value
        updateAppAndPlayer { state ->
            state.copy(
                isPreparingPlayback = true,
                nowPlayingTrack = track,
                nowPlayingPlaybackState = state.playbackStateFor(track),
                status = "再生準備中"
            )
        }
        val startAt = 0L
        try {
            val file = repository.downloadAsset(track.audioAssetId)
            if (_uiState.value.playbackOutput == PlaybackOutput.Sonos) {
                try {
                    playTrackOnSonos(file, track, startAt)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    recoverFromSonosFailure(error, file, startAt)
                    return
                }
            } else {
                playFile(file, track, startAt)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e("AudixaSonos", "Playback failed for track=${track.id} output=${_uiState.value.playbackOutput}", error)
            updateAppAndPlayer {
                it.copy(
                    isPreparingPlayback = false,
                    nowPlayingTrack = previousPlayerState.nowPlayingTrack,
                    nowPlayingPlaybackState = previousPlayerState.nowPlayingPlaybackState,
                    isPlaying = false,
                    status = error.message ?: "再生できませんでした"
                )
            }
            return
        }
        try {
            repository.markPlaybackStarted(track, startAt)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e("AudixaPlayback", "Could not record playback start for track=${track.id}", error)
        }
        val playbackState = runCatching { repository.getPlaybackState(track.id) }
            .onFailure { Log.w("AudixaPlayback", "Could not read playback state for track=${track.id}", it) }
            .getOrNull()
        updateAppAndPlayer {
            it.copy(
                isPreparingPlayback = false,
                nowPlayingTrack = track,
                nowPlayingPlaybackState = playbackState,
                isPlaying = true,
                status = if (_uiState.value.playbackOutput == PlaybackOutput.Sonos) "Sonosで再生中" else "再生中"
            )
        }
        val coverId = work.coverAssetId
        if (downloadStatus == null && coverId != null) {
            try {
                if (repository.fetchMissingCover(work.id, coverId)) {
                    _uiState.update { it.copy(coverRefreshKey = it.coverRefreshKey + 1) }
                    if (devicePlayer.isInitialized() && player.currentMediaItem?.mediaId == track.id) {
                        player.currentMediaItem?.let { updateMediaArtwork(it, work.id) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("AudixaPlayback", "Could not prefetch cover asset=$coverId work=${track.workId}", error)
            }
        }
    }

    private fun switchCurrentPlaybackOutput(output: PlaybackOutput, previousOutput: PlaybackOutput) {
        playbackOutputSwitchJob?.cancel()
        playbackStartJob?.cancel()
        if (output == PlaybackOutput.Device) {
            returnToDevicePlayback(playWhenReady = sonosIsPlaying)
            return
        }
        val state = _playerUiState.value
        val track = state.nowPlayingTrack ?: return
        val wasPlaying = if (sonosActive) sonosIsPlaying else devicePlayer.isInitialized() && player.isPlaying
        val position = currentPlaybackPosition()
        updateCurrentPlaybackPosition(position)
        saveCurrentPosition(position)

        if (!wasPlaying) {
            if (output == PlaybackOutput.Sonos && _uiState.value.sonosDevices.isEmpty()) {
                discoverSonosDevices()
            }
            return
        }

        playbackOutputSwitchJob?.cancel()
        playbackOutputSwitchJob = viewModelScope.launch {
            var handoffFile: File? = null
            updateAppAndPlayer { it.copy(isPreparingPlayback = true, status = "出力を切り替え中") }
            try {
                val file = repository.downloadAsset(track.audioAssetId)
                handoffFile = file
                switchCurrentPlaybackToSonos(file, track, position)
                val playbackState = repository.getPlaybackState(track.id)
                updateAppAndPlayer {
                    it.copy(
                        isPreparingPlayback = false,
                        nowPlayingTrack = track,
                        nowPlayingPlaybackState = playbackState,
                        isPlaying = true,
                        status = if (output == PlaybackOutput.Sonos) "Sonosで再生中" else "再生中"
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("AudixaSonos", "Playback output switch failed output=$output track=${track.id}", error)
                userPreferencesStore.savePlaybackOutput(previousOutput)
                updateAppAndPlayer {
                    it.copy(
                        playbackOutput = previousOutput,
                        playbackVolumePercent = if (previousOutput == PlaybackOutput.Device) {
                            userPreferencesStore.loadDevicePlaybackVolumePercent()
                        } else {
                            userPreferencesStore.loadSonosPlaybackVolumePercent()
                        },
                        isPreparingPlayback = false,
                        playbackOutputNotice = error.message ?: "出力を切り替えられませんでした",
                        status = error.message ?: "出力を切り替えられませんでした"
                    )
                }
                if (previousOutput == PlaybackOutput.Device) {
                    handoffFile?.let { file -> playTrackFile(file, track, position) } ?: runCatching { player.play() }
                }
            }
        }
    }

    private fun returnToDevicePlayback(
        playWhenReady: Boolean,
        file: File? = sonosPlaybackFile?.takeIf { sonosPlaybackTrackId == _playerUiState.value.nowPlayingTrackId },
        positionMs: Long = if (sonosActive && sonosPlaybackTrackId != _playerUiState.value.nowPlayingTrackId) {
            0L
        } else {
            currentPlaybackPosition()
        },
        notice: String? = null
    ) {
        val track = _playerUiState.value.nowPlayingTrack
        playbackOutputSwitchJob?.cancel()
        playbackStartJob?.cancel()
        val device = detachSonosPlayback()
        val session = sonosSession
        artworkJob?.cancel()
        if (devicePlayer.isInitialized()) {
            player.pause()
            player.clearMediaItems()
        }
        stopPlaybackForegroundService()
        userPreferencesStore.savePlaybackOutput(PlaybackOutput.Device)
        updateAppAndPlayer {
            it.copy(
                playbackOutput = PlaybackOutput.Device,
                playbackVolumePercent = userPreferencesStore.loadDevicePlaybackVolumePercent(),
                isPlaying = false,
                isPreparingPlayback = track != null,
                playbackOutputNotice = notice,
                status = notice ?: "出力: この端末"
            )
        }
        updateCurrentPlaybackPosition(positionMs)
        // Leaving the LAN must never block local playback on a remote Stop response.
        if (device != null) {
            sonosStopJob?.cancel()
            sonosStopJob = viewModelScope.launch {
                try {
                    sonosController.stop(device)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("AudixaSonos", "Could not stop Sonos ${device.host} during output switch", error)
                    if (sonosSession == session && notice == null) {
                        updateAppAndPlayer {
                            it.copy(playbackOutputNotice = "端末に切り替えましたが、Sonosの停止は確認できませんでした。${error.message}")
                        }
                    }
                }
            }
        }
        if (track == null) return
        playbackOutputSwitchJob = viewModelScope.launch {
            try {
                val localFile = file ?: repository.downloadAsset(track.audioAssetId)
                currentCoroutineContext().ensureActive()
                prepareDevicePlayback(localFile, track, positionMs, playWhenReady)
                updateAppAndPlayer {
                    it.copy(
                        isPreparingPlayback = false,
                        status = notice ?: if (playWhenReady) "再生中" else "この端末で再開できます"
                    )
                }
                repository.savePlaybackPosition(track, positionMs)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("AudixaSonos", "Could not prepare device playback for track=${track.id}", error)
                // Keep Device selected even if loading the local asset fails.
                updateAppAndPlayer {
                    it.copy(
                        isPreparingPlayback = false,
                        playbackOutputNotice = "端末での再生準備に失敗しました: ${error.message}",
                        status = "端末での再生準備に失敗しました: ${error.message}"
                    )
                }
            }
        }
    }

    private fun recoverFromSonosFailure(
        error: Exception,
        file: File? = sonosPlaybackFile,
        positionMs: Long = sonosBasePositionMs
    ) {
        Log.e("AudixaSonos", "Sonos unavailable; returning to paused device playback", error)
        returnToDevicePlayback(
            playWhenReady = false,
            file = file,
            positionMs = positionMs,
            notice = "Sonosでの再生を継続できないため、再生先をこの端末に戻しました。再生ボタンで再開できます。\n${error.message ?: error.javaClass.simpleName}"
        )
    }

    private suspend fun switchCurrentPlaybackToSonos(file: File, track: TrackEntity, positionMs: Long) {
        val previousDevice = sonosControlDevice
        playTrackOnSonos(file, track, positionMs)
        val nextDevice = sonosControlDevice
        if (previousDevice != null && previousDevice.host != nextDevice?.host) {
            runCatching { sonosController.stop(previousDevice) }
                .onFailure { Log.w("AudixaSonos", "Could not stop previous Sonos during output switch", it) }
        }
    }

    private suspend fun playTrackOnSonos(file: File, track: TrackEntity, startAtMs: Long) {
        sonosStopJob?.join()
        val device = selectedOrDiscoveredSonosDevice()
        val coordinator = sonosController.resolveCoordinator(device)
        val served = withContext(Dispatchers.IO) { sonosMediaServer.serve(file, coordinator.host) }
        val work = repository.getWork(track.workId)
        val metadata = SonosTrackMetadata(
            id = track.id,
            title = track.title,
            workTitle = work?.title,
            creatorLabel = creatorLabelForWork(track.workId),
            contentType = served.contentType
        )
        if (devicePlayer.isInitialized()) player.pause()
        startPlaybackForegroundService()
        Log.i("AudixaSonos", "Starting Sonos playback track=${track.id} room=${coordinator.roomName} host=${coordinator.host} url=${served.url}")
        try {
            sonosController.playUri(coordinator, served.url, metadata)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            stopPlaybackForegroundService()
            throw error
        }
        runCatching { sonosController.getVolume(coordinator) }
            .onSuccess { volume ->
                userPreferencesStore.saveSonosPlaybackVolumePercent(volume)
                updateAppAndPlayer { it.copy(playbackVolumePercent = volume) }
            }
            .onFailure { Log.w("AudixaSonos", "Could not read Sonos volume", it) }
        currentCoroutineContext().ensureActive()
        if (startAtMs > 0L) {
            sonosController.seekTo(coordinator, startAtMs)
        }
        sonosSession++
        sonosControlJob?.cancel()
        sonosPlaybackFile = file
        sonosPlaybackTrackId = track.id
        sonosActive = true
        sonosIsPlaying = true
        sonosControlDevice = coordinator
        sonosCurrentUri = served.url
        sonosBasePositionMs = startAtMs.coerceAtLeast(0L)
        sonosBaseElapsedRealtimeMs = SystemClock.elapsedRealtime()
        startSonosProgressLoop(track)
    }

    private suspend fun selectedOrDiscoveredSonosDevice(): SonosDevice {
        _uiState.value.selectedSonosDevice?.let { return it }
        val devices = sonosDiscovery.discover()
        val selected = devices.firstOrNull() ?: error("Sonosが見つかりません")
        userPreferencesStore.saveSonosDevice(selected)
        updateAppAndPlayer {
            it.copy(
                sonosDevices = devices,
                selectedSonosDevice = selected,
                playbackOutput = PlaybackOutput.Sonos
            )
        }
        return selected
    }

    private fun currentSonosPosition(): Long {
        val elapsed = if (sonosIsPlaying) SystemClock.elapsedRealtime() - sonosBaseElapsedRealtimeMs else 0L
        val duration = _playerUiState.value.nowPlayingTrack?.durationMs ?: Long.MAX_VALUE
        return (sonosBasePositionMs + elapsed).coerceIn(0L, duration.coerceAtLeast(0L))
    }

    private fun pauseSonosPlayback() {
        val device = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice ?: return
        launchSonosControl {
            sonosController.pause(device)
            sonosBasePositionMs = currentSonosPosition()
            sonosIsPlaying = false
            stopPlaybackForegroundService()
            updateAppAndPlayer { it.copy(isPlaying = false, status = "Sonosを停止") }
        }
    }

    private fun resumeSonosPlayback() {
        val device = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice ?: return
        launchSonosControl {
            sonosController.play(device)
            sonosBaseElapsedRealtimeMs = SystemClock.elapsedRealtime()
            sonosIsPlaying = true
            startPlaybackForegroundService()
            updateAppAndPlayer { it.copy(isPlaying = true, status = "Sonosで再生中") }
        }
    }

    private fun seekSonosTo(positionMs: Long) {
        val device = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice ?: return
        val track = _playerUiState.value.nowPlayingTrack
        val clamped = positionMs.coerceIn(0L, track?.durationMs ?: Long.MAX_VALUE)
        launchSonosControl {
            sonosController.seekTo(device, clamped)
            sonosBasePositionMs = clamped
            sonosBaseElapsedRealtimeMs = SystemClock.elapsedRealtime()
            updateCurrentPlaybackPosition(clamped)
            track?.let { repository.savePlaybackPosition(it, clamped) }
        }
    }

    private fun seekSonosRelative(deltaMs: Long) {
        val device = sonosControlDevice ?: _playerUiState.value.selectedSonosDevice ?: return
        val target = currentSonosPosition() + deltaMs
        val track = _playerUiState.value.nowPlayingTrack
        val clamped = target.coerceIn(0L, track?.durationMs ?: Long.MAX_VALUE)
        launchSonosControl {
            sonosController.seekRelative(device, deltaMs)
            sonosBasePositionMs = clamped
            sonosBaseElapsedRealtimeMs = SystemClock.elapsedRealtime()
            updateCurrentPlaybackPosition(clamped)
            track?.let { repository.savePlaybackPosition(it, clamped) }
        }
    }

    private fun launchSonosControl(block: suspend () -> Unit) {
        sonosControlJob?.cancel()
        sonosControlRevision++
        val session = sonosSession
        sonosControlJob = viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (sonosActive && sonosSession == session) recoverFromSonosFailure(error)
            }
        }
    }

    private fun startSonosProgressLoop(track: TrackEntity) {
        sonosPlaybackJob?.cancel()
        val session = sonosSession
        sonosPlaybackJob = viewModelScope.launch {
            var hasObservedActiveTransport = false
            while (sonosActive && sonosSession == session && _playerUiState.value.nowPlayingTrackId == track.id) {
                delay(1_000)
                if (sonosControlJob?.isActive == true) continue
                val device = sonosControlDevice ?: break
                val controlRevision = sonosControlRevision
                val snapshot = try {
                    sonosController.getPlaybackSnapshot(device)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (sonosActive && sonosSession == session) recoverFromSonosFailure(error)
                    break
                }
                currentCoroutineContext().ensureActive()
                if (sonosSession != session || sonosControlRevision != controlRevision) continue
                val estimatedPosition = currentSonosPosition()
                val wasPlayingLocally = sonosIsPlaying
                if (snapshot?.transportState?.isActive == true) {
                    hasObservedActiveTransport = true
                }
                val duration = snapshot?.durationMs?.takeIf { it > 0L }
                    ?: track.durationMs.takeIf { it > 0L }
                val shouldAdvance = shouldAdvanceSonosQueue(
                    transportState = snapshot?.transportState,
                    wasPlayingLocally = wasPlayingLocally,
                    hasObservedActiveTransport = hasObservedActiveTransport,
                    reportedPositionMs = snapshot?.positionMs,
                    estimatedPositionMs = estimatedPosition,
                    durationMs = duration
                )
                if (!shouldAdvance) {
                    applySonosPlaybackSnapshot(snapshot.transportState, snapshot.positionMs)
                }
                val position = effectiveSonosProgressPosition(
                    transportState = snapshot?.transportState,
                    reportedPositionMs = snapshot?.positionMs,
                    estimatedPositionMs = estimatedPosition
                )
                Log.i(
                    "AudixaSonos",
                    "Poll track=${track.id} state=${snapshot?.transportState} status=${snapshot?.transportStatus} " +
                        "reported=${snapshot?.positionMs} estimated=$estimatedPosition effective=$position " +
                        "duration=$duration shouldAdvance=$shouldAdvance uriMatches=${snapshot?.trackUri == sonosCurrentUri}"
                )
                updateCurrentPlaybackPosition(position)
                if (shouldAdvance) {
                    handlePlaybackCompleted(
                        trackId = track.id,
                        positionMs = duration ?: position,
                        playFile = ::playTrackFile,
                        origin = PlaybackCompletionOrigin.Sonos
                    )
                    break
                }
            }
        }
    }

    private fun applySonosPlaybackSnapshot(state: SonosTransportState, positionMs: Long?) {
        positionMs?.let { position ->
            sonosBasePositionMs = position.coerceAtLeast(0L)
            sonosBaseElapsedRealtimeMs = SystemClock.elapsedRealtime()
        }
        when (state) {
            SonosTransportState.Playing,
            SonosTransportState.Transitioning -> {
                val wasPlaying = sonosIsPlaying
                sonosIsPlaying = true
                if (!wasPlaying) {
                    startPlaybackForegroundService()
                }
                updateAppAndPlayer { it.copy(isPlaying = true) }
            }
            SonosTransportState.Paused,
            SonosTransportState.Stopped -> {
                val wasPlaying = sonosIsPlaying
                sonosIsPlaying = false
                if (wasPlaying) {
                    stopPlaybackForegroundService()
                }
                updateAppAndPlayer { it.copy(isPlaying = false) }
            }
            SonosTransportState.Unknown -> Unit
        }
    }

    private fun startPlaybackForegroundService() {
        if (playbackForegroundServiceRunning) return
        PlaybackForegroundService.start(getApplication())
        playbackForegroundServiceRunning = true
    }

    private fun stopPlaybackForegroundService() {
        if (!playbackForegroundServiceRunning) return
        PlaybackForegroundService.stop(getApplication())
        playbackForegroundServiceRunning = false
    }

    private suspend fun restartCurrent(track: TrackEntity, restart: () -> Unit) {
        repository.savePlaybackPosition(track, 0L, event = "restart")
        restart()
        val playbackState = repository.getPlaybackState(track.id)
        updateAppAndPlayer {
            it.copy(
                nowPlayingTrack = track,
                nowPlayingPlaybackState = playbackState,
                status = "トラックの先頭に戻りました"
            )
        }
    }
}

private fun AudixaUiState.playbackStateFor(track: TrackEntity): PlaybackStateEntity? =
    nowPlayingPlaybackState?.takeIf { it.trackId == track.id }
        ?: tracks.firstOrNull { it.track.id == track.id }?.state

private fun AudixaUiState.playbackSequence(): List<TrackEntity> =
    trackQueue

private fun AudixaUiState.playbackQueue(): PlaybackQueue =
    PlaybackQueue(playbackSequence(), nowPlayingTrackId)

private fun AudixaUiState.nextPlaybackTrack(): TrackEntity? =
    playbackQueue().next()

private fun AudixaUiState.previousPlaybackTrack(): TrackEntity? =
    playbackQueue().previous()

private fun parseEditTags(value: String): List<String> =
    value.split(',', '\n')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

private fun metadataSearchErrorMessage(error: Throwable): String {
    val type = error::class.java.simpleName.ifBlank { "Error" }
    val detail = error.message
        ?.takeIf { it.isNotBlank() }
        ?: error.cause?.message?.takeIf { it.isNotBlank() }
    return if (detail == null) {
        "メタデータ検索に失敗しました ($type)"
    } else {
        "メタデータ検索に失敗しました ($type): $detail"
    }
}

private fun listDensityStatusLabel(value: String): String =
    when (value) {
        "Comfortable" -> "標準"
        "Compact" -> "コンパクト"
        "Spacious" -> "広め"
        else -> value
    }

private fun artworkSizeStatusLabel(value: String): String =
    when (value) {
        "Small" -> "小"
        "Medium" -> "中"
        "Large" -> "大"
        else -> value
    }

private fun normalizeId(value: String): String =
    value.lowercase()
        .map { if (it.isLetterOrDigit()) it else '_' }
        .joinToString("")
        .trim('_')
        .replace(Regex("_+"), "_")
        .ifBlank { java.util.UUID.randomUUID().toString().replace("-", "") }
