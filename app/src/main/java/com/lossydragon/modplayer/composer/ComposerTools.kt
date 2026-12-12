package com.lossydragon.modplayer.composer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class WaveShape {
    SINE,
    TRIANGLE,
    SAW,
    PULSE,
    NOISE
}

internal object ComposerTools {
    fun synth(shape: WaveShape, duty: Int, harmonics: Int, decay: Boolean): SampleAsset {
        require(duty in 10..90 && harmonics in 0..100)
        val rng = Random(42)
        val size = if (decay || shape == WaveShape.NOISE) 4096 else 32
        val loop = !decay && shape != WaveShape.NOISE
        val pcm = ByteArray(size) { index ->
            val phase = index % 32 / 32.0
            val fundamental = when (shape) {
                WaveShape.SINE -> sin(2 * PI * phase)
                WaveShape.TRIANGLE -> 1 - 4 * abs(phase - 0.5)
                WaveShape.SAW -> 2 * phase - 1
                WaveShape.PULSE -> if (phase < duty / 100.0) 1.0 else -1.0
                WaveShape.NOISE -> rng.nextDouble(-1.0, 1.0)
            }
            val mix = harmonics / 100.0
            val wave = if (shape == WaveShape.NOISE) {
                fundamental
            } else {
                fundamental * (1 - mix / 2) + sin(4 * PI * phase) * mix / 2
            }
            val envelope = if (loop) 1.0 else 1.0 - index.toDouble() / size
            (wave * envelope * 112).toInt().coerceIn(-128, 127).toByte()
        }
        return SampleAsset.fromPcm("Synth ${shape.name}", pcm).copy(loopEnabled = loop)
    }

    /** Original base in a new pattern, leaving every existing pattern untouched. */
    fun generate(
        project: TrackerProject,
        root: Int,
        minor: Boolean,
        groove: Int,
        instrument: Int
    ): TrackerProject {
        require(root in 0..11 && groove in 0..2 && instrument in 1..project.instrumentCount)
        val expanded = project.addPattern()
        if (expanded.patterns.size == project.patterns.size) return project
        val index = expanded.patterns.lastIndex
        val drums = project.factoryInstruments
        val progression = if (minor) listOf(0, 8, 3, 10) else listOf(0, 5, 9, 7)
        val thirds = if (minor) listOf(3, 4, 4, 4) else listOf(4, 4, 3, 4)
        val rhythm = when (groove) {
            0 -> listOf(0, 8)
            1 -> listOf(0, 6, 8, 14)
            else -> listOf(0, 4, 8, 12)
        }
        return expanded.editPattern(index) { blank ->
            var pattern = blank
            repeat(4) { bar ->
                val start = bar * 16
                val bass = root + progression[bar]
                val third = thirds[bar]
                rhythm.forEach { offset ->
                    if (drums) {
                        pattern = pattern.withNote(start + offset, 0, encodePitch(0), 1)
                    }
                    pattern = pattern.withNote(
                        start + offset,
                        2,
                        encodePitch(bass % 12),
                        instrument,
                    )
                }
                if (drums) {
                    pattern = pattern.withNote(start + 4, 1, encodePitch(0), 2)
                    pattern = pattern.withNote(start + 12, 1, encodePitch(0), 2)
                }
                listOf(0, third, 7, third).forEachIndexed { beat, interval ->
                    val note = 12 + (bass + interval) % 12
                    pattern = pattern.withNote(
                        start + beat * 4,
                        3,
                        encodePitch(note),
                        instrument,
                    )
                }
            }
            pattern
        }
    }

    /** A volume automation curve; reject MOD cells that already contain another effect. */
    fun volumeRamp(
        project: TrackerProject,
        patternIndex: Int,
        range: TrackerRange,
        start: Int,
        end: Int
    ): TrackerProject? {
        require(start in 0..64 && end in 0..64)
        val pattern = project.patterns[patternIndex]
        if (project.format == TrackerFormat.MOD) {
            val collision = (range.firstRow..range.lastRow).any { row ->
                (range.firstChannel..range.lastChannel).any { ch ->
                    val fx = pattern.effect(row, ch)
                    fx != NO_EFFECT && fx shr 8 != 12
                }
            }
            if (collision) return null
        }
        return project.editPattern(patternIndex) { source ->
            val effects = source.effects.toMutableList()
            val volumes = source.noteVolumes.toMutableList()
            val duration = maxOf(1, range.lastRow - range.firstRow)
            for (row in range.firstRow..range.lastRow) {
                val delta = row - range.firstRow
                val volume = start + (end - start) * delta / duration
                for (ch in range.firstChannel..range.lastChannel) {
                    val index = row * source.channelCount + ch
                    if (project.format == TrackerFormat.MOD) {
                        effects[index] = 0xc00 or volume
                    } else {
                        // Existing Cxx and the independent VOL column mean the same thing.
                        if (effects[index] shr 8 == 12) effects[index] = NO_EFFECT
                        volumes[index] = volume
                    }
                }
            }
            source.copy(effects = effects, noteVolumes = volumes)
        }
    }

    /** A bounded time/frequency view of the original sample, not of the mixer output. */
    fun spectrogram(data: ByteArray): List<List<Float>> {
        val window = minOf(128, data.size)
        if (window < 2) return emptyList()
        val columns = minOf(48, maxOf(1, data.size / (window / 2)))
        return List(columns) { column ->
            val from = (data.size - window) * column / maxOf(1, columns - 1)
            spectrum(data.copyOfRange(from, from + window))
        }
    }

    /** Windowed magnitude spectrum of a bounded, representative PCM interval. */
    fun spectrum(data: ByteArray): List<Float> {
        val count = minOf(512, data.size)
        if (count < 2) return List(64) { 0f }
        val windowed = DoubleArray(count) { i ->
            data[i].toDouble() / 128 * (0.5 - 0.5 * cos(2 * PI * i / (count - 1)))
        }
        return List(minOf(64, count / 2)) { bin ->
            var real = 0.0
            var imaginary = 0.0
            val phase = 2 * PI * bin / count
            val stepReal = cos(phase)
            val stepImaginary = -sin(phase)
            var oscillatorReal = 1.0
            var oscillatorImaginary = 0.0
            for (i in 0 until count) {
                real += windowed[i] * oscillatorReal
                imaginary += windowed[i] * oscillatorImaginary
                val nextReal = oscillatorReal * stepReal - oscillatorImaginary * stepImaginary
                oscillatorImaginary = oscillatorReal * stepImaginary +
                    oscillatorImaginary * stepReal
                oscillatorReal = nextReal
            }
            (sqrt(real * real + imaginary * imaginary) * 4 / count).toFloat().coerceIn(0f, 1f)
        }
    }
}
