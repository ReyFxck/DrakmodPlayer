package com.lossydragon.modplayer.composer

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Imports files in the editable PCM subset. Rejects incompatible commands, sample types,
 * tuning, envelopes and channel layouts rather than silently dropping them.
 */
object ModuleImporter {
    fun decode(bytes: ByteArray): TrackerProject {
        val input = Reader(bytes)
        return when {
            input.matches(0, "Extended Module: ") -> xm(input)
            input.matches(44, "SCRM") -> scream(input, false)
            input.matches(0, "IMPM") -> scream(input, true)
            else -> ModImporter.decode(bytes)
        }
    }

    private fun xm(b: Reader): TrackerProject {
        require(b.u8(37) == 26 && b.word(58) == 0x104) { "Unsupported XM version" }
        val size = b.dword(60)
        require(size >= 276)
        val order = List(b.word(64).also { require(it in 1..128) }) { b.u8(80 + it) }
        val channels = b.word(68)
        val patterns = b.word(70)
        val instruments = b.word(72)
        val bpm = b.word(78)
        require(channels <= TrackerFormat.XM.maxEditableChannels) {
            "Use the native pattern editor for XM files with more than 32 channels"
        }
        validate(channels, patterns, instruments, order, bpm)
        val frequencyTable = b.word(74)
        val speed = b.word(76)
        require(frequencyTable in 0..1 && speed in 1..31)
        var pos = b.advance(60, size)
        val rows = List(patterns) {
            val header = b.dword(pos)
            require(header >= 9 && b.u8(pos + 4) == 0)
            val rowCount = b.word(pos + 5).also { require(it in 1..MAX_PATTERN_ROWS) }
            val packed = b.word(pos + 7)
            pos = b.advance(pos, header)
            val end = b.advance(pos, packed)
            val grid = Grid(channels, rowCount)
            if (packed > 0) {
                repeat(rowCount * channels) { cell ->
                    require(pos < end)
                    val first = b.u8(pos++)
                    val values = IntArray(5)
                    if (first and 128 == 0) {
                        values[0] = first
                        for (i in 1..4) values[i] = b.u8(pos++)
                    } else {
                        require(first and 0x60 == 0)
                        repeat(5) { i ->
                            if (first and (1 shl i) != 0) values[i] = b.u8(pos++)
                        }
                    }
                    require(pos <= end)
                    val note = values[0]
                    require(note == 0 || note in 1..97) { "XM note outside editable range" }
                    val volume = values[2]
                    require(volume == 0 || volume in 0x10..0x50) {
                        "Unsupported XM volume-column command"
                    }
                    val effect = values[3]
                    val parameter = values[4]
                    require(effect in 0..35) { "Unsupported XM effect" }
                    val fx = when {
                        effect == 0 && parameter == 0 -> NO_EFFECT

                        effect <= 15 && !(effect == 14 && parameter shr 4 == 5) ->
                            effect * 256 + parameter

                        else -> nativeEffect(TrackerFormat.XM, effect, parameter)
                    }
                    grid.set(
                        cell,
                        when (note) {
                            0 -> EMPTY_NOTE
                            97 -> KEY_OFF_NOTE
                            else -> encodePitch(note - 37)
                        },
                        values[1],
                        fx,
                        if (volume == 0) -1 else volume - 0x10,
                    )
                }
            }
            require(pos == end)
            grid.pattern()
        }
        val samples = List(instruments) {
            val header = b.dword(pos)
            require(header >= 29)
            val next = b.advance(pos, header)
            val name = b.text(pos + 4, 22)
            val count = b.word(pos + 27)
            require(count in 0..16) { "XM editor supports up to 16 samples per instrument" }
            if (count == 0) {
                pos = next
                sample(name, ByteArray(0), 0, 0, false, 0, 0)
            } else {
                require(header >= 243 && b.dword(pos + 29) >= 40)
                val keymap = List(96) { i -> b.u8(pos + 33 + i) }
                require(keymap.all { it in 0 until count })
                fun envelope(pan: Boolean): XmEnvelope {
                    val count = b.u8(pos + if (pan) 226 else 225)
                    require(count in 0..12)
                    val start = pos + if (pan) 177 else 129
                    val flags = b.u8(pos + if (pan) 234 else 233)
                    require(flags in 0..7)
                    val indices = pos + if (pan) 230 else 227
                    return XmEnvelope(
                        points = List(count) { i ->
                            XmEnvelopePoint(b.word(start + i * 4), b.word(start + i * 4 + 2))
                        },
                        enabled = flags and 1 != 0,
                        sustain = if (flags and 2 != 0) b.u8(indices) else -1,
                        loopStart = if (flags and 4 != 0) b.u8(indices + 1) else -1,
                        loopEnd = if (flags and 4 != 0) b.u8(indices + 2) else -1,
                    )
                }
                val sampleHeaderSize = b.dword(pos + 29)
                var data = b.advance(next, Math.multiplyExact(sampleHeaderSize, count))
                val decoded = List(count) { index ->
                    val sh = next + index * sampleHeaderSize
                    val length = b.dword(sh)
                    val end = b.advance(data, length)
                    val type = b.u8(sh + 14)
                    val tune = b.u8(sh + 13).toByte().toInt()
                    require(
                        type in listOf(0, 1, 16, 17) && tune % 16 == 0 && b.u8(sh + 17) == 0
                    ) { "Unsupported XM sample type or tuning" }
                    val bits = if (type and 16 != 0) 16 else 8
                    val stride = bits / 8
                    require(length % stride == 0 && length <= MAX_SAMPLE_BYTES * stride)
                    val pcm = ByteArray(length)
                    var last = 0
                    repeat(length / stride) { i ->
                        val offset = i * stride
                        val delta = if (stride == 1) b.u8(data + offset) else b.word(data + offset)
                        last = (last + delta) and (if (stride == 1) 255 else 65535)
                        pcm[offset] = last.toByte()
                        if (stride == 2) pcm[offset + 1] = (last shr 8).toByte()
                    }
                    data = end
                    val loopStart = b.dword(sh + 4)
                    val loopLength = b.dword(sh + 8)
                    require(loopStart % stride == 0 && loopLength % stride == 0)
                    sample(
                        if (index == 0) name else b.text(sh + 18, 22),
                        pcm,
                        b.u8(sh + 12),
                        tune / 16,
                        type and 1 != 0,
                        loopStart / stride,
                        loopLength / stride,
                        bits,
                    ).copy(
                        xmSettings = XmInstrumentSettings(
                            panning = b.u8(sh + 15),
                            relativeNote = b.u8(sh + 16).toByte().toInt(),
                        ),
                    )
                }
                val primary = decoded.first()
                val settings = primary.xmSettings.copy(
                    volume = envelope(false),
                    pan = envelope(true),
                    fadeout = b.word(pos + 239),
                    vibratoType = b.u8(pos + 235),
                    vibratoSweep = b.u8(pos + 236),
                    vibratoDepth = b.u8(pos + 237),
                    vibratoRate = b.u8(pos + 238),
                    keymap = keymap,
                    layers = decoded.drop(1).map(XmSampleLayer::fromSample),
                )
                pos = data
                primary.copy(xmSettings = settings)
            }
        }
        require(pos == b.size) { "Unsupported trailing XM data" }
        return project(
            b.text(17, 20),
            bpm,
            rows,
            order,
            samples,
            TrackerFormat.XM,
            b.word(66),
        ).copy(initialSpeed = speed, xmLinearFrequency = frequencyTable == 1)
    }

