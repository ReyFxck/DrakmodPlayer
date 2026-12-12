package com.lossydragon.modplayer.ui.screens.composer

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
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.ComposerViewModel
import com.lossydragon.modplayer.composer.EMPTY_NOTE
import com.lossydragon.modplayer.composer.HOLD_NOTE
import com.lossydragon.modplayer.composer.MAX_PATTERNS
import com.lossydragon.modplayer.composer.NO_EFFECT
import com.lossydragon.modplayer.composer.TRACK_CHANNELS
import com.lossydragon.modplayer.composer.TRACK_ROWS
import com.lossydragon.modplayer.composer.TrackerBlock
import com.lossydragon.modplayer.composer.TrackerPattern
import com.lossydragon.modplayer.composer.TrackerProject
import com.lossydragon.modplayer.composer.TrackerRange
import com.lossydragon.modplayer.composer.noteName
import com.lossydragon.modplayer.composer.trackerNoteName
import com.lossydragon.modplayer.player.PlaybackStatus
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.ui.activityViewModel
import kotlinx.collections.immutable.persistentListOf

private val channelLabels = listOf(
    R.string.composer_kick,
    R.string.composer_snare,
    R.string.composer_bass,
    R.string.composer_lead,
)

@Composable
internal fun instrumentLabel(project: TrackerProject, index: Int): String =
    if (index < TRACK_CHANNELS) {
        stringResource(channelLabels[index])
    } else {
        project.customSamples[index - TRACK_CHANNELS].name.ifBlank {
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
    var chosenPattern by rememberSaveable { mutableIntStateOf(0) }
    var row by rememberSaveable { mutableIntStateOf(0) }
    var channel by rememberSaveable { mutableIntStateOf(2) }
    var octave by rememberSaveable { mutableIntStateOf(0) }
    var selectedSample by rememberSaveable { mutableIntStateOf(3) }
    val sample = selectedSample.coerceIn(1, project.instrumentCount)
    var instrumentEditorIndex by rememberSaveable { mutableIntStateOf(2) }
    var showInstruments by rememberSaveable { mutableStateOf(false) }
    var replaceSampleIndex by rememberSaveable { mutableIntStateOf(-1) }
    var step by rememberSaveable { mutableIntStateOf(1) }
    var record by rememberSaveable { mutableStateOf(true) }
    var pianoVisible by rememberSaveable { mutableStateOf(true) }
    var showMixer by rememberSaveable { mutableStateOf(false) }
    var showArrangement by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEffect by rememberSaveable { mutableStateOf(false) }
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
    val selection = if (selectingBlock) {
        TrackerRange.between(anchorRow, anchorChannel, row, channel)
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
            row = 0
        }
    }
    val exportMod = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mod")
    ) { uri -> uri?.let { viewModel.export(it, true, modMessage) } }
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
    val filename = project.name.ifBlank { "Untitled" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    val previewActive = playerState.currentModule?.filePath
        ?.endsWith("/composer-preview.mod") == true
    val playing = previewActive && playerState.status == PlaybackStatus.PLAYING
    val loading = previewActive && playerState.status == PlaybackStatus.LOADING
    val playRow = if (previewActive && frame.pattern == patternIndex) frame.row else -1

    fun selectCell(r: Int, c: Int) {
        row = r
        channel = c
    }

    fun openEffect(r: Int, c: Int) {
        selectingBlock = false
        selectCell(r, c)
        effectRow = r
        effectChannel = c
        showEffect = true
    }

    fun enterNote(pitch: Int) {
        if (state.busy || !state.ready) return
        val instrument = selectedSample.coerceIn(1, project.instrumentCount)
        viewModel.audition(instrument - 1, pitch)
        if (record) {
            selectingBlock = false
            viewModel.edit { it.withNote(patternIndex, row, channel, pitch, instrument) }
            row = (row + step).coerceAtMost(TRACK_ROWS - 1)
        }
    }

    LaunchedEffect(patternIndex) {
        selectingBlock = false
    }

    LaunchedEffect(project.instrumentCount) {
        clipboard = null
    }

    LaunchedEffect(row, patternIndex) {
        val visible = listState.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == row }) listState.scrollToItem(row)
    }

    LaunchedEffect(playRow, playing) {
        if (playing && playRow in 0 until TRACK_ROWS &&
            listState.layoutInfo.visibleItemsInfo.none { it.index == playRow }
        ) {
            listState.scrollToItem(playRow)
        }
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
                    row = 0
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
                        row = 0
                        newProject = false
                    }) { Text(stringResource(R.string.composer_empty)) }
                }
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
            onUse = { index ->
                selectedSample = index + 1
                viewModel.audition(index, 12)
                showInstruments = false
            },
            onDismiss = {
                viewModel.stopAudition()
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

    if (showArrangement) {
        ArrangementDialog(
            project = project,
            selectedPattern = patternIndex,
            onEdit = viewModel::edit,
            onDismiss = { showArrangement = false },
        )
    }

    if (showSettings) {
        ProjectSettings(
            project = project,
            onEdit = viewModel::edit,
            onDismiss = { showSettings = false },
        )
    }

    if (showEffect) {
        EffectDialog(
            initial = pattern.effect(effectRow, effectChannel),
            onApply = { command ->
                viewModel.edit { p ->
                    p.editPattern(patternIndex) { it.withEffect(effectRow, effectChannel, command) }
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
        Row(
            modifier = Modifier.height(42.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.desc_back_button))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    project.name.ifBlank { stringResource(R.string.untitled) },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "MOD · 4 CH  |  ${project.bpm} BPM",
                    style = MaterialTheme.typography.labelSmall,
                )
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
                        text = { Text(stringResource(R.string.composer_new)) },
                        onClick = close { newProject = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.composer_open)) },
                        onClick = close { openProject.launch(arrayOf("application/json")) },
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
                        text = { Text(stringResource(R.string.composer_mixer)) },
                        onClick = close { showMixer = true },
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

        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                                row = 0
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
                            row = 0
                            patternMenu = false
                        },
                    )
                }
            }
            Box {
                TextButton(onClick = { sampleMenu = true }) {
                    Text(
                        "${hex(sample, 2)} ${instrumentLabel(project, sample - 1)} ▾",
                        modifier = Modifier.widthIn(max = 155.dp),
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
                        enabled = clipboard?.fits(row, channel, project.instrumentCount) == true,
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
                    listOf(-12, -1, 1, 12).forEach { semitones ->
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.composer_transpose, semitones))
                            },
                            enabled = pattern.canTranspose(editRange, semitones),
                            onClick = {
                                viewModel.edit { p ->
                                    p.editPattern(patternIndex) {
                                        it.transpose(editRange, semitones)
                                    }
                                }
                                blockMenu = false
                            },
                        )
                    }
                }
            }
            TextButton(onClick = { openEffect(row, channel) }) { Text("FX") }
            TextButton(onClick = {
                viewModel.edit { it.withNote(patternIndex, row, channel, HOLD_NOTE) }
                row = (row + step).coerceAtMost(TRACK_ROWS - 1)
            }) { Text(stringResource(R.string.composer_hold)) }
            TextButton(onClick = {
                viewModel.edit { p ->
                    p.editPattern(patternIndex) { it.clearBlock(editRange) }
                }
            }) { Text(stringResource(R.string.delete)) }
        }

        TrackerGrid(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            pattern = pattern,
            selectedRow = row,
            selectedChannel = channel,
            selection = selection,
            playRow = playRow,
            listState = listState,
            onSelect = ::selectCell,
            onEffect = ::openEffect,
        )

        Row(
            modifier = Modifier.height(30.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pitch = pattern.note(row, channel)
            val selectedNote = trackerNoteName(pitch)
            val cellInstrument = if (pitch >= 0) hex(pattern.sample(row, channel), 2) else ".."
            Text(
                "CH ${channel + 1} · ${hex(row, 2)} · $selectedNote $cellInstrument",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
            )
            TextButton(onClick = { pianoVisible = !pianoVisible }) {
                Text(stringResource(R.string.composer_piano))
            }
            TextButton(enabled = octave > 0, onClick = { octave-- }) { Text("−") }
            Text("C${octave + 2}–B${octave + 3}", style = MaterialTheme.typography.labelMedium)
            TextButton(enabled = octave < 1, onClick = { octave++ }) { Text("+") }
        }
        if (pianoVisible) {
            PianoKeyboard(
                octave = octave,
                onNote = ::enterNote,
                modifier = Modifier.fillMaxWidth().height(88.dp),
            )
        }
    }
}

