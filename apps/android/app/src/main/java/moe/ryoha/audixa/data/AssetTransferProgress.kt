package moe.ryoha.audixa.data

/**
 * Transfer callbacks run concurrently and may arrive once per network read. Update counters in
 * constant time, and build a UI snapshot at most ten times a second plus the initial/final reports.
 */
internal class AssetTransferProgress(
    assets: List<AssetEntity>,
    works: Map<String, WorkEntity>,
    private val onProgress: (CatalogSyncProgress) -> Unit,
    private val nanoTime: () -> Long = System::nanoTime
) {
    private class WorkProgress(val work: WorkEntity, assets: List<AssetEntity>) {
        val assetCount = assets.size
        val totalBytes = assets.sumOf { it.byteLength }
        val totalTracks = maxOf(1, work.trackCount, assets.count { it.kind == "audio" })
        private var bytes = 0L
        var installed = 0
            private set
        private var installedTracks = 0
        private var cached: CatalogSyncWorkProgress? = null

        fun advance(delta: Long, installedAsset: AssetEntity? = null) {
            bytes += delta
            if (installedAsset != null) {
                installed++
                if (installedAsset.kind == "audio") installedTracks++
            }
            cached = null
        }

        fun snapshot() = cached ?: CatalogSyncWorkProgress(
            workId = work.id,
            title = work.title,
            totalTracks = totalTracks,
            completedTracks = installedTracks,
            totalBytes = totalBytes,
            completedBytes = bytes,
            progress = transferFraction(bytes, totalBytes, installed, assetCount)
        ).also { cached = it }
    }

    private class Transfer(val work: WorkProgress) {
        var bytes = 0L
        var installed = false
    }

    private val groups = assets.groupBy { it.workId }.mapValues { (id, group) ->
        WorkProgress(checkNotNull(works[id]) { "Missing work $id for asset ${group.first().id}" }, group)
    }
    private val orderedGroups = groups.values.sortedByDescending { it.totalBytes }
    private val transfers = assets.associate { asset ->
        require(asset.byteLength >= 0) { "Invalid size for asset ${asset.id}: ${asset.byteLength}" }
        asset.id to Transfer(groups.getValue(asset.workId))
    }
    private val totalBytes = assets.sumOf { it.byteLength }
    private var completedBytes = 0L
    private var completedAssets = 0
    private var lastReport: Long? = null

    init {
        require(transfers.size == assets.size) { "Duplicate asset IDs in download batch" }
    }

    @Synchronized
    fun downloaded(asset: AssetEntity, bytes: Long) {
        val transfer = transfers.getValue(asset.id)
        // Encrypted transport bytes can exceed the catalog (plaintext) size.
        val delta = minOf(bytes, asset.byteLength - transfer.bytes)
        transfer.bytes += delta
        transfer.work.advance(delta)
        completedBytes += delta
        report()
    }

    @Synchronized
    fun installed(asset: AssetEntity) {
        val transfer = transfers.getValue(asset.id)
        check(!transfer.installed) { "Asset already completed: ${asset.id}" }
        transfer.installed = true
        val delta = asset.byteLength - transfer.bytes
        transfer.bytes += delta
        transfer.work.advance(delta, asset)
        completedBytes += delta
        completedAssets++
        report()
    }

    @Synchronized
    fun converting(asset: AssetEntity, convertedBytes: Long, sourceBytes: Long) {
        report(
            phase = "Sonos用音源を準備中",
            phaseProgress = if (sourceBytes > 0) {
                (convertedBytes.toDouble() / sourceBytes).toFloat().coerceIn(0f, 1f)
            } else null,
            activeAssetName = asset.fileName ?: asset.id
        )
    }

    @Synchronized
    fun flush() = report(force = true)

    private fun report(
        force: Boolean = false,
        phase: String? = null,
        phaseProgress: Float? = null,
        activeAssetName: String? = null
    ) {
        val now = nanoTime()
        val last = lastReport
        if (!force && last != null && now - last < 100_000_000L) return
        lastReport = now
        val rows = ArrayList<CatalogSyncWorkProgress>(orderedGroups.size)
        for (group in orderedGroups) if (group.installed < group.assetCount) rows.add(group.snapshot())
        for (group in orderedGroups) if (group.installed == group.assetCount) rows.add(group.snapshot())
        onProgress(CatalogSyncProgress(
            completedAssets, transfers.size, completedBytes, totalBytes,
            rows, phase, phaseProgress, activeAssetName
        ))
    }
}

internal fun transferFraction(bytes: Long, totalBytes: Long, completed: Int, total: Int): Float =
    when {
        completed == total -> 1f
        totalBytes > 0L -> (bytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 0.99f)
        else -> (completed.toFloat() / total).coerceIn(0f, 0.99f)
    }
