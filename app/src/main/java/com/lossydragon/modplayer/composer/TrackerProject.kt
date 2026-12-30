package com.lossydragon.modplayer.composer

import kotlinx.serialization.Serializable

const val TRACK_CHANNELS = 4
const val TRACK_ROWS = 64
const val CUT_NOTE = -4
const val KEY_OFF_NOTE = -3
const val HOLD_NOTE = -2
const val EMPTY_NOTE = -1
const val NO_EFFECT = -1
private const val NATIVE_EFFECT_BASE = 0x10000

fun nativeEffect(format: TrackerFormat, command: Int, parameter: Int): Int {
    require(format != TrackerFormat.MOD && parameter in 0..255)
    require(command in if (format == TrackerFormat.XM) 0..35 else 1..26)
    return NATIVE_EFFECT_BASE * format.ordinal + command * 256 + parameter
}

fun isNativeEffect(value: Int): Boolean = value >= NATIVE_EFFECT_BASE

fun effectName(value: Int): String {
    if (value == NO_EFFECT) return "..."
    val parameter = (value and 255).toString(16).uppercase().padStart(2, '0')
    if (!isNativeEffect(value)) return value.toString(16).uppercase().padStart(3, '0')
    val command = (value shr 8) and 255
    val letter = if (value / NATIVE_EFFECT_BASE == TrackerFormat.XM.ordinal) {
        command.toString(36).uppercase()
    } else {
        ('A'.code + command - 1).toChar().toString()
    }
    return letter + parameter
}

private fun validEffect(value: Int): Boolean = value in NO_EFFECT..0xfff ||
    TrackerFormat.entries.any { it != TrackerFormat.MOD && it.supportsEffect(value) }
const val MOD_NOTE_COUNT = 36
const val NOTE_COUNT = 132
const val MAX_PATTERN_ROWS = 256

// Keep legacy project pitches 0..83 unchanged; reserve 84..131 for lower octaves.
fun encodePitch(semitone: Int): Int {
    require(semitone in -48..83)
    return if (semitone < 0) NOTE_COUNT + semitone else semitone
}

fun pitchSemitone(note: Int): Int = if (note >= 84) note - NOTE_COUNT else note
const val MAX_PATTERNS = 128
const val MAX_TRACK_CHANNELS = 64

