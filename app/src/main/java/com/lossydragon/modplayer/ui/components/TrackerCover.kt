package com.lossydragon.modplayer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.player.TrackerArtwork
import com.lossydragon.modplayer.player.trackerArt

@Composable
internal fun TrackerCover(type: String, extension: String, modifier: Modifier = Modifier) {
    val style = remember(type, extension) { trackerArt(type, extension) }
    val artwork = remember(style) { TrackerArtwork.bitmap(style).asImageBitmap() }
    Image(artwork, contentDescription = null, modifier = modifier.clip(RoundedCornerShape(9.dp)))
}
