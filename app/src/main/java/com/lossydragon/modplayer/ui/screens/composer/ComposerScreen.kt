package com.lossydragon.modplayer.ui.screens.composer

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.CUT_NOTE
import com.lossydragon.modplayer.composer.ComposerTools
import com.lossydragon.modplayer.composer.ComposerViewModel
import com.lossydragon.modplayer.composer.EMPTY_NOTE
import com.lossydragon.modplayer.composer.HOLD_NOTE
import com.lossydragon.modplayer.composer.KEY_OFF_NOTE
import com.lossydragon.modplayer.composer.MAX_INSTRUMENTS
import com.lossydragon.modplayer.composer.MAX_PATTERNS
import com.lossydragon.modplayer.composer.MAX_PATTERN_ROWS
import com.lossydragon.modplayer.composer.MAX_TRACK_CHANNELS
import com.lossydragon.modplayer.composer.MidiKeyboard
import com.lossydragon.modplayer.composer.NO_EFFECT
import com.lossydragon.modplayer.composer.NoteEntrySession
import com.lossydragon.modplayer.composer.PerformanceRecorder
import com.lossydragon.modplayer.composer.PianoGeometry
import com.lossydragon.modplayer.composer.SampleAsset
import com.lossydragon.modplayer.composer.TRACK_CHANNELS
import com.lossydragon.modplayer.composer.TRACK_ROWS
import com.lossydragon.modplayer.composer.TrackerBlock
import com.lossydragon.modplayer.composer.TrackerFormat
import com.lossydragon.modplayer.composer.TrackerPattern
import com.lossydragon.modplayer.composer.TrackerProject
import com.lossydragon.modplayer.composer.TrackerRange
import com.lossydragon.modplayer.composer.XmInstrumentSettings
import com.lossydragon.modplayer.composer.effectName
import com.lossydragon.modplayer.composer.encodePitch
import com.lossydragon.modplayer.composer.isNativeEffect
import com.lossydragon.modplayer.composer.nativeEffect
import com.lossydragon.modplayer.composer.noteName
import com.lossydragon.modplayer.composer.pitchSemitone
import com.lossydragon.modplayer.composer.trackerNoteName
import com.lossydragon.modplayer.player.PlaybackStatus
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.ui.activityViewModel
import com.lossydragon.modplayer.ui.screens.player.components.views.ChannelView
import com.lossydragon.renderer.Player as NativePlayer
import com.lossydragon.renderer.RenderingBackend
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch

private val channelLabels = listOf(
    R.string.composer_kick,
    R.string.composer_snare,
    R.string.composer_bass,
    R.string.composer_lead,
)

@Composable
internal fun instrumentLabel(project: TrackerProject, index: Int): String =
    if (index < project.factoryCount) {
        stringResource(channelLabels[index])
    } else {
        project.customSamples[index - project.factoryCount].name.ifBlank {
            stringResource(R.string.composer_sample)
        }
    }

