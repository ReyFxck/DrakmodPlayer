package com.lossydragon.modplayer.composer

import kotlin.math.abs

/** The same one- or two-octave layout is used for rendering and input hit testing. */
internal object PianoGeometry {
    val whites = listOf(0, 2, 4, 5, 7, 9, 11)
    val blacks = listOf(0 to 1, 1 to 3, 3 to 6, 4 to 8, 5 to 10)

    fun octavesForWidth(widthDp: Int): Int = if (widthDp < 600) 1 else 2
    fun whiteCount(octaves: Int): Int = 7 * octaves

    fun octaveRange(format: TrackerFormat, octaves: Int): IntRange {
        require(octaves in 1..2)
        return format.pitchRange.first / 12..format.pitchRange.last / 12 - (octaves - 1)
    }

    /** Preserve the viewport when the selected cell is already visible. */
    fun revealOffset(start: Int, end: Int, viewport: Int, offset: Int, maxOffset: Int): Int {
        val target = when {
            start < offset -> start
            end > offset + viewport -> end - viewport
            else -> offset
        }
        return target.coerceIn(0, maxOffset)
    }

    const val BLACK_WIDTH = 0.62f
    const val BLACK_HEIGHT = 0.62f

    fun hit(x: Float, y: Float, octave: Int, octaves: Int = 2): Int? {
        require(octaves in 1..2)
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0f || x >= 1f || y < 0f || y >= 1f) return null
        val count = whiteCount(octaves)
        val position = x * count
        if (y < BLACK_HEIGHT) {
            repeat(octaves) { group ->
                for ((white, semitone) in blacks) {
                    val center = group * 7 + white + 1
                    if (abs(center - position) <= BLACK_WIDTH / 2) {
                        return encodePitch(octave * 12 + group * 12 + semitone)
                    }
                }
            }
        }
        val index = position.toInt().coerceIn(0, count - 1)
        return encodePitch(octave * 12 + index / 7 * 12 + whites[index % 7])
    }
}