    private fun scream(b: Reader, it: Boolean): TrackerProject {
        val orderCount = b.word(32)
        val sampleCount = b.word(if (it) 36 else 34)
        val patternCount = b.word(if (it) 38 else 36)
        val bpm = b.u8(if (it) 51 else 50)
        require(orderCount in 1..129)
        val start = if (it) 192 else 96
        val rawOrder = List(orderCount) { b.u8(start + it) }
        val order = rawOrder.takeWhile { it != 255 }
        require(rawOrder.drop(order.size).all { it == 255 })
        val channelLimit = if (it) 64 else 32
        val disabled = if (it) 128 else 255
        val channels = (0 until channelLimit).takeWhile {
            b.u8(64 + it) != disabled
        }.size
        validate(channels, patternCount, sampleCount, order, bpm)
        require((channels until channelLimit).all { b.u8(64 + it) == disabled })
        val speed = b.u8(if (it) 50 else 49)
        require(speed in 1..31)
        if (it) {
            require(b.word(34) == 0 && b.word(44) == 1 && b.word(46) == 0)
            require(b.u8(48) == 128 && b.u8(49) == 64 && b.u8(52) == 128)
            require(
                (0 until channels).all { ch ->
                    b.u8(64 + ch) == if (ch % 4 in 1..2) 48 else 16
                } && (0 until channels).all { b.u8(128 + it) == 64 }
            ) {
                "Unsupported IT channel volume or pan"
            }
        } else {
            require(channels <= 16 && b.word(38) == 0 && b.word(42) in 1..2)
            require(b.u8(48) == 64 && b.u8(51) == 176 && b.u8(53) == 0)
            val layout = (0 until channels).all { ch ->
                val position = ch / 4 * 2 + if (ch % 4 >= 2) 1 else 0
                b.u8(64 + ch) == position + if (ch % 4 in 1..2) 8 else 0
            }
            require(layout) { "Unsupported S3M channel layout or pan" }
        }
        val sampleTable = start + orderCount
        val pointerSize = if (it) 4 else 2
        val patternTable = sampleTable + sampleCount * pointerSize
        fun pointer(offset: Int): Int = if (it) b.dword(offset) else b.word(offset) * 16
        val samples = List(sampleCount) { i ->
            val h = pointer(sampleTable + i * pointerSize)
            require(h > 0)
            val flags = b.u8(h + if (it) 18 else 31)
            val length = b.dword(h + if (it) 48 else 16)
            val looping = flags and (if (it) 16 else 1) != 0
            val bits = if (flags and (if (it) 2 else 4) != 0) 16 else 8
            val stride = bits / 8
            val sampleChannels = if (flags and (if (it) 4 else 2) != 0) 2 else 1
            require(length <= MAX_SAMPLE_BYTES)
            val offset = if (it) {
                b.dword(h + 72)
            } else {
                (b.u8(h + 13) shl 16 or b.word(h + 14)) * 16
            }
            if (it) {
                require(b.matches(h, "IMPS") && flags in listOf(0, 1, 3, 5, 7, 17, 19, 21, 23))
                require(b.u8(h + 17) == 64 && b.u8(h + 46) == 1 && b.u8(h + 47) == 32)
                require((h + 64..h + 71).all { b.u8(it) == 0 })
                require((h + 76..h + 79).all { b.u8(it) == 0 })
            } else {
                require(b.u8(h) == 1 && b.matches(h + 76, "SCRS") && flags in 0..7)
                require(b.u8(h + 30) == 0)
            }
            val rate = b.dword(h + if (it) 60 else 32)
            val tune = (-8..7).firstOrNull {
                (8363 * 2.0.pow(it / 96.0)).roundToInt() == rate
            } ?: error("Unsupported sample tuning: $rate")
            val pcm = b.slice(offset, length * stride * sampleChannels)
            if (!it && b.word(42) == 2) {
                for (p in stride - 1 until pcm.size step stride) {
                    pcm[p] = (pcm[p].toInt() xor 128).toByte()
                }
            }
            val loopStart = b.dword(h + if (it) 52 else 20)
            val loopEnd = b.dword(h + if (it) 56 else 24)
            sample(
                b.text(h + if (it) 20 else 48, if (it) 26 else 28),
                pcmPlanar(pcm, bits, sampleChannels, true),
                b.u8(h + if (it) 19 else 28),
                tune,
                looping,
                loopStart,
                loopEnd - loopStart,
                bits,
                sampleChannels,
            )
        }
        val patterns = List(patternCount) { p ->
            val offset = pointer(patternTable + p * pointerSize)
            val rowCount = if (it && offset != 0) b.word(offset + 2) else TRACK_ROWS
            require(rowCount in 1..MAX_PATTERN_ROWS)
            val grid = Grid(channels, rowCount)
            if (offset != 0) {
                val size = b.word(offset)
                val end = b.advance(offset, if (it) size + 8 else size)
                var pos = offset + if (it) 8 else 2
                val masks = IntArray(channels)
                val previous = Array(channels) { intArrayOf(-1, 0, -1, 0, 0) }
                var row = 0
                while (row < rowCount) {
                    require(pos < end)
                    val tag = b.u8(pos++)
                    if (tag == 0) {
                        row++
                        continue
                    }
                    val channel = if (it) (tag and 127) - 1 else tag and 31
                    require(channel in 0 until channels)
                    val values = intArrayOf(-1, 0, -1, 0, 0)
                    if (it) {
                        if (tag and 128 != 0) masks[channel] = b.u8(pos++)
                        val mask = masks[channel]
                        repeat(4) { kind ->
                            val index = kind
                            if (mask and (1 shl kind) != 0) {
                                previous[channel][index] = b.u8(pos++)
                                if (kind == 3) previous[channel][4] = b.u8(pos++)
                            }
                            if (mask and ((1 shl kind) or (16 shl kind)) != 0) {
                                values[index] = previous[channel][index]
                                if (kind == 3) values[4] = previous[channel][4]
                            }
                        }
                    } else {
                        if (tag and 32 != 0) {
                            values[0] = b.u8(pos++)
                            values[1] = b.u8(pos++)
                        }
                        if (tag and 64 != 0) values[2] = b.u8(pos++)
                        if (tag and 128 != 0) {
                            values[3] = b.u8(pos++)
                            values[4] = b.u8(pos++)
                        }
                    }
                    val raw = values[0]
                    val note = when {
                        raw == -1 || (!it && raw == 255) -> EMPTY_NOTE

                        raw == 254 -> CUT_NOTE

                        it && raw == 255 -> KEY_OFF_NOTE

                        it -> {
                            require(raw in 0..119) { "Unsupported IT note or key-off" }
                            encodePitch(raw - 48)
                        }

                        else -> {
                            require(raw shr 4 <= 9 && raw and 15 <= 11) {
                                "Unsupported S3M note or key-off"
                            }
                            encodePitch((raw shr 4) * 12 + (raw and 15) - 36)
                        }
                    }
                    require(values[2] in -1..64) { "Unsupported volume command" }
                    grid.set(
                        row * channels + channel,
                        note,
                        values[1],
                        runCatching { effect(values[3], values[4], it) }.getOrElse { _ ->
                            nativeEffect(
                                if (it) TrackerFormat.IT else TrackerFormat.S3M,
                                values[3],
                                values[4],
                            )
                        },
                        values[2],
                    )
                    require(pos <= end)
                }
                require(pos == end) { "Unsupported packed-pattern padding" }
            }
            grid.pattern()
        }
        val format = if (it) TrackerFormat.IT else TrackerFormat.S3M
        return project(
            b.text(if (it) 4 else 0, if (it) 26 else 28),
            bpm,
            patterns,
            order,
            samples,
            format,
            0,
        ).copy(initialSpeed = speed)
    }

