package com.lossydragon.modplayer.player

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

internal data class PcmChannelAnalysis(
    val peak: Int,
    val rms: Double,
    val fullScaleSamples: Long,
    val sampleCount: Long
) {
    val peakDbfs: Double get() = dbfs(peak / 32768.0)
    val rmsDbfs: Double get() = dbfs(rms / 32768.0)
}

internal data class WavAnalysis(
    val sampleRate: Int,
    val frames: Long,
    val channels: List<PcmChannelAnalysis>
) {
    val seconds: Double get() = frames.toDouble() / sampleRate
}

private fun dbfs(value: Double): Double = if (value == 0.0) {
    Double.NEGATIVE_INFINITY
} else {
    20 * log10(value)
}

/** Reads the offline renderer's PCM, without loading a whole song into memory. */
internal fun analyseWav(file: File, checkCancelled: () -> Unit = {}): WavAnalysis =
    RandomAccessFile(file, "r").use { input ->
        fun readU16(): Int = input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
        fun readU32(): Long = readU16().toLong() or (readU16().toLong() shl 16)
        fun tag(): String = ByteArray(4).also(input::readFully).toString(Charsets.US_ASCII)
        require(tag() == "RIFF")
        val riffLength = readU32()
        require(riffLength >= 4 && riffLength <= input.length() - 8)
        require(tag() == "WAVE")
        val end = 8 + riffLength
        var channels = 0
        var rate = 0
        var dataOffset = -1L
        var dataSize = 0L
        while (input.filePointer + 8 <= end) {
            checkCancelled()
            val kind = tag()
            val length = readU32()
            val offset = input.filePointer
            require(length <= end - offset)
            when (kind) {
                "fmt " -> {
                    require(length >= 16 && readU16() == 1)
                    channels = readU16()
                    val sampleRate = readU32()
                    require(channels in 1..2 && sampleRate in 8000..192000)
                    rate = sampleRate.toInt()
                    require(readU32() == rate.toLong() * channels * 2)
                    require(readU16() == channels * 2 && readU16() == 16)
                }

                "data" -> {
                    require(dataOffset < 0)
                    dataOffset = offset
                    dataSize = length
                }
            }
            val next = offset + length + (length and 1)
            require(next <= end)
            input.seek(next)
        }
        require(rate > 0 && channels > 0 && dataOffset >= 0)
        val stride = channels * 2
        require(dataSize > 0 && dataSize % stride == 0L)
        val frames = dataSize / stride
        require(frames <= rate.toLong() * 600)
        input.seek(dataOffset)
        val buffer = ByteArray(64 * 1024)
        val peaks = IntArray(channels)
        val squared = DoubleArray(channels)
        val fullScale = LongArray(channels)
        var remaining = dataSize
        while (remaining > 0) {
            checkCancelled()
            val count = minOf(remaining, buffer.size.toLong()).toInt()
            input.readFully(buffer, 0, count)
            for (i in 0 until count step 2) {
                val index = i / 2 % channels
                val value = (buffer[i].toInt() and 255) or (buffer[i + 1].toInt() shl 8)
                peaks[index] = maxOf(peaks[index], abs(value))
                squared[index] += value.toDouble() * value
                if (value == -32768 || value == 32767) fullScale[index]++
            }
            remaining -= count
        }
        WavAnalysis(
            rate,
            frames,
            List(channels) { index ->
                PcmChannelAnalysis(
                    peaks[index],
                    sqrt(squared[index] / frames),
                    fullScale[index],
                    frames,
                )
            },
        )
    }
