package com.lossydragon.modplayer.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.lossydragon.modplayer.db.AppPreferences
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.canIndexSamples
import com.lossydragon.modplayer.model.discoveryKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Count only when audio actually starts, not when a radio track is prefetched. */
@OptIn(UnstableApi::class)
class DiscoveryListeningHistory(
    private val player: ModPlayer,
    private val prefs: AppPreferences,
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sampleLock = Mutex()
    private val registered = linkedMapOf<String, Module>()
    private var lastPlayedPath: String? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val path = this@DiscoveryListeningHistory.player.queueFlow.value
                    .getOrNull(player.currentMediaItemIndex)?.filePath
                if (path == null || (path != lastPlayedPath && path !in registered)) {
                    lastPlayedPath = null
                }
                if (!player.isPlaying || path == null || path == lastPlayedPath) return
                val source = registered[path] ?: return
                val vars = this@DiscoveryListeningHistory.player.technicalMetadata()
                val module = source.copy(
                    channels = vars.chn.takeIf { it > 0 } ?: source.channels,
                    durationMs = vars.seqData.firstOrNull()?.duration ?: source.durationMs,
                    instrumentCount = vars.ins.takeIf { it > 0 } ?: source.instrumentCount,
                    instruments = source.instruments.ifBlank {
                        vars.instruments.joinToString("\n")
                    },
                )
                registered[path] = module
                lastPlayedPath = path
                scope.launch {
                    try {
                        prefs.recordDiscoveryPlay(module)
                        indexSamples(path, module)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Statistics must never interrupt audio playback.
                    }
                }
            }
        })
    }

    private suspend fun indexSamples(path: String, module: Module) = sampleLock.withLock {
        val record = prefs.getDiscoveryPlaysFlow().first().firstOrNull {
            it.module.discoveryKey == module.discoveryKey
        }
        if (record == null) return@withLock
        if (record.fileSha256.isEmpty()) {
            val digest = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(
                    Uri.parse(path)
                )?.use(ModuleFileFingerprint::read)
            }
            if (digest !=
                null
            ) {
                prefs.recordDiscoveryFingerprint(module, digest.first, digest.second)
            }
        }
        if (record.sampleScanDone || !module.canIndexSamples()) return@withLock
        val hashes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(Uri.parse(path))?.use(SampleFingerprints::read)
        } ?: return@withLock
        prefs.recordDiscoverySamples(module, hashes)
    }

    fun metadata(path: String): Module? = registered[path]

    fun register(path: String, module: Module) {
        registered.remove(path)
        registered[path] = module
        while (registered.size > 256) registered.remove(registered.keys.first())
    }
}
