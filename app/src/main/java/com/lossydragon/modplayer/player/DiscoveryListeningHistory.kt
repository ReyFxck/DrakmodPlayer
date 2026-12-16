package com.lossydragon.modplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.Module
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Count only when audio actually starts, not when a radio track is prefetched. */
@OptIn(UnstableApi::class)
class DiscoveryListeningHistory(private val player: ModPlayer, private val prefs: AppPreferences) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val registered = linkedMapOf<String, Module>()
    private var lastPlayedPath: String? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val path = this@DiscoveryListeningHistory.player.queueFlow.value
                    .getOrNull(player.currentMediaItemIndex)?.filePath
                if (path == null || path != lastPlayedPath && path !in registered) {
                    lastPlayedPath = null
                }
                if (!player.isPlaying || path == null || path == lastPlayedPath) return
                val module = registered[path] ?: return
                lastPlayedPath = path
                scope.launch {
                    try {
                        prefs.recordDiscoveryPlay(module)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Statistics must never interrupt audio playback.
                    }
                }
            }
        })
    }

    fun register(path: String, module: Module) {
        registered.remove(path)
        registered[path] = module
        while (registered.size > 256) registered.remove(registered.keys.first())
    }
}
