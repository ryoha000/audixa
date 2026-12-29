package moe.ryoha.audixa

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CopyOnWriteArrayList
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackLibraryRow
import moe.ryoha.audixa.ui.theme.AudixaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibrarySwitchInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    private val a = row("a", "Zulu", 3)
    private val b = row("b", "Alpha", 1)
    private val store = row("store", "Store", 4).copy(workSourceKind = "dmm")
    private var state by mutableStateOf(
        AudixaUiState(isCatalogLoaded = true, trackRows = listOf(b, a, store))
    )
    private val frames = CopyOnWriteArrayList<LibraryContent?>()

    private fun start() {
        compose.setContent {
            val page = rememberLibraryContent(state).value
            SideEffect { frames.add(page) }
        }
        compose.waitUntil(5_000) { frames.lastOrNull()?.preview == listOf(b, a) }
    }

    private fun update(transform: AudixaUiState.() -> AudixaUiState) {
        compose.runOnIdle {
            frames.clear()
            state = state.transform()
        }
    }

    private fun awaitTracks(vararg expected: TrackLibraryRow): LibraryContent {
        compose.waitUntil(5_000) { frames.lastOrNull()?.tracks == expected.toList() }
        return checkNotNull(frames.last())
    }

    @Test
    fun switchesAndClearsReuseTheFirstFrameWithoutAnEmptyIntermediatePage() {
        start()
        val shelf = frames.last()
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks) }
        val all = awaitTracks(a, b)
        update { copy(query = "Zulu") }
        val match = awaitTracks(a)
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Works) }
        compose.waitUntil(5_000) { frames.lastOrNull()?.preview == listOf(a) }
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks) }
        assertSame(match, awaitTracks(a))
        assertSame(match, frames.first())
        update { copy(query = "") }
        assertSame(all, awaitTracks(a, b))
        assertSame(all, frames.first())
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Works) }
        compose.waitUntil(5_000) { frames.isNotEmpty() }
        assertSame(shelf, frames.first())
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks) }
        assertSame(all, awaitTracks(a, b))
        assertSame(all, frames.first())
    }

    @Test
    fun switchesRespectSortingHistoryVisibilityAndChangedCatalogRows() {
        start()
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks) }
        awaitTracks(a, b)
        update { copy(librarySortMode = LibrarySortMode.Added) }
        awaitTracks(b, a)
        update { copy(preferences = preferences.copy(showStoreWorks = true)) }
        awaitTracks(b, store, a)
        update { copy(preferences = preferences.copy(showStoreWorks = false)) }
        awaitTracks(b, a)
        assertTrue(frames.none { it?.tracks?.contains(store) == true })
        val played = b.copy(lastPlayedAt = 9, favorite = true)
        update {
            copy(libraryDisplayUnit = LibraryDisplayUnit.Works, librarySortMode = LibrarySortMode.RecentlyPlayed,
                trackRows = listOf(a, played, store))
        }
        compose.waitUntil(5_000) { frames.lastOrNull()?.preview == listOf(a, played) }
        update { copy(libraryDisplayUnit = LibraryDisplayUnit.Tracks) }
        awaitTracks(played, a)
        update { copy(activeFilters = setOf(LibraryFilter.Favorite)) }
        assertEquals(listOf(played.track), awaitTracks(played).tracks.playbackQueueFrom(played.track.id))
        update { copy(trackRows = listOf(a)) }
        awaitTracks()
    }

    @Test
    fun reusingPreviewRowsKeepsTheCorrectClickTargetInListsAndGrids() {
        var selection: Pair<String, List<String>>? = null
        compose.setContent {
            AudixaTheme {
                LibraryScreen(
                    state = state,
                    content = rememberLibraryContent(state).value,
                    contentPadding = PaddingValues(),
                    listState = rememberLazyListState(),
                    workPage = 0,
                    onWorkPageChanged = {},
                    onSetQuery = {},
                    onToggleFilter = {},
                    onSelectWork = {},
                    onSetLibraryDisplayUnit = { state = state.copy(libraryDisplayUnit = it) },
                    onSetLibrarySortMode = {},
                    onSetLibraryLayoutPreset = {},
                    onPlayLibraryTrack = { track, rows -> selection = track.id to rows.map { it.track.id } },
                    onOpenSettings = {},
                    onOpenWorkDetail = {},
                    onOpenCreatorDetail = {}
                )
            }
        }
        fun awaitLabel(label: String) {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
        }
        awaitLabel("すべて")
        compose.onNodeWithText("Alpha").performClick()
        compose.runOnIdle { assertEquals("b" to listOf("b"), selection) }
        compose.onNodeWithText("すべて").performClick()
        awaitLabel("2 トラック")
        compose.onNodeWithText("Alpha").performClick()
        compose.runOnIdle {
            assertEquals("b" to listOf("a", "b"), selection)
            state = state.copy(libraryLayoutPreset = LibraryLayoutPreset.GridCompact)
        }
        compose.onNodeWithText("Zulu").performClick()
        compose.runOnIdle {
            assertEquals("a" to listOf("a", "b"), selection)
            state = state.copy(libraryDisplayUnit = LibraryDisplayUnit.Works)
        }
        awaitLabel("すべて")
        compose.onNodeWithText("Zulu").performClick()
        compose.runOnIdle { assertEquals("a" to listOf("a"), selection) }
        compose.onNodeWithText("ワーク").performClick()
        compose.onNode(hasText("トラック") and hasAnyAncestor(isPopup())).performClick()
        awaitLabel("2 トラック")
        compose.onNode(isPopup()).assertDoesNotExist()
        compose.onNodeWithText("Alpha").performClick()
        compose.runOnIdle { assertEquals("b" to listOf("a", "b"), selection) }
    }

    private fun row(id: String, title: String, played: Long) = TrackLibraryRow(
        TrackEntity(id, "work", 1, 1, title, 30_000, "asset-$id"),
        "Work", "cd", null, "2026", "2026", 0L, played, false, false
    )
}
