package com.lossydragon.modplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    private fun prefs(context: Context) =
        context.getSharedPreferences("track_notes", Context.MODE_PRIVATE)
}
