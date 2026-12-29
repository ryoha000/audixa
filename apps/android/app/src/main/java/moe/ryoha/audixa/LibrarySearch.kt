package moe.ryoha.audixa

import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import moe.ryoha.audixa.data.SearchNormalizer
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackLibraryRow

internal class LibraryQuery(query: String, private val job: Job? = null) {
    private val terms = if (query.isBlank()) emptyList() else SearchNormalizer.queryTerms(query)
    val isEmpty: Boolean get() = terms.isEmpty()

    fun matches(text: String): Boolean {
        job?.ensureActive()
        return terms.all { alternatives -> alternatives.any(text::contains) }
    }
}

internal class LibraryContent(
    val items: List<LibraryItemUi> = emptyList(),
    val tracks: List<TrackLibraryRow> = emptyList(),
    val preview: List<TrackLibraryRow> = emptyList()
)

internal fun AudixaUiState.libraryContent(job: Job? = null): LibraryContent {
    val search = LibraryQuery(query, job)
    if (libraryDisplayUnit == LibraryDisplayUnit.Tracks) {
        return LibraryContent(tracks = filteredTrackLibraryRows(search))
    }
    // Keep the preview in catalog order. Its first frame never waits for a track sort.
    return LibraryContent(
        items = filteredItems(search),
        preview = if (showsTrackPreview) matchingTrackRows(search) else emptyList()
    )
}

private val AudixaUiState.showsTrackPreview: Boolean
    get() = activeFilters.isEmpty() ||
        (query.isBlank() && activeFilters == setOf(LibraryFilter.Recent))

/** The preview holds every match, although only its first four rows are drawn. */
internal fun AudixaUiState.prepareTrackPage(shelf: LibraryContent, job: Job? = null): LibraryContent {
    val matches = if (showsTrackPreview) shelf.preview else matchingTrackRows(LibraryQuery(query, job))
    job?.ensureActive()
    return LibraryContent(tracks = orderTrackRows(matches))
}

private fun AudixaUiState.matchingTrackRows(search: LibraryQuery): List<TrackLibraryRow> {
    val visible = visibleTrackRows
    return if (search.isEmpty) visible else visible.filter { search.matches(it.expandedSearchText) }
}

internal fun AudixaUiState.filteredTrackLibraryRows(search: LibraryQuery): List<TrackLibraryRow> =
    orderTrackRows(matchingTrackRows(search))

private fun AudixaUiState.orderTrackRows(matches: List<TrackLibraryRow>): List<TrackLibraryRow> {
    val filtered = activeFilters.fold(matches) { rows, filter ->
        when (filter) {
            LibraryFilter.Recent -> rows.sortedByDescending { it.createdAt }.take(25)
            LibraryFilter.Unplayed -> rows.filter { it.playCount <= 0 }
            LibraryFilter.InProgress -> rows.filter { it.inProgress }
            LibraryFilter.Frequent -> rows.filter { it.playCount > 0 }.sortedByDescending { it.playCount }
            LibraryFilter.Favorite -> rows.filter { it.favorite }
        }
    }
    return when (librarySortMode) {
        LibrarySortMode.Added -> filtered.sortedWith(
            compareByDescending<TrackLibraryRow> { it.createdAt }.thenBy { it.sortTitle }
        )
        LibrarySortMode.RecentlyPlayed -> filtered.sortedWith(
            compareByDescending<TrackLibraryRow> { it.lastPlayedAt ?: 0L }
                .thenByDescending { it.updatedAt }
                .thenBy { it.sortTitle }
        )
    }
}

/** Freeze exactly the order the user tapped, even if the catalog changes during playback setup. */
internal fun List<TrackLibraryRow>.playbackQueueFrom(trackId: String): List<TrackEntity> {
    val start = indexOfFirst { it.track.id == trackId }
    return if (start < 0) emptyList() else subList(start, size).map { it.track }
}
