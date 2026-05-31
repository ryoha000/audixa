package moe.ryoha.audixa

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.SyncStateEntity
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity

data class AudixaUiState(
    val works: List<WorkEntity> = emptyList(),
    val tracks: List<TrackEntity> = emptyList(),
    val selectedWorkId: String? = null,
    val query: String = "",
    val isSyncing: Boolean = false,
    val isPreparingPlayback: Boolean = false,
    val status: String = "未同期",
    val syncState: SyncStateEntity? = null,
    val nowPlaying: String? = null,
    val sleepTimerMinutes: Int? = null
) {
    val filteredWorks: List<WorkEntity> =
        if (query.isBlank()) works else works.filter {
            val haystack = "${it.title} ${it.kind} ${it.tags} ${it.description.orEmpty()}".lowercase()
            query.lowercase().split(" ").filter(String::isNotBlank).all(haystack::contains)
        }
}

class AudixaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = CatalogRepository(application)
    private val _uiState = MutableStateFlow(AudixaUiState())
    val uiState: StateFlow<AudixaUiState> = _uiState
    private var sleepTimerJob: Job? = null

    init {
        refreshLocal()
        sync()
    }

    fun sync() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, status = "同期中") }
            val state = repository.sync()
            refreshLocal()
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    syncState = state,
                    status = state.lastError ?: "同期完了"
                )
            }
        }
    }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun selectWork(workId: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedWorkId = workId,
                    tracks = repository.getTracks(workId)
                )
            }
        }
    }

    fun playTrack(track: TrackEntity, playFile: (File, TrackEntity) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPreparingPlayback = true, status = "再生準備中") }
            try {
                val file = repository.downloadAsset(track.audioAssetId)
                playFile(file, track)
                _uiState.update {
                    it.copy(
                        isPreparingPlayback = false,
                        nowPlaying = track.title,
                        status = "再生中"
                    )
                }
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isPreparingPlayback = false,
                        status = error.message ?: "再生できませんでした"
                    )
                }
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
            _uiState.update { it.copy(status = "スリープタイマーで停止", sleepTimerMinutes = null) }
        }
    }

    private fun refreshLocal() {
        viewModelScope.launch {
            val works = repository.getWorks()
            val selected = _uiState.value.selectedWorkId ?: works.firstOrNull()?.id
            _uiState.update {
                it.copy(
                    works = works,
                    selectedWorkId = selected,
                    tracks = selected?.let { id -> repository.getTracks(id) }.orEmpty()
                )
            }
        }
    }
}
