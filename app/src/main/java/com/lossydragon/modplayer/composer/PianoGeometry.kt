package com.lossydragon.modplayer.composer

import kotlin.math.abs

/** The same two-octave layout is used for rendering and input hit testing. */
internal object PianoGeometry {
    val whites = listOf(0, 2, 4, 5, 7, 9, 11)
    val blacks = listOf(0 to 1, 1 to 3, 3 to 6, 4 to 8, 5 to 10)

    const val WHITE_COUNT = 14
    const val BLACK_WIDTH = 0.62f
    const val BLACK_HEIGHT = 0.62f

    fun hit(x: Float, y: Float, octave: Int): Int? {
        if (x < 0f || x >= 1f || y < 0f || y >= 1f) return null
        val position = x * WHITE_COUNT
        if (y < BLACK_HEIGHT) {
            repeat(2) { group ->
                for ((white, semitone) in blacks) {
                    val center = group * 7 + white + 1
                    if (abs(center - position) <= BLACK_WIDTH / 2) {
                        return encodePitch(octave * 12 + group * 12 + semitone)
                    }
                }
            }
        }
        val index = position.toInt().coerceIn(0, WHITE_COUNT - 1)
        return encodePitch(octave * 12 + index / 7 * 12 + whites[index % 7])
    }
}
