package moe.ryoha.audixa

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moe.ryoha.audixa.data.Asset
import moe.ryoha.audixa.data.AssetEntity
import moe.ryoha.audixa.data.AssetRow
import moe.ryoha.audixa.data.AudixaDatabase
import moe.ryoha.audixa.data.BookmarkEntity
import moe.ryoha.audixa.data.CatalogRepository
import moe.ryoha.audixa.data.Creator
import moe.ryoha.audixa.data.CreatorEntity
import moe.ryoha.audixa.data.CreatorRow
import moe.ryoha.audixa.data.SyncChange
import moe.ryoha.audixa.data.SyncChangesResponse
import moe.ryoha.audixa.data.SyncEntities
import moe.ryoha.audixa.data.Track
import moe.ryoha.audixa.data.TrackEntity
import moe.ryoha.audixa.data.TrackPlaybackResumeEntity
import moe.ryoha.audixa.data.TrackPlaybackStatsEntity
import moe.ryoha.audixa.data.TrackRow
import moe.ryoha.audixa.data.TrackUserMarkEntity
import moe.ryoha.audixa.data.Work
import moe.ryoha.audixa.data.WorkCreatorCrossRef
import moe.ryoha.audixa.data.WorkCreatorRow
import moe.ryoha.audixa.data.WorkEntity
import moe.ryoha.audixa.data.WorkRow
import moe.ryoha.audixa.data.applySyncChanges
import moe.ryoha.audixa.data.installDownloadedAsset
import moe.ryoha.audixa.data.replaceWork
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun trackListQueriesPreservePlayHistoryAndStoreVisibility() = runBlocking {
        val dao = database.catalogDao()
        dao.upsertWorks(listOf(work("one"), work("store", "DMM"), work("other", "dlsite")))
        dao.upsertTracks(listOf(
            track("t1", "one", 1, 1), track("t2", "one", 1, 2),
            track("t3", "store", 1, 1), track("t4", "other", 1, 1)
        ))
        dao.upsertCreators(listOf(CreatorEntity("c", "beta"), CreatorEntity("d", "Alpha")))
        dao.upsertWorkCreators(listOf(
            WorkCreatorCrossRef("one", "c", 0), WorkCreatorCrossRef("one", "d", 1),
            WorkCreatorCrossRef("store", "c", 0)
        ))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("t1", "one", 149_999, 180_000, 500))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("t2", "one", 150_000, 180_000, 500))
        dao.upsertTrackUserMark(TrackUserMarkEntity("t1", "one", true, 700))
        dao.upsertPlaybackStats(TrackPlaybackStatsEntity("t1", "one", 4, 900, null, 0, null))
        val rows = dao.observeTrackLibraryRows(showStoreWorks = false).first()
        assertEquals(listOf("t1", "t2"), rows.map { it.track.id })
        assertEquals(listOf(true, false), rows.map { it.inProgress })
        assertEquals(listOf(true, false), rows.map { it.favorite })
        assertEquals(listOf(4L, 0L), rows.map { it.playCount })
        assertEquals(listOf(900L, null), rows.map { it.lastPlayedAt })
        assertEquals(4, dao.getTrackLibraryRows().size)
        assertEquals(3, dao.observeCreatorTrackRows("c").first().size)
        assertEquals(rows, dao.getCreatorTrackRows("d"))
        val names = dao.observeWorkCreatorNames().first().filter { it.workId == "one" }.map { it.name }
        assertEquals(dao.getWorkCreators("one").map { it.name }, names)
        assertEquals(listOf("Alpha", "beta"), names)
    }

    @Test
    fun workAndCreatorSummariesCountEachWorkOnceAcrossIndependentHistories() = runBlocking {
        val dao = database.catalogDao()
        dao.upsertWorks(listOf(work("a"), work("b", "DMM"), work("empty")))
        dao.upsertCreators(listOf(CreatorEntity("x", "X"), CreatorEntity("y", "Y")))
        dao.upsertWorkCreators(listOf(
            WorkCreatorCrossRef("a", "x", 0), WorkCreatorCrossRef("b", "x", 0),
            WorkCreatorCrossRef("a", "y", 1), WorkCreatorCrossRef("empty", "y", 0)
        ))
        dao.upsertTracks(listOf(
            track("a1", "a", 1, 1), track("a2", "a", 1, 2), track("b1", "b", 1, 1)
        ))
        dao.upsertPlaybackStats(TrackPlaybackStatsEntity("a1", "a", 4, 900, null, 0, null))
        dao.upsertPlaybackStats(TrackPlaybackStatsEntity("a2", "a", 2, 500, null, 0, null))
        dao.upsertPlaybackStats(TrackPlaybackStatsEntity("b1", "b", 3, 1200, null, 0, null))
        dao.upsertTrackUserMark(TrackUserMarkEntity("a1", "a", true, 700))
        dao.upsertTrackUserMark(TrackUserMarkEntity("a2", "a", true, 700))
        dao.upsertTrackUserMark(TrackUserMarkEntity("b1", "b", false, 700))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("a1", "a", 149_999, 180_000, 500))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("a2", "a", 1, 0, 500))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("b1", "b", 150_000, 180_000, 500))

        val works = dao.observeWorkSearchRows().first()
        assertEquals(dao.getWorkSearchRows(), works)
        assertEquals(listOf("a", "b", "empty"), works.map { it.work.id })
        assertEquals(listOf(6L, 3L, 0L), works.map { it.playCount })
        assertEquals(listOf(900L, 1200L, null), works.map { it.lastPlayedAt })
        assertEquals(listOf(true, false, false), works.map { it.favorite })
        assertEquals(listOf(true, false, false), works.map { it.inProgress })
        assertEquals(works.take(2), dao.observeCreatorWorkRows("x").first())
        assertEquals(listOf(works[0], works[2]), dao.getCreatorWorkRows("y"))

        val creators = dao.observeCreatorLibraryRows().first()
        assertEquals(dao.getCreatorLibraryRows(), creators)
        assertEquals(listOf(9L, 6L), creators.map { it.playCount })
        assertEquals(listOf(1200L, 900L), creators.map { it.lastPlayedAt })
        assertEquals(listOf(true, false), creators.map { it.hasStoreWork })
        assertEquals(listOf(2, 2), creators.map { it.workCount })
        assertEquals(listOf(4, 4), creators.map { it.trackCount })
        assertEquals(setOf("a", "b"), creators[0].searchText?.split(' ')?.toSet())
        assertEquals(true, creators.all { it.inProgress && it.favorite })
    }

    @Test
    fun storePlaybackRequiresEveryRegisteredAudioAsset() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = database.catalogDao()
        val repo = CatalogRepository(context, database)
        val store = work("store", "DLsite")
        dao.upsertWorks(listOf(store, work("cd")))
        val cached = File.createTempFile("audixa-cached", ".test", context.cacheDir)
        try {
            cached.writeText("test")
            val asset = AssetEntity(
                "a1", "store", "t1", "audio", "test", "track.test", 4, cached.absolutePath, 1, 1
            )
            dao.upsertAssets(listOf(asset, asset.copy(id = "a2", trackId = "t2", localPath = null)))
            assertNull(repo.observeWorkDownloadStatus("cd").first())
            val partial = checkNotNull(repo.observeWorkDownloadStatus(store.id).first())
            assertEquals(1, partial.downloadedAudioAssetCount)
            assertFalse(partial.isAudioDownloaded)
            assertEquals(partial, repo.explicitDownloadStatus(store))
            dao.markAssetCached("a2", cached.absolutePath, 1, 1)
            assertTrue(checkNotNull(repo.explicitDownloadStatus(store)).isAudioDownloaded)
        } finally {
            cached.delete()
        }
    }

    @Test
    fun metadataUpdatesPreserveLocalHistoryAndOnlyReuseTheSameDriveObject() = runBlocking {
        val dao = database.catalogDao()
        val tracks = (1..2).map { Track("t$it", 1, it, "Track $it", 180_000, "a$it") }
        val assets = tracks.map {
            Asset(it.audioAssetId, "one", it.id, "audio", "drive-${it.id}", "test.wav", 100)
        }
        val originalWork = Work(
            "one", "Original", null, "other", "cd", null, listOf(Creator("person", "Name")),
            tracks, assets, emptyList(), "2026", "2026"
        )
        database.replaceWork(originalWork)
        dao.upsertWorks(listOf(work("another")))
        dao.upsertWorkCreators(listOf(WorkCreatorCrossRef("another", "person", 1)))
        dao.markAssetCached("a1", "/cache/one", 100, 150)
        dao.markAssetCached("a2", "/cache/two", 100, 150)
        dao.upsertPlaybackStats(TrackPlaybackStatsEntity("t1", "one", 5, 200, null, 0, null))
        dao.upsertPlaybackResume(TrackPlaybackResumeEntity("t1", "one", 23_000, 180_000, 200))
        dao.upsertTrackUserMark(TrackUserMarkEntity("t1", "one", true, 200))
        dao.insertBookmark(BookmarkEntity(trackId = "t1", workId = "one", positionMs = 500, createdAt = 100))
        val original = dao.getPlaybackState("t1")
        val entities = SyncEntities(
            works = listOf(WorkRow("one", "Updated", null, "other", "cd", null, "2026", "2027")),
            tracks = tracks.map { TrackRow(it.id, "one", 1, it.trackNumber, it.title, it.durationMs, it.audioAssetId, "2027") },
            creators = listOf(CreatorRow("person", "Updated name", null, "2027")),
            workCreators = listOf(WorkCreatorRow("one", "person", 0)),
            tags = emptyList(), workTags = emptyList(),
            assets = listOf(
                AssetRow("a1", "one", "t1", "audio", "drive-t1", "test.wav", 100, "2027"),
                AssetRow("a2", "one", "t2", "audio", "new-object", "test.wav", 100, "2027")
            )
        )
        val changes = listOf(SyncChange(1, "work", "one", "upsert", "2027", "pc"))
        database.applySyncChanges(SyncChangesResponse(1, changes, entities), 1)
        assertEquals("Updated", dao.getWork("one")?.title)
        assertEquals(original, dao.getPlaybackState("t1"))
        assertEquals("t1", dao.getBookmarks("one").single().bookmark.trackId)
        assertEquals("Updated name", dao.getWorkCreators("another").single().name)
        assertEquals("/cache/one", dao.getAsset("a1")?.localPath)
        assertNull(dao.getAsset("a2")?.localPath)
        database.replaceWork(originalWork.copy(title = "Edited", tracks = tracks.take(1), assets = assets.take(1)))
        assertEquals(original, dao.getPlaybackState("t1"))
        assertEquals(1, dao.getBookmarks("one").size)
        assertEquals("/cache/one", dao.getAsset("a1")?.localPath)
        assertNull(dao.getTrack("t2"))
        assertNull(dao.getAsset("a2"))
        assertEquals("person", dao.getWorkCreators("another").single().id)
    }

    @Test
    fun incompleteDownloadDoesNotOverwriteCacheAndCoverHitsDoNotRewriteRoom() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = CatalogRepository(context, database)
        val dao = database.catalogDao()
        val source = File.createTempFile("audixa-pending", ".tmp", context.cacheDir)
        val target = File.createTempFile("audixa-existing", ".jpg", context.cacheDir)
        val cover = AssetEntity(
            "cover", "work", null, "cover_image", "test", "front.jpg", 4, target.absolutePath, 11, 12
        )
        try {
            target.writeText("old!")
            source.writeText("bad")
            val failure = runCatching { installDownloadedAsset(cover, source, target) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException && "cover" in failure.message.orEmpty())
            assertEquals("old!", target.readText())
            source.writeText("new!")
            installDownloadedAsset(cover, source, target)
            assertEquals("new!", target.readText())
            assertFalse(source.exists())
            dao.upsertWorks(listOf(work("work").copy(coverAssetId = "cover")))
            dao.upsertAssets(listOf(cover))
            assertFalse(repo.fetchMissingCover("work", "cover"))
            assertEquals(cover, dao.getAsset("cover"))
            assertTrue(runCatching { repo.fetchMissingCover("other", "cover") }.exceptionOrNull() is IllegalStateException)
            target.writeText("x")
            assertTrue(runCatching { repo.downloadAsset("cover") }.exceptionOrNull() is IllegalStateException)
            assertEquals(cover, dao.getAsset("cover"))
        } finally {
            source.delete()
            target.delete()
        }
    }

    @Test
    fun batchQueuePreservesWorkAndDiscOrderAcrossSqliteChunks() = runBlocking {
        val ids = List(1_005) { "work-$it" }
        val dao = database.catalogDao()
        dao.upsertWorks(ids.map { work(it) })
        dao.upsertTracks(ids.flatMap { listOf(track("$it-b", it, 2, 1), track("$it-a", it, 1, 2)) })
        val repository = CatalogRepository(ApplicationProvider.getApplicationContext(), database)
        val order = ids.reversed()
        val tracks = repository.tracksForWorksInOrder(order)
        assertEquals(order.flatMap { listOf("$it-a", "$it-b") }, tracks.map { it.id })
    }

    private fun work(id: String, sourceKind: String = "cd") =
        WorkEntity(id, id, null, "other", sourceKind, null, "", "2026", "2026", 2, null)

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
