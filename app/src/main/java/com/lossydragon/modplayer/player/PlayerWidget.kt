package com.lossydragon.modplayer.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.lossydragon.modplayer.MainActivity
import com.lossydragon.modplayer.R

/** Home-screen controller for the existing media service; does not start media unexpectedly. */
@OptIn(UnstableApi::class)
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { manager.updateAppWidget(it, views(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val player = activePlayer ?: return
        if (player.currentMediaItem == null) return
        when (intent.action) {
            PLAY_PAUSE -> if (player.playWhenReady) player.pause() else player.play()

            PREVIOUS -> if (player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS)) {
                player.seekToPrevious()
            }

            NEXT -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()

            else -> return
        }
        publish(context)
    }

    companion object {
        private const val PLAY_PAUSE = "com.lossydragon.modplayer.widget.PLAY_PAUSE"
        private const val PREVIOUS = "com.lossydragon.modplayer.widget.PREVIOUS"
        private const val NEXT = "com.lossydragon.modplayer.widget.NEXT"

        // Accessed only on the main thread, just like the Media3 player.
        private var activePlayer: ModPlayer? = null

        internal fun attach(context: Context, player: ModPlayer) {
            activePlayer = player
            publish(context)
        }

        internal fun detach(context: Context) {
            activePlayer = null
            publish(context)
        }

        internal fun publish(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val player = activePlayer
            val hasTrack = player?.currentMediaItem != null
            val title = if (hasTrack) player?.mediaMetadata?.title else null
            val artist = if (hasTrack) player?.mediaMetadata?.artist else null
            val playing = hasTrack && player?.playWhenReady == true
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            fun action(id: Int, name: String) = if (hasTrack) {
                PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, PlayerWidget::class.java).setAction(name),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else {
                open
            }
            return RemoteViews(context.packageName, R.layout.player_widget).apply {
                setTextViewText(R.id.widget_title, title ?: context.getString(R.string.app_name))
                setTextViewText(
                    R.id.widget_artist,
                    artist ?: context.getString(R.string.widget_no_track)
                )
                setImageViewBitmap(
                    R.id.widget_cover,
                    player?.mediaMetadata?.artworkData?.let { data ->
                        BitmapFactory.decodeByteArray(data, 0, data.size)
                    } ?: TrackerArtwork.bitmap(trackerArt(artist?.toString().orEmpty()))
                )
                setImageViewResource(
                    R.id.widget_play,
                    if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                )
                setContentDescription(
                    R.id.widget_play,
                    context.getString(if (playing) R.string.desc_pause else R.string.play)
                )
                setOnClickPendingIntent(R.id.widget_title, open)
                setOnClickPendingIntent(R.id.widget_cover, open)
                setOnClickPendingIntent(R.id.widget_play, action(1, PLAY_PAUSE))
                setOnClickPendingIntent(R.id.widget_previous, action(2, PREVIOUS))
                setOnClickPendingIntent(R.id.widget_next, action(3, NEXT))
            }
        }
    }
}