private fun hex(value: Int, length: Int): String =
    value.toString(16).uppercase().padStart(length, '0')

@Composable
private fun TrackerGrid(
    pattern: TrackerPattern,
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
    Column(modifier = modifier.clip(RoundedCornerShape(6.dp)).background(colors.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(colors.surfaceContainerHigh),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("#", Modifier.width(30.dp), textAlign = TextAlign.Center, fontSize = 10.sp)
            repeat(TRACK_CHANNELS) { channel ->
                val color = if (channel == selectedChannel) colors.primary else colors.onSurface
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    TrackerText("${channel + 1} NOTE", color, Modifier.weight(1f), 10.sp)
                    TrackerText("INS", color, Modifier.weight(1f), 10.sp)
                    TrackerText("FX", color, Modifier.weight(1f), 10.sp)
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).pointerInput(listState) {
                // Hit-test the actual visible row, not enlarged overlapping touch targets.
                fun target(x: Float, y: Float): Pair<Int, Int>? {
                    val start = 30.dp.toPx()
                    if (x < start || x >= size.width || y < 0 || y >= size.height) return null
                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                        y >= it.offset && y < it.offset + it.size
                    } ?: return null
                    val channel = ((x - start) * TRACK_CHANNELS / (size.width - start))
                        .toInt().coerceIn(0, TRACK_CHANNELS - 1)
                    return item.index to channel
                }
                detectTapGestures(
                    onTap = { point ->
                        target(point.x, point.y)?.let { (r, c) -> latestSelect(r, c) }
                    },
                    onLongPress = { point ->
                        target(point.x, point.y)?.let { (r, c) -> latestEffect(r, c) }
                    },
                )
            },
        ) {
            items(TRACK_ROWS) { row ->
                val background = when {
                    row == playRow -> colors.primaryContainer.copy(alpha = 0.7f)
                    row == selectedRow -> colors.secondaryContainer.copy(alpha = 0.5f)
                    row % 4 == 0 -> colors.surfaceContainer
                    else -> colors.surface
                }
                Row(
                    modifier = Modifier.fillMaxWidth().height(22.dp).background(background),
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
                    repeat(TRACK_CHANNELS) { channel ->
                        val note = pattern.note(row, channel)
                        val instrument = if (note >= 0) {
                            hex(pattern.sample(row, channel), 2)
                        } else {
                            ".."
                        }
                        val command = pattern.effect(row, channel)
                        val effect = if (command == NO_EFFECT) "..." else hex(command, 3)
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
                                trackerNoteName(note),
                                colors.onSurface,
                                Modifier.weight(1f),
                            )
                            TrackerText(instrument, colors.secondary, Modifier.weight(1f))
                            TrackerText(effect, colors.tertiary, Modifier.weight(1f))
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
    onNote: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val whites = listOf(0, 2, 4, 5, 7, 9, 11)
    val blacks = listOf(0 to 1, 1 to 3, 3 to 6, 4 to 8, 5 to 10)
    BoxWithConstraints(modifier) {
        val width = maxWidth / 14
        val blackWidth = width * 0.62f
        Row(Modifier.fillMaxSize()) {
            repeat(14) { index ->
                val pitch = octave * 12 + index / 7 * 12 + whites[index % 7]
                PianoKey(
                    pitch = pitch,
                    black = false,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 1.dp),
                    onNote = onNote,
                )
            }
        }
        repeat(2) { group ->
            blacks.forEach { (white, semitone) ->
                val pitch = octave * 12 + group * 12 + semitone
                PianoKey(
                    pitch = pitch,
                    black = true,
                    modifier = Modifier
                        .offset(x = width * (group * 7 + white + 1) - blackWidth / 2)
                        .width(blackWidth)
                        .fillMaxHeight(0.62f),
                    onNote = onNote,
                )
            }
        }
    }
}

@Composable
private fun PianoKey(
    pitch: Int,
    black: Boolean,
    modifier: Modifier,
    onNote: (Int) -> Unit
) {
    val latestOnNote by rememberUpdatedState(onNote)
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp)
    val color = when {
        pressed -> MaterialTheme.colorScheme.primary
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
                contentDescription = noteName(pitch)
                onClick {
                    latestOnNote(pitch)
                    true
                }
            }
            .pointerInput(pitch) {
                detectTapGestures(onPress = {
                    pressed = true
                    latestOnNote(pitch)
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                    }
                })
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            noteName(pitch),
            modifier = Modifier.padding(bottom = 5.dp),
            color = if (black || pressed) Color.White else Color.Black,
            fontSize = if (black) 10.sp else 12.sp,
        )
    }
}

