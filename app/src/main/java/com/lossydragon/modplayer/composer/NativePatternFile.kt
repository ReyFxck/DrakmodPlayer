package com.lossydragon.modplayer.composer

import java.io.ByteArrayOutputStream

/** Raw event bytes; null means a field is absent, not a zero-valued command. */
data class NativePatternCell(
    val note: Int? = null,
    val instrument: Int? = null,
    val volume: Int? = null,
    val command: Int? = null,
    val parameter: Int? = null
) {
    init {
        require(
            listOf(note, instrument, volume, command, parameter).all {
                it == null ||
                    it in 0..255
            }
        )
        require((command == null) == (parameter == null))
    }
}

data class NativePattern(
    val rows: Int,
    val channels: Int,
    val cells: List<NativePatternCell>
) {
    init {
        require(rows in 1..1024 && channels in 1..64 && cells.size == rows * channels)
    }

    fun cell(row: Int, channel: Int): NativePatternCell {
        require(row in 0 until rows && channel in 0 until channels)
        return cells[row * channels + channel]
    }

    fun withCell(row: Int, channel: Int, cell: NativePatternCell): NativePattern {
        this.cell(row, channel)
        return copy(cells = cells.toMutableList().apply { set(row * channels + channel, cell) })
    }
}

/**
 * Non-destructive pattern editor for XM 1.04, S3M and IT.
 * Unedited patterns and all instrument/sample/metadata bytes are retained. S3M/IT replacement
 * blocks are appended and linked by their original table entries. No conversion to MOD.
 */