    private fun effect(command: Int, p: Int, it: Boolean): Int {
        val hi = p shr 4
        val lo = p and 15
        val pair = when (command) {
            0 -> return NO_EFFECT

            1 -> {
                require(p in 1..31)
                15 to p
            }

            2 -> 11 to p

            3 -> {
                require(if (it) p <= 63 else hi <= 6 && lo <= 9 && hi * 10 + lo <= 63)
                13 to if (it) ((p / 10) shl 4 or (p % 10)) else p
            }

            4 -> when {
                lo == 15 && hi in 1..14 -> 14 to (0xa0 or hi)
                hi == 15 && lo in 1..14 -> 14 to (0xb0 or lo)
                hi == 0 || lo == 0 -> 10 to p
                else -> error("Unsupported combined volume slide")
            }

            5, 6 -> when (hi) {
                15 -> 14 to ((if (command == 6) 0x10 else 0x20) or lo)
                14 -> error("Extra-fine slides require native effect editing")
                else -> (if (command == 6) 1 else 2) to p
            }

            7 -> 3 to p

            8 -> 4 to p

            10 -> 0 to p

            11 -> 6 to p

            12 -> 5 to p

            15 -> 9 to p

            17 -> {
                require(hi == 0) { "Retrigger with volume change needs native FX" }
                14 to (0x90 or lo)
            }

            18 -> 7 to p

            19 -> when (hi) {
                11 -> 14 to (0x60 or lo)
                in 12..14 -> 14 to p
                else -> error("Unsupported S command")
            }

            20 -> {
                require(p >= 32)
                15 to p
            }

            24 -> {
                require(it || p <= 128)
                8 to if (it) p else (p * 2).coerceAtMost(255)
            }

            else -> error("Unsupported S3M/IT command: ${('A'.code + command - 1).toChar()}")
        }
        return pair.first * 256 + pair.second
    }

