package com.lossydragon.modplayer.ui.screens.composer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.ComposerTools
import com.lossydragon.modplayer.composer.SampleAsset
import com.lossydragon.modplayer.composer.WaveShape
import com.lossydragon.renderer.Player

@Composable
internal fun SynthDialog(onCreate: (SampleAsset) -> Unit, onDismiss: () -> Unit) {
    var shape by remember { mutableStateOf(WaveShape.SINE) }
    var duty by remember { mutableIntStateOf(50) }
    var harmonics by remember { mutableIntStateOf(0) }
    var decay by remember { mutableStateOf(false) }
    val sample = remember(shape, duty, harmonics, decay) {
        ComposerTools.synth(shape, duty, harmonics, decay)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_synth)) },
        text = {
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WaveShape.entries.forEach { wave ->
                        FilterChip(
                            selected = shape == wave,
                            onClick = { shape = wave },
                            label = { Text(wave.name) },
                        )
                    }
                }
                val color = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxWidth().height(52.dp)) {
                    val count = minOf(64, sample.pcm.size)
                    for (i in 1 until count) {
                        fun point(n: Int) = Offset(
                            n * size.width / (count - 1),
                            size.height * (0.5f - sample.pcm[n] / 256f),
                        )
                        drawLine(color, point(i - 1), point(i), strokeWidth = 2f)
                    }
                }
                Text("PWM: $duty%")
                Slider(
                    value = duty.toFloat(),
                    onValueChange = { duty = it.toInt() },
                    valueRange = 10f..90f,
                    enabled = shape == WaveShape.PULSE,
                )
                Text("${stringResource(R.string.composer_harmonics)}: $harmonics%")
                Slider(
                    value = harmonics.toFloat(),
                    onValueChange = { harmonics = it.toInt() },
                    valueRange = 0f..100f,
                    enabled = shape != WaveShape.NOISE,
                )
                FilterChip(
                    selected = decay,
                    onClick = { decay = !decay },
                    label = { Text(stringResource(R.string.composer_decay)) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(sample) }) {
                Text(stringResource(R.string.composer_add_synth))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun GenerateBaseDialog(onGenerate: (Int, Boolean, Int) -> Unit, onDismiss: () -> Unit) {
    var root by remember { mutableIntStateOf(0) }
    var minor by remember { mutableStateOf(false) }
    var groove by remember { mutableIntStateOf(0) }
    val names = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_generate_base)) },
        text = {
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.composer_generate_explanation))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    names.forEachIndexed { index, name ->
                        FilterChip(
                            selected = root == index,
                            onClick = { root = index },
                            label = { Text(name) },
                        )
                    }
                }
                FilterChip(
                    selected = minor,
                    onClick = { minor = !minor },
                    label = {
                        Text(
                            stringResource(
                                if (minor) R.string.composer_minor else R.string.composer_major,
                            ),
                        )
                    },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        R.string.composer_rhythm_simple,
                        R.string.composer_rhythm_syncopated,
                        R.string.composer_rhythm_dance,
                    ).forEachIndexed { index, name ->
                        FilterChip(
                            selected = groove == index,
                            onClick = { groove = index },
                            label = { Text(stringResource(name)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onGenerate(root, minor, groove) }) {
                Text(stringResource(R.string.composer_generate_base))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun SampleSpectrum(data: ByteArray, modifier: Modifier = Modifier) {
    val bands = remember(data) { ComposerTools.spectrum(data) }
    val color = MaterialTheme.colorScheme.tertiary
    Canvas(modifier) {
        val width = size.width / bands.size
        bands.forEachIndexed { index, magnitude ->
            val height = magnitude * size.height
            drawRect(
                color,
                topLeft = Offset(index * width, size.height - height),
                size = Size(width * 0.8f, height),
            )
        }
    }
}

@Composable
internal fun LiveEqDialog(onDismiss: () -> Unit) {
    val encoded = remember { Player.getAudioEq() }
    val bands = remember {
        mutableStateListOf(
            (encoded and 31) - 12,
            ((encoded shr 5) and 31) - 12,
            ((encoded shr 10) and 31) - 12,
        )
    }
    var echo by remember { mutableIntStateOf((encoded shr 15) and 31) }
    fun apply() = Player.setAudioEq(bands[0], bands[1], bands[2], echo)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.composer_live_eq)) },
        text = {
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.composer_live_eq_hint))
                listOf(
                    R.string.composer_eq_low,
                    R.string.composer_eq_mid,
                    R.string.composer_eq_high,
                ).forEachIndexed { index, label ->
                    Text("${stringResource(label)}: ${bands[index]} dB")
                    Slider(
                        value = bands[index].toFloat(),
                        onValueChange = {
                            bands[index] = it.toInt()
                            apply()
                        },
                        valueRange = -12f..6f,
                        steps = 17,
                    )
                }
                Text("${stringResource(R.string.composer_echo)}: $echo%")
                Slider(
                    value = echo.toFloat(),
                    onValueChange = {
                        echo = it.toInt()
                        apply()
                    },
                    valueRange = 0f..30f,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            TextButton(onClick = {
                repeat(3) { bands[it] = 0 }
                echo = 0
                apply()
            }) { Text(stringResource(R.string.composer_eq_reset)) }
        },
    )
}

@Composable
internal fun SampleSpectrogram(data: ByteArray, modifier: Modifier = Modifier) {
    val columns = remember(data) { ComposerTools.spectrogram(data) }
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        if (columns.isNotEmpty()) {
            val width = size.width / columns.size
            val height = size.height / columns[0].size
            columns.forEachIndexed { x, bins ->
                bins.forEachIndexed { y, magnitude ->
                    drawRect(
                        color.copy(alpha = kotlin.math.sqrt(magnitude)),
                        topLeft = Offset(x * width, size.height - (y + 1) * height),
                        size = Size(width, height),
                    )
                }
            }
        }
    }
}
