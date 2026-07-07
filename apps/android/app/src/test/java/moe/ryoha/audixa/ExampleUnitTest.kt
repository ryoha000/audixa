package moe.ryoha.audixa

import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.sonos.SonosTransportState
import moe.ryoha.audixa.sonos.shouldAdvanceSonosQueue
import org.junit.Test

import org.junit.Assert.*

class ExampleUnitTest {
    @Test
    fun playbackQueue_returnsNextTrackAfterCurrent() {
        val queue = PlaybackQueue(tracks("current", "next", "later"), currentTrackId = "current")

        assertEquals("next", queue.next()?.id)
    }

    @Test
    fun playbackQueue_returnsFirstTrackWhenNothingIsCurrent() {
        val queue = PlaybackQueue(tracks("first", "second"), currentTrackId = null)

        assertEquals("first", queue.next()?.id)
    }

    @Test
    fun playbackQueue_returnsPreviousTrackBeforeCurrent() {
        val queue = PlaybackQueue(tracks("previous", "current", "next"), currentTrackId = "current")

        assertEquals("previous", queue.previous()?.id)
    }

    @Test
    fun queueMove_canPlaceTrackAtTopOfUpNext() {
        val queue = tracks("current", "a", "b", "c")

        val reordered = reorderedQueueForTrackMove(
            source = queue,
            nowPlayingTrackId = "current",
            trackId = "c",
            direction = -2
        )

        assertEquals(listOf("current", "c", "a", "b"), reordered.map { it.id })
    }

    @Test
    fun queueMove_canMoveBackDownAfterMovingUp() {
        val queue = tracks("current", "a", "b", "c")
        val movedUp = reorderedQueueForTrackMove(
            source = queue,
            nowPlayingTrackId = "current",
            trackId = "c",
            direction = -2
        )

        val movedDown = reorderedQueueForTrackMove(
            source = movedUp,
            nowPlayingTrackId = "current",
            trackId = "c",
            direction = 1
        )

        assertEquals(listOf("current", "a", "c", "b"), movedDown.map { it.id })
    }

    @Test
    fun queueMove_keepsUpcomingTracksAfterCurrentTrack() {
        val queue = tracks("current", "a", "b")

        val reordered = reorderedQueueForTrackMove(
            source = queue,
            nowPlayingTrackId = "current",
            trackId = "a",
            direction = -1
        )

        assertEquals(listOf("current", "a", "b"), reordered.map { it.id })
    }

    @Test
    fun sonosCompletion_advancesWhenStoppedAtEndReportsResetPosition() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Stopped,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = 0L,
            estimatedPositionMs = 180_000L,
            durationMs = 180_000L
        )

        assertTrue(shouldAdvance)
    }

    @Test
    fun sonosCompletion_doesNotAdvanceWhenStoppedBeforeEnd() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Stopped,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = 0L,
            estimatedPositionMs = 45_000L,
            durationMs = 180_000L
        )

        assertFalse(shouldAdvance)
    }

    @Test
    fun sonosCompletion_prefersReportedActivePositionOverLocalEstimate() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Playing,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = 30_000L,
            estimatedPositionMs = 180_000L,
            durationMs = 180_000L
        )

        assertFalse(shouldAdvance)
    }

    @Test
    fun sonosCompletion_advancesWhenStoppedNearCatalogEnd() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Stopped,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = 175_500L,
            estimatedPositionMs = 175_500L,
            durationMs = 180_000L
        )

        assertTrue(shouldAdvance)
    }

    @Test
    fun sonosCompletion_doesNotAdvanceEarlyWhileStillPlaying() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Playing,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = null,
            estimatedPositionMs = 176_000L,
            durationMs = 180_000L
        )

        assertFalse(shouldAdvance)
    }

    @Test
    fun sonosCompletion_advancesWhenActiveTrackWrapsToZeroAtEnd() {
        val shouldAdvance = shouldAdvanceSonosQueue(
            transportState = SonosTransportState.Playing,
            wasPlayingLocally = true,
            hasObservedActiveTransport = true,
            reportedPositionMs = 0L,
            estimatedPositionMs = 216_151L,
            durationMs = 216_000L
        )

        assertTrue(shouldAdvance)
    }

    private fun tracks(vararg ids: String): List<TrackEntity> {
        return ids.mapIndexed { index, id ->
            TrackEntity(
                id = id,
                workId = "work",
                discNumber = 1,
                trackIndex = index + 1,
                title = id,
                durationMs = 180_000,
                audioAssetId = "asset-$id"
            )
        }
    }
}
