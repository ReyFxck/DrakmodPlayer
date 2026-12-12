package com.lossydragon.modplayer.composer

import kotlin.math.floor
import kotlin.math.roundToInt

/** RIFF/WAVE PCM (8/16/24/32 bits) or IEEE float32, mono/stereo -> Amiga C3 rate. */
object WavImporter {
    fun decode(
        bytes: ByteArray,
        name: String,
        outputBits: Int = 8,
        preserveStereo: Boolean = false
    ): SampleAsset {
        require(outputBits == 8 || outputBits == 16)
        require(bytes.size in 44..MAX_WAV_BYTES) { "Invalid WAV size" }
        require(bytes.tag(0) == "RIFF" && bytes.tag(8) == "WAVE") { "Not a RIFF WAV file" }
        val end = bytes.u32(4) + 8
        require(end in 12..bytes.size.toLong()) { "Truncated WAV" }

        var formatOffset = -1
        var formatSize = 0
        var dataOffset = -1
        var dataSize = 0
        var pos = 12
        while (pos.toLong() + 8 <= end) {
            val size = bytes.u32(pos + 4)
            val next = pos.toLong() + 8 + size
            require(next <= end) { "Truncated WAV chunk" }
            when (bytes.tag(pos)) {
                "fmt " -> if (formatOffset == -1) {
                    formatOffset = pos + 8
                    formatSize = size.toInt()
                }

                "data" -> if (dataOffset == -1) {
                    dataOffset = pos + 8
                    dataSize = size.toInt()
                }
            }
            pos = (next + (size and 1)).toInt()
        }

        require(formatOffset >= 0 && formatSize >= 16 && dataOffset >= 0)
        val type = bytes.u16(formatOffset)
        val format = if (type == 0xfffe) {
            require(formatSize >= 40 && bytes.u16(formatOffset + 16) >= 22)
            val guidTail = byteArrayOf(
                0, 0, 0, 0, 0x10, 0, 0x80.toByte(), 0, 0, 0xaa.toByte(),
                0, 0x38, 0x9b.toByte(), 0x71,
            )
            require(bytes.copyOfRange(formatOffset + 26, formatOffset + 40).contentEquals(guidTail))
            bytes.u16(formatOffset + 24)
        } else {
            type
        }
        val channels = bytes.u16(formatOffset + 2)
        val rate = bytes.u32(formatOffset + 4).toInt()
        val align = bytes.u16(formatOffset + 12)
        val bits = bytes.u16(formatOffset + 14)
        require(channels in 1..2 && rate in 1000..192000) { "Unsupported WAV channels/rate" }
        require(
            (format == 1 && bits in setOf(8, 16, 24, 32)) ||
                (format == 3 && bits == 32)
        ) { "Only PCM or 32-bit float WAV is supported" }
        require(align == channels * (bits / 8) && dataSize % align == 0)
        val frames = dataSize / align
        require(frames > 0) { "Empty WAV" }
        val outputFrames = (frames.toLong() * MOD_SAMPLE_RATE / rate).coerceAtLeast(1)
        require(outputFrames <= MAX_SAMPLE_BYTES) { "WAV exceeds the MOD sample length limit" }
        val length = (outputFrames.toInt() + 1) and -2

        val outputChannels = if (preserveStereo) channels else 1

        fun readFrame(frame: Int, targetChannel: Int): Double {
            val offset = dataOffset + frame.coerceIn(0, frames - 1) * align
            var sum = 0.0
            repeat(channels) { channel ->
                if (outputChannels == 2 && channel != targetChannel) return@repeat
                val index = offset + channel * (bits / 8)
                val value = when {
                    format == 3 -> Float.fromBits(bytes.u32(index).toInt()).toDouble()

                    bits == 8 -> ((bytes[index].toInt() and 255) - 128) / 128.0

                    bits == 16 -> bytes.u16(index).toShort().toInt() / 32768.0

                    bits == 24 -> {
                        val high = (bytes[index + 2].toInt() and 255) shl 16
                        val signed = (bytes.u16(index) or high) shl 8 shr 8
                        signed / 8388608.0
                    }

                    else -> bytes.u32(index).toInt() / 2147483648.0
                }
                sum += if (value.isFinite()) value.coerceIn(-1.0, 1.0) else 0.0
            }
            return sum / if (outputChannels == 2) 1 else channels
        }

        val ratio = rate.toDouble() / MOD_SAMPLE_RATE
        val output = ByteArray(length * outputChannels * (outputBits / 8))
        repeat(length * outputChannels) { index ->
            val channel = index % outputChannels
            val source = (index / outputChannels) * ratio
            val i = floor(source).toInt()
            val value = if (ratio >= 1.0) {
                // Average source frames over each downsampled interval to reduce aliasing.
                val last = floor(source + ratio).toInt().coerceIn(i + 1, maxOf(i + 1, frames))
                var sum = 0.0
                for (frame in i until last) sum += readFrame(frame, channel)
                sum / (last - i)
            } else {
                val fraction = source - i
                readFrame(i, channel) * (1.0 - fraction) + readFrame(i + 1, channel) * fraction
            }
            if (outputBits == 8) {
                output[index] = (value * 128).roundToInt().coerceIn(-128, 127).toByte()
            } else {
                val sample = (value * 32768).roundToInt().coerceIn(-32768, 32767)
                output[index * 2] = sample.toByte()
                output[index * 2 + 1] = (sample shr 8).toByte()
            }
        }
        return SampleAsset.fromPcm(name, output, outputBits, outputChannels)
    }

    private fun ByteArray.tag(offset: Int): String =
        copyOfRange(offset, offset + 4).toString(Charsets.US_ASCII)

    private fun ByteArray.u16(offset: Int): Int =
        (this[offset].toInt() and 255) or ((this[offset + 1].toInt() and 255) shl 8)

    private fun ByteArray.u32(offset: Int): Long =
        u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)
}
