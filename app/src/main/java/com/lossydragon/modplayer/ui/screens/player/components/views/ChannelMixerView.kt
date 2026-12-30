package com.lossydragon.modplayer.ui.screens.player.components.views

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.player.AudioExportFormat
import com.lossydragon.modplayer.player.WavAnalysis
import com.lossydragon.modplayer.player.analyseModule
import com.lossydragon.renderer.Player
import com.lossydragon.renderer.RenderingBackend
import com.lossydragon.renderer.model.ChannelInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Live decoder controls, intentionally separate from edits to the original module. */
@Composable
fun ChannelMixerView(
    modulePath: String,
    channels: Int,
    instruments: List<String>,
    ready: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    exportingAudio: Boolean = false,
    focusedChannel: Int = -1,
    onFocus: (Int) -> Unit = {},
    onExport: (AudioExportFormat) -> Unit = {}
) {
    val count = channels.coerceIn(0, 64)
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var compare by remember(modulePath) { mutableStateOf(false) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) compare = false
    }
    if (compare && !isPlaying) DecoderComparisonDialog(modulePath) { compare = false }
    var probe by remember(modulePath) {
        mutableStateOf<List<Pair<RenderingBackend, String?>>?>(null)
    }
    var analysis by remember(modulePath) { mutableStateOf<WavAnalysis?>(null) }
    var analysisBusy by remember(modulePath) { mutableStateOf(false) }
    var analysisFailed by remember(modulePath) { mutableStateOf(false) }
    var analysedChannel by remember(modulePath) { mutableIntStateOf(-1) }
    var probing by remember(modulePath) { mutableStateOf(false) }
    var waveform by remember(modulePath) { mutableStateOf(ByteArray(192)) }
    val playing by rememberUpdatedState(isPlaying)
    val backend = Player.renderingBackend
    var selected by remember(modulePath, count) { mutableIntStateOf(0) }
    var volume by remember(modulePath, count, selected) { mutableIntStateOf(64) }
    var pan by remember(modulePath, count, selected) { mutableIntStateOf(128) }
    var available by remember(modulePath, count, selected) { mutableStateOf(false) }
    var muted by remember(modulePath, count) { mutableStateOf(List(count) { false }) }
    var solo by remember(modulePath, count) { mutableIntStateOf(-1) }
    var beforeSolo by remember(modulePath, count) { mutableStateOf<List<Boolean>?>(null) }
    var meters by remember(modulePath, count) { mutableStateOf(List(count) { 0 }) }
    var activeInstruments by remember(modulePath, count) { mutableStateOf(List(count) { 0 }) }

    fun refreshMix() {
        if (!ready || count == 0) {
            available = false
            return
        }
        val mix = Player.channelMix(selected)
        available = mix >= 0
        if (mix >= 0) {
            volume = (mix shr 9).coerceIn(0, 64)
            pan = (mix and 511).coerceIn(0, 256)
        }
    }

    LaunchedEffect(modulePath, count, ready, backend) {
        if (!ready || count == 0) return@LaunchedEffect
        muted = withContext(Dispatchers.Default) { List(count) { Player.mute(it, -1) == 1 } }
        val info = ChannelInfo()
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                if (playing) {
                    val channel = selected.coerceIn(0, count - 1)
                    val snapshot = withContext(Dispatchers.Default) {
                        Player.getChannelData(info)
                        val wave = ByteArray(192)
                        if (info.periods[channel] > 0 && info.finalVols[channel] > 0) {
                            Player.getSampleData(channel, wave.size, wave)
                        }
                        Triple(info.finalVols.take(count), info.instruments.take(count), wave)
                    }
                    meters = snapshot.first
                    activeInstruments = snapshot.second
                    waveform = snapshot.third
                }
                delay(100)
            }
        }
    }
    LaunchedEffect(selected, ready, backend, modulePath, focusedChannel) { refreshMix() }

    fun changeMute(index: Int) {
        if (solo >= 0) {
            beforeSolo?.forEachIndexed { channel, value ->
                Player.mute(channel, if (value) 1 else 0)
            }
            muted = beforeSolo ?: List(count) { false }
            beforeSolo = null
            solo = -1
        }
        val next = !muted[index]
        if (Player.mute(index, if (next) 1 else 0) >= 0) {
            muted = muted.toMutableList().apply { this[index] = next }
        }
    }

    fun changeSolo(index: Int) {
        if (solo == index) {
            val restored = beforeSolo ?: List(count) { false }
            restored.forEachIndexed { channel, value -> Player.mute(channel, if (value) 1 else 0) }
            muted = restored
            beforeSolo = null
            solo = -1
        } else {
            if (solo < 0) beforeSolo = muted
            solo = index
            muted = List(count) { channel ->
                (channel != index).also { Player.mute(channel, if (it) 1 else 0) }
            }
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                stringResource(R.string.player_channel_mixer),
                style = MaterialTheme.typography.titleLarge
            )
        }
        item {
            Text(
                stringResource(R.string.player_export_hint),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !exportingAudio,
                    onClick = { onExport(AudioExportFormat.WAV) },
                ) { Text("WAV") }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !exportingAudio,
                    onClick = { onExport(AudioExportFormat.FLAC) },
                ) { Text("FLAC") }
            }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !exportingAudio && count > 0,
                onClick = { onExport(AudioExportFormat.STEMS) },
            ) { Text(stringResource(R.string.player_export_stems)) }
            Text(
                stringResource(R.string.player_stems_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            if (exportingAudio) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !probing,
                onClick = {
                    probing = true
                    scope.launch {
                        try {
                            probe = withContext(Dispatchers.IO) {
                                listOf(
                                    RenderingBackend.OPENMPT,
                                    RenderingBackend.LIBXMP,
                                    RenderingBackend.LEGACY
                                ).map { decoder ->
                                    val result = Player.probeBackend(
                                        context,
                                        Uri.parse(modulePath),
                                        decoder
                                    )
                                    decoder to result?.type?.ifBlank { "OK" }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            probe = null
                        } finally {
                            probing = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.player_decoder_compare)) }
            if (probing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            probe?.forEach { (decoder, type) ->
                Text(
                    "${decoder.name}: ${type ?: stringResource(
                        R.string.player_decoder_not_recognized
                    )}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = ready && !isPlaying,
                onClick = { compare = true },
            ) { Text(stringResource(R.string.player_ab_title)) }
            if (isPlaying) {
                Text(
                    stringResource(R.string.player_ab_pause),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        item {
            Text(
                stringResource(R.string.player_audio_analysis),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(R.string.player_analysis_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !analysisBusy && !exportingAudio,
                    onClick = {
                        analysisBusy = true
                        analysisFailed = false
                        analysis = null
                        analysedChannel = -1
                        scope.launch {
                            try {
                                analysis = analyseModule(context, Uri.parse(modulePath))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                analysisFailed = true
                            } finally {
                                analysisBusy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.player_analyse_mix)) }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !analysisBusy && !exportingAudio && count > 0,
                    onClick = {
                        val channel = selected
                        analysisBusy = true
                        analysisFailed = false
                        analysis = null
                        analysedChannel = channel
                        scope.launch {
                            try {
                                analysis = analyseModule(context, Uri.parse(modulePath), channel)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                analysisFailed = true
                            } finally {
                                analysisBusy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.player_analyse_channel, selected + 1)) }
            }
            if (analysisBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (analysisFailed) Text(stringResource(R.string.player_analysis_failed))
            analysis?.let { result ->
                val label = if (analysedChannel < 0) {
                    stringResource(R.string.player_analyse_mix)
                } else {
                    stringResource(R.string.player_analyse_channel, analysedChannel + 1)
                }
                Text(
                    stringResource(
                        R.string.player_analysis_summary,
                        label,
                        result.seconds,
                        result.sampleRate,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
                result.channels.forEachIndexed { index, channel ->
                    val peak = if (channel.peak == 0) {
                        "−∞"
                    } else {
                        stringResource(R.string.player_analysis_db, channel.peakDbfs)
                    }
                    val rms = if (channel.rms == 0.0) {
                        "−∞"
                    } else {
                        stringResource(R.string.player_analysis_db, channel.rmsDbfs)
                    }
                    Text(
                        stringResource(
                            R.string.player_analysis_channel,
                            if (index == 0) "L" else "R",
                            peak,
                            rms,
                            channel.fullScaleSamples,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { (channel.peak / 32768f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        if (count > 0) {
            item {
                val instrument = instruments.getOrNull(activeInstruments[selected] - 1).orEmpty()
                if (instrument.isNotBlank()) {
                    Text(
                        instrument,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                val waveformColor = MaterialTheme.colorScheme.primary
                val baselineColor = MaterialTheme.colorScheme.outlineVariant
                Canvas(Modifier.height(72.dp).fillMaxWidth()) {
                    val mid = size.height / 2
                    drawLine(baselineColor, Offset(0f, mid), Offset(size.width, mid))
                    val path = Path()
                    waveform.forEachIndexed { index, sample ->
                        val x = index * size.width / (waveform.size - 1)
                        val y = if (isPlaying) mid - sample / 128f * mid else mid
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, waveformColor, style = Stroke(1.5.dp.toPx()))
                }
                FilledTonalButton(
                    enabled = ready && available,
                    onClick = { onFocus(if (focusedChannel == selected) -1 else selected) }
                ) {
                    Text(
                        if (focusedChannel == selected) {
                            "Restore channel levels"
                        } else {
                            "Focus CH ${selected + 1}"
                        }
                    )
                }
                if (focusedChannel >= 0 && focusedChannel != selected) {
                    TextButton(onClick = { onFocus(-1) }) { Text("Clear focus") }
                }
                Text(
                    "CH ${selected + 1} · ${stringResource(
                        R.string.composer_fx_volume
                    )}: $volume / 64"
                )
                Slider(
                    value = volume.toFloat(),
                    enabled = ready && available && focusedChannel < 0,
                    onValueChange = { volume = it.toInt() },
                    valueRange = 0f..64f,
                    onValueChangeFinished = { Player.channelMix(selected, volume = volume) },
                )
                if (backend != RenderingBackend.LIBXMP) {
                    Text("${stringResource(R.string.composer_live_pan)}: ${pan - 128}")
                    Slider(
                        value = pan.toFloat(),
                        enabled = ready && available,
                        onValueChange = { pan = it.toInt() },
                        valueRange = 0f..256f,
                        onValueChangeFinished = { Player.channelMix(selected, pan = pan) },
                    )
                } else {
                    Text(
                        stringResource(R.string.player_mix_pan_openmpt),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        items((0 until count).toList(), key = { it }) { index ->
            val instrument = instruments.getOrNull(activeInstruments[index] - 1).orEmpty()
            Surface(
                color = if (selected == index) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                shape = MaterialTheme.shapes.medium,
                onClick = { selected = index },
            ) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "CH ${index + 1}",
                            modifier = Modifier.width(56.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(instrument, Modifier.weight(1f), maxLines = 1)
                        FilterChip(
                            selected = muted[index],
                            onClick = { changeMute(index) },
                            enabled = ready,
                            label = { Text("M") },
                        )
                        Spacer(Modifier.width(4.dp))
                        FilterChip(
                            selected = solo == index,
                            onClick = { changeSolo(index) },
                            enabled = ready,
                            label = { Text("S") },
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (muted[index] ||
                                !isPlaying
                            ) {
                                0f
                            } else {
                                (meters[index] / 64f).coerceIn(0f, 1f)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
