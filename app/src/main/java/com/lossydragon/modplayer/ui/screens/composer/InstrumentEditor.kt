package com.lossydragon.modplayer.ui.screens.composer

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.MAX_INSTRUMENTS
import com.lossydragon.modplayer.composer.MOD_SAMPLE_RATE
import com.lossydragon.modplayer.composer.ModExporter
import com.lossydragon.modplayer.composer.SampleAsset
import com.lossydragon.modplayer.composer.SampleLibrary
import com.lossydragon.modplayer.composer.TrackerFormat
import com.lossydragon.modplayer.composer.TrackerProject
import com.lossydragon.modplayer.composer.XmEnvelope
import com.lossydragon.modplayer.composer.XmEnvelopePoint
import com.lossydragon.modplayer.composer.XmInstrumentSettings
import com.lossydragon.modplayer.composer.XmSampleLayer
import com.lossydragon.modplayer.composer.encodePitch
import com.lossydragon.modplayer.composer.noteName

@Composable
internal fun InstrumentEditor(
    project: TrackerProject,
    index: Int,
    busy: Boolean,
    message: String?,
    onClearMessage: () -> Unit,
    onSelect: (Int) -> Unit,
    onEdit: ((TrackerProject) -> TrackerProject) -> Unit,
    onAudition: (Int, Int) -> Unit,
    onStop: () -> Unit,
    onImport: (Int?) -> Unit,
    onRecord: () -> Unit,
    onUse: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val instrument = remember(project, index) { ModExporter.instrument(project, index) }
    val sample = project.customSamples.getOrNull(index - project.factoryCount)
    val canAdd = project.instrumentCount < MAX_INSTRUMENTS && !busy
    var libraryOpen by remember { mutableStateOf(false) }
    var synthOpen by remember { mutableStateOf(false) }
    var spectrumOpen by remember { mutableStateOf(false) }
    if (synthOpen) {
        SynthDialog(
            onCreate = { generated ->
                onStop()
                onEdit { it.addSample(generated) }
                onSelect(project.instrumentCount)
                synthOpen = false
            },
            onDismiss = { synthOpen = false },
        )
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(10.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.composer_instruments) +
                            " ${project.instrumentCount}/$MAX_INSTRUMENTS",
                        modifier = if (compact) Modifier.fillMaxWidth() else Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Box {
                        TextButton(enabled = canAdd, onClick = { libraryOpen = true }) {
                            Text(stringResource(R.string.composer_sound_library))
                        }
                        DropdownMenu(
                            expanded = libraryOpen,
                            onDismissRequest = { libraryOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.composer_synth)) },
                                onClick = {
                                    libraryOpen = false
                                    synthOpen = true
                                },
                            )
                            SampleLibrary.names.forEachIndexed { slot, name ->
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = {
                                        onEdit { it.addSample(SampleLibrary.create(slot)) }
                                        onSelect(project.instrumentCount)
                                        libraryOpen = false
                                    },
                                )
                            }
                        }
                    }
                    TextButton(enabled = canAdd, onClick = onRecord) {
                        Text(stringResource(R.string.composer_record_sample))
                    }
                    TextButton(enabled = canAdd, onClick = { onImport(null) }) {
                        Text(stringResource(R.string.composer_import_wav))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, stringResource(R.string.cancel))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message, modifier = Modifier.weight(1f), maxLines = 2)
                        TextButton(onClick = onClearMessage) { Text("OK") }
                    }
                }
                val details: @Composable (Modifier) -> Unit = { detailModifier ->
                    Column(
                        modifier = detailModifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (sample != null) {
                            OutlinedTextField(
                                value = sample.name,
                                onValueChange = { name ->
                                    onEdit { p ->
                                        p.editSample(index) { it.copy(name = name.take(80)) }
                                    }
                                },
                                enabled = !busy,
                                label = { Text(stringResource(R.string.composer_name)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                instrumentLabel(project, index),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        SampleWaveform(
                            data = sample?.pcm ?: instrument.data,
                            loopStart = sample?.loopStart ?: instrument.loopStart,
                            loopEnd = sample?.loopEnd ?: instrument.loopEnd,
                            modifier = Modifier.fillMaxWidth().height(68.dp),
                        )
                        TextButton(onClick = { spectrumOpen = !spectrumOpen }) {
                            Text(stringResource(R.string.composer_spectrum))
                        }
                        if (spectrumOpen) {
                            SampleSpectrum(
                                sample?.pcm ?: instrument.data,
                                Modifier.fillMaxWidth().height(64.dp),
                            )
                            Text(
                                stringResource(R.string.composer_spectrogram),
                                style = MaterialTheme.typography.labelSmall,
                            )
                            SampleSpectrogram(
                                sample?.pcm ?: instrument.data,
                                Modifier.fillMaxWidth().height(72.dp),
                            )
                        }
                        Text(
                            stringResource(
                                R.string.composer_sample_detail,
                                instrument.nativeData.size,
                                instrument.data.size * 1000 / MOD_SAMPLE_RATE,
                                instrument.bitsPerSample,
                            ) + if (instrument.channels == 2) " · Stereo" else "",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(
                                enabled = !busy,
                                onClick = {
                                    val duration = if (instrument.loop) {
                                        2000
                                    } else {
                                        instrument.data.size * 1000 / MOD_SAMPLE_RATE
                                    }
                                    onAudition(index, duration.coerceIn(250, 16_000))
                                },
                            ) { Text(stringResource(R.string.composer_listen_sample)) }
                            TextButton(onClick = onStop) {
                                Text(stringResource(R.string.composer_stop))
                            }
                            if (sample == null) {
                                TextButton(
                                    enabled = canAdd,
                                    onClick = {
                                        val copy = SampleAsset.fromPcm(
                                            instrument.name,
                                            instrument.data,
                                        ).copy(
                                            volume = project.instrumentVolume(index),
                                            loopEnabled = instrument.loop,
                                        )
                                        onEdit { it.addSample(copy) }
                                        onSelect(project.instrumentCount)
                                    },
                                ) { Text(stringResource(R.string.composer_clone_sample)) }
                            } else {
                                TextButton(
                                    enabled = !busy,
                                    onClick = { onImport(index) },
                                ) { Text(stringResource(R.string.composer_replace_wav)) }
                                TextButton(
                                    enabled = !busy && project.canRemoveSample(index),
                                    onClick = {
                                        onStop()
                                        onEdit { it.removeSample(index) }
                                        onSelect((index - 1).coerceAtLeast(0))
                                    },
                                ) { Text(stringResource(R.string.delete)) }
                            }
                        }
                        CommitSlider(
                            label = stringResource(R.string.composer_fx_volume),
                            value = project.instrumentVolume(index),
                            range = 0..64,
                            enabled = !busy,
                            onCommit = { volume -> onEdit { it.withVolume(index, volume) } },
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.composer_mute),
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = project.instrumentMuted(index),
                                enabled = !busy,
                                onCheckedChange = { onEdit { it.toggleMute(index) } },
                            )
                        }
                        if (sample != null) {
                            val hasLayers = sample.xmSettings.layers.isNotEmpty()
                            val canEditXm = !sample.emptySlot || hasLayers
                            if (project.format == TrackerFormat.XM && canEditXm) {
                                val settings = sample.xmSettings
                                XmLayersEditor(
                                    project = project,
                                    instrumentIndex = index,
                                    settings = settings,
                                    enabled = !busy,
                                    onChange = { updated ->
                                        onEdit { p ->
                                            p.editSample(index) { it.copy(xmSettings = updated) }
                                        }
                                    },
                                )
                                listOf(false, true).forEach { pan ->
                                    XmEnvelopeEditor(
                                        envelope = if (pan) settings.pan else settings.volume,
                                        label = stringResource(
                                            if (pan) {
                                                R.string.composer_pan_envelope
                                            } else {
                                                R.string.composer_volume_envelope
                                            }
                                        ),
                                        enabled = !busy,
                                        onChange = { envelope ->
                                            onEdit { p ->
                                                p.editSample(index) {
                                                    val old = it.xmSettings
                                                    val settings = if (pan) {
                                                        old.copy(pan = envelope)
                                                    } else {
                                                        old.copy(volume = envelope)
                                                    }
                                                    it.copy(xmSettings = settings)
                                                }
                                            }
                                        },
                                    )
                                }
                                listOf(
                                    Triple("Vibrato type", settings.vibratoType, 0..3),
                                    Triple("Vibrato sweep", settings.vibratoSweep, 0..255),
                                    Triple("Vibrato depth", settings.vibratoDepth, 0..15),
                                    Triple("Vibrato rate", settings.vibratoRate, 0..63),
                                ).forEachIndexed { field, (label, value, range) ->
                                    CommitSlider(
                                        label = label,
                                        value = value,
                                        range = range,
                                        enabled = !busy,
                                        onCommit = { new ->
                                            onEdit { p ->
                                                p.editSample(index) { asset ->
                                                    val old = asset.xmSettings
                                                    val updated = when (field) {
                                                        0 -> old.copy(vibratoType = new)
                                                        1 -> old.copy(vibratoSweep = new)
                                                        2 -> old.copy(vibratoDepth = new)
                                                        else -> old.copy(vibratoRate = new)
                                                    }
                                                    asset.copy(xmSettings = updated)
                                                }
                                            }
                                        },
                                    )
                                }
                                CommitSlider(
                                    label = stringResource(R.string.composer_fadeout),
                                    value = settings.fadeout,
                                    range = 0..65535,
                                    enabled = !busy,
                                    onCommit = { value ->
                                        onEdit { p ->
                                            p.editSample(index) {
                                                val updated = it.xmSettings.copy(fadeout = value)
                                                it.copy(xmSettings = updated)
                                            }
                                        }
                                    },
                                )
                            }
                            CommitSlider(
                                label = stringResource(R.string.composer_finetune),
                                value = sample.finetune,
                                range = -8..7,
                                enabled = !busy,
                                onCommit = { tune ->
                                    onEdit { p -> p.editSample(index) { it.copy(finetune = tune) } }
                                },
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.composer_loop),
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = sample.loopEnabled,
                                    enabled = !busy && sample.loopEnd - sample.loopStart >= 4,
                                    onCheckedChange = { enabled ->
                                        onEdit { p ->
                                            p.editSample(index) { it.copy(loopEnabled = enabled) }
                                        }
                                    },
                                )
                            }
                            CommitSlider(
                                label = stringResource(R.string.composer_loop_start),
                                value = sample.loopStart,
                                range = 0..(sample.loopEnd - sample.minimumRange),
                                quantum = 2,
                                enabled = !busy,
                                onCommit = { value ->
                                    onEdit { p -> p.editSample(index) { it.withLoopStart(value) } }
                                },
                            )
                            CommitSlider(
                                label = stringResource(R.string.composer_loop_end),
                                value = sample.loopEnd,
                                range = (sample.loopStart + sample.minimumRange)..sample.size,
                                quantum = 2,
                                enabled = !busy,
                                onCommit = { value ->
                                    onEdit { p -> p.editSample(index) { it.withLoopEnd(value) } }
                                },
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.cropToLoop() } }
                                    },
                                ) { Text(stringResource(R.string.composer_crop_sample)) }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.normalize() } }
                                    },
                                ) { Text(stringResource(R.string.composer_normalize_sample)) }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.reverse() } }
                                    },
                                ) { Text(stringResource(R.string.composer_reverse_sample)) }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.fade(true) } }
                                    },
                                ) { Text(stringResource(R.string.composer_sample_fade_in)) }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.fade(false) } }
                                    },
                                ) { Text(stringResource(R.string.composer_sample_fade_out)) }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.removeDcOffset() } }
                                    },
                                ) { Text(stringResource(R.string.composer_sample_remove_dc)) }
                                TextButton(
                                    enabled = !busy && sample.loopEnabled,
                                    onClick = {
                                        onEdit { p -> p.editSample(index) { it.snapLoop() } }
                                    },
                                ) { Text(stringResource(R.string.composer_sample_snap_loop)) }
                            }
                        }
                    }
                }
                if (compact) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val pickerState = rememberLazyListState()
                        LaunchedEffect(index) {
                            val visible = pickerState.layoutInfo.visibleItemsInfo
                            if (visible.none { it.index == index }) pickerState.scrollToItem(index)
                        }
                        LazyRow(
                            state = pickerState,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(project.instrumentCount) { slot ->
                                InstrumentChoice(
                                    project,
                                    slot,
                                    slot == index,
                                    {
                                        onStop()
                                        onSelect(slot)
                                    },
                                    Modifier.width(125.dp),
                                )
                            }
                        }
                        details(Modifier.weight(1f).fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LazyColumn(
                            modifier = Modifier.width(142.dp).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items(project.instrumentCount) { slot ->
                                InstrumentChoice(
                                    project,
                                    slot,
                                    slot == index,
                                    {
                                        onStop()
                                        onSelect(slot)
                                    },
                                    Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        details(Modifier.weight(1f).fillMaxHeight())
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(
                        enabled = !busy,
                        onClick = {
                            onStop()
                            onUse(index)
                        },
                    ) {
                        Text(stringResource(R.string.composer_use_sample))
                    }
                }
            }
        }
    }
}

