package com.lossydragon.modplayer.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.lossydragon.modplayer.player.renderModuleWav
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Timer
import java.util.TimerTask
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A temporary browser audio library of explicitly selected local modules, never the whole disk. */
internal class LanAudioLibrary private constructor(
    address: Inet4Address,
    private val tracks: List<Pair<String, File>>
) : LanSession {
    private val token = ByteArray(24).also(SecureRandom()::nextBytes)
        .joinToString("") { "%02x".format(it) }
    private val server = ServerSocket().apply {
        bind(InetSocketAddress(address, 0), 4)
        soTimeout = 1000
    }
    private val timer = Timer("lan-audio-expiry", true)

    @Volatile
    private var connection: Socket? = null

    @Volatile
    override var active = true
        private set

    override val url = "http://${address.hostAddress}:${server.localPort}/$token/"

    init {
        val expire = object : TimerTask() {
            override fun run() = close()
        }
        timer.schedule(expire, 10 * 60 * 1000L)
        Thread(::serve, "lan-audio-library").apply {
            isDaemon = true
            start()
        }
    }

    private fun serve() {
        try {
            while (active) {
                val client = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                connection = client
                try {
                    client.use { if (active) respond(it) }
                } catch (_: IOException) {
                    // Client may seek, close or switch tracks at any time.
                } finally {
                    connection = null
                }
            }
        } finally {
            close()
        }
    }

    private fun respond(client: Socket) {
        if (!client.inetAddress.isSiteLocalAddress) return
        client.soTimeout = 3000
        val input = client.getInputStream().buffered()
        val request = readHeaders(input)?.lines() ?: return
        val parts = request.firstOrNull()?.split(' ') ?: return
        if (parts.size != 3 || parts[0] !in setOf("GET", "HEAD")) return
        val output = client.getOutputStream().buffered()
        val head = parts[0] == "HEAD"
        val prefix = "/$token/"
        val path = parts[1]
        if (path == prefix) {
            val html = buildString {
                append("<!doctype html><meta name=viewport content='width=device-width'>")
                append("<title>Drakmod local library</title><h1>Drakmod local library</h1>")
                tracks.forEachIndexed { index, (name, _) ->
                    append("<p>$name</p>")
                    append("<audio controls preload='none' src='$prefix$index'></audio>")
                }
            }.encodeToByteArray()
            val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${html.size}\r\nCache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            output.write(header.toByteArray())
            if (!head) output.write(html)
            output.flush()
            return
        }
        val index = path.takeIf { it.startsWith(prefix) }
            ?.removePrefix(prefix)?.toIntOrNull()
        val track = index?.let { tracks.getOrNull(it)?.second }
        if (track == null) {
            output.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
            output.flush()
            return
        }
        val size = track.length()
        val rangeHeader = request.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
        val range = audioRange(rangeHeader?.substringAfter(':')?.trim(), size)
        if (range == null) {
            val header = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                "Content-Range: bytes */$size\r\nConnection: close\r\n\r\n"
            output.write(header.toByteArray())
            output.flush()
            return
        }
        val partial = rangeHeader != null
        val length = range.last - range.first + 1
        val header = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: audio/wav\r\nAccept-Ranges: bytes\r\n")
            append("Content-Length: $length\r\n")
            if (partial) append("Content-Range: bytes ${range.first}-${range.last}/$size\r\n")
            append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (!head) {
            RandomAccessFile(track, "r").use { source ->
                source.seek(range.first)
                val buffer = ByteArray(32 * 1024)
                var remaining = length
                while (active && remaining > 0) {
                    val requested = minOf(remaining, buffer.size.toLong()).toInt()
                    val count = source.read(buffer, 0, requested)
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    remaining -= count
                }
            }
        }
        output.flush()
    }

    private fun readHeaders(input: InputStream): String? {
        val output = ByteArrayOutputStream()
        var last = 0
        repeat(8192) {
            val next = input.read()
            if (next < 0) return null
            output.write(next)
            last = (last shl 8) or next
            if (last == 0x0d0a0d0a) return output.toString("US-ASCII")
        }
        return null
    }

    override fun close() {
        active = false
        timer.cancel()
        runCatching { server.close() }
        runCatching { connection?.close() }
        tracks.forEach { (_, file) -> file.delete() }
    }

    companion object {
        suspend fun start(context: Context, uris: List<Uri>): LanAudioLibrary {
            require(uris.size in 1..6) { "Select up to six local modules" }
            val address = privateWifiAddress(context)
            val tracks = mutableListOf<Pair<String, File>>()
            try {
                var total = 0L
                for ((index, uri) in uris.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val file = File.createTempFile("lan-audio-", ".wav", context.cacheDir)
                    val name = runCatching {
                        context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null
                        )?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull().orEmpty()
                        .replace(Regex("[^A-Za-z0-9 ._-]"), "_").take(100)
                        .ifBlank { "Track ${index + 1}" }
                    tracks.add(name to file)
                    renderModuleWav(context, uri, file)
                    total += file.length()
                    require(total <= 160L * 1024 * 1024) { "Audio library exceeds 160 MiB" }
                }
                currentCoroutineContext().ensureActive()
                return LanAudioLibrary(address, tracks.toList())
            } catch (e: Exception) {
                tracks.forEach { (_, file) -> file.delete() }
                throw e
            }
        }
    }
}

/** A single inclusive HTTP byte range; reject multiple, overflowed and invalid ranges. */
internal fun audioRange(header: String?, size: Long): LongRange? {
    if (size <= 0) return null
    if (header == null) return 0L until size
    if (!header.startsWith("bytes=") || ',' in header) return null
    val bounds = header.removePrefix("bytes=").split('-')
    if (bounds.size != 2) return null
    if (bounds[0].isEmpty()) {
        val suffix = bounds[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (size - suffix.coerceAtMost(size)) until size
    }
    val start = bounds[0].toLongOrNull()?.takeIf { it in 0 until size } ?: return null
    val end = if (bounds[1].isEmpty()) {
        size - 1
    } else {
        bounds[1].toLongOrNull()?.coerceAtMost(size - 1) ?: return null
    }
    return (start..end).takeIf { start <= end }
}
