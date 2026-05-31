package moe.ryoha.audixa

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
                    onPause = { player.pause() }
                )
            }
        }
    }
}

private enum class HomeTab(val label: String) {
    Library("Library"),
    Playback("Playback"),
    Memos("Memos")
}

@Composable
fun AudixaHome(
    modifier: Modifier = Modifier,
    viewModel: AudixaViewModel = viewModel(),
    onPlayTrack: (File, TrackEntity, Long) -> Unit = { _, _, _ -> },
    onCurrentPosition: () -> Long = { 0L },
    onPause: () -> Unit = {}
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
        onPlay = { track -> viewModel.playTrack(track, onPlayTrack) },
        onFavorite = viewModel::toggleFavorite,
        onQueueTrack = viewModel::queueTrack,
        onPauseSave = { viewModel.pauseCurrent(onCurrentPosition(), onPause) },
        onSavePosition = { viewModel.saveCurrentPosition(onCurrentPosition()) },
        onSkip = { viewModel.skipCurrent(onCurrentPosition(), onPause) },
        onSleepTimer = { minutes -> viewModel.setSleepTimer(minutes, onPause) },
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
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSkip: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
    onSetBookmarkMemo: (String) -> Unit,
    onAddBookmark: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.Library.name) }
    val tab = HomeTab.valueOf(selectedTab)
    val selectedWork = state.selectedWork()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            MiniPlaybackBar(
                state = state,
                onPauseSave = onPauseSave,
                onSavePosition = onSavePosition,
                onSkip = onSkip,
                onSleepTimer = onSleepTimer
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AppHeader(
                state = state,
                onSync = onSync
            )
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                HomeTab.entries.forEach { item ->
                    Tab(
                        selected = tab == item,
                        onClick = { selectedTab = item.name },
                        text = { Text(item.label) }
                    )
                }
            }
            when (tab) {
                HomeTab.Library -> LibraryTab(
                    state = state,
                    onSetQuery = onSetQuery,
                    onToggleFilter = onToggleFilter,
                    onSelectSmartCollection = onSelectSmartCollection,
                    onSelectWork = { workId ->
                        onSelectWork(workId)
                        selectedTab = HomeTab.Playback.name
                    },
                    onQueueFilteredWorks = onQueueFilteredWorks
                )

                HomeTab.Playback -> PlaybackTab(
                    state = state,
                    selectedWork = selectedWork,
                    onSetQueueMode = onSetQueueMode,
                    onQueueSelectedWork = onQueueSelectedWork,
                    onClearQueue = onClearQueue,
                    onPlay = onPlay,
                    onFavorite = onFavorite,
                    onQueueTrack = onQueueTrack
                )

                HomeTab.Memos -> MemosTab(
                    state = state,
                    selectedWork = selectedWork,
                    onSetBookmarkMemo = onSetBookmarkMemo,
                    onAddBookmark = onAddBookmark
                )
            }
        }
    }
}

@Composable
private fun AppHeader(
    state: AudixaUiState,
    onSync: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Audixa",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    statusLine(state),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(onClick = onSync, enabled = !state.isSyncing) {
                Text(if (state.isSyncing) "同期中" else "同期")
            }
        }
    }
}

@Composable
private fun LibraryTab(
    state: AudixaUiState,
    onSetQuery: (String) -> Unit,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit,
    onSelectWork: (String) -> Unit,
    onQueueFilteredWorks: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            SummaryStrip(state = state)
        }
        item {
            OutlinedTextField(
                value = state.query,
                onValueChange = onSetQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Work / Creator / Tag / Track を検索") }
            )
        }
        item {
            FilterStrip(
                state = state,
                onToggleFilter = onToggleFilter,
                onSelectSmartCollection = onSelectSmartCollection
            )
        }
        item {
            SectionHeader(
                title = "Works",
                detail = "${state.filteredWorks.size} / ${state.workRows.size}",
                action = {
                    TextButton(
                        onClick = onQueueFilteredWorks,
                        enabled = state.filteredWorks.isNotEmpty()
                    ) {
                        Text("Queueへ")
                    }
                }
            )
        }
        if (state.filteredRows.isEmpty()) {
            item {
                EmptyState(
                    title = if (state.query.isBlank() && state.activeFilters.isEmpty()) "Workがありません" else "一致するWorkがありません",
                    body = if (state.workRows.isEmpty()) "同期するとデスクトップで登録した音声ライブラリがここに表示されます。" else "検索語やフィルターを減らしてください。"
                )
            }
        } else {
            items(state.filteredRows, key = { it.work.id }) { row ->
                WorkRow(
                    row = row,
                    selected = row.work.id == state.selectedWorkId,
                    onClick = { onSelectWork(row.work.id) }
                )
            }
        }
    }
}