@Composable
private fun InstrumentChoice(
    project: TrackerProject,
    slot: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Text(
            "${(slot + 1).toString(16).uppercase().padStart(2, '0')} " +
                instrumentLabel(project, slot),
            modifier = Modifier.padding(8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun XmLayersEditor(
    project: TrackerProject,
    instrumentIndex: Int,
    settings: XmInstrumentSettings,
    enabled: Boolean,
    onChange: (XmInstrumentSettings) -> Unit
) {
    var expanded by remember(instrumentIndex) { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var octave by remember(instrumentIndex) { mutableIntStateOf(3) }
    var selectedLayer by remember(instrumentIndex) { mutableIntStateOf(0) }
    val layer = selectedLayer.coerceIn(0, settings.layers.size)
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(R.string.composer_xm_layers, settings.layers.size + 1))
    }
    if (!expanded) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (0..settings.layers.size).forEach { slot ->
            FilterChip(
                selected = slot == layer,
                onClick = { selectedLayer = slot },
                label = {
                    val name = if (slot == 0) {
                        "01"
                    } else {
                        "${slot + 1} " + settings.layers[slot - 1].name
                    }
                    Text(name)
                },
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(
                enabled = enabled && settings.layers.size < 15,
                onClick = { addMenu = true },
            ) { Text(stringResource(R.string.composer_add_layer)) }
            DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                repeat(project.instrumentCount) { slot ->
                    val source = ModExporter.instrument(project, slot)
                    if (source.data.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(instrumentLabel(project, slot)) },
                            onClick = {
                                val customIndex = slot - project.factoryCount
                                val asset = project.customSamples.getOrNull(customIndex)
                                    ?: SampleAsset.fromPcm(source.name, source.data)
                                        .copy(
                                            volume = project.instrumentVolume(slot),
                                            loopEnabled = source.loop,
                                            loopStart = source.loopStart,
                                            loopEnd = source.loopEnd,
                                        )
                                if (asset.channels == 1) {
                                    val layers = settings.layers + XmSampleLayer.fromSample(asset)
                                    onChange(settings.copy(layers = layers))
                                    selectedLayer = settings.layers.size + 1
                                }
                                addMenu = false
                            },
                        )
                    }
                }
            }
        }
        TextButton(
            enabled = enabled && layer > 0,
            onClick = {
                onChange(
                    settings.copy(
                        layers = settings.layers.filterIndexed { i, _ -> i != layer - 1 },
                        keymap = settings.keymap.map { slot ->
                            when {
                                slot == layer -> 0
                                slot > layer -> slot - 1
                                else -> slot
                            }
                        },
                    ),
                )
                selectedLayer = 0
            },
        ) { Text(stringResource(R.string.delete)) }
        Spacer(Modifier.weight(1f))
        TextButton(enabled = octave > 0, onClick = { octave-- }) { Text("−") }
        Text("Oct ${octave + 1}")
        TextButton(enabled = octave < 7, onClick = { octave++ }) { Text("+") }
    }
    Text(stringResource(R.string.composer_layer_mapping))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(12) { pitch ->
            val key = octave * 12 + pitch
            FilterChip(
                selected = settings.keymap[key] == layer,
                enabled = enabled,
                onClick = {
                    val keymap = settings.keymap.toMutableList().apply { set(key, layer) }
                    onChange(settings.copy(keymap = keymap))
                },
                label = {
                    val note = noteName(encodePitch(key - 36), TrackerFormat.XM)
                    Text("$note: ${settings.keymap[key] + 1}")
                },
            )
        }
    }
    TextButton(
        enabled = enabled,
        onClick = {
            val keymap = settings.keymap.mapIndexed { i, old ->
                if (i / 12 == octave) layer else old
            }
            onChange(settings.copy(keymap = keymap))
        },
    ) { Text(stringResource(R.string.composer_map_octave)) }
    val extra = settings.layers.getOrNull(layer - 1)
    if (extra != null) {
        CommitSlider(
            label = stringResource(R.string.composer_fx_volume),
            value = extra.volume,
            range = 0..64,
            enabled = enabled,
            onCommit = { volume ->
                val layers = settings.layers.mapIndexed { i, old ->
                    if (i == layer - 1) old.copy(volume = volume) else old
                }
                onChange(settings.copy(layers = layers))
            },
        )
    }
}

