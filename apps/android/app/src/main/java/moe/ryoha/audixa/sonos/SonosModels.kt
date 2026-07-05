package moe.ryoha.audixa.sonos

import java.io.File

data class SonosDevice(
    val host: String,
    val port: Int = 1400,
    val roomName: String,
    val modelName: String? = null,
    val udn: String? = null
) {
    val displayName: String =
        listOf(roomName, modelName)
            .filterNot { it.isNullOrBlank() }
            .joinToString("  ")
            .ifBlank { host }
}

data class SonosTrackMetadata(
    val id: String,
    val title: String,
    val workTitle: String?,
    val creatorLabel: String?,
    val contentType: String
)

data class ServedSonosAsset(
    val url: String,
    val file: File,
    val contentType: String
)

data class SonosTransportInfo(
    val state: String,
    val status: String,
    val speed: String
)

data class SonosPositionInfo(
    val trackDuration: String?,
    val trackUri: String?,
    val relativeTime: String?
)

enum class SonosTransportState {
    Playing,
    Transitioning,
    Paused,
    Stopped,
    Unknown;

    val isActive: Boolean
        get() = this == Playing || this == Transitioning

    companion object {
        fun from(value: String?): SonosTransportState =
            when (value?.uppercase()) {
                "PLAYING" -> Playing
                "TRANSITIONING" -> Transitioning
                "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> Paused
                "STOPPED" -> Stopped
                else -> Unknown
            }
    }
}

data class SonosPlaybackSnapshot(
    val transportState: SonosTransportState,
    val transportStatus: String,
    val trackUri: String?,
    val positionMs: Long?,
    val durationMs: Long?
)
