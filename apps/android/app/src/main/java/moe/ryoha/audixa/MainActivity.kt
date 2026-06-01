package moe.ryoha.audixa

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import moe.ryoha.audixa.data.BookmarkEntity
import moe.ryoha.audixa.data.BookmarkRow
import moe.ryoha.audixa.data.CatalogSyncWorker
import moe.ryoha.audixa.data.PlaybackStateEntity
import moe.ryoha.audixa.data.SmartCollectionEntity
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkSearchRow
import moe.ryoha.audixa.ui.theme.AudixaInk
import moe.ryoha.audixa.ui.theme.AudixaLine
import moe.ryoha.audixa.ui.theme.AudixaMuted
import moe.ryoha.audixa.ui.theme.AudixaTeal
import moe.ryoha.audixa.ui.theme.AudixaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CatalogSyncWorker.schedule(this)
        setContent {
            val player = remember { ExoPlayer.Builder(this).build() }
            DisposableEffect(player) {
                onDispose { player.release() }
            }
            AudixaTheme {
                val viewModel: AudixaViewModel = viewModel()
                AudixaHome(
                    viewModel = viewModel,
                    onPlayTrack = { file, _, resumeAtMs ->
                        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                        player.prepare()
                        if (resumeAtMs > 0) {
                            player.seekTo(resumeAtMs)
                        }
                        player.play()
                    },
                    onCurrentPosition = { player.currentPosition.coerceAtLeast(0) },
                    onPause = { player.pause() },
                    onSeekRelative = { deltaMs ->
                        val duration = player.duration
                        val maxPosition = if (duration > 0) duration else Long.MAX_VALUE
                        player.seekTo((player.currentPosition + deltaMs).coerceIn(0L, maxPosition))
                    },
                    onSetPlaybackSpeed = { speed -> player.setPlaybackSpeed(speed) }
                )
            }
        }
    }
}

private enum class AppTab(val label: String, val icon: ImageVector) {
    Library("Library", Icons.Filled.LibraryMusic),
    Queue("Queue", Icons.Filled.PlaylistPlay),
    Settings("Settings", Icons.Filled.Settings)
}

private enum class ButtonTone {
    Primary,
    Secondary,
    Ghost
}

private enum class ActiveDialog {
    None,
    SearchOptions,
    Filters,
    Storage,
    SkipInterval,
    PlaybackSpeed,
    SleepTimer,
    ResumeBehavior,
    Theme,
    ListDensity,
    ArtworkSize,
    PlayerActions,
    UpNext
}

@Composable
fun AudixaHome(
    modifier: Modifier = Modifier,
    viewModel: AudixaViewModel = viewModel(),
    onPlayTrack: (File, TrackEntity, Long) -> Unit = { _, _, _ -> },
    onCurrentPosition: () -> Long = { 0L },
    onPause: () -> Unit = {},
    onSeekRelative: (Long) -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    AudixaHomeContent(
        modifier = modifier,
        state = uiState,
        onSync = viewModel::sync,
        onSetQuery = viewModel::setQuery,
        onToggleFilter = viewModel::toggleFilter,
        onSelectSmartCollection = viewModel::selectSmartCollection,
        onSelectWork = viewModel::selectWork,
        onSetQueueMode = viewModel::setQueueMode,
        onQueueFilteredWorks = viewModel::queueFilteredWorks,
        onQueueSelectedWork = viewModel::queueSelectedWork,
        onClearQueue = viewModel::clearQueue,
        onShuffleQueue = viewModel::shuffleCurrentQueue,
        onPlay = { track -> viewModel.playTrack(track, onPlayTrack) },
        onFavorite = viewModel::toggleFavorite,
        onQueueWork = viewModel::queueWork,
        onQueueTrack = viewModel::queueTrack,
        onPauseSave = { viewModel.pauseCurrent(onCurrentPosition(), onPause) },
        onSavePosition = { viewModel.saveCurrentPosition(onCurrentPosition()) },
        onSeekRelative = { deltaMs ->
            onSeekRelative(deltaMs)
            viewModel.saveCurrentPosition(onCurrentPosition())
        },
        onSkip = { viewModel.skipCurrent(onCurrentPosition(), onPause) },
        onSleepTimer = { minutes -> viewModel.setSleepTimer(minutes, onPause) },
        onCycleLibrarySort = viewModel::cycleLibrarySort,
        onToggleLibraryViewMode = viewModel::toggleLibraryViewMode,
        onSetSkipInterval = viewModel::setSkipIntervalSeconds,
        onSetPlaybackSpeed = { speed ->
            onSetPlaybackSpeed(speed)
            viewModel.setPlaybackSpeed(speed)
        },
        onSetResumeBehavior = viewModel::setResumeBehavior,
        onSetThemeMode = viewModel::setThemeMode,
        onSetListDensity = viewModel::setListDensity,
        onSetArtworkSize = viewModel::setArtworkSize,
        onSetShowTags = viewModel::setShowTags,
        onSetShowCreatorLabels = viewModel::setShowCreatorLabels,
        onSetExplicitContent = viewModel::setExplicitContent,
        onSetAutoUpdateMetadata = viewModel::setAutoUpdateMetadata,
        onClearCachedAssets = viewModel::clearCachedAssets,
        onSetBookmarkMemo = viewModel::setBookmarkMemo,
        onAddBookmark = { viewModel.addBookmarkAtCurrentPosition(onCurrentPosition()) }
    )
}

