@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lossydragon.modplayer.ui.screens.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lossydragon.modplayer.player.PlayerViewModel
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
internal fun PlaybackTimingDialog(vm: PlayerViewModel, path: String, onDismiss: () -> Unit) {
    val timing by vm.playbackTiming.collectAsStateWithLifecycle()
    val enabled = vm.canAdjustTiming()
    val pitchEnabled = vm.canAdjustPitch()
    var speed by remember(path) { mutableFloatStateOf(timing.speed) }
    var semitones by remember(path) {
        mutableIntStateOf((12 * log2(timing.pitch)).roundToInt())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Speed & pitch") },
        text = {
            Column(
                Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!enabled) {
                    Text("Available for libopenmpt and libxmp.")
                } else {
                    Text("Speed: ${(speed * 100).roundToInt()}%")
                    Slider(
                        speed,
                        onValueChange = { speed = it },
                        valueRange = 0.5f..2f,
                        steps = 14
                    )
                    if (pitchEnabled) {
                        Text("Pitch: $semitones semitones")
                        Slider(
                            semitones.toFloat(),
                            onValueChange = { semitones = it.roundToInt() },
                            valueRange = -12f..12f,
                            steps = 23
                        )
                    } else {
                        Text("Independent pitch is available with libopenmpt.")
                    }
                    Text(
                        "Seek and bookmarks use the original song timeline.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Current: ${(timing.speed * 100).roundToInt()}% · " +
                            "${(12 * log2(timing.pitch)).roundToInt()} semitones",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = enabled,
                onClick = {
                    val pitch = if (pitchEnabled) 2f.pow(semitones / 12f) else 1f
                    vm.adjustTiming(path, speed, pitch)
                }
            ) { Text("Apply") }
        },
        dismissButton = {
            Row {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        speed = 1f
                        semitones = 0
                        vm.adjustTiming(path, 1f, 1f)
                    }
                ) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        }
    )
}
