package moe.ryoha.audixa.sonos

private const val SONOS_ACTIVE_END_TOLERANCE_MS = 250L
private const val SONOS_STOPPED_END_TOLERANCE_MS = 5_000L
private const val SONOS_RESET_POSITION_TOLERANCE_MS = 2_000L

internal fun shouldAdvanceSonosQueue(
    transportState: SonosTransportState?,
    wasPlayingLocally: Boolean,
    hasObservedActiveTransport: Boolean,
    reportedPositionMs: Long?,
    estimatedPositionMs: Long,
    durationMs: Long?
): Boolean {
    // A local clock reaching the end is not evidence of remote playback completion.
    if (transportState == null || transportState == SonosTransportState.Unknown) return false
    val duration = durationMs?.takeIf { it > 0L } ?: return false
    val effectivePosition = effectiveSonosProgressPosition(
        transportState = transportState,
        reportedPositionMs = reportedPositionMs,
        estimatedPositionMs = estimatedPositionMs
    )
    val reachedActiveEnd =
        effectivePosition >= (duration - SONOS_ACTIVE_END_TOLERANCE_MS).coerceAtLeast(0L)
    val reachedStoppedEnd =
        effectivePosition >= (duration - SONOS_STOPPED_END_TOLERANCE_MS).coerceAtLeast(0L)
    val activeTransportResetAtExpectedEnd =
        wasPlayingLocally &&
            transportState?.isActive == true &&
            reportedPositionMs != null &&
            reportedPositionMs <= SONOS_RESET_POSITION_TOLERANCE_MS &&
            estimatedPositionMs >= (duration - SONOS_STOPPED_END_TOLERANCE_MS).coerceAtLeast(0L)
    val stoppedAtExpectedEnd =
        transportState == SonosTransportState.Stopped &&
            hasObservedActiveTransport &&
            reachedStoppedEnd

    return (wasPlayingLocally && reachedActiveEnd) || activeTransportResetAtExpectedEnd || stoppedAtExpectedEnd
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
