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
                    label = { Text(if (minor) "Minor" else "Major") },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Simple", "Syncopated", "Dance").forEachIndexed { index, name ->
                        FilterChip(
                            selected = groove == index,
                            onClick = { groove = index },
                            label = { Text(name) },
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
