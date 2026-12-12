package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Classic 31-sample, four-channel ProTracker MOD; generated or user-imported samples. */
object ModExporter {

    // Three original Amiga period octaves, with C3 corresponding to 428.
    internal val periods = intArrayOf(
        856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453,
        428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226,
        214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113,
    )

    internal data class Instrument(
        val name: String,
        val data: ByteArray,
        val loop: Boolean,
        val loopStart: Int = 0,
        val loopEnd: Int = data.size,
        val finetune: Int = 0,
        val nativeData: ByteArray = data,
        val bitsPerSample: Int = 8,
        val channels: Int = 1
    )

    internal val instruments: List<Instrument> by lazy {
        val kick = ByteArray(4096) { i ->
            val t = i / 8287.0
            val phase = 2 * PI * (48 * t + 95 * (1 - exp(-30 * t)) / 30)
            (sin(phase) * exp(-15 * t) * 115).toInt().toByte()
        }
        val rng = Random(42)
        val snare = ByteArray(2048) { i ->
            val t = i / 8287.0
            val noise = rng.nextDouble(-1.0, 1.0)
            ((noise * 0.8 + sin(2 * PI * 170 * t) * 0.2) * exp(-20 * t) * 112)
                .toInt().toByte()
        }
        val bass = ByteArray(32) { i ->
            val phase = i * 2 * PI / 32
            (90 * sin(phase) + 24 * sin(phase * 2)).toInt().toByte()
        }
        val lead = ByteArray(32) { i ->
            val phase = i * 2 * PI / 32
            (75 * sin(phase) + 25 * sin(phase * 3)).toInt().toByte()
        }
        listOf(
            Instrument("Kick", kick, false),
            Instrument("Snare", snare, false),
            Instrument("Bass", bass, true),
            Instrument("Lead", lead, true),
        )
    }

    internal fun allInstruments(project: TrackerProject): List<Instrument> =
        instruments.take(project.factoryCount) + project.customSamples.map { sample ->
            Instrument(
                name = sample.name,
                data = if (sample.emptySlot) ByteArray(0) else sample.pcm,
                loop = sample.loopEnabled && !sample.emptySlot,
                loopStart = sample.loopStart,
                loopEnd = sample.loopEnd,
                finetune = sample.finetune,
                nativeData = if (sample.emptySlot) ByteArray(0) else sample.nativePcm,
                bitsPerSample = sample.bitsPerSample,
                channels = sample.channels,
            )
        }

    internal fun instrument(project: TrackerProject, index: Int): Instrument =
        allInstruments(project)[index]

    fun encode(project: TrackerProject, includeVolumes: Boolean = true): ByteArray {
        val compatible = project.patterns.all { pattern ->
            pattern.rowCount == TRACK_ROWS && pattern.notes.all(TrackerFormat.MOD::supportsNote) &&
                pattern.effects.all(TrackerFormat.MOD::supportsEffect)
        }
        require(compatible) { "MOD requires 64 rows and notes in its three-octave range" }
        val compatibleSamples = project.customSamples.all {
            it.channels == 1 && it.xmSettings == XmInstrumentSettings()
        }
        require(compatibleSamples) {
            "MOD cannot preserve stereo or XM instrument settings"
        }
        val instruments = allInstruments(project)
        val channels = project.channelCount
        val out = ByteArrayOutputStream(
            1084 + project.patterns.size * TRACK_ROWS * channels * 4 +
                instruments.sumOf { it.data.size }
        )
        out.fixedText(project.name, 20)
        repeat(31) { index ->
            val sample = instruments.getOrNull(index)
            out.fixedText(sample?.name.orEmpty(), 22)
            out.word((sample?.data?.size ?: 0) / 2)
            out.write((sample?.finetune ?: 0) and 0x0f)
            out.write(
                if (sample == null || project.instrumentMuted(index)) {
                    0
                } else {
                    project.instrumentVolume(index)
                }
            )
            out.word(if (sample?.loop == true) sample.loopStart / 2 else 0)
            out.word(if (sample?.loop == true) (sample.loopEnd - sample.loopStart) / 2 else 1)
        }
        out.write(project.order.size)
        out.write(project.restartPosition)
        repeat(128) { out.write(project.order.getOrElse(it) { 0 }) }
        out.fixedText(
            when (channels) {
                4 -> "M.K."
                in 5..9 -> "${channels}CHN"
                else -> "${channels}CH"
            },
            4,
        )

        // Only patterns referenced by the order table are part of a MOD file.
        val lastPattern = project.order.max()
        for (patternIndex in 0..lastPattern) {
            val pattern = project.patterns[patternIndex]
            // Preserve authored effects. Insert the initial tempo only in a free FX slot.
            val explicitTempo = (0 until channels).any {
                pattern.effect(0, it) in 0xf20..0xfff
            }
            val tempoChannel = if (!explicitTempo && !project.importedModule) {
                (0 until channels).firstOrNull {
                    pattern.effect(0, it) == NO_EFFECT &&
                        (!includeVolumes || pattern.volume(0, it) == -1)
                }
            } else {
                null
            }
            require(
                project.importedModule || tempoChannel != null || explicitTempo ||
                    project.bpm == 125 || patternIndex != project.order.first()
            ) { "Initial BPM needs a free FX slot on the first row or an explicit Fxx tempo" }
            val activeSamples = IntArray(channels) { it % TRACK_CHANNELS + 1 }
            for (row in 0 until TRACK_ROWS) {
                for (channel in 0 until channels) {
                    val note = pattern.note(row, channel)
                    val sample = pattern.sample(row, channel)
                    if (sample > 0) activeSamples[channel] = sample
                    val period = if (note >= 0) periods[note] else 0
                    val tempo = row == 0 && channel == tempoChannel
                    out.write((sample and 0xf0) or (period shr 8))
                    out.write(period and 0xff)
                    val cut = !project.sustainEmptyRows && note == EMPTY_NOTE &&
                        pattern.volume(row, channel) < 0 &&
                        instruments.getOrNull(activeSamples[channel] - 1)?.loop == true
                    val authored = pattern.effect(row, channel)
                    val volume = if (includeVolumes) pattern.volume(row, channel) else -1
                    require(volume < 0 || authored == NO_EFFECT) {
                        "MOD cannot preserve both volume and effect in one cell"
                    }
                    val command = if (volume >= 0) 0xc00 + volume else authored
                    val effect = when {
                        tempo -> 0x0f
                        command != NO_EFFECT -> command shr 8
                        cut -> 0x0c
                        else -> 0
                    }
                    val parameter = when {
                        tempo -> project.bpm

                        effect == 0x0c && activeSamples[channel] <= project.instrumentCount &&
                            project.instrumentMuted(activeSamples[channel] - 1) -> 0

                        command != NO_EFFECT -> command and 0xff

                        else -> 0
                    }
                    out.write(((sample and 0x0f) shl 4) or effect)
                    out.write(parameter)
                }
            }
        }
        instruments.forEach { out.write(it.data) }
        return out.toByteArray()
    }