@Composable
private fun XmEnvelopeEditor(
    envelope: XmEnvelope,
    label: String,
    enabled: Boolean,
    onChange: (XmEnvelope) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(label + if (expanded) " ▴" else " ▾")
        }
        Spacer(Modifier.weight(1f))
        Switch(
            checked = envelope.enabled,
            enabled = enabled,
            onCheckedChange = { active ->
                onChange(
                    envelope.copy(
                        enabled = active,
                        points = envelope.points.ifEmpty { listOf(XmEnvelopePoint(0, 64)) },
                    ),
                )
            },
        )
    }
    if (expanded) {
        if (envelope.points.isNotEmpty()) {
            Text(
                stringResource(R.string.composer_envelope_graph),
                style = MaterialTheme.typography.labelSmall,
            )
            val primary = MaterialTheme.colorScheme.primary
            val secondary = MaterialTheme.colorScheme.tertiary
            val maxTick = maxOf(12, envelope.points.last().tick)
            val latestChange by rememberUpdatedState(onChange)
            Canvas(
                Modifier.fillMaxWidth().height(85.dp).pointerInput(envelope, enabled) {
                    if (enabled) {
                        detectTapGestures { point ->
                            val tick = point.x / size.width * maxTick
                            val index = envelope.points.indices.minBy { i ->
                                kotlin.math.abs(envelope.points[i].tick - tick)
                            }
                            val value = ((1f - point.y / size.height) * 64).toInt().coerceIn(0, 64)
                            val points = envelope.points.mapIndexed { i, old ->
                                if (i == index) old.copy(value = value) else old
                            }
                            latestChange(envelope.copy(points = points))
                        }
                    }
                },
            ) {
                val points = envelope.points.map {
                    Offset(
                        it.tick.toFloat() / maxTick * size.width,
                        (1f - it.value / 64f) * size.height,
                    )
                }
                points.zipWithNext().forEach { (a, b) ->
                    drawLine(primary, a, b, strokeWidth = 2.dp.toPx())
                }
                points.forEachIndexed { index, point ->
                    drawCircle(
                        if (index == envelope.sustain) secondary else primary,
                        radius = 4.dp.toPx(),
                        center = point,
                    )
                }
            }
        }
        envelope.points.forEachIndexed { index, point ->
            Text("#${index + 1}")
            val firstTick = envelope.points.getOrNull(index - 1)?.tick?.plus(1) ?: 0
            val lastTick = envelope.points.getOrNull(index + 1)?.tick?.minus(1) ?: 65535
            CommitSlider(
                label = stringResource(R.string.composer_envelope_tick),
                value = point.tick,
                range = firstTick..lastTick,
                enabled = enabled,
                onCommit = { tick ->
                    val points = envelope.points.mapIndexed { i, old ->
                        if (index == i) old.copy(tick = tick) else old
                    }
                    onChange(envelope.copy(points = points))
                },
            )
            CommitSlider(
                label = stringResource(R.string.composer_fx_volume),
                value = point.value,
                range = 0..64,
                enabled = enabled,
                onCommit = { value ->
                    val points = envelope.points.mapIndexed { i, old ->
                        if (index == i) old.copy(value = value) else old
                    }
                    onChange(envelope.copy(points = points))
                },
            )
            FilterChip(
                selected = envelope.sustain == index,
                enabled = enabled,
                onClick = {
                    onChange(envelope.copy(sustain = if (envelope.sustain == index) -1 else index))
                },
                label = { Text(stringResource(R.string.composer_sustain)) },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = envelope.loopStart == index,
                    enabled = enabled,
                    onClick = {
                        val end = maxOf(index, envelope.loopEnd)
                        onChange(envelope.copy(loopStart = index, loopEnd = end))
                    },
                    label = { Text(stringResource(R.string.composer_envelope_loop_start)) },
                )
                FilterChip(
                    selected = envelope.loopEnd == index,
                    enabled = enabled,
                    onClick = {
                        val start = envelope.loopStart.coerceIn(0, index)
                        onChange(envelope.copy(loopStart = start, loopEnd = index))
                    },
                    label = { Text(stringResource(R.string.composer_envelope_loop_end)) },
                )
            }
        }
        if (envelope.loopStart >= 0) {
            TextButton(
                enabled = enabled,
                onClick = { onChange(envelope.copy(loopStart = -1, loopEnd = -1)) },
            ) { Text(stringResource(R.string.composer_envelope_loop_clear)) }
        }
        Row {
            TextButton(
                enabled = enabled && envelope.points.size < 12 &&
                    (envelope.points.lastOrNull()?.tick ?: -1) < 65535,
                onClick = {
                    val last = envelope.points.lastOrNull()?.tick
                    val tick = last?.plus(12)?.coerceAtMost(65535) ?: 0
                    onChange(envelope.copy(points = envelope.points + XmEnvelopePoint(tick, 32)))
                },
            ) { Text("+") }
            TextButton(
                enabled = enabled && envelope.points.isNotEmpty(),
                onClick = {
                    val points = envelope.points.dropLast(1)
                    onChange(
                        envelope.copy(
                            points = points,
                            enabled = envelope.enabled && points.isNotEmpty(),
                            sustain = envelope.sustain.takeIf { it in points.indices } ?: -1,
                            loopStart = -1,
                            loopEnd = -1,
                        ),
                    )
                },
            ) { Text("−") }
        }
    }
}