@Composable
private fun EffectDialog(initial: Int, onApply: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by rememberSaveable(initial) {
        mutableStateOf(if (initial == NO_EFFECT) "" else hex(initial, 3))
    }
    val command = value.toIntOrNull(16)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_effect_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.composer_effect_hint))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "C20" to R.string.composer_fx_volume,
                        "103" to R.string.composer_fx_slide_up,
                        "203" to R.string.composer_fx_slide_down,
                        "447" to R.string.composer_fx_vibrato,
                        "037" to R.string.composer_fx_arpeggio,
                        "A03" to R.string.composer_fx_fade,
                        "C00" to R.string.composer_fx_cut,
                    ).forEach { (code, label) ->
                        AssistChip(
                            onClick = { value = code },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it.uppercase().filter { char -> char in "0123456789ABCDEF" }.take(3)
                    },
                    label = { Text("FX (000–FFF)") },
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
    onEdit: ((TrackerProject) -> TrackerProject) -> Unit,
    onDismiss: () -> Unit
) {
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
                Text(stringResource(R.string.composer_bpm, project.bpm))
                Slider(
                    value = project.bpm.toFloat(),
                    valueRange = 32f..255f,
                    onValueChange = { bpm -> onEdit { it.copy(bpm = bpm.toInt()) } },
                )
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
private fun MixerDialog(
    project: TrackerProject,
    onVolume: (Int, Int) -> Unit,
    onMute: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_mixer)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                repeat(project.instrumentCount) { index ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(instrumentLabel(project, index), modifier = Modifier.weight(1f))
                        Text(project.instrumentVolume(index).toString())
                        TextButton(onClick = { onMute(index) }) {
                            Text(
                                stringResource(
                                    if (project.instrumentMuted(index)) {
                                        R.string.composer_unmute
                                    } else {
                                        R.string.composer_mute
                                    }
                                )
                            )
                        }
                    }
                    Slider(
                        value = project.instrumentVolume(index).toFloat(),
                        onValueChange = { onVolume(index, it.toInt()) },
                        valueRange = 0f..64f,
                    )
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
