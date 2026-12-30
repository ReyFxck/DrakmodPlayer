package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.player.model.PatternData
import com.lossydragon.modplayer.player.readModuleOrders
import com.lossydragon.renderer.model.FrameInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Show the actual note onsets, without guessing sustain lengths or replacing effects with notes. */
@Composable
internal fun PianoRollView(
    pattern: PatternData,
    row: () -> Int,
    modifier: Modifier = Modifier
) {
    var channel by remember(pattern.numChannels) { mutableIntStateOf(-1) }
    val notes = remember(pattern, channel) {
        pattern.cells.flatMapIndexed { rowIndex, cells ->
            cells.mapIndexedNotNull { ch, cell ->
                if (cell.note in 1..127 && (channel < 0 || channel == ch)) {
                    Triple(rowIndex, ch, cell.note)
                } else {
                    null
                }
            }
        }
    }
    val lowest = ((notes.minOfOrNull { it.third } ?: 37) - 1) / 12 * 12 + 1
    val highest = (((notes.maxOfOrNull { it.third } ?: 60) - 1) / 12 + 1) * 12
    val grid = MaterialTheme.colorScheme.outlineVariant
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    Column(modifier.padding(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Piano roll · Pattern ${pattern.patternIndex}", Modifier.weight(1f))
            TextButton(onClick = {
                channel = if (channel + 1 >= pattern.numChannels) -1 else channel + 1
            }) { Text(if (channel < 0) "All channels" else "CH ${channel + 1}") }
        }
        if (pattern.numRows <= 0) return@Column
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            val pitches = (highest - lowest + 1).coerceAtLeast(12)
            val h = size.height / pitches
            val w = size.width / pattern.numRows
            repeat(pitches) { i ->
                if (i % 12 in listOf(1, 3, 6, 8, 10)) {
                    drawRect(
                        grid.copy(alpha = 0.24f),
                        Offset(0f, size.height - (i + 1) * h),
                        Size(size.width, h)
                    )
                }
                if (i % 12 ==
                    0
                ) {
                    drawLine(
                        grid,
                        Offset(0f, size.height - i * h),
                        Offset(size.width, size.height - i * h)
                    )
                }
            }
            for (r in 0 until pattern.numRows step 4) {
                drawLine(grid, Offset(r * w, 0f), Offset(r * w, size.height))
            }
            notes.forEach { (r, ch, note) ->
                val color = lerp(primary, secondary, (ch % 7) / 6f)
                drawRect(
                    color,
                    Offset(r * w, size.height - (note - lowest + 1) * h),
                    Size(w.coerceAtLeast(1f), h.coerceAtLeast(1f))
                )
            }
            val x = row().coerceIn(0, pattern.numRows - 1) * w
            drawLine(
                Color.White.copy(alpha = 0.8f),
                Offset(x, 0f),
                Offset(x, size.height),
                2.dp.toPx()
            )
        }
        Text(
            "C${(lowest - 1) / 12} – B${(highest - 1) / 12} · ${pattern.numRows} rows",
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/** Exact order table when the container supports it, never made-up order timestamps. */
@Composable
internal fun SongMapView(
    module: ModuleEntity,
    frameInfo: StateFlow<FrameInfo>,
    observedPositions: Map<Int, Long>,
    loadPattern: suspend (Int) -> PatternData,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val frame = frameInfo.collectAsStateWithLifecycle()
    val activeOrder by remember(frame) { derivedStateOf { frame.value.pos } }
    val orders by produceState<List<Int>?>(null, module.filePath) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(module.uri)?.use(::readModuleOrders)
            }.getOrNull()
        }
    }
    var selected by remember(module.filePath) { mutableIntStateOf(-1) }
    val selectedPattern by produceState(PatternData(), module.filePath, selected, orders) {
        value = PatternData()
        value =
            orders?.getOrNull(selected)?.takeIf { it >= 0 }?.let { loadPattern(it) }
                ?: PatternData()
    }
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Song map", style = MaterialTheme.typography.titleLarge)
        val table = orders
        if (table == null) {
            Text("Order table unavailable for this format.")
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(table) { index, pattern ->
                val active = activeOrder == index
                ListItem(
                    headlineContent = {
                        Text(
                            if (pattern >=
                                0
                            ) {
                                "Order ${index + 1} · Pattern $pattern"
                            } else {
                                "Order ${index + 1} · Marker"
                            }
                        )
                    },
                    supportingContent = if (active) {
                        { Text("Playing") }
                    } else {
                        null
                    },
                    trailingContent = if (pattern >= 0) {
                        {
                            Row {
                                observedPositions[index]?.let { ms ->
                                    TextButton(onClick = { onSeek(ms) }) { Text("Jump") }
                                }
                                TextButton(onClick = { selected = index }) { Text("View") }
                            }
                        }
                    } else {
                        null
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = if (active) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    )
                )
            }
        }
        if (selectedPattern.numRows > 0) {
            PianoRollView(selectedPattern, { 0 }, Modifier.weight(1f))
        }
    }
}
