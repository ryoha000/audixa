package moe.ryoha.audixa.sonos

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SonosController {
    suspend fun resolveCoordinator(device: SonosDevice): SonosDevice = withContext(Dispatchers.IO) {
        val response = soap(
            device = device,
            service = "ZoneGroupTopology",
            controlPath = "/ZoneGroupTopology/Control",
            action = "GetZoneGroupState",
            parameters = emptyMap()
        )
        val groupState = response.tagText("ZoneGroupState")?.unescapeXmlEntities() ?: return@withContext device
        val selectedUdn = device.udn?.removePrefix("uuid:")
        val selectedLocation = "http://${device.host}:${device.port}/xml/device_description.xml"
        val group = groupState.findZoneGroupFor(selectedUdn, selectedLocation) ?: return@withContext device
        val coordinatorId = group.attribute("Coordinator") ?: return@withContext device
        val coordinator = group.findZoneGroupMember(coordinatorId) ?: return@withContext device
        val location = coordinator.attribute("Location") ?: return@withContext device
        val host = runCatching { URL(location).host }.getOrNull() ?: return@withContext device
        val port = runCatching { URL(location).port.takeIf { it > 0 } ?: 1400 }.getOrDefault(1400)
        val resolved = SonosDevice(
            host = host,
            port = port,
            roomName = coordinator.attribute("ZoneName") ?: device.roomName,
            modelName = device.modelName,
            udn = "uuid:$coordinatorId"
        )
        if (resolved.host != device.host) {
            Log.i(TAG, "Resolved Sonos coordinator ${device.displayName} (${device.host}) -> ${resolved.displayName} (${resolved.host})")
        }
        resolved
    }

    suspend fun playUri(device: SonosDevice, uri: String, metadata: SonosTrackMetadata) = withContext(Dispatchers.IO) {
        Log.i(TAG, "Set Sonos transport URI $uri (${metadata.contentType})")
        val metadataXml = didlLiteMetadata(uri, metadata)
        runCatching {
            setTransportUri(device, uri, metadataXml)
        }.recoverCatching { error ->
            Log.w(TAG, "SetAVTransportURI with metadata failed; retrying without metadata", error)
            setTransportUri(device, uri, "")
        }.getOrThrow()
        soap(
            device = device,
            service = "AVTransport",
            controlPath = "/MediaRenderer/AVTransport/Control",
            action = "Play",
            parameters = mapOf("InstanceID" to "0", "Speed" to "1")
        )
        waitForPlaybackStart(device, uri)
    }

    suspend fun play(device: SonosDevice) = withContext(Dispatchers.IO) {
        avTransport(device, "Play", mapOf("InstanceID" to "0", "Speed" to "1"))
    }

    suspend fun pause(device: SonosDevice) = withContext(Dispatchers.IO) {
        avTransport(device, "Pause", mapOf("InstanceID" to "0"))
    }

    suspend fun stop(device: SonosDevice) = withContext(Dispatchers.IO) {
        avTransport(device, "Stop", mapOf("InstanceID" to "0"))
    }

    suspend fun seekTo(device: SonosDevice, positionMs: Long) = withContext(Dispatchers.IO) {
        avTransport(
            device,
            "Seek",
            mapOf(
                "InstanceID" to "0",
                "Unit" to "REL_TIME",
                "Target" to positionMs.toSonosTime()
            )
        )
    }

    suspend fun seekRelative(device: SonosDevice, deltaMs: Long) = withContext(Dispatchers.IO) {
        val sign = if (deltaMs < 0) "-" else "+"
        avTransport(
            device,
            "Seek",
            mapOf(
                "InstanceID" to "0",
                "Unit" to "TIME_DELTA",
                "Target" to sign + kotlin.math.abs(deltaMs).toSonosTime()
            )
        )
    }

    suspend fun getTransportInfo(device: SonosDevice): SonosTransportInfo = withContext(Dispatchers.IO) {
        val response = avTransport(device, "GetTransportInfo", mapOf("InstanceID" to "0"))
        SonosTransportInfo(
            state = response.tagText("CurrentTransportState").orEmpty(),
            status = response.tagText("CurrentTransportStatus").orEmpty(),
            speed = response.tagText("CurrentSpeed").orEmpty()
        )
    }

    suspend fun getPositionInfo(device: SonosDevice): SonosPositionInfo = withContext(Dispatchers.IO) {
        val response = avTransport(device, "GetPositionInfo", mapOf("InstanceID" to "0"))
        SonosPositionInfo(
            trackDuration = response.tagText("TrackDuration"),
            trackUri = response.tagText("TrackURI")?.unescapeXmlEntities(),
            relativeTime = response.tagText("RelTime")
        )
    }

    suspend fun getPlaybackSnapshot(device: SonosDevice): SonosPlaybackSnapshot = withContext(Dispatchers.IO) {
        val transportInfo = getTransportInfo(device)
        val transportState = SonosTransportState.from(transportInfo.state)
        check(transportState != SonosTransportState.Unknown) {
            "Sonosの再生状態を確認できません: ${device.host} state=${transportInfo.state}"
        }
        val positionInfo = getPositionInfo(device)
        SonosPlaybackSnapshot(
            transportState = transportState,
            transportStatus = transportInfo.status,
            trackUri = positionInfo.trackUri,
            positionMs = positionInfo.relativeTime.toSonosTimeMillisOrNull(),
            durationMs = positionInfo.trackDuration.toSonosTimeMillisOrNull()
        )
    }

    suspend fun getVolume(device: SonosDevice): Int = withContext(Dispatchers.IO) {
        val response = soap(
            device = device,
            service = "RenderingControl",
            controlPath = "/MediaRenderer/RenderingControl/Control",
            action = "GetVolume",
            parameters = mapOf("InstanceID" to "0", "Channel" to "Master")
        )
        response.tagText("CurrentVolume")?.toIntOrNull()?.coerceIn(0, 100) ?: 50
    }

    suspend fun setVolume(device: SonosDevice, volume: Int) = withContext(Dispatchers.IO) {
        soap(
            device = device,
            service = "RenderingControl",
            controlPath = "/MediaRenderer/RenderingControl/Control",
            action = "SetVolume",
            parameters = mapOf(
                "InstanceID" to "0",
                "Channel" to "Master",
                "DesiredVolume" to volume.coerceIn(0, 100).toString()
            )
        )
    }

    private fun avTransport(device: SonosDevice, action: String, parameters: Map<String, String>): String =
        soap(device, "AVTransport", "/MediaRenderer/AVTransport/Control", action, parameters)

    private fun setTransportUri(device: SonosDevice, uri: String, metadata: String): String =
        avTransport(
            device = device,
            action = "SetAVTransportURI",
            parameters = mapOf(
                "InstanceID" to "0",
                "CurrentURI" to uri,
                "CurrentURIMetaData" to metadata
            )
        )

    private suspend fun waitForPlaybackStart(device: SonosDevice, expectedUri: String) {
        var lastTransportInfo: SonosTransportInfo? = null
        var lastPositionInfo: SonosPositionInfo? = null
        repeat(10) { attempt ->
            val transportInfo = getTransportInfo(device)
            lastTransportInfo = transportInfo
            val transportState = SonosTransportState.from(transportInfo.state)
            val positionInfo = runCatching { getPositionInfo(device) }
                .onFailure { Log.w(TAG, "Could not read position after Play", it) }
                .getOrNull()
            if (positionInfo != null) lastPositionInfo = positionInfo
            Log.i(
                TAG,
                "After Play transport state=${transportInfo.state} status=${transportInfo.status} speed=${transportInfo.speed} " +
                    "uriMatches=${positionInfo?.trackUri == expectedUri} rel=${positionInfo?.relativeTime} duration=${positionInfo?.trackDuration}"
            )
            if (transportState == SonosTransportState.Playing) return
            if (attempt < 9) delay(500)
        }
        val transportInfo = lastTransportInfo
        val positionInfo = lastPositionInfo
        error(
            "Sonosが音源を開始できませんでした: " +
                "state=${transportInfo?.state ?: "unknown"} " +
                "status=${transportInfo?.status ?: "unknown"} " +
                "uriMatches=${positionInfo?.trackUri == expectedUri}"
        )
    }

    private fun soap(
        device: SonosDevice,
        service: String,
        controlPath: String,
        action: String,
        parameters: Map<String, String>
    ): String {
        Log.i(TAG, "SOAP $service.$action -> ${device.displayName} (${device.host}:${device.port})")
        val connection = URL("http://${device.host}:${device.port}$controlPath")
            .openConnection() as HttpURLConnection
        val body = soapEnvelope(service, action, parameters)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 3_000
            connection.readTimeout = 5_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=utf-8")
            connection.setRequestProperty("SOAPAction", "\"urn:schemas-upnp-org:service:$service:1#$action\"")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val responseText = (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (connection.responseCode !in 200..299) {
                error("Sonos $action failed on ${device.roomName} (${device.host}): HTTP ${connection.responseCode}: ${responseText.sonosFaultMessage()}")
            }
            return responseText
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "AudixaSonos"
    }
}

private fun soapEnvelope(service: String, action: String, parameters: Map<String, String>): String {
    val parameterXml = parameters.entries.joinToString("") { (name, value) ->
        "<$name>${value.escapeXml()}</$name>"
    }
    return """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
          <s:Body>
            <u:$action xmlns:u="urn:schemas-upnp-org:service:$service:1">$parameterXml</u:$action>
          </s:Body>
        </s:Envelope>
    """.trimIndent()
}

private fun didlLiteMetadata(uri: String, metadata: SonosTrackMetadata): String {
    val title = metadata.title.escapeXml()
    val creator = metadata.creatorLabel.orEmpty().escapeXml()
    val workTitle = metadata.workTitle.orEmpty().escapeXml()
    val escapedUri = uri.escapeXml()
    return """
        <DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">
          <item id="-1" parentID="-1" restricted="true">
            <dc:title>$title</dc:title>
            <dc:creator>$creator</dc:creator>
            <upnp:artist>$creator</upnp:artist>
            <upnp:album>$workTitle</upnp:album>
            <res protocolInfo="http-get:*:${metadata.contentType.escapeXml()}:*">$escapedUri</res>
            <upnp:class>object.item.audioItem.musicTrack</upnp:class>
            <desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">RINCON_AssociatedZPUDN</desc>
          </item>
        </DIDL-Lite>
    """.trimIndent()
}

private fun String.escapeXml(): String =
    replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

private fun Long.toSonosTime(): String {
    val totalSeconds = (this / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return "${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

private fun String?.toSonosTimeMillisOrNull(): Long? {
    val value = this?.takeUnless { it.equals("NOT_IMPLEMENTED", ignoreCase = true) } ?: return null
    val parts = value.split(':')
    if (parts.size != 3) return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = parts[2].substringBefore('.').toLongOrNull() ?: return null
    return ((hours * 3_600L) + (minutes * 60L) + seconds) * 1_000L
}

private fun String.tagText(tagName: String): String? {
    val regex = Regex("<(?:\\w+:)?$tagName(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?$tagName>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    return regex.find(this)?.groupValues?.getOrNull(1)
}

private fun String.sonosFaultMessage(): String =
    tagText("errorCode")
        ?.let { "UPnP $it" }
        ?: tagText("faultstring")
        ?: take(300)

private fun String.unescapeXmlEntities(): String =
    replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

private fun String.findZoneGroupFor(selectedUdn: String?, selectedLocation: String): String? {
    val groups = Regex("<ZoneGroup\\b[^>]*>.*?</ZoneGroup>", RegexOption.DOT_MATCHES_ALL)
        .findAll(this)
        .map { it.value }
    return groups.firstOrNull { group ->
        selectedUdn?.let { group.contains("UUID=\"$it\"") } == true ||
            group.contains("Location=\"$selectedLocation\"", ignoreCase = true)
    }
}

private fun String.findZoneGroupMember(uuid: String): String? {
    val memberRegex = Regex("<ZoneGroupMember\\b[^>]*UUID=\"${Regex.escape(uuid)}\"[^>]*/?>", RegexOption.DOT_MATCHES_ALL)
    return memberRegex.find(this)?.value
}

private fun String.attribute(name: String): String? {
    val regex = Regex("\\b${Regex.escape(name)}=\"([^\"]*)\"")
    return regex.find(this)?.groupValues?.getOrNull(1)?.unescapeXmlEntities()
}
