package com.lossydragon.modplayer.ui.screens.composer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.ComposerViewModel
import com.lossydragon.modplayer.composer.EMPTY_NOTE
import com.lossydragon.modplayer.composer.MAX_PATTERNS
import com.lossydragon.modplayer.composer.TRACK_CHANNELS
import com.lossydragon.modplayer.composer.TrackerPattern
import com.lossydragon.modplayer.composer.TrackerProject
import com.lossydragon.modplayer.composer.noteName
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
fun ComposerScreen(
    onNavigateToPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel = activityViewModel<ComposerViewModel>()
    val player = activityViewModel<PlayerViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playerState by player.state.collectAsStateWithLifecycle()
    val project = state.project
    var chosenPattern by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var channel by rememberSaveable { mutableIntStateOf(2) }
    var octave by rememberSaveable { mutableIntStateOf(1) }
    var note by rememberSaveable { mutableIntStateOf(12) }
    var showPiano by rememberSaveable { mutableStateOf(false) }
    var showMixer by rememberSaveable { mutableStateOf(false) }
    var showArrangement by rememberSaveable { mutableStateOf(false) }
    var newProject by rememberSaveable { mutableStateOf(false) }

    val patternIndex = chosenPattern.coerceIn(project.patterns.indices)
    val pattern = project.patterns[patternIndex]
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
            chosenPattern = 0
            page = 0
        }
    }
    val exportMod = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mod")
    ) { uri -> uri?.let { viewModel.export(it, true, modMessage) } }
    val filename = project.name.ifBlank { "Untitled" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    val previewActive = playerState.currentModule?.filePath
        ?.endsWith("/composer-preview.mod") == true

    val updateNote: (Int, Int, Int) -> Unit = { row, col, pitch ->
        val next = if (pattern.note(row, col) == pitch) EMPTY_NOTE else pitch
        viewModel.edit { it.withNote(patternIndex, row, col, next) }
        if (next != EMPTY_NOTE) viewModel.audition(col, next)
    }

    if (newProject) {
        AlertDialog(
            onDismissRequest = { newProject = false },
            title = { Text(stringResource(R.string.composer_new)) },
            text = { Text(stringResource(R.string.composer_new_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.edit { TrackerProject.starter() }
                    chosenPattern = 0
                    page = 0
                    newProject = false
                }) { Text(stringResource(R.string.composer_template)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { newProject = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(onClick = {
                        viewModel.edit { TrackerProject() }
                        chosenPattern = 0
                        page = 0
                        newProject = false
                    }) { Text(stringResource(R.string.composer_empty)) }
                }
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

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.ready) {
            CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            return@Column
        }
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.composer_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.composer_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = project.name,
                onValueChange = { value -> viewModel.edit { it.copy(name = value.take(80)) } },
                label = { Text(stringResource(R.string.composer_name)) },
                singleLine = true,
                enabled = !state.busy,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { newProject = true }, enabled = !state.busy) {
                    Text(stringResource(R.string.composer_new))
                }
                TextButton(
                    onClick = { openProject.launch(arrayOf("application/json", "text/plain")) },
                    enabled = !state.busy,
                ) { Text(stringResource(R.string.composer_open)) }
                TextButton(
                    onClick = { saveProject.launch("$filename.draktrack.json") },
                    enabled = !state.busy,
                ) { Text(stringResource(R.string.composer_save)) }
                TextButton(onClick = viewModel::undo, enabled = state.canUndo && !state.busy) {
                    Text(stringResource(R.string.composer_undo))
                }
                TextButton(onClick = viewModel::redo, enabled = state.canRedo && !state.busy) {
                    Text(stringResource(R.string.composer_redo))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        viewModel.playPreview { module, loop ->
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
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Text(stringResource(R.string.composer_play))
                }
                FilledTonalButton(
                    onClick = { exportMod.launch("$filename.mod") },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.composer_export)) }
            }
            if (previewActive) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = player::togglePlayPause) {
                        Text(
                            stringResource(
                                if (playerState.status == PlaybackStatus.PLAYING) {
                                    R.string.composer_pause
                                } else {
                                    R.string.composer_resume
                                }
                            )
                        )
                    }
                    TextButton(onClick = player::stop) {
                        Text(stringResource(R.string.composer_stop))
                    }
                    TextButton(onClick = onNavigateToPlayer) {
                        Text(stringResource(R.string.composer_view_player))
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            state.message?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(it, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.message(null) }) { Text("OK") }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.composer_bpm, project.bpm),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showMixer = true }) {
                    Text(stringResource(R.string.composer_mixer))
                }
                Text(stringResource(R.string.composer_loop))
                Switch(
                    checked = project.loop,
                    onCheckedChange = { value -> viewModel.edit { it.copy(loop = value) } },
                )
            }
            Slider(
                value = project.bpm.toFloat(),
                valueRange = 32f..255f,
                onValueChange = { value -> viewModel.edit { it.copy(bpm = value.toInt()) } },
            )

            Text(
                stringResource(R.string.composer_patterns),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                project.patterns.indices.forEach { index ->
                    FilterChip(
                        selected = patternIndex == index,
                        onClick = { chosenPattern = index },
                        label = { Text((index + 1).toString()) },
                    )
                }
                AssistChip(
                    enabled = project.patterns.size < MAX_PATTERNS && project.order.size < 128,
                    onClick = {
                        viewModel.edit { it.addPattern() }
                        chosenPattern = project.patterns.size
                    },
                    label = { Text("+") },
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    enabled = project.patterns.size < MAX_PATTERNS && project.order.size < 128,
                    onClick = {
                        viewModel.edit { it.duplicatePattern(patternIndex) }
                        chosenPattern = project.patterns.size
                    },
                ) {
                    Text(stringResource(R.string.composer_duplicate_pattern))
                }
                FilledTonalButton(onClick = { showArrangement = true }) {
                    Text(stringResource(R.string.composer_arrangement))
                }
            }
            Text(
                stringResource(
                    R.string.composer_order,
                    project.order.joinToString(" · ") { (it + 1).toString() },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                channelLabels.forEachIndexed { index, label ->
                    FilterChip(
                        modifier = Modifier.weight(1f),
                        selected = channel == index,
                        onClick = { channel = index },
                        label = {
                            Text(
                                stringResource(label),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            Keyboard(
                octave = octave,
                note = note,
                onOctave = { octave = it },
                onNote = {
                    note = it
                    viewModel.audition(channel, it)
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(4) { index ->
                    FilterChip(
                        modifier = Modifier.weight(1f),
                        selected = page == index,
                        onClick = { page = index },
                        label = { Text("${index * 16 + 1}–${index * 16 + 16}") },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showPiano,
                    onClick = { showPiano = false },
                    label = { Text(stringResource(R.string.composer_steps)) },
                )
                FilterChip(
                    selected = showPiano,
                    onClick = { showPiano = true },
                    label = { Text(stringResource(R.string.composer_piano_roll)) },
                )
            }
            if (showPiano) {
                PianoRoll(
                    pattern = pattern,
                    page = page,
                    channel = channel,
                    octave = octave,
                    onNote = { row, pitch -> updateNote(row, channel, pitch) },
                )
            } else {
                StepGrid(
                    pattern = pattern,
                    page = page,
                    onStep = { row, col ->
                        channel = col
                        updateNote(row, col, if (col < 2) 12 else note)
                    },
                )
            }
        }
    }
}

@Composable
private fun Keyboard(
    octave: Int,
    note: Int,
    onOctave: (Int) -> Unit,
    onNote: (Int) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.composer_keyboard, noteName(note)),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onOctave(octave - 1) }, enabled = octave > 0) { Text("−") }
        Text((octave + 2).toString())
        TextButton(onClick = { onOctave(octave + 1) }, enabled = octave < 2) { Text("+") }
    }
    repeat(2) { half ->
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(6) { index ->
                val pitch = octave * 12 + half * 6 + index
                val selected = note == pitch
                Surface(
                    modifier = Modifier.weight(1f).height(42.dp).clickable { onNote(pitch) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(noteName(pitch), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
    }
}

@Composable
private fun StepGrid(
    pattern: TrackerPattern,
    page: Int,
    onStep: (Int, Int) -> Unit
) {
    repeat(16) { step ->
        val row = page * 16 + step
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (row + 1).toString().padStart(2, '0'),
                modifier = Modifier.width(28.dp),
                style = MaterialTheme.typography.labelMedium,
            )
            repeat(TRACK_CHANNELS) { column ->
                val note = pattern.note(row, column)
                NoteCell(
                    modifier = Modifier.weight(1f),
                    occupied = note != EMPTY_NOTE,
                    label = if (column < 2 && note != EMPTY_NOTE) "●" else noteName(note),
                    description = stringResource(
                        R.string.composer_cell,
                        row + 1,
                        stringResource(channelLabels[column]),
                        noteName(note),
                    ),
                    onClick = { onStep(row, column) },
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
    }
}

@Composable
private fun PianoRoll(
    pattern: TrackerPattern,
    page: Int,
    channel: Int,
    octave: Int,
    onNote: (Int, Int) -> Unit
) {
    val scroll = rememberScrollState()
    Row {
        Column {
            repeat(12) { index ->
                Box(
                    modifier = Modifier.width(40.dp).height(32.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { Text(noteName(octave * 12 + 11 - index)) }
            }
        }
        Column(modifier = Modifier.horizontalScroll(scroll)) {
            repeat(12) { index ->
                val pitch = octave * 12 + 11 - index
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(16) { step ->
                        val row = page * 16 + step
                        NoteCell(
                            modifier = Modifier.width(34.dp),
                            occupied = pattern.note(row, channel) == pitch,
                            label = "",
                            description = stringResource(
                                R.string.composer_cell,
                                row + 1,
                                stringResource(channelLabels[channel]),
                                noteName(pitch),
                            ),
                            onClick = { onNote(row, pitch) },
                            height = 30.dp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun NoteCell(
    occupied: Boolean,
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp
) {
    Surface(
        modifier = modifier
            .height(height)
            .semantics {
                contentDescription = description
                selected = occupied
            }
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = if (occupied) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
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
                channelLabels.forEachIndexed { index, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(label), modifier = Modifier.weight(1f))
                        Text(project.volumes[index].toString())
                        TextButton(onClick = { onMute(index) }) {
                            Text(
                                stringResource(
                                    if (project.muted[index]) {
                                        R.string.composer_unmute
                                    } else {
                                        R.string.composer_mute
                                    }
                                )
                            )
                        }
                    }
                    Slider(
                        value = project.volumes[index].toFloat(),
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
