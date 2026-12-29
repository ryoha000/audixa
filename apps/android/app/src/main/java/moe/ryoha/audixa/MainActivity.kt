package moe.ryoha.audixa

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.content.ContextCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import coil.request.ImageRequest
import java.io.File
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlin.math.roundToLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.ryoha.audixa.data.displayCreatorName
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
import moe.ryoha.audixa.sonos.SonosDevice
import moe.ryoha.audixa.ui.theme.AudixaInk
import moe.ryoha.audixa.ui.theme.AudixaLine
import moe.ryoha.audixa.ui.theme.AudixaMuted
import moe.ryoha.audixa.ui.theme.AudixaSurface
import moe.ryoha.audixa.ui.theme.AudixaTeal
import moe.ryoha.audixa.ui.theme.AudixaTealSoft
import moe.ryoha.audixa.ui.theme.AudixaTheme

class MainActivity : ComponentActivity() {
    private val audixaViewModel: AudixaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        setContent {
            AudixaTheme {
                val viewModel = audixaViewModel
                val context = LocalContext.current
                val driveRequiredScopes = remember {
                    arrayOf(
                        Scope("openid"),
                        Scope("email"),
                        Scope("profile"),
                        Scope("https://www.googleapis.com/auth/drive.file"),
                        Scope("https://www.googleapis.com/auth/drive.readonly")
                    )
                }
                var driveAccountEmail by remember {
                    val account = GoogleSignIn.getLastSignedInAccount(context)
                    mutableStateOf(account?.takeIf { GoogleSignIn.hasPermissions(it, *driveRequiredScopes) }?.email)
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
                        .requestScopes(driveRequiredScopes.first(), *driveRequiredScopes.drop(1).toTypedArray())
                        .build()
                    val client = GoogleSignIn.getClient(context, options)
                    driveAccountEmail = null
                    client.signOut().addOnCompleteListener {
                        driveSignInLauncher.launch(client.signInIntent)
                    }
                    Unit
                }
                AudixaHome(
                    viewModel = viewModel,
                    driveAccountEmail = driveAccountEmail,
                    onConnectDrive = connectDrive,
                    onPlayTrack = viewModel::playTrackFile,
                    onCurrentPosition = viewModel::currentPlaybackPosition,
                    onPause = viewModel::pausePlayback,
                    onResumePlayback = viewModel::resumePlayback,
                    onSeekRelative = viewModel::seekPlaybackRelative,
                    onSeekToPosition = viewModel::seekPlaybackTo,
                    onSeekToStart = viewModel::seekPlaybackToStart,
                    onSetPlaybackVolume = viewModel::setPlaybackVolume,
                    onSetPlaybackSpeed = viewModel::setPlayerPlaybackSpeed
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val delta = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> HARDWARE_SONOS_VOLUME_STEP_PERCENT
            KeyEvent.KEYCODE_VOLUME_DOWN -> -HARDWARE_SONOS_VOLUME_STEP_PERCENT
            else -> return super.onKeyDown(keyCode, event)
        }
        return audixaViewModel.adjustSonosPlaybackVolume(delta) || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val volumeKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        return (volumeKey && audixaViewModel.routesHardwareVolumeToSonos()) || super.onKeyUp(keyCode, event)
    }

    private companion object {
        const val HARDWARE_SONOS_VOLUME_STEP_PERCENT = 2
    }
}

private enum class ButtonTone {
    Primary,
    Secondary,
    Ghost
}

private val LocalPlaybackPosition = staticCompositionLocalOf<State<Long?>?> { null }

@Composable
private fun rememberPlaybackPosition(state: AudixaUiState, currentPosition: () -> Long): State<Long?> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val track = state.nowPlayingTrack
    val position = remember(track?.id) { mutableStateOf<Long?>(null) }
    val playing = state.isPlaying
    val preparing = state.isPreparingPlayback
    val pausedPosition = if (playing) null else state.currentPlaybackState()?.positionMs
    LaunchedEffect(lifecycle, track, playing, preparing, pausedPosition, currentPosition) {
        if (track == null || preparing) {
            position.value = null
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val current = currentPosition().coerceAtLeast(0L)
                position.value = if (track.durationMs > 0L) current.coerceAtMost(track.durationMs) else current
                if (playing) delay(500)
            } while (playing)
        }
    }
    return position
}

private enum class ActiveDialog {
    None,
    SearchOptions,
    Filters,
    SkipInterval,
    PlaybackSpeed,
    SleepTimer,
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
    onSeekToPosition: (Long) -> Unit = {},
    onSeekToStart: () -> Unit = {},
    onSetPlaybackVolume: (Int) -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerUiState by viewModel.playerUiState.collectAsStateWithLifecycle()
    uiState.playbackOutputNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPlaybackOutputNotice,
            title = { Text("再生先のお知らせ") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissPlaybackOutputNotice) { Text("閉じる") }
            }
        )
    }
    val context = LocalContext.current
    var pendingLocalNetworkAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingLocalNetworkAction
        pendingLocalNetworkAction = null
        if (granted) {
            action?.invoke()
        } else {
            viewModel.reportPlaybackError("Sonosの探索と再生にはNearby devices権限が必要です")
        }
    }
    val runWithLocalNetworkPermission: (() -> Unit) -> Unit = { action ->
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingLocalNetworkAction = action
            localNetworkPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }
    val runPlaybackWithSonosPermission: (() -> Unit) -> Unit = { action ->
        if (uiState.playbackOutput == PlaybackOutput.Sonos) {
            runWithLocalNetworkPermission(action)
        } else {
            action()
        }
    }
    // Read this state only in the progress controls. The library and queue need no half-second ticks.
    val playbackPosition = rememberPlaybackPosition(playerUiState, onCurrentPosition)
    val coverSources = remember(context, uiState.coverRefreshKey) { CoverSources(context.applicationContext) }
    CompositionLocalProvider(
        LocalCoverSources provides coverSources,
        LocalPlaybackPosition provides playbackPosition
    ) {
        AudixaHomeContent(
            modifier = modifier,
            state = uiState,
            playerState = playerUiState,
            onSync = viewModel::sync,
            onPreviewSyncUi = viewModel::previewSyncUi,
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
            onQueueFilteredWorks = viewModel::queueFilteredWorks,
            onQueueSelectedWork = viewModel::queueSelectedWork,
            onMoveQueueTrack = viewModel::moveQueueTrack,
            onPlay = { track -> runPlaybackWithSonosPermission { viewModel.playTrack(track, onPlayTrack) } },
            onPlayLibraryTrack = { track, rows -> runPlaybackWithSonosPermission { viewModel.playLibraryTrack(track, rows, onPlayTrack) } },
            onPlaySelected = {
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playSelected(onPlayTrack) }
                } else {
                    viewModel.playSelected(onPlayTrack)
                }
            },
            onFavorite = viewModel::toggleFavorite,
            onQueueWork = viewModel::queueWork,
            onQueueTrack = viewModel::queueTrack,
            onPauseSave = { viewModel.pauseCurrent(onCurrentPosition(), onPause) },
            onSavePosition = { viewModel.saveCurrentPosition(onCurrentPosition()) },
            onSeekRelative = { deltaMs ->
                onSeekRelative(deltaMs)
                viewModel.saveCurrentPosition(onCurrentPosition())
            },
            onSeekToPosition = onSeekToPosition,
            onSetPlaybackVolume = onSetPlaybackVolume,
            onPlayNext = {
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playNext(onCurrentPosition(), onPlayTrack) }
                } else {
                    viewModel.playNext(onCurrentPosition(), onPlayTrack)
                }
            },
            onSleepTimer = { minutes -> viewModel.setSleepTimer(minutes, onPause) },
            onResumePlayback = { viewModel.resumeCurrent(onResumePlayback, onPlayTrack) },
            onPreviousOrRestart = {
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playPreviousOrRestart(onCurrentPosition(), onSeekToStart, onPlayTrack) }
                } else {
                    viewModel.playPreviousOrRestart(onCurrentPosition(), onSeekToStart, onPlayTrack)
                }
            },
            onDownloadWork = viewModel::downloadWork,
            onPlayWork = { workId ->
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playWork(workId, onPlayTrack) }
                } else {
                    viewModel.playWork(workId, onPlayTrack)
                }
            },
            onPlayWorkFromTrack = { workId, trackId ->
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playWorkFromTrack(workId, trackId, onPlayTrack) }
                } else {
                    viewModel.playWorkFromTrack(workId, trackId, onPlayTrack)
                }
            },
            onPlayCreatorFromTrack = { creatorId, trackId ->
                if (uiState.playbackOutput == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.playCreatorFromTrack(creatorId, trackId, onPlayTrack) }
                } else {
                    viewModel.playCreatorFromTrack(creatorId, trackId, onPlayTrack)
                }
            },
            onSetLibraryDisplayUnit = viewModel::setLibraryDisplayUnit,
            onSetLibrarySortMode = viewModel::setLibrarySortMode,
            onSetLibraryLayoutPreset = viewModel::setLibraryLayoutPreset,
            onSetSkipInterval = viewModel::setSkipIntervalSeconds,
            onSetPlaybackSpeed = { speed ->
                onSetPlaybackSpeed(speed)
                viewModel.setPlaybackSpeed(speed)
            },
            onDiscoverSonosDevices = { runWithLocalNetworkPermission { viewModel.discoverSonosDevices() } },
            onSelectSonosDevice = { device -> runWithLocalNetworkPermission { viewModel.selectSonosDevice(device) } },
            onSetPlaybackOutput = { output ->
                if (output == PlaybackOutput.Sonos) {
                    runWithLocalNetworkPermission { viewModel.setPlaybackOutput(output) }
                } else {
                    viewModel.setPlaybackOutput(output)
                }
            },
            onSetListDensity = viewModel::setListDensity,
            onSetArtworkSize = viewModel::setArtworkSize,
            onSetShowStoreWorks = viewModel::setShowStoreWorks,
            onSetAutoUpdateMetadata = viewModel::setAutoUpdateMetadata,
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
}

