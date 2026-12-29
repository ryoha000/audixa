package moe.ryoha.audixa

import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.toContractTrack
import moe.ryoha.audixa.sonos.SonosAudioCompatibility
import moe.ryoha.audixa.sonos.SonosTransportState
import moe.ryoha.audixa.sonos.shouldAdvanceSonosQueue
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import org.junit.Test

import org.junit.Assert.*

class ExampleUnitTest {
    @Test
    fun sonosCompletion_doesNotFinishOrAdvanceWhenConnectionIsLostAtEnd() {
        for (state in listOf(null, SonosTransportState.Unknown)) {
            assertFalse(shouldAdvanceSonosQueue(
                transportState = state,
                wasPlayingLocally = true,
                hasObservedActiveTransport = true,
                reportedPositionMs = null,
                estimatedPositionMs = 180_000L,
                durationMs = 180_000L
            ))
        }
    }

    @Test
    fun trackOrdering_sortsByDiscThenTrackAndId() {
        val tracks = listOf(
            track("d2t1", discNumber = 2, trackNumber = 1),
            track("d1t2", discNumber = 1, trackNumber = 2),
            track("d1t1", discNumber = 1, trackNumber = 1),
            track("d2t1b", discNumber = 2, trackNumber = 1)
        )

        assertEquals(
            listOf("d1t1", "d1t2", "d2t1", "d2t1b"),
            tracks.sortedByCatalogPosition().map { it.id }
        )
    }

    @Test
    fun trackNumberFormat_includesDiscWhenWorkHasMultipleDiscs() {
        assertEquals("DISC2-01", formatTrackNumber(2, 1, showDiscNumber = true))
        assertEquals("02", formatTrackNumber(1, 2, showDiscNumber = false))
    }

    @Test
    fun trackEntityContractMapping_preservesDiscAndTrackNumber() {
        val contract = track("disc2-track1", discNumber = 2, trackNumber = 1).toContractTrack()

        assertEquals(2, contract.discNumber)
        assertEquals(1, contract.trackNumber)
    }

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

    @Test
    fun sonosCompatibility_convertsHighResolutionWavToSupportedPcm() {
        val directory = Files.createTempDirectory("audixa-sonos-test").toFile()
        try {
            val source = File(directory, "source.wav")
            writePcmWav(source, channels = 2, sampleRate = 96_000, bitsPerSample = 24, frameCount = 8)

            val converted = SonosAudioCompatibility.prepare(source, File(directory, "cache"))

            assertNotEquals(source.absolutePath, converted.absolutePath)
            RandomAccessFile(converted, "r").use { input ->
                assertEquals("RIFF", input.readAscii(4))
                input.seek(20)
                assertEquals(1, input.readLeShort())
                assertEquals(2, input.readLeShort())
                assertEquals(48_000, input.readLeInt())
                input.seek(34)
                assertEquals(16, input.readLeShort())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun tracks(vararg ids: String): List<TrackEntity> {
        return ids.mapIndexed { index, id ->
            track(id, trackNumber = index + 1)
        }
    }

    private fun track(id: String, discNumber: Int = 1, trackNumber: Int): TrackEntity =
        TrackEntity(
            id = id,
            workId = "work",
            discNumber = discNumber,
            trackNumber = trackNumber,
            title = id,
            durationMs = 180_000,
            audioAssetId = "asset-$id"
        )

    private fun writePcmWav(file: File, channels: Int, sampleRate: Int, bitsPerSample: Int, frameCount: Int) {
        val bytesPerSample = bitsPerSample / 8
        val dataBytes = frameCount * channels * bytesPerSample
        RandomAccessFile(file, "rw").use { output ->
            output.setLength(0)
            output.writeAscii("RIFF")
            output.writeLeInt(36 + dataBytes)
            output.writeAscii("WAVE")
            output.writeAscii("fmt ")
            output.writeLeInt(16)
            output.writeLeShort(1)
            output.writeLeShort(channels)
            output.writeLeInt(sampleRate)
            output.writeLeInt(sampleRate * channels * bytesPerSample)
            output.writeLeShort(channels * bytesPerSample)
            output.writeLeShort(bitsPerSample)
            output.writeAscii("data")
            output.writeLeInt(dataBytes)
            repeat(frameCount * channels) { sample ->
                val value = sample * 1024
                output.write(value and 0xff)
                output.write((value ushr 8) and 0xff)
                output.write((value ushr 16) and 0xff)
            }
        }
    }

    private fun RandomAccessFile.readAscii(length: Int): String {
        val bytes = ByteArray(length)
        readFully(bytes)
        return bytes.toString(Charsets.US_ASCII)
    }

    private fun RandomAccessFile.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun RandomAccessFile.readLeShort(): Int {
        val b0 = read()
        val b1 = read()
        return (b1 shl 8) or b0
    }

    private fun RandomAccessFile.readLeInt(): Int {
        val b0 = read()
        val b1 = read()
        val b2 = read()
        val b3 = read()
        return (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
    }

    private fun RandomAccessFile.writeLeShort(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun RandomAccessFile.writeLeInt(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }
}