@Composable
private fun AudixaHomeContent(
    modifier: Modifier = Modifier,
    state: AudixaUiState,
    onSync: () -> Unit,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onSelectWork: (String) -> Unit,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueFilteredWorks: () -> Unit,
    onQueueSelectedWork: () -> Unit,
    onClearQueue: () -> Unit,
    onShuffleQueue: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueWork: (String) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSkip: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onCycleLibrarySort: () -> Unit,
    onToggleLibraryViewMode: () -> Unit,
    onSetSkipInterval: (Int) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetResumeBehavior: (String) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetListDensity: (String) -> Unit,
    onSetArtworkSize: (String) -> Unit,
    onSetShowTags: (Boolean) -> Unit,
    onSetShowCreatorLabels: (Boolean) -> Unit,
    onSetExplicitContent: (Boolean) -> Unit,
    onSetAutoUpdateMetadata: (Boolean) -> Unit,
    onClearCachedAssets: () -> Unit,
    onSetBookmarkMemo: (String) -> Unit,
    onAddBookmark: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.Library.name) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var activeDialogName by rememberSaveable { mutableStateOf(ActiveDialog.None.name) }
    var actionWorkId by rememberSaveable { mutableStateOf<String?>(null) }
    var actionTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val tab = AppTab.valueOf(selectedTab)
    val activeDialog = ActiveDialog.valueOf(activeDialogName)
    val selectedWork = state.selectedWork()
    val actionWork = actionWorkId?.let { id -> state.workRows.firstOrNull { it.work.id == id }?.work }
    val actionTrack = actionTrackId?.let { id -> state.tracks.map { it.track }.plus(state.trackQueue).firstOrNull { it.id == id } }
    val closeDialog = {
        activeDialogName = ActiveDialog.None.name
        actionWorkId = null
        actionTrackId = null
    }

    AudixaDialogs(
        activeDialog = activeDialog,
        state = state,
        actionWork = actionWork,
        actionTrack = actionTrack,
        onClose = closeDialog,
        onSetQuery = onSetQuery,
        onToggleFilter = onToggleFilter,
        onSelectSmartCollection = onSelectSmartCollection,
        onSelectWork = onSelectWork,
        onQueueWork = onQueueWork,
        onQueueTrack = onQueueTrack,
        onPlay = onPlay,
        onFavorite = onFavorite,
        onQueueSelectedWork = onQueueSelectedWork,
        onSetQueueMode = onSetQueueMode,
        onSavePosition = onSavePosition,
        onSleepTimer = onSleepTimer,
        onSetSkipInterval = onSetSkipInterval,
        onSetPlaybackSpeed = onSetPlaybackSpeed,
        onSetResumeBehavior = onSetResumeBehavior,
        onSetThemeMode = onSetThemeMode,
        onSetListDensity = onSetListDensity,
        onSetArtworkSize = onSetArtworkSize,
        onClearCachedAssets = onClearCachedAssets
    )

    if (showPlayer) {
        NowPlayingScreen(
            modifier = modifier,
            state = state,
            selectedWork = selectedWork,
            onBack = { showPlayer = false },
            onSetQueueMode = onSetQueueMode,
            onQueueSelectedWork = onQueueSelectedWork,
            onPlay = onPlay,
            onFavorite = onFavorite,
            onPauseSave = onPauseSave,
            onSavePosition = onSavePosition,
            onSeekRelative = onSeekRelative,
            onSkip = onSkip,
            onOpenDialog = {
                actionWorkId = null
                actionTrackId = null
                activeDialogName = it.name
            },
            onSetBookmarkMemo = onSetBookmarkMemo,
            onAddBookmark = onAddBookmark
        )
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
            ) {
                MiniPlayerBar(
                    state = state,
                    selectedWork = selectedWork,
                    onOpenPlayer = { showPlayer = true },
                    onPauseSave = onPauseSave,
                    onSeekRelative = onSeekRelative,
                    onSkip = onSkip
                )
                BottomNav(
                    selectedTab = tab,
                    onSelect = { selectedTab = it.name }
                )
            }
        }
    ) { innerPadding ->
        when (tab) {
            AppTab.Library -> LibraryScreen(
                state = state,
                contentPadding = innerPadding,
                onSetQuery = onSetQuery,
                onToggleFilter = onToggleFilter,
                onSelectSmartCollection = onSelectSmartCollection,
                onSelectWork = onSelectWork,
                onQueueWork = onQueueWork,
                onOpenWorkActions = {
                    actionTrackId = null
                    actionWorkId = it
                    activeDialogName = ActiveDialog.PlayerActions.name
                },
                onQueueFilteredWorks = onQueueFilteredWorks,
                onCycleLibrarySort = onCycleLibrarySort,
                onToggleLibraryViewMode = onToggleLibraryViewMode,
                onOpenDialog = { activeDialogName = it.name },
                onOpenPlayer = { showPlayer = true }
            )

            AppTab.Queue -> QueueScreen(
                state = state,
                selectedWork = selectedWork,
                contentPadding = innerPadding,
                onSetQueueMode = onSetQueueMode,
                onQueueSelectedWork = onQueueSelectedWork,
                onClearQueue = onClearQueue,
                onShuffleQueue = onShuffleQueue,
                onPlay = onPlay,
                onFavorite = onFavorite,
                onQueueTrack = onQueueTrack,
                onOpenTrackActions = {
                    actionWorkId = null
                    actionTrackId = it
                    activeDialogName = ActiveDialog.PlayerActions.name
                },
                onOpenPlayer = { showPlayer = true }
            )

            AppTab.Settings -> SettingsScreen(
                state = state,
                contentPadding = innerPadding,
                onSync = onSync,
                onOpenDialog = { activeDialogName = it.name },
                onSetShowTags = onSetShowTags,
                onSetShowCreatorLabels = onSetShowCreatorLabels,
                onSetExplicitContent = onSetExplicitContent,
                onSetAutoUpdateMetadata = onSetAutoUpdateMetadata
            )
        }
    }
}