@Composable
private fun AudixaHomeContent(
    modifier: Modifier = Modifier,
    state: AudixaUiState,
    playerState: AudixaUiState,
    onSync: () -> Unit,
    onPreviewSyncUi: () -> Unit,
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
    onQueueFilteredWorks: () -> Unit,
    onQueueSelectedWork: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onPlayLibraryTrack: (TrackEntity, List<TrackLibraryRow>) -> Unit,
    onPlaySelected: () -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueWork: (String) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSeekToPosition: (Long) -> Unit,
    onSetPlaybackVolume: (Int) -> Unit,
    onPlayNext: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onResumePlayback: () -> Unit,
    onPreviousOrRestart: () -> Unit,
    onDownloadWork: (String) -> Unit,
    onPlayWork: (String) -> Unit,
    onPlayWorkFromTrack: (String, String) -> Unit,
    onPlayCreatorFromTrack: (String, String) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit,
    onSetLibraryLayoutPreset: (LibraryLayoutPreset) -> Unit,
    onSetSkipInterval: (Int) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onDiscoverSonosDevices: () -> Unit,
    onSelectSonosDevice: (SonosDevice) -> Unit,
    onSetPlaybackOutput: (PlaybackOutput) -> Unit,
    onSetListDensity: (String) -> Unit,
    onSetArtworkSize: (String) -> Unit,
    onSetShowStoreWorks: (Boolean) -> Unit,
    onSetAutoUpdateMetadata: (Boolean) -> Unit,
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
    var libraryWorkPage by rememberSaveable { mutableStateOf(0) }
    var activeDialogName by rememberSaveable { mutableStateOf(ActiveDialog.None.name) }
    var actionWorkId by rememberSaveable { mutableStateOf<String?>(null) }
    var actionTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSonosOutputSheet by rememberSaveable { mutableStateOf(false) }
    var miniPlayerCoverBounds by remember { mutableStateOf<Rect?>(null) }
    var playerCoverBounds by remember { mutableStateOf<Rect?>(null) }
    var coverArtTransition by remember { mutableStateOf<CoverArtTransition?>(null) }
    var pendingCoverTransitionToPlayer by remember { mutableStateOf(false) }
    val activeDialog = runCatching { ActiveDialog.valueOf(activeDialogName) }.getOrDefault(ActiveDialog.None)
    val actionWork = actionWorkId?.let { id -> state.workRows.firstOrNull { it.work.id == id }?.work }
    val actionTrack = actionTrackId?.let { id ->
        state.tracks.firstOrNull { it.track.id == id }?.track ?: state.trackQueue.firstOrNull { it.id == id }
    }
    val closeDialog = {
        activeDialogName = ActiveDialog.None.name
        actionWorkId = null
        actionTrackId = null
    }
    val startCoverTransitionToMiniPlayer = {
        val track = playerState.nowPlayingTrack
        val work = track?.let { playerState.workForTrack(it) }
        val start = playerCoverBounds
        val end = miniPlayerCoverBounds
        pendingCoverTransitionToPlayer = false
        if (track != null && start != null && end != null) {
            coverArtTransition = CoverArtTransition(
                id = System.nanoTime(),
                title = track.title,
                workId = track.workId,
                fallbackText = work?.kindLabel() ?: "音源",
                startBounds = start,
                endBounds = end,
                startCornerRadius = 16.dp,
                endCornerRadius = 8.dp
            )
        }
    }
    val startCoverTransitionToPlayer: (Rect) -> Unit = { playerBounds ->
        val track = playerState.nowPlayingTrack
        val work = track?.let { playerState.workForTrack(it) }
        val start = miniPlayerCoverBounds
        pendingCoverTransitionToPlayer = false
        if (track != null && start != null) {
            coverArtTransition = CoverArtTransition(
                id = System.nanoTime(),
                title = track.title,
                workId = track.workId,
                fallbackText = work?.kindLabel() ?: "音源",
                startBounds = start,
                endBounds = playerBounds,
                startCornerRadius = 8.dp,
                endCornerRadius = 16.dp
            )
        }
    }
    val openPlayerFromMini = {
        if (!showPlayer) {
            pendingCoverTransitionToPlayer = true
        }
        showPlayer = true
    }
    val openSonosOutputSheet = {
        activeDialogName = ActiveDialog.None.name
        showSonosOutputSheet = true
    }
    val openPlayerForUserPlayback = {
        if (!showPlayer) {
            pendingCoverTransitionToPlayer = false
            showPlayer = true
        }
    }
    val playAndOpenPlayer: (TrackEntity) -> Unit = { track ->
        onPlay(track)
        openPlayerForUserPlayback()
    }
    val playLibraryTrackAndOpenPlayer: (TrackEntity, List<TrackLibraryRow>) -> Unit = { track, rows ->
        onPlayLibraryTrack(track, rows)
        openPlayerForUserPlayback()
    }
    val playSelectedAndOpenPlayer = {
        onPlaySelected()
        openPlayerForUserPlayback()
    }
    val resumePlaybackAndOpenPlayer = {
        onResumePlayback()
        openPlayerForUserPlayback()
    }
    val playNextAndOpenPlayer = {
        onPlayNext()
        openPlayerForUserPlayback()
    }
    val previousOrRestartAndOpenPlayer = {
        onPreviousOrRestart()
        openPlayerForUserPlayback()
    }
    val downloadWork: (String) -> Unit = { workId ->
        onDownloadWork(workId)
    }
    val playWorkAndOpenPlayer: (String) -> Unit = { workId ->
        onPlayWork(workId)
        openPlayerForUserPlayback()
    }
    val playWorkFromTrackAndOpenPlayer: (String, String) -> Unit = { workId, trackId ->
        onPlayWorkFromTrack(workId, trackId)
        openPlayerForUserPlayback()
    }
    val playCreatorFromTrackAndOpenPlayer: (String, String) -> Unit = { creatorId, trackId ->
        onPlayCreatorFromTrack(creatorId, trackId)
        openPlayerForUserPlayback()
    }
    val libraryListState = rememberLazyListState()
    val libraryContent = rememberLibraryContent(state)
    val libraryDisplayBackEnabled = !showPlayer &&
        !showSettings &&
        detailWorkId == null &&
        detailCreatorId == null &&
        activeDialog == ActiveDialog.None &&
        !showSonosOutputSheet &&
        state.libraryDisplayUnit != LibraryDisplayUnit.Works

    BackHandler(enabled = libraryDisplayBackEnabled) {
        onSetLibraryDisplayUnit(LibraryDisplayUnit.Works)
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
        onPlay = playAndOpenPlayer,
        onPlaySelected = playSelectedAndOpenPlayer,
        onFavorite = onFavorite,
        onQueueSelectedWork = onQueueSelectedWork,
        onSavePosition = onSavePosition,
        onSleepTimer = onSleepTimer,
        onSetSkipInterval = onSetSkipInterval,
        onSetPlaybackSpeed = onSetPlaybackSpeed,
        onSetListDensity = onSetListDensity,
        onSetArtworkSize = onSetArtworkSize
    )

    @Composable
    fun ContentBehindPlayer() {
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
                            onOpenPlayer = openPlayerFromMini,
                            onPauseSave = onPauseSave,
                            onResumePlayback = resumePlaybackAndOpenPlayer,
                            onOpenSonosOutput = openSonosOutputSheet,
                            onCoverBoundsChanged = { miniPlayerCoverBounds = it },
                            hideCover = coverArtTransition != null
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                SettingsScreen(
                    state = state,
                    contentPadding = innerPadding,
                    onBack = { showSettings = false },
                    onSync = onSync,
                    onPreviewSyncUi = onPreviewSyncUi,
                    driveAccountEmail = driveAccountEmail,
                    onConnectDrive = onConnectDrive,
                    onOpenDialog = { activeDialogName = it.name },
                    onSetShowStoreWorks = onSetShowStoreWorks,
                    onSetAutoUpdateMetadata = onSetAutoUpdateMetadata
                )
            }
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
                            onOpenPlayer = openPlayerFromMini,
                            onPauseSave = onPauseSave,
                            onResumePlayback = resumePlaybackAndOpenPlayer,
                            onOpenSonosOutput = openSonosOutputSheet,
                            onCoverBoundsChanged = { miniPlayerCoverBounds = it },
                            hideCover = coverArtTransition != null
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
                onDownloadWork = downloadWork,
                onPlayWork = playWorkAndOpenPlayer,
                onPauseSave = onPauseSave,
                onPlayTrack = { track -> playWorkFromTrackAndOpenPlayer(track.workId, track.id) },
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
                            onOpenPlayer = openPlayerFromMini,
                            onPauseSave = onPauseSave,
                            onResumePlayback = resumePlaybackAndOpenPlayer,
                            onOpenSonosOutput = openSonosOutputSheet,
                            onCoverBoundsChanged = { miniPlayerCoverBounds = it },
                            hideCover = coverArtTransition != null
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
                onPlayTrack = { track -> playCreatorFromTrackAndOpenPlayer(detailCreatorId.orEmpty(), track.id) },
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
            if (playerState.nowPlayingTrack != null) {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.background)
                        .navigationBarsPadding()
                ) {
                    MiniPlayerBar(
                        state = playerState,
                        onOpenPlayer = openPlayerFromMini,
                        onPauseSave = onPauseSave,
                        onResumePlayback = resumePlaybackAndOpenPlayer,
                        onOpenSonosOutput = openSonosOutputSheet,
                        onCoverBoundsChanged = { miniPlayerCoverBounds = it },
                        hideCover = coverArtTransition != null
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            LibraryScreen(
                state = state,
                content = libraryContent.value,
                contentPadding = innerPadding,
                listState = libraryListState,
                workPage = libraryWorkPage,
                onWorkPageChanged = { libraryWorkPage = it },
                onSetQuery = onSetQuery,
                onToggleFilter = onToggleFilter,
                onSelectWork = onSelectWork,
                onSetLibraryDisplayUnit = onSetLibraryDisplayUnit,
                onSetLibrarySortMode = onSetLibrarySortMode,
                onSetLibraryLayoutPreset = onSetLibraryLayoutPreset,
                onPlayLibraryTrack = playLibraryTrackAndOpenPlayer,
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
    }

    ContentBehindPlayer()

    val showSyncSheet = (state.isSyncing || state.isSyncPaused) &&
        !showPlayer &&
        !showSonosOutputSheet &&
        activeDialog == ActiveDialog.None &&
        detailWorkId == null &&
        detailCreatorId == null
    if (showSyncSheet) {
        SyncStatusBottomSheet(
            state = state,
            onPauseSync = onPauseSync,
            onResumeSync = onResumeSync,
            onRetrySync = onRetrySync,
            onOpenWork = { workId ->
                onSelectWork(workId)
                showSettings = false
                detailWorkId = workId
            }
        )
    }

    if (showSonosOutputSheet) {
        SonosOutputBottomSheet(
            state = playerState,
            onDismiss = { showSonosOutputSheet = false },
            onDiscoverSonosDevices = onDiscoverSonosDevices,
            onSelectSonosDevice = onSelectSonosDevice,
            onSetPlaybackOutput = onSetPlaybackOutput
        )
    }

    if (showPlayer && playerState.nowPlayingTrack != null) {
        BackHandler {
            pendingCoverTransitionToPlayer = false
            showPlayer = false
        }
        NowPlayingScreen(
            modifier = modifier,
            state = playerState,
            onBack = {
                pendingCoverTransitionToPlayer = false
                showPlayer = false
            },
            onPlay = playAndOpenPlayer,
            onFavorite = onFavorite,
            onOpenActions = { activeDialogName = ActiveDialog.PlayerActions.name },
            onQueueSelectedWork = onQueueSelectedWork,
            onPauseSave = onPauseSave,
            onSavePosition = onSavePosition,
            onSeekRelative = onSeekRelative,
            onSeekToPosition = onSeekToPosition,
            onSetPlaybackVolume = onSetPlaybackVolume,
            onPlayNext = playNextAndOpenPlayer,
            onResumePlayback = resumePlaybackAndOpenPlayer,
            onPreviousOrRestart = previousOrRestartAndOpenPlayer,
            onMoveQueueTrack = onMoveQueueTrack,
            onCoverBoundsChanged = {
                playerCoverBounds = it
                if (pendingCoverTransitionToPlayer) {
                    startCoverTransitionToPlayer(it)
                }
            },
            hideCover = coverArtTransition != null || pendingCoverTransitionToPlayer,
            onStartCoverTransitionToMiniPlayer = startCoverTransitionToMiniPlayer
        )
    }

    coverArtTransition?.let { transition ->
        CoverArtTransitionOverlay(
            transition = transition,
            onFinished = { finishedId ->
                if (coverArtTransition?.id == finishedId) {
                    coverArtTransition = null
                }
            }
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
    onSavePosition: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onSetSkipInterval: (Int) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit,
    onSetListDensity: (String) -> Unit,
    onSetArtworkSize: (String) -> Unit
) {
    val playerActionWorkId = state.selectedWorkId ?: state.nowPlayingTrack?.workId

    when (activeDialog) {
        ActiveDialog.None -> Unit
        ActiveDialog.SearchOptions -> ActionDialog("検索オプション", onClose) {
            DialogAction("検索をクリア", enabled = state.query.isNotBlank()) {
                onSetQuery("")
                onClose()
            }
            DialogAction("すべてのワーク") {
                onSetQuery("")
                onSelectSmartCollection(null)
                onClose()
            }
            DialogAction("再生中のみ") {
                if (LibraryFilter.InProgress !in state.activeFilters) onToggleFilter(LibraryFilter.InProgress)
                onClose()
            }
            DialogAction("お気に入りのみ") {
                if (LibraryFilter.Favorite !in state.activeFilters) onToggleFilter(LibraryFilter.Favorite)
                onClose()
            }
        }
        ActiveDialog.Filters -> ActionDialog("フィルター", onClose) {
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
        ActiveDialog.SkipInterval -> NumberChoiceDialog(
            title = "スキップ間隔",
            options = listOf(10, 15, 30, 45, 60),
            current = state.preferences.skipIntervalSeconds,
            suffix = " 秒",
            onSelect = onSetSkipInterval,
            onClose = onClose
        )
        ActiveDialog.PlaybackSpeed -> SpeedChoiceDialog(
            current = state.preferences.playbackSpeed,
            onSelect = onSetPlaybackSpeed,
            onClose = onClose
        )
        ActiveDialog.SleepTimer -> NumberChoiceDialog(
            title = "スリープタイマー",
            options = listOf(0, 15, 30, 45, 60),
            current = state.sleepTimerMinutes ?: 0,
            suffix = " 分",
            zeroLabel = "オフ",
            onSelect = { minutes -> onSleepTimer(minutes.takeIf { it > 0 }) },
            onClose = onClose
        )
        ActiveDialog.ListDensity -> TextChoiceDialog(
            title = "リスト密度",
            options = listOf("Comfortable", "Compact", "Spacious"),
            current = state.preferences.listDensity,
            optionLabel = ::listDensityLabel,
            onSelect = onSetListDensity,
            onClose = onClose
        )
        ActiveDialog.ArtworkSize -> TextChoiceDialog(
            title = "カバー",
            options = listOf("Small", "Medium", "Large"),
            current = state.preferences.artworkSize,
            optionLabel = ::artworkSizeLabel,
            onSelect = onSetArtworkSize,
            onClose = onClose
        )
        ActiveDialog.PlayerActions -> ActionDialog(
            when {
                actionWork != null -> "ワーク操作"
                actionTrack != null -> "トラック操作"
                state.nowPlayingTrack != null -> "再生操作"
                else -> "操作"
            },
            onClose
        ) {
            when {
                actionWork != null -> {
                    DialogActionGrid(
                        listOf(
                            DialogActionSpec("詳細", Icons.Filled.LibraryMusic) {
                                onSelectWork(actionWork.id)
                                onClose()
                            },
                            DialogActionSpec("追加", Icons.Filled.PlaylistPlay) {
                                onQueueWork(actionWork.id)
                                onClose()
                            }
                        )
                    )
                }
                actionTrack != null -> {
                    DialogActionGrid(
                        listOf(
                            DialogActionSpec("再生", Icons.Filled.PlayArrow) {
                                onPlay(actionTrack)
                                onClose()
                            },
                            DialogActionSpec("追加", Icons.Filled.PlaylistPlay) {
                                onQueueTrack(actionTrack)
                                onClose()
                            },
                            DialogActionSpec("お気に入り", Icons.Filled.Favorite) {
                                onFavorite(actionTrack)
                                onClose()
                            }
                        )
                    )
                }
                else -> {
                    val actions = buildList {
                        add(DialogActionSpec("保存", Icons.Filled.Bookmark, enabled = state.nowPlayingTrack != null) {
                            onSavePosition()
                            onClose()
                        })
                        add(DialogActionSpec("追加", Icons.Filled.PlaylistPlay, enabled = playerActionWorkId != null) {
                            playerActionWorkId?.let(onQueueWork)
                            onClose()
                        })
                        if (state.selectedWorkId != null) {
                            add(DialogActionSpec("再生", Icons.Filled.PlayArrow) {
                                onPlaySelected()
                                onClose()
                            })
                        }
                        state.nowPlayingTrack?.let { track ->
                            add(DialogActionSpec("お気に入り", Icons.Filled.Favorite) {
                                onFavorite(track)
                                onClose()
                            })
                        }
                    }
                    DialogActionGrid(actions)
                }
            }
        }
    }
}

private data class DialogActionSpec(
    val text: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
private fun DialogActionGrid(actions: List<DialogActionSpec>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        actions.chunked(2).forEach { rowActions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowActions.forEach { action ->
                    DialogAction(
                        text = action.text,
                        icon = action.icon,
                        enabled = action.enabled,
                        dense = true,
                        modifier = if (rowActions.size == 1) Modifier.fillMaxWidth() else Modifier.weight(1f),
                        onClick = action.onClick
                    )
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
    Dialog(
        onDismissRequest = onClose
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 30.dp)
                .widthIn(max = 430.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, AudixaLine)
        ) {
            Column(
                modifier = Modifier.padding(start = 18.dp, top = 13.dp, end = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        title,
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "閉じる", tint = AudixaInk)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
            }
        }
    }
}

@Composable
private fun DialogAction(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    icon: ImageVector? = null,
    enabled: Boolean = true,
    dense: Boolean = false,
    onClick: () -> Unit
) {
    TonalButton(
        text = text,
        icon = icon,
        enabled = enabled,
        tone = ButtonTone.Secondary,
        compact = true,
        dense = dense,
        onClick = onClick,
        modifier = modifier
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
    ActionDialog("再生速度", onClose) {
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
    optionLabel: (String) -> String = { it },
    onSelect: (String) -> Unit,
    onClose: () -> Unit
) {
    ActionDialog(title, onClose) {
        options.forEach { option ->
            val label = optionLabel(option)
            DialogAction(if (option == current) "✓ $label" else label) {
                onSelect(option)
                onClose()
            }
        }
    }
}

@Composable
private fun ScreenHeader(
    subtitle: String? = null,
    compact: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = if (compact) 8.dp else 18.dp,
                bottom = if (compact) 4.dp else if (subtitle == null) 16.dp else 8.dp
            ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Audixa",
                modifier = Modifier.weight(1f),
                color = AudixaInk,
                style = if (compact) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayMedium,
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
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 24.dp,
            top = contentPadding.calculateTopPadding(),
            end = 24.dp,
            bottom = contentPadding.calculateBottomPadding() + navigationBottom + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(subtitle = "ダッシュボード")
        }
        item {
            SettingsCard {
                SettingsHeaderRow(
                    icon = Icons.Filled.CloudDone,
                    title = "同期",
                    detail = state.syncLabel()
                ) {
                    Capsule(text = if (state.isSyncing) "同期中" else "待機中", filled = true)
                }
                TonalButton(
                    text = "同期",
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
                    text = "ライブラリ",
                    icon = Icons.Filled.LibraryMusic,
                    tone = ButtonTone.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenLibrary
                )
                TonalButton(
                    text = "表示中を追加",
                    icon = Icons.Filled.PlaylistPlay,
                    enabled = state.filteredWorks.isNotEmpty(),
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onQueueFilteredWorks
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TonalButton(
                    text = "選択中を再生",
                    icon = Icons.Filled.PlayArrow,
                    enabled = state.selectedWorkId != null,
                    tone = ButtonTone.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onPlaySelected
                )
            }
        }
        item {
            SettingsCard {
                Text("ライブラリ概要", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardStat(label = "ワーク", value = workCount.toString(), modifier = Modifier.weight(1f))
                    DashboardStat(label = "トラック", value = trackCount.toString(), modifier = Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardStat(label = "再生中", value = inProgressCount.toString(), modifier = Modifier.weight(1f))
                    DashboardStat(label = "お気に入り", value = favoriteCount.toString(), modifier = Modifier.weight(1f))
                }
            }
        }
        item {
            Text("最近のワーク", color = AudixaMuted, style = MaterialTheme.typography.bodyLarge)
        }
        if (recentRows.isEmpty()) {
            item {
                EmptyState(
                    title = "ワークがありません",
                    body = "デスクトップで登録したワークを同期すると表示されます。"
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
        CoverArt(
            title = row.work.title,
            workId = row.work.id,
            fallbackText = row.work.kindLabel(),
            modifier = Modifier.size(58.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.work.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${row.work.kindLabel()}  •  ${row.work.trackCount} トラック",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (row.inProgress) {
            Capsule(text = "進行中", filled = true)
        }
    }
}

// Keep one unsearched result and at most one active query per display unit.
@Composable
private fun rememberQueryPage(
    unsearched: MutableState<LibraryContent?>,
    query: String
): MutableState<LibraryContent?> =
    if (query.isBlank()) unsearched else remember(unsearched, query) { mutableStateOf(null) }

// The slots stay in composition across display switches and detail screens.
@Composable
internal fun rememberLibraryContent(state: AudixaUiState): State<LibraryContent?> {
    if (LocalInspectionMode.current) return remember(state) { mutableStateOf(state.libraryContent()) }
    val unit = state.libraryDisplayUnit
    val showStoreWorks = state.preferences.showStoreWorks
    val tracks = remember(
        showStoreWorks, state.activeFilters, state.librarySortMode, state.trackRows
    ) { mutableStateOf<LibraryContent?>(null) }
    val works = remember(tracks, state.workRows) { mutableStateOf<LibraryContent?>(null) }
    val creators = remember(tracks, state.creatorRows) { mutableStateOf<LibraryContent?>(null) }
    val trackPage = rememberQueryPage(tracks, state.query)
    val workPage = rememberQueryPage(works, state.query)
    val creatorPage = rememberQueryPage(creators, state.query)
    val page = when (unit) {
        LibraryDisplayUnit.Works -> workPage
        LibraryDisplayUnit.Tracks -> trackPage
        LibraryDisplayUnit.Creators -> creatorPage
    }
    val previous = remember(unit, showStoreWorks) { mutableStateOf<LibraryContent?>(null) }
    val covers = LocalCoverSources.current
    LaunchedEffect(page, state.isCatalogLoaded, covers) {
        if (!state.isCatalogLoaded) return@LaunchedEffect
        val result = page.value ?: withContext(Dispatchers.Default) {
            state.libraryContent(coroutineContext[Job])
        }.also { page.value = it }
        previous.value = result

        // Publish the shelf first. Preparing its "All" destination never blocks the first draw.
        if (page !== trackPage && state.trackRows.isNotEmpty()) {
            val prepared = trackPage.value ?: withContext(Dispatchers.Default) {
                state.prepareTrackPage(result, coroutineContext[Job])
            }.also { trackPage.value = it }
            // Prime file locations for the first viewport only. Don't decode offscreen bitmaps.
            if (covers != null && prepared.tracks.isNotEmpty()) {
                delay(120)
                for (index in 0 until minOf(8, prepared.tracks.size)) {
                    covers.resolve(prepared.tracks[index].track.workId)
                }
            }
        }
    }
    // Same-screen edits keep the old rows while filtering. Changing unit or visibility clears them.
    return remember(page, previous) { derivedStateOf { page.value ?: previous.value } }
}

@Composable
internal fun LibraryScreen(
    state: AudixaUiState,
    content: LibraryContent?,
    contentPadding: PaddingValues,
    listState: LazyListState,
    workPage: Int,
    onWorkPageChanged: (Int) -> Unit,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectWork: (String) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit,
    onSetLibraryLayoutPreset: (LibraryLayoutPreset) -> Unit,
    onPlayLibraryTrack: (TrackEntity, List<TrackLibraryRow>) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWorkDetail: (String) -> Unit,
    onOpenCreatorDetail: (String) -> Unit
) {
    ReportDrawnWhen { content != null }
    val trackLibraryRows = content?.tracks.orEmpty()
    val libraryItems = content?.items.orEmpty()
    val trackPreviewRows = content?.preview.orEmpty()
    val densityMetrics = remember(state.preferences.listDensity) {
        libraryDensityMetrics(state.preferences.listDensity)
    }
    val artworkDeltaDp = remember(state.preferences.artworkSize) {
        artworkSizeDeltaDp(state.preferences.artworkSize)
    }
    val showTrackPreview = trackPreviewRows.isNotEmpty()
    val showOnlyTrackMatches = libraryItems.isEmpty() && showTrackPreview
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val showPagedWorkShelf = state.libraryDisplayUnit == LibraryDisplayUnit.Works
    val libraryGridRowCount = remember(libraryItems.size, state.libraryLayoutPreset.columns, showPagedWorkShelf) {
        if (showPagedWorkShelf) {
            0
        } else {
            gridRowCount(libraryItems.size, state.libraryLayoutPreset.columns)
        }
    }
    val trackGridRowCount = remember(trackLibraryRows.size, state.libraryLayoutPreset.columns) {
        gridRowCount(trackLibraryRows.size, state.libraryLayoutPreset.columns)
    }
    val onLibraryItemClick: (LibraryItemUi) -> Unit = { item ->
        when {
            item.track != null -> {
                item.workId?.let(onSelectWork)
                onPlayLibraryTrack(item.track, trackLibraryRows)
            }
            state.libraryDisplayUnit == LibraryDisplayUnit.Creators -> onOpenCreatorDetail(item.id)
            state.libraryDisplayUnit == LibraryDisplayUnit.Works && item.workId != null -> onOpenWorkDetail(item.workId)
            item.workId != null -> onSelectWork(item.workId)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + navigationBottom + 20.dp
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                ScreenHeader(
                    compact = true,
                    trailing = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "設定", tint = AudixaInk)
                        }
                    }
                )
            }
        }
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                SearchBlock(state.query, state.trackRows, onSetQuery)
            }
        }
        item {
            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                LibraryControls(
                    displayUnit = state.libraryDisplayUnit,
                    sortMode = state.librarySortMode,
                    filters = state.activeFilters,
                    onToggleFilter = onToggleFilter,
                    onSetLibraryDisplayUnit = onSetLibraryDisplayUnit,
                    onSetLibrarySortMode = onSetLibrarySortMode
                )
            }
        }
        if (content == null) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
            }
            return@LazyColumn
        }
        if (!showOnlyTrackMatches) {
            item {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${if (state.libraryDisplayUnit == LibraryDisplayUnit.Tracks) trackLibraryRows.size else libraryItems.size} ${state.libraryDisplayUnit.label}",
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
        }
        if ((state.libraryDisplayUnit == LibraryDisplayUnit.Tracks && trackLibraryRows.isEmpty()) ||
            (state.libraryDisplayUnit != LibraryDisplayUnit.Tracks && libraryItems.isEmpty() && trackPreviewRows.isEmpty())
        ) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    val hasActiveSearch = state.query.isNotBlank() || state.activeFilters.isNotEmpty()
                    EmptyState(
                        title = if (hasActiveSearch) "一致なし" else "ワークがありません",
                        body = if (state.workRows.isEmpty()) {
                            "デスクトップで登録したワークを同期するとここに表示されます。"
                        } else {
                            "検索語やフィルターを減らしてください。"
                        }
                    )
                }
            }
        } else if (showPagedWorkShelf) {
            item {
                WorkShelfPager(
                    items = libraryItems,
                    layoutPreset = state.libraryLayoutPreset,
                    densityMetrics = densityMetrics,
                    artworkDeltaDp = artworkDeltaDp,
                    initialPage = workPage,
                    onPageChanged = onWorkPageChanged,
                    onItemClick = onLibraryItemClick
                )
            }
        } else if (state.libraryLayoutPreset.isGrid) {
            val columns = state.libraryLayoutPreset.columns
            if (state.libraryDisplayUnit == LibraryDisplayUnit.Tracks) {
                items(trackGridRowCount, key = { rowIndex ->
                    "track-grid-$rowIndex-${trackLibraryRows[rowIndex * columns].track.id}"
                }) { rowIndex ->
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val start = rowIndex * columns
                        val end = minOf(start + columns, trackLibraryRows.size)
                        for (index in start until end) {
                            val row = trackLibraryRows[index]
                            val item = row.toLibraryItem()
                            LibraryGridTile(
                                item = item,
                                onClick = {
                                    onSelectWork(row.track.workId)
                                    onPlayLibraryTrack(row.track, trackLibraryRows)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(columns - (end - start)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                items(libraryGridRowCount, key = { rowIndex ->
                    "library-grid-$rowIndex-${libraryItems[rowIndex * columns].id}"
                }) { rowIndex ->
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val start = rowIndex * columns
                        val end = minOf(start + columns, libraryItems.size)
                        for (index in start until end) {
                            val item = libraryItems[index]
                            LibraryGridTile(
                                item = item,
                                onClick = { onLibraryItemClick(item) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(columns - (end - start)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } else if (state.libraryDisplayUnit != LibraryDisplayUnit.Tracks) {
            items(libraryItems, key = { "library-${it.id}" }, contentType = { "library" }) { item ->
                LibraryListRow(
                    item = item,
                    artworkSizeDp = densityMetrics.listArtworkSizeDp(
                        state.libraryLayoutPreset.artworkSizeDp + artworkDeltaDp
                    ),
                    density = densityMetrics,
                    onClick = { onLibraryItemClick(item) }
                )
            }
        }
        if (showTrackPreview) {
            item {
                LibraryTrackPreviewHeader(
                    count = trackPreviewRows.size,
                    onShowAll = { onSetLibraryDisplayUnit(LibraryDisplayUnit.Tracks) }
                )
            }
        }
        // The preview and the full list share the same row slots. Preview taps still play just one track.
        if (showTrackPreview || (trackLibraryRows.isNotEmpty() && !state.libraryLayoutPreset.isGrid)) {
            val rows = if (showTrackPreview) trackPreviewRows else trackLibraryRows
            val count = if (showTrackPreview) minOf(4, rows.size) else rows.size
            val artworkSize = if (showTrackPreview) {
                (densityMetrics.previewArtworkSizeDp + artworkDeltaDp).coerceAtLeast(40)
            } else {
                densityMetrics.listArtworkSizeDp(state.libraryLayoutPreset.artworkSizeDp + artworkDeltaDp)
            }
            items(
                count = count,
                key = { index -> "track-${rows[index].track.id}" },
                contentType = { "track" }
            ) { index ->
                val row = rows[index]
                LibraryListRow(
                    item = remember(row) { row.toLibraryItem() },
                    artworkSizeDp = artworkSize,
                    density = densityMetrics,
                    onClick = {
                        onSelectWork(row.track.workId)
                        onPlayLibraryTrack(row.track, if (showTrackPreview) listOf(row) else rows)
                    }
                )
            }
        }
    }
}

private fun gridRowCount(itemCount: Int, columns: Int): Int {
    val safeColumns = columns.coerceAtLeast(1)
    return (itemCount + safeColumns - 1) / safeColumns
}

private data class LibraryDensityMetrics(
    val rowVerticalPadding: Dp,
    val rowGap: Dp,
    val textGap: Dp,
    val listArtworkDeltaDp: Int,
    val previewArtworkSizeDp: Int
) {
    fun listArtworkSizeDp(baseSizeDp: Int): Int =
        (baseSizeDp + listArtworkDeltaDp).coerceAtLeast(44)
}

private fun libraryDensityMetrics(value: String): LibraryDensityMetrics =
    when (value) {
        "Compact" -> LibraryDensityMetrics(
            rowVerticalPadding = 2.dp,
            rowGap = 10.dp,
            textGap = 2.dp,
            listArtworkDeltaDp = -12,
            previewArtworkSizeDp = 46
        )
        "Spacious" -> LibraryDensityMetrics(
            rowVerticalPadding = 8.dp,
            rowGap = 14.dp,
            textGap = 5.dp,
            listArtworkDeltaDp = 10,
            previewArtworkSizeDp = 60
        )
        else -> LibraryDensityMetrics(
            rowVerticalPadding = 4.dp,
            rowGap = 12.dp,
            textGap = 3.dp,
            listArtworkDeltaDp = 0,
            previewArtworkSizeDp = 52
        )
    }

private fun artworkSizeDeltaDp(value: String): Int =
    when (value) {
        "Small" -> -8
        "Large" -> 12
        else -> 0
    }

private fun LibraryLayoutPreset.workShelfRowCount(): Int =
    if (this == LibraryLayoutPreset.ListCompact) 6 else 4

private fun LibraryLayoutPreset.workShelfColumnCount(): Int =
    if (isGrid) columns else 1

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkShelfPager(
    items: List<LibraryItemUi>,
    layoutPreset: LibraryLayoutPreset,
    densityMetrics: LibraryDensityMetrics,
    artworkDeltaDp: Int,
    initialPage: Int,
    onPageChanged: (Int) -> Unit,
    onItemClick: (LibraryItemUi) -> Unit
) {
    val rowCount = layoutPreset.workShelfRowCount()
    val columns = layoutPreset.workShelfColumnCount()
    val pageSize = rowCount * columns
    val pageCount = gridRowCount(items.size, pageSize)
    if (pageCount == 0) return
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, pageCount - 1),
        pageCount = { pageCount }
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .collect { page -> onPageChanged(page) }
    }
    LaunchedEffect(pageCount) {
        if (pagerState.currentPage >= pageCount) pagerState.scrollToPage(pageCount - 1)
    }
    val listArtworkSizeDp = densityMetrics.listArtworkSizeDp(layoutPreset.artworkSizeDp + artworkDeltaDp)
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val pageWidth = (maxWidth - 48.dp).coerceAtLeast(1.dp)
        val flingBehavior = PagerDefaults.flingBehavior(
            state = pagerState,
            pagerSnapDistance = PagerSnapDistance.atMost(1)
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 24.dp),
            pageSpacing = 14.dp,
            flingBehavior = flingBehavior
        ) { pageIndex ->
            val start = pageIndex * pageSize
            val pageItems = remember(items, start, pageSize) {
                items.subList(start, minOf(start + pageSize, items.size))
            }
            WorkShelfPage(
                items = pageItems,
                layoutPreset = layoutPreset,
                rowCount = rowCount,
                columns = columns,
                listArtworkSizeDp = listArtworkSizeDp,
                densityMetrics = densityMetrics,
                onItemClick = onItemClick,
                modifier = Modifier.width(pageWidth)
            )
        }
    }
}

@Composable
private fun WorkShelfPage(
    items: List<LibraryItemUi>,
    layoutPreset: LibraryLayoutPreset,
    rowCount: Int,
    columns: Int,
    listArtworkSizeDp: Int,
    densityMetrics: LibraryDensityMetrics,
    onItemClick: (LibraryItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    if (layoutPreset.isGrid) {
        val gridRows = remember(items, columns) { items.chunked(columns) }
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            gridRows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { item ->
                        LibraryGridTile(
                            item = item,
                            onClick = { onItemClick(item) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            repeat(rowCount - gridRows.size) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(columns) {
                        Spacer(
                            Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                        )
                    }
                }
            }
        }
    } else {
        val rowHeight = listArtworkSizeDp.dp + densityMetrics.rowVerticalPadding * 2
        Column(modifier = modifier) {
            items.forEach { item ->
                LibraryListRow(
                    item = item,
                    artworkSizeDp = listArtworkSizeDp,
                    density = densityMetrics,
                    horizontalPadding = 0.dp,
                    onClick = { onItemClick(item) }
                )
            }
            repeat(rowCount - items.size) {
                Spacer(Modifier.height(rowHeight))
            }
        }
    }
}

@Composable
private fun LibraryTrackPreviewHeader(
    count: Int,
    onShowAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, top = 10.dp, end = 24.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "トラック",
            color = AudixaInk,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Text(
            "$count 件",
            color = AudixaMuted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(end = 12.dp)
        )
        TextButton(
            onClick = onShowAll,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
        ) {
            Text("すべて", color = AudixaTeal, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SearchBlock(
    query: String,
    tracks: List<TrackLibraryRow>,
    onSetQuery: (String) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val blank = query.isBlank()
    LaunchedEffect(focused, blank, tracks) {
        if (focused && blank) {
            // Use the keyboard opening time to warm the index, but yield to an actual search.
            withContext(Dispatchers.Default) {
                for (row in tracks) {
                    ensureActive()
                    row.expandedSearchText
                }
            }
        }
    }
    OutlinedTextField(
        value = query,
        onValueChange = onSetQuery,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .fillMaxWidth()
            .height(54.dp),
        singleLine = true,
        placeholder = {
            Text(
                "ライブラリを検索",
                color = AudixaMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AudixaInk) },
        trailingIcon = {
            if (!blank) {
                IconButton(onClick = { onSetQuery("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "検索をクリア", tint = AudixaMuted, modifier = Modifier.size(18.dp))
                }
            }
        },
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
    displayUnit: LibraryDisplayUnit,
    sortMode: LibrarySortMode,
    filters: Set<LibraryFilter>,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSetLibraryDisplayUnit: (LibraryDisplayUnit) -> Unit,
    onSetLibrarySortMode: (LibrarySortMode) -> Unit
) {
    val filterLabel = when (filters.size) {
        0 -> "フィルター"
        1 -> filters.first().label
        else -> "${filters.size} 件"
    }
    val displayUnitWeight = if (displayUnit == LibraryDisplayUnit.Creators) 1.2f else 0.95f
    val filterWeight = if (filterLabel.length >= 5) 1.1f else 0.95f

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DropdownChipButton(
            label = displayUnit.label,
            popupKey = displayUnit,
            icon = Icons.Filled.ArrowDropDown,
            selected = true,
            modifier = Modifier.weight(displayUnitWeight)
        ) { dismiss ->
            LibraryDisplayUnit.entries.forEach { unit ->
                DropdownAction(unit.label, selected = unit == displayUnit) {
                    onSetLibraryDisplayUnit(unit)
                    dismiss()
                }
            }
        }
        DropdownChipButton(
            label = sortMode.label,
            icon = Icons.Filled.SwapVert,
            selected = true,
            modifier = Modifier.weight(1.25f)
        ) { dismiss ->
            LibrarySortMode.entries.forEach { mode ->
                DropdownAction(mode.label, selected = mode == sortMode) {
                    onSetLibrarySortMode(mode)
                    dismiss()
                }
            }
        }
        DropdownChipButton(
            label = filterLabel,
            icon = Icons.Filled.FilterList,
            selected = filters.isNotEmpty(),
            modifier = Modifier.weight(filterWeight)
        ) { dismiss ->
            LibraryFilter.entries.forEach { filter ->
                DropdownAction(filter.label, selected = filter in filters) {
                    onToggleFilter(filter)
                    dismiss()
                }
            }
        }
    }
}

@Composable
private fun LibraryListRow(
    item: LibraryItemUi,
    artworkSizeDp: Int,
    density: LibraryDensityMetrics,
    horizontalPadding: Dp = 24.dp,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = density.rowVerticalPadding),
        horizontalArrangement = Arrangement.spacedBy(density.rowGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = item.title,
            workId = item.coverWorkId,
            fallbackText = compactCoverFallbackLabel(item.coverFallbackLabel, artworkSizeDp),
            modifier = Modifier.size(artworkSizeDp.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(density.textGap)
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
            if (item.meta.isNotBlank()) {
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
}

private fun compactCoverFallbackLabel(label: String?, artworkSizeDp: Int): String? =
    if (artworkSizeDp <= 72 && label != null && label.length > 1) {
        when (label) {
            "音楽", "音源" -> "音"
            "ドラマ" -> "ド"
            "朗読" -> "朗"
            "オーディオブック" -> "本"
            "効果音" -> "効"
            "その他" -> "他"
            else -> label.take(1)
        }
    } else {
        label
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
        CoverArt(
            title = item.title,
            workId = item.coverWorkId,
            fallbackText = item.coverFallbackLabel,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
        )
        Text(item.title, color = AudixaInk, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.meta.isNotBlank()) {
            Text(item.meta, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
        if (saveRequested && !state.isSavingEdit && state.status == "ワークを保存しました") {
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                WorkEditInset {
                    WorkEditTopBar(
                        title = "ワーク編集",
                        saveText = if (state.isSavingEdit) "保存中" else "保存",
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
                fallbackText = draft.kind.kindLabel(),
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
                Text("変更を破棄しますか?", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Text("未保存の編集内容があります。", color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = {
                TextButton(onClick = onBack) {
                    Text("破棄", color = AudixaTeal)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("編集を続ける", color = AudixaTeal)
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
            Icon(Icons.Filled.ArrowBack, contentDescription = "戻る", tint = AudixaInk)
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
    val canSearch = !isBusy && draft.searchKeyword.ifBlank { draft.title }.isNotBlank()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkEditSectionLabel("メタデータ検索")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkEditSearchField(
                value = draft.searchKeyword,
                onValueChange = onSetSearchKeyword,
                enabled = !isBusy,
                modifier = Modifier.weight(1f)
            )
            WorkEditSearchButton(
                enabled = canSearch,
                onClick = onSearchMetadata
            )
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
                            if (showAllCandidates) "候補を閉じる" else "候補をすべて表示",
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
        modifier = modifier.height(48.dp),
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium,
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null, tint = AudixaMuted, modifier = Modifier.size(20.dp))
        },
        trailingIcon = {
            if (value.isNotBlank()) {
                IconButton(onClick = { onValueChange("") }, enabled = enabled) {
                    Icon(Icons.Filled.Close, contentDescription = "キーワードをクリア", tint = AudixaMuted, modifier = Modifier.size(18.dp))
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
private fun WorkEditSearchButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(if (enabled) AudixaTealSoft else Color.Transparent)
            .border(1.dp, if (enabled) AudixaTeal else AudixaLine, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = "メタデータを検索",
            tint = if (enabled) AudixaTeal else AudixaMuted,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun WorkEditSearchingBlock(message: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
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
        Text("候補が見つかりません", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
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
        Text("最適候補", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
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
            Text("タイトル、種別、クリエイター、タグ、カバー、トラック名を更新しました。", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun WorkEditSummarySection(
    draft: WorkEditDraft,
    onShowCoverSheet: () -> Unit,
    onShowDetailsSheet: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkEditSectionLabel("ワーク")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            WorkEditCoverPreview(
                title = draft.title,
                workId = draft.workId,
                coverImageUri = draft.coverImageUri,
                fallbackText = draft.kind.kindLabel(),
                modifier = Modifier.size(72.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(draft.title.ifBlank { "タイトル未設定" }, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(draft.kind.kindLabel(), color = AudixaInk, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(draft.creators.map { it.name }.filter { it.isNotBlank() }.joinToString(", ").ifBlank { "クリエイター未設定" }, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                WorkEditTagLine(draft.tagsText, draft.kind)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onShowCoverSheet, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                        Text("カバー変更", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
                    }
                    Text("|", color = AudixaLine, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onShowDetailsSheet, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                        Text("詳細編集", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkEditTagLine(tagsText: String, kind: String) {
    val tags = visibleDisplayTags(tagsText, kind).take(4)
    if (tags.isEmpty()) {
        Text("タグ未設定", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        tags.forEach { tag -> Capsule(tag.displayLabel, filled = true) }
    }
}

@Composable
private fun WorkEditTrackListSection(
    tracks: List<TrackEditUi>,
    onEditTrackTitles: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WorkEditSectionLabel("トラック", modifier = Modifier.weight(1f))
            Text(
                "${tracks.size} 件",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 14.dp)
            )
            TextButton(onClick = onEditTrackTitles, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Text("編集", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
            }
        }
        val showDiscNumber = tracks.map { it.discNumber }.distinct().size > 1
        tracks.sortedWith(
            compareBy<TrackEditUi> { it.discNumber }
                .thenBy { it.trackNumber }
                .thenBy { it.id }
        ).forEach { track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    formatTrackNumber(track.discNumber, track.trackNumber, showDiscNumber),
                    color = AudixaInk,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(if (showDiscNumber) 72.dp else 34.dp)
                )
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
        Text("トラック名を編集", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val showDiscNumber = draft.tracks.map { it.discNumber }.distinct().size > 1
            items(
                draft.tracks.sortedWith(
                    compareBy<TrackEditUi> { it.discNumber }
                        .thenBy { it.trackNumber }
                        .thenBy { it.id }
                ),
                key = { it.id }
            ) { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        formatTrackNumber(track.discNumber, track.trackNumber, showDiscNumber),
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.width(if (showDiscNumber) 72.dp else 24.dp)
                    )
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
            Text("完了", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WorkEditCoverSheet(
    title: String,
    workId: String,
    coverImageUri: String?,
    fallbackText: String?,
    enabled: Boolean,
    onChooseLocal: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    WorkEditBottomSheet(onDismiss = onDismiss) {
        Text("カバー変更", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        WorkEditCoverPreview(
            title = title,
            workId = workId,
            coverImageUri = coverImageUri,
            fallbackText = fallbackText,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(136.dp)
        )
        WorkEditSheetAction(icon = Icons.Filled.Folder, text = "ローカル画像を選択", enabled = enabled, onClick = onChooseLocal)
        WorkEditSheetAction(icon = Icons.Filled.Close, text = "キャンセル", enabled = true, onClick = onDismiss)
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
        Text("詳細編集", color = AudixaInk, style = MaterialTheme.typography.titleMedium)
        EditTextField(value = draft.title, onValueChange = onSetTitle, label = "ワーク名", enabled = enabled)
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
        Text("クリエイター", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        draft.creators.forEachIndexed { index, creator ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                EditTextField(
                    value = creator.name,
                    onValueChange = { onSetCreatorName(index, it) },
                    label = "クリエイター",
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                )
                IconButton(onClick = { onRemoveCreator(index) }, enabled = enabled && draft.creators.size > 1) {
                    Icon(Icons.Filled.Close, contentDescription = "クリエイターを削除", tint = if (enabled && draft.creators.size > 1) AudixaMuted else AudixaLine)
                }
            }
        }
        TextButton(onClick = onAddCreator, enabled = enabled, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = if (enabled) AudixaTeal else AudixaMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("クリエイターを追加", color = if (enabled) AudixaTeal else AudixaMuted)
        }
        Text("タグ", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        if (tags.isEmpty()) {
            Text("タグなし", color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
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
                    label = "新しいタグ",
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                )
                TextButton(onClick = commitNewTag, enabled = enabled) {
                    Text("追加", color = if (enabled) AudixaTeal else AudixaMuted)
                }
            }
        } else {
            TextButton(onClick = { addingTag = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = if (enabled) AudixaTeal else AudixaMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("タグを追加", color = if (enabled) AudixaTeal else AudixaMuted)
            }
        }
        TextButton(
            onClick = {
                if (addingTag) commitNewTag()
                onDismiss()
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("完了", color = AudixaTeal, style = MaterialTheme.typography.labelLarge)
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
        val label = tag.displayTagLabel()
        Text(label, color = AudixaTeal, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Icon(Icons.Filled.Close, contentDescription = "$label を削除", tint = AudixaTeal, modifier = Modifier.size(14.dp))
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

private data class DisplayTag(val raw: String, val displayLabel: String)

private fun visibleDisplayTags(value: String, kind: String? = null): List<DisplayTag> {
    val kindLabel = kind?.kindLabel()
    return parseVisibleTags(value)
        .map { tag -> DisplayTag(tag, tag.displayTagLabel()) }
        .filterNot { tag ->
            kind != null && (
                tag.raw.equals(kind, ignoreCase = true) ||
                    tag.displayLabel.equals(kindLabel, ignoreCase = true)
                )
        }
}

private fun String.displayTagLabel(): String =
    when (trim().lowercase()) {
        "anime" -> "アニメ"
        "cd-import" -> "CD取り込み"
        "music" -> "音楽"
        "song" -> "音楽"
        "spoken-word", "spoken_word" -> "朗読"
        "drama", "drama-cd", "drama_cd" -> "ドラマ"
        "band" -> "バンド"
        "j-pop" -> "J-POP"
        "rock" -> "ロック"
        else -> trim()
    }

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
            fallbackText = candidate.kind.kindLabel(),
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
                candidate.tags.take(3).forEach { tag -> Capsule(tag.displayTagLabel(), filled = true) }
            }
        }
        TextButton(onClick = onApply, enabled = enabled) {
            Text("適用", color = if (enabled) AudixaTeal else AudixaMuted, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WorkEditCoverPreview(
    title: String,
    workId: String?,
    coverImageUri: String?,
    fallbackText: String? = null,
    modifier: Modifier = Modifier
) {
    if (coverImageUri == null) {
        CoverArt(title = title, workId = workId, fallbackText = fallbackText, modifier = modifier)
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
    val works = if (state.selectedCreatorId == id) state.visibleSelectedCreatorWorks else emptyList()
    val tracks = if (state.selectedCreatorId == id) state.visibleSelectedCreatorTracks else emptyList()
    val title = creator?.name.displayCreatorName()

    BackHandler(onBack = onBack)
    DisposableEffect(id) {
        onSelectCreator(id)
        onDispose {}
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 24.dp, top = 2.dp, end = 24.dp, bottom = 0.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "戻る", tint = AudixaInk)
                    }
                    Text(
                        "クリエイター",
                        modifier = Modifier.weight(1f),
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.size(42.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(AudixaSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CoverArt(
                        title = title,
                        workId = null,
                        modifier = Modifier.size(62.dp),
                        large = true,
                        cornerRadius = 14.dp,
                        fallbackText = title.creatorCoverInitial()
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            title,
                            color = AudixaInk,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            listOfNotNull(
                                creator?.workCount?.let { "$it ワーク" },
                                creator?.trackCount?.let { "$it トラック" }
                            ).joinToString("  •  ").ifBlank { "読み込み中" },
                            color = AudixaMuted,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        item {
            DetailSectionHeader(title = "トラック", count = tracks.size)
        }
        if (tracks.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (creator == null) "クリエイターを読み込み中" else "トラックがありません",
                        body = if (creator == null) "クリエイター情報を読み込んでいます。" else "このクリエイターに紐づくトラックがありません。"
                    )
                }
            }
        } else {
            items(tracks, key = { it.track.id }) { row ->
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    CreatorTrackListRow(
                        row = row,
                        isCurrentTrack = row.track.id == state.nowPlayingTrackId,
                        onClick = { onPlayTrack(row.track) }
                    )
                }
            }
        }
        item {
            DetailSectionHeader(title = "ワーク", count = works.size)
        }
        if (works.isEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                    EmptyState(
                        title = if (creator == null) "ワークを読み込み中" else "ワークがありません",
                        body = if (creator == null) "ワーク情報を読み込んでいます。" else "このクリエイターに紐づくワークがありません。"
                    )
                }
            }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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
private fun DetailSectionHeader(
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
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            "$count 件",
            color = AudixaMuted,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun WorkDetailTrackHeader(
    count: Int,
    canPlay: Boolean,
    needsDownload: Boolean,
    canDownload: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float?,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val enabled = when {
        isDownloading -> false
        needsDownload -> canDownload
        else -> canPlay
    }
    val action = if (needsDownload) onDownload else onPlay
    val actionIcon = if (needsDownload) Icons.Filled.FileDownload else Icons.Filled.PlayArrow
    val actionDescription = when {
        isDownloading -> "ワークをダウンロード中"
        needsDownload -> "ワークをダウンロード"
        else -> "ワークを再生"
    }
    val progress = (downloadProgress ?: 0f).sanitizedProgress()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .height(64.dp)
    ) {
        Text(
            "トラック",
            color = AudixaInk,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.align(Alignment.BottomStart)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(56.dp)
                .clip(CircleShape)
                .background(if (enabled) AudixaTeal else AudixaLine)
                .clickable(enabled = enabled, onClick = action),
            contentAlignment = Alignment.Center
        ) {
            if (isDownloading && progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(AudixaTeal)
                )
            }
            Icon(
                actionIcon,
                contentDescription = actionDescription,
                tint = if (isDownloading || !enabled) AudixaInk else Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
        Text(
            "$count 件",
            color = AudixaMuted,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.BottomEnd)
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
            .height(60.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrentTrack) Color(0x1416B8B2) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = row.track.title,
            workId = row.track.workId,
            fallbackText = compactCoverFallbackLabel("音源", 52),
            modifier = Modifier.size(52.dp)
        )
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
    Row(
        modifier = Modifier
            .width(340.dp)
            .height(82.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = row.work.title,
            workId = row.work.id,
            fallbackText = row.work.kindLabel(),
            modifier = Modifier.size(74.dp),
            large = false,
            cornerRadius = 12.dp
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                row.work.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${row.work.kindLabel()}  •  ${row.work.trackCount} トラック",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
    onDownloadWork: (String) -> Unit,
    onPlayWork: (String) -> Unit,
    onPauseSave: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onOpenCreatorDetail: (String) -> Unit
) {
    val id = workId ?: return
    val workRow = state.workRows.firstOrNull { it.work.id == id }
        ?: state.selectedCreatorWorks.firstOrNull { it.work.id == id }
    val work = workRow?.work
    val isSelectedWorkLoaded = state.selectedWorkId == id && state.isSelectedWorkLoaded
    val tracks = remember(id, isSelectedWorkLoaded, state.tracks, state.trackRows) {
        if (isSelectedWorkLoaded) {
            state.tracks.map { it.track }
        } else {
            state.trackRows.mapNotNull { it.track.takeIf { track -> track.workId == id } }
        }.sortedByCatalogPosition()
    }
    val showDiscNumber = remember(tracks) { tracks.hasMultipleDiscs() }
    val source = rememberCoverSource(id)
    val hasCoverAsset = if (source == null) work?.coverAssetId != null else source.request != null
    val coverSize = if (hasCoverAsset) 108.dp else 78.dp
    val workCreatorLabel = if (isSelectedWorkLoaded) {
        state.selectedWorkCreators.creatorLabel()
    } else {
        state.creatorLabelsByWorkId[id].orEmpty()
    }
    val headerCreatorLabel = workCreatorLabel.ifBlank { work?.title.orEmpty() }
    val headerCreator = if (isSelectedWorkLoaded) state.selectedWorkCreators.firstOrNull() else null
    val totalDurationMs = tracks.sumOf { it.durationMs }.takeIf { it > 0 } ?: workRow?.totalDurationHint() ?: 0L
    val storeWork = work?.sourceKind?.lowercase() in setOf("dlsite", "dmm")
    val downloadState = state.selectedWorkDownload
    val needsDownload = storeWork && (!isSelectedWorkLoaded || downloadState.status?.isAudioDownloaded != true)
    val isDownloading = downloadState.downloadingWorkId == id
    val canPlay = (work?.trackCount ?: tracks.size) > 0 && !needsDownload && !isDownloading
    val displayTags = work
        ?.tags
        ?.takeIf { it.isNotBlank() }
        ?.let { visibleDisplayTags(it, work.kind).take(2) }
        ?: emptyList()

    BackHandler(onBack = onBack)
    DisposableEffect(id) {
        onSelectWork(id)
        onDispose {}
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            top = 4.dp,
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "戻る", tint = AudixaInk)
                }
                if (headerCreatorLabel.isBlank()) {
                    Spacer(modifier = Modifier.weight(1f))
                } else {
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
                }
                IconButton(onClick = { onEditWork(id) }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Filled.Edit, contentDescription = "編集", tint = AudixaInk)
                }
            }
        }
        if (work != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(AudixaSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CoverArt(
                        title = work.title,
                        workId = id,
                        fallbackText = compactCoverFallbackLabel(work.kindLabel(), 72),
                        modifier = Modifier.size(coverSize),
                        large = true,
                        cornerRadius = 14.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            work.title,
                            color = AudixaInk,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = listOfNotNull(
                            work.originalTitle,
                            work.kindLabel()
                        ).joinToString("  •  ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                color = AudixaMuted,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (totalDurationMs > 0) {
                            Text(
                                formatDuration(totalDurationMs),
                                color = AudixaMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (displayTags.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                displayTags.forEach { tag -> Capsule(tag.displayLabel) }
                            }
                        }
                    }
                }
            }
        }
        if (tracks.isNotEmpty() || (work != null && isSelectedWorkLoaded)) {
            item {
                WorkDetailTrackHeader(
                    count = tracks.size,
                    canPlay = canPlay,
                    needsDownload = needsDownload,
                    canDownload = isSelectedWorkLoaded && downloadState.status != null && !downloadState.isDownloading,
                    isDownloading = isDownloading,
                    downloadProgress = if (isDownloading) downloadState.progress else downloadState.status?.progress,
                    onPlay = { onPlayWork(id) },
                    onDownload = { onDownloadWork(id) }
                )
            }
            if (tracks.isEmpty() && isSelectedWorkLoaded) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                        EmptyState(
                            title = "トラックがありません",
                            body = "このワークには再生できるトラックがありません。"
                        )
                    }
                }
            } else {
                items(tracks, key = { it.id }) { track ->
                    val isCurrentTrack = track.id == state.nowPlayingTrackId
                    WorkDetailTrackRow(
                        track = track,
                        showDiscNumber = showDiscNumber,
                        enabled = canPlay,
                        isCurrentTrack = isCurrentTrack,
                        isPlaying = isCurrentTrack && state.isPlaying,
                        onPause = onPauseSave,
                        onPlay = { onPlayTrack(track) }
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkDetailTrackRow(
    track: TrackEntity,
    showDiscNumber: Boolean,
    enabled: Boolean,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onPause: () -> Unit,
    onPlay: () -> Unit
) {
    val trackAction = if (isPlaying) onPause else onPlay
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrentTrack) Color(0x1416B8B2) else Color.Transparent)
            .clickable(enabled = enabled, onClick = trackAction)
            .padding(horizontal = 24.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${formatTrackNumber(track.discNumber, track.trackNumber, showDiscNumber)}.",
            modifier = Modifier.width(if (showDiscNumber) 76.dp else 30.dp),
            color = if (enabled) AudixaMuted else AudixaMuted.copy(alpha = 0.55f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LoopingTrackTitle(track.title, enabled = enabled)
        }
        Text(
            formatDuration(track.durationMs),
            color = if (enabled) AudixaMuted else AudixaMuted.copy(alpha = 0.55f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(48.dp)
        )
    }
}

@Composable
private fun LoopingTrackTitle(
    title: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var containerWidthPx by remember { mutableStateOf(0) }
    val textWidthPx = remember(title, textStyle, density.fontScale) {
        textMeasurer.measure(
            text = AnnotatedString(title),
            style = textStyle,
            maxLines = 1,
            softWrap = false
        ).size.width.toFloat()
    }
    val layoutPaddingPx = with(density) { 8.dp.toPx() }
    val textLayoutWidth = with(density) { (textWidthPx + layoutPaddingPx).toDp() }
    val overflowPx = (textWidthPx - containerWidthPx).coerceAtLeast(0f)
    val scrollDistancePx = overflowPx
    val scrollSpeedPxPerSecond = with(density) { 52.dp.toPx() }
    val offset = remember(title, containerWidthPx, textWidthPx) { Animatable(0f) }
    val alpha = remember(title, containerWidthPx, textWidthPx) { Animatable(1f) }

    LaunchedEffect(title, scrollDistancePx, scrollSpeedPxPerSecond) {
        offset.snapTo(0f)
        alpha.snapTo(1f)
        if (scrollDistancePx > 1f) {
            delay(900)
            while (true) {
                val scrollDuration = ((scrollDistancePx / scrollSpeedPxPerSecond) * 1000).roundToInt()
                offset.animateTo(
                    targetValue = -scrollDistancePx,
                    animationSpec = tween(durationMillis = scrollDuration, easing = LinearEasing)
                )
                delay(850)
                alpha.animateTo(0f, animationSpec = tween(durationMillis = 220))
                offset.snapTo(0f)
                alpha.animateTo(1f, animationSpec = tween(durationMillis = 260))
                delay(900)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .onGloballyPositioned { containerWidthPx = it.size.width }
    ) {
        Text(
            title,
            modifier = Modifier
                .wrapContentSize(align = Alignment.CenterStart, unbounded = true)
                .requiredWidth(textLayoutWidth)
                .graphicsLayer {
                    translationX = offset.value
                    this.alpha = alpha.value
            },
            color = if (enabled) AudixaInk else AudixaInk.copy(alpha = 0.55f),
            style = textStyle,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            softWrap = false
        )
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
    val canControl = currentTrack != null
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = Color.Transparent,
        shape = RoundedCornerShape(18.dp)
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
                    fallbackText = currentWork?.kindLabel() ?: "音源",
                    modifier = Modifier.size(94.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        currentTrack?.title ?: "再生中なし",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        currentWork?.title ?: "トラックを選択",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Capsule(text = currentWork?.kindLabel() ?: "トラック")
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
                        .background(if (canControl) AudixaTeal else AudixaLine),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (canControl) Color.White else AudixaMuted,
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
private fun SettingsScreen(
    state: AudixaUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onPreviewSyncUi: () -> Unit,
    driveAccountEmail: String?,
    onConnectDrive: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit,
    onSetShowStoreWorks: (Boolean) -> Unit,
    onSetAutoUpdateMetadata: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val storage by produceState<StorageSummary?>(null, context, state.isSyncing) {
        value = withContext(Dispatchers.IO) { readStorageSummary(context) }
    }
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 24.dp,
                    top = contentPadding.calculateTopPadding(),
                    end = 24.dp,
                    bottom = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "戻る", tint = AudixaInk)
            }
            Text(
                "設定",
                color = AudixaInk,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                bottom = contentPadding.calculateBottomPadding() + navigationBottom + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
        item {
            SyncSettingsCard(
                state = state,
                driveAccountEmail = driveAccountEmail,
                onSync = onSync,
                onConnectDrive = onConnectDrive,
                compact = true
            )
        }
        item {
            SettingsCard(compact = true) {
                val summary = storage
                SettingsHeaderRow(icon = Icons.Filled.Folder, title = "ストレージ", detail = summary?.detail ?: "計算中…")
                if (summary == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    ProgressLine(progress = summary.progress, modifier = Modifier.fillMaxWidth())
                }
                SettingsInfoLine("このアプリ", summary?.appManagedValue ?: "—", compact = true)
                SettingsInfoLine("それ以外", summary?.otherUsedValue ?: "—", compact = true)
                SettingsInfoLine("全体", summary?.totalUsedValue ?: "—", compact = true)
            }
        }
        item {
            SettingsCard(compact = true) {
                SettingsHeaderRow(icon = Icons.Filled.PlayArrow, title = "再生")
                SettingsLine("スキップ", "${state.preferences.skipIntervalSeconds} 秒", onClick = { onOpenDialog(ActiveDialog.SkipInterval) })
                SettingsLine("速度", "%.2f×".format(state.preferences.playbackSpeed), onClick = { onOpenDialog(ActiveDialog.PlaybackSpeed) })
                SettingsLine("スリープ", state.sleepTimerMinutes?.let { "$it 分" } ?: "オフ", onClick = { onOpenDialog(ActiveDialog.SleepTimer) })
            }
        }
        item {
            SettingsCard(compact = true) {
                SettingsHeaderRow(icon = Icons.Filled.Palette, title = "表示")
                SettingsLine("密度", listDensityLabel(state.preferences.listDensity), onClick = { onOpenDialog(ActiveDialog.ListDensity) })
                SettingsLine("カバー", artworkSizeLabel(state.preferences.artworkSize), onClick = { onOpenDialog(ActiveDialog.ArtworkSize) })
            }
        }
        item {
            SettingsCard(compact = true) {
                SettingsHeaderRow(icon = Icons.Filled.Tune, title = "ライブラリ")
                SettingsSwitchLine("ストア作品", state.preferences.showStoreWorks, onCheckedChange = onSetShowStoreWorks)
                SettingsSwitchLine("自動更新", state.preferences.autoUpdateMetadata, onCheckedChange = onSetAutoUpdateMetadata)
            }
        }
        item {
            SyncPreviewSettingsCard(
                state = state,
                onPreviewSyncUi = onPreviewSyncUi,
                compact = true
            )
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
    onOpenActions: () -> Unit,
    onQueueSelectedWork: () -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSeekRelative: (Long) -> Unit,
    onSeekToPosition: (Long) -> Unit,
    onSetPlaybackVolume: (Int) -> Unit,
    onPlayNext: () -> Unit,
    onResumePlayback: () -> Unit,
    onPreviousOrRestart: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit,
    onCoverBoundsChanged: (Rect) -> Unit = {},
    hideCover: Boolean = false,
    onStartCoverTransitionToMiniPlayer: () -> Unit = {}
) {
    val track = state.nowPlayingTrack
    val work = track?.let { state.workForTrack(it) }
    val playbackState = state.currentPlaybackState()
    val isFavorite = playbackState?.favorite == true
    val source = rememberCoverSource(track?.workId)
    val hasCoverAsset = if (source == null) work?.coverAssetId != null else source.request != null
    val artworkWidthFraction = if (hasCoverAsset) 0.94f else 0.72f
    var showUpNextSheet by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val dismissDragThresholdPx = with(density) { 120.dp.toPx() }
    var swipeOffsetPx by remember { mutableStateOf(0f) }
    var isDismissingPlayer by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
    ) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val swipeToDismissConnection = remember(
            onBack,
            dismissDragThresholdPx,
            screenHeightPx,
            listState,
            showUpNextSheet,
            isDismissingPlayer
        ) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (showUpNextSheet || isDismissingPlayer || source != NestedScrollSource.UserInput) {
                        return Offset.Zero
                    }

                    if (available.y > 0f && !listState.canScrollBackward) {
                        val previousOffset = swipeOffsetPx
                        swipeOffsetPx = (swipeOffsetPx + available.y).coerceIn(0f, screenHeightPx)
                        return Offset(x = 0f, y = swipeOffsetPx - previousOffset)
                    }

                    if (available.y < 0f && swipeOffsetPx > 0f) {
                        val previousOffset = swipeOffsetPx
                        swipeOffsetPx = (swipeOffsetPx + available.y).coerceAtLeast(0f)
                        return Offset(x = 0f, y = swipeOffsetPx - previousOffset)
                    }

                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (showUpNextSheet || isDismissingPlayer || swipeOffsetPx <= 0f) {
                        return Velocity.Zero
                    }

                    val shouldDismiss = swipeOffsetPx >= dismissDragThresholdPx || available.y > 1800f
                    if (shouldDismiss) {
                        isDismissingPlayer = true
                        onStartCoverTransitionToMiniPlayer()
                        animate(
                            initialValue = swipeOffsetPx,
                            targetValue = screenHeightPx,
                            animationSpec = tween(durationMillis = 180)
                        ) { value, _ ->
                            swipeOffsetPx = value
                        }
                        onBack()
                    } else {
                        animate(
                            initialValue = swipeOffsetPx,
                            targetValue = 0f,
                            animationSpec = spring()
                        ) { value, _ ->
                            swipeOffsetPx = value
                        }
                    }

                    return available
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(swipeToDismissConnection)
                .offset { IntOffset(x = 0, y = swipeOffsetPx.roundToInt()) }
                .graphicsLayer {
                    val dragProgress = (swipeOffsetPx / dismissDragThresholdPx).coerceIn(0f, 1f)
                    scaleX = 1f - (dragProgress * 0.02f)
                    scaleY = 1f - (dragProgress * 0.02f)
                }
                .background(MaterialTheme.colorScheme.background)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 24.dp, top = 10.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "戻る", tint = AudixaInk)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { track?.let(onFavorite) },
                        enabled = track != null
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (isFavorite) "お気に入りを解除" else "お気に入り",
                            tint = AudixaInk
                        )
                    }
                    IconButton(onClick = onOpenActions) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "再生操作", tint = AudixaInk)
                    }
                }
            }
            item {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val coverModifier = Modifier
                        .fillMaxWidth(artworkWidthFraction)
                        .padding(horizontal = if (hasCoverAsset) 20.dp else 8.dp)
                        .aspectRatio(1f)
                        .onGloballyPositioned { onCoverBoundsChanged(it.boundsInRoot()) }
                    if (hideCover) {
                        Box(modifier = coverModifier)
                    } else {
                        CoverArt(
                            title = track?.title ?: "Audixa",
                            workId = track?.workId,
                            fallbackText = work?.kindLabel() ?: "音源",
                            modifier = coverModifier,
                            large = true
                        )
                    }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        track?.title ?: "再生中なし",
                        color = AudixaInk,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        work?.title ?: track?.title ?: "トラックを選択",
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
                    val positionMs = LocalPlaybackPosition.current?.value ?: playbackState?.positionMs ?: 0L
                    PlaybackSeekBar(
                        positionMs = positionMs,
                        durationMs = track?.durationMs ?: 0,
                        enabled = track != null,
                        onSeekTo = onSeekToPosition,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row {
                        Text(formatDuration(positionMs), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.weight(1f))
                        Text(formatDuration(track?.durationMs ?: 0), color = AudixaMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (state.playbackOutput == PlaybackOutput.Sonos) {
                        VolumeControlRow(
                            volumePercent = state.playbackVolumePercent,
                            enabled = track != null,
                            onSetVolume = onSetPlaybackVolume,
                            modifier = Modifier.fillMaxWidth()
                        )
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
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "前のトラック", tint = AudixaInk, modifier = Modifier.size(30.dp))
                    }
                    CircleAction(
                        text = "-${state.preferences.skipIntervalSeconds}",
                        icon = if (state.preferences.skipIntervalSeconds == 30) Icons.Filled.Replay30 else null,
                        contentDescription = "${state.preferences.skipIntervalSeconds}秒戻す",
                        onClick = { onSeekRelative(-state.preferences.skipIntervalSeconds * 1000L) }
                    )
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(CircleShape)
                            .background(if (track != null) AudixaTeal else AudixaLine)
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
                            contentDescription = if (state.isPlaying) "一時停止" else "再生",
                            tint = if (track != null) Color.White else AudixaMuted,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    CircleAction(
                        text = "+${state.preferences.skipIntervalSeconds}",
                        icon = if (state.preferences.skipIntervalSeconds == 30) Icons.Filled.Forward30 else null,
                        contentDescription = "${state.preferences.skipIntervalSeconds}秒進む",
                        onClick = { onSeekRelative(state.preferences.skipIntervalSeconds * 1000L) }
                    )
                    IconButton(onClick = onPlayNext, enabled = track != null) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "次のトラック", tint = AudixaInk, modifier = Modifier.size(30.dp))
                    }
                }
            }
            item {
                UpNextBlock(
                    state = state,
                    onShowAll = { showUpNextSheet = true },
                    onPlay = onPlay,
                    onQueueSelectedWork = onQueueSelectedWork,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SonosOutputBottomSheet(
    state: AudixaUiState,
    onDismiss: () -> Unit,
    onDiscoverSonosDevices: () -> Unit,
    onSelectSonosDevice: (SonosDevice) -> Unit,
    onSetPlaybackOutput: (PlaybackOutput) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val selectedDevice = state.selectedSonosDevice
    val isSonosOutput = state.playbackOutput == PlaybackOutput.Sonos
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
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Speaker, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(30.dp))
                Text(
                    "再生方法",
                    color = AudixaInk,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            SonosOutputSheetRow(
                icon = Icons.Filled.VolumeUp,
                title = "この端末で再生",
                detail = "端末のスピーカーまたは接続中のオーディオ",
                selected = !isSonosOutput,
                onClick = {
                    onSetPlaybackOutput(PlaybackOutput.Device)
                    onDismiss()
                }
            )
            SonosOutputSheetRow(
                icon = Icons.Filled.Speaker,
                title = "Sonosで再生",
                detail = selectedDevice?.displayName ?: "Sonosデバイスを選択",
                selected = isSonosOutput,
                onClick = {
                    onSetPlaybackOutput(PlaybackOutput.Sonos)
                    onDiscoverSonosDevices()
                }
            )

            if (isSonosOutput) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Sonosデバイス",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TonalButton(
                        text = if (state.isSonosDiscovering) "探索中" else "再探索",
                        icon = Icons.Filled.Search,
                        enabled = !state.isSonosDiscovering,
                        tone = ButtonTone.Secondary,
                        compact = true,
                        dense = true,
                        onClick = onDiscoverSonosDevices
                    )
                }

                if (state.sonosDevices.isEmpty()) {
                    Text(
                        if (state.isSonosDiscovering) "Sonosを探索中です。" else "Sonosが見つかりません。",
                        color = AudixaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    state.sonosDevices.forEach { device ->
                        SonosOutputSheetRow(
                            icon = Icons.Filled.Speaker,
                            title = device.displayName,
                            detail = device.host,
                            selected = selectedDevice?.host == device.host,
                            onClick = {
                                onSelectSonosDevice(device)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SonosOutputSheetRow(
    icon: ImageVector,
    title: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, if (selected) AudixaTeal else AudixaLine, RoundedCornerShape(14.dp))
            .background(if (selected) AudixaTealSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = when {
                !enabled -> AudixaMuted
                selected -> AudixaTeal
                else -> AudixaInk
            },
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                color = if (enabled) AudixaInk else AudixaMuted,
                style = MaterialTheme.typography.bodyLarge,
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
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = "選択中", tint = AudixaTeal, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun MiniPlaybackProgress(state: AudixaUiState) {
    val positionMs = LocalPlaybackPosition.current?.value ?: state.currentPlaybackState()?.positionMs ?: 0L
    ProgressLine(
        progress = playbackProgress(positionMs, state.nowPlayingTrack?.durationMs ?: 0L),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun MiniPlayerBar(
    state: AudixaUiState,
    onOpenPlayer: () -> Unit,
    onPauseSave: () -> Unit,
    onResumePlayback: () -> Unit,
    onOpenSonosOutput: () -> Unit,
    onCoverBoundsChanged: (Rect) -> Unit = {},
    hideCover: Boolean = false
) {
    val currentTrack = state.nowPlayingTrack
    val currentWork = currentTrack?.let { state.workForTrack(it) }
    val title = currentTrack?.title ?: "再生中なし"
    val subtitle = currentWork?.title ?: "トラックを選択"
    val density = LocalDensity.current
    val openSwipeThresholdPx = with(density) { 48.dp.toPx() }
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
            .pointerInput(onOpenPlayer, openSwipeThresholdPx) {
                var upwardDragPx = 0f
                var openedFromDrag = false
                detectVerticalDragGestures(
                    onDragStart = {
                        upwardDragPx = 0f
                        openedFromDrag = false
                    },
                    onDragEnd = {
                        upwardDragPx = 0f
                        openedFromDrag = false
                    },
                    onDragCancel = {
                        upwardDragPx = 0f
                        openedFromDrag = false
                    }
                ) { change, dragAmount ->
                    if (openedFromDrag) {
                        change.consume()
                        return@detectVerticalDragGestures
                    }
                    upwardDragPx = (upwardDragPx + dragAmount).coerceAtMost(0f)
                    if (upwardDragPx <= -openSwipeThresholdPx) {
                        openedFromDrag = true
                        change.consume()
                        onOpenPlayer()
                    }
                }
            }
            .clickable(onClick = onOpenPlayer)
    ) {
        MiniPlaybackProgress(state)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, AudixaLine)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val coverModifier = Modifier
                .size(54.dp)
                .onGloballyPositioned { onCoverBoundsChanged(it.boundsInRoot()) }
            if (hideCover) {
                Box(modifier = coverModifier)
            } else {
                CoverArt(
                    title = title,
                    workId = currentTrack?.workId,
                    fallbackText = currentWork?.kindLabel() ?: "音源",
                    modifier = coverModifier
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = AudixaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(
                onClick = onOpenSonosOutput,
                enabled = currentTrack != null
            ) {
                val isSonos = state.playbackOutput == PlaybackOutput.Sonos
                Icon(
                    Icons.Filled.Speaker,
                    contentDescription = if (isSonos) {
                        "Sonos出力: ${state.selectedSonosDevice?.displayName ?: "未選択"}"
                    } else {
                        "Sonos出力"
                    },
                    tint = if (isSonos) AudixaTeal else AudixaInk,
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = onPlayPause, enabled = currentTrack != null) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "停止" else "再生",
                    tint = AudixaInk,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

private data class CoverArtTransition(
    val id: Long,
    val title: String,
    val workId: String?,
    val fallbackText: String,
    val startBounds: Rect,
    val endBounds: Rect,
    val startCornerRadius: Dp,
    val endCornerRadius: Dp
)

@Composable
private fun CoverArtTransitionOverlay(
    transition: CoverArtTransition,
    onFinished: (Long) -> Unit
) {
    val density = LocalDensity.current
    val progress = remember(transition.id) { Animatable(0f) }
    LaunchedEffect(transition.id) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
        )
        onFinished(transition.id)
    }

    val eased = progress.value
    val left = lerpFloat(transition.startBounds.left, transition.endBounds.left, eased)
    val top = lerpFloat(transition.startBounds.top, transition.endBounds.top, eased)
    val width = lerpFloat(transition.startBounds.width, transition.endBounds.width, eased).coerceAtLeast(1f)
    val height = lerpFloat(transition.startBounds.height, transition.endBounds.height, eased).coerceAtLeast(1f)
    val cornerRadius = with(density) {
        lerpFloat(transition.startCornerRadius.toPx(), transition.endCornerRadius.toPx(), eased).toDp()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(30f)
    ) {
        CoverArt(
            title = transition.title,
            workId = transition.workId,
            fallbackText = transition.fallbackText,
            modifier = Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .size(
                    width = with(density) { width.toDp() },
                    height = with(density) { height.toDp() }
                ),
            large = width > 120f,
            cornerRadius = cornerRadius
        )
    }
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + ((stop - start) * fraction)

private data class SyncTransferWork(
    val workId: String?,
    val title: String,
    val trackCount: Int,
    val completedTracks: Int,
    val totalMegabytes: Int,
    val completedMegabytes: Int,
    val progress: Float,
    val kind: SyncTransferKind = SyncTransferKind.Work
)

private enum class SyncTransferKind {
    Work,
    Catalog
}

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SyncStatusBottomSheet(
    state: AudixaUiState,
    onPauseSync: () -> Unit,
    onResumeSync: () -> Unit,
    onRetrySync: () -> Unit,
    onOpenWork: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value -> value != SheetValue.Hidden }
    )
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = AudixaInk,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(color = AudixaLine) }
    ) {
        SyncStatusPanel(
            state = state,
            onPauseSync = onPauseSync,
            onResumeSync = onResumeSync,
            onRetrySync = onRetrySync,
            onOpenWork = onOpenWork
        )
    }
}

@Composable
private fun SyncStatusPanel(
    state: AudixaUiState,
    onPauseSync: () -> Unit,
    onResumeSync: () -> Unit,
    onRetrySync: () -> Unit,
    onOpenWork: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val data = remember(state.workRows, state.syncState, state.isSyncing, state.isSyncPaused, state.syncProgress, state.syncTransferProgress) {
        state.syncPanelData()
    }
    var downloadingExpanded by rememberSaveable { mutableStateOf(true) }
    var uploadingExpanded by rememberSaveable { mutableStateOf(true) }
    var queuedExpanded by rememberSaveable { mutableStateOf(false) }
    var issuesExpanded by rememberSaveable { mutableStateOf(true) }
    val detail = data.syncDetailLabel(state.isSyncPaused)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 188.dp, max = 620.dp)
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (state.isSyncPaused) "同期を一時停止" else "ライブラリ同期中",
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
                text = if (state.isSyncPaused) "再開" else "一時停止",
                icon = if (state.isSyncPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                tone = ButtonTone.Secondary,
                modifier = Modifier.width(112.dp),
                onClick = if (state.isSyncPaused) onResumeSync else onPauseSync
            )
        }
        ProgressLine(progress = data.progress.sanitizedProgress(), modifier = Modifier.fillMaxWidth())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SyncDivider()
            if (data.downloading.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.FileDownload,
                    title = "ダウンロード中",
                    count = data.downloading.size,
                    expanded = downloadingExpanded,
                    onToggle = { downloadingExpanded = !downloadingExpanded },
                    countLabel = syncTransferCountLabel(data.downloading)
                ) {
                    data.downloading.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            if (data.uploading.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.FileUpload,
                    title = "アップロード中",
                    count = data.uploading.size,
                    expanded = uploadingExpanded,
                    onToggle = { uploadingExpanded = !uploadingExpanded },
                    countLabel = syncTransferCountLabel(data.uploading)
                ) {
                    data.uploading.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            if (data.queued.isNotEmpty()) {
                SyncAccordionSection(
                    icon = Icons.Filled.PlaylistPlay,
                    title = "待機中",
                    count = data.queued.size,
                    expanded = queuedExpanded,
                    onToggle = { queuedExpanded = !queuedExpanded },
                    countLabel = syncTransferCountLabel(data.queued)
                ) {
                    data.queued.forEach { item ->
                        SyncTransferRow(item = item, onOpenWork = onOpenWork)
                    }
                }
            }
            data.issue?.let { issue ->
                SyncAccordionSection(
                    icon = Icons.Filled.Warning,
                    title = "問題",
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
                "›",
                color = AudixaMuted,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .width(22.dp)
                    .graphicsLayer(rotationZ = if (expanded) 90f else 0f)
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
        if (item.kind == SyncTransferKind.Catalog) {
            SyncSystemTransferIcon(icon = Icons.Filled.LibraryMusic, contentDescription = "ライブラリカタログ")
        } else {
            CoverArt(title = item.title, workId = item.workId, modifier = Modifier.size(52.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                item.title,
                color = AudixaInk,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val unitLabel = if (item.kind == SyncTransferKind.Catalog) "件" else "トラック"
            Text(
                "${item.completedTracks} / ${item.trackCount} $unitLabel  •  ${item.completedMegabytes} MB / ${item.totalMegabytes} MB",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            ProgressLine(progress = item.progress.sanitizedProgress(), modifier = Modifier.fillMaxWidth())
        }
        item.workId?.let { workId ->
            IconButton(onClick = { onOpenWork(workId) }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "ワーク詳細を開く", tint = AudixaInk)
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
        if (issue.workId == null) {
            SyncSystemTransferIcon(
                icon = Icons.Filled.Warning,
                iconTint = MaterialTheme.colorScheme.error,
                contentDescription = "同期リクエスト"
            )
        } else {
            CoverArt(title = issue.title, workId = issue.workId, modifier = Modifier.size(52.dp))
        }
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
            Text("再試行", color = AudixaInk, style = MaterialTheme.typography.labelLarge)
        }
        issue.workId?.let { workId ->
            IconButton(onClick = { onOpenWork(workId) }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "問題のワーク詳細を開く", tint = AudixaInk)
            }
        }
    }
}

@Composable
private fun SyncSystemTransferIcon(
    icon: ImageVector,
    iconTint: Color = AudixaTeal,
    contentDescription: String?
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AudixaTealSoft),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(26.dp))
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
    syncTransferProgress?.let { transfer ->
        val activeRows = transfer.works.asSequence().filter { it.progress < 1f }
        val downloadingRows = activeRows.filter { it.completedBytes > 0L }.take(3).toList()
            .ifEmpty { activeRows.take(3).toList() }
        val activeIds = downloadingRows.mapTo(hashSetOf()) { it.workId }
        val queuedRows = activeRows.filterNot { it.workId in activeIds }.take(3).toList()
        return SyncPanelData(
            progress = transfer.progress.sanitizedProgress(),
            completedItems = transfer.completedAssets,
            totalItems = transfer.totalAssets.coerceAtLeast(1),
            downloading = downloadingRows.map { it.toSyncTransferWork() },
            uploading = emptyList(),
            queued = queuedRows.map { it.toSyncTransferWork() },
            issue = syncState?.lastError?.let { SyncIssueWork(null, "同期リクエスト", "失敗しました。タップで再試行") }
        )
    }

    val progress = syncProgress ?: if (isSyncing || isSyncPaused) 0f else 1f
    val catalogItem = SyncTransferWork(
        workId = null,
        title = "ライブラリカタログ",
        trackCount = 1,
        completedTracks = if (progress >= 1f) 1 else 0,
        totalMegabytes = 1,
        completedMegabytes = if (progress >= 1f) 1 else 0,
        progress = progress.sanitizedProgress(),
        kind = SyncTransferKind.Catalog
    )

    val issueRow = syncState?.lastError?.let {
        val row = workRows.firstOrNull()
        SyncIssueWork(
            workId = row?.work?.id,
            title = row?.work?.title ?: "同期リクエスト",
            message = "失敗しました。タップで再試行"
        )
    }

    return SyncPanelData(
        progress = progress.sanitizedProgress(),
        completedItems = if (progress >= 1f) 1 else 0,
        totalItems = 1,
        downloading = if (isSyncing || isSyncPaused) listOf(catalogItem) else emptyList(),
        uploading = emptyList(),
        queued = emptyList(),
        issue = issueRow
    )
}

private fun moe.ryoha.audixa.data.CatalogSyncWorkProgress.toSyncTransferWork(): SyncTransferWork {
    val totalMegabytes = totalBytes.toMegabytes().coerceAtLeast(1)
    return SyncTransferWork(
        workId = workId,
        title = title,
        trackCount = totalTracks.coerceAtLeast(1),
        completedTracks = completedTracks.coerceIn(0, totalTracks.coerceAtLeast(1)),
        totalMegabytes = totalMegabytes,
        completedMegabytes = completedBytes.toMegabytes().coerceIn(0, totalMegabytes),
        progress = progress.sanitizedProgress()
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
        progress = progress.sanitizedProgress()
    )
}

private fun Long.toMegabytes(): Int =
    (this / (1024L * 1024L)).toInt()

private fun SyncPanelData.syncDetailLabel(paused: Boolean): String {
    val safeProgress = progress.sanitizedProgress()
    val percent = (safeProgress * 100).roundToInt().coerceIn(0, 100)
    val remainingMinutes = ((1f - safeProgress) * 4f).roundToInt().coerceAtLeast(1)
    val stateLabel = if (paused) "一時停止" else "同期中"
    return "$percent% $stateLabel  •  $completedItems / $totalItems 件  •  残り約 $remainingMinutes 分"
}

private fun syncTransferCountLabel(items: List<SyncTransferWork>): String =
    if (items.all { it.kind == SyncTransferKind.Work }) {
        workCountLabel(items.size)
    } else {
        "${items.size} 件"
    }

private fun workCountLabel(count: Int): String =
    "$count ワーク"

private fun Float.sanitizedProgress(): Float =
    if (isFinite()) coerceIn(0f, 1f) else 0f

@Composable
private fun CoverArt(
    title: String,
    workId: String? = null,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    cornerRadius: Dp? = null,
    showInitials: Boolean = true,
    fallbackText: String? = null
) {
    val source = rememberCoverSource(workId)
    val background = remember(title) { Brush.linearGradient(coverPalette(title)) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius ?: if (large) 16.dp else 8.dp))
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        if (source?.request != null) {
            AsyncImage(
                model = source.request,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            return@Box
        }

        if (showInitials && source != null) {
            val label = fallbackText?.takeIf { it.isNotBlank() } ?: title.initials()
            Text(
                label,
                modifier = Modifier.padding(horizontal = if (large) 18.dp else 6.dp),
                color = Color.White.copy(alpha = 0.92f),
                style = when {
                    large && label.length <= 2 -> MaterialTheme.typography.displayMedium
                    large && label.length <= 4 -> MaterialTheme.typography.titleLarge
                    large -> MaterialTheme.typography.headlineSmall
                    label.length <= 3 -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.labelLarge
                },
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
    compact: Boolean = false,
    dense: Boolean = false,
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
            .clip(RoundedCornerShape(if (compact) 14.dp else 18.dp))
            .background(if (enabled) background else background.copy(alpha = 0.35f))
            .border(1.dp, border, RoundedCornerShape(if (compact) 14.dp else 18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = if (compact) (if (dense) 34.dp else 38.dp) else 0.dp)
            .padding(horizontal = 8.dp, vertical = if (compact) (if (dense) 4.dp else 6.dp) else 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let {
            Icon(it, contentDescription = null, tint = foreground, modifier = Modifier.size(if (dense) 18.dp else 20.dp))
            Spacer(Modifier.width(if (dense) 6.dp else 8.dp))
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
private fun TonalIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tone: ButtonTone = ButtonTone.Secondary,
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
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) background else background.copy(alpha = 0.35f))
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (enabled) foreground else foreground.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp)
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
        modifier = Modifier.width(58.dp),
        contentDescription = "レイアウト"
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
    contentDescription: String? = null,
    popupKey: Any? = null,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit
) {
    var expanded by rememberSaveable(popupKey) { mutableStateOf(false) }
    // Do not start a menu transition for a chip that has never been opened. Changing
    // the library unit drops the old popup immediately without rebuilding the chip.
    var hasOpened by remember(popupKey) { mutableStateOf(expanded) }
    Box(modifier = modifier) {
        FilterChipButton(
            label = label,
            icon = icon,
            selected = selected,
            onClick = {
                hasOpened = true
                expanded = true
            },
            modifier = Modifier.fillMaxWidth(),
            contentDescription = contentDescription
        )
        if (hasOpened) {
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
}

@Composable
private fun DropdownAction(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier
            .height(38.dp)
            .background(if (selected) Color(0x1416B8B2) else Color.Transparent),
        text = {
            Text(
                text,
                color = AudixaInk,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        leadingIcon = {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(16.dp))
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
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Row(
        modifier = modifier
            .semantics {
                contentDescription?.let { this.contentDescription = it }
            }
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
private fun PlaybackSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    val progress = playbackProgress(positionMs, safeDuration)
    var dragProgress by remember(safeDuration) { mutableStateOf<Float?>(null) }
    fun targetForX(x: Float, width: Int): Pair<Float, Long> {
        val ratio = (x / width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
        return ratio to (ratio * safeDuration).roundToLong().coerceIn(0L, safeDuration)
    }
    val seekModifier = if (enabled && safeDuration > 0L) {
        modifier
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val (_, targetMs) = targetForX(offset.x, size.width)
                    onSeekTo(targetMs)
                }
            }
            .pointerInput(safeDuration) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val (ratio, _) = targetForX(offset.x, size.width)
                        dragProgress = ratio
                    },
                    onDragEnd = {
                        dragProgress?.let { ratio ->
                            onSeekTo((ratio * safeDuration).roundToLong().coerceIn(0L, safeDuration))
                        }
                        dragProgress = null
                    },
                    onDragCancel = {
                        dragProgress = null
                    }
                ) { change, _ ->
                    val (ratio, _) = targetForX(change.position.x, size.width)
                    dragProgress = ratio
                }
            }
    } else {
        modifier
    }

    ProgressLine(
        progress = dragProgress ?: progress,
        modifier = seekModifier
    )
}

@Composable
private fun VolumeControlRow(
    volumePercent: Int,
    enabled: Boolean,
    onSetVolume: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val clamped = volumePercent.coerceIn(0, 100)
    Row(
        modifier = modifier.height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            Icons.Filled.VolumeUp,
            contentDescription = "音量",
            tint = if (enabled) AudixaInk else AudixaMuted,
            modifier = Modifier.size(20.dp)
        )
        VolumeSeekBar(
            volumePercent = clamped,
            enabled = enabled,
            onSetVolume = onSetVolume,
            modifier = Modifier.weight(1f)
        )
        Text(
            "$clamped%",
            color = AudixaMuted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp)
        )
    }
}

@Composable
private fun VolumeSeekBar(
    volumePercent: Int,
    enabled: Boolean,
    onSetVolume: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var dragVolumePercent by remember { mutableStateOf<Int?>(null) }
    fun volumeForX(x: Float, width: Int): Int =
        ((x / width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f) * 100f)
            .roundToInt()
            .coerceIn(0, 100)

    fun applyVolumeFromX(x: Float, width: Int) {
        val next = volumeForX(x, width)
        if (next != dragVolumePercent && next != volumePercent) {
            onSetVolume(next)
        }
        dragVolumePercent = next
    }

    val volumeModifier = if (enabled) {
        modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val next = volumeForX(offset.x, size.width)
                    if (next != volumePercent) {
                        onSetVolume(next)
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset -> applyVolumeFromX(offset.x, size.width) },
                    onDragEnd = { dragVolumePercent = null },
                    onDragCancel = { dragVolumePercent = null }
                ) { change, _ ->
                    applyVolumeFromX(change.position.x, size.width)
                }
            }
    } else {
        modifier
    }

    ProgressLine(
        progress = (dragVolumePercent ?: volumePercent).coerceIn(0, 100) / 100f,
        modifier = volumeModifier
    )
}

@Composable
private fun SettingsCard(
    compact: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 10.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        content = content
    )
}

@Composable
private fun SyncSettingsCard(
    state: AudixaUiState,
    driveAccountEmail: String?,
    onSync: () -> Unit,
    onConnectDrive: () -> Unit,
    compact: Boolean = false
) {
    val hasDriveAccount = !driveAccountEmail.isNullOrBlank()
    SettingsCard(compact = compact) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.CloudDone, contentDescription = null, tint = AudixaTeal, modifier = Modifier.size(if (compact) 26.dp else 28.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "同期",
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
            Capsule(text = if (state.isSyncing) "同期中" else "最新", filled = true)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TonalButton(
                text = "同期",
                tone = ButtonTone.Secondary,
                enabled = !state.isSyncing && hasDriveAccount,
                compact = compact,
                dense = compact,
                modifier = Modifier.weight(1f),
                onClick = onSync
            )
            TonalButton(
                text = if (driveAccountEmail.isNullOrBlank()) "接続" else "変更",
                tone = ButtonTone.Secondary,
                compact = compact,
                dense = compact,
                modifier = Modifier.weight(1f),
                onClick = onConnectDrive
            )
        }
        SettingsInfoLine("アカウント", driveAccountEmail?.takeIf { it.isNotBlank() } ?: "未接続", compact = compact)
        if (!hasDriveAccount) {
            Text(
                "Google Driveに接続すると同期できます。",
                color = AudixaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SyncPreviewSettingsCard(
    state: AudixaUiState,
    onPreviewSyncUi: () -> Unit,
    compact: Boolean = false
) {
    SettingsCard(compact = compact) {
        SettingsHeaderRow(
            icon = Icons.Filled.Tune,
            title = "同期UIプレビュー",
            detail = "10秒で完了するモック"
        )
        TonalButton(
            text = "同期UIを試す",
            icon = Icons.Filled.CloudDone,
            tone = ButtonTone.Secondary,
            enabled = !state.isSyncing,
            compact = compact,
            dense = compact,
            modifier = Modifier.fillMaxWidth(),
            onClick = onPreviewSyncUi
        )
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
private fun SettingsInfoLine(
    label: String,
    value: String,
    compact: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 28.dp else 34.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = AudixaInk,
            style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            value,
            color = AudixaMuted,
            style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
            .height(32.dp)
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
            .height(32.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = AudixaInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        CompactSwitch(checked = checked)
    }
}

@Composable
private fun CompactSwitch(checked: Boolean) {
    val thumbOffset by animateDpAsState(if (checked) 20.dp else 0.dp, label = "settings-switch")
    Box(
        modifier = Modifier
            .width(46.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(if (checked) AudixaTeal else AudixaLine.copy(alpha = 0.42f))
            .border(1.dp, if (checked) AudixaTeal else AudixaLine, CircleShape)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else AudixaMuted)
        )
    }
}

@Composable
private fun CircleAction(
    text: String,
    icon: ImageVector? = null,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = AudixaInk, modifier = Modifier.size(30.dp))
        } else {
            Text(
                text,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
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
    onPlay: (TrackEntity) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit
) {
    var draggedTrackId by remember { mutableStateOf<String?>(null) }
    var draggedOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeight = 56.dp
    val rowSpacing = 12.dp
    val rowSlot = rowHeight + rowSpacing
    val rowSlotPx = with(density) { rowSlot.toPx() }
    val tracks = remember(state.trackQueue, state.nowPlayingTrackId) { state.upNextTracks() }
    val upNext = remember(tracks) { tracks.take(4) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "次に再生",
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
        }
        if (upNext.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "キューは空です",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TonalButton(
                    text = "追加",
                    icon = Icons.Filled.PlaylistPlay,
                    tone = ButtonTone.Secondary,
                    compact = true,
                    dense = true,
                    enabled = state.selectedWorkId != null,
                    modifier = Modifier.width(132.dp),
                    onClick = onQueueSelectedWork
                )
            }
        }
        val displayedUpNext = remember { mutableStateListOf<TrackEntity>().also { it.addAll(upNext) } }
        LaunchedEffect(upNext, draggedTrackId) {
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
        if (upNext.isNotEmpty()) {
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .offset {
                                    IntOffset(0, if (isDragging) {
                                        targetY.roundToPx() + draggedOffsetY.roundToInt()
                                    } else animatedY.roundToPx())
                                }
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    alpha = if (isDragging) 0.96f else 1f
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = { onPlay(track) }),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(
                                title = track.title,
                                workId = track.workId,
                                fallbackText = compactCoverFallbackLabel("音源", 56),
                                modifier = Modifier.size(56.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                QueueTrackMetadataRow(state = state, track = track, color = AudixaMuted)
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
                    Text("すべて", color = AudixaTeal)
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
        contentDescription = "並べ替え",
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
    val duration = formatDuration(track.durationMs)
    return listOf(QueueTrackContextLabel(state, track).takeIf { it.isNotBlank() }, duration)
        .filterNotNull()
        .joinToString("  •  ")
}

private fun QueueTrackContextLabel(
    state: AudixaUiState,
    track: TrackEntity
): String = state.creatorLabelForTrack(track)

private fun AudixaUiState.creatorLabelForTrack(track: TrackEntity): String =
    creatorLabelsByWorkId[track.workId]
        ?: workForTrack(track)?.title
        ?: "クリエイター"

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

@Composable
private fun QueueTrackMetadataRow(
    state: AudixaUiState,
    track: TrackEntity,
    color: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            QueueTrackContextLabel(state, track),
            color = color,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            formatDuration(track.durationMs),
            color = color,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpNextBottomSheet(
    state: AudixaUiState,
    onDismiss: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onResumePlayback: () -> Unit,
    onMoveQueueTrack: (String, Int) -> Unit
) {
    val current = state.nowPlayingTrack
    val queue = remember(state.trackQueue, state.nowPlayingTrackId) { state.upNextTracks() }
    var draggedTrackId by remember { mutableStateOf<String?>(null) }
    var draggedOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeight = 78.dp
    val rowSpacing = 2.dp
    val rowSlot = rowHeight + rowSpacing
    val rowSlotPx = with(density) { rowSlot.toPx() }
    val listScrollState = rememberLazyListState()
    val queueBoundaryScrollConnection = remember(listScrollState) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val boundaryY = when {
                    available.y < 0f && !listScrollState.canScrollForward -> available.y
                    available.y > 0f && !listScrollState.canScrollBackward -> available.y
                    else -> 0f
                }
                return Offset(x = 0f, y = boundaryY)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val boundaryY = when {
                    available.y < 0f && !listScrollState.canScrollForward -> available.y
                    available.y > 0f && !listScrollState.canScrollBackward -> available.y
                    else -> 0f
                }
                return Velocity(x = 0f, y = boundaryY)
            }
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val displayedQueue = remember { mutableStateListOf<TrackEntity>().also { it.addAll(queue) } }
    LaunchedEffect(queue, draggedTrackId) {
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
                    fallbackText = "音源",
                    modifier = Modifier.size(66.dp),
                    showInitials = current != null
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        current?.title ?: "再生中なし",
                        color = AudixaInk,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        current?.let { state.creatorLabelForTrack(it) } ?: "トラックを選択",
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
                        contentDescription = if (state.isPlaying) "一時停止" else "再生",
                        tint = AudixaInk,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            if (displayedQueue.isEmpty()) {
                Text(
                    "キューは空です",
                    color = AudixaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    state = listScrollState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 8.dp)
                        .nestedScroll(queueBoundaryScrollConnection),
                    verticalArrangement = Arrangement.spacedBy(rowSpacing)
                ) {
                    items(displayedQueue, key = { it.id }) { track ->
                        val isDragging = draggedTrackId == track.id
                        QueueSheetTrackRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .then(if (isDragging) Modifier.offset {
                                    IntOffset(0, draggedOffsetY.roundToInt())
                                } else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)),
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
                            }
                        )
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
        CoverArt(
            title = track.title,
            workId = track.workId,
            fallbackText = compactCoverFallbackLabel("音源", 58),
            modifier = Modifier.size(58.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                track.title,
                color = AudixaInk,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            QueueTrackMetadataRow(state = state, track = track, color = AudixaMuted)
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
    joinToString(" · ") { it.name.displayCreatorName() }

private fun AudixaUiState.upNextTracks(): List<TrackEntity> {
    if (trackQueue.isEmpty()) return emptyList()
    val currentId = nowPlayingTrackId ?: return trackQueue
    val currentIndex = trackQueue.indexOfFirst { it.id == currentId }
    return if (currentIndex >= 0) trackQueue.subList(currentIndex + 1, trackQueue.size) else trackQueue
}

private fun AudixaUiState.syncLabel(): String =
    syncState?.lastSyncFinishedAt?.let { "最終同期 ${formatClockTime(it)}" }
        ?: status.ifBlank { "未同期" }

private fun listDensityLabel(value: String): String =
    when (value) {
        "Comfortable" -> "標準"
        "Compact" -> "コンパクト"
        "Spacious" -> "広め"
        else -> value
    }

private fun artworkSizeLabel(value: String): String =
    when (value) {
        "Small" -> "小"
        "Medium" -> "中"
        "Large" -> "大"
        else -> value
    }

private fun WorkEntity.kindLabel(): String =
    kind.kindLabel()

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

private data class StorageSummary(
    val detail: String,
    val appManagedValue: String,
    val otherUsedValue: String,
    val totalUsedValue: String,
    val progress: Float
)

private suspend fun readStorageSummary(context: Context): StorageSummary {
    return try {
        val stat = StatFs(context.filesDir.absolutePath)
        val totalBytes = stat.blockSizeLong * stat.blockCountLong
        val availableBytes = stat.blockSizeLong * stat.availableBlocksLong
        val usedBytes = (totalBytes - availableBytes).coerceAtLeast(0)
        val job = currentCoroutineContext()[Job]
        var appManagedBytes = 0L
        // Reuse the attributes collected by the walk, and stop promptly when Settings is closed.
        Files.walkFileTree(context.dataDir.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                job?.ensureActive()
                if (attrs.isRegularFile) appManagedBytes += attrs.size()
                return FileVisitResult.CONTINUE
            }
        })
        val otherUsedBytes = (usedBytes - appManagedBytes).coerceAtLeast(0)
        val progress = if (totalBytes > 0) {
            (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        StorageSummary(
            detail = "このアプリ ${formatStorageBytes(appManagedBytes)}",
            appManagedValue = formatStorageBytes(appManagedBytes),
            otherUsedValue = formatStorageBytes(otherUsedBytes),
            totalUsedValue = "${formatStorageBytes(usedBytes)} / ${formatStorageBytes(totalBytes)}",
            progress = progress
        )
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        android.util.Log.w("AudixaStorage", "Could not measure the app data directory", error)
        StorageSummary(
            detail = "使用量を取得できません",
            appManagedValue = "取得できません",
            otherUsedValue = "取得できません",
            totalUsedValue = "取得できません",
            progress = 0f
        )
    }
}

private fun formatStorageBytes(bytes: Long): String {
    val gib = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gib >= 10.0) return "%.0f GB".format(gib)
    if (gib >= 1.0) return "%.1f GB".format(gib)
    val mib = bytes.toDouble() / (1024.0 * 1024.0)
    return "%.0f MB".format(mib.coerceAtLeast(0.0))
}

private fun formatClockTime(timestamp: Long): String {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val minute = calendar.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
    return "今日 $hour:$minute"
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

private fun String.creatorCoverInitial(): String =
    trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

private val coverPalettes = arrayOf(
    listOf(Color(0xFFF9A8D4), Color(0xFF8B5CF6), Color(0xFF111827)),
    listOf(Color(0xFF67E8F9), Color(0xFF2563EB), Color(0xFF0F172A)),
    listOf(Color(0xFFFDE68A), Color(0xFFFB7185), Color(0xFF7C2D12)),
    listOf(Color(0xFFA7F3D0), Color(0xFF14B8A6), Color(0xFF164E63)),
    listOf(Color(0xFFFCA5A5), Color(0xFFF97316), Color(0xFF7F1D1D))
)

private fun coverPalette(seed: String): List<Color> =
    coverPalettes[kotlin.math.abs(seed.hashCode() % coverPalettes.size)]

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
        trackNumber = 1,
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
        nowPlayingTrack = track,
        queueMode = QueueMode.Work
    )
    AudixaTheme {
        AudixaHomeContent(
            state = state,
            playerState = state,
            onSync = {},
            onPreviewSyncUi = {},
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
            onQueueFilteredWorks = {},
            onQueueSelectedWork = {},
            onMoveQueueTrack = { _, _ -> },
            onPlay = {},
            onPlayLibraryTrack = { _, _ -> },
            onPlaySelected = {},
            onFavorite = {},
            onQueueWork = {},
            onQueueTrack = {},
            onPauseSave = {},
            onSavePosition = {},
            onSeekRelative = {},
            onSeekToPosition = {},
            onPlayNext = {},
            onSleepTimer = {},
            onResumePlayback = {},
            onPreviousOrRestart = {},
            onDownloadWork = {},
            onPlayWork = {},
            onPlayWorkFromTrack = { _, _ -> },
            onPlayCreatorFromTrack = { _, _ -> },
            onSetLibraryDisplayUnit = {},
            onSetLibrarySortMode = {},
            onSetLibraryLayoutPreset = {},
            onSetSkipInterval = {},
            onSetPlaybackSpeed = {},
            onSetPlaybackVolume = {},
            onDiscoverSonosDevices = {},
            onSelectSonosDevice = {},
            onSetPlaybackOutput = {},
            onSetListDensity = {},
            onSetArtworkSize = {},
            onSetShowStoreWorks = {},
            onSetAutoUpdateMetadata = {},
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

private fun previewWork(
    id: String = "preview_work",
    title: String = "深夜の朗読アーカイブ",
    kind: String = "spoken_word",
    trackCount: Int = 8
): WorkEntity =
    WorkEntity(
        id = id,
        title = title,
        originalTitle = null,
        kind = kind,
        sourceKind = "preview",
        releaseYear = 2026,
        tags = "preview, review",
        importedAt = "2026-07-05T00:00:00Z",
        updatedAt = "2026-07-05T00:00:00Z",
        trackCount = trackCount,
        coverAssetId = null
    )

private fun previewTrack(
    work: WorkEntity,
    id: String = "preview_track",
    title: String = "第1章 雨音とプロローグ",
    index: Int = 1
): TrackEntity =
    TrackEntity(
        id = id,
        workId = work.id,
        discNumber = 1,
        trackNumber = index,
        title = title,
        durationMs = 1_842_000,
        audioAssetId = "preview_asset_$index"
    )

private fun previewState(): AudixaUiState {
    val work = previewWork()
    val secondWork = previewWork(
        id = "preview_music",
        title = "水面に反射する午後",
        kind = "music",
        trackCount = 4
    )
    val thirdWork = previewWork(
        id = "preview_asmr",
        title = "Sleep Field Recording",
        kind = "asmr",
        trackCount = 12
    )
    val track = previewTrack(work)
    val secondTrack = previewTrack(work, id = "preview_track_2", title = "第2章 まだ眠らない街", index = 2)
    val playbackState = PlaybackStateEntity(
        trackId = track.id,
        workId = work.id,
        positionMs = 642_000,
        durationMs = track.durationMs,
        playCount = 4,
        lastPlayedAt = 1_783_200_000_000,
        completedAt = null,
        favorite = true,
        skippedCount = 0,
        lastSkippedAt = null
    )
    val rows = listOf(
        WorkSearchRow(work, "深夜 朗読 アーカイブ", 4, 1_783_200_000_000, true, true),
        WorkSearchRow(secondWork, "水面 午後 music", 1, 1_783_120_000_000, false, false),
        WorkSearchRow(thirdWork, "sleep field recording asmr", 0, null, false, false)
    )
    return AudixaUiState(
        workRows = rows,
        tracks = listOf(
            TrackPlaybackUi(track, playbackState),
            TrackPlaybackUi(secondTrack, null)
        ),
        selectedWorkId = work.id,
        isSelectedWorkLoaded = true,
        selectedWorkCreators = listOf(CreatorEntity("preview_creator", "Audixa Preview")),
        creatorLabelsByWorkId = mapOf(work.id to "Audixa Preview"),
        nowPlayingTrack = track,
        nowPlayingPlaybackState = playbackState,
        isPlaying = true,
        isSyncing = true,
        syncProgress = 0.48f,
        status = "同期中",
        trackQueue = listOf(track, secondTrack),
        preferences = AudixaUserPreferences(skipIntervalSeconds = 30)
    )
}

@Composable
private fun PreviewReviewSection(
    title: String,
    guidance: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
        Text(guidance, color = AudixaMuted, style = MaterialTheme.typography.bodySmall)
        content()
    }
}

@Preview(name = "Card Review - Information Surfaces", showBackground = true, widthDp = 390, heightDp = 1180)
@Composable
private fun AudixaRoundedBorderInformationPreview() {
    val state = previewState()
    AudixaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreviewReviewSection(
                title = "SettingsCard",
                guidance = "候補: 設定/概要カード。枠線を消す優先度が高い。"
            ) {
                SettingsCard {
                    SettingsHeaderRow(Icons.Filled.CloudDone, "同期", "最終同期 今日 10:42") {
                        Capsule(text = "最新", filled = true)
                    }
                    TonalButton(text = "同期", icon = Icons.Filled.CloudDone, tone = ButtonTone.Secondary, onClick = {})
                }
            }

            PreviewReviewSection(
                title = "DashboardStat",
                guidance = "候補: 小さい統計カード。数字だけのメトリクス化を検討。"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DashboardStat("ワーク", "128", Modifier.weight(1f))
                    DashboardStat("トラック", "1,284", Modifier.weight(1f))
                }
            }

            PreviewReviewSection(
                title = "NowPlayingCard",
                guidance = "候補: 再生中カード。枠なしセクション化を検討。"
            ) {
                NowPlayingCard(state = state, onClick = {})
            }

            PreviewReviewSection(
                title = "Detail Header Surfaces",
                guidance = "候補: クリエイター/ワーク詳細の概要行。ヘッダー統合を検討。"
            ) {
                PreviewInlineHeaderSurface("クリエイター", "Audixa Preview", "12 ワーク  •  148 トラック")
                PreviewInlineHeaderSurface("ワーク", "深夜の朗読アーカイブ", "朗読  •  8 トラック")
            }

            PreviewReviewSection(
                title = "EmptyState",
                guidance = "候補: 空状態カード。枠なしの空状態へ。"
            ) {
                EmptyState(
                    title = "ワークがありません",
                    body = "デスクトップで登録したワークを同期すると表示されます。"
                )
            }
        }
    }
}

@Composable
private fun PreviewInlineHeaderSurface(
    label: String,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AudixaSurface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(title = title, workId = null, modifier = Modifier.size(62.dp), large = true, fallbackText = label.take(1))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = AudixaInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, maxLines = 2)
            Text(detail, color = AudixaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}

@Preview(name = "Card Review - Controls", showBackground = true, widthDp = 390, heightDp = 1180)
@Composable
private fun AudixaRoundedBorderControlsPreview() {
    AudixaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreviewReviewSection(
                title = "OutlinedTextField",
                guidance = "検索欄/編集欄。操作性維持のためカード排除とは別判断。"
            ) {
                SearchBlock(query = "朗読", tracks = emptyList(), onSetQuery = {})
                WorkEditSearchField(value = "深夜の朗読アーカイブ", onValueChange = {}, enabled = true)
                EditTextField(value = "深夜の朗読アーカイブ", onValueChange = {}, label = "ワーク名")
            }

            PreviewReviewSection(
                title = "Buttons",
                guidance = "Secondary/Ghost の枠線を減らす候補。Primary は操作の主役として維持候補。"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TonalButton(text = "保存", icon = Icons.Filled.Check, modifier = Modifier.weight(1f), onClick = {})
                    TonalButton(text = "同期", icon = Icons.Filled.CloudDone, tone = ButtonTone.Secondary, modifier = Modifier.weight(1f), onClick = {})
                    TonalIconButton(icon = Icons.Filled.Search, contentDescription = "検索", tone = ButtonTone.Secondary, modifier = Modifier.width(58.dp), onClick = {})
                    WorkEditSearchButton(enabled = true, onClick = {})
                }
            }

            PreviewReviewSection(
                title = "Chips and Capsules",
                guidance = "未選択/通常状態の枠線を消す候補。選択状態は背景で表現可能。"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChipButton("フィルター", Icons.Filled.FilterList, selected = false, onClick = {}, modifier = Modifier.weight(1f))
                    FilterChipButton("最近追加", Icons.Filled.Check, selected = true, onClick = {}, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Capsule("進行中")
                    Capsule("同期中", filled = true)
                    Capsule("お気に入り")
                }
                DropdownChipButton(
                    label = "ワーク",
                    icon = Icons.Filled.ArrowDropDown,
                    selected = true,
                    modifier = Modifier.fillMaxWidth()
                ) {}
            }

            PreviewReviewSection(
                title = "PlayerToolButton",
                guidance = "プレイヤー内のボタン風カード。アイコン/テキストボタン化候補。"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerToolButton("保存", null, Icons.Filled.Bookmark, Modifier.weight(1f), onClick = {})
                    PlayerToolButton("30秒", "戻す", Icons.Filled.Replay30, Modifier.weight(1f), onClick = {})
                    PlayerToolButton("キュー", null, Icons.Filled.PlaylistPlay, Modifier.weight(1f), onClick = {})
                }
            }
        }
    }
}

@Preview(name = "Card Review - Sync Panel", showBackground = true, widthDp = 390, heightDp = 520)
@Composable
private fun AudixaRoundedBorderSyncPanelPreview() {
    AudixaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.BottomCenter
        ) {
            SyncStatusPanel(
                state = previewState(),
                onPauseSync = {},
                onResumeSync = {},
                onRetrySync = {},
                onOpenWork = {}
            )
        }
    }
}

@Preview(name = "Card Review - Dialog", showBackground = true, widthDp = 390, heightDp = 420)
@Composable
private fun AudixaRoundedBorderDialogPreview() {
    AudixaTheme {
        ActionDialog(title = "検索オプション", onClose = {}) {
            DialogAction(text = "表示中をキューに追加", icon = Icons.Filled.PlaylistPlay, onClick = {})
            DialogAction(text = "同期を開始", icon = Icons.Filled.CloudDone, onClick = {})
        }
    }
}

@Preview(name = "Card Review - Asset Preview", showBackground = true, widthDp = 390, heightDp = 260)
@Composable
private fun AudixaRoundedBorderAssetPreview() {
    AudixaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("WorkEditCoverPreview", color = AudixaInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            WorkEditCoverPreview(
                title = "深夜の朗読アーカイブ",
                workId = null,
                coverImageUri = "preview://missing-cover",
                fallbackText = "朗",
                modifier = Modifier.size(132.dp)
            )
        }
    }
}
