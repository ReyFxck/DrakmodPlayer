package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.player.model.PatternData
import kotlin.math.cos
import kotlin.math.sin

private data class SpaceNote(val row: Int, val channel: Int, val note: Int)

/** Perspective pattern grid. Only real note onsets are shown; drag to orbit, pinch to zoom. */
@Composable
internal fun NoteSpaceView(
    pattern: PatternData,
    currentRow: () -> Int,
    modifier: Modifier = Modifier
) {
    val notes = remember(pattern) {
        pattern.cells.flatMapIndexed { row, cells ->
            cells.mapIndexedNotNull { channel, cell ->
                cell.note.takeIf { it in 1..120 }?.let { SpaceNote(row, channel, it - 1) }
            }
        }
    }
    var angle by remember { mutableFloatStateOf(0.22f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val colors = MaterialTheme.colorScheme
    val palette = listOf(
        colors.primary,
        colors.tertiary,
        Color(0xff80cbc4),
        Color(0xffffcc80),
        Color(0xff90caf9),
        Color(0xfff48fb1)
    )
    Column(modifier.padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Note space", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = {
                angle = 0.22f
                zoom = 1f
            }) { Text("Reset view") }
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) {
                detectTransformGestures { _, pan, scale, _ ->
                    angle = (angle + pan.x * 0.005f).coerceIn(-1.2f, 1.2f)
                    zoom = (zoom * scale).coerceIn(0.65f, 2.2f)
                }
            }
        ) {
            val channels = pattern.numChannels.coerceIn(1, 64)
            val row = currentRow()
            val span = minOf(size.width, size.height) * 0.62f * zoom
            fun project(channel: Float, pitch: Float, depth: Float): Offset {
                val x = channel / channels * 2f - 1f
                val y = pitch / 120f - 0.5f
                val rotatedX = x * cos(angle) + depth * sin(angle)
                val rotatedZ = depth * cos(angle) - x * sin(angle) + 2.6f
                val perspective = 1f / rotatedZ.coerceAtLeast(0.5f)
                return Offset(
                    size.width * 0.5f + span * rotatedX * perspective,
                    size.height * 0.69f - span * (y + depth * 0.7f) * perspective
                )
            }
            for (ch in 0..channels) {
                if (channels > 24 && ch % 4 != 0 && ch != channels) continue
                drawLine(
                    colors.outlineVariant.copy(alpha = 0.6f),
                    project(ch.toFloat(), 0f, 0f),
                    project(ch.toFloat(), 0f, 4f)
                )
            }
            for (r in 0..24 step 4) {
                val depth = r / 6f
                drawLine(
                    if (r == 0) colors.primary else colors.outlineVariant.copy(alpha = 0.45f),
                    project(0f, 0f, depth),
                    project(channels.toFloat(), 0f, depth),
                    strokeWidth = if (r == 0) 2.dp.toPx() else 1.dp.toPx()
                )
            }
            for (event in notes.asReversed()) {
                val delta = event.row - row
                if (delta !in 0..24) continue
                val depth = delta / 6f
                val position = project(event.channel + 0.5f, event.note.toFloat(), depth)
                val base = project(event.channel + 0.5f, 0f, depth)
                val tint = palette[event.note % palette.size]
                val radius = (5.dp.toPx() / (1f + depth * 0.35f)).coerceAtLeast(1.5f)
                drawLine(tint.copy(alpha = 0.25f), base, position)
                drawCircle(tint.copy(alpha = if (delta == 0) 1f else 0.65f), radius, position)
            }
        }
    }
}
