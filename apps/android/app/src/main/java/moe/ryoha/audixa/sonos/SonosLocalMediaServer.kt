package moe.ryoha.audixa.sonos

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SonosLocalMediaServer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val routes = ConcurrentHashMap<String, ServedSonosAsset>()
    private val random = SecureRandom()
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private val compatibleAudioDirectory: File by lazy { File(context.cacheDir, "sonos-compatible-audio") }

    fun serve(file: File, reachableFromHost: String): ServedSonosAsset {
        require(file.exists() && file.length() > 0L) { "音源ファイルが見つかりません" }
        ensureStarted()
        val servedFile = SonosAudioCompatibility.prepare(file, compatibleAudioDirectory)
        val token = randomToken()
        val contentType = contentTypeFor(servedFile)
        val encodedName = URLEncoder.encode(servedFile.name, Charsets.UTF_8.name()).replace("+", "%20")
        val localAddress = localIpv4Address(reachableFromHost)
        val port = serverSocket?.localPort ?: error("Sonos配信サーバーを開始できませんでした")
        val served = ServedSonosAsset(
            url = "http://$localAddress:$port/sonos/$token/$encodedName",
            file = servedFile,
            contentType = contentType
        )
        routes[token] = served
        Log.i(
            TAG,
            "Serving ${servedFile.name} (${servedFile.length()} bytes, $contentType) at ${served.url} for $reachableFromHost " +
                "source=${file.name} sourceBytes=${file.length()}"
        )
        return served
    }

    fun close() {
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        routes.clear()
    }

    private fun ensureStarted() {
        if (serverSocket?.isClosed == false) return
        val socket = ServerSocket(0, 20, InetAddress.getByName("0.0.0.0"))
        serverSocket = socket
        serverJob = scope.launch(Dispatchers.IO) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = 15_000
                val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val requestLine = input.readLine() ?: return
                Log.i(TAG, "HTTP ${socket.inetAddress.hostAddress}: $requestLine")
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeStatus(socket, 400, "Bad Request")
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                    val name = line.substringBefore(':', missingDelimiterValue = "").trim().lowercase()
                    val value = line.substringAfter(':', missingDelimiterValue = "").trim()
                    if (name.isNotBlank()) headers[name] = value
                }

                if (method != "GET" && method != "HEAD") {
                    writeStatus(socket, 405, "Method Not Allowed")
                    return
                }
                val asset = assetFor(path)
                if (asset == null) {
                    writeStatus(socket, 404, "Not Found")
                    return
                }
                writeFile(socket, method, asset, headers["range"])
            }
        } catch (error: Exception) {
            Log.e(TAG, "HTTP request failed from ${client.inetAddress?.hostAddress}", error)
        }
    }

    private fun assetFor(path: String): ServedSonosAsset? {
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size < 2 || segments[0] != "sonos") return null
        val token = runCatching { URLDecoder.decode(segments[1], Charsets.UTF_8.name()) }.getOrNull() ?: return null
        return routes[token]
    }

    private fun writeFile(socket: Socket, method: String, asset: ServedSonosAsset, rangeHeader: String?) {
        val fileLength = asset.file.length()
        val range = parseRange(rangeHeader, fileLength)
        val start = range?.first ?: 0L
        val end = range?.second ?: (fileLength - 1L)
        val contentLength = (end - start + 1L).coerceAtLeast(0L)
        val status = if (range == null) "200 OK" else "206 Partial Content"
        Log.i(TAG, "HTTP $status ${asset.file.name} range=${rangeHeader ?: "none"} bytes=$contentLength")
        val output = BufferedOutputStream(socket.getOutputStream())
        output.write("HTTP/1.1 $status\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write("Content-Type: ${asset.contentType}\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write("Accept-Ranges: bytes\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write("Content-Length: $contentLength\r\n".toByteArray(Charsets.ISO_8859_1))
        if (range != null) {
            output.write("Content-Range: bytes $start-$end/$fileLength\r\n".toByteArray(Charsets.ISO_8859_1))
        }
        output.write("Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        if (method != "HEAD") {
            var sentBytes = 0L
            BufferedInputStream(asset.file.inputStream()).use { fileInput ->
                fileInput.skipFully(start)
                val buffer = ByteArray(128 * 1024)
                var remaining = contentLength
                while (remaining > 0L) {
                    val read = fileInput.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                    sentBytes += read
                }
            }
            Log.i(TAG, "HTTP sent ${asset.file.name} range=$start-$end sent=$sentBytes expected=$contentLength")
        }
        output.flush()
    }

    private fun writeStatus(socket: Socket, code: Int, reason: String) {
        val bytes = "HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        socket.getOutputStream().use { output -> output.write(bytes) }
    }

    private fun parseRange(value: String?, fileLength: Long): Pair<Long, Long>? {
        if (value == null || !value.startsWith("bytes=", ignoreCase = true) || fileLength <= 0L) return null
        val range = value.substringAfter('=').substringBefore(',').trim()
        val startText = range.substringBefore('-', missingDelimiterValue = "")
        val endText = range.substringAfter('-', missingDelimiterValue = "")
        val start = startText.toLongOrNull()
        val end = endText.toLongOrNull()
        val parsed = when {
            start != null -> start.coerceIn(0L, fileLength - 1L) to (end ?: fileLength - 1L).coerceIn(0L, fileLength - 1L)
            end != null -> (fileLength - end).coerceIn(0L, fileLength - 1L) to fileLength - 1L
            else -> null
        }
        return parsed?.takeIf { it.first <= it.second }
    }

    private fun randomToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun localIpv4Address(reachableFromHost: String): String {
        routeAddressFor(reachableFromHost)?.let { return it }
        sameSubnetAddressFor(reachableFromHost)?.let { return it }
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = connectivityManager?.activeNetwork
        val linkAddresses = network?.let { connectivityManager.getLinkProperties(it)?.linkAddresses }.orEmpty()
        linkAddresses.firstUsableIpv4()?.let { return it.hostAddress ?: it.hostName }

        NetworkInterface.getNetworkInterfaces().asList().forEach { networkInterface ->
            if (!networkInterface.isUp || networkInterface.isLoopback) return@forEach
            networkInterface.inetAddresses.asList()
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.let { return it.hostAddress ?: it.hostName }
        }
        error("Sonosへ配信できるローカルIPアドレスが見つかりません")
    }

    private fun sameSubnetAddressFor(host: String): String? {
        val subnetPrefix = host.substringBeforeLast('.', missingDelimiterValue = "")
            .takeIf { it.count { character -> character == '.' } == 2 }
            ?.let { "$it." }
            ?: return null
        return NetworkInterface.getNetworkInterfaces().asList().firstNotNullOfOrNull { networkInterface ->
            if (!networkInterface.isUp || networkInterface.isLoopback) return@firstNotNullOfOrNull null
            networkInterface.inetAddresses.asList()
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.startsWith(subnetPrefix) == true }
                ?.hostAddress
        }
    }

    private fun routeAddressFor(host: String): String? =
        runCatching {
            DatagramSocket().use { socket ->
                socket.connect(InetSocketAddress(host, 1400))
                (socket.localAddress as? Inet4Address)
                    ?.takeIf { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                    ?.hostAddress
            }
        }.onFailure { Log.w(TAG, "Could not resolve local route address for $host", it) }.getOrNull()

    private companion object {
        const val TAG = "AudixaSonos"
    }
}

private fun List<LinkAddress>.firstUsableIpv4(): InetAddress? =
    firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address

private fun <T> java.util.Enumeration<T>.asList(): List<T> =
    generateSequence { if (hasMoreElements()) nextElement() else null }.toList()

private fun BufferedInputStream.skipFully(byteCount: Long) {
    var remaining = byteCount
    while (remaining > 0L) {
        val skipped = skip(remaining)
        if (skipped <= 0L) {
            if (read() < 0) return
            remaining -= 1L
        } else {
            remaining -= skipped
        }
    }
}

private fun contentTypeFor(file: File): String =
    when (file.extension.lowercase()) {
        "flac" -> "audio/flac"
        "alac" -> "audio/alac"
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "aiff", "aif" -> "audio/aiff"
        "ogg", "oga" -> "audio/ogg"
        else -> "application/octet-stream"
    }