@Composable
private fun PlaybackTab(
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    onSetQueueMode: (QueueMode) -> Unit,
    onQueueSelectedWork: () -> Unit,
    onClearQueue: () -> Unit,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueueTrack: (TrackEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            SelectedWorkPanel(
                work = selectedWork,
                trackCount = state.tracks.size,
                isPreparing = state.isPreparingPlayback,
                onQueueSelectedWork = onQueueSelectedWork
            )
        }
        item {
            QueuePanel(
                state = state,
                onSetQueueMode = onSetQueueMode,
                onClearQueue = onClearQueue
            )
        }
        item {
            SectionHeader(
                title = "Tracks",
                detail = if (state.tracks.isEmpty()) "0" else "${state.tracks.size}"
            )
        }
        if (state.tracks.isEmpty()) {
            item {
                EmptyState(
                    title = "Trackを選択してください",
                    body = "LibraryでWorkを選ぶと、再生できるTrackがここに並びます。"
                )
            }
        } else {
            items(state.tracks, key = { it.track.id }) { row ->
                TrackRow(
                    row = row,
                    nowPlayingTrackId = state.nowPlayingTrackId,
                    onPlay = onPlay,
                    onFavorite = onFavorite,
                    onQueue = onQueueTrack
                )
            }
        }
    }
}

@Composable
private fun MemosTab(
    state: AudixaUiState,
    selectedWork: WorkEntity?,
    onSetBookmarkMemo: (String) -> Unit,
    onAddBookmark: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "Bookmark",
                    detail = selectedWork?.title ?: "Track未選択"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = state.bookmarkMemo,
                        onValueChange = onSetBookmarkMemo,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("memo") }
                    )
                    Button(
                        onClick = onAddBookmark,
                        enabled = state.nowPlayingTrack != null
                    ) {
                        Text("保存")
                    }
                }
            }
        }
        item {
            SectionHeader(
                title = "Memos",
                detail = "${state.bookmarks.size}"
            )
        }
        if (state.bookmarks.isEmpty()) {
            item {
                EmptyState(
                    title = "保存済みメモはありません",
                    body = "再生中のTrackに位置付きメモを残すと、ここから戻れます。"
                )
            }
        } else {
            items(state.bookmarks, key = { it.bookmark.id }) { row ->
                BookmarkRowItem(row = row)
            }
        }
    }
}

@Composable
private fun SummaryStrip(state: AudixaUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "Works",
            value = state.workRows.size.toString()
        )
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "Tracks",
            value = state.tracks.size.toString()
        )
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "Queue",
            value = (state.workQueue.size + state.trackQueue.size).toString()
        )
    }
}

@Composable
private fun MetricTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FilterStrip(
    state: AudixaUiState,
    onToggleFilter: (LibraryFilter) -> Unit,
    onSelectSmartCollection: (String?) -> Unit
) {
    val customCollections = state.smartCollections.filter { collection ->
        LibraryFilter.entries.none { it.collectionId == collection.filter && it.label == collection.name }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Collections",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LibraryFilter.entries, key = { it.name }) { filter ->
                FilterChip(
                    selected = filter in state.activeFilters,
                    onClick = { onToggleFilter(filter) },
                    label = { Text(filter.label) }
                )
            }
            items(customCollections, key = { it.id }) { collection ->
                FilterChip(
                    selected = state.selectedSmartCollectionId == collection.id,
                    onClick = {
                        onSelectSmartCollection(
                            if (state.selectedSmartCollectionId == collection.id) null else collection.id
                        )
                    },
                    label = { Text(collection.name) }
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    detail: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        detail?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        action?.invoke()
    }
}

@Composable
private fun WorkRow(
    row: WorkSearchRow,
    selected: Boolean,
    onClick: () -> Unit
) {
    val work = row.work
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusDot(row = row)
                Text(
                    work.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                "${work.kind} · ${work.trackCount} Tracks · ${work.releaseCount} Releases",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            if (work.tags.isNotBlank()) {
                Text(
                    work.tags,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatusDot(row: WorkSearchRow) {
    val color = when {
        row.favorite -> MaterialTheme.colorScheme.tertiary
        row.inProgress -> MaterialTheme.colorScheme.primary
        row.playCount <= 0 -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun SelectedWorkPanel(
    work: WorkEntity?,
    trackCount: Int,
    isPreparing: Boolean,
    onQueueSelectedWork: () -> Unit
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Selected Work",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                work?.title ?: "Work未選択",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (work == null) {
                    "LibraryからWorkを選んでTrackを表示します。"
                } else {
                    "${work.kind} · $trackCount Tracks · ${work.tags.ifBlank { "Tagなし" }}"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onQueueSelectedWork,
                    enabled = work != null
                ) {
                    Text("WorkをQueue")
                }
                if (isPreparing) {
                    AssistChip(onClick = {}, label = { Text("再生準備中") })
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(
    state: AudixaUiState,
    onSetQueueMode: (QueueMode) -> Unit,
    onClearQueue: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = "Queue",
            detail = "${state.workQueue.size} Works / ${state.trackQueue.size} Tracks"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.queueMode == QueueMode.Work,
                onClick = { onSetQueueMode(QueueMode.Work) },
                label = { Text("Work") }
            )
            FilterChip(
                selected = state.queueMode == QueueMode.Track,
                onClick = { onSetQueueMode(QueueMode.Track) },
                label = { Text("Track") }
            )
            OutlinedButton(
                onClick = onClearQueue,
                enabled = state.workQueue.isNotEmpty() || state.trackQueue.isNotEmpty()
            ) {
                Text("Clear")
            }
        }
    }
}

@Composable
private fun TrackRow(
    row: TrackPlaybackUi,
    nowPlayingTrackId: String?,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueue: (TrackEntity) -> Unit
) {
    val track = row.track
    val state = row.state
    val isPlaying = track.id == nowPlayingTrackId
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isPlaying) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                track.trackIndex.toString().padStart(2, '0'),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "pos ${formatDuration(state?.positionMs ?: 0)} / ${formatDuration(track.durationMs)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = { onPlay(track) }) {
                Text(if (isPlaying) "再開" else "再生")
            }
        }
        PlaybackProgress(positionMs = state?.positionMs ?: 0, durationMs = track.durationMs)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip(onClick = {}, label = { Text("${state?.playCount ?: 0} plays") })
            if (state?.favorite == true) {
                AssistChip(onClick = {}, label = { Text("Favorite") })
            }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = { onQueue(track) }) { Text("Queue") }
            TextButton(onClick = { onFavorite(track) }) { Text("Fav") }
        }
    }
    HorizontalDivider()
}