    /** Short PCM audition with the same sample, tuning, volume and loop as export. */
    internal fun audition(channel: Int, note: Int, volume: Int): ShortArray =
        audition(instruments[channel], note, volume, 5512)

    internal fun audition(
        project: TrackerProject,
        index: Int,
        note: Int,
        durationMillis: Int = 250
    ): ShortArray {
        val volume = if (project.instrumentMuted(index)) 0 else project.instrumentVolume(index)
        val frames = 22_050 * durationMillis.coerceIn(250, 16_000) / 1000
        val custom = project.customSamples.getOrNull(index - project.factoryCount)
        if (project.format == TrackerFormat.XM && custom != null) {
            val key = pitchSemitone(note) + 36
            val slot = custom.xmSettings.keymap.getOrElse(key) { 0 }
            val layer = custom.xmSettings.layers.getOrNull(slot - 1)?.asset
            val asset = layer ?: custom
            val selected = if (layer == null) {
                instrument(project, index)
            } else {
                Instrument(
                    name = asset.name,
                    data = if (asset.emptySlot) ByteArray(0) else asset.pcm,
                    loop = asset.loopEnabled && !asset.emptySlot,
                    loopStart = asset.loopStart,
                    loopEnd = asset.loopEnd,
                    finetune = asset.finetune,
                    nativeData = asset.nativePcm,
                    bitsPerSample = asset.bitsPerSample,
                )
            }
            val loudness = if (project.instrumentMuted(index)) 0 else layer?.volume ?: volume
            return audition(selected, note, loudness, frames, asset.xmSettings.relativeNote)
        }
        return audition(instrument(project, index), note, volume, frames)
    }

    private fun audition(
        sample: Instrument,
        note: Int,
        volume: Int,
        frames: Int,
        relativeNote: Int = 0
    ): ShortArray {
        require(note in 0 until NOTE_COUNT)
        val tuning = 2.0.pow(sample.finetune / 96.0)
        val period = if (note in periods.indices) {
            periods[note].toDouble()
        } else {
            periods[0] / 2.0.pow(pitchSemitone(note) / 12.0)
        }
        val rate = 3_546_895.0 / period / 22_050 * tuning * 2.0.pow(relativeNote / 12.0)
        return ShortArray(frames) { i ->
            val index = (i * rate).toInt()
            val sampleIndex = if (sample.loop && index >= sample.loopEnd) {
                sample.loopStart + (index - sample.loopStart) % (sample.loopEnd - sample.loopStart)
            } else {
                index
            }
            val value = when {
                sampleIndex !in sample.data.indices -> 0

                sample.bitsPerSample == 16 -> {
                    (0 until sample.channels).sumOf { ch ->
                        val offset = (sampleIndex * sample.channels + ch) * 2
                        val low = sample.nativeData[offset].toInt() and 255
                        val high = sample.nativeData[offset + 1].toInt() shl 8
                        low or high
                    } / sample.channels
                }

                else -> sample.data[sampleIndex].toInt() * 256
            }
            val fade = minOf(1.0, (frames - i) / 220.0)
            (value * (volume / 64.0) * fade).toInt().toShort()
        }
    }

    private fun ByteArrayOutputStream.word(value: Int) {
        write(value shr 8)
        write(value and 0xff)
    }

    private fun ByteArrayOutputStream.fixedText(value: String, length: Int) {
        val bytes = value.take(length).map { if (it.code in 32..126) it.code else 63 }
        repeat(length) { write(bytes.getOrElse(it) { 0 }) }
    }
}