@Composable
fun ComposerScreen(
    onNavigateToPlayer: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel = activityViewModel<ComposerViewModel>()
    val player = activityViewModel<PlayerViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playerState by player.state.collectAsStateWithLifecycle()
    val frame by player.frameInfo.collectAsStateWithLifecycle()
    val project = state.project
    val configuration = LocalConfiguration.current
    val octaves = PianoGeometry.octavesForWidth(configuration.screenWidthDp)
    val compact = octaves == 1
    val shortHeight = configuration.screenHeightDp < 420
    var chosenPattern by rememberSaveable { mutableIntStateOf(0) }
    var chosenRow by rememberSaveable { mutableIntStateOf(0) }
    var chosenChannel by rememberSaveable { mutableIntStateOf(2) }
    val channel = chosenChannel.coerceIn(0, project.channelCount - 1)
    val heldKeys = remember { mutableStateListOf<Int>() }
    val entry = remember { NoteEntrySession() }
    var take by remember { mutableStateOf<PerformanceRecorder?>(null) }
    var showCheckpoints by remember { mutableStateOf(false) }
    var selectionRevision by remember { mutableIntStateOf(0) }
    var scale by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val midi = remember(context) { MidiKeyboard(context) }
    var midiConnected by remember { mutableStateOf(false) }
    val midiUnavailable = stringResource(R.string.composer_midi_unavailable)
    var chosenOctave by rememberSaveable { mutableIntStateOf(0) }
    var selectedSample by rememberSaveable { mutableIntStateOf(3) }
    val sample = selectedSample.coerceIn(1, project.instrumentCount)
    var instrumentEditorIndex by rememberSaveable { mutableIntStateOf(2) }
    var showInstruments by rememberSaveable { mutableStateOf(false) }
    var replaceSampleIndex by rememberSaveable { mutableIntStateOf(-1) }
    var step by rememberSaveable { mutableIntStateOf(1) }
    var record by rememberSaveable { mutableStateOf(true) }
    var pianoVisible by rememberSaveable { mutableStateOf(true) }
    var autoRefresh by rememberSaveable { mutableStateOf(false) }
    var simpleMode by rememberSaveable { mutableIntStateOf(0) }
    var showEq by remember { mutableStateOf(false) }
    var showGenerator by remember { mutableStateOf(false) }
    var showTutorial by remember { mutableStateOf(false) }
    var tutorialStep by rememberSaveable { mutableIntStateOf(0) }
    var chordMenu by remember { mutableStateOf(false) }
    val composerScope = rememberCoroutineScope()
    var showMixer by rememberSaveable { mutableStateOf(false) }
    var showLiveMixer by rememberSaveable { mutableStateOf(false) }
    var showArrangement by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEffect by rememberSaveable { mutableStateOf(false) }
    var showNoteVolume by rememberSaveable { mutableStateOf(false) }
    var effectRow by rememberSaveable { mutableIntStateOf(0) }
    var effectChannel by rememberSaveable { mutableIntStateOf(0) }
    var newProject by rememberSaveable { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var sampleMenu by remember { mutableStateOf(false) }
    var patternMenu by remember { mutableStateOf(false) }
    var blockMenu by remember { mutableStateOf(false) }
    var selectingBlock by rememberSaveable { mutableStateOf(false) }
    var anchorRow by rememberSaveable { mutableIntStateOf(0) }
    var anchorChannel by rememberSaveable { mutableIntStateOf(0) }
    var clipboard by remember { mutableStateOf<TrackerBlock?>(null) }
    val listState = rememberLazyListState()

    val patternIndex = chosenPattern.coerceIn(project.patterns.indices)
    val pattern = project.patterns[patternIndex]
    val row = chosenRow.coerceIn(0, pattern.rowCount - 1)
    LaunchedEffect(
        project.name,
        project.format,
        project.channelCount,
        project.bpm,
        project.initialSpeed,
        patternIndex,
        pattern.rowCount
    ) {
        take = null
    }
    val octaveRange = PianoGeometry.octaveRange(project.format, octaves)
    val minOctave = octaveRange.first
    val maxOctave = octaveRange.last
    val octave = chosenOctave.coerceIn(octaveRange)
    val selection = if (selectingBlock) {
        TrackerRange.between(
            anchorRow.coerceIn(0, pattern.rowCount - 1),
            anchorChannel.coerceIn(0, project.channelCount - 1),
            row,
            channel,
        )
    } else {
        null
    }
    val editRange = selection ?: TrackerRange.between(row, channel, row, channel)
    val savedMessage = stringResource(R.string.composer_saved)
    val modMessage = stringResource(R.string.composer_exported)
    val saveProject = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { viewModel.export(it, false, savedMessage) } }
    val openProject = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importProject(it)
            clipboard = null
            selectingBlock = false
            chosenPattern = 0
            chosenRow = 0
        }
    }
    val importMidi = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importMidi(it)
            clipboard = null
            selectingBlock = false
            chosenPattern = 0
            chosenChannel = 0
            chosenRow = 0
        }
    }
    val exportMod = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mod")
    ) { uri -> uri?.let { viewModel.export(it, true, modMessage) } }
    val importMod = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importModule(it)
            clipboard = null
            selectingBlock = false
            chosenPattern = 0
            chosenChannel = 0
            chosenRow = 0
        }
    }
    var nativeUri by remember { mutableStateOf<Uri?>(null) }
    val openNative = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        nativeUri = it
    }
    nativeUri?.let { NativePatternEditorDialog(it) { nativeUri = null } }
    var sampleBank by remember { mutableStateOf<List<SampleAsset>>(emptyList()) }
    var pickedSamples by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val importSampleBank = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.readModuleSamples(it) { samples ->
                pickedSamples = emptySet()
                sampleBank = samples
            }
        }
    }
    val remixModule = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importModule(it, remix = true)
            clipboard = null
            selectingBlock = false
            chosenPattern = 0
            chosenChannel = 0
            chosenRow = 0
        }
    }
    val stemsMessage = stringResource(R.string.composer_stems_saved)
    val exportStems = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { viewModel.exportStems(it, stemsMessage) } }
    val exportXm = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-xm")
    ) { uri -> uri?.let { viewModel.exportXm(it, modMessage) } }
    val exportS3m = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-s3m")
    ) { uri -> uri?.let { viewModel.exportS3m(it, modMessage) } }
    val exportIt = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-it")
    ) { uri -> uri?.let { viewModel.exportIt(it, modMessage) } }
    val exportWav = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri -> uri?.let { viewModel.exportWav(it, modMessage) } }
    val importWav = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importSample(it, replaceSampleIndex.takeIf { index -> index >= 0 }) { index ->
                instrumentEditorIndex = index
                selectedSample = index + 1
            }
        }
    }
    val recordingName = stringResource(R.string.composer_recording_name)
    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.recordSample(recordingName) { index ->
                instrumentEditorIndex = index
                selectedSample = index + 1
            }
        }
    }
    val filename = project.name.ifBlank { "Untitled" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    val previewActive = playerState.currentModule?.filePath
        ?.substringAfterLast('/')?.startsWith("composer-preview.") == true
    val playing = previewActive && playerState.status == PlaybackStatus.PLAYING
    val loading = previewActive && playerState.status == PlaybackStatus.LOADING
    val playRow = if (previewActive && frame.pattern == patternIndex) frame.row else -1

    fun selectCell(r: Int, c: Int) {
        selectionRevision++
        chosenRow = r
        chosenChannel = c
    }

    fun openEffect(r: Int, c: Int) {
        selectingBlock = false
        selectCell(r, c)
        effectRow = r
        effectChannel = c
        showEffect = true
    }

    fun currentCursor(current: TrackerProject): NoteEntrySession.Cursor {
        val p = chosenPattern.coerceIn(current.patterns.indices)
        return NoteEntrySession.Cursor(
            p,
            chosenRow.coerceIn(0, current.patterns[p].rowCount - 1),
            chosenChannel.coerceIn(0, current.channelCount - 1),
            selectionRevision,
        )
    }

    fun enterNote(pitch: Int) {
        val latest = viewModel.state.value
        val current = latest.project
        if (latest.busy || !latest.ready || pitch in heldKeys) return
        if (!current.format.supportsNote(pitch)) return
        val instrument = selectedSample.coerceIn(1, current.instrumentCount)
        heldKeys.add(pitch)
        viewModel.pressKey(instrument - 1, pitch)
        val performance = take
        if (performance != null) {
            val target = current.patterns.getOrNull(performance.pattern)?.let {
                performance.target(android.os.SystemClock.elapsedRealtime(), it)
            }
            if (target == null) {
                viewModel.message("No free cell in the current take")
            } else {
                viewModel.edit {
                    it.withNote(performance.pattern, target.first, target.second, pitch, instrument)
                }
                chosenPattern = performance.pattern
                chosenRow = target.first
                chosenChannel = target.second
            }
            return
        }
        val target = entry.press(
            pitch,
            currentCursor(current),
            current.channelCount,
            record,
        ) ?: return
        selectingBlock = false
        viewModel.edit {
            it.withNote(target.pattern, target.row, target.channel, pitch, instrument)
        }
    }

    fun releaseNote(pitch: Int) {
        viewModel.releaseKey(pitch)
        heldKeys.remove(pitch)
        if (take != null) return
        val current = viewModel.state.value.project
        val cursor = currentCursor(current)
        val next = entry.release(pitch, cursor, step, current.patterns[cursor.pattern].rowCount)
        if (next != null) chosenRow = next
    }

    val midiEvent by rememberUpdatedState<(Int, Boolean) -> Unit> { note, pressed ->
        if (pressed) enterNote(note) else releaseNote(note)
    }
    DisposableEffect(midi) {
        onDispose {
            midi.close()
            viewModel.stopAudition()
            viewModel.cancelRecording()
        }
    }

    LaunchedEffect(project, playing, autoRefresh, state.busy) {
        if (autoRefresh && playing && !state.busy && !viewModel.previewMatches(project)) {
            kotlinx.coroutines.delay(450)
            viewModel.refreshPreview(
                canPatch = {
                    val current = player.state.value
                    current.currentModule?.filePath?.endsWith("/composer-preview.mod") == true &&
                        current.status == PlaybackStatus.PLAYING &&
                        NativePlayer.renderingBackend == RenderingBackend.OPENMPT
                },
            ) { module, loop ->
                val current = player.state.value
                val isPreview = current.currentModule?.filePath?.substringAfterLast('/')
                    ?.startsWith("composer-preview.") == true
                if (isPreview && current.status == PlaybackStatus.PLAYING) {
                    player.playAll(
                        persistentListOf(module),
                        startAt = 0,
                        isShuffle = false,
                        repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF,
                        startPositionMs = player.currentPositionMs,
                    )
                } else {
                    viewModel.invalidatePreview()
                }
            }
        }
    }

    LaunchedEffect(patternIndex, pattern.rowCount) {
        chosenRow = chosenRow.coerceIn(0, pattern.rowCount - 1)
        selectingBlock = false
        showEffect = false
    }

    LaunchedEffect(project.instrumentCount) {
        clipboard = null
    }

    LaunchedEffect(row, patternIndex, simpleMode, compact) {
        if (simpleMode == 0) {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.none { it.index == row }) listState.scrollToItem(row)
        }
    }

    LaunchedEffect(playRow, playing, record, selectingBlock, simpleMode) {
        if (playing && !record && !selectingBlock && simpleMode == 0 &&
            playRow in 0 until pattern.rowCount &&
            listState.layoutInfo.visibleItemsInfo.none { it.index == playRow }
        ) {
            listState.scrollToItem(playRow)
        }
    }

    if (showCheckpoints) CheckpointDialog(viewModel) { showCheckpoints = false }
    if (showEq) LiveEqDialog { showEq = false }
    if (showGenerator) {
        GenerateBaseDialog(
            onGenerate = { root, minor, groove ->
                val current = viewModel.state.value.project
                val instrument = selectedSample.coerceIn(1, current.instrumentCount)
                viewModel.edit { ComposerTools.generate(it, root, minor, groove, instrument) }
                if (viewModel.state.value.project.patterns.size > current.patterns.size) {
                    chosenPattern = current.patterns.size
                    selectCell(0, 2)
                }
                showGenerator = false
            },
            onDismiss = { showGenerator = false },
        )
    }
    if (showTutorial) {
        val lessons = listOf(
            R.string.composer_lesson_instrument,
            R.string.composer_lesson_piano,
            R.string.composer_lesson_steps,
            R.string.composer_lesson_effect,
            R.string.composer_lesson_order,
            R.string.composer_lesson_save,
        )
        AlertDialog(
            onDismissRequest = { showTutorial = false },
            title = {
                Text("${stringResource(R.string.composer_tutorial)} ${tutorialStep + 1}/6")
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    LinearProgressIndicator(
                        progress = { (tutorialStep + 1) / lessons.size.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(lessons[tutorialStep]))
                    TextButton(onClick = {
                        showTutorial = false
                        when (tutorialStep) {
                            0 -> showInstruments = true

                            1 -> {
                                record = true
                                pianoVisible = true
                                simpleMode = 0
                            }

                            2 -> simpleMode = 2

                            3 -> openEffect(row, channel)

                            4 -> showArrangement = true

                            5 -> showMenu = true
                        }
                    }) {
                        Text(stringResource(R.string.composer_lesson_try))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (tutorialStep < lessons.lastIndex) tutorialStep++ else showTutorial = false
                }) {
                    Text(stringResource(R.string.composer_lesson_next))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = tutorialStep > 0,
                    onClick = { tutorialStep-- },
                ) {
                    Text(stringResource(R.string.composer_lesson_back))
                }
            },
        )
    }

    if (newProject) {
        AlertDialog(
            onDismissRequest = { newProject = false },
            title = { Text(stringResource(R.string.composer_new)) },
            text = { Text(stringResource(R.string.composer_new_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.edit { TrackerProject.starter() }
                    clipboard = null
                    selectingBlock = false
                    chosenPattern = 0
                    chosenRow = 0
                    newProject = false
                }) { Text(stringResource(R.string.composer_template)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { newProject = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(onClick = {
                        viewModel.edit { TrackerProject(sustainEmptyRows = true) }
                        clipboard = null
                        selectingBlock = false
                        chosenPattern = 0
                        chosenRow = 0
                        newProject = false
                    }) { Text(stringResource(R.string.composer_empty)) }
                }
            },
        )
    }

    if (sampleBank.isNotEmpty()) {
        val availableSlots = MAX_INSTRUMENTS - project.instrumentCount
        AlertDialog(
            onDismissRequest = { sampleBank = emptyList() },
            title = { Text(stringResource(R.string.composer_import_samples)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.composer_import_samples_hint, availableSlots),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        sampleBank.forEachIndexed { index, asset ->
                            val compatible =
                                (project.format != TrackerFormat.MOD || asset.bitsPerSample == 8) &&
                                    (
                                        project.format in setOf(
                                            TrackerFormat.S3M,
                                            TrackerFormat.IT
                                        ) ||
                                            asset.channels == 1
                                        )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = index in pickedSamples,
                                    enabled =
                                        compatible &&
                                            (
                                                index in pickedSamples ||
                                                    pickedSamples.size < availableSlots
                                                ),
                                    onCheckedChange = { checked ->
                                        pickedSamples =
                                            if (checked) {
                                                pickedSamples + index
                                            } else {
                                                pickedSamples -
                                                    index
                                            }
                                    },
                                )
                                Text(
                                    "${asset.name.ifBlank {
                                        "Sample ${index + 1}"
                                    }} · ${asset.bitsPerSample}-bit · ${asset.channels}ch",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled =
                        pickedSamples.isNotEmpty() && pickedSamples.size <= availableSlots &&
                            !state.busy,
                    onClick = {
                        val selected = pickedSamples.sorted().map { sampleBank[it] }
                        viewModel.edit { old ->
                            selected.fold(old) { p, asset -> p.addSample(asset) }
                        }
                        sampleBank = emptyList()
                        pickedSamples = emptySet()
                    },
                ) { Text(stringResource(R.string.composer_import_samples)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    sampleBank = emptyList()
                }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (showInstruments) {
        InstrumentEditor(
            project = project,
            index = instrumentEditorIndex.coerceIn(0, project.instrumentCount - 1),
            busy = state.busy,
            message = state.message,
            onClearMessage = { viewModel.message(null) },
            onSelect = { instrumentEditorIndex = it },
            onEdit = viewModel::edit,
            onAudition = { index, duration -> viewModel.audition(index, 12, duration) },
            onStop = viewModel::stopAudition,
            onImport = { replace ->
                replaceSampleIndex = replace ?: -1
                importWav.launch(arrayOf("audio/*", "application/octet-stream"))
            },
            onRecord = { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) },
            onUse = { index ->
                selectedSample = index + 1
                viewModel.audition(index, 12)
                showInstruments = false
            },
            onDismiss = {
                viewModel.stopAudition()
                viewModel.cancelRecording()
                showInstruments = false
            },
        )
    }

    if (showMixer) {
        MixerDialog(
            project = project,
            onVolume = { index, value -> viewModel.edit { it.withVolume(index, value) } },
            onMute = { index -> viewModel.edit { it.toggleMute(index) } },
            onDismiss = { showMixer = false },
        )
    }

    if (showLiveMixer && previewActive && playerState.modVars.chn > 0) {
        AlertDialog(
            onDismissRequest = { showLiveMixer = false },
            title = { Text(stringResource(R.string.composer_live_channels)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ChannelView(
                        numChannels = playerState.modVars.chn.coerceAtMost(MAX_TRACK_CHANNELS),
                        instrumentNames = playerState.instruments,
                        isPlaying = playing,
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                    )
                    LiveMixControls(
                        channels = playerState.modVars.chn.coerceAtMost(MAX_TRACK_CHANNELS),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLiveMixer = false }) { Text("OK") } },
        )
    }

    if (showArrangement) {
        ArrangementDialog(
            project = project,
            selectedPattern = patternIndex,
            onEdit = viewModel::edit,
            onSelect = { next ->
                chosenPattern = next
                selectCell(0, channel)
                showArrangement = false
            },
            onDismiss = { showArrangement = false },
        )
    }

    if (showSettings) {
        ProjectSettings(
            project = project,
            selectedPattern = patternIndex,
            onEdit = viewModel::edit,
            onDismiss = { showSettings = false },
        )
    }

    if (showNoteVolume) {
        val native = project.format != TrackerFormat.MOD
        val current = if (native) {
            pattern.volume(row, channel)
        } else {
            pattern.effect(row, channel).takeIf { it in 0xc00..0xc40 }?.and(255) ?: -1
        }
        var volume by remember(current) { mutableIntStateOf(current.takeIf { it >= 0 } ?: 64) }
        fun applyVolume(value: Int) {
            viewModel.edit { p ->
                p.editPattern(patternIndex) {
                    if (native) {
                        val changed = it.withVolume(row, channel, value)
                        val existing = changed.effect(row, channel)
                        if (p.format != TrackerFormat.XM && existing in 0xc00..0xc40) {
                            changed.withEffect(row, channel, NO_EFFECT)
                        } else {
                            changed
                        }
                    } else {
                        it.withEffect(row, channel, if (value >= 0) 0xc00 + value else NO_EFFECT)
                    }
                }
            }
            showNoteVolume = false
        }
        AlertDialog(
            onDismissRequest = { showNoteVolume = false },
            title = { Text(stringResource(R.string.composer_fx_volume)) },
            text = {
                Column {
                    Text("$volume / 64")
                    Slider(
                        value = volume.toFloat(),
                        onValueChange = { volume = it.toInt() },
                        valueRange = 0f..64f,
                    )
                    TextButton(onClick = { applyVolume(-1) }) {
                        Text(stringResource(R.string.composer_clear_volume))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { applyVolume(volume) }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showNoteVolume = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showEffect) {
        val targetChannel = effectChannel.coerceIn(0, project.channelCount - 1)
        val targetRow = effectRow.coerceIn(0, pattern.rowCount - 1)
        EffectDialog(
            initial = pattern.effect(targetRow, targetChannel),
            format = project.format,
            onApply = { command ->
                viewModel.edit { p ->
                    p.editPattern(patternIndex) {
                        if (p.format in listOf(TrackerFormat.S3M, TrackerFormat.IT) &&
                            command in 0xc00..0xc40
                        ) {
                            it.withEffect(targetRow, targetChannel, NO_EFFECT)
                                .withVolume(targetRow, targetChannel, command and 255)
                        } else {
                            it.withEffect(targetRow, targetChannel, command)
                        }
                    }
                }
                showEffect = false
            },
            onDismiss = { showEffect = false },
        )
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        if (!state.ready) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            return@Column
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = if (compact) Modifier.fillMaxWidth() else Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.desc_back_button),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        project.name.ifBlank { stringResource(R.string.untitled) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${project.format.name} · ${project.channelCount} CH" +
                            "  |  ${project.bpm} BPM" + (if (take != null) "  ·  REC" else ""),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            IconButton(
                enabled = !state.busy && !loading,
                onClick = {
                    viewModel.playPreview(
                        canRestart = previewActive,
                        onRestart = player::restartCurrent,
                    ) { module, loop ->
                        player.playAll(
                            persistentListOf(module),
                            startAt = 0,
                            isShuffle = false,
                            repeatMode = if (loop) {
                                Player.REPEAT_MODE_ONE
                            } else {
                                Player.REPEAT_MODE_OFF
                            },
                        )
                    }
                },
            ) {
                Icon(
                    if (previewActive) Icons.Default.Replay else Icons.Default.PlayArrow,
                    stringResource(
                        if (previewActive) {
                            R.string.composer_restart_preview
                        } else {
                            R.string.composer_play
                        }
                    ),
                )
            }
            IconButton(enabled = previewActive && !loading, onClick = player::togglePlayPause) {
                Icon(
                    if (playing || !previewActive) Icons.Default.Pause else Icons.Default.PlayArrow,
                    stringResource(
                        if (playing) R.string.composer_pause else R.string.composer_resume
                    ),
                )
            }
            IconButton(enabled = previewActive, onClick = player::stop) {
                Icon(Icons.Default.Stop, stringResource(R.string.composer_stop))
            }
            IconButton(enabled = state.canUndo && !state.busy, onClick = viewModel::undo) {
                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.composer_undo))
            }
            IconButton(enabled = state.canRedo && !state.busy, onClick = viewModel::redo) {
                Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.composer_redo))
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.composer_menu))
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    fun close(action: () -> Unit): () -> Unit = {
                        showMenu = false
                        action()
                    }
                    DropdownMenuItem(
                        text = { Text("Project checkpoints") },
                        enabled = !state.busy,
                        onClick = close { showCheckpoints = true }
                    )
                    DropdownMenuItem(
                        text = { Text(if (take == null) "Record live take" else "Stop live take") },
                        enabled = !state.busy && heldKeys.isEmpty(),
                        onClick = close {
                            take = if (take == null) {
                                viewModel.message("Live take armed · play the piano or MIDI")
                                PerformanceRecorder(
                                    patternIndex,
                                    row,
                                    channel,
                                    project.bpm,
                                    project.initialSpeed
                                )
                            } else {
                                viewModel.message("Live take stopped")
                                null
                            }
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_tutorial)) },
                        onClick = close { showTutorial = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_generate_base)) },
                        enabled = !state.busy && project.patterns.size < MAX_PATTERNS &&
                            project.order.size < 128,
                        onClick = close { showGenerator = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_new)) },
                        onClick = close { newProject = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_open)) },
                        onClick = close { openProject.launch(arrayOf("application/json")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_import_mod)) },
                        onClick = close { importMod.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text("Import MIDI") },
                        onClick = close { importMidi.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_native_edit)) },
                        onClick = close { openNative.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_import_samples)) },
                        enabled = !state.busy && project.instrumentCount < MAX_INSTRUMENTS,
                        onClick = close { importSampleBank.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_remix)) },
                        onClick = close { remixModule.launch(arrayOf("*/*")) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_import_current)) },
                        enabled = playerState.currentModule != null && !previewActive,
                        onClick = close {
                            playerState.currentModule?.uri?.let {
                                viewModel.importModule(it)
                                clipboard = null
                                selectingBlock = false
                                chosenPattern = 0
                                chosenChannel = 0
                                chosenRow = 0
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_save)) },
                        onClick = close { saveProject.launch("$filename.draktrack.json") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export)) },
                        onClick = close { exportMod.launch("$filename.mod") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export_xm)) },
                        enabled = project.channelCount <= TrackerFormat.XM.maxEditableChannels,
                        onClick = close { exportXm.launch("$filename.xm") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export_s3m)) },
                        enabled = project.channelCount <= 16,
                        onClick = close { exportS3m.launch("$filename.s3m") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export_it)) },
                        onClick = close { exportIt.launch("$filename.it") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export_wav)) },
                        onClick = close { exportWav.launch("$filename.wav") },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_export_stems)) },
                        enabled = !state.busy,
                        onClick = close { exportStems.launch(null) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_project_settings)) },
                        onClick = close { showSettings = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_instruments)) },
                        onClick = close {
                            instrumentEditorIndex = sample - 1
                            showInstruments = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_live_eq)) },
                        onClick = close { showEq = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_mixer)) },
                        onClick = close { showMixer = true },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (midiConnected) {
                                        R.string.composer_midi_disconnect
                                    } else {
                                        R.string.composer_midi_connect
                                    }
                                ),
                            )
                        },
                        onClick = close {
                            if (midiConnected) {
                                midi.close()
                                midiConnected = false
                            } else {
                                midi.connect(
                                    event = { note, pressed -> midiEvent(note, pressed) },
                                    result = { connected ->
                                        midiConnected = connected
                                        if (!connected) viewModel.message(midiUnavailable)
                                    },
                                )
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_live_channels)) },
                        enabled = previewActive && !loading,
                        onClick = close { showLiveMixer = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_arrangement)) },
                        onClick = close { showArrangement = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_duplicate_pattern)) },
                        enabled = project.patterns.size < MAX_PATTERNS && project.order.size < 128,
                        onClick = close {
                            viewModel.edit { it.duplicatePattern(patternIndex) }
                            chosenPattern = project.patterns.size
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_view_player)) },
                        enabled = previewActive,
                        onClick = close(onNavigateToPlayer),
                    )
                }
            }
        }

        // Reserve the same height in both states; preparing preview must not move the grid.
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (state.busy || loading) LinearProgressIndicator(Modifier.fillMaxSize())
        }
        state.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), maxLines = 1)
                TextButton(onClick = { viewModel.message(null) }) { Text("OK") }
            }
        }

        val primaryTools: @Composable RowScope.() -> Unit = {
            Box {
                TextButton(onClick = { patternMenu = true }) {
                    Text("PAT ${hex(patternIndex, 2)} ▾")
                }
                DropdownMenu(expanded = patternMenu, onDismissRequest = { patternMenu = false }) {
                    project.patterns.indices.forEach { index ->
                        DropdownMenuItem(
                            text = { Text("Pattern ${hex(index, 2)}") },
                            onClick = {
                                chosenPattern = index
                                chosenRow = 0
                                patternMenu = false
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("+ Pattern") },
                        enabled = project.patterns.size < MAX_PATTERNS && project.order.size < 128,
                        onClick = {
                            viewModel.edit { it.addPattern() }
                            chosenPattern = project.patterns.size
                            chosenRow = 0
                            patternMenu = false
                        },
                    )
                }
            }
            Box {
                TextButton(onClick = { sampleMenu = true }) {
                    Text(
                        "${hex(sample, 2)} ${instrumentLabel(project, sample - 1)} ▾",
                        modifier = Modifier.widthIn(max = if (compact) 90.dp else 155.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = sampleMenu, onDismissRequest = { sampleMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_instruments)) },
                        onClick = {
                            sampleMenu = false
                            instrumentEditorIndex = sample - 1
                            showInstruments = true
                        },
                    )
                    HorizontalDivider()
                    repeat(project.instrumentCount) { index ->
                        DropdownMenuItem(
                            text = {
                                Text("${hex(index + 1, 2)} ${instrumentLabel(project, index)}")
                            },
                            onClick = {
                                selectedSample = index + 1
                                sampleMenu = false
                                viewModel.audition(index, 12)
                            },
                        )
                    }
                }
            }
            FilterChip(
                selected = record,
                onClick = { record = !record },
                label = { Text(stringResource(R.string.composer_record)) },
            )
            TextButton(onClick = { step = if (step == 4) 0 else step + 1 }) {
                Text(stringResource(R.string.composer_step_size, step))
            }
        }
        val secondaryTools: @Composable RowScope.() -> Unit = {
            TextButton(onClick = { simpleMode = (simpleMode + 1) % 3 }) {
                Text(
                    stringResource(
                        listOf(
                            R.string.composer_classic_mode,
                            R.string.composer_piano_roll,
                            R.string.composer_step_mode,
                        )[simpleMode],
                    ),
                )
            }
            TextButton(
                enabled = project.format != TrackerFormat.MOD ||
                    pattern.effect(row, channel) == NO_EFFECT ||
                    pattern.effect(row, channel) in 0xc00..0xc40,
                onClick = { showNoteVolume = true },
            ) { Text("VOL") }
            TextButton(onClick = { openEffect(row, channel) }) { Text("FX") }
            TextButton(onClick = {
                viewModel.edit { p ->
                    p.editPattern(patternIndex) { it.clearBlock(editRange) }
                }
            }) { Text(stringResource(R.string.delete)) }
            TextButton(
                enabled = pattern.note(row, channel) >= 0,
                onClick = {
                    val pitch = pattern.note(row, channel)
                    viewModel.edit { it.withNote(patternIndex, row, channel, pitch, sample) }
                },
            ) { Text(stringResource(R.string.composer_apply_instrument)) }
            FilterChip(
                selected = selectingBlock,
                onClick = {
                    if (!selectingBlock) {
                        anchorRow = row
                        anchorChannel = channel
                    }
                    selectingBlock = !selectingBlock
                },
                label = { Text(stringResource(R.string.composer_select_block)) },
            )
            Box {
                TextButton(onClick = { blockMenu = true }) {
                    Text(stringResource(R.string.composer_block))
                }
                DropdownMenu(expanded = blockMenu, onDismissRequest = { blockMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_copy_block)) },
                        onClick = {
                            clipboard = pattern.copyBlock(editRange)
                            blockMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_cut_block)) },
                        onClick = {
                            clipboard = pattern.copyBlock(editRange)
                            viewModel.edit { p ->
                                p.editPattern(patternIndex) { it.clearBlock(editRange) }
                            }
                            blockMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_paste_block)) },
                        enabled = clipboard?.fits(
                            row,
                            channel,
                            project.instrumentCount,
                            project.channelCount,
                            pattern.rowCount,
                        ) == true && clipboard?.notes?.all(project.format::supportsNote) == true &&
                            clipboard?.effects?.all(project.format::supportsEffect) == true,
                        onClick = {
                            clipboard?.let { block ->
                                viewModel.edit { p ->
                                    p.editPattern(patternIndex) {
                                        it.pasteBlock(row, channel, block, p.instrumentCount)
                                    }
                                }
                            }
                            selectingBlock = false
                            blockMenu = false
                        },
                    )
                    val conflictMessage = stringResource(R.string.composer_ramp_conflict)
                    listOf(0 to 64, 64 to 0).forEach { (start, end) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (start == 0) {
                                            R.string.composer_fade_in
                                        } else {
                                            R.string.composer_fade_out
                                        },
                                    ),
                                )
                            },
                            enabled = editRange.firstRow < editRange.lastRow && !state.busy,
                            onClick = {
                                viewModel.edit { current ->
                                    ComposerTools.volumeRamp(
                                        current,
                                        patternIndex,
                                        editRange,
                                        start,
                                        end,
                                    ) ?: current.also { viewModel.message(conflictMessage) }
                                }
                                blockMenu = false
                            },
                        )
                    }
                    listOf(-12, -1, 1, 12).forEach { semitones ->
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.composer_transpose, semitones))
                            },
                            enabled = pattern.canTranspose(
                                editRange,
                                semitones,
                                project.format.pitchRange,
                            ),
                            onClick = {
                                viewModel.edit { p ->
                                    p.editPattern(patternIndex) {
                                        it.transpose(editRange, semitones, p.format.pitchRange)
                                    }
                                }
                                blockMenu = false
                            },
                        )
                    }
                }
            }
            if (project.format.supportsNote(KEY_OFF_NOTE)) {
                TextButton(onClick = {
                    viewModel.edit { it.withNote(patternIndex, row, channel, KEY_OFF_NOTE) }
                    chosenRow = (row + step).coerceAtMost(pattern.rowCount - 1)
                }) { Text("OFF") }
            }
            if (project.format.supportsNote(CUT_NOTE)) {
                TextButton(onClick = {
                    viewModel.edit { it.withNote(patternIndex, row, channel, CUT_NOTE) }
                    chosenRow = (row + step).coerceAtMost(pattern.rowCount - 1)
                }) { Text("CUT") }
            }
            TextButton(onClick = {
                viewModel.edit { it.withNote(patternIndex, row, channel, HOLD_NOTE) }
                chosenRow = (row + step).coerceAtMost(pattern.rowCount - 1)
            }) { Text(stringResource(R.string.composer_hold)) }
            FilterChip(
                selected = autoRefresh,
                onClick = { autoRefresh = !autoRefresh },
                label = { Text(stringResource(R.string.composer_auto_preview)) },
            )
        }

        if (compact && !shortHeight) {
            ComposerToolRow { primaryTools() }
            ComposerToolRow { secondaryTools() }
        } else {
            ComposerToolRow {
                primaryTools()
                secondaryTools()
            }
        }

        if (simpleMode == 0) {
            TrackerGrid(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                pattern = pattern,
                format = project.format,
                showVolume = project.format != TrackerFormat.MOD,
                selectedRow = row,
                selectedChannel = channel,
                selection = selection,
                playRow = playRow,
                listState = listState,
                onSelect = ::selectCell,
                onEffect = ::openEffect,
            )
        } else {
            ComposerVisualGrid(
                pattern = pattern,
                format = project.format,
                channel = channel,
                octave = octave,
                steps = simpleMode == 2,
                selectedRow = row,
                onToggle = { r, c, pitch ->
                    val latest = viewModel.state.value
                    val current = latest.project
                    val p = chosenPattern.coerceIn(current.patterns.indices)
                    val currentPattern = current.patterns[p]
                    if (!latest.busy && latest.ready &&
                        r in 0 until currentPattern.rowCount && c in 0 until current.channelCount
                    ) {
                        selectCell(r, c)
                        val instrument = selectedSample.coerceIn(1, current.instrumentCount)
                        val existing = currentPattern.note(r, c)
                        val erase = if (simpleMode == 2) existing >= 0 else existing == pitch
                        viewModel.edit {
                            it.withNote(p, r, c, if (erase) EMPTY_NOTE else pitch, instrument)
                        }
                        if (!erase) viewModel.audition(instrument - 1, pitch)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val pitch = pattern.note(row, channel)
            val selectedNote = trackerNoteName(pitch, project.format)
            val cellSample = pattern.sample(row, channel)
            val cellInstrument = if (cellSample > 0) hex(cellSample, 2) else ".."
            Text(
                "CH ${channel + 1} · ${hex(row, 2)} · $selectedNote $cellInstrument",
                modifier = if (compact) Modifier.widthIn(min = 112.dp) else Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = octave > minOctave,
                    onClick = { chosenOctave = octave - 1 },
                ) { Text("−") }
                val firstOctave = octave + project.format.displayOctaveOffset
                Text(
                    "C$firstOctave–B${firstOctave + octaves - 1}",
                    style = MaterialTheme.typography.labelMedium,
                )
                TextButton(
                    enabled = octave < maxOctave,
                    onClick = { chosenOctave = octave + 1 },
                ) { Text("+") }
            }
            TextButton(onClick = { pianoVisible = !pianoVisible }) {
                Text(stringResource(R.string.composer_piano))
            }
            Box {
                TextButton(
                    enabled = heldKeys.isEmpty() && !state.busy,
                    onClick = { chordMenu = true },
                ) {
                    Text(stringResource(R.string.composer_chords))
                }
                DropdownMenu(expanded = chordMenu, onDismissRequest = { chordMenu = false }) {
                    val chords = when (scale) {
                        2 -> listOf(Triple("Cm", 0, 3), Triple("Fm", 5, 3), Triple("Gm", 7, 3))
                        3 -> listOf(Triple("G", 7, 4), Triple("C", 0, 4), Triple("D", 2, 4))
                        else -> listOf(Triple("C", 0, 4), Triple("F", 5, 4), Triple("Am", 9, 3))
                    }
                    chords.forEach { (label, root, third) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                chordMenu = false
                                val base = if (octave * 12 + root + 7 >
                                    project.format.pitchRange.last
                                ) {
                                    octave - 1
                                } else {
                                    octave
                                }
                                val notes = listOf(root, root + third, root + 7)
                                    .map { encodePitch(base * 12 + it) }
                                notes.forEach(::enterNote)
                                composerScope.launch {
                                    kotlinx.coroutines.delay(350)
                                    notes.forEach(::releaseNote)
                                }
                            },
                        )
                    }
                }
            }
            TextButton(onClick = { scale = (scale + 1) % 4 }) {
                Text(
                    stringResource(
                        listOf(
                            R.string.composer_scale_off,
                            R.string.composer_scale_c_major,
                            R.string.composer_scale_c_minor,
                            R.string.composer_scale_g_major,
                        )[scale],
                    ),
                )
            }
        }
        if (pianoVisible) {
            PianoKeyboard(
                octave = octave,
                octaves = octaves,
                format = project.format,
                scale = scale,
                pressedNotes = heldKeys,
                onNote = ::enterNote,
                onRelease = ::releaseNote,
                modifier = Modifier.fillMaxWidth().height(
                    when {
                        shortHeight -> 76.dp
                        compact -> 132.dp
                        else -> 88.dp
                    },
                ),
            )
        }
    }
}

