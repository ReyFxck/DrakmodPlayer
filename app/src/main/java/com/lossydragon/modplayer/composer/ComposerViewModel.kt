package com.lossydragon.modplayer.composer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.util.AtomicFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lossydragon.modplayer.db.entity.ModuleEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class ComposerState(
    val project: TrackerProject = TrackerProject(),
    val ready: Boolean = false,
    val busy: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val message: String? = null
)

class ComposerViewModel(private val context: Context) : ViewModel() {
    private val draft = AtomicFile(File(context.filesDir, "composer-draft.json"))
    private val preview = AtomicFile(File(context.filesDir, "composer-preview.mod"))
    private val saveRequests = MutableStateFlow<TrackerProject?>(null)
    private val undo = ArrayDeque<TrackerProject>()
    private val redo = ArrayDeque<TrackerProject>()
    private var auditionJob: Job? = null

    private val mutableState = MutableStateFlow(ComposerState())
    val state: StateFlow<ComposerState> = mutableState

    init {
        viewModelScope.launch {
            val restored = withContext(Dispatchers.IO) {
                runCatching {
                    if (draft.baseFile.exists()) {
                        decode(draft.readFully())
                    } else {
                        TrackerProject(sustainEmptyRows = true)
                    }
                }
            }
            mutableState.value = ComposerState(
                project = restored.getOrDefault(TrackerProject()),
                ready = true,
                message = restored.exceptionOrNull()?.message,
            )
        }
        viewModelScope.launch {
            saveRequests.filterNotNull().collectLatest { project ->
                delay(200)
                try {
                    withContext(Dispatchers.IO) {
                        writeAtomic(draft, Json.encodeToString(project).encodeToByteArray())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message(e.message ?: "Could not save the draft")
                }
            }
        }
    }

    fun edit(transform: (TrackerProject) -> TrackerProject) {
        if (!state.value.ready || state.value.busy) return
        val old = state.value.project
        val next = transform(old)
        if (old == next) return
        undo.addLast(old)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(next)
    }

    fun undo() {
        if (undo.isEmpty() || state.value.busy) return
        redo.addLast(state.value.project)
        publish(undo.removeLast())
    }

    fun redo() {
        if (redo.isEmpty() || state.value.busy) return
        undo.addLast(state.value.project)
        publish(redo.removeLast())
    }

    private fun publish(project: TrackerProject) {
        mutableState.value = state.value.copy(
            project = project,
            canUndo = undo.isNotEmpty(),
            canRedo = redo.isNotEmpty(),
        )
        saveRequests.value = project
    }

    fun message(value: String?) {
        mutableState.value = state.value.copy(message = value)
    }

    fun audition(channel: Int, note: Int) {
        val project = state.value.project
        if (project.muted[channel]) return
        auditionJob?.cancel()
        auditionJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val pcm = ModExporter.audition(channel, note, project.volumes[channel])
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(22_050)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    delay(260)
                } finally {
                    track.release()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { message(e.message ?: "Note preview failed") }
            }
        }
    }

    fun playPreview(onReady: (ModuleEntity, Boolean) -> Unit) = operation {
        val project = state.value.project
        val bytes = withContext(Dispatchers.IO) {
            ModExporter.encode(project).also { writeAtomic(preview, it) }
        }
        onReady(
            ModuleEntity(
                filename = "${project.name.ifBlank { "Untitled" }}.mod",
                fileExtension = "mod",
                filePath = Uri.fromFile(preview.baseFile).toString(),
                fileSize = bytes.size.toLong(),
                isValidModule = true,
                moduleName = project.name,
                moduleType = "ProTracker MOD",
            ),
            project.loop,
        )
    }

    fun export(uri: Uri, asMod: Boolean, success: String) = operation {
        val project = state.value.project
        withContext(Dispatchers.IO) {
            val bytes = if (asMod) {
                ModExporter.encode(project)
            } else {
                Json.encodeToString(project).encodeToByteArray()
            }
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Could not open destination")
            stream.use { it.write(bytes) }
        }
        message(success)
    }

    fun importProject(uri: Uri) = operation {
        val imported = withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Could not open project")
            stream.use { decode(readBounded(it)) }
        }
        undo.addLast(state.value.project)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(imported)
    }

    private fun operation(block: suspend () -> Unit) {
        if (!state.value.ready || state.value.busy) return
        mutableState.value = state.value.copy(busy = true)
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(e.message ?: "Operation failed")
            } finally {
                mutableState.value = state.value.copy(busy = false)
            }
        }
    }

    private fun decode(bytes: ByteArray): TrackerProject {
        require(bytes.size <= 512 * 1024) { "Project file is too large" }
        return Json.decodeFromString(bytes.decodeToString())
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 512 * 1024) { "Project file is too large" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun writeAtomic(file: AtomicFile, bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}
