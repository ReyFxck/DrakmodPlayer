package com.lossydragon.modplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Timer
import java.util.TimerTask

internal interface LanSession : Closeable {
    val url: String
    val active: Boolean
}

internal fun privateWifiAddress(context: Context): Inet4Address {
    val cm = context.getSystemService(ConnectivityManager::class.java)
        ?: error("Network unavailable")
    return cm.allNetworks.asSequence()
        .filter {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        .flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty().asSequence() }
        .mapNotNull { it.address as? Inet4Address }
        .firstOrNull { it.isSiteLocalAddress }
        ?: error("Connect to a private Wi-Fi network first")
}

/** One explicitly selected local file, on private Wi-Fi, for one download or five minutes. */
internal class LanFileShare private constructor(
    address: Inet4Address,
    private val bytes: ByteArray,
    private val filename: String
) : LanSession {
    private val token = ByteArray(24).also(SecureRandom()::nextBytes)
        .joinToString("") { "%02x".format(it) }
    private val server = ServerSocket().apply {
        bind(InetSocketAddress(address, 0), 2)
        soTimeout = 1000
    }
    private val expiry = Timer("lan-share-expiry", true)

    @Volatile
    private var connection: Socket? = null

    @Volatile
    override var active = true
        private set

    override val url = "http://${address.hostAddress}:${server.localPort}/$token"

    init {
        val timeout = object : TimerTask() {
            override fun run() = close()
        }
        expiry.schedule(timeout, 5 * 60 * 1000L)
        Thread(::serve, "lan-file-share").apply {
            isDaemon = true
            start()
        }
    }

    private fun serve() {
        try {
            while (active) {
                val socket = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                connection = socket
                if (!active) {
                    socket.close()
                    break
                }
                try {
                    socket.use {
                        if (sendFile(it)) return
                    }
                } catch (_: Exception) {
                    // A disconnected client must not make the selected file publicly available.
                } finally {
                    connection = null
                }
            }
        } finally {
            close()
        }
    }

    private fun sendFile(socket: Socket): Boolean {
        if (!socket.inetAddress.isSiteLocalAddress) return false
        socket.soTimeout = 3000
        val input = socket.getInputStream().buffered()
        val request = readHeader(input) ?: return false
        val first = request.lineSequence().firstOrNull().orEmpty()
        val output = socket.getOutputStream().buffered()
        if (first != "GET /$token HTTP/1.1" && first != "GET /$token HTTP/1.0") {
            output.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
            output.flush()
            return false
        }
        val header = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Content-Disposition: attachment; filename=\"$filename\"\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
        return true
    }

    private fun readHeader(input: InputStream): String? {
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
        expiry.cancel()
        runCatching { server.close() }
        runCatching { connection?.close() }
    }

    companion object {
        private const val MAX_BYTES = 32 * 1024 * 1024

        fun start(context: Context, uri: Uri): LanFileShare {
            val address = privateWifiAddress(context)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_BYTES) { "File exceeds 32 MB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: error("Cannot read selected file")
            require(bytes.isNotEmpty()) { "Empty file" }
            val filename = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull().orEmpty()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .takeLast(120)
                .trim('.')
                .ifBlank { "tracker-module" }
            return LanFileShare(address, bytes, filename)
        }
    }
}
