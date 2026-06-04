package moe.ryoha.audixa

import android.graphics.BitmapFactory
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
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
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import coil.request.ImageRequest
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import moe.ryoha.audixa.data.BookmarkEntity
import moe.ryoha.audixa.data.BookmarkRow
import moe.ryoha.audixa.data.CreatorEntity
import moe.ryoha.audixa.data.MetadataCandidate
import moe.ryoha.audixa.data.PlaybackStateEntity
import moe.ryoha.audixa.data.SmartCollectionEntity
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackLibraryRow
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkSearchRow
import moe.ryoha.audixa.ui.theme.AudixaInk
import moe.ryoha.audixa.ui.theme.AudixaLine
import moe.ryoha.audixa.ui.theme.AudixaMuted
import moe.ryoha.audixa.ui.theme.AudixaSurface
import moe.ryoha.audixa.ui.theme.AudixaTeal
import moe.ryoha.audixa.ui.theme.AudixaTealSoft
import moe.ryoha.audixa.ui.theme.AudixaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AudixaTheme {
                val viewModel: AudixaViewModel = viewModel()
                val player = remember {
                    ExoPlayer.Builder(this@MainActivity)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(C.USAGE_MEDIA)
                                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                                .build(),
                            true
                        )
                        .build()
                }
                val playTrackFile: (File, TrackEntity, Long) -> Unit = { file, _, resumeAtMs ->
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)), resumeAtMs.coerceAtLeast(0))
                    player.prepare()
                    player.play()
                }
                DisposableEffect(player, viewModel) {
                    val listener = object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) {
                                viewModel.playNext(player.duration.coerceAtLeast(player.currentPosition), playTrackFile)
                            }
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            viewModel.setPlayerIsPlaying(isPlaying)
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            viewModel.reportPlaybackError("再生エラー: ${error.errorCodeName}")
                        }
                    }
                    player.addListener(listener)
                    onDispose {
                        player.removeListener(listener)
                        player.release()
                    }
                }
                val context = LocalContext.current
                var driveAccountEmail by remember {
                    mutableStateOf(GoogleSignIn.getLastSignedInAccount(context)?.email)
                }
                val driveSignInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    GoogleSignIn.getSignedInAccountFromIntent(result.data)
                        .addOnSuccessListener { account -> driveAccountEmail = account.email }
                        .addOnFailureListener { error ->
                            viewModel.reportPlaybackError("Google Drive接続に失敗しました: ${error.message ?: error.javaClass.simpleName}")
                        }
                }
                val connectDrive = {
                    val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestEmail()
                        .requestScopes(Scope("https://www.googleapis.com/auth/drive.file"))
                        .build()
                    driveSignInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
                }
                AudixaHome(
                    viewModel = viewModel,
                    driveAccountEmail = driveAccountEmail,
                    onConnectDrive = connectDrive,
                    onPlayTrack = playTrackFile,
                    onCurrentPosition = { player.currentPosition.coerceAtLeast(0) },
                    onPause = { player.pause() },
                    onResumePlayback = {
                        if (player.mediaItemCount == 0) {
                            false
                        } else {
                            player.play()
                            true
                        }
                    },
                    onSeekRelative = { deltaMs ->
                        val duration = player.duration
                        val maxPosition = if (duration > 0) duration else Long.MAX_VALUE
                        player.seekTo((player.currentPosition + deltaMs).coerceIn(0L, maxPosition))
                    },
                    onSeekToStart = { player.seekTo(0) },
                    onSetPlaybackSpeed = { speed -> player.setPlaybackSpeed(speed) }
                )
            }
        }
    }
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
    PlayerActions
}

@Composable
fun AudixaHome(
    modifier: Modifier = Modifier,
    viewModel: AudixaViewModel = viewModel(),
    driveAccountEmail: String? = null,
    onConnectDrive: () -> Unit = {},
    onPlayTrack: (File, TrackEntity, Long) -> Unit = { _, _, _ -> },
    onCurrentPosition: () -> Long = { 0L },
    onPause: () -> Unit = {},
    onResumePlayback: () -> Boolean = { false },
    onSeekRelative: (Long) -> Unit = {},
    onSeekToStart: () -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerUiState by viewModel.playerUiState.collectAsStateWithLifecycle()
    LaunchedEffect(playerUiState.isPlaying, playerUiState.nowPlayingTrackId) {
        while (playerUiState.isPlaying && playerUiState.nowPlayingTrackId != null) {
            viewModel.updateCurrentPlaybackPosition(onCurrentPosition())
            delay(500)
        }
    }
    AudixaHomeContent(
        modifier = modifier,
        state = uiState,
        playerState = playerUiState,
        onSync = viewModel::sync,
        onPauseSync = viewModel::pauseSync,
        onResumeSync = viewModel::resumeSync,
        onRetrySync = viewModel::retrySync,
        driveAccountEmail = driveAccountEmail,
        onConnectDrive = onConnectDrive,
        onSetQuery = viewModel::setQuery,
        onToggleFilter = viewModel::toggleFilter,
        onSelectSmartCollection = viewModel::selectSmartCollection,
        onSelectWork = viewModel::selectWork,
        onSelectCreator = viewModel::selectCreator,
        onSetQueueMode = viewModel::setQueueMode,
        onQueueFilteredWorks = viewModel::queueFilteredWorks,
        onQueueSelectedWork = viewModel::queueSelectedWork,
        onMoveQueueTrack = viewModel::moveQueueTrack,
        onClearQueue = viewModel::clearQueue,
        onShuffleQueue = viewModel::shuffleCurrentQueue,
        onPlay = { track -> viewModel.playTrack(track, onPlayTrack) },
        onPlayLibraryTrack = { track -> viewModel.playLibraryTrack(track, onPlayTrack) },
        onPlaySelected = { viewModel.playSelected(onPlayTrack) },
        onFavorite = viewModel::toggleFavorite,
        onQueueWork = viewModel::queueWork,
        onQueueTrack = viewModel::queueTrack,
        onPauseSave = { viewModel.pauseCurrent(onCurrentPosition(), onPause) },
        onSavePosition = { viewModel.saveCurrentPosition(onCurrentPosition()) },
        onSeekRelative = { deltaMs ->
            onSeekRelative(deltaMs)
            viewModel.saveCurrentPosition(onCurrentPosition())
        },
        onPlayNext = { viewModel.playNext(onCurrentPosition(), onPlayTrack) },
        onSleepTimer = { minutes -> viewModel.setSleepTimer(minutes, onPause) },
        onResumePlayback = { viewModel.resumeCurrent(onResumePlayback, onPlayTrack) },
        onPreviousOrRestart = { viewModel.playPreviousOrRestart(onCurrentPosition(), onSeekToStart, onPlayTrack) },
        onPlayWork = { workId -> viewModel.playWork(workId, onPlayTrack) },
        onPlayWorkFromTrack = { workId, trackId -> viewModel.playWorkFromTrack(workId, trackId, onPlayTrack) },
        onPlayCreatorFromTrack = { creatorId, trackId -> viewModel.playCreatorFromTrack(creatorId, trackId, onPlayTrack) },
        onSetLibraryDisplayUnit = viewModel::setLibraryDisplayUnit,
        onSetLibrarySortMode = viewModel::setLibrarySortMode,
        onSetLibraryLayoutPreset = viewModel::setLibraryLayoutPreset,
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
        onOpenWorkEditor = viewModel::openWorkEditor,
        onCloseWorkEditor = viewModel::closeWorkEditor,
        onSetEditTitle = viewModel::setEditTitle,
        onSetEditKind = viewModel::setEditKind,
        onSetEditTags = viewModel::setEditTags,
        onSetEditSearchKeyword = viewModel::setEditSearchKeyword,
        onSetEditCoverImageUri = viewModel::setEditCoverImageUri,
        onSetEditCreatorName = viewModel::setEditCreatorName,
        onAddEditCreator = viewModel::addEditCreator,
        onRemoveEditCreator = viewModel::removeEditCreator,
        onSetEditTrackTitle = viewModel::setEditTrackTitle,
        onSearchEditMetadata = viewModel::searchEditMetadata,
        onApplyMetadataCandidate = viewModel::applyMetadataCandidate,
        onSaveWorkEdit = viewModel::saveWorkEdit
    )
}

