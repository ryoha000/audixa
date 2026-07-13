package moe.ryoha.audixa

import moe.ryoha.audixa.data.TrackEntity

internal fun formatTrackNumber(
    discNumber: Int,
    trackNumber: Int,
    showDiscNumber: Boolean
): String {
    val normalizedDiscNumber = discNumber.coerceAtLeast(1)
    val normalizedTrackNumber = trackNumber.coerceAtLeast(1)
    return if (showDiscNumber) {
        "DISC$normalizedDiscNumber-${normalizedTrackNumber.toString().padStart(2, '0')}"
    } else {
        normalizedTrackNumber.toString().padStart(2, '0')
    }
}

internal fun Iterable<TrackEntity>.hasMultipleDiscs(): Boolean =
    map { it.discNumber }.distinct().size > 1

internal fun List<TrackEntity>.sortedByCatalogPosition(): List<TrackEntity> =
    sortedWith(
        compareBy<TrackEntity> { it.discNumber }
            .thenBy { it.trackNumber }
            .thenBy { it.id }
    )
