package com.lossydragon.modplayer.ui.screens.composer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.lossydragon.modplayer.composer.TrackerFormat
import com.lossydragon.modplayer.composer.TrackerPattern
import com.lossydragon.modplayer.composer.encodePitch
import com.lossydragon.modplayer.composer.noteName

/** Optional visual views of the same pattern, not a separate song or conversion. */
@Composable
internal fun ComposerVisualGrid(
    pattern: TrackerPattern,
    format: TrackerFormat,
    channel: Int,
    octave: Int,
    steps: Boolean,
    selectedRow: Int,
    onToggle: (Int, Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    val rows = if (steps) {
        (0 until pattern.rowCount step 4).toList()
    } else {
        (0 until pattern.rowCount).toList()
    }
    val lanes = if (steps) (0 until pattern.channelCount).toList() else (11 downTo 0).toList()
    Column(modifier.verticalScroll(vertical).horizontalScroll(horizontal)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(60.dp))
            rows.forEach { row ->
                Text(
                    row.toString(16).uppercase().padStart(2, '0'),
                    Modifier.width(28.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        lanes.forEach { lane ->
            val selectedChannel = if (steps) lane else channel
            val pitch = if (steps) 12 else encodePitch(octave * 12 + lane)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (steps) "CH ${lane + 1}" else noteName(pitch, format),
                    Modifier.width(60.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                )
                rows.forEach { row ->
                    val occupied = pattern.note(row, selectedChannel) >= 0
                    val active = if (steps) {
                        occupied
                    } else {
                        pattern.note(row, selectedChannel) == pitch
                    }
                    val color = when {
                        active -> colors.primaryContainer
                        occupied -> colors.secondaryContainer
                        row == selectedRow -> colors.surfaceVariant
                        row % 4 == 0 -> colors.surfaceContainerHigh
                        else -> colors.surfaceContainer
                    }
                    Box(
                        Modifier.size(28.dp, 28.dp).padding(1.dp)
                            .background(color, RoundedCornerShape(3.dp))
                            .clickable { onToggle(row, selectedChannel, pitch) },
                    )
                }
            }
        }
    }
}
