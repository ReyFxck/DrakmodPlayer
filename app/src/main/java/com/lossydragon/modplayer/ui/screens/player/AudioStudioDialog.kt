package com.lossydragon.modplayer.ui.screens.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.player.AudioProfiles
import com.lossydragon.renderer.Player
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioStudioDialog(format: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    val values = remember {
        mutableStateListOf(
            Player.getParametricEq(0),
            Player.getParametricEq(1),
            Player.getParametricEq(2)
        )
    }
    var saved by remember { mutableStateOf(false) }
    val packed = values[selected]
    val frequency = (packed and 16383).coerceIn(20, 12000)
    val gain = (((packed shr 14) and 31) - 12).coerceIn(-12, 6)
    val quality = ((packed shr 19) and 63).coerceIn(3, 60)
    fun apply(freq: Int = frequency, db: Int = gain, q: Int = quality) {
        Player.setParametricEq(selected, freq, db, q)
        values[selected] = Player.getParametricEq(selected)
        saved = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Parametric EQ") },
        text = {
            Column(
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    repeat(3) { band ->
                        SegmentedButton(
                            selected = selected == band,
                            onClick = { selected = band },
                            shape = SegmentedButtonDefaults.itemShape(band, 3),
                            label = { Text("Band ${band + 1}") }
                        )
                    }
                }
                Text("Frequency · $frequency Hz")
                Slider(
                    value = log10(frequency.toFloat()),
                    onValueChange = { apply(freq = 10f.pow(it).roundToInt()) },
                    valueRange = log10(20f)..log10(12000f)
                )
                Text("Gain · $gain dB")
                Slider(
                    value = gain.toFloat(),
                    onValueChange = { apply(db = it.roundToInt()) },
                    valueRange = -12f..6f,
                    steps = 17
                )
                Text("Q · ${quality / 10f}")
                Slider(
                    value = quality.toFloat(),
                    onValueChange = { apply(q = it.roundToInt()) },
                    valueRange = 3f..60f
                )
                Text(
                    "Live playback · automatic headroom",
                    style = MaterialTheme.typography.labelSmall
                )
                FilledTonalButton(
                    onClick = {
                        AudioProfiles.save(context, format)
                        saved = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saved && format.isNotBlank()
                ) { Text(if (saved) "Saved" else "Save for ${format.uppercase()}") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = {
                AudioProfiles.reset(context, format)
                repeat(3) { values[it] = Player.getParametricEq(it) }
                saved = false
            }) { Text("Reset") }
        }
    )
}
