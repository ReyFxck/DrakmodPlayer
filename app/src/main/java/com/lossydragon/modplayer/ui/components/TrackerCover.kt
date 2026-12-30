package com.lossydragon.modplayer.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.player.TrackDecorations
import com.lossydragon.modplayer.player.TrackerArtwork
import com.lossydragon.modplayer.player.trackerArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun TrackerCover(
    type: String,
    extension: String,
    modifier: Modifier = Modifier,
    modulePath: String? = null
) {
    val context = LocalContext.current
    val style = remember(type, extension) { trackerArt(type, extension) }
    val artwork = remember(style) { TrackerArtwork.bitmap(style).asImageBitmap() }
    val revision by TrackDecorations.revision.collectAsState()
    val custom by produceState<ImageBitmap?>(null, modulePath, revision) {
        value = null
        if (modulePath != null) {
            value = withContext(Dispatchers.IO) {
                TrackDecorations.cover(context, modulePath)?.let {
                    BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                }
            }
        }
    }
    Image(
        custom ?: artwork,
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(9.dp)),
        contentScale = ContentScale.Crop
    )
}
