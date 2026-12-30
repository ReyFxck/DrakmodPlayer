package com.lossydragon.modplayer.composer

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class ComposerCheckpoint(
    val name: String,
    val created: Long,
    val project: TrackerProject
)

internal data class CheckpointInfo(val id: String, val name: String, val created: Long)

internal class ComposerCheckpoints(context: Context) {
    private val directory = File(context.filesDir, "composer-checkpoints")

    private fun files() = directory.listFiles().orEmpty()
        .filter { it.name.matches(Regex("[a-f0-9-]{36}\\.json")) }
        .sortedByDescending { it.lastModified() }

    private fun file(id: String): AtomicFile {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        return AtomicFile(File(directory, "$id.json"))
    }

    fun list(): List<CheckpointInfo> = files().mapNotNull { entry ->
        runCatching {
            val snapshot = read(entry.nameWithoutExtension)
            CheckpointInfo(entry.nameWithoutExtension, snapshot.name, snapshot.created)
        }.getOrNull()
    }

    fun save(name: String, project: TrackerProject) {
        val snapshot = ComposerCheckpoint(
            name.trim().ifBlank { project.name }.take(80),
            System.currentTimeMillis(),
            project
        )
        val bytes = Json.encodeToString(snapshot).encodeToByteArray()
        require(bytes.size <= MAX_PROJECT_BYTES) { "Checkpoint is too large" }
        directory.mkdirs()
        val atomic = file(UUID.randomUUID().toString())
        val stream = atomic.startWrite()
        try {
            stream.write(bytes)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
        files().drop(8).forEach { AtomicFile(it).delete() }
    }

    private fun read(id: String): ComposerCheckpoint {
        val atomic = file(id)
        require(atomic.baseFile.length() <= MAX_PROJECT_BYTES)
        return Json.decodeFromString(atomic.readFully().decodeToString())
    }

    fun restore(id: String): TrackerProject = read(id).project

    fun delete(id: String) = file(id).delete()
}
