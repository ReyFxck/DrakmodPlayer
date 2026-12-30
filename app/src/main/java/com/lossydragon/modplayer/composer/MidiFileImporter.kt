package com.lossydragon.modplayer.composer

import kotlin.math.roundToInt

/** Bounded SMF 0/1 import. Quantizes user-selected MIDI to 1/16 notes and factory samples. */
internal object MidiFileImporter {
    private data class Event(val tick: Long, val channel: Int, val key: Int, val velocity: Int)
    private data class Interval(val event: Event, val end: Long)

    private class Reader(val data: ByteArray, var position: Int = 0, val limit: Int = data.size) {
        fun u8(): Int {
            require(position < limit) { "Truncated MIDI file" }
            return data[position++].toInt() and 255
        }
        fun u16() = (u8() shl 8) or u8()
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
        fun tag(): String = buildString { repeat(4) { append(u8().toChar()) } }
        fun skip(length: Long) {
            require(length in 0..(limit - position).toLong()) { "Invalid MIDI chunk size" }
            position += length.toInt()
        }
        fun vlq(): Int {
            var value = 0
            repeat(4) {
                val byte = u8()
                value = (value shl 7) or (byte and 127)
                if (byte and 128 == 0) return value
            }
            error("Invalid MIDI variable-length value")
        }
    }

    fun decode(bytes: ByteArray): TrackerProject {
        val reader = Reader(bytes)
        require(reader.tag() == "MThd") { "Not a standard MIDI file" }
        val header = reader.u32()
        require(header >= 6)
        require(reader.u16() in 0..1) { "Only MIDI formats 0 and 1 are supported" }
        val trackCount = reader.u16()
        require(trackCount in 1..128)
        val division = reader.u16()
        require(division in 1..32767) { "SMPTE time division is not supported" }
        reader.skip(header - 6)
        val events = mutableListOf<Event>()
        val tempos = mutableListOf<Pair<Long, Int>>()
        var lastTick = 0L
        val maxRows = MAX_PATTERNS * TRACK_ROWS
        fun row(tick: Long): Int {
            val result = (tick * 4.0 / division).roundToInt()
            require(result in 0 until maxRows) { "MIDI exceeds the 128-pattern limit" }
            return result
        }
        repeat(trackCount) {
            require(reader.tag() == "MTrk") { "Missing MIDI track" }
            val length = reader.u32()
            val start = reader.position
            reader.skip(length)
            val track = Reader(bytes, start, reader.position)
            var tick = 0L
            var running = 0
            while (track.position < track.limit) {
                tick += track.vlq()
                row(tick)
                lastTick = maxOf(lastTick, tick)
                val first = track.u8()
                val status = if (first >= 128) first else running.also { require(it in 0x80..0xef) }
                when {
                    status == 0xff -> {
                        running = 0
                        val type = track.u8()
                        val size = track.vlq()
                        if (type == 0x51 && size == 3) {
                            val micros = (track.u8() shl 16) or (track.u8() shl 8) or track.u8()
                            require(micros > 0)
                            val bpm = (60000000.0 / micros).roundToInt()
                            require(bpm in 32..255) { "MIDI tempo outside 32–255 BPM" }
                            tempos.add(tick to bpm)
                            require(tempos.size <= 8192)
                        } else {
                            track.skip(size.toLong())
                        }
                        if (type == 0x2f) break
                    }

                    status == 0xf0 || status == 0xf7 -> {
                        running = 0
                        track.skip(track.vlq().toLong())
                    }

                    status in 0x80..0xef -> {
                        running = status
                        val kind = status and 0xf0
                        val key = if (first < 128) first else track.u8()
                        require(key in 0..127)
                        if (kind != 0xc0 && kind != 0xd0) {
                            val velocity = track.u8()
                            require(velocity in 0..127)
                            if (kind == 0x80 || kind == 0x90) {
                                val noteVelocity = if (kind == 0x80) 0 else velocity
                                events.add(Event(tick, status and 15, key, noteVelocity))
                                require(events.size <= 100000) { "Too many MIDI note events" }
                            }
                        }
                    }

                    else -> error("Unsupported MIDI system event")
                }
            }
        }
        val open = mutableMapOf<Int, ArrayDeque<Event>>()
        val intervals = mutableListOf<Interval>()
        events.sortedBy { it.tick }.forEach { event ->
            val key = event.channel * 128 + event.key
            if (event.velocity > 0) {
                open.getOrPut(key) { ArrayDeque() }.addLast(event)
            } else {
                open[key]?.removeFirstOrNull()?.let { intervals.add(Interval(it, event.tick)) }
            }
        }
        open.values.forEach { notes ->
            notes.forEach { intervals.add(Interval(it, lastTick)) }
        }
        require(intervals.isNotEmpty()) { "No MIDI notes found" }
        val laneEnds = IntArray(MAX_TRACK_CHANNELS)
        data class Placement(val start: Int, val end: Int, val lane: Int, val event: Event)
        val placed = intervals.sortedBy { it.event.tick }.map { interval ->
            val start = row(interval.event.tick)
            val end = maxOf(start + 1, row(interval.end))
            require(end < maxRows) { "MIDI exceeds pattern capacity" }
            val lane = laneEnds.indexOfFirst { it <= start }
            require(lane >= 0) { "More than 64 simultaneous quantized voices" }
            laneEnds[lane] = end
            Placement(start, end, lane, interval.event)
        }
        val channels = (placed.maxOf { it.lane } + 1).coerceAtLeast(TRACK_CHANNELS)
        val lastRow = maxOf(placed.maxOf { it.end }, tempos.maxOfOrNull { row(it.first) } ?: 0)
        val patterns = lastRow / TRACK_ROWS + 1
        val cells = patterns * TRACK_ROWS * channels
        val notes = MutableList(cells) { EMPTY_NOTE }
        val samples = MutableList(cells) { 0 }
        val volumes = MutableList(cells) { -1 }
        val effects = MutableList(cells) { NO_EFFECT }
        placed.forEach { placement ->
            val index = placement.start * channels + placement.lane
            val event = placement.event
            // IT supports MIDI pitches 0..119 with this editor's existing mapping.
            val pitch = event.key - 48
            require(pitch in TrackerFormat.IT.pitchRange) { "MIDI pitch outside editable IT range" }
            notes[index] = encodePitch(pitch)
            samples[index] = if (event.channel == 9) {
                if (event.key in 35..36) 1 else 2
            } else {
                4
            }
            volumes[index] = (event.velocity * 64 / 127).coerceAtLeast(1)
            notes[placement.end * channels + placement.lane] = KEY_OFF_NOTE
        }
        val tempoMap = tempos.sortedBy { it.first }.associate { row(it.first) to it.second }
        tempoMap.forEach { (r, bpm) ->
            if (r > 0) effects[r * channels] = nativeEffect(TrackerFormat.IT, 20, bpm)
        }
        val step = TRACK_ROWS * channels
        return TrackerProject(
            name = "Imported MIDI",
            bpm = tempoMap[0] ?: 120,
            patterns = List(patterns) { index ->
                val range = index * step until (index + 1) * step
                TrackerPattern(
                    notes = notes.slice(range),
                    samples = samples.slice(range),
                    effects = effects.slice(range),
                    channelCount = channels,
                    useChannelDefaults = false,
                    noteVolumes = volumes.slice(range)
                )
            },
            order = List(patterns) { it },
            format = TrackerFormat.IT,
            loop = false,
            sustainEmptyRows = true
        )
    }
}
