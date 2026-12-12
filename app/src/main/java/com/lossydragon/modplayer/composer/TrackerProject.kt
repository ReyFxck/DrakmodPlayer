package com.lossydragon.modplayer.composer

import kotlinx.serialization.Serializable

const val TRACK_CHANNELS = 4
const val TRACK_ROWS = 64
const val EMPTY_NOTE = -1
const val NOTE_COUNT = 36
const val MAX_PATTERNS = 16

@Serializable
data class TrackerPattern(
    val notes: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { EMPTY_NOTE }
) {
    init {
        require(notes.size == TRACK_ROWS * TRACK_CHANNELS)
        require(notes.all { it in EMPTY_NOTE until NOTE_COUNT })
    }

    fun note(row: Int, channel: Int): Int = notes[row * TRACK_CHANNELS + channel]

    fun withNote(row: Int, channel: Int, note: Int): TrackerPattern {
        require(row in 0 until TRACK_ROWS && channel in 0 until TRACK_CHANNELS)
        require(note in EMPTY_NOTE until NOTE_COUNT)
        val edited = notes.toMutableList().apply { set(row * TRACK_CHANNELS + channel, note) }
        return copy(notes = edited)
    }
}

@Serializable
data class TrackerProject(
    val name: String = "Untitled",
    val bpm: Int = 125,
    val patterns: List<TrackerPattern> = listOf(TrackerPattern()),
    val order: List<Int> = listOf(0),
    val volumes: List<Int> = listOf(48, 40, 44, 36),
    val muted: List<Boolean> = List(TRACK_CHANNELS) { false },
    val loop: Boolean = true
) {
    init {
        require(name.length <= 80)
        require(bpm in 32..255)
        require(patterns.size in 1..MAX_PATTERNS)
        require(order.size in 1..128 && order.all { it in patterns.indices })
        require(volumes.size == TRACK_CHANNELS && volumes.all { it in 0..64 })
        require(muted.size == TRACK_CHANNELS)
    }

    fun withNote(pattern: Int, row: Int, channel: Int, note: Int): TrackerProject =
        copy(
            patterns = patterns.toMutableList().apply {
                set(pattern, get(pattern).withNote(row, channel, note))
            }
        )

    fun addPattern(): TrackerProject {
        if (patterns.size >= MAX_PATTERNS || order.size >= 128) return this
        return copy(patterns = patterns + TrackerPattern(), order = order + patterns.size)
    }

    fun duplicatePattern(index: Int): TrackerProject {
        require(index in patterns.indices)
        if (patterns.size >= MAX_PATTERNS || order.size >= 128) return this
        return copy(patterns = patterns + patterns[index], order = order + patterns.size)
    }

    fun appendOrder(pattern: Int): TrackerProject {
        require(pattern in patterns.indices)
        return if (order.size >= 128) this else copy(order = order + pattern)
    }

    fun moveOrder(index: Int, delta: Int): TrackerProject {
        if (index !in order.indices || index + delta !in order.indices) return this
        val edited = order.toMutableList()
        val pattern = edited.removeAt(index)
        edited.add(index + delta, pattern)
        return copy(order = edited)
    }

    fun removeOrder(index: Int): TrackerProject {
        if (order.size <= 1 || index !in order.indices) return this
        return copy(order = order.filterIndexed { position, _ -> position != index })
    }

    fun withVolume(channel: Int, volume: Int): TrackerProject =
        copy(volumes = volumes.toMutableList().apply { set(channel, volume) })

    fun toggleMute(channel: Int): TrackerProject =
        copy(muted = muted.toMutableList().apply { set(channel, !get(channel)) })

    companion object {
        fun starter(): TrackerProject {
            var project = TrackerProject()
            for (row in 0 until TRACK_ROWS step 16) {
                project = project.withNote(0, row, 0, 12)
                project = project.withNote(0, row + 8, 0, 12)
                project = project.withNote(0, row + 4, 1, 12)
                project = project.withNote(0, row + 12, 1, 12)
                project = project.withNote(0, row + 2, 2, 0)
                project = project.withNote(0, row + 10, 2, 7)
                project = project.withNote(0, row + 6, 3, 24)
                project = project.withNote(0, row + 14, 3, 28)
            }
            return project
        }
    }
}

private val pitches = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun noteName(note: Int): String =
    if (note == EMPTY_NOTE) "—" else pitches[note % 12] + (note / 12 + 2)