@Composable
private fun PlaybackProgress(positionMs: Long, durationMs: Long) {
    val progress = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
    )
}

@Composable
private fun BookmarkRowItem(row: BookmarkRow) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            row.trackTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${formatDuration(row.bookmark.positionMs)} · ${row.workTitle}",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            row.bookmark.memo,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
    HorizontalDivider()
}

@Composable
private fun MiniPlaybackBar(
    state: AudixaUiState,
    onPauseSave: () -> Unit,
    onSavePosition: () -> Unit,
    onSkip: () -> Unit,
    onSleepTimer: (Int?) -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        state.nowPlaying ?: "Track未再生",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (state.sleepTimerMinutes == null) "位置保存・Skip・スリープタイマー" else "${state.sleepTimerMinutes}分後に停止",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                AssistChip(
                    onClick = { onSleepTimer(if (state.sleepTimerMinutes == 15) null else 15) },
                    label = { Text("15分") }
                )
                AssistChip(
                    onClick = { onSleepTimer(if (state.sleepTimerMinutes == 30) null else 30) },
                    label = { Text("30分") }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = onPauseSave,
                    enabled = state.nowPlayingTrack != null
                ) {
                    Text("Pause")
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = onSavePosition,
                    enabled = state.nowPlayingTrack != null
                ) {
                    Text("位置保存")
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = onSkip,
                    enabled = state.nowPlayingTrack != null
                ) {
                    Text("Skip")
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun AudixaUiState.selectedWork(): WorkEntity? =
    workRows.firstOrNull { it.work.id == selectedWorkId }?.work

private fun statusLine(state: AudixaUiState): String {
    val base = state.status.ifBlank { "待機中" }
    val counts = "${state.workRows.size} Works"
    return "$base · $counts"
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0) return "0:00"
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun AudixaHomePreview() {
    val work = WorkEntity(
        id = "work_sleep",
        title = "雨音と朗読の夜",
        originalTitle = null,
        kind = "spoken-word",
        description = "Preview",
        tags = "朗読, 睡眠, 雨音",
        createdAt = "2026-05-31T00:00:00Z",
        updatedAt = "2026-05-31T00:00:00Z",
        releaseCount = 1,
        trackCount = 3,
        coverAssetId = null
    )
    val track = TrackEntity(
        id = "track_1",
        workId = work.id,
        releaseId = "release_1",
        trackIndex = 1,
        title = "プロローグ",
        durationMs = 214_000,
        audioAssetId = "asset_1",
        spokenLanguage = "ja",
        contentTags = "intro"
    )
    val state = AudixaUiState(
        workRows = listOf(
            WorkSearchRow(work, "雨音 朗読 睡眠", 2, 1_780_000_000_000, false, true),
            WorkSearchRow(
                work.copy(id = "work_cd", title = "Drama CD Archive", kind = "drama-cd", tags = "cast, bonus", trackCount = 12),
                "drama cd cast bonus",
                0,
                null,
                false,
                false
            )
        ),
        tracks = listOf(TrackPlaybackUi(track, PlaybackStateEntity(track.id, work.id, 64_000, track.durationMs, 2, null, null, false, 0, null))),
        bookmarks = listOf(
            BookmarkRow(BookmarkEntity(trackId = track.id, workId = work.id, positionMs = 64_000, memo = "この章から再開", createdAt = 1_780_000_000_000), track.title, work.title)
        ),
        smartCollections = listOf(SmartCollectionEntity("recent", "最近追加", "recent", 1)),
        selectedWorkId = work.id,
        status = "同期完了",
        nowPlayingTrackId = track.id,
        nowPlaying = track.title,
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
            onPlay = {},
            onFavorite = {},
            onQueueTrack = {},
            onPauseSave = {},
            onSavePosition = {},
            onSkip = {},
            onSleepTimer = {},
            onSetBookmarkMemo = {},
            onAddBookmark = {}
        )
    }
}
