package com.lossydragon.modplayer.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.lossydragon.renderer.Player
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class AudioExportFormat { WAV, FLAC }

data class AudioExportState(val busy: Boolean = false, val result: Boolean? = null)

/** Offline rendering never mutates the currently playing decoder or its queue. */
internal suspend fun exportModuleAudio(
    context: Context,
    input: Uri,
    output: Uri,
    format: AudioExportFormat
) = withContext(Dispatchers.IO) {
    val source = File.createTempFile("player-audio-", ".wav", context.cacheDir)
    var encoded: File? = null
    try {
        val resolver = context.contentResolver
        val module = resolver.openFileDescriptor(input, "r") ?: error("Module cannot be opened")
        module.use { src ->
            ParcelFileDescriptor.open(
                source,
                ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
            ).use { dst ->
                require(Player.renderWavFd(src.detachFd(), dst.detachFd())) { "WAV render failed" }
            }
        }
        ensureActive()
        val result = if (format == AudioExportFormat.FLAC) {
            val target = File.createTempFile("player-audio-", ".flac", context.cacheDir)
            encoded = target
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                ParcelFileDescriptor.open(
                    target,
                    ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
                ).use { dst ->
                    require(Player.encodeFlacFd(src.detachFd(), dst.detachFd())) {
                        "FLAC encode failed"
                    }
                }
            }
            target
        } else {
            source
        }
        ensureActive()
        val sink = resolver.openOutputStream(output, "wt") ?: error("Destination cannot be opened")
        sink.use { dest ->
            result.inputStream().use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val read = stream.read(buffer)
                    if (read < 0) break
                    dest.write(buffer, 0, read)
                }
            }
        }
    } finally {
        encoded?.delete()
        source.delete()
    }
}
