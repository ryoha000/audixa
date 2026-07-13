package moe.ryoha.audixa

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import moe.ryoha.audixa.data.AudixaDatabase
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.WorkEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalogDatabaseInstrumentedTest {
    private lateinit var database: AudixaDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AudixaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun getTracks_ordersByDiscNumberThenTrackNumber() = runBlocking {
        val workId = "work_multi_disc"
        database.catalogDao().upsertWorks(
            listOf(
                WorkEntity(
                    id = workId,
                    title = "Multi-disc work",
                    originalTitle = null,
                    kind = "other",
                    sourceKind = "cd",
                    releaseYear = null,
                    tags = "",
                    importedAt = "2026-01-01T00:00:00Z",
                    updatedAt = "2026-01-01T00:00:00Z",
                    trackCount = 4,
                    coverAssetId = null
                )
            )
        )
        database.catalogDao().upsertTracks(
            listOf(
                track("disc2_track2", workId, discNumber = 2, trackNumber = 2),
                track("disc1_track2", workId, discNumber = 1, trackNumber = 2),
                track("disc2_track1", workId, discNumber = 2, trackNumber = 1),
                track("disc1_track1", workId, discNumber = 1, trackNumber = 1)
            )
        )

        assertEquals(
            listOf("disc1_track1", "disc1_track2", "disc2_track1", "disc2_track2"),
            database.catalogDao().getTracks(workId).map { it.id }
        )
    }

    private fun track(
        id: String,
        workId: String,
        discNumber: Int,
        trackNumber: Int
    ): TrackEntity =
        TrackEntity(
            id = id,
            workId = workId,
            discNumber = discNumber,
            trackNumber = trackNumber,
            title = id,
            durationMs = 180_000,
            audioAssetId = "asset_$id"
        )
}
