package com.lossydragon.modplayer.composer

/** Reads uncompressed 31-instrument MODs without approximating nonstandard note periods. */
object ModImporter {
    fun decode(bytes: ByteArray): TrackerProject {
        require(bytes.size >= 1084) { "Incomplete MOD header" }
        val signature = bytes.copyOfRange(1080, 1084).decodeToString()
        val channels = when (signature) {
            "M.K.", "M!K!", "4CHN", "FLT4" -> 4

            else -> when {
                signature.endsWith("CHN") -> signature.take(1).toIntOrNull()
                signature.endsWith("CH") -> signature.take(2).toIntOrNull()
                else -> null
            }
        } ?: error("Unsupported MOD signature: $signature")
        require(channels in TRACK_CHANNELS..MAX_TRACK_CHANNELS)
        val orderSize = bytes.u8(950)
        require(orderSize in 1..128)
        val order = List(orderSize) { bytes.u8(952 + it) }
        val patternCount = order.max() + 1
        require(patternCount in 1..MAX_PATTERNS)
        val patternSize = TRACK_ROWS * channels * 4
        var sampleOffset = 1084 + patternCount * patternSize
        require(sampleOffset <= bytes.size) { "Truncated MOD patterns" }
        val patterns = List(patternCount) { pattern ->
            val count = TRACK_ROWS * channels
            val offsets = List(count) { 1084 + pattern * patternSize + it * 4 }
            TrackerPattern(
                notes = offsets.map { pos ->
                    val period = ((bytes.u8(pos) and 15) shl 8) or bytes.u8(pos + 1)
                    if (period == 0) {
                        EMPTY_NOTE
                    } else {
                        ModExporter.periods.indexOf(period).also {
                            require(it >= 0) { "Unsupported MOD period: $period" }
                        }
                    }
                },
                samples = offsets.map { pos ->
                    (bytes.u8(pos) and 0xf0) or (bytes.u8(pos + 2) shr 4)
                },
                effects = offsets.map { pos ->
                    val fx = ((bytes.u8(pos + 2) and 15) shl 8) or bytes.u8(pos + 3)
                    if (fx == 0) NO_EFFECT else fx
                },
                channelCount = channels,
                useChannelDefaults = false,
            )
        }
        val samples = List(MAX_INSTRUMENTS) { index ->
            val header = 20 + index * 30
            val length = bytes.word(header + 22) * 2
            val end = sampleOffset + length
            require(end <= bytes.size) { "Truncated MOD sample $index" }
            val pcm = bytes.copyOfRange(sampleOffset, end)
            sampleOffset = end
            val finetune = bytes.u8(header + 24) and 15
            val loopStart = bytes.word(header + 26) * 2
            val loopLength = bytes.word(header + 28) * 2
            val looping = loopLength > 2
            require(!looping || loopStart + loopLength <= length) { "Invalid MOD loop" }
            SampleAsset.fromPcm(
                bytes.text(header, 22),
                if (pcm.isEmpty()) ByteArray(2) else pcm,
            ).copy(
                volume = bytes.u8(header + 25),
                finetune = if (finetune < 8) finetune else finetune - 16,
                loopEnabled = looping,
                loopStart = if (looping) loopStart else 0,
                loopEnd = if (looping) loopStart + loopLength else maxOf(2, length),
                emptySlot = length == 0,
            )
        }
        require(sampleOffset == bytes.size) { "Unsupported trailing MOD data" }
        val initialTempo = (0 until channels).map { patterns[order.first()].effect(0, it) }
            .lastOrNull { it in 0xf20..0xfff }?.and(255) ?: 125
        return TrackerProject(
            name = bytes.text(0, 20),
            bpm = initialTempo,
            patterns = patterns,
            order = order,
            sustainEmptyRows = true,
            customSamples = samples,
            factoryInstruments = false,
            importedModule = true,
            restartPosition = bytes.u8(951),
        )
    }

    private fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 255

    private fun ByteArray.word(offset: Int): Int = (u8(offset) shl 8) or u8(offset + 1)

    private fun ByteArray.text(offset: Int, length: Int): String =
        copyOfRange(offset, offset + length).decodeToString().substringBefore('\u0000').trimEnd()
}
