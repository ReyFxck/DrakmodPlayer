package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lossydragon.modplayer.data.CreditArtist
import com.lossydragon.modplayer.data.collaborators
import com.lossydragon.modplayer.data.creditsFor
import com.lossydragon.modplayer.model.Module
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ArtistConnectionsPanel(tracks: List<Module>, onOpen: (Module) -> Unit) {
    val artists = remember(tracks) {
        tracks.flatMap(::creditsFor).distinctBy { it.key }.sortedBy { it.name.lowercase() }
    }
    var center by remember(tracks) { mutableStateOf(artists.firstOrNull()) }
    var selected by remember { mutableStateOf<CreditArtist?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    val current = center
    if (current == null) {
        Text("No credited artists in your catalogue history yet.", Modifier.padding(12.dp))
        return
    }
    val links = remember(current, tracks) { collaborators(current, tracks) }
    val nodes = links.take(12)
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Box {
                OutlinedButton(onClick = { showMenu = true }) { Text(current.name) }
                DropdownMenu(showMenu, onDismissRequest = { showMenu = false }) {
                    artists.forEach { artist ->
                        DropdownMenuItem(
                            text = { Text(artist.name) },
                            onClick = {
                                center = artist
                                selected = null
                                showMenu = false
                            }
                        )
                    }
                }
            }
            if (nodes.isEmpty()) {
                Text("No co-credited tracks found in your history.")
            } else {
                Canvas(Modifier.fillMaxWidth().height(220.dp)) {
                    val middle = Offset(size.width / 2, size.height / 2)
                    val radius = minOf(size.width, size.height) * 0.35f
                    nodes.forEachIndexed { index, link ->
                        val angle = index * 2.0 * PI / nodes.size
                        val point = middle + Offset(
                            (cos(angle) * radius).toFloat(),
                            (sin(angle) * radius).toFloat()
                        )
                        drawLine(
                            colors.outlineVariant,
                            middle,
                            point,
                            strokeWidth = link.tracks.size.coerceIn(1, 5).dp.toPx()
                        )
                        val color = if (selected?.key == link.artist.key) {
                            colors.tertiary
                        } else {
                            colors.secondary
                        }
                        drawCircle(color, 10.dp.toPx(), point)
                        val layout = measurer.measure("${index + 1}", TextStyle(fontSize = 11.sp))
                        val shift = Offset(layout.size.width / 2f, layout.size.height / 2f)
                        drawText(
                            layout,
                            color = colors.onSecondary,
                            topLeft = point - shift
                        )
                    }
                    drawCircle(colors.primary, 17.dp.toPx(), middle)
                }
            }
        }
        items(nodes) { link ->
            ListItem(
                headlineContent = { Text("${nodes.indexOf(link) + 1}. ${link.artist.name}") },
                supportingContent = { Text("${link.tracks.size} co-credited tracks") },
                modifier = Modifier.clickable { selected = link.artist },
                trailingContent = {
                    TextButton(onClick = {
                        center = link.artist
                        selected = null
                    }) { Text("Explore") }
                }
            )
        }
        val songs = links.firstOrNull { it.artist.key == selected?.key }?.tracks.orEmpty()
        items(songs) { song ->
            ListItem(
                headlineContent = { Text(song.songtitle.ifBlank { song.filename }) },
                modifier = Modifier.clickable { onOpen(song) }
            )
        }
    }
}