/** Commit slider changes once per gesture so undo can restore the preceding value. */
@Composable
private fun CommitSlider(
    label: String,
    value: Int,
    range: IntRange,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
    quantum: Int = 1
) {
    var position by remember(value, range) { mutableFloatStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$label: ${position.toInt()}",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
        )
        TextButton(
            onClick = { onCommit((value - quantum).coerceAtLeast(range.first)) },
            enabled = enabled && value > range.first,
        ) { Text("−") }
        TextButton(
            onClick = { onCommit((value + quantum).coerceAtMost(range.last)) },
            enabled = enabled && value < range.last,
        ) { Text("+") }
    }
    Slider(
        value = position,
        onValueChange = { position = (it.toInt() / quantum * quantum).toFloat() },
        onValueChangeFinished = { onCommit(position.toInt()) },
        valueRange = range.first.toFloat()..maxOf(range.first + 1, range.last).toFloat(),
        enabled = enabled && range.first < range.last,
    )
}

@Composable
private fun SampleWaveform(
    data: ByteArray,
    loopStart: Int,
    loopEnd: Int,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val peaks = remember(data) {
        List(minOf(256, data.size)) { index ->
            val count = minOf(256, data.size)
            val start = index * data.size / count
            val end = (index + 1) * data.size / count
            var low = 127
            var high = -128
            for (i in start until end) {
                low = minOf(low, data[i].toInt())
                high = maxOf(high, data[i].toInt())
            }
            low to high
        }
    }
    Canvas(modifier.background(colors.surface, RoundedCornerShape(6.dp))) {
        val startX = size.width * loopStart / data.size
        val endX = size.width * loopEnd / data.size
        drawRect(
            color = colors.primaryContainer.copy(alpha = 0.4f),
            topLeft = Offset(startX, 0f),
            size = Size(endX - startX, size.height),
        )
        val center = size.height / 2
        drawLine(colors.outlineVariant, Offset(0f, center), Offset(size.width, center))
        peaks.forEachIndexed { i, (low, high) ->
            val x = size.width * (i + 0.5f) / peaks.size
            drawLine(
                color = colors.primary,
                start = Offset(x, center - high / 128f * center),
                end = Offset(x, center - low / 128f * center),
                strokeWidth = maxOf(1f, size.width / peaks.size),
            )
        }
        drawLine(colors.tertiary, Offset(startX, 0f), Offset(startX, size.height), 2f)
        drawLine(colors.tertiary, Offset(endX, 0f), Offset(endX, size.height), 2f)
    }
}
