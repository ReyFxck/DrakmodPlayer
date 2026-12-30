package com.lossydragon.modplayer.composer

import kotlin.math.pow
import kotlin.math.roundToInt

/** Exports the supported PCM subset of Scream Tracker and Impulse Tracker. */
object ScreamExporter {
    private data class Event(
        val note: Int,
        val sample: Int,
        val volume: Int,
        val fx: Int,
        val p: Int,
        val raw: Boolean
    )

    private fun events(project: TrackerProject, format: TrackerFormat): List<List<Event>> =
        nativeEvents(project, format).map { pattern ->
            pattern.map { event ->
                val raw = event.effect >= 256
                val (fx, param) = if (raw) {
                    (event.effect and 255) to event.parameter
                } else {
                    convert(event.effect, event.parameter)
                }
                require(event.volume < 0 || event.effect != 12) {
                    "S3M/IT cannot store both Cxx translation and a separate volume"
                }
                val volume = if (event.effect == 12) {
                    event.parameter.coerceAtMost(64)
                } else {
                    event.volume
                }
                Event(event.note, event.sample, volume, fx, param, raw)
            }
        }

    private fun convert(effect: Int, p: Int): Pair<Int, Int> {
        val low = p and 15
        return when (effect) {
            0 -> if (p == 0) 0 to 0 else 10 to p

            1 -> 6 to p

            2 -> 5 to p

            3 -> 7 to p

            4 -> 8 to p

            5 -> 12 to p

            6 -> 11 to p

            7 -> 18 to p

            8 -> 24 to p

            9 -> 15 to p

            10 -> 4 to p

            11 -> 2 to p

            12 -> 0 to 0

            13 -> 3 to ((p shr 4) * 10 + low)

            14 -> when (p shr 4) {
                1 -> 6 to (0xf0 or low)
                2 -> 5 to (0xf0 or low)
                6 -> 19 to (0xb0 or low)
                9 -> 17 to low
                10 -> 4 to ((low shl 4) or 15)
                11 -> 4 to (0xf0 or low)
                12 -> 19 to (0xc0 or low)
                13 -> 19 to (0xd0 or low)
                14 -> 19 to (0xe0 or low)
                else -> error("Unsupported MOD extended effect: E${p.toString(16)}")
            }

            15 -> when (p) {
                0 -> error("F00 cannot be exported faithfully")
                in 1..31 -> 1 to p
                else -> 20 to p
            }

            else -> error("Unsupported effect")
        }
    }

    fun s3m(project: TrackerProject): ByteArray {
        require(project.customSamples.all { it.xmSettings == XmInstrumentSettings() }) {
            "Cannot preserve XM instrument settings in this format"
        }
        require(!project.xmLinearFrequency) { "Cannot preserve XM linear frequencies in S3M" }
        require(project.channelCount <= 16) { "S3M supports up to 16 PCM channels here" }
        val patterns = events(project, TrackerFormat.S3M)
        val samples = ModExporter.allInstruments(project)
        val orders = project.order + 255
        val packed = patterns.map { pattern -> pack(pattern, project.channelCount, false) }
        val header = 96 + orders.size + (samples.size + packed.size) * 2
        val out = BinaryBuffer()
        out.zeros(header)
        out.text(0, project.name, 28)
        out.put(28, 0x1a)
        out.put(29, 16)
        out.word(32, orders.size)
        out.word(34, samples.size)
        out.word(36, packed.size)
        out.word(40, 0x1320)
        out.word(42, 1) // signed PCM
        out.text(44, "SCRM", 4)
        out.put(48, 64)
        out.put(49, project.initialSpeed)
        out.put(50, project.bpm)
        out.put(51, 0x80 or 48)
        repeat(32) { ch ->
            val position = ch / 4 * 2 + (if (ch % 4 >= 2) 1 else 0)
            val right = ch % 4 == 1 || ch % 4 == 2
            val setting = position + (if (right) 8 else 0)
            out.put(64 + ch, if (ch < project.channelCount) setting else 255)
        }
        orders.forEachIndexed { index, order -> out.put(96 + index, order) }
        val sampleTable = 96 + orders.size
        val patternTable = sampleTable + samples.size * 2
        val sampleHeaders = samples.mapIndexed { index, _ ->
            out.align16()
            val offset = out.size
            require(offset / 16 <= 65535)
            out.word(sampleTable + index * 2, offset / 16)
            out.zeros(80)
            offset
        }
        packed.forEachIndexed { index, data ->
            out.align16()
            require(out.size / 16 <= 65535)
            out.word(patternTable + index * 2, out.size / 16)
            out.appendWord(data.size + 2)
            out.append(data)
        }
        samples.forEachIndexed { index, sample ->
            val h = sampleHeaders[index]
            out.put(h, 1)
            out.dword(h + 16, sample.data.size)
            out.dword(h + 20, if (sample.loop) sample.loopStart else 0)
            out.dword(h + 24, if (sample.loop) sample.loopEnd else 0)
            out.put(h + 28, volume(project, index))
            val flags = (if (sample.loop) 1 else 0) or (if (sample.bitsPerSample == 16) 4 else 0) or
                (if (sample.channels == 2) 2 else 0)
            out.put(h + 31, flags)
            out.dword(h + 32, rate(sample.finetune))
            out.text(h + 48, sample.name, 28)
            out.text(h + 76, "SCRS", 4)
            if (sample.data.isNotEmpty()) {
                out.align16()
                val para = out.size / 16
                out.put(h + 13, para shr 16)
                out.word(h + 14, para and 65535)
                val pcm = pcmPlanar(sample.nativeData, sample.bitsPerSample, sample.channels, false)
                out.append(pcm)
            }
        }
        return out.bytes()
    }

