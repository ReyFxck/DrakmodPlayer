package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.player.model.PatternData
import com.lossydragon.renderer.Player
import com.lossydragon.renderer.RenderingBackend
import com.lossydragon.renderer.model.ChannelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Musical pitches in the pattern (before sample transposition), retained across empty rows. */
internal fun patternPitchMap(pattern: PatternData): Array<IntArray> {
    val last = IntArray(pattern.numChannels) { -1 }
    return Array(pattern.numRows) { row ->
        val cells = pattern.cells.getOrNull(row)
        for (ch in last.indices) {
            val note = cells?.getOrNull(ch)?.note ?: 0
            if (note in 1..120) last[ch] = note - 1
        }
        last.copyOf()
    }
}

/** One live voice per tracker channel. The optional depth mode shows actual recent onsets. */
@Composable
fun NoteDotsView(
    numChannels: Int,
    isPlaying: Boolean,
    pattern: PatternData,
    currentRow: () -> Int,
    modulePath: String,
    modifier: Modifier = Modifier
) {
    val count = numChannels.coerceIn(0, 64)
    val owner = LocalLifecycleOwner.current
    var info by remember(count, modulePath) { mutableStateOf(ChannelInfo()) }
    var depthMode by rememberSaveable { mutableStateOf(false) }
    val pitches = remember(pattern) { patternPitchMap(pattern) }
    val colors = MaterialTheme.colorScheme
    val palette = listOf(
        colors.primary,
        colors.tertiary,
        Color(0xFF80CBC4),
        Color(0xFFFFCC80),
        Color(0xFF90CAF9),
        Color(0xFFF48FB1)
    )
    val measurer = rememberTextMeasurer()
    LaunchedEffect(owner, count, isPlaying, modulePath) {
        if (!isPlaying) {
            info = ChannelInfo()
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                info = withContext(Dispatchers.Default) {
                    ChannelInfo().also(Player::getChannelData)
                }
                delay(40)
            }
        }
    }
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.player_note_dots),
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = { depthMode = !depthMode }) {
                Text(if (depthMode) "Depth trail" else "Live")
            }
        }
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            if (count == 0) return@Canvas
            val gutter = 28.dp.toPx()
            val plotHeight = (size.height - 18.dp.toPx()).coerceAtLeast(1f)
            val width = (size.width - gutter).coerceAtLeast(1f)
            val rowHeight = plotHeight / count
            val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            val row = currentRow()
            fun xFor(note: Int): Float = gutter + width * (note + 0.5f) / 120f
            for (ch in 0 until count) {
                if (ch % 2 == 0) {
                    drawRect(
                        colors.onSurface.copy(alpha = 0.035f),
                        Offset(gutter, ch * rowHeight),
                        Size(width, rowHeight),
                    )
                }
                drawLine(
                    colors.outlineVariant.copy(alpha = 0.35f),
                    Offset(gutter, ch * rowHeight),
                    Offset(size.width, ch * rowHeight)
                )
            }
            for (semitone in 0..120) {
                val x = gutter + width * semitone / 120f
                val octave = semitone % 12 == 0
                drawLine(
                    colors.outlineVariant.copy(alpha = if (octave) 0.85f else 0.23f),
                    Offset(x, 0f),
                    Offset(x, plotHeight)
                )
                if (octave && semitone < 120) {
                    val layout = measurer.measure("C${semitone / 12}", style)
                    drawText(layout, colors.onSurfaceVariant, Offset(x + 2.dp.toPx(), plotHeight))
                }
            }
            val backend = Player.renderingBackend
            for (ch in 0 until count) {
                val midpoint = rowHeight * (ch + 0.5f)
                if (rowHeight >= 9.sp.toPx() || ch % 4 == 0) {
                    val layout = measurer.measure((ch + 1).toString(), style)
                    drawText(
                        layout,
                        colors.onSurfaceVariant,
                        Offset(0f, midpoint - layout.size.height / 2f)
                    )
                }
                val tint = palette[ch % palette.size]
                if (depthMode && isPlaying) {
                    for (age in 7 downTo 1) {
                        val event = pattern.cells.getOrNull(row - age)?.getOrNull(ch)?.note ?: 0
                        if (event !in 1..120) continue
                        val old = Offset(xFor(event - 1), midpoint - rowHeight * age / 20f)
                        drawCircle(
                            tint.copy(alpha = (8 - age) / 18f),
                            (rowHeight * (8 - age) / 55f).coerceIn(0.7f, 5.dp.toPx()),
                            old
                        )
                    }
                }
                val sourcePitch = pitches.getOrNull(row)?.getOrNull(ch) ?: -1
                val livePitch = info.notes[ch] - if (backend == RenderingBackend.LIBXMP) 0 else 1
                val pitch = if (sourcePitch >= 0) sourcePitch else livePitch
                val volume = info.finalVols[ch].coerceIn(0, 64) / 64f
                if (pitch !in 0..119 || info.periods[ch] <= 0 || volume <= 0f) continue
                val radius = (rowHeight * (0.11f + volume * 0.24f)).coerceIn(0.8f, 9.dp.toPx())
                val position = Offset(xFor(pitch), midpoint)
                drawCircle(tint.copy(alpha = 0.22f), radius * 1.45f, position)
                drawCircle(tint, radius, position)
                drawCircle(
                    colors.onSurface.copy(alpha = 0.65f),
                    radius,
                    position,
                    style = Stroke(0.8.dp.toPx())
                )
            }
        }
    }
}
