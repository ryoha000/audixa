package moe.ryoha.audixa

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.DataInputStream
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import moe.ryoha.audixa.data.AssetEntity
import moe.ryoha.audixa.data.AudixaDatabase
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.sonos.SonosDevice
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real ViewModel, ExoPlayer and HTTP requests, with an isolated catalog and a simulated Sonos. */
@RunWith(AndroidJUnit4::class)
class SonosOutputRecoveryInstrumentedTest {
    private lateinit var app: Application
    private lateinit var database: AudixaDatabase
    private lateinit var model: AudixaViewModel
    private lateinit var server: FakeSonos
    private lateinit var audio: File
    private val store = ViewModelStore()
    private val track = TrackEntity(
        id = "recovery_track", workId = "recovery_work", discNumber = 1, trackNumber = 1,
        title = "Recovery", durationMs = 120_000, audioAssetId = "recovery_audio"
    )

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefix = "sonos-recovery-${System.nanoTime()}-"
        app = object : Application() {
            init {
                attachBaseContext(object : ContextWrapper(context) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        context.getSharedPreferences(prefix + name, mode)
                })
            }
        }
        app.getSharedPreferences("audixa_user_preferences", Context.MODE_PRIVATE).edit()
            .putString("playbackOutput", PlaybackOutput.Sonos.name)
            .putInt("devicePlaybackVolumePercent", 30)
            .putInt("sonosPlaybackVolumePercent", 75)
            .commit()
        database = Room.inMemoryDatabaseBuilder(context, AudixaDatabase::class.java).build()
        audio = File.createTempFile("sonos-recovery-", ".wav", context.cacheDir)
        val pcmSize = 120 * 8_000 * 2
        audio.outputStream().use { output ->
            output.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + pcmSize); put("WAVEfmt ".toByteArray())
                putInt(16); putShort(1); putShort(1); putInt(8_000); putInt(16_000)
                putShort(2); putShort(16); put("data".toByteArray()); putInt(pcmSize)
            }.array())
            output.write(ByteArray(pcmSize))
        }
        database.catalogDao().upsertWorks(listOf(WorkEntity(
            id = track.workId, title = "Recovery", originalTitle = null, kind = "other", sourceKind = "cd",
            releaseYear = null, tags = "", importedAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z", trackCount = 1, coverAssetId = null
        )))
        database.catalogDao().upsertTracks(listOf(track))
        database.catalogDao().upsertAssets(listOf(AssetEntity(
            id = track.audioAssetId, workId = track.workId, trackId = track.id, kind = "audio",
            driveFileId = "unused", fileName = audio.name, byteLength = audio.length(),
            localPath = audio.absolutePath, cachedAt = 1, lastAccessedAt = 1
        )))
        server = FakeSonos()
        onMain {
            model = AudixaViewModel(app, CatalogRepository(app, database))
            store.put("test", model)
        }
    }

    @After
    fun tearDown() {
        onMain { store.clear() }
        server.close()
        database.close()
        audio.delete()
        app.getSharedPreferences("audixa_user_preferences", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun savedSonosOutputCanBeClearedWithoutAnyConnectionOrTrack() {
        onMain {
            model.setPlaybackOutput(PlaybackOutput.Device)
            assertEquals(PlaybackOutput.Device, model.playerUiState.value.playbackOutput)
            assertFalse(model.routesHardwareVolumeToSonos())
            assertFalse(model.playerUiState.value.isPreparingPlayback)
        }
        assertDevicePreference()
    }

    @Test
    fun pausedSonosSwitchesToDeviceAtSamePositionWithoutWaitingForStop() {
        startSonos(paused = true)
        server.blockAction = "Stop"
        onMain {
            model.setPlaybackOutput(PlaybackOutput.Device)
            assertEquals(42_000L, model.currentPlaybackPosition())
            assertFalse(model.routesHardwareVolumeToSonos())
            assertFalse(model.playerUiState.value.isPreparingPlayback)
            assertFalse(model.playerUiState.value.isPlaying)
            assertEquals(30, model.playerUiState.value.playbackVolumePercent)
        }
        assertTrue(server.blockEntered.await(3, TimeUnit.SECONDS))
        onMain { assertTrue(model.resumePlayback()) }
        eventually { model.playerUiState.value.isPlaying }
        assertDevicePreference()
    }

    @Test
    fun playingSonosSwitchDoesNotWaitForUnresponsiveStop() {
        startSonos()
        server.blockAction = "Stop"
        onMain { model.setPlaybackOutput(PlaybackOutput.Device) }
        assertTrue(server.blockEntered.await(3, TimeUnit.SECONDS))
        eventually { model.playerUiState.value.isPlaying && !model.routesHardwareVolumeToSonos() }
        assertEquals(1L, server.blockRelease.count)
        assertDevicePreference()
    }

    @Test
    fun lostConnectionReturnsToDevicePausedWithoutCompletingTrack() = runBlocking {
        startSonos()
        server.failAction = "GetTransportInfo"
        eventually { model.playerUiState.value.playbackOutput == PlaybackOutput.Device }
        onMain {
            assertFalse(model.playerUiState.value.isPlaying)
            assertFalse(model.routesHardwareVolumeToSonos())
            assertEquals(42_000L, model.currentPlaybackPosition())
            assertEquals(track.id, model.playerUiState.value.nowPlayingTrackId)
            assertNotNull(model.playerUiState.value.playbackOutputNotice)
            assertEquals(30, model.playerUiState.value.playbackVolumePercent)
        }
        assertNull(database.catalogDao().getPlaybackStats(track.id)?.completedAt)
        assertDevicePreference()
        onMain { assertTrue(model.resumePlayback()) }
        eventually { model.playerUiState.value.isPlaying }
    }

    @Test
    fun lateResumeFailureCannotRestoreSonosOrStartDeviceAudio() {
        startSonos(paused = true)
        server.blockAction = "Play"
        server.failAction = "Play"
        onMain { model.resumePlayback() }
        assertTrue(server.blockEntered.await(3, TimeUnit.SECONDS))
        onMain { model.setPlaybackOutput(PlaybackOutput.Device) }
        server.blockRelease.countDown()
        assertTrue(server.blockResponded.await(3, TimeUnit.SECONDS))
        // Allow the canceled HTTP request to dispatch its result back to Main.
        SystemClock.sleep(300)
        onMain {
            assertEquals(PlaybackOutput.Device, model.playerUiState.value.playbackOutput)
            assertFalse(model.playerUiState.value.isPlaying)
            assertFalse(model.routesHardwareVolumeToSonos())
            assertNull(model.playerUiState.value.playbackOutputNotice)
        }
    }

    @Test
    fun positionRequestTimeoutAlsoDisconnectsAndPreservesLastConfirmedPosition() {
        startSonos()
        server.blockAction = "GetPositionInfo"
        assertTrue(server.blockEntered.await(3, TimeUnit.SECONDS))
        eventually { model.playerUiState.value.playbackOutput == PlaybackOutput.Device }
        onMain {
            assertFalse(model.playerUiState.value.isPlaying)
            assertEquals(42_000L, model.currentPlaybackPosition())
            assertNotNull(model.playerUiState.value.playbackOutputNotice)
        }
        assertDevicePreference()
    }

    @Test
    fun deviceCanBeSelectedWhileSonosPlaybackIsStillStarting() {
        server.blockAction = "Play"
        onMain {
            model.selectSonosDevice(server.device)
            model.playWork(track.workId, model::playTrackFile)
        }
        assertTrue(server.blockEntered.await(3, TimeUnit.SECONDS))
        onMain { model.setPlaybackOutput(PlaybackOutput.Device) }
        eventually { !model.playerUiState.value.isPreparingPlayback }
        onMain {
            assertFalse(model.routesHardwareVolumeToSonos())
            assertFalse(model.playerUiState.value.isPlaying)
            assertTrue(model.resumePlayback())
        }
        server.blockRelease.countDown()
        assertTrue(server.blockResponded.await(3, TimeUnit.SECONDS))
        eventually { model.playerUiState.value.isPlaying }
        onMain {
            assertEquals(PlaybackOutput.Device, model.playerUiState.value.playbackOutput)
            assertEquals(30, model.playerUiState.value.playbackVolumePercent)
        }
        assertDevicePreference()
    }

    @Test
    fun unreachableSavedSpeakerPreparesDeviceWithoutAutomaticallyPlaying() {
        server.failAction = "GetZoneGroupState"
        onMain {
            model.selectSonosDevice(server.device)
            model.playWork(track.workId, model::playTrackFile)
        }
        eventually {
            model.playerUiState.value.playbackOutput == PlaybackOutput.Device &&
                !model.playerUiState.value.isPreparingPlayback
        }
        onMain {
            assertEquals(track.id, model.playerUiState.value.nowPlayingTrackId)
            assertFalse(model.playerUiState.value.isPlaying)
            assertNotNull(model.playerUiState.value.playbackOutputNotice)
            assertTrue(model.resumePlayback())
        }
        eventually { model.playerUiState.value.isPlaying }
        assertDevicePreference()
    }

    private fun startSonos(paused: Boolean = false) {
        onMain {
            model.selectSonosDevice(server.device)
            model.playWork(track.workId, model::playTrackFile)
        }
        eventually { model.routesHardwareVolumeToSonos() && !model.playerUiState.value.isPreparingPlayback }
        // Wait for a confirmed remote position, not a locally extrapolated clock.
        eventually { (model.playerUiState.value.nowPlayingPlaybackState?.positionMs ?: 0) >= 42_000 }
        if (paused) {
            onMain { model.pausePlayback() }
            eventually { !model.playerUiState.value.isPlaying }
            eventually { model.currentPlaybackPosition() == 42_000L }
        }
    }

    private fun assertDevicePreference() {
        assertEquals("Device", app.getSharedPreferences("audixa_user_preferences", Context.MODE_PRIVATE)
            .getString("playbackOutput", null))
    }

    private fun eventually(predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (!onMain(predicate)) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out: ${model.playerUiState.value}" }
            SystemClock.sleep(25)
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private class FakeSonos : AutoCloseable {
        private val socket = ServerSocket(0)
        private val executor = Executors.newCachedThreadPool()
        val device = SonosDevice("127.0.0.1", socket.localPort, "Test Sonos")
        @Volatile var blockAction: String? = null
        @Volatile var failAction: String? = null
        @Volatile private var state = "STOPPED"
        @Volatile private var uri = ""
        val blockEntered = CountDownLatch(1)
        val blockRelease = CountDownLatch(1)
        val blockResponded = CountDownLatch(1)

        init {
            executor.submit {
                while (!socket.isClosed) {
                    val client = try { socket.accept() } catch (_: Exception) { break }
                    executor.submit { client.use { respond(it) } }
                }
            }
        }

        private fun respond(client: Socket) {
            client.soTimeout = 10_000
            val input = DataInputStream(client.getInputStream())
            val headers = StringBuilder()
            while (!headers.endsWith("\r\n\r\n")) {
                val next = input.read()
                if (next < 0) return
                headers.append(next.toChar())
            }
            val length = Regex("Content-Length: (\\d+)", RegexOption.IGNORE_CASE)
                .find(headers)?.groupValues?.get(1)?.toInt() ?: 0
            val body = ByteArray(length).also { input.readFully(it) }.toString(Charsets.UTF_8)
            val action = Regex("SOAPAction:.*#([^\"\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(headers)?.groupValues?.get(1) ?: error("Missing SOAPAction")
            val blocked = action == blockAction
            if (blocked) {
                blockEntered.countDown()
                blockRelease.await(10, TimeUnit.SECONDS)
            }
            val fail = action == failAction
            val payload = if (fail) "Simulated Sonos connection failure" else when (action) {
                "SetAVTransportURI" -> {
                    uri = Regex("<CurrentURI>(.*?)</CurrentURI>").find(body)!!.groupValues[1]
                    ""
                }
                "Play" -> { state = "PLAYING"; "" }
                "Pause" -> { state = "PAUSED_PLAYBACK"; "" }
                "Stop" -> { state = "STOPPED"; "" }
                "GetTransportInfo" -> "<CurrentTransportState>$state</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>"
                "GetPositionInfo" -> "<TrackDuration>00:02:00</TrackDuration><TrackURI>$uri</TrackURI><RelTime>00:00:42</RelTime>"
                "GetVolume" -> "<CurrentVolume>75</CurrentVolume>"
                else -> ""
            }
            val bytes = "<root>$payload</root>".toByteArray()
            val status = if (fail) "500 Internal Server Error" else "200 OK"
            client.getOutputStream().apply {
                write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(bytes)
                flush()
            }
            if (blocked) blockResponded.countDown()
        }

        override fun close() {
            blockRelease.countDown()
            socket.close()
            executor.shutdownNow()
        }
    }
}