@Composable
private fun AudixaHomeContent(
    modifier: Modifier = Modifier,
    state: AudixaUiState,
    playerState: AudixaUiState,
    onSync: () -> Unit,
    onPauseSync: () -> Unit,
    onResumeSync: () -> Unit,
    onRetrySync: () -> Unit,
    driveAccountEmail: String?,
    onConnectDrive: () -> Unit,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onSelectWork: (String) -> Unit,
    onSelectCreator: (String) -> Unit,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueFilteredWorks: () -> Unit,
    onQueueSelectedWork: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit,
    onClearQueue: () -> Unit,
    onShuffleQueue: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onPlayLibraryTrack: (TrackEntity) -> Unit,
    onPlaySelected: () -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueWork: (String) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onPlayNext: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onResumePlayback: () -> Unit,
    onPreviousOrRestart: () -> Unit,
    onPlayWork: (String) -> Unit,
    onPlayWorkFromTrack: (String, String) -> Unit,
    onPlayCreatorFromTrack: (String, String) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit,
    onSetLibraryLayoutPreset: (LibraryLayoutPreset) -> Unit,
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
    onOpenWorkEditor: (String) -> Unit,
    onCloseWorkEditor: () -> Unit,
    onSetEditTitle: (String) -> Unit,
    onSetEditKind: (String) -> Unit,
    onSetEditTags: (String) -> Unit,
    onSetEditSearchKeyword: (String) -> Unit,
    onSetEditCoverImageUri: (String?) -> Unit,
    onSetEditCreatorName: (Int, String) -> Unit,
    onAddEditCreator: () -> Unit,
    onRemoveEditCreator: (Int) -> Unit,
    onSetEditTrackTitle: (String, String) -> Unit,
    onSearchEditMetadata: () -> Unit,
    onApplyMetadataCandidate: (MetadataCandidate) -> Unit,
    onSaveWorkEdit: () -> Unit
) {
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var detailWorkId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailCreatorId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeDialogName by rememberSaveable { mutableStateOf(ActiveDialog.None.name) }
    var actionWorkId by rememberSaveable { mutableStateOf<String?>(null) }
    var actionTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val activeDialog = ActiveDialog.valueOf(activeDialogName)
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
        onPlaySelected = onPlaySelected,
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
            state = playerState,
            onBack = { showPlayer = false },
            onPlay = onPlay,
            onFavorite = onFavorite,
            onPauseSave = onPauseSave,
            onSavePosition = onSavePosition,
            onSeekRelative = onSeekRelative,
            onPlayNext = onPlayNext,
            onResumePlayback = onResumePlayback,
            onPreviousOrRestart = onPreviousOrRestart,
            onMoveQueueTrack = onMoveQueueTrack
        )
        return
    }

    if (showSettings) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (playerState.nowPlayingTrack != null) {
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.background)
                            .navigationBarsPadding()
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            onOpenPlayer = { showPlayer = true },
                            onPauseSave = onPauseSave,
                            onResumePlayback = onResumePlayback,
                            onPlayNext = onPlayNext,
                            onPreviousOrRestart = onPreviousOrRestart
                        )
                    }
                }
            }
        ) { innerPadding ->
            SettingsScreen(
                state = state,
                contentPadding = innerPadding,
                onBack = { showSettings = false },
                onSync = onSync,
                driveAccountEmail = driveAccountEmail,
                onConnectDrive = onConnectDrive,
                onOpenDialog = { activeDialogName = it.name },
                onSetShowTags = onSetShowTags,
                onSetShowCreatorLabels = onSetShowCreatorLabels,
                onSetExplicitContent = onSetExplicitContent,
                onSetAutoUpdateMetadata = onSetAutoUpdateMetadata
            )
        }
        return
    }

    if (detailWorkId != null) {
        if (state.editDraft != null) {
            WorkEditScreen(
                modifier = modifier,
                state = state,
                onBack = onCloseWorkEditor,
                onSetTitle = onSetEditTitle,
                onSetKind = onSetEditKind,
                onSetTags = onSetEditTags,
                onSetSearchKeyword = onSetEditSearchKeyword,
                onSetCoverImageUri = onSetEditCoverImageUri,
                onSearchMetadata = onSearchEditMetadata,
                onApplyCandidate = onApplyMetadataCandidate,
                onSetCreatorName = onSetEditCreatorName,
                onAddCreator = onAddEditCreator,
                onRemoveCreator = onRemoveEditCreator,
                onSetTrackTitle = onSetEditTrackTitle,
                onSave = onSaveWorkEdit
            )
            return
        }
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (playerState.nowPlayingTrack != null) {
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.background)
                            .navigationBarsPadding()
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            onOpenPlayer = { showPlayer = true },
                            onPauseSave = onPauseSave,
                            onResumePlayback = onResumePlayback,
                            onPlayNext = onPlayNext,
                            onPreviousOrRestart = onPreviousOrRestart
                        )
                    }
                }
            }
        ) { innerPadding ->
            WorkDetailScreen(
                modifier = modifier.padding(innerPadding),
                state = state,
                workId = detailWorkId,
                onBack = { detailWorkId = null },
                onSelectWork = onSelectWork,
                onEditWork = onOpenWorkEditor,
                onPlayWork = onPlayWork,
                onPauseSave = onPauseSave,
                onPlayTrack = { track -> onPlayWorkFromTrack(track.workId, track.id) },
                onOpenCreatorDetail = { creatorId ->
                    detailWorkId = null
                    detailCreatorId = creatorId
                    onSelectCreator(creatorId)
                }
            )
        }
        return
    }

    if (detailCreatorId != null) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (playerState.nowPlayingTrack != null) {
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.background)
                            .navigationBarsPadding()
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            onOpenPlayer = { showPlayer = true },
                            onPauseSave = onPauseSave,
                            onResumePlayback = onResumePlayback,
                            onPlayNext = onPlayNext,
                            onPreviousOrRestart = onPreviousOrRestart
                        )
                    }
                }
            }
        ) { innerPadding ->
            CreatorDetailScreen(
                modifier = modifier.padding(innerPadding),
                state = state,
                creatorId = detailCreatorId,
                onBack = { detailCreatorId = null },
                onSelectCreator = onSelectCreator,
                onPlayTrack = { track -> onPlayCreatorFromTrack(detailCreatorId.orEmpty(), track.id) },
                onOpenWorkDetail = { workId ->
                    onSelectWork(workId)
                    detailWorkId = workId
                }
            )
        }
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            val showSyncPanel = state.isSyncing || state.isSyncPaused
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
            ) {
                if (playerState.nowPlayingTrack != null) {
                    MiniPlayerBar(
                        state = playerState,
                        onOpenPlayer = { showPlayer = true },
                        onPauseSave = onPauseSave,
                        onResumePlayback = onResumePlayback,
                        onPlayNext = onPlayNext,
                        onPreviousOrRestart = onPreviousOrRestart
                    )
                }
                if (showSyncPanel) {
                    SyncStatusPanel(
                        state = state,
                        onPauseSync = onPauseSync,
                        onResumeSync = onResumeSync,
                        onRetrySync = onRetrySync,
                        onOpenWork = { workId ->
                            onSelectWork(workId)
                            detailWorkId = workId
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        LibraryScreen(
            state = state,
            contentPadding = innerPadding,
            onSetQuery = onSetQuery,
            onToggleFilter = onToggleFilter,
            onSelectWork = onSelectWork,
            onSetLibraryDisplayUnit = onSetLibraryDisplayUnit,
            onSetLibrarySortMode = onSetLibrarySortMode,
            onSetLibraryLayoutPreset = onSetLibraryLayoutPreset,
            onPlayLibraryTrack = onPlayLibraryTrack,
            onOpenSettings = { showSettings = true },
            onOpenWorkDetail = { workId ->
                onSelectWork(workId)
                detailWorkId = workId
            },
            onOpenCreatorDetail = { creatorId ->
                onSelectCreator(creatorId)
                detailCreatorId = creatorId
            },
        )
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
    onPlaySelected: () -> Unit,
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
                    DialogAction("Queue selected", enabled = state.selectedWorkId != null) {
                        onQueueSelectedWork()
                        onClose()
                    }
                    DialogAction("Play selected", enabled = state.selectedWorkId != null) {
                        onPlaySelected()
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
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = if (subtitle == null) 16.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Audixa",
                modifier = Modifier.weight(1f),
                color = AudixaInk,
                style = MaterialTheme.typography.displayMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            trailing?.invoke()
        }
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
private fun DashboardScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onSync: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenPlayer: () -> Unit,
    onQueueFilteredWorks: () -> Unit,
    onPlaySelected: () -> Unit
) {
    val workCount = state.workRows.size
    val trackCount = state.workRows.sumOf { it.work.trackCount }
    val inProgressCount = state.workRows.count { it.inProgress }
    val favoriteCount = state.workRows.count { it.favorite }
    val recentRows = state.workRows
        .sortedWith(
            compareByDescending<WorkSearchRow> { it.lastPlayedAt ?: 0L }
                .thenByDescending { it.work.updatedAt }
        )
        .take(3)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 24.dp,
            top = contentPadding.calculateTopPadding(),
            end = 24.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(subtitle = "Dashboard")
        }
        item {
            SettingsCard {
                SettingsHeaderRow(
                    icon = Icons.Filled.CloudDone,
                    title = "Sync",
                    detail = state.syncLabel()
                ) {
                    Capsule(text = if (state.isSyncing) "Syncing" else "Ready", filled = true)
                }
                TonalButton(
                    text = "Sync now",
                    icon = Icons.Filled.CloudDone,
                    tone = ButtonTone.Secondary,
                    enabled = !state.isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onSync
                )
            }
        }
        item {
            NowPlayingCard(
                state = state,
                onClick = onOpenPlayer
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalButton(
                    text = "Library",
                    icon = Icons.Filled.LibraryMusic,
                    tone = ButtonTone.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLibrary
                )
                TonalButton(
                    text = "Queue visible",
                    icon = Icons.Filled.PlaylistPlay,
                    enabled = state.filteredWorks.isNotEmpty(),
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onQueueFilteredWorks()
                        onOpenQueue()
                    }
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalButton(
                    text = "Play selected",
                    icon = Icons.Filled.PlayArrow,
                    enabled = state.selectedWorkId != null,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onPlaySelected
                )
                TonalButton(
                    text = "Open queue",
                    icon = Icons.Filled.SkipNext,
                    enabled = state.trackQueue.isNotEmpty(),
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenQueue
                )
            }
        }
        item {
            SettingsCard {
                Text("Library at a glance", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardStat(label = "Works", value = workCount.toString(), modifier = Modifier.weight(1f))
                    DashboardStat(label = "Tracks", value = trackCount.toString(), modifier = Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardStat(label = "In progress", value = inProgressCount.toString(), modifier = Modifier.weight(1f))
                    DashboardStat(label = "Favorites", value = favoriteCount.toString(), modifier = Modifier.weight(1f))
                }
            }
        }
        item {
            Text("Recent Works", color = AudixaMuted, style = MaterialTheme.typography.bodyLarge)
        }
        if (recentRows.isEmpty()) {
            item {
                EmptyState(
                    title = "No works yet",
                    body = "デスクトップで登録した Work を同期すると Dashboard にも表示されます。"
                )
            }
        } else {
            items(recentRows, key = { it.work.id }) { row ->
                DashboardWorkRow(row = row, onClick = onOpenLibrary)
            }
        }
    }
}

@Composable
private fun DashboardStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, AudixaLine, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(value, color = AudixaInk, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DashboardWorkRow(
    row: WorkSearchRow,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = row.work.title, workId = row.work.id, modifier = Modifier.size(58.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.work.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${row.work.kindLabel()}  •  ${row.work.trackCount} tracks",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (row.inProgress) {
            Capsule(text = "Progress", filled = true)
        }
    }
}

@Composable
private fun LibraryScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectWork: (String) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit,
    onSetLibraryLayoutPreset: (LibraryLayoutPreset) -> Unit,
    onPlayLibraryTrack: (TrackEntity) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWorkDetail: (String) -> Unit,
    onOpenCreatorDetail: (String) -> Unit
) {
    val libraryItems = state.filteredLibraryItems
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                ScreenHeader(
                    trailing = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Settings", tint = AudixaInk)
                        }
                    }
                )
            }
        }
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                SearchBlock(
                    query = state.query,
                    onSetQuery = onSetQuery
                )
            }
        }
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                LibraryControls(
                    state = state,
                    onToggleFilter = onToggleFilter,
                    onSetLibraryDisplayUnit = onSetLibraryDisplayUnit,
                    onSetLibrarySortMode = onSetLibrarySortMode
                )
            }
        }
        item {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${libraryItems.size} ${state.libraryDisplayUnit.label}",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                LayoutPresetDropdown(
                    current = state.libraryLayoutPreset,
                    onSelect = onSetLibraryLayoutPreset
                )
            }
        }
        if (libraryItems.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (state.query.isBlank() && state.activeFilters.isEmpty()) "No works yet" else "No matches",
                        body = if (state.workRows.isEmpty()) {
                            "デスクトップで登録した Work を同期するとここに表示されます。"
                        } else {
                            "検索語やフィルターを減らしてください。"
                        }
                    )
                }
            }
        } else if (state.libraryLayoutPreset.isGrid) {
            val columns = state.libraryLayoutPreset.columns
            items(libraryItems.chunked(columns), key = { row -> row.joinToString("|") { it.id } }) { row ->
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { item ->
                        LibraryGridTile(
                            item = item,
                            onClick = {
                                when {
                                    item.track != null -> {
                                        item.workId?.let(onSelectWork)
                                        onPlayLibraryTrack(item.track)
                                    }
                                    state.libraryDisplayUnit == LibraryDisplayUnit.Creators -> onOpenCreatorDetail(item.id)
                                    state.libraryDisplayUnit == LibraryDisplayUnit.Works && item.workId != null -> onOpenWorkDetail(item.workId)
                                    item.workId != null -> onSelectWork(item.workId)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            items(libraryItems, key = { it.id }) { item ->
                LibraryListRow(
                    item = item,
                    artworkSizeDp = state.libraryLayoutPreset.artworkSizeDp,
                    onClick = {
                        when {
                            item.track != null -> {
                                item.workId?.let(onSelectWork)
                                onPlayLibraryTrack(item.track)
                            }
                            state.libraryDisplayUnit == LibraryDisplayUnit.Creators -> onOpenCreatorDetail(item.id)
                            state.libraryDisplayUnit == LibraryDisplayUnit.Works && item.workId != null -> onOpenWorkDetail(item.workId)
                            item.workId != null -> onSelectWork(item.workId)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SearchBlock(
    query: String,
    onSetQuery: (String) -> Unit
) {
    OutlinedTextField(
        value = query,
        onValueChange = onSetQuery,
        modifier = Modifier
            .fillMaxWidth()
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
}

@Composable
private fun LibraryControls(
    state: AudixaUiState,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DropdownChipButton(
            label = state.libraryDisplayUnit.label,
            icon = Icons.Filled.ArrowDropDown,
            selected = true,
            modifier = Modifier.weight(0.95f)
        ) { dismiss ->
            LibraryDisplayUnit.entries.forEach { unit ->
                DropdownAction(unit.label, selected = unit == state.libraryDisplayUnit) {
                    onSetLibraryDisplayUnit(unit)
                    dismiss()
                }
            }
        }
        DropdownChipButton(
            label = state.librarySortMode.label,
            icon = Icons.Filled.SwapVert,
            selected = true,
            modifier = Modifier.weight(1.45f)
        ) { dismiss ->
            LibrarySortMode.entries.forEach { mode ->
                DropdownAction(mode.label, selected = mode == state.librarySortMode) {
                    onSetLibrarySortMode(mode)
                    dismiss()
                }
            }
        }
        DropdownChipButton(
            label = "Filter",
            icon = Icons.Filled.FilterList,
            selected = state.activeFilters.isNotEmpty(),
            modifier = Modifier.weight(0.95f)
        ) { dismiss ->
            DropdownAction("Favorite", selected = LibraryFilter.Favorite in state.activeFilters) {
                onToggleFilter(LibraryFilter.Favorite)
                dismiss()
            }
        }
    }
}

@Composable
private fun LibraryListRow(
    item: LibraryItemUi,
    artworkSizeDp: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = item.title,
            workId = item.coverWorkId,
            modifier = Modifier.size(artworkSizeDp.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                item.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            item.subtitle?.let { subtitle ->
                Text(
                    subtitle,
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.meta,
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LibraryGridTile(
    item: LibraryItemUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CoverArt(title = item.title, workId = item.coverWorkId, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Text(item.title, color = AudixaInk, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.meta, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val WorkKindEditOptions = listOf("music", "spoken_word", "drama", "asmr", "audiobook", "sound_effect", "other")

@Composable
private fun WorkEditScreen(
    modifier: Modifier,
    state: AudixaUiState,
    onBack: () -> Unit,
    onSetTitle: (String) -> Unit,
    onSetKind: (String) -> Unit,
    onSetTags: (String) -> Unit,
    onSetSearchKeyword: (String) -> Unit,
    onSetCoverImageUri: (String?) -> Unit,
    onSearchMetadata: () -> Unit,
    onApplyCandidate: (MetadataCandidate) -> Unit,
    onSetCreatorName: (Int, String) -> Unit,
    onAddCreator: () -> Unit,
    onRemoveCreator: (Int) -> Unit,
    onSetTrackTitle: (String, String) -> Unit,
    onSave: () -> Unit
) {
    val draft = state.editDraft ?: return
    val context = LocalContext.current
    var showCoverSheet by rememberSaveable { mutableStateOf(false) }
    var showDetailsSheet by rememberSaveable { mutableStateOf(false) }
    var showTrackTitlesSheet by rememberSaveable { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    var metadataApplied by rememberSaveable(draft.workId) { mutableStateOf(false) }
    var saveRequested by rememberSaveable(draft.workId) { mutableStateOf(false) }
    var savedBaseline by remember(draft.workId) { mutableStateOf(draft) }
    val isBusy = state.isSavingEdit || state.isMetadataSearching
    val hasUnsavedChanges = draft != savedBaseline
    val canSave = !isBusy && draft.title.isNotBlank()
    val requestClose = {
        if (hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }
    val requestSave = {
        saveRequested = true
        onSave()
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            onSetCoverImageUri(uri.toString())
        }
    }

    LaunchedEffect(state.status, state.isSavingEdit, saveRequested, draft) {
        if (saveRequested && !state.isSavingEdit && state.status == "Work を保存しました") {
            savedBaseline = draft
            saveRequested = false
            onBack()
        }
    }

    BackHandler(onBack = requestClose)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 10.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                WorkEditInset {
                    WorkEditTopBar(
                        title = "Edit Work",
                        saveText = if (state.isSavingEdit) "Saving" else "Save",
                        canSave = canSave,
                        onBack = requestClose,
                        onSave = requestSave
                    )
                }
            }
            if (metadataApplied) {
                item {
                    WorkEditAppliedBanner()
                }
            }
            item {
                WorkEditInset {
                    WorkEditMetadataSearchSection(
                        draft = draft,
                        state = state,
                        onSetSearchKeyword = {
                            metadataApplied = false
                            onSetSearchKeyword(it)
                        },
                        onSearchMetadata = onSearchMetadata,
                        onApplyCandidate = { candidate ->
                            metadataApplied = true
                            onApplyCandidate(candidate)
                        }
                    )
                }
            }
            item {
                WorkEditDivider()
            }
            item {
                WorkEditInset {
                    WorkEditSummarySection(
                        draft = draft,
                        onShowCoverSheet = { showCoverSheet = true },
                        onShowDetailsSheet = { showDetailsSheet = true }
                    )
                }
            }
            item {
                WorkEditDivider()
            }
            item {
                WorkEditInset {
                    WorkEditTrackListSection(
                        tracks = draft.tracks,
                        onEditTrackTitles = { showTrackTitlesSheet = true }
                    )
                }
            }
        }

        if (showCoverSheet) {
            WorkEditCoverSheet(
                title = draft.title,
                workId = draft.workId,
                coverImageUri = draft.coverImageUri,
                enabled = !isBusy,
                onChooseLocal = {
                    showCoverSheet = false
                    coverPicker.launch(arrayOf("image/*"))
                },
                onDismiss = { showCoverSheet = false }
            )
        }

        if (showDetailsSheet) {
            WorkEditDetailsSheet(
                draft = draft,
                enabled = !isBusy,
                onSetTitle = onSetTitle,
                onSetKind = onSetKind,
                onSetTags = onSetTags,
                onSetCreatorName = onSetCreatorName,
                onAddCreator = onAddCreator,
                onRemoveCreator = onRemoveCreator,
                onDismiss = { showDetailsSheet = false }
            )
        }

        if (showTrackTitlesSheet) {
            WorkEditTrackTitlesSheet(
                draft = draft,
                enabled = !isBusy,
                onSetTrackTitle = onSetTrackTitle,
                onDismiss = { showTrackTitlesSheet = false }
            )
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = AudixaSurface,
            title = {
                Text("Discard changes?", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Text("Your changes have not been saved.", color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = {
                TextButton(onClick = onBack) {
                    Text("Discard", color = AudixaTeal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep editing", color = AudixaTeal)
                }
            }
        )
    }
}

@Composable
private fun WorkEditInset(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
    ) {
        content()
    }
}

@Composable
private fun WorkEditTopBar(
    title: String,
    saveText: String,
    canSave: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit
) {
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
            title,
            modifier = Modifier.weight(1f),
            color = AudixaInk,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        TextButton(onClick = onSave, enabled = canSave) {
            Text(saveText, color = if (canSave) AudixaTeal else AudixaMuted)
        }
    }
}

@Composable
private fun WorkEditMetadataSearchSection(
    draft: WorkEditDraft,
    state: AudixaUiState,
    onSetSearchKeyword: (String) -> Unit,
    onSearchMetadata: () -> Unit,
    onApplyCandidate: (MetadataCandidate) -> Unit
) {
    var showAllCandidates by rememberSaveable { mutableStateOf(false) }
    val isBusy = state.isSavingEdit || state.isMetadataSearching
    val candidates = if (showAllCandidates) state.metadataCandidates else state.metadataCandidates.take(2)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        WorkEditSectionLabel("Metadata search")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkEditSearchField(
                value = draft.searchKeyword,
                onValueChange = onSetSearchKeyword,
                enabled = !isBusy,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onSearchMetadata,
                enabled = !isBusy && draft.searchKeyword.ifBlank { draft.title }.isNotBlank()
            ) {
                Text(
                    "Search",
                    color = if (!isBusy) AudixaTeal else AudixaMuted,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        when {
            state.isMetadataSearching -> WorkEditSearchingBlock(state.metadataSearchMessage)
            candidates.isNotEmpty() -> {
                WorkEditCandidateLead()
                candidates.forEach { candidate ->
                    MetadataCandidateRow(
                        candidate = candidate,
                        enabled = !isBusy,
                        onApply = { onApplyCandidate(candidate) }
                    )
                }
                if (state.metadataCandidates.size > 2) {
                    TextButton(
                        onClick = { showAllCandidates = !showAllCandidates },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            if (showAllCandidates) "Show fewer candidates" else "Show all candidates",
                            color = AudixaTeal,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
            state.metadataSearchMessage != null -> WorkEditNoResultsBlock(draft.searchKeyword.ifBlank { draft.title })
        }
    }
}

@Composable
private fun WorkEditSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.height(54.dp),
        enabled = enabled,
        singleLine = true,
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null, tint = AudixaMuted, modifier = Modifier.size(20.dp))
        },
        trailingIcon = {
            if (value.isNotBlank()) {
                IconButton(onClick = { onValueChange("") }, enabled = enabled) {
                    Icon(Icons.Filled.Close, contentDescription = "Clear keyword", tint = AudixaMuted, modifier = Modifier.size(18.dp))
                }
            }
        },
        shape = RoundedCornerShape(8.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AudixaTeal,
            unfocusedBorderColor = AudixaLine,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            cursorColor = AudixaTeal,
            focusedTextColor = AudixaInk,
            unfocusedTextColor = AudixaInk
        )
    )
}

@Composable
private fun WorkEditSearchingBlock(message: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(AudixaTeal)
            )
            Text(message ?: "候補を検索中...", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        }
        repeat(3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(AudixaLine.copy(alpha = 0.62f))
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(AudixaLine.copy(alpha = 0.72f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.44f)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(AudixaLine.copy(alpha = 0.58f))
                    )
                }
            }
        }
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = AudixaTeal,
            trackColor = AudixaLine
        )
    }
}

@Composable
private fun WorkEditNoResultsBlock(keyword: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(AudixaTealSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(30.dp))
        }
        Text("No candidates found", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        Text(
            "「$keyword」に一致する候補が見つかりませんでした。\nキーワードを変えてお試しください。",
            color = AudixaMuted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WorkEditCandidateLead() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(AudixaTeal)
        )
        Text("Best match", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun WorkEditAppliedBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFEAF7EF))
            .border(1.dp, Color(0xFFCFEAD9))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF0F7A3A), modifier = Modifier.size(22.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("メタデータをドラフトに適用しました", color = Color(0xFF0F6B35), style = MaterialTheme.typography.labelLarge)
            Text("Title、Kind、Creator、Tag、Cover、Track title を更新しました。", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WorkEditSummarySection(
    draft: WorkEditDraft,
    onShowCoverSheet: () -> Unit,
    onShowDetailsSheet: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WorkEditSectionLabel("Work")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            WorkEditCoverPreview(
                title = draft.title,
                workId = draft.workId,
                coverImageUri = draft.coverImageUri,
                modifier = Modifier.size(94.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(draft.title.ifBlank { "Untitled Work" }, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(draft.kind.kindLabel(), color = AudixaInk, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(draft.creators.map { it.name }.filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Creator not set" }, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                WorkEditTagLine(draft.tagsText)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onShowCoverSheet, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                        Text("Change cover", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
                    }
                    Text("|", color = AudixaLine, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onShowDetailsSheet, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                        Text("Edit details", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkEditTagLine(tagsText: String) {
    val tags = parseVisibleTags(tagsText).take(4)
    if (tags.isEmpty()) {
        Text("Tags not set", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        tags.forEach { tag -> Capsule(tag, filled = true) }
    }
}

@Composable
private fun WorkEditTrackListSection(
    tracks: List<TrackEditUi>,
    onEditTrackTitles: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WorkEditSectionLabel("Tracks", modifier = Modifier.weight(1f))
            TextButton(onClick = onEditTrackTitles, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Text("Edit track titles", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
            }
        }
        tracks.sortedBy { it.index }.forEach { track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(track.index.toString().padStart(2, '0'), color = AudixaInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(34.dp))
                Text(track.title, color = AudixaInk, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatDuration(track.durationMs), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun WorkEditTrackTitlesSheet(
    draft: WorkEditDraft,
    enabled: Boolean,
    onSetTrackTitle: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    WorkEditBottomSheet(onDismiss = onDismiss) {
        Text("Edit track titles", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(draft.tracks.sortedBy { it.index }, key = { it.id }) { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(track.index.toString(), color = AudixaInk, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(24.dp))
                    EditTextField(
                        value = track.title,
                        onValueChange = { onSetTrackTitle(track.id, it) },
                        label = "",
                        modifier = Modifier.weight(1f),
                        enabled = enabled
                    )
                }
            }
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("Done", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WorkEditCoverSheet(
    title: String,
    workId: String,
    coverImageUri: String?,
    enabled: Boolean,
    onChooseLocal: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    WorkEditBottomSheet(onDismiss = onDismiss) {
        Text("Change Cover", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        WorkEditCoverPreview(
            title = title,
            workId = workId,
            coverImageUri = coverImageUri,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(136.dp)
        )
        WorkEditSheetAction(icon = Icons.Filled.Folder, text = "Choose local image", enabled = enabled, onClick = onChooseLocal)
        WorkEditSheetAction(icon = Icons.Filled.Close, text = "Cancel", enabled = true, onClick = onDismiss)
    }
}

@Composable
private fun WorkEditDetailsSheet(
    draft: WorkEditDraft,
    enabled: Boolean,
    onSetTitle: (String) -> Unit,
    onSetKind: (String) -> Unit,
    onSetTags: (String) -> Unit,
    onSetCreatorName: (Int, String) -> Unit,
    onAddCreator: () -> Unit,
    onRemoveCreator: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var addingTag by rememberSaveable { mutableStateOf(false) }
    var newTag by rememberSaveable { mutableStateOf("") }
    val tags = parseVisibleTags(draft.tagsText)
    val commitNewTag = {
        val tag = newTag.trim()
        if (tag.isNotBlank()) {
            onSetTags((tags + tag).distinct().joinToString(", "))
            newTag = ""
        }
        addingTag = false
    }
    BackHandler(onBack = onDismiss)
    WorkEditBottomSheet(onDismiss = onDismiss) {
        Text("Edit details", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        EditTextField(value = draft.title, onValueChange = onSetTitle, label = "Work title", enabled = enabled)
        DropdownChipButton(
            label = draft.kind.kindLabel(),
            icon = Icons.Filled.ArrowDropDown,
            selected = true,
            modifier = Modifier.fillMaxWidth()
        ) { dismiss ->
            WorkKindEditOptions.forEach { kind ->
                DropdownAction(kind.kindLabel(), selected = kind == draft.kind) {
                    onSetKind(kind)
                    dismiss()
                }
            }
        }
        Text("Creators", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        draft.creators.forEachIndexed { index, creator ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                EditTextField(
                    value = creator.name,
                    onValueChange = { onSetCreatorName(index, it) },
                    label = "Creator",
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                )
                IconButton(onClick = { onRemoveCreator(index) }, enabled = enabled && draft.creators.size > 1) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove creator", tint = if (enabled && draft.creators.size > 1) AudixaMuted else AudixaLine)
                }
            }
        }
        TextButton(onClick = onAddCreator, enabled = enabled, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = if (enabled) AudixaTeal else AudixaMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add creator", color = if (enabled) AudixaTeal else AudixaMuted)
        }
        Text("Tags", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        if (tags.isEmpty()) {
            Text("No tags", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        } else {
            tags.chunked(3).forEach { rowTags ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    rowTags.forEach { tag ->
                        WorkEditRemovableTag(
                            tag = tag,
                            enabled = enabled,
                            onRemove = { onSetTags(tags.filterNot { it == tag }.joinToString(", ")) }
                        )
                    }
                }
            }
        }
        if (addingTag) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                EditTextField(
                    value = newTag,
                    onValueChange = { newTag = it },
                    label = "New tag",
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                )
                TextButton(onClick = commitNewTag, enabled = enabled) {
                    Text("Add", color = if (enabled) AudixaTeal else AudixaMuted)
                }
            }
        } else {
            TextButton(onClick = { addingTag = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = if (enabled) AudixaTeal else AudixaMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add tag", color = if (enabled) AudixaTeal else AudixaMuted)
            }
        }
        TextButton(
            onClick = {
                if (addingTag) commitNewTag()
                onDismiss()
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("Done", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WorkEditBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
                .navigationBarsPadding()
                .padding(start = 24.dp, top = 10.dp, end = 24.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(AudixaMuted.copy(alpha = 0.55f))
            )
            content()
        }
    }
}

@Composable
private fun WorkEditSheetAction(
    icon: ImageVector,
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) AudixaInk else AudixaLine, modifier = Modifier.size(24.dp))
        Text(text, color = if (enabled) AudixaInk else AudixaMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WorkEditRemovableTag(
    tag: String,
    enabled: Boolean,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AudixaTealSoft)
            .clickable(enabled = enabled, onClick = onRemove)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(tag, color = AudixaTeal, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Icon(Icons.Filled.Close, contentDescription = "Remove $tag", tint = AudixaTeal, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun WorkEditSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text,
        modifier = modifier,
        color = AudixaTeal,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Black
    )
}

@Composable
private fun WorkEditDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(AudixaLine)
    )
}

private fun parseVisibleTags(value: String): List<String> =
    value.split(',', '\n')
        .map { it.trim().trimStart('#') }
        .filter { it.isNotBlank() }
        .distinct()

@Composable
private fun EditTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = placeholder == null,
        label = if (label.isBlank()) null else ({ Text(label) }),
        placeholder = placeholder?.let { text -> { Text(text, color = AudixaMuted) } },
        shape = RoundedCornerShape(8.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AudixaTeal,
            unfocusedBorderColor = AudixaLine,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            cursorColor = AudixaTeal,
            focusedTextColor = AudixaInk,
            unfocusedTextColor = AudixaInk
        )
    )
}

@Composable
private fun MetadataCandidateRow(
    candidate: MetadataCandidate,
    enabled: Boolean = true,
    onApply: () -> Unit
) {
    val coverUri = candidate.coverImages.firstOrNull { it.isFront }?.thumbnailUri
        ?: candidate.coverImages.firstOrNull { it.isFront }?.imageUri
        ?: candidate.coverImages.firstOrNull()?.thumbnailUri
        ?: candidate.coverImages.firstOrNull()?.imageUri
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onApply)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WorkEditCoverPreview(
            title = candidate.title,
            workId = null,
            coverImageUri = coverUri,
            modifier = Modifier.size(72.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(candidate.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(candidate.creatorName, candidate.kind.kindLabel(), candidate.releaseYear?.toString())
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" · "),
                color = AudixaInk,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                candidate.tags.take(3).forEach { tag -> Capsule(tag, filled = true) }
            }
        }
        TextButton(onClick = onApply, enabled = enabled) {
            Text("Apply", color = if (enabled) AudixaTeal else AudixaMuted, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WorkEditCoverPreview(
    title: String,
    workId: String?,
    coverImageUri: String?,
    modifier: Modifier = Modifier
) {
    if (coverImageUri == null) {
        CoverArt(title = title, workId = workId, modifier = modifier)
        return
    }

    val context = LocalContext.current
    var imageLoaded by remember(coverImageUri) { mutableStateOf(false) }
    val imageRequest = remember(coverImageUri) {
        ImageRequest.Builder(context)
            .data(coverImageUri)
            .crossfade(true)
            .build()
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AudixaSurface)
            .border(1.dp, AudixaLine, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!imageLoaded) {
            WorkEditCoverSkeleton()
        }
        AsyncImage(
            model = imageRequest,
            contentDescription = "Selected cover",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onLoading = { imageLoaded = false },
            onSuccess = { imageLoaded = true },
            onError = { imageLoaded = false }
        )
    }
}

@Composable
private fun WorkEditCoverSkeleton() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AudixaLine.copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.Folder,
            contentDescription = null,
            tint = AudixaMuted.copy(alpha = 0.46f),
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun CreatorDetailScreen(
    modifier: Modifier,
    state: AudixaUiState,
    creatorId: String?,
    onBack: () -> Unit,
    onSelectCreator: (String) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onOpenWorkDetail: (String) -> Unit
) {
    val id = creatorId ?: return
    val creator = state.creatorRows.firstOrNull { it.id == id }
    val works = if (state.selectedCreatorId == id) state.selectedCreatorWorks else emptyList()
    val tracks = if (state.selectedCreatorId == id) state.selectedCreatorTracks else emptyList()
    val title = creator?.name ?: "Creator"
    val coverWorkId = creator?.coverWorkId ?: works.firstOrNull()?.work?.id
    val trackRowState = rememberLazyListState()
    val trackRowFlingBehavior = rememberSnapFlingBehavior(
        lazyListState = trackRowState,
        snapPosition = SnapPosition.Start
    )

    BackHandler(onBack = onBack)
    DisposableEffect(id) {
        onSelectCreator(id)
        onDispose {}
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(354.dp)
            ) {
                CoverArt(
                    title = title,
                    workId = coverWorkId,
                    modifier = Modifier.fillMaxSize(),
                    large = true,
                    cornerRadius = 0.dp,
                    showInitials = false
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.08f),
                                0.24f to Color.Transparent,
                                1f to Color.Transparent
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(160.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.32f to MaterialTheme.colorScheme.background.copy(alpha = 0.62f),
                                0.74f to MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                                1f to MaterialTheme.colorScheme.background
                            )
                        )
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(start = 14.dp, top = 8.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.74f))
                ) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = AudixaInk)
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        title,
                        color = AudixaInk,
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Black,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            creator?.workCount?.let { "$it works" },
                            creator?.trackCount?.let { "$it tracks" }
                        ).joinToString("  •  ").ifBlank { "Loading creator" },
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item {
            CreatorSectionHeader(title = "Tracks", count = tracks.size)
        }
        if (tracks.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (creator == null) "Loading Creator" else "No tracks",
                        body = if (creator == null) "Creator 情報を読み込んでいます。" else "この Creator に紐づく Track がありません。"
                    )
                }
            }
        } else {
            item {
                LazyRow(
                    state = trackRowState,
                    flingBehavior = trackRowFlingBehavior,
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(tracks.chunked(4), key = { column -> column.joinToString("|") { it.track.id } }) { column ->
                        Column(
                            modifier = Modifier.width(340.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            column.forEach { row ->
                                CreatorTrackListRow(
                                    row = row,
                                    isCurrentTrack = row.track.id == state.nowPlayingTrackId,
                                    onClick = { onPlayTrack(row.track) }
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            CreatorSectionHeader(title = "Works", count = works.size)
        }
        if (works.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (creator == null) "Loading Works" else "No works",
                        body = if (creator == null) "Work 情報を読み込んでいます。" else "この Creator に紐づく Work がありません。"
                    )
                }
            }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(works, key = { it.work.id }) { row ->
                        CreatorWorkTile(
                            row = row,
                            onClick = { onOpenWorkDetail(row.work.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatorSectionHeader(
    title: String,
    count: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            title,
            color = AudixaInk,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        Text(
            count.toString(),
            color = AudixaMuted,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun CreatorTrackListRow(
    row: TrackLibraryRow,
    isCurrentTrack: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrentTrack) Color(0x1416B8B2) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = row.track.title, workId = row.track.workId, modifier = Modifier.size(56.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                row.track.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(row.workTitle, formatDuration(row.track.durationMs)).joinToString("  •  "),
                color = AudixaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CreatorWorkTile(
    row: WorkSearchRow,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(172.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CoverArt(
            title = row.work.title,
            workId = row.work.id,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            large = true
        )
        Text(
            row.work.title,
            color = AudixaInk,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${row.work.kindLabel()}  •  ${row.work.trackCount} tracks",
            color = AudixaMuted,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WorkDetailScreen(
    modifier: Modifier,
    state: AudixaUiState,
    workId: String?,
    onBack: () -> Unit,
    onSelectWork: (String) -> Unit,
    onEditWork: (String) -> Unit,
    onPlayWork: (String) -> Unit,
    onPauseSave: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onOpenCreatorDetail: (String) -> Unit
) {
    val id = workId ?: return
    val workRow = state.workRows.firstOrNull { it.work.id == id }
    val work = workRow?.work
    val tracks = if (state.selectedWorkId == id) state.tracks.map { it.track } else emptyList()
    val headerCreatorLabel = state.selectedWorkCreators.creatorLabel().ifBlank { work?.title ?: "Work" }
    val headerCreator = state.selectedWorkCreators.firstOrNull()
    val creatorLabel = if (state.preferences.showCreatorLabels) state.selectedWorkCreators.creatorLabel() else ""
    val totalDurationMs = tracks.sumOf { it.durationMs }.takeIf { it > 0 } ?: workRow?.totalDurationHint() ?: 0L
    val canPlay = (work?.trackCount ?: tracks.size) > 0

    BackHandler(onBack = onBack)
    DisposableEffect(id) {
        onSelectWork(id)
        onDispose {}
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = AudixaInk)
                }
                Text(
                    headerCreatorLabel,
                    modifier = if (headerCreator != null) {
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenCreatorDetail(headerCreator.id) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    } else {
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    },
                    color = AudixaInk,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                WorkDetailMoreMenu(onEdit = { onEditWork(id) })
            }
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                CoverArt(
                    title = work?.title ?: "Audixa",
                    workId = id,
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .aspectRatio(1f),
                    large = true
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        work?.title ?: "Loading work",
                        color = AudixaInk,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = listOfNotNull(
                        work?.originalTitle,
                        work?.kindLabel()
                    ).joinToString("  •  ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = AudixaMuted,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "${work?.trackCount ?: tracks.size} tracks  •  ${formatDuration(totalDurationMs)}",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .clip(CircleShape)
                        .background(if (canPlay) AudixaTeal else AudixaLine)
                        .clickable(enabled = canPlay) { onPlayWork(id) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Play work",
                        tint = Color.White,
                        modifier = Modifier.size(42.dp)
                    )
                }
            }
        }
        work?.tags?.takeIf { it.isNotBlank() }?.let { tags ->
            item {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tags.split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .take(3)
                        .forEach { tag -> Capsule(tag) }
                }
            }
        }
        if (tracks.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (work == null) "Loading Work" else "No tracks",
                        body = if (work == null) "Work 情報を読み込んでいます。" else "この Work には再生できる Track がありません。"
                    )
                }
            }
        } else {
            items(tracks, key = { it.id }) { track ->
                val isCurrentTrack = track.id == state.nowPlayingTrackId
                WorkDetailTrackRow(
                    track = track,
                    isCurrentTrack = isCurrentTrack,
                    isPlaying = isCurrentTrack && state.isPlaying,
                    creatorLabel = creatorLabel,
                    onPause = onPauseSave,
                    onPlay = { onPlayTrack(track) }
                )
            }
        }
    }
}

@Composable
private fun WorkDetailMoreMenu(onEdit: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = AudixaInk)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = AudixaSurface,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, AudixaLine)
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        "Edit",
                        color = AudixaInk,
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                onClick = {
                    expanded = false
                    onEdit()
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
            )
        }
    }
}

@Composable
private fun WorkDetailTrackRow(
    track: TrackEntity,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    creatorLabel: String,
    onPause: () -> Unit,
    onPlay: () -> Unit
) {
    val trackAction = if (isPlaying) onPause else onPlay
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrentTrack) Color(0x1416B8B2) else Color.Transparent)
            .clickable(onClick = trackAction)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${track.trackIndex}.",
            modifier = Modifier.width(30.dp),
            color = AudixaMuted,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                track.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (creatorLabel.isNotBlank()) {
                Text(
                    creatorLabel,
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = trackAction) {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause track" else "Play track",
                tint = AudixaInk
            )
        }
    }
}

@Composable
private fun QueueScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onClearQueue: () -> Unit,
    onShuffleQueue: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onPlaySelected: () -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onOpenTrackActions: (String) -> Unit,
    onOpenPlayer: () -> Unit
) {
    val visibleQueue = state.trackQueue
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
                    enabled = state.trackQueue.isNotEmpty(),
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
                    text = "Queue selected",
                    icon = Icons.Filled.SkipNext,
                    enabled = state.selectedWorkId != null,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onQueueSelectedWork
                )
            }
        }
        item {
            TonalButton(
                text = "Play selected",
                icon = Icons.Filled.PlayArrow,
                enabled = state.selectedWorkId != null,
                tone = ButtonTone.Primary,
                modifier = Modifier.fillMaxWidth(),
                onClick = onPlaySelected
            )
        }
        item {
            Text("Up Next", color = AudixaMuted, style = MaterialTheme.typography.bodyLarge)
        }
        if (visibleQueue.isEmpty()) {
            item {
                EmptyState(
                    title = "Queue is empty",
                    body = "Library で Work または Track を選び、明示的に Queue に追加してください。"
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
    onClick: () -> Unit
) {
    val currentTrack = state.nowPlayingTrack
    val currentWork = currentTrack?.let { state.workForTrack(it) }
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
                    title = currentTrack?.title ?: "Audixa",
                    workId = currentTrack?.workId,
                    modifier = Modifier.size(94.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        currentTrack?.title ?: "Nothing playing",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        currentWork?.title ?: "Select a Track",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Capsule(text = currentWork?.kindLabel() ?: "Track")
                        Text(
                            formatDuration(currentTrack?.durationMs ?: 0),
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
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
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
                "Track ${track.trackIndex}",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    onBack: () -> Unit,
    onSync: () -> Unit,
    driveAccountEmail: String?,
    onConnectDrive: () -> Unit,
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
                    "Settings",
                    color = AudixaInk,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        item {
            SyncSettingsCard(
                state = state,
                driveAccountEmail = driveAccountEmail,
                onSync = onSync,
                onConnectDrive = onConnectDrive
            )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingScreen(
    modifier: Modifier,
    state: AudixaUiState,
    onBack: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onPlayNext: () -> Unit,
    onResumePlayback: () -> Unit,
    onPreviousOrRestart: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit
) {
    val track = state.nowPlayingTrack
    val work = track?.let { state.workForTrack(it) }
    val playbackState = state.currentPlaybackState()
    val isFavorite = playbackState?.favorite == true
    var showUpNextSheet by rememberSaveable { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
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
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { track?.let(onFavorite) },
                        enabled = track != null
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (isFavorite) "Remove favorite" else "Favorite",
                            tint = AudixaInk
                        )
                    }
                }
            }
            item {
                CoverArt(
                    title = track?.title ?: "Audixa",
                    workId = track?.workId,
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
                        track?.title ?: "Nothing playing",
                        color = AudixaInk,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        work?.title ?: track?.title ?: "Select a Track",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                    IconButton(onClick = onPreviousOrRestart, enabled = track != null) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous track", tint = AudixaInk, modifier = Modifier.size(30.dp))
                    }
                    CircleAction(text = "10", onClick = { onSeekRelative(-10_000L) })
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(CircleShape)
                            .background(AudixaTeal)
                            .clickable(
                                enabled = track != null,
                                onClick = {
                                    if (state.isPlaying) {
                                        onPauseSave()
                                    } else {
                                        onResumePlayback()
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    CircleAction(text = state.preferences.skipIntervalSeconds.toString(), onClick = { onSeekRelative(state.preferences.skipIntervalSeconds * 1000L) })
                    IconButton(onClick = onPlayNext, enabled = track != null) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next track", tint = AudixaInk, modifier = Modifier.size(30.dp))
                    }
                }
            }
            item {
                UpNextBlock(
                    state = state,
                    onShowAll = { showUpNextSheet = true },
                    onMoveQueueTrack = onMoveQueueTrack
                )
            }
        }

        if (showUpNextSheet) {
            UpNextBottomSheet(
                state = state,
                onDismiss = { showUpNextSheet = false },
                onPlay = onPlay,
                onPauseSave = onPauseSave,
                onResumePlayback = onResumePlayback,
                onMoveQueueTrack = onMoveQueueTrack
            )
        }
    }
}

@Composable
private fun MiniPlayerBar(
    state: AudixaUiState,
    onOpenPlayer: () -> Unit,
    onPauseSave: () -> Unit,
    onResumePlayback: () -> Unit,
    onPlayNext: () -> Unit,
    onPreviousOrRestart: () -> Unit
) {
    val currentTrack = state.nowPlayingTrack
    val currentWork = currentTrack?.let { state.workForTrack(it) }
    val title = currentTrack?.title ?: "Nothing playing"
    val subtitle = currentWork?.title ?: "Select a Track"
    val nextTrack = state.nextPlayableTrack()
    val onPlayPause = {
        when {
            state.isPlaying -> onPauseSave()
            state.nowPlayingTrack != null -> onResumePlayback()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .clickable(onClick = onOpenPlayer)
    ) {
        ProgressLine(
            progress = playbackProgress(state.currentPlaybackState()?.positionMs ?: 0, state.nowPlayingTrack?.durationMs ?: 0),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, AudixaLine)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverArt(title = title, workId = currentTrack?.workId, modifier = Modifier.size(54.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onPreviousOrRestart, enabled = currentTrack != null) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous track", tint = AudixaInk, modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onPlayPause, enabled = currentTrack != null) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Stop" else "Play",
                    tint = AudixaInk,
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(onClick = onPlayNext, enabled = currentTrack != null && nextTrack != null) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next track", tint = AudixaInk, modifier = Modifier.size(28.dp))
            }
        }
    }
}

private data class SyncTransferWork(
    val workId: String?,
    val title: String,
    val trackCount: Int,
    val completedTracks: Int,
    val totalMegabytes: Int,
    val completedMegabytes: Int,
    val progress: Float
)

private data class SyncIssueWork(
    val workId: String?,
    val title: String,
    val message: String
)

private data class SyncPanelData(
    val progress: Float,
    val completedItems: Int,
    val totalItems: Int,
    val downloading: List<SyncTransferWork>,
    val uploading: List<SyncTransferWork>,
    val queued: List<SyncTransferWork>,
    val issue: SyncIssueWork?
)

@Composable
private fun SyncStatusPanel(
    state: AudixaUiState,
    onPauseSync: () -> Unit,
    onResumeSync: () -> Unit,
    onRetrySync: () -> Unit,
    onOpenWork: (String) -> Unit
) {
    val data = remember(state.workRows, state.syncState, state.isSyncing, state.isSyncPaused) {
        state.syncPanelData()
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var downloadingExpanded by rememberSaveable { mutableStateOf(true) }
    var uploadingExpanded by rememberSaveable { mutableStateOf(true) }
    var queuedExpanded by rememberSaveable { mutableStateOf(false) }
    var issuesExpanded by rememberSaveable { mutableStateOf(true) }
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val title = if (state.isSyncPaused) "Sync paused" else "Syncing"
    val detail = data.syncDetailLabel(state.isSyncPaused)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, AudixaLine, shape)
            .padding(horizontal = 20.dp, vertical = if (expanded) 12.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = true },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    title,
                    color = AudixaInk,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    detail,
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ProgressLine(progress = data.progress, modifier = Modifier.fillMaxWidth())
            }
            return@Column
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clickable { expanded = false },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(AudixaLine)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (state.isSyncPaused) "Sync paused" else "Syncing library",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        detail,
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TonalButton(
                    text = if (state.isSyncPaused) "Resume" else "Pause",
                    icon = if (state.isSyncPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.width(112.dp),
                    onClick = if (state.isSyncPaused) onResumeSync else onPauseSync
                )
            }
            ProgressLine(progress = data.progress, modifier = Modifier.fillMaxWidth())
            SyncDivider()
            if (data.downloading.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.FileDownload,
                    title = "Downloading now",
                    count = data.downloading.size,
                    expanded = downloadingExpanded,
                    onToggle = { downloadingExpanded = !downloadingExpanded }
                ) {
                    data.downloading.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            if (data.uploading.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.FileUpload,
                    title = "Uploading",
                    count = data.uploading.size,
                    expanded = uploadingExpanded,
                    onToggle = { uploadingExpanded = !uploadingExpanded }
                ) {
                    data.uploading.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            if (data.queued.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.PlaylistPlay,
                    title = "Queued next",
                    count = data.queued.size,
                    expanded = queuedExpanded,
                    onToggle = { queuedExpanded = !queuedExpanded }
                ) {
                    data.queued.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            data.issue?.let { issue ->
                SyncAccordionSection(
                    icon = Icons.Filled.Warning,
                    title = "Issues",
                    count = 1,
                    expanded = issuesExpanded,
                    onToggle = { issuesExpanded = !issuesExpanded },
                    countLabel = "1",
                    iconTint = MaterialTheme.colorScheme.error
                ) {
                    SyncIssueRow(issue = issue, onRetrySync = onRetrySync, onOpenWork = onOpenWork)
                }
            }
        }
    }
}

@Composable
private fun SyncAccordionSection(
    icon: ImageVector,
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    countLabel: String = workCountLabel(count),
    iconTint: Color = AudixaInk,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clickable(onClick = onToggle),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            Text(
                "$title ($countLabel)",
                color = AudixaInk,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (expanded) "⌄" else "›",
                color = AudixaMuted,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(22.dp)
            )
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
        SyncDivider()
    }
}

@Composable
private fun SyncTransferRow(
    item: SyncTransferWork,
    onOpenWork: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = item.workId != null) { item.workId?.let(onOpenWork) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = item.title, workId = item.workId, modifier = Modifier.size(52.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                item.title,
                color = AudixaInk,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${item.completedTracks} / ${item.trackCount} tracks  •  ${item.completedMegabytes} MB / ${item.totalMegabytes} MB",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            ProgressLine(progress = item.progress, modifier = Modifier.fillMaxWidth())
        }
        item.workId?.let { workId ->
            IconButton(onClick = { onOpenWork(workId) }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Open work details", tint = AudixaInk)
            }
        }
    }
}

@Composable
private fun SyncIssueRow(
    issue: SyncIssueWork,
    onRetrySync: () -> Unit,
    onOpenWork: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = issue.workId != null) { issue.workId?.let(onOpenWork) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = issue.title, workId = issue.workId, modifier = Modifier.size(52.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                issue.title,
                color = AudixaInk,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                issue.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onRetrySync) {
            Text("Retry", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        }
        issue.workId?.let { workId ->
            IconButton(onClick = { onOpenWork(workId) }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Open issue work details", tint = AudixaInk)
            }
        }
    }
}

@Composable
private fun SyncDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(AudixaLine)
    )
}

private fun AudixaUiState.syncPanelData(): SyncPanelData {
    val progress = when {
        isSyncPaused -> 0.42f
        isSyncing -> 0.42f
        else -> 1f
    }
    val totalWorks = workRows.size.coerceAtLeast(1)
    val totalTracks = workRows.sumOf { it.work.trackCount.coerceAtLeast(1) }.coerceAtLeast(totalWorks)
    val totalItems = (totalWorks + totalTracks).coerceAtLeast(1)
    val completedItems = (totalItems * progress).roundToInt().coerceIn(0, totalItems)
    if (workRows.isEmpty()) {
        val item = SyncTransferWork(
            workId = null,
            title = "Library catalog",
            trackCount = 1,
            completedTracks = 1,
            totalMegabytes = 24,
            completedMegabytes = (24 * progress).roundToInt().coerceAtLeast(1),
            progress = progress
        )
        return SyncPanelData(
            progress = progress,
            completedItems = completedItems,
            totalItems = totalItems,
            downloading = listOf(item),
            uploading = emptyList(),
            queued = emptyList(),
            issue = syncState?.lastError?.let { SyncIssueWork(null, "Sync request", "Failed - Tap to retry") }
        )
    }

    val downloadingRows = workRows.take(2)
    val uploadingRows = workRows
        .filterNot { row -> downloadingRows.any { it.work.id == row.work.id } }
        .filter { it.inProgress || it.favorite }
        .take(1)
        .ifEmpty {
            workRows
                .filterNot { row -> downloadingRows.any { it.work.id == row.work.id } }
                .take(1)
        }
    val activeIds = (downloadingRows + uploadingRows).map { it.work.id }.toSet()
    val queuedRows = workRows.filterNot { it.work.id in activeIds }.take(3)
    val issueRow = syncState?.lastError?.let {
        val row = workRows.firstOrNull()
        SyncIssueWork(
            workId = row?.work?.id,
            title = row?.work?.title ?: "Sync request",
            message = "Failed - Tap to retry"
        )
    }

    return SyncPanelData(
        progress = progress,
        completedItems = completedItems,
        totalItems = totalItems,
        downloading = downloadingRows.mapIndexed { index, row -> row.toSyncTransferWork((progress + index * 0.12f).coerceIn(0.18f, 0.86f)) },
        uploading = uploadingRows.mapIndexed { index, row -> row.toSyncTransferWork((progress - 0.10f + index * 0.08f).coerceIn(0.16f, 0.72f)) },
        queued = queuedRows.map { row -> row.toSyncTransferWork(0f) },
        issue = issueRow
    )
}

private fun WorkSearchRow.toSyncTransferWork(progress: Float): SyncTransferWork {
    val tracks = work.trackCount.coerceAtLeast(1)
    val totalMegabytes = (tracks * 64 + 28).coerceAtLeast(48)
    val completedTracks = if (progress <= 0f) 0 else (tracks * progress).roundToInt().coerceIn(1, tracks)
    val completedMegabytes = if (progress <= 0f) 0 else (totalMegabytes * progress).roundToInt().coerceIn(1, totalMegabytes)
    return SyncTransferWork(
        workId = work.id,
        title = work.title,
        trackCount = tracks,
        completedTracks = completedTracks,
        totalMegabytes = totalMegabytes,
        completedMegabytes = completedMegabytes,
        progress = progress
    )
}

private fun SyncPanelData.syncDetailLabel(paused: Boolean): String {
    val percent = (progress * 100).roundToInt().coerceIn(0, 100)
    val remainingMinutes = ((1f - progress) * 4f).roundToInt().coerceAtLeast(1)
    val stateLabel = if (paused) "paused" else "complete"
    return "$percent% $stateLabel  •  $completedItems / $totalItems items  •  about $remainingMinutes min left"
}

private fun workCountLabel(count: Int): String =
    "$count ${if (count == 1) "work" else "works"}"

@Composable
private fun CoverArt(
    title: String,
    workId: String? = null,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    cornerRadius: Dp? = null,
    showInitials: Boolean = true
) {
    val context = LocalContext.current
    val localCoverFiles = remember(workId) {
        workId?.let {
            listOf(
                File(context.filesDir, "assets/covers/$it/front.jpg"),
                File(context.filesDir, "assets/covers/$it/front.png"),
                File(context.filesDir, "assets/covers/$it/front.webp")
            )
        } ?: emptyList()
    }
    val localCoverStamp = localCoverFiles.joinToString("|") { file ->
        if (file.exists()) {
            "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        } else {
            "${file.absolutePath}:missing"
        }
    }
    val coverBitmap = remember(workId, localCoverStamp) {
        workId?.let {
            runCatching {
                context.assets.open("covers/$it/front.jpg").use { input ->
                    BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            }.getOrNull() ?: localCoverFiles.firstNotNullOfOrNull { file ->
                runCatching {
                    file
                    .takeIf(File::exists)
                    ?.inputStream()
                    ?.use { input -> BitmapFactory.decodeStream(input)?.asImageBitmap() }
                }.getOrNull()
            }
        }
    }
    val palette = remember(title) { coverPalette(title) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius ?: if (large) 16.dp else 8.dp))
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

        if (showInitials) {
            Text(
                title.initials(),
                color = Color.White.copy(alpha = 0.92f),
                style = if (large) MaterialTheme.typography.displayMedium else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center
            )
        }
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
private fun LayoutPresetDropdown(
    current: LibraryLayoutPreset,
    onSelect: (LibraryLayoutPreset) -> Unit
) {
    DropdownChipButton(
        label = "",
        icon = if (current.isGrid) Icons.Filled.GridView else Icons.Filled.ViewList,
        selected = true,
        modifier = Modifier.width(58.dp)
    ) { dismiss ->
        LibraryLayoutPreset.entries.forEach { preset ->
            DropdownAction(preset.label, selected = preset == current) {
                onSelect(preset)
                dismiss()
            }
        }
    }
}

@Composable
private fun DropdownChipButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box(modifier = modifier) {
        FilterChipButton(
            label = label,
            icon = icon,
            selected = selected,
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = AudixaSurface,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, AudixaLine)
        ) {
            content { expanded = false }
        }
    }
}

@Composable
private fun DropdownAction(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier
            .height(42.dp)
            .background(if (selected) Color(0x1416B8B2) else Color.Transparent),
        text = {
            Text(
                text,
                color = AudixaInk,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        leadingIcon = {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(18.dp))
            }
        }
    )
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
        if (label.isNotEmpty()) {
            Text(
                label,
                color = AudixaInk,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(7.dp))
        }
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
private fun SyncSettingsCard(
    state: AudixaUiState,
    driveAccountEmail: String?,
    onSync: () -> Unit,
    onConnectDrive: () -> Unit
) {
    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CloudDone, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(28.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Sync",
                    color = AudixaInk,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    state.syncLabel(),
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Capsule(text = if (state.isSyncing) "Syncing" else "Up to date", filled = true)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TonalButton(
                text = "Sync now",
                tone = ButtonTone.Secondary,
                enabled = !state.isSyncing,
                modifier = Modifier.weight(1f),
                onClick = onSync
            )
            TonalButton(
                text = driveAccountEmail ?: "Connect Drive",
                tone = ButtonTone.Secondary,
                modifier = Modifier.weight(1f),
                onClick = onConnectDrive
            )
        }
    }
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
            Text(
                title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            detail?.let {
                Text(
                    it,
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
private fun UpNextBlock(
    state: AudixaUiState,
    onShowAll: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit
) {
    var draggedTrackId by remember { mutableStateOf<String?>(null) }
    var draggedOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeight = 56.dp
    val rowSpacing = 12.dp
    val rowSlot = rowHeight + rowSpacing
    val rowSlotPx = with(density) { rowSlot.toPx() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Up Next", color = AudixaInk, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        val tracks = state.upNextTracks()
        val upNext = tracks.take(4)
        val displayedUpNext = remember { mutableStateListOf<TrackEntity>().also { it.addAll(upNext) } }
        val upNextSignature = upNext.joinToString("|") { it.id }
        LaunchedEffect(upNextSignature, draggedTrackId) {
            if (draggedTrackId == null) {
                displayedUpNext.replaceWith(upNext)
            }
        }
        fun applyDragDelta(trackId: String, delta: Float) {
            draggedOffsetY += delta
            val fromIndex = displayedUpNext.indexOfFirst { it.id == trackId }
            if (fromIndex < 0) return
            val requestedSteps = (draggedOffsetY / rowSlotPx).roundToInt()
            if (requestedSteps == 0) return
            val toIndex = (fromIndex + requestedSteps).coerceIn(0, displayedUpNext.lastIndex)
            val appliedSteps = toIndex - fromIndex
            if (appliedSteps == 0) return
            displayedUpNext.move(fromIndex, toIndex)
            onMoveQueueTrack(trackId, appliedSteps)
            draggedOffsetY -= appliedSteps * rowSlotPx
        }
        if (upNext.isEmpty()) {
            Text("Queue is empty", color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(queueStackHeight(displayedUpNext.size, rowHeight, rowSpacing))
            ) {
                displayedUpNext.forEachIndexed { index, track ->
                    key(track.id) {
                        val isDragging = draggedTrackId == track.id
                        val targetY = rowSlot * index.toFloat()
                        val animatedY by animateDpAsState(targetY, label = "up-next-row-y-${track.id}")
                        val dragOffsetDp = with(density) { draggedOffsetY.toDp() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .offset(y = if (isDragging) targetY + dragOffsetDp else animatedY)
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    alpha = if (isDragging) 0.96f else 1f
                                },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(title = track.title, workId = track.workId, modifier = Modifier.size(56.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(state.creatorLabelForTrack(track), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            QueueDragHandle(
                                trackId = track.id,
                                tint = AudixaMuted,
                                onDragStart = {
                                    draggedTrackId = track.id
                                    draggedOffsetY = 0f
                                },
                                onDragDelta = { delta -> applyDragDelta(track.id, delta) },
                                onDragEnd = {
                                    draggedTrackId = null
                                    draggedOffsetY = 0f
                                }
                            )
                        }
                    }
                }
            }
            if (tracks.size > 4) {
                TextButton(
                    onClick = onShowAll,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text("Show All", color = AudixaTeal)
                }
            }
        }
    }
}

private fun queueStackHeight(itemCount: Int, rowHeight: Dp, rowSpacing: Dp): Dp =
    if (itemCount <= 0) 0.dp else rowHeight * itemCount.toFloat() + rowSpacing * (itemCount - 1).toFloat()

private fun MutableList<TrackEntity>.replaceWith(tracks: List<TrackEntity>) {
    clear()
    addAll(tracks)
}

private fun MutableList<TrackEntity>.move(fromIndex: Int, toIndex: Int) {
    if (fromIndex == toIndex) return
    val track = removeAt(fromIndex)
    add(toIndex, track)
}

@Composable
private fun QueueDragHandle(
    trackId: String,
    tint: Color,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    Icon(
        Icons.Filled.DragHandle,
        contentDescription = "Reorder track",
        tint = tint,
        modifier = Modifier
            .size(34.dp)
            .pointerInput(trackId) {
                awaitPointerEventScope {
                    var wasPressed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val dragAmount = event.changes.firstOrNull()?.positionChange()?.y ?: 0f
                        val isPressed = event.changes.any { it.pressed }
                        event.changes.forEach { it.consume() }
                        if (!isPressed) {
                            if (wasPressed) {
                                onDragEnd()
                            }
                            wasPressed = false
                            continue
                        }
                        if (!wasPressed) {
                            onDragStart()
                            wasPressed = true
                        }
                        if (dragAmount != 0f) {
                            onDragDelta(dragAmount)
                        }
                    }
                }
            }
    )
}

private fun QueueTrackSubtitle(
    state: AudixaUiState,
    track: TrackEntity
): String {
    val creator = state.creatorLabelForTrack(track)
    val duration = formatDuration(track.durationMs)
    return listOf(creator.takeIf { it.isNotBlank() }, duration)
        .filterNotNull()
        .joinToString("  •  ")
}

private fun AudixaUiState.creatorLabelForTrack(track: TrackEntity): String =
    creatorLabelsByWorkId[track.workId]
        ?: workForTrack(track)?.title
        ?: "Creator"

@Composable
private fun QueueTrackSubtitleText(
    state: AudixaUiState,
    track: TrackEntity,
    color: Color
) {
    Text(
        QueueTrackSubtitle(state, track),
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpNextBottomSheet(
    state: AudixaUiState,
    onDismiss: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onResumePlayback: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit
) {
    val current = state.nowPlayingTrack
    val queue = if (current == null) state.trackQueue else state.upNextTracks()
    var draggedTrackId by remember { mutableStateOf<String?>(null) }
    var draggedOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeight = 78.dp
    val rowSpacing = 2.dp
    val rowSlot = rowHeight + rowSpacing
    val rowSlotPx = with(density) { rowSlot.toPx() }
    val listScrollState = rememberScrollState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val displayedQueue = remember { mutableStateListOf<TrackEntity>().also { it.addAll(queue) } }
    val queueSignature = queue.joinToString("|") { it.id }
    LaunchedEffect(queueSignature, draggedTrackId) {
        if (draggedTrackId == null) {
            displayedQueue.replaceWith(queue)
        }
    }
    fun applyDragDelta(trackId: String, delta: Float) {
        draggedOffsetY += delta
        val fromIndex = displayedQueue.indexOfFirst { it.id == trackId }
        if (fromIndex < 0) return
        val requestedSteps = (draggedOffsetY / rowSlotPx).roundToInt()
        if (requestedSteps == 0) return
        val toIndex = (fromIndex + requestedSteps).coerceIn(0, displayedQueue.lastIndex)
        val appliedSteps = toIndex - fromIndex
        if (appliedSteps == 0) return
        displayedQueue.move(fromIndex, toIndex)
        onMoveQueueTrack(trackId, appliedSteps)
        draggedOffsetY -= appliedSteps * rowSlotPx
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = AudixaInk,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverArt(
                    title = current?.title ?: "Audixa",
                    workId = current?.workId,
                    modifier = Modifier.size(66.dp),
                    showInitials = current != null
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        current?.title ?: "Nothing playing",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        current?.let { state.creatorLabelForTrack(it) } ?: "Select a Track",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = {
                    if (state.isPlaying) {
                        onPauseSave()
                    } else {
                        onResumePlayback()
                    }
                }, enabled = current != null) {
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause current track" else "Play current track",
                        tint = AudixaInk,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            if (displayedQueue.isEmpty()) {
                Text(
                    "Queue is empty",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 8.dp)
                        .verticalScroll(listScrollState)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(queueStackHeight(displayedQueue.size, rowHeight, rowSpacing))
                    ) {
                        displayedQueue.forEachIndexed { index, track ->
                            key(track.id) {
                                val isDragging = draggedTrackId == track.id
                                val targetY = rowSlot * index.toFloat()
                                val animatedY by animateDpAsState(targetY, label = "queue-sheet-row-y-${track.id}")
                                val dragOffsetDp = with(density) { draggedOffsetY.toDp() }
                                QueueSheetTrackRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(rowHeight)
                                        .offset(y = if (isDragging) targetY + dragOffsetDp else animatedY),
                                    track = track,
                                    isPlaying = track.id == state.nowPlayingTrackId,
                                    isDragging = isDragging,
                                    state = state,
                                    onClick = {
                                        onPlay(track)
                                        onDismiss()
                                    },
                                    onDragStart = {
                                        draggedTrackId = track.id
                                        draggedOffsetY = 0f
                                    },
                                    onDragDelta = { delta -> applyDragDelta(track.id, delta) },
                                    onDragEnd = {
                                        draggedTrackId = null
                                        draggedOffsetY = 0f
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSheetTrackRow(
    modifier: Modifier = Modifier,
    track: TrackEntity,
    isPlaying: Boolean,
    isDragging: Boolean,
    state: AudixaUiState,
    onClick: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer { alpha = if (isDragging) 0.96f else 1f }
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isPlaying) Color(0x1416B8B2) else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = track.title, workId = track.workId, modifier = Modifier.size(58.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                track.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            QueueTrackSubtitleText(state = state, track = track, color = AudixaMuted)
        }
        QueueDragHandle(
            trackId = track.id,
            tint = AudixaMuted,
            onDragStart = onDragStart,
            onDragDelta = onDragDelta,
            onDragEnd = onDragEnd,
        )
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

private fun AudixaUiState.currentPlaybackState(): PlaybackStateEntity? {
    val trackId = nowPlayingTrackId ?: return null
    return nowPlayingPlaybackState ?: tracks.firstOrNull { it.track.id == trackId }?.state
}

private fun AudixaUiState.workForTrack(track: TrackEntity): WorkEntity? =
    workRows.firstOrNull { it.work.id == track.workId }?.work

private fun List<CreatorEntity>.creatorLabel(): String =
    joinToString(" · ") { it.name }

private fun AudixaUiState.upNextTracks(): List<TrackEntity> {
    if (trackQueue.isEmpty()) return emptyList()
    val currentId = nowPlayingTrackId ?: return trackQueue
    val currentIndex = trackQueue.indexOfFirst { it.id == currentId }
    return if (currentIndex >= 0) trackQueue.drop(currentIndex + 1) else trackQueue
}

private fun AudixaUiState.syncLabel(): String =
    syncState?.lastSyncFinishedAt?.let { "Last synced ${formatClockTime(it)}" }
        ?: status.ifBlank { "Not synced" }

private fun WorkEntity.kindLabel(): String =
    kind.split('-', '_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
        .ifBlank { "Work" }

private fun String.kindLabel(): String =
    split('-', '_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
        .ifBlank { "Work" }

private fun WorkEntity.durationHint(): Long = trackCount.coerceAtLeast(1) * 240_000L

private fun WorkSearchRow.totalDurationHint(): Long = work.durationHint()

private fun AudixaUiState.nextPlayableTrack(): TrackEntity? {
    val source = trackQueue
    if (source.isEmpty()) {
        return null
    }
    val currentId = nowPlayingTrackId ?: return null
    val index = source.indexOfFirst { it.id == currentId }
    return source.getOrNull(index + 1)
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
        sourceKind = "cd",
        releaseYear = 2026,
        tags = "drama, spoken-word, music",
        importedAt = "2026-05-31T00:00:00Z",
        updatedAt = "2026-05-31T00:00:00Z",
        trackCount = 8,
        coverAssetId = null
    )
    val track = TrackEntity(
        id = "track_1",
        workId = work.id,
        discNumber = 1,
        trackIndex = 1,
        title = "第2話 まっさらな私たち",
        durationMs = 2_412_000,
        audioAssetId = "asset_1"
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
            BookmarkRow(BookmarkEntity(trackId = track.id, workId = work.id, positionMs = 64_000, createdAt = 1_780_000_000_000), track.title, work.title)
        ),
        smartCollections = listOf(SmartCollectionEntity("recent", "Recently Played", "recent", 1)),
        selectedWorkId = work.id,
        status = "同期完了",
        isSyncing = true,
        nowPlayingTrackId = track.id,
        queueMode = QueueMode.Work
    )
    AudixaTheme {
        AudixaHomeContent(
            state = state,
            playerState = state,
            onSync = {},
            onPauseSync = {},
            onResumeSync = {},
            onRetrySync = {},
            driveAccountEmail = null,
            onConnectDrive = {},
            onSetQuery = {},
            onToggleFilter = {},
            onSelectSmartCollection = {},
            onSelectWork = {},
            onSelectCreator = {},
            onSetQueueMode = {},
            onQueueFilteredWorks = {},
            onQueueSelectedWork = {},
            onMoveQueueTrack = { _, _ -> },
            onClearQueue = {},
            onShuffleQueue = {},
            onPlay = {},
            onPlayLibraryTrack = {},
            onPlaySelected = {},
            onFavorite = {},
            onQueueWork = {},
            onQueueTrack = {},
            onPauseSave = {},
            onSavePosition = {},
            onSeekRelative = {},
            onPlayNext = {},
            onSleepTimer = {},
            onResumePlayback = {},
            onPreviousOrRestart = {},
            onPlayWork = {},
            onPlayWorkFromTrack = { _, _ -> },
            onPlayCreatorFromTrack = { _, _ -> },
            onSetLibraryDisplayUnit = {},
            onSetLibrarySortMode = {},
            onSetLibraryLayoutPreset = {},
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
            onOpenWorkEditor = {},
            onCloseWorkEditor = {},
            onSetEditTitle = {},
            onSetEditKind = {},
            onSetEditTags = {},
            onSetEditSearchKeyword = {},
            onSetEditCoverImageUri = {},
            onSetEditCreatorName = { _, _ -> },
            onAddEditCreator = {},
            onRemoveEditCreator = {},
            onSetEditTrackTitle = { _, _ -> },
            onSearchEditMetadata = {},
            onApplyMetadataCandidate = {},
            onSaveWorkEdit = {}
        )
    }
}
