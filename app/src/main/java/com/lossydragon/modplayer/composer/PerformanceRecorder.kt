package com.lossydragon.modplayer.composer

import kotlin.math.roundToInt

/** Quantized placement from monotonic elapsed time; never overwrites an existing event. */
internal class PerformanceRecorder(
    val pattern: Int,
    private val startRow: Int,
    private val startChannel: Int,
    bpm: Int,
    speed: Int
) {
    private val rowMs = speed * 2500.0 / bpm.coerceAtLeast(1)
    private var first: Long? = null

    fun target(
        timestamp: Long,
        current: TrackerPattern
    ): Pair<Int, Int>? {
        val start = first ?: timestamp.also { first = it }
        val row = startRow + ((timestamp - start).coerceAtLeast(0) / rowMs).roundToInt()
        if (row !in 0 until current.rowCount) return null
        val channel = (startChannel until current.channelCount).firstOrNull { index ->
            current.note(row, index) == EMPTY_NOTE && current.sample(row, index) == 0 &&
                current.effect(row, index) == NO_EFFECT && current.volume(row, index) == -1
        } ?: return null
        return row to channel
    }
}
