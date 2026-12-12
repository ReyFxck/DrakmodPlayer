package com.lossydragon.modplayer.composer

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Original synthesized samples: no third-party recordings are distributed. */
object SampleLibrary {
    val names = listOf("Sine", "Square", "Saw", "Triangle", "Pluck", "Bell", "Hi-hat", "Piano")

    fun create(index: Int): SampleAsset {
        require(index in names.indices)
        val rng = Random(100 + index)
        val loop = index < 4
        val size = if (loop) 32 else 4096
        val pcm = ByteArray(size) { i ->
            val phase = i * 2 * PI / 32
            val t = i / MOD_SAMPLE_RATE.toDouble()
            val value = when (index) {
                0 -> sin(phase)

                1 -> if (i % 32 < 16) 0.7 else -0.7

                2 -> (i % 32 / 16.0 - 1.0) * 0.8

                3 -> (1.0 - 2.0 * kotlin.math.abs(i % 32 / 16.0 - 1.0)) * 0.8

                4 -> (sin(phase) + sin(phase * 2) * 0.5) * exp(-12 * t) / 1.5

                5 -> (sin(phase) + sin(phase * 2.76) * 0.5) * exp(-7 * t) / 1.5

                6 -> rng.nextDouble(-1.0, 1.0) * exp(-42 * t)

                else -> (sin(phase) + sin(phase * 2) * 0.4 + sin(phase * 3) * 0.2) *
                    exp(-8 * t) / 1.6
            }
            (value * 112).toInt().coerceIn(-128, 127).toByte()
        }
        return SampleAsset.fromPcm(names[index], pcm).copy(loopEnabled = loop)
    }
}