    private fun validate(channels: Int, patterns: Int, samples: Int, order: List<Int>, bpm: Int) {
        require(channels in TRACK_CHANNELS..MAX_TRACK_CHANNELS)
        require(patterns in 1..MAX_PATTERNS && samples in 1..MAX_INSTRUMENTS)
        require(order.size in 1..128 && order.all { it in 0 until patterns })
        require(bpm in 32..255)
    }

    private fun project(
        name: String,
        bpm: Int,
        patterns: List<TrackerPattern>,
        order: List<Int>,
        samples: List<SampleAsset>,
        format: TrackerFormat,
        restart: Int
    ) = TrackerProject(
        name = name,
        bpm = bpm,
        patterns = patterns,
        order = order,
        sustainEmptyRows = true,
        customSamples = samples,
        factoryInstruments = false,
        importedModule = true,
        restartPosition = restart,
        format = format,
    )

    private fun sample(
        name: String,
        pcm: ByteArray,
        volume: Int,
        tune: Int,
        loop: Boolean,
        start: Int,
        length: Int,
        bits: Int = 8,
        channels: Int = 1
    ): SampleAsset {
        val stride = bits / 8 * channels
        val frames = pcm.size / stride
        require(pcm.size % stride == 0 && frames <= MAX_SAMPLE_BYTES && frames % 2 == 0)
        require(!loop || (start >= 0 && length >= 4 && start <= frames - length))
        val data = if (pcm.isEmpty()) ByteArray(2 * stride) else pcm
        return SampleAsset.fromPcm(name, data, bits, channels).copy(
            volume = volume,
            finetune = tune,
            loopEnabled = loop,
            loopStart = if (loop) start else 0,
            loopEnd = if (loop) start + length else data.size / stride,
            emptySlot = pcm.isEmpty(),
        )
    }

