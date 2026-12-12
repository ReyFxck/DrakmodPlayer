package com.lossydragon.modplayer.composer

import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

const val MAX_INSTRUMENTS = 31
const val MAX_SAMPLE_BYTES = 131_070
const val MOD_SAMPLE_RATE = 8287
const val MAX_PROJECT_BYTES = 12 * 1024 * 1024
const val MAX_WAV_BYTES = 32 * 1024 * 1024

private fun decodeSample(encoded: String): ByteArray {
    require(encoded.length <= (MAX_SAMPLE_BYTES + 2) / 3 * 4) { "Sample is too large" }
    return Base64.getDecoder().decode(encoded)
}

/** Immutable signed 8-bit PCM stored in the project, independent of the original WAV permission. */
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
    val emptySlot: Boolean = false
) {
    @Transient
    internal val pcm: ByteArray = decodeSample(pcmBase64)

    val size: Int get() = pcm.size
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
        val cropped = pcm.copyOfRange(loopStart, loopEnd)
        return copy(
            pcmBase64 = Base64.getEncoder().encodeToString(cropped),
            loopStart = 0,
            loopEnd = cropped.size,
        )
    }

    fun reverse(): SampleAsset {
        return copy(
            pcmBase64 = Base64.getEncoder().encodeToString(pcm.reversedArray()),
            loopStart = size - loopEnd,
            loopEnd = size - loopStart,
        )
    }

    fun normalize(): SampleAsset {
        val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) }
        if (peak == 0 || peak >= 127) return this
        val normalized = ByteArray(size) { index ->
            (pcm[index].toInt() * 127 / peak).coerceIn(-128, 127).toByte()
        }
        return copy(pcmBase64 = Base64.getEncoder().encodeToString(normalized))
    }

    companion object {
        fun fromPcm(name: String, pcm: ByteArray): SampleAsset {
            require(pcm.size in 2..MAX_SAMPLE_BYTES && pcm.size % 2 == 0)
            return SampleAsset(
                name = name.take(80),
                pcmBase64 = Base64.getEncoder().encodeToString(pcm),
                loopEnd = pcm.size,
            )
        }
    }
}
