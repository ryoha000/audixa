package moe.ryoha.audixa

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import moe.ryoha.audixa.data.BookmarkRow
import moe.ryoha.audixa.data.CatalogSyncWorker
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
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
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AudixaHome(
                        modifier = Modifier.padding(innerPadding),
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
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Audixa", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text(uiState.status, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Button(onClick = viewModel::sync, enabled = !uiState.isSyncing) {
                    Text(if (uiState.isSyncing) "同期中" else "同期")
                }
            }

            OutlinedTextField(
                value = uiState.query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("title / creator / tag / description / track / kana / romaji") }
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LibraryFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = filter in uiState.activeFilters,
                        onClick = { viewModel.toggleFilter(filter) },
                        label = { Text(filter.label) }
                    )
                }
                uiState.smartCollections.forEach { collection ->
                    FilterChip(
                        selected = uiState.selectedSmartCollectionId == collection.id,
                        onClick = {
                            viewModel.selectSmartCollection(
                                if (uiState.selectedSmartCollectionId == collection.id) null else collection.id
                            )
                        },
                        label = { Text(collection.name) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = uiState.queueMode == QueueMode.Work,
                    onClick = { viewModel.setQueueMode(QueueMode.Work) },
                    label = { Text("Work queue") }
                )
                FilterChip(
                    selected = uiState.queueMode == QueueMode.Track,
                    onClick = { viewModel.setQueueMode(QueueMode.Track) },
                    label = { Text("Track queue") }
                )
                Button(onClick = viewModel::queueFilteredWorks) { Text("表示WorkをQueue") }
                Button(onClick = viewModel::queueSelectedWork) { Text("選択WorkをQueue") }
                Button(onClick = viewModel::clearQueue) { Text("Clear") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.pauseCurrent(onCurrentPosition(), onPause) }) { Text("Pause+保存") }
                Button(onClick = { viewModel.saveCurrentPosition(onCurrentPosition()) }) { Text("位置保存") }
                Button(onClick = { viewModel.skipCurrent(onCurrentPosition(), onPause) }) { Text("Skip") }
                FilterChip(
                    selected = uiState.sleepTimerMinutes == 15,
                    onClick = { viewModel.setSleepTimer(15, onPause) },
                    label = { Text("15分") }
                )
                FilterChip(
                    selected = uiState.sleepTimerMinutes == 30,
                    onClick = { viewModel.setSleepTimer(30, onPause) },
                    label = { Text("30分") }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = uiState.bookmarkMemo,
                    onValueChange = viewModel::setBookmarkMemo,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("bookmark / memo") }
                )
                Button(onClick = { viewModel.addBookmarkAtCurrentPosition(onCurrentPosition()) }) {
                    Text("Bookmark")
                }
            }

            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                WorkList(
                    modifier = Modifier.weight(0.38f),
                    works = uiState.filteredWorks,
                    selectedWorkId = uiState.selectedWorkId,
                    onSelect = viewModel::selectWork
                )
                TrackList(
                    modifier = Modifier.weight(0.42f),
                    tracks = uiState.tracks,
                    nowPlayingTrackId = uiState.nowPlayingTrackId,
                    isPreparing = uiState.isPreparingPlayback,
                    onPlay = { track -> viewModel.playTrack(track, onPlayTrack) },
                    onFavorite = viewModel::toggleFavorite,
                    onQueue = viewModel::queueTrack
                )
                BookmarkList(
                    modifier = Modifier.weight(0.2f),
                    bookmarks = uiState.bookmarks
                )
            }
        }
    }
}

@Composable
private fun WorkList(
    modifier: Modifier,
    works: List<WorkEntity>,
    selectedWorkId: String?,
    onSelect: (String) -> Unit
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        items(works, key = { it.id }) { work ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(work.id) }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    work.title,
                    fontWeight = if (work.id == selectedWorkId) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${work.kind} · ${work.trackCount} tracks · ${work.tags}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun TrackList(
    modifier: Modifier,
    tracks: List<TrackPlaybackUi>,
    nowPlayingTrackId: String?,
    isPreparing: Boolean,
    onPlay: (TrackEntity) -> Unit,
    onFavorite: (TrackEntity) -> Unit,
    onQueue: (TrackEntity) -> Unit
) {
    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (isPreparing) "再生準備中" else "Tracks", fontWeight = FontWeight.Medium)
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
            items(tracks, key = { it.track.id }) { row ->
                val track = row.track
                val state = row.state
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(track.trackIndex.toString().padStart(2, '0'), color = MaterialTheme.colorScheme.primary)
                        Text(
                            track.title,
                            modifier = Modifier.weight(1f).clickable { onPlay(track) },
                            fontWeight = if (track.id == nowPlayingTrackId) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(formatDuration(track.durationMs), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("pos ${formatDuration(state?.positionMs ?: 0)}", style = MaterialTheme.typography.bodySmall)
                        Text("${state?.playCount ?: 0} plays", style = MaterialTheme.typography.bodySmall)
                        Text("${state?.skippedCount ?: 0} skips", style = MaterialTheme.typography.bodySmall)
                        Text(if (state?.favorite == true) "Favorite" else "", style = MaterialTheme.typography.bodySmall)
                        Text("Queue", modifier = Modifier.clickable { onQueue(track) }, color = MaterialTheme.colorScheme.primary)
                        Text("Fav", modifier = Modifier.clickable { onFavorite(track) }, color = MaterialTheme.colorScheme.primary)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun BookmarkList(modifier: Modifier, bookmarks: List<BookmarkRow>) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item {
            Text("Memos", fontWeight = FontWeight.Medium)
        }
        items(bookmarks, key = { it.bookmark.id }) { row ->
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Text(row.trackTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatDuration(row.bookmark.positionMs), color = MaterialTheme.colorScheme.primary)
                Text(row.bookmark.memo, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
            HorizontalDivider()
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0) return "0:00"
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Preview(showBackground = true)
@Composable
fun AudixaHomePreview() {
    AudixaTheme {
        AudixaHome()
    }
}