/** Inclusive rectangular selection in a 64-row, four-channel MOD pattern. */
data class TrackerRange(
    val firstRow: Int,
    val lastRow: Int,
    val firstChannel: Int,
    val lastChannel: Int
) {
    init {
        require(firstRow in 0 until MAX_PATTERN_ROWS && lastRow in firstRow until MAX_PATTERN_ROWS)
        require(
            firstChannel in 0 until MAX_TRACK_CHANNELS &&
                lastChannel in firstChannel until MAX_TRACK_CHANNELS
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
    val effects: List<Int>,
    val volumes: List<Int> = List(notes.size) { -1 }
) {
    fun fits(
        row: Int,
        channel: Int,
        instrumentCount: Int,
        channelCount: Int = TRACK_CHANNELS,
        rowCount: Int = TRACK_ROWS
    ): Boolean =
        row >= 0 && channel >= 0 && row + rows <= rowCount &&
            channel + channels <= channelCount && samples.all { it <= instrumentCount }
}

@Serializable
data class TrackerPattern(
    val notes: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { EMPTY_NOTE },
    val samples: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { 0 },
    val effects: List<Int> = List(TRACK_ROWS * TRACK_CHANNELS) { NO_EFFECT },
    val channelCount: Int = TRACK_CHANNELS,
    val useChannelDefaults: Boolean = true,
    val noteVolumes: List<Int> = List(notes.size) { -1 }
) {
    init {
        require(channelCount in TRACK_CHANNELS..MAX_TRACK_CHANNELS)
        require(notes.size % channelCount == 0 && rowCount in 1..MAX_PATTERN_ROWS)
        require(notes.all { it in CUT_NOTE until NOTE_COUNT })
        require(samples.size == notes.size && samples.all { it in 0..MAX_INSTRUMENTS })
        require(effects.size == notes.size && effects.all(::validEffect))
        require(noteVolumes.size == notes.size && noteVolumes.all { it in -1..64 })
    }

    val rowCount: Int get() = notes.size / channelCount

    fun note(row: Int, channel: Int): Int = notes[row * channelCount + channel]

    fun sample(row: Int, channel: Int): Int =
        samples[row * channelCount + channel].takeIf { it > 0 }
            ?: if (useChannelDefaults && note(row, channel) >= 0) {
                channel % TRACK_CHANNELS + 1
            } else {
                0
            }

    fun effect(row: Int, channel: Int): Int = effects[row * channelCount + channel]

    fun volume(row: Int, channel: Int): Int = noteVolumes[row * channelCount + channel]

    fun withVolume(row: Int, channel: Int, volume: Int): TrackerPattern {
        require(row in 0 until rowCount && channel in 0 until channelCount)
        require(volume in -1..64)
        val index = row * channelCount + channel
        return copy(noteVolumes = noteVolumes.toMutableList().apply { set(index, volume) })
    }

    fun withNote(row: Int, channel: Int, note: Int, sample: Int = 0): TrackerPattern {
        require(row in 0 until rowCount && channel in 0 until channelCount)
        require(note in CUT_NOTE until NOTE_COUNT && sample in 0..MAX_INSTRUMENTS)
        val index = row * channelCount + channel
        return copy(
            notes = notes.toMutableList().apply { set(index, note) },
            samples = samples.toMutableList().apply { set(index, if (note >= 0) sample else 0) },
        )
    }

    fun withEffect(row: Int, channel: Int, effect: Int): TrackerPattern {
        require(row in 0 until rowCount && channel in 0 until channelCount)
        val index = row * channelCount + channel
        require(validEffect(effect))
        return copy(effects = effects.toMutableList().apply { set(index, effect) })
    }

    fun clearCell(row: Int, channel: Int): TrackerPattern =
        withNote(row, channel, EMPTY_NOTE).withEffect(row, channel, NO_EFFECT)
            .withVolume(row, channel, -1)

    fun copyBlock(range: TrackerRange): TrackerBlock {
        require(range.lastChannel < channelCount && range.lastRow < rowCount)
        val indices = (range.firstRow..range.lastRow).flatMap { row ->
            (range.firstChannel..range.lastChannel).map { channel ->
                row * channelCount + channel
            }
        }
        return TrackerBlock(
            rows = range.lastRow - range.firstRow + 1,
            channels = range.lastChannel - range.firstChannel + 1,
            notes = indices.map { notes[it] },
            // Resolve implicit source-channel instruments before moving to another channel.
            samples = indices.map {
                sample(it / channelCount, it % channelCount)
            },
            effects = indices.map { effects[it] },
            volumes = indices.map { noteVolumes[it] },
        )
    }

    fun pasteBlock(
        row: Int,
        channel: Int,
        block: TrackerBlock,
        instrumentCount: Int
    ): TrackerPattern {
        require(block.fits(row, channel, instrumentCount, channelCount, rowCount))
        val newNotes = notes.toMutableList()
        val newSamples = samples.toMutableList()
        val newEffects = effects.toMutableList()
        val newVolumes = noteVolumes.toMutableList()
        repeat(block.rows) { r ->
            repeat(block.channels) { c ->
                val source = r * block.channels + c
                val target = (row + r) * channelCount + channel + c
                newNotes[target] = block.notes[source]
                newSamples[target] = block.samples[source]
                newEffects[target] = block.effects[source]
                newVolumes[target] = block.volumes[source]
            }
        }
        return copy(
            notes = newNotes,
            samples = newSamples,
            effects = newEffects,
            noteVolumes = newVolumes,
        )
    }

    fun clearBlock(range: TrackerRange): TrackerPattern = copy(
        notes = notes.mapIndexed { index, note ->
            if (range.contains(index / channelCount, index % channelCount)) EMPTY_NOTE else note
        },
        samples = samples.mapIndexed { index, sample ->
            if (range.contains(index / channelCount, index % channelCount)) 0 else sample
        },
        noteVolumes = noteVolumes.mapIndexed { index, volume ->
            if (range.contains(index / channelCount, index % channelCount)) -1 else volume
        },
        effects = effects.mapIndexed { index, effect ->
            if (range.contains(index / channelCount, index % channelCount)) {
                NO_EFFECT
            } else {
                effect
            }
        },
    )

    fun canTranspose(
        range: TrackerRange,
        semitones: Int,
        allowed: IntRange = 0 until MOD_NOTE_COUNT
    ): Boolean =
        notes.withIndex().all { (index, note) ->
            note < 0 || !range.contains(index / channelCount, index % channelCount) ||
                pitchSemitone(note) + semitones in allowed
        }

    fun canResizeChannels(count: Int): Boolean {
        if (count !in TRACK_CHANNELS..MAX_TRACK_CHANNELS) return false
        if (count >= channelCount) return true
        return (0 until rowCount).all { row ->
            (count until channelCount).all { channel ->
                note(row, channel) == EMPTY_NOTE && sample(row, channel) == 0 &&
                    effect(row, channel) == NO_EFFECT && volume(row, channel) == -1
            }
        }
    }

    fun resizeChannels(count: Int): TrackerPattern {
        require(canResizeChannels(count)) { "Removing channels would lose notes or effects" }
        val size = rowCount * count
        return copy(
            notes = List(size) { i ->
                if (i % count < channelCount) note(i / count, i % count) else EMPTY_NOTE
            },
            samples = List(size) { i ->
                if (i % count < channelCount) samples[i / count * channelCount + i % count] else 0
            },
            effects = List(size) { i ->
                if (i % count < channelCount) effect(i / count, i % count) else NO_EFFECT
            },
            noteVolumes = List(size) { i ->
                if (i % count < channelCount) volume(i / count, i % count) else -1
            },
            channelCount = count,
        )
    }

    fun canResizeRows(count: Int): Boolean {
        if (count !in 1..MAX_PATTERN_ROWS) return false
        if (count >= rowCount) return true
        return (count * channelCount until notes.size).all { i ->
            notes[i] == EMPTY_NOTE && samples[i] == 0 &&
                effects[i] == NO_EFFECT && noteVolumes[i] == -1
        }
    }

    fun resizeRows(count: Int): TrackerPattern {
        require(canResizeRows(count)) { "Removing rows would lose pattern data" }
        val size = count * channelCount
        return copy(
            notes = List(size) { notes.getOrElse(it) { EMPTY_NOTE } },
            samples = List(size) { samples.getOrElse(it) { 0 } },
            effects = List(size) { effects.getOrElse(it) { NO_EFFECT } },
            noteVolumes = List(size) { noteVolumes.getOrElse(it) { -1 } },
        )
    }

    fun transpose(
        range: TrackerRange,
        semitones: Int,
        allowed: IntRange = 0 until MOD_NOTE_COUNT
    ): TrackerPattern {
        require(canTranspose(range, semitones, allowed))
        return copy(
            notes = notes.mapIndexed { index, note ->
                if (note >= 0 && range.contains(index / channelCount, index % channelCount)) {
                    encodePitch(pitchSemitone(note) + semitones)
                } else {
                    note
                }
            },
        )
    }
}

@Serializable
enum class TrackerFormat(val extension: String, val description: String) {
    MOD("mod", "ProTracker MOD"),
    XM("xm", "FastTracker XM"),
    S3M("s3m", "Scream Tracker S3M"),
    IT("it", "Impulse Tracker IT");

    val pitchRange: IntRange
        get() = when (this) {
            MOD -> 0..35
            XM -> -36..59
            S3M -> -36..83
            IT -> -48..71
        }

    val displayOctaveOffset: Int get() = when (this) {
        MOD -> 2
        XM, S3M -> 3
        IT -> 4
    }

    val maxEditableChannels: Int get() = when (this) {
        IT, MOD -> 64
        XM -> 32
        S3M -> 16
    }

    val variableRows: Boolean get() = this == XM || this == IT

    fun supportsNote(note: Int): Boolean = when (note) {
        KEY_OFF_NOTE -> this == XM || this == IT
        CUT_NOTE -> this == S3M || this == IT
        EMPTY_NOTE, HOLD_NOTE -> true
        else -> note in 0 until NOTE_COUNT && pitchSemitone(note) in pitchRange
    }

    fun supportsEffect(effect: Int): Boolean {
        if (effect in NO_EFFECT..0xfff) return true
        if (this == MOD || effect / NATIVE_EFFECT_BASE != ordinal) return false
        val command = (effect shr 8) and 255
        return command in if (this == XM) 0..35 else 1..26
    }

    fun encode(project: TrackerProject): ByteArray = when (this) {
        MOD -> {
            require(project.customSamples.none { it.bitsPerSample == 16 }) {
                "MOD cannot preserve 16-bit PCM"
            }
            ModExporter.encode(project)
        }

        XM -> XmExporter.encode(project)

        S3M -> ScreamExporter.s3m(project)

        IT -> ScreamExporter.it(project)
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
    val customSamples: List<SampleAsset> = emptyList(),
    val factoryInstruments: Boolean = true,
    val importedModule: Boolean = false,
    val restartPosition: Int = 0x7f,
    val format: TrackerFormat = TrackerFormat.MOD,
    val initialSpeed: Int = 6,
    val xmLinearFrequency: Boolean = false
) {
    init {
        require(name.length <= 80)
        require(bpm in 32..255)
        require(initialSpeed in 1..31)
        require(patterns.size in 1..MAX_PATTERNS)
        require(order.size in 1..128 && order.all { it in patterns.indices })
        require(volumes.size == TRACK_CHANNELS && volumes.all { it in 0..64 })
        require(muted.size == TRACK_CHANNELS)
        require(instrumentCount in 1..MAX_INSTRUMENTS)
        require(patterns.all { it.channelCount == channelCount })
        require(restartPosition in 0..255)
        require(patterns.all { pattern -> pattern.samples.all { it <= instrumentCount } })
    }

    val factoryCount: Int get() = if (factoryInstruments) TRACK_CHANNELS else 0
    val instrumentCount: Int get() = factoryCount + customSamples.size
    val channelCount: Int get() = patterns.first().channelCount

    fun resizeChannels(count: Int): TrackerProject =
        copy(patterns = patterns.map { it.resizeChannels(count) })

    fun canResizeChannels(count: Int): Boolean = patterns.all { it.canResizeChannels(count) }

    fun instrumentVolume(index: Int): Int =
        if (index < factoryCount) volumes[index] else customSamples[index - factoryCount].volume

    fun instrumentMuted(index: Int): Boolean =
        if (index < factoryCount) muted[index] else customSamples[index - factoryCount].muted

    fun addSample(sample: SampleAsset): TrackerProject {
        require(instrumentCount < MAX_INSTRUMENTS) { "All 31 instrument slots are in use" }
        return copy(customSamples = customSamples + sample)
    }

    fun editSample(index: Int, transform: (SampleAsset) -> SampleAsset): TrackerProject {
        require(index in factoryCount until instrumentCount)
        return copy(
            customSamples = customSamples.toMutableList().apply {
                set(index - factoryCount, transform(get(index - factoryCount)))
            }
        )
    }

    fun canRemoveSample(index: Int): Boolean =
        index in factoryCount until instrumentCount && instrumentCount > 1 &&
            patterns.none { pattern -> pattern.samples.any { it == index + 1 } }

    fun removeSample(index: Int): TrackerProject {
        if (!canRemoveSample(index)) return this
        return copy(
            customSamples = customSamples.filterIndexed { i, _ -> i != index - factoryCount },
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
    ): TrackerProject {
        require(format.supportsNote(note)) { "Note outside the selected format's range" }
        return editPattern(pattern) { it.withNote(row, channel, note, sample) }
    }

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
        val blank = TrackerPattern().resizeChannels(channelCount)
            .copy(useChannelDefaults = factoryInstruments)
        return copy(patterns = patterns + blank, order = order + patterns.size)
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
        if (channel < factoryCount) {
            copy(volumes = volumes.toMutableList().apply { set(channel, volume) })
        } else {
            editSample(channel) { it.copy(volume = volume) }
        }

    fun toggleMute(channel: Int): TrackerProject =
        if (channel < factoryCount) {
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

fun noteName(note: Int, format: TrackerFormat = TrackerFormat.MOD): String = when (note) {
    EMPTY_NOTE -> "—"
    HOLD_NOTE -> "==="
    KEY_OFF_NOTE -> "OFF"
    CUT_NOTE -> "CUT"
    else -> pitches[note % 12] + displayOctave(note, format)
}

fun trackerNoteName(note: Int, format: TrackerFormat = TrackerFormat.MOD): String = when (note) {
    EMPTY_NOTE -> "---"
    HOLD_NOTE -> "==="
    KEY_OFF_NOTE -> "OFF"
    CUT_NOTE -> "CUT"
    else -> pitches[note % 12].padEnd(2, '-') + displayOctave(note, format)
}

private fun displayOctave(note: Int, format: TrackerFormat): Int =
    Math.floorDiv(pitchSemitone(note), 12) + format.displayOctaveOffset
