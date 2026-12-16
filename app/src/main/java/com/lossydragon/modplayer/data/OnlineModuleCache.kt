package com.lossydragon.modplayer.data

import android.net.Uri
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.model.Module
import com.lossydragon.renderer.model.ModInfo
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Native playback from a private cache, never asking for SAF permission to listen. */
class OnlineModuleCache(
    private val client: HttpClient,
    private val saf: SafDataSource,
    cacheDir: File
) {
    private val directory = File(cacheDir, "online-modules")
    private val lock = Mutex()

    suspend fun prepare(
        module: Module,
        protectedPaths: () -> Set<String>
    ): ModuleEntity = withContext(Dispatchers.IO) {
        lock.withLock {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create audio cache" }
            directory.listFiles().orEmpty().filter { it.name.endsWith(".part") }
                .forEach { it.delete() }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(module.downloadUrl.encodeToByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            val extension = module.format.lowercase().takeIf {
                it.matches(Regex("[a-z0-9]{1,8}"))
            } ?: "module"
            val file = File(directory, "$digest.$extension")
            val info = ModInfo()
            if (!file.isFile || file.length() !in 1..MAX_TRACK_BYTES ||
                !saf.testModule(Uri.fromFile(file), info)
            ) {
                val pending = File(directory, "$digest.part")
                try {
                    download(module, pending)
                    val pendingUri = Uri.fromFile(pending)
                    require(saf.testModule(pendingUri, info)) {
                        val prefix = pending.inputStream().use { input ->
                            val buffer = ByteArray(64)
                            val count = input.read(buffer).coerceAtLeast(0)
                            buffer.copyOf(count)
                        }
                        unsupportedModuleMessage(module.downloadFilename, prefix)
                    }
                    check(pending.renameTo(file)) { "Cannot save audio cache" }
                } finally {
                    pending.delete()
                }
            }
            file.setLastModified(System.currentTimeMillis())
            val uri = Uri.fromFile(file).toString()
            trim(protectedPaths() + uri)
            ModuleEntity(
                filename = module.downloadFilename,
                fileExtension = extension,
                filePath = uri,
                fileSize = file.length(),
                isValidModule = true,
                moduleName = info.name.trim().ifBlank { module.songtitle },
                moduleType = info.type.trim().ifBlank { module.format },
            )
        }
    }

    private suspend fun download(module: Module, destination: File) {
        client.withModuleResponse(
            module.downloadUrl,
            requestTimeout = 120_000,
            socketTimeout = 60_000,
        ) { response ->
            require((response.contentLength() ?: 0L) <= MAX_TRACK_BYTES) { "Module is too large" }
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            var size = 0L
            destination.outputStream().buffered().use { out ->
                while (!channel.isClosedForRead) {
                    currentCoroutineContext().ensureActive()
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read < 0) break
                    if (read == 0) continue
                    size += read
                    require(size <= MAX_TRACK_BYTES) { "Module is too large" }
                    out.write(buffer, 0, read)
                }
            }
            require(size > 0) { "The download server returned an empty file" }
        }
    }

    private fun trim(protected: Set<String>) {
        val files = directory.listFiles().orEmpty().filter {
            it.isFile && !it.name.endsWith(".part")
        }
        var total = files.sumOf { it.length() }
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_CACHE_BYTES) break
            if (Uri.fromFile(file).toString() in protected) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private companion object {
        const val MAX_TRACK_BYTES = 20L * 1024 * 1024
        const val MAX_CACHE_BYTES = 160L * 1024 * 1024
    }
}
