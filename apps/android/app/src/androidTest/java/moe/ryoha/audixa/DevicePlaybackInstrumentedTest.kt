package moe.ryoha.audixa

import android.app.Application
import android.content.ContextWrapper
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.ryoha.audixa.data.AssetEntity
import moe.ryoha.audixa.data.AudixaDatabase
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DevicePlaybackInstrumentedTest {
    @Test
    fun localPlayerSeeksWhilePausedAndAdvancesInTheDisplayedOrder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefix = "audixa-local-test-${System.nanoTime()}-"
        val app = object : Application() {
            init {
                attachBaseContext(object : ContextWrapper(context) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        context.getSharedPreferences(prefix + name, mode)
                })
            }
        }
        val database = Room.inMemoryDatabaseBuilder(context, AudixaDatabase::class.java).build()
        val store = ViewModelStore()
        val silence = File.createTempFile("audixa-silence", ".wav", context.cacheDir)
        try {
            writeSilence(silence)
            val dao = database.catalogDao()
            dao.upsertWorks(listOf(WorkEntity(
                "silent", "Silent", null, "other", "cd", null, "", "2026", "2026", 3, null
            )))
            val tracks = (1..3).map { TrackEntity("t$it", "silent", 1, it, "Track $it", 60_000, "a$it") }
            dao.upsertTracks(tracks)
            dao.upsertAssets(tracks.map { track ->
                AssetEntity(track.audioAssetId, track.workId, track.id, "audio", "test", silence.name,
                    silence.length(), silence.absolutePath, 1, 1)
            })
            val model = onMain {
                AudixaViewModel(app, CatalogRepository(app, database)).also { store.put("local", it) }
            }
            val displayed = dao.getTrackLibraryRows().reversed()
            onMain { model.playLibraryTrack(tracks[1], displayed, model::playTrackFile) }
            awaitPlayback(model, "t2")
            assertEquals(listOf("t2", "t1"), model.playerUiState.value.trackQueue.map { it.id })
            onMain {
                model.pausePlayback()
                model.seekPlaybackTo(12_000)
                model.seekPlaybackRelative(-2_000)
                assertEquals(10_000L, model.currentPlaybackPosition())
                assertEquals(10_000L, model.playerUiState.value.nowPlayingPlaybackState?.positionMs)
                assertFalse(model.playerUiState.value.isPlaying)
                model.seekPlaybackToStart()
                assertEquals(0L, model.playerUiState.value.nowPlayingPlaybackState?.positionMs)
                model.playNext(0L, model::playTrackFile)
            }
            awaitPlayback(model, "t1")
            assertEquals(1, dao.getPlaybackStats("t2")?.playCount)
            assertEquals(1, dao.getPlaybackStats("t1")?.playCount)
            onMain { model.playWorkFromTrack("silent", "t3", model::playTrackFile) }
            awaitPlayback(model, "t3")
            assertEquals(listOf("t3"), model.playerUiState.value.trackQueue.map { it.id })
            onMain {
                model.pausePlayback()
                model.queueTrack(tracks[1])
                model.queueTrack(tracks[0])
                model.queueTrack(tracks[0])
                model.moveQueueTrack("t2", 1)
                assertEquals(listOf("t3", "t1", "t2"), model.uiState.value.trackQueue.map { it.id })
                assertSame(model.uiState.value.trackQueue, model.playerUiState.value.trackQueue)
                model.shuffleCurrentQueue()
                assertSame(model.uiState.value.trackQueue, model.playerUiState.value.trackQueue)
                assertEquals(tracks.toSet(), model.playerUiState.value.trackQueue.toSet())
                model.clearQueue()
                assertEquals(tracks[2], model.playerUiState.value.nowPlayingTrack)
                assertEquals(tracks[2], model.uiState.value.nowPlayingTrack)
                model.openWorkEditor("silent")
            }
            val draft = withTimeout(5_000) { model.uiState.first { it.editDraft != null }.editDraft!! }
            assertEquals(tracks.map { it.id }, draft.tracks.map { it.id })
        } finally {
            onMain { store.clear() }
            database.close()
            silence.delete()
            context.deleteSharedPreferences(prefix + "audixa_user_preferences")
            context.deleteSharedPreferences(prefix + "audixa_device")
        }
    }

    private suspend fun awaitPlayback(model: AudixaViewModel, trackId: String) = withTimeout(10_000) {
        model.playerUiState.first { it.nowPlayingTrackId == trackId && it.isPlaying && !it.isPreparingPlayback }
        while (onMain { model.currentPlaybackPosition() } <= 0L) delay(20)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun writeSilence(file: File) {
        val size = 60 * 8_000 * 2
        file.outputStream().use { output ->
            output.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(36 + size)
                put("WAVEfmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(8_000)
                putInt(16_000)
                putShort(2)
                putShort(16)
                put("data".toByteArray())
                putInt(size)
            }.array())
            output.write(ByteArray(size))
        }
    }
}
