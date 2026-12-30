package com.lossydragon.modplayer.composer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.renderer.Player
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
    private val saveRequests = MutableStateFlow<TrackerProject?>(null)
    private val undo = ArrayDeque<TrackerProject>()
    private val redo = ArrayDeque<TrackerProject>()
    private var auditionJob: Job? = null
    private val pianoVoices = LinkedHashMap<Int, Job>()
    private var previewProject: TrackerProject? = null
    private var lastPreviewRequest = -1_000L

    @Volatile
    private var recordingCancelled = false

    fun cancelRecording() {
        recordingCancelled = true
    }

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

    fun stopAudition() {
        auditionJob?.cancel()
        pianoVoices.values.forEach { it.cancel() }
        pianoVoices.clear()
    }

    fun releaseKey(note: Int) {
        val voice = pianoVoices.remove(note) ?: return
        // A tap can finish before AudioTrack has started; allow a short audible tail.
        viewModelScope.launch {
            delay(120)
            voice.cancel()
        }
    }

    fun pressKey(instrument: Int, note: Int) {
        pianoVoices.remove(note)?.cancel()
        if (pianoVoices.size >= 8) {
            pianoVoices.remove(pianoVoices.keys.first())?.cancel()
        }
        val project = state.value.project
        if (instrument !in 0 until project.instrumentCount || project.instrumentMuted(instrument)) {
            return
        }
        pianoVoices[note] = playVoice(project, instrument, note, 4_000)
    }

    fun audition(channel: Int, note: Int, durationMillis: Int = 250) {
        val project = state.value.project
        if (channel !in 0 until project.instrumentCount) return
        stopAudition()
        if (project.instrumentMuted(channel)) return
        auditionJob = playVoice(project, channel, note, durationMillis)
    }

    private fun playVoice(
        project: TrackerProject,
        channel: Int,
        note: Int,
        durationMillis: Int
    ): Job = viewModelScope.launch(Dispatchers.IO) {
        try {
            val pcm = ModExporter.audition(project, channel, note, durationMillis)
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
                delay(pcm.size * 1000L / 22_050 + 10)
            } finally {
                track.release()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { message(e.message ?: "Note preview failed") }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun recordSample(name: String, onReady: (Int) -> Unit) = operation {
        require(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) { "Microphone permission denied" }
        val old = state.value.project
        require(old.instrumentCount < MAX_INSTRUMENTS)
        stopAudition()
        recordingCancelled = false
        val sample = withContext(Dispatchers.IO) {
            val rate = 22050
            val frames = ShortArray(rate * 3)
            val min = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            require(min > 0) { "Microphone is unavailable" }
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(min, 4096),
            )
            try {
                require(recorder.state == AudioRecord.STATE_INITIALIZED)
                recorder.startRecording()
                var count = 0
                while (count < frames.size) {
                    require(!recordingCancelled) { "Recording cancelled" }
                    val read = recorder.read(frames, count, minOf(1024, frames.size - count))
                    require(read > 0) { "Microphone read failed" }
                    count += read
                }
            } finally {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                recorder.release()
            }
            val count = (frames.size * MOD_SAMPLE_RATE.toLong() / rate).toInt() and -2
            val bits = if (old.format == TrackerFormat.MOD) 8 else 16
            val pcm = ByteArray(count * (bits / 8))
            repeat(count) { i ->
                val start = i * rate / MOD_SAMPLE_RATE
                val end = (i + 1) * rate / MOD_SAMPLE_RATE
                var sum = 0
                for (j in start until end) sum += frames[j]
                val value = sum / (end - start)
                if (bits == 8) {
                    pcm[i] = (value / 256).toByte()
                } else {
                    pcm[i * 2] = value.toByte()
                    pcm[i * 2 + 1] = (value shr 8).toByte()
                }
            }
            SampleAsset.fromPcm(name, pcm, bits)
        }
        if (recordingCancelled) return@operation
        undo.addLast(old)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(old.addSample(sample))
        onReady(old.instrumentCount)
    }

    fun importSample(uri: Uri, replaceIndex: Int?, onReady: (Int) -> Unit) = operation {
        val old = state.value.project
        val imported = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val filename = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: "Sample.wav"
            val stream = resolver.openInputStream(uri) ?: error("Could not open WAV")
            val data = stream.use { readBounded(it, MAX_WAV_BYTES) }
            WavImporter.decode(
                data,
                filename.substringBeforeLast('.'),
                if (old.format == TrackerFormat.MOD) 8 else 16,
                preserveStereo = old.format in listOf(TrackerFormat.S3M, TrackerFormat.IT),
            )
        }
        val next = if (replaceIndex == null) {
            old.addSample(imported)
        } else {
            old.editSample(replaceIndex) { previous ->
                imported.copy(
                    volume = previous.volume,
                    muted = previous.muted,
                    finetune = previous.finetune,
                )
            }
        }
        undo.addLast(old)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(next)
        onReady(replaceIndex ?: next.instrumentCount - 1)
    }

    fun playPreview(
        canRestart: Boolean,
        onRestart: () -> Unit,
        onReady: (ModuleEntity, Boolean) -> Unit
    ) {
        if (!state.value.ready || state.value.busy) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPreviewRequest < 450L) return
        lastPreviewRequest = now
        val project = state.value.project
        if (canRestart && previewProject == project) {
            onRestart()
            return
        }
        operation { preparePreview(project, onReady) }
    }

    fun previewMatches(project: TrackerProject): Boolean = previewProject == project

    fun invalidatePreview() {
        previewProject = null
    }

    fun refreshPreview(
        canPatch: () -> Boolean,
        onReady: (ModuleEntity, Boolean) -> Unit
    ) = operation {
        val project = state.value.project
        if (!previewMatches(project)) {
            val previous = previewProject
            val patch = if (previous != null && canPatch()) {
                withContext(Dispatchers.IO) { ModLivePatch.build(previous, project) }
            } else {
                null
            }
            if (patch != null && canPatch() &&
                (patch.cells.isEmpty() || Player.patchModCells(patch.cells, project.channelCount))
            ) {
                withContext(Dispatchers.IO) {
                    val file = AtomicFile(File(context.filesDir, "composer-preview.mod"))
                    writeAtomic(file, patch.bytes)
                }
                previewProject = project
            } else {
                preparePreview(project, onReady)
            }
        }
    }

    private suspend fun preparePreview(
        project: TrackerProject,
        onReady: (ModuleEntity, Boolean) -> Unit
    ) {
        val format = project.format
        val preview = AtomicFile(File(context.filesDir, "composer-preview.${format.extension}"))
        val bytes = withContext(Dispatchers.IO) {
            format.encode(project).also { writeAtomic(preview, it) }
        }
        previewProject = project
        onReady(
            ModuleEntity(
                filename = "${project.name.ifBlank { "Untitled" }}.${format.extension}",
                fileExtension = format.extension,
                filePath = Uri.fromFile(preview.baseFile).toString(),
                fileSize = bytes.size.toLong(),
                isValidModule = true,
                moduleName = project.name,
                moduleType = format.description,
            ),
            project.loop,
        )
    }

    fun export(uri: Uri, asMod: Boolean, success: String) = operation {
        val project = state.value.project
        withContext(Dispatchers.IO) {
            val bytes = if (asMod) {
                require(project.initialSpeed == 6) {
                    "MOD export requires initial speed 6; use a native format instead"
                }
                require(project.customSamples.none { it.bitsPerSample == 16 }) {
                    "MOD cannot preserve 16-bit PCM; use XM, S3M or IT"
                }
                require(!project.xmLinearFrequency) {
                    "MOD cannot preserve XM linear frequencies"
                }
                ModExporter.encode(
                    project.copy(
                        importedModule = project.importedModule &&
                            project.format == TrackerFormat.MOD,
                    ),
                )
            } else {
                Json.encodeToString(project).encodeToByteArray()
            }
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Could not open destination")
            stream.use { it.write(bytes) }
        }
        message(success)
    }

    fun exportWav(uri: Uri, success: String) = operation {
        val project = state.value.project
        withContext(Dispatchers.IO) {
            val input = File.createTempFile(
                "composer-",
                ".${project.format.extension}",
                context.cacheDir,
            )
            val output = File.createTempFile("composer-", ".wav", context.cacheDir)
            try {
                input.writeBytes(project.format.encode(project))
                ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                    ParcelFileDescriptor.open(
                        output,
                        ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
                    ).use { dst ->
                        require(Player.renderWavFd(src.detachFd(), dst.detachFd())) {
                            "WAV render failed or duration exceeds 10 minutes"
                        }
                    }
                }
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                    ?: error("Could not open destination")
                stream.use { dest -> output.inputStream().use { it.copyTo(dest) } }
            } finally {
                input.delete()
                output.delete()
            }
        }
        message(success)
    }

    fun exportStems(tree: Uri, success: String) = operation {
        val project = state.value.project
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree),
            )
            val input = File.createTempFile("composer-", ".module", context.cacheDir)
            val output = File.createTempFile("composer-", ".wav", context.cacheDir)
            try {
                input.writeBytes(project.format.encode(project))
                val name = project.name.ifBlank { "Untitled" }
                    .replace(Regex("[^A-Za-z0-9_-]"), "_").take(48)
                repeat(project.channelCount) { channel ->
                    ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY)
                        .use { src ->
                            ParcelFileDescriptor.open(
                                output,
                                ParcelFileDescriptor.MODE_WRITE_ONLY or
                                    ParcelFileDescriptor.MODE_TRUNCATE,
                            ).use { dst ->
                                val rendered = Player.renderWavFd(
                                    src.detachFd(),
                                    dst.detachFd(),
                                    channel,
                                )
                                require(rendered) {
                                    "Channel render failed"
                                }
                            }
                        }
                    val uri = DocumentsContract.createDocument(
                        resolver,
                        parent,
                        "audio/wav",
                        "$name-ch${(channel + 1).toString().padStart(2, '0')}.wav",
                    ) ?: error("Could not create channel WAV")
                    try {
                        val stream = resolver.openOutputStream(uri, "wt")
                            ?: error("Could not open channel WAV")
                        stream.use { dest -> output.inputStream().use { it.copyTo(dest) } }
                    } catch (e: Exception) {
                        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                        throw e
                    }
                }
            } finally {
                input.delete()
                output.delete()
            }
        }
        message(success)
    }

    fun exportXm(uri: Uri, success: String) = exportModule(uri, success, XmExporter::encode)

    fun exportS3m(uri: Uri, success: String) = exportModule(uri, success, ScreamExporter::s3m)

    fun exportIt(uri: Uri, success: String) = exportModule(uri, success, ScreamExporter::it)

    private fun exportModule(
        uri: Uri,
        success: String,
        encode: (TrackerProject) -> ByteArray
    ) = operation {
        val project = state.value.project
        withContext(Dispatchers.IO) {
            val bytes = encode(project)
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Could not open destination")
            stream.use { it.write(bytes) }
        }
        message(success)
    }

    /** Import sample PCM only from the supported editable module subset. The song stays intact. */
    fun readModuleSamples(uri: Uri, onReady: (List<SampleAsset>) -> Unit) = operation {
        val samples = withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Could not open module")
            stream.use { ModuleImporter.decode(readBounded(it)) }.customSamples
                .filterNot { it.emptySlot }
                .map { it.copy(xmSettings = XmInstrumentSettings(), muted = false) }
        }
        require(samples.isNotEmpty()) { "No editable PCM samples in this module" }
        onReady(samples)
    }

    fun importModule(uri: Uri, remix: Boolean = false) = operation {
        val imported = withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Could not open module")
            stream.use { ModuleImporter.decode(readBounded(it)) }
        }
        undo.addLast(state.value.project)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(if (remix) imported.copy(name = imported.name.take(73) + " remix") else imported)
    }

    fun importMidi(uri: Uri) = operation {
        val imported = withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Could not open MIDI")
            stream.use { MidiFileImporter.decode(readBounded(it, 8 * 1024 * 1024)) }
        }
        undo.addLast(state.value.project)
        if (undo.size > 40) undo.removeFirst()
        redo.clear()
        publish(imported)
        message("MIDI imported · 1/16 notes · factory samples")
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
        require(bytes.size <= MAX_PROJECT_BYTES) { "Project file is too large" }
        return Json.decodeFromString(bytes.decodeToString())
    }

    private fun readBounded(input: InputStream, limit: Int = MAX_PROJECT_BYTES): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= limit) { "File is too large" }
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
