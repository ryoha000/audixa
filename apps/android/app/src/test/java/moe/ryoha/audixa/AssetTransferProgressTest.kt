package moe.ryoha.audixa

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import moe.ryoha.audixa.data.AssetEntity
import moe.ryoha.audixa.data.AssetTransferProgress
import moe.ryoha.audixa.data.CatalogSyncProgress
import moe.ryoha.audixa.data.WorkAssetDownloadStatus
import moe.ryoha.audixa.data.WorkEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetTransferProgressTest {
    private val work = WorkEntity("a", "Test", null, "other", "cd", null, "", "", "", 1, null)
    private val works = mapOf("a" to work, "b" to work.copy(id = "b"))
    private val reports = mutableListOf<CatalogSyncProgress>()
    private var time = 0L

    @Test
    fun encryptedBytesDoNotMarkAnUninstalledAssetComplete() {
        val audio = asset("1", "a", 120)
        val cover = asset("2", "b", 50, "cover_image")
        val progress = tracker(listOf(audio, cover))
        progress.flush()
        progress.downloaded(audio, 150)
        progress.downloaded(cover, 70)
        progress.installed(audio)
        progress.flush()
        val report = reports.last()
        assertEquals(1, report.completedAssets)
        assertEquals(170L, report.completedBytes)
        assertEquals(170L, report.totalBytes)
        assertTrue(report.progress < 1f)
        assertEquals(listOf("b", "a"), report.works.map { it.workId })
        assertTrue(report.works.first().progress < 1f)
        assertEquals(1, report.works.last().completedTracks)
        progress.installed(cover)
        progress.flush()
        assertEquals(2, reports.last().completedAssets)
        assertEquals(1f, reports.last().progress)
        assertEquals(0, reports.last().works.last().completedTracks)
    }

    @Test
    fun reportReusesUnchangedRowsAndKeepsOlderSnapshotsImmutable() {
        val audio = asset("1", "a", 120)
        val tracker = tracker(listOf(audio, asset("2", "b", 50)))
        tracker.flush()
        val before = reports.single()
        tracker.downloaded(audio, 30)
        tracker.flush()
        val after = reports.last()
        assertSame(before.works[1], after.works[1])
        assertEquals(0L, before.works[0].completedBytes)
        assertEquals(30L, after.works[0].completedBytes)
    }

    @Test
    fun manyReadsAreCoalescedAndFinalSnapshotIsAlwaysDelivered() {
        val audio = asset("audio", "a", 100_000L)
        val progress = tracker(listOf(audio))
        progress.flush()
        repeat(10_000) { progress.downloaded(audio, 5) }
        assertEquals(1, reports.size)
        time = 100_000_000L
        progress.converting(audio, 5L, 10L)
        assertEquals(50_000L, reports.last().completedBytes)
        assertEquals(0.5f, reports.last().phaseProgress)
        progress.installed(audio)
        progress.flush()
        assertEquals(3, reports.size)
        assertEquals(100_000L, reports.last().completedBytes)
        assertEquals(null, reports.last().phase)
    }

    @Test
    fun unknownSizesUseVerifiedCountsAndRejectDuplicateCompletions() {
        val a = asset("a", "a", 0)
        val b = asset("b", "b", 0)
        val progress = tracker(listOf(a, b))
        progress.installed(a)
        progress.flush()
        assertEquals(0.5f, reports.last().progress)
        assertThrows(IllegalStateException::class.java) { progress.installed(a) }
        assertThrows(IllegalArgumentException::class.java) { tracker(listOf(a, a)) }
        assertThrows(IllegalStateException::class.java) { tracker(listOf(a.copy(workId = "missing"))) }
    }

    @Test
    fun unknownLengthTracksCannotMakeAnIncompleteWorkLookFinished() {
        val pending = WorkAssetDownloadStatus(true, 2, 1, 100, 100)
        assertTrue(pending.progress < 1f)
        assertEquals(1f, pending.copy(downloadedAudioAssetCount = 2).progress)
        assertEquals(0f, WorkAssetDownloadStatus(true, 0, 0, 0, 0).progress)
    }

    @Test
    fun parallelDownloadsRetainExactTotals() {
        val assets = List(1_000) { asset(it.toString(), if (it % 2 == 0) "a" else "b", 20L) }
        val progress = tracker(assets)
        val pool = Executors.newFixedThreadPool(5)
        try {
            val jobs = assets.map { row ->
                pool.submit {
                    repeat(10) { progress.downloaded(row, 1L) }
                    progress.installed(row)
                }
            }
            jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            progress.flush()
            assertEquals(1_000, reports.last().completedAssets)
            assertEquals(20_000L, reports.last().completedBytes)
            assertEquals(listOf(500, 500), reports.last().works.map { it.completedTracks })
        } finally {
            pool.shutdownNow()
        }
    }

    private fun tracker(assets: List<AssetEntity>) =
        AssetTransferProgress(assets, works, reports::add) { time }

    private fun asset(id: String, workId: String, size: Long, kind: String = "audio") =
        AssetEntity(id, workId, null, kind, "file-$id", null, size, null, null, null)
}