    private class Grid(private val channels: Int, rowCount: Int) {
        private val notes = MutableList(rowCount * channels) { EMPTY_NOTE }
        private val samples = MutableList(notes.size) { 0 }
        private val effects = MutableList(notes.size) { NO_EFFECT }
        private val volumes = MutableList(notes.size) { -1 }
        private val seen = BooleanArray(notes.size)

        fun set(cell: Int, note: Int, sample: Int, fx: Int, volume: Int) {
            require(!seen[cell]) { "Multiple events in one cell" }
            seen[cell] = true
            notes[cell] = note
            samples[cell] = sample
            effects[cell] = fx
            volumes[cell] = volume
        }

        fun pattern() = TrackerPattern(notes, samples, effects, channels, false, volumes)
    }

    private class Reader(private val bytes: ByteArray) {
        val size get() = bytes.size

        fun advance(offset: Int, count: Int): Int {
            require(offset >= 0 && count >= 0 && offset <= bytes.size - count) {
                "Truncated or invalid module"
            }
            return offset + count
        }

        fun u8(offset: Int): Int = bytes[advance(offset, 1) - 1].toInt() and 255

        fun word(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

        fun dword(offset: Int): Int = (word(offset) or (word(offset + 2) shl 16)).also {
            require(it >= 0) { "Oversized module field" }
        }

        fun slice(offset: Int, count: Int): ByteArray =
            bytes.copyOfRange(offset, advance(offset, count))

        fun text(offset: Int, count: Int): String =
            slice(offset, count).toString(Charsets.ISO_8859_1).substringBefore('\u0000').trimEnd()

        fun matches(offset: Int, value: String): Boolean =
            offset >= 0 && offset <= size - value.length && value.indices.all {
                u8(offset + it) == value[it].code
            }
    }
}
