package com.lossydragon.modplayer.ui.screens.player.components.views

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.player.model.PatternData
import com.lossydragon.modplayer.player.readModuleOrders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Inspect the actual decoder's pattern cells, without changing playback or the module. */
@Composable
internal fun PatternInspectionView(
    modulePath: String,
    patternCount: Int,
    livePattern: PatternData,
    currentRow: () -> Int,
    loadPattern: suspend (Int) -> PatternData,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val orders by produceState<List<Int>?>(null, modulePath) {
        value = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(
                    Uri.parse(modulePath)
                )?.use(::readModuleOrders)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
    var selected by remember(modulePath) { mutableIntStateOf(-1) }
    val inspected by produceState(PatternData(), modulePath, selected) {
        value = PatternData()
        if (selected >= 0) value = loadPattern(selected)
    }
    val pattern = if (selected < 0) livePattern else inspected
    val summary = remember(pattern) {
        List(pattern.numChannels.coerceIn(0, 64)) { channel ->
            val cells = pattern.cells.mapNotNull { it.getOrNull(channel) }
            Triple(
                cells.count { it.note in 1..127 },
                cells.count { it.fxType >= 0 || it.fx2Type >= 0 },
                cells.map { it.instrument }.filter { it > 0 }.distinct().sorted(),
            )
        }
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                stringResource(R.string.player_pattern_inspector),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                stringResource(R.string.player_pattern_inspector_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            FilterChip(
                selected = selected < 0,
                onClick = { selected = -1 },
                label = { Text(stringResource(R.string.player_inspect_follow)) },
            )
            Text(
                stringResource(
                    if (orders != null) R.string.player_order_map else R.string.player_pattern_list
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            val sequence = orders ?: (0 until patternCount.coerceIn(0, 512)).toList()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(sequence.size) { index ->
                    val pat = sequence[index]
                    val playable = pat in 0 until patternCount
                    val label = when {
                        pat == -1 -> "—"
                        pat == -2 -> "END"
                        else -> pat.toString().padStart(2, '0')
                    }
                    FilterChip(
                        selected =
                            playable &&
                                pat == if (selected < 0) livePattern.patternIndex else selected,
                        enabled = playable,
                        onClick = { selected = pat },
                        label = { Text(if (orders == null) label else "$index: $label") },
                    )
                }
            }
            Text(
                stringResource(
                    R.string.player_inspect_pattern_summary,
                    pattern.patternIndex.coerceAtLeast(0),
                    pattern.numRows,
                    pattern.numChannels,
                ),
            )
        }
        if (pattern.cells.isNotEmpty() && pattern.numChannels > 0) {
            item {
                Canvas(Modifier.fillMaxWidth().height(220.dp)) {
                    val cellWidth = size.width / pattern.numChannels
                    val cellHeight = size.height / pattern.cells.size
                    pattern.cells.forEachIndexed { row, notes ->
                        notes.forEachIndexed { channel, cell ->
                            val color = when {
                                cell.note in 1..127 -> colors.primary
                                cell.fxType >= 0 || cell.fx2Type >= 0 -> colors.tertiary
                                cell.instrument > 0 || cell.note != 0 -> colors.secondary
                                else -> colors.surfaceContainerHighest
                            }
                            drawRect(
                                color,
                                Offset(channel * cellWidth, row * cellHeight),
                                Size(
                                    (cellWidth - 1).coerceAtLeast(0.5f),
                                    (cellHeight - 1).coerceAtLeast(0.5f)
                                ),
                            )
                        }
                    }
                    if (selected < 0) {
                        val row = currentRow().coerceIn(0, pattern.cells.lastIndex)
                        val y = (row + 0.5f) * cellHeight
                        drawLine(
                            colors.onSurface,
                            Offset(0f, y),
                            Offset(size.width, y),
                            2.dp.toPx()
                        )
                    }
                }
                Text(
                    stringResource(R.string.player_inspect_legend),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            items(summary.size) { channel ->
                val (notes, effects, instruments) = summary[channel]
                Text(
                    stringResource(
                        R.string.player_inspect_channel_summary,
                        channel + 1,
                        notes,
                        effects,
                        instruments.joinToString(", ").ifEmpty { "—" },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(
                    progress = { notes.toFloat() / pattern.cells.size },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