@Composable
private fun AudixaDialogs(
    activeDialog: ActiveDialog,
    state: AudixaUiState,
    actionWork: WorkEntity?,
    actionTrack: TrackEntity?,
    onClose: () -> Unit,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onSelectWork: (String) -> Unit,
    onQueueWork: (String) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onSetQueueMode: (QueueMode) -> Unit,
    onSavePosition: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onSetSkipInterval: (Int) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetResumeBehavior: (String) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetListDensity: (String) -> Unit,
    onSetArtworkSize: (String) -> Unit,
    onClearCachedAssets: () -> Unit
) {
    when (activeDialog) {
        ActiveDialog.None -> Unit
        ActiveDialog.SearchOptions -> ActionDialog("Search options", onClose) {
            DialogAction("Clear search", enabled = state.query.isNotBlank()) {
                onSetQuery("")
                onClose()
            }
            DialogAction("Show all works") {
                onSetQuery("")
                onSelectSmartCollection(null)
                onClose()
            }
            DialogAction("Only in progress") {
                if (LibraryFilter.InProgress !in state.activeFilters) onToggleFilter(LibraryFilter.InProgress)
                onClose()
            }
            DialogAction("Only favorites") {
                if (LibraryFilter.Favorite !in state.activeFilters) onToggleFilter(LibraryFilter.Favorite)
                onClose()
            }
        }
        ActiveDialog.Filters -> ActionDialog("Filters", onClose) {
            LibraryFilter.entries.forEach { filter ->
                DialogAction(
                    text = if (filter in state.activeFilters) "✓ ${filter.label}" else filter.label
                ) {
                    onToggleFilter(filter)
                }
            }
            state.smartCollections.forEach { collection ->
                DialogAction(
                    text = if (state.selectedSmartCollectionId == collection.id) "✓ ${collection.name}" else collection.name
                ) {
                    onSelectSmartCollection(if (state.selectedSmartCollectionId == collection.id) null else collection.id)
                }
            }
        }
        ActiveDialog.Storage -> ActionDialog("Storage", onClose) {
            DialogAction("Clear cached audio") {
                onClearCachedAssets()
                onClose()
            }
        }
        ActiveDialog.SkipInterval -> NumberChoiceDialog(
            title = "Skip interval",
            options = listOf(10, 15, 30, 45, 60),
            current = state.preferences.skipIntervalSeconds,
            suffix = " seconds",
            onSelect = onSetSkipInterval,
            onClose = onClose
        )
        ActiveDialog.PlaybackSpeed -> SpeedChoiceDialog(
            current = state.preferences.playbackSpeed,
            onSelect = onSetPlaybackSpeed,
            onClose = onClose
        )
        ActiveDialog.SleepTimer -> NumberChoiceDialog(
            title = "Sleep timer",
            options = listOf(0, 15, 30, 45, 60),
            current = state.sleepTimerMinutes ?: 0,
            suffix = " minutes",
            zeroLabel = "Off",
            onSelect = { minutes -> onSleepTimer(minutes.takeIf { it > 0 }) },
            onClose = onClose
        )
        ActiveDialog.ResumeBehavior -> TextChoiceDialog(
            title = "Resume behavior",
            options = listOf("Ask", "Always resume", "Start from beginning"),
            current = state.preferences.resumeBehavior,
            onSelect = onSetResumeBehavior,
            onClose = onClose
        )
        ActiveDialog.Theme -> TextChoiceDialog(
            title = "Theme",
            options = listOf("System", "Light", "Dark"),
            current = state.preferences.themeMode,
            onSelect = onSetThemeMode,
            onClose = onClose
        )
        ActiveDialog.ListDensity -> TextChoiceDialog(
            title = "List density",
            options = listOf("Comfortable", "Compact", "Spacious"),
            current = state.preferences.listDensity,
            onSelect = onSetListDensity,
            onClose = onClose
        )
        ActiveDialog.ArtworkSize -> TextChoiceDialog(
            title = "Artwork size",
            options = listOf("Small", "Medium", "Large"),
            current = state.preferences.artworkSize,
            onSelect = onSetArtworkSize,
            onClose = onClose
        )
        ActiveDialog.PlayerActions -> ActionDialog("Actions", onClose) {
            when {
                actionWork != null -> {
                    DialogAction("Select work") {
                        onSelectWork(actionWork.id)
                        onClose()
                    }
                    DialogAction("Queue work") {
                        onQueueWork(actionWork.id)
                        onClose()
                    }
                }
                actionTrack != null -> {
                    DialogAction("Play track") {
                        onPlay(actionTrack)
                        onClose()
                    }
                    DialogAction("Queue track") {
                        onQueueTrack(actionTrack)
                        onClose()
                    }
                    DialogAction("Favorite track") {
                        onFavorite(actionTrack)
                        onClose()
                    }
                }
                else -> {
                    DialogAction("Save position", enabled = state.nowPlayingTrack != null) {
                        onSavePosition()
                        onClose()
                    }
                    DialogAction("Queue selected work", enabled = state.selectedWorkId != null) {
                        onQueueSelectedWork()
                        onClose()
                    }
                    DialogAction("Use track queue") {
                        onSetQueueMode(QueueMode.Track)
                        onClose()
                    }
                    state.nowPlayingTrack?.let { track ->
                        DialogAction("Favorite track") {
                            onFavorite(track)
                            onClose()
                        }
                    }
                }
            }
        }
        ActiveDialog.UpNext -> ActionDialog("Up Next", onClose) {
            val tracks = state.trackQueue.ifEmpty { state.tracks.map { it.track }.drop(1) }
            if (tracks.isEmpty()) {
                Text("Queue is empty", color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
            } else {
                tracks.forEach { track ->
                    DialogAction("${track.trackIndex}. ${track.title}") {
                        onPlay(track)
                        onClose()
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionDialog(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, color = AudixaInk, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text("Close", color = AudixaTeal)
            }
        }
    )
}

@Composable
private fun DialogAction(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    TonalButton(
        text = text,
        enabled = enabled,
        tone = ButtonTone.Secondary,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun NumberChoiceDialog(
    title: String,
    options: List<Int>,
    current: Int,
    suffix: String,
    zeroLabel: String? = null,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit
) {
    ActionDialog(title, onClose) {
        options.forEach { value ->
            val label = if (value == 0 && zeroLabel != null) zeroLabel else "$value$suffix"
            DialogAction(if (value == current) "✓ $label" else label) {
                onSelect(value)
                onClose()
            }
        }
    }
}

@Composable
private fun SpeedChoiceDialog(
    current: Float,
    onSelect: (Float) -> Unit,
    onClose: () -> Unit
) {
    ActionDialog("Playback speed", onClose) {
        listOf(0.75f, 0.9f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
            val label = "%.2f×".format(speed)
            DialogAction(if (kotlin.math.abs(speed - current) < 0.01f) "✓ $label" else label) {
                onSelect(speed)
                onClose()
            }
        }
    }
}

@Composable
private fun TextChoiceDialog(
    title: String,
    options: List<String>,
    current: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit
) {
    ActionDialog(title, onClose) {
        options.forEach { option ->
            DialogAction(if (option == current) "✓ $option" else option) {
                onSelect(option)
                onClose()
            }
        }
    }
}

@Composable
private fun ScreenHeader(
    subtitle: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = if (subtitle == null) 16.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Audixa",
            color = AudixaInk,
            style = MaterialTheme.typography.displayMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        subtitle?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LibraryScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onSelectWork: (String) -> Unit,
    onQueueWork: (String) -> Unit,
    onOpenWorkActions: (String) -> Unit,
    onQueueFilteredWorks: () -> Unit,
    onCycleLibrarySort: () -> Unit,
    onToggleLibraryViewMode: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit,
    onOpenPlayer: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 24.dp,
            top = contentPadding.calculateTopPadding(),
            end = 24.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            ScreenHeader()
        }
        item {
            SearchBlock(
                query = state.query,
                onSetQuery = onSetQuery,
                onOpenOptions = { onOpenDialog(ActiveDialog.SearchOptions) }
            )
        }
        item {
            LibraryControls(
                state = state,
                onToggleFilter = onToggleFilter,
                onSelectSmartCollection = onSelectSmartCollection,
                onOpenFilters = { onOpenDialog(ActiveDialog.Filters) }
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${state.filteredRows.size} Works",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onCycleLibrarySort) {
                    Icon(Icons.Filled.Sort, contentDescription = "Sort by ${state.librarySortMode.label}", tint = AudixaTeal, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onToggleLibraryViewMode) {
                    Icon(
                        Icons.Filled.GridView,
                        contentDescription = "Toggle view",
                        tint = if (state.libraryViewMode == LibraryViewMode.Grid) AudixaTeal else AudixaMuted,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        if (state.filteredRows.isEmpty()) {
            item {
                EmptyState(
                    title = if (state.query.isBlank() && state.activeFilters.isEmpty()) "No works yet" else "No matches",
                    body = if (state.workRows.isEmpty()) {
                        "デスクトップで登録した Work を同期するとここに表示されます。"
                    } else {
                        "検索語やフィルターを減らしてください。"
                    }
                )
            }
        } else if (state.libraryViewMode == LibraryViewMode.Grid) {
            items(state.filteredRows.chunked(2), key = { row -> row.joinToString("|") { it.work.id } }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { workRow ->
                        WorkGridTile(
                            row = workRow,
                            onClick = {
                                onSelectWork(workRow.work.id)
                                if (workRow.work.id == state.selectedWorkId) {
                                    onOpenPlayer()
                                }
                            },
                            onQueue = { onQueueWork(workRow.work.id) },
                            onMore = { onOpenWorkActions(workRow.work.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (row.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            items(state.filteredRows, key = { it.work.id }) { row ->
                WorkListRow(
                    row = row,
                    selected = row.work.id == state.selectedWorkId,
                    onClick = {
                        onSelectWork(row.work.id)
                        if (row.work.id == state.selectedWorkId) {
                            onOpenPlayer()
                        }
                    },
                    onMore = { onOpenWorkActions(row.work.id) }
                )
            }
        }
        if (state.filteredWorks.isNotEmpty()) {
            item {
                TonalButton(
                    text = "Queue visible works",
                    icon = Icons.Filled.PlaylistPlay,
                    tone = ButtonTone.Secondary,
                    onClick = onQueueFilteredWorks,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SearchBlock(
    query: String,
    onSetQuery: (String) -> Unit,
    onOpenOptions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onSetQuery,
            modifier = Modifier
                .weight(1f)
                .height(58.dp),
            singleLine = true,
            placeholder = {
                Text(
                    "Search works, creators, genres...",
                    color = AudixaMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AudixaInk) },
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AudixaLine,
                unfocusedBorderColor = AudixaLine,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = AudixaTeal,
                focusedTextColor = AudixaInk,
                unfocusedTextColor = AudixaInk
            )
        )
        IconButton(
            onClick = onOpenOptions,
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .border(1.dp, AudixaLine, CircleShape)
        ) {
            Icon(Icons.Filled.Tune, contentDescription = "Search options", tint = AudixaInk)
        }
    }
}

@Composable
private fun LibraryControls(
    state: AudixaUiState,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onOpenFilters: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChipButton(
            label = "Works",
            icon = Icons.Filled.Sort,
            selected = state.selectedSmartCollectionId == null,
            onClick = { onSelectSmartCollection(null) },
            modifier = Modifier.weight(0.95f)
        )
        val collection = state.smartCollections.firstOrNull {
            it.id == state.selectedSmartCollectionId
        } ?: state.smartCollections.firstOrNull()
        FilterChipButton(
            label = "Recently Played",
            icon = Icons.Filled.Sort,
            selected = state.selectedSmartCollectionId != null,
            onClick = {
                val next = collection?.id
                onSelectSmartCollection(if (state.selectedSmartCollectionId == next) null else next)
            },
            modifier = Modifier.weight(1.45f)
        )
        FilterChipButton(
            label = "Filter",
            icon = Icons.Filled.FilterList,
            selected = state.activeFilters.isNotEmpty(),
            onClick = {
                onToggleFilter(LibraryFilter.InProgress)
                onOpenFilters()
            },
            modifier = Modifier.weight(0.95f)
        )
    }
}

@Composable
private fun WorkListRow(
    row: WorkSearchRow,
    selected: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val work = row.work
    val progress = row.estimatedProgress()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(if (selected) Color(0x1416B8B2) else Color.Transparent)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = work.title,
            workId = work.id,
            modifier = Modifier.size(74.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                work.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                work.originalTitle ?: work.kindLabel(),
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Capsule(text = work.kindLabel())
                Text(
                    "${work.trackCount} tracks  •  ${formatDuration(row.totalDurationHint())}",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Work actions", tint = AudixaMuted, modifier = Modifier.size(22.dp))
            }
            if (row.favorite) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(AudixaTeal),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✓", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            } else if (progress > 0f) {
                ProgressWithPercent(progress = progress)
            }
        }
    }
}

@Composable
private fun WorkGridTile(
    row: WorkSearchRow,
    onClick: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val work = row.work
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CoverArt(title = work.title, workId = work.id, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Text(work.title, color = AudixaInk, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(work.kindLabel(), color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onQueue, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.PlaylistPlay, contentDescription = "Queue work", tint = AudixaInk, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onMore, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Work actions", tint = AudixaMuted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun QueueScreen(
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    contentPadding: PaddingValues,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onClearQueue: () -> Unit,
    onShuffleQueue: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onOpenTrackActions: (String) -> Unit,
    onOpenPlayer: () -> Unit
) {
    val visibleQueue = if (state.trackQueue.isNotEmpty()) state.trackQueue else state.tracks.map { it.track }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 24.dp,
            top = contentPadding.calculateTopPadding(),
            end = 24.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            ScreenHeader(subtitle = "Queue")
            Text(
                "Now playing and up next",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 0.dp)
            )
        }
        item {
            NowPlayingCard(
                state = state,
                selectedWork = selectedWork,
                onClick = onOpenPlayer
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalButton(
                    text = "Clear queue",
                    icon = Icons.Filled.Delete,
                    enabled = state.workQueue.isNotEmpty() || state.trackQueue.isNotEmpty(),
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onClearQueue
                )
                TonalButton(
                    text = "Shuffle",
                    icon = Icons.Filled.Shuffle,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onSetQueueMode(QueueMode.Track)
                        onShuffleQueue()
                    }
                )
                TonalButton(
                    text = "Play next",
                    icon = Icons.Filled.SkipNext,
                    enabled = selectedWork != null,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onQueueSelectedWork
                )
            }
        }
        item {
            Text("Up Next", color = AudixaMuted, style = MaterialTheme.typography.bodyLarge)
        }
        if (visibleQueue.isEmpty()) {
            item {
                EmptyState(
                    title = "Queue is empty",
                    body = "Library で Work を選ぶと Queue に追加できます。"
                )
            }
        } else {
            items(visibleQueue, key = { it.id }) { track ->
                QueueTrackRow(
                    track = track,
                    isPlaying = track.id == state.nowPlayingTrackId,
                    onPlay = { onPlay(track) },
                    onQueue = { onOpenTrackActions(track.id) }
                )
            }
        }
    }
}

@Composable
private fun NowPlayingCard(
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    onClick: () -> Unit
) {
    val currentTrack = state.nowPlayingTrack ?: state.tracks.firstOrNull()?.track
    val playbackState = state.currentPlaybackState()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = Color.Transparent,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, AudixaLine)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverArt(
                    title = selectedWork?.title ?: currentTrack?.title ?: "Audixa",
                    workId = selectedWork?.id ?: currentTrack?.workId,
                    modifier = Modifier.size(94.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        selectedWork?.title ?: currentTrack?.title ?: "Nothing playing",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        selectedWork?.originalTitle ?: selectedWork?.kindLabel() ?: "Select a Work",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Capsule(text = selectedWork?.kindLabel() ?: "Work")
                        Text(
                            formatDuration(currentTrack?.durationMs ?: selectedWork?.durationHint() ?: 0),
                            color = AudixaMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(AudixaTeal),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
            ProgressLine(
                progress = playbackProgress(playbackState?.positionMs ?: 0, currentTrack?.durationMs ?: 0),
                modifier = Modifier.fillMaxWidth()
            )
            Row {
                Text(
                    "${formatDuration(playbackState?.positionMs ?: 0)} / ${formatDuration(currentTrack?.durationMs ?: 0)}",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    track: TrackEntity,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onQueue: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPlaying) Color(0x1416B8B2) else Color.Transparent)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⋮⋮", color = AudixaMuted, style = MaterialTheme.typography.titleMedium)
        CoverArt(title = track.title, workId = track.workId, modifier = Modifier.size(62.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                track.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.contentTags.ifBlank { track.spokenLanguage ?: "Track" },
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(formatDuration(track.durationMs), color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onPlay) {
            Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = AudixaInk)
        }
        IconButton(onClick = onQueue) {
            Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = AudixaMuted)
        }
    }
}

@Composable
private fun SettingsScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onSync: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit,
    onSetShowTags: (Boolean) -> Unit,
    onSetShowCreatorLabels: (Boolean) -> Unit,
    onSetExplicitContent: (Boolean) -> Unit,
    onSetAutoUpdateMetadata: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 24.dp,
            top = contentPadding.calculateTopPadding(),
            end = 24.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeader(subtitle = "Settings")
        }
        item {
            SettingsCard {
                SettingsHeaderRow(
                    icon = Icons.Filled.CloudDone,
                    title = "Sync",
                    detail = state.syncLabel()
                ) {
                    Capsule(text = if (state.isSyncing) "Syncing" else "Up to date", filled = true)
                    TonalButton(
                        text = "Sync now",
                        tone = ButtonTone.Secondary,
                        enabled = !state.isSyncing,
                        onClick = onSync
                    )
                }
            }
        }
        item {
            SettingsCard {
                SettingsHeaderRow(icon = Icons.Filled.Folder, title = "Storage", detail = "24.6 GB used of 64 GB")
                ProgressLine(progress = 0.38f, modifier = Modifier.fillMaxWidth())
                SettingsLine("Manage storage", null, onClick = { onOpenDialog(ActiveDialog.Storage) })
            }
        }
        item {
            SettingsCard {
                SettingsHeaderRow(icon = Icons.Filled.PlayArrow, title = "Playback")
                SettingsLine("Skip interval", "${state.preferences.skipIntervalSeconds} seconds", onClick = { onOpenDialog(ActiveDialog.SkipInterval) })
                SettingsLine("Playback speed", "%.2f×".format(state.preferences.playbackSpeed), onClick = { onOpenDialog(ActiveDialog.PlaybackSpeed) })
                SettingsLine("Sleep timer", state.sleepTimerMinutes?.let { "$it minutes" } ?: "Off", onClick = { onOpenDialog(ActiveDialog.SleepTimer) })
                SettingsLine("Resume behavior", state.preferences.resumeBehavior, onClick = { onOpenDialog(ActiveDialog.ResumeBehavior) })
            }
        }
        item {
            SettingsCard {
                SettingsHeaderRow(icon = Icons.Filled.Palette, title = "Appearance")
                SettingsLine("Theme", state.preferences.themeMode, onClick = { onOpenDialog(ActiveDialog.Theme) })
                SettingsLine("List density", state.preferences.listDensity, onClick = { onOpenDialog(ActiveDialog.ListDensity) })
                SettingsLine("Artwork size", state.preferences.artworkSize, onClick = { onOpenDialog(ActiveDialog.ArtworkSize) })
            }
        }
        item {
            SettingsCard {
                SettingsHeaderRow(icon = Icons.Filled.Tune, title = "Library / Metadata")
                SettingsSwitchLine("Show tags", state.preferences.showTags, onCheckedChange = onSetShowTags)
                SettingsSwitchLine("Show creator labels", state.preferences.showCreatorLabels, onCheckedChange = onSetShowCreatorLabels)
                SettingsSwitchLine("Explicit content", state.preferences.explicitContent, onCheckedChange = onSetExplicitContent)
                SettingsSwitchLine("Auto-update metadata", state.preferences.autoUpdateMetadata, onCheckedChange = onSetAutoUpdateMetadata)
            }
        }
    }
}

@Composable
private fun NowPlayingScreen(
    modifier: Modifier,
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    onBack: () -> Unit,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSkip: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit,
    onSetBookmarkMemo: (String) -> Unit,
    onAddBookmark: () -> Unit
) {
    val track = state.nowPlayingTrack ?: state.tracks.firstOrNull()?.track
    val playbackState = state.currentPlaybackState()
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = AudixaInk)
                }
                Text(
                    "Now Playing",
                    modifier = Modifier.weight(1f),
                    color = AudixaInk,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                IconButton(onClick = { onSetQueueMode(QueueMode.Track) }) {
                    Icon(Icons.Filled.PlaylistPlay, contentDescription = "Queue", tint = AudixaInk)
                }
                IconButton(onClick = { onOpenDialog(ActiveDialog.PlayerActions) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = AudixaInk)
                }
            }
        }
        item {
            CoverArt(
                title = selectedWork?.title ?: track?.title ?: "Audixa",
                workId = selectedWork?.id ?: track?.workId,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .aspectRatio(1f),
                large = true
            )
        }
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    selectedWork?.title ?: track?.title ?: "Nothing playing",
                    color = AudixaInk,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    selectedWork?.originalTitle ?: selectedWork?.kindLabel() ?: track?.contentTags ?: "Select a Work",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Capsule(
                    text = "${selectedWork?.kindLabel() ?: "Work"}  •  ${selectedWork?.trackCount ?: state.tracks.size} episodes  •  ${formatDuration(track?.durationMs ?: selectedWork?.durationHint() ?: 0)}"
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProgressLine(
                    progress = playbackProgress(playbackState?.positionMs ?: 0, track?.durationMs ?: 0),
                    modifier = Modifier.fillMaxWidth()
                )
                Row {
                    Text(formatDuration(playbackState?.positionMs ?: 0), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    Text(formatDuration(track?.durationMs ?: 0), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onSavePosition) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Save position", tint = AudixaInk, modifier = Modifier.size(30.dp))
                }
                CircleAction(text = "10", onClick = { onSeekRelative(-10_000L) })
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(AudixaTeal)
                        .clickable(onClick = onPauseSave),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Pause, contentDescription = "Pause", tint = Color.White, modifier = Modifier.size(38.dp))
                }
                CircleAction(text = state.preferences.skipIntervalSeconds.toString(), onClick = { onSeekRelative(state.preferences.skipIntervalSeconds * 1000L) })
                IconButton(onClick = onSkip) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Skip", tint = AudixaInk, modifier = Modifier.size(30.dp))
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PlayerToolButton("%.2f×".format(state.preferences.playbackSpeed), "Speed", Icons.Filled.Speed, Modifier.weight(1f), onClick = {
                    onOpenDialog(ActiveDialog.PlaybackSpeed)
                })
                PlayerToolButton("Sleep Timer", null, Icons.Outlined.Timer, Modifier.weight(1f), onClick = {
                    onOpenDialog(ActiveDialog.SleepTimer)
                })
                PlayerToolButton("Queue", null, Icons.Filled.PlaylistPlay, Modifier.weight(1f), onClick = onQueueSelectedWork)
                PlayerToolButton("Favorite", null, Icons.Filled.FavoriteBorder, Modifier.weight(1f), onClick = {
                    track?.let(onFavorite)
                })
            }
        }
        item {
            UpNextBlock(state = state, onShowAll = { onOpenDialog(ActiveDialog.UpNext) })
        }
        item {
            BookmarkComposer(
                memo = state.bookmarkMemo,
                enabled = state.nowPlayingTrack != null,
                onMemoChange = onSetBookmarkMemo,
                onSave = onAddBookmark
            )
        }
    }
}

@Composable
private fun MiniPlayerBar(
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    onOpenPlayer: () -> Unit,
    onPauseSave: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSkip: () -> Unit
) {
    val title = state.nowPlaying ?: selectedWork?.title ?: "Select a Work"
    val subtitle = selectedWork?.originalTitle ?: selectedWork?.kindLabel() ?: "Audixa"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(MaterialTheme.colorScheme.background)
            .clickable(onClick = onOpenPlayer)
    ) {
        ProgressLine(progress = playbackProgress(state.currentPlaybackState()?.positionMs ?: 0, state.nowPlayingTrack?.durationMs ?: 0))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverArt(title = title, modifier = Modifier.size(54.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { onSeekRelative(-state.preferences.skipIntervalSeconds * 1000L) }, enabled = state.nowPlayingTrack != null) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Rewind", tint = AudixaInk, modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onPauseSave, enabled = state.nowPlayingTrack != null) {
                Icon(Icons.Filled.Pause, contentDescription = "Pause", tint = AudixaInk, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = onSkip, enabled = state.nowPlayingTrack != null) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Skip", tint = AudixaInk, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun BottomNav(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .background(MaterialTheme.colorScheme.background),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) AudixaTeal else AudixaMuted,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    tab.label,
                    color = if (selected) AudixaTeal else AudixaMuted,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CoverArt(
    title: String,
    workId: String? = null,
    modifier: Modifier = Modifier,
    large: Boolean = false
) {
    val context = LocalContext.current
    val coverBitmap = remember(workId) {
        workId?.let {
            runCatching {
                context.assets.open("covers/$it/front.jpg").use { input ->
                    BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    val palette = remember(title) { coverPalette(title) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (large) 16.dp else 8.dp))
            .background(Brush.linearGradient(palette)),
        contentAlignment = Alignment.Center
    ) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            return@Box
        }

        Text(
            title.initials(),
            color = Color.White.copy(alpha = 0.92f),
            style = if (large) MaterialTheme.typography.displayMedium else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TonalButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: ButtonTone = ButtonTone.Primary,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val background = when (tone) {
        ButtonTone.Primary -> AudixaTeal
        ButtonTone.Secondary -> Color.Transparent
        ButtonTone.Ghost -> Color.Transparent
    }
    val border = when (tone) {
        ButtonTone.Primary -> AudixaTeal
        ButtonTone.Secondary -> AudixaLine
        ButtonTone.Ghost -> Color.Transparent
    }
    val foreground = when (tone) {
        ButtonTone.Primary -> Color.White
        ButtonTone.Secondary -> AudixaInk
        ButtonTone.Ghost -> AudixaTeal
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) background else background.copy(alpha = 0.35f))
            .border(1.dp, border, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let {
            Icon(it, contentDescription = null, tint = foreground, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text,
            color = if (enabled) foreground else foreground.copy(alpha = 0.5f),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FilterChipButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x10FFFFFF) else Color.Transparent)
            .border(1.dp, AudixaLine, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = AudixaInk,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(7.dp))
        Icon(icon, contentDescription = null, tint = AudixaInk, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Capsule(
    text: String,
    filled: Boolean = false
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (filled) Color(0x3316B8B2) else Color.Transparent)
            .border(1.dp, if (filled) Color.Transparent else AudixaLine, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, color = if (filled) AudixaTeal else AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun ProgressLine(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(4.dp)
            .clip(CircleShape)
            .background(AudixaLine)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(AudixaTeal)
            )
        }
    }
}

@Composable
private fun ProgressWithPercent(progress: Float) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProgressLine(progress = progress, modifier = Modifier.width(54.dp))
        Text("${(progress * 100).toInt()}%", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
private fun SettingsHeaderRow(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(28.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium)
            detail?.let { Text(it, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
private fun SettingsLine(
    label: String,
    value: String?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = AudixaInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        value?.let { Text(it, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium) }
        Text("›", color = AudixaMuted, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun SettingsSwitchLine(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = AudixaInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CircleAction(
    text: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = AudixaInk, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PlayerToolButton(
    primary: String,
    secondary: String?,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (secondary == null) {
            Icon(icon, contentDescription = null, tint = AudixaInk, modifier = Modifier.size(26.dp))
            Text(primary, color = AudixaInk, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(primary, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(secondary, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
private fun BookmarkComposer(
    memo: String,
    enabled: Boolean,
    onMemoChange: (String) -> Unit,
    onSave: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Bookmark Memo", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = memo,
                onValueChange = onMemoChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Memo at current position") },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AudixaLine,
                    unfocusedBorderColor = AudixaLine,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = AudixaTeal
                )
            )
            TonalButton(text = "Save", enabled = enabled, onClick = onSave)
        }
    }
}

@Composable
private fun UpNextBlock(
    state: AudixaUiState,
    onShowAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Up Next", color = AudixaInk, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onShowAll) {
                Text("Show All", color = AudixaTeal)
            }
        }
        val upNext = state.trackQueue.ifEmpty { state.tracks.map { it.track }.drop(1) }.take(2)
        if (upNext.isEmpty()) {
            Text("Queue is empty", color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
        } else {
            upNext.forEach { track ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CoverArt(title = track.title, workId = track.workId, modifier = Modifier.size(56.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.contentTags.ifBlank { "Track" }, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                    Text(formatDuration(track.durationMs), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
                    Icon(Icons.Filled.MoreVert, contentDescription = null, tint = AudixaMuted)
                }
            }
        }
    }
}

@Composable
private fun EmptyState(
    title: String,
    body: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(16.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        Text(body, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun AudixaUiState.selectedWork(): WorkEntity? =
    workRows.firstOrNull { it.work.id == selectedWorkId }?.work

private fun AudixaUiState.currentPlaybackState(): PlaybackStateEntity? {
    val trackId = nowPlayingTrackId ?: tracks.firstOrNull()?.track?.id
    return tracks.firstOrNull { it.track.id == trackId }?.state
}

private fun AudixaUiState.syncLabel(): String =
    syncState?.lastSyncFinishedAt?.let { "Last synced ${formatClockTime(it)}" }
        ?: status.ifBlank { "Not synced" }

private fun WorkEntity.kindLabel(): String =
    kind.split('-', '_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
        .ifBlank { "Work" }

private fun WorkEntity.durationHint(): Long = trackCount.coerceAtLeast(1) * 240_000L

private fun WorkSearchRow.totalDurationHint(): Long = work.durationHint()

private fun WorkSearchRow.estimatedProgress(): Float =
    when {
        favorite -> 1f
        inProgress -> 0.75f
        playCount > 0 -> 0.26f
        else -> 0f
    }

private fun playbackProgress(positionMs: Long, durationMs: Long): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0) return "0:00"
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

private fun formatClockTime(timestamp: Long): String {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val minute = calendar.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
    return "today, $hour:$minute"
}

private fun String.initials(): String {
    val compact = trim()
    if (compact.isBlank()) return "A"
    val tokens = compact.split(Regex("\\s+")).filter { it.isNotBlank() }
    return if (tokens.size >= 2) {
        tokens.take(2).joinToString("") { it.first().uppercase() }
    } else {
        compact.take(2).uppercase()
    }
}

private fun coverPalette(seed: String): List<Color> {
    val palettes = listOf(
        listOf(Color(0xFFF9A8D4), Color(0xFF8B5CF6), Color(0xFF111827)),
        listOf(Color(0xFF67E8F9), Color(0xFF2563EB), Color(0xFF0F172A)),
        listOf(Color(0xFFFDE68A), Color(0xFFFB7185), Color(0xFF7C2D12)),
        listOf(Color(0xFFA7F3D0), Color(0xFF14B8A6), Color(0xFF164E63)),
        listOf(Color(0xFFFCA5A5), Color(0xFFF97316), Color(0xFF7F1D1D))
    )
    return palettes[kotlin.math.abs(seed.hashCode()) % palettes.size]
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun AudixaHomePreview() {
    val work = WorkEntity(
        id = "work_sleep",
        title = "空白とカタルシス",
        originalTitle = "トゲナシトゲアリ",
        kind = "album",
        description = "Preview",
        tags = "drama, spoken-word, music",
        createdAt = "2026-05-31T00:00:00Z",
        updatedAt = "2026-05-31T00:00:00Z",
        releaseCount = 1,
        trackCount = 8,
        coverAssetId = null
    )
    val track = TrackEntity(
        id = "track_1",
        workId = work.id,
        releaseId = "release_1",
        trackIndex = 1,
        title = "第2話 まっさらな私たち",
        durationMs = 2_412_000,
        audioAssetId = "asset_1",
        spokenLanguage = "ja",
        contentTags = "episode"
    )
    val state = AudixaUiState(
        workRows = listOf(
            WorkSearchRow(work, "空白 カタルシス トゲナシトゲアリ", 2, 1_780_000_000_000, false, true),
            WorkSearchRow(
                work.copy(id = "work_cd", title = "Scarlet ～DRACU-RIOT! Opening Theme", kind = "song", tags = "music", trackCount = 1),
                "scarlet opening theme",
                0,
                null,
                true,
                false
            ),
            WorkSearchRow(
                work.copy(id = "work_audio", title = "青一色", originalTitle = "JELEE", kind = "song", tags = "music", trackCount = 3),
                "blue jelee",
                1,
                1_780_000_000_000,
                false,
                true
            )
        ),
        tracks = listOf(TrackPlaybackUi(track, PlaybackStateEntity(track.id, work.id, 504_700, track.durationMs, 2, null, null, false, 0, null))),
        bookmarks = listOf(
            BookmarkRow(BookmarkEntity(trackId = track.id, workId = work.id, positionMs = 64_000, memo = "この章から再開", createdAt = 1_780_000_000_000), track.title, work.title)
        ),
        smartCollections = listOf(SmartCollectionEntity("recent", "Recently Played", "recent", 1)),
        selectedWorkId = work.id,
        status = "同期完了",
        nowPlayingTrackId = track.id,
        nowPlaying = work.title,
        queueMode = QueueMode.Work
    )
    AudixaTheme {
        AudixaHomeContent(
            state = state,
            onSync = {},
            onSetQuery = {},
            onToggleFilter = {},
            onSelectSmartCollection = {},
            onSelectWork = {},
            onSetQueueMode = {},
            onQueueFilteredWorks = {},
            onQueueSelectedWork = {},
            onClearQueue = {},
            onShuffleQueue = {},
            onPlay = {},
            onFavorite = {},
            onQueueWork = {},
            onQueueTrack = {},
            onPauseSave = {},
            onSavePosition = {},
            onSeekRelative = {},
            onSkip = {},
            onSleepTimer = {},
            onCycleLibrarySort = {},
            onToggleLibraryViewMode = {},
            onSetSkipInterval = {},
            onSetPlaybackSpeed = {},
            onSetResumeBehavior = {},
            onSetThemeMode = {},
            onSetListDensity = {},
            onSetArtworkSize = {},
            onSetShowTags = {},
            onSetShowCreatorLabels = {},
            onSetExplicitContent = {},
            onSetAutoUpdateMetadata = {},
            onClearCachedAssets = {},
            onSetBookmarkMemo = {},
            onAddBookmark = {}
        )
    }
}
