package com.lossydragon.modplayer.player

import com.lossydragon.modplayer.data.OnlineModuleCache
import com.lossydragon.modplayer.model.Module
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The singleton station follows the player even while the Downloads screen is not visible. */
class DiscoveryRadio(
    private val cache: OnlineModuleCache,
    private val player: ModPlayer,
    private val listeningHistory: DiscoveryListeningHistory
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var generation = 0L
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active

    fun start(
        loadCandidates: suspend () -> List<Module>,
        refreshCandidates: Boolean,
        onStarted: () -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        val session = ++generation
        player.reserveRadio(session)
        _active.value = true
        job = scope.launch {
            try {
                var candidates = loadCandidates().distinctBy { it.url }.shuffled()
                require(candidates.isNotEmpty()) { "No modules match this station" }
                var remaining = candidates.iterator()
                var lastUrl = ""
                var started = false
                val rejected = mutableSetOf<String>()
                var consecutiveFailures = 0
                while (player.hasRadio(session)) {
                    if (started && !player.wantsRadioTrack(session)) {
                        delay(750)
                        continue
                    }
                    if (!remaining.hasNext()) {
                        if (refreshCandidates) {
                            candidates = loadCandidates().distinctBy { it.url }
                            rejected.clear()
                        }
                        val next = candidates.filterNot { it.url in rejected }.shuffled()
                        require(next.isNotEmpty()) { "No playable modules remain in this station" }
                        remaining = avoidImmediateRepeat(next, lastUrl).iterator()
                    }
                    val module = remaining.next()
                    val file = try {
                        cache.prepare(module) {
                            player.queueFlow.value.mapTo(mutableSetOf()) { it.filePath }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        rejected.add(module.url)
                        consecutiveFailures++
                        require(rejected.size < candidates.size && consecutiveFailures < 8) {
                            "Radio could not download a playable module"
                        }
                        delay(500)
                        continue
                    }
                    consecutiveFailures = 0
                    if (!player.hasRadio(session)) break
                    listeningHistory.register(file.filePath, module)
                    val accepted = if (!started) {
                        player.startRadio(session, file).also {
                            if (it) {
                                started = true
                                onStarted()
                            }
                        }
                    } else {
                        player.appendRadio(session, file)
                    }
                    if (!accepted) break
                    lastUrl = module.url
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (player.hasRadio(session)) onError(e.message ?: "Radio unavailable")
            } finally {
                player.endRadio(session)
                if (generation == session) _active.value = false
            }
        }
    }

    fun stop() {
        player.endRadio(generation)
        generation++
        job?.cancel()
        job = null
        _active.value = false
    }
}

internal fun avoidImmediateRepeat(modules: List<Module>, lastUrl: String): List<Module> =
    if (modules.size > 1 && modules.first().url == lastUrl) {
        modules.drop(1) + modules.first()
    } else {
        modules
    }
