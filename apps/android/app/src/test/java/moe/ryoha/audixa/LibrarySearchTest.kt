package moe.ryoha.audixa

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import moe.ryoha.audixa.data.CreatorLibraryRow
import moe.ryoha.audixa.data.SearchNormalizer
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackLibraryRow
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkSearchRow
import moe.ryoha.audixa.data.reuseUnchangedRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    @Test
    fun normalizedQueryRetainsKanaRomajiAliasesAndAndSemantics() {
        assertEquals("キャット きゃっと kyatto", SearchNormalizer.expand("キャット"))
        assertEquals("ｷｬｯﾄ きゃっと kyatto", SearchNormalizer.expand("ｷｬｯﾄ"))
        assertEquals("audio 音声", SearchNormalizer.tokens("audio").take(2).joinToString(" "))
        val row = track("1", "ガッコウのドラマ", work = "日本語キャット")
        val state = tracks(row)
        for (query in listOf("  きゃっと  ガッコウ ", "ｷｬｯﾄ\tdrama", "KYATTO  gakkou", "劇 日本語", "ＤＲＡＭＡ")) {
            assertEquals(query, listOf(row), state.copy(query = query).libraryContent().tracks)
        }
        assertTrue(state.copy(query = "キャット English").libraryContent().tracks.isEmpty())
        assertEquals(listOf(row), state.copy(query = "   ").libraryContent().tracks)
    }

    @Test
    fun extraSearchTextAndEditedTitlesAreIndexedPerRow() {
        val row = track("1", "初版").copy(searchText = "別名")
        val first = row.expandedSearchText
        assertSame(first, row.expandedSearchText)
        assertTrue(LibraryQuery("別名").matches(first))
        val updated = row.copy(track = row.track.copy(title = "改訂版"))
        assertFalse(LibraryQuery("初版").matches(updated.expandedSearchText))
        assertTrue(LibraryQuery("改訂版").matches(updated.expandedSearchText))
    }

    @Test
    fun historyChangesKeepUnaffectedSearchIndexesAndStillPublishReordersAndDeletes() = runBlocking {
        val a = track("1", "朗読")
        val b = track("2", "ボイス")
        val warmIndex = a.expandedSearchText
        val marked = b.copy(favorite = true)
        val events = flowOf(
            listOf(a, b), listOf(a.copy(), b.copy()), listOf(a.copy(), marked),
            listOf(marked.copy(), a.copy()), listOf(a.copy()), emptyList(), emptyList()
        ).reuseUnchangedRows().toList()
        assertEquals(5, events.size)
        assertSame(a, events[1].first())
        assertSame(warmIndex, events[1].first().expandedSearchText)
        assertFalse(events[0].last().favorite)
        assertTrue(events[1].last().favorite)
        assertEquals(listOf(marked, a), events[2])
        assertEquals(listOf(a), events[3])
        assertTrue(events.last().isEmpty())
    }

    @Test
    fun previewUsesCatalogOrderButTrackQueueFreezesDisplayedOrder() {
        val a = track("a", "Zulu", last = 3)
        val b = track("b", "Beta", last = 6)
        val c = track("c", "Alpha", last = 3)
        val state = tracks(a, b, c)
        val preview = state.copy(libraryDisplayUnit = LibraryDisplayUnit.Works).libraryContent()
        assertEquals(listOf(a, b, c), preview.preview)
        assertTrue(preview.tracks.isEmpty())
        val rows = state.libraryContent().tracks
        assertEquals(listOf(b, c, a), rows)
        assertEquals(listOf(c.track, a.track), rows.playbackQueueFrom("c"))
        assertTrue(rows.playbackQueueFrom("removed").isEmpty())
        assertEquals(listOf(b.track), listOf(b).playbackQueueFrom("b"))
    }

    @Test
    fun preparedTrackPageMatchesDirectNavigationWithAndWithoutAPreview() {
        val rows = List(42) { i ->
            track("$i", if (i % 2 == 0) "朗読 $i" else "ドラマ $i", last = (i % 4).toLong()).copy(
                createdAt = "2026-01-${(i % 28 + 1).toString().padStart(2, '0')}",
                favorite = i % 3 == 0,
                playCount = (i % 5).toLong(),
                workSourceKind = if (i % 7 == 0) "dlsite" else "cd"
            )
        }
        val filters = listOf(emptySet(), setOf(LibraryFilter.Recent), setOf(LibraryFilter.Favorite),
            setOf(LibraryFilter.Frequent, LibraryFilter.Recent))
        for (sort in LibrarySortMode.entries) for (filter in filters) {
            for (query in listOf("", "ドラマ", "該当なし")) for (showStore in listOf(true, false)) {
                val state = AudixaUiState(
                    trackRows = rows, activeFilters = filter, query = query, librarySortMode = sort,
                    preferences = AudixaUserPreferences(showStoreWorks = showStore)
                )
                val direct = state.copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks).libraryContent().tracks
                for (unit in listOf(LibraryDisplayUnit.Works, LibraryDisplayUnit.Creators)) {
                    val source = state.copy(libraryDisplayUnit = unit)
                    val shelf = source.libraryContent()
                    val previewOrder = shelf.preview.toList()
                    assertEquals(direct, source.prepareTrackPage(shelf).tracks)
                    assertEquals(previewOrder, shelf.preview)
                }
            }
        }
    }

    @Test
    fun combinedFiltersAndSortModesAreIdenticalForDisplayAndQueue() {
        val recent = track("1", "Latest", last = 1).copy(createdAt = "2026-02", favorite = true)
        val frequent = track("2", "Frequent", last = 11).copy(playCount = 3, favorite = true)
        val other = track("3", "Other", last = 12).copy(playCount = 5, inProgress = true)
        val state = tracks(recent, frequent, other).copy(activeFilters = setOf(LibraryFilter.Favorite))
        assertEquals(listOf("2", "1"), state.filteredLibraryItems.map { it.id })
        assertEquals(listOf(recent, frequent), state.copy(librarySortMode = LibrarySortMode.Added).libraryContent().tracks)
        assertEquals(listOf(frequent), state.copy(activeFilters = setOf(LibraryFilter.Frequent, LibraryFilter.Favorite)).libraryContent().tracks)
        assertEquals(listOf(recent), state.copy(activeFilters = setOf(LibraryFilter.Unplayed)).libraryContent().tracks)
        assertEquals(listOf(other), state.copy(activeFilters = setOf(LibraryFilter.InProgress)).libraryContent().tracks)
        val workPage = state.copy(libraryDisplayUnit = LibraryDisplayUnit.Works)
        assertTrue(workPage.libraryContent().preview.isEmpty())
        assertEquals(3, workPage.copy(activeFilters = setOf(LibraryFilter.Recent)).libraryContent().preview.size)
    }

    @Test
    fun storeVisibilityAppliesToAllThreeUnitsAndPreviews() {
        val works = listOf(work("1", "cd"), work("2", "DMM"), work("3", "dlsite"))
        val rows = works.map { track(it.work.id, "音源").copy(workSourceKind = it.work.sourceKind) }
        val creators = works.map { row ->
            CreatorLibraryRow(row.work.id, "Unknown creator", row.work.id, "名前", 1, 1,
                "2026", "2026", 0, null, false, false, row.work.sourceKind != "cd")
        }
        val input = AudixaUiState(workRows = works, trackRows = rows, creatorRows = creators)
        for (unit in LibraryDisplayUnit.entries) {
            val state = input.copy(libraryDisplayUnit = unit)
            assertEquals(listOf("1"), state.filteredLibraryItems.map { it.id })
            assertEquals(3, state.copy(preferences = AudixaUserPreferences(showStoreWorks = true)).filteredLibraryItems.size)
        }
        assertEquals(listOf(rows.first()), input.libraryContent().preview)
        assertEquals("1", input.copy(query = "不明 名前", libraryDisplayUnit = LibraryDisplayUnit.Creators).filteredLibraryItems.single().id)
    }

    @Test
    fun supersededSearchStopsBeforeScanningRestOfCatalog() {
        val job = Job().also { it.cancel() }
        assertThrows(CancellationException::class.java) {
            tracks(track("1", "drama")).copy(query = "drama").libraryContent(job)
        }
        val state = AudixaUiState(trackRows = listOf(track("1", "drama")))
        assertThrows(CancellationException::class.java) {
            state.prepareTrackPage(state.libraryContent(), job)
        }
    }

    private fun tracks(vararg rows: TrackLibraryRow) =
        AudixaUiState(trackRows = rows.toList(), libraryDisplayUnit = LibraryDisplayUnit.Tracks)

    private fun track(id: String, title: String, work: String = "Work", last: Long? = null) =
        TrackLibraryRow(
            TrackEntity(id, "work", 1, 1, title, 42_000, "asset-$id"),
            work, "cd", "$title $work", "2026-01", "2026-01", 0, last, false, false
        )

    private fun work(id: String, kind: String) = WorkSearchRow(
        WorkEntity(id, id, null, "other", kind, null, "", "2026", "2026", 1, null),
        id, 0, null, false, false
    )
}
