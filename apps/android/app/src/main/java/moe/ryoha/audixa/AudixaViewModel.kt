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
import moe.ryoha.audixa.data.BookmarkRow
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.PlaybackStateEntity
import moe.ryoha.audixa.data.SearchNormalizer
import moe.ryoha.audixa.data.SmartCollectionEntity
import moe.ryoha.audixa.data.SyncStateEntity
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkSearchRow

enum class LibraryFilter(val label: String, val collectionId: String) {
    Recent("最近追加", "recent"),
    Unplayed("未再生", "unplayed"),
    InProgress("途中まで再生", "in_progress"),
    Frequent("よく聴く", "frequent"),
    Favorite("Favorite", "favorite")
}

enum class QueueMode {
    Work,
    Track
}

data class TrackPlaybackUi(
    val track: TrackEntity,
    val state: PlaybackStateEntity?
)

data class AudixaUiState(
    val workRows: List<WorkSearchRow> = emptyList(),
    val tracks: List<TrackPlaybackUi> = emptyList(),
    val bookmarks: List<BookmarkRow> = emptyList(),
    val smartCollections: List<SmartCollectionEntity> = emptyList(),
    val selectedSmartCollectionId: String? = null,
    val selectedWorkId: String? = null,
    val query: String = "",
    val activeFilters: Set<LibraryFilter> = emptySet(),
    val isSyncing: Boolean = false,
    val isPreparingPlayback: Boolean = false,
    val status: String = "未同期",
    val syncState: SyncStateEntity? = null,
    val nowPlayingTrackId: String? = null,
    val nowPlaying: String? = null,
    val sleepTimerMinutes: Int? = null,
    val bookmarkMemo: String = "",
    val queueMode: QueueMode = QueueMode.Work,
    val workQueue: List<WorkEntity> = emptyList(),
    val trackQueue: List<TrackEntity> = emptyList()
) {
    val filteredRows: List<WorkSearchRow>
        get() {
            val queryFiltered = if (query.isBlank()) {
                workRows
            } else {
                val terms = query.split(Regex("\\s+")).filter(String::isNotBlank)
                workRows.filter { row ->
                    val haystack = row.searchText.orEmpty()
                    terms.all { term -> SearchNormalizer.tokens(term).any(haystack::contains) }
                }
            }

            val selectedFilter = smartCollections
                .firstOrNull { it.id == selectedSmartCollectionId }
                ?.filter
                ?.let { filter -> LibraryFilter.entries.firstOrNull { it.collectionId == filter } }

            return (activeFilters + listOfNotNull(selectedFilter))
                .fold(queryFiltered) { rows, filter -> rows.applyLibraryFilter(filter) }
        }

    val filteredWorks: List<WorkEntity>
        get() = filteredRows.map { it.work }

    val nowPlayingTrack: TrackEntity?
        get() = tracks.firstOrNull { it.track.id == nowPlayingTrackId }?.track
            ?: trackQueue.firstOrNull { it.id == nowPlayingTrackId }
}

