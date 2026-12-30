package com.lossydragon.modplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
data class TrackDecorationBackup(
    val notes: Map<String, String> = emptyMap(),
    val covers: Map<String, String> = emptyMap()
) {
    internal fun validate() {
        val hash = Regex("[a-f0-9]{64}")
        require(notes.size <= 2000 && covers.size <= 2000)
        require(notes.all { (key, value) -> hash.matches(key) && value.length <= 4096 })
        require(covers.all { (key, value) -> hash.matches(key) && value.length <= 1_398_104 })
        require(covers.values.sumOf { it.length.toLong() } <= 8L * 1024 * 1024) {
            "Cover backup is too large"
        }
    }
}

/** Local artwork and notes, identified by a module's stable URI, never written into the module. */
internal object TrackDecorations {
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    private fun key(path: String): String = MessageDigest.getInstance("SHA-256")
        .digest(path.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun file(context: Context, path: String) =
        File(File(context.filesDir, "track_covers"), "${key(path)}.png")

    fun cover(context: Context, path: String): ByteArray? = runCatching {
        val image = AtomicFile(file(context, path))
        image.openRead().use { input ->
            val bytes = input.readNBytesCompat(1024 * 1024 + 1)
            bytes.takeIf { it.isNotEmpty() && it.size <= 1024 * 1024 }
        }
    }.getOrNull()

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            if (count > 0) output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun setCover(context: Context, path: String, uri: Uri) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image" }
        require(bounds.outWidth <= 32_768 && bounds.outHeight <= 32_768) { "Image too large" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 640) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use {
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeStream(it, null, options)
        } ?: error("Cannot read image")
        try {
            val ratio = 320f / maxOf(bitmap.width, bitmap.height)
            val scaled = if (ratio < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * ratio).toInt().coerceAtLeast(1),
                    (bitmap.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            try {
                val destination = file(context, path)
                destination.parentFile?.mkdirs()
                val atomic = AtomicFile(destination)
                val stream = atomic.startWrite()
                try {
                    check(scaled.compress(Bitmap.CompressFormat.PNG, 100, stream))
                    atomic.finishWrite(stream)
                } catch (e: Exception) {
                    atomic.failWrite(stream)
                    throw e
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } finally {
            bitmap.recycle()
        }
        changes.update { it + 1 }
    }

    fun clearCover(context: Context, path: String) {
        AtomicFile(file(context, path)).delete()
        changes.update { it + 1 }
    }

    fun notes(context: Context, path: String): String =
        prefs(context).getString(key(path), "").orEmpty()

    fun saveNotes(context: Context, path: String, notes: String) {
        prefs(context).edit().putString(key(path), notes.take(4096)).apply()
    }

    fun backup(context: Context): TrackDecorationBackup {
        val notes = prefs(context).all.mapNotNull { (key, value) ->
            (value as? String)?.let { key to it }
        }.toMap()
        val covers = mutableMapOf<String, String>()
        var size = 0L
        File(context.filesDir, "track_covers").listFiles().orEmpty().forEach { image ->
            if (image.name.matches(Regex("[a-f0-9]{64}\\.png"))) {
                require(image.length() <= 1024 * 1024) { "Invalid cover" }
                val value = Base64.encodeToString(image.readBytes(), Base64.NO_WRAP)
                size += value.length
                require(size <= 8L * 1024 * 1024) { "Cover backup exceeds 8 MiB" }
                covers[image.nameWithoutExtension] = value
            }
        }
        return TrackDecorationBackup(notes, covers).also { it.validate() }
    }

    fun validateImages(backup: TrackDecorationBackup) {
        backup.validate()
        for (encoded in backup.covers.values) {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            require(
                options.outMimeType == "image/png" &&
                    options.outWidth in 1..320 && options.outHeight in 1..320
            ) { "Invalid cover image" }
        }
    }

    fun restore(context: Context, backup: TrackDecorationBackup) {
        validateImages(backup)
        val directory = File(context.filesDir, "track_covers").apply { mkdirs() }
        for ((key, encoded) in backup.covers) {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val target = File(directory, "$key.png")
            if (!target.exists()) {
                val atomic = AtomicFile(target)
                val stream = atomic.startWrite()
                try {
                    stream.write(bytes)
                    atomic.finishWrite(stream)
                } catch (e: Exception) {
                    atomic.failWrite(stream)
                    throw e
                }
            }
        }
        val store = prefs(context)
        val edit = store.edit()
        backup.notes.forEach { (key, value) ->
            if (!store.contains(key)) edit.putString(key, value)
        }
        edit.apply()
        changes.update { it + 1 }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("track_notes", Context.MODE_PRIVATE)
}
