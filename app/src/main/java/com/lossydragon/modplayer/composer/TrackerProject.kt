package com.lossydragon.modplayer.composer

import kotlinx.serialization.Serializable

const val TRACK_CHANNELS = 4
const val TRACK_ROWS = 64
const val HOLD_NOTE = -2
const val EMPTY_NOTE = -1
const val NO_EFFECT = -1
const val NOTE_COUNT = 36
const val MAX_PATTERNS = 16

/** Inclusive rectangular selection in a 64-row, four-channel MOD pattern. */
data class TrackerRange(
    val firstRow: Int,
    val lastRow: Int,
    val firstChannel: Int,
    val lastChannel: Int
) {
    init {
        require(firstRow in 0 until TRACK_ROWS && lastRow in firstRow until TRACK_ROWS)
        require(
            firstChannel in 0 until TRACK_CHANNELS &&
                lastChannel in firstChannel until TRACK_CHANNELS
        )
    }

    fun contains(row: Int, channel: Int): Boolean =
        row in firstRow..lastRow && channel in firstChannel..lastChannel

    companion object {
        fun between(row: Int, channel: Int, endRow: Int, endChannel: Int): TrackerRange =
            TrackerRange(
                minOf(row, endRow),
                maxOf(row, endRow),
                minOf(channel, endChannel),
                maxOf(channel, endChannel),
            )
    }
}

data class TrackerBlock(
    val rows: Int,
    val channels: Int,
    val notes: List<Int>,
    val samples: List<Int>,
    val effects: List<Int>
) {
    fun fits(row: Int, channel: Int, instrumentCount: Int): Boolean =
        row >= 0 && channel >= 0 && row + rows <= TRACK_ROWS &&
            channel + channels <= TRACK_CHANNELS && samples.all { it <= instrumentCount }
}

