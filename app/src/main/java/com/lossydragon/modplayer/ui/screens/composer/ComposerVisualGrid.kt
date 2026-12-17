package com.lossydragon.modplayer.ui.screens.composer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
    val horizontal = rememberLazyListState()
    var wideCells by remember { mutableStateOf(false) }
    val rows = remember(pattern.rowCount, steps) {
        if (steps) {
            (0 until pattern.rowCount step 4).toList()
        } else {
            (0 until pattern.rowCount).toList()
        }
    }
    val lanes = remember(pattern.channelCount, steps) {
        if (steps) (0 until pattern.channelCount).toList() else (11 downTo 0).toList()
    }
    val width = if (wideCells) 40.dp else 28.dp
    val height = 28.dp
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = wideCells,
                onClick = { wideCells = !wideCells },
                label = { Text(if (wideCells) "−" else "+") },
            )
            Text(
                "CH ${channel + 1} · ${rows.size}",
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Row(Modifier.weight(1f).verticalScroll(vertical)) {
            // Keep piano notes and channel names visible while scrolling along the timeline.
            Column {
                Spacer(Modifier.height(height))
                lanes.forEach { lane ->
                    val pitch = if (steps) 12 else encodePitch(octave * 12 + lane)
                    Box(
                        Modifier.width(60.dp).height(height),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (steps) "CH ${lane + 1}" else noteName(pitch, format),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            LazyRow(Modifier.weight(1f), state = horizontal) {
                items(rows, key = { it }) { row ->
                    Column {
                        Box(
                            Modifier.width(width).height(height),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                row.toString(16).uppercase().padStart(2, '0'),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        lanes.forEach { lane ->
                            val selectedChannel = if (steps) lane else channel
                            val pitch = if (steps) 12 else encodePitch(octave * 12 + lane)
                            val occupied = pattern.note(row, selectedChannel) >= 0
                            val active = if (steps) {
                                occupied
                            } else {
                                pattern.note(row, selectedChannel) ==
                                    pitch
                            }
                            val color = when {
                                active -> colors.primaryContainer
                                occupied -> colors.secondaryContainer
                                row == selectedRow -> colors.surfaceVariant
                                row % 4 == 0 -> colors.surfaceContainerHigh
                                else -> colors.surfaceContainer
                            }
                            Box(
                                Modifier.size(width, height).padding(1.dp)
                                    .background(color, RoundedCornerShape(3.dp))
                                    .clickable { onToggle(row, selectedChannel, pitch) },
                            )
                        }
                    }
                }
            }
        }
    }
}
