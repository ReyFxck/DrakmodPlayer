package com.lossydragon.modplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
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
import kotlinx.coroutines.withTimeoutOrNull

enum class RadioPhase { IDLE, CATALOGUE, DOWNLOAD, STARTING, ACTIVE, ERROR }

data class RadioStatus(
    val phase: RadioPhase = RadioPhase.IDLE,
    val title: String = "",
    val attempt: Int = 1,
    val error: String = ""
) {
    val active: Boolean
        get() = phase != RadioPhase.IDLE && phase != RadioPhase.ERROR
}

/** The singleton station follows the player even while the Downloads screen is not visible. */
@OptIn(UnstableApi::class)
class DiscoveryRadio(
    private val cache: OnlineModuleCache,
    private val player: ModPlayer,
    private val listeningHistory: DiscoveryListeningHistory
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var generation = 0L
    private val _status = MutableStateFlow(RadioStatus())
    val status: StateFlow<RadioStatus> = _status

    fun start(
        loadCandidates: suspend () -> List<Module>,
        refreshCandidates: Boolean,
        onStarted: () -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        val session = ++generation
        player.reserveRadio(session)
        _status.value = RadioStatus(RadioPhase.CATALOGUE)
        job = scope.launch {
            try {
                var candidates = withTimeoutOrNull(90_000) { loadCandidates() }
                    ?.distinctBy { it.url }?.shuffled()
                    ?: error("Radio catalogue timed out")
                require(candidates.isNotEmpty()) { "No modules match this station" }
                var remaining = prioritizeFirstRadioTrack(candidates).iterator()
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
                            candidates = withTimeoutOrNull(90_000) { loadCandidates() }
                                ?.distinctBy { it.url }
                                ?: error("Radio catalogue timed out")
                            rejected.retainAll(candidates.map { it.url }.toSet())
                        }
                        val next = candidates.filterNot { it.url in rejected }.shuffled()
                        require(next.isNotEmpty()) { "No playable modules remain in this station" }
                        remaining = avoidImmediateRepeat(next, lastUrl).iterator()
                    }
                    val module = remaining.next()
                    if (!started) {
                        _status.value = RadioStatus(
                            RadioPhase.DOWNLOAD,
                            module.songtitle.ifBlank { module.filename },
                            consecutiveFailures + 1,
                        )
                    }
                    val file = try {
                        withTimeoutOrNull(if (started) 60_000L else 45_000L) {
                            cache.prepare(module) {
                                player.queueFlow.value.mapTo(mutableSetOf()) { it.filePath }
                            }
                        } ?: error("Radio download timed out")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        rejected.add(module.url)
                        consecutiveFailures++
                        require(rejected.size < candidates.size && consecutiveFailures < 5) {
                            "Radio could not download a playable module"
                        }
                        delay(500)
                        continue
                    }
                    if (!player.hasRadio(session)) break
                    listeningHistory.register(file.filePath, module)
                    val accepted = if (!started) {
                        _status.value = RadioStatus(RadioPhase.STARTING, file.moduleName)
                        if (!player.startRadio(session, file)) break
                        // Read the real engine phase rather than treating an accepted queue as audio.
                        val playing = withTimeoutOrNull(20_000L) {
                            while (player.hasRadio(session) &&
                                !player.isRadioPlaying(session, file.filePath)
                            ) {
                                delay(100)
                            }
                            player.isRadioPlaying(session, file.filePath)
                        }
                        if (playing != true) {
                            if (generation == session && (
                                    player.hasRadio(session) ||
                                        player.radioPlaybackFailed(session)
                                    )
                            ) {
                                player.stop()
                                rejected.add(module.url)
                                consecutiveFailures++
                                require(
                                    rejected.size < candidates.size && consecutiveFailures < 5
                                ) {
                                    "Radio could not start a playable module"
                                }
                                player.reserveRadio(session)
                                continue
                            }
                            break
                        }
                        started = true
                        _status.value = RadioStatus(RadioPhase.ACTIVE)
                        onStarted()
                        true
                    } else {
                        player.appendRadio(session, file)
                    }
                    if (!accepted) break
                    consecutiveFailures = 0
                    lastUrl = module.url
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == session) {
                    val message = if (_status.value.phase == RadioPhase.STARTING) {
                        "Radio playback did not start"
                    } else {
                        e.message ?: "Radio unavailable"
                    }
                    _status.value = RadioStatus(RadioPhase.ERROR, error = message)
                    onError(message)
                }
            } finally {
                player.endRadio(session)
                if (generation == session && _status.value.phase != RadioPhase.ERROR) {
                    _status.value = RadioStatus()
                }
            }
        }
    }

    fun stop() {
        if (player.hasRadio(generation) && _status.value.phase == RadioPhase.STARTING) {
            player.stop()
        }
        player.endRadio(generation)
        generation++
        job?.cancel()
        job = null
        _status.value = RadioStatus()
    }
}

internal fun avoidImmediateRepeat(modules: List<Module>, lastUrl: String): List<Module> =
    if (modules.size > 1 && modules.first().url == lastUrl) {
        modules.drop(1) + modules.first()
    } else {
        modules
    }

/** Pick a random small first track if available; leave all other formats and sizes in the queue. */
internal fun prioritizeFirstRadioTrack(modules: List<Module>): List<Module> {
    val first = modules.indexOfFirst { it.bytes in 1..1024 * 1024 }
    return if (first > 0) {
        listOf(modules[first]) + modules.take(first) + modules.drop(first + 1)
    } else {
        modules
    }
}