@Composable
private fun ComposerToolRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(40.dp)
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

private fun hex(value: Int, length: Int): String =
    value.toString(16).uppercase().padStart(length, '0')

@Composable
private fun TrackerGrid(
    pattern: TrackerPattern,
    format: TrackerFormat,
    showVolume: Boolean,
    selectedRow: Int,
    selectedChannel: Int,
    selection: TrackerRange?,
    playRow: Int,
    listState: LazyListState,
    onSelect: (Int, Int) -> Unit,
    onEffect: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val latestSelect by rememberUpdatedState(onSelect)
    val latestEffect by rememberUpdatedState(onEffect)
    BoxWithConstraints(modifier = modifier.clip(RoundedCornerShape(6.dp))) {
        val channelWidth = if (showVolume) 166.dp else 125.dp
        val gridWidth = maxOf(maxWidth, 30.dp + channelWidth * pattern.channelCount)
        val horizontal = rememberScrollState()
        val density = LocalDensity.current
        LaunchedEffect(selectedChannel, maxWidth, gridWidth) {
            val cellWidth = (gridWidth - 30.dp) / pattern.channelCount
            val start = with(density) { (30.dp + cellWidth * selectedChannel).roundToPx() }
            val end = with(density) { (30.dp + cellWidth * (selectedChannel + 1)).roundToPx() }
            val viewport = with(density) { maxWidth.roundToPx() }
            val target = PianoGeometry.revealOffset(
                start,
                end,
                viewport,
                horizontal.value,
                horizontal.maxValue,
            )
            horizontal.scrollTo(target)
        }
        val rowHeight = if (maxWidth < 600.dp) 30.dp else 22.dp
        Column(
            modifier = Modifier.horizontalScroll(horizontal).width(gridWidth)
                .fillMaxHeight().background(colors.surface),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().background(colors.surfaceContainerHigh),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("#", Modifier.width(30.dp), textAlign = TextAlign.Center, fontSize = 10.sp)
                repeat(pattern.channelCount) { channel ->
                    val color = if (channel == selectedChannel) {
                        colors.primary
                    } else {
                        colors.onSurface
                    }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        TrackerText("${channel + 1} NOTE", color, Modifier.weight(1f), 10.sp)
                        TrackerText("INS", color, Modifier.weight(1f), 10.sp)
                        if (showVolume) TrackerText("VOL", color, Modifier.weight(1f), 10.sp)
                        TrackerText("FX", color, Modifier.weight(1f), 10.sp)
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
            ) {
                items(pattern.rowCount) { row ->
                    val background = when {
                        row == playRow -> colors.primaryContainer.copy(alpha = 0.7f)
                        row == selectedRow -> colors.secondaryContainer.copy(alpha = 0.5f)
                        row % 4 == 0 -> colors.surfaceContainer
                        else -> colors.surface
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(rowHeight).background(background),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            hex(row, 2),
                            modifier = Modifier.width(30.dp),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center,
                            color = colors.onSurfaceVariant,
                        )
                        repeat(pattern.channelCount) { channel ->
                            val note = pattern.note(row, channel)
                            val sample = pattern.sample(row, channel)
                            val instrument = if (sample > 0) {
                                hex(sample, 2)
                            } else {
                                ".."
                            }
                            val command = pattern.effect(row, channel)
                            val effect = effectName(command)
                            val selected = row == selectedRow && channel == selectedChannel
                            val inBlock = selection?.contains(row, channel) == true
                            Row(
                                modifier = Modifier.weight(1f).fillMaxHeight()
                                    .background(
                                        when {
                                            selected -> colors.primaryContainer
                                            inBlock -> colors.secondaryContainer
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected || inBlock) {
                                            colors.primary
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .pointerInput(row, channel) {
                                        detectTapGestures(
                                            onTap = { latestSelect(row, channel) },
                                            onLongPress = { latestEffect(row, channel) },
                                        )
                                    }
                                    .semantics(mergeDescendants = true) {
                                        role = Role.Button
                                        onClick {
                                            latestSelect(row, channel)
                                            true
                                        }
                                        onLongClick {
                                            latestEffect(row, channel)
                                            true
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                TrackerText(
                                    trackerNoteName(note, format),
                                    colors.onSurface,
                                    Modifier.weight(1f),
                                )
                                TrackerText(instrument, colors.secondary, Modifier.weight(1f))
                                if (showVolume) {
                                    val volume = pattern.volume(row, channel)
                                    TrackerText(
                                        if (volume >= 0) hex(volume, 2) else "..",
                                        colors.secondary,
                                        Modifier.weight(1f),
                                    )
                                }
                                TrackerText(effect, colors.tertiary, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackerText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun PianoKeyboard(
    octave: Int,
    octaves: Int,
    format: TrackerFormat,
    scale: Int,
    pressedNotes: List<Int>,
    onNote: (Int) -> Unit,
    onRelease: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scalePitches = when (scale) {
        1 -> setOf(0, 2, 4, 5, 7, 9, 11)
        2 -> setOf(0, 2, 3, 5, 7, 8, 10)
        3 -> setOf(0, 2, 4, 6, 7, 9, 11)
        else -> emptySet()
    }
    val whites = PianoGeometry.whites
    val blacks = PianoGeometry.blacks
    val latestPress by rememberUpdatedState(onNote)
    val latestRelease by rememberUpdatedState(onRelease)
    BoxWithConstraints(
        modifier.pointerInput(octave, octaves) {
            fun pitchAt(x: Float, y: Float): Int? =
                PianoGeometry.hit(x / size.width, y / size.height, octave, octaves)

            awaitEachGesture {
                val touches = mutableMapOf<PointerId, Int?>()
                try {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pitch = pitchAt(down.position.x, down.position.y)
                    touches[down.id] = pitch
                    pitch?.let(latestPress)
                    down.consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.filter { !it.pressed }.forEach { change ->
                            val key = touches.remove(change.id)
                            if (key != null && key !in touches.values) latestRelease(key)
                        }
                        event.changes.filter { it.pressed && it.id !in touches }.forEach { change ->
                            val key = pitchAt(change.position.x, change.position.y)
                            if (key != null && key !in touches.values) latestPress(key)
                            touches[change.id] = key
                        }
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                } finally {
                    touches.values.filterNotNull().toSet().forEach(latestRelease)
                }
            }
        },
    ) {
        val whiteCount = PianoGeometry.whiteCount(octaves)
        val width = maxWidth / whiteCount
        val blackWidth = width * PianoGeometry.BLACK_WIDTH
        Row(Modifier.fillMaxSize()) {
            repeat(whiteCount) { index ->
                val pitch = encodePitch(octave * 12 + index / 7 * 12 + whites[index % 7])
                PianoKey(
                    pitch = pitch,
                    format = format,
                    black = false,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 1.dp),
                    onNote = onNote,
                    onRelease = onRelease,
                    pressed = pitch in pressedNotes,
                    highlighted = Math.floorMod(pitchSemitone(pitch), 12) in scalePitches,
                )
            }
        }
        repeat(octaves) { group ->
            blacks.forEach { (white, semitone) ->
                val pitch = encodePitch(octave * 12 + group * 12 + semitone)
                PianoKey(
                    pitch = pitch,
                    format = format,
                    black = true,
                    modifier = Modifier
                        .offset(x = width * (group * 7 + white + 1) - blackWidth / 2)
                        .width(blackWidth)
                        .fillMaxHeight(PianoGeometry.BLACK_HEIGHT),
                    onNote = onNote,
                    onRelease = onRelease,
                    pressed = pitch in pressedNotes,
                    highlighted = Math.floorMod(pitchSemitone(pitch), 12) in scalePitches,
                )
            }
        }
    }
}

@Composable
private fun PianoKey(
    pitch: Int,
    format: TrackerFormat,
    black: Boolean,
    modifier: Modifier,
    onNote: (Int) -> Unit,
    onRelease: (Int) -> Unit,
    pressed: Boolean,
    highlighted: Boolean
) {
    val latestOnNote by rememberUpdatedState(onNote)
    val latestRelease by rememberUpdatedState(onRelease)
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp)
    val color = when {
        pressed -> MaterialTheme.colorScheme.primary
        highlighted -> MaterialTheme.colorScheme.secondaryContainer
        black -> Color(0xff181818)
        else -> Color(0xfffaf7f2)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(color)
            .border(1.dp, Color(0xff555555), shape)
            .semantics {
                role = Role.Button
                contentDescription = noteName(pitch, format)
                onClick {
                    latestOnNote(pitch)
                    scope.launch {
                        kotlinx.coroutines.delay(250)
                        latestRelease(pitch)
                    }
                    true
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            noteName(pitch, format),
            modifier = Modifier.padding(bottom = 5.dp),
            color = when {
                pressed -> MaterialTheme.colorScheme.onPrimary
                highlighted -> MaterialTheme.colorScheme.onSecondaryContainer
                black -> Color.White
                else -> Color.Black
            },
            fontSize = if (black) 10.sp else 12.sp,
        )
    }
}

@Composable
private fun EffectDialog(
    initial: Int,
    format: TrackerFormat,
    onApply: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var native by rememberSaveable(initial) { mutableStateOf(isNativeEffect(initial)) }
    var value by rememberSaveable(initial) {
        mutableStateOf(if (initial == NO_EFFECT) "" else effectName(initial))
    }
    val command = if (native && value.length == 3) {
        val parameter = value.takeLast(2).toIntOrNull(16)
        val code = if (format == TrackerFormat.XM) {
            value.first().digitToIntOrNull(36)
        } else {
            value.first().takeIf { it in 'A'..'Z' }?.let { it - 'A' + 1 }
        }
        if (parameter == null || code == null) {
            null
        } else {
            runCatching { nativeEffect(format, code, parameter) }.getOrNull()
        }
    } else {
        value.toIntOrNull(16)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_effect_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.composer_effect_hint))
                if (format != TrackerFormat.MOD) {
                    FilterChip(
                        selected = native,
                        onClick = {
                            native = !native
                            value = ""
                        },
                        label = { Text("FX ${format.name}") },
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "C20" to R.string.composer_fx_volume,
                        "800" to R.string.composer_pan_left,
                        "880" to R.string.composer_pan_center,
                        "8FF" to R.string.composer_pan_right,
                        "103" to R.string.composer_fx_slide_up,
                        "203" to R.string.composer_fx_slide_down,
                        "447" to R.string.composer_fx_vibrato,
                        "037" to R.string.composer_fx_arpeggio,
                        "A03" to R.string.composer_fx_fade,
                        "C00" to R.string.composer_fx_cut,
                    ).forEach { (code, label) ->
                        AssistChip(
                            onClick = {
                                native = false
                                value = code
                            },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        val chars = if (native) {
                            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                        } else {
                            "0123456789ABCDEF"
                        }
                        value = it.uppercase().filter { char -> char in chars }.take(3)
                    },
                    label = {
                        Text(if (native) "FX ${format.name} (A00–ZFF)" else "FX (000–FFF)")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = command != null && value.length == 3,
                onClick = { command?.let(onApply) },
            ) { Text("OK") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onApply(NO_EFFECT) }) {
                    Text(stringResource(R.string.delete))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun ProjectSettings(
    project: TrackerProject,
    selectedPattern: Int,
    onEdit: ((TrackerProject) -> TrackerProject) -> Unit,
    onDismiss: () -> Unit
) {
    val canConvertToMod = project.initialSpeed == 6 &&
        project.customSamples.none { it.bitsPerSample == 16 } &&
        project.patterns.all { pattern ->
            pattern.noteVolumes.indices.all { cell ->
                pattern.noteVolumes[cell] < 0 || pattern.effects[cell] == NO_EFFECT
            }
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_project_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = project.name,
                    onValueChange = { name -> onEdit { it.copy(name = name.take(80)) } },
                    label = { Text(stringResource(R.string.composer_name)) },
                    singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TrackerFormat.entries.forEach { format ->
                        val stereoFormat = format == TrackerFormat.S3M || format == TrackerFormat.IT
                        val compatibleStereo = stereoFormat ||
                            project.customSamples.all { it.channels == 1 }
                        val hasXmSettings = project.customSamples.any {
                            it.xmSettings != XmInstrumentSettings()
                        } || project.xmLinearFrequency
                        val compatibleXm = format == TrackerFormat.XM || !hasXmSettings
                        val compatiblePatterns = project.patterns.all { pattern ->
                            (format.variableRows || pattern.rowCount == TRACK_ROWS) &&
                                pattern.notes.all(format::supportsNote) &&
                                pattern.effects.all(format::supportsEffect)
                        }
                        FilterChip(
                            selected = project.format == format,
                            enabled = project.channelCount <= format.maxEditableChannels &&
                                (format != TrackerFormat.MOD || canConvertToMod) &&
                                compatibleStereo && compatibleXm && compatiblePatterns,
                            onClick = {
                                if (format != project.format) {
                                    onEdit { current ->
                                        val patterns = if (format == TrackerFormat.MOD) {
                                            current.patterns.map { pattern ->
                                                pattern.copy(
                                                    effects = pattern.effects.mapIndexed { i, fx ->
                                                        val vol = pattern.noteVolumes[i]
                                                        if (vol >= 0) 0xc00 + vol else fx
                                                    },
                                                    noteVolumes = List(pattern.notes.size) { -1 },
                                                )
                                            }
                                        } else {
                                            current.patterns
                                        }
                                        current.copy(
                                            format = format,
                                            importedModule = false,
                                            patterns = patterns,
                                        )
                                    }
                                }
                            },
                            label = { Text(format.name) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.composer_channels, project.channelCount),
                        Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = project.channelCount > TRACK_CHANNELS &&
                            project.canResizeChannels(project.channelCount - 1),
                        onClick = { onEdit { it.resizeChannels(it.channelCount - 1) } },
                    ) { Text("−") }
                    TextButton(
                        enabled = project.channelCount < project.format.maxEditableChannels,
                        onClick = { onEdit { it.resizeChannels(it.channelCount + 1) } },
                    ) { Text("+") }
                }
                if (project.format.variableRows) {
                    val pattern = project.patterns[selectedPattern]
                    Text(stringResource(R.string.composer_pattern_rows, pattern.rowCount))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(16, 32, 48, 64, 96, 128, 192, MAX_PATTERN_ROWS).forEach { rows ->
                            FilterChip(
                                selected = pattern.rowCount == rows,
                                enabled = pattern.canResizeRows(rows),
                                onClick = {
                                    onEdit {
                                        it.editPattern(selectedPattern) { p -> p.resizeRows(rows) }
                                    }
                                },
                                label = { Text(rows.toString()) },
                            )
                        }
                    }
                }
                Text(stringResource(R.string.composer_bpm, project.bpm))
                Slider(
                    value = project.bpm.toFloat(),
                    valueRange = 32f..255f,
                    onValueChange = { bpm ->
                        onEdit {
                            it.copy(
                                bpm = bpm.toInt(),
                                importedModule = it.importedModule &&
                                    it.format != TrackerFormat.MOD,
                            )
                        }
                    },
                )
                if (project.format != TrackerFormat.MOD) {
                    Text(stringResource(R.string.composer_initial_speed, project.initialSpeed))
                    Slider(
                        value = project.initialSpeed.toFloat(),
                        valueRange = 1f..31f,
                        onValueChange = { speed ->
                            onEdit { it.copy(initialSpeed = speed.toInt()) }
                        },
                    )
                }
                if (project.format == TrackerFormat.XM) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.composer_linear_frequency),
                            Modifier.weight(1f),
                        )
                        Switch(
                            checked = project.xmLinearFrequency,
                            onCheckedChange = { linear ->
                                onEdit { it.copy(xmLinearFrequency = linear) }
                            },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.composer_sustain), Modifier.weight(1f))
                    Switch(
                        checked = project.sustainEmptyRows,
                        onCheckedChange = { sustain ->
                            onEdit { it.copy(sustainEmptyRows = sustain) }
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.composer_loop), Modifier.weight(1f))
                    Switch(
                        checked = project.loop,
                        onCheckedChange = { loop -> onEdit { it.copy(loop = loop) } },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun LiveMixControls(channels: Int) {
    var channel by remember(channels) { mutableIntStateOf(0) }
    var volume by remember { mutableIntStateOf(64) }
    var pan by remember { mutableIntStateOf(128) }
    var available by remember { mutableStateOf(false) }
    LaunchedEffect(channel, channels) {
        val mix = NativePlayer.channelMix(channel)
        available = mix >= 0
        if (available) {
            volume = (mix shr 9).coerceIn(0, 64)
            pan = (mix and 511).coerceIn(0, 256)
        }
    }
    Text(stringResource(R.string.composer_live_mix_hint))
    if (NativePlayer.renderingBackend != RenderingBackend.OPENMPT) {
        Text(stringResource(R.string.composer_live_mix_backend))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            enabled = channel > 0,
            onClick = { channel-- },
        ) { Text("‹") }
        Text("CH ${channel + 1} / $channels", modifier = Modifier.weight(1f))
        TextButton(
            enabled = channel + 1 < channels,
            onClick = { channel++ },
        ) { Text("›") }
    }
    Text("${stringResource(R.string.composer_fx_volume)}: $volume / 64")
    Slider(
        value = volume.toFloat(),
        enabled = available,
        onValueChange = { volume = it.toInt() },
        valueRange = 0f..64f,
        onValueChangeFinished = { NativePlayer.channelMix(channel, volume = volume) },
    )
    Text("${stringResource(R.string.composer_live_pan)}: ${pan - 128}")
    Slider(
        value = pan.toFloat(),
        enabled = available,
        onValueChange = { pan = it.toInt() },
        valueRange = 0f..256f,
        onValueChangeFinished = { NativePlayer.channelMix(channel, pan = pan) },
    )
}

@Composable
private fun MixerDialog(
    project: TrackerProject,
    onVolume: (Int, Int) -> Unit,
    onMute: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_mixer)) },
        modifier = if (wide) Modifier.widthIn(max = 680.dp).fillMaxWidth(0.9f) else Modifier,
        properties = DialogProperties(usePlatformDefaultWidth = !wide),
        text = {
            FlowRow(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                maxItemsInEachRow = if (wide) 2 else 1,
            ) {
                repeat(project.instrumentCount) { index ->
                    val volume = project.instrumentVolume(index)
                    var pending by remember(index, volume) { mutableFloatStateOf(volume.toFloat()) }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                instrumentLabel(project, index),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(pending.toInt().toString())
                            TextButton(onClick = { onMute(index) }) {
                                Text(
                                    stringResource(
                                        if (project.instrumentMuted(index)) {
                                            R.string.composer_unmute
                                        } else {
                                            R.string.composer_mute
                                        },
                                    ),
                                )
                            }
                        }
                        Slider(
                            value = pending,
                            onValueChange = { pending = it },
                            onValueChangeFinished = { onVolume(index, pending.toInt()) },
                            valueRange = 0f..64f,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun ArrangementDialog(
    project: TrackerProject,
    selectedPattern: Int,
    onEdit: ((TrackerProject) -> TrackerProject) -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_arrangement)) },
        text = {
            Column {
                FilledTonalButton(
                    onClick = { onEdit { it.appendOrder(selectedPattern) } },
                    enabled = project.order.size < 128,
                ) {
                    Text(stringResource(R.string.composer_append_pattern, selectedPattern + 1))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(project.order) { index, pattern ->
                        Surface(
                            onClick = { onSelect(pattern) },
                            shape = RoundedCornerShape(5.dp),
                            color = if (pattern == selectedPattern) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            Text(
                                "${index + 1} · ${hex(pattern, 2)}",
                                Modifier.padding(8.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                LazyColumn(Modifier.heightIn(max = 350.dp)) {
                    itemsIndexed(project.order) { index, pattern ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${index + 1}.  #${pattern + 1}",
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                enabled = index > 0,
                                onClick = { onEdit { it.moveOrder(index, -1) } },
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowUp,
                                    stringResource(R.string.composer_move_up),
                                )
                            }
                            IconButton(
                                enabled = index < project.order.lastIndex,
                                onClick = { onEdit { it.moveOrder(index, 1) } },
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    stringResource(R.string.composer_move_down),
                                )
                            }
                            IconButton(
                                enabled = project.order.size > 1,
                                onClick = { onEdit { it.removeOrder(index) } },
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    stringResource(R.string.composer_remove_order),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
