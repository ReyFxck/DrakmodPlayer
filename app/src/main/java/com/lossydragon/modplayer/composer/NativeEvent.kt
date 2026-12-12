package com.lossydragon.modplayer.composer

/** The shared editor event stream, without going through a MOD period or header. */
internal data class NativeEvent(
    val note: Int,
    val sample: Int,
    val volume: Int,
    val effect: Int,
    val parameter: Int
)

internal fun nativeEvents(project: TrackerProject, format: TrackerFormat): List<List<NativeEvent>> {
    val channels = project.channelCount
    val instruments = ModExporter.allInstruments(project)
    val compatible = project.patterns.all { pattern ->
        (format.variableRows || pattern.rowCount == TRACK_ROWS) &&
            pattern.notes.all(format::supportsNote) && pattern.effects.all(format::supportsEffect)
    }
    require(compatible) { "Pattern rows or pitches are outside the selected format's range" }
    return List(project.order.max() + 1) { index ->
        val pattern = project.patterns[index]
        val explicitTempo = (0 until channels).any {
            val effect = pattern.effect(0, it)
            effect in 0xf20..0xfff ||
                effect.takeIf(::isNativeEffect)?.let { value ->
                    val code = (value shr 8) and 255
                    code == if (format == TrackerFormat.XM) 15 else 20
                } == true
        }
        val tempoChannel = if (!explicitTempo && !project.importedModule) {
            (0 until channels).firstOrNull { pattern.effect(0, it) == NO_EFFECT }
        } else {
            null
        }
        val active = IntArray(channels) { it % TRACK_CHANNELS + 1 }
        List(pattern.notes.size) { cell ->
            val row = cell / channels
            val channel = cell % channels
            val note = pattern.note(row, channel)
            val sample = pattern.sample(row, channel)
            val volume = pattern.volume(row, channel)
            if (sample > 0) active[channel] = sample
            val command = pattern.effect(row, channel)
            val tempo = row == 0 && channel == tempoChannel
            val cut = !project.sustainEmptyRows && note == EMPTY_NOTE && volume < 0 &&
                instruments.getOrNull(active[channel] - 1)?.loop == true
            val effect = when {
                tempo -> 15
                command != NO_EFFECT -> command shr 8
                cut -> 12
                else -> 0
            }
            val parameter = when {
                tempo -> project.bpm

                effect == 12 && active[channel] <= project.instrumentCount &&
                    project.instrumentMuted(active[channel] - 1) -> 0

                command != NO_EFFECT -> command and 255

                else -> 0
            }
            NativeEvent(note, sample, volume, effect, parameter)
        }
    }
}