    fun it(project: TrackerProject): ByteArray {
        require(project.customSamples.all { it.xmSettings == XmInstrumentSettings() }) {
            "Cannot preserve XM instrument settings in this format"
        }
        require(!project.xmLinearFrequency) { "Cannot preserve XM linear frequencies in IT" }
        val patterns = events(project, TrackerFormat.IT)
        val samples = ModExporter.allInstruments(project)
        val orders = project.order + 255
        val packed = patterns.map { pattern -> pack(pattern, project.channelCount, true) }
        val out = BinaryBuffer()
        val sampleTable = 192 + orders.size
        val patternTable = sampleTable + samples.size * 4
        out.zeros(patternTable + packed.size * 4)
        out.text(0, "IMPM", 4)
        out.text(4, project.name, 26)
        out.put(30, 4)
        out.put(31, 16)
        out.word(32, orders.size)
        out.word(36, samples.size)
        out.word(38, packed.size)
        out.word(40, 0x0214)
        out.word(42, 0x0214)
        out.word(44, 1)
        out.put(48, 128)
        out.put(49, 64)
        out.put(50, project.initialSpeed)
        out.put(51, project.bpm)
        out.put(52, 128)
        repeat(64) { ch ->
            val right = ch % 4 == 1 || ch % 4 == 2
            val pan = if (right) 48 else 16
            out.put(64 + ch, if (ch < project.channelCount) pan else 128)
            out.put(128 + ch, 64)
        }
        orders.forEachIndexed { index, order -> out.put(192 + index, order) }
        val sampleHeaders = samples.mapIndexed { index, _ ->
            val offset = out.size
            out.dword(sampleTable + index * 4, offset)
            out.zeros(80)
            offset
        }
        packed.forEachIndexed { index, data ->
            require(data.size <= 65535) { "IT pattern $index exceeds the packed format limit" }
            out.dword(patternTable + index * 4, out.size)
            out.appendWord(data.size)
            out.appendWord(project.patterns[index].rowCount)
            out.zeros(4)
            out.append(data)
        }
        samples.forEachIndexed { index, sample ->
            val h = sampleHeaders[index]
            out.text(h, "IMPS", 4)
            out.put(h + 17, 64)
            val flags = when {
                sample.data.isEmpty() -> 0
                sample.loop -> 17
                else -> 1
            }
            val pcm16 = sample.bitsPerSample == 16 && sample.data.isNotEmpty()
            out.put(h + 18, flags or (if (pcm16) 2 else 0) or (if (sample.channels == 2) 4 else 0))
            out.put(h + 19, volume(project, index))
            out.text(h + 20, sample.name, 26)
            out.put(h + 46, 1) // signed PCM
            out.put(h + 47, 32)
            out.dword(h + 48, sample.data.size)
            out.dword(h + 52, if (sample.loop) sample.loopStart else 0)
            out.dword(h + 56, if (sample.loop) sample.loopEnd else 0)
            out.dword(h + 60, rate(sample.finetune))
            if (sample.data.isNotEmpty()) {
                out.dword(h + 72, out.size)
                val pcm = pcmPlanar(sample.nativeData, sample.bitsPerSample, sample.channels, false)
                out.append(pcm)
            }
        }
        return out.bytes()
    }