class NativePatternFile private constructor(
    private val original: ByteArray,
    val format: TrackerFormat,
    val channels: Int,
    private val locations: List<Location>
) {
    private data class Location(
        val offset: Int,
        val header: Int,
        val packed: Int,
        val rows: Int,
        val pointer: Int
    )

    val patternCount: Int get() = locations.size

    fun pattern(index: Int): NativePattern {
        val location = locations[index]
        val empty = NativePatternCell()
        val cells = MutableList(location.rows * channels) { empty }
        if (location.offset == 0 || location.packed == 0) {
            return NativePattern(location.rows, channels, cells)
        }
        var pos = location.offset + location.header
        val end = pos + location.packed
        fun read(): Int {
            require(pos < end) { "Truncated native pattern" }
            return original.u8(pos++)
        }
        if (format == TrackerFormat.XM) {
            for (cell in cells.indices) {
                val first = read()
                val raw = IntArray(5)
                if (first and 128 == 0) {
                    raw[0] = first
                    for (i in 1..4) raw[i] = read()
                } else {
                    require(first and 0x60 == 0) { "Invalid XM packing" }
                    for (i in 0..4) if (first and (1 shl i) != 0) raw[i] = read()
                }
                val hasEffect = raw[3] != 0 || raw[4] != 0
                cells[cell] = NativePatternCell(
                    raw[0].takeIf { it != 0 },
                    raw[1].takeIf { it != 0 },
                    raw[2].takeIf { it != 0 },
                    raw[3].takeIf { hasEffect },
                    raw[4].takeIf { hasEffect },
                )
            }
        } else {
            val masks = IntArray(channels)
            val previous = Array(channels) { NativePatternCell() }
            val defined = IntArray(channels)
            var row = 0
            val seen = BooleanArray(channels)
            while (row < location.rows) {
                val tag = read()
                if (tag == 0) {
                    row++
                    seen.fill(false)
                    continue
                }
                val channel = if (format == TrackerFormat.IT) (tag and 127) - 1 else tag and 31
                require(channel in 0 until channels && !seen[channel]) {
                    "Repeated or invalid native pattern channel"
                }
                seen[channel] = true
                val cell = if (format == TrackerFormat.S3M) {
                    NativePatternCell(
                        note = if (tag and 32 != 0) read() else null,
                        instrument = if (tag and 32 != 0) read() else null,
                        volume = if (tag and 64 != 0) read() else null,
                        command = if (tag and 128 != 0) read() else null,
                        parameter = if (tag and 128 != 0) read() else null,
                    )
                } else {
                    if (tag and 128 != 0) masks[channel] = read()
                    val mask = masks[channel]
                    val last = previous[channel]
                    fun field(bit: Int, old: Int?): Int? = when {
                        mask and bit != 0 -> read()

                        mask and (bit shl 4) != 0 -> {
                            require(defined[channel] and bit != 0) { "Uninitialized IT mask" }
                            old
                        }

                        else -> null
                    }
                    val note = field(1, last.note)
                    val ins = field(2, last.instrument)
                    val vol = field(4, last.volume)
                    val command = field(8, last.command)
                    val param = field(8, last.parameter)
                    defined[channel] = defined[channel] or (mask and 15)
                    previous[channel] = NativePatternCell(
                        note ?: last.note,
                        ins ?: last.instrument,
                        vol ?: last.volume,
                        command ?: last.command,
                        param ?: last.parameter,
                    )
                    NativePatternCell(note, ins, vol, command, param)
                }
                cells[row * channels + channel] = cell
            }
        }
        // Padding after the row terminators belongs to the original block; reject nonzero
        // unknown events rather than silently dropping them on an edit.
        require(
            (pos until end).all {
                original.u8(it) == 0
            }
        ) { "Unsupported native pattern trailer" }
        return NativePattern(location.rows, channels, cells)
    }

    fun export(edits: Map<Int, NativePattern>): ByteArray {
        val changed = edits.filter { (index, edited) ->
            val old = pattern(index)
            require(old.rows == edited.rows && old.channels == edited.channels)
            old != edited
        }
        if (changed.isEmpty()) return original.copyOf()
        val packed = changed.mapValues { (_, pattern) -> encode(pattern) }
        if (format == TrackerFormat.XM) {
            val output = ByteArrayOutputStream()
            var pos = 0
            locations.forEachIndexed { index, location ->
                val replacement = packed[index] ?: return@forEachIndexed
                output.write(original, pos, location.offset - pos)
                val header = original.copyOfRange(
                    location.offset,
                    location.offset + location.header
                )
                header.putWord(7, replacement.size)
                output.write(header)
                output.write(replacement)
                pos = location.offset + location.header + location.packed
            }
            output.write(original, pos, original.size - pos)
            return output.toByteArray()
        }
        val header = original.copyOf()
        val tail = ByteArrayOutputStream()
        for ((index, replacement) in packed.toSortedMap()) {
            val location = locations[index]
            val alignment = if (format == TrackerFormat.S3M) 16 else 4
            val padding = (alignment - (header.size + tail.size()) % alignment) % alignment
            val offset = header.size + tail.size() + padding
            if (format == TrackerFormat.S3M && offset / 16 > 65535) {
                // S3M has a 16-bit paragraph pointer. Only a shorter replacement in an
                // exclusive old pattern block can fit without moving unknown data or samples.
                require(
                    location.offset > 0 && replacement.size <= location.packed &&
                        locations.count { it.offset == location.offset } == 1
                ) {
                    "S3M pattern cannot be expanded beyond its paragraph pointer range"
                }
                header.putWord(location.offset, replacement.size + 2)
                replacement.copyInto(header, location.offset + 2)
                continue
            }
            repeat(padding) { tail.write(0) }
            if (format == TrackerFormat.S3M) {
                header.putWord(location.pointer, offset / 16)
                tail.writeWord(replacement.size + 2)
            } else {
                header.putDword(location.pointer, offset)
                tail.writeWord(replacement.size)
                tail.writeWord(location.rows)
                if (location.offset == 0) {
                    repeat(4) { tail.write(0) }
                } else {
                    tail.write(original, location.offset + 4, 4)
                }
            }
            tail.write(replacement)
        }
        return header + tail.toByteArray()
    }

    private fun encode(pattern: NativePattern): ByteArray {
        val bytes = ByteArrayOutputStream()
        val last = Array(channels) { NativePatternCell() }
        val masks = IntArray(channels)
        for (row in 0 until pattern.rows) {
            for (channel in 0 until channels) {
                val c = pattern.cell(row, channel)
                when (format) {
                    TrackerFormat.XM -> {
                        val fields = listOf(c.note, c.instrument, c.volume, c.command, c.parameter)
                        var mask = 128
                        fields.forEachIndexed { bit, value ->
                            if (value !=
                                null
                            ) {
                                mask = mask or (1 shl bit)
                            }
                        }
                        bytes.write(mask)
                        fields.filterNotNull().forEach(bytes::write)
                    }

                    TrackerFormat.S3M -> {
                        var mask = 0
                        if (c.note != null || c.instrument != null) mask = mask or 32
                        if (c.volume != null) mask = mask or 64
                        if (c.command != null) mask = mask or 128
                        if (mask != 0) {
                            bytes.write(channel or mask)
                            if (mask and 32 != 0) {
                                bytes.write(c.note ?: 255)
                                bytes.write(c.instrument ?: 0)
                            }
                            c.volume?.let(bytes::write)
                            c.command?.let(bytes::write)
                            c.parameter?.let(bytes::write)
                        }
                    }

                    TrackerFormat.IT -> {
                        var mask = 0
                        val values = ArrayList<Int>(5)
                        val old = last[channel]
                        fun add(bit: Int, value: Int?, previous: Int?) {
                            if (value == null) return
                            if (value == previous) {
                                mask = mask or (bit shl 4)
                            } else {
                                mask = mask or bit
                                values.add(value)
                            }
                        }
                        add(1, c.note, old.note)
                        add(2, c.instrument, old.instrument)
                        add(4, c.volume, old.volume)
                        if (c.command != null) {
                            if (c.command == old.command &&
                                c.parameter == old.parameter
                            ) {
                                mask = mask or 128
                            } else {
                                mask = mask or 8
                                values.add(c.command)
                                values.add(requireNotNull(c.parameter))
                            }
                        }
                        if (mask != 0) {
                            if (mask != masks[channel]) {
                                bytes.write((channel + 1) or 128)
                                bytes.write(mask)
                                masks[channel] = mask
                            } else {
                                bytes.write(channel + 1)
                            }
                            values.forEach(bytes::write)
                            last[channel] = NativePatternCell(
                                c.note ?: old.note,
                                c.instrument ?: old.instrument,
                                c.volume ?: old.volume,
                                c.command ?: old.command,
                                c.parameter ?: old.parameter,
                            )
                        }
                    }

                    TrackerFormat.MOD -> error("Use the MOD editor")
                }
            }
            if (format != TrackerFormat.XM) bytes.write(0)
        }
        require(bytes.size() <= if (format == TrackerFormat.S3M) 65533 else 65535) {
            "Native pattern exceeds its packed length field"
        }
        return bytes.toByteArray()
    }

    companion object {
        const val MAX_FILE = 64 * 1024 * 1024

        fun open(bytes: ByteArray): NativePatternFile {
            require(bytes.size in 96..MAX_FILE)
            val format = when {
                bytes.signature(0, "Extended Module: ") -> TrackerFormat.XM
                bytes.signature(0, "IMPM") -> TrackerFormat.IT
                bytes.signature(44, "SCRM") -> TrackerFormat.S3M
                else -> error("Native pattern editor supports XM, S3M and IT")
            }
            val channels: Int
            val locations: List<Location>
            if (format == TrackerFormat.XM) {
                require(bytes.word(58) == 0x104)
                channels = bytes.word(68).also { require(it in 1..64) }
                val count = bytes.word(70).also { require(it in 1..256) }
                var pos = bytes.checkedEnd(60, bytes.dword(60).also { require(it >= 276) })
                locations = List(count) {
                    val header = bytes.dword(pos).also { require(it >= 9) }
                    require(bytes.u8(pos + 4) == 0)
                    val rows = bytes.word(pos + 5).also { require(it in 1..1024) }
                    val packed = bytes.word(pos + 7)
                    val start = pos
                    pos = bytes.checkedEnd(bytes.checkedEnd(pos, header), packed)
                    Location(start, header, packed, rows, -1)
                }
            } else {
                val it = format == TrackerFormat.IT
                channels = if (it) 64 else 32
                val orders = bytes.word(32)
                val samples = bytes.word(if (it) 36 else 34)
                val instruments = if (it) bytes.word(34) else 0
                val count = bytes.word(if (it) 38 else 36).also { require(it in 1..256) }
                val stride = if (it) 4 else 2
                val table = (if (it) 192 else 96) + orders + (instruments + samples) * stride
                val tableEnd = bytes.checkedEnd(table, count * stride)
                locations = List(count) { i ->
                    val pointer = table + i * stride
                    val offset = if (it) bytes.dword(pointer) else bytes.word(pointer) * 16
                    if (offset == 0) {
                        Location(0, 0, 0, 64, pointer)
                    } else {
                        require(offset >= tableEnd)
                        val header = if (it) 8 else 2
                        val packed = bytes.word(offset) - if (it) 0 else 2
                        val rows = if (it) bytes.word(offset + 2) else 64
                        require(rows in 1..1024 && packed >= 0)
                        bytes.checkedEnd(bytes.checkedEnd(offset, header), packed)
                        Location(offset, header, packed, rows, pointer)
                    }
                }
            }
            return NativePatternFile(bytes.copyOf(), format, channels, locations)
        }
    }
}

private fun ByteArray.u8(offset: Int): Int {
    require(offset in indices) { "Truncated module" }
    return this[offset].toInt() and 255
}

private fun ByteArray.word(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)
private fun ByteArray.dword(offset: Int): Int =
    (word(offset) or (word(offset + 2) shl 16)).also { require(it >= 0) }

private fun ByteArray.checkedEnd(offset: Int, length: Int): Int {
    require(offset >= 0 && length >= 0 && offset.toLong() + length <= size)
    return offset + length
}

private fun ByteArray.signature(offset: Int, text: String): Boolean =
    offset + text.length <= size && text.indices.all { u8(offset + it) == text[it].code }

private fun ByteArray.putWord(offset: Int, value: Int) {
    require(value in 0..65535)
    this[offset] = value.toByte()
    this[offset + 1] = (value shr 8).toByte()
}

private fun ByteArray.putDword(offset: Int, value: Int) {
    putWord(offset, value and 65535)
    putWord(offset + 2, value ushr 16)
}

private fun ByteArrayOutputStream.writeWord(value: Int) {
    require(value in 0..65535)
    write(value and 255)
    write(value shr 8)
}
