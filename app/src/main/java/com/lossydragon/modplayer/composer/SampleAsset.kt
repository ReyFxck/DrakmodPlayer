package com.lossydragon.modplayer.composer

import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

const val MAX_INSTRUMENTS = 31
const val MAX_SAMPLE_BYTES = 131_070
const val MOD_SAMPLE_RATE = 8287
const val MAX_PROJECT_BYTES = 24 * 1024 * 1024
const val MAX_WAV_BYTES = 32 * 1024 * 1024

private fun decodeSample(encoded: String, bits: Int, channels: Int): ByteArray {
    require(bits == 8 || bits == 16)
    require(channels in 1..2)
    val limit = MAX_SAMPLE_BYTES * (bits / 8) * channels
    require(encoded.length <= (limit + 2) / 3 * 4) { "Sample is too large" }
    return Base64.getDecoder().decode(encoded)
}

/** Signed 8/16-bit mono PCM stored independently of the original WAV permission. */
@Serializable
data class SampleAsset(
    val name: String,
    val pcmBase64: String,
    val volume: Int = 48,
    val muted: Boolean = false,
    val finetune: Int = 0,
    val loopEnabled: Boolean = false,
    val loopStart: Int = 0,
    val loopEnd: Int,
    val emptySlot: Boolean = false,
    val bitsPerSample: Int = 8,
    val xmSettings: XmInstrumentSettings = XmInstrumentSettings(),
    val channels: Int = 1
) {
    @Transient
    internal val nativePcm: ByteArray = decodeSample(pcmBase64, bitsPerSample, channels)

    @Transient
    internal val pcm: ByteArray = run {
        val bytes = bitsPerSample / 8
        val frameSize = bytes * channels
        require(nativePcm.size % frameSize == 0)
        ByteArray(nativePcm.size / frameSize) { frame ->
            val sum = (0 until channels).sumOf { ch ->
                nativePcm[frame * frameSize + ch * bytes + bytes - 1].toInt()
            }
            (sum / channels).toByte()
        }
    }

    val size: Int get() = pcm.size
    private val stride: Int get() = bitsPerSample / 8 * channels
    val minimumRange: Int get() = if (loopEnabled) 4 else 2

    init {
        require(name.length <= 80)
        require(pcm.size in 2..MAX_SAMPLE_BYTES && pcm.size % 2 == 0)
        require(volume in 0..64 && finetune in -8..7)
        require(loopStart in 0 until size && loopEnd in 2..size && loopEnd - loopStart >= 2)
        require(loopStart % 2 == 0 && loopEnd % 2 == 0)
        require(!loopEnabled || loopEnd - loopStart >= 4)
    }

    fun withLoopStart(value: Int): SampleAsset =
        copy(loopStart = (value / 2 * 2).coerceIn(0, loopEnd - minimumRange))

    fun withLoopEnd(value: Int): SampleAsset =
        copy(loopEnd = (value / 2 * 2).coerceIn(loopStart + minimumRange, size))

    /** Crop to the selected range; all offsets are word aligned for ProTracker. */
    fun cropToLoop(): SampleAsset {
        val cropped = nativePcm.copyOfRange(loopStart * stride, loopEnd * stride)
        return copy(
            pcmBase64 = Base64.getEncoder().encodeToString(cropped),
            loopStart = 0,
            loopEnd = cropped.size / stride,
        )
    }

    fun reverse(): SampleAsset {
        val reversed = ByteArray(nativePcm.size) { index ->
            nativePcm[(size - 1 - index / stride) * stride + index % stride]
        }
        return copy(
            pcmBase64 = Base64.getEncoder().encodeToString(reversed),
            loopStart = size - loopEnd,
            loopEnd = size - loopStart,
        )
    }

    fun normalize(): SampleAsset {
        if (bitsPerSample == 16) {
            val samples = IntArray(size * channels) { index ->
                val low = nativePcm[index * 2].toInt() and 255
                val high = nativePcm[index * 2 + 1].toInt() shl 8
                low or high
            }
            val peak = samples.maxOf { kotlin.math.abs(it) }
            if (peak == 0 || peak >= 32767) return this
            val normalized = ByteArray(nativePcm.size)
            samples.forEachIndexed { index, value ->
                val scaled = (value.toLong() * 32767 / peak).toInt()
                normalized[index * 2] = scaled.toByte()
                normalized[index * 2 + 1] = (scaled shr 8).toByte()
            }
            return copy(pcmBase64 = Base64.getEncoder().encodeToString(normalized))
        }
        val peak = nativePcm.maxOf { kotlin.math.abs(it.toInt()) }
        if (peak == 0 || peak >= 127) return this
        val normalized = ByteArray(nativePcm.size) { index ->
            (nativePcm[index].toInt() * 127 / peak).coerceIn(-128, 127).toByte()
        }
        return copy(pcmBase64 = Base64.getEncoder().encodeToString(normalized))
    }

    /** Apply a frame-aligned gain without changing sample format, pitch, or loop positions. */
    private fun transformPcm(transform: (Int, Int, Int) -> Int): SampleAsset {
        val data = nativePcm.copyOf()
        val bytes = bitsPerSample / 8
        val min = if (bitsPerSample == 16) -32768 else -128
        val max = if (bitsPerSample == 16) 32767 else 127
        repeat(size) { frame ->
            repeat(channels) { channel ->
                val index = (frame * channels + channel) * bytes
                val value = pcmValue(frame, channel)
                val changed = transform(frame, channel, value).coerceIn(min, max)
                data[index] = changed.toByte()
                if (bytes == 2) data[index + 1] = (changed shr 8).toByte()
            }
        }
        return copy(pcmBase64 = Base64.getEncoder().encodeToString(data))
    }

    private fun pcmValue(frame: Int, channel: Int): Int {
        val bytes = bitsPerSample / 8
        val offset = (frame * channels + channel) * bytes
        return if (bytes == 1) {
            nativePcm[offset].toInt()
        } else {
            (nativePcm[offset].toInt() and 255) or (nativePcm[offset + 1].toInt() shl 8)
        }
    }

    /** A short fade at either end, preserving the rest of the waveform. */
    fun fade(inward: Boolean, frames: Int = maxOf(2, size / 10)): SampleAsset {
        val length = frames.coerceIn(2, size)
        return transformPcm { frame, _, value ->
            val position = if (inward) frame else size - 1 - frame
            if (position >= length) {
                value
            } else {
                (value.toLong() * position / (length - 1)).toInt()
            }
        }
    }

    /** Remove DC bias independently per stereo side, keeping the native bit depth. */
    fun removeDcOffset(): SampleAsset {
        val means = IntArray(channels) { channel ->
            ((0 until size).sumOf { pcmValue(it, channel).toLong() } / size).toInt()
        }
        return transformPcm { _, channel, value -> value - means[channel] }
    }

    /** Move loop boundaries to nearby aligned, low-amplitude points. */
    fun snapLoop(): SampleAsset {
        fun snap(center: Int, from: Int, to: Int): Int {
            var best = center
            var bestScore = Long.MAX_VALUE
            for (candidate in from..to step 2) {
                val frame = candidate.coerceAtMost(size - 1)
                val level = (0 until channels).sumOf {
                    kotlin.math.abs(pcmValue(frame, it)).toLong()
                }
                val score = level * 16 + kotlin.math.abs(candidate - center)
                if (score < bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
            return best
        }
        val start = snap(
            loopStart,
            maxOf(0, loopStart - 64),
            minOf(
                loopEnd - minimumRange,
                loopStart + 64
            )
        )
        val end =
            snap(loopEnd, maxOf(start + minimumRange, loopEnd - 64), minOf(size, loopEnd + 64))
        return copy(loopStart = start, loopEnd = end)
    }

    companion object {
        fun fromPcm(name: String, pcm: ByteArray, bits: Int = 8, channels: Int = 1): SampleAsset {
            require(bits == 8 || bits == 16)
            require(channels in 1..2)
            val stride = bits / 8 * channels
            require(pcm.size % stride == 0)
            val frames = pcm.size / stride
            require(frames in 2..MAX_SAMPLE_BYTES && frames % 2 == 0)
            return SampleAsset(
                name = name.take(80),
                pcmBase64 = Base64.getEncoder().encodeToString(pcm),
                loopEnd = frames,
                bitsPerSample = bits,
                channels = channels,
            )
        }
    }
}

/** S3M and IT store each entire channel in sequence rather than interleaved frames. */
internal fun pcmPlanar(data: ByteArray, bits: Int, channels: Int, interleave: Boolean): ByteArray {
    if (channels == 1) return data
    val stride = bits / 8
    val frames = data.size / (stride * channels)
    val output = ByteArray(data.size)
    repeat(frames) { frame ->
        repeat(channels) { channel ->
            val planarOffset = (channel * frames + frame) * stride
            val interleavedOffset = (frame * channels + channel) * stride
            val from = if (interleave) planarOffset else interleavedOffset
            val to = if (interleave) interleavedOffset else planarOffset
            data.copyInto(output, to, from, from + stride)
        }
    }
    return output
}
