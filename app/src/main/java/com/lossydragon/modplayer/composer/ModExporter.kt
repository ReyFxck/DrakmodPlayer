package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Classic 31-sample, four-channel ProTracker MOD; all samples are generated here. */
object ModExporter {
    private const val PATTERN_BYTES = 1024

    // Three original Amiga period octaves, with C3 corresponding to 428.
    private val periods = intArrayOf(
        856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453,
        428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226,
        214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113,
    )

    internal data class Instrument(val name: String, val data: ByteArray, val loop: Boolean)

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

    fun encode(project: TrackerProject): ByteArray {
        val out = ByteArrayOutputStream(
            1084 + project.patterns.size * PATTERN_BYTES + instruments.sumOf { it.data.size }
        )
        out.fixedText(project.name, 20)
        repeat(31) { index ->
            val sample = instruments.getOrNull(index)
            out.fixedText(sample?.name.orEmpty(), 22)
            out.word((sample?.data?.size ?: 0) / 2)
            out.write(0) // finetune
            out.write(if (sample == null || project.muted[index]) 0 else project.volumes[index])
            out.word(0)
            out.word(if (sample?.loop == true) sample.data.size / 2 else 1)
        }
        out.write(project.order.size)
        out.write(0x7f)
        repeat(128) { out.write(project.order.getOrElse(it) { 0 }) }
        out.fixedText("M.K.", 4)

        // Only patterns referenced by the order table are part of a MOD file.
        val lastPattern = project.order.max()
        for (patternIndex in 0..lastPattern) {
            val pattern = project.patterns[patternIndex]
            val activeSamples = IntArray(TRACK_CHANNELS) { it + 1 }
            for (row in 0 until TRACK_ROWS) {
                for (channel in 0 until TRACK_CHANNELS) {
                    val note = pattern.note(row, channel)
                    val sample = if (note >= 0) pattern.sample(row, channel) else 0
                    if (sample > 0) activeSamples[channel] = sample
                    val period = if (note >= 0) periods[note] else 0
                    val tempo = row == 0 && channel == 0
                    out.write((sample and 0xf0) or (period shr 8))
                    out.write(period and 0xff)
                    val cut = !project.sustainEmptyRows && note == EMPTY_NOTE &&
                        instruments[activeSamples[channel] - 1].loop
                    val command = pattern.effect(row, channel)
                    val effect = when {
                        tempo -> 0x0f
                        command != NO_EFFECT -> command shr 8
                        cut -> 0x0c
                        else -> 0
                    }
                    val parameter = when {
                        tempo -> project.bpm
                        effect == 0x0c && project.muted[activeSamples[channel] - 1] -> 0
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

    /** Short PCM audition using the same generated waveforms and Amiga pitch as export. */
    internal fun audition(channel: Int, note: Int, volume: Int): ShortArray {
        require(channel in instruments.indices && note in periods.indices)
        val sample = instruments[channel]
        val rate = 3_546_895.0 / periods[note] / 22_050
        return ShortArray(5_512) { i ->
            val index = (i * rate).toInt()
            val value = if (sample.loop) {
                sample.data[index % sample.data.size].toInt()
            } else {
                sample.data.getOrNull(index)?.toInt() ?: 0
            }
            val fade = minOf(1.0, (5_512 - i) / 220.0)
            (value * 256 * (volume / 64.0) * fade).toInt().toShort()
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
