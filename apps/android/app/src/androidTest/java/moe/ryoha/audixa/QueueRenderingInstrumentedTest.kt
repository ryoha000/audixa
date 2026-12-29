package moe.ryoha.audixa

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.ui.theme.AudixaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueRenderingInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun largeQueueOnlyComposesVisibleRowsAndKeepsReorderAndPlayback() {
        val tracks = List(10_000) { i ->
            TrackEntity("t$i", "queue-test", 1, i + 1, "Track $i", 180_000, "a$i")
        }
        var selected: String? = null
        var moved: Pair<String, Int>? = null
        compose.setContent {
            var queue by remember { mutableStateOf(tracks) }
            AudixaTheme {
                UpNextBottomSheet(
                    state = AudixaUiState(trackQueue = queue, nowPlayingTrack = tracks.first()),
                    onDismiss = {},
                    onPlay = { selected = it.id },
                    onPauseSave = {},
                    onResumePlayback = {},
                    onMoveQueueTrack = { id, direction ->
                        moved = id to direction
                        queue = reorderedQueueForTrackMove(queue, "t0", id, direction)
                    }
                )
            }
        }
        compose.onNodeWithText("Track 1").assertIsDisplayed()
        compose.onNodeWithText("Track 9999").assertDoesNotExist()
        val handles = compose.onAllNodesWithContentDescription("並べ替え", useUnmergedTree = true)
        assertTrue(handles.fetchSemanticsNodes().size in 1..50)
        handles[0].performTouchInput {
            swipe(center, center + Offset(0f, 80.dp.toPx()), durationMillis = 350)
        }
        compose.runOnIdle { assertEquals("t1" to 1, moved) }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(9_998)
        compose.onNodeWithText("Track 9999").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("t9999", selected) }
    }
}
