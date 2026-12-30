package com.lossydragon.modplayer.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.lossydragon.renderer.Player
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class AudioExportFormat { WAV, FLAC, STEMS }

data class AudioExportState(val busy: Boolean = false, val result: Boolean? = null)

/** Offline rendering never mutates the currently playing decoder or its queue. */
internal suspend fun exportModuleAudio(
    context: Context,
    input: Uri,
    output: Uri,
    format: AudioExportFormat,
    channelCount: Int = 0
) = withContext(Dispatchers.IO) {
    if (format == AudioExportFormat.STEMS) {
        exportStems(context, input, output, channelCount)
        return@withContext
    }
    val source = File.createTempFile("player-audio-", ".wav", context.cacheDir)
    var encoded: File? = null
    try {
        val resolver = context.contentResolver
        renderModuleWav(context, input, source)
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

/** The native render owns both detached descriptors and never touches the live decoder. */
internal fun renderModuleWav(context: Context, input: Uri, target: File, solo: Int = -1) {
    val module = context.contentResolver.openFileDescriptor(input, "r")
        ?: error("Module cannot be opened")
    module.use { src ->
        ParcelFileDescriptor.open(
            target,
            ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
        ).use { dst ->
            require(Player.renderWavFd(src.detachFd(), dst.detachFd(), solo)) {
                "WAV render failed"
            }
        }
    }
}

internal suspend fun analyseModule(
    context: Context,
    input: Uri,
    solo: Int = -1
): WavAnalysis = withContext(Dispatchers.IO) {
    val source = File.createTempFile("player-analysis-", ".wav", context.cacheDir)
    try {
        renderModuleWav(context, input, source, solo)
        analyseWav(source) { ensureActive() }
    } finally {
        source.delete()
    }
}

/** Export each channel using the same independent renderer and one WAV temp at a time.
 * Finish the bounded archive before writing the user's destination. */
private suspend fun exportStems(
    context: Context,
    input: Uri,
    output: Uri,
    channelCount: Int
) = withContext(Dispatchers.IO) {
    require(channelCount in 1..64)
    val source = File.createTempFile("player-stem-", ".wav", context.cacheDir)
    val archive = File.createTempFile("player-stems-", ".zip", context.cacheDir)
    try {
        var total = 0L
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            zip.setLevel(1)
            for (channel in 0 until channelCount) {
                ensureActive()
                renderModuleWav(context, input, source, channel)
                total += source.length()
                require(total <= 512L * 1024 * 1024) { "Stem export exceeds 512 MiB" }
                zip.putNextEntry(
                    ZipEntry("channel-${(channel + 1).toString().padStart(2, '0')}.wav")
                )
                copyAudioFile(source, zip) { ensureActive() }
                zip.closeEntry()
            }
        }
        ensureActive()
        val sink = context.contentResolver.openOutputStream(output, "wt")
            ?: error("Destination cannot be opened")
        sink.use { copyAudioFile(archive, it) { ensureActive() } }
    } finally {
        source.delete()
        archive.delete()
    }
}

private fun copyAudioFile(file: File, output: OutputStream, checkCancelled: () -> Unit) {
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }
}
