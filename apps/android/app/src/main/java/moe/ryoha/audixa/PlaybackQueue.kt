package moe.ryoha.audixa

import moe.ryoha.audixa.data.TrackEntity

internal data class PlaybackQueue(
    val tracks: List<TrackEntity>,
    val currentTrackId: String?
) {
    fun next(): TrackEntity? {
        if (tracks.isEmpty()) return null
        val currentId = currentTrackId ?: return tracks.firstOrNull()
        val index = tracks.indexOfFirst { it.id == currentId }
        return tracks.getOrNull(index + 1)
    }

    fun previous(): TrackEntity? {
        if (tracks.isEmpty()) return null
        val currentId = currentTrackId ?: return null
        val index = tracks.indexOfFirst { it.id == currentId }
        return tracks.getOrNull(index - 1)
    }

    fun reorderedForMove(trackId: String, direction: Int): List<TrackEntity> {
        if (direction == 0) return tracks
        val fromIndex = tracks.indexOfFirst { it.id == trackId }
        if (fromIndex < 0) return tracks
        val currentIndex = currentTrackId?.let { currentId -> tracks.indexOfFirst { it.id == currentId } } ?: -1
        val minimumIndex = if (currentIndex >= 0 && tracks[fromIndex].id != currentTrackId) currentIndex + 1 else 0
        val toIndex = (fromIndex + direction).coerceIn(minimumIndex, tracks.lastIndex)
        if (fromIndex == toIndex) return tracks
        val next = tracks.toMutableList()
        val item = next.removeAt(fromIndex)
        next.add(toIndex, item)
        return next
    }
}

internal fun reorderedQueueForTrackMove(
    source: List<TrackEntity>,
    nowPlayingTrackId: String?,
    trackId: String,
    direction: Int
): List<TrackEntity> =
    PlaybackQueue(source, nowPlayingTrackId).reorderedForMove(trackId, direction)