private fun List<WorkSearchRow>.applyLibraryFilter(filter: LibraryFilter): List<WorkSearchRow> =
    when (filter) {
        LibraryFilter.Recent -> sortedByDescending { it.work.createdAt }.take(25)
        LibraryFilter.Unplayed -> filter { it.playCount <= 0 }
        LibraryFilter.InProgress -> filter { it.inProgress }
        LibraryFilter.Frequent -> filter { it.playCount > 0 }.sortedByDescending { it.playCount }
        LibraryFilter.Favorite -> filter { it.favorite }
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
        viewModelScope.launch {
            loadWork(workId)
        }
    }

    fun setQueueMode(mode: QueueMode) {
        _uiState.update { it.copy(queueMode = mode) }
    }

    fun queueTrack(track: TrackEntity) {
        _uiState.update { state ->
            state.copy(
                queueMode = QueueMode.Track,
                trackQueue = (state.trackQueue + track).distinctBy { it.id },
                status = "Track queue に追加"
            )
        }
    }

    fun queueSelectedWork() {
        val selected = _uiState.value.filteredWorks.firstOrNull { it.id == _uiState.value.selectedWorkId } ?: return
        _uiState.update { state ->
            state.copy(
                queueMode = QueueMode.Work,
                workQueue = (state.workQueue + selected).distinctBy { it.id },
                status = "Work queue に追加"
            )
        }
    }

    fun queueFilteredWorks() {
        _uiState.update { state ->
            state.copy(
                queueMode = QueueMode.Work,
                workQueue = state.filteredWorks,
                status = "表示中の Work を queue に設定"
            )
        }
    }

    fun clearQueue() {
        _uiState.update { it.copy(workQueue = emptyList(), trackQueue = emptyList(), status = "Queue cleared") }
    }

    fun playTrack(track: TrackEntity, playFile: (File, TrackEntity, Long) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPreparingPlayback = true, status = "再生準備中") }
            try {
                val resumeAt = repository.getPlaybackState(track.id)?.positionMs ?: 0
                val file = repository.downloadAsset(track.audioAssetId)
                repository.markPlaybackStarted(track, resumeAt)
                playFile(file, track, resumeAt)
                _uiState.update {
                    it.copy(
                        isPreparingPlayback = false,
                        nowPlayingTrackId = track.id,
                        nowPlaying = track.title,
                        status = "再生中"
                    )
                }
                refreshPlaybackOnly()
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

    fun saveCurrentPosition(positionMs: Long) {
        val track = _uiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.savePlaybackPosition(track, positionMs)
            refreshPlaybackOnly()
        }
    }

    fun pauseCurrent(positionMs: Long, pause: () -> Unit) {
        val track = _uiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.savePlaybackPosition(track, positionMs, event = "pause")
            pause()
            _uiState.update { it.copy(status = "一時停止") }
            refreshPlaybackOnly()
        }
    }

    fun skipCurrent(positionMs: Long, pause: () -> Unit) {
        val track = _uiState.value.nowPlayingTrack ?: return
        viewModelScope.launch {
            repository.recordSkip(track, positionMs)
            pause()
            _uiState.update { it.copy(status = "スキップを記録") }
            refreshPlaybackOnly()
        }
    }

    fun toggleFavorite(track: TrackEntity) {
        viewModelScope.launch {
            val favorite = repository.toggleFavorite(track)
            _uiState.update { it.copy(status = if (favorite) "Favorite に追加" else "Favorite を解除") }
            refreshPlaybackOnly()
        }
    }

    fun setBookmarkMemo(memo: String) {
        _uiState.update { it.copy(bookmarkMemo = memo) }
    }

    fun addBookmarkAtCurrentPosition(positionMs: Long) {
        val track = _uiState.value.nowPlayingTrack ?: return
        val memo = _uiState.value.bookmarkMemo
        viewModelScope.launch {
            repository.addBookmark(track, positionMs, memo)
            _uiState.update { it.copy(bookmarkMemo = "", status = "Bookmark を保存") }
            refreshPlaybackOnly()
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
            val rows = repository.getWorkSearchRows()
            val smartCollections = repository.getSmartCollections()
            val selected = _uiState.value.selectedWorkId ?: rows.firstOrNull()?.work?.id
            _uiState.update {
                it.copy(
                    workRows = rows,
                    smartCollections = smartCollections,
                    selectedWorkId = selected
                )
            }
            selected?.let { loadWork(it) }
            refreshPlaybackOnly()
        }
    }

    private suspend fun loadWork(workId: String) {
        val tracks = repository.getTracks(workId)
        val states = repository.getPlaybackStates(workId).associateBy { it.trackId }
        val bookmarks = repository.getBookmarks(workId)
        _uiState.update {
            it.copy(
                selectedWorkId = workId,
                tracks = tracks.map { track -> TrackPlaybackUi(track, states[track.id]) },
                bookmarks = bookmarks
            )
        }
    }

    private fun refreshPlaybackOnly() {
        viewModelScope.launch {
            val state = _uiState.value
            val rows = repository.getWorkSearchRows()
            val selected = state.selectedWorkId
            val tracks = selected?.let { repository.getTracks(it) }.orEmpty()
            val states = selected?.let { repository.getPlaybackStates(it) }.orEmpty().associateBy { it.trackId }
            val bookmarks = repository.getBookmarks(selected)
            _uiState.update {
                it.copy(
                    workRows = rows,
                    tracks = tracks.map { track -> TrackPlaybackUi(track, states[track.id]) },
                    bookmarks = bookmarks
                )
            }
        }
    }
}
