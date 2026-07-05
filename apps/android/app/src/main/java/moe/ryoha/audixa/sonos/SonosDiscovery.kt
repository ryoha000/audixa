package moe.ryoha.audixa.sonos

import android.content.Context
import android.net.wifi.WifiManager
import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SonosDiscovery(private val context: Context) {
    suspend fun discover(timeoutMs: Int = 4_000): List<SonosDevice> = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("audixa-sonos-discovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            discoverWithSsdp(timeoutMs)
        } finally {
            runCatching { multicastLock?.release() }
        }
    }

    private fun discoverWithSsdp(timeoutMs: Int): List<SonosDevice> {
        val message = listOf(
            "M-SEARCH * HTTP/1.1",
            "HOST: 239.255.255.250:1900",
            "MAN: \"ssdp:discover\"",
            "MX: 1",
            "ST: urn:schemas-upnp-org:device:ZonePlayer:1",
            "",
            ""
        ).joinToString("\r\n").toByteArray(Charsets.UTF_8)

        val socket = DatagramSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(0))
            soTimeout = 500
        }
        val devices = linkedMapOf<String, SonosDevice>()
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            listOf("239.255.255.250", "255.255.255.255").forEach { address ->
                runCatching {
                    socket.send(DatagramPacket(message, message.size, InetAddress.getByName(address), 1900))
                }
            }

            val buffer = ByteArray(8 * 1024)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                val received = runCatching {
                    socket.receive(packet)
                    true
                }.getOrDefault(false)
                if (!received) continue

                val response = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val location = response.headerValue("location")
                val server = response.headerValue("server").orEmpty()
                val host = packet.address.hostAddress ?: continue
                if (location == null && !server.contains("Sonos", ignoreCase = true)) continue
                if (host in devices) continue

                devices[host] = describeDevice(host, location) ?: SonosDevice(
                    host = host,
                    roomName = "Sonos $host"
                )
            }
        } finally {
            socket.close()
        }
        return devices.values.sortedBy { it.roomName.lowercase() }
    }

    private fun describeDevice(host: String, location: String?): SonosDevice? {
        val descriptionUrl = location ?: "http://$host:1400/xml/device_description.xml"
        val connection = (URL(descriptionUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 1_500
            readTimeout = 2_500
            setRequestProperty("Accept", "text/xml, application/xml")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readBytes() }
            val document = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(ByteArrayInputStream(bytes))
            SonosDevice(
                host = host,
                roomName = document.textFor("roomName")
                    ?: document.textFor("friendlyName")
                    ?: "Sonos $host",
                modelName = document.textFor("modelName"),
                udn = document.textFor("UDN")
            )
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

private fun String.headerValue(name: String): String? {
    val prefix = "$name:"
    return lineSequence()
        .firstOrNull { it.startsWith(prefix, ignoreCase = true) }
        ?.substringAfter(':')
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private fun org.w3c.dom.Document.textFor(tagName: String): String? =
    getElementsByTagName(tagName)
        .takeIf { it.length > 0 }
        ?.item(0)
        ?.textContent
        ?.trim()
        ?.takeIf { it.isNotBlank() }