@Serializable
data class TrackerPattern(
    val notes: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { EMPTY_NOTE },
    val samples: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { 0 },
    val effects: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { NO_EFFECT }
) {
    init {
        require(notes.size == TRACK_ROWS * TRACK_CHANNELS)
        require(notes.all { it in HOLD_NOTE until NOTE_COUNT })
        require(samples.size == notes.size && samples.all { it in 0..MAX_INSTRUMENTS })
        require(effects.size == notes.size && effects.all { it in NO_EFFECT..0xfff })
    }

    fun note(row: Int, channel: Int): Int = notes[row * TRACK_CHANNELS + channel]

    fun sample(row: Int, channel: Int): Int =
        samples[row * TRACK_CHANNELS + channel].takeIf { it > 0 } ?: channel + 1

    fun effect(row: Int, channel: Int): Int = effects[row * TRACK_CHANNELS + channel]

    fun withNote(row: Int, channel: Int, note: Int, sample: Int = 0): TrackerPattern {
        require(row in 0 until TRACK_ROWS && channel in 0 until TRACK_CHANNELS)
        require(note in HOLD_NOTE until NOTE_COUNT && sample in 0..MAX_INSTRUMENTS)
        val index = row * TRACK_CHANNELS + channel
        return copy(
            notes = notes.toMutableList().apply { set(index, note) },
            samples = samples.toMutableList().apply { set(index, if (note >= 0) sample else 0) },
        )
    }

    fun withEffect(row: Int, channel: Int, effect: Int): TrackerPattern {
        require(row in 0 until TRACK_ROWS && channel in 0 until TRACK_CHANNELS)
        val index = row * TRACK_CHANNELS + channel
        require(effect in NO_EFFECT..0xfff)
        return copy(effects = effects.toMutableList().apply { set(index, effect) })
    }

    fun clearCell(row: Int, channel: Int): TrackerPattern =
        withNote(row, channel, EMPTY_NOTE).withEffect(row, channel, NO_EFFECT)

    fun copyBlock(range: TrackerRange): TrackerBlock {
        val indices = (range.firstRow..range.lastRow).flatMap { row ->
            (range.firstChannel..range.lastChannel).map { channel ->
                row * TRACK_CHANNELS + channel
            }
        }
        return TrackerBlock(
            rows = range.lastRow - range.firstRow + 1,
            channels = range.lastChannel - range.firstChannel + 1,
            notes = indices.map { notes[it] },
            // Resolve implicit source-channel instruments before moving to another channel.
            samples = indices.map {
                if (notes[it] >= 0) sample(it / TRACK_CHANNELS, it % TRACK_CHANNELS) else 0
            },
            effects = indices.map { effects[it] },
        )
    }

    fun pasteBlock(
        row: Int,
        channel: Int,
        block: TrackerBlock,
        instrumentCount: Int
    ): TrackerPattern {
        require(block.fits(row, channel, instrumentCount))
        val newNotes = notes.toMutableList()
        val newSamples = samples.toMutableList()
        val newEffects = effects.toMutableList()
        repeat(block.rows) { r ->
            repeat(block.channels) { c ->
                val source = r * block.channels + c
                val target = (row + r) * TRACK_CHANNELS + channel + c
                newNotes[target] = block.notes[source]
                newSamples[target] = block.samples[source]
                newEffects[target] = block.effects[source]
            }
        }
        return copy(notes = newNotes, samples = newSamples, effects = newEffects)
    }

    fun clearBlock(range: TrackerRange): TrackerPattern = copy(
        notes = notes.mapIndexed { index, note ->
            if (range.contains(index / TRACK_CHANNELS, index % TRACK_CHANNELS)) EMPTY_NOTE else note
        },
        samples = samples.mapIndexed { index, sample ->
            if (range.contains(index / TRACK_CHANNELS, index % TRACK_CHANNELS)) 0 else sample
        },
        effects = effects.mapIndexed { index, effect ->
            if (range.contains(index / TRACK_CHANNELS, index % TRACK_CHANNELS)) {
                NO_EFFECT
            } else {
                effect
            }
        },
    )

    fun canTranspose(range: TrackerRange, semitones: Int): Boolean =
        notes.withIndex().all { (index, note) ->
            note < 0 || !range.contains(index / TRACK_CHANNELS, index % TRACK_CHANNELS) ||
                note + semitones in 0 until NOTE_COUNT
        }

    fun transpose(range: TrackerRange, semitones: Int): TrackerPattern {
        require(canTranspose(range, semitones))
        return copy(
            notes = notes.mapIndexed { index, note ->
                if (note >= 0 && range.contains(index / TRACK_CHANNELS, index % TRACK_CHANNELS)) {
                    note + semitones
                } else {
                    note
                }
            },
        )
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
    val loop: Boolean = true,
    val sustainEmptyRows: Boolean = false,
    val customSamples: List<SampleAsset> = emptyList()
) {
    init {
        require(name.length <= 80)
        require(bpm in 32..255)
        require(patterns.size in 1..MAX_PATTERNS)
        require(order.size in 1..128 && order.all { it in patterns.indices })
        require(volumes.size == TRACK_CHANNELS && volumes.all { it in 0..64 })
        require(muted.size == TRACK_CHANNELS)
        require(customSamples.size <= MAX_INSTRUMENTS - TRACK_CHANNELS)
        require(patterns.all { pattern -> pattern.samples.all { it <= instrumentCount } })
    }

    val instrumentCount: Int get() = TRACK_CHANNELS + customSamples.size

    fun instrumentVolume(index: Int): Int =
        if (index < TRACK_CHANNELS) volumes[index] else customSamples[index - TRACK_CHANNELS].volume

    fun instrumentMuted(index: Int): Boolean =
        if (index < TRACK_CHANNELS) muted[index] else customSamples[index - TRACK_CHANNELS].muted

    fun addSample(sample: SampleAsset): TrackerProject {
        require(instrumentCount < MAX_INSTRUMENTS) { "All 31 instrument slots are in use" }
        return copy(customSamples = customSamples + sample)
    }

    fun editSample(index: Int, transform: (SampleAsset) -> SampleAsset): TrackerProject {
        require(index in TRACK_CHANNELS until instrumentCount)
        return copy(
            customSamples = customSamples.toMutableList().apply {
                set(index - TRACK_CHANNELS, transform(get(index - TRACK_CHANNELS)))
            }
        )
    }

    fun canRemoveSample(index: Int): Boolean =
        index in TRACK_CHANNELS until instrumentCount &&
            patterns.none { pattern -> pattern.samples.any { it == index + 1 } }

    fun removeSample(index: Int): TrackerProject {
        if (!canRemoveSample(index)) return this
        return copy(
            customSamples = customSamples.filterIndexed { i, _ -> i != index - TRACK_CHANNELS },
            patterns = patterns.map { pattern ->
                pattern.copy(samples = pattern.samples.map { if (it > index + 1) it - 1 else it })
            },
        )
    }

    fun withNote(
        pattern: Int,
        row: Int,
        channel: Int,
        note: Int,
        sample: Int = 0
    ): TrackerProject = editPattern(pattern) { it.withNote(row, channel, note, sample) }

    fun editPattern(
        pattern: Int,
        transform: (TrackerPattern) -> TrackerPattern
    ): TrackerProject =
        copy(
            patterns = patterns.toMutableList().apply {
                set(pattern, transform(get(pattern)))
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
        if (channel < TRACK_CHANNELS) {
            copy(volumes = volumes.toMutableList().apply { set(channel, volume) })
        } else {
            editSample(channel) { it.copy(volume = volume) }
        }

    fun toggleMute(channel: Int): TrackerProject =
        if (channel < TRACK_CHANNELS) {
            copy(muted = muted.toMutableList().apply { set(channel, !get(channel)) })
        } else {
            editSample(channel) { it.copy(muted = !it.muted) }
        }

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

fun noteName(note: Int): String = when (note) {
    EMPTY_NOTE -> "—"
    HOLD_NOTE -> "==="
    else -> pitches[note % 12] + (note / 12 + 2)
}

fun trackerNoteName(note: Int): String = when (note) {
    EMPTY_NOTE -> "---"
    HOLD_NOTE -> "==="
    else -> pitches[note % 12].padEnd(2, '-') + (note / 12 + 2)
}
