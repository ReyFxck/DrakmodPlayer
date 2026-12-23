package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.lossydragon.renderer.Player
import com.lossydragon.renderer.RenderingBackend
import com.lossydragon.renderer.model.ChannelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Live pitch/volume map: one main voice per tracker channel. No synthetic notes. */
@Composable
fun NoteDotsView(numChannels: Int, isPlaying: Boolean, modifier: Modifier = Modifier) {
    val count = numChannels.coerceIn(0, 64)
    val owner = LocalLifecycleOwner.current
    var info by remember(count) { mutableStateOf(ChannelInfo()) }
    val colors = MaterialTheme.colorScheme
    val palette = listOf(colors.primary, colors.secondary, colors.tertiary, colors.onSurface)
    val measurer = rememberTextMeasurer()
    LaunchedEffect(owner, count, isPlaying) {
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
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.player_note_dots),
            style = MaterialTheme.typography.titleMedium
        )
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            if (count == 0) return@Canvas
            val gutter = 28.dp.toPx()
            val width = (size.width - gutter).coerceAtLeast(1f)
            val rowHeight = size.height / count
            val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            for (octave in 0..9) {
                val x = gutter + width * octave / 10f
                drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height))
            }
            for (channel in 0 until count) {
                val midpoint = rowHeight * (channel + 0.5f)
                if (channel % 2 == 0) {
                    drawRoundRect(
                        colors.surfaceContainer,
                        Offset(gutter, channel * rowHeight),
                        Size(width, rowHeight),
                        CornerRadius(2.dp.toPx()),
                    )
                }
                if (rowHeight >= 9.sp.toPx() || channel % 4 == 0) {
                    val layout = measurer.measure((channel + 1).toString(), style)
                    drawText(
                        layout,
                        colors.onSurfaceVariant,
                        Offset(
                            0f,
                            midpoint - layout.size.height / 2f
                        )
                    )
                }
                val note =
                    info.notes[channel] -
                        if (Player.renderingBackend == RenderingBackend.OPENMPT) 1 else 0
                val volume = info.finalVols[channel].coerceIn(0, 64) / 64f
                if (note !in 0..119 || info.periods[channel] <= 0 || volume <= 0f) continue
                val radius = (rowHeight * (0.16f + volume * 0.30f)).coerceIn(1f, 12.dp.toPx())
                val x = gutter + width * (note + 0.5f) / 120f
                drawCircle(
                    palette[info.samples[channel].coerceAtLeast(0) % palette.size],
                    radius,
                    Offset(x, midpoint),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            for (octave in 0..9) Text("C$octave", style = MaterialTheme.typography.labelSmall)
        }
    }
}