    private fun pack(events: List<Event>, channels: Int, it: Boolean): ByteArray {
        val out = BinaryBuffer()
        repeat(events.size / channels) { row ->
            repeat(channels) channelLoop@{ channel ->
                val event = events[row * channels + channel]
                val note = event.note >= 0 || event.note == KEY_OFF_NOTE || event.note == CUT_NOTE
                val sample = event.sample > 0
                val vol = event.volume >= 0
                val fx = event.fx > 0
                if (!note && !sample && !vol && !fx) return@channelLoop
                if (it) {
                    out.push(0x80 or (channel + 1))
                    val mask = (if (note) 1 else 0) or (if (sample) 2 else 0) or
                        (if (vol) 4 else 0) or (if (fx) 8 else 0)
                    out.push(mask)
                    if (note) {
                        out.push(
                            when (event.note) {
                                KEY_OFF_NOTE -> 255
                                CUT_NOTE -> 254
                                else -> pitchSemitone(event.note) + 48
                            }
                        )
                    }
                    if (sample) out.push(event.sample)
                } else {
                    val flags = (if (note || sample) 32 else 0) or
                        (if (vol) 64 else 0) or (if (fx) 128 else 0)
                    out.push(channel or flags)
                    if (note || sample) {
                        val pitch = if (note) pitchSemitone(event.note) + 36 else 0
                        out.push(
                            when {
                                event.note == CUT_NOTE -> 254
                                note -> (pitch / 12 shl 4) or (pitch % 12)
                                else -> 255
                            }
                        )
                        out.push(event.sample)
                    }
                }
                if (vol) out.push(event.volume)
                if (fx) {
                    out.push(event.fx)
                    val param = when {
                        !event.raw && !it && event.fx == 24 -> (event.p + 1) / 2
                        !event.raw && !it && event.fx == 3 -> (event.p / 10 shl 4) or (event.p % 10)
                        else -> event.p
                    }
                    out.push(param)
                }
            }
            out.push(0)
        }
        return out.bytes()
    }

    private fun rate(finetune: Int): Int = (8363 * 2.0.pow(finetune / 96.0)).roundToInt()

    private fun volume(project: TrackerProject, index: Int): Int =
        if (project.instrumentMuted(index)) 0 else project.instrumentVolume(index)

    private class BinaryBuffer {
        private var data = ByteArray(1024)
        var size = 0
            private set

        fun zeros(count: Int) {
            val needed = size + count
            if (needed > data.size) data = data.copyOf(maxOf(needed, data.size * 2))
            size = needed
        }

        fun put(offset: Int, value: Int) {
            data[offset] = value.toByte()
        }

        fun word(offset: Int, value: Int) {
            put(offset, value)
            put(offset + 1, value shr 8)
        }

        fun dword(offset: Int, value: Int) {
            repeat(4) { put(offset + it, value ushr (8 * it)) }
        }

        fun text(offset: Int, value: String, count: Int) {
            repeat(count) { index ->
                put(offset + index, value.getOrNull(index)?.code?.takeIf { it in 32..126 } ?: 0)
            }
        }

        fun push(value: Int) {
            zeros(1)
            put(size - 1, value)
        }

        fun appendWord(value: Int) {
            zeros(2)
            word(size - 2, value)
        }

        fun append(bytes: ByteArray) {
            val offset = size
            zeros(bytes.size)
            bytes.copyInto(data, offset)
        }

        fun align16() = zeros((16 - size % 16) % 16)

        fun bytes(): ByteArray = data.copyOf(size)
    }
}
