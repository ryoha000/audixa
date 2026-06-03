package moe.ryoha.audixa

import moe.ryoha.audixa.data.TrackEntity
import org.junit.Test

import org.junit.Assert.*

class ExampleUnitTest {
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

    private fun tracks(vararg ids: String): List<TrackEntity> {
        return ids.mapIndexed { index, id ->
            TrackEntity(
                id = id,
                workId = "work",
                trackIndex = index + 1,
                title = id,
                durationMs = 180_000,
                audioAssetId = "asset-$id",
                spokenLanguage = null,
                contentTags = "music"
            )
        }
    }
}
