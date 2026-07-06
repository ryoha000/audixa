package moe.ryoha.audixa.sonos

private const val SONOS_END_TOLERANCE_MS = 1_000L

internal fun shouldAdvanceSonosQueue(
    transportState: SonosTransportState?,
    wasPlayingLocally: Boolean,
    hasObservedActiveTransport: Boolean,
    reportedPositionMs: Long?,
    estimatedPositionMs: Long,
    durationMs: Long?
): Boolean {
    val duration = durationMs?.takeIf { it > 0L } ?: return false
    val endThreshold = (duration - SONOS_END_TOLERANCE_MS).coerceAtLeast(0L)
    val effectivePosition = effectiveSonosProgressPosition(
        transportState = transportState,
        reportedPositionMs = reportedPositionMs,
        estimatedPositionMs = estimatedPositionMs
    )
    val reachedEnd = effectivePosition >= endThreshold
    val stoppedAtExpectedEnd =
        transportState == SonosTransportState.Stopped &&
            hasObservedActiveTransport &&
            reachedEnd

    return (wasPlayingLocally && reachedEnd) || stoppedAtExpectedEnd
}

internal fun effectiveSonosProgressPosition(
    transportState: SonosTransportState?,
    reportedPositionMs: Long?,
    estimatedPositionMs: Long
): Long =
    when {
        reportedPositionMs == null -> estimatedPositionMs
        transportState == SonosTransportState.Stopped && reportedPositionMs < estimatedPositionMs -> estimatedPositionMs
        else -> reportedPositionMs
    }.coerceAtLeast(0L)
