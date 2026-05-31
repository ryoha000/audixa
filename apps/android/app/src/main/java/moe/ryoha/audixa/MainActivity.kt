package moe.ryoha.audixa

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
            val player = remember {
                ExoPlayer.Builder(this).build()
            }
            DisposableEffect(player) {
                onDispose { player.release() }
            }
            AudixaTheme {
                val viewModel: AudixaViewModel = viewModel()
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AudixaHome(
                        modifier = Modifier.padding(innerPadding),
                        viewModel = viewModel,
                        onPlayTrack = { file, track ->
                            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                            player.prepare()
                            player.play()
                        },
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
    onPlayTrack: (File, TrackEntity) -> Unit = { _, _ -> },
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Audixa", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text(uiState.status, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                label = { Text("Work / Creator / Tag を検索") }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                FilterChip(
                    selected = uiState.sleepTimerMinutes == null,
                    onClick = { viewModel.setSleepTimer(null, onPause) },
                    label = { Text("Timer off") }
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                WorkList(
                    modifier = Modifier.weight(0.45f),
                    works = uiState.filteredWorks,
                    selectedWorkId = uiState.selectedWorkId,
                    onSelect = viewModel::selectWork
                )
                TrackList(
                    modifier = Modifier.weight(0.55f),
                    tracks = uiState.tracks,
                    nowPlaying = uiState.nowPlaying,
                    isPreparing = uiState.isPreparingPlayback,
                    onPlay = { track -> viewModel.playTrack(track, onPlayTrack) }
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
                    .padding(vertical = 10.dp)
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
                    maxLines = 1,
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
    tracks: List<TrackEntity>,
    nowPlaying: String?,
    isPreparing: Boolean,
    onPlay: (TrackEntity) -> Unit
) {
    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (isPreparing) "再生準備中" else nowPlaying ?: "トラックを選択", fontWeight = FontWeight.Medium)
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
            items(tracks, key = { it.id }) { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(track) }
                        .padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(track.trackIndex.toString().padStart(2, '0'), color = MaterialTheme.colorScheme.primary)
                    Text(track.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatDuration(track.durationMs), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0) return "--:--"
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
